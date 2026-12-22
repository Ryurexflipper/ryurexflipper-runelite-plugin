package com.ryurex.flipper.tracking;

import com.ryurex.flipper.RyurexFlipperConfig;
import com.ryurex.flipper.api.FlipsResult;
import com.ryurex.flipper.api.RyurexApiClient;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import javax.inject.Inject;
import javax.inject.Singleton;

/**
 * Uploads finished flips that the plugin logged on this computer but never sent (for example because "Send my GE offers"
 * was off when they happened). The server skips any flip it already paired from uploaded fills. Runs only when you press
 * Sync now, and only with offer sending switched on.
 */
@Singleton
public class FlipBackfill
{
	private static final int BATCH = 500;

	private final RyurexApiClient api;
	private final FlipLog flipLog;
	private final RyurexFlipperConfig config;

	@Inject
	public FlipBackfill(RyurexApiClient api, FlipLog flipLog, RyurexFlipperConfig config)
	{
		this.api = api;
		this.flipLog = flipLog;
		this.config = config;
	}

	/** The line shown after an upload; says so when the server kept the flips off the leaderboard. */
	public static String describe(FlipsResult result)
	{
		String line = result.getImported() + " flip(s) uploaded, " + result.getSkipped() + " already there";
		FlipsResult.Leaderboard lb = result.getLeaderboard();
		if (lb != null && !lb.isEligible())
		{
			line += ". Kept local only, not counted for the leaderboard (" + lb.getReason() + ")";
		}
		return line;
	}

	public void run(Consumer<String> done)
	{
		if (!config.syncEnabled() || !config.sendOffers())
		{
			done.accept("flips not uploaded (turn on Send my GE offers)");
			return;
		}
		List<FlipLog.Flip> deleted = flipLog.deletedRecipes();
		if (!deleted.isEmpty())
		{
			api.post("api/v1/plugin/flips/recipe-delete", java.util.Collections.singletonMap("flips", body(deleted)), FlipsResult.class, r ->
			{
				if (r.isOk())
				{
					flipLog.markDeletedSent(deleted);
				}
				upload(done);
			});
			return;
		}
		upload(done);
	}

	private void upload(Consumer<String> done)
	{
		List<FlipLog.Flip> todo = flipLog.unsent(BATCH);
		if (todo.isEmpty())
		{
			done.accept("no new flips to upload");
			return;
		}
		List<Map<String, Object>> body = body(todo);
		api.post("api/v1/plugin/flips", java.util.Collections.singletonMap("flips", body), FlipsResult.class, r ->
		{
			if (!r.isOk() || r.getValue() == null)
			{
				done.accept("flips not uploaded");
				return;
			}
			flipLog.markSent(todo);
			done.accept(describe(r.getValue()));
		});
	}

	private static List<Map<String, Object>> body(List<FlipLog.Flip> todo)
	{
		List<Map<String, Object>> body = new ArrayList<>();
		for (FlipLog.Flip f : todo)
		{
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("item_id", f.itemId);
			m.put("qty", f.qty);
			m.put("buy", f.buy);
			m.put("sell", f.sell);
			m.put("ts", f.ts);
			m.put("account", f.account);
			if (f.manual)
			{
				m.put("manual", true);
			}
			if (f.recipe)
			{
				m.put("recipe", true);
				List<Map<String, Object>> ins = new ArrayList<>();
				if (f.inputs != null)
				{
					for (int[] in : f.inputs)
					{
						Map<String, Object> im = new LinkedHashMap<>();
						im.put("item_id", in[0]);
						im.put("qty", in[1]);
						ins.add(im);
					}
				}
				m.put("inputs", ins);
			}
			body.add(m);
		}
		return body;
	}
}
