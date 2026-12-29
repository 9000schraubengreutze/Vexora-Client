package com.example.customclient.render;

import com.example.customclient.mixin.GameRendererAccessor;
import com.example.customclient.mod.builtin.TracersMod;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.gui.render.state.GuiElementRenderState;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3x2f;
import org.joml.Matrix3x2fc;

/**
 * Draws the Tracers lines for {@link TracersMod} in the HUD layer above the
 * world.
 *
 * <p>The target point of each entity is the center of its interpolated
 * bounding box. The point is projected with the camera rotation, the field of
 * view and the projection matrix of this frame (the {@link EspRenderer.Projector}
 * of the Entity ESP module), so the lines follow camera rotation, perspective
 * and entity movement. Points that project inside the screen end at their
 * screen position. Points outside the field of view end on the screen edge
 * along the ray from the origin to the projected point. Targets at or behind
 * the near plane end on the screen edge in the direction of their side of the
 * view, seen from the screen center, so they stay visible with every origin,
 * also the bottom edge ones.
 *
 * <p>The origin comes from the Tracer Origin setting: the screen center, the
 * crosshair, the bottom center or the local player's body projected to the
 * screen. With Through Walls OFF the clear-view check of the shared
 * {@link RenderFrame} cache hides targets that blocks cover; its cached box
 * entry and the entity list of the frame are shared with the other entity
 * render modules, including the center ray when the box matches. With Fade
 * Distance ON the line opacity falls with distance.
 * Every line is sent to the vanilla GUI render state as one colored quad with
 * the vanilla GUI pipeline, so the mod changes no OpenGL state and adds one
 * element per line instead of many small fills.
 */
public final class TracersRenderer {
	/** Screen edge inset in GUI pixels, so clamped line ends stay visible. */
	private static final float EDGE = 1.0F;
	/** Lowest share of the line opacity at the render distance while Fade Distance is ON. */
	private static final float FADE_MIN_OPACITY = 0.15F;
	private static final int DISTANCE_TEXT_COLOR = 0xFFF3F4F6;
	private static final int DISTANCE_BACKGROUND = 0x80000000;
	/** Distance from the line end toward the origin where the distance text sits. */
	private static final float DISTANCE_TEXT_BACK = 14.0F;
	/** Shorter rays count as zero length and are not drawn. */
	private static final float MIN_LINE_LENGTH = 0.05F;

	private TracersRenderer() {
	}

	/**
	 * Draws the tracers. Called by {@link TracersMod#onHudRender}.
	 */
	public static void renderHud(GuiGraphics graphics, Minecraft client, TracersMod mod) {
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
		EspRenderer.Projector projector = new EspRenderer.Projector(camera, gameRenderer.getProjectionMatrix(fov),
				guiWidth, guiHeight);
		Vec3 cameraPos = camera.position();
		float[] origin = resolveOrigin(mod.origin(), projector, player, partialTick, guiWidth, guiHeight);
		float originX = origin[0];
		float originY = origin[1];
		double maxDistance = mod.renderDistance();
		double maxDistanceSq = maxDistance * maxDistance;
		boolean checkVisibility = !mod.throughWalls();
		boolean fade = mod.fadeDistance();
		float thickness = (float) Math.max(1.0, mod.lineThickness());
		Font font = client.font;
		float[] screen = new float[2];
		float[] edge = new float[2];

		for (Entity entity : RenderFrame.entities(level)) {
			if (!mod.isTarget(entity, player, camera.entity())) {
				continue;
			}

			Vec3 pos = entity.getPosition(partialTick);
			double distanceSq = cameraPos.distanceToSqr(pos);

			if (distanceSq > maxDistanceSq) {
				continue;
			}

			AABB box = EspRenderer.entityBounds(entity, pos);

			if (checkVisibility && !RenderFrame.isTracerVisible(level, cameraPos, box, entity)) {
				continue;
			}

			double centerX = EspRenderer.boxCenterX(box);
			double centerY = EspRenderer.boxCenterY(box);
			double centerZ = EspRenderer.boxCenterZ(box);
			float endX;
			float endY;

			if (projector.isInFront(centerX, centerY, centerZ)) {
				if (!projector.project(centerX, centerY, centerZ, screen)) {
					continue;
				}

				float screenX = screen[0];
				float screenY = screen[1];

				if (insideScreen(screenX, screenY, guiWidth, guiHeight)) {
					endX = screenX;
					endY = screenY;
				} else if (edgePoint(originX, originY, screenX, screenY, guiWidth, guiHeight, edge)) {
					endX = edge[0];
					endY = edge[1];
				} else {
					continue;
				}
			} else {
				// Target at or behind the near plane: end on the screen edge
				// where the ray from the screen center toward the target's side
				// of the view leaves the screen. Screen y grows down, camera y
				// grows up. The center ray also gives a visible end for origins
				// on the bottom edge, where a ray from the origin itself would
				// point straight out of the screen and have no length.
				projector.toView(centerX, centerY, centerZ);
				float dx = projector.viewX();
				float dy = -projector.viewY();

				if (Math.abs(dx) < 1.0E-5F && Math.abs(dy) < 1.0E-5F) {
					dx = 0.0F;
					dy = 1.0F;
				}

				float centerScreenX = guiWidth * 0.5F;
				float centerScreenY = guiHeight * 0.5F;

				if (!edgePoint(centerScreenX, centerScreenY, centerScreenX + dx, centerScreenY + dy, guiWidth,
						guiHeight, edge)) {
					continue;
				}

				endX = edge[0];
				endY = edge[1];
			}

			double distance = Math.sqrt(distanceSq);
			int color = mod.colorFor(entity, player);

			if (fade) {
				double factor = Math.max(0.0, Math.min(1.0, distance / maxDistance));
				int alpha = (int) Math.round(255.0 * (1.0 - (1.0 - FADE_MIN_OPACITY) * factor));
				color = withAlpha(color, alpha);
			}

			drawLine(graphics, originX, originY, endX, endY, thickness, color);
			String tag = mod.tagFor(entity, player);

			if (mod.showDistance() || tag != null) {
				int textColor = tag != null ? withAlpha(color, 255) : DISTANCE_TEXT_COLOR;
				drawDistance(graphics, font, originX, originY, endX, endY, distance, guiWidth, guiHeight, tag,
						mod.showDistance(), textColor);
			}
		}
	}

	/**
	 * Draws a thick line as a single quad through the vanilla GUI render state,
	 * which is far cheaper than a row of small fills when many lines are on
	 * screen. The quad covers the line ends and the full line width, so the
	 * bounds passed to the GUI render state contain every pixel of the line.
	 */
	static void drawLine(GuiGraphics graphics, float x0, float y0, float x1, float y1, float thickness,
			int color) {
		float dx = x1 - x0;
		float dy = y1 - y0;
		float length = (float) Math.sqrt(dx * dx + dy * dy);

		if (length < MIN_LINE_LENGTH) {
			return;
		}

		float half = thickness * 0.5F;
		float nx = -dy / length * half;
		float ny = dx / length * half;
		float absNx = Math.abs(nx);
		float absNy = Math.abs(ny);
		int minX = (int) Math.floor(Math.min(x0, x1) - absNx);
		int minY = (int) Math.floor(Math.min(y0, y1) - absNy);
		int maxX = (int) Math.ceil(Math.max(x0, x1) + absNx);
		int maxY = (int) Math.ceil(Math.max(y0, y1) + absNy);
		ScreenRectangle bounds = new ScreenRectangle(minX, minY, Math.max(1, maxX - minX), Math.max(1, maxY - minY));
		ScreenRectangle scissor = graphics.scissorStack.peek();

		if (scissor != null) {
			bounds = scissor.intersection(bounds);

			if (bounds == null) {
				return;
			}
		}

		graphics.guiRenderState.submitGuiElement(new TracerLineRenderState(RenderPipelines.GUI, TextureSetup.noTexture(),
				new Matrix3x2f(graphics.pose()), x0 + nx, y0 + ny, x1 + nx, y1 + ny, x1 - nx, y1 - ny, x0 - nx,
				y0 - ny, color, scissor, bounds));
	}

	/**
	 * One colored quad of the vanilla GUI pipeline, used for one tracer line.
	 * The four points run around the quad in the same winding as the vanilla
	 * colored rectangle: the two corners at the line end, then the two corners
	 * at the line start.
	 */
	private record TracerLineRenderState(RenderPipeline pipeline, TextureSetup textureSetup, Matrix3x2fc pose,
			float ax, float ay, float bx, float by, float cx, float cy, float dx, float dy, int color,
			ScreenRectangle scissorArea, ScreenRectangle bounds) implements GuiElementRenderState {
		@Override
		public void buildVertices(VertexConsumer vertexConsumer) {
			vertexConsumer.addVertexWith2DPose(this.pose, this.ax, this.ay).setColor(this.color);
			vertexConsumer.addVertexWith2DPose(this.pose, this.bx, this.by).setColor(this.color);
			vertexConsumer.addVertexWith2DPose(this.pose, this.cx, this.cy).setColor(this.color);
			vertexConsumer.addVertexWith2DPose(this.pose, this.dx, this.dy).setColor(this.color);
		}
	}

	/**
	 * The point where the lines start, in GUI pixels.
	 */
	private static float[] resolveOrigin(String mode, EspRenderer.Projector projector, LocalPlayer player,
			float partialTick, int guiWidth, int guiHeight) {
		float[] origin = new float[2];
		origin[0] = guiWidth * 0.5F;

		if (TracersMod.ORIGIN_BOTTOM_CENTER.equals(mode)) {
			origin[1] = guiHeight;
		} else if (TracersMod.ORIGIN_PLAYER_POSITION.equals(mode)) {
			// Project the local player's feet on the screen. In first person
			// this is near the bottom edge (the bottom edge in the middle
			// while looking ahead); in third person it follows the visible
			// body of the player.
			Vec3 feet = player.getPosition(partialTick);

			if (projector.isInFront(feet.x, feet.y, feet.z)) {
				projector.projectClamped(feet.x, feet.y, feet.z);
				origin[0] = clamp(projector.screenX, EDGE, guiWidth - EDGE);
				origin[1] = clamp(projector.screenY, EDGE, guiHeight - EDGE);
			} else {
				origin[1] = guiHeight - EDGE;
			}
		} else {
			// Screen Center and Crosshair both start where the crosshair sits:
			// the center of the screen.
			origin[1] = guiHeight * 0.5F;
		}

		return origin;
	}

	private static boolean insideScreen(float x, float y, int guiWidth, int guiHeight) {
		return x >= EDGE && x <= guiWidth - EDGE && y >= EDGE && y <= guiHeight - EDGE;
	}

	/**
	 * Finds where the ray from the origin toward the point (targetX, targetY)
	 * leaves the screen rectangle, inset by one pixel. Returns false when the
	 * ray has no length or points straight out of the screen from its edge.
	 */
	private static boolean edgePoint(float originX, float originY, float targetX, float targetY, int guiWidth,
			int guiHeight, float[] out) {
		float minX = EDGE;
		float maxX = guiWidth - EDGE;
		float minY = EDGE;
		float maxY = guiHeight - EDGE;
		float ox = clamp(originX, minX, maxX);
		float oy = clamp(originY, minY, maxY);
		float dx = targetX - ox;
		float dy = targetY - oy;

		if (Math.abs(dx) < 1.0E-5F && Math.abs(dy) < 1.0E-5F) {
			return false;
		}

		float tx = dx > 0.0F ? (maxX - ox) / dx : dx < 0.0F ? (minX - ox) / dx : Float.POSITIVE_INFINITY;
		float ty = dy > 0.0F ? (maxY - oy) / dy : dy < 0.0F ? (minY - oy) / dy : Float.POSITIVE_INFINITY;
		float t = Math.min(tx, ty);

		if (!(t > 0.0F) || !Float.isFinite(t)) {
			return false;
		}

		out[0] = ox + dx * t;
		out[1] = oy + dy * t;
		return true;
	}

	/**
	 * Draws the distance text of a target near the end of its line, moved a
	 * little toward the origin so it stays inside the screen.
	 */
	private static void drawDistance(GuiGraphics graphics, Font font, float originX, float originY, float endX,
			float endY, double distance, int guiWidth, int guiHeight, String tag, boolean showDistance,
			int textColor) {
		String text = showDistance || tag == null ? EspRenderer.formatOneDecimal(distance) + " m" : "";

		if (tag != null) {
			text = text.isEmpty() ? "[" + tag + "]" : "[" + tag + "] " + text;
		}
		int textWidth = font.width(text);
		int textHeight = font.lineHeight;
		float dx = originX - endX;
		float dy = originY - endY;
		float length = (float) Math.sqrt(dx * dx + dy * dy);
		float labelX = length > 1.0F ? endX + dx / length * DISTANCE_TEXT_BACK : endX;
		float labelY = length > 1.0F ? endY + dy / length * DISTANCE_TEXT_BACK : endY - 8.0F;
		int pad = 2;
		int left = Math.round(labelX - textWidth / 2.0F) - pad;
		int top = Math.round(labelY - textHeight / 2.0F) - pad;
		left = Math.max(1, Math.min(Math.max(1, guiWidth - textWidth - 2 * pad - 1), left));
		top = Math.max(1, Math.min(Math.max(1, guiHeight - textHeight - 2 * pad - 1), top));
		graphics.fill(left, top, left + textWidth + 2 * pad, top + textHeight + 2 * pad, DISTANCE_BACKGROUND);
		graphics.drawString(font, text, left + pad, top + pad, textColor, false);
	}

	private static int withAlpha(int color, int alpha) {
		return (alpha << 24) | (color & 0xFFFFFF);
	}

	private static float clamp(float value, float min, float max) {
		return Math.max(min, Math.min(max, value));
	}
}
