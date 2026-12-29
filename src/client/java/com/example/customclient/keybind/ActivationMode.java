package com.example.customclient.keybind;

import java.util.Arrays;
import java.util.List;

/**
 * How an assigned key activates a mod.
 */
public enum ActivationMode {
	TOGGLE("Toggle"),
	HOLD("Hold"),
	PRESS("Press"),
	DOUBLE_PRESS("Double Press");

	private static final List<String> NAMES = Arrays.stream(values()).map(ActivationMode::getDisplayName).toList();

	private final String displayName;

	ActivationMode(String displayName) {
		this.displayName = displayName;
	}

	public String getDisplayName() {
		return this.displayName;
	}

	/**
	 * Display names of every mode, in cycle order. Used by the mode dropdown.
	 */
	public static List<String> names() {
		return NAMES;
	}

	/**
	 * Returns the mode with this display name, or null when the name is unknown.
	 */
	public static ActivationMode fromName(String name) {
		for (ActivationMode mode : values()) {
			if (mode.displayName.equals(name)) {
				return mode;
			}
		}

		return null;
	}
}
