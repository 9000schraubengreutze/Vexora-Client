package com.example.customclient.mixin;

import com.example.customclient.mod.builtin.NametagsMod;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hides the vanilla name tag of living entities and custom-named non-living
 * entities while Nametags is enabled.
 *
 * <p>The game prepares the name tag of an entity in
 * {@code EntityRenderer.extractRenderState} (the {@code nameTag} field of the
 * render state). This inject runs after that method and clears the field when
 * {@link NametagsMod#handlesVanillaName(Entity)} is true, so the game does not
 * submit the vanilla name tag. Living entities that pass the Nametags Entity
 * Filters, are not hidden by Friend Handling or, at full health, Hide Full
 * Health Labels, and are selected by Target Mode get the custom label instead;
 * filtered-out, hidden and unselected living entities get no overhead name. Player renderers also submit the scoreboard score below the
 * name; see {@code AvatarRendererNametagsMixin}. Other entities (for example
 * unnamed item frames) are not touched, and with Nametags off this hook changes
 * nothing.
 */
@Mixin(EntityRenderer.class)
public abstract class EntityRendererNametagsMixin {
	@Inject(method = "extractRenderState", at = @At("TAIL"))
	private void customclient$hideVanillaNameTag(Entity entity, EntityRenderState renderState, float partialTick,
			CallbackInfo info) {
		if (renderState.nameTag != null && NametagsMod.handlesVanillaName(entity)) {
			renderState.nameTag = null;
			renderState.nameTagAttachment = null;
		}
	}
}
