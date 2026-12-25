package com.farmingpatchadvisor;

import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.image.BufferedImage;
import java.awt.Graphics2D;
import java.util.List;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import org.junit.Test;
import static org.junit.Assert.*;

public class FarmChecklistPanelTest
{
	private static final Color SEED = new Color(255, 200, 0);
	private static final Color REQUIRED = Color.WHITE;

	private static FarmChecklistView view(boolean ready, String amount)
	{
		return new FarmChecklistView("Farm Run Checklist", List.of(
			new FarmChecklistView.Group("Supplies", List.of(
				new FarmChecklistView.Row("Ranarr seed", amount, ready, true),
				new FarmChecklistView.Row("Magic secateurs", "Equipped", true, false))),
			new FarmChecklistView.Group("Teleports", List.of(
				new FarmChecklistView.Row("Ectophial", "1/1", true, false)))));
	}

	@Test
	public void progressCountsEquippedAndCompleteRows()
	{
		FarmChecklistView model = view(false, "1/3");
		assertEquals(2, model.complete);
		assertEquals(3, model.total);
		assertEquals("2/3 ready", model.progress());
		assertEquals(model, view(false, "1/3"));
		assertNotEquals(model, view(true, "3/3"));
	}

	@Test
	public void collapsedPanelUpdatesSummaryWithoutCreatingRows() throws Exception
	{
		SwingUtilities.invokeAndWait(() ->
		{
			FarmChecklistPanel panel = new FarmChecklistPanel();
			panel.update(view(false, "1/3"), SEED, REQUIRED);
			assertEquals("2/3 ready", panel.summaryText());
			assertEquals(0, panel.renderedRowComponents());
			panel.setExpanded(true);
			assertNotNull(panel.firstAmountLabel());
			panel.setExpanded(false);
			assertEquals(0, panel.renderedRowComponents());
			panel.update(view(true, "3/3"), SEED, REQUIRED);
			assertEquals("3/3 ready", panel.summaryText());
			assertEquals(0, panel.renderedRowComponents());
		});
	}

	@Test
	public void quantityChangesReuseExistingRowsAndUpdateColors() throws Exception
	{
		SwingUtilities.invokeAndWait(() ->
		{
			FarmChecklistPanel panel = new FarmChecklistPanel();
			panel.setExpanded(true);
			panel.update(view(false, "1/3"), SEED, REQUIRED);
			JLabel amount = panel.firstAmountLabel();
			Color missing = amount.getForeground();
			panel.update(view(true, "3/3"), SEED, REQUIRED);
			assertSame(amount, panel.firstAmountLabel());
			assertEquals("3/3", amount.getText());
			assertNotEquals(missing, amount.getForeground());
			panel.update(view(true, "3/3"), SEED, REQUIRED);
			assertSame(amount, panel.firstAmountLabel());
		});
	}

	@Test
	public void runChangeReplacesGroupsAndLogoutClearsOldData() throws Exception
	{
		SwingUtilities.invokeAndWait(() ->
		{
			FarmChecklistPanel panel = new FarmChecklistPanel();
			panel.setExpanded(true);
			panel.update(view(true, "3/3"), SEED, REQUIRED);
			JLabel previous = panel.firstAmountLabel();
			FarmChecklistView compost = new FarmChecklistView("Compost Run Checklist", List.of(
				new FarmChecklistView.Group("Compost Bins", List.of(
					new FarmChecklistView.Row("Volcanic ash", "0/25", false, false)))));
			panel.update(compost, SEED, REQUIRED);
			assertNotSame(previous, panel.firstAmountLabel());
			assertEquals("0/1 ready", panel.summaryText());
			panel.update(null, SEED, REQUIRED);
			assertNull(panel.firstAmountLabel());
			assertFalse(panel.summaryText().contains("ready"));
		});
	}

	@Test
	public void expandedChecklistPaintsAtSidebarWidthAndGrowsWhenOpened() throws Exception
	{
		SwingUtilities.invokeAndWait(() ->
		{
			FarmChecklistPanel panel = new FarmChecklistPanel();
			panel.update(view(false, "1/3"), SEED, REQUIRED);
			int collapsed = panel.getPreferredSize().height;
			panel.setExpanded(true);
			Dimension size = new Dimension(200, panel.getPreferredSize().height);
			assertTrue(size.height > collapsed);
			panel.setSize(size);
			layoutTree(panel);
			BufferedImage image = new BufferedImage(size.width, size.height, BufferedImage.TYPE_INT_ARGB);
			Graphics2D graphics = image.createGraphics();
			try { panel.printAll(graphics); }
			finally { graphics.dispose(); }
			assertEquals(size.height, panel.getMaximumSize().height);
			assertTrue(panel.firstAmountLabel().getWidth() >= panel.firstAmountLabel().getPreferredSize().width);
		});
	}

	@Test
	public void largeQuantitiesKeepTheirFullTextWithinTheRow() throws Exception
	{
		SwingUtilities.invokeAndWait(() ->
		{
			FarmChecklistPanel panel = new FarmChecklistPanel();
			panel.setExpanded(true);
			panel.update(view(true, "2147483647/1000"), SEED, REQUIRED);
			panel.setSize(200, panel.getPreferredSize().height);
			layoutTree(panel);
			assertEquals("2147483647/1000", panel.firstAmountLabel().getText());
			assertTrue(panel.firstAmountLabel().getWidth() >= panel.firstAmountLabel().getPreferredSize().width);
			assertTrue(panel.firstNameLabel().getWidth() >= panel.firstNameLabel().getPreferredSize().width);
		});
	}

	private static void layoutTree(Container parent)
	{
		parent.doLayout();
		for (Component component : parent.getComponents())
		{
			if (component instanceof Container) { layoutTree((Container) component); }
		}
	}
}
