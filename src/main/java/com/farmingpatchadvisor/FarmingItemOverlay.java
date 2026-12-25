package com.farmingpatchadvisor;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import javax.inject.Inject;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.widgets.WidgetItem;
import net.runelite.api.widgets.WidgetUtil;
import net.runelite.client.game.ItemManager;
import net.runelite.client.game.ItemVariationMapping;
import net.runelite.client.ui.overlay.WidgetItemOverlay;

final class FarmingItemOverlay extends WidgetItemOverlay
{
	private final FarmingPatchAdvisorConfig config;
	private final ItemManager itemManager;
	private final FarmingLoadout farmingLoadout;

	@Inject
	private FarmingItemOverlay(FarmingPatchAdvisorConfig config, ItemManager itemManager,
		FarmingLoadout farmingLoadout)
	{
		this.config = config;
		this.itemManager = itemManager;
		this.farmingLoadout = farmingLoadout;
		showOnBank();
		showOnInventory();
		showOnInterfaces(InterfaceID.SEED_VAULT);
	}

	@Override
	public void renderItemOverlay(Graphics2D graphics, int itemId, WidgetItem widgetItem)
	{
		long benchmarkStart = BenchmarkProbe.begin();
		boolean failed = false;
		try
		{
			renderItemOverlayMeasured(graphics, itemId, widgetItem);
		}
		catch (RuntimeException | Error ex)
		{
			failed = true;
			throw ex;
		}
		finally
		{
			BenchmarkProbe.end(BenchmarkProbe.Metric.ITEM_OVERLAY, benchmarkStart, failed);
		}
	}

	private void renderItemOverlayMeasured(Graphics2D graphics, int itemId, WidgetItem widgetItem)
	{
		boolean seedVaultItem = isSeedVaultItem(widgetItem);
		boolean bankItem = isBankItem(widgetItem);
		if ((!config.highlightBank() && bankItem)
			|| (!config.highlightSeedVault() && seedVaultItem)
			|| (!config.highlightInventory() && !bankItem && !seedVaultItem))
		{
			return;
		}

		int canonicalItemId = ItemVariationMapping.map(itemId);
		FarmingLoadout.HighlightItems items = farmingLoadout.highlights();
		boolean crop = items.isCrop(itemId, seedVaultItem);
		if (!crop && !items.isRequired(itemId, canonicalItemId))
		{
			return;
		}

		Color color = crop ? config.seedColor() : config.requiredItemColor();
		BufferedImage outline = itemManager.getItemOutline(itemId, widgetItem.getQuantity(), color);
		Rectangle bounds = widgetItem.getCanvasBounds();
		graphics.drawImage(outline, bounds.x, bounds.y, null);

	}

	private static boolean isBankItem(WidgetItem widgetItem)
	{
		int parentId = widgetItem.getWidget().getParentId();
		return parentId == InterfaceID.Bankmain.ITEMS || parentId == InterfaceID.SharedBank.ITEMS;
	}

	private static boolean isSeedVaultItem(WidgetItem widgetItem)
	{
		return WidgetUtil.componentToInterface(widgetItem.getWidget().getParentId()) == InterfaceID.SEED_VAULT;
	}
}
