package com.example.customclient.mixin;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Gives mod code access to Minecraft's right-click delay, used by FastPlace.
 */
@Mixin(Minecraft.class)
public interface MinecraftAccessor {
	@Accessor("rightClickDelay")
	int customclient$getRightClickDelay();

	@Accessor("rightClickDelay")
	void customclient$setRightClickDelay(int delay);
}
