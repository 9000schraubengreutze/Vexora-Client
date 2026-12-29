package com.example.customclient.gui;

import java.util.List;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

/**
 * Draws the optional Velocity visuals: the crosshair badge and the corner
 * panel. Both take ready-made text lines with their colors; the module builds
 * those lines when its analysis refreshes, so drawing stays cheap.
 */
public final class VelocityOverlay {
	public static final int HUD_BACKGROUND = 0xB80B0F1A;
	public static final int INDICATOR_BACKGROUND = 0x990B0F1A;

	/** Distance from the crosshair centre to the indicator badge. */
	private static final int INDICATOR_ABOVE = 24;
	private static final int INDICATOR_BELOW = 24;
	private static final int INDICATOR_SIDE = 28;
	private static final int INDICATOR_PADDING_X = 4;
	private static final int INDICATOR_PADDING_Y = 3;
	private static final int PANEL_PADDING_X = 6;
	private static final int PANEL_PADDING_Y = 5;
	private static final int PANEL_MARGIN = 5;

	/**
	 * One line of text with its color.
	 */
	public record Line(String text, int color) {
	}

	private VelocityOverlay() {
	}

	/**
	 * Draws the crosshair badge at the chosen place around the crosshair.
	 * {@code flash} draws an outline in the accent color while a knockback is
	 * fresh. An empty line list draws nothing.
	 */
	public static void drawIndicator(GuiGraphics graphics, Font font, int guiWidth, int guiHeight, String position,
			List<Line> lines, int accent, boolean flash) {
		if (lines.isEmpty()) {
			return;
		}

		int lineStep = font.lineHeight + 2;
		int textWidth = 0;

		for (Line line : lines) {
			textWidth = Math.max(textWidth, font.width(line.text()));
		}

		int width = textWidth + INDICATOR_PADDING_X * 2;
		int height = lines.size() * lineStep + INDICATOR_PADDING_Y * 2 - 2;
		int centerX = guiWidth / 2;
		int centerY = guiHeight / 2;
		int x;
		int y;

		switch (position) {
			case "Below Crosshair" -> {
				x = centerX - width / 2;
				y = centerY + INDICATOR_BELOW;
			}
			case "Left of Crosshair" -> {
				x = centerX - INDICATOR_SIDE - width;
				y = centerY - height / 2;
			}
			case "Right of Crosshair" -> {
				x = centerX + INDICATOR_SIDE;
				y = centerY - height / 2;
			}
			default -> {
				x = centerX - width / 2;
				y = centerY - INDICATOR_ABOVE - height;
			}
		}

		x = (int) ModHudRenderer.clamp(x, 2.0, Math.max(2.0, guiWidth - width - 2.0));
		y = (int) ModHudRenderer.clamp(y, 2.0, Math.max(2.0, guiHeight - height - 2.0));

		graphics.fill(x, y, x + width, y + height, INDICATOR_BACKGROUND);

		if (flash) {
			graphics.renderOutline(x, y, width, height, accent);
		}

		int textY = y + INDICATOR_PADDING_Y;

		for (Line line : lines) {
			graphics.drawString(font, line.text(), x + INDICATOR_PADDING_X, textY, line.color(), true);
			textY += lineStep;
		}
	}

	/**
	 * Draws the Velocity corner panel in the chosen screen corner. With
	 * {@code background} on it gets a dark box with an accent strip on the
	 * left. An empty line list draws nothing.
	 */
	public static void drawPanel(GuiGraphics graphics, Font font, int guiWidth, int guiHeight, List<Line> lines,
			boolean background, String corner, int accent) {
		if (lines.isEmpty()) {
			return;
		}

		int lineStep = font.lineHeight + 2;
		int textWidth = 0;

		for (Line line : lines) {
			textWidth = Math.max(textWidth, font.width(line.text()));
		}

		int width = textWidth + PANEL_PADDING_X * 2 + (background ? 2 : 0);
		int height = lines.size() * lineStep + PANEL_PADDING_Y * 2 - 2;
		boolean alignRight = corner.endsWith("Right");
		boolean alignBottom = corner.startsWith("Bottom");
		int x = alignRight ? guiWidth - width - PANEL_MARGIN : PANEL_MARGIN;
		int y = alignBottom ? guiHeight - height - PANEL_MARGIN : PANEL_MARGIN;

		if (background) {
			graphics.fill(x, y, x + width, y + height, HUD_BACKGROUND);
			graphics.fill(x, y, x + 2, y + height, accent);
		}

		int textX = x + PANEL_PADDING_X + (background ? 2 : 0);
		int textY = y + PANEL_PADDING_Y;

		for (Line line : lines) {
			graphics.drawString(font, line.text(), textX, textY, line.color(), true);
			textY += lineStep;
		}
	}
}
