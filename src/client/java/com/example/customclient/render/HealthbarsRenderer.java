package com.example.customclient.render;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.example.customclient.mixin.GameRendererAccessor;
import com.example.customclient.mod.FriendHandling;
import com.example.customclient.mod.builtin.HealthbarsMod;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * Draws the Healthbars indicators for {@link HealthbarsMod}.
 *
 * <p>Everything is drawn in the HUD layer above the world:
 * <ul>
 * <li>Every eligible living entity target gets one indicator when Target Mode
 * selects it and a free bar position exists; extra bars are not drawn when the
 * screen has no free position left.
 * Health, maximum health and absorption are read from the entity every frame,
 * so changes show at once; removed or dead entities disappear because the
 * target rule rejects them.</li>
 * <li>Horizontal, Compact, Segmented, Gradient and Numeric indicators use an
 * anchor above or below the entity bounding box, chosen by Bar Placement and
 * moved to the interpolated entity position. Vertical indicators project the
 * eight bounding box corners and sit beside the projected box. All projection uses the camera position and
 * rotation, the field of view and the projection matrix of this frame, so
 * bars follow moving entities and camera rotation and perspective changes.
 * Anchors outside the viewport are skipped; indicators that reach past the
 * screen edge are moved back inside.</li>
 * <li>Shared overhead layout: Healthbars items and Nametags labels are
 * collected once per HUD pass through {@link OverheadLayout}. Healthbars items
 * are sorted nearest first: a bar that would overlap an already placed bar
 * moves up, or down for Below placement, with a small gap, then tries the
 * other vertical direction, then moves right or left in the same row when
 * there is room. If that row has no room either, it moves to the nearest free
 * screen position with the same gap, so bars never overlap each other; a bar
 * with no free position left is not drawn. Nametags labels are placed around
 * every drawn Healthbars item and each other with a small gap, so labels move
 * apart from bars and each other where there is room. Indicators draw far to
 * near.</li>
 * <li>With Through Walls ON indicators are always on top of the world. With
 * Through Walls OFF the shared {@link RenderFrame} eye line-of-sight check
 * decides whether the entity is in sight; glass and other non-occluding blocks
 * and open doors do not count as cover, solid blocks and closed doors do.</li>
 * <li>Health fills are clamped to 0..1, percentages use Current Health
 * divided by Maximum Health, and unusual maximum health values (zero,
 * negative or not finite) fall back to 0% or 100% without errors. Absorption
 * adds a golden segment after the health fill and a {@code +value} part in
 * the numeric text. With Show Status Effects ON, active status effects are
 * added to the label in brackets, harmful effects first and then by name, for
 * example {@code [Poison] [Wither] [Regeneration]}. Harmful and neutral
 * effects come first, beneficial effects last, and each group is sorted by
 * name. {@link HealthbarsStatusEffects} resolves the names from active effect
 * instances when the client has them, and otherwise from the visible effect
 * particles the game syncs for other entities; an effect with particles turned
 * off is not sent to other clients and cannot be shown.</li>
 * <li>Target Mode limits the collected indicators. All (default) keeps every
 * eligible target; Nearest keeps only the nearest targets, up to Nearest
 * Targets; Crosshair keeps only the eligible target whose bounding box is
 * hit first by the camera view ray through the screen center, with the
 * nearest hit winning overlap. Only targets that would draw this frame
 * count toward the limit, so filtered, hidden, out-of-range and off-screen
 * entities take no slot. Unselected entities get no indicator.</li>
 * <li>Hide Full Health Bars skips entities at full health (valid positive
 * maximum health, health at or above it, and no absorption shown); health is
 * tracked before the skip so the first hit shows the damage effect. Damage
 * Effect Off draws no animation, Flash overlays the health fill with fading
 * white for about 0.3 seconds after a health drop, and Trailing Bar draws a
 * pale red segment from the health fill to the health before the drop and
 * shrinks it to the new health over about 0.6 seconds. Both effects draw on
 * the bar styles; Numeric style has no bar.</li>
 * <li>Distance Scaling ON scales indicators and text with distance with the
 * same 0.75x to 1.35x factor as Nametags Dynamic Scaling; OFF keeps the
 * configured Bar Length, Bar Thickness and text size. Distance Fade ON keeps
 * full Opacity through 75% of Render Distance, then fades bars, backgrounds
 * and text linearly to 0% at Render Distance; OFF keeps full Opacity until
 * the entity leaves Render Distance. Opacity is the base alpha and fade
 * multiplies it.</li>
 * <li>Rendering states: each indicator runs inside its own pushed GUI pose
 * that is translated to its layout position, scaled, and popped in a finally
 * block. The renderer changes no OpenGL, depth or scissor state.</li>
 * </ul>
 *
 * <p>The renderer shares the per-frame entity list and sight test through
 * {@link RenderFrame}, and the overhead layout with Nametags through
 * {@link OverheadLayout}. It has its own rules snapshot and projection, reads
 * only the world, entity health and synced status effect data, and never
 * changes health, effects or gameplay values. Recent health changes are kept
 * per living entity in a small map with {@link System#nanoTime()} timestamps;
 * it is cleared when Healthbars is off or the level changes and old entries
 * are pruned after about one second.
 */
public final class HealthbarsRenderer {
	private static final float NEAR_PLANE = 0.05F;
	private static final double SCREEN_LIMIT = 30_000.0;
	private static final int SEGMENT_COUNT = 10;
	private static final int SEGMENT_GAP = 1;
	private static final int VERTICAL_GAP = 4;
	private static final int TEXT_GAP = 2;
	private static final double BAR_HEIGHT_OFFSET = 0.2;
	private static final double HIGH_THRESHOLD = 0.6;
	private static final double MEDIUM_THRESHOLD = 0.3;
	private static final int TEXT_RGB = 0xF3F4F6;
	private static final int ABSORPTION_RGB = 0xFFD54A;
	private static final int FLASH_RGB = 0xFFFFFF;
	private static final int TRAIL_RGB = 0xFDE2E2;
	private static final float FLASH_STRENGTH = 0.85F;
	private static final long FLASH_NANOS = 300_000_000L;
	private static final long TRAIL_NANOS = 600_000_000L;
	private static final long STATE_EXPIRE_NANOS = 1_000_000_000L;
	private static final double DAMAGE_EPSILON = 0.0001;

	/** Recent health change state per living entity UUID. */
	private static final Map<UUID, DamageState> DAMAGE_STATES = new HashMap<>();
	private static ClientLevel trackedLevel;

	private HealthbarsRenderer() {
	}

	public static void renderHud(GuiGraphics graphics, Minecraft client) {
		HealthbarsMod.Rules rules = HealthbarsMod.rules();

		if (!rules.active || !(rules.opacity > 0.0F)) {
			resetDamageState();
			return;
		}

		OverheadLayout.Layout layout = OverheadLayout.get(graphics, client);

		if (layout.bars.isEmpty()) {
			return;
		}

		Font font = client.font;

		// Draw far to near.
		for (int i = layout.bars.size() - 1; i >= 0; i--) {
			BarItem item = layout.bars.get(i);
			graphics.pose().pushMatrix();

			try {
				graphics.pose().translate(item.x, item.y);
				graphics.pose().scale(item.scale, item.scale);

				if (item.vertical) {
					drawVertical(graphics, font, rules, item);
				} else {
					drawHorizontal(graphics, font, rules, item);
				}
			} finally {
				graphics.pose().popMatrix();
			}
		}
	}

	/** Collects the healthbar items and their screen rects for the shared overhead layout. */
	static List<BarItem> collectItems(GuiGraphics graphics, Minecraft client) {
		List<BarItem> items = new ArrayList<>();
		HealthbarsMod.Rules rules = HealthbarsMod.rules();

		if (!rules.active || !(rules.opacity > 0.0F)) {
			return items;
		}

		ClientLevel level = client.level;
		LocalPlayer player = client.player;

		if (level == null || player == null) {
			if (level == null) {
				resetDamageState();
			}

			return items;
		}

		if (level != trackedLevel) {
			DAMAGE_STATES.clear();
			trackedLevel = level;
		}

		GameRenderer gameRenderer = client.gameRenderer;
		Camera camera = gameRenderer.getMainCamera();

		if (!camera.isInitialized()) {
			return items;
		}

		float partialTick = client.getDeltaTracker().getGameTimeDeltaPartialTick(false);
		float fov = ((GameRendererAccessor) gameRenderer).customclient$getFov(camera, partialTick, true);
		int guiWidth = graphics.guiWidth();
		int guiHeight = graphics.guiHeight();

		if (guiWidth <= 0 || guiHeight <= 0) {
			return items;
		}

		Projector projector = new Projector(camera, gameRenderer.getProjectionMatrix(fov), guiWidth, guiHeight);
		Vec3 cameraPos = camera.position();
		double maxDistance = rules.renderDistance;
		double maxDistanceSq = maxDistance * maxDistance;
		Font font = client.font;
		float[] screen = new float[2];
		float[] corners = new float[16];
		boolean vertical = HealthbarsMod.STYLE_VERTICAL.equals(rules.style);
		boolean below = !vertical && HealthbarsMod.PLACEMENT_BELOW.equals(rules.placement);
		long now = System.nanoTime();

		for (Entity entity : RenderFrame.entities(level)) {
			if (!HealthbarsMod.isTarget(entity, player) || !(entity instanceof LivingEntity living)) {
				continue;
			}

			Vec3 position = living.getPosition(partialTick);

			if (cameraPos.distanceToSqr(position) > maxDistanceSq) {
				continue;
			}

			double distance = cameraPos.distanceTo(position);

			if (distance > maxDistance) {
				continue;
			}

			float scale = rules.distanceScaling ? OverheadDistance.scale(distance) : 1.0F;
			float fade = OverheadDistance.fade(distance, maxDistance, rules.distanceFade);

			if (!(fade > 0.0F) || !(scale > 0.0F) || !Float.isFinite(scale)) {
				continue;
			}

			AABB box = entityBounds(living, position);
			double centerX = (box.minX + box.maxX) * 0.5;
			double centerY = (box.minY + box.maxY) * 0.5;
			double centerZ = (box.minZ + box.maxZ) * 0.5;

			DamageState damage = updateDamage(living, now);

			if (!rules.throughWalls
					&& !RenderFrame.hasLineOfSight(level, cameraPos, living.getEyePosition(partialTick), living)) {
				continue;
			}

			if (rules.hideFullHealth && isFullHealth(living, rules)) {
				continue;
			}

			float minX = 0.0F;
			float minY = 0.0F;
			float maxX = 0.0F;
			float maxY = 0.0F;

			if (vertical) {
				if (!projector.isInFront(centerX, centerY, centerZ)) {
					continue;
				}

				projectBox(projector, box, corners);
				minX = Float.MAX_VALUE;
				minY = Float.MAX_VALUE;
				maxX = -Float.MAX_VALUE;
				maxY = -Float.MAX_VALUE;

				for (int i = 0; i < corners.length; i += 2) {
					minX = Math.min(minX, corners[i]);
					maxX = Math.max(maxX, corners[i]);
					minY = Math.min(minY, corners[i + 1]);
					maxY = Math.max(maxY, corners[i + 1]);
				}

				if (maxX < 0.0F || minX > guiWidth || maxY < 0.0F || minY > guiHeight) {
					continue;
				}
			} else {
				double anchorX = centerX;
				double anchorY = below ? box.minY - BAR_HEIGHT_OFFSET : box.maxY + BAR_HEIGHT_OFFSET;
				double anchorZ = centerZ;

				if (!projector.isInFront(anchorX, anchorY, anchorZ)) {
					continue;
				}

				if (!projector.project(anchorX, anchorY, anchorZ, screen)) {
					continue;
				}

				if (screen[0] < 0.0F || screen[0] > guiWidth || screen[1] < 0.0F || screen[1] > guiHeight) {
					continue;
				}
			}

			String tag = HealthbarsMod.tagFor(living, player);
			int recolor = HealthbarsMod.recolorFor(living, player);
			String statusEffects = HealthbarsStatusEffects.text(living, rules.showStatusEffects);
			Stats stats = stats(living, rules, tag, recolor, damage, now, statusEffects);

			if (vertical) {
				int barWidth = rules.thickness;
				int barHeight = rules.length;
				int textWidth = stats.text.isEmpty() ? 0 : font.width(stats.text);
				int gap = textWidth > 0 ? 3 : 0;
				int groupWidth = barWidth + gap + textWidth;
				int groupHeight = Math.max(barHeight, textWidth > 0 ? font.lineHeight : 0);
				int scaledWidth = Math.max(1, (int) Math.ceil(groupWidth * scale));
				int scaledHeight = Math.max(1, (int) Math.ceil(groupHeight * scale));
				int left = clampInt(Math.round(maxX) + VERTICAL_GAP, 1, Math.max(1, guiWidth - scaledWidth - 1));
				int top = clampInt(Math.round((minY + maxY) * 0.5F - scaledHeight * 0.5F), 1,
						Math.max(1, guiHeight - scaledHeight - 1));
				items.add(new BarItem(stats, true, false, barWidth, barHeight, textWidth, gap, left, top,
						groupWidth, groupHeight, scaledWidth, scaledHeight, scale,
						(float) clamp01(rules.opacity * fade), distance, box));
			} else {
				boolean numeric = HealthbarsMod.STYLE_NUMERIC.equals(rules.style);
				boolean compact = HealthbarsMod.STYLE_COMPACT.equals(rules.style);
				int barWidth = numeric ? 0 : compact ? Math.max(16, Math.round(rules.length * 0.5F)) : rules.length;
				int barHeight = numeric ? 0 : compact ? Math.max(2, Math.round(rules.thickness * 0.5F)) : rules.thickness;
				int textWidth = stats.text.isEmpty() ? 0 : font.width(stats.text);
				int gap = barWidth > 0 && textWidth > 0 ? TEXT_GAP : 0;
				int groupWidth = Math.max(barWidth, textWidth);
				int groupHeight = barHeight + gap + (textWidth > 0 ? font.lineHeight : 0);
				int scaledWidth = Math.max(1, (int) Math.ceil(groupWidth * scale));
				int scaledHeight = Math.max(1, (int) Math.ceil(groupHeight * scale));
				int left = clampInt(Math.round(screen[0] - scaledWidth / 2.0F), 1,
						Math.max(1, guiWidth - scaledWidth - 1));
				int desiredTop = below ? Math.round(screen[1]) : Math.round(screen[1] - scaledHeight);
				int top = clampInt(desiredTop, 1, Math.max(1, guiHeight - scaledHeight - 1));
				items.add(new BarItem(stats, false, below, barWidth, barHeight, textWidth, gap, left, top,
						groupWidth, groupHeight, scaledWidth, scaledHeight, scale,
						(float) clamp01(rules.opacity * fade), distance, box));
			}
		}

		DAMAGE_STATES.values().removeIf(state -> now - state.lastSeenNanos > STATE_EXPIRE_NANOS);
		return OverheadTargets.select(items, rules.targetMode, rules.nearestTargets, camera,
				item -> item.distance, item -> item.bounds);
	}

	/** Clears the recent damage states; called when Healthbars turns off. */
	public static void resetDamageState() {
		DAMAGE_STATES.clear();
		trackedLevel = null;
	}

	// ----- Damage tracking and health values. -----

	private static DamageState updateDamage(LivingEntity living, long now) {
		float health = safeHealth(living);
		DamageState state = DAMAGE_STATES.get(living.getUUID());

		if (state == null) {
			state = new DamageState(health, now);
			DAMAGE_STATES.put(living.getUUID(), state);
			return state;
		}

		if (health < state.lastHealth - DAMAGE_EPSILON) {
			double activeTrail = state.currentTrail(now);
			state.trailHealth = (float) Math.max(activeTrail, state.lastHealth);
			state.trailStartNanos = now;
			state.flashStartNanos = now;
		} else if (health > state.lastHealth + DAMAGE_EPSILON) {
			state.trailHealth = health;
			state.trailStartNanos = -1L;
		}

		state.lastHealth = health;
		state.lastSeenNanos = now;
		return state;
	}

	private static boolean isFullHealth(LivingEntity living, HealthbarsMod.Rules rules) {
		float health = living.getHealth();
		float max = living.getMaxHealth();

		if (!Float.isFinite(health) || !Float.isFinite(max) || max <= 0.0F || health < max) {
			return false;
		}

		return !rules.showAbsorption || nonNegative(living.getAbsorptionAmount()) <= 0.0;
	}

	private static float safeHealth(LivingEntity living) {
		float health = living.getHealth();
		return Float.isFinite(health) && health > 0.0F ? health : 0.0F;
	}

	private static Stats stats(LivingEntity living, HealthbarsMod.Rules rules, String tag, int recolor,
			DamageState damage, long now, String statusEffects) {
		double health = nonNegative(living.getHealth());
		double maxRaw = living.getMaxHealth();
		boolean validMax = Double.isFinite(maxRaw) && maxRaw > 0.0;
		double max = validMax ? maxRaw : Math.max(health, 1.0);
		double ratio = validMax ? clamp01(health / maxRaw) : health > 0.0 ? 1.0 : 0.0;
		double absorption = rules.showAbsorption ? nonNegative(living.getAbsorptionAmount()) : 0.0;
		double total = max + absorption;

		if (!(total > 0.0) || !Double.isFinite(total)) {
			total = 1.0;
		}

		double healthFill = clamp01(health / total);
		double absorptionFill = clamp01(absorption / total);

		if (healthFill + absorptionFill > 1.0) {
			absorptionFill = Math.max(0.0, 1.0 - healthFill);
		}

		String text = buildText(rules, health, max, validMax, absorption, ratio);

		if (tag != null) {
			text = text.isEmpty() ? "[" + tag + "]" : "[" + tag + "] " + text;
		}

		if (!statusEffects.isEmpty()) {
			text = text.isEmpty() ? statusEffects : text + " " + statusEffects;
		}

		double trailFill = Math.max(healthFill, clamp01(damage.currentTrail(now) / total));
		return new Stats(healthFill, absorptionFill, ratio, text, recolor, trailFill, damage.flashFactor(now));
	}

	private static String buildText(HealthbarsMod.Rules rules, double health, double max, boolean validMax,
			double absorption, double ratio) {
		boolean numericStyle = HealthbarsMod.STYLE_NUMERIC.equals(rules.style);
		boolean numeric = rules.showNumericValues || numericStyle;
		StringBuilder text = new StringBuilder();

		if (numeric) {
			boolean added = false;

			if (rules.showHealth) {
				text.append(formatNumber(health));
				added = true;
			}

			if (rules.showMaxHealth) {
				if (added) {
					text.append('/');
				}

				text.append(validMax ? formatNumber(max) : "?");
				added = true;
			}

			if (rules.showAbsorption && absorption > 0.0) {
				if (added) {
					text.append(' ');
				}

				text.append('+').append(formatNumber(absorption));
				added = true;
			}

			// Numeric style always shows the exact health values, even when the numeric switches are off.
			if (numericStyle && !added) {
				text.append(formatNumber(health)).append('/').append(validMax ? formatNumber(max) : "?");

				if (rules.showAbsorption && absorption > 0.0) {
					text.append(" +").append(formatNumber(absorption));
				}
			}
		}

		if (rules.showPercentage) {
			String percent = Math.round(ratio * 100.0) + "%";

			if (text.length() > 0) {
				text.append(" (").append(percent).append(')');
			} else {
				text.append(percent);
			}
		}

		return text.toString();
	}

	private static double nonNegative(float value) {
		double number = value;
		return Double.isFinite(number) && number > 0.0 ? number : 0.0;
	}

	private static String formatNumber(double value) {
		if (!Double.isFinite(value)) {
			return "?";
		}

		if (Math.abs(value - Math.rint(value)) < 0.05) {
			return Long.toString(Math.round(value));
		}

		return EspRenderer.formatOneDecimal(value);
	}

	// ----- Colors. -----

	private static int thresholdColor(HealthbarsMod.Rules rules, double ratio) {
		if (!rules.dynamicColors) {
			return rules.highColor;
		}

		if (ratio >= HIGH_THRESHOLD) {
			return rules.highColor;
		}

		if (ratio >= MEDIUM_THRESHOLD) {
			return rules.mediumColor;
		}

		return rules.lowColor;
	}

	/** Smooth Low to Medium to High blend for a health ratio between 0 and 1. */
	private static int smoothColor(HealthbarsMod.Rules rules, double ratio) {
		double value = clamp01(ratio);

		if (value < 0.5) {
			return lerpColor(rules.lowColor, rules.mediumColor, value / 0.5);
		}

		return lerpColor(rules.mediumColor, rules.highColor, (value - 0.5) / 0.5);
	}

	private static int lerpColor(int from, int to, double t) {
		double value = clamp01(t);
		int red = (int) Math.round(((from >> 16) & 0xFF) + (((to >> 16) & 0xFF) - ((from >> 16) & 0xFF)) * value);
		int green = (int) Math.round(((from >> 8) & 0xFF) + (((to >> 8) & 0xFF) - ((from >> 8) & 0xFF)) * value);
		int blue = (int) Math.round((from & 0xFF) + ((to & 0xFF) - (from & 0xFF)) * value);
		return (red << 16) | (green << 8) | blue;
	}

	private static int withAlpha(int rgb, float opacity) {
		int alpha = clampInt((int) Math.round(clamp01(opacity) * 255.0F), 0, 255);
		return (alpha << 24) | (rgb & 0xFFFFFF);
	}

	private static void drawTrail(GuiGraphics graphics, int x, int y, int width, int height, float opacity) {
		if (width > 0 && height > 0) {
			graphics.fill(x, y, x + width, y + height, withAlpha(TRAIL_RGB, opacity));
		}
	}

	private static void drawFlash(GuiGraphics graphics, int x, int y, int width, int height, Stats stats,
			float opacity) {
		if (width <= 0 || height <= 0 || !(stats.flash > 0.0)) {
			return;
		}

		graphics.fill(x, y, x + width, y + height,
				withAlpha(FLASH_RGB, (float) (stats.flash * FLASH_STRENGTH * opacity)));
	}

	// ----- Horizontal indicators above or below the entity. -----

	private static void drawHorizontal(GuiGraphics graphics, Font font, HealthbarsMod.Rules rules, BarItem item) {
		Stats stats = item.stats;
		boolean numeric = HealthbarsMod.STYLE_NUMERIC.equals(rules.style);
		int textY = item.below ? (item.barWidth > 0 ? item.barHeight + item.gap : 0) : 0;

		if (item.textWidth > 0) {
			int textX = (item.width - item.textWidth) / 2;
			int textColor = stats.recolor != FriendHandling.NO_RECOLOR
					? stats.recolor
					: numeric ? thresholdColor(rules, stats.ratio) : TEXT_RGB;
			graphics.drawString(font, stats.text, textX, textY, withAlpha(textColor, item.opacity), true);
		}

		if (item.barWidth <= 0) {
			return;
		}

		int barX = (item.width - item.barWidth) / 2;
		int barY = item.below ? 0 : (item.textWidth > 0 ? font.lineHeight + item.gap : 0);

		if (HealthbarsMod.STYLE_SEGMENTED.equals(rules.style)) {
			drawSegmentedBar(graphics, barX, barY, item.barWidth, item.barHeight, stats, rules, item.opacity);
		} else if (HealthbarsMod.STYLE_GRADIENT.equals(rules.style) && stats.recolor == FriendHandling.NO_RECOLOR) {
			drawGradientBar(graphics, barX, barY, item.barWidth, item.barHeight, stats, rules, item.opacity);
		} else {
			int fillColor = stats.recolor != FriendHandling.NO_RECOLOR ? stats.recolor : thresholdColor(rules, stats.ratio);
			drawHorizontalBar(graphics, barX, barY, item.barWidth, item.barHeight, stats, fillColor, rules,
					item.opacity);
		}
	}

	// ----- Vertical indicator beside the entity. -----

	private static void drawVertical(GuiGraphics graphics, Font font, HealthbarsMod.Rules rules, BarItem item) {
		Stats stats = item.stats;
		int barX = 0;
		int barY = (item.height - item.barHeight) / 2;
		int fillColor = stats.recolor != FriendHandling.NO_RECOLOR ? stats.recolor : thresholdColor(rules, stats.ratio);
		drawVerticalBar(graphics, barX, barY, item.barWidth, item.barHeight, stats, fillColor, rules,
				item.opacity);

		if (item.textWidth > 0) {
			int textX = item.barWidth + item.gap;
			int textY = (item.height - font.lineHeight) / 2;
			int textColor = stats.recolor != FriendHandling.NO_RECOLOR ? stats.recolor : TEXT_RGB;
			graphics.drawString(font, stats.text, textX, textY, withAlpha(textColor, item.opacity), true);
		}
	}

	// ----- Bar drawing. -----

	private static void drawHorizontalBar(GuiGraphics graphics, int x, int y, int width, int height, Stats stats,
			int fillColor, HealthbarsMod.Rules rules, float opacity) {
		int inset = width >= 4 && height >= 3 ? 1 : 0;
		graphics.fill(x, y, x + width, y + height, withAlpha(rules.backgroundColor, opacity));
		int innerX = x + inset;
		int innerY = y + inset;
		int innerWidth = width - inset * 2;
		int innerHeight = height - inset * 2;

		if (innerWidth <= 0 || innerHeight <= 0) {
			return;
		}

		graphics.fill(innerX, innerY, innerX + innerWidth, innerY + innerHeight,
				withAlpha(rules.backgroundColor, opacity * 0.45F));
		int fillWidth = clampInt((int) Math.round(innerWidth * stats.healthFill), 0, innerWidth);
		int trailWidth = clampInt((int) Math.round(innerWidth * stats.trailFill), fillWidth, innerWidth);
		int absorptionWidth = clampInt((int) Math.round(innerWidth * stats.absorptionFill), 0, innerWidth - fillWidth);
		drawTrail(graphics, innerX + fillWidth, innerY, trailWidth - fillWidth, innerHeight, opacity);

		if (fillWidth > 0) {
			graphics.fill(innerX, innerY, innerX + fillWidth, innerY + innerHeight,
					withAlpha(fillColor, opacity));
			drawFlash(graphics, innerX, innerY, fillWidth, innerHeight, stats, opacity);
		}

		if (absorptionWidth > 0) {
			graphics.fill(innerX + fillWidth, innerY, innerX + fillWidth + absorptionWidth, innerY + innerHeight,
					withAlpha(ABSORPTION_RGB, opacity));
		}
	}

	private static void drawVerticalBar(GuiGraphics graphics, int x, int y, int width, int height, Stats stats,
			int fillColor, HealthbarsMod.Rules rules, float opacity) {
		int inset = width >= 3 && height >= 4 ? 1 : 0;
		graphics.fill(x, y, x + width, y + height, withAlpha(rules.backgroundColor, opacity));
		int innerX = x + inset;
		int innerY = y + inset;
		int innerWidth = width - inset * 2;
		int innerHeight = height - inset * 2;

		if (innerWidth <= 0 || innerHeight <= 0) {
			return;
		}

		graphics.fill(innerX, innerY, innerX + innerWidth, innerY + innerHeight,
				withAlpha(rules.backgroundColor, opacity * 0.45F));
		int fillHeight = clampInt((int) Math.round(innerHeight * stats.healthFill), 0, innerHeight);
		int trailHeight = clampInt((int) Math.round(innerHeight * stats.trailFill), fillHeight, innerHeight);
		int absorptionHeight = clampInt((int) Math.round(innerHeight * stats.absorptionFill), 0,
				innerHeight - fillHeight);
		int bottom = innerY + innerHeight;
		drawTrail(graphics, innerX, bottom - trailHeight, innerWidth, trailHeight - fillHeight, opacity);

		if (fillHeight > 0) {
			graphics.fill(innerX, bottom - fillHeight, innerX + innerWidth, bottom,
					withAlpha(fillColor, opacity));
			drawFlash(graphics, innerX, bottom - fillHeight, innerWidth, fillHeight, stats, opacity);
		}

		if (absorptionHeight > 0) {
			int absorptionBottom = bottom - fillHeight;
			graphics.fill(innerX, absorptionBottom - absorptionHeight, innerX + innerWidth, absorptionBottom,
					withAlpha(ABSORPTION_RGB, opacity));
		}
	}

	/**
	 * Gradient style: the fill is a horizontal Low to Medium to High blend. The
	 * part that is filled ends at the color of the remaining health, so more
	 * health reveals more of the transition.
	 */
	private static void drawGradientBar(GuiGraphics graphics, int x, int y, int width, int height, Stats stats,
			HealthbarsMod.Rules rules, float opacity) {
		int inset = width >= 4 && height >= 3 ? 1 : 0;
		graphics.fill(x, y, x + width, y + height, withAlpha(rules.backgroundColor, opacity));
		int innerX = x + inset;
		int innerY = y + inset;
		int innerWidth = width - inset * 2;
		int innerHeight = height - inset * 2;

		if (innerWidth <= 0 || innerHeight <= 0) {
			return;
		}

		graphics.fill(innerX, innerY, innerX + innerWidth, innerY + innerHeight,
				withAlpha(rules.backgroundColor, opacity * 0.45F));
		int fillWidth = clampInt((int) Math.round(innerWidth * stats.healthFill), 0, innerWidth);
		int trailWidth = clampInt((int) Math.round(innerWidth * stats.trailFill), fillWidth, innerWidth);
		int absorptionWidth = clampInt((int) Math.round(innerWidth * stats.absorptionFill), 0, innerWidth - fillWidth);

		for (int i = 0; i < fillWidth; i++) {
			double position = fillWidth <= 1 ? stats.ratio : stats.ratio * i / (double) (fillWidth - 1);
			int color = smoothColor(rules, position);
			graphics.fill(innerX + i, innerY, innerX + i + 1, innerY + innerHeight, withAlpha(color, opacity));
		}

		drawTrail(graphics, innerX + fillWidth, innerY, trailWidth - fillWidth, innerHeight, opacity);
		drawFlash(graphics, innerX, innerY, fillWidth, innerHeight, stats, opacity);

		if (absorptionWidth > 0) {
			graphics.fill(innerX + fillWidth, innerY, innerX + fillWidth + absorptionWidth, innerY + innerHeight,
					withAlpha(ABSORPTION_RGB, opacity));
		}
	}

	private static void drawSegmentedBar(GuiGraphics graphics, int x, int y, int width, int height, Stats stats,
			HealthbarsMod.Rules rules, float opacity) {
		int inset = width >= 4 && height >= 3 ? 1 : 0;
		graphics.fill(x, y, x + width, y + height, withAlpha(rules.backgroundColor, opacity));
		int innerX = x + inset;
		int innerY = y + inset;
		int innerWidth = width - inset * 2;
		int innerHeight = height - inset * 2;

		if (innerWidth <= 0 || innerHeight <= 0) {
			return;
		}

		graphics.fill(innerX, innerY, innerX + innerWidth, innerY + innerHeight,
				withAlpha(rules.backgroundColor, opacity * 0.45F));
		int segments = Math.min(SEGMENT_COUNT, Math.max(1, (innerWidth + SEGMENT_GAP) / 3));
		double trailEnd = Math.max(stats.healthFill, Math.min(1.0, stats.trailFill));
		double absorptionEnd = Math.min(1.0, stats.healthFill + stats.absorptionFill);
		int fillColor = stats.recolor != FriendHandling.NO_RECOLOR ? stats.recolor : thresholdColor(rules, stats.ratio);

		for (int i = 0; i < segments; i++) {
			int segmentStartX = innerX + (int) Math.round(i * innerWidth / (double) segments);
			int segmentEndX = innerX + (int) Math.round((i + 1) * innerWidth / (double) segments);
			int drawEndX = i < segments - 1 ? Math.max(segmentStartX + 1, segmentEndX - SEGMENT_GAP) : segmentEndX;
			int segmentWidth = drawEndX - segmentStartX;

			if (segmentWidth <= 0) {
				continue;
			}

			double start = i / (double) segments;
			double end = (i + 1) / (double) segments;
			double span = end - start;
			double healthOverlap = Math.max(0.0, Math.min(end, stats.healthFill) - start);
			double trailOverlap = Math.max(0.0,
					Math.min(end, trailEnd) - Math.max(start, stats.healthFill));
			double absorptionOverlap = Math.max(0.0,
					Math.min(end, absorptionEnd) - Math.max(start, stats.healthFill));
			int healthWidth = clampInt((int) Math.round(segmentWidth * (healthOverlap / span)), 0, segmentWidth);
			int trailWidth = clampInt((int) Math.round(segmentWidth * (trailOverlap / span)), 0,
					segmentWidth - healthWidth);
			int absorptionWidth = clampInt((int) Math.round(segmentWidth * (absorptionOverlap / span)), 0,
					segmentWidth - healthWidth);

			if (trailWidth > 0) {
				graphics.fill(segmentStartX + healthWidth, innerY, segmentStartX + healthWidth + trailWidth,
						innerY + innerHeight, withAlpha(TRAIL_RGB, opacity));
			}

			if (healthWidth > 0) {
				graphics.fill(segmentStartX, innerY, segmentStartX + healthWidth, innerY + innerHeight,
						withAlpha(fillColor, opacity));
				drawFlash(graphics, segmentStartX, innerY, healthWidth, innerHeight, stats, opacity);
			}

			if (absorptionWidth > 0) {
				graphics.fill(segmentStartX + healthWidth, innerY, segmentStartX + healthWidth + absorptionWidth,
						innerY + innerHeight, withAlpha(ABSORPTION_RGB, opacity));
			}
		}
	}

	// ----- Geometry helpers. -----

	private static AABB entityBounds(Entity entity, Vec3 interpolatedPos) {
		Vec3 offset = interpolatedPos.subtract(entity.position());
		return entity.getBoundingBox().move(offset);
	}

	private static double clamp01(double value) {
		return Math.max(0.0, Math.min(1.0, value));
	}

	private static int clampInt(int value, int min, int max) {
		return Math.max(min, Math.min(max, value));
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

	/** Computed health values and text for one entity this frame. */
	private record Stats(double healthFill, double absorptionFill, double ratio, String text, int recolor,
			double trailFill, double flash) {
	}

	/** One healthbar indicator with its placed screen rect for the shared overhead layout. */
	static final class BarItem {
		int x;
		int y;
		final int scaledWidth;
		final int scaledHeight;
		final float scale;
		final double distance;
		final AABB bounds;
		private final Stats stats;
		private final boolean vertical;
		private final boolean below;
		private final int width;
		private final int height;
		private final int barWidth;
		private final int barHeight;
		private final int textWidth;
		private final int gap;
		private final float opacity;

		BarItem(Stats stats, boolean vertical, boolean below, int barWidth, int barHeight, int textWidth, int gap,
				int x, int y, int width, int height, int scaledWidth, int scaledHeight, float scale, float opacity,
				double distance, AABB bounds) {
			this.stats = stats;
			this.vertical = vertical;
			this.below = below;
			this.barWidth = barWidth;
			this.barHeight = barHeight;
			this.textWidth = textWidth;
			this.gap = gap;
			this.x = x;
			this.y = y;
			this.width = width;
			this.height = height;
			this.scaledWidth = scaledWidth;
			this.scaledHeight = scaledHeight;
			this.scale = scale;
			this.opacity = opacity;
			this.distance = distance;
			this.bounds = bounds;
		}

		/** Whether this bar stacks downward first when it overlaps another bar. */
		boolean prefersDown() {
			return this.below;
		}
	}

	/** Recent health change state for one entity; times use {@link System#nanoTime()}. */
	private static final class DamageState {
		float lastHealth;
		float trailHealth;
		long trailStartNanos = -1L;
		long flashStartNanos = -1L;
		long lastSeenNanos;

		DamageState(float health, long now) {
			this.lastHealth = health;
			this.trailHealth = health;
			this.lastSeenNanos = now;
		}

		double currentTrail(long now) {
			if (this.trailStartNanos < 0L || this.trailHealth <= this.lastHealth) {
				return this.lastHealth;
			}

			double elapsed = (now - this.trailStartNanos) / (double) TRAIL_NANOS;

			if (elapsed >= 1.0 || elapsed < 0.0) {
				return this.lastHealth;
			}

			return this.trailHealth + (this.lastHealth - this.trailHealth) * clamp01(elapsed);
		}

		double flashFactor(long now) {
			if (this.flashStartNanos < 0L) {
				return 0.0;
			}

			double elapsed = (now - this.flashStartNanos) / (double) FLASH_NANOS;
			return elapsed >= 0.0 && elapsed < 1.0 ? 1.0 - elapsed : 0.0;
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
