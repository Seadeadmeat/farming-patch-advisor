package com.farmingpatchadvisor;

import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.GridLayout;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.UUID;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JToggleButton;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import net.runelite.client.RuneLite;
import net.runelite.client.ui.ColorScheme;

/** Only constructed by the explicitly enabled development launcher. UI and capture controls are EDT-owned. */
final class DevBenchmarkPanel extends JPanel implements BenchmarkProbe.Dashboard
{
	private static final Color AMBER = new Color(229, 182, 104);
	private static final Color GREEN = new Color(151, 205, 133);
	private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("uuuuMMdd-HHmmss").withZone(ZoneOffset.UTC);
	private static final Path EXPORT_DIR = RuneLite.RUNELITE_DIR.toPath().resolve("farming-patch-advisor").resolve("benchmarks");
	private final DevBenchmarkRecorder recorder;
	private final JToggleButton header = new JToggleButton("Developer benchmark ▸");
	private final JPanel body = new JPanel();
	private final JComboBox<DevBenchmarkRecorder.Scenario> scenario = new JComboBox<>(DevBenchmarkRecorder.Scenario.values());
	private final JComboBox<String> duration = new JComboBox<>(new String[]{"30 sec", "60 sec", "2 min", "5 min", "30 min", "60 min"});
	private static final int[] SECONDS = {30, 60, 120, 300, 1800, 3600};
	private final JLabel status = new JLabel("Ready to record");
	private final JLabel fps = new JLabel("FPS: —");
	private final JLabel cpu = new JLabel("JVM CPU: —");
	private final JLabel heap = new JLabel("Heap: —");
	private final JLabel patch = new JLabel("Patch: —");
	private final JLabel gameTick = new JLabel("Tick: —");
	private final JLabel cache = new JLabel("Timer cache: —");
	private final JLabel snapshot = new JLabel("Data cache: —");
	private final JLabel failures = new JLabel("Failed calls: —");
	private final JButton capture = new JButton("Start benchmark");
	private final JButton details = new JButton("Report");
	private final JButton export = new JButton("Export");
	private final JButton compare = new JButton("Compare CSV");
	private final History history = new History();
	private final Timer timer;
	private DevBenchmarkReport last;
	private boolean enabled;
	private boolean working;

	DevBenchmarkPanel(DevBenchmarkRecorder recorder)
	{
		this.recorder = recorder;
		setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
		setAlignmentX(Component.LEFT_ALIGNMENT);
		setBackground(ColorScheme.DARKER_GRAY_COLOR);
		setBorder(BorderFactory.createEmptyBorder(5, 5, 5, 5));
		header.setForeground(AMBER);
		header.setFont(header.getFont().deriveFont(Font.BOLD));
		header.setAlignmentX(Component.LEFT_ALIGNMENT);
		header.setMaximumSize(new Dimension(Integer.MAX_VALUE, 27));
		header.setToolTipText("Development only — records plugin performance, not gameplay inputs");
		header.addActionListener(event ->
		{
			body.setVisible(header.isSelected());
			header.setText("Developer benchmark " + (header.isSelected() ? "▾" : "▸"));
			revalidate();
			repaint();
		});
		add(header);
		body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
		body.setAlignmentX(Component.LEFT_ALIGNMENT);
		body.setOpaque(false);
		body.setVisible(false);
		status.setForeground(AMBER);
		addRow(status);
		JPanel metrics = new JPanel(new GridLayout(4, 2, 4, 3));
		metrics.setOpaque(false);
		metrics.setAlignmentX(Component.LEFT_ALIGNMENT);
		for (JLabel label : new JLabel[]{fps, cpu, heap, patch, gameTick, cache, snapshot, failures})
		{
			label.setFont(label.getFont().deriveFont(11f));
			label.setForeground(GREEN);
			metrics.add(label);
		}
		body.add(metrics);
		addRow(new JLabel("Recent patch render (ms)"));
		body.add(history);
		addRow(new JLabel("Scenario (manual gameplay)"));
		scenario.setAlignmentX(Component.LEFT_ALIGNMENT);
		scenario.setMaximumSize(new Dimension(Integer.MAX_VALUE, 27));
		body.add(scenario);
		addRow(new JLabel("Capture duration"));
		duration.setSelectedIndex(1);
		duration.setAlignmentX(Component.LEFT_ALIGNMENT);
		duration.setMaximumSize(new Dimension(Integer.MAX_VALUE, 27));
		body.add(duration);
		capture.setAlignmentX(Component.LEFT_ALIGNMENT);
		capture.setMaximumSize(new Dimension(Integer.MAX_VALUE, 28));
		capture.addActionListener(event -> toggleCapture());
		body.add(capture);
		JPanel actions = new JPanel(new GridLayout(2, 2, 3, 3));
		actions.setOpaque(false);
		actions.setAlignmentX(Component.LEFT_ALIGNMENT);
		actions.add(details);
		actions.add(export);
		actions.add(compare);
		details.addActionListener(event -> showText("Benchmark report", last.detail()));
		export.addActionListener(event -> export());
		compare.addActionListener(event -> compare());
		body.add(actions);
		add(body);
		timer = new Timer(1000, event -> tick());
		updateControls();
	}

	private void addRow(JLabel label)
	{
		label.setFont(label.getFont().deriveFont(11f));
		label.setAlignmentX(Component.LEFT_ALIGNMENT);
		body.add(label);
	}

	@Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
	@Override public JComponent component() { return this; }

	@Override public void start()
	{
		enabled = true;
		updateControls();
	}

	@Override public void stop()
	{
		enabled = false;
		timer.stop();
		if (recorder.recording()) { finish(); }
		updateControls();
	}

	private void toggleCapture()
	{
		if (!enabled) { return; }
		if (recorder.recording()) { finish(); return; }
		if (recorder.start((DevBenchmarkRecorder.Scenario) scenario.getSelectedItem(), SECONDS[duration.getSelectedIndex()]))
		{
			last = null;
			tick();
			timer.start();
		}
		updateControls();
	}

	private void tick()
	{
		if (!recorder.recording()) { timer.stop(); return; }
		if (!recorder.active()) { finish(); return; }
		Runtime runtime = Runtime.getRuntime();
		long cpuMilliPercent = -1;
		java.lang.management.OperatingSystemMXBean os = ManagementFactory.getOperatingSystemMXBean();
		if (os instanceof com.sun.management.OperatingSystemMXBean)
		{
			double load = ((com.sun.management.OperatingSystemMXBean) os).getProcessCpuLoad();
			if (load >= 0 && Double.isFinite(load)) { cpuMilliPercent = Math.round(load * 100_000); }
		}
		recorder.telemetry(System.nanoTime(), cpuMilliPercent, runtime.totalMemory() - runtime.freeMemory());
		DevBenchmarkRecorder.Live live = recorder.live();
		if (live == null) { return; }
		status.setText("Recording " + (live.elapsed / 1_000_000_000) + "/" + live.seconds + " sec");
		showMetrics(live.summaries, live.counters);
		history.values = live.recentPatch;
		history.repaint();
	}

	private void finish()
	{
		timer.stop();
		last = recorder.finish();
		if (last != null)
		{
			status.setText(last.complete() ? "Capture complete" : "Partial capture saved in memory");
			showMetrics(last.summaries, last.counters);
		}
		updateControls();
	}

	private void showMetrics(Map<BenchmarkProbe.Metric, DevBenchmarkRecorder.Summary> metrics,
		Map<BenchmarkProbe.Counter, Long> counters)
	{
		fps.setText("FPS: " + mean(metrics, BenchmarkProbe.Metric.FPS_SAMPLE, ""));
		cpu.setText("JVM CPU: " + mean(metrics, BenchmarkProbe.Metric.PROCESS_CPU_SAMPLE, "%"));
		heap.setText("Heap: " + mean(metrics, BenchmarkProbe.Metric.HEAP_SAMPLE, " MiB"));
		patch.setText("Patch: " + mean(metrics, BenchmarkProbe.Metric.PATCH_OVERLAY, " ms"));
		gameTick.setText("Tick: " + mean(metrics, BenchmarkProbe.Metric.GAME_TICK, " ms"));
		cache.setText("Timer cache: " + rate(counters, BenchmarkProbe.Counter.TIMER_HIT, BenchmarkProbe.Counter.TIMER_MISS));
		snapshot.setText("Data cache: " + rate(counters, BenchmarkProbe.Counter.SNAPSHOT_HIT, BenchmarkProbe.Counter.SNAPSHOT_MISS));
		failures.setText("Failed calls: " + metrics.values().stream().mapToLong(s -> s.failures).sum());
	}

	private static String mean(Map<BenchmarkProbe.Metric, DevBenchmarkRecorder.Summary> metrics,
		BenchmarkProbe.Metric metric, String suffix)
	{
		DevBenchmarkRecorder.Summary s = metrics.get(metric);
		if (s == null) { return "—"; }
		double value = DevBenchmarkReport.value(metric, s.mean);
		int digits = DevBenchmarkReport.timing(metric) ? 3 : metric == BenchmarkProbe.Metric.PROCESS_CPU_SAMPLE ? 1 : 0;
		return String.format(java.util.Locale.ROOT, "%." + digits + "f", value) + suffix;
	}

	private static String rate(Map<BenchmarkProbe.Counter, Long> counters, BenchmarkProbe.Counter hit, BenchmarkProbe.Counter miss)
	{
		long h = counters.getOrDefault(hit, 0L), total = h + counters.getOrDefault(miss, 0L);
		return total == 0 ? "—" : Math.round(100.0 * h / total) + "%";
	}

	private void updateControls()
	{
		boolean running = recorder.recording();
		capture.setEnabled(enabled && !working);
		capture.setText(running ? "Stop benchmark" : "Start benchmark");
		scenario.setEnabled(enabled && !running && !working);
		duration.setEnabled(enabled && !running && !working);
		details.setEnabled(enabled && !running && last != null && !working);
		export.setEnabled(details.isEnabled());
		compare.setEnabled(details.isEnabled() && last.complete());
	}

	private void export()
	{
		final DevBenchmarkReport report = last;
		if (report == null || working) { return; }
		working = true;
		updateControls();
		new SwingWorker<Path, Void>()
		{
			@Override protected Path doInBackground() throws Exception
			{
				Files.createDirectories(EXPORT_DIR);
				String stem = "FPA-" + report.version + "-" + report.scenario.name() + "-" + STAMP.format(report.date)
					+ "-" + UUID.randomUUID().toString().substring(0, 8);
				Path csv = EXPORT_DIR.resolve(stem + ".csv"), json = EXPORT_DIR.resolve(stem + ".json");
				Files.writeString(csv, report.csv(), StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
				Files.writeString(json, report.json(), StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
				return csv;
			}
			@Override protected void done()
			{
				working = false;
				updateControls();
				try
				{
					Path path = get();
					if (enabled) { showText("CSV and JSON exported", "Saved in:\n" + path.getParent() + "\n\n" + path.getFileName()); }
				}
				catch (Exception ex) { if (enabled) { showText("Export error", "Could not finish export: " + ex.getMessage()); } }
			}
		}.execute();
	}

	private void compare()
	{
		final DevBenchmarkReport report = last;
		if (report == null || !report.complete() || working) { return; }
		JFileChooser chooser = new JFileChooser(EXPORT_DIR.toFile());
		chooser.setDialogTitle("Choose a prior benchmark CSV");
		chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Benchmark CSV", "csv"));
		if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) { return; }
		Path path = chooser.getSelectedFile().toPath();
		working = true;
		updateControls();
		new SwingWorker<String, Void>()
		{
			@Override protected String doInBackground() throws Exception
			{
				try (java.io.InputStream in = Files.newInputStream(path))
				{
					byte[] data = in.readNBytes(131_073);
					if (data.length > 131_072) { throw new IllegalArgumentException("Benchmark file too large."); }
					return report.compare(new String(data, StandardCharsets.UTF_8));
				}
			}
			@Override protected void done()
			{
				working = false;
				updateControls();
				try { String comparison = get(); if (enabled) { showText("Benchmark comparison", comparison); } }
				catch (Exception ex) { if (enabled) { showText("Comparison error", ex.getMessage()); } }
			}
		}.execute();
	}

	private void showText(String title, String text)
	{
		JTextArea area = new JTextArea(text, 21, 55);
		area.setEditable(false);
		area.setCaretPosition(0);
		JOptionPane.showMessageDialog(this, new JScrollPane(area), title, JOptionPane.PLAIN_MESSAGE);
	}

	private static final class History extends JComponent
	{
		private long[] values = new long[0];
		History()
		{
			setAlignmentX(Component.LEFT_ALIGNMENT);
			setPreferredSize(new Dimension(180, 40));
			setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
		}
		@Override protected void paintComponent(Graphics graphics)
		{
			super.paintComponent(graphics);
			int width = getWidth(), height = getHeight();
			graphics.setColor(ColorScheme.DARK_GRAY_COLOR);
			graphics.fillRect(0, 0, width, height);
			if (values.length < 2) { return; }
			long max = 1;
			for (long value : values) { max = Math.max(max, value); }
			graphics.setColor(GREEN);
			for (int i = 1; i < values.length; i++)
			{
				int x1 = (i - 1) * (width - 1) / (values.length - 1), x2 = i * (width - 1) / (values.length - 1);
				int y1 = height - 1 - (int) ((double) values[i - 1] / max * (height - 2));
				int y2 = height - 1 - (int) ((double) values[i] / max * (height - 2));
				graphics.drawLine(x1, y1, x2, y2);
			}
		}
	}
}
