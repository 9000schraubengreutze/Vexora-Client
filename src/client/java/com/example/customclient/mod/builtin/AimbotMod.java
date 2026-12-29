package com.example.customclient.mod.builtin;

import com.example.customclient.conflict.ConflictGroup;
import com.example.customclient.conflict.RotationLock;

import java.util.Arrays;
import java.util.List;

import com.example.customclient.combat.AimMode;
import com.example.customclient.combat.AimPoint;
import com.example.customclient.combat.CombatTargets;
import com.example.customclient.combat.Friends;
import com.example.customclient.combat.TargetCandidate;
import com.example.customclient.combat.TargetPriority;
import com.example.customclient.combat.Weapons;
import com.example.customclient.gui.AimbotOverlay;
import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.setting.BooleanSetting;
import com.example.customclient.setting.ModeSetting;
import com.example.customclient.setting.ModuleEnabledSetting;
import com.example.customclient.setting.NumberSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Aimbot / Aim Assist: turns the camera toward one target in range. It never
 * attacks: the player still clicks to hit.
 *
 * <p>Every tick the module picks a target inside the aim range and FOV cone,
 * optionally locks it, tracks the target's movement, predicts where it will be
 * and moves the player's rotation toward the chosen aim point with the
 * selected aim mode. Disabling the mod stops all rotation at once, so the
 * mouse has full control again.
 */
public final class AimbotMod extends ClientMod {
	public static final String ID = "aimbot";

	private static final String GROUP_TARGETING = "Targeting";
	private static final String GROUP_AIMING = "Aiming";
	private static final String GROUP_PREDICTION = "Prediction";
	private static final String GROUP_LOCK = "Target Lock";
	private static final String GROUP_VISUALS = "Visuals";

	/** Prediction lead is fully applied at this distance in blocks and reduced closer in. */
	private static final double PREDICTION_FULL_DISTANCE = 6.0;
	/** Caps the lead offset, so a very fast target cannot pull the aim far off. */
	private static final double MAX_LEAD = 6.0;
	/** Position jump per tick above 8 blocks is treated as a teleport, not movement. */
	private static final double TELEPORT_DISTANCE_SQR = 64.0;
	/** Downward speed added per tick in the air: the arc of a jump or a fall, in blocks per tick squared. */
	private static final double GRAVITY = 0.08;
	/** Prediction lead is multiplied by this for a few ticks after the target changes direction. */
	private static final double DIRECTION_CHANGE_DAMP = 0.4;
	/** Ticks the lead stays damped after a direction change is detected. */
	private static final int DIRECTION_CHANGE_TICKS = 3;
	/** Horizontal speed squared that counts as the player moving: 0.05 blocks per tick. */
	private static final double MOVE_SPEED_SQR = 0.0025;

	private final ModuleEnabledSetting enabledSetting = this.add(new ModuleEnabledSetting(
			"enabled", "Enable Aimbot", "Turn Aimbot on or off. The card header shows the same switch.",
			this::isEnabled, this::setEnabled));

	// ----- Targeting -----
	private final NumberSetting aimRange = this.add(new NumberSetting(
			"aim_range", "Target Range", "How far away, in blocks, Aimbot looks for targets.",
			2.0, 16.0, 0.5, 6.0), GROUP_TARGETING);
	private final BooleanSetting targetPlayers = this.add(new BooleanSetting(
			"target_players", "Target Players", "Aim at other players.", true), GROUP_TARGETING);
	private final BooleanSetting targetMobs = this.add(new BooleanSetting(
			"target_mobs", "Target Mobs", "Aim at mobs, such as zombies, skeletons, villagers and golems.", true),
			GROUP_TARGETING);
	private final BooleanSetting targetAnimals = this.add(new BooleanSetting(
			"target_animals", "Target Animals", "Aim at animals, fish, squid, dolphins and bats.", false),
			GROUP_TARGETING);
	private final BooleanSetting ignoreFriends = this.add(new BooleanSetting(
			"ignore_friends", "Ignore Friends", "Skip players on your friend list. Manage it with /customclient friends.", true),
			GROUP_TARGETING);
	private final BooleanSetting ignoreTeammates = this.add(new BooleanSetting(
			"ignore_teammates", "Ignore Teammates", "Skip players and mobs on your scoreboard team.", true),
			GROUP_TARGETING);
	private final BooleanSetting ignoreInvisible = this.add(new BooleanSetting(
			"ignore_invisible", "Ignore Invisible Entities", "Skip entities you cannot see, such as invisible players.", true),
			GROUP_TARGETING);
	private final BooleanSetting ignoreDead = this.add(new BooleanSetting(
			"ignore_dead", "Ignore Dead Entities", "Skip entities that are dying or dead.", true), GROUP_TARGETING);
	private final ModeSetting priority = this.add(new ModeSetting(
			"target_priority", "Target Priority",
			"How Aimbot picks one target when several are in view. Health compares current health points. "
					+ "Crosshair Priority picks the target under your crosshair first. Threat Priority picks hostile mobs "
					+ "first, then players, then other mobs, then animals. Manual Priority uses the numbers below. "
					+ "Ties go to the closer target.",
			Arrays.stream(TargetPriority.values()).map(TargetPriority::displayName).toList(),
			TargetPriority.CLOSEST.displayName()), GROUP_TARGETING);
	private final NumberSetting playerPriority = this.add(new NumberSetting(
			"player_priority", "Player Priority", "Manual Priority for players. The highest number wins.",
			0.0, 10.0, 1.0, 3.0), GROUP_TARGETING);
	private final NumberSetting mobPriority = this.add(new NumberSetting(
			"mob_priority", "Mob Priority", "Manual Priority for mobs. The highest number wins.",
			0.0, 10.0, 1.0, 2.0), GROUP_TARGETING);
	private final NumberSetting animalPriority = this.add(new NumberSetting(
			"animal_priority", "Animal Priority", "Manual Priority for animals. The highest number wins.",
			0.0, 10.0, 1.0, 1.0), GROUP_TARGETING);
	private final NumberSetting switchDelay = this.add(new NumberSetting(
			"switch_delay", "Target Switching Delay",
			"Seconds before the module may switch from one valid target to another. Lost or invalid targets are replaced at once.",
			0.0, 5.0, 0.1, 0.5), GROUP_TARGETING);

	// ----- Aiming -----
	private final ModeSetting aimMode = this.add(new ModeSetting(
			"aim_mode", "Aim Mode",
			"Perfect Lock keeps the crosshair on the target every tick. Smooth eases the camera to the target. "
					+ "Adaptive speeds up for far, moving or airborne targets. Predictive turns at a rate that follows "
					+ "target movement and the active lead. Hybrid is a smooth, movement-aware turn that lands exactly "
					+ "when close.",
			Arrays.stream(AimMode.values()).map(AimMode::displayName).toList(),
			AimMode.SMOOTH.displayName()), GROUP_AIMING);
	private final NumberSetting horizontalStrength = this.add(new NumberSetting(
			"horizontal_strength", "Horizontal Strength",
			"Share of the horizontal turn applied each tick. 1.00 is the full step.",
			0.1, 1.0, 0.05, 1.0), GROUP_AIMING);
	private final NumberSetting verticalStrength = this.add(new NumberSetting(
			"vertical_strength", "Vertical Strength",
			"Share of the vertical turn applied each tick. 1.00 is the full step.",
			0.1, 1.0, 0.05, 1.0), GROUP_AIMING);
	private final NumberSetting aimSpeed = this.add(new NumberSetting(
			"aim_speed", "Rotation Speed", "How fast the camera turns toward the target. Higher is faster.",
			1.0, 20.0, 0.5, 6.0), GROUP_AIMING);
	private final NumberSetting horizontalSmoothing = this.add(new NumberSetting(
			"horizontal_smoothing", "Horizontal Smoothing",
			"Extra smoothing for left and right turns. Higher is slower and smoother.",
			1.0, 10.0, 0.5, 3.0), GROUP_AIMING);
	private final NumberSetting verticalSmoothing = this.add(new NumberSetting(
			"vertical_smoothing", "Vertical Smoothing",
			"Extra smoothing for up and down turns. Higher is slower and smoother.",
			1.0, 10.0, 0.5, 3.0), GROUP_AIMING);
	private final ModeSetting targetPoint = this.add(new ModeSetting(
			"target_point", "Target Point", "Where on the target to aim: the eyes, the chest or the lower body.",
			Arrays.stream(AimPoint.values()).map(AimPoint::displayName).toList(),
			AimPoint.HEAD.displayName()), GROUP_AIMING);
	private final NumberSetting maxRotationSpeed = this.add(new NumberSetting(
			"max_rotation_speed", "Maximum Rotation Speed",
			"Most degrees the camera may turn in one tick. Caps every aim mode.",
			5.0, 360.0, 5.0, 360.0), GROUP_AIMING);
	private final NumberSetting fov = this.add(new NumberSetting(
			"fov", "Field of View (FOV)",
			"Targets outside this view cone around your crosshair are ignored, in degrees. 360 covers the whole view.",
			10.0, 360.0, 5.0, 70.0), GROUP_AIMING);
	private final BooleanSetting onlyAttack = this.add(new BooleanSetting(
			"only_attack", "Only Aim When Holding Attack", "Turn the camera only while you hold the attack button.", false),
			GROUP_AIMING);
	private final BooleanSetting onlyWeapon = this.add(new BooleanSetting(
			"only_weapon", "Only Aim When Holding a Weapon",
			"Turn the camera only while a weapon is in your main hand: a sword, axe, spear, mace, trident, bow or crossbow.",
			false), GROUP_AIMING);
	private final BooleanSetting requireMouse = this.add(new BooleanSetting(
			"require_mouse", "Require Mouse Button", "Turn the camera only while you hold attack or use.", false),
			GROUP_AIMING);

	// ----- Prediction -----
	private final BooleanSetting prediction = this.add(new BooleanSetting(
			"prediction", "Enable Prediction", "Lead moving targets so the crosshair aims where they are going.", true),
			GROUP_PREDICTION);
	private final BooleanSetting horizontalPrediction = this.add(new BooleanSetting(
			"horizontal_prediction", "Horizontal Prediction", "Predict left and right, forward and backward movement.", true),
			GROUP_PREDICTION);
	private final BooleanSetting verticalPrediction = this.add(new BooleanSetting(
			"vertical_prediction", "Vertical Prediction", "Predict up and down movement while the target is in the air.", true),
			GROUP_PREDICTION);
	private final NumberSetting predictionStrength = this.add(new NumberSetting(
			"prediction_strength", "Prediction Strength",
			"Ticks of lead for targets 6 or more blocks away. Closer targets get less lead.",
			0.0, 10.0, 0.5, 2.0), GROUP_PREDICTION);
	private final BooleanSetting jumpPrediction = this.add(new BooleanSetting(
			"jump_prediction", "Jump Prediction", "Predict the upward arc when the target jumps.", true),
			GROUP_PREDICTION);
	private final BooleanSetting fallPrediction = this.add(new BooleanSetting(
			"fall_prediction", "Fall Prediction", "Predict the downward arc when the target falls.", true),
			GROUP_PREDICTION);
	private final BooleanSetting strafingPrediction = this.add(new BooleanSetting(
			"strafing_prediction", "Strafing Prediction",
			"Predict sideways movement. Turn off to predict only movement along the target's facing direction.", true),
			GROUP_PREDICTION);

	// ----- Target Lock -----
	private final BooleanSetting targetLock = this.add(new BooleanSetting(
			"target_lock", "Enable Target Lock",
			"Lock one target and keep it until it becomes invalid or leaves range. Turn off to follow the best target by priority every tick.",
			true), GROUP_LOCK);
	private final NumberSetting lockPersistence = this.add(new NumberSetting(
			"lock_persistence", "Lock Persistence",
			"Seconds the lock stays on a target that is briefly dead, hidden or out of range. 0 drops the target at once.",
			0.0, 5.0, 0.1, 0.8), GROUP_LOCK);
	private final BooleanSetting autoSwitch = this.add(new BooleanSetting(
			"auto_switch", "Automatic Target Switching",
			"Pick the best new target by itself when the locked target dies, despawns or leaves range. Turn off to stop after a target is lost; toggle the mod off and on to lock again.",
			true), GROUP_LOCK);
	private final BooleanSetting maintainLockMoving = this.add(new BooleanSetting(
			"maintain_lock_moving", "Maintain Lock During Movement",
			"Keep the lock while you move. Turn off to aim only while you stand still.",
			true), GROUP_LOCK);
	private final BooleanSetting lockIndicator = this.add(new BooleanSetting(
			"lock_indicator", "Lock Indicator", "Show a LOCK tag next to the target label while the target is locked.", true),
			GROUP_LOCK);

	// ----- Visuals -----
	private final BooleanSetting highlight = this.add(new BooleanSetting(
			"render_highlight", "Highlight Target", "Draw a box around the selected target.", true), GROUP_VISUALS);
	private final BooleanSetting showName = this.add(new BooleanSetting(
			"render_name", "Show Target Name", "Show the target's name next to it.", true), GROUP_VISUALS);
	private final BooleanSetting showDistance = this.add(new BooleanSetting(
			"render_distance", "Show Target Distance", "Show how far away the target is, in blocks.", true), GROUP_VISUALS);
	private final BooleanSetting showHealth = this.add(new BooleanSetting(
			"render_health", "Show Target Health", "Show the target's current health next to it.", true), GROUP_VISUALS);
	private final BooleanSetting showTargetPoint = this.add(new BooleanSetting(
			"show_target_point", "Show Target Point", "Show which target point (Head, Chest or Body) Aimbot aims at.", true),
			GROUP_VISUALS);
	private final BooleanSetting indicator = this.add(new BooleanSetting(
			"render_indicator", "Target Indicator", "Draw a small cross where Aimbot aims.", true), GROUP_VISUALS);
	private final ModeSetting indicatorColor = this.add(new ModeSetting(
			"indicator_color", "Indicator Color",
			"Color of the highlight box, indicator, text and target information.",
			AimbotOverlay.colorNames(), "Red"), GROUP_VISUALS);
	private final ModeSetting lockColor = this.add(new ModeSetting(
			"lock_color", "Lock Indicator Color", "Color of the LOCK tag on the locked target.",
			AimbotOverlay.colorNames(), "Yellow"), GROUP_VISUALS);

	private LivingEntity target;
	private Vec3 leadOffset = Vec3.ZERO;
	private Vec3 velocity = Vec3.ZERO;
	private Vec3 lastPosition = Vec3.ZERO;
	private boolean hasLastPosition;
	/** Ticks the held target has failed the checks and stays locked by Lock Persistence. */
	private int lostTicks;
	/** Ticks since the target last changed. Limits how often the target may change. */
	private int ticksSinceSwitch;
	/** Ticks the prediction lead stays damped after the target changed direction. */
	private int directionChangeTicks;
	/** Set when a target is lost while Automatic Target Switching is off. */
	private boolean stopped;

	public AimbotMod() {
		super(ID, "Aimbot", "Turns your camera toward targets in range. It never attacks: you still click to hit.",
				ModCategory.COMBAT);
		this.addConflictGroups(ConflictGroup.ROTATION_CONTROL);
	}

	@Override
	public void onEnable() {
		this.clearTarget(false);
		this.stopped = false;
		this.ticksSinceSwitch = 0;
	}

	@Override
	public void onDisable() {
		// Stop at once. The next tick no longer changes the rotation, so the
		// mouse has full control of the camera again.
		this.clearTarget(false);
		this.stopped = false;
	}

	@Override
	public void onTick(Minecraft client) {
		LocalPlayer player = client.player;

		if (player == null || client.level == null) {
			this.clearTarget(false);
			return;
		}

		// Do not aim while a menu, chat, loading overlay or the mod HUD is open, or when the player cannot act.
		if (client.screen != null || client.getOverlay() != null || player.isSpectator() || !player.isAlive()) {
			this.clearTarget(false);
			return;
		}

		// Maintain Lock During Movement: when off, let go of the target while the player moves.
		if (!this.maintainLockMoving.get() && isPlayerMoving(player)) {
			this.clearTarget(false);
			return;
		}

		if (this.ticksSinceSwitch < Integer.MAX_VALUE) {
			this.ticksSinceSwitch++;
		}

		if (this.autoSwitch.get()) {
			this.stopped = false;
		}

		Vec3 eye = player.getEyePosition();
		Vec3 look = player.getLookAngle();
		double range = this.aimRange.get();
		TargetCandidate current = null;

		// Check the held target. A target that is gone, out of range or filtered out
		// stays locked for the Lock Persistence time, then it is dropped.
		if (this.target != null) {
			if (this.target.level() != client.level || this.target.isRemoved()) {
				this.clearTarget(true);
			} else if (!this.passesFilters(player, this.target)) {
				this.lostTicks++;

				if (this.lostTicks > this.persistenceTicks()) {
					this.clearTarget(true);
				}
			} else {
				current = this.makeCandidate(player, this.target, eye, look, range, false);

				if (current == null && ++this.lostTicks > this.persistenceTicks()) {
					// Out of range for longer than the Lock Persistence time.
					this.clearTarget(true);
				}
			}
		}

		TargetCandidate chosen = current;

		if (this.target == null) {
			// No held target: lock the best new one, unless automatic switching was turned off.
			if (!this.stopped) {
				chosen = this.findBest(client, player, eye, look, range, null);
			}
		} else if (chosen != null && !this.targetLock.get() && this.ticksSinceSwitch >= this.switchDelayTicks()) {
			// Without a target lock, follow the best target by priority, but never
			// faster than the Target Switching Delay allows.
			TargetPriority mode = TargetPriority.fromDisplayName(this.priority.get());
			TargetCandidate best = this.findBest(client, player, eye, look, range, this.target);

			if (best != null && mode.isBetter(best, chosen) && !mode.isTied(best, chosen)) {
				chosen = best;
			}
		}

		if (chosen == null) {
			// A held target may still be inside its Lock Persistence time.
			return;
		}

		LivingEntity previous = this.target;
		boolean hadGap = this.lostTicks > 0;
		this.target = chosen.entity();
		this.lostTicks = 0;
		this.updateTracking(previous, hadGap);

		if (this.target != previous) {
			this.ticksSinceSwitch = 0;
		}

		Vec3 point = chosen.aimPoint();
		Vec3 lead = this.leadOffset(this.target, point, eye);
		this.leadOffset = lead;

		// The target and the overlay stay active while a gate blocks rotation.
		if (this.canAim(client, player)) {
			this.applyAim(player, point, lead);
		}
	}

	@Override
	public void onHudRender(GuiGraphics graphics, Minecraft client) {
		if (client.player == null || client.level == null || client.screen != null) {
			return;
		}

		LivingEntity current = this.target;

		if (current == null || current.level() != client.level || current.isRemoved()) {
			return;
		}

		AimbotOverlay.Style style = new AimbotOverlay.Style(
				AimbotOverlay.colorFor(this.indicatorColor.get()),
				AimbotOverlay.colorFor(this.lockColor.get()),
				this.highlight.get(),
				this.showName.get(),
				this.showDistance.get(),
				this.showHealth.get(),
				this.showTargetPoint.get(),
				this.indicator.get(),
				this.lockIndicator.get(),
				this.targetLock.get(),
				AimPoint.fromDisplayName(this.targetPoint.get()));
		AimbotOverlay.render(graphics, client, current, this.leadOffset, style);
	}

	/**
	 * Drops the current target and all per-target state.
	 *
	 * @param lost true when the target was lost during play, so Automatic Target
	 *             Switching can decide whether a new target may be picked
	 */
	private void clearTarget(boolean lost) {
		this.target = null;
		this.leadOffset = Vec3.ZERO;
		this.velocity = Vec3.ZERO;
		this.lastPosition = Vec3.ZERO;
		this.hasLastPosition = false;
		this.lostTicks = 0;
		this.directionChangeTicks = 0;

		if (lost && !this.autoSwitch.get()) {
			this.stopped = true;
		}
	}

	/**
	 * Ticks the lock of a target that fails the checks before it is dropped.
	 */
	private int persistenceTicks() {
		return this.targetLock.get() ? (int) Math.round(this.lockPersistence.get() * 20.0) : 0;
	}

	/**
	 * Minimum ticks between a switch to a new target and the next switch.
	 */
	private int switchDelayTicks() {
		return (int) Math.round(this.switchDelay.get() * 20.0);
	}

	private static boolean isPlayerMoving(LocalPlayer player) {
		return player.getDeltaMovement().horizontalDistanceSqr() > MOVE_SPEED_SQR;
	}

	/**
	 * Finds the best new target inside the aim range and FOV cone. The held
	 * target is skipped, because it was already checked this tick.
	 */
	private TargetCandidate findBest(Minecraft client, LocalPlayer player, Vec3 eye, Vec3 look, double range,
			LivingEntity skip) {
		AABB searchBox = player.getBoundingBox().inflate(range);
		List<LivingEntity> nearby = client.level.getEntitiesOfClass(LivingEntity.class, searchBox,
				entity -> entity != skip && this.passesFilters(player, entity));

		if (nearby.isEmpty()) {
			return null;
		}

		TargetPriority mode = TargetPriority.fromDisplayName(this.priority.get());
		TargetCandidate best = null;

		for (LivingEntity entity : nearby) {
			TargetCandidate candidate = this.makeCandidate(player, entity, eye, look, range, true);

			if (candidate != null && (best == null || mode.isBetter(candidate, best))) {
				best = candidate;
			}
		}

		return best;
	}

	/**
	 * Filters that do not need the aim point. Runs for every nearby entity.
	 */
	private boolean passesFilters(LocalPlayer player, LivingEntity entity) {
		if (entity == player || entity.level() != player.level() || !CombatTargets.isPresent(entity)) {
			return false;
		}

		if (this.ignoreDead.get() && (entity.isDeadOrDying() || !entity.isAlive())) {
			return false;
		}

		CombatTargets.Kind kind = CombatTargets.kindOf(entity);

		switch (kind) {
			case PLAYER -> {
				if (!this.targetPlayers.get()) {
					return false;
				}

				Player other = (Player) entity;

				if (other.isCreative()) {
					return false;
				}

				if (this.ignoreFriends.get() && Friends.isFriend(other.getScoreboardName())) {
					return false;
				}
			}
			case MOB -> {
				if (!this.targetMobs.get()) {
					return false;
				}
			}
			case ANIMAL -> {
				if (!this.targetAnimals.get()) {
					return false;
				}
			}
			default -> {
				return false;
			}
		}

		if (this.ignoreTeammates.get() && player.isAlliedTo(entity)) {
			return false;
		}

		if (this.ignoreInvisible.get() && entity.isInvisible()) {
			return false;
		}

		return true;
	}

	/**
	 * Scores one entity. The FOV cone is only checked for new targets: a locked
	 * target may leave the cone for a moment while the camera turns to it.
	 */
	private TargetCandidate makeCandidate(LocalPlayer player, LivingEntity entity, Vec3 eye, Vec3 look,
			double range, boolean checkFov) {
		AimPoint point = AimPoint.fromDisplayName(this.targetPoint.get());
		Vec3 aimPoint = point.on(entity, entity.position());
		double dx = aimPoint.x - eye.x;
		double dy = aimPoint.y - eye.y;
		double dz = aimPoint.z - eye.z;
		double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);

		if (distance > range || distance < 1.0E-4) {
			return null;
		}

		double dot = (look.x * dx + look.y * dy + look.z * dz) / distance;
		double angle = Math.acos(Math.clamp(dot, -1.0, 1.0));

		if (checkFov) {
			double halfFov = this.fov.get() * 0.5;

			if (halfFov < 179.5 && angle > Math.toRadians(halfFov)) {
				return null;
			}
		}

		// A target under the crosshair has its box on the view ray.
		boolean underCrosshair = entity.getBoundingBox().inflate(0.05)
				.clip(eye, eye.add(look.scale(range))).isPresent();
		CombatTargets.Kind kind = CombatTargets.kindOf(entity);
		return new TargetCandidate(entity, aimPoint, player.distanceToSqr(entity), distance, angle,
				entity.getHealth(), kind, CombatTargets.isHostile(entity), this.customPriority(kind), underCrosshair);
	}

	private double customPriority(CombatTargets.Kind kind) {
		return switch (kind) {
			case PLAYER -> this.playerPriority.get();
			case MOB -> this.mobPriority.get();
			case ANIMAL -> this.animalPriority.get();
			default -> 0.0;
		};
	}

	/**
	 * Tracks the selected target's movement per tick: horizontal velocity,
	 * vertical velocity and direction changes.
	 */
	private void updateTracking(LivingEntity previous, boolean reset) {
		LivingEntity current = this.target;

		if (current == null) {
			return;
		}

		Vec3 position = current.position();

		if (reset || current != previous || !this.hasLastPosition) {
			this.velocity = Vec3.ZERO;
			this.lastPosition = position;
			this.hasLastPosition = true;
			this.directionChangeTicks = 0;
			return;
		}

		Vec3 delta = position.subtract(this.lastPosition);
		this.lastPosition = position;

		if (this.directionChangeTicks > 0) {
			this.directionChangeTicks--;
		}

		if (delta.lengthSqr() > TELEPORT_DISTANCE_SQR) {
			// Teleport or respawn: do not lead from the jump.
			this.velocity = Vec3.ZERO;
			return;
		}

		// Direction-change detection: compare the horizontal heading before and after.
		Vec3 oldHorizontal = new Vec3(this.velocity.x, 0.0, this.velocity.z);
		Vec3 newHorizontal = new Vec3(delta.x, 0.0, delta.z);
		double oldLengthSqr = oldHorizontal.lengthSqr();
		double newLengthSqr = newHorizontal.lengthSqr();
		boolean directionChanged = oldLengthSqr > 0.0025 && newLengthSqr > 0.0025
				&& oldHorizontal.dot(newHorizontal) < 0.5 * Math.sqrt(oldLengthSqr * newLengthSqr);

		if (directionChanged) {
			// Take the new heading at once and hold the lead back for a few ticks.
			this.velocity = delta;
			this.directionChangeTicks = DIRECTION_CHANGE_TICKS;
		} else {
			// A smoothed position delta follows a strafing target within a couple of ticks.
			this.velocity = this.velocity.scale(0.3).add(delta.scale(0.7));
		}

		if (this.velocity.lengthSqr() < 1.0E-7) {
			this.velocity = Vec3.ZERO;
		}
	}

	/**
	 * Predicted offset from the target's current aim point.
	 */
	private Vec3 leadOffset(LivingEntity entity, Vec3 point, Vec3 eye) {
		if (!this.prediction.get()) {
			return Vec3.ZERO;
		}

		double strength = this.predictionStrength.get();

		if (strength <= 0.0 || this.velocity.lengthSqr() < 1.0E-8) {
			return Vec3.ZERO;
		}

		// Lead grows with distance, like the flight time of a projectile.
		double distanceScale = Math.clamp(eye.distanceTo(point) / PREDICTION_FULL_DISTANCE, 0.25, 1.0);
		double damp = this.directionChangeTicks > 0 ? DIRECTION_CHANGE_DAMP : 1.0;
		double scale = strength * distanceScale * damp;
		double leadX = 0.0;
		double leadZ = 0.0;

		if (this.horizontalPrediction.get()) {
			double horizontalX = this.velocity.x;
			double horizontalZ = this.velocity.z;

			if (!this.strafingPrediction.get()) {
				// Predict only movement along the target's facing direction, not sideways strafing.
				double yaw = Math.toRadians(entity.getYRot());
				double forwardX = -Math.sin(yaw);
				double forwardZ = Math.cos(yaw);
				double forward = horizontalX * forwardX + horizontalZ * forwardZ;
				horizontalX = forwardX * forward;
				horizontalZ = forwardZ * forward;
			}

			leadX = horizontalX * scale;
			leadZ = horizontalZ * scale;
		}

		double leadY = 0.0;

		// Vertical lead applies in the air only. Rising targets use Jump Prediction,
		// falling targets use Fall Prediction.
		if (this.verticalPrediction.get() && !entity.onGround()) {
			double verticalVelocity = this.velocity.y;
			boolean rising = verticalVelocity > 0.0;
			boolean falling = verticalVelocity < 0.0;

			if ((rising && this.jumpPrediction.get()) || (falling && this.fallPrediction.get())) {
				// A simple arc: the target slows down on the way up and speeds up on the way down.
				leadY = verticalVelocity * scale - 0.5 * GRAVITY * scale * scale;
			}
		}

		Vec3 offset = new Vec3(leadX, leadY, leadZ);
		double lengthSqr = offset.lengthSqr();

		if (lengthSqr > MAX_LEAD * MAX_LEAD) {
			offset = offset.scale(MAX_LEAD / Math.sqrt(lengthSqr));
		}

		return offset;
	}

	/**
	 * Rotates the player toward the predicted aim point with the selected mode.
	 */
	private void applyAim(LocalPlayer player, Vec3 point, Vec3 lead) {
		Vec3 predicted = point.add(lead);
		Vec3 eye = player.getEyePosition();
		double dx = predicted.x - eye.x;
		double dy = predicted.y - eye.y;
		double dz = predicted.z - eye.z;
		double horizontal = Math.sqrt(dx * dx + dz * dz);
		float targetYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
		float targetPitch = (float) Math.toDegrees(-Math.atan2(dy, horizontal));
		AimMode mode = AimMode.fromDisplayName(this.aimMode.get());
		LivingEntity current = this.target;
		AimMode.Input input = new AimMode.Input(
				Mth.wrapDegrees(targetYaw - player.getYRot()),
				targetPitch - player.getXRot(),
				this.aimSpeed.get(),
				this.horizontalStrength.get(),
				this.verticalStrength.get(),
				this.horizontalSmoothing.get(),
				this.verticalSmoothing.get(),
				eye.distanceTo(predicted),
				Math.sqrt(this.velocity.x * this.velocity.x + this.velocity.z * this.velocity.z),
				this.velocity.y,
				lead.length(),
				current != null && current.onGround());
		AimMode.Step step = mode.step(input);
		double stepYaw = step.yaw();
		double stepPitch = step.pitch();

		if (!Double.isFinite(stepYaw) || !Double.isFinite(stepPitch)) {
			return;
		}

		double maxStep = this.maxRotationSpeed.get();
		double stepLength = Math.hypot(stepYaw, stepPitch);

		if (stepLength > maxStep && stepLength > 0.0) {
			double scale = maxStep / stepLength;
			stepYaw *= scale;
			stepPitch *= scale;
		}

		if (stepYaw == 0.0 && stepPitch == 0.0) {
			return;
		}

		if (!RotationLock.claim(ID, RotationLock.PRIORITY_AIM)) {
			return;
		}

		player.setYRot((float) (player.getYRot() + stepYaw));
		float pitch = player.getXRot() + (float) stepPitch;
		player.setXRot((float) Math.clamp(pitch, -90.0, 90.0));
	}

	private boolean canAim(Minecraft client, LocalPlayer player) {
		boolean attackHeld = client.options.keyAttack.isDown() || AutoClickerMod.queuedLeftClick();
		boolean useHeld = client.options.keyUse.isDown() || AutoClickerMod.queuedRightClick();

		if (this.onlyAttack.get() && !attackHeld) {
			return false;
		}

		if (this.requireMouse.get() && !attackHeld && !useHeld) {
			return false;
		}

		return !this.onlyWeapon.get() || Weapons.isWeapon(player.getMainHandItem());
	}
}
