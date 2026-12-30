package com.farmingpatchadvisor;

import java.time.Instant;

final class CompostSupplyPlan
{
	private final int ingredientQuantity;
	private final int volcanicAshQuantity;
	private final int compostPotionDoses;
	private final int bucketQuantity;

	CompostSupplyPlan(int ingredientQuantity, int volcanicAshQuantity,
		int compostPotionDoses, int bucketQuantity)
	{
		this.ingredientQuantity = ingredientQuantity;
		this.volcanicAshQuantity = volcanicAshQuantity;
		this.compostPotionDoses = compostPotionDoses;
		this.bucketQuantity = bucketQuantity;
	}

	/** What one visit takes to empty a finished bin and fill it again. An unseen bin may need both. */
	static CompostSupplyPlan forVisit(CompostBinLocation bin, CompostBinState state, CompostTarget target, Instant now)
	{
		boolean collect = state == null || state.isReady(now);
		CompostProduct product = state == null ? CompostProduct.EMPTY : state.getProduct();
		boolean upgrade = collect && target != CompostTarget.COMPOST && product == CompostProduct.COMPOST;
		boolean ash = collect && target == CompostTarget.ULTRACOMPOST && product != CompostProduct.ULTRACOMPOST;
		int filled = state != null && state.getPhase() == CompostBinPhase.FILLING ? state.getAmount() : 0;
		return new CompostSupplyPlan(bin.getCapacity() - filled, ash ? bin.isBig() ? 50 : 25 : 0,
			upgrade ? 1 : 0, collect ? bin.getCapacity() : 0);
	}

	int getIngredientQuantity() { return ingredientQuantity; }
	int getVolcanicAshQuantity() { return volcanicAshQuantity; }
	int getCompostPotionDoses() { return compostPotionDoses; }
	int getBucketQuantity() { return bucketQuantity; }
}
