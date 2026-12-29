package com.example.customclient.setting;

import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import com.google.gson.JsonElement;

/**
 * A true/false setting that mirrors a mod's own on/off state. It shows as a
 * row in the mod's settings card, so the mod can be switched from the card as
 * well as from its mod row. The top-level {@code enabled} value in the config
 * stays the source of truth.
 */
public final class ModuleEnabledSetting extends BooleanSetting {
	private final BooleanSupplier state;
	private final Consumer<Boolean> setter;

	public ModuleEnabledSetting(String id, String name, String description, BooleanSupplier state, Consumer<Boolean> setter) {
		super(id, name, description, false);
		this.state = Objects.requireNonNull(state, "state");
		this.setter = Objects.requireNonNull(setter, "setter");
	}

	@Override
	public Boolean get() {
		return this.state.getAsBoolean();
	}

	@Override
	public void set(Boolean newValue) {
		this.setter.accept(Boolean.TRUE.equals(newValue));
	}

	@Override
	public void fromJson(JsonElement json) {
		// The mod's top-level "enabled" value controls the state.
	}
}
