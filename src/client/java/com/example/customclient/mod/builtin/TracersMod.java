package com.example.customclient.mod.builtin;

import java.util.List;

import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.FriendHandling;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.render.TracersRenderer;
import com.example.customclient.setting.BooleanSetting;
import com.example.customclient.setting.ColorSetting;
import com.example.customclient.setting.ModeSetting;
import com.example.customclient.setting.ModuleEnabledSetting;
import com.example.customclient.setting.NumberSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;

/**
 * Render mod: Tracers. Draws lines from a point of the screen to selected
 * entities: other players, hostile and passive mobs, villagers and similar
 * NPCs and dropped items. With All Entities ON every supported entity gets a
 * tracer, projectiles included. This mod holds the settings and decides which
 * entity gets which color; {@link TracersRenderer} draws the lines.
 *
 * <p>The lines are drawn in the HUD layer above the world, so they stay
 * visible through walls while Through Walls is ON. With Through Walls OFF a
 * block sight test hides targets that blocks cover. Entities outside the field
 * of view keep their tracer: the line ends on the screen edge in the direction
 * of the target. Targets at or behind the camera point to the screen edge on
 * their side of the view, seen from the screen center. The lines use the same
 * camera projection as the Entity ESP module and change no OpenGL state.
 *
 * <p>Friend handling: Friend Mode and Teammate Mode (Off, Mark, Recolor, Hide)
 * use the existing friend list ({@link com.example.customclient.combat.Friends})
 * and scoreboard teammates ({@code isAlliedTo}); see {@link FriendHandling}.
 * Mark adds a [Friend] or [Teammate] tag at the line end, Recolor draws the
 * line in Friend Color or Teammate Color, and Hide skips the entity. A friend
 * who is also a teammate counts as a friend.
 *
 * <p>Tracers is a client-side visual only. It does not change what the game or
 * a server sends, and some multiplayer servers do not allow client-side
 * tracers in their rules; use it only where it is permitted.
 */
public final class TracersMod extends ClientMod {
	public static final String ID = "tracers";

	public static final String ORIGIN_SCREEN_CENTER = "Screen Center";
	public static final String ORIGIN_CROSSHAIR = "Crosshair";
	public static final String ORIGIN_BOTTOM_CENTER = "Bottom Center";
	public static final String ORIGIN_PLAYER_POSITION = "Player Position";

	private static final String GROUP_GENERAL = "General";
	private static final String GROUP_TARGETS = "Targets";
	private static final String GROUP_VISUAL = "Visual";
	private static final String GROUP_FRIENDS = "Friend Handling";

	/** Built-in color per entity type while Dynamic Colors is ON. */
	public static final int COLOR_PLAYER = 0xFF38BDF8;
	public static final int COLOR_HOSTILE = 0xFFF87171;
	public static final int COLOR_PASSIVE = 0xFF4ADE80;
	public static final int COLOR_VILLAGER = 0xFFFBBF24;
	public static final int COLOR_ITEM = 0xFFFDE047;
	public static final int COLOR_PROJECTILE = 0xFFC084FC;
	public static final int COLOR_OTHER = 0xFFFFFFFF;

	private final ModuleEnabledSetting enabled = this.add(new ModuleEnabledSetting(
			"enabled", "Enable Tracers",
			"ON: Tracers draws lines to the selected entities. OFF: nothing is drawn.",
			this::isEnabled, this::setEnabled), GROUP_GENERAL);

	// ----- General settings. -----

	private final NumberSetting renderDistance = this.add(new NumberSetting(
			"render_distance", "Render Distance",
			"Maximum distance between the camera and an entity for Tracers to draw it. Entities farther away "
					+ "are skipped.",
			8.0, 256.0, 4.0, 64.0, "m"), GROUP_GENERAL);

	private final BooleanSetting throughWalls = this.add(new BooleanSetting(
			"through_walls", "Through Walls",
			"ON: tracers stay visible when an entity is behind blocks. OFF: tracers are hidden when blocks hide "
					+ "the entity.",
			true), GROUP_GENERAL);

	private final BooleanSetting showDistance = this.add(new BooleanSetting(
			"show_distance", "Show Distance",
			"ON: show the distance from the camera to each target next to the end of its tracer.",
			true), GROUP_GENERAL);

	private final BooleanSetting fadeDistance = this.add(new BooleanSetting(
			"fade_distance", "Fade Distance",
			"ON: tracer opacity falls as the distance grows: full at the camera, 15% at the render distance. "
					+ "OFF: every tracer is opaque.",
			false), GROUP_GENERAL);

	// ----- Target filters. -----

	private final BooleanSetting players = this.add(new BooleanSetting(
			"players", "Players",
			"ON: tracers to other players. The local player is never shown.",
			true), GROUP_TARGETS);

	private final BooleanSetting hostile = this.add(new BooleanSetting(
			"hostile", "Hostile Mobs",
			"ON: tracers to hostile mobs such as zombies, skeletons, creepers and slimes.",
			true), GROUP_TARGETS);

	private final BooleanSetting passive = this.add(new BooleanSetting(
			"passive", "Passive Mobs",
			"ON: tracers to passive mobs and other living entities such as animals, bats and armor stands.",
			true), GROUP_TARGETS);

	private final BooleanSetting villagers = this.add(new BooleanSetting(
			"villagers", "Villagers",
			"ON: tracers to villagers and similar NPC entities such as wandering traders.",
			true), GROUP_TARGETS);

	private final BooleanSetting items = this.add(new BooleanSetting(
			"items", "Items",
			"ON: tracers to dropped items on the ground.",
			true), GROUP_TARGETS);

	private final BooleanSetting allEntities = this.add(new BooleanSetting(
			"all_entities", "All Entities",
			"ON: tracers to every supported entity type, whatever the switches above say. Also covers "
					+ "projectiles and other entities such as boats and minecarts.",
			false), GROUP_TARGETS);

	// ----- Visual settings. -----

	private final ModeSetting origin = this.add(new ModeSetting(
			"origin", "Tracer Origin",
			"Where the lines start. Screen Center: the center of the screen. Crosshair: the crosshair position, "
					+ "the same point. Bottom Center: the bottom edge in the middle. Player Position: your own "
					+ "body projected on the screen (in first person near the bottom edge, the bottom edge in the "
					+ "middle while you look ahead; in third person your visible character).",
			List.of(ORIGIN_SCREEN_CENTER, ORIGIN_CROSSHAIR, ORIGIN_BOTTOM_CENTER, ORIGIN_PLAYER_POSITION),
			ORIGIN_CROSSHAIR), GROUP_VISUAL);

	private final ColorSetting tracerColor = this.add(new ColorSetting(
			"tracer_color", "Tracer Color",
			"Color of every tracer while Dynamic Colors is OFF.",
			COLOR_OTHER), GROUP_VISUAL);

	private final BooleanSetting dynamicColors = this.add(new BooleanSetting(
			"dynamic_colors", "Dynamic Colors",
			"ON: tracers use a color per entity type (player, hostile, passive, villager, item, projectile). "
					+ "OFF: every tracer uses the Tracer Color.",
			true), GROUP_VISUAL);

	private final NumberSetting lineThickness = this.add(new NumberSetting(
			"line_thickness", "Line Thickness",
			"Line width in pixels of every tracer.",
			1.0, 8.0, 0.5, 1.5, " px"), GROUP_VISUAL);

	// ----- Friend and teammate handling. -----

	private final ModeSetting friendMode = this.add(new ModeSetting(
			"friend_mode", "Friend Mode",
			"How Tracers treats players on your friend list (/customclient friends). Off: normal. Mark: add "
					+ "a [Friend] tag at the end of the tracer. Recolor: draw friends in the Friend Color. Hide: "
					+ "do not draw friends.",
			FriendHandling.MODES, FriendHandling.MODE_OFF), GROUP_FRIENDS);

	private final ModeSetting teammateMode = this.add(new ModeSetting(
			"teammate_mode", "Teammate Mode",
			"How Tracers treats teammates: players and mobs on your scoreboard team. Off: normal. Mark: add a "
					+ "[Teammate] tag at the end of the tracer. Recolor: draw teammates in the Teammate Color. Hide: "
					+ "do not draw teammates. A friend who is also a teammate counts as a friend.",
			FriendHandling.MODES, FriendHandling.MODE_OFF), GROUP_FRIENDS);

	private final ColorSetting friendColor = this.add(new ColorSetting(
			"friend_color", "Friend Color",
			"Color of friends while Friend Mode is Recolor. Overrides the other color settings.",
			FriendHandling.DEFAULT_FRIEND_COLOR), GROUP_FRIENDS);

	private final ColorSetting teammateColor = this.add(new ColorSetting(
			"teammate_color", "Teammate Color",
			"Color of teammates while Teammate Mode is Recolor. Overrides the other color settings.",
			FriendHandling.DEFAULT_TEAMMATE_COLOR), GROUP_FRIENDS);

	public TracersMod() {
		super(ID, "Tracers",
				"Draws lines from the screen to selected entities, also through walls.",
				ModCategory.RENDER);
	}

	@Override
	public void onHudRender(GuiGraphics graphics, Minecraft client) {
		TracersRenderer.renderHud(graphics, client, this);
	}

	/** The entity type groups that the Tracers switches and colors use. */
	private enum EntityKind {
		PLAYER, VILLAGER, HOSTILE, ITEM, PROJECTILE, PASSIVE, OTHER
	}

	/** The single place that sorts an entity into its Tracers type group. */
	private static EntityKind kindOf(Entity entity) {
		if (entity instanceof Player) {
			return EntityKind.PLAYER;
		}

		if (entity instanceof AbstractVillager) {
			return EntityKind.VILLAGER;
		}

		if (entity instanceof Enemy) {
			return EntityKind.HOSTILE;
		}

		if (entity instanceof ItemEntity) {
			return EntityKind.ITEM;
		}

		if (entity instanceof Projectile) {
			return EntityKind.PROJECTILE;
		}

		if (entity instanceof LivingEntity) {
			return EntityKind.PASSIVE;
		}

		return EntityKind.OTHER;
	}

	/**
	 * Tells whether an entity gets a tracer. The local player and the camera
	 * entity are never targets; All Entities ON selects every remaining entity,
	 * else the switches of the entity types decide. Projectiles have no switch
	 * of their own: they get a tracer in All Entities only.
	 */
	public boolean isTarget(Entity entity, Entity localPlayer, Entity cameraEntity) {
		if (entity == null || entity == localPlayer || entity == cameraEntity) {
			return false;
		}

		if (entity.isRemoved() || !entity.isAlive()) {
			return false;
		}

		FriendHandling.Relation relation = FriendHandling.relationOf(entity, localPlayer);

		if (FriendHandling.isHide(this.friendMode.get(), this.teammateMode.get(), relation)) {
			return false;
		}

		if (this.allEntities.get()) {
			return true;
		}

		return switch (kindOf(entity)) {
			case PLAYER -> this.players.get();
			case VILLAGER -> this.villagers.get();
			case HOSTILE -> this.hostile.get();
			case ITEM -> this.items.get();
			case PASSIVE -> this.passive.get();
			case PROJECTILE, OTHER -> false;
		};
	}

	/**
	 * The opaque ARGB color of a tracer for the entity. With Dynamic Colors OFF
	 * every entity uses the Tracer Color. With Friend Mode or Teammate Mode on
	 * Recolor, the Friend Color or Teammate Color overrides the other color
	 * settings.
	 */
	public int colorFor(Entity entity, Entity localPlayer) {
		int recolor = FriendHandling.colorFor(FriendHandling.relationOf(entity, localPlayer), this.friendMode.get(),
				this.teammateMode.get(), this.friendColor.getArgb(), this.teammateColor.getArgb());

		if (recolor != FriendHandling.NO_RECOLOR) {
			return recolor;
		}

		if (!this.dynamicColors.get()) {
			return this.tracerColor.getArgb();
		}

		return switch (kindOf(entity)) {
			case PLAYER -> COLOR_PLAYER;
			case VILLAGER -> COLOR_VILLAGER;
			case HOSTILE -> COLOR_HOSTILE;
			case ITEM -> COLOR_ITEM;
			case PROJECTILE -> COLOR_PROJECTILE;
			case PASSIVE -> COLOR_PASSIVE;
			case OTHER -> this.tracerColor.getArgb();
		};
	}

	/** The Friend or Teammate tag text for Mark mode, else null. */
	public String tagFor(Entity entity, Entity localPlayer) {
		return FriendHandling.tagFor(FriendHandling.relationOf(entity, localPlayer), this.friendMode.get(),
				this.teammateMode.get());
	}

	// ----- Values for the renderer. -----

	public String origin() {
		return this.origin.get();
	}

	public double renderDistance() {
		return this.renderDistance.get();
	}

	public boolean throughWalls() {
		return this.throughWalls.get();
	}

	public boolean showDistance() {
		return this.showDistance.get();
	}

	public boolean fadeDistance() {
		return this.fadeDistance.get();
	}

	public double lineThickness() {
		return this.lineThickness.get();
	}
}
