package com.farmingpatchadvisor;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import javax.inject.Inject;
import net.runelite.client.ui.overlay.OverlayLayer;
import net.runelite.client.ui.overlay.OverlayPanel;
import net.runelite.client.ui.overlay.OverlayPosition;
import net.runelite.client.ui.overlay.components.LineComponent;

final class StorageScanReminderOverlay extends OverlayPanel
{
	private static final Color REMINDER_COLOR = new Color(255, 176, 65);
	private final FarmingLoadout farmingLoadout;
	private final FarmingPatchAdvisorConfig config;

	@Inject
	private StorageScanReminderOverlay(FarmingLoadout farmingLoadout, FarmingPatchAdvisorConfig config)
	{
		this.farmingLoadout = farmingLoadout;
		this.config = config;
		setPosition(OverlayPosition.BOTTOM_LEFT);
		setLayer(OverlayLayer.ABOVE_WIDGETS);
		setPriority(PRIORITY_HIGH);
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
			BenchmarkProbe.end(BenchmarkProbe.Metric.STORAGE_OVERLAY, benchmarkStart, failed);
		}
	}

	private Dimension renderMeasured(Graphics2D graphics)
	{
		boolean bankScanned = farmingLoadout.isBankScanned();
		boolean seedVaultScanned = farmingLoadout.isSeedVaultScanned();
		if (!config.showStorageScanReminder() || bankScanned && seedVaultScanned)
		{
			return null;
		}

		String instruction = scanInstruction(bankScanned, seedVaultScanned);
		FontMetrics metrics = graphics.getFontMetrics();
		panelComponent.getChildren().add(LineComponent.builder()
			.left(instruction)
			.leftColor(REMINDER_COLOR)
			.build());
		panelComponent.setPreferredSize(new Dimension(metrics.stringWidth(instruction) + 10, 0));
		return super.render(graphics);
	}

	static String scanInstruction(boolean bankScanned, boolean seedVaultScanned)
	{
		if (!bankScanned && !seedVaultScanned)
		{
			return "Check Seed Vault and bank to update";
		}
		return bankScanned ? "Check Seed Vault to update" : "Check bank to update";
	}
}
