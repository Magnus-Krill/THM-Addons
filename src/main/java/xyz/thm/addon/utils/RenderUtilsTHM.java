/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */







package xyz.thm.addon.utils;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import it.unimi.dsi.fastutil.HashCommon;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.renderer.MeshUniforms;
import meteordevelopment.meteorclient.renderer.MeteorRenderPipelines;
import meteordevelopment.meteorclient.renderer.Renderer2D;
import meteordevelopment.meteorclient.renderer.Renderer3D;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.systems.modules.render.blockesp.ESPBlockData;
import meteordevelopment.meteorclient.utils.render.RenderUtils;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.world.Dir;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.orbit.EventPriority;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.culling.Frustum;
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
import org.lwjgl.system.MemoryStack;
import xyz.thm.addon.system.THMSystem;
import xyz.thm.addon.utils.render.WorldRenderer;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Consumer;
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
    private static final Direction.Axis[] AXES = Direction.Axis.values();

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

        /** One instance per line: both ends with their colors. */
        private static final VertexFormat LINE_FORMAT = VertexFormat.builder(1)
            .addAttribute("Start", GpuFormat.RGB32_FLOAT)
            .addAttribute("StartColor", GpuFormat.RGBA8_UNORM)
            .addAttribute("End", GpuFormat.RGB32_FLOAT)
            .addAttribute("EndColor", GpuFormat.RGBA8_UNORM)
            .build();

        /** Anti-aliased world lines with a pixel width. The depth state matches Meteor's WORLD_COLORED so both share a pass. */
        public static final RenderPipeline LINES = RenderPipeline.builder()
            .withLocation(Identifier.fromNamespaceAndPath("thm-addon", "world/lines"))
            .withVertexShader(Identifier.fromNamespaceAndPath("thm-addon", "world/lines"))
            .withFragmentShader(Identifier.fromNamespaceAndPath("thm-addon", "world/lines"))
            .withBindGroupLayout(BindGroupLayout.builder()
                .withUniform("MeshData", UniformType.UNIFORM_BUFFER)
                .withUniform("LineData", UniformType.UNIFORM_BUFFER)
                .build())
            .withVertexBinding(0, LINE_FORMAT)
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLE_STRIP)
            .withDepthStencilState(new DepthStencilState(CompareOp.ALWAYS_PASS, false))
            .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
            .withCull(false)
            .build();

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
    // Frame batch: every THM world render shares one pass
    // =========================================================

    private record Draw(GpuBufferSlice transform, GpuBufferSlice vertices, GpuBufferSlice indices, int count) {}

    private static final List<CachedMesh> QUEUED_MESHES = new ArrayList<>();
    private static final List<Draw> TRIANGLE_DRAWS = new ArrayList<>();
    private static final List<Draw> LINE_DRAWS = new ArrayList<>();
    private static final Matrix4f VIEW = new Matrix4f();
    private static final Matrix4f TRANSFORM = new Matrix4f();
    private static WorldRenderer batch;
    private static GpuBuffer lineData;
    private static float lineDataWidth, lineDataHeight, lineDataThickness;

    /** The mesh being recorded, or the batch drawn after every render handler ran. */
    private static WorldRenderer target(Render3DEvent event) {
        if (event.renderer instanceof WorldRenderer mesh) return mesh;
        if (batch == null) batch = new WorldRenderer();
        if (!batch.lines.isBuilding()) batch.begin();
        return batch;
    }

    @EventHandler(priority = EventPriority.LOWEST - 1)
    private static void drawFrame(Render3DEvent event) {
        boolean batched = batch != null && batch.lines.isBuilding();
        if (!batched && QUEUED_MESHES.isEmpty()) return;

        // Uploads and uniform writes must happen before the pass opens.
        CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
        VIEW.set(RenderSystem.getModelViewStack()).mul(event.matrices.last().pose()).translate(0, (float) -event.offsetY, 0);
        if (batched) {
            batch.end();
            int indices = batch.triangles.getIndicesCount();
            if (indices > 0 || batch.lineCount() > 0) {
                GpuBufferSlice transform = MeshUniforms.write(RenderUtils.projection, VIEW);
                if (indices > 0) TRIANGLE_DRAWS.add(new Draw(transform, batch.triangles.uploadVertexBuffer(encoder), batch.triangles.uploadIndexBuffer(encoder), indices));
                if (batch.lineCount() > 0) LINE_DRAWS.add(new Draw(transform, batch.lines.uploadVertexBuffer(encoder), null, batch.lineCount()));
            }
        }
        Frustum frustum = mc.gameRenderer.mainCamera().getCullFrustum();
        for (CachedMesh mesh : QUEUED_MESHES) mesh.addDraws(event, frustum);
        QUEUED_MESHES.clear();

        if (!LINE_DRAWS.isEmpty()) {
            if (Pipelines.compile(Pipelines.LINES)) writeLineData(encoder);
            else LINE_DRAWS.clear();
        }
        if (!TRIANGLE_DRAWS.isEmpty() || !LINE_DRAWS.isEmpty()) {
            var target = mc.gameRenderer.mainRenderTarget();
            try (RenderPass pass = encoder.createRenderPass(() -> "THM world", target.getColorTextureView(), Optional.empty(),
                target.getDepthTextureView(), OptionalDouble.empty())) {
                if (!TRIANGLE_DRAWS.isEmpty()) {
                    pass.setPipeline(RenderSystem.getCompiledPipeline(MeteorRenderPipelines.WORLD_COLORED));
                    for (Draw draw : TRIANGLE_DRAWS) {
                        pass.setUniform("MeshData", draw.transform);
                        pass.setVertexBuffer(0, draw.vertices);
                        pass.setIndexBuffer(draw.indices.buffer(), IndexType.INT);
                        pass.drawIndexed(draw.count, 1, (int) (draw.indices.offset() / IndexType.INT.bytes), 0, 0);
                    }
                }
                if (!LINE_DRAWS.isEmpty()) {
                    pass.setPipeline(RenderSystem.getCompiledPipeline(Pipelines.LINES));
                    pass.setUniform("LineData", lineData);
                    for (Draw draw : LINE_DRAWS) {
                        pass.setUniform("MeshData", draw.transform);
                        pass.setVertexBuffer(0, draw.vertices);
                        pass.draw(4, draw.count, 0, 0);
                    }
                }
            }
        }
        TRIANGLE_DRAWS.clear();
        LINE_DRAWS.clear();
    }

    private static void writeLineData(CommandEncoder encoder) {
        var target = mc.gameRenderer.mainRenderTarget();
        float thickness = THMSystem.get().lineWidth.get().floatValue();
        if (lineData == null) {
            lineData = RenderSystem.getDevice().createBuffer(() -> "THM line data", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, 16);
        } else if (lineDataWidth == target.width && lineDataHeight == target.height && lineDataThickness == thickness) return;
        lineDataWidth = target.width;
        lineDataHeight = target.height;
        lineDataThickness = thickness;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            encoder.writeToBuffer(lineData.slice(), stack.calloc(16)
                .putFloat(0, lineDataWidth).putFloat(4, lineDataHeight).putFloat(8, thickness));
        }
    }

    // =========================================================
    // Block sets: merges shared faces and edges between adjacent blocks
    // =========================================================

    /**
     * Renders a set of blocks stored as packed longs (BlockPos.asLong).
     * Adjacent blocks in the set have their shared inner faces excluded for a cleaner hull look.
     */
    public static void renderBlockSet(Render3DEvent event, LongOpenHashSet set,
                                      Color sideColor, Color lineColor, ShapeMode shapeMode) {
        emitBlockSet(target(event), set, sideColor, lineColor, shapeMode);
    }

    private static void emitBlockSet(Renderer3D renderer, LongOpenHashSet set,
                                     Color sideColor, Color lineColor, ShapeMode shapeMode) {
        if (set.isEmpty()) return;
        if (shapeMode.sides()) {
            var iter = set.longIterator();
            while (iter.hasNext()) {
                long block = iter.nextLong();
                int excludeDir = 0;
                int hidden = 0;
                for (Direction side : DIRECTIONS) {
                    if (set.contains(BlockPos.offset(block, side))) {
                        excludeDir |= Dir.get(side);
                        hidden++;
                    }
                }
                if (hidden == DIRECTIONS.length) continue;
                int x = BlockPos.getX(block), y = BlockPos.getY(block), z = BlockPos.getZ(block);
                renderer.boxSides(x, y, z, x + 1, y + 1, z + 1, sideColor, excludeDir);
            }
        }
        if (shapeMode.lines()) {
            for (Direction.Axis axis : AXES) {
                for (var run : edgeRuns(set, axis).long2IntEntrySet()) {
                    int x = BlockPos.getX(run.getLongKey()), y = BlockPos.getY(run.getLongKey()), z = BlockPos.getZ(run.getLongKey());
                    int length = run.getIntValue();
                    renderer.line(x, y, z, x + axis.choose(length, 0, 0), y + axis.choose(0, length, 0), z + axis.choose(0, 0, length), lineColor);
                }
            }
        }
    }

    /** Hull edges along {@code axis}, joined into start corner -> length. Joined lines don't overlap where blocks meet. */
    static Long2IntOpenHashMap edgeRuns(LongOpenHashSet blocks, Direction.Axis axis) {
        // The two directions across the edge.
        int ux = axis.choose(0, 1, 1), uy = axis.choose(1, 0, 0);
        int vy = axis.choose(0, 0, 1), vz = axis.choose(1, 1, 0);

        LongOpenHashSet edges = new LongOpenHashSet();
        var iter = blocks.longIterator();
        while (iter.hasNext()) {
            long block = iter.nextLong();
            for (int u = 0; u < 2; u++) {
                int du = u * 2 - 1;
                if (blocks.contains(BlockPos.offset(block, ux * du, uy * du, 0))) continue;
                for (int v = 0; v < 2; v++) {
                    int dv = v * 2 - 1;
                    if (blocks.contains(BlockPos.offset(block, 0, vy * dv, vz * dv))) continue;
                    edges.add(BlockPos.offset(block, ux * u, uy * u + vy * v, vz * v));
                }
            }
        }

        Long2IntOpenHashMap runs = new Long2IntOpenHashMap();
        int ax = axis.choose(1, 0, 0), ay = axis.choose(0, 1, 0), az = axis.choose(0, 0, 1);
        iter = edges.longIterator();
        while (iter.hasNext()) {
            long start = iter.nextLong();
            if (edges.contains(BlockPos.offset(start, -ax, -ay, -az))) continue;
            int length = 1;
            while (edges.contains(BlockPos.offset(start, ax * length, ay * length, az * length))) length++;
            runs.put(start, length);
        }
        return runs;
    }

    /**
     * Geometry kept in GPU buffers and rebuilt only when the caller's content key changes.
     * Use for large or expensive renders that don't move between frames.
     */
    public static final class CachedMesh implements AutoCloseable {
        private WorldRenderer builder;
        private GpuBuffer lineVertices, triangleVertices, triangleIndices;
        private int lineCount, indexCount;
        private AABB bounds;
        private long key;
        private boolean built;
        // Vertex X/Z are stored relative to the camera at build time.
        private double originX, originZ;

        /** Draws the mesh, running {@code emitter} first when {@code key} changed. Everything it renders lands in the mesh. */
        public void render(Render3DEvent event, long key, Consumer<Render3DEvent> emitter) {
            if (!built || this.key != key) {
                close();
                if (builder == null) builder = new WorldRenderer();
                Renderer3D renderer = event.renderer;
                event.renderer = builder;
                builder.begin();
                try {
                    emitter.accept(event);
                } finally {
                    event.renderer = renderer;
                    builder.end();
                }
                originX = event.offsetX;
                originZ = event.offsetZ;
                this.key = key;
                upload();
            }
            if (lineCount > 0 || indexCount > 0) QUEUED_MESHES.add(this);
        }

        /** Runs {@code emitter} once per client tick, so its block checks don't repeat every frame. */
        public void renderTicked(Render3DEvent event, Consumer<Render3DEvent> emitter) {
            render(event, mc.player.tickCount, emitter);
        }

        public void renderBlockSet(Render3DEvent event, LongOpenHashSet set, Color sideColor, Color lineColor, ShapeMode shapeMode) {
            if (set.isEmpty()) return;
            render(event, blockSetKey(set, sideColor, lineColor, shapeMode),
                e -> RenderUtilsTHM.renderBlockSet(e, set, sideColor, lineColor, shapeMode));
        }

        private void upload() {
            lineCount = builder.lineCount();
            indexCount = builder.triangles.getIndicesCount();
            if (lineCount > 0) lineVertices = builder.lines.getVertexBuffer();
            if (indexCount > 0) {
                triangleVertices = builder.triangles.getVertexBuffer();
                triangleIndices = builder.triangles.getIndexBuffer();
            }
            // Lines are wider than their geometry.
            bounds = lineCount > 0 || indexCount > 0 ? builder.bounds().inflate(0.5) : null;
            built = true;
        }

        private void addDraws(Render3DEvent event, Frustum frustum) {
            if (!built || bounds == null || !frustum.isVisible(bounds)) return;
            GpuBufferSlice transform = MeshUniforms.write(RenderUtils.projection,
                TRANSFORM.set(VIEW).translate((float) (originX - event.offsetX), 0, (float) (originZ - event.offsetZ)));
            if (indexCount > 0) TRIANGLE_DRAWS.add(new Draw(transform, triangleVertices.slice(), triangleIndices.slice(), indexCount));
            if (lineCount > 0) LINE_DRAWS.add(new Draw(transform, lineVertices.slice(), null, lineCount));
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
            if (lineVertices != null) lineVertices.close();
            if (triangleVertices != null) triangleVertices.close();
            if (triangleIndices != null) triangleIndices.close();
            lineVertices = triangleVertices = triangleIndices = null;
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
        target(event).box(pos, fadeInto(SCRATCH_SIDE, sideColor, progress), fadeInto(SCRATCH_LINE, lineColor, progress), shapeMode, 0);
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
        target(event).box(pos, sideColor, lineColor, shapeMode, 0);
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
        target(event).quad(x, y, z, X, y, z, X, y, Z, x, y, Z, bottomFill);
        target(event).quad(x, Y, z, x, Y, Z, X, Y, Z, X, Y, z, topFill);
        target(event).quad(x, Y, z, X, Y, z, X, y, z, x, y, z, topFill, topFill, bottomFill, bottomFill);
        target(event).quad(X, Y, Z, x, Y, Z, x, y, Z, X, y, Z, topFill, topFill, bottomFill, bottomFill);
        target(event).quad(x, Y, Z, x, Y, z, x, y, z, x, y, Z, topFill, topFill, bottomFill, bottomFill);
        target(event).quad(X, Y, z, X, Y, Z, X, y, Z, X, y, z, topFill, topFill, bottomFill, bottomFill);
        target(event).boxLines(x, y, z, X, y, Z, bottomLine, 0);
        target(event).boxLines(x, Y, z, X, Y, Z, topLine, 0);
        target(event).line(x, y, z, x, Y, z, bottomLine, topLine);
        target(event).line(X, y, z, X, Y, z, bottomLine, topLine);
        target(event).line(x, y, Z, x, Y, Z, bottomLine, topLine);
        target(event).line(X, y, Z, X, Y, Z, bottomLine, topLine);
    }

    /** Lines only, same color for both. */
    public static void renderBlock(Render3DEvent event, @NotNull BlockPos pos, Color color) {
        target(event).box(pos, color, color, ShapeMode.Lines, 0);
    }

    /** Filled sides only. */
    public static void renderBlockFilled(Render3DEvent event, BlockPos pos, Color color) {
        target(event).box(pos, color, color, ShapeMode.Sides, 0);
    }

    /** Lines only (alias for clarity). */
    public static void renderBlockOutline(Render3DEvent event, BlockPos pos, Color color) {
        target(event).box(pos, color, color, ShapeMode.Lines, 0);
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

        target(event).box(centerX - halfX, centerY - halfY, centerZ - halfZ,
            centerX + halfX, centerY + halfY, centerZ + halfZ, sideColor, lineColor, shapeMode, 0);
    }

    // =========================================================
    // Arbitrary boxes
    // =========================================================

    public static void renderBox(Render3DEvent event,
                                 double x1, double y1, double z1,
                                 double x2, double y2, double z2,
                                 Color sideColor, Color lineColor, ShapeMode shapeMode) {
        target(event).box(x1, y1, z1, x2, y2, z2, sideColor, lineColor, shapeMode, 0);
    }

    public static void renderBox(Render3DEvent event, AABB box,
                                 Color sideColor, Color lineColor, ShapeMode shapeMode) {
        target(event).box(box, sideColor, lineColor, shapeMode, 0);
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

        target(event).box(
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
        target(event).line(x1, y1, z1, x2, y2, z2, color);
    }

    /** Tracer from screen centre to the centre of a block. */
    public static void renderTracerTo(Render3DEvent event, @NotNull BlockPos pos, Color color) {
        Vec3 src = RenderUtils.center;
        target(event).line(src.x, src.y, src.z, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, color);
    }

    /** Tracer from screen centre to an arbitrary world position. */
    public static void renderTracerToVec(Render3DEvent event, Vec3 target, Color color) {
        Vec3 src = RenderUtils.center;
        target(event).line(src.x, src.y, src.z, target.x, target.y, target.z, color);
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
        RenderUtils.renderTickingBlock(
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
