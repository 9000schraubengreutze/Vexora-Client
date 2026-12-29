package com.example.customclient.keybind;

/**
 * Current state of a mod's key bind, shown in the ClickGUI.
 */
public enum KeybindStatus {
	NONE("No key", 0xFF6B7280),
	READY("Ready", 0xFF4ADE80),
	CONFLICT("Conflict", 0xFFF87171);

	private final String label;
	private final int color;

	KeybindStatus(String label, int color) {
		this.label = label;
		this.color = color;
	}

	public String getLabel() {
		return this.label;
	}

	public int getColor() {
		return this.color;
	}
}
