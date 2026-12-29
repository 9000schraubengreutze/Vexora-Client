package com.example.customclient.combat;

/**
 * Aim modes for Aimbot. Each mode turns the remaining yaw and pitch deltas
 * into a rotation step for one tick. The math is pure: game state is passed
 * in through {@link Input}, so the caller applies the step to the player.
 *
 * <p>Every mode works on the predicted aim point, so all of them aim ahead of
 * moving targets. The modes differ in how fast and how smoothly the camera
 * closes the remaining angle. Horizontal and vertical strength scale the step
 * of each axis separately.
 */
public enum AimMode {
	PERFECT_LOCK("Perfect Lock") {
		@Override
		public Step step(Input input) {
			// Put the crosshair on the aim point at once and keep it there every tick.
			return new Step(input.deltaYaw() * input.horizontalStrength(),
					input.deltaPitch() * input.verticalStrength());
		}
	},
	SMOOTH("Smooth") {
		@Override
		public Step step(Input input) {
			double lambdaYaw = input.speed() * 0.12 / input.horizontalSmoothing();
			double lambdaPitch = input.speed() * 0.12 / input.verticalSmoothing();
			return new Step(ease(input.deltaYaw(), lambdaYaw) * input.horizontalStrength(),
					ease(input.deltaPitch(), lambdaPitch) * input.verticalStrength());
		}
	},
	ADAPTIVE("Adaptive") {
		@Override
		public Step step(Input input) {
			// Faster for far targets, moving targets and targets in the air.
			double factor = Math.clamp(1.0 + input.distance() * 0.05 + input.targetSpeed(), 0.6, 2.4);
			double vertical = input.onGround() ? 1.0 : 1.0 + Math.min(0.9, Math.abs(input.verticalSpeed()) * 3.0);
			double lambdaYaw = input.speed() * 0.12 * factor / input.horizontalSmoothing();
			double lambdaPitch = input.speed() * 0.12 * factor * vertical / input.verticalSmoothing();
			return new Step(ease(input.deltaYaw(), lambdaYaw) * input.horizontalStrength(),
					ease(input.deltaPitch(), lambdaPitch) * input.verticalStrength());
		}
	},
	PREDICTIVE("Predictive") {
		@Override
		public Step step(Input input) {
			// Turns at a steady rate that grows with target movement and the active lead.
			double leadBoost = 1.0 + Math.min(2.0, input.leadLength() * 0.5);
			double rate = (input.speed() * 0.10 + input.targetSpeed() * 2.5
					+ Math.abs(input.verticalSpeed()) * 1.5) * leadBoost;
			return new Step(
					moveAtRate(input.deltaYaw(), rate / input.horizontalSmoothing() * input.horizontalStrength()),
					moveAtRate(input.deltaPitch(), rate / input.verticalSmoothing() * input.verticalStrength()));
		}
	},
	HYBRID("Hybrid") {
		@Override
		public Step step(Input input) {
			// Smooth approach that speeds up with target movement, then lands exactly when close.
			double lambdaYaw = input.speed() * 0.16 * (1.0 + input.targetSpeed() * 0.5) / input.horizontalSmoothing();
			double lambdaPitch = input.speed() * 0.16 * (1.0 + Math.abs(input.verticalSpeed()) * 0.5) / input.verticalSmoothing();
			double yaw = Math.abs(input.deltaYaw()) <= LOCK_SNAP ? input.deltaYaw() : ease(input.deltaYaw(), lambdaYaw);
			double pitch = Math.abs(input.deltaPitch()) <= LOCK_SNAP ? input.deltaPitch() : ease(input.deltaPitch(), lambdaPitch);
			return new Step(yaw * input.horizontalStrength(), pitch * input.verticalStrength());
		}
	};

	/** Hybrid lands the crosshair exactly once it is this close to the aim point, in degrees. */
	private static final double LOCK_SNAP = 1.5;

	private final String displayName;

	AimMode(String displayName) {
		this.displayName = displayName;
	}

	public String displayName() {
		return this.displayName;
	}

	public static AimMode fromDisplayName(String name) {
		for (AimMode mode : values()) {
			if (mode.displayName.equals(name)) {
				return mode;
			}
		}

		return SMOOTH;
	}

	public abstract Step step(Input input);

	/**
	 * Remaining rotation and tuning values for one tick, in degrees.
	 */
	public record Input(double deltaYaw, double deltaPitch, double speed,
			double horizontalStrength, double verticalStrength,
			double horizontalSmoothing, double verticalSmoothing, double distance,
			double targetSpeed, double verticalSpeed, double leadLength, boolean onGround) {
	}

	/**
	 * Rotation change for one tick, in degrees.
	 */
	public record Step(double yaw, double pitch) {
	}

	/**
	 * Moves a fixed share of the remaining angle: the turn eases in, never jumps.
	 */
	private static double ease(double delta, double lambda) {
		return delta * (1.0 - Math.exp(-lambda));
	}

	private static double moveAtRate(double delta, double rate) {
		if (Math.abs(delta) <= rate) {
			return delta;
		}

		return Math.copySign(rate, delta);
	}
}
