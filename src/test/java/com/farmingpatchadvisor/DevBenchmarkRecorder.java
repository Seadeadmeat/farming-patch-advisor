package com.farmingpatchadvisor;

import java.time.Instant;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/** Development-only recorder. All shared mutation is small and bounded; sorting happens after capture. */
final class DevBenchmarkRecorder implements BenchmarkProbe.Sink
{
	static final int SAMPLE_LIMIT = 16_384;
	enum Scenario
	{
		ALL_PATCH_TYPES("All patch types"), BANK_FILTER("Bank filtering"), SEED_VAULT("Seed Vault"),
		FARMING_GUILD("Farming Guild"), IDLE("Idle performance"), PANEL_REFRESH("Panel refresh"),
		ROUTE_SWITCH("Route switching"), STABILITY("Extended stability");
		private final String label;
		Scenario(String label) { this.label = label; }
		@Override public String toString() { return label; }
	}

	private final String version;
	private final LongSupplier clock;
	private volatile Capture capture;

	DevBenchmarkRecorder(String version)
	{
		this(version, System::nanoTime);
	}

	DevBenchmarkRecorder(String version, LongSupplier clock)
	{
		this.version = version.matches("[A-Za-z0-9._-]{1,40}") ? version : "unknown";
		this.clock = clock;
	}

	synchronized boolean start(Scenario scenario, int seconds)
	{
		if (capture != null || seconds < 1 || seconds > 3600) { return false; }
		capture = new Capture(scenario, seconds, clock.getAsLong());
		return true;
	}

	boolean recording() { return capture != null; }

	@Override public boolean active()
	{
		Capture current = capture;
		return current != null && current.accepts(clock.getAsLong());
	}

	@Override public synchronized void timing(BenchmarkProbe.Metric metric, long start, long end, boolean failed)
	{
		Capture current = capture;
		if (current != null && current.accepts(start) && current.accepts(end) && end - start >= 0)
		{
			current.add(metric, end - start, failed);
		}
	}

	@Override public synchronized void count(BenchmarkProbe.Counter counter)
	{
		Capture current = capture;
		if (current != null && current.accepts(clock.getAsLong()))
		{
			current.counters.merge(counter, 1L, Long::sum);
		}
	}

	@Override public synchronized void fps(long start, int fps)
	{
		Capture current = capture;
		if (current != null && current.accepts(start) && fps > 0)
		{
			current.add(BenchmarkProbe.Metric.FPS_SAMPLE, fps, false);
		}
	}

	synchronized void telemetry(long now, long cpuMilliPercent, long heapBytes)
	{
		Capture current = capture;
		if (current == null || !current.accepts(now)) { return; }
		if (cpuMilliPercent >= 0) { current.add(BenchmarkProbe.Metric.PROCESS_CPU_SAMPLE, cpuMilliPercent, false); }
		if (heapBytes >= 0) { current.add(BenchmarkProbe.Metric.HEAP_SAMPLE, heapBytes, false); }
	}

	synchronized Live live()
	{
		Capture current = capture;
		if (current == null) { return null; }
		Map<BenchmarkProbe.Metric, Summary> summaries = new EnumMap<>(BenchmarkProbe.Metric.class);
		current.metrics.forEach((key, value) -> summaries.put(key, value.summary(false)));
		Samples patch = current.metrics.get(BenchmarkProbe.Metric.PATCH_OVERLAY);
		return new Live(current.scenario, current.seconds,
			Math.max(0, Math.min(current.duration, clock.getAsLong() - current.start)),
			summaries, new EnumMap<>(current.counters), patch == null ? new long[0] : patch.recent(48));
	}

	/** Detach under lock, calculate percentiles only after no more samples can be recorded. */
	DevBenchmarkReport finish()
	{
		Capture finished;
		long elapsed;
		synchronized (this)
		{
			finished = capture;
			if (finished == null) { return null; }
			elapsed = Math.max(0, Math.min(finished.duration, clock.getAsLong() - finished.start));
			capture = null;
		}
		Map<BenchmarkProbe.Metric, Summary> summaries = new EnumMap<>(BenchmarkProbe.Metric.class);
		finished.metrics.forEach((key, value) -> summaries.put(key, value.summary(true)));
		return new DevBenchmarkReport(version, finished.date, finished.scenario, finished.seconds, elapsed,
			summaries, finished.counters);
	}

	@Override public BenchmarkProbe.Dashboard dashboard()
	{
		return new DevBenchmarkPanel(this);
	}

	private static final class Capture
	{
		final Instant date = Instant.now();
		final Scenario scenario;
		final int seconds;
		final long start, duration;
		final EnumMap<BenchmarkProbe.Metric, Samples> metrics = new EnumMap<>(BenchmarkProbe.Metric.class);
		final EnumMap<BenchmarkProbe.Counter, Long> counters = new EnumMap<>(BenchmarkProbe.Counter.class);

		Capture(Scenario scenario, int seconds, long start)
		{
			this.scenario = scenario;
			this.seconds = seconds;
			this.start = start;
			duration = TimeUnit.SECONDS.toNanos(seconds);
		}

		boolean accepts(long now) { return now - start >= 0 && now - start < duration; }
		void add(BenchmarkProbe.Metric metric, long value, boolean failed)
		{
			metrics.computeIfAbsent(metric, ignored -> new Samples()).add(value, failed);
		}
	}

	static final class Samples
	{
		private final long[] values = new long[SAMPLE_LIMIT];
		private long count, maximum, failures;
		private double total;
		private int cursor, size;

		void add(long value, boolean failed)
		{
			values[cursor] = value;
			cursor = (cursor + 1) % SAMPLE_LIMIT;
			size = Math.min(size + 1, SAMPLE_LIMIT);
			count++;
			total += value;
			maximum = Math.max(maximum, value);
			if (failed) { failures++; }
		}

		long[] recent(int limit)
		{
			int length = Math.min(size, limit);
			long[] recent = new long[length];
			for (int i = 0; i < length; i++)
			{
				recent[i] = values[(cursor - length + i + SAMPLE_LIMIT) % SAMPLE_LIMIT];
			}
			return recent;
		}

		Summary summary(boolean percentiles)
		{
			long p95 = -1, p99 = -1;
			if (percentiles && size > 0)
			{
				long[] sorted = recent(size);
				Arrays.sort(sorted);
				p95 = sorted[(int) Math.ceil(size * .95) - 1];
				p99 = sorted[(int) Math.ceil(size * .99) - 1];
			}
			return new Summary(count, total, maximum, size, p95, p99, failures, count == 0 ? 0 : total / count);
		}
	}

	static final class Summary
	{
		final long count, maximum, retained, p95, p99, failures;
		final double total, mean;
		Summary(long count, double total, long maximum, long retained, long p95, long p99, long failures, double mean)
		{
			this.count = count; this.total = total; this.maximum = maximum; this.retained = retained;
			this.p95 = p95; this.p99 = p99; this.failures = failures; this.mean = mean;
		}
	}

	static final class Live
	{
		final Scenario scenario;
		final int seconds;
		final long elapsed;
		final Map<BenchmarkProbe.Metric, Summary> summaries;
		final Map<BenchmarkProbe.Counter, Long> counters;
		final long[] recentPatch;
		Live(Scenario scenario, int seconds, long elapsed, Map<BenchmarkProbe.Metric, Summary> summaries,
			Map<BenchmarkProbe.Counter, Long> counters, long[] recentPatch)
		{
			this.scenario = scenario; this.seconds = seconds; this.elapsed = elapsed;
			this.summaries = summaries; this.counters = counters; this.recentPatch = recentPatch;
		}
	}
}
