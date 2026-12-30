package com.farmingpatchadvisor;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.runelite.api.coords.WorldPoint;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertEquals;

public class FarmingLoadoutTest
{
	@Test
	public void fullRunIncludesMultipleSeedsForMultiSeedPatches()
	{
		int allotments = FarmRunCatalog.patches().stream()
			.filter(patch -> patch.getPatchType() == PatchType.ALLOTMENT)
			.mapToInt(FarmRunPatch::getPatchCount)
			.sum();
		assertTrue(allotments > 1);
		assertTrue(allotments * CropCatalog.recommend(PatchType.ALLOTMENT, 99).getQuantity() > allotments);
	}

	@Test
	public void plantingReducesOnlyTheStillNeededSide()
	{
		assertEquals(30, FarmingLoadout.stableOwnedSeedCount(30, true, 27));
		assertEquals(30, FarmingLoadout.stableOwnedSeedCount(30, true, 24));
		assertEquals(30, FarmingLoadout.stableOwnedSeedCount(27, true, 30));
		assertEquals(24, FarmingLoadout.stableOwnedSeedCount(30, false, 24));
		assertEquals(27, FarmingLoadout.remainingSeedQuantity(10, 1, 3));
		assertEquals(0, FarmingLoadout.remainingSeedQuantity(10, 10, 3));
	}

	@Test public void readyHerbsFromAnEarlierRunNeedBothSeedAndCompost()
	{
		Instant now = Instant.parse("2026-12-25T23:30:00Z");
		List<FarmRunPatch> route = List.of(herb("Falador"), herb("Catherby"));
		FarmingLoadout.RunProgress progress = FarmingLoadout.buildRunProgress(route,
			List.of(herbTimer(12084, now, true), herbTimer(11062, now.minusSeconds(10), true)), List.of(), now);
		assertEquals(2, FarmingLoadout.remainingSeedQuantity(2, progress.occupied(PatchType.HERB), 1));
		assertEquals(2, FarmingLoadout.remainingCompostQuantity(Map.of(PatchType.HERB, 2), progress, null));
	}

	@Test public void plantingAndConfirmedCompostReduceSeparateRequirementsOnTheActiveRoute()
	{
		Instant now = Instant.parse("2026-12-25T23:30:00Z");
		Instant ready = now.plusSeconds(60);
		List<FarmRunPatch> route = List.of(herb("Falador"), herb("Catherby"));
		PatchTimer otherRoute = herbTimer(10290, ready, true);
		FarmingLoadout.RunProgress planted = FarmingLoadout.buildRunProgress(route,
			List.of(herbTimer(12084, ready, false), otherRoute), List.of(), now);
		assertEquals(1, FarmingLoadout.remainingSeedQuantity(2, planted.occupied(PatchType.HERB), 1));
		assertEquals(2, FarmingLoadout.remainingCompostQuantity(Map.of(PatchType.HERB, 2), planted, null));
		assertEquals(ready.toEpochMilli(), planted.nextHerbReadyAt());
		FarmingLoadout.RunProgress treated = FarmingLoadout.buildRunProgress(route,
			List.of(herbTimer(12084, ready, true), otherRoute), List.of(), now);
		assertEquals(1, FarmingLoadout.remainingCompostQuantity(Map.of(PatchType.HERB, 2), treated, null));
		assertEquals(planted.occupied(PatchType.HERB), treated.occupied(PatchType.HERB));
	}

	@Test public void confirmedCompostBeforePlantingDoesNotConsumeSeedRequirement()
	{
		FarmingLoadout.RunProgress progress = FarmingLoadout.buildRunProgress(List.of(herb("Falador")), List.of(),
			List.of(new PatchTimerManager.ConfirmedCompost(PatchType.HERB, "Falador")), Instant.EPOCH);
		assertEquals(1, FarmingLoadout.remainingSeedQuantity(1, progress.occupied(PatchType.HERB), 1));
		assertEquals(0, FarmingLoadout.remainingCompostQuantity(Map.of(PatchType.HERB, 1), progress, null));
	}

	@Test public void nonCompostablePatchesDoNotAddACompostRequirement()
	{
		FarmingLoadout.RunProgress progress = FarmingLoadout.buildRunProgress(List.of(), List.of(), List.of(), Instant.EPOCH);
		assertEquals(1, FarmingLoadout.remainingCompostQuantity(Map.of(PatchType.HERB, 1, PatchType.ANIMA, 1), progress, null));
	}

	@Test public void seedDibberCanBeTurnedOffForBarbarianPlanting()
	{
		FarmingPatchAdvisorConfig defaults = new FarmingPatchAdvisorConfig() { };
		FarmingPatchAdvisorConfig byHand = new FarmingPatchAdvisorConfig()
		{
			@Override public boolean needsSeedDibber() { return false; }
		};
		assertTrue(FarmingLoadout.needsDibber(defaults, Set.of(PatchType.HERB)));
		assertFalse(FarmingLoadout.needsDibber(defaults, Set.of(PatchType.TREE)));
		assertFalse(FarmingLoadout.needsDibber(byHand, Set.of(PatchType.HERB)));
	}

	private static FarmRunPatch herb(String location) { return new FarmRunPatch(location, "", PatchType.HERB); }

	private static PatchTimer herbTimer(int region, Instant ready, boolean composted)
	{
		WorldPoint location = new WorldPoint((region >> 8) * 64 + 20, (region & 255) * 64 + 20, 0);
		return new PatchTimer(location, PatchType.HERB, CropCatalog.recommend(PatchType.HERB, 99),
			ready.minusSeconds(4800), ready, true, -1, -1, false, false, composted, false);
	}
}
