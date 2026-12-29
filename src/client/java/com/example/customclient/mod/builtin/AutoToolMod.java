package com.example.customclient.mod.builtin;

import com.example.customclient.inventory.InventoryManager;
import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.setting.BooleanSetting;
import com.example.customclient.setting.ModuleEnabledSetting;
import com.example.customclient.setting.NumberSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * AutoTool: switches to the fastest tool in your hotbar while you mine a block.
 *
 * <p>It looks at the block you are attacking and compares the mining speed of
 * every hotbar item for that block. The best item is selected through the
 * shared {@link InventoryManager}. Tools below the Minimum Durability setting
 * are skipped. When you stop mining, your previous hotbar slot comes back,
 * unless Restore Slot is off. If you change the hotbar slot by hand during a
 * block, AutoTool waits until you stop attacking before it selects a tool again.
 */
public final class AutoToolMod extends ClientMod {
	public static final String ID = "auto_tool";

	private static final String OWNER = ID;
	private static final String GROUP_GENERAL = "General";

	private final ModuleEnabledSetting enabledSetting = this.add(new ModuleEnabledSetting(
			"enabled", "Enable AutoTool",
			"Turn AutoTool on or off. The card header, the mod row and the hotkey switch the same thing.",
			this::isEnabled, this::setEnabled), GROUP_GENERAL);
	private final BooleanSetting restoreSlot = this.add(new BooleanSetting(
			"restore_slot", "Restore Slot",
			"Put your previous hotbar slot back when you stop mining.", true), GROUP_GENERAL);
	private final NumberSetting minDurability = this.add(new NumberSetting(
			"min_durability", "Minimum Durability",
			"Do not select a tool whose remaining durability is below this percent. 0 allows any tool.",
			0.0, 100.0, 5.0, 5.0, "%"), GROUP_GENERAL);

	private boolean wasOwner;
	private boolean userOverride;

	public AutoToolMod() {
		super(ID, "AutoTool", "Switches to the fastest hotbar tool while you mine a block.",
				ModCategory.PLAYER_UTILITIES);
	}

	@Override
	public void onEnable() {
		this.wasOwner = false;
		this.userOverride = false;
	}

	@Override
	public void onDisable() {
		this.wasOwner = false;
		this.userOverride = false;
		InventoryManager.onModDisabled(OWNER);
	}

	@Override
	public void onTick(Minecraft client) {
		LocalPlayer player = client.player;

		boolean attacking = player != null && client.level != null && client.gameMode != null
				&& client.options != null && client.screen == null && client.getOverlay() == null
				&& !player.isDeadOrDying() && player.isAlive() && !player.isSpectator()
				&& (client.options.keyAttack.isDown() || client.gameMode.isDestroying())
				&& client.hitResult != null && client.hitResult.getType() == HitResult.Type.BLOCK
				&& client.hitResult instanceof BlockHitResult;

		if (!attacking) {
			this.wasOwner = false;
			this.userOverride = false;
			InventoryManager.releaseHotbar(OWNER);
			return;
		}

		// The player picked another slot by hand while AutoTool was active: do not fight it.
		if (this.wasOwner && !InventoryManager.ownsHotbar(OWNER) && InventoryManager.getHotbarOwner() == null) {
			this.userOverride = true;
		}

		if (this.userOverride) {
			this.wasOwner = false;
			return;
		}

		BlockHitResult hit = (BlockHitResult) client.hitResult;
		BlockState state = client.level.getBlockState(hit.getBlockPos());

		if (state.isAir()) {
			this.wasOwner = false;
			InventoryManager.releaseHotbar(OWNER);
			return;
		}

		int currentSlot = player.getInventory().getSelectedSlot();
		ItemStack currentStack = player.getInventory().getItem(currentSlot);
		boolean currentUsable = !currentStack.isEmpty() && this.durabilityOk(currentStack);

		float currentSpeed = -1.0f;
		boolean currentCorrect = false;
		if (currentUsable) {
			currentSpeed = currentStack.getDestroySpeed(state);
			currentCorrect = currentStack.isCorrectToolForDrops(state);
		}

		int bestSlot = -1;
		float bestSpeed = currentSpeed;
		boolean bestCorrect = currentCorrect;

		for (int index = 0; index < 9; index++) {
			if (index == currentSlot || InventoryManager.isSlotLockedByOther(OWNER, 36 + index)) {
				continue;
			}

			ItemStack stack = player.getInventory().getItem(index);
			if (stack.isEmpty() || !this.durabilityOk(stack)) {
				continue;
			}

			float speed = stack.getDestroySpeed(state);
			boolean correct = stack.isCorrectToolForDrops(state);

			if (speed <= 1.0f && !correct) {
				continue;
			}

			boolean better = speed > bestSpeed + 1.0E-4f
					|| (Math.abs(speed - bestSpeed) <= 1.0E-4f && correct && !bestCorrect);

			if (better) {
				bestSlot = index;
				bestSpeed = speed;
				bestCorrect = correct;
			}
		}

		if (bestSlot < 0) {
			if (InventoryManager.ownsHotbar(OWNER)) {
				InventoryManager.selectHotbar(OWNER, InventoryManager.PRIORITY_TOOL, currentSlot,
						this.restoreSlot.get());
			}
			this.wasOwner = InventoryManager.ownsHotbar(OWNER);
			return;
		}

		if (InventoryManager.selectHotbar(OWNER, InventoryManager.PRIORITY_TOOL, bestSlot, this.restoreSlot.get())) {
			this.wasOwner = InventoryManager.ownsHotbar(OWNER);
		} else {
			this.wasOwner = false;
		}
	}

	private boolean durabilityOk(ItemStack stack) {
		double minimum = this.minDurability.get();
		if (minimum <= 0.0 || !stack.isDamageableItem()) {
			return true;
		}

		int maxDamage = stack.getMaxDamage();
		if (maxDamage <= 0) {
			return true;
		}

		int remaining = maxDamage - stack.getDamageValue();
		return remaining > 0 && remaining * 100.0 / maxDamage >= minimum;
	}
}
