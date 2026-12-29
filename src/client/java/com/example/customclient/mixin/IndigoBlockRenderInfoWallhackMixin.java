package com.example.customclient.mixin;

import com.example.customclient.mod.builtin.WallhackMod;
import net.fabricmc.fabric.impl.client.indigo.renderer.render.BlockRenderInfo;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Wallhack hook for the Fabric Indigo terrain renderer. After Indigo prepares
 * the layer of the block it is about to buffer, this mixin moves transparent
 * selected blocks (Block Transparency or Custom mode, Block Opacity below
 * 100%) to the translucent chunk layer. Every other block keeps the layer
 * Indigo chose.
 */
@Mixin(BlockRenderInfo.class)
public abstract class IndigoBlockRenderInfoWallhackMixin {
	@Shadow
	private ChunkSectionLayer defaultLayer;

	@Inject(method = "prepareForBlock", at = @At("TAIL"))
	private void customclient$wallhackBlockLayer(BlockPos pos, BlockState state, CallbackInfo info) {
		if (WallhackMod.isTransparentBlock(state)) {
			this.defaultLayer = ChunkSectionLayer.TRANSLUCENT;
		}
	}
}
