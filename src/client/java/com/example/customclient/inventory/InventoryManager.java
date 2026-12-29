package com.example.customclient.inventory;

import com.example.customclient.conflict.HotbarLock;
import com.example.customclient.conflict.RotationLock;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Predicate;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * Shared inventory and hotbar coordinator for the Player Utilities modules.
 *
 * <p>Only one module owns the selected hotbar slot at a time. A module with a
 * higher priority can take the slot from a lower one; the slot the player had
 * selected before the first change is restored when the owner releases it, if
 * the module asked for a restore. A manual slot change by the player cancels
 * the ownership and is never overwritten with the old slot.
 *
 * <p>Inventory clicks (moving items between slots) run as one serialized task
 * at a time through the player's own inventory menu, only while no screen is
 * open. Each task uses PICKUP clicks only, checks the expected item before and
 * after every click, waits between clicks, and aborts cleanly on a screen,
 * death, world change or menu change. A carried stack is always put into an
 * empty inventory slot instead of being dropped. Clicking outside slots and
 * throwing items are never used.
 */
public final class InventoryManager {
	/** Critical equipment: a totem moving to the offhand. */
	public static final int PRIORITY_TOTEM = 100;
	/** Full Elytra Macing dive lock: chest drop, weapon choice, lunge, re-equip and follow-ups. */
	public static final int PRIORITY_ELYTRA_MACING = 95;
	/** Elytra dive drop, Mace hotbar swap and Elytra re-equip. */
	public static final int PRIORITY_DIVE_BOMB = 90;
	/** Armor equipment updates. */
	public static final int PRIORITY_ARMOR = 80;
	/** Density and Breach Mace selection for Breach Swap. */
	public static final int PRIORITY_BREACH_SWAP = 78;
	/** Exact-hit Mace selection and switch back for Mace Swap. */
	public static final int PRIORITY_MACE_SWAP = 75;
	/** Golden Apple and Splash Potion selection, inventory pull and switch back for AutoPot / AutoGapple. */
	public static final int PRIORITY_AUTO_POT = 74;
	/** Experience Bottle selection, inventory pull and switch back for AutoXP (AutoMend). */
	public static final int PRIORITY_AUTO_MEND = 72;
	/** Food for AutoEat. */
	public static final int PRIORITY_EAT = 70;
	/** Wind Charge selection and switch back for Auto Wind Charge. */
	public static final int PRIORITY_AUTO_WIND_CHARGE = 68;
	/** Shield-break axe and Mace switching for Stun Slam. */
	public static final int PRIORITY_STUN_SLAM = 65;
	/** Respawn Anchor and Glowstone selection for AnchorAura. */
	public static final int PRIORITY_ANCHOR_AURA = 63;
	/** End Crystal selection for AutoCrystal placement. */
	public static final int PRIORITY_AUTO_CRYSTAL = 62;
	/** Bed selection and detonation slot switching for BedAura. */
	public static final int PRIORITY_BED_AURA = 61;
	/** Mace chain item switching for Pearl Catch. */
	public static final int PRIORITY_PEARL_CATCH = 60;
	/** Building blocks for Scaffold. */
	public static final int PRIORITY_SCAFFOLD = 50;
	/** Tool selection for AutoTool. */
	public static final int PRIORITY_TOOL = 40;

	private static final int OFFHAND_SLOT = 45;
	private static final int HOTBAR_MENU_START = 36;
	private static final int HOTBAR_MENU_END = 44;
	private static final int STEP_DELAY_TICKS = 2;
	private static final int TASK_TIMEOUT_TICKS = 80;
	private static final int FAILURE_COOLDOWN_TICKS = 10;

	private static String hotbarOwner;
	private static int hotbarPriority;
	private static int hotbarBaseSlot = -1;
	private static int hotbarGovernedSlot = -1;
	private static boolean hotbarRestore = true;
	private static boolean hotbarPreemptRestore;

	private static SwapTask activeTask;
	private static boolean recoveryPending;
	private static LocalPlayer lastPlayer;
	private static final Map<String, Integer> retryCooldowns = new HashMap<>();
	private static final Map<String, Predicate<Screen>> screenHoldPolicies = new HashMap<>();

	private InventoryManager() {
	}

	/**
	 * Asks for the selected hotbar slot. Call every tick while the module needs
	 * the slot, and call {@link #releaseHotbar(String)} when it no longer does.
	 *
	 * @param owner           module owner id
	 * @param priority        one of the PRIORITY_* constants
	 * @param slot            hotbar index 0 to 8
	 * @param restorePrevious restore the player's original slot on release
	 * @return true when the module owns the selected slot at the wanted index
	 */
	public static boolean selectHotbar(String owner, int priority, int slot, boolean restorePrevious) {
		Minecraft client = Minecraft.getInstance();
		LocalPlayer player = client.player;

		if (player == null || client.level == null || owner == null || slot < 0 || slot > 8) {
			return false;
		}

		if (client.screen != null) {
			return false;
		}

		boolean currentOwner = owner.equals(hotbarOwner);

		if ((activeTask != null || recoveryPending) && !currentOwner) {
			return false;
		}

		int current = player.getInventory().getSelectedSlot();

		if (currentOwner) {
			if (current != hotbarGovernedSlot) {
				// The player changed the slot by hand. Respect the new slot and drop ownership.
				clearHotbarOwnership();
				hotbarBaseSlot = current;
				currentOwner = false;
			} else {
				if (!HotbarLock.claim(owner, priority, slot)) {
					return false;
				}
				hotbarRestore = restorePrevious;
				if (slot != current) {
					applyHotbarSlot(player, slot);
				}
				hotbarGovernedSlot = slot;
				return true;
			}
		}

		if (hotbarOwner != null) {
			if (priority > hotbarPriority) {
				if (!HotbarLock.claim(owner, priority, slot)) {
					return false;
				}
				hotbarOwner = owner;
				hotbarPriority = priority;
				// Keep a restore request from the preempted owner; the original base slot stays.
				hotbarPreemptRestore = hotbarPreemptRestore || hotbarRestore;
				hotbarRestore = restorePrevious;
				if (slot != current) {
					applyHotbarSlot(player, slot);
				}
				hotbarGovernedSlot = slot;
				return true;
			}
			return false;
		}

		if (!HotbarLock.claim(owner, priority, slot)) {
			return false;
		}

		hotbarOwner = owner;
		hotbarPriority = priority;
		hotbarRestore = restorePrevious;
		hotbarPreemptRestore = false;
		hotbarBaseSlot = current;
		hotbarGovernedSlot = current;
		if (slot != current) {
			applyHotbarSlot(player, slot);
		}
		hotbarGovernedSlot = slot;
		return true;
	}

	/**
	 * Releases the hotbar slot if this module owns it, restoring the player's
	 * previous slot when requested and still appropriate.
	 */
	/**
	 * Keeps this owner's hotbar ownership while a matching screen is open. The
	 * module itself freezes its use cycle on such a screen, so the selected
	 * slot and the restore base stay intact until the screen closes.
	 */
	public static void setScreenHoldPolicy(String owner, Predicate<Screen> policy) {
		if (owner == null || policy == null) {
			return;
		}

		screenHoldPolicies.put(owner, policy);
	}

	/** Removes the screen-hold policy of this owner, if one is set. */
	public static void clearScreenHoldPolicy(String owner) {
		if (owner != null) {
			screenHoldPolicies.remove(owner);
		}
	}

	private static boolean holdsHotbarThroughScreen(String owner, Screen screen) {
		if (owner == null || screen == null) {
			return false;
		}

		Predicate<Screen> policy = screenHoldPolicies.get(owner);
		return policy != null && policy.test(screen);
	}

	public static void releaseHotbar(String owner) {
		if (owner == null || !owner.equals(hotbarOwner)) {
			return;
		}

		LocalPlayer player = Minecraft.getInstance().player;
		if (player == null) {
			clearHotbarOwnership();
			return;
		}

		releaseHotbarOwnership(player, true);
	}

	/**
	 * Resets the selected hotbar ownership and cancels an unstarted inventory
	 * swap for the manual reset command. A swap that already clicked is left
	 * to its own safe finish or abort path.
	 *
	 * @return true when a hotbar hold or unstarted swap was reset
	 */
	public static boolean resetForCommand() {
		boolean reset = false;

		if (hotbarOwner != null) {
			LocalPlayer player = Minecraft.getInstance().player;

			if (player == null) {
				clearHotbarOwnership();
			} else {
				releaseHotbarOwnership(player, true);
			}

			reset = true;
		}

		if (activeTask != null && activeTask.clicksSent == 0) {
			cancelTask(activeTask.owner);
			reset = true;
		}

		return reset;
	}

	/**
	 * True when this module owns the selected slot and it is still at the slot
	 * the manager selected.
	 */
	public static boolean ownsHotbar(String owner) {
		Minecraft client = Minecraft.getInstance();
		LocalPlayer player = client.player;
		return owner != null && owner.equals(hotbarOwner) && player != null
				&& (client.screen == null || holdsHotbarThroughScreen(owner, client.screen))
				&& player.getInventory().getSelectedSlot() == hotbarGovernedSlot;
	}

	/**
	 * Owner id of the current hotbar selection, or null when nobody owns it.
	 */
	public static String getHotbarOwner() {
		return hotbarOwner;
	}

	/**
	 * True when this menu slot is the selected hotbar slot another module owns.
	 * Modules skip such a slot when they look for source items.
	 */
	public static boolean isSlotLockedByOther(String owner, int menuSlot) {
		if (hotbarOwner == null || hotbarOwner.equals(owner)) {
			return false;
		}

		int hotbarIndex = menuSlot - HOTBAR_MENU_START;
		return hotbarIndex >= 0 && hotbarIndex <= 8 && hotbarIndex == hotbarGovernedSlot;
	}

	/**
	 * Requests a swap between two slots of the player's inventory menu: the
	 * expected item stack moves from {@code sourceSlot} to {@code targetSlot},
	 * and an item already in the target slot moves back to the source slot.
	 * Only one task runs at a time. A higher-priority request may replace a
	 * lower-priority task that has not sent its first click yet.
	 */
	public static boolean requestSwap(String owner, int priority, int sourceSlot, int targetSlot, Item expectedItem) {
		return requestMove(owner, priority, sourceSlot, targetSlot, expectedItem, false, false);
	}

	/**
	 * Requests swapping an armor piece from an inventory or hotbar slot into an
	 * armor menu slot (5 to 8), even when the worn piece is the same item type.
	 * This lets AutoArmor replace a plain or damaged piece with a better stack of
	 * the same item, such as an enchanted or fully repaired piece. The old piece
	 * moves back to the source slot. If both stacks are exactly equal, the swap
	 * is refused.
	 */
	public static boolean requestArmorUpgrade(String owner, int priority, int sourceSlot, int targetSlot,
			Item expectedItem) {
		return requestMove(owner, priority, sourceSlot, targetSlot, expectedItem, false, true);
	}

	/**
	 * Requests moving the expected item from an armor menu slot (5 to 8) into an
	 * empty inventory or hotbar slot (9 to 44). The armor slot becomes empty.
	 * The same checks, click sequence and interruption recovery run as for
	 * {@link #requestSwap}.
	 */
	public static boolean requestArmorUnequip(String owner, int priority, int armorSlot, int targetSlot,
			Item expectedItem) {
		return requestMove(owner, priority, armorSlot, targetSlot, expectedItem, true, false);
	}

	/**
	 * True when a swap request for this owner and priority could start now:
	 * no recovery is pending, the owner is not in cooldown, and another active
	 * task either has not clicked yet and has lower priority or does not exist.
	 */
	public static boolean isTaskReady(String owner, int priority) {
		if (owner == null || recoveryPending || retryCooldowns.getOrDefault(owner, 0) > 0) {
			return false;
		}

		if (activeTask == null) {
			return true;
		}

		return !activeTask.owner.equals(owner) && priority > activeTask.priority && activeTask.clicksSent == 0;
	}

	private static boolean requestMove(String owner, int priority, int sourceSlot, int targetSlot, Item expectedItem,
			boolean armorToInventory, boolean allowSameItem) {
		Minecraft client = Minecraft.getInstance();
		LocalPlayer player = client.player;

		if (player == null || client.level == null || client.gameMode == null || owner == null
				|| expectedItem == null || client.screen != null) {
			return false;
		}

		if (retryCooldowns.getOrDefault(owner, 0) > 0) {
			return false;
		}

		if (recoveryPending) {
			return false;
		}

		SwapTask replacedTask = null;
		if (activeTask != null) {
			if (activeTask.owner.equals(owner)) {
				return false;
			}

			// Only a task before its first click can be replaced safely: the cursor is still empty.
			if (priority > activeTask.priority && activeTask.clicksSent == 0) {
				replacedTask = activeTask;
			} else {
				return false;
			}
		}

		AbstractContainerMenu menu = player.containerMenu;
		if (!(menu instanceof InventoryMenu) || menu.containerId != 0) {
			return false;
		}

		if (armorToInventory) {
			if (sourceSlot < 5 || sourceSlot > 8 || targetSlot < 9 || targetSlot > HOTBAR_MENU_END
					|| sourceSlot == targetSlot) {
				return false;
			}
		} else if (sourceSlot < 9 || sourceSlot > HOTBAR_MENU_END || targetSlot < 5 || targetSlot > OFFHAND_SLOT
				|| sourceSlot == targetSlot || (allowSameItem && (targetSlot < 5 || targetSlot > 8))) {
			return false;
		}

		if (!menu.getCarried().isEmpty()) {
			return false;
		}

		Slot source = menu.getSlot(sourceSlot);
		Slot target = menu.getSlot(targetSlot);
		ItemStack sourceStack = source.getItem();
		ItemStack targetStack = target.getItem();

		if (sourceStack.isEmpty() || !sourceStack.is(expectedItem)) {
			return false;
		}

		if (armorToInventory) {
			// Taking armor off needs an empty slot: no swapping with another item.
			if (!targetStack.isEmpty()) {
				return false;
			}
		} else if (!targetStack.isEmpty() && targetStack.is(expectedItem)
				&& (!allowSameItem || ItemStack.matches(targetStack, sourceStack))) {
			return false;
		}

		if (!source.mayPickup(player) || !target.mayPlace(sourceStack)) {
			return false;
		}

		if (!armorToInventory && !targetStack.isEmpty() && !target.mayPickup(player)) {
			return false;
		}

		if (isSlotLockedByOther(owner, sourceSlot) || isSlotLockedByOther(owner, targetSlot)) {
			return false;
		}

		if (replacedTask != null) {
			setCooldown(replacedTask.owner, FAILURE_COOLDOWN_TICKS);
		}
		activeTask = new SwapTask(owner, priority, sourceSlot, targetSlot, expectedItem, allowSameItem,
				sourceStack.copy());
		return true;
	}

	/**
	 * True while an inventory swap task of this module is running.
	 */
	public static boolean hasActiveTaskFor(String owner) {
		return activeTask != null && activeTask.owner.equals(owner);
	}

	/**
	 * Cancels a task of this module only if it has not clicked yet. A task that
	 * already holds an item finishes safely on its own.
	 */
	public static void cancelTask(String owner) {
		if (activeTask != null && activeTask.owner.equals(owner) && activeTask.clicksSent == 0) {
			activeTask = null;
			setCooldown(owner, 1);
		}
	}

	/**
	 * Called by a module when it turns off.
	 */
	public static void onModDisabled(String owner) {
		clearScreenHoldPolicy(owner);
		cancelTask(owner);
		releaseHotbar(owner);
		HotbarLock.release(owner);
		RotationLock.release(owner);
	}

	/**
	 * Runs every client tick before the modules tick: resolves interruptions,
	 * parks a carried item after an interrupted task, and advances the active
	 * inventory click task.
	 */
	public static void tick(Minecraft client) {
		tickCooldowns();

		LocalPlayer player = client.player;
		if (player == null || client.level == null || client.gameMode == null || client.options == null) {
			resetAll(null);
			return;
		}

		if (player != lastPlayer) {
			resetAll(player);
		}

		if (hotbarOwner != null) {
			if (client.getOverlay() != null || player.isSpectator() || player.isDeadOrDying() || !player.isAlive()) {
				clearHotbarOwnership();
			} else if (client.screen != null) {
				if (!holdsHotbarThroughScreen(hotbarOwner, client.screen)) {
					releaseHotbarOwnership(player, true);
				}
			} else if (player.getInventory().getSelectedSlot() != hotbarGovernedSlot) {
				clearHotbarOwnership();
				hotbarBaseSlot = player.getInventory().getSelectedSlot();
			}
		}

		if (recoveryPending) {
			if (player.isDeadOrDying() || !player.isAlive()) {
				recoveryPending = false;
			} else if (!player.isSpectator() && client.screen == null && client.getOverlay() == null
					&& player.containerMenu instanceof InventoryMenu menu) {
				// Keep recovery active until the cursor stack is parked; a timeout here
				// would leave the stack on the cursor where closing the inventory could drop it.
				if (menu.getCarried().isEmpty() || parkCarried(client, player, menu)) {
					recoveryPending = false;
				}
			}
		}

		if (activeTask != null) {
			if (client.screen != null || client.getOverlay() != null || player.isSpectator()
					|| player.isDeadOrDying() || !player.isAlive()
					|| !(player.containerMenu instanceof InventoryMenu)) {
				abortActiveTask(client, player);
			} else {
				advanceTask(client, player, (InventoryMenu) player.containerMenu);
			}
		}
	}

	private static void advanceTask(Minecraft client, LocalPlayer player, InventoryMenu menu) {
		SwapTask task = activeTask;
		if (task == null) {
			return;
		}

		task.age++;
		if (task.age > TASK_TIMEOUT_TICKS) {
			abortActiveTask(client, player);
			return;
		}

		if (task.waitTicks > 0) {
			task.waitTicks--;
			return;
		}

		switch (task.stage) {
			case 0 -> {
				// Pick up the expected stack from the source slot.
				if (!menu.getCarried().isEmpty()) {
					abortActiveTask(client, player);
					return;
				}

				ItemStack sourceStack = menu.getSlot(task.sourceSlot).getItem();
				if (sourceStack.isEmpty() || !matchesExpected(task, sourceStack)) {
					abortActiveTask(client, player);
					return;
				}

				ItemStack targetStack = menu.getSlot(task.targetSlot).getItem();
				if (!targetStack.isEmpty() && matchesExpected(task, targetStack)) {
					abortActiveTask(client, player);
					return;
				}

				click(client, player, menu, task.sourceSlot);
				task.clicksSent++;
				task.stage = 1;
				task.waitTicks = STEP_DELAY_TICKS;
			}
			case 1 -> {
				// The stack must now be on the cursor and the source slot empty.
				ItemStack carried = menu.getCarried();
				if (carried.isEmpty() || !matchesExpected(task, carried)
						|| !menu.getSlot(task.sourceSlot).getItem().isEmpty()) {
					abortActiveTask(client, player);
					return;
				}

				click(client, player, menu, task.targetSlot);
				task.clicksSent++;
				task.stage = 2;
				task.waitTicks = STEP_DELAY_TICKS;
			}
			case 2 -> {
				ItemStack targetStack = menu.getSlot(task.targetSlot).getItem();
				if (targetStack.isEmpty() || !matchesExpected(task, targetStack)) {
					abortActiveTask(client, player);
					return;
				}

				ItemStack carried = menu.getCarried();
				if (carried.isEmpty()) {
					finishTask();
					return;
				}

				// The old target item is on the cursor. Put it into the now empty source slot.
				if (!menu.getSlot(task.sourceSlot).getItem().isEmpty()
						|| !menu.getSlot(task.sourceSlot).mayPlace(carried)) {
					abortActiveTask(client, player);
					return;
				}

				click(client, player, menu, task.sourceSlot);
				task.clicksSent++;
				task.stage = 3;
				task.waitTicks = STEP_DELAY_TICKS;
			}
			case 3 -> {
				if (!menu.getCarried().isEmpty()) {
					abortActiveTask(client, player);
					return;
				}

				ItemStack targetStack = menu.getSlot(task.targetSlot).getItem();
				if (targetStack.isEmpty() || !matchesExpected(task, targetStack)) {
					abortActiveTask(client, player);
					return;
				}

				finishTask();
			}
			default -> abortActiveTask(client, player);
		}
	}

	private static void finishTask() {
		activeTask = null;
	}

	private static boolean matchesExpected(SwapTask task, ItemStack stack) {
		if (!stack.is(task.expectedItem)) {
			return false;
		}

		return !task.allowSameItem || ItemStack.isSameItemSameComponents(task.expectedStack, stack);
	}

	private static void abortActiveTask(Minecraft client, LocalPlayer player) {
		SwapTask task = activeTask;
		activeTask = null;
		if (task == null) {
			return;
		}

		setCooldown(task.owner, FAILURE_COOLDOWN_TICKS);

		if (player.isDeadOrDying() || !player.isAlive()) {
			return;
		}

		if (player.containerMenu instanceof InventoryMenu menu && !menu.getCarried().isEmpty()) {
			if (!player.isSpectator() && client.screen == null && client.getOverlay() == null
					&& parkCarried(client, player, menu)) {
				recoveryPending = false;
			} else {
				recoveryPending = true;
			}
		}
	}

	/**
	 * Puts the cursor stack into an empty inventory slot, or merges it into a
	 * matching stack that has room. Never swaps with another item and never
	 * clicks outside a slot.
	 */
	private static boolean parkCarried(Minecraft client, LocalPlayer player, InventoryMenu menu) {
		ItemStack carried = menu.getCarried();
		if (carried.isEmpty()) {
			return true;
		}

		for (int slot = 9; slot <= HOTBAR_MENU_END; slot++) {
			Slot target = menu.getSlot(slot);
			if (target.getItem().isEmpty() && target.mayPlace(carried)) {
				click(client, player, menu, slot);
				return menu.getCarried().isEmpty();
			}
		}

		for (int slot = 9; slot <= HOTBAR_MENU_END; slot++) {
			Slot target = menu.getSlot(slot);
			ItemStack stack = target.getItem();
			if (!stack.isEmpty() && stack.is(carried.getItem())
					&& stack.getCount() + carried.getCount() <= stack.getMaxStackSize()
					&& target.mayPlace(carried)) {
				click(client, player, menu, slot);
				if (menu.getCarried().isEmpty()) {
					return true;
				}
			}
		}

		return false;
	}

	private static void click(Minecraft client, LocalPlayer player, AbstractContainerMenu menu, int slot) {
		client.gameMode.handleInventoryMouseClick(menu.containerId, slot, 0, ClickType.PICKUP, player);
	}

	private static void applyHotbarSlot(LocalPlayer player, int slot) {
		player.getInventory().setSelectedSlot(slot);
		if (player.connection != null) {
			player.connection.send(new ServerboundSetCarriedItemPacket(slot));
		}
	}

	private static void releaseHotbarOwnership(LocalPlayer player, boolean restore) {
		if (player != null && restore && (hotbarRestore || hotbarPreemptRestore) && hotbarBaseSlot >= 0
				&& player.getInventory().getSelectedSlot() == hotbarGovernedSlot
				&& player.getInventory().getSelectedSlot() != hotbarBaseSlot
				&& hotbarOwner != null
				&& HotbarLock.claim(hotbarOwner, hotbarPriority, hotbarBaseSlot)) {
			applyHotbarSlot(player, hotbarBaseSlot);
		}
		clearHotbarOwnership();
	}

	private static void clearHotbarOwnership() {
		String previousOwner = hotbarOwner;
		hotbarOwner = null;
		hotbarPriority = 0;
		hotbarBaseSlot = -1;
		hotbarGovernedSlot = -1;
		hotbarRestore = true;
		hotbarPreemptRestore = false;

		if (previousOwner != null) {
			HotbarLock.release(previousOwner);
		}
	}

	private static void resetAll(LocalPlayer player) {
		clearHotbarOwnership();
		activeTask = null;
		recoveryPending = false;
		retryCooldowns.clear();
		lastPlayer = player;
	}

	private static void setCooldown(String owner, int ticks) {
		if (owner != null && ticks > 0) {
			retryCooldowns.put(owner, ticks);
		}
	}

	private static void tickCooldowns() {
		if (retryCooldowns.isEmpty()) {
			return;
		}

		retryCooldowns.replaceAll((owner, ticks) -> ticks - 1);
		retryCooldowns.values().removeIf(ticks -> ticks <= 0);
	}

	private static final class SwapTask {
		private final String owner;
		private final int priority;
		private final int sourceSlot;
		private final int targetSlot;
		private final Item expectedItem;
		private final boolean allowSameItem;
		private final ItemStack expectedStack;
		private int stage;
		private int waitTicks;
		private int age;
		private int clicksSent;

		private SwapTask(String owner, int priority, int sourceSlot, int targetSlot, Item expectedItem,
				boolean allowSameItem, ItemStack expectedStack) {
			this.owner = owner;
			this.priority = priority;
			this.sourceSlot = sourceSlot;
			this.targetSlot = targetSlot;
			this.expectedItem = expectedItem;
			this.allowSameItem = allowSameItem;
			this.expectedStack = expectedStack;
		}
	}
}
