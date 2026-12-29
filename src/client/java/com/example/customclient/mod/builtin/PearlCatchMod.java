package com.example.customclient.mod.builtin;

import com.example.customclient.conflict.ConflictGroup;
import com.example.customclient.conflict.RotationLock;

import java.util.List;

import com.example.customclient.combat.UseItemEvents;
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
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * Pearl Catch: after you throw an Ender Pearl, switches your hotbar slot to a
 * Wind Charge or Mace at a timed window, so the pearl teleport can chain into
 * an aerial smash attack.
 *
 * <p>The module listens to outgoing item uses through {@link UseItemEvents}.
 * An Ender Pearl throw starts a chain. After Switch Delay ticks it takes the
 * hotbar through {@link InventoryManager} and selects the first target item in
 * your hotbar. In Wind Charge then Mace mode it keeps that item for one Switch
 * Delay, selects Mace for the next Switch Delay, then ends the chain. When Auto
 * Switch Back is on, the slot you had before the chain comes back when the
 * chain ends, pauses or is disabled. With it off, the last selected item stays
 * in your hand. Missing target items are skipped, so Wind Charge then Mace uses
 * Mace alone when you have no Wind Charge. If you pick another hotbar slot by
 * hand while the chain is active, including the first Switch Delay, the module
 * stops and leaves your choice alone.
 *
 * <p>Vertical Only accepts a throw only while you look almost straight up
 * (pitch -60 degrees or closer to straight up); Any Throw accepts every throw.
 * Pitch Alignment is optional: Vertical sets your pitch straight up, and At
 * Target turns your yaw and pitch toward the player or mob under your crosshair
 * within 32 blocks if there is one, otherwise the nearest player or mob within
 * 32 blocks. Alignment runs before the throw is sent and again when a step
 * switches items.
 *
 * <p>An open inventory, chat or menu stops the chain and restores the slot when
 * its pause switch is on. If no pause switch matches the open screen, the chain
 * freezes until the screen closes. Death, leaving the world and disabling the
 * module reset the chain at once.
 */
public final class PearlCatchMod extends ClientMod {
	public static final String ID = "pearl_catch";

	public static final String TARGET_WIND_CHARGE = "Wind Charge";
	public static final String TARGET_MACE = "Mace";
	public static final String TARGET_WIND_THEN_MACE = "Wind Charge then Mace";
	public static final String TRIGGER_VERTICAL_ONLY = "Vertical Only";
	public static final String TRIGGER_ANY_THROW = "Any Throw";
	public static final String ALIGN_OFF = "Off";
	public static final String ALIGN_VERTICAL = "Vertical";
	public static final String ALIGN_TARGET = "At Target";

	private static final String OWNER = ID;
	private static final String GROUP_GENERAL = "General";
	private static final String GROUP_TRIGGER = "Trigger";
	private static final String GROUP_PAUSING = "Pausing";
	/** Highest pitch that still counts as looking almost straight up. -90 is straight up. */
	private static final float VERTICAL_MAX_PITCH = -60.0F;
	private static final double TARGET_ALIGN_RANGE = 32.0;

	private final ModuleEnabledSetting enabledSetting = this.add(new ModuleEnabledSetting(
			"enabled", "Enable Pearl Catch",
			"Turn Pearl Catch on or off. The card header, the mod row and the hotkey switch the same thing.",
			this::isEnabled, this::setEnabled), GROUP_GENERAL);
	private final ModeSetting targetItem = this.add(new ModeSetting(
			"target_item", "Target Item Mode",
			"Which hotbar item Pearl Catch selects after the Switch Delay: Wind Charge, Mace, or Wind Charge "
					+ "then Mace. Wind Charge then Mace selects Wind Charge first, then Mace after one more "
					+ "Switch Delay, and keeps Mace for one more Switch Delay. Missing items are skipped.",
			List.of(TARGET_WIND_CHARGE, TARGET_MACE, TARGET_WIND_THEN_MACE), TARGET_WIND_THEN_MACE),
			GROUP_GENERAL);
	private final NumberSetting switchDelay = this.add(new NumberSetting(
			"switch_delay", "Switch Delay",
			"Game ticks to wait after the throw and between switches. 20 ticks = 1 second, 1 tick = 50 ms.",
			0.0, 60.0, 1.0, 10.0, " ticks"), GROUP_GENERAL);
	private final BooleanSetting autoSwitchBack = this.add(new BooleanSetting(
			"auto_switch_back", "Auto Switch Back",
			"Put your previous hotbar slot back after the chain ends, pauses or is disabled. When off, the "
					+ "last selected item stays in your hand.",
			true), GROUP_GENERAL);
	private final ModeSetting triggerCondition = this.add(new ModeSetting(
			"trigger_condition", "Trigger Condition",
			"Vertical Only starts the chain only when you look almost straight up at the throw (pitch -60 "
					+ "degrees or closer to straight up). Any Throw starts it for every Ender Pearl throw.",
			List.of(TRIGGER_VERTICAL_ONLY, TRIGGER_ANY_THROW), TRIGGER_VERTICAL_ONLY), GROUP_TRIGGER);
	private final ModeSetting pitchAlignment = this.add(new ModeSetting(
			"pitch_alignment", "Pitch Alignment",
			"Optional camera alignment for the chain. Vertical sets your pitch straight up (-90 degrees). "
					+ "At Target turns your yaw and pitch toward the player or mob under your crosshair within 32 "
					+ "blocks if there is one, otherwise the nearest player or mob within 32 blocks. It runs before "
					+ "the throw packet is sent and again when a step switches items. Off leaves your view alone.",
			List.of(ALIGN_OFF, ALIGN_VERTICAL, ALIGN_TARGET), ALIGN_OFF), GROUP_TRIGGER);
	private final BooleanSetting pauseInventory = this.add(new BooleanSetting(
			"pause_inventory", "Pause in Inventory",
			"Stop the chain and restore your slot while your inventory or a container (chest, furnace and so "
					+ "on) is open. Pause in Menus also stops the chain on this screen when it is on.",
			true), GROUP_PAUSING);
	private final BooleanSetting pauseChat = this.add(new BooleanSetting(
			"pause_in_chat", "Pause in Chat",
			"Stop the chain and restore your slot while the chat screen is open. Pause in Menus also stops "
					+ "the chain on this screen when it is on.",
			true), GROUP_PAUSING);
	private final BooleanSetting pauseMenus = this.add(new BooleanSetting(
			"pause_in_menus", "Pause in Menus",
			"Stop the chain and restore your slot while any menu is open, including chat and the inventory. "
					+ "Turn off to let Pause in Chat and Pause in Inventory decide alone. A screen with no matching "
					+ "pause switch on freezes the chain until it closes.",
			true), GROUP_PAUSING);

	private List<Item> chainItems = List.of();
	private boolean active;
	/** Selected hotbar slot the chain expects while the module does not own the hotbar. */
	private int chainSlot = -1;
	/** Index of the next item to select; when it reaches the list size, the hold window is over. */
	private int stepIndex;
	/** Ticks until the next switch, or until the chain ends after the hold window. */
	private int waitTicks;
	/** True while the current chain was started by the Elytra Macing coordinator. */
	private boolean orchestratedChain;

	public PearlCatchMod() {
		super(ID, "Pearl Catch",
				"Switches to a Wind Charge or Mace after you throw an Ender Pearl to chain an aerial smash attack.",
				ModCategory.MACE);
		this.addConflictGroups(ConflictGroup.PEARL_CATCH);
		UseItemEvents.register(this::onItemUse);
	}

	@Override
	public void onEnable() {
		this.cancelChain();
		InventoryManager.setScreenHoldPolicy(OWNER, screen -> !this.pausesForScreen(screen));
	}

	@Override
	public void onDisable() {
		this.cancelChain();
		InventoryManager.onModDisabled(OWNER);
	}

	@Override
	protected void onSettingChanged(Setting<?> setting) {
		if (setting == this.autoSwitchBack && InventoryManager.ownsHotbar(OWNER)) {
			LocalPlayer player = Minecraft.getInstance().player;

			if (player != null) {
				InventoryManager.selectHotbar(OWNER, InventoryManager.PRIORITY_PEARL_CATCH,
						player.getInventory().getSelectedSlot(), this.autoSwitchBack.get());
			}
		}
	}

	/**
	 * Called by {@link UseItemEvents} at the start of every client item use,
	 * before the use packet carries the player's rotation and before the item is
	 * consumed. Only an actual Ender Pearl use that passes the trigger condition
	 * starts a chain.
	 */
	private void onItemUse(Player player, InteractionHand hand, ItemStack stack) {
		if (!(player instanceof LocalPlayer local) || !this.isEnabled() || ElytraMacingMod.isDiveActive()) {
			return;
		}

		if (this.tryStartChain(Minecraft.getInstance(), local, stack, true)) {
			this.orchestratedChain = false;
		}
	}

	@Override
	public void onTick(Minecraft client) {
		if (ElytraMacingMod.isDiveActive()) {
			this.resetChain();
			return;
		}

		LocalPlayer player = client.player;

		if (player == null || client.level == null || client.gameMode == null || client.options == null
				|| player.isDeadOrDying() || !player.isAlive() || player.isSpectator()) {
			this.resetChain();
			return;
		}

		if (client.getOverlay() != null || this.pausesForScreen(client)) {
			this.resetChain();
			return;
		}

		if (!this.active) {
			return;
		}

		if (client.screen != null) {
			// The pause switches are off for this screen: freeze the chain until it closes.
			// InventoryManager already let go of the hotbar, so accept the slot it left.
			this.chainSlot = player.getInventory().getSelectedSlot();
			return;
		}

		int selected = player.getInventory().getSelectedSlot();

		if (InventoryManager.ownsHotbar(OWNER)) {
			this.chainSlot = selected;
		} else if (InventoryManager.getHotbarOwner() == null && selected != this.chainSlot) {
			// The player picked another hotbar slot by hand while the chain was active: respect it and stop.
			this.cancelChain();
			return;
		}

		if (this.waitTicks > 0) {
			this.waitTicks--;

			if (this.waitTicks > 0) {
				return;
			}
		}

		this.advanceChain(client, player);
	}

	/**
	 * Selects the next available target item, or ends the chain after the final
	 * hold window. Missing items are skipped. A failed selection (for example,
	 * another module owns the hotbar) ends the chain without taking the slot.
	 */
	private void advanceChain(Minecraft client, LocalPlayer player) {
		while (this.stepIndex < this.chainItems.size()) {
			Item wanted = this.chainItems.get(this.stepIndex);
			int slot = this.findHotbarSlot(player, wanted);

			if (slot < 0) {
				this.stepIndex++;
				continue;
			}

			if (!InventoryManager.selectHotbar(OWNER, InventoryManager.PRIORITY_PEARL_CATCH, slot,
					this.autoSwitchBack.get())) {
				this.resetChain();
				return;
			}

			this.stepIndex++;
			this.waitTicks = this.switchDelayTicks();
			this.chainSlot = slot;
			this.applyPitchAlignment(client, player);
			return;
		}

		this.resetChain();
	}

	private boolean tryStartChain(Minecraft client, LocalPlayer player, ItemStack stack, boolean enforceTrigger) {
		if (stack == null || stack.isEmpty() || !stack.is(Items.ENDER_PEARL) || !this.canWork(client, player)) {
			return false;
		}

		if (enforceTrigger && TRIGGER_VERTICAL_ONLY.equals(this.triggerCondition.get())
				&& player.getXRot() > VERTICAL_MAX_PITCH) {
			return false;
		}

		// The use packet is built after this event, so alignment affects the throw itself.
		this.applyPitchAlignment(client, player);
		this.startChain(player);
		return true;
	}

	private void startChain(LocalPlayer player) {
		this.resetChain();
		this.active = true;
		this.stepIndex = 0;
		this.chainSlot = player.getInventory().getSelectedSlot();
		this.waitTicks = this.switchDelayTicks();
		this.chainItems = this.plannedItems();
	}

	/** Stops the chain and leaves the hotbar as it is. */
	private void cancelChain() {
		this.active = false;
		this.stepIndex = 0;
		this.chainSlot = -1;
		this.waitTicks = 0;
		this.chainItems = List.of();
		this.orchestratedChain = false;
	}

	/** Cancels a standalone chain when a coordinated dive takes over. */
	public void yieldForOrchestration() {
		this.resetChain();
	}

	/**
	 * Starts the pearl chain for the Elytra Macing coordinator after a Mace hit,
	 * without this module's own trigger condition. Works whether or not this
	 * module is enabled.
	 */
	public boolean startOrchestratedChain(Minecraft client, LocalPlayer player, ItemStack stack) {
		if (client == null || player == null) {
			return false;
		}

		InventoryManager.setScreenHoldPolicy(OWNER, screen -> !this.pausesForScreen(screen));

		if (!this.tryStartChain(client, player, stack, false)) {
			return false;
		}

		this.orchestratedChain = true;
		return true;
	}

	/** Advances an orchestrated chain when this module is disabled and its own onTick does not run. */
	public void tickOrchestrated(Minecraft client) {
		if (this.orchestratedChain && this.active) {
			this.onTick(client);
		}
	}

	/** True while an orchestrated chain is active. */
	public boolean isOrchestratedChainActive() {
		return this.orchestratedChain && this.active;
	}

	/** Cancels an orchestrated chain without touching a standalone chain. */
	public void cancelOrchestratedChain() {
		if (this.orchestratedChain) {
			this.resetChain();
		}
	}

	/** Stops the chain and releases hotbar ownership, restoring the slot when Auto Switch Back is on. */
	private void resetChain() {
		this.cancelChain();
		InventoryManager.releaseHotbar(OWNER);
	}

	private List<Item> plannedItems() {
		String mode = this.targetItem.get();

		if (TARGET_WIND_CHARGE.equals(mode)) {
			return List.of(Items.WIND_CHARGE);
		}

		if (TARGET_MACE.equals(mode)) {
			return List.of(Items.MACE);
		}

		return List.of(Items.WIND_CHARGE, Items.MACE);
	}

	private int switchDelayTicks() {
		return (int) Math.round(this.switchDelay.get());
	}

	private int findHotbarSlot(LocalPlayer player, Item item) {
		for (int slot = 0; slot < 9; slot++) {
			if (InventoryManager.isSlotLockedByOther(OWNER, 36 + slot)) {
				continue;
			}

			ItemStack stack = player.getInventory().getItem(slot);

			if (!stack.isEmpty() && stack.is(item)) {
				return slot;
			}
		}

		return -1;
	}

	private boolean canWork(Minecraft client, LocalPlayer player) {
		return client.player == player && client.level != null && client.gameMode != null && client.options != null
				&& client.screen == null && client.getOverlay() == null && !player.isDeadOrDying() && player.isAlive()
				&& !player.isSpectator();
	}

	/**
	 * True when the open screen is set to stop the chain. With the default
	 * switches, every screen stops it. When Pause in Menus is off, Pause in Chat
	 * and Pause in Inventory decide alone.
	 */
	private boolean pausesForScreen(Minecraft client) {
		return this.pausesForScreen(client.screen);
	}

	private boolean pausesForScreen(Screen screen) {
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

	private void applyPitchAlignment(Minecraft client, LocalPlayer player) {
		String alignment = this.pitchAlignment.get();

		if (ALIGN_VERTICAL.equals(alignment)) {
			if (RotationLock.claim(OWNER, RotationLock.PRIORITY_PEARL_CATCH)) {
				player.setXRot(-90.0F);
			}

			return;
		}

		if (!ALIGN_TARGET.equals(alignment)) {
			return;
		}

		LivingEntity target = this.findAlignmentTarget(client, player);

		if (target == null) {
			return;
		}

		Vec3 eye = player.getEyePosition();
		Vec3 point = target.getEyePosition();
		double dx = point.x - eye.x;
		double dy = point.y - eye.y;
		double dz = point.z - eye.z;
		double horizontal = Math.sqrt(dx * dx + dz * dz);

		if (dx * dx + dy * dy + dz * dz < 1.0E-6) {
			return;
		}

		float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
		float pitch = (float) Math.toDegrees(-Math.atan2(dy, horizontal));

		if (!RotationLock.claim(OWNER, RotationLock.PRIORITY_PEARL_CATCH)) {
			return;
		}

		player.setYRot(yaw);
		player.setXRot((float) Math.clamp(pitch, -90.0, 90.0));
	}

	private LivingEntity findAlignmentTarget(Minecraft client, LocalPlayer player) {
		if (client.level == null) {
			return null;
		}

		double range = TARGET_ALIGN_RANGE;
		double rangeSqr = range * range;

		if (client.crosshairPickEntity instanceof LivingEntity looked
				&& this.isAlignmentTarget(player, looked, rangeSqr)) {
			return looked;
		}

		LivingEntity best = null;
		double bestDistance = rangeSqr;

		for (LivingEntity entity : client.level.getEntitiesOfClass(LivingEntity.class,
				player.getBoundingBox().inflate(range),
				candidate -> this.isAlignmentTarget(player, candidate, rangeSqr))) {
			double distance = player.distanceToSqr(entity);

			if (distance <= bestDistance) {
				best = entity;
				bestDistance = distance;
			}
		}

		return best;
	}

	private boolean isAlignmentTarget(LocalPlayer player, LivingEntity entity, double rangeSqr) {
		return entity != player && entity.level() == player.level() && !entity.isRemoved() && entity.isAlive()
				&& !entity.isDeadOrDying() && !entity.isSpectator() && player.distanceToSqr(entity) <= rangeSqr;
	}
}
