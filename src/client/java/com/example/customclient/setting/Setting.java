package com.example.customclient.setting;

import java.util.Objects;

import com.google.gson.JsonElement;

/**
 * A value that belongs to a mod. The mod HUD settings card shows every
 * setting of the selected mod. Values are saved when they change.
 */
public abstract class Setting<T> {
	private final String id;
	private final String name;
	private final String description;
	private final T defaultValue;
	private T value;
	private String group = "";
	private Runnable changeListener = () -> {
	};

	protected Setting(String id, String name, String description, T defaultValue) {
		this.id = Objects.requireNonNull(id, "id");
		this.name = Objects.requireNonNull(name, "name");
		this.description = Objects.requireNonNull(description, "description");
		this.defaultValue = Objects.requireNonNull(defaultValue, "defaultValue");
		this.value = defaultValue;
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

	public final T getDefaultValue() {
		return this.defaultValue;
	}

	/**
	 * Title of the group this setting shows under in the settings card. Empty
	 * means the setting has no group title.
	 */
	public final String getGroup() {
		return this.group;
	}

	public final void setGroup(String group) {
		this.group = Objects.requireNonNull(group, "group");
	}

	public T get() {
		return this.value;
	}

	/**
	 * Changes the value, keeps it valid and saves the config.
	 */
	public void set(T newValue) {
		T cleaned = this.sanitize(newValue);
		if (!Objects.equals(this.value, cleaned)) {
			this.value = cleaned;
			this.changeListener.run();
		}
	}

	public final void reset() {
		this.set(this.defaultValue);
	}

	/**
	 * Used by the mod manager. Runs when the user changes the value.
	 */
	public final void bindChangeListener(Runnable changeListener) {
		this.changeListener = Objects.requireNonNull(changeListener, "changeListener");
	}

	/**
	 * Used by the GUI. Left click passes 1, right click passes -1.
	 *
	 * @param direction +1 to increase, -1 to decrease
	 * @param fast true when Shift is held
	 */
	public abstract void adjust(int direction, boolean fast);

	/**
	 * Short text shown next to the setting name.
	 */
	public abstract String displayValue();

	public abstract JsonElement toJson();

	/**
	 * Reads a saved value. Must not save the config or call the change listener.
	 */
	public abstract void fromJson(JsonElement json);

	protected final void setSilently(T newValue) {
		this.value = this.sanitize(newValue);
	}

	protected T sanitize(T newValue) {
		return newValue == null ? this.defaultValue : newValue;
	}
}
