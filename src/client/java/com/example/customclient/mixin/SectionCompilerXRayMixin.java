package com.example.customclient.mixin;

import java.util.List;

import com.example.customclient.mod.builtin.XRayMod;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.block.model.BlockModelPart;
import net.minecraft.client.renderer.block.model.BlockStateModel;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * XRay hook in the chunk section compiler. While XRay is on, this mixin
 * changes what goes into the chunk mesh without touching the world:
 *
 * <ul>
 * <li>Hidden blocks do not mark their position opaque in the section
 * visibility graph, so chunk sections behind them are not culled.</li>
 * <li>Hidden block entities and hidden fluids are skipped, so chests and
 * water or lava of unwanted blocks do not show up.</li>
 * <li>In the vanilla model path, hidden blocks without a render model skip
 * their model parts. With the Fabric Indigo renderer the same skip happens in
 * {@code IndigoTerrainRenderContextXRayMixin}.</li>
 * <li>Transparent hidden blocks go to the translucent layer.</li>
 * </ul>
 *
 * The {@code getRenderShape} call is not touched here because the Fabric
 * Indigo renderer redirects that call itself. With XRay off every redirect
 * returns the vanilla value.
 */
@Mixin(SectionCompiler.class)
public abstract class SectionCompilerXRayMixin {
	@Redirect(
			method = "compile",
			at = @At(
					value = "INVOKE",
					target = "Lnet/minecraft/world/level/block/state/BlockState;isSolidRender()Z"))
	private boolean customclient$xraySolidRender(BlockState state) {
		return !XRayMod.isHidden(state) && state.isSolidRender();
	}

	@Redirect(
			method = "compile",
			at = @At(
					value = "INVOKE",
					target = "Lnet/minecraft/world/level/block/state/BlockState;hasBlockEntity()Z"))
	private boolean customclient$xrayHasBlockEntity(BlockState state) {
		return !XRayMod.isHidden(state) && state.hasBlockEntity();
	}

	@Redirect(
			method = "compile",
			at = @At(
					value = "INVOKE",
					target = "Lnet/minecraft/world/level/block/state/BlockState;getFluidState()Lnet/minecraft/world/level/material/FluidState;"))
	private FluidState customclient$xrayFluidState(BlockState state) {
		return XRayMod.isHidden(state) ? Fluids.EMPTY.defaultFluidState() : state.getFluidState();
	}

	@Redirect(
			method = "compile",
			at = @At(
					value = "INVOKE",
					target = "Lnet/minecraft/client/renderer/ItemBlockRenderTypes;getChunkRenderType(Lnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/client/renderer/chunk/ChunkSectionLayer;"))
	private ChunkSectionLayer customclient$xrayChunkRenderType(BlockState state) {
		return XRayMod.renderLayer(state);
	}

	@Redirect(
			method = "compile",
			at = @At(
					value = "INVOKE",
					target = "Lnet/minecraft/client/renderer/block/model/BlockStateModel;collectParts(Lnet/minecraft/util/RandomSource;Ljava/util/List;)V"))
	private void customclient$xrayCollectParts(BlockStateModel model, RandomSource random, List<BlockModelPart> parts,
			@Local(ordinal = 0) BlockState state) {
		if (XRayMod.shouldRenderModel(state)) {
			model.collectParts(random, parts);
		}
	}
}
