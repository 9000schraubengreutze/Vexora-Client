package com.example.customclient.mixin;

import com.example.customclient.mod.builtin.FullbrightMod;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.FogRenderer;
import net.minecraft.client.renderer.fog.environment.BlindnessFogEnvironment;
import net.minecraft.client.renderer.fog.environment.DarknessFogEnvironment;
import net.minecraft.client.renderer.fog.environment.FogEnvironment;
import net.minecraft.client.renderer.fog.environment.LavaFogEnvironment;
import net.minecraft.client.renderer.fog.environment.PowderedSnowFogEnvironment;
import net.minecraft.client.renderer.fog.environment.WaterFogEnvironment;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Feeds the FullBright fog reduction into {@code FogRenderer.setupFog}.
 *
 * <p>Minecraft picks the first applicable fog environment and lets it fill
 * one {@link FogData}. The redirect below runs that vanilla setup, then hands
 * the fog data to {@link FullbrightMod#applyFogReduction(FogData, float)} for
 * water, lava, powder snow, Blindness and Darkness fog. Other environments
 * (including weather and atmospheric fog) are left untouched. The hook does
 * nothing when FullBright or Fog Reduction is off, at 0% strength, or in any
 * other environment, so vanilla fog comes back at once.
 */
@Mixin(FogRenderer.class)
public abstract class FogRendererMixin {
	private static final String SETUP_FOG = "setupFog(Lnet/minecraft/client/Camera;ILnet/minecraft/client/DeltaTracker;FLnet/minecraft/client/multiplayer/ClientLevel;)Lorg/joml/Vector4f;";

	@Redirect(
			method = SETUP_FOG,
			at = @At(
				value = "INVOKE",
				target = "Lnet/minecraft/client/renderer/fog/environment/FogEnvironment;setupFog(Lnet/minecraft/client/renderer/fog/FogData;Lnet/minecraft/client/Camera;Lnet/minecraft/client/multiplayer/ClientLevel;FLnet/minecraft/client/DeltaTracker;)V"))
	private void customclient$fullbrightFog(FogEnvironment environment, FogData fogData, Camera camera,
			ClientLevel level, float renderDistance, DeltaTracker deltaTracker) {
		environment.setupFog(fogData, camera, level, renderDistance, deltaTracker);

		if (isReducedFog(environment)) {
			FullbrightMod.applyFogReduction(fogData, renderDistance);
		}
	}

	/** Fog environments that Fog Reduction can move: water, lava, powder snow, Blindness and Darkness. */
	private static boolean isReducedFog(FogEnvironment environment) {
		return environment instanceof WaterFogEnvironment
				|| environment instanceof LavaFogEnvironment
				|| environment instanceof PowderedSnowFogEnvironment
				|| environment instanceof BlindnessFogEnvironment
				|| environment instanceof DarknessFogEnvironment;
	}
}
