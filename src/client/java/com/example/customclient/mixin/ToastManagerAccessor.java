package com.example.customclient.mixin;

import java.util.BitSet;

import net.minecraft.client.gui.components.toasts.ToastManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Gives the Mod HUD read access to the occupied toast slots, so its top-corner
 * panels can move below active toasts and do not cover notifications.
 */
@Mixin(ToastManager.class)
public interface ToastManagerAccessor {
	@Accessor("occupiedSlots")
	BitSet customclient$getOccupiedSlots();
}
