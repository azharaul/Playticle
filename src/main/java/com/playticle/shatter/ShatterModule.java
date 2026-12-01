package com.playticle.shatter;

import com.playticle.PlayticleMod;
import com.playticle.shatter.net.ShatterNetworking;
import net.fabricmc.fabric.api.particle.v1.FabricParticleTypes;
import net.minecraft.core.Registry;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;

/**
 * Self-contained module entry point for the Fall &amp; Break (Skin-Colored Shatter) feature.
 */
public final class ShatterModule {
	public static final SimpleParticleType SHATTER_FRAGMENT_PARTICLE = FabricParticleTypes.simple(true);
	public static final SimpleParticleType WIND_AURA_PARTICLE = FabricParticleTypes.simple(true);
	private static boolean initialized = false;

	private ShatterModule() {}

	public static void init() {
		if (initialized) {
			return;
		}
		initialized = true;
		Registry.register(BuiltInRegistries.PARTICLE_TYPE, PlayticleMod.id("shatter_fragment"), SHATTER_FRAGMENT_PARTICLE);
		Registry.register(BuiltInRegistries.PARTICLE_TYPE, PlayticleMod.id("wind_aura"), WIND_AURA_PARTICLE);
		ShatterNetworking.registerPayloads();
		ShatterServerTracker.registerEvents();
	}
}
