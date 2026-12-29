package com.example.customclient.mod.builtin;

import java.util.List;

import com.example.customclient.combat.CombatTargets;
import com.example.customclient.combat.Friends;
import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.setting.BooleanSetting;
import com.example.customclient.setting.NumberSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Attacks players and mobs around the player automatically, without needing
 * aim or clicks.
 *
 * <p>Hits use normal attack packets. The arm swing stays on this client, so the
 * attack strength timer on the server is not reset and landed hits keep full
 * weapon damage. The game's hurt cooldown lets damage land about twice per
 * second. Stabbing weapons (spears) are skipped because the server ignores
 * normal attacks with them.
 */
public final class KillAuraMod extends ClientMod {
	public static final String ID = "kill_aura";

	/** Minimum look-direction match (cosine) for targets in front when 360 attacks are off. */
	private static final double FRONT_DOT = 0.25;

	private final NumberSetting reach = this.add(new NumberSetting(
			"reach", "Reach", "How far away KillAura finds and hits targets. Vanilla reach is 3 blocks.",
			2.0, 5.5, 0.1, 4.5));
	private final NumberSetting attacksPerSecond = this.add(new NumberSetting(
			"attacks_per_second", "Attacks per second",
			"How many attacks KillAura makes each second. A sword swings about 1.6 times per second. The game lets damage land about twice per second.",
			1.0, 20.0, 1.0, 8.0));
	private final BooleanSetting allAround = this.add(new BooleanSetting(
			"all_around", "360 attacks", "Also hit targets behind you and outside your view.", true));
	private final BooleanSetting targetPlayers = this.add(new BooleanSetting(
			"target_players", "Target players", "Attack other players in range.", true));
	private final BooleanSetting targetMobs = this.add(new BooleanSetting(
			"target_mobs", "Target mobs", "Attack mobs and animals in range.", true));
	private final BooleanSetting ignoreFriends = this.add(new BooleanSetting(
			"ignore_friends", "Ignore friends",
			"Skip players on your friend list (/customclient friends).", true));
	private final BooleanSetting ignoreTeammates = this.add(new BooleanSetting(
			"ignore_teammates", "Ignore teammates",
			"Skip players on your scoreboard team.", true));

	private double attackTicks;

	public KillAuraMod() {
		super(ID, "KillAura", "Attacks players and mobs around you automatically. No aiming needed.", ModCategory.COMBAT);
	}

	@Override
	public void onEnable() {
		// Ready to hit as soon as a target is in range.
		this.attackTicks = 20.0 / this.attacksPerSecond.get();
	}

	@Override
	public void onDisable() {
		this.attackTicks = 0.0;
	}

	@Override
	public void onTick(Minecraft client) {
		LocalPlayer player = client.player;

		if (player == null || client.level == null || client.gameMode == null) {
			return;
		}

		// Do not attack while a menu, chat, loading overlay, or the mod HUD is open.
		if (client.screen != null || client.getOverlay() != null || player.isHandsBusy() || player.isSpectator()
				|| !player.isAlive()) {
			return;
		}

		// The server ignores normal attack packets while a stabbing weapon is held.
		ItemStack weapon = player.getMainHandItem();

		if (weapon.has(DataComponents.PIERCING_WEAPON) || !weapon.isItemEnabled(client.level.enabledFeatures())) {
			return;
		}

		double interval = 20.0 / this.attacksPerSecond.get();
		this.attackTicks += 1.0;

		if (this.attackTicks < interval) {
			return;
		}

		LivingEntity target = this.findTarget(client, player);

		if (target == null) {
			// Stay ready, but do not pile up extra hits for later.
			this.attackTicks = interval;
			return;
		}

		this.attackTicks -= interval;
		this.attack(client, player, target);
	}

	private LivingEntity findTarget(Minecraft client, LocalPlayer player) {
		double range = this.reach.get();
		double rangeSqr = range * range;
		AABB searchBox = player.getBoundingBox().inflate(range);
		List<LivingEntity> nearby = client.level.getEntitiesOfClass(LivingEntity.class, searchBox,
				entity -> this.isValidTarget(player, entity, rangeSqr));
		LivingEntity closest = null;
		double closestDistance = Double.MAX_VALUE;

		for (LivingEntity entity : nearby) {
			double distance = player.distanceToSqr(entity);

			if (distance < closestDistance) {
				closestDistance = distance;
				closest = entity;
			}
		}

		return closest;
	}

	private boolean isValidTarget(LocalPlayer player, LivingEntity entity, double rangeSqr) {
		if (entity == player || !entity.isAlive() || !CombatTargets.isPresent(entity)) {
			return false;
		}

		switch (CombatTargets.kindOf(entity)) {
			case PLAYER -> {
				Player other = (Player) entity;

				if (!this.targetPlayers.get() || other.isCreative()) {
					return false;
				}

				if (this.ignoreFriends.get() && Friends.isFriend(other.getScoreboardName())) {
					return false;
				}
			}
			case MOB, ANIMAL -> {
				if (!this.targetMobs.get()) {
					return false;
				}
			}
			default -> {
				return false;
			}
		}

		if (this.ignoreTeammates.get() && player.isAlliedTo(entity)) {
			return false;
		}

		if (player.distanceToSqr(entity) > rangeSqr) {
			return false;
		}

		if (!this.allAround.get()) {
			Vec3 toTarget = entity.position()
					.add(0.0, entity.getBbHeight() * 0.5, 0.0)
					.subtract(player.getEyePosition());

			if (toTarget.lengthSqr() > 1.0E-4
					&& player.getLookAngle().dot(toTarget.normalize()) < FRONT_DOT) {
				return false;
			}
		}

		return true;
	}

	private void attack(Minecraft client, LocalPlayer player, LivingEntity target) {
		// Send the normal attack packet and swing the arm on this client. The
		// regular swing also sends a swing packet to the server, and that resets
		// the attack strength timer there. The two-argument swing only plays the
		// arm animation, so landed hits keep full weapon damage. The server's
		// hurt cooldown still limits landed hits to about two per second.
		client.gameMode.attack(player, target);
		player.swing(InteractionHand.MAIN_HAND, false);
	}
}
