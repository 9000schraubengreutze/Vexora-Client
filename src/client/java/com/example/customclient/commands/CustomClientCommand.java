package com.example.customclient.commands;

import com.example.customclient.mod.ModManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;

/**
 * Root of the client-side chat commands:
 * {@code /customclient friends add|remove|list|clear},
 * {@code /customclient reset} and {@code /customclient status}.
 */
public final class CustomClientCommand {
	private CustomClientCommand() {
	}

	public static void register(ModManager manager) {
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, buildContext) -> dispatcher.register(
				literal("customclient")
						.then(FriendsCommand.branch(manager))
						.then(LockCommand.resetNode(manager))
						.then(LockCommand.statusNode(manager))));
	}
}
