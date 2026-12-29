package com.example.customclient.keybind;

import java.util.List;

import com.example.customclient.mod.ClientMod;
import com.example.customclient.setting.ModeSetting;
import com.example.customclient.setting.NumberSetting;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;

/**
 * Key bind data of one mod: the assigned key, the activation mode and the
 * Double Press time window. {@link KeybindManager} owns every instance and
 * does all input handling.
 */
public final class Keybind {
	public static final double MIN_DOUBLE_PRESS_MS = 100.0;
	public static final double MAX_DOUBLE_PRESS_MS = 1000.0;
	public static final double DOUBLE_PRESS_STEP_MS = 50.0;
	public static final double DEFAULT_DOUBLE_PRESS_MS = 300.0;
	/** Highest mouse button Minecraft can bind: GLFW mouse buttons 0 to 7. */
	public static final int MAX_MOUSE_BUTTON = 7;
	// GLFW keyboard key codes: GLFW_KEY_SPACE is the first key, GLFW_KEY_LAST the last.
	private static final int MIN_KEY_CODE = 32;
	private static final int MAX_KEY_CODE = 348;

	private final ClientMod mod;
	private final KeyMapping mapping;
	private final ModeSetting modeSetting;
	private final NumberSetting doublePressSetting;
	private final InputConstants.Key defaultKey;
	private InputConstants.Key key;
	private Runnable changeListener = () -> {
	};

	Keybind(ClientMod mod, KeyMapping mapping, InputConstants.Key defaultKey) {
		this.mod = mod;
		this.mapping = mapping;
		this.defaultKey = defaultKey;
		this.key = defaultKey;
		this.modeSetting = new ModeSetting(
				"mode",
				"Mode",
				"How the key activates this mod: Toggle, Hold, Press or Double Press.",
				ActivationMode.names(),
				ActivationMode.TOGGLE.getDisplayName()
		);
		this.modeSetting.bindChangeListener(() -> this.changeListener.run());
		this.doublePressSetting = new NumberSetting(
				"double_press_ms",
				"Double press (ms)",
				"Time to press the key twice for Double Press mode, in milliseconds.",
				MIN_DOUBLE_PRESS_MS,
				MAX_DOUBLE_PRESS_MS,
				DOUBLE_PRESS_STEP_MS,
				DEFAULT_DOUBLE_PRESS_MS
		);
		this.doublePressSetting.bindChangeListener(() -> this.changeListener.run());
	}

	public ClientMod getMod() {
		return this.mod;
	}

	public String getId() {
		return this.mod.getId();
	}

	public KeyMapping getMapping() {
		return this.mapping;
	}

	public InputConstants.Key getDefaultKey() {
		return this.defaultKey;
	}

	public InputConstants.Key getKey() {
		return this.key;
	}

	void setKey(InputConstants.Key key) {
		this.key = key;
	}

	/**
	 * True when a key or mouse button is assigned.
	 */
	public boolean isBound() {
		return !isUnbound(this.key);
	}

	public ModeSetting getModeSetting() {
		return this.modeSetting;
	}

	public ActivationMode getMode() {
		ActivationMode mode = ActivationMode.fromName(this.modeSetting.get());
		return mode == null ? ActivationMode.TOGGLE : mode;
	}

	public NumberSetting getDoublePressSetting() {
		return this.doublePressSetting;
	}

	public double getDoublePressMs() {
		return this.doublePressSetting.get();
	}

	/**
	 * Full key name shown in the ClickGUI, for example "G" or "Left Button".
	 */
	public String getLabel() {
		return keyLabel(this.key);
	}

	/**
	 * Short key name shown in the mod HUD rows, for example "G" or "M1".
	 */
	public String getCompactLabel() {
		return compactLabel(this.key);
	}

	void bindChangeListener(Runnable changeListener) {
		this.changeListener = changeListener;
	}

	/**
	 * Puts the mode and the Double Press window back to their defaults. The key
	 * itself is set by {@link KeybindManager}.
	 */
	void resetSettings() {
		this.modeSetting.reset();
		this.doublePressSetting.reset();
	}

	JsonObject toJson() {
		JsonObject object = new JsonObject();
		object.addProperty("key", this.key.getName());
		object.addProperty("mode", this.modeSetting.get());
		object.addProperty("doublePressMs", this.doublePressSetting.get());
		return object;
	}

	/**
	 * Loads the fields that exist in the object. A missing field keeps its
	 * current value. An invalid field keeps its current value and adds a warning.
	 *
	 * @return true when at least one field was loaded
	 */
	boolean loadJson(JsonObject object, List<String> warnings) {
		boolean applied = false;
		JsonElement keyElement = object.get("key");

		if (keyElement != null) {
			InputConstants.Key parsed = null;

			if (keyElement.isJsonPrimitive() && keyElement.getAsJsonPrimitive().isString()) {
				parsed = parseKey(keyElement.getAsString());
			}

			if (parsed == null) {
				warnings.add(this.getId() + ": invalid key " + keyElement + ", using default");
			} else {
				this.key = parsed;
				applied = true;
			}
		}

		JsonElement modeElement = object.get("mode");

		if (modeElement != null) {
			ActivationMode mode = null;

			if (modeElement.isJsonPrimitive() && modeElement.getAsJsonPrimitive().isString()) {
				mode = ActivationMode.fromName(modeElement.getAsString());
			}

			if (mode == null) {
				warnings.add(this.getId() + ": invalid mode " + modeElement + ", using default");
			} else {
				this.modeSetting.set(mode.getDisplayName());
				applied = true;
			}
		}

		JsonElement windowElement = object.get("doublePressMs");

		if (windowElement != null) {
			boolean valid = windowElement.isJsonPrimitive() && windowElement.getAsJsonPrimitive().isNumber();

			if (valid) {
				double value = windowElement.getAsDouble();
				valid = Double.isFinite(value) && value >= MIN_DOUBLE_PRESS_MS && value <= MAX_DOUBLE_PRESS_MS;
			}

			if (!valid) {
				warnings.add(this.getId() + ": invalid double press window " + windowElement + ", using default");
			} else {
				this.doublePressSetting.set(windowElement.getAsDouble());
				applied = true;
			}
		}

		return applied;
	}

	/**
	 * True when the key means "no key assigned".
	 */
	public static boolean isUnbound(InputConstants.Key key) {
		return key == null || key.equals(InputConstants.UNKNOWN);
	}

	/**
	 * Turns a key into the form the client stores: keyboard keys, mouse buttons
	 * or {@link InputConstants#UNKNOWN}. Returns null for anything else.
	 */
	public static InputConstants.Key normalize(InputConstants.Key key) {
		if (key == null) {
			return null;
		}

		if (key.getType() == InputConstants.Type.KEYSYM && key.getValue() == InputConstants.UNKNOWN.getValue()) {
			return InputConstants.UNKNOWN;
		}

		int value = key.getValue();

		if (key.getType() == InputConstants.Type.KEYSYM) {
			return value >= MIN_KEY_CODE && value <= MAX_KEY_CODE ? key : null;
		}

		if (key.getType() == InputConstants.Type.MOUSE) {
			return value >= 0 && value <= MAX_MOUSE_BUTTON ? key : null;
		}

		return null;
	}

	/**
	 * Reads a saved key name such as "key.keyboard.g" or "key.mouse.left".
	 * Returns null when the name is not a keyboard key or mouse button.
	 */
	public static InputConstants.Key parseKey(String name) {
		if (name == null || name.isBlank()) {
			return null;
		}

		try {
			return normalize(InputConstants.getKey(name));
		} catch (RuntimeException exception) {
			return null;
		}
	}

	/**
	 * Default key for a mod, from its constructor key code. Unknown codes give
	 * {@link InputConstants#UNKNOWN}.
	 */
	public static InputConstants.Key keyFromCode(int defaultKeyCode) {
		if (defaultKeyCode == InputConstants.UNKNOWN.getValue()) {
			return InputConstants.UNKNOWN;
		}

		InputConstants.Key key = normalize(InputConstants.Type.KEYSYM.getOrCreate(defaultKeyCode));
		return key == null ? InputConstants.UNKNOWN : key;
	}

	/**
	 * Full key name for the ClickGUI. "None" when no key is assigned.
	 */
	public static String keyLabel(InputConstants.Key key) {
		if (isUnbound(key)) {
			return "None";
		}

		return key.getDisplayName().getString();
	}

	/**
	 * Short key name for the mod HUD rows: "M1" to "M8" for mouse buttons, the
	 * key name for keyboard keys, and an empty text for no key.
	 */
	public static String compactLabel(InputConstants.Key key) {
		if (isUnbound(key)) {
			return "";
		}

		if (key.getType() == InputConstants.Type.MOUSE) {
			return "M" + (key.getValue() + 1);
		}

		return key.getDisplayName().getString();
	}
}
