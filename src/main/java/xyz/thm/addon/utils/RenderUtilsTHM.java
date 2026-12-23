/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */







package xyz.thm.addon.utils;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import it.unimi.dsi.fastutil.HashCommon;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.renderer.MeshRenderer;
import meteordevelopment.meteorclient.renderer.MeteorRenderPipelines;
import meteordevelopment.meteorclient.renderer.Renderer2D;
import meteordevelopment.meteorclient.renderer.Renderer3D;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.systems.modules.render.blockesp.ESPBlockData;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.world.Dir;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.oit.OitPipelineSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.NotNull;
import org.joml.Matrix4f;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;

import static meteordevelopment.meteorclient.MeteorClient.mc;


/**
 * Preferred render utility for all THM addon rendering.
 * Use this instead of calling event.renderer directly.
 */
public class RenderUtilsTHM {
    public static void renderItemBadge(net.minecraft.client.gui.GuiGraphicsExtractor graphics,
                                       net.minecraft.world.item.ItemStack stack, int x, int y, int size) {
        graphics.nextStratum();
        graphics.pose().pushMatrix();
        try {
            graphics.pose().translate(x, y).scale(size / 16f);
            graphics.item(stack, 0, 0);
        } finally { graphics.pose().popMatrix(); }
        graphics.nextStratum();
    }

    // Direction.values() hands out a fresh array on every call.
    private static final Direction[] DIRECTIONS = Direction.values();

    private RenderUtilsTHM() {}

    // =========================================================
    // Render pipelines
    // =========================================================

    /** Every render pipeline THM owns. Shaders are resource files, so the game recompiles them on reload. */
    public static final class Pipelines {
        private static final Map<RenderPipeline, RenderPipeline> WITHOUT_DEPTH = new IdentityHashMap<>();

        public static final RenderPipeline BLUR = fullscreen("post/blur", ColorTargetState.DEFAULT, "BlurParams", true);
        public static final RenderPipeline BLUR_EXTRACT = fullscreen("post/blur_extract", ColorTargetState.DEFAULT, "BlitRect", true);
        public static final RenderPipeline BLUR_BLIT = fullscreen("post/blur_blit", new ColorTargetState(BlendFunction.TRANSLUCENT), "BlitRect", true);
        public static final RenderPipeline GLASS = fullscreen("post/glass", new ColorTargetState(BlendFunction.TRANSLUCENT), "BlitRect", true);
        public static final RenderPipeline COPY = fullscreen("post/copy", ColorTargetState.DEFAULT, null, true);
        public static final RenderPipeline TRIP = fullscreen("post/trip", ColorTargetState.DEFAULT, "TripParams", true);

        private Pipelines() {}

        public static RenderPipeline background(String shader) {
            return fullscreen(shader, ColorTargetState.DEFAULT, "ThmShaderData", false);
        }

        private static RenderPipeline fullscreen(String shader, ColorTargetState target, String uniform, boolean sampled) {
            Identifier id = Identifier.fromNamespaceAndPath("thm-addon", shader);
            var layout = BindGroupLayout.builder();
            if (uniform != null) layout.withUniform(uniform, UniformType.UNIFORM_BUFFER);
            if (sampled) layout.withUniform("InSampler", UniformType.COMBINED_IMAGE_SAMPLER);
            return RenderPipeline.builder(RenderPipelines.POST_PROCESSING_SNIPPET)
                .withLocation(id)
                .withVertexShader("core/screenquad")
                .withFragmentShader(id)
                .withColorTargetState(target)
                .withBindGroupLayout(layout.build())
                .build();
        }

        /** False when a shader fails to compile. The game caches successful compiles. */
        public static boolean compile(RenderPipeline... pipelines) {
            for (RenderPipeline pipeline : pipelines) {
                if (RenderSystem.getCompiledPipelineNullable(pipeline) == null) return false;
            }
            return true;
        }

        public static RenderPipeline withoutDepth(RenderPipeline original) {
            return WITHOUT_DEPTH.computeIfAbsent(original, source -> {
                var states = source.getColorTargetStates().toArray(ColorTargetState[]::new);
                var snippet = new RenderPipeline.Snippet(
                    source.getShaders(), Optional.of(source.getShaderDefines()), Optional.of(source.getBindGroupLayouts()),
                    states, states.length, Optional.empty(),
                    Optional.of(source.getPolygonMode()), Optional.of(source.isCull()),
                    source.getVertexFormatBindings().toArray(VertexFormat[]::new), Optional.of(source.getPrimitiveTopology()),
                    source.pushConstantSize());
                return RenderPipeline.builder(snippet)
                    .withLocation(Identifier.fromNamespaceAndPath("thm-addon", "ghost/" + source.getLocation().getNamespace() + "/" + source.getLocation().getPath()))
                    .build();
            });
        }

        public static OitPipelineSet withoutDepth(OitPipelineSet original) {
            return original == null ? null : new OitPipelineSet(withoutDepth(original.depthBoundsPipeline()),
                withoutDepth(original.transmittancePipeline()), withoutDepth(original.accumulatePipeline()));
        }
    }

    /** Draws submitted entity features over the main target; the pass has no depth attachment. */
    public static void renderFeatures(SubmitNodeStorage queue) {
        try (var frame = mc.gameRenderer.featureRenderDispatcher().prepareFrame(queue);
             RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(() -> "THM features",
                 mc.gameRenderer.mainRenderTarget().getColorTextureView(), Optional.empty())) {
            RenderSystem.bindDefaultUniforms(pass);
            FeatureRenderDispatcher.renderAllFeatures(pass, frame);
        }
    }

    /** Draws a fullscreen pipeline; {@code uniform}, {@code source} and {@code scissor} may be null. */
    public static void drawFullscreen(CommandEncoder encoder, RenderPipeline pipeline, GpuTextureView target,
                                      String uniformName, GpuBuffer uniform, GpuTextureView source, RenderPass.RenderArea scissor) {
        try (RenderPass pass = encoder.createRenderPass(() -> "THM " + pipeline.getLocation().getPath(), target, Optional.empty())) {
            if (scissor != null) pass.enableScissor(scissor.x(), scissor.y(), scissor.width(), scissor.height());
            pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline));
            RenderSystem.bindDefaultUniforms(pass);
            if (uniform != null) pass.setUniform(uniformName, uniform);
            if (source != null) pass.setUniform("InSampler", source, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            pass.draw(3, 1, 0, 0);
        }
    }

    // =========================================================
    // Block sets — optimized, merges shared faces between adjacent blocks
    // =========================================================

    /**
     * Renders a set of blocks stored as packed longs (BlockPos.asLong).
     * Adjacent blocks in the set have their shared inner faces excluded for a cleaner hull look.
     */
    public static void renderBlockSet(Render3DEvent event, LongOpenHashSet set,
                                      Color sideColor, Color lineColor, ShapeMode shapeMode) {
        emitBlockSet(event.renderer, set, sideColor, lineColor, shapeMode);
    }

    private static void emitBlockSet(Renderer3D renderer, LongOpenHashSet set,
                                     Color sideColor, Color lineColor, ShapeMode shapeMode) {
        if (set.isEmpty()) return;
        var iter = set.longIterator();
        while (iter.hasNext()) {
            long encoded = iter.nextLong();
            int x = BlockPos.getX(encoded);
            int y = BlockPos.getY(encoded);
            int z = BlockPos.getZ(encoded);

            int excludeDir = 0;
            for (Direction side : DIRECTIONS) {
                if (set.contains(BlockPos.asLong(
                        x + side.getStepX(),
                        y + side.getStepY(),
                        z + side.getStepZ()))) {
                    excludeDir |= Dir.get(side);
                }
            }
            renderer.box(x, y, z, x + 1, y + 1, z + 1, sideColor, lineColor, shapeMode, excludeDir);
        }
    }

    /**
     * Geometry kept in GPU buffers and rebuilt only when the caller's content key changes.
     * Use for large, mostly static renders; small or per-frame changing ones are cheaper drawn directly.
     */
    public static final class CachedMesh implements AutoCloseable {
        private final Renderer3D builder = new Renderer3D(MeteorRenderPipelines.WORLD_COLORED_LINES, MeteorRenderPipelines.WORLD_COLORED);
        private final Matrix4f transform = new Matrix4f();
        private GpuBuffer lineVertices, lineIndices, triangleVertices, triangleIndices;
        private long key;
        private boolean built, building;
        // Vertex X/Z are stored relative to the camera at build time.
        private double originX, originZ;

        public boolean isCurrent(long key) {
            return built && this.key == key;
        }

        /** Starts a rebuild; emit into the returned renderer, then call {@link #draw}. */
        public Renderer3D rebuild(Render3DEvent event, long key) {
            close();
            builder.begin();
            originX = event.offsetX;
            originZ = event.offsetZ;
            this.key = key;
            building = true;
            return builder;
        }

        public void draw(Render3DEvent event) {
            if (building) upload();
            if (!built) return;
            transform.set(event.matrices.last().pose()).translate((float) (originX - event.offsetX), 0, (float) (originZ - event.offsetZ));
            draw(MeteorRenderPipelines.WORLD_COLORED_LINES, lineVertices, lineIndices);
            draw(MeteorRenderPipelines.WORLD_COLORED, triangleVertices, triangleIndices);
        }

        public void renderBlockSet(Render3DEvent event, LongOpenHashSet set, Color sideColor, Color lineColor, ShapeMode shapeMode) {
            if (set.isEmpty()) return;
            long k = blockSetKey(set, sideColor, lineColor, shapeMode);
            if (!isCurrent(k)) emitBlockSet(rebuild(event, k), set, sideColor, lineColor, shapeMode);
            draw(event);
        }

        private void upload() {
            builder.lines.end();
            builder.triangles.end();
            if (builder.lines.getIndicesCount() > 0) {
                lineVertices = builder.lines.getVertexBuffer();
                lineIndices = builder.lines.getIndexBuffer();
            }
            if (builder.triangles.getIndicesCount() > 0) {
                triangleVertices = builder.triangles.getVertexBuffer();
                triangleIndices = builder.triangles.getIndexBuffer();
            }
            building = false;
            built = true;
        }

        private void draw(RenderPipeline pipeline, GpuBuffer vertices, GpuBuffer indices) {
            if (vertices == null) return;
            MeshRenderer.begin()
                .attachments(mc.gameRenderer.mainRenderTarget())
                .pipeline(pipeline)
                .mesh(vertices.slice(), indices.slice())
                .transform(transform)
                .end();
        }

        private static long blockSetKey(LongOpenHashSet set, Color sideColor, Color lineColor, ShapeMode shapeMode) {
            long sum = 0, xor = 0;
            var iter = set.longIterator();
            while (iter.hasNext()) {
                long h = HashCommon.mix(iter.nextLong());
                sum += h;
                xor ^= Long.rotateLeft(h, 29);
            }
            long colors = ((long) sideColor.getPacked() << 32) ^ (lineColor.getPacked() & 0xFFFFFFFFL);
            return HashCommon.mix(sum ^ HashCommon.mix(xor + set.size())) ^ HashCommon.mix(colors + shapeMode.ordinal());
        }

        /** Frees the GPU buffers; the next render rebuilds them. */
        @Override
        public void close() {
            if (building) {
                builder.lines.end();
                builder.triangles.end();
                building = false;
            }
            if (lineVertices != null) lineVertices.close();
            if (lineIndices != null) lineIndices.close();
            if (triangleVertices != null) triangleVertices.close();
            if (triangleIndices != null) triangleIndices.close();
            lineVertices = lineIndices = triangleVertices = triangleIndices = null;
            built = false;
        }
    }

    // Scratch state for the helpers below; world rendering is single threaded, so sharing is fine.
    private static final LongOpenHashSet SCRATCH_SET = new LongOpenHashSet();
    private static final Color SCRATCH_SIDE = new Color();
    private static final Color SCRATCH_LINE = new Color();
    private static final BlockPos.MutableBlockPos SCRATCH_POS = new BlockPos.MutableBlockPos();

    /** Renders block positions as one hull with the shared inner faces skipped. Prefer this over a box-per-position loop. */
    public static void renderBlocks(Render3DEvent event, Iterable<BlockPos> positions,
                                    Color sideColor, Color lineColor, ShapeMode shapeMode) {
        renderBlocks(event, positions, null, sideColor, lineColor, shapeMode);
    }

    /** Same, skipping positions the filter rejects. */
    public static void renderBlocks(Render3DEvent event, Iterable<BlockPos> positions, Predicate<BlockPos> filter,
                                    Color sideColor, Color lineColor, ShapeMode shapeMode) {
        SCRATCH_SET.clear();
        for (BlockPos pos : positions) {
            if (filter == null || filter.test(pos)) SCRATCH_SET.add(pos.asLong());
        }
        renderBlockSet(event, SCRATCH_SET, sideColor, lineColor, shapeMode);
    }

    /** Renders one block with both colors faded to {@code progress} (1 = full alpha), without allocating a color per call. */
    public static void renderBlockFaded(Render3DEvent event, BlockPos pos, Color sideColor, Color lineColor,
                                        ShapeMode shapeMode, double progress) {
        event.renderer.box(pos, fadeInto(SCRATCH_SIDE, sideColor, progress), fadeInto(SCRATCH_LINE, lineColor, progress), shapeMode, 0);
    }

    private static Color fadeInto(Color dst, Color src, double progress) {
        return dst.set(src.r, src.g, src.b, (int) (src.a * progress));
    }

    /**
     * 2D background quad with the color's alpha scaled by {@code alphaFactor}, without allocating a color per call.
     * ponytail: still one draw call per quad; batching needs the caller's pass split into measure and draw halves.
     */
    public static void renderBackground2D(double x, double y, double width, double height, Color color, double alphaFactor) {
        Renderer2D.COLOR.begin();
        Renderer2D.COLOR.quad(x, y, width, height, fadeInto(SCRATCH_SIDE, color, alphaFactor));
        Renderer2D.COLOR.render();
    }

    // =========================================================
    // Single block
    // =========================================================

    public static void renderBlock(Render3DEvent event, BlockPos pos,
                                   Color sideColor, Color lineColor, ShapeMode shapeMode) {
        event.renderer.box(pos, sideColor, lineColor, shapeMode, 0);
    }

    /** A vertical color gradient using Meteor's backend-independent primitives. */
    public static void renderBlockGradient(Render3DEvent event, BlockPos pos,
                                          Color bottomFill, Color topFill, Color bottomLine, Color topLine) {
        renderBoxGradient(event, pos.getX(), pos.getY(), pos.getZ(), bottomFill, topFill, bottomLine, topLine);
    }

    /** One-block box at any position, for animated boxes. */
    public static void renderBoxGradient(Render3DEvent event, double x, double y, double z,
                                         Color bottomFill, Color topFill, Color bottomLine, Color topLine) {
        double X = x + 1, Y = y + 1, Z = z + 1;
        event.renderer.quad(x, y, z, X, y, z, X, y, Z, x, y, Z, bottomFill);
        event.renderer.quad(x, Y, z, x, Y, Z, X, Y, Z, X, Y, z, topFill);
        event.renderer.quad(x, Y, z, X, Y, z, X, y, z, x, y, z, topFill, topFill, bottomFill, bottomFill);
        event.renderer.quad(X, Y, Z, x, Y, Z, x, y, Z, X, y, Z, topFill, topFill, bottomFill, bottomFill);
        event.renderer.quad(x, Y, Z, x, Y, z, x, y, z, x, y, Z, topFill, topFill, bottomFill, bottomFill);
        event.renderer.quad(X, Y, z, X, Y, Z, X, y, Z, X, y, z, topFill, topFill, bottomFill, bottomFill);
        event.renderer.boxLines(x, y, z, X, y, Z, bottomLine, 0);
        event.renderer.boxLines(x, Y, z, X, Y, Z, topLine, 0);
        event.renderer.line(x, y, z, x, Y, z, bottomLine, topLine);
        event.renderer.line(X, y, z, X, Y, z, bottomLine, topLine);
        event.renderer.line(x, y, Z, x, Y, Z, bottomLine, topLine);
        event.renderer.line(X, y, Z, X, Y, Z, bottomLine, topLine);
    }

    /** Lines only, same color for both. */
    public static void renderBlock(Render3DEvent event, @NotNull BlockPos pos, Color color) {
        event.renderer.box(pos, color, color, ShapeMode.Lines, 0);
    }

    /** Filled sides only. */
    public static void renderBlockFilled(Render3DEvent event, BlockPos pos, Color color) {
        event.renderer.box(pos, color, color, ShapeMode.Sides, 0);
    }

    /** Lines only (alias for clarity). */
    public static void renderBlockOutline(Render3DEvent event, BlockPos pos, Color color) {
        event.renderer.box(pos, color, color, ShapeMode.Lines, 0);
    }

    // =========================================================
    // Block shapes — renders a block's actual outline shape (e.g. a sign's post + plank,
    // not a full cube) instead of approximating every block as a unit cube.
    // =========================================================

    /** Renders every box of the block's actual shape (e.g. a sign renders its post + plank, not a full cube). */
    public static void renderBlockShape(Render3DEvent event, BlockPos pos, BlockState state,
                                        Color sideColor, Color lineColor, ShapeMode shapeMode) {
        renderBlockShapeScaled(event, pos, state, 1, sideColor, lineColor, shapeMode);
    }

    /** Like {@link #renderBlockShape}, but each shape box is scaled toward its own center by {@code scale} (1.0 = full size, 0.0 = a point). Useful for mining-progress shrink effects on non-cube blocks. */
    public static void renderBlockShapeScaled(Render3DEvent event, BlockPos pos, BlockState state, double scale,
                                              Color sideColor, Color lineColor, ShapeMode shapeMode) {
        VoxelShape shape = state.getShape(mc.level, pos);
        if (shape.isEmpty()) {
            renderScaledBox(event, pos, 0, 0, 0, 1, 1, 1, scale, sideColor, lineColor, shapeMode);
            return;
        }

        shape.forAllBoxes((minX, minY, minZ, maxX, maxY, maxZ) ->
            renderScaledBox(event, pos, minX, minY, minZ, maxX, maxY, maxZ, scale, sideColor, lineColor, shapeMode));
    }

    /** Block-local box, offset to world and scaled toward its own centre (1 = full size). */
    private static void renderScaledBox(Render3DEvent event, BlockPos pos,
                                        double minX, double minY, double minZ, double maxX, double maxY, double maxZ,
                                        double scale, Color sideColor, Color lineColor, ShapeMode shapeMode) {
        double centerX = pos.getX() + (minX + maxX) / 2.0;
        double centerY = pos.getY() + (minY + maxY) / 2.0;
        double centerZ = pos.getZ() + (minZ + maxZ) / 2.0;
        double halfX = (maxX - minX) / 2.0 * scale;
        double halfY = (maxY - minY) / 2.0 * scale;
        double halfZ = (maxZ - minZ) / 2.0 * scale;

        event.renderer.box(centerX - halfX, centerY - halfY, centerZ - halfZ,
            centerX + halfX, centerY + halfY, centerZ + halfZ, sideColor, lineColor, shapeMode, 0);
    }

    // =========================================================
    // Arbitrary boxes
    // =========================================================

    public static void renderBox(Render3DEvent event,
                                 double x1, double y1, double z1,
                                 double x2, double y2, double z2,
                                 Color sideColor, Color lineColor, ShapeMode shapeMode) {
        event.renderer.box(x1, y1, z1, x2, y2, z2, sideColor, lineColor, shapeMode, 0);
    }

    public static void renderBox(Render3DEvent event, AABB box,
                                 Color sideColor, Color lineColor, ShapeMode shapeMode) {
        event.renderer.box(box, sideColor, lineColor, shapeMode, 0);
    }

    // =========================================================
    // Entity box — lerped position + RenderMode support
    // =========================================================

    /**
     * Renders an entity's bounding box with position interpolation and optional RenderMode effects.
     * Pass {@code lastInteractMs = System.currentTimeMillis()} at the moment of interaction,
     * and {@code durationMs} as the effect lifetime.
     */
    public static void renderEntity(Render3DEvent event, Entity entity,
                                    Color sideColor, Color lineColor, ShapeMode shapeMode,
                                    RenderMode mode, long lastInteractMs, int durationMs) {
        double dx = Mth.lerp(event.tickDelta, entity.xo, entity.getX()) - entity.getX();
        double dy = Mth.lerp(event.tickDelta, entity.yo, entity.getY()) - entity.getY();
        double dz = Mth.lerp(event.tickDelta, entity.zo, entity.getZ()) - entity.getZ();
        AABB box = entity.getBoundingBox();

        double grow = 0;
        if (mode == RenderMode.Shrink) {
            grow = 0.1 * (1.0 - Mth.clamp(
                (System.currentTimeMillis() - lastInteractMs) / (double) durationMs, 0.0, 1.0));
        }

        event.renderer.box(
            box.minX + dx - grow, box.minY + dy - grow, box.minZ + dz - grow,
            box.maxX + dx + grow, box.maxY + dy + grow, box.maxZ + dz + grow,
            applyRenderModeInto(SCRATCH_SIDE, sideColor, mode, lastInteractMs, durationMs),
            applyRenderModeInto(SCRATCH_LINE, lineColor, mode, lastInteractMs, durationMs),
            shapeMode, 0);
    }

    // =========================================================
    // Lines / tracers
    // =========================================================

    public static void renderLine(Render3DEvent event,
                                  double x1, double y1, double z1,
                                  double x2, double y2, double z2, Color color) {
        event.renderer.line(x1, y1, z1, x2, y2, z2, color);
    }

    /** Tracer from screen centre to the centre of a block. */
    public static void renderTracerTo(Render3DEvent event, @NotNull BlockPos pos, Color color) {
        Vec3 src = meteordevelopment.meteorclient.utils.render.RenderUtils.center;
        event.renderer.line(src.x, src.y, src.z, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, color);
    }

    /** Tracer from screen centre to an arbitrary world position. */
    public static void renderTracerToVec(Render3DEvent event, Vec3 target, Color color) {
        Vec3 src = meteordevelopment.meteorclient.utils.render.RenderUtils.center;
        event.renderer.line(src.x, src.y, src.z, target.x, target.y, target.z, color);
    }

    // =========================================================
    // ESP / visibility helpers
    // =========================================================

    public static boolean shouldRenderBox(ESPBlockData esp) {
        return switch (esp.shapeMode) {
            case Both  -> esp.lineColor.a > 0 || esp.sideColor.a > 0;
            case Lines -> esp.lineColor.a > 0;
            case Sides -> esp.sideColor.a > 0;
        };
    }

    public static boolean shouldRenderTracer(ESPBlockData esp) {
        return esp.tracer && esp.tracerColor.a > 0;
    }

    /** Returns true if anything would actually be drawn given these settings. */
    public static boolean isVisible(Color sideColor, Color lineColor, ShapeMode shapeMode) {
        return switch (shapeMode) {
            case Both  -> lineColor.a > 0 || sideColor.a > 0;
            case Lines -> lineColor.a > 0;
            case Sides -> sideColor.a > 0;
        };
    }

    // =========================================================
    // Color helpers
    // =========================================================

    /**
     * Modifies a color's alpha according to a RenderMode effect.
     * For Shrink the box itself must be expanded — see renderEntity.
     */
    public static Color applyRenderMode(Color base, RenderMode mode, long lastInteractMs, int durationMs) {
        return applyRenderModeInto(new Color(), base, mode, lastInteractMs, durationMs);
    }

    /** Same, writing into {@code dst} so a render loop doesn't allocate a color per call. */
    private static Color applyRenderModeInto(Color dst, Color base, RenderMode mode, long lastInteractMs, int durationMs) {
        return switch (mode) {
            case Solid, Shrink -> base;
            case Fade -> {
                float t = 1f - Mth.clamp(
                    (System.currentTimeMillis() - lastInteractMs) / (float) durationMs, 0f, 1f);
                yield dst.set(base.r, base.g, base.b, Math.max(0, (int) (base.a * t)));
            }
            case Pulse -> {
                double pulse = Math.sin(System.currentTimeMillis() / 200.0) * 0.5 + 0.5;
                yield dst.set(base.r, base.g, base.b, Math.max(10, (int) (base.a * pulse)));
            }
        };
    }

    /** Returns a new Color with the same RGB but a different alpha. */
    public static Color withAlpha(Color base, int alpha) {
        return new Color(base.r, base.g, base.b, alpha);
    }

    /** Linearly interpolates between two colors component-wise. */
    public static Color lerp(Color a, Color b, float t) {
        return new Color(
            (int) Mth.lerpInt(t, a.r, b.r),
            (int) Mth.lerpInt(t, a.g, b.g),
            (int) Mth.lerpInt(t, a.b, b.b),
            (int) Mth.lerpInt(t, a.a, b.a)
        );
    }

    // =========================================================
    // Persistent block set — renders until blocks are filled by the world
    // =========================================================

    /**
     * Renders a set of pending block positions with face exclusion.
     * Positions where the world already has a non-replaceable block are removed from the set —
     * so blocks stay visible until the server confirms placement, then disappear automatically.
     */
    public static void renderAndPruneBlockSet(Render3DEvent event, LongOpenHashSet set,
                                              Color sideColor, Color lineColor, ShapeMode shapeMode) {
        if (set.isEmpty() || mc.level == null) return;
        LongIterator iter = set.longIterator();
        while (iter.hasNext()) {
            long key = iter.nextLong();
            SCRATCH_POS.set(BlockPos.getX(key), BlockPos.getY(key), BlockPos.getZ(key));
            if (!mc.level.getBlockState(SCRATCH_POS).canBeReplaced()) iter.remove();
        }
        renderBlockSet(event, set, sideColor, lineColor, shapeMode);
    }

    // =========================================================
    // Ticking block (fade/shrink animation on a single block)
    // =========================================================

    /** Thin wrapper around Meteor's RenderUtils.renderTickingBlock — keeps all render calls in one place. */
    public static void renderTickingBlock(BlockPos pos, Color sideColor, Color lineColor,
                                          ShapeMode shapeMode, int excludeDir,
                                          int duration, boolean fade, boolean shrink) {
        meteordevelopment.meteorclient.utils.render.RenderUtils.renderTickingBlock(
            pos, sideColor, lineColor, shapeMode, excludeDir, duration, fade, shrink);
    }

    // =========================================================
    // TimedBlockSet — face-connected placed-block trail with auto-fade
    // =========================================================

    /**
     * Holds a set of block positions that expire over time and render with face exclusion.
     * Call {@link #add} when a block is placed, {@link #render} in a Render3DEvent handler.
     * No tick() needed — expiry is handled lazily inside render().
     */
    public static class TimedBlockSet {
        private final Long2LongOpenHashMap expiry = new Long2LongOpenHashMap();
        private final LongOpenHashSet keySet = new LongOpenHashSet();
        private final int durationMs;

        public TimedBlockSet(int durationMs) {
            this.durationMs = durationMs;
        }

        public void add(BlockPos pos) {
            long key = BlockPos.asLong(pos.getX(), pos.getY(), pos.getZ());
            expiry.put(key, System.currentTimeMillis() + durationMs);
            keySet.add(key);
        }

        /**
         * Renders the set with face exclusion.
         * Expired blocks are removed here; alpha is faded based on the oldest remaining block.
         */
        public void render(Render3DEvent event, Color sideColor, Color lineColor, ShapeMode shapeMode) {
            if (keySet.isEmpty()) return;
            long now = System.currentTimeMillis();

            // Expire old entries, track oldest remaining for fade
            long minExpiry = Long.MAX_VALUE;
            LongIterator iter = keySet.longIterator();
            while (iter.hasNext()) {
                long key = iter.nextLong();
                long exp = expiry.get(key);
                if (now >= exp) {
                    iter.remove();
                    expiry.remove(key);
                } else if (exp < minExpiry) {
                    minExpiry = exp;
                }
            }

            if (keySet.isEmpty()) return;

            float fade = Mth.clamp((minExpiry - now) / (float) durationMs, 0f, 1f);
            renderBlockSet(event, keySet,
                SCRATCH_SIDE.set(sideColor.r, sideColor.g, sideColor.b, Math.max(1, (int) (sideColor.a * fade))),
                SCRATCH_LINE.set(lineColor.r, lineColor.g, lineColor.b, Math.max(1, (int) (lineColor.a * fade))),
                shapeMode);
        }

        public void clear() {
            expiry.clear();
            keySet.clear();
        }

        public boolean isEmpty() { return keySet.isEmpty(); }
    }

    // =========================================================
    // RenderMode
    // =========================================================

    public enum RenderMode {
        Solid,
        Fade,
        Pulse,
        Shrink
    }
}
