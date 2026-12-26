package com.farmingpatchadvisor;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.inject.Inject;
import javax.inject.Singleton;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.api.ChatMessageType;
import net.runelite.api.GameObject;
import net.runelite.api.MenuAction;
import net.runelite.api.ObjectComposition;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.ItemID;
import net.runelite.api.events.MenuOptionClicked;
import net.runelite.api.events.ChatMessage;
import net.runelite.api.widgets.Widget;
import net.runelite.client.config.ConfigManager;

@Slf4j
@Singleton
final class PatchTimerManager
{
	private static final String CONFIG_GROUP = "farming-patch-advisor";
	private static final String CONFIG_KEY = "patchTimers";
	private static final Pattern GROWTH_STAGE = Pattern.compile(
		"(?i)(?:growth\\s+stage\\s*)?(?<!\\d)(\\d+)\\s*(?:/|of)\\s*(\\d+)(?!\\d)");
	private static final long INSPECTION_TIMEOUT_MILLIS = 10_000L;
	private static final long ACTION_TIMEOUT_MILLIS = 30_000L;
	private static final int SAME_PATCH_DISTANCE = 1;
	private static final int COMPLETION_DISTANCE = 4;

	private final Client client;
	private final ConfigManager configManager;
	private final FarmingPatchAdvisorConfig config;
	private final FarmingPatchAdvisorPlugin plugin;
	private volatile long revision;
	private String loadedProfile;
	private final java.util.concurrent.atomic.AtomicLong viewRevision = new java.util.concurrent.atomic.AtomicLong();
	private long sortedRevision = -1;
	private long sortedViewRevision = -1;
	private List<PatchTimer> sortedTimers = java.util.Collections.emptyList();

	void invalidateView() { viewRevision.incrementAndGet(); }

	long revision() { return revision; }

	private final Map<String, PatchTimer> timers = new LinkedHashMap<>();
	private final TimerLookupCache timerLookupCache = new TimerLookupCache();
	private final Map<String, CareState> pendingCare = new LinkedHashMap<>();
	private final Map<String, PendingCareAction> pendingCareActions = new LinkedHashMap<>();
	private final Map<String, PendingHarvest> pendingHarvests = new LinkedHashMap<>();
	private final Map<String, PendingPlanting> pendingPlantings = new LinkedHashMap<>();
	private Inspection inspection;

	@Inject
	private PatchTimerManager(Client client, ConfigManager configManager, FarmingPatchAdvisorPlugin plugin,
		FarmingPatchAdvisorConfig config)
	{
		this.client = client;
		this.configManager = configManager;
		this.plugin = plugin;
		this.config = config;
	}

	synchronized void load(String profile)
	{
		unload();
		loadedProfile = profile;
		if (profile == null)
		{
			return;
		}
		String stored = configManager.getConfiguration(CONFIG_GROUP, profile, CONFIG_KEY);
		if (stored == null)
		{
			stored = configManager.getConfiguration(CONFIG_GROUP, CONFIG_KEY);
			if (stored != null)
			{
				configManager.setConfiguration(CONFIG_GROUP, profile, CONFIG_KEY, stored);
				configManager.unsetConfiguration(CONFIG_GROUP, CONFIG_KEY);
			}
		}
		if (stored == null || stored.isEmpty())
		{
			return;
		}

		SavedRecords.Result<PatchTimer> decoded = SavedRecords.decode(stored, FarmingSaveCodec::timer);
		if (decoded.rejected > 0)
		{
			SavedRecords.preserve(configManager, CONFIG_GROUP, profile, CONFIG_KEY, stored);
			log.debug("Ignored {} malformed farming timer records; original retained for recovery", decoded.rejected);
		}
		boolean correctedHardwoodTimer = false;
		for (PatchTimer timer : decoded.valid)
		{
			PatchTimer corrected = correctLegacyHardwoodTimer(timer);
			correctedHardwoodTimer |= corrected != timer;
			loadTimer(corrected);
		}
		if (correctedHardwoodTimer)
		{
			save();
		}
	}

	static PatchTimer correctLegacyHardwoodTimer(PatchTimer timer)
	{
		if (timer.getPatchType() != PatchType.HARDWOOD_TREE)
		{
			return timer;
		}
		int oldMinutes;
		switch (timer.getCrop().getName())
		{
			case "Teak sapling": oldMinutes = 5120; break;
			case "Mahogany sapling":
			case "Camphor sapling":
			case "Ironwood sapling": oldMinutes = 5760; break;
			case "Rosewood sapling": oldMinutes = 6400; break;
			default: return timer;
		}
		Duration correctedRemaining;
		long oldSeconds;
		if (timer.isPlantedTimer())
		{
			oldSeconds = Duration.ofMinutes(oldMinutes).getSeconds();
			correctedRemaining = CropGrowthTimes.forCrop(timer.getCrop());
		}
		else
		{
			int stages = timer.getTotalStages();
			int stage = timer.getObservedStage();
			if (stages < 2 || stage < 1 || stage >= stages)
			{
				return timer;
			}
			long oldStageSeconds = (oldMinutes * 60L + stages - 2L) / (stages - 1L);
			oldSeconds = oldStageSeconds * (stages - stage);
			correctedRemaining = CropGrowthTimes.maximumRemainingAtStage(timer.getCrop(), stage, stages);
		}
		if (!timer.getReadyAt().equals(timer.getPlantedAt().plusSeconds(oldSeconds)))
		{
			return timer;
		}
		return new PatchTimer(timer.getPatchLocation(), timer.getPatchType(), timer.getCrop(),
			timer.getPlantedAt(), timer.getPlantedAt().plus(correctedRemaining),
			timer.isPlantedTimer(), timer.getObservedStage(), timer.getTotalStages(),
			timer.isDead(), timer.isDiseased(), timer.isCompostApplied(), timer.isWatered(), timer.isPicked());
	}

	synchronized void unload()
	{
		revision++;
		timerLookupCache.clear();
		loadedProfile = null;
		timers.clear();
		sortedTimers = java.util.Collections.emptyList();
		clearTransientActions();
	}

	synchronized void clearTransientActions()
	{
		if (!pendingCare.isEmpty()) { revision++; }
		pendingCare.clear();
		pendingCareActions.clear();
		pendingHarvests.clear();
		pendingPlantings.clear();
		inspection = null;
	}

	/** Compost confirmed by the game before a crop timer exists. */
	synchronized List<ConfirmedCompost> compostedBeforePlanting()
	{
		if (!hasCurrentProfile()) { return List.of(); }
		List<ConfirmedCompost> composted = new ArrayList<>();
		for (CareState care : pendingCare.values())
		{
			if (care.compostApplied) { composted.add(care.patch); }
		}
		return composted;
	}

	private boolean hasCurrentProfile()
	{
		return loadedProfile != null && loadedProfile.equals(configManager.getRSProfileKey());
	}


	synchronized Collection<PatchTimer> getTimers()
	{
		if (!hasCurrentProfile()) { return java.util.Collections.emptyList(); }
		long view = viewRevision.get();
		if (sortedRevision == revision && sortedViewRevision == view)
		{
			return sortedTimers;
		}
		List<PatchTimer> sorted = new ArrayList<>();
		for (PatchTimer timer : timers.values())
		{
			if (isEnabledPatchLocation(timer.getPatchLocation(), timer.getPatchType()))
			{
				sorted.add(timer);
			}
		}
		sorted.sort(Comparator.comparingInt(PatchLocationCatalog::routeRank)
			.thenComparing(timer -> PatchLocationCatalog.name(timer.getPatchLocation()))
			.thenComparing(PatchTimer::getReadyAt));
		sortedTimers = List.copyOf(sorted);
		sortedRevision = revision;
		sortedViewRevision = view;
		return sortedTimers;
	}

	synchronized boolean hasDiseasedPatch(boolean secateursOnly)
	{
		if (!hasCurrentProfile()) { return false; }
		for (PatchTimer timer : timers.values())
		{
			if (timer.isDiseased() && (!secateursOnly || PatchRemedy.usesSecateurs(timer.getPatchType())))
			{
				return true;
			}
		}
		return false;
	}

	synchronized PatchTimer findTimer(WorldPoint location, PatchType patchType, int maximumDistance)
	{
		return hasCurrentProfile() ? cachedTimer(location, patchType, maximumDistance) : null;
	}

	synchronized PatchTimer findTimer(WorldPoint location, int maximumDistance)
	{
		return hasCurrentProfile() ? cachedTimer(location, null, maximumDistance) : null;
	}

	private PatchTimer cachedTimer(WorldPoint location, PatchType type, int distance)
	{
		return timerLookupCache.find(location, type, distance, () -> type == null
			? findNearestTimer(location, distance) : findSamePatch(location, type, distance));
	}

	public synchronized void onMenuOptionClicked(MenuOptionClicked event)
	{
		if (!hasCurrentProfile()) { return; }
		if (event.isConsumed()) { return; }
		if (isGameObjectAction(event.getMenuAction()) || event.getMenuAction() == MenuAction.WIDGET_TARGET_ON_GAME_OBJECT)
		{
			// New object interactions supersede the previous multi-message inspection.
			inspection = null;
		}
		if ("Check-health".equalsIgnoreCase(event.getMenuOption()) && isGameObjectAction(event.getMenuAction()))
		{
			markCompletedPatch(event);
			return;
		}
		if (isPickedOption(event.getMenuOption()) && isGameObjectAction(event.getMenuAction()))
		{
			markPickedPatch(event);
			return;
		}
		if (isGameObjectAction(event.getMenuAction()) && isPickedHarvest(event))
		{
			markPickedPatch(event);
			return;
		}
		if (isCompletionOption(event.getMenuOption()) && isGameObjectAction(event.getMenuAction()))
		{
			removeCompletedPatch(event);
			return;
		}

		if ("Inspect".equalsIgnoreCase(event.getMenuOption()) && isGameObjectAction(event.getMenuAction()))
		{
			beginInspection(event);
			return;
		}

		if (event.getMenuAction() != MenuAction.WIDGET_TARGET_ON_GAME_OBJECT)
		{
			return;
		}
		if (recordCareAction(event))
		{
			return;
		}

		Crop crop = CropCatalog.findByItemId(event.getItemId());
		Widget selected = client.getSelectedWidget();
		if (crop == null && selected != null)
		{
			crop = CropCatalog.findByItemId(selected.getItemId());
		}
		if (crop == null)
		{
			return;
		}
		if (!PatchClassifier.isFarmRunPatchObject(event.getId()))
		{
			return;
		}

		ObjectComposition composition = client.getObjectDefinition(event.getId());
		if (composition != null && composition.getImpostorIds() != null)
		{
			composition = composition.getImpostor();
		}
		PatchType patchType = composition == null ? null
			: PatchClassifier.classify(event.getId(), composition.getName());
		if (patchType == null || patchType != crop.getPatchType()
			|| hasHarvestAction(composition.getActions()) || containsAction(composition.getActions(), "Check-health")
			|| isDeadObjectState(composition.getName(), composition.getActions())
			|| isDiseasedObjectState(composition.getName(), composition.getActions()))
		{
			return;
		}

		WorldPoint clicked = WorldPoint.fromScene(client, event.getParam0(), event.getParam1(), client.getPlane());
		if (!isEnabledPatchLocation(clicked, patchType))
		{
			return;
		}
		WorldPoint anchor = plugin.getPatchAnchor(patchType, clicked);
		pendingPlantings.put(timerKey(anchor, patchType),
			new PendingPlanting(anchor, clicked, crop, composition.getId(), System.currentTimeMillis()));
		// The click is only an intent. Wait for the game to expose a changed growing object.
	}

	private boolean confirmPlanting(WorldPoint point, PatchType type, int objectStateId, String name, String[] actions)
	{
		if (pendingPlantings.isEmpty()) { return false; }
		PendingPlanting planting = pendingPlantings.get(timerKey(point, type));
		if (planting == null)
		{
			// A multi-tile patch can expose its clicked tile rather than its canonical anchor.
			for (PendingPlanting candidate : pendingPlantings.values())
			{
				if (candidate.clicked.equals(point) && candidate.crop.getPatchType() == type)
				{
					planting = candidate;
					break;
				}
			}
		}
		if (planting == null || !planting.confirms(objectStateId, name, actions, System.currentTimeMillis()))
		{
			return false;
		}
		String key = timerKey(planting.anchor, type);
		pendingPlantings.remove(key);
		PatchTimer previous = findSamePatch(planting.anchor, type, SAME_PATCH_DISTANCE);
		if (previous != null)
		{
			timers.remove(previous.key());
			pendingHarvests.remove(previous.key());
			pendingCareActions.remove(previous.key());
		}
		CareState care = pendingCare.remove(key);
		Instant observed = Instant.now();
		PatchTimer timer = new PatchTimer(planting.anchor, type, planting.crop, observed,
			observed.plus(CropGrowthTimes.forCrop(planting.crop)), true, -1, -1, false, false,
			care != null && care.compostApplied, care != null && care.watered);
		timers.put(timer.key(), timer);
		save();
		log.debug("Confirmed farming timer for {} at {}", planting.crop.getName(), planting.anchor);
		return true;
	}

	static final class PendingPlanting
	{
		final WorldPoint anchor;
		final WorldPoint clicked;
		final Crop crop;
		final int originalStateId;
		final long startedAtMillis;

		PendingPlanting(WorldPoint anchor, WorldPoint clicked, Crop crop, int originalStateId, long startedAtMillis)
		{
			this.anchor = anchor;
			this.clicked = clicked;
			this.crop = crop;
			this.originalStateId = originalStateId;
			this.startedAtMillis = startedAtMillis;
		}

		boolean confirms(int stateId, String name, String[] actions, long now)
		{
			if (!actionIsFresh(startedAtMillis, now, ACTION_TIMEOUT_MILLIS) || originalStateId == stateId
				|| isEmptyPatchState(name, actions) || isDeadObjectState(name, actions)
				|| isDiseasedObjectState(name, actions) || hasHarvestAction(actions)
				|| !containsAction(actions, "Inspect"))
			{
				return false;
			}
			Crop observed = CropCatalog.findInText(name, crop.getPatchType());
			return crop.equals(observed) || observed == null && PatchClassifier.classifyGrowing(name) == crop.getPatchType();
		}
	}

	synchronized void onChatMessage(ChatMessage event)
	{
		if (!hasCurrentProfile()) { return; }
		if (event.getType() != ChatMessageType.GAMEMESSAGE && event.getType() != ChatMessageType.SPAM)
		{
			return;
		}
		if (event.getMessage() == null) { return; }
		String message = event.getMessage().replaceAll("<[^>]+>", "");
		boolean compostConfirmed = isCompostedMessage(message);
		boolean waterConfirmed = isWateredMessage(message);
		if (inspection == null || !actionIsFresh(inspection.startedAtMillis, System.currentTimeMillis(), INSPECTION_TIMEOUT_MILLIS))
		{
			inspection = null;
			if (compostConfirmed) { confirmMostRecentCareAction(true); }
			if (waterConfirmed) { confirmMostRecentCareAction(false); }
			return;
		}
		// Inspection state messages describe the inspected patch, not an older pending care action.
		if (compostConfirmed)
		{
			inspection.compostApplied = true;
		}
		if (waterConfirmed)
		{
			inspection.watered = true;
		}
		Crop mentioned = CropCatalog.findInText(message, inspection.patchType);
		if (mentioned != null)
		{
			inspection.crop = mentioned;
		}
		if (isDeadStateMessage(message))
		{
			applyUnhealthyInspection(true);
			inspection = null;
			return;
		}
		if (isDiseasedStateMessage(message))
		{
			applyUnhealthyInspection(false);
			inspection = null;
			return;
		}
		int[] growthStage = parseGrowthStage(message);
		if (growthStage != null)
		{
			inspection.currentStage = growthStage[0];
			inspection.totalStages = growthStage[1];
		}
		if (isCompletedStateMessage(message))
		{
			inspection.completed = true;
		}
		if (inspection.crop != null && (inspection.completed
			|| inspection.currentStage != null && inspection.totalStages != null))
		{
			applyInspection();
			inspection = null;
		}
	}

	synchronized void onPatchObjectSpawned(GameObject object)
	{
		if (!hasCurrentProfile() || (timers.isEmpty() && pendingPlantings.isEmpty())) { return; }
		if (!PatchClassifier.isFarmRunPatchObject(object.getId()))
		{
			return;
		}
		ObjectComposition composition = client.getObjectDefinition(object.getId());
		if (composition != null && composition.getImpostorIds() != null)
		{
			composition = composition.getImpostor();
		}
		String name = composition == null ? "" : composition.getName();
		String[] actions = composition == null ? null : composition.getActions();
		boolean dead = isDeadObjectState(name, actions);
		boolean diseased = isDiseasedObjectState(name, actions);
		boolean watered = isWateredObjectName(name);
		PatchType patchType = PatchClassifier.classifyGrowing(object.getId(), name);
		if (composition == null) { return; }
		if (patchType != null && confirmPlanting(object.getWorldLocation(), patchType, composition.getId(), name, actions))
		{
			return;
		}
		if (patchType != null && !isKnownPatchLocation(object.getWorldLocation(), patchType))
		{
			return;
		}
		if (!dead && !diseased && patchType == null)
		{
			return;
		}
		PatchTimer existing = cachedTimer(object.getWorldLocation(), patchType,
			patchType == null || dead || diseased ? COMPLETION_DISTANCE : SAME_PATCH_DISTANCE);
		if (existing == null)
		{
			return;
		}
		PendingHarvest harvest = pendingHarvests.get(existing.key());
		if (harvest != null && !actionIsFresh(harvest.startedAtMillis, System.currentTimeMillis(), ACTION_TIMEOUT_MILLIS))
		{
			pendingHarvests.remove(existing.key());
			harvest = null;
		}
		if (harvest != null && composition != null
			&& composition.getId() != harvest.objectStateId)
		{
			if (isEmptyPatchState(name, actions))
			{
				timers.remove(existing.key());
				pendingHarvests.remove(existing.key());
				save();
				return;
			}
			if (harvest.picked && !hasExplicitDeadName(name) && !diseased
				&& containsAction(actions, "Inspect")
				&& !hasHarvestAction(actions))
			{
				timers.put(existing.key(), pickedTimer(existing));
				pendingHarvests.remove(existing.key());
				save();
				return;
			}
			// Some patches briefly expose only Clear after a successful harvest action.
			// That is a harvest-state transition, not proof that the living crop died.
			if (isLiveHarvestTransition(name, actions))
			{
				dead = false;
				pendingHarvests.remove(existing.key());
			}
		}
		// A partially harvested bush/cactus can expose Clear while produce remains.
		if (harvest != null && harvest.picked && hasHarvestAction(actions)
			&& !hasExplicitDeadName(name))
		{
			dead = false;
		}
		PendingCareAction pending = pendingCareActions.get(existing.key());
		if (pending != null && actionIsFresh(pending.startedAtMillis, System.currentTimeMillis(), ACTION_TIMEOUT_MILLIS) && pending.watered && watered)
		{
			confirmCareAction(existing.key(), false);
			existing = timers.getOrDefault(existing.key(), existing);
		}
		if (dead && existing.isPicked() && !hasExplicitDeadName(name))
		{
			return;
		}
		if (dead && !existing.isDead())
		{
			timers.put(existing.key(), unhealthyTimer(existing, true));
			save();
		}
		else if (diseased && !existing.isDiseased())
		{
			timers.put(existing.key(), unhealthyTimer(existing, false));
			save();
		}
		else if (!dead && !diseased && (existing.isDead() || existing.isDiseased()))
		{
			timers.put(existing.key(), healthyTimer(existing));
			save();
		}
		else if (!dead && !diseased && existing.isPicked() && hasHarvestAction(actions))
		{
			timers.put(existing.key(), healthyTimer(existing));
			save();
		}
		else if (watered && !existing.isWatered())
		{
			timers.put(existing.key(), withCare(existing, existing.isCompostApplied(), true));
			save();
		}
	}

	synchronized void clear()
	{
		if (!hasCurrentProfile()) { return; }
		timers.clear();
		clearTransientActions();
		save();
	}

	synchronized void reset(String locationName, PatchType patchType)
	{
		if (!hasCurrentProfile()) { return; }
		timers.values().removeIf(timer -> timer.getPatchType() == patchType
			&& PatchLocationCatalog.name(timer.getPatchLocation()).equals(locationName));
		clearTransientActions();
		save();
	}

	private void save()
	{
		revision++;
		timerLookupCache.clear();
		if (!hasCurrentProfile())
		{
			return;
		}
		StringBuilder value = new StringBuilder();
		for (PatchTimer timer : timers.values())
		{
			if (value.length() > 0)
			{
				value.append(';');
			}
			value.append(FarmingSaveCodec.timerRecord(timer));
		}
		configManager.setConfiguration(CONFIG_GROUP, loadedProfile, CONFIG_KEY, value.toString());
	}

	private void beginInspection(MenuOptionClicked event)
	{
		if (!PatchClassifier.isFarmRunPatchObject(event.getId()))
		{
			return;
		}
		ObjectComposition composition = client.getObjectDefinition(event.getId());
		if (composition != null && composition.getImpostorIds() != null)
		{
			composition = composition.getImpostor();
		}
		PatchType patchType = composition == null ? null
			: PatchClassifier.classifyGrowing(event.getId(), composition.getName());
		if (patchType == null)
		{
			return;
		}
		WorldPoint clicked = WorldPoint.fromScene(client, event.getParam0(), event.getParam1(), client.getPlane());
		if (!isEnabledPatchLocation(clicked, patchType))
		{
			return;
		}
		WorldPoint anchor = plugin.getPatchAnchor(patchType, clicked);
		Crop crop = CropCatalog.findInText(composition.getName(), patchType);
		if (crop == null)
		{
			PatchTimer existing = findSamePatch(anchor, patchType, COMPLETION_DISTANCE);
			if (existing != null)
			{
				crop = existing.getCrop();
			}
		}
		inspection = new Inspection(anchor, patchType, crop, System.currentTimeMillis());
	}

	private void removeCompletedPatch(MenuOptionClicked event)
	{
		if (!PatchClassifier.isFarmRunPatchObject(event.getId()))
		{
			return;
		}
		ObjectComposition composition = client.getObjectDefinition(event.getId());
		if (composition != null && composition.getImpostorIds() != null)
		{
			composition = composition.getImpostor();
		}
		PatchType patchType = composition == null ? null
			: PatchClassifier.classifyGrowing(event.getId(), composition.getName());
		if (patchType == null)
		{
			return;
		}
		WorldPoint clicked = WorldPoint.fromScene(client, event.getParam0(), event.getParam1(), client.getPlane());
		if (!isEnabledPatchLocation(clicked, patchType))
		{
			return;
		}
		PatchTimer timer = findSamePatch(clicked, patchType, COMPLETION_DISTANCE);
		if (timer != null)
		{
			pendingHarvests.put(timer.key(), new PendingHarvest(composition.getId(), false));
		}
	}

	private void markPickedPatch(MenuOptionClicked event)
	{
		ObjectComposition composition = client.getObjectDefinition(event.getId());
		if (composition != null && composition.getImpostorIds() != null)
		{
			composition = composition.getImpostor();
		}
		PatchType patchType = composition == null ? null
			: PatchClassifier.classifyGrowing(event.getId(), composition.getName());
		if (patchType == null)
		{
			return;
		}
		WorldPoint clicked = WorldPoint.fromScene(client, event.getParam0(), event.getParam1(), client.getPlane());
		if (!isEnabledPatchLocation(clicked, patchType))
		{
			return;
		}
		PatchTimer timer = findSamePatch(clicked, patchType, COMPLETION_DISTANCE);
		if (timer != null)
		{
			pendingHarvests.put(timer.key(), new PendingHarvest(composition.getId(), true));
		}
	}

	private boolean isPickedHarvest(MenuOptionClicked event)
	{
		if (!"Harvest".equalsIgnoreCase(event.getMenuOption()))
		{
			return false;
		}
		ObjectComposition composition = client.getObjectDefinition(event.getId());
		if (composition != null && composition.getImpostorIds() != null)
		{
			composition = composition.getImpostor();
		}
		PatchType patchType = composition == null ? null
			: PatchClassifier.classifyGrowing(event.getId(), composition.getName());
		return isPickedHarvest(event.getMenuOption(), patchType);
	}

	private boolean recordCareAction(MenuOptionClicked event)
	{
		int itemId = event.getItemId();
		Widget selected = client.getSelectedWidget();
		if (itemId < 0 && selected != null)
		{
			itemId = selected.getItemId();
		}
		boolean compost = isCompostItem(itemId);
		boolean water = isWateringCan(itemId);
		if (!compost && !water)
		{
			return false;
		}

		ObjectComposition composition = client.getObjectDefinition(event.getId());
		if (composition != null && composition.getImpostorIds() != null)
		{
			composition = composition.getImpostor();
		}
		PatchType patchType = composition == null ? null
			: PatchClassifier.classifyGrowing(event.getId(), composition.getName());
		if (patchType == null || water && !patchType.canBeWatered())
		{
			return true;
		}
		WorldPoint clicked = WorldPoint.fromScene(client, event.getParam0(), event.getParam1(), client.getPlane());
		if (!isEnabledPatchLocation(clicked, patchType))
		{
			return true;
		}
		WorldPoint anchor = plugin.getPatchAnchor(patchType, clicked);
		PatchTimer existing = findSamePatch(anchor, patchType, SAME_PATCH_DISTANCE);
		String key = existing == null ? timerKey(anchor, patchType) : existing.key();
		PendingCareAction action = pendingCareActions.get(key);
		if (action == null || !actionIsFresh(action.startedAtMillis, System.currentTimeMillis(), ACTION_TIMEOUT_MILLIS))
		{
			action = new PendingCareAction(new ConfirmedCompost(patchType, PatchLocationCatalog.name(anchor)));
			pendingCareActions.put(key, action);
		}
		action.compostApplied |= compost;
		action.watered |= water;
		action.startedAtMillis = System.currentTimeMillis();
		return true;
	}

	private void confirmMostRecentCareAction(boolean compost)
	{
		String latestKey = null;
		long latestTime = 0;
		long now = System.currentTimeMillis();
		for (Map.Entry<String, PendingCareAction> entry : pendingCareActions.entrySet())
		{
			PendingCareAction action = entry.getValue();
			boolean matches = compost ? action.compostApplied : action.watered;
			if (matches && actionIsFresh(action.startedAtMillis, now, ACTION_TIMEOUT_MILLIS) && action.startedAtMillis >= latestTime)
			{
				latestKey = entry.getKey();
				latestTime = action.startedAtMillis;
			}
		}
		if (latestKey != null)
		{
			confirmCareAction(latestKey, compost);
		}
	}

	private void confirmCareAction(String key, boolean compost)
	{
		PendingCareAction action = pendingCareActions.get(key);
		if (action == null || !actionIsFresh(action.startedAtMillis, System.currentTimeMillis(), ACTION_TIMEOUT_MILLIS))
		{
			pendingCareActions.remove(key);
			return;
		}
		PatchTimer timer = timers.get(key);
		if (timer != null)
		{
			timers.put(key, withCare(timer, timer.isCompostApplied() || compost,
				timer.isWatered() || !compost));
			save();
		}
		else
		{
			CareState care = pendingCare.computeIfAbsent(key, ignored -> new CareState(action.patch));
			if (compost && !care.compostApplied) { revision++; }
			care.compostApplied |= compost;
			care.watered |= !compost;
		}
		if (compost)
		{
			action.compostApplied = false;
		}
		else
		{
			action.watered = false;
		}
		if (!action.compostApplied && !action.watered)
		{
			pendingCareActions.remove(key);
		}
	}

	private void markCompletedPatch(MenuOptionClicked event)
	{
		ObjectComposition composition = client.getObjectDefinition(event.getId());
		if (composition != null && composition.getImpostorIds() != null)
		{
			composition = composition.getImpostor();
		}
		if (composition == null || !containsAction(composition.getActions(), "Check-health")
			|| isDeadObjectState(composition.getName(), composition.getActions())
			|| isDiseasedObjectState(composition.getName(), composition.getActions())) { return; }
		String name = composition.getName();
		PatchType patchType = PatchClassifier.classifyGrowing(event.getId(), name);
		if (patchType == null)
		{
			return;
		}
		WorldPoint clicked = WorldPoint.fromScene(client, event.getParam0(), event.getParam1(), client.getPlane());
		if (!isEnabledPatchLocation(clicked, patchType))
		{
			return;
		}
		WorldPoint anchor = plugin.getPatchAnchor(patchType, clicked);
		PatchTimer existing = findSamePatch(anchor, patchType, COMPLETION_DISTANCE);
		Crop observed = CropCatalog.findInText(name, patchType);
		Crop crop = observed != null ? observed : existing == null ? null : existing.getCrop();
		if (crop == null)
		{
			return;
		}
		Instant now = Instant.now();
		boolean sameCrop = existing != null && existing.getCrop().equals(crop);
		PatchTimer completed = new PatchTimer(existing == null ? anchor : existing.getPatchLocation(),
			patchType, crop, !sameCrop || existing.getPlantedAt().isAfter(now) ? now : existing.getPlantedAt(), now,
			sameCrop && existing.isPlantedTimer(), 1, 1, false, false,
			sameCrop && existing.isCompostApplied(), sameCrop && existing.isWatered());
		if (existing != null)
		{
			timers.remove(existing.key());
		}
		timers.put(completed.key(), completed);
		save();
	}

	private void applyInspection()
	{
		String key = inspection.location.getX() + ":" + inspection.location.getY() + ":"
			+ inspection.location.getPlane() + ":" + inspection.patchType.name();
		PatchTimer existing = timers.get(key);
		if (existing == null)
		{
			existing = findSamePatch(inspection.location, inspection.patchType, SAME_PATCH_DISTANCE);
		}
		PatchTimer replaced = existing;
		if (existing != null && !existing.getCrop().equals(inspection.crop))
		{
			// A new crop was observed at the same patch; never inherit its predecessor's care or timer.
			existing = null;
		}
		boolean recovered = existing != null && (existing.isDead() || existing.isDiseased());
		if (recovered)
		{
			existing = healthyTimer(existing);
		}
		Instant observedAt = Instant.now();
		if (existing != null && existing.isPlantedTimer() && !inspection.completed
			&& observedAt.isBefore(existing.getReadyAt()))
		{
			if (recovered || inspection.compostApplied || inspection.watered)
			{
				timers.put(existing.key(), withCare(existing,
					existing.isCompostApplied() || inspection.compostApplied,
					existing.isWatered() || inspection.watered));
				save();
			}
			return;
		}
		try
		{
			WorldPoint location = replaced == null ? inspection.location : replaced.getPatchLocation();
			int currentStage = inspection.completed ? 1 : inspection.currentStage;
			int totalStages = inspection.completed ? 1 : inspection.totalStages;
			Instant readyAt = inspection.completed ? observedAt : observedAt.plus(
				CropGrowthTimes.maximumRemainingAtStage(inspection.crop, currentStage, totalStages));
			PatchTimer timer = new PatchTimer(location, inspection.patchType, inspection.crop,
				observedAt, readyAt, false, currentStage, totalStages, false, false,
				inspection.compostApplied || existing != null && existing.isCompostApplied(),
				inspection.watered || existing != null && existing.isWatered());
			if (replaced != null) { timers.remove(replaced.key()); }
			timers.put(timer.key(), timer);
			save();
		}
		catch (IllegalArgumentException ex)
		{
			log.debug("Ignoring invalid inspected farming stage", ex);
		}
	}

	private void applyUnhealthyInspection(boolean dead)
	{
		PatchTimer existing = findSamePatch(inspection.location, inspection.patchType, SAME_PATCH_DISTANCE);
		Crop crop = inspection.crop != null ? inspection.crop : existing == null ? null : existing.getCrop();
		if (crop == null)
		{
			return;
		}
		if (existing != null && existing.getCrop().equals(crop))
		{
			timers.put(existing.key(), unhealthyTimer(existing, dead));
		}
		else
		{
			Instant now = Instant.now();
			WorldPoint location = existing == null ? inspection.location : existing.getPatchLocation();
			if (existing != null) { timers.remove(existing.key()); }
			PatchTimer unhealthy = new PatchTimer(location, inspection.patchType, crop,
				now, now, false, -1, -1, dead, !dead);
			timers.put(unhealthy.key(), unhealthy);
		}
		save();
	}

	private static PatchTimer unhealthyTimer(PatchTimer timer, boolean dead)
	{
		return new PatchTimer(timer.getPatchLocation(), timer.getPatchType(), timer.getCrop(),
			timer.getPlantedAt(), timer.getReadyAt(), timer.isPlantedTimer(),
			timer.getObservedStage(), timer.getTotalStages(), dead, !dead,
			timer.isCompostApplied(), timer.isWatered(), false);
	}

	private static PatchTimer healthyTimer(PatchTimer timer)
	{
		return new PatchTimer(timer.getPatchLocation(), timer.getPatchType(), timer.getCrop(),
			timer.getPlantedAt(), timer.getReadyAt(), timer.isPlantedTimer(),
			timer.getObservedStage(), timer.getTotalStages(), false, false,
			timer.isCompostApplied(), timer.isWatered(), false);
	}

	private static PatchTimer withCare(PatchTimer timer, boolean compostApplied, boolean watered)
	{
		return new PatchTimer(timer.getPatchLocation(), timer.getPatchType(), timer.getCrop(),
			timer.getPlantedAt(), timer.getReadyAt(), timer.isPlantedTimer(),
			timer.getObservedStage(), timer.getTotalStages(), timer.isDead(), timer.isDiseased(),
			compostApplied, watered, timer.isPicked());
	}

	private static PatchTimer pickedTimer(PatchTimer timer)
	{
		return new PatchTimer(timer.getPatchLocation(), timer.getPatchType(), timer.getCrop(),
			timer.getPlantedAt(), timer.getReadyAt(), timer.isPlantedTimer(),
			timer.getObservedStage(), timer.getTotalStages(), false, false,
			timer.isCompostApplied(), timer.isWatered(), true);
	}

	static boolean isDeadStateMessage(String message)
	{
		String normalized = message == null ? "" : message.toLowerCase();
		return normalized.contains("has died") || normalized.contains("is dead")
			|| normalized.contains("dead plant");
	}

	static boolean isDiseasedStateMessage(String message)
	{
		String normalized = message == null ? "" : message.toLowerCase();
		return normalized.contains("has become diseased") || normalized.contains("is diseased")
			|| normalized.contains("diseased plant") || normalized.contains("diseased leaves");
	}

	static boolean isCompletedStateMessage(String message)
	{
		String normalized = message == null ? "" : message.toLowerCase();
		return normalized.contains("fully grown") || normalized.contains("ready to harvest")
			|| normalized.contains("ready for harvesting") || normalized.contains("check its health");
	}

	static int[] parseGrowthStage(String message)
	{
		Matcher matcher = GROWTH_STAGE.matcher(message == null ? "" : message);
		if (!matcher.find()) { return null; }
		try
		{
			int current = Integer.parseInt(matcher.group(1));
			int total = Integer.parseInt(matcher.group(2));
			return current >= 1 && total >= current && total >= 2 ? new int[]{current, total} : null;
		}
		catch (NumberFormatException ex) { return null; }
	}

	static boolean isCompostedMessage(String message)
	{
		String normalized = message == null ? "" : message.toLowerCase();
		return normalized.startsWith("you treat the ") && normalized.contains("compost")
			|| normalized.contains("soil has been treated with") && normalized.contains("compost")
			|| normalized.contains("has already been treated with") && normalized.contains("compost")
			|| normalized.contains("has already been fertilised with") && normalized.contains("compost");
	}

	static boolean isWateredMessage(String message)
	{
		String normalized = message == null ? "" : message.toLowerCase();
		return normalized.contains("has been watered") || normalized.contains("soil is watered");
	}

	static boolean isDeadObjectState(String name, String[] actions)
	{
		String normalized = name == null ? "" : name.toLowerCase();
		return normalized.contains("dead") || containsAction(actions, "Clear")
			&& !normalized.contains("stump") && !hasHarvestAction(actions);
	}

	static boolean hasHarvestAction(String[] actions)
	{
		if (actions != null)
		{
			for (String action : actions)
			{
				if ("Harvest".equalsIgnoreCase(action) || isPickedOption(action))
				{
					return true;
				}
			}
		}
		return false;
	}

	static boolean isEmptyPatchState(String name, String[] actions)
	{
		return PatchClassifier.classify(name) != null
			&& !hasHarvestAction(actions) && !isDeadObjectState(name, actions)
			&& !isDiseasedObjectState(name, actions)
			&& CropCatalog.findInAnyText(name) == null;
	}

	static boolean isLiveHarvestTransition(String name, String[] actions)
	{
		return !hasExplicitDeadName(name) && !isDiseasedObjectState(name, actions)
			&& !isEmptyPatchState(name, actions);
	}

	private static final class PendingHarvest
	{
		private final long startedAtMillis = System.currentTimeMillis();
		private final int objectStateId;
		private final boolean picked;

		private PendingHarvest(int objectStateId, boolean picked)
		{
			this.objectStateId = objectStateId;
			this.picked = picked;
		}
	}

	private static boolean hasExplicitDeadName(String name)
	{
		return name != null && name.toLowerCase().contains("dead");
	}

	static boolean isDiseasedObjectState(String name, String[] actions)
	{
		String normalized = name == null ? "" : name.toLowerCase();
		return normalized.contains("diseased") || containsAction(actions, "Cure");
	}

	private static boolean containsAction(String[] actions, String expected)
	{
		if (actions == null)
		{
			return false;
		}
		for (String action : actions)
		{
			if (expected.equalsIgnoreCase(action))
			{
				return true;
			}
		}
		return false;
	}

	private static boolean isWateredObjectName(String name)
	{
		String normalized = name == null ? "" : name.toLowerCase();
		return normalized.contains("watered");
	}

	private static boolean isCompostItem(int itemId)
	{
		return itemId == ItemID.BUCKET_COMPOST || itemId == ItemID.BUCKET_SUPERCOMPOST
			|| itemId == ItemID.BUCKET_ULTRACOMPOST || itemId == ItemID.BOTTOMLESS_COMPOST_BUCKET_FILLED;
	}

	private static boolean isWateringCan(int itemId)
	{
		return itemId == ItemID.WATERING_CAN_1 || itemId == ItemID.WATERING_CAN_2
			|| itemId == ItemID.WATERING_CAN_3 || itemId == ItemID.WATERING_CAN_4
			|| itemId == ItemID.WATERING_CAN_5 || itemId == ItemID.WATERING_CAN_6
			|| itemId == ItemID.WATERING_CAN_7 || itemId == ItemID.WATERING_CAN_8
			|| itemId == ItemID.ZEAH_WATERINGCAN;
	}

	private static String timerKey(WorldPoint location, PatchType patchType)
	{
		return location.getX() + ":" + location.getY() + ":" + location.getPlane() + ":" + patchType.name();
	}

	private boolean isEnabledPatchLocation(WorldPoint location, PatchType patchType)
	{
		return isKnownPatchLocation(location, patchType)
			&& PatchLocationSelection.isEnabled(config, PatchLocationCatalog.name(location));
	}

	private static boolean isKnownPatchLocation(WorldPoint location, PatchType patchType)
	{
		return FarmRunCatalog.hasPatch(PatchLocationCatalog.name(location), patchType);
	}

	private void loadTimer(PatchTimer timer)
	{
		PatchTimer existing = findSamePatch(timer.getPatchLocation(), timer.getPatchType(), SAME_PATCH_DISTANCE);
		if (existing != null)
		{
			if (existing.getPlantedAt().isAfter(timer.getPlantedAt()))
			{
				return;
			}
			timers.remove(existing.key());
		}
		timers.put(timer.key(), timer);
	}

	private PatchTimer findSamePatch(WorldPoint location, PatchType patchType, int maximumDistance)
	{
		PatchTimer nearby = findNearbyTimer(location, patchType, maximumDistance);
		if (nearby != null || !hasSinglePatchPerLocation(patchType))
		{
			return nearby;
		}

		String locationName = PatchLocationCatalog.name(location);
		if (locationName.startsWith("Region "))
		{
			return null;
		}
		for (PatchTimer timer : timers.values())
		{
			if (timer.getPatchType() == patchType && timer.getPatchLocation().getPlane() == location.getPlane()
				&& PatchLocationCatalog.name(timer.getPatchLocation()).equals(locationName))
			{
				return timer;
			}
		}
		return null;
	}

	static boolean hasSinglePatchPerLocation(PatchType patchType)
	{
		switch (patchType)
		{
			case FLOWER:
			case HERB:
			case HOPS:
			case BUSH:
			case TREE:
			case FRUIT_TREE:
			case CACTUS:
			case MUSHROOM:
			case BELLADONNA:
			case CALQUAT:
			case SPIRIT_TREE:
			case CELASTRUS:
			case REDWOOD:
			case HESPORI:
			case CRYSTAL_TREE:
				return true;
			default:
				return false;
		}
	}

	private PatchTimer findNearbyTimer(WorldPoint location, PatchType patchType, int maximumDistance)
	{
		PatchTimer nearest = null;
		int nearestDistance = maximumDistance + 1;
		for (PatchTimer timer : timers.values())
		{
			WorldPoint point = timer.getPatchLocation();
			int distance = Math.max(Math.abs(point.getX() - location.getX()),
				Math.abs(point.getY() - location.getY()));
			if (timer.getPatchType() == patchType && point.getPlane() == location.getPlane()
				&& distance < nearestDistance)
			{
				nearest = timer;
				nearestDistance = distance;
			}
		}
		return nearest;
	}

	private PatchTimer findNearestTimer(WorldPoint location, int maximumDistance)
	{
		PatchTimer nearest = null;
		int nearestDistance = maximumDistance + 1;
		for (PatchTimer timer : timers.values())
		{
			WorldPoint point = timer.getPatchLocation();
			if (point.getPlane() != location.getPlane())
			{
				continue;
			}
			int distance = Math.max(Math.abs(point.getX() - location.getX()),
				Math.abs(point.getY() - location.getY()));
			if (distance < nearestDistance)
			{
				nearest = timer;
				nearestDistance = distance;
			}
		}
		return nearest;
	}

	private static boolean isGameObjectAction(MenuAction action)
	{
		return action == MenuAction.GAME_OBJECT_FIRST_OPTION || action == MenuAction.GAME_OBJECT_SECOND_OPTION
			|| action == MenuAction.GAME_OBJECT_THIRD_OPTION || action == MenuAction.GAME_OBJECT_FOURTH_OPTION
			|| action == MenuAction.GAME_OBJECT_FIFTH_OPTION;
	}

	private static boolean isCompletionOption(String option)
	{
		String normalized = option == null ? "" : option.toLowerCase();
		return normalized.equals("harvest") || normalized.equals("clear");
	}

	static boolean isPickedOption(String option)
	{
		String normalized = option == null ? "" : option.toLowerCase();
		return normalized.startsWith("pick");
	}

	static boolean isPickedHarvest(String option, PatchType patchType)
	{
		return "Harvest".equalsIgnoreCase(option)
			&& (patchType == PatchType.BUSH || patchType == PatchType.CACTUS);
	}

	static boolean actionIsFresh(long started, long now, long timeout)
	{
		return timeout >= 0 && now >= started && now - started >= 0 && now - started <= timeout;
	}

	synchronized void expireTransientActions()
	{
		long now = System.currentTimeMillis();
		pendingCareActions.values().removeIf(action -> !actionIsFresh(action.startedAtMillis, now, ACTION_TIMEOUT_MILLIS));
		pendingHarvests.values().removeIf(action -> !actionIsFresh(action.startedAtMillis, now, ACTION_TIMEOUT_MILLIS));
		pendingPlantings.values().removeIf(action -> !actionIsFresh(action.startedAtMillis, now, ACTION_TIMEOUT_MILLIS));
		if (inspection != null && !actionIsFresh(inspection.startedAtMillis, now, INSPECTION_TIMEOUT_MILLIS))
		{
			inspection = null;
		}
	}

	private static final class CareState
	{
		private final ConfirmedCompost patch;
		private boolean compostApplied;
		private boolean watered;

		private CareState(ConfirmedCompost patch) { this.patch = patch; }
	}

	private static final class PendingCareAction
	{
		private final ConfirmedCompost patch;
		private boolean compostApplied;
		private boolean watered;
		private long startedAtMillis;

		private PendingCareAction(ConfirmedCompost patch) { this.patch = patch; }
	}

	static final class ConfirmedCompost
	{
		final PatchType type;
		final String location;

		ConfirmedCompost(PatchType type, String location)
		{
			this.type = type;
			this.location = location;
		}
	}

	private static final class Inspection
	{
		private final WorldPoint location;
		private final PatchType patchType;
		private final long startedAtMillis;
		private Crop crop;
		private Integer currentStage;
		private Integer totalStages;
		private boolean completed;
		private boolean compostApplied;
		private boolean watered;

		private Inspection(WorldPoint location, PatchType patchType, Crop crop, long startedAtMillis)
		{
			this.location = location;
			this.patchType = patchType;
			this.crop = crop;
			this.startedAtMillis = startedAtMillis;
		}
	}
}
