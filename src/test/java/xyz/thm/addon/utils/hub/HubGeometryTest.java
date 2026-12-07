/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.utils.hub;

import meteordevelopment.meteorclient.utils.misc.HorizontalDirection;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;
import xyz.thm.addon.utils.hub.HubGeometry.Action;
import xyz.thm.addon.utils.hub.HubGeometry.Category;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class HubGeometryTest {
    static final Map<HorizontalDirection, HubHighway> BY_DIRECTION = Map.of(
        HorizontalDirection.East, HubHighway.PX,
        HorizontalDirection.West, HubHighway.NX,
        HorizontalDirection.South, HubHighway.PZ,
        HorizontalDirection.North, HubHighway.NZ,
        HorizontalDirection.SouthEast, HubHighway.PXPZ,
        HorizontalDirection.NorthEast, HubHighway.PXNZ,
        HorizontalDirection.SouthWest, HubHighway.NXPZ,
        HorizontalDirection.NorthWest, HubHighway.NXNZ);

    private static HubConfig only(HubHighway h, int cx, int cz, int radius, int length) {
        HubConfig c = HubConfig.uniform(cx, cz, 119, 4, radius, HubConfig.Shape.Square, false, length);
        return c.withHighway(h, new HubConfig.Highway(true, length, 0));
    }

    @Test
    void lateralUnitsMatchHighwayBuilder() {
        for (var e : BY_DIRECTION.entrySet()) {
            HorizontalDirection d = e.getKey(), left = d.rotateLeftSkipOne();
            HubHighway h = e.getValue();
            assertEquals(d.offsetX, h.ax, h.id);
            assertEquals(d.offsetZ, h.az, h.id);
            assertEquals(left.offsetX, h.lx, h.id);
            assertEquals(left.offsetZ, h.lz, h.id);
            assertEquals(d.diagonal, h.diagonal, h.id);
        }
    }

    @Test
    void everyHighwayMatchesHighwayBuilderFootprint() {
        for (var e : BY_DIRECTION.entrySet()) {
            int cx = 7, cz = -3, length = 40;
            HubTestWorld.Footprint expected = HubTestWorld.Footprint.of(e.getKey(), cx, 120, cz, length, 4);
            HubGeometry g = new HubGeometry(only(e.getValue(), cx, cz, -1, length));
            Set<BlockPos> floor = new HashSet<>(), railing = new HashSet<>(), clear = new HashSet<>();
            g.forEach((x, y, z, c) -> {
                BlockPos p = new BlockPos(x, y, z);
                assertTrue(switch (c) {
                    case FLOOR -> floor.add(p);
                    case RAILING -> railing.add(p);
                    case CLEAR -> clear.add(p);
                    case NONE, BETWEEN -> false;
                }, "emitted twice or NONE: " + p);
            });
            String id = e.getValue().id;
            assertEquals(expected.floor, floor, id + " floor");
            assertEquals(expected.railing, railing, id + " railing");
            // Above the railings belongs to the between zone, which is off here.
            Set<BlockPos> railingColumns = new HashSet<>();
            for (BlockPos r : expected.railing) railingColumns.add(new BlockPos(r.getX(), 0, r.getZ()));
            Set<BlockPos> expectedClear = new HashSet<>();
            for (BlockPos p : expected.clear) {
                if (p.getY() <= 120 || !railingColumns.contains(new BlockPos(p.getX(), 0, p.getZ()))) expectedClear.add(p);
            }
            assertEquals(expectedClear, clear, id + " clear");
        }
    }

    @Test
    void diagonalRowsAlternateFourAndFiveBlocks() {
        HubGeometry g = new HubGeometry(only(HubHighway.PXPZ, 0, 0, -1, 3));
        // Step 1: anti-diagonals x+z=1 (4 blocks) and x+z=2 (5 blocks); railings at x-z=±5 on x+z=1.
        assertEquals(Category.FLOOR, g.classify(2, 119, -1));
        assertEquals(Category.FLOOR, g.classify(-1, 119, 2));
        assertEquals(Category.FLOOR, g.classify(3, 119, -1));
        assertEquals(Category.NONE, g.classify(3, 119, -2));
        assertEquals(Category.RAILING, g.classify(3, 120, -2));
        assertEquals(Category.RAILING, g.classify(-2, 120, 3));
        assertEquals(Category.NONE, g.classify(3, 121, -2), "above a railing, between off");
        assertEquals(Category.CLEAR, g.classify(1, 123, 1));
        assertEquals(Category.NONE, g.classify(1, 124, 1));
        assertEquals(Category.NONE, g.classify(4, 120, -2));
    }

    @Test
    void hubShapes() {
        HubGeometry square = new HubGeometry(HubConfig.uniform(0, 0, 119, 4, 10, HubConfig.Shape.Square, false, 0));
        assertTrue(square.inHub(10, 10));
        assertFalse(square.inHub(11, 0));
        HubGeometry circle = new HubGeometry(HubConfig.uniform(0, 0, 119, 4, 10, HubConfig.Shape.Circle, false, 0));
        assertTrue(circle.inHub(10, 0));
        assertTrue(circle.inHub(6, 8));
        assertFalse(circle.inHub(8, 8));
        assertEquals(Category.FLOOR, circle.classify(10, 119, 0));
        assertEquals(Category.CLEAR, circle.classify(10, 123, 0));
        assertEquals(Category.NONE, circle.classify(10, 118, 0));
        assertEquals(Category.NONE, circle.classify(11, 119, 0));
    }

    @Test
    void railingsStartAtHubEdgeOrConfiguredStep() {
        HubConfig auto = only(HubHighway.PX, 0, 0, 10, 50);
        HubGeometry g = new HubGeometry(auto);
        assertEquals(Category.CLEAR, g.classify(10, 120, 3));
        assertEquals(Category.RAILING, g.classify(11, 120, 3));
        assertEquals(Category.RAILING, g.classify(11, 120, -3));
        assertEquals(Category.NONE, g.classify(11, 119, 3), "nothing required under a railing");
        assertEquals(Category.FLOOR, g.classify(10, 119, 3), "hub plane");

        HubGeometry inside = new HubGeometry(auto.withHighway(HubHighway.PX, new HubConfig.Highway(true, 50, 6)));
        assertEquals(Category.CLEAR, inside.classify(5, 120, 3));
        assertEquals(Category.RAILING, inside.classify(6, 120, 3));
        assertEquals(Category.RAILING, inside.classify(10, 120, -3));
        assertEquals(Category.RAILING, inside.classify(50, 120, -3));
        assertEquals(Category.NONE, inside.classify(51, 120, -3));
    }

    @Test
    void disabledHighwaysAreNotMapped() {
        HubGeometry g = new HubGeometry(only(HubHighway.PX, 0, 0, 5, 30));
        assertEquals(Category.FLOOR, g.classify(20, 119, 0));
        assertEquals(Category.NONE, g.classify(-20, 119, 0));
        assertEquals(Category.FLOOR, g.classify(-5, 119, 0));
        assertEquals(HubHighway.PX, g.highwayAt(20, 3));
        assertNull(g.highwayAt(0, 0));
    }

    @Test
    void forEachInBoxMatchesFullEnumeration() {
        HubConfig c = HubConfig.uniform(2, -1, 119, 4, 12, HubConfig.Shape.Circle, true, 30);
        HubGeometry g = new HubGeometry(c);
        Set<Long> all = new HashSet<>(), box = new HashSet<>();
        g.forEach((x, y, z, cat) -> assertTrue(all.add(BlockPos.asLong(x, y, z))));
        g.forEachInBox(-1000, -1000, 1000, 1000, (x, y, z, cat) -> box.add(BlockPos.asLong(x, y, z)));
        assertEquals(all, box);
    }

    @Test
    void actions() {
        assertEquals(Action.OK, HubGeometry.action(Category.FLOOR, BlockKind.VALID));
        assertEquals(Action.PLACE, HubGeometry.action(Category.FLOOR, BlockKind.AIR));
        assertEquals(Action.PLACE, HubGeometry.action(Category.RAILING, BlockKind.LIQUID));
        assertEquals(Action.MINE_THEN_PLACE, HubGeometry.action(Category.FLOOR, BlockKind.SOLID));
        assertEquals(Action.MINE, HubGeometry.action(Category.CLEAR, BlockKind.VALID), "obsidian junk is cleared");
        assertEquals(Action.MINE, HubGeometry.action(Category.CLEAR, BlockKind.SOLID));
        assertEquals(Action.EXTINGUISH, HubGeometry.action(Category.CLEAR, BlockKind.FIRE));
        assertEquals(Action.FILL_THEN_MINE, HubGeometry.action(Category.CLEAR, BlockKind.LIQUID));
        assertEquals(Action.OK, HubGeometry.action(Category.CLEAR, BlockKind.AIR));
        assertEquals(Action.SKIP, HubGeometry.action(Category.CLEAR, BlockKind.UNBREAKABLE));
        assertEquals(Action.SKIP, HubGeometry.action(Category.FLOOR, BlockKind.UNBREAKABLE));
        assertEquals(Action.UNKNOWN, HubGeometry.action(Category.FLOOR, BlockKind.UNLOADED));
        assertEquals(Action.OK, HubGeometry.action(Category.NONE, BlockKind.SOLID));
    }
}
