package com.example.customclient.mixin;

import com.example.customclient.network.OutboundMoveEvents;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Lets {@link OutboundMoveEvents} see every client movement packet before the
 * packet reaches the connection. The original packet still goes out after the
 * listeners return.
 */
@Mixin(ClientCommonPacketListenerImpl.class)
public abstract class ClientCommonPacketListenerImplMixin {
	@Inject(method = "send(Lnet/minecraft/network/protocol/Packet;)V", at = @At("HEAD"))
	private void customclient$onSend(Packet<?> packet, CallbackInfo info) {
		if (packet instanceof ServerboundMovePlayerPacket move) {
			OutboundMoveEvents.fire(move);
		}
	}
}
