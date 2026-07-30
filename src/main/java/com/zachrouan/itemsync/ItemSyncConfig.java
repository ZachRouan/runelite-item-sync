package com.zachrouan.itemsync;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.ConfigSection;

@ConfigGroup(ItemSyncConfig.GROUP)
public interface ItemSyncConfig extends Config
{
	String GROUP = "itemsync";

	@ConfigSection(
		name = "Connection",
		description = "Where snapshots are sent",
		position = 0
	)
	String connectionSection = "connection";

	@ConfigSection(
		name = "What to sync",
		description = "Which containers are included",
		position = 1
	)
	String containersSection = "containers";

	@ConfigItem(
		keyName = "endpointUrl",
		name = "Endpoint URL",
		description = "Full URL to POST snapshots to. Leave blank to disable all uploads.",
		position = 0,
		section = connectionSection
	)
	default String endpointUrl()
	{
		return "";
	}

	@ConfigItem(
		keyName = "syncToken",
		name = "Sync token",
		description = "Sent as the X-Sync-Token header so your endpoint can verify the request. Leave blank to disable all uploads.",
		position = 1,
		section = connectionSection,
		secret = true
	)
	default String syncToken()
	{
		return "";
	}

	@ConfigItem(
		keyName = "usernameOverride",
		name = "Username override",
		description = "Leave blank to use the logged-in display name.",
		position = 2,
		section = connectionSection
	)
	default String usernameOverride()
	{
		return "";
	}

	@ConfigItem(
		keyName = "syncBank",
		name = "Sync bank",
		description = "Send bank contents when the bank changes.",
		position = 0,
		section = containersSection
	)
	default boolean syncBank()
	{
		return true;
	}

	@ConfigItem(
		keyName = "syncEquipment",
		name = "Sync equipment",
		description = "Send worn equipment when it changes.",
		position = 1,
		section = containersSection
	)
	default boolean syncEquipment()
	{
		return true;
	}

	@ConfigItem(
		keyName = "syncInventory",
		name = "Include inventory",
		description =
			"Include the inventory alongside a bank or equipment sync. Inventory changes do not "
				+ "trigger a sync on their own: they fire constantly while playing, which would mean "
				+ "near-continuous uploads for no real benefit.",
		position = 2,
		section = containersSection
	)
	default boolean syncInventory()
	{
		return true;
	}

	@ConfigItem(
		keyName = "syncQuestJournal",
		name = "Sync quest journal",
		description =
			"Send a quest's journal text when you open its page in the quest journal, so tools "
				+ "can read your current objective in the game's own words.",
		position = 3,
		section = containersSection
	)
	default boolean syncQuestJournal()
	{
		return true;
	}
}
