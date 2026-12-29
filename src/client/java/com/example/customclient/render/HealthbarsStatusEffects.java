package com.example.customclient.render;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import com.example.customclient.mixin.LivingEntityAccessor;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;

/**
 * Resolves the active status effects shown by Healthbars and formats their
 * label tags.
 *
 * <p>The client holds active effect instances only for some entities. For all
 * other entities the game syncs only the visible effect particles, so this
 * helper matches each particle back to its effect by color or particle type.
 * Effect display names and beneficial flags are cached from the registry.
 * Instant Health and Saturation share a particle color; Saturation is shown
 * for that color because Instant Health is not a lasting effect. Effects with
 * particles turned off are not sent to other clients and cannot be shown.
 *
 * <p>Tags list harmful and neutral effects first, then beneficial effects,
 * with each group sorted by name.
 */
final class HealthbarsStatusEffects {
	private static volatile Lookup lookup;

	private HealthbarsStatusEffects() {
	}

	/** Bracketed status effect tags for the label, or an empty string. */
	static String text(LivingEntity living, boolean enabled) {
		if (!enabled) {
			return "";
		}

		List<EffectInfo> effects = activeEffects(living);
		effects.sort(Comparator.comparing(EffectInfo::beneficial)
				.thenComparing(EffectInfo::name, String.CASE_INSENSITIVE_ORDER));
		StringBuilder text = new StringBuilder();
		List<String> added = new ArrayList<>(effects.size());

		for (EffectInfo effect : effects) {
			if (effect.name().isEmpty() || added.contains(effect.name())) {
				continue;
			}

			added.add(effect.name());

			if (text.length() > 0) {
				text.append(' ');
			}

			text.append('[').append(effect.name()).append(']');
		}

		return text.toString();
	}

	private static List<EffectInfo> activeEffects(LivingEntity living) {
		List<EffectInfo> effects = new ArrayList<>();
		Lookup lookup = lookup();

		if (!living.getActiveEffects().isEmpty()) {
			for (MobEffectInstance instance : living.getActiveEffects()) {
				MobEffect effect = instance.getEffect().value();
				EffectInfo info = lookup.byEffect.get(effect);
				effects.add(info != null ? info : EffectInfo.of(effect));
			}

			return effects;
		}

		List<ParticleOptions> particles = living.getEntityData()
				.get(LivingEntityAccessor.customclient$getEffectParticles());

		for (ParticleOptions particle : particles) {
			EffectInfo info = lookup.find(particle);

			if (info != null) {
				effects.add(info);
			}
		}

		return effects;
	}

	private static Lookup lookup() {
		Lookup lookup = HealthbarsStatusEffects.lookup;

		if (lookup == null) {
			lookup = Lookup.build();
			HealthbarsStatusEffects.lookup = lookup;
		}

		return lookup;
	}

	private static int particleRgb(ColorParticleOption color) {
		int red = Math.round(color.getRed() * 255.0F);
		int green = Math.round(color.getGreen() * 255.0F);
		int blue = Math.round(color.getBlue() * 255.0F);
		return (red << 16) | (green << 8) | blue;
	}

	private record EffectInfo(MobEffect effect, String name, boolean beneficial) {
		private static EffectInfo of(MobEffect effect) {
			return new EffectInfo(effect, effect.getDisplayName().getString().trim(), effect.isBeneficial());
		}
	}

	/** Registry lookup from effect info and synced particles to effect info. */
	private static final class Lookup {
		private final Map<MobEffect, EffectInfo> byEffect;
		private final Map<Integer, EffectInfo> byColor;
		private final Map<ParticleType<?>, EffectInfo> byType;

		private Lookup(Map<MobEffect, EffectInfo> byEffect, Map<Integer, EffectInfo> byColor,
				Map<ParticleType<?>, EffectInfo> byType) {
			this.byEffect = byEffect;
			this.byColor = byColor;
			this.byType = byType;
		}

		private static Lookup build() {
			Map<MobEffect, EffectInfo> byEffect = new IdentityHashMap<>();
			Map<Integer, EffectInfo> byColor = new HashMap<>();
			Map<ParticleType<?>, EffectInfo> byType = new HashMap<>();
			BuiltInRegistries.MOB_EFFECT.listElements().forEach(holder -> {
				MobEffect effect = holder.value();
				EffectInfo info = EffectInfo.of(effect);
				byEffect.put(effect, info);
				MobEffectInstance probe = new MobEffectInstance(holder, 1, 0, false, true, true);
				ParticleOptions option = effect.createParticleOptions(probe);

				if (option instanceof ColorParticleOption color) {
					int rgb = particleRgb(color);
					EffectInfo current = byColor.get(rgb);

					if (current == null || info.effect() == MobEffects.SATURATION.value()) {
						byColor.put(rgb, info);
					}
				} else {
					byType.putIfAbsent(option.getType(), info);
				}
			});
			return new Lookup(byEffect, byColor, byType);
		}

		private EffectInfo find(ParticleOptions particle) {
			if (particle instanceof ColorParticleOption color) {
				return this.byColor.get(particleRgb(color));
			}

			return this.byType.get(particle.getType());
		}
	}
}
