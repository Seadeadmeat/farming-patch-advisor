package com.farmingpatchadvisor;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import javax.swing.JButton;
import javax.swing.SwingUtilities;
import net.runelite.api.Quest;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.VarbitID;
import org.junit.Test;
import static org.junit.Assert.*;

public class GuidedFarmRunTest
{
	private static final Instant NOW = Instant.parse("2026-12-30T12:00:00Z");

	@Test public void everyPatchInAGuidedRunHasATileInsideItsOwnLocation()
	{
		List<FarmRunPatch> patches = FarmRunCatalog.patches();
		assertEquals(GuidedPatch.values().length, patches.size());
		for (FarmRunPatch patch : patches)
		{
			GuidedPatch guided = GuidedPatch.find(patch);
			assertNotNull(patch.getLocation(), guided);
			assertEquals(patch.getLocation(), PatchLocationCatalog.name(guided.getTile()));
		}
		for (CompostBinLocation bin : CompostBinLocation.values())
		{
			assertEquals(bin, CompostBinLocation.at(bin.getTile()));
			assertNotNull(GuidedPatch.find(bin.getDisplayName(), PatchType.ALLOTMENT));
		}
	}

	@Test public void newAccountOnlyVisitsPatchesWithoutRequirements()
	{
		GuidedRunPlan plan = plan(progress(9, false), List.of());
		assertEquals(Set.of("Falador", "Catherby", "Ardougne", "Kourend"), locations(plan.stops));
		assertEquals(6, plan.locked.size());
		assertEquals("Skipping 6 locked", plan.skippedSummary());
		assertTrue(plan.skippedDetails().contains("Farming Guild herb: needs 65 Farming"));
		assertTrue(plan.skippedDetails().contains("Morytania herb: needs Priest in Peril"));
	}

	@Test public void eachRequirementUnlocksOnlyItsOwnPatch()
	{
		assertUnlocks("Morytania", progress(9, false, Quest.PRIEST_IN_PERIL));
		assertUnlocks("Troll Stronghold", progress(9, false, Quest.MY_ARMS_BIG_ADVENTURE));
		assertUnlocks("Weiss", progress(9, false, Quest.MAKING_FRIENDS_WITH_MY_ARM));
		assertUnlocks("Civitas illa Fortis", progress(9, false, Quest.CHILDREN_OF_THE_SUN));
		assertUnlocks("Harmony Island", progress(9, true));
		assertUnlocks("Farming Guild", progress(65, false));
		assertFalse(locations(plan(progress(64, false), List.of()).stops).contains("Farming Guild"));
	}

	@Test public void stopsKeepRouteOrder()
	{
		List<FarmRunPatch> route = List.of(herb("Weiss"), herb("Catherby"), herb("Falador"));
		GuidedRunPlan plan = plan(route, progress(9, false), List.of());
		assertEquals(List.of(route.get(1), route.get(2)), patches(plan));
	}

	@Test public void growingPatchesAreSkippedButPatchesNeedingCareAreNot()
	{
		Instant later = NOW.plusSeconds(600);
		FarmRunPatch falador = herb("Falador");
		assertTrue(isDone(List.of(timer(later, false, false, false)), falador));
		assertFalse("ready", isDone(List.of(timer(NOW, false, false, false)), falador));
		assertFalse("dead", isDone(List.of(timer(later, true, false, false)), falador));
		assertFalse("diseased", isDone(List.of(timer(later, false, true, false)), falador));
		assertFalse("part picked", isDone(List.of(timer(later, false, false, true)), falador));
		assertFalse("no timer", isDone(List.of(), falador));
		assertFalse("other patch", isDone(List.of(timer(later, false, false, false)), herb("Catherby")));
		GuidedRunPlan plan = plan(progress(9, false), List.of(timer(later, false, false, false)));
		assertFalse(locations(plan.stops).contains("Falador"));
		assertEquals("Skipping 6 locked, 1 not ready", plan.skippedSummary());
	}

	@Test public void pathMessageUsesShortestPathTargetFormats()
	{
		WorldPoint tile = GuidedPatch.FALADOR_HERB.getTile();
		assertEquals(Map.of("target", tile), GuidedFarmRun.pathMessage(tile, List.of()));
		List<Map<Integer, Integer>> items = List.of(Map.of(1, 2));
		assertEquals(Map.of("target", Map.of("point", tile, "requirements", items)),
			GuidedFarmRun.pathMessage(tile, items));
	}

	@Test public void bankPickupsNeverAskForMoreThanThePlayerOwns()
	{
		Map<Integer, Integer> bank = Map.of(1, 4, 2, 9, 3, 1);
		Map<Integer, Integer> carried = Map.of(1, 2, 5, 1);
		assertEquals("total, not the difference", List.of(Map.of(1, 5)), pickups(bank, carried, 5, 1));
		assertEquals("capped", List.of(Map.of(1, 6)), pickups(bank, carried, 10, 1));
		assertEquals("already carried", List.of(), pickups(bank, carried, 2, 1));
		assertEquals("not owned", List.of(), pickups(bank, carried, 1, 7));
		assertEquals("carried only", List.of(), pickups(bank, carried, 3, 5));
		assertEquals("any variant", List.of(Map.of(2, 1, 3, 1)), pickups(bank, carried, 1, 2, 3, 7));
		assertEquals("a carried variant is enough", List.of(), pickups(bank, carried, 1, 3, 5));
	}

	@Test public void fruitTreeRunVisitsOnlyWhatTheCharacterCanReachAndPlant()
	{
		assertTrue(fruitPlan(progress(26, false)).stops.isEmpty());
		Set<String> open = Set.of("Gnome Stronghold", "Tree Gnome Village", "Catherby", "Brimhaven");
		GuidedRunPlan beginner = fruitPlan(progress(27, false));
		assertEquals(open, locations(beginner.stops));
		assertTrue(beginner.skippedDetails().contains("Lletya fruit tree: needs " + Quest.MOURNINGS_END_PART_I.getName()));
		assertTrue(beginner.skippedDetails().contains("Tai Bwo Wannai calquat: needs 72 Farming"));
		assertTrue(locations(fruitPlan(progress(72, false)).stops).contains("Tai Bwo Wannai"));
		assertFalse(locations(fruitPlan(progress(84, false)).stops).contains("Farming Guild"));
		assertEquals(10, fruitPlan(progress(85, false, Quest.MOURNINGS_END_PART_I, Quest.CHILDREN_OF_THE_SUN,
			Quest.TROUBLED_TORTUGANS)).stops.size());
	}

	@Test public void patchTypeIsNamedOnlyWhereTheRunStopsTwice()
	{
		GuidedRunPlan both = fruitPlan(progress(99, false, Quest.CHILDREN_OF_THE_SUN));
		Set<String> names = both.stops.stream().map(both::stopName).collect(Collectors.toSet());
		assertTrue(names.containsAll(Set.of("Kastori calquat", "Kastori fruit tree", "Catherby")));
		GuidedRunPlan one = fruitPlan(progress(71, false, Quest.CHILDREN_OF_THE_SUN));
		assertTrue(one.stops.stream().map(one::stopName).anyMatch("Kastori"::equals));
	}

	@Test public void paymentsCanBeCarriedNoted()
	{
		Map<Integer, Integer> bank = Map.of(1, 100);
		assertEquals(List.of(Map.of(1, 80, 2, 80)), payment(bank, Map.of(), 80, 2));
		assertEquals("capped", List.of(Map.of(1, 100, 2, 100)), payment(bank, Map.of(), 120, 2));
		assertEquals("noted is enough", List.of(), payment(bank, Map.of(2, 80), 80, 2));
		assertEquals("no noted form", List.of(Map.of(1, 80)), payment(bank, Map.of(), 80, -1));
		assertEquals("not owned", List.of(), payment(Map.of(), Map.of(), 80, 2));
	}

	@Test public void aGroupedPatchIsDoneOnlyWhenEveryPatchInItIs()
	{
		FarmRunPatch allotments = new FarmRunPatch("Falador", "Allotments", PatchType.ALLOTMENT, 2);
		PatchTimer first = timer(3050, 3307, PatchType.ALLOTMENT, NOW.plusSeconds(60), -1, false);
		PatchTimer second = timer(3055, 3303, PatchType.ALLOTMENT, NOW.plusSeconds(60), -1, false);
		assertFalse(isDone(List.of(first), allotments));
		assertEquals(1, crops(List.of(first)).plantings(allotments, NOW));
		assertTrue(isDone(List.of(first, second), allotments));
		assertEquals("Falador allotments", GuidedStop.of(allotments).fullName());
	}

	@Test public void bushesAreDoneOncePickedDuringTheRunAndNeedNoSeeds()
	{
		FarmRunPatch bush = new FarmRunPatch("Rimmington", "", PatchType.BUSH);
		PatchTimer grown = timer(2940, 3221, PatchType.BUSH, NOW, 1, false);
		PatchTimer picked = timer(2940, 3221, PatchType.BUSH, NOW, 1, true);
		assertFalse(isDone(List.of(grown), bush));
		assertTrue(isDone(List.of(picked), bush));
		assertFalse("picked before the run", new GuidedRunPlan.Crops(List.of(picked), Set.of(picked.key())).isDone(bush, NOW));
		assertEquals(List.of(), plan(List.of(bush), progress(99, false), List.of(grown)).plantings(crops(List.of(grown)), NOW));
		assertEquals(1, plan(List.of(bush), progress(99, false), List.of()).plantings(crops(List.of()), NOW).size());
		// Herbs are replanted, so picking them is not enough.
		assertFalse(isDone(List.of(timer(NOW, false, false, true)), herb("Falador")));
	}

	@Test public void spiritTreesStopAtThePlantingLimitForTheLevel()
	{
		List<FarmRunPatch> trees = FarmRunCatalog.patches().stream()
			.filter(p -> p.getPatchType() == PatchType.SPIRIT_TREE).collect(Collectors.toList());
		Quest trials = Quest.THE_FREMENNIK_TRIALS;
		assertEquals(5, trees.size());
		assertEquals(1, plan(trees, progress(83, false, trials), List.of()).stops.size());
		assertEquals(2, plan(trees, progress(88, false, trials), List.of()).stops.size());
		assertEquals(4, plan(trees, progress(98, false, trials), List.of()).stops.size());
		assertEquals(5, plan(trees, progress(99, false, trials), List.of()).stops.size());
		PatchTimer unchecked = timer(3059, 3257, PatchType.SPIRIT_TREE, NOW, -1, false);
		assertEquals("grown but unchecked", Set.of("Port Sarim"),
			locations(plan(trees, progress(83, false, trials), List.of(unchecked)).stops));
		PatchTimer checked = timer(3059, 3257, PatchType.SPIRIT_TREE, NOW, 1, false);
		GuidedRunPlan full = plan(trees, progress(83, false, trials), List.of(checked));
		assertTrue(full.stops.isEmpty());
		assertTrue(full.skippedDetails().contains("Port Sarim spirit tree: already grown"));
		assertTrue(full.skippedDetails().contains("Brimhaven spirit tree: needs 88 Farming to plant another"));
	}

	@Test public void builtInRoutesGatherEachLocationButCustomRoutesKeepTheirOrder()
	{
		List<FarmRunPatch> route = route(FarmRunFilter.ALL);
		List<GuidedStop> stops = GuidedStop.route(route, CompostBinLocation.route(), false);
		assertEquals(route.size() + 8, stops.size());
		List<String> visits = new ArrayList<>();
		for (GuidedStop stop : stops)
		{
			if (visits.isEmpty() || !visits.get(visits.size() - 1).equals(stop.location())) { visits.add(stop.location()); }
		}
		assertEquals("each location once", visits.size(), Set.copyOf(visits).size());
		assertEquals("Falador compost bin", stops.get(4).fullName());
		assertEquals(route, GuidedStop.route(route, List.of(), true).stream().map(s -> s.patch).collect(Collectors.toList()));
	}

	@Test public void everyRunHasStopsForACompletedAccount()
	{
		for (FarmRunFilter run : FarmRunFilter.values())
		{
			if (run.isCompostOnly()) { continue; }
			assertEquals(run.toString(), route(run).size(), plan(route(run), progress(99, true, Quest.values()), List.of()).stops.size());
		}
	}

	@Test public void unlocksCoverTheOtherRuns()
	{
		assertEquals(Set.of("Lumbridge", "Varrock", "Gnome Stronghold", "Falador", "Taverley"),
			locations(plan(route(FarmRunFilter.TREE), progress(64, false), List.of()).stops));
		assertEquals(Set.of("Al Kharid"),
			locations(plan(List.of(new FarmRunPatch("Al Kharid", "", PatchType.CACTUS)), progress(55, false), List.of()).stops));
		assertEquals(Set.of(), locations(plan(route(FarmRunFilter.HARDWOOD_TREE), progress(50, false), List.of()).stops));
		assertEquals(Set.of("Anglers' Retreat"),
			locations(plan(route(FarmRunFilter.HARDWOOD_TREE), progress(51, false), List.of()).stops));
	}

	@Test public void compostBinsAreVisitedUnlessLockedOrStillComposting()
	{
		CompostBinState working = bin(CompostBinPhase.PROCESSING, CompostProduct.SUPERCOMPOST, 15, NOW.plusSeconds(60));
		CompostBinState finished = bin(CompostBinPhase.PROCESSING, CompostProduct.SUPERCOMPOST, 15, NOW);
		assertTrue(GuidedRunPlan.isComposting(working, NOW));
		assertFalse(GuidedRunPlan.isComposting(finished, NOW));
		assertFalse(GuidedRunPlan.isComposting(null, NOW));
		GuidedRunPlan plan = GuidedRunPlan.create(GuidedStop.route(List.of(), CompostBinLocation.route(), false),
			progress(44, false), crops(List.of()), at -> at == CompostBinLocation.FALADOR ? working : null, NOW);
		assertEquals(Set.of("Catherby", "Ardougne", "Kourend"), locations(plan.stops));
		assertTrue(plan.skippedDetails().contains("Falador compost bin: still composting"));
		assertTrue(plan.skippedDetails().contains("Farming Guild compost bin: needs 45 Farming"));
	}

	@Test public void eachBinVisitTakesOnlyWhatItUses()
	{
		assertSupplies(15, 0, 0, 0, bin(CompostBinPhase.EMPTY, CompostProduct.EMPTY, 0, null));
		assertSupplies(5, 0, 0, 0, bin(CompostBinPhase.FILLING, CompostProduct.SUPERCOMPOST, 10, null));
		assertSupplies(15, 25, 0, 15, bin(CompostBinPhase.READY, CompostProduct.SUPERCOMPOST, 15, NOW));
		assertSupplies(15, 25, 1, 15, bin(CompostBinPhase.READY, CompostProduct.COMPOST, 15, NOW));
		assertSupplies(15, 0, 0, 15, bin(CompostBinPhase.COLLECTING, CompostProduct.ULTRACOMPOST, 15, NOW));
	}

	private static void assertSupplies(int ingredients, int ash, int potions, int buckets, CompostBinState state)
	{
		CompostSupplyPlan plan = CompostSupplyPlan.forVisit(CompostBinLocation.FALADOR, state, CompostTarget.ULTRACOMPOST, NOW);
		assertEquals(List.of(ingredients, ash, potions, buckets), List.of(plan.getIngredientQuantity(),
			plan.getVolcanicAshQuantity(), plan.getCompostPotionDoses(), plan.getBucketQuantity()));
	}

	private static CompostBinState bin(CompostBinPhase phase, CompostProduct product, int amount, Instant readyAt)
	{
		return new CompostBinState(CompostBinLocation.FALADOR, product, phase, amount, -1, NOW.minusSeconds(60), readyAt);
	}

	private static PatchTimer timer(int x, int y, PatchType type, Instant ready, int stage, boolean picked)
	{
		return new PatchTimer(new WorldPoint(x, y, 0), type, CropCatalog.recommend(type, 99),
			ready.minusSeconds(4800), ready, true, stage, stage, false, false, false, false, picked);
	}

	private static List<Map<Integer, Integer>> payment(Map<Integer, Integer> bank, Map<Integer, Integer> carried,
		int needed, int notedId)
	{
		List<Map<Integer, Integer>> result = new ArrayList<>();
		FarmingLoadout.addBankPayment(result, bank, id -> carried.getOrDefault(id, 0), needed, 1, notedId);
		return result;
	}

	private static GuidedRunPlan fruitPlan(GuidedPatch.PlayerProgress progress)
	{
		return plan(fruitRoute(), progress, List.of());
	}

	private static List<FarmRunPatch> fruitRoute()
	{
		return FarmRunCatalog.patches().stream()
			.filter(p -> p.getFarmRunType() == FarmRunType.FRUIT_TREE_CALQUAT).collect(Collectors.toList());
	}

	@Test public void toastWrapsWithinThePanel() throws Exception
	{
		SwingUtilities.invokeAndWait(() ->
		{
			java.awt.Dimension one = Toast.label("Short", 205).getPreferredSize();
			java.awt.Dimension many = Toast.label("Guided runs need the Shortest Path plugin. "
				+ "Install it from the Plugin Hub.", 205).getPreferredSize();
			assertEquals(205, many.width);
			assertTrue(many.height > one.height);
			assertNotSame(GuidedFarmRun.Status.toast("again"), GuidedFarmRun.Status.toast("again"));
		});
	}

	@Test public void panelSwapsStartForControls() throws Exception
	{
		SwingUtilities.invokeAndWait(() ->
		{
			List<String> clicks = new ArrayList<>();
			GuidedRunPanel panel = new GuidedRunPanel(button -> { }, () -> clicks.add("start"),
				() -> clicks.add("path"), () -> clicks.add("skip"), () -> clicks.add("stop"));
			JButton start = (JButton) panel.getComponent(0);
			assertFalse(start.isEnabled());
			panel.update(GuidedFarmRun.Status.IDLE, true);
			assertTrue(start.isEnabled() && start.isVisible());
			start.doClick();
			panel.update(new GuidedFarmRun.Status(true, "Stop 1/4: Falador", "", List.of()), true);
			assertFalse(start.isVisible());
			assertTrue(panel.getComponent(4).isVisible());
			for (java.awt.Component button : ((javax.swing.JPanel) panel.getComponent(4)).getComponents())
			{
				((JButton) button).doClick();
			}
			assertEquals(List.of("start", "path", "skip", "stop"), clicks);
			panel.update(GuidedFarmRun.Status.IDLE, false);
			assertTrue(start.isVisible());
			assertFalse(start.isEnabled());
		});
	}

	private static List<Map<Integer, Integer>> pickups(Map<Integer, Integer> bank, Map<Integer, Integer> carried,
		int needed, int... ids)
	{
		List<Map<Integer, Integer>> result = new ArrayList<>();
		FarmingLoadout.addBankPickup(result, bank, id -> carried.getOrDefault(id, 0), needed, ids);
		return result;
	}

	private static void assertUnlocks(String location, GuidedPatch.PlayerProgress progress)
	{
		Set<String> unlocked = locations(plan(progress, List.of()).stops);
		assertEquals(5, unlocked.size());
		assertTrue(location, unlocked.contains(location));
	}

	private static GuidedRunPlan plan(GuidedPatch.PlayerProgress progress, List<PatchTimer> timers)
	{
		return plan(herbRoute(), progress, timers);
	}

	private static GuidedRunPlan plan(List<FarmRunPatch> route, GuidedPatch.PlayerProgress progress,
		List<PatchTimer> timers)
	{
		return GuidedRunPlan.create(GuidedStop.route(route, List.of(), true), progress, crops(timers), bin -> null, NOW);
	}

	private static GuidedRunPlan.Crops crops(List<PatchTimer> timers) { return new GuidedRunPlan.Crops(timers, Set.of()); }

	private static boolean isDone(List<PatchTimer> timers, FarmRunPatch patch) { return crops(timers).isDone(patch, NOW); }

	private static List<FarmRunPatch> patches(GuidedRunPlan plan)
	{
		return plan.stops.stream().map(stop -> stop.patch).collect(Collectors.toList());
	}

	private static List<FarmRunPatch> route(FarmRunFilter run)
	{
		return FarmRunCatalog.patches().stream().filter(p -> run.includes(p.getFarmRunType()))
			.collect(Collectors.toList());
	}

	private static List<FarmRunPatch> herbRoute()
	{
		return FarmRunCatalog.patches().stream().filter(p -> p.getPatchType() == PatchType.HERB)
			.collect(Collectors.toList());
	}

	private static Set<String> locations(List<GuidedStop> stops)
	{
		return stops.stream().map(GuidedStop::location).collect(Collectors.toSet());
	}

	private static FarmRunPatch herb(String location) { return new FarmRunPatch(location, "", PatchType.HERB); }

	private static PatchTimer timer(Instant ready, boolean dead, boolean diseased, boolean picked)
	{
		return new PatchTimer(new WorldPoint(3058, 3311, 0), PatchType.HERB, CropCatalog.recommend(PatchType.HERB, 99),
			ready.minusSeconds(4800), ready, true, -1, -1, dead, diseased, false, false, picked);
	}

	private static GuidedPatch.PlayerProgress progress(int level, boolean eliteDiary, Quest... finished)
	{
		Set<Quest> quests = EnumSet.noneOf(Quest.class);
		quests.addAll(Arrays.asList(finished));
		return new GuidedPatch.PlayerProgress()
		{
			@Override public boolean isFinished(Quest quest) { return quests.contains(quest); }
			@Override public boolean isVarbitSet(int varbit)
			{
				return eliteDiary && varbit == VarbitID.MORYTANIA_ELITE_REWARD;
			}
			@Override public int farmingLevel() { return level; }
			@Override public int sailingLevel() { return level; }
		};
	}
}
