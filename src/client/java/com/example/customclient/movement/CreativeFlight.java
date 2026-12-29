package com.example.customclient.movement;

/**
 * Creative Mode-style flight: the real flying state, where the game permits
 * it, with the module's own controls and speed settings.
 *
 * <p>Like Vanilla flight this needs flight permission (Creative or Spectator
 * mode, or a server that allows flying) and turns the flying state on. The
 * movement itself comes from the module's velocity controller: W A S D move,
 * Space goes up, Shift goes down, and Horizontal Speed, Vertical Speed, Speed
 * Multiplier and Disable Gravity apply.
 */
final class CreativeFlight extends AbilityFlight {
	@Override
	public String displayName() {
		return FlightModes.CREATIVE;
	}

	@Override
	public boolean usesVelocityControl() {
		return true;
	}
}
