package com.example.customclient.gui;

import java.util.EnumMap;
import java.util.Map;

import com.example.customclient.mod.ModCategory;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Saved layout of the interactive ClickGUI panels: the collapsed state and an
 * optional fixed position of each category. The passive corner HUD ignores
 * this layout and keeps its automatic panel row.
 *
 * <p>The config stores one entry per category under the category id, for
 * example {@code "mace": {"x": 120, "y": 40, "collapsed": false}}. Missing
 * entries use the automatic panel row. Unknown category ids and invalid
 * values are ignored, so old configs and configs with unknown categories load
 * without errors.
 */
public final class PanelLayout {
	private static final int MAX_COORDINATE = 100_000;

	/** Top-left panel corner in GUI pixels. */
	public record Position(int x, int y) {
	}

	private static final class Entry {
		Integer x;
		Integer y;
		boolean collapsed;
	}

	private final Map<ModCategory, Entry> entries = new EnumMap<>(ModCategory.class);

	public boolean isCollapsed(ModCategory category) {
		Entry entry = category == null ? null : this.entries.get(category);
		return entry != null && entry.collapsed;
	}

	public void setCollapsed(ModCategory category, boolean collapsed) {
		if (category == null) {
			return;
		}

		Entry entry = this.entries.get(category);

		if (!collapsed) {
			if (entry != null) {
				entry.collapsed = false;
				this.removeIfDefault(category, entry);
			}

			return;
		}

		if (entry == null) {
			entry = new Entry();
			this.entries.put(category, entry);
		}

		entry.collapsed = true;
	}

	public Position getPosition(ModCategory category) {
		Entry entry = category == null ? null : this.entries.get(category);

		if (entry == null || entry.x == null || entry.y == null) {
			return null;
		}

		return new Position(entry.x, entry.y);
	}

	public void setPosition(ModCategory category, int x, int y) {
		if (category == null) {
			return;
		}

		Entry entry = this.entries.computeIfAbsent(category, key -> new Entry());
		entry.x = Math.max(0, Math.min(MAX_COORDINATE, x));
		entry.y = Math.max(0, Math.min(MAX_COORDINATE, y));
	}

	private void removeIfDefault(ModCategory category, Entry entry) {
		if (!entry.collapsed && (entry.x == null || entry.y == null)) {
			this.entries.remove(category);
		}
	}

	public JsonObject toJson() {
		JsonObject root = new JsonObject();

		for (Map.Entry<ModCategory, Entry> mapEntry : this.entries.entrySet()) {
			Entry entry = mapEntry.getValue();

			if (!entry.collapsed && (entry.x == null || entry.y == null)) {
				continue;
			}

			JsonObject object = new JsonObject();

			if (entry.x != null && entry.y != null) {
				object.addProperty("x", entry.x);
				object.addProperty("y", entry.y);
			}

			object.addProperty("collapsed", entry.collapsed);
			root.add(mapEntry.getKey().getId(), object);
		}

		return root;
	}

	public void fromJson(JsonElement json) {
		this.entries.clear();

		if (json == null || !json.isJsonObject()) {
			return;
		}

		JsonObject root = json.getAsJsonObject();

		for (ModCategory category : ModCategory.values()) {
			JsonElement element = root.get(category.getId());

			if (element == null || !element.isJsonObject()) {
				continue;
			}

			JsonObject object = element.getAsJsonObject();
			Entry entry = new Entry();
			Integer x = readCoordinate(object.get("x"));
			Integer y = readCoordinate(object.get("y"));

			if (x != null && y != null) {
				entry.x = x;
				entry.y = y;
			}

			JsonElement collapsed = object.get("collapsed");

			if (collapsed != null && collapsed.isJsonPrimitive() && collapsed.getAsJsonPrimitive().isBoolean()) {
				entry.collapsed = collapsed.getAsBoolean();
			}

			if (entry.collapsed || entry.x != null) {
				this.entries.put(category, entry);
			}
		}
	}

	private static Integer readCoordinate(JsonElement element) {
		if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
			return null;
		}

		try {
			double value = element.getAsDouble();

			if (!Double.isFinite(value)) {
				return null;
			}

			return (int) Math.round(Math.max(0.0, Math.min(MAX_COORDINATE, value)));
		} catch (RuntimeException exception) {
			return null;
		}
	}
}
