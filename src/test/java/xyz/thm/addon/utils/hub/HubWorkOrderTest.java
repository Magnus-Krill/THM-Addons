/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.utils.hub;

import org.junit.jupiter.api.Test;
import xyz.thm.addon.utils.hub.HubGeometry.Action;
import xyz.thm.addon.utils.hub.HubWorkOrder.ColumnWork;
import xyz.thm.addon.utils.hub.HubWorkOrder.Segment;
import xyz.thm.addon.utils.hub.HubWorkOrder.Skip;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class HubWorkOrderTest {
    private static final HubConfig CONFIG = HubConfig.uniform(0, 0, 119, 4, 20, HubConfig.Shape.Circle, true, 60);

    @Test
    void segmentsCoverEveryMappedColumnOnceHubFirst() {
        HubGeometry g = new HubGeometry(CONFIG);
        List<Segment> segments = HubWorkOrder.segments(g);
        assertEquals("hub", segments.getFirst().name());
        assertEquals(9, segments.size());
        assertEquals(0, HubWorkOrder.strip(HubWorkOrder.unpackZ(segments.getFirst().columns()[0])), "starts in the center strip");

        Set<Long> mapped = new HashSet<>();
        g.forEach((x, y, z, c) -> mapped.add(HubWorkOrder.pack(x, z)));
        Set<Long> ordered = new HashSet<>();
        for (Segment s : segments) for (long column : s.columns()) assertTrue(ordered.add(column), s.name() + " repeats a column");
        assertEquals(mapped, ordered);

        for (long column : segments.get(1 + HubHighway.PX.ordinal()).columns()) {
            assertFalse(g.inHubAbs(HubWorkOrder.unpackX(column), HubWorkOrder.unpackZ(column)));
        }
    }

    @Test
    void hubSnakesInStripsAndHighwaysRunOutward() {
        HubGeometry g = new HubGeometry(CONFIG);
        List<Segment> segments = HubWorkOrder.segments(g);
        List<Integer> strips = new java.util.ArrayList<>();
        int walked = 0;
        long previous = segments.getFirst().columns()[0];
        for (long column : segments.getFirst().columns()) {
            int s = HubWorkOrder.strip(HubWorkOrder.unpackZ(column));
            if (strips.isEmpty() || strips.getLast() != s) {
                assertFalse(strips.contains(s), "strip " + s + " is visited twice");
                strips.add(s);
            }
            walked += Math.abs(HubWorkOrder.unpackX(column) - HubWorkOrder.unpackX(previous));
            previous = column;
        }
        assertEquals(List.of(0, 1, 2, 3, -1, -2, -3), strips);
        // Snake: about one hub width per strip plus one return to the center.
        assertTrue(walked < 7 * 41 + 41, "walked " + walked);
        int lastU = 0;
        for (long column : segments.get(1 + HubHighway.NXPZ.ordinal()).columns()) {
            int u = HubHighway.NXPZ.along(HubWorkOrder.unpackX(column), HubWorkOrder.unpackZ(column));
            assertTrue(u >= lastU);
            lastU = u;
        }
    }

    @Test
    void columnsAreWorkedTopDown() {
        HubTestWorld w = new HubTestWorld(100).allHighways(0, 0, 60).hub(0, 0, 20, true);
        for (int y = 120; y <= 122; y++) w.set(8, y, -8, BlockKind.SOLID);
        w.set(8, 119, -8, BlockKind.AIR);
        w.set(3, 123, 3, BlockKind.UNBREAKABLE);
        w.set(3, 121, 3, BlockKind.LIQUID);
        w.set(3, 120, 3, BlockKind.FIRE);
        w.set(3, 119, 3, BlockKind.SOLID);
        HubGeometry g = new HubGeometry(CONFIG);

        ColumnWork stack = HubWorkOrder.column(g, w, 8, -8);
        assertEquals(List.of(122, 121, 120, 119), stack.targets().stream().map(HubWorkOrder.Target::y).toList());
        assertEquals(Action.PLACE, stack.targets().getLast().action(), "floor hole is placed last");
        assertTrue(stack.skips().isEmpty());

        ColumnWork mixed = HubWorkOrder.column(g, w, 3, 3);
        assertEquals(List.of(Action.FILL_THEN_MINE, Action.EXTINGUISH, Action.MINE_THEN_PLACE),
            mixed.targets().stream().map(HubWorkOrder.Target::action).toList());
        assertEquals(1, mixed.skips().get(Skip.UNBREAKABLE));

        ColumnWork railing = HubWorkOrder.column(g, w, 30, 3);
        assertTrue(railing.targets().isEmpty(), "valid railing stays");
        assertTrue(railing.skips().isEmpty());

        w.set(30, 120, 3, BlockKind.SOLID);
        assertEquals(Action.MINE_THEN_PLACE, HubWorkOrder.column(g, w, 30, 3).targets().getFirst().action(), "railing junk");
        w.set(30, 120, 3, BlockKind.AIR);
        assertEquals(Action.PLACE, HubWorkOrder.column(g, w, 30, 3).targets().getFirst().action(), "missing railing");
        assertFalse(HubWorkOrder.column(g, w, 30, 0).unloaded());
        assertTrue(HubWorkOrder.column(g, new HubTestWorld(10), 30, 0).unloaded());
    }

    @Test
    void turnedOffRepairsAreSkipped() {
        HubTestWorld w = new HubTestWorld(100).allHighways(0, 0, 60).hub(0, 0, 20, true);
        w.set(8, 119, -8, BlockKind.AIR);
        w.set(30, 120, 3, BlockKind.SOLID);
        w.set(30, 121, 2, BlockKind.LIQUID);
        HubGeometry g = new HubGeometry(CONFIG);
        ColumnWork floor = HubWorkOrder.column(g, w, 8, -8, false, true);
        assertTrue(floor.targets().isEmpty());
        assertEquals(1, floor.skips().get(Skip.NEEDS_REPAIR));
        assertEquals(1, HubWorkOrder.column(g, w, 8, -8, true, false).targets().size());
        ColumnWork railing = HubWorkOrder.column(g, w, 30, 3, true, false);
        assertTrue(railing.targets().isEmpty());
        assertEquals(1, railing.skips().get(Skip.NEEDS_REPAIR));
        assertEquals(List.of(Action.FILL_THEN_MINE), HubWorkOrder.column(g, w, 30, 2, false, false).targets().stream()
            .map(HubWorkOrder.Target::action).toList(), "liquids are filled whatever the repair settings");
    }

    @Test
    void obsidianJunkAboveTheFloorIsMined() {
        HubTestWorld w = new HubTestWorld(100).allHighways(0, 0, 60).hub(0, 0, 20, true);
        w.set(40, 121, 1, BlockKind.VALID);
        List<HubWorkOrder.Target> targets = HubWorkOrder.column(new HubGeometry(CONFIG), w, 40, 1).targets();
        assertEquals(1, targets.size());
        assertEquals(Action.MINE, targets.getFirst().action());
    }

    @Test
    void betweenStripsComeLastAndCoverTheSquareOnce() {
        HubGeometry g = new HubGeometry(CONFIG.withBetween(30));
        List<Segment> segments = HubWorkOrder.segments(g);
        assertEquals("hub", segments.getFirst().name());
        assertEquals(10, segments.size(), "hub, 8 highways, one between segment");
        for (int i = 0; i < segments.size(); i++) assertEquals(i == 9, segments.get(i).name().equals("between"));

        Set<Long> mapped = new HashSet<>();
        g.forEach((x, y, z, c) -> mapped.add(HubWorkOrder.pack(x, z)));
        Set<Long> ordered = new HashSet<>();
        for (Segment s : segments) for (long column : s.columns()) assertTrue(ordered.add(column), s.name() + " repeats a column");
        assertEquals(mapped, ordered);

        List<Integer> stripOrder = new java.util.ArrayList<>();
        for (long column : segments.get(9).columns()) {
            int x = HubWorkOrder.unpackX(column), z = HubWorkOrder.unpackZ(column);
            assertTrue(Math.max(Math.abs(x), Math.abs(z)) <= 30);
            assertTrue(g.highwayAt(x, z) == null || g.railingInBetween(x, z));
            assertFalse(g.inHubAbs(x, z));
            int strip = HubWorkOrder.strip(z);
            if (stripOrder.isEmpty() || stripOrder.getLast() != strip) stripOrder.add(strip);
        }
        assertEquals(List.of(0, 1, 2, 3, 4, -1, -2, -3, -4), stripOrder, "center strip first, then +Z, then -Z");
    }

    @Test
    void betweenJunkIsClearedButItsGroundIsLeftAlone() {
        HubTestWorld w = new HubTestWorld(100).allHighways(0, 0, 60).hub(0, 0, 20, true);
        HubGeometry g = new HubGeometry(CONFIG.withBetween(60));
        // (40, 20) is between +X and +X+Z; the test world is netherrack up to Y=123 there.
        assertNull(g.highwayAt(40, 20));
        assertEquals(HubGeometry.Category.NONE, g.classify(40, 119, 20));
        assertEquals(HubGeometry.Category.BETWEEN, g.classify(40, 120, 20));
        ColumnWork work = HubWorkOrder.column(g, w, 40, 20);
        assertEquals(List.of(123, 122, 121, 120), work.targets().stream().map(HubWorkOrder.Target::y).toList());
        assertTrue(work.skips().isEmpty());
        assertEquals(HubGeometry.Category.NONE, new HubGeometry(CONFIG).classify(40, 120, 20), "between off");
        assertEquals(HubGeometry.Category.NONE, g.classify(61, 120, 20), "outside the square");
    }

    @Test
    void betweenGroundIsMadeValidOnlyWhenAsked() {
        HubTestWorld w = new HubTestWorld(100).allHighways(0, 0, 60).hub(0, 0, 20, true);
        HubGeometry g = new HubGeometry(CONFIG.withBetween(60));
        for (int y = 120; y <= 123; y++) w.set(40, y, 20, BlockKind.AIR);
        w.set(40, 119, 20, BlockKind.LIQUID);
        assertTrue(HubWorkOrder.column(g, w, 40, 20, true, true).targets().isEmpty(), "off by default");
        assertEquals(List.of(new HubWorkOrder.Target(40, 119, 20, Action.PLACE)),
            HubWorkOrder.column(g, w, 40, 20, true, true, true).targets());
        assertEquals(Action.MINE_THEN_PLACE, HubWorkOrder.column(g, w, 41, 20, true, true, true).targets().getLast().action(),
            "netherrack ground is replaced");
        w.set(42, 119, 20, BlockKind.VALID);
        assertTrue(HubWorkOrder.column(g, w, 42, 20, true, true, true).targets().stream().noneMatch(t -> t.y() == 119),
            "obsidian ground is kept");
        assertTrue(HubWorkOrder.column(g, w, 61, 20, true, true, true).targets().isEmpty(), "outside the square");
    }

    @Test
    void mustBeValidFollowsTheRepairSettings() {
        HubGeometry g = new HubGeometry(HubConfig.uniform(0, 0, 119, 4, 5, HubConfig.Shape.Square, true, 60).withBetween(60));
        assertTrue(HubWorkOrder.mustBeValid(g, 0, 119, 0, true, false, false), "hub floor");
        assertFalse(HubWorkOrder.mustBeValid(g, 0, 119, 0, false, true, true), "floor repair off");
        assertTrue(HubWorkOrder.mustBeValid(g, 20, 120, 15, false, true, false), "railing");
        assertFalse(HubWorkOrder.mustBeValid(g, 0, 120, 0, true, true, true), "cleared space");
        assertFalse(HubWorkOrder.mustBeValid(g, 40, 119, 20, true, true, false), "between ground off");
        assertTrue(HubWorkOrder.mustBeValid(g, 40, 119, 20, false, false, true), "between ground");
        assertFalse(HubWorkOrder.mustBeValid(g, 61, 119, 20, true, true, true), "outside the square");
    }

    @Test
    void anotherRoadWinsOverARailing() {
        HubGeometry g = new HubGeometry(HubConfig.uniform(0, 0, 119, 4, 5, HubConfig.Shape.Square, true, 60));
        // +X+Z railing (v = dx - dz = 5) on the +X road; -X railing spot on the -X+Z road.
        assertEquals(HubGeometry.Category.CLEAR, g.classify(6, 120, 1));
        assertEquals(HubGeometry.Category.CLEAR, g.classify(-6, 120, 3));
        assertEquals(HubGeometry.Action.MINE, HubGeometry.action(g.classify(6, 120, 1), BlockKind.VALID));
        // Away from the overlap the railings stay.
        assertEquals(HubGeometry.Category.RAILING, g.classify(20, 120, 15));
        assertEquals(HubGeometry.Category.RAILING, g.classify(-20, 120, 3));
    }

    @Test
    void railingLinesAreKeptEvenWhenTheHubIsTooBig() {
        // Settings with hub radius 111 and -X off once had -X's railings mined as hub junk.
        HubConfig config = HubConfig.uniform(0, 0, 119, 4, 111, HubConfig.Shape.Square, true, 128)
            .withHighway(HubHighway.NX, new HubConfig.Highway(false, 128, 0));
        HubGeometry g = new HubGeometry(config);
        HubTestWorld w = new HubTestWorld(100);
        for (int[] c : new int[][] {{-100, 3}, {-100, 0}, {6, 1}}) for (int y = 121; y <= 123; y++) w.set(c[0], y, c[1], BlockKind.AIR);
        w.set(-100, 120, 3, BlockKind.VALID);
        w.set(-100, 120, 0, BlockKind.VALID);
        w.set(-100, 119, 3, BlockKind.VALID);
        w.set(-100, 119, 0, BlockKind.VALID);
        assertEquals(HubGeometry.Category.CLEAR, g.classify(-100, 120, 3));
        assertTrue(HubWorkOrder.column(g, w, -100, 3).targets().isEmpty(), "-X railing");
        assertEquals(1, HubWorkOrder.column(g, w, -100, 0).targets().size(), "-X road junk");
        w.set(6, 120, 1, BlockKind.VALID);
        w.set(6, 119, 1, BlockKind.VALID);
        assertEquals(1, HubWorkOrder.column(new HubGeometry(HubConfig.uniform(0, 0, 119, 4, 5,
            HubConfig.Shape.Square, true, 60)), w, 6, 1).targets().size(), "another road still wins");
    }

    @Test
    void railingLinesAreKeptWhenTheHubReachesPastTheHighwayLength() {
        HubConfig config = HubConfig.uniform(0, 0, 119, 4, 111, HubConfig.Shape.Square, true, 100)
            .withHighway(HubHighway.NX, new HubConfig.Highway(false, 100, 0));
        HubGeometry g = new HubGeometry(config);
        HubTestWorld w = new HubTestWorld(120);
        for (int y = 121; y <= 123; y++) w.set(-105, y, 3, BlockKind.AIR);
        w.set(-105, 120, 3, BlockKind.VALID);
        w.set(-105, 119, 3, BlockKind.VALID);
        assertEquals(HubGeometry.Category.CLEAR, g.classify(-105, 120, 3));
        assertTrue(HubWorkOrder.column(g, w, -105, 3).targets().isEmpty());
    }

    @Test
    void liquidsAreFilledWithRepairsOff() {
        HubGeometry g = new HubGeometry(HubConfig.uniform(0, 0, 119, 4, 5, HubConfig.Shape.Square, true, 60));
        HubTestWorld w = new HubTestWorld(100).allHighways(0, 0, 60).hub(0, 0, 5, false);
        w.set(20, 120, 3, BlockKind.LIQUID);
        w.set(20, 119, 1, BlockKind.LIQUID);
        assertEquals(List.of(new HubWorkOrder.Target(20, 120, 3, Action.PLACE)),
            HubWorkOrder.column(g, w, 20, 3, true, false).targets(), "railing");
        assertEquals(List.of(new HubWorkOrder.Target(20, 119, 1, Action.PLACE)),
            HubWorkOrder.column(g, w, 20, 1, false, true).targets(), "floor");
        w.set(20, 120, 3, BlockKind.AIR);
        assertTrue(HubWorkOrder.column(g, w, 20, 3, true, false).targets().isEmpty(), "a hole still waits for repairs");
    }

    @Test
    void aboveRailingsIsBetweenGround() {
        HubConfig config = HubConfig.uniform(0, 0, 119, 4, 5, HubConfig.Shape.Square, true, 60);
        HubGeometry g = new HubGeometry(config.withBetween(60));
        assertEquals(HubGeometry.Category.RAILING, g.classify(20, 120, 3));
        assertEquals(HubGeometry.Category.BETWEEN, g.classify(20, 121, 3));
        assertEquals(HubGeometry.Category.CLEAR, g.classify(20, 121, 2), "road");
        assertEquals(HubGeometry.Category.NONE, new HubGeometry(config).classify(20, 121, 3), "between off");
        List<HubWorkOrder.Segment> segments = HubWorkOrder.segments(g);
        long column = HubWorkOrder.pack(20, 3);
        for (HubWorkOrder.Segment s : segments) {
            boolean has = java.util.Arrays.stream(s.columns()).anyMatch(c -> c == column);
            if (has) assertEquals("between", s.name());
        }
        assertTrue(segments.stream().anyMatch(s -> s.name().equals("between")
            && java.util.Arrays.stream(s.columns()).anyMatch(c -> c == column)));
    }

    @Test
    void standableNeedsSupportWithTwoFreeBlocksAbove() {
        HubTestWorld w = new HubTestWorld(100);
        for (int x = -10; x <= 10; x++) for (int z = -10; z <= 10; z++) for (int y = 100; y <= 130; y++) w.set(x, y, z, BlockKind.AIR);
        HubGeometry g = new HubGeometry(CONFIG);
        w.set(0, 121, 0, BlockKind.SOLID);
        assertFalse(HubWorkOrder.standable(g, w, 0, 0), "floating junk alone");
        w.set(1, 121, 0, BlockKind.SOLID);
        assertTrue(HubWorkOrder.standable(g, w, 0, 0), "on top of neighbouring junk");
        for (int y = 122; y <= 124; y++) w.set(1, y, 0, BlockKind.SOLID);
        assertFalse(HubWorkOrder.standable(g, w, 0, 0), "neighbouring junk reaching above the clearance");
        w.set(2, 119, 2, BlockKind.VALID);
        assertTrue(HubWorkOrder.standable(g, w, 0, 0), "floor block two columns away");
        assertFalse(HubWorkOrder.standable(g, w, 5, 5));
    }

    @Test
    void groupsTargetsWithinTheSpanAndStandsInTheMiddle() {
        // Junk above both +X railings, one block apart.
        List<HubWorkOrder.Target> line = new java.util.ArrayList<>();
        for (int x = 14; x <= 40; x++) {
            line.add(new HubWorkOrder.Target(x, 123, 3, Action.MINE));
            line.add(new HubWorkOrder.Target(x, 123, -3, Action.MINE));
        }
        HubWorkOrder.Group g = HubWorkOrder.group(line, 7);
        // 3 from the center in z leaves sqrt(3.5² - 3²) = 1.8 in x -> x 14..16 around 15, 6 targets.
        assertEquals(6, g.size());
        assertEquals(15, g.x());
        assertEquals(0, g.z());
        HubWorkOrder.Group one = HubWorkOrder.group(List.of(new HubWorkOrder.Target(5, 120, 5, Action.MINE),
            new HubWorkOrder.Target(30, 120, 5, Action.MINE)), 7);
        assertEquals(1, one.size());
        assertEquals(5, one.x());
        // The bounding box diagonal fits 8, but the rounded center (3, 1) is 4.5 from (7, 3).
        assertEquals(1, HubWorkOrder.group(List.of(new HubWorkOrder.Target(0, 120, 0, Action.MINE),
            new HubWorkOrder.Target(7, 120, 3, Action.MINE)), 8).size());
    }

    @Test
    void highwaysInsideTheHubHaveNoSegment() {
        List<Segment> segments = HubWorkOrder.segments(new HubGeometry(
            HubConfig.uniform(0, 0, 119, 4, 5, HubConfig.Shape.Square, true, 3)));
        assertEquals(List.of("hub"), segments.stream().map(Segment::name).toList());
    }

    @Test
    void nearestColumnEarliestOnTies() {
        long[] columns = {HubWorkOrder.pack(10, 0), HubWorkOrder.pack(2, 0), HubWorkOrder.pack(-3, 0), HubWorkOrder.pack(0, 2)};
        // Column centers: 2.5 and -2.5 tie, so the earlier one wins; 10.5 and (0.5, 2.5) are farther.
        assertEquals(1, HubWorkOrder.nearest(columns, 4, 0, 0));
        assertEquals(0, HubWorkOrder.nearest(columns, 4, 9, 0));
        assertEquals(-1, HubWorkOrder.nearest(columns, 0, 0, 0));
    }

    @Test
    void bandsCoverEveryColumnOnceFromTheCenterOut() {
        HubGeometry g = new HubGeometry(HubConfig.uniform(0, 0, 119, 4, 5, HubConfig.Shape.Square, true, 128).withBetween(128));
        List<Segment> segments = HubWorkOrder.segments(g);
        List<Segment> bands = HubWorkOrder.bands(g, 48);
        assertEquals(List.of("0-48", "49-96", "97-144"), bands.stream().map(Segment::name).toList());
        java.util.Set<Long> seen = new java.util.HashSet<>();
        int previous = -1;
        for (int k = 0; k < bands.size(); k++) {
            int max = 0;
            for (long column : bands.get(k).columns()) {
                assertTrue(seen.add(column), "once");
                int d = Math.max(Math.abs(HubWorkOrder.unpackX(column)), Math.abs(HubWorkOrder.unpackZ(column)));
                assertTrue(d > previous && d <= 48 * (k + 1), "band " + k + " holds " + d);
                max = Math.max(max, d);
            }
            previous = max;
        }
        assertEquals(segments.stream().mapToInt(s -> s.columns().length).sum(), seen.size());
        for (Segment s : segments) {
            for (long column : s.columns()) {
                assertEquals(s.name(), HubWorkOrder.part(g, HubWorkOrder.unpackX(column), HubWorkOrder.unpackZ(column)));
            }
        }
    }

    @Test
    void summaryLines() {
        HubWorkOrder.Summary s = new HubWorkOrder.Summary();
        s.cleared("hub", Action.MINE);
        s.cleared("hub", Action.EXTINGUISH);
        s.cleared("hub", Action.MINE_THEN_PLACE);
        s.cleared("hub", Action.PLACE);
        s.cleared("+X", Action.FILL_THEN_MINE);
        s.skip("hub", Skip.LIQUID, 2);
        s.skip("+X", Skip.UNREACHABLE, 1);
        s.skip("+X", Skip.UNREACHABLE, 0);
        assertEquals(3, s.cleared());
        assertEquals(1, s.repaired());
        assertEquals(3, s.skipped());
        assertEquals(List.of(
            "Cleared 3, repaired 1, skipped 3.",
            "hub: mined 2, fires 1, repaired 1, liquids filled 0, 2 skipped (liquid kept flowing back)",
            "+X: mined 0, fires 0, repaired 0, liquids filled 1, 1 skipped (unreachable)"), s.lines(List.of("hub", "+X", "-X")));
    }
}
