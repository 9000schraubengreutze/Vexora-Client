package com.example.customclient.combat;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

/**
 * Tells listeners when the client sends an attack on an entity. The event is
 * fired from {@code MultiPlayerGameMode.attack} before the attack strength
 * ticker resets, so listeners see the same player state the server checks for
 * the hit.
 *
 * <p>Register a listener once, for example in a mod constructor. Attacks from
 * real mouse clicks, Auto Clicker and KillAura all fire the event. Listeners
 * run before the carried-item packet and the attack packet go out, so a
 * listener can select a different hotbar slot through InventoryManager and the
 * attack will use that item. Stun Slam uses this to make the triggering attack
 * the axe shield-disable hit.
 *
 * <p>After-listeners run at the end of the same {@code attack} call, after the
 * attack packet has gone out and after the local attack has started. A module
 * can use them to clean up state it set up for that hit. After-listeners must
 * not need to change the slot or item of the hit, because the packet is
 * already sent.
 */
public final class AttackEvents {
	private static final List<BiConsumer<Player, Entity>> LISTENERS = new CopyOnWriteArrayList<>();
	private static final List<BiConsumer<Player, Entity>> AFTER_LISTENERS = new CopyOnWriteArrayList<>();

	private AttackEvents() {
	}

	/**
	 * Adds a listener that runs before every attack the client sends.
	 */
	public static void register(BiConsumer<Player, Entity> listener) {
		LISTENERS.add(listener);
	}

	/**
	 * Adds a listener that runs at the end of every attack, after the attack
	 * packet has gone out.
	 */
	public static void registerAfter(BiConsumer<Player, Entity> listener) {
		AFTER_LISTENERS.add(listener);
	}

	/**
	 * Calls every listener. Used by the attack Mixin.
	 */
	public static void fire(Player player, Entity target) {
		for (BiConsumer<Player, Entity> listener : LISTENERS) {
			listener.accept(player, target);
		}
	}

	/**
	 * Calls every after-listener. Used by the attack Mixin.
	 */
	public static void fireAfter(Player player, Entity target) {
		for (BiConsumer<Player, Entity> listener : AFTER_LISTENERS) {
			listener.accept(player, target);
		}
	}
}
