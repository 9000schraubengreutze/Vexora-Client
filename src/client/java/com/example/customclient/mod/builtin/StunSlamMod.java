package com.example.customclient.mod.builtin;

import com.example.customclient.conflict.ConflictGroup;

import java.util.List;

import com.example.customclient.combat.AttackEvents;
import com.example.customclient.combat.CombatTargets;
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
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Stun Slam: breaks a blocking opponent's shield with an axe, then readies a
 * Mace for the follow-up hit.
 *
 * <p>The module watches attacks through {@link AttackEvents} and the entity
 * under your crosshair. When your crosshair points at a blocking target, it
 * readies an axe in your hotbar. When you attack a blocking target, it selects
 * the axe through {@link InventoryManager} at the start of the attack, before
 * the attack packet goes out, so that attack is the shield-disable hit. After
 * Combo Delay ticks it selects Mace for your next attack. The Mace stays in
 * your hand until your next attack goes out, or for up to 3 seconds (60 ticks)
 * if you do not attack again. When the Mace hold ends after that follow-up
 * attack, the hold time, a pause or disabling, Auto Switch Back to Previous Slot
 * puts the slot you had before the combo back. With that switch off, the last
 * selected item stays in your hand. If the target dies or leaves the level
 * before the follow-up, the combo ends early the same way. The module never
 * swings for you: your attack is the axe hit, and your next attack is the Mace
 * follow-up.
 *
 * <p>Both an axe (any item in the game's axe tag) and a Mace must be in your
 * hotbar (slots 0 to 8). If either is missing when a target blocks, the module
 * does nothing. If the Mace disappears during Combo Delay, the combo ends
 * cleanly and releases the hotbar. Target Check limits blocking targets to
 * Players Only (other players, default) or All Entities (any living entity that
 * blocks). Only While Falling starts or readies the combo only while you are in
 * the air with fall distance above zero; a combo that already started finishes
 * if you land.
 *
 * <p>If you pick a hotbar slot by hand while the module holds one, it stops and
 * leaves your choice alone, and it does not ready the axe again for the same
 * target while you keep looking at it. An open inventory, chat or menu stops
 * the combo and restores the slot when its pause switch is on. If no pause
 * switch matches the open screen, the combo freezes until the screen closes.
 * Death, leaving the world and disabling the module reset the combo at once.
 */
public final class StunSlamMod extends ClientMod {
	public static final String ID = "stun_slam";

	public static final String TARGET_PLAYERS_ONLY = "Players Only";
	public static final String TARGET_ALL_ENTITIES = "All Entities";

	private static final String OWNER = ID;
	private static final String GROUP_GENERAL = "General";
	private static final String GROUP_TARGET = "Target";
	private static final String GROUP_PAUSING = "Pausing";
	/** Longest time Mace stays in hand waiting for the follow-up attack. */
	private static final int MACE_HOLD_TICKS = 60;

	private final ModuleEnabledSetting enabledSetting = this.add(new ModuleEnabledSetting(
			"enabled", "Enable Stun Slam",
			"Turn Stun Slam on or off. The card header, the mod row and the hotkey switch the same thing.",
			this::isEnabled, this::setEnabled), GROUP_GENERAL);
	private final NumberSetting comboDelay = this.add(new NumberSetting(
			"combo_delay", "Combo Delay",
			"Game ticks from the axe shield-disable hit to the Mace switch. 2 makes the Mace ready two ticks "
					+ "after the hit tick; 1 or 0 makes it ready on the next tick. 20 ticks = 1 second, "
					+ "1 tick = 50 ms.",
			0.0, 40.0, 1.0, 2.0, " ticks"), GROUP_GENERAL);
	private final BooleanSetting onlyWhileFalling = this.add(new BooleanSetting(
			"only_while_falling", "Only While Falling",
			"Ready the axe and start the combo only while you are falling: in the air with fall distance above "
					+ "zero. A combo that already started finishes if you land.",
			false), GROUP_GENERAL);
	private final BooleanSetting autoSwitchBack = this.add(new BooleanSetting(
			"auto_switch_back", "Auto Switch Back to Previous Slot",
			"Put your previous hotbar slot back after your Mace follow-up attack, when the 3-second Mace hold "
					+ "time ends, or when the combo pauses or is disabled. When off, the last selected item stays in "
					+ "your hand.",
			true), GROUP_GENERAL);
	private final ModeSetting targetCheck = this.add(new ModeSetting(
			"target_check", "Target Check",
			"Which blocking entities can trigger the combo: Players Only (other players) or All Entities "
					+ "(players and any other living entity that blocks).",
			List.of(TARGET_PLAYERS_ONLY, TARGET_ALL_ENTITIES), TARGET_PLAYERS_ONLY), GROUP_TARGET);
	private final BooleanSetting pauseInventory = this.add(new BooleanSetting(
			"pause_inventory", "Pause in Inventory",
			"Stop the combo and restore your slot while your inventory or a container (chest, furnace and so "
					+ "on) is open. Pause in Menus also stops the combo on this screen when it is on.",
			true), GROUP_PAUSING);
	private final BooleanSetting pauseChat = this.add(new BooleanSetting(
			"pause_in_chat", "Pause in Chat",
			"Stop the combo and restore your slot while the chat screen is open. Pause in Menus also stops "
					+ "the combo on this screen when it is on.",
			true), GROUP_PAUSING);
	private final BooleanSetting pauseMenus = this.add(new BooleanSetting(
			"pause_in_menus", "Pause in Menus",
			"Stop the combo and restore your slot while any menu is open, including chat and the inventory. "
					+ "Turn off to let Pause in Chat and Pause in Inventory decide alone. A screen with no matching "
					+ "pause switch on freezes the combo until it closes.",
			true), GROUP_PAUSING);

	private State state = State.IDLE;
	/** Ticks until the axe-to-Mace switch, or ticks left in the Mace hold window. */
	private int waitTicks;
	/** Selected hotbar slot the combo expects while the module does not own the hotbar. */
	private int chainSlot = -1;
	/** Entity id of the target that started or armed the combo. */
	private int comboTargetId = -1;
	/** Blocking target that was under the crosshair when the player took the hotbar by hand. */
	private int suppressedTargetId = -1;
	/** True after the Mace follow-up attack has been sent, so the combo can release after it. */
	private boolean followUpHit;

	public StunSlamMod() {
		super(ID, "Stun Slam",
				"Breaks a blocking opponent's shield with an axe, then switches to Mace for the follow-up hit.",
				ModCategory.MACE);
		this.addConflictGroups(ConflictGroup.STUN_SLAM);
		AttackEvents.register(this::onAttack);
	}

	@Override
	public void onEnable() {
		this.resetCombo();
		this.suppressedTargetId = -1;
		InventoryManager.setScreenHoldPolicy(OWNER, screen -> !this.pausesForScreen(screen));
	}

	@Override
	public void onDisable() {
		this.cancelCombo();
		this.suppressedTargetId = -1;
		InventoryManager.onModDisabled(OWNER);
	}

	@Override
	protected void onSettingChanged(Setting<?> setting) {
		if (setting == this.autoSwitchBack && InventoryManager.ownsHotbar(OWNER)) {
			LocalPlayer player = Minecraft.getInstance().player;

			if (player != null) {
				InventoryManager.selectHotbar(OWNER, InventoryManager.PRIORITY_STUN_SLAM,
						player.getInventory().getSelectedSlot(), this.autoSwitchBack.get());
			}
		}
	}

	/**
	 * Called by {@link AttackEvents} at the start of every attack, before the
	 * carried-item packet and the attack packet go out. Selecting the axe here
	 * makes this attack the shield-disable hit. In the Mace-ready state the
	 * attack is the follow-up hit; the combo releases the hotbar at the end of
	 * the tick, after this attack has gone out.
	 */
	private void onAttack(Player attacker, Entity target) {
		if (!(attacker instanceof LocalPlayer player)) {
			return;
		}

		if (ElytraMacingMod.isOrchestrating()) {
			return;
		}

		Minecraft client = Minecraft.getInstance();

		if (client.player != player || !this.isEnabled() || !this.canWork(client, player)) {
			return;
		}

		if (this.state != State.IDLE && !this.checkActiveHotbar(client, player)) {
			return;
		}

		if (this.state == State.MACE_READY) {
			// Make sure Mace is in hand for this attack (for example after a screen with its pause off).
			if (!InventoryManager.ownsHotbar(OWNER) || !player.getMainHandItem().is(Items.MACE)) {
				int maceSlot = this.findMaceSlot(player);

				if (maceSlot < 0 || !InventoryManager.selectHotbar(OWNER, InventoryManager.PRIORITY_STUN_SLAM,
						maceSlot, this.autoSwitchBack.get())) {
					this.resetCombo();
					return;
				}

				this.chainSlot = maceSlot;
			}

			this.followUpHit = true;
			return;
		}

		if (this.state == State.AXE_WAIT) {
			// A second attack during the delay must not restart the countdown or skip the Mace.
			return;
		}

		if (!this.isBlockingTarget(player, target)) {
			return;
		}

		if (this.onlyWhileFalling.get() && !isFalling(player)) {
			return;
		}

		int axeSlot = this.findAxeSlot(player);
		int maceSlot = this.findMaceSlot(player);

		if (axeSlot < 0 || maceSlot < 0) {
			return;
		}

		if (!InventoryManager.selectHotbar(OWNER, InventoryManager.PRIORITY_STUN_SLAM, axeSlot,
				this.autoSwitchBack.get())) {
			this.cancelCombo();
			return;
		}

		this.state = State.AXE_WAIT;
		this.waitTicks = this.comboDelayTicks();
		this.chainSlot = axeSlot;
		this.comboTargetId = target.getId();
		this.followUpHit = false;
		this.suppressedTargetId = -1;
	}

	@Override
	public void onTick(Minecraft client) {
		if (ElytraMacingMod.isOrchestrating()) {
			this.cancelCombo();
			this.suppressedTargetId = -1;
			return;
		}

		LocalPlayer player = client.player;

		if (player == null || client.level == null || client.gameMode == null || client.options == null
				|| player.isDeadOrDying() || !player.isAlive() || player.isSpectator()) {
			this.resetCombo();
			return;
		}

		if (client.getOverlay() != null || this.pausesForScreen(client)) {
			this.resetCombo();
			return;
		}

		if (this.state == State.IDLE) {
			if (InventoryManager.ownsHotbar(OWNER)) {
				InventoryManager.releaseHotbar(OWNER);
			}

			if (client.screen == null) {
				this.tryAimAtTarget(client, player);
			}

			return;
		}

		if (client.screen != null) {
			// The pause switches are off for this screen: freeze until it closes.
			// InventoryManager already let go of the hotbar, so accept the slot it left.
			this.chainSlot = player.getInventory().getSelectedSlot();
			return;
		}

		if (this.state == State.MACE_READY && this.followUpHit) {
			// The follow-up attack has gone out this tick; restore or release now.
			this.resetCombo();
			return;
		}

		if (!this.checkActiveHotbar(client, player)) {
			return;
		}

		if ((this.state == State.AXE_WAIT || this.state == State.MACE_READY) && this.comboTargetGone(player)) {
			// The combo target died or left the level: no follow-up is needed; release cleanly.
			this.resetCombo();
			return;
		}

		switch (this.state) {
			case AIMED -> this.tickAimed(client, player);
			case AXE_WAIT -> this.tickAxeWait(player);
			case MACE_READY -> this.tickMaceReady(player);
			default -> {
			}
		}
	}

	/**
	 * Keeps the axe ready while the crosshair stays on a valid blocking target.
	 * If the target stops blocking, leaves the crosshair, the player lands while
	 * Only While Falling is on, or an item disappears, the hotbar is released.
	 */
	private void tickAimed(Minecraft client, LocalPlayer player) {
		Entity picked = client.crosshairPickEntity;

		if (!(picked instanceof LivingEntity living) || !this.isBlockingTarget(player, living)
				|| (this.onlyWhileFalling.get() && !isFalling(player))) {
			this.resetCombo();
			return;
		}

		int axeSlot = this.findAxeSlot(player);
		int maceSlot = this.findMaceSlot(player);

		if (axeSlot < 0 || maceSlot < 0) {
			this.resetCombo();
			return;
		}

		if (!InventoryManager.selectHotbar(OWNER, InventoryManager.PRIORITY_STUN_SLAM, axeSlot,
				this.autoSwitchBack.get())) {
			this.cancelCombo();
			return;
		}

		this.chainSlot = axeSlot;
		this.comboTargetId = living.getId();
	}

	/**
	 * Counts down Combo Delay, then selects Mace. When no Mace is in the hotbar
	 * at that moment, the combo ends cleanly and releases the hotbar.
	 */
	private void tickAxeWait(LocalPlayer player) {
		if (InventoryManager.ownsHotbar(OWNER) && !player.getMainHandItem().is(ItemTags.AXES)) {
			// The axe left the hand during the delay (for example it was dropped). Find another or stop.
			int axeSlot = this.findAxeSlot(player);

			if (axeSlot < 0 || !InventoryManager.selectHotbar(OWNER, InventoryManager.PRIORITY_STUN_SLAM, axeSlot,
					this.autoSwitchBack.get())) {
				this.resetCombo();
				return;
			}

			this.chainSlot = axeSlot;
		}

		if (this.waitTicks > 0) {
			this.waitTicks--;

			if (this.waitTicks > 0) {
				return;
			}
		}

		int maceSlot = this.findMaceSlot(player);

		if (maceSlot < 0) {
			this.resetCombo();
			return;
		}

		if (!InventoryManager.selectHotbar(OWNER, InventoryManager.PRIORITY_STUN_SLAM, maceSlot,
				this.autoSwitchBack.get())) {
			this.resetCombo();
			return;
		}

		this.state = State.MACE_READY;
		this.chainSlot = maceSlot;
		this.waitTicks = MACE_HOLD_TICKS;
	}

	/**
	 * Keeps Mace in hand until the follow-up attack. If the hotbar was let go
	 * without a slot change (for example by a screen with its pause off), Mace
	 * is selected again after the screen closes.
	 */
	private void tickMaceReady(LocalPlayer player) {
		if (this.waitTicks > 0) {
			this.waitTicks--;

			if (this.waitTicks <= 0) {
				this.resetCombo();
				return;
			}
		}

		if (InventoryManager.ownsHotbar(OWNER)) {
			if (!player.getMainHandItem().is(Items.MACE)) {
				int maceSlot = this.findMaceSlot(player);

				if (maceSlot < 0 || !InventoryManager.selectHotbar(OWNER, InventoryManager.PRIORITY_STUN_SLAM,
						maceSlot, this.autoSwitchBack.get())) {
					this.resetCombo();
					return;
				}

				this.chainSlot = maceSlot;
			}

			return;
		}

		int maceSlot = this.findMaceSlot(player);

		if (maceSlot < 0 || !InventoryManager.selectHotbar(OWNER, InventoryManager.PRIORITY_STUN_SLAM, maceSlot,
				this.autoSwitchBack.get())) {
			this.cancelCombo();
			return;
		}

		this.chainSlot = maceSlot;
	}

	/**
	 * Readies the axe when the crosshair points at a valid blocking target. This
	 * is the target half of the trigger; the attack half runs in {@link #onAttack}.
	 */
	private void tryAimAtTarget(Minecraft client, LocalPlayer player) {
		Entity picked = client.crosshairPickEntity;

		if (!(picked instanceof LivingEntity living) || !this.isBlockingTarget(player, living)) {
			this.suppressedTargetId = -1;
			return;
		}

		if (this.suppressedTargetId == living.getId()) {
			return;
		}

		this.suppressedTargetId = -1;

		if (this.onlyWhileFalling.get() && !isFalling(player)) {
			return;
		}

		int axeSlot = this.findAxeSlot(player);
		int maceSlot = this.findMaceSlot(player);

		if (axeSlot < 0 || maceSlot < 0) {
			return;
		}

		if (!InventoryManager.selectHotbar(OWNER, InventoryManager.PRIORITY_STUN_SLAM, axeSlot,
				this.autoSwitchBack.get())) {
			return;
		}

		this.state = State.AIMED;
		this.chainSlot = axeSlot;
		this.comboTargetId = living.getId();
		this.waitTicks = 0;
		this.followUpHit = false;
	}

	/**
	 * Checks that the hotbar is still ours or was let go without a slot change.
	 * A manual slot pick or another module taking the hotbar ends the combo
	 * without restoring over the player's choice.
	 */
	private boolean checkActiveHotbar(Minecraft client, LocalPlayer player) {
		int selected = player.getInventory().getSelectedSlot();

		if (InventoryManager.ownsHotbar(OWNER)) {
			this.chainSlot = selected;
			return true;
		}

		String owner = InventoryManager.getHotbarOwner();

		if (OWNER.equals(owner)) {
			// The manager still records our ownership, but the selected slot changed by hand.
			// Respect the new slot; InventoryManager clears the old ownership on its next tick.
			this.suppressCurrentTarget(client, player);
			this.cancelCombo();
			return false;
		}

		if (owner != null) {
			// Another module took the hotbar; do not fight it.
			this.cancelCombo();
			return false;
		}

		if (selected != this.chainSlot) {
			// The player picked another slot by hand: respect it and do not re-arm on the same target.
			this.suppressCurrentTarget(client, player);
			this.cancelCombo();
			return false;
		}

		// Ownership was let go without a slot change (for example by a screen with its pause off).
		return true;
	}

	private void suppressCurrentTarget(Minecraft client, LocalPlayer player) {
		if (client.crosshairPickEntity instanceof LivingEntity picked && this.isBlockingTarget(player, picked)) {
			this.suppressedTargetId = picked.getId();
		} else if (this.comboTargetId >= 0) {
			this.suppressedTargetId = this.comboTargetId;
		}
	}

	public boolean isBlockingTarget(LocalPlayer player, Entity entity) {
		if (!(entity instanceof LivingEntity living) || living == player || !living.isBlocking()
				|| !living.isAlive() || living.isDeadOrDying() || !CombatTargets.isPresent(living)) {
			return false;
		}

		if (TARGET_PLAYERS_ONLY.equals(this.targetCheck.get())) {
			return living instanceof Player;
		}

		return true;
	}

	/**
	 * True when Stun Slam can take the hotbar for this blocking target now: the
	 * module is on, the target passes Target Check and Only While Falling, and
	 * the hotbar holds both an axe and a Mace. Other Mace modules use this to
	 * yield a blocking target to Stun Slam so its axe shield-break hit is kept.
	 */
	public boolean handlesBlockingTarget(LocalPlayer player, Entity target) {
		if (player == null || !this.isEnabled() || !this.isBlockingTarget(player, target)) {
			return false;
		}

		if (this.onlyWhileFalling.get() && !isFalling(player)) {
			return false;
		}

		boolean hasAxe = false;
		boolean hasMace = false;

		for (int slot = 0; slot < 9; slot++) {
			ItemStack stack = player.getInventory().getItem(slot);

			if (stack.isEmpty()) {
				continue;
			}

			if (stack.is(ItemTags.AXES)) {
				hasAxe = true;
			} else if (stack.is(Items.MACE)) {
				hasMace = true;
			}
		}

		return hasAxe && hasMace;
	}

	/** Cancels the standalone combo when a coordinated dive takes over. It does not release the hotbar. */
	public void yieldForOrchestration() {
		this.cancelCombo();
		this.suppressedTargetId = -1;
	}

	/** Lock-free axe slot for the Elytra Macing coordinator, or -1 when no axe is in the hotbar. */
	public int orchestratedAxeSlot(LocalPlayer player) {
		return player == null ? -1 : this.findAxeSlot(player, false);
	}

	/** Lock-free Mace slot for the Elytra Macing coordinator, or -1 when no Mace is in the hotbar. */
	public int orchestratedMaceSlot(LocalPlayer player) {
		return player == null ? -1 : this.findMaceSlot(player, false);
	}

	/** True when the coordinator can break this target's shield with an axe and then hit with a Mace. */
	public boolean canOrchestrateShieldBreak(LocalPlayer player, Entity target) {
		return player != null && this.isBlockingTarget(player, target) && this.findAxeSlot(player, false) >= 0
				&& this.findMaceSlot(player, false) >= 0;
	}

	private static boolean isFalling(LocalPlayer player) {
		return !player.onGround() && player.fallDistance > 0.0F;
	}

	/** True when the target that started the combo is dead, removed, spectator or no longer in the level. */
	private boolean comboTargetGone(LocalPlayer player) {
		if (this.comboTargetId < 0) {
			return false;
		}

		Entity target = player.level().getEntity(this.comboTargetId);

		return !(target instanceof LivingEntity living) || living.isRemoved() || !living.isAlive()
				|| living.isDeadOrDying() || living.isSpectator() || !CombatTargets.isPresent(living);
	}

	private int findAxeSlot(LocalPlayer player) {
		return this.findAxeSlot(player, true);
	}

	private int findAxeSlot(LocalPlayer player, boolean respectLocks) {
		int selected = player.getInventory().getSelectedSlot();

		if (this.isAxeSlot(player, selected, respectLocks)) {
			return selected;
		}

		for (int slot = 0; slot < 9; slot++) {
			if (slot != selected && this.isAxeSlot(player, slot, respectLocks)) {
				return slot;
			}
		}

		return -1;
	}

	private boolean isAxeSlot(LocalPlayer player, int slot, boolean respectLocks) {
		if (respectLocks && InventoryManager.isSlotLockedByOther(OWNER, 36 + slot)) {
			return false;
		}

		ItemStack stack = player.getInventory().getItem(slot);
		return !stack.isEmpty() && stack.is(ItemTags.AXES);
	}

	private int findMaceSlot(LocalPlayer player) {
		return this.findMaceSlot(player, true);
	}

	private int findMaceSlot(LocalPlayer player, boolean respectLocks) {
		int selected = player.getInventory().getSelectedSlot();

		if (this.isMaceSlot(player, selected, respectLocks)) {
			return selected;
		}

		for (int slot = 0; slot < 9; slot++) {
			if (slot != selected && this.isMaceSlot(player, slot, respectLocks)) {
				return slot;
			}
		}

		return -1;
	}

	private boolean isMaceSlot(LocalPlayer player, int slot, boolean respectLocks) {
		if (respectLocks && InventoryManager.isSlotLockedByOther(OWNER, 36 + slot)) {
			return false;
		}

		ItemStack stack = player.getInventory().getItem(slot);
		return !stack.isEmpty() && stack.is(Items.MACE);
	}

	private int comboDelayTicks() {
		return (int) Math.round(this.comboDelay.get());
	}

	private boolean canWork(Minecraft client, LocalPlayer player) {
		return client.player == player && client.level != null && client.gameMode != null && client.options != null
				&& client.screen == null && client.getOverlay() == null && !player.isDeadOrDying() && player.isAlive()
				&& !player.isSpectator();
	}

	/**
	 * True when the open screen is set to stop the combo. With the default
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

	/** Stops the combo and leaves the hotbar as it is. */
	private void cancelCombo() {
		this.state = State.IDLE;
		this.waitTicks = 0;
		this.chainSlot = -1;
		this.comboTargetId = -1;
		this.followUpHit = false;
	}

	/** Stops the combo and releases hotbar ownership, restoring the slot when Auto Switch Back is on. */
	private void resetCombo() {
		this.cancelCombo();
		InventoryManager.releaseHotbar(OWNER);
	}

	private enum State {
		/** No combo and no axe readied. */
		IDLE,
		/** The axe is readied because the crosshair points at a blocking target. */
		AIMED,
		/** The axe hit went out; waiting Combo Delay ticks before selecting Mace. */
		AXE_WAIT,
		/** Mace is in hand, waiting for the player's follow-up attack. */
		MACE_READY
	}
}
