package com.example.customclient.combat;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * Tells listeners when the client uses an item with the use key (right click).
 * The event is fired from {@code MultiPlayerGameMode.useItem} at the start of
 * the method, before the use packet is built and before the item is consumed.
 * The stack is the stack in the used hand before use. A listener may change
 * the player's rotation, and the use packet then carries that rotation.
 *
 * <p>Register a listener once, for example in a mod constructor. Real right
 * clicks on items and Auto Clicker's queued right clicks go through this method
 * when the game uses an item. Block interactions use a separate path.
 */
public final class UseItemEvents {
	private static final List<UseListener> LISTENERS = new CopyOnWriteArrayList<>();

	private UseItemEvents() {
	}

	/**
	 * Receives one item use before it is sent and applied.
	 */
	@FunctionalInterface
	public interface UseListener {
		void onUseItem(Player player, InteractionHand hand, ItemStack stack);
	}

	/**
	 * Adds a listener that runs before every item use.
	 */
	public static void register(UseListener listener) {
		LISTENERS.add(listener);
	}

	/**
	 * Calls every listener. Used by the MultiPlayerGameMode Mixin.
	 */
	public static void fire(Player player, InteractionHand hand, ItemStack stack) {
		for (UseListener listener : LISTENERS) {
			listener.onUseItem(player, hand, stack);
		}
	}
}
