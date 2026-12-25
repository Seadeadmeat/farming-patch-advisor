package com.farmingpatchadvisor;

import java.util.ArrayList;
import java.util.Arrays;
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
	private final java.util.concurrent.atomic.AtomicLong revision = new java.util.concurrent.atomic.AtomicLong();

	long revision() { return revision.get(); }

	@Inject
	FarmRouteManager(ConfigManager configManager, FarmingPatchAdvisorConfig config, FarmRunFilterState filter)
	{
		this.configManager = configManager;
		this.config = config;
		this.filter = filter;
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
		List<FarmRunPatch> patches = availablePatches();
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

	List<FarmRunPatch> ordered(List<FarmRunPatch> patches, FarmRunFilter run)
	{
		String stored = read("routeOrder_" + run.name());
		return order(patches, routeKeys(stored));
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
		if (parts.length != 3 || parts[0].isBlank() || parts[2].isBlank()) { return false; }
		try { PatchType.valueOf(parts[1]); return true; }
		catch (IllegalArgumentException ex) { return false; }
	}

	private void preserveMalformed(String profile, String key, String raw)
	{
		if (raw != null && !raw.isEmpty()
			&& Arrays.stream(raw.split(";", -1)).anyMatch(value -> !validRouteKey(value)))
		{
			SavedRecords.preserve(configManager, GROUP, profile, key, raw);
		}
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

	boolean isCustom(FarmRunFilter run) { return read("routeOrder_" + run.name()) != null; }
	String profile() { return configManager.getRSProfileKey(); }

	RouteTeleport teleport(FarmRunFilter run, FarmRunPatch patch)
	{
		return teleport(profile(), run, patch);
	}

	private RouteTeleport teleport(String profile, FarmRunFilter run, FarmRunPatch patch)
	{
		String value = read(profile, "routeTeleport_" + run.name() + "_" + key(patch));
		try
		{
			RouteTeleport teleport = value == null ? RouteTeleport.NONE : RouteTeleport.valueOf(value);
			return teleport.isViableFor(patch) ? teleport : RouteTeleport.NONE;
		}
		catch (IllegalArgumentException ex) { return RouteTeleport.NONE; }
	}

	boolean save(String profile, FarmRunFilter run, List<FarmRunPatch> patches,
		Map<String, RouteTeleport> choices, boolean custom)
	{
		if (profile == null || !Objects.equals(profile, profile()) || run == null || patches == null || choices == null
			|| patches.stream().anyMatch(p -> p == null || !validRouteKey(key(p)))
			|| choices.entrySet().stream().anyMatch(e -> !validRouteKey(e.getKey()) || e.getValue() == null))
		{
			return false;
		}
		String orderKey = "routeOrder_" + run.name();
		String includedKey = "routeIncluded_" + run.name();
		String previous = read(profile, orderKey);
		String previousIncluded = read(profile, includedKey);
		preserveMalformed(profile, orderKey, previous);
		preserveMalformed(profile, includedKey, previousIncluded);
		if (custom)
		{
			// Preserve disabled stops so reenabling an area does not lose its position.
			List<String> keys = new ArrayList<>();
			for (FarmRunPatch p : patches) { keys.add(key(p)); }
			keys = mergeOrder(keys, routeKeys(previous));
			configManager.setConfiguration(GROUP, profile, orderKey, String.join(";", keys));
			List<String> included = new ArrayList<>();
			for (FarmRunPatch p : patches) { included.add(key(p)); }
			if (previousIncluded != null)
			{
				Set<String> available = new java.util.HashSet<>();
				for (FarmRunPatch p : availablePatches()) { available.add(key(p)); }
				for (String previousKey : routeKeys(previousIncluded))
				{
					if (!available.contains(previousKey) && !included.contains(previousKey))
					{
						included.add(previousKey);
					}
				}
			}
			configManager.setConfiguration(GROUP, profile, includedKey, String.join(";", included));
		}
		else
		{
			configManager.unsetConfiguration(GROUP, profile, orderKey);
			configManager.unsetConfiguration(GROUP, profile, "routeIncluded_" + run.name());
		}
		for (Map.Entry<String, RouteTeleport> choice : choices.entrySet())
		{
			String key = "routeTeleport_" + run.name() + "_" + choice.getKey();
			String prior = read(profile, key);
			if (prior != null)
			{
				try { RouteTeleport.valueOf(prior); }
				catch (IllegalArgumentException ex) { SavedRecords.preserve(configManager, GROUP, profile, key, prior); }
			}
			configManager.setConfiguration(GROUP, profile, key, choice.getValue().name());
		}
		revision.incrementAndGet();
		return true;
	}

	Map<RouteTeleport, Integer> requirements()
	{
		FarmRunFilter run = filter.getSelected();
		String profile = profile();
		List<FarmRunPatch> active = activePatches(run, profile);
		Map<String, RouteTeleport> choices = new LinkedHashMap<>();
		for (FarmRunPatch patch : active) { choices.put(key(patch), teleport(profile, run, patch)); }
		return requirements(active, choices);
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
