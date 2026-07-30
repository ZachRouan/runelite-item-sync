package com.zachrouan.itemsync;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Wire format for POST /ingest/items. Field names are serialised verbatim by
 * Gson, so they must match the Worker's zod schema exactly.
 */
public class ItemSyncPayload
{
	public String username;
	public String timestamp;
	public Map<String, List<Stack>> containers = new LinkedHashMap<>();

	/**
	 * Occupied and total inventory slots.
	 *
	 * The container lists merge stacks by item id, so their length counts item
	 * types rather than slots: four karambwans fill four slots but arrive as one
	 * entry. Slots are counted before merging, and the total comes from the
	 * container itself rather than assuming 28.
	 *
	 * Boxed so Gson omits them when the inventory was not part of the push.
	 */
	public Integer inventory_slots_used;
	public Integer inventory_slots_total;

	/**
	 * Runes inside a carried rune pouch, which the inventory reports as one
	 * opaque item. Read from varbits, so it is only meaningful while a pouch is
	 * actually in the inventory. Null when no pouch is carried.
	 */
	public List<Stack> pouch_contents;

	/** Present only on the push triggered by opening a quest's journal page. */
	public Journal quest_journal;

	/** Sent on every push, so a stored journal's staleness can be detected. */
	public List<QuestProgress> quests_in_progress;

	/** Field names are the wire format: Gson serialises them verbatim. */
	public static final class Journal
	{
		public String quest;
		public Integer progress_var;
		public List<String> lines;

		public Journal(String quest, Integer progress_var, List<String> lines)
		{
			this.quest = quest;
			this.progress_var = progress_var;
			this.lines = lines;
		}
	}

	public static final class QuestProgress
	{
		public String quest;
		public Integer progress_var;

		public QuestProgress(String quest, Integer progress_var)
		{
			this.quest = quest;
			this.progress_var = progress_var;
		}
	}

	/**
	 * One stack of items. {@code slot} is populated for equipment only; Gson
	 * omits null fields, and the Worker's schema marks it optional.
	 */
	public static class Stack
	{
		public int id;
		public String name;
		public int quantity;
		public String slot;

		public Stack(int id, String name, int quantity, String slot)
		{
			this.id = id;
			this.name = name;
			this.quantity = quantity;
			this.slot = slot;
		}
	}

	public void put(String container, List<Stack> items)
	{
		containers.put(container, items);
	}

	public boolean isEmpty()
	{
		return containers.isEmpty()
			&& quest_journal == null
			&& (quests_in_progress == null || quests_in_progress.isEmpty());
	}

	public int totalStacks()
	{
		int total = 0;
		for (List<Stack> items : containers.values())
		{
			total += items.size();
		}
		return total;
	}

	public List<String> containerNames()
	{
		return new ArrayList<>(containers.keySet());
	}

	/**
	 * The quest whose journal this push carries, or null.
	 *
	 * Logged alongside the container names because a journal is otherwise
	 * invisible in the upload log: a journal-only push reports no containers and
	 * no stacks, so there is nothing to tell it apart from a no-op.
	 */
	public String journalName()
	{
		return quest_journal == null ? null : quest_journal.quest;
	}
}
