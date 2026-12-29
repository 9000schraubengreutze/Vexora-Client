package com.example.customclient.mod.builtin;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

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
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * AutoCrystalBot: the full autonomous CrystalPvP loop.
 *
 * <p>Every active tick the bot picks the closest valid opponent inside Target
 * Range. Friends, teammates and dead entities are skipped. Target Filter
 * limits targets to players or allows all living entities. With no target the
 * bot does nothing and holds no lock.
 *
 * <p><b>Detonate:</b> an End Crystal in Break Range is attacked when it is
 * alive, inside the world border, inside the server attack range, its attack
 * strength check passes, and the shared AutoCrystal damage estimate
 * ({@link AutoCrystalMod#estimateExplosionDamageAt}) passes the safety checks:
 * self damage within Max Self Damage, health after the blast above zero and not
 * below Anti-Suicide Health Threshold, target damage at least Min Target
 * Damage, and no friend or teammate in blast range. Damage candidates are
 * scored by target damage minus self damage, like AutoCrystal. A just-attacked
 * crystal is skipped until it disappears or a long safety timeout ends, so no
 * duplicate attacks go out. A newly placed crystal is attacked once it exists
 * in the world and passes the same validation.
 *
 * <p><b>Place:</b> with no valid crystal to detonate, an Obsidian or Bedrock
 * base in Place Range with the normal free-column, hitbox, reach, world border
 * and line-of-sight checks is chosen by the same damage score and receives an
 * End Crystal through Minecraft's own use-item-on path. Auto Switch is always
 * on: the bot takes the hotbar through {@link InventoryManager} (which claims
 * the Conflict Manager's HotbarLock) and releases it after the click.
 * Restore Previous Slot puts your old slot back; when off the crystal or
 * Obsidian slot stays selected. Action Delay sets the ticks after a placement
 * or detonation before the next action.
 *
 * <p><b>Obsidian setup:</b> with Auto Obsidian Setup on and no valid base, the
 * bot picks an air block with a sturdy, reachable, visible support face inside
 * Place Range. The future crystal position above it must pass the normal base
 * checks and safety checks, using the planned Obsidian in the exposure math.
 * The bot swaps to Obsidian, clicks the support face, and places the End
 * Crystal on that block on the next tick once the block is confirmed as
 * Obsidian. Obsidian setup pauses when a crystal is pending nearby, no
 * Obsidian is in the hotbar, or crystals are still waiting to be detonated.
 *
 * <p><b>Aiming and survival:</b> with Silent Rotate on, the bot turns smoothly
 * toward the support face, base top or crystal center through the Conflict
 * Manager's {@link RotationLock}
 * ({@link RotationLock#PRIORITY_AUTO_CRYSTAL}), at most 25 degrees per tick,
 * so your camera pans instead of snapping. The aim step runs on active ticks
 * while this module holds the rotation lock; if a higher-priority module
 * holds it, the action still runs without changing your look direction.
 * Rotation and hotbar ownership are released at the end of every tick. With
 * Auto Pause When Low HP on, health at or below Anti-Suicide Health Threshold
 * while the offhand has no Totem of Undying pauses placement and detonation
 * and releases both locks, so AutoTotem can move a totem to the offhand; the
 * bot resumes when a totem is in the offhand or health is back above the
 * threshold. Any open screen, loading overlay, death, Spectator mode,
 * disconnect or world change pauses at once. When the hotbar has no End
 * Crystals, placement and Obsidian setup pause; existing crystals in Break
 * Range are still detonated. When no Obsidian is in the hotbar, only the
 * Obsidian setup step is skipped.
 *
 * <p><b>Conflict:</b> the module declares the CRYSTAL_AUTOMATION conflict group,
 * which AutoCrystal also declares. With the default Auto-Disable mode,
 * enabling AutoCrystalBot turns standalone AutoCrystal off, and AutoCrystal
 * cannot replace the active bot, so the two never send double placement or
 * detonation packets.
 */
public final class AutoCrystalBotMod extends ClientMod {
	public static final String ID = "auto_crystal_bot";
	public static final String TARGET_PLAYERS_ONLY = "Players Only";
	public static final String TARGET_ALL_ENTITIES = "All Entities";

	private static final String OWNER = ID;
	private static final String GROUP_TARGETING = "Targeting";
	private static final String GROUP_ACTIONS = "Crystal Actions";
	private static final String GROUP_SAFETY = "Safety & Pause";
	private static final int HOTBAR_SLOTS = 9;
	private static final int HOTBAR_MENU_SLOT_START = 36;
	/** Short guard that keeps one just-used base from being placed twice before the entity syncs. */
	private static final int PENDING_BASE_TICKS = 10;
	/** Safety timeout for a just-attacked crystal that never disappears. */
	private static final int PENDING_BREAK_TICKS = 100;
	/** Ticks the Obsidian step waits for the placed block to sync before it gives up. */
	private static final int CHAIN_SYNC_TICKS = 10;
	/** Wait after a failed placement or setup click before trying again. */
	private static final int FAILURE_COOLDOWN_TICKS = 5;
	/** Cap on candidates that get the full ray-exposure damage estimate each scan. */
	private static final int MAX_DAMAGE_CANDIDATES = 24;
	private static final float DAMAGE_EPSILON = 1.0E-4F;
	/** Most degrees the camera turns toward the aim point per tick while Silent Rotate is on. */
	private static final float MAX_AIM_STEP_DEGREES = 25.0F;

	// The master switch has no group title, so it shows at the top of the card.
	private final ModuleEnabledSetting enabledSetting = this.add(new ModuleEnabledSetting(
			"enabled", "Enable AutoCrystalBot",
			"Turn AutoCrystalBot on or off. The card header, the mod row and the hotkey switch the same thing.",
			this::isEnabled, this::setEnabled));

	// Settings must stay contiguous by group: the settings card starts a new section whenever the group changes.
	// ----- Targeting -----
	private final NumberSetting targetRange = this.add(new NumberSetting(
			"target_range", "Target Range",
			"Maximum distance in blocks from you to an opponent the bot locks onto. The closest valid opponent "
					+ "inside this range is chosen; friends and teammates are skipped.",
			4.0, 16.0, 0.5, 10.0, " blocks"), GROUP_TARGETING);
	private final ModeSetting targetFilter = this.add(new ModeSetting(
			"target_filter", "Target Filter",
			"Which living entities count as a target: Players Only (other players) or All Entities (players, "
					+ "mobs, animals and other living entities).",
			List.of(TARGET_PLAYERS_ONLY, TARGET_ALL_ENTITIES), TARGET_PLAYERS_ONLY), GROUP_TARGETING);

	// ----- Crystal Actions -----
	private final NumberSetting placeRange = this.add(new NumberSetting(
			"place_range", "Place Range",
			"Maximum distance in blocks from your eyes to the End Crystal spawn point on a base. Obsidian setup "
					+ "uses the same range.",
			1.0, 6.0, 0.5, 4.5, " blocks"), GROUP_ACTIONS);
	private final NumberSetting breakRange = this.add(new NumberSetting(
			"break_range", "Break Range",
			"Maximum distance in blocks from your eyes to the center of an End Crystal the bot detonates.",
			1.0, 6.0, 0.5, 4.5, " blocks"), GROUP_ACTIONS);
	private final NumberSetting actionDelay = this.add(new NumberSetting(
			"action_delay", "Action Delay",
			"Ticks to wait after a crystal placement or detonation before the next action. 20 ticks = 1 second.",
			0.0, 20.0, 1.0, 2.0, " ticks"), GROUP_ACTIONS);
	private final BooleanSetting silentRotate = this.add(new BooleanSetting(
			"silent_rotate", "Silent Rotate",
			"Turn smoothly toward the Obsidian face, base top or End Crystal through RotationLock, at most 25 degrees "
					+ "per tick, so your camera pans instead of snapping. When off, the bot acts without changing your camera.",
			true), GROUP_ACTIONS);
	private final BooleanSetting autoObsidianSetup = this.add(new BooleanSetting(
			"auto_obsidian_setup", "Auto Obsidian Setup",
			"When no Obsidian or Bedrock base is in Place Range, place Obsidian on a sturdy support face and place "
					+ "the End Crystal on the next tick. Needs Obsidian and End Crystals in the hotbar.",
			true), GROUP_ACTIONS);
	private final BooleanSetting restorePreviousSlot = this.add(new BooleanSetting(
			"restore_previous_slot", "Restore Previous Slot",
			"Put your previous hotbar slot back after each placement or Obsidian click. When off, the last used "
					+ "slot stays selected.",
			true), GROUP_ACTIONS);

	// ----- Safety & Pause -----
	private final NumberSetting minTargetDamage = this.add(new NumberSetting(
			"min_target_damage", "Min Target Damage",
			"Skip bases and crystals when estimated damage to the target is below this value. 1 point is half a "
					+ "heart; 20 points is a full health bar.",
			0.0, 20.0, 0.5, 4.0, " damage"), GROUP_SAFETY);
	private final NumberSetting maxSelfDamage = this.add(new NumberSetting(
			"max_self_damage", "Max Self Damage",
			"Never place or detonate a crystal when estimated self damage is above this value.",
			0.0, 20.0, 0.5, 10.0, " damage"), GROUP_SAFETY);
	private final NumberSetting antiSuicideThreshold = this.add(new NumberSetting(
			"anti_suicide_threshold", "Anti-Suicide Health Threshold",
			"Anti-Suicide: refuse a placement or detonation that would leave you with less health than this "
					+ "value, or kill you. Auto Pause When Low HP also pauses at or below this health without an "
					+ "offhand totem.",
			0.0, 20.0, 0.5, 4.0, " health"), GROUP_SAFETY);
	private final BooleanSetting autoPauseLowHp = this.add(new BooleanSetting(
			"auto_pause_low_hp", "Auto Pause When Low HP",
			"Pause placement and detonation when your health is at or below Anti-Suicide Health Threshold and your "
					+ "offhand has no Totem of Undying. AutoTotem can move a totem to your offhand while the bot waits.",
			true), GROUP_SAFETY);

	/** Ticks left before the next placement, detonation or setup click. */
	private int actionCooldown;
	/** Base used by the last successful crystal placement, skipped until its crystal appears or the guard ends. */
	private BlockPos pendingBase;
	private int pendingTicks;
	/** Crystal used by the last attack, skipped until it disappears or the guard ends. */
	private EndCrystal pendingBreakCrystal;
	private int pendingBreakTicks;
	/** Obsidian block placed by the setup step, waiting for its crystal on the next tick. */
	private BlockPos chainBase;
	/** Ticks left to wait for the placed Obsidian block to sync before the setup step gives up. */
	private int chainSyncTicks;
	/** Point the camera turns toward while Silent Rotate is on. */
	private Vec3 aimPoint;
	/** Player this state belongs to. */
	private LocalPlayer trackedPlayer;
	/** Level this state belongs to. */
	private ClientLevel trackedLevel;

	public AutoCrystalBotMod() {
		super(ID, "AutoCrystalBot",
				"Full-auto CrystalPvP: locks onto the closest target, places Obsidian and End Crystals, and detonates "
						+ "them with silent aim.",
				ModCategory.COMBAT);
		this.addConflictGroups(ConflictGroup.CRYSTAL_AUTOMATION);
		// The full bot keeps control in Auto-Disable mode: AutoCrystal cannot turn it off.
		this.setConflictDominant(true);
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
		if (setting == this.autoObsidianSetup && !this.autoObsidianSetup.get()) {
			this.abortChain();
		}

		if (setting == this.silentRotate && !this.silentRotate.get()) {
			this.aimPoint = null;
		}
	}

	@Override
	public void onTick(Minecraft client) {
		try {
			this.tick(client);
		} finally {
			// HotbarLock and RotationLock are released at the end of every tick, including idle and paused ticks.
			InventoryManager.releaseHotbar(OWNER);
			RotationLock.release(OWNER);
		}
	}

	private void tick(Minecraft client) {
		LocalPlayer player = client.player;

		if (player == null || client.level == null || client.gameMode == null || client.options == null) {
			this.resetState();
			return;
		}

		if (this.trackedPlayer != player || this.trackedLevel != client.level) {
			this.resetState();
			this.trackedPlayer = player;
			this.trackedLevel = client.level;
		}

		// Pause at once on a screen, loading overlay, death or Spectator mode.
		if (client.screen != null || client.getOverlay() != null || player.isDeadOrDying() || !player.isAlive()
				|| player.isSpectator()) {
			this.abortChain();
			this.aimPoint = null;
			return;
		}

		// Survival fallback: yield to AutoTotem and pause blasts until a totem is in the offhand or health is safe.
		if (this.shouldPauseForLowHealth(player)) {
			this.abortChain();
			this.aimPoint = null;
			return;
		}

		// Smooth aim keeps turning toward the last action point on every active tick.
		this.tickAim(player);

		if (this.actionCooldown > 0) {
			this.actionCooldown--;
		}

		this.updatePendingBase(client);
		this.updatePendingBreak(client);

		// Obsidian setup placed its block on the previous tick: place the crystal on it now.
		if (this.chainBase != null) {
			this.tickChain(client, player);
			return;
		}

		if (this.actionCooldown > 0) {
			return;
		}

		LivingEntity target = this.findTarget(client, player);

		if (target == null) {
			this.aimPoint = null;
			return;
		}

		// 1. Detonate an existing or newly placed crystal that passes validation.
		if (!player.cannotAttackWithItem(player.getMainHandItem(), 5)) {
			EndCrystal crystal = this.findBestCrystal(client, player, target);

			if (crystal != null) {
				this.attackCrystal(client, player, crystal);
				return;
			}
		}

		// 2. Place a crystal on an existing Obsidian or Bedrock base.
		if (this.findItemSlot(player, Items.END_CRYSTAL) < 0) {
			return;
		}

		if (this.pendingBase != null && this.pendingTicks > 0) {
			return;
		}

		BlockPos base = this.findBestBase(client, player, target);

		if (base != null) {
			if (this.tryPlaceCrystal(client, player, base)) {
				this.pendingBase = base;
				this.pendingTicks = PENDING_BASE_TICKS;
				this.actionCooldown = this.actionDelayTicks();
			} else {
				this.actionCooldown = FAILURE_COOLDOWN_TICKS;
			}

			return;
		}

		// 3. Obsidian setup: place Obsidian on a sturdy face, then chain the crystal on the next tick.
		if (!this.autoObsidianSetup.get() || this.pendingBreakCrystal != null
				|| this.hasCrystalOnBase(client, player) || this.findItemSlot(player, Items.OBSIDIAN) < 0) {
			return;
		}

		ComboCandidate combo = this.findBestComboBase(client, player, target);

		if (combo == null) {
			return;
		}

		if (this.placeObsidian(client, player, combo)) {
			this.chainBase = combo.base();
			this.chainSyncTicks = CHAIN_SYNC_TICKS;
		} else {
			this.actionCooldown = FAILURE_COOLDOWN_TICKS;
		}
	}

	/**
	 * True when health is at or below Anti-Suicide Health Threshold and the
	 * offhand has no Totem of Undying, while Auto Pause When Low HP is on.
	 */
	private boolean shouldPauseForLowHealth(LocalPlayer player) {
		if (!this.autoPauseLowHp.get()) {
			return false;
		}

		return player.getHealth() <= this.antiSuicideHealth() && !player.getOffhandItem().is(Items.TOTEM_OF_UNDYING);
	}

	// ----- Target acquisition. -----

	/** Closest valid opponent to the player inside Target Range, or null. */
	private LivingEntity findTarget(Minecraft client, LocalPlayer player) {
		if (client.level == null) {
			return null;
		}

		double range = this.targetRange.get();
		double rangeSq = range * range;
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

	// ----- Obsidian setup chain. -----

	/**
	 * Finishes the Obsidian setup step on the tick after the Obsidian click.
	 * The placed block must be Obsidian; while it is still air the bot waits a
	 * short time for the block update. The base and the blast are validated
	 * again with the real block in place, then the crystal is placed on it.
	 */
	private void tickChain(Minecraft client, LocalPlayer player) {
		Level level = client.level;
		BlockPos base = this.chainBase;

		if (level == null || base == null) {
			this.abortChain();
			return;
		}

		BlockState state = level.getBlockState(base);

		if (!state.is(Blocks.OBSIDIAN)) {
			if (state.isAir() && this.chainSyncTicks > 0) {
				this.chainSyncTicks--;
				return;
			}

			this.abortChain();
			this.actionCooldown = FAILURE_COOLDOWN_TICKS;
			return;
		}

		LivingEntity target = this.findTarget(client, player);

		if (target == null) {
			this.abortChain();
			return;
		}

		if (this.findItemSlot(player, Items.END_CRYSTAL) < 0) {
			this.abortChain();
			return;
		}

		// The Obsidian is in place; the base now passes through the normal base checks below.
		this.abortChain();
		double range = this.placeRange.get();
		Vec3 eye = player.getEyePosition();
		double rangeSq = range * range + 1.0E-6;

		if (!this.isValidCrystalBase(level, player, eye, base, rangeSq)) {
			this.actionCooldown = FAILURE_COOLDOWN_TICKS;
			return;
		}

		Vec3 center = new Vec3(base.getX() + 0.5, base.getY() + 1.0, base.getZ() + 0.5);
		float targetDamage = AutoCrystalMod.estimateExplosionDamageAt(level, target, center);
		float selfDamage = AutoCrystalMod.estimateExplosionDamageAt(level, player, center);
		List<LivingEntity> protectedEntities = AutoCrystalMod.findProtectedEntities(level, player, range);

		if (!this.passesSafetyChecks(level, player, target, center, targetDamage, selfDamage, protectedEntities, null)) {
			this.actionCooldown = FAILURE_COOLDOWN_TICKS;
			return;
		}

		if (this.tryPlaceCrystal(client, player, base)) {
			this.pendingBase = base;
			this.pendingTicks = PENDING_BASE_TICKS;
			this.actionCooldown = this.actionDelayTicks();
		} else {
			this.actionCooldown = FAILURE_COOLDOWN_TICKS;
		}
	}

	// ----- Actions. -----

	/**
	 * Swaps to Obsidian through InventoryManager (which claims HotbarLock),
	 * optionally aims at the support face through RotationLock, and clicks
	 * that face. The hotbar is always released afterwards.
	 */
	private boolean placeObsidian(Minecraft client, LocalPlayer player, ComboCandidate combo) {
		if (client.gameMode == null || client.level == null) {
			return false;
		}

		int slot = this.findItemSlot(player, Items.OBSIDIAN);

		if (slot < 0) {
			return false;
		}

		int selected = player.getInventory().getSelectedSlot();

		if (slot != selected) {
			if (!InventoryManager.selectHotbar(OWNER, InventoryManager.PRIORITY_AUTO_CRYSTAL, slot,
					this.restorePreviousSlot.get())) {
				return false;
			}

			if (!InventoryManager.ownsHotbar(OWNER) || player.getInventory().getSelectedSlot() != slot
					|| !player.getMainHandItem().is(Items.OBSIDIAN)) {
				InventoryManager.releaseHotbar(OWNER);
				return false;
			}
		}

		if (!player.getMainHandItem().is(Items.OBSIDIAN)) {
			InventoryManager.releaseHotbar(OWNER);
			return false;
		}

		this.aimAt(player, combo.hitVec());
		BlockHitResult hit = new BlockHitResult(combo.hitVec(), combo.face(), combo.supportPos(), false);
		InteractionResult result;

		try {
			result = client.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit);
		} finally {
			InventoryManager.releaseHotbar(OWNER);
			RotationLock.release(OWNER);
		}

		if (result.consumesAction()) {
			client.gameRenderer.itemInHandRenderer.itemUsed(InteractionHand.MAIN_HAND);
			player.swing(InteractionHand.MAIN_HAND);
			return true;
		}

		return false;
	}

	/**
	 * Swaps to End Crystals through InventoryManager (which claims HotbarLock),
	 * optionally aims at the base top through RotationLock, and places one
	 * crystal on the base with Minecraft's own use-item-on path. The hotbar is
	 * always released afterwards.
	 */
	private boolean tryPlaceCrystal(Minecraft client, LocalPlayer player, BlockPos base) {
		if (client.gameMode == null || client.level == null) {
			return false;
		}

		int slot = this.findItemSlot(player, Items.END_CRYSTAL);

		if (slot < 0) {
			return false;
		}

		int selected = player.getInventory().getSelectedSlot();

		if (slot != selected) {
			if (!InventoryManager.selectHotbar(OWNER, InventoryManager.PRIORITY_AUTO_CRYSTAL, slot,
					this.restorePreviousSlot.get())) {
				return false;
			}

			if (!InventoryManager.ownsHotbar(OWNER) || player.getInventory().getSelectedSlot() != slot
					|| !player.getMainHandItem().is(Items.END_CRYSTAL)) {
				InventoryManager.releaseHotbar(OWNER);
				return false;
			}
		}

		if (!player.getMainHandItem().is(Items.END_CRYSTAL)) {
			InventoryManager.releaseHotbar(OWNER);
			return false;
		}

		// Click the top face of the base. The server checks that the hit point is inside the block.
		Vec3 hitVec = new Vec3(base.getX() + 0.5, base.getY() + 1.0, base.getZ() + 0.5);
		this.aimAt(player, hitVec);
		BlockHitResult hit = new BlockHitResult(hitVec, Direction.UP, base, false);
		InteractionResult result;

		try {
			result = client.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit);
		} finally {
			InventoryManager.releaseHotbar(OWNER);
			RotationLock.release(OWNER);
		}

		if (result.consumesAction()) {
			client.gameRenderer.itemInHandRenderer.itemUsed(InteractionHand.MAIN_HAND);
			player.swing(InteractionHand.MAIN_HAND);
			return true;
		}

		return false;
	}

	/** Sends one normal attack on a validated crystal and starts the delay and duplicate-attack guard. */
	private void attackCrystal(Minecraft client, LocalPlayer player, EndCrystal crystal) {
		this.aimAt(player, crystal.getBoundingBox().getCenter());
		client.gameMode.attack(player, crystal);
		// Client-side swing animation only; no extra swing packet resets the server attack strength timer.
		player.swing(InteractionHand.MAIN_HAND, false);
		RotationLock.release(OWNER);
		this.pendingBreakCrystal = crystal;
		this.pendingBreakTicks = PENDING_BREAK_TICKS;
		this.actionCooldown = this.actionDelayTicks();
	}

	/**
	 * Sets the smooth-aim point for an action and takes one capped aim step
	 * toward it. The camera turns at most {@link #MAX_AIM_STEP_DEGREES} per
	 * tick toward the support face, base top or crystal center, so it pans
	 * smoothly instead of snapping.
	 */
	private void aimAt(LocalPlayer player, Vec3 point) {
		if (point != null) {
			this.aimPoint = point;
		}

		this.tickAim(player);
	}

	/**
	 * Takes one smooth aim step toward {@link #aimPoint} while Silent Rotate is
	 * on. Rotation is written only when this module claims the Conflict
	 * Manager's rotation lock for the tick. If a higher-priority owner holds the
	 * lock, rotation is left alone.
	 */
	private void tickAim(LocalPlayer player) {
		if (!this.silentRotate.get() || this.aimPoint == null) {
			return;
		}

		if (!RotationLock.claim(OWNER, RotationLock.PRIORITY_AUTO_CRYSTAL)) {
			return;
		}

		Vec3 point = this.aimPoint;
		Vec3 eye = player.getEyePosition();
		double dx = point.x - eye.x;
		double dy = point.y - eye.y;
		double dz = point.z - eye.z;

		if (dx * dx + dy * dy + dz * dz < 1.0E-6) {
			return;
		}

		double horizontal = Math.sqrt(dx * dx + dz * dz);
		float targetYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
		float targetPitch = (float) Math.clamp(Math.toDegrees(-Math.atan2(dy, horizontal)), -90.0, 90.0);
		float deltaYaw = Mth.wrapDegrees(targetYaw - player.getYRot());
		float deltaPitch = targetPitch - player.getXRot();
		double length = Math.hypot(deltaYaw, deltaPitch);

		if (length < 1.0E-4) {
			return;
		}

		float stepYaw = deltaYaw;
		float stepPitch = deltaPitch;

		if (length > MAX_AIM_STEP_DEGREES) {
			double scale = MAX_AIM_STEP_DEGREES / length;
			stepYaw = (float) (deltaYaw * scale);
			stepPitch = (float) (deltaPitch * scale);
		}

		player.setYRot(Mth.wrapDegrees(player.getYRot() + stepYaw));
		player.setXRot((float) Math.clamp(player.getXRot() + stepPitch, -90.0, 90.0));
	}

	// ----- Hotbar item lookup. -----

	/** First usable hotbar slot with the item, selected slot first, or -1. */
	private int findItemSlot(LocalPlayer player, Item item) {
		int selected = player.getInventory().getSelectedSlot();

		if (this.isItemSlot(player, selected, item)) {
			return selected;
		}

		for (int slot = 0; slot < HOTBAR_SLOTS; slot++) {
			if (slot != selected && this.isItemSlot(player, slot, item)) {
				return slot;
			}
		}

		return -1;
	}

	private boolean isItemSlot(LocalPlayer player, int slot, Item item) {
		if (InventoryManager.isSlotLockedByOther(OWNER, HOTBAR_MENU_SLOT_START + slot)) {
			return false;
		}

		ItemStack stack = player.getInventory().getItem(slot);
		return !stack.isEmpty() && stack.is(item);
	}

	// ----- Crystal base selection. -----

	/**
	 * Finds the valid Obsidian or Bedrock base in Place Range with the best
	 * estimated target damage minus self damage, then higher target damage,
	 * lower self damage and distance. Uses the shared AutoCrystal damage
	 * estimate and the same protected-entity and safety rules.
	 */
	private BlockPos findBestBase(Minecraft client, LocalPlayer player, LivingEntity target) {
		Level level = client.level;

		if (level == null) {
			return null;
		}

		double range = this.placeRange.get();
		Vec3 eye = player.getEyePosition();
		Vec3 targetCenter = target.getBoundingBox().getCenter();
		double rangeSq = range * range + 1.0E-6;
		int radius = (int) Math.ceil(range);
		BlockPos origin = player.blockPosition();
		List<PlacementCandidate> candidates = new ArrayList<>();
		List<LivingEntity> protectedEntities = AutoCrystalMod.findProtectedEntities(level, player, range);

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
			float targetDamage = AutoCrystalMod.estimateExplosionDamageAt(level, target, center);
			float selfDamage = AutoCrystalMod.estimateExplosionDamageAt(level, player, center);

			if (!this.passesSafetyChecks(level, player, target, center, targetDamage, selfDamage, protectedEntities,
					null)) {
				continue;
			}

			evaluated++;
			boolean better = best == null
					|| AutoCrystalMod.isBetterDamageCandidate(targetDamage, selfDamage, bestTargetDamage, bestSelfDamage)
					|| (AutoCrystalMod.sameDamageCandidate(targetDamage, selfDamage, bestTargetDamage, bestSelfDamage)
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
	 * Normal base checks shared by normal placement and the confirmed Obsidian
	 * of the setup step: Obsidian or Bedrock, two air blocks above, world
	 * border, Place Range, server interaction range, free placement column and
	 * the line-of-sight ray check.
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

		if (!AutoCrystalMod.isCrystalHitboxFree(level, base)) {
			return false;
		}

		return AutoCrystalMod.hasLineOfSight(level, player, eye, base);
	}

	/**
	 * Finds the best air base for the Obsidian step. The future crystal must be
	 * inside Place Range and pass the normal air, placement-column, reach, world
	 * border and line-of-sight checks. The air block and its sturdy support
	 * face must also be inside Place Range and reachable. Target and self damage
	 * and all safety checks run at the crystal position above the planned
	 * Obsidian, with that air cell treated as Obsidian for exposure rays.
	 */
	private ComboCandidate findBestComboBase(Minecraft client, LocalPlayer player, LivingEntity target) {
		Level level = client.level;

		if (level == null) {
			return null;
		}

		double range = this.placeRange.get();
		Vec3 eye = player.getEyePosition();
		Vec3 targetCenter = target.getBoundingBox().getCenter();
		double rangeSq = range * range + 1.0E-6;
		int radius = (int) Math.ceil(range);
		BlockPos origin = player.blockPosition();
		List<ComboCandidate> candidates = new ArrayList<>();
		List<LivingEntity> protectedEntities = AutoCrystalMod.findProtectedEntities(level, player, range);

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

					if (playerDistance > rangeSq || !player.isWithinBlockInteractionRange(base, 1.0)) {
						continue;
					}

					if (!AutoCrystalMod.isCrystalHitboxFree(level, base)) {
						continue;
					}

					if (!AutoCrystalMod.hasLineOfSight(level, player, eye, base)) {
						continue;
					}

					SupportFace support = this.findSupportFace(level, player, eye, base, rangeSq);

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
			float targetDamage = AutoCrystalMod.estimateExplosionDamageAt(level, target, center, candidate.base());
			float selfDamage = AutoCrystalMod.estimateExplosionDamageAt(level, player, center, candidate.base());

			if (!this.passesSafetyChecks(level, player, target, center, targetDamage, selfDamage, protectedEntities,
					candidate.base())) {
				continue;
			}

			evaluated++;
			boolean better = best == null
					|| AutoCrystalMod.isBetterDamageCandidate(targetDamage, selfDamage, bestTargetDamage, bestSelfDamage)
					|| (AutoCrystalMod.sameDamageCandidate(targetDamage, selfDamage, bestTargetDamage, bestSelfDamage)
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
	private SupportFace findSupportFace(Level level, LocalPlayer player, Vec3 eye, BlockPos base, double rangeSq) {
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

			if (hitDistance > rangeSq) {
				continue;
			}

			if (!AutoCrystalMod.hasFaceLineOfSight(level, player, eye, supportPos, hitVec)) {
				continue;
			}

			if (hitDistance < bestDistance) {
				best = new SupportFace(supportPos, face, hitVec);
				bestDistance = hitDistance;
			}
		}

		return best;
	}

	private static boolean isCloserPlacement(PlacementCandidate candidate, PlacementCandidate best) {
		if (candidate.targetDistance() < best.targetDistance() - 1.0E-6) {
			return true;
		}

		return Math.abs(candidate.targetDistance() - best.targetDistance()) <= 1.0E-6
				&& candidate.playerDistance() < best.playerDistance() - 1.0E-6;
	}

	private static boolean isCloserCombo(ComboCandidate candidate, ComboCandidate best) {
		if (candidate.targetDistance() < best.targetDistance() - 1.0E-6) {
			return true;
		}

		return Math.abs(candidate.targetDistance() - best.targetDistance()) <= 1.0E-6
				&& candidate.playerDistance() < best.playerDistance() - 1.0E-6;
	}

	// ----- Crystal detonation selection. -----

	/**
	 * Finds the End Crystal in Break Range with the best estimated target
	 * damage minus self damage, then highest target damage, lowest self damage
	 * and distance. Every candidate must pass hit validation and the safety
	 * checks before it can be chosen.
	 */
	private EndCrystal findBestCrystal(Minecraft client, LocalPlayer player, LivingEntity target) {
		Level level = client.level;

		if (level == null) {
			return null;
		}

		double range = this.breakRange.get();
		Vec3 eye = player.getEyePosition();
		double rangeSq = range * range + 1.0E-6;
		List<EndCrystal> nearby = level.getEntitiesOfClass(EndCrystal.class,
				player.getBoundingBox().inflate(range + 2.0),
				crystal -> this.isBreakCandidate(player, crystal, eye, rangeSq));

		if (nearby.isEmpty()) {
			return null;
		}

		List<LivingEntity> protectedEntities = AutoCrystalMod.findProtectedEntities(level, player, range);
		Vec3 targetCenter = target.getBoundingBox().getCenter();
		List<EndCrystal> candidates = new ArrayList<>(nearby);

		// Ray exposure is the expensive part, so each scan stops after 24 safety-passing crystals.
		candidates.sort((first, second) -> {
			int byTarget = Double.compare(first.getBoundingBox().getCenter().distanceToSqr(targetCenter),
					second.getBoundingBox().getCenter().distanceToSqr(targetCenter));

			if (byTarget != 0) {
				return byTarget;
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
			float targetDamage = AutoCrystalMod.estimateExplosionDamageAt(level, target, explosionCenter);
			float selfDamage = AutoCrystalMod.estimateExplosionDamageAt(level, player, explosionCenter);

			if (!this.passesSafetyChecks(level, player, target, explosionCenter, targetDamage, selfDamage,
					protectedEntities, null)) {
				continue;
			}

			evaluated++;
			Vec3 center = crystal.getBoundingBox().getCenter();
			double playerDistance = eye.distanceToSqr(center);
			double targetDistance = center.distanceToSqr(targetCenter);
			boolean better = best == null
					|| AutoCrystalMod.isBetterDamageCandidate(targetDamage, selfDamage, bestTargetDamage, bestSelfDamage)
					|| (AutoCrystalMod.sameDamageCandidate(targetDamage, selfDamage, bestTargetDamage, bestSelfDamage)
							&& (targetDistance < bestTargetDistance - 1.0E-6
									|| Math.abs(targetDistance - bestTargetDistance) <= 1.0E-6
											&& playerDistance < bestPlayerDistance - 1.0E-6));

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

	/** Hit validation for one crystal before it may be attacked. */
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

		// Same 3 block tolerance the server allows in its attack range checks.
		return player.isWithinAttackRange(crystal.getBoundingBox(), 3.0);
	}

	// ----- Safety and pending guards. -----

	/**
	 * Shared pre-attack safety checks built on the AutoCrystal damage estimate:
	 * Max Self Damage, Anti-Suicide against Anti-Suicide Health Threshold, Min
	 * Target Damage, and no damage to friends or teammates. {@code assumedBase}
	 * is non-null only for the planned Obsidian of the setup step.
	 */
	private boolean passesSafetyChecks(Level level, LocalPlayer player, LivingEntity target, Vec3 center,
			float targetDamage, float selfDamage, List<LivingEntity> protectedEntities, BlockPos assumedBase) {
		if (selfDamage > this.maxSelfDamage.get() + DAMAGE_EPSILON) {
			return false;
		}

		float remainingHealth = player.getHealth() - selfDamage;

		if (remainingHealth <= 0.0F || remainingHealth < this.antiSuicideHealth() - DAMAGE_EPSILON) {
			return false;
		}

		if (target != null && targetDamage < this.minTargetDamage.get() - DAMAGE_EPSILON) {
			return false;
		}

		return !AutoCrystalMod.wouldHitProtectedEntity(level, center, protectedEntities, assumedBase);
	}

	private void updatePendingBase(Minecraft client) {
		if (this.pendingBase == null) {
			this.pendingTicks = 0;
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

	private void updatePendingBreak(Minecraft client) {
		if (this.pendingBreakCrystal == null) {
			this.pendingBreakTicks = 0;
			return;
		}

		if (this.pendingBreakTicks > 0) {
			this.pendingBreakTicks--;
		}

		if (this.pendingBreakTicks <= 0 || client.level == null || this.pendingBreakCrystal.isRemoved()
				|| !this.pendingBreakCrystal.isAlive() || this.pendingBreakCrystal.level() != client.level) {
			this.pendingBreakCrystal = null;
			this.pendingBreakTicks = 0;
		}
	}

	private boolean hasCrystalAt(Minecraft client, BlockPos base) {
		if (client.level == null) {
			return false;
		}

		double x = base.getX() + 0.5;
		double y = base.getY() + 1.0;
		double z = base.getZ() + 0.5;

		for (EndCrystal crystal : client.level.getEntitiesOfClass(EndCrystal.class,
				AutoCrystalMod.crystalHitbox(base))) {
			if (crystal.isAlive() && crystal.position().distanceToSqr(x, y, z) < 0.01) {
				return true;
			}
		}

		return false;
	}

	/** True when a live End Crystal sits on an Obsidian or Bedrock base inside Break Range. */
	private boolean hasCrystalOnBase(Minecraft client, LocalPlayer player) {
		Level level = client.level;

		if (level == null) {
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

	private int actionDelayTicks() {
		return (int) Math.round(this.actionDelay.get());
	}

	private float antiSuicideHealth() {
		return (float) (double) this.antiSuicideThreshold.get();
	}

	/** Drops a waiting Obsidian setup plan without touching the cooldown or pending guards. */
	private void abortChain() {
		this.chainBase = null;
		this.chainSyncTicks = 0;
	}

	private void resetState() {
		this.actionCooldown = 0;
		this.pendingBase = null;
		this.pendingTicks = 0;
		this.pendingBreakCrystal = null;
		this.pendingBreakTicks = 0;
		this.abortChain();
		this.aimPoint = null;
		this.trackedPlayer = null;
		this.trackedLevel = null;
	}

	private record PlacementCandidate(BlockPos base, double targetDistance, double playerDistance) {
	}

	private record ComboCandidate(BlockPos base, BlockPos supportPos, Direction face, Vec3 hitVec,
			double targetDistance, double playerDistance) {
	}

	private record SupportFace(BlockPos pos, Direction face, Vec3 hitVec) {
	}
}
