package io.github.omegaplex.ankerstone.render.arc;

import java.util.ArrayList;
import java.util.List;

import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import io.github.omegaplex.ankerstone.AnkerstoneBlock;
import io.github.omegaplex.ankerstone.render.arc.ArcRenderer.DrawPath;
import io.github.omegaplex.ankerstone.render.arc.ArcRenderer.Style;

final class ArcWorkbenchRenderer {
    private static final RenderStateDataKey<List<DrawPath>> PATHS = RenderStateDataKey
            .create(() -> "ankerstone prototype paths");

    static void initialize() {
        LevelExtractionEvents.END_EXTRACTION.register(ArcWorkbenchRenderer::extract);
        LevelRenderEvents.COLLECT_SUBMITS.register(ArcWorkbenchRenderer::submit);
    }

    private static void extract(LevelExtractionContext context) {
        var instances = ArcPrototype.instances(context.level());
        if (instances.isEmpty() || ArcOption.MAX_LINES.value() == 0) {
            context.levelState().setData(PATHS, List.of());
            return;
        }
        long now = System.nanoTime();
        int count = ArcInstance.slotCount(ArcOption.INTENSITY.value(), (int) ArcOption.MAX_LINES.value());
        var paths = new ArrayList<DrawPath>(instances.size() * count);
        var entries = instances.entrySet().iterator();
        while (entries.hasNext()) {
            var entry = entries.next();
            BlockPos position = entry.getKey();
            if (!context.level().hasChunkAt(position)) {
                continue;
            }
            if (!(context.level().getBlockState(position).getBlock() instanceof AnkerstoneBlock)) {
                entries.remove();
                continue;
            }
            var camera = context.levelState().cameraRenderState;
            double x = position.getX() - camera.pos.x;
            double y = position.getY() - camera.pos.y;
            double z = position.getZ() - camera.pos.z;
            if (x * x + y * y + z * z > 64 * 64
                    || !camera.cullFrustum.isVisible(new AABB(position).inflate(0.4))) {
                continue;
            }
            ArcInstance instance = entry.getValue();
            for (int index = 0; index < count; index++) {
                DrawPath path = extractPath(
                        instance, instance.slot(index), now, x, y, z);
                if (path != null) {
                    paths.add(path);
                }
            }
        }
        context.levelState().setData(PATHS, List.copyOf(paths));
    }

    static DrawPath extractPath(
            ArcInstance instance, ArcSlot slot, long now,
            double x, double y, double z) {
        float brightness = (float) ArcOption.BRIGHTNESS.value();
        int color = 0xFF000000
                | Math.round((float) ArcOption.RED.value() * brightness * 255) << 16
                | Math.round((float) ArcOption.GREEN.value() * brightness * 255) << 8
                | Math.round((float) ArcOption.BLUE.value() * brightness * 255);
        var style = new Style(
                (int) ArcOption.REGION.value(),
                (int) ArcOption.SEGMENTS.value(),
                (float) ArcOption.JITTER.value(),
                (float) ArcOption.LIFT.value(),
                ArcOption.MAX_LENGTH.value(),
                ArcOption.CONNECTION_CHANCE.value(),
                ArcOption.ROUTED_CHANCE.value(), color,
                (float) ArcOption.WIDTH.value());
        return ArcRenderer.extractPath(instance, slot, now, x, y, z, style);
    }

    private static void submit(LevelRenderContext context) {
        List<DrawPath> paths = context.levelState().getData(PATHS);
        if (paths == null || paths.isEmpty()) {
            return;
        }
        var poses = context.poseStack();
        for (DrawPath path : paths) {
            poses.pushPose();
            poses.translate(path.x(), path.y(), path.z());
            context.submitNodeCollector().submitCustomGeometry(poses,
                    RenderTypes.linesTranslucent(), path::draw);
            poses.popPose();
        }
    }

}
