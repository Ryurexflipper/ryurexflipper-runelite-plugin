package com.ryurex.flipper.auth;

import com.ryurex.flipper.api.AuthMe;
import lombok.Value;

/** Snapshot of the link between this client and a Ryurex account. Immutable, safe to pass to Swing. */
@Value
public class AuthState
{
	public enum Phase
	{
		SYNC_DISABLED,
		NO_KEY,
		CONNECTING,
		CONNECTED,
		INVALID_KEY,
		OFFLINE,
		ERROR
	}

	Phase phase;
	AuthMe account;
	String message;

	public static AuthState of(Phase phase, String message)
	{
		return new AuthState(phase, null, message);
	}

	public boolean isConnected()
	{
		return phase == Phase.CONNECTED;
	}
}
