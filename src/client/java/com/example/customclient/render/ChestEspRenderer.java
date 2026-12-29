package com.example.customclient.render;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.example.customclient.mixin.GameRendererAccessor;
import com.example.customclient.mod.builtin.ChestEspMod;
import com.example.customclient.mod.builtin.ChestEspMod.ContainerKind;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.gizmos.GizmoProperties;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.LidBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.chunk.ChunkSource;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Draws the ChestESP markers for {@link ChestEspMod}.
 *
 * <p>Containers are found through the block entities of the loaded chunks in
 * the render distance around the camera: unloaded chunks are skipped, no chunk
 * is loaded for the scan, and every container block has a block entity, so no
 * block is scanned one by one. The scan runs in the render frame, so placed,
 * broken and moved containers and block entity changes show up at once, and a
 * container from an unloaded chunk or a removed block entity is never drawn.
 *
 * <p>The box of a container comes from the outline shape of the block
 * ({@code BlockState.getShape}), so chests, brewing stands, decorated pots and
 * open shulker boxes use their real shape instead of a full cube; a hopper
 * box covers its full block because its funnel shape spans the whole block.
 * A connected double chest is found with the chest type and the connected
 * chest position; both halves are drawn as one box around both shapes and
 * every other half is skipped, so the chest never appears twice or drops out
 * at the render distance edge.
 *
 * <p>Box, Outline and the labels are drawn in the HUD layer above the world,
 * like Entity ESP and ItemESP, and share their projection and drawing helpers
 * ({@link EspRenderer}). Glow mode adds a glowing world-space cuboid with a
 * translucent fill and a bright border to the vanilla gizmo collector of the
 * level renderer (see {@code LevelRendererEspMixin}); with Through Walls ON it
 * is always on top. The game renders the gizmos and restores the render states
 * itself. With Through Walls OFF a block sight test hides covered containers
 * in every mode; the container's own block positions are ignored by that test,
 * so a container never hides its own box and other solid blocks still do.
 */
public final class ChestEspRenderer {
	private static final int LABEL_PAD = 2;
	private static final int MAX_NAME_LENGTH = 36;
	private static final float GLOW_STROKE_FACTOR = 2.0F;
	private static final float OPEN_THRESHOLD = 0.02F;
	private static final double OPEN_INSET = 0.28;
	private static final double ROUGH_MARGIN = 1.0;
	private static final String OPEN_SUFFIX = " (Open)";
	private static final Map<Block, String> NAME_CACHE = new HashMap<>();
	private static List<ContainerTarget> frameTargets;
	private static ClientLevel frameLevel;
	private static long frameVersion = -1L;

	private ChestEspRenderer() {
	}

	/**
	 * Drops the HUD frame cache. Called when the frame changes and when no world
	 * is loaded, so no world or target list stays referenced. The container name
	 * cache is kept across frames.
	 */
	public static void clearFrameCache() {
		frameTargets = null;
		frameLevel = null;
		frameVersion = -1L;
	}

	/** Drops the cached container names; called when ChestESP turns off. */
	public static void clearNameCache() {
		NAME_CACHE.clear();
	}

	// ----- World-space Glow mode. -----

	/**
	 * Adds the glowing container boxes to the gizmo collector of the level
	 * renderer. Called by {@code LevelRendererEspMixin} at the head of
	 * {@code LevelRenderer.renderLevel}, after the ESP world gizmos, before the
	 * game finalizes and draws the collected gizmos of this frame.
	 */
	public static void emitWorldGizmos(LevelRenderer renderer, Camera camera, float partialTick) {
		ChestEspMod mod = ChestEspMod.active();

		if (mod == null || !ChestEspMod.MODE_GLOW.equals(mod.mode())) {
			return;
		}

		Minecraft client = Minecraft.getInstance();
		ClientLevel level = client.level;
		LocalPlayer player = client.player;

		if (level == null || player == null || !camera.isInitialized()) {
			return;
		}

		Vec3 cameraPos = camera.position();
		List<ContainerTarget> targets = collect(level, mod, cameraPos, partialTick);
		frameTargets = targets;
		frameLevel = level;
		frameVersion = RenderFrame.frameVersion();

		if (targets.isEmpty()) {
			return;
		}

		boolean checkVisibility = !mod.throughWalls();
		boolean alwaysOnTop = mod.throughWalls();
		float stroke = (float) (mod.outlineThickness() * GLOW_STROKE_FACTOR);
		int fillAlpha = (int) Math.round(mod.boxOpacity() * 255.0);

		try (Gizmos.TemporaryCollection collection = renderer.collectPerFrameGizmos()) {
			for (ContainerTarget target : targets) {
				if (checkVisibility && !EspRenderer.isVisible(level, cameraPos, target.box(), camera.entity(),
						target.blocks())) {
					continue;
				}

				int color = target.color();
				GizmoStyle style = fillAlpha > 0
						? GizmoStyle.strokeAndFill(color, stroke, EspRenderer.withAlpha(color, fillAlpha))
						: GizmoStyle.stroke(color, stroke);
				GizmoProperties properties = Gizmos.cuboid(target.box(), style);

				if (alwaysOnTop) {
					properties.setAlwaysOnTop();
				}

				if (target.opened()) {
					GizmoProperties inner = Gizmos.cuboid(insetBox(target.box()), GizmoStyle.stroke(color, stroke));

					if (alwaysOnTop) {
						inner.setAlwaysOnTop();
					}
				}
			}
		}
	}

	// ----- HUD layer: Box, Outline, labels. -----

	/**
	 * Draws the screen-space ChestESP parts. Called by
	 * {@link ChestEspMod#onHudRender}.
	 */
	public static void renderHud(GuiGraphics graphics, Minecraft client, ChestEspMod mod) {
		ClientLevel level = client.level;
		LocalPlayer player = client.player;

		if (level == null || player == null) {
			clearFrameCache();
			return;
		}

		String mode = mod.mode();
		boolean drawBox = ChestEspMod.MODE_BOX.equals(mode);
		boolean drawOutline = ChestEspMod.MODE_OUTLINE.equals(mode);
		boolean labels = mod.showName();

		if (!drawBox && !drawOutline && !labels) {
			return;
		}

		GameRenderer gameRenderer = client.gameRenderer;
		Camera camera = gameRenderer.getMainCamera();

		if (!camera.isInitialized()) {
			return;
		}

		float partialTick = client.getDeltaTracker().getGameTimeDeltaPartialTick(false);
		float fov = ((GameRendererAccessor) gameRenderer).customclient$getFov(camera, partialTick, true);
		int guiWidth = graphics.guiWidth();
		int guiHeight = graphics.guiHeight();
		EspRenderer.Projector projector = new EspRenderer.Projector(camera, gameRenderer.getProjectionMatrix(fov),
				guiWidth, guiHeight);
		Vec3 cameraPos = camera.position();
		boolean checkVisibility = !mod.throughWalls();
		Font font = client.font;
		float[] screen = new float[2];
		float[] corners = new float[16];
		List<ContainerTarget> targets = targetsForHud(level, mod, cameraPos, partialTick, mode);

		for (ContainerTarget target : targets) {
			AABB box = target.box();

			if (!projector.isInFront(EspRenderer.boxCenterX(box), EspRenderer.boxCenterY(box),
					EspRenderer.boxCenterZ(box))) {
				continue;
			}

			if (checkVisibility && !EspRenderer.isVisible(level, cameraPos, box, camera.entity(), target.blocks())) {
				continue;
			}

			int color = target.color();

			if (drawBox) {
				EspRenderer.projectBox(projector, box, corners);
				EspRenderer.drawScreenBox(graphics, corners, color, mod.outlineThickness(), mod.boxOpacity());
			} else if (drawOutline) {
				EspRenderer.projectBox(projector, box, corners);
				EspRenderer.drawSilhouette(graphics, corners, color, mod.outlineThickness(), mod.boxOpacity(),
						guiWidth, guiHeight);
			}

			if (target.opened() && (drawBox || drawOutline)) {
				EspRenderer.projectBox(projector, insetBox(box), corners);
				EspRenderer.drawScreenBox(graphics, corners, color, 1.0, 0.0);
			}

			if (labels) {
				drawLabel(graphics, font, projector, screen, target, color, mod, guiWidth, guiHeight);
			}
		}
	}

	/**
	 * The container list for the HUD pass. In Glow mode the world gizmo pass
	 * of the same frame has already scanned the containers, so its list is
	 * reused and the chunks are read only once per frame. Glow mode without
	 * labels does not reach this method.
	 */
	private static List<ContainerTarget> targetsForHud(ClientLevel level, ChestEspMod mod, Vec3 cameraPos,
			float partialTick, String mode) {
		if (ChestEspMod.MODE_GLOW.equals(mode) && frameTargets != null && frameLevel == level
				&& frameVersion == RenderFrame.frameVersion()) {
			return frameTargets;
		}

		return collect(level, mod, cameraPos, partialTick);
	}

	/**
	 * Finds the marked containers of the loaded chunks around the camera. Only
	 * chunks inside the render distance are visited, and only their block
	 * entities are read, so unloaded chunks and plain blocks cost nothing.
	 */
	private static List<ContainerTarget> collect(ClientLevel level, ChestEspMod mod, Vec3 cameraPos,
			float partialTick) {
		List<ContainerTarget> targets = new ArrayList<>();
		double maxDistance = mod.renderDistance();
		double maxDistanceSq = maxDistance * maxDistance;
		double roughLimit = maxDistance + ROUGH_MARGIN;
		double roughLimitSq = roughLimit * roughLimit;
		ChunkSource chunks = level.getChunkSource();
		int minChunkX = SectionPos.blockToSectionCoord(Mth.floor(cameraPos.x - maxDistance));
		int maxChunkX = SectionPos.blockToSectionCoord(Mth.floor(cameraPos.x + maxDistance));
		int minChunkZ = SectionPos.blockToSectionCoord(Mth.floor(cameraPos.z - maxDistance));
		int maxChunkZ = SectionPos.blockToSectionCoord(Mth.floor(cameraPos.z + maxDistance));
		boolean openedState = mod.openedState();
		Set<BlockPos> consumed = new HashSet<>();

		for (int chunkX = minChunkX; chunkX <= maxChunkX; chunkX++) {
			for (int chunkZ = minChunkZ; chunkZ <= maxChunkZ; chunkZ++) {
				LevelChunk chunk = chunks.getChunkNow(chunkX, chunkZ);

				if (chunk == null) {
					continue;
				}

				for (BlockEntity blockEntity : chunk.getBlockEntities().values()) {
					if (blockEntity.isRemoved()) {
						continue;
					}

					BlockState state = blockEntity.getBlockState();
					Block block = state.getBlock();
					ContainerKind kind = ChestEspMod.kindOf(block);

					if (kind == null || !mod.isKindEnabled(kind)) {
						continue;
					}

					BlockPos pos = blockEntity.getBlockPos();

					if (consumed.contains(pos)) {
						continue;
					}

					double roughX = pos.getX() + 0.5 - cameraPos.x;
					double roughY = pos.getY() + 0.5 - cameraPos.y;
					double roughZ = pos.getZ() + 0.5 - cameraPos.z;

					if (roughX * roughX + roughY * roughY + roughZ * roughZ > roughLimitSq) {
						continue;
					}

					BlockPos secondPos = null;

					if (state.hasProperty(ChestBlock.TYPE) && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
						BlockPos partner = ChestBlock.getConnectedBlockPos(pos, state);
						BlockState partnerState = level.getBlockState(partner);

						if (isChestPartner(pos, partner, partnerState, kind)) {
							secondPos = partner;
						}
					}

					consumed.add(pos);

					if (secondPos != null) {
						consumed.add(secondPos);
					}

					AABB box = blockBox(level, pos, state);
					boolean opened = openedState && isOpen(state, blockEntity, partialTick);

					if (secondPos != null) {
						BlockState partnerState = level.getBlockState(secondPos);
						box = box.minmax(blockBox(level, secondPos, partnerState));

						if (openedState && !opened) {
							opened = isOpen(partnerState, level.getBlockEntity(secondPos), partialTick);
						}
					}

					double centerX = EspRenderer.boxCenterX(box);
					double centerY = EspRenderer.boxCenterY(box);
					double centerZ = EspRenderer.boxCenterZ(box);
					double dx = centerX - cameraPos.x;
					double dy = centerY - cameraPos.y;
					double dz = centerZ - cameraPos.z;

					if (dx * dx + dy * dy + dz * dz > maxDistanceSq) {
						continue;
					}

					Set<BlockPos> blocks = secondPos == null ? Set.of(pos) : Set.of(pos, secondPos);
					targets.add(new ContainerTarget(state, box, mod.colorFor(kind), opened, secondPos != null, blocks));
				}
			}
		}

		return targets;
	}

	/** True when the partner position holds the other half of the same double chest. */
	private static boolean isChestPartner(BlockPos pos, BlockPos partner, BlockState partnerState, ContainerKind kind) {
		return partnerState.getBlock() instanceof ChestBlock && partnerState.hasProperty(ChestBlock.TYPE)
				&& partnerState.getValue(ChestBlock.TYPE) != ChestType.SINGLE
				&& ChestBlock.getConnectedBlockPos(partner, partnerState).equals(pos)
				&& ChestEspMod.kindOf(partnerState.getBlock()) == kind;
	}

	/** The world-space box of the outline shape of one container block. */
	private static AABB blockBox(ClientLevel level, BlockPos pos, BlockState state) {
		VoxelShape shape = state.getShape(level, pos, CollisionContext.empty());

		if (shape.isEmpty()) {
			return new AABB(pos);
		}

		return shape.bounds().move(pos);
	}

	/**
	 * True when the container is open. Chests, trapped chests, copper chests
	 * and ender chests use the lid animation, shulker boxes the animation
	 * status and barrels the open block state, which the client all receives.
	 * The other container types have no open state.
	 */
	private static boolean isOpen(BlockState state, BlockEntity blockEntity, float partialTick) {
		if (state.getBlock() instanceof BarrelBlock && state.hasProperty(BarrelBlock.OPEN)) {
			return state.getValue(BarrelBlock.OPEN);
		}

		if (blockEntity instanceof ShulkerBoxBlockEntity shulkerBox) {
			ShulkerBoxBlockEntity.AnimationStatus status = shulkerBox.getAnimationStatus();
			return status == ShulkerBoxBlockEntity.AnimationStatus.OPENING
					|| status == ShulkerBoxBlockEntity.AnimationStatus.OPENED;
		}

		if (blockEntity instanceof LidBlockEntity lid) {
			return lid.getOpenNess(partialTick) > OPEN_THRESHOLD;
		}

		return false;
	}

	/** The inner marker of an opened container: the box shrunk to 44 percent. */
	private static AABB insetBox(AABB box) {
		return box.deflate(box.getXsize() * OPEN_INSET, box.getYsize() * OPEN_INSET, box.getZsize() * OPEN_INSET);
	}

	/**
	 * Draws the label of a container above its box: the container name, with
	 * the prefix Large for a double chest, and the note (Open) when the
	 * container is open. The label uses the container color.
	 */
	private static void drawLabel(GuiGraphics graphics, Font font, EspRenderer.Projector projector, float[] screen,
			ContainerTarget target, int color, ChestEspMod mod, int guiWidth, int guiHeight) {
		AABB box = target.box();
		double centerX = EspRenderer.boxCenterX(box);
		double centerZ = EspRenderer.boxCenterZ(box);
		boolean projected = projector.project(centerX, box.maxY + 0.15, centerZ, screen);

		if (!projected) {
			projected = projector.project(centerX, EspRenderer.boxCenterY(box), centerZ, screen);
		}

		if (!projected) {
			return;
		}

		float anchorX = screen[0];
		float anchorY = screen[1];

		if (anchorX < -80.0F || anchorX > guiWidth + 80.0F || anchorY < -100.0F || anchorY > guiHeight + 100.0F) {
			return;
		}

		String name = nameFor(target);

		if (target.opened()) {
			name = shorten(name, MAX_NAME_LENGTH - OPEN_SUFFIX.length()) + OPEN_SUFFIX;
		} else {
			name = shorten(name, MAX_NAME_LENGTH);
		}
		int contentWidth = font.width(name) + LABEL_PAD * 2;
		int contentHeight = font.lineHeight + 1;
		int left = (int) Math.round(anchorX - contentWidth / 2.0);
		int top = (int) Math.round(anchorY - 4.0 - contentHeight);
		left = Math.max(1, Math.min(Math.max(1, guiWidth - contentWidth - 1), left));
		top = Math.max(1, Math.min(Math.max(1, guiHeight - contentHeight - 1), top));
		int backgroundAlpha = (int) Math.round(mod.backgroundOpacity() * 255.0);

		if (backgroundAlpha > 0) {
			graphics.fill(left, top, left + contentWidth, top + contentHeight, backgroundAlpha << 24);
		}

		graphics.drawCenteredString(font, name, left + contentWidth / 2, top + 1, color);
	}

	/** The localized block name of the container, with the prefix Large for double chests. */
	private static String nameFor(ContainerTarget target) {
		String name = NAME_CACHE.computeIfAbsent(target.state().getBlock(), block -> block.getName().getString());
		return target.doubleChest() ? "Large " + name : name;
	}

	private static String shorten(String text, int maxLength) {
		return text.length() <= maxLength ? text : text.substring(0, maxLength - 3) + "...";
	}

	/** One marked container of the current frame. */
	private record ContainerTarget(BlockState state, AABB box, int color, boolean opened, boolean doubleChest,
			Set<BlockPos> blocks) {
	}
}
