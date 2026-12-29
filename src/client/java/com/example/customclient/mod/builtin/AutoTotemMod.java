package com.example.customclient.mod.builtin;

import com.example.customclient.inventory.InventoryManager;
import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.setting.BooleanSetting;
import com.example.customclient.setting.ModuleEnabledSetting;
import com.example.customclient.setting.NumberSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * AutoTotem: keeps a Totem of Undying in your offhand.
 *
 * <p>With Keep Totem Equipped on, a totem from your inventory moves to the
 * offhand whenever the offhand has no totem. With it off, a totem moves there
 * only when your health plus absorption is at or below Health Threshold. The
 * move is a swap through the shared {@link InventoryManager}; the inventory
 * stays on the same hotbar slot and any old offhand item goes into the totem's
 * old slot.
 */
public final class AutoTotemMod extends ClientMod {
	public static final String ID = "auto_totem";

	private static final String OWNER = ID;
	private static final String GROUP_GENERAL = "General";
	private static final String GROUP_INVENTORY = "Inventory";
	private static final int OFFHAND_SLOT = 45;

	private final ModuleEnabledSetting enabledSetting = this.add(new ModuleEnabledSetting(
			"enabled", "Enable AutoTotem",
			"Turn AutoTotem on or off. The card header, the mod row and the hotkey switch the same thing.",
			this::isEnabled, this::setEnabled), GROUP_GENERAL);
	private final BooleanSetting keepEquipped = this.add(new BooleanSetting(
			"keep_equipped", "Keep Totem Equipped",
			"Always keep a Totem of Undying in your offhand while one is in your inventory. When off, a totem "
					+ "moves to the offhand only when health plus absorption is at or below Health Threshold.",
			true), GROUP_GENERAL);
	private final NumberSetting healthThreshold = this.add(new NumberSetting(
			"health_threshold", "Health Threshold",
			"Health plus absorption at or below this value triggers the totem when Keep Totem Equipped is off.",
			1.0, 20.0, 1.0, 10.0), GROUP_GENERAL);
	private final BooleanSetting includeHotbar = this.add(new BooleanSetting(
			"include_hotbar", "Include Hotbar",
			"Also take a totem from your hotbar. When off, only the main inventory is searched.", true),
			GROUP_INVENTORY);

	public AutoTotemMod() {
		super(ID, "AutoTotem", "Moves a Totem of Undying into your offhand, always or when health is low.",
				ModCategory.PLAYER_UTILITIES);
	}

	@Override
	public void onDisable() {
		InventoryManager.onModDisabled(OWNER);
	}

	@Override
	public void onTick(Minecraft client) {
		LocalPlayer player = client.player;

		if (player == null || client.level == null || client.gameMode == null || client.options == null
				|| client.screen != null || client.getOverlay() != null || player.isDeadOrDying() || !player.isAlive()
				|| player.isSpectator()) {
			return;
		}

		if (player.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) {
			return;
		}

		if (player.isUsingItem() && player.getUsedItemHand() == InteractionHand.OFF_HAND) {
			return;
		}

		if (!InventoryManager.isTaskReady(OWNER, InventoryManager.PRIORITY_TOTEM)) {
			return;
		}

		if (!this.keepEquipped.get()) {
			float health = player.getHealth() + player.getAbsorptionAmount();
			if (health > this.healthThreshold.get()) {
				return;
			}
		}

		if (!(player.containerMenu instanceof InventoryMenu menu)) {
			return;
		}

		int sourceSlot = -1;

		for (int slot = 9; slot <= 35; slot++) {
			if (InventoryManager.isSlotLockedByOther(OWNER, slot)) {
				continue;
			}

			ItemStack stack = menu.getSlot(slot).getItem();
			if (stack.is(Items.TOTEM_OF_UNDYING)) {
				sourceSlot = slot;
				break;
			}
		}

		if (sourceSlot < 0 && this.includeHotbar.get()) {
			for (int slot = 36; slot <= 44; slot++) {
				if (InventoryManager.isSlotLockedByOther(OWNER, slot)) {
					continue;
				}

				ItemStack stack = menu.getSlot(slot).getItem();
				if (stack.is(Items.TOTEM_OF_UNDYING)) {
					sourceSlot = slot;
					break;
				}
			}
		}

		if (sourceSlot < 0) {
			return;
		}

		InventoryManager.requestSwap(OWNER, InventoryManager.PRIORITY_TOTEM, sourceSlot, OFFHAND_SLOT,
				Items.TOTEM_OF_UNDYING);
	}
}
