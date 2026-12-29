package com.example.customclient.combat;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * A snapshot of the vanilla critical hit conditions for the local player in
 * Minecraft 1.21.11.
 *
 * <p>The rules are the ones {@code Player.canCriticalAttack} and
 * {@code Player.attack} use: a hit is critical when the attack strength scale
 * (at 0.5 ticks) is above 0.9 and the player has fall distance above 0, is not
 * on the ground, not climbing, not in water, not blind, not riding anything,
 * not sprinting, and the target is a living entity. Every value comes straight
 * from the player, so no movement is calculated a second time.
 */
public final class CritState {
	/** Attack strength scale (at 0.5 ticks) above which an attack is fully charged. */
	public static final float READY_ATTACK_STRENGTH = 0.9F;

	/**
	 * A rule that can block a critical hit right now.
	 */
	public enum Block {
		ON_GROUND("On ground"),
		NOT_FALLING("Not falling"),
		FALL_TOO_SHORT("Fall too short"),
		SLOW_FALL("Falling too slowly"),
		CLIMBING("Climbing"),
		IN_WATER("In water"),
		BLINDED("Blindness"),
		PASSENGER("In a vehicle"),
		SPRINTING("Sprinting"),
		COOLDOWN("Cooling down"),
		TARGET_NOT_LIVING("Target is not living");

		private final String label;

		Block(String label) {
			this.label = label;
		}

		public String getLabel() {
			return this.label;
		}
	}

	private final boolean onGround;
	private final boolean sprinting;
	private final boolean inWater;
	private final boolean swimming;
	private final boolean climbing;
	private final boolean passenger;
	private final boolean blinded;
	private final double fallDistance;
	private final double verticalVelocity;
	private final float attackStrength;

	private CritState(boolean onGround, boolean sprinting, boolean inWater, boolean swimming, boolean climbing,
			boolean passenger, boolean blinded, double fallDistance, double verticalVelocity, float attackStrength) {
		this.onGround = onGround;
		this.sprinting = sprinting;
		this.inWater = inWater;
		this.swimming = swimming;
		this.climbing = climbing;
		this.passenger = passenger;
		this.blinded = blinded;
		this.fallDistance = fallDistance;
		this.verticalVelocity = verticalVelocity;
		this.attackStrength = attackStrength;
	}

	/**
	 * Reads the current condition of the player.
	 */
	public static CritState of(LocalPlayer player) {
		Vec3 motion = player.getDeltaMovement();
		return new CritState(
				player.onGround(),
				player.isSprinting(),
				player.isInWater(),
				player.isSwimming(),
				player.onClimbable(),
				player.isPassenger(),
				// Player.isMobilityRestricted is the Blindness check the vanilla critical hit rule uses.
				player.isMobilityRestricted(),
				player.fallDistance,
				motion.y,
				player.getAttackStrengthScale(0.5F)
		);
	}

	public boolean onGround() {
		return this.onGround;
	}

	public boolean airborne() {
		return !this.onGround;
	}

	/**
	 * True when the player has fall distance, which vanilla needs for a critical hit.
	 */
	public boolean falling() {
		return this.fallDistance > 0.0;
	}

	public boolean sprinting() {
		return this.sprinting;
	}

	public boolean inWater() {
		return this.inWater;
	}

	/**
	 * True while sprint-swimming in water.
	 */
	public boolean swimming() {
		return this.swimming;
	}

	public boolean climbing() {
		return this.climbing;
	}

	public boolean passenger() {
		return this.passenger;
	}

	/**
	 * True while the Blindness effect is active.
	 */
	public boolean blinded() {
		return this.blinded;
	}

	public double fallDistance() {
		return this.fallDistance;
	}

	/**
	 * Upward speed in blocks per tick. Falling players have a negative value.
	 */
	public double verticalVelocity() {
		return this.verticalVelocity;
	}

	/**
	 * Downward speed in blocks per tick.
	 */
	public double downwardSpeed() {
		return -this.verticalVelocity;
	}

	public float attackStrength() {
		return this.attackStrength;
	}

	/**
	 * True when the weapon attack cooldown is charged enough for a critical hit.
	 */
	public boolean attackReady() {
		return this.attackStrength > READY_ATTACK_STRENGTH;
	}

	/**
	 * Attack cooldown charge as a whole percent, 0 to 100.
	 */
	public int attackPercent() {
		return Math.round(this.attackStrength * 100.0F);
	}
}
