package com.example.customclient.mixin;

import com.example.customclient.render.WallhackRenderer;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Wallhack hook for the vanilla entity extraction. Before the level renderer
 * extracts an entity, it checks that the chunk section of the entity is
 * compiled and visible in the chunk visibility graph. A Wallhack glow target
 * behind a wall can sit in a section the graph skips; for that entity the
 * check passes through {@link WallhackRenderer#forceExtract(Entity)}, so the
 * entity gets a render state, appears glowing and its outline is drawn in the
 * vanilla entity outline pass through walls.
 *
 * <p>The redirect only changes the section visibility check inside
 * {@code extractVisibleEntities}; the frustum and render distance checks of
 * the game stay in place. With Wallhack off,
 * {@code forceExtract} is always false and the vanilla check decides.
 */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererWallhackMixin {
	@Redirect(
			method = "extractVisibleEntities",
			at = @At(
					value = "INVOKE",
					target = "Lnet/minecraft/client/renderer/LevelRenderer;isSectionCompiledAndVisible(Lnet/minecraft/core/BlockPos;)Z"))
	private boolean customclient$wallhackVisibleSection(LevelRenderer renderer, BlockPos pos,
			@Local Entity entity) {
		return renderer.isSectionCompiledAndVisible(pos) || WallhackRenderer.forceExtract(entity);
	}
}
