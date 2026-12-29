package com.example.customclient.gui;

import java.util.ArrayList;
import java.util.List;

import com.example.customclient.conflict.ConflictManager;
import com.example.customclient.mod.ModManager;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;

/**
 * The Client tab of the interactive mod HUD. It holds the global conflict
 * settings: the Conflict Handling Mode dropdown, the Show Conflict
 * Notifications checkbox, the Debug Lock Logging checkbox, a mode description
 * and the current conflict list.
 * Left-click opens the dropdown or toggles the checkbox, right-click steps the
 * mode backward, and middle-click restores a default.
 */
public final class ConflictSettingsPanel {
	private static final int ACCENT = 0xFF2DD4BF;
	private static final int ENABLED = 0xFF4ADE80;
	private static final int BORDER = 0xFF32353E;
	private static final int ROW_BG = 0xFF292B32;
	private static final int ROW_HOVER = 0xFF383C46;
	private static final int DROPDOWN_BG = 0xFF1A1B1F;
	private static final int DROPDOWN_HOVER = 0xFF2C4745;
	private static final int TEXT = 0xFFF3F4F6;
	private static final int TEXT_SOFT = 0xFFD1D5DB;
	private static final int MUTED = 0xFF9CA3AF;
	private static final int DIM = 0xFF6B7280;
	private static final int GOOD = 0xFF4ADE80;
	private static final int WARN = 0xFFFBBF24;

	private static final int ROW_H = 16;
	private static final int GAP = 4;
	private static final int OPTION_H = 13;
	private static final int CHECK_SIZE = 7;

	private record Rect(int x, int y, int width, int height) {
		boolean contains(double mouseX, double mouseY) {
			return mouseX >= this.x && mouseX < this.x + this.width
					&& mouseY >= this.y && mouseY < this.y + this.height;
		}
	}

	private record Option(String label, Rect rect) {
	}

	private final ConflictManager conflicts;
	private boolean dropdownOpen;
	private Rect modeRow;
	private Rect modeBox;
	private Rect notifyRow;
	private Rect debugRow;
	private List<Option> options = List.of();
	private int panelX;
	private int panelW;
	private int panelTop;
	private int panelBottom;

	public ConflictSettingsPanel(ModManager modManager) {
		this.conflicts = modManager.getConflicts();
	}

	/**
	 * Closes the open dropdown, for example when the tab changes.
	 */
	public void resetInteraction() {
		this.dropdownOpen = false;
	}

	public void render(GuiGraphics graphics, Font font, int mouseX, int mouseY, int top, int bottom) {
		this.options = List.of();
		int x = ModHudRenderer.MARGIN;
		int width = Math.max(60, graphics.guiWidth() - ModHudRenderer.MARGIN * 2);
		this.panelX = x;
		this.panelW = width;
		this.panelTop = top;
		this.panelBottom = bottom;

		int y = top;
		graphics.drawString(font, "Conflict Manager", x, y, TEXT, true);
		y += font.lineHeight + 2;

		for (String line : wrap(font, "Choose how modules that share a conflict group are handled when both are on.",
				width)) {
			graphics.drawString(font, line, x, y, MUTED, false);
			y += font.lineHeight + 1;
		}

		y += GAP;

		// Conflict Handling Mode row.
		this.modeRow = new Rect(x, y, width, ROW_H);
		boolean modeHover = this.modeRow.contains(mouseX, mouseY);
		ModHudRenderer.fillRounded(graphics, x, y, width, ROW_H, modeHover ? ROW_HOVER : ROW_BG);
		graphics.renderOutline(x, y, width, ROW_H, modeHover ? ACCENT : BORDER);
		int rowTextY = y + (ROW_H - font.lineHeight) / 2;
		graphics.drawString(font, "Conflict Handling Mode", x + 5, rowTextY, TEXT, false);

		int boxW = Math.min(120, Math.max(74, width / 3));
		int boxX = x + width - boxW - 4;
		int boxY = y + 2;
		int boxH = ROW_H - 4;
		this.modeBox = new Rect(boxX, boxY, boxW, boxH);
		boolean boxHover = this.modeBox.contains(mouseX, mouseY);
		ModHudRenderer.fillRounded(graphics, boxX, boxY, boxW, boxH,
				this.dropdownOpen ? DROPDOWN_HOVER : boxHover ? ROW_HOVER : DROPDOWN_BG);
		graphics.renderOutline(boxX, boxY, boxW, boxH, this.dropdownOpen ? ACCENT : BORDER);
		String modeLabel = ModHudRenderer.trimText(font, this.conflicts.getMode(), boxW - 16);
		graphics.drawString(font, modeLabel, boxX + 4, boxY + (boxH - font.lineHeight) / 2, TEXT_SOFT, false);
		graphics.drawString(font, this.dropdownOpen ? "^" : "v", boxX + boxW - 8,
				boxY + (boxH - font.lineHeight) / 2, MUTED, false);
		y += ROW_H + GAP;

		// Show Conflict Notifications row.
		this.notifyRow = new Rect(x, y, width, ROW_H);
		boolean notifyHover = this.notifyRow.contains(mouseX, mouseY);
		ModHudRenderer.fillRounded(graphics, x, y, width, ROW_H, notifyHover ? ROW_HOVER : ROW_BG);
		graphics.renderOutline(x, y, width, ROW_H, notifyHover ? ACCENT : BORDER);
		boolean show = this.conflicts.showsNotifications();
		int checkX = x + 5;
		int checkY = y + (ROW_H - CHECK_SIZE) / 2;
		int boxBorder = notifyHover ? TEXT_SOFT : DIM;

		if (show) {
			graphics.fill(checkX, checkY, checkX + CHECK_SIZE, checkY + CHECK_SIZE, ENABLED);
		} else {
			graphics.fill(checkX, checkY, checkX + CHECK_SIZE, checkY + 1, boxBorder);
			graphics.fill(checkX, checkY + CHECK_SIZE - 1, checkX + CHECK_SIZE, checkY + CHECK_SIZE, boxBorder);
			graphics.fill(checkX, checkY, checkX + 1, checkY + CHECK_SIZE, boxBorder);
			graphics.fill(checkX + CHECK_SIZE - 1, checkY, checkX + CHECK_SIZE, checkY + CHECK_SIZE, boxBorder);
		}

		graphics.drawString(font, "Show Conflict Notifications", checkX + CHECK_SIZE + 5,
				y + (ROW_H - font.lineHeight) / 2, show ? TEXT : TEXT_SOFT, false);
		y += ROW_H + GAP;

		// Debug Lock Logging row.
		this.debugRow = new Rect(x, y, width, ROW_H);
		boolean debugHover = this.debugRow.contains(mouseX, mouseY);
		ModHudRenderer.fillRounded(graphics, x, y, width, ROW_H, debugHover ? ROW_HOVER : ROW_BG);
		graphics.renderOutline(x, y, width, ROW_H, debugHover ? ACCENT : BORDER);
		boolean debug = this.conflicts.isLockLoggingEnabled();
		int debugCheckY = y + (ROW_H - CHECK_SIZE) / 2;
		int debugBoxBorder = debugHover ? TEXT_SOFT : DIM;

		if (debug) {
			graphics.fill(checkX, debugCheckY, checkX + CHECK_SIZE, debugCheckY + CHECK_SIZE, ENABLED);
		} else {
			graphics.fill(checkX, debugCheckY, checkX + CHECK_SIZE, debugCheckY + 1, debugBoxBorder);
			graphics.fill(checkX, debugCheckY + CHECK_SIZE - 1, checkX + CHECK_SIZE, debugCheckY + CHECK_SIZE,
					debugBoxBorder);
			graphics.fill(checkX, debugCheckY, checkX + 1, debugCheckY + CHECK_SIZE, debugBoxBorder);
			graphics.fill(checkX + CHECK_SIZE - 1, debugCheckY, checkX + CHECK_SIZE, debugCheckY + CHECK_SIZE,
					debugBoxBorder);
		}

		graphics.drawString(font, "Debug Lock Logging", checkX + CHECK_SIZE + 5,
				y + (ROW_H - font.lineHeight) / 2, debug ? TEXT : TEXT_SOFT, false);
		y += ROW_H + 5;

		// Mode explanation.
		for (String line : wrap(font, modeDescription(this.conflicts.getMode()), width)) {
			graphics.drawString(font, line, x, y, TEXT_SOFT, false);
			y += font.lineHeight + 1;
		}

		y += GAP + 2;

		// Active conflict summary.
		graphics.drawString(font, "Active conflicts", x, y, TEXT, true);
		y += font.lineHeight + 2;
		List<String> active = this.conflicts.describeActiveConflicts();

		if (active.isEmpty()) {
			graphics.drawString(font, "None. Every enabled module is in its own conflict groups.", x, y, GOOD, false);
		} else {
			int shown = 0;

			for (String line : active) {
				if (y + font.lineHeight > bottom) {
					break;
				}

				graphics.drawString(font, ModHudRenderer.trimText(font, "- " + line, width), x, y, WARN, false);
				y += font.lineHeight + 1;
				shown++;
			}

			if (shown < active.size() && y + font.lineHeight <= bottom) {
				graphics.drawString(font, "+" + (active.size() - shown) + " more", x, y, MUTED, false);
			}
		}

		// The open dropdown draws last, on top of the rows and summary.
		if (this.dropdownOpen) {
			this.drawDropdown(graphics, font, mouseX, mouseY);
		}
	}

	private void drawDropdown(GuiGraphics graphics, Font font, int mouseX, int mouseY) {
		List<Option> list = new ArrayList<>();
		List<String> modes = this.conflicts.getModeSetting().getModes();
		int listX = this.modeBox.x();
		int listW = Math.max(this.modeBox.width(), 96);
		int listY = this.modeBox.y() + this.modeBox.height() + 1;
		graphics.fill(listX, listY, listX + listW, listY + modes.size() * OPTION_H + 2, DROPDOWN_BG);
		graphics.renderOutline(listX, listY, listW, modes.size() * OPTION_H + 2, ACCENT);
		String current = this.conflicts.getMode();

		for (int i = 0; i < modes.size(); i++) {
			String label = modes.get(i);
			Rect rect = new Rect(listX + 1, listY + 1 + i * OPTION_H, listW - 2, OPTION_H);
			boolean hovered = rect.contains(mouseX, mouseY);
			boolean selected = label.equals(current);

			if (hovered) {
				ModHudRenderer.fillRounded(graphics, rect.x(), rect.y(), rect.width(), rect.height(), DROPDOWN_HOVER);
			}

			graphics.drawString(font, label, rect.x() + 4, rect.y() + (rect.height() - font.lineHeight) / 2,
					selected ? ACCENT : hovered ? TEXT : TEXT_SOFT, false);
			list.add(new Option(label, rect));
		}

		this.options = list;
	}

	private static String modeDescription(String mode) {
		if (ConflictManager.MODE_BLOCK_ENABLE.equals(mode)) {
			return "Block Enable refuses a module or sub-toggle while a conflicting one is active.";
		}

		if (ConflictManager.MODE_WARN_ONLY.equals(mode)) {
			return "Warn Only lets both stay on and logs a warning. For debugging only.";
		}

		return "Auto-Disable turns off the older conflicting standalone module when a new one turns on. "
				+ "While Elytra Macing is on, matching standalone modules are turned off; turn one on again after "
				+ "its sub-toggle or Elytra Macing is off.";
	}

	private static List<String> wrap(Font font, String text, int maxWidth) {
		List<String> lines = new ArrayList<>();

		if (text == null || text.isBlank() || maxWidth <= 0) {
			return lines;
		}

		StringBuilder current = new StringBuilder();

		for (String word : text.trim().split("\\s+")) {
			String candidate = current.length() == 0 ? word : current + " " + word;

			if (current.length() == 0 || font.width(candidate) <= maxWidth) {
				current.setLength(0);
				current.append(candidate);
			} else {
				lines.add(current.toString());
				current.setLength(0);
				current.append(word);
			}
		}

		if (current.length() > 0) {
			lines.add(current.toString());
		}

		return lines;
	}

	public boolean mouseClicked(MouseButtonEvent event) {
		double mouseX = event.x();
		double mouseY = event.y();
		int button = event.button();

		if (this.dropdownOpen) {
			for (Option option : this.options) {
				if (option.rect().contains(mouseX, mouseY)) {
					if (button == 0) {
						this.conflicts.getModeSetting().set(option.label());
						this.dropdownOpen = false;
					}

					return true;
				}
			}

			this.dropdownOpen = false;
			return true;
		}

		if (this.modeRow != null && this.modeRow.contains(mouseX, mouseY)) {
			if (button == 0) {
				this.dropdownOpen = true;
			} else if (button == 1) {
				this.conflicts.getModeSetting().adjust(-1, false);
			} else if (button == 2) {
				this.conflicts.getModeSetting().reset();
			}

			return true;
		}

		if (this.notifyRow != null && this.notifyRow.contains(mouseX, mouseY)) {
			if (button == 0 || button == 1) {
				this.conflicts.getNotificationsSetting().set(!this.conflicts.showsNotifications());
			} else if (button == 2) {
				this.conflicts.getNotificationsSetting().reset();
			}

			return true;
		}

		if (this.debugRow != null && this.debugRow.contains(mouseX, mouseY)) {
			if (button == 0 || button == 1) {
				this.conflicts.getLockLoggingSetting().set(!this.conflicts.isLockLoggingEnabled());
			} else if (button == 2) {
				this.conflicts.getLockLoggingSetting().reset();
			}

			return true;
		}

		return mouseX >= this.panelX && mouseX < this.panelX + this.panelW
				&& mouseY >= this.panelTop && mouseY < this.panelBottom;
	}

	public boolean mouseScrolled(double x, double y, double scrollY) {
		if (this.dropdownOpen) {
			this.dropdownOpen = false;
			return true;
		}

		return false;
	}

	public boolean keyPressed(KeyEvent event) {
		if (this.dropdownOpen && event.isEscape()) {
			this.dropdownOpen = false;
			return true;
		}

		return false;
	}
}
