/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */







package xyz.thm.addon.shaders;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.Minecraft;
import org.lwjgl.system.MemoryStack;
import xyz.thm.addon.THMAddon;
import xyz.thm.addon.utils.RenderUtilsTHM.Pipelines;

import java.nio.ByteBuffer;

import static xyz.thm.addon.utils.RenderUtilsTHM.drawFullscreen;

// Joke "I'm high" full-frame post effect - the same Blaze3D framebuffer-post plumbing as
// BlurBackground, but it warps the whole screen with a nausea-style wave, pulses a green<->red
// tint, and double-samples so the image "melts into itself". Two full-res passes per frame: copy the framebuffer into a temp
// texture (can't sample + write the same target), then draw the distorted result back over it.
class TripBackground {
    private static final long PARAMS_SIZE = 16L; // std140: vec4(time, intensity, unused, unused)

    private static Boolean pipelinesValid;
    private static GpuBuffer paramsBuffer;

    private static GpuTexture temp;
    private static GpuTextureView tempView;
    private static int texWidth = -1, texHeight = -1;

    static boolean render(float intensity) {
        GpuDevice device = RenderSystem.getDevice();
        if (!ensurePipelines()) return false;

        RenderTarget framebuffer = Minecraft.getInstance().gameRenderer.mainRenderTarget();
        GpuTextureView mainView = framebuffer.getColorTextureView();
        if (mainView == null) return false;

        int w = framebuffer.width, h = framebuffer.height;
        if (w <= 0 || h <= 0) return false;
        ensureTexture(device, w, h);

        CommandEncoder encoder = device.createCommandEncoder();
        writeParams(encoder, (float) (System.nanoTime() / 1.0e9), intensity);

        // Pass 1: framebuffer -> temp (passthrough copy, so pass 2 has a stable source to warp).
        drawFullscreen(encoder, Pipelines.COPY, tempView, null, null, mainView, null);

        // Pass 2: warped temp -> main framebuffer.
        drawFullscreen(encoder, Pipelines.TRIP, mainView, "TripParams", paramsBuffer, tempView, null);

        return true;
    }

    private static void writeParams(CommandEncoder encoder, float time, float intensity) {
        if (paramsBuffer == null) {
            paramsBuffer = RenderSystem.getDevice().createBuffer(() -> "THM trip params", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, PARAMS_SIZE);
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer data = stack.calloc((int) PARAMS_SIZE);
            data.putFloat(0, time);
            data.putFloat(4, intensity);
            encoder.writeToBuffer(paramsBuffer.slice(), data);
        }
    }

    private static boolean ensurePipelines() {
        if (pipelinesValid == Boolean.FALSE) return false;
        pipelinesValid = Pipelines.compile(Pipelines.COPY, Pipelines.TRIP);
        if (!pipelinesValid) THMAddon.LOG.warn("[THM] 'I'm high' shaders failed to compile, disabling the effect");
        return pipelinesValid;
    }

    private static void ensureTexture(GpuDevice device, int w, int h) {
        if (temp != null && texWidth == w && texHeight == h) return;

        if (tempView != null) tempView.close();
        if (temp != null) temp.close();

        temp = device.createTexture(() -> "THM trip temp",
            GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING, GpuFormat.RGBA8_UNORM, w, h, 1, 1);
        tempView = device.createTextureView(temp);
        texWidth = w;
        texHeight = h;
    }
}
