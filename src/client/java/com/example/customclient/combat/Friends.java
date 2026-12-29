package com.example.customclient.combat;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;

/**
 * Client-side friend list used by Aimbot's "Ignore Friends" setting. Names are
 * stored in lower case, so matching ignores case. The list is saved in
 * {@code config/customclient.json}. {@code FriendsCommand} manages it in chat.
 */
public final class Friends {
	private static final Set<String> NAMES = new LinkedHashSet<>();
	private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_]{1,16}");

	private Friends() {
	}

	public static boolean isValidName(String playerName) {
		return normalize(playerName) != null;
	}

	public static boolean isFriend(String playerName) {
		String normalized = normalize(playerName);
		return normalized != null && NAMES.contains(normalized);
	}

	/**
	 * Adds a player name. Returns false for an invalid or duplicate name.
	 */
	public static boolean add(String playerName) {
		String normalized = normalize(playerName);
		return normalized != null && NAMES.add(normalized);
	}

	/**
	 * Removes a player name. Returns false when it is not on the list.
	 */
	public static boolean remove(String playerName) {
		String normalized = normalize(playerName);
		return normalized != null && NAMES.remove(normalized);
	}

	/**
	 * Removes every name. Returns false when the list was already empty.
	 */
	public static boolean clear() {
		if (NAMES.isEmpty()) {
			return false;
		}

		NAMES.clear();
		return true;
	}

	public static List<String> getNames() {
		return List.copyOf(NAMES);
	}

	/**
	 * Replaces the list with the saved JSON array. Bad entries are skipped.
	 */
	public static void load(JsonElement json) {
		NAMES.clear();

		if (json == null || !json.isJsonArray()) {
			return;
		}

		for (JsonElement element : json.getAsJsonArray()) {
			if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
				continue;
			}

			String normalized = normalize(element.getAsString());

			if (normalized != null) {
				NAMES.add(normalized);
			}
		}
	}

	public static JsonArray toJson() {
		JsonArray array = new JsonArray();

		for (String name : NAMES) {
			array.add(name);
		}

		return array;
	}

	private static String normalize(String playerName) {
		if (playerName == null) {
			return null;
		}

		String trimmed = playerName.trim();

		if (!NAME.matcher(trimmed).matches()) {
			return null;
		}

		return trimmed.toLowerCase(Locale.ROOT);
	}
}
