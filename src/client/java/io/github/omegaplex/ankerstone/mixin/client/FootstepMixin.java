package io.github.omegaplex.ankerstone.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.omegaplex.ankerstone.Footsteps;
import java.util.Optional;
import java.util.function.Consumer;
import net.minecraft.core.Holder;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.sounds.BlockSoundSet;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Entity.class)
abstract class FootstepMixin {

    @WrapOperation(
            method = {"playStepSound", "playCombinationStepSounds"},
            at = @At(value = "INVOKE",
                    target = "Ljava/util/Optional;ifPresent(Ljava/util/function/Consumer;)V"),
            require = 2)
    private void ankerstone$playStep(
            Optional<Holder<SoundEvent>> step,
            Consumer<Holder<SoundEvent>> consumer,
            Operation<Void> original,
            @Local(argsOnly = true, ordinal = 0) BlockState state,
            @Local BlockSoundSet sounds) {

        if (!Footsteps.playCustomStep(
                (Entity) (Object) this, state, sounds, 0.15F, 1.0F)) {
            original.call(step, consumer);
        }
    }

    @WrapOperation(
            method = "playMuffledStepSound",
            at = @At(value = "INVOKE",
                    target = "Ljava/util/Optional;ifPresent(Ljava/util/function/Consumer;)V"),
            require = 1)
    private void ankerstone$playMuffledStep(
            Optional<Holder<SoundEvent>> step,
            Consumer<Holder<SoundEvent>> consumer,
            Operation<Void> original,
            @Local(argsOnly = true, ordinal = 0) BlockState state,
            @Local BlockSoundSet sounds) {

        if (!Footsteps.playCustomStep(
                (Entity) (Object) this, state, sounds, 0.05F, 0.80F)) {
            original.call(step, consumer);
        }
    }
}