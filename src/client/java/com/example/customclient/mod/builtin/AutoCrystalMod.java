package com.example.customclient.mod.builtin;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.example.customclient.combat.CombatTargets;
import com.example.customclient.combat.PlacementSupport;
import com.example.customclient.conflict.ConflictGroup;
import com.example.customclient.conflict.RotationLock;
import com.example.customclient.inventory.InventoryManager;
import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.FriendHandling;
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
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.CombatRules;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * AutoCrystal: automatic End Crystal placement, detonation and explosion damage estimation.
 *
 * <p><b>Step 1, placement:</b> the module looks for a nearby living target
 * and scans Obsidian and Bedrock blocks around you inside Place Range. A base
 * is valid when the two blocks above it are air (the space of the 2 block
 * tall crystal), the 1x2x1 vanilla placement column above the base is free
 * of entities, the base is inside the server interaction range and world
 * border, and the optional ray check from your eyes to the base top is not
 * blocked by another block. Valid bases are ranked by estimated target damage
 * minus self damage (see Step 3), with distance as a tie-breaker. When ready,
 * the module finds End Crystals in hotbar slots 0 to 8. With Auto Switch on,
 * it claims the hotbar through
 * {@link InventoryManager}, which uses the Conflict Manager's HotbarLock,
 * switches to the crystal slot and verifies the held item before using it on
 * the base. With Restore Previous Slot on, the old slot returns right after
 * the placement; with it off, the crystal slot stays selected. With Auto
 * Switch off, the module only places while End Crystals are already in your
 * main hand. Placement uses Minecraft's own {@code MultiPlayerGameMode.useItemOn}
 * path. Place Delay waits the chosen number of ticks after a successful
 * placement, and a short guard skips a base that was just used until its new
 * crystal appears.
 *
 * <p><b>Step 2, detonation:</b> every active tick the module scans the client
 * level for living End Crystals inside Break Range, including crystals that
 * were just placed. It ranks crystals by estimated target damage minus self
 * damage (see Step 3), with distance as a tie-breaker. With All Entities and
 * no living target, lower self damage comes first, then distance to you.
 * Before aiming, it claims rotation control through the Conflict Manager's
 * {@link RotationLock}; if another module with a higher rotation priority owns
 * the lock, the player's rotation is left alone. It then sends one normal
 * attack through {@code MultiPlayerGameMode.attack} and plays a local arm
 * swing. Before sending the attack it checks the same minimum attack charge
 * rule the server uses for the held item, so a charged weapon such as a Mace
 * waits instead of sending a packet the server would reject. Break Delay
 * waits the chosen ticks after an attack before the next attack, and a
 * just-attacked crystal is skipped until it disappears, with a long safety
 * timeout in case it never leaves, so no duplicate attack packets go out
 * while the server removes the crystal. The module never changes player
 * movement or input.
 *
 * <p><b>Step 3, explosion damage:</b> a public helper estimates the damage
 * of an End Crystal explosion at the crystal position
 * {@code (x + 0.5, y + 1.0, z + 0.5)}. It uses the vanilla crystal radius of
 * 6 blocks, distance falloff over 12 blocks, and the same block-collider ray
 * samples as the server to measure exposure through cover. It then applies
 * armor and armor toughness, Resistance present on the client entity, and
 * Protection and Blast Protection armor enchantments. Placement and
 * detonation estimate both the target damage and your own damage for each
 * candidate before choosing. Candidates are scored by target damage minus
 * self damage; ties go to higher target damage, lower self damage, then the
 * existing distance tie-breakers. A scan sorts candidates by target
 * proximity and stops after 24 candidates pass safety with ray exposure to
 * keep block scanning fast. Your own
 * Resistance is always known on the client. Vanilla does not sync mob effect
 * packets for other entities, so another entity's Resistance is included only
 * when the effect is present on its client entity. Absorption, creative or
 * invulnerable entities, and explosion-immune entities are not modeled.
 *
 * <p><b>Step 4, pre-attack safety:</b> every placement base and break crystal
 * must pass the safety checks before it can be selected. Estimated self
 * damage above Max Self Damage is always refused. Anti-Suicide refuses a
 * candidate when your health after the blast would be zero or below Min
 * Health After Blast; Allow Lethal If Holding Totem lets a Totem of Undying
 * bypass that health check when enabled, but never bypasses Max Self Damage.
 * For placement the totem must be in the offhand, because Auto Switch puts
 * the End Crystal in the main hand; a break keeps both hands unchanged, so
 * either hand counts. A candidate with a target also needs target damage of
 * at least Min Target Damage. A candidate is skipped when its blast could damage
 * a friend from the client friend list or a scoreboard teammate. Friends and
 * teammates are never chosen as targets. With All Entities and no living
 * target, Min Target Damage does not apply because there is no target to
 * damage; self safety and friend checks still apply.
 *
 * <p><b>Target Filter</b> applies to both placement and detonation: Players
 * Only accepts other players; All Entities accepts players, mobs, animals and
 * other living entities. All Entities is the default, and detonation also
 * breaks a crystal in Break Range when no living target exists in that mode.
 * <p><b>Step 5, settings and pause switches:</b> the master Enable AutoCrystal
 * switch sits at the top, and the behavior settings are grouped into
 * Placement & Breaking, Damage & Safety and Conditions. Pause in Menus (default
 * ON) pauses both features on every screen. Turn it off to let Pause in Chat
 * and Pause in Inventory decide alone. A loading overlay, death and Spectator
 * mode always pause both features at once. A pause releases our rotation lock
 * and hotbar ownership. Turning Enable Break off releases the rotation lock and
 * resets detonation state; disabling the module resets both placement and
 * detonation state. This module places and detonates crystals only; it does not
 * move the player, change movement input or attack non-crystal entities.
 *
 * <p><b>Step 6, Obsidian + Crystal Combo:</b> when enabled and no valid
 * Obsidian or Bedrock base is found, AutoCrystal scans for an air block with
 * a sturdy supporting face inside Obsidian Place Range; the planned crystal
 * position must also pass the normal crystal Place Range, clear-air, hitbox,
 * interaction-range and ray checks. Target, self and protected-entity damage
 * and the Step 4 safety checks run at the crystal position above the planned
 * block, treating that air cell as Obsidian for exposure rays. The combo swaps
 * to Obsidian through the shared HotbarLock when needed, places one Obsidian
 * block, waits Combo Step Delay ticks, then swaps to End Crystals and places a
 * crystal on the new base using the normal placement path. After placing the
 * crystal, the normal break logic waits Combo Step Delay ticks before
 * attacking it. The combo aborts cleanly and releases the hotbar if Obsidian
 * or End Crystals are missing, a screen opens, the target dies or leaves
 * range, or the placed block or base stops being valid. If a GUI or target
 * loss interrupts the post-crystal delay, the placed crystal is not detonated
 * until the interruption ends.
 */
public final class AutoCrystalMod extends ClientMod {
	public static final String ID = "auto_crystal";
	public static final String TARGET_PLAYERS_ONLY = "Players Only";
	public static final String TARGET_ALL_ENTITIES = "All Entities";

	private static final String OWNER = ID;
	private static final String GROUP_PLACEMENT = "Placement & Breaking";
	private static final String GROUP_DAMAGE = "Damage & Safety";
	private static final String GROUP_CONDITIONS = "Conditions";
	private static final int HOTBAR_SLOTS = 9;
	private static final int HOTBAR_MENU_SLOT_START = 36;
	/** Short guard that keeps one just-used base from being placed twice before the entity syncs. */
	private static final int PENDING_BASE_TICKS = 10;
	/** Wait after a failed local placement before trying again. */
	private static final int FAILURE_COOLDOWN_TICKS = 5;
	/**
	 * Safety timeout for a just-attacked crystal that never disappears. Normal
	 * removal clears the guard first; this only stops endless suppression if the
	 * server ignores the attack.
	 */
	private static final int PENDING_BREAK_TICKS = 100;
	/** Vanilla End Crystal explosion radius. */
	public static final float CRYSTAL_EXPLOSION_RADIUS = 6.0F;
	/** Cap on candidates that get the full ray-exposure damage estimate each scan. */
	private static final int MAX_DAMAGE_CANDIDATES = 24;
	private static final float DAMAGE_EPSILON = 1.0E-4F;

	// The master switch has no group title, so it shows at the top of the card.
	private final ModuleEnabledSetting enabledSetting = this.add(new ModuleEnabledSetting(
			"enabled", "Enable AutoCrystal",
			"Turn AutoCrystal on or off. The card header, the mod row and the hotkey switch the same thing.",
			this::isEnabled, this::setEnabled));

	// Settings must stay contiguous by group: the settings card starts a new section whenever the group changes.
	// ----- Placement & Breaking -----
	private final BooleanSetting enablePlace = this.add(new BooleanSetting(
			"enable_place", "Enable Place",
			"Allow automatic End Crystal placement. When off, AutoCrystal does not place and releases the hotbar.",
			true), GROUP_PLACEMENT);
	private final NumberSetting placeRange = this.add(new NumberSetting(
			"place_range", "Place Range",
			"Maximum distance in blocks from your eyes to the End Crystal spawn point. Only Obsidian and "
					+ "Bedrock bases inside this range are scanned.",
			1.0, 6.0, 0.5, 4.5, " blocks"), GROUP_PLACEMENT);
	private final NumberSetting placeDelay = this.add(new NumberSetting(
			"place_delay", "Place Delay",
			"Ticks to wait after a placed crystal before the next placement. 20 ticks = 1 second.",
			0.0, 20.0, 1.0, 4.0, " ticks"), GROUP_PLACEMENT);
	private final BooleanSetting raytraceCheck = this.add(new BooleanSetting(
			"raytrace_check", "Raytrace / Line-of-Sight Check",
			"Only place on a base when a block ray from your eyes to the base top is not blocked by another block.",
			true), GROUP_PLACEMENT);
	private final BooleanSetting autoSwitch = this.add(new BooleanSetting(
			"auto_switch", "Auto Switch",
			"Switch to End Crystals in your hotbar before a normal placement. When off, normal placement "
					+ "needs End Crystals in your hand. The Obsidian + Crystal Combo still swaps items through "
					+ "HotbarLock.",
			true), GROUP_PLACEMENT);
	private final BooleanSetting restorePreviousSlot = this.add(new BooleanSetting(
			"restore_previous_slot", "Restore Previous Slot",
			"Put your previous hotbar slot back after a placement when Auto Switch changed the slot. When off, "
					+ "the End Crystal slot stays selected.",
			true), GROUP_PLACEMENT);
	private final BooleanSetting enableBreak = this.add(new BooleanSetting(
			"enable_break", "Enable Break",
			"Allow automatic attacks on End Crystals inside Break Range. When off, AutoCrystal does not aim at "
					+ "or break crystals.",
			true), GROUP_PLACEMENT);
	private final NumberSetting breakRange = this.add(new NumberSetting(
			"break_range", "Break Range",
			"Maximum distance in blocks from your eyes to the center of an End Crystal. Only crystals inside "
					+ "this range are attacked.",
			1.0, 6.0, 0.5, 4.5, " blocks"), GROUP_PLACEMENT);
	private final NumberSetting breakDelay = this.add(new NumberSetting(
			"break_delay", "Break Delay",
			"Ticks to wait after one crystal attack before the next attack. 20 ticks = 1 second.",
			0.0, 20.0, 1.0, 4.0, " ticks"), GROUP_PLACEMENT);
	private final BooleanSetting comboEnabled = this.add(new BooleanSetting(
			"combo_enabled", "Enable Obsidian + Crystal Combo",
			"When no valid Obsidian or Bedrock base is near the target, place Obsidian on an air block with "
					+ "a sturdy supporting face, then place and detonate a crystal on it. Swaps items through HotbarLock.",
			false), GROUP_PLACEMENT);
	private final NumberSetting obsidianPlaceRange = this.add(new NumberSetting(
			"obsidian_place_range", "Obsidian Place Range",
			"Maximum distance in blocks from your eyes to the air block for the Obsidian step. The crystal "
					+ "on top must still be inside Place Range.",
			1.0, 6.0, 0.5, 4.5, " blocks"), GROUP_PLACEMENT);
	private final NumberSetting comboStepDelay = this.add(new NumberSetting(
			"combo_step_delay", "Combo Step Delay",
			"Ticks to wait between combo steps: after Obsidian before placing the crystal, and after the "
					+ "crystal before attacking it. 20 ticks = 1 second.",
			0.0, 20.0, 1.0, 2.0, " ticks"), GROUP_PLACEMENT);

	// ----- Damage & Safety -----
	private final NumberSetting minTargetDamage = this.add(new NumberSetting(
			"min_target_damage", "Min Target Damage",
			"Skip placement bases and break crystals when estimated target damage is below this value. "
					+ "When All Entities has no living target, this check is skipped. "
					+ "1 point is half a heart; 20 points is a full health bar.",
			0.0, 20.0, 0.5, 4.0, " damage"), GROUP_DAMAGE);
	private final NumberSetting maxSelfDamage = this.add(new NumberSetting(
			"max_self_damage", "Max Self Damage",
			"Never place or break a crystal when estimated self damage is above this value. "
					+ "This limit still applies while holding a Totem of Undying.",
			0.0, 20.0, 0.5, 10.0, " damage"), GROUP_DAMAGE);
	private final NumberSetting minHealthAfterBlast = this.add(new NumberSetting(
			"min_health_after_blast", "Min Health After Blast",
			"Anti-Suicide: refuse a placement or break when estimated self damage would leave you with less "
					+ "health than this value, or kill you.",
			0.0, 20.0, 0.5, 4.0, " health"), GROUP_DAMAGE);
	private final BooleanSetting allowLethalIfHoldingTotem = this.add(new BooleanSetting(
			"allow_lethal_if_holding_totem", "Allow Lethal If Holding Totem",
			"Allow a placement or break that would drop you below Min Health After Blast or kill you when you "
					+ "hold a Totem of Undying in your offhand (placement) or either hand (break). "
					+ "Does not bypass Max Self Damage.",
			false), GROUP_DAMAGE);

	// ----- Conditions -----
	private final ModeSetting targetFilter = this.add(new ModeSetting(
			"target_filter", "Target Filter",
			"Which living entities count as a target for placement and detonation: Players Only (other players) "
					+ "or All Entities (players, mobs, animals and other living entities).",
			List.of(TARGET_PLAYERS_ONLY, TARGET_ALL_ENTITIES), TARGET_ALL_ENTITIES), GROUP_CONDITIONS);
	private final BooleanSetting pauseInventory = this.add(new BooleanSetting(
			"pause_inventory", "Pause in Inventory",
			"Pause while your inventory or a container (chest, furnace and so on) is open. Pause in Menus also "
					+ "stops AutoCrystal on this screen when it is on.",
			true), GROUP_CONDITIONS);
	private final BooleanSetting pauseChat = this.add(new BooleanSetting(
			"pause_in_chat", "Pause in Chat",
			"Pause while the chat screen is open. Pause in Menus also stops AutoCrystal on this screen when it "
					+ "is on.",
			true), GROUP_CONDITIONS);
	private final BooleanSetting pauseMenus = this.add(new BooleanSetting(
			"pause_in_menus", "Pause in Menus",
			"Pause while any menu is open, including chat and the inventory. Turn off to let Pause in Chat and "
					+ "Pause in Inventory decide alone.",
			true), GROUP_CONDITIONS);

	/** Ticks left before another placement may start. */
	private int placeCooldown;
	/** Base used by the last successful placement, skipped until its crystal appears or the guard ends. */
	private BlockPos pendingBase;
	private int pendingTicks;
	/** Ticks left before another crystal attack may start. */
	private int breakCooldown;
	/** Air base chosen for the Obsidian step, while the combo waits for its crystal step. */
	private BlockPos comboBase;
	/** Target watched during the combo; the combo aborts when it dies or leaves target range. */
	private LivingEntity comboTarget;
	/** Ticks left before the waiting combo may place its crystal. */
	private int comboDelay;
	/** Ticks left before the break logic may attack the crystal placed by a combo. */
	private int comboDetonateDelay;
	/** True while the crystal just placed by a combo waits for the break logic; blocks a second combo. */
	private boolean comboDetonationPending;
	/** Base of the crystal placed by the pending combo, kept for abort checks. */
	private BlockPos comboPlacedBase;
	/** Base and target of a combo crystal abandoned by a GUI or target loss. */
	private BlockPos comboAbandonedBase;
	private LivingEntity comboAbandonedTarget;
	/** Crystal used by the last attack, skipped until it disappears or the guard ends. */
	private EndCrystal pendingBreakCrystal;
	private int pendingBreakTicks;
	/** Player this state belongs to. */
	private LocalPlayer trackedPlayer;

	public AutoCrystalMod() {
		super(ID, "AutoCrystal",
				"Automatically places End Crystals on Obsidian and Bedrock near a target and detonates crystals in range.",
				ModCategory.COMBAT);
		this.addConflictGroups(ConflictGroup.CRYSTAL_AUTOMATION, ConflictGroup.ROTATION_CONTROL);
	}

	@Override
	public void onEnable() {
		this.resetState();
	}

	@Override
	public void onDisable() {
		this.resetState();
		RotationLock.release(OWNER);
		InventoryManager.onModDisabled(OWNER);
	}

	@Override
	protected void onSettingChanged(Setting<?> setting) {
		if (setting == this.enableBreak && !this.enableBreak.get()) {
			this.resetBreakState();
			RotationLock.release(OWNER);
		}

		if ((setting == this.comboEnabled && !this.comboEnabled.get())
				|| (setting == this.enablePlace && !this.enablePlace.get())) {
			this.abortCombo();
		}
	}

	@Override
	public void onTick(Minecraft client) {
		// Placement cooldown keeps counting like in Step 1.
		if (this.placeCooldown > 0) {
			this.placeCooldown--;
		}

		if (this.comboDelay > 0) {
			this.comboDelay--;
		}

		this.updatePendingBase(client);

		LocalPlayer player = client.player;

		if (player == null || client.level == null || client.gameMode == null || client.options == null) {
			this.resetState();
			return;
		}

		if (this.trackedPlayer != player) {
			this.resetState();
			this.trackedPlayer = player;
		}

		// Pause both features at once on a configured screen, loading overlay, death or Spectator mode.
		if (!this.isEnabled() || this.pausesForScreen(client.screen) || client.getOverlay() != null
				|| player.isDeadOrDying() || !player.isAlive() || player.isSpectator()) {
			if (this.comboAbandonedBase != null) {
				// Keep the waiting combo crystal guarded while the interruption lasts.
				this.clearComboPlan();
				InventoryManager.releaseHotbar(OWNER);
			} else if (this.comboDetonationPending) {
				this.abandonComboDetonation();
			} else {
				this.abortCombo();
			}

			RotationLock.release(OWNER);
			return;
		}

		// The combo detonation delay freezes while paused; it resets when Enable Break is off.
		if (this.comboDetonateDelay > 0) {
			this.comboDetonateDelay--;
		}

		// Detonation timers freeze while paused; they also reset when Enable Break is off.
		if (this.breakCooldown > 0) {
			this.breakCooldown--;
		}

		this.updatePendingBreak(client);

		this.tickPlacement(client, player);
		this.tickBreak(client, player);
	}

	/**
	 * True when the open screen is set to pause. With the default switches,
	 * every screen pauses. When Pause in Menus is off, Pause in Chat and Pause
	 * in Inventory decide alone. The loading overlay, death and Spectator mode
	 * pause separately in onTick.
	 */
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

	// ----- Step 1: automatic placement. -----

	/**
	 * Runs the placement feature for this tick. Placement has its own Enable
	 * Place switch, so detonation can still run while placement is off.
	 */
	private void tickPlacement(Minecraft client, LocalPlayer player) {
		if (!this.enablePlace.get() || player.isPassenger()) {
			this.abortCombo();
			return;
		}

		if (this.comboBase != null) {
			if (client.screen != null || !this.comboEnabled.get()) {
				this.abortCombo();
				return;
			}

			this.tickActiveCombo(client, player);
			return;
		}

		if (this.comboDetonationPending) {
			if (this.shouldAbortComboDetonation(client, player)) {
				this.abandonComboDetonation();
			} else {
				InventoryManager.releaseHotbar(OWNER);
			}
			return;
		}

		if (this.placeCooldown > 0) {
			return;
		}

		double range = this.placeRange.get();
		LivingEntity target = this.findTarget(client, player, Math.max(8.0, range + 4.0));

		if (target == null) {
			InventoryManager.releaseHotbar(OWNER);
			return;
		}

		BlockPos base = this.findBestBase(client, player, target, range);

		if (base != null) {
			this.tryPlace(client, player, base);
			return;
		}

		// Do not start a combo while a crystal is pending, nearby, or waiting to
		// disappear; the old base looks empty during those ticks and would leave
		// an orphan obsidian.
		if (!this.comboEnabled.get() || client.screen != null || this.pendingBreakCrystal != null
				|| (this.pendingBase != null && this.pendingTicks > 0) || this.hasCrystalOnBase(client, player)
				|| !this.hasComboItems(player)) {
			InventoryManager.releaseHotbar(OWNER);
			return;
		}

		ComboCandidate combo = this.findBestComboBase(client, player, target, range);

		if (combo == null) {
			InventoryManager.releaseHotbar(OWNER);
			return;
		}

		if (!this.tryPlaceObsidian(client, player, combo)) {
			InventoryManager.releaseHotbar(OWNER);
			this.placeCooldown = FAILURE_COOLDOWN_TICKS;
			return;
		}

		this.comboBase = combo.base();
		this.comboTarget = target;
		this.comboDelay = this.comboStepDelayTicks();
	}

	/**
	 * Advances a combo that already placed its Obsidian. The next step places
	 * the crystal on that exact base after Combo Step Delay, but only while the
	 * target, the crystal items and the base still pass the normal checks.
	 */
	private void tickActiveCombo(Minecraft client, LocalPlayer player) {
		if (client.screen != null || this.comboBase == null
				|| !this.isComboTargetInRange(player, this.comboTarget)) {
			this.abortCombo();
			return;
		}

		if (this.comboDelay > 0) {
			return;
		}

		if (client.level == null || client.gameMode == null
				|| this.findComboSlot(player, Items.END_CRYSTAL) < 0) {
			this.abortCombo();
			return;
		}

		BlockPos base = this.comboBase;

		if (!this.isActiveComboBaseValid(client, player, base)) {
			this.abortCombo();
			return;
		}

		boolean placed = this.tryPlace(client, player, base, true);
		// Keep comboTarget while the placed crystal waits; a GUI or target loss
		// during the delay must still abort the pending detonation.
		this.comboBase = null;
		this.comboDelay = 0;

		if (placed) {
			this.comboDetonateDelay = this.comboStepDelayTicks();
			this.comboDetonationPending = true;
			this.comboPlacedBase = base;
		} else {
			this.comboTarget = null;
			InventoryManager.releaseHotbar(OWNER);
		}
	}

	private boolean isComboTargetInRange(LocalPlayer player, LivingEntity target) {
		if (target == null || !this.isValidTarget(player, target)) {
			return false;
		}

		double range = Math.max(8.0, this.placeRange.get() + 4.0);
		return player.distanceToSqr(target) <= range * range + 1.0E-6;
	}

	/** True when a placed combo crystal must stop waiting because of a screen, setting or target loss. */
	private boolean shouldAbortComboDetonation(Minecraft client, LocalPlayer player) {
		return client.screen != null || !this.comboEnabled.get()
				|| !this.isComboTargetInRange(player, this.comboTarget);
	}

	/**
	 * Stops a waiting combo after its crystal was placed. The crystal base and
	 * target stay guarded so the break logic does not detonate it while the GUI
	 * is open or the target is out of range.
	 */
	private void abandonComboDetonation() {
		boolean pending = this.comboDetonationPending;
		BlockPos base = this.comboPlacedBase;
		LivingEntity target = this.comboTarget;
		this.abortCombo();

		if (pending && base != null) {
			this.comboAbandonedBase = base;
			this.comboAbandonedTarget = target;
		}
	}

	/** Checks the Obsidian base again with the real block in place before the crystal step. */
	private boolean isActiveComboBaseValid(Minecraft client, LocalPlayer player, BlockPos base) {
		Level level = client.level;

		if (level == null || base == null || this.comboTarget == null
				|| !level.getBlockState(base).is(Blocks.OBSIDIAN)) {
			return false;
		}

		double range = this.placeRange.get();
		Vec3 eye = player.getEyePosition();

		if (!this.isValidCrystalBase(level, player, eye, base, range * range + 1.0E-6)) {
			return false;
		}

		Vec3 center = new Vec3(base.getX() + 0.5, base.getY() + 1.0, base.getZ() + 0.5);
		float targetDamage = estimateExplosionDamageAt(level, this.comboTarget, center);
		float selfDamage = estimateExplosionDamageAt(level, player, center);
		List<LivingEntity> protectedEntities = findProtectedEntities(level, player, range);
		return this.passesSafetyChecks(level, player, this.comboTarget, center, targetDamage, selfDamage,
				protectedEntities, true);
	}

	/**
	 * Places one crystal on the chosen base. Uses the shared hotbar manager
	 * and HotbarLock when a slot switch is needed and always releases the
	 * hotbar after the attempt, so a failed or successful placement cannot
	 * leave the slot locked or out of sync.
	 */
	private void tryPlace(Minecraft client, LocalPlayer player, BlockPos base) {
		this.tryPlace(client, player, base, false);
	}

	/**
	 * Places one crystal. Combo steps find a crystal in any hotbar slot and
	 * always swap through HotbarLock; normal placement keeps the Auto Switch
	 * rule. Every path releases the hotbar and checks the held item and slot.
	 */
	private boolean tryPlace(Minecraft client, LocalPlayer player, BlockPos base, boolean comboStep) {
		int selected = player.getInventory().getSelectedSlot();
		int crystalSlot = comboStep ? this.findComboSlot(player, Items.END_CRYSTAL)
				: this.findCrystalSlot(player);

		if (crystalSlot < 0) {
			InventoryManager.releaseHotbar(OWNER);
			return false;
		}

		if (crystalSlot != selected) {
			if (!comboStep && !this.autoSwitch.get()) {
				InventoryManager.releaseHotbar(OWNER);
				return false;
			}

			if (!InventoryManager.selectHotbar(OWNER, InventoryManager.PRIORITY_AUTO_CRYSTAL, crystalSlot,
					this.restorePreviousSlot.get())) {
				return false;
			}

			if (!InventoryManager.ownsHotbar(OWNER) || player.getInventory().getSelectedSlot() != crystalSlot
					|| !player.getMainHandItem().is(Items.END_CRYSTAL)) {
				InventoryManager.releaseHotbar(OWNER);
				return false;
			}
		}

		if (!player.getMainHandItem().is(Items.END_CRYSTAL) || client.gameMode == null || client.level == null) {
			InventoryManager.releaseHotbar(OWNER);
			return false;
		}

		// Click the top face of the base. The server checks that the hit point is inside the block.
		Vec3 hitVec = new Vec3(base.getX() + 0.5, base.getY() + 1.0, base.getZ() + 0.5);
		BlockHitResult hit = new BlockHitResult(hitVec, Direction.UP, base, false);
		InteractionResult result;

		try {
			result = client.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit);
		} finally {
			InventoryManager.releaseHotbar(OWNER);
		}

		if (result.consumesAction()) {
			client.gameRenderer.itemInHandRenderer.itemUsed(InteractionHand.MAIN_HAND);
			player.swing(InteractionHand.MAIN_HAND);
			this.placeCooldown = this.placeDelayTicks();
			this.pendingBase = base;
			this.pendingTicks = PENDING_BASE_TICKS;
			return true;
		}

		this.placeCooldown = FAILURE_COOLDOWN_TICKS;
		return false;
	}

	/**
	 * Swaps to Obsidian through HotbarLock and clicks the chosen supporting
	 * face. The hotbar is always released afterwards, and the slot and held
	 * item are verified before the click so a swap cannot desync.
	 */
	private boolean tryPlaceObsidian(Minecraft client, LocalPlayer player, ComboCandidate combo) {
		int obsidianSlot = this.findComboSlot(player, Items.OBSIDIAN);

		if (obsidianSlot < 0 || client.gameMode == null || client.level == null) {
			InventoryManager.releaseHotbar(OWNER);
			return false;
		}

		int selected = player.getInventory().getSelectedSlot();

		if (obsidianSlot != selected) {
			if (!InventoryManager.selectHotbar(OWNER, InventoryManager.PRIORITY_AUTO_CRYSTAL, obsidianSlot,
					this.restorePreviousSlot.get())) {
				return false;
			}

			if (!InventoryManager.ownsHotbar(OWNER) || player.getInventory().getSelectedSlot() != obsidianSlot
					|| !player.getMainHandItem().is(Items.OBSIDIAN)) {
				InventoryManager.releaseHotbar(OWNER);
				return false;
			}
		}

		if (!player.getMainHandItem().is(Items.OBSIDIAN)) {
			InventoryManager.releaseHotbar(OWNER);
			return false;
		}

		BlockHitResult hit = new BlockHitResult(combo.hitVec(), combo.face(), combo.supportPos(), false);
		InteractionResult result;

		try {
			result = client.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit);
		} finally {
			InventoryManager.releaseHotbar(OWNER);
		}

		if (result.consumesAction()) {
			client.gameRenderer.itemInHandRenderer.itemUsed(InteractionHand.MAIN_HAND);
			player.swing(InteractionHand.MAIN_HAND);
			return true;
		}

		return false;
	}

	/** True when an Obsidian stack and an End Crystal stack are both in the hotbar. */
	private boolean hasComboItems(LocalPlayer player) {
		return this.findComboSlot(player, Items.OBSIDIAN) >= 0
				&& this.findComboSlot(player, Items.END_CRYSTAL) >= 0;
	}

	/**
	 * First usable hotbar slot with the item, selected slot first. Combo items
	 * scan all slots because the combo swaps through HotbarLock whenever the
	 * needed item is not already selected.
	 */
	private int findComboSlot(LocalPlayer player, Item item) {
		int selected = player.getInventory().getSelectedSlot();

		if (this.isComboItemSlot(player, selected, item)) {
			return selected;
		}

		for (int slot = 0; slot < HOTBAR_SLOTS; slot++) {
			if (slot != selected && this.isComboItemSlot(player, slot, item)) {
				return slot;
			}
		}

		return -1;
	}

	private boolean isComboItemSlot(LocalPlayer player, int slot, Item item) {
		if (InventoryManager.isSlotLockedByOther(OWNER, HOTBAR_MENU_SLOT_START + slot)) {
			return false;
		}

		ItemStack stack = player.getInventory().getItem(slot);
		return !stack.isEmpty() && stack.is(item);
	}

	/**
	 * Finds the valid base with the best estimated target damage minus self
	 * damage, then the highest target damage and lowest self damage. Distance
	 * breaks exact ties. Only loaded Obsidian or Bedrock blocks inside Place
	 * Range, inside the server interaction range and world border, with two
	 * air blocks above and a free vanilla placement column qualify.
	 */
	private BlockPos findBestBase(Minecraft client, LocalPlayer player, LivingEntity target, double range) {
		Level level = client.level;

		if (level == null) {
			return null;
		}

		Vec3 eye = player.getEyePosition();
		Vec3 targetCenter = target.getBoundingBox().getCenter();
		double rangeSq = range * range + 1.0E-6;
		int radius = (int) Math.ceil(range);
		BlockPos origin = player.blockPosition();
		List<PlacementCandidate> candidates = new ArrayList<>();
		List<LivingEntity> protectedEntities = findProtectedEntities(level, player, range);

		for (int dx = -radius; dx <= radius; dx++) {
			for (int dy = -radius; dy <= radius; dy++) {
				for (int dz = -radius; dz <= radius; dz++) {
					BlockPos base = new BlockPos(origin.getX() + dx, origin.getY() + dy, origin.getZ() + dz);

					if (this.pendingBase != null && this.pendingTicks > 0 && base.equals(this.pendingBase)) {
						continue;
					}

					if (!this.isValidCrystalBase(level, player, eye, base, rangeSq)) {
						continue;
					}

					double spawnX = base.getX() + 0.5;
					double spawnY = base.getY() + 1.0;
					double spawnZ = base.getZ() + 0.5;
					double ex = spawnX - eye.x;
					double ey = spawnY - eye.y;
					double ez = spawnZ - eye.z;
					double playerDistance = ex * ex + ey * ey + ez * ez;
					double tx = spawnX - targetCenter.x;
					double ty = spawnY - targetCenter.y;
					double tz = spawnZ - targetCenter.z;
					double targetDistance = tx * tx + ty * ty + tz * tz;
					candidates.add(new PlacementCandidate(base, targetDistance, playerDistance));
				}
			}
		}

		if (candidates.isEmpty()) {
			return null;
		}

		// Ray exposure is the expensive part, so each scan stops after 24 safety-passing candidates.
		candidates.sort(Comparator.comparingDouble(PlacementCandidate::targetDistance)
				.thenComparingDouble(PlacementCandidate::playerDistance));
		PlacementCandidate best = null;
		float bestTargetDamage = 0.0F;
		float bestSelfDamage = 0.0F;
		int evaluated = 0;

		for (PlacementCandidate candidate : candidates) {
			if (evaluated >= MAX_DAMAGE_CANDIDATES) {
				break;
			}

			Vec3 center = new Vec3(candidate.base().getX() + 0.5, candidate.base().getY() + 1.0,
					candidate.base().getZ() + 0.5);
			float targetDamage = estimateExplosionDamageAt(level, target, center);
			float selfDamage = estimateExplosionDamageAt(level, player, center);

			if (!this.passesSafetyChecks(level, player, target, center, targetDamage, selfDamage, protectedEntities,
					true)) {
				continue;
			}

			evaluated++;
			boolean better = best == null
					|| isBetterDamageCandidate(targetDamage, selfDamage, bestTargetDamage, bestSelfDamage)
					|| (sameDamageCandidate(targetDamage, selfDamage, bestTargetDamage, bestSelfDamage)
							&& isCloserPlacement(candidate, best));

			if (better) {
				best = candidate;
				bestTargetDamage = targetDamage;
				bestSelfDamage = selfDamage;
			}
		}

		return best == null ? null : best.base();
	}

	/**
	 * Normal base checks shared by normal placement and the real base of a
	 * combo: Obsidian or Bedrock, two air blocks above, world border, crystal
	 * Place Range, server interaction range, free placement column and the ray check.
	 */
	private boolean isValidCrystalBase(Level level, LocalPlayer player, Vec3 eye, BlockPos base, double rangeSq) {
		BlockState state = level.getBlockState(base);

		if (!state.is(Blocks.OBSIDIAN) && !state.is(Blocks.BEDROCK)) {
			return false;
		}

		BlockPos above = base.above();
		BlockPos upper = above.above();

		if (!level.isEmptyBlock(above) || !level.isEmptyBlock(upper)
				|| !level.getWorldBorder().isWithinBounds(base)
				|| !level.getWorldBorder().isWithinBounds(above)) {
			return false;
		}

		double spawnX = base.getX() + 0.5;
		double spawnY = base.getY() + 1.0;
		double spawnZ = base.getZ() + 0.5;
		double ex = spawnX - eye.x;
		double ey = spawnY - eye.y;
		double ez = spawnZ - eye.z;
		double playerDistance = ex * ex + ey * ey + ez * ez;

		if (playerDistance > rangeSq || !player.isWithinBlockInteractionRange(base, 1.0)) {
			return false;
		}

		if (!isCrystalHitboxFree(level, base)) {
			return false;
		}

		return !this.raytraceCheck.get() || hasLineOfSight(level, player, eye, base);
	}

	/**
	 * Finds the best air base for the Obsidian step. The future crystal must be
	 * inside normal Place Range and pass the same air, placement-column, reach and ray
	 * checks as a normal base. The air block and its supporting face must be
	 * inside Obsidian Place Range. Target and self damage and every Step 4
	 * safety check run at the crystal position above the planned Obsidian.
	 */
	private ComboCandidate findBestComboBase(Minecraft client, LocalPlayer player, LivingEntity target, double range) {
		Level level = client.level;

		if (level == null) {
			return null;
		}

		Vec3 eye = player.getEyePosition();
		Vec3 targetCenter = target.getBoundingBox().getCenter();
		double crystalRangeSq = range * range + 1.0E-6;
		double obsidianRange = this.obsidianPlaceRange.get();
		double obsidianRangeSq = obsidianRange * obsidianRange + 1.0E-6;
		int radius = (int) Math.ceil(obsidianRange);
		BlockPos origin = player.blockPosition();
		List<ComboCandidate> candidates = new ArrayList<>();
		List<LivingEntity> protectedEntities = findProtectedEntities(level, player, range);

		for (int dx = -radius; dx <= radius; dx++) {
			for (int dy = -radius; dy <= radius; dy++) {
				for (int dz = -radius; dz <= radius; dz++) {
					BlockPos base = new BlockPos(origin.getX() + dx, origin.getY() + dy, origin.getZ() + dz);

					if (this.pendingBase != null && this.pendingTicks > 0 && base.equals(this.pendingBase)) {
						continue;
					}

					if (!level.getBlockState(base).isAir()) {
						continue;
					}

					BlockPos above = base.above();
					BlockPos upper = above.above();

					if (!level.isEmptyBlock(above) || !level.isEmptyBlock(upper)
							|| !level.getWorldBorder().isWithinBounds(base)
							|| !level.getWorldBorder().isWithinBounds(above)) {
						continue;
					}

					double spawnX = base.getX() + 0.5;
					double spawnY = base.getY() + 1.0;
					double spawnZ = base.getZ() + 0.5;
					double ex = spawnX - eye.x;
					double ey = spawnY - eye.y;
					double ez = spawnZ - eye.z;
					double playerDistance = ex * ex + ey * ey + ez * ez;

					if (playerDistance > crystalRangeSq || !player.isWithinBlockInteractionRange(base, 1.0)) {
						continue;
					}

					if (!isCrystalHitboxFree(level, base)) {
						continue;
					}

					if (this.raytraceCheck.get() && !hasLineOfSight(level, player, eye, base)) {
						continue;
					}

					SupportFace support = this.findSupportFace(level, player, eye, base, obsidianRangeSq);

					if (support == null) {
						continue;
					}

					double tx = spawnX - targetCenter.x;
					double ty = spawnY - targetCenter.y;
					double tz = spawnZ - targetCenter.z;
					double targetDistance = tx * tx + ty * ty + tz * tz;
					candidates.add(new ComboCandidate(base, support.pos(), support.face(), support.hitVec(),
							targetDistance, playerDistance));
				}
			}
		}

		if (candidates.isEmpty()) {
			return null;
		}

		candidates.sort(Comparator.comparingDouble(ComboCandidate::targetDistance)
				.thenComparingDouble(ComboCandidate::playerDistance));
		ComboCandidate best = null;
		float bestTargetDamage = 0.0F;
		float bestSelfDamage = 0.0F;
		int evaluated = 0;

		for (ComboCandidate candidate : candidates) {
			if (evaluated >= MAX_DAMAGE_CANDIDATES) {
				break;
			}

			Vec3 center = new Vec3(candidate.base().getX() + 0.5, candidate.base().getY() + 1.0,
					candidate.base().getZ() + 0.5);
			// Check damage with the planned Obsidian in place, before it is placed.
			float targetDamage = estimateExplosionDamageAt(level, target, center, candidate.base());
			float selfDamage = estimateExplosionDamageAt(level, player, center, candidate.base());

			if (!this.passesSafetyChecks(level, player, target, center, targetDamage, selfDamage, protectedEntities,
					true, candidate.base())) {
				continue;
			}

			evaluated++;
			boolean better = best == null
					|| isBetterDamageCandidate(targetDamage, selfDamage, bestTargetDamage, bestSelfDamage)
					|| (sameDamageCandidate(targetDamage, selfDamage, bestTargetDamage, bestSelfDamage)
							&& isCloserCombo(candidate, best));

			if (better) {
				best = candidate;
				bestTargetDamage = targetDamage;
				bestSelfDamage = selfDamage;
			}
		}

		return best;
	}

	/** Best reachable sturdy support face of an air block for the Obsidian step. */
	private SupportFace findSupportFace(Level level, LocalPlayer player, Vec3 eye, BlockPos base,
			double obsidianRangeSq) {
		Direction[] faces = { Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST,
				Direction.DOWN };
		SupportFace best = null;
		double bestDistance = Double.POSITIVE_INFINITY;

		for (Direction face : faces) {
			BlockPos supportPos = base.relative(face.getOpposite());

			if (!PlacementSupport.isSafeSupport(level, supportPos, face)
					|| !level.getWorldBorder().isWithinBounds(supportPos)
					|| !player.isWithinBlockInteractionRange(supportPos, 1.0)) {
				continue;
			}

			Vec3 hitVec = Vec3.atCenterOf(supportPos).add(face.getStepX() * 0.5, face.getStepY() * 0.5,
					face.getStepZ() * 0.5);
			double hitDistance = eye.distanceToSqr(hitVec);

			if (hitDistance > obsidianRangeSq) {
				continue;
			}

			if (this.raytraceCheck.get() && !hasFaceLineOfSight(level, player, eye, supportPos, hitVec)) {
				continue;
			}

			if (hitDistance < bestDistance) {
				best = new SupportFace(supportPos, face, hitVec);
				bestDistance = hitDistance;
			}
		}

		return best;
	}

	/** Block ray to a support face: a miss or a hit on that support block is clear. */
	static boolean hasFaceLineOfSight(Level level, LocalPlayer player, Vec3 eye, BlockPos supportPos, Vec3 hitVec) {
		BlockHitResult clip = level.clip(new ClipContext(eye, hitVec, ClipContext.Block.COLLIDER,
				ClipContext.Fluid.NONE, player));
		return clip.getType() == HitResult.Type.MISS || clip.getBlockPos().equals(supportPos);
	}

	private static boolean isCloserCombo(ComboCandidate candidate, ComboCandidate best) {
		if (candidate.targetDistance() < best.targetDistance() - 1.0E-6) {
			return true;
		}

		return Math.abs(candidate.targetDistance() - best.targetDistance()) <= 1.0E-6
				&& candidate.playerDistance() < best.playerDistance() - 1.0E-6;
	}

	/**
	 * Bounding box of the End Crystal spawned on this base: the entity sits at
	 * the center of the block above the base and is 2 blocks wide and 2 blocks
	 * tall, so the box reaches half a block outside the base column on each
	 * horizontal side and spans the two air blocks above the base.
	 */
	static AABB crystalHitbox(BlockPos base) {
		return new AABB(base.getX() - 0.5, base.getY() + 1.0, base.getZ() - 0.5, base.getX() + 1.5,
				base.getY() + 3.0, base.getZ() + 1.5);
	}

	/**
	 * Entity-free space check of {@code EndCrystalItem.useOn}: the 1x2x1 column
	 * above the base. The visible crystal is wider, but the vanilla placement
	 * check uses this column, so entities beside it must not block placement.
	 */
	private static AABB crystalPlacementBox(BlockPos base) {
		return new AABB(base.getX(), base.getY() + 1.0, base.getZ(), base.getX() + 1.0, base.getY() + 3.0,
				base.getZ() + 1.0);
	}

	/** True when the vanilla placement column at this base has no entities. */
	static boolean isCrystalHitboxFree(Level level, BlockPos base) {
		List<Entity> blocking = level.getEntities((Entity) null, crystalPlacementBox(base));
		return blocking.isEmpty();
	}

	/**
	 * Block ray from the eyes to the base top. A hit on the base itself is
	 * allowed; a miss is also allowed. Any other block in the way blocks the
	 * placement.
	 */
	static boolean hasLineOfSight(Level level, LocalPlayer player, Vec3 eye, BlockPos base) {
		Vec3 hitVec = new Vec3(base.getX() + 0.5, base.getY() + 1.0, base.getZ() + 0.5);
		BlockHitResult clip = level.clip(new ClipContext(eye, hitVec, ClipContext.Block.COLLIDER,
				ClipContext.Fluid.NONE, player));
		return clip.getType() == HitResult.Type.MISS || clip.getBlockPos().equals(base);
	}

	/** Closest living target to the player; the crosshair pick wins when it is valid and in range. */
	private LivingEntity findTarget(Minecraft client, LocalPlayer player, double range) {
		if (client.level == null) {
			return null;
		}

		double rangeSq = range * range;

		if (client.crosshairPickEntity instanceof LivingEntity picked && this.isValidTarget(player, picked)
				&& player.distanceToSqr(picked) <= rangeSq) {
			return picked;
		}

		LivingEntity best = null;
		double bestDistance = Double.POSITIVE_INFINITY;

		for (LivingEntity candidate : client.level.getEntitiesOfClass(LivingEntity.class,
				player.getBoundingBox().inflate(range), living -> this.isValidTarget(player, living))) {
			double distance = player.distanceToSqr(candidate);

			if (distance <= rangeSq && distance < bestDistance) {
				best = candidate;
				bestDistance = distance;
			}
		}

		return best;
	}

	private boolean isValidTarget(LocalPlayer player, LivingEntity living) {
		if (!CombatTargets.isValidTarget(player, living) || living.isDeadOrDying()) {
			return false;
		}

		if (FriendHandling.relationOf(living, player) != FriendHandling.Relation.NONE) {
			return false;
		}

		return !TARGET_PLAYERS_ONLY.equals(this.targetFilter.get()) || living instanceof Player;
	}

	/** Selected crystal slot, or the first usable crystal slot in the hotbar, or -1. */
	private int findCrystalSlot(LocalPlayer player) {
		int selected = player.getInventory().getSelectedSlot();

		if (this.isCrystalSlot(player, selected)) {
			return selected;
		}

		if (!this.autoSwitch.get()) {
			return -1;
		}

		for (int slot = 0; slot < HOTBAR_SLOTS; slot++) {
			if (slot != selected && this.isCrystalSlot(player, slot)) {
				return slot;
			}
		}

		return -1;
	}

	private boolean isCrystalSlot(LocalPlayer player, int slot) {
		if (InventoryManager.isSlotLockedByOther(OWNER, HOTBAR_MENU_SLOT_START + slot)) {
			return false;
		}

		ItemStack stack = player.getInventory().getItem(slot);
		return !stack.isEmpty() && stack.is(Items.END_CRYSTAL);
	}

	private void updatePendingBase(Minecraft client) {
		if (this.pendingBase == null) {
			return;
		}

		if (this.pendingTicks > 0) {
			this.pendingTicks--;
		}

		if (this.pendingTicks <= 0 || this.hasCrystalAt(client, this.pendingBase)) {
			this.pendingBase = null;
			this.pendingTicks = 0;
		}
	}

	private boolean hasCrystalAt(Minecraft client, BlockPos base) {
		if (client.level == null) {
			return false;
		}

		double x = base.getX() + 0.5;
		double y = base.getY() + 1.0;
		double z = base.getZ() + 0.5;

		for (EndCrystal crystal : client.level.getEntitiesOfClass(EndCrystal.class, crystalHitbox(base))) {
			if (crystal.isAlive() && crystal.position().distanceToSqr(x, y, z) < 0.01) {
				return true;
			}
		}

		return false;
	}

	/**
	 * True when a live End Crystal sits on an Obsidian or Bedrock base that the
	 * break logic can reach. That base already exists; breaking should handle the
	 * crystal before the combo scans for more Obsidian.
	 */
	private boolean hasCrystalOnBase(Minecraft client, LocalPlayer player) {
		Level level = client.level;

		if (level == null || !this.enableBreak.get()) {
			return false;
		}

		double range = this.breakRange.get();
		double rangeSq = range * range + 1.0E-6;
		Vec3 eye = player.getEyePosition();
		List<EndCrystal> crystals = level.getEntitiesOfClass(EndCrystal.class,
				player.getBoundingBox().inflate(range + 2.0), crystal -> crystal.isAlive() && !crystal.isRemoved()
						&& eye.distanceToSqr(crystal.getBoundingBox().getCenter()) <= rangeSq);

		for (EndCrystal crystal : crystals) {
			BlockPos base = BlockPos.containing(crystal.getX(), crystal.getY() - 1.0, crystal.getZ());
			BlockState state = level.getBlockState(base);

			if (state.is(Blocks.OBSIDIAN) || state.is(Blocks.BEDROCK)) {
				return true;
			}
		}

		return false;
	}

	private int placeDelayTicks() {
		return (int) Math.round(this.placeDelay.get());
	}

	private int comboStepDelayTicks() {
		return (int) Math.round(this.comboStepDelay.get());
	}

	// ----- Step 2: automatic detonation. -----

	/**
	 * Runs the detonation feature for this tick. Finds a crystal in Break
	 * Range, aims at it when rotation control can be claimed, sends one normal
	 * attack and starts the break delay and duplicate-packet guard.
	 */
	private void tickBreak(Minecraft client, LocalPlayer player) {
		if (!this.enableBreak.get() || client.level == null || client.gameMode == null) {
			this.resetBreakState();
			RotationLock.release(OWNER);
			return;
		}

		if (this.comboAbandonedBase != null) {
			boolean interruptionOver = client.screen == null && this.comboEnabled.get()
					&& this.isComboTargetInRange(player, this.comboAbandonedTarget);
			boolean targetUnavailable = this.comboAbandonedTarget == null
					|| this.comboAbandonedTarget.isRemoved() || !this.comboAbandonedTarget.isAlive();

			if (interruptionOver || targetUnavailable) {
				this.comboAbandonedBase = null;
				this.comboAbandonedTarget = null;
			} else {
				// The combo stopped because of a GUI or target loss; keep its crystal waiting.
				return;
			}
		}

		if (this.comboDetonationPending && this.shouldAbortComboDetonation(client, player)) {
			this.abandonComboDetonation();
			return;
		}

		// Wait Combo Step Delay after a combo places its crystal so the server can sync it.
		if (this.comboDetonateDelay > 0) {
			return;
		}

		if (this.breakCooldown > 0) {
			return;
		}

		// Match the server's attack-strength rule so a charged weapon (such as a
		// Mace) waits for enough charge instead of sending a rejected packet.
		if (player.cannotAttackWithItem(player.getMainHandItem(), 5)) {
			return;
		}

		double range = this.breakRange.get();
		EndCrystal crystal = this.findBestCrystal(client, player, range);

		if (crystal == null) {
			// Nothing to attack. Keep waiting while the placed or attacked crystal is
			// still pending; once both are settled, stop waiting for the combo crystal.
			if (this.pendingBreakCrystal == null && this.pendingBase == null) {
				this.comboDetonationPending = false;
				this.comboPlacedBase = null;
				if (this.comboBase == null) {
					this.comboTarget = null;
				}
			}
			return;
		}

		this.aimAtCrystal(player, crystal);
		client.gameMode.attack(player, crystal);
		// Client-side swing animation only; no extra swing packet resets the
		// server attack strength timer for the player's next real hit.
		player.swing(InteractionHand.MAIN_HAND, false);
		this.breakCooldown = this.breakDelayTicks();
		this.pendingBreakCrystal = crystal;
		this.pendingBreakTicks = PENDING_BREAK_TICKS;

		if (this.comboDetonationPending) {
			// The waiting combo crystal was attacked; normal break state now owns it.
			this.comboDetonationPending = false;
			this.comboPlacedBase = null;
			this.comboTarget = null;
		}
	}

	/**
	 * Finds the End Crystal inside Break Range with the best estimated target
	 * damage minus self damage, then highest target damage and lowest self
	 * damage. Distance breaks exact ties. With All Entities and no living
	 * target, self damage and then your own distance choose the crystal. With
	 * Players Only and no player target, no crystal is chosen.
	 */
	private EndCrystal findBestCrystal(Minecraft client, LocalPlayer player, double range) {
		Level level = client.level;

		if (level == null) {
			return null;
		}

		Vec3 eye = player.getEyePosition();
		double rangeSq = range * range + 1.0E-6;
		List<EndCrystal> nearby = level.getEntitiesOfClass(EndCrystal.class,
				player.getBoundingBox().inflate(range + 2.0),
				crystal -> this.isBreakCandidate(player, crystal, eye, rangeSq));

		if (nearby.isEmpty()) {
			return null;
		}

		LivingEntity target = this.findTarget(client, player, Math.max(8.0, range + 4.0));

		if (target == null && TARGET_PLAYERS_ONLY.equals(this.targetFilter.get())) {
			return null;
		}

		List<LivingEntity> protectedEntities = findProtectedEntities(level, player, range);
		Vec3 targetCenter = target == null ? null : target.getBoundingBox().getCenter();
		List<EndCrystal> candidates = new ArrayList<>(nearby);

		// Ray exposure is the expensive part, so each scan stops after 24 safety-passing crystals.
		final Vec3 targetPoint = targetCenter;
		candidates.sort((first, second) -> {
			if (targetPoint != null) {
				int byTarget = Double.compare(first.getBoundingBox().getCenter().distanceToSqr(targetPoint),
						second.getBoundingBox().getCenter().distanceToSqr(targetPoint));

				if (byTarget != 0) {
					return byTarget;
				}
			}

			return Double.compare(eye.distanceToSqr(first.getBoundingBox().getCenter()),
					eye.distanceToSqr(second.getBoundingBox().getCenter()));
		});
		EndCrystal best = null;
		float bestTargetDamage = 0.0F;
		float bestSelfDamage = 0.0F;
		double bestTargetDistance = Double.POSITIVE_INFINITY;
		double bestPlayerDistance = Double.POSITIVE_INFINITY;
		int evaluated = 0;

		for (EndCrystal crystal : candidates) {
			if (evaluated >= MAX_DAMAGE_CANDIDATES) {
				break;
			}

			Vec3 explosionCenter = crystal.position();
			float targetDamage = estimateExplosionDamageAt(level, target, explosionCenter);
			float selfDamage = estimateExplosionDamageAt(level, player, explosionCenter);

			if (!this.passesSafetyChecks(level, player, target, explosionCenter, targetDamage, selfDamage,
					protectedEntities, false)) {
				continue;
			}

			evaluated++;
			Vec3 center = crystal.getBoundingBox().getCenter();
			double playerDistance = eye.distanceToSqr(center);
			double targetDistance = targetCenter == null ? 0.0 : center.distanceToSqr(targetCenter);
			boolean better;

			if (best == null) {
				better = true;
			} else if (isBetterDamageCandidate(targetDamage, selfDamage, bestTargetDamage, bestSelfDamage)) {
				better = true;
			} else if (!sameDamageCandidate(targetDamage, selfDamage, bestTargetDamage, bestSelfDamage)) {
				better = false;
			} else if (targetCenter != null) {
				better = targetDistance < bestTargetDistance - 1.0E-6
						|| Math.abs(targetDistance - bestTargetDistance) <= 1.0E-6
								&& playerDistance < bestPlayerDistance - 1.0E-6;
			} else {
				better = playerDistance < bestPlayerDistance - 1.0E-6;
			}

			if (better) {
				best = crystal;
				bestTargetDamage = targetDamage;
				bestSelfDamage = selfDamage;
				bestTargetDistance = targetDistance;
				bestPlayerDistance = playerDistance;
			}
		}

		return best;
	}

	private boolean isBreakCandidate(LocalPlayer player, EndCrystal crystal, Vec3 eye, double rangeSq) {
		if (crystal == this.pendingBreakCrystal) {
			return false;
		}

		if (!crystal.isAlive() || crystal.isRemoved() || crystal.level() != player.level()) {
			return false;
		}

		if (eye.distanceToSqr(crystal.getBoundingBox().getCenter()) > rangeSq) {
			return false;
		}

		if (!player.level().getWorldBorder().isWithinBounds(crystal.blockPosition())) {
			return false;
		}

		// Same 3 block tolerance the server allows in ServerboundInteractPacket range checks.
		return player.isWithinAttackRange(crystal.getBoundingBox(), 3.0);
	}

	/**
	 * Turns the player toward the crystal only when this module can claim the
	 * Conflict Manager's rotation lock for the tick. If a higher-priority owner
	 * holds the lock, rotation is not changed.
	 */
	private void aimAtCrystal(LocalPlayer player, EndCrystal crystal) {
		if (!RotationLock.claim(OWNER, RotationLock.PRIORITY_AUTO_CRYSTAL)) {
			return;
		}

		Vec3 eye = player.getEyePosition();
		Vec3 center = crystal.getBoundingBox().getCenter();
		double dx = center.x - eye.x;
		double dy = center.y - eye.y;
		double dz = center.z - eye.z;

		if (dx * dx + dy * dy + dz * dz < 1.0E-6) {
			return;
		}

		double horizontal = Math.sqrt(dx * dx + dz * dz);
		float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
		float pitch = (float) Math.toDegrees(-Math.atan2(dy, horizontal));
		player.setYRot(yaw);
		player.setXRot((float) Math.clamp(pitch, -90.0, 90.0));
	}

	private int breakDelayTicks() {
		return (int) Math.round(this.breakDelay.get());
	}

	private void updatePendingBreak(Minecraft client) {
		if (this.pendingBreakCrystal == null) {
			this.pendingBreakTicks = 0;
			return;
		}

		if (this.pendingBreakTicks > 0) {
			this.pendingBreakTicks--;
		}

		if (this.pendingBreakTicks <= 0 || client.level == null || this.pendingBreakCrystal.isRemoved()
				|| !this.pendingBreakCrystal.isAlive()
				|| this.pendingBreakCrystal.level() != client.level) {
			this.pendingBreakCrystal = null;
			this.pendingBreakTicks = 0;

			if (this.comboDetonationPending || this.comboEnabled.get()) {
				// A crystal just disappeared after an attack. Hold new placement for a
				// short settle time so explosion and target removal packets arrive
				// first; this also keeps the combo from using the stale base.
				this.comboDetonationPending = false;
				this.comboPlacedBase = null;
				if (this.comboBase == null) {
					this.comboTarget = null;
				}
				this.placeCooldown = Math.max(this.placeCooldown, 2);
			}
		}
	}

	/**
	 * Estimates the explosion damage from an End Crystal placed on the base
	 * block at {@code (x, y, z)}. The crystal and explosion center is
	 * {@code (x + 0.5, y + 1.0, z + 0.5)}. The result includes vanilla distance
	 * falloff, block-collider ray exposure, armor, armor toughness, Resistance
	 * present on the client entity, and Protection / Blast Protection
	 * enchantments. It does not model Absorption or invulnerability.
	 *
	 * @return estimated damage, or 0 for null arguments, a dead or removed
	 * entity, or an entity outside the 12 block falloff range
	 */
	public static float estimateExplosionDamage(Level level, LivingEntity entity, double x, double y, double z) {
		return estimateExplosionDamageAt(level, entity, new Vec3(x + 0.5, y + 1.0, z + 0.5));
	}

	/** Convenience overload that uses a base block position. */
	public static float estimateExplosionDamage(Level level, LivingEntity entity, BlockPos base) {
		return base == null ? 0.0F : estimateExplosionDamage(level, entity, base.getX(), base.getY(), base.getZ());
	}

	/**
	 * Estimates the explosion damage from an End Crystal explosion at
	 * {@code center}. This follows the vanilla crystal explosion formula:
	 * radius 6, distance falloff over 12 blocks, exact block-collider exposure
	 * rays from the entity bounding box, armor and toughness, Resistance present
	 * on the client entity, and armor protection enchantments. It does not model
	 * Absorption or invulnerability. Null or invalid input returns 0.
	 */
	public static float estimateExplosionDamageAt(Level level, LivingEntity entity, Vec3 center) {
		return estimateExplosionDamageAt(level, entity, center, null);
	}

	/**
	 * Same estimate for another vanilla explosion radius, such as the radius 5
	 * explosion of a Respawn Anchor or a Bed.
	 */
	public static float estimateExplosionDamageAt(Level level, LivingEntity entity, Vec3 center, float radius) {
		return estimateExplosionDamageAt(level, entity, center, null, radius);
	}

	/**
	 * Same estimate for another vanilla explosion radius. Any {@code ignoredBlocks}
	 * positions are treated as air during exposure ray clipping. AnchorAura and
	 * BedAura use this because vanilla removes the exploding block before the
	 * explosion.
	 */
	public static float estimateExplosionDamageAt(Level level, LivingEntity entity, Vec3 center, float radius,
			BlockPos... ignoredBlocks) {
		return estimateExplosionDamageAt(level, entity, center, null, radius, ignoredBlocks);
	}

	/**
	 * Same estimate, optionally treating {@code assumedBase} as a placed solid
	 * block. The combo uses this to check damage before it places Obsidian.
	 */
	static float estimateExplosionDamageAt(Level level, LivingEntity entity, Vec3 center,
			BlockPos assumedBase) {
		return estimateExplosionDamageAt(level, entity, center, assumedBase, CRYSTAL_EXPLOSION_RADIUS);
	}

	private static float estimateExplosionDamageAt(Level level, LivingEntity entity, Vec3 center,
			BlockPos assumedBase, float radius, BlockPos... ignoredBlocks) {
		if (level == null || entity == null || center == null || !entity.isAlive() || entity.isRemoved()
				|| !(radius > 0.0F)) {
			return 0.0F;
		}

		double distance = Math.sqrt(entity.distanceToSqr(center)) / (radius * 2.0F);

		if (!(distance <= 1.0)) {
			return 0.0F;
		}

		float exposure = explosionExposure(level, entity, center, assumedBase, ignoredBlocks);
		double impact = (1.0 - distance) * exposure;
		float damage = (float) ((impact * impact + impact) / 2.0 * 7.0 * (radius * 2.0F) + 1.0);
		damage = applyArmor(entity, damage);
		return applyResistanceAndProtection(entity, damage);
	}

	private static float explosionExposure(Level level, LivingEntity entity, Vec3 center, BlockPos assumedBase,
			BlockPos... ignoredBlocks) {
		AABB box = entity.getBoundingBox();
		Set<BlockPos> ignored = new HashSet<>();

		for (BlockPos pos : ignoredBlocks) {
			if (pos != null) {
				ignored.add(pos);
			}
		}
		double stepX = 1.0 / ((box.maxX - box.minX) * 2.0 + 1.0);
		double stepY = 1.0 / ((box.maxY - box.minY) * 2.0 + 1.0);
		double stepZ = 1.0 / ((box.maxZ - box.minZ) * 2.0 + 1.0);

		if (!(stepX > 0.0) || !(stepY > 0.0) || !(stepZ > 0.0)) {
			return 0.0F;
		}

		double offsetX = (1.0 - Math.floor(1.0 / stepX) * stepX) / 2.0;
		double offsetZ = (1.0 - Math.floor(1.0 / stepZ) * stepZ) / 2.0;
		int visible = 0;
		int total = 0;

		for (double x = 0.0; x <= 1.0; x += stepX) {
			for (double y = 0.0; y <= 1.0; y += stepY) {
				for (double z = 0.0; z <= 1.0; z += stepZ) {
					Vec3 sample = new Vec3(Mth.lerp(x, box.minX, box.maxX) + offsetX,
							Mth.lerp(y, box.minY, box.maxY), Mth.lerp(z, box.minZ, box.maxZ) + offsetZ);
					BlockHitResult clip = clipExplosionRay(level, sample, center, entity, ignored);
					boolean coveredByAssumed = assumedBase != null
							&& rayIntersectsBlockInterior(sample, center, assumedBase);

					if (!coveredByAssumed && (clip == null || clip.getType() == HitResult.Type.MISS)) {
						visible++;
					}

					total++;
				}
			}
		}

		return total == 0 ? 0.0F : (float) visible / (float) total;
	}

	/** Block-collider ray clip that skips the ignored block positions. */
	private static BlockHitResult clipExplosionRay(Level level, Vec3 from, Vec3 to, Entity entity,
			Set<BlockPos> ignored) {
		ClipContext context = new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, entity);

		if (ignored.isEmpty()) {
			return level.clip(context);
		}

		return BlockGetter.traverseBlocks(from, to, context, (clip, pos) -> {
			if (ignored.contains(pos)) {
				return null;
			}

			BlockState state = level.getBlockState(pos);
			VoxelShape shape = clip.getBlockShape(state, level, pos);
			return level.clipWithInteractionOverride(clip.getFrom(), clip.getTo(), pos, shape, state);
		}, clip -> BlockHitResult.miss(to, Direction.getApproximateNearest(from.subtract(to)), BlockPos.containing(to)));
	}

	/** True when the open segment from {@code from} to {@code to} passes through the block interior. */
	private static boolean rayIntersectsBlockInterior(Vec3 from, Vec3 to, BlockPos pos) {
		double shrink = 1.0E-7;
		double[] range = { 0.0, 1.0 };
		return clipRayAxis(from.x, to.x, pos.getX() + shrink, pos.getX() + 1.0 - shrink, range)
				&& clipRayAxis(from.y, to.y, pos.getY() + shrink, pos.getY() + 1.0 - shrink, range)
				&& clipRayAxis(from.z, to.z, pos.getZ() + shrink, pos.getZ() + 1.0 - shrink, range)
				&& range[0] <= range[1];
	}

	private static boolean clipRayAxis(double start, double end, double min, double max, double[] range) {
		double delta = end - start;

		if (Math.abs(delta) < 1.0E-12) {
			return start >= min && start <= max;
		}

		double t1 = (min - start) / delta;
		double t2 = (max - start) / delta;

		if (t1 > t2) {
			double swap = t1;
			t1 = t2;
			t2 = swap;
		}

		range[0] = Math.max(range[0], t1);
		range[1] = Math.min(range[1], t2);
		return range[0] <= range[1];
	}

	private static float applyArmor(LivingEntity entity, float damage) {
		if (damage <= 0.0F) {
			return 0.0F;
		}

		float armor = entity.getArmorValue();
		float toughness = (float) entity.getAttributeValue(Attributes.ARMOR_TOUGHNESS);
		float divider = 2.0F + toughness / 4.0F;
		float effectiveArmor = Mth.clamp(armor - damage / divider, armor * 0.2F, 20.0F);
		return damage * (1.0F - effectiveArmor / 25.0F);
	}

	private static float applyResistanceAndProtection(LivingEntity entity, float damage) {
		if (damage <= 0.0F) {
			return 0.0F;
		}

		MobEffectInstance resistance = entity.getEffect(MobEffects.RESISTANCE);

		if (resistance != null) {
			int reduction = (resistance.getAmplifier() + 1) * 5;
			damage = Math.max(damage * (25 - reduction) / 25.0F, 0.0F);
		}

		if (damage <= 0.0F) {
			return 0.0F;
		}

		float[] protection = new float[1];
		EnchantmentHelper.runIterationOnEquipment(entity, (holder, enchantmentLevel, enchantedItem) -> {
			if (holder.is(Enchantments.PROTECTION)) {
				protection[0] += (float) enchantmentLevel;
			}

			if (holder.is(Enchantments.BLAST_PROTECTION)) {
				protection[0] += (float) enchantmentLevel * 2.0F;
			}
		});
		return protection[0] > 0.0F ? CombatRules.getDamageAfterMagicAbsorb(damage, protection[0]) : damage;
	}

	/**
	 * Living friends from the client friend list and scoreboard teammates near
	 * the player, so a blast can be checked against them before an action.
	 */
	static List<LivingEntity> findProtectedEntities(Level level, LocalPlayer player, double searchRange) {
		double margin = searchRange + CRYSTAL_EXPLOSION_RADIUS * 2.0F + 2.0;
		return level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(margin),
				living -> living != player
						&& FriendHandling.relationOf(living, player) != FriendHandling.Relation.NONE);
	}

	/**
	 * Applies all Step 4 pre-attack safety checks: Max Self Damage, Anti-Suicide
	 * with the optional held-totem bypass, Min Target Damage when a target is
	 * present, and no damage to friends or teammates in blast range.
	 */
	private boolean passesSafetyChecks(Level level, LocalPlayer player, LivingEntity target, Vec3 center,
			float targetDamage, float selfDamage, List<LivingEntity> protectedEntities, boolean placing) {
		return this.passesSafetyChecks(level, player, target, center, targetDamage, selfDamage, protectedEntities,
				placing, null);
	}

	private boolean passesSafetyChecks(Level level, LocalPlayer player, LivingEntity target, Vec3 center,
			float targetDamage, float selfDamage, List<LivingEntity> protectedEntities, boolean placing,
			BlockPos assumedBase) {
		if (selfDamage > this.maxSelfDamage.get() + DAMAGE_EPSILON) {
			return false;
		}

		if (!this.canBypassAntiSuicide(player, placing)) {
			float remainingHealth = player.getHealth() - selfDamage;

			if (remainingHealth <= 0.0F || remainingHealth < this.minHealthAfterBlast.get() - DAMAGE_EPSILON) {
				return false;
			}
		}

		if (target != null && targetDamage < this.minTargetDamage.get() - DAMAGE_EPSILON) {
			return false;
		}

		return !wouldHitProtectedEntity(level, center, protectedEntities, assumedBase);
	}

	static boolean wouldHitProtectedEntity(Level level, Vec3 center, List<LivingEntity> protectedEntities,
			BlockPos assumedBase) {
		for (LivingEntity living : protectedEntities) {
			if (estimateExplosionDamageAt(level, living, center, assumedBase) > 0.0F) {
				return true;
			}
		}

		return false;
	}

	/**
	 * Holding a totem bypasses Anti-Suicide only when the option is on. A
	 * placement swaps an End Crystal into the main hand, so only an offhand
	 * totem stays held during the blast; a break keeps both hands unchanged.
	 */
	private boolean canBypassAntiSuicide(LocalPlayer player, boolean placing) {
		if (!this.allowLethalIfHoldingTotem.get()) {
			return false;
		}

		return placing ? player.getOffhandItem().is(Items.TOTEM_OF_UNDYING) : isHoldingTotem(player);
	}

	private static boolean isHoldingTotem(LocalPlayer player) {
		return player.getMainHandItem().is(Items.TOTEM_OF_UNDYING)
				|| player.getOffhandItem().is(Items.TOTEM_OF_UNDYING);
	}

	static boolean isBetterDamageCandidate(float targetDamage, float selfDamage, float bestTargetDamage,
			float bestSelfDamage) {
		float score = targetDamage - selfDamage;
		float bestScore = bestTargetDamage - bestSelfDamage;

		if (Math.abs(score - bestScore) > DAMAGE_EPSILON) {
			return score > bestScore;
		}

		if (Math.abs(targetDamage - bestTargetDamage) > DAMAGE_EPSILON) {
			return targetDamage > bestTargetDamage;
		}

		return selfDamage < bestSelfDamage - DAMAGE_EPSILON;
	}

	static boolean sameDamageCandidate(float targetDamage, float selfDamage, float bestTargetDamage,
			float bestSelfDamage) {
		return Math.abs((targetDamage - selfDamage) - (bestTargetDamage - bestSelfDamage)) <= DAMAGE_EPSILON
				&& Math.abs(targetDamage - bestTargetDamage) <= DAMAGE_EPSILON
				&& Math.abs(selfDamage - bestSelfDamage) <= DAMAGE_EPSILON;
	}

	private static boolean isCloserPlacement(PlacementCandidate candidate, PlacementCandidate best) {
		if (candidate.targetDistance() < best.targetDistance() - 1.0E-6) {
			return true;
		}

		return Math.abs(candidate.targetDistance() - best.targetDistance()) <= 1.0E-6
				&& candidate.playerDistance() < best.playerDistance() - 1.0E-6;
	}

	private record PlacementCandidate(BlockPos base, double targetDistance, double playerDistance) {
	}

	private record ComboCandidate(BlockPos base, BlockPos supportPos, Direction face, Vec3 hitVec,
			double targetDistance, double playerDistance) {
	}

	private record SupportFace(BlockPos pos, Direction face, Vec3 hitVec) {
	}

	private void resetBreakState() {
		this.breakCooldown = 0;
		this.pendingBreakCrystal = null;
		this.pendingBreakTicks = 0;
		this.comboDetonateDelay = 0;
		this.comboDetonationPending = false;
		this.comboPlacedBase = null;
		this.comboAbandonedBase = null;
		this.comboAbandonedTarget = null;

		if (this.comboBase == null) {
			this.comboTarget = null;
		}
	}

	/** Drops a waiting combo plan without touching its detonation delay. */
	private void clearComboPlan() {
		this.comboBase = null;
		this.comboTarget = null;
		this.comboDelay = 0;
	}

	/** Drops the whole combo and releases the hotbar without touching other state. */
	private void abortCombo() {
		this.clearComboPlan();
		this.comboDetonateDelay = 0;
		this.comboDetonationPending = false;
		this.comboPlacedBase = null;
		this.comboAbandonedBase = null;
		this.comboAbandonedTarget = null;
		InventoryManager.releaseHotbar(OWNER);
	}

	private void resetState() {
		this.placeCooldown = 0;
		this.pendingBase = null;
		this.pendingTicks = 0;
		this.abortCombo();
		this.resetBreakState();
		this.trackedPlayer = null;
	}
}
