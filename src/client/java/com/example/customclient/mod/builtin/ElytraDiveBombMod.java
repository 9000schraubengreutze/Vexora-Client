package com.example.customclient.mod.builtin;

import com.example.customclient.conflict.ConflictGroup;

import com.example.customclient.combat.AttackEvents;
import com.example.customclient.combat.CombatTargets;
import com.example.customclient.inventory.InventoryManager;
import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.setting.BooleanSetting;
import com.example.customclient.setting.ModuleEnabledSetting;
import com.example.customclient.setting.NumberSetting;
import com.example.customclient.setting.Setting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.equipment.Equippable;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Elytra Dive Bomb: drops your Elytra just before impact so fall distance
 * powers a Mace smash, then optionally puts the Elytra back.
 *
 * <p>While you glide with an Elytra, the module measures the distance to the
 * solid ground straight below you and to a target. A target is the living
 * entity under your crosshair, or the nearest visible living entity in front
 * of you inside the Swap Distance. When the ground or a target is inside Swap
 * Distance, the module starts one chest-slot change through the shared
 * {@link InventoryManager}: with Equip Chestplate on Drop it swaps the Elytra
 * for the best chestplate in your inventory or hotbar; with that switch off,
 * or when no chestplate is found, it moves the Elytra into an empty inventory
 * or hotbar slot. The drop uses {@code requestSwap} or {@code requestArmorUnequip}
 * at priority {@code PRIORITY_DIVE_BOMB}, so clicks are checked, run one at a
 * time, and stop safely if a screen opens or the inventory menu changes.
 *
 * <p>With Auto Equip Mace on, the hotbar selects a Mace when the dive starts
 * and puts your previous slot back when the dive ends. A manual slot pick or an
 * open screen stops the module from forcing the slot again. Once the chest
 * slot no longer holds an Elytra, the dive is in its falling phase. Landing on
 * the ground, in water or lava, on a climbable block, or sending an attack at a
 * living entity counts as the end of the fall. With Re-equip Elytra After Hit
 * on, the module waits Re-equip Delay ticks and then swaps the Elytra from your
 * inventory back into the chest slot; a chestplate there goes into the Elytra's
 * old slot. Re-equip stops after a bounded wait if the Elytra cannot be moved
 * safely. With that switch off, the chest slot stays as it is after landing or
 * the hit.
 *
 * <p>Pause in Inventory, Pause in Chat and Pause in Menus stop the dive and
 * release the hotbar while a matching screen is open; any running click task is
 * cancelled before its first click or finishes safely through the shared
 * manager. With Pause in Menus off, Pause in Chat and Pause in Inventory decide
 * alone. A screen with no matching pause switch on freezes the dive; the shared
 * manager still lets go of the hotbar safely, and the dive continues when the
 * screen closes. Death, leaving the world, opening a loading overlay and
 * disabling the module reset the dive at once.
 */
public final class ElytraDiveBombMod extends ClientMod {
	public static final String ID = "elytra_dive_bomb";

	private static final String OWNER = ID;
	private static final String GROUP_GENERAL = "General";
	private static final String GROUP_RECOVERY = "Recovery";
	private static final String GROUP_PAUSING = "Pausing";
	/** Chest armor menu slot in {@link InventoryMenu} (head 5, chest 6, legs 7, feet 8). */
	private static final int CHEST_MENU_SLOT = 6;
	private static final int INVENTORY_SLOT_START = 9;
	private static final int HOTBAR_SLOT_END = 44;
	/** Longest wait for the re-equip swap to finish or become possible. */
	private static final int RE_EQUIP_TIMEOUT_TICKS = 100;

	private final ModuleEnabledSetting enabledSetting = this.add(new ModuleEnabledSetting(
			"enabled", "Enable Elytra Dive Bomb",
			"Turn Elytra Dive Bomb on or off. The card header, the mod row and the hotkey switch the same thing.",
			this::isEnabled, this::setEnabled), GROUP_GENERAL);
	private final NumberSetting swapDistance = this.add(new NumberSetting(
			"swap_distance", "Swap Distance",
			"Distance in blocks to the target or the solid ground below that starts the drop. When the target " +
			"you look at, the nearest visible living target in front of you, or the ground straight below you is " +
			"inside this distance, your Elytra comes off. 1 block = 1 meter in the world.",
			1.0, 32.0, 0.5, 8.0, " blocks"), GROUP_GENERAL);
	private final BooleanSetting equipChestplate = this.add(new BooleanSetting(
			"equip_chestplate", "Equip Chestplate on Drop",
			"When the drop starts, swap the Elytra for the best chestplate in your inventory or hotbar (highest " +
			"armor points, then toughness). When off, the Elytra moves to an empty slot and the chest slot stays " +
			"empty. If no chestplate is found, the Elytra moves to an empty slot instead.",
			true), GROUP_GENERAL);
	private final BooleanSetting autoEquipMace = this.add(new BooleanSetting(
			"auto_equip_mace", "Auto Equip Mace",
			"When the dive starts, select a Mace in your hotbar so it is ready for the hit. Your previous slot " +
			"comes back when the dive ends. A manual slot pick or an open screen stops the module from forcing " +
			"the slot again.",
			true), GROUP_GENERAL);
	private final BooleanSetting reequipElytra = this.add(new BooleanSetting(
			"reequip_elytra", "Re-equip Elytra After Hit",
			"After you land or send an attack while falling, put the Elytra back in your chest slot. A " +
			"chestplate equipped on the drop goes into the Elytra's old slot. When off, the chest slot stays as " +
			"it is after landing or the hit.",
			true), GROUP_RECOVERY);
	private final NumberSetting reequipDelay = this.add(new NumberSetting(
			"reequip_delay", "Re-equip Delay",
			"Game ticks to wait after you land or send the hit before the Elytra re-equip starts. 0 starts on " +
			"the next tick; 20 ticks = 1 second, 1 tick = 50 ms.",
			0.0, 100.0, 1.0, 5.0, " ticks"), GROUP_RECOVERY);
	private final BooleanSetting pauseInventory = this.add(new BooleanSetting(
			"pause_inventory", "Pause in Inventory",
			"Stop the dive and release the hotbar while your inventory or a container (chest, furnace and so " +
			"on) is open. Pause in Menus also stops the dive on this screen when it is on. A paused dive does " +
			"not resume after the screen closes.",
			true), GROUP_PAUSING);
	private final BooleanSetting pauseChat = this.add(new BooleanSetting(
			"pause_in_chat", "Pause in Chat",
			"Stop the dive and release the hotbar while the chat screen is open. Pause in Menus also stops the " +
			"dive on this screen when it is on. A paused dive does not resume after the screen closes.",
			true), GROUP_PAUSING);
	private final BooleanSetting pauseMenus = this.add(new BooleanSetting(
			"pause_in_menus", "Pause in Menus",
			"Stop the dive and release the hotbar while any menu is open, including chat and the inventory. " +
			"Turn off to let Pause in Chat and Pause in Inventory decide alone. A screen with no matching pause " +
			"switch on freezes the dive until it closes.",
			true), GROUP_PAUSING);

	private State state = State.IDLE;
	/** Ticks left before the Elytra re-equip starts. */
	private int delayTicks;
	/** Ticks left to start or finish the Elytra re-equip before the dive gives up. */
	private int reequipTimeoutTicks;
	/** True after an outgoing attack on a living entity during the falling phase. */
	private boolean hitLanded;
	/** True while Auto Equip Mace owns the selected hotbar slot for this dive. */
	private boolean hotbarHoldActive;
	/** True once the dive has tried to pick Mace or has nothing to retry. */
	private boolean maceSelectionDone;

	public ElytraDiveBombMod() {
		super(ID, "Elytra Dive Bomb",
				"Swaps your Elytra off before impact so fall distance powers a Mace smash, then re-equips it.",
				ModCategory.MACE);
		this.addConflictGroups(ConflictGroup.MACE_ORCHESTRATION);
		AttackEvents.register(this::onAttack);
	}

	@Override
	public void onEnable() {
		this.finishDive();
	}

	@Override
	public void onDisable() {
		this.cancelDive();
	}

	@Override
	protected void onSettingChanged(Setting<?> setting) {
		if (setting == this.autoEquipMace && !this.autoEquipMace.get()) {
			this.releaseMaceHotbar();
			this.maceSelectionDone = true;
		} else if (setting == this.reequipElytra && !this.reequipElytra.get()
				&& (this.state == State.RE_EQUIP_WAIT || this.state == State.RE_EQUIPPING)) {
			this.cancelDive();
		}
	}

	/**
	 * Called by {@link AttackEvents} at the start of every attack. An attack on
	 * a living entity while the dive is in its falling phase counts as the hit
	 * that allows the Elytra to come back.
	 */
	private void onAttack(Player attacker, Entity target) {
		if (!(attacker instanceof LocalPlayer player) || !this.isEnabled() || this.state != State.FALLING) {
			return;
		}

		Minecraft client = Minecraft.getInstance();

		if (client.player != player || client.level == null || client.screen != null || client.getOverlay() != null
				|| player.isDeadOrDying() || !player.isAlive() || player.isSpectator()) {
			return;
		}

		if (!(target instanceof LivingEntity living) || !CombatTargets.isValidTarget(player, living)) {
			return;
		}

		this.hitLanded = true;
	}

	@Override
	public void onTick(Minecraft client) {
		LocalPlayer player = client.player;

		if (player == null || client.level == null || client.gameMode == null || client.options == null
				|| player.isDeadOrDying() || !player.isAlive() || player.isSpectator()) {
			this.cancelDive();
			return;
		}

		if (client.getOverlay() != null) {
			this.cancelDive();
			return;
		}

		if (this.pausesForScreen(client)) {
			// A matching pause switch stops the dive and restores the slot.
			this.cancelDive();
			return;
		}

		if (client.screen != null) {
			// No pause switch matches this screen: freeze. InventoryManager already let go of the hotbar,
			// and the dive must not take it back after the screen closes.
			this.hotbarHoldActive = false;
			this.maceSelectionDone = true;
			return;
		}

		if (this.state == State.IDLE) {
			if (InventoryManager.ownsHotbar(OWNER)) {
				InventoryManager.releaseHotbar(OWNER);
			}
			this.tryStartDive(client, player);
			return;
		}

		this.tickMaceHotbar(player);

		switch (this.state) {
			case DROPPING -> this.tickDropping(client, player);
			case FALLING -> this.tickFalling(player);
			case RE_EQUIP_WAIT -> this.tickReequipWait(player);
			case RE_EQUIPPING -> this.tickReequipping(player);
			default -> {
			}
		}
	}

	/**
	 * Starts a dive when the player glides with an Elytra and the ground or a
	 * target is inside Swap Distance. Mace is selected first, then the chest
	 * change is requested; if the request cannot start, the hotbar is released
	 * and the module tries again on a later tick.
	 */
	private void tryStartDive(Minecraft client, LocalPlayer player) {
		if (!player.isFallFlying() || !player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA)) {
			return;
		}

		if (!this.isApproachClose(client, player)) {
			return;
		}

		DropPlan plan = this.planDropSwap(player);

		if (plan == null || !InventoryManager.isTaskReady(OWNER, InventoryManager.PRIORITY_DIVE_BOMB)) {
			return;
		}

		boolean maceSelected = false;
		this.maceSelectionDone = false;

		if (this.autoEquipMace.get()) {
			int maceSlot = this.findMaceSlot(player);

			if (maceSlot < 0) {
				this.maceSelectionDone = true;
			} else if (InventoryManager.selectHotbar(OWNER, InventoryManager.PRIORITY_DIVE_BOMB, maceSlot, true)) {
				this.hotbarHoldActive = true;
				this.maceSelectionDone = true;
				maceSelected = true;
			}
		} else {
			this.maceSelectionDone = true;
		}

		if (!plan.request()) {
			if (maceSelected) {
				InventoryManager.releaseHotbar(OWNER);
			}
			this.hotbarHoldActive = false;
			this.maceSelectionDone = false;
			return;
		}

		this.state = State.DROPPING;
		this.delayTicks = 0;
		this.reequipTimeoutTicks = 0;
		this.hitLanded = false;
	}

	/**
	 * Waits for the chest change to take the Elytra off. If the swap was
	 * interrupted before it could finish and the player still glides inside
	 * Swap Distance, the request is started again.
	 */
	private void tickDropping(Minecraft client, LocalPlayer player) {
		if (!player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA)) {
			if (InventoryManager.hasActiveTaskFor(OWNER)) {
				// Wait for the drop clicks to place the Elytra before the falling phase uses the hotbar.
				return;
			}

			this.state = State.FALLING;
			return;
		}

		if (InventoryManager.hasActiveTaskFor(OWNER)) {
			return;
		}

		if (player.isFallFlying() && this.isApproachClose(client, player)) {
			DropPlan plan = this.planDropSwap(player);

			if (plan == null) {
				this.cancelDive();
				return;
			}

			plan.request();
			return;
		}

		this.cancelDive();
	}

	/**
	 * Waits for landing or a hit while the Elytra is off. Then either starts
	 * the re-equip wait or ends the dive when Re-equip Elytra After Hit is off.
	 */
	private void tickFalling(LocalPlayer player) {
		if (player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA)) {
			// The player put the Elytra back by hand while the dive was falling.
			this.finishDive();
			return;
		}

		boolean landed = player.onGround() || player.isInWater() || player.isInLava() || player.onClimbable();

		if (!this.hitLanded && !landed) {
			return;
		}

		this.hitLanded = false;

		if (!this.reequipElytra.get()) {
			this.finishDive();
			return;
		}

		this.state = State.RE_EQUIP_WAIT;
		this.delayTicks = this.reequipDelayTicks();
		this.reequipTimeoutTicks = RE_EQUIP_TIMEOUT_TICKS;
	}

	/** Counts down Re-equip Delay, then asks for the Elytra swap. */
	private void tickReequipWait(LocalPlayer player) {
		if (this.delayTicks > 0) {
			this.delayTicks--;
			return;
		}

		this.state = State.RE_EQUIPPING;
		this.reequipTimeoutTicks = RE_EQUIP_TIMEOUT_TICKS;
		this.tickReequipping(player);
	}

	/**
	 * Swaps the Elytra back into the chest slot when one is in the inventory.
	 * Waits while an inventory task is using the cursor, retries safely when
	 * the chest slot is busy, and stops after a bounded wait or when no Elytra
	 * is left in the inventory.
	 */
	private void tickReequipping(LocalPlayer player) {
		if (player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA)) {
			if (!InventoryManager.hasActiveTaskFor(OWNER)) {
				this.finishDive();
			}
			return;
		}

		if (InventoryManager.hasActiveTaskFor(OWNER)) {
			return;
		}

		if (this.reequipTimeoutTicks > 0) {
			this.reequipTimeoutTicks--;

			if (this.reequipTimeoutTicks <= 0) {
				this.finishDive();
				return;
			}
		}

		int elytraSlot = this.findElytraSlot(player);

		if (elytraSlot >= 0) {
			if (InventoryManager.requestSwap(OWNER, InventoryManager.PRIORITY_DIVE_BOMB, elytraSlot,
					CHEST_MENU_SLOT, Items.ELYTRA)) {
				this.reequipTimeoutTicks = RE_EQUIP_TIMEOUT_TICKS;
			}
			return;
		}

		if (!this.hasElytraInInventory(player)) {
			// The Elytra is gone from the inventory (for example dropped by hand).
			this.finishDive();
		}
	}

	/**
	 * Keeps Auto Equip Mace honest: keeps the selected slot while the shared
	 * manager still owns it, stops on a manual pick or a screen release, and
	 * retries the Mace choice while the dive is starting or falling if an
	 * earlier task blocked it.
	 */
	private void tickMaceHotbar(LocalPlayer player) {
		if (this.hotbarHoldActive) {
			if (!InventoryManager.ownsHotbar(OWNER)) {
				// The player picked a slot, another module took the hotbar, or the manager let go.
				this.hotbarHoldActive = false;
				this.maceSelectionDone = true;
			}
			return;
		}

		if (this.maceSelectionDone || !this.autoEquipMace.get()) {
			return;
		}

		if (this.state != State.DROPPING && this.state != State.FALLING) {
			return;
		}

		int maceSlot = this.findMaceSlot(player);

		if (maceSlot < 0) {
			this.maceSelectionDone = true;
			return;
		}

		if (InventoryManager.selectHotbar(OWNER, InventoryManager.PRIORITY_DIVE_BOMB, maceSlot, true)) {
			this.hotbarHoldActive = true;
			this.maceSelectionDone = true;
		}
	}

	/** True when the ground below or a valid target is inside Swap Distance. */
	private boolean isApproachClose(Minecraft client, LocalPlayer player) {
		return this.approachDistance(client, player) <= this.swapDistance.get();
	}

	/** Smaller of the distance to the ground straight below and to the best target. */
	private double approachDistance(Minecraft client, LocalPlayer player) {
		double groundDistance = groundDistance(player);
		LivingEntity target = this.findDiveTarget(client, player);

		if (target == null) {
			return groundDistance;
		}

		return Math.min(groundDistance, CombatTargets.centerDistance(player, target));
	}

	/** Distance from the player's feet to the first solid block straight below. */
	public static double groundDistance(LocalPlayer player) {
		Vec3 start = player.position();
		Vec3 end = new Vec3(start.x, player.level().getMinY() - 1.0, start.z);
		BlockHitResult hit = player.level().clip(new ClipContext(start, end, ClipContext.Block.COLLIDER,
				ClipContext.Fluid.NONE, player));

		if (hit.getType() == HitResult.Type.MISS) {
			return Double.POSITIVE_INFINITY;
		}

		return Math.max(0.0, start.y - hit.getLocation().y);
	}

	/** Finds a target inside Swap Distance through the shared combat target picker. */
	private LivingEntity findDiveTarget(Minecraft client, LocalPlayer player) {
		return CombatTargets.findCrosshairOrFrontTarget(client, player, this.swapDistance.get());
	}

	/**
	 * Drops the Elytra for another module that owns the coordinated dive. Uses
	 * the same chestplate choice, empty-slot fallback and checked inventory
	 * click task as the normal dive.
	 */
	public boolean orchestratedDropElytra(LocalPlayer player, boolean equipChestplate, String owner, int priority) {
		if (player == null || owner == null) {
			return false;
		}

		DropPlan plan = this.planDropSwap(player, equipChestplate, owner, priority);
		return plan != null && InventoryManager.isTaskReady(owner, priority) && plan.request();
	}

	/** Puts an Elytra from the inventory back into the chest slot for another module. */
	public boolean orchestratedReequipElytra(LocalPlayer player, String owner, int priority) {
		if (player == null || owner == null) {
			return false;
		}

		int elytraSlot = this.findElytraSlot(player, owner);
		return elytraSlot >= 0 && InventoryManager.requestSwap(owner, priority, elytraSlot, CHEST_MENU_SLOT,
				Items.ELYTRA);
	}

	/** True when any inventory or hotbar slot holds an Elytra. */
	public boolean orchestratedHasElytraInInventory(LocalPlayer player) {
		return this.hasElytraInInventory(player);
	}

	/**
	 * Plans the chest-slot change: chestplate swap when the switch is on and a
	 * usable chestplate exists, otherwise moving the Elytra into an empty slot.
	 */
	private DropPlan planDropSwap(LocalPlayer player) {
		return this.planDropSwap(player, this.equipChestplate.get(), OWNER, InventoryManager.PRIORITY_DIVE_BOMB);
	}

	private DropPlan planDropSwap(LocalPlayer player, boolean equipChestplate, String owner, int priority) {
		if (!(player.containerMenu instanceof InventoryMenu menu) || menu.containerId != 0) {
			return null;
		}

		ItemStack chestStack = player.getItemBySlot(EquipmentSlot.CHEST);

		if (!chestStack.is(Items.ELYTRA) || !menu.getCarried().isEmpty()) {
			return null;
		}

		if (equipChestplate) {
			int chestplateSlot = this.findChestplateSlot(menu, player, owner);

			if (chestplateSlot >= 0) {
				ItemStack chestplate = menu.getSlot(chestplateSlot).getItem();
				return new DropPlan(owner, priority, false, chestplateSlot, CHEST_MENU_SLOT, chestplate.getItem());
			}
		}

		int emptySlot = this.findEmptySlot(menu, player, chestStack, owner);

		if (emptySlot < 0) {
			return null;
		}

		return new DropPlan(owner, priority, true, CHEST_MENU_SLOT, emptySlot, Items.ELYTRA);
	}

	/**
	 * Finds the best usable chestplate with a positive armor score in the main
	 * inventory and hotbar. Ties stay with the first slot, main inventory first.
	 */
	private int findChestplateSlot(InventoryMenu menu, LocalPlayer player, String owner) {
		int bestSlot = -1;
		double bestScore = -1.0;

		for (int slot = INVENTORY_SLOT_START; slot <= HOTBAR_SLOT_END; slot++) {
			if (InventoryManager.isSlotLockedByOther(owner, slot)) {
				continue;
			}

			Slot menuSlot = menu.getSlot(slot);
			ItemStack stack = menuSlot.getItem();

			if (stack.isEmpty() || stack.is(Items.ELYTRA)) {
				continue;
			}

			// 1.21.11 equipment component: only items made for the chest slot count.
			Equippable equippable = stack.get(DataComponents.EQUIPPABLE);

			if (equippable == null || equippable.slot() != EquipmentSlot.CHEST) {
				continue;
			}

			if (stack.isDamageableItem() && stack.getDamageValue() >= stack.getMaxDamage()) {
				continue;
			}

			if (!menuSlot.mayPickup(player) || !menu.getSlot(CHEST_MENU_SLOT).mayPlace(stack)) {
				continue;
			}

			double score = chestplateScore(stack);

			if (score > 0.0 && score > bestScore + 1.0E-6) {
				bestScore = score;
				bestSlot = slot;
			}
		}

		return bestSlot;
	}

	private static double chestplateScore(ItemStack stack) {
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

		return armor * 2.0 + toughness;
	}

	/** First empty main-inventory slot, then hotbar slot, that can hold the stack. */
	private int findEmptySlot(InventoryMenu menu, LocalPlayer player, ItemStack stack, String owner) {
		for (int slot = INVENTORY_SLOT_START; slot <= HOTBAR_SLOT_END; slot++) {
			if (InventoryManager.isSlotLockedByOther(owner, slot)) {
				continue;
			}

			Slot menuSlot = menu.getSlot(slot);

			if (!menuSlot.getItem().isEmpty() || !menuSlot.mayPlace(stack)) {
				continue;
			}

			return slot;
		}

		return -1;
	}

	/** Menu slot (9 to 44) holding the Elytra, skipping slots locked by another module. */
	private int findElytraSlot(LocalPlayer player) {
		return this.findElytraSlot(player, OWNER);
	}

	private int findElytraSlot(LocalPlayer player, String owner) {
		if (!(player.containerMenu instanceof InventoryMenu menu)) {
			return -1;
		}

		for (int slot = INVENTORY_SLOT_START; slot <= HOTBAR_SLOT_END; slot++) {
			if (InventoryManager.isSlotLockedByOther(owner, slot)) {
				continue;
			}

			if (menu.getSlot(slot).getItem().is(Items.ELYTRA)) {
				return slot;
			}
		}

		return -1;
	}

	/** True when any inventory or hotbar slot holds an Elytra, even a locked one. */
	private boolean hasElytraInInventory(LocalPlayer player) {
		if (!(player.containerMenu instanceof InventoryMenu menu)) {
			return false;
		}

		for (int slot = INVENTORY_SLOT_START; slot <= HOTBAR_SLOT_END; slot++) {
			if (menu.getSlot(slot).getItem().is(Items.ELYTRA)) {
				return true;
			}
		}

		return false;
	}

	private int findMaceSlot(LocalPlayer player) {
		int selected = player.getInventory().getSelectedSlot();

		if (this.isMaceSlot(player, selected)) {
			return selected;
		}

		for (int slot = 0; slot < 9; slot++) {
			if (slot != selected && this.isMaceSlot(player, slot)) {
				return slot;
			}
		}

		return -1;
	}

	private boolean isMaceSlot(LocalPlayer player, int slot) {
		if (InventoryManager.isSlotLockedByOther(OWNER, 36 + slot)) {
			return false;
		}

		ItemStack stack = player.getInventory().getItem(slot);
		return !stack.isEmpty() && stack.is(Items.MACE);
	}

	private int reequipDelayTicks() {
		return (int) Math.round(this.reequipDelay.get());
	}

	/**
	 * True when the open screen is set to stop the dive. With the default
	 * switches, every screen stops it. When Pause in Menus is off, Pause in Chat
	 * and Pause in Inventory decide alone.
	 */
	private boolean pausesForScreen(Minecraft client) {
		Screen screen = client.screen;

		if (screen == null) {
			return false;
		}

		if (screen instanceof ChatScreen) {
			if (this.pauseChat.get()) {
				return true;
			}
		} else if (screen instanceof AbstractContainerScreen<?>) {
			if (this.pauseInventory.get()) {
				return true;
			}
		}

		return this.pauseMenus.get();
	}

	private void releaseMaceHotbar() {
		if (this.hotbarHoldActive || InventoryManager.ownsHotbar(OWNER)) {
			InventoryManager.releaseHotbar(OWNER);
		}

		this.hotbarHoldActive = false;
	}

	/** Ends the dive and releases the hotbar, restoring the previous slot when it still owns it. */
	private void finishDive() {
		this.state = State.IDLE;
		this.delayTicks = 0;
		this.reequipTimeoutTicks = 0;
		this.hitLanded = false;
		this.hotbarHoldActive = false;
		this.maceSelectionDone = false;
		InventoryManager.releaseHotbar(OWNER);
	}

	/** Ends the dive and cancels a swap task that has not clicked yet. */
	private void cancelDive() {
		this.finishDive();
		InventoryManager.cancelTask(OWNER);
	}

	private record DropPlan(String owner, int priority, boolean armorUnequip, int sourceSlot, int targetSlot,
			Item item) {
		private boolean request() {
			return this.armorUnequip
					? InventoryManager.requestArmorUnequip(this.owner, this.priority, this.sourceSlot,
							this.targetSlot, this.item)
					: InventoryManager.requestSwap(this.owner, this.priority, this.sourceSlot,
							this.targetSlot, this.item);
		}
	}

	private enum State {
		/** Gliding and waiting for a target or the ground to come inside Swap Distance. */
		IDLE,
		/** Swap requested; waiting for the Elytra to leave the chest slot. */
		DROPPING,
		/** Elytra is off; waiting for landing or a hit. */
		FALLING,
		/** Landing or hit seen; waiting Re-equip Delay ticks. */
		RE_EQUIP_WAIT,
		/** Asking for the Elytra swap back into the chest slot. */
		RE_EQUIPPING
	}
}
