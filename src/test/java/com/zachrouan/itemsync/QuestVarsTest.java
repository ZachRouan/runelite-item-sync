package com.zachrouan.itemsync;

import java.util.HashSet;
import java.util.Set;
import net.runelite.api.Quest;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

/**
 * The table is a hand-checked port, so its integrity is asserted at build time:
 * a quest added to the client without a var here would otherwise report no
 * progress silently.
 */
public class QuestVarsTest
{
	@Test
	public void everyQuestIsEitherMappedOrExplicitlyExcluded()
	{
		final Set<Quest> unaccounted = new HashSet<>();
		for (Quest quest : Quest.values())
		{
			if (QuestVars.varOf(quest) < 0 && !QuestVars.UNMAPPED.contains(quest))
			{
				unaccounted.add(quest);
			}
		}
		assertEquals("quests with neither a var nor an exclusion", java.util.Collections.emptySet(), unaccounted);
	}

	@Test
	public void excludedQuestsHaveNoVar()
	{
		for (Quest quest : QuestVars.UNMAPPED)
		{
			assertEquals(quest.getName(), -1, QuestVars.varOf(quest));
		}
	}

	@Test
	public void coversTheExpectedNumberOfQuests()
	{
		int mapped = 0;
		for (Quest quest : Quest.values())
		{
			if (QuestVars.varOf(quest) >= 0)
			{
				mapped++;
			}
		}
		assertEquals(204, mapped);
		assertEquals(6, QuestVars.UNMAPPED.size());
	}

	@Test
	public void mapsKnownQuestsToTheirVars()
	{
		assertEquals(net.runelite.api.gameval.VarbitID.WGS, QuestVars.varOf(Quest.WHILE_GUTHIX_SLEEPS));
		assertTrue(QuestVars.isVarbit(Quest.WHILE_GUTHIX_SLEEPS));

		// A varplayer-backed quest, read by a different accessor.
		assertEquals(29, QuestVars.varOf(Quest.COOKS_ASSISTANT));
		assertNotEquals(true, QuestVars.isVarbit(Quest.COOKS_ASSISTANT));
	}
}
