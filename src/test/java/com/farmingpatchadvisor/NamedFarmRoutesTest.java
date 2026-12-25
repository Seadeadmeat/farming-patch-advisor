package com.farmingpatchadvisor;

import com.google.gson.Gson;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.Test;

import static org.junit.Assert.*;

public class NamedFarmRoutesTest
{
	private static final String HERE = "Here~HERB~";
	private static final String HIDDEN = "Disabled location~HERB~";
	private static final String THERE = "There~HERB~";
	private final Gson gson = new Gson();

	@Test public void duplicationPreservesLegacyAndActivationIsExplicit()
	{
		NamedFarmRoutes.Route legacy = new NamedFarmRoutes.Route(NamedFarmRoutes.LEGACY, "Current saved route",
			List.of(HERE, HIDDEN, THERE), Map.of(HIDDEN, "FUTURE_TELEPORT", HERE, "NONE"));
		NamedFarmRoutes original = new NamedFarmRoutes(NamedFarmRoutes.LEGACY, List.of());
		RouteLibraryDraft draft = new RouteLibraryDraft(null, original, legacy, false);
		assertFalse(draft.changed());
		draft.add("Quick herbs", legacy);
		String copyId = draft.selected;
		assertEquals(NamedFarmRoutes.LEGACY, draft.active());
		assertEquals(legacy.stops, draft.route(copyId).stops);
		assertEquals(legacy.teleports, draft.route(copyId).teleports);
		draft.rename("Herbs after work");
		assertEquals(copyId, draft.selected);
		draft.useSelected();
		NamedFarmRoutes restored = NamedFarmRoutes.decode(gson, gson.toJson(draft.snapshot()));
		assertNotNull(restored);
		assertEquals(copyId, restored.active);
		assertEquals("Herbs after work", restored.find(copyId).name);
		assertEquals(legacy.teleports, restored.find(copyId).teleports);
		assertTrue(original.entries.isEmpty());
	}

	@Test public void editPreservesHiddenStopsButRemovesVisibleOmissions()
	{
		NamedFarmRoutes.Route route = NamedFarmRoutes.Route.create("Herbs");
		route = new NamedFarmRoutes.Route(route.id, route.name, List.of(HERE, HIDDEN, THERE),
			Map.of(HIDDEN, "FUTURE_TELEPORT", THERE, "NONE"));
		NamedFarmRoutes.Route edited = route.edit(List.of(HERE), Map.of(HERE, RouteTeleport.NONE), Set.of(HERE, THERE));
		assertEquals(List.of(HERE, HIDDEN), edited.stops);
		assertEquals(Map.of(HERE, "NONE", HIDDEN, "FUTURE_TELEPORT"), edited.teleports);
		assertEquals(List.of(HERE, HIDDEN, THERE), route.stops);
	}

	@Test public void deletingActiveRouteUsesLegacyWhenAvailable()
	{
		NamedFarmRoutes.Route active = NamedFarmRoutes.Route.create("Herbs");
		NamedFarmRoutes.Route legacy = active.named(NamedFarmRoutes.LEGACY, "Current saved route");
		NamedFarmRoutes original = new NamedFarmRoutes(active.id, List.of(active));
		RouteLibraryDraft withLegacy = new RouteLibraryDraft(null, original, legacy, false);
		withLegacy.deleteSelected();
		assertEquals(NamedFarmRoutes.LEGACY, withLegacy.active());
		RouteLibraryDraft withoutLegacy = new RouteLibraryDraft(null, original, null, false);
		withoutLegacy.deleteSelected();
		assertEquals(NamedFarmRoutes.DEFAULT, withoutLegacy.active());
	}

	@Test public void validatesNamesAndRejectsUnrecognizedSavedData()
	{
		NamedFarmRoutes.Route active = NamedFarmRoutes.Route.create("Trees");
		RouteLibraryDraft draft = new RouteLibraryDraft(null, new NamedFarmRoutes(active.id, List.of(active)), null, false);
		assertFalse(draft.nameAvailable("trees", null));
		assertFalse(draft.nameAvailable("Default", null));
		assertTrue(draft.nameAvailable("TREES", active.id));
		assertNull(NamedFarmRoutes.decode(gson, "{\"schema\":2,\"active\":\"default\",\"entries\":[]}"));
		assertNull(NamedFarmRoutes.decode(gson, "{\"schema\":1,\"active\":\"missing\",\"entries\":[]}"));
		assertNull(NamedFarmRoutes.decode(gson, "{broken"));
	}

	@Test public void everyCatalogPatchHasAValidSaveKey()
	{
		for (FarmRunPatch patch : FarmRunCatalog.patches())
		{
			String key = FarmRouteManager.key(patch);
			assertEquals(key, List.of(key), FarmRouteManager.routeKeys(key));
		}
	}
}
