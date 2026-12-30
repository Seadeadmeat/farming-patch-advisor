package com.farmingpatchadvisor;

import com.google.gson.Gson;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import javax.inject.Inject;
import javax.inject.Singleton;
import net.runelite.client.config.ConfigManager;

@Singleton
final class FarmRouteManager
{
	private static final String GROUP = "farming-patch-advisor";
	private final ConfigManager configManager;
	private final FarmingPatchAdvisorConfig config;
	private final FarmRunFilterState filter;
	private final Gson gson;
	private final Map<FarmRunFilter, CachedLibrary> libraries = new java.util.concurrent.ConcurrentHashMap<>();
	private final java.util.concurrent.atomic.AtomicLong revision = new java.util.concurrent.atomic.AtomicLong();

	long revision() { return revision.get(); }

	@Inject
	FarmRouteManager(ConfigManager configManager, FarmingPatchAdvisorConfig config, FarmRunFilterState filter, Gson gson)
	{
		this.configManager = configManager;
		this.config = config;
		this.filter = filter;
		this.gson = gson;
	}

	static String key(FarmRunPatch patch)
	{
		return patch.getLocation() + "~" + patch.getPatchType().name() + "~" + patch.getName();
	}

	List<FarmRunPatch> activePatches()
	{
		return activePatches(filter.getSelected());
	}

	List<FarmRunPatch> activePatches(FarmRunFilter run)
	{
		return activePatches(run, profile());
	}

	private List<FarmRunPatch> activePatches(FarmRunFilter run, String profile)
	{
		NamedFarmRoutes library = library(profile, run);
		if (library != null && NamedFarmRoutes.DEFAULT.equals(library.active)) { return defaultPatches(run); }
		NamedFarmRoutes.Route named = library == null ? null : library.find(library.active);
		if (named != null) { return patchesFor(named); }
		return legacyPatches(run, profile, availablePatches());
	}

	List<FarmRunPatch> patchesFor(NamedFarmRoutes.Route route)
	{
		return order(included(availablePatches(), route.stops), route.stops);
	}

	List<FarmRunPatch> visibleLegacyPatches(String profile, FarmRunFilter run)
	{
		return legacyPatches(run, profile, availablePatches());
	}

	NamedFarmRoutes.Route defaultSnapshot(FarmRunFilter run)
	{
		List<FarmRunPatch> patches = new ArrayList<>(FarmRunCatalog.patches());
		patches.removeIf(p -> !run.includes(p.getFarmRunType()));
		List<String> keys = new ArrayList<>();
		for (FarmRunPatch patch : order(patches, List.of())) { keys.add(key(patch)); }
		return new NamedFarmRoutes.Route(NamedFarmRoutes.DEFAULT, "Default", keys, Map.of());
	}

	private List<FarmRunPatch> legacyPatches(FarmRunFilter run, String profile, List<FarmRunPatch> patches)
	{
		String storedOrder = read(profile, "routeOrder_" + run.name());
		String storedIncluded = read(profile, "routeIncluded_" + run.name());
		List<String> inclusion = routeKeys(storedIncluded);
		if (storedOrder != null && storedIncluded != null
			&& (storedIncluded.isEmpty() || !inclusion.isEmpty()))
		{
			patches = included(patches, inclusion);
		}
		else
		{
			// A corrupt, nonempty membership list must not silently select zero patches.
			patches.removeIf(p -> !run.includes(p.getFarmRunType()));
		}
		return order(patches, routeKeys(storedOrder));
	}

	List<FarmRunPatch> availablePatches()
	{
		List<FarmRunPatch> patches = new ArrayList<>(FarmRunCatalog.patches(config));
		Set<ChecklistPatch> selected = ChecklistPatch.selected(config);
		patches.removeIf(p -> !ChecklistPatch.includes(selected, p.getPatchType()));
		return patches;
	}

	List<FarmRunPatch> defaultPatches(FarmRunFilter run)
	{
		List<FarmRunPatch> patches = availablePatches();
		patches.removeIf(p -> !run.includes(p.getFarmRunType()));
		return order(patches, Collections.emptyList());
	}

	// Keep syntactically valid disabled/future stops; remove duplicates and broken tokens.
	static List<String> routeKeys(String stored)
	{
		if (stored == null || stored.isEmpty()) { return Collections.emptyList(); }
		java.util.LinkedHashSet<String> keys = new java.util.LinkedHashSet<>();
		for (String candidate : stored.split(";", -1))
		{
			if (validRouteKey(candidate)) { keys.add(candidate); }
		}
		return List.copyOf(keys);
	}

	static boolean validRouteKey(String key)
	{
		if (key == null || key.contains(";")) { return false; }
		String[] parts = key.split("~", -1);
		// Most single patches use the location as their display name and have an empty suffix.
		if (parts.length != 3 || parts[0].isBlank() || (!parts[2].isEmpty() && parts[2].isBlank())) { return false; }
		try { PatchType.valueOf(parts[1]); return true; }
		catch (IllegalArgumentException ex) { return false; }
	}

	static List<FarmRunPatch> order(List<FarmRunPatch> patches, List<String> keys)
	{
		Map<String, Integer> ranks = new LinkedHashMap<>();
		for (String key : keys) { ranks.putIfAbsent(key, ranks.size()); }
		List<FarmRunPatch> result = new ArrayList<>(patches);
		result.sort(Comparator.comparing(p -> p.getFarmRunType().ordinal()));
		result.sort(Comparator.comparingInt(p -> ranks.getOrDefault(key(p), Integer.MAX_VALUE)));
		return result;
	}

	static List<FarmRunPatch> included(List<FarmRunPatch> patches, List<String> keys)
	{
		Set<String> included = new java.util.HashSet<>(keys);
		List<FarmRunPatch> result = new ArrayList<>(patches);
		result.removeIf(p -> !included.contains(key(p)));
		return result;
	}

	boolean isCustom(FarmRunFilter run)
	{
		NamedFarmRoutes library = library(profile(), run);
		if (library != null && !NamedFarmRoutes.LEGACY.equals(library.active))
		{
			return !NamedFarmRoutes.DEFAULT.equals(library.active);
		}
		return read("routeOrder_" + run.name()) != null;
	}
	String profile() { return configManager.getRSProfileKey(); }

	private static String libraryKey(FarmRunFilter run) { return "routeLibraryV1_" + run.name(); }

	private NamedFarmRoutes library(String profile, FarmRunFilter run)
	{
		String raw = read(profile, libraryKey(run));
		if (raw == null) { return null; }
		CachedLibrary cached = libraries.get(run);
		if (cached == null || !raw.equals(cached.raw))
		{
			cached = new CachedLibrary(raw, NamedFarmRoutes.decode(gson, raw));
			libraries.put(run, cached);
		}
		return cached.library;
	}

	RouteLibraryDraft loadLibrary(String profile, FarmRunFilter run)
	{
		String raw = read(profile, libraryKey(run));
		NamedFarmRoutes current = library(profile, run);
		boolean needsRecovery = raw != null && current == null;
		NamedFarmRoutes.Route legacy = legacySnapshot(profile, run);
		if (current == null)
		{
			current = new NamedFarmRoutes(legacy == null ? NamedFarmRoutes.DEFAULT : NamedFarmRoutes.LEGACY, List.of());
		}
		return new RouteLibraryDraft(raw, current, legacy, needsRecovery);
	}

	private NamedFarmRoutes.Route legacySnapshot(String profile, FarmRunFilter run)
	{
		String storedOrder = read(profile, "routeOrder_" + run.name());
		String storedIncluded = read(profile, "routeIncluded_" + run.name());
		List<FarmRunPatch> all = new ArrayList<>(FarmRunCatalog.patches());
		List<String> keys = new ArrayList<>();
		for (FarmRunPatch patch : legacyPatches(run, profile, all)) { keys.add(key(patch)); }
		List<String> membership = routeKeys(storedIncluded);
		if (storedOrder != null && storedIncluded != null && (storedIncluded.isEmpty() || !membership.isEmpty()))
		{
			// A removed catalog entry can still belong to a legacy route.
			for (String stop : membership) { if (!keys.contains(stop)) { keys.add(stop); } }
			keys = orderedKeys(keys, routeKeys(storedOrder));
		}
		Map<String, String> teleports = new LinkedHashMap<>();
		for (String stop : keys)
		{
			String teleport = read(profile, "routeTeleport_" + run.name() + "_" + stop);
			if (teleport != null && !RouteTeleport.NONE.name().equals(teleport)) { teleports.put(stop, teleport); }
		}
		return storedOrder == null && storedIncluded == null && teleports.isEmpty() ? null
			: new NamedFarmRoutes.Route(NamedFarmRoutes.LEGACY, "Current saved route", keys, teleports);
	}

	private static List<String> orderedKeys(List<String> keys, List<String> previous)
	{
		Set<String> remaining = new java.util.LinkedHashSet<>(keys);
		List<String> ordered = new ArrayList<>();
		for (String key : previous) { if (remaining.remove(key)) { ordered.add(key); } }
		ordered.addAll(remaining);
		return ordered;
	}

	boolean saveLibraries(String profile, Map<FarmRunFilter, RouteLibraryDraft> drafts,
		java.util.function.BooleanSupplier stillCurrent)
	{
		if (profile == null || !Objects.equals(profile, profile()) || !stillCurrent.getAsBoolean()) { return false; }
		Map<FarmRunFilter, String> changes = new LinkedHashMap<>();
		for (Map.Entry<FarmRunFilter, RouteLibraryDraft> entry : drafts.entrySet())
		{
			FarmRunFilter run = entry.getKey();
			RouteLibraryDraft draft = entry.getValue();
			if (!draft.changed()) { continue; }
			if (!Objects.equals(draft.originalRaw, read(profile, libraryKey(run)))) { return false; }
			String encoded = gson.toJson(draft.snapshot());
			if (NamedFarmRoutes.decode(gson, encoded) == null) { return false; }
			changes.put(run, encoded);
		}
		if (!Objects.equals(profile, profile()) || !stillCurrent.getAsBoolean()) { return false; }
		for (Map.Entry<FarmRunFilter, String> change : changes.entrySet())
		{
			String key = libraryKey(change.getKey());
			RouteLibraryDraft draft = drafts.get(change.getKey());
			if (draft.needsRecovery) { SavedRecords.preserve(configManager, GROUP, profile, key, draft.originalRaw); }
			configManager.setConfiguration(GROUP, profile, key, change.getValue());
		}
		if (!changes.isEmpty()) { revision.incrementAndGet(); }
		return true;
	}

	private static final class CachedLibrary
	{
		private final String raw;
		private final NamedFarmRoutes library;
		private CachedLibrary(String raw, NamedFarmRoutes library) { this.raw = raw; this.library = library; }
	}

	RouteTeleport teleport(FarmRunFilter run, FarmRunPatch patch)
	{
		return teleport(profile(), run, patch);
	}

	private RouteTeleport teleport(String profile, FarmRunFilter run, FarmRunPatch patch)
	{
		NamedFarmRoutes library = library(profile, run);
		if (library != null && NamedFarmRoutes.DEFAULT.equals(library.active)) { return RouteTeleport.NONE; }
		NamedFarmRoutes.Route named = library == null ? null : library.find(library.active);
		return named == null ? legacyTeleport(profile, run, patch) : routeTeleport(named, patch);
	}

	RouteTeleport legacyTeleport(String profile, FarmRunFilter run, FarmRunPatch patch)
	{
		return parseTeleport(read(profile, "routeTeleport_" + run.name() + "_" + key(patch)), patch);
	}

	static RouteTeleport routeTeleport(NamedFarmRoutes.Route route, FarmRunPatch patch)
	{
		return parseTeleport(route.teleports.get(key(patch)), patch);
	}

	private static RouteTeleport parseTeleport(String value, FarmRunPatch patch)
	{
		try
		{
			RouteTeleport teleport = value == null ? RouteTeleport.NONE : RouteTeleport.valueOf(value);
			return teleport.isViableFor(patch) ? teleport : RouteTeleport.NONE;
		}
		catch (IllegalArgumentException ex) { return RouteTeleport.NONE; }
	}

	Map<RouteTeleport, Integer> requirements()
	{
		FarmRunFilter run = filter.getSelected();
		return requirements(run, activePatches(run));
	}

	/** Teleports chosen for these stops of a run's active route. */
	Map<RouteTeleport, Integer> requirements(FarmRunFilter run, List<FarmRunPatch> patches)
	{
		String profile = profile();
		Map<String, RouteTeleport> choices = new LinkedHashMap<>();
		for (FarmRunPatch patch : patches) { choices.put(key(patch), teleport(profile, run, patch)); }
		return requirements(patches, choices);
	}

	static List<String> mergeOrder(List<String> visible, List<String> previous)
	{
		List<String> result = new ArrayList<>();
		int next = 0;
		for (String key : previous)
		{
			if (visible.contains(key))
			{
				if (next < visible.size()) { result.add(visible.get(next++)); }
			}
			else if (!result.contains(key)) { result.add(key); }
		}
		while (next < visible.size()) { result.add(visible.get(next++)); }
		return result;
	}

	static Map<RouteTeleport, Integer> requirements(List<FarmRunPatch> patches, Map<String, RouteTeleport> choices)
	{
		Map<RouteTeleport, Integer> requirements = new LinkedHashMap<>();
		// Multiple patches in one stop share travel when adjacent in the route.
		String previousStop = null;
		for (FarmRunPatch patch : patches)
		{
			RouteTeleport teleport = choices.getOrDefault(key(patch), RouteTeleport.NONE);
			String stop = patch.getLocation() + "~" + teleport.name();
			if (teleport != RouteTeleport.NONE && !stop.equals(previousStop))
			{
				requirements.merge(teleport, 1, teleport.consumable ? Integer::sum : Math::max);
			}
			previousStop = stop;
		}
		return requirements;
	}

	private String read(String key)
	{
		return read(profile(), key);
	}

	private String read(String profile, String key)
	{
		return profile == null ? null : configManager.getConfiguration(GROUP, profile, key);
	}
}
