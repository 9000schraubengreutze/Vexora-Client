package com.example.customclient.mod.builtin;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.FriendHandling;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.render.HealthbarsRenderer;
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
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.entity.player.Player;

/**
 * Render mod: Healthbars. Draws health bars and health labels for selected
 * living entities: other players, hostile mobs, passive mobs, villagers and
 * the living entity types of the Custom Entity List.
 *
 * <p>Styles:
 * <ul>
 * <li><b>Horizontal</b>: a horizontal bar above or below the entity.</li>
 * <li><b>Vertical</b>: a vertical bar beside the entity, next to its
 * projected bounding box.</li>
 * <li><b>Compact</b>: a small, thin horizontal bar above or below the entity.</li>
 * <li><b>Segmented</b>: a horizontal bar divided into ten health sections.</li>
 * <li><b>Gradient</b>: a horizontal bar whose fill runs from the Low Health
 * Color to the High Health Color through the Medium Health Color; the part
 * that remains shows the remaining health as a smooth transition.</li>
 * <li><b>Numeric</b>: no bar; shows the exact health values above or below
 * the entity.</li>
 * </ul>
 *
 * <p>Bar Placement chooses Above (default) or Below for Horizontal, Compact,
 * Segmented, Gradient and Numeric indicators. Vertical indicators always draw
 * beside the entity.
 *
 * <p>Health is read from the living entity every frame, so the bars follow
 * health changes at once. The bar covers Maximum Health, or Maximum Health
 * plus absorption when Show Absorption is ON and the entity has absorption;
 * the health fill is Current Health divided by that total, and absorption
 * adds a golden segment on the right of the health fill and a {@code +value}
 * part to the numeric text. With Show Status Effects ON (default OFF) active
 * status effects appear in brackets after the label, harmful and neutral
 * effects first, beneficial effects last, and each group sorted by name, for
 * example {@code [Poison] [Wither] [Regeneration]}. Health percentages use
 * Current Health divided by Maximum Health. Vanilla syncs
 * absorption for other players; for any other
 * entity the absorption segment and {@code +value} text show when the
 * entity's client absorption value is above zero. Unusual maximum health
 * values (zero, negative or not finite) are handled without errors: the bar
 * shows full when health is above zero and the percentage falls back to 0%
 * or 100%.
 *
 * <p>With Dynamic Colors ON the bar color is High, Medium or Low Health Color
 * depending on remaining health (60% and 30% limits); OFF uses High Health
 * Color. Gradient style always blends smoothly through the three colors.
 * Opacity scales the bars, backgrounds and labels together.
 *
 * <p>Distance Scaling ON (default) scales bars and labels with distance,
 * using the same 0.75x to 1.35x factor as Nametags Dynamic Scaling; OFF
 * keeps Bar Length, Bar Thickness and text size at every distance. Distance
 * Fade ON (default) keeps full Opacity up to 75% of Render Distance, then
 * fades bars, backgrounds and text toward 0% at Render Distance; OFF keeps
 * full Opacity until the entity leaves Render Distance. Opacity is the base
 * alpha; fade multiplies it. Both options use the camera-to-entity distance.
 *
 * <p>With Hide Full Health Bars ON, an entity at full health gets no bar or label.
 * Full health means a valid positive maximum health and current health at or
 * above it; with Show Absorption ON an entity with absorption still shows its
 * bar. Health is tracked while the bar is hidden, so the first hit shows the
 * Damage Effect. Damage Effect chooses Off, Flash (the health fill flashes
 * white for about 0.3 seconds after health drops) or Trailing Bar (a pale red
 * segment from the health fill to the health before the drop shrinks to the
 * new health over about 0.6 seconds). Both effects draw on Horizontal,
 * Compact, Vertical, Segmented and Gradient bars; Numeric style has no bar.
 * Healing clears the trailing bar.
 *
 * <p>Target Mode limits the drawn targets. All (default) shows every eligible
 * target. Nearest shows only the nearest targets, up to Nearest Targets
 * (default 3, 1 to 20), counted among entities that would draw a bar this
 * frame. Crosshair shows only the eligible target under the center of the
 * screen; when several targets overlap under the crosshair, the nearest one
 * wins. Unselected entities get no bar; vanilla name tags are not changed.
 *
 * <p>Friend handling: Friend Mode and Teammate Mode (Off, Mark, Recolor, Hide)
 * use the existing friend list ({@link com.example.customclient.combat.Friends})
 * and scoreboard teammates ({@code isAlliedTo}); see {@link FriendHandling}.
 * Mark prefixes the health label with a [Friend] or [Teammate] tag, Recolor
 * uses Friend Color or Teammate Color for the bar fill and numeric health text,
 * and Hide skips the entity. A friend who is also a teammate counts as a friend.
 *
 * <p>The renderer draws in the HUD layer above the world: with Through Walls
 * ON every bar stays visible; with Through Walls OFF a collider ray from the
 * camera to the entity eye hides bars behind solid blocks and closed doors,
 * while glass and other non-occluding blocks and open doors do not count as
 * cover.
 *
 * <p>Healthbars shares {@link com.example.customclient.render.OverheadLayout}
 * with Nametags: both modules collect their screen items in one layout each
 * HUD pass. Healthbars indicators are placed nearest first at their anchors;
 * a bar that would overlap an already placed bar moves up, or down for Below
 * placement, with a small gap to stack clear of it, then tries the other
 * vertical direction when that side has no room; if both are blocked, it moves
 * right or left in the same row when there is room. If that row has no room
 * either, it moves to the nearest free screen position with the same gap, so
 * bars never overlap each other; a bar with no free position left is not
 * drawn. Nametags labels are placed around every drawn Healthbars indicator
 * and each other with a small gap, so labels move apart from bars and each
 * other where there is room. Healthbars draws placed bars far to near. This
 * works the same when only Healthbars is on.
 * Healthbars is HUD-only and has its own settings, rules and renderer, so ESP
 * and the other Render modules stay independent. It reads only the active status
 * effect data the client receives and never changes entity health, status
 * effects or any gameplay value.
 */
public final class HealthbarsMod extends ClientMod {
	public static final String ID = "healthbars";

	public static final String STYLE_HORIZONTAL = "Horizontal";
	public static final String STYLE_VERTICAL = "Vertical";
	public static final String STYLE_COMPACT = "Compact";
	public static final String STYLE_SEGMENTED = "Segmented";
	public static final String STYLE_GRADIENT = "Gradient";
	public static final String STYLE_NUMERIC = "Numeric";

	public static final String PLACEMENT_ABOVE = "Above";
	public static final String PLACEMENT_BELOW = "Below";

	public static final String DAMAGE_OFF = "Off";
	public static final String DAMAGE_FLASH = "Flash";
	public static final String DAMAGE_TRAILING = "Trailing Bar";

	private static final String GROUP_GENERAL = "General";
	private static final String GROUP_HEALTH = "Health Settings";
	private static final String GROUP_VISUAL = "Visual Settings";
	private static final String GROUP_DAMAGE = "Damage Display";
	private static final String GROUP_ADDITIONAL = "Additional Settings";
	private static final String GROUP_FILTERS = "Entity Filters";
	private static final String GROUP_FRIENDS = "Friend Handling";

	/** Current rules, read by the renderer. */
	private static volatile Rules rules = Rules.INACTIVE;

	private final ModuleEnabledSetting enabled = this.add(new ModuleEnabledSetting(
			"enabled", "Enable Healthbars",
			"ON: Healthbars draws health bars and health labels for the selected living entities. OFF: all "
					+ "health indicators disappear at once.",
			this::isEnabled, this::setEnabled), GROUP_GENERAL);

	private final ModeSetting targetMode = this.add(new ModeSetting(
			"target_mode", "Target Mode",
			"All: show every target. Nearest: show only the nearest targets, up to Nearest Targets. Crosshair: "
					+ "show only the entity under your crosshair.",
			OverheadTargets.MODES, OverheadTargets.MODE_ALL), GROUP_GENERAL);

	private final NumberSetting nearestTargets = this.add(new NumberSetting(
			"nearest_targets", "Nearest Targets",
			"Maximum number of nearest targets to show while Target Mode is Nearest. Only targets that would "
					+ "draw a bar this frame count.",
			OverheadTargets.MIN_NEAREST, OverheadTargets.MAX_NEAREST, 1.0, OverheadTargets.DEFAULT_NEAREST,
			" targets"), GROUP_GENERAL);

	// ----- Health settings. -----

	private final BooleanSetting showHealth = this.add(new BooleanSetting(
			"show_health", "Show Health",
			"ON: show the current health number in the label when numeric values show.",
			true), GROUP_HEALTH);

	private final BooleanSetting showMaxHealth = this.add(new BooleanSetting(
			"show_max_health", "Show Max Health",
			"ON: show the maximum health number in the label when numeric values show. With Show Health ON "
					+ "it follows as current/max.",
			true), GROUP_HEALTH);

	private final BooleanSetting showPercentage = this.add(new BooleanSetting(
			"show_percentage", "Show Percentage",
			"ON: show the health percentage in the label, for example 75%.",
			false), GROUP_HEALTH);

	private final BooleanSetting showAbsorption = this.add(new BooleanSetting(
			"show_absorption", "Show Absorption",
			"ON: absorption health adds a golden segment on the bar and a +value part in the label. OFF: "
					+ "absorption is ignored.",
			true), GROUP_HEALTH);

	private final BooleanSetting showStatusEffects = this.add(new BooleanSetting(
			"show_status_effects", "Show Status Effects",
			"ON: show active status effects in brackets after the health label, such as [Poison], [Wither] "
					+ "and [Regeneration]. Harmful and neutral effects come first, beneficial effects last, "
					+ "and each group is sorted by name. OFF: no status effect indicators are drawn.",
			false), GROUP_HEALTH);

	private final BooleanSetting showNumericValues = this.add(new BooleanSetting(
			"show_numeric_values", "Show Numeric Values",
			"ON: show exact health numbers in the label, chosen by Show Health, Show Max Health and Show "
					+ "Absorption. OFF: bars show only the bar and, when enabled, the percentage. Numeric style "
					+ "always shows numbers.",
			true), GROUP_HEALTH);

	private final BooleanSetting hideFullHealth = this.add(new BooleanSetting(
			"hide_full_health", "Hide Full Health Bars",
			"ON: an entity at full health gets no bar. With Show Absorption ON, remaining absorption keeps "
					+ "the bar visible. OFF: bars show at every health value.",
			false), GROUP_HEALTH);

	// ----- Visual settings. -----

	private final ModeSetting style = this.add(new ModeSetting(
			"style", "Healthbar Style",
			"Horizontal: bar above or below the entity (see Bar Placement). Vertical: bar beside the "
					+ "entity. Compact: small, thin bar above or below the entity. "
					+ "Segmented: bar divided into ten sections. Gradient: bar with a smooth color transition "
					+ "from Low to High Health Color. Numeric: exact health values without a bar.",
			List.of(STYLE_HORIZONTAL, STYLE_VERTICAL, STYLE_COMPACT, STYLE_SEGMENTED, STYLE_GRADIENT,
					STYLE_NUMERIC),
			STYLE_HORIZONTAL), GROUP_VISUAL);

	private final ModeSetting placement = this.add(new ModeSetting(
			"placement", "Bar Placement",
			"Above: draw Horizontal, Compact, Segmented, Gradient and Numeric indicators above the entity. "
					+ "Below: draw them below the entity, with the bar nearest the entity and the label under it. "
					+ "Vertical style always draws beside the entity.",
			List.of(PLACEMENT_ABOVE, PLACEMENT_BELOW), PLACEMENT_ABOVE), GROUP_VISUAL);

	private final ColorSetting highColor = this.add(new ColorSetting(
			"high_color", "High Health Color",
			"Bar color at high health (60% and above) with Dynamic Colors ON. Also the fixed bar color with "
					+ "Dynamic Colors OFF. The right end of a Gradient bar.",
			0x4ADE80), GROUP_VISUAL);

	private final ColorSetting mediumColor = this.add(new ColorSetting(
			"medium_color", "Medium Health Color",
			"Bar color at medium health (30% to 60%) with Dynamic Colors ON. The middle of a Gradient bar.",
			0xFBBF24), GROUP_VISUAL);

	private final ColorSetting lowColor = this.add(new ColorSetting(
			"low_color", "Low Health Color",
			"Bar color at low health (below 30%) with Dynamic Colors ON. The left end of a Gradient bar.",
			0xF87171), GROUP_VISUAL);

	private final ColorSetting backgroundColor = this.add(new ColorSetting(
			"background_color", "Background Color",
			"Color of the empty part of the bar and of the thin border around it. Opacity sets the "
					+ "transparency.",
			0x000000), GROUP_VISUAL);

	private final NumberSetting barThickness = this.add(new NumberSetting(
			"bar_thickness", "Bar Thickness",
			"Thickness of the bar in pixels. In Vertical style this is the width of the bar.",
			2.0, 16.0, 1.0, 6.0, " px"), GROUP_VISUAL);

	private final NumberSetting barLength = this.add(new NumberSetting(
			"bar_length", "Bar Length",
			"Length of the bar in pixels. In Vertical style this is the height; Compact style uses half "
					+ "of it.",
			16.0, 160.0, 2.0, 48.0, " px"), GROUP_VISUAL);

	private final NumberSetting opacity = this.add(new NumberSetting(
			"opacity", "Opacity",
			"Opacity of the bars, backgrounds and labels. 0% hides them; 100% is solid.",
			0.0, 100.0, 5.0, 90.0, "%"), GROUP_VISUAL);

	private final BooleanSetting dynamicColors = this.add(new BooleanSetting(
			"dynamic_colors", "Dynamic Colors",
			"ON: bars use High, Medium or Low Health Color according to remaining health (Gradient style "
					+ "blends smoothly instead). OFF: bars use High Health Color.",
			true), GROUP_VISUAL);

	// ----- Damage display. -----

	private final ModeSetting damageEffect = this.add(new ModeSetting(
			"damage_effect", "Damage Effect",
			"Off: no damage animation. Flash: the health fill flashes white for about 0.3 seconds when "
					+ "health drops. Trailing Bar: a pale red segment shows the health just lost and shrinks to "
					+ "the new health over about 0.6 seconds. Both effects draw on the bar styles; Numeric style "
					+ "has no bar. Health is still remembered while a full-health bar is hidden, so the first hit "
					+ "shows the effect.",
			List.of(DAMAGE_OFF, DAMAGE_FLASH, DAMAGE_TRAILING), DAMAGE_OFF), GROUP_DAMAGE);

	// ----- Additional settings. -----

	private final BooleanSetting throughWalls = this.add(new BooleanSetting(
			"through_walls", "Through Walls",
			"ON: health bars stay visible when blocks hide the entity. OFF: a bar shows only when the camera "
					+ "has a line of sight to the entity eye; glass and other non-occluding blocks and open "
					+ "doors do not count as cover.",
			true), GROUP_ADDITIONAL);

	private final NumberSetting renderDistance = this.add(new NumberSetting(
			"render_distance", "Render Distance",
			"Maximum distance between the camera and an entity for its health bar to show. Farther entities "
					+ "keep no bar.",
			8.0, 128.0, 4.0, 48.0, " m"), GROUP_ADDITIONAL);

	private final BooleanSetting distanceScaling = this.add(new BooleanSetting(
			"distance_scaling", "Distance Scaling",
			"ON: bars and labels get smaller with distance and a little larger up close (0.75x to 1.35x), so "
					+ "far indicators cause less clutter. OFF: bars and labels keep Bar Length, Bar Thickness and "
					+ "text size at every distance.",
			true), GROUP_ADDITIONAL);

	private final BooleanSetting distanceFade = this.add(new BooleanSetting(
			"distance_fade", "Distance Fade",
			"ON: bars and labels fade out near Render Distance: full Opacity through 75% of Render Distance, "
					+ "then fade to 0% at Render Distance. OFF: full Opacity until the entity leaves Render "
					+ "Distance.",
			true), GROUP_ADDITIONAL);

	// ----- Entity filters. -----

	private final BooleanSetting playersFilter = this.add(new BooleanSetting(
			"other_players", "Other Players",
			"ON: other players get health bars. Your own player never gets a bar.",
			true), GROUP_FILTERS);

	private final BooleanSetting hostileFilter = this.add(new BooleanSetting(
			"hostile_mobs", "Hostile Mobs",
			"ON: hostile mobs such as zombies, skeletons, creepers and slimes get health bars.",
			true), GROUP_FILTERS);

	private final BooleanSetting passiveFilter = this.add(new BooleanSetting(
			"passive_mobs", "Passive Mobs",
			"ON: passive mobs and other living entities such as animals, bats and armor stands get health "
					+ "bars. Villagers have their own filter.",
			true), GROUP_FILTERS);

	private final BooleanSetting villagerFilter = this.add(new BooleanSetting(
			"villagers", "Villagers",
			"ON: villagers and wandering traders get health bars.",
			true), GROUP_FILTERS);

	private final BooleanSetting customLivingFilter = this.add(new BooleanSetting(
			"custom_living", "Custom Living Entities",
			"ON: living entities whose type is in the Custom Entity List get health bars, also when their "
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
			"How Healthbars treats players on your friend list (/customclient friends). Off: normal. Mark: "
					+ "add a [Friend] tag to the health label. Recolor: draw the bar and numeric health in the "
					+ "Friend Color. Hide: do not draw friends.",
			FriendHandling.MODES, FriendHandling.MODE_OFF), GROUP_FRIENDS);

	private final ModeSetting teammateMode = this.add(new ModeSetting(
			"teammate_mode", "Teammate Mode",
			"How Healthbars treats teammates: players and mobs on your scoreboard team. Off: normal. Mark: add "
					+ "a [Teammate] tag to the health label. Recolor: draw the bar and numeric health in the Teammate "
					+ "Color. Hide: do not draw teammates. A friend who is also a teammate counts as a friend.",
			FriendHandling.MODES, FriendHandling.MODE_OFF), GROUP_FRIENDS);

	private final ColorSetting friendColor = this.add(new ColorSetting(
			"friend_color", "Friend Color",
			"Bar and numeric health color of friends while Friend Mode is Recolor. Overrides the health "
					+ "color settings.",
			FriendHandling.DEFAULT_FRIEND_COLOR), GROUP_FRIENDS);

	private final ColorSetting teammateColor = this.add(new ColorSetting(
			"teammate_color", "Teammate Color",
			"Bar and numeric health color of teammates while Teammate Mode is Recolor. Overrides the health "
					+ "color settings.",
			FriendHandling.DEFAULT_TEAMMATE_COLOR), GROUP_FRIENDS);

	public HealthbarsMod() {
		super(ID, "Healthbars",
				"Draws health bars and health labels for selected living entities, in six styles with dynamic "
						+ "health colors and optional through-wall rendering.",
				ModCategory.RENDER);
	}

	/** Current rules snapshot. */
	public static Rules rules() {
		return rules;
	}

	/** True while Healthbars is enabled. */
	public static boolean isActive() {
		return rules.active;
	}

	/** The Friend or Teammate tag text for Mark mode, else null. */
	public static String tagFor(Entity entity, LocalPlayer player) {
		Rules snapshot = rules;
		return FriendHandling.tagFor(FriendHandling.relationOf(entity, player), snapshot.friendMode,
				snapshot.teammateMode);
	}

	/**
	 * The RGB recolor of this entity (Friend Color or Teammate Color) for
	 * Recolor mode, or -1 when the normal health colors apply.
	 */
	public static int recolorFor(Entity entity, LocalPlayer player) {
		Rules snapshot = rules;
		return FriendHandling.colorFor(FriendHandling.relationOf(entity, player), snapshot.friendMode,
				snapshot.teammateMode, snapshot.friendColor, snapshot.teammateColor);
	}

	/**
	 * True when this entity is eligible for a health bar in the current rules.
	 * The local player, removed entities, dead entities and non-living entities
	 * are never targets. Target Mode and Hide Full Health Bars are applied by
	 * the renderer.
	 */
	public static boolean isTarget(Entity entity, LocalPlayer player) {
		Rules snapshot = rules;

		if (!snapshot.active || entity == null || entity == player || !(entity instanceof LivingEntity living)
				|| entity.isRemoved() || !living.isAlive()) {
			return false;
		}

		FriendHandling.Relation relation = FriendHandling.relationOf(entity, player);

		if (FriendHandling.isHide(snapshot.friendMode, snapshot.teammateMode, relation)) {
			return false;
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

	@Override
	public void onEnable() {
		refreshRules();
	}

	@Override
	public void onDisable() {
		rules = Rules.INACTIVE;
		HealthbarsRenderer.resetDamageState();
	}

	@Override
	public void onTick(Minecraft client) {
		if (client == null || client.level == null) {
			HealthbarsRenderer.resetDamageState();
		}
	}

	@Override
	protected void onSettingChanged(Setting<?> setting) {
		if (this.isEnabled()) {
			refreshRules();
		}
	}

	@Override
	public void onHudRender(GuiGraphics graphics, Minecraft client) {
		HealthbarsRenderer.renderHud(graphics, client);
	}

	/** Rebuilds the rules snapshot from the current settings. */
	private void refreshRules() {
		if (!this.isEnabled()) {
			rules = Rules.INACTIVE;
			return;
		}

		Set<EntityType<?>> entityTypes = Collections.newSetFromMap(new IdentityHashMap<>());

		for (String id : this.customEntityList.getEntries()) {
			EntityType<?> type = resolveEntityType(id);

			if (type != null) {
				entityTypes.add(type);
			}
		}

		float opacityValue = (float) Math.max(0.0, Math.min(1.0, this.opacity.get() / 100.0));
		rules = new Rules(true, this.style.get(), this.placement.get(), this.showHealth.get(), this.showMaxHealth.get(),
				this.showPercentage.get(), this.showAbsorption.get(), this.showStatusEffects.get(),
				this.showNumericValues.get(),
				this.highColor.getRgb(), this.mediumColor.getRgb(), this.lowColor.getRgb(),
				this.backgroundColor.getRgb(), (int) Math.round(this.barThickness.get()),
				(int) Math.round(this.barLength.get()), opacityValue, this.dynamicColors.get(),
				this.throughWalls.get(), this.renderDistance.get(), this.distanceScaling.get(),
				this.distanceFade.get(), this.playersFilter.get(),
				this.hostileFilter.get(), this.passiveFilter.get(), this.villagerFilter.get(),
				this.customLivingFilter.get(), entityTypes, this.friendMode.get(), this.teammateMode.get(),
				this.friendColor.getRgb(), this.teammateColor.getRgb(), this.hideFullHealth.get(),
				this.damageEffect.get(), this.targetMode.get(),
				(int) Math.round(this.nearestTargets.get()));
	}

	private static EntityType<?> resolveEntityType(String id) {
		Identifier identifier = Identifier.tryParse(id);
		return identifier == null ? null : BuiltInRegistries.ENTITY_TYPE.getValue(identifier);
	}

	/** Immutable snapshot of all settings for one render pass. */
	public static final class Rules {
		static final Rules INACTIVE = new Rules(false, STYLE_HORIZONTAL, PLACEMENT_ABOVE, true, true, false, true, false,
				true, 0x4ADE80, 0xFBBF24, 0xF87171, 0x000000, 6, 48, 0.9F, true, true, 48.0, true, true, true, true,
				true, true, true, Set.of(), FriendHandling.MODE_OFF, FriendHandling.MODE_OFF,
				FriendHandling.DEFAULT_FRIEND_COLOR & 0xFFFFFF, FriendHandling.DEFAULT_TEAMMATE_COLOR & 0xFFFFFF,
				false, DAMAGE_OFF, OverheadTargets.MODE_ALL, OverheadTargets.DEFAULT_NEAREST);

		public final boolean active;
		public final String style;
		public final String placement;
		public final boolean showHealth;
		public final boolean showMaxHealth;
		public final boolean showPercentage;
		public final boolean showAbsorption;
		public final boolean showStatusEffects;
		public final boolean showNumericValues;
		public final int highColor;
		public final int mediumColor;
		public final int lowColor;
		public final int backgroundColor;
		public final int thickness;
		public final int length;
		public final float opacity;
		public final boolean dynamicColors;
		public final boolean throughWalls;
		public final double renderDistance;
		public final boolean distanceScaling;
		public final boolean distanceFade;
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
		public final boolean hideFullHealth;
		public final String damageEffect;
		public final String targetMode;
		public final int nearestTargets;

		private Rules(boolean active, String style, String placement, boolean showHealth, boolean showMaxHealth,
				boolean showPercentage, boolean showAbsorption, boolean showStatusEffects, boolean showNumericValues,
				int highColor,
				int mediumColor, int lowColor, int backgroundColor, int thickness, int length, float opacity,
				boolean dynamicColors, boolean throughWalls, double renderDistance, boolean distanceScaling,
				boolean distanceFade, boolean players, boolean hostile, boolean passive, boolean villagers,
				boolean customLiving, Set<EntityType<?>> customEntityTypes, String friendMode, String teammateMode,
				int friendColor, int teammateColor, boolean hideFullHealth, String damageEffect, String targetMode,
				int nearestTargets) {
			this.active = active;
			this.style = style;
			this.placement = placement;
			this.showHealth = showHealth;
			this.showMaxHealth = showMaxHealth;
			this.showPercentage = showPercentage;
			this.showAbsorption = showAbsorption;
			this.showStatusEffects = showStatusEffects;
			this.showNumericValues = showNumericValues;
			this.highColor = highColor;
			this.mediumColor = mediumColor;
			this.lowColor = lowColor;
			this.backgroundColor = backgroundColor;
			this.thickness = thickness;
			this.length = length;
			this.opacity = opacity;
			this.dynamicColors = dynamicColors;
			this.throughWalls = throughWalls;
			this.renderDistance = renderDistance;
			this.distanceScaling = distanceScaling;
			this.distanceFade = distanceFade;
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
			this.hideFullHealth = hideFullHealth;
			this.damageEffect = damageEffect;
			this.targetMode = targetMode;
			this.nearestTargets = nearestTargets;
		}
	}
}
