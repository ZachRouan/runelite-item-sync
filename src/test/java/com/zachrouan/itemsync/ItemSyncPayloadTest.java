package com.zachrouan.itemsync;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import net.runelite.api.EquipmentInventorySlot;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Guards the contract between this plugin and the Worker's zod schema. The two
 * are written in different languages and validated in different places, so the
 * only thing keeping them aligned is this test plus the round-trip in the
 * project README.
 */
public class ItemSyncPayloadTest
{
	private static final Gson GSON = new Gson();

	private ItemSyncPayload samplePayload()
	{
		ItemSyncPayload payload = new ItemSyncPayload();
		payload.username = "ShinyRockGuy";
		payload.timestamp = "2026-07-27T14:32:05Z";
		payload.put("bank", Arrays.asList(
			new ItemSyncPayload.Stack(1613, "Red topaz", 14, null),
			new ItemSyncPayload.Stack(2355, "Silver bar", 62, null)
		));
		payload.put("inventory", Collections.singletonList(
			new ItemSyncPayload.Stack(995, "Coins", 1842305, null)
		));
		payload.put("equipment", Collections.singletonList(
			new ItemSyncPayload.Stack(4151, "Abyssal whip", 1, "weapon")
		));
		return payload;
	}

	@Test
	public void serialisesTheShapeTheWorkerExpects()
	{
		JsonObject json = new JsonParser().parse(GSON.toJson(samplePayload())).getAsJsonObject();

		assertEquals("ShinyRockGuy", json.get("username").getAsString());
		assertEquals("2026-07-27T14:32:05Z", json.get("timestamp").getAsString());

		JsonObject containers = json.getAsJsonObject("containers");
		assertTrue(containers.has("bank"));
		assertTrue(containers.has("inventory"));
		assertTrue(containers.has("equipment"));

		JsonObject topaz = containers.getAsJsonArray("bank").get(0).getAsJsonObject();
		assertEquals(1613, topaz.get("id").getAsInt());
		assertEquals("Red topaz", topaz.get("name").getAsString());
		assertEquals(14, topaz.get("quantity").getAsInt());
	}

	@Test
	public void omitsSlotForNonEquipmentStacks()
	{
		// The Worker marks slot optional but rejects a null, so Gson's
		// default null-stripping is load-bearing rather than cosmetic.
		JsonObject json = new JsonParser().parse(GSON.toJson(samplePayload())).getAsJsonObject();
		JsonObject containers = json.getAsJsonObject("containers");

		JsonObject banked = containers.getAsJsonArray("bank").get(0).getAsJsonObject();
		assertFalse("bank stacks must not carry a slot", banked.has("slot"));

		JsonObject worn = containers.getAsJsonArray("equipment").get(0).getAsJsonObject();
		assertTrue("equipment stacks must carry a slot", worn.has("slot"));
		assertEquals("weapon", worn.get("slot").getAsString());
	}

	@Test
	public void reportsWhatItIsCarrying()
	{
		ItemSyncPayload payload = samplePayload();
		assertFalse(payload.isEmpty());
		assertEquals(4, payload.totalStacks());
		assertEquals(Arrays.asList("bank", "inventory", "equipment"), payload.containerNames());
		assertTrue(new ItemSyncPayload().isEmpty());
	}

	@Test
	public void mapsEquipmentSlotsToTheNamesTheWikiUses()
	{
		assertEquals("head", EquipmentSlots.name(EquipmentInventorySlot.HEAD.getSlotIdx()));
		assertEquals("weapon", EquipmentSlots.name(EquipmentInventorySlot.WEAPON.getSlotIdx()));
		assertEquals("ring", EquipmentSlots.name(EquipmentInventorySlot.RING.getSlotIdx()));
		assertEquals("ammo", EquipmentSlots.name(EquipmentInventorySlot.AMMO.getSlotIdx()));

		// The enum calls these GLOVES and BOOTS; players and the wiki do not.
		assertEquals("hands", EquipmentSlots.name(EquipmentInventorySlot.GLOVES.getSlotIdx()));
		assertEquals("feet", EquipmentSlots.name(EquipmentInventorySlot.BOOTS.getSlotIdx()));

		// A slot the client grows later must not crash the upload.
		assertEquals("slot99", EquipmentSlots.name(99));
	}

	/**
	 * Writes the serialised payload to build/ so it can be POSTed at a running
	 * Worker, proving the contract against the real endpoint rather than only
	 * against these assertions.
	 */
	@Test
	public void writesASamplePayloadForTheRoundTrip() throws IOException
	{
		Path out = Paths.get("build", "sample-payload.json");
		Files.createDirectories(out.getParent());
		Files.write(out, GSON.toJson(samplePayload()).getBytes(StandardCharsets.UTF_8));
		assertTrue(Files.size(out) > 0);
	}
}
