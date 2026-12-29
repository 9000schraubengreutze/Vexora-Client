package com.example.customclient.combat;

import java.util.function.Predicate;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ambient.AmbientCreature;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.AgeableWaterCreature;
import net.minecraft.world.entity.animal.fish.WaterAnimal;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * Target rules shared by the combat mods.
 */
public final class CombatTargets {
	/** Targets must be inside this cone around the look direction (60 degrees). */
	private static final double FRONT_CONE_DOT = 0.5;
	/**
	 * Target groups used by the target filters.
	 */
	public enum Kind {
		PLAYER, MOB, ANIMAL, OTHER
	}

	private CombatTargets() {
	}

	/**
	 * Groups a living entity for target filters. Animals are land animals,
	 * fish, squid, dolphins and bats, except the hostile ones such as hoglins.
	 * Mobs are the other living mobs, such as zombies, skeletons, villagers
	 * and golems.
	 */
	public static Kind kindOf(Entity entity) {
		if (entity instanceof Player) {
			return Kind.PLAYER;
		}

		if (entity instanceof Enemy) {
			return Kind.MOB;
		}

		if (entity instanceof Animal || entity instanceof AgeableWaterCreature
				|| entity instanceof WaterAnimal || entity instanceof AmbientCreature) {
			return Kind.ANIMAL;
		}

		if (entity instanceof Mob) {
			return Kind.MOB;
		}

		return Kind.OTHER;
	}

	/**
	 * Checks shared by every combat target: still in the level, not a
	 * spectator and not invulnerable.
	 */
	public static boolean isPresent(LivingEntity entity) {
		return !entity.isRemoved() && !entity.isSpectator() && !entity.isInvulnerable();
	}

	/**
	 * True when a living entity can be a combat target for this player: another
	 * living entity in the same level that is alive and present.
	 */
	public static boolean isValidTarget(LocalPlayer player, LivingEntity living) {
		return living != player && living.level() == player.level() && living.isAlive() && isPresent(living);
	}

	/**
	 * Distance between the center of the player and the center of the target.
	 */
	public static double centerDistance(Player player, LivingEntity target) {
		return player.getBoundingBox().getCenter().distanceTo(target.getBoundingBox().getCenter());
	}

	/**
	 * Finds the shared close-range target: the crosshair pick first, then the
	 * nearest visible living entity inside the range and within a 60 degree cone
	 * around the look direction.
	 */
	public static LivingEntity findCrosshairOrFrontTarget(Minecraft client, LocalPlayer player, double range) {
		return findCrosshairOrFrontTarget(client, player, range, living -> true);
	}

	/**
	 * Same as {@link #findCrosshairOrFrontTarget(Minecraft, LocalPlayer, double)},
	 * but only accepts living entities that also pass the given filter.
	 */
	public static LivingEntity findCrosshairOrFrontTarget(Minecraft client, LocalPlayer player, double range,
			Predicate<LivingEntity> filter) {
		if (client.crosshairPickEntity instanceof LivingEntity picked && isValidTarget(player, picked)
				&& filter.test(picked) && centerDistance(player, picked) <= range) {
			return picked;
		}

		LivingEntity best = null;
		double bestDistance = Double.POSITIVE_INFINITY;
		Vec3 look = player.getLookAngle();
		Vec3 eye = player.getEyePosition();

		for (LivingEntity candidate : player.level().getEntitiesOfClass(LivingEntity.class,
				player.getBoundingBox().inflate(range),
				candidate -> isValidTarget(player, candidate) && filter.test(candidate))) {
			double distance = centerDistance(player, candidate);

			if (distance > range || distance >= bestDistance) {
				continue;
			}

			Vec3 toTarget = candidate.getBoundingBox().getCenter().subtract(eye);

			if (toTarget.lengthSqr() > 1.0E-6 && look.dot(toTarget.normalize()) < FRONT_CONE_DOT) {
				continue;
			}

			if (!player.hasLineOfSight(candidate)) {
				continue;
			}

			best = candidate;
			bestDistance = distance;
		}

		return best;
	}

	/**
	 * True for hostile mobs: the ones that attack players on their own.
	 */
	public static boolean isHostile(LivingEntity entity) {
		return entity instanceof Enemy;
	}
}
