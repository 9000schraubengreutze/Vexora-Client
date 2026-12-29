package com.example.customclient.movement;

import net.minecraft.client.player.LocalPlayer;

/**
 * One way for Fly to move the player. Every mode is its own class and is
 * listed in {@link FlightModes}. Add a mode by implementing this interface and
 * adding it to the {@link FlightModes} list; the Flight Mode setting, the GUI
 * dropdown and the Fly module follow that list.
 */
public interface FlightMode {
	/**
	 * Name shown in the Flight Mode setting.
	 */
	String displayName();

	/**
	 * True when this mode may move the player right now. Modes that use the
	 * game's flying state need the player's flight permission: Creative or
	 * Spectator mode, or a server that allows flying.
	 */
	boolean isAvailable(LocalPlayer player);

	/**
	 * True when the mode moves the player with the module's own velocity
	 * controller (see {@code PlayerTravelMixin}) instead of Minecraft's flight.
	 */
	boolean usesVelocityControl();

	/**
	 * Called every client tick while Fly is on with this mode and the mode is
	 * available. A mode that changes player state applies it here.
	 */
	default void tick(LocalPlayer player) {
	}

	/**
	 * Undoes every change this mode made to the player. Called when Fly turns
	 * off, when the mode changes, when the player loses the permission for the
	 * mode and when the world unloads. {@code player} can be null when the
	 * player is already gone.
	 */
	default void release(LocalPlayer player) {
	}
}
