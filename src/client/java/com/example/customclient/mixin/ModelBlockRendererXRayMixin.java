package com.example.customclient.mixin;

import com.example.customclient.mod.builtin.XRayMod;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * XRay vertex alpha hook. {@code ModelBlockRenderer.putQuadData} writes block
 * model quads with an alpha of 1.0. This redirect asks
 * {@link XRayMod#alphaFor(BlockState)} for the alpha instead: transparent
 * hidden blocks in the translucent chunk layer get the Opacity alpha, every
 * other block keeps 1.0. With XRay off and in every mode without transparent
 * hidden blocks, the vanilla alpha stays.
 */
@Mixin(ModelBlockRenderer.class)
public abstract class ModelBlockRendererXRayMixin {
	@Redirect(
			method = "putQuadData",
			at = @At(
					value = "INVOKE",
					target = "Lcom/mojang/blaze3d/vertex/VertexConsumer;putBulkData(Lcom/mojang/blaze3d/vertex/PoseStack$Pose;Lnet/minecraft/client/renderer/block/model/BakedQuad;[FFFFF[II)V"))
	private void customclient$xrayQuadAlpha(VertexConsumer consumer, PoseStack.Pose pose, BakedQuad quad,
			float[] brightness, float red, float green, float blue, float alpha, int[] lightmap, int overlay,
			BlockAndTintGetter level, BlockState state) {
		consumer.putBulkData(pose, quad, brightness, red, green, blue, alpha * XRayMod.alphaFor(state), lightmap,
				overlay);
	}
}
