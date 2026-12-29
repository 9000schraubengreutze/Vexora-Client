package com.example.customclient.render;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import com.example.customclient.mixin.GameRendererAccessor;
import com.example.customclient.mod.FriendHandling;
import com.example.customclient.mod.builtin.NametagsMod;
import com.example.customclient.mod.builtin.PopCounterMod;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * Draws the Nametags labels for {@link NametagsMod}.
 *
 * <p>Everything is drawn in the HUD layer, above the world:
 * <ul>
 * <li>The label anchor is the center of the entity bounding box, moved to the
 * interpolated entity position and raised by the Vertical Offset above the
 * box top. The anchor is projected with the camera rotation, the field of view
 * and the projection matrix of this frame, so labels stay above moving
 * entities and follow camera rotation and perspective changes.</li>
 * <li>Through Walls ON: labels are always on top of the world. Through Walls
 * OFF: the shared {@link RenderFrame} eye line-of-sight check decides whether
 * the entity is in sight; occluded entities get no label. Glass and other
 * non-occluding blocks and open doors do not count as cover.</li>
 * <li>Dynamic Scaling ON: the scale is the Text Scale times a distance factor
 * (label size shrinks with distance, clamped so text stays readable). OFF:
 * the scale is the Text Scale at every distance. Labels wider than the screen
 * shrink to fit instead of being clipped at the edge.</li>
 * <li>Distance Fade ON: labels keep full opacity through 75% of Max Distance
 * and fade linearly to 0% at Max Distance. OFF: labels keep full opacity
 * until Max Distance, where they disappear. Fade scales the text, outline and
 * background alpha together.</li>
 * <li>Shared overhead layout: the labels and the Healthbars indicators use
 * {@link OverheadLayout}. Labels are placed nearest first; a label that would
 * overlap a Healthbars indicator or an already placed label moves up above
 * it, or below it when there is no room above, with a small gap; if both
 * directions are blocked, the label takes the nearest free vertical slot or
 * the position with the least overlap. Labels draw far to near, so the nearest
 * label stays on top.</li>
 * <li>Target Mode limits the collected labels. All (default) keeps every
 * eligible target; Nearest keeps only the nearest targets, up to Nearest
 * Targets; Crosshair keeps only the eligible target whose bounding box is
 * hit first by the camera view ray through the screen center, with the
 * nearest hit winning overlap. Only targets that would draw a label this
 * frame count toward the limit. Unselected targets get no custom label.</li>
 * <li>Rendering states: every label pushes the GUI pose, translates and
 * scales, draws its background and text, and pops the pose again. The mod
 * changes no OpenGL or depth state; the HUD pass draws above the world.</li>
 * </ul>
 *
 * <p>Information is built only for entities inside the Max Distance that are
 * in front of the camera and inside the screen, so far or off-screen entities
 * cost almost nothing. The entity list and sight test come from the shared
 * {@link RenderFrame} cache, so the frame entities are read once and the
 * Healthbars module reuses the same line-of-sight ray result.
 *
 * <p>Health information follows the Healthbars switches: Show Health and
 * Show Max Health show current/max or the maximum alone, Show Absorption adds
 * a +value part when absorption is above zero, and Show Health Percentage
 * uses current health divided by maximum health. Hide Full Health Labels
 * removes labels of living entities at full health unless Show Absorption is
 * ON and absorption remains; non-living entities have no health and always
 * keep their labels. Invalid maximum health shows as {@code ?}.
 */
public final class NametagsRenderer {
	private static final float NEAR_PLANE = 0.05F;
	private static final double SCREEN_LIMIT = 30_000.0;
	private static final int OUTLINE_COLOR = 0xFF000000;
	private static final int BACKGROUND_RGB = 0x000000;
	private static final int NORMAL_PAD_X = 3;
	private static final int NORMAL_PAD_Y = 2;
	private static final int COMPACT_PAD_X = 2;
	private static final int COMPACT_PAD_Y = 1;
	private static final int LINE_GAP = 0;
	private static final int MAX_NAME_LENGTH = 48;
	private static final int MAX_ENCHANTMENTS = 6;
	private static final int[] OUTLINE_OFFSETS = {
		-1, 0, 1, 0, 0, -1, 0, 1, -1, -1, 1, -1, -1, 1, 1, 1
	};
	private static final EquipmentSlot[] ARMOR_SLOTS = {
		EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
	};

	private NametagsRenderer() {
	}

	public static void renderHud(GuiGraphics graphics, Minecraft client) {
		NametagsMod.Rules rules = NametagsMod.rules();

		if (!rules.active) {
			return;
		}

		OverheadLayout.Layout layout = OverheadLayout.get(graphics, client);

		if (layout.labels.isEmpty()) {
			return;
		}

		Font font = client.font;
		double alignFactor = alignmentFactor(rules.alignment);

		// Draw far to near, so the nearest label stays on top.
		for (int i = layout.labels.size() - 1; i >= 0; i--) {
			drawLabel(graphics, font, layout.labels.get(i), alignFactor, rules);
		}
	}

	/** Collects the label anchors and sizes for the shared overhead layout. */
	static List<Label> collectLabels(GuiGraphics graphics, Minecraft client) {
		List<Label> labels = new ArrayList<>();
		NametagsMod.Rules rules = NametagsMod.rules();

		if (!rules.active) {
			return labels;
		}

		ClientLevel level = client.level;
		LocalPlayer player = client.player;

		if (level == null || player == null) {
			return labels;
		}

		GameRenderer gameRenderer = client.gameRenderer;
		Camera camera = gameRenderer.getMainCamera();

		if (!camera.isInitialized()) {
			return labels;
		}

		float partialTick = client.getDeltaTracker().getGameTimeDeltaPartialTick(false);
		float fov = ((GameRendererAccessor) gameRenderer).customclient$getFov(camera, partialTick, true);
		int guiWidth = graphics.guiWidth();
		int guiHeight = graphics.guiHeight();

		if (guiWidth <= 0 || guiHeight <= 0) {
			return labels;
		}

		Projector projector = new Projector(camera, gameRenderer.getProjectionMatrix(fov), guiWidth, guiHeight);
		Vec3 cameraPos = camera.position();
		double maxDistance = rules.maxDistance;
		double maxDistanceSq = maxDistance * maxDistance;
		Font font = client.font;
		float[] screen = new float[2];

		for (Entity entity : RenderFrame.entities(level)) {
			if (!NametagsMod.isHandledEntity(entity) || entity.isRemoved()
					|| entity instanceof LivingEntity livingEntity && !livingEntity.isAlive()) {
				continue;
			}

			Vec3 position = entity.getPosition(partialTick);

			if (cameraPos.distanceToSqr(position) > maxDistanceSq) {
				continue;
			}

			double distance = cameraPos.distanceTo(position);

			if (distance > maxDistance) {
				continue;
			}

			float fade = OverheadDistance.fade(distance, maxDistance, rules.distanceFade);

			if (!(fade > 0.0F)) {
				continue;
			}

			AABB box = entityBounds(entity, position);
			double anchorX = (box.minX + box.maxX) * 0.5;
			double anchorY = box.maxY + rules.verticalOffset;
			double anchorZ = (box.minZ + box.maxZ) * 0.5;

			if (!projector.isInFront(anchorX, anchorY, anchorZ)) {
				continue;
			}

			if (!rules.throughWalls
					&& !RenderFrame.hasLineOfSight(level, cameraPos, entity.getEyePosition(partialTick), entity)) {
				continue;
			}

			if (!projector.project(anchorX, anchorY, anchorZ, screen)) {
				continue;
			}

			// Anchors outside the viewport get no label; they are not pinned to the screen edge.
			if (screen[0] < 0.0F || screen[0] > guiWidth || screen[1] < 0.0F || screen[1] > guiHeight) {
				continue;
			}

			String tag = NametagsMod.tagFor(entity);
			String popLine = PopCounterMod.nametagLine(entity);
			List<String> lines = buildLines(entity, distance, rules, client, tag, popLine);

			if (lines.isEmpty()) {
				continue;
			}

			float scale = (float) rules.textScale;

			if (rules.dynamicScaling) {
				scale *= OverheadDistance.scale(distance);
			}

			if (!(scale > 0.0F) || !Float.isFinite(scale)) {
				continue;
			}

			int maxLineWidth = 0;

			for (String line : lines) {
				maxLineWidth = Math.max(maxLineWidth, font.width(line));
			}

			int padX = rules.compact ? COMPACT_PAD_X : NORMAL_PAD_X;
			int padY = rules.compact ? COMPACT_PAD_Y : NORMAL_PAD_Y;
			int boxWidth = maxLineWidth + padX * 2;
			int boxHeight = lines.size() * font.lineHeight + Math.max(0, lines.size() - 1) * LINE_GAP + padY * 2;

			// Wide labels shrink to fit the screen instead of being clipped at the edge.
			float fitScale = Math.min((guiWidth - 2.0F) / boxWidth, (guiHeight - 2.0F) / boxHeight);

			if (scale > fitScale) {
				scale = Math.max(0.1F, fitScale);
			}

			int scaledWidth = Math.max(1, (int) Math.ceil(boxWidth * scale));
			int scaledHeight = Math.max(1, (int) Math.ceil(boxHeight * scale));
			int recolor = NametagsMod.recolorFor(entity);
			int textColor = recolor != FriendHandling.NO_RECOLOR ? recolor : rules.textColor;
			int highlightLine = popLine != null && !rules.compact ? lines.size() - 1 : -1;
			labels.add(new Label(lines, boxWidth, boxHeight, scaledWidth, scaledHeight, padX, padY, scale,
					screen[0], screen[1], distance, textColor, fade, box, highlightLine,
					PopCounterMod.highlightColor()));
		}

		return OverheadTargets.select(labels, rules.targetMode, rules.nearestTargets, camera,
				label -> label.distance, label -> label.bounds);
	}

	private static void drawLabel(GuiGraphics graphics, Font font, Label label, double alignFactor,
			NametagsMod.Rules rules) {
		graphics.pose().pushMatrix();

		try {
			graphics.pose().translate((float) label.x, (float) label.y);
			graphics.pose().scale(label.scale, label.scale);

			if (rules.background) {
				int alpha = clampInt(Math.round(rules.backgroundOpacity * label.fade * 255.0F), 0, 255);

				if (alpha > 0) {
					fillRounded(graphics, 0, 0, label.boxWidth, label.boxHeight, (alpha << 24) | BACKGROUND_RGB);
				}
			}

			int outlineColor = withFade(OUTLINE_COLOR, label.fade);
			int textColor = withFade(label.textColor, label.fade);

			int innerWidth = label.boxWidth - 2 * label.padX;
			int textY = label.padY;

			for (int index = 0; index < label.lines.size(); index++) {
				String line = label.lines.get(index);
				int lineWidth = font.width(line);
				int textX = label.padX + (int) Math.round((innerWidth - lineWidth) * alignFactor);
				int lineColor = index == label.highlightLine
						? withFade(label.highlightColor, label.fade) : textColor;

				if (rules.outline) {
					for (int i = 0; i < OUTLINE_OFFSETS.length; i += 2) {
						graphics.drawString(font, line, textX + OUTLINE_OFFSETS[i], textY + OUTLINE_OFFSETS[i + 1],
								outlineColor, false);
					}
				}

				graphics.drawString(font, line, textX, textY, lineColor, rules.textShadow);
				textY += font.lineHeight + LINE_GAP;
			}
		} finally {
			graphics.pose().popMatrix();
		}
	}

	static double alignmentFactor(int alignment) {
		if (alignment == NametagsMod.ALIGNMENT_LEFT) {
			return 0.0;
		}

		if (alignment == NametagsMod.ALIGNMENT_RIGHT) {
			return 1.0;
		}

		return 0.5;
	}

	private static void fillRounded(GuiGraphics graphics, int x, int y, int width, int height, int color) {
		if (width <= 0 || height <= 0) {
			return;
		}

		if (width < 4 || height < 4) {
			graphics.fill(x, y, x + width, y + height, color);
			return;
		}

		graphics.fill(x + 1, y, x + width - 1, y + height, color);
		graphics.fill(x, y + 1, x + width, y + height - 1, color);
	}

	// ----- Label content. -----

	private static List<String> buildLines(Entity entity, double distance, NametagsMod.Rules rules,
			Minecraft client, String tag, String popLine) {
		LivingEntity living = entity instanceof LivingEntity livingEntity ? livingEntity : null;
		String name = trimmedName(entity.getDisplayName().getString());
		String typeName = entity.getType().getDescription().getString();
		float health = living != null ? living.getHealth() : 0.0F;
		float maxHealth = living != null ? living.getMaxHealth() : 0.0F;
		float absorption = living != null ? living.getAbsorptionAmount() : 0.0F;
		boolean validMax = Float.isFinite(maxHealth) && maxHealth > 0.0F;
		boolean showHealth = rules.showHealth && living != null;
		boolean showMaxHealth = rules.showMaxHealth && living != null;
		boolean showAbsorption = rules.showAbsorption && living != null && Float.isFinite(absorption)
				&& absorption > 0.0F;
		boolean showPercent = rules.showHealthPercentage && living != null;
		String healthText = showHealth ? formatNumber(health) : null;
		String maxHealthText = showMaxHealth ? (validMax ? formatNumber(maxHealth) : "?") : null;
		String absorptionText = showAbsorption ? "+" + formatNumber(absorption) : null;
		String percentText = showPercent
				? (validMax ? clampInt(Math.round(health / maxHealth * 100.0F), 0, 100) : 0) + "%" : null;
		String distanceText = rules.showDistance && !rules.compact ? EspRenderer.formatOneDecimal(distance) + " m" : null;
		String distanceCompact = rules.showDistance && rules.compact ? EspRenderer.formatOneDecimal(distance) + "m" : null;
		int armor = living != null ? living.getArmorValue() : 0;
		boolean hasArmor = rules.showArmor && living != null && armor > 0;
		String armorText = hasArmor ? Integer.toString(armor) : null;
		String heldText = rules.showHeldItem && living != null ? heldItemText(living) : null;
		int ping = rules.showPing ? ping(entity, client) : -1;
		List<String> enchantments = rules.showEnchantments && living != null ? enchantmentTexts(living) : List.of();

		if (rules.compact) {
			StringBuilder line = new StringBuilder();

			if (tag != null) {
				appendPart(line, "[" + tag + "]");
			}

			if (rules.showName && !name.isEmpty()) {
				appendPart(line, name);
			}

			if (rules.showEntityType) {
				appendPart(line, "(" + typeName + ")");
			}

			if (showHealth && showMaxHealth) {
				appendPart(line, "HP " + healthText + "/" + maxHealthText);
			} else if (showHealth) {
				appendPart(line, "HP " + healthText);
			} else if (showMaxHealth) {
				appendPart(line, "Max HP " + maxHealthText);
			}

			if (showAbsorption) {
				appendPart(line, absorptionText);
			}

			if (showPercent) {
				appendPart(line, percentText);
			}

			if (rules.showDistance) {
				appendPart(line, distanceCompact);
			}

			if (hasArmor) {
				appendPart(line, "Armor " + armorText);
			}

			if (heldText != null) {
				appendPart(line, heldText);
			}

			if (ping >= 0) {
				appendPart(line, ping + "ms");
			}

			if (popLine != null) {
				appendPart(line, popLine);
			}

			if (!enchantments.isEmpty()) {
				appendPart(line, "[" + String.join(", ", enchantments) + "]");
			}

			return line.length() == 0 ? List.of() : List.of(line.toString());
		}

		List<String> lines = new ArrayList<>(3);

		if (rules.showName && !name.isEmpty()) {
			lines.add(tag != null ? "[" + tag + "] " + name : name);
		} else if (tag != null) {
			lines.add("[" + tag + "]");
		}

		List<String> info = new ArrayList<>(9);

		if (rules.showEntityType) {
			info.add("Type " + typeName);
		}

		if (showHealth && showMaxHealth) {
			info.add("Health " + healthText + "/" + maxHealthText);
		} else if (showHealth) {
			info.add("Health " + healthText);
		} else if (showMaxHealth) {
			info.add("Max Health " + maxHealthText);
		}

		if (showAbsorption) {
			info.add(absorptionText);
		}

		if (showPercent) {
			info.add(percentText);
		}

		if (rules.showDistance) {
			info.add(distanceText);
		}

		if (hasArmor) {
			info.add("Armor " + armorText);
		}

		if (heldText != null) {
			info.add(heldText);
		}

		if (ping >= 0) {
			info.add("Ping " + ping + " ms");
		}

		if (!info.isEmpty()) {
			lines.add(String.join("  |  ", info));
		}

		if (!enchantments.isEmpty()) {
			lines.add("Ench " + String.join(", ", enchantments));
		}

		if (popLine != null) {
			lines.add(popLine);
		}

		return lines;
	}

	private static void appendPart(StringBuilder line, String part) {
		if (line.length() > 0) {
			line.append(' ');
		}

		line.append(part);
	}

	private static String heldItemText(LivingEntity living) {
		ItemStack stack = living.getMainHandItem();

		if (stack.isEmpty()) {
			return null;
		}

		String name = stack.getHoverName().getString();
		return stack.getCount() > 1 ? name + " x" + stack.getCount() : name;
	}

	private static List<String> enchantmentTexts(LivingEntity living) {
		Set<String> texts = new LinkedHashSet<>();
		collectEnchantments(living.getMainHandItem(), texts);

		for (EquipmentSlot slot : ARMOR_SLOTS) {
			collectEnchantments(living.getItemBySlot(slot), texts);
		}

		return List.copyOf(texts);
	}

	private static void collectEnchantments(ItemStack stack, Set<String> out) {
		if (stack.isEmpty() || out.size() >= MAX_ENCHANTMENTS) {
			return;
		}

		for (var entry : stack.getEnchantments().entrySet()) {
			if (out.size() >= MAX_ENCHANTMENTS) {
				return;
			}

			out.add(Enchantment.getFullname(entry.getKey(), entry.getIntValue()).getString());
		}
	}

	private static int ping(Entity entity, Minecraft client) {
		if (!(entity instanceof Player player)) {
			return -1;
		}

		ClientPacketListener connection = client.getConnection();

		if (connection == null) {
			return -1;
		}

		PlayerInfo info = connection.getPlayerInfo(player.getUUID());
		return info == null ? -1 : Math.max(0, info.getLatency());
	}

	private static String trimmedName(String name) {
		if (name.length() <= MAX_NAME_LENGTH) {
			return name;
		}

		return name.substring(0, MAX_NAME_LENGTH - 3) + "...";
	}

	private static String formatNumber(float value) {
		if (!Float.isFinite(value)) {
			return "?";
		}

		if (Math.abs(value - Math.round(value)) < 0.05F) {
			return Integer.toString(Math.round(value));
		}

		return EspRenderer.formatOneDecimal(value);
	}

	// ----- Geometry helpers. -----

	private static AABB entityBounds(Entity entity, Vec3 interpolatedPos) {
		Vec3 offset = interpolatedPos.subtract(entity.position());
		return entity.getBoundingBox().move(offset);
	}

	private static int withFade(int color, float fade) {
		double clamped = Math.max(0.0, Math.min(1.0, fade));
		int alpha = clampInt((int) Math.round(((color >>> 24) & 0xFF) * clamped), 0, 255);
		return (alpha << 24) | (color & 0xFFFFFF);
	}

	private static int clampInt(int value, int min, int max) {
		return Math.max(min, Math.min(max, value));
	}

	/** One placed label: unscaled layout, screen anchor and scaled screen size. */
	static final class Label {
		final List<String> lines;
		final int boxWidth;
		final int boxHeight;
		final int scaledWidth;
		final int scaledHeight;
		final int padX;
		final int padY;
		final float scale;
		final float anchorX;
		final float anchorY;
		final double distance;
		final int textColor;
		final float fade;
		final AABB bounds;
		final int highlightLine;
		final int highlightColor;
		int x;
		int y;

		Label(List<String> lines, int boxWidth, int boxHeight, int scaledWidth, int scaledHeight, int padX, int padY,
				float scale, float anchorX, float anchorY, double distance, int textColor, float fade, AABB bounds,
				int highlightLine, int highlightColor) {
			this.lines = lines;
			this.boxWidth = boxWidth;
			this.boxHeight = boxHeight;
			this.scaledWidth = scaledWidth;
			this.scaledHeight = scaledHeight;
			this.padX = padX;
			this.padY = padY;
			this.scale = scale;
			this.anchorX = anchorX;
			this.anchorY = anchorY;
			this.distance = distance;
			this.textColor = textColor;
			this.fade = fade;
			this.bounds = bounds;
			this.highlightLine = highlightLine;
			this.highlightColor = highlightColor;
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
