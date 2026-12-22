package com.ryurex.flipper.tracking;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import com.ryurex.flipper.RyurexFlipperConfig;
import com.ryurex.flipper.api.ApiResult;
import com.ryurex.flipper.api.RyurexApiClient;
import com.ryurex.flipper.auth.AuthService;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import javax.inject.Inject;
import javax.inject.Singleton;
import lombok.Value;
import lombok.extern.slf4j.Slf4j;

/**
 * Glue between game events and the server: tracks offers, keeps unsent fills on disk, sends them in order
 * with backoff. Everything runs on one serialised worker, so no locks are needed and the client thread
 * never waits for disk or network.
 *
 * Nothing is queued or sent unless the user turned on both "Enable Ryurex sync" and "Send my GE offers".
 */
@Slf4j
@Singleton
public class OfferSync
{
	private static final String QUEUE_FILE = "queue.json";
	private static final long MIN_RETRY_S = 10;
	private static final long MAX_RETRY_S = 300;

	/** What the panel shows. */
	@Value
	public static class Status
	{
		/** Offer sending is switched on. */
		boolean active;
		int queued;
		/** Unix seconds of the last accepted send, 0 if none yet. */
		long lastSyncSeconds;
		int sentTotal;
		String message;
	}

	private final TransactionQueue.Sender sender;
	private final RyurexFlipperConfig config;
	private final BooleanSupplier connected;
	private final AuthService auth;
	private final Gson gson;
	private final ScheduledExecutorService executor;
	private final LongSupplier clock;
	private final Supplier<String> uuids;

	private final Queue<Runnable> work = new ArrayDeque<>();
	private boolean draining;

	// Worker-thread state
	private final TransactionQueue queue = new TransactionQueue();
	private final Map<String, OfferTracker> trackers = new HashMap<>();
	private volatile StateStore store;
	private long retryDelayS = MIN_RETRY_S;
	private ScheduledFuture<?> retryTask;
	private long lastSync;
	private int sentTotal;
	private String message = "";

	private final List<Consumer<List<Fill>>> fillListeners = new CopyOnWriteArrayList<>();
	private final List<Consumer<Status>> listeners = new CopyOnWriteArrayList<>();
	private volatile Status status = new Status(false, 0, 0, 0, "");

	@Inject
	public OfferSync(RyurexApiClient api, RyurexFlipperConfig config, AuthService auth, Gson gson,
		ScheduledExecutorService executor)
	{
		this((batch, cb) -> api.post("api/v1/plugin/offers", offersBody(batch, config.f2pOnly()),
				OffersResult.class, cb),
			config, () -> auth.getState().isConnected(), auth, gson, executor,
			() -> System.currentTimeMillis() / 1000, () -> UUID.randomUUID().toString());
	}

	/** The body of an offers upload; "f2p" only ever makes the server's checks stricter. */
	public static java.util.Map<String, Object> offersBody(Object batch, boolean f2p)
	{
		java.util.Map<String, Object> body = new java.util.LinkedHashMap<>();
		body.put("transactions", batch);
		body.put("f2p", f2p);
		return body;
	}

	OfferSync(TransactionQueue.Sender sender, RyurexFlipperConfig config, BooleanSupplier connected, AuthService auth,
		Gson gson, ScheduledExecutorService executor, LongSupplier clock, Supplier<String> uuids)
	{
		this.sender = sender;
		this.config = config;
		this.connected = connected;
		this.auth = auth;
		this.gson = gson;
		this.executor = executor;
		this.clock = clock;
		this.uuids = uuids;
	}

	/** Called on the worker thread with every fill found, whether or not offers are sent to the server. */
	public void addFillListener(Consumer<List<Fill>> l)
	{
		fillListeners.add(l);
	}

	/** Anonymous id for one RuneScape profile: a hash, so no login name or profile key leaves the client. */
	public static String accountId(String profileKey)
	{
		try
		{
			byte[] d = MessageDigest.getInstance("SHA-256").digest(profileKey.getBytes(StandardCharsets.UTF_8));
			StringBuilder sb = new StringBuilder("rl");
			for (int i = 0; i < 8; i++)
			{
				sb.append(String.format("%02x", d[i]));
			}
			return sb.toString();
		}
		catch (NoSuchAlgorithmException e)
		{
			throw new IllegalStateException(e);
		}
	}

	public Status getStatus()
	{
		return status;
	}

	public void addListener(Consumer<Status> l)
	{
		listeners.add(l);
		l.accept(status);
	}

	public void removeListener(Consumer<Status> l)
	{
		listeners.remove(l);
	}

	/** Load saved fills and start reacting to the link state. */
	public void start(StateStore newStore)
	{
		this.store = newStore;
		if (auth != null)
		{
			auth.addListener(s -> poke());
		}
		submit(() ->
		{
			loadQueue();
			publish();
			flushNow();
		});
	}

	public void stop()
	{
		store = null;
		cancelRetry();
		synchronized (work)
		{
			work.clear();
		}
	}

	/** Config or link changed: re-evaluate whether to send. */
	public void poke()
	{
		submit(() ->
		{
			publish();
			flushNow();
		});
	}

	/**
	 * Entry point for every offer update, real or simulated. Safe to call on the client thread: it only
	 * queues a task for the worker.
	 */
	public void ingest(String account, int slot, OfferSnapshot offer, boolean loggedIn, boolean loginBurst)
	{
		final long now = clock.getAsLong();
		submit(() -> process(account, slot, offer, loggedIn, loginBurst, now));
	}

	// ---- worker ----

	private void submit(Runnable r)
	{
		synchronized (work)
		{
			work.add(r);
			if (draining)
			{
				return;
			}
			draining = true;
		}
		executor.execute(this::drain);
	}

	private void drain()
	{
		for (; ; )
		{
			Runnable r;
			synchronized (work)
			{
				r = work.poll();
				if (r == null)
				{
					draining = false;
					return;
				}
			}
			try
			{
				r.run();
			}
			catch (Throwable e)
			{
				// an Error must not kill the worker: draining would stay true and every later offer would be ignored
				log.warn("Ryurex sync task failed", e);
			}
		}
	}

	/**
	 * Sends fills found in the game's own trade history. Their ids are fixed ("gehist-..."), so sending the same record
	 * twice is harmless on the server. Does nothing while "Send my GE offers" is off.
	 */
	public void sendHistory(List<Fill> fills)
	{
		if (fills == null || fills.isEmpty())
		{
			return;
		}
		submit(() ->
		{
			if (!enabled())
			{
				return;
			}
			queue.add(new ArrayList<>(fills));
			saveQueue();
			flushNow();
		});
	}

	private boolean enabled()
	{
		return config.syncEnabled() && config.sendOffers();
	}

	private void process(String account, int slot, OfferSnapshot offer, boolean loggedIn, boolean loginBurst, long now)
	{
		OfferTracker tracker = trackers.computeIfAbsent(account, this::loadTracker);
		List<Fill> fills = tracker.onOffer(slot, offer, loggedIn, loginBurst, now);
		if (!fills.isEmpty())
		{
			for (Consumer<List<Fill>> l : fillListeners)
			{
				l.accept(fills);
			}
		}
		if (!enabled())
		{
			// Keep the baseline current but remember and send nothing.
			return;
		}
		saveTracker(account, tracker);
		if (!fills.isEmpty())
		{
			queue.add(fills);
			saveQueue();
			log.debug("Ryurex queued {} fill(s), {} waiting", fills.size(), queue.size());
		}
		publish();
		flushNow();
	}

	private void flushNow()
	{
		if (!enabled() || !connected.getAsBoolean())
		{
			return;
		}
		cancelRetry();
		queue.startSend(sender, (batch, result) -> submit(() -> onSent(batch, result)));
	}

	private void onSent(List<Fill> batch, ApiResult<OffersResult> result)
	{
		boolean ok = result.isOk();
		queue.finishSend(batch, ok);
		if (ok)
		{
			retryDelayS = MIN_RETRY_S;
			sentTotal += batch.size();
			lastSync = clock.getAsLong();
			message = "Synced";
			saveQueue();
			publish();
			flushNow();
			return;
		}
		switch (result.getStatus())
		{
			case UNAUTHORIZED:
				message = "Key rejected";
				break;
			case NOT_SENT:
				message = "Waiting for link";
				break;
			default:
				message = "Send failed, retrying";
				scheduleRetry();
				break;
		}
		publish();
	}

	private synchronized void scheduleRetry()
	{
		long delay = retryDelayS;
		retryDelayS = Math.min(MAX_RETRY_S, retryDelayS * 2);
		retryTask = executor.schedule(() -> submit(this::flushNow), delay, TimeUnit.SECONDS);
	}

	private synchronized void cancelRetry()
	{
		if (retryTask != null)
		{
			retryTask.cancel(false);
			retryTask = null;
		}
	}

	private void publish()
	{
		Status next = new Status(enabled(), queue.size(), lastSync, sentTotal, message);
		status = next;
		for (Consumer<Status> l : listeners)
		{
			try
			{
				l.accept(next);
			}
			catch (RuntimeException e)
			{
				log.warn("Ryurex status listener failed", e);
			}
		}
	}

	// ---- persistence (worker thread only) ----

	private void loadQueue()
	{
		StateStore s = store;
		if (s == null)
		{
			return;
		}
		try
		{
			String json = s.read(QUEUE_FILE);
			Fill[] saved = json == null ? null : gson.fromJson(json, Fill[].class);
			if (saved != null)
			{
				queue.add(java.util.Arrays.asList(saved));
			}
		}
		catch (IOException | JsonSyntaxException e)
		{
			log.warn("Ryurex could not read saved fills: {}", e.getClass().getSimpleName());
		}
	}

	private void saveQueue()
	{
		StateStore s = store;
		if (s == null)
		{
			return;
		}
		try
		{
			s.write(QUEUE_FILE, gson.toJson(queue.snapshot()));
		}
		catch (IOException e)
		{
			log.warn("Ryurex could not save fills: {}", e.getClass().getSimpleName());
		}
	}

	private static String slotsFile(String account)
	{
		return "slots-" + account + ".json";
	}

	private OfferTracker loadTracker(String account)
	{
		OfferTracker t = new OfferTracker(account, uuids);
		StateStore s = store;
		if (s == null)
		{
			return t;
		}
		try
		{
			String json = s.read(slotsFile(account));
			if (json != null)
			{
				t.restore(gson.fromJson(json, OfferTracker.SlotState[].class));
			}
		}
		catch (IOException | JsonSyntaxException e)
		{
			log.warn("Ryurex could not read saved slots: {}", e.getClass().getSimpleName());
		}
		return t;
	}

	private void saveTracker(String account, OfferTracker t)
	{
		StateStore s = store;
		if (s == null)
		{
			return;
		}
		try
		{
			s.write(slotsFile(account), gson.toJson(t.exportState()));
		}
		catch (IOException e)
		{
			log.warn("Ryurex could not save slots: {}", e.getClass().getSimpleName());
		}
	}
}
