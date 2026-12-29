package com.example.customclient.mixin;

import com.example.customclient.mod.builtin.NoSlowMod;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Gives NoSlow the item-use speed multiplier that Minecraft applies to walking
 * input while an item is in use.
 *
 * <p>{@code LocalPlayer.modifyInput} scales the movement input by
 * {@code LocalPlayer.itemUseSpeedMultiplier()} while the player uses an item.
 * At the head of that method, {@link NoSlowMod#speedMultiplier} returns a
 * replacement multiplier when NoSlow handles the active item action: 1.0 in
 * Full mode, the Movement Multiplier setting in Custom mode. Otherwise it
 * returns NaN and the vanilla value of the item stays in charge, so with
 * NoSlow off, in Vanilla mode or with the action switched off, Minecraft's own
 * slowdown runs unchanged.
 */
@Mixin(LocalPlayer.class)
public abstract class LocalPlayerUseItemMixin {
	@Inject(method = "itemUseSpeedMultiplier", at = @At("HEAD"), cancellable = true)
	private void customclient$noslowMultiplier(CallbackInfoReturnable<Float> info) {
		float multiplier = NoSlowMod.speedMultiplier((LocalPlayer) (Object) this);

		if (!Float.isNaN(multiplier)) {
			info.setReturnValue(multiplier);
		}
	}
}
