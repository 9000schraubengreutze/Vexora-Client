package com.example.customclient.render;

import java.util.ArrayList;
import java.util.List;

import com.example.customclient.mod.builtin.XRayMod;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.gizmos.GizmoProperties;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkSource;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Draws the XRay highlight and outline boxes for {@link XRayMod}.
 *
 * <p>The boxes go through the vanilla gizmo pipeline of the level renderer
 * (see {@code LevelRendererEspMixin}): the game draws them in its own passes,
 * with the depth test in the main pass or on top of everything for
 * {@code setAlwaysOnTop()}. With Show All Selected Blocks ON the boxes sit in
 * the always-on-top pass, so selected blocks stay marked through walls; with it
 * OFF the boxes keep the depth test. XRay never changes OpenGL or render states
 * itself.
 *
 * <p>The blocks are collected from the loaded chunks inside the Render Distance
 * around the camera. Only sections that can contain a selected block
 * ({@code LevelChunkSection.maybeHas}) are scanned, and the result list is kept
 * for a short time and reused while the camera, the world, the render distance
 * and the mesh rules stay the same. Chunks that load or unload change the
 * scanned chunks on the next refresh, so the boxes follow the world.
 *
 * <p>Highlight draws a box with a translucent fill and a border. Outline draws
 * only the wireframe box. The Highlight mode always shows the highlight boxes,
 * the Outline mode always shows the outlines, and the other modes show the
 * highlight boxes while Ore Highlight is on.
 */
public final class XRayRenderer {
	private static final long CACHE_NANOS = 250_000_000L;
	private static final double CENTER_REUSE = 8.0;
	private static final int MAX_TARGETS = 512;
	private static final float STROKE_WIDTH = 1.5F;
	private static final int FILL_ALPHA = 70;

	private static List<BlockPos> cachedTargets = List.of();
	private static ClientLevel cachedLevel;
	private static String cachedSignature = "";
	private static double cachedDistance = -1.0;
	private static Vec3 cachedCenter = Vec3.ZERO;
	private static long cachedNanos;

	private XRayRenderer() {
	}

	/** Drops the scan cache, the cached world and its block references. */
	public static void clearCache() {
		cachedTargets = List.of();
		cachedLevel = null;
		cachedSignature = "";
		cachedDistance = -1.0;
		cachedCenter = Vec3.ZERO;
		cachedNanos = 0L;
	}

	/**
	 * Adds the XRay highlight and outline boxes to the gizmo collector of the
	 * level renderer. Called by {@code LevelRendererEspMixin} at the head of
	 * {@code LevelRenderer.renderLevel}, before the game finalizes and draws
	 * the collected gizmos of this frame.
	 */
	public static void emitWorldGizmos(LevelRenderer renderer, Camera camera, float partialTick) {
		XRayMod mod = XRayMod.active();

		if (mod == null || !camera.isInitialized()) {
			return;
		}

		String mode = mod.mode();
		boolean outlineOnly = XRayMod.MODE_OUTLINE.equals(mode);
		boolean highlight = outlineOnly || XRayMod.MODE_HIGHLIGHT.equals(mode) || mod.oreHighlight();

		if (!highlight) {
			return;
		}

		Minecraft client = Minecraft.getInstance();
		ClientLevel level = client.level;

		if (level == null) {
			return;
		}

		Vec3 center = camera.position();
		double maxDistance = mod.renderDistance();
		List<BlockPos> targets = targets(level, center, maxDistance);

		if (targets.isEmpty()) {
			return;
		}

		int color = 0xFF000000 | mod.highlightColorRgb();
		boolean alwaysOnTop = mod.showAllSelectedBlocks();
		boolean fill = !outlineOnly;

		GizmoStyle style = fill
				? GizmoStyle.strokeAndFill(color, STROKE_WIDTH, withAlpha(color, FILL_ALPHA))
				: GizmoStyle.stroke(color, STROKE_WIDTH);

		try (Gizmos.TemporaryCollection collection = renderer.collectPerFrameGizmos()) {
			int shown = 0;

			for (BlockPos pos : targets) {
				if (shown++ >= MAX_TARGETS) {
					break;
				}

				AABB box = new AABB(pos.getX(), pos.getY(), pos.getZ(),
						pos.getX() + 1.0, pos.getY() + 1.0, pos.getZ() + 1.0).inflate(0.002);
				GizmoProperties properties = Gizmos.cuboid(box, style);

				if (alwaysOnTop) {
					properties.setAlwaysOnTop();
				}
			}
		}
	}

	/** The selected blocks within the render distance, reused for a short time. */
	private static List<BlockPos> targets(ClientLevel level, Vec3 center, double maxDistance) {
		String signature = XRayMod.ruleSignature();
		long now = System.nanoTime();

		if (cachedLevel == level && cachedDistance == maxDistance && cachedSignature.equals(signature)
				&& center.distanceToSqr(cachedCenter) <= CENTER_REUSE * CENTER_REUSE
				&& now - cachedNanos < CACHE_NANOS) {
			return cachedTargets;
		}

		List<BlockPos> targets = scan(level, center, maxDistance);
		cachedTargets = targets;
		cachedLevel = level;
		cachedSignature = signature;
		cachedDistance = maxDistance;
		cachedCenter = center;
		cachedNanos = now;
		return targets;
	}

	/**
	 * Scans the loaded chunks around the camera for selected blocks inside the
	 * render distance. Sections without a selected block in their palette are
	 * skipped by {@code maybeHas}, and only blocks inside the distance sphere
	 * are kept.
	 */
	private static List<BlockPos> scan(ClientLevel level, Vec3 center, double maxDistance) {
		List<BlockPos> result = new ArrayList<>();
		double maxSq = maxDistance * maxDistance;
		int minChunkX = SectionPos.blockToSectionCoord((int) Math.floor(center.x - maxDistance));
		int maxChunkX = SectionPos.blockToSectionCoord((int) Math.floor(center.x + maxDistance));
		int minChunkZ = SectionPos.blockToSectionCoord((int) Math.floor(center.z - maxDistance));
		int maxChunkZ = SectionPos.blockToSectionCoord((int) Math.floor(center.z + maxDistance));
		ChunkSource chunks = level.getChunkSource();

		for (int chunkX = minChunkX; chunkX <= maxChunkX; chunkX++) {
			for (int chunkZ = minChunkZ; chunkZ <= maxChunkZ; chunkZ++) {
				LevelChunk chunk = chunks.getChunkNow(chunkX, chunkZ);

				if (chunk == null) {
					continue;
				}

				LevelChunkSection[] sections = chunk.getSections();

				for (int index = 0; index < sections.length; index++) {
					LevelChunkSection section = sections[index];

					if (section == null || section.hasOnlyAir() || !section.maybeHas(XRayMod::isSelected)) {
						continue;
					}

					int sectionY = level.getSectionYFromSectionIndex(index);
					int baseX = chunkX << 4;
					int baseY = sectionY << 4;
					int baseZ = chunkZ << 4;

					for (int localY = 0; localY < 16; localY++) {
						for (int localZ = 0; localZ < 16; localZ++) {
							for (int localX = 0; localX < 16; localX++) {
								BlockState state = section.getBlockState(localX, localY, localZ);

								if (!XRayMod.isSelected(state)) {
									continue;
								}

								double dx = baseX + localX + 0.5 - center.x;
								double dy = baseY + localY + 0.5 - center.y;
								double dz = baseZ + localZ + 0.5 - center.z;

								if (dx * dx + dy * dy + dz * dz > maxSq) {
									continue;
								}

								result.add(new BlockPos(baseX + localX, baseY + localY, baseZ + localZ));

								if (result.size() >= MAX_TARGETS) {
									return result;
								}
							}
						}
					}
				}
			}
		}

		return result;
	}

	private static int withAlpha(int color, int alpha) {
		return (alpha << 24) | (color & 0xFFFFFF);
	}
}
