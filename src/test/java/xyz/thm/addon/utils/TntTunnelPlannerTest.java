/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
 */

package xyz.thm.addon.utils;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import xyz.thm.addon.utils.TntTunnelPlanner.*;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class TntTunnelPlannerTest {
    @Test
    void invertedTCrossSectionPlacesThreeWideTntAndTwoHighStemWithLavaShell() {
        BlockPos tile = new BlockPos(10, 15, 20);
        CrossSection cs = TntTunnelPlanner.crossSectionFor(tile, Direction.EAST, TunnelShape.InvertedT, SegmentType.LANE);

        assertEquals(
            Set.of(new BlockPos(10, 15, 19), new BlockPos(10, 15, 20), new BlockPos(10, 15, 21)),
            new HashSet<>(cs.tntFloor())
        );
        assertEquals(
            Set.of(new BlockPos(10, 16, 20), new BlockPos(10, 17, 20)),
            new HashSet<>(cs.headroomAir())
        );
        assertTrue(cs.lavaShell().contains(new BlockPos(10, 15, 18)));
        assertTrue(cs.lavaShell().contains(new BlockPos(10, 15, 22)));
        assertTrue(cs.lavaShell().contains(new BlockPos(10, 16, 19)));
        assertTrue(cs.lavaShell().contains(new BlockPos(10, 16, 21)));
        assertTrue(cs.lavaShell().contains(new BlockPos(10, 18, 20)));
        assertTrue(cs.lavaShell().contains(new BlockPos(10, 14, 20)));

        CrossSection tower = TntTunnelPlanner.crossSectionFor(tile, Direction.EAST, TunnelShape.Tower3x1, SegmentType.LANE);
        assertEquals(List.of(tile), tower.tntFloor());
        assertEquals(2, tower.headroomAir().size());
    }

    @Test
    void buildsDeterministicLayeredZigZagIndependentOfCornerOrder() {
        BlockPos c1 = new BlockPos(0, 10, 0);
        BlockPos c2 = new BlockPos(20, 15, 10);

        List<Segment> a = TntTunnelPlanner.buildPath(c1, c2, 5, 5, PrimaryAxis.AutoLongest, LayerOrder.BottomUp);
        List<Segment> b = TntTunnelPlanner.buildPath(c2, c1, 5, 5, PrimaryAxis.AutoLongest, LayerOrder.BottomUp);
        assertEquals(a, b);

        // Layer 0 (Y=10): 3 lanes along X at Z=0,5,10 connected by 2 connectors = 5 segments.
        // Transition Y=10 -> Y=15: 1 staircase (5 steps, no backtracking onto shaft).
        // Layer 1 (Y=15): 3 lanes Z=10,5,0 + 2 connectors = 5 segments. Total = 11 segments.
        assertEquals(11, a.size());
        assertEquals(new BlockPos(0, 10, 0), a.get(0).start());
        assertEquals(new BlockPos(20, 10, 0), a.get(0).end());
        assertEquals(new BlockPos(20, 10, 0), a.get(1).start());
        assertEquals(new BlockPos(20, 10, 5), a.get(1).end());
        assertEquals(new BlockPos(20, 10, 5), a.get(2).start());
        assertEquals(new BlockPos(0, 10, 5), a.get(2).end());
        assertEquals(SegmentType.STAIRCASE, a.get(5).type());
        assertEquals(new BlockPos(20, 10, 10), a.get(5).start());
        assertEquals(new BlockPos(15, 15, 10), a.get(5).end());
        assertEquals(new BlockPos(15, 15, 10), a.get(6).start());
        assertEquals(new BlockPos(0, 15, 10), a.get(6).end());

        // Check continuity: every segment starts exactly where the previous one ended.
        for (int i = 1; i < a.size(); i++) {
            assertEquals(a.get(i - 1).end(), a.get(i).start(), "Gap at segment " + i);
        }
    }

    @Test
    void resumeLocksOntoExactZigZagPathFromAnywhere() {
        List<Segment> path = TntTunnelPlanner.buildPath(
            new BlockPos(100, 15, 200),
            new BlockPos(140, 20, 210),
            5,
            5,
            PrimaryAxis.AutoLongest,
            LayerOrder.BottomUp
        );

        // Standing mid-way along lane 1 (Z=205, X=122, Y=16 -> floor 15) resumes directly on segment 2 at step 18 (140 - 122).
        ResumeResult midLane = TntTunnelPlanner.findResumeCursor(path, new Vec3(122.5, 16.0, 205.5));
        assertNotNull(midLane);
        assertEquals(2, midLane.cursor().segmentIndex());
        assertEquals(new BlockPos(122, 15, 205), midLane.snapTile());
        assertTrue(midLane.sameLayerMatch());

        // Standing on layer 1 (Y=20, feet 21) snaps to upper layer rather than lower layer directly underneath.
        ResumeResult upperLayer = TntTunnelPlanner.findResumeCursor(path, new Vec3(112.5, 21.0, 200.5));
        assertNotNull(upperLayer);
        assertEquals(20, upperLayer.snapTile().getY());
        assertEquals(path.size() - 1, upperLayer.cursor().segmentIndex());
    }

    @Test
    void samplesExactPreviewPolylineAndUpcomingTilesForNextNBlocks() {
        List<Segment> path = TntTunnelPlanner.buildPath(
            new BlockPos(0, 15, 0),
            new BlockPos(100, 15, 10),
            5,
            5,
            PrimaryAxis.AutoLongest,
            LayerOrder.BottomUp
        );

        List<Vec3> polyline = TntTunnelPlanner.samplePreviewPolyline(path, new PathCursor(0, 50), 150.0);
        assertFalse(polyline.isEmpty());
        // Total polyline distance should equal requested 150 blocks (50 rem in lane0 + 5 conn + 95 in lane1).
        double totalDist = 0.0;
        for (int i = 1; i < polyline.size(); i++) {
            totalDist += polyline.get(i - 1).distanceTo(polyline.get(i));
        }
        assertEquals(150.0, totalDist, 1e-6);

        List<BlockPos> upcoming = TntTunnelPlanner.upcomingTiles(path, new PathCursor(0, 98), 6);
        assertEquals(6, upcoming.size());
        assertEquals(new BlockPos(98, 15, 0), upcoming.get(0));
        assertEquals(new BlockPos(100, 15, 0), upcoming.get(2));
        assertEquals(new BlockPos(100, 15, 3), upcoming.get(5));
    }

    @Test
    void supportsTopDownOrderAndSmallVerticalFallback() {
        List<Segment> topDown = TntTunnelPlanner.buildPath(
            new BlockPos(0, 10, 0),
            new BlockPos(2, 20, 2),
            5,
            5,
            PrimaryAxis.XAxis,
            LayerOrder.TopDown
        );
        assertEquals(20, topDown.getFirst().start().getY());
        assertEquals(10, topDown.getLast().end().getY());
        assertTrue(topDown.stream().anyMatch(s -> s.type() == SegmentType.VERTICAL));
    }

    @Test
    void respectsStartCornerAndFixedAxisRegardlessOfBoxProportions() {
        // Tall in Z (sizeZ=41 > sizeX=21), yet XAxis keeps tunnels strictly East/West.
        BlockPos c1 = new BlockPos(10, 10, 10);
        BlockPos c2 = new BlockPos(30, 20, 50);

        List<Segment> neTop = TntTunnelPlanner.buildPath(
            c1, c2, 5, 5, PrimaryAxis.XAxis, LayerOrder.TopDown, StartCorner.NorthEast
        );
        assertEquals(new BlockPos(30, 20, 10), neTop.getFirst().start());
        assertEquals(Direction.WEST, neTop.getFirst().direction());
        assertEquals(10, neTop.getLast().end().getY());

        List<Segment> seBottom = TntTunnelPlanner.buildPath(
            c1, c2, 5, 5, PrimaryAxis.XAxis, LayerOrder.BottomUp, StartCorner.SouthEast
        );
        assertEquals(new BlockPos(30, 10, 50), seBottom.getFirst().start());
        assertEquals(Direction.WEST, seBottom.getFirst().direction());
        assertEquals(20, seBottom.getLast().end().getY());

        // Corner1 option anchors start to corner1 even when corner1 > corner2.
        List<Segment> fromCorner1 = TntTunnelPlanner.buildPath(
            c2, c1, 5, 5, PrimaryAxis.XAxis, LayerOrder.BottomUp, StartCorner.Corner1
        );
        assertEquals(seBottom, fromCorner1);

        // Continuity across all segments and layers.
        for (List<Segment> path : List.of(neTop, seBottom)) {
            for (int i = 1; i < path.size(); i++) {
                assertEquals(path.get(i - 1).end(), path.get(i).start(), "Gap at segment " + i);
            }
        }
    }

    @Test
    void midBoxResumeKeepsLaneDirectionOnSameLaneAndFlipsOnNextLane() {
        List<Segment> path = TntTunnelPlanner.buildPath(
            new BlockPos(0, 10, 0),
            new BlockPos(40, 20, 10),
            5,
            5,
            PrimaryAxis.XAxis,
            LayerOrder.TopDown,
            StartCorner.NorthWest
        );

        // Lane 0 (top layer Y=20, Z=0) runs EAST; standing near middle of lane 0 continues EAST.
        ResumeResult onLane0 = TntTunnelPlanner.findResumeCursor(path, new Vec3(20.5, 21.0, 0.5));
        assertNotNull(onLane0);
        assertEquals(Direction.EAST, path.get(onLane0.cursor().segmentIndex()).direction());
        assertEquals(20, onLane0.snapTile().getY());

        // Lane 1 (top layer Y=20, Z=5) runs WEST; standing near middle of lane 1 continues WEST.
        ResumeResult onLane1 = TntTunnelPlanner.findResumeCursor(path, new Vec3(20.5, 21.0, 5.5));
        assertNotNull(onLane1);
        assertEquals(Direction.WEST, path.get(onLane1.cursor().segmentIndex()).direction());
        assertEquals(20, onLane1.snapTile().getY());
    }

    @Test
    void detectsOpenAirCubeWithinConfiguredRadius() {
        BlockPos center = new BlockPos(100, 60, 200);
        // Solid block 5 blocks out (outside radius=4 -> 9x9x9 box) leaves open-air true.
        BlockPos outside = center.offset(5, 0, 0);
        assertTrue(TntTunnelPlanner.isOpenAirAround(center, 4, pos -> !pos.equals(outside)));

        // Solid block 4 blocks out (inside radius=4 -> 9x9x9 box) switches open-air false.
        BlockPos inside = center.offset(-4, 4, 4);
        assertFalse(TntTunnelPlanner.isOpenAirAround(center, 4, pos -> !pos.equals(inside)));
        assertTrue(TntTunnelPlanner.isOpenAirAround(center, 3, pos -> !pos.equals(inside)));
    }
}
