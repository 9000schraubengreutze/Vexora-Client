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
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

/**
 * Movement mod: slow, controlled falling. While you are in the air and moving
 * down, Glide holds your descent at Glide Speed instead of letting gravity
 * speed you up, so you sink at a steady, adjustable rate.
 *
 * <p>It only changes your vertical velocity: horizontal movement stays the
 * game's own, or, with Horizontal Boost on, follows W A S D at Horizontal
 * Speed. The module keeps no state of its own: when it is off, or when Fly is
 * on, or when you are on the ground, in water or lava, on a ladder or vine,
 * flying, riding or using an Elytra, it does nothing and the game moves you as
 * usual. On a multiplayer server it changes only your own client-side movement
 * and works only as far as the server accepts the movement.
 */
public final class GlideMod extends ClientMod {
	public static final String ID = "glide";

	private static final String GROUP_GENERAL = "General";
	private static final String GROUP_HORIZONTAL = "Horizontal";

	/** Vanilla vertical air drag: each tick the stored vertical velocity becomes (old - gravity) * 0.98. */
	private static final double AIR_DRAG = 0.98;
	/** Part of the excess fall speed that stays for one tick while the fall eases down to Glide Speed. */
	private static final double EASE = 0.5;

	// ----- General -----
	private final ModuleEnabledSetting enabledSetting = this.add(new ModuleEnabledSetting(
			"enabled", "Enable Glide",
			"Turn Glide on or off. The card header, the mod row and the hotkey switch the same thing.",
			this::isEnabled, this::setEnabled), GROUP_GENERAL);
	private final NumberSetting glideSpeed = this.add(new NumberSetting(
			"glide_speed", "Glide Speed",
			"How fast you sink while Glide holds your fall, in blocks per tick (20 ticks = 1 second).",
			0.05, 0.5, 0.05, 0.15), GROUP_GENERAL);
	private final NumberSetting fallSpeedLimit = this.add(new NumberSetting(
			"fall_speed_limit", "Fall Speed Limit",
			"The most Glide lets you fall, in blocks per tick. A faster fall is cut to this limit at once, then "
					+ "eases down to Glide Speed. If the limit is lower than Glide Speed, it becomes your descent speed.",
			0.05, 1.0, 0.05, 0.35), GROUP_GENERAL);
	private final BooleanSetting autoGlide = this.add(new BooleanSetting(
			"auto_glide", "Auto Glide",
			"ON: Glide slows your fall by itself as soon as you are falling. OFF: Glide only slows your fall "
					+ "while you hold Space in the air.",
			true), GROUP_GENERAL);

	// ----- Horizontal -----
	private final NumberSetting horizontalSpeed = this.add(new NumberSetting(
			"horizontal_speed", "Horizontal Speed",
			"The horizontal speed, in blocks per tick, that Glide keeps while Horizontal Boost is on and you hold "
					+ "W, A, S or D in the air. The game adds its small normal air push on top, so you move a little "
					+ "faster than this value.",
			0.05, 1.0, 0.05, 0.25), GROUP_HORIZONTAL);
	private final BooleanSetting horizontalBoost = this.add(new BooleanSetting(
			"horizontal_boost", "Horizontal Boost",
			"ON: while gliding, holding W, A, S or D moves you at Horizontal Speed; with no key held your "
					+ "horizontal motion carries on as usual. OFF: the game's normal air movement, and Horizontal "
					+ "Speed is not used.",
			true), GROUP_HORIZONTAL);

	public GlideMod() {
		super(ID, "Glide", "Fall slowly through the air. Slows your fall while you are airborne.", ModCategory.MOVEMENT);
	}

	@Override
	public void onTick(Minecraft client) {
		LocalPlayer player = client.player;

		if (player == null || client.level == null || !player.isAlive()) {
			// World unloaded, player gone or dead. Glide holds nothing, so there is nothing to undo.
			return;
		}

		if (CustomClient.isModActive(FlyMod.ID)) {
			// Fly moves the player itself while it is on. Glide stays off, so the two never fight.
			return;
		}

		if (player.onGround() || player.isPassenger() || player.isInWater() || player.isInLava()
				|| player.onClimbable() || player.getAbilities().flying || player.isFallFlying()) {
			// On the ground, riding, in water or lava, on a ladder or vine, in real flight or on an Elytra:
			// the game or another movement mode is in charge. Glide changes nothing.
			return;
		}

		if (!this.autoGlide.get() && !player.input.keyPresses.jump()) {
			// Auto Glide off: glide only while Space is held in the air.
			return;
		}

		Vec3 delta = player.getDeltaMovement();

		if (delta.y >= 0.0) {
			// Rising or holding height (a jump): the game's own movement is left alone.
			return;
		}

		// The game moves you by the stored velocity, then turns it into (velocity - gravity) * drag.
		double vanillaFall = -delta.y; // next tick's fall speed as the game would move you, blocks per tick
		double gravity = player.getGravity();
		double previous = Math.max(0.0, vanillaFall / AIR_DRAG - gravity); // fall speed of the tick that just ran
		double limit = this.fallSpeedLimit.get();
		double target = Math.min(this.glideSpeed.get(), limit);
		double descent;

		if (previous < target) {
			// Slower than the glide speed (the fall just started): gravity speeds the descent up to it.
			descent = Math.min(target, vanillaFall);
		} else if (previous > target) {
			// Faster than the glide speed: ease down to it, so there is no jolt.
			descent = target + (previous - target) * EASE;
		} else {
			descent = target;
		}

		descent = Math.min(descent, limit); // hard cap: Fall Speed Limit is never exceeded while gliding

		if (descent >= vanillaFall) {
			return; // the game's own fall is already slow enough
		}

		// A vertical velocity of -descent makes the next tick move exactly `descent` blocks down.
		double y = -descent;
		Vec2 move = player.input.getMoveVector();
		Vec3 motion;

		if (this.horizontalBoost.get() && (move.x != 0.0F || move.y != 0.0F)) {
			// Horizontal Boost: steer at Horizontal Speed along the pressed keys. rotateInput normalizes,
			// so a diagonal (W + A, W + D, and with S) is not faster than a straight line.
			Vec3 direction = rotateInput(move, player.getYRot());
			double horizontal = this.horizontalSpeed.get();
			motion = new Vec3(direction.x * horizontal, y, direction.z * horizontal);
		} else {
			// No horizontal change: your horizontal movement direction and speed stay as they are.
			motion = new Vec3(delta.x, y, delta.z);
		}

		// Glide only slows how fast you fall. Fall distance keeps building while you glide, and the
		// game and the server track it themselves, so a long glide landing still hurts like a
		// normal fall. Water, a hay bale or a bed gives a soft landing.
		player.setDeltaMovement(motion);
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
