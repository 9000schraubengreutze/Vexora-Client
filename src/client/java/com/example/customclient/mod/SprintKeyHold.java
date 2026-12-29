package com.example.customclient.mod;

import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import net.minecraft.client.KeyMapping;

/**
 * Shared ownership for the sprint key held by movement modules such as
 * AutoSprint and Bunny Hop. Two modules can hold the key at the same time; the
 * key is only released when the last owner lets go. A key that the player was
 * already holding is never forced or released by this helper.
 */
public final class SprintKeyHold {
	private static final Map<KeyMapping, Set<String>> OWNERS = new IdentityHashMap<>();
	private static final Set<KeyMapping> FORCED = java.util.Collections.newSetFromMap(new IdentityHashMap<>());

	private SprintKeyHold() {
	}

	/** Holds the sprint key for this owner until {@link #release(String, KeyMapping)}. */
	public static void hold(String owner, KeyMapping key) {
		if (owner == null || key == null) {
			return;
		}

		Set<String> owners = OWNERS.computeIfAbsent(key, ignored -> new LinkedHashSet<>());
		owners.add(owner);

		if (!key.isDown()) {
			key.setDown(true);
			FORCED.add(key);
		}
	}

	/** Releases this owner's hold; the key goes up only when nobody holds it and we forced it down. */
	public static void release(String owner, KeyMapping key) {
		if (owner == null || key == null) {
			return;
		}

		Set<String> owners = OWNERS.get(key);

		if (owners == null || !owners.remove(owner)) {
			return;
		}

		if (owners.isEmpty()) {
			OWNERS.remove(key);

			if (FORCED.remove(key)) {
				key.setDown(false);
			}
		}
	}
}
