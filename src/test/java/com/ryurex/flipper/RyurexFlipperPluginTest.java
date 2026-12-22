package com.ryurex.flipper;

import net.runelite.client.RuneLite;
import net.runelite.client.externalplugins.ExternalPluginManager;

/** Dev launcher: starts the RuneLite client with this plugin loaded (see the gradle "run" task). */
public class RyurexFlipperPluginTest
{
	public static void main(String[] args) throws Exception
	{
		ExternalPluginManager.loadBuiltin(RyurexFlipperPlugin.class);
		RuneLite.main(args);
	}
}
