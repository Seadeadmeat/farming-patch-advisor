package com.farmingpatchadvisor;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/** The stops of a run worth visiting now, in order, and why the others were left out. */
final class GuidedRunPlan
{
	/** Farming levels that each allow one more planted spirit tree. At 99 there is no limit. */
	private static final int[] SPIRIT_TREE_LEVELS = {83, 88, 93, 96, 99};

	final List<GuidedStop> stops;
	/** Each locked stop with what the player still needs. */
	final Map<GuidedStop, String> locked;
	/** Each stop that needs nothing yet, with the reason. */
	final Map<GuidedStop, String> notReady;

	private GuidedRunPlan(List<GuidedStop> stops, Map<GuidedStop, String> locked, Map<GuidedStop, String> notReady)
	{
		this.stops = List.copyOf(stops);
		this.locked = Collections.unmodifiableMap(locked);
		this.notReady = Collections.unmodifiableMap(notReady);
	}

	static GuidedRunPlan create(List<GuidedStop> route, GuidedPatch.PlayerProgress progress, Crops crops,
		Function<CompostBinLocation, CompostBinState> bins, Instant now)
	{
		List<GuidedStop> stops = new ArrayList<>();
		Map<GuidedStop, String> locked = new LinkedHashMap<>();
		Map<GuidedStop, String> notReady = new LinkedHashMap<>();
		int spiritTrees = crops.livingSpiritTrees();
		for (GuidedStop stop : route)
		{
			String missing = missing(stop, progress);
			if (!missing.isEmpty())
			{
				locked.put(stop, missing);
				continue;
			}
			if (stop.bin != null)
			{
				if (isComposting(bins.apply(stop.bin), now)) { notReady.put(stop, "still composting"); }
				else { stops.add(stop); }
				continue;
			}
			if (crops.isDone(stop.patch, now))
			{
				notReady.put(stop, crops.isGrowing(stop.patch, now) ? "still growing" : "already grown");
				continue;
			}
			if (stop.patch.getPatchType() == PatchType.SPIRIT_TREE && crops.plantings(stop.patch, now) > 0)
			{
				String next = nextSpiritTreeLevel(spiritTrees, progress.farmingLevel());
				if (!next.isEmpty())
				{
					locked.put(stop, next);
					continue;
				}
				spiritTrees++;
			}
			stops.add(stop);
		}
		return new GuidedRunPlan(stops, locked, notReady);
	}

	private static String missing(GuidedStop stop, GuidedPatch.PlayerProgress progress)
	{
		// Every bin stands beside allotments, so it opens with them.
		return stop.patch != null ? GuidedPatch.find(stop.patch).missingRequirement(progress)
			: GuidedPatch.find(stop.location(), PatchType.ALLOTMENT).missingAccess(progress);
	}

	private static String nextSpiritTreeLevel(int planted, int farmingLevel)
	{
		if (farmingLevel >= 99) { return ""; }
		int level = SPIRIT_TREE_LEVELS[Math.min(planted, SPIRIT_TREE_LEVELS.length - 1)];
		return farmingLevel >= level ? "" : level + " Farming to plant another";
	}

	/** Whether a bin is closed and working, so it needs nothing from the player. */
	static boolean isComposting(CompostBinState state, Instant now)
	{
		return state != null && state.getPhase() == CompostBinPhase.PROCESSING && !state.isReady(now);
	}

	/** The patches to plant on this run, with the count of each that is not already occupied. */
	List<FarmRunPatch> plantings(Crops crops, Instant now)
	{
		List<FarmRunPatch> plantings = new ArrayList<>();
		for (GuidedStop stop : stops)
		{
			int count = stop.patch == null ? 0 : crops.plantings(stop.patch, now);
			if (count > 0)
			{
				plantings.add(new FarmRunPatch(stop.patch.getLocation(), stop.patch.getName(),
					stop.patch.getPatchType(), count));
			}
		}
		return plantings;
	}

	/** One line on what was left out, or an empty string. */
	String skippedSummary()
	{
		List<String> parts = new ArrayList<>();
		if (!locked.isEmpty()) { parts.add(locked.size() + " locked"); }
		if (!notReady.isEmpty()) { parts.add(notReady.size() + " not ready"); }
		return parts.isEmpty() ? "" : "Skipping " + String.join(", ", parts);
	}

	/** One entry per stop left out, with the reason. */
	List<String> skippedDetails()
	{
		List<String> details = new ArrayList<>();
		locked.forEach((stop, missing) -> details.add(stop.fullName() + ": needs " + missing));
		notReady.forEach((stop, reason) -> details.add(stop.fullName() + ": " + reason));
		return details;
	}

	/** The location, with what is there only when the run stops at it more than once. */
	String stopName(GuidedStop stop)
	{
		long visits = stops.stream().filter(other -> other.location().equals(stop.location())).count();
		return visits > 1 ? stop.fullName() : stop.location();
	}

	/** What the tracked timers say about the patches of a run. */
	static final class Crops
	{
		private final Collection<PatchTimer> timers;
		// Picked before the run, so it may have regrown.
		private final Set<String> pickedEarlier;

		Crops(Collection<PatchTimer> timers, Set<String> pickedEarlier)
		{
			this.timers = timers;
			this.pickedEarlier = pickedEarlier;
		}

		/** Whether every patch here needs nothing from the player. One with no timer may be empty, so it does not count. */
		boolean isDone(FarmRunPatch patch, Instant now)
		{
			return count(patch, timer -> isGrowing(timer, now) || isHarvested(timer)) >= patch.getPatchCount();
		}

		private boolean isGrowing(FarmRunPatch patch, Instant now)
		{
			return count(patch, timer -> isGrowing(timer, now)) > 0;
		}

		/** How many patches here are empty, dead or due for replanting. */
		int plantings(FarmRunPatch patch, Instant now)
		{
			int occupied = count(patch, timer -> isGrowing(timer, now) || staysPlanted(timer));
			return Math.max(0, patch.getPatchCount() - occupied);
		}

		int livingSpiritTrees()
		{
			return (int) timers.stream()
				.filter(timer -> timer.getPatchType() == PatchType.SPIRIT_TREE && !timer.isDead()).count();
		}

		private int count(FarmRunPatch patch, java.util.function.Predicate<PatchTimer> condition)
		{
			return (int) timers.stream().filter(timer -> timer.getPatchType() == patch.getPatchType()
				&& PatchLocationCatalog.name(timer.getPatchLocation()).equals(patch.getLocation())
				&& condition.test(timer)).count();
		}

		private static boolean isGrowing(PatchTimer timer, Instant now)
		{
			return !timer.isDead() && !timer.isDiseased() && !timer.isPicked() && timer.getReadyAt().isAfter(now);
		}

		/** Crops that are not replanted after a harvest are finished with once picked or, for spirit trees, checked. */
		private boolean isHarvested(PatchTimer timer)
		{
			if (!staysPlanted(timer) || timer.isDiseased()) { return false; }
			return timer.getPatchType() == PatchType.SPIRIT_TREE
				? timer.getObservedStage() == 1 && timer.getTotalStages() == 1
				: timer.isPicked() && !pickedEarlier.contains(timer.key());
		}

		private static boolean staysPlanted(PatchTimer timer)
		{
			PatchType type = timer.getPatchType();
			return !timer.isDead()
				&& (type == PatchType.BUSH || type == PatchType.CACTUS || type == PatchType.SPIRIT_TREE);
		}
	}
}
