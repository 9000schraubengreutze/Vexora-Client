package com.example.customclient.mixin;

import com.example.customclient.mod.builtin.HitboxesMod;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Gives Hitboxes its client-side box expansion through
 * {@code Entity.getBoundingBox}. Other entities return their vanilla box.
 */
@Mixin(Entity.class)
public abstract class EntityHitboxMixin {
	@Inject(method = "getBoundingBox", at = @At("RETURN"), cancellable = true)
	private void customclient$expandHitbox(CallbackInfoReturnable<AABB> info) {
		AABB expanded = HitboxesMod.expandBox((Entity) (Object) this, info.getReturnValue());

		if (expanded != null) {
			info.setReturnValue(expanded);
		}
	}
}
