package com.example.customclient.movement;

import java.util.List;

/**
 * The flight modes of the Fly module, in the order of the Flight Mode setting.
 */
public final class FlightModes {
	public static final String VANILLA = "Vanilla";
	public static final String MOTION = "Motion";
	public static final String CREATIVE = "Creative";

	private static final FlightMode VANILLA_MODE = new VanillaFlight();
	private static final FlightMode MOTION_MODE = new MotionFlight();
	private static final FlightMode CREATIVE_MODE = new CreativeFlight();
	private static final List<FlightMode> MODES = List.of(VANILLA_MODE, MOTION_MODE, CREATIVE_MODE);
	private static final List<String> NAMES = MODES.stream().map(FlightMode::displayName).toList();

	private FlightModes() {
	}

	/**
	 * Display names of all modes, in setting order.
	 */
	public static List<String> names() {
		return NAMES;
	}

	/**
	 * Finds a mode by its display name. Unknown names fall back to Motion, the
	 * mode that needs no flight permission.
	 */
	public static FlightMode byName(String name) {
		for (FlightMode mode : MODES) {
			if (mode.displayName().equals(name)) {
				return mode;
			}
		}

		return MOTION_MODE;
	}
}
