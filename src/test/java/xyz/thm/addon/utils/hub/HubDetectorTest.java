/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.utils.hub;

import meteordevelopment.meteorclient.utils.misc.HorizontalDirection;
import org.junit.jupiter.api.Test;
import xyz.thm.addon.utils.hub.HubDetector.HighwayReport;
import xyz.thm.addon.utils.hub.HubDetector.Report;
import xyz.thm.addon.utils.hub.HubGeometry.Action;
import xyz.thm.addon.utils.hub.HubGeometry.Category;

import static org.junit.jupiter.api.Assertions.*;

class HubDetectorTest {
    private static final HubConfig EXPECTED = HubConfig.defaults();

    private static Report detect(HubTestWorld world) {
        return HubDetector.detect(world, EXPECTED, HubDetector.Options.DEFAULT);
    }

    private static HighwayReport report(Report r, HubHighway h) {
        return r.highways().get(h.ordinal());
    }

    @Test
    void cleanSquareHub() {
        Report r = detect(new HubTestWorld(100).allHighways(0, 0, 80).hub(0, 0, 20, false));
        HubConfig p = r.proposal();
        assertEquals(119, p.floorY());
        assertEquals(0, p.centerX());
        assertEquals(0, p.centerZ());
        assertEquals(20, p.hubRadius());
        assertEquals(HubConfig.Shape.Square, p.shape());
        assertTrue(r.centerXConfidence() > 0.8 && r.centerZConfidence() > 0.8, r.toString());
        assertTrue(r.radiusConfidence() > 0.8, r.toString());
        for (HubHighway h : HubHighway.values()) {
            HighwayReport hr = report(r, h);
            assertTrue(hr.found(), h.id);
            assertEquals(80, hr.builtLength(), h.id);
            assertTrue(hr.visibleLength() >= 95, h.id + " visible " + hr.visibleLength());
            assertEquals(0, hr.railingStart(), h.id);
            assertEquals(0, hr.railingLeft(), h.id);
            assertEquals(0, hr.railingRight(), h.id);
            assertTrue(p.highway(h).enabled());
            assertEquals(128, p.highway(h).length(), "length is kept");
        }
    }

    @Test
    void circleHub() {
        Report r = detect(new HubTestWorld(100).allHighways(0, 0, 70).hub(0, 0, 25, true));
        assertEquals(25, r.proposal().hubRadius());
        assertEquals(HubConfig.Shape.Circle, r.proposal().shape());
        for (HubHighway h : HubHighway.values()) {
            assertTrue(report(r, h).found(), h.id);
            assertEquals(0, report(r, h).railingStart(), h.id);
        }
    }

    @Test
    void offsetCenter() {
        Report r = detect(new HubTestWorld(100).allHighways(3, -2, 70).hub(3, -2, 18, false));
        assertEquals(3, r.proposal().centerX());
        assertEquals(-2, r.proposal().centerZ());
        assertEquals(18, r.proposal().hubRadius());
        for (HubHighway h : HubHighway.values()) assertTrue(report(r, h).found(), h.id);
        assertTrue(r.notes().isEmpty(), r.notes().toString());
    }

    @Test
    void centerFromDiagonalsOnly() {
        HubTestWorld w = new HubTestWorld(100);
        for (HorizontalDirection d : HorizontalDirection.values()) if (d.diagonal) w.highway(d, 4, 1, 70, 1);
        w.hub(4, 1, 12, false);
        Report r = detect(w);
        assertEquals(4, r.proposal().centerX());
        assertEquals(1, r.proposal().centerZ());
        assertFalse(report(r, HubHighway.PX).found());
        assertTrue(report(r, HubHighway.PXNZ).found());
    }

    @Test
    void missingHighways() {
        HubTestWorld w = new HubTestWorld(100);
        for (HorizontalDirection d : HorizontalDirection.values()) {
            if (d != HorizontalDirection.North && d != HorizontalDirection.NorthEast) w.highway(d, 0, 0, 60, 1);
        }
        w.hub(0, 0, 16, false);
        Report r = detect(w);
        assertFalse(report(r, HubHighway.NZ).found());
        assertFalse(report(r, HubHighway.PXNZ).found());
        assertFalse(r.proposal().highway(HubHighway.NZ).enabled());
        assertFalse(r.proposal().highway(HubHighway.PXNZ).enabled());
        assertTrue(r.proposal().highway(HubHighway.PZ).enabled());
        assertEquals(0, r.proposal().centerX());
        assertEquals(0, r.proposal().centerZ());
    }

    @Test
    void unloadedHighwaysStayEnabled() {
        Report r = detect(new HubTestWorld(20).allHighways(0, 0, 60).hub(0, 0, 20, false));
        for (HubHighway h : HubHighway.values()) {
            assertFalse(report(r, h).found(), h.id);
            assertTrue(r.proposal().highway(h).enabled(), h.id);
            assertEquals("not loaded outside the hub", report(r, h).note());
        }
        assertTrue(r.radiusLimitedByLoading());
    }

    @Test
    void highwaysNotFoundKeepTheirRailingStart() {
        HubConfig expected = EXPECTED.withHighway(HubHighway.PX, new HubConfig.Highway(true, 128, 6));
        Report r = HubDetector.detect(new HubTestWorld(20).allHighways(0, 0, 60).hub(0, 0, 20, false), expected,
            HubDetector.Options.DEFAULT);
        assertFalse(report(r, HubHighway.PX).found());
        assertEquals(6, r.proposal().highway(HubHighway.PX).railingStart());
    }

    @Test
    void highwaysWithoutRailingsKeepTheirRailingStart() {
        HubConfig expected = EXPECTED.withHighway(HubHighway.PX, new HubConfig.Highway(true, 128, 6));
        HubTestWorld w = new HubTestWorld(100).allHighways(0, 0, 70).hub(0, 0, 20, false);
        w.highway(HorizontalDirection.East, 0, 0, 70, 1000);
        Report r = HubDetector.detect(w, expected, HubDetector.Options.DEFAULT);
        assertTrue(report(r, HubHighway.PX).found());
        assertFalse(report(r, HubHighway.PX).railingFound());
        assertEquals(6, r.proposal().highway(HubHighway.PX).railingStart());
    }

    @Test
    void twoLoadedRowsDoNotTurnAHighwayOff() {
        Report r = detect(new HubTestWorld(22).allHighways(0, 0, 60).hub(0, 0, 20, false));
        HighwayReport px = report(r, HubHighway.PX);
        assertFalse(px.found());
        assertTrue(px.visibleLength() - px.firstStep() + 1 < 3, "rows " + px.firstStep() + ".." + px.visibleLength());
        assertTrue(r.proposal().highway(HubHighway.PX).enabled());
    }

    @Test
    void griefedHubWithJunk() {
        HubTestWorld w = new HubTestWorld(100).allHighways(0, 0, 70).hub(0, 0, 22, false).holes(0, 0, 22, 0.3, 42);
        w.set(5, 120, 5, BlockKind.SOLID);
        w.set(6, 120, 5, BlockKind.VALID);
        w.set(6, 121, 5, BlockKind.VALID);
        w.set(-4, 120, 7, BlockKind.LIQUID);
        w.set(-8, 120, -8, BlockKind.FIRE);
        w.set(40, 120, 0, BlockKind.VALID);
        w.set(41, 119, 1, BlockKind.AIR);
        Report r = detect(w);
        HubConfig p = r.proposal();
        assertEquals(119, p.floorY());
        assertEquals(0, p.centerX());
        assertEquals(0, p.centerZ());
        assertEquals(22, p.hubRadius());
        for (HubHighway h : HubHighway.values()) assertTrue(report(r, h).found(), h.id);

        HubGeometry g = new HubGeometry(p);
        assertEquals(Action.MINE, HubGeometry.action(g.classify(6, 120, 5), w.kind(6, 120, 5)));
        assertEquals(Action.MINE, HubGeometry.action(g.classify(40, 120, 0), w.kind(40, 120, 0)), "junk obsidian on the road");
        assertEquals(Action.FILL_THEN_MINE, HubGeometry.action(g.classify(-4, 120, 7), w.kind(-4, 120, 7)));
        assertEquals(Action.EXTINGUISH, HubGeometry.action(g.classify(-8, 120, -8), w.kind(-8, 120, -8)));
        assertEquals(Action.PLACE, HubGeometry.action(g.classify(41, 119, 1), w.kind(41, 119, 1)), "hole in the road");
    }

    @Test
    void holesInHighwayFloorAndRailings() {
        HubTestWorld w = new HubTestWorld(100).allHighways(0, 0, 70).hub(0, 0, 16, false);
        for (int x = 17; x <= 70; x += 3) w.set(x, 119, (x % 5) - 2, BlockKind.AIR);
        for (int x = 17; x <= 19; x++) w.set(x, 120, 3, BlockKind.AIR);
        w.set(30, 120, -3, BlockKind.AIR);
        Report r = detect(w);
        HighwayReport px = report(r, HubHighway.PX);
        assertTrue(px.found());
        assertEquals(70, px.builtLength());
        assertEquals(0, px.railingStart(), "railing holes at the hub edge stay automatic");
        HubGeometry g = new HubGeometry(r.proposal());
        assertEquals(Category.RAILING, g.classify(17, 120, 3));
        assertEquals(Action.PLACE, HubGeometry.action(g.classify(17, 120, 3), w.kind(17, 120, 3)));
        assertEquals(Action.OK, HubGeometry.action(g.classify(20, 120, 3), w.kind(20, 120, 3)));
    }

    @Test
    void railingsInsideTheHub() {
        HubTestWorld w = new HubTestWorld(100).allHighways(0, 0, 70).hub(0, 0, 20, false);
        w.highway(HorizontalDirection.East, 0, 0, 70, 12);
        w.highway(HorizontalDirection.SouthEast, 0, 0, 70, 9);
        Report r = detect(w);
        assertEquals(12, report(r, HubHighway.PX).railingStart());
        assertEquals(9, report(r, HubHighway.PXPZ).railingStart());
        assertEquals(0, report(r, HubHighway.NX).railingStart());
        HubGeometry g = new HubGeometry(r.proposal());
        assertEquals(Category.RAILING, g.classify(12, 120, 3));
        assertEquals(Category.CLEAR, g.classify(11, 120, 3));
        // Diagonal step 9 railing: u = 17, v = ±5.
        assertEquals(Category.RAILING, g.classify(11, 120, 6));
        assertEquals(Category.RAILING, g.classify(6, 120, 11));
        assertEquals(Category.CLEAR, g.classify(10, 120, 5));
    }

    @Test
    void asymmetricRailingStartUsesTheInnerSide() {
        HubTestWorld w = new HubTestWorld(100).allHighways(0, 0, 70).hub(0, 0, 20, false);
        for (int x = 10; x <= 20; x++) w.set(x, 120, -3, BlockKind.VALID);
        Report r = detect(w);
        HighwayReport px = report(r, HubHighway.PX);
        assertEquals(10, px.railingStart());
        assertEquals(10, px.railingLeft());
        assertEquals(0, px.railingRight());
        assertFalse(px.note().isEmpty());
    }

    @Test
    void floorAtAnotherHeight() {
        HubTestWorld w = new HubTestWorld(60);
        for (int dx = -15; dx <= 15; dx++) {
            for (int dz = -15; dz <= 15; dz++) {
                w.set(dx, 115, dz, BlockKind.VALID);
                for (int y = 116; y <= 119; y++) w.set(dx, y, dz, BlockKind.AIR);
            }
        }
        Report r = detect(w);
        assertEquals(115, r.proposal().floorY());
        assertEquals(15, r.proposal().hubRadius());
    }

    @Test
    void circleRingMatchesHubMembership() {
        for (int r = 0; r < 30; r++) {
            HubGeometry g = new HubGeometry(HubConfig.uniform(0, 0, 119, 4, r, HubConfig.Shape.Circle, false, 0));
            for (int dx = -35; dx <= 35; dx++) {
                for (int dz = -35; dz <= 35; dz++) {
                    assertEquals(g.inHub(dx, dz), HubDetector.circleRing(dx, dz) <= r, dx + "," + dz + " r=" + r);
                }
            }
        }
    }
}
