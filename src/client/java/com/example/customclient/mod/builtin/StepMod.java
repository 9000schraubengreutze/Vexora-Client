package com.example.customclient.mod.builtin;

import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.setting.BooleanSetting;
import com.example.customclient.setting.ModuleEnabledSetting;
import com.example.customclient.setting.NumberSetting;
import net.minecraft.client.player.LocalPlayer;

/**
 * Movement mod: raises the player's step height so full blocks can be climbed
 * without jumping.
 *
 * <p>The value is applied through the game's own {@code LivingEntity.maxUpStep}
 * path, which reads the STEP_HEIGHT attribute. The attribute on the server is
 * unchanged, so on multiplayer servers the movement is only accepted as far as
 * the server allows it. Step does nothing while the player is a spectator,
 * riding, flying with an Elytra or, with Only On Ground on, in the air.
 */
public final class StepMod extends ClientMod {
	public static final String ID = "step";

	private static final String GROUP_GENERAL = "General";
	private static StepMod instance;

	private final ModuleEnabledSetting enabledSetting = this.add(new ModuleEnabledSetting(
			"enabled", "Enable Step",
			"Turn Step on or off. The card header, the mod row and the hotkey switch the same thing.",
			this::isEnabled, this::setEnabled), GROUP_GENERAL);
	private final NumberSetting stepHeight = this.add(new NumberSetting(
			"step_height", "Step Height",
			"How high a ledge you can climb without jumping, in blocks. Vanilla is 0.6 blocks (slabs and stairs).",
			1.0, 2.5, 0.1, 1.0, " blocks"), GROUP_GENERAL);
	private final BooleanSetting onlyOnGround = this.add(new BooleanSetting(
			"only_on_ground", "Only On Ground",
			"ON: Step only raises your step height while you stand on the ground. OFF: it also applies in the air.",
			true), GROUP_GENERAL);

	public StepMod() {
		super(ID, "Step", "Climb full blocks without jumping. Raises your step height while enabled.",
				ModCategory.MOVEMENT);
		instance = this;
	}

	/** The registered Step module while it is on, otherwise null. */
	public static StepMod active() {
		return instance != null && instance.isEnabled() ? instance : null;
	}

	/**
	 * Returns the step height to use for this player. Called by
	 * {@code LivingEntityStepMixin} from {@code LivingEntity.maxUpStep}.
	 */
	public static float maxUpStep(LocalPlayer player, float vanilla) {
		StepMod mod = active();

		if (mod == null || player == null || !player.isAlive() || player.isSpectator() || player.isPassenger()
				|| player.isFallFlying()) {
			return vanilla;
		}

		if (mod.onlyOnGround.get() && !player.onGround()) {
			return vanilla;
		}

		return Math.max(vanilla, mod.stepHeight.get().floatValue());
	}
}
