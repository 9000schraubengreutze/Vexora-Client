package com.example.customclient.render;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import com.example.customclient.mixin.GameRendererAccessor;
import com.example.customclient.mod.builtin.EspMod;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.gizmos.GizmoProperties;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * Draws the Entity ESP indicators for {@link EspMod}.
 *
 * <p>World parts (3D Box, Corner Box) are added to the vanilla gizmo
 * collector of the level renderer at the start of {@code LevelRenderer.renderLevel}
 * (see {@code LevelRendererEspMixin}). The game renders them in its own passes:
 * in the main pass with depth testing, or in the late debug pass with the
 * depth buffer cleared when {@code setAlwaysOnTop()} was called for Through
 * Walls. This mod never changes OpenGL or render states itself.
 *
 * <p>Screen parts (2D Box, Outline, Tracers, labels) are drawn in the HUD
 * layer, above the world. The
 * entity bounding box is moved to its interpolated position and projected with
 * the camera rotation, the field of view and the projection matrix of this
 * frame, so the overlays follow camera rotation, perspective and entity
 * movement. Entities behind the camera are skipped; boxes that cross the near
 * plane are clipped against it before projection.
 *
 * <p>The entity list and the box clear-view test come from the shared
 * {@link RenderFrame} cache: the frame reads the entities once and keeps the
 * box ray results per clip entity, camera position, box and ignored block set,
 * shared by Entity ESP, ItemESP and ChestESP. ChestESP passes the container's
 * own block positions as ignored blocks, so a container does not hide its own
 * box. Tracers reuses the same cache entry and its center ray when the box
 * matches.
 *
 * <p>Glow hands the selected entities to the vanilla entity outline pass:
 * {@link #forceGlow(Entity)} makes the game treat the entity as glowing and
 * {@link #glowColor(Entity)} gives it the ESP color. The mixins
 * {@code MinecraftGlowMixin} and {@code EntityGlowMixin} call both.
 */
public final class EspRenderer {
	private static final float NEAR_PLANE = 0.05F;
	private static final double SCREEN_LIMIT = 30_000.0;
	private static final float EDGE_LIMIT = 4_000.0F;
	private static final int TEXT_COLOR = 0xFFF3F4F6;
	private static final int ICON_STEP = 18;
	private static final EquipmentSlot[] ARMOR_SLOTS = {
		EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
	};

	private EspRenderer() {
	}

	// ----- World-space gizmos: 3D Box, Corner Box. -----

	private static boolean usesWorldGizmos(EspMod mod) {
		String mode = mod.mode();
		return EspMod.MODE_3D.equals(mode) || EspMod.MODE_CORNER.equals(mode);
	}

	/**
	 * Adds the world-space ESP geometry to the gizmo collector of the level
	 * renderer. Called by {@code LevelRendererEspMixin} at the head of
	 * {@code LevelRenderer.renderLevel}, before the game finalizes and draws
	 * the collected gizmos of this frame.
	 */
	public static void emitWorldGizmos(LevelRenderer renderer, Camera camera, float partialTick) {
		EspMod mod = EspMod.active();

		if (mod == null || !usesWorldGizmos(mod)) {
			return;
		}

		Minecraft client = Minecraft.getInstance();
		ClientLevel level = client.level;
		LocalPlayer player = client.player;

		if (level == null || player == null || !camera.isInitialized()) {
			return;
		}

		try (Gizmos.TemporaryCollection collection = renderer.collectPerFrameGizmos()) {
			Vec3 cameraPos = camera.position();
			double maxDistance = mod.renderDistance();
			double maxDistanceSq = maxDistance * maxDistance;
			String mode = mod.mode();

			for (Entity entity : RenderFrame.entities(level)) {
				if (!mod.isTarget(entity, player, camera.entity())) {
					continue;
				}

				Vec3 pos = entity.getPosition(partialTick);
				double distanceSq = cameraPos.distanceToSqr(pos);

				if (distanceSq > maxDistanceSq) {
					continue;
				}

				AABB box = entityBounds(entity, pos);
				int color = mod.colorFor(entity, Math.sqrt(distanceSq), player);

				if (EspMod.MODE_3D.equals(mode)) {
					float width = (float) mod.outlineThickness();
					int fillAlpha = (int) Math.round(mod.boxOpacity() * 255.0);
					GizmoStyle style = fillAlpha > 0
							? GizmoStyle.strokeAndFill(color, width, withAlpha(color, fillAlpha))
							: GizmoStyle.stroke(color, width);
					GizmoProperties properties = Gizmos.cuboid(box, style);

					if (mod.throughWalls()) {
						properties.setAlwaysOnTop();
					}
				} else if (EspMod.MODE_CORNER.equals(mode)) {
					emitCornerBox(box, color, (float) mod.outlineThickness(), mod.throughWalls());
				}
			}
		}
	}

	/**
	 * Adds a 3D box that only shows its eight corners: three short lines along
	 * the edges at each corner of the bounding box.
	 */
	private static void emitCornerBox(AABB box, int color, float width, boolean alwaysOnTop) {
		double[] xs = {box.minX, box.maxX};
		double[] ys = {box.minY, box.maxY};
		double[] zs = {box.minZ, box.maxZ};
		double edgeX = (box.maxX - box.minX) * 0.22;
		double edgeY = (box.maxY - box.minY) * 0.22;
		double edgeZ = (box.maxZ - box.minZ) * 0.22;

		for (int ix = 0; ix < 2; ix++) {
			for (int iy = 0; iy < 2; iy++) {
				for (int iz = 0; iz < 2; iz++) {
					double x = xs[ix];
					double y = ys[iy];
					double z = zs[iz];
					double dx = ix == 0 ? edgeX : -edgeX;
					double dy = iy == 0 ? edgeY : -edgeY;
					double dz = iz == 0 ? edgeZ : -edgeZ;
					emitLine(new Vec3(x, y, z), new Vec3(x + dx, y, z), color, width, alwaysOnTop);
					emitLine(new Vec3(x, y, z), new Vec3(x, y + dy, z), color, width, alwaysOnTop);
					emitLine(new Vec3(x, y, z), new Vec3(x, y, z + dz), color, width, alwaysOnTop);
				}
			}
		}
	}

	private static void emitLine(Vec3 from, Vec3 to, int color, float width, boolean alwaysOnTop) {
		GizmoProperties properties = Gizmos.line(from, to, color, width);

		if (alwaysOnTop) {
			properties.setAlwaysOnTop();
		}
	}

	// ----- Glow mode hooks. -----

	/**
	 * Returned by {@link #glowColor} when an entity keeps its normal glow
	 * color. Every 0xRRGGBB value, pure black 0x000000 included, is a valid
	 * ESP glow color.
	 */
	public static final int NO_GLOW = -1;

	/**
	 * Tells whether the entity must glow for Glow mode. Called by
	 * {@code MinecraftGlowMixin} from {@code Minecraft.shouldEntityAppearGlowing}.
	 */
	public static boolean forceGlow(Entity entity) {
		return glowColor(entity) != NO_GLOW;
	}

	/**
	 * The glow color (0xRRGGBB) for Glow mode, or {@link #NO_GLOW} when the
	 * entity keeps its normal glow color. Called by {@code EntityGlowMixin}
	 * from {@code Entity.getTeamColor}. Uses the same target rules, render
	 * distance and camera-to-entity distance as the other ESP modes.
	 */
	public static int glowColor(Entity entity) {
		EspMod mod = EspMod.active();

		if (mod == null || !EspMod.MODE_GLOW.equals(mod.mode())) {
			return NO_GLOW;
		}

		Minecraft client = Minecraft.getInstance();
		LocalPlayer player = client.player;

		if (player == null || client.level == null || !mod.isTarget(entity, player, client.getCameraEntity())) {
			return NO_GLOW;
		}

		Camera camera = client.gameRenderer.getMainCamera();
		Vec3 origin = camera.isInitialized() ? camera.position() : player.position();
		double maxDistance = mod.renderDistance();
		double distanceSq = origin.distanceToSqr(entity.position());

		if (distanceSq > maxDistance * maxDistance) {
			return NO_GLOW;
		}

		return mod.colorFor(entity, Math.sqrt(distanceSq), player) & 0xFFFFFF;
	}

	// ----- HUD layer: 2D Box, Outline, Tracers, labels. -----

	/**
	 * Draws the screen-space ESP parts. Called by {@link EspMod#onHudRender}.
	 */
	public static void renderHud(GuiGraphics graphics, Minecraft client, EspMod mod) {
		ClientLevel level = client.level;
		LocalPlayer player = client.player;

		if (level == null || player == null) {
			return;
		}

		String mode = mod.mode();
		boolean drawBox = EspMod.MODE_2D.equals(mode);
		boolean drawOutline = EspMod.MODE_OUTLINE.equals(mode);
		boolean drawTracers = EspMod.MODE_TRACERS.equals(mode);
		boolean labelSettings = mod.showName() || mod.showDistance() || mod.showHealth() || mod.showArmor()
				|| mod.showItems();
		boolean labels = labelSettings || mod.markEnabled();

		if (!drawBox && !drawOutline && !drawTracers && !labels) {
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
		double maxDistance = mod.renderDistance();
		double maxDistanceSq = maxDistance * maxDistance;
		Font font = client.font;
		boolean checkVisibility = !mod.throughWalls();
		float[] screen = new float[2];
		float[] corners = new float[16];
		List<String> labelLines = new ArrayList<>();
		List<ItemStack> labelIcons = new ArrayList<>();

		for (Entity entity : RenderFrame.entities(level)) {
			if (!mod.isTarget(entity, player, camera.entity())) {
				continue;
			}

			Vec3 pos = entity.getPosition(partialTick);
			double distanceSq = cameraPos.distanceToSqr(pos);

			if (distanceSq > maxDistanceSq) {
				continue;
			}

			AABB box = entityBounds(entity, pos);

			if (!projector.isInFront(boxCenterX(box), boxCenterY(box), boxCenterZ(box))) {
				continue;
			}

			if (checkVisibility && !isVisible(level, cameraPos, box, entity)) {
				continue;
			}

			double distance = Math.sqrt(distanceSq);
			int color = mod.colorFor(entity, distance, player);

			if (drawBox) {
				projectBox(projector, box, corners);
				drawScreenBox(graphics, corners, color, mod);
			} else if (drawOutline) {
				projectBox(projector, box, corners);
				drawSilhouette(graphics, corners, color, mod, guiWidth, guiHeight);
			} else if (drawTracers) {
				drawTracer(graphics, projector, screen, box, color, mod, guiWidth, guiHeight);
			}

			if (labels) {
				String tag = mod.tagFor(entity, player);

				if (labelSettings || tag != null) {
					drawLabel(graphics, font, projector, screen, entity, box, color, distance, mod, guiWidth,
							guiHeight, tag, labelLines, labelIcons);
				}
			}
		}
	}

	/**
	 * True when at least one point of the box is in plain sight: the center,
	 * the top center or one of the four top corners, tested with a block
	 * collider ray from the camera. Used for the HUD parts while Through Walls
	 * is OFF. The ray results come from the shared {@link RenderFrame} cache,
	 * so Entity ESP, ItemESP and ChestESP reuse one check per clip entity, camera
	 * position, box and ignored block set each frame; Tracers reuses the center
	 * ray from the same entry.
	 */
	static boolean isVisible(Level level, Vec3 eye, AABB box, Entity entity) {
		return RenderFrame.isBoxVisible(level, eye, box, entity);
	}

	/**
	 * Box clear-view check that ignores the given block positions. ChestESP
	 * passes the container's own block positions, so the container does not
	 * hide its own box; every other block still blocks the view.
	 */
	static boolean isVisible(Level level, Vec3 eye, AABB box, Entity entity, Set<BlockPos> ignoredBlocks) {
		return RenderFrame.isBoxVisible(level, eye, box, entity, ignoredBlocks);
	}

	/** Projects the eight corners of the box to screen pixels (x, y pairs). */
	static void projectBox(Projector projector, AABB box, float[] out) {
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

	private static void drawScreenBox(GuiGraphics graphics, float[] corners, int color, EspMod mod) {
		drawScreenBox(graphics, corners, color, mod.outlineThickness(), mod.boxOpacity());
	}

	/**
	 * Draws a screen-aligned box with the given outline thickness and fill
	 * opacity. Shared with the ItemESP module.
	 */
	static void drawScreenBox(GuiGraphics graphics, float[] corners, int color, double thicknessSetting,
			double fillOpacity) {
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
		int fillAlpha = (int) Math.round(fillOpacity * 255.0);

		if (fillAlpha > 0) {
			graphics.fill(x0, y0, x1, y1, withAlpha(color, fillAlpha));
		}

		int thickness = Math.max(1, (int) Math.round(thicknessSetting));
		int t = Math.min(thickness, Math.max(1, Math.min(x1 - x0, y1 - y0) / 2));
		graphics.fill(x0, y0, x1, y0 + t, color);
		graphics.fill(x0, y1 - t, x1, y1, color);
		graphics.fill(x0, y0 + t, x0 + t, y1 - t, color);
		graphics.fill(x1 - t, y0 + t, x1, y1 - t, color);
	}

	/**
	 * Tracers mode: a line from the bottom center of the screen to the
	 * projected center of the entity bounding box. A line from the camera
	 * itself would collapse to a point in first person perspective, so the
	 * tracer lives in the HUD layer like the other screen-space parts.
	 */
	private static void drawTracer(GuiGraphics graphics, Projector projector, float[] screen, AABB box, int color,
			EspMod mod, int guiWidth, int guiHeight) {
		if (!projector.project(boxCenterX(box), boxCenterY(box), boxCenterZ(box), screen)) {
			return;
		}

		float endX = clamp(screen[0], -EDGE_LIMIT, guiWidth + EDGE_LIMIT);
		float endY = clamp(screen[1], -EDGE_LIMIT, guiHeight + EDGE_LIMIT);
		int thickness = Math.max(1, (int) Math.round(mod.tracerThickness()));
		drawLine(graphics, guiWidth * 0.5F, guiHeight, endX, endY, thickness, color);
	}

	/**
	 * Outline mode: fills the convex hull of the eight projected box corners
	 * (the silhouette of the bounding box seen from the camera) with the box
	 * opacity and strokes its edges with the outline thickness.
	 */
	private static void drawSilhouette(GuiGraphics graphics, float[] corners, int color, EspMod mod, int guiWidth,
			int guiHeight) {
		drawSilhouette(graphics, corners, color, mod.outlineThickness(), mod.boxOpacity(), guiWidth, guiHeight);
	}

	/**
	 * Draws the projected box silhouette with the given outline thickness and
	 * fill opacity. Shared with the ItemESP module.
	 */
	static void drawSilhouette(GuiGraphics graphics, float[] corners, int color, double thicknessSetting,
			double fillOpacity, int guiWidth, int guiHeight) {
		float maxX = guiWidth + EDGE_LIMIT;
		float maxY = guiHeight + EDGE_LIMIT;
		float[] px = new float[8];
		float[] py = new float[8];

		for (int i = 0; i < 8; i++) {
			px[i] = clamp(corners[i * 2], -EDGE_LIMIT, maxX);
			py[i] = clamp(corners[i * 2 + 1], -EDGE_LIMIT, maxY);
		}

		int[] hull = new int[9];
		int hullSize = 0;
		int start = 0;

		for (int i = 1; i < 8; i++) {
			if (py[i] < py[start] || (py[i] == py[start] && px[i] < px[start])) {
				start = i;
			}
		}

		int current = start;

		do {
			hull[hullSize++] = current;
			int next = (current + 1) % 8;

			for (int i = 0; i < 8; i++) {
				if (i == current || i == next) {
					continue;
				}

				if (cross(px, py, current, next, i) < 0.0F) {
					next = i;
				}
			}

			current = next;
		} while (current != start && hullSize < 8);

		if (hullSize < 3) {
			return;
		}

		int fillAlpha = (int) Math.round(fillOpacity * 255.0);

		if (fillAlpha > 0) {
			int fillColor = withAlpha(color, fillAlpha);
			int rowFrom = Math.max(0, (int) Math.floor(minOf(py, hull, hullSize)));
			int rowTo = Math.min(guiHeight - 1, (int) Math.ceil(maxOf(py, hull, hullSize)));

			for (int row = rowFrom; row <= rowTo; row++) {
				float scanY = row + 0.5F;
				float left = Float.MAX_VALUE;
				float right = -Float.MAX_VALUE;

				for (int e = 0; e < hullSize; e++) {
					int a = hull[e];
					int b = hull[(e + 1) % hullSize];

					if ((py[a] <= scanY) == (py[b] <= scanY)) {
						continue;
					}

					float x = px[a] + (scanY - py[a]) * (px[b] - px[a]) / (py[b] - py[a]);
					left = Math.min(left, x);
					right = Math.max(right, x);
				}

				if (left < right) {
					int x0 = Math.max(0, (int) Math.floor(left));
					int x1 = Math.min(guiWidth, (int) Math.ceil(right));

					if (x0 < x1) {
						graphics.fill(x0, row, x1, row + 1, fillColor);
					}
				}
			}
		}

		int thickness = Math.max(1, (int) Math.round(thicknessSetting));

		for (int e = 0; e < hullSize; e++) {
			int a = hull[e];
			int b = hull[(e + 1) % hullSize];
			drawLine(graphics, px[a], py[a], px[b], py[b], thickness, color);
		}
	}

	private static float cross(float[] px, float[] py, int a, int b, int c) {
		return (px[b] - px[a]) * (py[c] - py[a]) - (py[b] - py[a]) * (px[c] - px[a]);
	}

	private static float minOf(float[] values, int[] indices, int count) {
		float min = Float.MAX_VALUE;

		for (int i = 0; i < count; i++) {
			min = Math.min(min, values[indices[i]]);
		}

		return min;
	}

	private static float maxOf(float[] values, int[] indices, int count) {
		float max = -Float.MAX_VALUE;

		for (int i = 0; i < count; i++) {
			max = Math.max(max, values[indices[i]]);
		}

		return max;
	}

	/**
	 * Draws a thick line as one quad through the vanilla GUI render state,
	 * shared with Tracers. This avoids one small fill per pixel step on long
	 * tracer and silhouette lines.
	 */
	static void drawLine(GuiGraphics graphics, float x0, float y0, float x1, float y1, int thickness,
			int color) {
		TracersRenderer.drawLine(graphics, x0, y0, x1, y1, Math.max(1, thickness), color);
	}

	/** Formats a number with one decimal digit and a dot, without a Formatter allocation. */
	static String formatOneDecimal(double value) {
		long rounded = Math.round(value * 10.0);

		if (rounded % 10L == 0L) {
			return Long.toString(rounded / 10L) + ".0";
		}

		return Double.toString(rounded / 10.0);
	}

	/**
	 * Draws the label of an entity: name, distance, health and armor text lines
	 * and item icons, on a dark background, centered above the bounding box.
	 */
	private static void drawLabel(GuiGraphics graphics, Font font, Projector projector, float[] screen, Entity entity,
			AABB box, int color, double distance, EspMod mod, int guiWidth, int guiHeight, String tag,
			List<String> lines, List<ItemStack> icons) {
		lines.clear();
		icons.clear();
		double centerX = boxCenterX(box);
		double centerZ = boxCenterZ(box);
		boolean projected = projector.project(centerX, box.maxY + 0.1, centerZ, screen);

		if (!projected) {
			projected = projector.project(centerX, boxCenterY(box), centerZ, screen);
		}

		if (!projected) {
			return;
		}

		float anchorX = screen[0];
		float anchorY = screen[1];

		if (anchorX < -40.0F || anchorX > guiWidth + 40.0F || anchorY < -80.0F || anchorY > guiHeight + 80.0F) {
			return;
		}

		boolean nameLine = false;

		if (mod.showName()) {
			String name = shorten(entity.getName().getString(), 24);
			lines.add(tag != null ? "[" + tag + "] " + name : name);
			nameLine = true;
		} else if (tag != null) {
			lines.add("[" + tag + "]");
			nameLine = true;
		}

		if (mod.showDistance()) {
			lines.add(formatOneDecimal(distance) + " m");
		}

		if (mod.showHealth() && entity instanceof LivingEntity living) {
			lines.add(formatOneDecimal(living.getHealth()) + "/" + Math.round(living.getMaxHealth()) + " HP");
		}

		if (entity instanceof LivingEntity living) {
			if (mod.showArmor()) {
				for (EquipmentSlot slot : ARMOR_SLOTS) {
					addIfPresent(icons, living.getItemBySlot(slot));
				}

				int armor = living.getArmorValue();

				if (armor > 0) {
					lines.add("Armor " + armor);
				}
			}

			if (mod.showItems()) {
				addIfPresent(icons, living.getItemBySlot(EquipmentSlot.MAINHAND));
				addIfPresent(icons, living.getItemBySlot(EquipmentSlot.OFFHAND));
			}
		} else if (entity instanceof ItemEntity itemEntity && mod.showItems()) {
			addIfPresent(icons, itemEntity.getItem());
		}

		if (lines.isEmpty() && icons.isEmpty()) {
			return;
		}

		int lineHeight = font.lineHeight + 1;
		int iconsHeight = icons.isEmpty() ? 0 : ICON_STEP;
		int textHeight = lines.isEmpty() ? 0 : lines.size() * lineHeight + 1;
		int contentWidth = icons.size() * ICON_STEP;

		for (String line : lines) {
			contentWidth = Math.max(contentWidth, font.width(line));
		}

		contentWidth += 4;
		int contentHeight = iconsHeight + textHeight + 1;
		int left = (int) Math.round(anchorX - contentWidth / 2.0);
		int top = (int) Math.round(anchorY - 4.0 - contentHeight);
		left = Math.max(1, Math.min(Math.max(1, guiWidth - contentWidth - 1), left));
		top = Math.max(1, Math.min(Math.max(1, guiHeight - contentHeight - 1), top));
		int backgroundAlpha = (int) Math.round(mod.backgroundOpacity() * 255.0);

		if (backgroundAlpha > 0) {
			graphics.fill(left, top, left + contentWidth, top + contentHeight, backgroundAlpha << 24);
		}

		if (!icons.isEmpty()) {
			int iconsX = left + (contentWidth - icons.size() * ICON_STEP) / 2;

			for (int i = 0; i < icons.size(); i++) {
				graphics.renderItem(icons.get(i), iconsX + i * ICON_STEP, top + 1);
			}
		}

		int textY = top + iconsHeight + 1;
		int centerTextX = left + contentWidth / 2;

		for (int i = 0; i < lines.size(); i++) {
			int lineColor = i == 0 && nameLine ? color : TEXT_COLOR;
			graphics.drawCenteredString(font, lines.get(i), centerTextX, textY, lineColor);
			textY += lineHeight;
		}
	}

	private static void addIfPresent(List<ItemStack> icons, ItemStack stack) {
		if (stack != null && !stack.isEmpty()) {
			icons.add(stack);
		}
	}

	private static String shorten(String text, int maxLength) {
		if (text.length() <= maxLength) {
			return text;
		}

		return text.substring(0, maxLength) + "...";
	}

	// ----- Geometry helpers. -----

	static AABB entityBounds(Entity entity, Vec3 interpolatedPos) {
		Vec3 offset = interpolatedPos.subtract(entity.position());
		return entity.getBoundingBox().move(offset);
	}

	static double boxCenterX(AABB box) {
		return (box.minX + box.maxX) * 0.5;
	}

	static double boxCenterY(AABB box) {
		return (box.minY + box.maxY) * 0.5;
	}

	static double boxCenterZ(AABB box) {
		return (box.minZ + box.maxZ) * 0.5;
	}

	static int withAlpha(int color, int alpha) {
		return (alpha << 24) | (color & 0xFFFFFF);
	}

	static float clamp(float value, float min, float max) {
		return Math.max(min, Math.min(max, value));
	}

	/**
	 * World to screen projection for one frame: camera position and rotation,
	 * the projection matrix (field of view, aspect ratio, near and far plane)
	 * and the scaled GUI size. View space looks down negative Z, like the
	 * game's view matrix.
	 */
	static final class Projector {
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

		void toView(double x, double y, double z) {
			this.view.set((float) (x - this.cameraPos.x), (float) (y - this.cameraPos.y),
					(float) (z - this.cameraPos.z));
			this.view.rotate(this.inverseRotation);
		}

		float viewX() {
			return this.view.x;
		}

		float viewY() {
			return this.view.y;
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
