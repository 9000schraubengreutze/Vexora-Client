package com.example.customclient.gui;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

import com.example.customclient.keybind.Keybind;
import com.example.customclient.mixin.ToastManagerAccessor;
import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.mod.ModManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.ToastManager;

/**
 * Draws the mod HUD: one dark panel per mod category, placed side by side like
 * a small click GUI. Every panel has a colored category letter, the category
 * name, a colored line and one row per mod. Enabled mods show a small colored
 * square on the right; disabled mods are dimmed. Panels, rows and collapses
 * animate smoothly.
 *
 * <p>The same renderer draws the passive corner HUD and the interactive HUD
 * screen. Each renderer keeps its own animation state. The interactive screen
 * reads collapsed states and moved panel positions from {@link PanelLayout};
 * the passive corner HUD keeps the automatic panel row.
 */
public final class ModHudRenderer {
	public static final int HEADER_H = 18;
	public static final int UNDERLINE_H = 2;
	public static final int ROW_H = 18;
	public static final int PANEL_GAP = 6;
	public static final int MARGIN = 6;

	private static final int MIN_PANEL_W = 76;
	private static final int PAD_LEFT = 6;
	private static final int PAD_RIGHT = 6;
	private static final int LETTER_GAP = 3;
	private static final int MARKER_GAP = 4;
	private static final int INDICATOR_SIZE = 4;
	private static final int INDICATOR_GAP = 6;
	private static final int KEY_GAP = 5;

	private static final double TRANSITION_SECONDS = 0.24;
	private static final double SLIDE_PIXELS = 10.0;

	private static final int PANEL_BG = 0xF2202126;
	private static final int HEADER_HOVER = 0xFF2C2E36;
	private static final int ROW_HOVER = 0xFF3A3D46;
	private static final int ROW_SELECTED = 0xFF30333C;
	private static final int NO_BG_HOVER = 0x33FFFFFF;
	private static final int NO_BG_SELECTED = 0x229CA3AF;
	private static final int HEADER_TEXT = 0xFFF3F4F6;
	private static final int ROW_TEXT = 0xFFF3F4F6;
	private static final int ROW_TEXT_OFF = 0xFF7C8492;
	private static final int ROW_TEXT_OFF_HOT = 0xFFA3AAB6;
	private static final int MARKER = 0xFF9CA3AF;
	private static final int SCROLL_TRACK = 0x44292C33;
	private static final int SCROLL_THUMB = 0xCC9CA3AF;

	/**
	 * Color of a category: its letter, header line and enabled squares.
	 */
	public static int categoryColor(ModCategory category) {
		return switch (category) {
			case COMBAT -> 0xFFF87171;
			case MACE -> 0xFFEAB308;
			case MOVEMENT -> 0xFF38BDF8;
			case HUD -> 0xFF2DD4BF;
			case VISUAL -> 0xFFE879F9;
			case RENDER -> 0xFFA78BFA;
			case PLAYER_UTILITIES -> 0xFFFB923C;
			case PLAYER -> 0xFF4ADE80;
			default -> 0xFFFBBF24;
		};
	}

	/**
	 * One clickable mod row, in screen coordinates.
	 */
	public record Box(ClientMod mod, int x, int y, int width, int height) {
		public boolean contains(double mouseX, double mouseY) {
			return mouseX >= this.x && mouseX < this.x + this.width
					&& mouseY >= this.y && mouseY < this.y + this.height;
		}
	}

	/**
	 * One clickable category header, in screen coordinates.
	 */
	public record HeaderBox(ModCategory category, int x, int y, int width, int height) {
		public boolean contains(double mouseX, double mouseY) {
			return mouseX >= this.x && mouseX < this.x + this.width
					&& mouseY >= this.y && mouseY < this.y + this.height;
		}
	}

	/**
	 * One category panel with its full drawn bounds, in screen coordinates.
	 */
	public record PanelBox(ModCategory category, int x, int y, int width, int height) {
	}

	/**
	 * Screen area of another HUD element that the passive panels must not cover.
	 */
	public record Overlay(int x, int y, int width, int height) {
	}

	/**
	 * Visible bounds of the panel row and the scroll range, for the screen.
	 */
	public record Layout(int listX, int listY, int listWidth, int listHeight, int maxScrollX, int maxScrollY) {
		public static final Layout EMPTY = new Layout(0, 0, 0, 0, 0, 0);
	}

	/**
	 * Click targets and layout for one drawn frame.
	 */
	public record Frame(List<Box> boxes, List<HeaderBox> headers, List<PanelBox> panels, Layout layout) {
	}

	private static final class RowState {
		double progress;
	}

	private static final class PanelState {
		double progress;
		double expand = 1.0;
	}

	private final ModManager modManager;
	private final Map<String, RowState> rows = new HashMap<>();
	private final Map<ModCategory, PanelState> panels = new EnumMap<>(ModCategory.class);
	private long lastFrameNanos;

	public ModHudRenderer(ModManager modManager) {
		this.modManager = modManager;
	}

	/**
	 * Clears all animation state, so the next frame pops the panels in again.
	 */
	public void reset() {
		this.rows.clear();
		this.panels.clear();
		this.lastFrameNanos = 0L;
	}

	/**
	 * Draws all mods in category panels.
	 *
	 * @param shown         which mods should be visible; hidden mods animate out
	 * @param alignRight    anchor the panel row to the right edge instead of the left
	 * @param anchorBottom  anchor the panel row to the bottom edge (interactive HUD only scrolls)
	 * @param interactive   show hover effects, selected row and the collapse marker
	 * @param drawBackground draw the dark panel and row backgrounds
	 * @param animate       use slide, fade and collapse animations
	 * @param scrollX       horizontal scroll amount in pixels, used by the screen
	 * @param scrollY       vertical scroll amount in pixels, used by the screen
	 * @param panelLayout   saved collapsed states and fixed panel positions for the
	 *                      interactive screen, or {@code null} for the passive HUD
	 */
	public Frame render(GuiGraphics graphics, Font font, Predicate<ClientMod> shown,
			boolean alignRight, boolean anchorBottom, boolean interactive, boolean drawBackground,
			boolean animate, int topInset, int bottomInset, int scrollX, int scrollY,
			int mouseX, int mouseY, ClientMod selectedMod, PanelLayout panelLayout) {
		return this.render(graphics, font, shown, alignRight, anchorBottom, interactive, drawBackground,
				animate, topInset, bottomInset, scrollX, scrollY, mouseX, mouseY, selectedMod, panelLayout,
				List.of());
	}

	/**
	 * Draws all mods in category panels and keeps top-corner passive panels below
	 * the given overlay areas. An empty overlay list uses no overlay avoidance.
	 */
	public Frame render(GuiGraphics graphics, Font font, Predicate<ClientMod> shown,
			boolean alignRight, boolean anchorBottom, boolean interactive, boolean drawBackground,
			boolean animate, int topInset, int bottomInset, int scrollX, int scrollY,
			int mouseX, int mouseY, ClientMod selectedMod, PanelLayout panelLayout,
			List<Overlay> overlays) {
		boolean interactiveLayout = interactive && panelLayout != null;
		List<Overlay> topOverlays = overlays == null ? List.of() : overlays;
		long now = System.nanoTime();
		double delta = this.lastFrameNanos == 0L
				? 0.016
				: clamp((now - this.lastFrameNanos) / 1_000_000_000.0, 0.0, 0.05);
		this.lastFrameNanos = now;

		List<ClientMod> mods = this.modManager.getMods();
		Map<ModCategory, List<ClientMod>> grouped = new EnumMap<>(ModCategory.class);

		for (ClientMod mod : mods) {
			RowState row = this.rows.computeIfAbsent(mod.getId(), key -> new RowState());
			double target = shown.test(mod) ? 1.0 : 0.0;
			row.progress = animate ? moveToward(row.progress, target, delta / TRANSITION_SECONDS) : target;
			grouped.computeIfAbsent(mod.getCategory(), key -> new ArrayList<>()).add(mod);
		}

		if (interactive) {
			for (ModCategory category : ModCategory.values()) {
				if (category.isShownWhenEmpty()) {
					grouped.putIfAbsent(category, List.of());
				}
			}
		}

		// Update panel animations: pop in or out, and collapse or expand.
		for (Map.Entry<ModCategory, List<ClientMod>> entry : grouped.entrySet()) {
			PanelState panel = this.panels.computeIfAbsent(entry.getKey(), key -> new PanelState());
			boolean anyShown = entry.getValue().isEmpty() && interactive && entry.getKey().isShownWhenEmpty();

			for (ClientMod mod : entry.getValue()) {
				if (shown.test(mod)) {
					anyShown = true;
					break;
				}
			}

			double panelTarget = anyShown ? 1.0 : 0.0;
			double expandTarget = interactiveLayout && panelLayout.isCollapsed(entry.getKey()) ? 0.0 : 1.0;
			panel.progress = animate ? moveToward(panel.progress, panelTarget, delta / TRANSITION_SECONDS) : panelTarget;
			panel.expand = animate ? moveToward(panel.expand, expandTarget, delta / TRANSITION_SECONDS) : expandTarget;
		}

		int guiWidth = graphics.guiWidth();
		int guiHeight = graphics.guiHeight();
		int availableW = Math.max(40, guiWidth - MARGIN * 2);
		int baseTop = topInset;
		int viewportBottom = guiHeight - bottomInset;

		// Find the visible panels and the width they need for their contents.
		List<ModCategory> visibleCategories = new ArrayList<>();
		int neededWidth = MIN_PANEL_W;

		for (Map.Entry<ModCategory, List<ClientMod>> entry : grouped.entrySet()) {
			PanelState panel = this.panels.get(entry.getKey());

			if (panel == null || panel.progress <= 0.001) {
				continue;
			}

			visibleCategories.add(entry.getKey());
			int need = headerWidth(font, entry.getKey(), interactive);

			for (ClientMod mod : entry.getValue()) {
				RowState row = this.rows.get(mod.getId());

				if (row != null && row.progress > 0.001) {
					Keybind keybind = this.modManager.getKeybinds().getKeybind(mod);
					int keyWidth = keybind != null && keybind.isBound()
							? font.width(keybind.getCompactLabel()) + KEY_GAP
							: 0;
					need = Math.max(need, PAD_LEFT + font.width(mod.getName()) + keyWidth
							+ INDICATOR_GAP + INDICATOR_SIZE + PAD_RIGHT);
				}
			}

			neededWidth = Math.max(neededWidth, need);
		}

		int panelCount = visibleCategories.size();
		int panelWidth = neededWidth;
		int columns = Math.max(1, panelCount);

		if (panelCount > 0) {
			if (interactive) {
				int fit = (availableW - PANEL_GAP * (panelCount - 1)) / panelCount;

				if (fit >= MIN_PANEL_W) {
					panelWidth = Math.min(neededWidth, fit);
				} else if (availableW >= MIN_PANEL_W) {
					panelWidth = MIN_PANEL_W;
				} else {
					panelWidth = availableW;
				}
			} else {
				// The passive HUD wraps panels into rows, so full headers stay visible.
				panelWidth = Math.min(neededWidth, availableW);
				columns = Math.max(1, (availableW + PANEL_GAP) / (panelWidth + PANEL_GAP));
				columns = Math.min(columns, panelCount);
			}
		}

		panelWidth = Math.max(24, panelWidth);
		int rowCount = panelCount == 0 ? 0 : interactive ? 1 : (panelCount + columns - 1) / columns;
		int firstRowPanels = Math.min(panelCount, columns);
		int gridWidth = firstRowPanels == 0 ? 0
				: firstRowPanels * panelWidth + (firstRowPanels - 1) * PANEL_GAP;
		int totalWidth = interactive && panelCount > 0
				? panelCount * panelWidth + (panelCount - 1) * PANEL_GAP
				: gridWidth;

		// Measure heights with the row and collapse animations applied.
		int tallestHeight = 0;
		Map<ModCategory, Integer> panelHeights = new EnumMap<>(ModCategory.class);

		for (ModCategory category : visibleCategories) {
			PanelState panel = this.panels.get(category);
			double expand = smoothstep(panel.expand);
			double height = HEADER_H + UNDERLINE_H;

			for (ClientMod mod : grouped.get(category)) {
				RowState row = this.rows.get(mod.getId());

				if (row != null && row.progress > 0.001) {
					height += ROW_H * smoothstep(row.progress) * expand;
				}
			}

			int panelH = Math.max(HEADER_H + UNDERLINE_H, (int) Math.round(height));
			panelHeights.put(category, panelH);
			tallestHeight = Math.max(tallestHeight, panelH);
		}

		int[] rowHeights = new int[Math.max(1, rowCount)];

		for (int slot = 0; slot < panelCount; slot++) {
			int rowIndex = interactive ? 0 : slot / columns;
			rowHeights[rowIndex] = Math.max(rowHeights[rowIndex], panelHeights.get(visibleCategories.get(slot)));
		}

		int gridHeight = 0;

		for (int rowIndex = 0; rowIndex < rowCount; rowIndex++) {
			if (rowIndex > 0) {
				gridHeight += PANEL_GAP;
			}

			gridHeight += rowHeights[rowIndex];
		}

		int baseViewportH = Math.max(0, viewportBottom - baseTop);
		int maxScrollX = interactive ? Math.max(0, totalWidth - availableW) : 0;
		int maxScrollY = interactive ? Math.max(0, tallestHeight - baseViewportH) : 0;
		int actualScrollX = (int) Math.round(clamp(scrollX, 0.0, maxScrollX));
		int actualScrollY = (int) Math.round(clamp(scrollY, 0.0, maxScrollY));

		// Keep top-corner passive panels clear of other HUD elements, such as
		// Minecraft toast notifications or the HUD info box.
		int topShift = 0;

		if (!anchorBottom && panelCount > 0) {
			int row0Width = interactive ? totalWidth : gridWidth;
			int row0X;

			if (interactive) {
				row0X = totalWidth <= availableW
						? (alignRight ? guiWidth - MARGIN - totalWidth : MARGIN)
						: MARGIN - actualScrollX;
			} else {
				row0X = alignRight ? guiWidth - MARGIN - gridWidth : MARGIN;
			}

			for (Overlay overlay : topOverlays) {
				boolean overlapsX = row0X < overlay.x() + overlay.width()
						&& row0X + row0Width > overlay.x();

				if (overlapsX) {
					int neededShift = overlay.y() + overlay.height() + PANEL_GAP - baseTop;

					if (animate) {
						neededShift += (int) Math.ceil(SLIDE_PIXELS);
					}

					topShift = Math.max(topShift, neededShift);
				}
			}
		}

		int viewportTop = baseTop + Math.max(0, topShift);
		int viewportH = Math.max(0, viewportBottom - viewportTop);

		// Vertical placement. Panels line up at the bottom when the whole grid fits
		// in a bottom corner. When the grid is taller than the viewport, it starts at
		// the top and scrolls down from there, whatever corner it is in.
		boolean bottomAligned = anchorBottom && gridHeight <= viewportH;
		int interactiveContentX = totalWidth <= availableW
				? (alignRight ? guiWidth - MARGIN - totalWidth : MARGIN)
				: MARGIN - actualScrollX;
		int gridTop = bottomAligned ? viewportBottom - gridHeight
				: interactive ? viewportTop - actualScrollY : viewportTop;

		// Visible list bounds, for mouse wheel handling.
		int listX;
		int listY;
		int listW;
		int listH;

		if (interactive) {
			int rowStartX = totalWidth <= availableW
					? (alignRight ? guiWidth - MARGIN - totalWidth : MARGIN)
					: MARGIN;
			listX = rowStartX;
			listW = Math.max(0, Math.min(totalWidth, availableW));
			listY = tallestHeight <= baseViewportH
					? (anchorBottom ? viewportBottom - tallestHeight : baseTop)
					: baseTop;
			listH = Math.min(tallestHeight, baseViewportH);
		} else {
			listX = alignRight ? guiWidth - MARGIN - gridWidth : MARGIN;
			listW = Math.max(0, Math.min(gridWidth, availableW));
			listY = gridTop;
			listH = Math.min(gridHeight, viewportH);
		}

		boolean clip = viewportH > 0
				&& (interactive || gridWidth > availableW || gridHeight > viewportH);

		if (clip) {
			graphics.enableScissor(0, viewportTop, guiWidth, viewportBottom);
		}

		List<Box> boxes = interactive ? new ArrayList<>() : List.of();
		List<HeaderBox> headers = interactive ? new ArrayList<>() : List.of();
		List<PanelBox> panelBoxes = interactive ? new ArrayList<>() : List.of();
		Map<ModCategory, Integer> autoSlots = new EnumMap<>(ModCategory.class);

		for (int slot = 0; slot < visibleCategories.size(); slot++) {
			autoSlots.put(visibleCategories.get(slot), slot);
		}

		// Draw moved panels last, so a panel dragged over another panel stays on top.
		List<ModCategory> drawOrder = interactiveLayout ? new ArrayList<>(visibleCategories) : visibleCategories;

		if (interactiveLayout) {
			drawOrder.sort((first, second) -> Boolean.compare(panelLayout.getPosition(first) != null,
					panelLayout.getPosition(second) != null));
		}

		for (ModCategory category : drawOrder) {
			PanelState panel = this.panels.get(category);
			double easedPanel = smoothstep(panel.progress);
			double expand = smoothstep(panel.expand);
			int panelH = panelHeights.get(category);
			PanelLayout.Position savedPosition = interactiveLayout ? panelLayout.getPosition(category) : null;
			int x;
			int panelTop;

			if (savedPosition != null) {
				int maxX = Math.max(MARGIN, guiWidth - MARGIN - panelWidth);
				int maxTop = Math.max(viewportTop, viewportBottom - panelH);
				x = (int) Math.round(clamp(savedPosition.x(), MARGIN, maxX));
				panelTop = (int) Math.round(clamp(savedPosition.y(), viewportTop, maxTop));
			} else if (interactive) {
				x = interactiveContentX + autoSlots.get(category) * (panelWidth + PANEL_GAP);
				panelTop = bottomAligned ? viewportBottom - panelH : gridTop;
			} else {
				int slot = autoSlots.get(category);
				int rowIndex = slot / columns;
				int column = slot % columns;
				int rowPanels = Math.min(columns, panelCount - rowIndex * columns);
				int rowWidth = rowPanels * panelWidth + (rowPanels - 1) * PANEL_GAP;
				int rowX = alignRight ? guiWidth - MARGIN - rowWidth : MARGIN;
				int rowTop = gridTop;

				for (int earlier = 0; earlier < rowIndex; earlier++) {
					rowTop += rowHeights[earlier] + PANEL_GAP;
				}

				x = rowX + column * (panelWidth + PANEL_GAP);
				panelTop = bottomAligned ? rowTop + rowHeights[rowIndex] - panelH : rowTop;
			}

			int y = savedPosition != null ? panelTop
					: panelTop + (int) Math.round((1.0 - easedPanel) * SLIDE_PIXELS) * (bottomAligned ? 1 : -1);
			int accent = categoryColor(category);
			boolean collapsedCategory = interactiveLayout && panelLayout.isCollapsed(category);

			// Panel background.
			if (drawBackground) {
				fillRounded(graphics, x, y, panelWidth, panelH, withAlpha(PANEL_BG, easedPanel));
			}

			// Header, with a hover highlight in the interactive HUD.
			int headerShownTop = Math.max(y, viewportTop);
			int headerShownBottom = Math.min(y + HEADER_H + UNDERLINE_H, viewportBottom);
			int headerShownH = headerShownBottom - headerShownTop;
			boolean headerVisible = headerShownH > 0 && x + panelWidth > 0 && x < guiWidth;
			boolean headerHovered = interactive && headerVisible && easedPanel > 0.3
					&& inside(mouseX, mouseY, x, headerShownTop, panelWidth, headerShownH);

			if (headerHovered) {
				fillRounded(graphics, x, y, panelWidth, HEADER_H,
						withAlpha(drawBackground ? HEADER_HOVER : NO_BG_HOVER, easedPanel));
			}

			if (easedPanel > 0.2) {
				int textY = y + (HEADER_H - font.lineHeight) / 2;
				String letter = categoryLetter(category);
				int labelX = x + PAD_LEFT + font.width(letter) + LETTER_GAP;
				int markerReserve = interactive ? MARKER_GAP + font.width("-") : 0;
				int labelMax = panelWidth - (labelX - x) - PAD_RIGHT - markerReserve;
				graphics.drawString(font, letter, x + PAD_LEFT, textY, withAlpha(accent, easedPanel), true);
				graphics.drawString(font, trimText(font, category.getDisplayName().toUpperCase(Locale.ROOT),
						Math.max(0, labelMax)), labelX, textY, withAlpha(HEADER_TEXT, easedPanel), true);

				if (interactive) {
					String marker = collapsedCategory ? "+" : "-";
					int markerX = x + panelWidth - PAD_RIGHT - font.width(marker);
					graphics.drawString(font, marker, markerX, textY,
							withAlpha(headerHovered ? HEADER_TEXT : MARKER, easedPanel), false);
				}
			}

			// Colored line under the header.
			graphics.fill(x, y + HEADER_H, x + panelWidth, y + HEADER_H + UNDERLINE_H, withAlpha(accent, easedPanel));

			// Mod rows.
			double rowCursor = y + HEADER_H + UNDERLINE_H;

			for (ClientMod mod : grouped.get(category)) {
				RowState row = this.rows.get(mod.getId());

				if (row == null || row.progress <= 0.001) {
					continue;
				}

				double rowEased = smoothstep(row.progress);
				double visiblePart = rowEased * expand;
				int rowH = (int) Math.round(ROW_H * visiblePart);
				int rowY = (int) Math.round(rowCursor);
				rowCursor += ROW_H * visiblePart;

				if (rowH <= 0) {
					continue;
				}

				int shownTop = Math.max(rowY, viewportTop);
				int shownBottom = Math.min(rowY + rowH, viewportBottom);
				int shownH = shownBottom - shownTop;
				boolean horizontallyVisible = x + panelWidth > 0 && x < guiWidth;
				boolean visible = shownH > 0 && horizontallyVisible && visiblePart > 0.5;
				boolean hovered = interactive && visible && rowEased > 0.6 && expand > 0.6
						&& inside(mouseX, mouseY, x, shownTop, panelWidth, shownH);
				boolean selected = interactive && mod == selectedMod && expand > 0.5;

				if (selected || hovered) {
					int color;

					if (drawBackground) {
						color = selected ? ROW_SELECTED : ROW_HOVER;
					} else {
						color = selected ? NO_BG_SELECTED : NO_BG_HOVER;
					}

					fillRounded(graphics, x, rowY, panelWidth, rowH, withAlpha(color, easedPanel));
				}

				if (selected && rowH >= 6) {
					graphics.fill(x + 1, rowY + 2, x + 3, rowY + rowH - 2, withAlpha(accent, easedPanel));
				}

				if (visiblePart > 0.35) {
					int textY = rowY + (rowH - font.lineHeight) / 2;
					double textAlpha = easedPanel * Math.min(1.0, visiblePart * 2.0);
					int baseMax = panelWidth - PAD_LEFT - PAD_RIGHT - INDICATOR_GAP - INDICATOR_SIZE;
					Keybind keybind = this.modManager.getKeybinds().getKeybind(mod);
					String keyLabel = keybind != null && keybind.isBound()
							? trimText(font, keybind.getCompactLabel(), Math.max(0, baseMax - 4))
							: "";
					int keyWidth = keyLabel.isEmpty() ? 0 : font.width(keyLabel) + KEY_GAP;
					String name = trimText(font, mod.getName(), Math.max(0, baseMax - keyWidth));
					int textColor;

					if (mod.isEnabled()) {
						textColor = ROW_TEXT;
					} else {
						textColor = hovered || selected ? ROW_TEXT_OFF_HOT : ROW_TEXT_OFF;
					}

					graphics.drawString(font, name, x + PAD_LEFT, textY, withAlpha(textColor, textAlpha), true);

					if (!keyLabel.isEmpty()) {
						int keyX = x + panelWidth - PAD_RIGHT - INDICATOR_SIZE - INDICATOR_GAP
								- font.width(keyLabel);
						int keyColor = mod.isEnabled() ? accent
								: hovered || selected ? ROW_TEXT_OFF_HOT : ROW_TEXT_OFF;
						graphics.drawString(font, keyLabel, keyX, textY, withAlpha(keyColor, textAlpha), false);
					}

					if (mod.isEnabled() && rowH >= 8) {
						int indicatorX = x + panelWidth - PAD_RIGHT - INDICATOR_SIZE;
						int indicatorY = rowY + (rowH - INDICATOR_SIZE) / 2;
						graphics.fill(indicatorX, indicatorY, indicatorX + INDICATOR_SIZE,
								indicatorY + INDICATOR_SIZE, withAlpha(accent, easedPanel * rowEased));
					}
				}

				if (interactive && visible && rowEased > 0.6 && expand > 0.6) {
					boxes.add(new Box(mod, x, shownTop, panelWidth, shownH));
				}
			}

			if (interactive && headerVisible && easedPanel > 0.5) {
				headers.add(new HeaderBox(category, x, headerShownTop, panelWidth, headerShownH));
			}

			if (interactive && easedPanel > 0.5) {
				panelBoxes.add(new PanelBox(category, x, y, panelWidth, panelH));
			}
		}

		if (clip) {
			graphics.disableScissor();
		}

		if (interactive && maxScrollY > 0 && viewportH > 0) {
			drawScrollbar(graphics, guiWidth - 4, viewportTop, viewportH, actualScrollY, maxScrollY);
		}

		if (interactive && maxScrollX > 0) {
			drawHorizontalScrollbar(graphics, MARGIN, viewportBottom + 2, availableW, actualScrollX,
					maxScrollX, totalWidth);
		}

		return new Frame(interactive ? List.copyOf(boxes) : List.of(),
				interactive ? List.copyOf(headers) : List.of(),
				interactive ? List.copyOf(panelBoxes) : List.of(),
				new Layout(listX, listY, listW, listH, maxScrollX, maxScrollY));
	}

	/**
	 * Height in GUI pixels of the vanilla toast area that is currently in use.
	 * Multi-slot toasts and the optional now-playing toast are included.
	 */
	public static int activeToastHeight(Minecraft client) {
		if (client == null) {
			return 0;
		}

		int height = 0;
		ToastManager toastManager = client.getToastManager();

		if (toastManager instanceof ToastManagerAccessor accessor) {
			height = accessor.customclient$getOccupiedSlots().length() * Toast.SLOT_HEIGHT;
		}

		if (client.options.musicToast().get().renderToast()) {
			height = Math.max(height, Toast.SLOT_HEIGHT);
		}

		return height;
	}

	/**
	 * Short code of a category for the panel header: the first letter, or the shortest
	 * prefix that no other category shares (for example MO for Movement and MI for Misc).
	 * A name with more than one word uses the initials of its words when no other
	 * category shares them (PU for Player Utilities). Words can be separated by a
	 * space or a hyphen.
	 */
	private static String categoryLetter(ModCategory category) {
		String name = category.getDisplayName().toUpperCase(Locale.ROOT);

		if (name.isEmpty()) {
			return "?";
		}

		StringBuilder initials = new StringBuilder();
		int wordCount = 0;
		boolean wordStart = true;

		for (int index = 0; index < name.length(); index++) {
			char character = name.charAt(index);
			boolean letterOrDigit = Character.isLetterOrDigit(character);

			if (letterOrDigit && wordStart) {
				initials.append(character);
				wordCount++;
			}

			wordStart = !letterOrDigit;
		}

		String code = initials.toString();
		if (wordCount >= 2 && code.length() >= 2 && !hasSharedPrefix(category, code)) {
			return code;
		}

		for (int length = 1; length < name.length(); length++) {
			String prefix = name.substring(0, length);

			if (!hasSharedPrefix(category, prefix)) {
				return prefix;
			}
		}

		return name.substring(0, 1);
	}

	private static boolean hasSharedPrefix(ModCategory category, String prefix) {
		for (ModCategory other : ModCategory.values()) {
			if (other != category && other.getDisplayName().toUpperCase(Locale.ROOT).startsWith(prefix)) {
				return true;
			}
		}

		return false;
	}

	private static int headerWidth(Font font, ModCategory category, boolean interactive) {
		String letter = categoryLetter(category);
		String label = category.getDisplayName().toUpperCase(Locale.ROOT);
		int width = PAD_LEFT + font.width(letter) + LETTER_GAP + font.width(label) + PAD_RIGHT;

		if (interactive) {
			width += MARKER_GAP + font.width("-");
		}

		return width;
	}

	/**
	 * Fills a rectangle with 1-pixel cut corners.
	 */
	public static void fillRounded(GuiGraphics graphics, int x, int y, int width, int height, int color) {
		if (width <= 0 || height <= 0) {
			return;
		}

		if (width < 4 || height < 4) {
			graphics.fill(x, y, x + width, y + height, color);
			return;
		}

		graphics.fill(x + 1, y, x + width - 1, y + height, color);
		graphics.fill(x, y + 1, x + width, y + height - 1, color);
	}

	public static void drawScrollbar(GuiGraphics graphics, int x, int y, int height, double scroll, double maxScroll) {
		graphics.fill(x, y, x + 3, y + height, SCROLL_TRACK);
		int thumbHeight = Math.max(16, (int) Math.round(height * (double) height / (height + maxScroll)));
		int thumbY = y + (int) Math.round((height - thumbHeight) * (scroll / maxScroll));
		graphics.fill(x, thumbY, x + 3, thumbY + thumbHeight, SCROLL_THUMB);
	}

	private static void drawHorizontalScrollbar(GuiGraphics graphics, int x, int y, int width,
			double scroll, double maxScroll, int contentWidth) {
		if (width <= 0 || maxScroll <= 0 || contentWidth <= 0) {
			return;
		}

		graphics.fill(x, y, x + width, y + 3, SCROLL_TRACK);
		int thumbWidth = Math.min(width, Math.max(16, (int) Math.round(width * (double) width / contentWidth)));
		int thumbX = x + (int) Math.round((width - thumbWidth) * clamp(scroll / maxScroll, 0.0, 1.0));
		graphics.fill(thumbX, y, thumbX + thumbWidth, y + 3, SCROLL_THUMB);
	}

	public static int withAlpha(int color, double factor) {
		int alpha = (int) Math.round(((color >>> 24) & 0xFF) * clamp(factor, 0.0, 1.0));
		return (alpha << 24) | (color & 0x00FFFFFF);
	}

	public static double smoothstep(double value) {
		double t = clamp(value, 0.0, 1.0);
		return t * t * (3.0 - 2.0 * t);
	}

	public static double moveToward(double current, double target, double amount) {
		if (current < target) {
			return Math.min(target, current + amount);
		}

		if (current > target) {
			return Math.max(target, current - amount);
		}

		return target;
	}

	public static double clamp(double value, double min, double max) {
		return Math.max(min, Math.min(max, value));
	}

	public static boolean inside(double mouseX, double mouseY, double x, double y, double width, double height) {
		return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
	}

	public static String trimText(Font font, String text, int maxWidth) {
		if (maxWidth <= 0) {
			return "";
		}

		if (font.width(text) <= maxWidth) {
			return text;
		}

		String ellipsis = "...";

		if (font.width(ellipsis) > maxWidth) {
			return ellipsis;
		}

		String trimmed = text;

		while (!trimmed.isEmpty() && font.width(trimmed + ellipsis) > maxWidth) {
			trimmed = trimmed.substring(0, trimmed.length() - 1);
		}

		return trimmed + ellipsis;
	}
}
