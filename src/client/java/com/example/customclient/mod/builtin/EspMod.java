package com.example.customclient.mod.builtin;

import java.util.List;

import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.FriendHandling;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.render.EspRenderer;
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
 * Render mod: Entity ESP. Draws indicators around selected entities: other
 * players, hostile and passive mobs, villagers and similar NPCs, dropped items
 * and projectiles. This mod holds the settings and decides which entity gets
 * which color; {@link EspRenderer} draws the indicators.
 *
 * <p>Modes:
 * <ul>
 * <li><b>2D Box</b>: a screen-aligned rectangle around the projected entity
 * bounding box, with a fill and a border.</li>
 * <li><b>3D Box</b>: a wireframe box around the entity bounding box in the
 * world, with an optional translucent fill.</li>
 * <li><b>Outline</b>: the outline of the projected entity bounding box
 * silhouette, with a fill.</li>
 * <li><b>Corner Box</b>: only the eight corners of the 3D bounding box.</li>
 * <li><b>Tracers</b>: lines from the bottom center of the screen to the
 * entity.</li>
 * <li><b>Glow</b>: the vanilla entity glow outline (glow shader) in the ESP
 * color. Vanilla glow always shows through blocks.</li>
 * </ul>
 *
 * <p>2D Box, Outline, Tracers and labels are drawn in the HUD layer above the
 * world. 3D Box and Corner Box go through the vanilla gizmo pipeline of
 * {@code LevelRenderer} (see {@code LevelRendererEspMixin}); with Through
 * Walls ON they are added to the always-on-top pass, which clears the depth
 * buffer before drawing them. With Through Walls OFF they use the depth tested
 * pass, and the HUD parts skip entities whose bounding box is fully hidden by
 * blocks. Glow uses the vanilla entity outline pass; see
 * {@code EntityGlowMixin} and {@code MinecraftGlowMixin}.
 *
 * <p>Colors: with Distance-Based Colors ON the color is a green to red
 * gradient over the render distance. Otherwise Dynamic Colors OFF uses ESP
 * Color for every entity; Dynamic Colors ON uses one color per entity type,
 * either the pickers below (Custom Colors ON) or the built-in colors (Custom
 * Colors OFF).
 *
 * <p>Friend handling: Friend Mode and Teammate Mode (Off, Mark, Recolor, Hide)
 * use the existing friend list ({@link com.example.customclient.combat.Friends})
 * and scoreboard teammates ({@code isAlliedTo}); see {@link FriendHandling}.
 * Mark adds a [Friend] or [Teammate] tag to the label, Recolor draws the entity
 * in Friend Color or Teammate Color and overrides Distance-Based Colors and
 * Dynamic Colors, and Hide skips the entity. A friend who is also a teammate
 * counts as a friend.
 *
 * <p>ESP is a client-side visual only. It does not change what the game or a
 * server sends, and some multiplayer servers do not allow client-side ESP in
 * their rules; use it only where it is permitted.
 */
public final class EspMod extends ClientMod {
	public static final String ID = "esp";

	public static final String MODE_2D = "2D Box";
	public static final String MODE_3D = "3D Box";
	public static final String MODE_OUTLINE = "Outline";
	public static final String MODE_CORNER = "Corner Box";
	public static final String MODE_TRACERS = "Tracers";
	public static final String MODE_GLOW = "Glow";

	private static final String GROUP_GENERAL = "General";
	private static final String GROUP_ENTITIES = "Entities";
	private static final String GROUP_VISUAL = "Visual";
	private static final String GROUP_COLORS = "Color Options";
	private static final String GROUP_FRIENDS = "Friend Handling";

	/** Built-in color per entity type: default of the picker, and the automatic color. */
	public static final int AUTO_PLAYER = 0xFF38BDF8;
	public static final int AUTO_HOSTILE = 0xFFF87171;
	public static final int AUTO_PASSIVE = 0xFF4ADE80;
	public static final int AUTO_VILLAGER = 0xFFFBBF24;
	public static final int AUTO_ITEM = 0xFFFDE047;
	public static final int AUTO_PROJECTILE = 0xFFC084FC;
	public static final int AUTO_OTHER = 0xFFFFFFFF;

	/** Gradient colors of Distance-Based Colors: near the camera and at the render distance. */
	private static final int DISTANCE_NEAR = 0xFF4ADE80;
	private static final int DISTANCE_FAR = 0xFFF87171;

	/** The registered instance; the render code and the mixins read the settings from it. */
	private static EspMod instance;

	private final ModuleEnabledSetting enabled = this.add(new ModuleEnabledSetting(
			"enabled", "Enable ESP",
			"ON: ESP draws indicators around the selected entities. OFF: nothing is drawn.",
			this::isEnabled, this::setEnabled), GROUP_GENERAL);

	// ----- General settings. -----

	private final NumberSetting renderDistance = this.add(new NumberSetting(
			"render_distance", "Render Distance",
			"Maximum distance between the camera and an entity for ESP to draw it. Entities farther away "
					+ "are skipped.",
			8.0, 256.0, 4.0, 64.0, "m"), GROUP_GENERAL);

	private final BooleanSetting throughWalls = this.add(new BooleanSetting(
			"through_walls", "Through Walls",
			"ON: ESP stays visible when an entity is behind blocks. OFF: ESP is hidden when blocks hide "
					+ "the entity (Glow mode always shows through walls).",
			true), GROUP_GENERAL);

	private final BooleanSetting showDistance = this.add(new BooleanSetting(
			"show_distance", "Show Distance",
			"ON: show the distance from the camera to each entity in its label.",
			true), GROUP_GENERAL);

	private final BooleanSetting showName = this.add(new BooleanSetting(
			"show_name", "Show Name",
			"ON: show the entity name in its label.",
			true), GROUP_GENERAL);

	private final BooleanSetting showHealth = this.add(new BooleanSetting(
			"show_health", "Show Health",
			"ON: show current and maximum health of living entities in their label.",
			true), GROUP_GENERAL);

	private final BooleanSetting showArmor = this.add(new BooleanSetting(
			"show_armor", "Show Armor",
			"ON: show the armor points and the equipped armor icons of living entities.",
			false), GROUP_GENERAL);

	private final BooleanSetting showItems = this.add(new BooleanSetting(
			"show_items", "Show Items",
			"ON: show the held and off-hand item icons of living entities, and the item icon of dropped "
					+ "items.",
			false), GROUP_GENERAL);

	// ----- Entity types. -----

	private final BooleanSetting players = this.add(new BooleanSetting(
			"players", "Players",
			"ON: ESP for other players. The local player is never shown.",
			true), GROUP_ENTITIES);

	private final BooleanSetting hostile = this.add(new BooleanSetting(
			"hostile", "Hostile Mobs",
			"ON: ESP for hostile mobs such as zombies, skeletons, creepers and slimes.",
			true), GROUP_ENTITIES);

	private final BooleanSetting passive = this.add(new BooleanSetting(
			"passive", "Passive Mobs",
			"ON: ESP for passive mobs and other living entities such as animals, bats and armor stands.",
			true), GROUP_ENTITIES);

	private final BooleanSetting villagers = this.add(new BooleanSetting(
			"villagers", "Villagers",
			"ON: ESP for villagers and similar NPC entities such as wandering traders.",
			true), GROUP_ENTITIES);

	private final BooleanSetting items = this.add(new BooleanSetting(
			"items", "Items",
			"ON: ESP for dropped items on the ground.",
			true), GROUP_ENTITIES);

	private final BooleanSetting projectiles = this.add(new BooleanSetting(
			"projectiles", "Projectiles",
			"ON: ESP for arrows, tridents and other projectiles.",
			true), GROUP_ENTITIES);

	private final BooleanSetting allEntities = this.add(new BooleanSetting(
			"all_entities", "All Entities",
			"ON: ESP for every supported entity type, whatever the switches above say. Also covers "
					+ "other entities such as boats and minecarts.",
			false), GROUP_ENTITIES);

	// ----- Visual settings. -----

	private final ModeSetting mode = this.add(new ModeSetting(
			"mode", "Mode",
			"2D Box: screen-aligned rectangle around the entity. 3D Box: wireframe box in the world. "
					+ "Outline: outline of the entity silhouette. Corner Box: only the corners of the 3D box. "
					+ "Tracers: lines from the bottom center of the screen to entities. Glow: vanilla entity glow outline.",
			List.of(MODE_2D, MODE_3D, MODE_OUTLINE, MODE_CORNER, MODE_TRACERS, MODE_GLOW), MODE_2D),
			GROUP_VISUAL);

	private final ColorSetting espColor = this.add(new ColorSetting(
			"esp_color", "ESP Color",
			"Primary ESP color. Used for every entity while Dynamic Colors is OFF, and for entities "
					+ "without their own color.",
			AUTO_OTHER), GROUP_VISUAL);

	private final ColorSetting playerColor = this.add(new ColorSetting(
			"player_color", "Player Color",
			"Player color, used while Dynamic Colors and Custom Colors are ON.",
			AUTO_PLAYER), GROUP_VISUAL);

	private final ColorSetting hostileColor = this.add(new ColorSetting(
			"hostile_color", "Hostile Color",
			"Hostile mob color, used while Dynamic Colors and Custom Colors are ON.",
			AUTO_HOSTILE), GROUP_VISUAL);

	private final ColorSetting passiveColor = this.add(new ColorSetting(
			"passive_color", "Passive Color",
			"Passive mob color, used while Dynamic Colors and Custom Colors are ON.",
			AUTO_PASSIVE), GROUP_VISUAL);

	private final ColorSetting villagerColor = this.add(new ColorSetting(
			"villager_color", "Villager Color",
			"Villager color, used while Dynamic Colors and Custom Colors are ON.",
			AUTO_VILLAGER), GROUP_VISUAL);

	private final ColorSetting itemColor = this.add(new ColorSetting(
			"item_color", "Item Color",
			"Dropped item color, used while Dynamic Colors and Custom Colors are ON.",
			AUTO_ITEM), GROUP_VISUAL);

	private final ColorSetting projectileColor = this.add(new ColorSetting(
			"projectile_color", "Projectile Color",
			"Projectile color, used while Dynamic Colors and Custom Colors are ON.",
			AUTO_PROJECTILE), GROUP_VISUAL);

	private final NumberSetting outlineThickness = this.add(new NumberSetting(
			"outline_thickness", "Outline Thickness",
			"Line width in pixels of 2D boxes, 3D boxes, corner boxes and silhouette outlines.",
			1.0, 8.0, 0.5, 2.0, " px"), GROUP_VISUAL);

	private final NumberSetting boxOpacity = this.add(new NumberSetting(
			"box_opacity", "Box Opacity",
			"Fill opacity of the box interior. 0% draws no fill; only the outline shows.",
			0.0, 100.0, 5.0, 15.0, "%"), GROUP_VISUAL);

	private final NumberSetting backgroundOpacity = this.add(new NumberSetting(
			"background_opacity", "Background Opacity",
			"Opacity of the dark background behind labels. 0% draws no background.",
			0.0, 100.0, 5.0, 50.0, "%"), GROUP_VISUAL);

	private final NumberSetting tracerThickness = this.add(new NumberSetting(
			"tracer_thickness", "Tracer Thickness",
			"Line width in pixels of tracers.",
			1.0, 8.0, 0.5, 1.5, " px"), GROUP_VISUAL);

	// ----- Color options. -----

	private final BooleanSetting dynamicColors = this.add(new BooleanSetting(
			"dynamic_colors", "Dynamic Colors",
			"ON: colors follow the entity type (player, hostile, passive, villager, item, projectile). "
					+ "OFF: every entity uses the ESP Color.",
			true), GROUP_COLORS);

	private final BooleanSetting distanceColors = this.add(new BooleanSetting(
			"distance_colors", "Distance-Based Colors",
			"ON: the color changes with distance (green near the camera, red at the render distance) and "
					+ "overrides the other color settings.",
			false), GROUP_COLORS);

	private final BooleanSetting customColors = this.add(new BooleanSetting(
			"custom_colors", "Custom Colors",
			"ON: the individual entity colors above are used while Dynamic Colors is ON. OFF: built-in "
					+ "colors per entity type are used.",
			true), GROUP_COLORS);

	// ----- Friend and teammate handling. -----

	private final ModeSetting friendMode = this.add(new ModeSetting(
			"friend_mode", "Friend Mode",
			"How ESP treats players on your friend list (/customclient friends). Off: normal. Mark: add a "
					+ "[Friend] tag in the label. Recolor: draw friends in the Friend Color. Hide: do not draw "
					+ "friends.",
			FriendHandling.MODES, FriendHandling.MODE_OFF), GROUP_FRIENDS);

	private final ModeSetting teammateMode = this.add(new ModeSetting(
			"teammate_mode", "Teammate Mode",
			"How ESP treats teammates: players and mobs on your scoreboard team. Off: normal. Mark: add a "
					+ "[Teammate] tag in the label. Recolor: draw teammates in the Teammate Color. Hide: do not draw "
					+ "teammates. A friend who is also a teammate counts as a friend.",
			FriendHandling.MODES, FriendHandling.MODE_OFF), GROUP_FRIENDS);

	private final ColorSetting friendColor = this.add(new ColorSetting(
			"friend_color", "Friend Color",
			"Color of friends while Friend Mode is Recolor. Overrides the other color settings.",
			FriendHandling.DEFAULT_FRIEND_COLOR), GROUP_FRIENDS);

	private final ColorSetting teammateColor = this.add(new ColorSetting(
			"teammate_color", "Teammate Color",
			"Color of teammates while Teammate Mode is Recolor. Overrides the other color settings.",
			FriendHandling.DEFAULT_TEAMMATE_COLOR), GROUP_FRIENDS);

	public EspMod() {
		super(ID, "Entity ESP",
				"Draws colored boxes, outlines, tracers or glow around selected entities, also through walls.",
				ModCategory.RENDER);
		instance = this;
	}

	/**
	 * The mod when it is on, or null when ESP draws nothing.
	 */
	public static EspMod active() {
		EspMod mod = instance;
		return mod != null && mod.isEnabled() ? mod : null;
	}

	@Override
	public void onHudRender(GuiGraphics graphics, Minecraft client) {
		EspRenderer.renderHud(graphics, client, this);
	}

	/** The entity type groups that the ESP switches and colors use. */
	private enum EntityKind {
		PLAYER, VILLAGER, HOSTILE, ITEM, PROJECTILE, PASSIVE, OTHER
	}

	/** The single place that sorts an entity into its ESP type group. */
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
	 * Tells whether an entity gets ESP. The local player and the camera entity
	 * are never targets; All Entities ON selects every remaining entity, else the
	 * switches of the entity types decide.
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
			case PROJECTILE -> this.projectiles.get();
			case PASSIVE -> this.passive.get();
			case OTHER -> false;
		};
	}

	/**
	 * The opaque ARGB color of an entity at the given distance. With Friend
	 * Mode or Teammate Mode on Recolor, the Friend Color or Teammate Color
	 * overrides the other color settings.
	 */
	public int colorFor(Entity entity, double distance, Entity localPlayer) {
		int recolor = FriendHandling.colorFor(FriendHandling.relationOf(entity, localPlayer), this.friendMode.get(),
				this.teammateMode.get(), this.friendColor.getArgb(), this.teammateColor.getArgb());

		if (recolor != FriendHandling.NO_RECOLOR) {
			return recolor;
		}

		if (this.distanceColors.get()) {
			double span = Math.max(1.0, this.renderDistance.get());
			double factor = Math.max(0.0, Math.min(1.0, distance / span));
			return lerpColor(DISTANCE_NEAR, DISTANCE_FAR, factor);
		}

		if (!this.dynamicColors.get()) {
			return this.espColor.getArgb();
		}

		boolean custom = this.customColors.get();

		return switch (kindOf(entity)) {
			case PLAYER -> custom ? this.playerColor.getArgb() : AUTO_PLAYER;
			case VILLAGER -> custom ? this.villagerColor.getArgb() : AUTO_VILLAGER;
			case HOSTILE -> custom ? this.hostileColor.getArgb() : AUTO_HOSTILE;
			case ITEM -> custom ? this.itemColor.getArgb() : AUTO_ITEM;
			case PROJECTILE -> custom ? this.projectileColor.getArgb() : AUTO_PROJECTILE;
			case PASSIVE -> custom ? this.passiveColor.getArgb() : AUTO_PASSIVE;
			case OTHER -> this.espColor.getArgb();
		};
	}

	private static int lerpColor(int from, int to, double factor) {
		int r = lerpChannel((from >> 16) & 0xFF, (to >> 16) & 0xFF, factor);
		int g = lerpChannel((from >> 8) & 0xFF, (to >> 8) & 0xFF, factor);
		int b = lerpChannel(from & 0xFF, to & 0xFF, factor);
		return 0xFF000000 | (r << 16) | (g << 8) | b;
	}

	private static int lerpChannel(int from, int to, double factor) {
		return (int) Math.round(from + (to - from) * factor);
	}

	/** The [Friend] or [Teammate] tag text for Mark mode, else null. */
	public String tagFor(Entity entity, Entity localPlayer) {
		return FriendHandling.tagFor(FriendHandling.relationOf(entity, localPlayer), this.friendMode.get(),
				this.teammateMode.get());
	}

	/** True when Mark is selected for friends or teammates. */
	public boolean markEnabled() {
		return FriendHandling.markEnabled(this.friendMode.get(), this.teammateMode.get());
	}

	// ----- Values for the renderer. -----

	public String mode() {
		return this.mode.get();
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

	public boolean showName() {
		return this.showName.get();
	}

	public boolean showHealth() {
		return this.showHealth.get();
	}

	public boolean showArmor() {
		return this.showArmor.get();
	}

	public boolean showItems() {
		return this.showItems.get();
	}

	public double outlineThickness() {
		return this.outlineThickness.get();
	}

	/** Opacity of box fills, 0.0 to 1.0. */
	public double boxOpacity() {
		return this.boxOpacity.get() / 100.0;
	}

	/** Opacity of label backgrounds, 0.0 to 1.0. */
	public double backgroundOpacity() {
		return this.backgroundOpacity.get() / 100.0;
	}

	public double tracerThickness() {
		return this.tracerThickness.get();
	}
}
