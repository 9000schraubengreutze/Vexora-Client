package com.example.customclient.mod.builtin;

import java.util.List;

import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.setting.BooleanSetting;
import com.example.customclient.setting.ModeSetting;
import com.example.customclient.setting.ModuleEnabledSetting;
import com.example.customclient.setting.NumberSetting;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Movement mod: NoWeb. Removes or lowers the movement slowdown that cobwebs
 * cause.
 *
 * <p>Minecraft slows you inside a cobweb in {@code WebBlock.entityInside}:
 * every tick the block calls {@code Entity.makeStuckInBlock} with the vector
 * (0.25, 0.05, 0.25), or (0.5, 0.25, 0.5) with the Weaving effect. That method
 * resets the fall distance and stores the vector in
 * {@code Entity.stuckSpeedMultiplier}. On the next {@code Entity.move} the
 * game multiplies that tick's movement by the vector and then sets the
 * velocity to zero, so a cobweb both scales your movement down and stops your
 * momentum.
 *
 * <p>{@code EntityNoWebMixin} steps in at two places, for the local player and
 * a cobweb block only:
 * <ul>
 * <li>{@code Entity.makeStuckInBlock}: {@link #stuckVector(LocalPlayer)}
 * returns the vector to use instead of the vanilla one. The fall distance
 * reset stays, so a cobweb still catches a fall.</li>
 * <li>{@code Entity.move}: {@link #keptVelocity(LocalPlayer, Vec3)} returns
 * the velocity to set instead of zero when the plan keeps momentum on an
 * axis.</li>
 * </ul>
 * Nothing else changes: collision, other blocks that stick (powder snow),
 * other entities, the Weaving bonus in Vanilla mode, liquids and all other
 * game code run as usual. The mod is stateless per world: the small plan for
 * the next move is replaced on every cobweb contact, used on the next move,
 * and cleared when the mod is switched off or another block sticks the
 * player.
 *
 * <p>Modes:
 * <ul>
 * <li><b>Vanilla</b>: normal Minecraft cobweb behaviour; NoWeb changes
 * nothing.</li>
 * <li><b>Cancel</b>: the slowdown vector is cancelled to (1, 1, 1): movement
 * is not scaled on either axis, but the cobweb still clears your velocity each
 * tick as in vanilla. You walk in a web four times faster than vanilla and
 * fall much faster, but the web still holds you.</li>
 * <li><b>Custom</b>: the switches and sliders decide, axis by axis. Remove
 * Horizontal Slowdown ON gives horizontal scale 1.0 and keeps horizontal
 * momentum (normal walking in the web); OFF uses Horizontal Speed (with
 * Custom Speed ON) or the vanilla 0.25, and Preserve Momentum decides whether
 * the horizontal velocity is kept. Remove Vertical Slowdown ON gives vertical
 * scale 1.0 and keeps vertical velocity (normal jumping and falling); OFF uses
 * Vertical Speed (with Custom Speed ON) or the vanilla 0.05, and the cobweb
 * clears the vertical velocity each tick as in vanilla.</li>
 * <li><b>Full</b>: the cobweb does not stick at all: the vector is zero, so
 * you move, sprint, jump and fall through it as in open air. The fall distance
 * reset stays.</li>
 * </ul>
 *
 * <p>Bunny Hop works in cobwebs too, but a hop that NoWeb lets go faster than
 * the vanilla cobweb rules expect can trip the game's own server check in
 * singleplayer (the log says "moved wrongly") or anti-cheat on a server, which
 * pulls you back for a moment inside the web. NoWeb does not change Bunny
 * Hop's speed; lower Bunny Hop's speeds or pick a slower NoWeb mode if that
 * happens.
 *
 * <p>The mod changes only your own client-side movement. It does not hide
 * anything from a server and does not bypass anti-cheat checks; on a
 * multiplayer server the movement is valid only as far as the server accepts
 * it.
 */
public final class NoWebMod extends ClientMod {
	public static final String ID = "no_web";

	private static final String GROUP_GENERAL = "General";
	private static final String GROUP_MOVEMENT = "Movement";
	private static final String MODE_VANILLA = "Vanilla";
	private static final String MODE_CANCEL = "Cancel";
	private static final String MODE_CUSTOM = "Custom";
	private static final String MODE_FULL = "Full";

	/** Horizontal cobweb multiplier that Minecraft uses: 0.25. */
	private static final float VANILLA_HORIZONTAL = 0.25F;
	/** Vertical cobweb multiplier that Minecraft uses: 0.05. */
	private static final float VANILLA_VERTICAL = 0.05F;

	/** The registered instance; the mixin reads the settings from it. */
	private static NoWebMod instance;

	/** Plan for the next stuck move of the local player, or null when there is none. */
	private static MovePlan plan;

	/** One cobweb contact: the player it belongs to and the velocity parts to keep on the next move. */
	private record MovePlan(LocalPlayer player, boolean keepHorizontal, boolean keepVertical) {
	}

	private final ModuleEnabledSetting enabled = this.add(new ModuleEnabledSetting(
			"enabled", "Enable NoWeb",
			"ON: NoWeb works as the Mode says. OFF: normal Minecraft cobweb movement.",
			this::isEnabled, this::setEnabled), GROUP_GENERAL);

	private final ModeSetting mode = this.add(new ModeSetting(
			"mode", "Mode",
			"Vanilla: normal Minecraft cobweb behaviour; NoWeb changes nothing. Cancel: the cobweb "
					+ "slowdown multipliers are cancelled to 1.0, but the cobweb still clears your velocity each "
					+ "tick. Custom: the switches and sliders below decide. Full: the cobweb does not stick at "
					+ "all; you move, jump and fall through it as in open air.",
			List.of(MODE_VANILLA, MODE_CANCEL, MODE_CUSTOM, MODE_FULL), MODE_FULL), GROUP_GENERAL);

	private final BooleanSetting customSpeed = this.add(new BooleanSetting(
			"custom_speed", "Custom Speed",
			"Custom mode only. ON: Horizontal Speed and Vertical Speed set the cobweb multipliers. OFF: "
					+ "those sliders are not used; an axis whose slowdown is not removed keeps the vanilla "
					+ "multiplier (0.25 horizontal, 0.05 vertical).",
			true), GROUP_GENERAL);

	private final NumberSetting horizontalSpeed = this.add(new NumberSetting(
			"horizontal_speed", "Horizontal Speed",
			"Custom mode with Custom Speed ON: horizontal multiplier inside a cobweb. 1.0 is no slowdown "
					+ "scaling (open-air scale), 0.25 is the vanilla cobweb horizontal multiplier. Used while "
					+ "Remove Horizontal Slowdown is OFF.",
			0.05, 1.00, 0.05, 0.25), GROUP_MOVEMENT);

	private final NumberSetting verticalSpeed = this.add(new NumberSetting(
			"vertical_speed", "Vertical Speed",
			"Custom mode with Custom Speed ON: vertical multiplier inside a cobweb. 1.0 is no slowdown "
					+ "scaling (open-air scale), 0.05 is the vanilla cobweb vertical multiplier. Used while "
					+ "Remove Vertical Slowdown is OFF.",
			0.05, 1.00, 0.05, 0.05), GROUP_MOVEMENT);

	private final BooleanSetting removeHorizontalSlowdown = this.add(new BooleanSetting(
			"remove_horizontal_slowdown", "Remove Horizontal Slowdown",
			"Custom mode. ON: no horizontal cobweb slowdown: horizontal scale 1.0 and horizontal momentum "
					+ "kept, so you walk in a cobweb at normal speed. OFF: the horizontal slowdown applies; see "
					+ "Horizontal Speed and Preserve Momentum.",
			true), GROUP_MOVEMENT);

	private final BooleanSetting removeVerticalSlowdown = this.add(new BooleanSetting(
			"remove_vertical_slowdown", "Remove Vertical Slowdown",
			"Custom mode. ON: no vertical cobweb slowdown: vertical scale 1.0 and vertical velocity kept, "
					+ "so you jump and fall in a cobweb as in open air. OFF: the vertical slowdown applies; see "
					+ "Vertical Speed.",
			false), GROUP_MOVEMENT);

	private final BooleanSetting preserveMomentum = this.add(new BooleanSetting(
			"preserve_momentum", "Preserve Momentum",
			"Custom mode. ON: your horizontal momentum is kept in a cobweb: the cobweb does not stop you, "
					+ "and only the horizontal multiplier lowers your speed. OFF: the cobweb clears your "
					+ "horizontal velocity each tick, as in vanilla. Has no effect while Remove Horizontal "
					+ "Slowdown is ON.",
			true), GROUP_MOVEMENT);

	public NoWebMod() {
		super(ID, "NoWeb",
				"Removes or lowers the movement slowdown that cobwebs cause.",
				ModCategory.MOVEMENT);
		instance = this;
	}

	@Override
	public void onDisable() {
		clearPlan();
	}

	/**
	 * Returns the vector to use instead of the vanilla cobweb vector, or null
	 * when the vanilla vector must stay.
	 *
	 * <p>Called by {@code EntityNoWebMixin} at the head of
	 * {@code Entity.makeStuckInBlock} for the local player and a cobweb block.
	 * Vec3.ZERO means the cobweb must not stick at all. Any other vector is
	 * stored by the mixin and used by the next move: the movement of that tick
	 * is multiplied by it. The method also sets the plan for the velocity
	 * reset of that move: the mod then knows which velocity parts to keep.
	 */
	public static Vec3 stuckVector(LocalPlayer player) {
		NoWebMod mod = instance;

		if (mod == null || !mod.isEnabled()) {
			return null;
		}

		String currentMode = mod.mode.get();

		if (MODE_VANILLA.equals(currentMode)) {
			return null;
		}

		if (MODE_FULL.equals(currentMode)) {
			// No stick at all: the web moves the player like open air.
			clearPlan();
			return Vec3.ZERO;
		}

		float horizontal;
		float vertical;
		boolean keepHorizontal;
		boolean keepVertical;

		if (MODE_CANCEL.equals(currentMode)) {
			// Scaling cancelled, vanilla velocity reset stays.
			horizontal = 1.0F;
			vertical = 1.0F;
			keepHorizontal = false;
			keepVertical = false;
		} else {
			boolean useSliders = mod.customSpeed.get();

			if (mod.removeHorizontalSlowdown.get()) {
				horizontal = 1.0F;
				keepHorizontal = true;
			} else {
				horizontal = useSliders ? (float) (double) mod.horizontalSpeed.get() : VANILLA_HORIZONTAL;
				keepHorizontal = mod.preserveMomentum.get();
			}

			if (mod.removeVerticalSlowdown.get()) {
				vertical = 1.0F;
				keepVertical = true;
			} else {
				vertical = useSliders ? (float) (double) mod.verticalSpeed.get() : VANILLA_VERTICAL;
				keepVertical = false;
			}
		}

		plan = new MovePlan(player, keepHorizontal, keepVertical);
		return new Vec3(horizontal, vertical, horizontal);
	}

	/**
	 * Returns the velocity to set instead of zero after a stuck move, or null
	 * when the vanilla reset must stay.
	 *
	 * <p>Called by {@code EntityNoWebMixin} in {@code Entity.move} where the
	 * game clears the velocity after it used the stuck vector. The plan is
	 * used once and cleared. A part that the plan keeps continues with the
	 * normal friction and gravity of the game.
	 */
	public static Vec3 keptVelocity(LocalPlayer player, Vec3 velocity) {
		MovePlan current = plan;

		if (current == null || current.player() != player) {
			return null;
		}

		plan = null;
		return new Vec3(
				current.keepHorizontal() ? velocity.x : 0.0,
				current.keepVertical() ? velocity.y : 0.0,
				current.keepHorizontal() ? velocity.z : 0.0);
	}

	/**
	 * Drops the plan for the next move. Called when the mod is switched off and
	 * when another block sticks the local player, so the plan never outlives
	 * the cobweb contact it belongs to.
	 */
	public static void clearPlan() {
		plan = null;
	}
}
