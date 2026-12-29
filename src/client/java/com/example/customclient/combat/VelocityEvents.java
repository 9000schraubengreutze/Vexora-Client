package com.example.customclient.combat;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Tells listeners when the game applies an incoming velocity change to the
 * local player: knockback from a server motion update and explosion pushes.
 *
 * <p>The event only observes. It runs before the game stores the new
 * velocity, and nothing is changed or cancelled. Register a listener once, for
 * example in a mod constructor. Velocity uses it for its knockback analysis.
 */
public final class VelocityEvents {
	/**
	 * Receives every incoming velocity change of the local player.
	 */
	@FunctionalInterface
	public interface Listener {
		/**
		 * @param player   the local player
		 * @param before   velocity before the change
		 * @param incoming velocity that is set (for an added push: before + push)
		 * @param push     true when the velocity was added as a push (explosion),
		 *                 false when it came as a server motion update
		 */
		void onIncomingVelocity(LocalPlayer player, Vec3 before, Vec3 incoming, boolean push);
	}

	private static final List<Listener> LISTENERS = new CopyOnWriteArrayList<>();

	private VelocityEvents() {
	}

	/**
	 * Adds a listener that runs for every incoming velocity change.
	 */
	public static void register(Listener listener) {
		LISTENERS.add(listener);
	}

	/**
	 * Calls every listener. Used by the velocity Mixin.
	 */
	public static void fire(LocalPlayer player, Vec3 before, Vec3 incoming, boolean push) {
		for (Listener listener : LISTENERS) {
			listener.onIncomingVelocity(player, before, incoming, push);
		}
	}
}
