package com.example.customclient.mod.builtin;

import com.example.customclient.conflict.ConflictGroup;

import java.util.List;

import com.example.customclient.CustomClient;
import com.example.customclient.combat.AttackEvents;
import com.example.customclient.combat.CombatTargets;
import com.example.customclient.combat.UseItemEvents;
import com.example.customclient.inventory.InventoryManager;
import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.mod.ModManager;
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
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Elytra Macing: one coordinator for the whole Elytra dive into a Mace smash.
 *
 * <p>While you glide with an Elytra, move down and are inside Swap Distance of
 * a valid target or the solid ground below, and your fall distance is at least
 * Min Dive Height / Fall Distance, the module starts one dive. It yields any
 * standalone work of the Mace sub-modules, locks the hotbar through
 * {@link InventoryManager} at priority {@code PRIORITY_ELYTRA_MACING} (95) and
 * selects a Mace. The chest drop reuses the Elytra Dive Bomb helpers: with
 * Equip Chestplate on Drop the Elytra is swapped for the best chestplate, or
 * moved to an empty slot when no chestplate exists. While the drop runs the
 * state is DROPPING; once the chest slot no longer holds an Elytra it is
 * FALLING.
 *
 * <p>In the falling phase the module keeps the right Mace selected every tick:
 * with Use BreachSwap on and a target tracked, Breach Swap's own choice picks
 * between Density and Breach; otherwise any Mace is used. With Use Spear Lunge
 * on, one forward lunge from Spear Lunge runs when the target enters its
 * Trigger Range. On your attack against a valid target, Stun Slam can select
 * an axe first when the target blocks a shield and the hotbar holds an axe and
 * a Mace; that attack is the shield-break hit and Mace is selected again after
 * Sub-Action Delay ticks. Otherwise the attack is the Mace hit: the chosen Mace
 * is selected, FallHeight Spoof sends its packets before the attack packet when
 * Use FallHeight Spoof is on, and the after-attack listener records the hit.
 *
 * <p>The hit ends the dive: the hotbar is released (Restore Previous Slot
 * After Hit puts your old slot back), re-equip recovery starts when Re-equip
 * Elytra After Hit is on, a short Pearl Catch follow-up window opens when Use
 * Pearl Catch is on, and Auto Wind Charge is queued for landing when Use
 * AutoWindCharge is on. The same recovery starts when you land on the ground,
 * in water or lava or on a climbable block. During the pearl window, an Ender
 * Pearl throw starts the Pearl Catch chain through its own helpers; the
 * sub-modules run their own tick when they are enabled, otherwise the
 * coordinator advances their orchestrated state. Death, leaving the world, a
 * loading overlay, a matching pause screen or disabling the module resets the
 * sequence at once; a screen with no matching pause switch freezes it. All
 * settings are saved in the config through the normal {@link ClientMod} system.
 */
public final class ElytraMacingMod extends ClientMod {
	public static final String ID = "elytra_macing";

	public static final String TARGET_PLAYERS_ONLY = "Players Only";
	public static final String TARGET_ALL_ENTITIES = "All Entities";

	private static final String OWNER = ID;
	private static final String GROUP_GENERAL = "General";
	private static final String GROUP_SUB_BEHAVIORS = "Sub-Behaviors";
	private static final String GROUP_TIMING = "Timing & Safety";
	/** Longest wait for the re-equip swap to start or finish. */
	private static final int RE_EQUIP_TIMEOUT_TICKS = 100;
	/** Longest wait for the Elytra drop to finish after the dive starts. */
	private static final int DROP_TIMEOUT_TICKS = 100;
	/** Ticks an Ender Pearl throw counts as a follow-up to the Mace hit. */
	private static final int PEARL_FOLLOWUP_TICKS = 20;
	/** Ticks after the dive ends before a queued Auto Wind Charge gives up. */
	private static final int WIND_CHARGE_TIMEOUT_TICKS = 100;

	private final ModuleEnabledSetting enabledSetting = this.add(new ModuleEnabledSetting(
			"enabled", "Enable Elytra Macing",
			"Turn Elytra Macing on or off. The card header, the mod row and the hotkey switch the same thing.",
			this::isEnabled, this::setEnabled), GROUP_GENERAL);
	private final NumberSetting swapDistance = this.add(new NumberSetting(
			"swap_distance", "Swap Distance to Target / Ground",
			"Distance in blocks to the target or the solid ground below that starts the dive. 1 block = 1 meter "
					+ "in the world.",
			1.0, 32.0, 0.5, 8.0, " blocks"), GROUP_GENERAL);
	private final BooleanSetting equipChestplate = this.add(new BooleanSetting(
			"equip_chestplate", "Equip Chestplate on Drop",
			"When the dive drops the Elytra, swap it for the best chestplate in your inventory or hotbar. When "
					+ "off, the Elytra moves to an empty slot and the chest slot stays empty.",
			true), GROUP_GENERAL);
	private final BooleanSetting reequipElytra = this.add(new BooleanSetting(
			"reequip_elytra", "Re-equip Elytra After Hit",
			"After a Mace hit or landing, put the Elytra from your inventory back into the chest slot. When "
					+ "off, the chest slot stays as it is.",
			true), GROUP_GENERAL);
	private final NumberSetting reequipDelay = this.add(new NumberSetting(
			"reequip_delay", "Re-equip Delay",
			"Game ticks to wait after the hit or landing before the Elytra re-equip starts. 20 ticks = 1 "
					+ "second, 1 tick = 50 ms.",
			0.0, 100.0, 1.0, 5.0, " ticks"), GROUP_GENERAL);
	private final ModeSetting targetFilter = this.add(new ModeSetting(
			"target_filter", "Target Filter",
			"Which living entities count as a target for the dive and the Mace hit: Players Only (other "
					+ "players) or All Entities (players, mobs, animals and other living entities).",
			List.of(TARGET_PLAYERS_ONLY, TARGET_ALL_ENTITIES), TARGET_PLAYERS_ONLY), GROUP_GENERAL);
	private final BooleanSetting pauseInventory = this.add(new BooleanSetting(
			"pause_inventory", "Pause in Inventory",
			"Stop the dive and recovery and release the hotbar while your inventory or a container is open. "
					+ "Pause in Menus also stops the dive on this screen when it is on.",
			true), GROUP_GENERAL);
	private final BooleanSetting pauseChat = this.add(new BooleanSetting(
			"pause_in_chat", "Pause in Chat",
			"Stop the dive and recovery and release the hotbar while the chat screen is open. Pause in Menus "
					+ "also stops the dive on this screen when it is on.",
			true), GROUP_GENERAL);
	private final BooleanSetting pauseMenus = this.add(new BooleanSetting(
			"pause_in_menus", "Pause in Menus",
			"Stop the dive and recovery and release the hotbar while any menu is open, including chat and "
					+ "the inventory. Turn off to let Pause in Chat and Pause in Inventory decide alone.",
			true), GROUP_GENERAL);
	private final BooleanSetting useStunSlam = this.add(new BooleanSetting(
			"use_stun_slam", "Use Stun Slam",
			"When on, Stun Slam breaks a blocking target's shield with an axe during the dive, then the "
					+ "coordinator selects Mace again after Sub-Action Delay ticks.",
			false), GROUP_SUB_BEHAVIORS);
	private final BooleanSetting useBreachSwap = this.add(new BooleanSetting(
			"use_breach_swap", "Use BreachSwap",
			"When on, Breach Swap picks between a Density Mace and a Breach Mace during the dive based on the "
					+ "target's armor and your fall distance.",
			false), GROUP_SUB_BEHAVIORS);
	private final BooleanSetting useSpearLunge = this.add(new BooleanSetting(
			"use_spear_lunge", "Use Spear Lunge",
			"When on, Spear Lunge applies one timed forward velocity burst into the target when it enters "
					+ "Spear Lunge's Trigger Range during the dive.",
			false), GROUP_SUB_BEHAVIORS);
	private final BooleanSetting useAutoWindCharge = this.add(new BooleanSetting(
			"use_auto_wind_charge", "Use AutoWindCharge",
			"When on, Auto Wind Charge throws a Wind Charge at your feet after the dive ends and you land, "
					+ "to chain directly into another dive.",
			false), GROUP_SUB_BEHAVIORS);
	private final BooleanSetting useFallHeightSpoof = this.add(new BooleanSetting(
			"use_fall_height_spoof", "Use FallHeight Spoof",
			"When on, FallHeight Spoof sends its height packets before the coordinated Mace attack packet, "
					+ "and clears the spoofed state after the hit.",
			false), GROUP_SUB_BEHAVIORS);
	private final BooleanSetting usePearlCatch = this.add(new BooleanSetting(
			"use_pearl_catch", "Use Pearl Catch",
			"When on, an Ender Pearl thrown shortly after the Mace hit starts the Pearl Catch chain (Wind "
					+ "Charge and Mace) through Pearl Catch's own switching logic.",
			false), GROUP_SUB_BEHAVIORS);
	private final NumberSetting subActionDelay = this.add(new NumberSetting(
			"sub_action_delay", "Sub-Action Delay",
			"Game ticks to wait between two sub-actions in the dive, for example from the Stun Slam axe hit "
					+ "to the Mace selection. 20 ticks = 1 second, 1 tick = 50 ms.",
			0.0, 40.0, 1.0, 2.0, " ticks"), GROUP_TIMING);
	private final NumberSetting minDiveFallDistance = this.add(new NumberSetting(
			"min_dive_fall_distance", "Min Dive Height / Fall Distance",
			"Minimum fall distance in blocks before the dive can start. 1 block = 1 meter in the world.",
			0.0, 20.0, 0.5, 1.0, " blocks"), GROUP_TIMING);
	private final BooleanSetting restorePreviousSlot = this.add(new BooleanSetting(
			"restore_previous_slot", "Restore Previous Slot After Hit",
			"Put your previous hotbar slot back when the dive ends after the hit, landing, a pause or "
					+ "disabling. When off, the last selected item stays in your hand.",
			true), GROUP_TIMING);

	private State state = State.IDLE;
	/** Ticks left before the dive gives up waiting for the Elytra drop. */
	private int dropTimeoutTicks;
	/** Entity id of the tracked dive target, or -1. */
	private int diveTargetId = -1;
	/** Ticks left before Mace is selected again after a Stun Slam axe hit. */
	private int maceSelectDelayTicks;
	/** True after the Stun Slam axe hit in this dive. */
	private boolean shieldBreakUsed;
	/** True after the Spear Lunge burst in this dive. */
	private boolean spearLunged;
	/** True when the coordinator selected Mace for the current attack and awaits the after-attack hook. */
	private boolean maceHitPending;
	/** Ticks left before the re-equip swap starts. */
	private int reequipWaitTicks;
	/** Ticks left to start or finish the re-equip swap. */
	private int reequipTimeoutTicks;
	/** True while re-equip recovery is waiting or swapping. */
	private boolean reequipActive;
	/** True when Auto Wind Charge must start after the dive ends and the player is on the ground. */
	private boolean windChargePending;
	/** Ticks left after the dive ends before the queued Wind Charge gives up. */
	private int windChargeTimeoutTicks;
	/** Ticks left in the pearl follow-up window after a Mace hit. */
	private int pearlFollowupTicks;

	public ElytraMacingMod() {
		super(ID, "Elytra Macing",
				"Coordinates the Elytra dive, chest drop, Mace smash and optional Mace sub-behaviors in one clean sequence.",
				ModCategory.MACE);
		this.setConflictDominant(true);
		this.addConflictGroups(ConflictGroup.MACE_ORCHESTRATION, ConflictGroup.MACE_SWAP);
		this.addConflictToggle(this.useStunSlam, ConflictGroup.STUN_SLAM);
		this.addConflictToggle(this.useBreachSwap, ConflictGroup.BREACH_SWAP);
		this.addConflictToggle(this.useSpearLunge, ConflictGroup.SPEAR_LUNGE);
		this.addConflictToggle(this.useAutoWindCharge, ConflictGroup.AUTO_WIND_CHARGE);
		this.addConflictToggle(this.useFallHeightSpoof, ConflictGroup.FALL_HEIGHT_SPOOF);
		this.addConflictToggle(this.usePearlCatch, ConflictGroup.PEARL_CATCH);
		AttackEvents.register(this::onAttack);
		AttackEvents.registerAfter(this::afterAttack);
		UseItemEvents.register(this::onItemUse);
	}

	/**
	 * True while a coordinated dive is in its dropping or falling phase. The
	 * Mace sub-modules check this and yield so only one hotbar order runs.
	 */
	public static boolean isDiveActive() {
		ModManager manager = CustomClient.getModManager();
		return manager != null && manager.getMod(ID) instanceof ElytraMacingMod mod && mod.isEnabled()
				&& (mod.state == State.DROPPING || mod.state == State.FALLING);
	}

	/**
	 * True while a coordinated dive or its post-dive recovery (re-equip, queued
	 * Wind Charge, pearl follow-up window or an orchestrated chain) is running.
	 * Standalone Stun Slam, Breach Swap, Spear Lunge, FallHeight Spoof and
	 * Mace Swap yield during this time so nothing fights the coordinator for the
	 * hotbar.
	 */
	public static boolean isOrchestrating() {
		ModManager manager = CustomClient.getModManager();

		if (manager == null || !(manager.getMod(ID) instanceof ElytraMacingMod mod) || !mod.isEnabled()) {
			return false;
		}

		if (mod.state == State.DROPPING || mod.state == State.FALLING) {
			return true;
		}

		if (mod.reequipActive || mod.windChargePending || mod.pearlFollowupTicks > 0) {
			return true;
		}

		AutoWindChargeMod wind = autoWindCharge();

		if (wind != null && wind.isOrchestratedAimActive()) {
			return true;
		}

		PearlCatchMod pearl = pearlCatch();
		return pearl != null && pearl.isOrchestratedChainActive();
	}

	@Override
	public void onEnable() {
		this.state = State.IDLE;
		this.clearDiveFlags();
		this.clearRecovery();
		InventoryManager.setScreenHoldPolicy(OWNER, screen -> !this.pausesForScreen(screen));
		InventoryManager.releaseHotbar(OWNER);
	}

	@Override
	protected void onSettingChanged(Setting<?> setting) {
		if (setting == this.useAutoWindCharge && !this.useAutoWindCharge.get()) {
			this.windChargePending = false;
			this.windChargeTimeoutTicks = 0;
			AutoWindChargeMod wind = autoWindCharge();

			if (wind != null && wind.isOrchestratedAimActive()) {
				wind.yieldForOrchestration(Minecraft.getInstance().player);
			}
		} else if (setting == this.usePearlCatch && !this.usePearlCatch.get()) {
			this.pearlFollowupTicks = 0;
			PearlCatchMod pearl = pearlCatch();

			if (pearl != null) {
				pearl.cancelOrchestratedChain();
			}
		}
	}

	@Override
	public void onDisable() {
		Minecraft client = Minecraft.getInstance();
		LocalPlayer player = client == null ? null : client.player;
		boolean wasActive = this.state != State.IDLE;
		this.state = State.IDLE;
		this.clearDiveFlags();
		this.clearRecovery();
		InventoryManager.onModDisabled(OWNER);
		this.releaseOrchestratedSubmodules(player, wasActive);
	}

	@Override
	public void onTick(Minecraft client) {
		LocalPlayer player = client.player;

		if (player == null || client.level == null || client.gameMode == null || client.options == null
				|| player.isDeadOrDying() || !player.isAlive() || player.isSpectator()) {
			this.resetAll(player);
			return;
		}

		if (client.getOverlay() != null) {
			this.resetAll(player);
			return;
		}

		if (this.pausesForScreen(client)) {
			this.resetAll(player);
			return;
		}

		if (client.screen != null) {
			// No pause switch matches this screen: freeze the dive. The screen-hold policy keeps
			// our hotbar slot, while orchestrated recovery sub-modules handle their own screens.
			this.tickOrchestratedModules(client);
			return;
		}

		if (this.state == State.IDLE) {
			if (InventoryManager.ownsHotbar(OWNER)) {
				InventoryManager.releaseHotbar(OWNER);
			}

			this.tickRecovery(client, player);
			this.tryStartDive(client, player);
			return;
		}

		this.tickOrchestratedModules(client);

		switch (this.state) {
			case DROPPING -> this.tickDropping(player);
				case FALLING -> this.tickFalling(client, player);
			default -> {
			}
		}
	}

	/**
	 * Starts one coordinated dive when the player glides with an Elytra, moves
	 * down, has enough fall distance and is close to a valid target or to the
	 * ground. Standalone sub-module work is yielded before the hotbar is taken.
	 */
	private void tryStartDive(Minecraft client, LocalPlayer player) {
		if (!player.isFallFlying() || !player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA)
				|| player.onGround()) {
			return;
		}

		if (player.getDeltaMovement().y >= 0.0 || player.fallDistance < this.minDiveFallDistance.get()) {
			return;
		}

		LivingEntity target = this.findDiveTarget(client, player);
		double groundDistance = ElytraDiveBombMod.groundDistance(player);
		double targetDistance = target == null ? Double.POSITIVE_INFINITY : CombatTargets.centerDistance(player, target);

		if (Math.min(groundDistance, targetDistance) > this.swapDistance.get()) {
			return;
		}

		StunSlamMod stun = stunSlam();
		BreachSwapMod breach = breachSwap();
		int maceSlot = this.chooseMaceSlot(player, target, stun, breach);

		if (maceSlot < 0) {
			return;
		}

		ElytraDiveBombMod diveBomb = elytraDiveBomb();

		if (diveBomb == null || !InventoryManager.isTaskReady(OWNER, InventoryManager.PRIORITY_ELYTRA_MACING)) {
			return;
		}

		if (InventoryManager.hasActiveTaskFor(ElytraDiveBombMod.ID)) {
			// Elytra Dive Bomb is already swapping the chest slot; let its own dive finish.
			return;
		}

		if (stun != null) {
			stun.yieldForOrchestration();
		}

		if (breach != null) {
			breach.yieldForOrchestration();
		}

		SpearLungeMod spear = spearLunge();
		if (spear != null) {
			spear.yieldForOrchestration();
		}

		AutoWindChargeMod wind = autoWindCharge();
		if (wind != null) {
			wind.yieldForOrchestration(player);
		}

		FallHeightSpoofMod fall = fallHeightSpoof();
		if (fall != null) {
			fall.yieldForOrchestration(player);
		}

		PearlCatchMod pearl = pearlCatch();
		if (pearl != null) {
			pearl.cancelOrchestratedChain();
		}

		// Keep the Mace hotbar hold through a non-pausing screen, and re-arm the policy
		// if a reset cleared it earlier.
		InventoryManager.setScreenHoldPolicy(OWNER, screen -> !this.pausesForScreen(screen));

		if (!InventoryManager.selectHotbar(OWNER, InventoryManager.PRIORITY_ELYTRA_MACING, maceSlot,
				this.restorePreviousSlot.get())) {
			return;
		}

		if (!diveBomb.orchestratedDropElytra(player, this.equipChestplate.get(), OWNER,
				InventoryManager.PRIORITY_ELYTRA_MACING)) {
			InventoryManager.releaseHotbar(OWNER);
			return;
		}

		this.state = State.DROPPING;
		this.dropTimeoutTicks = DROP_TIMEOUT_TICKS;
		this.diveTargetId = target == null ? -1 : target.getId();
		this.maceSelectDelayTicks = 0;
		this.shieldBreakUsed = false;
		this.spearLunged = false;
		this.maceHitPending = false;
		this.clearRecovery();
	}

	/** Waits for the chest change to take the Elytra off, keeping the hotbar hold honest. */
	private void tickDropping(LocalPlayer player) {
		if (InventoryManager.hasActiveTaskFor(OWNER)) {
			// Let a started drop task finish its clicks before the falling phase or an abort touches the chest slot.
			return;
		}

		if (!player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA)) {
			this.state = State.FALLING;
			this.maceSelectDelayTicks = 0;
			return;
		}

		if (player.onGround() || !player.isFallFlying()) {
			// The glide ended before the drop finished.
			this.abortDive(player);
			return;
		}

		if (!this.checkHotbar()) {
			this.abortDive(player);
			return;
		}

		if (this.dropTimeoutTicks > 0) {
			this.dropTimeoutTicks--;

			if (this.dropTimeoutTicks <= 0) {
				this.abortDive(player);
				return;
			}
		}

		ElytraDiveBombMod diveBomb = elytraDiveBomb();

		if (diveBomb != null && InventoryManager.isTaskReady(OWNER, InventoryManager.PRIORITY_ELYTRA_MACING)) {
			diveBomb.orchestratedDropElytra(player, this.equipChestplate.get(), OWNER,
					InventoryManager.PRIORITY_ELYTRA_MACING);
		}
	}

	/**
	 * Runs the falling phase: landing ends the dive, and while airborne the
	 * module keeps the right Mace ready and runs one Spear Lunge burst.
	 */
	private void tickFalling(Minecraft client, LocalPlayer player) {
		if (player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA)) {
			// The player put the Elytra back by hand while the dive was falling.
			this.finishDive(player, false);
			return;
		}

		if (isLanded(player)) {
			this.finishDive(player, false);
			// Count the landing tick like the hit tick, so Re-equip Delay starts after the same number of ticks.
			this.tickReequip(player);
			return;
		}

		if (!this.checkHotbar()) {
			this.abortDive(player);
			return;
		}

		if (this.maceSelectDelayTicks > 0) {
			this.maceSelectDelayTicks--;

			if (this.maceSelectDelayTicks > 0) {
				return;
			}
		}

		StunSlamMod stun = stunSlam();
		BreachSwapMod breach = breachSwap();
		LivingEntity target = this.trackedTarget(client, player);
		int maceSlot = this.chooseMaceSlot(player, target, stun, breach);

		if (maceSlot < 0) {
			// The Mace left the hotbar: stop the coordinated sequence cleanly.
			this.abortDive(player);
			return;
		}

		if (player.getInventory().getSelectedSlot() != maceSlot || !player.getMainHandItem().is(Items.MACE)) {
			if (!InventoryManager.selectHotbar(OWNER, InventoryManager.PRIORITY_ELYTRA_MACING, maceSlot,
					this.restorePreviousSlot.get())) {
				return;
			}
		}

		SpearLungeMod spear = spearLunge();

		if (this.useSpearLunge.get() && !this.spearLunged && spear != null && target != null
				&& player.getMainHandItem().is(Items.MACE)
				&& CombatTargets.centerDistance(player, target) <= spear.orchestratedRange()
				&& spear.orchestratedLunge(player, target)) {
			this.spearLunged = true;
		}
	}

	/**
	 * Called by {@link AttackEvents} before the carried-item and attack packets
	 * go out. Selects the axe for a Stun Slam shield break, or selects the right
	 * Mace, runs FallHeight Spoof and marks the hit for the after-attack hook.
	 */
	private void onAttack(Player attacker, Entity target) {
		if (!(attacker instanceof LocalPlayer player) || this.state != State.FALLING) {
			return;
		}

		Minecraft client = Minecraft.getInstance();

		if (client.player != player || client.screen != null || client.getOverlay() != null
				|| player.isDeadOrDying() || !player.isAlive() || player.isSpectator()) {
			return;
		}

		if (!(target instanceof LivingEntity living) || !CombatTargets.isValidTarget(player, living)
				|| !this.passesTargetFilter(living)) {
			return;
		}

		this.maceHitPending = false;

		if (this.maceSelectDelayTicks > 0) {
			// The axe shield-break hit is done; Mace is not ready yet.
			return;
		}

		StunSlamMod stun = stunSlam();

		if (this.useStunSlam.get() && !this.shieldBreakUsed && stun != null
				&& stun.canOrchestrateShieldBreak(player, living)) {
			int axeSlot = stun.orchestratedAxeSlot(player);

			if (axeSlot >= 0 && InventoryManager.selectHotbar(OWNER, InventoryManager.PRIORITY_ELYTRA_MACING, axeSlot,
					this.restorePreviousSlot.get())) {
				this.shieldBreakUsed = true;
				// One extra tick: the falling tick runs in the same client tick and counts down once.
				this.maceSelectDelayTicks = this.subActionDelayTicks() + 1;
				this.diveTargetId = living.getId();
				return;
			}
		}

		int maceSlot = this.chooseMaceSlot(player, living, stun, breachSwap());

		if (maceSlot < 0) {
			return;
		}

		if (player.getInventory().getSelectedSlot() != maceSlot || !player.getMainHandItem().is(Items.MACE)) {
			if (!InventoryManager.selectHotbar(OWNER, InventoryManager.PRIORITY_ELYTRA_MACING, maceSlot,
					this.restorePreviousSlot.get())) {
				return;
			}
		}

		if (!player.getMainHandItem().is(Items.MACE)) {
			return;
		}

		this.diveTargetId = living.getId();

		FallHeightSpoofMod fall = fallHeightSpoof();

		if (this.useFallHeightSpoof.get() && fall != null) {
			fall.orchestratedAttack(player);
		}

		this.maceHitPending = true;
	}

	/**
	 * Called by {@link AttackEvents} at the end of the attack call, after the
	 * attack packet has gone out. A marked Mace hit ends the dive and starts
	 * the recovery steps.
	 */
	private void afterAttack(Player attacker, Entity target) {
		if (!(attacker instanceof LocalPlayer player) || !this.maceHitPending) {
			return;
		}

		this.maceHitPending = false;

		if (this.state != State.FALLING || Minecraft.getInstance().player != player) {
			return;
		}

		if (target instanceof LivingEntity living) {
			this.diveTargetId = living.getId();
		}

		this.finishDive(player, true);
	}

	/**
	 * During the short window after a Mace hit, an Ender Pearl throw starts the
	 * Pearl Catch chain when Pearl Catch itself is off.
	 */
	private void onItemUse(Player player, InteractionHand hand, ItemStack stack) {
		if (!(player instanceof LocalPlayer local) || !this.usePearlCatch.get() || this.pearlFollowupTicks <= 0
				|| stack == null || stack.isEmpty() || !stack.is(Items.ENDER_PEARL)) {
			return;
		}

		Minecraft client = Minecraft.getInstance();

		if (client.player != local || client.screen != null || client.getOverlay() != null
				|| isDiveActive()) {
			return;
		}

		PearlCatchMod pearl = pearlCatch();

		if (pearl == null || pearl.isEnabled()) {
			return;
		}

		if (pearl.startOrchestratedChain(client, local, stack)) {
			this.pearlFollowupTicks = 0;
		}
	}

	/** Runs post-dive recovery while no dive is active: re-equip, Wind Charge and orchestrated sub-modules. */
	private void tickRecovery(Minecraft client, LocalPlayer player) {
		if (this.pearlFollowupTicks > 0) {
			this.pearlFollowupTicks--;
		}

		this.tickOrchestratedModules(client);
		this.tickReequip(player);
		this.tickWindCharge(client, player);
	}

	/** Advances orchestrated sub-module state when the sub-module is disabled and its own onTick does not run. */
	private void tickOrchestratedModules(Minecraft client) {
		AutoWindChargeMod wind = autoWindCharge();

		if (wind != null && !wind.isEnabled()) {
			// Also counts down the Wind Charge cooldown while the module is conflict-disabled.
			wind.tickOrchestrated(client);
		}

		PearlCatchMod pearl = pearlCatch();

		if (pearl != null && !pearl.isEnabled() && pearl.isOrchestratedChainActive()) {
			pearl.tickOrchestrated(client);
		}

		SpearLungeMod spear = spearLunge();

		if (spear != null && !spear.isEnabled()) {
			// Keep the lunge cooldown moving while the module is conflict-disabled.
			spear.tickOrchestratedCooldown();
		}
	}

	/** Counts down Re-equip Delay, then asks Elytra Dive Bomb for the chest-slot swap back. */
	private void tickReequip(LocalPlayer player) {
		if (!this.reequipActive) {
			return;
		}

		if (player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA)) {
			if (InventoryManager.hasActiveTaskFor(OWNER)) {
				// The swap has already put the Elytra on; let the last click finish first.
				return;
			}

			this.reequipActive = false;
			this.reequipWaitTicks = 0;
			this.reequipTimeoutTicks = 0;
			return;
		}

		if (!this.reequipElytra.get()) {
			this.reequipActive = false;
			return;
		}

		if (this.reequipWaitTicks > 0) {
			this.reequipWaitTicks--;
			return;
		}

		if (InventoryManager.hasActiveTaskFor(OWNER)) {
			return;
		}

		if (this.reequipTimeoutTicks > 0) {
			this.reequipTimeoutTicks--;

			if (this.reequipTimeoutTicks <= 0) {
				this.reequipActive = false;
				return;
			}
		}

		ElytraDiveBombMod diveBomb = elytraDiveBomb();

		if (diveBomb == null || !diveBomb.orchestratedHasElytraInInventory(player)) {
			this.reequipActive = false;
			return;
		}

		if (diveBomb.orchestratedReequipElytra(player, OWNER, InventoryManager.PRIORITY_ELYTRA_MACING)) {
			this.reequipTimeoutTicks = RE_EQUIP_TIMEOUT_TICKS;
		}
	}

	/** Starts the queued Auto Wind Charge once the player is on the ground after the dive. */
	private void tickWindCharge(Minecraft client, LocalPlayer player) {
		if (!this.windChargePending) {
			return;
		}

		AutoWindChargeMod wind = autoWindCharge();

		if (wind == null || !this.useAutoWindCharge.get()) {
			this.windChargePending = false;
			return;
		}

		if (!player.onGround() || player.isFallFlying() || wind.isOrchestratedAimActive()) {
			return;
		}

		// The timeout only runs on the ground, so a long post-hit fall does not expire the queued throw.
		if (this.windChargeTimeoutTicks > 0) {
			this.windChargeTimeoutTicks--;

			if (this.windChargeTimeoutTicks <= 0) {
				this.windChargePending = false;
				return;
			}
		}

		if (wind.startOrchestratedThrow(client, player)) {
			this.windChargePending = false;
		}
	}

	/** Ends the dive after a hit or landing, releases the hotbar and starts recovery. */
	private void finishDive(LocalPlayer player, boolean maceHit) {
		this.state = State.IDLE;
		this.clearDiveFlags();
		InventoryManager.releaseHotbar(OWNER);

		if (maceHit && this.usePearlCatch.get()) {
			// One extra tick: the idle tick runs in the same client tick and counts down once.
			this.pearlFollowupTicks = PEARL_FOLLOWUP_TICKS + 1;
		}

		if (this.useAutoWindCharge.get()) {
			this.windChargePending = true;
			this.windChargeTimeoutTicks = WIND_CHARGE_TIMEOUT_TICKS;
		}

		if (player != null && this.reequipElytra.get()
				&& !player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA)) {
			this.reequipActive = true;
			this.reequipWaitTicks = this.reequipDelayTicks();
			this.reequipTimeoutTicks = RE_EQUIP_TIMEOUT_TICKS;
		}
	}

	/**
	 * Stops the active dive. If the chest slot already lost its Elytra, the
	 * normal re-equip recovery starts so the player is not left in the chestplate.
	 */
	private void abortDive(LocalPlayer player) {
		boolean recoverChest = player != null && this.reequipElytra.get()
				&& !player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA);
		this.state = State.IDLE;
		this.clearDiveFlags();
		this.clearRecovery();
		InventoryManager.cancelTask(OWNER);
		InventoryManager.releaseHotbar(OWNER);

		if (recoverChest) {
			this.reequipActive = true;
			this.reequipWaitTicks = this.reequipDelayTicks();
			this.reequipTimeoutTicks = RE_EQUIP_TIMEOUT_TICKS;
		}
	}

	/** Stops everything at once: death, a loading overlay, a pause screen or a world change. */
	private void resetAll(LocalPlayer player) {
		boolean wasActive = this.state != State.IDLE;
		this.state = State.IDLE;
		this.clearDiveFlags();
		this.clearRecovery();
		InventoryManager.onModDisabled(OWNER);
		this.releaseOrchestratedSubmodules(player, wasActive);
	}

	/**
	 * Releases orchestrated sub-module state. Orchestrated Wind Charge aim and
	 * Pearl Catch chains run also in the idle recovery phase, so they are
	 * always yielded. The dive-only sub-modules are yielded when a dive was
	 * active, and FallHeight Spoof is always yielded to clear an orchestrated spoof.
	 */
	private void releaseOrchestratedSubmodules(LocalPlayer player, boolean diveWasActive) {
		AutoWindChargeMod wind = autoWindCharge();

		if (wind != null && wind.isOrchestratedAimActive()) {
			wind.yieldForOrchestration(player);
		}

		PearlCatchMod pearl = pearlCatch();

		if (pearl != null) {
			pearl.cancelOrchestratedChain();
		}

		if (diveWasActive) {
			StunSlamMod stun = stunSlam();

			if (stun != null) {
				stun.yieldForOrchestration();
			}

			BreachSwapMod breach = breachSwap();

			if (breach != null) {
				breach.yieldForOrchestration();
			}

			SpearLungeMod spear = spearLunge();

			if (spear != null) {
				spear.yieldForOrchestration();
			}
		}

		// The Mace hit can leave an orchestrated spoof active during recovery too.
		FallHeightSpoofMod fall = fallHeightSpoof();

		if (fall != null) {
			fall.yieldForOrchestration(player);
		}
	}


	/**
	 * True while the coordinator still owns the hotbar. A manual slot pick or
	 * another module taking it ends the dive cleanly without forcing the slot.
	 */
	private boolean checkHotbar() {
		return InventoryManager.ownsHotbar(OWNER);
	}

	/** Picks the Mace slot: Breach Swap's choice when enabled, otherwise any Mace from Stun Slam's finder. */
	private int chooseMaceSlot(LocalPlayer player, LivingEntity target, StunSlamMod stun, BreachSwapMod breach) {
		if (this.useBreachSwap.get() && breach != null && target != null) {
			int slot = breach.orchestratedMaceSlot(player, target);

			if (slot >= 0) {
				return slot;
			}
		}

		return stun == null ? -1 : stun.orchestratedMaceSlot(player);
	}

	/** Keeps the dive target alive between ticks, or picks a new one inside Swap Distance. */
	private LivingEntity trackedTarget(Minecraft client, LocalPlayer player) {
		if (this.diveTargetId >= 0) {
			Entity entity = player.level().getEntity(this.diveTargetId);

			if (entity instanceof LivingEntity living && CombatTargets.isValidTarget(player, living)
					&& this.passesTargetFilter(living)
					&& CombatTargets.centerDistance(player, living) <= this.swapDistance.get() + 8.0) {
				return living;
			}

			this.diveTargetId = -1;
		}

		LivingEntity found = this.findDiveTarget(client, player);

		if (found != null) {
			this.diveTargetId = found.getId();
		}

		return found;
	}

	private LivingEntity findDiveTarget(Minecraft client, LocalPlayer player) {
		return CombatTargets.findCrosshairOrFrontTarget(client, player, this.swapDistance.get(),
				this::passesTargetFilter);
	}

	private boolean passesTargetFilter(LivingEntity living) {
		return !TARGET_PLAYERS_ONLY.equals(this.targetFilter.get()) || living instanceof Player;
	}

	private static boolean isLanded(LocalPlayer player) {
		return player.onGround() || player.isInWater() || player.isInLava() || player.onClimbable();
	}

	/** True when the open screen is set to stop the dive and recovery. */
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

	private int reequipDelayTicks() {
		return (int) Math.round(this.reequipDelay.get());
	}

	private int subActionDelayTicks() {
		return (int) Math.round(this.subActionDelay.get());
	}

	private void clearDiveFlags() {
		this.dropTimeoutTicks = 0;
		this.diveTargetId = -1;
		this.maceSelectDelayTicks = 0;
		this.shieldBreakUsed = false;
		this.spearLunged = false;
		this.maceHitPending = false;
	}

	private void clearRecovery() {
		this.reequipActive = false;
		this.reequipWaitTicks = 0;
		this.reequipTimeoutTicks = 0;
		this.windChargePending = false;
		this.windChargeTimeoutTicks = 0;
		this.pearlFollowupTicks = 0;
	}

	private static StunSlamMod stunSlam() {
		ModManager manager = CustomClient.getModManager();
		return manager != null && manager.getMod(StunSlamMod.ID) instanceof StunSlamMod mod ? mod : null;
	}

	private static BreachSwapMod breachSwap() {
		ModManager manager = CustomClient.getModManager();
		return manager != null && manager.getMod(BreachSwapMod.ID) instanceof BreachSwapMod mod ? mod : null;
	}

	private static SpearLungeMod spearLunge() {
		ModManager manager = CustomClient.getModManager();
		return manager != null && manager.getMod(SpearLungeMod.ID) instanceof SpearLungeMod mod ? mod : null;
	}

	private static AutoWindChargeMod autoWindCharge() {
		ModManager manager = CustomClient.getModManager();
		return manager != null && manager.getMod(AutoWindChargeMod.ID) instanceof AutoWindChargeMod mod ? mod : null;
	}

	private static FallHeightSpoofMod fallHeightSpoof() {
		ModManager manager = CustomClient.getModManager();
		return manager != null && manager.getMod(FallHeightSpoofMod.ID) instanceof FallHeightSpoofMod mod ? mod : null;
	}

	private static PearlCatchMod pearlCatch() {
		ModManager manager = CustomClient.getModManager();
		return manager != null && manager.getMod(PearlCatchMod.ID) instanceof PearlCatchMod mod ? mod : null;
	}

	private static ElytraDiveBombMod elytraDiveBomb() {
		ModManager manager = CustomClient.getModManager();
		return manager != null && manager.getMod(ElytraDiveBombMod.ID) instanceof ElytraDiveBombMod mod ? mod : null;
	}

	private enum State {
		/** Gliding and waiting for the dive to start, or idle after the dive. */
		IDLE,
		/** Swap requested; waiting for the Elytra to leave the chest slot. */
		DROPPING,
		/** Elytra is off; waiting for the Mace hit or landing. */
		FALLING
	}
}
