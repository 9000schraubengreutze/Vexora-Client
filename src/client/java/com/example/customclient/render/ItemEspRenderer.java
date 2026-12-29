package com.example.customclient.render;

import java.util.ArrayList;
import java.util.List;

import com.example.customclient.mixin.GameRendererAccessor;
import com.example.customclient.mod.builtin.ItemEspMod;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gizmos.GizmoProperties;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Draws the merged dropped-item overlay for {@link ItemEspMod}, the shared
 * overlay of the former ItemESP and LootESP modules.
 *
 * <p>The targets are collected once per pass from the shared per-frame entity
 * list of {@link RenderFrame}: only {@link ItemEntity} instances with a
 * non-empty stack, a target match by the active Filter Mode (Item Filters,
 * Loot Filters or both) and a position inside the render distance are kept.
 * Every entity is counted once, so an item stack that passes both filter sets
 * still gets one marker. The
 * game keeps that list in step with the world, so a collected, merged or
 * despawned item loses its marker at once, and the interpolated entity
 * position and bounding box keep the marker on a moving or floating item.
 *
 * <p>2D Box, Outline, Tracer and the labels are drawn in the HUD layer above
 * the world. Each item is moved to its interpolated position and its bounding
 * box is projected with the camera rotation, the field of view and the
 * projection matrix of this frame. The projection, bounding box, visibility
 * test and drawing helpers of {@link EspRenderer} are shared with Entity ESP,
 * so all modules place and draw their markers the same way, and the
 * clear-view box test comes from the same {@link RenderFrame} cache, so
 * ItemESP shares it with Entity ESP and ChestESP; Tracers reuses the center
 * ray when it checks the same box. Items behind the
 * camera are skipped; boxes that cross the near plane are clipped against it
 * before projection. With Through Walls OFF a block sight test hides items
 * that blocks cover.
 *
 * <p>3D Box goes through the vanilla gizmo pipeline of the level renderer
 * (see {@code LevelRendererEspMixin}). The target list of the world pass is
 * kept for the HUD labels of the same frame, so the entities are read and
 * tested only once per frame. With Through Walls ON the boxes are added to the
 * always-on-top pass; with Through Walls OFF they stay in the depth tested
 * main pass. This mod never changes OpenGL or render states itself.
 *
 * <p>Glow mode hands the matching item entities to the vanilla entity outline
 * pass: {@link #forceGlow(Entity)} and {@link #glowColor(Entity)} are called
 * by {@code MinecraftGlowMixin} and {@code EntityGlowMixin} after Entity ESP,
 * so Entity ESP keeps its glow color when both modules mark the same item.
 *
 * <p>Labels show the item name (the custom name for renamed items), the stack
 * count, the distance and the enchantments, each behind its own switch. The
 * name line uses the item color, the distance line uses a soft light color
 * and the enchantment lines use a soft light color. Enchantment names come
 * from the game ({@code Enchantment.getFullname}), so they show the names and
 * Roman levels of the current game language.
 */
public final class ItemEspRenderer {
	private static final float EDGE_LIMIT = 4_000.0F;
	private static final int DISTANCE_TEXT_COLOR = 0xFFF3F4F6;
	private static final int ENCHANT_TEXT_COLOR = 0xFFC7D2FE;
	private static final int MAX_NAME_LENGTH = 30;
	private static final float ENCHANT_LINE_WIDTH = 170.0F;
	private static final int MAX_ENCHANTMENTS = 10;
	private static final int LABEL_PAD = 2;
	private static List<ItemTarget> frameTargets;
	private static ClientLevel frameLevel;
	private static long frameStamp = -1L;

	private ItemEspRenderer() {
	}

	/** One dropped item of the current pass: the entity, its stack, box, distance and color. */
	private record ItemTarget(ItemEntity entity, ItemStack stack, AABB box, double distance, int color) {
	}

	/** Drops the target list kept from the world gizmo pass; called at frame start and on clear. */
	static void clearFrameCache() {
		frameTargets = null;
		frameLevel = null;
		frameStamp = -1L;
	}

	// ----- Glow mode hooks. -----

	/**
	 * Tells whether the entity must glow for the ItemESP Glow mode. Called by
	 * {@code MinecraftGlowMixin} from {@code Minecraft.shouldEntityAppearGlowing}
	 * after Entity ESP.
	 */
	public static boolean forceGlow(Entity entity) {
		return glowColor(entity) != EspRenderer.NO_GLOW;
	}

	/**
	 * The glow color (0xRRGGBB) for the ItemESP Glow mode, or
	 * {@link EspRenderer#NO_GLOW} when the entity is not an ItemESP target.
	 * Uses the same target rules, render distance and (with Through Walls OFF)
	 * block sight test as the other ItemESP modes. Called by
	 * {@code EntityGlowMixin} from {@code Entity.getTeamColor} after Entity ESP.
	 */
	public static int glowColor(Entity entity) {
		ItemEspMod mod = ItemEspMod.active();

		if (mod == null || !ItemEspMod.MODE_GLOW.equals(mod.mode()) || !(entity instanceof ItemEntity itemEntity)) {
			return EspRenderer.NO_GLOW;
		}

		Minecraft client = Minecraft.getInstance();
		LocalPlayer player = client.player;

		if (player == null || client.level == null) {
			return EspRenderer.NO_GLOW;
		}

		Camera camera = client.gameRenderer.getMainCamera();
		Vec3 origin = camera.isInitialized() ? camera.position() : player.position();
		Vec3 pos = entity.position();

		if (!inRange(mod, origin, pos) || !mod.isTarget(entity, player, client.getCameraEntity())) {
			return EspRenderer.NO_GLOW;
		}

		if (!mod.throughWalls() && !EspRenderer.isVisible(client.level, origin, EspRenderer.entityBounds(entity, pos),
				entity)) {
			return EspRenderer.NO_GLOW;
		}

		return mod.colorFor(itemEntity.getItem()) & 0xFFFFFF;
	}

	/** True when the point is inside the ItemESP render distance around the camera. */
	private static boolean inRange(ItemEspMod mod, Vec3 origin, Vec3 pos) {
		double maxDistance = mod.renderDistance();
		return origin.distanceToSqr(pos) <= maxDistance * maxDistance;
	}

	// ----- World-space gizmos: 3D Box. -----

	/**
	 * Adds the world-space ItemESP geometry to the gizmo collector of the level
	 * renderer. Called by {@code LevelRendererEspMixin} at the head of
	 * {@code LevelRenderer.renderLevel}, before the game finalizes and draws
	 * the collected gizmos of this frame.
	 */
	public static void emitWorldGizmos(LevelRenderer renderer, Camera camera, float partialTick) {
		ItemEspMod mod = ItemEspMod.active();

		if (mod == null || !ItemEspMod.MODE_3D.equals(mod.mode())) {
			return;
		}

		Minecraft client = Minecraft.getInstance();
		ClientLevel level = client.level;
		LocalPlayer player = client.player;

		if (level == null || player == null || !camera.isInitialized()) {
			return;
		}

		try (Gizmos.TemporaryCollection collection = renderer.collectPerFrameGizmos()) {
			List<ItemTarget> targets = collect(level, player, camera.entity(), mod, camera.position(), partialTick);
			frameTargets = targets;
			frameLevel = level;
			frameStamp = RenderFrame.frameVersion();
			float width = (float) mod.outlineThickness();
			int fillAlpha = (int) Math.round(mod.boxOpacity() * 255.0);
			boolean alwaysOnTop = mod.throughWalls();

			for (ItemTarget target : targets) {
				int color = target.color();
				GizmoStyle style = fillAlpha > 0
						? GizmoStyle.strokeAndFill(color, width, EspRenderer.withAlpha(color, fillAlpha))
						: GizmoStyle.stroke(color, width);
				GizmoProperties properties = Gizmos.cuboid(target.box(), style);

				if (alwaysOnTop) {
					properties.setAlwaysOnTop();
				}
			}
		}
	}

	// ----- HUD layer: 2D Box, Outline, Tracer, labels. -----

	/**
	 * Draws the screen-space ItemESP parts. Called by
	 * {@link ItemEspMod#onHudRender}.
	 */
	public static void renderHud(GuiGraphics graphics, Minecraft client, ItemEspMod mod) {
		ClientLevel level = client.level;
		LocalPlayer player = client.player;

		if (level == null || player == null) {
			return;
		}

		String mode = mod.mode();
		boolean drawBox = ItemEspMod.MODE_2D.equals(mode);
		boolean drawOutline = ItemEspMod.MODE_OUTLINE.equals(mode);
		boolean drawTracer = ItemEspMod.MODE_TRACER.equals(mode);
		boolean labels = mod.showItemName() || mod.showStackCount() || mod.showDistance()
				|| mod.showEnchantments();

		if (!drawBox && !drawOutline && !drawTracer && !labels) {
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
		Font font = client.font;
		boolean checkVisibility = !mod.throughWalls();
		float[] screen = new float[2];
		float[] corners = new float[16];
		List<LabelLine> labelLines = new ArrayList<>();
		List<String> enchantNames = new ArrayList<>();
		List<String> enchantLines = new ArrayList<>();
		List<ItemTarget> targets = targetsForHud(level, player, camera.entity(), mod, cameraPos, partialTick);

		for (ItemTarget target : targets) {
			AABB box = target.box();

			if (!projector.isInFront(EspRenderer.boxCenterX(box), EspRenderer.boxCenterY(box),
					EspRenderer.boxCenterZ(box))) {
				continue;
			}

			if (checkVisibility && !EspRenderer.isVisible(level, cameraPos, box, target.entity())) {
				continue;
			}

			int color = target.color();

			if (drawBox) {
				EspRenderer.projectBox(projector, box, corners);
				EspRenderer.drawScreenBox(graphics, corners, color, mod.outlineThickness(), mod.boxOpacity());
			} else if (drawOutline) {
				EspRenderer.projectBox(projector, box, corners);
				EspRenderer.drawSilhouette(graphics, corners, color, mod.outlineThickness(), mod.boxOpacity(),
						guiWidth, guiHeight);
			} else if (drawTracer) {
				drawTracer(graphics, projector, screen, box, color, mod, guiWidth, guiHeight);
			}

			if (labels) {
				drawLabel(graphics, font, projector, screen, target, mod, guiWidth, guiHeight, labelLines,
						enchantNames, enchantLines);
			}
		}
	}

	/**
	 * The item list for the HUD pass. In 3D Box mode the world gizmo pass of
	 * the same frame has already collected the items, so its list is reused and
	 * the entities are read and tested only once per frame.
	 */
	private static List<ItemTarget> targetsForHud(ClientLevel level, LocalPlayer player, Entity cameraEntity,
			ItemEspMod mod, Vec3 cameraPos, float partialTick) {
		RenderFrame.entities(level);

		if (ItemEspMod.MODE_3D.equals(mod.mode()) && frameTargets != null && frameLevel == level
				&& frameStamp == RenderFrame.frameVersion()) {
			return frameTargets;
		}

		return collect(level, player, cameraEntity, mod, cameraPos, partialTick);
	}

	/**
	 * Collects the dropped items to draw: every ItemEntity once, with a
	 * non-empty stack, a match for the active Filter Mode, a non-removed and
	 * alive entity and a position inside the render distance. The shared
	 * RenderFrame entity snapshot keeps one target per entity, so a stack that
	 * passes both filter sets in Both mode never gets a second marker.
	 */
	private static List<ItemTarget> collect(ClientLevel level, LocalPlayer player, Entity cameraEntity, ItemEspMod mod,
			Vec3 cameraPos, float partialTick) {
		List<ItemTarget> targets = new ArrayList<>();
		double maxDistance = mod.renderDistance();
		double maxDistanceSq = maxDistance * maxDistance;

		for (Entity entity : RenderFrame.entities(level)) {
			if (!(entity instanceof ItemEntity itemEntity)) {
				continue;
			}

			if (!mod.isTarget(itemEntity, player, cameraEntity)) {
				continue;
			}

			Vec3 pos = itemEntity.getPosition(partialTick);
			double distanceSq = cameraPos.distanceToSqr(pos);

			if (distanceSq > maxDistanceSq) {
				continue;
			}

			ItemStack stack = itemEntity.getItem();
			AABB box = EspRenderer.entityBounds(itemEntity, pos);
			targets.add(new ItemTarget(itemEntity, stack, box, Math.sqrt(distanceSq), mod.colorFor(stack)));
		}

		return targets;
	}

	/**
	 * Tracer mode: a line from the bottom center of the screen to the projected
	 * center of the item bounding box, like the Entity ESP tracer.
	 */
	private static void drawTracer(GuiGraphics graphics, EspRenderer.Projector projector, float[] screen, AABB box,
			int color, ItemEspMod mod, int guiWidth, int guiHeight) {
		if (!projector.project(EspRenderer.boxCenterX(box), EspRenderer.boxCenterY(box),
				EspRenderer.boxCenterZ(box), screen)) {
			return;
		}

		float endX = EspRenderer.clamp(screen[0], -EDGE_LIMIT, guiWidth + EDGE_LIMIT);
		float endY = EspRenderer.clamp(screen[1], -EDGE_LIMIT, guiHeight + EDGE_LIMIT);
		int thickness = Math.max(1, (int) Math.round(mod.tracerThickness()));
		EspRenderer.drawLine(graphics, guiWidth * 0.5F, guiHeight, endX, endY, thickness, color);
	}

	/**
	 * Draws one label above the item bounding box: the item name with the
	 * stack count, the distance on its own line and the enchantment names on
	 * their own lines. The name line uses the item color; the distance and
	 * enchantment lines use soft light colors.
	 */
	private static void drawLabel(GuiGraphics graphics, Font font, EspRenderer.Projector projector, float[] screen,
			ItemTarget target, ItemEspMod mod, int guiWidth, int guiHeight, List<LabelLine> lines,
			List<String> enchantNames, List<String> enchantLines) {
		lines.clear();
		enchantNames.clear();
		enchantLines.clear();
		AABB box = target.box();
		double centerX = EspRenderer.boxCenterX(box);
		double centerZ = EspRenderer.boxCenterZ(box);
		boolean projected = projector.project(centerX, box.maxY + 0.1, centerZ, screen);

		if (!projected) {
			projected = projector.project(centerX, EspRenderer.boxCenterY(box), centerZ, screen);
		}

		if (!projected) {
			return;
		}

		float anchorX = screen[0];
		float anchorY = screen[1];

		if (anchorX < -80.0F || anchorX > guiWidth + 80.0F || anchorY < -100.0F || anchorY > guiHeight + 100.0F) {
			return;
		}

		ItemStack stack = target.stack();

		if (mod.showItemName()) {
			String name = stack.getHoverName().getString();

			if (name.isEmpty()) {
				name = ItemEspMod.itemId(stack);
			}

			if (mod.showStackCount()) {
				String count = " x" + stack.getCount();
				// Shorten the name first, so the stack count always stays in the label.
				lines.add(new LabelLine(shorten(name, MAX_NAME_LENGTH - count.length()) + count, target.color()));
			} else {
				lines.add(new LabelLine(shorten(name, MAX_NAME_LENGTH), target.color()));
			}
		} else if (mod.showStackCount()) {
			lines.add(new LabelLine("x" + stack.getCount(), target.color()));
		}

		if (mod.showDistance()) {
			lines.add(new LabelLine(EspRenderer.formatOneDecimal(target.distance()) + " m", DISTANCE_TEXT_COLOR));
		}

		if (mod.showEnchantments()) {
			wrapEnchantments(font, enchantmentNames(stack, enchantNames), enchantLines);

			for (String line : enchantLines) {
				lines.add(new LabelLine(line, ENCHANT_TEXT_COLOR));
			}
		}

		if (lines.isEmpty()) {
			return;
		}

		int lineHeight = font.lineHeight + 1;
		int contentWidth = 0;

		for (LabelLine line : lines) {
			contentWidth = Math.max(contentWidth, font.width(line.text()));
		}

		contentWidth += LABEL_PAD * 2;
		int contentHeight = lines.size() * lineHeight + 1;
		int left = (int) Math.round(anchorX - contentWidth / 2.0);
		int top = (int) Math.round(anchorY - 4.0 - contentHeight);
		left = Math.max(1, Math.min(Math.max(1, guiWidth - contentWidth - 1), left));
		top = Math.max(1, Math.min(Math.max(1, guiHeight - contentHeight - 1), top));
		int backgroundAlpha = (int) Math.round(mod.backgroundOpacity() * 255.0);

		if (backgroundAlpha > 0) {
			graphics.fill(left, top, left + contentWidth, top + contentHeight, backgroundAlpha << 24);
		}

		int textY = top + 1;
		int centerTextX = left + contentWidth / 2;

		for (LabelLine line : lines) {
			graphics.drawCenteredString(font, line.text(), centerTextX, textY, line.color());
			textY += lineHeight;
		}
	}

	/** One line of a label: the text and its color. */
	private record LabelLine(String text, int color) {
	}

	/**
	 * The enchantment names of the stack with their levels, for example
	 * {@code Sharpness V}. Enchanted books show their stored enchantments.
	 */
	private static List<String> enchantmentNames(ItemStack stack, List<String> names) {
		ItemEnchantments enchantments = stack.getEnchantments();

		if (enchantments.isEmpty()) {
			enchantments = stack.getOrDefault(DataComponents.STORED_ENCHANTMENTS, ItemEnchantments.EMPTY);
		}

		for (var entry : enchantments.entrySet()) {
			names.add(Enchantment.getFullname(entry.getKey(), entry.getIntValue()).getString());
		}

		return names;
	}

	/**
	 * Joins the enchantment names with commas and wraps them into lines of at
	 * most {@link #ENCHANT_LINE_WIDTH} pixels. After {@link #MAX_ENCHANTMENTS}
	 * entries the rest is counted in a short {@code +N} note.
	 */
	private static List<String> wrapEnchantments(Font font, List<String> names, List<String> lines) {
		if (names.isEmpty()) {
			return lines;
		}

		StringBuilder current = new StringBuilder();
		int shown = 0;

		for (String name : names) {
			if (shown >= MAX_ENCHANTMENTS) {
				break;
			}

			shown++;
			String candidate = current.length() == 0 ? name : current + ", " + name;

			if (current.length() > 0 && font.width(candidate) > ENCHANT_LINE_WIDTH) {
				lines.add(current.toString());
				current.setLength(0);
				current.append(name);
			} else {
				current.setLength(0);
				current.append(candidate);
			}
		}

		if (names.size() > MAX_ENCHANTMENTS) {
			current.append(" +").append(names.size() - MAX_ENCHANTMENTS);
		}

		if (current.length() > 0) {
			lines.add(current.toString());
		}

		return lines;
	}

	private static String shorten(String text, int maxLength) {
		if (text.length() <= maxLength) {
			return text;
		}

		return text.substring(0, maxLength) + "...";
	}
}
