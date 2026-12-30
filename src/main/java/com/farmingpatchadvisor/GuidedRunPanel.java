package com.farmingpatchadvisor;

import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.util.function.Consumer;
import javax.swing.AbstractButton;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import net.runelite.client.ui.ColorScheme;

/** Start button for a guided run, replaced by its progress and controls while one is active. */
final class GuidedRunPanel extends JPanel
{
	private final JButton start = new JButton("Start guided run");
	private final JButton path = new JButton("Show path");
	private final JButton skip = new JButton("Skip");
	private final JButton stop = new JButton("Stop");
	private final JLabel title = new JLabel();
	private final JLabel summary = new JLabel();
	private final JPanel controls = new JPanel(new GridLayout(1, 3, 4, 0));
	private final Toast toast = new Toast(start);
	private GuidedFarmRun.Status shown;

	GuidedRunPanel(Consumer<AbstractButton> style, Runnable onStart, Runnable onPath, Runnable onSkip, Runnable onStop)
	{
		setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
		setOpaque(false);
		setAlignmentX(Component.LEFT_ALIGNMENT);
		title.setForeground(Color.WHITE);
		summary.setForeground(ColorScheme.LIGHT_GRAY_COLOR);
		for (JLabel label : new JLabel[]{title, summary}) { label.setAlignmentX(Component.LEFT_ALIGNMENT); }
		for (JButton button : new JButton[]{start, path, skip, stop}) { style.accept(button); }
		start.setAlignmentX(Component.LEFT_ALIGNMENT);
		start.setMaximumSize(new Dimension(Integer.MAX_VALUE, 28));
		path.setToolTipText("Draw the path to this stop again");
		skip.setToolTipText("Go to the next stop without finishing this one");
		stop.setToolTipText("End the guided run and clear its path");
		start.addActionListener(event -> onStart.run());
		path.addActionListener(event -> onPath.run());
		skip.addActionListener(event -> onSkip.run());
		stop.addActionListener(event -> onStop.run());
		controls.setOpaque(false);
		controls.setAlignmentX(Component.LEFT_ALIGNMENT);
		controls.setMaximumSize(new Dimension(Integer.MAX_VALUE, 28));
		controls.add(path);
		controls.add(skip);
		controls.add(stop);
		add(start);
		add(title);
		add(summary);
		add(Box.createVerticalStrut(4));
		add(controls);
		update(GuidedFarmRun.Status.IDLE, false);
	}

	void update(GuidedFarmRun.Status status, boolean loggedIn)
	{
		start.setEnabled(loggedIn);
		start.setToolTipText(!loggedIn ? "Log in to start a guided run"
			: "Follow a Shortest Path route through the selected farm run. Open your bank first to include item pickups.");
		if (status == shown) { return; }
		shown = status;
		start.setVisible(!status.active);
		controls.setVisible(status.active);
		title.setText(status.title);
		title.setVisible(!status.title.isEmpty());
		summary.setText(status.summary);
		summary.setVisible(!status.summary.isEmpty());
		String tooltip = status.details.isEmpty() ? null
			: "<html>" + String.join("<br>", status.details) + "</html>";
		title.setToolTipText(tooltip);
		summary.setToolTipText(tooltip);
		revalidate();
		repaint();
		if (status.toast.isEmpty()) { toast.hide(); }
		else { toast.show(status.toast); }
	}

	@Override
	public void removeNotify()
	{
		toast.hide();
		super.removeNotify();
	}
}
