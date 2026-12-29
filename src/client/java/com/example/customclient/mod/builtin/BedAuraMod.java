package com.example.customclient.mod.builtin;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import com.example.customclient.combat.CombatTargets;
import com.example.customclient.combat.ExplosionSafety;
import com.example.customclient.combat.PlacementSupport;
import com.example.customclient.inventory.InventoryManager;
import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.setting.BooleanSetting;
import com.example.customclient.setting.ModeSetting;
import com.example.customclient.setting.ModuleEnabledSetting;
import com.example.customclient.setting.NumberSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * BedAura: automatic Bed placement and detonation near a target in dimensions
 * where beds explode (the Nether and the End in vanilla).
 *
 * <p>The module checks the dimension's BED_RULE environment attribute, so it
 * pauses in the Overworld where a bed only sleeps. It places a bed on a sturdy
 * support block with the head toward your current facing, then uses the head
 * block to explode it. Explosion damage uses the vanilla radius 5 falloff,
 * block exposure, armor, toughness, Resistance and Protection enchantments
 * through {@link AutoCrystalMod#estimateExplosionDamageAt}.
 *
 * <p>Every placement passes Max Self Damage, Min Health After Blast
 * (Anti-Suicide, with the optional offhand Totem of Undying bypass), Min
 * Target Damage and the friend/teammate blast check. Item swaps go through
 * {@link InventoryManager} and always release the hotbar afterwards. The
 * module changes no movement or input.
 */
public final class BedAuraMod extends ClientMod {
	public static final String ID = "bed_aura";
	public static final String TARGET_PLAYERS_ONLY = "Players Only";
	public static final String TARGET_ALL_ENTITIES = "All Entities";

	private static final String OWNER = ID;
	private static final String GROUP_GENERAL = "General";
	private static final String GROUP_DAMAGE = "Damage & Safety";
	private static final String GROUP_CONDITIONS = "Conditions";
	private static final int HOTBAR_SLOTS = 9;
	private static final int HOTBAR_MENU_SLOT_START = 36;
	private static final int MAX_DAMAGE_CANDIDATES = 24;
	private static final int FAILURE_COOLDOWN_TICKS = 5;
	private static final int ACTIVE_BED_TIMEOUT_TICKS = 100;
	private static final float DAMAGE_EPSILON = 1.0E-4F;

	private final ModuleEnabledSetting enabledSetting = this.add(new ModuleEnabledSetting(
			"enabled", "Enable BedAura",
			"Turn BedAura on or off. The card header, the mod row and the hotkey switch the same thing.",
			this::isEnabled, this::setEnabled));

	// ----- General -----
	private final NumberSetting placeRange = this.add(new NumberSetting(
			"place_range", "Place Range",
			"Maximum distance in blocks from your eyes to the bed's supporting face.",
			1.0, 6.0, 0.5, 4.5, " blocks"), GROUP_GENERAL);
	private final NumberSetting actionDelay = this.add(new NumberSetting(
			"action_delay", "Action Delay",
			"Ticks to wait between placing a bed and detonating it. 20 ticks = 1 second.",
			0.0, 20.0, 1.0, 2.0, " ticks"), GROUP_GENERAL);
	private final BooleanSetting raytraceCheck = this.add(new BooleanSetting(
			"raytrace_check", "Raytrace Check",
			"Only use a spot when the support face can be reached from your eyes without another block in the way.",
			true), GROUP_GENERAL);
	private final BooleanSetting restorePreviousSlot = this.add(new BooleanSetting(
			"restore_previous_slot", "Restore Previous Slot",
			"Put your previous hotbar slot back after BedAura switches to a bed.", true), GROUP_GENERAL);

	// ----- Damage & Safety -----
	private final NumberSetting minTargetDamage = this.add(new NumberSetting(
			"min_target_damage", "Min Target Damage",
			"Skip a bed when estimated target damage is below this value. 1 point is half a heart.",
			0.0, 20.0, 0.5, 4.0, " damage"), GROUP_DAMAGE);
	private final NumberSetting maxSelfDamage = this.add(new NumberSetting(
			"max_self_damage", "Max Self Damage",
			"Never place or detonate a bed when estimated self damage is above this value. "
					+ "This limit still applies while holding a Totem of Undying.",
			0.0, 20.0, 0.5, 10.0, " damage"), GROUP_DAMAGE);
	private final NumberSetting minHealthAfterBlast = this.add(new NumberSetting(
			"min_health_after_blast", "Min Health After Blast",
			"Anti-Suicide: refuse a bed when estimated self damage would leave you below this health or kill you.",
			0.0, 20.0, 0.5, 4.0, " health"), GROUP_DAMAGE);
	private final BooleanSetting allowLethalIfHoldingTotem = this.add(new BooleanSetting(
			"allow_lethal_if_holding_totem", "Allow Lethal If Holding Totem",
			"Allow a blast that would drop you below Min Health After Blast or kill you while a Totem of Undying "
					+ "is in your offhand. Does not bypass Max Self Damage.",
			false), GROUP_DAMAGE);

	// ----- Conditions -----
	private final ModeSetting targetFilter = this.add(new ModeSetting(
			"target_filter", "Target Filter",
			"Which living entities count as targets: Players Only or All Entities.",
			List.of(TARGET_PLAYERS_ONLY, TARGET_ALL_ENTITIES), TARGET_ALL_ENTITIES), GROUP_CONDITIONS);
	private final BooleanSetting pauseInventory = this.add(new BooleanSetting(
			"pause_inventory", "Pause in Inventory",
			"Pause while your inventory or a container is open.", true), GROUP_CONDITIONS);
	private final BooleanSetting pauseChat = this.add(new BooleanSetting(
			"pause_in_chat", "Pause in Chat", "Pause while the chat screen is open.", true), GROUP_CONDITIONS);
	private final BooleanSetting pauseMenus = this.add(new BooleanSetting(
			"pause_in_menus", "Pause in Menus",
			"Pause while any menu is open, including chat and the inventory.", true), GROUP_CONDITIONS);

	private LocalPlayer trackedPlayer;
	private ClientLevel trackedLevel;
	private int placeCooldown;
	private BlockPos activeBedHead;
	private LivingEntity activeTarget;
	private int activeBedTicks;

	public BedAuraMod() {
		super(ID, "BedAura",
				"Places and detonates Beds near targets where beds explode (Nether and End).",
				ModCategory.COMBAT);
	}

	@Override
	public void onEnable() {
		this.resetState();
	}

	@Override
	public void onDisable() {
		this.resetState();
		InventoryManager.onModDisabled(OWNER);
	}

	@Override
	public void onTick(Minecraft client) {
		if (this.placeCooldown > 0) {
			this.placeCooldown--;
		}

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

		if (this.pausesForScreen(client.screen) || client.getOverlay() != null || player.isDeadOrDying()
				|| !player.isAlive() || player.isSpectator() || player.isPassenger()) {
			InventoryManager.releaseHotbar(OWNER);
			return;
		}

		// Beds only explode where the dimension's bed rule says they explode.
		// In the Overworld they try to sleep instead, so pause there.
		if (!client.level.environmentAttributes().getValue(EnvironmentAttributes.BED_RULE, player.blockPosition())
				.explodes()) {
			this.clearActiveBed();
			return;
		}

		if (this.activeBedHead != null) {
			this.tickActiveBed(client, player);
			return;
		}

		if (this.placeCooldown > 0) {
			InventoryManager.releaseHotbar(OWNER);
			return;
		}

		double range = this.placeRange.get();
		boolean playersOnly = TARGET_PLAYERS_ONLY.equals(this.targetFilter.get());
		LivingEntity target = ExplosionSafety.findTarget(client, player, Math.max(8.0, range + 4.0), playersOnly);

		if (target == null || this.findBedSlot(player) < 0) {
			InventoryManager.releaseHotbar(OWNER);
			return;
		}

		BedCandidate candidate = this.findBestBase(client, player, target, range);

		if (candidate == null) {
			InventoryManager.releaseHotbar(OWNER);
			return;
		}

		if (this.tryPlaceBed(client, player, candidate)) {
			this.activeBedHead = candidate.head();
			this.activeTarget = target;
			this.activeBedTicks = 0;
			this.placeCooldown = this.actionDelayTicks();
		} else {
			InventoryManager.releaseHotbar(OWNER);
			this.placeCooldown = FAILURE_COOLDOWN_TICKS;
		}
	}

	private void tickActiveBed(Minecraft client, LocalPlayer player) {
		Level level = client.level;

		if (level == null) {
			this.clearActiveBed();
			return;
		}

		BlockPos head = this.activeBedHead;
		BlockState state = level.getBlockState(head);

		if (!(state.getBlock() instanceof BedBlock) || state.getValue(BedBlock.PART) != BedPart.HEAD) {
			this.clearActiveBed();
			this.placeCooldown = Math.max(this.placeCooldown, FAILURE_COOLDOWN_TICKS);
			return;
		}

		this.activeBedTicks++;

		if (this.activeBedTicks > ACTIVE_BED_TIMEOUT_TICKS) {
			this.clearActiveBed();
			this.placeCooldown = Math.max(this.placeCooldown, FAILURE_COOLDOWN_TICKS);
			return;
		}

		double range = this.placeRange.get();
		double targetRange = Math.max(8.0, range + 4.0);
		LivingEntity target = this.activeTarget;

		if (target == null || !CombatTargets.isValidTarget(player, target) || target.isDeadOrDying()
				|| player.distanceToSqr(target) > targetRange * targetRange + 1.0E-6) {
			this.clearActiveBed();
			return;
		}

		if (!level.environmentAttributes().getValue(EnvironmentAttributes.BED_RULE, head).explodes()) {
			this.clearActiveBed();
			return;
		}

		Vec3 center = Vec3.atCenterOf(head);
		Direction facing = state.getValue(HorizontalDirectionalBlock.FACING);
		BlockPos foot = head.relative(facing.getOpposite());
		// Vanilla removes both bed halves before exploding, so the bed must not
		// count as cover for the exposure rays.
		float targetDamage = AutoCrystalMod.estimateExplosionDamageAt(level, target, center,
				ExplosionSafety.AURA_EXPLOSION_RADIUS, head, foot);
		float selfDamage = AutoCrystalMod.estimateExplosionDamageAt(level, player, center,
				ExplosionSafety.AURA_EXPLOSION_RADIUS, head, foot);
		List<LivingEntity> protectedEntities = ExplosionSafety.protectedEntities(level, player, range);

		if (!ExplosionSafety.passes(level, player, target, center, targetDamage, selfDamage, protectedEntities,
				this.maxSelfDamage.get().floatValue(), this.minHealthAfterBlast.get().floatValue(),
				this.minTargetDamage.get().floatValue(), this.allowLethalIfHoldingTotem.get(), head, foot)) {
			InventoryManager.releaseHotbar(OWNER);
			return;
		}

		if (this.placeCooldown > 0) {
			InventoryManager.releaseHotbar(OWNER);
			return;
		}

		if (this.tryDetonate(client, player, head)) {
			this.activeBedHead = null;
			this.activeTarget = null;
			this.activeBedTicks = 0;
			this.placeCooldown = this.actionDelayTicks();
		} else {
			this.placeCooldown = FAILURE_COOLDOWN_TICKS;
		}
	}

	/** Places one bed on the chosen support face; the head goes toward your facing. */
	private boolean tryPlaceBed(Minecraft client, LocalPlayer player, BedCandidate candidate) {
		int bedSlot = this.findBedSlot(player);

		if (bedSlot < 0 || client.gameMode == null || client.level == null) {
			return false;
		}

		int selected = player.getInventory().getSelectedSlot();

		if (bedSlot != selected) {
			if (!InventoryManager.selectHotbar(OWNER, InventoryManager.PRIORITY_BED_AURA, bedSlot,
					this.restorePreviousSlot.get())) {
				return false;
			}

			if (!InventoryManager.ownsHotbar(OWNER) || player.getInventory().getSelectedSlot() != bedSlot
					|| !this.isBedItem(player.getMainHandItem())) {
				InventoryManager.releaseHotbar(OWNER);
				return false;
			}
		}

		if (!this.isBedItem(player.getMainHandItem())) {
			InventoryManager.releaseHotbar(OWNER);
			return false;
		}

		BlockHitResult hit = new BlockHitResult(candidate.hitVec(), candidate.face(), candidate.supportPos(), false);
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

	/**
	 * Detonates the bed by using its head block. BedBlock.useWithoutItem runs
	 * before any held item use, so no hotbar swap is needed.
	 */
	private boolean tryDetonate(Minecraft client, LocalPlayer player, BlockPos head) {
		if (client.gameMode == null || client.level == null) {
			return false;
		}

		BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(head), Direction.UP, head, false);
		InteractionResult result = client.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit);

		if (result.consumesAction()) {
			client.gameRenderer.itemInHandRenderer.itemUsed(InteractionHand.MAIN_HAND);
			player.swing(InteractionHand.MAIN_HAND);
			return true;
		}

		return false;
	}

	private int findBedSlot(LocalPlayer player) {
		int selected = player.getInventory().getSelectedSlot();

		if (this.isBedSlot(player, selected)) {
			return selected;
		}

		for (int slot = 0; slot < HOTBAR_SLOTS; slot++) {
			if (slot != selected && this.isBedSlot(player, slot)) {
				return slot;
			}
		}

		return -1;
	}

	private boolean isBedSlot(LocalPlayer player, int slot) {
		if (InventoryManager.isSlotLockedByOther(OWNER, HOTBAR_MENU_SLOT_START + slot)) {
			return false;
		}

		return this.isBedItem(player.getInventory().getItem(slot));
	}

	private boolean isBedItem(ItemStack stack) {
		return !stack.isEmpty() && stack.getItem() instanceof BlockItem blockItem
				&& blockItem.getBlock() instanceof BedBlock;
	}

	/** Finds the best foot spot above a sturdy support face for a new bed. */
	private BedCandidate findBestBase(Minecraft client, LocalPlayer player, LivingEntity target, double range) {
		Level level = client.level;

		if (level == null) {
			return null;
		}

		Vec3 eye = player.getEyePosition();
		double rangeSq = range * range + 1.0E-6;
		int radius = (int) Math.ceil(range);
		BlockPos origin = player.blockPosition();
		Direction facing = player.getDirection();
		List<BedCandidate> candidates = new ArrayList<>();
		List<LivingEntity> protectedEntities = ExplosionSafety.protectedEntities(level, player, range);

		for (int dx = -radius; dx <= radius; dx++) {
			for (int dy = -radius; dy <= radius; dy++) {
				for (int dz = -radius; dz <= radius; dz++) {
					BlockPos foot = new BlockPos(origin.getX() + dx, origin.getY() + dy, origin.getZ() + dz);
					BlockPos supportPos = foot.below();
					BlockPos head = foot.relative(facing);

					if (!level.getBlockState(foot).isAir() || !level.getBlockState(head).isAir()
							|| !level.isEmptyBlock(foot) || !level.isEmptyBlock(head)
							|| !PlacementSupport.isSafeSupport(level, supportPos, Direction.UP)
							|| !level.getWorldBorder().isWithinBounds(foot)
							|| !level.getWorldBorder().isWithinBounds(head)) {
						continue;
					}

					if (!level.getEntities((Entity) null, new AABB(foot)).isEmpty()
							|| !level.getEntities((Entity) null, new AABB(head)).isEmpty()) {
						continue;
					}

					if (!level.environmentAttributes().getValue(EnvironmentAttributes.BED_RULE, head).explodes()) {
						continue;
					}

					Vec3 hitVec = new Vec3(foot.getX() + 0.5, foot.getY(), foot.getZ() + 0.5);
					double hitDistance = eye.distanceToSqr(hitVec);
					Vec3 center = Vec3.atCenterOf(head);
					double playerDistance = eye.distanceToSqr(center);

					if (hitDistance > rangeSq || playerDistance > rangeSq
							|| !player.isWithinBlockInteractionRange(supportPos, 1.0)) {
						continue;
					}

					if (this.raytraceCheck.get() && !this.hasFaceLineOfSight(level, player, eye, supportPos, hitVec)) {
						continue;
					}

					double targetDistance = target.getBoundingBox().getCenter().distanceToSqr(center);
					candidates.add(new BedCandidate(foot, head, supportPos, Direction.UP, hitVec, targetDistance,
							playerDistance));
				}
			}
		}

		if (candidates.isEmpty()) {
			return null;
		}

		candidates.sort(Comparator.comparingDouble(BedCandidate::targetDistance)
				.thenComparingDouble(BedCandidate::playerDistance));
		BedCandidate best = null;
		float bestTargetDamage = 0.0F;
		float bestSelfDamage = 0.0F;
		int evaluated = 0;

		for (BedCandidate candidate : candidates) {
			if (evaluated >= MAX_DAMAGE_CANDIDATES) {
				break;
			}

			Vec3 center = Vec3.atCenterOf(candidate.head());
			float targetDamage = AutoCrystalMod.estimateExplosionDamageAt(level, target, center,
					ExplosionSafety.AURA_EXPLOSION_RADIUS);
			float selfDamage = AutoCrystalMod.estimateExplosionDamageAt(level, player, center,
					ExplosionSafety.AURA_EXPLOSION_RADIUS);

			if (!ExplosionSafety.passes(level, player, target, center, targetDamage, selfDamage, protectedEntities,
					this.maxSelfDamage.get().floatValue(), this.minHealthAfterBlast.get().floatValue(),
					this.minTargetDamage.get().floatValue(), this.allowLethalIfHoldingTotem.get())) {
				continue;
			}

			evaluated++;
			boolean better = best == null
					|| isBetterDamageCandidate(targetDamage, selfDamage, bestTargetDamage, bestSelfDamage)
					|| (sameDamageCandidate(targetDamage, selfDamage, bestTargetDamage, bestSelfDamage)
							&& isCloser(candidate, best));

			if (better) {
				best = candidate;
				bestTargetDamage = targetDamage;
				bestSelfDamage = selfDamage;
			}
		}

		return best;
	}

	private boolean hasFaceLineOfSight(Level level, LocalPlayer player, Vec3 eye, BlockPos supportPos, Vec3 hitVec) {
		BlockHitResult clip = level.clip(new ClipContext(eye, hitVec, ClipContext.Block.COLLIDER,
				ClipContext.Fluid.NONE, player));
		return clip.getType() == HitResult.Type.MISS || clip.getBlockPos().equals(supportPos);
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

	private int actionDelayTicks() {
		return (int) Math.round(this.actionDelay.get());
	}

	private void clearActiveBed() {
		this.activeBedHead = null;
		this.activeTarget = null;
		this.activeBedTicks = 0;
		InventoryManager.releaseHotbar(OWNER);
	}

	private void resetState() {
		this.placeCooldown = 0;
		this.trackedPlayer = null;
		this.trackedLevel = null;
		this.clearActiveBed();
	}

	private static boolean isBetterDamageCandidate(float targetDamage, float selfDamage, float bestTargetDamage,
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

	private static boolean sameDamageCandidate(float targetDamage, float selfDamage, float bestTargetDamage,
			float bestSelfDamage) {
		return Math.abs((targetDamage - selfDamage) - (bestTargetDamage - bestSelfDamage)) <= DAMAGE_EPSILON
				&& Math.abs(targetDamage - bestTargetDamage) <= DAMAGE_EPSILON
				&& Math.abs(selfDamage - bestSelfDamage) <= DAMAGE_EPSILON;
	}

	private static boolean isCloser(BedCandidate candidate, BedCandidate best) {
		if (candidate.targetDistance() < best.targetDistance() - 1.0E-6) {
			return true;
		}

		return Math.abs(candidate.targetDistance() - best.targetDistance()) <= 1.0E-6
				&& candidate.playerDistance() < best.playerDistance() - 1.0E-6;
	}

	private record BedCandidate(BlockPos foot, BlockPos head, BlockPos supportPos, Direction face, Vec3 hitVec,
			double targetDistance, double playerDistance) {
	}
}
