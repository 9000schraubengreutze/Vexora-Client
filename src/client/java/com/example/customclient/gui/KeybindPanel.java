package com.example.customclient.gui;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

import com.example.customclient.keybind.Keybind;
import com.example.customclient.keybind.KeybindManager;
import com.example.customclient.keybind.KeybindStatus;
import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.mod.ModManager;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;

/**
 * The Keybinds tab of the interactive mod HUD. It shows one row per mod with
 * the module name, the assigned key, the activation mode and the key bind
 * status. Left-click a key cell to assign a keyboard key or mouse button,
 * right-click to clear it, middle-click to restore the default key. Left-click
 * a mode cell to cycle the activation mode, right-click to cycle backward and
 * middle-click to reset it to Toggle. Left-click a module name to open its
 * settings card.
 */
public final class KeybindPanel {
	private static final int ACCENT = 0xFF2DD4BF;
	private static final int ENABLED = 0xFF4ADE80;
	private static final int BORDER = 0xFF32353E;
	private static final int ROW_BG = 0xFF292B32;
	private static final int ROW_HOVER = 0xFF383C46;
	private static final int HEADER_BG = 0xFF25272E;
	private static final int BOUND_BG = 0xFF223634;
	private static final int BOUND_HOVER = 0xFF2C4745;
	private static final int CONFLICT_BG = 0xFF3A2A2C;
	private static final int CONFLICT_HOVER = 0xFF4A3436;
	private static final int INPUT_BG = 0xFF1A1B1F;
	private static final int TEXT = 0xFFF3F4F6;
	private static final int TEXT_SOFT = 0xFFD1D5DB;
	private static final int MUTED = 0xFF9CA3AF;
	private static final int DIM = 0xFF6B7280;
	private static final int WARN = 0xFFFBBF24;
	private static final int CONFLICT = 0xFFF87171;
	private static final int GOOD = 0xFF4ADE80;
	private static final int DARK_TEXT = 0xFF10181A;

	private static final int ROW_H = 15;
	private static final int HEADER_H = 11;
	private static final int FIELD_H = 13;
	private static final int ACTION_H = 13;
	private static final int MAX_SEARCH = 24;
	private static final long MESSAGE_NANOS = 6_000_000_000L;
	private static final String SEARCH_PLACEHOLDER = "Search...";

	private enum Action {
		IMPORT,
		EXPORT,
		RESET_ALL
	}

	private record Rect(int x, int y, int width, int height) {
		boolean contains(double mouseX, double mouseY) {
			return mouseX >= this.x && mouseX < this.x + this.width
					&& mouseY >= this.y && mouseY < this.y + this.height;
		}
	}

	private record Chip(ModCategory category, Rect rect) {
	}

	private record Button(Action action, Rect rect) {
	}

	private record TableRow(Keybind keybind, Rect rect) {
	}

	private final ModManager modManager;
	private final KeybindManager keybinds;
	private final Consumer<ClientMod> openSettings;
	private final StringBuilder search = new StringBuilder();

	private ModCategory categoryFilter;
	private boolean searchFocused;
	private Keybind listening;
	private double scroll;
	private int maxScroll;
	private String message;
	private boolean messageOk = true;
	private long messageUntil;

	// Per-frame geometry for mouse input.
	private int panelX;
	private int panelW;
	private int panelTop;
	private int panelBottom;
	private int rowsTop;
	private int rowsBottom;
	private int colNameW;
	private int colKeyX;
	private int colKeyW;
	private int colModeX;
	private int colModeW;
	private int colStatusX;
	private int colStatusW;
	private Rect searchRect;
	private Rect autoRemoveRect;
	private List<Chip> chips = List.of();
	private List<Button> buttons = List.of();
	private List<TableRow> rows = List.of();

	public KeybindPanel(ModManager modManager, Consumer<ClientMod> openSettings) {
		this.modManager = modManager;
		this.keybinds = modManager.getKeybinds();
		this.openSettings = openSettings;
	}

	/**
	 * Drops listening mode and search focus, for example when the tab changes.
	 */
	public void resetInteraction() {
		this.listening = null;
		this.searchFocused = false;
	}

	/** True while a key assignment or the search field takes the typed keys. */
	public boolean isCapturingInput() {
		return this.listening != null || this.searchFocused;
	}

	public void render(GuiGraphics graphics, Font font, int mouseX, int mouseY, int top, int bottom) {
		this.chips = new ArrayList<>();
		this.buttons = new ArrayList<>();
		this.rows = new ArrayList<>();
		int x = ModHudRenderer.MARGIN;
		int width = Math.max(60, graphics.guiWidth() - ModHudRenderer.MARGIN * 2);
		this.panelX = x;
		this.panelW = width;
		this.panelTop = top;
		this.panelBottom = bottom;

		// Search field.
		int searchW = Math.min(100, Math.max(46, width / 4));
		this.searchRect = new Rect(x, top, searchW, FIELD_H);
		ModHudRenderer.fillRounded(graphics, x, top, searchW, FIELD_H, INPUT_BG);
		graphics.renderOutline(x, top, searchW, FIELD_H, this.searchFocused ? ACCENT : BORDER);
		int fieldTextY = top + (FIELD_H - font.lineHeight) / 2;
		String query = this.search.toString();
		String shownSearch = ModHudRenderer.trimText(font, query.isEmpty() ? SEARCH_PLACEHOLDER : query, searchW - 10);
		graphics.drawString(font, shownSearch, x + 4, fieldTextY, query.isEmpty() ? DIM : TEXT, false);

		if (this.searchFocused && (System.currentTimeMillis() / 500L) % 2L == 0L) {
			int caretX = Math.min(x + 4 + font.width(shownSearch) + 1, x + searchW - 4);
			graphics.fill(caretX, fieldTextY - 1, caretX + 1, fieldTextY + font.lineHeight, TEXT);
		}

		// Category filter chips. Chips wrap to a second line when the panel is narrow,
		// so every category stays reachable when more categories are added.
		int chipY = top;
		int chipX = this.drawChip(graphics, font, "All", null, x + searchW + 4, chipY, mouseX, mouseY);

		for (ModCategory category : ModCategory.values()) {
			int chipW = font.width(category.getDisplayName()) + 10;

			if (chipX + chipW > x + width && chipX > x + searchW + 4) {
				chipX = x;
				chipY += FIELD_H + 2;
			}

			chipX = this.drawChip(graphics, font, category.getDisplayName(), category, chipX, chipY, mouseX, mouseY);
		}

		// Action row: auto-remove checkbox on the left, buttons on the right.
		int actionY = chipY + FIELD_H + 4;
		int right = x + width;
		right = this.drawButton(graphics, font, "Reset all", Action.RESET_ALL, right, actionY, mouseX, mouseY);
		right = this.drawButton(graphics, font, "Export", Action.EXPORT, right, actionY, mouseX, mouseY);
		this.drawButton(graphics, font, "Import", Action.IMPORT, right, actionY, mouseX, mouseY);

		String checkLabel = "Auto-remove conflicts";
		int boxSize = 7;
		int checkY = actionY + (ACTION_H - boxSize) / 2;
		this.autoRemoveRect = new Rect(x, actionY, boxSize + 4 + font.width(checkLabel), ACTION_H);
		boolean autoRemove = this.keybinds.isAutoRemoveConflicts();
		int boxBorder = this.autoRemoveRect.contains(mouseX, mouseY) ? TEXT_SOFT : DIM;

		if (autoRemove) {
			graphics.fill(x, checkY, x + boxSize, checkY + boxSize, ENABLED);
		} else {
			graphics.fill(x, checkY, x + boxSize, checkY + 1, boxBorder);
			graphics.fill(x, checkY + boxSize - 1, x + boxSize, checkY + boxSize, boxBorder);
			graphics.fill(x, checkY, x + 1, checkY + boxSize, boxBorder);
			graphics.fill(x + boxSize - 1, checkY, x + boxSize, checkY + boxSize, boxBorder);
		}

		int actionTextY = actionY + (ACTION_H - font.lineHeight) / 2;
		graphics.drawString(font, checkLabel, x + boxSize + 4, actionTextY, autoRemove ? TEXT : TEXT_SOFT, false);

		// Status line: last action message, or a summary.
		int statusY = actionY + ACTION_H + 3;
		String statusText;
		int statusColor;

		if (this.message != null && System.nanoTime() < this.messageUntil) {
			statusText = this.message;
			statusColor = this.messageOk ? GOOD : WARN;
		} else {
			this.message = null;
			int total = this.keybinds.getKeybinds().size();
			int bound = 0;
			int conflicts = 0;

			for (Keybind keybind : this.keybinds.getKeybinds()) {
				if (keybind.isBound()) {
					bound++;
				}

				if (this.keybinds.hasConflict(keybind.getMod())) {
					conflicts++;
				}
			}

			statusText = bound + " of " + total + " modules bound"
					+ (conflicts > 0 ? "  |  " + conflicts + " with conflicts" : "");
			statusColor = conflicts > 0 ? WARN : MUTED;
		}

		graphics.drawString(font, ModHudRenderer.trimText(font, statusText, width), x, statusY, statusColor, false);

		// Table columns.
		int tableY = statusY + font.lineHeight + 3;
		this.colNameW = Math.max(40, Math.round(width * 0.32f));
		this.colKeyW = Math.max(36, Math.round(width * 0.19f));
		this.colModeW = Math.max(38, Math.round(width * 0.20f));
		this.colKeyX = x + this.colNameW;
		this.colModeX = this.colKeyX + this.colKeyW;
		this.colStatusX = this.colModeX + this.colModeW;
		this.colStatusW = Math.max(0, x + width - this.colStatusX);

		// Table header.
		ModHudRenderer.fillRounded(graphics, x, tableY, width, HEADER_H, HEADER_BG);
		int headerTextY = tableY + (HEADER_H - font.lineHeight) / 2;
		graphics.drawString(font, "MODULE", x + 6, headerTextY, DIM, false);
		graphics.drawString(font, "KEY", this.colKeyX + 4, headerTextY, DIM, false);
		graphics.drawString(font, "MODE", this.colModeX + 4, headerTextY, DIM, false);
		graphics.drawString(font, "STATUS", this.colStatusX + 4, headerTextY, DIM, false);

		// Rows.
		int rowsTop = tableY + HEADER_H + 2;
		int rowsBottom = bottom;
		this.rowsTop = rowsTop;
		this.rowsBottom = rowsBottom;
		int viewHeight = Math.max(0, rowsBottom - rowsTop);
		List<Keybind> filtered = this.filteredKeybinds();
		int maxScroll = Math.max(0, filtered.size() * ROW_H - viewHeight);
		this.maxScroll = maxScroll;
		this.scroll = ModHudRenderer.clamp(this.scroll, 0.0, maxScroll);
		int scrollPx = (int) Math.round(this.scroll);

		graphics.enableScissor(x, rowsTop, x + width, rowsBottom);

		if (viewHeight > 0 && filtered.isEmpty()) {
			graphics.drawString(font, "No modules match your search.", x + 6, rowsTop + 4, MUTED, false);
		}

		for (int index = 0; index < filtered.size(); index++) {
			Keybind keybind = filtered.get(index);
			int rowY = rowsTop + index * ROW_H - scrollPx;
			int rowH = ROW_H - 1;

			if (rowY + rowH <= rowsTop || rowY >= rowsBottom) {
				continue;
			}

			Rect rect = new Rect(x, rowY, width, rowH);
			this.rows.add(new TableRow(keybind, rect));
			this.drawRow(graphics, font, keybind, rect, mouseX, mouseY);
		}

		graphics.disableScissor();

		if (maxScroll > 0 && viewHeight > 0) {
			ModHudRenderer.drawScrollbar(graphics, x + width - 4, rowsTop, viewHeight, this.scroll, maxScroll);
		}
	}

	private int drawChip(GuiGraphics graphics, Font font, String label, ModCategory category, int x, int y,
			int mouseX, int mouseY) {
		int width = font.width(label) + 10;

		if (x + width > this.panelX + this.panelW) {
			return x;
		}

		Rect rect = new Rect(x, y, width, FIELD_H);
		boolean selected = this.categoryFilter == category;
		boolean hovered = !selected && rect.contains(mouseX, mouseY);
		ModHudRenderer.fillRounded(graphics, x, y, width, FIELD_H, selected ? ACCENT : hovered ? ROW_HOVER : ROW_BG);
		int textY = y + (FIELD_H - font.lineHeight) / 2;
		graphics.drawString(font, label, x + 5, textY, selected ? DARK_TEXT : hovered ? TEXT : MUTED, false);
		this.chips.add(new Chip(category, rect));
		return x + width + 3;
	}

	private int drawButton(GuiGraphics graphics, Font font, String label, Action action, int right, int y,
			int mouseX, int mouseY) {
		int width = font.width(label) + 10;
		int x = right - width;
		Rect rect = new Rect(x, y, width, ACTION_H);
		boolean hovered = rect.contains(mouseX, mouseY);
		boolean reset = action == Action.RESET_ALL;
		int background = reset ? (hovered ? CONFLICT_HOVER : CONFLICT_BG) : (hovered ? ROW_HOVER : ROW_BG);
		ModHudRenderer.fillRounded(graphics, x, y, width, ACTION_H, background);
		int textY = y + (ACTION_H - font.lineHeight) / 2;
		int textColor = reset ? (hovered ? CONFLICT : 0xFFE0A8AC) : hovered ? TEXT : TEXT_SOFT;
		graphics.drawString(font, label, x + 5, textY, textColor, false);
		this.buttons.add(new Button(action, rect));
		return x - 3;
	}

	private void drawRow(GuiGraphics graphics, Font font, Keybind keybind, Rect rect, int mouseX, int mouseY) {
		KeybindStatus status = this.keybinds.getStatus(keybind.getMod());
		boolean bound = keybind.isBound();
		boolean conflict = status == KeybindStatus.CONFLICT;
		boolean hovered = rect.contains(mouseX, mouseY);
		int background;

		if (hovered) {
			background = conflict ? CONFLICT_HOVER : bound ? BOUND_HOVER : ROW_HOVER;
		} else {
			background = conflict ? CONFLICT_BG : bound ? BOUND_BG : ROW_BG;
		}

		ModHudRenderer.fillRounded(graphics, rect.x(), rect.y(), rect.width(), rect.height(), background);

		if (conflict || bound) {
			graphics.fill(rect.x() + 1, rect.y() + 2, rect.x() + 3, rect.y() + rect.height() - 2,
					conflict ? CONFLICT : ACCENT);
		}

		int textY = rect.y() + (rect.height() - font.lineHeight) / 2;
		ClientMod mod = keybind.getMod();
		String name = ModHudRenderer.trimText(font, mod.getName(), Math.max(0, this.colNameW - 8));
		graphics.drawString(font, name, rect.x() + 6, textY, bound || mod.isEnabled() ? TEXT : TEXT_SOFT, false);

		String keyText;
		int keyColor;

		if (this.listening == keybind) {
			keyText = "Press a key...";
			keyColor = ACCENT;
		} else if (bound) {
			keyText = keybind.getLabel();
			keyColor = ACCENT;
		} else {
			keyText = keybind.getLabel();
			keyColor = DIM;
		}

		keyText = ModHudRenderer.trimText(font, keyText, Math.max(0, this.colKeyW - 6));
		graphics.drawString(font, keyText, this.colKeyX + 4, textY, keyColor, false);

		String modeText = ModHudRenderer.trimText(font, keybind.getMode().getDisplayName(), Math.max(0, this.colModeW - 6));
		graphics.drawString(font, modeText, this.colModeX + 4, textY, TEXT_SOFT, false);

		String statusText = ModHudRenderer.trimText(font, status.getLabel(), Math.max(0, this.colStatusW - 6));
		graphics.drawString(font, statusText, this.colStatusX + 4, textY, status.getColor(), false);
	}

	private List<Keybind> filteredKeybinds() {
		List<Keybind> filtered = new ArrayList<>();
		String query = this.search.toString().trim().toLowerCase(Locale.ROOT);

		for (Keybind keybind : this.keybinds.getKeybinds()) {
			if (this.categoryFilter != null && keybind.getMod().getCategory() != this.categoryFilter) {
				continue;
			}

			if (!query.isEmpty() && !keybind.getMod().getName().toLowerCase(Locale.ROOT).contains(query)) {
				continue;
			}

			filtered.add(keybind);
		}

		return filtered;
	}

	public boolean mouseClicked(MouseButtonEvent event) {
		double mouseX = event.x();
		double mouseY = event.y();
		int button = event.button();

		// While listening for a key, any mouse button is assigned and the click does
		// not reach anything else.
		if (this.listening != null) {
			if (button >= 0 && button <= Keybind.MAX_MOUSE_BUTTON) {
				this.assign(this.listening, InputConstants.Type.MOUSE.getOrCreate(button));
			}

			this.listening = null;
			return true;
		}

		for (Chip chip : this.chips) {
			if (chip.rect().contains(mouseX, mouseY)) {
				if (button == 0) {
					this.categoryFilter = chip.category();
					this.scroll = 0.0;
				}

				return true;
			}
		}

		if (this.searchRect != null && this.searchRect.contains(mouseX, mouseY)) {
			this.searchFocused = true;
			return true;
		}

		this.searchFocused = false;

		if (button == 0 && this.autoRemoveRect != null && this.autoRemoveRect.contains(mouseX, mouseY)) {
			this.keybinds.setAutoRemoveConflicts(!this.keybinds.isAutoRemoveConflicts());
			return true;
		}

		for (Button item : this.buttons) {
			if (item.rect().contains(mouseX, mouseY)) {
				if (button == 0) {
					this.runAction(item.action());
				}

				return true;
			}
		}

		if (mouseY >= this.rowsTop && mouseY < this.rowsBottom) {
			for (TableRow row : this.rows) {
				if (row.rect().contains(mouseX, mouseY)) {
					this.clickRow(row.keybind(), mouseX, button);
					return true;
				}
			}
		}

		return mouseX >= this.panelX && mouseX < this.panelX + this.panelW
				&& mouseY >= this.panelTop && mouseY < this.panelBottom;
	}

	private void clickRow(Keybind keybind, double mouseX, int button) {
		boolean inKey = mouseX >= this.colKeyX && mouseX < this.colKeyX + this.colKeyW;
		boolean inMode = mouseX >= this.colModeX && mouseX < this.colModeX + this.colModeW;
		boolean inName = mouseX < this.colKeyX;

		if (inKey) {
			if (button == 0) {
				this.listening = keybind;
				this.searchFocused = false;
			} else if (button == 1) {
				boolean hadKey = keybind.isBound();
				this.keybinds.clearKey(keybind.getMod());

				if (hadKey) {
					this.setMessage(keybind.getMod().getName() + ": key cleared", true);
				}
			} else if (button == 2) {
				this.keybinds.resetKey(keybind.getMod());
				this.setMessage(keybind.getMod().getName() + ": default key restored", true);
			}

			return;
		}

		if (inMode) {
			if (button == 0) {
				keybind.getModeSetting().adjust(1, false);
				this.setMessage(keybind.getMod().getName() + ": mode " + keybind.getMode().getDisplayName(), true);
			} else if (button == 1) {
				keybind.getModeSetting().adjust(-1, false);
				this.setMessage(keybind.getMod().getName() + ": mode " + keybind.getMode().getDisplayName(), true);
			} else if (button == 2) {
				keybind.getModeSetting().reset();
				this.setMessage(keybind.getMod().getName() + ": mode reset to Toggle", true);
			}

			return;
		}

		if (inName && button == 0) {
			this.openSettings.accept(keybind.getMod());
		}
	}

	private void assign(Keybind keybind, InputConstants.Key key) {
		List<String> removed = this.keybinds.setKey(keybind.getMod(), key);
		String name = keybind.getMod().getName();
		String keyLabel = Keybind.keyLabel(this.keybinds.getKey(keybind.getMod()));

		if (!removed.isEmpty()) {
			this.setMessage(name + ": " + keyLabel + ". Cleared " + String.join(", ", removed) + " (conflict)", true);
		} else if (this.keybinds.hasConflict(keybind.getMod())) {
			List<String> others = new ArrayList<>();

			for (ClientMod conflict : this.keybinds.getConflicts(keybind.getMod())) {
				others.add(conflict.getName());
			}

			this.setMessage(name + ": " + keyLabel + " (conflict with " + String.join(", ", others) + ")", false);
		} else {
			this.setMessage(name + ": " + keyLabel, true);
		}
	}

	private void runAction(Action action) {
		switch (action) {
			case IMPORT -> {
				KeybindManager.Result result = this.keybinds.importKeybinds();
				this.listening = null;
				this.setMessage(result.message(), result.ok());
			}
			case EXPORT -> {
				KeybindManager.Result result = this.keybinds.exportKeybinds();
				this.setMessage(result.message(), result.ok());
			}
			case RESET_ALL -> {
				this.keybinds.resetAll();
				this.listening = null;
				this.setMessage("All keybinds reset to defaults", true);
			}
		}
	}

	private void setMessage(String text, boolean ok) {
		this.message = text;
		this.messageOk = ok;
		this.messageUntil = System.nanoTime() + MESSAGE_NANOS;
	}

	/**
	 * Handles listening mode and search typing. Returns true when the key was used.
	 */
	public boolean keyPressed(KeyEvent event) {
		if (this.listening != null) {
			if (event.isEscape()) {
				this.listening = null;
			} else {
				InputConstants.Key key = Keybind.normalize(InputConstants.getKey(event));

				if (key != null && !Keybind.isUnbound(key)) {
					this.assign(this.listening, key);
					this.listening = null;
				}
			}

			return true;
		}

		if (!this.searchFocused) {
			return false;
		}

		if (event.key() == InputConstants.KEY_ESCAPE) {
			if (this.search.length() > 0) {
				this.search.setLength(0);
				this.scroll = 0.0;
			} else {
				this.searchFocused = false;
			}

			return true;
		}

		if (event.key() == InputConstants.KEY_BACKSPACE) {
			if (this.search.length() > 0) {
				this.search.setLength(this.search.length() - 1);
				this.scroll = 0.0;
			}

			return true;
		}

		if (event.key() == InputConstants.KEY_RETURN) {
			this.searchFocused = false;
			return true;
		}

		return false;
	}

	public boolean charTyped(CharacterEvent event) {
		if (this.listening != null || !this.searchFocused || !event.isAllowedChatCharacter()) {
			return false;
		}

		if (this.search.length() < MAX_SEARCH) {
			this.search.append(event.codepointAsString());
			this.scroll = 0.0;
		}

		return true;
	}

	public boolean mouseScrolled(double x, double y, double scrollY) {
		if (x < this.panelX || x >= this.panelX + this.panelW || y < this.rowsTop || y >= this.rowsBottom) {
			return false;
		}

		this.scroll = ModHudRenderer.clamp(this.scroll - scrollY * ROW_H * 1.5, 0.0, this.maxScroll);
		return true;
	}
}
