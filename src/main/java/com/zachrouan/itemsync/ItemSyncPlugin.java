package com.zachrouan.itemsync;

import com.google.gson.Gson;
import com.google.inject.Provides;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.inject.Inject;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.api.EnumComposition;
import net.runelite.api.EnumID;
import net.runelite.api.GameState;
import net.runelite.api.Item;
import net.runelite.api.ItemComposition;
import net.runelite.api.ItemContainer;
import net.runelite.api.Player;
import net.runelite.api.Quest;
import net.runelite.api.QuestState;
import net.runelite.api.WorldType;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.ItemContainerChanged;
import net.runelite.api.events.WidgetLoaded;
import net.runelite.api.gameval.InterfaceID.Questjournal;
import net.runelite.api.gameval.InventoryID;
import net.runelite.api.gameval.ItemID;
import net.runelite.api.gameval.VarbitID;
import net.runelite.api.widgets.Widget;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

@Slf4j
@PluginDescriptor(
	name = "Item Sync",
	description = "Pushes bank, equipment and inventory contents to your own MCP worker",
	tags = {"bank", "inventory", "equipment", "sync", "mcp"}
)
public class ItemSyncPlugin extends Plugin
{
	/**
	 * Bank-open fires a burst of container events; this collapses them into one
	 * upload. The Worker throttles again at 5s as a backstop.
	 */
	private static final int DEBOUNCE_SECONDS = 3;

	/**
	 * Longer wait for the sync triggered by logging in, so the containers have
	 * been populated by the time it reads them.
	 */
	private static final int LOGIN_SYNC_SECONDS = 8;

	/**
	 * How many times a flush may wait for the client to finish logging in
	 * before giving up, so sitting at the login screen does not retry forever.
	 */
	private static final int MAX_FLUSH_RETRIES = 10;

	private static final MediaType JSON = MediaType.parse("application/json");

	/**
	 * Worlds whose item state is not the player's real account, or is temporary.
	 * Syncing from these would overwrite a good snapshot with borrowed gear.
	 */
	private static final Set<WorldType> NON_STANDARD = Collections.unmodifiableSet(EnumSet.of(
		WorldType.TOURNAMENT_WORLD,
		WorldType.BETA_WORLD,
		WorldType.DEADMAN,
		WorldType.PVP_ARENA,
		WorldType.SEASONAL,
		WorldType.FRESH_START_WORLD,
		WorldType.NOSAVE_MODE,
		WorldType.LAST_MAN_STANDING,
		WorldType.QUEST_SPEEDRUNNING
	));

	@Inject
	private Client client;

	@Inject
	private ClientThread clientThread;

	@Inject
	private ItemSyncConfig config;

	@Inject
	private net.runelite.client.game.ItemManager itemManager;

	@Inject
	private OkHttpClient okHttpClient;

	@Inject
	private ScheduledExecutorService executor;

	@Inject
	private Gson gson;

	/** Containers changed since the last upload. Written from the client thread. */
	private final Set<String> dirty = ConcurrentHashMap.newKeySet();

	/**
	 * Contents captured at event time, as [slot][id, quantity].
	 *
	 * The event hands us the container, but the upload happens seconds later
	 * after debouncing. Re-reading the live container at that point loses the
	 * bank entirely when the bank interface has closed in the meantime, so what
	 * the event carried is copied here immediately instead. Ids and quantities
	 * only — name resolution is deferred to the flush.
	 */
	private final Map<String, int[][]> captured = new ConcurrentHashMap<>();

	/**
	 * Rune pouch slots, as RuneLite's own runepouch overlay reads them: the rune
	 * varbit holds an index into enum {@link EnumID#RUNEPOUCH_RUNE}, not an item
	 * id. All six are read and empty slots skipped, so the same code covers the
	 * regular and divine pouches without needing to know which is carried.
	 */
	private static final int[] POUCH_RUNE_VARBITS = {
		VarbitID.RUNE_POUCH_TYPE_1, VarbitID.RUNE_POUCH_TYPE_2, VarbitID.RUNE_POUCH_TYPE_3,
		VarbitID.RUNE_POUCH_TYPE_4, VarbitID.RUNE_POUCH_TYPE_5, VarbitID.RUNE_POUCH_TYPE_6,
	};

	private static final int[] POUCH_AMOUNT_VARBITS = {
		VarbitID.RUNE_POUCH_QUANTITY_1, VarbitID.RUNE_POUCH_QUANTITY_2,
		VarbitID.RUNE_POUCH_QUANTITY_3, VarbitID.RUNE_POUCH_QUANTITY_4,
		VarbitID.RUNE_POUCH_QUANTITY_5, VarbitID.RUNE_POUCH_QUANTITY_6,
	};

	/** Every item id that is a rune pouch, including the Trouver-locked ones. */
	private static final Set<Integer> RUNE_POUCH_IDS = Collections.unmodifiableSet(new HashSet<>(
		Arrays.asList(
			ItemID.BH_RUNE_POUCH,
			ItemID.BH_RUNE_POUCH_TROUVER,
			ItemID.DIVINE_RUNE_POUCH,
			ItemID.DIVINE_RUNE_POUCH_TROUVER)));

	private ScheduledFuture<?> pending;

	/** Consecutive flushes that found the client not yet logged in. */
	private int retries;

	@Provides
	ItemSyncConfig provideConfig(ConfigManager configManager)
	{
		return configManager.getConfig(ItemSyncConfig.class);
	}

	@Override
	protected void shutDown()
	{
		cancelPending();
		dirty.clear();
		captured.clear();
		journal.set(null);
		retries = 0;
	}

	/**
	 * Push equipment once per login.
	 *
	 * Container events only fire on change, so a player who never swaps gear
	 * would never report any: the first snapshot would wait on an unrelated
	 * event that might never come. Inventory rides along as usual, and the bank
	 * is left out because its container is not loaded until a bank is opened.
	 */
	/**
	 * Whether this state genuinely ends the session, such that a different
	 * account could be logged in by the time a pending flush resolves.
	 *
	 * Not every non-{@link GameState#LOGGED_IN} state qualifies: {@code LOADING}
	 * is a routine within-session transition — it fires on map region loads and
	 * on entering or leaving a POH, on the same account, and other RuneLite
	 * plugins rely on exactly that ({@code PohPlugin} listens for it on POH
	 * entry/exit). {@code LOGGING_IN} is part of a normal login rather than a
	 * departure. Treating either as a departure would wipe {@link #captured}
	 * mid-session, reintroducing the "loses the bank entirely" failure that
	 * field exists to prevent (see its own doc comment) — this time with no
	 * retry, since nothing re-dirties the container.
	 */
	static boolean endsSession(GameState state)
	{
		switch (state)
		{
			case LOGIN_SCREEN:
			case LOGIN_SCREEN_AUTHENTICATOR:
			case CONNECTION_LOST:
			case HOPPING:
				return true;
			default:
				return false;
		}
	}

	@Subscribe
	public void onGameStateChanged(GameStateChanged event)
	{
		if (endsSession(event.getGameState()))
		{
			// Logout, a world hop, and connection loss end up here. A journal
			// or captured container snapshot held across that boundary
			// belongs to whichever account was logged in when it was
			// captured, but a pending flush resolves the username lazily at
			// upload time — so surviving the boundary means it ships under
			// the next account's name instead. Clearing both here, not just
			// in shutDown(), closes that window. World hop (HOPPING) keeps
			// the same account, so clearing there is defensive rather than
			// necessary, but it costs only one re-sync on the next bank open
			// and keeps the rule simple to state.
			journal.set(null);
			captured.clear();
			return;
		}

		if (event.getGameState() != GameState.LOGGED_IN)
		{
			return;
		}

		if (config.syncEquipment())
		{
			dirty.add("equipment");
			scheduleFlush(LOGIN_SYNC_SECONDS);
		}
	}

	@Subscribe
	public void onItemContainerChanged(ItemContainerChanged event)
	{
		final int id = event.getContainerId();

		final String container;
		final boolean triggers;

		// Inventory deliberately does not trigger a sync. It changes every few
		// seconds while playing, and each upload spends one of the Worker's
		// 1,000 daily KV writes. It is still captured on every change so it can
		// ride along with the next bank or equipment sync, which is enough for
		// "do I own this" questions.
		if (id == InventoryID.BANK)
		{
			container = "bank";
			triggers = config.syncBank();
		}
		else if (id == InventoryID.WORN)
		{
			container = "equipment";
			triggers = config.syncEquipment();
		}
		else if (id == InventoryID.INV)
		{
			container = "inventory";
			triggers = false;
		}
		else
		{
			return;
		}

		capture(container, event.getItemContainer());

		if (triggers)
		{
			dirty.add(container);
			scheduleFlush(DEBOUNCE_SECONDS);
		}
	}

	/** Copy ids and quantities out of the container while it is still valid. */
	private void capture(String container, ItemContainer itemContainer)
	{
		if (itemContainer == null)
		{
			return;
		}

		final Item[] items = itemContainer.getItems();
		final int[][] raw = new int[items.length][2];

		// Index is the equipment slot, so empty entries are kept rather than
		// compacted away.
		for (int slot = 0; slot < items.length; slot++)
		{
			final Item item = items[slot];
			raw[slot][0] = item == null ? -1 : item.getId();
			raw[slot][1] = item == null ? 0 : item.getQuantity();
		}

		captured.put(container, raw);
	}

	private synchronized void scheduleFlush(int seconds)
	{
		cancelPending();
		retries = 0;
		pending = executor.schedule(this::flush, seconds, TimeUnit.SECONDS);
	}

	/** Reschedule without resetting the retry budget. */
	private synchronized void retryFlush()
	{
		if (retries >= MAX_FLUSH_RETRIES)
		{
			log.debug("item sync: gave up waiting for login after {} attempts", retries);
			return;
		}

		retries++;
		cancelPending();
		pending = executor.schedule(this::flush, LOGIN_SYNC_SECONDS, TimeUnit.SECONDS);
	}

	private synchronized void cancelPending()
	{
		if (pending != null)
		{
			pending.cancel(false);
			pending = null;
		}
	}

	private void flush()
	{
		// Item containers may only be read on the client thread. Building here
		// and posting from the executor keeps the game loop free of network IO.
		clientThread.invoke(() ->
		{
			final ItemSyncPayload payload;
			try
			{
				payload = build();
			}
			catch (Exception e)
			{
				log.warn("item sync: could not build payload", e);
				return;
			}

			if (payload != null)
			{
				executor.execute(() -> post(payload));
			}
		});
	}

	/** Returns null when there is nothing worth sending. */
	private ItemSyncPayload build()
	{
		if (client.getGameState() != GameState.LOGGED_IN)
		{
			// Still dirty, and nothing else is scheduled: without this the
			// pending sync is dropped and waits on an unrelated future event.
			if (!dirty.isEmpty())
			{
				retryFlush();
			}
			return null;
		}

		final Set<WorldType> worldTypes = client.getWorldType();
		if (!Collections.disjoint(worldTypes, NON_STANDARD))
		{
			// Name the offending flags: a false positive here silences every
			// sync, and "not a standard world" alone gives nothing to act on.
			final Set<WorldType> offending = EnumSet.copyOf(worldTypes);
			offending.retainAll(NON_STANDARD);
			log.info("item sync: skipping, world types {} include non-standard {}",
				worldTypes, offending);
			dirty.clear();
			return null;
		}

		log.debug("item sync: world types {}", worldTypes);

		final String username = resolveUsername();
		if (username == null || username.isEmpty())
		{
			return null;
		}

		// Take and clear the dirty set now: any change arriving after this point
		// belongs to the next upload, not this one.
		final List<String> changed = new ArrayList<>(dirty);
		dirty.clear();

		if (changed.isEmpty() && journal.get() == null)
		{
			return null;
		}

		final ItemSyncPayload payload = new ItemSyncPayload();
		payload.username = username;
		payload.timestamp = Instant.now().toString();

		if (changed.contains("bank"))
		{
			List<ItemSyncPayload.Stack> bank = readMerged("bank", InventoryID.BANK);
			if (bank != null)
			{
				payload.put("bank", bank);
			}
		}

		if (changed.contains("equipment"))
		{
			List<ItemSyncPayload.Stack> worn = readEquipment();
			if (worn != null)
			{
				payload.put("equipment", worn);
			}
		}

		// The rider: inventory is never a trigger, but it is cheap to include
		// once an upload is already happening.
		if (config.syncInventory())
		{
			List<ItemSyncPayload.Stack> inventory = readMerged("inventory", InventoryID.INV);
			if (inventory != null)
			{
				payload.put("inventory", inventory);

				// Merging destroys the slot count, so it is taken from the raw
				// slot array that merging read.
				final int[][] raw = snapshotOf("inventory", InventoryID.INV);
				if (raw != null)
				{
					payload.inventory_slots_used = countOccupiedSlots(raw);
					payload.inventory_slots_total = raw.length;
					payload.pouch_contents = readPouch(raw);
				}
			}
		}

		if (config.syncQuestJournal())
		{
			payload.quest_journal = journal.getAndSet(null);
			payload.quests_in_progress = questsInProgress();
		}
		else
		{
			// A journal captured before the toggle was switched off must not
			// survive indefinitely: without this, a journal captured then
			// disabled within the debounce window is never consumed, and
			// re-enabling the toggle days later ships it with captured_at
			// stamped at upload time -- days-old text reported as seconds old.
			journal.set(null);
		}

		return payload.isEmpty() ? null : payload;
	}

	private String resolveUsername()
	{
		final String override = config.usernameOverride().trim();
		if (!override.isEmpty())
		{
			return override;
		}

		final Player local = client.getLocalPlayer();
		return local != null ? local.getName() : null;
	}

	/**
	 * Read a captured container, resolving canonical names and merging stacks
	 * that collapse onto the same item. Noted and un-noted sharks are one item
	 * to a player asking "do I have sharks", so they are summed rather than
	 * listed twice.
	 *
	 * Falls back to the live container when nothing has been captured yet,
	 * which covers a sync triggered before the first change event.
	 */
	private List<ItemSyncPayload.Stack> readMerged(String container, int containerId)
	{
		final int[][] raw = snapshotOf(container, containerId);
		if (raw == null)
		{
			return null;
		}

		final Map<Integer, ItemSyncPayload.Stack> merged = new LinkedHashMap<>();

		for (int[] entry : raw)
		{
			final Integer canonical = canonicalIdOf(entry[0], entry[1]);
			if (canonical == null)
			{
				continue;
			}

			final ItemSyncPayload.Stack existing = merged.get(canonical);
			if (existing != null)
			{
				existing.quantity += entry[1];
				continue;
			}

			final String name = itemManager.getItemComposition(canonical).getName();
			merged.put(canonical, new ItemSyncPayload.Stack(canonical, name, entry[1], null));
		}

		return new ArrayList<>(merged.values());
	}

	/**
	 * Count slots holding something, before any merging.
	 *
	 * This is what "24 of 28 used" means to a player deciding whether a drop will
	 * fit. Empty slots are id -1 from {@link #capture}, and the live-container
	 * fallback agrees, so anything above zero is occupied.
	 */
	static int countOccupiedSlots(int[][] raw)
	{
		int used = 0;
		for (int[] entry : raw)
		{
			if (entry[0] > 0)
			{
				used++;
			}
		}
		return used;
	}

	/**
	 * Read a carried rune pouch's contents.
	 *
	 * The inventory reports a pouch as one opaque item, so its runes are
	 * invisible to anything reading the container alone. Returns null when no
	 * pouch is carried: the varbits keep their last values even when the pouch is
	 * banked, and reporting those as held runes would be a lie.
	 */
	private List<ItemSyncPayload.Stack> readPouch(int[][] inventoryRaw)
	{
		boolean carried = false;
		for (int[] entry : inventoryRaw)
		{
			if (RUNE_POUCH_IDS.contains(entry[0]))
			{
				carried = true;
				break;
			}
		}

		if (!carried)
		{
			return null;
		}

		final EnumComposition runes = client.getEnum(EnumID.RUNEPOUCH_RUNE);
		final List<ItemSyncPayload.Stack> contents = new ArrayList<>();

		for (int slot = 0; slot < POUCH_RUNE_VARBITS.length; slot++)
		{
			final int rune = client.getVarbitValue(POUCH_RUNE_VARBITS[slot]);
			final int amount = client.getVarbitValue(POUCH_AMOUNT_VARBITS[slot]);
			if (rune == 0 || amount <= 0)
			{
				continue;
			}

			final int itemId = runes.getIntValue(rune);
			contents.add(new ItemSyncPayload.Stack(
				itemId, itemManager.getItemComposition(itemId).getName(), amount, null));
		}

		return contents;
	}

	private List<ItemSyncPayload.Stack> readEquipment()
	{
		final int[][] raw = snapshotOf("equipment", InventoryID.WORN);
		if (raw == null)
		{
			return null;
		}

		final List<ItemSyncPayload.Stack> worn = new ArrayList<>();

		// Slots are distinct positions, so these are never merged.
		for (int slot = 0; slot < raw.length; slot++)
		{
			final Integer canonical = canonicalIdOf(raw[slot][0], raw[slot][1]);
			if (canonical == null)
			{
				continue;
			}

			final String name = itemManager.getItemComposition(canonical).getName();
			worn.add(new ItemSyncPayload.Stack(
				canonical, name, raw[slot][1], EquipmentSlots.name(slot)));
		}

		return worn;
	}

	/** What the event captured, or the live container if nothing was captured. */
	private int[][] snapshotOf(String container, int containerId)
	{
		final int[][] raw = captured.get(container);
		if (raw != null)
		{
			return raw;
		}

		final ItemContainer live = client.getItemContainer(containerId);
		if (live == null)
		{
			return null;
		}

		final Item[] items = live.getItems();
		final int[][] copy = new int[items.length][2];
		for (int slot = 0; slot < items.length; slot++)
		{
			copy[slot][0] = items[slot] == null ? -1 : items[slot].getId();
			copy[slot][1] = items[slot] == null ? 0 : items[slot].getQuantity();
		}
		return copy;
	}

	/**
	 * The id to report for an item, or null to skip it.
	 *
	 * Empty slots and bank placeholders are dropped: a placeholder is a reserved
	 * empty slot, and reporting it would claim the player owns an item they
	 * spent. Everything else is canonicalised so noted, placeholdered and worn
	 * variants share one id and one wiki name.
	 */
	private Integer canonicalIdOf(int id, int quantity)
	{
		if (id <= 0 || quantity <= 0)
		{
			return null;
		}

		final ItemComposition raw = itemManager.getItemComposition(id);
		if (raw.getPlaceholderTemplateId() != -1)
		{
			return null;
		}

		return itemManager.canonicalize(id);
	}

	/** Journal line widgets QJ1..QJ210 are consecutive packed ids. */
	private static final int JOURNAL_GROUP = Questjournal.UNIVERSE >>> 16;

	/** One line per widget, so the interface itself bounds the count. */
	static final int MAX_JOURNAL_LINES = 210;

	/** Long enough for any real journal line; short enough to bound the payload. */
	static final int MAX_JOURNAL_LINE_CHARS = 200;

	/**
	 * Keep only lines that carry text, and bound their length. Markup is left
	 * intact: the Worker parses it, so a wrong guess about how the game marks a
	 * completed step costs a deploy rather than a plugin rebuild.
	 */
	static List<String> journalLines(String[] raw)
	{
		final List<String> lines = new ArrayList<>();
		for (String line : raw)
		{
			if (line == null || line.trim().isEmpty())
			{
				continue;
			}
			lines.add(line.length() > MAX_JOURNAL_LINE_CHARS
				? line.substring(0, MAX_JOURNAL_LINE_CHARS)
				: line);
			if (lines.size() >= MAX_JOURNAL_LINES)
			{
				break;
			}
		}
		return lines;
	}

	/** Raw widget text for the open journal, or null when it is not open. */
	private String[] readJournalWidgets()
	{
		final String[] raw = new String[MAX_JOURNAL_LINES];
		for (int i = 0; i < MAX_JOURNAL_LINES; i++)
		{
			final Widget line = client.getWidget(Questjournal.QJ1 + i);
			raw[i] = line == null || line.isHidden() ? null : line.getText();
		}
		return raw;
	}

	/** Journal captured at widget-open time, pending the debounced upload. */
	private final AtomicReference<ItemSyncPayload.Journal> journal = new AtomicReference<>();

	@Subscribe
	public void onWidgetLoaded(WidgetLoaded event)
	{
		if (event.getGroupId() != JOURNAL_GROUP || !config.syncQuestJournal())
		{
			return;
		}

		final Widget title = client.getWidget(Questjournal.TITLE);
		if (title == null)
		{
			return;
		}

		// The title arrives wrapped in colour markup — the client reports
		// "<col=7f0000>While Guthix Sleeps</col>" — while Quest.getName()
		// and the Worker's quest matching both expect a bare name. Strip it
		// here rather than downstream: this plugin needs the clean name
		// itself, to find the Quest constant a few lines below.
		final String name = plainTitle(title.getText());
		if (name.isEmpty())
		{
			return;
		}
		final List<String> lines = journalLines(readJournalWidgets());
		if (lines.isEmpty())
		{
			return;
		}

		// A finished quest's journal adds nothing: completion already comes
		// from Quest.getState, and clicking through old quests is common
		// enough that storing them would spend the write budget for nothing.
		final Quest quest = questNamed(name);
		if (quest != null && quest.getState(client) == QuestState.FINISHED)
		{
			return;
		}

		// Overwrites any journal captured but not yet flushed: the wire schema
		// carries one quest_journal per push, so opening quest B within the
		// debounce window of quest A's journal drops A. Last-open-wins matches
		// the debounce semantics used elsewhere in this class.
		journal.set(new ItemSyncPayload.Journal(name, quest == null ? null : progressVar(quest), lines));
		dirty.add("quest_journal");
		scheduleFlush(DEBOUNCE_SECONDS);
	}

	/**
	 * The journal title without its colour markup.
	 *
	 * Only the title is stripped here. The journal's body lines keep their
	 * markup, because the strike-through tag is what tells the Worker which
	 * steps are already done.
	 */
	static String plainTitle(String raw)
	{
		return raw == null ? "" : raw.replaceAll("<[^>]*>", "").trim();
	}

	/** The Quest constant whose name matches this journal title, or null. */
	private static Quest questNamed(String title)
	{
		for (Quest quest : Quest.values())
		{
			if (quest.getName().equalsIgnoreCase(title))
			{
				return quest;
			}
		}
		return null;
	}

	/** This quest's progress value, or null when it has no mapped var. */
	private Integer progressVar(Quest quest)
	{
		final int var = QuestVars.varOf(quest);
		if (var < 0)
		{
			return null;
		}
		return QuestVars.isVarbit(quest) ? client.getVarbitValue(var) : client.getVarpValue(var);
	}

	/**
	 * Every quest the player has started but not finished, with its progress.
	 *
	 * Walks all 210 quests via {@code Quest.getState}, each of which runs a
	 * client script, on the client thread, on every push. Timed rather than
	 * assumed cheap: `--debug` shows the actual per-push cost in the log.
	 */
	private List<ItemSyncPayload.QuestProgress> questsInProgress()
	{
		final long start = System.nanoTime();
		final Quest[] quests = Quest.values();
		final List<ItemSyncPayload.QuestProgress> open = new ArrayList<>();
		for (Quest quest : quests)
		{
			if (quest.getState(client) == QuestState.IN_PROGRESS)
			{
				open.add(new ItemSyncPayload.QuestProgress(quest.getName(), progressVar(quest)));
			}
		}
		log.debug("item sync: walked {} quest states in {}us", quests.length, (System.nanoTime() - start) / 1000);
		return open;
	}

	private void post(ItemSyncPayload payload)
	{
		final String endpoint = config.endpointUrl().trim();
		final String token = config.syncToken().trim();

		if (endpoint.isEmpty() || token.isEmpty())
		{
			log.debug("item sync: endpoint or token not configured, skipping");
			return;
		}

		final HttpUrl url = HttpUrl.parse(endpoint);
		if (url == null)
		{
			log.warn("item sync: endpoint URL is not valid: {}", endpoint);
			return;
		}

		final Request request = new Request.Builder()
			.url(url)
			.header("X-Sync-Token", token)
			.post(RequestBody.create(JSON, gson.toJson(payload)))
			.build();

		// Never interrupt gameplay: failures are logged and forgotten.
		okHttpClient.newCall(request).enqueue(new Callback()
		{
			@Override
			public void onFailure(Call call, IOException e)
			{
				log.warn("item sync: upload failed", e);
			}

			@Override
			public void onResponse(Call call, Response response)
			{
				try (Response closeable = response)
				{
					if (closeable.isSuccessful())
					{
						log.debug("item sync: sent {} journal={} ({} stacks)",
							payload.containerNames(), payload.journalName(),
							payload.totalStacks());
					}
					else
					{
						log.warn("item sync: worker rejected the upload: HTTP {}", closeable.code());
					}
				}
			}
		});
	}
}
