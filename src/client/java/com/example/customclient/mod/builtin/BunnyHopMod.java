package com.example.customclient.mod.builtin;

import java.util.List;

import com.example.customclient.CustomClient;
import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.mod.SprintKeyHold;
import com.example.customclient.setting.BooleanSetting;
import com.example.customclient.setting.ModeSetting;
import com.example.customclient.setting.ModuleEnabledSetting;
import com.example.customclient.setting.NumberSetting;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

/**
 * Movement mod: bunny hop. Jumps by itself every time you touch the ground
 * while you hold a movement key, and keeps your horizontal momentum between
 * jumps.
 *
 * <p>The automatic jump is the game's own jump ({@code jumpFromGround}) made at
 * the start of the tick, before the game moves you: your ground momentum is
 	 * kept, the sprint jump push follows your facing and gravity and friction work
	 * as usual. Jump Height replaces only the upward takeoff speed; its minimum
	 * is the game's own jump (0.42), so holding Space never raises it.
 *
 * <p>Modes: <b>Vanilla</b> only presses the jump; horizontal speed and air
 * movement are the game's own, and Speed Limit only cuts a speed above it.
 * <b>Legit</b>: a new hop starts at Horizontal Speed, in the air the speed
 * eases toward Horizontal Speed and your keys turn the direction gently
 * (Strafe Strength); no takeoff boost. <b>Custom</b>: Takeoff Boost is added
 * at every jump, Air Acceleration adds speed every airborne tick while a
 * movement key is held (up to Speed Limit), and Strafe Strength sets how fast
 * your keys turn the direction.
 *
 * <p>While airborne, the game adds its small normal air push (about 0.02
 * blocks per tick) on top of the speed set here, so you move a little faster
 * than the set value. Directions are normalized, so diagonals are not faster
 * and turning never changes the speed. The vertical velocity is not touched in
 * the air, so gravity, Glide and Spider keep working. While Fly is on, Bunny
 * Hop does nothing. Turning the module off, or a guard such as an open menu,
 * riding, water, a ladder or an Elytra, drops the carried speed, lets go of
 * the sprint key and gives back normal movement. Bunny Hop only changes your
 * own client-side movement; on a multiplayer server it works only as far as
 * the server accepts the movement.
 */
public final class BunnyHopMod extends ClientMod {
	public static final String ID = "bunny_hop";

	private static final String GROUP_GENERAL = "General";
	private static final String GROUP_MOVEMENT = "Movement";

	private static final String MODE_VANILLA = "Vanilla";
	private static final String MODE_LEGIT = "Legit";
	private static final String MODE_CUSTOM = "Custom";

	/** Air drag the game applies to horizontal velocity each airborne tick. Used to estimate your real speed at a hand-made jump. */
	private static final double AIR_FRICTION = 0.91;
	/** A vertical speed above this after an airborne tick counts as rising from a jump, not as falling. */
	private static final double RISING_SPEED = 0.05;
	/** Share of the way the direction turns toward your keys each airborne tick, per unit of Strafe Strength. */
	private static final double CUSTOM_TURN = 0.25;
	private static final double LEGIT_TURN = 0.10;

	// ----- General -----
	private final ModuleEnabledSetting enabledSetting = this.add(new ModuleEnabledSetting(
			"enabled", "Enable Bunny Hop",
			"Turn Bunny Hop on or off. The card header, the mod row and the hotkey switch the same thing.",
			this::isEnabled, this::setEnabled), GROUP_GENERAL);
	private final ModeSetting hopMode = this.add(new ModeSetting(
			"hop_mode", "Hop Mode",
			"Vanilla: the game's own jump and air movement, only the jump is pressed for you; horizontal speed is "
					+ "not changed (Speed Limit only cuts a speed above the limit). Legit: a new hop starts at "
					+ "Horizontal Speed, in the air the speed eases toward Horizontal Speed, and your keys turn the "
					+ "direction gently (Strafe Strength); no takeoff boost. Custom: Takeoff Boost is added at every "
					+ "jump, Air Acceleration adds speed every airborne tick while you hold a movement key (up to "
					+ "Speed Limit), and Strafe Strength sets how fast your keys turn the direction.",
			List.of(MODE_VANILLA, MODE_LEGIT, MODE_CUSTOM), MODE_CUSTOM), GROUP_GENERAL);
	private final BooleanSetting autoJump = this.add(new BooleanSetting(
			"auto_jump", "Auto Jump",
			"ON: Bunny Hop jumps by itself every time you touch the ground while you hold a movement key. OFF: "
					+ "it never jumps for you; it only helps in the air after you jump yourself with Space.",
			true), GROUP_GENERAL);
	private final BooleanSetting autoSprint = this.add(new BooleanSetting(
			"auto_sprint", "Auto Sprint",
			"ON: Bunny Hop holds your sprint key while you move forward, like AutoSprint. OFF: it does not touch "
					+ "your sprint key.",
			true), GROUP_GENERAL);

	// ----- Movement -----
	private final NumberSetting jumpHeight = this.add(new NumberSetting(
			"jump_height", "Jump Height",
			"Upward speed at takeoff, in blocks per tick (20 ticks = 1 second). The default 0.42 is the game's "
					+ "normal jump, about 1.25 blocks high. The minimum is 0.42: the game's own Space jump cannot be "
					+ "lower, so holding Space never raises the jump above this setting.",
			0.42, 0.80, 0.02, 0.42), GROUP_MOVEMENT);
	private final NumberSetting horizontalSpeed = this.add(new NumberSetting(
			"horizontal_speed", "Horizontal Speed",
			"The hopping speed in blocks per tick. Legit moves at this speed; Custom uses it as the base speed of a "
					+ "new hop before Takeoff Boost. The game's small normal air push adds about 0.02 on top.",
			0.05, 1.00, 0.05, 0.30), GROUP_MOVEMENT);
	private final NumberSetting takeoffBoost = this.add(new NumberSetting(
			"takeoff_boost", "Takeoff Boost",
			"Custom only: extra horizontal speed added at every jump (at a normal jump too, when Auto Jump is "
					+ "off).",
			0.00, 0.30, 0.01, 0.04), GROUP_MOVEMENT);
	private final NumberSetting airAcceleration = this.add(new NumberSetting(
			"air_acceleration", "Air Acceleration",
			"Custom: how much speed is added each airborne tick while you hold a movement key, up to Speed Limit. "
					+ "Legit: how much the speed eases toward Horizontal Speed each airborne tick.",
			0.00, 0.10, 0.01, 0.01), GROUP_MOVEMENT);
	private final NumberSetting strafeStrength = this.add(new NumberSetting(
			"strafe_strength", "Strafe Strength",
			"How strongly your movement keys turn your air direction. 0 keeps your current air direction (keys still "
					+ "pick the direction of a new jump), 1 is the normal feel and 2 is the fastest: Custom turns 25% of "
					+ "the way per tick per point, Legit 10%.",
			0.00, 2.00, 0.05, 1.00), GROUP_MOVEMENT);
	private final NumberSetting speedLimit = this.add(new NumberSetting(
			"speed_limit", "Speed Limit",
			"The most horizontal speed Bunny Hop sets, in blocks per tick, in every mode. The game's own small air "
					+ "push (about 0.02) can add a little on top, and holding Space adds the game's normal sprint jump "
					+ "push on the jump tick, like a normal sprint jump.",
			0.10, 1.00, 0.05, 0.50), GROUP_MOVEMENT);

	/** Horizontal speed the hop carries, in blocks per tick. Only used while {@link #hopping} is true. */
	private double hopSpeed;
	/** True while a hop is in progress: from a takeoff until Bunny Hop stops (no Auto Jump, no movement key, a guard). */
	private boolean hopping;
	/** Player the hop belongs to, so a respawn or a new player starts fresh. */
	private LocalPlayer trackedPlayer;
	/** Level the hop belongs to, so a world change starts fresh. */
	private ClientLevel trackedLevel;
	/** The sprint key while this mod holds it down, otherwise null. */
	private KeyMapping heldSprintKey;

	public BunnyHopMod() {
		super(ID, "Bunny Hop", "Jump again and again while you move. Hops and speeds up while you hold a movement key.", ModCategory.MOVEMENT);
		// The automatic jump runs before the game moves the player, like a real jump. The air control
		// runs in onTick, after the game has moved the player and after the other movement mods.
		ClientTickEvents.START_CLIENT_TICK.register(this::onStartTick);
	}

	@Override
	public void onEnable() {
		this.hopSpeed = 0.0;
		this.hopping = false;
	}

	@Override
	public void onDisable() {
		this.stop();
		this.trackedPlayer = null;
		this.trackedLevel = null;
	}

	/**
	 * Start of the tick, before the game moves the player: Auto Sprint and the automatic jump.
	 */
	private void onStartTick(Minecraft client) {
		if (!this.isEnabled()) {
			return;
		}

		LocalPlayer player = client.player;

		if (!this.canRun(client, player)) {
			this.stop();
			return;
		}

		this.track(player, client);

		// The keys as they are now: the game reads the same keys later this tick, so the jump and
		// sprint happen on the tick the key is pressed, like a real key press.
		Vec2 move = keyInput(client);
		boolean movingForward = move.y > 0.0F;

		// Auto Sprint: hold the sprint key while moving forward, like AutoSprint. The game reads the
		// key this tick, so sprint starts as soon as its own rules allow it.
		if (this.autoSprint.get() && movingForward && !player.isShiftKeyDown()) {
			KeyMapping sprintKey = client.options.keySprint;
			SprintKeyHold.hold(ID, sprintKey);
			this.heldSprintKey = sprintKey;
		} else {
			this.releaseSprintKey();
		}

		if (!player.onGround() || !this.autoJump.get() || (move.x == 0.0F && move.y == 0.0F)) {
			return; // not on the ground, Auto Jump is off, or no movement key: no jump
		}

		String mode = this.hopMode.get();

		if (MODE_VANILLA.equals(mode)) {
			// Vanilla: the game's jump (jump power, sprint push along your facing) at your Jump Height.
			player.jumpFromGround();
			Vec3 delta = player.getDeltaMovement();
			player.setDeltaMovement(delta.x, this.jumpHeight.get(), delta.z);
			return;
		}

		Vec3 direction = rotateInput(move, player.getYRot());

		if (direction.lengthSqr() < 1.0E-6) {
			return;
		}

		double limit = this.speedLimit.get();
		double speed;

		if (MODE_CUSTOM.equals(mode)) {
			// Custom: a new hop starts at Horizontal Speed; a running hop keeps its speed. Takeoff Boost is added.
			speed = Math.min(limit, Math.max(this.hopSpeed, this.horizontalSpeed.get()) + this.takeoffBoost.get());
		} else {
			// Legit: a new hop starts at Horizontal Speed; a running hop keeps its carried speed.
			speed = Math.min(limit, this.hopping ? this.hopSpeed : this.horizontalSpeed.get());
		}

		// The game's jump first (jump power, sprint push), then the controlled speed and height.
		player.jumpFromGround();
		player.setDeltaMovement(direction.x * speed, this.jumpHeight.get(), direction.z * speed);
		this.hopSpeed = speed;
		this.hopping = true;
	}

	@Override
	public void onTick(Minecraft client) {
		LocalPlayer player = client.player;

		if (!this.canRun(client, player)) {
			this.stop();
			return;
		}

		this.track(player, client);

		String mode = this.hopMode.get();
		Vec3 delta = player.getDeltaMovement();

		if (MODE_VANILLA.equals(mode)) {
			// Vanilla: horizontal speed is the game's own. Speed Limit only cuts a speed that is above it.
			this.hopSpeed = 0.0;
			this.hopping = false;
			double limit = this.speedLimit.get();
			double horizontal = Math.hypot(delta.x, delta.z);

			if (horizontal > limit) {
				double scale = limit / horizontal;
				player.setDeltaMovement(delta.x * scale, delta.y, delta.z * scale);
			}

			return;
		}

		Vec2 move = player.input.getMoveVector();
		boolean hasInput = move.x != 0.0F || move.y != 0.0F;
		Vec3 inputDir = rotateInput(move, player.getYRot());

		if (player.onGround()) {
			// Standing or the landing tick: the next jump comes from onStartTick. Without Auto Jump, or
			// without a movement key, the hop ends here.
			if (!this.autoJump.get() || !hasInput) {
				this.hopSpeed = 0.0;
				this.hopping = false;
			}

			return;
		}

		boolean custom = MODE_CUSTOM.equals(mode);

		if (!this.hopping) {
			// Not hopping yet. Take over a hand-made jump (Space, with Auto Jump off or before the module
			// started hopping) while rising and while a movement key is held. Falling is left to the game.
			if (delta.y <= RISING_SPEED || !hasInput || inputDir.lengthSqr() < 1.0E-6) {
				return;
			}

			// The game already applied its air drag this tick, so undo it to get the speed you really moved at.
			double measured = Math.hypot(delta.x, delta.z) / AIR_FRICTION;
			double limit = this.speedLimit.get();

			if (custom) {
				this.hopSpeed = Math.min(limit, Math.max(measured, this.horizontalSpeed.get()) + this.takeoffBoost.get());
			} else {
				this.hopSpeed = Math.min(limit, measured);
			}

			this.hopping = true;
		}

		double limit = this.speedLimit.get();
		double speed = Math.min(this.hopSpeed, limit);

		// Speed: Custom grows while a key is held; Legit eases toward Horizontal Speed; no key keeps the momentum.
		if (hasInput) {
			if (custom) {
				if (speed < limit) {
					speed = Math.min(limit, speed + this.airAcceleration.get());
				}
			} else {
				double target = Math.min(this.horizontalSpeed.get(), limit);

				if (speed < target) {
					speed = Math.min(target, speed + this.airAcceleration.get());
				} else if (speed > target) {
					speed = Math.max(target, speed - this.airAcceleration.get());
				}
			}
		}

		this.hopSpeed = speed;

		// Direction: the way you already move, turned toward your keys by Strafe Strength.
		double horizontal = Math.hypot(delta.x, delta.z);
		double dirX;
		double dirZ;

		if (horizontal > 1.0E-4) {
			dirX = delta.x / horizontal;
			dirZ = delta.z / horizontal;
		} else if (hasInput && inputDir.lengthSqr() > 1.0E-6) {
			dirX = inputDir.x;
			dirZ = inputDir.z;
		} else {
			return; // no direction to keep: leave the velocity alone
		}

		if (hasInput && inputDir.lengthSqr() > 1.0E-6) {
			double turn = Math.min(1.0, this.strafeStrength.get() * (custom ? CUSTOM_TURN : LEGIT_TURN));
			double blendX = dirX * (1.0 - turn) + inputDir.x * turn;
			double blendZ = dirZ * (1.0 - turn) + inputDir.z * turn;
			double blendLength = Math.hypot(blendX, blendZ);

			if (blendLength > 1.0E-4) {
				dirX = blendX / blendLength;
				dirZ = blendZ / blendLength;
			} else {
				dirX = inputDir.x;
				dirZ = inputDir.z;
			}
		}

		// Keep the vertical speed: gravity, jumps, Glide and Spider all work on it.
		player.setDeltaMovement(dirX * speed, delta.y, dirZ * speed);
	}

	/**
	 * True when Bunny Hop may touch the player this tick.
	 */
	private boolean canRun(Minecraft client, LocalPlayer player) {
		if (player == null || client.level == null || !player.isAlive()) {
			return false; // world unloaded, player gone or dead
		}

		if (CustomClient.isModActive(FlyMod.ID)) {
			return false; // Fly moves the player itself while it is on
		}

		// A menu is open, or the game or another movement mode already moves you: riding, swimming,
		// a ladder or vine, real flight, an Elytra, Spectator mode or a Riptide spin.
		return client.screen == null && !player.isPassenger() && !player.isInWater() && !player.isInLava()
				&& !player.onClimbable() && !player.getAbilities().flying && !player.isFallFlying()
				&& !player.isSpectator() && !player.isAutoSpinAttack();
	}

	/**
	 * Starts fresh after a respawn, a world change or a new player, so no stale speed is carried over.
	 */
	private void track(LocalPlayer player, Minecraft client) {
		if (player != this.trackedPlayer || client.level != this.trackedLevel) {
			this.trackedPlayer = player;
			this.trackedLevel = client.level;
			this.hopSpeed = 0.0;
			this.hopping = false;
		}
	}

	/**
	 * Ends the hop: drops the carried speed and lets go of the sprint key.
	 */
	private void stop() {
		this.hopSpeed = 0.0;
		this.hopping = false;
		this.releaseSprintKey();
	}

	/**
	 * Stops holding the sprint key, so sprint is not forced any more.
	 */
	private void releaseSprintKey() {
		if (this.heldSprintKey != null) {
			SprintKeyHold.release(ID, this.heldSprintKey);
			this.heldSprintKey = null;
		}
	}

	/**
	 * The movement keys as they are right now: strafe (A is positive, D is negative)
	 * and forward (W is positive, S is negative). The game's own input is built from
	 * the same keys later in the tick.
	 */
	private static Vec2 keyInput(Minecraft client) {
		Options options = client.options;

		if (options == null) {
			return Vec2.ZERO;
		}

		float strafe = (options.keyLeft.isDown() ? 1.0F : 0.0F) - (options.keyRight.isDown() ? 1.0F : 0.0F);
		float forward = (options.keyUp.isDown() ? 1.0F : 0.0F) - (options.keyDown.isDown() ? 1.0F : 0.0F);
		return new Vec2(strafe, forward);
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
