/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.modules;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class WarpTest {
    private static final BlockPos START = new BlockPos(0, 64, 0), ENEMY = new BlockPos(3, 64, 0);
    private final Map<BlockPos, Double> blocks = new HashMap<>();

    private List<BlockPos> path(BlockPos goal, double maxTicks) {
        // Flat floor with its surface at y 64, unless a test changes it.
        return Warp.findPath(pos -> blocks.getOrDefault(pos, pos.getY() < 64 ? 1.0 : 0.0), START, Set.of(goal), maxTicks);
    }

    private void surround(double height) {
        for (Direction direction : Direction.Plane.HORIZONTAL) blocks.put(ENEMY.relative(direction), height);
    }

    @Test void hopsOverASurroundIntoTheHole() {
        surround(1);
        assertEquals(List.of(START, new BlockPos(1, 64, 0), new BlockPos(2, 65, 0), ENEMY), path(ENEMY, 36));
        surround(0.875);
        assertNotNull(path(ENEMY, 36), "ender chest surround");
    }

    @Test void dropsIntoASunkenHole() {
        BlockPos hole = ENEMY.below();
        blocks.put(hole, 0.0);
        assertEquals(hole, path(hole, 36).getLast());
    }

    @Test void refusesWhatItCannotEnterOrAfford() {
        surround(1);
        assertNull(path(ENEMY, 18), "costs more than the charge");
        blocks.put(ENEMY.above(), 1.0);
        assertNull(path(ENEMY, 100), "covered head");
        blocks.remove(ENEMY.above());
        for (Direction direction : Direction.Plane.HORIZONTAL) blocks.put(ENEMY.relative(direction).above(), 1.0);
        assertNull(path(ENEMY, 100), "two-high wall");
        surround(Warp.BLOCKED);
        for (Direction direction : Direction.Plane.HORIZONTAL) blocks.remove(ENEMY.relative(direction).above());
        assertNull(path(ENEMY, 100), "lava or fence ring");
    }

    @Test void needsHeadroomToJump() {
        surround(1);
        for (int x = -8; x <= 8; x++) for (int z = -8; z <= 8; z++) blocks.put(new BlockPos(x, 66, z), 1.0);
        assertNull(path(ENEMY, 36));
    }

    @Test void keepsClearOfCornersOnDiagonals() {
        blocks.put(new BlockPos(1, 64, 0), Warp.BLOCKED);
        blocks.put(new BlockPos(0, 64, 1), 0.0);
        List<BlockPos> path = path(new BlockPos(1, 64, 1), 36);
        assertEquals(List.of(START, new BlockPos(0, 64, 1), new BlockPos(1, 64, 1)), path);
    }
}
