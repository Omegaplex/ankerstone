package io.github.omegaplex.ankerstone;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.sounds.BlockSoundSet;
import net.minecraft.world.level.block.sounds.BlockSoundSets;
import net.minecraft.world.level.block.state.BlockState;

public final class Footsteps {
    private Footsteps() {
    }

    public static boolean playCustomStep(Entity entity, BlockState state,
            BlockSoundSet sounds, float volumeScale, float pitchScale) {

        var registry = entity.level().registryAccess()
                .lookupOrThrow(Registries.BLOCK_SOUND_SET);

        float volume = sounds.volume() * volumeScale;
        float pitch = sounds.pitch() * pitchScale;

        if (state.is(ModBlocks.ANKERSTONE)
                && sounds == registry.getValueOrThrow(BlockSoundSets.STONE)) {
            var base = registry.getValueOrThrow(BlockSoundSets.POLISHED_DEEPSLATE);

            if (ClientSettings.preferences().ankerstoneSounds()) {
                base.stepSound().ifPresent(sound ->
                        entity.playSound(sound, volume * 0.65F, pitch * 0.80F));
                registry.getValueOrThrow(BlockSoundSets.IRON).stepSound()
                        .ifPresent(sound ->
                                entity.playSound(sound, volume * 0.35F, pitch * 0.80F));
            } else {
                base.stepSound().ifPresent(sound ->
                        entity.playSound(sound, volume, pitch));
            }
            return true;
        }

        if (!ClientSettings.preferences().stillstoneSounds()
                || sounds != registry.getValueOrThrow(BlockSoundSets.DEEPSLATE)) {
            return false;
        }

        if (state.is(ModBlocks.STILLSTONE)
                || state.is(ModBlocks.STILLSTONE_SLAB)
                || state.is(ModBlocks.STILLSTONE_STAIRS)
                || state.is(ModBlocks.STILLSTONE_WALL)) {
            sounds.stepSound().ifPresent(sound ->
                    entity.playSound(sound, volume * 0.25F, pitch * 0.60F));
            return true;
        }

        if (state.is(ModBlocks.REINFORCED_STILLSTONE)
                || state.is(ModBlocks.REINFORCED_STILLSTONE_SLAB)
                || state.is(ModBlocks.REINFORCED_STILLSTONE_STAIRS)
                || state.is(ModBlocks.REINFORCED_STILLSTONE_WALL)) {
            sounds.stepSound().ifPresent(sound ->
                    entity.playSound(sound, volume * 0.50F, pitch * 0.80F));
            return true;
        }

        return false;
    }
}