package com.example.customclient.conflict;

/**
 * Shared resource or identical behavior that two modules must not control at
 * the same time. Modules declare the groups they use on {@code ClientMod}.
 * Elytra Macing also maps its orchestration sub-toggles to groups, but only
 * counts a toggle group while that toggle is on.
 */
public enum ConflictGroup {
	MACE_ORCHESTRATION("Mace orchestration"),
	SPEAR_LUNGE("Spear Lunge"),
	STUN_SLAM("Stun Slam"),
	BREACH_SWAP("Breach Swap"),
	MACE_SWAP("Mace Swap"),
	AUTO_WIND_CHARGE("Auto Wind Charge"),
	FALL_HEIGHT_SPOOF("FallHeight Spoof"),
	PEARL_CATCH("Pearl Catch"),
	HOTBAR_CONTROL("Hotbar control"),
	ROTATION_CONTROL("Rotation control"),
	CRYSTAL_AUTOMATION("Crystal automation");

	private final String displayName;

	ConflictGroup(String displayName) {
		this.displayName = displayName;
	}

	public String getDisplayName() {
		return this.displayName;
	}
}
