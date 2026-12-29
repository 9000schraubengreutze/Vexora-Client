package com.example.customclient.render;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import com.example.customclient.mod.builtin.PearlTrajectoryMod;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.entity.projectile.arrow.ThrownTrident;
import net.minecraft.world.entity.projectile.hurtingprojectile.windcharge.WindCharge;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownSplashPotion;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/**
 * Draws the PearlTrajectory predictions for {@link PearlTrajectoryMod}.
 *
 * <p>Every trajectory is added to the per-frame gizmo collector of the level
 * renderer by {@code LevelRendererEspMixin}. The game draws the lines and
 * landing boxes in its normal depth-tested world passes and restores the
 * render state itself, so this mod never changes OpenGL or GUI state.
 *
 * <p>The simulation uses the same per-tick order as the vanilla projectile
 * classes:
 * <ul>
 * <li>Throwable projectiles (Ender Pearl, Splash Potion): apply gravity, then
 * apply air drag 0.99 or water drag 0.8, then move and test the block
 * collision along the movement.</li>
 * <li>Wind Charge: velocity stays constant (no gravity and no drag), so its
 * straight path and hit use one block raycast.</li>
 * <li>Arrow: move along the current velocity and test the block collision,
 * then apply air drag 0.99 (water drag 0.6 in water) and gravity 0.05.</li>
 * </ul>
 *
 * <p>In-flight paths simulate from the entity tick position and draw a short
 * connector from the interpolated render position, so the line stays attached
 * to the moving entity without shifting the landing prediction.
 *
 * <p>Each frame does at most one held preview and up to
 * {@value #MAX_IN_FLIGHT_PROJECTILES} in-flight projectiles, with Ender Pearls
 * handled first. The loop uses primitive state, reuses one mutable block
 * position for the water test and emits each path segment directly instead of
 * building a point list, so the frame cost stays bounded by Max Simulation
 * Steps. Water drag uses the water state at the start of each simulated tick.
 * Liquid collision is not simulated; only the drag difference applies.
 */
public final class PearlTrajectoryRenderer {
	/** Cap of in-flight projectiles simulated in one frame. */
	private static final int MAX_IN_FLIGHT_PROJECTILES = 16;
	private static final double MIN_SPEED_SQ = 1.0E-8;
	private static final double MIN_LINE_LENGTH_SQ = 1.0E-8;
	private static final double LANDING_HALF_SIZE = 0.2;
	private static final double LANDING_FACE_OFFSET = 0.23;
	private static final int LANDING_FILL_ALPHA = 64;
	private static final double DEG_TO_RAD = Math.PI / 180.0;

	/** One built path: the start point, the following points and the impact box. */
	private static final class PathState {
		private final List<Vec3> points = new ArrayList<>();
		private Vec3 start = Vec3.ZERO;
		private boolean hasHit;
		private AABB landingBox;
		private long gameTime = Long.MIN_VALUE;
		private Kind kind;
		private double x;
		private double y;
		private double z;
		private double vx;
		private double vy;
		private double vz;
		private int maxSteps = -1;
		private long lastSeenFrame;
	}

	/** In-flight paths, rebuilt only when the entity or game tick changes. */
	private static final Map<Entity, PathState> CACHED_PATHS = new IdentityHashMap<>();
	private static final PathState PREVIEW_PATH = new PathState();
	private static ClientLevel cachedLevel;
	private static long renderFrame;

	private PearlTrajectoryRenderer() {
	}

	/** Drops the cached paths, their world and entity references. */
	public static void clearCache() {
		CACHED_PATHS.clear();
		cachedLevel = null;
		PREVIEW_PATH.points.clear();
		PREVIEW_PATH.start = Vec3.ZERO;
		PREVIEW_PATH.hasHit = false;
		PREVIEW_PATH.landingBox = null;
	}

	private enum Kind {
		PEARL(0.03, 0.99, 0.8),
		SPLASH_POTION(0.05, 0.99, 0.8),
		WIND_CHARGE(0.0, 1.0, 1.0),
		ARROW(0.05, 0.99, 0.6);

		final double gravity;
		final double airDrag;
		final double waterDrag;

		Kind(double gravity, double airDrag, double waterDrag) {
			this.gravity = gravity;
			this.airDrag = airDrag;
			this.waterDrag = waterDrag;
		}
	}

	/** One held-item preview start state. */
	private record PreviewShot(Kind kind, double x, double y, double z, double vx, double vy, double vz) {
	}

	/**
	 * Adds the PearlTrajectory geometry to the gizmo collector of the level
	 * renderer. Called by {@code LevelRendererEspMixin} at the head of
	 * {@code LevelRenderer.renderLevel}, before the game finalizes and draws
	 * the collected gizmos of this frame.
	 */
	public static void emitWorldGizmos(LevelRenderer renderer, Camera camera, float partialTick) {
		PearlTrajectoryMod mod = PearlTrajectoryMod.active();
		Minecraft client = Minecraft.getInstance();
		ClientLevel level = client.level;
		LocalPlayer player = client.player;

		if (mod == null || level == null || player == null) {
			clearCache();
			return;
		}

		boolean preview = mod.previewHeldItem();
		boolean trackPearls = mod.trackInFlightPearls();
		boolean trackWind = mod.trackWindCharges();
		boolean trackArrows = mod.trackArrows();
		boolean trackPotions = mod.trackPotions();
		boolean inFlight = trackPearls || trackWind || trackArrows || trackPotions;

		if (!preview && !inFlight) {
			clearCache();
			return;
		}

		if (cachedLevel != level) {
			CACHED_PATHS.clear();
			cachedLevel = level;
		}

		if (inFlight) {
			renderFrame++;
		} else {
			CACHED_PATHS.clear();
		}

		float width = (float) mod.lineWidth();
		int lineColor = mod.lineColor();
		int landingColor = mod.landingColor();
		boolean landingBox = mod.showLandingBox();
		int maxSteps = Math.max(1, mod.maxSimulationSteps());

		try (Gizmos.TemporaryCollection collection = renderer.collectPerFrameGizmos()) {
			if (preview) {
				emitHeldPreview(level, player, partialTick, mod, width, lineColor, landingColor, landingBox, maxSteps);
			}

			if (inFlight) {
				emitInFlight(level, partialTick, width, lineColor, landingColor, landingBox, maxSteps,
						trackPearls, trackWind, trackArrows, trackPotions);
				CACHED_PATHS.values().removeIf(path -> path.lastSeenFrame != renderFrame);
			}
		}
	}

	private static void emitHeldPreview(ClientLevel level, LocalPlayer player, float partialTick, PearlTrajectoryMod mod,
			float width, int lineColor, int landingColor, boolean landingBox, int maxSteps) {
		if (player.isSpectator() || player.isDeadOrDying()) {
			return;
		}

		PreviewShot shot = shotForStack(player, player.getMainHandItem(), partialTick, mod);

		if (shot == null) {
			shot = shotForStack(player, player.getOffhandItem(), partialTick, mod);
		}

		if (shot == null) {
			return;
		}

		buildPath(level, PREVIEW_PATH, shot.kind, shot.x, shot.y, shot.z, shot.vx, shot.vy, shot.vz, maxSteps,
				CollisionContext.of(player));
		emitPath(PREVIEW_PATH, null, width, lineColor, landingColor, landingBox);
	}

	private static PreviewShot shotForStack(LocalPlayer player, ItemStack stack, float partialTick, PearlTrajectoryMod mod) {
		if (stack == null || stack.isEmpty()) {
			return null;
		}

		Kind kind;
		float speed;
		float pitchOffset;
		boolean addPlayerMotion;
		boolean eyeHeightOrigin;

		if (stack.is(Items.ENDER_PEARL)) {
			kind = Kind.PEARL;
			speed = 1.5F;
			pitchOffset = 0.0F;
			addPlayerMotion = true;
			eyeHeightOrigin = false;
		} else if (stack.is(Items.WIND_CHARGE)) {
			if (!mod.trackWindCharges()) {
				return null;
			}

			kind = Kind.WIND_CHARGE;
			speed = 1.5F;
			pitchOffset = 0.0F;
			addPlayerMotion = true;
			eyeHeightOrigin = true;
		} else if (stack.is(Items.SPLASH_POTION)) {
			if (!mod.trackPotions()) {
				return null;
			}

			kind = Kind.SPLASH_POTION;
			speed = 0.5F;
			pitchOffset = -20.0F;
			addPlayerMotion = true;
			eyeHeightOrigin = false;
		} else if (stack.is(Items.ARROW) || stack.is(Items.SPECTRAL_ARROW) || stack.is(Items.TIPPED_ARROW)) {
			if (!mod.trackArrows()) {
				return null;
			}

			kind = Kind.ARROW;
			speed = 3.0F;
			pitchOffset = 0.0F;
			addPlayerMotion = true;
			eyeHeightOrigin = false;
		} else if (stack.is(Items.BOW)) {
			if (!mod.trackArrows() || !player.isUsingItem() || !player.getUseItem().is(Items.BOW)) {
				return null;
			}

			float power = BowItem.getPowerForTime(player.getTicksUsingItem());

			if (power < 0.1F) {
				return null;
			}

			kind = Kind.ARROW;
			speed = power * 3.0F;
			pitchOffset = 0.0F;
			addPlayerMotion = true;
			eyeHeightOrigin = false;
		} else if (stack.is(Items.CROSSBOW)) {
			if (!mod.trackArrows() || !CrossbowItem.isCharged(stack)) {
				return null;
			}

			ChargedProjectiles charged = stack.get(DataComponents.CHARGED_PROJECTILES);

			if (charged == null || charged.isEmpty() || charged.contains(Items.FIREWORK_ROCKET)) {
				return null;
			}

			kind = Kind.ARROW;
			speed = 3.15F;
			pitchOffset = 0.0F;
			addPlayerMotion = false;
			eyeHeightOrigin = false;
		} else {
			return null;
		}

		// Same direction math as Projectile.shootFromRotation: the offset applies to pitch only,
		// then the vector is normalized and scaled to the launch speed.
		float pitch = player.getViewXRot(partialTick);
		float yaw = player.getViewYRot(partialTick);
		double yawRad = yaw * DEG_TO_RAD;
		double pitchRad = pitch * DEG_TO_RAD;
		double dx = -Math.sin(yawRad) * Math.cos(pitchRad);
		double dy = -Math.sin((pitch + pitchOffset) * DEG_TO_RAD);
		double dz = Math.cos(yawRad) * Math.cos(pitchRad);
		double length = Math.sqrt(dx * dx + dy * dy + dz * dz);

		if (length < 1.0E-7) {
			return null;
		}

		double vx = dx / length * speed;
		double vy = dy / length * speed;
		double vz = dz / length * speed;

		if (addPlayerMotion) {
			Vec3 known = player.getKnownMovement();
			vx += known.x;
			vz += known.z;

			if (!player.onGround()) {
				vy += known.y;
			}
		}

		Vec3 eye = player.getEyePosition(partialTick);
		double x = eye.x;
		double y = eye.y - (eyeHeightOrigin ? 0.0 : 0.1);
		double z = eye.z;
		return new PreviewShot(kind, x, y, z, vx, vy, vz);
	}

	private static void emitInFlight(ClientLevel level, float partialTick, float width, int lineColor, int landingColor,
			boolean landingBox, int maxSteps, boolean trackPearls, boolean trackWind, boolean trackArrows,
			boolean trackPotions) {
		List<Entity> entities = RenderFrame.entities(level);
		int remaining = MAX_IN_FLIGHT_PROJECTILES;

		// Track Ender Pearls first so the core feature is never crowded out by other projectiles.
		if (trackPearls) {
			for (Entity entity : entities) {
				if (remaining <= 0) {
					break;
				}

				if (entity instanceof ThrownEnderpearl && !entity.isRemoved()) {
					if (emitEntityTrajectory(level, entity, Kind.PEARL, partialTick, width, lineColor, landingColor,
							landingBox, maxSteps)) {
						remaining--;
					}
				}
			}
		}

		if (remaining <= 0 || (!trackWind && !trackArrows && !trackPotions)) {
			return;
		}

		for (Entity entity : entities) {
			if (remaining <= 0) {
				break;
			}

			if (entity == null || entity.isRemoved()) {
				continue;
			}

			Kind kind = null;

			if (trackWind && entity instanceof WindCharge) {
				kind = Kind.WIND_CHARGE;
			} else if (trackPotions && entity instanceof ThrownSplashPotion) {
				kind = Kind.SPLASH_POTION;
			} else if (trackArrows && entity instanceof AbstractArrow && !(entity instanceof ThrownTrident)) {
				kind = Kind.ARROW;
			}

			if (kind != null && emitEntityTrajectory(level, entity, kind, partialTick, width, lineColor, landingColor,
					landingBox, maxSteps)) {
				remaining--;
			}
		}
	}

	private static boolean emitEntityTrajectory(ClientLevel level, Entity entity, Kind kind, float partialTick,
			float width, int lineColor, int landingColor, boolean landingBox, int maxSteps) {
		Vec3 movement = entity.getDeltaMovement();

		if (movement.lengthSqr() < MIN_SPEED_SQ) {
			return false;
		}

		Vec3 visualStart = entity.getPosition(partialTick);
		Vec3 tickStart = entity.position();
		PathState path = cachedPath(level, entity, kind, tickStart, movement, maxSteps);
		emitPath(path, visualStart, width, lineColor, landingColor, landingBox);
		return true;
	}

	private static PathState cachedPath(ClientLevel level, Entity entity, Kind kind, Vec3 tickStart, Vec3 movement,
			int maxSteps) {
		PathState path = CACHED_PATHS.get(entity);

		if (path == null) {
			path = new PathState();
			CACHED_PATHS.put(entity, path);
		}

		path.lastSeenFrame = renderFrame;
		long gameTime = level.getGameTime();

		if (path.gameTime != gameTime || path.kind != kind || path.maxSteps != maxSteps
				|| path.x != tickStart.x || path.y != tickStart.y || path.z != tickStart.z
				|| path.vx != movement.x || path.vy != movement.y || path.vz != movement.z) {
			path.gameTime = gameTime;
			path.kind = kind;
			path.maxSteps = maxSteps;
			path.x = tickStart.x;
			path.y = tickStart.y;
			path.z = tickStart.z;
			path.vx = movement.x;
			path.vy = movement.y;
			path.vz = movement.z;
			buildPath(level, path, kind, tickStart.x, tickStart.y, tickStart.z, movement.x, movement.y, movement.z,
					maxSteps, CollisionContext.of(entity));
		}

		return path;
	}

	/**
	 * Builds the flight path once for the given start state. The points list
	 * holds the start and every following point, so the caller can emit the
	 * same path on every render frame of the same game tick.
	 */
	private static void buildPath(Level level, PathState path, Kind kind, double x, double y, double z, double vx,
			double vy, double vz, int maxSteps, CollisionContext context) {
		path.points.clear();
		path.hasHit = false;
		path.landingBox = null;

		if (vx * vx + vy * vy + vz * vz < MIN_SPEED_SQ) {
			return;
		}

		Vec3 start = new Vec3(x, y, z);
		path.start = start;
		path.points.add(start);

		if (kind == Kind.WIND_CHARGE) {
			Vec3 end = new Vec3(start.x + vx * maxSteps, start.y + vy * maxSteps, start.z + vz * maxSteps);
			BlockHitResult hit = clip(level, start, end, context);

			if (isBlockHit(hit)) {
				recordHit(path, hit);
			} else {
				path.points.add(end);
			}

			return;
		}

		BlockPos.MutableBlockPos fluidPos = new BlockPos.MutableBlockPos();
		Vec3 previous = start;
		boolean arrow = kind == Kind.ARROW;

		for (int step = 0; step < maxSteps; step++) {
			boolean inWater = isInWater(level, fluidPos, x, y, z);
			double drag = inWater ? kind.waterDrag : kind.airDrag;

			if (!arrow) {
				// Throwable projectiles: apply gravity and inertia before the move.
				vy -= kind.gravity;
				vx *= drag;
				vy *= drag;
				vz *= drag;
			}

			double nextX = x + vx;
			double nextY = y + vy;
			double nextZ = z + vz;
			Vec3 next = new Vec3(nextX, nextY, nextZ);
			BlockHitResult hit = clip(level, previous, next, context);

			if (isBlockHit(hit)) {
				recordHit(path, hit);
				return;
			}

			path.points.add(next);
			previous = next;
			x = nextX;
			y = nextY;
			z = nextZ;

			if (arrow) {
				// Arrows move first, then apply inertia and gravity.
				vx *= drag;
				vy = vy * drag - kind.gravity;
				vz *= drag;
			}
		}
	}

	private static void recordHit(PathState path, BlockHitResult hit) {
		Vec3 impact = hit.getLocation();
		path.points.add(impact);
		path.hasHit = true;
		Direction direction = hit.getDirection();
		double centerX = impact.x + direction.getStepX() * LANDING_FACE_OFFSET;
		double centerY = impact.y + direction.getStepY() * LANDING_FACE_OFFSET;
		double centerZ = impact.z + direction.getStepZ() * LANDING_FACE_OFFSET;
		path.landingBox = new AABB(centerX - LANDING_HALF_SIZE, centerY - LANDING_HALF_SIZE,
				centerZ - LANDING_HALF_SIZE, centerX + LANDING_HALF_SIZE, centerY + LANDING_HALF_SIZE,
				centerZ + LANDING_HALF_SIZE);
	}

	private static void emitPath(PathState path, Vec3 connectorFrom, float width, int lineColor, int landingColor,
			boolean landingBox) {
		if (path.points.isEmpty()) {
			return;
		}

		if (connectorFrom != null) {
			emitSegment(connectorFrom, path.start, lineColor, width);
		}

		for (int index = 0; index + 1 < path.points.size(); index++) {
			emitSegment(path.points.get(index), path.points.get(index + 1), lineColor, width);
		}

		if (path.hasHit && landingBox && path.landingBox != null) {
			int fill = (landingColor & 0xFFFFFF) | (LANDING_FILL_ALPHA << 24);
			Gizmos.cuboid(path.landingBox, GizmoStyle.strokeAndFill(landingColor, width, fill));
		}
	}

	private static BlockHitResult clip(Level level, Vec3 from, Vec3 to, CollisionContext context) {
		return level.clipIncludingBorder(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE,
				context));
	}

	private static boolean isBlockHit(BlockHitResult hit) {
		return hit != null && hit.getType() == HitResult.Type.BLOCK;
	}

	private static boolean isInWater(Level level, BlockPos.MutableBlockPos pos, double x, double y, double z) {
		pos.set(x, y, z);
		return level.getFluidState(pos).is(FluidTags.WATER);
	}

	private static void emitSegment(Vec3 from, Vec3 to, int color, float width) {
		if (from.distanceToSqr(to) >= MIN_LINE_LENGTH_SQ) {
			Gizmos.line(from, to, color, width);
		}
	}
}
