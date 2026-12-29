package com.example.customclient.mod.builtin;

import com.example.customclient.conflict.ConflictGroup;
import com.example.customclient.conflict.RotationLock;

import java.util.List;

import com.example.customclient.inventory.InventoryManager;
import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.setting.BooleanSetting;
import com.example.customclient.setting.ModeSetting;
import com.example.customclient.setting.ModuleEnabledSetting;
import com.example.customclient.setting.NumberSetting;
import com.example.customclient.setting.Setting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Auto Wind Charge: switches to a Wind Charge, looks down, throws it at your
 * feet for a quick upward boost, then switches back to your previous slot or
 * Mace.
 *
 * <p>Activation Mode picks the trigger. <b>Keybind</b>: a press of the module
 * key starts a throw. In this mode the key is a trigger, not an on/off switch:
 * the first press also turns the module on, and the module stays on until you
 * turn it off from the ClickGUI or the mod HUD. The key's mode in the Keybinds
 * tab is bypassed in this activation mode. <b>On Jump</b>: the module starts a
 * throw when you make a jump off the ground with the jump key. In this mode
 * the module key keeps its normal on/off behavior from the Keybinds tab.
 *
 * <p>A throw needs a Wind Charge in hotbar slots 0 to 8. The module takes the
 * hotbar through {@link InventoryManager}, selects the Wind Charge and saves
 * your pitch. It looks down at Throw Pitch for one tick, then uses the Wind
 * Charge through Minecraft's own item-use path ({@code MultiPlayerGameMode.useItem}),
 * so the use packet carries the downward pitch and the normal use and swing
 * actions run. With Auto Jump With Throw on, the module also uses your normal
 * jump on the throw tick for more height. With Restore Original Pitch on, your
 * saved pitch comes back right after the throw; with it off, your pitch stays
 * at Throw Pitch. Switch To After Throw then either restores your previous
 * hotbar slot, or selects a Mace in your hotbar; if no Mace is in the hotbar,
 * your previous slot comes back.
 *
 * <p>With Allow In Air off, a Keybind throw needs ground contact. A throw
 * started by On Jump uses the jump itself and is always allowed. With Allow In
 * Air on, a Keybind throw can also start while you are in the air, for example
 * while falling. Throw Delay / Cooldown sets the minimum ticks after a throw
 * before the next throw can start. A Wind Charge also has its own 10-tick use
 * cooldown, so a new aim waits until the Wind Charge is off cooldown too. An
 * open screen, a loading overlay, death, a
 * manual slot change, another module taking the hotbar or disabling the module
 * cancels a throw that has not left and puts your original pitch and hotbar
 * slot back. The cooldown keeps counting while a screen is open, and enabling
 * or disabling the module clears it. All settings use the normal
 * {@link ClientMod} settings and are saved in the config.
 */
public final class AutoWindChargeMod extends ClientMod {
	public static final String ID = "auto_wind_charge";

	public static final String ACTIVATION_KEYBIND = "Keybind";
	public static final String ACTIVATION_ON_JUMP = "On Jump";
	public static final String SWITCH_PREVIOUS = "Previous Slot";
	public static final String SWITCH_MACE = "Mace";

	private static final String OWNER = ID;
	private static final String GROUP_GENERAL = "General";
	private static final int HOTBAR_SLOTS = 9;
	/** Menu slot offset of hotbar slot 0 in the player inventory menu. */
	private static final int HOTBAR_MENU_SLOT_START = 36;

	private final ModuleEnabledSetting enabledSetting = this.add(new ModuleEnabledSetting(
			"enabled", "Enable Auto Wind Charge",
			"Turn Auto Wind Charge on or off. The card header, the mod row and the hotkey switch the same thing.",
			this::isEnabled, this::setEnabled), GROUP_GENERAL);
	private final ModeSetting activationMode = this.add(new ModeSetting(
			"activation_mode", "Activation Mode",
			"Keybind: press the module key to throw a Wind Charge. In this mode the key is a trigger and does not "
					+ "turn the module off, and its mode in the Keybinds tab is bypassed. On Jump: throw when you "
					+ "jump off the ground with the jump key; the module key keeps its normal on/off behavior.",
			List.of(ACTIVATION_KEYBIND, ACTIVATION_ON_JUMP), ACTIVATION_ON_JUMP), GROUP_GENERAL);
	private final NumberSetting throwPitch = this.add(new NumberSetting(
			"throw_pitch", "Throw Pitch",
			"Downward look pitch used for the throw, in degrees. 90 looks straight down and sends the Wind Charge "
					+ "at your feet; lower values throw it farther ahead. The default is 90, straight down.",
			0.0, 90.0, 1.0, 90.0, " deg"), GROUP_GENERAL);
	private final BooleanSetting autoJump = this.add(new BooleanSetting(
			"auto_jump_with_throw", "Auto Jump With Throw",
			"Use your normal jump on the throw tick for more height. In On Jump mode you already jumped, so no "
					+ "second jump is added.",
			true), GROUP_GENERAL);
	private final BooleanSetting allowInAir = this.add(new BooleanSetting(
			"allow_in_air", "Allow In Air",
			"Also allow a Keybind throw while you are not on the ground, for example while falling. When off, a "
					+ "Keybind throw needs ground contact. On Jump always starts from a real jump off the ground.",
			false), GROUP_GENERAL);
	private final BooleanSetting restorePitch = this.add(new BooleanSetting(
			"restore_pitch", "Restore Original Pitch",
			"Put your pitch back right after the throw. When off, your pitch stays at Throw Pitch.",
			true), GROUP_GENERAL);
	private final ModeSetting switchAfterThrow = this.add(new ModeSetting(
			"switch_after_throw", "Switch To After Throw",
			"Item to hold after the throw. Previous Slot puts your old hotbar slot back. Mace selects a Mace in "
					+ "your hotbar, or puts your old slot back when the hotbar has no Mace.",
			List.of(SWITCH_PREVIOUS, SWITCH_MACE), SWITCH_PREVIOUS), GROUP_GENERAL);
	private final NumberSetting throwDelay = this.add(new NumberSetting(
			"throw_delay", "Throw Delay / Cooldown",
			"Game ticks that must pass after a throw before another throw can start. 20 ticks = 1 second, "
					+ "1 tick = 50 ms. A Wind Charge also has its own 10-tick use cooldown, so a throw waits for "
					+ "both cooldowns even when this value is lower.",
			0.0, 100.0, 1.0, 10.0, " ticks"), GROUP_GENERAL);

	/** Ticks left before another throw may start. */
	private int cooldownTicks;
	/** True after a Keybind activation press, until the next tick starts the aim phase. */
	private boolean pendingKeybindThrow;
	private State state = State.IDLE;
	/** Hotbar slot of the Wind Charge selected for the current aim phase. */
	private int windSlot = -1;
	/** Pitch saved when the aim phase starts, restored after the throw or on cancel. */
	private float originalPitch;
	/** True while {@link #originalPitch} holds a pitch that this throw changed. */
	private boolean pitchSaved;
	/** True when the current aim phase started from an On Jump trigger. */
	private boolean startedFromJump;
	/** True after the first tracked tick, so the first tick never counts as a jump. */
	private boolean jumpTracked;
	/** True when the player was on the ground at the end of the previous tracked tick. */
	private boolean wasOnGround;
	/** True while the current aim phase was started by the Elytra Macing coordinator. */
	private boolean orchestratedAim;

	public AutoWindChargeMod() {
		super(ID, "Auto Wind Charge",
				"Switches to a Wind Charge, looks down, throws it at your feet, then switches back to your previous slot or Mace.",
				ModCategory.MACE);
		this.addConflictGroups(ConflictGroup.AUTO_WIND_CHARGE);
	}

	/**
	 * Writes pitch only while this module owns rotation for the tick.
	 */
	private static void applyPitch(LocalPlayer player, float pitch) {
		if (player != null && RotationLock.claim(OWNER, RotationLock.PRIORITY_AUTO_WIND_CHARGE)) {
			player.setXRot(pitch);
		}
	}

	@Override
	public void onEnable() {
		this.cancelAim(Minecraft.getInstance().player);
		this.cooldownTicks = 0;
		this.pendingKeybindThrow = false;
		this.resetJumpTracking();
	}

	@Override
	public void onDisable() {
		this.cancelAim(Minecraft.getInstance().player);
		InventoryManager.onModDisabled(OWNER);
		this.cooldownTicks = 0;
		this.pendingKeybindThrow = false;
		this.resetJumpTracking();
	}

	@Override
	protected void onSettingChanged(Setting<?> setting) {
		if (setting == this.activationMode) {
			this.cancelAim(Minecraft.getInstance().player);
			this.pendingKeybindThrow = false;
			this.resetJumpTracking();
		}
	}

	/**
	 * Uses the module key as a throw trigger in Keybind activation mode. The
	 * first press also turns the module on, and the click is used so the key's
	 * mode in the Keybinds tab does not run. Other modes use the normal key bind
	 * behavior.
	 */
	@Override
	public boolean onKeybindClick(Minecraft client) {
		if (ElytraMacingMod.isDiveActive()) {
			return false;
		}

		if (!ACTIVATION_KEYBIND.equals(this.activationMode.get())) {
			return false;
		}

		if (!this.isEnabled()) {
			this.setEnabled(true);
		}

		if (this.state != State.AIMING) {
			this.pendingKeybindThrow = true;
		}

		return true;
	}

	@Override
	public void onTick(Minecraft client) {
		if (this.cooldownTicks > 0) {
			this.cooldownTicks--;
		}

		LocalPlayer player = client.player;

		if (ElytraMacingMod.isDiveActive()) {
			this.pendingKeybindThrow = false;
			this.cancelAim(player);
			this.resetJumpTracking();
			return;
		}

		if (!this.canWork(client, player)) {
			this.cancelAim(player);
			this.pendingKeybindThrow = false;
			this.resetJumpTracking();
			return;
		}

		boolean jumpedNow = this.updateJumpTracking(client, player);

		if (this.state == State.AIMING) {
			this.tickAiming(client, player);
			return;
		}

		String mode = this.activationMode.get();

		if (ACTIVATION_KEYBIND.equals(mode)) {
			if (!this.pendingKeybindThrow) {
				return;
			}

			this.pendingKeybindThrow = false;
			this.tryStartThrow(client, player, false);
			return;
		}

		this.pendingKeybindThrow = false;

		if (ACTIVATION_ON_JUMP.equals(mode) && jumpedNow) {
			this.tryStartThrow(client, player, true);
		}
	}

	/**
	 * Starts the short aim phase when a trigger is ready: takes the hotbar
	 * through the shared manager, selects the Wind Charge and looks down at
	 * Throw Pitch. The throw itself goes out on the next tick.
	 */
	private boolean tryStartThrow(Minecraft client, LocalPlayer player, boolean fromJump) {
		if (this.state != State.IDLE || this.cooldownTicks > 0) {
			return false;
		}

		if (!fromJump && !this.allowInAir.get() && !isGrounded(player)) {
			return false;
		}

		int slot = this.findWindChargeSlot(player);

		if (slot < 0) {
			return false;
		}

		if (player.getCooldowns().isOnCooldown(player.getInventory().getItem(slot))) {
			// The Wind Charge has its own 10-tick use cooldown: do not flicker the slot for a use that cannot run.
			return false;
		}

		if (!InventoryManager.selectHotbar(OWNER, InventoryManager.PRIORITY_AUTO_WIND_CHARGE, slot, true)) {
			return false;
		}

		if (!InventoryManager.ownsHotbar(OWNER) || player.getInventory().getSelectedSlot() != slot
				|| !player.getMainHandItem().is(Items.WIND_CHARGE)) {
			InventoryManager.releaseHotbar(OWNER);
			return false;
		}

		this.windSlot = slot;
		this.originalPitch = player.getXRot();
		this.pitchSaved = true;
		this.startedFromJump = fromJump;
		this.state = State.AIMING;
		applyPitch(player, this.throwPitchValue());
		return true;
	}

	/**
	 * Finishes the aim phase: puts the pitch down again, then throws the Wind
	 * Charge, optionally jumps, restores the pitch, switches the hotbar and
	 * starts the cooldown. Cancels safely if the player left the ground on a
	 * Keybind throw, or if the hotbar slot changed by hand.
	 */
	private void tickAiming(Minecraft client, LocalPlayer player) {
		if (!InventoryManager.ownsHotbar(OWNER) || this.windSlot < 0
				|| player.getInventory().getSelectedSlot() != this.windSlot
				|| !player.getMainHandItem().is(Items.WIND_CHARGE)) {
			this.cancelAim(player);
			return;
		}

		if (!this.startedFromJump && !this.allowInAir.get() && !isGrounded(player)) {
			this.cancelAim(player);
			return;
		}

		applyPitch(player, this.throwPitchValue());
		boolean jumpWithThrow = this.autoJump.get() && isGrounded(player);
		InteractionResult result = client.gameMode.useItem(player, InteractionHand.MAIN_HAND);

		if (!result.consumesAction()) {
			// The game did not use the charge, for example because the item is on cooldown.
			this.cancelAim(player);
			return;
		}

		if (jumpWithThrow) {
			player.jumpFromGround();
		}

		client.gameRenderer.itemInHandRenderer.itemUsed(InteractionHand.MAIN_HAND);
		player.swing(InteractionHand.MAIN_HAND);

		if (this.restorePitch.get()) {
			applyPitch(player, this.originalPitch);
		}

		this.finishHotbar(player);
		this.cooldownTicks = this.cooldownTicks();
		this.state = State.IDLE;
		this.windSlot = -1;
		this.pitchSaved = false;
		this.startedFromJump = false;
		this.orchestratedAim = false;
	}

	/**
	 * Restores the previous hotbar slot, or selects a Mace in the hotbar when
	 * Switch To After Throw is Mace. A missing Mace falls back to the previous
	 * slot.
	 */
	private void finishHotbar(LocalPlayer player) {
		if (SWITCH_MACE.equals(this.switchAfterThrow.get())) {
			int maceSlot = this.findMaceSlot(player);

			if (maceSlot >= 0) {
				InventoryManager.selectHotbar(OWNER, InventoryManager.PRIORITY_AUTO_WIND_CHARGE, maceSlot, false);
				InventoryManager.releaseHotbar(OWNER);

				if (player.getInventory().getSelectedSlot() != maceSlot) {
					// A preempted module's old slot came back on release: select Mace once more.
					InventoryManager.selectHotbar(OWNER, InventoryManager.PRIORITY_AUTO_WIND_CHARGE, maceSlot, false);
					InventoryManager.releaseHotbar(OWNER);
				}

				return;
			}
		}

		InventoryManager.releaseHotbar(OWNER);
	}

	/**
	 * Cancels an aim phase that has not thrown yet and restores the saved pitch
	 * and the previous hotbar slot. Safe to call in any state.
	 */
	private void cancelAim(LocalPlayer player) {
		if (this.state == State.AIMING) {
			if (this.pitchSaved && player != null) {
				applyPitch(player, this.originalPitch);
			}

			this.windSlot = -1;
			this.pitchSaved = false;
			this.startedFromJump = false;
			this.state = State.IDLE;
		}

		this.orchestratedAim = false;
		InventoryManager.releaseHotbar(OWNER);
	}

	/** Cancels a standalone aim when a coordinated dive takes over. */
	public void yieldForOrchestration(LocalPlayer player) {
		this.pendingKeybindThrow = false;
		this.cancelAim(player);
		this.resetJumpTracking();
	}

	/**
	 * Starts a Wind Charge throw for the Elytra Macing coordinator after the
	 * dive lands. Works whether or not this module is enabled.
	 */
	public boolean startOrchestratedThrow(Minecraft client, LocalPlayer player) {
		if (client == null || player == null) {
			return false;
		}

		if (!this.tryStartThrow(client, player, true)) {
			return false;
		}

		this.orchestratedAim = true;
		return true;
	}

	/**
	 * Advances an orchestrated aim phase when this module is disabled and its
	 * own onTick does not run.
	 */
	public void tickOrchestrated(Minecraft client) {
		if (this.cooldownTicks > 0) {
			this.cooldownTicks--;
		}

		if (!this.isOrchestratedAimActive()) {
			return;
		}

		LocalPlayer player = client.player;

		if (!this.canWork(client, player)) {
			this.cancelAim(player);
			return;
		}

		this.tickAiming(client, player);
	}

	/** True while an orchestrated aim phase is waiting to throw. */
	public boolean isOrchestratedAimActive() {
		return this.orchestratedAim && this.state == State.AIMING;
	}

	/** Keeps the jump tracking current and reports a real jump off the ground this tick. */
	private boolean updateJumpTracking(Minecraft client, LocalPlayer player) {
		boolean onGround = player.onGround();
		boolean jumpKey = client.options.keyJump.isDown() || player.input.keyPresses.jump();
		boolean jumped = this.jumpTracked && this.wasOnGround && !onGround
				&& player.getDeltaMovement().y > 0.0 && jumpKey
				&& !player.getAbilities().flying && !player.isFallFlying() && !player.isPassenger();
		this.wasOnGround = onGround;
		this.jumpTracked = true;
		return jumped;
	}

	private void resetJumpTracking() {
		this.jumpTracked = false;
		this.wasOnGround = false;
	}

	private int findWindChargeSlot(LocalPlayer player) {
		int selected = player.getInventory().getSelectedSlot();

		if (this.isWindChargeSlot(player, selected)) {
			return selected;
		}

		for (int slot = 0; slot < HOTBAR_SLOTS; slot++) {
			if (slot != selected && this.isWindChargeSlot(player, slot)) {
				return slot;
			}
		}

		return -1;
	}

	private boolean isWindChargeSlot(LocalPlayer player, int slot) {
		if (InventoryManager.isSlotLockedByOther(OWNER, HOTBAR_MENU_SLOT_START + slot)) {
			return false;
		}

		ItemStack stack = player.getInventory().getItem(slot);
		return !stack.isEmpty() && stack.is(Items.WIND_CHARGE);
	}

	private int findMaceSlot(LocalPlayer player) {
		for (int slot = 0; slot < HOTBAR_SLOTS; slot++) {
			if (InventoryManager.isSlotLockedByOther(OWNER, HOTBAR_MENU_SLOT_START + slot)) {
				continue;
			}

			ItemStack stack = player.getInventory().getItem(slot);

			if (!stack.isEmpty() && stack.is(Items.MACE)) {
				return slot;
			}
		}

		return -1;
	}

	private float throwPitchValue() {
		return (float) Math.clamp(this.throwPitch.get(), 0.0, 90.0);
	}

	private int cooldownTicks() {
		return (int) Math.round(this.throwDelay.get());
	}

	/** True when the player stands on the ground and is not flying, gliding or riding. */
	private static boolean isGrounded(LocalPlayer player) {
		return player.onGround() && !player.isPassenger() && !player.getAbilities().flying && !player.isFallFlying();
	}

	private boolean canWork(Minecraft client, LocalPlayer player) {
		return player != null && client.player == player && client.level != null && client.gameMode != null
				&& client.options != null && client.screen == null && client.getOverlay() == null
				&& !player.isDeadOrDying() && player.isAlive() && !player.isSpectator();
	}

	private enum State {
		/** No throw in progress. */
		IDLE,
		/** The Wind Charge is in hand and the pitch is down; the throw goes out next tick. */
		AIMING
	}
}
