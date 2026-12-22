package com.ryurex.flipper.api;

import com.google.gson.annotations.SerializedName;
import lombok.Data;

/** Response of GET /api/v1/plugin/ping on the Ryurex engine (identity + server policy). */
@Data
public class AuthMe
{
	private boolean authenticated;
	private String role;
	private String user;
	@SerializedName("user_scope")
	private String userScope;
	@SerializedName("key_id")
	private String keyId;
	@SerializedName("min_plugin_version")
	private String minPluginVersion;
	@SerializedName("kill_switch")
	private boolean killSwitch;

	/** The local engine lets localhost through without checking the key. */
	public boolean isLocalBypass()
	{
		return "local-bypass".equals(keyId) || "local-open".equals(keyId);
	}

	/** Human-readable account name for the panel. */
	public String displayName()
	{
		if (isLocalBypass())
		{
			return "Local dev (key not checked)";
		}
		if (user != null && !user.isEmpty())
		{
			return user;
		}
		return userScope != null ? userScope : "unknown";
	}
}
