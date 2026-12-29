package com.example.customclient.mod.builtin;

import com.example.customclient.inventory.InventoryManager;
import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.setting.BooleanSetting;
import com.example.customclient.setting.ModuleEnabledSetting;
import com.example.customclient.setting.NumberSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Scaffold: places a block under your feet when you are about to step or fall
 * over air.
 *
 * <p>It looks for an empty block position below your feet that has a solid
 * neighbor to place against, selects a full block from your hotbar through the
 * shared {@link InventoryManager}, and uses the block on the support face. If
 * Search Inventory is on and the hotbar has no block, one block stack moves
 * into an empty hotbar slot first. The module keeps the slot only while it
 * works and restores your previous slot afterwards, unless Restore Slot is off.
 */
public final class ScaffoldMod extends ClientMod {
	public static final String ID = "scaffold";

	private static final String OWNER = ID;
	private static final String GROUP_GENERAL = "General";
	private static final int GRACE_TICKS = 6;
	private static final int FAILURE_COOLDOWN_TICKS = 5;
	private static final double REACH = 4.5;

	private final ModuleEnabledSetting enabledSetting = this.add(new ModuleEnabledSetting(
			"enabled", "Enable Scaffold",
			"Turn Scaffold on or off. The card header, the mod row and the hotkey switch the same thing.",
			this::isEnabled, this::setEnabled), GROUP_GENERAL);
	private final NumberSetting placeDelay = this.add(new NumberSetting(
			"place_delay", "Place Delay",
			"Ticks to wait after a block is placed before Scaffold places the next one.",
			0.0, 10.0, 1.0, 0.0, " ticks"), GROUP_GENERAL);
	private final BooleanSetting restoreSlot = this.add(new BooleanSetting(
			"restore_slot", "Restore Slot",
			"Put your previous hotbar slot back when Scaffold stops placing blocks.", true), GROUP_GENERAL);
	private final BooleanSetting searchInventory = this.add(new BooleanSetting(
			"search_inventory", "Search Inventory",
			"If your hotbar has no full block, move a block stack from your inventory into an empty hotbar slot.",
			true), GROUP_GENERAL);

	private int placeCooldown;
	private int graceTicks;

	public ScaffoldMod() {
		super(ID, "Scaffold", "Places blocks below your feet while you walk over air, using blocks from your inventory.",
				ModCategory.PLAYER_UTILITIES);
	}

	@Override
	public void onEnable() {
		this.placeCooldown = 0;
		this.graceTicks = 0;
	}

	@Override
	public void onDisable() {
		this.placeCooldown = 0;
		this.graceTicks = 0;
		InventoryManager.onModDisabled(OWNER);
	}

	@Override
	public void onTick(Minecraft client) {
		if (this.placeCooldown > 0) {
			this.placeCooldown--;
		}

		LocalPlayer player = client.player;

		if (player == null || client.level == null || client.gameMode == null || client.options == null
				|| client.screen != null || client.getOverlay() != null || player.isDeadOrDying() || !player.isAlive()
				|| player.isSpectator() || player.isPassenger() || player.getAbilities().flying
				|| player.isFallFlying()) {
			this.release();
			this.graceTicks = 0;
			return;
		}

		BlockPos target = this.findTarget(client, player);

		if (target == null) {
			if (this.graceTicks > 0 && InventoryManager.ownsHotbar(OWNER)) {
				this.graceTicks--;
				return;
			}
			this.graceTicks = 0;
			this.release();
			return;
		}

		if (this.placeCooldown > 0) {
			if (InventoryManager.ownsHotbar(OWNER)) {
				this.graceTicks = GRACE_TICKS;
				InventoryManager.selectHotbar(OWNER, InventoryManager.PRIORITY_SCAFFOLD,
						player.getInventory().getSelectedSlot(), this.restoreSlot.get());
			}
			return;
		}

		if (InventoryManager.hasActiveTaskFor(OWNER)) {
			if (InventoryManager.ownsHotbar(OWNER)) {
				this.graceTicks = GRACE_TICKS;
			}
			return;
		}

		int selected = player.getInventory().getSelectedSlot();
		ItemStack held = player.getInventory().getItem(selected);
		int blockHotbar = -1;

		if (isFullBlock(held)) {
			blockHotbar = selected;
		} else {
			blockHotbar = this.findBlockInHotbar(player);
		}

		if (blockHotbar >= 0) {
			if (!InventoryManager.selectHotbar(OWNER, InventoryManager.PRIORITY_SCAFFOLD, blockHotbar,
					this.restoreSlot.get())) {
				return;
			}

			if (!InventoryManager.ownsHotbar(OWNER)) {
				return;
			}

			selected = player.getInventory().getSelectedSlot();
			held = player.getInventory().getItem(selected);
			if (!isFullBlock(held)) {
				return;
			}

			if (this.place(client, player, target, held)) {
				this.placeCooldown = (int) Math.round(this.placeDelay.get());
				this.graceTicks = GRACE_TICKS;
			} else {
				this.placeCooldown = FAILURE_COOLDOWN_TICKS;
				this.graceTicks = 0;
				this.release();
			}
			return;
		}

		if (!this.searchInventory.get() || !(player.containerMenu instanceof InventoryMenu menu)) {
			this.release();
			return;
		}

		int sourceSlot = -1;
		Item sourceItem = null;

		for (int slot = 9; slot <= 35; slot++) {
			ItemStack stack = menu.getSlot(slot).getItem();
			if (isFullBlock(stack)) {
				sourceSlot = slot;
				sourceItem = stack.getItem();
				break;
			}
		}

		if (sourceSlot < 0 || sourceItem == null) {
			this.release();
			return;
		}

		int dest = -1;
		int current = player.getInventory().getSelectedSlot();
		if (InventoryManager.ownsHotbar(OWNER) && player.getInventory().getItem(current).isEmpty()) {
			dest = current;
		} else {
			for (int index = 0; index < 9; index++) {
				if (player.getInventory().getItem(index).isEmpty()
						&& !InventoryManager.isSlotLockedByOther(OWNER, 36 + index)) {
					dest = index;
					break;
				}
			}
		}

		if (dest < 0) {
			this.release();
			return;
		}

		if (!InventoryManager.isTaskReady(OWNER, InventoryManager.PRIORITY_SCAFFOLD)) {
			return;
		}

		if (!InventoryManager.selectHotbar(OWNER, InventoryManager.PRIORITY_SCAFFOLD, dest, this.restoreSlot.get())) {
			return;
		}

		if (!InventoryManager.ownsHotbar(OWNER)) {
			return;
		}

		if (InventoryManager.requestSwap(OWNER, InventoryManager.PRIORITY_SCAFFOLD, sourceSlot, 36 + dest,
				sourceItem)) {
			this.graceTicks = GRACE_TICKS;
		} else {
			this.release();
		}
	}

	/**
	 * Block position directly below the player's feet, when that block is
	 * replaceable, contains no fluid and is fully below the player's feet.
	 */
	private BlockPos findTarget(Minecraft client, LocalPlayer player) {
		BlockPos target = BlockPos.containing(player.getX(), player.getY() - 0.5, player.getZ());

		if (target.getY() < client.level.getMinY()) {
			return null;
		}

		if (target.getY() + 1.0 > player.getY() + 0.06) {
			return null;
		}

		BlockState state = client.level.getBlockState(target);
		if (!(state.isAir() || state.canBeReplaced()) || !state.getFluidState().isEmpty()) {
			return null;
		}

		return target;
	}

	private int findBlockInHotbar(LocalPlayer player) {
		for (int index = 0; index < 9; index++) {
			if (InventoryManager.isSlotLockedByOther(OWNER, 36 + index)) {
				continue;
			}

			ItemStack stack = player.getInventory().getItem(index);
			if (isFullBlock(stack)) {
				return index;
			}
		}

		return -1;
	}

	private boolean place(Minecraft client, LocalPlayer player, BlockPos target, ItemStack held) {
		if (client.level == null || client.gameMode == null || !(held.getItem() instanceof BlockItem)) {
			return false;
		}

		Direction[] directions = { Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST };

		for (Direction direction : directions) {
			BlockPos supportPos = target.relative(direction.getOpposite());
			BlockState supportState = client.level.getBlockState(supportPos);

			if (supportState.isAir() || !supportState.isFaceSturdy(client.level, supportPos, direction)) {
				continue;
			}

			if (!player.isWithinBlockInteractionRange(supportPos, 1.0)) {
				continue;
			}

			Vec3 hitVec = Vec3.atCenterOf(supportPos).add(direction.getStepX() * 0.5, direction.getStepY() * 0.5,
					direction.getStepZ() * 0.5);

			if (player.getEyePosition().distanceToSqr(hitVec) > REACH * REACH + 0.01) {
				continue;
			}

			BlockHitResult hit = new BlockHitResult(hitVec, direction, supportPos, false);
			InteractionResult result = client.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit);

			if (result.consumesAction()) {
				player.swing(InteractionHand.MAIN_HAND);
				return true;
			}
		}

		return false;
	}

	private static boolean isFullBlock(ItemStack stack) {
		if (stack.isEmpty() || !(stack.getItem() instanceof BlockItem blockItem)) {
			return false;
		}

		return blockItem.getBlock().defaultBlockState().isSolidRender();
	}

	private void release() {
		InventoryManager.releaseHotbar(OWNER);
	}
}
