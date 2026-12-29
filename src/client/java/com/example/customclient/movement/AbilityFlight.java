package com.example.customclient.movement;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Abilities;

/**
 * Shared base for modes that use Minecraft's real flying state.
 *
 * <p>Minecraft lets a player fly only when the player has flight permission:
 * Creative or Spectator mode, or a server that allows flying. This class turns
 * that flying state on while Fly is active, lets the game know with
 * {@code onUpdateAbilities()} (the same call the game makes after a Creative
 * double-tap on Space), and turns it off again when Fly is no longer in use.
 * It never changes the permission itself.
 */
abstract class AbilityFlight implements FlightMode {
	/** True while this mode turned the flying state on, so release turns it off. */
	private boolean enabledFlying;

	@Override
	public boolean isAvailable(LocalPlayer player) {
		return player.getAbilities().mayfly;
	}

	@Override
	public void tick(LocalPlayer player) {
		Abilities abilities = player.getAbilities();

		if (!abilities.flying) {
			// The game permits flight here (Creative, Spectator or server flight):
			// use the real flying state instead of a client-side copy.
			abilities.flying = true;
			this.enabledFlying = true;
			player.onUpdateAbilities();
		}
	}

	@Override
	public void release(LocalPlayer player) {
		if (!this.enabledFlying) {
			return;
		}

		if (player != null && player.getAbilities().flying) {
			player.getAbilities().flying = false;
			player.onUpdateAbilities();
		}

		this.enabledFlying = false;
	}
}
