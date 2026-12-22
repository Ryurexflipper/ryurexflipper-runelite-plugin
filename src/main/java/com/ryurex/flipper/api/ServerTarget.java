package com.ryurex.flipper.api;

import com.ryurex.flipper.RyurexFlipperConfig;
import okhttp3.HttpUrl;

/** Resolves the one backend URL every call uses, and the mode label shown in the panel. */
public final class ServerTarget
{
	private ServerTarget()
	{
	}

	public static String url(RyurexFlipperConfig config)
	{
		RyurexFlipperConfig.ServerMode mode = config.serverMode();
		if (mode == null)
		{
			mode = RyurexFlipperConfig.ServerMode.VPS;
		}
		switch (mode)
		{
			case LOCAL:
				return RyurexFlipperConfig.LOCAL_URL;
			case CUSTOM:
				String custom = config.baseUrl() == null ? "" : config.baseUrl().trim();
				return custom;
			default:
				return RyurexFlipperConfig.VPS_URL;
		}
	}

	public static boolean isLocal(String url)
	{
		HttpUrl parsed = HttpUrl.parse(url == null ? "" : url.trim());
		return parsed != null && RyurexApiClient.isLoopback(parsed.host());
	}

	/** Panel line: "Localhost mode active", "VPS Connected" or "Not connected ...". */
	public static String modeLabel(String url, boolean connected)
	{
		if (url == null || url.trim().isEmpty() || HttpUrl.parse(url.trim()) == null)
		{
			return "Not connected: no valid server URL";
		}
		if (!connected)
		{
			return "Not connected to " + url.trim();
		}
		if (isLocal(url))
		{
			return "Localhost mode active";
		}
		return RyurexFlipperConfig.VPS_URL.equalsIgnoreCase(url.trim().replaceAll("/+$", ""))
			? "VPS Connected" : "Custom server connected";
	}
}
