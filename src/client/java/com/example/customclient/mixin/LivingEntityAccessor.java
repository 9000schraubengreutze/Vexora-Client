package com.example.customclient.mixin;

import java.util.List;

import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Gives Healthbars read access to the synced list of visible effect particles
 * on a living entity. Other entities do not send active effect instances to
 * the client, only these particles.
 */
@Mixin(LivingEntity.class)
public interface LivingEntityAccessor {
	@Accessor("DATA_EFFECT_PARTICLES")
	static EntityDataAccessor<List<ParticleOptions>> customclient$getEffectParticles() {
		throw new AssertionError();
	}
}
