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
		return containers.isEmpty();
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
}
