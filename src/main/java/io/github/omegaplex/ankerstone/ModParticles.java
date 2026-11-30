package io.github.omegaplex.ankerstone;

import net.fabricmc.fabric.api.particle.v1.FabricParticleTypes;
import net.minecraft.core.Registry;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;

public final class ModParticles {
    public static final SimpleParticleType BREACH_OUTWARD = register("breach_outward", false);
    public static final SimpleParticleType BREACH_INWARD = register("breach_inward", false);
    public static final SimpleParticleType BREACH_EXPAND = register("breach_expand", true);
    public static final SimpleParticleType BREACH_COLLAPSE = register("breach_collapse", true);

    private ModParticles() { }

    private static SimpleParticleType register(String name, boolean overrideLimiter) {
        return Registry.register(BuiltInRegistries.PARTICLE_TYPE,
                Identifier.fromNamespaceAndPath(Ankerstone.MOD_ID, name),
                FabricParticleTypes.simple(overrideLimiter));
    }

    public static void initialize() { }
}
