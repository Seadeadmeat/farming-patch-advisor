package com.farmingpatchadvisor;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.inject.Inject;
import javax.inject.Singleton;
import net.runelite.api.Client;
import net.runelite.api.Quest;
import net.runelite.api.QuestState;
import net.runelite.api.Skill;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.eventbus.EventBus;
import net.runelite.client.events.PluginMessage;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginManager;

/**
 * Walks the active route one stop at a time by asking the Shortest Path plugin to draw the way.
 * Shortest Path treats several targets as alternatives, so only the current stop is ever sent.
 * Everything except {@link #status()} belongs to the client thread.
 */
@Singleton
final class GuidedFarmRun
{
	private static final String SHORTEST_PATH_NAME = "Shortest Path";
	private static final String SHORTEST_PATH_NAMESPACE = "shortestpath";

	private final Client client;
	private final EventBus eventBus;
	private final PluginManager pluginManager;
	private final FarmingPatchAdvisorConfig config;
	private final FarmRunFilterState filter;
	private final FarmRouteManager routes;
	private final PatchTimerManager timers;
	private final FarmingLoadout loadout;

	private final List<FarmRunPatch> remaining = new ArrayList<>();
	// Items to collect from the bank before the first patch; empty once carried or once planting starts.
	private List<Map<Integer, Integer>> pickups = List.of();
	private GuidedRunPlan plan;
	private long checkedTimers;
	private long checkedLoadout;
	private volatile Status status = Status.IDLE;

	@Inject
	private GuidedFarmRun(Client client, EventBus eventBus, PluginManager pluginManager,
		FarmingPatchAdvisorConfig config, FarmRunFilterState filter, FarmRouteManager routes,
		PatchTimerManager timers, FarmingLoadout loadout)
	{
		this.client = client;
		this.eventBus = eventBus;
		this.pluginManager = pluginManager;
		this.config = config;
		this.filter = filter;
		this.routes = routes;
		this.timers = timers;
		this.loadout = loadout;
	}

	Status status() { return status; }

	static boolean supports(FarmRunFilter run)
	{
		return run == FarmRunFilter.HERB || run == FarmRunFilter.FRUIT_TREE_CALQUAT;
	}

	void start()
	{
		FarmRunFilter run = filter.getSelected();
		if (status.active || !supports(run)) { return; }
		if (!isShortestPathActive())
		{
			status = new Status(false, "Shortest Path plugin needed",
				"Install or enable it first", List.of());
			return;
		}
		plan = GuidedRunPlan.create(routes.activePatches(run), new ClientProgress(),
			timers.getTimers(), Instant.now());
		if (plan.stops.isEmpty())
		{
			status = idle("No patches to visit");
			return;
		}
		remaining.clear();
		remaining.addAll(plan.stops);
		pickups = loadout.bankPickups(plan.stops, routes.requirements(run, plan.stops), this::notedId);
		showCurrentStop();
	}

	/** Leaves the current patch for this run without marking it done. */
	void skip()
	{
		if (status.active) { advance(); }
	}

	/** Draws the current path again, for when it was cleared or replaced. */
	void showPath()
	{
		if (status.active) { showCurrentStop(); }
	}

	void stop()
	{
		if (status.active) { finish(Status.IDLE); }
		else { status = Status.IDLE; }
	}

	void onGameTick()
	{
		if (!status.active) { return; }
		FarmRunPatch current = remaining.get(0);
		if (!PatchLocationSelection.isEnabled(config, current.getLocation()))
		{
			advance();
			return;
		}
		long timerRevision = timers.revision();
		if (timerRevision != checkedTimers)
		{
			checkedTimers = timerRevision;
			if (GuidedRunPlan.isGrowing(timers.getTimers(), current, Instant.now()))
			{
				pickups = List.of();
				advance();
				return;
			}
		}
		long loadoutRevision = loadout.loadoutRevision();
		if (!pickups.isEmpty() && loadoutRevision != checkedLoadout)
		{
			checkedLoadout = loadoutRevision;
			if (loadout.carriesAll(pickups))
			{
				// Drop the bank stop, or using up a teleport on the way would route back to it.
				pickups = List.of();
				showCurrentStop();
			}
		}
	}

	private void advance()
	{
		remaining.remove(0);
		// Patches can be planted out of order, or their location turned off, during the run.
		Instant now = Instant.now();
		remaining.removeIf(patch -> !PatchLocationSelection.isEnabled(config, patch.getLocation())
			|| GuidedRunPlan.isGrowing(timers.getTimers(), patch, now));
		if (remaining.isEmpty())
		{
			finish(idle("Run finished"));
			return;
		}
		showCurrentStop();
	}

	private void finish(Status result)
	{
		remaining.clear();
		pickups = List.of();
		status = result;
		eventBus.post(new PluginMessage(SHORTEST_PATH_NAMESPACE, "clear", new HashMap<>()));
	}

	private void showCurrentStop()
	{
		FarmRunPatch current = remaining.get(0);
		checkedTimers = timers.revision();
		checkedLoadout = loadout.loadoutRevision();
		int total = plan.stops.size();
		status = new Status(true, "Stop " + (total - remaining.size() + 1) + "/" + total + ": "
			+ plan.stopName(current), plan.skippedSummary(), plan.skippedDetails());
		eventBus.post(new PluginMessage(SHORTEST_PATH_NAMESPACE, "path",
			pathMessage(GuidedPatch.find(current).getTile(), pickups)));
	}

	private Status idle(String title)
	{
		return new Status(false, title, plan.skippedSummary(), plan.skippedDetails());
	}

	private int notedId(int itemId) { return client.getItemDefinition(itemId).getLinkedNoteId(); }

	/** Without a start, Shortest Path begins at the player. Requirements make it route through a bank. */
	static Map<String, Object> pathMessage(WorldPoint tile, List<Map<Integer, Integer>> requirements)
	{
		Map<String, Object> data = new HashMap<>();
		if (requirements.isEmpty())
		{
			data.put("target", tile);
			return data;
		}
		Map<String, Object> target = new HashMap<>();
		target.put("point", tile);
		target.put("requirements", requirements);
		data.put("target", target);
		return data;
	}

	private boolean isShortestPathActive()
	{
		for (Plugin plugin : pluginManager.getPlugins())
		{
			if (SHORTEST_PATH_NAME.equals(plugin.getName()) && pluginManager.isPluginActive(plugin)) { return true; }
		}
		return false;
	}

	private final class ClientProgress implements GuidedPatch.PlayerProgress
	{
		@Override public boolean isFinished(Quest quest) { return quest.getState(client) == QuestState.FINISHED; }
		@Override public boolean isVarbitSet(int varbit) { return client.getVarbitValue(varbit) > 0; }
		@Override public int farmingLevel() { return client.getRealSkillLevel(Skill.FARMING); }
	}

	/** Immutable, so the side panel can read it from the event dispatch thread. */
	static final class Status
	{
		static final Status IDLE = new Status(false, "", "", List.of());

		final boolean active;
		final String title;
		final String summary;
		final List<String> details;

		Status(boolean active, String title, String summary, List<String> details)
		{
			this.active = active;
			this.title = title;
			this.summary = summary;
			this.details = List.copyOf(details);
		}
	}
}
