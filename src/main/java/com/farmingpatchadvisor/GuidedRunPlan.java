package com.farmingpatchadvisor;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** The stops of the active route worth visiting now, in route order, and why the others were left out. */
final class GuidedRunPlan
{
	final List<FarmRunPatch> stops;
	/** Each locked patch with what the player still needs. */
	final Map<FarmRunPatch, String> locked;
	final List<FarmRunPatch> growing;
	final List<FarmRunPatch> unsupported;

	private GuidedRunPlan(List<FarmRunPatch> stops, Map<FarmRunPatch, String> locked, List<FarmRunPatch> growing,
		List<FarmRunPatch> unsupported)
	{
		this.stops = List.copyOf(stops);
		this.locked = Collections.unmodifiableMap(locked);
		this.growing = List.copyOf(growing);
		this.unsupported = List.copyOf(unsupported);
	}

	static GuidedRunPlan create(List<FarmRunPatch> route, GuidedPatch.PlayerProgress progress,
		Collection<PatchTimer> timers, Instant now)
	{
		List<FarmRunPatch> stops = new ArrayList<>();
		Map<FarmRunPatch, String> locked = new LinkedHashMap<>();
		List<FarmRunPatch> growing = new ArrayList<>();
		List<FarmRunPatch> unsupported = new ArrayList<>();
		for (FarmRunPatch patch : route)
		{
			GuidedPatch guided = GuidedPatch.find(patch);
			String missing = guided == null ? "" : guided.missingRequirement(progress);
			if (guided == null) { unsupported.add(patch); }
			else if (!missing.isEmpty()) { locked.put(patch, missing); }
			else if (isGrowing(timers, patch, now)) { growing.add(patch); }
			else { stops.add(patch); }
		}
		return new GuidedRunPlan(stops, locked, growing, unsupported);
	}

	/** Whether a patch needs nothing from the player. A patch with no timer may be empty, so it does not count. */
	static boolean isGrowing(Collection<PatchTimer> timers, FarmRunPatch patch, Instant now)
	{
		for (PatchTimer timer : timers)
		{
			if (timer.getPatchType() == patch.getPatchType()
				&& !timer.isDead() && !timer.isDiseased() && !timer.isPicked()
				&& timer.getReadyAt().isAfter(now)
				&& PatchLocationCatalog.name(timer.getPatchLocation()).equals(patch.getLocation()))
			{
				return true;
			}
		}
		return false;
	}

	/** One line on what was left out, or an empty string. */
	String skippedSummary()
	{
		List<String> parts = new ArrayList<>();
		if (!locked.isEmpty()) { parts.add(locked.size() + " locked"); }
		if (!growing.isEmpty()) { parts.add(growing.size() + " growing"); }
		if (!unsupported.isEmpty()) { parts.add(unsupported.size() + " not guided"); }
		return parts.isEmpty() ? "" : "Skipping " + String.join(", ", parts);
	}

	/** One entry per patch left out, with the reason. */
	List<String> skippedDetails()
	{
		List<String> details = new ArrayList<>();
		locked.forEach((patch, missing) -> details.add(fullName(patch) + ": needs " + missing));
		for (FarmRunPatch patch : growing) { details.add(fullName(patch) + ": still growing"); }
		for (FarmRunPatch patch : unsupported) { details.add(fullName(patch) + ": not guided yet"); }
		return details;
	}

	/** The location, with the patch type only when the run stops there more than once. */
	String stopName(FarmRunPatch stop)
	{
		long visits = stops.stream().filter(patch -> patch.getLocation().equals(stop.getLocation())).count();
		return visits > 1 ? fullName(stop) : stop.getLocation();
	}

	private static String fullName(FarmRunPatch patch)
	{
		return patch.getLocation() + " " + patch.getPatchType().getDisplayName().toLowerCase(Locale.ROOT);
	}
}
