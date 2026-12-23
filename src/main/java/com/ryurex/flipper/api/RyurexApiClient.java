package com.ryurex.flipper.api;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.ryurex.flipper.RyurexFlipperConfig;
import java.io.IOException;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import javax.inject.Inject;
import javax.inject.Singleton;
import lombok.extern.slf4j.Slf4j;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Thin async HTTP client for the Ryurex server.
 *
 * Rules (RuneLite Plugin Hub): derived from the injected OkHttpClient and Gson, network only via enqueue
 * (never on the client thread), and the API key is never logged or put into result messages.
 */
@Slf4j
@Singleton
public class RyurexApiClient
{
	public static final String VERSION = "0.1.0";
	public static final String USER_AGENT = "RyurexFlipper/" + VERSION + " (RuneLite)";

	private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");

	private final OkHttpClient http;
	private final Gson gson;
	private final RyurexFlipperConfig config;

	@Inject
	public RyurexApiClient(OkHttpClient okHttpClient, Gson gson, RyurexFlipperConfig config)
	{
		this.http = okHttpClient.newBuilder()
			.connectTimeout(10, TimeUnit.SECONDS)
			.readTimeout(15, TimeUnit.SECONDS)
			.callTimeout(20, TimeUnit.SECONDS)
			.build();
		this.gson = gson;
		this.config = config;
	}

	/** GET using the key stored in config. */
	public <T> void get(String path, Class<T> type, Consumer<ApiResult<T>> callback)
	{
		if (blockedBySyncOff(callback))
		{
			return;
		}
		get(path, config.apiKey(), type, callback);
	}

	/** GET using an explicit key (used by the connect flow before the key is saved). */
	public <T> void get(String path, String apiKey, Class<T> type, Consumer<ApiResult<T>> callback)
	{
		get(path, apiKey, Collections.emptyMap(), "", type, callback);
	}

	/** GET with the stored key, query parameters and an optional ETag (answers NOT_MODIFIED on 304). */
	public <T> void get(String path, Map<String, String> query, String etag, Class<T> type, Consumer<ApiResult<T>> callback)
	{
		if (blockedBySyncOff(callback))
		{
			return;
		}
		get(path, config.apiKey(), query, etag, type, callback);
	}

	private <T> void get(String path, String apiKey, Map<String, String> query, String etag, Class<T> type,
		Consumer<ApiResult<T>> callback)
	{
		String key = apiKey == null ? "" : apiKey.trim();
		if (key.isEmpty())
		{
			callback.accept(ApiResult.fail(ApiResult.Status.NOT_SENT, 0, "No API key set"));
			return;
		}
		HttpUrl base = buildUrl(ServerTarget.url(config), path);
		if (base == null)
		{
			callback.accept(ApiResult.fail(ApiResult.Status.NOT_SENT, 0, "Server URL is not valid"));
			return;
		}
		HttpUrl.Builder ub = base.newBuilder();
		for (Map.Entry<String, String> e : query.entrySet())
		{
			if (e.getValue() != null && !e.getValue().isEmpty())
			{
				ub.addQueryParameter(e.getKey(), e.getValue());
			}
		}
		if (config.f2pOnly() && isListRoute(path))
		{
			ub.setQueryParameter("members", "f2p");
		}
		if (WorldContext.isHardcore() && WorldContext.isWorldRoute(path))
		{
			// Hardcore Worlds have their own economy: ask the server for Hardcore prices
			ub.setQueryParameter("world", WorldContext.world());
		}
		final HttpUrl url = ub.build();

		Request.Builder rb = new Request.Builder()
			.url(url)
			.header("Authorization", "Bearer " + key)
			.header("User-Agent", USER_AGENT)
			.header("Accept", "application/json")
			.get();
		if (etag != null && !etag.isEmpty())
		{
			rb.header("If-None-Match", etag);
		}
		execute(rb.build(), url, type, callback);
	}

	/** The routes that list items and accept a members filter. */
	public static boolean isListRoute(String path)
	{
		String p = path == null ? "" : path;
		return p.endsWith("plugin/market") || p.endsWith("plugin/picks") || p.endsWith("plugin/scan");
	}

	/** POST a JSON body with the stored key. The body is serialised with the injected Gson. */
	public <T> void post(String path, Object body, Class<T> type, Consumer<ApiResult<T>> callback)
	{
		if (blockedBySyncOff(callback))
		{
			return;
		}
		String key = config.apiKey() == null ? "" : config.apiKey().trim();
		if (key.isEmpty())
		{
			callback.accept(ApiResult.fail(ApiResult.Status.NOT_SENT, 0, "No API key set"));
			return;
		}
		HttpUrl url = buildUrl(ServerTarget.url(config), path);
		if (url == null)
		{
			callback.accept(ApiResult.fail(ApiResult.Status.NOT_SENT, 0, "Server URL is not valid"));
			return;
		}
		Request request = new Request.Builder()
			.url(url)
			.header("Authorization", "Bearer " + key)
			.header("User-Agent", USER_AGENT)
			.header("Accept", "application/json")
			.post(RequestBody.create(JSON, gson.toJson(body)))
			.build();
		execute(request, url, type, callback);
	}

	/** Nothing may leave this computer while "Enable Ryurex sync" is off, even with a saved key. */
	private <T> boolean blockedBySyncOff(Consumer<ApiResult<T>> callback)
	{
		if (config.syncEnabled())
		{
			return false;
		}
		callback.accept(ApiResult.fail(ApiResult.Status.NOT_SENT, 0, "Sync is off"));
		return true;
	}

	private <T> void execute(Request request, HttpUrl url, Class<T> type, Consumer<ApiResult<T>> callback)
	{
		http.newCall(request).enqueue(new Callback()
		{
			@Override
			public void onFailure(Call call, IOException e)
			{
				log.debug("Ryurex request to {} failed: {}", url.encodedPath(), e.getClass().getSimpleName());
				callback.accept(ApiResult.fail(ApiResult.Status.OFFLINE, 0, "Cannot reach server"));
			}

			@Override
			public void onResponse(Call call, Response response)
			{
				try (ResponseBody body = response.body())
				{
					if (response.code() == 304)
					{
						callback.accept(ApiResult.fail(ApiResult.Status.NOT_MODIFIED, 304, ""));
						return;
					}
					// Cap what is read so a bad server cannot fill memory; the largest real page is well under 1 MB.
					long declared = body == null ? 0 : body.contentLength();
					if (declared > MAX_BODY_BYTES)
					{
						callback.accept(ApiResult.fail(ApiResult.Status.BAD_RESPONSE, response.code(), "response too large"));
						return;
					}
					String text = body == null ? "" : readCapped(body);
					if (response.code() == 200 && WorldContext.wantsHardcore(url) && !WorldContext.answeredHardcore(text))
					{
						// An older server ignores ?world=hc and answers with main-game prices. Showing those as Hardcore
						// prices would be wrong, so say so instead.
						callback.accept(ApiResult.fail(ApiResult.Status.BAD_RESPONSE, 200,
							"This Ryurex server has no Hardcore prices yet (it needs updating). Pick OSRS, or use a server with Hardcore support."));
						return;
					}
					ApiResult<T> r = parse(response.code(), text, type);
					if (response.code() == 429)
					{
						int wait = 0;
						try
						{
							wait = Integer.parseInt(String.valueOf(response.header("Retry-After")).trim());
						}
						catch (NumberFormatException ignored)
						{
							// no usable Retry-After: the caller falls back to its own interval
						}
						r = ApiResult.rateLimited(429, r.getMessage(), wait);
					}
					String tag = response.header("ETag");
					callback.accept(r.isOk() && tag != null ? ApiResult.ok(r.getValue(), r.getHttpCode(), tag) : r);
				}
				catch (IOException e)
				{
					callback.accept(ApiResult.fail(ApiResult.Status.OFFLINE, response.code(), "Connection dropped"));
				}
			}
		});
	}

	static HttpUrl buildUrl(String baseUrl, String path)
	{
		HttpUrl base = HttpUrl.parse(baseUrl == null ? "" : baseUrl.trim());
		if (base == null)
		{
			return null;
		}
		// The API key travels in a header, so plain http is only allowed to this computer (local engine).
		if (!base.isHttps() && !isLoopback(base.host()))
		{
			return null;
		}
		String clean = path.startsWith("/") ? path.substring(1) : path;
		return base.newBuilder().addPathSegments(clean).build();
	}

	static final long MAX_BODY_BYTES = 2L * 1024 * 1024;

	/** Reads at most MAX_BODY_BYTES (plus one byte to detect overflow) of the response body as UTF-8. */
	static String readCapped(ResponseBody body) throws IOException
	{
		okio.BufferedSource src = body.source();
		okio.Buffer buf = new okio.Buffer();
		long want = MAX_BODY_BYTES + 1;
		while (want > 0)
		{
			long got = src.read(buf, want);
			if (got == -1)
			{
				break;
			}
			want -= got;
		}
		if (buf.size() > MAX_BODY_BYTES)
		{
			throw new IOException("response too large");
		}
		return buf.readUtf8();
	}

	static boolean isLoopback(String host)
	{
		String h = host == null ? "" : host.toLowerCase();
		return h.equals("localhost") || h.equals("::1") || h.matches("127(\\.\\d{1,3}){3}");
	}

	<T> ApiResult<T> parse(int code, String body, Class<T> type)
	{
		if (code == 401 || code == 403)
		{
			return ApiResult.fail(ApiResult.Status.UNAUTHORIZED, code, "API key rejected");
		}
		if (code == 429)
		{
			return ApiResult.fail(ApiResult.Status.RATE_LIMITED, code, "Rate limited, retrying later");
		}
		if (code >= 500)
		{
			return ApiResult.fail(ApiResult.Status.SERVER_ERROR, code, "Server error " + code);
		}
		if (code == 422)
		{
			return ApiResult.fail(ApiResult.Status.BAD_RESPONSE, code, "This Ryurex server does not support that option yet (needs updating)");
		}
		if (code == 404)
		{
			return ApiResult.fail(ApiResult.Status.BAD_RESPONSE, code, "Server has no plugin API yet (Ryurex server needs updating)");
		}
		if (code < 200 || code >= 300)
		{
			return ApiResult.fail(ApiResult.Status.BAD_RESPONSE, code, "Unexpected status " + code);
		}
		try
		{
			T value = gson.fromJson(body, type);
			if (value == null)
			{
				return ApiResult.fail(ApiResult.Status.BAD_RESPONSE, code, "Empty response");
			}
			return ApiResult.ok(value, code);
		}
		catch (JsonParseException e)
		{
			return ApiResult.fail(ApiResult.Status.BAD_RESPONSE, code, "Response was not valid JSON");
		}
	}
}
