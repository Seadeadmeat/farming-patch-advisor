package com.farmingpatchadvisor;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Immutable presentation shared by the on-screen and side-panel checklists. */
final class FarmChecklistView
{
	static final String SUPPLIES = "Supplies";
	static final String TELEPORTS = "Teleports";
	static final String COMPOST = "Compost Bins";

	final String title;
	final List<Group> groups;
	final int complete;
	final int total;

	FarmChecklistView(String title, List<Group> groups)
	{
		this.title = title;
		this.groups = List.copyOf(groups);
		int ready = 0;
		int count = 0;
		for (Group group : groups)
		{
			for (Row row : group.rows)
			{
				count++;
				if (row.complete) { ready++; }
			}
		}
		complete = ready;
		total = count;
	}

	static FarmChecklistView from(FarmRunFilter filter, List<FarmingLoadout.ChecklistItem> supplies,
		List<FarmingLoadout.ChecklistItem> teleports, List<FarmingLoadout.ChecklistItem> compost)
	{
		List<Group> groups = new ArrayList<>();
		addGroup(groups, SUPPLIES, supplies);
		addGroup(groups, TELEPORTS, teleports);
		addGroup(groups, COMPOST, compost);
		return new FarmChecklistView(filter.isCompostOnly() ? "Compost Run Checklist" : "Farm Run Checklist", groups);
	}

	private static void addGroup(List<Group> groups, String name, List<FarmingLoadout.ChecklistItem> items)
	{
		if (items.isEmpty()) { return; }
		List<Row> rows = new ArrayList<>(items.size());
		for (FarmingLoadout.ChecklistItem item : items)
		{
			rows.add(new Row(item.getName(), item.amount(), item.getOwned() >= item.getNeeded(), item.isSeed()));
		}
		groups.add(new Group(name, rows));
	}

	String progress()
	{
		return complete + "/" + total + " ready";
	}

	@Override
	public boolean equals(Object other)
	{
		if (!(other instanceof FarmChecklistView)) { return false; }
		FarmChecklistView view = (FarmChecklistView) other;
		return title.equals(view.title) && groups.equals(view.groups);
	}

	@Override
	public int hashCode() { return Objects.hash(title, groups); }

	static final class Group
	{
		final String title;
		final List<Row> rows;

		Group(String title, List<Row> rows)
		{
			this.title = title;
			this.rows = List.copyOf(rows);
		}

		@Override
		public boolean equals(Object other)
		{
			if (!(other instanceof Group)) { return false; }
			Group group = (Group) other;
			return title.equals(group.title) && rows.equals(group.rows);
		}

		@Override
		public int hashCode() { return Objects.hash(title, rows); }
	}

	static final class Row
	{
		final String label;
		final String amount;
		final boolean complete;
		final boolean seed;
		private final String markedLabel;

		Row(String label, String amount, boolean complete, boolean seed)
		{
			this.label = label;
			this.amount = amount;
			this.complete = complete;
			this.seed = seed;
			this.markedLabel = (complete ? "[x] " : "[ ] ") + label;
		}

		String markedLabel() { return markedLabel; }

		@Override
		public boolean equals(Object other)
		{
			if (!(other instanceof Row)) { return false; }
			Row row = (Row) other;
			return label.equals(row.label) && amount.equals(row.amount) && complete == row.complete && seed == row.seed;
		}

		@Override
		public int hashCode() { return Objects.hash(label, amount, complete, seed); }
	}
}
