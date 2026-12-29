package com.example.customclient.mod.builtin;

import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.render.ViewBobRenderer;
import com.example.customclient.setting.BooleanSetting;
import com.example.customclient.setting.ModuleEnabledSetting;
import com.example.customclient.setting.NumberSetting;

/**
 * Render mod: ViewBob. Gives control over the walking and sprinting bobbing of
 * the camera and of the first-person hand.
 *
 * <p>Vanilla adds a small bob to the camera and to the hand while the player
 * moves on the ground. The camera translation and rotation come from the same
 * bob pose as the hand. This mod holds the settings; {@link ViewBobRenderer}
 * builds that pose with the chosen strengths instead of the vanilla ones.
 *
 * <ul>
 * <li><b>Disable ViewBob</b> removes the camera bobbing completely; the hand
 * still follows Hand Bob Intensity.</li>
 * <li><b>Walking Bob Intensity</b> and <b>Sprinting Bob Intensity</b> scale
 * the camera bobbing while walking and while sprinting.</li>
 * <li><b>Camera Sway</b> scales the side roll and forward tilt of the camera
 * bobbing, apart from its up and down movement.</li>
 * <li><b>Hand Bob Intensity</b> scales the walking bob of the first-person
 * hand and held item.</li>
 * <li><b>Smooth Transitions</b> eases every change of these strengths over a
 * short time, so the camera and the hand do not jump.</li>
 * </ul>
 *
 * <p>While the module is ON it replaces the game's bob pose with its own, so
 * the sliders work also when Minecraft's View Bobbing video setting is OFF.
 * With the module OFF the game draws its normal bobbing unchanged. The mod
 * only changes the bob pose that the game applies to the camera and the hand.
 * It does not touch camera rotation, mouse input or player movement.
 */
public final class ViewBobMod extends ClientMod {
	public static final String ID = "viewbob";

	private static final String GROUP_GENERAL = "General";
	private static final String GROUP_CAMERA = "Camera";
	private static final String GROUP_HAND = "Hand";

	/** The registered instance; the mixin and the renderer read the settings from it. */
	private static ViewBobMod instance;

	private final ModuleEnabledSetting enabled = this.add(new ModuleEnabledSetting(
			"enabled", "Enable ViewBob",
			"ON: ViewBob controls the camera and hand bobbing with its sliders and switches, also when Minecraft's "
					+ "View Bobbing video setting is OFF. OFF: the normal game bobbing returns.",
			this::isEnabled, this::setEnabled), GROUP_GENERAL);

	private final BooleanSetting disableViewBob = this.add(new BooleanSetting(
			"disable_viewbob", "Disable ViewBob",
			"ON: removes the camera bobbing completely, whatever the camera sliders say; the hand still follows "
					+ "Hand Bob Intensity. OFF: the camera follows Walking Bob, Sprinting Bob and Camera Sway.",
			false), GROUP_GENERAL);

	private final BooleanSetting smoothTransitions = this.add(new BooleanSetting(
			"smooth_transitions", "Smooth Transitions",
			"ON: every change of the bob strength eases in or out over about a quarter second, so the camera and "
					+ "the hand do not jump when you start sprinting or move a slider. OFF: changes apply at once.",
			true), GROUP_GENERAL);

	private final NumberSetting walkingBob = this.add(new NumberSetting(
			"walking_bob", "Walking Bob Intensity",
			"Strength of the camera bobbing while you walk. 100% is the normal game bobbing, 0% turns it off and "
					+ "200% doubles it. Camera Sway sets how much of it turns into roll and tilt.",
			0.0, 200.0, 10.0, 100.0, "%"), GROUP_CAMERA);

	private final NumberSetting sprintingBob = this.add(new NumberSetting(
			"sprinting_bob", "Sprinting Bob Intensity",
			"Strength of the camera bobbing while you sprint. 100% is the normal game bobbing, 0% turns it off and "
					+ "200% doubles it. Camera Sway sets how much of it turns into roll and tilt.",
			0.0, 200.0, 10.0, 100.0, "%"), GROUP_CAMERA);

	private final NumberSetting cameraSway = this.add(new NumberSetting(
			"camera_sway", "Camera Sway",
			"Strength of the extra camera movement of the bobbing: the side roll and the forward tilt. 100% is the "
					+ "normal game sway, 0% keeps only the up, down and sideways movement, 200% doubles the roll and "
					+ "tilt.",
			0.0, 200.0, 10.0, 100.0, "%"), GROUP_CAMERA);

	private final NumberSetting handBob = this.add(new NumberSetting(
			"hand_bob", "Hand Bob Intensity",
			"Strength of the walking bob of your first-person hand and held item, also while you sprint. 100% is "
					+ "the normal game movement, 0% keeps the hand still, 200% doubles it.",
			0.0, 200.0, 10.0, 100.0, "%"), GROUP_HAND);

	public ViewBobMod() {
		super(ID, "ViewBob",
				"Controls the walking and sprinting bobbing of the camera and the first-person hand.",
				ModCategory.RENDER);
		instance = this;
	}

	@Override
	public void onEnable() {
		ViewBobRenderer.reset();
	}

	@Override
	public void onDisable() {
		ViewBobRenderer.reset();
	}

	/**
	 * The enabled mod, or null while ViewBob is off so the game keeps its
	 * normal bobbing.
	 */
	public static ViewBobMod active() {
		ViewBobMod mod = instance;
		return mod != null && mod.isEnabled() ? mod : null;
	}

	// ----- Values for the renderer. Intensities and sway come as scale factors: 1.0 is 100%. -----

	public boolean disableViewBob() {
		return this.disableViewBob.get();
	}

	public boolean smoothTransitions() {
		return this.smoothTransitions.get();
	}

	public double walkingBob() {
		return this.walkingBob.get() / 100.0;
	}

	public double sprintingBob() {
		return this.sprintingBob.get() / 100.0;
	}

	public double cameraSway() {
		return this.cameraSway.get() / 100.0;
	}

	public double handBob() {
		return this.handBob.get() / 100.0;
	}
}
