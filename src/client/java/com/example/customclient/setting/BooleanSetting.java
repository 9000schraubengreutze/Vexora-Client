package com.example.customclient.setting;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;

/**
 * An on/off setting.
 */
public class BooleanSetting extends Setting<Boolean> {
	public BooleanSetting(String id, String name, String description, boolean defaultValue) {
		super(id, name, description, defaultValue);
	}

	public void toggle() {
		this.set(!this.get());
	}

	@Override
	public void adjust(int direction, boolean fast) {
		this.toggle();
	}

	@Override
	public String displayValue() {
		return this.get() ? "ON" : "OFF";
	}

	@Override
	public JsonElement toJson() {
		return new JsonPrimitive(this.get());
	}

	@Override
	public void fromJson(JsonElement json) {
		if (json == null || !json.isJsonPrimitive() || !json.getAsJsonPrimitive().isBoolean()) {
			throw new IllegalArgumentException("Expected true or false");
		}

		this.setSilently(json.getAsBoolean());
	}
}
