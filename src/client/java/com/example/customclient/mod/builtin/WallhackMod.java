package com.example.customclient.mod.builtin;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.FriendHandling;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.render.WallhackRenderer;
import com.example.customclient.setting.BlockListSetting;
import com.example.customclient.setting.BooleanSetting;
import com.example.customclient.setting.ColorSetting;
import com.example.customclient.setting.EntityListSetting;
import com.example.customclient.setting.ModeSetting;
import com.example.customclient.setting.ModuleEnabledSetting;
import com.example.customclient.setting.NumberSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.BrewingStandBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.ChiseledBookShelfBlock;
import net.minecraft.world.level.block.CrafterBlock;
import net.minecraft.world.level.block.DecoratedPotBlock;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.DropperBlock;
import net.minecraft.world.level.block.EnderChestBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.TrappedChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Render mod: Wallhack. Improves the visibility of selected entities and
 * objects through solid blocks. It is independent from Entity ESP, ChestESP
 * and XRay: it has its own settings, rules, renderer and mixins, and it only
 * reads the world.
 *
 * <p>Modes:
 * <ul>
 * <li><b>Entity Overlay</b>: selected entities get a glow silhouette in the
 * Entity Color through walls (vanilla entity outline pass) and, with Show
 * Names ON, a name above them. With Through Walls OFF no glow is forced; the
 * entities in sight get a colored box and their name.</li>
 * <li><b>Block Transparency</b>: the blocks of the Selected Block List render
 * transparent in the chunk mesh with the Block Opacity (0% hides them), and
 * storage containers get a ghost box with a translucent fill in the Entity
 * Color, visible through walls while Through Walls is ON.</li>
 * <li><b>Outline</b>: outline boxes around selected entities, storage
 * containers and the blocks of the Selected Block List, in the Entity Color
 * with the Outline Thickness. Through Walls ON draws them depth-independent,
 * through solid blocks.</li>
 * <li><b>Custom</b>: combines the channels: Entity Visibility turns the entity
 * overlay on or off and Block Visibility turns the block transparency on or
 * off.</li>
 * </ul>
 *
 * <p>Target Filters pick the targets: Other Players, Hostile Mobs, Passive
 * Mobs, Dropped Items, Storage Containers, Selected Blocks (with the Selected
 * Block List) and Custom Entities (with the Custom Entity List). The local
 * player is never a target.
 *
 * <p>Friend handling: Friend Mode and Teammate Mode (Off, Mark, Recolor, Hide)
 * use the existing friend list ({@link com.example.customclient.combat.Friends})
 * and scoreboard teammates ({@code isAlliedTo}); see {@link FriendHandling}.
 * They apply to entity targets only: Mark prefixes the name label, Recolor
 * draws that entity's glow, outline, box and name in Friend Color or Teammate
 * Color, and Hide skips the entity. Containers and blocks keep the Entity
 * Color. A friend who is also a teammate counts as a friend.
 *
 * <p>Rendering hooks:
 * <ul>
 * <li>{@code WallhackRenderer} draws the names, the in-sight entity boxes,
 * the outline and container boxes (through the vanilla gizmo pipeline of
 * {@code LevelRendererEspMixin}) and answers the glow hooks of
 * {@code MinecraftGlowMixin} and {@code EntityGlowMixin}. Existing glow
 * modules keep their color when they also glow the same entity.</li>
 * <li>{@code LevelRendererWallhackMixin} lets the game extract glowing
 * Wallhack targets from chunk sections the chunk visibility graph would
 * otherwise skip, so the glow outline of a target behind a wall is drawn.</li>
 * <li>{@code IndigoBlockRenderInfoWallhackMixin},
 * {@code IndigoAbstractTerrainRenderContextWallhackMixin} and
 * {@code IndigoTerrainRenderContextWallhackMixin} apply the block transparency
 * inside the Fabric Indigo terrain renderer: transparent blocks go to the
 * translucent layer, their vertex alpha becomes the Block Opacity, and at 0%
 * their model is skipped. These are injects, so they work next to the XRay
 * Indigo hooks.</li>
 * </ul>
 *
 * <p>When Wallhack turns on or off, or a setting that changes the transparent
 * blocks changes, the loaded chunk sections around the player are marked dirty
 * once after a short debounce, so the game rebuilds them in its normal section
 * compile queue. Entity overlay settings and outline colors never rebuild
 * chunks. With Wallhack off every hook returns the vanilla value, so normal
 * rendering returns at once. Wallhack never changes block states, block
 * entities, collisions or mining.
 */
public final class WallhackMod extends ClientMod {
	public static final String ID = "wallhack";

	public static final String MODE_ENTITY = "Entity Overlay";
	public static final String MODE_BLOCK = "Block Transparency";
	public static final String MODE_OUTLINE = "Outline";
	public static final String MODE_CUSTOM = "Custom";

	private static final String GROUP_GENERAL = "General";
	private static final String GROUP_FILTERS = "Target Filters";
	private static final String GROUP_FRIENDS = "Friend Handling";
	private static final int MESH_DEBOUNCE_TICKS = 4;

	/** Current rules, read by the renderer, the glow hooks and the Indigo workers. */
	private static volatile Rules rules = Rules.INACTIVE;

	/** Storage container blocks, resolved once from the block registry. */
	private static final Set<Block> CONTAINER_BLOCKS = buildContainerBlocks();

	private final ModuleEnabledSetting enabled = this.add(new ModuleEnabledSetting(
			"enabled", "Enable Wallhack",
			"ON: Wallhack draws the selected targets through blocks. OFF: normal rendering returns at once.",
			this::isEnabled, this::setEnabled), GROUP_GENERAL);

	private final ModeSetting mode = this.add(new ModeSetting(
			"mode", "Wallhack Mode",
			"Entity Overlay: selected entities glow through walls and show names. Block Transparency: selected "
					+ "blocks render transparent and storage containers get a ghost box. Outline: outline boxes "
					+ "around selected entities (Entity Visibility), storage containers and selected blocks (Block "
					+ "Visibility). Custom: follows Entity Visibility, Block Visibility and the other settings.",
			List.of(MODE_ENTITY, MODE_BLOCK, MODE_OUTLINE, MODE_CUSTOM), MODE_ENTITY), GROUP_GENERAL);

	private final BooleanSetting throughWalls = this.add(new BooleanSetting(
			"through_walls", "Through Walls",
			"ON: overlays and outlines draw through solid blocks, without the depth test. OFF: overlays and "
					+ "outlines keep the depth test and only targets in sight show. Block transparency stays the "
					+ "same.",
			true), GROUP_GENERAL);

	private final BooleanSetting entityVisibility = this.add(new BooleanSetting(
			"entity_visibility", "Entity Visibility",
			"ON: selected entities get overlays in Entity Overlay and Custom mode (glow silhouette and names) and "
					+ "outline boxes and names in Outline mode. OFF: no entity overlays or entity outlines.",
			true), GROUP_GENERAL);

	private final BooleanSetting blockVisibility = this.add(new BooleanSetting(
			"block_visibility", "Block Visibility",
			"ON: selected blocks render transparent with Block Opacity and storage containers get translucent "
					+ "boxes in Block Transparency and Custom mode; in Outline mode selected blocks and storage "
					+ "containers get outline boxes. OFF: no block transparency, container boxes or block outlines.",
			true), GROUP_GENERAL);

	private final NumberSetting renderDistance = this.add(new NumberSetting(
			"render_distance", "Render Distance",
			"Maximum distance between the camera and a target for Wallhack to show it. Farther targets are "
					+ "skipped.",
			8.0, 128.0, 4.0, 48.0, "m"), GROUP_GENERAL);

	private final ColorSetting entityColor = this.add(new ColorSetting(
			"entity_color", "Entity Color",
			"Color of the glow overlay, the names, the outlines and the container boxes.",
			0x5EEAD4), GROUP_GENERAL);

	private final NumberSetting blockOpacity = this.add(new NumberSetting(
			"block_opacity", "Block Opacity",
			"Opacity of transparent selected blocks and of container ghost fills. 0% hides the selected blocks; "
					+ "100% keeps them normal.",
			0.0, 100.0, 5.0, 40.0, "%"), GROUP_GENERAL);

	private final NumberSetting outlineThickness = this.add(new NumberSetting(
			"outline_thickness", "Outline Thickness",
			"Line width in pixels of the outline boxes and the in-sight entity boxes.",
			1.0, 8.0, 0.5, 2.0, " px"), GROUP_GENERAL);

	private final BooleanSetting showNames = this.add(new BooleanSetting(
			"show_names", "Show Names",
			"ON: show the name of each selected entity above it. Dropped items show the item name and count.",
			true), GROUP_GENERAL);

	private final BooleanSetting playersFilter = this.add(new BooleanSetting(
			"other_players", "Other Players",
			"ON: other players are targets. Your own player is never a target.",
			true), GROUP_FILTERS);

	private final BooleanSetting hostileFilter = this.add(new BooleanSetting(
			"hostile_mobs", "Hostile Mobs",
			"ON: hostile mobs such as zombies, skeletons, creepers and slimes are targets.",
			true), GROUP_FILTERS);

	private final BooleanSetting passiveFilter = this.add(new BooleanSetting(
			"passive_mobs", "Passive Mobs",
			"ON: passive mobs and other living entities such as animals, villagers, bats and armor stands are "
					+ "targets.",
			true), GROUP_FILTERS);

	private final BooleanSetting itemsFilter = this.add(new BooleanSetting(
			"dropped_items", "Dropped Items",
			"ON: dropped items on the ground are targets.",
			true), GROUP_FILTERS);

	private final BooleanSetting containersFilter = this.add(new BooleanSetting(
			"storage_containers", "Storage Containers",
			"ON: storage containers such as chests, barrels, shulker boxes, hoppers and furnaces are targets. "
					+ "They show as ghost boxes in Block Transparency and Custom mode and as outlines in Outline mode.",
			true), GROUP_FILTERS);

	private final BooleanSetting selectedBlocksFilter = this.add(new BooleanSetting(
			"selected_blocks", "Selected Blocks",
			"ON: the blocks of the Selected Block List are targets: they render transparent in Block Transparency "
					+ "and Custom mode and get outline boxes in Outline mode.",
			true), GROUP_FILTERS);

	private final BooleanSetting customEntitiesFilter = this.add(new BooleanSetting(
			"custom_entities", "Custom Entities",
			"ON: every entity whose type is in the Custom Entity List is a target, also when its normal filter is "
					+ "off.",
			true), GROUP_FILTERS);

	private final BlockListSetting selectedBlockList = this.add(new BlockListSetting(
			"selected_block_list", "Selected Block List",
			"Blocks that the Selected Blocks filter targets, as comma separated block IDs such as "
					+ "minecraft:stone, minecraft:oak_planks. Left-click the row to edit the list; Enter saves and "
					+ "Esc cancels.",
			"minecraft:stone, minecraft:cobblestone, minecraft:dirt, minecraft:oak_planks"), GROUP_FILTERS);

	private final EntityListSetting customEntityList = this.add(new EntityListSetting(
			"custom_entity_list", "Custom Entity List",
			"Entity types that the Custom Entities filter targets, as comma separated entity IDs such as "
					+ "minecraft:arrow, minecraft:tnt. Left-click the row to edit the list; Enter saves and Esc "
					+ "cancels.",
			""), GROUP_FILTERS);

	// ----- Friend and teammate handling. -----

	private final ModeSetting friendMode = this.add(new ModeSetting(
			"friend_mode", "Friend Mode",
			"How Wallhack treats players on your friend list (/customclient friends). Off: normal. Mark: add "
					+ "a [Friend] tag to the name label. Recolor: draw the glow, outline, box and name of friends "
					+ "in the Friend Color. Hide: do not draw friends.",
			FriendHandling.MODES, FriendHandling.MODE_OFF), GROUP_FRIENDS);

	private final ModeSetting teammateMode = this.add(new ModeSetting(
			"teammate_mode", "Teammate Mode",
			"How Wallhack treats teammates: players and mobs on your scoreboard team. Off: normal. Mark: add "
					+ "a [Teammate] tag to the name label. Recolor: draw the glow, outline, box and name of "
					+ "teammates in the Teammate Color. Hide: do not draw teammates. A friend who is also a "
					+ "teammate counts as a friend.",
			FriendHandling.MODES, FriendHandling.MODE_OFF), GROUP_FRIENDS);

	private final ColorSetting friendColor = this.add(new ColorSetting(
			"friend_color", "Friend Color",
			"Glow, outline, box and name color of friends while Friend Mode is Recolor. Overrides the Entity "
					+ "Color.",
			FriendHandling.DEFAULT_FRIEND_COLOR), GROUP_FRIENDS);

	private final ColorSetting teammateColor = this.add(new ColorSetting(
			"teammate_color", "Teammate Color",
			"Glow, outline, box and name color of teammates while Teammate Mode is Recolor. Overrides the "
					+ "Entity Color.",
			FriendHandling.DEFAULT_TEAMMATE_COLOR), GROUP_FRIENDS);

	/** Last settings signature, to detect setting changes in onTick. */
	private String lastSignature;

	/** Last applied block mesh signature and the pending debounce state. */
	private String lastBlockSignature;
	private String pendingBlockSignature;
	private int pendingBlockTicks;

	/** Last world, to refresh the sections after a world change. */
	private ClientLevel lastLevel;

	public WallhackMod() {
		super(ID, "Wallhack",
				"Shows selected entities, containers and blocks through walls, with optional transparent blocks.",
				ModCategory.RENDER);
	}

	@Override
	public void onEnable() {
		this.refreshRules();
		this.lastSignature = this.settingsSignature();
		this.lastBlockSignature = rules.blockSignature;
		this.pendingBlockSignature = null;
		this.pendingBlockTicks = 0;
		Minecraft client = Minecraft.getInstance();
		this.lastLevel = client.level;
		this.markSectionsDirty(client);
	}

	@Override
	public void onDisable() {
		rules = Rules.INACTIVE;
		this.lastSignature = null;
		this.lastLevel = null;
		this.lastBlockSignature = null;
		this.pendingBlockSignature = null;
		this.pendingBlockTicks = 0;
		WallhackRenderer.clearCache();
		this.markSectionsDirty(Minecraft.getInstance());
	}

	@Override
	public void onTick(Minecraft client) {
		String signature = this.settingsSignature();

		if (!signature.equals(this.lastSignature)) {
			this.lastSignature = signature;
			this.refreshRules();
		}

		String blockKey = rules.blockSignature;

		if (blockKey.equals(this.lastBlockSignature)) {
			this.pendingBlockSignature = null;
			this.pendingBlockTicks = 0;
		} else if (!blockKey.equals(this.pendingBlockSignature)) {
			this.pendingBlockSignature = blockKey;
			this.pendingBlockTicks = MESH_DEBOUNCE_TICKS;
		} else if (--this.pendingBlockTicks <= 0) {
			this.pendingBlockSignature = null;
			this.lastBlockSignature = blockKey;
			this.markSectionsDirty(client);
		}

		if (client.level != this.lastLevel) {
			this.lastLevel = client.level;
			WallhackRenderer.clearCache();
			this.markSectionsDirty(client);
		}

		if (client.level == null) {
			WallhackRenderer.clearCache();
		}
	}

	@Override
	public void onHudRender(GuiGraphics graphics, Minecraft client) {
		WallhackRenderer.renderHud(graphics, client);
	}

	/** Rebuilds the rules snapshot from the current settings. */
	private void refreshRules() {
		String modeValue = this.mode.get();
		boolean entityOverlay = this.entityVisibility.get()
				&& (MODE_ENTITY.equals(modeValue) || MODE_CUSTOM.equals(modeValue));
		boolean blockTransparency = this.blockVisibility.get()
				&& (MODE_BLOCK.equals(modeValue) || MODE_CUSTOM.equals(modeValue));
		boolean outline = MODE_OUTLINE.equals(modeValue);
		double opacityFraction = Math.max(0.0, Math.min(1.0, this.blockOpacity.get() / 100.0));
		float blockAlpha = (float) opacityFraction;
		Set<Block> blocks = Collections.newSetFromMap(new IdentityHashMap<>());

		for (String id : this.selectedBlockList.getEntries()) {
			Block block = resolveBlock(id);

			if (block != null && !block.defaultBlockState().isAir()) {
				blocks.add(block);
			}
		}

		Set<EntityType<?>> entityTypes = Collections.newSetFromMap(new IdentityHashMap<>());

		for (String id : this.customEntityList.getEntries()) {
			EntityType<?> type = resolveEntityType(id);

			if (type != null) {
				entityTypes.add(type);
			}
		}

		boolean blockMesh = blockTransparency && this.selectedBlocksFilter.get() && !blocks.isEmpty()
				&& opacityFraction < 1.0;
		boolean blockSkip = blockMesh && opacityFraction <= 0.0;
		boolean blockAlphaOn = blockMesh && opacityFraction > 0.0;
		boolean entityOutlines = outline && this.entityVisibility.get();
		boolean containerBoxes = this.containersFilter.get() && this.blockVisibility.get()
				&& (outline || blockTransparency);
		boolean blockOutlines = outline && this.blockVisibility.get() && this.selectedBlocksFilter.get();
		String blockSignature = !blockMesh ? "off"
				: (blockSkip ? "skip" : "alpha:" + Math.round(opacityFraction * 100.0)) + "|"
						+ this.selectedBlockList.get();
		String signature = this.settingsSignature();
		rules = new Rules(true, entityOverlay, entityOutlines, blockTransparency, this.throughWalls.get(),
				this.showNames.get(), this.renderDistance.get(), 0xFF000000 | this.entityColor.getRgb(), blockAlpha,
				this.outlineThickness.get(), this.playersFilter.get(), this.hostileFilter.get(),
				this.passiveFilter.get(), this.itemsFilter.get(), this.customEntitiesFilter.get(), entityTypes,
				blocks, blockSkip, blockAlphaOn, containerBoxes, blockOutlines, blockSignature, signature,
				this.friendMode.get(), this.teammateMode.get(), 0xFF000000 | this.friendColor.getRgb(),
				0xFF000000 | this.teammateColor.getRgb());
	}

	private static Block resolveBlock(String id) {
		Identifier identifier = Identifier.tryParse(id);
		return identifier == null ? null : BuiltInRegistries.BLOCK.getValue(identifier);
	}

	private static EntityType<?> resolveEntityType(String id) {
		Identifier identifier = Identifier.tryParse(id);
		return identifier == null ? null : BuiltInRegistries.ENTITY_TYPE.getValue(identifier);
	}

	private static Set<Block> buildContainerBlocks() {
		Set<Block> set = Collections.newSetFromMap(new IdentityHashMap<>());

		for (Block block : BuiltInRegistries.BLOCK) {
			if (isStorageContainer(block)) {
				set.add(block);
			}
		}

		return set;
	}

	/** True for the supported storage container blocks, copper chests included. */
	private static boolean isStorageContainer(Block block) {
		return block instanceof TrappedChestBlock || block instanceof ChestBlock || block instanceof EnderChestBlock
				|| block instanceof BarrelBlock || block instanceof ShulkerBoxBlock || block instanceof DropperBlock
				|| block instanceof DispenserBlock || block instanceof HopperBlock
				|| block instanceof AbstractFurnaceBlock || block instanceof BrewingStandBlock
				|| block instanceof CrafterBlock || block instanceof ChiseledBookShelfBlock
				|| block instanceof DecoratedPotBlock;
	}

	/** All settings that change what Wallhack shows; used to refresh the rules. */
	private String settingsSignature() {
		return String.join("|",
				this.mode.get(),
				Boolean.toString(this.throughWalls.get()),
				Boolean.toString(this.entityVisibility.get()),
				Boolean.toString(this.blockVisibility.get()),
				Double.toString(this.renderDistance.get()),
				Integer.toString(this.entityColor.getRgb()),
				Double.toString(this.blockOpacity.get()),
				Double.toString(this.outlineThickness.get()),
				Boolean.toString(this.showNames.get()),
				Boolean.toString(this.playersFilter.get()),
				Boolean.toString(this.hostileFilter.get()),
				Boolean.toString(this.passiveFilter.get()),
				Boolean.toString(this.itemsFilter.get()),
				Boolean.toString(this.containersFilter.get()),
				Boolean.toString(this.selectedBlocksFilter.get()),
				Boolean.toString(this.customEntitiesFilter.get()),
				this.selectedBlockList.get(),
				this.customEntityList.get(),
				this.friendMode.get(),
				this.teammateMode.get(),
				Integer.toString(this.friendColor.getRgb()),
				Integer.toString(this.teammateColor.getRgb()));
	}

	/**
	 * Marks the loaded sections around the player dirty once, so the game
	 * rebuilds their meshes with the current block transparency rules.
	 */
	private void markSectionsDirty(Minecraft client) {
		ClientLevel level = client.level;
		LocalPlayer player = client.player;

		if (level == null || player == null || client.levelRenderer == null) {
			return;
		}

		int radius = Math.min(client.options.getEffectiveRenderDistance(), 32) + 1;
		Vec3 position = player.position();
		int centerX = SectionPos.blockToSectionCoord(BlockPos.containing(position).getX());
		int centerZ = SectionPos.blockToSectionCoord(BlockPos.containing(position).getZ());
		client.levelRenderer.setSectionRangeDirty(
				centerX - radius, level.getMinSectionY(), centerZ - radius,
				centerX + radius, level.getMaxSectionY(), centerZ + radius);
	}

	// ----- Queries for the renderer and the mixins. -----

	public static boolean isActive() {
		return rules.active;
	}

	/** True when selected entities get the glow and name overlay. */
	public static boolean entityOverlayActive() {
		return rules.entityOverlay;
	}

	/** True when selected blocks render transparent and containers get ghost boxes. */
	public static boolean blockTransparencyActive() {
		return rules.blockTransparency;
	}

	/** True when selected entities get outline boxes and names in Outline mode. */
	public static boolean entityOutlinesActive() {
		return rules.entityOutline;
	}

	public static boolean throughWalls() {
		return rules.throughWalls;
	}

	public static boolean showNames() {
		return rules.showNames;
	}

	public static double renderDistance() {
		return rules.renderDistance;
	}

	/** Entity Color as opaque ARGB. */
	public static int entityColor() {
		return rules.color;
	}

	/**
	 * ARGB color for the entity: Friend Color or Teammate Color in Recolor mode,
	 * else Entity Color.
	 */
	public static int colorForEntity(Entity entity) {
		Rules snapshot = rules;
		int recolor = FriendHandling.colorFor(
				FriendHandling.relationOf(entity, Minecraft.getInstance().player), snapshot.friendMode,
				snapshot.teammateMode, snapshot.friendColor, snapshot.teammateColor);
		return recolor != FriendHandling.NO_RECOLOR ? recolor : snapshot.color;
	}

	/** True when Mark is selected for friends or teammates. */
	public static boolean markEnabled() {
		Rules snapshot = rules;
		return FriendHandling.markEnabled(snapshot.friendMode, snapshot.teammateMode);
	}

	/** The Friend or Teammate tag text for Mark mode, else null. */
	public static String tagFor(Entity entity) {
		Rules snapshot = rules;
		return FriendHandling.tagFor(FriendHandling.relationOf(entity, Minecraft.getInstance().player),
				snapshot.friendMode, snapshot.teammateMode);
	}

	/** Block Opacity, 0.0 to 1.0. */
	public static float blockOpacity() {
		return rules.blockOpacity;
	}

	public static double outlineThickness() {
		return rules.outlineThickness;
	}

	/** True when storage container ghost boxes or outlines belong in this mode. */
	public static boolean containersNeedOverlay() {
		return rules.containerBoxes;
	}

	/** True when selected block outline boxes belong in this mode. */
	public static boolean blocksNeedOutline() {
		return rules.blockOutlines;
	}

	/** True when the block is a storage container target; used by the chunk scan. */
	public static boolean isContainer(BlockState state) {
		return rules.containerBoxes && CONTAINER_BLOCKS.contains(state.getBlock());
	}

	/** True when the block is a Selected Blocks target; used by the chunk scan. */
	public static boolean isSelectedBlock(BlockState state) {
		return rules.blockOutlines && rules.blocks.contains(state.getBlock());
	}

	/** True when the block renders transparent in the translucent chunk layer. */
	public static boolean isTransparentBlock(BlockState state) {
		Rules snapshot = rules;
		return snapshot.blockAlphaOn && !state.isAir() && snapshot.blocks.contains(state.getBlock());
	}

	/** Vertex alpha of a transparent selected block, else 1.0. */
	public static float blockAlphaFor(BlockState state) {
		Rules snapshot = rules;

		if (snapshot.blockAlphaOn && !state.isAir() && snapshot.blocks.contains(state.getBlock())) {
			return snapshot.blockOpacity;
		}

		return 1.0F;
	}

	/** True when a transparent selected block at 0% Opacity skips its model. */
	public static boolean shouldSkipBlockModel(BlockState state) {
		Rules snapshot = rules;
		return snapshot.blockSkip && !state.isAir() && snapshot.blocks.contains(state.getBlock());
	}

	/** Signature of the current settings; used to refresh the target cache. */
	public static String ruleSignature() {
		Rules snapshot = rules;
		return snapshot.active ? snapshot.signature : "";
	}

	/**
	 * True when the entity is a Wallhack target: an enabled target filter
	 * matches its type, it is alive and it is not your own player or the
	 * camera entity.
	 */
	public static boolean isEntityTarget(Entity entity) {
		Rules snapshot = rules;

		if (!snapshot.active || entity == null) {
			return false;
		}

		Minecraft client = Minecraft.getInstance();

		if (client.player == null || client.level == null || entity == client.player
				|| entity == client.getCameraEntity()) {
			return false;
		}

		if (entity.isRemoved() || !entity.isAlive()) {
			return false;
		}

		FriendHandling.Relation relation = FriendHandling.relationOf(entity, client.player);

		if (FriendHandling.isHide(snapshot.friendMode, snapshot.teammateMode, relation)) {
			return false;
		}

		if (snapshot.customEntities && snapshot.customEntityTypes.contains(entity.getType())) {
			return true;
		}

		if (entity instanceof Player) {
			return snapshot.players;
		}

		if (entity instanceof Enemy) {
			return snapshot.hostile;
		}

		if (entity instanceof ItemEntity) {
			return snapshot.items;
		}

		if (entity instanceof LivingEntity) {
			return snapshot.passive;
		}

		return false;
	}

	/** Immutable rules snapshot read by the renderer, the glow hooks and the Indigo workers. */
	private static final class Rules {
		static final Rules INACTIVE = new Rules(false, false, false, false, true, true, 48.0, 0xFF5EEAD4,
				0.4F, 2.0, false, false, false, false, false, Set.of(), Set.of(), false, false, false, false,
				"off", "", FriendHandling.MODE_OFF, FriendHandling.MODE_OFF,
				FriendHandling.DEFAULT_FRIEND_COLOR & 0xFFFFFF, FriendHandling.DEFAULT_TEAMMATE_COLOR & 0xFFFFFF);

		final boolean active;
		final boolean entityOverlay;
		final boolean entityOutline;
		final boolean blockTransparency;
		final boolean throughWalls;
		final boolean showNames;
		final double renderDistance;
		final int color;
		final float blockOpacity;
		final double outlineThickness;
		final boolean players;
		final boolean hostile;
		final boolean passive;
		final boolean items;
		final boolean customEntities;
		final Set<EntityType<?>> customEntityTypes;
		final Set<Block> blocks;
		final boolean blockSkip;
		final boolean blockAlphaOn;
		final boolean containerBoxes;
		final boolean blockOutlines;
		final String blockSignature;
		final String signature;
		final String friendMode;
		final String teammateMode;
		final int friendColor;
		final int teammateColor;

		Rules(boolean active, boolean entityOverlay, boolean entityOutline, boolean blockTransparency,
				boolean throughWalls, boolean showNames, double renderDistance, int color, float blockOpacity,
				double outlineThickness, boolean players, boolean hostile, boolean passive, boolean items,
				boolean customEntities, Set<EntityType<?>> customEntityTypes, Set<Block> blocks, boolean blockSkip,
				boolean blockAlphaOn, boolean containerBoxes, boolean blockOutlines, String blockSignature,
				String signature, String friendMode, String teammateMode, int friendColor, int teammateColor) {
			this.active = active;
			this.entityOverlay = entityOverlay;
			this.entityOutline = entityOutline;
			this.blockTransparency = blockTransparency;
			this.throughWalls = throughWalls;
			this.showNames = showNames;
			this.renderDistance = renderDistance;
			this.color = color;
			this.blockOpacity = blockOpacity;
			this.outlineThickness = outlineThickness;
			this.players = players;
			this.hostile = hostile;
			this.passive = passive;
			this.items = items;
			this.customEntities = customEntities;
			this.customEntityTypes = customEntityTypes;
			this.blocks = blocks;
			this.blockSkip = blockSkip;
			this.blockAlphaOn = blockAlphaOn;
			this.containerBoxes = containerBoxes;
			this.blockOutlines = blockOutlines;
			this.blockSignature = blockSignature;
			this.signature = signature;
			this.friendMode = friendMode;
			this.teammateMode = teammateMode;
			this.friendColor = friendColor;
			this.teammateColor = teammateColor;
		}
	}
}
