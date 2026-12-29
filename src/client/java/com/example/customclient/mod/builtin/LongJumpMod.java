package com.example.customclient.mod.builtin;

import java.util.List;

import com.example.customclient.CustomClient;
import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.setting.BooleanSetting;
import com.example.customclient.setting.ModeSetting;
import com.example.customclient.setting.ModuleEnabledSetting;
import com.example.customclient.setting.NumberSetting;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

/**
 * Movement mod: long jump. A normal jump, made longer: at takeoff the jump
 * gets an extra horizontal push along your movement direction, and the speed
 * is held through the whole jump instead of fading in the air.
 *
 * <p>A jump starts when you jump with Space on the ground while a movement key
 * is held or you still move, or, with Auto Jump on, by itself while you hold a
 * movement key on the ground. The jump is the game's own jump; the takeoff
 * push is added to the speed the jump already has (with Preserve Momentum on)
 * along the way you already move. With Preserve Momentum off, the jump starts
 * at Horizontal Boost only, along your keys (or along your momentum when no key
 * is held). The push is applied once: the jump tick keeps the game's normal
 * jump tick, for Space jumps and Auto Jump alike. Air Control then lets your keys
 * turn the direction in the air; the speed stays what it was at takeoff.
 *
 * <p>Modes: <b>Vanilla</b>: the game's normal jump, Horizontal Boost added
 * once, normal gravity, speed held in the air. <b>Boost</b>: the same with a
 * stronger push: Horizontal Boost counts twice. <b>Glide</b>: more airtime:
 * Vertical Boost at takeoff and slower falling by Gravity Multiplier (the
 * speed is still held). <b>Custom</b>: Glide plus horizontal acceleration:
 * while you hold a movement key in the air the speed grows a little each tick
 * with Air Control, up to a hard limit of 1.0 blocks per tick.
 *
 * <p>The vertical speed is only changed at takeoff (Vertical Boost, in Glide
 * and Custom) and, in Glide and Custom, the gravity the game applied is given
 * back in part by Gravity Multiplier: the jump never gains upward speed in the
 * air. After Jump Duration airborne ticks, on landing, or when a guard such as
 * an open menu, riding, water, a ladder or an Elytra stops the jump, LongJump
 * lets go and the game moves you as usual. After every LongJump a short
 * cooldown (half a second) stops another one from starting at once. While Fly,
 * Glide, Spider or Bunny Hop is on, LongJump does nothing, so two mods never
 * move you at once. On a multiplayer server LongJump changes only your own
 * client-side movement and works only as far as the server accepts the
 * movement.
 */
public final class LongJumpMod extends ClientMod {
	public static final String ID = "long_jump";

	private static final String GROUP_GENERAL = "General";
	private static final String GROUP_MOVEMENT = "Movement";

	private static final String MODE_VANILLA = "Vanilla";
	private static final String MODE_BOOST = "Boost";
	private static final String MODE_GLIDE = "Glide";
	private static final String MODE_CUSTOM = "Custom";

	/** The game's vertical air drag: each airborne tick the stored vertical speed becomes (speed - gravity) * 0.98. */
	private static final double AIR_DRAG = 0.98;
	/** A vertical speed above this after the jump tick counts as a real jump, not as falling off a block. */
	private static final double RISING_SPEED = 0.05;
	/** Smallest horizontal speed that counts as real momentum, in blocks per tick. */
	private static final double MIN_MOMENTUM = 0.05;
	/** Share of the way the direction turns toward your keys each airborne tick, per unit of Air Control. */
	private static final double AIR_TURN = 0.15;
	/** Speed added each airborne tick in Custom while a movement key is held, per unit of Air Control. */
	private static final double CUSTOM_ACCEL = 0.01;
	/** Boost mode multiplies Horizontal Boost by this. */
	private static final double BOOST_FACTOR = 2.0;
	/** Hard cap on the horizontal speed LongJump sets, in blocks per tick. */
	private static final double MAX_HORIZONTAL = 1.0;
	/** Ticks after a LongJump ends before a new one may start. */
	private static final int COOLDOWN_TICKS = 10;

	// ----- General -----
	private final ModuleEnabledSetting enabledSetting = this.add(new ModuleEnabledSetting(
			"enabled", "Enable LongJump",
			"Turn LongJump on or off. The card header, the mod row and the hotkey switch the same thing.",
			this::isEnabled, this::setEnabled), GROUP_GENERAL);
	private final ModeSetting jumpMode = this.add(new ModeSetting(
			"jump_mode", "Jump Mode",
			"Vanilla: the game's normal jump, Horizontal Boost added at takeoff and your speed held in the air. "
					+ "Boost: the same, with a stronger push: Horizontal Boost counts twice. Glide: more airtime: "
					+ "Vertical Boost at takeoff and slower falling by Gravity Multiplier. Custom: Glide plus "
					+ "horizontal acceleration: in the air your speed grows with Air Control while you hold a key.",
			List.of(MODE_VANILLA, MODE_BOOST, MODE_GLIDE, MODE_CUSTOM), MODE_CUSTOM), GROUP_GENERAL);
	private final BooleanSetting autoJump = this.add(new BooleanSetting(
			"auto_jump", "Auto Jump",
			"ON: LongJump jumps by itself as soon as you are on the ground, a movement key is held and the cooldown "
					+ "is over. OFF: LongJump only changes the jumps you start yourself with Space.",
			false), GROUP_GENERAL);
	private final BooleanSetting requireForward = this.add(new BooleanSetting(
			"require_forward", "Require Forward Input",
			"ON: LongJump only starts while you hold a forward key (W, also together with A or D), not for S or "
					+ "A/D alone. OFF: any movement key works: forward, backward and sideways.",
			false), GROUP_GENERAL);
	private final BooleanSetting preserveMomentum = this.add(new BooleanSetting(
			"preserve_momentum", "Preserve Momentum",
			"ON: the horizontal momentum you already have at takeoff is kept, Horizontal Boost is added to it, and "
					+ "the speed is held through the whole jump. OFF: the jump starts at Horizontal Boost only, "
					+ "along your keys (when no key is held, along your momentum); your earlier speed is dropped; "
					+ "the speed is still held in the air.",
			true), GROUP_GENERAL);

	// ----- Movement -----
	private final NumberSetting horizontalBoost = this.add(new NumberSetting(
			"horizontal_boost", "Horizontal Boost",
			"The horizontal push added at takeoff, in blocks per tick (20 ticks = 1 second). Boost mode doubles "
					+ "it; Vanilla, Glide and Custom add it once. The game's small normal air push adds about 0.02 "
					+ "on top of the held speed.",
			0.00, 1.00, 0.05, 0.20), GROUP_MOVEMENT);
	private final NumberSetting verticalBoost = this.add(new NumberSetting(
			"vertical_boost", "Vertical Boost",
			"Extra upward speed at takeoff, in blocks per tick. The game's own jump is 0.42, about 1.25 blocks "
					+ "high. Glide and Custom add it; Vanilla and Boost keep the game's normal jump.",
			0.00, 0.50, 0.01, 0.05), GROUP_MOVEMENT);
	private final NumberSetting airControl = this.add(new NumberSetting(
			"air_control", "Air Control",
			"How strongly your movement keys steer the jump. 0 keeps your takeoff line, 1 is the normal feel and 2 "
					+ "is the fastest: the direction turns 15% of the way to your keys per tick per point. In Custom "
					+ "it also sets the air acceleration: 0.01 speed per tick per point while you hold a key. It "
					+ "never changes the jump height.",
			0.00, 2.00, 0.05, 1.00), GROUP_MOVEMENT);
	private final NumberSetting gravityMultiplier = this.add(new NumberSetting(
			"gravity_multiplier", "Gravity Multiplier",
			"Gravity during the jump in Glide and Custom. 1.0 is the game's normal gravity; lower values fall "
					+ "slower and stay in the air longer; 0.0 takes gravity away for the jump. Vanilla and Boost "
					+ "always use normal gravity.",
			0.00, 1.00, 0.05, 0.80), GROUP_MOVEMENT);
	private final NumberSetting jumpDuration = this.add(new NumberSetting(
			"jump_duration", "Jump Duration",
			"The most airborne ticks LongJump changes your movement, in every mode (20 ticks = 1 second). After "
					+ "that the game moves you normally again, even if you are still in the air.",
			5.0, 60.0, 1.0, 20.0), GROUP_MOVEMENT);

	/** True while a LongJump is in progress: from takeoff until landing, the end of Jump Duration or a guard. */
	private boolean jumping;
	/** True from the start of a tick in which a jump starts (Space or Auto Jump), until the takeoff is added. */
	private boolean pending;
	/** Horizontal speed the jump holds, in blocks per tick: the stored velocity LongJump sets each airborne tick. */
	private double speed;
	/** Heading of the jump as a unit vector: the line it started on. Air Control turns it toward the keys. */
	private double headingX;
	private double headingZ;
	/** Direction the player moved in right before a Space jump, so the takeoff push follows the real movement. */
	private double pendingDirX;
	private double pendingDirZ;
	/** True when the player moved before the jump that is waiting for its jump tick. */
	private boolean pendingMomentum;
	/** Airborne ticks this jump has changed so far, counted against Jump Duration. */
	private int airTicks;
	/** Ticks left before a new LongJump may start. */
	private int cooldown;
	/** Player the jump belongs to, so a respawn or a new player starts fresh. */
	private LocalPlayer trackedPlayer;
	/** Level the jump belongs to, so a world change starts fresh. */
	private ClientLevel trackedLevel;

	public LongJumpMod() {
		super(ID, "LongJump", "Jump farther. Adds a controlled push at takeoff and keeps your speed through the jump.",
				ModCategory.MOVEMENT);
		// The jump detection and the start of an Auto Jump run before the game moves the player, so a
		// jump starts on the tick the key is pressed, like a real key press. The takeoff and the air
		// control run in onTick, after the game has moved the player.
		ClientTickEvents.START_CLIENT_TICK.register(this::onStartTick);
	}

	@Override
	public void onEnable() {
		this.reset();
	}

	@Override
	public void onDisable() {
		this.stop();
		this.trackedPlayer = null;
		this.trackedLevel = null;
	}

	/**
	 * Start of the tick, before the game moves the player: looks for a jump to
	 * start. With Auto Jump on and no Space held, LongJump jumps right here with
	 * the game's own jump; with Space held the game jumps on its own. In both
	 * cases the takeoff runs in onTick, after that jump tick.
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

		if (this.cooldown > 0) {
			this.cooldown--;
		}

		this.pending = false;

		if (!player.onGround()) {
			return; // in the air: only Space in the air, which the game does not jump on
		}

		if (this.jumping) {
			this.endJump(); // the jump never left the ground (blocked by a low ceiling): start over
			return;
		}

		if (this.cooldown > 0) {
			return; // just finished a LongJump: let the next jump be a normal one
		}

		// The keys as they are now: the game reads the same keys later this tick, so the jump
		// happens on the tick the key is pressed, like a real key press.
		Vec2 move = keyInput(client);
		boolean hasKey = move.x != 0.0F || move.y != 0.0F;

		if (this.requireForward.get() && move.y <= 0.0F) {
			return; // Require Forward Input: only start while a forward key is held
		}

		boolean jumpKey = jumpKeyDown(client);
		Vec3 delta = player.getDeltaMovement();
		boolean hasMomentum = delta.x * delta.x + delta.z * delta.z > MIN_MOMENTUM * MIN_MOMENTUM;
		boolean auto = this.autoJump.get() && hasKey;
		boolean manual = jumpKey && (hasKey || hasMomentum);

		if (!auto && !manual) {
			return; // no jump: standing still, no jump key, and Auto Jump is off
		}

		double momentum = Math.hypot(delta.x, delta.z);
		double moveDirX = hasMomentum ? delta.x / momentum : 0.0;
		double moveDirZ = hasMomentum ? delta.z / momentum : 0.0;

		if (!jumpKey) {
			// Auto Jump without Space: jump now, like the game would.
			player.jumpFromGround();
		}

		// Space: the game jumps by itself this tick. Either way the takeoff is added at the end of
		// the jump tick, along the way you moved right before it, before the jump tick's own push.
		this.pending = true;
		this.pendingMomentum = hasMomentum;
		this.pendingDirX = moveDirX;
		this.pendingDirZ = moveDirZ;
	}

	@Override
	public void onTick(Minecraft client) {
		LocalPlayer player = client.player;

		if (!this.canRun(client, player)) {
			this.stop();
			return;
		}

		this.track(player, client);

		Vec3 delta = player.getDeltaMovement();

		if (player.onGround()) {
			// Standing or the landing tick: the jump state resets here.
			this.pending = false;

			if (this.jumping) {
				this.endJump();
			}

			return;
		}

		if (!this.jumping) {
			if (!this.pending) {
				return; // no jump of ours in the air: the game's normal air movement
			}

			// The jump the game made this tick (Space, or Auto Jump). Rising after leaving the ground
			// means the jump went through; otherwise a low ceiling blocked it and nothing starts.
			this.pending = false;

			if (delta.y <= RISING_SPEED) {
				return;
			}

			if (!this.takeoff(player, player.input.getMoveVector(), this.pendingDirX, this.pendingDirZ,
					this.pendingMomentum)) {
				return;
			}

			delta = player.getDeltaMovement();
		}

		if (this.airTicks >= this.jumpDuration.get()) {
			// Jump Duration reached: stop changing the movement even though you are still in the air.
			this.endJump();
			return;
		}

		this.airTicks++;
		String mode = this.jumpMode.get();
		boolean custom = MODE_CUSTOM.equals(mode);

		Vec2 move = player.input.getMoveVector();
		boolean hasInput = move.x != 0.0F || move.y != 0.0F;
		Vec3 inputDir = rotateInput(move, player.getYRot());
		double speed = Math.min(this.speed, MAX_HORIZONTAL);

		// Speed: already held; Custom adds a little each tick while a key is held, up to the limit.
		if (custom && hasInput) {
			speed = Math.min(MAX_HORIZONTAL, speed + CUSTOM_ACCEL * this.airControl.get());
		}

		this.speed = speed;

		// Direction: the heading the jump started on. Air Control turns it toward your keys; with
		// Air Control 0 it stays exactly the takeoff line, whatever keys are held.
		double dirX = this.headingX;
		double dirZ = this.headingZ;

		if (hasInput && inputDir.lengthSqr() > 1.0E-6) {
			double turn = Math.min(1.0, this.airControl.get() * AIR_TURN);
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

		this.headingX = dirX;
		this.headingZ = dirZ;

		// Vertical speed: gravity, and in Glide and Custom part of the gravity this tick is given
		// back, so you fall by Gravity Multiplier. The jump never gains upward speed in the air.
		double y = delta.y;

		if (MODE_GLIDE.equals(mode) || custom) {
			double multiplier = this.gravityMultiplier.get();

			if (multiplier < 1.0) {
				y += player.getGravity() * (1.0 - multiplier) * AIR_DRAG;
			}
		}

		player.setDeltaMovement(dirX * speed, y, dirZ * speed);
	}

	/**
	 * Adds the takeoff right after the game's jump tick: the horizontal push
	 * along the way you move (or along your keys with Preserve Momentum off), the
	 * vertical boost in Glide and Custom, and the speed limit. Space jumps and
	 * Auto Jump both come through here, so they carry the same.
	 *
	 * @param moveDirX     unit direction of the movement before the jump, valid when {@code moved}
	 * @param moveDirZ     unit direction of the movement before the jump, valid when {@code moved}
	 * @param moved        true when the player moved before the jump
	 * @return true when the jump started
	 */
	private boolean takeoff(LocalPlayer player, Vec2 move, double moveDirX, double moveDirZ, boolean moved) {
		String mode = this.jumpMode.get();
		Vec3 delta = player.getDeltaMovement();
		double momentum = Math.hypot(delta.x, delta.z);
		Vec3 inputDir = rotateInput(move, player.getYRot());
		boolean hasInputDir = inputDir.lengthSqr() > 1.0E-6;
		boolean preserve = this.preserveMomentum.get();
		double dirX;
		double dirZ;

		if (preserve && moved) {
			// Keep the way you already moved before the jump: the push goes the same way. (The jump
			// tick pushes along where you look, so the movement before it is the honest direction.)
			dirX = moveDirX;
			dirZ = moveDirZ;
		} else if (hasInputDir) {
			// Standing start, or Preserve Momentum off: your keys pick the direction. The input
			// vector is normalized, so diagonals are not faster than straight movement.
			dirX = inputDir.x;
			dirZ = inputDir.z;
		} else if (moved) {
			// No key held, only momentum left (Preserve Momentum off): push along it.
			dirX = moveDirX;
			dirZ = moveDirZ;
		} else if (momentum > MIN_MOMENTUM) {
			dirX = delta.x / momentum;
			dirZ = delta.z / momentum;
		} else {
			return false; // no direction at all: a straight up jump is left to the game
		}

		double boost = this.horizontalBoost.get();

		if (MODE_BOOST.equals(mode)) {
			boost *= BOOST_FACTOR; // Boost: a stronger push at takeoff
		}

		// Preserve Momentum: the speed of the jump tick plus the push. Otherwise the jump starts
		// at Horizontal Boost only. The direction is a unit vector, so a diagonal jump carries
		// exactly as fast as a straight one.
		double horizontal = preserve ? momentum + boost : boost;

		if (horizontal > MAX_HORIZONTAL) {
			horizontal = MAX_HORIZONTAL; // Speed Limit: never carry more than the hard cap
		}

		double y = delta.y;

		if (MODE_GLIDE.equals(mode) || MODE_CUSTOM.equals(mode)) {
			// Vertical Boost: more upward speed at takeoff only. After the game's jump tick the speed
			// is already one tick on, so the boost takes the same step the air drag would take.
			y += this.verticalBoost.get() * AIR_DRAG;
		}

		player.setDeltaMovement(dirX * horizontal, y, dirZ * horizontal);
		this.speed = horizontal;
		this.headingX = dirX;
		this.headingZ = dirZ;
		this.jumping = true;
		this.airTicks = 0;
		return true;
	}

	/**
	 * True when LongJump may touch the player this tick.
	 */
	private boolean canRun(Minecraft client, LocalPlayer player) {
		if (player == null || client.level == null || !player.isAlive()) {
			return false; // world unloaded, player gone or dead
		}

		if (CustomClient.isModActive(FlyMod.ID)) {
			return false; // Fly moves the player itself while it is on
		}

		if (CustomClient.isModActive(GlideMod.ID) || CustomClient.isModActive(SpiderMod.ID)
				|| CustomClient.isModActive(BunnyHopMod.ID)) {
			// Glide, Spider and Bunny Hop move you themselves while they are on: LongJump stays off,
			// so two mods never fight over the same velocity.
			return false;
		}

		// A menu is open, or the game or another movement mode already moves you: riding, swimming,
		// a ladder or vine, real flight, an Elytra, Spectator mode or a Riptide spin.
		return client.screen == null && !player.isPassenger() && !player.isInWater() && !player.isInLava()
				&& !player.onClimbable() && !player.getAbilities().flying && !player.isFallFlying()
				&& !player.isSpectator() && !player.isAutoSpinAttack();
	}

	/**
	 * Starts fresh after a respawn, a world change or a new player, so no stale jump is carried over.
	 */
	private void track(LocalPlayer player, Minecraft client) {
		if (player != this.trackedPlayer || client.level != this.trackedLevel) {
			this.trackedPlayer = player;
			this.trackedLevel = client.level;
			this.reset();
		}
	}

	/**
	 * Ends the jump: back to the game's own air movement from the next tick, after a short cooldown.
	 */
	private void endJump() {
		this.reset();
		this.cooldown = COOLDOWN_TICKS;
	}

	/**
	 * Drops the jump state. The velocity stays what it is, so the game's normal movement takes over.
	 */
	private void stop() {
		this.reset();
		this.cooldown = 0;
	}

	/**
	 * Clears the jump state without touching the cooldown.
	 */
	private void reset() {
		this.jumping = false;
		this.pending = false;
		this.pendingMomentum = false;
		this.pendingDirX = 0.0;
		this.pendingDirZ = 0.0;
		this.speed = 0.0;
		this.headingX = 0.0;
		this.headingZ = 0.0;
		this.airTicks = 0;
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
	 * True while the jump key (Space) is held right now.
	 */
	private static boolean jumpKeyDown(Minecraft client) {
		Options options = client.options;
		return options != null && options.keyJump.isDown();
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
