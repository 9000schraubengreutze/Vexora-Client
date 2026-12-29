package com.example.customclient.mixin;

import com.example.customclient.mod.builtin.NametagsMod;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.state.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hides the vanilla player name and scoreboard score tags while Nametags is
 * enabled. The player renderer submits both in its own
 * {@code submitNameTag} method, next to the base
 * {@code EntityRenderer.submitNameTag}; cancelling it removes the whole
 * vanilla player tag, so another player gets the custom Nametags label when
 * they pass the Entity Filters, are not hidden by Friend Handling or, at full
 * health, Hide Full Health Labels, and are selected by Target Mode, or no
 * overhead name when filtered out, hidden or unselected. With Nametags off
 * the method runs as usual.
 */
@Mixin(AvatarRenderer.class)
public abstract class AvatarRendererNametagsMixin {
	@Inject(method = "submitNameTag", at = @At("HEAD"), cancellable = true)
	private void customclient$hideVanillaNameTag(AvatarRenderState renderState, PoseStack poseStack,
			SubmitNodeCollector collector, CameraRenderState cameraState, CallbackInfo info) {
		if (NametagsMod.isActive()) {
			info.cancel();
		}
	}
}
