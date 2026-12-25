package com.farmingpatchadvisor;

import javax.swing.JComponent;

/** Inert unless the development launcher installs a sink. No production recorder or UI. */
final class BenchmarkProbe
{
	enum Metric
	{
		PATCH_OVERLAY, ITEM_OVERLAY, TIMER_OVERLAY, CHECKLIST_OVERLAY, BANK_OVERLAY, COMPOST_OVERLAY,
		STORAGE_OVERLAY, GAME_TICK, BANK_FILTER, PANEL_REFRESH, PANEL_REBUILD, INVENTORY_UPDATE,
		CHECKLIST_BUILD, ROUTE_LOOKUP, TIMER_LOOKUP, FPS_SAMPLE, PROCESS_CPU_SAMPLE, HEAP_SAMPLE
	}

	enum Counter
	{
		TIMER_HIT, TIMER_MISS, TIMER_INVALIDATION, SNAPSHOT_HIT, SNAPSHOT_MISS, PATCH_LAYOUT_REBUILD
	}

	interface Dashboard
	{
		JComponent component();
		void start();
		void stop();
	}

	interface Sink
	{
		boolean active();
		void timing(Metric metric, long start, long end, boolean failed);
		void count(Counter counter);
		void fps(long start, int fps);
		Dashboard dashboard();
	}

	private static volatile Sink sink;

	private BenchmarkProbe() {}

	static void install(Sink devSink)
	{
		sink = devSink;
	}

	static Dashboard dashboard()
	{
		Sink current = sink;
		return current == null ? null : current.dashboard();
	}

	static long begin()
	{
		Sink current = sink;
		return current != null && current.active() ? System.nanoTime() : 0;
	}

	static void end(Metric metric, long start, boolean failed)
	{
		if (start == 0) { return; }
		Sink current = sink;
		if (current != null) { current.timing(metric, start, System.nanoTime(), failed); }
	}

	static void count(Counter counter)
	{
		Sink current = sink;
		if (current != null && current.active()) { current.count(counter); }
	}

	static void fps(long start, int fps)
	{
		if (start == 0) { return; }
		Sink current = sink;
		if (current != null) { current.fps(start, fps); }
	}
}
