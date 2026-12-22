package com.ryurex.flipper.tracking;

import com.ryurex.flipper.api.ApiResult;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Fills waiting to reach the server. Not thread-safe: {@link OfferSync} only touches it from its worker.
 * Sends are single-flight and a batch is removed only after the server accepted it, so a crash or a failed
 * send loses nothing (the server ignores a re-sent uuid).
 */
public final class TransactionQueue
{
	public static final int BATCH = 200;
	/** Hard cap so a long offline stretch cannot grow the save file forever; oldest fills go first. */
	public static final int MAX_PENDING = 5000;

	/** Sends one batch; implemented with the HTTP client in production, faked in tests. */
	public interface Sender
	{
		void send(List<Fill> batch, Consumer<ApiResult<OffersResult>> callback);
	}

	private final List<Fill> pending = new ArrayList<>();
	private final Set<String> ids = new HashSet<>();
	private boolean inFlight;

	public void add(List<Fill> fills)
	{
		for (Fill f : fills)
		{
			if (ids.add(f.getUuid()))
			{
				pending.add(f);
			}
		}
		while (pending.size() > MAX_PENDING)
		{
			ids.remove(pending.remove(0).getUuid());
		}
	}

	public int size()
	{
		return pending.size();
	}

	public List<Fill> snapshot()
	{
		return new ArrayList<>(pending);
	}

	public boolean isInFlight()
	{
		return inFlight;
	}

	/**
	 * Start sending the next batch. Returns false when nothing was started (empty or already sending).
	 * {@code done} gets the batch and the server answer on whichever thread the sender calls back on.
	 */
	public boolean startSend(Sender sender, java.util.function.BiConsumer<List<Fill>, ApiResult<OffersResult>> done)
	{
		if (inFlight || pending.isEmpty())
		{
			return false;
		}
		List<Fill> batch = new ArrayList<>(pending.subList(0, Math.min(BATCH, pending.size())));
		inFlight = true;
		sender.send(batch, result -> done.accept(batch, result));
		return true;
	}

	/** Call (on the owner's worker) once the answer to {@link #startSend} arrived. */
	public void finishSend(List<Fill> batch, boolean accepted)
	{
		inFlight = false;
		if (accepted)
		{
			for (Fill f : batch)
			{
				ids.remove(f.getUuid());
			}
			pending.removeAll(batch);
		}
	}

	public void clear()
	{
		pending.clear();
		ids.clear();
		inFlight = false;
	}
}
