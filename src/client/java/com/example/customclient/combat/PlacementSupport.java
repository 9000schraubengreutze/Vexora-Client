package com.example.customclient.combat;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AnvilBlock;
import net.minecraft.world.level.block.BellBlock;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.CakeBlock;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.CartographyTableBlock;
import net.minecraft.world.level.block.ComposterBlock;
import net.minecraft.world.level.block.CrafterBlock;
import net.minecraft.world.level.block.CraftingTableBlock;
import net.minecraft.world.level.block.DaylightDetectorBlock;
import net.minecraft.world.level.block.DiodeBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.EnchantingTableBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.GrindstoneBlock;
import net.minecraft.world.level.block.JukeboxBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.LoomBlock;
import net.minecraft.world.level.block.NoteBlock;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.SmithingTableBlock;
import net.minecraft.world.level.block.StonecutterBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Checks for support blocks whose right-click use would open a menu or use
 * the block instead of placing the item on its face. Using one of those
 * supports consumes the interaction, so a placement module would record an
 * action that never happened.
 */
public final class PlacementSupport {
	private PlacementSupport() {
	}

	/** True when the face is sturdy and right-clicking it places an item instead of using the block. */
	public static boolean isSafeSupport(Level level, BlockPos pos, Direction face) {
		BlockState state = level.getBlockState(pos);
		return state.isFaceSturdy(level, pos, face) && !state.hasBlockEntity() && !isInteractive(state);
	}

	/** True for support blocks that can consume a right-click without a block entity. */
	public static boolean isInteractive(BlockState state) {
		var block = state.getBlock();
		return block instanceof CraftingTableBlock || block instanceof StonecutterBlock || block instanceof AnvilBlock
				|| block instanceof EnchantingTableBlock || block instanceof GrindstoneBlock || block instanceof LoomBlock
				|| block instanceof SmithingTableBlock || block instanceof CartographyTableBlock
				|| block instanceof ComposterBlock || block instanceof CrafterBlock
				|| block instanceof NoteBlock || block instanceof JukeboxBlock || block instanceof BellBlock
				|| block instanceof DaylightDetectorBlock || block instanceof DiodeBlock || block instanceof LeverBlock
				|| block instanceof ButtonBlock || block instanceof DoorBlock || block instanceof TrapDoorBlock
				|| block instanceof FenceGateBlock || block instanceof CakeBlock || block instanceof FlowerPotBlock
				|| block instanceof CampfireBlock || block instanceof RespawnAnchorBlock;
	}
}
