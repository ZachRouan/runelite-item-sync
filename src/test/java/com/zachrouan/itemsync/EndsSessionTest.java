package com.zachrouan.itemsync;

import net.runelite.api.GameState;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Pins which {@link GameState} transitions count as ending the session, testable
 * without constructing a {@link net.runelite.api.Client}, in the same shape as
 * {@link ItemSyncPlugin#countOccupiedSlots} and {@link ItemSyncPlugin#journalLines}.
 *
 * {@code LOADING} is the regression this guards against: it is a routine
 * within-session transition (map region loads, entering/leaving a POH) and must
 * not be treated as a departure, or a journal or captured container snapshot
 * would be wiped mid-session for no reason.
 */
public class EndsSessionTest
{
	@Test
	public void treatsTheLoginScreenAsEndingTheSession()
	{
		assertTrue(ItemSyncPlugin.endsSession(GameState.LOGIN_SCREEN));
	}

	@Test
	public void treatsTheAuthenticatorScreenAsEndingTheSession()
	{
		assertTrue(ItemSyncPlugin.endsSession(GameState.LOGIN_SCREEN_AUTHENTICATOR));
	}

	@Test
	public void treatsConnectionLossAsEndingTheSession()
	{
		assertTrue(ItemSyncPlugin.endsSession(GameState.CONNECTION_LOST));
	}

	@Test
	public void treatsWorldHopAsEndingTheSession()
	{
		// Same account, so not strictly necessary, but defensive and simple to
		// state as one rule.
		assertTrue(ItemSyncPlugin.endsSession(GameState.HOPPING));
	}

	@Test
	public void doesNotTreatLoggedInAsEndingTheSession()
	{
		assertFalse(ItemSyncPlugin.endsSession(GameState.LOGGED_IN));
	}

	@Test
	public void doesNotTreatLoadingAsEndingTheSession()
	{
		// The regression: LOADING fires on region loads and POH entry/exit
		// while staying logged into the same account.
		assertFalse(ItemSyncPlugin.endsSession(GameState.LOADING));
	}

	@Test
	public void doesNotTreatLoggingInAsEndingTheSession()
	{
		assertFalse(ItemSyncPlugin.endsSession(GameState.LOGGING_IN));
	}

	@Test
	public void doesNotTreatUnknownAsEndingTheSession()
	{
		assertFalse(ItemSyncPlugin.endsSession(GameState.UNKNOWN));
	}

	@Test
	public void doesNotTreatStartingAsEndingTheSession()
	{
		assertFalse(ItemSyncPlugin.endsSession(GameState.STARTING));
	}
}
