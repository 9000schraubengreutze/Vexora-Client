package com.example.customclient.mixin;

import com.example.customclient.combat.VelocityEvents;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Tells {@link VelocityEvents} about incoming velocity changes on the local
 * player. It only observes: the velocity stays exactly as Minecraft sets it.
 *
 * <p>{@code lerpMotion} is what the client calls for a server motion update
 * ({@code ClientboundSetEntityMotionPacket}), the packet Minecraft sends for
 * knockback. {@code addDeltaMovement} is how the explosion packet adds
 * explosion knockback to the local player.
 */
@Mixin(Entity.class)
public abstract class EntityVelocityMixin {
	@Inject(method = "lerpMotion(Lnet/minecraft/world/phys/Vec3;)V", at = @At("HEAD"))
	private void customclient$onLerpMotion(Vec3 motion, CallbackInfo info) {
		if ((Object) this instanceof LocalPlayer player && motion != null) {
			VelocityEvents.fire(player, player.getDeltaMovement(), motion, false);
		}
	}

	@Inject(method = "addDeltaMovement(Lnet/minecraft/world/phys/Vec3;)V", at = @At("HEAD"))
	private void customclient$onAddDeltaMovement(Vec3 push, CallbackInfo info) {
		if ((Object) this instanceof LocalPlayer player && push != null) {
			Vec3 before = player.getDeltaMovement();
			VelocityEvents.fire(player, before, before.add(push), true);
		}
	}
}
