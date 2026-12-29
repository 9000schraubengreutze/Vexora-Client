package com.example.customclient.combat;

/**
 * One incoming velocity change measured on the local player: a knockback from
 * a server motion update or an added push such as an explosion. The values
 * come from the real delta movement before and after the game applied the
 * change.
 *
 * <p>Minecraft has two ways to send knockback. A server motion update can
 * carry the velocity after the server's own movement tick (one tick of
 * friction and gravity already applied, as for normal mob hits) or the
 * knockback velocity itself. Velocity undoes the movement tick with
 * Minecraft's own travel values (horizontal times {@code 0.91}, ground: block
 * friction times {@code 0.91}; vertical minus gravity {@code 0.08} then times
 * {@code 0.98}) and keeps whichever form fits the vanilla vertical knockback
 * rule. The used values are the {@code knockback*} fields; the raw received
 * values are the {@code received*} fields.
 *
 * <p>The horizontal knockback follows vanilla knockback math
 * ({@code LivingEntity.knockback}): the game sets horizontal velocity to
 * {@code before / 2 - push}, where the push has the knockback strength as its
 * length. The vanilla vertical rule is {@code min(0.4, before / 2 + strength)}
 * on the ground; in the air the vertical velocity stays the same.
 * {@code expectedVertical} holds that prediction, or {@link Double#NaN} when
 * it could not be checked.
 *
 * @param tick                 client tick of the change
 * @param hasHorizontal        horizontal tracking was on
 * @param hasVertical          vertical tracking was on
 * @param onGround             player was on the ground when the change arrived
 * @param push                 true for an added push (explosion), false for a server motion update
 * @param beforeHorizontal     horizontal speed before the change, blocks per tick
 * @param receivedHorizontal   horizontal speed the game received
 * @param knockbackHorizontal  horizontal speed the knockback set, blocks per tick
 * @param horizontalChange     size of the horizontal velocity change, blocks per tick
 * @param strengthHorizontal   knockback strength from the horizontal push, blocks per tick
 * @param pushBearing          world bearing of the push in degrees, 0 = north, 90 = east
 * @param relativeBearing      push bearing relative to the player's facing in degrees, 0 = forward
 * @param beforeVertical       vertical velocity before the change, blocks per tick
 * @param receivedVertical     vertical velocity the game received
 * @param knockbackVertical    vertical velocity the knockback set, blocks per tick
 * @param verticalChange       knockback vertical minus before vertical, blocks per tick
 * @param expectedVertical     vanilla vertical prediction, or NaN
 * @param gapTicks             ticks since the previous knockback, -1 for the first
 * @param chain                knockbacks in a row within the repeat window, 1 = not repeated
 */
public record KnockbackEvent(
		int tick,
		boolean hasHorizontal,
		boolean hasVertical,
		boolean onGround,
		boolean push,
		double beforeHorizontal,
		double receivedHorizontal,
		double knockbackHorizontal,
		double horizontalChange,
		double strengthHorizontal,
		double pushBearing,
		double relativeBearing,
		double beforeVertical,
		double receivedVertical,
		double knockbackVertical,
		double verticalChange,
		double expectedVertical,
		int gapTicks,
		int chain) {
	/** Largest vertical gap that still counts as a match with the vanilla formula. */
	public static final double VANILLA_TOLERANCE = 0.05;

	private static final String[] COMPASS = {
			"North", "North-East", "East", "South-East", "South", "South-West", "West", "North-West" };
	private static final String[] COMPASS_SHORT = { "N", "NE", "E", "SE", "S", "SW", "W", "NW" };
	private static final String[] RELATIVE = {
			"Front", "Front-Right", "Right", "Back-Right", "Back", "Back-Left", "Left", "Front-Left" };

	/** True when a second knockback arrived within the repeat window. */
	public boolean repeated() {
		return this.chain > 1;
	}

	/** True when at least one velocity channel was tracked. */
	public boolean hasAnyChannel() {
		return this.hasHorizontal || this.hasVertical;
	}

	/** True when the vanilla vertical check could run. */
	public boolean hasVanillaCheck() {
		return !Double.isNaN(this.expectedVertical);
	}

	/** Knockback vertical velocity minus the vanilla prediction. */
	public double verticalResidual() {
		return this.hasVanillaCheck() ? this.knockbackVertical - this.expectedVertical : 0.0;
	}

	/** True when the knockback vertical velocity matches the vanilla formula. */
	public boolean vanillaMatch() {
		return this.hasVanillaCheck() && Math.abs(this.verticalResidual()) <= VANILLA_TOLERANCE;
	}

	/**
	 * Strength to show: the horizontal knockback strength, or the size of the
	 * vertical change when only vertical velocity is tracked.
	 */
	public double strength() {
		if (this.hasHorizontal) {
			return this.strengthHorizontal;
		}

		if (this.hasVertical) {
			return Math.abs(this.verticalChange);
		}

		return 0.0;
	}

	/** World compass direction of the push, for example "South-West". */
	public String compassName() {
		return COMPASS[sector(this.pushBearing)];
	}

	/** Short world compass direction of the push, for example "SW". */
	public String compassShort() {
		return COMPASS_SHORT[sector(this.pushBearing)];
	}

	/** Push direction relative to where the player looked, for example "Back-Right". */
	public String relativeName() {
		return RELATIVE[sector(this.relativeBearing)];
	}

	/** Short push direction relative to the player's facing, for example "Back". */
	public String relativeShort() {
		return RELATIVE[sector(this.relativeBearing)];
	}

	/** For example "South-West (Back-Right)". */
	public String directionLabel() {
		return this.compassName() + " (" + this.relativeName() + ")";
	}

	private static int sector(double degrees) {
		return Math.floorMod((int) Math.round(degrees / 45.0), 8);
	}
}
