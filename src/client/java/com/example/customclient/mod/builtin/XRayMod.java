package com.example.customclient.mod.builtin;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

import com.example.customclient.mod.ClientMod;
import com.example.customclient.render.XRayRenderer;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.setting.BlockListSetting;
import com.example.customclient.setting.BlockSelectionSetting;
import com.example.customclient.setting.BooleanSetting;
import com.example.customclient.setting.ColorSetting;
import com.example.customclient.setting.ModeSetting;
import com.example.customclient.setting.ModuleEnabledSetting;
import com.example.customclient.setting.NumberSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Render mod: XRay. Shows selected blocks, such as ores, through the terrain:
 * the blocks that are not selected become invisible, transparent or stay as
 * cave walls, depending on the mode and toggles. XRay changes the chunk mesh
 * only: block states, collisions and mining stay exactly as they are.
 *
 * <p>Modes:
 * <ul>
 * <li><b>Hide</b>: blocks that are not selected are not rendered.</li>
 * <li><b>Transparent</b>: blocks that are not selected are rendered in the
 * translucent layer with the Opacity setting.</li>
 * <li><b>Highlight</b>: blocks that are not selected are hidden and selected
 * blocks get a colored highlight box with a fill and a border.</li>
 * <li><b>Outline</b>: blocks that are not selected are hidden and selected
 * blocks get a colored wireframe outline.</li>
 * <li><b>Custom</b>: combines the rules: blocks that are not selected are
 * transparent while Opacity is below 100% and hidden at 100%, and the
 * highlight overlay follows the Ore Highlight switch.</li>
 * </ul>
 *
 * <p>The selected blocks are the blocks of the enabled filters in the Block
 * Selection list plus the blocks of the Custom Block List while the Custom
 * Blocks filter is on. With Cave Visibility ON, hidden blocks keep the faces
 * that border air, so caves and cave openings stay visible. Show All Selected
 * Blocks ON draws every face of a selected block, also faces that touch
 * hidden blocks, so fully buried ores show; OFF keeps the normal face culling.
 *
 * <p>Rendering hooks:
 * <ul>
 * <li>{@code SectionCompilerXRayMixin} changes the chunk mesh build: it skips
 * hidden models, fluids and block entities, sends transparent hidden blocks to
 * the translucent layer and stops hidden blocks from marking chunk sections
 * opaque.</li>
 * <li>{@code BlockXRayMixin} keeps the faces of selected blocks next to hidden
 * blocks while Show All Selected Blocks is ON.</li>
 * <li>{@code IndigoTerrainRenderContextXRayMixin} skips hidden models with the
 * invisible style inside the Fabric Indigo terrain renderer,
 * {@code IndigoBlockRenderInfoXRayMixin} sends transparent hidden blocks to
 * the translucent layer there and {@code IndigoAbstractTerrainRenderContextXRayMixin}
 * writes the Opacity into the vertex alpha of their quads.</li>
 * <li>{@code ModelBlockRendererXRayMixin} writes the Opacity into the vertex
 * alpha of transparent hidden blocks on the vanilla model renderer path.</li>
 * <li>{@code XRayRenderer} draws the highlight and outline boxes through the
 * vanilla gizmo pipeline of {@code LevelRendererEspMixin}.</li>
 * </ul>
 *
 * <p>When XRay turns on or off, or a mesh setting changes, the loaded chunk
 * sections around the player are marked dirty once, so the game rebuilds them
 * with the new rules in its normal section compile queue. The mesh signature
 * comes from the effective mesh rules, so mode switches that keep the same
 * hidden-block style and Opacity changes outside the transparent styles never
 * mark sections dirty, and fast changes such as dragging the Opacity slider
 * are collected and rebuilt once. Pure overlay settings (Ore Highlight,
 * Highlight Color, Render Distance) never mark sections dirty. Chunks that
 * load later use the current rules directly.
 */
public final class XRayMod extends ClientMod {
	public static final String ID = "xray";

	public static final String MODE_TRANSPARENT = "Transparent";
	public static final String MODE_HIDE = "Hide";
	public static final String MODE_HIGHLIGHT = "Highlight";
	public static final String MODE_OUTLINE = "Outline";
	public static final String MODE_CUSTOM = "Custom";

	private static final String GROUP_GENERAL = "General";
	private static final String GROUP_SELECTION = "Block Selection";

	/** The registered instance; the renderer reads the overlay settings from it. */
	private static XRayMod instance;

	/** Current mesh rules, read by the mixins from the render and worker threads. */
	private static volatile RuleSnapshot rules = RuleSnapshot.INACTIVE;

	private final ModuleEnabledSetting enabled = this.add(new ModuleEnabledSetting(
			"enabled", "Enable XRay",
			"ON: XRay applies the block visibility rules. OFF: normal block rendering returns at once.",
			this::isEnabled, this::setEnabled), GROUP_GENERAL);

	private final ModeSetting mode = this.add(new ModeSetting(
			"mode", "XRay Mode",
			"Hide: blocks that are not selected are not rendered. Transparent: they are rendered with the Opacity "
					+ "setting. Highlight: they are hidden and selected blocks get a colored highlight box. Outline: "
					+ "they are hidden and selected blocks get a colored wireframe outline. Custom: combines the "
					+ "rules, with transparent blocks below 100% Opacity and highlight boxes while Ore Highlight is on.",
			List.of(MODE_TRANSPARENT, MODE_HIDE, MODE_HIGHLIGHT, MODE_OUTLINE, MODE_CUSTOM), MODE_HIDE),
			GROUP_GENERAL);

	private final NumberSetting opacity = this.add(new NumberSetting(
			"opacity", "Opacity",
			"Transparency of blocks that are not selected in Transparent mode and in Custom mode while below 100%. "
					+ "0% hides them; 100% makes them fully opaque.",
			0.0, 100.0, 5.0, 40.0, "%"), GROUP_GENERAL);

	private final BooleanSetting oreHighlight = this.add(new BooleanSetting(
			"ore_highlight", "Ore Highlight",
			"ON: selected blocks get a highlight box in the Highlight Color, also through walls while Show All "
					+ "Selected Blocks is on. Highlight mode always shows the boxes.",
			true), GROUP_GENERAL);

	private final ColorSetting highlightColor = this.add(new ColorSetting(
			"highlight_color", "Highlight Color",
			"Color of the highlight boxes and outlines around selected blocks.",
			0x38BDF8), GROUP_GENERAL);

	private final NumberSetting renderDistance = this.add(new NumberSetting(
			"render_distance", "Render Distance",
			"Maximum distance between the camera and a selected block for XRay to draw its highlight or outline.",
			8.0, 128.0, 4.0, 48.0, "m"), GROUP_GENERAL);

	private final BooleanSetting showAllSelectedBlocks = this.add(new BooleanSetting(
			"show_all_selected_blocks", "Show All Selected Blocks",
			"ON: selected blocks render every face, also faces that touch hidden blocks, so fully buried ores show "
					+ "through walls and overlays stay on top. OFF: selected blocks keep the normal face culling.",
			true), GROUP_GENERAL);

	private final BooleanSetting caveVisibility = this.add(new BooleanSetting(
			"cave_visibility", "Cave Visibility",
			"ON: hidden blocks keep the faces that border air, so caves and cave openings stay visible. OFF: hidden "
					+ "blocks are fully invisible.",
			false), GROUP_GENERAL);

	private final BlockSelectionSetting blockSelection = this.add(new BlockSelectionSetting(
			"block_selection", "Block Selection",
			"Visible block types. Left-click to open the list and toggle the ore filters and the Custom Blocks "
					+ "filter. Left-click a custom block to remove it. The Emerald, Redstone, Lapis, Coal and Copper "
					+ "Ore filters also include their deepslate variants.",
			BlockSelectionSetting.allEnabledValue()), GROUP_SELECTION);

	private final BlockListSetting customBlockList = this.add(new BlockListSetting(
			"custom_block_list", "Custom Block List",
			"Extra block types that stay visible while the Custom Blocks filter is on. Left-click to open the block "
					+ "selection list and add a block ID, or remove entries there.",
			""), GROUP_SELECTION);

	/** Ticks a mesh setting must stay unchanged before the sections rebuild. */
	private static final int MESH_DEBOUNCE_TICKS = 4;

	/** Last applied mesh signature, to detect setting changes in onTick. */
	private String lastMeshSignature;

	/** Pending mesh signature while a setting changes, and its countdown. */
	private String pendingMeshSignature;
	private int pendingMeshTicks;

	/** Last world, to refresh the sections after a world change. */
	private ClientLevel lastLevel;

	public XRayMod() {
		super(ID, "XRay",
				"Shows selected ores and blocks through the terrain in Hide, Transparent, Highlight, Outline or Custom mode.",
				ModCategory.RENDER);
		instance = this;
	}

	/** The mod when it is on, or null when XRay changes nothing. */
	public static XRayMod active() {
		XRayMod mod = instance;
		return mod != null && mod.isEnabled() ? mod : null;
	}

	// ----- Lifecycle. -----

	@Override
	public void onEnable() {
		this.refreshRules();
		this.lastMeshSignature = this.meshSignature();
		this.pendingMeshSignature = null;
		this.pendingMeshTicks = 0;
		Minecraft client = Minecraft.getInstance();
		this.lastLevel = client.level;
		this.markSectionsDirty(client);
	}

	@Override
	public void onDisable() {
		rules = RuleSnapshot.INACTIVE;
		this.lastMeshSignature = null;
		this.lastLevel = null;
		this.pendingMeshSignature = null;
		this.pendingMeshTicks = 0;
		XRayRenderer.clearCache();
		this.markSectionsDirty(Minecraft.getInstance());
	}

	@Override
	public void onTick(Minecraft client) {
		String signature = this.meshSignature();

		if (signature.equals(this.lastMeshSignature)) {
			this.pendingMeshSignature = null;
			this.pendingMeshTicks = 0;
		} else if (!signature.equals(this.pendingMeshSignature)) {
			// The setting changed: wait for it to settle, then rebuild once.
			this.pendingMeshSignature = signature;
			this.pendingMeshTicks = MESH_DEBOUNCE_TICKS;
		} else if (--this.pendingMeshTicks <= 0) {
			this.pendingMeshSignature = null;
			this.lastMeshSignature = signature;
			this.refreshRules();
			this.markSectionsDirty(client);
		}

		if (client.level != this.lastLevel) {
			this.lastLevel = client.level;
			XRayRenderer.clearCache();
			this.markSectionsDirty(client);
		}

		if (client.level == null) {
			XRayRenderer.clearCache();
		}
	}

	/**
	 * Rebuilds the mesh rules from the current settings: selected blocks,
	 * opacity, hidden block style and the through-walls switch.
	 */
	private void refreshRules() {
		float opacityFraction = (float) Math.max(0.0, Math.min(1.0, this.opacity.get() / 100.0));
		boolean showAll = this.showAllSelectedBlocks.get();
		HiddenStyle style = this.effectiveStyle();

		Set<Block> selected = Collections.newSetFromMap(new IdentityHashMap<>());

		for (BlockSelectionSetting.Filter filter : BlockSelectionSetting.Filter.values()) {
			if (!this.blockSelection.isEnabled(filter)) {
				continue;
			}

			if (filter == BlockSelectionSetting.Filter.CUSTOM) {
				for (String id : this.customBlockList.getEntries()) {
					addBlock(selected, id);
				}
			} else {
				for (String id : filter.blockIds()) {
					addBlock(selected, id);
				}
			}
		}

		rules = new RuleSnapshot(true, style, opacityFraction, showAll, selected, this.meshSignature());
	}

	private static void addBlock(Set<Block> selected, String id) {
		Identifier identifier = Identifier.tryParse(id);

		if (identifier == null) {
			return;
		}

		Block block = BuiltInRegistries.BLOCK.getValue(identifier);

		if (block != null && !block.defaultBlockState().isAir()) {
			selected.add(block);
		}
	}

	/**
	 * How hidden blocks render with the current mode, Opacity and Cave
	 * Visibility settings. Hide, Highlight and Outline share one hidden-block
	 * style; the mode only changes the overlay in the renderer.
	 */
	private HiddenStyle effectiveStyle() {
		String modeValue = this.mode.get();
		double opacityPercent = this.opacity.get();
		boolean cave = this.caveVisibility.get();

		if (MODE_TRANSPARENT.equals(modeValue)) {
			if (opacityPercent >= 100.0) {
				return HiddenStyle.OPAQUE;
			}

			return opacityPercent <= 0.0 ? HiddenStyle.INVISIBLE : HiddenStyle.ALPHA;
		}

		if (MODE_CUSTOM.equals(modeValue)) {
			if (opacityPercent >= 100.0) {
				return cave ? HiddenStyle.CAVE_SHELL : HiddenStyle.INVISIBLE;
			}

			return opacityPercent <= 0.0 ? HiddenStyle.INVISIBLE : HiddenStyle.ALPHA;
		}

		return cave ? HiddenStyle.CAVE_SHELL : HiddenStyle.INVISIBLE;
	}

	/**
	 * Signature of the effective mesh rules: hidden block style, Opacity (only
	 * with the transparent style), Show All Selected Blocks, the enabled
	 * filters and the custom block list (only while the Custom Blocks filter is
	 * on). Overlay-only settings (Ore Highlight, Highlight Color, Render
	 * Distance) and mode switches that keep the same hidden block style are not
	 * part of it, so they never mark chunk sections dirty.
	 */
	private String meshSignature() {
		HiddenStyle style = this.effectiveStyle();
		String alpha = style == HiddenStyle.ALPHA
				? Integer.toString((int) Math.round(this.opacity.get()))
				: "-";
		String custom = this.blockSelection.isEnabled(BlockSelectionSetting.Filter.CUSTOM)
				? this.customBlockList.get()
				: "";
		return style.name() + "|" + alpha + "|" + this.showAllSelectedBlocks.get() + "|"
				+ this.blockSelection.get() + "|" + custom;
	}

	/**
	 * Marks the loaded sections around the player dirty once, so the game
	 * rebuilds their meshes with the current rules. Sections outside the view
	 * area and missing chunks are skipped by the level renderer itself.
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

	// ----- Hooks for the mixins. -----

	/**
	 * True when the block is not selected and XRay hides it, transparently or
	 * as a cave shell. Air is never hidden.
	 */
	public static boolean isHidden(BlockState state) {
		RuleSnapshot snapshot = rules;
		return snapshot.active && !state.isAir() && !snapshot.selected.contains(state.getBlock());
	}

	/** True when XRay is on and the block is selected: it stays visible. */
	public static boolean isSelected(BlockState state) {
		RuleSnapshot snapshot = rules;
		return snapshot.active && snapshot.selected.contains(state.getBlock());
	}

	/**
	 * True when the block model belongs in the chunk mesh: every selected or
	 * visible block, and hidden blocks in the cave shell, transparent and
	 * opaque styles. Hidden blocks with the invisible style skip their model.
	 */
	public static boolean shouldRenderModel(BlockState state) {
		RuleSnapshot snapshot = rules;

		if (!snapshot.active || state.isAir() || snapshot.selected.contains(state.getBlock())) {
			return true;
		}

		return snapshot.style != HiddenStyle.INVISIBLE;
	}

	/** True when the block is hidden and rendered transparently in the translucent layer. */
	public static boolean isAlphaHidden(BlockState state) {
		return isAlphaHidden(rules, state);
	}

	private static boolean isAlphaHidden(RuleSnapshot snapshot, BlockState state) {
		return snapshot.active && snapshot.style == HiddenStyle.ALPHA && !state.isAir()
				&& !snapshot.selected.contains(state.getBlock());
	}

	/** Chunk layer for the vanilla model path: transparent hidden blocks use the translucent layer. */
	public static ChunkSectionLayer renderLayer(BlockState state) {
		return isAlphaHidden(state) ? ChunkSectionLayer.TRANSLUCENT : ItemBlockRenderTypes.getChunkRenderType(state);
	}

	/** Vertex alpha for the chunk mesh: the Opacity of transparent hidden blocks, else 1.0. */
	public static float alphaFor(BlockState state) {
		RuleSnapshot snapshot = rules;
		return isAlphaHidden(snapshot, state) ? snapshot.opacity : 1.0F;
	}

	/**
	 * True when a face of a selected block next to a hidden block must render:
	 * Show All Selected Blocks is ON. Called for the selected block faces that
	 * the vanilla face culling would drop because the hidden neighbor still has
	 * its full occlusion shape.
	 */
	public static boolean forceRenderSelectedFace(BlockState state, BlockState neighbor) {
		RuleSnapshot snapshot = rules;

		if (!snapshot.active || !snapshot.showAll || state.isAir() || neighbor.isAir()) {
			return false;
		}

		return snapshot.selected.contains(state.getBlock()) && !snapshot.selected.contains(neighbor.getBlock());
	}

	/** Signature of the active mesh rules; used to refresh the overlay target cache. */
	public static String ruleSignature() {
		RuleSnapshot snapshot = rules;
		return snapshot.active ? snapshot.signature : "";
	}

	// ----- Overlay values for the renderer. -----

	public String mode() {
		return this.mode.get();
	}

	public boolean oreHighlight() {
		return this.oreHighlight.get();
	}

	/** Highlight color as 0xRRGGBB. */
	public int highlightColorRgb() {
		return this.highlightColor.getRgb();
	}

	public double renderDistance() {
		return this.renderDistance.get();
	}

	public boolean showAllSelectedBlocks() {
		return this.showAllSelectedBlocks.get();
	}

	/** How hidden blocks are rendered in the chunk mesh. */
	private enum HiddenStyle {
		/** Hidden blocks are not rendered. */
		INVISIBLE,
		/** Hidden blocks render the faces that border air, so caves stay visible. */
		CAVE_SHELL,
		/** Hidden blocks render in the translucent layer with the Opacity alpha. */
		ALPHA,
		/** Hidden blocks render normally, like in vanilla (Transparent mode at 100%). */
		OPAQUE
	}

	/** Immutable mesh rules read by the mixins without locks. */
	private static final class RuleSnapshot {
		static final RuleSnapshot INACTIVE = new RuleSnapshot(false, HiddenStyle.INVISIBLE, 1.0F, false, Set.of(), "");

		final boolean active;
		final HiddenStyle style;
		final float opacity;
		final boolean showAll;
		final Set<Block> selected;
		final String signature;

		RuleSnapshot(boolean active, HiddenStyle style, float opacity, boolean showAll, Set<Block> selected,
				String signature) {
			this.active = active;
			this.style = style;
			this.opacity = opacity;
			this.showAll = showAll;
			this.selected = selected;
			this.signature = signature;
		}
	}
}
