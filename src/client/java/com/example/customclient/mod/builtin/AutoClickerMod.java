package com.example.customclient.mod.builtin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import com.example.customclient.combat.Weapons;
import com.example.customclient.gui.AimbotOverlay;
import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.setting.BooleanSetting;
import com.example.customclient.setting.ModeSetting;
import com.example.customclient.setting.ModuleEnabledSetting;
import com.example.customclient.setting.NumberSetting;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.player.LocalPlayer;

/**
 * Auto Clicker: clicks the mouse for you at a set rate while you hold the mouse
 * button (Hold to Activate) or by itself while the mod is on (Toggle Mode).
 *
 * <p>Left clicks attack, right clicks use the held item or interact with the
 * block you look at. Left and right clicks have their own click rate. A click
 * is queued on the vanilla attack or use key bind, so Minecraft's own click
 * handling runs it on the next tick: attack cooldown, swings, block breaking,
 * item use and interaction stay exactly like real mouse clicks. The mod never
 * moves your aim. It never clicks while a menu, chat or the inventory is open
 * or while the window is not focused, and disabling it stops all clicks at once.
 */
public final class AutoClickerMod extends ClientMod {
	public static final String ID = "auto_clicker";

	private static final String GROUP_GENERAL = "General";
	private static final String GROUP_LEFT = "Left Click";
	private static final String GROUP_RIGHT = "Right Click";
	private static final String GROUP_CONDITIONS = "Conditions";
	private static final String GROUP_HUD = "HUD";

	private static final String CLICK_LEFT = "Left Click";
	private static final String CLICK_RIGHT = "Right Click";
	private static final String CLICK_BOTH = "Both";
	private static final String ACTIVATION_HOLD = "Hold to Activate";
	private static final String ACTIVATION_TOGGLE = "Toggle Mode";
	private static final List<String> CORNERS = List.of("Top Left", "Top Right", "Bottom Left", "Bottom Right");

	/** Game ticks per second. 20 clicks per second is one click every tick. */
	private static final double TICKS_PER_SECOND = 20.0;
	/** Length of one game tick in milliseconds. */
	private static final double MS_PER_TICK = 1000.0 / TICKS_PER_SECOND;
	/** Ticks counted for the current CPS values: one second. */
	private static final int CPS_WINDOW_TICKS = 20;
	/** Tolerance for the click timer comparison. */
	private static final double TIMER_EPSILON = 1.0E-6;
	private static final int HUD_BACKGROUND = 0xB80B0F1A;

	private final ModuleEnabledSetting enabledSetting = this.add(new ModuleEnabledSetting(
			"enabled", "Enable Auto Clicker",
			"Turn Auto Clicker on or off. The card header, the mod row and the hotkey switch the same thing.",
			this::isEnabled, this::setEnabled));

	// ----- General -----
	private final ModeSetting clickMode = this.add(new ModeSetting(
			"click_mode", "Click Mode",
			"Which mouse buttons Auto Clicker clicks. Left Click attacks. Right Click uses the held item or "
					+ "interacts with the block you look at. Both clicks left and right on their own timers.",
			List.of(CLICK_LEFT, CLICK_RIGHT, CLICK_BOTH), CLICK_LEFT), GROUP_GENERAL);
	private final ModeSetting activationMode = this.add(new ModeSetting(
			"activation_mode", "Activation Mode",
			"Hold to Activate clicks only while you hold the mouse button for that side: attack for left clicks, "
					+ "use for right clicks. Toggle Mode clicks by itself as soon as Auto Clicker is on, until you "
					+ "turn it off.",
			List.of(ACTIVATION_HOLD, ACTIVATION_TOGGLE), ACTIVATION_HOLD), GROUP_GENERAL);
	private final BooleanSetting enableLeftClick = this.add(new BooleanSetting(
			"enable_left_click", "Enable Left Click", "Allow left clicks (attacks).", true), GROUP_GENERAL);
	private final BooleanSetting enableRightClick = this.add(new BooleanSetting(
			"enable_right_click", "Enable Right Click", "Allow right clicks (use item or interact).", true),
			GROUP_GENERAL);

	// ----- Left Click -----
	private final NumberSetting leftMinCps = this.add(new NumberSetting(
			"left_min_cps", "Minimum CPS",
			"Slowest left-click rate for Randomized CPS: the longest pause between two left clicks.",
			1.0, 20.0, 0.5, 8.0), GROUP_LEFT);
	private final NumberSetting leftMaxCps = this.add(new NumberSetting(
			"left_max_cps", "Maximum CPS",
			"Fastest left-click rate for Randomized CPS: the shortest pause between two left clicks.",
			1.0, 20.0, 0.5, 12.0), GROUP_LEFT);
	private final NumberSetting leftFixedCps = this.add(new NumberSetting(
			"left_fixed_cps", "Fixed CPS",
			"Left clicks per second while Randomized CPS is off. 20 is one click every game tick.",
			1.0, 20.0, 0.5, 10.0), GROUP_LEFT);
	private final BooleanSetting leftRandomizedCps = this.add(new BooleanSetting(
			"left_randomized_cps", "Randomized CPS",
			"Vary the pause between left clicks at random between Minimum CPS and Maximum CPS instead of "
					+ "using Fixed CPS.",
			false), GROUP_LEFT);
	private final NumberSetting leftClickDelay = this.add(new NumberSetting(
			"left_click_delay", "Click Delay",
			"Extra pause in milliseconds after every left click, added to the click rate interval. 0 adds nothing.",
			0.0, 1000.0, 10.0, 0.0), GROUP_LEFT);

	// ----- Right Click -----
	private final NumberSetting rightMinCps = this.add(new NumberSetting(
			"right_min_cps", "Minimum CPS",
			"Slowest right-click rate for Randomized CPS: the longest pause between two right clicks.",
			1.0, 20.0, 0.5, 8.0), GROUP_RIGHT);
	private final NumberSetting rightMaxCps = this.add(new NumberSetting(
			"right_max_cps", "Maximum CPS",
			"Fastest right-click rate for Randomized CPS: the shortest pause between two right clicks.",
			1.0, 20.0, 0.5, 12.0), GROUP_RIGHT);
	private final NumberSetting rightFixedCps = this.add(new NumberSetting(
			"right_fixed_cps", "Fixed CPS",
			"Right clicks per second while Randomized CPS is off. 20 is one click every game tick.",
			1.0, 20.0, 0.5, 10.0), GROUP_RIGHT);
	private final BooleanSetting rightRandomizedCps = this.add(new BooleanSetting(
			"right_randomized_cps", "Randomized CPS",
			"Vary the pause between right clicks at random between Minimum CPS and Maximum CPS instead of "
					+ "using Fixed CPS.",
			false), GROUP_RIGHT);
	private final NumberSetting rightClickDelay = this.add(new NumberSetting(
			"right_click_delay", "Click Delay",
			"Extra pause in milliseconds after every right click, added to the click rate interval. 0 adds nothing.",
			0.0, 1000.0, 10.0, 0.0), GROUP_RIGHT);

	// ----- Conditions -----
	private final BooleanSetting onlyHoldingAttack = this.add(new BooleanSetting(
			"only_holding_attack", "Only While Holding Attack",
			"Left click only while you hold the attack button. In Toggle Mode turn this off to click without "
					+ "holding the mouse.",
			true), GROUP_CONDITIONS);
	private final BooleanSetting onlyHoldingUse = this.add(new BooleanSetting(
			"only_holding_use_item", "Only While Holding Use Item",
			"Right click only while you hold the use button. In Toggle Mode turn this off to click without "
					+ "holding the mouse.",
			true), GROUP_CONDITIONS);
	private final BooleanSetting onlyHoldingWeapon = this.add(new BooleanSetting(
			"only_holding_weapon", "Only While Holding a Weapon",
			"Click only while your main hand holds a weapon: a sword, axe, spear, mace, trident, bow or crossbow.",
			false), GROUP_CONDITIONS);
	private final BooleanSetting onlyTargetingEntity = this.add(new BooleanSetting(
			"only_targeting_entity", "Only While Targeting an Entity",
			"Click only while your crosshair points at an entity.",
			false), GROUP_CONDITIONS);
	private final BooleanSetting pauseInventory = this.add(new BooleanSetting(
			"pause_inventory", "Pause in Inventory",
			"Pause while your inventory or a container (chest, furnace and so on) is open.",
			true), GROUP_CONDITIONS);
	private final BooleanSetting pauseChat = this.add(new BooleanSetting(
			"pause_in_chat", "Pause in Chat", "Pause while the chat screen is open.",
			true), GROUP_CONDITIONS);
	private final BooleanSetting pauseMenus = this.add(new BooleanSetting(
			"pause_in_menus", "Pause in Menus",
			"Pause while any menu is open, including chat and the inventory. Turn off to let Pause in Chat and "
					+ "Pause in Inventory decide alone.",
			true), GROUP_CONDITIONS);

	// ----- HUD -----
	private final BooleanSetting hudCurrentCps = this.add(new BooleanSetting(
			"hud_current_cps", "Show Current CPS",
			"Show the current clicks per second, left and right clicks together.", true), GROUP_HUD);
	private final BooleanSetting hudLeftCps = this.add(new BooleanSetting(
			"hud_left_cps", "Show Left CPS", "Show the left clicks of the last second.", true), GROUP_HUD);
	private final BooleanSetting hudRightCps = this.add(new BooleanSetting(
			"hud_right_cps", "Show Right CPS", "Show the right clicks of the last second.", true), GROUP_HUD);
	private final BooleanSetting hudClickMode = this.add(new BooleanSetting(
			"hud_click_mode", "Show Click Mode", "Show the current Click Mode.", true), GROUP_HUD);
	private final BooleanSetting hudStatus = this.add(new BooleanSetting(
			"hud_status", "Show Status", "Show whether Auto Clicker is active, idle or paused.", true), GROUP_HUD);
	private final BooleanSetting hudBackground = this.add(new BooleanSetting(
			"hud_background", "Background", "Draw a dark box behind the HUD information.", true), GROUP_HUD);
	private final ModeSetting hudCorner = this.add(new ModeSetting(
			"hud_corner", "Screen Corner", "Where the Auto Clicker HUD sits on screen.",
			CORNERS, "Bottom Right"), GROUP_HUD);
	private final ModeSetting hudAccentColor = this.add(new ModeSetting(
			"hud_accent_color", "Accent Color",
			"Color of the title, the side bar and the status while Auto Clicker is active.",
			AimbotOverlay.colorNames(), "Cyan"), GROUP_HUD);
	private final ModeSetting hudTextColor = this.add(new ModeSetting(
			"hud_text_color", "Text Color", "Color of the CPS and Click Mode lines.",
			AimbotOverlay.colorNames(), "White"), GROUP_HUD);
	private final ModeSetting hudPausedColor = this.add(new ModeSetting(
			"hud_paused_color", "Paused Color", "Color of the status while Auto Clicker is idle or paused.",
			AimbotOverlay.colorNames(), "Yellow"), GROUP_HUD);

	private final Random random = new Random();
	private final SideState left = new SideState();
	private final SideState right = new SideState();
	private Status status = Status.IDLE;
	private int historyIndex;
	/** True on the tick after a left click was queued, for Aimbot's mouse gates. */
	private static boolean queuedLeftClick;
	/** True on the tick after a right click was queued, for Aimbot's mouse gates. */
	private static boolean queuedRightClick;

	public AutoClickerMod() {
		super(ID, "Auto Clicker", "Clicks the mouse for you at a set rate: attacks, item use or both.",
				ModCategory.COMBAT, InputConstants.KEY_K);
	}

	@Override
	public void onEnable() {
		this.resetState();
	}

	@Override
	public void onDisable() {
		// Stop at once: no tick of this mod runs while it is off, so no click is queued again.
		this.resetState();
	}

	@Override
	public void onTick(Minecraft client) {
		// A click queued last tick was consumed by Minecraft before this tick.
		queuedLeftClick = false;
		queuedRightClick = false;

		// Move the CPS window one tick forward. Clicks of this tick go into the new slot.
		this.historyIndex = (this.historyIndex + 1) % CPS_WINDOW_TICKS;
		this.left.clicks[this.historyIndex] = 0;
		this.right.clicks[this.historyIndex] = 0;

		LocalPlayer player = client.player;

		if (player == null || client.level == null || client.gameMode == null || client.options == null
				|| client.mouseHandler == null) {
			this.pause(Status.IDLE);
			return;
		}

		// Pause in chat, in the inventory and in menus.
		Status screenPause = this.screenPause(client);

		if (screenPause != null) {
			this.pause(screenPause);
			return;
		}

		if (client.getOverlay() != null) {
			this.pause(Status.PAUSED_MENU);
			return;
		}

		// Minecraft handles clicks only while no screen is open. A screen whose pause
		// option is off keeps the timers running, but no click goes out until it closes.
		boolean screenBlocks = client.screen != null;

		// The window lost focus: no click can come from the mouse, so stop and start fresh
		// when focus returns.
		if (!screenBlocks && (!client.isWindowActive() || !client.mouseHandler.isMouseGrabbed())) {
			this.pause(Status.PAUSED_UNFOCUSED);
			return;
		}

		if (player.isSpectator() || !player.isAlive() || player.isHandsBusy()) {
			this.pause(Status.IDLE);
			return;
		}

		if (this.onlyHoldingWeapon.get() && !Weapons.isWeapon(player.getMainHandItem())) {
			this.pause(Status.IDLE);
			return;
		}

		if (this.onlyTargetingEntity.get() && client.crosshairPickEntity == null) {
			this.pause(Status.IDLE);
			return;
		}

		// A click that did not reach the game (screen open but not pausing) must not fire later.
		if (screenBlocks) {
			this.dropQueuedClicks();
		} else {
			this.left.clickQueued = false;
			this.right.clickQueued = false;
		}

		boolean holdMode = ACTIVATION_HOLD.equals(this.activationMode.get());
		boolean attackHeld = client.options.keyAttack.isDown();
		boolean useHeld = client.options.keyUse.isDown();
		boolean leftActive = this.leftAllowed() && this.leftSideActive(holdMode, attackHeld);
		boolean rightActive = this.rightAllowed() && this.rightSideActive(holdMode, useHeld);

		if (!leftActive && !rightActive) {
			this.left.resetTimer();
			this.right.resetTimer();
			this.status = Status.IDLE;
			return;
		}

		this.status = screenBlocks ? Status.IDLE : Status.ACTIVE;
		boolean mayClick = !screenBlocks;

		if (leftActive) {
			this.tickSide(this.left, client.options.keyAttack, this.leftMinCps.get(), this.leftMaxCps.get(),
					this.leftFixedCps.get(), this.leftRandomizedCps.get(), this.leftClickDelay.get(), mayClick);
		} else {
			this.left.resetTimer();
		}

		if (rightActive) {
			this.tickSide(this.right, client.options.keyUse, this.rightMinCps.get(), this.rightMaxCps.get(),
					this.rightFixedCps.get(), this.rightRandomizedCps.get(), this.rightClickDelay.get(), mayClick);
		} else {
			this.right.resetTimer();
		}
	}

	@Override
	public void onHudRender(GuiGraphics graphics, Minecraft client) {
		if (client.player == null || client.level == null || client.screen != null) {
			return;
		}

		boolean showCurrent = this.hudCurrentCps.get();
		boolean showLeft = this.hudLeftCps.get();
		boolean showRight = this.hudRightCps.get();
		boolean showMode = this.hudClickMode.get();
		boolean showStatus = this.hudStatus.get();

		if (!showCurrent && !showLeft && !showRight && !showMode && !showStatus) {
			return;
		}

		int accent = AimbotOverlay.colorFor(this.hudAccentColor.get());
		int text = AimbotOverlay.colorFor(this.hudTextColor.get());
		int inactive = AimbotOverlay.colorFor(this.hudPausedColor.get());
		List<String> lines = new ArrayList<>();
		List<Integer> colors = new ArrayList<>();

		lines.add("Auto Clicker");
		colors.add(accent);

		if (showCurrent) {
			lines.add("Current CPS: " + this.currentCps());
			colors.add(text);
		}

		if (showLeft) {
			lines.add("Left CPS: " + this.leftCps());
			colors.add(text);
		}

		if (showRight) {
			lines.add("Right CPS: " + this.rightCps());
			colors.add(text);
		}

		if (showMode) {
			lines.add("Click Mode: " + this.clickMode.get());
			colors.add(text);
		}

		if (showStatus) {
			lines.add("Status: " + this.status.displayName);
			colors.add(this.status == Status.ACTIVE ? accent : inactive);
		}

		Font font = client.font;
		int lineStep = font.lineHeight + 2;
		int paddingX = 6;
		int paddingY = 5;
		int textWidth = 0;

		for (String line : lines) {
			textWidth = Math.max(textWidth, font.width(line));
		}

		boolean drawBackground = this.hudBackground.get();
		int width = textWidth + paddingX * 2 + (drawBackground ? 2 : 0);
		int height = lines.size() * lineStep + paddingY * 2 - 2;
		int margin = 5;
		int guiWidth = graphics.guiWidth();
		int guiHeight = graphics.guiHeight();
		String corner = this.hudCorner.get();
		boolean alignRight = corner.endsWith("Right");
		boolean alignBottom = corner.startsWith("Bottom");
		int x = alignRight ? guiWidth - width - margin : margin;
		int y = alignBottom ? guiHeight - height - margin : margin;

		if (drawBackground) {
			graphics.fill(x, y, x + width, y + height, HUD_BACKGROUND);
			graphics.fill(x, y, x + 2, y + height, accent);
		}

		int textX = x + paddingX + (drawBackground ? 2 : 0);
		int textY = y + paddingY;

		for (int index = 0; index < lines.size(); index++) {
			graphics.drawString(font, lines.get(index), textX, textY, colors.get(index), true);
			textY += lineStep;
		}
	}

	/**
	 * Pause reason of the open screen, or null when no screen is open or the
	 * open screen is not set to pause.
	 */
	private Status screenPause(Minecraft client) {
		Screen screen = client.screen;

		if (screen == null) {
			return null;
		}

		if (screen instanceof ChatScreen) {
			if (this.pauseChat.get()) {
				return Status.PAUSED_CHAT;
			}
		} else if (screen instanceof AbstractContainerScreen<?>) {
			if (this.pauseInventory.get()) {
				return Status.PAUSED_INVENTORY;
			}
		}

		return this.pauseMenus.get() ? Status.PAUSED_MENU : null;
	}

	/**
	 * Stops the click loop and clears both timers. After a pause the next click
	 * waits for a full interval, so closing a screen never fires a click at once.
	 */
	private void pause(Status newStatus) {
		this.dropQueuedClicks();
		this.left.resetTimer();
		this.right.resetTimer();
		this.status = newStatus;
	}

	/** Drops click events this module queued but the game has not handled yet. */
	private void dropQueuedClicks() {
		Minecraft client = Minecraft.getInstance();

		if (client != null && client.options != null) {
			if (this.left.clickQueued) {
				client.options.keyAttack.consumeClick();
			}

			if (this.right.clickQueued) {
				client.options.keyUse.consumeClick();
			}
		}

		this.left.clickQueued = false;
		this.right.clickQueued = false;
		queuedLeftClick = false;
		queuedRightClick = false;
	}

	/** True when this module queued a left click for the current tick. */
	public static boolean queuedLeftClick() {
		return queuedLeftClick;
	}

	/** True when this module queued a right click for the current tick. */
	public static boolean queuedRightClick() {
		return queuedRightClick;
	}

	private boolean leftAllowed() {
		String mode = this.clickMode.get();
		return this.enableLeftClick.get() && (CLICK_LEFT.equals(mode) || CLICK_BOTH.equals(mode));
	}

	private boolean rightAllowed() {
		String mode = this.clickMode.get();
		return this.enableRightClick.get() && (CLICK_RIGHT.equals(mode) || CLICK_BOTH.equals(mode));
	}

	private boolean leftSideActive(boolean holdMode, boolean attackHeld) {
		return holdMode ? attackHeld : !this.onlyHoldingAttack.get() || attackHeld;
	}

	private boolean rightSideActive(boolean holdMode, boolean useHeld) {
		return holdMode ? useHeld : !this.onlyHoldingUse.get() || useHeld;
	}

	/**
	 * Advances one side's click timer by a tick and queues a click when the
	 * current interval is over. {@code mayClick} is false while a screen blocks
	 * the click path: the timer still runs, but no click is queued.
	 */
	private void tickSide(SideState side, KeyMapping mapping, double minCps, double maxCps, double fixedCps,
			boolean randomized, double delayMs, boolean mayClick) {
		if (!side.hasInterval) {
			side.nextInterval = this.intervalTicks(minCps, maxCps, fixedCps, randomized, delayMs);
			side.hasInterval = true;
			side.timer = 0.0;
		}

		side.timer += 1.0;

		if (side.timer + TIMER_EPSILON < side.nextInterval) {
			return;
		}

		side.timer = Math.max(0.0, side.timer - side.nextInterval);
		side.nextInterval = this.intervalTicks(minCps, maxCps, fixedCps, randomized, delayMs);

		if (mayClick && queueClick(mapping)) {
			side.clickQueued = true;
			side.clicks[this.historyIndex]++;

			if (side == this.left) {
				queuedLeftClick = true;
			} else if (side == this.right) {
				queuedRightClick = true;
			}
		}
	}

	/**
	 * Ticks until the next click: 20 ticks divided by the clicks per second, plus
	 * the Click Delay in milliseconds. Randomized CPS draws a new rate for every
	 * click between Minimum CPS and Maximum CPS.
	 */
	private double intervalTicks(double minCps, double maxCps, double fixedCps, boolean randomized, double delayMs) {
		double cps;

		if (randomized) {
			double low = Math.min(minCps, maxCps);
			double high = Math.max(minCps, maxCps);
			cps = low + this.random.nextDouble() * (high - low);
		} else {
			cps = fixedCps;
		}

		cps = Math.clamp(cps, 1.0, TICKS_PER_SECOND);
		return TICKS_PER_SECOND / cps + delayMs / MS_PER_TICK;
	}

	/**
	 * Queues one click on a vanilla key bind. Minecraft's own key handling reads it
	 * on the next tick and runs the normal click code for it, so attacks, swings,
	 * attack cooldown, block breaking, item use and block interaction stay exactly
	 * like a real mouse click on that button.
	 */
	private static boolean queueClick(KeyMapping mapping) {
		InputConstants.Key key;

		try {
			key = InputConstants.getKey(mapping.saveString());
		} catch (RuntimeException exception) {
			// Unknown key name: there is nothing to click.
			return false;
		}

		if (key.equals(InputConstants.UNKNOWN)) {
			return false;
		}

		KeyMapping.click(key);
		return true;
	}

	private void resetState() {
		this.dropQueuedClicks();
		this.left.resetAll();
		this.right.resetAll();
		this.historyIndex = 0;
		this.status = Status.IDLE;
	}

	private int currentCps() {
		return this.leftCps() + this.rightCps();
	}

	private int leftCps() {
		return this.left.clicksInWindow();
	}

	private int rightCps() {
		return this.right.clicksInWindow();
	}

	/**
	 * Click timer and click history of one mouse button.
	 */
	private static final class SideState {
		private final int[] clicks = new int[CPS_WINDOW_TICKS];
		private double timer;
		private double nextInterval;
		private boolean hasInterval;
		private boolean clickQueued;

		private void resetTimer() {
			this.timer = 0.0;
			this.hasInterval = false;
		}

		private void resetAll() {
			this.resetTimer();
			this.clickQueued = false;
			Arrays.fill(this.clicks, 0);
		}

		private int clicksInWindow() {
			int sum = 0;

			for (int count : this.clicks) {
				sum += count;
			}

			return sum;
		}
	}

	private enum Status {
		ACTIVE("Active"),
		IDLE("Idle"),
		PAUSED_CHAT("Paused (Chat)"),
		PAUSED_INVENTORY("Paused (Inventory)"),
		PAUSED_MENU("Paused (Menu)"),
		PAUSED_UNFOCUSED("Paused (Unfocused)");

		private final String displayName;

		Status(String displayName) {
			this.displayName = displayName;
		}
	}
}
