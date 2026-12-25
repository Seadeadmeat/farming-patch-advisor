package com.farmingpatchadvisor;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import javax.inject.Inject;
import net.runelite.api.Client;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.widgets.Widget;
import net.runelite.client.ui.overlay.OverlayLayer;
import net.runelite.client.ui.overlay.OverlayPanel;
import net.runelite.client.ui.overlay.OverlayPosition;
import net.runelite.client.ui.overlay.components.LineComponent;
import net.runelite.client.ui.overlay.components.TitleComponent;

final class FarmRunChecklistOverlay extends OverlayPanel
{
	private final FarmingLoadout farmingLoadout;
	private final FarmingPatchAdvisorConfig config;
	private final Client client;

	@Inject
	private FarmRunChecklistOverlay(FarmingLoadout farmingLoadout, FarmingPatchAdvisorConfig config, Client client)
	{
		this.farmingLoadout = farmingLoadout;
		this.config = config;
		this.client = client;
		setPosition(OverlayPosition.TOP_RIGHT);
		setLayer(OverlayLayer.ABOVE_WIDGETS);
		setPriority(PRIORITY_LOW);
	}

	@Override
	public Dimension render(Graphics2D graphics)
	{
		long benchmarkStart = BenchmarkProbe.begin();
		boolean failed = false;
		try
		{
			return renderMeasured(graphics);
		}
		catch (RuntimeException | Error ex)
		{
			failed = true;
			throw ex;
		}
		finally
		{
			BenchmarkProbe.end(BenchmarkProbe.Metric.CHECKLIST_OVERLAY, benchmarkStart, failed);
		}
	}

	private Dimension renderMeasured(Graphics2D graphics)
	{
		if (!config.showChecklistOverlay() || isStorageOpen())
		{
			return null;
		}
		FarmChecklistView view = farmingLoadout.checklistView();
		FontMetrics metrics = graphics.getFontMetrics();
		int contentWidth = metrics.stringWidth(view.title);
		panelComponent.getChildren().add(TitleComponent.builder().text(view.title).build());
		for (FarmChecklistView.Group group : view.groups)
		{
			if (!FarmChecklistView.SUPPLIES.equals(group.title))
			{
				contentWidth = Math.max(contentWidth, metrics.stringWidth(group.title));
				panelComponent.getChildren().add(LineComponent.builder().left(group.title).leftColor(Color.ORANGE).build());
			}
			for (FarmChecklistView.Row row : group.rows)
			{
				String label = row.markedLabel();
				contentWidth = Math.max(contentWidth, metrics.stringWidth(label) + metrics.stringWidth(row.amount) + 18);
				panelComponent.getChildren().add(LineComponent.builder().left(label).right(row.amount)
					.leftColor(row.complete ? Color.GREEN : row.seed ? config.seedColor() : config.requiredItemColor())
					.rightColor(row.complete ? Color.GREEN : Color.RED).build());
			}
		}
		panelComponent.setPreferredSize(new Dimension(contentWidth + 20, 0));
		return super.render(graphics);
	}

	private boolean isStorageOpen()
	{
		Widget bank = client.getWidget(InterfaceID.Bankmain.UNIVERSE);
		Widget seedVault = client.getWidget(InterfaceID.SeedVault.UNIVERSE);
		return bank != null && !bank.isHidden() || seedVault != null && !seedVault.isHidden();
	}
}
