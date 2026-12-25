package com.farmingpatchadvisor;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;

import static com.farmingpatchadvisor.FarmRunSnapshot.Section.*;
import static org.junit.Assert.*;

public class FarmRunSnapshotTest
{
	@Test
	public void unchangedBankItemsReuseOneCalculation()
	{
		FarmRunSnapshot snapshot = new FarmRunSnapshot(1, 2, 3, 4, null, FarmRunFilter.ALL, 70);
		AtomicInteger builds = new AtomicInteger();
		for (int i = 0; i < 12000; i++)
		{
			Set<Integer> ids = snapshot.get(BANK_FILTER, () ->
			{
				builds.incrementAndGet();
				return Set.of(1, 2, 3);
			});
			assertTrue(ids.contains(2));
			assertFalse(ids.contains(4));
		}
		assertEquals(1, builds.get());
	}

	@Test
	public void everyStateInputInvalidatesTheSnapshot()
	{
		FarmRunSnapshot snapshot = new FarmRunSnapshot(1, 2, 3, 4, null, FarmRunFilter.ALL, 70);
		assertTrue(snapshot.matches(1, 2, 3, 4, null, FarmRunFilter.ALL, 70));
		assertFalse(snapshot.matches(2, 2, 3, 4, null, FarmRunFilter.ALL, 70));
		assertFalse(snapshot.matches(1, 3, 3, 4, null, FarmRunFilter.ALL, 70));
		assertFalse(snapshot.matches(1, 2, 4, 4, null, FarmRunFilter.ALL, 70));
		assertFalse(snapshot.matches(1, 2, 3, 5, null, FarmRunFilter.ALL, 70));
		assertFalse(snapshot.matches(1, 2, 3, 4, new FarmingContract("test", null), FarmRunFilter.ALL, 70));
		assertFalse(snapshot.matches(1, 2, 3, 4, null, FarmRunFilter.HERB, 70));
		assertFalse(snapshot.matches(1, 2, 3, 4, null, FarmRunFilter.ALL, 71));
	}

	@Test
	public void independentSectionsAreLazyAndCanBuildDependencies()
	{
		FarmRunSnapshot snapshot = new FarmRunSnapshot(1, 2, 3, 4, null, FarmRunFilter.ALL, 70);
		AtomicInteger count = new AtomicInteger();
		List<Integer> checklist = snapshot.get(RUN_CHECKLIST,
			() -> List.copyOf(snapshot.get(BANK_FILTER, () ->
			{
				count.incrementAndGet();
				return Set.of(1);
			})));
		assertEquals(List.of(1), checklist);
		assertEquals(Set.of(1), snapshot.get(BANK_FILTER, () -> { fail("Rebuilt"); return Set.of(); }));
		assertEquals(1, count.get());
	}

	@Test
	public void highlightPreservesDirectAndCanonicalMatching()
	{
		FarmingLoadout.HighlightItems items = new FarmingLoadout.HighlightItems(
			Map.of(), Map.of(), Set.of(10), Set.of(20));
		assertTrue(items.isRequired(10, 99));
		assertTrue(items.isRequired(21, 20));
		assertFalse(items.isRequired(21, 99));
		assertFalse(items.isRequired(99, 10));
		assertFalse(items.isCrop(10, false));
	}

	@Test
	public void bankAndSeedVaultCropRecommendationsStaySeparate()
	{
		Crop herb = CropCatalog.recommend(PatchType.HERB, 99);
		Crop tree = CropCatalog.recommend(PatchType.TREE, 99);
		FarmingLoadout.HighlightItems items = new FarmingLoadout.HighlightItems(
			Map.of(herb.getItemId(), herb), Map.of(tree.getItemId(), tree), Set.of(), Set.of());
		assertTrue(items.isCrop(herb.getItemId(), false));
		assertFalse(items.isCrop(herb.getItemId(), true));
		assertTrue(items.isCrop(tree.getItemId(), true));
		assertFalse(items.isCrop(tree.getItemId(), false));
	}

	@Test
	public void aNewGenerationBuildsFreshData()
	{
		FarmRunSnapshot first = new FarmRunSnapshot(1, 2, 3, 4, null, FarmRunFilter.ALL, 70);
		FarmRunSnapshot second = new FarmRunSnapshot(2, 2, 3, 4, null, FarmRunFilter.ALL, 70);
		assertEquals(Set.of(1), first.get(BANK_FILTER, () -> Set.of(1)));
		assertEquals(Set.of(2), second.get(BANK_FILTER, () -> Set.of(2)));
		assertEquals(Set.of(1), first.get(BANK_FILTER, () -> Set.of(3)));
	}


	@Test
	public void highlightSnapshotDoesNotRetainMutableInputs()
	{
		Set<Integer> direct = new java.util.HashSet<>(Set.of(10));
		FarmingLoadout.HighlightItems items = new FarmingLoadout.HighlightItems(Map.of(), Map.of(), direct, Set.of());
		direct.clear();
		assertTrue(items.isRequired(10, 10));
	}
}
