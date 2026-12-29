package com.example.customclient.gui;

import java.util.LinkedHashMap;
import java.util.Map;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Saved positions of movable HUD widgets, keyed by module id. The config stores
 * one entry per widget under {@code hudLayout}, for example
 * {@code "armor_durability": {"x": 5, "y": 110}}.
 *
 * <p>Widgets without an entry use their default position. Unknown ids are
 * kept, and entries with invalid values are skipped, so old configs load
 * safely.
 */
public final class HudLayout {
	private static final int MAX_COORDINATE = 100_000;

	/** Top-left widget corner in GUI pixels. */
	public record Position(int x, int y) {
	}

	private final Map<String, Position> positions = new LinkedHashMap<>();

	public Position getPosition(String id) {
		return id == null ? null : this.positions.get(id);
	}

	public void setPosition(String id, int x, int y) {
		if (id == null || id.isBlank()) {
			return;
		}

		int clampedX = Math.max(0, Math.min(MAX_COORDINATE, x));
		int clampedY = Math.max(0, Math.min(MAX_COORDINATE, y));
		Position existing = this.positions.get(id);

		if (existing == null || existing.x() != clampedX || existing.y() != clampedY) {
			this.positions.put(id, new Position(clampedX, clampedY));
		}
	}

	public JsonObject toJson() {
		JsonObject root = new JsonObject();

		for (Map.Entry<String, Position> entry : this.positions.entrySet()) {
			JsonObject object = new JsonObject();
			object.addProperty("x", entry.getValue().x());
			object.addProperty("y", entry.getValue().y());
			root.add(entry.getKey(), object);
		}

		return root;
	}

	public void fromJson(JsonElement json) {
		this.positions.clear();

		if (json == null || !json.isJsonObject()) {
			return;
		}

		JsonObject root = json.getAsJsonObject();

		for (Map.Entry<String, JsonElement> entry : root.entrySet()) {
			String id = entry.getKey();
			JsonElement element = entry.getValue();

			if (id == null || id.isBlank() || element == null || !element.isJsonObject()) {
				continue;
			}

			JsonObject object = element.getAsJsonObject();
			Integer x = readCoordinate(object.get("x"));
			Integer y = readCoordinate(object.get("y"));

			if (x != null && y != null) {
				this.positions.put(id, new Position(x, y));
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
