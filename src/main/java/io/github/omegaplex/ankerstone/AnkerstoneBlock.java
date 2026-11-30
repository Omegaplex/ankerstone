package io.github.omegaplex.ankerstone;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.redstone.Orientation;
import net.minecraft.world.level.Explosion;
import java.util.LinkedHashMap;
import java.util.List;

public class AnkerstoneBlock extends Block {
    public static final EnumProperty<AnkerstoneMode> MODE = EnumProperty.create("mode", AnkerstoneMode.class);

    public AnkerstoneBlock(Properties settings) {
        super(settings);
        this.registerDefaultState(this.defaultBlockState().setValue(MODE, AnkerstoneMode.OFF));
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state,
            LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);

        if (level instanceof ServerLevel serverLevel
                && placer instanceof ServerPlayer player) {
            AttributionData.get(serverLevel).setPlacer(
                    GlobalPos.of(serverLevel.dimension(), pos),
                    player.getUUID());

            BlockState placedState = serverLevel.getBlockState(pos);
            if (placedState.is(this)
                    && placedState.getValue(MODE) != AnkerstoneMode.OFF) {
                ModAdvancements.onActivated(serverLevel, pos);
            }
        }
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos,
            BlockState oldState, boolean movedByPiston) {
        updateMode(level, pos, state);
    }

    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block neighborBlock,
            Orientation orientation, boolean movedByPiston) {
        updateMode(level, pos, state);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(MODE);
    }

    private static void updateMode(Level level, BlockPos pos, BlockState state) {
        if (!(level instanceof ServerLevel serverLevel)) {
            return;
        }

        AnkerstoneMode mode = modeFromSignal(level.getBestNeighborSignal(pos));
        AnkerstoneMode oldMode = OwnerData.get(serverLevel).getOwnerMode(pos);
        if (oldMode == null) {
            oldMode = AnkerstoneMode.OFF;
        }

        if (oldMode == AnkerstoneMode.OFF
                && mode != AnkerstoneMode.OFF
                && !ChunkTickets.hasActivationCapacity(serverLevel.getServer())) {
            mode = AnkerstoneMode.OFF;
        }

        if (oldMode != mode) {
            if (oldMode != AnkerstoneMode.OFF) {
                setChunkLoading(level, pos, oldMode, false);
            }
            if (mode != AnkerstoneMode.OFF) {
                setChunkLoading(level, pos, mode, true);
            }
        }

        if (state.getValue(MODE) != mode) {
            level.setBlock(pos, state.setValue(MODE, mode),
                    Block.UPDATE_CLIENTS | Block.UPDATE_SKIP_ON_PLACE);
            level.updateNeighbourForOutputSignal(pos, state.getBlock());
        }

        var sound = ModSounds.forTransition(oldMode, mode);
        if (sound != null) {
            serverLevel.playSound(null, pos, sound, SoundSource.BLOCKS, 1.0F, 1.0F);
        }

        if (oldMode == AnkerstoneMode.OFF && mode != AnkerstoneMode.OFF) {
            ModAdvancements.onActivated(serverLevel, pos);
        }
    }

    static void reconcileRestoredOwner(ServerLevel level, BlockPos pos,
            BlockState state, AnkerstoneMode savedMode) {
        AnkerstoneMode actualMode = modeFromSignal(level.getBestNeighborSignal(pos));

        if (savedMode != actualMode) {
            ChunkTickets.remove(level, pos, savedMode);

            if (actualMode != AnkerstoneMode.OFF) {
                ChunkTickets.add(level, pos, actualMode);
            }
        }

        if (state.getValue(MODE) != actualMode) {
            level.setBlock(pos, state.setValue(MODE, actualMode),
                    Block.UPDATE_CLIENTS | Block.UPDATE_SKIP_ON_PLACE);
            level.updateNeighbourForOutputSignal(pos, state.getBlock());
        }
    }

    private static AnkerstoneMode modeFromSignal(int signalStrength) {
        if (signalStrength == 0) {
            return AnkerstoneMode.OFF;
        }

        if (signalStrength == 15) {
            return AnkerstoneMode.WIDE;
        }

        return AnkerstoneMode.SINGLE;
    }

    private static void setChunkLoading(Level level, BlockPos pos, AnkerstoneMode mode, boolean loaded) {
        if (!(level instanceof ServerLevel serverLevel)) {
            return;
        }

        if (loaded) {
            ChunkTickets.add(serverLevel, pos, mode);
        } else {
            ChunkTickets.remove(serverLevel, pos, mode);
        }
    }

    @Override
    protected void affectNeighborsAfterRemoval(BlockState state, ServerLevel level,
            BlockPos pos, boolean movedByPiston) {
        AnkerstoneMode mode = state.getValue(MODE);

        if (mode != AnkerstoneMode.OFF) {
            setChunkLoading(level, pos, mode, false);
        }

        if (!movedByPiston) {
            AttributionData.get(level).removePlacer(
                    GlobalPos.of(level.dimension(), pos));
        }

        super.affectNeighborsAfterRemoval(state, level, pos, movedByPiston);
    }

    @Override
    protected boolean hasAnalogOutputSignal(BlockState state) {
        return true;
    }

    @Override
    protected int getAnalogOutputSignal(BlockState state, Level level,
            BlockPos pos, Direction direction) {
        return switch (state.getValue(MODE)) {
            case OFF -> 0;
            case SINGLE -> 7;
            case WIDE -> 15;
        };
    }

    public static int lightLevel(BlockState state) {
        AnkerstoneMode mode = state.getValue(MODE);

        if (mode == AnkerstoneMode.WIDE) {
            return 7;
        }

        if (mode == AnkerstoneMode.SINGLE) {
            return 3;
        }

        return 0;
    }

    private static int singleParticles = 1;
    private static int wideParticles = 4;

    static void setParticleCounts(int single, int wide) {
        singleParticles = single;
        wideParticles = wide;
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        AnkerstoneMode mode = state.getValue(MODE);

        if (mode == AnkerstoneMode.OFF) {
            return;
        }

        int particleCount = mode == AnkerstoneMode.WIDE
                ? wideParticles
                : singleParticles;

        for (int i = 0; i < particleCount; i++) {
            int side = random.nextInt(6);

            double x = pos.getX() + 0.5;
            double y = pos.getY() + 0.5;
            double z = pos.getZ() + 0.5;
            double xSpeed = 0.0;
            double ySpeed = 0.0;
            double zSpeed = 0.0;

            if (side == 0) {
                x = pos.getX() - 0.05;
                xSpeed = 0.02;
            } else if (side == 1) {
                x = pos.getX() + 1.05;
                xSpeed = -0.02;
            } else if (side == 2) {
                y = pos.getY() - 0.05;
                ySpeed = 0.02;
            } else if (side == 3) {
                y = pos.getY() + 1.05;
                ySpeed = -0.02;
            } else if (side == 4) {
                z = pos.getZ() - 0.05;
                zSpeed = 0.02;
            } else {
                z = pos.getZ() + 1.05;
                zSpeed = -0.02;
            }

            level.addParticle(ParticleTypes.REVERSE_PORTAL, x, y, z, xSpeed, ySpeed, zSpeed);
        }
    }

    private static boolean allowsBreach(ServerLevel level, Explosion explosion) {
        if (!level.getGameRules().get(ModGameRules.CONTAINMENT_BREACH)) {
            return false;
        }

        return switch (explosion.getBlockInteraction()) {
            case DESTROY, DESTROY_WITH_DECAY -> true;
            default -> false;
        };
    }

    private static boolean isActiveAnkerstone(BlockState state) {
        return state.is(ModBlocks.ANKERSTONE) && state.getValue(MODE) != AnkerstoneMode.OFF;
    }

    static boolean primeFromExplosionHit(
            ServerLevel level, BlockPos pos,
            BlockState hitState, Explosion explosion) {
        if (!isActiveAnkerstone(hitState) || !allowsBreach(level, explosion)
                || !level.getBlockState(pos).is(ModBlocks.ANKERSTONE)) {
            return false;
        }

        ChunkTickets.keepBreachTicking(level, pos);
        var primedState = ModBlocks.PRIMED_ANKERSTONE.defaultBlockState()
                .setValue(MODE, hitState.getValue(MODE));
        boolean replaced = level.setBlock(pos, primedState, Block.UPDATE_ALL);
        if (replaced && level.getBlockEntity(pos) instanceof PrimedAnkerstoneBlockEntity primed) {
            primed.staggerFrom(explosion.center());
            level.sendBlockUpdated(pos, primedState, primedState, Block.UPDATE_CLIENTS);
        }
        if (!replaced) {
            ChunkTickets.releaseBreachTicketIfUnused(level, pos);
        }
        return replaced;
    }

    public static void primeExplosionHits(
            ServerLevel level, List<BlockPos> positions, Explosion explosion) {
        if (!allowsBreach(level, explosion)) {
            return;
        }
        var candidates = new LinkedHashMap<BlockPos, BlockState>();
        for (var pos : positions) {
            var state = level.getBlockState(pos);
            if (isActiveAnkerstone(state)) {
                candidates.put(pos.immutable(), state);
            }
        }

        for (var entry : candidates.entrySet()) {
            primeFromExplosionHit(
                    level, entry.getKey(), entry.getValue(), explosion);
        }
    }
}
