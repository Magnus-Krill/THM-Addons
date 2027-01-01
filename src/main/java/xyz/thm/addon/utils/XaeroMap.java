/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.utils;

import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.render.color.Color;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import xaeroplus.Globals;
import xaeroplus.feature.render.DrawFeatureFactory;
import xaeroplus.feature.render.line.Line;
import xaeroplus.util.ColorHelper;

import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

/** XaeroPlus map lines, kept in memory only. Segments are {x1, z1, x2, z2}. Check LOADED first. */
public final class XaeroMap {
    public static final boolean LOADED = FabricLoader.getInstance().isModLoaded("xaeroplus");

    private XaeroMap() {
    }

    /** Draws the segments of whichever dimension the map shows, or removes them when off. */
    public static void set(String id, boolean on, Function<ResourceKey<Level>, List<int[]>> segments,
                           Function<ResourceKey<Level>, Color> color) {
        var registry = Globals.drawManager.registry();
        registry.unregister(id);
        if (!on) return;
        // The color supplier gets no dimension, so it follows the last one drawn.
        @SuppressWarnings("unchecked")
        ResourceKey<Level>[] dimension = new ResourceKey[] {Globals.getCurrentDimensionId()};
        registry.register(DrawFeatureFactory.lines(id,
            (windowX, windowZ, windowSize, level) -> {
                dimension[0] = level;
                return segments.apply(level).stream().map(s -> new Line(s[0], s[1], s[2], s[3])).toList();
            },
            () -> {
                var c = color.apply(dimension[0]);
                return ColorHelper.getColor(c.r, c.g, c.b, 255);
            },
            () -> 2,
            500));
    }

    /** Like {@link #set}, for an active module's segments in the player's dimension. */
    public static void setLive(Module module, String id, boolean on, Supplier<List<int[]>> segments, Supplier<Color> color) {
        set(id, on, level -> {
            var mc = Minecraft.getInstance();
            return module.isActive() && mc.player != null && mc.level != null && level == mc.level.dimension() ? segments.get() : List.of();
        }, level -> color.get());
    }
}
