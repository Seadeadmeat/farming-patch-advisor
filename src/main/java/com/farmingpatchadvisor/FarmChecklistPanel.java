package com.farmingpatchadvisor;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.util.Objects;
import java.util.ArrayList;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JToggleButton;
import net.runelite.client.ui.ColorScheme;

/** EDT-owned, scrollable with the patch list rather than consuming the fixed header. */
final class FarmChecklistPanel extends JPanel
{
	private static final Color READY = new Color(115, 215, 145);
	private static final Color MISSING = new Color(255, 138, 123);
	private final JToggleButton toggle = new JToggleButton();
	private final JLabel summary = new JLabel("Updating…");
	private final JPanel rows = new JPanel();
	private FarmChecklistView model;
	private final List<RowBinding> bindings = new ArrayList<>();
	private Color seedColor;
	private Color requiredColor;

	FarmChecklistPanel()
	{
		setLayout(new BorderLayout());
		setAlignmentX(Component.LEFT_ALIGNMENT);
		setBackground(ColorScheme.DARKER_GRAY_COLOR);
		setBorder(BorderFactory.createLineBorder(ColorScheme.BORDER_COLOR));
		JPanel header = new JPanel(new BorderLayout(4, 0));
		header.setOpaque(false);
		header.setBorder(BorderFactory.createEmptyBorder(3, 6, 3, 8));
		toggle.setFont(toggle.getFont().deriveFont(Font.BOLD, 12f));
		toggle.setForeground(Color.WHITE);
		toggle.setContentAreaFilled(false);
		toggle.setFocusPainted(false);
		toggle.setBorder(BorderFactory.createEmptyBorder(5, 2, 5, 2));
		toggle.setHorizontalAlignment(JToggleButton.LEFT);
		toggle.addActionListener(event -> setExpanded(toggle.isSelected()));
		summary.setFont(summary.getFont().deriveFont(11f));
		summary.setForeground(Color.LIGHT_GRAY);
		header.add(toggle, BorderLayout.CENTER);
		header.add(summary, BorderLayout.EAST);
		add(header, BorderLayout.NORTH);

		rows.setLayout(new BoxLayout(rows, BoxLayout.Y_AXIS));
		rows.setOpaque(false);
		rows.setBorder(BorderFactory.createEmptyBorder(0, 8, 8, 8));
		add(rows, BorderLayout.CENTER);
		setExpanded(false);
	}

	void setExpanded(boolean expanded)
	{
		toggle.setSelected(expanded);
		toggle.setText((expanded ? "▾" : "▸") + " Checklist");
		toggle.setToolTipText(expanded ? "Collapse farming checklist" : "Expand farming checklist");
		toggle.getAccessibleContext().setAccessibleName(expanded ? "Collapse checklist" : "Expand checklist");
		rows.setVisible(expanded);
		if (expanded) { rebuildRows(); }
		else { rows.removeAll(); bindings.clear(); }
		revalidate();
		repaint();
	}

	void update(FarmChecklistView next, Color seed, Color required)
	{
		if (Objects.equals(model, next) && Objects.equals(seedColor, seed) && Objects.equals(requiredColor, required))
		{
			return;
		}
		FarmChecklistView previous = model;
		model = next;
		seedColor = seed;
		requiredColor = required;
		if (next == null)
		{
			summary.setText("Updating…");
			summary.setForeground(Color.LIGHT_GRAY);
		}
		else
		{
			summary.setText(next.total == 0 ? "No items" : next.progress());
			summary.setForeground(next.total > 0 && next.complete == next.total ? READY : Color.LIGHT_GRAY);
		}
		if (toggle.isSelected())
		{
			if (sameStructure(previous, next) && bindings.size() == next.total)
			{
				int index = 0;
				for (FarmChecklistView.Group group : next.groups)
				{
					for (FarmChecklistView.Row row : group.rows) { bindings.get(index++).update(row); }
				}
			}
			else { rebuildRows(); }
		}
		revalidate();
		repaint();
	}

	private void rebuildRows()
	{
		rows.removeAll();
		bindings.clear();
		if (model == null || model.groups.isEmpty())
		{
			JLabel empty = new JLabel(model == null ? "Updating checklist…" : "No items required");
			empty.setForeground(Color.LIGHT_GRAY);
			empty.setAlignmentX(Component.LEFT_ALIGNMENT);
			rows.add(empty);
		}
		else
		{
			for (FarmChecklistView.Group group : model.groups)
			{
				JLabel title = new JLabel(group.title);
				title.setFont(title.getFont().deriveFont(Font.BOLD, 11f));
				title.setForeground(Color.ORANGE);
				title.setAlignmentX(Component.LEFT_ALIGNMENT);
				rows.add(Box.createVerticalStrut(5));
				rows.add(title);
				rows.add(Box.createVerticalStrut(3));
				for (FarmChecklistView.Row item : group.rows)
				{
					rows.add(createRow(item));
				}
			}
		}
	}

	private JPanel createRow(FarmChecklistView.Row item)
	{
		JPanel row = new JPanel(new BorderLayout(3, 0));
		row.setOpaque(false);
		row.setAlignmentX(Component.LEFT_ALIGNMENT);
		row.setBorder(BorderFactory.createEmptyBorder(2, 0, 2, 0));
		JLabel amount = new JLabel("", JLabel.RIGHT);
		amount.setFont(amount.getFont().deriveFont(Font.BOLD, 11f));
		JLabel name = new JLabel();
		name.setFont(name.getFont().deriveFont(11f));
		name.setToolTipText(item.label);
		row.add(name, BorderLayout.CENTER);
		row.add(amount, BorderLayout.EAST);
		RowBinding binding = new RowBinding(row, name, amount);
		bindings.add(binding);
		binding.update(item);
		return row;
	}

	private static boolean sameStructure(FarmChecklistView first, FarmChecklistView second)
	{
		if (first == null || second == null || first.groups.size() != second.groups.size()) { return false; }
		for (int g = 0; g < first.groups.size(); g++)
		{
			FarmChecklistView.Group a = first.groups.get(g);
			FarmChecklistView.Group b = second.groups.get(g);
			if (!a.title.equals(b.title) || a.rows.size() != b.rows.size()) { return false; }
			for (int i = 0; i < a.rows.size(); i++)
			{
				if (!a.rows.get(i).label.equals(b.rows.get(i).label)) { return false; }
			}
		}
		return true;
	}

	private final class RowBinding
	{
		private final JPanel row;
		private final JLabel name;
		private final JLabel amount;
		private boolean stacked;
		private FarmChecklistView.Row rendered;
		private int nameWidth = -1;

		private RowBinding(JPanel row, JLabel name, JLabel amount)
		{
			this.row = row;
			this.name = name;
			this.amount = amount;
		}

		private void update(FarmChecklistView.Row item)
		{
			if (!item.amount.equals(amount.getText())) { amount.setText(item.amount); }
			// A long quantity gets its own line rather than clipping the item name.
			boolean needsStack = amount.getPreferredSize().width > 75;
			if (needsStack != stacked)
			{
				row.remove(amount);
				row.add(amount, needsStack ? BorderLayout.SOUTH : BorderLayout.EAST);
				stacked = needsStack;
			}
			int width = stacked ? 124 : Math.max(76, Math.min(104, (177 - amount.getPreferredSize().width) * 3 / 4));
			if (rendered == null || rendered.complete != item.complete || !rendered.label.equals(item.label) || nameWidth != width)
			{
				nameWidth = width;
				name.setText("<html><body style='width:" + width + "px'>" + escape(item.markedLabel()) + "</body></html>");
			}
			Color nameColor = item.complete ? READY : item.seed ? seedColor : requiredColor;
			Color amountColor = item.complete ? READY : MISSING;
			if (!Objects.equals(nameColor, name.getForeground())) { name.setForeground(nameColor); }
			if (!amountColor.equals(amount.getForeground())) { amount.setForeground(amountColor); }
			rendered = item;
		}
	}

	private static String escape(String text)
	{
		return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
	}

	@Override
	public Dimension getMaximumSize()
	{
		return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
	}

	// Package-private observability for headless Swing tests.
	int renderedRowComponents() { return rows.getComponentCount(); }
	String summaryText() { return summary.getText(); }
	JLabel firstNameLabel() { return bindings.isEmpty() ? null : bindings.get(0).name; }
	JLabel firstAmountLabel() { return bindings.isEmpty() ? null : bindings.get(0).amount; }
}
