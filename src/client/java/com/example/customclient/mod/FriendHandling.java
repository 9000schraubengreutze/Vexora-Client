package com.example.customclient.mod;

import java.util.List;

import com.example.customclient.combat.Friends;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

/**
 * Shared friend and teammate handling for the Render modules ESP, Tracers,
 * Healthbars, Nametags and Wallhack.
 *
 * <p>Friends come from the existing friend list ({@link Friends}, managed with
 * {@code /customclient friends}). Teammates are entities allied to the local
 * player ({@code localPlayer.isAlliedTo(entity)}), the same test Aimbot uses;
 * this covers players and mobs on the local player's scoreboard team. A friend
 * who is also a teammate counts as a friend.
 *
 * <p>Friend handling changes only entities that the module already selects with
 * its own target filters; it never adds new targets. For example, with ESP
 * Other Players OFF, a friend gets no ESP even with Friend Mode Mark or
 * Recolor. Mark and Recolor are separate choices, so one entity gets either a
 * tag or a new color, not both.
 *
 * <p>Each module has a Friend Mode and a Teammate Mode with the same choices:
 * <ul>
 * <li><b>Off</b>: the entity is drawn like any other target.</li>
 * <li><b>Mark</b>: the module adds a tag with the relation name (Friend or
 * Teammate) to its label or text.</li>
 * <li><b>Recolor</b>: the entity is drawn in the module's Friend Color or
 * Teammate Color instead of its normal color.</li>
 * <li><b>Hide</b>: the module does not draw the entity.</li>
 * </ul>
 */
public final class FriendHandling {
	public static final String MODE_OFF = "Off";
	public static final String MODE_MARK = "Mark";
	public static final String MODE_RECOLOR = "Recolor";
	public static final String MODE_HIDE = "Hide";

	public static final List<String> MODES = List.of(MODE_OFF, MODE_MARK, MODE_RECOLOR, MODE_HIDE);

	/** Returned by {@link #colorFor} when no recolor applies. */
	public static final int NO_RECOLOR = -1;

	/** Default Friend Color: green. */
	public static final int DEFAULT_FRIEND_COLOR = 0xFF4ADE80;
	/** Default Teammate Color: purple. */
	public static final int DEFAULT_TEAMMATE_COLOR = 0xFFC084FC;

	public static final String TAG_FRIEND = "Friend";
	public static final String TAG_TEAMMATE = "Teammate";

	/** Relation of an entity to the local player. */
	public enum Relation {
		NONE, FRIEND, TEAMMATE
	}

	private FriendHandling() {
	}

	/**
	 * Classifies an entity against the local player. Friends win when a
	 * player is both a friend and a teammate.
	 */
	public static Relation relationOf(Entity entity, Entity localPlayer) {
		if (entity == null || localPlayer == null || entity == localPlayer) {
			return Relation.NONE;
		}

		if (entity instanceof Player player && Friends.isFriend(player.getScoreboardName())) {
			return Relation.FRIEND;
		}

		if (localPlayer.isAlliedTo(entity)) {
			return Relation.TEAMMATE;
		}

		return Relation.NONE;
	}

	/** The mode that applies to this relation. */
	public static String modeFor(String friendMode, String teammateMode, Relation relation) {
		return switch (relation) {
			case FRIEND -> friendMode;
			case TEAMMATE -> teammateMode;
			case NONE -> MODE_OFF;
		};
	}

	public static boolean isHide(String friendMode, String teammateMode, Relation relation) {
		return MODE_HIDE.equals(modeFor(friendMode, teammateMode, relation));
	}

	public static boolean isMark(String friendMode, String teammateMode, Relation relation) {
		return MODE_MARK.equals(modeFor(friendMode, teammateMode, relation));
	}

	public static boolean isRecolor(String friendMode, String teammateMode, Relation relation) {
		return MODE_RECOLOR.equals(modeFor(friendMode, teammateMode, relation));
	}

	/** True when Mark is selected for either friends or teammates. */
	public static boolean markEnabled(String friendMode, String teammateMode) {
		return MODE_MARK.equals(friendMode) || MODE_MARK.equals(teammateMode);
	}

	/** Tag text ("Friend" or "Teammate") when the relation is marked, else null. */
	public static String tagFor(Relation relation, String friendMode, String teammateMode) {
		if (!isMark(friendMode, teammateMode, relation)) {
			return null;
		}

		return switch (relation) {
			case FRIEND -> TAG_FRIEND;
			case TEAMMATE -> TAG_TEAMMATE;
			case NONE -> null;
		};
	}

	/** ARGB color when the relation is recolored, else -1. */
	public static int colorFor(Relation relation, String friendMode, String teammateMode, int friendColor,
			int teammateColor) {
		if (!isRecolor(friendMode, teammateMode, relation)) {
			return NO_RECOLOR;
		}

		return relation == Relation.FRIEND ? friendColor : relation == Relation.TEAMMATE ? teammateColor : NO_RECOLOR;
	}
}
