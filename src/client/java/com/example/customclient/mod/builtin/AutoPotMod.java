package com.example.customclient.mod.builtin;

import java.util.List;

import com.example.customclient.conflict.RotationLock;
import com.example.customclient.inventory.InventoryManager;
import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.setting.BooleanSetting;
import com.example.customclient.setting.ModeSetting;
import com.example.customclient.setting.ModuleEnabledSetting;
import com.example.customclient.setting.NumberSetting;
import com.example.customclient.setting.Setting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;

/**
 * AutoPot / AutoGapple: eats Golden Apples and throws helpful Splash Potions
 * when health, hunger or combat conditions need them.
 *
 * <p>AutoGapple monitors health and hunger. It eats a Golden Apple when health
 * drops below Gapple Min Health or, with Eat On Low Hunger on, when hunger
 * drops below Gapple Min Hunger. Enchanted Golden Apples are only allowed
 * while health is at or below Enchanted Gapple Health Threshold, so they are
 * saved for critical health; when allowed they are preferred over regular
 * Golden Apples. An apple already in the offhand can be eaten without
 * switching slots when Allow Offhand Gapple is on. The apple is consumed
 * through Minecraft's own item-use path and the use key is held down until
 * the stack count drops or the last apple of the stack is used up, then the
 * use key is released and the previous hotbar slot is restored. A short
 * health guard after a consumed apple waits for its
 * Regeneration to finish (or for health to recover to Gapple Min Health), so
 * the module never eats several apples back to back while the first one is
 * still healing.
 *
 * <p>AutoPot classifies Splash Potions from the 1.21.11 item components: only
 * Splash Potions (not drinkable or lingering potions) whose
 * {@link DataComponents#POTION_CONTENTS} effects contain Instant Health,
 * Speed or Fire Resistance count. Healing triggers below Heal Pot Health
 * Threshold. Speed triggers while Speed is missing or has 5 seconds or less
 * left and the player is in combat (recently hurt, hurt by a mob or hurt a
 * mob within 5 seconds). Fire Resistance triggers without the effect active
 * while burning or in lava, and, unless Only Fire Res When Burning is on,
 * while taking fire or lava damage from the last damage source.
 *
 * <p>Every throw claims the hotbar through {@link InventoryManager} at
 * {@code PRIORITY_AUTO_POT} (the Conflict Manager's {@code HotbarLock}) and
 * the {@link RotationLock} at {@code RotationLock.PRIORITY_AUTO_POT}, looks
 * down at Throw Pitch, uses the potion through Minecraft's item-use path,
 * then restores the original pitch (when Restore Original Pitch is on) and
 * the previous hotbar slot (when Restore Previous Slot is on). Pot Throw
 * Cooldown keeps a minimum of 2 ticks between throws so two potions are never
 * thrown on back-to-back ticks. Auto Pull From Inventory moves a matching
 * apple or potion stack into an empty hotbar slot through the shared
 * inventory task system when the hotbar has none.
 *
 * <p>Priority When Critical chooses between a triggered potion and a
 * triggered Golden Apple: Pot First throws the potion first, Gapple First
 * eats the apple first. Higher-priority locks are respected: AutoTotem and
 * Elytra Macing keep the hotbar first, AutoPot's rotation priority sits above
 * AutoXP's pitch lock, and Elytra Macing orchestration pauses the module.
 * Pause in Inventory, Pause in Chat and Pause in Menus stop the current
 * action and restore the slot on their screens; when the switch for the open
 * screen is off, the current eating cycle stays frozen until the screen
 * closes. Death, Spectator mode, loading overlays, world changes and turning
 * the module or AutoGapple off cleanly stop an eating cycle. A Totem of
 * Undying pop detected from entity status 35 and, when Manual Attack Override
 * is on, a held attack key abort eating and restore the hotbar slot.
 */
public final class AutoPotMod extends ClientMod {
	public static final String ID = "auto_pot";

	public static final String PRIORITY_POT_FIRST = "Pot First";
	public static final String PRIORITY_GAPPLE_FIRST = "Gapple First";

	private static final String OWNER = ID;
	private static final String GROUP_GENERAL = "General & Conditions";
	private static final String GROUP_GAPPLE = "AutoGapple";
	private static final String GROUP_POT = "AutoPot";
	private static final int HOTBAR_SLOTS = 9;
	private static final int HOTBAR_MENU_SLOT_START = 36;
	private static final int MAIN_INVENTORY_START = 9;
	private static final int MAIN_INVENTORY_END = 35;
	/** Speed is treated as about to expire at 5 seconds or less. */
	private static final int SPEED_EXPIRE_TICKS = 100;
	/** Recent hurt or attack keeps the player in combat for 5 seconds. */
	private static final int COMBAT_MEMORY_TICKS = 100;
	/** Short pause after an apple is consumed before another can start. */
	private static final int GAPPLE_COOLDOWN_TICKS = 10;
	/** Regeneration duration of the two golden apples in 1.21.11. */
	private static final int GOLDEN_APPLE_REGEN_TICKS = 100;
	private static final int ENCHANTED_GOLDEN_APPLE_REGEN_TICKS = 400;
	private static final PotionKind[] POTION_ORDER = { PotionKind.HEALING, PotionKind.FIRE_RESISTANCE,
			PotionKind.SPEED };

	private static volatile AutoPotMod activeInstance;

	private final ModuleEnabledSetting enabledSetting = this.add(new ModuleEnabledSetting(
			"enabled", "Enable AutoPot / AutoGapple",
			"Turn AutoPot / AutoGapple on or off. The card header, the mod row and the hotkey switch the same thing.",
			this::isEnabled, this::setEnabled), GROUP_GENERAL);
	private final ModeSetting criticalPriority = this.add(new ModeSetting(
			"critical_priority", "Priority When Critical",
			"Pot First: throw a triggered potion before eating a Golden Apple. Gapple First: eat the Golden Apple "
					+ "first and throw the potion afterwards when it is still needed.",
			List.of(PRIORITY_POT_FIRST, PRIORITY_GAPPLE_FIRST), PRIORITY_POT_FIRST), GROUP_GENERAL);
	private final BooleanSetting autoPull = this.add(new BooleanSetting(
			"auto_pull_from_inventory", "Auto Pull From Inventory",
			"When the hotbar has no matching apple or potion, move a stack from the main inventory into an empty "
					+ "hotbar slot.",
			true), GROUP_GENERAL);
	private final BooleanSetting restorePreviousSlot = this.add(new BooleanSetting(
			"restore_previous_slot", "Restore Previous Slot",
			"Put your previous hotbar slot back after eating an apple or throwing a potion.",
			true), GROUP_GENERAL);
	private final BooleanSetting pauseInventory = this.add(new BooleanSetting(
			"pause_in_inventory", "Pause in Inventory",
			"Stop the current action and restore your slot while your inventory or a container (chest, furnace and "
					+ "so on) is open. When off, eating freezes until the screen closes.",
			true), GROUP_GENERAL);
	private final BooleanSetting pauseChat = this.add(new BooleanSetting(
			"pause_in_chat", "Pause in Chat",
			"Stop the current action and restore your slot while the chat screen is open. When off, eating freezes "
					+ "until the chat closes.",
			true), GROUP_GENERAL);
	private final BooleanSetting pauseMenus = this.add(new BooleanSetting(
			"pause_in_menus", "Pause in Menus",
			"Stop the current action and restore your slot on menus and other screens that are not the inventory or "
					+ "chat, such as the game menu and the ClickGUI. When off, eating freezes until the screen closes.",
			true), GROUP_GENERAL);

	private final BooleanSetting enableAutoGapple = this.add(new BooleanSetting(
			"enable_auto_gapple", "Enable AutoGapple",
			"Eat Golden Apples or Enchanted Golden Apples when health or hunger drops below the thresholds.",
			true), GROUP_GAPPLE);
	private final BooleanSetting eatOnLowHealth = this.add(new BooleanSetting(
			"eat_on_low_health", "Eat On Low Health",
			"Eat a Golden Apple when your health drops below Gapple Min Health.",
			true), GROUP_GAPPLE);
	private final NumberSetting gappleMinHealth = this.add(new NumberSetting(
			"gapple_min_health", "Gapple Min Health",
			"Health points (2 points = 1 heart) that trigger a Golden Apple when your health drops below this value.",
			1.0, 20.0, 1.0, 10.0, " HP"), GROUP_GAPPLE);
	private final BooleanSetting eatOnLowHunger = this.add(new BooleanSetting(
			"eat_on_low_hunger", "Eat On Low Hunger",
			"Eat a Golden Apple when your food level drops below Gapple Min Hunger.",
			true), GROUP_GAPPLE);
	private final NumberSetting gappleMinHunger = this.add(new NumberSetting(
			"gapple_min_hunger", "Gapple Min Hunger",
			"Food level (0 to 20) that triggers a Golden Apple when your hunger drops below this value.",
			1.0, 20.0, 1.0, 6.0), GROUP_GAPPLE);
	private final BooleanSetting allowEnchanted = this.add(new BooleanSetting(
			"allow_enchanted_gapple", "Allow Enchanted Gapple",
			"Allow Enchanted Golden Apples, but only at or below Enchanted Gapple Health Threshold. When allowed "
					+ "they are preferred over regular Golden Apples.",
			true), GROUP_GAPPLE);
	private final NumberSetting enchantedHealthThreshold = this.add(new NumberSetting(
			"enchanted_gapple_health_threshold", "Enchanted Gapple Health Threshold",
			"Use Enchanted Golden Apples only when health is at or below this value (2 points = 1 heart).",
			1.0, 20.0, 1.0, 8.0, " HP"), GROUP_GAPPLE);
	private final BooleanSetting allowOffhandGapple = this.add(new BooleanSetting(
			"allow_offhand_gapple", "Allow Offhand Gapple",
			"Eat a Golden Apple or Enchanted Golden Apple that is already held in your offhand without switching "
					+ "hotbar slots.",
			true), GROUP_GAPPLE);
	private final BooleanSetting manualAttackOverride = this.add(new BooleanSetting(
			"manual_attack_override", "Manual Attack Override",
			"Let your own held attack key cancel an eating cycle and restore your previous hotbar slot.",
			true), GROUP_GAPPLE);

	private final BooleanSetting enableAutoPot = this.add(new BooleanSetting(
			"enable_auto_pot", "Enable AutoPot",
			"Throw Splash Potions of Healing, Speed and Fire Resistance when their conditions trigger.",
			true), GROUP_POT);
	private final BooleanSetting enableHealingPotions = this.add(new BooleanSetting(
			"enable_healing_potions", "Enable Healing Potions",
			"Throw a Splash Potion of Healing when health drops below Heal Pot Health Threshold.",
			true), GROUP_POT);
	private final NumberSetting healPotHealthThreshold = this.add(new NumberSetting(
			"heal_pot_health_threshold", "Heal Pot Health Threshold",
			"Health points (2 points = 1 heart) that trigger a Healing potion when your health drops below this value.",
			1.0, 20.0, 1.0, 12.0, " HP"), GROUP_POT);
	private final BooleanSetting enableSpeedPotions = this.add(new BooleanSetting(
			"enable_speed_potions", "Enable Speed Potions",
			"Throw a Splash Potion of Speed when you are in combat and Speed is missing or about to expire.",
			true), GROUP_POT);
	private final BooleanSetting enableFireResistancePotions = this.add(new BooleanSetting(
			"enable_fire_resistance_potions", "Enable Fire Resistance Potions",
			"Throw a Splash Potion of Fire Resistance when you burn or take fire damage without Fire Resistance.",
			true), GROUP_POT);
	private final BooleanSetting onlyFireResWhenBurning = this.add(new BooleanSetting(
			"only_fire_res_when_burning", "Only Fire Res When Burning",
			"Throw Fire Resistance only while you are actually on fire or in lava. When off, recent fire or lava "
					+ "damage also triggers it.",
			false), GROUP_POT);
	private final NumberSetting throwPitch = this.add(new NumberSetting(
			"throw_pitch", "Throw Pitch",
			"Downward look pitch used for potion throws, in degrees. 90 looks straight down.",
			0.0, 90.0, 1.0, 90.0, " deg"), GROUP_POT);
	private final BooleanSetting restoreOriginalPitch = this.add(new BooleanSetting(
			"restore_original_pitch", "Restore Original Pitch",
			"Put your pitch back after each potion throw. When off, your pitch stays at Throw Pitch.",
			true), GROUP_POT);
	private final NumberSetting throwCooldownSetting = this.add(new NumberSetting(
			"pot_throw_cooldown", "Pot Throw Cooldown",
			"Ticks to wait after each potion throw. At least 2 ticks, so two potions are never thrown on "
					+ "back-to-back ticks. 20 ticks = 1 second.",
			2.0, 100.0, 1.0, 20.0, " ticks"), GROUP_POT);

	/** Ticks left before another potion may be thrown. */
	private int throwCooldown;
	/** Ticks of recent combat memory used by the Speed potion trigger. */
	private int combatMemoryTicks;
	/** Ticks left before another Golden Apple may be started. */
	private int gappleCooldown;
	/** Remaining post-apple guard so health triggers wait for Regeneration. */
	private int healthGappleGuardTicks;
	/** True while this module holds the use key down itself. */
	private boolean syntheticUseDown;
	/** True while this module is eating an apple with its own use action. */
	private boolean eatingCycle;
	private InteractionHand eatingHand = InteractionHand.MAIN_HAND;
	private int eatingHotbarSlot = -1;
	private Item eatingItem = Items.GOLDEN_APPLE;
	private int eatingStartCount;
	/** Set by the packet mixin when the local player pops a Totem of Undying. */
	private volatile boolean totemPopPending;
	private LocalPlayer trackedPlayer;

	public AutoPotMod() {
		super(ID, "AutoPot / AutoGapple",
				"Eats Golden Apples and throws helpful Splash Potions when health, hunger or combat needs them.",
				ModCategory.PLAYER);
		activeInstance = this;
	}

	/**
	 * Sees entity status 35 (Totem of Undying pop) after vanilla handles it.
	 * Only a pop of the local player is stored, so the next tick can stop an
	 * active eating cycle cleanly.
	 */
	public static void handleEntityEvent(Minecraft client, ClientboundEntityEventPacket packet) {
		AutoPotMod instance = activeInstance;

		if (instance == null || client == null || client.level == null || client.player == null || packet == null) {
			return;
		}

		if (packet.getEventId() == 35 && packet.getEntity(client.level) == client.player) {
			instance.totemPopPending = true;
		}
	}

	@Override
	public void onEnable() {
		this.clearEatingState();
		this.throwCooldown = 0;
		this.combatMemoryTicks = 0;
		this.gappleCooldown = 0;
		this.healthGappleGuardTicks = 0;
		this.totemPopPending = false;
		this.trackedPlayer = null;
		InventoryManager.setScreenHoldPolicy(OWNER, screen -> !this.pausesForScreen(screen));
	}

	@Override
	public void onDisable() {
		Minecraft client = Minecraft.getInstance();
		InventoryManager.cancelTask(OWNER);
		this.abortEating(client, client.player);
		this.throwCooldown = 0;
		this.combatMemoryTicks = 0;
		this.gappleCooldown = 0;
		this.healthGappleGuardTicks = 0;
		this.totemPopPending = false;
		this.trackedPlayer = null;
		InventoryManager.onModDisabled(OWNER);
		RotationLock.release(OWNER);
	}

	@Override
	protected void onSettingChanged(Setting<?> setting) {
		if (setting == this.enableAutoGapple && !this.enableAutoGapple.get()) {
			Minecraft client = Minecraft.getInstance();
			this.abortEating(client, client.player);
		}

		if (setting == this.enableAutoPot && !this.enableAutoPot.get()) {
			Minecraft client = Minecraft.getInstance();
			InventoryManager.cancelTask(OWNER);

			if (!this.eatingCycle) {
				InventoryManager.releaseHotbar(OWNER);
			}
		}
	}

	@Override
	public void onTick(Minecraft client) {
		if (this.throwCooldown > 0) {
			this.throwCooldown--;
		}

		if (this.combatMemoryTicks > 0) {
			this.combatMemoryTicks--;
		}

		if (this.gappleCooldown > 0) {
			this.gappleCooldown--;
		}

		if (this.healthGappleGuardTicks > 0) {
			this.healthGappleGuardTicks--;
		}

		LocalPlayer player = client.player;

		if (player == null || client.level == null || client.gameMode == null || client.options == null) {
			this.abortEating(client, null);
			InventoryManager.cancelTask(OWNER);
			InventoryManager.releaseHotbar(OWNER);
			this.throwCooldown = 0;
			this.combatMemoryTicks = 0;
			this.gappleCooldown = 0;
			this.healthGappleGuardTicks = 0;
			this.totemPopPending = false;
			this.trackedPlayer = null;
			return;
		}

		if (this.trackedPlayer != player) {
			if (this.trackedPlayer != null) {
				this.abortEating(client, this.trackedPlayer);
			}

			this.clearEatingState();
			this.throwCooldown = 0;
			this.combatMemoryTicks = 0;
			this.gappleCooldown = 0;
			this.healthGappleGuardTicks = 0;
			this.totemPopPending = false;
			this.trackedPlayer = player;
		}

		if (this.healthGappleGuardTicks > 0 && (!player.hasEffect(MobEffects.REGENERATION)
				|| player.getHealth() >= this.gappleMinHealth.get())) {
			this.healthGappleGuardTicks = 0;
		}

		if (isInCombat(player)) {
			this.combatMemoryTicks = COMBAT_MEMORY_TICKS;
		}

		boolean totemPopped = this.totemPopPending;
		this.totemPopPending = false;

		if (totemPopped && this.eatingCycle) {
			this.abortEating(client, player);
			return;
		}

		if (client.getOverlay() != null || player.isDeadOrDying() || !player.isAlive() || player.isSpectator()) {
			InventoryManager.cancelTask(OWNER);
			this.abortEating(client, player);
			return;
		}

		if (client.screen != null) {
			if (this.pausesForScreen(client.screen)) {
				InventoryManager.cancelTask(OWNER);
				this.abortEating(client, player);
			}

			// With the pause switch for this screen off, the eating cycle and
			// hotbar ownership stay frozen until the screen closes.
			return;
		}

		if (!this.enableAutoGapple.get() && this.eatingCycle) {
			this.abortEating(client, player);
			return;
		}

		if (ElytraMacingMod.isOrchestrating()) {
			InventoryManager.cancelTask(OWNER);
			this.abortEating(client, player);
			InventoryManager.releaseHotbar(OWNER);
			return;
		}

		if (this.eatingCycle) {
			this.tickEating(client, player);
			return;
		}

		if (!this.enableAutoGapple.get() && !this.enableAutoPot.get()) {
			this.releaseIdleHotbar();
			return;
		}

		// Never interrupt the player's own item use, such as eating or blocking.
		if (player.isUsingItem()) {
			return;
		}

		if (InventoryManager.hasActiveTaskFor(OWNER)) {
			// Our own inventory pull is still moving an apple or potion to the hotbar.
			return;
		}

		if (!InventoryManager.isTaskReady(OWNER, InventoryManager.PRIORITY_AUTO_POT)) {
			InventoryManager.releaseHotbar(OWNER);
			return;
		}

		PotionKind potionKind = this.enableAutoPot.get() ? this.findTriggeredPotion(player) : null;
		boolean gappleNeeded = this.enableAutoGapple.get() && this.gappleCooldown <= 0 && this.needsGapple(player);
		GappleTarget gappleTarget = gappleNeeded ? this.chooseGapple(player) : null;
		boolean potionAvailable = potionKind != null;
		boolean gappleAvailable = gappleTarget != null;

		if (!potionAvailable && !gappleAvailable) {
			this.releaseIdleHotbar();
			return;
		}

		boolean potFirst = PRIORITY_POT_FIRST.equals(this.criticalPriority.get());

		if (potionAvailable && (potFirst || !gappleAvailable)) {
			this.tryThrowPotion(client, player, potionKind);
			return;
		}

		if (gappleAvailable) {
			this.tryStartGapple(client, player, gappleTarget);
			return;
		}

		if (potionAvailable) {
			this.tryThrowPotion(client, player, potionKind);
			return;
		}

		this.releaseIdleHotbar();
	}

	private void releaseIdleHotbar() {
		InventoryManager.cancelTask(OWNER);
		InventoryManager.releaseHotbar(OWNER);
	}

	// ----- AutoGapple -----

	private boolean needsGapple(LocalPlayer player) {
		boolean healthNeed = this.eatOnLowHealth.get() && this.healthGappleGuardTicks <= 0
				&& player.getHealth() < this.gappleMinHealth.get();
		boolean hungerNeed = this.eatOnLowHunger.get()
				&& player.getFoodData().getFoodLevel() < this.gappleMinHunger.get();
		return healthNeed || hungerNeed;
	}

	private GappleTarget chooseGapple(LocalPlayer player) {
		boolean enchantedAllowed = this.allowEnchanted.get()
				&& player.getHealth() <= this.enchantedHealthThreshold.get();

		if (enchantedAllowed) {
			GappleTarget enchanted = this.findGappleTarget(player, Items.ENCHANTED_GOLDEN_APPLE);

			if (enchanted != null) {
				return enchanted;
			}
		}

		return this.findGappleTarget(player, Items.GOLDEN_APPLE);
	}

	private GappleTarget findGappleTarget(LocalPlayer player, Item item) {
		if (this.allowOffhandGapple.get() && player.getOffhandItem().is(item)) {
			return GappleTarget.offhand(item);
		}

		int selected = player.getInventory().getSelectedSlot();

		if (this.isHotbarAppleSlot(player, selected, item)) {
			return GappleTarget.hotbar(selected, item);
		}

		for (int slot = 0; slot < HOTBAR_SLOTS; slot++) {
			if (slot != selected && this.isHotbarAppleSlot(player, slot, item)) {
				return GappleTarget.hotbar(slot, item);
			}
		}

		if (!this.autoPull.get() || !(player.containerMenu instanceof InventoryMenu menu)) {
			return null;
		}

		int sourceSlot = -1;

		for (int slot = MAIN_INVENTORY_START; slot <= MAIN_INVENTORY_END; slot++) {
			if (InventoryManager.isSlotLockedByOther(OWNER, slot)) {
				continue;
			}

			ItemStack stack = menu.getSlot(slot).getItem();

			if (!stack.isEmpty() && stack.is(item)) {
				sourceSlot = slot;
				break;
			}
		}

		if (sourceSlot < 0) {
			return null;
		}

		int destSlot = this.findEmptyHotbarSlot(player);

		if (destSlot < 0) {
			return null;
		}

		return GappleTarget.pull(sourceSlot, destSlot, item);
	}

	private boolean isHotbarAppleSlot(LocalPlayer player, int slot, Item item) {
		if (InventoryManager.isSlotLockedByOther(OWNER, HOTBAR_MENU_SLOT_START + slot)) {
			return false;
		}

		ItemStack stack = player.getInventory().getItem(slot);
		return !stack.isEmpty() && stack.is(item);
	}

	private void tryStartGapple(Minecraft client, LocalPlayer player, GappleTarget target) {
		if (target == null) {
			return;
		}

		if (player.isUsingItem() || client.options.keyUse.isDown()) {
			return;
		}

		if (this.manualAttackOverride.get() && client.options.keyAttack.isDown()) {
			return;
		}

		if (InventoryManager.hasActiveTaskFor(OWNER)
				|| !InventoryManager.isTaskReady(OWNER, InventoryManager.PRIORITY_AUTO_POT)) {
			return;
		}

		if (target.isPull()) {
			this.tryPullGapple(player, target);
			return;
		}

		if (target.offhand()) {
			this.startOffhandGapple(client, player, target.item());
			return;
		}

		this.startHotbarGapple(client, player, target.hotbarSlot(), target.item());
	}

	private void startHotbarGapple(Minecraft client, LocalPlayer player, int slot, Item item) {
		if (!InventoryManager.selectHotbar(OWNER, InventoryManager.PRIORITY_AUTO_POT, slot,
				this.restorePreviousSlot.get())) {
			return;
		}

		if (!InventoryManager.ownsHotbar(OWNER) || player.getInventory().getSelectedSlot() != slot) {
			InventoryManager.releaseHotbar(OWNER);
			return;
		}

		ItemStack stack = player.getMainHandItem();

		if (!stack.is(item)) {
			InventoryManager.releaseHotbar(OWNER);
			return;
		}

		int startCount = stack.getCount();
		InteractionResult result = client.gameMode.useItem(player, InteractionHand.MAIN_HAND);

		if (!result.consumesAction() || !player.isUsingItem()
				|| player.getUsedItemHand() != InteractionHand.MAIN_HAND) {
			InventoryManager.releaseHotbar(OWNER);
			return;
		}

		this.beginEatingCycle(client, InteractionHand.MAIN_HAND, slot, item, startCount);
	}

	private void startOffhandGapple(Minecraft client, LocalPlayer player, Item item) {
		ItemStack stack = player.getOffhandItem();

		if (!stack.is(item)) {
			return;
		}

		int startCount = stack.getCount();
		InteractionResult result = client.gameMode.useItem(player, InteractionHand.OFF_HAND);

		if (!result.consumesAction() || !player.isUsingItem()
				|| player.getUsedItemHand() != InteractionHand.OFF_HAND) {
			return;
		}

		this.beginEatingCycle(client, InteractionHand.OFF_HAND, -1, item, startCount);
	}

	private void beginEatingCycle(Minecraft client, InteractionHand hand, int slot, Item item, int startCount) {
		// Hold Minecraft's own use key while the apple is being consumed. Vanilla
		// would otherwise release the use action on the next tick.
		if (!client.options.keyUse.isDown()) {
			client.options.keyUse.setDown(true);
		}

		this.syntheticUseDown = true;
		this.eatingCycle = true;
		this.eatingHand = hand;
		this.eatingHotbarSlot = slot;
		this.eatingItem = item;
		this.eatingStartCount = startCount;
	}

	private void tryPullGapple(LocalPlayer player, GappleTarget target) {
		if (!(player.containerMenu instanceof InventoryMenu)) {
			return;
		}

		if (!InventoryManager.selectHotbar(OWNER, InventoryManager.PRIORITY_AUTO_POT, target.destSlot(),
				this.restorePreviousSlot.get())) {
			return;
		}

		if (!InventoryManager.ownsHotbar(OWNER)
				|| player.getInventory().getSelectedSlot() != target.destSlot()) {
			InventoryManager.releaseHotbar(OWNER);
			return;
		}

		if (!InventoryManager.requestSwap(OWNER, InventoryManager.PRIORITY_AUTO_POT, target.sourceSlot(),
				HOTBAR_MENU_SLOT_START + target.destSlot(), target.item())) {
			InventoryManager.releaseHotbar(OWNER);
		}
	}

	private void tickEating(Minecraft client, LocalPlayer player) {
		if (this.manualAttackOverride.get() && client.options.keyAttack.isDown()) {
			this.abortEating(client, player);
			return;
		}

		if (player.isUsingItem()) {
			InteractionHand usedHand = player.getUsedItemHand();
			boolean valid;

			if (this.eatingHand == InteractionHand.OFF_HAND) {
				valid = usedHand == InteractionHand.OFF_HAND && player.getOffhandItem().is(this.eatingItem);
			} else {
				valid = usedHand == InteractionHand.MAIN_HAND && InventoryManager.ownsHotbar(OWNER)
						&& player.getInventory().getSelectedSlot() == this.eatingHotbarSlot
						&& player.getMainHandItem().is(this.eatingItem);
			}

			if (!valid) {
				this.abortEating(client, player);
				return;
			}

			if (this.syntheticUseDown && !client.options.keyUse.isDown()) {
				client.options.keyUse.setDown(true);
			}

			return;
		}

		// The use action ended: the stack count dropped, or the last apple of
		// the stack was used up, when the apple was consumed.
		boolean consumed = this.hasConsumedApple(player);
		Item finishedItem = this.eatingItem;
		this.finishEatingCycle(client, consumed, finishedItem);
	}

	private boolean hasConsumedApple(LocalPlayer player) {
		ItemStack stack = this.eatingHand == InteractionHand.OFF_HAND ? player.getOffhandItem()
				: player.getInventory().getItem(this.eatingHotbarSlot);

		if (stack.isEmpty()) {
			// Using the last apple of a stack leaves the slot empty.
			return true;
		}

		return stack.is(this.eatingItem) && stack.getCount() < this.eatingStartCount;
	}

	private void finishEatingCycle(Minecraft client, boolean consumed, Item finishedItem) {
		this.releaseUseKey(client);
		this.clearEatingState();
		InventoryManager.releaseHotbar(OWNER);

		if (consumed) {
			this.gappleCooldown = GAPPLE_COOLDOWN_TICKS;
			this.healthGappleGuardTicks = finishedItem == Items.ENCHANTED_GOLDEN_APPLE
					? ENCHANTED_GOLDEN_APPLE_REGEN_TICKS
					: GOLDEN_APPLE_REGEN_TICKS;
		}
	}

	private void abortEating(Minecraft client, LocalPlayer player) {
		boolean ownedUse = this.syntheticUseDown;
		InteractionHand hand = this.eatingHand;
		this.releaseUseKey(client);

		if (ownedUse && client != null && client.gameMode != null && player != null
				&& player == client.player && player.isUsingItem() && player.getUsedItemHand() == hand) {
			client.gameMode.releaseUsingItem(player);
		}

		this.clearEatingState();
		InventoryManager.releaseHotbar(OWNER);
	}

	private void clearEatingState() {
		this.syntheticUseDown = false;
		this.eatingCycle = false;
		this.eatingHand = InteractionHand.MAIN_HAND;
		this.eatingHotbarSlot = -1;
		this.eatingItem = Items.GOLDEN_APPLE;
		this.eatingStartCount = 0;
	}

	private void releaseUseKey(Minecraft client) {
		if (!this.syntheticUseDown) {
			return;
		}

		if (client != null && client.options != null && client.options.keyUse.isDown()) {
			client.options.keyUse.setDown(false);
		}

		this.syntheticUseDown = false;
	}

	// ----- AutoPot -----

	private PotionKind findTriggeredPotion(LocalPlayer player) {
		for (PotionKind kind : POTION_ORDER) {
			if (!this.isPotionEnabled(kind) || !this.needsPotion(player, kind)) {
				continue;
			}

			if (this.findPotionTarget(player, kind) != null) {
				return kind;
			}
		}

		return null;
	}

	private boolean isPotionEnabled(PotionKind kind) {
		return switch (kind) {
			case HEALING -> this.enableHealingPotions.get();
			case FIRE_RESISTANCE -> this.enableFireResistancePotions.get();
			case SPEED -> this.enableSpeedPotions.get();
		};
	}

	private boolean needsPotion(LocalPlayer player, PotionKind kind) {
		return switch (kind) {
			case HEALING -> player.getHealth() < this.healPotHealthThreshold.get();
			case FIRE_RESISTANCE -> this.needsFireResistance(player);
			case SPEED -> this.needsSpeed(player);
		};
	}

	private boolean needsFireResistance(LocalPlayer player) {
		if (player.hasEffect(MobEffects.FIRE_RESISTANCE)) {
			return false;
		}

		if (player.isOnFire() || player.isInLava()) {
			return true;
		}

		if (this.onlyFireResWhenBurning.get()) {
			return false;
		}

		DamageSource source = player.getLastDamageSource();
		return player.hurtTime > 0 && source != null && source.is(DamageTypeTags.IS_FIRE);
	}

	private boolean needsSpeed(LocalPlayer player) {
		MobEffectInstance speed = player.getEffect(MobEffects.SPEED);

		if (speed != null && (speed.isInfiniteDuration() || speed.getDuration() > SPEED_EXPIRE_TICKS)) {
			return false;
		}

		return this.combatMemoryTicks > 0;
	}

	private static boolean isInCombat(LocalPlayer player) {
		if (player.hurtTime > 0) {
			return true;
		}

		int now = player.tickCount;

		if (player.getLastHurtByMob() != null
				&& now - player.getLastHurtByMobTimestamp() <= COMBAT_MEMORY_TICKS) {
			return true;
		}

		return player.getLastHurtMob() != null
				&& now - player.getLastHurtMobTimestamp() <= COMBAT_MEMORY_TICKS;
	}

	private PotionTarget findPotionTarget(LocalPlayer player, PotionKind kind) {
		int selected = player.getInventory().getSelectedSlot();

		if (this.isHotbarPotionSlot(player, selected, kind)) {
			return PotionTarget.hotbar(selected);
		}

		for (int slot = 0; slot < HOTBAR_SLOTS; slot++) {
			if (slot != selected && this.isHotbarPotionSlot(player, slot, kind)) {
				return PotionTarget.hotbar(slot);
			}
		}

		if (!this.autoPull.get() || !(player.containerMenu instanceof InventoryMenu menu)) {
			return null;
		}

		int sourceSlot = -1;

		for (int slot = MAIN_INVENTORY_START; slot <= MAIN_INVENTORY_END; slot++) {
			if (InventoryManager.isSlotLockedByOther(OWNER, slot)) {
				continue;
			}

			ItemStack stack = menu.getSlot(slot).getItem();

			if (isPotionOfKind(stack, kind)) {
				sourceSlot = slot;
				break;
			}
		}

		if (sourceSlot < 0) {
			return null;
		}

		int destSlot = this.findEmptyHotbarSlot(player);
		return destSlot < 0 ? null : PotionTarget.pull(sourceSlot, destSlot);
	}

	private boolean isHotbarPotionSlot(LocalPlayer player, int slot, PotionKind kind) {
		if (InventoryManager.isSlotLockedByOther(OWNER, HOTBAR_MENU_SLOT_START + slot)) {
			return false;
		}

		return isPotionOfKind(player.getInventory().getItem(slot), kind);
	}

	/**
	 * Reads the 1.21.11 potion components of a Splash Potion and checks whether
	 * its effects include the wanted effect. Only {@link Items#SPLASH_POTION}
	 * counts, so drinkable and lingering potions are never used.
	 */
	private static boolean isPotionOfKind(ItemStack stack, PotionKind kind) {
		if (stack.isEmpty() || !stack.is(Items.SPLASH_POTION)) {
			return false;
		}

		PotionContents contents = stack.get(DataComponents.POTION_CONTENTS);

		if (contents == null) {
			return false;
		}

		Holder<MobEffect> wanted = effectFor(kind);

		for (MobEffectInstance effect : contents.getAllEffects()) {
			if (effect.getEffect().value() == wanted.value()) {
				return true;
			}
		}

		return false;
	}

	private static Holder<MobEffect> effectFor(PotionKind kind) {
		return switch (kind) {
			case HEALING -> MobEffects.INSTANT_HEALTH;
			case FIRE_RESISTANCE -> MobEffects.FIRE_RESISTANCE;
			case SPEED -> MobEffects.SPEED;
		};
	}

	private void tryThrowPotion(Minecraft client, LocalPlayer player, PotionKind kind) {
		if (this.throwCooldown > 0 || player.isUsingItem()) {
			return;
		}

		PotionTarget target = this.findPotionTarget(player, kind);

		if (target == null) {
			return;
		}

		if (target.pull()) {
			this.tryPullPotion(player, target);
			return;
		}

		int slot = target.slot();

		if (!InventoryManager.selectHotbar(OWNER, InventoryManager.PRIORITY_AUTO_POT, slot,
				this.restorePreviousSlot.get())) {
			return;
		}

		if (!InventoryManager.ownsHotbar(OWNER) || player.getInventory().getSelectedSlot() != slot
				|| !isPotionOfKind(player.getMainHandItem(), kind)) {
			InventoryManager.releaseHotbar(OWNER);
			return;
		}

		if (!RotationLock.claim(OWNER, RotationLock.PRIORITY_AUTO_POT)) {
			InventoryManager.releaseHotbar(OWNER);
			return;
		}

		float originalPitch = player.getXRot();
		boolean restorePitch = this.restoreOriginalPitch.get();
		player.setXRot(this.throwPitchValue());
		InteractionResult result = InteractionResult.PASS;

		try {
			result = client.gameMode.useItem(player, InteractionHand.MAIN_HAND);

			if (result.consumesAction()) {
				client.gameRenderer.itemInHandRenderer.itemUsed(InteractionHand.MAIN_HAND);
				player.swing(InteractionHand.MAIN_HAND);
			}
		} finally {
			if (restorePitch) {
				player.setXRot(originalPitch);

				// UseItem carries the throw pitch to the server. Send the restored
				// pitch back so the server-side player does not stay looking down
				// until the next movement packet.
				if (player.connection != null) {
					player.connection.send(new ServerboundMovePlayerPacket.Rot(player.getYRot(), originalPitch,
							player.onGround(), player.horizontalCollision));
				}
			}

			RotationLock.release(OWNER);
			InventoryManager.releaseHotbar(OWNER);
		}

		int cooldown = this.throwCooldownTicks();
		this.throwCooldown = result.consumesAction() ? cooldown : Math.max(2, cooldown);
	}

	private void tryPullPotion(LocalPlayer player, PotionTarget target) {
		if (!(player.containerMenu instanceof InventoryMenu)) {
			return;
		}

		if (!InventoryManager.selectHotbar(OWNER, InventoryManager.PRIORITY_AUTO_POT, target.destSlot(),
				this.restorePreviousSlot.get())) {
			return;
		}

		if (!InventoryManager.ownsHotbar(OWNER) || player.getInventory().getSelectedSlot() != target.destSlot()) {
			InventoryManager.releaseHotbar(OWNER);
			return;
		}

		if (!InventoryManager.requestSwap(OWNER, InventoryManager.PRIORITY_AUTO_POT, target.sourceSlot(),
				HOTBAR_MENU_SLOT_START + target.destSlot(), Items.SPLASH_POTION)) {
			InventoryManager.releaseHotbar(OWNER);
		}
	}

	private float throwPitchValue() {
		return (float) Math.clamp(this.throwPitch.get(), 0.0, 90.0);
	}

	private int throwCooldownTicks() {
		return Math.max(2, (int) Math.round(this.throwCooldownSetting.get()));
	}

	// ----- Shared -----

	private int findEmptyHotbarSlot(LocalPlayer player) {
		int selected = player.getInventory().getSelectedSlot();

		if (this.isEmptyHotbarSlot(player, selected)) {
			return selected;
		}

		for (int slot = 0; slot < HOTBAR_SLOTS; slot++) {
			if (slot != selected && this.isEmptyHotbarSlot(player, slot)) {
				return slot;
			}
		}

		return -1;
	}

	private boolean isEmptyHotbarSlot(LocalPlayer player, int slot) {
		return player.getInventory().getItem(slot).isEmpty()
				&& !InventoryManager.isSlotLockedByOther(OWNER, HOTBAR_MENU_SLOT_START + slot);
	}

	private boolean pausesForScreen(Screen screen) {
		if (screen instanceof ChatScreen) {
			return this.pauseChat.get();
		}

		if (screen instanceof AbstractContainerScreen<?>) {
			return this.pauseInventory.get();
		}

		return this.pauseMenus.get();
	}

	private enum PotionKind {
		HEALING, FIRE_RESISTANCE, SPEED
	}

	private record GappleTarget(boolean offhand, int hotbarSlot, int sourceSlot, int destSlot, Item item) {
		static GappleTarget offhand(Item item) {
			return new GappleTarget(true, -1, -1, -1, item);
		}

		static GappleTarget hotbar(int slot, Item item) {
			return new GappleTarget(false, slot, -1, -1, item);
		}

		static GappleTarget pull(int sourceSlot, int destSlot, Item item) {
			return new GappleTarget(false, -1, sourceSlot, destSlot, item);
		}

		boolean isPull() {
			return this.sourceSlot >= 0;
		}
	}

	private record PotionTarget(boolean pull, int slot, int sourceSlot, int destSlot) {
		static PotionTarget hotbar(int slot) {
			return new PotionTarget(false, slot, -1, -1);
		}

		static PotionTarget pull(int sourceSlot, int destSlot) {
			return new PotionTarget(true, -1, sourceSlot, destSlot);
		}
	}
}
