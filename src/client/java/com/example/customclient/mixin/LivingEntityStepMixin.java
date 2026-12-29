package com.example.customclient.mixin;

import com.example.customclient.mod.builtin.StepMod;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Gives Step its step height through the game's own {@code maxUpStep} method.
 * Only the local player is changed; other entities keep the vanilla value.
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityStepMixin {
	@Inject(method = "maxUpStep", at = @At("RETURN"), cancellable = true)
	private void customclient$stepHeight(CallbackInfoReturnable<Float> info) {
		if ((Object) this instanceof LocalPlayer player) {
			float vanilla = info.getReturnValue();
			float height = StepMod.maxUpStep(player, vanilla);

			if (height > vanilla) {
				info.setReturnValue(height);
			}
		}
	}
}
