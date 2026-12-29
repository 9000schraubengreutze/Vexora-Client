package com.example.customclient.render;

import com.example.customclient.mod.builtin.HitboxesMod;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.gizmos.GizmoProperties;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Draws the Hitboxes module outlines as world-space gizmos. The boxes use the
 * expanded bounding box from the entity, moved to its interpolated position
 * for the frame, and follow the same target rules as the hitbox expansion.
 */
public final class HitboxesRenderer {
	private HitboxesRenderer() {
	}

	public static void emitWorldGizmos(LevelRenderer renderer, Camera camera, float partialTick) {
		HitboxesMod mod = HitboxesMod.active();

		if (mod == null || !mod.showBoxes()) {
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
			double maxDistanceSq = mod.renderDistance() * mod.renderDistance();

			for (Entity entity : RenderFrame.entities(level)) {
				if (!mod.isTarget(entity)) {
					continue;
				}

				Vec3 pos = entity.getPosition(partialTick);

				if (cameraPos.distanceToSqr(pos) > maxDistanceSq) {
					continue;
				}

				Vec3 offset = pos.subtract(entity.position());
				AABB box = entity.getBoundingBox().move(offset);
				GizmoProperties properties = Gizmos.cuboid(box, GizmoStyle.stroke(mod.colorFor(entity), 1.0F));

				if (mod.throughWalls()) {
					properties.setAlwaysOnTop();
				}
			}
		}
	}
}
