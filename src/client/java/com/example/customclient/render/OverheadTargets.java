package com.example.customclient.render;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Function;
import java.util.function.ToDoubleFunction;

import net.minecraft.client.Camera;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * Shared target selection for Healthbars and Nametags.
 *
 * <p>Target Mode chooses which of the otherwise eligible items are kept:
 * <ul>
 * <li><b>All</b> (default): keep every eligible item.</li>
 * <li><b>Nearest</b>: keep only the nearest targets, up to Nearest Targets
 * (1 to 20, default 3), sorted by the camera distance of the entity.</li>
 * <li><b>Crosshair</b>: keep only the item whose interpolated entity bounding
 * box is hit first by the camera view ray through the screen center. When
 * several targets overlap under the crosshair, the nearest hit wins. If no
 * target is under the crosshair, the result is empty.</li>
 * </ul>
 *
 * <p>Selection runs after the module has collected its eligible items, so
 * targets excluded by filters, Friend Handling, Hide Full Health, render
 * distance, Through Walls, distance fade, projection or empty labels do not
 * take a Nearest slot. Crosshair selection uses the same eligible items, so
 * Through Walls OFF still rejects targets hidden behind solid blocks.
 *
 * <p>{@link OverheadLayout} copies the collected lists before it sorts them,
 * so the lists returned here do not need to be mutable.
 */
public final class OverheadTargets {
	public static final String MODE_ALL = "All";
	public static final String MODE_NEAREST = "Nearest";
	public static final String MODE_CROSSHAIR = "Crosshair";
	public static final List<String> MODES = List.of(MODE_ALL, MODE_NEAREST, MODE_CROSSHAIR);
	public static final int DEFAULT_NEAREST = 3;
	public static final int MIN_NEAREST = 1;
	public static final int MAX_NEAREST = 20;
	private static final double AXIS_EPSILON = 1.0E-12;

	private OverheadTargets() {
	}

	/**
	 * Applies Target Mode to collected items. {@code distanceOf} is the camera
	 * distance used by the module, and {@code boundsOf} is the interpolated
	 * entity bounding box used for the crosshair ray test.
	 */
	public static <T> List<T> select(List<T> items, String mode, int nearestTargets, Camera camera,
			ToDoubleFunction<T> distanceOf, Function<T, AABB> boundsOf) {
		if (items.isEmpty() || mode == null || MODE_ALL.equals(mode)) {
			return items;
		}

		if (MODE_NEAREST.equals(mode)) {
			int limit = Math.max(MIN_NEAREST, Math.min(MAX_NEAREST, nearestTargets));

			if (items.size() <= limit) {
				return items;
			}

			List<T> sorted = new ArrayList<>(items);
			sorted.sort(Comparator.comparingDouble(distanceOf));
			return new ArrayList<>(sorted.subList(0, limit));
		}

		if (MODE_CROSSHAIR.equals(mode)) {
			if (camera == null || !camera.isInitialized()) {
				return List.of();
			}

			Vec3 origin = camera.position();
			Vec3 direction = lookDirection(camera);
			T best = null;
			double bestHit = Double.POSITIVE_INFINITY;
			double bestDistance = Double.POSITIVE_INFINITY;

			for (T item : items) {
				double hit = rayHitDistance(boundsOf.apply(item), origin, direction);

				if (hit < 0.0 || hit > bestHit) {
					continue;
				}

				double distance = distanceOf.applyAsDouble(item);

				if (hit < bestHit || distance < bestDistance) {
					best = item;
					bestHit = hit;
					bestDistance = distance;
				}
			}

			return best == null ? List.of() : List.of(best);
		}

		return items;
	}

	private static Vec3 lookDirection(Camera camera) {
		Vector3f forward = new Vector3f(0.0F, 0.0F, -1.0F);
		forward.rotate(camera.rotation());
		return new Vec3(forward.x, forward.y, forward.z);
	}

	/**
	 * Ray-box intersection of the view ray with an axis-aligned box. Returns the
	 * non-negative entry distance, or -1 when the ray misses the box.
	 */
	private static double rayHitDistance(AABB box, Vec3 origin, Vec3 direction) {
		if (box == null || origin == null || direction == null) {
			return -1.0;
		}

		double tMin = 0.0;
		double tMax = Double.POSITIVE_INFINITY;

		for (int axis = 0; axis < 3; axis++) {
			double min;
			double max;
			double originValue;
			double directionValue;

			if (axis == 0) {
				min = box.minX;
				max = box.maxX;
				originValue = origin.x;
				directionValue = direction.x;
			} else if (axis == 1) {
				min = box.minY;
				max = box.maxY;
				originValue = origin.y;
				directionValue = direction.y;
			} else {
				min = box.minZ;
				max = box.maxZ;
				originValue = origin.z;
				directionValue = direction.z;
			}

			if (!Double.isFinite(min) || !Double.isFinite(max) || !Double.isFinite(originValue)
					|| !Double.isFinite(directionValue)) {
				return -1.0;
			}

			if (Math.abs(directionValue) < AXIS_EPSILON) {
				if (originValue < min || originValue > max) {
					return -1.0;
				}

				continue;
			}

			double t1 = (min - originValue) / directionValue;
			double t2 = (max - originValue) / directionValue;

			if (t1 > t2) {
				double swap = t1;
				t1 = t2;
				t2 = swap;
			}

			if (t1 > tMin) {
				tMin = t1;
			}

			if (t2 < tMax) {
				tMax = t2;
			}

			if (tMin > tMax) {
				return -1.0;
			}
		}

		return tMin >= 0.0 && tMin <= tMax ? tMin : -1.0;
	}
}
