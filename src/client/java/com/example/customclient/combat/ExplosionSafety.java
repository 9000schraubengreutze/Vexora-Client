package com.example.customclient.combat;

import java.util.List;

import com.example.customclient.mod.FriendHandling;
import com.example.customclient.mod.builtin.AutoCrystalMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Shared target selection and blast safety checks for the explosive aura
 * modules (AnchorAura and BedAura). Damage estimates use the same vanilla
 * exposure, armor and enchantment formula as AutoCrystal, with the radius 5
 * explosion of vanilla Respawn Anchors and Beds.
 */
public final class ExplosionSafety {
	/** Explosion radius passed by RespawnAnchorBlock and BedBlock to Level.explode. */
	public static final float AURA_EXPLOSION_RADIUS = 5.0F;
	private static final float DAMAGE_EPSILON = 1.0E-4F;

	private ExplosionSafety() {
	}

	/**
	 * Closest living target to the player; the crosshair pick wins when it is
	 * valid and in range. Friends and scoreboard teammates are skipped.
	 */
	public static LivingEntity findTarget(Minecraft client, LocalPlayer player, double range, boolean playersOnly) {
		if (client.level == null) {
			return null;
		}

		double rangeSq = range * range;

		if (client.crosshairPickEntity instanceof LivingEntity picked && isValidTarget(player, picked, playersOnly)
				&& player.distanceToSqr(picked) <= rangeSq) {
			return picked;
		}

		LivingEntity best = null;
		double bestDistance = Double.POSITIVE_INFINITY;

		for (LivingEntity candidate : client.level.getEntitiesOfClass(LivingEntity.class,
				player.getBoundingBox().inflate(range), living -> isValidTarget(player, living, playersOnly))) {
			double distance = player.distanceToSqr(candidate);

			if (distance <= rangeSq && distance < bestDistance) {
				best = candidate;
				bestDistance = distance;
			}
		}

		return best;
	}

	private static boolean isValidTarget(LocalPlayer player, LivingEntity living, boolean playersOnly) {
		if (!CombatTargets.isValidTarget(player, living) || living.isDeadOrDying()) {
			return false;
		}

		if (FriendHandling.relationOf(living, player) != FriendHandling.Relation.NONE) {
			return false;
		}

		return !playersOnly || living instanceof Player;
	}

	/** Friends and scoreboard teammates near a blast center. */
	public static List<LivingEntity> protectedEntities(Level level, LocalPlayer player, double searchRange) {
		double margin = searchRange + AURA_EXPLOSION_RADIUS * 2.0F + 2.0;
		return level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(margin),
				living -> living != player
						&& FriendHandling.relationOf(living, player) != FriendHandling.Relation.NONE);
	}

	/**
	 * True when the blast would hurt a friend or teammate. Any
	 * {@code ignoredBlocks} are treated as air for the exposure rays, matching
	 * vanilla removing the exploding anchor or bed before the blast.
	 */
	public static boolean wouldHitProtectedEntity(Level level, Vec3 center, List<LivingEntity> protectedEntities,
			BlockPos... ignoredBlocks) {
		for (LivingEntity living : protectedEntities) {
			if (AutoCrystalMod.estimateExplosionDamageAt(level, living, center, AURA_EXPLOSION_RADIUS,
					ignoredBlocks) > 0.0F) {
				return true;
			}
		}

		return false;
	}

	/**
	 * Applies Max Self Damage, Anti-Suicide with the optional offhand totem
	 * bypass, Min Target Damage (when a target is present) and the protected
	 * friend/teammate check.
	 */
	public static boolean passes(Level level, LocalPlayer player, LivingEntity target, Vec3 center,
			float targetDamage, float selfDamage, List<LivingEntity> protectedEntities, float maxSelfDamage,
			float minHealthAfterBlast, float minTargetDamage, boolean allowLethalIfHoldingTotem,
			BlockPos... ignoredBlocks) {
		if (selfDamage > maxSelfDamage + DAMAGE_EPSILON) {
			return false;
		}

		boolean totemBypass = allowLethalIfHoldingTotem && player.getOffhandItem().is(Items.TOTEM_OF_UNDYING);

		if (!totemBypass) {
			float remainingHealth = player.getHealth() - selfDamage;

			if (remainingHealth <= 0.0F || remainingHealth < minHealthAfterBlast - DAMAGE_EPSILON) {
				return false;
			}
		}

		if (target != null && targetDamage < minTargetDamage - DAMAGE_EPSILON) {
			return false;
		}

		return !wouldHitProtectedEntity(level, center, protectedEntities, ignoredBlocks);
	}
}
