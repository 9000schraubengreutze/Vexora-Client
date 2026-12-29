package com.example.customclient.mixin;

import com.example.customclient.mod.builtin.FlyMod;
import com.example.customclient.mod.builtin.JesusMod;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Lets Fly's velocity modes move the local player, and lets Jesus end a fall on a liquid surface.
 *
 * <p>{@code Player.travel} is where Minecraft turns input and velocity into
 * movement for a player. While Fly is on in a mode that uses the velocity
 * controller (Motion, Creative), {@link FlyMod#applyTravel} sets the flight
 * velocity and moves the player, and the vanilla travel for that tick is
 * skipped. Before that, {@link JesusMod#beforeTravel} cuts the downward speed of
 * a fall that would end below the water or lava surface Jesus is holding, so
 * the feet land exactly on the surface. In every other case, and whenever Fly
 * and Jesus are off, vanilla travel runs unchanged, so gravity and normal
 * movement come back at once.
 */
@Mixin(Player.class)
public abstract class PlayerTravelMixin {
	@Inject(method = "travel(Lnet/minecraft/world/phys/Vec3;)V", at = @At("HEAD"), cancellable = true)
	private void customclient$flyTravel(Vec3 travelVector, CallbackInfo info) {
		if ((Object) this instanceof LocalPlayer player) {
			JesusMod.beforeTravel(player);

			if (FlyMod.applyTravel(player)) {
				info.cancel();
			}
		}
	}
}
