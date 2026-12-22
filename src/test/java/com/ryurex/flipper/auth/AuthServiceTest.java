package com.ryurex.flipper.auth;

import com.ryurex.flipper.api.ApiResult;
import com.ryurex.flipper.api.AuthMe;
import org.junit.Test;
import static org.junit.Assert.*;

public class AuthServiceTest
{
	private static AuthMe me(boolean authenticated, String keyId)
	{
		AuthMe m = new AuthMe();
		m.setAuthenticated(authenticated);
		m.setUser("discord_42");
		m.setUserScope("discord_42");
		m.setKeyId(keyId);
		m.setRole("paid");
		return m;
	}

	@Test
	public void authenticatedIsConnected()
	{
		AuthState s = AuthService.toState(ApiResult.ok(me(true, "k_1"), 200));
		assertEquals(AuthState.Phase.CONNECTED, s.getPhase());
		assertEquals("discord_42", s.getAccount().displayName());
	}

	@Test
	public void engineSays200ButNotAuthenticated()
	{
		// /api/v1/auth/me answers 200 with authenticated=false for a wrong key
		assertEquals(AuthState.Phase.INVALID_KEY, AuthService.toState(ApiResult.ok(me(false, ""), 200)).getPhase());
	}

	@Test
	public void localBypassIsFlagged()
	{
		AuthState s = AuthService.toState(ApiResult.ok(me(true, "local-bypass"), 200));
		assertEquals(AuthState.Phase.CONNECTED, s.getPhase());
		assertTrue(s.getAccount().displayName().startsWith("Local dev"));
	}

	@Test
	public void killSwitchAndMinVersionBlockSync()
	{
		AuthMe killed = me(true, "k_1");
		killed.setKillSwitch(true);
		assertEquals(AuthState.Phase.ERROR, AuthService.toState(ApiResult.ok(killed, 200)).getPhase());

		AuthMe newer = me(true, "k_1");
		newer.setMinPluginVersion("9.0.0");
		assertEquals(AuthState.Phase.ERROR, AuthService.toState(ApiResult.ok(newer, 200)).getPhase());

		AuthMe same = me(true, "k_1");
		same.setMinPluginVersion("0.1.0");
		assertEquals(AuthState.Phase.CONNECTED, AuthService.toState(ApiResult.ok(same, 200)).getPhase());
	}

	@Test
	public void versionCompare()
	{
		assertTrue(AuthService.isOlder("0.1.0", "0.2"));
		assertTrue(AuthService.isOlder("0.9.9", "1.0.0"));
		assertFalse(AuthService.isOlder("0.10.0", "0.9.0"));
		assertFalse(AuthService.isOlder("0.1.0", ""));
		assertFalse(AuthService.isOlder("0.1.0", null));
	}

	@Test
	public void failuresMap()
	{
		assertEquals(AuthState.Phase.INVALID_KEY,
			AuthService.toState(ApiResult.<AuthMe>fail(ApiResult.Status.UNAUTHORIZED, 403, "")).getPhase());
		assertEquals(AuthState.Phase.OFFLINE,
			AuthService.toState(ApiResult.<AuthMe>fail(ApiResult.Status.OFFLINE, 0, "")).getPhase());
		assertEquals(AuthState.Phase.ERROR,
			AuthService.toState(ApiResult.<AuthMe>fail(ApiResult.Status.RATE_LIMITED, 429, "")).getPhase());
		assertEquals(AuthState.Phase.ERROR,
			AuthService.toState(ApiResult.<AuthMe>fail(ApiResult.Status.SERVER_ERROR, 500, "Server error 500")).getPhase());
	}
}
