package com.example.customclient.mod.builtin;

import com.example.customclient.conflict.ConflictGroup;

import java.util.List;

import com.example.customclient.CustomClient;
import com.example.customclient.combat.AttackEvents;
import com.example.customclient.combat.CombatTargets;
import com.example.customclient.mod.ModManager;
import com.example.customclient.inventory.InventoryManager;
import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.setting.BooleanSetting;
import com.example.customclient.setting.ModeSetting;
import com.example.customclient.setting.ModuleEnabledSetting;
import com.example.customclient.setting.NumberSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;

/**
 * Breach Swap: switches between a Density Mace and a Breach Mace based on the
 * target's armor and your fall distance.
 *
 * <p>The module scans hotbar slots 0 to 8 for Maces with the game's Density or
 * Breach enchantment component ({@code DataComponents.ENCHANTMENTS}). When more
 * than one Mace has the same enchantment, it uses the highest enchantment
 * level, and on a tie it keeps the slot you already have selected. A Mace that
 * has both enchantments works as both types. Maces with neither enchantment
 * are ignored.
 *
 * <p>Priority Mode picks the Mace type. Auto uses Density when your fall
 * distance is at or above Density Min Fall Distance. Below that distance, Auto
 * uses Breach when the target's effective armor is at or above Breach Armor
 * Threshold, and Density otherwise. Effective armor is the target's armor
 * points plus half of its armor toughness. Prefer Breach always picks a Breach
 * Mace when one is present, and Prefer Density always picks a Density Mace
 * when one is present. When the preferred Mace type is missing, the other
 * type is used.
 *
 * <p>On an outgoing attack, the module takes the hotbar through
 * {@link InventoryManager} at priority {@code PRIORITY_BREACH_SWAP} and selects
 * the chosen Mace before the carried-item packet and the attack packet go out,
 * so the hit uses that Mace. While you are falling with a valid target under
 * your crosshair or in front of you inside 8 blocks, the module also selects
 * the chosen Mace before you attack, and switches Maces when your fall
 * distance or the target's armor changes the choice. With Restore Previous
 * Slot on, the previous slot comes back at the end of the hit tick and when
 * the falling swap ends. With it off, the chosen Mace stays in your hand. A
 * manual slot pick is respected; the falling pre-swap does not take the hotbar
 * again for that same target until you attack or the target changes.
 *
 * <p>Target Filter limits targets to Players Only (other players) or All
 * Entities (players, mobs, animals and other living entities). If no Density
 * or Breach Mace is in the hotbar, the attack or fall goes on with no swap. When
 * Stun Slam can handle the blocking target (it is on, has an axe and a Mace,
 * and passes its own target and falling checks), Breach Swap yields both the
 * falling pre-swap and the attack to Stun Slam, so the shield-break hit stays
 * the axe hit. Because Breach Swap listens before Stun Slam, yielding releases
 * its own hold before Stun Slam selects the axe. Death, a loading overlay, an
 * open screen, a missing Mace, a higher-priority hotbar owner or disabling the
 * module ends the hold safely without overwriting a manual slot change. All
 * settings use the normal {@link ClientMod} settings and are saved in the
 * config.
 */
public final class BreachSwapMod extends ClientMod {
	public static final String ID = "breach_swap";

	public static final String PRIORITY_AUTO = "Auto";
	public static final String PRIORITY_PREFER_BREACH = "Prefer Breach";
	public static final String PRIORITY_PREFER_DENSITY = "Prefer Density";
	public static final String TARGET_PLAYERS_ONLY = "Players Only";
	public static final String TARGET_ALL_ENTITIES = "All Entities";

	private static final String OWNER = ID;
	private static final String GROUP_GENERAL = "General";
	private static final String GROUP_TARGET = "Target";
	private static final int HOTBAR_SLOTS = 9;
	/** Menu slot offset of hotbar slot 0 in the player inventory menu. */
	private static final int HOTBAR_MENU_SLOT_START = 36;
	/** Range in blocks for finding a target while falling toward it. */
	private static final double FALL_TARGET_RANGE = 8.0;
	/** Half of armor toughness counts toward effective armor. */
	private static final double TOUGHNESS_WEIGHT = 0.5;

	private final ModuleEnabledSetting enabledSetting = this.add(new ModuleEnabledSetting(
			"enabled", "Enable Breach Swap",
			"Turn Breach Swap on or off. The card header, the mod row and the hotkey switch the same thing.",
			this::isEnabled, this::setEnabled), GROUP_GENERAL);
	private final ModeSetting priorityMode = this.add(new ModeSetting(
			"priority_mode", "Priority Mode",
			"Which Mace to pick when both types are in your hotbar. Auto uses Density Min Fall Distance and "
					+ "Breach Armor Threshold. Prefer Breach picks Breach even on light targets or high falls. "
					+ "Prefer Density picks Density even on armored targets or low falls. If the preferred Mace "
					+ "is missing, the other Mace is used.",
			List.of(PRIORITY_AUTO, PRIORITY_PREFER_BREACH, PRIORITY_PREFER_DENSITY), PRIORITY_AUTO), GROUP_GENERAL);
	private final NumberSetting densityMinFallDistance = this.add(new NumberSetting(
			"density_min_fall_distance", "Density Min Fall Distance",
			"Fall distance in blocks at or above which Auto mode picks Density when both Mace types are in "
					+ "your hotbar. Below this distance, Auto picks Breach for targets at or above Breach Armor "
					+ "Threshold and Density for other targets. Set to 0 to use Density at any fall distance.",
			0.0, 20.0, 0.5, 4.0, " blocks"), GROUP_GENERAL);
	private final NumberSetting breachArmorThreshold = this.add(new NumberSetting(
			"breach_armor_threshold", "Breach Armor Threshold",
			"Effective armor at or above which Auto mode picks Breach below Density Min Fall Distance when both "
					+ "Mace types are in your hotbar. Effective armor is the target's armor points plus half of "
					+ "its armor toughness. 0 treats every target as heavily armored.",
			0.0, 30.0, 0.5, 15.0, " armor"), GROUP_GENERAL);
	private final BooleanSetting restorePreviousSlot = this.add(new BooleanSetting(
			"restore_previous_slot", "Restore Previous Slot",
			"Put your previous hotbar slot back after an attack and when a falling swap ends. When off, the "
					+ "chosen Mace stays in your hand. A manual slot change is always respected.",
			true), GROUP_GENERAL);
	private final ModeSetting targetFilter = this.add(new ModeSetting(
			"target_filter", "Target Filter",
			"Which attacked or targeted entities can start a swap: Players Only (other players) or All "
					+ "Entities (players, mobs, animals and other living entities). While falling, the module looks "
					+ "for a target under your crosshair or in front of you inside 8 blocks.",
			List.of(TARGET_PLAYERS_ONLY, TARGET_ALL_ENTITIES), TARGET_PLAYERS_ONLY), GROUP_TARGET);

	/** True while the module holds the hotbar with a Density or Breach Mace selected. */
	private boolean holding;
	/** Hotbar slot of the Mace selected for the current hold. */
	private int heldSlot = -1;
	/** True when the hold must release and restore at the end of the hit tick. */
	private boolean releaseAfterHit;
	/** Target id the falling pre-swap leaves alone after a manual slot pick. */
	private int suppressedTargetId = -1;

	public BreachSwapMod() {
		super(ID, "Breach Swap",
				"Switches between Density and Breach Maces based on fall distance and target armor.",
				ModCategory.MACE);
		this.addConflictGroups(ConflictGroup.BREACH_SWAP, ConflictGroup.MACE_SWAP);
		AttackEvents.register(this::onAttack);
	}

	@Override
	public void onEnable() {
		this.resetHold();
		this.suppressedTargetId = -1;
	}

	@Override
	public void onDisable() {
		this.resetHold();
		this.suppressedTargetId = -1;
		InventoryManager.onModDisabled(OWNER);
	}

	/**
	 * Called by {@link AttackEvents} at the start of every attack, before the
	 * carried-item packet and the attack packet go out. Selecting the chosen
	 * Mace here makes this hit use the right Mace for the attacked target and
	 * your current fall distance.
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

		if (!(target instanceof LivingEntity living) || !this.isValidTarget(player, living)) {
			return;
		}

		if (this.stunSlamWillHandle(player, living)) {
			if (this.holding) {
				this.resetHold();
			}

			return;
		}

		MaceSlots slots = this.findMaces(player, true);
		int slot = this.chooseSlot(slots, living, player);

		if (slot < 0) {
			if (this.holding) {
				this.resetHold();
			}

			return;
		}

		boolean restore = this.restorePreviousSlot.get();

		if (!this.takeHotbar(player, slot, restore)) {
			if (this.holding) {
				this.resetHold();
			}

			return;
		}

		this.suppressedTargetId = -1;
		this.releaseAfterHit = restore;
	}

	@Override
	public void onTick(Minecraft client) {
		if (ElytraMacingMod.isOrchestrating()) {
			this.resetHold();
			this.suppressedTargetId = -1;
			return;
		}

		LocalPlayer player = client.player;

		if (player == null || client.level == null || client.gameMode == null || client.options == null
				|| player.isDeadOrDying() || !player.isAlive() || player.isSpectator()) {
			this.resetHold();
			this.suppressedTargetId = -1;
			return;
		}

		if (client.getOverlay() != null || client.screen != null) {
			this.resetHold();
			return;
		}

		if (this.releaseAfterHit) {
			this.resetHold();
			return;
		}

		if (!isFalling(player)) {
			this.resetHold();
			this.suppressedTargetId = -1;
			return;
		}

		LivingEntity target = CombatTargets.findCrosshairOrFrontTarget(client, player, FALL_TARGET_RANGE,
				this::passesTargetFilter);

		if (target == null) {
			this.resetHold();
			this.suppressedTargetId = -1;
			return;
		}

		if (this.stunSlamWillHandle(player, target)) {
			this.resetHold();
			return;
		}

		if (target.getId() != this.suppressedTargetId) {
			this.suppressedTargetId = -1;
		}

		if (target.getId() == this.suppressedTargetId) {
			this.resetHold();
			return;
		}

		if (this.holding) {
			int selected = player.getInventory().getSelectedSlot();
			boolean owns = InventoryManager.ownsHotbar(OWNER);
			boolean manualPick = !owns && InventoryManager.getHotbarOwner() == null && selected != this.heldSlot;

			if (!owns || selected != this.heldSlot || !player.getMainHandItem().is(Items.MACE)
					|| !hasMaceEnchantment(player.getMainHandItem())) {
				this.resetHold();

				if (manualPick) {
					// The player picked another slot by hand: leave this target alone while it stays selected.
					this.suppressedTargetId = target.getId();
				}

				return;
			}
		}

		MaceSlots slots = this.findMaces(player, true);
		int slot = this.chooseSlot(slots, target, player);

		if (slot < 0) {
			this.resetHold();
			return;
		}

		boolean restore = this.restorePreviousSlot.get();

		if (!this.takeHotbar(player, slot, restore)) {
			if (this.holding) {
				this.resetHold();
			}
		}
	}

	/**
	 * Selects the requested hotbar slot through the shared manager and checks
	 * that the module owns it with an enchanted Mace in hand. On a failed check
	 * it releases its ownership and returns false.
	 */
	private boolean takeHotbar(LocalPlayer player, int slot, boolean restore) {
		if (!InventoryManager.selectHotbar(OWNER, InventoryManager.PRIORITY_BREACH_SWAP, slot, restore)) {
			return false;
		}

		if (!InventoryManager.ownsHotbar(OWNER) || player.getInventory().getSelectedSlot() != slot
				|| !player.getMainHandItem().is(Items.MACE) || !hasMaceEnchantment(player.getMainHandItem())) {
			InventoryManager.releaseHotbar(OWNER);
			return false;
		}

		this.holding = true;
		this.heldSlot = slot;
		return true;
	}

	/** Picks the hotbar slot for the target and current fall distance, or -1 when no Mace fits. */
	private int chooseSlot(MaceSlots slots, LivingEntity target, LocalPlayer player) {
		if (slots.densitySlot() < 0 && slots.breachSlot() < 0) {
			return -1;
		}

		if (slots.densitySlot() == slots.breachSlot()) {
			// One Mace has both enchantments.
			return slots.densitySlot();
		}

		String mode = this.priorityMode.get();

		if (PRIORITY_PREFER_BREACH.equals(mode)) {
			return slots.breachSlot() >= 0 ? slots.breachSlot() : slots.densitySlot();
		}

		if (PRIORITY_PREFER_DENSITY.equals(mode)) {
			return slots.densitySlot() >= 0 ? slots.densitySlot() : slots.breachSlot();
		}

		boolean highFall = player.fallDistance >= this.densityMinFallDistance.get();

		if (highFall) {
			return slots.densitySlot() >= 0 ? slots.densitySlot() : slots.breachSlot();
		}

		boolean heavyArmor = effectiveArmor(target) >= this.breachArmorThreshold.get();

		if (heavyArmor) {
			return slots.breachSlot() >= 0 ? slots.breachSlot() : slots.densitySlot();
		}

		return slots.densitySlot() >= 0 ? slots.densitySlot() : slots.breachSlot();
	}

	/**
	 * Finds the best Density Mace and the best Breach Mace in hotbar slots 0 to
	 * 8. The selected slot wins ties; otherwise the highest enchantment level
	 * wins, then the lower slot index. Slots locked by another hotbar owner are
	 * skipped.
	 */
	private MaceSlots findMaces(LocalPlayer player, boolean respectLocks) {
		int selected = player.getInventory().getSelectedSlot();
		int densitySlot = -1;
		int densityLevel = 0;
		int breachSlot = -1;
		int breachLevel = 0;

		if (!respectLocks || !InventoryManager.isSlotLockedByOther(OWNER, HOTBAR_MENU_SLOT_START + selected)) {
			ItemStack stack = player.getInventory().getItem(selected);
			int density = enchantmentLevel(stack, Enchantments.DENSITY);
			int breach = enchantmentLevel(stack, Enchantments.BREACH);

			if (density > 0) {
				densitySlot = selected;
				densityLevel = density;
			}

			if (breach > 0) {
				breachSlot = selected;
				breachLevel = breach;
			}
		}

		for (int slot = 0; slot < HOTBAR_SLOTS; slot++) {
			if (slot == selected || (respectLocks && InventoryManager.isSlotLockedByOther(OWNER, HOTBAR_MENU_SLOT_START + slot))) {
				continue;
			}

			ItemStack stack = player.getInventory().getItem(slot);
			int density = enchantmentLevel(stack, Enchantments.DENSITY);
			int breach = enchantmentLevel(stack, Enchantments.BREACH);

			if (density > densityLevel) {
				densitySlot = slot;
				densityLevel = density;
			}

			if (breach > breachLevel) {
				breachSlot = slot;
				breachLevel = breach;
			}
		}

		return new MaceSlots(densitySlot, breachSlot);
	}

	/** Level of one enchantment in the Mace's enchantment component, or 0 when absent. */
	private static int enchantmentLevel(ItemStack stack, ResourceKey<Enchantment> enchantment) {
		if (stack.isEmpty() || !stack.is(Items.MACE)) {
			return 0;
		}

		for (var entry : stack.getEnchantments().entrySet()) {
			if (entry.getKey().is(enchantment)) {
				return Math.max(0, entry.getIntValue());
			}
		}

		return 0;
	}

	private static boolean hasMaceEnchantment(ItemStack stack) {
		return enchantmentLevel(stack, Enchantments.DENSITY) > 0
				|| enchantmentLevel(stack, Enchantments.BREACH) > 0;
	}

	/** Target armor points plus half of armor toughness. */
	private static double effectiveArmor(LivingEntity target) {
		double armor = Math.max(0.0, target.getAttributeValue(Attributes.ARMOR));
		double toughness = Math.max(0.0, target.getAttributeValue(Attributes.ARMOR_TOUGHNESS));
		return armor + toughness * TOUGHNESS_WEIGHT;
	}

	/** True when the target passes the selected Target Filter. */
	private boolean passesTargetFilter(LivingEntity living) {
		return !TARGET_PLAYERS_ONLY.equals(this.targetFilter.get()) || living instanceof Player;
	}

	/** True when the target is a valid living target and passes Target Filter. */
	private boolean isValidTarget(LocalPlayer player, LivingEntity living) {
		return CombatTargets.isValidTarget(player, living) && this.passesTargetFilter(living);
	}

	/** Cancels the standalone hold when a coordinated dive takes over. */
	public void yieldForOrchestration() {
		this.resetHold();
		this.suppressedTargetId = -1;
	}

	/**
	 * Lock-free Mace choice for the Elytra Macing coordinator, or -1 when no
	 * Density or Breach Mace fits the target and fall distance.
	 */
	public int orchestratedMaceSlot(LocalPlayer player, LivingEntity target) {
		if (player == null || target == null) {
			return -1;
		}

		return this.chooseSlot(this.findMaces(player, false), target, player);
	}

	/**
	 * True when Stun Slam can handle this blocking target. Breach Swap yields so
	 * Stun Slam can select its axe and keep the shield-break hit.
	 */
	private boolean stunSlamWillHandle(LocalPlayer player, LivingEntity target) {
		ModManager manager = CustomClient.getModManager();
		return manager != null && manager.getMod(StunSlamMod.ID) instanceof StunSlamMod stun
				&& stun.handlesBlockingTarget(player, target);
	}

	private static boolean isFalling(LocalPlayer player) {
		return !player.onGround() && player.fallDistance > 0.0;
	}

	/** Ends the hold and releases the hotbar, restoring the previous slot when requested. */
	private void resetHold() {
		this.holding = false;
		this.heldSlot = -1;
		this.releaseAfterHit = false;
		InventoryManager.releaseHotbar(OWNER);
	}

	private boolean canWork(Minecraft client, LocalPlayer player) {
		return player != null && client.player == player && client.level != null && client.gameMode != null
				&& client.options != null && client.screen == null && client.getOverlay() == null
				&& !player.isDeadOrDying() && player.isAlive() && !player.isSpectator();
	}

	private record MaceSlots(int densitySlot, int breachSlot) {
	}
}
