package com.example.customclient.mod.builtin;

import com.example.customclient.conflict.ConflictGroup;

import java.util.List;

import com.example.customclient.CustomClient;
import com.example.customclient.combat.AttackEvents;
import com.example.customclient.combat.CombatTargets;
import com.example.customclient.inventory.InventoryManager;
import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.mod.ModManager;
import com.example.customclient.setting.BooleanSetting;
import com.example.customclient.setting.ModeSetting;
import com.example.customclient.setting.ModuleEnabledSetting;
import com.example.customclient.setting.NumberSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Mace Swap: swaps your hotbar slot to a Mace for the tick your attack goes
 * out, then switches back to the item you held before.
 *
 * <p>The module listens to outgoing attacks through {@link AttackEvents}.
 * That event runs at the start of {@code MultiPlayerGameMode.attack}, before
 * the carried-item packet and the attack packet go out. When a Mace is in
 * hotbar slots 0 to 8, the module takes the hotbar through
 * {@link InventoryManager}, selects the Mace, and lets the attack packet go
 * out with the Mace in hand. After Switch Back Delay ticks it releases the
 * hotbar, which puts your previous slot back. With Switch Back Delay 0 the
 * slot comes back at the end of the same tick as the hit; with a higher value
 * the Mace stays in your hand for that many more ticks, and any attack you
 * make during that hold time uses the Mace. Another valid attack during that
 * hold time refreshes the delay.
 *
 * <p>Optional conditions limit when a swap starts. Only While Falling needs
 * you in the air with fall distance above zero. Minimum Fall Distance needs at
 * least that many blocks of fall distance and works with Only While Falling on
 * or off. Only From Sword/Axe needs a sword or axe (the game's sword or axe
 * item tag) in your main hand before the swap. Target Filter limits targets
 * to Players Only (other players) or All Entities (players, mobs, animals and
 * other living entities). If you already hold a Mace, the module does nothing
 * because the attack already uses a Mace. If no Mace is in the hotbar, or
 * another module with a higher hotbar priority holds the slot, the attack goes
 * out normally and no slot changes. The one deliberate exception is Stun
 * Slam's shield-break hit: when Stun Slam holds an axe for a blocking target,
 * Mace Swap leaves that hit as the axe hit and does not swap. A manual slot
 * change, an open screen, a loading overlay, death, a disappearing Mace or
 * disabling the module ends the hold safely and puts your previous slot back
 * only when the module still owns the hotbar. All settings use the normal
 * {@link ClientMod} settings and are saved in the config.
 */
public final class MaceSwapMod extends ClientMod {
	public static final String ID = "mace_swap";

	public static final String TARGET_PLAYERS_ONLY = "Players Only";
	public static final String TARGET_ALL_ENTITIES = "All Entities";

	private static final String OWNER = ID;
	private static final String GROUP_GENERAL = "General";
	private static final int HOTBAR_SLOTS = 9;
	/** Menu slot offset of hotbar slot 0 in the player inventory menu. */
	private static final int HOTBAR_MENU_SLOT_START = 36;

	private final ModuleEnabledSetting enabledSetting = this.add(new ModuleEnabledSetting(
			"enabled", "Enable Mace Swap",
			"Turn Mace Swap on or off. The card header, the mod row and the hotkey switch the same thing.",
			this::isEnabled, this::setEnabled), GROUP_GENERAL);
	private final BooleanSetting onlyWhileFalling = this.add(new BooleanSetting(
			"only_while_falling", "Only While Falling",
			"Swap to Mace only while you are falling: in the air with fall distance above zero. When off, "
					+ "attacks on the ground and in the air can start a swap.",
			false), GROUP_GENERAL);
	private final NumberSetting minimumFallDistance = this.add(new NumberSetting(
			"minimum_fall_distance", "Minimum Fall Distance",
			"Blocks of fall distance needed before a swap can start. 0 accepts any attack; higher values wait "
					+ "until you have fallen at least that far. It applies with Only While Falling on or off.",
			0.0, 20.0, 0.5, 0.0, " blocks"), GROUP_GENERAL);
	private final BooleanSetting onlyFromSwordAxe = this.add(new BooleanSetting(
			"only_from_sword_axe", "Only From Sword/Axe",
			"Swap only when the item in your main hand before the swap is a sword or an axe (the game's sword "
					+ "or axe item tag).",
			false), GROUP_GENERAL);
	private final ModeSetting targetFilter = this.add(new ModeSetting(
			"target_filter", "Target Filter",
			"Which attacked entities can start a swap: Players Only (other players) or All Entities (players, "
					+ "mobs, animals and other living entities).",
			List.of(TARGET_PLAYERS_ONLY, TARGET_ALL_ENTITIES), TARGET_PLAYERS_ONLY), GROUP_GENERAL);
	private final NumberSetting switchBackDelay = this.add(new NumberSetting(
			"switch_back_delay", "Switch Back Delay",
			"Game ticks to keep the Mace in your hand after the hit before switching back. 0 puts your "
					+ "previous slot back at the end of the hit tick. While the Mace is held, any attack you make uses "
					+ "the Mace. 20 ticks = 1 second, 1 tick = 50 ms.",
			0.0, 60.0, 1.0, 0.0, " ticks"), GROUP_GENERAL);

	/** True while the module holds the hotbar with a Mace selected for a hit. */
	private boolean holdingMace;
	/** Ticks left before the Mace hold ends; includes the hit tick. */
	private int holdTicks;
	/** Hotbar slot of the Mace selected for the current hold. */
	private int maceSlot = -1;
	/** True when the item held before the swap was a sword or an axe. */
	private boolean originSwordAxe;

	public MaceSwapMod() {
		super(ID, "Mace Swap",
				"Swaps to a Mace for your attack, then switches back to your previous item.",
				ModCategory.MACE);
		this.addConflictGroups(ConflictGroup.MACE_SWAP);
		AttackEvents.register(this::onAttack);
	}

	@Override
	public void onEnable() {
		this.resetSwap();
	}

	@Override
	public void onDisable() {
		this.resetSwap();
		InventoryManager.onModDisabled(OWNER);
	}

	/**
	 * Called by {@link AttackEvents} at the start of every attack, before the
	 * carried-item packet and the attack packet go out. Selecting the Mace here
	 * makes this hit use the Mace.
	 */
	private void onAttack(Player attacker, Entity target) {
		if (!(attacker instanceof LocalPlayer player)) {
			return;
		}

		if (ElytraMacingMod.isOrchestrating()) {
			if (this.holdingMace) {
				this.resetSwap();
			}

			return;
		}

		Minecraft client = Minecraft.getInstance();

		if (client.player != player || !this.isEnabled() || !this.canWork(client, player)) {
			return;
		}

		if (this.holdingMace) {
			if (InventoryManager.ownsHotbar(OWNER) && player.getMainHandItem().is(Items.MACE)) {
				if (this.canRefreshHold(player, target)) {
					this.holdTicks = this.switchBackDelayTicks() + 1;
				}

				return;
			}

			// Ownership was lost, the Mace left the hand or another module took the hotbar. End this hold safely.
			this.resetSwap();
		}

		if (player.getMainHandItem().is(Items.MACE)) {
			// The attack already uses a Mace; there is nothing to swap.
			return;
		}

		if (!this.conditionsAllow(player) || !this.isValidTarget(player, target)
				|| !this.originAllowsSwap(player.getMainHandItem())) {
			return;
		}

		if (this.stunSlamWillHandle(player, target)) {
			// Stun Slam handles this blocking target; leave that hit as the axe shield-break hit.
			return;
		}

		int maceSlot = this.findMaceSlot(player);

		if (maceSlot < 0) {
			return;
		}

		boolean originSwordAxe = isSwordOrAxe(player.getMainHandItem());

		if (!InventoryManager.selectHotbar(OWNER, InventoryManager.PRIORITY_MACE_SWAP, maceSlot, true)) {
			return;
		}

		if (!InventoryManager.ownsHotbar(OWNER) || player.getInventory().getSelectedSlot() != maceSlot
				|| !player.getMainHandItem().is(Items.MACE)) {
			InventoryManager.releaseHotbar(OWNER);
			return;
		}

		this.holdingMace = true;
		this.holdTicks = this.switchBackDelayTicks() + 1;
		this.maceSlot = maceSlot;
		this.originSwordAxe = originSwordAxe;
	}

	@Override
	public void onTick(Minecraft client) {
		if (ElytraMacingMod.isOrchestrating()) {
			this.resetSwap();
			return;
		}

		LocalPlayer player = client.player;

		if (player == null || client.level == null || client.gameMode == null || client.options == null
				|| player.isDeadOrDying() || !player.isAlive() || player.isSpectator()) {
			this.resetSwap();
			return;
		}

		if (!this.holdingMace) {
			if (InventoryManager.ownsHotbar(OWNER)) {
				InventoryManager.releaseHotbar(OWNER);
			}

			return;
		}

		if (client.getOverlay() != null || client.screen != null || !InventoryManager.ownsHotbar(OWNER)
				|| player.getInventory().getSelectedSlot() != this.maceSlot
				|| !player.getMainHandItem().is(Items.MACE)) {
			this.resetSwap();
			return;
		}

		if (this.holdTicks > 0) {
			this.holdTicks--;
		}

		if (this.holdTicks <= 0) {
			this.resetSwap();
		}
	}

	/** True when an attack during an active Mace hold would start a swap on its own. */
	private boolean canRefreshHold(LocalPlayer player, Entity target) {
		if (!this.conditionsAllow(player) || !this.isValidTarget(player, target)) {
			return false;
		}

		return !this.onlyFromSwordAxe.get() || this.originSwordAxe;
	}

	/** Applies Only While Falling and Minimum Fall Distance at the start of an attack. */
	private boolean conditionsAllow(LocalPlayer player) {
		if (this.onlyWhileFalling.get() && !isFalling(player)) {
			return false;
		}

		double minimum = this.minimumFallDistance.get();
		return minimum <= 0.0 || player.fallDistance >= minimum;
	}

	/** Applies Only From Sword/Axe to the item held before the swap. */
	private boolean originAllowsSwap(ItemStack origin) {
		return !this.onlyFromSwordAxe.get() || isSwordOrAxe(origin);
	}

	/** True when the attacked living entity passes Target Filter and is still a valid attack target. */
	private boolean isValidTarget(LocalPlayer player, Entity target) {
		if (!(target instanceof LivingEntity living) || !CombatTargets.isValidTarget(player, living)) {
			return false;
		}

		if (TARGET_PLAYERS_ONLY.equals(this.targetFilter.get())) {
			return living instanceof Player;
		}

		return true;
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

	private boolean stunSlamWillHandle(LocalPlayer player, Entity target) {
		ModManager manager = CustomClient.getModManager();
		return manager != null && manager.getMod(StunSlamMod.ID) instanceof StunSlamMod stun
				&& stun.handlesBlockingTarget(player, target);
	}

	private static boolean isSwordOrAxe(ItemStack stack) {
		return !stack.isEmpty() && (stack.is(ItemTags.SWORDS) || stack.is(ItemTags.AXES));
	}

	private static boolean isFalling(LocalPlayer player) {
		return !player.onGround() && player.fallDistance > 0.0;
	}

	private int switchBackDelayTicks() {
		return (int) Math.round(this.switchBackDelay.get());
	}

	/** Ends the hold and releases the hotbar, restoring the previous slot when the module still owns it. */
	private void resetSwap() {
		this.holdingMace = false;
		this.holdTicks = 0;
		this.maceSlot = -1;
		this.originSwordAxe = false;
		InventoryManager.releaseHotbar(OWNER);
	}

	private boolean canWork(Minecraft client, LocalPlayer player) {
		return player != null && client.player == player && client.level != null && client.gameMode != null
				&& client.options != null && client.screen == null && client.getOverlay() == null
				&& !player.isDeadOrDying() && player.isAlive() && !player.isSpectator();
	}
}
