package com.example.customclient.mixin;

import com.example.customclient.mod.builtin.XRayMod;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * XRay face hook. {@code Block.shouldRenderFace} is called by the block model
 * renderer for every face of a block model. While XRay is on with Show All
 * Selected Blocks ON, a face of a selected block that touches a hidden block
 * returns true, so the whole selected block shows through the hidden terrain.
 * With XRay off, with Show All Selected Blocks OFF, or for any other pair of
 * blocks, the vanilla test runs unchanged.
 */
@Mixin(Block.class)
public abstract class BlockXRayMixin {
	@Inject(
			method = "shouldRenderFace(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/Direction;)Z",
			at = @At("HEAD"),
			cancellable = true)
	private static void customclient$xrayShouldRenderFace(BlockState state, BlockState neighbor, Direction direction,
			CallbackInfoReturnable<Boolean> info) {
		if (XRayMod.forceRenderSelectedFace(state, neighbor)) {
			info.setReturnValue(true);
		}
	}
}
