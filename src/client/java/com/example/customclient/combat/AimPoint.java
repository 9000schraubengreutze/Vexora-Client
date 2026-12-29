package com.example.customclient.combat;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/**
 * The spot on a target that Aimbot aims at. Each point has a display name for
 * the settings list and a height on the target. The head uses the eyes.
 */
public enum AimPoint {
	HEAD("Head", -1.0),
	CHEST("Chest", 0.65),
	BODY("Body", 0.35);

	private final String displayName;
	private final double heightFraction;

	AimPoint(String displayName, double heightFraction) {
		this.displayName = displayName;
		this.heightFraction = heightFraction;
	}

	public String displayName() {
		return this.displayName;
	}

	public static AimPoint fromDisplayName(String name) {
		for (AimPoint point : values()) {
			if (point.displayName.equals(name)) {
				return point;
			}
		}

		return HEAD;
	}

	/**
	 * World position of this aim point for an entity at {@code basePosition}.
	 * Pass the current position or an interpolated position between ticks.
	 */
	public Vec3 on(LivingEntity entity, Vec3 basePosition) {
		if (this == HEAD) {
			return basePosition.add(entity.getEyePosition().subtract(entity.position()));
		}

		return basePosition.add(0.0, entity.getBbHeight() * this.heightFraction, 0.0);
	}
}
