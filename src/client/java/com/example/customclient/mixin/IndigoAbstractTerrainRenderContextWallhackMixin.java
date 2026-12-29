package com.example.customclient.mixin;

import com.example.customclient.mod.builtin.WallhackMod;
import net.fabricmc.fabric.impl.client.indigo.renderer.mesh.MutableQuadViewImpl;
import net.fabricmc.fabric.impl.client.indigo.renderer.render.AbstractTerrainRenderContext;
import net.fabricmc.fabric.impl.client.indigo.renderer.render.BlockRenderInfo;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Wallhack hook for the Fabric Indigo terrain renderer. Before Indigo writes
 * a block model quad, this mixin scales the alpha of the four vertex colors by
 * {@link WallhackMod#blockAlphaFor(BlockState)}. Only transparent selected
 * blocks get an alpha below 1.0; every other quad keeps its colors.
 */
@Mixin(AbstractTerrainRenderContext.class)
public abstract class IndigoAbstractTerrainRenderContextWallhackMixin {
	@Shadow
	@Final
	protected BlockRenderInfo blockInfo;

	@Inject(
			method = "bufferQuad(Lnet/fabricmc/fabric/impl/client/indigo/renderer/mesh/MutableQuadViewImpl;)V",
			at = @At("HEAD"))
	private void customclient$wallhackQuadAlpha(MutableQuadViewImpl quad, CallbackInfo info) {
		BlockState state = this.blockInfo.blockState;

		if (state == null || !WallhackMod.isTransparentBlock(state)) {
			return;
		}

		float alpha = WallhackMod.blockAlphaFor(state);

		if (alpha >= 1.0F) {
			return;
		}

		for (int vertex = 0; vertex < 4; vertex++) {
			int color = quad.color(vertex);
			int oldAlpha = (color >>> 24) & 0xFF;
			int newAlpha = Math.max(0, Math.min(255, Math.round(oldAlpha * alpha)));
			quad.color(vertex, (color & 0xFFFFFF) | (newAlpha << 24));
		}
	}
}
