package com.example.customclient.gui;

import java.util.List;
import java.util.Locale;

import com.example.customclient.combat.AimPoint;
import com.example.customclient.mixin.GameRendererAccessor;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3fc;

/**
 * Draws the optional Aimbot visuals: target highlight, name, distance, health,
 * target point, aim indicator and lock tag.
 *
 * <p>World points are projected with the camera position and view vectors into
 * GUI pixels, so the overlay lines up with the camera picture at any FOV and
 * window size.
 */
public final class AimbotOverlay {
	private static final List<String> COLOR_NAMES = List.of(
			"Red", "Orange", "Yellow", "Green", "Cyan", "Blue", "Purple", "Pink", "White");
	private static final double NEAR_DEPTH = 0.05;
	private static final int LABEL_GAP = 3;
	private static final int INDICATOR_ARM = 4;
	private static final String LOCK_TEXT = "LOCK";

	/**
	 * Colors and switches for one frame of the overlay. {@code locked} is true
	 * while the target is held by Target Lock, which shows the LOCK tag.
	 */
	public record Style(int color, int lockColor, boolean highlight, boolean showName, boolean showDistance,
			boolean showHealth, boolean showTargetPoint, boolean indicator, boolean lockIndicator, boolean locked,
			AimPoint aimPoint) {
	}

	private record ScreenPoint(double x, double y) {
	}

	private record Box(int x, int y, int width, int height) {
	}

	private AimbotOverlay() {
	}

	public static List<String> colorNames() {
		return COLOR_NAMES;
	}

	public static int colorFor(String name) {
		return switch (name) {
			case "Orange" -> 0xFFFB923C;
			case "Yellow" -> 0xFFFACC15;
			case "Green" -> 0xFF4ADE80;
			case "Cyan" -> 0xFF22D3EE;
			case "Blue" -> 0xFF60A5FA;
			case "Purple" -> 0xFFA78BFA;
			case "Pink" -> 0xFFF472B6;
			case "White" -> 0xFFF8FAFC;
			default -> 0xFFF87171;
		};
	}

	/**
	 * Draws the overlay for {@code target}. {@code leadOffset} is the prediction
	 * offset added to the aim point, or {@link Vec3#ZERO}.
	 */
	public static void render(GuiGraphics graphics, Minecraft client, LivingEntity target, Vec3 leadOffset, Style style) {
		int guiWidth = graphics.guiWidth();
		int guiHeight = graphics.guiHeight();
		Camera camera = client.gameRenderer.getMainCamera();
		float partialTick = client.getDeltaTracker().getGameTimeDeltaPartialTick(false);
		float cameraFov = ((GameRendererAccessor) client.gameRenderer).customclient$getFov(camera, partialTick, true);

		if (guiWidth <= 0 || guiHeight <= 0 || cameraFov < 1.0F || target == null) {
			return;
		}

		int color = style.color();
		Projector projector = new Projector(camera, guiWidth, guiHeight, cameraFov);
		Vec3 base = target.getPosition(partialTick);
		Vec3 point = style.aimPoint().on(target, base).add(leadOffset);
		ScreenPoint aim = projector.project(point);
		Box box = style.highlight()
				? projector.projectBox(base, target.getBbWidth() * 0.5F, target.getBbHeight())
				: null;

		if (box != null) {
			drawHighlight(graphics, box, color);
		}

		if (style.indicator() && aim != null && isOnScreen(aim, guiWidth, guiHeight)) {
			drawIndicator(graphics, (int) Math.round(aim.x()), (int) Math.round(aim.y()), color);
		}

		if (style.showName() || style.showDistance() || style.showHealth() || style.showTargetPoint()
				|| (style.lockIndicator() && style.locked())) {
			Vec3 eye = client.player != null ? client.player.getEyePosition() : camera.position();
			drawLabel(graphics, client, target, box, aim, eye.distanceTo(point), style, guiWidth, guiHeight, color);
		}
	}

	private static void drawHighlight(GuiGraphics graphics, Box box, int color) {
		int left = box.x();
		int top = box.y();
		int right = left + box.width();
		int bottom = top + box.height();
		graphics.renderOutline(left, top, box.width(), box.height(), ModHudRenderer.withAlpha(color, 0.5));

		int length = (int) ModHudRenderer.clamp(Math.min(box.width(), box.height()) * 0.25, 3.0, 10.0);

		// Corner brackets, 2 pixels thick.
		graphics.fill(left, top, left + length, top + 2, color);
		graphics.fill(left, top, left + 2, top + length, color);
		graphics.fill(right - length, top, right, top + 2, color);
		graphics.fill(right - 2, top, right, top + length, color);
		graphics.fill(left, bottom - 2, left + length, bottom, color);
		graphics.fill(left, bottom - length, left + 2, bottom, color);
		graphics.fill(right - length, bottom - 2, right, bottom, color);
		graphics.fill(right - 2, bottom - length, right, bottom, color);
	}

	private static void drawIndicator(GuiGraphics graphics, int x, int y, int color) {
		drawCross(graphics, x + 1, y + 1, INDICATOR_ARM, 0x66000000);
		drawCross(graphics, x, y, INDICATOR_ARM, color);
	}

	private static void drawCross(GuiGraphics graphics, int x, int y, int arm, int color) {
		graphics.fill(x - arm, y, x + arm + 1, y + 1, color);
		graphics.fill(x, y - arm, x + 1, y + arm + 1, color);
	}

	private static void drawLabel(GuiGraphics graphics, Minecraft client, LivingEntity target, Box box,
			ScreenPoint aim, double distance, Style style, int guiWidth, int guiHeight, int color) {
		StringBuilder text = new StringBuilder();

		if (style.showName()) {
			text.append(target.getName().getString());
		}

		if (style.showDistance()) {
			appendPart(text, String.format(Locale.ROOT, "%.1fm", distance));
		}

		if (style.showHealth()) {
			appendPart(text, String.format(Locale.ROOT, "%.1f HP", target.getHealth()));
		}

		if (style.showTargetPoint()) {
			appendPart(text, style.aimPoint().displayName());
		}

		boolean showLock = style.lockIndicator() && style.locked();

		if (text.isEmpty() && !showLock) {
			return;
		}

		String label = text.toString();
		int labelWidth = client.font.width(label);
		int lockGap = labelWidth > 0 && showLock ? 5 : 0;
		int lockWidth = showLock ? client.font.width(LOCK_TEXT) : 0;
		int textWidth = labelWidth + lockGap + lockWidth;
		int textHeight = client.font.lineHeight;
		int x;
		int y;

		if (box != null) {
			x = box.x() + box.width() / 2 - textWidth / 2;
			y = box.y() - textHeight - LABEL_GAP;

			if (y < 2) {
				y = box.y() + box.height() + LABEL_GAP;
			}
		} else if (aim != null && isOnScreen(aim, guiWidth, guiHeight)) {
			x = (int) Math.round(aim.x()) - textWidth / 2;
			y = (int) Math.round(aim.y()) + INDICATOR_ARM + 5;

			if (y + textHeight > guiHeight - 2) {
				y = (int) Math.round(aim.y()) - textHeight - INDICATOR_ARM - 5;
			}
		} else {
			return;
		}

		x = (int) ModHudRenderer.clamp(x, 2.0, Math.max(2.0, guiWidth - textWidth - 2.0));
		y = (int) ModHudRenderer.clamp(y, 2.0, Math.max(2.0, guiHeight - textHeight - 2.0));

		if (labelWidth > 0) {
			graphics.drawString(client.font, label, x, y, color, true);
		}

		if (showLock) {
			graphics.drawString(client.font, LOCK_TEXT, x + labelWidth + lockGap, y, style.lockColor(), true);
		}
	}

	private static void appendPart(StringBuilder text, String part) {
		if (!text.isEmpty()) {
			text.append("  ");
		}

		text.append(part);
	}

	private static boolean isOnScreen(ScreenPoint point, int guiWidth, int guiHeight) {
		return point.x() >= 0.0 && point.x() < guiWidth && point.y() >= 0.0 && point.y() < guiHeight;
	}

	/**
	 * Projects world points with the camera view into GUI pixels.
	 */
	private static final class Projector {
		private final Vec3 position;
		private final Vec3 forward;
		private final Vec3 up;
		private final Vec3 left;
		private final double tanHalfFov;
		private final double aspect;
		private final int guiWidth;
		private final int guiHeight;

		Projector(Camera camera, int guiWidth, int guiHeight, float cameraFov) {
			this.position = camera.position();
			Vector3fc forward = camera.forwardVector();
			Vector3fc up = camera.upVector();
			Vector3fc left = camera.leftVector();
			this.forward = new Vec3(forward.x(), forward.y(), forward.z());
			this.up = new Vec3(up.x(), up.y(), up.z());
			this.left = new Vec3(left.x(), left.y(), left.z());
			this.tanHalfFov = Math.tan(Math.toRadians(cameraFov * 0.5));
			this.aspect = (double) guiWidth / (double) guiHeight;
			this.guiWidth = guiWidth;
			this.guiHeight = guiHeight;
		}

		/**
		 * Returns the screen position in GUI pixels, or null when the point is
		 * behind the camera.
		 */
		ScreenPoint project(Vec3 point) {
			double dx = point.x - this.position.x;
			double dy = point.y - this.position.y;
			double dz = point.z - this.position.z;
			double depth = dx * this.forward.x + dy * this.forward.y + dz * this.forward.z;

			if (depth <= NEAR_DEPTH) {
				return null;
			}

			// The camera "left" vector points to the left of the screen, so the
			// screen-right amount is its negative.
			double right = -(dx * this.left.x + dy * this.left.y + dz * this.left.z);
			double upAmount = dx * this.up.x + dy * this.up.y + dz * this.up.z;
			double ndcX = right / (depth * this.tanHalfFov * this.aspect);
			double ndcY = upAmount / (depth * this.tanHalfFov);
			return new ScreenPoint((ndcX * 0.5 + 0.5) * this.guiWidth, (0.5 - ndcY * 0.5) * this.guiHeight);
		}

		/**
		 * Projects the entity box and returns its clipped screen bounds, or null
		 * when the box is behind the camera or fully off screen.
		 */
		Box projectBox(Vec3 base, double halfWidth, double height) {
			double minX = Double.POSITIVE_INFINITY;
			double minY = Double.POSITIVE_INFINITY;
			double maxX = Double.NEGATIVE_INFINITY;
			double maxY = Double.NEGATIVE_INFINITY;

			for (int corner = 0; corner < 8; corner++) {
				double x = base.x + ((corner & 1) == 0 ? -halfWidth : halfWidth);
				double y = base.y + ((corner & 2) == 0 ? 0.0 : height);
				double z = base.z + ((corner & 4) == 0 ? -halfWidth : halfWidth);
				ScreenPoint projected = this.project(new Vec3(x, y, z));

				if (projected == null) {
					return null;
				}

				minX = Math.min(minX, projected.x());
				minY = Math.min(minY, projected.y());
				maxX = Math.max(maxX, projected.x());
				maxY = Math.max(maxY, projected.y());
			}

			if (maxX < 0.0 || minX > this.guiWidth || maxY < 0.0 || minY > this.guiHeight) {
				return null;
			}

			int left = (int) Math.max(0.0, Math.min(this.guiWidth - 1.0, Math.floor(minX)));
			int top = (int) Math.max(0.0, Math.min(this.guiHeight - 1.0, Math.floor(minY)));
			int right = (int) Math.min(this.guiWidth - 1.0, Math.ceil(maxX));
			int bottom = (int) Math.min(this.guiHeight - 1.0, Math.ceil(maxY));

			if (right <= left || bottom <= top) {
				return null;
			}

			return new Box(left, top, right - left, bottom - top);
		}
	}
}
