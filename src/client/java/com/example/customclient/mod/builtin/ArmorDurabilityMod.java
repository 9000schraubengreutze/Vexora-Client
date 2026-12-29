package com.example.customclient.mod.builtin;

import java.util.ArrayList;
import java.util.List;

import com.example.customclient.gui.HudLayout;
import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.mod.ModManager;
import com.example.customclient.setting.BooleanSetting;
import com.example.customclient.setting.ColorSetting;
import com.example.customclient.setting.ModeSetting;
import com.example.customclient.setting.NumberSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Render mod: ArmorDurability (GearHUD). Draws a draggable HUD overlay with
 * the player's equipped armor, main-hand and off-hand items, and optional
 * compact PvP supply counts.
 *
 * <p>Gear rows show the item icon, durability percentage, raw
 * {@code current/max} value, or both, and an optional durability bar. Empty
 * slots are skipped. Items without durability and unbreakable items show only
 * their icon or slot label, with no durability text or bar.
 *
 * <p>With Dynamic Color Grading ON, durability text and bars use green above
 * 60%, yellow-orange from the Low Durability Warning Threshold up to 60%, and
 * red at or below the threshold. With it OFF, durability uses Custom Text
 * Color. Highlight Elytra ON (default) always grades an equipped Elytra by its
 * remaining durability, even when Dynamic Color Grading is OFF.
 *
 * <p>Supply badges count Totems of Undying, End Crystals, Wind Charges and
 * Golden Apples (including Enchanted Golden Apples) across the whole player
 * inventory. The HUD hides while a screen is open, while the GUI is hidden,
 * and while the F3 debug overlay is shown. It draws a preview in the Mods tab
 * of the interactive mod HUD, where a left-click drag moves it; the position is
 * saved in {@link HudLayout} under {@link #ID}.
 */
public final class ArmorDurabilityMod extends ClientMod {
	public static final String ID = "armor_durability";

	public static final String LAYOUT_HORIZONTAL = "Horizontal";
	public static final String LAYOUT_VERTICAL = "Vertical";

	public static final String FORMAT_PERCENTAGE = "Percentage";
	public static final String FORMAT_RAW = "Raw Numbers";
	public static final String FORMAT_BOTH = "Both";

	private static final String GROUP_GENERAL = "General";
	private static final String GROUP_SLOTS = "Displayed Slots";
	private static final String GROUP_STYLE = "Styling & Alerts";

	private static final int DEFAULT_X = 5;
	private static final int DEFAULT_Y = 110;
	private static final int DEFAULT_VERTICAL_Y = 60;
	private static final int PADDING_X = 5;
	private static final int PADDING_Y = 4;
	private static final int HORIZONTAL_GAP = 6;
	private static final int VERTICAL_GAP = 2;
	private static final int ICON_SIZE = 16;
	private static final int ICON_TEXT_GAP = 4;
	private static final int LABEL_VALUE_GAP = 3;
	private static final int LINE_GAP = 1;
	private static final int BAR_HEIGHT = 2;
	private static final int BAR_GAP = 1;
	private static final int BACKGROUND_COLOR = 0xB80B0F1A;
	private static final int BORDER_COLOR = 0xFFA78BFA;
	private static final int BAR_TRACK_COLOR = 0xB3000000;
	private static final int DEFAULT_TEXT_COLOR = 0xFFF3F4F6;
	private static final int HEALTHY_COLOR = 0xFF4ADE80;
	private static final int WORN_COLOR = 0xFFFBBF24;
	private static final int CRITICAL_COLOR = 0xFFF87171;
	private static final double HEALTHY_ABOVE = 60.0;

	private final ModManager modManager;

	private final ModeSetting layout = this.add(new ModeSetting(
			"layout", "Layout Orientation",
			"Horizontal: gear cells in one row. Vertical: one piece of gear per row.",
			List.of(LAYOUT_HORIZONTAL, LAYOUT_VERTICAL), LAYOUT_HORIZONTAL), GROUP_GENERAL);

	private final ModeSetting format = this.add(new ModeSetting(
			"format", "Display Format",
			"Percentage: remaining durability as a percent. Raw Numbers: current/max durability. Both: percent and current/max.",
			List.of(FORMAT_PERCENTAGE, FORMAT_RAW, FORMAT_BOTH), FORMAT_BOTH), GROUP_GENERAL);

	private final BooleanSetting showIcons = this.add(new BooleanSetting(
			"show_icons", "Show Item Icons",
			"Draw the item icon for each gear slot and supply badge. OFF shows short text labels instead.",
			true), GROUP_GENERAL);

	private final BooleanSetting showBars = this.add(new BooleanSetting(
			"show_bars", "Show Durability Bars",
			"Draw a compact durability bar under each damageable gear item.",
			true), GROUP_GENERAL);

	private final NumberSetting scale = this.add(new NumberSetting(
			"scale", "Scale",
			"Size of the GearHUD overlay.",
			0.5, 2.0, 0.05, 1.0, "x"), GROUP_GENERAL);

	private final BooleanSetting showHelmet = this.add(new BooleanSetting(
			"show_helmet", "Show Helmet",
			"Show the equipped helmet.",
			true), GROUP_SLOTS);

	private final BooleanSetting showChestplate = this.add(new BooleanSetting(
			"show_chestplate", "Show Chestplate",
			"Show the equipped chestplate or Elytra.",
			true), GROUP_SLOTS);

	private final BooleanSetting showLeggings = this.add(new BooleanSetting(
			"show_leggings", "Show Leggings",
			"Show the equipped leggings.",
			true), GROUP_SLOTS);

	private final BooleanSetting showBoots = this.add(new BooleanSetting(
			"show_boots", "Show Boots",
			"Show the equipped boots.",
			true), GROUP_SLOTS);

	private final BooleanSetting showMainHand = this.add(new BooleanSetting(
			"show_main_hand", "Show Main Hand",
			"Show the item in your main hand.",
			true), GROUP_SLOTS);

	private final BooleanSetting showOffHand = this.add(new BooleanSetting(
			"show_off_hand", "Show Off Hand",
			"Show the item in your off hand.",
			true), GROUP_SLOTS);

	private final BooleanSetting showSupplies = this.add(new BooleanSetting(
			"show_supplies", "Show Totem / Crystal Count",
			"Show compact inventory counts for Totems of Undying, End Crystals, Wind Charges and Golden Apples (including Enchanted Golden Apples).",
			true), GROUP_SLOTS);

	private final BooleanSetting highlightElytra = this.add(new BooleanSetting(
			"highlight_elytra", "Highlight Elytra",
			"Always color an equipped Elytra's durability and bar by its remaining percentage, even when Dynamic Color Grading is OFF.",
			true), GROUP_SLOTS);

	private final BooleanSetting dynamicColors = this.add(new BooleanSetting(
			"dynamic_colors", "Dynamic Color Grading",
			"ON: color durability green above 60%, yellow-orange up to 60%, and red at or below the Low Durability Warning Threshold. OFF: use Custom Text Color.",
			true), GROUP_STYLE);

	private final ColorSetting textColor = this.add(new ColorSetting(
			"text_color", "Custom Text Color",
			"Color for durability text, labels and supply counts when Dynamic Color Grading is OFF.",
			DEFAULT_TEXT_COLOR), GROUP_STYLE);

	private final NumberSetting warningThreshold = this.add(new NumberSetting(
			"warning_threshold", "Low Durability Warning Threshold",
			"Durability at or below this percentage uses the critical red color when dynamic grading applies.",
			0.0, 60.0, 1.0, 20.0, "%"), GROUP_STYLE);

	private final BooleanSetting showBackground = this.add(new BooleanSetting(
			"show_background", "Show Background / Border",
			"Draw a dark background and accent border behind the GearHUD.",
			true), GROUP_STYLE);

	public ArmorDurabilityMod(ModManager modManager) {
		super(ID, "ArmorDurability",
				"GearHUD: shows armor, held item and PvP supply durability on a draggable HUD overlay.",
				ModCategory.RENDER);
		this.modManager = modManager;
	}

	/** Screen bounds of the drawn GearHUD overlay, in GUI pixels. */
	public record Bounds(int x, int y, int width, int height) {
		public boolean contains(double mouseX, double mouseY) {
			return mouseX >= this.x && mouseX < this.x + this.width
					&& mouseY >= this.y && mouseY < this.y + this.height;
		}
	}

	private record Entry(ItemStack stack, String label, boolean damageable, int current, int max,
			double percent, boolean elytra, boolean supply, int count) {
	}

	private record Cell(Entry entry, String value, int labelWidth, int valueWidth, boolean showLabel,
			boolean hasValue, int width, int height, boolean drawBar, int labelColor, int valueColor) {
	}

	@Override
	public void onHudRender(GuiGraphics graphics, Minecraft client) {
		if (graphics == null || client == null || client.player == null || client.level == null) {
			return;
		}

		if (client.options.hideGui || client.screen != null || client.getOverlay() != null) {
			return;
		}

		if (client.getDebugOverlay() != null && client.getDebugOverlay().showDebugScreen()) {
			return;
		}

		this.render(graphics, client);
	}

	/**
	 * Draws the GearHUD for the interactive mod HUD, also while a screen is open.
	 * Returns the drawn screen bounds, or {@code null} when there is nothing to
	 * show.
	 */
	public Bounds renderPreview(GuiGraphics graphics, Minecraft client) {
		if (graphics == null || client == null || client.player == null || client.level == null) {
			return null;
		}

		return this.render(graphics, client);
	}

	private Bounds render(GuiGraphics graphics, Minecraft client) {
		LocalPlayer player = client.player;

		if (player == null) {
			return null;
		}

		List<Entry> entries = this.buildEntries(player);

		if (entries.isEmpty()) {
			return null;
		}

		Font font = client.font;
		boolean icons = this.showIcons.get();
		boolean bars = this.showBars.get();
		boolean horizontal = LAYOUT_HORIZONTAL.equals(this.layout.get());
		String displayFormat = this.format.get();
		boolean dynamic = this.dynamicColors.get();
		boolean gradeElytra = this.highlightElytra.get();
		double threshold = this.warningThreshold.get();
		int customText = this.textColor.getArgb();
		int plainText = dynamic ? DEFAULT_TEXT_COLOR : customText;
		double renderScale = this.scale.get();

		if (!(renderScale > 0.0) || !Double.isFinite(renderScale)) {
			renderScale = 1.0;
		}

		int guiWidth = graphics.guiWidth();
		int guiHeight = graphics.guiHeight();
		List<Cell> cells = new ArrayList<>(entries.size());

		for (Entry entry : entries) {
			String value = "";

			if (entry.supply()) {
				value = "x" + entry.count();
			} else if (entry.damageable()) {
				value = formatDurability(entry.current(), entry.max(), entry.percent(), displayFormat);
			}

			boolean showLabel = !icons && !entry.label().isEmpty();
			int labelWidth = showLabel ? font.width(entry.label()) : 0;
			int valueWidth = value.isEmpty() ? 0 : font.width(value);
			boolean hasValue = valueWidth > 0;
			boolean drawBar = bars && entry.damageable() && entry.max() > 0;
			int valueColor = entry.damageable()
					? durabilityColor(entry.percent(), dynamic, entry.elytra() && gradeElytra, customText, threshold)
					: plainText;
			int cellWidth;
			int cellHeight;

			if (horizontal) {
				cellWidth = Math.max(icons ? ICON_SIZE : 0, Math.max(labelWidth, valueWidth));
				int topHeight = icons ? ICON_SIZE : (showLabel ? font.lineHeight : 0);
				int bottomHeight = hasValue ? (topHeight > 0 ? LINE_GAP : 0) + font.lineHeight : 0;
				cellHeight = Math.max(1, topHeight + bottomHeight) + (drawBar ? BAR_GAP + BAR_HEIGHT : 0);
			} else {
				int textWidth = showLabel ? labelWidth + (hasValue ? LABEL_VALUE_GAP + valueWidth : 0) : valueWidth;

				if (icons) {
					cellWidth = ICON_SIZE + (textWidth > 0 ? ICON_TEXT_GAP + textWidth : 0);
				} else {
					cellWidth = textWidth;
				}

				int baseHeight = icons ? ICON_SIZE : (textWidth > 0 ? font.lineHeight : 1);
				cellHeight = baseHeight + (drawBar ? BAR_GAP + BAR_HEIGHT : 0);
			}

			cellWidth = Math.max(1, cellWidth);
			cells.add(new Cell(entry, value, labelWidth, valueWidth, showLabel, hasValue, cellWidth, cellHeight,
					drawBar, plainText, valueColor));
		}

		List<List<Cell>> rows = new ArrayList<>();
		List<Integer> rowHeights = new ArrayList<>();
		int contentWidth;
		int contentHeight;

		if (horizontal) {
			// Horizontal cells wrap to the next row when the screen is too narrow.
			int maxContentWidth = Math.max(1, (int) Math.floor(guiWidth / renderScale) - PADDING_X * 2);
			List<Cell> currentRow = new ArrayList<>();
			int currentRowWidth = 0;

			for (Cell cell : cells) {
				int added = currentRow.isEmpty() ? cell.width() : HORIZONTAL_GAP + cell.width();

				if (!currentRow.isEmpty() && currentRowWidth + added > maxContentWidth) {
					rows.add(currentRow);
					rowHeights.add(rowHeight(currentRow));
					currentRow = new ArrayList<>();
					currentRowWidth = cell.width();
				} else {
					currentRowWidth += added;
				}

				currentRow.add(cell);
			}

			if (!currentRow.isEmpty()) {
				rows.add(currentRow);
				rowHeights.add(rowHeight(currentRow));
			}

			contentWidth = 0;
			contentHeight = Math.max(0, rows.size() - 1) * HORIZONTAL_GAP;

			for (int index = 0; index < rows.size(); index++) {
				List<Cell> row = rows.get(index);
				int width = HORIZONTAL_GAP * Math.max(0, row.size() - 1);

				for (Cell cell : row) {
					width += cell.width();
				}

				contentWidth = Math.max(contentWidth, width);
				contentHeight += rowHeights.get(index);
			}
		} else {
			contentWidth = 0;
			contentHeight = Math.max(0, cells.size() - 1) * VERTICAL_GAP;

			for (Cell cell : cells) {
				contentWidth = Math.max(contentWidth, cell.width());
				contentHeight += cell.height();
			}
		}

		int widgetWidth = contentWidth + PADDING_X * 2;
		int widgetHeight = contentHeight + PADDING_Y * 2;
		int scaledWidth = Math.max(1, (int) Math.ceil(widgetWidth * renderScale));
		int scaledHeight = Math.max(1, (int) Math.ceil(widgetHeight * renderScale));
		HudLayout.Position saved = this.modManager.getHudLayout().getPosition(ID);
		int baseX = saved == null ? DEFAULT_X : saved.x();
		int baseY = saved == null ? (horizontal ? DEFAULT_Y : DEFAULT_VERTICAL_Y) : saved.y();
		int x = clampInt(baseX, 0, Math.max(0, guiWidth - scaledWidth));
		int y = clampInt(baseY, 0, Math.max(0, guiHeight - scaledHeight));

		graphics.pose().pushMatrix();

		try {
			graphics.pose().translate((float) x, (float) y);
			graphics.pose().scale((float) renderScale, (float) renderScale);

			if (this.showBackground.get()) {
				graphics.fill(0, 0, widgetWidth, widgetHeight, BACKGROUND_COLOR);
				graphics.fill(0, 0, widgetWidth, 1, BORDER_COLOR);
				graphics.fill(0, widgetHeight - 1, widgetWidth, widgetHeight, BORDER_COLOR);
				graphics.fill(0, 0, 1, widgetHeight, BORDER_COLOR);
				graphics.fill(widgetWidth - 1, 0, widgetWidth, widgetHeight, BORDER_COLOR);
			}

			if (horizontal) {
				int rowY = PADDING_Y;

				for (int index = 0; index < rows.size(); index++) {
					int cursorX = PADDING_X;

					for (Cell cell : rows.get(index)) {
						this.drawCell(graphics, font, cell, cursorX, rowY, true, icons);
						cursorX += cell.width() + HORIZONTAL_GAP;
					}

					rowY += rowHeights.get(index) + HORIZONTAL_GAP;
				}
			} else {
				int cursorY = PADDING_Y;

				for (Cell cell : cells) {
					this.drawCell(graphics, font, cell, PADDING_X, cursorY, false, icons);
					cursorY += cell.height() + VERTICAL_GAP;
				}
			}
		} finally {
			graphics.pose().popMatrix();
		}

		return new Bounds(x, y, scaledWidth, scaledHeight);
	}

	private static int rowHeight(List<Cell> row) {
		int height = 0;

		for (Cell cell : row) {
			height = Math.max(height, cell.height());
		}

		return height;
	}

	private void drawCell(GuiGraphics graphics, Font font, Cell cell, int x, int y, boolean horizontal,
			boolean icons) {
		Entry entry = cell.entry();
		int contentHeight = cell.height() - (cell.drawBar() ? BAR_GAP + BAR_HEIGHT : 0);

		if (horizontal) {
			int cursorY = y;

			if (icons) {
				graphics.renderItem(entry.stack(), x + (cell.width() - ICON_SIZE) / 2, cursorY);
				cursorY += ICON_SIZE;
			} else if (cell.showLabel()) {
				int labelX = x + (cell.width() - cell.labelWidth()) / 2;
				graphics.drawString(font, entry.label(), labelX, cursorY, cell.labelColor(), true);
				cursorY += font.lineHeight;
			}

			if (cell.hasValue()) {
				if (icons || cell.showLabel()) {
					cursorY += LINE_GAP;
				}

				int valueX = x + (cell.width() - cell.valueWidth()) / 2;
				graphics.drawString(font, cell.value(), valueX, cursorY, cell.valueColor(), true);
			}
		} else {
			int textY = y + Math.max(0, (contentHeight - font.lineHeight) / 2);
			int cursorX = x;

			if (icons) {
				graphics.renderItem(entry.stack(), cursorX, y);
				cursorX += ICON_SIZE;

				if (cell.showLabel() || cell.hasValue()) {
					cursorX += ICON_TEXT_GAP;
				}
			}

			if (cell.showLabel()) {
				graphics.drawString(font, entry.label(), cursorX, textY, cell.labelColor(), true);
				cursorX += cell.labelWidth();

				if (cell.hasValue()) {
					cursorX += LABEL_VALUE_GAP;
				}
			}

			if (cell.hasValue()) {
				graphics.drawString(font, cell.value(), cursorX, textY, cell.valueColor(), true);
			}
		}

		if (cell.drawBar()) {
			int barY = y + contentHeight + BAR_GAP;
			graphics.fill(x, barY, x + cell.width(), barY + BAR_HEIGHT, BAR_TRACK_COLOR);
			double ratio = clampDouble(entry.current() / (double) entry.max(), 0.0, 1.0);
			int fillWidth = (int) Math.round(cell.width() * ratio);

			if (fillWidth > 0) {
				graphics.fill(x, barY, x + fillWidth, barY + BAR_HEIGHT, cell.valueColor());
			}
		}
	}

	private List<Entry> buildEntries(LocalPlayer player) {
		List<Entry> entries = new ArrayList<>();

		if (this.showHelmet.get()) {
			addGear(entries, player.getItemBySlot(EquipmentSlot.HEAD), "Helmet");
		}

		if (this.showChestplate.get()) {
			addGear(entries, player.getItemBySlot(EquipmentSlot.CHEST), "Chest");
		}

		if (this.showLeggings.get()) {
			addGear(entries, player.getItemBySlot(EquipmentSlot.LEGS), "Legs");
		}

		if (this.showBoots.get()) {
			addGear(entries, player.getItemBySlot(EquipmentSlot.FEET), "Boots");
		}

		if (this.showMainHand.get()) {
			addGear(entries, player.getMainHandItem(), "Main Hand");
		}

		if (this.showOffHand.get()) {
			addGear(entries, player.getOffhandItem(), "Off Hand");
		}

		if (this.showSupplies.get()) {
			int totems = 0;
			int crystals = 0;
			int windCharges = 0;
			int gapples = 0;
			Inventory inventory = player.getInventory();

			// One inventory pass counts every PvP supply instead of four scans.
			for (int index = 0; index < inventory.getContainerSize(); index++) {
				ItemStack stack = inventory.getItem(index);

				if (stack == null || stack.isEmpty()) {
					continue;
				}

				if (stack.is(Items.TOTEM_OF_UNDYING)) {
					totems += stack.getCount();
				} else if (stack.is(Items.END_CRYSTAL)) {
					crystals += stack.getCount();
				} else if (stack.is(Items.WIND_CHARGE)) {
					windCharges += stack.getCount();
				} else if (stack.is(Items.GOLDEN_APPLE) || stack.is(Items.ENCHANTED_GOLDEN_APPLE)) {
					gapples += stack.getCount();
				}
			}

			addSupply(entries, Items.TOTEM_OF_UNDYING, "Totems", totems);
			addSupply(entries, Items.END_CRYSTAL, "Crystals", crystals);
			addSupply(entries, Items.WIND_CHARGE, "Wind", windCharges);
			addSupply(entries, Items.GOLDEN_APPLE, "Gapples", gapples);
		}

		return entries;
	}

	private static void addGear(List<Entry> entries, ItemStack stack, String slotLabel) {
		if (stack == null || stack.isEmpty()) {
			return;
		}

		boolean elytra = stack.is(Items.ELYTRA);
		String label = elytra && "Chest".equals(slotLabel) ? "Elytra" : slotLabel;
		boolean damageable = stack.isDamageableItem();
		int max = damageable ? stack.getMaxDamage() : 0;

		if (max <= 0) {
			damageable = false;
		}

		int current = damageable ? Math.max(0, Math.min(max, max - stack.getDamageValue())) : 0;
		double percent = damageable ? current * 100.0 / max : 100.0;
		entries.add(new Entry(stack, label, damageable, current, max, percent, elytra, false, 0));
	}

	private static void addSupply(List<Entry> entries, Item iconItem, String label, int count) {
		entries.add(new Entry(new ItemStack(iconItem), label, false, 0, 0, 100.0, false, true, count));
	}

	private static String formatDurability(int current, int max, double percent, String displayFormat) {
		int shownPercent = clampInt((int) Math.round(percent), 0, 100);

		if (current > 0 && shownPercent == 0) {
			shownPercent = 1;
		}

		String percentage = shownPercent + "%";
		String raw = current + "/" + max;

		return switch (displayFormat) {
			case FORMAT_PERCENTAGE -> percentage;
			case FORMAT_RAW -> raw;
			default -> percentage + " " + raw;
		};
	}

	private static int durabilityColor(double percent, boolean dynamic, boolean highlightElytra, int customColor,
			double threshold) {
		if (!dynamic && !highlightElytra) {
			return customColor;
		}

		if (percent <= threshold) {
			return CRITICAL_COLOR;
		}

		if (percent <= HEALTHY_ABOVE) {
			return WORN_COLOR;
		}

		return HEALTHY_COLOR;
	}

	private static int clampInt(int value, int min, int max) {
		return Math.max(min, Math.min(max, value));
	}

	private static double clampDouble(double value, double min, double max) {
		return Math.max(min, Math.min(max, value));
	}
}
