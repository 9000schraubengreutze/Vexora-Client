package com.example.customclient.mod.builtin;

import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.render.PearlTrajectoryRenderer;
import com.example.customclient.setting.BooleanSetting;
import com.example.customclient.setting.ColorSetting;
import com.example.customclient.setting.NumberSetting;

/**
 * Render mod: PearlTrajectory. Predicts and draws the flight path and block
 * impact point of Ender Pearls, both as a preview while you hold one and as
 * the remaining arc of pearls already in flight. Wind Charges, arrows and
 * splash potions can be previewed and tracked too with their own switches.
 *
 * <p>The simulation uses the vanilla 1.21.11 projectile constants:
 * <ul>
 * <li>Ender Pearl: throw speed 1.5 blocks per tick, gravity 0.03, air drag
 * 0.99, water drag 0.8; it spawns 0.1 blocks below the eye.</li>
 * <li>Splash Potion: throw speed 0.5, launch pitch offset -20 degrees,
 * gravity 0.05, air drag 0.99, water drag 0.8; it spawns 0.1 blocks below the
 * eye.</li>
 * <li>Wind Charge: throw speed 1.5, no gravity and no drag (constant
 * velocity), spawned at eye height.</li>
 * <li>Arrow: gravity 0.05, air drag 0.99, water drag 0.6. A drawn Bow uses
 * the vanilla charge power times 3.0 blocks per tick; a loaded Crossbow uses
 * 3.15 blocks per tick. Holding an Arrow, Spectral Arrow or Tipped Arrow
 * previews a full-charge Bow shot at 3.0 blocks per tick. Arrows spawn 0.1
 * blocks below the eye.</li>
 * </ul>
 *
 * <p>The held preview starts from the eye and uses the view direction and
 * player movement in the same way as the vanilla throw or shot, without the
 * random spread. In-flight tracking simulates from the entity tick position
 * and current velocity, with a short connector line to the interpolated render
 * position. Block collisions use the vanilla collider raycast; the
 * prediction ignores entities and liquids, and stops at Max Simulation Steps.
 * {@link com.example.customclient.render.PearlTrajectoryRenderer} draws the
 * path and landing box through the vanilla world gizmo pipeline.
 */
public final class PearlTrajectoryMod extends ClientMod {
	public static final String ID = "pearl_trajectory";

	private static final String GROUP_GENERAL = "General";
	private static final String GROUP_VISUAL = "Visual";
	private static final String GROUP_COLORS = "Colors";

	private static final int DEFAULT_LINE_COLOR = 0x38BDF8;
	private static final int DEFAULT_LANDING_COLOR = 0xFBBF24;

	private static PearlTrajectoryMod instance;

	private final BooleanSetting previewHeldItem = this.add(new BooleanSetting(
			"preview_held_item", "Preview Held Item",
			"Show the predicted path while you hold an Ender Pearl, Wind Charge, Splash Potion or arrow, draw a Bow, "
					+ "or hold a loaded Crossbow while arrow tracking is on.",
			true), GROUP_GENERAL);
	private final BooleanSetting trackInFlightPearls = this.add(new BooleanSetting(
			"track_in_flight_pearls", "Track In-Flight Pearls",
			"Show the remaining arc and predicted landing spot for Ender Pearls in flight, thrown by you or other players.",
			true), GROUP_GENERAL);
	private final BooleanSetting trackWindCharges = this.add(new BooleanSetting(
			"track_wind_charges", "Track Wind Charges",
			"Also preview and track Wind Charges.",
			true), GROUP_GENERAL);
	private final BooleanSetting trackArrows = this.add(new BooleanSetting(
			"track_arrows", "Track Arrows",
			"Also preview held arrows, arrows from a drawn Bow or loaded Crossbow, and track arrows in flight.",
			true), GROUP_GENERAL);
	private final BooleanSetting trackPotions = this.add(new BooleanSetting(
			"track_potions", "Track Potions",
			"Also preview and track thrown splash potions.",
			true), GROUP_GENERAL);

	private final BooleanSetting showLandingBox = this.add(new BooleanSetting(
			"show_landing_box", "Show Landing Box / Marker",
			"Draw a 3D landing box at the predicted block impact point. When off, only the flight path is drawn.",
			true), GROUP_VISUAL);
	private final NumberSetting lineWidth = this.add(new NumberSetting(
			"line_width", "Line Width",
			"Width of the trajectory lines and the landing box edges, in pixels.",
			1.0, 8.0, 0.5, 2.5, " px"), GROUP_VISUAL);
	private final NumberSetting maxSimulationSteps = this.add(new NumberSetting(
			"max_simulation_steps", "Max Simulation Steps",
			"Maximum number of ticks simulated for each trajectory. Lower values cost less and stop longer arcs sooner.",
			20.0, 500.0, 10.0, 200.0, " steps"), GROUP_VISUAL);

	private final ColorSetting lineColor = this.add(new ColorSetting(
			"line_color", "Line Color",
			"Color of the predicted flight path lines.",
			DEFAULT_LINE_COLOR), GROUP_COLORS);
	private final ColorSetting landingColor = this.add(new ColorSetting(
			"landing_color", "Landing Color",
			"Color of the landing box and its fill.",
			DEFAULT_LANDING_COLOR), GROUP_COLORS);

	public PearlTrajectoryMod() {
		super(ID, "PearlTrajectory",
				"Predicts and draws the flight path and landing spot of Ender Pearls, with optional support for Wind Charges, arrows and splash potions.",
				ModCategory.RENDER);
		instance = this;
	}

	@Override
	public void onDisable() {
		PearlTrajectoryRenderer.clearCache();
	}

	/**
	 * The mod when it is on, or null when PearlTrajectory draws nothing.
	 */
	public static PearlTrajectoryMod active() {
		PearlTrajectoryMod mod = instance;
		return mod != null && mod.isEnabled() ? mod : null;
	}

	public boolean previewHeldItem() {
		return this.previewHeldItem.get();
	}

	public boolean trackInFlightPearls() {
		return this.trackInFlightPearls.get();
	}

	public boolean trackWindCharges() {
		return this.trackWindCharges.get();
	}

	public boolean trackArrows() {
		return this.trackArrows.get();
	}

	public boolean trackPotions() {
		return this.trackPotions.get();
	}

	public boolean showLandingBox() {
		return this.showLandingBox.get();
	}

	public double lineWidth() {
		return this.lineWidth.get();
	}

	public int maxSimulationSteps() {
		return (int) Math.round(this.maxSimulationSteps.get());
	}

	/** Line color as opaque ARGB. */
	public int lineColor() {
		return this.lineColor.getArgb();
	}

	/** Landing color as opaque ARGB. */
	public int landingColor() {
		return this.landingColor.getArgb();
	}
}
