package com.example.customclient.mod.builtin;

import com.example.customclient.conflict.ConflictGroup;
import com.example.customclient.conflict.RotationLock;

import java.util.List;

import com.example.customclient.combat.AttackEvents;
import com.example.customclient.combat.CombatTargets;
import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.setting.BooleanSetting;
import com.example.customclient.setting.ModeSetting;
import com.example.customclient.setting.ModuleEnabledSetting;
import com.example.customclient.setting.NumberSetting;
import com.example.customclient.setting.Setting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * Spear Lunge: a timed forward velocity burst for close-to-mid-range Mace
 * fights. When a lunge starts, the module turns your pitch toward the target
 * (with Align Pitch on) and sets your horizontal speed toward the target
 * direction to Lunge Strength / Velocity. Your yaw stays as it is. The
 * vertical speed stays as it is, so a jump or fall is not changed.
 *
 * <p>Activation Mode picks the trigger. <b>Keybind</b>: a press of the module
 * key starts a lunge. In this mode the key is a trigger, not an on/off switch:
 * the first press also turns the module on, and the module stays on until you
 * turn it off from the ClickGUI or the mod HUD. The key's mode in the Keybinds
 * tab is bypassed in this activation mode. <b>On Attack</b>: an outgoing
 * attack on a living entity inside Trigger Range starts a lunge, through
 * {@link AttackEvents}; the client aim and velocity are set before the attack
 * runs, and the new rotation goes to the server with the next movement
 * packet. <b>Auto In Range</b>: a lunge starts when a target comes
 * inside Trigger Range. It does not repeat while the same target stays in
 * range; the target must leave and come back, or change, before another
 * automatic lunge can start.
 *
 * <p>A target is the living entity under your crosshair inside Trigger Range,
 * or the nearest visible living entity in front of you inside Trigger Range,
 * within a 60 degree cone around your look direction. On Attack uses the
 * attacked entity. With no target, Keybind lunges along your look direction.
 * Only While Holding Mace limits every trigger to a Mace in your main hand.
 * Cooldown sets the minimum time between two lunges, so a held key or an Auto
 * In Range target does not cause a lunge every tick.
 *
 * <p>An open screen, a loading overlay, death or disabling the module cancels
 * a pending lunge and the automatic range latch at once. A velocity burst
 * that already started is left to normal game movement. All settings use the
 * normal {@link ClientMod} settings and are saved in the config.
 */
public final class SpearLungeMod extends ClientMod {
	public static final String ID = "spear_lunge";

	public static final String ACTIVATION_KEYBIND = "Keybind";
	public static final String ACTIVATION_ON_ATTACK = "On Attack";
	public static final String ACTIVATION_AUTO_RANGE = "Auto In Range";

	private static final String GROUP_GENERAL = "General";

	private final ModuleEnabledSetting enabledSetting = this.add(new ModuleEnabledSetting(
			"enabled", "Enable Spear Lunge",
			"Turn Spear Lunge on or off. The card header, the mod row and the hotkey switch the same thing.",
			this::isEnabled, this::setEnabled), GROUP_GENERAL);
	private final ModeSetting activationMode = this.add(new ModeSetting(
			"activation_mode", "Activation Mode",
			"Keybind: press the module key to lunge. In this mode the key is a trigger and does not turn the module "
					+ "off, and its mode in the Keybinds tab is bypassed. On Attack: lunge with your attack on a living "
					+ "target inside Trigger Range. Auto In Range: lunge when a target comes inside Trigger Range; the "
					+ "target must leave and come back, or change, before the next automatic lunge.",
			List.of(ACTIVATION_KEYBIND, ACTIVATION_ON_ATTACK, ACTIVATION_AUTO_RANGE), ACTIVATION_AUTO_RANGE),
			GROUP_GENERAL);
	private final NumberSetting triggerRange = this.add(new NumberSetting(
			"trigger_range", "Trigger Range",
			"Distance in blocks to a target that allows a lunge. 1 block = 1 meter in the world.",
			1.0, 16.0, 0.5, 4.0, " blocks"), GROUP_GENERAL);
	private final NumberSetting lungeStrength = this.add(new NumberSetting(
			"lunge_strength", "Lunge Strength / Velocity",
			"Forward speed of the lunge toward the target direction, in blocks per tick. 1 block per tick is 20 "
					+ "blocks per second. Your vertical speed is not changed.",
			0.1, 3.0, 0.05, 0.8, " blocks/tick"), GROUP_GENERAL);
	private final BooleanSetting alignPitch = this.add(new BooleanSetting(
			"align_pitch", "Align Pitch",
			"Turn your pitch toward the target when a lunge starts, so the strike lines up vertically. Your yaw, "
					+ "and your look with no target, stay as they are.",
			true), GROUP_GENERAL);
	private final NumberSetting cooldown = this.add(new NumberSetting(
			"cooldown", "Cooldown",
			"Minimum game ticks between two lunges. 20 ticks = 1 second, 1 tick = 50 ms.",
			1.0, 200.0, 1.0, 20.0, " ticks"), GROUP_GENERAL);
	private final BooleanSetting onlyWhileHoldingMace = this.add(new BooleanSetting(
			"only_holding_mace", "Only While Holding Mace",
			"Lunge only while a Mace is in your main hand. When off, any held item allows a lunge.",
			true), GROUP_GENERAL);

	/** Ticks left before the next lunge may start. */
	private int cooldownTicks;
	/** True after a Keybind activation press, until the next tick starts the lunge. */
	private boolean pendingKeybindLunge;
	/** True after Auto In Range started a lunge for the current target. */
	private boolean autoLatched;
	/** Entity id of the target Auto In Range has latched, or -1. */
	private int autoTargetId = -1;

	public SpearLungeMod() {
		super(ID, "Spear Lunge",
				"Lunges forward with a timed burst and lines up a Mace strike on a close target.",
				ModCategory.MACE);
		this.addConflictGroups(ConflictGroup.SPEAR_LUNGE);
		AttackEvents.register(this::onAttack);
	}

	@Override
	public void onEnable() {
		this.cancelLunge();
		this.cooldownTicks = 0;
	}

	@Override
	public void onDisable() {
		this.cancelLunge();
		this.cooldownTicks = 0;
	}

	@Override
	protected void onSettingChanged(Setting<?> setting) {
		if (setting == this.activationMode) {
			this.cancelLunge();
		}
	}

	/**
	 * Uses the module key as a lunge trigger in Keybind activation mode. The
	 * first press also turns the module on, and the click is used so the key's
	 * mode in the Keybinds tab does not run. Other modes use the normal key bind
	 * behavior.
	 */
	@Override
	public boolean onKeybindClick(Minecraft client) {
		if (ElytraMacingMod.isOrchestrating()) {
			return false;
		}

		if (!ACTIVATION_KEYBIND.equals(this.activationMode.get())) {
			return false;
		}

		if (!this.isEnabled()) {
			this.setEnabled(true);
		}

		this.pendingKeybindLunge = true;
		return true;
	}

	/**
	 * Called by {@link AttackEvents} at the start of an attack. In On Attack
	 * mode, an attack on a living target inside Trigger Range starts a lunge
	 * toward that target. The client aim changes before the attack runs; the
	 * new rotation goes to the server with the next movement packet.
	 */
	private void onAttack(Player attacker, Entity target) {
		if (!(attacker instanceof LocalPlayer player) || !this.isEnabled() || ElytraMacingMod.isOrchestrating()
				|| !ACTIVATION_ON_ATTACK.equals(this.activationMode.get())) {
			return;
		}

		Minecraft client = Minecraft.getInstance();

		if (!this.canWork(client, player)) {
			return;
		}

		if (!(target instanceof LivingEntity living) || !CombatTargets.isValidTarget(player, living)) {
			return;
		}

		if (CombatTargets.centerDistance(player, living) > this.triggerRange.get() || !this.canLungeNow(player)) {
			return;
		}

		this.lunge(player, living);
	}

	@Override
	public void onTick(Minecraft client) {
		if (this.cooldownTicks > 0) {
			this.cooldownTicks--;
		}

		if (ElytraMacingMod.isOrchestrating()) {
			this.cancelLunge();
			return;
		}

		LocalPlayer player = client.player;

		if (!this.canWork(client, player)) {
			this.cancelLunge();
			return;
		}

		String mode = this.activationMode.get();

		if (ACTIVATION_KEYBIND.equals(mode)) {
			if (!this.pendingKeybindLunge) {
				return;
			}

			this.pendingKeybindLunge = false;

			if (!this.canLungeNow(player)) {
				return;
			}

			LivingEntity target = CombatTargets.findCrosshairOrFrontTarget(client, player, this.triggerRange.get());
			this.lunge(player, target);
			return;
		}

		if (ACTIVATION_AUTO_RANGE.equals(mode)) {
			this.tickAutoRange(client, player);
		}
	}

	/** Cancels a pending standalone lunge when a coordinated dive takes over. */
	public void yieldForOrchestration() {
		this.cancelLunge();
	}

	/** Counts down the cooldown while the coordinator drives this module and its own onTick is off. */
	public void tickOrchestratedCooldown() {
		if (this.cooldownTicks > 0) {
			this.cooldownTicks--;
		}
	}

	/** Trigger Range in blocks used by the Elytra Macing coordinator. */
	public double orchestratedRange() {
		return this.triggerRange.get();
	}

	/** Applies one forward velocity burst toward the target for the Elytra Macing coordinator. */
	public boolean orchestratedLunge(LocalPlayer player, LivingEntity target) {
		if (player == null || target == null || !this.canLungeNow(player)) {
			return false;
		}

		this.lunge(player, target);
		return true;
	}

	/** Starts one automatic lunge when a target comes inside Trigger Range. */
	private void tickAutoRange(Minecraft client, LocalPlayer player) {
		LivingEntity target = CombatTargets.findCrosshairOrFrontTarget(client, player, this.triggerRange.get());

		if (target == null) {
			this.autoLatched = false;
			this.autoTargetId = -1;
			return;
		}

		if (target.getId() != this.autoTargetId) {
			this.autoTargetId = target.getId();
			this.autoLatched = false;
		}

		if (this.autoLatched || !this.canLungeNow(player)) {
			return;
		}

		this.lunge(player, target);
		this.autoLatched = true;
	}

	/** Applies the pitch aim and forward velocity burst, then starts the cooldown. */
	private void lunge(LocalPlayer player, LivingEntity target) {
		if (this.alignPitch.get() && target != null) {
			alignPitchToward(player, target);
		}

		Vec3 direction = horizontalDirection(player, target);
		double strength = this.lungeStrength.get();
		Vec3 motion = player.getDeltaMovement();
		player.setDeltaMovement(direction.x * strength, motion.y, direction.z * strength);

		this.cooldownTicks = (int) Math.round(this.cooldown.get());
	}

	/** Turns pitch toward the target so the strike lines up vertically. */
	private static void alignPitchToward(LocalPlayer player, LivingEntity target) {
		Vec3 eye = player.getEyePosition();
		Vec3 point = target.getBoundingBox().getCenter();
		double dx = point.x - eye.x;
		double dy = point.y - eye.y;
		double dz = point.z - eye.z;
		double horizontal = Math.sqrt(dx * dx + dz * dz);

		if (dy * dy + horizontal * horizontal < 1.0E-6) {
			return;
		}

		float pitch = (float) Math.toDegrees(-Math.atan2(dy, horizontal));

		if (!RotationLock.claim(ID, RotationLock.PRIORITY_SPEAR_LUNGE)) {
			return;
		}

		player.setXRot((float) Math.clamp(pitch, -90.0, 90.0));
	}

	/**
	 * Horizontal unit vector toward the target, or along the look direction when
	 * there is no target. A straight up or down look uses the yaw direction.
	 */
	private static Vec3 horizontalDirection(LocalPlayer player, LivingEntity target) {
		double dx = target == null ? 0.0 : target.getX() - player.getX();
		double dz = target == null ? 0.0 : target.getZ() - player.getZ();
		double length = Math.sqrt(dx * dx + dz * dz);

		if (length < 1.0E-4) {
			Vec3 look = player.getLookAngle();
			dx = look.x;
			dz = look.z;
			length = Math.sqrt(dx * dx + dz * dz);
		}

		if (length < 1.0E-4) {
			double yaw = Math.toRadians(player.getYRot());
			return new Vec3(-Math.sin(yaw), 0.0, Math.cos(yaw));
		}

		return new Vec3(dx / length, 0.0, dz / length);
	}

	private boolean canLungeNow(LocalPlayer player) {
		if (this.cooldownTicks > 0) {
			return false;
		}

		return !this.onlyWhileHoldingMace.get() || player.getMainHandItem().is(Items.MACE);
	}

	private boolean canWork(Minecraft client, LocalPlayer player) {
		return player != null && client.player == player && client.level != null && client.gameMode != null
				&& client.options != null && client.screen == null && client.getOverlay() == null
				&& player.isAlive() && !player.isDeadOrDying() && !player.isSpectator();
	}

	/** Cancels a pending lunge and forgets the automatic range latch. */
	private void cancelLunge() {
		this.pendingKeybindLunge = false;
		this.autoLatched = false;
		this.autoTargetId = -1;
	}
}
