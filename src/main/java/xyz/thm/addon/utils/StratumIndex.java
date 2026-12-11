/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.utils;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.gui.navigation.ScreenRectangle;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * One GUI stratum's layer chain plus a grid of every element's bounds and layer depth. Vanilla finds an
 * element's layer by walking down from the top layer and scanning each layer's elements, which turns
 * quadratic once hundreds of slightly overlapping tab rows each stack a layer higher.
 */
public final class StratumIndex<N> {
    /** Implemented by the stratum's layer nodes. */
    public interface Member {
        StratumIndex<?> thm$stratum();
    }

    private static final int MIN_INDEXED = 64;
    private static final int CELL_SHIFT = 5;
    private static final int MAX_CELLS = 64;

    private final List<N> layers = new ArrayList<>();
    private ScreenRectangle[] rects = new ScreenRectangle[16];
    private int[] depths = new int[16];
    private int size;
    private Long2ObjectOpenHashMap<IntArrayList> cells;
    // Rectangles spanning too many cells, or with no area (those can still intersect), are scanned linearly.
    private IntArrayList large;

    /** Registers the next layer up the chain and returns its depth. */
    public int addLayer(N layer) {
        layers.add(layer);
        return layers.size() - 1;
    }

    public N layer(int depth) {
        return layers.get(depth);
    }

    public void add(ScreenRectangle rect, int depth) {
        if (rect == null) return;
        if (size == rects.length) {
            rects = Arrays.copyOf(rects, size * 2);
            depths = Arrays.copyOf(depths, size * 2);
        }
        rects[size] = rect;
        depths[size] = depth;
        size++;

        if (cells != null) index(size - 1);
        else if (size == MIN_INDEXED) {
            cells = new Long2ObjectOpenHashMap<>();
            large = new IntArrayList();
            for (int i = 0; i < size; i++) index(i);
        }
    }

    /** True once lookups beat vanilla's walk. */
    public boolean indexed() {
        return cells != null;
    }

    /** Depth of the highest layer holding an element that intersects {@code bounds}, or -1. */
    public int highest(ScreenRectangle bounds) {
        int best = -1;
        if (cellCount(bounds) > MAX_CELLS) {
            for (int i = 0; i < size; i++) best = check(i, bounds, best);
            return best;
        }
        for (int k = 0; k < large.size(); k++) best = check(large.getInt(k), bounds, best);
        int x1 = (bounds.right() - 1) >> CELL_SHIFT, y1 = (bounds.bottom() - 1) >> CELL_SHIFT;
        for (int x = bounds.left() >> CELL_SHIFT; x <= x1; x++) {
            for (int y = bounds.top() >> CELL_SHIFT; y <= y1; y++) {
                IntArrayList cell = cells.get(key(x, y));
                if (cell == null) continue;
                for (int k = 0; k < cell.size(); k++) best = check(cell.getInt(k), bounds, best);
            }
        }
        return best;
    }

    private int check(int i, ScreenRectangle bounds, int best) {
        return depths[i] > best && rects[i].intersects(bounds) ? depths[i] : best;
    }

    private void index(int i) {
        ScreenRectangle rect = rects[i];
        if (cellCount(rect) > MAX_CELLS) {
            large.add(i);
            return;
        }
        int x1 = (rect.right() - 1) >> CELL_SHIFT, y1 = (rect.bottom() - 1) >> CELL_SHIFT;
        for (int x = rect.left() >> CELL_SHIFT; x <= x1; x++) {
            for (int y = rect.top() >> CELL_SHIFT; y <= y1; y++) {
                cells.computeIfAbsent(key(x, y), k -> new IntArrayList(4)).add(i);
            }
        }
    }

    private static long cellCount(ScreenRectangle rect) {
        if (rect.width() <= 0 || rect.height() <= 0) return Long.MAX_VALUE;
        long w = ((rect.right() - 1L) >> CELL_SHIFT) - (rect.left() >> CELL_SHIFT) + 1;
        long h = ((rect.bottom() - 1L) >> CELL_SHIFT) - (rect.top() >> CELL_SHIFT) + 1;
        return w * h;
    }

    private static long key(int x, int y) {
        return (long) x << 32 | y & 0xFFFFFFFFL;
    }
}
