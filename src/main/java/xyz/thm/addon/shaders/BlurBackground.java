/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */







package xyz.thm.addon.shaders;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.Window;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.Minecraft;
import org.lwjgl.system.MemoryStack;
import xyz.thm.addon.THMAddon;
import xyz.thm.addon.system.THMSystem;
import xyz.thm.addon.utils.RenderUtilsTHM.Pipelines;

import java.nio.ByteBuffer;

import static xyz.thm.addon.utils.RenderUtilsTHM.drawFullscreen;

// "Frosted glass" blur for just the window rectangle (not the whole shader background): copies
// that region of the already-rendered framebuffer into a small offscreen texture, runs a real
// two-pass (horizontal then vertical) box blur over it - the same technique vanilla's own menu
// blur (assets/minecraft/shaders/post/box_blur.fsh) uses, just simplified to a plain N-tap
// average instead of its bilinear-doubled sampling - then blits the result back onto the main
// framebuffer, scissored to the window rect so nothing outside it is touched.
class BlurBackground {
    private static final float MAX_RADIUS = 20f; // texels, at strength = 100
    // The shader render + both blur passes work at 1/WORK_SCALE resolution - a blurred image
    // already destroys fine detail, so downsampling before blurring and upsampling on the final
    // blit (bilinear) is the standard cost/quality tradeoff every
    // engine's blur/bloom uses; cuts the two most expensive passes' pixel count by WORK_SCALE^2.
    private static final int WORK_SCALE = 2;
    private static final int MIN_TEXTURE_SIZE = 4;
    private static final long BLUR_PARAMS_SIZE = 16L; // std140: vec4(stepX, stepY, radius, unused)
    private static final long RECT_BUFFER_SIZE = 32L; // std140: vec4 rectPixels, vec4 fbSize
    private static final long GLASS_RECT_BUFFER_SIZE = 64L;

    private static Boolean pipelinesValid;
    private static GpuBuffer blurParamsBuffer;
    private static GpuBuffer rectBuffer;
    private static GpuBuffer glassRectBuffer;

    private static GpuTexture textureA, textureB;
    private static GpuTextureView viewA, viewB;
    private static int texWidth = -1, texHeight = -1;

    private static GpuTexture scaledTexture;
    private static GpuTextureView scaledView;
    private static int scaledWidth = -1, scaledHeight = -1;
    private static RenderPipeline scaledPipeline;
    private static long lastShaderDraw;
    private static int lastShaderFps = -1;

    /**
     * Updates the background at its configured resolution and animation rate,
     * then upscales it onto the main framebuffer (bilinear). Reuses the blur pass pipeline with
     * radius = 0, which is just a passthrough sample, i.e. a plain resize.
     *
     * @return true if it drew (caller falls back to a full-resolution draw if not).
     */
    static boolean renderScaled(RenderPipeline shaderPipeline) {
        GpuDevice device = RenderSystem.getDevice();
        if (!ensurePipelines()) return false;

        RenderTarget framebuffer = Minecraft.getInstance().gameRenderer.mainRenderTarget();
        GpuTextureView mainView = framebuffer.getColorTextureView();
        if (mainView == null) return false;

        THMSystem system = THMSystem.get();
        int resolution = system == null ? 25 : system.shaderResolution.get();
        int fps = system == null ? 30 : system.shaderFps.get();
        int w = shaderDimension(framebuffer.width, resolution);
        int h = shaderDimension(framebuffer.height, resolution);
        ensureScaledTexture(device, w, h);

        long now = System.nanoTime();
        boolean changed = scaledPipeline != shaderPipeline || lastShaderFps != fps;
        if (shouldUpdateShader(now, lastShaderDraw, fps, changed)) {
            ShaderBackground.drawInto(shaderPipeline, scaledView, w, h);
            lastShaderDraw = now;
            if (changed) THMAddon.LOG.info("[THM/Menu] Background render budget; size={}x{}, animationFps={}", w, h, fps);
            scaledPipeline = shaderPipeline;
            lastShaderFps = fps;
        }

        CommandEncoder encoder = device.createCommandEncoder();
        writeBlurParams(encoder, 0f, 0f, 0f);
        drawFullscreen(encoder, Pipelines.BLUR, mainView, "BlurParams", blurParamsBuffer, scaledView, null);
        return true;
    }

    static int shaderDimension(int dimension, int percentage) {
        return Math.max(MIN_TEXTURE_SIZE, (int) ((long) dimension * Math.clamp(percentage, 25, 100) / 100));
    }

    static boolean shouldUpdateShader(long now, long lastDraw, int fps, boolean changed) {
        return changed || fps <= 0 || now - lastDraw >= 1_000_000_000L / fps;
    }

    /**
     * Blurs whatever is already rendered behind the window - the background shader, or the
     * vanilla panorama when no shader is active. (This used to re-render the active shader into
     * a window-sized texture instead of copying the framebuffer, which drew a *second*, squashed
     * copy of the shader at the window's aspect ratio rather than blurring the one on screen.)
     *
     * @param x1 x2 y1 y2 window bounds in GUI-scaled screen coordinates (same space as
     *           MainMenuFx.windowBounds).
     * @return true if it drew.
     */
    static boolean renderRegion(int strength, int x1, int y1, int x2, int y2, float cornerRadius) {
        GpuDevice device = RenderSystem.getDevice();
        if (!ensurePipelines()) return false;

        Minecraft mc = Minecraft.getInstance();
        RenderTarget framebuffer = mc.gameRenderer.mainRenderTarget();
        GpuTextureView mainView = framebuffer.getColorTextureView();
        if (mainView == null) return false;

        Window window = mc.getWindow();
        double scaleX = framebuffer.width / (double) window.getGuiScaledWidth();
        double scaleY = framebuffer.height / (double) window.getGuiScaledHeight();
        int px1 = Math.clamp((int) Math.round(x1 * scaleX), 0, framebuffer.width);
        int px2 = Math.clamp((int) Math.round(x2 * scaleX), px1, framebuffer.width);
        int py1 = Math.clamp((int) Math.round(framebuffer.height - y2 * scaleY), 0, framebuffer.height);
        int py2 = Math.clamp((int) Math.round(framebuffer.height - y1 * scaleY), py1, framebuffer.height);
        int pw = px2 - px1;
        int ph = py2 - py1;
        if (pw <= 0 || ph <= 0) return false;

        int workW = Math.max(MIN_TEXTURE_SIZE, pw / WORK_SCALE);
        int workH = Math.max(MIN_TEXTURE_SIZE, ph / WORK_SCALE);
        ensureTextures(device, workW, workH);

        float radius = Math.max(1f, strength / 100f * MAX_RADIUS);
        CommandEncoder encoder = device.createCommandEncoder();
        writeRect(encoder, px1, py1, pw, ph, framebuffer.width, framebuffer.height, cornerRadius, 0);

        // Pass 1: sample the window's region out of the main framebuffer, downscaled into A.
        drawFullscreen(encoder, Pipelines.BLUR_EXTRACT, viewA, "BlitRect", rectBuffer, mainView, null);

        // Pass 2: horizontal blur, A -> B.
        writeBlurParams(encoder, 1f / workW, 0f, radius);
        drawFullscreen(encoder, Pipelines.BLUR, viewB, "BlurParams", blurParamsBuffer, viewA, null);

        // Pass 3: vertical blur, B -> A.
        writeBlurParams(encoder, 0f, 1f / workH, radius);
        drawFullscreen(encoder, Pipelines.BLUR, viewA, "BlurParams", blurParamsBuffer, viewB, null);

        // Pass 4: blit A back onto the main framebuffer at full size, scissored to the window
        // rect - the bilinear sampler does the upscale, which is fine since it's already blurred.
        drawFullscreen(encoder, Pipelines.BLUR_BLIT, mainView, "BlitRect", rectBuffer, viewA, new RenderPass.RenderArea(px1, py1, pw, ph));

        return true;
    }

    static boolean renderGlass(ShaderBackground.GlassPane pane, float opacity, boolean captureScene) {
        GpuDevice device = RenderSystem.getDevice();
        if (!ensurePipelines()) return false;
        if (!Pipelines.compile(Pipelines.GLASS)) {
            throw new IllegalStateException("Glass shader failed to compile");
        }

        Minecraft mc = Minecraft.getInstance();
        RenderTarget framebuffer = mc.gameRenderer.mainRenderTarget();
        GpuTextureView mainView = framebuffer.getColorTextureView();
        if (mainView == null) return false;
        Window window = mc.getWindow();
        double sx = framebuffer.width / (double) window.getWidth();
        double sy = framebuffer.height / (double) window.getHeight();
        int x1 = (int) Math.round(pane.x() * sx);
        int x2 = (int) Math.round((pane.x() + pane.width()) * sx);
        int y1 = framebuffer.height - (int) Math.round((pane.y() + pane.height()) * sy);
        int y2 = framebuffer.height - (int) Math.round(pane.y() * sy);
        int left = Math.max(0, x1 - 14);
        int bottom = Math.max(0, y1 - 14);
        int right = Math.min(framebuffer.width, x2 + 14);
        int top = Math.min(framebuffer.height, y2 + 14);
        if (right <= left || top <= bottom) return false;

        CommandEncoder encoder = device.createCommandEncoder();
        if (captureScene) {
            int workW = Math.max(MIN_TEXTURE_SIZE, framebuffer.width / WORK_SCALE);
            int workH = Math.max(MIN_TEXTURE_SIZE, framebuffer.height / WORK_SCALE);
            ensureTextures(device, workW, workH);

            // Capture before Meteor flushes any pane fill or text.
            writeBlurParams(encoder, 1f / workW, 0, 3);
            drawFullscreen(encoder, Pipelines.BLUR, viewA, "BlurParams", blurParamsBuffer, mainView, null);
            writeBlurParams(encoder, 0, 1f / workH, 3);
            drawFullscreen(encoder, Pipelines.BLUR, viewB, "BlurParams", blurParamsBuffer, viewA, null);
        }

        writeGlassRect(encoder, pane, x1, y1, x2 - x1, y2 - y1, framebuffer.width, framebuffer.height,
            (float) Math.min(sx, sy), opacity, (float) (mc.mouseHandler.xpos() * sx),
            framebuffer.height - (float) (mc.mouseHandler.ypos() * sy));
        drawFullscreen(encoder, Pipelines.GLASS, mainView, "BlitRect", glassRectBuffer, viewB,
            new RenderPass.RenderArea(left, bottom, right - left, top - bottom));
        return true;
    }

    private static void writeGlassRect(CommandEncoder encoder, ShaderBackground.GlassPane pane,
                                       int x, int y, int width, int height, int frameWidth, int frameHeight,
                                       float scale, float opacity, float mouseX, float mouseY) {
        if (glassRectBuffer == null) {
            glassRectBuffer = RenderSystem.getDevice().createBuffer(() -> "THM glass material",
                GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, GLASS_RECT_BUFFER_SIZE);
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer data = stack.malloc((int) GLASS_RECT_BUFFER_SIZE);
            data.asFloatBuffer()
                .put(x).put(y).put(width).put(height)
                .put(frameWidth).put(frameHeight).put((float) pane.radius() * scale).put(opacity)
                .put(mouseX).put(mouseY).put(pane.lens()).put(0)
                .put(pane.tint().r / 255f).put(pane.tint().g / 255f).put(pane.tint().b / 255f).put(pane.tint().a / 255f);
            encoder.writeToBuffer(glassRectBuffer.slice(), data);
        }
    }

    private static void writeBlurParams(CommandEncoder encoder, float stepX, float stepY, float radius) {
        if (blurParamsBuffer == null) {
            blurParamsBuffer = RenderSystem.getDevice().createBuffer(() -> "THM blur params", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, BLUR_PARAMS_SIZE);
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer data = stack.calloc((int) BLUR_PARAMS_SIZE);
            data.putFloat(0, stepX);
            data.putFloat(4, stepY);
            data.putFloat(8, radius);
            encoder.writeToBuffer(blurParamsBuffer.slice(), data);
        }
    }

    private static void writeRect(CommandEncoder encoder, int px1, int py1, int pw, int ph, int fbWidth, int fbHeight,
                                  float radius, float opacity) {
        if (rectBuffer == null) {
            rectBuffer = RenderSystem.getDevice().createBuffer(() -> "THM blur rect", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, RECT_BUFFER_SIZE);
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer data = stack.calloc((int) RECT_BUFFER_SIZE);
            data.putFloat(0, px1);
            data.putFloat(4, py1);
            data.putFloat(8, pw);
            data.putFloat(12, ph);
            data.putFloat(16, fbWidth);
            data.putFloat(20, fbHeight);
            data.putFloat(24, radius);
            data.putFloat(28, opacity);
            encoder.writeToBuffer(rectBuffer.slice(), data);
        }
    }

    private static boolean ensurePipelines() {
        if (pipelinesValid == Boolean.FALSE) return false;
        pipelinesValid = Pipelines.compile(Pipelines.BLUR, Pipelines.BLUR_BLIT, Pipelines.BLUR_EXTRACT);
        if (!pipelinesValid) THMAddon.LOG.warn("[THM] Main-menu window blur shaders failed to compile, disabling blur");
        return pipelinesValid;
    }

    private static void ensureScaledTexture(GpuDevice device, int w, int h) {
        if (scaledTexture != null && scaledWidth == w && scaledHeight == h) return;

        if (scaledView != null) scaledView.close();
        if (scaledTexture != null) scaledTexture.close();

        scaledTexture = device.createTexture(() -> "THM shader scaled",
            GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING, GpuFormat.RGBA8_UNORM, w, h, 1, 1);
        scaledView = device.createTextureView(scaledTexture);
        scaledWidth = w;
        scaledHeight = h;
        scaledPipeline = null;
    }

    private static void ensureTextures(GpuDevice device, int w, int h) {
        if (textureA != null && texWidth == w && texHeight == h) return;

        if (viewA != null) viewA.close();
        if (viewB != null) viewB.close();
        if (textureA != null) textureA.close();
        if (textureB != null) textureB.close();

        int usage = GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING;
        textureA = device.createTexture(() -> "THM blur A", usage, GpuFormat.RGBA8_UNORM, w, h, 1, 1);
        textureB = device.createTexture(() -> "THM blur B", usage, GpuFormat.RGBA8_UNORM, w, h, 1, 1);
        viewA = device.createTextureView(textureA);
        viewB = device.createTextureView(textureB);
        texWidth = w;
        texHeight = h;
    }
}
