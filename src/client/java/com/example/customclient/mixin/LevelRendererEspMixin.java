package com.example.customclient.mixin;

import com.example.customclient.render.ChestEspRenderer;
import com.example.customclient.render.EspRenderer;
import com.example.customclient.render.HitboxesRenderer;
import com.example.customclient.render.ItemEspRenderer;
import com.example.customclient.render.PearlTrajectoryRenderer;
import com.example.customclient.render.RenderFrame;
import com.example.customclient.render.WallhackRenderer;
import com.example.customclient.render.XRayRenderer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hook for the world-space ESP, ChestESP and ItemESP geometry.
 *
 * <p>Fabric API for 1.21.11 has no world render event, so this mixin uses the
 * vanilla gizmo pipeline: at the start of {@code LevelRenderer.renderLevel},
 * {@link EspRenderer#emitWorldGizmos} adds the ESP 3D Box and Corner Box
 * lines and boxes, {@link ChestEspRenderer#emitWorldGizmos} adds the
 * ChestESP Glow boxes, {@link ItemEspRenderer#emitWorldGizmos} adds the
 * ItemESP 3D Box boxes, {@link XRayRenderer#emitWorldGizmos} adds the XRay
 * highlight and outline boxes, {@link WallhackRenderer#emitWorldGizmos} adds
 * the Wallhack entity, container and block boxes, and
 * {@link PearlTrajectoryRenderer#emitWorldGizmos} adds the predicted
 * projectile paths and landing boxes to the per-frame gizmo collector of the
 * level renderer.
 * The game draws them in its own passes, either depth tested in the main pass
 * or with the depth buffer cleared in the late debug pass for always-on-top
 * gizmos. The mod changes no OpenGL state itself.
 *
 * <p>At the head of the same method it starts the shared {@link RenderFrame}
 * cache, so the world gizmo pass, the glow hooks and the HUD pass of this frame
 * use one entity list and one set of clear-view results.
 */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererEspMixin {
	@Inject(method = "renderLevel", at = @At("HEAD"))
	private void customclient$espGizmos(GraphicsResourceAllocator allocator, DeltaTracker deltaTracker, boolean bl,
			Camera camera, Matrix4f matrix4f, Matrix4f matrix4f2, Matrix4f matrix4f3, GpuBufferSlice gpuBufferSlice,
			Vector4f vector4f, boolean bl2, CallbackInfo info) {
		float partialTick = deltaTracker.getGameTimeDeltaPartialTick(false);
		RenderFrame.beginFrame(Minecraft.getInstance().level);
		EspRenderer.emitWorldGizmos((LevelRenderer) (Object) this, camera, partialTick);
		HitboxesRenderer.emitWorldGizmos((LevelRenderer) (Object) this, camera, partialTick);
		ChestEspRenderer.emitWorldGizmos((LevelRenderer) (Object) this, camera, partialTick);
		ItemEspRenderer.emitWorldGizmos((LevelRenderer) (Object) this, camera, partialTick);
		XRayRenderer.emitWorldGizmos((LevelRenderer) (Object) this, camera, partialTick);
		WallhackRenderer.emitWorldGizmos((LevelRenderer) (Object) this, camera, partialTick);
		PearlTrajectoryRenderer.emitWorldGizmos((LevelRenderer) (Object) this, camera, partialTick);
	}
}
