package com.example.customclient.mod.builtin;

import com.example.customclient.inventory.InventoryManager;
import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.setting.BooleanSetting;
import com.example.customclient.setting.ModuleEnabledSetting;
import com.example.customclient.setting.NumberSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * AutoEat: eats food when your hunger gets low.
 *
 * <p>It selects the best food in your hotbar through the shared
 * {@link InventoryManager} and holds Minecraft's own use key only while it is
 * eating, so the vanilla eating time, animation, sounds and food effects stay
 * the same. If the hotbar has no suitable food and Search Inventory is on, a
 * food stack moves from your inventory into an empty hotbar slot (or the
 * selected slot when the hotbar is full) through the inventory manager. Your
 * previous slot is restored afterwards, unless Restore Slot is off.
 */
public final class AutoEatMod extends ClientMod {
	public static final String ID = "auto_eat";

	private static final String OWNER = ID;
	private static final String GROUP_GENERAL = "General";
	private static final String GROUP_INVENTORY = "Inventory";

	private final ModuleEnabledSetting enabledSetting = this.add(new ModuleEnabledSetting(
			"enabled", "Enable AutoEat",
			"Turn AutoEat on or off. The card header, the mod row and the hotkey switch the same thing.",
			this::isEnabled, this::setEnabled), GROUP_GENERAL);
	private final NumberSetting hungerThreshold = this.add(new NumberSetting(
			"hunger_threshold", "Hunger Threshold",
			"Eat while your food level is at or below this value (0 to 20).",
			1.0, 20.0, 1.0, 14.0), GROUP_GENERAL);
	private final BooleanSetting allowGoldenApples = this.add(new BooleanSetting(
			"allow_golden_apples", "Allow Golden Apples",
			"Also eat Golden Apples and Enchanted Golden Apples when hungry.", false), GROUP_GENERAL);
	private final BooleanSetting searchInventory = this.add(new BooleanSetting(
			"search_inventory", "Search Inventory",
			"When the hotbar has no suitable food, move a food stack from your inventory into your hotbar.",
			true), GROUP_INVENTORY);
	private final BooleanSetting restoreSlot = this.add(new BooleanSetting(
			"restore_slot", "Restore Slot",
			"Put your previous hotbar slot back after eating.", true), GROUP_INVENTORY);

	/** True while this module holds the use key down itself. */
	private boolean syntheticUseDown;

	public AutoEatMod() {
		super(ID, "AutoEat", "Eats food when your hunger is low, from your hotbar or inventory.",
				ModCategory.PLAYER_UTILITIES);
	}

	@Override
	public void onEnable() {
		this.syntheticUseDown = false;
	}

	@Override
	public void onDisable() {
		this.stop(Minecraft.getInstance());
		InventoryManager.onModDisabled(OWNER);
	}

	@Override
	public void onTick(Minecraft client) {
		LocalPlayer player = client.player;

		if (player == null || client.level == null || client.gameMode == null || client.options == null
				|| client.screen != null || client.getOverlay() != null || player.isDeadOrDying() || !player.isAlive()
				|| player.isSpectator()) {
			this.stop(client);
			InventoryManager.releaseHotbar(OWNER);
			return;
		}

		int threshold = (int) Math.round(this.hungerThreshold.get());
		int foodLevel = player.getFoodData().getFoodLevel();
		boolean hungry = foodLevel <= threshold && foodLevel < 20;

		if (!hungry) {
			this.stop(client);
			InventoryManager.releaseHotbar(OWNER);
			return;
		}

		// The player changed the slot by hand or another module took over: let go of the use key.
		if (this.syntheticUseDown && !InventoryManager.ownsHotbar(OWNER)) {
			this.releaseUseKey(client);
			return;
		}

		if (player.isUsingItem()) {
			if (this.syntheticUseDown) {
				if (!client.options.keyUse.isDown()) {
					client.options.keyUse.setDown(true);
				}
				return;
			}

			// The player is using an item with their own key. Never interrupt that; the vanilla
			// key handling releases the item when the player lets go of the key.
			return;
		}

		if (this.syntheticUseDown) {
			// Eating finished or was interrupted; drop the synthetic press before choosing again.
			this.releaseUseKey(client);
		}

		// An inventory swap of this module is running (food is on its way to the hotbar).
		// Keep the chosen slot and wait until the task finishes.
		if (InventoryManager.hasActiveTaskFor(OWNER)) {
			return;
		}

		boolean allowGolden = this.allowGoldenApples.get();
		int selected = player.getInventory().getSelectedSlot();
		ItemStack selectedStack = player.getInventory().getItem(selected);

		if (isGoodFood(selectedStack, allowGolden)
				&& InventoryManager.selectHotbar(OWNER, InventoryManager.PRIORITY_EAT, selected,
						this.restoreSlot.get())) {
			if (InventoryManager.ownsHotbar(OWNER)
					&& isGoodFood(player.getInventory().getItem(player.getInventory().getSelectedSlot()), allowGolden)) {
				this.pressUseKey(client);
			}
			return;
		}

		int bestHotbar = this.findBestHotbarFood(player, allowGolden);
		if (bestHotbar >= 0) {
			if (!InventoryManager.selectHotbar(OWNER, InventoryManager.PRIORITY_EAT, bestHotbar,
					this.restoreSlot.get())) {
				return;
			}

			if (!InventoryManager.ownsHotbar(OWNER)) {
				return;
			}

			if (isGoodFood(player.getInventory().getItem(player.getInventory().getSelectedSlot()), allowGolden)) {
				this.pressUseKey(client);
			}
			return;
		}

		if (!this.searchInventory.get() || !(player.containerMenu instanceof InventoryMenu menu)) {
			this.releaseHotbarAndStop(client);
			return;
		}

		int sourceSlot = -1;
		Item sourceItem = null;
		double bestScore = -1.0;

		for (int slot = 9; slot <= 35; slot++) {
			ItemStack stack = menu.getSlot(slot).getItem();
			if (!isGoodFood(stack, allowGolden)) {
				continue;
			}

			double score = foodScore(stack);
			if (score > bestScore) {
				bestScore = score;
				sourceSlot = slot;
				sourceItem = stack.getItem();
			}
		}

		if (sourceSlot < 0 || sourceItem == null) {
			this.releaseHotbarAndStop(client);
			return;
		}

		// Only use an empty hotbar slot. Never swap food over a tool or another
		// occupied slot, because that would pull the old item out of the hotbar.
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
			this.releaseHotbarAndStop(client);
			return;
		}

		if (!InventoryManager.isTaskReady(OWNER, InventoryManager.PRIORITY_EAT)) {
			return;
		}

		if (!InventoryManager.selectHotbar(OWNER, InventoryManager.PRIORITY_EAT, dest, this.restoreSlot.get())) {
			return;
		}

		if (!InventoryManager.ownsHotbar(OWNER)) {
			return;
		}

		if (isGoodFood(player.getInventory().getItem(player.getInventory().getSelectedSlot()), allowGolden)) {
			this.pressUseKey(client);
			return;
		}

		if (!InventoryManager.requestSwap(OWNER, InventoryManager.PRIORITY_EAT, sourceSlot, 36 + dest, sourceItem)) {
			InventoryManager.releaseHotbar(OWNER);
		}
	}

	private void releaseHotbarAndStop(Minecraft client) {
		this.stop(client);
		InventoryManager.releaseHotbar(OWNER);
	}

	private int findBestHotbarFood(LocalPlayer player, boolean allowGolden) {
		int bestSlot = -1;
		double bestScore = -1.0;

		for (int index = 0; index < 9; index++) {
			if (InventoryManager.isSlotLockedByOther(OWNER, 36 + index)) {
				continue;
			}

			ItemStack stack = player.getInventory().getItem(index);
			if (!isGoodFood(stack, allowGolden)) {
				continue;
			}

			double score = foodScore(stack);
			if (score > bestScore) {
				bestScore = score;
				bestSlot = index;
			}
		}

		return bestSlot;
	}

	private void pressUseKey(Minecraft client) {
		if (client.options == null) {
			return;
		}

		if (!client.options.keyUse.isDown()) {
			client.options.keyUse.setDown(true);
			this.syntheticUseDown = true;
		}
	}

	/**
	 * Stops eating and lets go of the use key, but only if this module pressed it.
	 */
	private void stop(Minecraft client) {
		this.releaseUseKey(client);
	}

	private void releaseUseKey(Minecraft client) {
		if (!this.syntheticUseDown) {
			return;
		}

		if (client.options != null && client.options.keyUse.isDown()) {
			client.options.keyUse.setDown(false);
		}
		this.syntheticUseDown = false;
	}

	private static boolean isGoldenApple(ItemStack stack) {
		return stack.is(Items.GOLDEN_APPLE) || stack.is(Items.ENCHANTED_GOLDEN_APPLE);
	}

	private static boolean isGoodFood(ItemStack stack, boolean allowGolden) {
		if (stack.isEmpty()) {
			return false;
		}

		FoodProperties food = stack.get(DataComponents.FOOD);
		if (food == null || food.nutrition() <= 0) {
			return false;
		}

		if (stack.is(Items.CHORUS_FRUIT) || stack.is(Items.ROTTEN_FLESH) || stack.is(Items.SPIDER_EYE)
				|| stack.is(Items.PUFFERFISH) || stack.is(Items.SUSPICIOUS_STEW)) {
			return false;
		}

		if (!allowGolden && isGoldenApple(stack)) {
			return false;
		}

		return true;
	}

	private static double foodScore(ItemStack stack) {
		FoodProperties food = stack.get(DataComponents.FOOD);
		if (food == null) {
			return 0.0;
		}

		return food.nutrition() * 2.0 + food.saturation();
	}
}
