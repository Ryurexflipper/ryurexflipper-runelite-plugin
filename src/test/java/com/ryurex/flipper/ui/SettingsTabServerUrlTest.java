package com.ryurex.flipper.ui;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

public class SettingsTabServerUrlTest
{
	@Test
	public void loopbackHostsAreRecognised()
	{
		assertTrue(SettingsTab.isLoopbackUrl("http://127.0.0.1:3420"));
		assertTrue(SettingsTab.isLoopbackUrl("http://localhost:3420"));
		assertTrue(SettingsTab.isLoopbackUrl("http://[::1]:3420"));
	}

	@Test
	public void otherHostsAreNot()
	{
		assertFalse(SettingsTab.isLoopbackUrl("http://ryurexflipper.bond"));
		assertFalse(SettingsTab.isLoopbackUrl("http://127.0.0.1.evil.example"));
		assertFalse(SettingsTab.isLoopbackUrl("not a url"));
	}
}
