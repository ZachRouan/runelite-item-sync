package com.zachrouan.itemsync;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

/**
 * The slot counter exists because the payload's item lists merge stacks by item
 * id: four karambwans fill four inventory slots but arrive as a single entry, so
 * the list length silently under-reports occupancy. Counting happens on the raw
 * slot array, before any merging.
 */
public class InventorySlotsTest
{
	/** Empty slots as {@code capture} records them: id -1, quantity 0. */
	private static int[][] slots(int[]... entries)
	{
		final int[][] raw = new int[28][2];
		for (int slot = 0; slot < raw.length; slot++)
		{
			raw[slot][0] = -1;
			raw[slot][1] = 0;
		}
		for (int i = 0; i < entries.length; i++)
		{
			raw[i] = entries[i];
		}
		return raw;
	}

	@Test
	public void countsEachOccupiedSlotSeparately()
	{
		// Four separate karambwan slots, which merging would report as one entry.
		final int[][] raw = slots(
			new int[]{3144, 1},
			new int[]{3144, 1},
			new int[]{3144, 1},
			new int[]{3144, 1});

		assertEquals(4, ItemSyncPlugin.countOccupiedSlots(raw));
	}

	@Test
	public void countsAStackableItemAsOneSlot()
	{
		assertEquals(1, ItemSyncPlugin.countOccupiedSlots(slots(new int[]{995, 20000})));
	}

	@Test
	public void countsAnEmptyInventoryAsZero()
	{
		assertEquals(0, ItemSyncPlugin.countOccupiedSlots(slots()));
	}

	@Test
	public void countsAFullInventory()
	{
		final int[][] raw = new int[28][2];
		for (int slot = 0; slot < raw.length; slot++)
		{
			raw[slot][0] = 3144;
			raw[slot][1] = 1;
		}
		assertEquals(28, ItemSyncPlugin.countOccupiedSlots(raw));
	}

	@Test
	public void treatsIdZeroAsEmpty()
	{
		// The live-container fallback can report 0 rather than -1 for a gap.
		assertEquals(1, ItemSyncPlugin.countOccupiedSlots(
			slots(new int[]{0, 0}, new int[]{995, 5})));
	}
}
