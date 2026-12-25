package com.farmingpatchadvisor;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.awt.Component;
import java.awt.Container;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import javax.swing.AbstractButton;
import javax.swing.SwingUtilities;
import org.junit.Test;

import static org.junit.Assert.*;

public class DevBenchmarkTest
{
	private static final BenchmarkProbe.Metric PATCH = BenchmarkProbe.Metric.PATCH_OVERLAY;
	private static final DevBenchmarkRecorder.Scenario SCENARIO = DevBenchmarkRecorder.Scenario.FARMING_GUILD;

	@Test
	public void hooksAreInertWithoutDevLauncher()
	{
		BenchmarkProbe.install(null);
		assertEquals(0, BenchmarkProbe.begin());
		assertNull(BenchmarkProbe.dashboard());
		BenchmarkProbe.count(BenchmarkProbe.Counter.TIMER_HIT);
		BenchmarkProbe.end(PATCH, 0, true);
	}

	@Test
	public void realTimerCacheProbeCountsHitsMissesAndFailedInvocations()
	{
		DevBenchmarkRecorder recorder = new DevBenchmarkRecorder("1.15.2");
		BenchmarkProbe.install(recorder);
		try
		{
			assertEquals(0, BenchmarkProbe.begin());
			assertTrue(recorder.start(SCENARIO, 60));
			TimerLookupCache cache = new TimerLookupCache();
			net.runelite.api.coords.WorldPoint point = new net.runelite.api.coords.WorldPoint(3000, 3200, 0);
			cache.find(point, PatchType.HERB, 1, () -> null);
			cache.find(point, PatchType.HERB, 1, () -> { throw new AssertionError("Cache hit must not invoke lookup"); });
			try
			{
				cache.find(point, PatchType.TREE, 1, () -> { throw new IllegalStateException("test"); });
				fail("Expected original exception");
			}
			catch (IllegalStateException expected) { assertEquals("test", expected.getMessage()); }
			cache.clear();
			DevBenchmarkReport report = recorder.finish();
			assertEquals(3, report.summaries.get(BenchmarkProbe.Metric.TIMER_LOOKUP).count);
			assertEquals(1, report.summaries.get(BenchmarkProbe.Metric.TIMER_LOOKUP).failures);
			assertEquals(Long.valueOf(1), report.counters.get(BenchmarkProbe.Counter.TIMER_HIT));
			assertEquals(Long.valueOf(2), report.counters.get(BenchmarkProbe.Counter.TIMER_MISS));
			assertEquals(Long.valueOf(1), report.counters.get(BenchmarkProbe.Counter.TIMER_INVALIDATION));
			assertEquals(0, BenchmarkProbe.begin());
		}
		finally { BenchmarkProbe.install(null); }
	}

	@Test
	public void completeCaptureRejectsOutOfWindowAndStaleSamples()
	{
		AtomicLong clock = new AtomicLong(100);
		DevBenchmarkRecorder recorder = new DevBenchmarkRecorder("1.15.2", clock::get);
		assertFalse(recorder.active());
		assertTrue(recorder.start(SCENARIO, 1));
		assertFalse(recorder.start(SCENARIO, 1));
		recorder.timing(PATCH, 99, 110, false);
		recorder.timing(PATCH, 110, 120, false);
		recorder.timing(PATCH, 120, 150, true);
		recorder.count(BenchmarkProbe.Counter.TIMER_HIT);
		clock.set(100 + TimeUnit.SECONDS.toNanos(1));
		assertFalse(recorder.active());
		recorder.timing(PATCH, 110, clock.get(), false);
		recorder.count(BenchmarkProbe.Counter.TIMER_MISS);
		DevBenchmarkReport report = recorder.finish();
		assertTrue(report.complete());
		assertEquals(2, report.summaries.get(PATCH).count);
		assertEquals(20, report.summaries.get(PATCH).mean, 0);
		assertEquals(30, report.summaries.get(PATCH).p99);
		assertEquals(1, report.summaries.get(PATCH).failures);
		assertEquals(Long.valueOf(1), report.counters.get(BenchmarkProbe.Counter.TIMER_HIT));
		assertNull(report.counters.get(BenchmarkProbe.Counter.TIMER_MISS));
		assertTrue(recorder.start(SCENARIO, 1));
		recorder.timing(PATCH, 110, clock.get() + 3, false);
		assertTrue(recorder.finish().summaries.isEmpty());
		assertNull(recorder.finish());
	}

	@Test
	public void recentPercentilesAreBoundedButMeanAndCountUseWholeCapture()
	{
		DevBenchmarkRecorder.Samples samples = new DevBenchmarkRecorder.Samples();
		for (int i = 1; i <= DevBenchmarkRecorder.SAMPLE_LIMIT + 100; i++) { samples.add(i, false); }
		DevBenchmarkRecorder.Summary summary = samples.summary(true);
		assertEquals(DevBenchmarkRecorder.SAMPLE_LIMIT + 100, summary.count);
		assertEquals(DevBenchmarkRecorder.SAMPLE_LIMIT, summary.retained);
		assertEquals((summary.count + 1) / 2.0, summary.mean, 0);
		assertEquals(summary.count, summary.maximum);
		assertEquals(100 + (long) Math.ceil(DevBenchmarkRecorder.SAMPLE_LIMIT * .99), summary.p99);
		assertArrayEquals(new long[]{summary.count - 2, summary.count - 1, summary.count}, samples.recent(3));
		assertEquals(-1, samples.summary(false).p99);
	}

	@Test
	public void exportsMissingValuesAndTelemetryInExplicitUnits()
	{
		AtomicLong clock = new AtomicLong(50);
		DevBenchmarkRecorder recorder = new DevBenchmarkRecorder("1.15.2", clock::get);
		recorder.start(SCENARIO, 60);
		recorder.fps(51, 144);
		recorder.telemetry(52, 12_500, 100 * 1048576L);
		recorder.timing(PATCH, 53, 1_000_053, false);
		clock.set(1_000_054);
		DevBenchmarkReport report = recorder.finish();
		assertFalse(report.complete());
		for (String line : report.csv().split("\\R"))
		{
			assertEquals(18, line.split(",", -1).length);
		}
		assertTrue(report.csv().contains("metric,PROCESS_CPU_SAMPLE,percent,1,12.500000"));
		assertTrue(report.csv().contains("metric,HEAP_SAMPLE,MiB,1,100.000000"));
		assertTrue(report.csv().contains("metric,FPS_SAMPLE,fps,1,144.000000"));
		assertTrue(report.csv().contains("metric,BANK_FILTER,ms,0,,,,,0,0,"));
		JsonObject json = new JsonParser().parse(report.json()).getAsJsonObject();
		assertEquals(1, json.get("schema").getAsInt());
		assertFalse(json.get("complete").getAsBoolean());
		assertEquals(BenchmarkProbe.Metric.values().length, json.getAsJsonArray("metrics").size());
		assertEquals(BenchmarkProbe.Counter.values().length, json.getAsJsonObject("counters").size());
	}

	private DevBenchmarkReport completed(String version, DevBenchmarkRecorder.Scenario scenario, int seconds, long nanos)
	{
		AtomicLong clock = new AtomicLong(10);
		DevBenchmarkRecorder recorder = new DevBenchmarkRecorder(version, clock::get);
		recorder.start(scenario, seconds);
		for (int i = 0; i < 40; i++) { recorder.timing(PATCH, 11, 11 + nanos, false); }
		clock.set(10 + TimeUnit.SECONDS.toNanos(seconds));
		return recorder.finish();
	}

	@Test
	public void comparesMatchingCompletedCapturesAndFlagsRegression()
	{
		DevBenchmarkReport before = completed("1.15.1", SCENARIO, 60, 100_000);
		DevBenchmarkReport after = completed("1.15.2", SCENARIO, 60, 150_000);
		assertTrue(after.compare(before.csv()).contains("REGRESSION"));
		assertTrue(before.compare(after.csv()).contains("IMPROVED"));
		assertTrue(after.compare(after.csv()).contains("STABLE"));
	}

	@Test
	public void rejectsDifferentScenarioDurationPartialAndMalformedReports()
	{
		DevBenchmarkReport current = completed("1.15.2", SCENARIO, 60, 100);
		String csv = current.csv();
		for (String invalid : new String[]{
			completed("1.15.2", SCENARIO, 30, 100).csv(),
			completed("1.15.2", DevBenchmarkRecorder.Scenario.IDLE, 60, 100).csv(),
			csv.replace(",true,", ",false,"),
			csv.replace(",60.000000,", ",NaN,"),
			csv.replace("metric,PATCH_OVERLAY,ms", "metric,PATCH_OVERLAY,fps"),
			"bad header", csv + csv.substring(csv.indexOf('\n') + 1)
		})
		{
			try { current.compare(invalid); fail("Accepted invalid report"); }
			catch (IllegalArgumentException expected) { /* rejected */ }
		}
	}

	@Test
	public void panelStartsCollapsedAndShutdownFinishesPartialCapture() throws Exception
	{
		SwingUtilities.invokeAndWait(() ->
		{
			AtomicLong clock = new AtomicLong(System.nanoTime());
			DevBenchmarkRecorder recorder = new DevBenchmarkRecorder("1.15.2", clock::get);
			DevBenchmarkPanel panel = new DevBenchmarkPanel(recorder);
			AbstractButton header = button(panel, "Developer benchmark ▸");
			AbstractButton start = button(panel, "Start benchmark");
			assertNotNull(header);
			assertFalse(start.getParent().isVisible());
			panel.start();
			header.doClick(0);
			assertTrue(start.getParent().isVisible());
			start.doClick(0);
			assertTrue(recorder.recording());
			panel.stop();
			assertFalse(recorder.recording());
			assertFalse(start.isEnabled());
			panel.start();
			assertTrue(start.isEnabled());
			assertTrue(button(panel, "Export").isEnabled());
			assertFalse(button(panel, "Compare CSV").isEnabled());
			panel.stop();
		});
	}

	private static AbstractButton button(Container container, String label)
	{
		for (Component child : container.getComponents())
		{
			if (child instanceof AbstractButton && label.equals(((AbstractButton) child).getText()))
			{
				return (AbstractButton) child;
			}
			if (child instanceof Container)
			{
				AbstractButton found = button((Container) child, label);
				if (found != null) { return found; }
			}
		}
		return null;
	}
}
