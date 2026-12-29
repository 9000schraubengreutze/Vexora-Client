package com.example.customclient.movement;

import net.minecraft.client.player.LocalPlayer;

/**
 * Motion flight: the module sets the player's velocity every tick.
 *
 * <p>This mode does not touch the game's flying state or flight permission. It
 * moves the local player on the client only: in singleplayer that works in
 * every game mode, on a multiplayer server it works only as far as the server
 * accepts the client's movement. It does not bypass any server check.
 */
final class MotionFlight implements FlightMode {
	@Override
	public String displayName() {
		return FlightModes.MOTION;
	}

	@Override
	public boolean isAvailable(LocalPlayer player) {
		return true;
	}

	@Override
	public boolean usesVelocityControl() {
		return true;
	}
}
