package com.example.customclient.commands;

import java.util.List;

import com.example.customclient.conflict.ConflictManager;
import com.example.customclient.conflict.HotbarLock;
import com.example.customclient.conflict.RotationLock;
import com.example.customclient.inventory.InventoryManager;
import com.example.customclient.mod.ModManager;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;

/**
 * Runtime lock branches of {@code /customclient}:
 * {@code /customclient reset} and {@code /customclient status}.
 */
final class LockCommand {
	private LockCommand() {
	}

	static LiteralArgumentBuilder<FabricClientCommandSource> resetNode(ModManager manager) {
		return literal("reset").executes(context -> reset(manager, context.getSource()));
	}

	static LiteralArgumentBuilder<FabricClientCommandSource> statusNode(ModManager manager) {
		return literal("status").executes(context -> status(manager, context.getSource()));
	}

	private static int reset(ModManager manager, FabricClientCommandSource source) {
		ConflictManager conflicts = manager.getConflicts();
		boolean hadHotbarLock = HotbarLock.isLocked();
		boolean hadRotationLock = RotationLock.isLocked();
		boolean hadHotbarOwner = InventoryManager.resetForCommand();
		boolean cleared = conflicts.resetRuntimeLocks("manual reset command");

		if (hadHotbarLock || hadRotationLock || hadHotbarOwner || cleared) {
			source.sendFeedback(Component.literal(
					"Runtime locks reset. HotbarLock and RotationLock are free.").withStyle(ChatFormatting.GREEN));
		} else {
			source.sendFeedback(Component.literal("Runtime locks are already clear.").withStyle(ChatFormatting.GRAY));
		}

		return 1;
	}

	private static int status(ModManager manager, FabricClientCommandSource source) {
		ConflictManager conflicts = manager.getConflicts();
		source.sendFeedback(Component.literal("Conflict mode: " + conflicts.getMode()
				+ " | Notifications: " + onOff(conflicts.showsNotifications())
				+ " | Debug lock logging: " + onOff(conflicts.isLockLoggingEnabled())));
		List<String> active = conflicts.describeActiveConflicts();

		if (active.isEmpty()) {
			source.sendFeedback(Component.literal("Active conflicts: none").withStyle(ChatFormatting.GREEN));
		} else {
			source.sendFeedback(Component.literal("Active conflicts (" + active.size() + "):")
					.withStyle(ChatFormatting.YELLOW));

			for (String line : active) {
				source.sendFeedback(Component.literal("- " + line).withStyle(ChatFormatting.YELLOW));
			}
		}

		String hotbarOwner = InventoryManager.getHotbarOwner();
		source.sendFeedback(Component.literal("HotbarLock: " + describeHotbarLock()
				+ " | Hotbar hold: " + (hotbarOwner == null ? "none" : hotbarOwner)));
		source.sendFeedback(Component.literal("RotationLock: " + describeRotationLock()));
		return 1;
	}

	private static String describeHotbarLock() {
		if (!HotbarLock.isLocked()) {
			return "free";
		}

		return HotbarLock.getOwner() + " (priority " + HotbarLock.getPriority()
				+ ", slot " + HotbarLock.getSlot() + ")";
	}

	private static String describeRotationLock() {
		if (!RotationLock.isLocked()) {
			return "free";
		}

		return RotationLock.getOwner() + " (priority " + RotationLock.getPriority() + ")";
	}

	private static String onOff(boolean value) {
		return value ? "ON" : "OFF";
	}
}
