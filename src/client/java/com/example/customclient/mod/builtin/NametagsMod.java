package com.example.customclient.mod.builtin;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.FriendHandling;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.render.NametagsRenderer;
import com.example.customclient.render.OverheadTargets;
import com.example.customclient.setting.BooleanSetting;
import com.example.customclient.setting.ColorSetting;
import com.example.customclient.setting.EntityListSetting;
import com.example.customclient.setting.ModeSetting;
import com.example.customclient.setting.ModuleEnabledSetting;
import com.example.customclient.setting.NumberSetting;
import com.example.customclient.setting.Setting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.entity.player.Player;

/**
 * Render mod: Nametags. Replaces the normal Minecraft overhead names of
 * living entities (other players and mobs) and of custom-named non-living
 * entities (for example a renamed dropped item) with custom labels.
 *
 * <p>The labels are drawn in the HUD layer by {@link NametagsRenderer}. The
 * renderer projects the label anchor above the interpolated entity bounding
 * box with the camera rotation, the field of view and the projection matrix of
 * this frame, so labels follow moving entities and camera rotation. With
 * Through Walls ON labels are always on top of the world; with Through Walls
 * OFF a block ray from the camera to the entity decides whether a label is
 * shown; glass and other non-occluding blocks and open doors do not count as
 * cover. Labels that would cover a placed label or a Healthbars indicator move
 * up, or below it when there is no room above; labels wider than the screen
 * shrink to fit. Nametags and Healthbars share one overhead layout, so
 * Healthbars bars never overlap each other, and labels move apart from bars
 * and each other where there is room.
 *
 * <p>Each label can show the entity name, the distance, the current health,
 * the maximum health, the health percentage, the absorption amount, the armor
 * value, the held item, the enchantments of the held item and the armor
 * pieces, the entity type and, for other players, the connection latency. The
 * health switches follow Healthbars: Show Health shows current health, Show
 * Max Health adds maximum health (current/max with Show Health, or Max Health
 * alone without it), Show Absorption adds a +value part when absorption is
 * above zero, and Show Health Percentage uses current health divided by
 * maximum health. Hide Full Health Labels hides the label of a living entity
 * at full health (valid positive maximum health and current health at or
 * above it); with Show Absorption ON, remaining absorption keeps the label
 * visible. Target Mode limits the drawn targets: All (default) labels every
 * eligible target, Nearest labels only the nearest targets up to Nearest
 * Targets (default 3, 1 to 20) among targets that would draw a label this
 * frame, and Crosshair labels only the eligible target under the center of
 * the screen (the nearest one when several overlap there). Unselected living
 * entities get no custom label and keep their vanilla name tags hidden. The
 * information switches are independent. Visual
 * settings change the text scale, the text color, the background including
 * its opacity, the text shadow, the text outline, through-wall visibility and
 * the maximum distance. Layout settings change the vertical offset, the
 * horizontal alignment, dynamic distance scaling, distance fade and the compact
 * layout. Distance Fade ON (default) keeps full opacity through 75% of Max
 * Distance, then fades labels toward 0% at Max Distance; OFF keeps full
 * opacity until Max Distance, where labels disappear.
 *
 * <p>Entity filters select which living entities get a label: other players,
 * hostile mobs, passive mobs, villagers and a custom list of living entity
 * types. Each switch works on its own and all are ON by default. A living
 * entity whose type is in the Custom Entity List gets a label while Custom
 * Living Entities is ON, also when its normal filter is OFF. Custom-named
 * non-living entities are not affected by the living filters. Living entities
 * that fail the filters get no custom label, and their vanilla name tag stays
 * hidden while Nametags is ON.
 *
 * <p>Friend handling: Friend Mode and Teammate Mode (Off, Mark, Recolor, Hide)
 * use the existing friend list ({@link com.example.customclient.combat.Friends})
 * and scoreboard teammates ({@code isAlliedTo}); see {@link FriendHandling}.
 * Mark adds a [Friend] or [Teammate] tag to the label, Recolor uses Friend
 * Color or Teammate Color for the label text, and Hide removes the label and
 * keeps the vanilla name tag hidden too. A friend who is also a teammate counts
 * as a friend.
 *
 * <p>While Nametags is ON, the vanilla name tags of all living entities other
 * than the local player (including living entities excluded by the Entity
 * Filters) and of custom-named non-living entities are hidden (see
 * {@code EntityRendererNametagsMixin} and {@code AvatarRendererNametagsMixin}),
 * so no name is drawn twice. Filtered-out living entities get no custom label
 * and no vanilla name; a full-health entity hidden by Hide Full Health Labels
 * and a living entity not selected by Target Mode also get neither a custom
 * label nor a vanilla name. When Nametags is OFF the hooks return the vanilla
 * behavior and the renderer draws nothing, so normal name rendering returns at
 * once. Nametags never changes
 * entities or the world; it shares only the overhead layout positions with
 * Healthbars.
 */
public final class NametagsMod extends ClientMod {
	public static final String ID = "nametags";

	public static final String ALIGN_LEFT = "Left";
	public static final String ALIGN_CENTER = "Center";
	public static final String ALIGN_RIGHT = "Right";

	public static final int ALIGNMENT_LEFT = 0;
	public static final int ALIGNMENT_CENTER = 1;
	public static final int ALIGNMENT_RIGHT = 2;

	private static final String GROUP_GENERAL = "General";
	private static final String GROUP_VISUAL = "Visual Settings";
	private static final String GROUP_INFORMATION = "Information Settings";
	private static final String GROUP_LAYOUT = "Layout Settings";
	private static final String GROUP_FILTERS = "Entity Filters";
	private static final String GROUP_FRIENDS = "Friend Handling";

	/** Current rules, read by the renderer and the vanilla name tag hooks. */
	private static volatile Rules rules = Rules.INACTIVE;

	private final ModuleEnabledSetting enabled = this.add(new ModuleEnabledSetting(
			"enabled", "Enable Nametags",
			"ON: Nametags replaces the normal overhead names with custom labels. OFF: normal Minecraft name "
					+ "rendering returns at once.",
			this::isEnabled, this::setEnabled), GROUP_GENERAL);

	private final ModeSetting targetMode = this.add(new ModeSetting(
			"target_mode", "Target Mode",
			"All: show every target. Nearest: show only the nearest targets, up to Nearest Targets. Crosshair: "
					+ "show only the entity under your crosshair.",
			OverheadTargets.MODES, OverheadTargets.MODE_ALL), GROUP_GENERAL);

	private final NumberSetting nearestTargets = this.add(new NumberSetting(
			"nearest_targets", "Nearest Targets",
			"Maximum number of nearest targets to show while Target Mode is Nearest. Only targets that would "
					+ "draw a label this frame count, including custom-named non-living entities.",
			OverheadTargets.MIN_NEAREST, OverheadTargets.MAX_NEAREST, 1.0, OverheadTargets.DEFAULT_NEAREST,
			" targets"), GROUP_GENERAL);

	// ----- Visual settings. -----

	private final NumberSetting textScale = this.add(new NumberSetting(
			"text_scale", "Text Scale",
			"Size of the label text. 1x is the normal text size; this multiplies with Dynamic Scaling.",
			0.5, 2.0, 0.05, 1.0, "x"), GROUP_VISUAL);

	private final ColorSetting textColor = this.add(new ColorSetting(
			"text_color", "Text Color",
			"Color of the label text.",
			0xF3F4F6), GROUP_VISUAL);

	private final BooleanSetting background = this.add(new BooleanSetting(
			"background", "Background",
			"ON: each label gets a dark background box. OFF: text draws without a background.",
			true), GROUP_VISUAL);

	private final NumberSetting backgroundOpacity = this.add(new NumberSetting(
			"background_opacity", "Background Opacity",
			"Opacity of the label background. 0% is fully transparent; 100% is solid.",
			0.0, 100.0, 5.0, 50.0, "%"), GROUP_VISUAL);

	private final BooleanSetting textShadow = this.add(new BooleanSetting(
			"text_shadow", "Text Shadow",
			"ON: label text gets the vanilla text shadow.",
			true), GROUP_VISUAL);

	private final BooleanSetting outline = this.add(new BooleanSetting(
			"outline", "Outline",
			"ON: label text gets a black outline for better readability.",
			true), GROUP_VISUAL);

	private final BooleanSetting throughWalls = this.add(new BooleanSetting(
			"through_walls", "Through Walls",
			"ON: nametags stay visible when blocks hide the entity. OFF: labels show only when the camera has "
					+ "a line of sight to the entity.",
			true), GROUP_VISUAL);

	private final NumberSetting maxDistance = this.add(new NumberSetting(
			"max_distance", "Max Distance",
			"Maximum distance between the camera and an entity for its label to show. Farther entities keep "
					+ "no label.",
			8.0, 256.0, 4.0, 64.0, " m"), GROUP_VISUAL);

	// ----- Information settings. -----

	private final BooleanSetting showName = this.add(new BooleanSetting(
			"show_name", "Show Name",
			"ON: show the entity name.",
			true), GROUP_INFORMATION);

	private final BooleanSetting showDistance = this.add(new BooleanSetting(
			"show_distance", "Show Distance",
			"ON: show the distance from the camera to the entity.",
			true), GROUP_INFORMATION);

	private final BooleanSetting showHealth = this.add(new BooleanSetting(
			"show_health", "Show Health",
			"ON: show the current health of living entities.",
			true), GROUP_INFORMATION);

	private final BooleanSetting showMaxHealth = this.add(new BooleanSetting(
			"show_max_health", "Show Max Health",
			"ON: show the maximum health. With Show Health ON it shows current/max, for example Health 6/10; "
					+ "with Show Health OFF it shows Max Health alone.",
			true), GROUP_INFORMATION);

	private final BooleanSetting showHealthPercentage = this.add(new BooleanSetting(
			"show_health_percentage", "Show Health Percentage",
			"ON: show the current health as a percentage of the maximum health.",
			false), GROUP_INFORMATION);

	private final BooleanSetting showAbsorption = this.add(new BooleanSetting(
			"show_absorption", "Show Absorption",
			"ON: show absorption above 0 as a +value part in the label, for example +4. With Hide Full Health "
					+ "Labels ON, remaining absorption keeps a full-health label visible. OFF: absorption is ignored.",
			true), GROUP_INFORMATION);

	private final BooleanSetting hideFullHealth = this.add(new BooleanSetting(
			"hide_full_health", "Hide Full Health Labels",
			"ON: a living entity at full health gets no label. With Show Absorption ON, remaining absorption "
					+ "keeps the label visible. OFF: labels show at every health value.",
			false), GROUP_INFORMATION);

	private final BooleanSetting showArmor = this.add(new BooleanSetting(
			"show_armor", "Show Armor",
			"ON: show the armor value of entities that have armor.",
			true), GROUP_INFORMATION);

	private final BooleanSetting showHeldItem = this.add(new BooleanSetting(
			"show_held_item", "Show Held Item",
			"ON: show the name of the item in the main hand.",
			true), GROUP_INFORMATION);

	private final BooleanSetting showEnchantments = this.add(new BooleanSetting(
			"show_enchantments", "Show Enchantments",
			"ON: show the enchantments of the held item and the armor pieces.",
			false), GROUP_INFORMATION);

	private final BooleanSetting showEntityType = this.add(new BooleanSetting(
			"show_entity_type", "Show Entity Type",
			"ON: show the entity type, for example Zombie or Player.",
			false), GROUP_INFORMATION);

	private final BooleanSetting showPing = this.add(new BooleanSetting(
			"show_ping", "Show Ping",
			"ON: show the connection latency of other players, when the server provides it.",
			true), GROUP_INFORMATION);

	// ----- Layout settings. -----

	private final NumberSetting verticalOffset = this.add(new NumberSetting(
			"vertical_offset", "Vertical Offset",
			"Height of the label anchor above the entity bounding box. Negative values move the label down.",
			-0.5, 2.0, 0.05, 0.35, " m"), GROUP_LAYOUT);

	private final ModeSetting horizontalAlignment = this.add(new ModeSetting(
			"horizontal_alignment", "Horizontal Alignment",
			"How the label sits relative to the entity: Left, Center or Right. The text lines align the same "
					+ "way inside the label.",
			List.of(ALIGN_LEFT, ALIGN_CENTER, ALIGN_RIGHT), ALIGN_CENTER), GROUP_LAYOUT);

	private final BooleanSetting dynamicScaling = this.add(new BooleanSetting(
			"dynamic_scaling", "Dynamic Scaling",
			"ON: labels get smaller with distance and a little larger up close, so text stays readable. OFF: "
					+ "labels keep the Text Scale at every distance.",
			true), GROUP_LAYOUT);

	private final BooleanSetting distanceFade = this.add(new BooleanSetting(
			"distance_fade", "Distance Fade",
			"ON: labels fade out near Max Distance: full opacity through 75% of Max Distance, then fade to "
					+ "0% at Max Distance. OFF: full opacity until Max Distance, where labels disappear.",
			true), GROUP_LAYOUT);

	private final BooleanSetting compactMode = this.add(new BooleanSetting(
			"compact_mode", "Compact Mode",
			"ON: joins all information on one line with short padding and shorter values. OFF: uses separate "
					+ "lines for name, information and enchantments.",
			false), GROUP_LAYOUT);

	// ----- Entity filters. -----

	private final BooleanSetting playersFilter = this.add(new BooleanSetting(
			"other_players", "Other Players",
			"ON: other players get nametags. Your own player never gets a label.",
			true), GROUP_FILTERS);

	private final BooleanSetting hostileFilter = this.add(new BooleanSetting(
			"hostile_mobs", "Hostile Mobs",
			"ON: hostile mobs such as zombies, skeletons, creepers and slimes get nametags.",
			true), GROUP_FILTERS);

	private final BooleanSetting passiveFilter = this.add(new BooleanSetting(
			"passive_mobs", "Passive Mobs",
			"ON: passive mobs and other living entities such as animals, bats and armor stands get "
					+ "nametags. Villagers have their own filter.",
			true), GROUP_FILTERS);

	private final BooleanSetting villagerFilter = this.add(new BooleanSetting(
			"villagers", "Villagers",
			"ON: villagers and wandering traders get nametags.",
			true), GROUP_FILTERS);

	private final BooleanSetting customLivingFilter = this.add(new BooleanSetting(
			"custom_living", "Custom Living Entities",
			"ON: living entities whose type is in the Custom Entity List get nametags, also when their "
					+ "normal filter is off. OFF: the Custom Entity List does nothing.",
			true), GROUP_FILTERS);

	private final EntityListSetting customEntityList = this.add(new EntityListSetting(
			"custom_entity_list", "Custom Entity List",
			"Comma separated entity IDs of custom living entities, for example minecraft:armor_stand or "
					+ "minecraft:cow. Left click edits the list; Enter saves, Esc cancels, right click resets.",
			""), GROUP_FILTERS);

	// ----- Friend and teammate handling. -----

	private final ModeSetting friendMode = this.add(new ModeSetting(
			"friend_mode", "Friend Mode",
			"How Nametags treats players on your friend list (/customclient friends). Off: normal. Mark: "
					+ "add a [Friend] tag to the label. Recolor: draw the label text of friends in the Friend Color. "
					+ "Hide: hide the label of friends and their vanilla name tag.",
			FriendHandling.MODES, FriendHandling.MODE_OFF), GROUP_FRIENDS);

	private final ModeSetting teammateMode = this.add(new ModeSetting(
			"teammate_mode", "Teammate Mode",
			"How Nametags treats teammates: players and mobs on your scoreboard team. Off: normal. Mark: add "
					+ "a [Teammate] tag to the label. Recolor: draw the label text of teammates in the Teammate "
					+ "Color. Hide: hide the label of teammates and their vanilla name tag. A friend who is also a "
					+ "teammate counts as a friend.",
			FriendHandling.MODES, FriendHandling.MODE_OFF), GROUP_FRIENDS);

	private final ColorSetting friendColor = this.add(new ColorSetting(
			"friend_color", "Friend Color",
			"Label text color of friends while Friend Mode is Recolor. Overrides the Text Color.",
			FriendHandling.DEFAULT_FRIEND_COLOR), GROUP_FRIENDS);

	private final ColorSetting teammateColor = this.add(new ColorSetting(
			"teammate_color", "Teammate Color",
			"Label text color of teammates while Teammate Mode is Recolor. Overrides the Text Color.",
			FriendHandling.DEFAULT_TEAMMATE_COLOR), GROUP_FRIENDS);

	public NametagsMod() {
		super(ID, "Nametags",
				"Replaces the normal overhead names with custom labels: name, distance, health, armor, held "
						+ "item, enchantments, entity type and ping.",
				ModCategory.RENDER);
	}

	/** Current rules snapshot. */
	public static Rules rules() {
		return rules;
	}

	/** True while Nametags is enabled. */
	public static boolean isActive() {
		return rules.active;
	}

	/**
	 * True when this entity is eligible for a Nametags label: a living entity
	 * other than the local player that passes the Entity Filters, or a
	 * custom-named non-living entity, and not hidden by Friend Mode, Teammate
	 * Mode or Hide Full Health Labels. Target Mode can still remove this
	 * entity's label in the renderer. Living entities that fail the filters or
	 * are hidden get no custom label, but their vanilla name tag stays hidden
	 * through {@link #handlesVanillaName(Entity)}.
	 */
	public static boolean isHandledEntity(Entity entity) {
		Rules snapshot = rules;
		Minecraft client = Minecraft.getInstance();

		if (!hasNameScope(entity, snapshot, client) || !matchesFilters(entity, snapshot)) {
			return false;
		}

		if (snapshot.hideFullHealth && entity instanceof LivingEntity living && isFullHealth(living, snapshot)) {
			return false;
		}

		return !FriendHandling.isHide(snapshot.friendMode, snapshot.teammateMode,
				FriendHandling.relationOf(entity, client.player));
	}

	/**
	 * True when a living entity is at full health: a valid positive maximum
	 * health with current health at or above it. With Show Absorption ON,
	 * remaining absorption keeps the entity visible, like Healthbars.
	 */
	private static boolean isFullHealth(LivingEntity living, Rules snapshot) {
		float health = living.getHealth();
		float max = living.getMaxHealth();

		if (!Float.isFinite(health) || !Float.isFinite(max) || max <= 0.0F || health < max) {
			return false;
		}

		float absorption = living.getAbsorptionAmount();
		return !snapshot.showAbsorption || !(Float.isFinite(absorption) && absorption > 0.0F);
	}

	/** Base name scope: active, not the local player, living or custom-named. */
	private static boolean hasNameScope(Entity entity, Rules snapshot, Minecraft client) {
		return snapshot.active && entity != null && entity != client.player
				&& (entity instanceof LivingEntity || entity.hasCustomName());
	}

	/**
	 * Entity Filters for living entities. The Custom Entity List overrides the
	 * normal category filters while Custom Living Entities is ON. Custom-named
	 * non-living entities pass through unchanged.
	 */
	private static boolean matchesFilters(Entity entity, Rules snapshot) {
		if (!(entity instanceof LivingEntity)) {
			return true;
		}

		if (snapshot.customLiving && snapshot.customEntityTypes.contains(entity.getType())) {
			return true;
		}

		if (entity instanceof Player) {
			return snapshot.players;
		}

		if (entity instanceof Enemy) {
			return snapshot.hostile;
		}

		if (entity instanceof AbstractVillager) {
			return snapshot.villagers;
		}

		return snapshot.passive;
	}

	/**
	 * True when Nametags hides the vanilla name tag of this entity while ON.
	 * This covers every living entity other than the local player (also living
	 * entities excluded by Entity Filters, entities hidden by Friend Mode,
	 * Teammate Mode or Hide Full Health Labels, and entities not selected by
	 * Target Mode) and every custom-named non-living entity, so filtered,
	 * hidden and unselected entities get no overhead name. The local player
	 * keeps normal vanilla behavior.
	 */
	public static boolean handlesVanillaName(Entity entity) {
		return hasNameScope(entity, rules, Minecraft.getInstance());
	}

	/** The Friend or Teammate tag text for Mark mode, else null. */
	public static String tagFor(Entity entity) {
		Rules snapshot = rules;
		return FriendHandling.tagFor(FriendHandling.relationOf(entity, Minecraft.getInstance().player),
				snapshot.friendMode, snapshot.teammateMode);
	}

	/** The ARGB text color for Recolor mode, or -1 when Text Color applies. */
	public static int recolorFor(Entity entity) {
		Rules snapshot = rules;
		return FriendHandling.colorFor(FriendHandling.relationOf(entity, Minecraft.getInstance().player),
				snapshot.friendMode, snapshot.teammateMode, snapshot.friendColor, snapshot.teammateColor);
	}

	@Override
	public void onEnable() {
		refreshRules();
	}

	@Override
	public void onDisable() {
		rules = Rules.INACTIVE;
	}

	@Override
	protected void onSettingChanged(Setting<?> setting) {
		if (this.isEnabled()) {
			refreshRules();
		}
	}

	@Override
	public void onHudRender(GuiGraphics graphics, Minecraft client) {
		NametagsRenderer.renderHud(graphics, client);
	}

	/** Rebuilds the rules snapshot from the current settings. */
	private void refreshRules() {
		if (!this.isEnabled()) {
			rules = Rules.INACTIVE;
			return;
		}

		String alignmentValue = this.horizontalAlignment.get();
		int alignment = ALIGNMENT_CENTER;

		if (ALIGN_LEFT.equals(alignmentValue)) {
			alignment = ALIGNMENT_LEFT;
		} else if (ALIGN_RIGHT.equals(alignmentValue)) {
			alignment = ALIGNMENT_RIGHT;
		}

		Set<EntityType<?>> entityTypes = Collections.newSetFromMap(new IdentityHashMap<>());

		for (String id : this.customEntityList.getEntries()) {
			EntityType<?> type = resolveEntityType(id);

			if (type != null) {
				entityTypes.add(type);
			}
		}

		float backgroundOpacity = (float) Math.max(0.0, Math.min(1.0, this.backgroundOpacity.get() / 100.0));
		rules = new Rules(true, this.textScale.get(), this.textColor.getArgb(), this.background.get(),
				backgroundOpacity, this.textShadow.get(), this.outline.get(), this.throughWalls.get(),
				this.maxDistance.get(), this.showName.get(), this.showDistance.get(), this.showHealth.get(),
				this.showMaxHealth.get(), this.showHealthPercentage.get(), this.showAbsorption.get(),
				this.hideFullHealth.get(), this.showArmor.get(), this.showHeldItem.get(),
				this.showEnchantments.get(), this.showEntityType.get(), this.showPing.get(),
				this.verticalOffset.get(), alignment, this.dynamicScaling.get(), this.distanceFade.get(),
				this.compactMode.get(), this.playersFilter.get(), this.hostileFilter.get(), this.passiveFilter.get(), this.villagerFilter.get(),
				this.customLivingFilter.get(), entityTypes, this.friendMode.get(), this.teammateMode.get(),
				this.friendColor.getArgb(), this.teammateColor.getArgb(), this.targetMode.get(),
				(int) Math.round(this.nearestTargets.get()));
	}

	private static EntityType<?> resolveEntityType(String id) {
		Identifier identifier = Identifier.tryParse(id);
		return identifier == null ? null : BuiltInRegistries.ENTITY_TYPE.getValue(identifier);
	}

	/** Immutable snapshot of all settings for one render pass. */
	public static final class Rules {
		static final Rules INACTIVE = new Rules(false, 1.0, 0xFFF3F4F6, true, 0.5F, true, true, true, 64.0,
				true, true, true, true, false, true, false, true, true, false, false, true, 0.35,
				ALIGNMENT_CENTER, true, true, false, true, true, true, true, true, Set.of(),
				FriendHandling.MODE_OFF, FriendHandling.MODE_OFF, FriendHandling.DEFAULT_FRIEND_COLOR,
				FriendHandling.DEFAULT_TEAMMATE_COLOR, OverheadTargets.MODE_ALL, OverheadTargets.DEFAULT_NEAREST);

		public final boolean active;
		public final double textScale;
		public final int textColor;
		public final boolean background;
		public final float backgroundOpacity;
		public final boolean textShadow;
		public final boolean outline;
		public final boolean throughWalls;
		public final double maxDistance;
		public final boolean showName;
		public final boolean showDistance;
		public final boolean showHealth;
		public final boolean showMaxHealth;
		public final boolean showHealthPercentage;
		public final boolean showAbsorption;
		public final boolean hideFullHealth;
		public final boolean showArmor;
		public final boolean showHeldItem;
		public final boolean showEnchantments;
		public final boolean showEntityType;
		public final boolean showPing;
		public final double verticalOffset;
		public final int alignment;
		public final boolean dynamicScaling;
		public final boolean distanceFade;
		public final boolean compact;
		public final boolean players;
		public final boolean hostile;
		public final boolean passive;
		public final boolean villagers;
		public final boolean customLiving;
		public final Set<EntityType<?>> customEntityTypes;
		public final String friendMode;
		public final String teammateMode;
		public final int friendColor;
		public final int teammateColor;
		public final String targetMode;
		public final int nearestTargets;

		private Rules(boolean active, double textScale, int textColor, boolean background, float backgroundOpacity,
				boolean textShadow, boolean outline, boolean throughWalls, double maxDistance, boolean showName,
				boolean showDistance, boolean showHealth, boolean showMaxHealth, boolean showHealthPercentage,
				boolean showAbsorption, boolean hideFullHealth, boolean showArmor, boolean showHeldItem,
				boolean showEnchantments, boolean showEntityType, boolean showPing,
				double verticalOffset, int alignment, boolean dynamicScaling, boolean distanceFade, boolean compact,
				boolean players, boolean hostile, boolean passive, boolean villagers, boolean customLiving,
				Set<EntityType<?>> customEntityTypes, String friendMode, String teammateMode, int friendColor,
				int teammateColor, String targetMode, int nearestTargets) {
			this.active = active;
			this.textScale = textScale;
			this.textColor = textColor;
			this.background = background;
			this.backgroundOpacity = backgroundOpacity;
			this.textShadow = textShadow;
			this.outline = outline;
			this.throughWalls = throughWalls;
			this.maxDistance = maxDistance;
			this.showName = showName;
			this.showDistance = showDistance;
			this.showHealth = showHealth;
			this.showMaxHealth = showMaxHealth;
			this.showHealthPercentage = showHealthPercentage;
			this.showAbsorption = showAbsorption;
			this.hideFullHealth = hideFullHealth;
			this.showArmor = showArmor;
			this.showHeldItem = showHeldItem;
			this.showEnchantments = showEnchantments;
			this.showEntityType = showEntityType;
			this.showPing = showPing;
			this.verticalOffset = verticalOffset;
			this.alignment = alignment;
			this.dynamicScaling = dynamicScaling;
			this.distanceFade = distanceFade;
			this.compact = compact;
			this.players = players;
			this.hostile = hostile;
			this.passive = passive;
			this.villagers = villagers;
			this.customLiving = customLiving;
			this.customEntityTypes = customEntityTypes;
			this.friendMode = friendMode;
			this.teammateMode = teammateMode;
			this.friendColor = friendColor;
			this.teammateColor = teammateColor;
			this.targetMode = targetMode;
			this.nearestTargets = nearestTargets;
		}
	}
}
