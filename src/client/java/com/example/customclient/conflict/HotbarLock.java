package com.example.customclient.conflict;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Per-tick owner of the selected hotbar slot. A module must claim the lock
 * before it changes the selected slot. The first owner keeps the lock for the
 * tick; another module can take it only with a strictly higher priority. The
 * conflict manager clears the lock at tick end and on a screen, death, world
 * change, disconnect or manual reset.
 */
public final class HotbarLock {
	private static final Logger LOGGER = LoggerFactory.getLogger("customclient-locks");
	/** At most one refused-claim log line per second while debug logging is on. */
	private static final long REFUSED_LOG_INTERVAL_NANOS = 1_000_000_000L;
	private static String owner;
	private static int priority;
	private static int slot = -1;
	private static boolean debugLogging;
	private static long lastRefusedLogNanos;

	private HotbarLock() {
	}

	/**
	 * Turns debug logging of lock ownership changes on or off.
	 */
	public static void setDebugLogging(boolean enabled) {
		debugLogging = enabled;
	}

	/**
	 * Claims the hotbar for this tick.
	 *
	 * @param claimant module owner id
	 * @param priority one of the InventoryManager PRIORITY_* values
	 * @param slot     hotbar index 0 to 8
	 * @return true when the claimant may change the selected slot now
	 */
	public static boolean claim(String claimant, int priority, int slot) {
		if (claimant == null || slot < 0 || slot > 8) {
			return false;
		}

		if (owner == null) {
			owner = claimant;
			HotbarLock.priority = priority;
			HotbarLock.slot = slot;
			log("claimed by " + claimant + " (priority " + priority + ", slot " + slot + ")");
			return true;
		}

		if (owner.equals(claimant)) {
			int newPriority = Math.max(HotbarLock.priority, priority);

			if (newPriority == HotbarLock.priority && slot == HotbarLock.slot) {
				return true;
			}

			int oldPriority = HotbarLock.priority;
			int oldSlot = HotbarLock.slot;
			HotbarLock.priority = newPriority;
			HotbarLock.slot = slot;
			log("updated " + claimant + " (priority " + oldPriority + " -> " + newPriority
					+ ", slot " + oldSlot + " -> " + slot + ")");
			return true;
		}

		if (priority > HotbarLock.priority) {
			String previousOwner = owner;
			int previousPriority = HotbarLock.priority;
			int previousSlot = HotbarLock.slot;
			owner = claimant;
			HotbarLock.priority = priority;
			HotbarLock.slot = slot;
			log("claimed by " + claimant + " (priority " + priority + ", slot " + slot
					+ "); overrode " + previousOwner + " (priority " + previousPriority
					+ ", slot " + previousSlot + ")");
			return true;
		}

		logRefused(claimant, priority, slot);
		return false;
	}

	public static void release(String claimant) {
		if (claimant != null && claimant.equals(owner)) {
			String previousOwner = owner;
			int previousPriority = priority;
			int previousSlot = slot;
			clear();
			log("released by " + previousOwner + " (priority " + previousPriority
					+ ", slot " + previousSlot + ")");
		}
	}

	public static String getOwner() {
		return owner;
	}

	public static int getPriority() {
		return priority;
	}

	public static int getSlot() {
		return slot;
	}

	public static boolean isLocked() {
		return owner != null;
	}

	public static boolean isHeldByOther(String claimant) {
		return owner != null && !owner.equals(claimant);
	}

	public static void endTick() {
		clearWithReason("end of tick");
	}

	public static void reset(String reason) {
		clearWithReason(reason == null ? "reset" : reason);
	}

	private static void clearWithReason(String reason) {
		if (owner == null) {
			return;
		}

		String previousOwner = owner;
		int previousPriority = priority;
		int previousSlot = slot;
		clear();
		log("cleared by " + reason + " (was " + previousOwner + ", priority " + previousPriority
				+ ", slot " + previousSlot + ")");
	}

	private static void clear() {
		owner = null;
		priority = 0;
		slot = -1;
	}

	private static void log(String message) {
		if (debugLogging) {
			LOGGER.info("HotbarLock {}", message);
		}
	}

	private static void logRefused(String claimant, int requestedPriority, int requestedSlot) {
		if (!debugLogging) {
			return;
		}

		long now = System.nanoTime();

		if (lastRefusedLogNanos != 0L && now - lastRefusedLogNanos < REFUSED_LOG_INTERVAL_NANOS) {
			return;
		}

		lastRefusedLogNanos = now;
		LOGGER.info("HotbarLock refused {} (priority {}, slot {}); held by {} (priority {}, slot {})",
				claimant, requestedPriority, requestedSlot, owner, HotbarLock.priority, HotbarLock.slot);
	}
}
