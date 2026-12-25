package com.farmingpatchadvisor;

import java.time.Instant;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/** Fixed-schema report. Units are explicit; timings are inclusive elapsed wall time, not CPU time. */
final class DevBenchmarkReport
{
	static final String HEADER = "schema,version,started_utc,scenario,planned_seconds,elapsed_seconds,complete,kind,name,unit,count,mean,max,p95_recent,p99_recent,retained,failed_invocations,total";
	final String version;
	final Instant date;
	final DevBenchmarkRecorder.Scenario scenario;
	final int seconds;
	final long elapsed;
	final Map<BenchmarkProbe.Metric, DevBenchmarkRecorder.Summary> summaries;
	final Map<BenchmarkProbe.Counter, Long> counters;

	DevBenchmarkReport(String version, Instant date, DevBenchmarkRecorder.Scenario scenario, int seconds, long elapsed,
		Map<BenchmarkProbe.Metric, DevBenchmarkRecorder.Summary> summaries, Map<BenchmarkProbe.Counter, Long> counters)
	{
		this.version = version; this.date = date; this.scenario = scenario; this.seconds = seconds; this.elapsed = elapsed;
		this.summaries = Map.copyOf(summaries); this.counters = Map.copyOf(counters);
	}

	boolean complete() { return elapsed >= TimeUnit.SECONDS.toNanos(seconds); }
	double elapsedSeconds() { return elapsed / 1e9; }

	static boolean timing(BenchmarkProbe.Metric metric)
	{
		return metric != BenchmarkProbe.Metric.FPS_SAMPLE && metric != BenchmarkProbe.Metric.PROCESS_CPU_SAMPLE
			&& metric != BenchmarkProbe.Metric.HEAP_SAMPLE;
	}

	static String unit(BenchmarkProbe.Metric metric)
	{
		if (metric == BenchmarkProbe.Metric.FPS_SAMPLE) { return "fps"; }
		if (metric == BenchmarkProbe.Metric.PROCESS_CPU_SAMPLE) { return "percent"; }
		if (metric == BenchmarkProbe.Metric.HEAP_SAMPLE) { return "MiB"; }
		return "ms";
	}

	static double value(BenchmarkProbe.Metric metric, double raw)
	{
		if (metric == BenchmarkProbe.Metric.FPS_SAMPLE) { return raw; }
		if (metric == BenchmarkProbe.Metric.PROCESS_CPU_SAMPLE) { return raw / 1000; }
		if (metric == BenchmarkProbe.Metric.HEAP_SAMPLE) { return raw / 1048576; }
		return raw / 1e6;
	}

	static String number(double value) { return String.format(Locale.ROOT, "%.6f", value); }
	static String compact(double value) { return String.format(Locale.ROOT, "%.3f", value); }

	String csv()
	{
		String prefix = "1," + version + "," + date + "," + scenario.name() + "," + seconds + ","
			+ number(elapsedSeconds()) + "," + complete() + ",";
		StringBuilder out = new StringBuilder(HEADER).append('\n');
		// Include all metrics, including missing data, to distinguish no observations from zero duration.
		for (BenchmarkProbe.Metric metric : BenchmarkProbe.Metric.values())
		{
			DevBenchmarkRecorder.Summary s = summaries.get(metric);
			out.append(prefix).append("metric,").append(metric.name()).append(',').append(unit(metric)).append(',');
			if (s == null) { out.append("0,,,,,0,0,\n"); continue; }
			out.append(s.count).append(',').append(number(value(metric, s.mean))).append(',')
				.append(number(value(metric, s.maximum))).append(',').append(number(value(metric, s.p95))).append(',')
				.append(number(value(metric, s.p99))).append(',').append(s.retained).append(',').append(s.failures)
				.append(',').append(timing(metric) ? number(value(metric, s.total)) : "").append('\n');
		}
		for (BenchmarkProbe.Counter counter : BenchmarkProbe.Counter.values())
		{
			out.append(prefix).append("counter,").append(counter.name()).append(",count,")
				.append(counters.getOrDefault(counter, 0L)).append(",,,,,0,0,\n");
		}
		return out.toString();
	}

	String json()
	{
		// Only fixed enum names, sanitized version, UTC timestamp, booleans and numeric fields enter JSON.
		StringBuilder out = new StringBuilder("{\n  \"schema\":1,\"version\":\"").append(version)
			.append("\",\"startedUtc\":\"").append(date).append("\",\"scenario\":\"").append(scenario.name())
			.append("\",\"plannedSeconds\":").append(seconds).append(",\"elapsedSeconds\":")
			.append(number(elapsedSeconds())).append(",\"complete\":").append(complete())
			.append(",\"percentileWindow\":").append(DevBenchmarkRecorder.SAMPLE_LIMIT)
			.append(",\n  \"metrics\":[");
		boolean first = true;
		for (BenchmarkProbe.Metric metric : BenchmarkProbe.Metric.values())
		{
			if (!first) { out.append(','); }
			first = false;
			DevBenchmarkRecorder.Summary s = summaries.get(metric);
			out.append("\n    {\"name\":\"").append(metric.name()).append("\",\"unit\":\"").append(unit(metric))
				.append("\",\"count\":").append(s == null ? 0 : s.count);
			if (s != null)
			{
				out.append(",\"mean\":").append(number(value(metric, s.mean)))
					.append(",\"max\":").append(number(value(metric, s.maximum)))
					.append(",\"p95Recent\":").append(number(value(metric, s.p95)))
					.append(",\"p99Recent\":").append(number(value(metric, s.p99)))
					.append(",\"retained\":").append(s.retained).append(",\"failedInvocations\":").append(s.failures);
				if (timing(metric)) { out.append(",\"total\":").append(number(value(metric, s.total))); }
			}
			out.append('}');
		}
		out.append("\n  ],\n  \"counters\":{");
		first = true;
		for (BenchmarkProbe.Counter counter : BenchmarkProbe.Counter.values())
		{
			if (!first) { out.append(','); }
			first = false;
			out.append('"').append(counter.name()).append("\":").append(counters.getOrDefault(counter, 0L));
		}
		return out.append("}\n}\n").toString();
	}

	String detail()
	{
		StringBuilder out = new StringBuilder(version).append(" | ").append(scenario).append(" | ")
			.append(compact(elapsedSeconds())).append(" s ").append(complete() ? "(complete)" : "(partial)")
			.append("\nInclusive elapsed time; nested methods overlap. Not CPU time.\n")
			.append("Percentiles use the most recent ").append(DevBenchmarkRecorder.SAMPLE_LIMIT)
			.append(" samples at most. Failed invocations can include the same nested exception.\n\n");
		for (BenchmarkProbe.Metric metric : BenchmarkProbe.Metric.values())
		{
			DevBenchmarkRecorder.Summary s = summaries.get(metric);
			if (s == null) { continue; }
			out.append(metric.name()).append(" (").append(unit(metric)).append(")\n  n=").append(s.count)
				.append("  mean=").append(compact(value(metric, s.mean))).append("  max=")
				.append(compact(value(metric, s.maximum))).append("  p95=").append(compact(value(metric, s.p95)))
				.append("  p99=").append(compact(value(metric, s.p99))).append("  retained=").append(s.retained)
				.append("  failed=").append(s.failures).append('\n');
		}
		out.append("\nCounters\n");
		for (BenchmarkProbe.Counter counter : BenchmarkProbe.Counter.values())
		{
			out.append(counter.name()).append(": ").append(counters.getOrDefault(counter, 0L)).append('\n');
		}
		return out.toString();
	}

	String compare(String csv)
	{
		if (!complete()) { throw new IllegalArgumentException("Complete the current capture first."); }
		String[] lines = csv.split("\\R");
		if (lines.length < 2 || lines.length > 100 || !HEADER.equals(lines[0]))
		{
			throw new IllegalArgumentException("Unsupported benchmark CSV.");
		}
		String versionBefore = null, startedBefore = null;
		Map<BenchmarkProbe.Metric, double[]> baseline = new EnumMap<>(BenchmarkProbe.Metric.class);
		Set<String> seen = new HashSet<>();
		for (int i = 1; i < lines.length; i++)
		{
			String[] fields = lines[i].split(",", -1);
			if (fields.length != 18 || !"1".equals(fields[0]) || !fields[1].matches("[A-Za-z0-9._-]{1,40}")
				|| !scenario.name().equals(fields[3]) || !Integer.toString(seconds).equals(fields[4])
				|| !"true".equals(fields[6]) || Math.abs(Double.parseDouble(fields[5]) - seconds) > .001
				|| !Double.isFinite(Double.parseDouble(fields[5])) || !seen.add(fields[7] + ":" + fields[8]))
			{
				throw new IllegalArgumentException("Use a complete capture of the same scenario and duration.");
			}
			if (versionBefore == null) { versionBefore = fields[1]; startedBefore = fields[2]; }
			if (!versionBefore.equals(fields[1]) || !startedBefore.equals(fields[2]))
			{
				throw new IllegalArgumentException("CSV contains mixed captures.");
			}
			if (!"metric".equals(fields[7])) { continue; }
			BenchmarkProbe.Metric metric = BenchmarkProbe.Metric.valueOf(fields[8]);
			if (!unit(metric).equals(fields[9])) { throw new IllegalArgumentException("Mismatched metric units."); }
			long count = Long.parseLong(fields[10]);
			if (count < 0) { throw new IllegalArgumentException("Invalid sample count."); }
			if (!timing(metric) || count == 0) { continue; }
			double mean = Double.parseDouble(fields[11]), p99 = Double.parseDouble(fields[14]);
			if (!Double.isFinite(mean) || !Double.isFinite(p99) || mean < 0 || p99 < 0)
			{
				throw new IllegalArgumentException("Invalid metric value.");
			}
			long retained = Long.parseLong(fields[15]), failed = Long.parseLong(fields[16]);
			if (retained < 1 || retained > count || retained > DevBenchmarkRecorder.SAMPLE_LIMIT
				|| failed < 0 || failed > count)
			{
				throw new IllegalArgumentException("Invalid retained sample or failure count.");
			}
			baseline.put(metric, new double[]{mean, p99, count, retained, failed});
		}
		StringBuilder out = new StringBuilder(versionBefore).append(" → ").append(version)
			.append("\nSame scenario and planned duration; match game settings manually.\n")
			.append("Advisory thresholds: >5% investigate, >15% regression; repeat captures.\n")
			.append("Compare invocation counts as well as timings.\n\n");
		int compared = 0;
		for (BenchmarkProbe.Metric metric : BenchmarkProbe.Metric.values())
		{
			double[] before = baseline.get(metric);
			DevBenchmarkRecorder.Summary after = summaries.get(metric);
			if (before == null || after == null || before[0] <= 0) { continue; }
			compared++;
			double delta = 100 * (value(metric, after.mean) / before[0] - 1);
			double p99Delta = before[1] > 0 ? 100 * (value(metric, after.p99) / before[1] - 1) : 0;
			double worst = Math.max(delta, p99Delta);
			out.append(metric.name()).append("\n  mean: ").append(compact(before[0])).append(" → ")
				.append(compact(value(metric, after.mean))).append(" ms (").append(compact(delta)).append("%) ")
				.append(after.failures > 0 ? "FAILED INVOCATIONS"
					: before[3] < 30 || after.retained < 30 ? "LOW SAMPLE COUNT" : worst > 15 ? "REGRESSION"
					: worst > 5 ? "INVESTIGATE" : worst < -5 ? "IMPROVED" : "STABLE")
				.append("\n  recent p99: ").append(compact(before[1])).append(" → ")
				.append(compact(value(metric, after.p99))).append(" ms; n=")
				.append((long) before[2]).append(" → ").append(after.count).append("; failed=").append((long) before[4])
				.append(" → ").append(after.failures).append('\n');
		}
		if (compared == 0) { out.append("No comparable timing observations."); }
		return out.toString();
	}
}
