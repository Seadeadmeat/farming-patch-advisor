package com.farmingpatchadvisor;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Point;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.Popup;
import javax.swing.PopupFactory;
import javax.swing.Timer;
import javax.swing.plaf.basic.BasicHTML;
import javax.swing.text.View;
import net.runelite.client.ui.ColorScheme;

/** A short message below a component that closes by itself. Use from the event dispatch thread. */
final class Toast
{
	private static final int VISIBLE_MILLIS = 5000;
	private static final int PADDING = 8;

	private final JComponent anchor;
	private final Timer timer = new Timer(VISIBLE_MILLIS, event -> hide());
	private Popup popup;

	Toast(JComponent anchor)
	{
		this.anchor = anchor;
		timer.setRepeats(false);
	}

	void show(String message)
	{
		hide();
		if (!anchor.isShowing()) { return; }
		Point corner = anchor.getLocationOnScreen();
		popup = PopupFactory.getSharedInstance().getPopup(anchor, label(message, anchor.getWidth()),
			corner.x, corner.y + anchor.getHeight() + 4);
		popup.show();
		timer.restart();
	}

	void hide()
	{
		timer.stop();
		if (popup != null)
		{
			popup.hide();
			popup = null;
		}
	}

	/** Wraps the message to the given width, so it stays within the side panel. */
	static JLabel label(String message, int width)
	{
		int border = 2 * (PADDING + 1);
		JLabel label = new JLabel("<html>" + message + "</html>");
		label.setOpaque(true);
		label.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		label.setForeground(Color.WHITE);
		label.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(ColorScheme.BRAND_ORANGE),
			BorderFactory.createEmptyBorder(PADDING, PADDING, PADDING, PADDING)));
		// A label reports the height of unwrapped text, so measure it at this width.
		View view = (View) label.getClientProperty(BasicHTML.propertyKey);
		view.setSize(width - border, 0);
		label.setPreferredSize(new Dimension(width, (int) Math.ceil(view.getPreferredSpan(View.Y_AXIS)) + border));
		return label;
	}
}
