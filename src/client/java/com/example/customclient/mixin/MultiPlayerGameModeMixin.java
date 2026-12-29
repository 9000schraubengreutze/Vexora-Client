package com.example.customclient.mixin;

import com.example.customclient.combat.AttackEvents;
import com.example.customclient.combat.UseItemEvents;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Tells {@link AttackEvents} about every attack the client sends and
 * {@link UseItemEvents} about every item use. Both events run before their
 * packet goes out, so listeners see the player state the server uses.
 */
@Mixin(MultiPlayerGameMode.class)
public abstract class MultiPlayerGameModeMixin {
	@Inject(method = "attack(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/entity/Entity;)V",
			at = @At("HEAD"))
	private void customclient$onAttack(Player player, Entity target, CallbackInfo info) {
		AttackEvents.fire(player, target);
	}

	@Inject(method = "attack(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/entity/Entity;)V",
			at = @At("TAIL"))
	private void customclient$afterAttack(Player player, Entity target, CallbackInfo info) {
		AttackEvents.fireAfter(player, target);
	}

	@Inject(method = "useItem(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/InteractionResult;",
			at = @At("HEAD"))
	private void customclient$onUseItem(Player player, InteractionHand hand, CallbackInfoReturnable<InteractionResult> info) {
		if (player instanceof LocalPlayer local && !local.isSpectator() && local.level() != null) {
			ItemStack stack = local.getItemInHand(hand);

			if (!stack.isEmpty() && !local.getCooldowns().isOnCooldown(stack)) {
				UseItemEvents.fire(local, hand, stack);
			}
		}
	}
}
