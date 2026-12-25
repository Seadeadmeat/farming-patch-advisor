package com.farmingpatchadvisor;

import org.junit.Test;
import static org.junit.Assert.*;

public class StabilityTest
{
	@Test
	public void rejectsActionsFromDifferentCharacter()
	{
		CharacterSession session = new CharacterSession();
		session.replace("first");
		CharacterSession.Token first = session.current();
		assertTrue(session.accepts(first, "first"));
		assertFalse(session.accepts(first, "second"));
		session.replace("second");
		assertFalse(session.accepts(first, "first"));
		assertTrue(session.accepts(session.current(), "second"));
	}

	@Test
	public void sameCharacterReloginInvalidatesOldActions()
	{
		CharacterSession session = new CharacterSession();
		session.replace("first");
		CharacterSession.Token first = session.current();
		session.replace(null);
		assertFalse(session.accepts(session.current(), null));
		assertFalse(session.accepts(first, "first"));
		session.replace("first");
		assertFalse(session.accepts(first, "first"));
		assertTrue(session.accepts(session.current(), "first"));
	}

	@Test
	public void refreshRequestedDuringRebuildIsNotLost()
	{
		PanelRefreshState refresh = new PanelRefreshState();
		assertTrue(refresh.pending());
		long started = refresh.begin();
		refresh.request();
		refresh.finish(started);
		assertTrue(refresh.pending());
		refresh.finish(refresh.begin());
		assertFalse(refresh.pending());
	}

	@Test
	public void multipleRefreshesCoalesce()
	{
		PanelRefreshState refresh = new PanelRefreshState();
		refresh.request();
		refresh.request();
		refresh.finish(refresh.begin());
		assertFalse(refresh.pending());
		refresh.request();
		assertTrue(refresh.pending());
	}

	@Test
	public void transientActionsExpireAndRejectBackwardTime()
	{
		assertTrue(PatchTimerManager.actionIsFresh(100, 100, 50));
		assertTrue(PatchTimerManager.actionIsFresh(100, 150, 50));
		assertFalse(PatchTimerManager.actionIsFresh(100, 151, 50));
		assertFalse(PatchTimerManager.actionIsFresh(100, 99, 50));
	}
}
