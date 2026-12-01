package io.github.omegaplex.ankerstone.mixin;

import java.util.List;

import io.github.omegaplex.ankerstone.AnkerstoneBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ServerExplosion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerExplosion.class)
abstract class ContainmentExplosionMixin {
    @Inject(method = "interactWithBlocks", at = @At("HEAD"))
    private void ankerstone$primeAffectedBlocks(
            List<BlockPos> positions, CallbackInfo callback) {
        var explosion = (ServerExplosion) (Object) this;
        AnkerstoneBlock.primeExplosionHits(
                explosion.level(), positions, explosion);
    }
}
