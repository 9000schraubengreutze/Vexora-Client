package com.example.customclient.mod.builtin;

import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.mod.SprintKeyHold;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;

/**
 * Movement mod: sprints automatically while you move forward.
 *
 * <p>It holds Minecraft's own sprint key while you move forward, also diagonally
 * with W + A or W + D. The vanilla player reads that key every tick, so the game
 * starts sprint again on the first tick its rules allow it, for example after a
 * knockback or a collision. Moving backward or only sideways never holds the key.
 * Vanilla rules still decide when sprint is possible at all (sneaking, food, item
 * use, water, vehicles, walls).
 */
public final class AutoSprintMod extends ClientMod {
	public static final String ID = "auto_sprint";

	/** The sprint key while this mod holds it down, otherwise null. */
	private KeyMapping heldSprintKey;

	public AutoSprintMod() {
		super(ID, "AutoSprint", "Sprints while you move forward, also diagonally. Vanilla rules decide when you can sprint.", ModCategory.MOVEMENT);
	}

	@Override
	public void onTick(Minecraft client) {
		if (client.options == null) {
			return;
		}

		LocalPlayer player = client.player;
		boolean movingForward = player != null && player.input.hasForwardImpulse() && !player.isShiftKeyDown();

		if (movingForward) {
			// Hold the sprint key. The vanilla player reads it every tick and starts sprint again as
			// soon as its own rules allow it, so knockbacks and collisions only pause sprint.
			KeyMapping sprintKey = client.options.keySprint;
			SprintKeyHold.hold(ID, sprintKey);
			this.heldSprintKey = sprintKey;
			return;
		}

		this.releaseSprintKey();
	}

	@Override
	public void onDisable() {
		this.releaseSprintKey();
	}

	/**
	 * Stops holding the sprint key, so sprint is not forced any more.
	 */
	private void releaseSprintKey() {
		if (this.heldSprintKey != null) {
			SprintKeyHold.release(ID, this.heldSprintKey);
			this.heldSprintKey = null;
		}
	}
}
