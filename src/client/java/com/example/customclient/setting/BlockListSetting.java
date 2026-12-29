package com.example.customclient.setting;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;

/**
 * A list of block registry identifiers, stored as comma separated text.
 *
 * <p>Entries are full block ids such as {@code minecraft:ancient_debris}. An
 * entry without a namespace gets {@code minecraft:}, letters are lowered,
 * doubles are removed and entries with characters outside the identifier rules
 * are dropped. The XRay block selection list adds and removes entries of this
 * list from its custom block section; the settings card shows the summary and
 * opens that section with a left click.
 */
public final class BlockListSetting extends Setting<String> {
	/** Maximum length of the stored text. */
	public static final int MAX_LENGTH = 400;
	/** Maximum number of blocks in the list. */
	public static final int MAX_ITEMS = 48;
	private static final String ID_PATTERN = "[a-z0-9_.-]+:[a-z0-9_./-]+";

	private String cachedValue;
	private List<String> cachedEntries = List.of();

	public BlockListSetting(String id, String name, String description, String defaultValue) {
		super(id, name, description, defaultValue);
		this.setSilently(normalize(defaultValue));
	}

	/** The registry identifiers of the list in order. */
	public List<String> getEntries() {
		String value = this.get();

		if (!value.equals(this.cachedValue)) {
			this.cachedValue = value;
			this.cachedEntries = value.isEmpty() ? List.of() : List.of(value.split(", "));
		}

		return this.cachedEntries;
	}

	/** True when the list holds the given full registry identifier. */
	public boolean contains(String blockId) {
		return this.getEntries().contains(blockId);
	}

	/**
	 * Adds a block id to the end of the list and saves the config. Returns
	 * false when the list is full or the text would be too long.
	 */
	public boolean addEntry(String blockId) {
		if (this.contains(blockId)) {
			return true;
		}

		if (this.getEntries().size() >= MAX_ITEMS) {
			return false;
		}

		String current = this.get();
		String next = current.isEmpty() ? blockId : current + ", " + blockId;

		if (next.length() > MAX_LENGTH) {
			return false;
		}

		this.set(next);
		return this.contains(blockId);
	}

	/** Removes a block id from the list and saves the config. */
	public boolean removeEntry(String blockId) {
		List<String> entries = this.getEntries();

		if (!entries.contains(blockId)) {
			return false;
		}

		List<String> next = new ArrayList<>(entries);
		next.removeIf(id -> id.equals(blockId));
		this.set(String.join(", ", next));
		return true;
	}

	/**
	 * Cleans a single typed block id into its stored form, or returns null when
	 * the text is not a valid identifier.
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
		// The list is edited in the custom block section of the block selection list.
	}

	@Override
	public String displayValue() {
		int size = this.getEntries().size();

		if (size == 0) {
			return "None";
		}

		return size + (size == 1 ? " block" : " blocks");
	}

	@Override
	public JsonElement toJson() {
		return new JsonPrimitive(this.get());
	}

	@Override
	public void fromJson(JsonElement json) {
		if (json == null || !json.isJsonPrimitive() || !json.getAsJsonPrimitive().isString()) {
			throw new IllegalArgumentException("Expected a list of block IDs as text");
		}

		this.setSilently(normalize(json.getAsString()));
	}

	@Override
	protected String sanitize(String newValue) {
		return normalize(newValue == null ? "" : newValue);
	}

	/** Cleans the text into comma separated full block identifiers. */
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
