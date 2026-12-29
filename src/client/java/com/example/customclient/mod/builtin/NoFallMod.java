package com.example.customclient.mod.builtin;

import com.example.customclient.conflict.ConflictGroup;
import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.network.OutboundMoveEvents;
import com.example.customclient.setting.ModuleEnabledSetting;
import com.example.customclient.setting.NumberSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;

/**
 * NoFall: clears the server's fall distance while you fall far enough, so a
 * long fall does no fall damage.
 *
 * <p>The server keeps its own fall distance. It grows from downward movement
 * packets while the server player is not on the ground, and it is applied as
 * fall damage when a landing packet arrives. A plain on-ground status packet
 * is not safe for this: once the server fall distance is above the safe fall
 * distance, that same packet applies fall damage before it resets the
 * distance. This module therefore sends a small upward reset step before the
 * real movement packet while you fall more than the Minimum Fall Distance.
 * The upward step clears the server fall distance without damage, and the
 * final packet returns the server to your real position.
 *
 * <p>The movement hook in {@link OutboundMoveEvents} catches the real falling
 * and landing packets before they leave. This also covers a fall that crosses
 * the Minimum Fall Distance on its landing tick and a fast fall whose last
 * drop is near the damage threshold. Your client position, motion, ground
 * state and client fall distance are not changed. The module does nothing
 * while you are on the ground, flying, on an Elytra, riding, climbing, in
 * water or lava, dead, in Spectator mode, or while Elytra Macing coordinates a
 * dive.
 *
 * <p>Fall distance is checked against the server's own fall handling in
 * Minecraft Java 1.21.11. The reset lift fits in the free space above your
 * head and is only 0.1 blocks, so it does not trigger fall damage itself.
 * State resets on landing, death, respawn, world change, disconnect, onEnable
 * and onDisable. The module declares the FALL_HEIGHT_SPOOF conflict group so
 * it yields to Fall Height Spoof and to the FallHeight Spoof sub-toggle of
 * Elytra Macing through the normal Conflict Manager.
 */
public final class NoFallMod extends ClientMod {
	public static final String ID = "no_fall";

	private static final String GROUP_GENERAL = "General";
	/** Small upward move used to clear the server fall distance without damage. */
	private static final double RESET_LIFT = 0.1;
	/** Smallest lift that still counts as an upward reset step. */
	private static final double MIN_RESET_LIFT = 0.01;

	private final ModuleEnabledSetting enabledSetting = this.add(new ModuleEnabledSetting(
			"enabled", "Enable NoFall",
			"Turn NoFall on or off. The card header, the mod row and the hotkey switch the same thing.",
			this::isEnabled, this::setEnabled), GROUP_GENERAL);
	private final NumberSetting minimumFallDistance = this.add(new NumberSetting(
			"minimum_fall_distance", "Minimum Fall Distance",
			"Clear the server fall distance only after you have fallen more than this many blocks. "
					+ "Shorter falls keep their normal fall behavior.",
			1.0, 10.0, 0.5, 2.0, " blocks"), GROUP_GENERAL);

	/** Player the tracked fall belongs to. */
	private LocalPlayer trackedPlayer;
	/** True after an air packet was seen for the current fall. */
	private boolean airTracked;
	/** Last airborne packet height and client fall distance, for landing detection. */
	private double lastAirY;
	private double lastAirFallDistance;
	/** True after this module cleared the server fall distance during this fall. */
	private boolean protectedAirborne;
	/** Last player tick in which an air reset was sent. */
	private int lastResetTick = Integer.MIN_VALUE;
	/** True while the module sends its own movement packets. */
	private boolean sendingSynthetic;

	public NoFallMod() {
		super(ID, "NoFall", "Prevents fall damage by resetting your fall distance with the server.",
				ModCategory.PLAYER_UTILITIES);
		this.addConflictGroups(ConflictGroup.FALL_HEIGHT_SPOOF);
		OutboundMoveEvents.register(this::onOutboundMove);
	}

	@Override
	public void onEnable() {
		this.resetState();
	}

	@Override
	public void onDisable() {
		this.resetState();
	}

	@Override
	public void onTick(Minecraft client) {
		LocalPlayer player = client == null ? null : client.player;

		if (player == null || client.level == null || player.connection == null) {
			this.resetState();
			return;
		}

		this.trackPlayer(player);

		if (!this.isEnabled()) {
			return;
		}

		if (ElytraMacingMod.isOrchestrating() || !this.canProtect(player)) {
			this.clearAirState();
			return;
		}

		if (player.onGround()) {
			this.clearAirState();
			return;
		}

		if (player.fallDistance <= this.minimumFallDistance.get()) {
			this.rememberAir(player.getY(), player.fallDistance);
			return;
		}

		if (player.tickCount != this.lastResetTick
				&& this.sendAirCleanup(player, player.getX(), player.getY(), player.getZ(), false)) {
			this.lastResetTick = player.tickCount;
			this.protectedAirborne = true;
		}

		this.rememberAir(player.getY(), player.fallDistance);
	}

	/**
	 * Runs before every real client movement packet goes out. Falling packets
	 * get a safe reset sequence first; a landing packet gets a landing cleanup
	 * first when the fall reached the Minimum Fall Distance.
	 */
	private void onOutboundMove(ServerboundMovePlayerPacket packet) {
		if (this.sendingSynthetic || !this.isEnabled()) {
			return;
		}

		Minecraft client = Minecraft.getInstance();

		if (client == null) {
			return;
		}

		LocalPlayer player = client.player;

		if (player == null || client.level == null || player.connection == null) {
			this.resetState();
			return;
		}

		this.trackPlayer(player);

		if (ElytraMacingMod.isOrchestrating() || !this.canProtect(player)) {
			this.clearAirState();
			return;
		}

		boolean hasPosition = packet.hasPosition();
		double px = hasPosition ? packet.getX(player.getX()) : player.getX();
		double py = hasPosition ? packet.getY(player.getY()) : player.getY();
		double pz = hasPosition ? packet.getZ(player.getZ()) : player.getZ();
		boolean onGround = packet.isOnGround();
		boolean horizontalCollision = packet.horizontalCollision();

		if (onGround && player.onGround()) {
			// Client fall distance is already reset on the landing tick, so use the last air packet.
			double estimatedFall = this.estimatedFallDistance(py);
			boolean wasProtected = this.protectedAirborne;
			double threshold = this.minimumFallDistance.get();
			this.clearAirState();

			if ((wasProtected || estimatedFall > threshold)
					&& this.prepareLandingCleanup(player, px, py, pz, hasPosition, horizontalCollision)) {
				this.lastResetTick = player.tickCount;
			}

			return;
		}

		if (onGround) {
			// Not a real landing for the local player; do not touch the server ground flag.
			return;
		}

		double threshold = this.minimumFallDistance.get();

		if (player.fallDistance > threshold && player.tickCount != this.lastResetTick) {
			if (this.sendAirCleanup(player, px, py, pz, hasPosition)) {
				this.lastResetTick = player.tickCount;
				this.protectedAirborne = true;
			}
		}

		this.rememberAir(py, player.fallDistance);
	}

	/**
	 * Clears the server ground flag, moves up a small step and then back to the
	 * target position. The upward step resets the server fall distance without
	 * fall damage; the final packet puts the server back at your real position.
	 */
	private boolean sendAirCleanup(LocalPlayer player, double x, double y, double z, boolean realPacketHasPosition) {
		if (player.connection == null || player.level() == null) {
			return false;
		}

		double lift = this.maxFreeLiftAbove(player, RESET_LIFT);

		if (lift <= 0.0) {
			return false;
		}

		boolean horizontalCollision = player.horizontalCollision;
		this.sendingSynthetic = true;

		try {
			this.sendLiftAndClear(x, y, z, lift, horizontalCollision);

			if (!realPacketHasPosition) {
				// A rotation or status packet keeps the server position; return to the real position here.
				this.sendPositionPacket(x, y, z, false, horizontalCollision);
			}
		} finally {
			this.sendingSynthetic = false;
		}

		return true;
	}

	/**
	 * Prepares the server state for a real landing packet that is about to go
	 * out. The small lift clears the server fall distance and the real landing
	 * packet then lands from only a 0.1-block drop, below the damage threshold.
	 */
	private boolean prepareLandingCleanup(LocalPlayer player, double x, double y, double z,
			boolean realPacketHasPosition, boolean horizontalCollision) {
		if (player.connection == null || player.level() == null) {
			return false;
		}

		double lift = this.maxFreeLiftAbove(player, RESET_LIFT);

		if (lift <= 0.0) {
			return false;
		}

		this.sendingSynthetic = true;

		try {
			this.sendLiftAndClear(x, y, z, lift, horizontalCollision);

			if (!realPacketHasPosition) {
				// Land explicitly before the real status-only or rotation landing packet follows.
				this.sendPositionPacket(x, y, z, true, horizontalCollision);
			}
		} finally {
			this.sendingSynthetic = false;
		}

		return true;
	}

	/**
	 * Clears the server ground flag, moves near the target and then up by the
	 * lift. The second move is upward, so the server resets its fall distance
	 * without applying fall damage.
	 */
	private void sendLiftAndClear(double x, double y, double z, double lift, boolean horizontalCollision) {
		this.sendStatusPacket(false, horizontalCollision);
		this.sendPositionPacket(x, y + lift * 0.25, z, false, horizontalCollision);
		this.sendPositionPacket(x, y + lift, z, false, horizontalCollision);
	}

	private void sendStatusPacket(boolean onGround, boolean horizontalCollision) {
		LocalPlayer player = this.trackedPlayer;

		if (player != null && player.connection != null) {
			player.connection.send(new ServerboundMovePlayerPacket.StatusOnly(onGround, horizontalCollision));
		}
	}

	private void sendPositionPacket(double x, double y, double z, boolean onGround, boolean horizontalCollision) {
		LocalPlayer player = this.trackedPlayer;

		if (player != null && player.connection != null) {
			player.connection.send(new ServerboundMovePlayerPacket.Pos(x, y, z, onGround, horizontalCollision));
		}
	}

	/** Largest part of the wanted lift that fits above the player's head, or 0. */
	private double maxFreeLiftAbove(LocalPlayer player, double wanted) {
		if (player.level() == null) {
			return 0.0;
		}

		for (double lift = wanted; lift >= MIN_RESET_LIFT; lift -= 0.01) {
			if (player.level().noCollision(player, player.getBoundingBox().move(0.0, lift, 0.0))) {
				return lift;
			}
		}

		return 0.0;
	}

	/**
	 * Fall distance at the landing point from the last airborne packet plus the
	 * drop to the landing height. The client already reset its own fall
	 * distance before sending the landing packet.
	 */
	private double estimatedFallDistance(double landingY) {
		if (!this.airTracked) {
			return 0.0;
		}

		double drop = Math.max(0.0, this.lastAirY - landingY);
		return this.lastAirFallDistance + drop;
	}

	private boolean canProtect(LocalPlayer player) {
		return !player.isDeadOrDying() && player.isAlive() && !player.isSpectator() && !player.isFallFlying()
				&& !player.isPassenger() && !player.getAbilities().flying && !player.isInWater() && !player.isInLava()
				&& !player.onClimbable();
	}

	private void trackPlayer(LocalPlayer player) {
		if (this.trackedPlayer != player) {
			this.resetState();
			this.trackedPlayer = player;
		}
	}

	private void rememberAir(double y, double fallDistance) {
		this.airTracked = true;
		this.lastAirY = y;
		this.lastAirFallDistance = fallDistance;
	}

	private void clearAirState() {
		this.airTracked = false;
		this.lastAirY = 0.0;
		this.lastAirFallDistance = 0.0;
		this.protectedAirborne = false;
		this.lastResetTick = Integer.MIN_VALUE;
	}

	private void resetState() {
		this.trackedPlayer = null;
		this.clearAirState();
	}
}
