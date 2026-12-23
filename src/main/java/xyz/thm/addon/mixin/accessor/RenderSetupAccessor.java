/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */







package xyz.thm.addon.mixin.accessor;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.minecraft.client.renderer.rendertype.LayeringTransform;
import net.minecraft.client.renderer.oit.OitPipelineSet;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.TextureTransform;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.Map;

@Mixin(RenderSetup.class)
public interface RenderSetupAccessor {
    @Accessor("textures") Map<String, ?> thm$getTextures();
    @Accessor("useLightmap") boolean thm$usesLightmap();
    @Accessor("useOverlay") boolean thm$usesOverlay();
    @Accessor("layeringTransform") LayeringTransform thm$getLayering();
    @Accessor("oitPipelineSet") OitPipelineSet thm$getOitPipelines();
    @Accessor("textureTransform") TextureTransform thm$getTextureTransform();
    @Accessor("outlineProperty") RenderSetup.OutlineProperty thm$getOutline();
    @Accessor("outlineTextureName") String thm$getOutlineTexture();
    @Accessor("affectsCrumbling") boolean thm$affectsCrumbling();
    @Accessor("sortOnUpload") boolean thm$sortsOnUpload();
    @Accessor("forceSolidModelPhase") boolean thm$forcesSolidPhase();

    @Invoker("<init>")
    static RenderSetup thm$create(RenderPipeline pipeline, OitPipelineSet oitPipelines, Map<String, ?> textures,
                                 boolean lightmap, boolean overlay, LayeringTransform layering,
                                 TextureTransform textureTransform, RenderSetup.OutlineProperty outline,
                                 String outlineTexture, boolean crumbling, boolean sort, boolean forceSolid) {
        throw new AssertionError();
    }

}
