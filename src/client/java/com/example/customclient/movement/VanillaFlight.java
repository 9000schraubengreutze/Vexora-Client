package com.example.customclient.movement;

/**
 * Vanilla flight: Minecraft's own flight, where the game permits it.
 *
 * <p>Fly turns on the real flying state while the player may fly. Movement,
 * gravity, ascending with Space, descending with Shift and the flight speed are
 * all handled by the game itself; the module does not change the velocity or
 * the flight speed.
 */
final class VanillaFlight extends AbilityFlight {
	@Override
	public String displayName() {
		return FlightModes.VANILLA;
	}

	@Override
	public boolean usesVelocityControl() {
		return false;
	}
}
