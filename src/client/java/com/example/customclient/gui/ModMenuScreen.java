package com.example.customclient.gui;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.example.customclient.keybind.ActivationMode;
import com.example.customclient.keybind.Keybind;
import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.mod.ModManager;
import com.example.customclient.mod.builtin.ArmorDurabilityMod;
import com.example.customclient.mod.builtin.HudMod;
import com.example.customclient.mod.builtin.ModHudMod;
import com.example.customclient.setting.BlockListSetting;
import com.example.customclient.setting.BlockSelectionSetting;
import com.example.customclient.setting.BooleanSetting;
import com.example.customclient.setting.ColorSetting;
import com.example.customclient.setting.EntityListSetting;
import com.example.customclient.setting.ItemListSetting;
import com.example.customclient.setting.ModeSetting;
import com.example.customclient.setting.NumberSetting;
import com.example.customclient.setting.Setting;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;

/**
 * Interactive mod HUD, opened with H.
 *
 * <p>Mods are grouped into category panels laid out side by side. Right-click
 * a mod row to turn the mod on or off. Left-click a mod row to open its
 * settings card. Left-click a panel header to collapse or expand the panel;
 * drag a panel header to move the panel. Panel positions and collapsed states
 * are saved in {@link PanelLayout}.
 *
 * <p>In the settings card every setting has its own control: a checkbox for
 * on/off settings, a slider for numbers, a dropdown list for text options and a
 * color swatch for colors. Left-click toggles a checkbox, sets or drags a
 * slider, opens or picks from a dropdown and opens the color picker from a
 * color row. Right-click steps a number down, cycles a list backward or steps
 * through the preset colors, Shift makes steps bigger, and middle-click resets
 * the setting to its default.
 */
public final class ModMenuScreen extends Screen {
	private static final int ACCENT = 0xFF2DD4BF;
	private static final int ENABLED = 0xFF4ADE80;
	private static final int PANEL_BG = 0xFF202126;
	private static final int BORDER = 0xFF32353E;
	private static final int ROW_BG = 0xFF292B32;
	private static final int ROW_HOVER = 0xFF383C46;
	private static final int SLIDER_TRACK = 0xFF3A3D46;
	private static final int TEXT = 0xFFF3F4F6;
	private static final int TEXT_SOFT = 0xFFD1D5DB;
	private static final int MUTED = 0xFF9CA3AF;
	private static final int DIM = 0xFF6B7280;
	private static final int SHADOW = 0x66000000;
	private static final int KEYBOUND_ROW = 0xFF243536;
	private static final int LISTEN_ROW = 0xFF274A47;
	private static final int CONFLICT_TEXT = 0xFFF87171;
	private static final int WARN_TEXT = 0xFFFBBF24;
	private static final int SELECT_ROW_H = 13;
	private static final int SELECT_HEADER_H = 11;
	private static final int ADD_ROW_H = 15;
	private static final int SELECT_PAD = 2;

	private static final int TOP_INSET = 28;
	private static final int BOTTOM_INSET = 20;
	private static final int CARD_PAD = 6;
	private static final int CARD_GAP = 6;
	private static final int CARD_MAX_WIDTH = 206;
	private static final int CARD_MIN_SIDE_WIDTH = 110;
	private static final int SETTING_ROW_H = 20;
	private static final int SETTING_STEP = 22;
	private static final int GROUP_HEADER_H = 13;
	private static final int NOTE_H = 10;
	private static final int NOTE_STEP = 12;
	private static final String BOTTOM_HINT = "RMB: on/off  |  LMB: settings  |  Header: click collapse, drag move  |  Esc: close";
	private static final String SHORT_HINT = "RMB: on/off  |  LMB: settings  |  Esc: close";
	private static final String KEYBIND_HINT = "LMB: assign  |  RMB: clear  |  MMB: default key  |  Esc: cancel or close";
	private static final String KEYBIND_SHORT_HINT = "LMB: assign  |  RMB: clear  |  MMB: default  |  Esc: close";
	private static final String ACTIVE_HINT = "LMB: settings  |  RMB: turn off  |  Scroll: move list  |  Esc: close";
	private static final String ACTIVE_SHORT_HINT = "LMB: settings  |  RMB: off  |  Esc: close";
	private static final String CLIENT_HINT = "LMB: change or open list  |  RMB: previous  |  MMB: reset  |  Esc: close";
	private static final String CLIENT_SHORT_HINT = "LMB: change  |  RMB: previous  |  MMB: reset  |  Esc: close";
	private static final String GEAR_HUD_HINT = "GearHUD: drag to move";
	private static final int GEAR_HUD_EDGE_GRAB = 3;

	private final ModManager modManager;
	private final KeyMapping toggleKey;
	private final ModHudRenderer renderer;
	private final KeybindPanel keybindPanel;
	private final ConflictSettingsPanel conflictPanel;
	private final ActiveModulesPanel activePanel;

	private List<ModHudRenderer.Box> boxes = List.of();
	private List<ModHudRenderer.HeaderBox> headers = List.of();
	private List<ModHudRenderer.PanelBox> panelBoxes = List.of();
	private ModHudRenderer.Layout layout = ModHudRenderer.Layout.EMPTY;
	private ModCategory dragPanelCategory;
	private int dragPanelGrabX;
	private int dragPanelGrabY;
	private double dragPanelStartX;
	private double dragPanelStartY;
	private boolean dragPanelMoved;
	private ArmorDurabilityMod.Bounds gearHudBounds;
	private boolean dragGearHud;
	private int dragGearHudGrabX;
	private int dragGearHudGrabY;
	private double dragGearHudStartX;
	private double dragGearHudStartY;
	private boolean dragGearHudMoved;
	private ClientMod selectedMod;
	private ClientMod cardMod;
	private double cardProgress;
	private double listScrollX;
	private double listScrollY;
	private double cardScroll;
	private long lastNanos;
	private CardGeometry cardGeometry;
	private ModeSetting openDropdown;
	private DropdownGeometry dropdownGeometry;
	private ColorSetting openPicker;
	private PickerGeometry pickerGeometry;
	private ColorSetting dragPicker;
	private int pickerDragArea;
	private float pickerHue;
	private float pickerSaturation;
	private float pickerValue;
	private NumberSetting dragSetting;
	private SettingRow dragRow;
	private ItemListSetting editingList;
	private final StringBuilder listEditBuffer = new StringBuilder();
	private Setting<String> editingTextList;
	private final StringBuilder textListBuffer = new StringBuilder();
	private BlockSelectionSetting expandedSelection;
	private BlockSelectionSetting editingCustomBlocks;
	private final StringBuilder customBlockBuffer = new StringBuilder();
	private Tab tab = Tab.MODS;
	private List<TabBox> tabBoxes = List.of();
	private Keybind listeningKeybind;
	private String cardNotice;
	private int cardNoticeColor;
	private long cardNoticeUntil;

	private enum Tab {
		MODS("Mods"),
		ACTIVE("Active"),
		KEYBINDS("Keybinds"),
		CLIENT("Client");

		private final String label;

		Tab(String label) {
			this.label = label;
		}
	}

	private record TabBox(Tab tab, int x, int y, int width, int height) {
		boolean contains(double mouseX, double mouseY) {
			return mouseX >= this.x && mouseX < this.x + this.width
					&& mouseY >= this.y && mouseY < this.y + this.height;
		}
	}

	private record SettingRow(Setting<?> setting, String header, Keybind keybind, String note, int noteColor,
			int x, int y, int width, int height) {
		boolean contains(double mouseX, double mouseY) {
			return mouseX >= this.x && mouseX < this.x + this.width
					&& mouseY >= this.y && mouseY < this.y + this.height;
		}

		boolean isHeader() {
			return this.setting == null && this.keybind == null && this.note == null;
		}

		boolean isKeybindField() {
			return this.keybind != null;
		}

		boolean isNote() {
			return this.note != null;
		}
	}

	/** One card row before placement: a setting, a key bind field, a note or a group title. */
	private record CardRow(Setting<?> setting, String header, Keybind keybind, String note, int noteColor, int height,
			int relY) {
		static CardRow headerRow(String title, int relY) {
			return new CardRow(null, title, null, null, 0, 0, relY);
		}

		static CardRow settingRow(Setting<?> setting, int relY) {
			return new CardRow(setting, null, null, null, 0, 0, relY);
		}

		static CardRow settingRow(Setting<?> setting, int height, int relY) {
			return new CardRow(setting, null, null, null, 0, height, relY);
		}

		static CardRow keyRow(Keybind keybind, int relY) {
			return new CardRow(null, null, keybind, null, 0, 0, relY);
		}

		static CardRow noteRow(String note, int color, int relY) {
			return new CardRow(null, null, null, note, color, 0, relY);
		}
	}

	/** One open dropdown list, in screen coordinates. */
	private record DropdownGeometry(ModeSetting setting, int x, int y, int width, int itemHeight, List<String> options) {
		int height() {
			return this.options.size() * this.itemHeight;
		}

		/** Index of the option under the mouse, or -1. */
		int optionAt(double mouseX, double mouseY) {
			if (mouseX < this.x || mouseX >= this.x + this.width || mouseY < this.y
					|| mouseY >= this.y + this.height()) {
				return -1;
			}

			int index = (int) ((mouseY - this.y) / this.itemHeight);
			return index >= 0 && index < this.options.size() ? index : -1;
		}
	}

	/** One open color picker, in screen coordinates. */
	private record PickerGeometry(ColorSetting setting, int x, int y) {
		private static final int PAD = 6;
		private static final int HEADER_H = 14;
		private static final int SV_SIZE = 84;
		private static final int HUE_WIDTH = 10;
		private static final int SWATCH = 8;
		private static final int SWATCH_GAP = 2;
		private static final int COLUMNS = 8;
		static final int WIDTH = PAD * 2 + SV_SIZE + 6 + HUE_WIDTH;
		static final int HEIGHT = PAD + HEADER_H + 2 + SV_SIZE + 6 + 2 * SWATCH + SWATCH_GAP + PAD;

		/** Left edge of the saturation/value square. */
		int svX() {
			return this.x + PAD;
		}

		int svY() {
			return this.y + PAD + HEADER_H + 2;
		}

		int hueX() {
			return this.svX() + SV_SIZE + 6;
		}

		int hueY() {
			return this.svY();
		}

		int paletteX() {
			return this.x + (WIDTH - (COLUMNS * SWATCH + (COLUMNS - 1) * SWATCH_GAP)) / 2;
		}

		int paletteY() {
			return this.svY() + SV_SIZE + 6;
		}

		boolean contains(double mouseX, double mouseY) {
			return mouseX >= this.x && mouseX < this.x + WIDTH && mouseY >= this.y && mouseY < this.y + HEIGHT;
		}

		boolean inSv(double mouseX, double mouseY) {
			return mouseX >= this.svX() && mouseX < this.svX() + SV_SIZE && mouseY >= this.svY()
					&& mouseY < this.svY() + SV_SIZE;
		}

		boolean inHue(double mouseX, double mouseY) {
			return mouseX >= this.hueX() && mouseX < this.hueX() + HUE_WIDTH && mouseY >= this.hueY()
					&& mouseY < this.hueY() + SV_SIZE;
		}

		/** Index of the palette swatch under the mouse, or -1. */
		int swatchAt(double mouseX, double mouseY) {
			for (int index = 0; index < ColorSetting.PRESETS.length; index++) {
				int column = index % COLUMNS;
				int row = index / COLUMNS;
				double swatchX = this.paletteX() + column * (SWATCH + SWATCH_GAP);
				double swatchY = this.paletteY() + row * (SWATCH + SWATCH_GAP);

				if (mouseX >= swatchX && mouseX < swatchX + SWATCH && mouseY >= swatchY
						&& mouseY < swatchY + SWATCH) {
					return index;
				}
			}

			return -1;
		}
	}

	private record CardGeometry(ClientMod mod, int x, int y, int width, int height, int contentHeight,
			int titleY, int categoryY, int descY, List<String> descLines, int dividerY, int settingsY,
			List<SettingRow> rows, int hintY, List<String> hintLines, int innerX, int innerW, int scroll) {
		int maxScroll() {
			return Math.max(0, this.contentHeight - this.height);
		}
	}

	public ModMenuScreen(ModManager modManager, KeyMapping toggleKey) {
		super(Component.literal(ClientBranding.NAME));
		this.modManager = modManager;
		this.toggleKey = toggleKey;
		this.renderer = new ModHudRenderer(modManager);
		this.keybindPanel = new KeybindPanel(modManager, mod -> {
			this.setTab(Tab.MODS);
			this.selectedMod = mod;
		});
		this.conflictPanel = new ConflictSettingsPanel(modManager);
		this.activePanel = new ActiveModulesPanel(modManager, mod -> {
			this.setTab(Tab.MODS);
			this.selectedMod = mod;
		});
		// Opening the ClickGUI is a GUI open: drop any runtime locks from this tick.
		modManager.getConflicts().resetRuntimeLocks("GUI open");
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public boolean isInGameUi() {
		return true;
	}

	private ModHudMod hudSettings() {
		return this.modManager.getMod(ModHudMod.ID) instanceof ModHudMod mod ? mod : null;
	}

	private boolean showBrandLogo() {
		return !(this.modManager.getMod(HudMod.ID) instanceof HudMod hud) || hud.showLogo();
	}

	private boolean alignRight() {
		ModHudMod hud = this.hudSettings();
		return hud == null || hud.getSide().endsWith("Right");
	}

	private boolean anchorBottom() {
		ModHudMod hud = this.hudSettings();
		return hud != null && hud.getSide().startsWith("Bottom");
	}

	private boolean useAnimations() {
		ModHudMod hud = this.hudSettings();
		return hud == null || hud.useAnimations();
	}

	private boolean hasBackground() {
		ModHudMod hud = this.hudSettings();
		return hud == null || hud.hasBackground();
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
		super.render(graphics, mouseX, mouseY, partialTick);

		long now = System.nanoTime();
		double delta = this.lastNanos == 0L
				? 0.016
				: ModHudRenderer.clamp((now - this.lastNanos) / 1_000_000_000.0, 0.0, 0.05);
		this.lastNanos = now;
		boolean animate = this.useAnimations();

		if (this.selectedMod != null && this.selectedMod != this.cardMod) {
			this.cardMod = this.selectedMod;
			this.cardProgress = Math.min(this.cardProgress, 0.2);
			this.cardScroll = 0.0;
			this.openDropdown = null;
			this.openPicker = null;
			this.dragPicker = null;
			this.pickerDragArea = 0;
			this.dragSetting = null;
			this.dragRow = null;
			this.cancelListEdit();
			this.cancelTextListEdit();
			this.cancelCustomBlockEdit();
			this.expandedSelection = null;
		}

		double cardTarget = this.selectedMod != null ? 1.0 : 0.0;
		this.cardProgress = animate
				? ModHudRenderer.moveToward(this.cardProgress, cardTarget, delta / 0.16)
				: cardTarget;

		if (this.selectedMod == null && this.cardProgress <= 0.001) {
			this.cardMod = null;
		}

		int width = graphics.guiWidth();
		int height = graphics.guiHeight();

		// Lightly darken the world while the interactive HUD is open.
		graphics.fill(0, 0, this.width, this.height, 0x66000000);
		this.dropdownGeometry = null;
		this.pickerGeometry = null;

		if (this.tab == Tab.CLIENT) {
			this.boxes = List.of();
			this.headers = List.of();
			this.panelBoxes = List.of();
			this.layout = ModHudRenderer.Layout.EMPTY;
			this.cardGeometry = null;
			this.conflictPanel.render(graphics, this.font, mouseX, mouseY, TOP_INSET, height - BOTTOM_INSET);
		} else if (this.tab == Tab.KEYBINDS) {
			this.boxes = List.of();
			this.headers = List.of();
			this.panelBoxes = List.of();
			this.layout = ModHudRenderer.Layout.EMPTY;
			this.cardGeometry = null;
			this.keybindPanel.render(graphics, this.font, mouseX, mouseY, TOP_INSET, height - BOTTOM_INSET);
		} else if (this.tab == Tab.ACTIVE) {
			this.boxes = List.of();
			this.headers = List.of();
			this.panelBoxes = List.of();
			this.layout = ModHudRenderer.Layout.EMPTY;
			this.cardGeometry = null;
			this.activePanel.render(graphics, this.font, mouseX, mouseY, TOP_INSET, height - BOTTOM_INSET);
		} else {
			int toastHeight = ModHudRenderer.activeToastHeight(this.minecraft);
			List<ModHudRenderer.Overlay> overlays = toastHeight > 0
					? List.of(new ModHudRenderer.Overlay(width - Toast.DEFAULT_WIDTH, 0,
							Toast.DEFAULT_WIDTH, toastHeight))
					: List.of();
			ModHudRenderer.Frame frame = this.renderer.render(graphics, this.font, mod -> true, this.alignRight(),
					this.anchorBottom(), true, this.hasBackground(), animate, TOP_INSET, BOTTOM_INSET,
					(int) Math.round(this.listScrollX), (int) Math.round(this.listScrollY), mouseX, mouseY,
					this.selectedMod, this.modManager.getPanelLayout(), overlays);
			this.boxes = frame.boxes();
			this.headers = frame.headers();
			this.panelBoxes = frame.panels();
			this.layout = frame.layout();
			this.listScrollX = ModHudRenderer.clamp(this.listScrollX, 0.0, this.layout.maxScrollX());
			this.listScrollY = ModHudRenderer.clamp(this.listScrollY, 0.0, this.layout.maxScrollY());

			// Settings card.
			if (this.cardMod != null && this.cardProgress > 0.01) {
				double eased = ModHudRenderer.smoothstep(this.cardProgress);
				this.cardGeometry = this.buildCard(this.cardMod, width, height, eased);
				this.drawCard(graphics, mouseX, mouseY, this.cardGeometry, eased);
			} else {
				this.cardGeometry = null;
				this.openDropdown = null;
				this.openPicker = null;
			}

			// Open dropdown list: its place is measured here and it is drawn last, on top
			// of the card, the header and the bottom hint.
			if (this.openDropdown != null && this.cardGeometry != null) {
				SettingRow row = findSettingRow(this.cardGeometry, this.openDropdown);

				if (row == null) {
					this.openDropdown = null;
				} else {
					this.dropdownGeometry = this.buildDropdown(this.openDropdown, row, width, height);
				}
			}

			// Open color picker: placed next to its row and drawn last, on top of everything.
			if (this.openPicker != null && this.cardGeometry != null) {
				SettingRow row = findSettingRow(this.cardGeometry, this.openPicker);

				if (row == null) {
					this.openPicker = null;
				} else {
					this.pickerGeometry = this.buildPicker(this.openPicker, row, width, height);
				}
			}
		}

		// GearHUD preview: drag it here to move the ArmorDurability overlay.
		if (this.tab == Tab.MODS
				&& this.modManager.getMod(ArmorDurabilityMod.ID) instanceof ArmorDurabilityMod gearHud
				&& gearHud.isEnabled()) {
			this.gearHudBounds = gearHud.renderPreview(graphics, this.minecraft);

			if (this.gearHudBounds != null) {
				this.drawGearHudPreviewFrame(graphics, this.gearHudBounds, width, height);
			}
		} else {
			this.gearHudBounds = null;
		}

		// Header: VEXORA logo or title, then tabs.
		int titleX = 21;
		boolean logoDrawn = false;

		if (this.showBrandLogo()) {
			ClientBranding.LogoSize logo = ClientBranding.fitLogo(120, 22);
			logoDrawn = ClientBranding.drawLogo(graphics, this.minecraft, 12, 4, logo);

			if (logoDrawn) {
				titleX = 12 + logo.width() + 8;
			}
		}

		if (!logoDrawn) {
			graphics.fill(12, 10, 15, 22, ACCENT);
			graphics.drawString(this.font, ClientBranding.NAME, titleX, 11, TEXT, true);
			titleX += this.font.width(ClientBranding.NAME) + 8;
		}

		this.tabBoxes = this.drawTabs(graphics, titleX, mouseX, mouseY);

		// Bottom hint.
		String hint;
		String shortHint;

		if (this.tab == Tab.KEYBINDS) {
			hint = KEYBIND_HINT;
			shortHint = KEYBIND_SHORT_HINT;
		} else if (this.tab == Tab.ACTIVE) {
			hint = ACTIVE_HINT;
			shortHint = ACTIVE_SHORT_HINT;
		} else if (this.tab == Tab.CLIENT) {
			hint = CLIENT_HINT;
			shortHint = CLIENT_SHORT_HINT;
		} else {
			hint = BOTTOM_HINT;
			shortHint = SHORT_HINT;
		}

		if (this.font.width(hint) <= width - 12) {
			graphics.drawCenteredString(this.font, hint, width / 2, height - 13, MUTED);
		} else {
			graphics.drawCenteredString(this.font, shortHint, width / 2, height - 13, MUTED);
		}

		// The open dropdown list sits on top of everything else.
		if (this.dropdownGeometry != null) {
			this.drawDropdown(graphics, mouseX, mouseY, this.dropdownGeometry);
		}

		// The open color picker sits on top of everything else.
		if (this.pickerGeometry != null) {
			this.drawPicker(graphics, mouseX, mouseY);
		}
	}

	private CardGeometry buildCard(ClientMod mod, int guiWidth, int guiHeight, double eased) {
		ModHudRenderer.Layout list = this.layout;
		boolean hasList = list.listWidth() > 0 && list.listHeight() > 0;
		int listLeft = hasList ? list.listX() : ModHudRenderer.MARGIN;
		int listRight = hasList ? list.listX() + list.listWidth() : guiWidth - ModHudRenderer.MARGIN;
		int listTop = hasList ? list.listY() : TOP_INSET;
		int listBottom = hasList ? list.listY() + list.listHeight() : TOP_INSET;

		// Prefer a card beside the whole panel row, so no panel is covered. The
		// card gets narrower when the free space there is smaller than its ideal width.
		int maxCardWidth = Math.max(40, Math.min(CARD_MAX_WIDTH, guiWidth - ModHudRenderer.MARGIN * 2));
		int leftSpace = hasList ? listLeft - CARD_GAP - ModHudRenderer.MARGIN : 0;
		int rightSpace = hasList ? guiWidth - ModHudRenderer.MARGIN - listRight - CARD_GAP : 0;
		int side = 0;

		if (hasList && leftSpace >= CARD_MIN_SIDE_WIDTH && leftSpace >= rightSpace) {
			side = -1;
		} else if (hasList && rightSpace >= CARD_MIN_SIDE_WIDTH) {
			side = 1;
		} else if (hasList && leftSpace >= CARD_MIN_SIDE_WIDTH) {
			side = -1;
		}

		int cardWidth = side == 0
				? maxCardWidth
				: Math.min(maxCardWidth, side == 1 ? rightSpace : leftSpace);
		cardWidth = Math.max(40, cardWidth);
		int innerW = Math.max(20, cardWidth - 12);

		List<String> descLines = this.wrapText(mod.getDescription(), innerW);
		List<String> hintLines = this.wrapText(cardHint(mod), innerW);
		List<Setting<?>> settings = mod.getSettings();
		Keybind keybind = this.modManager.getKeybinds().getKeybind(mod);
		List<CardRow> cardRows = new ArrayList<>();
		int rel = 0;

		if (keybind != null) {
			cardRows.add(CardRow.headerRow("Keybind", rel));
			rel += GROUP_HEADER_H;
			cardRows.add(CardRow.keyRow(keybind, rel));
			rel += SETTING_STEP;
			cardRows.add(CardRow.settingRow(keybind.getModeSetting(), rel));
			rel += SETTING_STEP;

			if (keybind.getMode() == ActivationMode.DOUBLE_PRESS) {
				cardRows.add(CardRow.settingRow(keybind.getDoublePressSetting(), rel));
				rel += SETTING_STEP;
			}

			for (ClientMod conflict : this.modManager.getKeybinds().getConflicts(mod)) {
				cardRows.add(CardRow.noteRow("Conflict: also bound to " + conflict.getName(), CONFLICT_TEXT, rel));
				rel += NOTE_STEP;
			}
		}

		String lastGroup = "\u0000";

		for (Setting<?> setting : settings) {
			String group = setting.getGroup();

			if (!group.equals(lastGroup)) {
				lastGroup = group;
				cardRows.add(CardRow.headerRow(group.isEmpty() ? "Settings" : group, rel));
				rel += GROUP_HEADER_H;
			}

			if (setting instanceof BlockSelectionSetting selection) {
				BlockListSetting customList = findBlockList(mod);
				int rowHeight = SETTING_ROW_H
						+ (this.expandedSelection == selection ? selectionPanelHeight(customList) : 0);
				cardRows.add(CardRow.settingRow(setting, rowHeight, rel));
				rel += rowHeight + 2;
			} else {
				cardRows.add(CardRow.settingRow(setting, rel));
				rel += SETTING_STEP;
			}
		}

		int settingsBlock = cardRows.isEmpty() ? 12 : rel - (SETTING_STEP - SETTING_ROW_H);

		int cursor = 0;
		int titleRel = cursor;
		cursor += 11;
		int categoryRel = cursor;
		cursor += 13;
		int descRel = cursor;
		cursor += descLines.size() * 10 + 4;
		int dividerRel = cursor;
		cursor += 7;
		int settingsRel = cursor;
		cursor += settingsBlock;
		cursor += 5;
		int hintRel = cursor;
		cursor += hintLines.size() * 10;
		int contentHeight = CARD_PAD + cursor + CARD_PAD;

		int availableH = Math.max(40, guiHeight - TOP_INSET - BOTTOM_INSET);
		int cardHeight = Math.min(contentHeight, availableH);
		this.cardScroll = ModHudRenderer.clamp(this.cardScroll, 0.0, Math.max(0, contentHeight - cardHeight));

		// Anchor the card to the row of the selected mod. When the row is
		// collapsed or scrolled out of view, use the category header instead.
		int anchorX = ModHudRenderer.MARGIN;
		int anchorY = TOP_INSET;
		int anchorW = 0;
		boolean found = false;

		for (ModHudRenderer.Box box : this.boxes) {
			if (box.mod() == mod) {
				anchorX = box.x();
				anchorY = box.y();
				anchorW = box.width();
				found = true;
				break;
			}
		}

		if (!found) {
			for (ModHudRenderer.HeaderBox header : this.headers) {
				if (header.category() == mod.getCategory()) {
					anchorX = header.x();
					anchorY = header.y();
					anchorW = header.width();
					found = true;
					break;
				}
			}
		}

		// When neither side has room, use the space below the row (or above it).
		// Only when nothing fits, the card sits on top of the row.
		int maxY = Math.max(TOP_INSET, guiHeight - BOTTOM_INSET - cardHeight);
		int preferredX = found ? anchorX + anchorW - cardWidth : ModHudRenderer.MARGIN;
		int clampedX = (int) Math.round(ModHudRenderer.clamp(preferredX,
				ModHudRenderer.MARGIN, guiWidth - ModHudRenderer.MARGIN - cardWidth));
		int clampedY = (int) Math.round(ModHudRenderer.clamp(anchorY, TOP_INSET, maxY));
		int finalX = clampedX;
		int finalY = clampedY;
		int verticalDir = 0;
		boolean placed = false;

		// A moved panel can sit outside the automatic row. Place its card beside the
		// moved panel first, so the card does not cover the panel it belongs to.
		ModHudRenderer.PanelBox movedPanel = this.modManager.getPanelLayout().getPosition(mod.getCategory()) != null
				? this.panelBox(mod.getCategory())
				: null;

		if (movedPanel != null) {
			int sideY = (int) Math.round(ModHudRenderer.clamp(movedPanel.y(), TOP_INSET, maxY));
			int rightX = movedPanel.x() + movedPanel.width() + CARD_GAP;
			int leftX = movedPanel.x() - CARD_GAP - cardWidth;
			int centeredX = (int) Math.round(ModHudRenderer.clamp(
					movedPanel.x() + (movedPanel.width() - cardWidth) / 2.0,
					ModHudRenderer.MARGIN, guiWidth - ModHudRenderer.MARGIN - cardWidth));

			if (rightX + cardWidth <= guiWidth - ModHudRenderer.MARGIN) {
				finalX = rightX;
				finalY = sideY;
				side = 1;
				placed = true;
			} else if (leftX >= ModHudRenderer.MARGIN) {
				finalX = leftX;
				finalY = sideY;
				side = -1;
				placed = true;
			} else if (movedPanel.y() + movedPanel.height() + CARD_GAP + cardHeight <= guiHeight - BOTTOM_INSET) {
				finalX = centeredX;
				finalY = movedPanel.y() + movedPanel.height() + CARD_GAP;
				verticalDir = 1;
				placed = true;
			} else if (movedPanel.y() - CARD_GAP - cardHeight >= TOP_INSET) {
				finalX = centeredX;
				finalY = movedPanel.y() - CARD_GAP - cardHeight;
				verticalDir = -1;
				placed = true;
			}
		}

		if (!placed) {
			if (side == 1) {
				finalX = listRight + CARD_GAP;
				finalY = clampedY;
			} else if (side == -1) {
				finalX = listLeft - CARD_GAP - cardWidth;
				finalY = clampedY;
			} else if (hasList && listBottom + CARD_GAP + cardHeight <= guiHeight - BOTTOM_INSET) {
				finalX = clampedX;
				finalY = listBottom + CARD_GAP;
				verticalDir = 1;
			} else if (hasList && listTop - CARD_GAP - cardHeight >= TOP_INSET) {
				finalX = clampedX;
				finalY = listTop - CARD_GAP - cardHeight;
				verticalDir = -1;
			}
		}

		int slideX = side == 0 ? 0 : -(int) Math.round((1.0 - eased) * 10.0) * side;
		int slideY = verticalDir == 0 ? 0 : -(int) Math.round((1.0 - eased) * 8.0) * verticalDir;
		int x = finalX + slideX;
		int cardY = finalY + slideY;
		int contentTop = cardY + CARD_PAD - (int) Math.round(this.cardScroll);

		int innerX = x + 6;
		int titleY = contentTop + titleRel;
		int categoryY = contentTop + categoryRel;
		int descY = contentTop + descRel;
		int dividerY = contentTop + dividerRel;
		int settingsY = contentTop + settingsRel;
		int hintY = contentTop + hintRel;

		List<SettingRow> rows = new ArrayList<>();

		for (CardRow row : cardRows) {
			int rowHeight = row.header() != null ? GROUP_HEADER_H
					: row.note() != null ? NOTE_H : row.height() > 0 ? row.height() : SETTING_ROW_H;
			rows.add(new SettingRow(row.setting(), row.header(), row.keybind(), row.note(), row.noteColor(),
					innerX, settingsY + row.relY(), innerW, rowHeight));
		}

		return new CardGeometry(mod, x, cardY, cardWidth, cardHeight, contentHeight,
				titleY, categoryY, descY, descLines, dividerY, settingsY, rows, hintY, hintLines,
				innerX, innerW, (int) Math.round(this.cardScroll));
	}

	private void drawCard(GuiGraphics graphics, int mouseX, int mouseY, CardGeometry card, double eased) {
		if (card == null) {
			return;
		}

		int x = card.x();
		int y = card.y();
		int width = card.width();
		int height = card.height();
		ClientMod mod = card.mod();
		int accent = ModHudRenderer.categoryColor(mod.getCategory());

		ModHudRenderer.fillRounded(graphics, x + 1, y + 2, width, height, ModHudRenderer.withAlpha(SHADOW, eased));
		ModHudRenderer.fillRounded(graphics, x, y, width, height, ModHudRenderer.withAlpha(PANEL_BG, eased));
		graphics.renderOutline(x, y, width, height, ModHudRenderer.withAlpha(BORDER, eased));
		graphics.fill(x + 2, y, x + width - 2, y + 1, ModHudRenderer.withAlpha(accent, eased));

		graphics.enableScissor(x + 1, y + 1, x + width - 1, y + height - 1);

		int innerW = card.innerW();
		String stateText = mod.isEnabled() ? "ON" : "OFF";
		int stateWidth = this.font.width(stateText);
		String title = ModHudRenderer.trimText(this.font, mod.getName(), Math.max(0, innerW - stateWidth - 6));
		graphics.drawString(this.font, title, card.innerX(), card.titleY(), ModHudRenderer.withAlpha(TEXT, eased), true);
		graphics.drawString(this.font, stateText, card.innerX() + innerW - stateWidth, card.titleY(),
				ModHudRenderer.withAlpha(mod.isEnabled() ? ENABLED : DIM, eased), false);

		graphics.drawString(this.font, mod.getCategory().getDisplayName().toUpperCase(Locale.ROOT),
				card.innerX(), card.categoryY(), ModHudRenderer.withAlpha(accent, eased), false);

		int descY = card.descY();

		for (String line : card.descLines()) {
			graphics.drawString(this.font, line, card.innerX(), descY, ModHudRenderer.withAlpha(MUTED, eased), false);
			descY += 10;
		}

		graphics.fill(card.innerX(), card.dividerY(), card.innerX() + innerW, card.dividerY() + 1,
				ModHudRenderer.withAlpha(BORDER, eased));

		if (card.rows().isEmpty()) {
			graphics.drawString(this.font, "This mod has no settings.", card.innerX(), card.settingsY(),
					ModHudRenderer.withAlpha(MUTED, eased), false);
		} else {
			for (SettingRow row : card.rows()) {
				if (row.isHeader()) {
					this.drawSettingGroup(graphics, row, accent, eased);
					continue;
				}

				boolean rowVisible = row.y() + row.height() > y && row.y() < y + height;

				if (row.isNote()) {
					if (rowVisible) {
						int noteY = row.y() + (row.height() - this.font.lineHeight) / 2;
						graphics.drawString(this.font,
								ModHudRenderer.trimText(this.font, row.note(), Math.max(0, row.width() - 10)),
								row.x() + 5, noteY, ModHudRenderer.withAlpha(row.noteColor(), eased), false);
					}

					continue;
				}

				boolean hovered = this.selectedMod == mod && rowVisible && row.contains(mouseX, mouseY);
				boolean keyField = row.isKeybindField();
				boolean listening = keyField && this.listeningKeybind == row.keybind();
				boolean open = row.setting() != null
						&& (this.openDropdown == row.setting() || this.openPicker == row.setting()
								|| this.editingList == row.setting() || this.editingTextList == row.setting()
								|| this.expandedSelection == row.setting()
								|| this.editingCustomBlocks == row.setting());
				int rowBackground;

				if (listening) {
					rowBackground = LISTEN_ROW;
				} else if (hovered || open) {
					rowBackground = ROW_HOVER;
				} else if (keyField && row.keybind().isBound()) {
					rowBackground = KEYBOUND_ROW;
				} else {
					rowBackground = ROW_BG;
				}

				ModHudRenderer.fillRounded(graphics, row.x(), row.y(), row.width(), row.height(),
						ModHudRenderer.withAlpha(rowBackground, eased));

				if (keyField) {
					this.drawKeybindFieldRow(graphics, row, eased);
					continue;
				}

				Setting<?> setting = row.setting();

				if (setting instanceof BooleanSetting booleanSetting) {
					this.drawCheckboxRow(graphics, row, booleanSetting, eased);
				} else if (setting instanceof NumberSetting numberSetting) {
					this.drawSliderRow(graphics, row, numberSetting, accent, eased);
				} else if (setting instanceof ModeSetting modeSetting) {
					this.drawDropdownRow(graphics, row, modeSetting, accent, eased);
				} else if (setting instanceof ColorSetting colorSetting) {
					this.drawColorRow(graphics, row, colorSetting, accent,
							eased);
				} else if (setting instanceof ItemListSetting listSetting) {
					this.drawItemListRow(graphics, row, listSetting, accent, eased);
				} else if (setting instanceof BlockSelectionSetting selectionSetting) {
					this.drawBlockSelectionRow(graphics, mouseX, mouseY, mod, row, selectionSetting, accent, eased);
				} else if (setting instanceof BlockListSetting blockListSetting) {
					if (findBlockSelection(mod) != null) {
						this.drawBlockListRow(graphics, mod, row, blockListSetting, accent, eased);
					} else {
						this.drawTextListRow(graphics, row, blockListSetting, accent, eased);
					}
				} else if (setting instanceof EntityListSetting entityListSetting) {
					this.drawTextListRow(graphics, row, entityListSetting, accent, eased);
				} else {
					this.drawValueRow(graphics, row, setting, accent, eased);
				}
			}
		}

		int hintY = card.hintY();

		for (String line : card.hintLines()) {
			graphics.drawString(this.font, line, card.innerX(), hintY, ModHudRenderer.withAlpha(DIM, eased), false);
			hintY += 10;
		}

		if (this.cardNotice != null && card.mod() == this.cardMod && System.nanoTime() < this.cardNoticeUntil) {
			int noticeY = y + height - 12;
			graphics.fill(card.innerX(), noticeY - 2, card.innerX() + innerW, noticeY + this.font.lineHeight + 1,
					ModHudRenderer.withAlpha(0xF0202126, eased));
			graphics.drawString(this.font,
					ModHudRenderer.trimText(this.font, this.cardNotice, Math.max(0, innerW)),
					card.innerX(), noticeY, ModHudRenderer.withAlpha(this.cardNoticeColor, eased), false);
		}

		graphics.disableScissor();

		if (card.maxScroll() > 0) {
			ModHudRenderer.drawScrollbar(graphics, x + width - 4, y + 4, Math.max(8, height - 8),
					card.scroll(), card.maxScroll());
		}
	}

	private void drawSettingGroup(GuiGraphics graphics, SettingRow row, int accent, double eased) {
		String text = row.header().toUpperCase(Locale.ROOT);
		int textY = row.y() + (row.height() - this.font.lineHeight) / 2;
		graphics.drawString(this.font, text, row.x() + 5, textY, ModHudRenderer.withAlpha(accent, eased), true);
		int lineX = row.x() + 5 + this.font.width(text) + 5;
		int lineEnd = row.x() + row.width() - 5;
		int lineY = row.y() + row.height() / 2 + 1;

		if (lineX < lineEnd) {
			graphics.fill(lineX, lineY, lineEnd, lineY + 1, ModHudRenderer.withAlpha(BORDER, eased));
		}
	}

	/**
	 * Draws the label of a setting row, cut to {@code maxWidth} pixels.
	 */
	private void drawRowLabel(GuiGraphics graphics, SettingRow row, String label, int maxWidth, int textY,
			double eased) {
		graphics.drawString(this.font, ModHudRenderer.trimText(this.font, label, Math.max(0, maxWidth)),
				row.x() + 5, textY, ModHudRenderer.withAlpha(TEXT_SOFT, eased), false);
	}

	/**
	 * Key bind field row: name on the left, the assigned key on the right.
	 * While listening it shows "Press a key..." instead.
	 */
	private void drawKeybindFieldRow(GuiGraphics graphics, SettingRow row, double eased) {
		boolean listening = this.listeningKeybind == row.keybind();
		String value = listening ? "Press a key..." : row.keybind().getLabel();
		int maxValue = Math.max(0, row.width() - 10 - this.font.width("Key") - 6);
		String shown = ModHudRenderer.trimText(this.font, value, maxValue);
		int textY = row.y() + (row.height() - this.font.lineHeight) / 2;
		int valueColor = listening || row.keybind().isBound() ? ACCENT : DIM;
		graphics.drawString(this.font, "Key", row.x() + 5, textY, ModHudRenderer.withAlpha(TEXT_SOFT, eased), false);
		graphics.drawString(this.font, shown, row.x() + row.width() - 5 - this.font.width(shown), textY,
				ModHudRenderer.withAlpha(valueColor, eased), false);
	}

	/**
	 * Row for a setting without its own control: name on the left, value on the right.
	 */
	private void drawValueRow(GuiGraphics graphics, SettingRow row, Setting<?> setting, int accent, double eased) {
		String valueText = setting.displayValue();
		int valueWidth = this.font.width(valueText);
		int textY = row.y() + (row.height() - this.font.lineHeight) / 2;
		this.drawRowLabel(graphics, row, setting.getName(), row.width() - 14 - valueWidth, textY, eased);
		graphics.drawString(this.font, valueText, row.x() + row.width() - 5 - valueWidth, textY,
				ModHudRenderer.withAlpha(accent, eased), false);
	}

	/**
	 * Item list row: name on the left, the summary on the right. While the row
	 * is being edited it turns into a text field with a blinking cursor.
	 */
	private void drawItemListRow(GuiGraphics graphics, SettingRow row, ItemListSetting setting, int accent,
			double eased) {
		int textY = row.y() + (row.height() - this.font.lineHeight) / 2;

		if (this.editingList == setting) {
			int fieldX = row.x() + 1;
			int fieldY = row.y() + 1;
			int fieldW = Math.max(1, row.width() - 2);
			int fieldH = row.height() - 2;
			graphics.fill(fieldX, fieldY, fieldX + fieldW, fieldY + fieldH, 0xFF15161A);
			graphics.renderOutline(fieldX, fieldY, fieldW, fieldH, ModHudRenderer.withAlpha(accent, eased));
			String shown = this.listEditBuffer.toString();

			while (shown.length() > 0 && this.font.width(shown) > fieldW - 10) {
				shown = shown.substring(1);
			}

			graphics.drawString(this.font, shown, fieldX + 4, textY, ModHudRenderer.withAlpha(TEXT, eased), false);

			if ((System.currentTimeMillis() / 500L) % 2L == 0L) {
				int caretX = Math.min(fieldX + 5 + this.font.width(shown), fieldX + fieldW - 4);
				graphics.fill(caretX, textY - 1, caretX + 1, textY + this.font.lineHeight,
						ModHudRenderer.withAlpha(accent, eased));
			}

			return;
		}

		String shown = ModHudRenderer.trimText(this.font, setting.displayValue(), Math.max(0, row.width() - 24));
		int valueWidth = this.font.width(shown);
		this.drawRowLabel(graphics, row, setting.getName(), row.width() - 14 - valueWidth, textY, eased);
		graphics.drawString(this.font, shown, row.x() + row.width() - 5 - valueWidth, textY,
				ModHudRenderer.withAlpha(accent, eased), false);
	}

	/** Starts editing an item list setting and fills the text field with its list. */
	private void startListEdit(ItemListSetting setting) {
		this.editingList = setting;
		this.listEditBuffer.setLength(0);
		this.listEditBuffer.append(setting.get());
	}

	/** Saves the typed item list and closes the text field. */
	private void commitListEdit() {
		if (this.editingList != null) {
			ItemListSetting setting = this.editingList;
			this.editingList = null;
			setting.set(this.listEditBuffer.toString());
			this.listEditBuffer.setLength(0);
		}
	}

	/** Closes the item list text field without saving. */
	private void cancelListEdit() {
		this.editingList = null;
		this.listEditBuffer.setLength(0);
	}

	/**
	 * Block list row without a block selection panel, and entity list row: name
	 * on the left, the summary on the right. While the row is being edited it
	 * turns into a text field with a blinking cursor, like the item list row.
	 */
	private void drawTextListRow(GuiGraphics graphics, SettingRow row, Setting<String> setting, int accent,
			double eased) {
		int textY = row.y() + (row.height() - this.font.lineHeight) / 2;

		if (this.editingTextList == setting) {
			int fieldX = row.x() + 1;
			int fieldY = row.y() + 1;
			int fieldW = Math.max(1, row.width() - 2);
			int fieldH = row.height() - 2;
			graphics.fill(fieldX, fieldY, fieldX + fieldW, fieldY + fieldH, 0xFF15161A);
			graphics.renderOutline(fieldX, fieldY, fieldW, fieldH, ModHudRenderer.withAlpha(accent, eased));
			String shown = this.textListBuffer.toString();

			while (shown.length() > 0 && this.font.width(shown) > fieldW - 10) {
				shown = shown.substring(1);
			}

			graphics.drawString(this.font, shown, fieldX + 4, textY, ModHudRenderer.withAlpha(TEXT, eased), false);

			if ((System.currentTimeMillis() / 500L) % 2L == 0L) {
				int caretX = Math.min(fieldX + 5 + this.font.width(shown), fieldX + fieldW - 4);
				graphics.fill(caretX, textY - 1, caretX + 1, textY + this.font.lineHeight,
						ModHudRenderer.withAlpha(accent, eased));
			}

			return;
		}

		String shown = ModHudRenderer.trimText(this.font, setting.displayValue(), Math.max(0, row.width() - 24));
		int valueWidth = this.font.width(shown);
		this.drawRowLabel(graphics, row, setting.getName(), row.width() - 14 - valueWidth, textY, eased);
		graphics.drawString(this.font, shown, row.x() + row.width() - 5 - valueWidth, textY,
				ModHudRenderer.withAlpha(accent, eased), false);
	}

	/** Starts editing a block or entity ID list and fills the text field with its text. */
	private void startTextListEdit(Setting<String> setting) {
		this.editingTextList = setting;
		this.textListBuffer.setLength(0);
		this.textListBuffer.append(setting.get());
	}

	/** Saves the typed block or entity ID list and closes the text field. */
	private void commitTextListEdit() {
		if (this.editingTextList != null) {
			Setting<String> setting = this.editingTextList;
			this.editingTextList = null;
			setting.set(this.textListBuffer.toString());
			this.textListBuffer.setLength(0);
		}
	}

	/** Closes the block or entity ID list text field without saving. */
	private void cancelTextListEdit() {
		this.editingTextList = null;
		this.textListBuffer.setLength(0);
	}

	/** Maximum text length of a block or entity ID list setting. */
	private static int textListMaxLength(Setting<String> setting) {
		return setting instanceof BlockListSetting ? BlockListSetting.MAX_LENGTH : EntityListSetting.MAX_LENGTH;
	}

	// ----- Block selection and custom block list rows. -----

	/** The custom block list setting of a mod, or null when it has none. */
	private static BlockListSetting findBlockList(ClientMod mod) {
		for (Setting<?> setting : mod.getSettings()) {
			if (setting instanceof BlockListSetting list) {
				return list;
			}
		}

		return null;
	}

	/** The block selection setting of a mod, or null when it has none. */
	private static BlockSelectionSetting findBlockSelection(ClientMod mod) {
		for (Setting<?> setting : mod.getSettings()) {
			if (setting instanceof BlockSelectionSetting selection) {
				return selection;
			}
		}

		return null;
	}

	/** Height of the open block selection panel below its row. */
	private static int selectionPanelHeight(BlockListSetting list) {
		int customCount = list == null ? 0 : list.getEntries().size();
		return BlockSelectionSetting.Filter.values().length * SELECT_ROW_H + SELECT_HEADER_H
				+ Math.max(1, customCount) * SELECT_ROW_H + ADD_ROW_H + SELECT_PAD;
	}

	private int filterRowY(SettingRow row, int index) {
		return row.y() + SETTING_ROW_H + index * SELECT_ROW_H;
	}

	private int customHeaderY(SettingRow row) {
		return row.y() + SETTING_ROW_H + BlockSelectionSetting.Filter.values().length * SELECT_ROW_H;
	}

	private int customRowY(SettingRow row, int index) {
		return this.customHeaderY(row) + SELECT_HEADER_H + index * SELECT_ROW_H;
	}

	private int addRowY(SettingRow row, int customCount) {
		return this.customRowY(row, Math.max(1, customCount));
	}

	/** True when the mouse is on the add field of the open block selection panel. */
	private boolean addFieldContains(SettingRow row, double mouseX, double mouseY) {
		BlockListSetting list = this.cardMod != null ? findBlockList(this.cardMod) : null;
		int customCount = list == null ? 0 : list.getEntries().size();
		int innerLeft = row.x() + 4;
		int innerRight = row.x() + row.width() - 4;
		int addY = this.addRowY(row, customCount);
		return mouseX >= innerLeft && mouseX < innerRight && mouseY >= addY && mouseY < addY + ADD_ROW_H;
	}

	/**
	 * Block selection row: name and summary on the left, an arrow on the right.
	 * A left click opens the expandable list below the row: one checkbox row
	 * per block filter, then the custom block list with a remove button per
	 * block and an add field for new block IDs.
	 */
	private void drawBlockSelectionRow(GuiGraphics graphics, int mouseX, int mouseY, ClientMod mod, SettingRow row,
			BlockSelectionSetting setting, int accent, double eased) {
		boolean expanded = this.expandedSelection == setting;
		String valueText = setting.displayValue();
		int arrowReserve = 9;
		int valueWidth = this.font.width(valueText);
		int textY = row.y() + (SETTING_ROW_H - this.font.lineHeight) / 2;
		this.drawRowLabel(graphics, row, setting.getName(), row.width() - 14 - valueWidth - arrowReserve, textY,
				eased);
		graphics.drawString(this.font, valueText, row.x() + row.width() - 5 - arrowReserve - valueWidth, textY,
				ModHudRenderer.withAlpha(accent, eased), false);
		int arrowX = row.x() + row.width() - 10;
		int arrowY = row.y() + SETTING_ROW_H / 2 - 1;
		int arrowColor = ModHudRenderer.withAlpha(expanded ? TEXT : MUTED, eased);

		if (expanded) {
			graphics.fill(arrowX + 2, arrowY, arrowX + 3, arrowY + 1, arrowColor);
			graphics.fill(arrowX + 1, arrowY + 1, arrowX + 4, arrowY + 2, arrowColor);
			graphics.fill(arrowX, arrowY + 2, arrowX + 5, arrowY + 3, arrowColor);
		} else {
			graphics.fill(arrowX, arrowY, arrowX + 5, arrowY + 1, arrowColor);
			graphics.fill(arrowX + 1, arrowY + 1, arrowX + 4, arrowY + 2, arrowColor);
			graphics.fill(arrowX + 2, arrowY + 2, arrowX + 3, arrowY + 3, arrowColor);
		}

		if (!expanded) {
			return;
		}

		graphics.fill(row.x() + 2, row.y() + SETTING_ROW_H, row.x() + row.width() - 2, row.y() + row.height() - 1,
				ModHudRenderer.withAlpha(0xFF1B1C21, eased));
		BlockListSetting list = findBlockList(mod);
		int innerLeft = row.x() + 4;
		int innerRight = row.x() + row.width() - 4;

		for (BlockSelectionSetting.Filter filter : BlockSelectionSetting.Filter.values()) {
			int filterY = this.filterRowY(row, filter.ordinal());
			boolean on = setting.isEnabled(filter);
			boolean hovered = mouseX >= innerLeft && mouseX < innerRight && mouseY >= filterY
					&& mouseY < filterY + SELECT_ROW_H;

			if (hovered) {
				graphics.fill(innerLeft, filterY, innerRight, filterY + SELECT_ROW_H,
						ModHudRenderer.withAlpha(ROW_HOVER, eased));
			}

			int box = 7;
			int boxX = innerLeft + 2;
			int boxY = filterY + (SELECT_ROW_H - box) / 2;

			if (on) {
				graphics.fill(boxX, boxY, boxX + box, boxY + box, ModHudRenderer.withAlpha(ENABLED, eased));
			} else {
				int border = ModHudRenderer.withAlpha(DIM, eased);
				graphics.fill(boxX, boxY, boxX + box, boxY + 1, border);
				graphics.fill(boxX, boxY + box - 1, boxX + box, boxY + box, border);
				graphics.fill(boxX, boxY, boxX + 1, boxY + box, border);
				graphics.fill(boxX + box - 1, boxY, boxX + box, boxY + box, border);
			}

			graphics.drawString(this.font, filter.label(), boxX + box + 3,
					filterY + (SELECT_ROW_H - this.font.lineHeight) / 2,
					ModHudRenderer.withAlpha(on ? TEXT_SOFT : MUTED, eased), false);
		}

		int headerY = this.customHeaderY(row);
		String header = "CUSTOM BLOCK LIST";
		graphics.drawString(this.font, header, innerLeft + 2, headerY + 1, ModHudRenderer.withAlpha(accent, eased),
				true);
		int lineX = innerLeft + 2 + this.font.width(header) + 4;

		if (lineX < innerRight) {
			graphics.fill(lineX, headerY + 5, innerRight, headerY + 6, ModHudRenderer.withAlpha(BORDER, eased));
		}

		List<String> custom = list == null ? List.of() : list.getEntries();

		if (custom.isEmpty()) {
			graphics.drawString(this.font, "No custom blocks", innerLeft + 4,
					this.customRowY(row, 0) + (SELECT_ROW_H - this.font.lineHeight) / 2,
					ModHudRenderer.withAlpha(DIM, eased), false);
		} else {
			for (int index = 0; index < custom.size(); index++) {
				String id = custom.get(index);
				int entryY = this.customRowY(row, index);
				boolean overRow = mouseX >= innerLeft && mouseX < innerRight && mouseY >= entryY
						&& mouseY < entryY + SELECT_ROW_H;
				boolean overRemove = overRow && mouseX >= innerRight - 16;

				if (overRow) {
					graphics.fill(innerLeft, entryY, innerRight, entryY + SELECT_ROW_H,
							ModHudRenderer.withAlpha(ROW_HOVER, eased));
				}

				int entryTextY = entryY + (SELECT_ROW_H - this.font.lineHeight) / 2;
				String shown = ModHudRenderer.trimText(this.font, id, Math.max(0, innerRight - innerLeft - 24));
				graphics.drawString(this.font, shown, innerLeft + 3, entryTextY,
						ModHudRenderer.withAlpha(TEXT_SOFT, eased), false);
				int removeWidth = this.font.width("x");
				graphics.drawString(this.font, "x", innerRight - 6 - removeWidth, entryTextY,
						ModHudRenderer.withAlpha(overRemove ? CONFLICT_TEXT : MUTED, eased), false);
			}
		}

		int addY = this.addRowY(row, custom.size());
		int fieldX = innerLeft;
		int fieldW = innerRight - innerLeft;
		int fieldH = ADD_ROW_H;
		int fieldTextY = addY + (fieldH - this.font.lineHeight) / 2;

		if (this.editingCustomBlocks == setting) {
			graphics.fill(fieldX, addY, fieldX + fieldW, addY + fieldH, 0xFF15161A);
			graphics.renderOutline(fieldX, addY, fieldW, fieldH, ModHudRenderer.withAlpha(accent, eased));
			String shown = this.customBlockBuffer.toString();

			while (shown.length() > 0 && this.font.width(shown) > fieldW - 10) {
				shown = shown.substring(1);
			}

			graphics.drawString(this.font, shown, fieldX + 4, fieldTextY, ModHudRenderer.withAlpha(TEXT, eased), false);

			if ((System.currentTimeMillis() / 500L) % 2L == 0L) {
				int caretX = Math.min(fieldX + 5 + this.font.width(shown), fieldX + fieldW - 4);
				graphics.fill(caretX, fieldTextY - 1, caretX + 1, fieldTextY + this.font.lineHeight,
						ModHudRenderer.withAlpha(accent, eased));
			}
		} else {
			boolean hovered = mouseX >= fieldX && mouseX < fieldX + fieldW && mouseY >= addY
					&& mouseY < addY + fieldH;
			graphics.fill(fieldX, addY, fieldX + fieldW, addY + fieldH,
					ModHudRenderer.withAlpha(0xFF24262C, eased));
			graphics.drawString(this.font, "+ Add block...", fieldX + 4, fieldTextY,
					ModHudRenderer.withAlpha(hovered ? accent : MUTED, eased), false);
		}
	}

	/**
	 * Custom block list row: name and count on the left, an arrow on the right.
	 * A left click opens the block selection list and starts the add field.
	 */
	private void drawBlockListRow(GuiGraphics graphics, ClientMod mod, SettingRow row, BlockListSetting setting,
			int accent, double eased) {
		BlockSelectionSetting selection = findBlockSelection(mod);
		boolean expanded = selection != null && this.expandedSelection == selection;
		String valueText = setting.displayValue();
		int arrowReserve = 9;
		int valueWidth = this.font.width(valueText);
		int textY = row.y() + (row.height() - this.font.lineHeight) / 2;
		this.drawRowLabel(graphics, row, setting.getName(), row.width() - 14 - valueWidth - arrowReserve, textY,
				eased);
		graphics.drawString(this.font, valueText, row.x() + row.width() - 5 - arrowReserve - valueWidth, textY,
				ModHudRenderer.withAlpha(accent, eased), false);
		int arrowX = row.x() + row.width() - 10;
		int arrowY = row.y() + row.height() / 2 - 1;
		int arrowColor = ModHudRenderer.withAlpha(expanded ? TEXT : MUTED, eased);
		graphics.fill(arrowX, arrowY, arrowX + 5, arrowY + 1, arrowColor);
		graphics.fill(arrowX + 1, arrowY + 1, arrowX + 4, arrowY + 2, arrowColor);
		graphics.fill(arrowX + 2, arrowY + 2, arrowX + 3, arrowY + 3, arrowColor);
	}

	/**
	 * Handles a click on the block selection row or its open panel: the header
	 * opens and closes the panel, the filter rows toggle their filter, the
	 * remove button of a custom block deletes it and the add row starts the
	 * block ID field.
	 */
	private void handleBlockSelectionClick(CardGeometry card, SettingRow row, BlockSelectionSetting setting,
			double mouseX, double mouseY, MouseButtonEvent event) {
		if (mouseY < row.y() + SETTING_ROW_H) {
			if (event.button() == 0) {
				this.expandedSelection = this.expandedSelection == setting ? null : setting;
				this.openDropdown = null;
				this.closeColorPicker();

				if (this.expandedSelection != setting) {
					this.cancelCustomBlockEdit();
				}
			} else if (event.button() == 2) {
				setting.reset();
			}

			return;
		}

		if (this.expandedSelection != setting) {
			return;
		}

		int innerLeft = row.x() + 4;
		int innerRight = row.x() + row.width() - 4;

		if (mouseX < innerLeft || mouseX >= innerRight) {
			return;
		}

		BlockListSetting list = findBlockList(card.mod());
		int customCount = list == null ? 0 : list.getEntries().size();
		int filterTop = row.y() + SETTING_ROW_H;
		int filterBottom = this.customHeaderY(row);

		if (mouseY >= filterTop && mouseY < filterBottom) {
			int index = (int) ((mouseY - filterTop) / SELECT_ROW_H);
			BlockSelectionSetting.Filter[] filters = BlockSelectionSetting.Filter.values();

			if (index >= 0 && index < filters.length && event.button() == 0) {
				setting.setEnabled(filters[index], !setting.isEnabled(filters[index]));
			}

			return;
		}

		int addY = this.addRowY(row, customCount);

		if (mouseY >= addY && mouseY < addY + ADD_ROW_H) {
			if (event.button() == 0 && this.editingCustomBlocks != setting) {
				this.editingCustomBlocks = setting;
				this.customBlockBuffer.setLength(0);
			}

			return;
		}

		int customTop = this.customRowY(row, 0);

		if (customCount > 0 && list != null && mouseY >= customTop && mouseY < addY) {
			int index = (int) ((mouseY - customTop) / SELECT_ROW_H);

			if (index >= 0 && index < customCount && event.button() == 0 && mouseX >= innerRight - 16) {
				list.removeEntry(list.getEntries().get(index));
			}
		}
	}

	/** Adds the typed custom block ID to the list and closes the add field. */
	private void commitCustomBlockEdit() {
		if (this.editingCustomBlocks == null) {
			return;
		}

		BlockSelectionSetting setting = this.editingCustomBlocks;
		String text = this.customBlockBuffer.toString();
		this.cancelCustomBlockEdit();

		if (text.trim().isEmpty()) {
			return;
		}

		BlockListSetting list = this.cardMod != null ? findBlockList(this.cardMod) : null;

		if (list == null) {
			return;
		}

		String id = BlockListSetting.normalizeId(text);

		if (id == null) {
			this.setCardNotice("Invalid block ID", WARN_TEXT);
			return;
		}

		Identifier identifier = Identifier.tryParse(id);
		Block block = identifier == null ? null : BuiltInRegistries.BLOCK.getValue(identifier);

		if (block == null) {
			this.setCardNotice("Unknown block: " + id, WARN_TEXT);
			return;
		}

		if (block.defaultBlockState().isAir()) {
			this.setCardNotice("Air is always hidden", WARN_TEXT);
			return;
		}

		if (list.contains(id)) {
			this.setCardNotice("Already listed: " + id, WARN_TEXT);
			return;
		}

		if (!list.addEntry(id)) {
			this.setCardNotice("Custom block list is full", WARN_TEXT);
			return;
		}

		if (!setting.isEnabled(BlockSelectionSetting.Filter.CUSTOM)) {
			setting.setEnabled(BlockSelectionSetting.Filter.CUSTOM, true);
		}

		this.setCardNotice("Added " + id, ENABLED);
	}

	/** Closes the custom block add field without saving. */
	private void cancelCustomBlockEdit() {
		this.editingCustomBlocks = null;
		this.customBlockBuffer.setLength(0);
	}

	/**
	 * Checkbox row: the box on the right is filled when the setting is on.
	 */
	private void drawCheckboxRow(GuiGraphics graphics, SettingRow row, BooleanSetting setting, double eased) {
		boolean on = setting.get();
		int boxSize = 9;
		int boxX = row.x() + row.width() - 5 - boxSize;
		int boxY = row.y() + (row.height() - boxSize) / 2;

		if (on) {
			graphics.fill(boxX, boxY, boxX + boxSize, boxY + boxSize,
					ModHudRenderer.withAlpha(ENABLED, eased));
		} else {
			// Hollow box: outline only, so the row background shows through on hover too.
			int border = ModHudRenderer.withAlpha(DIM, eased);
			graphics.fill(boxX, boxY, boxX + boxSize, boxY + 1, border);
			graphics.fill(boxX, boxY + boxSize - 1, boxX + boxSize, boxY + boxSize, border);
			graphics.fill(boxX, boxY, boxX + 1, boxY + boxSize, border);
			graphics.fill(boxX + boxSize - 1, boxY, boxX + boxSize, boxY + boxSize, border);
		}

		int textY = row.y() + (row.height() - this.font.lineHeight) / 2;
		this.drawRowLabel(graphics, row, setting.getName(), row.width() - 14 - boxSize, textY, eased);
	}

	/**
	 * Slider row: name and value on top, the track below with the thumb at the value.
	 */
	private void drawSliderRow(GuiGraphics graphics, SettingRow row, NumberSetting setting, int accent, double eased) {
		String valueText = setting.displayValue();
		int valueWidth = this.font.width(valueText);
		int textY = row.y() + 3;
		this.drawRowLabel(graphics, row, setting.getName(), row.width() - 14 - valueWidth, textY, eased);
		graphics.drawString(this.font, valueText, row.x() + row.width() - 5 - valueWidth, textY,
				ModHudRenderer.withAlpha(accent, eased), false);

		int trackLeft = row.x() + 5;
		int trackRight = row.x() + row.width() - 5;
		int trackWidth = Math.max(1, trackRight - trackLeft);
		int trackY = row.y() + row.height() - 6;
		graphics.fill(trackLeft, trackY, trackRight, trackY + 3, ModHudRenderer.withAlpha(SLIDER_TRACK, eased));
		double span = setting.getMax() - setting.getMin();
		double fraction = span <= 0.0 ? 0.0 : ModHudRenderer.clamp((setting.get() - setting.getMin()) / span, 0.0, 1.0);
		int fillRight = trackLeft + (int) Math.round(trackWidth * fraction);
		graphics.fill(trackLeft, trackY, fillRight, trackY + 3, ModHudRenderer.withAlpha(accent, eased));
		int thumbLeft = Math.max(trackLeft, Math.min(trackRight - 2, fillRight - 1));
		graphics.fill(thumbLeft, trackY - 1, thumbLeft + 2, trackY + 4, ModHudRenderer.withAlpha(TEXT, eased));
	}

	/**
	 * Dropdown row: name on the left, the current option and a small arrow on the right.
	 */
	private void drawDropdownRow(GuiGraphics graphics, SettingRow row, ModeSetting setting, int accent, double eased) {
		String valueText = setting.displayValue();
		int arrowReserve = 7;
		int valueWidth = this.font.width(valueText);
		int textY = row.y() + (row.height() - this.font.lineHeight) / 2;
		this.drawRowLabel(graphics, row, setting.getName(), row.width() - 14 - valueWidth - arrowReserve, textY,
				eased);
		graphics.drawString(this.font, valueText, row.x() + row.width() - 5 - arrowReserve - valueWidth, textY,
				ModHudRenderer.withAlpha(accent, eased), false);

		// Small arrow that points down, brighter while the list is open.
		int arrowX = row.x() + row.width() - 10;
		int arrowY = row.y() + row.height() / 2 - 1;
		int arrowColor = ModHudRenderer.withAlpha(this.openDropdown == setting ? TEXT : MUTED, eased);
		graphics.fill(arrowX, arrowY, arrowX + 5, arrowY + 1, arrowColor);
		graphics.fill(arrowX + 1, arrowY + 1, arrowX + 4, arrowY + 2, arrowColor);
		graphics.fill(arrowX + 2, arrowY + 2, arrowX + 3, arrowY + 3, arrowColor);
	}

	/**
	 * Color row: name on the left, hex code and a color swatch on the right. A
	 * left click on the row opens the color picker of the setting.
	 */
	private void drawColorRow(GuiGraphics graphics, SettingRow row, ColorSetting setting, int accent, double eased) {
		String valueText = setting.displayValue();
		int valueWidth = this.font.width(valueText);
		int swatch = 9;
		int swatchX = row.x() + row.width() - 5 - swatch;
		int swatchY = row.y() + (row.height() - swatch) / 2;
		int textY = row.y() + (row.height() - this.font.lineHeight) / 2;
		boolean pickerOpen = this.openPicker == setting;
		this.drawRowLabel(graphics, row, setting.getName(), row.width() - 14 - valueWidth - swatch - 6, textY,
				eased);
		graphics.drawString(this.font, valueText, swatchX - 4 - valueWidth, textY,
				ModHudRenderer.withAlpha(pickerOpen ? TEXT : accent, eased), false);
		int border = ModHudRenderer.withAlpha(pickerOpen ? TEXT : BORDER, eased);
		graphics.fill(swatchX - 1, swatchY - 1, swatchX + swatch + 1, swatchY + swatch + 1, border);
		graphics.fill(swatchX, swatchY, swatchX + swatch, swatchY + swatch,
				ModHudRenderer.withAlpha(0xFF000000 | setting.getRgb(), eased));
	}

	/** Places the color picker below its row, or above it when there is no room. */
	private PickerGeometry buildPicker(ColorSetting setting, SettingRow row, int guiWidth, int guiHeight) {
		int pickerHeight = PickerGeometry.HEIGHT;
		int x = (int) ModHudRenderer.clamp(row.x() + row.width() - PickerGeometry.WIDTH, ModHudRenderer.MARGIN,
				Math.max(ModHudRenderer.MARGIN, guiWidth - ModHudRenderer.MARGIN - PickerGeometry.WIDTH));
		int y = row.y() + row.height() + 1;

		if (y + pickerHeight > guiHeight - 2) {
			y = row.y() - pickerHeight - 1;
		}

		y = (int) ModHudRenderer.clamp(y, 2, Math.max(2, guiHeight - 2 - pickerHeight));
		return new PickerGeometry(setting, x, y);
	}

	/**
	 * Draws the open color picker: hex code and preview, a saturation/value
	 * square, a hue bar and the preset palette. The cursor and the preview show
	 * the current value of the setting, so a drag changes the color at once.
	 */
	private void drawPicker(GuiGraphics graphics, int mouseX, int mouseY) {
		PickerGeometry picker = this.pickerGeometry;
		int x = picker.x();
		int y = picker.y();
		int width = PickerGeometry.WIDTH;
		int height = PickerGeometry.HEIGHT;
		int accent = this.cardMod != null ? ModHudRenderer.categoryColor(this.cardMod.getCategory()) : ACCENT;
		ModHudRenderer.fillRounded(graphics, x + 1, y + 2, width, height, SHADOW);
		ModHudRenderer.fillRounded(graphics, x, y, width, height, PANEL_BG);
		graphics.renderOutline(x, y, width, height, BORDER);
		graphics.fill(x + 2, y, x + width - 2, y + 1, accent);

		// Header: hex code and a preview of the current color.
		int rgb = picker.setting().getRgb();
		graphics.drawString(this.font, picker.setting().displayValue(), x + 6, y + 4, TEXT, false);
		int previewX = x + width - 6 - 10;
		graphics.fill(previewX - 1, y + 3, previewX + 11, y + 15, BORDER);
		graphics.fill(previewX, y + 4, previewX + 10, y + 14, 0xFF000000 | rgb);

		// Saturation (left to right) and value (top to bottom) square.
		int svX = picker.svX();
		int svY = picker.svY();
		int svSize = 84;

		for (int column = 0; column < svSize; column++) {
			float saturation = column / (float) (svSize - 1);
			graphics.fill(svX + column, svY, svX + column + 1, svY + svSize,
					0xFF000000 | hsvToRgb(this.pickerHue, saturation, 1.0F));
		}

		graphics.fillGradient(svX, svY, svX + svSize, svY + svSize, 0x00000000, 0xFF000000);
		int cursorX = svX + Math.round(this.pickerSaturation * (svSize - 1));
		int cursorY = svY + Math.round((1.0F - this.pickerValue) * (svSize - 1));
		graphics.renderOutline(cursorX - 2, cursorY - 2, 5, 5, 0xFF000000);
		graphics.renderOutline(cursorX - 1, cursorY - 1, 3, 3, 0xFFFFFFFF);

		// Hue bar, top (red) to bottom (red again through green and blue).
		int hueX = picker.hueX();
		int hueY = picker.hueY();

		for (int row = 0; row < svSize; row++) {
			graphics.fill(hueX, hueY + row, hueX + 10, hueY + row + 1,
					0xFF000000 | hsvToRgb(row / (float) svSize, 1.0F, 1.0F));
		}

		int markerY = hueY + Math.round(this.pickerHue * (svSize - 1));
		graphics.fill(hueX - 1, markerY - 1, hueX + 11, markerY + 2, 0xFF000000);
		graphics.fill(hueX - 1, markerY, hueX + 11, markerY + 1, 0xFFFFFFFF);

		// Preset palette.
		int hovered = picker.swatchAt(mouseX, mouseY);

		for (int index = 0; index < ColorSetting.PRESETS.length; index++) {
			int column = index % 8;
			int row = index / 8;
			int swatchX = picker.paletteX() + column * 10;
			int swatchY = picker.paletteY() + row * 10;
			int preset = ColorSetting.PRESETS[index];
			graphics.fill(swatchX, swatchY, swatchX + 8, swatchY + 8, 0xFF000000 | preset);

			if (preset == rgb) {
				graphics.renderOutline(swatchX - 1, swatchY - 1, 10, 10, accent);
			} else if (index == hovered) {
				graphics.renderOutline(swatchX - 1, swatchY - 1, 10, 10, TEXT);
			}
		}
	}

	private void openColorPicker(ColorSetting setting) {
		this.openPicker = setting;
		this.pickerGeometry = null;
		this.dragPicker = null;
		this.pickerDragArea = 0;
		this.readPickerHsv(setting);
	}

	private void closeColorPicker() {
		this.openPicker = null;
		this.pickerGeometry = null;
		this.dragPicker = null;
		this.pickerDragArea = 0;
	}

	/** Updates the setting while the mouse is on the saturation/value square or the hue bar. */
	private void applyPickerDrag(double mouseX, double mouseY) {
		PickerGeometry picker = this.pickerGeometry;

		if (picker == null || this.dragPicker == null) {
			return;
		}

		if (this.pickerDragArea == 1) {
			this.pickerSaturation = (float) ModHudRenderer.clamp((mouseX - picker.svX()) / 83.0, 0.0, 1.0);
			this.pickerValue = 1.0F - (float) ModHudRenderer.clamp((mouseY - picker.svY()) / 83.0, 0.0, 1.0);
		} else if (this.pickerDragArea == 2) {
			this.pickerHue = (float) ModHudRenderer.clamp((mouseY - picker.hueY()) / 83.0, 0.0, 1.0);
		} else {
			return;
		}

		this.dragPicker.setRgb(hsvToRgb(this.pickerHue, this.pickerSaturation, this.pickerValue));
	}

	/** Reads the hue, saturation and value of the setting into the picker state. */
	private void readPickerHsv(ColorSetting setting) {
		int rgb = setting.getRgb();
		float r = ((rgb >> 16) & 0xFF) / 255.0F;
		float g = ((rgb >> 8) & 0xFF) / 255.0F;
		float b = (rgb & 0xFF) / 255.0F;
		float max = Math.max(r, Math.max(g, b));
		float min = Math.min(r, Math.min(g, b));
		float delta = max - min;
		this.pickerValue = max;
		this.pickerSaturation = max <= 0.0F ? 0.0F : delta / max;
		float hue = 0.0F;

		if (delta > 0.0F) {
			if (max == r) {
				hue = ((g - b) / delta) / 6.0F;
			} else if (max == g) {
				hue = (2.0F + (b - r) / delta) / 6.0F;
			} else {
				hue = (4.0F + (r - g) / delta) / 6.0F;
			}
		}

		this.pickerHue = hue - (float) Math.floor(hue);
	}

	/** Converts hue (0..1), saturation (0..1) and value (0..1) to 0xRRGGBB. */
	private static int hsvToRgb(float hue, float saturation, float value) {
		float h = (hue - (float) Math.floor(hue)) * 6.0F;
		int sector = (int) h;
		float f = h - sector;
		float p = value * (1.0F - saturation);
		float q = value * (1.0F - saturation * f);
		float t = value * (1.0F - saturation * (1.0F - f));
		float r;
		float g;
		float b;

		switch (sector) {
			case 0 -> {
				r = value;
				g = t;
				b = p;
			}
			case 1 -> {
				r = q;
				g = value;
				b = p;
			}
			case 2 -> {
				r = p;
				g = value;
				b = t;
			}
			case 3 -> {
				r = p;
				g = q;
				b = value;
			}
			case 4 -> {
				r = t;
				g = p;
				b = value;
			}
			default -> {
				r = value;
				g = p;
				b = q;
			}
		}

		int red = Math.min(255, Math.round(r * 255.0F));
		int green = Math.min(255, Math.round(g * 255.0F));
		int blue = Math.min(255, Math.round(b * 255.0F));
		return (red << 16) | (green << 8) | blue;
	}

	/**
	 * Finds the row of a setting in the card, or null when it is not there.
	 */
	private static SettingRow findSettingRow(CardGeometry card, Setting<?> setting) {
		for (SettingRow row : card.rows()) {
			if (!row.isHeader() && row.setting() == setting) {
				return row;
			}
		}

		return null;
	}

	/**
	 * Places the open dropdown list below its row, or above it when there is no room.
	 */
	private DropdownGeometry buildDropdown(ModeSetting setting, SettingRow row, int guiWidth, int guiHeight) {
		List<String> options = setting.getModes();
		int itemHeight = 12;
		int listWidth = row.width();

		for (String option : options) {
			listWidth = Math.max(listWidth, this.font.width(option) + 12);
		}

		listWidth = Math.min(listWidth, Math.max(40, guiWidth - ModHudRenderer.MARGIN * 2));
		int x = (int) ModHudRenderer.clamp(row.x(), ModHudRenderer.MARGIN,
				Math.max(ModHudRenderer.MARGIN, guiWidth - ModHudRenderer.MARGIN - listWidth));
		int listHeight = options.size() * itemHeight;
		int y = row.y() + row.height() + 1;

		if (y + listHeight > guiHeight - 2) {
			y = row.y() - listHeight - 1;
		}

		y = (int) ModHudRenderer.clamp(y, 2, Math.max(2, guiHeight - 2 - listHeight));
		return new DropdownGeometry(setting, x, y, listWidth, itemHeight, options);
	}

	private void drawDropdown(GuiGraphics graphics, int mouseX, int mouseY, DropdownGeometry dropdown) {
		int x = dropdown.x();
		int y = dropdown.y();
		int width = dropdown.width();
		int height = dropdown.height();
		int accent = this.cardMod != null ? ModHudRenderer.categoryColor(this.cardMod.getCategory()) : ACCENT;
		ModHudRenderer.fillRounded(graphics, x + 1, y + 2, width, height, SHADOW);
		ModHudRenderer.fillRounded(graphics, x, y, width, height, PANEL_BG);
		graphics.renderOutline(x, y, width, height, BORDER);
		int hovered = dropdown.optionAt(mouseX, mouseY);

		for (int index = 0; index < dropdown.options().size(); index++) {
			String option = dropdown.options().get(index);
			int optionY = y + index * dropdown.itemHeight();
			boolean selected = option.equals(dropdown.setting().get());

			if (index == hovered) {
				graphics.fill(x + 1, optionY, x + width - 1, optionY + dropdown.itemHeight(), ROW_HOVER);
			}

			if (selected) {
				graphics.fill(x + 2, optionY + 2, x + 4, optionY + dropdown.itemHeight() - 2, accent);
			}

			int textY = optionY + (dropdown.itemHeight() - this.font.lineHeight) / 2;
			graphics.drawString(this.font, ModHudRenderer.trimText(this.font, option, width - 10), x + 6, textY,
					selected ? accent : TEXT, false);
		}
	}

	private static String cardHint(ClientMod mod) {
		String settingsHint;

		if (mod.getSettings().isEmpty()) {
			settingsHint = "Right-click the mod to turn it on or off.";
		} else {
			boolean hasAdjustable = false;
			boolean hasList = false;

			for (Setting<?> setting : mod.getSettings()) {
				if (setting instanceof ItemListSetting || setting instanceof BlockSelectionSetting
						|| setting instanceof BlockListSetting || setting instanceof EntityListSetting) {
					hasList = true;
					hasAdjustable = true;
				} else if (!(setting instanceof BooleanSetting)) {
					hasAdjustable = true;
				}
			}

			settingsHint = hasList
					? "LMB: toggle, set, pick or edit  |  RMB: - (Shift: x5)\nMMB: reset  |  Drag a slider  |  List: Enter saves"
					: hasAdjustable
							? "LMB: toggle, set or pick  |  RMB: - (Shift: x5)\nMMB: reset  |  Drag a slider"
							: "Left-click a setting to toggle it.";
		}

		return "Key: LMB assign, RMB clear, MMB default\n" + settingsHint;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		// A key bind field in the settings card takes every key but Esc, which cancels.
		if (this.tab == Tab.MODS && this.listeningKeybind != null) {
			if (event.isEscape()) {
				this.listeningKeybind = null;
			} else {
				InputConstants.Key key = Keybind.normalize(InputConstants.getKey(event));

				if (key != null && !Keybind.isUnbound(key)) {
					this.assignKey(this.listeningKeybind, key);
					this.listeningKeybind = null;
				}
			}

			return true;
		}

		// An item list text field takes the editing keys; other keys work as usual.
		if (this.tab == Tab.MODS && this.editingList != null) {
			if (event.isEscape()) {
				this.cancelListEdit();
				return true;
			}

			if (event.key() == InputConstants.KEY_RETURN) {
				this.commitListEdit();
				return true;
			}

			if (event.key() == InputConstants.KEY_BACKSPACE) {
				if (event.hasControlDown()) {
					this.listEditBuffer.setLength(0);
				} else if (this.listEditBuffer.length() > 0) {
					this.listEditBuffer.setLength(this.listEditBuffer.length() - 1);
				}

				return true;
			}
		}

		// A block or entity ID list text field takes the editing keys; other keys work as usual.
		if (this.tab == Tab.MODS && this.editingTextList != null) {
			if (event.isEscape()) {
				this.cancelTextListEdit();
				return true;
			}

			if (event.key() == InputConstants.KEY_RETURN) {
				this.commitTextListEdit();
				return true;
			}

			if (event.key() == InputConstants.KEY_BACKSPACE) {
				if (event.hasControlDown()) {
					this.textListBuffer.setLength(0);
				} else if (this.textListBuffer.length() > 0) {
					this.textListBuffer.setLength(this.textListBuffer.length() - 1);
				}

				return true;
			}
		}

		// The custom block add field takes the editing keys; other keys work as usual.
		if (this.tab == Tab.MODS && this.editingCustomBlocks != null) {
			if (event.isEscape()) {
				this.cancelCustomBlockEdit();
				return true;
			}

			if (event.key() == InputConstants.KEY_RETURN) {
				this.commitCustomBlockEdit();
				return true;
			}

			if (event.key() == InputConstants.KEY_BACKSPACE) {
				if (event.hasControlDown()) {
					this.customBlockBuffer.setLength(0);
				} else if (this.customBlockBuffer.length() > 0) {
					this.customBlockBuffer.setLength(this.customBlockBuffer.length() - 1);
				}

				return true;
			}
		}

		if (this.tab == Tab.KEYBINDS) {
			if (this.keybindPanel.keyPressed(event)) {
				return true;
			}
		} else if (this.tab == Tab.CLIENT) {
			if (this.conflictPanel.keyPressed(event)) {
				return true;
			}
		} else if (this.tab == Tab.MODS && this.openPicker != null && event.key() == InputConstants.KEY_ESCAPE) {
			// Esc closes an open color picker first, then an open dropdown, then the screen.
			this.closeColorPicker();
			return true;
		} else if (this.tab == Tab.MODS && this.openDropdown != null && event.key() == InputConstants.KEY_ESCAPE) {
			// Esc closes an open dropdown list first, then the screen.
			this.openDropdown = null;
			this.dropdownGeometry = null;
			return true;
		}

		// Typing into a text field or the Keybinds search must never close the screen,
		// even when the typed letter is the ClickGUI key.
		boolean capturingText = (this.tab == Tab.MODS && (this.editingList != null || this.editingTextList != null
				|| this.editingCustomBlocks != null))
				|| (this.tab == Tab.KEYBINDS && this.keybindPanel.isCapturingInput());

		if (!capturingText && this.toggleKey.matches(event)) {
			this.onClose();
			return true;
		}

		return super.keyPressed(event);
	}

	@Override
	public boolean charTyped(CharacterEvent event) {
		if (this.tab == Tab.MODS && this.editingCustomBlocks != null) {
			if (event.isAllowedChatCharacter() && this.customBlockBuffer.length() < BlockListSetting.MAX_LENGTH) {
				this.customBlockBuffer.append(event.codepointAsString());
			}

			return true;
		}

		if (this.tab == Tab.MODS && this.editingList != null) {
			if (event.isAllowedChatCharacter() && this.listEditBuffer.length() < ItemListSetting.MAX_LENGTH) {
				this.listEditBuffer.append(event.codepointAsString());
			}

			return true;
		}

		if (this.tab == Tab.MODS && this.editingTextList != null) {
			if (event.isAllowedChatCharacter()
					&& this.textListBuffer.length() < textListMaxLength(this.editingTextList)) {
				this.textListBuffer.append(event.codepointAsString());
			}

			return true;
		}

		if (this.tab == Tab.KEYBINDS && this.keybindPanel.charTyped(event)) {
			return true;
		}

		return super.charTyped(event);
	}

	@Override
	public void onClose() {
		this.commitListEdit();
		this.commitTextListEdit();
		this.commitCustomBlockEdit();
		this.listeningKeybind = null;

		if (this.dragPanelCategory != null) {
			if (this.dragPanelMoved) {
				this.modManager.saveConfig();
			}

			this.resetPanelDrag();
		}

		if (this.dragGearHud) {
			if (this.dragGearHudMoved) {
				this.modManager.saveConfig();
			}

			this.resetGearHudDrag();
		}

		super.onClose();
	}

	private ModHudRenderer.PanelBox panelBox(ModCategory category) {
		for (ModHudRenderer.PanelBox panel : this.panelBoxes) {
			if (panel.category() == category) {
				return panel;
			}
		}

		return null;
	}

	private ModHudRenderer.HeaderBox headerBox(ModCategory category) {
		for (ModHudRenderer.HeaderBox header : this.headers) {
			if (header.category() == category) {
				return header;
			}
		}

		return null;
	}

	private void toggleCategoryCollapsed(ModCategory category) {
		PanelLayout panelLayout = this.modManager.getPanelLayout();
		panelLayout.setCollapsed(category, !panelLayout.isCollapsed(category));
		this.modManager.saveConfig();
	}

	private void drawGearHudPreviewFrame(GuiGraphics graphics, ArmorDurabilityMod.Bounds bounds, int guiWidth,
			int guiHeight) {
		int left = Math.max(0, bounds.x() - 1);
		int top = Math.max(0, bounds.y() - 1);
		int right = Math.min(guiWidth, bounds.x() + bounds.width() + 1);
		int bottom = Math.min(guiHeight, bounds.y() + bounds.height() + 1);
		graphics.fill(left, top, right, top + 1, ACCENT);
		graphics.fill(left, bottom - 1, right, bottom, ACCENT);
		graphics.fill(left, top, left + 1, bottom, ACCENT);
		graphics.fill(right - 1, top, right, bottom, ACCENT);
		graphics.drawString(this.font, GEAR_HUD_HINT, this.gearHudHintX(bounds, guiWidth),
				this.gearHudHintY(bounds, guiHeight), ACCENT, true);
	}

	private int gearHudHintX(ArmorDurabilityMod.Bounds bounds, int guiWidth) {
		return Math.max(0, Math.min(bounds.x(), guiWidth - this.font.width(GEAR_HUD_HINT)));
	}

	private int gearHudHintY(ArmorDurabilityMod.Bounds bounds, int guiHeight) {
		return bounds.y() >= 11
				? bounds.y() - 10
				: Math.min(guiHeight - 10, bounds.y() + bounds.height() + 2);
	}

	private boolean hitGearHudHandle(double mouseX, double mouseY) {
		ArmorDurabilityMod.Bounds bounds = this.gearHudBounds;

		if (bounds == null) {
			return false;
		}

		int hintX = this.gearHudHintX(bounds, this.width);
		int hintY = this.gearHudHintY(bounds, this.height);
		int hintRight = hintX + this.font.width(GEAR_HUD_HINT);

		if (mouseX >= hintX - 2 && mouseX < hintRight + 2
				&& mouseY >= hintY - 1 && mouseY < hintY + this.font.lineHeight + 1) {
			return true;
		}

		if (!bounds.contains(mouseX, mouseY)) {
			return false;
		}

		return mouseX < bounds.x() + GEAR_HUD_EDGE_GRAB
				|| mouseX >= bounds.x() + bounds.width() - GEAR_HUD_EDGE_GRAB
				|| mouseY < bounds.y() + GEAR_HUD_EDGE_GRAB
				|| mouseY >= bounds.y() + bounds.height() - GEAR_HUD_EDGE_GRAB;
	}

	private void resetGearHudDrag() {
		this.dragGearHud = false;
		this.dragGearHudMoved = false;
	}

	private void resetPanelDrag() {
		this.dragPanelCategory = null;
		this.dragPanelMoved = false;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		double mouseX = event.x();
		double mouseY = event.y();

		// Tabs in the top bar.
		for (TabBox box : this.tabBoxes) {
			if (box.contains(mouseX, mouseY)) {
				if (event.button() == 0) {
					// Clicking any tab leaves listening mode, also on the active tab.
					this.listeningKeybind = null;
					this.keybindPanel.resetInteraction();
					this.conflictPanel.resetInteraction();
					this.setTab(box.tab());
				}

				return true;
			}
		}

		if (this.tab == Tab.KEYBINDS) {
			return this.keybindPanel.mouseClicked(event) || super.mouseClicked(event, doubleClick);
		}

		if (this.tab == Tab.ACTIVE) {
			return this.activePanel.mouseClicked(event) || super.mouseClicked(event, doubleClick);
		}

		if (this.tab == Tab.CLIENT) {
			return this.conflictPanel.mouseClicked(event) || super.mouseClicked(event, doubleClick);
		}

		// While listening for a key, any mouse button is assigned and the click does
		// not reach anything else.
		if (this.listeningKeybind != null) {
			int button = event.button();

			if (button >= 0 && button <= Keybind.MAX_MOUSE_BUTTON) {
				this.assignKey(this.listeningKeybind, InputConstants.Type.MOUSE.getOrCreate(button));
			}

			this.listeningKeybind = null;
			return true;
		}

		// An active item list text field keeps its text while the click stays on the
		// field; a click anywhere else saves the list first.
		if (this.editingList != null) {
			SettingRow editRow = this.cardGeometry != null ? findSettingRow(this.cardGeometry, this.editingList) : null;
			boolean onField = editRow != null && editRow.contains(mouseX, mouseY)
					&& editRow.y() + editRow.height() > this.cardGeometry.y()
					&& editRow.y() < this.cardGeometry.y() + this.cardGeometry.height();

			if (onField) {
				return true;
			}

			this.commitListEdit();
		}

		// An active block or entity ID list text field keeps its text while the
		// click stays on the field; a click anywhere else saves the list first.
		if (this.editingTextList != null) {
			SettingRow editRow = this.cardGeometry != null
					? findSettingRow(this.cardGeometry, this.editingTextList) : null;
			boolean onField = editRow != null && editRow.contains(mouseX, mouseY)
					&& editRow.y() + editRow.height() > this.cardGeometry.y()
					&& editRow.y() < this.cardGeometry.y() + this.cardGeometry.height();

			if (onField) {
				return true;
			}

			this.commitTextListEdit();
		}

		// The custom block add field keeps its text while the click stays on the
		// field; a click anywhere else tries to add the typed block first.
		if (this.editingCustomBlocks != null) {
			SettingRow addRow = this.cardGeometry != null
					? findSettingRow(this.cardGeometry, this.editingCustomBlocks) : null;
			boolean onField = addRow != null && this.addFieldContains(addRow, mouseX, mouseY)
					&& addRow.y() + addRow.height() > this.cardGeometry.y()
					&& addRow.y() < this.cardGeometry.y() + this.cardGeometry.height();

			if (!onField) {
				this.commitCustomBlockEdit();
			}
		}

		// An open dropdown list sits on top of everything. Any click picks an option or
		// closes the list, and never reaches what is under it.
		if (this.dropdownGeometry != null) {
			int option = this.dropdownGeometry.optionAt(mouseX, mouseY);

			if (option >= 0) {
				this.dropdownGeometry.setting().set(this.dropdownGeometry.options().get(option));
			}

			this.openDropdown = null;
			this.dropdownGeometry = null;
			return true;
		}

		// An open color picker sits on top of everything. A click outside closes it;
		// a click inside changes the color and never reaches what is under it.
		if (this.pickerGeometry != null) {
			PickerGeometry picker = this.pickerGeometry;

			if (picker.contains(mouseX, mouseY)) {
				if (event.button() == 0) {
					int swatch = picker.swatchAt(mouseX, mouseY);

					if (swatch >= 0) {
						picker.setting().setRgb(ColorSetting.PRESETS[swatch]);
						this.readPickerHsv(picker.setting());
					} else if (picker.inSv(mouseX, mouseY)) {
						this.dragPicker = picker.setting();
						this.pickerDragArea = 1;
						this.applyPickerDrag(mouseX, mouseY);
					} else if (picker.inHue(mouseX, mouseY)) {
						this.dragPicker = picker.setting();
						this.pickerDragArea = 2;
						this.applyPickerDrag(mouseX, mouseY);
					}
				}
			} else {
				this.closeColorPicker();
			}

			return true;
		}

		// GearHUD preview: drag from its hint or accent border. Clicks inside the
		// preview pass through to the mod panels and settings card below.
		if (this.hitGearHudHandle(mouseX, mouseY)) {
			if (event.button() == 0) {
				this.dragGearHud = true;
				this.dragGearHudGrabX = (int) Math.round(mouseX - this.gearHudBounds.x());
				this.dragGearHudGrabY = (int) Math.round(mouseY - this.gearHudBounds.y());
				this.dragGearHudStartX = mouseX;
				this.dragGearHudStartY = mouseY;
				this.dragGearHudMoved = false;
			}

			return true;
		}

		// Settings card first, because it can overlap the mod panels.
		CardGeometry card = this.cardGeometry;

		if (this.selectedMod != null && card != null && card.mod() == this.selectedMod
				&& mouseX >= card.x() && mouseX < card.x() + card.width()
				&& mouseY >= card.y() && mouseY < card.y() + card.height()) {
			for (SettingRow row : card.rows()) {
				if (row.contains(mouseX, mouseY)
						&& row.y() + row.height() > card.y() && row.y() < card.y() + card.height()) {
					if (row.isHeader() || row.isNote()) {
						return true;
					}

					if (row.isKeybindField()) {
						Keybind keybind = row.keybind();

						if (event.button() == 0) {
							this.listeningKeybind = keybind;
							this.openDropdown = null;
						} else if (event.button() == 1) {
							this.modManager.getKeybinds().clearKey(keybind.getMod());
						} else if (event.button() == 2) {
							this.modManager.getKeybinds().resetKey(keybind.getMod());
						}

						return true;
					}

					Setting<?> setting = row.setting();

					if (setting instanceof BlockSelectionSetting selectionSetting) {
						this.handleBlockSelectionClick(card, row, selectionSetting, mouseX, mouseY, event);
						return true;
					}

					if (setting instanceof BlockListSetting blockListSetting) {
						if (event.button() == 0) {
							BlockSelectionSetting selection = findBlockSelection(card.mod());
							this.openDropdown = null;
							this.closeColorPicker();

							if (selection != null) {
								this.expandedSelection = selection;
								this.editingCustomBlocks = selection;
								this.customBlockBuffer.setLength(0);
							} else {
								this.startTextListEdit(blockListSetting);
							}
						} else if (event.button() == 2) {
							blockListSetting.reset();
						}

						return true;
					}

					if (setting instanceof EntityListSetting entityListSetting) {
						if (event.button() == 0) {
							this.openDropdown = null;
							this.closeColorPicker();
							this.startTextListEdit(entityListSetting);
						} else if (event.button() == 2) {
							entityListSetting.reset();
						}

						return true;
					}

					if (event.button() == 0) {
						if (setting instanceof NumberSetting numberSetting) {
							// Sliders only take clicks on their track, so a click on the
							// name or the value does not move the slider.
							if (mouseY >= row.y() + row.height() - 8) {
								this.dragSetting = numberSetting;
								this.dragRow = row;
								this.setSliderValue(numberSetting, row, mouseX);
							}
						} else if (setting instanceof ModeSetting modeSetting) {
							this.closeColorPicker();
							this.openDropdown = this.openDropdown == modeSetting ? null : modeSetting;
						} else if (setting instanceof ColorSetting colorSetting) {
							this.openDropdown = null;

							if (this.openPicker == colorSetting) {
								this.closeColorPicker();
							} else {
								this.openColorPicker(colorSetting);
							}
						} else if (setting instanceof ItemListSetting listSetting) {
							this.openDropdown = null;
							this.closeColorPicker();
							this.startListEdit(listSetting);
						} else {
							setting.adjust(1, event.hasShiftDown());
						}
					} else if (event.button() == 1) {
						setting.adjust(-1, event.hasShiftDown());

						if (setting instanceof ColorSetting colorSetting && this.openPicker == colorSetting) {
							this.readPickerHsv(colorSetting);
						}
					} else if (event.button() == 2) {
						setting.reset();

						if (setting instanceof ColorSetting colorSetting && this.openPicker == colorSetting) {
							this.readPickerHsv(colorSetting);
						}
					}

					return true;
				}
			}

			return true;
		}

		// Headers and mod rows follow the panel draw order: moved panels draw last,
		// so they also take clicks first where panels overlap. Inside one panel the
		// header sits above the rows; a header left-click collapses or drags, and a
		// row right-click toggles while left-click opens or closes settings.
		for (int panelIndex = this.panelBoxes.size() - 1; panelIndex >= 0; panelIndex--) {
			ModHudRenderer.PanelBox panel = this.panelBoxes.get(panelIndex);
			ModHudRenderer.HeaderBox header = this.headerBox(panel.category());

			if (header != null && header.contains(mouseX, mouseY)) {
				if (event.button() == 0) {
					this.dragPanelCategory = header.category();
					this.dragPanelGrabX = (int) Math.round(mouseX - panel.x());
					this.dragPanelGrabY = (int) Math.round(mouseY - panel.y());
					this.dragPanelStartX = mouseX;
					this.dragPanelStartY = mouseY;
					this.dragPanelMoved = false;
				}

				return true;
			}

			for (int index = this.boxes.size() - 1; index >= 0; index--) {
				ModHudRenderer.Box box = this.boxes.get(index);

				if (box.mod().getCategory() != panel.category() || !box.contains(mouseX, mouseY)) {
					continue;
				}

				ClientMod mod = box.mod();

				if (event.button() == 1) {
					mod.toggle();
					return true;
				}

				if (event.button() == 0) {
					if (this.selectedMod == mod) {
						this.selectedMod = null;
					} else {
						this.selectedMod = mod;
					}

					this.cancelCustomBlockEdit();
					this.expandedSelection = null;
				}

				return true;
			}
		}

		// A click on empty space closes the settings card.
		if (this.selectedMod != null) {
			this.selectedMod = null;
			this.openDropdown = null;
			this.closeColorPicker();
			this.dragSetting = null;
			this.dragRow = null;
			this.cancelCustomBlockEdit();
			this.expandedSelection = null;
			return true;
		}

		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
		if (this.dragGearHud && event.button() == 0) {
			if (!this.dragGearHudMoved && (Math.abs(event.x() - this.dragGearHudStartX) > 2.0
					|| Math.abs(event.y() - this.dragGearHudStartY) > 2.0)) {
				this.dragGearHudMoved = true;
			}

			if (this.dragGearHudMoved && this.gearHudBounds != null) {
				int maxX = Math.max(0, this.width - this.gearHudBounds.width());
				int maxY = Math.max(0, this.height - this.gearHudBounds.height());
				int newX = (int) Math.round(ModHudRenderer.clamp(event.x() - this.dragGearHudGrabX, 0, maxX));
				int newY = (int) Math.round(ModHudRenderer.clamp(event.y() - this.dragGearHudGrabY, 0, maxY));
				this.modManager.getHudLayout().setPosition(ArmorDurabilityMod.ID, newX, newY);
			}

			return true;
		}

		if (this.dragPanelCategory != null && event.button() == 0) {
			if (!this.dragPanelMoved && (Math.abs(event.x() - this.dragPanelStartX) > 2.0
					|| Math.abs(event.y() - this.dragPanelStartY) > 2.0)) {
				this.dragPanelMoved = true;
			}

			if (this.dragPanelMoved) {
				ModHudRenderer.PanelBox panel = this.panelBox(this.dragPanelCategory);

				if (panel != null) {
					int maxX = Math.max(ModHudRenderer.MARGIN,
							this.width - ModHudRenderer.MARGIN - panel.width());
					int maxY = Math.max(TOP_INSET,
							this.height - BOTTOM_INSET - panel.height());
					int newX = (int) Math.round(ModHudRenderer.clamp(event.x() - this.dragPanelGrabX,
							ModHudRenderer.MARGIN, maxX));
					int newY = (int) Math.round(ModHudRenderer.clamp(event.y() - this.dragPanelGrabY,
							TOP_INSET, maxY));
					this.modManager.getPanelLayout().setPosition(this.dragPanelCategory, newX, newY);
				}
			}

			return true;
		}

		if (this.dragPicker != null && event.button() == 0) {
			this.applyPickerDrag(event.x(), event.y());
			return true;
		}

		if (this.dragSetting != null && this.dragRow != null && event.button() == 0) {
			this.setSliderValue(this.dragSetting, this.dragRow, event.x());
			return true;
		}

		return super.mouseDragged(event, dragX, dragY);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (this.dragGearHud && event.button() == 0) {
			boolean moved = this.dragGearHudMoved;
			this.resetGearHudDrag();

			if (moved) {
				this.modManager.saveConfig();
			}

			return true;
		}

		if (this.dragPanelCategory != null && event.button() == 0) {
			ModCategory category = this.dragPanelCategory;
			boolean moved = this.dragPanelMoved;
			this.resetPanelDrag();

			if (moved) {
				this.modManager.saveConfig();
			} else {
				this.toggleCategoryCollapsed(category);
			}

			return true;
		}

		if (this.dragPicker != null) {
			this.dragPicker = null;
			this.pickerDragArea = 0;
			return true;
		}

		if (this.dragSetting != null) {
			this.dragSetting = null;
			this.dragRow = null;
			return true;
		}

		return super.mouseReleased(event);
	}

	/**
	 * Sets a slider to the value at the mouse position: the left end of the track
	 * is the minimum, the right end is the maximum. The setting snaps to its step.
	 */
	private void setSliderValue(NumberSetting setting, SettingRow row, double mouseX) {
		int trackLeft = row.x() + 5;
		int trackWidth = Math.max(1, row.width() - 10);
		double fraction = ModHudRenderer.clamp((mouseX - trackLeft) / trackWidth, 0.0, 1.0);
		setting.set(setting.getMin() + fraction * (setting.getMax() - setting.getMin()));
	}

	@Override
	public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
		if (this.tab == Tab.KEYBINDS) {
			return this.keybindPanel.mouseScrolled(x, y, scrollY) || super.mouseScrolled(x, y, scrollX, scrollY);
		}

		if (this.tab == Tab.ACTIVE) {
			return this.activePanel.mouseScrolled(x, y, scrollY) || super.mouseScrolled(x, y, scrollX, scrollY);
		}

		if (this.tab == Tab.CLIENT) {
			return this.conflictPanel.mouseScrolled(x, y, scrollY) || super.mouseScrolled(x, y, scrollX, scrollY);
		}

		// A scroll closes an open dropdown list or color picker instead of scrolling underneath it.
		if (this.openPicker != null) {
			this.closeColorPicker();
			return true;
		}

		if (this.openDropdown != null) {
			this.openDropdown = null;
			this.dropdownGeometry = null;
			return true;
		}

		CardGeometry card = this.cardGeometry;

		if (this.selectedMod != null && card != null && card.mod() == this.selectedMod && card.maxScroll() > 0
				&& x >= card.x() && x < card.x() + card.width()
				&& y >= card.y() && y < card.y() + card.height()) {
			this.cardScroll = ModHudRenderer.clamp(this.cardScroll - scrollY * 18.0, 0.0, card.maxScroll());
			return true;
		}

		ModHudRenderer.Layout list = this.layout;

		if ((list.maxScrollX() > 0 || list.maxScrollY() > 0)
				&& x >= list.listX() && x < list.listX() + list.listWidth()
				&& y >= list.listY() && y < list.listY() + list.listHeight()) {
			if (list.maxScrollX() > 0) {
				this.listScrollX = ModHudRenderer.clamp(this.listScrollX - scrollY * 24.0, 0.0, list.maxScrollX());
			}

			if (list.maxScrollY() > 0) {
				this.listScrollY = ModHudRenderer.clamp(this.listScrollY - scrollY * 22.0, 0.0, list.maxScrollY());
			}

			return true;
		}

		return super.mouseScrolled(x, y, scrollX, scrollY);
	}

	private void setTab(Tab newTab) {
		if (this.tab == newTab) {
			return;
		}

		this.tab = newTab;
		this.commitListEdit();
		this.cancelCustomBlockEdit();
		this.expandedSelection = null;
		this.listeningKeybind = null;
		this.openDropdown = null;
		this.dropdownGeometry = null;
		this.closeColorPicker();
		this.dragSetting = null;
		this.dragRow = null;
		this.resetPanelDrag();
		this.resetGearHudDrag();
		this.keybindPanel.resetInteraction();
		this.conflictPanel.resetInteraction();
		this.activePanel.resetInteraction();
	}

	private void assignKey(Keybind keybind, InputConstants.Key key) {
		List<String> removed = this.modManager.getKeybinds().setKey(keybind.getMod(), key);

		if (!removed.isEmpty()) {
			this.setCardNotice("Cleared " + String.join(", ", removed) + " (conflict)", WARN_TEXT);
		} else if (this.modManager.getKeybinds().hasConflict(keybind.getMod())) {
			this.setCardNotice("Duplicate key: conflicts with another mod", WARN_TEXT);
		}
	}

	private void setCardNotice(String text, int color) {
		this.cardNotice = text;
		this.cardNoticeColor = color;
		this.cardNoticeUntil = System.nanoTime() + 5_000_000_000L;
	}

	private List<TabBox> drawTabs(GuiGraphics graphics, int startX, int mouseX, int mouseY) {
		List<TabBox> result = new ArrayList<>();
		int x = startX;
		int y = 9;
		int tabHeight = 14;

		for (Tab value : Tab.values()) {
			int tabWidth = this.font.width(value.label) + 12;
			boolean active = this.tab == value;
			boolean hovered = !active && mouseX >= x && mouseX < x + tabWidth
					&& mouseY >= y && mouseY < y + tabHeight;
			ModHudRenderer.fillRounded(graphics, x, y, tabWidth, tabHeight,
					active ? ACCENT : hovered ? ROW_HOVER : ROW_BG);
			int textY = y + (tabHeight - this.font.lineHeight) / 2;
			graphics.drawString(this.font, value.label, x + 6, textY,
					active ? 0xFF10181A : hovered ? TEXT : MUTED, false);
			result.add(new TabBox(value, x, y, tabWidth, tabHeight));
			x += tabWidth + 4;
		}

		return result;
	}

	private List<String> wrapText(String text, int maxWidth) {
		List<String> lines = new ArrayList<>();

		if (text == null || text.isBlank() || maxWidth <= 0) {
			return lines;
		}

		for (String paragraph : text.trim().split("\\R")) {
			if (paragraph.isBlank()) {
				continue;
			}

			StringBuilder current = new StringBuilder();

			for (String word : paragraph.trim().split("\\s+")) {
				String candidate = current.length() == 0 ? word : current + " " + word;

				if (current.length() == 0 || this.font.width(candidate) <= maxWidth) {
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
		}

		return lines;
	}
}
