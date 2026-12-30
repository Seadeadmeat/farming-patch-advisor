package com.farmingpatchadvisor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** One place a guided run sends the player: the patches of one type at a location, or a compost bin. */
final class GuidedStop
{
	/** Null for a compost bin. */
	final FarmRunPatch patch;
	/** Null for a farm patch. */
	final CompostBinLocation bin;

	private GuidedStop(FarmRunPatch patch, CompostBinLocation bin)
	{
		this.patch = patch;
		this.bin = bin;
	}

	static GuidedStop of(FarmRunPatch patch) { return new GuidedStop(patch, null); }

	static GuidedStop of(CompostBinLocation bin) { return new GuidedStop(null, bin); }

	/**
	 * Orders a run's stops. A built-in route lists every patch of one type before the next, so its patches
	 * are gathered by location; a route the player ordered is kept. Bins follow the patches beside them.
	 */
	static List<GuidedStop> route(List<FarmRunPatch> patches, List<CompostBinLocation> bins, boolean keepOrder)
	{
		List<GuidedStop> stops = new ArrayList<>();
		if (keepOrder)
		{
			for (FarmRunPatch patch : patches) { stops.add(of(patch)); }
		}
		else
		{
			Map<String, List<GuidedStop>> byLocation = new LinkedHashMap<>();
			for (FarmRunPatch patch : patches)
			{
				byLocation.computeIfAbsent(patch.getLocation(), location -> new ArrayList<>()).add(of(patch));
			}
			byLocation.values().forEach(stops::addAll);
		}
		for (CompostBinLocation bin : bins)
		{
			int position = stops.size();
			for (int i = 0; i < stops.size(); i++)
			{
				if (stops.get(i).location().equals(bin.getDisplayName())) { position = i + 1; }
			}
			stops.add(position, of(bin));
		}
		return stops;
	}

	String location() { return patch == null ? bin.getDisplayName() : patch.getLocation(); }

	/** The location and what to do there, such as "Falador allotments". */
	String fullName()
	{
		if (patch == null) { return location() + " compost bin"; }
		String type = patch.getPatchType().getDisplayName();
		if (type.equals(location())) { return type; }
		return location() + " " + (patch.getPatchCount() > 1 ? patch.getName() : type).toLowerCase(Locale.ROOT);
	}
}
