package com.example.customclient.mod;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import com.example.customclient.conflict.ConflictGroup;
import com.example.customclient.setting.BooleanSetting;
import com.example.customclient.setting.Setting;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

/**
 * Base class for every custom mod in the client.
 *
 * <p>Create a subclass, add settings with {@link #add(Setting)} and register it
 * in {@code CustomClient.onInitializeClient()}. See {@code docs/CUSTOM_MODS.md}.
 */
public abstract class ClientMod {
	private final String id;
	private final String name;
	private final String description;
	private final ModCategory category;
	private final int defaultKeyCode;
	private final boolean enabledByDefault;
	private final List<Setting<?>> settings = new ArrayList<>();
	private final Set<ConflictGroup> baseConflictGroups = EnumSet.noneOf(ConflictGroup.class);
	private final Map<BooleanSetting, ConflictGroup> conflictToggles = new LinkedHashMap<>();
	private boolean conflictDominant;

	private boolean enabled;
	private boolean stateTransition;
	private Boolean pendingEnabled;
	private KeyMapping toggleKey;
	private ModManager manager;

	/**
	 * Creates a mod with no key bind and disabled by default.
	 */
	protected ClientMod(String id, String name, String description, ModCategory category) {
		this(id, name, description, category, InputConstants.UNKNOWN.getValue(), false);
	}

	/**
	 * Creates a mod with a default key bind and disabled by default.
	 */
	protected ClientMod(String id, String name, String description, ModCategory category, int defaultKeyCode) {
		this(id, name, description, category, defaultKeyCode, false);
	}

	protected ClientMod(String id, String name, String description, ModCategory category, int defaultKeyCode, boolean enabledByDefault) {
		if (id == null || !id.matches("[a-z0-9_]+")) {
			throw new IllegalArgumentException("Mod id must use only a-z, 0-9 and _: " + id);
		}

		this.id = id;
		this.name = Objects.requireNonNull(name, "name");
		this.description = Objects.requireNonNull(description, "description");
		this.category = Objects.requireNonNull(category, "category");
		this.defaultKeyCode = defaultKeyCode;
		this.enabledByDefault = enabledByDefault;
	}

	/**
	 * Adds a setting to this mod. Call it from the field initializers.
	 */
	protected final <T extends Setting<?>> T add(T setting) {
		this.settings.add(Objects.requireNonNull(setting, "setting"));
		return setting;
	}

	/**
	 * Adds a setting that shows under a group title in the settings card.
	 */
	protected final <S extends Setting<?>> S add(S setting, String group) {
		Objects.requireNonNull(setting, "setting").setGroup(group);
		return this.add(setting);
	}

	/**
	 * Declares conflict groups that this mod uses while it is enabled. Add the
	 * call in the constructor. A mod can also map an on/off setting with
	 * {@link #addConflictToggle(BooleanSetting, ConflictGroup)} when the group
	 * counts only while that setting is on.
	 */
	protected final void addConflictGroups(ConflictGroup... groups) {
		for (ConflictGroup group : groups) {
			this.baseConflictGroups.add(Objects.requireNonNull(group, "group"));
		}
	}

	/**
	 * Maps an on/off setting to a conflict group that counts only while the
	 * setting is on. For example, Use Spear Lunge maps to SPEAR_LUNGE.
	 */
	protected final BooleanSetting addConflictToggle(BooleanSetting setting, ConflictGroup group) {
		this.conflictToggles.put(Objects.requireNonNull(setting, "setting"), Objects.requireNonNull(group, "group"));
		return setting;
	}

	/**
	 * Marks this mod as dominant in Auto-Disable conflicts. A dominant module and
	 * its active sub-toggles keep control, and matching standalone modules stay
	 * off while the conflict exists. Elytra Macing is dominant.
	 */
	protected final void setConflictDominant(boolean dominant) {
		this.conflictDominant = dominant;
	}

	public final boolean isConflictDominant() {
		return this.conflictDominant;
	}

	/**
	 * Conflict groups this mod uses while it is on, including groups of its
	 * sub-toggles that are currently on.
	 */
	public final Set<ConflictGroup> getConflictGroups() {
		if (this.baseConflictGroups.isEmpty() && this.conflictToggles.isEmpty()) {
			return Collections.emptySet();
		}

		EnumSet<ConflictGroup> groups = EnumSet.noneOf(ConflictGroup.class);
		groups.addAll(this.baseConflictGroups);

		for (Map.Entry<BooleanSetting, ConflictGroup> entry : this.conflictToggles.entrySet()) {
			if (entry.getKey().get()) {
				groups.add(entry.getValue());
			}
		}

		return Collections.unmodifiableSet(groups);
	}

	/**
	 * Conflict groups this mod always uses while enabled, without sub-toggles.
	 */
	public final Set<ConflictGroup> getBaseConflictGroups() {
		return Collections.unmodifiableSet(this.baseConflictGroups);
	}

	/**
	 * Returns the conflict group of a sub-toggle setting, or null when the
	 * setting is not a conflict toggle.
	 */
	public final ConflictGroup getConflictToggleGroup(Setting<?> setting) {
		return setting == null ? null : this.conflictToggles.get(setting);
	}

	public final String getId() {
		return this.id;
	}

	public final String getName() {
		return this.name;
	}

	public final String getDescription() {
		return this.description;
	}

	public final ModCategory getCategory() {
		return this.category;
	}

	public final List<Setting<?>> getSettings() {
		return Collections.unmodifiableList(this.settings);
	}

	public final boolean isEnabled() {
		return this.enabled;
	}

	public final KeyMapping getToggleKey() {
		return this.toggleKey;
	}

	public final int getDefaultKeyCode() {
		return this.defaultKeyCode;
	}

	/**
	 * Flips this mod on or off and saves the config.
	 */
	public final void toggle() {
		this.setEnabled(!this.enabled);
	}

	/**
	 * Turns this mod on or off and saves the config.
	 */
	public final void setEnabled(boolean enabled) {
		if (this.stateTransition) {
			// A callback re-entered this mod. Queue the state and apply it when the
			// current onEnable/onDisable finishes, so callbacks cannot recurse.
			if (this.enabled != enabled) {
				this.pendingEnabled = enabled;
			}

			return;
		}

		if (this.enabled == enabled) {
			return;
		}

		this.stateTransition = true;

		try {
			boolean allowed = !enabled || this.manager == null || this.manager.getConflicts().beforeModEnable(this);

			if (allowed) {
				this.enabled = enabled;

				if (this.manager != null && this.manager.isStarted()) {
					if (enabled) {
						this.onEnable();
					} else {
						this.onDisable();
					}
				}

				if (this.manager != null) {
					this.manager.onModStateChanged(this, enabled);
					this.manager.saveConfig();
				}
			}
		} finally {
			this.stateTransition = false;
		}

		Boolean pending = this.pendingEnabled;
		this.pendingEnabled = null;

		if (pending != null && pending.booleanValue() != this.enabled) {
			this.setEnabled(pending.booleanValue());
		}
	}

	/**
	 * Called when a setting of this mod changes, before the config is saved.
	 * Runs also while the mod is off and outside a world, so a mod can keep
	 * related settings in step in the settings card at any time.
	 */
	protected void onSettingChanged(Setting<?> setting) {
	}

	/**
	 * Called when the mod turns on.
	 */
	public void onEnable() {
	}

	/**
	 * Called when the mod turns off or the game closes.
	 */
	public void onDisable() {
	}

	/**
	 * Called by the key bind manager for each click of this mod's key, before
	 * the key's Activation Mode runs. Return true when the mod used the click,
	 * so the key mode does not act on it. The default does nothing and lets the
	 * key mode run. Spear Lunge uses this so its key can start a lunge in
	 * Keybind activation mode.
	 */
	public boolean onKeybindClick(Minecraft client) {
		return false;
	}

	/**
	 * Called every client tick while this mod is enabled.
	 */
	public void onTick(Minecraft client) {
	}

	/**
	 * Called every frame while this mod is enabled and a world is loaded.
	 * Draw HUD text here with the graphics helper.
	 */
	public void onHudRender(GuiGraphics graphics, Minecraft client) {
	}

	// ----- Internal wiring, used by ModManager and ConfigManager. -----

	final void attach(ModManager manager, KeyMapping toggleKey) {
		this.manager = manager;
		this.toggleKey = toggleKey;
		this.enabled = this.enabledByDefault;

		for (Setting<?> setting : this.settings) {
			setting.bindChangeListener(() -> {
				this.onSettingChanged(setting);
				manager.getConflicts().onSettingChanged(this, setting);
				manager.saveConfig();
			});
		}
	}

	public final void applyLoadedState(boolean enabled) {
		this.enabled = enabled;
	}

	final void activate() {
		if (this.enabled) {
			this.onEnable();
		}
	}

	final void deactivate() {
		if (this.enabled) {
			this.onDisable();
		}
	}
}
