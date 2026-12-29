package com.example.customclient.mixin;

import com.example.customclient.render.EspRenderer;
import com.example.customclient.render.ItemEspRenderer;
import com.example.customclient.render.WallhackRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Lets the Glow modes light up the selected entities. The game asks
 * {@code Minecraft.shouldEntityAppearGlowing} for every entity it renders;
 * {@link EspRenderer#forceGlow} answers true for Entity ESP targets in Glow
 * mode, {@link ItemEspRenderer#forceGlow} answers true for ItemESP targets
 * (the merged dropped-item overlay) in Glow mode and
 * {@link WallhackRenderer#forceGlow} answers true for Wallhack targets in
 * Entity Overlay and Custom mode with Through Walls ON. The existing glow
 * modules win when they also glow the same entity.
 */
@Mixin(Minecraft.class)
public abstract class MinecraftGlowMixin {
	@Inject(method = "shouldEntityAppearGlowing", at = @At("HEAD"), cancellable = true)
	private void customclient$espGlow(Entity entity, CallbackInfoReturnable<Boolean> info) {
		if (EspRenderer.forceGlow(entity) || ItemEspRenderer.forceGlow(entity)
				|| WallhackRenderer.forceGlow(entity)) {
			info.setReturnValue(true);
		}
	}
}
