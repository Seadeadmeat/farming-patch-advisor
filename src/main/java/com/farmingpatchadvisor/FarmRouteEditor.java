package com.farmingpatchadvisor;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.awt.Rectangle;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.DataFlavor;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import javax.swing.*;
import net.runelite.client.ui.ColorScheme;

/** A draft editor; only Save writes character preferences. */
final class FarmRouteEditor
{
	private FarmRouteEditor() { }

	static void open(Component parent, FarmRouteManager routes, FarmRunFilter run, BooleanSupplier stillCurrent)
	{
		String profile = routes.profile();
		if (profile == null || !stillCurrent.getAsBoolean())
		{
			JOptionPane.showMessageDialog(parent, "Log in to a character to edit its route.");
			return;
		}
		List<FarmRunFilter> availableRuns = availableRuns(routes);
		if (availableRuns.isEmpty())
		{
			JOptionPane.showMessageDialog(parent, "Enable patches and locations in settings first.");
			return;
		}
		if (!availableRuns.contains(run))
		{
			run = availableRuns.contains(FarmRunFilter.ALL) ? FarmRunFilter.ALL : availableRuns.get(0);
		}
		DefaultListModel<FarmRunPatch> model = new DefaultListModel<>();
		Map<FarmRunFilter, RouteLibraryDraft> drafts = new EnumMap<>(FarmRunFilter.class);
		RouteEditorState state = new RouteEditorState(run);
		state.library = routes.loadLibrary(profile, run);
		drafts.put(run, state.library);
		JList<FarmRunPatch> list = new JList<>(model);
		list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		list.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		list.setCellRenderer(new DefaultListCellRenderer()
		{
			@Override public Component getListCellRendererComponent(JList<?> l, Object value, int index,
				boolean selected, boolean focus)
			{
				FarmRunPatch p = (FarmRunPatch) value;
				int width = Math.max(170, l.getWidth() - 30);
				boolean grouped = state.groups.containsKey(FarmRouteManager.key(p));
				String name = (grouped ? p.getLocation() : p.getDisplayName())
					.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
				return super.getListCellRendererComponent(l,
					"<html><body style='width:" + width + "px'>" + (index + 1) + ". " + name
						+ (grouped ? "" : " — " + p.getPatchType().getDisplayName()) + "</body></html>",
					index, selected, focus);
			}
		});
		JComboBox<FarmRunFilter> runSelector = new JComboBox<>(availableRuns.toArray(new FarmRunFilter[0]));
		runSelector.setSelectedItem(state.run);
		JComboBox<String> routeSelector = new JComboBox<>();
		routeSelector.setRenderer(new DefaultListCellRenderer()
		{
			@Override public Component getListCellRendererComponent(JList<?> l, Object value, int index,
				boolean selected, boolean focus)
			{
				String id = (String) value;
				String label = id == null ? "" : state.library.label(id);
				if (id != null && id.equals(state.library.active())) { label += " (in use when saved)"; }
				putClientProperty("html.disable", true);
				return super.getListCellRendererComponent(l, label, index, selected, focus);
			}
		});
		JComboBox<RouteTeleport> teleport = new JComboBox<>();
		JLabel preview = new JLabel();
		boolean[] loading = {false};
		list.addListSelectionListener(e ->
		{
			FarmRunPatch p = list.getSelectedValue();
			if (!loading[0] && p != null)
			{
				loading[0] = true;
				teleport.setModel(new DefaultComboBoxModel<>(RouteTeleport.viableValues(p)));
				teleport.setSelectedItem(state.choices.getOrDefault(FarmRouteManager.key(p), RouteTeleport.NONE));
				loading[0] = false;
			}
		});
		teleport.addActionListener(e ->
		{
			FarmRunPatch p = list.getSelectedValue();
			if (!loading[0] && p != null)
			{
				RouteTeleport choice = (RouteTeleport) teleport.getSelectedItem();
				if (choice != null && state.library.editable())
				{
					String key = FarmRouteManager.key(p);
					state.choices.put(key, choice);
					state.editedTeleports.add(key);
					showPreview(preview, state, model);
				}
			}
		});
		JButton up = new JButton("Move up");
		JButton down = new JButton("Move down");
		JButton newRoute = new JButton("New…");
		JButton duplicate = new JButton("Duplicate…");
		JButton rename = new JButton("Rename…");
		JButton delete = new JButton("Delete…");
		JButton use = new JButton("Use for this run");
		JButton addPatches = new JButton("Add patches...");
		JButton removePatch = new JButton("Remove selected");
		Runnable refresh = () ->
		{
			loading[0] = true;
			RouteDraft draft = createDraft(routes, profile, state);
			state.choices = new LinkedHashMap<>(draft.choices);
			state.groups = draft.groups;
			state.initial = draft;
			state.editedTeleports.clear();
			routeSelector.setModel(new DefaultComboBoxModel<>(state.library.options().toArray(new String[0])));
			routeSelector.setSelectedItem(state.library.selected);
			model.clear();
			draft.patches.forEach(model::addElement);
			teleport.setModel(new DefaultComboBoxModel<>());
			boolean editable = state.library.editable();
			for (JButton button : List.of(up, down, addPatches, removePatch, rename, delete)) { button.setEnabled(editable); }
			teleport.setEnabled(editable);
			list.setDragEnabled(editable);
			newRoute.setEnabled(!state.library.full());
			duplicate.setEnabled(!state.library.full());
			use.setEnabled(!state.library.selected.equals(state.library.active()));
			loading[0] = false;
			if (!model.isEmpty()) list.setSelectedIndex(0);
			showPreview(preview, state, model);
		};
		Runnable store = () -> storeDraft(routes, state, model);
		up.addActionListener(e -> { move(model, list, list.getSelectedIndex() - 1); showPreview(preview, state, model); });
		down.addActionListener(e -> { move(model, list, list.getSelectedIndex() + 1); showPreview(preview, state, model); });
		newRoute.addActionListener(e ->
		{
			String name = promptName(parent, state.library, null, "New route", "");
			if (name == null) { return; }
			store.run();
			state.library.add(name, null);
			refresh.run();
		});
		duplicate.addActionListener(e ->
		{
			String name = promptName(parent, state.library, null, "Duplicate route", "");
			if (name == null) { return; }
			store.run();
			NamedFarmRoutes.Route source = state.library.route(state.library.selected);
			if (source == null) { source = routes.defaultSnapshot(state.run); }
			state.library.add(name, source);
			refresh.run();
		});
		rename.addActionListener(e ->
		{
			String name = promptName(parent, state.library, state.library.selected, "Rename route",
				state.library.label(state.library.selected));
			if (name == null) { return; }
			store.run();
			state.library.rename(name);
			refresh.run();
		});
		delete.addActionListener(e ->
		{
			String message = "Delete " + state.library.label(state.library.selected) + " when you save?";
			if (state.library.selected.equals(state.library.active()))
			{
				message += " " + state.library.label(state.library.fallback()) + " will take over.";
			}
			if (JOptionPane.showConfirmDialog(parent, message, "Delete route", JOptionPane.OK_CANCEL_OPTION)
				!= JOptionPane.OK_OPTION) { return; }
			state.library.deleteSelected();
			refresh.run();
		});
		use.addActionListener(e ->
		{
			store.run();
			state.library.useSelected();
			refresh.run();
		});
		routeSelector.addActionListener(e ->
		{
			String selected = (String) routeSelector.getSelectedItem();
			if (loading[0] || selected == null || selected.equals(state.library.selected)) { return; }
			store.run();
			state.library.selected = selected;
			refresh.run();
		});
		addPatches.addActionListener(e ->
		{
			addPatches(parent, routes, state.run, model, list, state.choices, state.groups);
			showPreview(preview, state, model);
		});
		removePatch.addActionListener(e ->
		{
			int selected = list.getSelectedIndex();
			if (selected < 0) { return; }
			model.remove(selected);
			if (!model.isEmpty()) { list.setSelectedIndex(Math.min(selected, model.size() - 1)); }
			else { teleport.setModel(new DefaultComboBoxModel<>()); }
			showPreview(preview, state, model);
		});
		runSelector.addActionListener(e ->
		{
			if (loading[0] || runSelector.getSelectedItem() == state.run)
			{
				return;
			}
			store.run();
			FarmRunFilter selectedRun = (FarmRunFilter) runSelector.getSelectedItem();
			state.run = selectedRun;
			state.library = drafts.computeIfAbsent(selectedRun, value -> routes.loadLibrary(profile, value));
			refresh.run();
		});
		list.setDragEnabled(true);
		list.setDropMode(DropMode.INSERT);
		list.setTransferHandler(new TransferHandler()
		{
			@Override public int getSourceActions(JComponent c) { return MOVE; }
			@Override protected Transferable createTransferable(JComponent c)
			{
				FarmRunPatch p = list.getSelectedValue();
				return p == null ? null : new StringSelection(FarmRouteManager.key(p));
			}
			@Override public boolean canImport(TransferSupport support)
			{
				return state.library.editable() && support.isDrop() && support.isDataFlavorSupported(DataFlavor.stringFlavor);
			}
			@Override public boolean importData(TransferSupport support)
			{
				if (!canImport(support)) { return false; }
				try
				{
					String key = (String) support.getTransferable().getTransferData(DataFlavor.stringFlavor);
					for (int i = 0; i < model.size(); i++)
					{
						if (FarmRouteManager.key(model.get(i)).equals(key))
						{
							int target = ((JList.DropLocation) support.getDropLocation()).getIndex();
							list.setSelectedIndex(i);
							move(model, list, target > i ? target - 1 : target);
							showPreview(preview, state, model);
							return true;
						}
					}
				}
				catch (Exception ex) { return false; }
				return false;
			}
		});
		JPanel header = new JPanel(new GridLayout(0, 1, 0, 6));
		header.add(new JLabel("Farm run:"));
		header.add(runSelector);
		header.add(new JLabel("Saved route:"));
		header.add(routeSelector);
		JPanel actions = new JPanel(new GridLayout(1, 4, 5, 0));
		for (JButton button : List.of(newRoute, duplicate, rename, delete)) { actions.add(button); }
		header.add(actions);
		header.add(use);
		JPanel controls = new JPanel(new GridLayout(0, 1, 0, 6));
		JPanel arrows = new JPanel(new GridLayout(1, 2, 6, 0));
		arrows.add(up); arrows.add(down); controls.add(arrows);
		JPanel membership = new JPanel(new GridLayout(1, 2, 6, 0));
		membership.add(addPatches); membership.add(removePatch); controls.add(membership);
		controls.add(new JLabel("Teleport for selected patch:"));
		controls.add(teleport);
		controls.add(preview);
		JPanel editor = new JPanel(new BorderLayout(0, 8));
		editor.add(header, BorderLayout.NORTH);
		JScrollPane scroll = new JScrollPane(list);
		FarmingPatchPanel.styleNarrowScrollBar(scroll);
		Rectangle screen = parent.getGraphicsConfiguration().getBounds();
		int width = Math.max(260, Math.min(420, screen.width - 120));
		int height = Math.max(130, Math.min(290, screen.height - 370));
		scroll.setPreferredSize(new Dimension(width, height));
		editor.add(scroll, BorderLayout.CENTER);
		editor.add(controls, BorderLayout.SOUTH);
		refresh.run();
		int result = JOptionPane.showOptionDialog(parent, editor, "Farm Run — Route & Teleports",
			JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE, null,
			new String[]{"Save changes", "Cancel"}, "Save changes");
		if (result == 0)
		{
			store.run();
			if (!routes.saveLibraries(profile, drafts, stillCurrent))
			{
				JOptionPane.showMessageDialog(parent, "The character or saved routes changed. Reopen the editor and try again.");
			}
		}
	}

	private static List<FarmRunFilter> availableRuns(FarmRouteManager routes)
	{
		Set<FarmRunType> runTypes = EnumSet.noneOf(FarmRunType.class);
		for (FarmRunPatch patch : routes.availablePatches())
		{
			runTypes.add(patch.getFarmRunType());
		}
		return availableRuns(runTypes);
	}

	static List<FarmRunFilter> availableRuns(Set<FarmRunType> runTypes)
	{
		List<FarmRunFilter> filters = new ArrayList<>();
		for (FarmRunFilter filter : FarmRunFilter.values())
		{
			if (!filter.isCompostOnly() && filter.isAvailable(runTypes))
			{
				filters.add(filter);
			}
		}
		return filters;
	}

	private static RouteDraft createDraft(FarmRouteManager routes, String profile, RouteEditorState state)
	{
		NamedFarmRoutes.Route route = state.library.route(state.library.selected);
		boolean isLegacy = NamedFarmRoutes.LEGACY.equals(state.library.selected);
		List<FarmRunPatch> patches = isLegacy ? routes.visibleLegacyPatches(profile, state.run)
			: route == null ? routes.defaultPatches(state.run) : routes.patchesFor(route);
		Map<String, RouteTeleport> choices = new LinkedHashMap<>();
		for (FarmRunPatch patch : patches)
		{
			RouteTeleport choice = isLegacy ? routes.legacyTeleport(profile, state.run, patch)
				: route == null ? RouteTeleport.NONE : FarmRouteManager.routeTeleport(route, patch);
			choices.put(FarmRouteManager.key(patch), choice);
		}
		state.originalChoices = choices;
		state.originalPatches = patches;
		return groupedDraft(patches, choices, route != null);
	}

	static RouteDraft groupedDraft(List<FarmRunPatch> patches,
		Map<String, RouteTeleport> originalChoices, boolean custom)
	{
		Map<String, Boolean> allotments = new LinkedHashMap<>();
		Map<String, Boolean> flowers = new LinkedHashMap<>();
		for (FarmRunPatch patch : patches)
		{
			if (patch.getPatchType() == PatchType.ALLOTMENT) allotments.put(patch.getLocation(), true);
			if (patch.getPatchType() == PatchType.FLOWER) flowers.put(patch.getLocation(), true);
		}
		List<FarmRunPatch> displayed = new ArrayList<>();
		Map<String, List<FarmRunPatch>> groups = new LinkedHashMap<>();
		Map<String, RouteTeleport> displayedChoices = new LinkedHashMap<>();
		for (FarmRunPatch patch : patches)
		{
			boolean grouped = (patch.getPatchType() == PatchType.ALLOTMENT || patch.getPatchType() == PatchType.FLOWER)
				&& allotments.containsKey(patch.getLocation()) && flowers.containsKey(patch.getLocation());
			if (!grouped)
			{
				displayed.add(patch);
				displayedChoices.put(FarmRouteManager.key(patch),
					originalChoices.getOrDefault(FarmRouteManager.key(patch), RouteTeleport.NONE));
				continue;
			}
			FarmRunPatch stop = new FarmRunPatch(patch.getLocation(), "", PatchType.ALLOTMENT);
			String stopKey = FarmRouteManager.key(stop);
			if (!groups.containsKey(stopKey))
			{
				displayed.add(stop);
				groups.put(stopKey, new ArrayList<>());
				displayedChoices.put(stopKey,
					originalChoices.getOrDefault(FarmRouteManager.key(patch), RouteTeleport.NONE));
			}
			groups.get(stopKey).add(patch);
		}
		return new RouteDraft(displayed, displayedChoices, groups, custom);
	}

	private static RouteDraft currentDraft(RouteEditorState state, DefaultListModel<FarmRunPatch> model)
	{
		List<FarmRunPatch> patches = new ArrayList<>();
		for (int i = 0; i < model.size(); i++)
		{
			patches.add(model.get(i));
		}
		return new RouteDraft(patches, state.choices, state.groups, state.library.editable());
	}

	private static void storeDraft(FarmRouteManager routes, RouteEditorState state, DefaultListModel<FarmRunPatch> model)
	{
		if (!state.library.editable()) { return; }
		RouteDraft current = currentDraft(state, model);
		List<String> keys = current.expandedPatches().stream().map(FarmRouteManager::key)
			.collect(java.util.stream.Collectors.toList());
		List<String> originalKeys = state.initial.expandedPatches().stream().map(FarmRouteManager::key)
			.collect(java.util.stream.Collectors.toList());
		Map<String, RouteTeleport> changes = new LinkedHashMap<>();
		for (FarmRunPatch patch : current.patches)
		{
			String key = FarmRouteManager.key(patch);
			RouteTeleport choice = current.choices.getOrDefault(key, RouteTeleport.NONE);
			if (state.initial.choices.get(key) == choice && !state.editedTeleports.contains(key)) { continue; }
			for (FarmRunPatch member : current.groups.getOrDefault(key, List.of(patch)))
			{
				changes.put(FarmRouteManager.key(member), choice);
			}
		}
		if (keys.equals(originalKeys) && changes.isEmpty()) { return; }
		NamedFarmRoutes.Route route = state.library.route(state.library.selected);
		if (keys.equals(originalKeys))
		{
			Map<String, String> teleports = new LinkedHashMap<>(route.teleports);
			changes.forEach((key, value) -> teleports.put(key, value.name()));
			state.library.update(new NamedFarmRoutes.Route(route.id, route.name, route.stops, teleports));
			return;
		}
		Set<String> available = routes.availablePatches().stream().map(FarmRouteManager::key)
			.collect(java.util.stream.Collectors.toSet());
		state.library.update(route.edit(keys, changes, available));
	}

	private static String promptName(Component parent, RouteLibraryDraft library, String except, String title, String value)
	{
		Object result = JOptionPane.showInputDialog(parent, "Route name (up to 40 characters)", title,
			JOptionPane.PLAIN_MESSAGE, null, null, value);
		if (result == null) { return null; }
		String name = result.toString().strip();
		if (library.nameAvailable(name, except)) { return name; }
		JOptionPane.showMessageDialog(parent, "Choose a unique route name of 1 to 40 characters.");
		return null;
	}

	private static void showPreview(JLabel preview, RouteEditorState state, DefaultListModel<FarmRunPatch> model)
	{
		RouteDraft draft = currentDraft(state, model);
		Map<String, RouteTeleport> choices = draft.expandedChoices();
		for (FarmRunPatch patch : draft.patches)
		{
			String key = FarmRouteManager.key(patch);
			if (draft.choices.get(key) != state.initial.choices.get(key) || state.editedTeleports.contains(key)) { continue; }
			for (FarmRunPatch member : draft.groups.getOrDefault(key, List.of(patch)))
			{
				String memberKey = FarmRouteManager.key(member);
				choices.put(memberKey, state.originalChoices.getOrDefault(memberKey, RouteTeleport.NONE));
			}
		}
		List<FarmRunPatch> previewPatches = draft.patches.equals(state.initial.patches)
			? state.originalPatches : draft.expandedPatches();
		Map<RouteTeleport, Integer> requirements = FarmRouteManager.requirements(previewPatches, choices);
		String names = requirements.entrySet().stream().map(e -> e.getValue() + " × " + e.getKey())
			.collect(java.util.stream.Collectors.joining(", "));
		preview.setText(names.isEmpty() ? "Teleports needed: None" : "Teleports needed: "
			+ (names.length() > 42 ? names.substring(0, 39) + "…" : names));
		preview.setToolTipText(names.isEmpty() ? null : names);
	}

	private static final class RouteEditorState
	{
		private FarmRunFilter run;
		private RouteLibraryDraft library;
		private RouteDraft initial;
		private Map<String, RouteTeleport> originalChoices;
		private List<FarmRunPatch> originalPatches;
		private final Set<String> editedTeleports = new java.util.HashSet<>();
		private Map<String, RouteTeleport> choices;
		private Map<String, List<FarmRunPatch>> groups;

		private RouteEditorState(FarmRunFilter run)
		{
			this.run = run;
		}
	}

	static final class RouteDraft
	{
		private final List<FarmRunPatch> patches;
		private final Map<String, RouteTeleport> choices;
		private final Map<String, List<FarmRunPatch>> groups;
		private final boolean custom;

		private RouteDraft(List<FarmRunPatch> patches, Map<String, RouteTeleport> choices,
			Map<String, List<FarmRunPatch>> groups, boolean custom)
		{
			this.patches = new ArrayList<>(patches);
			this.choices = new LinkedHashMap<>(choices);
			this.groups = new LinkedHashMap<>();
			for (Map.Entry<String, List<FarmRunPatch>> group : groups.entrySet())
			{
				this.groups.put(group.getKey(), new ArrayList<>(group.getValue()));
			}
			this.custom = custom;
		}

		List<FarmRunPatch> displayedPatches() { return new ArrayList<>(patches); }

		List<FarmRunPatch> expandedPatches()
		{
			List<FarmRunPatch> expanded = new ArrayList<>();
			for (FarmRunPatch patch : patches)
			{
				List<FarmRunPatch> members = groups.get(FarmRouteManager.key(patch));
				if (members == null) expanded.add(patch); else expanded.addAll(members);
			}
			return expanded;
		}

		Map<String, RouteTeleport> expandedChoices()
		{
			Map<String, RouteTeleport> expanded = new LinkedHashMap<>();
			for (FarmRunPatch patch : patches)
			{
				String key = FarmRouteManager.key(patch);
				RouteTeleport choice = choices.getOrDefault(key, RouteTeleport.NONE);
				List<FarmRunPatch> members = groups.get(key);
				if (members == null)
				{
					expanded.put(key, choice);
				}
				else
				{
					for (FarmRunPatch member : members)
					{
						expanded.put(FarmRouteManager.key(member), choice);
					}
				}
			}
			return expanded;
		}
	}

	private static void addPatches(Component parent, FarmRouteManager routes, FarmRunFilter run,
		DefaultListModel<FarmRunPatch> model, JList<FarmRunPatch> route,
		Map<String, RouteTeleport> choices, Map<String, List<FarmRunPatch>> groups)
	{
		List<FarmRunPatch> available = routes.availablePatches();
		available.removeIf(p -> !run.includes(p.getFarmRunType()));
		Set<String> existing = new java.util.HashSet<>();
		for (int i = 0; i < model.size(); i++)
		{
			FarmRunPatch patch = model.get(i);
			for (FarmRunPatch member : groups.getOrDefault(FarmRouteManager.key(patch), List.of(patch)))
			{
				existing.add(FarmRouteManager.key(member));
			}
		}
		available.removeIf(p -> existing.contains(FarmRouteManager.key(p)));
		Map<String, RouteTeleport> availableChoices = new LinkedHashMap<>();
		for (FarmRunPatch patch : available)
		{
			availableChoices.put(FarmRouteManager.key(patch), RouteTeleport.NONE);
		}
		RouteDraft availableDraft = groupedDraft(available, availableChoices, true);
		available = availableDraft.patches;
		if (available.isEmpty())
		{
			JOptionPane.showMessageDialog(parent, "Every enabled patch is already in this route.");
			return;
		}
		JList<FarmRunPatch> candidates = new JList<>(available.toArray(new FarmRunPatch[0]));
		candidates.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
		candidates.setVisibleRowCount(Math.min(12, available.size()));
		candidates.setCellRenderer(new DefaultListCellRenderer()
		{
			@Override public Component getListCellRendererComponent(JList<?> l, Object value, int index,
				boolean selected, boolean focus)
			{
				FarmRunPatch patch = (FarmRunPatch) value;
				boolean grouped = availableDraft.groups.containsKey(FarmRouteManager.key(patch));
				return super.getListCellRendererComponent(l,
					(grouped ? patch.getLocation()
						: patch.getDisplayName() + " — " + patch.getPatchType().getDisplayName()),
					index, selected, focus);
			}
		});
		JScrollPane scroll = new JScrollPane(candidates);
		FarmingPatchPanel.styleNarrowScrollBar(scroll);
		int result = JOptionPane.showConfirmDialog(parent, scroll, "Add patches to custom route",
			JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
		if (result != JOptionPane.OK_OPTION) { return; }
		for (FarmRunPatch patch : candidates.getSelectedValuesList())
		{
			model.addElement(patch);
			String key = FarmRouteManager.key(patch);
			choices.put(key, availableDraft.choices.getOrDefault(key, RouteTeleport.NONE));
			if (availableDraft.groups.containsKey(key))
			{
				groups.put(key, new ArrayList<>(availableDraft.groups.get(key)));
			}
		}
		if (!candidates.isSelectionEmpty())
		{
			route.setSelectedIndex(model.size() - 1);
		}
	}

	private static void move(DefaultListModel<FarmRunPatch> model, JList<FarmRunPatch> list, int target)
	{
		int source = list.getSelectedIndex();
		if (source < 0 || target < 0 || target >= model.size() || source == target) { return; }
		FarmRunPatch p = model.remove(source);
		model.add(target, p);
		list.setSelectedIndex(target);
	}
}
