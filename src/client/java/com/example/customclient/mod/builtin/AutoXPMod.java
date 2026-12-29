package com.example.customclient.mod.builtin;

import java.util.List;
import java.util.Map;

import com.example.customclient.conflict.RotationLock;
import com.example.customclient.inventory.InventoryManager;
import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.setting.BooleanSetting;
import com.example.customclient.setting.ModeSetting;
import com.example.customclient.setting.ModuleEnabledSetting;
import com.example.customclient.setting.NumberSetting;
import com.example.customclient.setting.Setting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Holder;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;

/**
 * AutoXP (AutoMend): switches to Experience Bottles, looks down and throws
 * them to repair equipped Mending armor.
 *
 * <p>Only equipped armor pieces (Helmet, Chestplate, Leggings and Boots) that
 * have the Mending enchantment and a durability value are monitored. The chest
 * slot can skip an Elytra with Check Elytra off. Durability is read from the
 * item's damage component; Mending is read from the item's enchantment
 * components, so non-Mending armor never uses bottles.
 *
 * <p>Activation Mode picks the trigger. <b>Hold Keybind</b>: hold the module
 * key to mend; the first press also turns the module on, and the key does not
 * turn the module off (use the ClickGUI switch). <b>Toggle</b>: each press of
 * the module key starts or stops a mending run; the first press also turns
 * the module on. In both manual modes the key acts as a trigger and bypasses
 * the key's mode in the Keybinds tab. <b>Auto Threshold</b>: the enabled
 * module starts when a monitored Mending piece is below Start Threshold and
 * stops when all monitored Mending pieces reach Stop / Target Threshold; the
 * module key keeps its normal Keybind behavior.
 *
 * <p>While a run is active the module selects Experience Bottles from hotbar
 * slots 0 to 8 through {@link InventoryManager#selectHotbar}, which claims the
 * Conflict Manager's {@code HotbarLock}. When no hotbar bottles remain and
 * Auto Pull From Inventory is on, it moves a bottle stack from the main
 * inventory into an empty hotbar slot through the shared inventory task
 * system. When the hotbar is full, Auto Pull Hotbar Slot can pick a hotbar
 * slot to swap with the bottle stack instead. It claims the Conflict
 * Manager's {@link RotationLock} at {@code PRIORITY_AUTO_MEND} and sets Throw
 * Pitch before each use. Bottles are
 * thrown through Minecraft's own item-use path at Throw Delay ticks, so the
 * normal use packet, swing and stack use run. Only Throw While On Ground can
 * wait in the air.
 *
 * <p>A run stops and restores the previous hotbar slot (when Auto Switch Back
 * is on) and the original pitch (when Restore Original Pitch is on) when all
 * monitored Mending pieces reach Stop / Target Threshold, when no usable
 * bottles remain, on a paused screen, when the module or run trigger is off,
 * when Stop If Taking Damage triggers, or when health drops to Min Health To
 * Mend. A screen that is not set to pause freezes the interaction while it is
 * open and resumes after it closes. Turning the module off, death, a loading
 * overlay, Spectator mode or a world change always stops the run. Lower
 * priorities let AutoArmor, AutoTotem and Elytra Macing take the hotbar or
 * rotation first without a fight.
 */
public final class AutoXPMod extends ClientMod {
	public static final String ID = "auto_xp";

	public static final String ACTIVATION_HOLD = "Hold Keybind";
	public static final String ACTIVATION_TOGGLE = "Toggle";
	public static final String ACTIVATION_AUTO = "Auto Threshold";

	private static final String OWNER = ID;
	private static final String GROUP_GENERAL = "General";
	private static final String GROUP_ROTATION = "Rotation & Inventory";
	private static final String GROUP_SAFETY = "Safety & Conditions";
	private static final EquipmentSlot[] ARMOR_SLOTS = { EquipmentSlot.HEAD, EquipmentSlot.CHEST,
			EquipmentSlot.LEGS, EquipmentSlot.FEET };
	private static final int HOTBAR_SLOTS = 9;
	private static final String PULL_EMPTY_ONLY = "Empty Slot Only";
	private static final List<String> PULL_SLOT_MODES = List.of(PULL_EMPTY_ONLY, "Slot 1", "Slot 2", "Slot 3",
			"Slot 4", "Slot 5", "Slot 6", "Slot 7", "Slot 8", "Slot 9");
	private static final int HOTBAR_MENU_SLOT_START = 36;
	private static final int MAIN_INVENTORY_START = 9;
	private static final int MAIN_INVENTORY_END = 35;

	private final ModuleEnabledSetting enabledSetting = this.add(new ModuleEnabledSetting(
			"enabled", "Enable AutoXP",
			"Turn AutoXP (AutoMend) on or off. The card header, the mod row and the hotkey switch the same thing.",
			this::isEnabled, this::setEnabled), GROUP_GENERAL);
	private final ModeSetting activationMode = this.add(new ModeSetting(
			"activation_mode", "Activation Mode",
			"Hold Keybind: mend while you hold the module key; the key is a trigger and does not turn the module off. "
					+ "Toggle: each key press starts or stops a mending run. In both manual modes the first press "
					+ "also turns the module on and the Keybinds tab mode is bypassed. Auto Threshold: start when a "
					+ "Mending armor piece is below Start Threshold and stop when all reach Stop / Target Threshold; "
					+ "the module key keeps its normal on/off behavior.",
			List.of(ACTIVATION_HOLD, ACTIVATION_TOGGLE, ACTIVATION_AUTO), ACTIVATION_AUTO), GROUP_GENERAL);
	private final NumberSetting startThreshold = this.add(new NumberSetting(
			"start_threshold", "Start Threshold",
			"Auto Threshold starts mending when a monitored Mending armor piece has less durability than this percent.",
			1.0, 100.0, 1.0, 50.0, "%"), GROUP_GENERAL);
	private final NumberSetting stopThreshold = this.add(new NumberSetting(
			"stop_threshold", "Stop / Target Threshold",
			"Mending runs until every monitored Mending armor piece has at least this percent durability.",
			1.0, 100.0, 1.0, 95.0, "%"), GROUP_GENERAL);
	private final NumberSetting throwDelay = this.add(new NumberSetting(
			"throw_delay", "Throw Delay",
			"Ticks between bottle throws while a mending run is active. 20 ticks = 1 second, 1 tick = 50 ms.",
			0.0, 20.0, 1.0, 4.0, " ticks"), GROUP_GENERAL);
	private final BooleanSetting onlyWhileOnGround = this.add(new BooleanSetting(
			"only_while_on_ground", "Only Throw While On Ground",
			"Throw bottles only while you stand on the ground. In the air the run waits and restores your slot and pitch.",
			true), GROUP_GENERAL);

	private final NumberSetting throwPitch = this.add(new NumberSetting(
			"throw_pitch", "Throw Pitch",
			"Downward look pitch used for bottle throws, in degrees. 90 looks straight down.",
			0.0, 90.0, 1.0, 90.0, " deg"), GROUP_ROTATION);
	private final BooleanSetting restoreOriginalPitch = this.add(new BooleanSetting(
			"restore_original_pitch", "Restore Original Pitch",
			"Put your pitch back when a mending run stops. When off, your pitch stays at Throw Pitch.",
			true), GROUP_ROTATION);
	private final BooleanSetting autoPull = this.add(new BooleanSetting(
			"auto_pull_from_inventory", "Auto Pull From Inventory",
			"Move a bottle stack from the main inventory when the hotbar has no Experience Bottles. Auto Pull Hotbar "
					+ "Slot picks the destination and can swap out a full hotbar slot.",
			true), GROUP_ROTATION);
	private final ModeSetting pullHotbarSlot = this.add(new ModeSetting(
			"auto_pull_hotbar_slot", "Auto Pull Hotbar Slot",
			"Where Auto Pull From Inventory puts a bottle stack. A free hotbar slot is always used first. Empty "
					+ "Slot Only never swaps out an item, so a full hotbar is left alone. Slot 1 to Slot 9 (left to right) "
					+ "also works when the hotbar is full: the item in the chosen slot swaps with the bottle stack in the "
					+ "main inventory. A slot with a bottle or a slot owned by another module is skipped. If the chosen slot "
					+ "is your selected slot, the item moved out stays in the main inventory when the run stops.",
			PULL_SLOT_MODES, PULL_EMPTY_ONLY), GROUP_ROTATION);
	private final BooleanSetting autoSwitchBack = this.add(new BooleanSetting(
			"auto_switch_back", "Auto Switch Back",
			"Put your previous hotbar slot back when a mending run stops.",
			true), GROUP_ROTATION);
	private final BooleanSetting checkElytra = this.add(new BooleanSetting(
			"check_elytra", "Check Elytra",
			"Include an equipped Mending Elytra in the durability checks. When off, the chest slot is skipped for an Elytra.",
			true), GROUP_ROTATION);

	private final BooleanSetting pauseInventory = this.add(new BooleanSetting(
			"pause_inventory", "Pause in Inventory",
			"Pause while your inventory or a container (chest, furnace and so on) is open.",
			true), GROUP_SAFETY);
	private final BooleanSetting pauseChat = this.add(new BooleanSetting(
			"pause_in_chat", "Pause in Chat",
			"Pause while the chat screen is open.",
			true), GROUP_SAFETY);
	private final BooleanSetting pauseMenus = this.add(new BooleanSetting(
			"pause_in_menus", "Pause in Menus",
			"Pause on menus and other screens that are not the inventory or chat, such as the game menu and the ClickGUI.",
			true), GROUP_SAFETY);
	private final BooleanSetting stopIfTakingDamage = this.add(new BooleanSetting(
			"stop_if_taking_damage", "Stop If Taking Damage",
			"Stop a mending run when you take damage.",
			true), GROUP_SAFETY);
	private final NumberSetting minHealthToMend = this.add(new NumberSetting(
			"min_health_to_mend", "Min Health To Mend",
			"Stop mending when your health is at or below this value. 0 disables the check.",
			0.0, 20.0, 1.0, 6.0, " health"), GROUP_SAFETY);

	/** True while an automatic run is latched. */
	private boolean runActive;
	/** True while a Toggle-mode run is on. */
	private boolean toggleActive;
	/** True after a Hold Keybind press, until the next tick reads the key. */
	private boolean holdPulse;
	/** Ticks left before the next bottle throw. */
	private int throwCooldown;
	/** Pitch saved before the first throw of a run, restored when the run stops. */
	private float originalPitch;
	/** True while {@link #originalPitch} holds a pitch that this run changed. */
	private boolean pitchSaved;
	private LocalPlayer trackedPlayer;

	public AutoXPMod() {
		super(ID, "AutoXP",
				"AutoMend: switches to Experience Bottles, looks down and throws them to repair Mending armor.",
				ModCategory.PLAYER);
	}

	@Override
	public void onEnable() {
		this.resetRunState();
		this.throwCooldown = 0;
		this.pitchSaved = false;
		this.trackedPlayer = null;
	}

	@Override
	public void onDisable() {
		LocalPlayer player = Minecraft.getInstance().player;
		InventoryManager.cancelTask(OWNER);
		this.finishInteraction(player);
		this.restorePendingPitch(player);
		this.resetRunState();
		this.throwCooldown = 0;
		this.trackedPlayer = null;
		InventoryManager.onModDisabled(OWNER);
		RotationLock.release(OWNER);
	}

	@Override
	protected void onSettingChanged(Setting<?> setting) {
		if (setting == this.activationMode) {
			LocalPlayer player = Minecraft.getInstance().player;
			InventoryManager.cancelTask(OWNER);
			this.finishInteraction(player);
			this.resetRunState();
		}
	}

	/**
	 * Uses the module key as a hold or toggle trigger in the two manual
	 * activation modes. The first press also turns the module on. Auto Threshold
	 * returns false so the normal Keybind behavior runs.
	 */
	@Override
	public boolean onKeybindClick(Minecraft client) {
		String mode = this.activationMode.get();

		if (ACTIVATION_HOLD.equals(mode)) {
			if (!this.isEnabled()) {
				this.setEnabled(true);
			}

			this.holdPulse = true;
			return true;
		}

		if (ACTIVATION_TOGGLE.equals(mode)) {
			if (!this.isEnabled()) {
				this.setEnabled(true);
			}

			this.toggleActive = !this.toggleActive;
			return true;
		}

		return false;
	}

	@Override
	public void onTick(Minecraft client) {
		if (this.throwCooldown > 0) {
			this.throwCooldown--;
		}

		LocalPlayer player = client.player;

		if (player == null || client.level == null || client.gameMode == null || client.options == null) {
			this.cancelRun(null);
			this.trackedPlayer = null;
			this.throwCooldown = 0;
			return;
		}

		if (this.trackedPlayer != player) {
			if (this.trackedPlayer != null) {
				this.finishInteraction(this.trackedPlayer);
				this.restorePendingPitch(this.trackedPlayer);
				// Switching to another player clears an old run. The first tick after
				// enable keeps the trigger set by the key press that enabled the module.
				this.resetRunState();
			}

			this.trackedPlayer = player;
		}

		if (client.getOverlay() != null || player.isDeadOrDying() || !player.isAlive() || player.isSpectator()) {
			this.cancelRun(player);
			return;
		}

		if (client.screen != null) {
			if (this.pausesForScreen(client.screen)) {
				this.cancelRun(player);
			} else {
				this.freezeInteraction(player);
			}

			return;
		}

		boolean mendingNeed = this.needsMending(player);

		if (!this.updateRunRequest(player, mendingNeed)) {
			InventoryManager.cancelTask(OWNER);
			this.finishInteraction(player);
			return;
		}

		if (!mendingNeed) {
			this.freezeInteraction(player);
			return;
		}

		if (this.stopIfTakingDamage.get() && player.hurtTime > 0) {
			this.cancelRun(player);
			return;
		}

		if (player.getHealth() <= this.minHealthToMend.get()) {
			this.cancelRun(player);
			return;
		}

		if (ElytraMacingMod.isOrchestrating()) {
			this.freezeInteraction(player);
			return;
		}

		if (this.onlyWhileOnGround.get() && !isGrounded(player)) {
			this.freezeInteraction(player);
			return;
		}

		if (InventoryManager.hasActiveTaskFor(OWNER)) {
			// A bottle stack is moving from the main inventory to the hotbar.
			return;
		}

		if (player.isUsingItem() && !(player.getUsedItemHand() == InteractionHand.MAIN_HAND
				&& player.getMainHandItem().is(Items.EXPERIENCE_BOTTLE))) {
			this.freezeInteraction(player);
			return;
		}

		int bottleSlot = this.findHotbarBottleSlot(player);

		if (bottleSlot < 0) {
			if (this.autoPull.get() && this.tryPullBottle(player)) {
				return;
			}

			this.cancelRun(player);
			return;
		}

		if (!InventoryManager.selectHotbar(OWNER, InventoryManager.PRIORITY_AUTO_MEND, bottleSlot,
				this.autoSwitchBack.get())) {
			this.freezeInteraction(player);
			return;
		}

		if (!InventoryManager.ownsHotbar(OWNER) || player.getInventory().getSelectedSlot() != bottleSlot
				|| !player.getMainHandItem().is(Items.EXPERIENCE_BOTTLE)) {
			this.freezeInteraction(player);
			return;
		}

		if (!RotationLock.claim(OWNER, RotationLock.PRIORITY_AUTO_MEND)) {
			this.freezeInteraction(player);
			return;
		}

		if (!this.pitchSaved) {
			this.originalPitch = player.getXRot();
			this.pitchSaved = true;
		}

		player.setXRot(this.throwPitchValue());

		if (this.throwCooldown > 0) {
			return;
		}

		ItemStack held = player.getMainHandItem();

		if (!held.is(Items.EXPERIENCE_BOTTLE) || player.getCooldowns().isOnCooldown(held)) {
			return;
		}

		InteractionResult result = client.gameMode.useItem(player, InteractionHand.MAIN_HAND);

		if (result.consumesAction()) {
			client.gameRenderer.itemInHandRenderer.itemUsed(InteractionHand.MAIN_HAND);
			player.swing(InteractionHand.MAIN_HAND);
			this.throwCooldown = this.throwDelayTicks();
		} else {
			this.throwCooldown = Math.max(1, this.throwDelayTicks());
		}
	}

	/**
	 * Updates the run trigger for the selected Activation Mode and reports
	 * whether a mending run is active now. Manual hold/toggle runs stop when
	 * the key or toggle is off and when no monitored piece needs mending.
	 */
	private boolean updateRunRequest(LocalPlayer player, boolean mendingNeed) {
		String mode = this.activationMode.get();

		if (ACTIVATION_HOLD.equals(mode)) {
			boolean held = this.isHoldKeyDown() || this.holdPulse;
			this.holdPulse = false;
			this.runActive = false;
			this.toggleActive = false;
			return held && mendingNeed;
		}

		if (ACTIVATION_TOGGLE.equals(mode)) {
			this.runActive = false;

			if (!this.toggleActive) {
				return false;
			}

			if (!mendingNeed) {
				this.toggleActive = false;
				return false;
			}

			return true;
		}

		this.toggleActive = false;

		if (this.runActive) {
			if (!mendingNeed) {
				this.runActive = false;
				return false;
			}

			return true;
		}

		if (mendingNeed && this.shouldAutoStart(player) && this.hasBottleAvailable(player)) {
			this.runActive = true;
			return true;
		}

		return false;
	}

	private boolean isHoldKeyDown() {
		KeyMapping key = this.getToggleKey();
		return key != null && key.isDown();
	}

	private void resetRunState() {
		this.runActive = false;
		this.toggleActive = false;
		this.holdPulse = false;
	}

	/** Stops the run and restores the hotbar slot and pitch. */
	private void cancelRun(LocalPlayer player) {
		this.resetRunState();
		InventoryManager.cancelTask(OWNER);
		this.finishInteraction(player);
	}

	/** Restores the interaction while keeping the run trigger state for later. */
	private void freezeInteraction(LocalPlayer player) {
		this.finishInteraction(player);
	}

	/**
	 * Restores the saved pitch (when Restore Original Pitch is on) and releases
	 * this module's rotation and hotbar ownership.
	 */
	private void finishInteraction(LocalPlayer player) {
		if (this.pitchSaved) {
			if (player == null || !this.restoreOriginalPitch.get()) {
				this.pitchSaved = false;
			} else if (RotationLock.claim(OWNER, RotationLock.PRIORITY_AUTO_MEND)) {
				restorePitch(player, this.originalPitch);
				this.pitchSaved = false;
			}
			// If a higher-priority module holds rotation, keep the saved pitch and try again next tick.
		}

		RotationLock.release(OWNER);
		InventoryManager.releaseHotbar(OWNER);
	}

	/**
	 * Restores a pending saved pitch when the module is turning off or the
	 * player is leaving the world, so another module's rotation lock cannot
	 * leave the camera at Throw Pitch.
	 */
	private void restorePendingPitch(LocalPlayer player) {
		if (!this.pitchSaved) {
			return;
		}

		if (player != null && this.restoreOriginalPitch.get()) {
			restorePitch(player, this.originalPitch);
		}

		this.pitchSaved = false;
	}

	/** Restores the pitch and tells the server, like the AutoPot throw path. */
	private static void restorePitch(LocalPlayer player, float pitch) {
		player.setXRot(pitch);

		if (player.connection != null) {
			player.connection.send(new ServerboundMovePlayerPacket.Rot(player.getYRot(), pitch,
					player.onGround(), player.horizontalCollision));
		}
	}

	/** True when the open screen is set to stop the run by its own pause switch. */
	private boolean pausesForScreen(Screen screen) {
		if (screen == null) {
			return false;
		}

		if (screen instanceof ChatScreen) {
			return this.pauseChat.get();
		}

		if (screen instanceof AbstractContainerScreen<?>) {
			return this.pauseInventory.get();
		}

		return this.pauseMenus.get();
	}

	/** True when any monitored Mending armor piece is below Stop / Target Threshold. */
	private boolean needsMending(LocalPlayer player) {
		return this.hasMonitoredPieceBelow(player, this.stopThreshold.get());
	}

	/** True when any monitored Mending armor piece is below Start Threshold. */
	private boolean shouldAutoStart(LocalPlayer player) {
		return this.hasMonitoredPieceBelow(player, this.startThreshold.get());
	}

	private boolean hasMonitoredPieceBelow(LocalPlayer player, double threshold) {
		for (EquipmentSlot slot : ARMOR_SLOTS) {
			if (this.isMonitoredMendingArmor(player, slot)
					&& durabilityPercent(player.getItemBySlot(slot)) < threshold) {
				return true;
			}
		}

		return false;
	}

	/**
	 * An armor slot counts when it holds a damageable item with the Mending
	 * enchantment. An Elytra in the chest slot counts only with Check Elytra on.
	 */
	private boolean isMonitoredMendingArmor(LocalPlayer player, EquipmentSlot slot) {
		ItemStack stack = player.getItemBySlot(slot);

		if (stack.isEmpty() || !stack.isDamageableItem() || stack.getMaxDamage() <= 0) {
			return false;
		}

		if (slot == EquipmentSlot.CHEST && stack.is(Items.ELYTRA) && !this.checkElytra.get()) {
			return false;
		}

		return hasMending(stack);
	}

	/** Reads the Mending enchantment from the item's enchantment components. */
	private static boolean hasMending(ItemStack stack) {
		for (Map.Entry<Holder<Enchantment>, Integer> entry : stack.getEnchantments().entrySet()) {
			Integer level = entry.getValue();

			if (level != null && level > 0 && entry.getKey().is(Enchantments.MENDING)) {
				return true;
			}
		}

		return false;
	}

	private static double durabilityPercent(ItemStack stack) {
		if (!stack.isDamageableItem()) {
			return 100.0;
		}

		int maxDamage = stack.getMaxDamage();

		if (maxDamage <= 0) {
			return 100.0;
		}

		int remaining = Math.max(0, Math.min(maxDamage, maxDamage - stack.getDamageValue()));
		return remaining * 100.0 / maxDamage;
	}

	/** True when a hotbar bottle is available or a stack can be pulled into a pull slot. */
	private boolean hasBottleAvailable(LocalPlayer player) {
		if (this.findHotbarBottleSlot(player) >= 0) {
			return true;
		}

		return this.autoPull.get() && this.findInventoryBottleSlot(player) >= 0
				&& this.findPullHotbarSlot(player) >= 0;
	}

	private int findHotbarBottleSlot(LocalPlayer player) {
		int selected = player.getInventory().getSelectedSlot();

		if (this.isHotbarBottleSlot(player, selected)) {
			return selected;
		}

		for (int slot = 0; slot < HOTBAR_SLOTS; slot++) {
			if (slot != selected && this.isHotbarBottleSlot(player, slot)) {
				return slot;
			}
		}

		return -1;
	}

	private boolean isHotbarBottleSlot(LocalPlayer player, int slot) {
		if (InventoryManager.isSlotLockedByOther(OWNER, HOTBAR_MENU_SLOT_START + slot)) {
			return false;
		}

		ItemStack stack = player.getInventory().getItem(slot);
		return !stack.isEmpty() && stack.is(Items.EXPERIENCE_BOTTLE);
	}

	private int findInventoryBottleSlot(LocalPlayer player) {
		if (!(player.containerMenu instanceof InventoryMenu menu)) {
			return -1;
		}

		for (int slot = MAIN_INVENTORY_START; slot <= MAIN_INVENTORY_END; slot++) {
			if (InventoryManager.isSlotLockedByOther(OWNER, slot)) {
				continue;
			}

			ItemStack stack = menu.getSlot(slot).getItem();

			if (!stack.isEmpty() && stack.is(Items.EXPERIENCE_BOTTLE)) {
				return slot;
			}
		}

		return -1;
	}

	private int findEmptyHotbarSlot(LocalPlayer player) {
		int selected = player.getInventory().getSelectedSlot();

		if (player.getInventory().getItem(selected).isEmpty()
				&& !InventoryManager.isSlotLockedByOther(OWNER, HOTBAR_MENU_SLOT_START + selected)) {
			return selected;
		}

		for (int slot = 0; slot < HOTBAR_SLOTS; slot++) {
			if (slot != selected && player.getInventory().getItem(slot).isEmpty()
					&& !InventoryManager.isSlotLockedByOther(OWNER, HOTBAR_MENU_SLOT_START + slot)) {
				return slot;
			}
		}

		return -1;
	}

	/**
	 * Returns the hotbar slot that receives a pulled bottle stack: a free
	 * hotbar slot first, or the chosen full-hotbar slot when no slot is free.
	 */
	private int findPullHotbarSlot(LocalPlayer player) {
		int emptySlot = this.findEmptyHotbarSlot(player);

		if (emptySlot >= 0) {
			return emptySlot;
		}

		int chosenSlot = this.chosenFullHotbarSlot();

		if (chosenSlot < 0 || InventoryManager.isSlotLockedByOther(OWNER, HOTBAR_MENU_SLOT_START + chosenSlot)) {
			return -1;
		}

		ItemStack stack = player.getInventory().getItem(chosenSlot);

		if (!stack.isEmpty() && stack.is(Items.EXPERIENCE_BOTTLE)) {
			return -1;
		}

		return chosenSlot;
	}

	/** Hotbar index chosen for a full-hotbar swap, or -1 for Empty Slot Only. */
	private int chosenFullHotbarSlot() {
		int index = PULL_SLOT_MODES.indexOf(this.pullHotbarSlot.get());
		return index <= 0 ? -1 : index - 1;
	}

	/**
	 * Moves a bottle stack from the main inventory into an empty hotbar slot, or
	 * swaps it with the chosen full-hotbar slot when no slot is free, through
	 * the shared inventory task system. Returns true when the request started or
	 * is waiting for another inventory task or a higher-priority hotbar owner;
	 * false means no usable bottle remains.
	 */
	private boolean tryPullBottle(LocalPlayer player) {
		if (!(player.containerMenu instanceof InventoryMenu)) {
			return false;
		}

		int sourceSlot = this.findInventoryBottleSlot(player);

		if (sourceSlot < 0) {
			return false;
		}

		int destSlot = this.findPullHotbarSlot(player);

		if (destSlot < 0) {
			return false;
		}

		if (!InventoryManager.isTaskReady(OWNER, InventoryManager.PRIORITY_AUTO_MEND)) {
			return true;
		}

		if (!InventoryManager.selectHotbar(OWNER, InventoryManager.PRIORITY_AUTO_MEND, destSlot,
				this.autoSwitchBack.get())) {
			return true;
		}

		if (!InventoryManager.ownsHotbar(OWNER) || player.getInventory().getSelectedSlot() != destSlot) {
			this.freezeInteraction(player);
			return true;
		}

		if (InventoryManager.requestSwap(OWNER, InventoryManager.PRIORITY_AUTO_MEND, sourceSlot,
				HOTBAR_MENU_SLOT_START + destSlot, Items.EXPERIENCE_BOTTLE)) {
			return true;
		}

		this.freezeInteraction(player);
		return false;
	}

	private float throwPitchValue() {
		return (float) Math.clamp(this.throwPitch.get(), 0.0, 90.0);
	}

	private int throwDelayTicks() {
		return (int) Math.round(this.throwDelay.get());
	}

	/** True when the player stands on the ground and is not flying, gliding or riding. */
	private static boolean isGrounded(LocalPlayer player) {
		return player.onGround() && !player.isPassenger() && !player.getAbilities().flying && !player.isFallFlying();
	}
}
