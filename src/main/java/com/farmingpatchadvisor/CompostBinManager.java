package com.farmingpatchadvisor;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.inject.Inject;
import javax.inject.Singleton;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.api.GameObject;
import net.runelite.api.GameState;
import net.runelite.api.ObjectComposition;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.config.ConfigManager;

@Slf4j
@Singleton
final class CompostBinManager
{
	private static final String CONFIG_GROUP = "farming-patch-advisor";
	private static final String CONFIG_KEY = "compostBinStates";
	private static final Duration COMPOST_STAGE = Duration.ofMinutes(40);
	private final Client client;
	private final ConfigManager configManager;
	private final FarmingPatchAdvisorConfig config;
	private volatile long revision;
	private String loadedProfile;

	long revision() { return revision; }

	private final Map<CompostBinLocation, CompostBinState> states = new EnumMap<>(CompostBinLocation.class);
	private final Set<GameObject> objects = new HashSet<>();
	private Collection<GameObject> objectView = Collections.emptyList();

	@Inject
	private CompostBinManager(Client client, ConfigManager configManager, FarmingPatchAdvisorConfig config)
	{
		this.client = client;
		this.configManager = configManager;
		this.config = config;
	}

	synchronized void load(String profile)
	{
		revision++;
		states.clear();
		loadedProfile = profile;
		if (profile == null)
		{
			return;
		}
		String stored = configManager.getConfiguration(CONFIG_GROUP, profile, CONFIG_KEY);
		if (stored == null || stored.isEmpty())
		{
			return;
		}
		SavedRecords.Result<CompostBinState> decoded = SavedRecords.decode(stored, FarmingSaveCodec::compost);
		if (decoded.rejected > 0)
		{
			SavedRecords.preserve(configManager, CONFIG_GROUP, profile, CONFIG_KEY, stored);
			log.debug("Ignored {} malformed compost records; original retained for recovery", decoded.rejected);
		}
		for (CompostBinState state : decoded.valid)
		{
			CompostBinState previous = states.get(state.getLocation());
			if (previous == null || !state.getObservedAt().isBefore(previous.getObservedAt()))
			{
				states.put(state.getLocation(), state);
			}
		}
	}

	synchronized void unload()
	{
		loadedProfile = null;
		revision++;
		states.clear();
		objects.clear();
		objectView = Collections.emptyList();
	}

	synchronized void clearObjects()
	{
		objects.clear();
		objectView = Collections.emptyList();
	}

	synchronized void onGameObjectSpawned(GameObject object)
	{
		if (isCompostBinObject(object))
		{
			if (objects.add(object)) { objectView = List.copyOf(objects); }
		}
	}

	synchronized void onGameObjectDespawned(GameObject object)
	{
		if (objects.remove(object)) { objectView = List.copyOf(objects); }
	}

	synchronized Collection<GameObject> getObjects()
	{
		return objectView;
	}

	synchronized CompostBinState getState(CompostBinLocation location)
	{
		return hasCurrentProfile() ? states.get(location) : null;
	}

	synchronized List<CompostBinLocation> enabledLocations()
	{
		List<CompostBinLocation> enabled = new ArrayList<>();
		if (!config.enableCompostBins())
		{
			return enabled;
		}
		for (CompostBinLocation location : CompostBinLocation.route())
		{
			if (location.isEnabled(config))
			{
				enabled.add(location);
			}
		}
		return enabled;
	}

	synchronized void observeCurrentLocation()
	{
		if (!hasCurrentProfile() || !config.enableCompostBins() || client.getGameState() != GameState.LOGGED_IN
			|| client.getLocalPlayer() == null)
		{
			return;
		}
		WorldPoint player = client.getLocalPlayer().getWorldLocation();
		CompostBinLocation location = CompostBinLocation.at(player);
		if (location == null || !location.isEnabled(config)
			|| objects.stream().noneMatch(object -> location.contains(object.getWorldLocation())))
		{
			return;
		}
		int value = client.getVarbitValue(location.getVarbitId());
		CompostBinCodec.Decoded decoded = CompostBinCodec.decode(value, location.isBig());
		if (decoded.getPhase() == CompostBinPhase.UNKNOWN)
		{
			return;
		}
		Instant now = Instant.now();
		CompostBinState previous = states.get(location);
		Instant observedAt = now;
		Instant readyAt = readyAt(decoded, now);
		if (keepPreviousEstimate(previous, decoded, now))
		{
			observedAt = previous.getObservedAt();
			readyAt = previous.getReadyAt();
		}
		CompostBinState updated = new CompostBinState(location, decoded.getProduct(), decoded.getPhase(),
			decoded.getAmount(), decoded.getStage(), observedAt, readyAt);
		if (!equivalent(previous, updated))
		{
			states.put(location, updated);
			save();
		}
	}

	synchronized void clear()
	{
		if (!hasCurrentProfile()) { return; }
		states.clear();
		save();
	}

	synchronized void reset(CompostBinLocation location)
	{
		if (!hasCurrentProfile()) { return; }
		states.remove(location);
		save();
	}

	synchronized CompostSupplyPlan supplyPlan()
	{
		int ingredients = 0;
		int ash = 0;
		int potions = 0;
		int buckets = 0;
		CompostTarget target = config.compostTarget();
		for (CompostBinLocation location : enabledLocations())
		{
			CompostBinState state = getState(location);
			if (state == null || state.getPhase() == CompostBinPhase.EMPTY)
			{
				ingredients += location.getCapacity();
			}
			else if (state.getPhase() == CompostBinPhase.FILLING)
			{
				ingredients += Math.max(0, location.getCapacity() - state.getAmount());
			}
			if (target == CompostTarget.ULTRACOMPOST
				&& (state == null || state.getProduct() != CompostProduct.ULTRACOMPOST))
			{
				ash += location.isBig() ? 50 : 25;
			}
			if (target != CompostTarget.COMPOST && state != null
				&& state.getProduct() == CompostProduct.COMPOST
				&& state.getPhase() != CompostBinPhase.EMPTY && state.getPhase() != CompostBinPhase.FILLING)
			{
				potions++;
			}
			buckets = Math.max(buckets, location.getCapacity());
		}
		return new CompostSupplyPlan(ingredients, ash, potions, buckets);
	}

	String nextAction(CompostBinLocation location, CompostBinState state)
	{
		CompostTarget target = config.compostTarget();
		if (state == null)
		{
			return "Visit to inspect";
		}
		switch (state.getPhase())
		{
			case EMPTY:
				return "Add " + target.getIngredientName() + " 0/" + location.getCapacity();
			case FILLING:
				return state.getAmount() >= location.getCapacity() ? "Close lid"
					: "Add " + target.getIngredientName();
			case PROCESSING:
				return state.isReady(Instant.now()) ? "Open lid" : target == CompostTarget.ULTRACOMPOST
					? "Next: Add volcanic ash x" + (location.isBig() ? 50 : 25) : "Wait for compost";
			case READY:
			case COLLECTING:
				if (target != CompostTarget.COMPOST && state.getProduct() == CompostProduct.COMPOST)
				{
					return "Add compost potion";
				}
				if (target == CompostTarget.ULTRACOMPOST && state.getProduct() == CompostProduct.SUPERCOMPOST)
				{
					return "Add volcanic ash x" + (location.isBig() ? 50 : 25);
				}
				return "Collect with buckets";
			default:
				return "Inspect bin";
		}
	}

	static String remaining(CompostBinState state, Instant now)
	{
		if (state == null || state.getReadyAt() == null)
		{
			return null;
		}
		if (!now.isBefore(state.getReadyAt()))
		{
			return "READY";
		}
		return PatchTimerOverlay.formatRemaining(Duration.between(now, state.getReadyAt()));
	}

	private boolean isCompostBinObject(GameObject object)
	{
		CompostBinLocation location = CompostBinLocation.at(object.getWorldLocation());
		if (location == null)
		{
			return false;
		}
		ObjectComposition composition = client.getObjectDefinition(object.getId());
		if (composition != null && composition.getImpostorIds() != null)
		{
			composition = composition.getImpostor();
		}
		return composition != null && isCompostBinName(composition.getName());
	}

	static boolean isCompostBinName(String name)
	{
		return name != null && name.toLowerCase().contains("compost bin");
	}

	private static Instant readyAt(CompostBinCodec.Decoded decoded, Instant now)
	{
		if (decoded.getPhase() == CompostBinPhase.READY || decoded.getPhase() == CompostBinPhase.COLLECTING)
		{
			return now;
		}
		if (decoded.getPhase() != CompostBinPhase.PROCESSING || decoded.getStage() < 0)
		{
			return null;
		}
		int stagesRemaining = Math.max(0, 2 - decoded.getStage());
		return now.plus(COMPOST_STAGE.multipliedBy(stagesRemaining));
	}

	// The live game state wins over an elapsed estimate when a bin is still processing.
	static boolean keepPreviousEstimate(CompostBinState previous, CompostBinCodec.Decoded decoded, Instant now)
	{
		return sameState(previous, decoded) && (decoded.getPhase() != CompostBinPhase.PROCESSING
			|| previous.getReadyAt() != null && now.isBefore(previous.getReadyAt()));
	}

	private static boolean sameState(CompostBinState previous, CompostBinCodec.Decoded decoded)
	{
		return previous != null && previous.getProduct() == decoded.getProduct()
			&& previous.getPhase() == decoded.getPhase() && previous.getAmount() == decoded.getAmount()
			&& previous.getStage() == decoded.getStage();
	}

	private static boolean equivalent(CompostBinState first, CompostBinState second)
	{
		return first != null && first.getProduct() == second.getProduct()
			&& first.getPhase() == second.getPhase() && first.getAmount() == second.getAmount()
			&& first.getStage() == second.getStage()
			&& java.util.Objects.equals(first.getReadyAt(), second.getReadyAt());
	}

	private boolean hasCurrentProfile()
	{
		return loadedProfile != null && loadedProfile.equals(configManager.getRSProfileKey());
	}

	private void save()
	{
		revision++;
		if (!hasCurrentProfile())
		{
			return;
		}
		StringBuilder value = new StringBuilder();
		for (CompostBinState state : states.values())
		{
			if (value.length() > 0) value.append(';');
			value.append(FarmingSaveCodec.compostRecord(state));
		}
		configManager.setConfiguration(CONFIG_GROUP, loadedProfile, CONFIG_KEY, value.toString());
	}
}
