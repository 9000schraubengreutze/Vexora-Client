package com.example.customclient.render;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.example.customclient.mod.builtin.NametagsMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

/**
 * Shared overhead layout for Healthbars and Nametags.
 *
 * <p>{@code ModManager.renderHud} starts each HUD pass with
 * {@link #beginFrame()}. On the first request of the pass, both renderers
 * collect their screen items, and the layout sorts its own copies of those
 * lists. Healthbars items are placed nearest first at
 * their anchors: a bar that would overlap an already placed bar moves up, or
 * down for Below placement, with a small gap between items, then tries the
 * other direction. A bar still blocked moves right, or left, in the same row
 * when there is room. If neither works, it takes the nearest free screen
 * position with the same gap, so Healthbars bars never overlap each other; a
 * bar with no free position left is not drawn. Nametags labels are then placed
 * nearest first around every drawn Healthbars indicator and every already
 * placed label. Labels move up above an item they would overlap, or below it
 * when there is no room above, with the same gap; if both directions are
 * blocked, the label takes the nearest free vertical slot, or the position with
 * the least overlap when the screen is too full. Both renderers then draw the
 * same layout, so bars stay clear of each other and labels move apart where
 * there is room.
 */
public final class OverheadLayout {
	/** Gap in pixels kept between placed items, the same gap Nametags used before the shared layout. */
	static final int GAP = 1;
	private static Layout cached;
	/** Reused scratch arrays of the placement helpers; HUD layout runs on the render thread only. */
	private static int[] columnScratch = new int[64];
	private static int[] candidateScratch = new int[64];

	private OverheadLayout() {
	}

	/** Must run once at the start of every HUD pass before the mods draw. */
	public static void beginFrame() {
		cached = null;
	}

	static Layout get(GuiGraphics graphics, Minecraft client) {
		if (cached == null) {
			cached = build(graphics, client);
		}

		return cached;
	}

	private static Layout build(GuiGraphics graphics, Minecraft client) {
		int guiWidth = graphics.guiWidth();
		int guiHeight = graphics.guiHeight();
		// Sort our own copies so the collectors can return any list implementation.
		List<HealthbarsRenderer.BarItem> bars = new ArrayList<>(HealthbarsRenderer.collectItems(graphics, client));
		List<NametagsRenderer.Label> labels = new ArrayList<>(NametagsRenderer.collectLabels(graphics, client));

		if (guiWidth <= 0 || guiHeight <= 0) {
			return new Layout(bars, labels);
		}

		List<int[]> placed = new ArrayList<>(bars.size() + labels.size());
		List<HealthbarsRenderer.BarItem> drawnBars = new ArrayList<>(bars.size());
		Set<Long> fullSizes = new HashSet<>();

		bars.sort(Comparator.comparingDouble(bar -> bar.distance));

		for (HealthbarsRenderer.BarItem bar : bars) {
			long sizeKey = ((long) bar.scaledWidth << 32) | (bar.scaledHeight & 0xFFFFFFFFL);

			// Once no free position exists for a size, adding more placed bars cannot open one.
			if (fullSizes.contains(sizeKey)) {
				continue;
			}

			int[] spot = resolveBarOverlap(placed, bar.x, bar.y, bar.scaledWidth, bar.scaledHeight, guiWidth,
					guiHeight, bar.prefersDown());

			if (spot == null) {
				fullSizes.add(sizeKey);
				continue;
			}

			bar.x = spot[0];
			bar.y = spot[1];
			drawnBars.add(bar);
			placed.add(new int[] {bar.x, bar.y, bar.scaledWidth, bar.scaledHeight});
		}

		labels.sort(Comparator.comparingDouble(label -> label.distance));
		double alignFactor = NametagsRenderer.alignmentFactor(NametagsMod.rules().alignment);

		for (NametagsRenderer.Label label : labels) {
			int x = Math.round(label.anchorX - label.scaledWidth * (float) alignFactor);
			int y = Math.round(label.anchorY - label.scaledHeight);
			x = clampInt(x, 1, Math.max(1, guiWidth - label.scaledWidth - 1));
			y = clampInt(y, 1, Math.max(1, guiHeight - label.scaledHeight - 1));
			y = resolveLabelY(placed, x, y, label.scaledWidth, label.scaledHeight, guiHeight);
			label.x = x;
			label.y = y;
			placed.add(new int[] {x, y, label.scaledWidth, label.scaledHeight});
		}

		return new Layout(drawnBars, labels);
	}

	/**
	 * Places a Healthbars bar away from placed items. It first stacks the bar
	 * outside the first overlap in the preferred vertical direction (up, or
	 * down for Below placement), then the other vertical direction, then moves
	 * it right, or left, in the same row. If neither works, it takes the
	 * nearest free screen position with the same gap. Returns null when no free
	 * position is left, so the bar is not drawn and never overlaps another bar.
	 */
	private static int[] resolveBarOverlap(List<int[]> placed, int x, int y, int width, int height, int guiWidth,
			int guiHeight, boolean preferDown) {
		int vertical = resolveVertical(placed, x, y, width, height, guiHeight, preferDown);

		if (vertical >= 0) {
			return new int[] {x, vertical};
		}

		int horizontal = tryHorizontal(placed, x, y, width, height, guiWidth, true);

		if (horizontal < 0) {
			horizontal = tryHorizontal(placed, x, y, width, height, guiWidth, false);
		}

		if (horizontal >= 0) {
			return new int[] {horizontal, y};
		}

		return findFreeSpot(placed, x, y, width, height, guiWidth, guiHeight, preferDown);
	}

	/**
	 * Finds the screen position nearest to the anchor that does not overlap a
	 * placed item, keeping the same gap. The search checks only columns aligned
	 * with the anchor, the screen edges, and the edges of placed items; in each
	 * column it takes the nearest free vertical slot. Returns null when no free
	 * position is left.
	 */
	private static int[] findFreeSpot(List<int[]> placed, int x, int y, int width, int height, int guiWidth,
			int guiHeight, boolean preferDown) {
		int maxX = Math.max(1, guiWidth - width - 1);
		int maxY = Math.max(1, guiHeight - height - 1);
		int anchorX = clampInt(x, 1, maxX);
		int anchorY = clampInt(y, 1, maxY);
		int neededColumns = placed.size() * 2 + 3;

		if (columnScratch.length < neededColumns) {
			columnScratch = new int[neededColumns];
		}

		int[] columns = columnScratch;
		int columnCount = 0;
		columns[columnCount++] = anchorX;
		columns[columnCount++] = 1;
		columns[columnCount++] = maxX;

		for (int[] rect : placed) {
			columns[columnCount++] = rect[0] - width - GAP;
			columns[columnCount++] = rect[0] + rect[2] + GAP;
		}

		int[] best = null;
		long bestDistance = Long.MAX_VALUE;
		int bestSide = Integer.MAX_VALUE;
		int bestHorizontal = Integer.MAX_VALUE;

		for (int i = 0; i < columnCount; i++) {
			int candidateX = columns[i];

			if (candidateX < 1 || candidateX > maxX) {
				continue;
			}

			int up = tryVertical(placed, candidateX, anchorY, width, height, guiHeight, false);
			int down = tryVertical(placed, candidateX, anchorY, width, height, guiHeight, true);

			if (up < 0 && down < 0) {
				continue;
			}

			int candidateY;

			if (up < 0) {
				candidateY = down;
			} else if (down < 0) {
				candidateY = up;
			} else {
				int upDistance = anchorY - up;
				int downDistance = down - anchorY;

				if (upDistance < downDistance) {
					candidateY = up;
				} else if (downDistance < upDistance) {
					candidateY = down;
				} else {
					candidateY = preferDown ? down : up;
				}
			}

			long dx = (long) candidateX - anchorX;
			long dy = (long) candidateY - anchorY;
			long distance = dx * dx + dy * dy;
			int side = preferDown ? (dy < 0L ? 1 : 0) : (dy > 0L ? 1 : 0);
			int horizontal = dx == 0L ? 0 : dx > 0L ? 1 : 2;

			if (best == null || distance < bestDistance || distance == bestDistance
					&& (side < bestSide || side == bestSide && horizontal < bestHorizontal)) {
				best = new int[] {candidateX, candidateY};
				bestDistance = distance;
				bestSide = side;
				bestHorizontal = horizontal;
			}
		}

		return best;
	}

	/** Places a Nametags label vertically: up above overlaps, then down, then the best fallback slot. */
	private static int resolveLabelY(List<int[]> placed, int x, int y, int width, int height, int guiHeight) {
		int resolved = resolveVertical(placed, x, y, width, height, guiHeight, false);

		if (resolved >= 0) {
			return resolved;
		}

		return bestFallback(placed, x, y, width, height, guiHeight, false);
	}

	/**
	 * Stacks an item vertically outside the first overlap, in the preferred
	 * direction first and the other direction second. Returns -1 when the top
	 * or bottom edge blocks both directions.
	 */
	private static int resolveVertical(List<int[]> placed, int x, int y, int width, int height, int guiHeight,
			boolean preferDown) {
		int first = tryVertical(placed, x, y, width, height, guiHeight, preferDown);

		if (first >= 0) {
			return first;
		}

		return tryVertical(placed, x, y, width, height, guiHeight, !preferDown);
	}

	/** Moves an item up or down while overlapping a placed item, or returns -1 at the screen edge. */
	private static int tryVertical(List<int[]> placed, int x, int y, int width, int height, int guiHeight,
			boolean down) {
		int position = y;

		for (int attempt = 0; attempt <= placed.size(); attempt++) {
			int[] hit = firstOverlap(placed, x, position, width, height);

			if (hit == null) {
				return position;
			}

			if (down) {
				int below = hit[1] + hit[3] + GAP;

				if (below + height > guiHeight - 1) {
					return -1;
				}

				position = below;
			} else {
				int above = hit[1] - height - GAP;

				if (above < 1) {
					return -1;
				}

				position = above;
			}
		}

		return -1;
	}

	/** Moves an item right or left in the same row while overlapping a placed item, or returns -1 at the screen edge. */
	private static int tryHorizontal(List<int[]> placed, int x, int y, int width, int height, int guiWidth,
			boolean right) {
		int position = x;

		for (int attempt = 0; attempt <= placed.size(); attempt++) {
			int[] hit = firstOverlap(placed, position, y, width, height);

			if (hit == null) {
				return position;
			}

			if (right) {
				int next = hit[0] + hit[2] + GAP;

				if (next + width > guiWidth - 1) {
					return -1;
				}

				position = next;
			} else {
				int next = hit[0] - width - GAP;

				if (next < 1) {
					return -1;
				}

				position = next;
			}
		}

		return -1;
	}

	private static int bestFallback(List<int[]> placed, int x, int y, int width, int height, int guiHeight,
			boolean preferDown) {
		int maxY = Math.max(1, guiHeight - height - 1);
		int bestY = clampInt(y, 1, maxY);
		int bestCount = overlapCount(placed, x, bestY, width, height);
		long bestArea = overlapArea(placed, x, bestY, width, height);
		int bestDistance = Math.abs(bestY - y);
		int neededCandidates = placed.size() * 2 + 2;

		if (candidateScratch.length < neededCandidates) {
			candidateScratch = new int[neededCandidates];
		}

		int[] candidates = candidateScratch;
		int candidateCount = 0;
		candidates[candidateCount++] = 1;
		candidates[candidateCount++] = maxY;

		for (int[] rect : placed) {
			candidates[candidateCount++] = rect[1] - height - GAP;
			candidates[candidateCount++] = rect[1] + rect[3] + GAP;
		}

		for (int index = 0; index < candidateCount; index++) {
			int candidate = candidates[index];

			if (candidate < 1 || candidate > maxY) {
				continue;
			}

			int count = overlapCount(placed, x, candidate, width, height);
			long area = overlapArea(placed, x, candidate, width, height);
			int distance = Math.abs(candidate - y);
			boolean better;

			if (count != bestCount) {
				better = count < bestCount;
			} else if (area != bestArea) {
				better = area < bestArea;
			} else if (distance != bestDistance) {
				better = distance < bestDistance;
			} else {
				better = preferDown ? candidate > bestY : candidate < bestY;
			}

			if (better) {
				bestY = candidate;
				bestCount = count;
				bestArea = area;
				bestDistance = distance;
			}
		}

		return bestY;
	}

	private static int overlapCount(List<int[]> placed, int x, int y, int width, int height) {
		int count = 0;

		for (int[] rect : placed) {
			if (overlaps(rect, x, y, width, height)) {
				count++;
			}
		}

		return count;
	}

	private static long overlapArea(List<int[]> placed, int x, int y, int width, int height) {
		long area = 0L;

		for (int[] rect : placed) {
			if (overlaps(rect, x, y, width, height)) {
				int overlapWidth = Math.min(x + width, rect[0] + rect[2]) - Math.max(x, rect[0]);
				int overlapHeight = Math.min(y + height, rect[1] + rect[3]) - Math.max(y, rect[1]);
				area += (long) Math.max(0, overlapWidth) * Math.max(0, overlapHeight);
			}
		}

		return area;
	}

	private static int[] firstOverlap(List<int[]> placed, int x, int y, int width, int height) {
		for (int[] rect : placed) {
			if (overlaps(rect, x, y, width, height)) {
				return rect;
			}
		}

		return null;
	}

	private static boolean overlaps(int[] rect, int x, int y, int width, int height) {
		return x < rect[0] + rect[2] + GAP && x + width + GAP > rect[0]
				&& y < rect[1] + rect[3] + GAP && y + height + GAP > rect[1];
	}

	private static int clampInt(int value, int min, int max) {
		return Math.max(min, Math.min(max, value));
	}

	/** One HUD pass: Healthbars items sorted nearest first (drawn far to near) and placed Nametags labels. */
	static final class Layout {
		final List<HealthbarsRenderer.BarItem> bars;
		final List<NametagsRenderer.Label> labels;

		Layout(List<HealthbarsRenderer.BarItem> bars, List<NametagsRenderer.Label> labels) {
			this.bars = bars;
			this.labels = labels;
		}
	}
}
