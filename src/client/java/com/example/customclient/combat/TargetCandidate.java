package com.example.customclient.combat;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/**
 * A target that passed the Aimbot filters, with the values used to score it.
 * {@code aimPoint} is the current aim point, without prediction.
 * {@code underCrosshair} is true when the target's box sits on the view ray.
 */
public record TargetCandidate(LivingEntity entity, Vec3 aimPoint, double feetDistanceSq, double aimDistance,
		double angle, double health, CombatTargets.Kind kind, boolean hostile, double customPriority,
		boolean underCrosshair) {
}
