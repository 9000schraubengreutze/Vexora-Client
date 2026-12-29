package com.example.customclient.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Gives the mod code the field of view that the game uses for this frame and
 * the private vanilla walking bob that ViewBob calls while the module is off.
 */
@Mixin(GameRenderer.class)
public interface GameRendererAccessor {
	@Invoker("getFov")
	float customclient$getFov(Camera camera, float partialTick, boolean useFovSetting);

	@Invoker("bobView")
	void customclient$callBobView(PoseStack poseStack, float partialTick);
}
