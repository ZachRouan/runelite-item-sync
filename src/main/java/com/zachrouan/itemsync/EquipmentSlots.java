package com.zachrouan.itemsync;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import net.runelite.api.EquipmentInventorySlot;

/**
 * Readable names for the worn-equipment slot indices.
 *
 * The enum's own names are close but not identical to how players talk: GLOVES
 * is "hands" and BOOTS is "feet", which is what the wiki and the MCP tools use.
 */
public final class EquipmentSlots
{
	private static final Map<Integer, String> NAMES;

	static
	{
		Map<Integer, String> names = new HashMap<>();
		names.put(EquipmentInventorySlot.HEAD.getSlotIdx(), "head");
		names.put(EquipmentInventorySlot.CAPE.getSlotIdx(), "cape");
		names.put(EquipmentInventorySlot.AMULET.getSlotIdx(), "amulet");
		names.put(EquipmentInventorySlot.WEAPON.getSlotIdx(), "weapon");
		names.put(EquipmentInventorySlot.BODY.getSlotIdx(), "body");
		names.put(EquipmentInventorySlot.SHIELD.getSlotIdx(), "shield");
		names.put(EquipmentInventorySlot.ARMS.getSlotIdx(), "arms");
		names.put(EquipmentInventorySlot.LEGS.getSlotIdx(), "legs");
		names.put(EquipmentInventorySlot.HAIR.getSlotIdx(), "hair");
		names.put(EquipmentInventorySlot.GLOVES.getSlotIdx(), "hands");
		names.put(EquipmentInventorySlot.BOOTS.getSlotIdx(), "feet");
		names.put(EquipmentInventorySlot.JAW.getSlotIdx(), "jaw");
		names.put(EquipmentInventorySlot.RING.getSlotIdx(), "ring");
		names.put(EquipmentInventorySlot.AMMO.getSlotIdx(), "ammo");
		NAMES = Collections.unmodifiableMap(names);
	}

	private EquipmentSlots()
	{
	}

	/** Readable slot name, or "slot&lt;n&gt;" if the client grows a slot we do not know. */
	public static String name(int slotIndex)
	{
		String name = NAMES.get(slotIndex);
		return name != null ? name : "slot" + slotIndex;
	}
}
