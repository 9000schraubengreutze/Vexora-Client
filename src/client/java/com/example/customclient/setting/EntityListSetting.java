package com.example.customclient.setting;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;

/**
 * A list of entity type registry identifiers, stored as text and typed in the
 * settings card.
 *
 * <p>Entries are separated by commas. An entry without a namespace gets
 * {@code minecraft:}, letters are lowered, doubles are removed and entries
 * with characters outside the identifier rules are dropped. Left-click the row
 * to edit the list, Enter saves it and Esc cancels the edit. The Wallhack,
 * Healthbars and Nametags modules read the list for their custom entity filters.
 */
public final class EntityListSetting extends Setting<String> {
	/** Maximum length of the stored text. */
	public static final int MAX_LENGTH = 400;
	private static final int MAX_ITEMS = 48;
	private static final String ID_PATTERN = "[a-z0-9_.-]+:[a-z0-9_./-]+";

	private String cachedValue;
	private List<String> cachedEntries = List.of();

	public EntityListSetting(String id, String name, String description, String defaultValue) {
		super(id, name, description, defaultValue);
		this.setSilently(normalize(defaultValue == null ? "" : defaultValue));
	}

	/** The registry identifiers of the list in order, for example {@code minecraft:arrow}. */
	public List<String> getEntries() {
		String value = this.get();

		if (!value.equals(this.cachedValue)) {
			this.cachedValue = value;
			this.cachedEntries = value.isEmpty() ? List.of() : List.of(value.split(", "));
		}

		return this.cachedEntries;
	}

	/**
	 * Cleans a single typed entity type id into its stored form, or returns
	 * null when the text is not a valid identifier.
	 */
	public static String normalizeId(String text) {
		if (text == null) {
			return null;
		}

		String id = text.trim().toLowerCase(Locale.ROOT);

		if (id.isEmpty()) {
			return null;
		}

		if (!id.contains(":")) {
			id = "minecraft:" + id;
		}

		if (!id.matches(ID_PATTERN) || id.length() > MAX_LENGTH) {
			return null;
		}

		return id;
	}

	@Override
	public void adjust(int direction, boolean fast) {
		// The list is typed in the settings card, not stepped with clicks.
	}

	@Override
	public String displayValue() {
		int size = this.getEntries().size();

		if (size == 0) {
			return "None";
		}

		return size + (size == 1 ? " entity" : " entities");
	}

	@Override
	public JsonElement toJson() {
		return new JsonPrimitive(this.get());
	}

	@Override
	public void fromJson(JsonElement json) {
		if (json == null || !json.isJsonPrimitive() || !json.getAsJsonPrimitive().isString()) {
			throw new IllegalArgumentException("Expected a list of entity IDs as text");
		}

		this.setSilently(normalize(json.getAsString()));
	}

	@Override
	protected String sanitize(String newValue) {
		return normalize(newValue == null ? "" : newValue);
	}

	/** Cleans the text into comma separated full entity type identifiers. */
	static String normalize(String text) {
		Set<String> ids = new LinkedHashSet<>();
		int length = 0;

		for (String token : text.split(",")) {
			String id = normalizeId(token);

			if (id == null) {
				continue;
			}

			if (ids.size() >= MAX_ITEMS || length + id.length() + 2 > MAX_LENGTH) {
				break;
			}

			if (ids.add(id)) {
				length += id.length() + 2;
			}
		}

		return String.join(", ", ids);
	}
}
