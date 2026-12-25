package com.farmingpatchadvisor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Changes live here until the editor's Save button is pressed. */
final class RouteLibraryDraft
{
	final String originalRaw;
	final boolean needsRecovery;
	private final NamedFarmRoutes original;
	private final NamedFarmRoutes.Route legacy;
	private final Map<String, NamedFarmRoutes.Route> entries = new LinkedHashMap<>();
	private String active;
	String selected;

	RouteLibraryDraft(String originalRaw, NamedFarmRoutes original, NamedFarmRoutes.Route legacy, boolean needsRecovery)
	{
		this.originalRaw = originalRaw;
		this.original = original;
		this.legacy = legacy;
		this.needsRecovery = needsRecovery;
		original.entries.forEach(route -> entries.put(route.id, route));
		active = NamedFarmRoutes.LEGACY.equals(original.active) && legacy == null ? NamedFarmRoutes.DEFAULT : original.active;
		selected = active;
	}

	NamedFarmRoutes snapshot() { return new NamedFarmRoutes(active, new ArrayList<>(entries.values())); }
	boolean changed() { return !original.active.equals(active) || !original.entries.equals(snapshot().entries); }
	String active() { return active; }
	String fallback() { return legacy == null ? NamedFarmRoutes.DEFAULT : NamedFarmRoutes.LEGACY; }
	NamedFarmRoutes.Route route(String id) { return NamedFarmRoutes.LEGACY.equals(id) ? legacy : entries.get(id); }
	boolean editable() { return entries.containsKey(selected); }
	boolean full() { return entries.size() >= NamedFarmRoutes.MAX_ROUTES; }
	void useSelected() { active = selected; }

	List<String> options()
	{
		List<String> options = new ArrayList<>();
		options.add(NamedFarmRoutes.DEFAULT);
		if (legacy != null) { options.add(NamedFarmRoutes.LEGACY); }
		options.addAll(entries.keySet());
		return options;
	}

	String label(String id)
	{
		if (NamedFarmRoutes.DEFAULT.equals(id)) { return "Default"; }
		NamedFarmRoutes.Route route = route(id);
		return route == null ? "Current saved route" : route.name;
	}

	boolean nameAvailable(String name, String except)
	{
		return NamedFarmRoutes.validName(name)
			&& entries.values().stream().noneMatch(route -> !route.id.equals(except) && route.name.equalsIgnoreCase(name));
	}

	void add(String name, NamedFarmRoutes.Route source)
	{
		if (full() || !nameAvailable(name, null)) { throw new IllegalArgumentException("Invalid route name or limit reached"); }
		NamedFarmRoutes.Route route = NamedFarmRoutes.Route.create(name);
		if (source != null) { route = source.named(route.id, name); }
		update(route);
		selected = route.id;
	}

	void rename(String name)
	{
		if (!editable() || !nameAvailable(name, selected)) { throw new IllegalArgumentException("Invalid route name"); }
		update(route(selected).named(selected, name));
	}

	void update(NamedFarmRoutes.Route route) { entries.put(route.id, route); }

	void deleteSelected()
	{
		if (!editable()) { return; }
		entries.remove(selected);
		if (active.equals(selected)) { active = fallback(); }
		selected = active;
	}
}
