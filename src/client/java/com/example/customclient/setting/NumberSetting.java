package com.example.customclient.setting;

import java.util.Locale;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;

/**
 * A number setting with a minimum, a maximum and a step size.
 */
public final class NumberSetting extends Setting<Double> {
	private final double min;
	private final double max;
	private final double step;
	private final String suffix;

	public NumberSetting(String id, String name, String description, double min, double max, double step, double defaultValue) {
		this(id, name, description, min, max, step, defaultValue, "");
	}

	/**
	 * Creates a number setting whose shown value ends with {@code suffix}, for
	 * example {@code "%"} or {@code " px"}.
	 */
	public NumberSetting(String id, String name, String description, double min, double max, double step, double defaultValue,
			String suffix) {
		super(id, name, description, defaultValue);
		this.suffix = suffix == null ? "" : suffix;

		if (!(min < max)) {
			throw new IllegalArgumentException("min must be smaller than max");
		}

		if (!(step > 0.0) || !Double.isFinite(step)) {
			throw new IllegalArgumentException("step must be a positive number");
		}

		this.min = min;
		this.max = max;
		this.step = step;
		this.setSilently(defaultValue);
	}

	public double getMin() {
		return this.min;
	}

	public double getMax() {
		return this.max;
	}

	public double getStep() {
		return this.step;
	}

	@Override
	public void adjust(int direction, boolean fast) {
		double amount = this.step * (fast ? 5.0 : 1.0);
		this.set(this.get() + Integer.signum(direction) * amount);
	}

	@Override
	public String displayValue() {
		return format(this.get(), this.step) + this.suffix;
	}

	@Override
	public JsonElement toJson() {
		return new JsonPrimitive(this.get());
	}

	@Override
	public void fromJson(JsonElement json) {
		if (json == null || !json.isJsonPrimitive() || !json.getAsJsonPrimitive().isNumber()) {
			throw new IllegalArgumentException("Expected a number");
		}

		this.setSilently(json.getAsDouble());
	}

	@Override
	protected Double sanitize(Double newValue) {
		double number = newValue == null ? this.getDefaultValue() : newValue;

		if (!Double.isFinite(number)) {
			number = this.getDefaultValue();
		}

		double clamped = Math.max(this.min, Math.min(this.max, number));
		double steps = Math.round((clamped - this.min) / this.step);
		double snapped = this.min + steps * this.step;
		snapped = Math.max(this.min, Math.min(this.max, snapped));
		return Math.round(snapped * 1_000_000.0) / 1_000_000.0;
	}

	private static String format(double value, double step) {
		if (step >= 1.0 && value == Math.rint(value)) {
			return Long.toString((long) value);
		}

		String text = String.format(Locale.ROOT, "%.2f", value);

		while (text.endsWith("0")) {
			text = text.substring(0, text.length() - 1);
		}

		if (text.endsWith(".")) {
			text = text.substring(0, text.length() - 1);
		}

		return text;
	}
}
