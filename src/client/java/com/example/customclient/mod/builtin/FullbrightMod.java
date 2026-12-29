package com.example.customclient.mod.builtin;

import java.util.List;

import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.setting.BooleanSetting;
import com.example.customclient.setting.ModeSetting;
import com.example.customclient.setting.ModuleEnabledSetting;
import com.example.customclient.setting.NumberSetting;
import com.example.customclient.setting.Setting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.LightLayer;

/**
 * Render mod: FullBright. Makes dark caves, dark rooms and the night clearly
 * visible on your own client, without torches, potions or server changes.
 *
 * <p>Minecraft builds its lightmap in {@code LightTexture.updateLightTexture}:
 * it turns the gamma option, the night vision effect, the darkness effect and
 * the dimension ambient light into shader inputs. The mixin
 * {@code LightTextureMixin} asks this mod for those inputs while FullBright is
 * on. Nothing in the world and no Minecraft option is changed: the player's
 * gamma stays where it is, a night vision potion is not added to the player,
 * and no light data or packet is touched. Because the mod only reads the
 * settings and returns different lightmap inputs, turning FullBright off
 * restores the vanilla lightmap at once; a strength of 0% (Brightness, or
 * Custom Intensity in Custom mode) leaves vanilla lighting once the strength
 * has faded out (at once when Smooth Transition is OFF). A resource pack that
 * replaces the lightmap shader still gets these values; no shader or texture
 * file is changed by the client.
 *
 * <p>The <b>Brightness</b> slider (0% to 100%, default 100%) sets the strength
 * of Gamma, NightVision and Luminance mode: 0% leaves vanilla lighting, 100%
 * gives the full strength of those modes. Custom mode ignores Brightness and uses
 * its own <b>Custom Intensity</b> slider (0% to 100%, default 100%) instead:
 * Custom Intensity is the one-slider strength control for Custom mode and scales
 * the whole Custom mix.
 *
 * <p>The <b>Mode</b> dropdown picks how the lightmap is brightened:
 *
 * <ul>
 * <li><b>Gamma</b> (default): raises Minecraft's own lightmap gamma term
 * (BrightnessFactor) the same way a high Gamma video setting does. Dark
 * places get brighter and colors keep their hue. The game's Gamma option is
 * not changed.</li>
 * <li><b>NightVision</b>: raises Minecraft's own night vision factor, so the
 * lightmap is scaled the way a night vision potion does it: every block
 * becomes fully visible and keeps a strong, saturated color.</li>
 * <li><b>Luminance</b>: uses the rendering-based ambient light term
 * (AmbientLightFactor), the flat neutral light the lightmap shader mixes in.
 * With Preserve Colors OFF the ambient part does all the work: the whole
 * view gets an even, neutral lift, and colored light such as the warm glow
 * of torches or the blue of moonlight becomes white. With Preserve Colors ON
 * only a small ambient part is used and the hue-preserving night vision
 * factor does the rest, so lit colors stay close to normal.</li>
 * <li><b>Custom</b>: blends the Gamma, Ambient Light and Night Vision sliders
 * into all three lightmap parts. <b>Custom Intensity</b> is the master strength
 * of this mix, separate from Brightness: 0% leaves lighting vanilla, 100% gives
 * the mix at full size, and moving Brightness does not change Custom mode.
 * <b>Gamma</b> (0% to 100%, default 5%) is a share of the full Gamma-mode gamma
 * lift, <b>Ambient Light</b> (0% to 100%, default 8%) sets the flat neutral
 * ambient light, and <b>Night Vision</b> (0% to 100%, default 35%) sets the
 * hue-preserving night vision factor. The <b>Preset</b> dropdown fills the three
 * sliders: Balanced (default, 5% / 8% / 35%) is the former Custom mix with a
 * moderate gamma lift, light ambient light and clear night vision; Gamma
 * (100% / 0% / 0%) matches Gamma mode at 100%; Ambient Light (0% / 100% / 0%)
 * gives full flat neutral light; Night Vision (0% / 0% / 100%) matches
 * NightVision mode at 100%; Neutral (5% / 40% / 12%) gives more flat ambient
 * light and less night vision; Custom means the sliders are set by hand.
 * Moving any of the three sliders switches Preset to Custom, and a preset
 * never changes Custom Intensity. Preserve Colors and Night Vision Effect do
 * not change Custom mode; the sliders and presets set its mix directly.</li>
 * </ul>
 *
 * <p><b>Night Vision Effect</b> (default OFF): ON raises the night vision
 * part to the full strength of Brightness in Gamma and Luminance mode. OFF:
 * the switch adds nothing there, so the full night vision factor stays with
 * NightVision mode. NightVision mode always uses its full night vision factor.
 * Custom mode uses its own Night Vision slider, so this switch does not
 * change Custom mode. If you have a real night vision potion or conduit power
 * underwater, the game's own night vision value stays and the larger of the
 * two is used.
 *
 * <p><b>Preserve Colors</b> (default ON): keeps world colors as close to
 * normal as possible. Gamma and NightVision mode keep the hue by nature. In
 * Luminance mode it lowers the flat white ambient light and uses the
 * hue-preserving night vision factor instead. OFF gives Luminance mode a
 * stronger flat ambient lift toward neutral white. Custom mode has its own
 * Gamma, Ambient Light and Night Vision sliders and Presets instead, so this
 * switch does not change Custom mode.
 *
 * <p><b>Smooth Transition</b> (default ON): strength changes fade in or out in
 * steps of 12% per tick, so a full change takes about half a second. This
 * applies to turning FullBright on, to the Brightness and Custom Intensity
 * sliders, to switching between Custom and another mode when their strengths
 * differ, and to strength changes from Dynamic Brightness. Dynamic Brightness
 * also eases its own light share every tick, even with Smooth Transition OFF,
 * so with both ON a light change takes longer than half a second. Changing
 * the Custom Preset or its Gamma, Ambient Light and Night Vision sliders,
 * switching between the other modes, or changing Preserve Colors or Night
 * Vision Effect in the modes they affect takes effect at once, with no fade.
 * OFF applies every strength change at once (Dynamic Brightness still eases
 * its own share). Turning the module OFF always restores the vanilla lightmap
 * at once.
 *
 * <p><b>Dynamic Brightness</b> (default OFF): ON lowers the effect as the
 * light around you gets brighter and keeps it at full strength in the dark.
 * It samples the sky light (after the day-night darkening) and the block
 * light in the 3x3x3 group of blocks around the player's eye position and
 * averages them, so eye-level light and the area around the player decide,
 * not one block at the feet: in full daylight the effect fades to 0% of the
 * selected mode's strength, rises quickly through dim light and reaches 100%
 * in an unlit cave or at night. The averaged share is smoothed over time: the
 * first sample after FullBright starts or Dynamic Brightness turns on is used
 * at once, and later changes move 12% of the remaining difference toward each
 * new sample per tick, so a light change is about 90% complete after one
 * second and never makes the brightness jump. OFF uses the selected mode's
 * slider alone (Brightness, or Custom Intensity in Custom mode).
 *
 * <p><b>Fog Reduction</b> (default OFF): ON reduces water, lava, powder snow,
 * Blindness and Darkness fog in step with the current strength. At 100%
 * strength each fog start and end moves out to the render distance (or keeps a
 * farther vanilla value), so the special fog no longer hides the view before
 * the render distance ends; at lower strength the fog moves part of the way
 * and 0% leaves vanilla fog. The current strength includes Brightness or
 * Custom Intensity, Smooth Transition and Dynamic Brightness; the Custom Preset
 * and mix sliders change the light mix, not this strength. Weather fog, fog
 * color, render distance fog and the underwater screen overlay are not
 * changed, and turning FullBright or Fog Reduction off restores vanilla fog
 * at once.
 *
 * <p>The state is a client-side strength value and the smoothed Dynamic
 * Brightness share, both recomputed every tick. They hold no player, world or
 * entity references, so world changes and respawning need no special reset:
 * while no world is loaded the strength is 0 and the share is cleared, and in
 * a new world they start from the current settings.
 */
public final class FullbrightMod extends ClientMod {
	public static final String ID = "fullbright";

	public static final String MODE_GAMMA = "Gamma";
	public static final String MODE_NIGHTVISION = "NightVision";
	public static final String MODE_LUMINANCE = "Luminance";
	public static final String MODE_CUSTOM = "Custom";

	/** Preset names of the Custom mode mix. */
	public static final String PRESET_BALANCED = "Balanced";
	public static final String PRESET_GAMMA = "Gamma";
	public static final String PRESET_AMBIENT = "Ambient Light";
	public static final String PRESET_NIGHT_VISION = "Night Vision";
	public static final String PRESET_NEUTRAL = "Neutral";
	public static final String PRESET_CUSTOM = "Custom";

	/** Balanced preset values: the former Custom mix with Preserve Colors ON. */
	public static final double PRESET_BALANCED_GAMMA = 5.0;
	public static final double PRESET_BALANCED_AMBIENT = 8.0;
	public static final double PRESET_BALANCED_NIGHT_VISION = 35.0;

	/** Neutral preset values: the former Custom mix with Preserve Colors OFF. */
	public static final double PRESET_NEUTRAL_GAMMA = 5.0;
	public static final double PRESET_NEUTRAL_AMBIENT = 40.0;
	public static final double PRESET_NEUTRAL_NIGHT_VISION = 12.0;

	private static final String GROUP_GENERAL = "General";
	private static final String GROUP_CUSTOM = "Custom Mode";
	private static final String GROUP_EFFECTS = "Effects";

	/** Extra lightmap gamma factor at 100% strength in Gamma mode: the classic full-bright gamma scale. */
	private static final float GAMMA_BOOST = 10.0F;

	/** Strength change per tick while Smooth Transition is ON: 1.0 in about half a second. */
	private static final float SMOOTH_STEP = 0.12F;

	/** Share of the remaining difference Dynamic Brightness eases per tick toward a new light sample. */
	private static final float DYNAMIC_SMOOTHING = 0.12F;

	/** Difference below which the smoothed Dynamic Brightness share snaps to the new sample. */
	private static final float DYNAMIC_SNAP = 0.001F;

	/** Number of points in the 3x3x3 Dynamic Brightness light sample around the eye. */
	private static final int DYNAMIC_SAMPLE_COUNT = 27;

	/** The night vision scale of the overworld reaches its darkest at skyDarken 11. */
	private static final float FULL_SKY_DARKEN = 11.0F;

	/** The registered instance; the mixin reads the settings and state from it. */
	private static FullbrightMod instance;

	/**
	 * Current effective strength, 0.0 to 1.0: the selected mode's strength
	 * (Brightness, or Custom Intensity in Custom mode), Dynamic Brightness and
	 * Smooth Transition applied.
	 */
	private static float currentStrength;

	/** Smoothed Dynamic Brightness share from 0.0 to 1.0, or -1 before the first sample. */
	private static float smoothedDynamicFactor = -1.0F;

	/** True while a preset fills the mix sliders, so their change events do not switch Preset to Custom. */
	private boolean applyingCustomPreset;

	private final ModuleEnabledSetting enabled = this.add(new ModuleEnabledSetting(
			"enabled", "Enable FullBright",
			"ON: FullBright brightens dark caves, dark rooms and the night on your client with the selected Mode. "
					+ "OFF: normal Minecraft lighting returns at once.",
			this::isEnabled, this::setEnabled), GROUP_GENERAL);

	private final NumberSetting brightness = this.add(new NumberSetting(
			"brightness", "Brightness",
			"Strength of Gamma, NightVision and Luminance mode, 0% to 100%. 0% leaves lighting normal, 100% "
					+ "gives the full strength of those modes. Custom mode uses Custom Intensity instead and ignores "
					+ "this value. Dynamic Brightness scales the selected mode's strength.",
			0.0, 100.0, 5.0, 100.0, "%"), GROUP_GENERAL);

	private final ModeSetting mode = this.add(new ModeSetting(
			"mode", "Mode",
			"Gamma: raises Minecraft's own lightmap gamma term, like a high Gamma video setting, and keeps light "
					+ "levels and hue natural. NightVision: applies the night vision lightmap factor for full, saturated "
					+ "visibility. Luminance: uses the rendering ambient light term for an even, flat brightening; Preserve "
					+ "Colors switches between neutral white light and hue-preserving light. Custom: blends the Gamma, "
					+ "Ambient Light and Night Vision sliders according to the Preset; Custom Intensity scales the blend "
					+ "separately from Brightness.",
			List.of(MODE_GAMMA, MODE_NIGHTVISION, MODE_LUMINANCE, MODE_CUSTOM), MODE_GAMMA), GROUP_GENERAL);

	private final NumberSetting customIntensity = this.add(new NumberSetting(
			"custom_intensity", "Custom Intensity",
			"Strength of Custom mode, 0% to 100%, separate from Brightness. Scales the Custom mix (the Gamma, "
					+ "Ambient Light and Night Vision sliders) together: 0% leaves lighting normal, 100% gives the mix "
					+ "at full size. Preset and the mix sliders set the mix at once; Dynamic Brightness and Smooth "
					+ "Transition still apply to this strength.",
			0.0, 100.0, 5.0, 100.0, "%"), GROUP_GENERAL);

	private final ModeSetting customPreset = this.add(new ModeSetting(
			"custom_preset", "Preset",
			"Custom mode mix preset: Balanced (default) keeps colors with a moderate gamma lift, light ambient "
					+ "light and hue-preserving night vision; Gamma uses the full Gamma-mode lift; Ambient Light uses "
					+ "full flat neutral ambient light; Night Vision uses the full night vision factor; Neutral uses "
					+ "more flat ambient light with less night vision; Custom means the three sliders are set by hand. "
					+ "A preset fills the three sliders and does not change Custom Intensity. Moving any mix slider "
					+ "switches Preset to Custom.",
			List.of(PRESET_BALANCED, PRESET_GAMMA, PRESET_AMBIENT, PRESET_NIGHT_VISION, PRESET_NEUTRAL,
					PRESET_CUSTOM), PRESET_BALANCED), GROUP_CUSTOM);

	private final NumberSetting customGamma = this.add(new NumberSetting(
			"custom_gamma", "Gamma",
			"Gamma part of Custom mode at 100% Custom Intensity, 0% to 100%, as a share of the full Gamma-mode "
					+ "gamma lift. 0% adds no gamma lift, 5% is the Balanced preset, 100% matches Gamma mode at 100%. "
					+ "Raises the lightmap gamma term and keeps world colors.",
			0.0, 100.0, 1.0, PRESET_BALANCED_GAMMA, "%"), GROUP_CUSTOM);

	private final NumberSetting customAmbient = this.add(new NumberSetting(
			"custom_ambient", "Ambient Light",
			"Flat neutral ambient light of Custom mode at 100% Custom Intensity, 0% to 100%. 0% adds no ambient "
					+ "light, 8% is the Balanced preset, 100% adds the strongest flat lift toward neutral white. Any "
					+ "value above 0 also bypasses the Darkness effect's darkening pulse.",
			0.0, 100.0, 1.0, PRESET_BALANCED_AMBIENT, "%"), GROUP_CUSTOM);

	private final NumberSetting customNightVision = this.add(new NumberSetting(
			"custom_night_vision", "Night Vision",
			"Night vision factor of Custom mode at 100% Custom Intensity, 0% to 100%. 0% adds no night vision, "
					+ "35% is the Balanced preset, 100% matches NightVision mode at 100%. Scales the lightmap like a "
					+ "night vision potion and keeps strong, saturated colors.",
			0.0, 100.0, 1.0, PRESET_BALANCED_NIGHT_VISION, "%"), GROUP_CUSTOM);

	private final BooleanSetting nightVisionEffect = this.add(new BooleanSetting(
			"night_vision_effect", "Night Vision Effect",
			"ON: raises the night vision part to the full strength of Brightness in Gamma and Luminance mode. "
					+ "OFF: the switch adds nothing there; NightVision mode always uses its full night vision factor. "
					+ "Custom mode uses its Night Vision slider, so this switch does not change Custom mode. A real "
					+ "night vision potion or conduit power underwater keeps the larger of its value and FullBright's.",
			false), GROUP_EFFECTS);

	private final BooleanSetting preserveColors = this.add(new BooleanSetting(
			"preserve_colors", "Preserve Colors",
			"ON: keeps world colors close to normal. Gamma and NightVision mode keep the hue by nature. In "
					+ "Luminance mode it lowers the flat white ambient light and uses the hue-preserving night vision "
					+ "factor instead. OFF: Luminance mode lifts the world with more neutral white ambient light. Custom "
					+ "mode uses its own Gamma, Ambient Light and Night Vision sliders and Presets instead, so this "
					+ "switch does not change Custom mode.",
			true), GROUP_EFFECTS);

	private final BooleanSetting smoothTransition = this.add(new BooleanSetting(
			"smooth_transition", "Smooth Transition",
			"ON: strength changes fade in or out over about half a second, for example when FullBright turns on, "
					+ "when you move the Brightness or Custom Intensity slider, when you switch between Custom and "
					+ "another mode with a different strength, or when Dynamic Brightness changes the strength. "
					+ "Dynamic Brightness also smooths its sampled light share itself, so with both ON a light change "
					+ "takes longer than half a second. Changing the Custom Preset or its Gamma, Ambient Light and Night "
					+ "Vision sliders, switching between the other modes, or changing Preserve Colors or Night Vision "
					+ "Effect in the modes they affect applies at once. OFF: strength changes apply at once (Dynamic "
					+ "Brightness still eases its own share). Turning FullBright OFF always restores normal lighting at once.",
			true), GROUP_EFFECTS);

	private final BooleanSetting dynamicBrightness = this.add(new BooleanSetting(
			"dynamic_brightness", "Dynamic Brightness",
			"ON: lowers the effect as the light around you gets brighter and turns it off in full daylight: "
					+ "0% of the mode's strength (Brightness, or Custom Intensity in Custom mode) in open daylight, "
					+ "rising quickly through dim light to 100% in unlit caves and at night. Samples the sky light and "
					+ "block light at eye level and in the 3x3x3 blocks around the eye, averages them, uses the first "
					+ "sample at once, and smooths the result over time by 12% of the remaining difference per tick so "
					+ "light changes do not make the brightness jump. This smoothing runs also with Smooth Transition "
					+ "OFF. OFF: the effect depends only on the mode's slider (Brightness, or Custom Intensity in Custom "
					+ "mode).",
			false), GROUP_EFFECTS);

	private final BooleanSetting fogReduction = this.add(new BooleanSetting(
			"fog_reduction", "Fog Reduction",
			"ON: reduces water, lava, powder snow, Blindness and Darkness fog in step with the current strength. "
					+ "At 100% the special fog moves out to the render distance, so it no longer hides the view; at "
					+ "lower strength it moves part of the way, and at 0% it stays vanilla. The current strength includes "
					+ "Brightness (or Custom Intensity in Custom mode), Smooth Transition and Dynamic Brightness; the "
					+ "Custom Preset and mix sliders do not change it. OFF: all fog stays vanilla.",
			false), GROUP_EFFECTS);

	public FullbrightMod() {
		super(ID, "FullBright",
				"Brightens dark caves, dark rooms and the night on your client with gamma, night vision, luminance or custom modes.",
				ModCategory.RENDER);
		instance = this;
	}

	/**
	 * Keeps the Custom Preset and the three mix sliders in step as soon as a
	 * value changes, also while FullBright is off or no world is loaded.
	 * Choosing a named preset fills the sliders; moving a slider while a named
	 * preset is selected switches Preset to Custom.
	 */
	@Override
	protected void onSettingChanged(Setting<?> setting) {
		if (setting == this.customPreset) {
			if (!PRESET_CUSTOM.equals(this.customPreset.get())) {
				this.applyingCustomPreset = true;

				try {
					this.applyCustomPreset(this.customPreset.get());
				} finally {
					this.applyingCustomPreset = false;
				}
			}
		} else if (!this.applyingCustomPreset && (setting == this.customGamma || setting == this.customAmbient
				|| setting == this.customNightVision)) {
			this.customPreset.set(PRESET_CUSTOM);
		}
	}

	@Override
	public void onEnable() {
		// Start from the vanilla lightmap and fog and fade or jump to the target in onTick.
		currentStrength = 0.0F;
		smoothedDynamicFactor = -1.0F;
	}

	@Override
	public void onDisable() {
		// Vanilla lightmap and fog return at once, smooth transition or not.
		currentStrength = 0.0F;
		smoothedDynamicFactor = -1.0F;
	}

	@Override
	public void onTick(Minecraft client) {
		ClientLevel level = client.level;
		LocalPlayer player = client.player;

		if (level == null || player == null) {
			// Title screen, world change or disconnect: nothing to brighten.
			currentStrength = 0.0F;
			smoothedDynamicFactor = -1.0F;
			return;
		}

		float target = MODE_CUSTOM.equals(this.mode.get())
				? (float) (this.customIntensity.get() / 100.0)
				: (float) (this.brightness.get() / 100.0);

		if (this.dynamicBrightness.get()) {
			target *= smoothDynamicFactor(dynamicFactor(level, player));
		} else {
			smoothedDynamicFactor = -1.0F;
		}

		if (!this.smoothTransition.get()) {
			currentStrength = target;
			return;
		}

		if (currentStrength < target) {
			currentStrength = Math.min(target, currentStrength + SMOOTH_STEP);
		} else if (currentStrength > target) {
			currentStrength = Math.max(target, currentStrength - SMOOTH_STEP);
		}
	}

	/** Fills the three Custom mix sliders for one named preset. */
	private void applyCustomPreset(String preset) {
		switch (preset) {
			case PRESET_GAMMA -> {
				this.customGamma.set(100.0);
				this.customAmbient.set(0.0);
				this.customNightVision.set(0.0);
			}
			case PRESET_AMBIENT -> {
				this.customGamma.set(0.0);
				this.customAmbient.set(100.0);
				this.customNightVision.set(0.0);
			}
			case PRESET_NIGHT_VISION -> {
				this.customGamma.set(0.0);
				this.customAmbient.set(0.0);
				this.customNightVision.set(100.0);
			}
			case PRESET_NEUTRAL -> {
				this.customGamma.set(PRESET_NEUTRAL_GAMMA);
				this.customAmbient.set(PRESET_NEUTRAL_AMBIENT);
				this.customNightVision.set(PRESET_NEUTRAL_NIGHT_VISION);
			}
			default -> {
				this.customGamma.set(PRESET_BALANCED_GAMMA);
				this.customAmbient.set(PRESET_BALANCED_AMBIENT);
				this.customNightVision.set(PRESET_BALANCED_NIGHT_VISION);
			}
		}
	}

	/**
	 * Samples the share of the selected mode's strength that Dynamic Brightness
	 * keeps: 0 in full light up to 1.0 in total darkness. Sky light (after the
	 * day-night darkening) and block light are read in the 3x3x3 group of
	 * blocks around the eye position and averaged, so eye-level light and the
	 * area around the player count, not one block at the feet. The fourth power
	 * of the darkness rises steeply, so dim light already lowers the effect and
	 * only unlit caves and the night keep it at full strength.
	 */
	private static float dynamicFactor(ClientLevel level, LocalPlayer player) {
		BlockPos eye = BlockPos.containing(player.getEyePosition());
		float skyScale = 1.0F - Mth.clamp(level.getSkyDarken() / FULL_SKY_DARKEN, 0.0F, 1.0F);
		float total = 0.0F;
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

		for (int dx = -1; dx <= 1; dx++) {
			for (int dy = -1; dy <= 1; dy++) {
				for (int dz = -1; dz <= 1; dz++) {
					pos.set(eye.getX() + dx, eye.getY() + dy, eye.getZ() + dz);
					float sky = level.getBrightness(LightLayer.SKY, pos) / 15.0F * skyScale;
					float block = level.getBrightness(LightLayer.BLOCK, pos) / 15.0F;
					total += Math.max(sky, block);
				}
			}
		}

		float environmentLight = Mth.clamp(total / DYNAMIC_SAMPLE_COUNT, 0.0F, 1.0F);
		float darkness = 1.0F - environmentLight;
		float dimness = darkness * darkness;
		return dimness * dimness;
	}

	/**
	 * Eases the Dynamic Brightness share toward the current light sample. The
	 * first sample after FullBright starts or Dynamic Brightness turns on is
	 * used at once; later changes move 12% of the remaining difference per tick
	 * and snap when almost equal, so a light change settles smoothly and never
	 * makes the brightness jump.
	 */
	private static float smoothDynamicFactor(float sample) {
		if (smoothedDynamicFactor < 0.0F) {
			smoothedDynamicFactor = sample;
			return smoothedDynamicFactor;
		}

		float difference = sample - smoothedDynamicFactor;

		if (Math.abs(difference) <= DYNAMIC_SNAP) {
			smoothedDynamicFactor = sample;
		} else {
			smoothedDynamicFactor += difference * DYNAMIC_SMOOTHING;
		}

		return smoothedDynamicFactor;
	}

	// ----- Lightmap hooks, called by LightTextureMixin. -----

	/**
	 * Lightmap gamma hook. Returns the BrightnessFactor for the lightmap
	 * shader: the vanilla value plus this mod's gamma part. With FullBright off
	 * or at 0% strength the vanilla value comes back unchanged.
	 */
	public static float applyBrightness(float vanillaBrightness) {
		FullbrightMod mod = activeMod();

		if (mod == null || currentStrength <= 0.0F) {
			return vanillaBrightness;
		}

		return vanillaBrightness + gammaBoost(mod, currentStrength);
	}

	/**
	 * Night vision hook for the "does the player have night vision" check of
	 * the lightmap. Returns true when the player really has the effect or when
	 * FullBright asks for a night vision part in the current mode and strength.
	 */
	public static boolean forceNightVision() {
		FullbrightMod mod = activeMod();
		return mod != null && currentStrength > 0.0F && nightVisionAmount(mod, currentStrength) > 0.0F;
	}

	/**
	 * Lightmap night vision hook. Returns the NightVisionFactor for the lightmap
	 * shader: the larger of the vanilla value (potion or conduit) and this mod's
	 * night vision part.
	 */
	public static float applyNightVision(float vanillaNightVision) {
		FullbrightMod mod = activeMod();

		if (mod == null || currentStrength <= 0.0F) {
			return vanillaNightVision;
		}

		return Math.max(vanillaNightVision, nightVisionAmount(mod, currentStrength));
	}

	/**
	 * Lightmap ambient hook. Returns the AmbientLightFactor for the lightmap
	 * shader: the dimension's own value plus this mod's ambient part, capped at
	 * 1.0. Any value above zero also turns off the darkness darkening in the
	 * lightmap shader, so the Darkness effect cannot dim Luminance or Custom.
	 */
	public static float applyAmbientLight(float vanillaAmbientLight) {
		FullbrightMod mod = activeMod();

		if (mod == null || currentStrength <= 0.0F) {
			return vanillaAmbientLight;
		}

		return Math.min(1.0F, vanillaAmbientLight + ambientAmount(mod, currentStrength));
	}

	/**
	 * Fog hook, called by FogRendererMixin after a water, lava, powder snow,
	 * Blindness or Darkness fog environment fills the fog data. With Fog
	 * Reduction ON and FullBright on, moves each special fog start and end
	 * toward the render distance (or keeps a farther vanilla value) by the
	 * current strength: 0% leaves vanilla fog, 100% pushes the special fog out
	 * to the render distance. Render distance fog and every other fog stay as
	 * they are.
	 */
	public static void applyFogReduction(FogData fogData, float renderDistance) {
		FullbrightMod mod = activeMod();

		if (mod == null || !mod.fogReduction.get() || currentStrength <= 0.0F || !(renderDistance > 0.0F)) {
			return;
		}

		float strength = Math.min(1.0F, currentStrength);
		fogData.environmentalStart = fadeFog(fogData.environmentalStart, renderDistance, strength);
		fogData.environmentalEnd = fadeFog(fogData.environmentalEnd, renderDistance, strength);
		fogData.skyEnd = fadeFog(fogData.skyEnd, renderDistance, strength);
		fogData.cloudEnd = fadeFog(fogData.cloudEnd, renderDistance, strength);
	}

	/** Moves one fog distance toward the render distance, never pulling it closer than vanilla. */
	private static float fadeFog(float vanillaDistance, float renderDistance, float strength) {
		float clearDistance = Math.max(vanillaDistance, renderDistance);
		return Mth.lerp(strength, vanillaDistance, clearDistance);
	}

	/**
	 * Returns the registered mod when it is enabled and screen effects may use
	 * it, otherwise null.
	 */
	private static FullbrightMod activeMod() {
		FullbrightMod mod = instance;
		return mod != null && mod.isEnabled() ? mod : null;
	}

	/**
	 * Gamma part of the current mode: the amount added to the lightmap gamma
	 * term. Gamma mode uses the full lift; Custom mode uses its Gamma slider as
	 * a share of the same lift; the other modes add none.
	 */
	private static float gammaBoost(FullbrightMod mod, float strength) {
		return switch (mod.mode.get()) {
			case MODE_GAMMA -> GAMMA_BOOST * strength;
			case MODE_CUSTOM -> customGammaAmount(mod) * strength;
			default -> 0.0F;
		};
	}

	/**
	 * Night vision part of the current mode, 0.0 to 1.0. Night Vision Effect
	 * raises the amount to the full mode strength in Gamma and Luminance mode;
	 * NightVision mode always has it. Preserve Colors gives the hue-preserving
	 * share in Luminance mode; with it OFF that mode uses more flat ambient
	 * light instead. Custom mode uses its Night Vision slider and ignores the
	 * Night Vision Effect switch.
	 */
	private static float nightVisionAmount(FullbrightMod mod, float strength) {
		float amount = switch (mod.mode.get()) {
			case MODE_NIGHTVISION -> strength;
			case MODE_LUMINANCE -> mod.preserveColors.get() ? 0.60F * strength : 0.0F;
			case MODE_CUSTOM -> customNightVisionAmount(mod) * strength;
			default -> 0.0F;
		};

		if (mod.nightVisionEffect.get() && !MODE_CUSTOM.equals(mod.mode.get())) {
			amount = Math.max(amount, strength);
		}

		return Math.min(1.0F, amount);
	}

	/**
	 * Ambient light part of the current mode: how much flat neutral light the
	 * lightmap mixes in. Preserve Colors keeps this low in Luminance mode in
	 * favor of the hue-preserving night vision part; with it OFF the ambient
	 * light carries more of Luminance mode. Custom mode uses its Ambient Light
	 * slider directly.
	 */
	private static float ambientAmount(FullbrightMod mod, float strength) {
		return switch (mod.mode.get()) {
			case MODE_LUMINANCE -> (mod.preserveColors.get() ? 0.15F : 0.80F) * strength;
			case MODE_CUSTOM -> customAmbientAmount(mod) * strength;
			default -> 0.0F;
		};
	}

	/** Gamma lift of Custom mode from its Gamma slider, as a share of the full Gamma-mode lift. */
	private static float customGammaAmount(FullbrightMod mod) {
		return (float) (GAMMA_BOOST * mod.customGamma.get() / 100.0);
	}

	/** Flat ambient light amount of Custom mode from its Ambient Light slider, 0.0 to 1.0. */
	private static float customAmbientAmount(FullbrightMod mod) {
		return (float) (mod.customAmbient.get() / 100.0);
	}

	/** Night vision factor of Custom mode from its Night Vision slider, 0.0 to 1.0. */
	private static float customNightVisionAmount(FullbrightMod mod) {
		return (float) (mod.customNightVision.get() / 100.0);
	}
}
