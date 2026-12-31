/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.utils;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import xaeroplus.Globals;
import xaeroplus.feature.render.DrawFeatureFactory;
import xaeroplus.feature.render.line.Line;
import xaeroplus.util.ColorHelper;
import xyz.thm.addon.modules.AxisViewer;
import xyz.thm.addon.modules.TunnelMinerModule;

import java.util.List;

/** Check LOADED before calling anything here. */
public final class XaeroMap {
    public static final boolean LOADED = FabricLoader.getInstance().isModLoaded("xaeroplus");
    private static final String HIGHWAYS = "THMHighways";
    private static final String TUNNEL = "THMTunnel";

    private XaeroMap() {
    }

    public static void showHighways(AxisViewer viewer) {
        hideHighways();
        // The color supplier gets no dimension, so it follows the last one drawn.
        var dimension = new Object[] {Globals.getCurrentDimensionId()};
        Globals.drawManager.registry().register(DrawFeatureFactory.lines(HIGHWAYS,
            (windowX, windowZ, windowSize, level) -> {
                dimension[0] = level;
                var lines = new java.util.ArrayList<Line>();
                viewer.visitMapSegments(level, (x1, z1, x2, z2) ->
                    lines.add(new Line((int) Math.floor(x1), (int) Math.floor(z1), (int) Math.floor(x2), (int) Math.floor(z2))));
                return lines;
            },
            () -> {
                var color = viewer.mapColor(dimension[0]);
                return ColorHelper.getColor(color.r, color.g, color.b, color.a);
            },
            () -> 2,
            1000));
    }

    public static void hideHighways() {
        Globals.drawManager.registry().unregister(HIGHWAYS);
    }

    public static void showTunnel(TunnelMinerModule miner) {
        hideTunnel();
        Globals.drawManager.registry().register(DrawFeatureFactory.lines(TUNNEL,
            (windowX, windowZ, windowSize, level) -> {
                var mc = Minecraft.getInstance();
                if (mc.player == null || mc.level == null || level != mc.level.dimension()) return List.of();
                int[] p = miner.mapPath();
                return List.of(new Line(p[0], p[1], p[2], p[3]), new Line(p[2], p[3], p[4], p[5]));
            },
            () -> {
                var color = miner.mapColor();
                return ColorHelper.getColor(color.r, color.g, color.b, 255);
            },
            () -> 2,
            500));
    }

    public static void hideTunnel() {
        Globals.drawManager.registry().unregister(TUNNEL);
    }
}
