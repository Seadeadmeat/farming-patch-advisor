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
		List<FarmRunPatch> patches = new ArrayList<>(herbRoute());
		patches.addAll(fruitRoute());
		assertEquals(GuidedPatch.values().length, patches.size());
		for (FarmRunPatch patch : patches)
		{
			GuidedPatch guided = GuidedPatch.find(patch);
			assertNotNull(patch.getLocation(), guided);
			assertEquals(patch.getLocation(), PatchLocationCatalog.name(guided.getTile()));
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
		GuidedRunPlan plan = GuidedRunPlan.create(route, progress(9, false), List.of(), NOW);
		assertEquals(List.of(route.get(1), route.get(2)), plan.stops);
	}

	@Test public void growingPatchesAreSkippedButPatchesNeedingCareAreNot()
	{
		Instant later = NOW.plusSeconds(600);
		FarmRunPatch falador = herb("Falador");
		assertTrue(GuidedRunPlan.isGrowing(List.of(timer(later, false, false, false)), falador, NOW));
		assertFalse("ready", GuidedRunPlan.isGrowing(List.of(timer(NOW, false, false, false)), falador, NOW));
		assertFalse("dead", GuidedRunPlan.isGrowing(List.of(timer(later, true, false, false)), falador, NOW));
		assertFalse("diseased", GuidedRunPlan.isGrowing(List.of(timer(later, false, true, false)), falador, NOW));
		assertFalse("part picked", GuidedRunPlan.isGrowing(List.of(timer(later, false, false, true)), falador, NOW));
		assertFalse("no timer", GuidedRunPlan.isGrowing(List.of(), falador, NOW));
		assertFalse("other patch", GuidedRunPlan.isGrowing(List.of(timer(later, false, false, false)), herb("Catherby"), NOW));
		GuidedRunPlan plan = plan(progress(9, false), List.of(timer(later, false, false, false)));
		assertFalse(locations(plan.stops).contains("Falador"));
		assertEquals("Skipping 6 locked, 1 growing", plan.skippedSummary());
	}

	@Test public void otherPatchTypesInACustomRouteAreReported()
	{
		FarmRunPatch tree = new FarmRunPatch("Catherby", "", PatchType.FLOWER);
		GuidedRunPlan plan = GuidedRunPlan.create(List.of(tree, herb("Catherby")), progress(9, false), List.of(), NOW);
		assertEquals(1, plan.stops.size());
		assertEquals(List.of(tree), plan.unsupported);
		assertEquals("Skipping 1 not guided", plan.skippedSummary());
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

	@Test public void everySupportedRunIsFullyGuided()
	{
		for (FarmRunFilter run : FarmRunFilter.values())
		{
			boolean guided = !run.isCompostOnly() && FarmRunCatalog.patches().stream()
				.filter(patch -> run.includes(patch.getFarmRunType())).allMatch(patch -> GuidedPatch.find(patch) != null);
			assertEquals(run.toString(), guided, GuidedFarmRun.supports(run));
		}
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

	private static List<Map<Integer, Integer>> payment(Map<Integer, Integer> bank, Map<Integer, Integer> carried,
		int needed, int notedId)
	{
		List<Map<Integer, Integer>> result = new ArrayList<>();
		FarmingLoadout.addBankPayment(result, bank, id -> carried.getOrDefault(id, 0), needed, 1, notedId);
		return result;
	}

	private static GuidedRunPlan fruitPlan(GuidedPatch.PlayerProgress progress)
	{
		return GuidedRunPlan.create(fruitRoute(), progress, List.of(), NOW);
	}

	private static List<FarmRunPatch> fruitRoute()
	{
		return FarmRunCatalog.patches().stream()
			.filter(p -> p.getFarmRunType() == FarmRunType.FRUIT_TREE_CALQUAT).collect(Collectors.toList());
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
			panel.update(GuidedFarmRun.Status.IDLE, true, true);
			assertTrue(start.isEnabled() && start.isVisible());
			start.doClick();
			panel.update(new GuidedFarmRun.Status(true, "Stop 1/4: Falador", "", List.of()), true, true);
			assertFalse(start.isVisible());
			assertTrue(panel.getComponent(4).isVisible());
			for (java.awt.Component button : ((javax.swing.JPanel) panel.getComponent(4)).getComponents())
			{
				((JButton) button).doClick();
			}
			assertEquals(List.of("start", "path", "skip", "stop"), clicks);
			panel.update(GuidedFarmRun.Status.IDLE, false, true);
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
		return GuidedRunPlan.create(herbRoute(), progress, timers, NOW);
	}

	private static List<FarmRunPatch> herbRoute()
	{
		return FarmRunCatalog.patches().stream().filter(p -> p.getPatchType() == PatchType.HERB)
			.collect(Collectors.toList());
	}

	private static Set<String> locations(List<FarmRunPatch> patches)
	{
		return patches.stream().map(FarmRunPatch::getLocation).collect(Collectors.toSet());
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
		};
	}
}
