package com.example.customclient.mixin;

import com.example.customclient.mod.builtin.XRayMod;
import net.fabricmc.fabric.impl.client.indigo.renderer.render.TerrainRenderContext;
import net.minecraft.client.renderer.block.model.BlockStateModel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * XRay hook for the Fabric Indigo terrain renderer. Indigo buffers every
 * block with the MODEL render shape through {@code TerrainRenderContext}.
 * This mixin cancels that call for hidden blocks with the invisible style, so
 * their model quads are never emitted. Cave shell, transparent and opaque
 * hidden blocks continue through Indigo with the normal face culling.
 *
 * <p>With XRay off, {@link XRayMod#shouldRenderModel(BlockState)} is always
 * true and Indigo runs unchanged.
 */
@Mixin(TerrainRenderContext.class)
public abstract class IndigoTerrainRenderContextXRayMixin {
	@Inject(
			method = "bufferModel(Lnet/minecraft/client/renderer/block/model/BlockStateModel;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;)V",
			at = @At("HEAD"),
			cancellable = true)
	private void customclient$xraySkipHiddenModel(BlockStateModel model, BlockState state, BlockPos pos,
			CallbackInfo info) {
		if (!XRayMod.shouldRenderModel(state)) {
			info.cancel();
		}
	}
}
