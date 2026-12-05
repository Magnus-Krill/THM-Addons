/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
 */

package xyz.thm.addon.utils;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import xyz.thm.addon.settings.DescribedOption;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;

/**
 * Deterministic 3D cuboidal zig-zag planner, cross-section geometry, cursor resume projection,
 * and O(segments) path preview generator for TNT tunneling.
 */
public final class TntTunnelPlanner {
    private TntTunnelPlanner() {}

    public enum TunnelShape implements DescribedOption {
        /** Inverted T: 3-wide TNT bed on floor (y+0) with 2-high 1-wide walking space above center (y+1, y+2). */
        InvertedT,
        /** Classic 1x3 tower: 1 TNT block on floor (y+0) with 2-high walking space above (y+1, y+2). */
        Tower3x1;

        @Override
        public String description() {
            return switch (this) {
                case InvertedT -> "3-wide TNT bed below with 2-high 1-wide walking space.";
                case Tower3x1 -> "1-wide TNT floor block with 2-high walking space above.";
            };
        }
    }

    public enum PrimaryAxis implements DescribedOption {
        AutoLongest,
        XAxis,
        ZAxis;

        @Override
        public String description() {
            return switch (this) {
                case AutoLongest -> "Run tunnels along the longest horizontal box side.";
                case XAxis -> "Run tunnels east/west along X and step along Z.";
                case ZAxis -> "Run tunnels south/north along Z and step along X.";
            };
        }
    }

    public enum LayerOrder implements DescribedOption {
        BottomUp,
        TopDown;

        @Override
        public String description() {
            return switch (this) {
                case BottomUp -> "Dig lower Y layers first and climb layer by layer.";
                case TopDown -> "Dig upper Y layers first and descend layer by layer.";
            };
        }
    }

    public enum StartCorner implements DescribedOption {
        NorthWest,
        NorthEast,
        SouthWest,
        SouthEast,
        Corner1;

        @Override
        public String description() {
            return switch (this) {
                case NorthWest -> "Start zig-zag from the North-West corner.";
                case NorthEast -> "Start zig-zag from the North-East corner.";
                case SouthWest -> "Start zig-zag from the South-West corner.";
                case SouthEast -> "Start zig-zag from the South-East corner.";
                case Corner1 -> "Start zig-zag from the corner nearest to Corner 1.";
            };
        }
    }

    public enum SegmentType {
        LANE,
        CONNECTOR,
        STAIRCASE,
        VERTICAL;

        public boolean isVerticalTransition() {
            return this == STAIRCASE || this == VERTICAL;
        }
    }

    public record Bounds(int minX, int maxX, int minY, int maxY, int minZ, int maxZ) {
        public static Bounds of(BlockPos a, BlockPos b) {
            return new Bounds(
                Math.min(a.getX(), b.getX()),
                Math.max(a.getX(), b.getX()),
                Math.min(a.getY(), b.getY()),
                Math.max(a.getY(), b.getY()),
                Math.min(a.getZ(), b.getZ()),
                Math.max(a.getZ(), b.getZ())
            );
        }

        public int sizeX() {
            return maxX - minX + 1;
        }

        public int sizeY() {
            return maxY - minY + 1;
        }

        public int sizeZ() {
            return maxZ - minZ + 1;
        }
    }

    /**
     * One deterministic straight segment (horizontal lane/connector, 1:1 staircase, or vertical shaft)
     * in floor-coordinate space ({@code y} = floor TNT bed level; player stands at {@code y + 1}).
     */
    public record Segment(
        int index,
        int layerIndex,
        SegmentType type,
        Direction direction,
        BlockPos start,
        BlockPos end,
        int steps
    ) {
        public BlockPos tileAt(int step) {
            int clamped = Mth.clamp(step, 0, steps);
            if (steps == 0) return start;
            return switch (type) {
                case LANE, CONNECTOR -> start.relative(direction, clamped);
                case STAIRCASE -> {
                    int dy = Integer.compare(end.getY(), start.getY()) * clamped;
                    yield start.relative(direction, clamped).offset(0, dy, 0);
                }
                case VERTICAL -> {
                    int dy = Integer.compare(end.getY(), start.getY()) * clamped;
                    yield start.offset(0, dy, 0);
                }
            };
        }
    }

    public record PathCursor(int segmentIndex, int stepOffset) {}

    public record ResumeResult(PathCursor cursor, BlockPos snapTile, double distanceSquared, boolean sameLayerMatch) {}

    public record CrossSection(
        List<BlockPos> tntFloor,
        List<BlockPos> headroomAir,
        List<BlockPos> lavaShell,
        List<BlockPos> subfloorSupport
    ) {}

    public static Direction.Axis resolvePrimaryAxis(Bounds bounds, PrimaryAxis mode) {
        return switch (mode) {
            case XAxis -> Direction.Axis.X;
            case ZAxis -> Direction.Axis.Z;
            case AutoLongest -> bounds.sizeX() >= bounds.sizeZ() ? Direction.Axis.X : Direction.Axis.Z;
        };
    }

    public static List<Segment> buildPath(
        BlockPos corner1,
        BlockPos corner2,
        int tunnelSpacing,
        int layerSpacing,
        PrimaryAxis primaryAxis,
        LayerOrder layerOrder
    ) {
        return buildPath(corner1, corner2, tunnelSpacing, layerSpacing, primaryAxis, layerOrder, StartCorner.NorthWest);
    }

    public static List<Segment> buildPath(
        BlockPos corner1,
        BlockPos corner2,
        int tunnelSpacing,
        int layerSpacing,
        PrimaryAxis primaryAxis,
        LayerOrder layerOrder,
        StartCorner startCorner
    ) {
        Bounds bounds = Bounds.of(corner1, corner2);
        int hSpacing = Math.max(2, tunnelSpacing);
        int vSpacing = Math.max(3, layerSpacing);
        Direction.Axis runAxis = resolvePrimaryAxis(bounds, primaryAxis);

        int runMin = runAxis == Direction.Axis.X ? bounds.minX : bounds.minZ;
        int runMax = runAxis == Direction.Axis.X ? bounds.maxX : bounds.maxZ;
        int crossMin = runAxis == Direction.Axis.X ? bounds.minZ : bounds.minX;
        int crossMax = runAxis == Direction.Axis.X ? bounds.maxZ : bounds.maxX;

        boolean startAtMaxX = switch (startCorner) {
            case NorthWest, SouthWest -> false;
            case NorthEast, SouthEast -> true;
            case Corner1 -> corner1.getX() > corner2.getX();
        };
        boolean startAtMaxZ = switch (startCorner) {
            case NorthWest, NorthEast -> false;
            case SouthWest, SouthEast -> true;
            case Corner1 -> corner1.getZ() > corner2.getZ();
        };
        boolean startAtMaxRun = runAxis == Direction.Axis.X ? startAtMaxX : startAtMaxZ;
        boolean startAtMaxCross = runAxis == Direction.Axis.X ? startAtMaxZ : startAtMaxX;

        List<Integer> laneCrossCoords = sampleAxisCoords(crossMin, crossMax, hSpacing, !startAtMaxCross);
        List<Integer> layerYs = sampleAxisCoords(bounds.minY, bounds.maxY, vSpacing, layerOrder == LayerOrder.BottomUp);

        List<Segment> segments = new ArrayList<>();
        boolean crossForward = true;
        int curRun = startAtMaxRun ? runMax : runMin;
        int curCross = laneCrossCoords.getFirst();
        int curY = layerYs.getFirst();

        for (int li = 0; li < layerYs.size(); li++) {
            int layerY = layerYs.get(li);

            int postStairTargetRun = Integer.MIN_VALUE;
            // Transition cleanly from previous layer's end endpoint to this layer's Y.
            if (li > 0 && layerY != curY) {
                int deltaY = Math.abs(layerY - curY);
                int runEndMinDist = Math.abs(curRun - runMin);
                int runEndMaxDist = Math.abs(runMax - curRun);
                int targetTowardRun = runEndMaxDist >= runEndMinDist ? runMax : runMin;
                int availHorizontal = Math.abs(targetTowardRun - curRun);

                if (availHorizontal >= 2) {
                    int stairSteps = Math.min(deltaY, availHorizontal);
                    Direction stairDir = horizontalDir(runAxis, targetTowardRun > curRun);
                    int nextRun = curRun + (targetTowardRun > curRun ? stairSteps : -stairSteps);
                    int stairEndY = stairSteps == deltaY
                        ? layerY
                        : curY + Integer.compare(layerY, curY) * stairSteps;
                    BlockPos start = toPos(runAxis, curRun, curY, curCross);
                    BlockPos end = toPos(runAxis, nextRun, stairEndY, curCross);
                    segments.add(new Segment(segments.size(), li, SegmentType.STAIRCASE, stairDir, start, end, stairSteps));
                    curRun = nextRun;
                    curY = stairEndY;
                    postStairTargetRun = targetTowardRun;
                }

                if (curY != layerY) {
                    int remDelta = Math.abs(layerY - curY);
                    BlockPos vStart = toPos(runAxis, curRun, curY, curCross);
                    BlockPos vEnd = toPos(runAxis, curRun, layerY, curCross);
                    Direction facing = horizontalDir(runAxis, runMin == runMax ? !startAtMaxRun : curRun == runMin);
                    segments.add(new Segment(segments.size(), li, SegmentType.VERTICAL, facing, vStart, vEnd, remDelta));
                    curY = layerY;
                }
            }

            // Build all zig-zag lanes & connectors on this layer.
            int laneCount = laneCrossCoords.size();
            for (int stepIdx = 0; stepIdx < laneCount; stepIdx++) {
                int idx = crossForward ? stepIdx : (laneCount - 1 - stepIdx);
                int targetCross = laneCrossCoords.get(idx);

                if (stepIdx > 0 && targetCross != curCross) {
                    Direction connDir = horizontalDir(crossAxis(runAxis), targetCross > curCross);
                    BlockPos connStart = toPos(runAxis, curRun, curY, curCross);
                    BlockPos connEnd = toPos(runAxis, curRun, curY, targetCross);
                    segments.add(new Segment(segments.size(), li, SegmentType.CONNECTOR, connDir, connStart, connEnd, Math.abs(targetCross - curCross)));
                    curCross = targetCross;
                }

                // Choose the continued end after a staircase, otherwise traverse to the opposite end without backtracking.
                int laneTargetRun;
                if (stepIdx == 0 && postStairTargetRun != Integer.MIN_VALUE) {
                    laneTargetRun = postStairTargetRun;
                } else {
                    laneTargetRun = Math.abs(runMax - curRun) >= Math.abs(curRun - runMin) ? runMax : runMin;
                }
                int laneSteps = Math.abs(laneTargetRun - curRun);
                Direction laneDir = laneSteps == 0
                    ? horizontalDir(runAxis, !startAtMaxRun)
                    : horizontalDir(runAxis, laneTargetRun > curRun);

                BlockPos laneStart = toPos(runAxis, curRun, curY, curCross);
                BlockPos laneEnd = toPos(runAxis, laneTargetRun, curY, curCross);

                if (laneSteps > 0 || (li == 0 && stepIdx == 0 && laneCount == 1)) {
                    segments.add(new Segment(segments.size(), li, SegmentType.LANE, laneDir, laneStart, laneEnd, laneSteps));
                }
                curRun = laneTargetRun;
            }

            crossForward = !crossForward;
        }

        if (segments.isEmpty()) {
            BlockPos single = toPos(runAxis, curRun, curY, curCross);
            segments.add(new Segment(0, 0, SegmentType.LANE, horizontalDir(runAxis, !startAtMaxRun), single, single, 0));
        }

        return Collections.unmodifiableList(segments);
    }

    private static List<Integer> sampleAxisCoords(int min, int max, int spacing, boolean ascending) {
        List<Integer> list = new ArrayList<>();
        if (ascending) {
            for (long c = min; c <= max; c += spacing) {
                list.add((int) c);
            }
        } else {
            for (long c = max; c >= min; c -= spacing) {
                list.add((int) c);
            }
        }
        return list;
    }

    private static Direction.Axis crossAxis(Direction.Axis runAxis) {
        return runAxis == Direction.Axis.X ? Direction.Axis.Z : Direction.Axis.X;
    }

    private static Direction horizontalDir(Direction.Axis axis, boolean positive) {
        if (axis == Direction.Axis.X) return positive ? Direction.EAST : Direction.WEST;
        return positive ? Direction.SOUTH : Direction.NORTH;
    }

    private static BlockPos toPos(Direction.Axis runAxis, int run, int y, int cross) {
        return runAxis == Direction.Axis.X ? new BlockPos(run, y, cross) : new BlockPos(cross, y, run);
    }

    /**
     * Cross-section positions at centerline tile {@code tile} moving along horizontal {@code dir}.
     */
    public static CrossSection crossSectionFor(BlockPos tile, Direction dir, TunnelShape shape, SegmentType segType) {
        if (segType == SegmentType.STAIRCASE) {
            // 1:1 diagonal step: keep 3 blocks above step solid floor clean so player never hits head on ceiling.
            List<BlockPos> floor = List.of(tile);
            List<BlockPos> air = List.of(tile.above(), tile.above(2), tile.above(3));
            List<BlockPos> lava = new ArrayList<>(10);
            Direction right = dir.getClockWise();
            for (int dy = 0; dy <= 3; dy++) {
                lava.add(tile.above(dy).relative(right));
                lava.add(tile.above(dy).relative(right.getOpposite()));
            }
            lava.add(tile.above(4));
            lava.add(tile.below());
            return new CrossSection(floor, air, lava, List.of(tile.below()));
        }

        if (segType == SegmentType.VERTICAL) {
            List<BlockPos> floor = List.of(tile);
            List<BlockPos> air = List.of(tile.above(), tile.above(2), tile.above(3));
            List<BlockPos> lava = new ArrayList<>(16);
            for (int dy = 0; dy <= 3; dy++) {
                BlockPos layerPos = tile.above(dy);
                for (Direction d : Direction.Plane.HORIZONTAL) {
                    lava.add(layerPos.relative(d));
                }
            }
            lava.add(tile.below());
            return new CrossSection(floor, air, lava, List.of(tile.below()));
        }

        Direction right = dir.getClockWise();
        Direction left = right.getOpposite();

        if (shape == TunnelShape.InvertedT) {
            BlockPos leftFloor = tile.relative(left);
            BlockPos rightFloor = tile.relative(right);
            // Center floor comes first so side TNT cells expose faces before being mined/placed.
            List<BlockPos> tnt = List.of(tile, leftFloor, rightFloor);
            List<BlockPos> air = List.of(tile.above(), tile.above(2));
            List<BlockPos> subfloor = List.of(leftFloor.below(), tile.below(), rightFloor.below());
            List<BlockPos> lava = List.of(
                // Outer floor wings so lava cannot ignite side TNT or flow in
                tile.relative(left, 2),
                tile.relative(right, 2),
                // Side walls at feet & head height
                leftFloor.above(),
                rightFloor.above(),
                leftFloor.above(2),
                rightFloor.above(2),
                // Ceiling
                tile.above(3),
                // Subfloor underneath TNT bed
                leftFloor.below(),
                tile.below(),
                rightFloor.below()
            );
            return new CrossSection(tnt, air, lava, subfloor);
        }

        // Tower3x1
        List<BlockPos> tnt = List.of(tile);
        List<BlockPos> air = List.of(tile.above(), tile.above(2));
        List<BlockPos> subfloor = List.of(tile.below());
        List<BlockPos> lava = List.of(
            tile.relative(left),
            tile.relative(right),
            tile.relative(left).above(),
            tile.relative(right).above(),
            tile.relative(left).above(2),
            tile.relative(right).above(2),
            tile.above(3),
            tile.below()
        );
        return new CrossSection(tnt, air, lava, subfloor);
    }

    /**
     * Projects the player's current position onto the deterministic path so resuming from anywhere
     * locks back onto the exact same zig-zag track.
     */
    public static ResumeResult findResumeCursor(List<Segment> segments, Vec3 playerFeetPos) {
        if (segments == null || segments.isEmpty()) return null;

        double bestScore = Double.POSITIVE_INFINITY;
        double bestDistSq = Double.POSITIVE_INFINITY;
        boolean bestSameLayer = false;
        PathCursor bestCursor = new PathCursor(0, 0);
        BlockPos bestTile = segments.getFirst().start();

        double playerFloorY = playerFeetPos.y - 1.0;

        for (int i = 0; i < segments.size(); i++) {
            Segment seg = segments.get(i);
            int step = projectStepOnSegment(seg, playerFeetPos);
            BlockPos tile = seg.tileAt(step);

            double dx = playerFeetPos.x - (tile.getX() + 0.5);
            double dy = playerFloorY - tile.getY();
            double dz = playerFeetPos.z - (tile.getZ() + 0.5);
            double distSq = dx * dx + dy * dy + dz * dz;
            boolean sameLayer = Math.abs(dy) <= 1.25;

            // Slight preference for same-layer main lanes/connectors when equidistant at corners,
            // and prefer moving into the next unfinished segment when standing on a corner vertex.
            double score = distSq;
            if (!sameLayer) score += 2.0;
            if (seg.type().isVerticalTransition() && step == seg.steps() && i + 1 < segments.size()) score += 0.05;
            if (step == seg.steps() && i + 1 < segments.size()) score += 0.01;

            if (score < bestScore) {
                bestScore = score;
                bestDistSq = distSq;
                bestSameLayer = sameLayer;
                bestCursor = new PathCursor(i, step);
                bestTile = tile;
            }
        }

        // If we snapped to the final vertex of a segment and another segment starts there, begin at step 0 of the next one.
        if (bestCursor.stepOffset() >= segments.get(bestCursor.segmentIndex()).steps()
            && bestCursor.segmentIndex() + 1 < segments.size()) {
            Segment next = segments.get(bestCursor.segmentIndex() + 1);
            if (next.start().equals(bestTile)) {
                bestCursor = new PathCursor(bestCursor.segmentIndex() + 1, 0);
            }
        }

        return new ResumeResult(bestCursor, bestTile, bestDistSq, bestSameLayer);
    }

    private static int projectStepOnSegment(Segment seg, Vec3 pos) {
        if (seg.steps() <= 0) return 0;

        double sx = seg.start().getX() + 0.5;
        double sy = seg.start().getY();
        double sz = seg.start().getZ() + 0.5;

        double ex = seg.end().getX() + 0.5;
        double ey = seg.end().getY();
        double ez = seg.end().getZ() + 0.5;

        double vx = ex - sx;
        double vy = ey - sy;
        double vz = ez - sz;
        double lenSq = vx * vx + vy * vy + vz * vz;
        if (lenSq <= 1e-9) return 0;

        double t = ((pos.x - sx) * vx + ((pos.y - 1.0) - sy) * vy + (pos.z - sz) * vz) / lenSq;
        t = Mth.clamp(t, 0.0, 1.0);
        return Mth.clamp((int) Math.round(t * seg.steps()), 0, seg.steps());
    }

    /**
     * Collects polyline waypoints starting from {@code cursor} for at most {@code maxBlocks} blocks ahead
     * so path highlighting renders up to 100-200+ upcoming blocks cleanly in O(preview segments) time.
     */
    public static List<Vec3> samplePreviewPolyline(List<Segment> segments, PathCursor cursor, double maxBlocks) {
        List<Vec3> points = new ArrayList<>();
        if (segments == null || segments.isEmpty() || maxBlocks <= 0) return points;

        int segIdx = Mth.clamp(cursor.segmentIndex(), 0, segments.size() - 1);
        Segment first = segments.get(segIdx);
        int startStep = Mth.clamp(cursor.stepOffset(), 0, first.steps());
        BlockPos originTile = first.tileAt(startStep);
        points.add(tileCenterLinePoint(originTile));

        double remaining = maxBlocks;
        for (int i = segIdx; i < segments.size() && remaining > 1e-6; i++) {
            Segment seg = segments.get(i);
            int fromStep = (i == segIdx) ? startStep : 0;
            int stepsLeft = seg.steps() - fromStep;
            if (stepsLeft <= 0) continue;

            if (stepsLeft <= remaining) {
                points.add(tileCenterLinePoint(seg.end()));
                remaining -= stepsLeft;
            } else {
                BlockPos partialEnd = seg.tileAt(fromStep + (int) Math.floor(remaining));
                Vec3 dirVec = Vec3.atLowerCornerOf(seg.direction().getUnitVec3i());
                double frac = remaining - Math.floor(remaining);
                Vec3 base = tileCenterLinePoint(partialEnd);
                if (seg.type() == SegmentType.VERTICAL) {
                    int signY = Integer.compare(seg.end().getY(), seg.start().getY());
                    points.add(base.add(0, frac * signY, 0));
                } else {
                    int signY = seg.type() == SegmentType.STAIRCASE ? Integer.compare(seg.end().getY(), seg.start().getY()) : 0;
                    points.add(base.add(dirVec.x * frac, signY * frac, dirVec.z * frac));
                }
                remaining = 0;
            }
        }

        return points;
    }

    private static Vec3 tileCenterLinePoint(BlockPos floorTile) {
        return new Vec3(floorTile.getX() + 0.5, floorTile.getY() + 1.05, floorTile.getZ() + 0.5);
    }

    /** Returns up to {@code count} upcoming floor tiles starting at {@code cursor} across segment turns. */
    public static List<BlockPos> upcomingTiles(List<Segment> segments, PathCursor cursor, int count) {
        List<BlockPos> out = new ArrayList<>(Math.max(1, count));
        if (segments == null || segments.isEmpty() || count <= 0) return out;

        int segIdx = Mth.clamp(cursor.segmentIndex(), 0, segments.size() - 1);
        int step = Mth.clamp(cursor.stepOffset(), 0, segments.get(segIdx).steps());

        while (out.size() < count && segIdx < segments.size()) {
            Segment seg = segments.get(segIdx);
            while (step <= seg.steps() && out.size() < count) {
                BlockPos pos = seg.tileAt(step);
                if (out.isEmpty() || !out.getLast().equals(pos)) {
                    out.add(pos);
                }
                step++;
            }
            segIdx++;
            step = 0;
        }
        return out;
    }

    /**
     * Returns true when every block inside the {@code (2 * radius + 1)^3} cube around {@code center}
     * passes {@code isIgnorable} (air, fluids, or the bot's own TNT/support/container blocks).
     */
    public static boolean isOpenAirAround(BlockPos center, int radius, Predicate<BlockPos> isIgnorable) {
        if (radius <= 0) return false;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -radius; dy <= radius; dy++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    cursor.set(center.getX() + dx, center.getY() + dy, center.getZ() + dz);
                    if (!isIgnorable.test(cursor)) return false;
                }
            }
        }
        return true;
    }
}
