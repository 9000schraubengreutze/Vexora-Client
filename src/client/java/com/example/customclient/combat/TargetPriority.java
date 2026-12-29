package com.example.customclient.combat;

/**
 * Target selection rules for Aimbot. Every rule gives a lower score to a
 * better target. Equal scores fall back to the tie breaker, then to the
 * lower entity id; the current target wins exact ties.
 */
public enum TargetPriority {
	CLOSEST("Closest Distance") {
		@Override
		public double score(TargetCandidate candidate) {
			return candidate.feetDistanceSq();
		}
	},
	LOWEST_HEALTH("Lowest Health") {
		@Override
		public double score(TargetCandidate candidate) {
			return candidate.health();
		}
	},
	HIGHEST_HEALTH("Highest Health") {
		@Override
		public double score(TargetCandidate candidate) {
			return -candidate.health();
		}
	},
	CROSSHAIR("Crosshair Priority") {
		@Override
		public double score(TargetCandidate candidate) {
			// The target under the crosshair wins. Otherwise the one nearest to it.
			return candidate.underCrosshair() ? -1.0 : candidate.angle();
		}
	},
	LOWEST_ANGLE("Lowest Angle Difference") {
		@Override
		public double score(TargetCandidate candidate) {
			return candidate.angle();
		}
	},
	THREAT("Threat Priority") {
		@Override
		public double score(TargetCandidate candidate) {
			return switch (candidate.kind()) {
				case MOB -> candidate.hostile() ? 0.0 : 2.0;
				case PLAYER -> 1.0;
				case ANIMAL -> 3.0;
				default -> 4.0;
			};
		}
	},
	MANUAL("Manual Priority") {
		@Override
		public double score(TargetCandidate candidate) {
			return -candidate.customPriority();
		}
	};

	private final String displayName;

	TargetPriority(String displayName) {
		this.displayName = displayName;
	}

	public String displayName() {
		return this.displayName;
	}

	public static TargetPriority fromDisplayName(String name) {
		for (TargetPriority priority : values()) {
			if (priority.displayName.equals(name)) {
				return priority;
			}
		}

		return CLOSEST;
	}

	/**
	 * Lower is better.
	 */
	public abstract double score(TargetCandidate candidate);

	/**
	 * Breaks equal scores. Lower is better. By default the aim point distance.
	 */
	public double tieBreaker(TargetCandidate candidate) {
		return candidate.aimDistance();
	}

	public boolean isBetter(TargetCandidate first, TargetCandidate second) {
		double scoreDiff = this.score(first) - this.score(second);

		if (Math.abs(scoreDiff) > 1.0E-6) {
			return scoreDiff < 0.0;
		}

		double tieDiff = this.tieBreaker(first) - this.tieBreaker(second);

		if (Math.abs(tieDiff) > 1.0E-6) {
			return tieDiff < 0.0;
		}

		return first.entity().getId() < second.entity().getId();
	}

	public boolean isTied(TargetCandidate first, TargetCandidate second) {
		return Math.abs(this.score(first) - this.score(second)) <= 1.0E-6
				&& Math.abs(this.tieBreaker(first) - this.tieBreaker(second)) <= 1.0E-6;
	}
}
