package com.example.customclient.mixin;

import com.example.customclient.mod.builtin.AutoPotMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Lets {@link AutoPotMod} see the local player's Totem of Undying pop (entity
 * status event 35) after the vanilla handler has run, so an active eating
 * cycle can stop cleanly.
 */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerAutoPotMixin {
	@Inject(method = "handleEntityEvent", at = @At("TAIL"))
	private void customclient$onEntityEvent(ClientboundEntityEventPacket packet, CallbackInfo info) {
		AutoPotMod.handleEntityEvent(Minecraft.getInstance(), packet);
	}
}
