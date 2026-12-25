package com.farmingpatchadvisor;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** One versioned record per character and farm run. Built-in choices are never written as routes. */
final class NamedFarmRoutes
{
	static final String DEFAULT = "default";
	static final String LEGACY = "legacy";
	static final int MAX_ROUTES = 32;
	final int schema;
	final String active;
	final List<Route> entries;

	NamedFarmRoutes(String active, List<Route> entries)
	{
		schema = 1;
		this.entries = List.copyOf(entries);
		this.active = active;
	}

	static NamedFarmRoutes decode(Gson gson, String raw)
	{
		try
		{
			NamedFarmRoutes library = gson.fromJson(raw, NamedFarmRoutes.class);
			if (library == null || library.schema != 1 || library.entries == null
				|| library.entries.size() > MAX_ROUTES) { return null; }
			List<Route> valid = new ArrayList<>();
			for (Route entry : library.entries)
			{
				if (entry == null || entry.id == null || !entry.id.matches("[a-f0-9-]{36}")
					|| !validName(entry.name) || entry.stops == null || entry.teleports == null
					|| entry.stops.stream().anyMatch(k -> !FarmRouteManager.validRouteKey(k))
					|| entry.teleports.entrySet().stream().anyMatch(e ->
						!FarmRouteManager.validRouteKey(e.getKey()) || e.getValue() == null)
					|| valid.stream().anyMatch(r -> r.id.equals(entry.id)
						|| r.name.equalsIgnoreCase(entry.name))) { return null; }
				valid.add(new Route(entry.id, entry.name, entry.stops, entry.teleports));
			}
			if (!DEFAULT.equals(library.active) && !LEGACY.equals(library.active)
				&& valid.stream().noneMatch(r -> r.id.equals(library.active))) { return null; }
			return new NamedFarmRoutes(library.active, valid);
		}
		catch (JsonParseException | IllegalArgumentException ex) { return null; }
	}

	static boolean validName(String name)
	{
		return name != null && !name.isBlank() && name.length() <= 40 && name.equals(name.strip())
			&& name.codePoints().noneMatch(Character::isISOControl)
			&& !name.equalsIgnoreCase("Default") && !name.equalsIgnoreCase("Current saved route");
	}

	Route find(String id)
	{
		for (Route route : entries) { if (route.id.equals(id)) { return route; } }
		return null;
	}

	static final class Route
	{
		final String id;
		final String name;
		final List<String> stops;
		final Map<String, String> teleports;

		Route(String id, String name, List<String> stops, Map<String, String> teleports)
		{
			this.id = id;
			this.name = name;
			this.stops = List.copyOf(new LinkedHashSet<>(stops));
			this.teleports = Map.copyOf(teleports);
		}

		static Route create(String name)
		{
			return new Route(UUID.randomUUID().toString(), name, List.of(), Map.of());
		}

		Route named(String id, String name) { return new Route(id, name, stops, teleports); }

		Route edit(List<String> visible, Map<String, RouteTeleport> choices, java.util.Set<String> available)
		{
			// Remove intentionally omitted visible stops before merging the order of hidden ones.
			List<String> retained = new ArrayList<>();
			for (String key : stops)
			{
				if (!available.contains(key) || visible.contains(key)) { retained.add(key); }
			}
			Map<String, String> updated = new LinkedHashMap<>(teleports);
			updated.keySet().removeIf(key -> available.contains(key) && !visible.contains(key));
			choices.forEach((key, value) -> updated.put(key, value.name()));
			return new Route(id, name, FarmRouteManager.mergeOrder(visible, retained), updated);
		}

		@Override public boolean equals(Object other)
		{
			if (!(other instanceof Route)) { return false; }
			Route route = (Route) other;
			return id.equals(route.id) && name.equals(route.name) && stops.equals(route.stops)
				&& teleports.equals(route.teleports);
		}

		@Override public int hashCode() { return Objects.hash(id, name, stops, teleports); }
	}
}
