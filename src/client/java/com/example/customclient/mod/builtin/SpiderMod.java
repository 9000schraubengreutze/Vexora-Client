package com.example.customclient.mod.builtin;

import com.example.customclient.CustomClient;
import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.setting.BooleanSetting;
import com.example.customclient.setting.ModuleEnabledSetting;
import com.example.customclient.setting.NumberSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

/**
 * Movement mod: climb up walls like a spider.
 *
 * <p>While you push into a solid vertical wall, Spider lifts you at Climb Speed
 * so you can climb it without a ladder, vine or other climbable block. A wall
 * is found with the game's collision shapes, not block names: a box is tested
 * in front of you along your movement direction, from just above your feet to
 * just below the top of your head. The floor you stand on and ceilings above
 * you do not count as walls; any shape that rises above your feet in front of
 * you does, so full blocks, fences, walls, panes, stairs, slabs and glass all
 * count through their own collision shapes.
 *
 * <p>Spider only sets your velocity, and only on ticks with wall contact. It
 * keeps no state, so when the wall ends, when you move or look away, when
 * Spider is off or when Fly is on, the game moves you as usual. A rise that is
 * already faster, such as a jump, is never cut down: the climb speed only
 * takes over when your own upward speed is lower. On the ground you only rise
 * while you push into a wall. Glide can stay on: Spider takes over at the
 * wall, and when the climb ends Glide slows the fall again. On a multiplayer
 * server Spider changes only your own client-side movement and works only as
 * far as the server accepts the movement.
 */
public final class SpiderMod extends ClientMod {
	public static final String ID = "spider";

	private static final String GROUP_GENERAL = "General";
	private static final String GROUP_HORIZONTAL = "Horizontal";

	/** Lower edge of the wall probe, just above your own feet, so the floor you stand on is not a wall. */
	private static final double FEET_MARGIN = 0.01;
	/** Upper edge of the wall probe, below the top of your head, so ceilings and low overhangs are not walls. */
	private static final double HEAD_MARGIN = 0.2;
	/** Sides of the probe that are not stretched stay this far inside your body, so a wall you brush is not a wall ahead. */
	private static final double SIDE_MARGIN = 0.01;
	/** Smallest reach of the probe. Touching a wall (gap 0) must always count. */
	private static final double MIN_REACH = 0.05;
	/** Forward key vector, used as the probe direction when no movement key is held. */
	private static final Vec2 FORWARD = new Vec2(0.0F, 1.0F);

	// ----- General -----
	private final ModuleEnabledSetting enabledSetting = this.add(new ModuleEnabledSetting(
			"enabled", "Enable Spider",
			"Turn Spider on or off. The card header, the mod row and the hotkey switch the same thing.",
			this::isEnabled, this::setEnabled), GROUP_GENERAL);
	private final NumberSetting climbSpeed = this.add(new NumberSetting(
			"climb_speed", "Climb Speed",
			"How fast Spider lifts you up a wall, in blocks per tick (20 ticks = 1 second).",
			0.05, 0.5, 0.05, 0.20), GROUP_GENERAL);
	private final BooleanSetting autoClimb = this.add(new BooleanSetting(
			"auto_climb", "Auto Climb",
			"ON: Spider climbs by itself as soon as you push into a wall. OFF: Spider only climbs while you hold "
					+ "Space against the wall.",
			true), GROUP_GENERAL);
	private final BooleanSetting requireForward = this.add(new BooleanSetting(
			"require_forward", "Require Forward Input",
			"ON: Spider only climbs while you hold a forward key (W, also together with A or D) into the wall. "
					+ "OFF: any movement key that pushes you into a wall climbs, and so does standing still while "
					+ "you look at a wall within range.",
			true), GROUP_GENERAL);
	private final NumberSetting wallRange = this.add(new NumberSetting(
			"wall_range", "Wall Detection Range",
			"How far in front of your body Spider looks for a wall, in blocks. A wall with a gap of this size or "
					+ "less counts as contact.",
			0.05, 1.0, 0.05, 0.30), GROUP_GENERAL);

	// ----- Horizontal -----
	private final NumberSetting horizontalSpeed = this.add(new NumberSetting(
			"horizontal_speed", "Horizontal Speed",
			"The horizontal speed, in blocks per tick, that Spider keeps along your movement keys while you climb. "
					+ "The game adds its small normal air push on top, so you move a little faster than this value.",
			0.05, 1.0, 0.05, 0.25), GROUP_HORIZONTAL);

	public SpiderMod() {
		super(ID, "Spider", "Climb up walls without ladders. Hold forward against a wall to climb.", ModCategory.MOVEMENT);
	}

	@Override
	public void onTick(Minecraft client) {
		LocalPlayer player = client.player;

		if (player == null || client.level == null || !player.isAlive()) {
			// World unloaded, player gone or dead. Spider holds nothing, so there is nothing to undo.
			return;
		}

		if (CustomClient.isModActive(FlyMod.ID)) {
			// Fly moves the player itself while it is on. Spider stays off, so the two never fight.
			return;
		}

		if (client.screen != null || player.isPassenger() || player.isInWater() || player.isInLava()
				|| player.onClimbable() || player.getAbilities().flying || player.isFallFlying()
				|| player.isSpectator() || player.isAutoSpinAttack()) {
			// A menu is open, or the game or another movement mode already moves you: riding, swimming,
			// a ladder or vine, real flight, an Elytra, Spectator mode or a Riptide spin.
			return;
		}

		Vec2 move = player.input.getMoveVector();
		boolean hasInput = move.x != 0.0F || move.y != 0.0F;

		if (this.requireForward.get() && move.y <= 0.0F) {
			return; // Require Forward Input: only climb while a forward key is held
		}

		if (!this.autoClimb.get() && !player.input.keyPresses.jump()) {
			return; // Auto Climb off: only climb while Space is held
		}

		// Look where you are going: along the movement keys, or straight ahead when no key is held.
		Vec3 direction = rotateInput(hasInput ? move : FORWARD, player.getYRot());

		if (direction.lengthSqr() < 1.0E-6) {
			return;
		}

		if (!hasWallInFront(player, direction, this.wallRange.get())) {
			return; // no wall ahead: the game moves you as usual
		}

		double climb = this.climbSpeed.get();
		Vec3 delta = player.getDeltaMovement();
		// Never cut a faster rise that is already there, such as a jump. Setting the same value
		// every tick gives a steady climb at Climb Speed, with no build-up and no bounce.
		double y = Math.max(climb, delta.y);
		Vec3 motion;

		if (hasInput) {
			// Follow the movement keys at Horizontal Speed. rotateInput normalizes, so a diagonal
			// (W + A, W + D) is not faster than a straight line.
			double horizontal = this.horizontalSpeed.get();
			motion = new Vec3(direction.x * horizontal, y, direction.z * horizontal);
		} else {
			// No movement key (only possible with Require Forward Input off): keep your horizontal motion.
			motion = new Vec3(delta.x, y, delta.z);
		}

		player.setDeltaMovement(motion);
	}

	/**
	 * Looks for a solid wall in front of the player with the game's collision shapes.
	 *
	 * <p>The probe box is the player's own footprint, stretched forward by
	 * {@code range} along the movement direction. Vertically it spans from just
	 * above the feet to just below the top of the head: the floor you stand on
	 * and ceilings stay outside, while any shape that rises above the feet in
	 * front is hit. Sides that are not stretched are pulled in a little, so a
	 * wall you only walk along is not a wall ahead.
	 */
	private static boolean hasWallInFront(LocalPlayer player, Vec3 direction, double range) {
		AABB box = player.getBoundingBox();
		double minY = box.minY + FEET_MARGIN;
		double maxY = box.maxY - HEAD_MARGIN;

		if (maxY <= minY) {
			return false;
		}

		double reach = Math.max(MIN_REACH, range);
		double dx = direction.x * reach;
		double dz = direction.z * reach;
		double minX = dx < 0.0 ? box.minX + dx : box.minX + SIDE_MARGIN;
		double maxX = dx > 0.0 ? box.maxX + dx : box.maxX - SIDE_MARGIN;
		double minZ = dz < 0.0 ? box.minZ + dz : box.minZ + SIDE_MARGIN;
		double maxZ = dz > 0.0 ? box.maxZ + dz : box.maxZ - SIDE_MARGIN;
		AABB probe = new AABB(minX, minY, minZ, maxX, maxY, maxZ);
		return player.level().getBlockCollisions(player, probe).iterator().hasNext();
	}

	/**
	 * Turns the movement input into a horizontal world direction, the same way
	 * vanilla does. The input vector is normalized, so diagonal movement
	 * (W + A, W + D, and with S) is not faster than straight movement.
	 */
	private static Vec3 rotateInput(Vec2 move, float yRot) {
		double strafe = move.x;
		double forward = move.y;
		double length = Math.sqrt(strafe * strafe + forward * forward);

		if (length < 1.0E-4) {
			return Vec3.ZERO;
		}

		if (length > 1.0) {
			strafe /= length;
			forward /= length;
		}

		float radians = yRot * (float) (Math.PI / 180.0);
		float sin = Mth.sin(radians);
		float cos = Mth.cos(radians);
		return new Vec3(strafe * cos - forward * sin, 0.0, forward * cos + strafe * sin);
	}
}
