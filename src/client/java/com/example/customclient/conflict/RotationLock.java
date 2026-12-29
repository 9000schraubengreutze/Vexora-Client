package com.example.customclient.conflict;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Per-tick owner of the player rotation. A module must claim the lock before it
 * writes yaw or pitch. The first owner keeps the lock for the tick; another
 * module can take it only with a strictly higher priority. The conflict
 * manager clears the lock at tick end and on a screen, death, world change,
 * disconnect or manual reset.
 */
public final class RotationLock {
	private static final Logger LOGGER = LoggerFactory.getLogger("customclient-locks");
	/** At most one refused-claim log line per second while debug logging is on. */
	private static final long REFUSED_LOG_INTERVAL_NANOS = 1_000_000_000L;
	public static final int PRIORITY_AIM = 50;
	/** Aiming downward to throw Experience Bottles for AutoXP (AutoMend). */
	public static final int PRIORITY_AUTO_MEND = 58;
	public static final int PRIORITY_PEARL_CATCH = 60;
	/** Aiming at an End Crystal for AutoCrystal detonation. */
	public static final int PRIORITY_AUTO_CRYSTAL = 62;
	/** Aiming downward to throw Splash Potions for AutoPot / AutoGapple. */
	public static final int PRIORITY_AUTO_POT = 64;
	public static final int PRIORITY_SPEAR_LUNGE = 66;
	public static final int PRIORITY_AUTO_WIND_CHARGE = 68;

	private static String owner;
	private static int priority;
	private static boolean debugLogging;
	private static long lastRefusedLogNanos;

	private RotationLock() {
	}

	/**
	 * Turns debug logging of lock ownership changes on or off.
	 */
	public static void setDebugLogging(boolean enabled) {
		debugLogging = enabled;
	}

	/**
	 * Claims rotation control for this tick.
	 *
	 * @param claimant module owner id
	 * @param priority rotation priority; a higher value may override an owner
	 * @return true when the claimant may change player rotation now
	 */
	public static boolean claim(String claimant, int priority) {
		if (claimant == null) {
			return false;
		}

		if (owner == null) {
			owner = claimant;
			RotationLock.priority = priority;
			log("claimed by " + claimant + " (priority " + priority + ")");
			return true;
		}

		if (owner.equals(claimant)) {
			int newPriority = Math.max(RotationLock.priority, priority);

			if (newPriority == RotationLock.priority) {
				return true;
			}

			int oldPriority = RotationLock.priority;
			RotationLock.priority = newPriority;
			log("updated " + claimant + " (priority " + oldPriority + " -> " + newPriority + ")");
			return true;
		}

		if (priority > RotationLock.priority) {
			String previousOwner = owner;
			int previousPriority = RotationLock.priority;
			owner = claimant;
			RotationLock.priority = priority;
			log("claimed by " + claimant + " (priority " + priority + "); overrode "
					+ previousOwner + " (priority " + previousPriority + ")");
			return true;
		}

		logRefused(claimant, priority);
		return false;
	}

	public static void release(String claimant) {
		if (claimant != null && claimant.equals(owner)) {
			String previousOwner = owner;
			int previousPriority = priority;
			clear();
			log("released by " + previousOwner + " (priority " + previousPriority + ")");
		}
	}

	public static String getOwner() {
		return owner;
	}

	public static int getPriority() {
		return priority;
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
		clear();
		log("cleared by " + reason + " (was " + previousOwner + ", priority " + previousPriority + ")");
	}

	private static void clear() {
		owner = null;
		priority = 0;
	}

	private static void log(String message) {
		if (debugLogging) {
			LOGGER.info("RotationLock {}", message);
		}
	}

	private static void logRefused(String claimant, int requestedPriority) {
		if (!debugLogging) {
			return;
		}

		long now = System.nanoTime();

		if (lastRefusedLogNanos != 0L && now - lastRefusedLogNanos < REFUSED_LOG_INTERVAL_NANOS) {
			return;
		}

		lastRefusedLogNanos = now;
		LOGGER.info("RotationLock refused {} (priority {}); held by {} (priority {})",
				claimant, requestedPriority, owner, RotationLock.priority);
	}
}
