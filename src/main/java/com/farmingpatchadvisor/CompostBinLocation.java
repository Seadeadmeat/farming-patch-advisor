package com.farmingpatchadvisor;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.VarbitID;

enum CompostBinLocation
{
	FALADOR("Falador", new WorldPoint(3055, 3312, 0), false, VarbitID.FARMING_TRANSMIT_E, 12083),
	MORYTANIA("Morytania", new WorldPoint(3609, 3522, 0), false, VarbitID.FARMING_TRANSMIT_E, 14391, 14390),
	CATHERBY("Catherby", new WorldPoint(2804, 3463, 0), false, VarbitID.FARMING_TRANSMIT_E, 11062, 11061, 11318, 11317),
	ARDOUGNE("Ardougne", new WorldPoint(2662, 3374, 0), false, VarbitID.FARMING_TRANSMIT_E, 10548),
	KOUREND("Kourend", new WorldPoint(1729, 3558, 0), false, VarbitID.FARMING_TRANSMIT_E, 6967, 6711),
	FARMING_GUILD("Farming Guild", new WorldPoint(1271, 3729, 0), true, VarbitID.FARMING_TRANSMIT_N,
		4922, 5177, 5178, 5179, 4921, 4923, 4665, 4666, 4667),
	CIVITAS("Civitas illa Fortis", new WorldPoint(1587, 3103, 0), false, VarbitID.FARMING_TRANSMIT_E,
		6192, 6447, 6448, 6449, 6191, 6193),
	PRIFDDINAS("Prifddinas", new WorldPoint(3286, 6100, 0), false, VarbitID.FARMING_TRANSMIT_D,
		13151, 12895, 12894, 13150, 12994, 12993, 12737, 12738, 12126, 12127, 13250);

	private static final List<CompostBinLocation> ROUTE = Collections.unmodifiableList(Arrays.asList(values()));
	private final String displayName;
	private final WorldPoint tile;
	private final boolean big;
	private final int varbitId;
	private final int[] regionIds;

	CompostBinLocation(String displayName, WorldPoint tile, boolean big, int varbitId, int... regionIds)
	{
		this.displayName = displayName;
		this.tile = tile;
		this.big = big;
		this.varbitId = varbitId;
		this.regionIds = regionIds;
	}

	String getDisplayName() { return displayName; }
	/** A standable tile beside the bin. */
	WorldPoint getTile() { return tile; }
	boolean isBig() { return big; }
	int getVarbitId() { return varbitId; }
	int getCapacity() { return big ? 30 : 15; }
	String getBinName() { return big ? "Big compost bin" : "Compost bin"; }

	boolean contains(WorldPoint point)
	{
		if (point == null)
		{
			return false;
		}
		for (int regionId : regionIds)
		{
			if (point.getRegionID() == regionId)
			{
				return this != FALADOR || point.getY() >= 3272;
			}
		}
		return false;
	}

	boolean isEnabled(FarmingPatchAdvisorConfig config)
	{
		if (!PatchLocationSelection.isEnabled(config, displayName))
		{
			return false;
		}
		switch (this)
		{
			case FALADOR: return config.compostFalador();
			case MORYTANIA: return config.compostMorytania();
			case CATHERBY: return config.compostCatherby();
			case ARDOUGNE: return config.compostArdougne();
			case KOUREND: return config.compostKourend();
			case FARMING_GUILD: return config.compostFarmingGuild();
			case CIVITAS: return config.compostCivitas();
			case PRIFDDINAS: return config.compostPrifddinas();
			default: return false;
		}
	}

	static CompostBinLocation at(WorldPoint point)
	{
		for (CompostBinLocation location : values())
		{
			if (location.contains(point))
			{
				return location;
			}
		}
		return null;
	}

	static List<CompostBinLocation> route()
	{
		return ROUTE;
	}

	@Override
	public String toString()
	{
		return displayName;
	}
}
