package com.farmingpatchadvisor;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;
import net.runelite.api.coords.WorldPoint;

/** Bounded read cache. Accessed under the timer manager lock; cleared on every saved mutation/load. */
final class TimerLookupCache
{
	static final int LIMIT = 256;
	private final Map<Key, PatchTimer> results = new HashMap<>();

	PatchTimer find(WorldPoint point, PatchType type, int distance, Supplier<PatchTimer> lookup)
	{
		long benchmarkStart = BenchmarkProbe.begin();
		boolean failed = false;
		try
		{
			return findMeasured(point, type, distance, lookup);
		}
		catch (RuntimeException | Error ex)
		{
			failed = true;
			throw ex;
		}
		finally
		{
			BenchmarkProbe.end(BenchmarkProbe.Metric.TIMER_LOOKUP, benchmarkStart, failed);
		}
	}

	private PatchTimer findMeasured(WorldPoint point, PatchType type, int distance, Supplier<PatchTimer> lookup)
	{
		Key key = new Key(point, type, distance);
		if (results.containsKey(key))
		{
			BenchmarkProbe.count(BenchmarkProbe.Counter.TIMER_HIT);
			return results.get(key);
		}
		BenchmarkProbe.count(BenchmarkProbe.Counter.TIMER_MISS);
		PatchTimer timer = lookup.get();
		if (results.size() >= LIMIT)
		{
			clear();
		}
		results.put(key, timer);
		return timer;
	}

	void clear()
	{
		if (!results.isEmpty()) { BenchmarkProbe.count(BenchmarkProbe.Counter.TIMER_INVALIDATION); }
		results.clear();
	}

	private static final class Key
	{
		private final WorldPoint point;
		private final PatchType type;
		private final int distance;

		private Key(WorldPoint point, PatchType type, int distance)
		{
			this.point = point;
			this.type = type;
			this.distance = distance;
		}

		@Override
		public boolean equals(Object other)
		{
			if (!(other instanceof Key)) { return false; }
			Key key = (Key) other;
			return distance == key.distance && type == key.type && point.equals(key.point);
		}

		@Override
		public int hashCode()
		{
			return 31 * (31 * point.hashCode() + Objects.hashCode(type)) + distance;
		}
	}
}
