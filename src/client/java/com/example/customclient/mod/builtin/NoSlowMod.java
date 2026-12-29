package com.example.customclient.mod.builtin;

import java.util.List;

import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.setting.BooleanSetting;
import com.example.customclient.setting.ModeSetting;
import com.example.customclient.setting.ModuleEnabledSetting;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUseAnimation;

/**
 * Movement mod: NoSlow. Lowers or removes the movement slowdown that Minecraft
 * applies while you use an item.
 *
 * <p>Minecraft slows walking while an item is in use inside
 * {@code LocalPlayer.modifyInput}: the input is scaled by
 * {@code LocalPlayer.itemUseSpeedMultiplier()}, which reads the item's
 * {@code USE_EFFECTS} component (0.2 by default). The mixin
 * {@code LocalPlayerUseItemMixin} asks {@link #speedMultiplier(LocalPlayer)} for
 * a replacement value while the mod is on. Only that one scale changes. The
 * item use itself is not touched: use duration, animations, food and potion
 * effects, bow draw, crossbow charge and shield blocking all stay vanilla, and
 * the game's other item-use rules (for example no sprint start while using an
 * item) stay as they are. With NoSlow off, or with an action switched off, the
 * game's own multiplier applies, so the vanilla slowdown returns at once.
 *
 * <p>In Custom mode the Movement Multiplier dropdown picks the scale: 0.2x
 * (the vanilla slowdown), 0.5x, 0.75x or 1.0x (normal walking speed).
 *
 * <p>The active action comes from the animation of the item in use
 * ({@code ItemStack.getUseAnimation}): EAT is Eating, DRINK is Drinking, BOW is
 * Bow, BLOCK is Shield, CROSSBOW is Crossbow, and every other animation
 * (trident, spyglass, goat horn, brush, bundle, spear and so on) is Other
 * Items. Each switch is independent. Input handling is unchanged, so forward,
 * backward, sideways and diagonal movement all keep their normal direction;
 * Minecraft normalises diagonals itself. The mod has no state per world or
 * player, so respawning and world changes need no reset.
 *
 * <p>The mod only changes your own client-side movement. It does not hide
 * anything from a server and does not bypass anti-cheat checks; on a multiplayer
 * server the movement is valid only as far as the server accepts it.
 */
public final class NoSlowMod extends ClientMod {
	public static final String ID = "noslow";

	private static final String GROUP_GENERAL = "General";
	private static final String GROUP_ACTIONS = "Actions";
	private static final String MODE_VANILLA = "Vanilla";
	private static final String MODE_FULL = "Full";
	private static final String MODE_CUSTOM = "Custom";
	private static final String MULTIPLIER_02 = "0.2x";
	private static final String MULTIPLIER_05 = "0.5x";
	private static final String MULTIPLIER_075 = "0.75x";
	private static final String MULTIPLIER_10 = "1.0x";

	/** Returned when the game's own item-use multiplier stays in charge. */
	private static final float NO_OVERRIDE = Float.NaN;

	/** The registered instance; the mixin reads the settings from it. */
	private static NoSlowMod instance;

	private final ModuleEnabledSetting enabled = this.add(new ModuleEnabledSetting(
			"enabled", "Enable NoSlow",
			"ON: NoSlow works as the Mode says. OFF: normal Minecraft item-use slowdown.",
			this::isEnabled, this::setEnabled), GROUP_GENERAL);

	private final ModeSetting mode = this.add(new ModeSetting(
			"mode", "Mode",
			"Vanilla: normal Minecraft slowdown, NoSlow changes nothing. Full: no item-use slowdown, "
					+ "you keep normal walking speed. Custom: the slowdown is replaced by Movement Multiplier.",
			List.of(MODE_VANILLA, MODE_FULL, MODE_CUSTOM), MODE_FULL), GROUP_GENERAL);

	private final ModeSetting movementMultiplier = this.add(new ModeSetting(
			"movement_multiplier", "Movement Multiplier",
			"Custom mode only: walking speed while you use an item, as a multiplier of normal walking speed. "
					+ "0.2x is the vanilla slowdown, 0.5x and 0.75x are partial speeds, 1.0x is normal walking speed. "
					+ "This setting is not used in Vanilla or Full mode.",
			List.of(MULTIPLIER_02, MULTIPLIER_05, MULTIPLIER_075, MULTIPLIER_10), MULTIPLIER_10), GROUP_GENERAL);

	private final BooleanSetting eating = this.add(new BooleanSetting(
			"eating", "Eating",
			"ON: NoSlow works while you eat food. OFF: normal Minecraft slowdown while eating.",
			true), GROUP_ACTIONS);

	private final BooleanSetting drinking = this.add(new BooleanSetting(
			"drinking", "Drinking",
			"ON: NoSlow works while you drink a potion, milk or honey bottle. OFF: normal Minecraft slowdown.",
			true), GROUP_ACTIONS);

	private final BooleanSetting bow = this.add(new BooleanSetting(
			"bow", "Bow",
			"ON: NoSlow works while you draw a bow. OFF: normal Minecraft slowdown while drawing.",
			true), GROUP_ACTIONS);

	private final BooleanSetting shield = this.add(new BooleanSetting(
			"shield", "Shield",
			"ON: NoSlow works while you block with a shield. OFF: normal Minecraft slowdown while blocking.",
			true), GROUP_ACTIONS);

	private final BooleanSetting crossbow = this.add(new BooleanSetting(
			"crossbow", "Crossbow",
			"ON: NoSlow works while you charge a crossbow. OFF: normal Minecraft slowdown while charging.",
			true), GROUP_ACTIONS);

	private final BooleanSetting otherItems = this.add(new BooleanSetting(
			"other_items", "Other Items",
			"ON: NoSlow works while you use any other item that slows you: trident, spyglass, goat horn, "
					+ "brush, bundle, spear and more. OFF: normal Minecraft slowdown for those items.",
			true), GROUP_ACTIONS);

	public NoSlowMod() {
		super(ID, "NoSlow",
				"Keeps your movement speed while you eat, drink, draw a bow, block with a shield, charge a "
						+ "crossbow or use another item.",
				ModCategory.MOVEMENT);
		instance = this;
	}

	/**
	 * Returns the item-use speed multiplier for the local player, or NaN when
	 * the game's own multiplier must stay.
	 *
	 * <p>Called by {@code LocalPlayerUseItemMixin} at the head of
	 * {@code LocalPlayer.itemUseSpeedMultiplier()}. The game calls that method
	 * only while the player uses an item and is not a passenger, so nothing
	 * runs when no item-use slowdown is active. The check is a few field reads,
	 * with no allocation.
	 */
	public static float speedMultiplier(LocalPlayer player) {
		NoSlowMod mod = instance;

		if (mod == null || !mod.isEnabled()) {
			return NO_OVERRIDE;
		}

		String currentMode = mod.mode.get();

		if (MODE_VANILLA.equals(currentMode) || !player.isUsingItem()) {
			return NO_OVERRIDE;
		}

		ItemStack useItem = player.getUseItem();

		if (useItem.isEmpty() || !mod.handles(useItem.getUseAnimation())) {
			return NO_OVERRIDE;
		}

		return MODE_FULL.equals(currentMode) ? 1.0F : multiplierValue(mod.movementMultiplier.get());
	}

	/**
	 * Turns a Movement Multiplier option into its number.
	 */
	private static float multiplierValue(String option) {
		return switch (option) {
			case MULTIPLIER_02 -> 0.2F;
			case MULTIPLIER_05 -> 0.5F;
			case MULTIPLIER_075 -> 0.75F;
			default -> 1.0F;
		};
	}

	/**
	 * Says whether the switch for the active item action is on.
	 */
	private boolean handles(ItemUseAnimation animation) {
		return switch (animation) {
			case EAT -> this.eating.get();
			case DRINK -> this.drinking.get();
			case BOW -> this.bow.get();
			case BLOCK -> this.shield.get();
			case CROSSBOW -> this.crossbow.get();
			default -> this.otherItems.get();
		};
	}
}
