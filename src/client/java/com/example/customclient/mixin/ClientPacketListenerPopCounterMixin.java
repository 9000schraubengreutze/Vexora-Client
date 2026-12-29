package com.example.customclient.mixin;

import com.example.customclient.mod.builtin.PopCounterMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Lets {@link PopCounterMod} see entity status events after the vanilla
 * handler has run. The injection is at the tail of the main-thread handler,
 * so the client level and player list are safe to read. Totem pops use event
 * 35 and player death animations use event 3.
 */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerPopCounterMixin {
	@Inject(method = "handleEntityEvent", at = @At("TAIL"))
	private void customclient$onEntityEvent(ClientboundEntityEventPacket packet, CallbackInfo info) {
		PopCounterMod.handleEntityEvent(Minecraft.getInstance(), packet);
	}
}
