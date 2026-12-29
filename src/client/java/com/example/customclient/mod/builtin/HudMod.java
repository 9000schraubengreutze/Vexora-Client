package com.example.customclient.mod.builtin;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.example.customclient.gui.ClientBranding;
import com.example.customclient.gui.ModMenuScreen;
import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.setting.BooleanSetting;
import com.example.customclient.setting.ModeSetting;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

/**
 * A small information panel. This is also a full example of HUD settings.
 */
public final class HudMod extends ClientMod {
	public static final String ID = "hud";

	private static final int ACCENT = 0xFF5EEAD4;
	private static final int TEXT = 0xFFF1F5F9;
	private static final int MUTED = 0xFF94A3B8;

	private final BooleanSetting showFps = this.add(new BooleanSetting(
			"show_fps", "Show FPS", "Draw your current frame rate.", true));
	private final BooleanSetting showCoords = this.add(new BooleanSetting(
			"show_coords", "Show coordinates", "Draw your X, Y and Z position.", true));
	private final BooleanSetting showFacing = this.add(new BooleanSetting(
			"show_facing", "Show facing", "Draw the direction you are looking.", true));
	private final BooleanSetting showLogo = this.add(new BooleanSetting(
			"show_logo", "Show logo", "Draw the VEXORA logo in the HUD panel and the ClickGUI header.", true));
	private final BooleanSetting background = this.add(new BooleanSetting(
			"background", "Background", "Draw a dark box behind the HUD.", true));
	private static final int PADDING_X = 6;
	private static final int PADDING_Y = 5;
	private static final int MARGIN = 5;
	private static final int LOGO_MAX_WIDTH = 66;
	private static final int LOGO_MAX_HEIGHT = 18;
	private static final int LOGO_GAP = 3;

	private record PanelMetrics(int lineStep, boolean background, ClientBranding.LogoSize logo,
			int logoBlockHeight, int width, int height) {
	}

	/**
	 * Screen bounds of the passive HUD info box.
	 */
	public record Bounds(int x, int y, int width, int height) {
	}

	private final ModeSetting corner = this.add(new ModeSetting(
			"corner", "Screen corner", "Where the HUD sits on screen.",
			List.of("Top Left", "Top Right", "Bottom Left", "Bottom Right"),
			"Top Left"));

	public HudMod() {
		super(ID, "HUD", "Draws a small information panel on your screen.", ModCategory.HUD, InputConstants.UNKNOWN.getValue(), true);
	}

	public boolean showLogo() {
		return this.showLogo.get();
	}

	@Override
	public void onHudRender(GuiGraphics graphics, Minecraft client) {
		if (client.player == null || client.screen instanceof ModMenuScreen) {
			return;
		}

		List<String> lines = buildLines(client);
		List<Integer> colors = new ArrayList<>();

		colors.add(ACCENT);

		if (this.showFps.get()) {
			colors.add(TEXT);
		}

		if (this.showCoords.get()) {
			colors.add(TEXT);
		}

		if (this.showFacing.get()) {
			colors.add(MUTED);
		}

		Font font = client.font;
		PanelMetrics metrics = this.measure(font, lines, client);
		int guiWidth = graphics.guiWidth();
		int guiHeight = graphics.guiHeight();
		boolean alignRight = this.corner.get().endsWith("Right");
		boolean alignBottom = this.corner.get().startsWith("Bottom");
		int x = alignRight ? guiWidth - metrics.width() - MARGIN : MARGIN;
		int y = alignBottom ? guiHeight - metrics.height() - MARGIN : MARGIN;

		if (metrics.background()) {
			graphics.fill(x, y, x + metrics.width(), y + metrics.height(), 0xB80B0F1A);
			graphics.fill(x, y, x + 2, y + metrics.height(), ACCENT);
		}

		int textX = x + PADDING_X + (metrics.background() ? 2 : 0);
		int textY = y + PADDING_Y;

		if (metrics.logo().visible() && ClientBranding.drawLogo(graphics, client, textX, textY, metrics.logo())) {
			textY += metrics.logoBlockHeight();
		}

		for (int index = 0; index < lines.size(); index++) {
			graphics.drawString(font, lines.get(index), textX, textY, colors.get(index), true);
			textY += metrics.lineStep();
		}
	}

	/**
	 * Bounds of the passive info box, or {@code null} when the player is not in a world.
	 */
	public Bounds getPassiveBounds(Minecraft client, Font font, int guiWidth, int guiHeight) {
		if (client.player == null) {
			return null;
		}

		List<String> lines = buildLines(client);
		PanelMetrics metrics = this.measure(font, lines, client);
		int x = this.corner.get().endsWith("Right") ? guiWidth - metrics.width() - MARGIN : MARGIN;
		int y = this.corner.get().startsWith("Bottom") ? guiHeight - metrics.height() - MARGIN : MARGIN;
		return new Bounds(x, y, metrics.width(), metrics.height());
	}

	private PanelMetrics measure(Font font, List<String> lines, Minecraft client) {
		int lineStep = font.lineHeight + 2;
		boolean drawBackground = this.background.get();
		ClientBranding.LogoSize logo = this.logoSize(client);
		int logoBlockHeight = logo.visible() ? logo.height() + LOGO_GAP : 0;
		int contentWidth = Math.max(linesWidth(font, lines), logo.width());
		int width = contentWidth + PADDING_X * 2 + (drawBackground ? 2 : 0);
		int height = logoBlockHeight + lines.size() * lineStep + PADDING_Y * 2 - 2;
		return new PanelMetrics(lineStep, drawBackground, logo, logoBlockHeight, width, height);
	}

	private ClientBranding.LogoSize logoSize(Minecraft client) {
		if (!this.showLogo.get() || !ClientBranding.hasLogo(client)) {
			return new ClientBranding.LogoSize(0, 0);
		}

		return ClientBranding.fitLogo(LOGO_MAX_WIDTH, LOGO_MAX_HEIGHT);
	}

	private List<String> buildLines(Minecraft client) {
		List<String> lines = new ArrayList<>();
		lines.add(ClientBranding.NAME);

		if (this.showFps.get()) {
			lines.add(client.getFps() + " FPS");
		}

		if (this.showCoords.get()) {
			lines.add(String.format(Locale.ROOT, "XYZ: %.1f, %.1f, %.1f",
					client.player.getX(), client.player.getY(), client.player.getZ()));
		}

		if (this.showFacing.get()) {
			lines.add("Facing " + client.player.getDirection().getName().toUpperCase(Locale.ROOT));
		}

		return lines;
	}

	private static int linesWidth(Font font, List<String> lines) {
		int width = 0;

		for (String line : lines) {
			width = Math.max(width, font.width(line));
		}

		return width;
	}
}
