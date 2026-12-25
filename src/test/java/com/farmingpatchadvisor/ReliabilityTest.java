package com.farmingpatchadvisor;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import net.runelite.api.coords.WorldPoint;
import org.junit.Test;

import static org.junit.Assert.*;

public class ReliabilityTest
{
	private static final Crop POTATO = CropCatalog.findByName(PatchType.ALLOTMENT, "Potato");
	private static final WorldPoint PATCH = new WorldPoint(3000, 3200, 0);

	private static String legacyTimer()
	{
		return "3000,3200,0,ALLOTMENT," + POTATO.getItemId() + ",1000,2401000";
	}

	@Test
	public void legacyTimersLoadWithoutLosingTheirTimestamps()
	{
		PatchTimer timer = FarmingSaveCodec.timer(legacyTimer());
		assertEquals(PATCH, timer.getPatchLocation());
		assertEquals(POTATO, timer.getCrop());
		assertTrue(timer.isPlantedTimer());
		assertEquals(Instant.ofEpochMilli(2401000), timer.getReadyAt());
		assertEquals(-1, timer.getObservedStage());
	}

	@Test
	public void mixedTimerRecordsKeepValidEntries()
	{
		SavedRecords.Result<PatchTimer> result = SavedRecords.decode(legacyTimer() + ";broken;"
			+ legacyTimer().replace("3000,", "3005,"), FarmingSaveCodec::timer);
		assertEquals(2, result.valid.size());
		assertEquals(1, result.rejected);
	}

	@Test
	public void rejectsMismatchedCropAndBrokenFields()
	{
		String[] invalid = {legacyTimer().replace("ALLOTMENT", "HERB"),
			legacyTimer().replace(",0,ALLOTMENT", ",4,ALLOTMENT"), legacyTimer() + ",I,2",
			legacyTimer() + ",I,5,2", legacyTimer().replace("2401000", "999"),
			legacyTimer() + ",?,1,5", legacyTimer() + ",I,1,5,?"};
		for (String record : invalid)
		{
			assertEquals(record, 1, SavedRecords.decode(record, FarmingSaveCodec::timer).rejected);
		}
	}

	@Test
	public void timerRoundTripPreservesAllStatusAndCareFields()
	{
		for (String status : List.of("A", "D", "S", "K"))
		{
			String input = legacyTimer() + ",I,2,5," + status + ",C,W";
			PatchTimer timer = FarmingSaveCodec.timer(input);
			assertEquals(input, FarmingSaveCodec.timerRecord(timer));
			assertTrue(timer.isWatered());
			assertTrue(timer.isCompostApplied());
		}
	}

	@Test
	public void completedAndUnhealthyLegacyStagesRemainCompatible()
	{
		assertEquals(1, FarmingSaveCodec.timer(legacyTimer() + ",I,1,1,A,N,N").getTotalStages());
		assertTrue(FarmingSaveCodec.timer(legacyTimer() + ",I,-1,-1,D,N,N").isDead());
	}

	@Test
	public void validCompostStatesRoundTrip()
	{
		for (String input : List.of("FALADOR,EMPTY,EMPTY,0,-1,1000,-",
			"FALADOR,COMPOST,FILLING,4,-1,1000,-",
			"FARMING_GUILD,SUPERCOMPOST,PROCESSING,30,1,1000,2401000",
			"FALADOR,SUPERCOMPOST,READY,15,2,1000,1000",
			"FALADOR,ULTRACOMPOST,COLLECTING,9,-1,1000,1000"))
		{
			assertEquals(input, FarmingSaveCodec.compostRecord(FarmingSaveCodec.compost(input)));
		}
	}

	@Test
	public void rejectsImpossibleCompostAmountsAndDeadlines()
	{
		for (String input : List.of("FALADOR,COMPOST,FILLING,30,-1,1000,-",
			"FALADOR,COMPOST,PROCESSING,15,3,1000,2401000",
			"FALADOR,COMPOST,PROCESSING,15,1,1000,-",
			"FALADOR,EMPTY,EMPTY,2,-1,1000,-",
			"FALADOR,COMPOST,READY,15,2,1000,999"))
		{
			assertEquals(input, 1, SavedRecords.decode(input, FarmingSaveCodec::compost).rejected);
		}
	}

	@Test
	public void emptySaveIsIntentionalNotCorruption()
	{
		SavedRecords.Result<PatchTimer> result = SavedRecords.decode("", FarmingSaveCodec::timer);
		assertTrue(result.valid.isEmpty());
		assertEquals(0, result.rejected);
	}

	@Test
	public void malformedGrowthStageDoesNotThrow()
	{
		for (String line : List.of("0/5", "6/5", "3/1", "999999999999999999/5", "2/999999999999999999"))
		{
			assertNull(line, PatchTimerManager.parseGrowthStage(line));
		}
		assertArrayEquals(new int[]{3, 5}, PatchTimerManager.parseGrowthStage("Growth stage 3 of 5"));
	}

	@Test
	public void plantingNeedsAFreshChangedLivingGrowingObject()
	{
		PatchTimerManager.PendingPlanting attempt = new PatchTimerManager.PendingPlanting(PATCH, PATCH, POTATO, 10, 100);
		String[] inspect = {"Inspect", "Guide"};
		assertFalse(attempt.confirms(10, "Potato plant", inspect, 200));
		assertFalse(attempt.confirms(11, "Allotment", inspect, 200));
		assertFalse(attempt.confirms(11, "Onion plant", inspect, 200));
		assertFalse(attempt.confirms(11, "Dead potato plant", inspect, 200));
		assertFalse(attempt.confirms(11, "Potato plant", new String[]{"Harvest", "Inspect"}, 200));
		assertFalse(attempt.confirms(11, "Potato plant", inspect, 30101));
		assertTrue(attempt.confirms(11, "Potato plant", inspect, 200));
	}

	@Test
	public void routeKeysIgnoreCorruptionButPreserveUnknownDisabledStops()
	{
		String known = "Falador~HERB~Herb";
		String disabled = "Future location~TREE~Tree";
		assertEquals(List.of(known, disabled), FarmRouteManager.routeKeys("bad;" + known + ";" + known
			+ ";;Falador~BAD~Herb;" + disabled));
		assertTrue(FarmRouteManager.routeKeys("").isEmpty());
		assertTrue(FarmRouteManager.routeKeys("bad").isEmpty());
	}

	@Test
	public void everyCatalogCropSupportsConsistentGrowthCalculations()
	{
		for (PatchType type : PatchType.values())
		{
			for (Crop crop : CropCatalog.crops(type))
			{
				Duration full = CropGrowthTimes.forCrop(crop);
				assertTrue(crop.getName(), !full.isNegative() && !full.isZero());
				assertEquals(crop.getName(), Duration.ZERO, CropGrowthTimes.maximumRemainingAtStage(crop, 5, 5));
				assertTrue(crop.getName(), CropGrowthTimes.maximumRemainingAtStage(crop, 2, 5)
					.compareTo(CropGrowthTimes.maximumRemainingAtStage(crop, 1, 5)) < 0);
			}
		}
	}
	@Test
	public void everyKnownCompostVarbitStateCanBePersisted()
	{
		Instant now = Instant.ofEpochMilli(1000);
		for (CompostBinLocation location : CompostBinLocation.values())
		{
			for (int value = 0; value <= 255; value++)
			{
				CompostBinCodec.Decoded decoded = CompostBinCodec.decode(value, location.isBig());
				if (decoded.getPhase() == CompostBinPhase.UNKNOWN) { continue; }
				Instant ready = decoded.getPhase() == CompostBinPhase.PROCESSING ? now.plusSeconds(2400)
					: decoded.getPhase() == CompostBinPhase.READY || decoded.getPhase() == CompostBinPhase.COLLECTING ? now : null;
				CompostBinState state = new CompostBinState(location, decoded.getProduct(), decoded.getPhase(),
					decoded.getAmount(), decoded.getStage(), now, ready);
				String record = FarmingSaveCodec.compostRecord(state);
				assertEquals(record, record, FarmingSaveCodec.compostRecord(FarmingSaveCodec.compost(record)));
			}
		}
	}

	@Test
	public void liveProcessingStateOverridesExpiredEstimate()
	{
		CompostBinCodec.Decoded decoded = CompostBinCodec.decode(31, false);
		Instant observed = Instant.ofEpochMilli(1000);
		Instant ready = observed.plusSeconds(4800);
		CompostBinState state = new CompostBinState(CompostBinLocation.FALADOR, decoded.getProduct(),
			decoded.getPhase(), decoded.getAmount(), decoded.getStage(), observed, ready);
		assertTrue(CompostBinManager.keepPreviousEstimate(state, decoded, ready.minusSeconds(1)));
		assertFalse(CompostBinManager.keepPreviousEstimate(state, decoded, ready));
		assertFalse(CompostBinManager.keepPreviousEstimate(state, CompostBinCodec.decode(32, false), observed));
	}

}
