package com.example.customclient.render;

import java.util.ArrayList;
import java.util.List;

import com.example.customclient.mixin.GameRendererAccessor;
import com.example.customclient.mod.builtin.WallhackMod;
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
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkSource;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * Draws the Wallhack overlays for {@link WallhackMod}.
 *
 * <p>The renderer is independent from the Entity ESP, ItemESP, ChestESP and
 * XRay renderers: it has its own projection, sight test and target caches, and the
 * shared hooks only add one more call or fallback.
 *
 * <p>Glow: {@link #forceGlow(Entity)} and {@link #glowColor(Entity)} hand the
 * selected entities to the vanilla entity outline pass. Entity ESP and ItemESP
 * keep their own glow first, so Wallhack never changes the color
 * of another mod. {@link #forceExtract(Entity)} lets the level renderer
 * extract a glowing Wallhack target from a chunk section the chunk visibility
 * graph skips (see {@code LevelRendererWallhackMixin}), so the silhouette is
 * drawn through walls.
 *
 * <p>World boxes: {@link #emitWorldGizmos(LevelRenderer, Camera, float)} adds
 * outline boxes around selected entities in Outline mode, ghost boxes around
 * storage containers and outline boxes around selected blocks. The boxes use
 * the vanilla gizmo pipeline of {@code LevelRendererEspMixin}; with Through
 * Walls ON they call {@code setAlwaysOnTop()}, so the game draws them without
 * the depth test. With Through Walls OFF they keep the depth test.
 *
 * <p>HUD: {@link #renderHud(GuiGraphics, Minecraft)} draws the names of the
 * selected entities and, in Entity Overlay with Through Walls OFF, colored
 * screen boxes around entities in sight. Container and block boxes live in
 * the world pass only.
 */
public final class WallhackRenderer {
	/** Glow result that means "not a Wallhack glow target". */
	public static final int NO_GLOW = -1;

	private static final float NEAR_PLANE = 0.05F;
	private static final double SCREEN_LIMIT = 30_000.0;
	private static final int LABEL_BG_ALPHA = 140;
	private static final int CONTAINER_FILL_MAX = 110;
	private static final long CACHE_NANOS = 250_000_000L;
	private static final double CENTER_REUSE = 8.0;
	private static final double CENTER_REUSE_SQ = CENTER_REUSE * CENTER_REUSE;
	private static final int MAX_BLOCKS = 512;
	private static final int MAX_CONTAINERS = 512;
	private static final int MAX_NAME_LENGTH = 32;

	private static WorldTargets cachedTargets = WorldTargets.EMPTY;
	private static ClientLevel cachedLevel;
	private static String cachedSignature = "";
	private static double cachedDistance = -1.0;
	private static Vec3 cachedCenter = Vec3.ZERO;
	private static long cachedNanos;

	private WallhackRenderer() {
	}

	/** Drops the scan cache, the cached world and its block and container references. */
	public static void clearCache() {
		cachedTargets = WorldTargets.EMPTY;
		cachedLevel = null;
		cachedSignature = "";
		cachedDistance = -1.0;
		cachedCenter = Vec3.ZERO;
		cachedNanos = 0L;
	}

	// ----- Glow hooks (MinecraftGlowMixin, EntityGlowMixin, LevelRendererWallhackMixin). -----

	/** True when the entity gets a Wallhack glow silhouette. */
	public static boolean forceGlow(Entity entity) {
		return glowColor(entity) != NO_GLOW;
	}

	/**
	 * RGB color of the Wallhack glow for the entity, or {@link #NO_GLOW} when
	 * the entity is not a Wallhack glow target. Glow is used in Entity Overlay
	 * and Custom mode with Through Walls ON; with Through Walls OFF Entity
	 * Overlay draws depth-tested HUD boxes and names instead.
	 */
	public static int glowColor(Entity entity) {
		if (!WallhackMod.isActive() || !WallhackMod.entityOverlayActive() || !WallhackMod.throughWalls()) {
			return NO_GLOW;
		}

		if (!WallhackMod.isEntityTarget(entity)) {
			return NO_GLOW;
		}

		Minecraft client = Minecraft.getInstance();
		LocalPlayer player = client.player;

		if (player == null || client.level == null) {
			return NO_GLOW;
		}

		Camera camera = client.gameRenderer.getMainCamera();
		Vec3 origin = camera.isInitialized() ? camera.position() : player.position();
		double maxDistance = WallhackMod.renderDistance();

		if (origin.distanceToSqr(entity.position()) > maxDistance * maxDistance) {
			return NO_GLOW;
		}

		return WallhackMod.colorForEntity(entity) & 0xFFFFFF;
	}

	/**
	 * True when the level renderer should extract the entity even when its
	 * chunk section is not in the visible section graph, so the glow outline
	 * of a Wallhack target behind a wall is rendered.
	 */
	public static boolean forceExtract(Entity entity) {
		return glowColor(entity) != NO_GLOW;
	}

	// ----- World gizmo boxes (LevelRendererEspMixin). -----

	/**
	 * Adds the Wallhack world boxes to the gizmo collection the level
	 * renderer is about to draw: entity outlines (Outline mode), container
	 * ghost boxes (Block Transparency and Custom mode) and selected block
	 * outlines (Outline mode).
	 */
	public static void emitWorldGizmos(LevelRenderer renderer, Camera camera, float partialTick) {
		if (!WallhackMod.isActive()) {
			return;
		}

		boolean entityOutline = WallhackMod.entityOutlinesActive();
		boolean containers = WallhackMod.containersNeedOverlay();
		boolean blockOutline = WallhackMod.blocksNeedOutline();

		if (!entityOutline && !containers && !blockOutline) {
			return;
		}

		Minecraft client = Minecraft.getInstance();
		ClientLevel level = client.level;
		LocalPlayer player = client.player;

		if (level == null || player == null || !camera.isInitialized()) {
			return;
		}

		Vec3 cameraPos = camera.position();
		double maxDistance = WallhackMod.renderDistance();
		double maxDistanceSq = maxDistance * maxDistance;
		int color = WallhackMod.entityColor();
		float thickness = (float) WallhackMod.outlineThickness();
		boolean alwaysOnTop = WallhackMod.throughWalls();
		boolean blockTransparency = WallhackMod.blockTransparencyActive();
		int fillAlpha = blockTransparency
				? (int) Math.round(WallhackMod.blockOpacity() * CONTAINER_FILL_MAX)
				: 0;
		WorldTargets targets = containers || blockOutline ? targets(level, cameraPos, maxDistance) : WorldTargets.EMPTY;

		try (Gizmos.TemporaryCollection collection = renderer.collectPerFrameGizmos()) {
			if (entityOutline) {
				for (Entity entity : RenderFrame.entities(level)) {
					if (!WallhackMod.isEntityTarget(entity)) {
						continue;
					}

					Vec3 position = entity.getPosition(partialTick);

					if (cameraPos.distanceToSqr(position) > maxDistanceSq) {
						continue;
					}

					int outlineColor = WallhackMod.colorForEntity(entity);
					GizmoProperties properties = Gizmos.cuboid(entityBounds(entity, position),
							GizmoStyle.stroke(outlineColor, thickness));

					if (alwaysOnTop) {
						properties.setAlwaysOnTop();
					}
				}
			}

			if (containers) {
				GizmoStyle style = fillAlpha > 0
						? GizmoStyle.strokeAndFill(color, thickness, withAlpha(color, fillAlpha))
						: GizmoStyle.stroke(color, thickness);

				for (AABB box : targets.containers()) {
					GizmoProperties properties = Gizmos.cuboid(box, style);

					if (alwaysOnTop) {
						properties.setAlwaysOnTop();
					}
				}
			}

			if (blockOutline) {
				for (BlockPos pos : targets.blocks()) {
					AABB box = new AABB(pos).inflate(0.002);

					GizmoProperties properties = Gizmos.cuboid(box, GizmoStyle.stroke(color, thickness));

					if (alwaysOnTop) {
						properties.setAlwaysOnTop();
					}
				}
			}
		}
	}

	// ----- HUD names and in-sight boxes. -----

	/**
	 * Draws the HUD layer above the world: entity names (Entity Overlay and
	 * Outline mode, with Show Names ON) and, in Entity Overlay with Through
	 * Walls OFF, boxes around selected entities in sight.
	 */
	public static void renderHud(GuiGraphics graphics, Minecraft client) {
		if (!WallhackMod.isActive()) {
			return;
		}

		boolean entityOverlay = WallhackMod.entityOverlayActive();
		boolean entityOutline = WallhackMod.entityOutlinesActive();
		boolean showNames = WallhackMod.showNames();
		boolean mark = WallhackMod.markEnabled();

		if (!entityOverlay && !(entityOutline && (showNames || mark))) {
			return;
		}

		ClientLevel level = client.level;
		LocalPlayer player = client.player;

		if (level == null || player == null) {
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
		Projector projector = new Projector(camera, gameRenderer.getProjectionMatrix(fov), guiWidth, guiHeight);
		Vec3 cameraPos = camera.position();
		double maxDistance = WallhackMod.renderDistance();
		double maxDistanceSq = maxDistance * maxDistance;
		boolean throughWalls = WallhackMod.throughWalls();
		boolean drawBox = entityOverlay && !throughWalls;
		double thickness = WallhackMod.outlineThickness();
		Font font = client.font;
		float[] screen = new float[2];
		float[] corners = new float[16];

		for (Entity entity : RenderFrame.entities(level)) {
			if (!WallhackMod.isEntityTarget(entity)) {
				continue;
			}

			Vec3 position = entity.getPosition(partialTick);

			if (cameraPos.distanceToSqr(position) > maxDistanceSq) {
				continue;
			}

			AABB box = entityBounds(entity, position);

			if (!projector.isInFront(boxCenterX(box), boxCenterY(box), boxCenterZ(box))) {
				continue;
			}

			if (!throughWalls && !isVisible(level, cameraPos, box, entity)) {
				continue;
			}

			int color = WallhackMod.colorForEntity(entity);
			String tag = WallhackMod.tagFor(entity);

			if (drawBox) {
				projectBox(projector, box, corners);
				drawScreenBox(graphics, corners, color, thickness);
			}

			if (showNames || tag != null) {
				drawNameLabel(graphics, font, projector, screen, entity, box, color, guiWidth, guiHeight, tag);
			}
		}
	}

	private static void drawNameLabel(GuiGraphics graphics, Font font, Projector projector, float[] screen,
			Entity entity, AABB box, int color, int guiWidth, int guiHeight, String tag) {
		double centerX = boxCenterX(box);
		double centerZ = boxCenterZ(box);
		boolean projected = projector.project(centerX, box.maxY + 0.35, centerZ, screen);

		if (!projected) {
			projected = projector.project(centerX, boxCenterY(box), centerZ, screen);
		}

		if (!projected) {
			return;
		}

		float anchorX = screen[0];
		float anchorY = screen[1];

		if (anchorX < -80.0F || anchorX > guiWidth + 80 || anchorY < -100.0F || anchorY > guiHeight + 100) {
			return;
		}

		String name = entityName(entity);

		if (tag != null) {
			name = "[" + tag + "] " + name;
		}

		int textWidth = font.width(name);
		int width = textWidth + 4;
		int height = font.lineHeight + 1;
		int left = Math.round(anchorX - width / 2.0F);
		int top = Math.round(anchorY - 4.0F - height);
		left = Math.max(1, Math.min(Math.max(1, guiWidth - width - 1), left));
		top = Math.max(1, Math.min(Math.max(1, guiHeight - height - 1), top));
		graphics.fill(left, top, left + width, top + height, LABEL_BG_ALPHA << 24);
		graphics.drawString(font, name, left + 2, top + 1, color, false);
	}

	private static String entityName(Entity entity) {
		if (entity instanceof ItemEntity itemEntity) {
			ItemStack stack = itemEntity.getItem();
			String name = stack.getHoverName().getString();
			return stack.getCount() > 1 ? name + " x" + stack.getCount() : name;
		}

		String name = entity.getName().getString();
		return name.length() <= MAX_NAME_LENGTH ? name : name.substring(0, MAX_NAME_LENGTH - 3) + "...";
	}

	private static void drawScreenBox(GuiGraphics graphics, float[] corners, int color, double thicknessSetting) {
		float minX = Float.MAX_VALUE;
		float minY = Float.MAX_VALUE;
		float maxX = -Float.MAX_VALUE;
		float maxY = -Float.MAX_VALUE;

		for (int i = 0; i < corners.length; i += 2) {
			minX = Math.min(minX, corners[i]);
			maxX = Math.max(maxX, corners[i]);
			minY = Math.min(minY, corners[i + 1]);
			maxY = Math.max(maxY, corners[i + 1]);
		}

		int x0 = (int) Math.floor(minX);
		int y0 = (int) Math.floor(minY);
		int x1 = (int) Math.ceil(maxX);
		int y1 = (int) Math.ceil(maxY);
		int thickness = Math.max(1, (int) Math.round(thicknessSetting));
		int t = Math.min(thickness, Math.max(1, Math.min(x1 - x0, y1 - y0) / 2));
		graphics.fill(x0, y0, x1, y0 + t, color);
		graphics.fill(x0, y1 - t, x1, y1, color);
		graphics.fill(x0, y0 + t, x0 + t, y1 - t, color);
		graphics.fill(x1 - t, y0 + t, x1, y1 - t, color);
	}

	/**
	 * True when at least one point of the box is in plain sight: the center,
	 * the top center or one of the four top corners, tested with a block
	 * collider ray from the camera. Used for the HUD parts while Through Walls
	 * is OFF.
	 */
	private static boolean isVisible(Level level, Vec3 eye, AABB box, Entity entity) {
		return RenderFrame.isBoxVisible(level, eye, box, entity);
	}

	// ----- Target scan and cache for containers and selected blocks. -----

	private static WorldTargets targets(ClientLevel level, Vec3 center, double maxDistance) {
		String signature = WallhackMod.ruleSignature();
		long now = System.nanoTime();

		if (cachedLevel == level && cachedDistance == maxDistance && cachedSignature.equals(signature)
				&& center.distanceToSqr(cachedCenter) <= CENTER_REUSE_SQ && now - cachedNanos < CACHE_NANOS) {
			return cachedTargets;
		}

		WorldTargets targets = scan(level, center, maxDistance);
		cachedTargets = targets;
		cachedLevel = level;
		cachedDistance = maxDistance;
		cachedSignature = signature;
		cachedCenter = center;
		cachedNanos = now;
		return targets;
	}

	/**
	 * Scans the loaded chunks around the camera for container blocks and
	 * selected blocks. Chunks are visited nearest first. Containers and blocks
	 * are collected in separate passes, so the block cap never stops the
	 * container scan, and with more selected blocks than {@link #MAX_BLOCKS} the
	 * nearest blocks win. The result stays cached for a short time (see
	 * {@link #targets}), so the scan does not run every frame.
	 */
	private static WorldTargets scan(ClientLevel level, Vec3 center, double maxDistance) {
		boolean containerScan = WallhackMod.containersNeedOverlay();
		boolean blockScan = WallhackMod.blocksNeedOutline();

		if (!containerScan && !blockScan) {
			return WorldTargets.EMPTY;
		}

		double maxDistanceSq = maxDistance * maxDistance;
		int minChunkX = SectionPos.blockToSectionCoord(Mth.floor(center.x - maxDistance));
		int maxChunkX = SectionPos.blockToSectionCoord(Mth.floor(center.x + maxDistance));
		int minChunkZ = SectionPos.blockToSectionCoord(Mth.floor(center.z - maxDistance));
		int maxChunkZ = SectionPos.blockToSectionCoord(Mth.floor(center.z + maxDistance));
		List<int[]> chunkCoords = new ArrayList<>();

		for (int chunkX = minChunkX; chunkX <= maxChunkX; chunkX++) {
			for (int chunkZ = minChunkZ; chunkZ <= maxChunkZ; chunkZ++) {
				chunkCoords.add(new int[] {chunkX, chunkZ});
			}
		}

		chunkCoords.sort((a, b) -> Double.compare(chunkDistanceSq(a[0], a[1], center),
				chunkDistanceSq(b[0], b[1], center)));
		List<AABB> containers = new ArrayList<>();
		List<BlockPos> blocks = new ArrayList<>();
		ChunkSource chunks = level.getChunkSource();

		if (containerScan) {
			for (int[] coord : chunkCoords) {
				if (containers.size() >= MAX_CONTAINERS) {
					break;
				}

				LevelChunk chunk = chunks.getChunkNow(coord[0], coord[1]);

				if (chunk == null) {
					continue;
				}

				for (BlockEntity blockEntity : chunk.getBlockEntities().values()) {
					if (blockEntity == null || blockEntity.isRemoved()) {
						continue;
					}

					BlockState state = blockEntity.getBlockState();

					if (!WallhackMod.isContainer(state)) {
						continue;
					}

					BlockPos pos = blockEntity.getBlockPos();
					AABB box = containerBox(level, pos, state);
					double dx = boxCenterX(box) - center.x;
					double dy = boxCenterY(box) - center.y;
					double dz = boxCenterZ(box) - center.z;

					if (dx * dx + dy * dy + dz * dz > maxDistanceSq) {
						continue;
					}

					containers.add(box);

					if (containers.size() >= MAX_CONTAINERS) {
						break;
					}
				}
			}
		}

		if (blockScan) {
			blockLoop:
			for (int[] coord : chunkCoords) {
				LevelChunk chunk = chunks.getChunkNow(coord[0], coord[1]);

				if (chunk == null) {
					continue;
				}

				int chunkX = coord[0];
				int chunkZ = coord[1];
				LevelChunkSection[] sections = chunk.getSections();

				for (int index = 0; index < sections.length; index++) {
					LevelChunkSection section = sections[index];

					if (section == null || section.hasOnlyAir() || !section.maybeHas(WallhackMod::isSelectedBlock)) {
						continue;
					}

					int baseX = chunkX << 4;
					int baseY = level.getSectionYFromSectionIndex(index) << 4;
					int baseZ = chunkZ << 4;

					for (int localY = 0; localY < 16; localY++) {
						for (int localZ = 0; localZ < 16; localZ++) {
							for (int localX = 0; localX < 16; localX++) {
								BlockState state = section.getBlockState(localX, localY, localZ);

								if (!WallhackMod.isSelectedBlock(state)) {
									continue;
								}

								double dx = baseX + localX + 0.5 - center.x;
								double dy = baseY + localY + 0.5 - center.y;
								double dz = baseZ + localZ + 0.5 - center.z;

								if (dx * dx + dy * dy + dz * dz > maxDistanceSq) {
									continue;
								}

								blocks.add(new BlockPos(baseX + localX, baseY + localY, baseZ + localZ));

								if (blocks.size() >= MAX_BLOCKS) {
									break blockLoop;
								}
							}
						}
					}
				}
			}
		}

		return new WorldTargets(List.copyOf(containers), List.copyOf(blocks));
	}

	private static double chunkDistanceSq(int chunkX, int chunkZ, Vec3 center) {
		double dx = (chunkX << 4) + 8.0 - center.x;
		double dz = (chunkZ << 4) + 8.0 - center.z;
		return dx * dx + dz * dz;
	}

	private static AABB containerBox(Level level, BlockPos pos, BlockState state) {
		try {
			VoxelShape shape = state.getShape(level, pos, CollisionContext.empty());

			if (!shape.isEmpty()) {
				return shape.bounds().move(pos).inflate(0.002);
			}
		} catch (RuntimeException ignored) {
			// Fall back to the full block box.
		}

		return new AABB(pos).inflate(0.002);
	}

	private record WorldTargets(List<AABB> containers, List<BlockPos> blocks) {
		static final WorldTargets EMPTY = new WorldTargets(List.of(), List.of());
	}

	// ----- Geometry helpers. -----

	private static AABB entityBounds(Entity entity, Vec3 interpolatedPos) {
		Vec3 offset = interpolatedPos.subtract(entity.position());
		return entity.getBoundingBox().move(offset);
	}

	private static double boxCenterX(AABB box) {
		return (box.minX + box.maxX) * 0.5;
	}

	private static double boxCenterY(AABB box) {
		return (box.minY + box.maxY) * 0.5;
	}

	private static double boxCenterZ(AABB box) {
		return (box.minZ + box.maxZ) * 0.5;
	}

	private static int withAlpha(int color, int alpha) {
		return (alpha << 24) | (color & 0xFFFFFF);
	}

	private static void projectBox(Projector projector, AABB box, float[] out) {
		int index = 0;

		for (int ix = 0; ix < 2; ix++) {
			for (int iy = 0; iy < 2; iy++) {
				for (int iz = 0; iz < 2; iz++) {
					projector.projectClamped(ix == 0 ? box.minX : box.maxX, iy == 0 ? box.minY : box.maxY,
							iz == 0 ? box.minZ : box.maxZ);
					out[index] = projector.screenX;
					out[index + 1] = projector.screenY;
					index += 2;
				}
			}
		}
	}

	/**
	 * World to screen projection for one frame: camera position and rotation,
	 * the projection matrix (field of view, aspect ratio, near and far plane)
	 * and the scaled GUI size. View space looks down negative Z, like the
	 * game's view matrix.
	 */
	private static final class Projector {
		private final Vec3 cameraPos;
		private final Quaternionf inverseRotation;
		private final Matrix4f projection;
		private final int guiWidth;
		private final int guiHeight;
		private final Vector3f view = new Vector3f();
		private final Vector4f clip = new Vector4f();
		float screenX;
		float screenY;

		Projector(Camera camera, Matrix4f projection, int guiWidth, int guiHeight) {
			this.cameraPos = camera.position();
			this.inverseRotation = new Quaternionf(camera.rotation()).conjugate();
			this.projection = projection;
			this.guiWidth = guiWidth;
			this.guiHeight = guiHeight;
		}

		/** True when the point is at least the near plane distance in front of the camera. */
		boolean isInFront(double x, double y, double z) {
			this.toView(x, y, z);
			return this.view.z <= -NEAR_PLANE;
		}

		/**
		 * Projects a point that is in front of the near plane. Returns false for
		 * points at or behind the near plane.
		 */
		boolean project(double x, double y, double z, float[] out) {
			this.toView(x, y, z);

			if (this.view.z > -NEAR_PLANE) {
				return false;
			}

			this.finish();
			out[0] = this.screenX;
			out[1] = this.screenY;
			return true;
		}

		/**
		 * Projects a point that may lie behind the near plane: the point is
		 * moved along its view ray onto the near plane first, so boxes that
		 * cross the near plane still get sensible screen corners.
		 */
		void projectClamped(double x, double y, double z) {
			this.toView(x, y, z);

			if (this.view.z > -NEAR_PLANE) {
				if (this.view.z > 0.0F) {
					float scale = -NEAR_PLANE / this.view.z;
					this.view.x *= scale;
					this.view.y *= scale;
				}

				this.view.z = -NEAR_PLANE;
			}

			this.finish();
		}

		private void toView(double x, double y, double z) {
			this.view.set((float) (x - this.cameraPos.x), (float) (y - this.cameraPos.y),
					(float) (z - this.cameraPos.z));
			this.view.rotate(this.inverseRotation);
		}

		private void finish() {
			this.clip.set(this.view.x, this.view.y, this.view.z, 1.0F);
			this.projection.transform(this.clip);
			float w = this.clip.w;

			if (Math.abs(w) < 1.0E-6F) {
				this.screenX = 0.0F;
				this.screenY = 0.0F;
				return;
			}

			double ndcX = this.clip.x / w;
			double ndcY = this.clip.y / w;
			double x = (ndcX * 0.5 + 0.5) * this.guiWidth;
			double y = (1.0 - (ndcY * 0.5 + 0.5)) * this.guiHeight;
			this.screenX = (float) Math.max(-SCREEN_LIMIT, Math.min(SCREEN_LIMIT, x));
			this.screenY = (float) Math.max(-SCREEN_LIMIT, Math.min(SCREEN_LIMIT, y));
		}
	}
}
