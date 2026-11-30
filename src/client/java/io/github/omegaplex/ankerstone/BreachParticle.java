package io.github.omegaplex.ankerstone;

import net.fabricmc.fabric.api.client.particle.v1.ParticleProviderRegistry;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.PortalParticle;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.SimpleParticleType;

/** Vanilla portal appearance with a bounded, center-relative flight path. */
public final class BreachParticle extends PortalParticle {
    private final double centerX, centerY, centerZ;
    private final double offsetX, offsetY, offsetZ;
    private final boolean inward;

    private BreachParticle(ClientLevel level, double x, double y, double z,
            double dx, double dy, double dz, TextureAtlasSprite sprite,
            boolean inward) {
        super(level, x, y, z, dx, dy, dz, sprite);
        centerX = x;
        centerY = y;
        centerZ = z;
        offsetX = dx;
        offsetY = dy;
        offsetZ = dz;
        this.inward = inward;
        lifetime = inward ? PrimedAnkerstoneBlockEntity.COLLAPSE_TICKS
                : PrimedAnkerstoneBlockEntity.EXPANSION_TICKS
                        + PrimedAnkerstoneBlockEntity.HOLD_TICKS;
        quadSize *= 2;
        hasPhysics = false;
        if (inward) {
            setPos(x + dx, y + dy, z + dz);
        }
        xo = this.x;
        yo = this.y;
        zo = this.z;
    }

    @Override
    public void tick() {
        xo = x;
        yo = y;
        zo = z;
        if (++age > lifetime || (!inward && age == lifetime)) {
            remove();
            return;
        }
        double progress = inward ? age / (double) lifetime
                : Math.min(1, age / (double) PrimedAnkerstoneBlockEntity.EXPANSION_TICKS);
        double radius = inward ? 1 - progress * progress : Math.sqrt(progress);
        setPos(centerX + offsetX * radius,
                centerY + offsetY * radius, centerZ + offsetZ * radius);
    }

    @Override
    public float getQuadSize(float partialTick) {
        // Keep the expanding shell bright and full-sized through the hold.
        if (!inward) {
            return quadSize;
        }
        float progress = Math.clamp((age + partialTick) / lifetime, 0, 1);
        return quadSize * (1 - 0.5F * progress * progress);
    }

    @Override
    public int getLightCoords(float partialTick) {
        return 0xF000F0;
    }

    private static void registerShell(SimpleParticleType cue, SimpleParticleType particle) {
        // Limit each visible particle, not the one-shot cue for the whole shell.
        ParticleProviderRegistry.getInstance().register(cue, (type, level, x, y, z, dx, dy, dz, random) -> {
            int count = 256;
            double phase = (BlockPos.containing(x, y, z).asLong() & 1023) * (Math.PI * 2 / 1024);
            double step = Math.PI * (3 - Math.sqrt(5));
            double radius = 2.25;
            for (int i = 0; i < count; i++) {
                double height = 1 - 2 * (i + 0.5) / count;
                double ring = Math.sqrt(1 - height * height);
                double angle = phase + i * step;
                level.addParticle(particle, x, y, z,
                        (float) (Math.cos(angle) * ring * radius), (float) (height * radius),
                        (float) (Math.sin(angle) * ring * radius));
            }
            return null;
        });
    }

    public static void initialize() {
        registerShell(ModParticles.BREACH_EXPAND, ModParticles.BREACH_OUTWARD);
        registerShell(ModParticles.BREACH_COLLAPSE, ModParticles.BREACH_INWARD);
        ParticleProviderRegistry.getInstance().register(ModParticles.BREACH_OUTWARD,
                sprites -> (type, level, x, y, z, dx, dy, dz, random) ->
                        new BreachParticle(level, x, y, z, dx, dy, dz,
                                sprites.get(random), false));
        ParticleProviderRegistry.getInstance().register(ModParticles.BREACH_INWARD,
                sprites -> (type, level, x, y, z, dx, dy, dz, random) ->
                        new BreachParticle(level, x, y, z, dx, dy, dz,
                                sprites.get(random), true));
    }
}
