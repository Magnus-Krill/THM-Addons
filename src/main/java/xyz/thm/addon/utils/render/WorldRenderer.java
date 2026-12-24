/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.utils.render;

import meteordevelopment.meteorclient.renderer.MeteorRenderPipelines;
import meteordevelopment.meteorclient.renderer.Renderer3D;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.world.Dir;
import net.minecraft.world.phys.AABB;
import xyz.thm.addon.utils.RenderUtilsTHM;

/** Emits each line as one instance for {@link RenderUtilsTHM.Pipelines#LINES}. Draw it through {@link RenderUtilsTHM} only. */
public final class WorldRenderer extends Renderer3D {
    private int lineCount;
    private double minX, minY, minZ, maxX, maxY, maxZ;

    public WorldRenderer() {
        super(RenderUtilsTHM.Pipelines.LINES, MeteorRenderPipelines.WORLD_COLORED);
    }

    @Override
    public void begin() {
        super.begin();
        lineCount = 0;
        minX = minY = minZ = Double.POSITIVE_INFINITY;
        maxX = maxY = maxZ = Double.NEGATIVE_INFINITY;
    }

    public void end() {
        lines.end();
        triangles.end();
    }

    public int lineCount() {
        return lineCount;
    }

    /** World bounds of everything emitted since {@link #begin}. Only valid when something was. */
    public AABB bounds() {
        return new AABB(minX, minY, minZ, maxX, maxY, maxZ);
    }

    @Override
    public void line(double x1, double y1, double z1, double x2, double y2, double z2, Color color1, Color color2) {
        lines.ensureCapacity(1, 0);
        lines.vec3(x1, y1, z1).color(color1).vec3(x2, y2, z2).color(color2).next();
        lineCount++;
        include(x1, y1, z1);
        include(x2, y2, z2);
    }

    @Override
    public void boxLines(double x1, double y1, double z1, double x2, double y2, double z2, Color color, int excludeDir) {
        boolean west = Dir.isNot(excludeDir, Dir.WEST), east = Dir.isNot(excludeDir, Dir.EAST);
        boolean north = Dir.isNot(excludeDir, Dir.NORTH), south = Dir.isNot(excludeDir, Dir.SOUTH);
        boolean down = Dir.isNot(excludeDir, Dir.DOWN), up = Dir.isNot(excludeDir, Dir.UP);

        if (west && north) line(x1, y1, z1, x1, y2, z1, color);
        if (west && south) line(x1, y1, z2, x1, y2, z2, color);
        if (east && north) line(x2, y1, z1, x2, y2, z1, color);
        if (east && south) line(x2, y1, z2, x2, y2, z2, color);

        if (west && down) line(x1, y1, z1, x1, y1, z2, color);
        if (east && down) line(x2, y1, z1, x2, y1, z2, color);
        if (north && down) line(x1, y1, z1, x2, y1, z1, color);
        if (south && down) line(x1, y1, z2, x2, y1, z2, color);

        if (west && up) line(x1, y2, z1, x1, y2, z2, color);
        if (east && up) line(x2, y2, z1, x2, y2, z2, color);
        if (north && up) line(x1, y2, z1, x2, y2, z1, color);
        if (south && up) line(x1, y2, z2, x2, y2, z2, color);
    }

    @Override
    public void side(double x1, double y1, double z1, double x2, double y2, double z2, double x3, double y3, double z3,
                     double x4, double y4, double z4, Color sideColor, Color lineColor, ShapeMode mode) {
        if (mode.lines()) {
            line(x1, y1, z1, x2, y2, z2, lineColor);
            line(x2, y2, z2, x3, y3, z3, lineColor);
            line(x3, y3, z3, x4, y4, z4, lineColor);
            line(x4, y4, z4, x1, y1, z1, lineColor);
        }
        if (mode.sides()) quad(x1, y1, z1, x2, y2, z2, x3, y3, z3, x4, y4, z4, sideColor);
    }

    @Override
    public void quad(double x1, double y1, double z1, double x2, double y2, double z2, double x3, double y3, double z3,
                     double x4, double y4, double z4, Color topLeft, Color topRight, Color bottomRight, Color bottomLeft) {
        super.quad(x1, y1, z1, x2, y2, z2, x3, y3, z3, x4, y4, z4, topLeft, topRight, bottomRight, bottomLeft);
        include(x1, y1, z1);
        include(x2, y2, z2);
        include(x3, y3, z3);
        include(x4, y4, z4);
    }

    @Override
    public void boxSides(double x1, double y1, double z1, double x2, double y2, double z2, Color color, int excludeDir) {
        super.boxSides(x1, y1, z1, x2, y2, z2, color, excludeDir);
        include(x1, y1, z1);
        include(x2, y2, z2);
    }

    private void include(double x, double y, double z) {
        minX = Math.min(minX, x);
        minY = Math.min(minY, y);
        minZ = Math.min(minZ, z);
        maxX = Math.max(maxX, x);
        maxY = Math.max(maxY, y);
        maxZ = Math.max(maxZ, z);
    }
}
