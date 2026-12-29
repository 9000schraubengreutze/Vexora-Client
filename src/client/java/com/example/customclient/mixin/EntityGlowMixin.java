package com.example.customclient.mixin;

import com.example.customclient.render.EspRenderer;
import com.example.customclient.render.ItemEspRenderer;
import com.example.customclient.render.WallhackRenderer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Gives the Glow modes their glow color. The game reads
 * {@code Entity.getTeamColor} as the color of the entity outline;
 * {@link EspRenderer#glowColor} returns the Entity ESP color of ESP glow
 * targets and {@link ItemEspRenderer#glowColor} returns the ItemESP color of
 * the merged dropped-item overlay. Entity ESP goes first and ItemESP second,
 * so they keep their color when several modules glow the same item;
 * {@link WallhackRenderer#glowColor} answers last, for Wallhack targets.
 * Everything else keeps its vanilla glow color.
 */
@Mixin(Entity.class)
public abstract class EntityGlowMixin {
	@Inject(method = "getTeamColor", at = @At("HEAD"), cancellable = true)
	private void customclient$espGlowColor(CallbackInfoReturnable<Integer> info) {
		int color = EspRenderer.glowColor((Entity) (Object) this);

		if (color == EspRenderer.NO_GLOW) {
			color = ItemEspRenderer.glowColor((Entity) (Object) this);
		}

		if (color == EspRenderer.NO_GLOW) {
			color = WallhackRenderer.glowColor((Entity) (Object) this);
		}

		if (color != EspRenderer.NO_GLOW) {
			info.setReturnValue(color);
		}
	}
}
