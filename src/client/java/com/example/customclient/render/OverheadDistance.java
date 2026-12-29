package com.example.customclient.render;

/**
 * Shared distance scaling and fade rules for the overhead render modules,
 * Healthbars and Nametags.
 *
 * <p>Scaling uses the same 0.75x to 1.35x factor for both modules:
 * {@code sqrt(16 / max(1, distance))}, clamped to that range. Distance Fade is
 * linear: full alpha through 75% of the maximum distance, then fading to 0% at
 * the maximum distance. Keeping the numbers here gives the shared behavior one
 * owner, so Healthbars Distance Scaling and Nametags Dynamic Scaling stay in
 * step, and both Distance Fade switches use the same fade curve.
 */
final class OverheadDistance {
	/** Distance in meters where the scaling factor is 1.0x. */
	static final double REFERENCE_DISTANCE = 16.0;
	/** Fraction of the maximum distance where the fade starts. */
	static final double FADE_START_FRACTION = 0.75;
	/** Smallest scaling factor, used for far entities. */
	static final float SCALE_MIN = 0.75F;
	/** Largest scaling factor, used for near entities. */
	static final float SCALE_MAX = 1.35F;

	private OverheadDistance() {
	}

	/** Distance scale factor in the range {@link #SCALE_MIN} to {@link #SCALE_MAX}. */
	static float scale(double distance) {
		double factor = Math.sqrt(REFERENCE_DISTANCE / Math.max(1.0, distance));
		return (float) Math.max(SCALE_MIN, Math.min(SCALE_MAX, factor));
	}

	/**
	 * Fade alpha for the distance to the maximum distance. Returns 1 while the
	 * option is off, 1 through 75% of the maximum distance, then falls linearly
	 * to 0 at the maximum distance.
	 */
	static float fade(double distance, double maxDistance, boolean enabled) {
		if (!enabled || !(maxDistance > 0.0)) {
			return 1.0F;
		}

		double fadeStart = maxDistance * FADE_START_FRACTION;
		double span = maxDistance - fadeStart;

		if (!(span > 0.0)) {
			return distance >= maxDistance ? 0.0F : 1.0F;
		}

		return (float) Math.max(0.0, Math.min(1.0, (maxDistance - distance) / span));
	}
}
