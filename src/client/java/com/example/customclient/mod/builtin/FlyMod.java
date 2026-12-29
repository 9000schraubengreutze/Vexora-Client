package com.example.customclient.mod.builtin;

import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.movement.FlightMode;
import com.example.customclient.movement.FlightModes;
import com.example.customclient.setting.BooleanSetting;
import com.example.customclient.setting.ModeSetting;
import com.example.customclient.setting.ModuleEnabledSetting;
import com.example.customclient.setting.NumberSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

/**
 * Movement mod: free flight. W A S D move, Space goes up, Shift goes down.
 *
 * <p>Flight Mode picks how the module flies:
 * <ul>
 * <li><b>Vanilla</b> turns on Minecraft's own flying where the game permits it
 * (Creative or Spectator mode, or a server that allows flying) and leaves
 * movement and speed to the game.</li>
 * <li><b>Motion</b> sets the player's velocity every tick on the client. It
 * needs no flight permission: it works in singleplayer in any mode, and on a
 * multiplayer server only as far as the server accepts the movement.</li>
 * <li><b>Creative</b> uses the real flying state where the game permits it,
 * with the module's own controls and speed settings.</li>
 * </ul>
 * Motion and Creative move the player in {@code PlayerTravelMixin} instead of
 * vanilla travel, so they set gravity-free velocity from the movement keys.
 * When Fly turns off, the vanilla travel and, for the modes that used it, the
 * flying state come back.
 */
public final class FlyMod extends ClientMod {
	public static final String ID = "fly";

	private static final String GROUP_GENERAL = "General";
	private static final String GROUP_FLIGHT = "Flight";

	/** Fastest downward speed from gravity when Disable Gravity is off, blocks per tick. */
	private static final double TERMINAL_FALL = -3.92;
	/** Vanilla air drag, applied to the gravity fall. */
	private static final double AIR_DRAG = 0.98;

	private static FlyMod instance;

	// ----- General -----
	private final ModuleEnabledSetting enabledSetting = this.add(new ModuleEnabledSetting(
			"enabled", "Enable Fly",
			"Turn Fly on or off. The card header, the mod row and the hotkey switch the same thing.",
			this::isEnabled, this::setEnabled), GROUP_GENERAL);

	// ----- Flight -----
	private final ModeSetting flightMode = this.add(new ModeSetting(
			"flight_mode", "Flight Mode",
			"Vanilla: Minecraft's own flight, where the game allows flight (Creative or Spectator mode, or a "
					+ "server that allows flying). Motion: the client sets your velocity from the movement keys "
					+ "every tick; works in singleplayer in any mode. Creative: the real flying state where "
					+ "allowed, with the module's controls and speeds.",
			FlightModes.names(), FlightModes.MOTION), GROUP_FLIGHT);
	private final NumberSetting horizontalSpeed = this.add(new NumberSetting(
			"horizontal_speed", "Horizontal Speed",
			"Sideways flight speed in blocks per tick for Motion and Creative modes. Vanilla mode keeps the "
					+ "game's own flight speed.",
			0.05, 1.0, 0.05, 0.30), GROUP_FLIGHT);
	private final NumberSetting verticalSpeed = this.add(new NumberSetting(
			"vertical_speed", "Vertical Speed",
			"Up and down flight speed in blocks per tick for Motion and Creative modes. Space goes up, Shift "
					+ "goes down.",
			0.05, 1.0, 0.05, 0.20), GROUP_FLIGHT);
	private final NumberSetting speedMultiplier = this.add(new NumberSetting(
			"speed_multiplier", "Speed Multiplier",
			"Multiplies Horizontal Speed and Vertical Speed in Motion and Creative modes.",
			0.25, 3.0, 0.05, 1.0), GROUP_FLIGHT);
	private final BooleanSetting disableGravity = this.add(new BooleanSetting(
			"disable_gravity", "Disable Gravity",
			"Motion and Creative modes: when ON, you hover when no up or down key is held. When OFF, gravity "
					+ "pulls you down when you do not hold Space. Vanilla mode flies without gravity.",
			true), GROUP_FLIGHT);

	/** Mode that was ticked last, so a mode switch can undo the old mode's changes first. */
	private FlightMode appliedMode;
	/** Mode that moves the player with the velocity controller on this tick, or null when vanilla travel must run. */
	private FlightMode travelMode;
	/** True after the action bar hint for a mode that needs flight permission here. */
	private boolean hintedNeedsPermission;

	public FlyMod() {
		super(ID, "Fly", "Fly freely through the air. W A S D move, Space up, Shift down.", ModCategory.MOVEMENT);
		instance = this;
	}

	@Override
	public void onEnable() {
		this.hintedNeedsPermission = false;
	}

	@Override
	public void onTick(Minecraft client) {
		LocalPlayer player = client.player;

		if (player == null || client.level == null || !player.isAlive()) {
			// World unloaded, player gone or dead: drop the state. A new player or
			// world starts clean, so nothing stale is carried over.
			this.stopMode(null);
			return;
		}

		FlightMode mode = FlightModes.byName(this.flightMode.get());

		if (mode != this.appliedMode) {
			// Mode changed while Fly is on: undo the old mode before the new one starts.
			if (this.appliedMode != null) {
				this.appliedMode.release(player);
			}

			this.appliedMode = mode;
			this.hintedNeedsPermission = false;
		}

		if (player.isPassenger()) {
			// Riding a boat, horse or minecart: the vehicle moves the player, not Fly.
			mode.release(player);
			this.travelMode = null;
			return;
		}

		if (!mode.isAvailable(player)) {
			// Where the game does not permit flight, the mode does nothing. It never
			// grants the permission itself.
			mode.release(player);
			this.travelMode = null;

			if (!this.hintedNeedsPermission) {
				this.hintedNeedsPermission = true;
				player.displayClientMessage(Component.literal(
						"Fly: " + mode.displayName() + " mode needs flight permission here. Use Motion mode."), true);
			}

			return;
		}

		this.hintedNeedsPermission = false;
		mode.tick(player);
		this.travelMode = mode.usesVelocityControl() ? mode : null;
	}

	@Override
	public void onDisable() {
		this.stopMode(Minecraft.getInstance().player);
	}

	/**
	 * Releases the mode in use and clears the module state.
	 */
	private void stopMode(LocalPlayer player) {
		if (this.appliedMode != null) {
			this.appliedMode.release(player);
			this.appliedMode = null;
		}

		this.hintedNeedsPermission = false;
		this.travelMode = null;
	}

	/**
	 * Called by {@code PlayerTravelMixin} at the head of {@code Player.travel}
	 * for the local player. Moves the player with the module's flight velocity
	 * when Fly is on in a mode that uses the velocity controller. Returns true
	 * when vanilla travel must be skipped for this tick.
	 */
	public static boolean applyTravel(LocalPlayer player) {
		FlyMod mod = instance;

		if (mod == null || mod.travelMode == null || !mod.isEnabled() || player == null || !player.isAlive()
				|| player.isPassenger() || !mod.travelMode.isAvailable(player)) {
			return false;
		}

		mod.moveWithVelocity(player);
		return true;
	}

	/**
	 * One tick of velocity flight: horizontal speed from W A S D along your
	 * facing, vertical speed from Space and Shift. The velocity is set fresh
	 * every tick, so there is no build-up or drift.
	 */
	private void moveWithVelocity(LocalPlayer player) {
		double multiplier = this.speedMultiplier.get();
		double horizontal = this.horizontalSpeed.get() * multiplier;
		double vertical = this.verticalSpeed.get() * multiplier;
		Vec3 direction = rotateInput(player.input.getMoveVector(), player.getYRot());
		Input keys = player.input.keyPresses;
		int upDown = (keys.jump() ? 1 : 0) - (keys.shift() ? 1 : 0);
		double y;

		if (upDown > 0) {
			y = vertical;
		} else if (upDown < 0) {
			y = -vertical;
		} else if (this.disableGravity.get()) {
			y = 0.0;
		} else {
			// Gravity stays on: fall like the game does. Space and Shift still set the
			// vertical speed, so you can climb or dive out of the fall at any time.
			y = Math.max(TERMINAL_FALL, (player.getDeltaMovement().y - player.getGravity()) * AIR_DRAG);
		}

		Vec3 motion = new Vec3(direction.x * horizontal, y, direction.z * horizontal);
		// No fall distance builds up during flight. After Fly turns off, a fall starts
		// from zero and normal fall damage applies.
		player.resetFallDistance();
		player.setDeltaMovement(motion);

		// Shift descends. Keep vanilla sneak rules (slow movement, edge stop) out of
		// this move: LocalPlayer.isShiftKeyDown() reads the key input, so clear the
		// shift bit of this tick's input for the move and put it back afterwards.
		if (keys.shift()) {
			player.setShiftKeyDown(false);
			player.input.keyPresses = new Input(keys.forward(), keys.backward(), keys.left(), keys.right(),
					keys.jump(), false, keys.sprint());
			player.move(MoverType.SELF, motion);
			player.input.keyPresses = keys;
			player.setShiftKeyDown(true);
		} else {
			player.move(MoverType.SELF, motion);
		}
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
