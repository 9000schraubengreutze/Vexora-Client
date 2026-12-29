package com.example.customclient.combat;

import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Shared weapon check for the combat mods.
 */
public final class Weapons {
	private Weapons() {
	}

	/**
	 * Weapons are swords, axes, spears and the mace (the weapon enchantment tag),
	 * plus tridents, bows and crossbows.
	 */
	public static boolean isWeapon(ItemStack stack) {
		if (stack.isEmpty()) {
			return false;
		}

		if (stack.is(holder -> holder.is(ItemTags.WEAPON_ENCHANTABLE))) {
			return true;
		}

		Item item = stack.getItem();
		return item == Items.TRIDENT || item == Items.BOW || item == Items.CROSSBOW;
	}
}
