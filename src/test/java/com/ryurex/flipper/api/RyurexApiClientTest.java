package com.ryurex.flipper.api;

import com.google.gson.Gson;
import com.ryurex.flipper.RyurexFlipperConfig;
import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import okhttp3.Interceptor;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.junit.Test;
import static org.junit.Assert.*;

public class RyurexApiClientTest
{
	private static final String KEY = "test-key-abcdefghijklmnopqrstuvwxyz";

	/** Fake server: answers every call with a fixed code/body, or throws, and records the request. */
	private static class FakeServer implements Interceptor
	{
		final int code;
		final String body;
		final boolean fail;
		volatile Request seen;

		FakeServer(int code, String body)
		{
			this(code, body, false);
		}

		FakeServer(int code, String body, boolean fail)
		{
			this.code = code;
			this.body = body;
			this.fail = fail;
		}

		@Override
		public Response intercept(Chain chain) throws IOException
		{
			seen = chain.request();
			if (fail)
			{
				throw new IOException("connect timed out");
			}
			return new Response.Builder()
				.request(chain.request())
				.protocol(Protocol.HTTP_1_1)
				.code(code)
				.message("x")
				.body(ResponseBody.create(MediaType.parse("application/json"), body))
				.build();
		}
	}

	private static RyurexFlipperConfig config(String baseUrl)
	{
		return new RyurexFlipperConfig()
		{
			@Override
			public String apiKey()
			{
				return KEY;
			}

			@Override
			public boolean syncEnabled()
			{
				return true;
			}

			@Override
			public ServerMode serverMode()
			{
				return ServerMode.CUSTOM;
			}

			@Override
			public String baseUrl()
			{
				return baseUrl;
			}
		};
	}

	private static ApiResult<AuthMe> call(FakeServer server, String baseUrl, String key) throws InterruptedException
	{
		OkHttpClient http = new OkHttpClient.Builder().addInterceptor(server).build();
		RyurexApiClient api = new RyurexApiClient(http, new Gson(), config(baseUrl));
		AtomicReference<ApiResult<AuthMe>> out = new AtomicReference<>();
		CountDownLatch done = new CountDownLatch(1);
		api.get("api/v1/plugin/ping", key, AuthMe.class, r ->
		{
			out.set(r);
			done.countDown();
		});
		assertTrue("callback not called", done.await(5, TimeUnit.SECONDS));
		return out.get();
	}

	private static ApiResult<AuthMe> call(FakeServer server) throws InterruptedException
	{
		return call(server, "http://127.0.0.1:3420", KEY);
	}

	@Test
	public void okResponseParsesAndSendsHeaders() throws Exception
	{
		FakeServer s = new FakeServer(200, "{\"authenticated\":true,\"role\":\"paid\",\"user\":\"discord_1\",\"user_scope\":\"discord_1\",\"key_id\":\"k_abc\"}");
		ApiResult<AuthMe> r = call(s);
		assertEquals(ApiResult.Status.OK, r.getStatus());
		assertEquals("discord_1", r.getValue().getUserScope());
		assertEquals("Bearer " + KEY, s.seen.header("Authorization"));
		assertEquals(RyurexApiClient.USER_AGENT, s.seen.header("User-Agent"));
		assertEquals("/api/v1/plugin/ping", s.seen.url().encodedPath());
	}

	@Test
	public void userAgentAvoidsAnubisChallengeWords()
	{
		String ua = RyurexApiClient.USER_AGENT.toLowerCase();
		for (String w : new String[]{"mozilla", "bot", "crawler", "spider", "scraper", "fetcher"})
		{
			assertFalse(w, ua.contains(w));
		}
	}

	@Test
	public void statusCodesMap() throws Exception
	{
		assertEquals(ApiResult.Status.UNAUTHORIZED, call(new FakeServer(401, "{}")).getStatus());
		assertEquals(ApiResult.Status.UNAUTHORIZED, call(new FakeServer(403, "{\"detail\":\"Invalid API key\"}")).getStatus());
		assertEquals(ApiResult.Status.RATE_LIMITED, call(new FakeServer(429, "{}")).getStatus());
		assertEquals(ApiResult.Status.SERVER_ERROR, call(new FakeServer(502, "bad gateway")).getStatus());
		assertEquals(ApiResult.Status.BAD_RESPONSE, call(new FakeServer(404, "{}")).getStatus());
	}

	@Test
	public void malformedJsonIsBadResponse() throws Exception
	{
		assertEquals(ApiResult.Status.BAD_RESPONSE, call(new FakeServer(200, "<html>challenge</html>")).getStatus());
		assertEquals(ApiResult.Status.BAD_RESPONSE, call(new FakeServer(200, "")).getStatus());
	}

	@Test
	public void networkFailureIsOffline() throws Exception
	{
		assertEquals(ApiResult.Status.OFFLINE, call(new FakeServer(0, "", true)).getStatus());
	}

	@Test
	public void blankKeyOrBadUrlSendsNothing() throws Exception
	{
		FakeServer s = new FakeServer(200, "{}");
		assertEquals(ApiResult.Status.NOT_SENT, call(s, "http://127.0.0.1:3420", "  ").getStatus());
		assertEquals(ApiResult.Status.NOT_SENT, call(s, "not a url", KEY).getStatus());
		assertNull(s.seen);
	}

	@Test
	public void keyNeverInResultMessages() throws Exception
	{
		FakeServer[] servers = {
			new FakeServer(403, KEY), new FakeServer(500, KEY), new FakeServer(200, KEY), new FakeServer(0, "", true)};
		for (FakeServer s : servers)
		{
			ApiResult<AuthMe> r = call(s);
			assertFalse(r.toString().contains(KEY));
		}
	}

	@Test
	public void queryAndEtagAreSentAnd304IsNotModified() throws Exception
	{
		FakeServer s = new FakeServer(304, "");
		OkHttpClient http = new OkHttpClient.Builder().addInterceptor(s).build();
		RyurexApiClient api = new RyurexApiClient(http, new Gson(), config("http://127.0.0.1:3420"));
		java.util.Map<String, String> q = new java.util.LinkedHashMap<>();
		q.put("q", "dragon bones");
		q.put("empty", "");
		AtomicReference<ApiResult<MarketPage>> out = new AtomicReference<>();
		CountDownLatch done = new CountDownLatch(1);
		api.get("api/v1/plugin/market", q, "\"abc\"", MarketPage.class, r ->
		{
			out.set(r);
			done.countDown();
		});
		assertTrue(done.await(5, TimeUnit.SECONDS));
		assertEquals(ApiResult.Status.NOT_MODIFIED, out.get().getStatus());
		assertEquals("dragon bones", s.seen.url().queryParameter("q"));
		assertNull("blank params are dropped", s.seen.url().queryParameter("empty"));
		assertEquals("\"abc\"", s.seen.header("If-None-Match"));
	}

	@Test
	public void savedKeyIsNotUsedWhileSyncIsOff()
	{
		FakeServer s = new FakeServer(200, "{}");
		OkHttpClient http = new OkHttpClient.Builder().addInterceptor(s).build();
		RyurexApiClient api = new RyurexApiClient(http, new Gson(), new RyurexFlipperConfig()
		{
			@Override
			public String apiKey()
			{
				return KEY;
			}
		});
		java.util.List<ApiResult.Status> out = new java.util.ArrayList<>();
		// a blocked request answers at once, on this thread
		api.get("api/v1/plugin/ping", AuthMe.class, r -> out.add(r.getStatus()));
		api.get("api/v1/plugin/market", new java.util.HashMap<>(), "", MarketPage.class, r -> out.add(r.getStatus()));
		api.post("api/v1/plugin/blocklist", new java.util.HashMap<>(), Object.class, r -> out.add(r.getStatus()));
		assertEquals(java.util.Collections.nCopies(3, ApiResult.Status.NOT_SENT), out);
		assertNull(s.seen);
	}

	@Test
	public void marketJsonParses() throws Exception
	{
		String body = "{\"total\":776,\"offset\":0,\"built_at\":1,\"rows\":[{\"id\":4151,\"name\":\"Abyssal whip\","
			+ "\"buy\":674190,\"sell\":678845,\"margin_net\":-8921,\"roi_net\":-1.3,\"vol24h\":5440,\"grade\":\"B\"}]}";
		RyurexApiClient api = new RyurexApiClient(new OkHttpClient(), new Gson(), config("http://x"));
		ApiResult<MarketPage> r = api.parse(200, body, MarketPage.class);
		assertTrue(r.isOk());
		assertEquals(776, r.getValue().getTotal());
		assertEquals(-8921, r.getValue().getRows().get(0).getMarginNet());
		assertEquals(5440, r.getValue().getRows().get(0).getVolume());
	}

	@Test
	public void offersAnswerWithRejectedListParses()
	{
		// the server sends a list of refused fills; this once failed to parse and left every fill "waiting" forever
		String body = "{\"status\":\"ok\",\"accepted\":2,\"duplicates\":1,\"rejected\":[{\"uuid\":\"x\",\"error\":\"bad\"}],"
			+ "\"flips_closed\":1,\"server_time\":1}";
		RyurexApiClient api = new RyurexApiClient(new OkHttpClient(), new Gson(), config("http://x"));
		ApiResult<com.ryurex.flipper.tracking.OffersResult> r = api.parse(200, body, com.ryurex.flipper.tracking.OffersResult.class);
		assertTrue(r.isOk());
		assertEquals(2, r.getValue().getAccepted());
		assertEquals(1, r.getValue().getRejected().size());
	}

	@Test
	public void baseUrlWithTrailingSlashOrPathPrefix()
	{
		assertEquals("https://ryurexflipper.bond/api/v1/auth/me",
			RyurexApiClient.buildUrl("https://ryurexflipper.bond/", "api/v1/auth/me").toString());
		assertEquals("http://127.0.0.1:3420/api/v1/auth/me",
			RyurexApiClient.buildUrl("http://127.0.0.1:3420", "/api/v1/auth/me").toString());
	}

	@Test
	public void plainHttpIsOnlyAllowedToThisComputer()
	{
		assertNull(RyurexApiClient.buildUrl("http://ryurexflipper.bond", "api/v1/auth/me"));
		assertNull(RyurexApiClient.buildUrl("http://10.0.0.5:3420", "api/v1/auth/me"));
		assertNotNull(RyurexApiClient.buildUrl("http://localhost:3420", "api/v1/auth/me"));
		assertNotNull(RyurexApiClient.buildUrl("https://ryurexflipper.bond", "api/v1/auth/me"));
	}
}
