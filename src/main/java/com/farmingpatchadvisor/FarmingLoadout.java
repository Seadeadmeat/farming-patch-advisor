package com.farmingpatchadvisor;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.IntUnaryOperator;
import javax.inject.Inject;
import javax.inject.Provider;
import javax.inject.Singleton;
import net.runelite.api.InventoryID;
import net.runelite.api.Item;
import net.runelite.api.events.ItemContainerChanged;
import net.runelite.api.gameval.ItemID;
import net.runelite.client.game.ItemVariationMapping;

import static com.farmingpatchadvisor.FarmRunSnapshot.Section.*;

@Singleton
final class FarmingLoadout
{
	private final FarmingPatchAdvisorPlugin plugin;
	private final FarmingPatchAdvisorConfig config;
	private final FarmingContractManager contractManager;
	private final Provider<PatchTimerManager> timerManagerProvider;
	private final FarmRunFilterState runFilterState;
	private final FarmRouteManager routes;
	private final CompostBinManager compostBinManager;
	private final Map<Integer, Integer> bankItems = new HashMap<>();
	private final Map<Integer, Integer> inventoryItems = new HashMap<>();
	private final Map<Integer, Integer> equipmentItems = new HashMap<>();
	private final Map<Integer, Integer> seedVaultItems = new HashMap<>();
	private final Map<PatchType, SeedRunBaseline> seedRunBaselines = new EnumMap<>(PatchType.class);
	private final AtomicLong generation = new AtomicLong();
	private FarmRunSnapshot snapshot;
	private boolean bankScanned;
	private boolean seedVaultScanned;

	@Inject
	private FarmingLoadout(FarmingPatchAdvisorPlugin plugin, FarmingPatchAdvisorConfig config,
		FarmingContractManager contractManager, Provider<PatchTimerManager> timerManagerProvider,
		FarmRunFilterState runFilterState, FarmRouteManager routes, CompostBinManager compostBinManager)
	{
		this.plugin = plugin;
		this.config = config;
		this.contractManager = contractManager;
		this.timerManagerProvider = timerManagerProvider;
		this.runFilterState = runFilterState;
		this.routes = routes;
		this.compostBinManager = compostBinManager;
	}

	synchronized boolean onItemContainerChanged(ItemContainerChanged event)
	{
		return event.getItemContainer() != null
			&& captureContainer(event.getContainerId(), event.getItemContainer().getItems());
	}

	synchronized boolean captureContainer(int containerId, Item[] items)
	{
		if (items == null) { return false; }
		Map<Integer, Integer> destination;
		boolean newlyScanned = false;
		if (containerId == InventoryID.BANK.getId())
		{
			destination = bankItems;
			newlyScanned = !bankScanned;
			bankScanned = true;
		}
		else if (containerId == InventoryID.INVENTORY.getId())
		{
			destination = inventoryItems;
		}
		else if (containerId == InventoryID.EQUIPMENT.getId())
		{
			destination = equipmentItems;
		}
		else if (containerId == InventoryID.SEED_VAULT.getId())
		{
			destination = seedVaultItems;
			newlyScanned = !seedVaultScanned;
			seedVaultScanned = true;
		}
		else
		{
			return false;
		}
		Map<Integer, Integer> next = new HashMap<>();
		copyItems(items, next);
		if (destination.equals(next))
		{
			return newlyScanned;
		}
		destination.clear();
		destination.putAll(next);
		invalidate();
		return true;
	}

	synchronized void markBankScanned()
	{
		bankScanned = true;
	}

	synchronized void markSeedVaultScanned()
	{
		seedVaultScanned = true;
	}

	synchronized boolean isBankScanned()
	{
		return bankScanned;
	}

	synchronized boolean isSeedVaultScanned()
	{
		return seedVaultScanned;
	}

	// Config/profile callbacks may arrive while a manager is saving under its own lock.
	// Invalidation never takes the loadout monitor.
	void invalidate()
	{
		generation.incrementAndGet();
	}

	private FarmRunSnapshot snapshot()
	{
		long configRevision = generation.get();
		long timerRevision = timerManagerProvider.get().revision();
		long compostRevision = compostBinManager.revision();
		long routeRevision = routes.revision();
		FarmingContract contract = contractManager.getContract();
		FarmRunFilter filter = runFilterState.getSelected();
		int level = plugin.getFarmingLevel();
		if (snapshot == null || !snapshot.matches(configRevision, timerRevision, compostRevision,
			routeRevision, contract, filter, level))
		{
			snapshot = new FarmRunSnapshot(configRevision, timerRevision, compostRevision,
				routeRevision, contract, filter, level);
		}
		return snapshot;
	}

	synchronized HighlightItems highlights()
	{
		return snapshot().get(HIGHLIGHTS, () ->
		{
			Set<Integer> direct = new HashSet<>();
			Set<Integer> compost = compostIds();
			Set<Integer> canonical = new HashSet<>(compost);
			direct.addAll(compost);
			canonical.addAll(remedies());
			for (int id : teleportItemIds())
			{
				if (RouteTeleport.isTeleportItem(id)) { direct.add(id); }
			}
			if (config.checklistTools())
			{
				for (ToolRequirement tool : requiredTools()) { direct.add(tool.itemId); }
			}
			if (config.checklistPayments())
			{
				Set<Integer> payments = snapshot().get(PAYMENTS, () ->
					Set.copyOf(protectionPaymentItemIds(ChecklistPatch.selected(config))));
				direct.addAll(payments);
				canonical.addAll(payments);
			}
			if (config.includeCompost())
			{
				direct.add(ItemID.BUCKET_ULTRACOMPOST);
				direct.add(ItemID.BOTTOMLESS_COMPOST_BUCKET_FILLED);
			}
			return new HighlightItems(bestAvailableByItemId(), bestAvailableInSeedVaultByItemId(),
				direct, canonical);
		});
	}

	static final class HighlightItems
	{
		private final Map<Integer, Crop> bank;
		private final Map<Integer, Crop> vault;
		private final Set<Integer> direct;
		private final Set<Integer> canonical;

		HighlightItems(Map<Integer, Crop> bank, Map<Integer, Crop> vault,
			Set<Integer> direct, Set<Integer> canonical)
		{
			this.bank = Map.copyOf(bank);
			this.vault = Map.copyOf(vault);
			this.direct = Set.copyOf(direct);
			this.canonical = Set.copyOf(canonical);
		}

		boolean isCrop(int id, boolean seedVault) { return (seedVault ? vault : bank).containsKey(id); }
		boolean isRequired(int id, int canonicalId) { return direct.contains(id) || canonical.contains(canonicalId); }
	}

	synchronized List<ChecklistItem> runChecklist()
	{
		return snapshot().get(RUN_CHECKLIST, () -> List.copyOf(checklist(config.includeCompost(),
			config.checklistTools(), config.checklistPayments(), ChecklistPatch.selected(config))));
	}

	/** Call from the client thread; both views reuse a single immutable presentation. */
	synchronized FarmChecklistView checklistView()
	{
		long benchmarkStart = BenchmarkProbe.begin();
		boolean failed = false;
		try
		{
			return checklistViewMeasured();
		}
		catch (RuntimeException | Error ex)
		{
			failed = true;
			throw ex;
		}
		finally
		{
			BenchmarkProbe.end(BenchmarkProbe.Metric.CHECKLIST_BUILD, benchmarkStart, failed);
		}
	}

	private FarmChecklistView checklistViewMeasured()
	{
		return snapshot().get(CHECKLIST_VIEW, () ->
		{
			FarmRunFilter selected = runFilterState.getSelected();
			List<ChecklistItem> supplies = selected.isCompostOnly() ? Collections.emptyList() : runChecklist();
			List<ChecklistItem> teleports = selected.isCompostOnly() ? Collections.emptyList() : teleportChecklist();
			List<ChecklistItem> compost = selected.includesCompost(config.includeCompostBinsInFarmRuns())
				? compostChecklist() : Collections.emptyList();
			return FarmChecklistView.from(selected, supplies, teleports, compost);
		});
	}

	long loadoutRevision() { return generation.get(); }

	synchronized List<ChecklistItem> contractChecklist()
	{
		return snapshot().get(CONTRACT_CHECKLIST, () -> List.copyOf(contractChecklist(config.checklistPayments())));
	}

	synchronized Set<Integer> bankFilterIds()
	{
		return snapshot().get(BANK_FILTER, () -> Set.copyOf(bankChecklistItemIds(config.includeCompost(),
			config.checklistTools(), config.checklistPayments(), ChecklistPatch.selected(config))));
	}

	synchronized List<FarmRunPatch> activeRoute()
	{
		long benchmarkStart = BenchmarkProbe.begin();
		boolean failed = false;
		try
		{
			return activeRouteMeasured();
		}
		catch (RuntimeException | Error ex)
		{
			failed = true;
			throw ex;
		}
		finally
		{
			BenchmarkProbe.end(BenchmarkProbe.Metric.ROUTE_LOOKUP, benchmarkStart, failed);
		}
	}

	private List<FarmRunPatch> activeRouteMeasured()
	{
		return routeFrom(snapshot());
	}

	private List<FarmRunPatch> routeFrom(FarmRunSnapshot current)
	{
		return current.get(ROUTE, () -> List.copyOf(routes.activePatches()));
	}

	private Map<RouteTeleport, Integer> teleportRequirements()
	{
		return snapshot().get(TELEPORT_REQUIREMENTS, () -> Collections.unmodifiableMap(new LinkedHashMap<>(routes.requirements())));
	}

	private Set<Integer> compostIds()
	{
		return snapshot().get(COMPOST_IDS, () -> Set.copyOf(compostChecklistItemIds()));
	}

	private Set<Integer> remedies()
	{
		return snapshot().get(REMEDIES, () -> Set.copyOf(remedyItemIds()));
	}

	synchronized Map<Integer, Crop> bestAvailableByItemId()
	{
		return snapshot().get(BANK_CROPS, () -> Map.copyOf(buildBestAvailableByItemId()));
	}

	private Map<Integer, Crop> buildBestAvailableByItemId()
	{
		Map<Integer, Crop> selected = new HashMap<>();
		Map<PatchType, Integer> patchCounts = buildPatchCounts();
		for (PatchType patchType : PatchType.values())
		{
			if (patchCounts.getOrDefault(patchType, 0) == 0)
			{
				continue;
			}
			Crop crop = selectedOutsideSeedVault(patchType);
			if (crop != null)
			{
				selected.put(crop.getItemId(), crop);
			}
		}
		addContractSeed(selected);
		return selected;
	}

	synchronized Map<Integer, Crop> bestAvailableInSeedVaultByItemId()
	{
		return snapshot().get(VAULT_CROPS, () -> Map.copyOf(buildBestAvailableInSeedVaultByItemId()));
	}

	private Map<Integer, Crop> buildBestAvailableInSeedVaultByItemId()
	{
		Map<Integer, Crop> selected = new HashMap<>();
		Map<PatchType, Integer> patchCounts = buildPatchCounts();
		for (PatchType patchType : PatchType.values())
		{
			if (patchCounts.getOrDefault(patchType, 0) == 0)
			{
				continue;
			}
			Crop crop = CropOverrides.selected(config, patchType);
			if (crop == null)
			{
				crop = config.seedSelectionMode() == SeedSelectionMode.HIGHEST_LEVEL
					? CropCatalog.recommend(patchType, plugin.getFarmingLevel())
					: bestAvailable(patchType, seedVaultItems);
			}
			if (crop != null)
			{
				selected.put(crop.getItemId(), crop);
			}
		}
		addContractSeed(selected);
		return selected;
	}

	synchronized Crop recommendedCrop(PatchType patchType)
	{
		Map<PatchType, Crop> crops = snapshot().get(GROUND_CROPS, () -> new EnumMap<PatchType, Crop>(PatchType.class));
		if (!crops.containsKey(patchType))
		{
			crops.put(patchType, calculateRecommendedCrop(patchType));
		}
		return crops.get(patchType);
	}

	private Crop calculateRecommendedCrop(PatchType patchType)
	{
		Crop override = CropOverrides.selected(config, patchType);
		if (override != null)
		{
			return override;
		}
		return config.seedSelectionMode() == SeedSelectionMode.HIGHEST_LEVEL
			? CropCatalog.recommend(patchType, plugin.getFarmingLevel())
			: bestAvailable(patchType);
	}

	synchronized void clearStorageSnapshots()
	{
		bankItems.clear();
		inventoryItems.clear();
		equipmentItems.clear();
		seedVaultItems.clear();
		seedRunBaselines.clear();
		snapshot = null;
		bankScanned = false;
		seedVaultScanned = false;
		invalidate();
	}

	synchronized List<ChecklistItem> checklist(boolean includeCompost, boolean includeTools, boolean includePayments,
		Set<ChecklistPatch> includedPatches)
	{
		List<ChecklistItem> items = new ArrayList<>();
		Map<PatchType, Integer> patchCounts = buildPatchCounts();
		Map<Integer, PaymentTotal> payments = new LinkedHashMap<>();
		RunProgress progress = runProgress();
		for (PatchType patchType : PatchType.values())
		{
			if (!includes(includedPatches, patchType))
			{
				continue;
			}
			int patches = patchCounts.getOrDefault(patchType, 0);
			if (patches == 0)
			{
				continue;
			}
			int occupiedPatches = progress.occupied(patchType);
			Crop crop = bestChecklistCrop(patchType, progress, occupiedPatches);
			if (crop == null)
			{
				crop = CropCatalog.recommend(patchType, plugin.getFarmingLevel());
			}
			if (crop != null)
			{
				int consumedSeeds = progress.consumedSeedsByItemId.getOrDefault(crop.getItemId(), 0);
				stableOwnedSeedCount(patchType, crop, occupiedPatches, consumedSeeds);
				int owned = inventoryCount(crop.getItemId());
				items.add(new ChecklistItem(crop.getItemName(), owned,
					remainingSeedQuantity(patches, occupiedPatches, crop.getQuantity()), true));
				if (includePayments)
				{
					for (ProtectionPayment payment : ProtectionPaymentCatalog.forCrop(crop))
					{
						payments.computeIfAbsent(payment.getItemId(), ignored ->
							new PaymentTotal(payment.getName(), payment.getItemId()))
							.add(patches * payment.getQuantity());
					}
				}
			}
		}
		for (PaymentTotal payment : payments.values())
		{
			items.add(new ChecklistItem("Payment: " + payment.name,
				inventoryCountIncludingVariations(payment.itemId), payment.quantity, false));
		}
		if (includeTools)
		{
			for (ToolRequirement tool : requiredTools())
			{
				if (carriedCount(tool.itemId) == 0)
				{
					items.add(new ChecklistItem(tool.name, count(tool.itemId), 1, false));
				}
			}
		}
		if (includeCompost)
		{
			int remaining = remainingCompostQuantity(patchCounts, progress, includedPatches);
			int bucketCount = count(ItemID.BOTTOMLESS_COMPOST_BUCKET_FILLED);
			if (bucketCount > 0)
			{
				if (remaining > 0 && inventoryCount(ItemID.BOTTOMLESS_COMPOST_BUCKET_FILLED) == 0)
				{
					items.add(new ChecklistItem("Bottomless compost bucket", 0, 1, false));
				}
			}
			else
			{
				items.add(new ChecklistItem("Ultracompost", inventoryCount(ItemID.BUCKET_ULTRACOMPOST),
					remaining, false));
			}
		}
		return items;
	}

	/**
	 * Builds the active Farming Guild contract as a separate storage checklist. Contract items
	 * deliberately do not follow the farm-run dropdown: an accepted contract remains actionable
	 * regardless of which normal run is currently selected.
	 */
	synchronized List<ChecklistItem> compostChecklist()
	{
		return snapshot().get(COMPOST_CHECKLIST, () -> List.copyOf(buildCompostChecklist()));
	}

	private List<ChecklistItem> buildCompostChecklist()
	{
		if (!config.enableCompostBins()
			|| !runFilterState.includesCompost(config.includeCompostBinsInFarmRuns()))
		{
			return Collections.emptyList();
		}
		CompostSupplyPlan plan = compostBinManager.supplyPlan();
		List<ChecklistItem> items = new ArrayList<>();
		if (config.checklistCompostSupplies())
		{
			CompostTarget target = config.compostTarget();
			if (plan.getIngredientQuantity() > 0)
			{
				items.add(new ChecklistItem(target.getIngredientName(),
					inventoryCount(target.getIngredientItemId()), plan.getIngredientQuantity(), false));
			}
			if (plan.getVolcanicAshQuantity() > 0)
			{
				items.add(new ChecklistItem("Volcanic ash", inventoryCount(ItemID.FOSSIL_VOLCANIC_ASH),
					plan.getVolcanicAshQuantity(), false));
			}
			if (plan.getCompostPotionDoses() > 0)
			{
				items.add(new ChecklistItem("Compost potion", inventoryCompostPotionDoses(),
					plan.getCompostPotionDoses(), false));
			}
		}
		if (config.checklistCompostBuckets() && plan.getBucketQuantity() > 0)
		{
			int bottomless = count(ItemID.BOTTOMLESS_COMPOST_BUCKET)
				+ count(ItemID.BOTTOMLESS_COMPOST_BUCKET_FILLED);
			if (bottomless > 0)
			{
				int carried = inventoryCount(ItemID.BOTTOMLESS_COMPOST_BUCKET)
					+ inventoryCount(ItemID.BOTTOMLESS_COMPOST_BUCKET_FILLED);
				items.add(new ChecklistItem("Bottomless compost bucket", carried, 1, false));
			}
			else
			{
				items.add(new ChecklistItem("Bucket", inventoryCount(ItemID.BUCKET_EMPTY),
					plan.getBucketQuantity(), false));
			}
		}
		return items;
	}

	synchronized Set<Integer> compostChecklistItemIds()
	{
		Set<Integer> itemIds = new HashSet<>();
		if (!config.enableCompostBins()
			|| !runFilterState.includesCompost(config.includeCompostBinsInFarmRuns()))
		{
			return itemIds;
		}
		CompostSupplyPlan plan = compostBinManager.supplyPlan();
		if (config.checklistCompostSupplies())
		{
			if (plan.getIngredientQuantity() > 0)
			{
				itemIds.add(config.compostTarget().getIngredientItemId());
			}
			if (plan.getVolcanicAshQuantity() > 0)
			{
				itemIds.add(ItemID.FOSSIL_VOLCANIC_ASH);
			}
			if (plan.getCompostPotionDoses() > 0)
			{
				itemIds.add(ItemID.SUPERCOMPOST_POTION_1);
				itemIds.add(ItemID.SUPERCOMPOST_POTION_2);
				itemIds.add(ItemID.SUPERCOMPOST_POTION_3);
				itemIds.add(ItemID.SUPERCOMPOST_POTION_4);
			}
		}
		if (config.checklistCompostBuckets() && plan.getBucketQuantity() > 0)
		{
			if (count(ItemID.BOTTOMLESS_COMPOST_BUCKET) + count(ItemID.BOTTOMLESS_COMPOST_BUCKET_FILLED) > 0)
			{
				itemIds.add(ItemID.BOTTOMLESS_COMPOST_BUCKET);
				itemIds.add(ItemID.BOTTOMLESS_COMPOST_BUCKET_FILLED);
			}
			else
			{
				itemIds.add(ItemID.BUCKET_EMPTY);
			}
		}
		return itemIds;
	}

	private int inventoryCompostPotionDoses()
	{
		return inventoryCount(ItemID.SUPERCOMPOST_POTION_1)
			+ inventoryCount(ItemID.SUPERCOMPOST_POTION_2) * 2
			+ inventoryCount(ItemID.SUPERCOMPOST_POTION_3) * 3
			+ inventoryCount(ItemID.SUPERCOMPOST_POTION_4) * 4;
	}

	synchronized List<ChecklistItem> contractChecklist(boolean includePayments)
	{
		FarmingContract contract = config.showFarmingContract() ? contractManager.getContract() : null;
		if (contract == null)
		{
			return Collections.emptyList();
		}

		Crop crop = contract.getCrop();
		List<ChecklistItem> items = new ArrayList<>();
		items.add(new ChecklistItem(crop.getItemName(), inventoryCount(crop.getItemId()),
			crop.getQuantity(), true));
		if (includePayments)
		{
			for (ProtectionPayment payment : ProtectionPaymentCatalog.forCrop(crop))
			{
				items.add(new ChecklistItem("Payment: " + payment.getName(),
					inventoryCountIncludingVariations(payment.getItemId()), payment.getQuantity(), false));
			}
		}
		return items;
	}

	synchronized Set<Integer> bankChecklistItemIds(boolean includeCompost, boolean includeTools, boolean includePayments,
		Set<ChecklistPatch> includedPatches)
	{
		Set<Integer> itemIds = new HashSet<>();
		Map<PatchType, Integer> patchCounts = buildPatchCounts();
		for (PatchType patchType : PatchType.values())
		{
			if (!includes(includedPatches, patchType) || patchCounts.getOrDefault(patchType, 0) == 0)
			{
				continue;
			}
			Crop crop = selectedOutsideSeedVault(patchType);
			if (crop == null)
			{
				crop = CropCatalog.recommend(patchType, plugin.getFarmingLevel());
			}
			if (crop != null)
			{
				itemIds.add(crop.getItemId());
				if (includePayments)
				{
					for (ProtectionPayment payment : ProtectionPaymentCatalog.forCrop(crop))
					{
						itemIds.add(payment.getItemId());
					}
				}
			}
		}
		addContractItemIds(itemIds, includePayments);
		itemIds.addAll(teleportItemIds());
		addRequiredItemIds(itemIds, includeCompost, includeTools);
		for (int remedyItemId : remedies())
		{
			if (carriedCountIncludingVariations(remedyItemId) == 0)
			{
				itemIds.add(remedyItemId);
			}
		}
		if (runFilterState.includesCompost(config.includeCompostBinsInFarmRuns()))
		{
			itemIds.addAll(compostIds());
		}
		return itemIds;
	}

	synchronized Set<Integer> remedyItemIds()
	{
		Set<Integer> itemIds = new HashSet<>();
		boolean diseased = false;
		boolean secateurs = false;
		for (PatchTimer timer : timerManagerProvider.get().getTimers())
		{
			if (!runFilterState.includes(timer.getPatchType()) || !timer.isDiseased())
			{
				continue;
			}
			diseased = true;
			secateurs |= PatchRemedy.usesSecateurs(timer.getPatchType());
		}
		if (diseased)
		{
			itemIds.add(ItemID.PLANT_CURE);
		}
		if (secateurs)
		{
			itemIds.add(count(ItemID.FAIRY_ENCHANTED_SECATEURS) > 0
				? ItemID.FAIRY_ENCHANTED_SECATEURS : ItemID.SECATEURS);
		}
		return itemIds;
	}

	synchronized List<ChecklistItem> teleportChecklist()
	{
		return snapshot().get(TELEPORT_CHECKLIST, () -> List.copyOf(buildTeleportChecklist()));
	}

	private List<ChecklistItem> buildTeleportChecklist()
	{
		List<ChecklistItem> result = new ArrayList<>();
		for (Map.Entry<RouteTeleport, Integer> entry : teleportRequirements().entrySet())
		{
			int owned = 0;
			boolean equipped = false;
			for (int id : entry.getKey().itemIds())
			{
				owned += inventoryCount(id) + equipmentItems.getOrDefault(id, 0);
				equipped |= equipmentItems.getOrDefault(id, 0) > 0;
			}
			ChecklistItem item = new ChecklistItem(entry.getKey().toString(), owned, entry.getValue(), false, equipped);
			result.add(item);
		}
		return result;
	}

	/**
	 * Supplies for a guided run that are still in the bank, as groups of interchangeable item ids and
	 * the total to carry, for the patches it will plant. Never asks for more than the player has.
	 * Empty until the bank has been opened.
	 */
	synchronized List<Map<Integer, Integer>> bankPickups(List<FarmRunPatch> plantings,
		Map<RouteTeleport, Integer> teleports, IntUnaryOperator notedId)
	{
		List<Map<Integer, Integer>> pickups = new ArrayList<>();
		Map<Integer, Integer> payments = new LinkedHashMap<>();
		int compostable = 0;
		Map<PatchType, Integer> counts = calculatePatchCounts(plantings);
		for (Map.Entry<PatchType, Integer> type : counts.entrySet())
		{
			int patches = type.getValue();
			if (type.getKey().usesCompost()) { compostable += patches; }
			Crop crop = selectedOutsideSeedVault(type.getKey());
			if (crop == null) { continue; }
			addBankPickup(pickups, bankItems, this::carriedCount, patches * crop.getQuantity(), crop.getItemId());
			if (config.checklistPayments())
			{
				for (ProtectionPayment payment : ProtectionPaymentCatalog.forCrop(crop))
				{
					payments.merge(payment.getItemId(), patches * payment.getQuantity(), Integer::sum);
				}
			}
		}
		payments.forEach((id, quantity) ->
			addBankPayment(pickups, bankItems, this::carriedCount, quantity, id, notedId.applyAsInt(id)));
		if (config.checklistTools())
		{
			for (ToolRequirement tool : requiredTools())
			{
				addBankPickup(pickups, bankItems, this::carriedCount, 1, tool.itemId);
			}
		}
		if (config.includeCompost() && compostable > 0)
		{
			boolean bottomless = bankItems.getOrDefault(ItemID.BOTTOMLESS_COMPOST_BUCKET_FILLED, 0)
				+ carriedCount(ItemID.BOTTOMLESS_COMPOST_BUCKET_FILLED) > 0;
			addBankPickup(pickups, bankItems, this::carriedCount, bottomless ? 1 : compostable,
				bottomless ? ItemID.BOTTOMLESS_COMPOST_BUCKET_FILLED : ItemID.BUCKET_ULTRACOMPOST);
		}
		addSpecialtyPickups(pickups, counts);
		for (Map.Entry<RouteTeleport, Integer> teleport : teleports.entrySet())
		{
			addBankPickup(pickups, bankItems, this::carriedCount, teleport.getValue(), teleport.getKey().itemIds());
		}
		return List.copyOf(pickups);
	}

	private void addSpecialtyPickups(List<Map<Integer, Integer>> pickups, Map<PatchType, Integer> counts)
	{
		if (counts.containsKey(PatchType.SEAWEED) || counts.containsKey(PatchType.CORAL))
		{
			// The medallion replaces both pieces of diving equipment.
			addBankPickup(pickups, bankItems, this::carriedCount, 1,
				ItemID.HUNDRED_PIRATE_DIVING_HELMET, ItemID.MEDALLION_OF_THE_DEEP);
			addBankPickup(pickups, bankItems, this::carriedCount, 1,
				ItemID.HUNDRED_PIRATE_DIVING_BACKPACK, ItemID.MEDALLION_OF_THE_DEEP);
		}
		int grapevines = counts.getOrDefault(PatchType.GRAPEVINE, 0);
		if (grapevines > 0)
		{
			addBankPickup(pickups, bankItems, this::carriedCount, 1, ItemID.GARDENING_TROWEL);
			addBankPickup(pickups, bankItems, this::carriedCount, grapevines, ItemID.HOSIDIUS_SALTPETRE);
		}
	}

	/** Supplies for a visit to one bin that are still in the bank. Each bin takes most of an inventory. */
	synchronized List<Map<Integer, Integer>> binPickups(CompostBinLocation bin)
	{
		List<Map<Integer, Integer>> pickups = new ArrayList<>();
		CompostSupplyPlan plan = CompostSupplyPlan.forVisit(bin, compostBinManager.getState(bin),
			config.compostTarget(), Instant.now());
		if (config.checklistCompostSupplies())
		{
			addBankPickup(pickups, bankItems, this::carriedCount, plan.getIngredientQuantity(),
				config.compostTarget().getIngredientItemId());
			addBankPickup(pickups, bankItems, this::carriedCount, plan.getVolcanicAshQuantity(),
				ItemID.FOSSIL_VOLCANIC_ASH);
			addBankPickup(pickups, bankItems, this::carriedCount, plan.getCompostPotionDoses(),
				ItemID.SUPERCOMPOST_POTION_1, ItemID.SUPERCOMPOST_POTION_2, ItemID.SUPERCOMPOST_POTION_3,
				ItemID.SUPERCOMPOST_POTION_4);
		}
		if (config.checklistCompostBuckets() && plan.getBucketQuantity() > 0)
		{
			int[] bottomless = {ItemID.BOTTOMLESS_COMPOST_BUCKET, ItemID.BOTTOMLESS_COMPOST_BUCKET_FILLED};
			boolean owned = count(bottomless[0]) + count(bottomless[1]) > 0;
			addBankPickup(pickups, bankItems, this::carriedCount, owned ? 1 : plan.getBucketQuantity(),
				owned ? bottomless : new int[]{ItemID.BUCKET_EMPTY});
		}
		return List.copyOf(pickups);
	}

	/** Gardeners take noted payments, which a bank only holds unnoted, so either form can be carried. */
	static void addBankPayment(List<Map<Integer, Integer>> pickups, Map<Integer, Integer> bank,
		IntUnaryOperator carried, int needed, int itemId, int notedId)
	{
		int target = Math.min(needed, carried.applyAsInt(itemId) + bank.getOrDefault(itemId, 0));
		int notes = notedId < 0 ? 0 : carried.applyAsInt(notedId);
		if (target <= Math.max(carried.applyAsInt(itemId), notes)) { return; }
		pickups.add(notedId < 0 ? Map.of(itemId, target) : Map.of(itemId, target, notedId, target));
	}

	static void addBankPickup(List<Map<Integer, Integer>> pickups, Map<Integer, Integer> bank,
		IntUnaryOperator carried, int needed, int... itemIds)
	{
		int mostCarried = 0;
		int mostOwned = 0;
		for (int id : itemIds)
		{
			mostCarried = Math.max(mostCarried, carried.applyAsInt(id));
			mostOwned = Math.max(mostOwned, carried.applyAsInt(id) + bank.getOrDefault(id, 0));
		}
		int target = Math.min(needed, mostOwned);
		if (target <= mostCarried) { return; }
		Map<Integer, Integer> group = new HashMap<>();
		for (int id : itemIds)
		{
			if (carried.applyAsInt(id) + bank.getOrDefault(id, 0) >= target) { group.put(id, target); }
		}
		pickups.add(Map.copyOf(group));
	}

	synchronized boolean carriesAll(List<Map<Integer, Integer>> pickups)
	{
		for (Map<Integer, Integer> group : pickups)
		{
			if (group.entrySet().stream().noneMatch(item -> carriedCount(item.getKey()) >= item.getValue()))
			{
				return false;
			}
		}
		return true;
	}

	synchronized Map<Integer, Integer> inventory() { return Map.copyOf(inventoryItems); }

	synchronized Set<Integer> teleportItemIds()
	{
		Set<Integer> ids = new HashSet<>();
		for (RouteTeleport teleport : teleportRequirements().keySet())
		{
			for (int id : teleport.itemIds()) { ids.add(id); }
		}
		return ids;
	}

	synchronized boolean isRemedyItem(int itemId)
	{
		return remedyItemIds().contains(itemId);
	}

	synchronized boolean isRequiredToolItem(int itemId)
	{
		for (ToolRequirement tool : requiredTools())
		{
			if (tool.itemId == itemId)
			{
				return true;
			}
		}
		return false;
	}

	synchronized int inventoryQuantity(int itemId)
	{
		return inventoryCountIncludingVariations(itemId);
	}

	synchronized Set<Integer> protectionPaymentItemIds(Set<ChecklistPatch> includedPatches)
	{
		Map<PatchType, Integer> patchCounts = buildPatchCounts();
		Set<Integer> itemIds = new HashSet<>();
		RunProgress progress = runProgress();
		for (PatchType patchType : PatchType.values())
		{
			if (!includes(includedPatches, patchType) || patchCounts.getOrDefault(patchType, 0) == 0)
			{
				continue;
			}
			int occupiedPatches = progress.occupied(patchType);
			Crop crop = bestChecklistCrop(patchType, progress, occupiedPatches);
			if (crop == null)
			{
				crop = CropCatalog.recommend(patchType, plugin.getFarmingLevel());
			}
			for (ProtectionPayment payment : ProtectionPaymentCatalog.forCrop(crop))
			{
				itemIds.add(payment.getItemId());
			}
		}
		FarmingContract contract = config.showFarmingContract() ? contractManager.getContract() : null;
		if (contract != null && runFilterState.includes(contract.getCrop().getPatchType()))
		{
			for (ProtectionPayment payment : ProtectionPaymentCatalog.forCrop(contract.getCrop()))
			{
				itemIds.add(payment.getItemId());
			}
		}
		return itemIds;
	}

	private Crop bestChecklistCrop(PatchType patchType, RunProgress progress, int occupiedPatches)
	{
		Crop override = CropOverrides.selected(config, patchType);
		if (override != null)
		{
			return override;
		}
		Crop activeCrop = progress.activeCrops.get(patchType);
		if (occupiedPatches > 0 && activeCrop != null)
		{
			return activeCrop;
		}
		SeedRunBaseline baseline = seedRunBaselines.get(patchType);
		if (occupiedPatches > 0 && baseline != null)
		{
			Crop baselineCrop = CropCatalog.findByItemId(baseline.cropItemId);
			if (baselineCrop != null)
			{
				return baselineCrop;
			}
		}
		if (config.seedSelectionMode() == SeedSelectionMode.HIGHEST_LEVEL)
		{
			return CropCatalog.recommend(patchType, plugin.getFarmingLevel());
		}
		Crop best = null;
		int farmingLevel = plugin.getFarmingLevel();
		for (Crop crop : CropCatalog.crops(patchType))
		{
			if (crop.getLevel() <= farmingLevel
				&& count(crop.getItemId()) + progress.consumedSeedsByItemId.getOrDefault(crop.getItemId(), 0) > 0
				&& (best == null || crop.getLevel() > best.getLevel()))
			{
				best = crop;
			}
		}
		return best;
	}

	private RunProgress runProgress()
	{
		FarmRunSnapshot current = snapshot();
		return current.get(PROGRESS, () ->
		{
			PatchTimerManager manager = timerManagerProvider.get();
			RunProgress progress = buildRunProgress(routeFrom(current), manager.getTimers(),
				manager.compostedBeforePlanting(), Instant.now());
			current.expireAt(progress.nextHerbReadyAt);
			return progress;
		});
	}

	static RunProgress buildRunProgress(List<FarmRunPatch> route, Collection<PatchTimer> timers,
		List<PatchTimerManager.ConfirmedCompost> preComposted, Instant now)
	{
		RunProgress progress = new RunProgress();
		Map<String, Integer> capacity = new HashMap<>();
		Map<String, Integer> occupiedByLocation = new HashMap<>();
		for (FarmRunPatch patch : route)
		{
			capacity.merge(progressKey(patch.getPatchType(), patch.getLocation()), patch.getPatchCount(), Integer::sum);
		}
		for (PatchTimer timer : timers)
		{
			PatchType type = timer.getPatchType();
			String key = progressKey(type, PatchLocationCatalog.name(timer.getPatchLocation()));
			int slots = capacity.getOrDefault(key, 0);
			boolean harvestableHerb = type == PatchType.HERB && !timer.isDiseased() && !timer.isPicked();
			if (slots == 0 || timer.isDead() || (harvestableHerb && !timer.getReadyAt().isAfter(now))
				|| occupiedByLocation.getOrDefault(key, 0) >= slots)
			{
				continue;
			}
			if (harvestableHerb)
			{
				progress.nextHerbReadyAt = Math.min(progress.nextHerbReadyAt, timer.getReadyAt().toEpochMilli());
			}
			occupiedByLocation.merge(key, 1, Integer::sum);
			progress.occupiedPatches.merge(type, 1, Integer::sum);
			if (type.usesCompost() && timer.isCompostApplied())
			{
				progress.compostedPatches.merge(type, 1, Integer::sum);
			}
			Crop activeCrop = progress.activeCrops.get(type);
			if (activeCrop == null || timer.getCrop().getLevel() > activeCrop.getLevel())
			{
				progress.activeCrops.put(type, timer.getCrop());
			}
			if (timer.isPlantedTimer())
			{
				progress.consumedSeedsByItemId.merge(timer.getCrop().getItemId(),
					timer.getCrop().getQuantity(), Integer::sum);
			}
		}
		for (PatchTimerManager.ConfirmedCompost patch : preComposted)
		{
			String key = progressKey(patch.type, patch.location);
			int slots = capacity.getOrDefault(key, 0);
			if (patch.type.usesCompost() && occupiedByLocation.getOrDefault(key, 0) < slots)
			{
				occupiedByLocation.merge(key, 1, Integer::sum);
				progress.compostedPatches.merge(patch.type, 1, Integer::sum);
			}
		}
		return progress;
	}

	private static String progressKey(PatchType type, String location) { return type.name() + ":" + location; }

	static int remainingCompostQuantity(Map<PatchType, Integer> total, RunProgress progress,
		Set<ChecklistPatch> includedPatches)
	{
		return total.entrySet().stream().filter(e -> e.getKey().usesCompost() && includes(includedPatches, e.getKey()))
			.mapToInt(e -> Math.max(0, e.getValue() - progress.compostedPatches.getOrDefault(e.getKey(), 0))).sum();
	}

	private Crop bestAvailable(PatchType patchType)
	{
		Crop best = null;
		int farmingLevel = plugin.getFarmingLevel();
		for (Crop crop : CropCatalog.crops(patchType))
		{
			if (crop.getLevel() <= farmingLevel && count(crop.getItemId()) > 0
				&& (best == null || crop.getLevel() > best.getLevel()))
			{
				best = crop;
			}
		}
		return best;
	}

	private Crop bestAvailableOutsideSeedVault(PatchType patchType)
	{
		Crop best = null;
		int farmingLevel = plugin.getFarmingLevel();
		for (Crop crop : CropCatalog.crops(patchType))
		{
			int available = bankItems.getOrDefault(crop.getItemId(), 0)
				+ inventoryItems.getOrDefault(crop.getItemId(), 0);
			if (crop.getLevel() <= farmingLevel && available > 0
				&& (best == null || crop.getLevel() > best.getLevel()))
			{
				best = crop;
			}
		}
		return best;
	}

	private Crop bestAvailable(PatchType patchType, Map<Integer, Integer> source)
	{
		Crop best = null;
		int farmingLevel = plugin.getFarmingLevel();
		for (Crop crop : CropCatalog.crops(patchType))
		{
			if (crop.getLevel() <= farmingLevel && source.getOrDefault(crop.getItemId(), 0) > 0
				&& (best == null || crop.getLevel() > best.getLevel()))
			{
				best = crop;
			}
		}
		return best;
	}

	private Crop selectedOutsideSeedVault(PatchType patchType)
	{
		Crop override = CropOverrides.selected(config, patchType);
		if (override != null)
		{
			return override;
		}
		return config.seedSelectionMode() == SeedSelectionMode.HIGHEST_LEVEL
			? CropCatalog.recommend(patchType, plugin.getFarmingLevel())
			: bestAvailableOutsideSeedVault(patchType);
	}

	private int count(int itemId)
	{
		return bankItems.getOrDefault(itemId, 0) + inventoryItems.getOrDefault(itemId, 0)
			+ equipmentItems.getOrDefault(itemId, 0) + seedVaultItems.getOrDefault(itemId, 0);
	}

	private int inventoryCount(int itemId)
	{
		return inventoryItems.getOrDefault(itemId, 0);
	}

	private int inventoryCountIncludingVariations(int itemId)
	{
		int total = 0;
		for (int variationId : ItemVariationMapping.getVariations(itemId))
		{
			total += inventoryCount(variationId);
		}
		return total;
	}

	private int countIncludingVariations(int itemId)
	{
		int total = 0;
		for (int variationId : ItemVariationMapping.getVariations(itemId))
		{
			total += count(variationId);
		}
		return total;
	}

	private void addRequiredItemIds(Set<Integer> itemIds, boolean includeCompost, boolean includeTools)
	{
		if (includeTools)
		{
			for (ToolRequirement tool : requiredTools())
			{
				if (carriedCount(tool.itemId) == 0)
				{
					itemIds.add(tool.itemId);
				}
			}
		}
		if (includeCompost)
		{
			if (bankItems.getOrDefault(ItemID.BOTTOMLESS_COMPOST_BUCKET_FILLED, 0)
				+ inventoryItems.getOrDefault(ItemID.BOTTOMLESS_COMPOST_BUCKET_FILLED, 0) > 0)
			{
				addItemIdIfMissingFromInventory(itemIds, ItemID.BOTTOMLESS_COMPOST_BUCKET_FILLED);
			}
			else
			{
				itemIds.add(ItemID.BUCKET_ULTRACOMPOST);
			}
		}
	}

	private void addContractSeed(Map<Integer, Crop> selected)
	{
		FarmingContract contract = config.showFarmingContract() ? contractManager.getContract() : null;
		if (contract != null && runFilterState.includes(contract.getCrop().getPatchType()))
		{
			selected.put(contract.getCrop().getItemId(), contract.getCrop());
		}
	}

	private void addContractItemIds(Set<Integer> itemIds, boolean includePayments)
	{
		FarmingContract contract = config.showFarmingContract() ? contractManager.getContract() : null;
		if (contract == null)
		{
			return;
		}
		itemIds.add(contract.getCrop().getItemId());
		if (includePayments)
		{
			for (ProtectionPayment payment : ProtectionPaymentCatalog.forCrop(contract.getCrop()))
			{
				itemIds.add(payment.getItemId());
			}
		}
	}

	private void addItemIdIfMissingFromInventory(Set<Integer> itemIds, int itemId)
	{
		if (inventoryCount(itemId) == 0)
		{
			itemIds.add(itemId);
		}
	}

	private List<ToolRequirement> requiredTools()
	{
		return snapshot().get(TOOLS, () -> List.copyOf(buildRequiredTools()));
	}

	private List<ToolRequirement> buildRequiredTools()
	{
		Map<PatchType, Integer> patchCounts = buildPatchCounts();
		List<ToolRequirement> tools = new ArrayList<>();
		if (patchCounts.isEmpty())
		{
			return tools;
		}
		tools.add(new ToolRequirement("Rake", ItemID.RAKE));
		tools.add(new ToolRequirement("Spade", ItemID.SPADE));
		if (needsDibber(config, patchCounts.keySet()))
		{
			tools.add(new ToolRequirement("Seed dibber", ItemID.DIBBER));
		}
		if (patchCounts.keySet().stream().anyMatch(FarmingLoadout::isYieldBoostedByMagicSecateurs)
			&& count(ItemID.FAIRY_ENCHANTED_SECATEURS) > 0)
		{
			tools.add(new ToolRequirement("Magic secateurs", ItemID.FAIRY_ENCHANTED_SECATEURS));
		}
		if (patchCounts.keySet().stream().anyMatch(PatchType::canBeWatered))
		{
			int wateringCan = bestOwnedWateringCan();
			if (wateringCan >= 0)
			{
				tools.add(new ToolRequirement(wateringCanName(wateringCan), wateringCan));
			}
		}
		return tools;
	}

	static boolean needsDibber(FarmingPatchAdvisorConfig config, Set<PatchType> patchTypes)
	{
		return config.needsSeedDibber() && patchTypes.stream().anyMatch(PatchType::usesDibber);
	}

	private int bestOwnedWateringCan()
	{
		int[] wateringCans = {
			ItemID.ZEAH_WATERINGCAN, ItemID.WATERING_CAN_8, ItemID.WATERING_CAN_7,
			ItemID.WATERING_CAN_6, ItemID.WATERING_CAN_5, ItemID.WATERING_CAN_4,
			ItemID.WATERING_CAN_3, ItemID.WATERING_CAN_2, ItemID.WATERING_CAN_1
		};
		for (int itemId : wateringCans)
		{
			if (count(itemId) > 0)
			{
				return itemId;
			}
		}
		return -1;
	}

	private static String wateringCanName(int itemId)
	{
		switch (itemId)
		{
			case ItemID.ZEAH_WATERINGCAN: return "Gricoller's can";
			case ItemID.WATERING_CAN_8: return "Watering can(8)";
			case ItemID.WATERING_CAN_7: return "Watering can(7)";
			case ItemID.WATERING_CAN_6: return "Watering can(6)";
			case ItemID.WATERING_CAN_5: return "Watering can(5)";
			case ItemID.WATERING_CAN_4: return "Watering can(4)";
			case ItemID.WATERING_CAN_3: return "Watering can(3)";
			case ItemID.WATERING_CAN_2: return "Watering can(2)";
			case ItemID.WATERING_CAN_1: return "Watering can(1)";
			default: throw new IllegalArgumentException("Unknown watering can item " + itemId);
		}
	}

	static boolean isYieldBoostedByMagicSecateurs(PatchType patchType)
	{
		return patchType == PatchType.ALLOTMENT || patchType == PatchType.HERB
			|| patchType == PatchType.GRAPEVINE || patchType == PatchType.HOPS;
	}

	private int carriedCount(int itemId)
	{
		return inventoryItems.getOrDefault(itemId, 0) + equipmentItems.getOrDefault(itemId, 0);
	}

	private int carriedCountIncludingVariations(int itemId)
	{
		int total = 0;
		for (int variationId : ItemVariationMapping.getVariations(itemId))
		{
			total += carriedCount(variationId);
		}
		return total;
	}

	private static boolean includes(Set<ChecklistPatch> includedPatches, PatchType patchType)
	{
		if (includedPatches == null)
		{
			return true;
		}
		for (ChecklistPatch patch : includedPatches)
		{
			if (patch.getPatchType() == patchType)
			{
				return true;
			}
		}
		return false;
	}

	private static void copyItems(Item[] items, Map<Integer, Integer> destination)
	{
		destination.clear();
		for (Item item : items)
		{
			if (item != null && item.getId() >= 0 && item.getQuantity() > 0)
			{
				destination.merge(item.getId(), item.getQuantity(), Integer::sum);
			}
		}
	}

	private int stableOwnedSeedCount(PatchType patchType, Crop crop, int occupiedPatches,
		int consumedByTrackedPlanting)
	{
		int currentlyOwned = count(crop.getItemId());
		int adjustedOwned = currentlyOwned + consumedByTrackedPlanting;
		SeedRunBaseline baseline = seedRunBaselines.get(patchType);
		if (baseline == null || baseline.cropItemId != crop.getItemId())
		{
			baseline = new SeedRunBaseline(crop.getItemId(), adjustedOwned);
			seedRunBaselines.put(patchType, baseline);
		}
		else
		{
			baseline.owned = stableOwnedSeedCount(baseline.owned, occupiedPatches > 0,
				occupiedPatches > 0 ? adjustedOwned : currentlyOwned);
		}
		return baseline.owned;
	}

	static int stableOwnedSeedCount(int previousBaseline, boolean runInProgress, int currentlyOwned)
	{
		return runInProgress ? Math.max(previousBaseline, currentlyOwned) : currentlyOwned;
	}

	static int remainingSeedQuantity(int patchCount, int occupiedPatchCount, int seedsPerPatch)
	{
		return Math.max(0, patchCount - occupiedPatchCount) * seedsPerPatch;
	}

	private Map<PatchType, Integer> buildPatchCounts()
	{
		FarmRunSnapshot current = snapshot();
		return current.get(PATCH_COUNTS, () -> Map.copyOf(calculatePatchCounts(routeFrom(current))));
	}

	private static Map<PatchType, Integer> calculatePatchCounts(List<FarmRunPatch> route)
	{
		Map<PatchType, Integer> counts = new EnumMap<>(PatchType.class);
		for (FarmRunPatch patch : route)
		{
			counts.merge(patch.getPatchType(), patch.getPatchCount(), Integer::sum);
		}
		return counts;
	}

	static final class ChecklistItem
	{
		private final String name;
		private final int owned;
		private final int needed;
		private final boolean seed;
		private final boolean equipped;

		private ChecklistItem(String name, int owned, int needed, boolean seed)
		{
			this(name, owned, needed, seed, false);
		}

		private ChecklistItem(String name, int owned, int needed, boolean seed, boolean equipped)
		{
			this.name = name;
			this.owned = owned;
			this.needed = needed;
			this.seed = seed;
			this.equipped = equipped;
		}

		String getName() { return name; }
		int getOwned() { return owned; }
		int getNeeded() { return needed; }
		boolean isSeed() { return seed; }
		String amount() { return equipped && owned >= needed ? "Equipped" : owned + "/" + needed; }
	}

	private static final class PaymentTotal
	{
		private final String name;
		private final int itemId;
		private int quantity;

		private PaymentTotal(String name, int itemId)
		{
			this.name = name;
			this.itemId = itemId;
		}

		private void add(int amount)
		{
			quantity += amount;
		}
	}

	static final class RunProgress
	{
		private final Map<PatchType, Integer> occupiedPatches = new EnumMap<>(PatchType.class);
		private final Map<PatchType, Integer> compostedPatches = new EnumMap<>(PatchType.class);
		private final Map<Integer, Integer> consumedSeedsByItemId = new HashMap<>();
		private final Map<PatchType, Crop> activeCrops = new EnumMap<>(PatchType.class);
		private long nextHerbReadyAt = Long.MAX_VALUE;

		int occupied(PatchType type) { return occupiedPatches.getOrDefault(type, 0); }
		long nextHerbReadyAt() { return nextHerbReadyAt; }
	}

	private static final class SeedRunBaseline
	{
		private final int cropItemId;
		private int owned;

		private SeedRunBaseline(int cropItemId, int owned)
		{
			this.cropItemId = cropItemId;
			this.owned = owned;
		}
	}

	private static final class ToolRequirement
	{
		private final String name;
		private final int itemId;

		private ToolRequirement(String name, int itemId)
		{
			this.name = name;
			this.itemId = itemId;
		}
	}
}
