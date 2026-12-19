package io.github.omegaplex.ankerstone;

import java.io.IOException;
import java.nio.file.Path;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderers;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.core.WritableRegistry;
import io.github.omegaplex.ankerstone.render.arc.PrimedArcRenderer;

public class ClientSettings implements ClientModInitializer {
    private static final Path FILE = FabricLoader.getInstance()
            .getConfigDir().resolve("ankerstone-client.properties");

    private static ClientPreferences preferences = ClientPreferences.DEFAULTS;

    @Override
    public void onInitializeClient() {
        try {
            preferences = ClientPreferences.load(FILE);
        } catch (IOException | IllegalArgumentException failure) {
            Ankerstone.LOGGER.warn(
                    "Could not load Ankerstone client preferences; using defaults", failure);
        }
        applyParticles();
        BreachParticle.initialize();
  BlockEntityRenderers.register(
        (WritableRegistry<BlockEntityRendererProvider<?, ?>>)
                BuiltInClientRegistries.BLOCK_ENTITY_RENDERER,
        ModBlockEntities.PRIMED_ANKERSTONE,
        context -> new PrimedArcRenderer(context.blockModelResolver()));
    }

    static ClientPreferences preferences() {
        return preferences;
    }

    static void save(ClientPreferences updated) throws IOException {
        updated.save(FILE);
        preferences = updated;
        applyParticles();
    }

    private static void applyParticles() {
        AnkerstoneBlock.setParticleCounts(
                preferences.singleParticles(), preferences.wideParticles());

    }

    public static boolean ankerstoneSoundsEnabled() {
        return preferences.ankerstoneSounds();
    }
}
