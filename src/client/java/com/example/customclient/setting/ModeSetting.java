package com.example.customclient.setting;

import java.util.List;
import java.util.Objects;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;

/**
 * A setting that cycles through a fixed list of text options.
 */
public final class ModeSetting extends Setting<String> {
	private final List<String> modes;

	public ModeSetting(String id, String name, String description, List<String> modes, String defaultValue) {
		super(id, name, description, defaultValue);

		if (modes == null || modes.isEmpty()) {
			throw new IllegalArgumentException("modes must not be empty");
		}

		this.modes = List.copyOf(modes);

		if (!this.modes.contains(defaultValue)) {
			throw new IllegalArgumentException("defaultValue must be one of the modes");
		}
	}

	public List<String> getModes() {
		return this.modes;
	}

	@Override
	public void adjust(int direction, boolean fast) {
		int index = this.modes.indexOf(this.get());
		int next = Math.floorMod(index + Integer.signum(direction), this.modes.size());
		this.set(this.modes.get(next));
	}

	@Override
	public String displayValue() {
		return this.get();
	}

	@Override
	public JsonElement toJson() {
		return new JsonPrimitive(this.get());
	}

	@Override
	public void fromJson(JsonElement json) {
		if (json == null || !json.isJsonPrimitive() || !json.getAsJsonPrimitive().isString()) {
			throw new IllegalArgumentException("Expected a text option");
		}

		String value = json.getAsString();

		if (!this.modes.contains(value)) {
			throw new IllegalArgumentException("Unknown option: " + value);
		}

		this.setSilently(value);
	}

	@Override
	protected String sanitize(String newValue) {
		if (newValue == null || !this.modes.contains(newValue)) {
			return Objects.requireNonNullElse(this.getDefaultValue(), this.modes.get(0));
		}

		return newValue;
	}
}
