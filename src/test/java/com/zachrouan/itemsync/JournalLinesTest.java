package com.zachrouan.itemsync;

import java.util.List;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

/**
 * Line extraction takes plain strings rather than widgets so it is testable
 * without a client, in the same shape as {@link ItemSyncPlugin#countOccupiedSlots}.
 */
public class JournalLinesTest
{
	@Test
	public void dropsNullAndBlankWidgets()
	{
		assertEquals(
			List.of("a step"),
			ItemSyncPlugin.journalLines(new String[]{null, "", "   ", "a step", null}));
	}

	@Test
	public void keepsMarkupForTheServerToParse()
	{
		assertEquals(
			List.of("<str>done</str>"),
			ItemSyncPlugin.journalLines(new String[]{"<str>done</str>"}));
	}

	@Test
	public void truncatesAnOverLongLine()
	{
		final char[] many = new char[500];
		java.util.Arrays.fill(many, 'x');
		assertEquals(200, ItemSyncPlugin.journalLines(new String[]{new String(many)}).get(0).length());
	}

	@Test
	public void capsTheLineCount()
	{
		final String[] raw = new String[400];
		java.util.Arrays.fill(raw, "line");
		assertEquals(210, ItemSyncPlugin.journalLines(raw).size());
	}

	/**
	 * The client reports the journal title wrapped in colour markup. Left
	 * unstripped it matches no Quest constant, so every progress var would be
	 * null and no completed quest would ever be skipped.
	 */
	@Test
	public void stripsTheColourMarkupFromATitle()
	{
		assertEquals("While Guthix Sleeps",
			ItemSyncPlugin.plainTitle("<col=7f0000>While Guthix Sleeps</col>"));
	}

	@Test
	public void treatsAnAbsentTitleAsEmpty()
	{
		assertEquals("", ItemSyncPlugin.plainTitle(null));
		assertEquals("", ItemSyncPlugin.plainTitle("<col=7f0000></col>"));
	}
}
