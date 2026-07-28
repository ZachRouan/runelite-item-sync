package com.zachrouan.itemsync;

import net.runelite.client.RuneLite;
import net.runelite.client.externalplugins.ExternalPluginManager;

/**
 * Developer-mode launcher. Starts a RuneLite client with this plugin registered
 * as a builtin, which is how the plugin is run during development and the only
 * way to run it at all when the Jagex Launcher is in use — the launcher sets
 * runelite.launcher.version, which disables developer mode and therefore
 * sideloading.
 *
 * Run with: ./gradlew run
 */
public class ItemSyncPluginTest
{
	@SuppressWarnings("unchecked")
	public static void main(String[] args) throws Exception
	{
		ExternalPluginManager.loadBuiltin(ItemSyncPlugin.class);
		RuneLite.main(args);
	}
}
