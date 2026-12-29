package com.example.customclient.mixin;

import com.example.customclient.mod.builtin.WallhackMod;
import net.fabricmc.fabric.impl.client.indigo.renderer.render.TerrainRenderContext;
import net.minecraft.client.renderer.block.model.BlockStateModel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Wallhack hook for the Fabric Indigo terrain renderer. Indigo buffers every
 * block with the MODEL render shape through {@code TerrainRenderContext}.
 * This mixin cancels that call for transparent selected blocks at 0% Block
 * Opacity, so their model quads are never emitted; the block is invisible but
 * keeps its collision and interaction. At higher opacity the block goes
 * through Indigo with the translucent layer and its alpha.
 *
 * <p>With Wallhack off, {@link WallhackMod#shouldSkipBlockModel(BlockState)}
 * is always false and Indigo runs unchanged.
 */
@Mixin(TerrainRenderContext.class)
public abstract class IndigoTerrainRenderContextWallhackMixin {
	@Inject(
			method = "bufferModel(Lnet/minecraft/client/renderer/block/model/BlockStateModel;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;)V",
			at = @At("HEAD"),
			cancellable = true)
	private void customclient$wallhackSkipHiddenModel(BlockStateModel model, BlockState state, BlockPos pos,
			CallbackInfo info) {
		if (WallhackMod.shouldSkipBlockModel(state)) {
			info.cancel();
		}
	}
}
