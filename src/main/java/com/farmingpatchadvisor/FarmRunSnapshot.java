package com.farmingpatchadvisor;

import java.util.Map;
import java.util.function.Supplier;

/**
 * One generation of derived farming data. Owned by FarmingLoadout's monitor.
 * Values are built lazily so disabled/hidden overlays do not cause extra work.
 * Collections published to readers must be immutable.
 */
final class FarmRunSnapshot
{
	enum Section
	{
		BANK_CROPS, VAULT_CROPS, GROUND_CROPS, RUN_CHECKLIST, CONTRACT_CHECKLIST, CHECKLIST_VIEW,
		COMPOST_CHECKLIST, TELEPORT_CHECKLIST, BANK_FILTER, HIGHLIGHTS,
		PATCH_COUNTS, PROGRESS, ROUTE, TELEPORT_REQUIREMENTS, REMEDIES, COMPOST_IDS, PAYMENTS, TOOLS
	}

	private final long configuration;
	private final long timers;
	private final long compost;
	private final long routes;
	private final FarmingContract contract;
	private final FarmRunFilter filter;
	private final int level;
	private final Map<Section, Object> values = new java.util.EnumMap<>(Section.class);
	private long expiresAt = Long.MAX_VALUE;

	FarmRunSnapshot(long configuration, long timers, long compost, long routes,
		FarmingContract contract, FarmRunFilter filter, int level)
	{
		this.configuration = configuration;
		this.timers = timers;
		this.compost = compost;
		this.routes = routes;
		this.contract = contract;
		this.filter = filter;
		this.level = level;
	}

	boolean matches(long configuration, long timers, long compost, long routes,
		FarmingContract contract, FarmRunFilter filter, int level)
	{
		return this.configuration == configuration && this.timers == timers
			&& this.compost == compost && this.routes == routes && this.contract == contract
			&& this.filter == filter && this.level == level
			&& (expiresAt == Long.MAX_VALUE || System.currentTimeMillis() < expiresAt);
	}

	void expireAt(long timeMillis) { expiresAt = Math.min(expiresAt, timeMillis); }

	@SuppressWarnings("unchecked")
	<T> T get(Section section, Supplier<T> factory)
	{
		// Do NOT use computeIfAbsent: building one section can populate another.
		if (!values.containsKey(section))
		{
			BenchmarkProbe.count(BenchmarkProbe.Counter.SNAPSHOT_MISS);
			values.put(section, factory.get());
		}
		else
		{
			BenchmarkProbe.count(BenchmarkProbe.Counter.SNAPSHOT_HIT);
		}
		return (T) values.get(section);
	}
}
