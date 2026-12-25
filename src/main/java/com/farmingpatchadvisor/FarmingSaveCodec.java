package com.farmingpatchadvisor;

import java.time.Instant;
import net.runelite.api.coords.WorldPoint;

import static com.farmingpatchadvisor.SavedRecords.require;

/** Existing CSV record formats, validated before they enter live state. */
final class FarmingSaveCodec
{
	private FarmingSaveCodec() { }

	static PatchTimer timer(String record)
	{
		String[] f = record.split(",", -1);
		require(f.length >= 7 && f.length <= 13 && f.length != 9, "Timer field count");
		int x = Integer.parseInt(f[0]), y = Integer.parseInt(f[1]), plane = Integer.parseInt(f[2]);
		require(x >= 0 && x <= 16383 && y >= 0 && y <= 16383 && plane >= 0 && plane <= 3, "Coordinates");
		PatchType type = PatchType.valueOf(f[3]);
		Crop crop = CropCatalog.findByItemId(Integer.parseInt(f[4]));
		require(crop != null && crop.getPatchType() == type, "Crop and patch mismatch");
		Instant planted = Instant.ofEpochMilli(Long.parseLong(f[5]));
		Instant ready = Instant.ofEpochMilli(Long.parseLong(f[6]));
		require(!ready.isBefore(planted), "Reversed timer");
		boolean plantedTimer = f.length < 8 || flag(f[7], "P", "I");
		int stage = f.length >= 10 ? Integer.parseInt(f[8]) : -1;
		int total = f.length >= 10 ? Integer.parseInt(f[9]) : -1;
		require(stage == -1 && total == -1 || stage >= 1 && total >= stage, "Invalid stages");
		String status = f.length >= 11 ? f[10] : "A";
		require(status.equals("A") || status.equals("D") || status.equals("S") || status.equals("K"), "Invalid status");
		boolean compost = f.length >= 12 && flag(f[11], "C", "N");
		boolean water = f.length >= 13 && flag(f[12], "W", "N");
		return new PatchTimer(new WorldPoint(x, y, plane), type, crop, planted, ready, plantedTimer,
			stage, total, status.equals("D"), status.equals("S"), compost, water, status.equals("K"));
	}

	static CompostBinState compost(String record)
	{
		String[] f = record.split(",", -1);
		require(f.length == 7, "Compost field count");
		CompostBinLocation location = CompostBinLocation.valueOf(f[0]);
		CompostProduct product = CompostProduct.valueOf(f[1]);
		CompostBinPhase phase = CompostBinPhase.valueOf(f[2]);
		int amount = Integer.parseInt(f[3]), stage = Integer.parseInt(f[4]);
		Instant observed = Instant.ofEpochMilli(Long.parseLong(f[5]));
		Instant ready = f[6].equals("-") ? null : Instant.ofEpochMilli(Long.parseLong(f[6]));
		require(amount >= 0 && amount <= location.getCapacity(), "Compost amount");
		require(stage >= -1 && stage <= 2 && phase != CompostBinPhase.UNKNOWN && product != CompostProduct.UNKNOWN, "Compost state");
		require((phase == CompostBinPhase.EMPTY) == (product == CompostProduct.EMPTY), "Empty product mismatch");
		require(phase == CompostBinPhase.EMPTY ? amount == 0 : amount > 0, "Empty amount mismatch");
		boolean timed = phase == CompostBinPhase.PROCESSING || phase == CompostBinPhase.READY || phase == CompostBinPhase.COLLECTING;
		require(timed == (ready != null) && (ready == null || !ready.isBefore(observed)), "Compost timer");
		require(phase != CompostBinPhase.PROCESSING || stage >= 0 && stage < 2 && amount == location.getCapacity(), "Compost processing state");
		return new CompostBinState(location, product, phase, amount, stage, observed, ready);
	}

	static String timerRecord(PatchTimer timer)
	{
		WorldPoint p = timer.getPatchLocation();
		return p.getX() + "," + p.getY() + "," + p.getPlane() + "," + timer.getPatchType().name()
			+ "," + timer.getCrop().getItemId() + "," + timer.getPlantedAt().toEpochMilli()
			+ "," + timer.getReadyAt().toEpochMilli() + "," + (timer.isPlantedTimer() ? "P" : "I")
			+ "," + timer.getObservedStage() + "," + timer.getTotalStages()
			+ "," + (timer.isDead() ? "D" : timer.isDiseased() ? "S" : timer.isPicked() ? "K" : "A")
			+ "," + (timer.isCompostApplied() ? "C" : "N") + "," + (timer.isWatered() ? "W" : "N");
	}

	static String compostRecord(CompostBinState state)
	{
		return state.getLocation().name() + "," + state.getProduct().name() + "," + state.getPhase().name()
			+ "," + state.getAmount() + "," + state.getStage() + "," + state.getObservedAt().toEpochMilli()
			+ "," + (state.getReadyAt() == null ? "-" : state.getReadyAt().toEpochMilli());
	}

	private static boolean flag(String value, String yes, String no)
	{
		require(value.equals(yes) || value.equals(no), "Invalid flag");
		return value.equals(yes);
	}
}
