package com.farmingpatchadvisor;

import com.google.inject.Provides;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicLong;
import java.util.HashSet;
import java.util.Set;
import javax.inject.Inject;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.api.ChatMessageType;
import net.runelite.api.InventoryID;
import net.runelite.api.ItemContainer;
import net.runelite.api.Tile;
import net.runelite.api.widgets.Widget;
import net.runelite.client.callback.ClientThread;
import net.runelite.api.GameObject;
import net.runelite.api.GameState;
import net.runelite.api.ObjectComposition;
import net.runelite.api.ScriptID;
import net.runelite.api.Skill;
import net.runelite.api.events.GameObjectDespawned;
import net.runelite.api.events.GameObjectSpawned;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.ChatMessage;
import net.runelite.api.events.MenuOptionClicked;
import net.runelite.api.events.ItemContainerChanged;
import net.runelite.api.events.ScriptCallbackEvent;
import net.runelite.api.events.ScriptPostFired;
import net.runelite.api.events.WidgetClosed;
import net.runelite.api.events.WidgetLoaded;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.events.ProfileChanged;
import net.runelite.client.events.RuneScapeProfileChanged;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.ui.overlay.OverlayManager;
import net.runelite.client.ui.ClientToolbar;
import net.runelite.client.ui.NavigationButton;

@Slf4j
@PluginDescriptor(
	name = "Farming Patch Advisor",
	description = "Recommends crops and highlights the seeds, saplings, and farming items needed to plant them",
	tags = {"farming", "seed", "patch", "bank", "highlight"}
)
public class FarmingPatchAdvisorPlugin extends Plugin
{
	@Inject
	private Client client;

	@Inject
	private ClientThread clientThread;

	@Inject
	private ConfigManager configManager;

	@Inject
	private CharacterSession session;

	@Inject
	private FarmRunFilterState runFilterState;

	private volatile boolean enabled;
	private final AtomicLong lifecycle = new AtomicLong();
	private boolean sceneRescan;
	private boolean storageRescan;

	@Inject
	private OverlayManager overlayManager;

	@Inject
	private FarmingPatchOverlay patchOverlay;

	@Inject
	private FarmingItemOverlay itemOverlay;

	@Inject
	private PatchTimerOverlay timerOverlay;

	@Inject
	private FarmRunChecklistOverlay checklistOverlay;

	@Inject
	private BankFarmRunOverlay bankFarmRunOverlay;

	@Inject
	private StorageScanReminderOverlay storageScanReminderOverlay;

	@Inject
	private CompostBinOverlay compostBinOverlay;

	@Inject
	private FarmingLoadout farmingLoadout;

	@Inject
	private BankChecklistFilter bankChecklistFilter;

	@Inject
	private PatchTimerManager timerManager;

	@Inject
	private CompostBinManager compostBinManager;

	@Inject
	private ClientToolbar clientToolbar;

	@Inject
	private FarmingPatchPanel patchPanel;

	@Inject
	private FarmingPatchAdvisorConfig config;

	@Inject
	private FarmingContractManager contractManager;

	@Inject
	private GuidedFarmRun guidedRun;

	private NavigationButton navigationButton;

	private final Set<GameObject> patchObjects = new HashSet<>();
	private volatile Set<GameObject> patchObjectView = Collections.emptySet();

	@Override
	protected void startUp()
	{
		enabled = true;
		long epoch = lifecycle.incrementAndGet();
		clientThread.invoke(() ->
		{
			if (!enabled || lifecycle.get() != epoch) { return; }
			bankChecklistFilter.removeButton();
			clearCharacterData();
			bankChecklistFilter.enable();
			if (ensureCharacter())
			{
				bankChecklistFilter.addButton();
			}
		});
		overlayManager.add(patchOverlay);
		overlayManager.add(itemOverlay);
		overlayManager.add(timerOverlay);
		overlayManager.add(checklistOverlay);
		overlayManager.add(bankFarmRunOverlay);
		overlayManager.add(storageScanReminderOverlay);
		overlayManager.add(compostBinOverlay);
		patchPanel.start();
		navigationButton = NavigationButton.builder()
			.tooltip("Farming Patch Advisor")
			.icon(createNavigationIcon())
			.priority(8)
			.panel(patchPanel)
			.build();
		clientToolbar.addNavigation(navigationButton);
		log.debug("Farming Patch Advisor started");
	}

	@Override
	protected void shutDown()
	{
		enabled = false;
		long epoch = lifecycle.incrementAndGet();
		session.replace(null);
		overlayManager.remove(patchOverlay);
		overlayManager.remove(itemOverlay);
		overlayManager.remove(timerOverlay);
		overlayManager.remove(checklistOverlay);
		overlayManager.remove(bankFarmRunOverlay);
		overlayManager.remove(storageScanReminderOverlay);
		overlayManager.remove(compostBinOverlay);
		if (navigationButton != null)
		{
			clientToolbar.removeNavigation(navigationButton);
			navigationButton = null;
		}
		patchPanel.stop();
		clientThread.invoke(() ->
		{
			if (lifecycle.get() != epoch) { return; }
			bankChecklistFilter.removeButton();
			clearCharacterData();
		});
		log.debug("Farming Patch Advisor stopped");
	}

	@Subscribe
	public void onGameObjectSpawned(GameObjectSpawned event)
	{
		if (!enabled) { return; }
		GameObject object = event.getGameObject();
		if (getRecognizedPatchType(object) != null && patchObjects.add(object))
		{
			patchObjectView = Set.copyOf(patchObjects);
		}
		if (client.getGameState() == GameState.LOGGED_IN && session.accepts(session.current(), configManager.getRSProfileKey()))
		{
			timerManager.onPatchObjectSpawned(object);
		}
		compostBinManager.onGameObjectSpawned(object);
	}

	@Subscribe
	public void onGameObjectDespawned(GameObjectDespawned event)
	{
		if (!enabled) { return; }
		if (patchObjects.remove(event.getGameObject()))
		{
			patchObjectView = Set.copyOf(patchObjects);
		}
		compostBinManager.onGameObjectDespawned(event.getGameObject());
	}

	@Subscribe
	public void onGameStateChanged(GameStateChanged event)
	{
		if (!enabled) { return; }
		GameState state = event.getGameState();
		farmingLoadout.invalidate();
		if (state == GameState.LOGIN_SCREEN || state == GameState.LOGIN_SCREEN_AUTHENTICATOR)
		{
			clearCharacterData();
			bankChecklistFilter.onBankClosed();
		}
		else if (state == GameState.LOADING || state == GameState.HOPPING)
		{
			clearScene();
			timerManager.clearTransientActions();
			bankChecklistFilter.onBankClosed();
			// A hop/region load is not a new character. Keep persisted timers/storage.
		}
		else if (state == GameState.LOGGED_IN)
		{
			ensureCharacter();
		}
	}

	@Subscribe
	public void onMenuOptionClicked(MenuOptionClicked event)
	{
		if (ensureCharacter()) { timerManager.onMenuOptionClicked(event); }
	}

	@Subscribe
	public void onChatMessage(ChatMessage event)
	{
		if (!ensureCharacter()) { return; }
		timerManager.onChatMessage(event);
		if (event.getType() == ChatMessageType.GAMEMESSAGE || event.getType() == ChatMessageType.SPAM)
		{
			contractManager.checkGameMessage(event.getMessage());
		}
	}

	@Subscribe
	public void onGameTick(GameTick event)
	{
		long benchmarkStart = BenchmarkProbe.begin();
		boolean failed = false;
		try
		{
			if (benchmarkStart != 0) { BenchmarkProbe.fps(benchmarkStart, client.getFPS()); }
			onGameTickMeasured(event);
		}
		catch (RuntimeException | Error ex)
		{
			failed = true;
			throw ex;
		}
		finally
		{
			BenchmarkProbe.end(BenchmarkProbe.Metric.GAME_TICK, benchmarkStart, failed);
		}
	}

	private void onGameTickMeasured(GameTick event)
	{
		if (!ensureCharacter()) { return; }
		if (sceneRescan)
		{
			sceneRescan = false;
			rescanScene();
		}
		if (storageRescan)
		{
			storageRescan = false;
			captureStorage(InventoryID.INVENTORY);
			captureStorage(InventoryID.EQUIPMENT);
			if (isVisible(InterfaceID.Bankmain.UNIVERSE)) { captureStorage(InventoryID.BANK); }
			if (isVisible(InterfaceID.SeedVault.UNIVERSE)) { captureStorage(InventoryID.SEED_VAULT); }
		}
		timerManager.expireTransientActions();
		contractManager.checkJaneDialogue();
		compostBinManager.observeCurrentLocation();
		for (GameObject object : patchObjectView)
		{
			timerManager.onPatchObjectSpawned(object);
		}
		guidedRun.onGameTick();
	}

	@Subscribe
	public void onProfileChanged(ProfileChanged event)
	{
		queueProfileRefresh(true);
	}

	@Subscribe
	public void onRuneScapeProfileChanged(RuneScapeProfileChanged event)
	{
		queueProfileRefresh(false);
	}

	private void queueProfileRefresh(boolean force)
	{
		long epoch = lifecycle.get();
		clientThread.invoke(() ->
		{
			if (!enabled || lifecycle.get() != epoch) { return; }
			if (force) { clearCharacterData(); }
			ensureCharacter();
			patchPanel.requestRebuild();
		});
	}

	private boolean ensureCharacter()
	{
		if (!enabled || client.getGameState() != GameState.LOGGED_IN) { return false; }
		String profile = configManager.getRSProfileKey();
		if (profile == null)
		{
			if (!session.matches(null)) { clearCharacterData(); }
			return false;
		}
		if (!session.matches(profile))
		{
			clearCharacterData();
			// All profile reads and writes are bound to this explicit key.
			timerManager.load(profile);
			contractManager.load(profile);
			compostBinManager.load(profile);
			session.replace(profile);
			sceneRescan = true;
			storageRescan = true;
			patchPanel.requestRebuild();
		}
		return session.accepts(session.current(), configManager.getRSProfileKey());
	}

	private void clearScene()
	{
		patchObjects.clear();
		patchObjectView = Collections.emptySet();
		patchOverlay.clearLayout();
		compostBinManager.clearObjects();
	}

	private void clearCharacterData()
	{
		session.replace(null);
		guidedRun.stop();
		bankChecklistFilter.resetForCharacter();
		clearScene();
		farmingLoadout.clearStorageSnapshots();
		timerManager.unload();
		contractManager.unload();
		compostBinManager.unload();
		runFilterState.setSelected(FarmRunFilter.ALL);
		sceneRescan = false;
		storageRescan = false;
		patchPanel.requestRebuild();
	}

	// Once per session, recover already-visible objects when enabled mid-region.
	private void rescanScene()
	{
		if (client.getScene() == null) { return; }
		Tile[][][] tiles = client.getScene().getTiles();
		if (tiles == null) { return; }
		for (Tile[][] plane : tiles)
		{
			if (plane == null) { continue; }
			for (Tile[] row : plane)
			{
				if (row == null) { continue; }
				for (Tile tile : row)
				{
					if (tile == null || tile.getGameObjects() == null) { continue; }
					for (GameObject object : tile.getGameObjects())
					{
						if (object == null) { continue; }
						if (getRecognizedPatchType(object) != null) { patchObjects.add(object); }
						compostBinManager.onGameObjectSpawned(object);
					}
				}
			}
		}
		patchObjectView = Set.copyOf(patchObjects);
	}

	private boolean isVisible(int widgetId)
	{
		Widget widget = client.getWidget(widgetId);
		return widget != null && !widget.isHidden();
	}

	private void captureStorage(InventoryID id)
	{
		ItemContainer container = client.getItemContainer(id);
		if (container != null) { farmingLoadout.captureContainer(id.getId(), container.getItems()); }
	}

	@Subscribe
	public void onItemContainerChanged(ItemContainerChanged event)
	{
		long benchmarkStart = BenchmarkProbe.begin();
		boolean failed = false;
		try
		{
			onItemContainerChangedMeasured(event);
		}
		catch (RuntimeException | Error ex)
		{
			failed = true;
			throw ex;
		}
		finally
		{
			BenchmarkProbe.end(BenchmarkProbe.Metric.INVENTORY_UPDATE, benchmarkStart, failed);
		}
	}

	private void onItemContainerChangedMeasured(ItemContainerChanged event)
	{
		if (ensureCharacter()) { farmingLoadout.onItemContainerChanged(event); }
	}

	@Subscribe
	public void onConfigChanged(ConfigChanged event)
	{
		if ("farming-patch-advisor".equals(event.getGroup())
			&& !"showChecklistOverlay".equals(event.getKey()))
		{
			farmingLoadout.invalidate();
			timerManager.invalidateView();
			patchPanel.requestRebuild();
		}
	}

	@Subscribe
	public void onWidgetLoaded(WidgetLoaded event)
	{
		if (!ensureCharacter()) { return; }
		if (event.getGroupId() == InterfaceID.BANKMAIN)
		{
			captureStorage(InventoryID.BANK);
			bankChecklistFilter.addButton();
		}
		else if (event.getGroupId() == InterfaceID.SEED_VAULT)
		{
			captureStorage(InventoryID.SEED_VAULT);
		}
	}

	@Subscribe
	public void onWidgetClosed(WidgetClosed event)
	{
		if (event.getGroupId() == InterfaceID.BANKMAIN)
		{
			bankChecklistFilter.onBankClosed();
		}
	}

	@Subscribe(priority = -200)
	public void onScriptCallbackEvent(ScriptCallbackEvent event)
	{
		if (enabled && session.accepts(session.current(), configManager.getRSProfileKey()) && "bankSearchFilter".equals(event.getEventName()))
		{
			bankChecklistFilter.filterBankItem();
		}
	}

	@Subscribe
	public void onScriptPostFired(ScriptPostFired event)
	{
		if (!enabled) { return; }
		if (event.getScriptId() == ScriptID.BANKMAIN_SIZE_CHECK
			|| event.getScriptId() == ScriptID.BANKMAIN_FINISHBUILDING
			|| event.getScriptId() == ScriptID.BANKMAIN_POPUP_TAB_DRAW)
		{
			bankChecklistFilter.addButton();
			bankChecklistFilter.repositionButton();
		}
	}

	Set<GameObject> getPatchObjects()
	{
		return patchObjectView;
	}

	PatchType getPatchType(GameObject object)
	{
		PatchType patchType = getRecognizedPatchType(object);
		return patchType != null && PatchLocationSelection.isEnabled(config,
			PatchLocationCatalog.name(object.getWorldLocation())) ? patchType : null;
	}

	private PatchType getRecognizedPatchType(GameObject object)
	{
		if (!PatchClassifier.isFarmRunPatchObject(object.getId()))
		{
			return null;
		}
		ObjectComposition composition = client.getObjectDefinition(object.getId());
		if (composition != null && composition.getImpostorIds() != null)
		{
			composition = composition.getImpostor();
		}
		String name = composition == null ? "" : composition.getName();
		// Decorative fields and crop scenery can share names with real Farming crops, but
		// only an actual player-usable Farming patch exposes the Guide action.
		if (!PatchClassifier.hasAction(composition, "Guide")
			&& !PatchClassifier.isSpecialHerbPatchObject(object.getId()))
		{
			return null;
		}
		// Growing objects often use the crop name (for example "Strawberry plant") instead
		// of the empty patch name. Classify that live name before consulting a nearby timer,
		// otherwise an adjacent one-tile patch can inherit the allotment timer after planting.
		PatchType patchType = PatchClassifier.classifyGrowing(object.getId(), name);
		boolean farmingState = PatchClassifier.hasAction(composition, "Inspect");
		if (patchType == null && farmingState)
		{
			// Only inherit a timer from the same patch footprint. The herb and flower
			// patches at standard farming sites are close enough that a wider lookup
			// can classify the flower patch as herb when its live object has a generic
			// name such as "Farming patch".
			PatchTimer timer = timerManager.findTimer(object.getWorldLocation(), 1);
			patchType = timer == null ? null : timer.getPatchType();
		}
		String location = PatchLocationCatalog.name(object.getWorldLocation());
		return patchType != null && FarmRunCatalog.hasPatch(location, patchType) ? patchType : null;
	}

	Crop getPatchCrop(GameObject object, PatchType patchType)
	{
		if (patchType == null)
		{
			return null;
		}
		ObjectComposition composition = client.getObjectDefinition(object.getId());
		if (composition != null && composition.getImpostorIds() != null)
		{
			composition = composition.getImpostor();
		}
		return composition == null ? null : CropCatalog.findInText(composition.getName(), patchType);
	}

	int getFarmingLevel()
	{
		return client.getGameState() == GameState.LOGGED_IN
			? client.getRealSkillLevel(Skill.FARMING)
			: 1;
	}

	WorldPoint getPatchAnchor(PatchType patchType, WorldPoint clicked)
	{
		GameObject seed = null;
		List<GameObject> eligible = new ArrayList<>();
		int nearest = Integer.MAX_VALUE;
		for (GameObject object : patchObjects)
		{
			if (getPatchType(object) != patchType || object.getPlane() != clicked.getPlane())
			{
				continue;
			}
			eligible.add(object);
			WorldPoint point = object.getWorldLocation();
			int distance = Math.max(Math.abs(point.getX() - clicked.getX()), Math.abs(point.getY() - clicked.getY()));
			if (distance < nearest)
			{
				nearest = distance;
				seed = object;
			}
		}
		if (seed == null || nearest > 4)
		{
			return clicked;
		}

		Set<GameObject> connected = new HashSet<>();
		ArrayDeque<GameObject> queue = new ArrayDeque<>();
		connected.add(seed);
		queue.add(seed);
		while (!queue.isEmpty())
		{
			GameObject current = queue.removeFirst();
			WorldPoint currentPoint = current.getWorldLocation();
			for (GameObject candidate : eligible)
			{
				if (connected.contains(candidate)
					|| candidate.getWorldView() != current.getWorldView() || candidate.getPlane() != current.getPlane())
				{
					continue;
				}
				WorldPoint candidatePoint = candidate.getWorldLocation();
				if (Math.abs(currentPoint.getX() - candidatePoint.getX()) <= 1
					&& Math.abs(currentPoint.getY() - candidatePoint.getY()) <= 1)
				{
					connected.add(candidate);
					queue.addLast(candidate);
				}
			}
		}

		int x = connected.stream().mapToInt(object -> object.getWorldLocation().getX()).min().orElse(clicked.getX());
		int y = connected.stream().mapToInt(object -> object.getWorldLocation().getY()).min().orElse(clicked.getY());
		return new WorldPoint(x, y, clicked.getPlane());
	}

	@Provides
	FarmingPatchAdvisorConfig provideConfig(ConfigManager configManager)
	{
		return configManager.getConfig(FarmingPatchAdvisorConfig.class);
	}

	private static BufferedImage createNavigationIcon()
	{
		BufferedImage image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
		Graphics2D graphics = image.createGraphics();
		graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		graphics.setColor(new Color(74, 45, 24));
		graphics.setStroke(new BasicStroke(2f));
		graphics.drawLine(8, 14, 8, 7);
		graphics.setColor(new Color(60, 190, 80));
		graphics.fillOval(2, 2, 7, 7);
		graphics.fillOval(7, 1, 7, 7);
		graphics.dispose();
		return image;
	}
}
