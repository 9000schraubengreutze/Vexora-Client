package com.example.customclient.render;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Per-frame cache shared by the entity render modules: Entity ESP, Tracers,
 * Healthbars, ItemESP and Nametags.
 *
 * <p>{@code LevelRendererEspMixin} starts each frame before the world gizmos
 * run, and {@code ModManager.renderHud} closes the frame after the HUD pass.
 * {@code ModManager.tick} calls {@link #clear} when no world is loaded.
 * The cache holds one entity list snapshot per frame and cached clear-view
 * results for the frame. All modules read the same snapshot instead of calling
 * {@code ClientLevel.entitiesForRendering()} again, and every clear-view query
 * reuses the cached ray result for the same clip entity, camera position and
 * target, or for the same clip entity, camera position, box and ignored block
 * set in the box checks.
 *
 * <p>The module sight rules stay the same as before the cache:
 * <ul>
 * <li>{@link #isBoxVisible} is the box check of Entity ESP and ItemESP
 * (also used by ChestESP and by the Glow hooks): the center, the top center and
 * the four top corners, with a visible result when any collider ray misses.
 * ChestESP passes its container's own block positions as ignored blocks, so a
 * container never hides its own box; every other solid block still blocks it.</li>
 * <li>{@link #isTracerVisible} is the Tracers box check: the center, the top
 * center and the bottom center. It shares the center ray with the box check
 * when both modules ask for the same clip entity, camera position and box.</li>
 * <li>{@link #hasLineOfSight} is the eye-to-eye line of sight of Healthbars
 * and Nametags: glass, panes, leaves and other non-occluding blocks do not
 * block the view; solid blocks and closed doors do.</li>
 * </ul>
 */
public final class RenderFrame {
	private static final int MAX_TRANSPARENT_HITS = 24;
	private static final double BOX_INSET = 0.05;
	private static final float TRACER_INSET = 0.05F;
	private static final int SAMPLE_CENTER = 0;
	private static final int SAMPLE_TOP_CENTER = 1;
	private static final int SAMPLE_TOP_MIN_X_MIN_Z = 2;
	private static final int SAMPLE_TOP_MAX_X_MIN_Z = 3;
	private static final int SAMPLE_TOP_MIN_X_MAX_Z = 4;
	private static final int SAMPLE_TOP_MAX_X_MAX_Z = 5;
	private static final int SAMPLE_TRACER_TOP = 6;
	private static final int SAMPLE_TRACER_BOTTOM = 7;
	private static final int SAMPLE_COUNT = 8;
	private static final byte SAMPLE_UNKNOWN = 0;
	private static final byte SAMPLE_HIT = 1;
	private static final byte SAMPLE_MISS = 2;
	private static final List<Entity> ENTITY_SNAPSHOT = new ArrayList<>();
	private static final List<Entity> ENTITY_VIEW = Collections.unmodifiableList(ENTITY_SNAPSHOT);
	private static final Set<BlockPos> NO_IGNORED_BLOCKS = Set.of();
	private static ClientLevel frameLevel;
	private static boolean entitiesReady;
	private static boolean finished;
	private static long frameVersion;
	private static final Map<Entity, Map<BoxEye, BoxSight>> BOX_SIGHTS = new IdentityHashMap<>();
	private static final Map<Entity, LineSight> LINE_SIGHTS = new IdentityHashMap<>();

	private RenderFrame() {
	}

	/**
	 * Starts a new frame and drops the entity list and clear-view results of
	 * the previous frame. Called by {@code LevelRendererEspMixin} at the head
	 * of {@code LevelRenderer.renderLevel}, before the world gizmos run.
	 */
	public static void beginFrame(ClientLevel level) {
		frameLevel = level;
		ENTITY_SNAPSHOT.clear();
		entitiesReady = false;
		finished = false;
		frameVersion++;
		ChestEspRenderer.clearFrameCache();
		ItemEspRenderer.clearFrameCache();

		if (level == null) {
			PearlTrajectoryRenderer.clearCache();
		}

		BOX_SIGHTS.clear();
		LINE_SIGHTS.clear();
	}

	/**
	 * Closes the frame after the HUD pass. If HUD rendering runs again without
	 * a new level render, the next read starts a fresh frame.
	 */
	public static void finishFrame() {
		finished = true;
	}

	/**
	 * Drops the cached entity list, clear-view results and level reference.
	 * Called by {@code ModManager.tick} while no world is loaded.
	 */
	public static void clear() {
		frameLevel = null;
		ENTITY_SNAPSHOT.clear();
		entitiesReady = false;
		finished = true;
		frameVersion++;
		ChestEspRenderer.clearFrameCache();
		ItemEspRenderer.clearFrameCache();
		PearlTrajectoryRenderer.clearCache();
		BOX_SIGHTS.clear();
		LINE_SIGHTS.clear();
	}

	/** Version of the current frame; it changes at every frame start and cache clear. */
	static long frameVersion() {
		return frameVersion;
	}

	/**
	 * The entity list of this frame: one snapshot of
	 * {@code ClientLevel.entitiesForRendering()}, shared by every module.
	 */
	static List<Entity> entities(ClientLevel level) {
		if (level == null) {
			return List.of();
		}

		ensure(level);

		if (!entitiesReady) {
			ENTITY_SNAPSHOT.clear();

			for (Entity entity : level.entitiesForRendering()) {
				ENTITY_SNAPSHOT.add(entity);
			}

			entitiesReady = true;
		}

		return ENTITY_VIEW;
	}

	/**
	 * Clear-view check of the box sight test: true when the center, the top
	 * center or one of the four top corners is not covered by a block collider.
	 * The result is cached for this entity, camera position, box and an empty
	 * ignored block set this frame.
	 */
	static boolean isBoxVisible(Level level, Vec3 eye, AABB box, Entity clipEntity) {
		return isBoxVisible(level, eye, box, clipEntity, NO_IGNORED_BLOCKS);
	}

	/**
	 * Clear-view check of a box with block positions that do not block the view.
	 * ChestESP ignores the container's own block positions, so the container's
	 * collision shape does not hide its own box. The ignored positions are part
	 * of the cache key, so these results never mix with box checks that ignore
	 * no blocks.
	 */
	static boolean isBoxVisible(Level level, Vec3 eye, AABB box, Entity clipEntity, Set<BlockPos> ignoredBlocks) {
		if (level == null || eye == null || box == null) {
			return false;
		}

		Set<BlockPos> ignored = ignoredBlocks == null || ignoredBlocks.isEmpty()
				? NO_IGNORED_BLOCKS : Set.copyOf(ignoredBlocks);
		BoxSight sight = boxSight(level, eye, box, clipEntity, ignored);
		return sight != null ? sight.boxVisible(level, eye, box, clipEntity, ignored)
				: new BoxSight().boxVisible(level, eye, box, clipEntity, ignored);
	}

	/**
	 * Clear-view check of Tracers: true when the center, the top center or the
	 * bottom center is not covered by a block collider. The center ray is
	 * shared with {@link #isBoxVisible} when both use the same box.
	 */
	static boolean isTracerVisible(Level level, Vec3 eye, AABB box, Entity clipEntity) {
		if (level == null || eye == null || box == null) {
			return false;
		}

		BoxSight sight = boxSight(level, eye, box, clipEntity, NO_IGNORED_BLOCKS);
		return sight != null ? sight.tracerVisible(level, eye, box, clipEntity, NO_IGNORED_BLOCKS)
				: new BoxSight().tracerVisible(level, eye, box, clipEntity, NO_IGNORED_BLOCKS);
	}

	/**
	 * Clear-view check of Healthbars and Nametags: true when the eye-to-eye ray
	 * reaches the target without a solid or closed-door block in the way.
	 * Non-occluding blocks such as glass, panes and leaves do not block it.
	 * The result is cached for this entity, camera position and target this
	 * frame, so both modules share one ray loop.
	 */
	static boolean hasLineOfSight(Level level, Vec3 eye, Vec3 target, Entity entity) {
		if (level == null || eye == null || target == null) {
			return false;
		}

		if (!(level instanceof ClientLevel clientLevel) || entity == null) {
			return lineOfSight(level, eye, target, entity);
		}

		ensure(clientLevel);
		LineSight sight = LINE_SIGHTS.get(entity);

		if (sight == null || !sight.eye.equals(eye) || !sight.target.equals(target)) {
			sight = new LineSight(eye, target, lineOfSight(level, eye, target, entity));
			LINE_SIGHTS.put(entity, sight);
		}

		return sight.visible;
	}

	private static void ensure(ClientLevel level) {
		if (finished || frameLevel != level) {
			beginFrame(level);
		}
	}

	private static BoxSight boxSight(Level level, Vec3 eye, AABB box, Entity clipEntity,
			Set<BlockPos> ignoredBlocks) {
		if (!(level instanceof ClientLevel clientLevel) || clipEntity == null) {
			return null;
		}

		ensure(clientLevel);
		return BOX_SIGHTS.computeIfAbsent(clipEntity, key -> new HashMap<>())
				.computeIfAbsent(new BoxEye(box, eye, ignoredBlocks), key -> new BoxSight());
	}

	/** Key of a box clear-view entry: the camera eye, the target box and ignored blocks. */
	private record BoxEye(AABB box, Vec3 eye, Set<BlockPos> ignoredBlocks) {
	}

	/** One clear-view entry: cached sample rays for one clip entity, camera eye, box and ignored blocks. */
	private static final class BoxSight {
		private final byte[] samples = new byte[SAMPLE_COUNT];

		private boolean boxVisible(Level level, Vec3 eye, AABB box, Entity clipEntity, Set<BlockPos> ignoredBlocks) {
			return sampleVisible(level, eye, box, clipEntity, ignoredBlocks, SAMPLE_CENTER)
					|| sampleVisible(level, eye, box, clipEntity, ignoredBlocks, SAMPLE_TOP_CENTER)
					|| sampleVisible(level, eye, box, clipEntity, ignoredBlocks, SAMPLE_TOP_MIN_X_MIN_Z)
					|| sampleVisible(level, eye, box, clipEntity, ignoredBlocks, SAMPLE_TOP_MAX_X_MIN_Z)
					|| sampleVisible(level, eye, box, clipEntity, ignoredBlocks, SAMPLE_TOP_MIN_X_MAX_Z)
					|| sampleVisible(level, eye, box, clipEntity, ignoredBlocks, SAMPLE_TOP_MAX_X_MAX_Z);
		}

		private boolean tracerVisible(Level level, Vec3 eye, AABB box, Entity clipEntity,
				Set<BlockPos> ignoredBlocks) {
			return sampleVisible(level, eye, box, clipEntity, ignoredBlocks, SAMPLE_CENTER)
					|| sampleVisible(level, eye, box, clipEntity, ignoredBlocks, SAMPLE_TRACER_TOP)
					|| sampleVisible(level, eye, box, clipEntity, ignoredBlocks, SAMPLE_TRACER_BOTTOM);
		}

		private boolean sampleVisible(Level level, Vec3 eye, AABB box, Entity clipEntity,
				Set<BlockPos> ignoredBlocks, int index) {
			if (this.samples[index] == SAMPLE_UNKNOWN) {
				this.samples[index] = isSampleClear(level, eye, samplePoint(box, index), clipEntity, ignoredBlocks)
						? SAMPLE_MISS : SAMPLE_HIT;
			}

			return this.samples[index] == SAMPLE_MISS;
		}
	}

	private static Vec3 samplePoint(AABB box, int index) {
		double centerX = EspRenderer.boxCenterX(box);
		double centerZ = EspRenderer.boxCenterZ(box);

		return switch (index) {
			case SAMPLE_CENTER -> new Vec3(centerX, EspRenderer.boxCenterY(box), centerZ);
			case SAMPLE_TOP_CENTER -> new Vec3(centerX, box.maxY - BOX_INSET, centerZ);
			case SAMPLE_TOP_MIN_X_MIN_Z -> new Vec3(box.minX + BOX_INSET, box.maxY - BOX_INSET,
					box.minZ + BOX_INSET);
			case SAMPLE_TOP_MAX_X_MIN_Z -> new Vec3(box.maxX - BOX_INSET, box.maxY - BOX_INSET,
					box.minZ + BOX_INSET);
			case SAMPLE_TOP_MIN_X_MAX_Z -> new Vec3(box.minX + BOX_INSET, box.maxY - BOX_INSET,
					box.maxZ - BOX_INSET);
			case SAMPLE_TOP_MAX_X_MAX_Z -> new Vec3(box.maxX - BOX_INSET, box.maxY - BOX_INSET,
					box.maxZ - BOX_INSET);
			case SAMPLE_TRACER_TOP -> new Vec3(centerX, box.maxY - TRACER_INSET, centerZ);
			case SAMPLE_TRACER_BOTTOM -> new Vec3(centerX, box.minY + TRACER_INSET, centerZ);
			default -> throw new IllegalArgumentException("Unknown sample " + index);
		};
	}

	private static boolean isSampleClear(Level level, Vec3 eye, Vec3 sample, Entity clipEntity,
			Set<BlockPos> ignoredBlocks) {
		ClipContext context = new ClipContext(eye, sample, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE,
				clipEntity);

		if (ignoredBlocks.isEmpty()) {
			HitResult hit = level.clip(context);
			return hit.getType() == HitResult.Type.MISS;
		}

		BlockHitResult hit = BlockGetter.traverseBlocks(eye, sample, context, (clip, pos) -> {
			if (ignoredBlocks.contains(pos)) {
				return null;
			}

			BlockState state = level.getBlockState(pos);
			VoxelShape shape = clip.getBlockShape(state, level, pos);
			return level.clipWithInteractionOverride(clip.getFrom(), clip.getTo(), pos, shape, state);
		}, clip -> BlockHitResult.miss(sample, Direction.getApproximateNearest(eye.subtract(sample)),
				BlockPos.containing(sample)));

		return hit == null || hit.getType() == HitResult.Type.MISS;
	}

	private static final class LineSight {
		private final Vec3 eye;
		private final Vec3 target;
		private final boolean visible;

		private LineSight(Vec3 eye, Vec3 target, boolean visible) {
			this.eye = eye;
			this.target = target;
			this.visible = visible;
		}
	}

	/**
	 * Line-of-sight test for Through Walls OFF. A collider ray finds the first
	 * block in the way. Solid, occluding blocks block the view; glass, panes,
	 * leaves and other non-occluding blocks do not, so the ray continues past
	 * them. A closed door still blocks the view.
	 */
	private static boolean lineOfSight(Level level, Vec3 eye, Vec3 target, Entity entity) {
		Vec3 delta = target.subtract(eye);
		double length = delta.length();

		if (length < 1.0E-4) {
			return true;
		}

		Vec3 direction = delta.scale(1.0 / length);
		Vec3 start = eye;

		for (int attempt = 0; attempt < MAX_TRANSPARENT_HITS; attempt++) {
			BlockHitResult hit = level.clip(new ClipContext(start, target, ClipContext.Block.COLLIDER,
					ClipContext.Fluid.NONE, entity));

			if (hit.getType() == HitResult.Type.MISS) {
				return true;
			}

			BlockPos pos = hit.getBlockPos();
			BlockState state = level.getBlockState(pos);

			if (state.canOcclude() || state.getBlock() instanceof DoorBlock && !state.getValue(DoorBlock.OPEN)) {
				return false;
			}

			double exit = exitDistance(hit.getLocation(), direction, pos);

			if (!(exit > 0.0) || !Double.isFinite(exit)) {
				return true;
			}

			start = hit.getLocation().add(direction.scale(exit + 0.001));
		}

		return true;
	}

	/** Distance from a point inside the block cell to its far side along the ray. */
	private static double exitDistance(Vec3 point, Vec3 direction, BlockPos pos) {
		double tx = exitAxis(point.x, direction.x, pos.getX(), pos.getX() + 1.0);
		double ty = exitAxis(point.y, direction.y, pos.getY(), pos.getY() + 1.0);
		double tz = exitAxis(point.z, direction.z, pos.getZ(), pos.getZ() + 1.0);
		return Math.min(tx, Math.min(ty, tz));
	}

	private static double exitAxis(double start, double direction, double min, double max) {
		if (direction > 1.0E-9) {
			return (max - start) / direction;
		}

		if (direction < -1.0E-9) {
			return (min - start) / direction;
		}

		return Double.MAX_VALUE;
	}
}
