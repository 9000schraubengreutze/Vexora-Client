package com.example.customclient.gui;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import com.example.customclient.keybind.Keybind;
import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModManager;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.input.MouseButtonEvent;

/**
 * The Active tab of the interactive mod HUD: one list of every module that is
 * currently on, colored by category. Left-click a row to open its settings
 * card; right-click a row to turn the module off. The list scrolls when it
 * does not fit and refreshes every frame, so toggles from other tabs or
 * hotkeys show up at once.
 */
public final class ActiveModulesPanel {
	private static final int BORDER = 0xFF32353E;
	private static final int ROW_BG = 0xFF292B32;
	private static final int ROW_HOVER = 0xFF383C46;
	private static final int HEADER_BG = 0xFF25272E;
	private static final int TEXT = 0xFFF3F4F6;
	private static final int TEXT_SOFT = 0xFFD1D5DB;
	private static final int MUTED = 0xFF9CA3AF;
	private static final int DIM = 0xFF6B7280;
	private static final int ROW_H = 15;
	private static final int HEADER_H = 11;

	private record Rect(int x, int y, int width, int height) {
		boolean contains(double mouseX, double mouseY) {
			return mouseX >= this.x && mouseX < this.x + this.width
					&& mouseY >= this.y && mouseY < this.y + this.height;
		}
	}

	private record ActiveRow(ClientMod mod, Rect rect) {
	}

	private final ModManager modManager;
	private final Consumer<ClientMod> openSettings;
	private double scroll;
	private int maxScroll;
	private int panelX;
	private int panelW;
	private int panelTop;
	private int panelBottom;
	private int rowsTop;
	private int rowsBottom;
	private int colCategoryX;
	private int colKeyX;
	private List<ActiveRow> rows = List.of();

	public ActiveModulesPanel(ModManager modManager, Consumer<ClientMod> openSettings) {
		this.modManager = modManager;
		this.openSettings = openSettings;
	}

	/** Keeps the API of the other tab panels; the Active list has no edit mode. */
	public void resetInteraction() {
	}

	public void render(GuiGraphics graphics, Font font, int mouseX, int mouseY, int top, int bottom) {
		this.rows = List.of();
		int x = ModHudRenderer.MARGIN;
		int width = Math.max(60, graphics.guiWidth() - ModHudRenderer.MARGIN * 2);
		this.panelX = x;
		this.panelW = width;
		this.panelTop = top;
		this.panelBottom = bottom;

		List<ClientMod> active = new ArrayList<>();

		for (ClientMod mod : this.modManager.getMods()) {
			if (mod.isEnabled()) {
				active.add(mod);
			}
		}

		int y = top + 6;
		String title = "Active Modules (" + active.size() + ")";
		graphics.drawString(font, title, x + 6, y, TEXT, true);
		y += font.lineHeight + 3;
		graphics.drawString(font, "Left-click: settings  |  Right-click: turn off", x + 6, y, MUTED, false);
		y += font.lineHeight + 6;

		int nameW = Math.max(50, Math.round(width * 0.42f));
		int categoryW = Math.max(44, Math.round(width * 0.30f));
		this.colCategoryX = x + nameW;
		this.colKeyX = this.colCategoryX + categoryW;

		// Table header.
		ModHudRenderer.fillRounded(graphics, x, y, width, HEADER_H, HEADER_BG);
		int headerY = y + (HEADER_H - font.lineHeight) / 2;
		graphics.drawString(font, "MODULE", x + 9, headerY, DIM, false);
		graphics.drawString(font, "CATEGORY", this.colCategoryX + 4, headerY, DIM, false);
		graphics.drawString(font, "KEY", this.colKeyX + 4, headerY, DIM, false);
		y += HEADER_H + 2;

		this.rowsTop = y;
		this.rowsBottom = bottom;
		int viewHeight = Math.max(0, this.rowsBottom - this.rowsTop);
		int max = Math.max(0, active.size() * ROW_H - viewHeight);
		this.maxScroll = max;
		this.scroll = ModHudRenderer.clamp(this.scroll, 0.0, max);
		int scrollPx = (int) Math.round(this.scroll);

		graphics.enableScissor(x, this.rowsTop, x + width, this.rowsBottom);

		if (viewHeight > 0 && active.isEmpty()) {
			graphics.drawString(font, "No modules are enabled. Turn one on in the Mods tab or with its hotkey.",
					x + 9, this.rowsTop + 4, MUTED, false);
		}

		List<ActiveRow> built = new ArrayList<>();

		for (int index = 0; index < active.size(); index++) {
			ClientMod mod = active.get(index);
			int rowY = this.rowsTop + index * ROW_H - scrollPx;
			int rowH = ROW_H - 1;

			if (rowY + rowH <= this.rowsTop || rowY >= this.rowsBottom) {
				continue;
			}

			Rect rect = new Rect(x, rowY, width, rowH);
			built.add(new ActiveRow(mod, rect));
			boolean hovered = rect.contains(mouseX, mouseY);
			int color = ModHudRenderer.categoryColor(mod.getCategory());
			ModHudRenderer.fillRounded(graphics, x, rowY, width, rowH, hovered ? ROW_HOVER : ROW_BG);
			graphics.fill(x + 2, rowY + 2, x + 4, rowY + rowH - 2, color);
			int textY = rowY + (rowH - font.lineHeight) / 2;
			graphics.drawString(font, ModHudRenderer.trimText(font, mod.getName(), nameW - 13), x + 9, textY,
					hovered ? TEXT : TEXT_SOFT, false);
			graphics.drawString(font, ModHudRenderer.trimText(font, mod.getCategory().getDisplayName(),
					Math.max(0, categoryW - 8)), this.colCategoryX + 4, textY, color, false);

			String keyLabel = "None";
			InputConstants.Key key = this.modManager.getKeybinds().getKey(mod);

			if (key != null) {
				keyLabel = Keybind.keyLabel(key);
			}

			graphics.drawString(font, ModHudRenderer.trimText(font, keyLabel, Math.max(0, x + width - this.colKeyX - 8)),
					this.colKeyX + 4, textY, MUTED, false);
		}

		this.rows = built;
		graphics.disableScissor();

		if (max > 0 && viewHeight > 0) {
			ModHudRenderer.drawScrollbar(graphics, x + width - 4, this.rowsTop, viewHeight, this.scroll, max);
		}

		graphics.renderOutline(x, top, width, Math.max(1, bottom - top), BORDER);
	}

	public boolean mouseClicked(MouseButtonEvent event) {
		double mouseX = event.x();
		double mouseY = event.y();

		for (ActiveRow row : this.rows) {
			if (row.rect().contains(mouseX, mouseY)) {
				if (event.button() == 1) {
					row.mod().toggle();
				} else if (event.button() == 0) {
					this.openSettings.accept(row.mod());
				}

				return true;
			}
		}

		return mouseX >= this.panelX && mouseX < this.panelX + this.panelW
				&& mouseY >= this.panelTop && mouseY < this.panelBottom;
	}

	public boolean mouseScrolled(double x, double y, double scrollY) {
		if (x < this.panelX || x >= this.panelX + this.panelW || y < this.rowsTop || y >= this.rowsBottom) {
			return false;
		}

		this.scroll = ModHudRenderer.clamp(this.scroll - scrollY * ROW_H * 1.5, 0.0, this.maxScroll);
		return true;
	}
}
