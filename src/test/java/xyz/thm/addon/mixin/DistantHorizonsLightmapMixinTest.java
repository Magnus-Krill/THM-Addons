/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */







package xyz.thm.addon.mixin;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.backend.opengl.GlTexture;
import com.mojang.renderpearl.api.textures.GpuTexture;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class DistantHorizonsLightmapMixinTest {
    @Test
    void bindsAndRefreshesBlazeLightmapWithoutAnOpenGlHandle() {
        var bridge = new Bridge();
        var first = blazeTexture();
        bridge.thm$bindLightmap(first);
        assertSame(first, bridge.texture);
        assertNull(bridge.glId);

        var replacement = blazeTexture();
        bridge.thm$bindLightmap(replacement);
        assertSame(replacement, bridge.texture);
        assertNull(bridge.glId);
    }

    @Test
    void bindsBothTextureAndHandleForNativeOpenGl() {
        var bridge = new Bridge();
        var texture = new GlTexture(GpuTexture.USAGE_TEXTURE_BINDING, "lightmap", GpuFormat.RGBA8_UNORM,
            16, 16, 1, 1, 37, null) {};
        bridge.thm$bindLightmap(texture);
        assertSame(texture, bridge.texture);
        assertEquals(37, bridge.glId);
    }

    private static final class Bridge extends DistantHorizonsLightmapMixin {
        private GpuTexture texture;
        private Integer glId;

        @Override public void setLightmapGpuTexture(GpuTexture texture) { this.texture = texture; }
        @Override public void setLightmapId(int id) { glId = id; }
    }

    /** Any texture that is not a GlTexture, as on Vulkan. */
    private static GpuTexture blazeTexture() {
        return (GpuTexture) Proxy.newProxyInstance(GpuTexture.class.getClassLoader(), new Class<?>[]{GpuTexture.class},
            (proxy, method, args) -> method.getName().equals("toString") ? "lightmap" : null);
    }
}
