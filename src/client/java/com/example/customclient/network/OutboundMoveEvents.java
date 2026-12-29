package com.example.customclient.network;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;

/**
 * Tells listeners before a client movement packet leaves the game.
 *
 * <p>The event fires from {@code ClientCommonPacketListenerImpl.send} at the
 * start of the send call, before the packet reaches the connection. A listener
 * can inspect the packet (position, rotation and ground state) and send small
 * corrective movement packets of its own before the original packet goes out.
 * The original packet is not changed and is always sent after the listeners
 * return. Packets a listener sends from inside the callback fire the event
 * again, so a listener that sends its own movement packets must ignore those
 * packets itself.
 *
 * <p>Register a listener once, for example in a mod constructor.
 */
public final class OutboundMoveEvents {
	private static final List<MoveListener> LISTENERS = new CopyOnWriteArrayList<>();

	private OutboundMoveEvents() {
	}

	/**
	 * Receives one client movement packet before it goes out.
	 */
	@FunctionalInterface
	public interface MoveListener {
		void onOutboundMove(ServerboundMovePlayerPacket packet);
	}

	/**
	 * Adds a listener that runs before every client movement packet goes out.
	 */
	public static void register(MoveListener listener) {
		LISTENERS.add(listener);
	}

	/**
	 * Calls every listener. Used by the movement packet Mixin.
	 */
	public static void fire(ServerboundMovePlayerPacket packet) {
		for (MoveListener listener : LISTENERS) {
			listener.onOutboundMove(packet);
		}
	}
}
