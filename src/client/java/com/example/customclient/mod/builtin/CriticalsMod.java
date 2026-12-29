package com.example.customclient.mod.builtin;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.example.customclient.combat.AttackEvents;
import com.example.customclient.combat.CritState;
import com.example.customclient.gui.AimbotOverlay;
import com.example.customclient.gui.ModHudRenderer;
import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.setting.BooleanSetting;
import com.example.customclient.setting.ModeSetting;
import com.example.customclient.setting.ModuleEnabledSetting;
import com.example.customclient.setting.NumberSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

/**
 * Criticals detects when the next hit can be a critical hit, using the rules
 * Minecraft 1.21.11 itself checks in {@code Player.canCriticalAttack} and
 * {@code Player.attack}: attack strength above 90%, fall distance above 0,
 * airborne, not climbing, not in water, not blind, not riding anything and not
 * sprinting.
 *
 * <p>It is a detection and timing aid only. It never attacks, never moves the
 * player and never sends packets. It can show an indicator next to the
 * crosshair, a timing bar for the attack cooldown, a HUD panel with the live
 * values and a singleplayer practice panel that counts attacks with good
 * critical-hit timing.
 */
public final class CriticalsMod extends ClientMod {
	public static final String ID = "criticals";

	private static final String GROUP_GENERAL = "General";
	private static final String GROUP_DETECTION = "Detection";
	private static final String GROUP_VISUALS = "Visuals";
	private static final String GROUP_HUD = "HUD";

	private static final String MODE_DETECTION = "Detection";
	private static final String MODE_INDICATOR = "Indicator";
	private static final String MODE_TIMING = "Timing Assist";
	private static final String MODE_PRACTICE = "Practice";

	private static final List<String> CORNERS = List.of("Top Left", "Top Right", "Bottom Left", "Bottom Right");
	private static final List<String> INDICATOR_POSITIONS = List.of(
			"Above Crosshair", "Below Crosshair", "Left of Crosshair", "Right of Crosshair");

	private static final int HUD_BACKGROUND = 0xB80B0F1A;
	private static final int INDICATOR_BACKGROUND = 0x990B0F1A;
	private static final int TIMING_BAR_BACKGROUND = 0xB3000000;
	private static final int TIMING_MARK = 0xFFE5E7EB;
	private static final int TEXT = 0xFFF8FAFC;
	private static final int MUTED = 0xFF94A3B8;
	private static final int DIM = 0xFF6B7280;
	private static final int WAIT = 0xFFFACC15;
	private static final int GOOD = 0xFF4ADE80;
	private static final int BAD = 0xFFF87171;
	private static final int DARK_TEXT = 0xFF10181A;

	/** Cells in the Attack Readiness text bar. */
	private static final int READINESS_CELLS = 10;
	/** Distance from the crosshair centre to the indicator. */
	private static final int INDICATOR_ABOVE = 24;
	private static final int INDICATOR_SIDE = 28;
	private static final int INDICATOR_BELOW = 40;
	/** Timing bar: just under the crosshair, with its label below it. */
	private static final int TIMING_BAR_TOP = 16;
	private static final int TIMING_BAR_WIDTH = 46;
	private static final int TIMING_BAR_HEIGHT = 4;
	private static final int TIMING_LABEL_GAP = 4;

	// ----- General -----
	private final ModuleEnabledSetting enabledSetting = this.add(new ModuleEnabledSetting(
			"enabled", "Enable Critical Detection",
			"Turn Criticals on or off. The card header, the mod row and the hotkey switch the same thing.",
			this::isEnabled, this::setEnabled), GROUP_GENERAL);
	private final ModeSetting mode = this.add(new ModeSetting(
			"mode", "Critical Mode",
			"Detection reports when a critical hit is possible. Indicator shows readiness next to the crosshair. "
					+ "Timing Assist adds a timing bar for the attack cooldown. Practice is a training panel for singleplayer.",
			List.of(MODE_DETECTION, MODE_INDICATOR, MODE_TIMING, MODE_PRACTICE), MODE_DETECTION), GROUP_GENERAL);
	private final BooleanSetting criticalIndicator = this.add(new BooleanSetting(
			"critical_indicator", "Critical Indicator",
			"Show a small badge next to the crosshair: CRIT READY when a critical hit is possible, NO CRIT when it is "
					+ "not. Works on its own, whatever the Critical Mode is.",
			true), GROUP_GENERAL);
	private final BooleanSetting timingAssist = this.add(new BooleanSetting(
			"timing_assist", "Timing Assist",
			"Show a timing bar under the crosshair. It fills with the attack cooldown and turns the Indicator Color at "
					+ "the moment a critical hit is possible. Works on its own, whatever the Critical Mode is.",
			false), GROUP_GENERAL);
	private final BooleanSetting practiceMode = this.add(new BooleanSetting(
			"practice_mode", "Practice Mode",
			"Show the singleplayer practice panel: a checklist of every critical hit rule, your attack readiness and "
					+ "counters for your attacks. Works on its own, whatever the Critical Mode is.",
			false), GROUP_GENERAL);

	// ----- Detection -----
	private final NumberSetting minimumFallDistance = this.add(new NumberSetting(
			"min_fall_distance", "Minimum Fall Distance",
			"Smallest fall distance in blocks that counts as falling. 0 matches vanilla: any distance above 0.",
			0.0, 5.0, 0.05, 0.0), GROUP_DETECTION);
	private final NumberSetting minimumVerticalVelocity = this.add(new NumberSetting(
			"min_vertical_velocity", "Minimum Vertical Velocity",
			"Smallest downward speed in blocks per tick that counts as falling. 0 matches vanilla: no speed requirement.",
			0.0, 2.0, 0.05, 0.0), GROUP_DETECTION);
	private final BooleanSetting checkGroundState = this.add(new BooleanSetting(
			"check_ground_state", "Check Ground State",
			"Count standing on the ground as blocking a critical hit (vanilla rule).", true), GROUP_DETECTION);
	private final BooleanSetting checkSprinting = this.add(new BooleanSetting(
			"check_sprinting", "Check Sprinting State",
			"Count sprinting as blocking a critical hit (vanilla rule). Sprinting attacks also knock targets back.",
			true), GROUP_DETECTION);
	private final BooleanSetting checkWeaponCooldown = this.add(new BooleanSetting(
			"check_weapon_cooldown", "Check Weapon Cooldown",
			"Require the weapon attack cooldown to be over 90% charged (vanilla rule for critical hits).",
			true), GROUP_DETECTION);
	private final BooleanSetting checkStatusEffects = this.add(new BooleanSetting(
			"check_status_effects", "Check Status Effects",
			"Count the Blindness effect as blocking a critical hit (vanilla rule).", true), GROUP_DETECTION);

	// ----- Visuals -----
	private final BooleanSetting showCriticalStatus = this.add(new BooleanSetting(
			"show_critical_status", "Show Critical Status",
			"Draw the Criticals HUD panel: status, critical hit available, fall distance, vertical velocity, attack "
					+ "cooldown and the critical opportunity line.",
			true), GROUP_VISUALS);
	private final BooleanSetting showAttackReadiness = this.add(new BooleanSetting(
			"show_attack_readiness", "Show Attack Readiness",
			"Draw the attack readiness bar with the attack cooldown charge in the Criticals HUD panel.",
			true), GROUP_VISUALS);
	private final ModeSetting indicatorPosition = this.add(new ModeSetting(
			"indicator_position", "Indicator Position",
			"Where the Critical Indicator sits around the crosshair.",
			INDICATOR_POSITIONS, "Above Crosshair"), GROUP_VISUALS);
	private final ModeSetting indicatorColor = this.add(new ModeSetting(
			"indicator_color", "Indicator Color",
			"Color of the Critical Indicator, the timing bar when a critical hit is possible, the CRIT NOW lines and "
					+ "the Criticals panel.",
			AimbotOverlay.colorNames(), "Red"), GROUP_VISUALS);
	private final BooleanSetting notifyOpportunity = this.add(new BooleanSetting(
			"notify_opportunity", "Notification on Critical Opportunity",
			"Show a short message above the hotbar each time a critical hit becomes possible.", false), GROUP_VISUALS);

	// ----- HUD -----
	private final BooleanSetting hudBackground = this.add(new BooleanSetting(
			"hud_background", "Background",
			"Draw a dark box behind the Criticals HUD panel.", true), GROUP_HUD);
	private final ModeSetting hudCorner = this.add(new ModeSetting(
			"hud_corner", "Screen Corner",
			"Where the Criticals HUD panel sits on screen.",
			CORNERS, "Bottom Left"), GROUP_HUD);

	/** Level the practice counters belong to, so a world change starts them fresh. */
	private ClientLevel trackedLevel;
	/** True while the last tick found a critical hit possible, for the opportunity notification. */
	private boolean wasEligible;
	private long practiceAttacks;
	private long practiceCrits;
	private String lastAttack = "";
	private boolean lastAttackOk;

	public CriticalsMod() {
		super(ID, "Criticals", "Detects when your next hit can be a critical hit and helps you time it.", ModCategory.COMBAT);
		AttackEvents.register(this::onAttack);
	}

	@Override
	public void onEnable() {
		this.resetState();
	}

	@Override
	public void onDisable() {
		this.resetState();
	}

	private void resetState() {
		this.trackedLevel = null;
		this.wasEligible = false;
		this.resetPractice();
	}

	private void resetPractice() {
		this.practiceAttacks = 0L;
		this.practiceCrits = 0L;
		this.lastAttack = "";
		this.lastAttackOk = false;
	}

	@Override
	public void onTick(Minecraft client) {
		LocalPlayer player = client.player;

		if (player == null || client.level == null) {
			this.wasEligible = false;
			this.trackedLevel = null;
			return;
		}

		if (client.level != this.trackedLevel) {
			// New world or dimension: the old practice numbers no longer belong here.
			this.trackedLevel = client.level;
			this.wasEligible = false;
			this.resetPractice();
		}

		CritState snapshot = CritState.of(player);
		boolean eligible = this.evaluate(snapshot, false, client.crosshairPickEntity).isEmpty();

		if (eligible && !this.wasEligible && this.notifyOpportunity.get()) {
			int color = AimbotOverlay.colorFor(this.indicatorColor.get()) & 0xFFFFFF;
			player.displayClientMessage(
					Component.literal("Critical hit possible").withStyle(style -> style.withColor(color)), true);
		}

		this.wasEligible = eligible;
	}

	/**
	 * Called by {@link AttackEvents} right before an attack goes out. In
	 * singleplayer practice mode it counts the attack and checks whether it had
	 * critical-hit timing, using Minecraft's own rules.
	 */
	private void onAttack(Player player, Entity target) {
		Minecraft client = Minecraft.getInstance();

		if (client == null || client.player == null || client.level == null || player != client.player) {
			return;
		}

		if (!this.isEnabled() || !(target instanceof LivingEntity) || !this.practiceRequested()
				|| !client.hasSingleplayerServer()) {
			return;
		}

		List<CritState.Block> vanillaBlocks = this.evaluate(CritState.of(client.player), true, target);
		this.practiceAttacks++;

		if (vanillaBlocks.isEmpty()) {
			this.practiceCrits++;
			this.lastAttack = "Crit-ready";
			this.lastAttackOk = true;
		} else {
			this.lastAttack = "Not ready: " + vanillaBlocks.get(0).getLabel();
			this.lastAttackOk = false;
		}
	}

	/**
	 * Lists the rules that block a critical hit right now. With
	 * {@code vanillaOnly} true this is exactly Minecraft's own rule. Otherwise
	 * the Detection settings can tighten or relax it. {@code target} is the
	 * entity under the crosshair, or null when there is none: vanilla only
	 * lands critical hits on living entities.
	 */
	private List<CritState.Block> evaluate(CritState snapshot, boolean vanillaOnly, Entity target) {
		List<CritState.Block> result = new ArrayList<>();
		boolean ground = vanillaOnly || this.checkGroundState.get();
		boolean sprinting = vanillaOnly || this.checkSprinting.get();
		boolean cooldown = vanillaOnly || this.checkWeaponCooldown.get();
		boolean effects = vanillaOnly || this.checkStatusEffects.get();
		double minFall = vanillaOnly ? 0.0 : this.minimumFallDistance.get();
		double minVelocity = vanillaOnly ? 0.0 : this.minimumVerticalVelocity.get();

		if (ground && snapshot.onGround()) {
			result.add(CritState.Block.ON_GROUND);
		}

		if (!snapshot.falling()) {
			result.add(CritState.Block.NOT_FALLING);
		} else if (minFall > 0.0 && snapshot.fallDistance() <= minFall) {
			result.add(CritState.Block.FALL_TOO_SHORT);
		}

		if (minVelocity > 0.0 && snapshot.downwardSpeed() < minVelocity) {
			result.add(CritState.Block.SLOW_FALL);
		}

		if (snapshot.climbing()) {
			result.add(CritState.Block.CLIMBING);
		}

		if (snapshot.inWater()) {
			result.add(CritState.Block.IN_WATER);
		}

		if (effects && snapshot.blinded()) {
			result.add(CritState.Block.BLINDED);
		}

		if (snapshot.passenger()) {
			result.add(CritState.Block.PASSENGER);
		}

		if (sprinting && snapshot.sprinting()) {
			result.add(CritState.Block.SPRINTING);
		}

		if (cooldown && !snapshot.attackReady()) {
			result.add(CritState.Block.COOLDOWN);
		}

		if (target != null && !(target instanceof LivingEntity)) {
			result.add(CritState.Block.TARGET_NOT_LIVING);
		}

		return result;
	}

	private boolean practiceRequested() {
		return MODE_PRACTICE.equals(this.mode.get()) || this.practiceMode.get();
	}

	@Override
	public void onHudRender(GuiGraphics graphics, Minecraft client) {
		LocalPlayer player = client.player;

		if (player == null || client.level == null || client.screen != null) {
			return;
		}

		CritState snapshot = CritState.of(player);
		List<CritState.Block> blocks = this.evaluate(snapshot, false, client.crosshairPickEntity);
		boolean ready = blocks.isEmpty();
		int accent = AimbotOverlay.colorFor(this.indicatorColor.get());
		int guiWidth = graphics.guiWidth();
		int guiHeight = graphics.guiHeight();
		boolean showIndicator = MODE_INDICATOR.equals(this.mode.get()) || this.criticalIndicator.get();
		boolean showTiming = MODE_TIMING.equals(this.mode.get()) || this.timingAssist.get();

		if (showIndicator) {
			this.drawIndicator(graphics, client.font, guiWidth, guiHeight, ready, accent);
		}

		if (showTiming) {
			this.drawTimingBar(graphics, client.font, guiWidth, guiHeight, snapshot, ready, accent);
		}

		boolean practiceWanted = this.practiceRequested();
		boolean practiceHere = practiceWanted && client.hasSingleplayerServer();
		boolean showStatus = this.showCriticalStatus.get();
		boolean showReadiness = this.showAttackReadiness.get();

		if (!practiceWanted && !showStatus && !showReadiness) {
			return;
		}

		this.drawPanel(graphics, client.font, guiWidth, guiHeight, snapshot, ready, blocks, accent,
				practiceWanted, practiceHere, showStatus, showReadiness, client.crosshairPickEntity);
	}

	/**
	 * Draws the Critical Indicator badge at the chosen place around the
	 * crosshair. It is filled with the Indicator Color when a critical hit is
	 * possible and dim otherwise.
	 */
	private void drawIndicator(GuiGraphics graphics, Font font, int guiWidth, int guiHeight, boolean ready, int accent) {
		String text = ready ? "CRIT READY" : "NO CRIT";
		int paddingX = 4;
		int paddingY = 3;
		int width = font.width(text) + paddingX * 2;
		int height = font.lineHeight + paddingY * 2;
		int centerX = guiWidth / 2;
		int centerY = guiHeight / 2;
		int x;
		int y;

		switch (this.indicatorPosition.get()) {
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

		if (ready) {
			graphics.fill(x, y, x + width, y + height, accent);
			graphics.drawString(font, text, x + paddingX, y + paddingY, DARK_TEXT, false);
		} else {
			graphics.fill(x, y, x + width, y + height, INDICATOR_BACKGROUND);
			graphics.drawString(font, text, x + paddingX, y + paddingY, MUTED, true);
		}
	}

	/**
	 * Draws the timing bar under the crosshair. The bar shows the attack
	 * cooldown charge and a mark at the 90% the game needs. It turns the
	 * Indicator Color when a critical hit is possible right now, yellow when
	 * the meter is charged but another rule blocks the critical hit, and gray
	 * while the meter is still charging.
	 */
	private void drawTimingBar(GuiGraphics graphics, Font font, int guiWidth, int guiHeight, CritState snapshot,
			boolean ready, int accent) {
		int centerX = guiWidth / 2;
		int x = centerX - TIMING_BAR_WIDTH / 2;
		int y = guiHeight / 2 + TIMING_BAR_TOP;

		graphics.fill(x - 1, y - 1, x + TIMING_BAR_WIDTH + 1, y + TIMING_BAR_HEIGHT + 1, TIMING_BAR_BACKGROUND);
		int fillWidth = Math.round(TIMING_BAR_WIDTH * snapshot.attackStrength());
		int fillColor = ready ? accent : snapshot.attackReady() ? WAIT : MUTED;

		if (fillWidth > 0) {
			graphics.fill(x, y, x + Math.min(TIMING_BAR_WIDTH, fillWidth), y + TIMING_BAR_HEIGHT, fillColor);
		}

		int markX = x + Math.round(TIMING_BAR_WIDTH * CritState.READY_ATTACK_STRENGTH);
		graphics.fill(markX, y - 2, markX + 1, y + TIMING_BAR_HEIGHT + 2, TIMING_MARK);

		String label = ready ? "ATTACK NOW" : snapshot.attackReady() ? "CHARGED" : "CHARGING";
		int labelColor = ready ? accent : snapshot.attackReady() ? WAIT : MUTED;
		graphics.drawCenteredString(font, label, centerX, y + TIMING_BAR_HEIGHT + TIMING_LABEL_GAP, labelColor);
	}

	private void drawPanel(GuiGraphics graphics, Font font, int guiWidth, int guiHeight, CritState snapshot,
			boolean ready, List<CritState.Block> blocks, int accent, boolean practiceWanted, boolean practiceHere,
			boolean showStatus, boolean showReadiness, Entity crosshairTarget) {
		List<String> lines = new ArrayList<>();
		List<Integer> colors = new ArrayList<>();

		lines.add(practiceHere ? "Criticals - Practice" : "Criticals");
		colors.add(accent);

		if (practiceHere) {
			this.addPracticeLines(lines, colors, snapshot, crosshairTarget, accent, showReadiness);
		} else {
			if (practiceWanted) {
				lines.add("Practice needs singleplayer");
				colors.add(WAIT);
			}

			if (showStatus) {
				lines.add("Status: " + statusLabel(snapshot, blocks));
				colors.add(ready ? accent : TEXT);
				lines.add("Crit Available: " + (ready ? "Yes" : "No"));
				colors.add(ready ? accent : MUTED);
				lines.add("Fall Distance: " + String.format(Locale.ROOT, "%.2f blocks", snapshot.fallDistance()));
				colors.add(TEXT);
				lines.add("Vertical Velocity: " + String.format(Locale.ROOT, "%.2f b/t", snapshot.verticalVelocity()));
				colors.add(TEXT);
				lines.add("Attack Cooldown: " + snapshot.attackPercent() + "%");
				colors.add(TEXT);
				lines.add(ready ? "Opportunity: CRIT NOW" : "Opportunity: None");
				colors.add(ready ? accent : DIM);
			}

			if (showReadiness) {
				lines.add("Attack Readiness: " + readinessBar(snapshot) + " " + snapshot.attackPercent() + "%");
				colors.add(ready ? accent : snapshot.attackReady() ? WAIT : TEXT);
			}
		}

		this.drawPanelBox(graphics, font, guiWidth, guiHeight, lines, colors, accent);
	}

	/**
	 * Practice panel lines. Practice always follows Minecraft's own rules, so
	 * the checklist and the Crit-ready counter match what the singleplayer
	 * server checks.
	 */
	private void addPracticeLines(List<String> lines, List<Integer> colors, CritState snapshot, Entity target,
			int accent, boolean showReadiness) {
		boolean practiceReady = this.evaluate(snapshot, true, target).isEmpty();

		addFact(lines, colors, "Airborne", snapshot.airborne(), true);
		addFact(lines, colors, "Falling", snapshot.falling(), true);
		addFact(lines, colors, "Sprinting", snapshot.sprinting(), false);
		addFact(lines, colors, "Climbing", snapshot.climbing(), false);

		String water = snapshot.inWater() ? (snapshot.swimming() ? "Yes (swimming)" : "Yes") : "No";
		lines.add("In water: " + water);
		colors.add(snapshot.inWater() ? BAD : GOOD);

		addFact(lines, colors, "Blindness", snapshot.blinded(), false);
		addFact(lines, colors, "In vehicle", snapshot.passenger(), false);
		addFact(lines, colors, "Cooldown above 90%", snapshot.attackReady(), true);

		lines.add("Fall Distance: " + String.format(Locale.ROOT, "%.2f blocks", snapshot.fallDistance()));
		colors.add(TEXT);
		lines.add("Vertical Velocity: " + String.format(Locale.ROOT, "%.2f b/t", snapshot.verticalVelocity()));
		colors.add(TEXT);

		if (showReadiness) {
			lines.add("Attack Readiness: " + readinessBar(snapshot) + " " + snapshot.attackPercent() + "%");
			colors.add(practiceReady ? accent : snapshot.attackReady() ? WAIT : TEXT);
		}

		lines.add("Attacks: " + this.practiceAttacks + "   Crit-ready: " + this.practiceCrits);
		colors.add(TEXT);

		if (this.practiceAttacks == 0L) {
			lines.add("Last attack: none yet");
			colors.add(DIM);
		} else {
			lines.add("Last attack: " + this.lastAttack);
			colors.add(this.lastAttackOk ? GOOD : BAD);
		}

		lines.add(practiceReady ? "Opportunity: CRIT NOW" : "Opportunity: None");
		colors.add(practiceReady ? accent : DIM);
	}

	/**
	 * Adds a checklist line such as "Sprinting: No". The value is the fact the
	 * player sees; the color says whether the rule allows a critical hit.
	 */
	private static void addFact(List<String> lines, List<Integer> colors, String label, boolean active,
			boolean goodWhenActive) {
		lines.add(label + ": " + (active ? "Yes" : "No"));
		colors.add(active == goodWhenActive ? GOOD : BAD);
	}

	private static String statusLabel(CritState snapshot, List<CritState.Block> blocks) {
		if (blocks.isEmpty()) {
			return "Crit ready";
		}

		CritState.Block first = blocks.get(0);

		if (first == CritState.Block.COOLDOWN) {
			return "Cooling down (" + snapshot.attackPercent() + "%)";
		}

		return first.getLabel();
	}

	private static String readinessBar(CritState snapshot) {
		int filled = Math.max(0, Math.min(READINESS_CELLS, (int) Math.round(snapshot.attackStrength() * READINESS_CELLS)));
		StringBuilder bar = new StringBuilder(READINESS_CELLS + 2);
		bar.append('[');

		for (int cell = 0; cell < READINESS_CELLS; cell++) {
			bar.append(cell < filled ? '#' : '-');
		}

		return bar.append(']').toString();
	}

	private void drawPanelBox(GuiGraphics graphics, Font font, int guiWidth, int guiHeight, List<String> lines,
			List<Integer> colors, int accent) {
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
}
