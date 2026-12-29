package com.example.customclient.commands;

import java.util.List;

import com.example.customclient.combat.Friends;
import com.example.customclient.config.ConfigManager;
import com.example.customclient.mod.ModManager;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;

/**
 * Friend-list branch of {@code /customclient}:
 * {@code /customclient friends add|remove|list|clear}.
 */
final class FriendsCommand {
	private FriendsCommand() {
	}

	static LiteralArgumentBuilder<FabricClientCommandSource> branch(ModManager manager) {
		return literal("friends")
				.then(literal("add")
						.then(argument("name", StringArgumentType.word())
								.executes(context -> add(manager, context.getSource(),
										StringArgumentType.getString(context, "name")))))
				.then(literal("remove")
						.then(argument("name", StringArgumentType.word())
								.suggests((context, builder) -> {
									for (String name : Friends.getNames()) {
										builder.suggest(name);
									}

									return builder.buildFuture();
								})
								.executes(context -> remove(manager, context.getSource(),
										StringArgumentType.getString(context, "name")))))
				.then(literal("list").executes(context -> list(context.getSource())))
				.then(literal("clear").executes(context -> clear(manager, context.getSource())));
	}

	private static int add(ModManager manager, FabricClientCommandSource source, String name) {
		if (!Friends.isValidName(name)) {
			source.sendError(Component.literal("Use a player name with 1 to 16 letters, numbers or _."));
			return 0;
		}

		if (!Friends.add(name)) {
			source.sendError(Component.literal(name + " is already on your friends list."));
			return 0;
		}

		ConfigManager.save(manager);
		source.sendFeedback(Component.literal("Added " + name + " to your friends list.").withStyle(ChatFormatting.GREEN));
		return 1;
	}

	private static int remove(ModManager manager, FabricClientCommandSource source, String name) {
		if (!Friends.isValidName(name)) {
			source.sendError(Component.literal("Use a player name with 1 to 16 letters, numbers or _."));
			return 0;
		}

		if (!Friends.remove(name)) {
			source.sendError(Component.literal(name + " is not on your friends list."));
			return 0;
		}

		ConfigManager.save(manager);
		source.sendFeedback(Component.literal("Removed " + name + " from your friends list.").withStyle(ChatFormatting.YELLOW));
		return 1;
	}

	private static int list(FabricClientCommandSource source) {
		List<String> names = Friends.getNames();

		if (names.isEmpty()) {
			source.sendFeedback(Component.literal("Your friends list is empty.").withStyle(ChatFormatting.GRAY));
			return 0;
		}

		source.sendFeedback(Component.literal("Friends (" + names.size() + "): " + String.join(", ", names)));
		return names.size();
	}

	private static int clear(ModManager manager, FabricClientCommandSource source) {
		if (!Friends.clear()) {
			source.sendFeedback(Component.literal("Your friends list is already empty.").withStyle(ChatFormatting.GRAY));
			return 0;
		}

		ConfigManager.save(manager);
		source.sendFeedback(Component.literal("Cleared your friends list.").withStyle(ChatFormatting.GREEN));
		return 1;
	}
}
