package com.example.customclient.mod.builtin;

import com.example.customclient.conflict.ConflictGroup;

import java.util.List;

import com.example.customclient.combat.AttackEvents;
import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.network.OutboundMoveEvents;
import com.example.customclient.setting.BooleanSetting;
import com.example.customclient.setting.ModeSetting;
import com.example.customclient.setting.ModuleEnabledSetting;
import com.example.customclient.setting.NumberSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * FallHeight Spoof: raises the fall distance the server records for your Mace
 * hits, so Mace smash bonuses can start from smaller jumps.
 *
 * <p>The server keeps its own fall distance for your player. It grows when a
 * movement packet shows you moving down while not on the ground, and it resets
 * when a packet shows you on the ground or moving up. The Mace reads that
 * server-side fall distance when it calculates the smash bonus, which needs
 * more than 1.5 blocks.
 *
 * <p>Before an attack packet goes out, the module sends two position packets
 * that move the server player up by the Spoof Height and then back down to the
 * real position, with on-ground false. The upward move clears the old server
 * fall distance and the downward move records the chosen height. The attack
 * packet then arrives with that fall distance. Packet mode sends only these
 * packets and leaves your own position, motion and fall distance alone. Motion
 * mode also moves your local player up and back down for the two packets, then
 * restores your position, velocity, ground state and fall distance at once.
 * Spoof Height is the height added; 0 turns spoofing off, and the height is
 * capped by the free space above your head and by the 10-block limit.
 *
 * <p>Only On Attack limits spoofing to attacks. With it off, the module also
 * keeps the spoof height active while you fall in the air, so the next hit
 * already has the extra height even before its attack packet. Only While
 * Holding Mace limits the module to a Mace in your main hand. It is checked
 * when the attack is prepared, after other Mace modules have selected their
 * item for the hit. While you are on an Elytra, flying, riding, climbing, in
 * water or in lava, the server either resets or ignores fall distance, so the
 * module does nothing there.
 *
 * <p>Reset After Hit puts the server fall state back at the end of the hit
 * tick, after the attack packet: small upward and landing packets clear the
 * spoofed fall distance without fall damage and restore your real ground
 * state. With it off, the spoofed state stays until you land, disable the
 * module or the server clears it. A landing packet is caught before it leaves
 * through {@link OutboundMoveEvents}, so the spoofed height never turns into
 * fall damage when you land. Disabling the module, opening a screen, a loading
 * overlay, death or a world change also ends the state safely. All settings use
 * the normal {@link ClientMod} settings and are saved in the config.
 */
public final class FallHeightSpoofMod extends ClientMod {
	public static final String ID = "fall_height_spoof";

	public static final String MODE_PACKET = "Packet";
	public static final String MODE_MOTION = "Motion";

	private static final String GROUP_GENERAL = "General";
	/** Largest spoof height in blocks, inside the server's 10-block move limit. */
	private static final double MAX_SPOOF_HEIGHT = 10.0;
	/** Small upward move used to clear the server fall distance without damage. */
	private static final double RESET_LIFT = 0.1;
	/** Smallest spoof height that still counts as a spoof. */
	private static final double MIN_SPOOF_HEIGHT = 0.05;
	/** Step used to find free space above the player's head. */
	private static final double CLEARANCE_STEP = 0.05;

	private final ModuleEnabledSetting enabledSetting = this.add(new ModuleEnabledSetting(
			"enabled", "Enable FallHeight Spoof",
			"Turn FallHeight Spoof on or off. The card header, the mod row and the hotkey switch the same thing.",
			this::isEnabled, this::setEnabled), GROUP_GENERAL);
	private final ModeSetting mode = this.add(new ModeSetting(
			"mode", "Mode",
			"Packet sends only the height packets and does not touch your position or motion. Motion also moves your "
					+ "local player up and back down for those packets, then restores your position, motion and fall "
					+ "distance at once.",
			List.of(MODE_PACKET, MODE_MOTION), MODE_PACKET), GROUP_GENERAL);
	private final NumberSetting spoofHeight = this.add(new NumberSetting(
			"spoof_height", "Spoof Height / Offset",
			"Blocks added to the fall distance the server records for your Mace hit. 0 turns spoofing off. The "
					+ "height is capped by the free space above your head and by 10 blocks. Reset After Hit clears it "
					+ "again; on landing it is cleared before the landing packet goes out.",
			0.0, MAX_SPOOF_HEIGHT, 0.5, 3.0, " blocks"), GROUP_GENERAL);
	private final BooleanSetting onlyWhileHoldingMace = this.add(new BooleanSetting(
			"only_while_holding_mace", "Only While Holding Mace",
			"Only spoof while a Mace is in your main hand. The check runs when an attack is prepared, after other "
					+ "Mace modules have selected their item for the hit. When off, any held item can spoof.",
			true), GROUP_GENERAL);
	private final BooleanSetting onlyOnAttack = this.add(new BooleanSetting(
			"only_on_attack", "Only On Attack",
			"Spoof only for outgoing attacks, right before the attack packet. When off, the module also keeps the "
					+ "spoof height active while you fall, so the next hit already has the extra height.",
			true), GROUP_GENERAL);
	private final BooleanSetting resetAfterHit = this.add(new BooleanSetting(
			"reset_after_hit", "Reset After Hit",
			"Clear the spoofed fall distance and restore your real ground state at the end of the hit tick, after "
					+ "the attack packet. When off, the spoofed server state stays until you land, disable the module "
					+ "or the server clears it.",
			true), GROUP_GENERAL);

	/** Player the current server position and state belong to. */
	private LocalPlayer trackedPlayer;
	/** True while the server holds a fall distance from this module's spoof. */
	private boolean spoofActive;
	/** True when the active spoof was made while the player stood on the ground. */
	private boolean spoofGrounded;
	/** True when the current attack call prepared a spoof and awaits the after-attack cleanup. */
	private boolean attackSpoofed;
	/** True after a reset on hit while still falling, until the next landing. */
	private boolean continuousHoldUntilLanding;
	/** True while the module sends its own movement packets, so the move hook ignores them. */
	private boolean sendingSynthetic;
	/** Last server height this module knows about from real or synthetic movement packets. */
	private boolean serverPosKnown;
	private double serverY;

	public FallHeightSpoofMod() {
		super(ID, "FallHeight Spoof",
				"Raises the fall distance the server records before a Mace hit so smash bonuses start from smaller jumps.",
				ModCategory.MACE);
		this.addConflictGroups(ConflictGroup.FALL_HEIGHT_SPOOF);
		AttackEvents.register(this::onAttack);
		AttackEvents.registerAfter(this::afterAttack);
		OutboundMoveEvents.register(this::onOutboundMove);
	}

	@Override
	public void onEnable() {
		LocalPlayer player = Minecraft.getInstance().player;

		if (this.spoofActive && player != null && player == this.trackedPlayer) {
			this.cleanupAndClear(player, player.onGround());
		} else {
			this.clearState();
		}
	}

	@Override
	public void onDisable() {
		LocalPlayer player = Minecraft.getInstance().player;

		if (this.spoofActive && player != null && player == this.trackedPlayer) {
			this.cleanupAndClear(player, player.onGround());
		} else {
			this.clearState();
		}
	}

	/**
	 * Called by {@link AttackEvents} before the carried-item packet and the
	 * attack packet go out. Sends the spoof packets so the attack sees the
	 * taller fall distance on the server.
	 */
	private void onAttack(Player attacker, Entity target) {
		if (!(attacker instanceof LocalPlayer player)) {
			return;
		}

		if (ElytraMacingMod.isOrchestrating()) {
			return;
		}

		Minecraft client = Minecraft.getInstance();

		if (client == null || client.player != player || !this.isEnabled() || !this.canWork(client, player)) {
			return;
		}

		this.trackPlayer(player);

		if (!this.conditionsAllow(player)) {
			if (this.spoofActive) {
				this.cleanupAndClear(player, player.onGround());
			}

			return;
		}

		double height = this.effectiveSpoofHeight(player);

		if (height <= 0.0) {
			if (this.spoofActive) {
				this.cleanupAndClear(player, player.onGround());
			}

			return;
		}

		if (this.applySpoof(player, height)) {
			this.attackSpoofed = true;
		} else if (this.spoofActive) {
			// A fall spoof was already active from continuous mode; still clean it after this hit.
			this.attackSpoofed = true;
		}
	}

	/**
	 * Called by {@link AttackEvents} at the end of the attack call, after the
	 * attack packet has gone out. With Reset After Hit on, the spoofed server
	 * fall state is cleared before the next real movement packet can turn it
	 * into fall damage.
	 */
	private void afterAttack(Player attacker, Entity target) {
		if (!(attacker instanceof LocalPlayer player) || player != this.trackedPlayer || !this.attackSpoofed) {
			return;
		}

		this.attackSpoofed = false;

		if (!this.resetAfterHit.get()) {
			return;
		}

		if (this.spoofActive) {
			this.cleanupAndClear(player, player.onGround());
		}

		if (!this.onlyOnAttack.get() && !player.onGround()) {
			// Keep the cleared state until the next landing; a new attack still spoofs on its own.
			this.continuousHoldUntilLanding = true;
		}
	}

	@Override
	public void onTick(Minecraft client) {
		LocalPlayer player = client.player;

		if (player == null || client.level == null || client.gameMode == null || client.options == null) {
			this.clearState();
			return;
		}

		if (this.trackedPlayer != player) {
			this.clearState();
			this.trackedPlayer = player;
			this.rememberServerPosition(player.getY());
		}

		if (!this.isEnabled()) {
			return;
		}

		if (ElytraMacingMod.isOrchestrating()) {
			return;
		}

		if (player.isDeadOrDying() || !player.isAlive() || player.isSpectator()) {
			this.clearState();
			return;
		}

		if (client.getOverlay() != null || client.screen != null || player.connection == null) {
			if (this.spoofActive) {
				this.cleanupAndClear(player, player.onGround());
			} else {
				this.clearState();
			}

			return;
		}

		if (!this.conditionsAllow(player)) {
			if (this.spoofActive) {
				this.cleanupAndClear(player, player.onGround());
			}

			return;
		}

		if (this.spoofActive && this.effectiveSpoofHeight(player) <= 0.0) {
			// The slider or the headroom no longer allows a spoof; clear the old server state.
			this.cleanupAndClear(player, player.onGround());
			return;
		}

		if (player.onGround()) {
			this.continuousHoldUntilLanding = false;

			if (this.spoofActive && !this.spoofGrounded) {
				// Fallback for a landing the movement hook did not see.
				this.cleanupAndClear(player, true);
			}

			return;
		}

		if (player.getDeltaMovement().y > 0.0) {
			// Real upward movement makes the server reset its fall distance; wait for the next fall.
			this.spoofActive = false;
			this.spoofGrounded = false;
			this.attackSpoofed = false;
			return;
		}

		if (this.onlyOnAttack.get() || this.continuousHoldUntilLanding) {
			return;
		}

		if (this.spoofActive) {
			return;
		}

		double height = this.effectiveSpoofHeight(player);

		if (height > 0.0) {
			this.applySpoof(player, height);
		}
	}

	/** Cancels standalone spoof state when a coordinated dive takes over. */
	public void yieldForOrchestration(LocalPlayer player) {
		if (this.spoofActive && player != null && player == this.trackedPlayer) {
			this.cleanupAndClear(player, player.onGround());
		} else {
			this.attackSpoofed = false;
			this.continuousHoldUntilLanding = false;
		}
	}

	/**
	 * Prepares the spoof packets for the Elytra Macing coordinator's Mace hit.
	 * The attack packet goes out after this call and the after-attack listener
	 * clears the state.
	 */
	public void orchestratedAttack(LocalPlayer player) {
		if (player == null || player.connection == null || player.level() == null) {
			return;
		}

		Minecraft client = Minecraft.getInstance();

		if (client == null || client.player != player || !this.canWork(client, player)) {
			return;
		}

		this.trackPlayer(player);

		if (!this.conditionsAllow(player)) {
			return;
		}

		double height = this.effectiveSpoofHeight(player);

		if (height <= 0.0) {
			return;
		}

		if (this.applySpoof(player, height)) {
			this.attackSpoofed = true;
		}
	}

	/**
	 * Called by {@link OutboundMoveEvents} before every real client movement
	 * packet goes out. A landing packet gets a small clear-and-land sequence
	 * first, so the spoofed fall distance is never applied as fall damage. An
	 * upward packet clears the active flag because the server resets its fall
	 * distance for an upward move.
	 */
	private void onOutboundMove(ServerboundMovePlayerPacket packet) {
		if (this.sendingSynthetic || (!this.isEnabled() && !this.spoofActive)) {
			return;
		}

		LocalPlayer player = this.trackedPlayer;
		Minecraft client = Minecraft.getInstance();

		if (player == null || client == null || client.player != player || player.connection == null) {
			return;
		}

		boolean hasPosition = packet.hasPosition();
		double px = packet.getX(player.getX());
		double py = packet.getY(player.getY());
		double pz = packet.getZ(player.getZ());
		boolean onGround = packet.isOnGround();
		boolean horizontalCollision = packet.horizontalCollision();

		if (this.spoofActive) {
			if (onGround) {
				if (this.prepareLandingCleanup(player, px, py, pz, hasPosition, horizontalCollision)) {
					this.spoofActive = false;
					this.spoofGrounded = false;
					this.attackSpoofed = false;

					if (hasPosition) {
						this.rememberServerPosition(py);
					}
				}

				return;
			}

			if (hasPosition && this.serverPosKnown && py > this.serverY + 1.0E-4) {
				// The real packet moves the server player up; its fall distance resets there.
				this.spoofActive = false;
				this.spoofGrounded = false;
			}
		}

		if (hasPosition) {
			this.rememberServerPosition(py);
		}
	}

	/**
	 * Sends the spoof packets: a move up by the height and a move back down to
	 * the real position, both with on-ground false. The first move clears the
	 * old server fall distance and the second records the height.
	 */
	private boolean applySpoof(LocalPlayer player, double height) {
		if (player.connection == null) {
			return false;
		}

		double x = player.getX();
		double y = player.getY();
		double z = player.getZ();
		boolean horizontalCollision = player.horizontalCollision;
		boolean motionMode = MODE_MOTION.equals(this.mode.get());
		Vec3 savedPosition = null;
		Vec3 savedVelocity = null;
		boolean savedOnGround = false;
		double savedFallDistance = 0.0;

		if (motionMode) {
			savedPosition = player.position();
			savedVelocity = player.getDeltaMovement();
			savedOnGround = player.onGround();
			savedFallDistance = player.fallDistance;
		}

		this.sendingSynthetic = true;

		try {
			if (motionMode) {
				player.setPos(x, y + height, z);
				player.setOnGround(false);
				player.setDeltaMovement(0.0, 0.0, 0.0);
			}

			// Clear the server ground flag first, so its upward move does not also trigger a jump.
			this.sendStatusPacket(false, horizontalCollision);
			this.sendPositionPacket(x, y + height, z, false, horizontalCollision);

			if (motionMode) {
				player.setPos(savedPosition.x, savedPosition.y, savedPosition.z);
				player.setDeltaMovement(savedVelocity);
				player.setOnGround(savedOnGround);
				player.fallDistance = savedFallDistance;
			}

			this.sendPositionPacket(x, y, z, false, horizontalCollision);
		} finally {
			this.sendingSynthetic = false;
		}

		this.spoofActive = true;
		this.spoofGrounded = savedOnGround || player.onGround();
		this.rememberServerPosition(y);
		return true;
	}

	/**
	 * Clears spoofed server fall distance and restores the real ground state.
	 * Used after a hit, when disabling and when ending the state.
	 */
	private void cleanupAndClear(LocalPlayer player, boolean actualOnGround) {
		if (player == null || player.connection == null || player.level() == null) {
			this.clearState();
			return;
		}

		double x = player.getX();
		double y = player.getY();
		double z = player.getZ();
		boolean horizontalCollision = player.horizontalCollision;

		if (!this.sendResetSequence(player, x, y, z, actualOnGround, horizontalCollision)) {
			// Keep the guard, so the next landing packet can try again before it goes out.
			return;
		}

		this.rememberServerPosition(y);
		this.spoofActive = false;
		this.spoofGrounded = false;
		this.attackSpoofed = false;
	}

	/**
	 * Prepares the server state for a real landing packet that is about to go
	 * out. Moves the server player near the landing spot, then up a small free
	 * lift to clear fall distance, then down onto the real position. When the
	 * real packet has no position, a final position packet lands the server
	 * player before the real status packet follows.
	 */
	private boolean prepareLandingCleanup(LocalPlayer player, double landingX, double landingY, double landingZ,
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
			// Move near the landing spot first, so a fast fall cannot leave the server far above it.
			this.sendLiftAndClear(landingX, landingY, landingZ, lift, horizontalCollision);

			if (!realPacketHasPosition) {
				// A status-only or rotation packet keeps the server position, so land with a position packet first.
				this.sendPositionPacket(landingX, landingY, landingZ, true, horizontalCollision);
				this.rememberServerPosition(landingY);
			} else {
				this.rememberServerPosition(landingY + lift);
			}
		} finally {
			this.sendingSynthetic = false;
		}

		return true;
	}

	/**
	 * Moves to a small height above the target, then back down to the target
	 * with the chosen ground state. The upward move clears fall distance and
	 * the small drop is below the fall-damage threshold.
	 */
	private boolean sendResetSequence(LocalPlayer player, double x, double y, double z, boolean onGround,
			boolean horizontalCollision) {
		double lift = this.maxFreeLiftAbove(player, RESET_LIFT);

		if (lift <= 0.0) {
			return false;
		}

		this.sendingSynthetic = true;

		try {
			this.sendLiftAndClear(x, y, z, lift, horizontalCollision);
			this.sendPositionPacket(x, y, z, onGround, horizontalCollision);
		} finally {
			this.sendingSynthetic = false;
		}

		return true;
	}

	/**
	 * Clears the server ground flag, moves up a small entry step, then lifts
	 * further up. The upward moves clear the server fall distance without
	 * triggering the server jump impulse.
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

	/**
	 * Spoof height from the slider, capped by the free space above the player's
	 * head and the 10-block limit. Returns 0 when no height fits.
	 */
	private double effectiveSpoofHeight(LocalPlayer player) {
		double wanted = Math.min(this.spoofHeight.get(), MAX_SPOOF_HEIGHT);

		if (!(wanted > 0.0) || player.level() == null) {
			return 0.0;
		}

		if (this.maxFreeLiftAbove(player, RESET_LIFT) < RESET_LIFT - 1.0E-6) {
			// Without room for the reset lift, cleanup could not clear the spoof safely.
			return 0.0;
		}

		for (double height = wanted; height >= MIN_SPOOF_HEIGHT - 1.0E-6; height -= CLEARANCE_STEP) {
			if (player.level().noCollision(player, player.getBoundingBox().move(0.0, height, 0.0))) {
				return height;
			}
		}

		return 0.0;
	}

	/** Largest part of the wanted lift that fits above the player's head, or 0. */
	private double maxFreeLiftAbove(LocalPlayer player, double wanted) {
		if (player.level() == null) {
			return 0.0;
		}

		for (double lift = wanted; lift >= 0.01; lift -= 0.01) {
			if (player.level().noCollision(player, player.getBoundingBox().move(0.0, lift, 0.0))) {
				return lift;
			}
		}

		return 0.0;
	}

	private boolean conditionsAllow(LocalPlayer player) {
		if (this.onlyWhileHoldingMace.get()) {
			ItemStack mainHand = player.getMainHandItem();

			if (mainHand.isEmpty() || !mainHand.is(Items.MACE)) {
				return false;
			}
		}

		return !player.isFallFlying() && !player.getAbilities().flying && !player.isPassenger()
				&& !player.isInWater() && !player.isInLava() && !player.onClimbable();
	}

	private void trackPlayer(LocalPlayer player) {
		if (this.trackedPlayer != player) {
			this.clearState();
			this.trackedPlayer = player;
			this.rememberServerPosition(player.getY());
		}
	}

	private void rememberServerPosition(double y) {
		this.serverY = y;
		this.serverPosKnown = true;
	}

	private void clearState() {
		this.trackedPlayer = null;
		this.spoofActive = false;
		this.spoofGrounded = false;
		this.attackSpoofed = false;
		this.continuousHoldUntilLanding = false;
		this.serverPosKnown = false;
	}

	private boolean canWork(Minecraft client, LocalPlayer player) {
		return player != null && client.player == player && client.level != null && client.gameMode != null
				&& client.options != null && player.connection != null && client.screen == null
				&& client.getOverlay() == null && !player.isDeadOrDying() && player.isAlive() && !player.isSpectator();
	}
}
