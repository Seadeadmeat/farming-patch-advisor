package com.farmingpatchadvisor;

import javax.inject.Inject;
import javax.inject.Singleton;
import net.runelite.api.Client;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.gameval.NpcID;
import net.runelite.api.widgets.Widget;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.util.Text;

@Singleton
final class FarmingContractManager
{
	private static final String CONFIG_GROUP = "farming-patch-advisor";
	private static final String CONTRACT_KEY = "farmingContractSeed";
	private static final String NO_CONTRACT = "none";
	private static final String TIME_TRACKING_GROUP = "timetracking";
	private static final String TIME_TRACKING_CONTRACT_KEY = "contract";

	private final Client client;
	private final ConfigManager configManager;
	private volatile FarmingContract contract;
	private volatile String loadedProfile;

	@Inject
	private FarmingContractManager(Client client, ConfigManager configManager)
	{
		this.client = client;
		this.configManager = configManager;
	}

	FarmingContract getContract()
	{
		return hasCurrentProfile() ? contract : null;
	}

	void unload()
	{
		loadedProfile = null;
		contract = null;
	}

	void load(String profile)
	{
		unload();
		if (profile == null)
		{
			return;
		}
		loadedProfile = profile;
		String stored = configManager.getConfiguration(CONFIG_GROUP, profile, CONTRACT_KEY);
		if (NO_CONTRACT.equals(stored))
		{
			contract = null;
			return;
		}
		if (stored != null)
		{
			try
			{
				contract = FarmingContractCatalog.findBySeedItem(Integer.parseInt(stored));
				if (contract != null)
				{
					return;
				}
			}
			catch (NumberFormatException ignored)
			{
				// Fall through to RuneLite's Time Tracking value.
			}
		}

		if (stored != null)
		{
			SavedRecords.preserve(configManager, CONFIG_GROUP, profile, CONTRACT_KEY, stored);
		}
		String timeTracking = configManager.getConfiguration(
			TIME_TRACKING_GROUP, profile, TIME_TRACKING_CONTRACT_KEY);
		if (timeTracking != null)
		{
			try
			{
				contract = FarmingContractCatalog.findByProduceItem(Integer.parseInt(timeTracking));
				if (contract != null)
				{
					persist(contract);
				}
			}
			catch (NumberFormatException ignored)
			{
				contract = null;
			}
		}
	}

	boolean checkJaneDialogue()
	{
		if (!hasCurrentProfile()) { return false; }
		Widget head = client.getWidget(InterfaceID.ChatLeft.HEAD);
		Widget text = client.getWidget(InterfaceID.ChatLeft.TEXT);
		if (head == null || text == null || head.isHidden() || text.isHidden() || text.getText() == null || head.getModelId() != NpcID.FARMING_GUILD_MASTER)
		{
			return false;
		}

		String dialogue = Text.removeTags(text.getText());
		FarmingContract parsed = FarmingContractCatalog.parseAssignment(dialogue);
		if (parsed != null)
		{
			return setContract(parsed);
		}
		return (FarmingContractCatalog.isRewarded(dialogue)
			|| FarmingContractCatalog.isNoContractDialogue(dialogue)) && setContract(null);
	}

	boolean checkGameMessage(String message)
	{
		if (!hasCurrentProfile() || message == null) { return false; }
		String text = Text.removeTags(message);
		return (FarmingContractCatalog.isCancelled(text)
			|| FarmingContractCatalog.isRewarded(text)) && setContract(null);
	}

	private boolean setContract(FarmingContract next)
	{
		if (sameContract(contract, next))
		{
			return false;
		}
		contract = next;
		persist(next);
		return true;
	}

	private boolean hasCurrentProfile()
	{
		String profile = loadedProfile;
		return profile != null && profile.equals(configManager.getRSProfileKey());
	}

	private void persist(FarmingContract value)
	{
		if (!hasCurrentProfile())
		{
			return;
		}
		configManager.setConfiguration(CONFIG_GROUP, loadedProfile, CONTRACT_KEY,
			value == null ? NO_CONTRACT : Integer.toString(value.getCrop().getItemId()));
	}

	private static boolean sameContract(FarmingContract first, FarmingContract second)
	{
		return first == second || (first != null && second != null
			&& first.getCrop().equals(second.getCrop()));
	}
}
