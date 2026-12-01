package io.github.omegaplex.ankerstone;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import java.util.List;
import net.minecraft.nbt.NbtOps;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.TicketStorage;
import net.minecraft.world.level.Level;
import java.util.ArrayList;

public class BreachTests {
        private static final int DURATION = PrimedAnkerstoneBlockEntity.COUNTDOWN_TICKS;

    @GameTest
    public void primedAnkerstoneKeepsSupportingFaceVisible(GameTestHelper helper) {
        var support = Blocks.STONE.defaultBlockState();
        var ordinary = ModBlocks.ANKERSTONE.defaultBlockState();
        for (var mode : List.of(AnkerstoneMode.SINGLE, AnkerstoneMode.WIDE)) {
            var primed = ModBlocks.PRIMED_ANKERSTONE.defaultBlockState()
                    .setValue(AnkerstoneBlock.MODE, mode);
            helper.assertTrue(Block.shouldRenderFace(support, primed, net.minecraft.core.Direction.UP),
                    "The support's top face must render underneath the moving model");
            helper.assertTrue(primed.isCollisionShapeFullBlock(helper.getLevel(), helper.absolutePos(BlockPos.ZERO)),
                    "Rendering changes must not remove the primed block's solid collision");
        }
        helper.assertTrue(!Block.shouldRenderFace(support, ordinary, net.minecraft.core.Direction.UP),
                "Ordinary Ankerstones must retain normal face culling");
        helper.succeed();
    }

    @GameTest
    public void explosionStaggerUsesDistanceAndCapsAtOneSecond(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(new BlockPos(2, 2, 2)).offset(2816, 128, 2816);
        var center = net.minecraft.world.phys.Vec3.atCenterOf(pos);
        double[][] offsets = {{0, 0}, {2.25, 0}, {5, 0}, {12, 0}, {3, 4}};
        int[] expected = {0, 5, 10, 20, 10};
        level.getChunkAt(pos);
        try {
            level.setBlock(pos.below(), Blocks.REDSTONE_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
            for (int index = 0; index < offsets.length; index++) {
                level.setBlock(pos, ModBlocks.ANKERSTONE.defaultBlockState(), Block.UPDATE_ALL);
                var explosion = new net.minecraft.world.level.ServerExplosion(
                        level, null, null, null,
                        center.add(offsets[index][0], 0, offsets[index][1]),
                        8, false, net.minecraft.world.level.Explosion.BlockInteraction.DESTROY);
                helper.assertTrue(AnkerstoneBlock.primeFromExplosionHit(
                        level, pos, level.getBlockState(pos), explosion),
                        "A qualifying hit must prime immediately before its stagger wait");
                var primed = (PrimedAnkerstoneBlockEntity) level.getBlockEntity(pos);
                helper.assertTrue(primed.startDelayTicks() == expected[index],
                        "Stagger must use Euclidean distance, rounded up to ticks and capped at 20");
                helper.assertTrue(primed.remainingTicks() == DURATION,
                        "Stagger must not shorten the sound and visual countdown");
            }
        } finally {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(pos.below(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
        helper.succeed();
    }

    @GameTest
    public void staggerSurvivesReloadAndDoesNotRestartOnAnotherHit(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(new BlockPos(2, 2, 2)).offset(3072, 128, 3072);
        level.getChunkAt(pos);
        try {
            level.setBlock(pos.below(), Blocks.REDSTONE_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(pos, ModBlocks.ANKERSTONE.defaultBlockState(), Block.UPDATE_ALL);
            var explosion = new net.minecraft.world.level.ServerExplosion(
                    level, null, null, null,
                    net.minecraft.world.phys.Vec3.atCenterOf(pos).add(5, 0, 0),
                    8, false, net.minecraft.world.level.Explosion.BlockInteraction.DESTROY);
            AnkerstoneBlock.primeFromExplosionHit(level, pos, level.getBlockState(pos), explosion);
            var state = level.getBlockState(pos);
            var primed = (PrimedAnkerstoneBlockEntity) level.getBlockEntity(pos);
            level.setBlock(pos.below(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            for (int tick = 0; tick < 3; tick++) {
                PrimedAnkerstoneBlockEntity.serverTick(level, pos, state, primed);
            }
            explosion.explode();
            helper.assertTrue(level.getBlockEntity(pos) == primed && primed.startDelayTicks() == 7,
                    "Power loss and another explosion must not cancel or restart a waiting breach");
            var restored = (PrimedAnkerstoneBlockEntity) BlockEntity.loadStatic(
                    pos, state, primed.saveWithFullMetadata(level.registryAccess()), level.registryAccess());
            restored.setLevel(level);
            helper.assertTrue(restored.startDelayTicks() == 7 && restored.remainingTicks() == DURATION,
                    "Reloading must preserve the unspent stagger and untouched countdown");
            var clientCopy = new PrimedAnkerstoneBlockEntity(pos, state);
            clientCopy.loadWithComponents(net.minecraft.world.level.storage.TagValueInput.create(
                    net.minecraft.util.ProblemReporter.DISCARDING, level.registryAccess(),
                    primed.getUpdateTag(level.registryAccess())));
            clientCopy.setLevel(level);
            helper.assertTrue(clientCopy.startDelayTicks() == 7 && clientCopy.visualElapsedTicks(0) == -7,
                    "Client updates must keep the visual sequence waiting with the server");
            for (int tick = 0; tick < 7; tick++) {
                PrimedAnkerstoneBlockEntity.serverTick(level, pos, state, restored);
                helper.assertTrue(restored.remainingTicks() == DURATION,
                        "The countdown must remain untouched throughout the stagger");
            }
            helper.assertTrue(restored.startDelayTicks() == 0,
                    "Only the remaining stagger ticks must be consumed after reload");
            PrimedAnkerstoneBlockEntity.serverTick(level, pos, state, restored);
            helper.assertTrue(restored.remainingTicks() == DURATION - 1,
                    "The full countdown must begin immediately after the stagger");
        } finally {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(pos.below(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
        helper.succeed();
    }

    @GameTest
    @SuppressWarnings("removal")
    public void detonationAwardsCurrentNearbyPlayersInSameDimension(GameTestHelper helper) {
        var level = helper.getLevel();
        var server = level.getServer();
        var pos = helper.absolutePos(new BlockPos(2, 2, 2)).offset(2560, 128, 2560);
        var center = net.minecraft.world.phys.Vec3.atCenterOf(pos);
        var advancement = server.getAdvancements().get(
                net.minecraft.resources.Identifier.fromNamespaceAndPath(
                        Ankerstone.MOD_ID, "containment_breach"));
        helper.assertTrue(advancement != null, "Containment Breach must be registered");
        var inside = helper.makeMockServerPlayerInLevel();
        var boundary = helper.makeMockServerPlayerInLevel();
        var outside = helper.makeMockServerPlayerInLevel();
        var otherDimension = helper.makeMockServerPlayerInLevel();
        var players = List.of(inside, boundary, outside, otherDimension);
        try {
            for (var player : players) {
                player.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
            }
            inside.teleportTo(center.x + 64, center.y, center.z);
            boundary.teleportTo(center.x + 32, center.y, center.z);
            outside.teleportTo(center.x + 10, center.y, center.z);
            var otherLevel = server.getLevel(Level.NETHER);
            helper.assertTrue(otherLevel != null, "Cross-dimension fixture requires Nether");
            helper.assertTrue(otherDimension.teleportTo(otherLevel,
                            center.x, center.y, center.z, java.util.Set.of(), 0, 0, false),
                    "Cross-dimension player must reach the Nether");

            level.getChunkAt(pos);
            var state = ModBlocks.PRIMED_ANKERSTONE.defaultBlockState();
            level.setBlock(pos, state, Block.UPDATE_ALL);
            // This wall blocks the incoming player's view, but must not block credit.
            level.setBlock(pos.east(), Blocks.BEDROCK.defaultBlockState(), Block.UPDATE_ALL);
            var primed = (PrimedAnkerstoneBlockEntity) level.getBlockEntity(pos);
            for (int tick = 0; tick < DURATION + PrimedAnkerstoneBlockEntity.FINALE_TICKS - 1; tick++) {
                PrimedAnkerstoneBlockEntity.serverTick(level, pos, state, primed);
            }
            for (var player : players) {
                helper.assertTrue(!player.getAdvancements().getOrStartProgress(advancement).isDone(),
                        "Credit must wait for the actual detonation");
            }
            inside.teleportTo(center.x + 31, center.y, center.z);
            outside.teleportTo(center.x + 32.01, center.y, center.z);
            PrimedAnkerstoneBlockEntity.serverTick(level, pos, state, primed);
            helper.assertTrue(inside.getAdvancements().getOrStartProgress(advancement).isDone(),
                    "A player arriving before detonation must earn credit despite obstruction");
            helper.assertTrue(boundary.getAdvancements().getOrStartProgress(advancement).isDone(),
                    "A player exactly 32 blocks away must earn credit");
            helper.assertTrue(!outside.getAdvancements().getOrStartProgress(advancement).isDone(),
                    "A player leaving the radius before detonation must not earn credit");
            helper.assertTrue(!otherDimension.getAdvancements().getOrStartProgress(advancement).isDone(),
                    "A nearby coordinate in another dimension must not earn credit");
            helper.assertTrue(!inside.getAdvancements().award(advancement, "detonated"),
                    "The same completed criterion must not be awarded twice");
        } finally {
            for (var player : players) {
                server.getPlayerList().remove(player);
            }
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(pos.east(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
        helper.succeed();
    }

        @GameTest
        public void breachSoundsBelongToAnkerstoneToggle(GameTestHelper helper) {
                helper.assertTrue(ModSounds.isAnkerstoneSound(ModSounds.BREACH_WARNING_ID)
                                && ModSounds.isAnkerstoneSound(ModSounds.ACTIVATE_ID),
                                "The Ankerstone toggle must include breach and activation cues");
                helper.assertTrue(!ModSounds.isAnkerstoneSound(
                                net.minecraft.resources.Identifier.fromNamespaceAndPath(
                                                "minecraft", "entity.generic.explode")),
                                "The Ankerstone toggle must not suppress vanilla explosion audio");
                helper.succeed();
        }

        @GameTest
        public void detonationWaitsForFinaleConsumesBlockAndDoesNotRepeat(GameTestHelper helper) {
                var level = helper.getLevel();
                // Keep the real explosion well away from the shared test structures.
                var pos = helper.absolutePos(new BlockPos(2, 2, 2)).offset(512, 128, 512);
                var witness = pos.east();
                var state = ModBlocks.PRIMED_ANKERSTONE.defaultBlockState();
                level.getChunkAt(pos);
                try {
                        level.setBlock(pos, state, Block.UPDATE_ALL);
                        level.setBlock(witness, Blocks.GLASS.defaultBlockState(), Block.UPDATE_ALL);
                        var primed = (PrimedAnkerstoneBlockEntity) level.getBlockEntity(pos);
                        for (int tick = 0; tick < DURATION + PrimedAnkerstoneBlockEntity.FINALE_TICKS - 1; tick++) {
                                PrimedAnkerstoneBlockEntity.serverTick(level, pos, state, primed);
                                helper.assertTrue(level.getBlockEntity(pos) == primed
                                                && level.getBlockState(witness).is(Blocks.GLASS),
                                                "The block and witness must survive until the final pause ends");
                        }
                        PrimedAnkerstoneBlockEntity.serverTick(level, pos, state, primed);
                        helper.assertTrue(level.getBlockState(pos).isAir()
                                        && level.getBlockEntity(pos) == null,
                                        "Detonation must consume the primed block and its entity");
                        helper.assertTrue(level.getBlockState(witness).isAir(),
                                        "The vanilla explosion must affect nearby terrain");
                        helper.assertTrue(level.getEntitiesOfClass(
                                        net.minecraft.world.entity.item.ItemEntity.class,
                                        new net.minecraft.world.phys.AABB(pos).inflate(20),
                                        item -> item.getItem().is(ModBlocks.ANKERSTONE.asItem())).isEmpty(),
                                        "The consumed Ankerstone must not drop its item");

                        level.setBlock(witness, Blocks.GLASS.defaultBlockState(), Block.UPDATE_ALL);
                        level.setBlock(pos, Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
                        PrimedAnkerstoneBlockEntity.serverTick(level, pos, state, primed);
                        helper.assertTrue(level.getBlockState(witness).is(Blocks.GLASS)
                                        && level.getBlockState(pos).is(Blocks.STONE),
                                        "A stale ticker call must not detonate again or remove a replacement");
                } finally {
                        level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                        level.setBlock(witness, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                }
                helper.succeed();
        }

        @GameTest
        public void finaleProgressSurvivesSaveAndStopsAtCompletion(GameTestHelper helper) {
                var level = helper.getLevel();
                var pos = helper.absolutePos(new BlockPos(2, 2, 2));
                var state = ModBlocks.PRIMED_ANKERSTONE.defaultBlockState();
                var viewer = helper.makeMockServerPlayerInLevel();
                viewer.teleportTo(pos.getX() + 0.5, pos.getY() + 2, pos.getZ() + 0.5);
                var originalConnection = viewer.connection;
                var cues = new ArrayList<ParticleOptions>();
                viewer.connection = new ServerGamePacketListenerImpl(level.getServer(),
                                new Connection(PacketFlow.SERVERBOUND), viewer,
                                CommonListenerCookie.createInitial(viewer.getGameProfile(), false)) {
                        @Override
                        public void send(Packet<?> packet) {
                                if (packet instanceof ClientboundLevelParticlesPacket particles) {
                                        cues.add(particles.getParticle());
                                }
                        }
                };
                try {
                        level.setBlock(pos, state, Block.UPDATE_ALL);
                        var primed = (PrimedAnkerstoneBlockEntity) level.getBlockEntity(pos);
                        for (int tick = 1; tick <= DURATION; tick++) {
                                PrimedAnkerstoneBlockEntity.serverTick(level, pos, state, primed);
                                helper.assertTrue(tick == DURATION || cues.isEmpty(),
                                                "No shell cue may be sent before the finale");
                        }
                        helper.assertTrue(cues.equals(List.of(ModParticles.BREACH_EXPAND)),
                                        "Countdown completion must send exactly one expansion cue");
                        helper.assertTrue(primed.finaleTicks() == 0 && !primed.readyToDetonate(),
                                        "Countdown completion must start, not skip, the finale");
                        for (int tick = 0; tick < 2; tick++) {
                                PrimedAnkerstoneBlockEntity.serverTick(level, pos, state, primed);
                        }
                        var saved = primed.saveWithFullMetadata(level.registryAccess());
                        var restored = (PrimedAnkerstoneBlockEntity) BlockEntity.loadStatic(
                                        pos, state, saved, level.registryAccess());
                        helper.assertTrue(restored != null && restored.finaleTicks() == 2,
                                        "Loading during expansion must preserve finale progress");
                        restored.setLevel(level);
                        for (int tick = 3; tick <= PrimedAnkerstoneBlockEntity.FINALE_TICKS; tick++) {
                                PrimedAnkerstoneBlockEntity.serverTick(level, pos, state, restored);
                                var expectedCues = tick < PrimedAnkerstoneBlockEntity.EXPANSION_TICKS
                                                + PrimedAnkerstoneBlockEntity.HOLD_TICKS
                                                ? List.of(ModParticles.BREACH_EXPAND)
                                                : List.of(ModParticles.BREACH_EXPAND, ModParticles.BREACH_COLLAPSE);
                                helper.assertTrue(cues.equals(expectedCues),
                                                "Reloading must not replay cues, and collapse must be sent once on time");
                                helper.assertTrue(restored.finaleTicks() == tick,
                                                "Finale must advance exactly once per server ticker call");
                                helper.assertTrue(restored
                                                .readyToDetonate() == (tick == PrimedAnkerstoneBlockEntity.FINALE_TICKS),
                                                "Detonation readiness must wait until after collapse and its pause");
                                if (tick == PrimedAnkerstoneBlockEntity.EXPANSION_TICKS + 2
                                                || tick == PrimedAnkerstoneBlockEntity.EXPANSION_TICKS
                                                                + PrimedAnkerstoneBlockEntity.HOLD_TICKS + 3) {
                                        var collapseSave = restored.saveWithFullMetadata(level.registryAccess());
                                        restored = (PrimedAnkerstoneBlockEntity) BlockEntity.loadStatic(
                                                        pos, state, collapseSave, level.registryAccess());
                                        helper.assertTrue(restored != null && restored.finaleTicks() == tick,
                                                        "Loading during hold or collapse must not restart the finale");
                                        restored.setLevel(level);
                                }
                        }
                        PrimedAnkerstoneBlockEntity.serverTick(level, pos, state, restored);
                        var finishedSave = restored.saveWithFullMetadata(level.registryAccess());
                        var finished = (PrimedAnkerstoneBlockEntity) BlockEntity.loadStatic(
                                        pos, state, finishedSave, level.registryAccess());
                        helper.assertTrue(finished != null && finished.readyToDetonate()
                                        && finished.finaleTicks() == PrimedAnkerstoneBlockEntity.FINALE_TICKS,
                                        "A completed finale must stay completed after extra ticks and loading");
                        helper.assertBlockPresent(ModBlocks.PRIMED_ANKERSTONE, new BlockPos(2, 2, 2));
                        helper.assertTrue(cues.equals(List.of(ModParticles.BREACH_EXPAND, ModParticles.BREACH_COLLAPSE)),
                                        "Extra ticks and a completed save must not resend either cue");
                } finally {
                        viewer.connection = originalConnection;
                        level.getServer().getPlayerList().remove(viewer);
                        level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                }
                helper.succeed();
        }

        @GameTest
        public void primedCountdownTakesConfiguredNumberOfTickerCalls(GameTestHelper helper) {
                var level = helper.getLevel();
                var pos = helper.absolutePos(new BlockPos(2, 2, 2));
                var state = ModBlocks.PRIMED_ANKERSTONE.defaultBlockState();

                try {
                        level.setBlock(pos, state, Block.UPDATE_ALL);
                        var entity = level.getBlockEntity(pos);
                        helper.assertTrue(entity instanceof PrimedAnkerstoneBlockEntity,
                                        "Primed placement must create its block entity");
                        var primed = (PrimedAnkerstoneBlockEntity) entity;
                        var block = (PrimedAnkerstoneBlock) state.getBlock();
                        var ticker = block.getTicker(
                                        level, state, ModBlockEntities.PRIMED_ANKERSTONE);
                        helper.assertTrue(ticker != null,
                                        "Primed block must provide a server ticker");
                        helper.assertTrue(primed.remainingTicks() == DURATION,
                                        "Countdown must start at " + DURATION + " ticks");

                        for (int tick = 1; tick <= DURATION; tick++) {
                                ticker.tick(level, pos, state, primed);
                                helper.assertTrue(primed.remainingTicks() == DURATION - tick,
                                                "Countdown must decrement once per ticker call");
                        }

                        ticker.tick(level, pos, state, primed);
                        helper.assertTrue(primed.remainingTicks() == 0,
                                        "Completed countdown must not become negative");
                } finally {
                        level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                }
                helper.succeed();
        }

        @GameTest(maxTicks = 200)
        public void primedCountdownTicksAutomatically(GameTestHelper helper) {
                var level = helper.getLevel();
                var pos = helper.absolutePos(new BlockPos(2, 2, 2));
                level.setBlock(pos, ModBlocks.PRIMED_ANKERSTONE.defaultBlockState(),
                                Block.UPDATE_ALL);

                var entity = level.getBlockEntity(pos);
                helper.assertTrue(entity instanceof PrimedAnkerstoneBlockEntity,
                                "Primed placement must create its block entity");
                var primed = (PrimedAnkerstoneBlockEntity) entity;
                long[] firstDecrementTime = { -1 };

                helper.onEachTick(() -> {
                        int remaining = primed.remainingTicks();

                        if (firstDecrementTime[0] == -1) {
                                if (remaining == DURATION) {
                                        return;
                                }
                                helper.assertTrue(remaining == DURATION - 1,
                                                "The first observed decrement must leave 99 ticks");
                                firstDecrementTime[0] = level.getGameTime();
                        }

                        long elapsed = level.getGameTime() - firstDecrementTime[0];
                        int expected = (int) Math.max(0, DURATION - 1 - elapsed);
                        helper.assertTrue(remaining == expected,
                                        "Automatic countdown must decrement once per server tick");

                        if (remaining == 0) {
                                level.setBlock(pos, Blocks.AIR.defaultBlockState(),
                                                Block.UPDATE_ALL);
                                helper.succeed();
                        }
                });
        }

        @GameTest
        public void primedCountdownSurvivesSaveAndLoad(GameTestHelper helper) {
                var level = helper.getLevel();
                var pos = helper.absolutePos(new BlockPos(2, 2, 2));
                var state = ModBlocks.PRIMED_ANKERSTONE.defaultBlockState();

                try {
                        level.setBlock(pos, state, Block.UPDATE_ALL);
                        var original = (PrimedAnkerstoneBlockEntity) level.getBlockEntity(pos);
                        var block = (PrimedAnkerstoneBlock) state.getBlock();
                        var ticker = block.getTicker(
                                        level, state, ModBlockEntities.PRIMED_ANKERSTONE);
                        helper.assertTrue(ticker != null,
                                        "Primed block must provide a server ticker");

                        for (int tick = 0; tick < 37; tick++) {
                                ticker.tick(level, pos, state, original);
                        }

                        var saved = original.saveWithFullMetadata(level.registryAccess());
                        var loaded = BlockEntity.loadStatic(
                                        pos, state, saved, level.registryAccess());
                        helper.assertTrue(loaded instanceof PrimedAnkerstoneBlockEntity,
                                        "Saved data must recreate the registered primed entity");
                        var restored = (PrimedAnkerstoneBlockEntity) loaded;
                        restored.setLevel(level);

                        helper.assertTrue(restored.remainingTicks() == DURATION - 37,
                                        "Loading must preserve the remaining " + (DURATION - 37) + " ticks");
                        ticker.tick(level, pos, state, restored);
                        helper.assertTrue(restored.remainingTicks() == DURATION - 38,
                                        "Restored countdown must continue, not restart");
                        helper.assertTrue(original.remainingTicks() == DURATION - 37,
                                        "The restored entity must have independent countdown state");

                        for (int tick = 0; tick < DURATION - 38; tick++) {
                                ticker.tick(level, pos, state, restored);
                        }

                        var finishedSave = restored.saveWithFullMetadata(
                                        level.registryAccess());
                        var finished = BlockEntity.loadStatic(
                                        pos, state, finishedSave, level.registryAccess());
                        helper.assertTrue(finished instanceof PrimedAnkerstoneBlockEntity
                                        && ((PrimedAnkerstoneBlockEntity) finished).remainingTicks() == 0,
                                        "A completed countdown must remain completed after loading");
                } finally {
                        level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                }
                helper.succeed();
        }

        @GameTest
        public void containmentRuleDefaultsTrueAndPersistsFalse(GameTestHelper helper) {
                var rule = ModGameRules.CONTAINMENT_BREACH;
                var rules = new GameRules(List.of(rule));

                helper.assertTrue(rules.get(rule),
                                "Containment breaches must be enabled by default");
                helper.assertTrue(rule.getIdentifier().toString()
                                .equals("ankerstone:containment_breach"),
                                "The gamerule must use the public namespaced identifier");

                rules.set(rule, false, helper.getLevel().getServer());
                helper.assertTrue(!rules.get(rule),
                                "The containment gamerule must accept false");

                var codec = GameRules.codec(FeatureFlags.DEFAULT_FLAGS);
                var saved = codec.encodeStart(NbtOps.INSTANCE, rules).getOrThrow();
                var restored = codec.parse(NbtOps.INSTANCE, saved).getOrThrow();
                helper.assertTrue(!restored.get(rule),
                                "A disabled containment gamerule must survive serialization");
                helper.succeed();
        }

        @GameTest
        public void breachTicketRemainsUntilLastPrimedBlockIsRemoved(
                        GameTestHelper helper) {
                var level = helper.getLevel();
                var origin = ChunkPos.containing(helper.absolutePos(BlockPos.ZERO));
                var chunk = new ChunkPos(origin.x() + 128, origin.z() + 128);
                var first = new BlockPos(chunk.x() * 16 + 8, 200, chunk.z() * 16 + 8);
                var second = first.east();
                var state = ModBlocks.PRIMED_ANKERSTONE.defaultBlockState();
                var storage = level.getChunkSource().getDataStorage()
                                .computeIfAbsent(TicketStorage.TYPE);

                level.getChunkAt(first);
                try {
                        level.setBlock(first, state, Block.UPDATE_ALL);
                        level.setBlock(second, state, Block.UPDATE_ALL);
                        helper.assertTrue(storage.getTickets(chunk.pack()).stream()
                                        .filter(ticket -> ticket.getType() == ChunkTickets.BREACH_TICKET)
                                        .count() == 1,
                                        "Two primed blocks must share one breach ticket");

                        level.setBlock(first, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                        helper.assertTrue(storage.getTickets(chunk.pack()).stream()
                                        .filter(ticket -> ticket.getType() == ChunkTickets.BREACH_TICKET)
                                        .count() == 1,
                                        "Removing one primed block must preserve the shared ticket");

                        level.setBlock(second, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                        helper.assertTrue(storage.getTickets(chunk.pack()).stream()
                                        .noneMatch(ticket -> ticket.getType() == ChunkTickets.BREACH_TICKET),
                                        "Removing the final primed block must release the ticket");
                } finally {
                        level.setBlock(first, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                        level.setBlock(second, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                }
                helper.succeed();
        }

        @GameTest
        public void breachCleanupPreservesNormalAnkerstoneTicket(
                        GameTestHelper helper) {
                var level = helper.getLevel();
                var origin = ChunkPos.containing(helper.absolutePos(BlockPos.ZERO));
                var chunk = new ChunkPos(origin.x() + 129, origin.z() + 129);
                var primedPos = new BlockPos(
                                chunk.x() * 16 + 8, 200, chunk.z() * 16 + 8);
                var normalOwner = primedPos.west();
                var storage = level.getChunkSource().getDataStorage()
                                .computeIfAbsent(TicketStorage.TYPE);

                level.getChunkAt(primedPos);
                try {
                        // A synthetic normal owner isolates ticket cleanup from redstone logic.
                        ChunkTickets.add(level, normalOwner, AnkerstoneMode.SINGLE);
                        level.setBlock(primedPos,
                                        ModBlocks.PRIMED_ANKERSTONE.defaultBlockState(),
                                        Block.UPDATE_ALL);
                        level.setBlock(primedPos, Blocks.AIR.defaultBlockState(),
                                        Block.UPDATE_ALL);

                        helper.assertTrue(storage.getTickets(chunk.pack()).stream()
                                        .noneMatch(ticket -> ticket.getType() == ChunkTickets.BREACH_TICKET),
                                        "Removing the primed block must release its breach ticket");
                        helper.assertTrue(storage.getTickets(chunk.pack()).stream()
                                        .anyMatch(ticket -> ticket.getType() == ChunkTickets.ANKERSTONE_TICKET),
                                        "Breach cleanup must preserve the normal Ankerstone ticket");
                        helper.assertTrue(
                                        OwnerData.get(level).getOwnerMode(normalOwner) == AnkerstoneMode.SINGLE,
                                        "Breach cleanup must preserve the normal saved owner");
                } finally {
                        level.setBlock(primedPos, Blocks.AIR.defaultBlockState(),
                                        Block.UPDATE_ALL);
                        ChunkTickets.remove(level, normalOwner, AnkerstoneMode.SINGLE);
                }
                helper.succeed();
        }

        @GameTest
        public void explosionPrimesWideAndCannotResetItsCountdown(
                        GameTestHelper helper) {
                var level = helper.getLevel();
                var pos = helper.absolutePos(new BlockPos(2, 2, 2))
                                .offset(768, 128, 768);
                level.getChunkAt(pos);

                try {
                        level.setBlock(pos.below(), Blocks.REDSTONE_BLOCK.defaultBlockState(),
                                        Block.UPDATE_ALL);
                        level.setBlock(pos, ModBlocks.ANKERSTONE.defaultBlockState(),
                                        Block.UPDATE_ALL);
                        helper.assertTrue(
                                        level.getBlockState(pos).getValue(AnkerstoneBlock.MODE) == AnkerstoneMode.WIDE,
                                        "Fixture must start as a powered Wide Ankerstone");

                        level.explode(null, pos.getX() + 0.5, pos.getY() + 0.5,
                                        pos.getZ() + 0.5, 4.0F, Level.ExplosionInteraction.BLOCK);

                        helper.assertTrue(level.getBlockState(pos)
                                        .is(ModBlocks.PRIMED_ANKERSTONE),
                                        "A qualifying explosion must prime the active Ankerstone");
                        helper.assertTrue(
                                        level.getBlockState(pos).getValue(AnkerstoneBlock.MODE) == AnkerstoneMode.WIDE,
                                        "Priming must preserve the original Wide appearance");
                        helper.assertTrue(OwnerData.get(level).getOwnerMode(pos) == null,
                                        "Priming must release the normal saved owner");

                        var primed = (PrimedAnkerstoneBlockEntity) level.getBlockEntity(pos);
                        var state = level.getBlockState(pos);
                        for (int tick = 0; tick < 17; tick++) {
                                PrimedAnkerstoneBlockEntity.serverTick(level, pos, state, primed);
                        }
                        int remaining = primed.remainingTicks();

                        level.explode(null, pos.getX() + 0.5, pos.getY() + 0.5,
                                        pos.getZ() + 0.5, 4.0F, Level.ExplosionInteraction.BLOCK);

                        helper.assertTrue(level.getBlockEntity(pos) == primed
                                        && primed.remainingTicks() == remaining,
                                        "Another explosion must neither replace nor reset the breach");
                } finally {
                        level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                        level.setBlock(pos.below(), Blocks.AIR.defaultBlockState(),
                                        Block.UPDATE_ALL);
                }
                helper.succeed();
        }

        @GameTest
        public void disabledRuleBlocksNewBreachesButKeepsExistingCountdown(
                        GameTestHelper helper) {
                var level = helper.getLevel();
                var rules = level.getGameRules();
                var rule = ModGameRules.CONTAINMENT_BREACH;
                boolean original = rules.get(rule);
                var active = helper.absolutePos(new BlockPos(2, 2, 2))
                                .offset(1280, 128, 1280);
                var existing = active.east(32);
                level.getChunkAt(active);
                level.getChunkAt(existing);

                try {
                        level.setBlock(existing,
                                        ModBlocks.PRIMED_ANKERSTONE.defaultBlockState(),
                                        Block.UPDATE_ALL);
                        var primed = (PrimedAnkerstoneBlockEntity) level.getBlockEntity(existing);
                        var primedState = level.getBlockState(existing);
                        PrimedAnkerstoneBlockEntity.serverTick(
                                        level, existing, primedState, primed);
                        int before = primed.remainingTicks();

                        level.setBlock(active.below(),
                                        Blocks.REDSTONE_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
                        level.setBlock(active, ModBlocks.ANKERSTONE.defaultBlockState(),
                                        Block.UPDATE_ALL);
                        helper.assertTrue(level.getBlockState(active)
                                        .getValue(AnkerstoneBlock.MODE) == AnkerstoneMode.WIDE,
                                        "Fixture must be active before disabling breaches");

                        rules.set(rule, false, level.getServer());
                        level.explode(null, active.getX() + 0.5, active.getY() + 0.5,
                                        active.getZ() + 0.5, 4.0F, Level.ExplosionInteraction.BLOCK);
                        helper.assertTrue(level.getBlockState(active).isAir()
                                        && level.getBlockEntity(active) == null,
                                        "Disabled breaches must leave ordinary explosion destruction");

                        PrimedAnkerstoneBlockEntity.serverTick(
                                        level, existing, primedState, primed);
                        helper.assertTrue(level.getBlockEntity(existing) == primed
                                        && primed.remainingTicks() == before - 1,
                                        "Disabling breaches must not cancel or reset an existing countdown");
                } finally {
                        rules.set(rule, original, level.getServer());
                        level.setBlock(active, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                        level.setBlock(active.below(), Blocks.AIR.defaultBlockState(),
                                        Block.UPDATE_ALL);
                        level.setBlock(existing, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                }
                helper.succeed();
        }

        @GameTest
        public void explosionRespectsTerrainRulesAndBedrockObstruction(
                        GameTestHelper helper) {
                var level = helper.getLevel();
                var pos = helper.absolutePos(new BlockPos(2, 2, 2))
                                .offset(1536, 128, 1536);
                var shell = new ArrayList<BlockPos>();
                level.getChunkAt(pos);

                try {
                        level.setBlock(pos.below(), Blocks.REDSTONE_BLOCK.defaultBlockState(),
                                        Block.UPDATE_ALL);
                        level.setBlock(pos, ModBlocks.ANKERSTONE.defaultBlockState(),
                                        Block.UPDATE_ALL);

                        level.explode(null, pos.getX() + 0.5, pos.getY() + 0.5,
                                        pos.getZ() + 0.5, 4.0F, Level.ExplosionInteraction.NONE);
                        helper.assertTrue(level.getBlockState(pos).is(ModBlocks.ANKERSTONE)
                                        && level.getBlockState(pos)
                                                        .getValue(AnkerstoneBlock.MODE) == AnkerstoneMode.WIDE,
                                        "An explosion without terrain destruction must not prime");

                        for (int x = -1; x <= 1; x++) {
                                for (int y = -1; y <= 1; y++) {
                                        for (int z = -1; z <= 1; z++) {
                                                var wall = pos.offset(x, y, z);
                                                if (!wall.equals(pos) && !wall.equals(pos.below())) {
                                                        shell.add(wall);
                                                        level.setBlock(wall, Blocks.BEDROCK.defaultBlockState(),
                                                                        Block.UPDATE_ALL);
                                                }
                                        }
                                }
                        }

                        // Start just outside the shell, with enough power for the unshielded control.
                        double blastX = pos.getX() + 2.5;
                        float blastPower = 6.0F;
                        level.explode(null, blastX, pos.getY() + 0.5,
                                        pos.getZ() + 0.5, blastPower, Level.ExplosionInteraction.BLOCK);
                        helper.assertTrue(level.getBlockState(pos).is(ModBlocks.ANKERSTONE)
                                        && OwnerData.get(level).getOwnerMode(pos) == AnkerstoneMode.WIDE,
                                        "Bedrock obstruction must prevent priming and preserve ownership");

                        for (var wall : shell) {
                                level.setBlock(wall, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                        }
                        level.explode(null, blastX, pos.getY() + 0.5,
                                        pos.getZ() + 0.5, blastPower, Level.ExplosionInteraction.BLOCK);
                        helper.assertTrue(level.getBlockState(pos)
                                        .is(ModBlocks.PRIMED_ANKERSTONE),
                                        "The identical blast must prime after removing the obstruction");
                } finally {
                        level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                        level.setBlock(pos.below(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                        for (var wall : shell) {
                                level.setBlock(wall, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                        }
                }
                helper.succeed();
        }

        @GameTest
        public void containmentDetonationPrimesAnotherActiveAnkerstone(
                        GameTestHelper helper) {
                var level = helper.getLevel();
                var first = helper.absolutePos(new BlockPos(2, 2, 2))
                                .offset(1792, 128, 1792);
                var second = first.east(7);
                level.getChunkAt(first);
                level.getChunkAt(second);

                try {
                        for (var pos : List.of(first, second)) {
                                level.setBlock(pos.below(),
                                                Blocks.REDSTONE_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
                                level.setBlock(pos, ModBlocks.ANKERSTONE.defaultBlockState(),
                                                Block.UPDATE_ALL);
                        }

                        level.explode(null, first.getX() + 0.5, first.getY() + 0.5,
                                        first.getZ() + 0.5, 4.0F, Level.ExplosionInteraction.BLOCK);
                        helper.assertTrue(level.getBlockState(first)
                                        .is(ModBlocks.PRIMED_ANKERSTONE),
                                        "The initial explosion must prime the first Ankerstone");
                        helper.assertTrue(level.getBlockState(second).is(ModBlocks.ANKERSTONE)
                                        && level.getBlockState(second)
                                                        .getValue(AnkerstoneBlock.MODE) == AnkerstoneMode.WIDE,
                                        "The second Ankerstone must remain active after the initial blast");

                        var primed = (PrimedAnkerstoneBlockEntity) level.getBlockEntity(first);
                        var state = level.getBlockState(first);
                        for (int tick = 0; tick < DURATION
                                        + PrimedAnkerstoneBlockEntity.FINALE_TICKS; tick++) {
                                PrimedAnkerstoneBlockEntity.serverTick(level, first, state, primed);
                        }

                        helper.assertTrue(level.getBlockState(first).isAir(),
                                        "The first breach must consume its block");
                        helper.assertTrue(level.getBlockState(second)
                                        .is(ModBlocks.PRIMED_ANKERSTONE),
                                        "The containment detonation must prime the second Ankerstone");
                        helper.assertTrue(
                                        ((PrimedAnkerstoneBlockEntity) level.getBlockEntity(second))
                                                        .remainingTicks() == DURATION,
                                        "The chained breach must start one fresh countdown");
                        helper.assertTrue(
                                        ((PrimedAnkerstoneBlockEntity) level.getBlockEntity(second))
                                                        .startDelayTicks() == 14,
                                        "A real chain hit seven blocks away must add a fourteen-tick stagger");
                        helper.assertTrue(OwnerData.get(level).getOwnerMode(second) == null,
                                        "The chained breach must release its normal owner");
                } finally {
                        for (var pos : List.of(first, second)) {
                                level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                                level.setBlock(pos.below(), Blocks.AIR.defaultBlockState(),
                                                Block.UPDATE_ALL);
                        }
                }
                helper.succeed();
        }

        @GameTest
        public void disablingRulePreventsChainReactionButNotDetonation(
                        GameTestHelper helper) {
                var level = helper.getLevel();
                var rules = level.getGameRules();
                var rule = ModGameRules.CONTAINMENT_BREACH;
                boolean original = rules.get(rule);
                var first = helper.absolutePos(new BlockPos(2, 2, 2))
                                .offset(2048, 128, 2048);
                var second = first.east(7);
                var witness = first.above();
                level.getChunkAt(first);
                level.getChunkAt(second);

                try {
                        level.setBlock(first,
                                        ModBlocks.PRIMED_ANKERSTONE.defaultBlockState(),
                                        Block.UPDATE_ALL);
                        level.setBlock(second.below(),
                                        Blocks.REDSTONE_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
                        level.setBlock(second, ModBlocks.ANKERSTONE.defaultBlockState(),
                                        Block.UPDATE_ALL);
                        level.setBlock(witness, Blocks.GLASS.defaultBlockState(),
                                        Block.UPDATE_ALL);
                        helper.assertTrue(level.getBlockState(second)
                                        .getValue(AnkerstoneBlock.MODE) == AnkerstoneMode.WIDE,
                                        "The potential chain target must start active");

                        var primed = (PrimedAnkerstoneBlockEntity) level.getBlockEntity(first);
                        var state = level.getBlockState(first);
                        rules.set(rule, false, level.getServer());

                        for (int tick = 0; tick < DURATION
                                        + PrimedAnkerstoneBlockEntity.FINALE_TICKS; tick++) {
                                PrimedAnkerstoneBlockEntity.serverTick(level, first, state, primed);
                        }

                        helper.assertTrue(level.getBlockState(first).isAir()
                                        && level.getBlockState(witness).isAir(),
                                        "An existing breach must still detonate with the rule disabled");
                        helper.assertTrue(!level.getBlockState(second)
                                        .is(ModBlocks.PRIMED_ANKERSTONE)
                                        && !(level.getBlockEntity(second) instanceof PrimedAnkerstoneBlockEntity),
                                        "The disabled rule must prevent a chained breach");
                } finally {
                        rules.set(rule, original, level.getServer());
                        for (var pos : List.of(first, second, second.below(), witness)) {
                                level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                        }
                }
                helper.succeed();
        }
}
