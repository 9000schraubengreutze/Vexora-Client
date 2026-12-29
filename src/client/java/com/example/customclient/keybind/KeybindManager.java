package com.example.customclient.keybind;

import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.example.customclient.CustomClient;
import com.example.customclient.mod.ClientMod;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;

/**
 * Central key bind manager of the client. It registers one {@link Keybind} per
 * mod, reads keyboard and mouse input from the mod's own vanilla key mapping,
 * runs the activation modes, finds conflicts and saves the assignments.
 *
 * <p>Input only counts while a world is loaded, no screen is open and the game
 * window has focus. Opening a screen, losing focus or typing in chat releases
 * every Hold, clears armed Double Presses and drops pending presses.
 */
public final class KeybindManager {
	/**
	 * Result of an import or export, with a text for the ClickGUI.
	 */
	public record Result(boolean ok, String message) {
	}

	private static final Logger LOGGER = CustomClient.LOGGER;
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
	private static final String EXPORT_FILE_NAME = "customclient-keybinds.json";
	private static final Path EXPORT_PATH = FabricLoader.getInstance().getConfigDir().resolve(EXPORT_FILE_NAME);

	private final Runnable saveCallback;
	private final List<Keybind> keybinds = new ArrayList<>();
	private final Map<String, Keybind> keybindsById = new LinkedHashMap<>();
	/** Mods that are on because their Hold key is held. */
	private final Set<Keybind> holding = new LinkedHashSet<>();
	/** Mods switched off while their Hold key was still down. They wait for a release. */
	private final Set<Keybind> holdBlocked = new LinkedHashSet<>();
	/** Mods turned on by a Press and switched off again after the mod tick. */
	private final Set<Keybind> pulsing = new LinkedHashSet<>();
	/** Mods waiting for the second press of a Double Press. */
	private final Set<Keybind> armed = new LinkedHashSet<>();
	private final Map<Keybind, Long> lastPressNanos = new LinkedHashMap<>();
	private boolean autoRemoveConflicts;
	private boolean loading;
	private boolean resetting;
	/** True after the first tick, when Minecraft has loaded options.txt. */
	private boolean startupReconciled;
	/** True when the vanilla key mappings differ from the saved keys. */
	private boolean optionsDirty;

	public KeybindManager(Runnable saveCallback) {
		this.saveCallback = saveCallback;
	}

	/**
	 * Adds the key bind of a mod. Called by {@code ModManager.register}.
	 */
	public void register(ClientMod mod, KeyMapping mapping) {
		Keybind keybind = new Keybind(mod, mapping, Keybind.keyFromCode(mod.getDefaultKeyCode()));
		keybind.bindChangeListener(() -> this.onKeybindSettingChanged(keybind));
		this.keybinds.add(keybind);
		this.keybindsById.put(mod.getId(), keybind);
	}

	public List<Keybind> getKeybinds() {
		return Collections.unmodifiableList(this.keybinds);
	}

	public Keybind getKeybind(ClientMod mod) {
		return mod == null ? null : this.keybindsById.get(mod.getId());
	}

	public InputConstants.Key getKey(ClientMod mod) {
		Keybind keybind = this.getKeybind(mod);
		return keybind == null ? InputConstants.UNKNOWN : keybind.getKey();
	}

	public boolean isAutoRemoveConflicts() {
		return this.autoRemoveConflicts;
	}

	public void setAutoRemoveConflicts(boolean autoRemoveConflicts) {
		if (this.autoRemoveConflicts == autoRemoveConflicts) {
			return;
		}

		this.autoRemoveConflicts = autoRemoveConflicts;
		this.save();
	}

	// ----- Changing assignments. -----

	/**
	 * Assigns a key or mouse button to a mod and applies it at once.
	 *
	 * <p>With auto-remove conflicts on, other mods with the same key lose their
	 * key. The names of those mods are returned, so the caller can show what
	 * changed. With auto-remove off, duplicates stay and are reported as a
	 * conflict.
	 */
	public List<String> setKey(ClientMod mod, InputConstants.Key key) {
		Keybind keybind = this.getKeybind(mod);
		InputConstants.Key normalized = Keybind.normalize(key);

		if (keybind == null || normalized == null) {
			return List.of();
		}

		List<String> removed = new ArrayList<>();

		if (this.autoRemoveConflicts && !Keybind.isUnbound(normalized)) {
			for (Keybind other : this.keybinds) {
				if (other != keybind && normalized.equals(other.getKey())) {
					this.applyKey(other, InputConstants.UNKNOWN);
					removed.add(other.getMod().getName());
				}
			}
		}

		this.applyKey(keybind, normalized);
		this.save();
		return removed;
	}

	public void clearKey(ClientMod mod) {
		Keybind keybind = this.getKeybind(mod);

		if (keybind == null || !keybind.isBound()) {
			return;
		}

		this.applyKey(keybind, InputConstants.UNKNOWN);
		this.save();
	}

	public void resetKey(ClientMod mod) {
		Keybind keybind = this.getKeybind(mod);

		if (keybind == null) {
			return;
		}

		this.applyKey(keybind, keybind.getDefaultKey());
		this.save();
	}

	/**
	 * Puts every key back to its default, every mode to Toggle and every Double
	 * Press window to its default.
	 */
	public void resetAll() {
		this.resetting = true;

		try {
			for (Keybind keybind : this.keybinds) {
				this.applyKey(keybind, keybind.getDefaultKey());
				keybind.resetSettings();
			}
		} finally {
			this.resetting = false;
		}

		this.save();
	}

	private void applyKey(Keybind keybind, InputConstants.Key key) {
		this.clearRuntime(keybind);
		keybind.setKey(key);
		this.syncMapping(keybind);
	}

	// ----- Conflicts. -----

	/**
	 * Other mods that use the same key as this mod.
	 */
	public List<ClientMod> getConflicts(ClientMod mod) {
		List<ClientMod> conflicts = new ArrayList<>();
		Keybind keybind = this.getKeybind(mod);

		if (keybind == null || !keybind.isBound()) {
			return conflicts;
		}

		for (Keybind other : this.keybinds) {
			if (other != keybind && keybind.getKey().equals(other.getKey())) {
				conflicts.add(other.getMod());
			}
		}

		return conflicts;
	}

	public boolean hasConflict(ClientMod mod) {
		return !this.getConflicts(mod).isEmpty();
	}

	/**
	 * Status shown in the ClickGUI. Input is suspended while the screen is open,
	 * so a bound key is either in conflict or ready.
	 */
	public KeybindStatus getStatus(ClientMod mod) {
		Keybind keybind = this.getKeybind(mod);

		if (keybind == null || !keybind.isBound()) {
			return KeybindStatus.NONE;
		}

		if (this.hasConflict(mod)) {
			return KeybindStatus.CONFLICT;
		}

		return KeybindStatus.READY;
	}

	// ----- Runtime. -----

	/**
	 * Called at the start of every client tick, before the mods tick.
	 */
	public void tick(Minecraft client) {
		if (!this.startupReconciled) {
			this.startupReconciled = true;
			// Minecraft reads options.txt during startup, which can happen after
			// the key bind config is loaded. Put the saved keys back on the
			// vanilla key mappings before any input is handled.
			this.syncAllMappings();
		}

		if (this.optionsDirty) {
			this.optionsDirty = false;

			if (client.options != null) {
				// Keep options.txt in step with the assigned keys.
				client.options.save();
			}
		}

		if (client.screen != null || client.player == null || client.level == null || !client.isWindowActive()) {
			this.releaseAll();
			return;
		}

		this.syncFromControls();
		long now = System.nanoTime();

		for (Keybind keybind : this.keybinds) {
			KeyMapping mapping = keybind.getMapping();
			int clicks = 0;

			while (mapping.consumeClick()) {
				clicks++;
			}

			ClientMod mod = keybind.getMod();

			if (!keybind.isBound()) {
				// A mod without a key keeps no hold state.
				this.releaseHold(keybind);
				this.holdBlocked.remove(keybind);
				this.armed.remove(keybind);
				this.lastPressNanos.remove(keybind);
				continue;
			}

			while (clicks > 0 && mod.onKeybindClick(client)) {
				clicks--;
			}

			if (clicks == 0) {
				continue;
			}

			switch (keybind.getMode()) {
				case TOGGLE -> {
					for (int i = 0; i < clicks; i++) {
						mod.toggle();
					}
				}
				case HOLD -> {
					boolean down = mapping.isDown() || clicks > 0;

					if (down) {
						if (!this.holding.contains(keybind) && !this.holdBlocked.contains(keybind)) {
							this.holding.add(keybind);
							mod.setEnabled(true);
						}
					} else {
						this.holdBlocked.remove(keybind);
						this.releaseHold(keybind);
					}
				}
				case PRESS -> {
					for (int i = 0; i < clicks; i++) {
						if (!mod.isEnabled() && !this.pulsing.contains(keybind)) {
							this.pulsing.add(keybind);
							mod.setEnabled(true);
						}
					}
				}
				case DOUBLE_PRESS -> {
					long windowNanos = (long) (keybind.getDoublePressMs() * 1_000_000.0);
					Long last = this.lastPressNanos.get(keybind);

					if (this.armed.contains(keybind) && (last == null || now - last > windowNanos)) {
						this.armed.remove(keybind);
						this.lastPressNanos.remove(keybind);
					}

					for (int i = 0; i < clicks; i++) {
						if (this.armed.contains(keybind)) {
							this.armed.remove(keybind);
							this.lastPressNanos.remove(keybind);
							mod.toggle();
						} else {
							this.armed.add(keybind);
							this.lastPressNanos.put(keybind, now);
						}
					}
				}
			}
		}
	}

	/**
	 * Called at the end of every client tick, after the mods tick. Press mods
	 * that were turned on this tick and not kept on turn off again here.
	 */
	public void afterModTick(Minecraft client) {
		if (this.pulsing.isEmpty()) {
			return;
		}

		List<Keybind> pulses = new ArrayList<>(this.pulsing);
		this.pulsing.clear();

		for (Keybind keybind : pulses) {
			keybind.getMod().setEnabled(false);
		}
	}

	/**
	 * Called by {@code ModManager} whenever a mod turns on or off, whatever
	 * caused it. Switching a mod off releases its Hold state.
	 */
	public void onModStateChanged(ClientMod mod, boolean enabled) {
		Keybind keybind = this.getKeybind(mod);

		if (keybind == null || enabled) {
			return;
		}

		this.pulsing.remove(keybind);

		if (this.holding.remove(keybind) && keybind.getMapping().isDown()) {
			// Switched off while the Hold key is still down: wait for a release
			// instead of turning the mod on again on the next tick.
			this.holdBlocked.add(keybind);
		}
	}

	/**
	 * Releases every Hold, armed press and pending press. Called when a screen
	 * opens, the window loses focus or the game closes.
	 */
	public void releaseAll() {
		this.clearAllRuntime();
		this.drainMappings();
	}

	private void clearRuntime(Keybind keybind) {
		this.armed.remove(keybind);
		this.lastPressNanos.remove(keybind);
		this.pulsing.remove(keybind);
		this.holdBlocked.remove(keybind);
		this.releaseHold(keybind);
	}

	private void releaseHold(Keybind keybind) {
		if (this.holding.remove(keybind)) {
			keybind.getMod().setEnabled(false);
		}
	}

	private void clearAllRuntime() {
		for (Keybind keybind : new ArrayList<>(this.holding)) {
			this.holding.remove(keybind);
			keybind.getMod().setEnabled(false);
		}

		this.holdBlocked.clear();
		this.armed.clear();
		this.lastPressNanos.clear();
		this.pulsing.clear();
	}

	private void drainMappings() {
		for (Keybind keybind : this.keybinds) {
			KeyMapping mapping = keybind.getMapping();

			while (mapping.consumeClick()) {
				// Drop presses that happened while input was suspended.
			}

			mapping.setDown(false);
		}
	}

	private void onKeybindSettingChanged(Keybind keybind) {
		ActivationMode mode = keybind.getMode();

		if (mode != ActivationMode.HOLD) {
			this.releaseHold(keybind);
			this.holdBlocked.remove(keybind);
		}

		if (mode != ActivationMode.DOUBLE_PRESS) {
			this.armed.remove(keybind);
			this.lastPressNanos.remove(keybind);
		}

		if (!this.loading && !this.resetting) {
			this.save();
		}
	}

	// ----- Keeping the vanilla key mappings in sync. -----

	private void syncMapping(Keybind keybind) {
		KeyMapping mapping = keybind.getMapping();

		if (!readMappingKey(mapping).equals(keybind.getKey())) {
			mapping.setKey(keybind.getKey());
			// Rebuilds Minecraft's key lookup table, so the new key works at once.
			KeyMapping.resetMapping();
			this.optionsDirty = true;
		}

		mapping.setDown(false);

		while (mapping.consumeClick()) {
			// Drop presses that happened before the key changed.
		}
	}

	private void syncAllMappings() {
		for (Keybind keybind : this.keybinds) {
			this.syncMapping(keybind);
		}
	}

	/**
	 * Adopts keys that were changed in Options > Controls > VEXORA.
	 */
	private void syncFromControls() {
		boolean changed = false;

		for (Keybind keybind : this.keybinds) {
			InputConstants.Key mapped = Keybind.normalize(readMappingKey(keybind.getMapping()));

			if (mapped == null || mapped.equals(keybind.getKey())) {
				continue;
			}

			this.clearRuntime(keybind);
			keybind.setKey(mapped);
			changed = true;
		}

		if (changed) {
			this.optionsDirty = true;
			this.save();
		}
	}

	private static InputConstants.Key readMappingKey(KeyMapping mapping) {
		try {
			return InputConstants.getKey(mapping.saveString());
		} catch (RuntimeException exception) {
			return InputConstants.UNKNOWN;
		}
	}

	// ----- Saving, loading, import and export. -----

	public JsonObject toJson() {
		JsonObject root = new JsonObject();
		root.addProperty("autoRemoveConflicts", this.autoRemoveConflicts);
		JsonObject bindings = new JsonObject();

		for (Keybind keybind : this.keybinds) {
			bindings.add(keybind.getId(), keybind.toJson());
		}

		root.add("bindings", bindings);
		return root;
	}

	/**
	 * Used by {@code ConfigManager} after the mods are loaded. Missing or
	 * invalid entries keep their defaults; invalid entries are logged.
	 */
	public void fromJson(JsonElement json) {
		if (json == null) {
			return;
		}

		boolean wasLoading = this.loading;
		this.loading = true;

		try {
			if (!json.isJsonObject()) {
				LOGGER.warn("Ignored keybinds config: expected an object");
			} else {
				LoadReport report = this.applyJson(json.getAsJsonObject());

				for (String warning : report.warnings) {
					LOGGER.warn("Keybinds: {}", warning);
				}
			}
		} finally {
			this.loading = wasLoading;
		}

		this.syncAllMappings();
		this.clearAllRuntime();
	}

	/**
	 * Writes every key bind to {@code config/customclient-keybinds.json}.
	 */
	public Result exportKeybinds() {
		JsonObject root = new JsonObject();
		root.addProperty("configVersion", 1);
		root.add("keybinds", this.toJson());

		try {
			Files.createDirectories(EXPORT_PATH.getParent());
			Files.writeString(EXPORT_PATH, GSON.toJson(root), StandardCharsets.UTF_8);
			return new Result(true, "Exported keybinds to config/" + EXPORT_FILE_NAME);
		} catch (Exception exception) {
			LOGGER.warn("Could not export keybinds to {}", EXPORT_PATH, exception);
			return new Result(false, "Export failed: could not write config/" + EXPORT_FILE_NAME);
		}
	}

	/**
	 * Reads {@code config/customclient-keybinds.json} and applies it at once.
	 * Modules that are not in the file and invalid values use their defaults.
	 */
	public Result importKeybinds() {
		if (!Files.isRegularFile(EXPORT_PATH)) {
			return new Result(false, "No export file at config/" + EXPORT_FILE_NAME);
		}

		JsonObject section;

		try (Reader reader = Files.newBufferedReader(EXPORT_PATH, StandardCharsets.UTF_8)) {
			JsonElement root = JsonParser.parseReader(reader);

			if (!root.isJsonObject()) {
				return new Result(false, "Import failed: file is not a keybind config");
			}

			JsonElement wrapped = root.getAsJsonObject().get("keybinds");
			JsonElement candidate = wrapped != null ? wrapped : root;

			if (!candidate.isJsonObject()) {
				return new Result(false, "Import failed: file is not a keybind config");
			}

			section = candidate.getAsJsonObject();
		} catch (Exception exception) {
			LOGGER.warn("Could not read keybind export {}", EXPORT_PATH, exception);
			return new Result(false, "Import failed: could not read config/" + EXPORT_FILE_NAME);
		}

		LoadReport report;
		this.loading = true;

		try {
			this.resetAllForLoad();
			report = this.applyJson(section);
		} finally {
			this.loading = false;
		}

		for (String warning : report.warnings) {
			LOGGER.warn("Keybinds import: {}", warning);
		}

		this.syncAllMappings();
		this.clearAllRuntime();
		this.save();

		StringBuilder message = new StringBuilder("Imported ");
		message.append(report.applied).append(" of ").append(this.keybinds.size()).append(" keybinds");

		if (report.invalid > 0) {
			message.append(" (").append(report.invalid).append(" invalid values used defaults)");
		}

		return new Result(true, message.toString());
	}

	private void resetAllForLoad() {
		boolean wasResetting = this.resetting;
		this.resetting = true;

		try {
			for (Keybind keybind : this.keybinds) {
				keybind.setKey(keybind.getDefaultKey());
				keybind.resetSettings();
			}
		} finally {
			this.resetting = wasResetting;
		}
	}

	private LoadReport applyJson(JsonObject root) {
		LoadReport report = new LoadReport();
		JsonElement autoElement = root.get("autoRemoveConflicts");

		if (autoElement != null) {
			if (autoElement.isJsonPrimitive() && autoElement.getAsJsonPrimitive().isBoolean()) {
				this.autoRemoveConflicts = autoElement.getAsBoolean();
			} else {
				report.warn("autoRemoveConflicts must be true or false, using default");
			}
		}

		JsonElement bindingsElement = root.get("bindings");

		if (bindingsElement == null) {
			return report;
		}

		if (!bindingsElement.isJsonObject()) {
			report.warn("bindings must be an object, using defaults");
			return report;
		}

		JsonObject bindings = bindingsElement.getAsJsonObject();

		for (Keybind keybind : this.keybinds) {
			JsonElement entry = bindings.get(keybind.getId());

			if (entry == null) {
				continue;
			}

			if (!entry.isJsonObject()) {
				report.warn(keybind.getId() + " entry must be an object, using defaults");
				continue;
			}

			List<String> warnings = new ArrayList<>();

			if (keybind.loadJson(entry.getAsJsonObject(), warnings)) {
				report.applied++;
			}

			for (String warning : warnings) {
				report.warn(warning);
			}
		}

		return report;
	}

	private void save() {
		this.saveCallback.run();
	}

	private static final class LoadReport {
		int applied;
		int invalid;
		final List<String> warnings = new ArrayList<>();

		void warn(String message) {
			this.invalid++;
			this.warnings.add(message);
		}
	}
}
