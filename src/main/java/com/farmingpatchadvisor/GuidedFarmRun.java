package com.farmingpatchadvisor;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.inject.Inject;
import javax.inject.Singleton;
import net.runelite.api.Client;
import net.runelite.api.Player;
import net.runelite.api.Quest;
import net.runelite.api.QuestState;
import net.runelite.api.Skill;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.widgets.Widget;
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
	private final CompostBinManager compostBins;
	private final FarmingLoadout loadout;

	private final List<GuidedStop> remaining = new ArrayList<>();
	// Bushes and cacti picked before this run. They leave the set once seen with produce again.
	private final Set<String> pickedEarlier = new HashSet<>();
	// Items to collect from the bank before the first patch; empty once collected or once planting starts.
	private List<Map<Integer, Integer>> pickups = List.of();
	// The same for the current stop, when it is a compost bin.
	private List<Map<Integer, Integer>> binPickups = List.of();
	// What the player carried when they opened the bank, or null while it is closed.
	private Map<Integer, Integer> carriedAtBank;
	private GuidedRunPlan plan;
	private long checkedProgress;
	private long checkedLoadout;
	private boolean diving;
	private volatile Status status = Status.IDLE;

	@Inject
	private GuidedFarmRun(Client client, EventBus eventBus, PluginManager pluginManager,
		FarmingPatchAdvisorConfig config, FarmRunFilterState filter, FarmRouteManager routes,
		PatchTimerManager timers, CompostBinManager compostBins, FarmingLoadout loadout)
	{
		this.client = client;
		this.eventBus = eventBus;
		this.pluginManager = pluginManager;
		this.config = config;
		this.filter = filter;
		this.routes = routes;
		this.timers = timers;
		this.compostBins = compostBins;
		this.loadout = loadout;
	}

	Status status() { return status; }

	void start()
	{
		if (status.active) { return; }
		String problem = shortestPathProblem();
		if (!problem.isEmpty())
		{
			status = Status.toast(problem);
			return;
		}
		FarmRunFilter run = filter.getSelected();
		List<FarmRunPatch> patches = run.isCompostOnly() ? List.of() : routes.activePatches(run);
		List<CompostBinLocation> bins = run.includesCompost(config.includeCompostBinsInFarmRuns())
			? compostBins.enabledLocations() : List.of();
		pickedEarlier.clear();
		for (PatchTimer timer : timers.getTimers())
		{
			if (timer.isPicked()) { pickedEarlier.add(timer.key()); }
		}
		Instant now = Instant.now();
		plan = GuidedRunPlan.create(GuidedStop.route(patches, bins, routes.isCustom(run)), new ClientProgress(),
			crops(), compostBins::getState, now);
		if (plan.stops.isEmpty())
		{
			status = idle("Nothing to visit now");
			return;
		}
		remaining.clear();
		remaining.addAll(plan.stops);
		List<FarmRunPatch> visited = new ArrayList<>();
		for (GuidedStop stop : plan.stops)
		{
			if (stop.patch != null) { visited.add(stop.patch); }
		}
		pickups = loadout.bankPickups(plan.plantings(crops(), now), routes.requirements(run, visited), this::notedId);
		beginStop();
	}

	/** Leaves the current stop for this run without marking it done. */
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
		GuidedStop current = remaining.get(0);
		if (!isEnabled(current))
		{
			advance();
			return;
		}
		long progress = progressRevision();
		if (progress != checkedProgress)
		{
			checkedProgress = progress;
			forgetRegrownPicks();
			if (isDone(current, Instant.now()))
			{
				if (current.patch != null) { pickups = List.of(); }
				advance();
				return;
			}
		}
		if ((!pickups.isEmpty() || !binPickups.isEmpty()) && hasFinishedBanking())
		{
			// Drop the bank stop, or using up a teleport on the way would route back to it.
			pickups = List.of();
			binPickups = List.of();
			carriedAtBank = null;
			showCurrentStop();
		}
		else if (isDiving() != diving) { showCurrentStop(); }
	}

	private void advance()
	{
		remaining.remove(0);
		// Stops can be finished out of order, or turned off, during the run.
		Instant now = Instant.now();
		remaining.removeIf(stop -> !isEnabled(stop) || isDone(stop, now));
		if (remaining.isEmpty())
		{
			finish(idle("Run finished"));
			return;
		}
		beginStop();
	}

	private void beginStop()
	{
		GuidedStop current = remaining.get(0);
		binPickups = current.bin == null ? List.of() : loadout.binPickups(current.bin);
		carriedAtBank = null;
		showCurrentStop();
	}

	private void finish(Status result)
	{
		remaining.clear();
		pickups = List.of();
		binPickups = List.of();
		status = result;
		eventBus.post(new PluginMessage(SHORTEST_PATH_NAMESPACE, "clear", new HashMap<>()));
	}

	private void showCurrentStop()
	{
		GuidedStop current = remaining.get(0);
		checkedProgress = progressRevision();
		checkedLoadout = loadout.loadoutRevision();
		diving = isDiving();
		GuidedPatch patch = current.patch == null ? null : GuidedPatch.find(current.patch);
		WorldPoint tile = patch == null ? current.bin.getTile() : patch.getTile();
		String summary = plan.skippedSummary();
		boolean underwater = patch != null && patch.getDiveSpot() != null;
		if (underwater && !diving)
		{
			tile = patch.getDiveSpot();
			summary = "Dive from the rowboat";
		}
		else if (diving && !underwater) { summary = "Leave the water to continue"; }
		int total = plan.stops.size();
		// Two lines, because the longest names fill the side panel.
		status = new Status(true, "<html>Stop " + (total - remaining.size() + 1) + "/" + total + "<br>"
			+ plan.stopName(current) + "</html>", summary, plan.skippedDetails());
		eventBus.post(new PluginMessage(SHORTEST_PATH_NAMESPACE, "path", pathMessage(tile, allPickups())));
	}

	/** Everything is carried, or the bank was closed after taking what the player wants or has room for. */
	private boolean hasFinishedBanking()
	{
		Widget bank = client.getWidget(InterfaceID.Bankmain.UNIVERSE);
		boolean open = bank != null && !bank.isHidden();
		if (open && carriedAtBank == null) { carriedAtBank = loadout.inventory(); }
		else if (!open && carriedAtBank != null)
		{
			boolean changed = !carriedAtBank.equals(loadout.inventory());
			carriedAtBank = null;
			if (changed) { return true; }
		}
		long revision = loadout.loadoutRevision();
		if (revision == checkedLoadout) { return false; }
		checkedLoadout = revision;
		return loadout.carriesAll(allPickups());
	}

	private List<Map<Integer, Integer>> allPickups()
	{
		List<Map<Integer, Integer>> all = new ArrayList<>(pickups);
		all.addAll(binPickups);
		return all;
	}

	private boolean isEnabled(GuidedStop stop)
	{
		return stop.patch == null ? config.enableCompostBins() && stop.bin.isEnabled(config)
			: PatchLocationSelection.isEnabled(config, stop.location());
	}

	private boolean isDone(GuidedStop stop, Instant now)
	{
		return stop.patch == null ? GuidedRunPlan.isComposting(compostBins.getState(stop.bin), now)
			: crops().isDone(stop.patch, now);
	}

	private void forgetRegrownPicks()
	{
		if (pickedEarlier.isEmpty()) { return; }
		Set<String> picked = new HashSet<>();
		for (PatchTimer timer : timers.getTimers())
		{
			if (timer.isPicked()) { picked.add(timer.key()); }
		}
		pickedEarlier.retainAll(picked);
	}

	private GuidedRunPlan.Crops crops() { return new GuidedRunPlan.Crops(timers.getTimers(), pickedEarlier); }

	// Both only ever increase, so the sum changes whenever either does.
	private long progressRevision() { return timers.revision() + compostBins.revision(); }

	private boolean isDiving()
	{
		Player player = client.getLocalPlayer();
		return player != null && GuidedPatch.isDiving(player.getWorldLocation());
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

	/** What to do before Shortest Path can draw a route, or an empty string. */
	private String shortestPathProblem()
	{
		for (Plugin plugin : pluginManager.getPlugins())
		{
			if (SHORTEST_PATH_NAME.equals(plugin.getName()))
			{
				return pluginManager.isPluginActive(plugin) ? ""
					: "Shortest Path is turned off. Enable it in your plugin list to start a guided run.";
			}
		}
		return "Guided runs need the Shortest Path plugin. Install it from the Plugin Hub.";
	}

	private final class ClientProgress implements GuidedPatch.PlayerProgress
	{
		@Override public boolean isFinished(Quest quest) { return quest.getState(client) == QuestState.FINISHED; }
		@Override public boolean isVarbitSet(int varbit) { return client.getVarbitValue(varbit) > 0; }
		@Override public int farmingLevel() { return client.getRealSkillLevel(Skill.FARMING); }
		@Override public int sailingLevel() { return client.getRealSkillLevel(Skill.SAILING); }
	}

	/** Immutable, so the side panel can read it from the event dispatch thread. */
	static final class Status
	{
		static final Status IDLE = new Status(false, "", "", List.of());

		final boolean active;
		final String title;
		final String summary;
		final List<String> details;
		/** A message to show briefly, or an empty string. */
		final String toast;

		Status(boolean active, String title, String summary, List<String> details)
		{
			this(active, title, summary, details, "");
		}

		/** Always a new status, so every click shows its message. */
		static Status toast(String message) { return new Status(false, "", "", List.of(), message); }

		private Status(boolean active, String title, String summary, List<String> details, String toast)
		{
			this.toast = toast;
			this.active = active;
			this.title = title;
			this.summary = summary;
			this.details = List.copyOf(details);
		}
	}
}
