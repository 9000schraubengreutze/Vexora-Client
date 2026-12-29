package com.example.customclient.mod.builtin;

import java.util.Map;

import com.example.customclient.CustomClient;
import com.example.customclient.inventory.InventoryManager;
import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.mod.ModManager;
import com.example.customclient.setting.BooleanSetting;
import com.example.customclient.setting.ModuleEnabledSetting;
import com.example.customclient.setting.NumberSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.equipment.Equippable;

/**
 * AutoArmor: equips and upgrades your armor from your inventory.
 *
 * <p>For each armor slot it looks for an armor piece in your inventory and
 * hotbar with a higher armor score than the piece you wear. Armor score uses
 * the armor points of the item, its protection enchantments, a small remaining
 * durability value and, when Prefer Toughness is on, its armor toughness. With
 * Replace Equipped Armor off, only empty armor slots are filled. Pieces below
 * Minimum Durability are skipped. Every piece moves with a safe swap through
 * the shared {@link InventoryManager}; the old piece goes into the new piece's
 * old slot.
 *
 * <p>An Elytra in the chest slot is never replaced. While the player glides or
 * Elytra Macing runs its dive, AutoArmor pauses. While Elytra Dive Bomb is on
 * and an Elytra is equipped or carried, the chest slot is left to Dive Bomb.
 */
public final class AutoArmorMod extends ClientMod {
	public static final String ID = "auto_armor";

	private static final String OWNER = ID;
	private static final String GROUP_GENERAL = "General";
	private static final String GROUP_INVENTORY = "Inventory";
	private static final EquipmentSlot[] ARMOR_SLOTS = { EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
			EquipmentSlot.FEET };
	private static final int[] ARMOR_MENU_SLOTS = { 5, 6, 7, 8 };

	private final ModuleEnabledSetting enabledSetting = this.add(new ModuleEnabledSetting(
			"enabled", "Enable AutoArmor",
			"Turn AutoArmor on or off. The card header, the mod row and the hotkey switch the same thing.",
			this::isEnabled, this::setEnabled), GROUP_GENERAL);
	private final BooleanSetting replaceEquipped = this.add(new BooleanSetting(
			"replace_equipped", "Replace Equipped Armor",
			"Replace armor you already wear when a better piece is in your inventory. When off, only empty armor "
					+ "slots are filled. An Elytra in the chest slot is never replaced.",
			true), GROUP_GENERAL);
	private final BooleanSetting preferToughness = this.add(new BooleanSetting(
			"prefer_toughness", "Prefer Toughness",
			"Count armor toughness as part of the armor score, so a tougher piece wins ties and small upgrades.",
			true), GROUP_GENERAL);
	private final BooleanSetting searchHotbar = this.add(new BooleanSetting(
			"search_hotbar", "Search Hotbar",
			"Also equip armor pieces from your hotbar. When off, only the main inventory is searched.", true),
			GROUP_INVENTORY);
	private final NumberSetting minDurability = this.add(new NumberSetting(
			"min_durability", "Minimum Durability",
			"Skip armor pieces whose remaining durability is below this percent. 0 allows any piece.",
			0.0, 100.0, 5.0, 5.0, "%"), GROUP_INVENTORY);

	public AutoArmorMod() {
		super(ID, "AutoArmor", "Equips and upgrades your armor from your inventory and hotbar.",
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

		if (player.isFallFlying() || ElytraMacingMod.isOrchestrating()) {
			return;
		}

		if (!InventoryManager.isTaskReady(OWNER, InventoryManager.PRIORITY_ARMOR)) {
			return;
		}

		if (!(player.containerMenu instanceof InventoryMenu menu)) {
			return;
		}

		int maxSourceSlot = this.searchHotbar.get() ? 44 : 35;

		for (int armorIndex = 0; armorIndex < ARMOR_SLOTS.length; armorIndex++) {
			int armorMenuSlot = ARMOR_MENU_SLOTS[armorIndex];
			EquipmentSlot equipmentSlot = ARMOR_SLOTS[armorIndex];
			Slot armorSlot = menu.getSlot(armorMenuSlot);
			ItemStack current = armorSlot.getItem();

			if (equipmentSlot == EquipmentSlot.CHEST && this.shouldKeepChestSlot(menu, current)) {
				continue;
			}

			if (!current.isEmpty()) {
				if (!this.replaceEquipped.get() || !armorSlot.mayPickup(player)) {
					continue;
				}
			}

			double currentScore = this.score(current, equipmentSlot);
			double bestScore = currentScore;
			int bestMenuSlot = -1;
			Item bestItem = null;

			for (int slot = 9; slot <= maxSourceSlot; slot++) {
				if (InventoryManager.isSlotLockedByOther(OWNER, slot)) {
					continue;
				}

				ItemStack stack = menu.getSlot(slot).getItem();
				if (stack.isEmpty()) {
					continue;
				}

				Equippable equippable = stack.get(DataComponents.EQUIPPABLE);
				if (equippable == null || equippable.slot() != equipmentSlot || stack.is(Items.ELYTRA)) {
					continue;
				}

				if (!this.durabilityOk(stack)) {
					continue;
				}

				double score = this.score(stack, equipmentSlot);
				if (score <= 0.0 || score <= bestScore + 1.0E-6) {
					continue;
				}

				Slot source = menu.getSlot(slot);
				if (!source.mayPickup(player) || !armorSlot.mayPlace(stack)) {
					continue;
				}

				bestScore = score;
				bestMenuSlot = slot;
				bestItem = stack.getItem();
			}

			if (bestMenuSlot >= 0 && bestItem != null) {
				InventoryManager.requestArmorUpgrade(OWNER, InventoryManager.PRIORITY_ARMOR, bestMenuSlot, armorMenuSlot,
						bestItem);
				return;
			}
		}
	}

	/**
	 * True when AutoArmor must leave the chest slot for an Elytra.
	 *
	 * <p>A worn Elytra is never replaced. While Elytra Dive Bomb is on, the chest
	 * slot is also left alone when an Elytra is equipped or carried, or when Dive
	 * Bomb owns a chest task or the hotbar. AutoArmor then cannot race Dive Bomb
	 * for the chest slot during its drop or re-equip.
	 */
	private boolean shouldKeepChestSlot(InventoryMenu menu, ItemStack currentChest) {
		if (currentChest.is(Items.ELYTRA)) {
			return true;
		}

		if (!isModEnabled(ElytraDiveBombMod.ID)) {
			return false;
		}

		if (InventoryManager.hasActiveTaskFor(ElytraDiveBombMod.ID)
				|| ElytraDiveBombMod.ID.equals(InventoryManager.getHotbarOwner())) {
			return true;
		}

		for (int slot = 5; slot <= 44; slot++) {
			if (menu.getSlot(slot).getItem().is(Items.ELYTRA)) {
				return true;
			}
		}

		return false;
	}

	private static boolean isModEnabled(String modId) {
		ModManager manager = CustomClient.getModManager();
		ClientMod mod = manager == null ? null : manager.getMod(modId);
		return mod != null && mod.isEnabled();
	}

	private double score(ItemStack stack, EquipmentSlot slot) {
		if (stack.isEmpty()) {
			return 0.0;
		}

		Equippable equippable = stack.get(DataComponents.EQUIPPABLE);
		if (equippable == null || equippable.slot() != slot) {
			return 0.0;
		}

		double armor = 0.0;
		double toughness = 0.0;
		ItemAttributeModifiers modifiers = stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS,
				ItemAttributeModifiers.EMPTY);

		for (ItemAttributeModifiers.Entry entry : modifiers.modifiers()) {
			if (entry.attribute().value() == Attributes.ARMOR.value()) {
				armor += entry.modifier().amount();
			} else if (entry.attribute().value() == Attributes.ARMOR_TOUGHNESS.value()) {
				toughness += entry.modifier().amount();
			}
		}

		if (armor <= 0.0) {
			return 0.0;
		}

		double score = armor * 2.0;
		if (this.preferToughness.get()) {
			score += toughness;
		}

		score += this.enchantmentScore(stack);
		score += this.durabilityFraction(stack) * 0.5;
		return score;
	}

	/**
	 * Adds a small score for armor enchantments. Protection is the strongest
	 * general bonus; specialized protection and Mending are worth half as much,
	 * and the remaining armor enchantments are worth a quarter per level.
	 */
	private double enchantmentScore(ItemStack stack) {
		double score = 0.0;

		for (Map.Entry<Holder<Enchantment>, Integer> entry : stack.getEnchantments().entrySet()) {
			Holder<Enchantment> enchantment = entry.getKey();
			int level = entry.getValue();

			if (level <= 0) {
				continue;
			}

			if (enchantment.is(Enchantments.PROTECTION)) {
				score += level;
			} else if (enchantment.is(Enchantments.FIRE_PROTECTION) || enchantment.is(Enchantments.BLAST_PROTECTION)
					|| enchantment.is(Enchantments.PROJECTILE_PROTECTION)
					|| enchantment.is(Enchantments.FEATHER_FALLING) || enchantment.is(Enchantments.MENDING)) {
				score += level * 0.5;
			} else if (enchantment.is(Enchantments.UNBREAKING) || enchantment.is(Enchantments.THORNS)
					|| enchantment.is(Enchantments.RESPIRATION) || enchantment.is(Enchantments.AQUA_AFFINITY)
					|| enchantment.is(Enchantments.DEPTH_STRIDER) || enchantment.is(Enchantments.FROST_WALKER)
					|| enchantment.is(Enchantments.SOUL_SPEED) || enchantment.is(Enchantments.SWIFT_SNEAK)) {
				score += level * 0.25;
			}
		}

		return score;
	}

	private double durabilityFraction(ItemStack stack) {
		if (!stack.isDamageableItem()) {
			return 1.0;
		}

		int maxDamage = stack.getMaxDamage();
		if (maxDamage <= 0) {
			return 1.0;
		}

		int remaining = maxDamage - stack.getDamageValue();
		if (remaining <= 0) {
			return 0.0;
		}

		return Math.min(1.0, remaining / (double) maxDamage);
	}

	private boolean durabilityOk(ItemStack stack) {
		double minimum = this.minDurability.get();
		if (minimum <= 0.0 || !stack.isDamageableItem()) {
			return true;
		}

		int maxDamage = stack.getMaxDamage();
		if (maxDamage <= 0) {
			return true;
		}

		int remaining = maxDamage - stack.getDamageValue();
		return remaining > 0 && remaining * 100.0 / maxDamage >= minimum;
	}
}
