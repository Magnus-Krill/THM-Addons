/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.utils;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction.Axis;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class BlockSetEdgesTest {
    private static LongOpenHashSet blocks(int[]... positions) {
        LongOpenHashSet set = new LongOpenHashSet();
        for (int[] p : positions) set.add(BlockPos.asLong(p[0], p[1], p[2]));
        return set;
    }

    @Test
    void singleBlockHasFourUnitEdgesPerAxis() {
        LongOpenHashSet set = blocks(new int[]{-5, 64, -9});
        assertEquals(Map.of(
            BlockPos.asLong(-5, 64, -9), 1, BlockPos.asLong(-5, 65, -9), 1,
            BlockPos.asLong(-5, 64, -8), 1, BlockPos.asLong(-5, 65, -8), 1), RenderUtilsTHM.edgeRuns(set, Axis.X));
        assertEquals(4, RenderUtilsTHM.edgeRuns(set, Axis.Y).size());
        assertEquals(4, RenderUtilsTHM.edgeRuns(set, Axis.Z).size());
    }

    @Test
    void rowMergesIntoLongEdges() {
        LongOpenHashSet set = blocks(new int[]{-1, 0, 0}, new int[]{0, 0, 0}, new int[]{1, 0, 0});
        var along = RenderUtilsTHM.edgeRuns(set, Axis.X);
        assertEquals(4, along.size());
        along.forEach((start, length) -> {
            assertEquals(-1, BlockPos.getX(start));
            assertEquals(3, length);
        });
        // Only the two end faces keep edges across the row.
        for (Axis axis : new Axis[]{Axis.Y, Axis.Z}) {
            var across = RenderUtilsTHM.edgeRuns(set, axis);
            assertEquals(4, across.size());
            across.forEach((start, length) -> {
                assertTrue(BlockPos.getX(start) == -1 || BlockPos.getX(start) == 2);
                assertEquals(1, length);
            });
        }
    }

    @Test
    void gapsSplitRuns() {
        var runs = RenderUtilsTHM.edgeRuns(blocks(new int[]{0, 0, 0}, new int[]{2, 0, 0}), Axis.X);
        assertEquals(8, runs.size());
        runs.values().forEach(length -> assertEquals(1, length));
    }
}
