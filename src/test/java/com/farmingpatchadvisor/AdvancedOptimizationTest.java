package com.farmingpatchadvisor;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import net.runelite.api.coords.WorldPoint;
import org.junit.Test;

import static org.junit.Assert.*;

public class AdvancedOptimizationTest
{
	private static final WorldPoint PATCH = new WorldPoint(3000, 3200, 0);

	private static PatchTimer timer()
	{
		return new PatchTimer(PATCH, PatchType.ALLOTMENT,
			CropCatalog.findByName(PatchType.ALLOTMENT, "Potato"), Instant.EPOCH, Instant.EPOCH.plusSeconds(2400));
	}

	@Test
	public void repeatedTimerHitsAndMissesReuseResultsUntilInvalidated()
	{
		TimerLookupCache cache = new TimerLookupCache();
		AtomicInteger scans = new AtomicInteger();
		PatchTimer first = timer();
		for (int frame = 0; frame < 600; frame++)
		{
			assertSame(first, cache.find(PATCH, PatchType.ALLOTMENT, 4, () -> {
				scans.incrementAndGet();
				return first;
			}));
			assertNull(cache.find(PATCH, PatchType.HERB, 4, () -> {
				scans.incrementAndGet();
				return null;
			}));
		}
		assertEquals(2, scans.get());
		cache.clear();
		PatchTimer replacement = timer();
		assertSame(replacement, cache.find(PATCH, PatchType.ALLOTMENT, 4, () -> replacement));
		assertSame(replacement, cache.find(PATCH, PatchType.HERB, 4, () -> replacement));
	}

	@Test
	public void timerCacheSeparatesTypeDistancePlaneAndCoordinates()
	{
		TimerLookupCache cache = new TimerLookupCache();
		PatchTimer first = timer();
		assertSame(first, cache.find(PATCH, PatchType.ALLOTMENT, 4, () -> first));
		assertNull(cache.find(PATCH, null, 4, () -> null));
		assertNull(cache.find(PATCH, PatchType.ALLOTMENT, 1, () -> null));
		assertNull(cache.find(new WorldPoint(3000, 3200, 1), PatchType.ALLOTMENT, 4, () -> null));
		assertNull(cache.find(new WorldPoint(3001, 3200, 0), PatchType.ALLOTMENT, 4, () -> null));
		assertSame(first, cache.find(new WorldPoint(3000, 3200, 0), PatchType.ALLOTMENT, 4, () -> null));
	}

	@Test
	public void timerCacheBoundsRetentionDuringTravel()
	{
		TimerLookupCache cache = new TimerLookupCache();
		cache.find(PATCH, null, 1, AdvancedOptimizationTest::timer);
		for (int i = 1; i <= TimerLookupCache.LIMIT; i++)
		{
			cache.find(new WorldPoint(3000 + i, 3200, 0), null, 1, () -> null);
		}
		assertNull(cache.find(PATCH, null, 1, () -> null));
	}

	@Test
	public void footprintEdgesExcludeInteriorSeams()
	{
		List<FarmingPatchOverlay.Edge> edges = FarmingPatchOverlay.boundaryEdges(Set.of(
			new FarmingPatchOverlay.PatchTile(10, 20),
			new FarmingPatchOverlay.PatchTile(11, 20),
			new FarmingPatchOverlay.PatchTile(10, 21),
			new FarmingPatchOverlay.PatchTile(11, 21)));
		assertEquals(8, edges.size());
		for (FarmingPatchOverlay.Edge edge : edges)
		{
			assertFalse(edge.startX == 11 && edge.endX == 11);
			assertFalse(edge.startY == 21 && edge.endY == 21);
		}
		assertEquals(8, FarmingPatchOverlay.boundaryEdges(Set.of(
			new FarmingPatchOverlay.PatchTile(10, 20), new FarmingPatchOverlay.PatchTile(11, 21))).size());
		assertTrue(FarmingPatchOverlay.boundaryEdges(Set.of()).isEmpty());
	}

	@Test
	public void countdownFormatPreservesBoundaryValues()
	{
		assertEquals("00:00", PatchTimerOverlay.formatRemaining(Duration.ofSeconds(-1)));
		assertEquals("00:59", PatchTimerOverlay.formatRemaining(Duration.ofSeconds(59)));
		assertEquals("01:00", PatchTimerOverlay.formatRemaining(Duration.ofSeconds(60)));
		assertEquals("59:59", PatchTimerOverlay.formatRemaining(Duration.ofSeconds(3599)));
		assertEquals("1:00:00", PatchTimerOverlay.formatRemaining(Duration.ofSeconds(3600)));
		assertEquals("23:59:59", PatchTimerOverlay.formatRemaining(Duration.ofSeconds(86399)));
		assertEquals("1d 00:00", PatchTimerOverlay.formatRemaining(Duration.ofSeconds(86400)));
	}
}
