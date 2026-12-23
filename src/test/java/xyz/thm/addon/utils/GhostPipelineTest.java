/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */







package xyz.thm.addon.utils;

import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import org.junit.jupiter.api.Test;
import xyz.thm.addon.utils.render.GhostRenderer;

import static org.junit.jupiter.api.Assertions.*;

class GhostPipelineTest {
    @Test
    void disablesDepthAndPreservesShaderBindingsAndColorState() {
        RenderPipeline original = RenderPipeline.builder()
            .withLocation("test/ghost")
            .withVertexShader("test/entity")
            .withFragmentShader("test/entity")
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            .withBindGroupLayout(BindGroupLayout.builder().withUniform("Sampler0", UniformType.COMBINED_IMAGE_SAMPLER).build())
            .withColorTargetState(ColorTargetState.DEFAULT)
            .withShaderDefine("ALPHA_CUTOUT", 0.1f)
            .withDepthStencilState(DepthStencilState.DEFAULT)
            .withCull(false)
            .build();

        RenderPipeline ghost = RenderUtilsTHM.Pipelines.withoutDepth(original);
        assertNull(ghost.getDepthStencilState());
        assertEquals(DepthStencilState.DEFAULT, original.getDepthStencilState());
        assertEquals(original.getShaders(), ghost.getShaders());
        assertEquals(original.getShaderDefines(), ghost.getShaderDefines());
        assertEquals(original.getBindGroupLayouts(), ghost.getBindGroupLayouts());
        assertEquals(original.getColorTargetStates(), ghost.getColorTargetStates());
        assertEquals(original.getVertexFormatBindings(), ghost.getVertexFormatBindings());
        assertEquals(original.getPrimitiveTopology(), ghost.getPrimitiveTopology());
        assertFalse(ghost.isCull());
        assertSame(ghost, RenderUtilsTHM.Pipelines.withoutDepth(original));
        assertSame(original, GhostRenderer.pipeline(original));
    }
}
