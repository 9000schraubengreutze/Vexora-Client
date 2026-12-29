package com.example.customclient.mod;

import java.util.Locale;

/**
 * Groups mods into panels in the mod HUD and into filter chips in the ClickGUI.
 * Add your own values here if you need more categories; the mod HUD, the ClickGUI
 * and the Keybinds filter all follow this list. Panel and letter colors are set
 * in {@code ModHudRenderer.categoryColor}. A mod joins a category by passing it
 * to {@code super(...)} and registering the mod in
 * {@code CustomClient.onInitializeClient()}.
 */
public enum ModCategory {
	COMBAT("Combat"),
	/**
	 * Mace PvP category. Put Mace modules in {@code mod/builtin/}, extend
	 * {@code ClientMod}, pass {@code ModCategory.MACE} to {@code super(...)} and
	 * register them in {@code CustomClient.onInitializeClient()} before
	 * {@code ConfigManager.load(...)}. PearlCatchMod, StunSlamMod,
	 * ElytraDiveBombMod, SpearLungeMod, AutoWindChargeMod, MaceSwapMod, BreachSwapMod,
	 * FallHeightSpoofMod and ElytraMacingMod are the built-in Mace modules; add future Mace modules the same way.
	 */
	MACE("Mace", true),
	MOVEMENT("Movement"),
	HUD("HUD"),
	VISUAL("Visual"),
	RENDER("Render"),
	PLAYER_UTILITIES("Player Utilities"),
	PLAYER("Player"),
	MISC("Misc");

	private final String displayName;
	private final String id;
	private final boolean shownWhenEmpty;

	ModCategory(String displayName) {
		this(displayName, false);
	}

	ModCategory(String displayName, boolean shownWhenEmpty) {
		this.displayName = displayName;
		this.id = name().toLowerCase(Locale.ROOT);
		this.shownWhenEmpty = shownWhenEmpty;
	}

	public String getDisplayName() {
		return this.displayName;
	}

	/**
	 * Stable lowercase id of the category, for example {@code player_utilities}.
	 */
	public String getId() {
		return this.id;
	}

	/**
	 * True when the interactive ClickGUI shows this category as an empty panel
	 * before the first module of the category is registered. The passive corner
	 * HUD draws no empty panel; it shows the category when it has a visible module.
	 */
	public boolean isShownWhenEmpty() {
		return this.shownWhenEmpty;
	}
}
