package com.ryurex.flipper.tracking;

import com.ryurex.flipper.api.ApiResult;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.IntSupplier;

/**
 * Sends a long list of changes to the server a chunk at a time: the first chunk at once, then one chunk per
 * interval on the scheduled executor (no waiting on any thread). A 429 waits for Retry-After (or the interval) and
 * retries the same chunk, up to {@link #MAX_RETRIES} times, then stops and reports. Only one run at a time.
 */
final class ChunkedSync<T>
{
	static final int MAX_RETRIES = 3;

	/** Sends one chunk through a bulk action ("add_many" / "remove_many"). */
	interface Poster<T>
	{
		void post(String action, List<T> items, Consumer<ApiResult<Object>> callback);
	}

	private static final class Chunk<T>
	{
		final String action;
		final List<T> items;

		Chunk(String action, List<T> items)
		{
			this.action = action;
			this.items = items;
		}
	}

	private final ScheduledExecutorService executor;
	private final IntSupplier chunkSize;
	private final IntSupplier intervalSec;
	private final AtomicBoolean running = new AtomicBoolean();
	private volatile String status = "";

	ChunkedSync(ScheduledExecutorService executor, IntSupplier chunkSize, IntSupplier intervalSec)
	{
		this.executor = executor;
		this.chunkSize = chunkSize;
		this.intervalSec = intervalSec;
	}

	boolean isRunning()
	{
		return running.get();
	}

	/** Latest progress text, e.g. "Blocklist syncing 300/767", or "" when idle. */
	String status()
	{
		return status;
	}

	/** Claims the single run slot. Returns false when a run is already going. */
	boolean tryClaim()
	{
		return running.compareAndSet(false, true);
	}

	void release()
	{
		running.set(false);
		status = "";
	}

	static <T> List<List<T>> split(List<T> all, int size)
	{
		List<List<T>> out = new ArrayList<>();
		int step = Math.max(1, size);
		for (int i = 0; i < all.size(); i += step)
		{
			out.add(new ArrayList<>(all.subList(i, Math.min(all.size(), i + step))));
		}
		return out;
	}

	/**
	 * Sends the adds then the removes. The run slot must already be claimed; it is released before {@code done} is
	 * called. {@code progress} (may be null) and {@code done} are called from executor or HTTP threads.
	 */
	void run(String label, List<T> adds, List<T> removes, Poster<T> poster, Consumer<String> progress, Consumer<String> done)
	{
		List<Chunk<T>> chunks = new ArrayList<>();
		for (List<T> c : split(adds, chunkSize.getAsInt()))
		{
			chunks.add(new Chunk<>("add_many", c));
		}
		for (List<T> c : split(removes, chunkSize.getAsInt()))
		{
			chunks.add(new Chunk<>("remove_many", c));
		}
		int total = adds.size() + removes.size();
		if (chunks.isEmpty())
		{
			release();
			done.accept("nothing to send");
			return;
		}
		report(label, 0, total, progress);
		step(label, chunks, 0, 0, total, 0, poster, progress, done);
	}

	private void step(String label, List<Chunk<T>> chunks, int index, int sent, int total, int retries, Poster<T> poster,
		Consumer<String> progress, Consumer<String> done)
	{
		Chunk<T> chunk = chunks.get(index);
		try
		{
			poster.post(chunk.action, chunk.items, r ->
			{
				if (r.isOk())
				{
					int now = sent + chunk.items.size();
					report(label, now, total, progress);
					if (index + 1 >= chunks.size())
					{
						finish(done, "sent " + now + "/" + total);
						return;
					}
					schedule(() -> step(label, chunks, index + 1, now, total, 0, poster, progress, done), intervalSec.getAsInt());
				}
				else if (r.getStatus() == ApiResult.Status.RATE_LIMITED)
				{
					if (retries >= MAX_RETRIES)
					{
						finish(done, "stopped by rate limit after " + sent + "/" + total + ", click Sync again later");
						return;
					}
					int wait = r.getRetryAfterSec() > 0 ? r.getRetryAfterSec() : intervalSec.getAsInt();
					status = label + " rate limited, retrying in " + wait + "s (" + sent + "/" + total + ")";
					if (progress != null)
					{
						progress.accept(status);
					}
					schedule(() -> step(label, chunks, index, sent, total, retries + 1, poster, progress, done), wait);
				}
				else
				{
					finish(done, "stopped at " + sent + "/" + total + " (" + describe(r) + ")");
				}
			});
		}
		catch (RuntimeException e)
		{
			finish(done, "stopped at " + sent + "/" + total + " (" + e.getClass().getSimpleName() + ")");
		}
	}

	private static String describe(ApiResult<Object> r)
	{
		String m = r.getMessage();
		return m == null || m.isEmpty() ? r.getStatus().name().toLowerCase(java.util.Locale.ROOT) : m;
	}

	private void schedule(Runnable task, int delaySec)
	{
		try
		{
			executor.schedule(task, Math.max(1, delaySec), TimeUnit.SECONDS);
		}
		catch (java.util.concurrent.RejectedExecutionException e)
		{
			release();
		}
	}

	private void report(String label, int sent, int total, Consumer<String> progress)
	{
		status = label + " syncing " + sent + "/" + total;
		if (progress != null)
		{
			progress.accept(status);
		}
	}

	private void finish(Consumer<String> done, String summary)
	{
		release();
		done.accept(summary);
	}
}
