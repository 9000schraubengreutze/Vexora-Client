package com.example.customclient.mixin;

import com.example.customclient.mod.builtin.FullbrightMod;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.Holder;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.dimension.DimensionType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Feeds the FullBright lightmap inputs into {@code LightTexture.updateLightTexture}.
 *
 * <p>Minecraft writes four values of the lightmap shader from this method:
 * the gamma term ({@code Math.max(0, gamma - darkness)}), the night vision
 * factor (from a real Night Vision potion, conduit water vision, or
 * FullBright, whichever is largest), and the dimension ambient light. The
 * four redirects below hand those places to {@link FullbrightMod} while it
 * is on. Each hook returns the vanilla value unchanged when FullBright is
 * off, at 0% strength (Brightness, or Custom Intensity in Custom mode), or
 * when the current mode does not use that part, so normal lighting comes back
 * at once and no game option, potion effect or world light value is written.
 */
@Mixin(LightTexture.class)
public abstract class LightTextureMixin {
	/**
	 * Gamma term: {@code Math.max(0.0F, gamma - darknessScale)}. The vanilla
	 * result goes to {@link FullbrightMod#applyBrightness(float)}, which adds
	 * the mode's gamma part.
	 */
	@Redirect(
			method = "updateLightTexture",
			at = @At(value = "INVOKE", target = "Ljava/lang/Math;max(FF)F"))
	private float customclient$fullbrightBrightness(float zero, float gamma) {
		return FullbrightMod.applyBrightness(Math.max(zero, gamma));
	}

	/**
	 * Night vision check on the local player ({@code hasEffect(NIGHT_VISION)}
	 * and {@code hasEffect(CONDUIT_POWER)}). A real effect always counts. The
	 * night vision check also counts when FullBright asks for the night vision
	 * lightmap factor in the current mode, so the game then reads the scale
	 * through the hook below.
	 */
	@Redirect(
			method = "updateLightTexture",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;hasEffect(Lnet/minecraft/core/Holder;)Z"))
	private boolean customclient$fullbrightHasEffect(LocalPlayer player, Holder<MobEffect> effect) {
		return player.hasEffect(effect) || (effect == MobEffects.NIGHT_VISION && FullbrightMod.forceNightVision());
	}

	/**
	 * Night vision factor. Called for a real Night Vision potion or when
	 * FullBright forces the check above. Keeps the vanilla potion or conduit
	 * value and lets {@link FullbrightMod#applyNightVision(float)} pick the
	 * larger value.
	 */
	@Redirect(
			method = "updateLightTexture",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;getNightVisionScale(Lnet/minecraft/world/entity/LivingEntity;F)F"))
	private float customclient$fullbrightNightVisionScale(LivingEntity player, float partialTick) {
		return FullbrightMod.applyNightVision(vanillaNightVision(player, partialTick));
	}

	/**
	 * Rebuilds the vanilla night vision value in the same order as the game:
	 * the potion scale, then conduit water vision underwater, then 0.
	 */
	private static float vanillaNightVision(LivingEntity player, float partialTick) {
		if (player.hasEffect(MobEffects.NIGHT_VISION)) {
			return GameRenderer.getNightVisionScale(player, partialTick);
		}

		if (player instanceof LocalPlayer localPlayer
				&& localPlayer.getWaterVision() > 0.0F
				&& player.hasEffect(MobEffects.CONDUIT_POWER)) {
			return localPlayer.getWaterVision();
		}

		return 0.0F;
	}

	/**
	 * Ambient light factor of the dimension. The vanilla value goes to
	 * {@link FullbrightMod#applyAmbientLight(float)}, which raises it in the
	 * modes that use rendering-based ambient light.
	 */
	@Redirect(
			method = "updateLightTexture",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/dimension/DimensionType;ambientLight()F"))
	private float customclient$fullbrightAmbientLight(DimensionType dimensionType) {
		return FullbrightMod.applyAmbientLight(dimensionType.ambientLight());
	}
}
