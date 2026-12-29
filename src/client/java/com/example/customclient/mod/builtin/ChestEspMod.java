package com.example.customclient.mod.builtin;

import java.util.List;

import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.render.ChestEspRenderer;
import com.example.customclient.setting.BooleanSetting;
import com.example.customclient.setting.ColorSetting;
import com.example.customclient.setting.ModeSetting;
import com.example.customclient.setting.ModuleEnabledSetting;
import com.example.customclient.setting.NumberSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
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

/**
 * Render mod: ChestESP. Highlights storage containers in the world: normal
 * chests (including copper chests), trapped chests, ender chests, barrels,
 * shulker boxes, dispensers, droppers, hoppers, furnaces and the other
 * supported containers (brewing stands, crafters, chiseled bookshelves and
 * decorated pots). Every container type has its own filter switch, and the
 * box, silhouette and glow use the container color. This mod holds the
 * settings, sorts each container block into its type and gives it its color;
 * {@link ChestEspRenderer} finds the containers and draws the markers.
 *
 * <p>Modes:
 * <ul>
 * <li><b>Box</b>: a screen-aligned rectangle around the projected shape of the
 * container, with a fill and a border.</li>
 * <li><b>Outline</b>: the outline of the projected shape silhouette, with a
 * fill.</li>
 * <li><b>Glow</b>: a glowing world-space box with a bright border and a
 * translucent fill, drawn through the vanilla gizmo pipeline.</li>
 * </ul>
 *
 * <p>Box, Outline and the labels are drawn in the HUD layer above the world
 * with the same camera projection as Entity ESP and ItemESP. With Through
 * Walls OFF a block sight test hides containers that blocks cover, Glow mode
 * included. Show Container Name adds the container name above the container,
 * for example Chest, Large Chest or Red Shulker Box. Opened State adds an
 * inner marker and the note (Open) to containers that are open; it works for
 * chests, trapped chests, copper chests, ender chests, barrels and shulker
 * boxes, the containers with a reliable open state. Connected double chests
 * are drawn as one container with the shape of both halves.
 *
 * <p>Colors: Normal Chest Color, Trapped Chest Color, Ender Chest Color,
 * Barrel Color, Shulker Box Color, Dispenser Color, Dropper Color, Hopper
 * Color, Furnace Color and Other Container Color. Every filtered container
 * type has its own color; Other Container Color covers the other supported
 * containers (brewing stands, crafters, chiseled bookshelves and decorated
 * pots).
 *
 * <p>ChestESP is a client-side visual only. It does not change block
 * interaction, container contents or what the game or a server sends, and some
 * multiplayer servers do not allow client-side ESP in their rules; use it only
 * where it is permitted.
 */
public final class ChestEspMod extends ClientMod {
	public static final String ID = "chestesp";

	public static final String MODE_BOX = "Box";
	public static final String MODE_OUTLINE = "Outline";
	public static final String MODE_GLOW = "Glow";

	private static final String GROUP_GENERAL = "General";
	private static final String GROUP_FILTERS = "Container Filters";
	private static final String GROUP_VISUAL = "Visual";
	private static final String GROUP_COLORS = "Colors";

	/** The supported container types, each with its own filter switch. */
	public enum ContainerKind {
		NORMAL_CHEST,
		TRAPPED_CHEST,
		ENDER_CHEST,
		BARREL,
		SHULKER_BOX,
		DISPENSER,
		DROPPER,
		HOPPER,
		FURNACE,
		OTHER
	}

	/** The registered instance; the renderer reads the settings from it. */
	private static ChestEspMod instance;

	private final ModuleEnabledSetting enabled = this.add(new ModuleEnabledSetting(
			"enabled", "Enable ChestESP",
			"ON: ChestESP marks the selected storage containers. OFF: nothing is drawn.",
			this::isEnabled, this::setEnabled), GROUP_GENERAL);

	// ----- General settings. -----

	private final NumberSetting renderDistance = this.add(new NumberSetting(
			"render_distance", "Render Distance",
			"Maximum distance between the camera and a container for ChestESP to draw it. Containers farther "
					+ "away are skipped.",
			8.0, 256.0, 4.0, 64.0, "m"), GROUP_GENERAL);

	private final BooleanSetting throughWalls = this.add(new BooleanSetting(
			"through_walls", "Through Walls",
			"ON: markers show through solid blocks. OFF: blocks hide the markers.",
			true), GROUP_GENERAL);

	private final BooleanSetting showName = this.add(new BooleanSetting(
			"show_name", "Show Container Name",
			"ON: show the container name above each marked container, for example Chest, Large Chest or "
					+ "Barrel. Works in every mode.",
			true), GROUP_GENERAL);

	private final BooleanSetting openedState = this.add(new BooleanSetting(
			"opened_state", "Opened State",
			"ON: opened containers get an inner marker and the note (Open). Reliable for chests, trapped "
					+ "chests, copper chests, ender chests, barrels and shulker boxes.",
			true), GROUP_GENERAL);

	// ----- Container filters. -----

	private final BooleanSetting normalChests = this.add(new BooleanSetting(
			"normal_chests", "Normal Chests",
			"ON: mark normal chests and copper chests, single and double.",
			true), GROUP_FILTERS);

	private final BooleanSetting trappedChests = this.add(new BooleanSetting(
			"trapped_chests", "Trapped Chests",
			"ON: mark trapped chests, single and double.",
			true), GROUP_FILTERS);

	private final BooleanSetting enderChests = this.add(new BooleanSetting(
			"ender_chests", "Ender Chests",
			"ON: mark ender chests.",
			true), GROUP_FILTERS);

	private final BooleanSetting barrels = this.add(new BooleanSetting(
			"barrels", "Barrels",
			"ON: mark barrels.",
			true), GROUP_FILTERS);

	private final BooleanSetting shulkerBoxes = this.add(new BooleanSetting(
			"shulker_boxes", "Shulker Boxes",
			"ON: mark shulker boxes of every color.",
			true), GROUP_FILTERS);

	private final BooleanSetting dispensers = this.add(new BooleanSetting(
			"dispensers", "Dispensers",
			"ON: mark dispensers.",
			true), GROUP_FILTERS);

	private final BooleanSetting droppers = this.add(new BooleanSetting(
			"droppers", "Droppers",
			"ON: mark droppers.",
			true), GROUP_FILTERS);

	private final BooleanSetting hoppers = this.add(new BooleanSetting(
			"hoppers", "Hoppers",
			"ON: mark hoppers.",
			true), GROUP_FILTERS);

	private final BooleanSetting furnaces = this.add(new BooleanSetting(
			"furnaces", "Furnaces",
			"ON: mark furnaces, blast furnaces and smokers.",
			true), GROUP_FILTERS);

	private final BooleanSetting otherContainers = this.add(new BooleanSetting(
			"other_containers", "Other Supported Containers",
			"ON: mark brewing stands, crafters, chiseled bookshelves and decorated pots.",
			true), GROUP_FILTERS);

	// ----- Visual settings. -----

	private final ModeSetting mode = this.add(new ModeSetting(
			"mode", "Render Mode",
			"Box: screen box around the container with an optional fill. Outline: outline of the projected "
					+ "container silhouette. Glow: glowing world box with a bright border and a translucent "
					+ "fill. Show Container Name adds the label to every mode.",
			List.of(MODE_BOX, MODE_OUTLINE, MODE_GLOW), MODE_BOX), GROUP_VISUAL);

	private final NumberSetting outlineThickness = this.add(new NumberSetting(
			"outline_thickness", "Outline Thickness",
			"Line width in pixels of boxes, silhouette outlines and the glow border.",
			1.0, 8.0, 0.5, 2.0, " px"), GROUP_VISUAL);

	private final NumberSetting boxOpacity = this.add(new NumberSetting(
			"box_opacity", "Box Opacity",
			"Fill opacity of the box interior and of the glow fill. 0% draws no fill; only the border shows.",
			0.0, 100.0, 5.0, 15.0, "%"), GROUP_VISUAL);

	private final NumberSetting backgroundOpacity = this.add(new NumberSetting(
			"background_opacity", "Background Opacity",
			"Opacity of the dark background behind labels. 0% draws no background.",
			0.0, 100.0, 5.0, 50.0, "%"), GROUP_VISUAL);

	// ----- Colors. -----

	private final ColorSetting normalChestColor = this.add(new ColorSetting(
			"normal_chest_color", "Normal Chest Color",
			"Color of normal chests: chests and copper chests, single and double.",
			0xFFB020), GROUP_COLORS);

	private final ColorSetting trappedChestColor = this.add(new ColorSetting(
			"trapped_chest_color", "Trapped Chest Color",
			"Color of trapped chests.",
			0xFF4D4D), GROUP_COLORS);

	private final ColorSetting enderChestColor = this.add(new ColorSetting(
			"ender_chest_color", "Ender Chest Color",
			"Color of ender chests.",
			0xB266FF), GROUP_COLORS);

	private final ColorSetting barrelColor = this.add(new ColorSetting(
			"barrel_color", "Barrel Color",
			"Color of barrels.",
			0xA3E635), GROUP_COLORS);

	private final ColorSetting shulkerBoxColor = this.add(new ColorSetting(
			"shulker_box_color", "Shulker Box Color",
			"Color of shulker boxes of every color.",
			0xFF66CC), GROUP_COLORS);

	private final ColorSetting dispenserColor = this.add(new ColorSetting(
			"dispenser_color", "Dispenser Color",
			"Color of dispensers.",
			0x60A5FA), GROUP_COLORS);

	private final ColorSetting dropperColor = this.add(new ColorSetting(
			"dropper_color", "Dropper Color",
			"Color of droppers.",
			0x34D399), GROUP_COLORS);

	private final ColorSetting hopperColor = this.add(new ColorSetting(
			"hopper_color", "Hopper Color",
			"Color of hoppers.",
			0x94A3B8), GROUP_COLORS);

	private final ColorSetting furnaceColor = this.add(new ColorSetting(
			"furnace_color", "Furnace Color",
			"Color of furnaces, blast furnaces and smokers.",
			0xFDE047), GROUP_COLORS);

	private final ColorSetting otherContainerColor = this.add(new ColorSetting(
			"other_container_color", "Other Container Color",
			"Color of the other supported containers: brewing stands, crafters, chiseled bookshelves and decorated "
					+ "pots.",
			0x38BDF8), GROUP_COLORS);

	public ChestEspMod() {
		super(ID, "ChestESP",
				"Highlights chests, barrels, shulker boxes and other storage containers with boxes, outlines, "
						+ "glow and names, also through walls.",
				ModCategory.RENDER);
		instance = this;
	}

	/**
	 * The mod when it is on, or null when ChestESP draws nothing.
	 */
	public static ChestEspMod active() {
		ChestEspMod mod = instance;
		return mod != null && mod.isEnabled() ? mod : null;
	}

	@Override
	public void onDisable() {
		ChestEspRenderer.clearFrameCache();
		ChestEspRenderer.clearNameCache();
	}

	@Override
	public void onTick(Minecraft client) {
		if (client == null || client.level == null) {
			ChestEspRenderer.clearFrameCache();
		}
	}

	@Override
	public void onHudRender(GuiGraphics graphics, Minecraft client) {
		ChestEspRenderer.renderHud(graphics, client, this);
	}

	// ----- Container types and filters. -----

	/**
	 * The container type of a block, or null when the block is not a supported
	 * container. Copper chests count as normal chests, and every shulker box
	 * color counts as a shulker box.
	 */
	public static ContainerKind kindOf(Block block) {
		if (block instanceof TrappedChestBlock) {
			return ContainerKind.TRAPPED_CHEST;
		}

		if (block instanceof ChestBlock) {
			return ContainerKind.NORMAL_CHEST;
		}

		if (block instanceof EnderChestBlock) {
			return ContainerKind.ENDER_CHEST;
		}

		if (block instanceof BarrelBlock) {
			return ContainerKind.BARREL;
		}

		if (block instanceof ShulkerBoxBlock) {
			return ContainerKind.SHULKER_BOX;
		}

		if (block instanceof DropperBlock) {
			return ContainerKind.DROPPER;
		}

		if (block instanceof DispenserBlock) {
			return ContainerKind.DISPENSER;
		}

		if (block instanceof HopperBlock) {
			return ContainerKind.HOPPER;
		}

		if (block instanceof AbstractFurnaceBlock) {
			return ContainerKind.FURNACE;
		}

		if (block instanceof BrewingStandBlock || block instanceof CrafterBlock
				|| block instanceof ChiseledBookShelfBlock || block instanceof DecoratedPotBlock) {
			return ContainerKind.OTHER;
		}

		return null;
	}

	/** The container type of a block state, or null when it is not a container. */
	public static ContainerKind kindOf(BlockState state) {
		return state == null ? null : kindOf(state.getBlock());
	}

	/** True when the filter switch of the container type is ON. */
	public boolean isKindEnabled(ContainerKind kind) {
		return switch (kind) {
			case NORMAL_CHEST -> this.normalChests.get();
			case TRAPPED_CHEST -> this.trappedChests.get();
			case ENDER_CHEST -> this.enderChests.get();
			case BARREL -> this.barrels.get();
			case SHULKER_BOX -> this.shulkerBoxes.get();
			case DISPENSER -> this.dispensers.get();
			case DROPPER -> this.droppers.get();
			case HOPPER -> this.hoppers.get();
			case FURNACE -> this.furnaces.get();
			case OTHER -> this.otherContainers.get();
		};
	}

	/**
	 * The opaque ARGB color of a container type. Every filtered container type
	 * has its own color; the other supported containers use the Other Container
	 * Color.
	 */
	public int colorFor(ContainerKind kind) {
		return switch (kind) {
			case NORMAL_CHEST -> this.normalChestColor.getArgb();
			case TRAPPED_CHEST -> this.trappedChestColor.getArgb();
			case ENDER_CHEST -> this.enderChestColor.getArgb();
			case BARREL -> this.barrelColor.getArgb();
			case SHULKER_BOX -> this.shulkerBoxColor.getArgb();
			case DISPENSER -> this.dispenserColor.getArgb();
			case DROPPER -> this.dropperColor.getArgb();
			case HOPPER -> this.hopperColor.getArgb();
			case FURNACE -> this.furnaceColor.getArgb();
			case OTHER -> this.otherContainerColor.getArgb();
		};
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

	public boolean showName() {
		return this.showName.get();
	}

	public boolean openedState() {
		return this.openedState.get();
	}

	public double outlineThickness() {
		return this.outlineThickness.get();
	}

	/** Box fill opacity as a fraction from 0.0 to 1.0. */
	public double boxOpacity() {
		return this.boxOpacity.get() / 100.0;
	}

	/** Label background opacity as a fraction from 0.0 to 1.0. */
	public double backgroundOpacity() {
		return this.backgroundOpacity.get() / 100.0;
	}
}
