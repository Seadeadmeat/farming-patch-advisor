package com.farmingpatchadvisor;

import java.util.function.Predicate;
import net.runelite.api.Quest;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.VarbitID;

/** A patch a guided run can walk to: a standable tile beside it, and what the player needs to use it. */
enum GuidedPatch
{
	FALADOR_HERB("Falador", PatchType.HERB, 3058, 3310),
	MORYTANIA_HERB("Morytania", PatchType.HERB, 3605, 3528, Quest.PRIEST_IN_PERIL),
	CATHERBY_HERB("Catherby", PatchType.HERB, 2813, 3462),
	ARDOUGNE_HERB("Ardougne", PatchType.HERB, 2670, 3373),
	KOUREND_HERB("Kourend", PatchType.HERB, 1738, 3549),
	TROLL_STRONGHOLD_HERB("Troll Stronghold", PatchType.HERB, 2826, 3693, Quest.MY_ARMS_BIG_ADVENTURE),
	// Reaching the island needs The Great Brain Robbery, but its herb patch also needs the elite diary.
	HARMONY_HERB("Harmony Island", PatchType.HERB, 3789, 2836, "Elite Morytania Diary",
		progress -> progress.isVarbitSet(VarbitID.MORYTANIA_ELITE_REWARD)),
	WEISS_HERB("Weiss", PatchType.HERB, 2848, 3933, Quest.MAKING_FRIENDS_WITH_MY_ARM),
	// The guild opens at 45, but the herb patch is in the intermediate tier.
	FARMING_GUILD_HERB("Farming Guild", PatchType.HERB, 1238, 3725, "65 Farming",
		progress -> progress.farmingLevel() >= 65),
	CIVITAS_HERB("Civitas illa Fortis", PatchType.HERB, 1582, 3093, Quest.CHILDREN_OF_THE_SUN),

	GNOME_STRONGHOLD_FRUIT_TREE("Gnome Stronghold", PatchType.FRUIT_TREE, 2476, 3447),
	// Outside the maze, so the village's quest is not needed.
	TREE_GNOME_VILLAGE_FRUIT_TREE("Tree Gnome Village", PatchType.FRUIT_TREE, 2490, 3181),
	CATHERBY_FRUIT_TREE("Catherby", PatchType.FRUIT_TREE, 2860, 3432),
	// In the advanced tier.
	FARMING_GUILD_FRUIT_TREE("Farming Guild", PatchType.FRUIT_TREE, 1242, 3757, "85 Farming",
		progress -> progress.farmingLevel() >= 85),
	LLETYA_FRUIT_TREE("Lletya", PatchType.FRUIT_TREE, 2347, 3163, Quest.MOURNINGS_END_PART_I),
	BRIMHAVEN_FRUIT_TREE("Brimhaven", PatchType.FRUIT_TREE, 2765, 3214),
	KASTORI_FRUIT_TREE("Kastori", PatchType.FRUIT_TREE, 1350, 3058, Quest.CHILDREN_OF_THE_SUN),

	TAI_BWO_WANNAI_CALQUAT("Tai Bwo Wannai", PatchType.CALQUAT, 2794, 3102),
	KASTORI_CALQUAT("Kastori", PatchType.CALQUAT, 1366, 3034, Quest.CHILDREN_OF_THE_SUN),
	GREAT_CONCH_CALQUAT("Great Conch", PatchType.CALQUAT, 3129, 2407, Quest.TROUBLED_TORTUGANS);

	/** The account state unlocks depend on. Quest state must be read on the client thread. */
	interface PlayerProgress
	{
		boolean isFinished(Quest quest);

		boolean isVarbitSet(int varbit);

		int farmingLevel();
	}

	private final String location;
	private final PatchType patchType;
	private final WorldPoint tile;
	private final String requirement;
	private final Predicate<PlayerProgress> unlocked;

	GuidedPatch(String location, PatchType patchType, int x, int y)
	{
		this(location, patchType, x, y, "", progress -> true);
	}

	GuidedPatch(String location, PatchType patchType, int x, int y, Quest quest)
	{
		this(location, patchType, x, y, quest.getName(), progress -> progress.isFinished(quest));
	}

	GuidedPatch(String location, PatchType patchType, int x, int y, String requirement,
		Predicate<PlayerProgress> unlocked)
	{
		this.location = location;
		this.patchType = patchType;
		this.tile = new WorldPoint(x, y, 0);
		this.requirement = requirement;
		this.unlocked = unlocked;
	}

	static GuidedPatch find(FarmRunPatch patch)
	{
		for (GuidedPatch guided : values())
		{
			if (guided.patchType == patch.getPatchType() && guided.location.equals(patch.getLocation()))
			{
				return guided;
			}
		}
		return null;
	}

	WorldPoint getTile() { return tile; }

	/** What the player still needs before they can use this patch, or an empty string. */
	String missingRequirement(PlayerProgress progress)
	{
		if (!unlocked.test(progress)) { return requirement; }
		int plantingLevel = CropCatalog.crops(patchType).stream().mapToInt(Crop::getLevel).min().orElse(1);
		return progress.farmingLevel() < plantingLevel ? plantingLevel + " Farming" : "";
	}
}
