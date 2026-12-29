package com.example.customclient.setting;

import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;

/**
 * A selection of block filters, stored as comma separated filter ids and shown
 * in the settings card as an expandable list of checkboxes.
 *
 * <p>The settings card opens and closes the list with a left click. Each entry
 * in the open list toggles its filter with a left click. Middle click on the
 * closed row resets the selection to its default.
 */
public final class BlockSelectionSetting extends Setting<String> {
	/**
	 * The block filters of the XRay module. Each built-in filter maps to its
	 * ore blocks; the Custom filter has no blocks of its own and turns the
	 * custom block list on or off.
	 */
	public enum Filter {
		DIAMOND_ORE("diamond_ore", "Diamond Ore", "minecraft:diamond_ore"),
		DEEPSLATE_DIAMOND_ORE("deepslate_diamond_ore", "Deepslate Diamond Ore", "minecraft:deepslate_diamond_ore"),
		ANCIENT_DEBRIS("ancient_debris", "Ancient Debris", "minecraft:ancient_debris"),
		GOLD_ORE("gold_ore", "Gold Ore", "minecraft:gold_ore"),
		DEEPSLATE_GOLD_ORE("deepslate_gold_ore", "Deepslate Gold Ore", "minecraft:deepslate_gold_ore"),
		IRON_ORE("iron_ore", "Iron Ore", "minecraft:iron_ore"),
		DEEPSLATE_IRON_ORE("deepslate_iron_ore", "Deepslate Iron Ore", "minecraft:deepslate_iron_ore"),
		EMERALD_ORE("emerald_ore", "Emerald Ore", "minecraft:emerald_ore", "minecraft:deepslate_emerald_ore"),
		REDSTONE_ORE("redstone_ore", "Redstone Ore", "minecraft:redstone_ore", "minecraft:deepslate_redstone_ore"),
		LAPIS_ORE("lapis_ore", "Lapis Ore", "minecraft:lapis_ore", "minecraft:deepslate_lapis_ore"),
		COAL_ORE("coal_ore", "Coal Ore", "minecraft:coal_ore", "minecraft:deepslate_coal_ore"),
		COPPER_ORE("copper_ore", "Copper Ore", "minecraft:copper_ore", "minecraft:deepslate_copper_ore"),
		NETHER_GOLD_ORE("nether_gold_ore", "Nether Gold Ore", "minecraft:nether_gold_ore"),
		NETHER_QUARTZ_ORE("nether_quartz_ore", "Nether Quartz Ore", "minecraft:nether_quartz_ore"),
		CUSTOM("custom", "Custom Blocks");

		private final String id;
		private final String label;
		private final String[] blockIds;

		Filter(String id, String label, String... blockIds) {
			this.id = id;
			this.label = label;
			this.blockIds = blockIds;
		}

		/** Stable id used in the saved config. */
		public String id() {
			return this.id;
		}

		/** Name shown in the block selection list. */
		public String label() {
			return this.label;
		}

		/** Registry ids of the blocks of this filter; empty for Custom Blocks. */
		public String[] blockIds() {
			return this.blockIds;
		}
	}

	private String cachedValue;
	private final EnumSet<Filter> enabled = EnumSet.noneOf(Filter.class);

	public BlockSelectionSetting(String id, String name, String description, String defaultValue) {
		super(id, name, description, defaultValue);
		this.setSilently(normalize(defaultValue));
	}

	/** The value that selects every filter, used as the default. */
	public static String allEnabledValue() {
		return normalize(joinAll());
	}

	private static String joinAll() {
		StringBuilder builder = new StringBuilder();

		for (Filter filter : Filter.values()) {
			if (builder.length() > 0) {
				builder.append(", ");
			}

			builder.append(filter.id);
		}

		return builder.toString();
	}

	/** True when the filter is part of the selection. */
	public boolean isEnabled(Filter filter) {
		this.updateCache();
		return this.enabled.contains(filter);
	}

	/** Number of selected filters. */
	public int enabledCount() {
		this.updateCache();
		return this.enabled.size();
	}

	/** Adds or removes a filter from the selection and saves the config. */
	public void setEnabled(Filter filter, boolean on) {
		this.updateCache();
		EnumSet<Filter> next = EnumSet.copyOf(this.enabled);

		if (on) {
			next.add(filter);
		} else {
			next.remove(filter);
		}

		if (next.equals(this.enabled)) {
			return;
		}

		StringBuilder builder = new StringBuilder();

		for (Filter value : Filter.values()) {
			if (next.contains(value)) {
				if (builder.length() > 0) {
					builder.append(", ");
				}

				builder.append(value.id);
			}
		}

		this.set(builder.toString());
		this.updateCache();
	}

	/** Turns every filter on or off and saves the config. */
	public void setAll(boolean on) {
		this.set(on ? joinAll() : "");
		this.updateCache();
	}

	private void updateCache() {
		String value = this.get();

		if (value.equals(this.cachedValue)) {
			return;
		}

		this.cachedValue = value;
		this.enabled.clear();

		if (value.isEmpty()) {
			return;
		}

		for (String token : value.split(",")) {
			String id = token.trim();

			for (Filter filter : Filter.values()) {
				if (filter.id.equals(id)) {
					this.enabled.add(filter);
				}
			}
		}
	}

	@Override
	public void adjust(int direction, boolean fast) {
		// Filters toggle in the open block selection list, not with clicks on the row.
	}

	@Override
	public String displayValue() {
		return this.enabledCount() + "/" + Filter.values().length + " on";
	}

	@Override
	public JsonElement toJson() {
		return new JsonPrimitive(this.get());
	}

	@Override
	public void fromJson(JsonElement json) {
		if (json == null || !json.isJsonPrimitive() || !json.getAsJsonPrimitive().isString()) {
			throw new IllegalArgumentException("Expected a list of block filter ids as text");
		}

		this.setSilently(normalize(json.getAsString()));
	}

	@Override
	protected String sanitize(String newValue) {
		return normalize(newValue == null ? "" : newValue);
	}

	/** Keeps the known filter ids in their enum order, separated by commas. */
	static String normalize(String text) {
		Set<String> ids = new LinkedHashSet<>();

		for (String token : text.split(",")) {
			String id = token.trim().toLowerCase(Locale.ROOT);

			for (Filter filter : Filter.values()) {
				if (filter.id.equals(id)) {
					ids.add(id);
				}
			}
		}

		StringBuilder builder = new StringBuilder();

		for (Filter filter : Filter.values()) {
			if (ids.contains(filter.id)) {
				if (builder.length() > 0) {
					builder.append(", ");
				}

				builder.append(filter.id);
			}
		}

		return builder.toString();
	}
}
