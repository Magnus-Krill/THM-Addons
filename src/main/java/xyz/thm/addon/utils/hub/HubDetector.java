/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.utils.hub;

import java.util.ArrayList;
import java.util.List;

/** Proposes a {@link HubConfig} from loaded blocks. Algorithm: {@code docs/hub-cleaner/SPEC.md}. */
public final class HubDetector {
    public record Options(int floorSearch, int centerSearch, int maxRadius, int maxScan) {
        public static final Options DEFAULT = new Options(8, 16, 160, 512);
    }

    /** {@code railingStart} 0 = automatic; per-side values use -1 for "no railing". */
    public record HighwayReport(HubHighway highway, boolean found, double confidence, int firstStep,
                                int visibleLength, int builtLength, int railingStart, int railingLeft,
                                int railingRight, String note) {
        /** Railings seen on at least one side; otherwise {@code railingStart} is only a default. */
        public boolean railingFound() {
            return railingLeft >= 0 || railingRight >= 0;
        }
    }

    public record Report(HubConfig proposal, double floorConfidence, double centerXConfidence,
                         double centerZConfidence, double radiusConfidence, boolean radiusLimitedByLoading,
                         double squareContrast, double circleContrast, List<HighwayReport> highways,
                         List<String> notes) {}

    private static final int FLOOR_WINDOW = 12;
    private static final double SHARE = 0.5;
    private static final double TRUSTED = 0.3;

    private final BlockLookup world;
    private final HubConfig expected;
    private final Options options;
    private final List<String> notes = new ArrayList<>();
    private int floorY;

    private HubDetector(BlockLookup world, HubConfig expected, Options options) {
        this.world = world;
        this.expected = expected;
        this.options = options;
    }

    public static Report detect(BlockLookup world, HubConfig expected, Options options) {
        return new HubDetector(world, expected, options).run();
    }

    private Report run() {
        double floorConfidence = detectFloor();

        // Lateral centerlines: +X gives -cz, +Z gives cx, +X+Z gives cx - cz, +X-Z gives -(cx + cz).
        Family x = scanFamily(HubHighway.PX);
        Family z = scanFamily(HubHighway.PZ);
        Family a = scanFamily(HubHighway.PXPZ);
        Family b = scanFamily(HubHighway.PXNZ);
        int sumB = -b.best;
        int cx = expected.centerX(), cz = expected.centerZ();
        double cxConf = 0, czConf = 0;
        boolean xKnown = z.confidence >= TRUSTED, zKnown = x.confidence >= TRUSTED;
        if (xKnown) { cx = z.best; cxConf = z.confidence; }
        if (zKnown) { cz = -x.best; czConf = x.confidence; }
        if (!xKnown && zKnown && a.confidence >= TRUSTED) { cx = a.best + cz; cxConf = Math.min(a.confidence, czConf); xKnown = true; }
        if (!xKnown && zKnown && b.confidence >= TRUSTED) { cx = sumB - cz; cxConf = Math.min(b.confidence, czConf); xKnown = true; }
        if (!zKnown && xKnown && a.confidence >= TRUSTED) { cz = cx - a.best; czConf = Math.min(a.confidence, cxConf); zKnown = true; }
        if (!zKnown && xKnown && b.confidence >= TRUSTED) { cz = sumB - cx; czConf = Math.min(b.confidence, cxConf); zKnown = true; }
        if (!xKnown && !zKnown && a.confidence >= TRUSTED && b.confidence >= TRUSTED && ((a.best + sumB) & 1) == 0) {
            cx = (a.best + sumB) / 2;
            cz = (sumB - a.best) / 2;
            cxConf = czConf = Math.min(a.confidence, b.confidence);
            xKnown = zKnown = true;
        }
        if (!xKnown) notes.add("Center X not detected; kept " + cx + ".");
        if (!zKnown) notes.add("Center Z not detected; kept " + cz + ".");
        if (a.confidence >= TRUSTED && cx - cz != a.best) notes.add("+X+Z/-X-Z centerline is " + (a.best - (cx - cz)) + " off the center.");
        if (b.confidence >= TRUSTED && cx + cz != sumB) notes.add("+X-Z/-X+Z centerline is " + (sumB - (cx + cz)) + " off the center.");

        HubConfig proposal = expected.withFloorY(floorY).withCenter(cx, cz);
        Radius radius = detectRadius(proposal);
        proposal = proposal.withHub(radius.radius, radius.shape);
        HubGeometry hub = new HubGeometry(withoutHighways(proposal));

        List<HighwayReport> reports = new ArrayList<>();
        for (HubHighway h : HubHighway.values()) {
            HighwayReport report = scanHighway(hub, h);
            reports.add(report);
            HubConfig.Highway old = proposal.highway(h);
            // Fewer than the 3 rows needed to find a highway can't show it missing.
            boolean visible = report.visibleLength >= report.firstStep + 2;
            proposal = proposal.withHighway(h, new HubConfig.Highway(report.found || (!visible && old.enabled()),
                old.length(), report.railingFound() ? report.railingStart : old.railingStart()));
        }
        return new Report(proposal, floorConfidence, cxConf, czConf, radius.confidence, radius.limited,
            radius.squareContrast, radius.circleContrast, List.copyOf(reports), List.copyOf(notes));
    }

    private static HubConfig withoutHighways(HubConfig c) {
        HubConfig out = c;
        for (HubHighway h : HubHighway.values()) out = out.withHighway(h, new HubConfig.Highway(false, 0, 0));
        return out;
    }

    private boolean valid(int x, int y, int z) {
        return world.kind(x, y, z) == BlockKind.VALID;
    }

    // ---- floor ----

    private double detectFloor() {
        int ex = expected.centerX(), ez = expected.centerZ(), ey = expected.floorY();
        int best = -1, second = 0;
        floorY = ey;
        for (int d = 0; d <= options.floorSearch(); d++) {
            for (int y : d == 0 ? new int[] {ey} : new int[] {ey - d, ey + d}) {
                int score = 0;
                for (int dx = -FLOOR_WINDOW; dx <= FLOOR_WINDOW; dx++) {
                    for (int dz = -FLOOR_WINDOW; dz <= FLOOR_WINDOW; dz++) {
                        if (valid(ex + dx, y, ez + dz) && !valid(ex + dx, y + 1, ez + dz)) score++;
                    }
                }
                if (score > best) {
                    second = Math.max(best, 0);
                    best = score;
                    floorY = y;
                } else if (score > second) {
                    second = score;
                }
            }
        }
        if (best <= 0) {
            floorY = ey;
            notes.add("No floor found near the expected center; kept Y=" + ey + ".");
            return 0;
        }
        return (best - second) / (double) best;
    }

    // ---- center ----

    private record Family(int best, double confidence, int rows) {}

    /** Scans rows across {@code h} and its opposite; u/w are absolute along/lateral coordinates. */
    private Family scanFamily(HubHighway h) {
        boolean diagonal = h.diagonal;
        int ex = expected.centerX(), ez = expected.centerZ();
        int uCenter = h.along(ex, ez);
        int wExpected = h.lateral(ex, ez);
        int band = h.floorHalfWidth(), rail = h.railingOffset();
        int s = options.centerSearch();
        int lo = wExpected - s - rail - 4, hi = wExpected + s + rail + 4;
        int width = hi - lo + 1;
        boolean[] floor = new boolean[width], railing = new boolean[width];
        long[] totals = new long[2 * s + 1];
        int rows = 0;

        for (int sign = -1; sign <= 1; sign += 2) {
            int empty = 0;
            int maxU = options.maxScan() * (diagonal ? 2 : 1);
            for (int du = 1; du <= maxU && empty < 16; du++) {
                int u = uCenter + sign * du;
                int loaded = 0, cells = 0, validCount = 0;
                for (int i = 0; i < width; i++) {
                    floor[i] = railing[i] = false;
                    int w = lo + i;
                    if (diagonal && ((u ^ w) & 1) != 0) continue;
                    cells++;
                    int x = h.dx(u, w), z = h.dz(u, w);
                    BlockKind k = world.kind(x, floorY, z);
                    if (k == BlockKind.UNLOADED) continue;
                    loaded++;
                    floor[i] = k == BlockKind.VALID;
                    if (floor[i]) validCount++;
                    railing[i] = valid(x, floorY + 1, z);
                }
                if (loaded == 0) { empty++; continue; }
                empty = 0;
                if (loaded < cells * 0.8 || validCount > loaded * SHARE) continue;
                int rowBest = 0;
                int[] rowScores = new int[totals.length];
                for (int c = 0; c < totals.length; c++) {
                    int center = wExpected - s + c - lo;
                    int score = 0;
                    for (int k = -band; k <= band; k++) if (floor[center + k]) score++;
                    if (railing[center - rail]) score++;
                    if (railing[center + rail]) score++;
                    for (int k = rail + 1; k <= rail + 4; k++) {
                        if (floor[center - k]) score--;
                        if (floor[center + k]) score--;
                    }
                    rowScores[c] = score;
                    rowBest = Math.max(rowBest, score);
                }
                if (rowBest < 3) continue;
                rows++;
                for (int c = 0; c < totals.length; c++) totals[c] += rowScores[c];
            }
        }
        int bestIndex = s;
        for (int c = 0; c < totals.length; c++) {
            if (totals[c] > totals[bestIndex] || (totals[c] == totals[bestIndex] && Math.abs(c - s) < Math.abs(bestIndex - s))) bestIndex = c;
        }
        long second = Long.MIN_VALUE;
        for (int c = 0; c < totals.length; c++) if (c != bestIndex) second = Math.max(second, totals[c]);
        double margin = rows == 0 ? 0 : Math.max(0, totals[bestIndex] - second) / (3.0 * rows);
        double confidence = Math.min(1, margin) * Math.min(1, rows / 8.0);
        return new Family(wExpected - s + bestIndex, confidence, rows);
    }

    // ---- hub radius and shape ----

    private record Radius(int radius, HubConfig.Shape shape, double confidence, boolean limited,
                          double squareContrast, double circleContrast) {}

    private Radius detectRadius(HubConfig c) {
        double[] square = ringFills(c, HubConfig.Shape.Square);
        double[] circle = ringFills(c, HubConfig.Shape.Circle);
        int rs = radiusFrom(square), rc = radiusFrom(circle);
        if (rs < 0 && rc < 0) {
            // Rings this close are all highway corridor: the floor there says nothing about the hub.
            int hidden = Math.min(leadingUnknown(square), leadingUnknown(circle));
            int r = Math.min(expected.hubRadius(), hidden);
            notes.add("Highways cover every ring up to " + hidden + "; kept hub radius " + r + ".");
            return new Radius(r, expected.shape(), 0.5, false, 0, 0);
        }
        if (rs < 0) rs = 0;
        if (rc < 0) rc = 0;
        double cs = contrast(square, rs), cc = contrast(circle, rc);
        HubConfig.Shape shape;
        if (Math.abs(cs - cc) < 0.05) shape = expected.shape();
        else shape = cs > cc ? HubConfig.Shape.Square : HubConfig.Shape.Circle;
        int r = shape == HubConfig.Shape.Square ? rs : rc;
        double[] fills = shape == HubConfig.Shape.Square ? square : circle;
        boolean limited = r + 3 >= fills.length - 1;
        if (r == 0) notes.add("No hub floor plane found around the center.");
        if (limited) notes.add("Hub may extend past the loaded area.");
        double confidence = Math.max(0, Math.min(1, shape == HubConfig.Shape.Square ? cs : cc)) * (limited ? 0.5 : 1);
        return new Radius(r, shape, confidence, limited, cs, cc);
    }

    /**
     * fills[r] for rings 1..n; NaN where every column of the ring is near a highway. The array ends
     * before the first ring less than half loaded.
     */
    private double[] ringFills(HubConfig c, HubConfig.Shape shape) {
        int max = options.maxRadius();
        int[] total = new int[max + 1], loaded = new int[max + 1], validCount = new int[max + 1];
        int cx = c.centerX(), cz = c.centerZ();
        for (int dx = -max; dx <= max; dx++) {
            for (int dz = -max; dz <= max; dz++) {
                int r = shape == HubConfig.Shape.Square ? Math.max(Math.abs(dx), Math.abs(dz)) : circleRing(dx, dz);
                if (r < 1 || r > max || nearAnyCorridor(dx, dz)) continue;
                total[r]++;
                BlockKind k = world.kind(cx + dx, floorY, cz + dz);
                if (k == BlockKind.UNLOADED) continue;
                loaded[r]++;
                if (k == BlockKind.VALID) validCount[r]++;
            }
        }
        List<Double> fills = new ArrayList<>();
        fills.add(1.0);
        for (int r = 1; r <= max; r++) {
            if (total[r] == 0) { fills.add(Double.NaN); continue; }
            if (loaded[r] < total[r] * SHARE) break;
            fills.add(validCount[r] / (double) loaded[r]);
        }
        double[] out = new double[fills.size()];
        for (int i = 0; i < out.length; i++) out[i] = fills.get(i);
        return out;
    }

    /** Smallest r with dx² + dz² <= r² + r, matching {@link HubGeometry#inHub}. */
    static int circleRing(int dx, int dz) {
        long d = (long) dx * dx + (long) dz * dz;
        int r = (int) Math.sqrt(d);
        while (r > 0 && (long) (r - 1) * (r - 1) + (r - 1) >= d) r--;
        while ((long) r * r + r < d) r++;
        return r;
    }

    private static boolean nearAnyCorridor(int dx, int dz) {
        for (HubHighway h : HubHighway.values()) {
            if (h.along(dx, dz) >= 1 && Math.abs(h.lateral(dx, dz)) <= h.railingOffset() + 1) return true;
        }
        return false;
    }

    /** Last ring of the plane, skipping unknown rings; -1 when no seen ring is part of it. */
    private static int radiusFrom(double[] fills) {
        int r = -1;
        for (int i = 1; i < fills.length; i++) {
            if (Double.isNaN(fills[i])) continue;
            if (fills[i] >= SHARE) r = i;
            else {
                int next = i + 1;
                while (next < fills.length && Double.isNaN(fills[next])) next++;
                if (next >= fills.length || fills[next] < SHARE) break;
            }
        }
        return r;
    }

    private static int leadingUnknown(double[] fills) {
        int i = 1;
        while (i < fills.length && Double.isNaN(fills[i])) i++;
        return i - 1;
    }

    private static double contrast(double[] fills, int r) {
        double in = 0, out = 0;
        int nIn = 0, nOut = 0;
        for (int i = Math.max(1, r - 2); i <= r && i < fills.length; i++) if (!Double.isNaN(fills[i])) { in += fills[i]; nIn++; }
        for (int i = r + 1; i <= r + 3 && i < fills.length; i++) if (!Double.isNaN(fills[i])) { out += fills[i]; nOut++; }
        if (nIn == 0) return 0;
        return in / nIn - (nOut == 0 ? 0 : out / nOut);
    }

    // ---- highways ----

    private HighwayReport scanHighway(HubGeometry hub, HubHighway h) {
        HubConfig c = hub.config();
        int cx = c.centerX(), cz = c.centerZ();
        int s0 = 1;
        while (s0 < options.maxScan() && rowTouchesHub(hub, h, s0)) s0++;

        int visible = s0 - 1, loadedRows = 0, built = 0, badRun = 0;
        double fillSum = 0;
        int fillRows = 0;
        boolean stopBuilt = false;
        for (int s = s0; s < s0 + options.maxScan(); s++) {
            int cells = 0, validCount = 0;
            boolean loaded = true;
            for (int u = h.firstU(s); u <= h.lastU(s) && loaded; u++) {
                for (int v = -h.floorHalfWidth(); v <= h.floorHalfWidth(); v++) {
                    if (h.diagonal && ((u ^ v) & 1) != 0) continue;
                    BlockKind k = world.kind(cx + h.dx(u, v), c.floorY(), cz + h.dz(u, v));
                    if (k == BlockKind.UNLOADED) { loaded = false; break; }
                    cells++;
                    if (k == BlockKind.VALID) validCount++;
                }
            }
            if (!loaded) break;
            visible = s;
            loadedRows++;
            double fill = validCount / (double) cells;
            if (fillRows < 32) { fillSum += fill; fillRows++; }
            if (!stopBuilt) {
                if (fill >= SHARE) { built = s; badRun = 0; }
                else if (++badRun >= 8) stopBuilt = true;
            }
        }
        double meanFill = fillRows == 0 ? 0 : fillSum / fillRows;
        boolean found = loadedRows >= 3 && meanFill >= SHARE;
        double confidence = meanFill * Math.min(1, loadedRows / 8.0);
        String note = "";
        if (loadedRows == 0) note = "not loaded outside the hub";
        else if (!found) note = "no floor outside the hub";

        int left = -1, right = -1, start = 0;
        if (found) {
            left = railingSide(hub, h, 1, s0);
            right = railingSide(hub, h, -1, s0);
            int l = Math.max(0, left), r = Math.max(0, right);
            if (l > 0 && r > 0) start = Math.min(l, r);
            else start = Math.max(l, r);
            if (left < 0 && right < 0) note = "no railings";
            else if (left < 0 || right < 0) note = "railing on one side only";
            else if (left != right) note = "railings start at " + left + " and " + right;
        }
        return new HighwayReport(h, found, confidence, s0, visible, found ? built : 0, start, left, right, note);
    }

    private static boolean rowTouchesHub(HubGeometry hub, HubHighway h, int s) {
        for (int u = h.firstU(s); u <= h.lastU(s); u++) {
            for (int v = -h.floorHalfWidth(); v <= h.floorHalfWidth(); v++) {
                if (h.diagonal && ((u ^ v) & 1) != 0) continue;
                if (hub.inHub(h.dx(u, v), h.dz(u, v))) return true;
            }
        }
        return false;
    }

    /** Explicit start inside the hub, 0 when the railing starts at the hub edge, -1 when absent. */
    private int railingSide(HubGeometry hub, HubHighway h, int side, int s0) {
        int present = 0;
        for (int s = s0; s < s0 + 8; s++) if (railingPresent(hub, h, side, s)) present++;
        if (present < 4) return -1;
        int edge = 1;
        while (edge < s0 && hub.inHub(railDx(h, side, edge), railDz(h, side, edge))) edge++;
        int start = edge, t = edge - 1;
        while (t >= 1) {
            if (railingPresent(hub, h, side, t)) { start = t; t--; }
            else if (t >= 2 && railingPresent(hub, h, side, t - 1)) { start = t - 1; t -= 2; }
            else break;
        }
        return start < edge ? start : 0;
    }

    private static int railDx(HubHighway h, int side, int s) {
        return h.dx(h.firstU(s), side * h.railingOffset());
    }

    private static int railDz(HubHighway h, int side, int s) {
        return h.dz(h.firstU(s), side * h.railingOffset());
    }

    private boolean railingPresent(HubGeometry hub, HubHighway h, int side, int s) {
        HubConfig c = hub.config();
        return valid(c.centerX() + railDx(h, side, s), c.floorY() + 1, c.centerZ() + railDz(h, side, s));
    }
}
