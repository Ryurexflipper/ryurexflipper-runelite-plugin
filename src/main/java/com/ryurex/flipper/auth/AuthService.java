package com.ryurex.flipper.auth;

import com.ryurex.flipper.RyurexFlipperConfig;
import com.ryurex.flipper.api.ServerTarget;
import com.ryurex.flipper.api.ApiResult;
import com.ryurex.flipper.api.AuthMe;
import com.ryurex.flipper.api.RyurexApiClient;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import javax.inject.Inject;
import javax.inject.Singleton;
import lombok.extern.slf4j.Slf4j;
import net.runelite.client.config.ConfigManager;

/**
 * Owns the API-key link. Validates the key against the server, publishes AuthState to listeners,
 * and retries with backoff while the server is unreachable.
 */
@Slf4j
@Singleton
public class AuthService
{
	static final String AUTH_PATH = "api/v1/plugin/ping";
	private static final long MIN_RETRY_S = 15;
	private static final long MAX_RETRY_S = 300;

	private final RyurexApiClient api;
	private final RyurexFlipperConfig config;
	private final ConfigManager configManager;
	private final ScheduledExecutorService executor;

	private final List<Consumer<AuthState>> listeners = new CopyOnWriteArrayList<>();
	/** Each refresh gets a number; answers from older refreshes are ignored. */
	private final AtomicInteger generation = new AtomicInteger();
	private volatile AuthState state = AuthState.of(AuthState.Phase.NO_KEY, "");
	private volatile long retryDelayS = MIN_RETRY_S;
	private ScheduledFuture<?> retryTask;
	/** Key + URL last accepted by the server; lets config-change echoes skip a duplicate request. */
	private volatile String confirmedKey = "";
	private volatile String confirmedUrl = "";

	@Inject
	public AuthService(RyurexApiClient api, RyurexFlipperConfig config, ConfigManager configManager,
		ScheduledExecutorService executor)
	{
		this.api = api;
		this.config = config;
		this.configManager = configManager;
		this.executor = executor;
	}

	public AuthState getState()
	{
		return state;
	}

	public void addListener(Consumer<AuthState> listener)
	{
		listeners.add(listener);
		listener.accept(state);
	}

	public void removeListener(Consumer<AuthState> listener)
	{
		listeners.remove(listener);
	}

	/** Re-validate the stored key unless it is already confirmed. Safe to call from any thread. */
	public void refresh()
	{
		if (state.isConnected() && config.syncEnabled()
			&& confirmedKey.equals(config.apiKey().trim()) && confirmedUrl.equals(ServerTarget.url(config)))
		{
			return;
		}
		// The server URL changed under a key the user agreed to send only to the old server: do not send the
		// key to the new address on our own. Drop the link and ask the user to connect again.
		if (!confirmedUrl.isEmpty() && !confirmedUrl.equals(ServerTarget.url(config)) && !config.apiKey().trim().isEmpty())
		{
			generation.incrementAndGet();
			confirmedKey = "";
			confirmedUrl = "";
			cancelRetry();
			publish(AuthState.of(AuthState.Phase.NO_KEY, "Server URL changed: press Connect to link to the new server"));
			return;
		}
		forceRefresh();
	}

	/** Always re-validate the stored key (Retry button, backoff timer). */
	public void forceRefresh()
	{
		check(config.apiKey(), false);
	}

	/**
	 * Called from the panel's Connect button after the user agreed to the third-party warning.
	 * Saves the key only after the server accepts it.
	 */
	public void connect(String key)
	{
		// Enabling sync fires ConfigChanged, which calls refresh() with the old key. Do it first so the
		// check below gets the newest generation and the stale refresh answer is ignored.
		if (!config.syncEnabled())
		{
			configManager.setConfiguration(RyurexFlipperConfig.GROUP, "syncEnabled", true);
		}
		check(key, true);
	}

	public void disconnect()
	{
		generation.incrementAndGet();
		confirmedKey = "";
		configManager.unsetConfiguration(RyurexFlipperConfig.GROUP, "apiKey");
		cancelRetry();
		publish(AuthState.of(AuthState.Phase.NO_KEY, "Disconnected"));
	}

	public void shutDown()
	{
		generation.incrementAndGet();
		cancelRetry();
		listeners.clear();
	}

	private void check(String key, boolean saveOnSuccess)
	{
		cancelRetry();
		final int gen = generation.incrementAndGet();
		if (!config.syncEnabled() && !saveOnSuccess)
		{
			publish(AuthState.of(AuthState.Phase.SYNC_DISABLED, "Sync is off"));
			return;
		}
		if (key == null || key.trim().isEmpty())
		{
			publish(AuthState.of(AuthState.Phase.NO_KEY, ""));
			return;
		}
		publish(AuthState.of(AuthState.Phase.CONNECTING, "Checking key..."));
		final String trimmed = key.trim();
		api.get(AUTH_PATH, trimmed, AuthMe.class, result ->
		{
			if (gen != generation.get())
			{
				return; // a newer refresh superseded this one
			}
			AuthState next = toState(result);
			if (next.isConnected())
			{
				retryDelayS = MIN_RETRY_S;
				confirmedKey = trimmed;
				confirmedUrl = ServerTarget.url(config);
				if (saveOnSuccess && !trimmed.equals(config.apiKey()))
				{
					configManager.setConfiguration(RyurexFlipperConfig.GROUP, "apiKey", trimmed);
				}
			}
			else if (next.getPhase() == AuthState.Phase.OFFLINE || next.getPhase() == AuthState.Phase.ERROR)
			{
				scheduleRetry();
			}
			if (saveOnSuccess && !next.isConnected())
			{
				// a failed connect attempt must not leave the old saved key looking valid
				confirmedKey = "";
			}
			publish(next);
		});
	}

	/** Pure mapping from an HTTP result to the link state; unit-tested. */
	static AuthState toState(ApiResult<AuthMe> result)
	{
		switch (result.getStatus())
		{
			case OK:
				AuthMe me = result.getValue();
				if (!me.isAuthenticated())
				{
					return AuthState.of(AuthState.Phase.INVALID_KEY, "Key not recognised. Generate a new one with !apikey on Discord.");
				}
				if (me.isKillSwitch())
				{
					return new AuthState(AuthState.Phase.ERROR, me, "Ryurex has paused plugin sync. Retrying later...");
				}
				if (isOlder(RyurexApiClient.VERSION, me.getMinPluginVersion()))
				{
					return new AuthState(AuthState.Phase.ERROR, me, "Plugin is outdated. Please update Ryurex Flipper.");
				}
				return new AuthState(AuthState.Phase.CONNECTED, me, "Connected");
			case UNAUTHORIZED:
				return AuthState.of(AuthState.Phase.INVALID_KEY, "Key rejected. Generate a new one with !apikey on Discord.");
			case OFFLINE:
				return AuthState.of(AuthState.Phase.OFFLINE, "Cannot reach Ryurex. Retrying...");
			case RATE_LIMITED:
				return AuthState.of(AuthState.Phase.ERROR, "Rate limited. Retrying...");
			case NOT_SENT:
				return AuthState.of(AuthState.Phase.ERROR, result.getMessage());
			default:
				return AuthState.of(AuthState.Phase.ERROR, result.getMessage() + ". Retrying...");
		}
	}

	/** True when version a is lower than b (dotted numbers; missing or bad parts count as 0). */
	static boolean isOlder(String a, String b)
	{
		if (b == null || b.trim().isEmpty())
		{
			return false;
		}
		String[] x = a.trim().split("\\.");
		String[] y = b.trim().split("\\.");
		for (int i = 0; i < Math.max(x.length, y.length); i++)
		{
			int xi = i < x.length ? num(x[i]) : 0;
			int yi = i < y.length ? num(y[i]) : 0;
			if (xi != yi)
			{
				return xi < yi;
			}
		}
		return false;
	}

	private static int num(String s)
	{
		try
		{
			return Integer.parseInt(s.replaceAll("[^0-9]", ""));
		}
		catch (NumberFormatException e)
		{
			return 0;
		}
	}

	private synchronized void scheduleRetry()
	{
		long delay = retryDelayS;
		retryDelayS = Math.min(MAX_RETRY_S, retryDelayS * 2);
		retryTask = executor.schedule(this::forceRefresh, delay, TimeUnit.SECONDS);
	}

	private synchronized void cancelRetry()
	{
		if (retryTask != null)
		{
			retryTask.cancel(false);
			retryTask = null;
		}
	}

	private void publish(AuthState next)
	{
		// Phase only: never log the key or the server message.
		log.debug("Ryurex link state: {}", next.getPhase());
		state = next;
		for (Consumer<AuthState> l : listeners)
		{
			try
			{
				l.accept(next);
			}
			catch (RuntimeException e)
			{
				log.warn("Ryurex auth listener failed", e);
			}
		}
	}
}
