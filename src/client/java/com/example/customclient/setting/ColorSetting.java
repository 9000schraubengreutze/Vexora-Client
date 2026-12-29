package com.example.customclient.setting;

import java.util.Locale;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;

/**
 * A color setting. The value is an opaque ARGB color (alpha 0xFF). The GUI
 * shows the color as a swatch with its hex code; a left click opens the color
 * picker, right click steps backwards through the preset {@link #PRESETS
 * palette} and middle click resets the default.
 */
public final class ColorSetting extends Setting<Integer> {
	/** Preset colors of the color picker, as 0xRRGGBB values. */
	public static final int[] PRESETS = {
		0xFFFFFF, 0xF3F4F6, 0x9CA3AF, 0x374151, 0x000000, 0xF87171, 0xFB923C, 0xFBBF24,
		0xFDE047, 0x4ADE80, 0x2DD4BF, 0x22D3EE, 0x38BDF8, 0x60A5FA, 0xA78BFA, 0xE879F9
	};

	public ColorSetting(String id, String name, String description, int defaultColor) {
		super(id, name, description, 0xFF000000 | (defaultColor & 0xFFFFFF));
	}

	/** The color as 0xRRGGBB. */
	public int getRgb() {
		return this.get() & 0xFFFFFF;
	}

	/** The color as opaque 0xFFRRGGBB. */
	public int getArgb() {
		return 0xFF000000 | this.getRgb();
	}

	public void setRgb(int rgb) {
		this.set(0xFF000000 | (rgb & 0xFFFFFF));
	}

	@Override
	public void adjust(int direction, boolean fast) {
		int rgb = this.getRgb();
		int index = -1;

		for (int i = 0; i < PRESETS.length; i++) {
			if (PRESETS[i] == rgb) {
				index = i;
				break;
			}
		}

		int next;

		if (index < 0) {
			next = direction >= 0 ? 0 : PRESETS.length - 1;
		} else {
			next = Math.floorMod(index + Integer.signum(direction), PRESETS.length);
		}

		this.setRgb(PRESETS[next]);
	}

	@Override
	public String displayValue() {
		return String.format(Locale.ROOT, "#%06X", this.getRgb());
	}

	@Override
	public JsonElement toJson() {
		return new JsonPrimitive(this.displayValue());
	}

	@Override
	public void fromJson(JsonElement json) {
		if (json == null || !json.isJsonPrimitive()) {
			throw new IllegalArgumentException("Expected a color");
		}

		JsonPrimitive primitive = json.getAsJsonPrimitive();

		if (primitive.isNumber()) {
			this.setSilently(0xFF000000 | (primitive.getAsInt() & 0xFFFFFF));
			return;
		}

		if (!primitive.isString()) {
			throw new IllegalArgumentException("Expected a color");
		}

		String text = primitive.getAsString().trim();

		if (text.startsWith("#")) {
			text = text.substring(1);
		}

		if (text.length() != 6) {
			throw new IllegalArgumentException("Expected #RRGGBB");
		}

		try {
			this.setSilently(0xFF000000 | Integer.parseInt(text, 16));
		} catch (NumberFormatException exception) {
			throw new IllegalArgumentException("Expected #RRGGBB");
		}
	}

	@Override
	protected Integer sanitize(Integer newValue) {
		return newValue == null ? this.getDefaultValue() : 0xFF000000 | (newValue & 0xFFFFFF);
	}
}
