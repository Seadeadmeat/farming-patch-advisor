package com.farmingpatchadvisor;

import java.util.function.Predicate;
import net.runelite.api.Quest;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.VarbitID;

/** A patch a guided run can walk to: a standable tile beside it, and what the player needs to use it. */
enum GuidedPatch
{
	// Tiles for grouped patches sit between them.
	FALADOR_ALLOTMENT("Falador", PatchType.ALLOTMENT, 3055, 3309),
	FALADOR_FLOWER("Falador", PatchType.FLOWER, 3053, 3307),
	FALADOR_HERB("Falador", PatchType.HERB, 3058, 3310),
	MORYTANIA_ALLOTMENT("Morytania", PatchType.ALLOTMENT, 3601, 3524, Quest.PRIEST_IN_PERIL),
	MORYTANIA_FLOWER("Morytania", PatchType.FLOWER, 3600, 3525, Quest.PRIEST_IN_PERIL),
	MORYTANIA_HERB("Morytania", PatchType.HERB, 3605, 3528, Quest.PRIEST_IN_PERIL),
	CATHERBY_ALLOTMENT("Catherby", PatchType.ALLOTMENT, 2806, 3463),
	CATHERBY_FLOWER("Catherby", PatchType.FLOWER, 2808, 3463),
	CATHERBY_HERB("Catherby", PatchType.HERB, 2813, 3462),
	ARDOUGNE_ALLOTMENT("Ardougne", PatchType.ALLOTMENT, 2663, 3374),
	ARDOUGNE_FLOWER("Ardougne", PatchType.FLOWER, 2665, 3374),
	ARDOUGNE_HERB("Ardougne", PatchType.HERB, 2670, 3373),
	KOUREND_ALLOTMENT("Kourend", PatchType.ALLOTMENT, 1732, 3556),
	KOUREND_FLOWER("Kourend", PatchType.FLOWER, 1733, 3554),
	KOUREND_HERB("Kourend", PatchType.HERB, 1738, 3549),
	TROLL_STRONGHOLD_HERB("Troll Stronghold", PatchType.HERB, 2826, 3693, Quest.MY_ARMS_BIG_ADVENTURE),
	HARMONY_ALLOTMENT("Harmony Island", PatchType.ALLOTMENT, 3793, 2835, Quest.THE_GREAT_BRAIN_ROBBERY),
	// Reaching the island needs The Great Brain Robbery, but its herb patch also needs the elite diary.
	HARMONY_HERB("Harmony Island", PatchType.HERB, 3789, 2836, "Elite Morytania Diary",
		progress -> progress.isVarbitSet(VarbitID.MORYTANIA_ELITE_REWARD)),
	WEISS_HERB("Weiss", PatchType.HERB, 2848, 3933, Quest.MAKING_FRIENDS_WITH_MY_ARM),
	CIVITAS_ALLOTMENT("Civitas illa Fortis", PatchType.ALLOTMENT, 1584, 3097, Quest.CHILDREN_OF_THE_SUN),
	CIVITAS_FLOWER("Civitas illa Fortis", PatchType.FLOWER, 1584, 3098, Quest.CHILDREN_OF_THE_SUN),
	CIVITAS_HERB("Civitas illa Fortis", PatchType.HERB, 1582, 3093, Quest.CHILDREN_OF_THE_SUN),
	PRIFDDINAS_ALLOTMENT("Prifddinas", PatchType.ALLOTMENT, 3288, 6099, Quest.SONG_OF_THE_ELVES),
	PRIFDDINAS_FLOWER("Prifddinas", PatchType.FLOWER, 3291, 6099, Quest.SONG_OF_THE_ELVES),
	PRIFDDINAS_CRYSTAL_TREE("Prifddinas", PatchType.CRYSTAL_TREE, 3290, 6119, Quest.SONG_OF_THE_ELVES),

	// The guild opens at 45. Its west wing needs 65 and its north wing 85.
	FARMING_GUILD_ALLOTMENT("Farming Guild", PatchType.ALLOTMENT, 1266, 3730, 45),
	FARMING_GUILD_FLOWER("Farming Guild", PatchType.FLOWER, 1259, 3725, 45),
	FARMING_GUILD_BUSH("Farming Guild", PatchType.BUSH, 1259, 3733, 45),
	FARMING_GUILD_CACTUS("Farming Guild", PatchType.CACTUS, 1264, 3746, 45),
	FARMING_GUILD_HERB("Farming Guild", PatchType.HERB, 1238, 3725, 65),
	FARMING_GUILD_TREE("Farming Guild", PatchType.TREE, 1230, 3736, 65),
	FARMING_GUILD_ANIMA("Farming Guild", PatchType.ANIMA, 1230, 3722, 65),
	FARMING_GUILD_HESPORI("Farming Guild", PatchType.HESPORI, 1245, 10087, 65),
	FARMING_GUILD_FRUIT_TREE("Farming Guild", PatchType.FRUIT_TREE, 1242, 3757, 85),
	FARMING_GUILD_CELASTRUS("Farming Guild", PatchType.CELASTRUS, 1244, 3748, 85),
	FARMING_GUILD_REDWOOD("Farming Guild", PatchType.REDWOOD, 1229, 3750, 85),
	FARMING_GUILD_SPIRIT_TREE("Farming Guild", PatchType.SPIRIT_TREE, 1251, 3750, 85),

	LUMBRIDGE_TREE("Lumbridge", PatchType.TREE, 3191, 3231),
	VARROCK_TREE("Varrock", PatchType.TREE, 3227, 3459),
	GNOME_STRONGHOLD_TREE("Gnome Stronghold", PatchType.TREE, 2434, 3415),
	FALADOR_TREE("Falador", PatchType.TREE, 3002, 3373),
	TAVERLEY_TREE("Taverley", PatchType.TREE, 2934, 3438),
	AUBURNVALE_TREE("Auburnvale", PatchType.TREE, 1364, 3321, Quest.CHILDREN_OF_THE_SUN),

	GNOME_STRONGHOLD_FRUIT_TREE("Gnome Stronghold", PatchType.FRUIT_TREE, 2476, 3447),
	// Outside the maze, so the village's quest is not needed.
	TREE_GNOME_VILLAGE_FRUIT_TREE("Tree Gnome Village", PatchType.FRUIT_TREE, 2490, 3181),
	CATHERBY_FRUIT_TREE("Catherby", PatchType.FRUIT_TREE, 2860, 3432),
	LLETYA_FRUIT_TREE("Lletya", PatchType.FRUIT_TREE, 2347, 3163, Quest.MOURNINGS_END_PART_I),
	BRIMHAVEN_FRUIT_TREE("Brimhaven", PatchType.FRUIT_TREE, 2765, 3214),
	KASTORI_FRUIT_TREE("Kastori", PatchType.FRUIT_TREE, 1350, 3058, Quest.CHILDREN_OF_THE_SUN),
	TAI_BWO_WANNAI_CALQUAT("Tai Bwo Wannai", PatchType.CALQUAT, 2794, 3102),
	KASTORI_CALQUAT("Kastori", PatchType.CALQUAT, 1366, 3034, Quest.CHILDREN_OF_THE_SUN),
	GREAT_CONCH_CALQUAT("Great Conch", PatchType.CALQUAT, 3129, 2407, Quest.TROUBLED_TORTUGANS),

	FOSSIL_ISLAND_HARDWOOD("Fossil Island", PatchType.HARDWOOD_TREE, 3708, 3835, Quest.BONE_VOYAGE),
	AVIUM_SAVANNAH_HARDWOOD("Avium Savannah", PatchType.HARDWOOD_TREE, 1685, 2972,
		Quest.THE_RIBBITING_TALE_OF_A_LILY_PAD_LABOUR_DISPUTE),
	ANGLERS_RETREAT_HARDWOOD("Anglers' Retreat", PatchType.HARDWOOD_TREE, 2469, 2703, "51 Sailing",
		progress -> progress.sailingLevel() >= 51),

	YANILLE_HOPS("Yanille", PatchType.HOPS, 2573, 3104),
	SEERS_VILLAGE_HOPS("Seers' Village", PatchType.HOPS, 2663, 3525),
	LUMBRIDGE_HOPS("Lumbridge", PatchType.HOPS, 3226, 3315),
	ENTRANA_HOPS("Entrana", PatchType.HOPS, 2808, 3336),
	ALDARIN_HOPS("Aldarin", PatchType.HOPS, 1362, 2938, Quest.CHILDREN_OF_THE_SUN),

	CHAMPIONS_GUILD_BUSH("Champions' Guild", PatchType.BUSH, 3180, 3357),
	RIMMINGTON_BUSH("Rimmington", PatchType.BUSH, 2939, 3221),
	ARDOUGNE_BUSH("Ardougne", PatchType.BUSH, 2616, 3225),
	ETCETERIA_BUSH("Etceteria", PatchType.BUSH, 2590, 3863, Quest.THE_FREMENNIK_TRIALS),
	AL_KHARID_CACTUS("Al Kharid", PatchType.CACTUS, 3315, 3201),

	// Shortest Path has no dive from the rowboat, so the way there is drawn in two parts.
	SEAWEED("Seaweed", PatchType.SEAWEED, new WorldPoint(3733, 10270, 1), new WorldPoint(3764, 3899, 0),
		Quest.BONE_VOYAGE),
	MORYTANIA_MUSHROOM("Morytania", PatchType.MUSHROOM, 3451, 3471, Quest.PRIEST_IN_PERIL),
	DRAYNOR_MANOR_BELLADONNA("Draynor Manor", PatchType.BELLADONNA, 3086, 3353),
	AUBURNVALE_BELLADONNA("Auburnvale", PatchType.BELLADONNA, 1450, 3353, Quest.CHILDREN_OF_THE_SUN),
	KOUREND_GRAPEVINE("Kourend", PatchType.GRAPEVINE, 1807, 3556),
	KOUREND_SPIRIT_TREE("Kourend", PatchType.SPIRIT_TREE, 1691, 3542),
	PORT_SARIM_SPIRIT_TREE("Port Sarim", PatchType.SPIRIT_TREE, 3058, 3258),
	ETCETERIA_SPIRIT_TREE("Etceteria", PatchType.SPIRIT_TREE, 2611, 3858, Quest.THE_FREMENNIK_TRIALS),
	BRIMHAVEN_SPIRIT_TREE("Brimhaven", PatchType.SPIRIT_TREE, 2800, 3203),
	GREAT_CONCH_CORAL("Great Conch", PatchType.CORAL, new WorldPoint(3297, 8860, 1), null,
		Quest.TROUBLED_TORTUGANS),
	KASTORI_FLOWER("Kastori", PatchType.FLOWER, 1351, 3022, Quest.CHILDREN_OF_THE_SUN);

	/** The account state unlocks depend on. Quest state must be read on the client thread. */
	interface PlayerProgress
	{
		boolean isFinished(Quest quest);

		boolean isVarbitSet(int varbit);

		int farmingLevel();

		int sailingLevel();
	}

	private final String location;
	private final PatchType patchType;
	private final WorldPoint tile;
	private final WorldPoint diveSpot;
	private final String requirement;
	private final Predicate<PlayerProgress> unlocked;

	GuidedPatch(String location, PatchType patchType, int x, int y)
	{
		this(location, patchType, x, y, "", progress -> true);
	}

	GuidedPatch(String location, PatchType patchType, int x, int y, Quest quest)
	{
		this(location, patchType, new WorldPoint(x, y, 0), null, quest);
	}

	GuidedPatch(String location, PatchType patchType, int x, int y, int farmingLevel)
	{
		this(location, patchType, x, y, farmingLevel + " Farming", progress -> progress.farmingLevel() >= farmingLevel);
	}

	GuidedPatch(String location, PatchType patchType, int x, int y, String requirement,
		Predicate<PlayerProgress> unlocked)
	{
		this(location, patchType, new WorldPoint(x, y, 0), null, requirement, unlocked);
	}

	GuidedPatch(String location, PatchType patchType, WorldPoint tile, WorldPoint diveSpot, Quest quest)
	{
		this(location, patchType, tile, diveSpot, quest.getName(), progress -> progress.isFinished(quest));
	}

	GuidedPatch(String location, PatchType patchType, WorldPoint tile, WorldPoint diveSpot, String requirement,
		Predicate<PlayerProgress> unlocked)
	{
		this.location = location;
		this.patchType = patchType;
		this.tile = tile;
		this.diveSpot = diveSpot;
		this.requirement = requirement;
		this.unlocked = unlocked;
	}

	static GuidedPatch find(String location, PatchType patchType)
	{
		for (GuidedPatch guided : values())
		{
			if (guided.patchType == patchType && guided.location.equals(location)) { return guided; }
		}
		return null;
	}

	static GuidedPatch find(FarmRunPatch patch) { return find(patch.getLocation(), patch.getPatchType()); }

	/** Whether a position is in the lagoon off Fossil Island, which Shortest Path cannot route into or out of. */
	static boolean isDiving(WorldPoint point)
	{
		return point.getRegionID() == 15008 || point.getRegionID() == 15264;
	}

	WorldPoint getTile() { return tile; }

	/** Where to dive from to reach this patch, or null when it can be walked to. */
	WorldPoint getDiveSpot() { return diveSpot; }

	/** What the player still needs before they can reach this patch, or an empty string. */
	String missingAccess(PlayerProgress progress) { return unlocked.test(progress) ? "" : requirement; }

	/** What the player still needs before they can use this patch, or an empty string. */
	String missingRequirement(PlayerProgress progress)
	{
		String access = missingAccess(progress);
		if (!access.isEmpty()) { return access; }
		int plantingLevel = CropCatalog.crops(patchType).stream().mapToInt(Crop::getLevel).min().orElse(1);
		return progress.farmingLevel() < plantingLevel ? plantingLevel + " Farming" : "";
	}
}
