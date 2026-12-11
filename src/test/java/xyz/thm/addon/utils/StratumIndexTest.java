/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.utils;

import net.minecraft.client.gui.navigation.ScreenRectangle;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;

class StratumIndexTest {
    @Test
    void matchesLinearScan() {
        Random random = new Random(42);
        for (int round = 0; round < 200; round++) {
            StratumIndex<Object> index = new StratumIndex<>();
            List<ScreenRectangle> rects = new ArrayList<>();
            List<Integer> depths = new ArrayList<>();
            for (int i = random.nextInt(400); i > 0; i--) {
                ScreenRectangle rect = random.nextInt(20) == 0 ? null : rect(random);
                int depth = random.nextInt(300);
                index.add(rect, depth);
                if (rect != null) {
                    rects.add(rect);
                    depths.add(depth);
                }
                if (!index.indexed()) continue;

                ScreenRectangle query = rect(random);
                int expected = -1;
                for (int k = 0; k < rects.size(); k++) {
                    if (rects.get(k).intersects(query)) expected = Math.max(expected, depths.get(k));
                }
                assertEquals(expected, index.highest(query), "round " + round + ", query " + query);
            }
        }
    }

    // Includes negative coordinates, cell-aligned edges, zero-sized and screen-sized rectangles.
    private static ScreenRectangle rect(Random random) {
        int x = random.nextInt(600) - 100, y = random.nextInt(600) - 100;
        if (random.nextInt(8) == 0) x = x / 32 * 32;
        return new ScreenRectangle(x, y, size(random), size(random));
    }

    private static int size(Random random) {
        return switch (random.nextInt(10)) {
            case 0 -> 0;
            case 1 -> 2000;
            default -> 1 + random.nextInt(random.nextBoolean() ? 10 : 160);
        };
    }
}
