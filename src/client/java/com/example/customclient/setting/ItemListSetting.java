package com.example.customclient.setting;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;

/**
 * A list of item registry identifiers, stored as text and typed in the
 * settings card.
 *
 * <p>Entries are separated by commas. An entry without a namespace gets
 * {@code minecraft:}, letters are lowered, doubles are removed and entries
 * with characters outside the identifier rules are dropped. Left-click the row
 * to edit the list, Enter saves it and Esc cancels the edit.
 */
public final class ItemListSetting extends Setting<String> {
	/** Maximum length of the typed text, also used by the settings card text field. */
	public static final int MAX_LENGTH = 400;
	private static final int MAX_ITEMS = 48;
	private static final String ID_PATTERN = "[a-z0-9_.-]+:[a-z0-9_./-]+";

	private String cachedValue;
	private List<String> cachedEntries = List.of();

	public ItemListSetting(String id, String name, String description, String defaultValue) {
		super(id, name, description, defaultValue);
		this.setSilently(normalize(defaultValue));
	}

	/**
	 * The registry identifiers of the list in order, for example
	 * {@code minecraft:diamond}.
	 */
	public List<String> getEntries() {
		String value = this.get();

		if (!value.equals(this.cachedValue)) {
			this.cachedValue = value;
			this.cachedEntries = value.isEmpty() ? List.of() : List.of(value.split(", "));
		}

		return this.cachedEntries;
	}

	/** True when the list holds the given full registry identifier. */
	public boolean contains(String itemId) {
		return this.getEntries().contains(itemId);
	}

	@Override
	public void adjust(int direction, boolean fast) {
		// The list is typed in the settings card, not stepped with clicks.
	}

	@Override
	public String displayValue() {
		List<String> entries = this.getEntries();

		if (entries.isEmpty()) {
			return "None";
		}

		return entries.size() + (entries.size() == 1 ? " item" : " items");
	}

	@Override
	public JsonElement toJson() {
		return new JsonPrimitive(this.get());
	}

	@Override
	public void fromJson(JsonElement json) {
		if (json == null || !json.isJsonPrimitive() || !json.getAsJsonPrimitive().isString()) {
			throw new IllegalArgumentException("Expected a list of item IDs as text");
		}

		this.setSilently(normalize(json.getAsString()));
	}

	@Override
	protected String sanitize(String newValue) {
		return normalize(newValue == null ? "" : newValue);
	}

	/**
	 * Cleans the typed text into the stored form: comma separated full item
	 * identifiers with the {@code minecraft} namespace.
	 */
	static String normalize(String text) {
		Set<String> ids = new LinkedHashSet<>();
		int length = 0;

		for (String token : text.split(",")) {
			String id = token.trim().toLowerCase(Locale.ROOT);

			if (id.isEmpty()) {
				continue;
			}

			if (!id.contains(":")) {
				id = "minecraft:" + id;
			}

			if (!id.matches(ID_PATTERN)) {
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
