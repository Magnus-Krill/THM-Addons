/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.utils.hub;

import xyz.thm.addon.utils.hub.HubGeometry.Action;
import xyz.thm.addon.utils.hub.HubGeometry.Category;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** Cleaning order and per-column mining targets. Rules: {@code docs/hub-cleaner/SPEC.md}. */
public final class HubWorkOrder {
    /** A hub or highway part of the pass; columns are packed with {@link #pack}. */
    public record Segment(String name, long[] columns) {}

    public record Target(int x, int y, int z, Action action) {}

    public enum Skip {
        UNBREAKABLE("unbreakable"),
        NEEDS_REPAIR("repair turned off"),
        LIQUID("liquid kept flowing back"),
        NO_SUPPORT("nothing to place against"),
        NO_OBSIDIAN("no obsidian"),
        UNLOADED("unloaded columns"),
        UNREACHABLE("unreachable"),
        REFUSED("not confirmed by the server"),
        BLOCKED("a player stood on it");

        public final String label;

        Skip(String label) {
            this.label = label;
        }
    }

    /** Targets of one column from the top down, plus what the pass leaves alone. */
    public record ColumnWork(List<Target> targets, Map<Skip, Integer> skips, boolean unloaded) {}

    /** Placement step: a repair, or obsidian into a liquid that is mined afterwards. */
    public static boolean places(Action action) {
        return action == Action.PLACE || action == Action.FILL_THEN_MINE;
    }

    /** Hub strip width; one reach covers a strip from its middle row. */
    public static final int STRIP = 7;

    private HubWorkOrder() {}

    public static long pack(int x, int z) {
        return ((long) x << 32) | (z & 0xFFFFFFFFL);
    }

    public static int unpackX(long column) {
        return (int) (column >> 32);
    }

    public static int unpackZ(long column) {
        return (int) column;
    }

    /** Hub strip of a z offset; strip 0 is centered on the hub center. */
    public static int strip(int dz) {
        return Math.floorDiv(dz + STRIP / 2, STRIP);
    }

    /** Position of a strip in the pass: 0, 1, 2 … to the +Z edge, then -1, -2 … */
    private static int stripRank(int strip) {
        return strip >= 0 ? strip : 1_000_000 - strip;
    }

    /**
     * The hub as snake strips along X, starting with the center strip and going to +Z, then the -Z
     * half; then each enabled highway from the hub outward; then one "between" segment over the
     * between-highways square, in strips ordered like the hub's.
     */
    public static List<Segment> segments(HubGeometry g) {
        HubConfig c = g.config();
        List<Segment> out = new ArrayList<>();
        int r = c.hubRadius();
        List<int[]> hub = new ArrayList<>();
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) if (g.inHub(dx, dz)) hub.add(new int[] {dx, dz});
        }
        List<Integer> strips = hub.stream().map(p -> strip(p[1])).distinct()
            .sorted((a, b) -> Integer.compare(stripRank(a), stripRank(b))).toList();
        hub.sort((a, b) -> {
            int sa = strip(a[1]), sb = strip(b[1]);
            if (sa != sb) return Integer.compare(stripRank(sa), stripRank(sb));
            int dir = strips.indexOf(sa) % 2 == 0 ? 1 : -1;
            return a[0] != b[0] ? Integer.compare(a[0] * dir, b[0] * dir) : Integer.compare(a[1], b[1]);
        });
        long[] hubColumns = new long[hub.size()];
        for (int i = 0; i < hubColumns.length; i++) hubColumns[i] = pack(c.centerX() + hub.get(i)[0], c.centerZ() + hub.get(i)[1]);
        out.add(new Segment("hub", hubColumns));

        for (HubHighway h : HubHighway.values()) {
            HubConfig.Highway spec = c.highway(h);
            if (!spec.enabled() || spec.length() <= 0) continue;
            long[] columns = new long[16];
            int n = 0, off = h.railingOffset();
            for (int s = 1; s <= spec.length(); s++) {
                for (int u = h.firstU(s); u <= h.lastU(s); u++) {
                    for (int v = -off; v <= off; v++) {
                        if (h.diagonal && ((u ^ v) & 1) != 0) continue;
                        int x = c.centerX() + h.dx(u, v), z = c.centerZ() + h.dz(u, v);
                        if (g.inHubAbs(x, z) || g.highwayAt(x, z) != h || g.railingInBetween(x, z)) continue;
                        if (n == columns.length) columns = Arrays.copyOf(columns, n * 2);
                        columns[n++] = pack(x, z);
                    }
                }
            }
            if (n > 0) out.add(new Segment(h.id, Arrays.copyOf(columns, n)));
        }

        int b = c.between();
        List<Integer> betweenStrips = new ArrayList<>();
        for (int k = strip(-b); b > 0 && k <= strip(b); k++) betweenStrips.add(k);
        betweenStrips.sort((p, q) -> Integer.compare(stripRank(p), stripRank(q)));
        long[] columns = new long[16];
        int n = 0;
        for (int order = 0; order < betweenStrips.size(); order++) {
            int k = betweenStrips.get(order);
            int dir = order % 2 == 0 ? 1 : -1;
            int z0 = Math.max(-b, k * STRIP - STRIP / 2), z1 = Math.min(b, k * STRIP + STRIP / 2);
            for (int i = -b; i <= b; i++) {
                int dx = i * dir;
                for (int dz = z0; dz <= z1; dz++) {
                    int x = c.centerX() + dx, z = c.centerZ() + dz;
                    if (g.inHub(dx, dz) || g.highwayAt(x, z) != null && !g.railingInBetween(x, z)) continue;
                    if (n == columns.length) columns = Arrays.copyOf(columns, n * 2);
                    columns[n++] = pack(x, z);
                }
            }
        }
        if (n > 0) out.add(new Segment("between", Arrays.copyOf(columns, n)));
        return out;
    }

    /**
     * The pass as bands of {@code width} blocks from the center (max of |dx|, |dz|): everything in a band is done before
     * the next one. Inside a band the columns keep the {@link #segments} order. Named by distance, e.g. "0-48".
     */
    public static List<Segment> bands(HubGeometry g, int width) {
        HubConfig c = g.config();
        List<long[]> bands = new ArrayList<>();
        List<Integer> sizes = new ArrayList<>();
        for (Segment s : segments(g)) {
            for (long column : s.columns()) {
                int d = Math.max(Math.abs(unpackX(column) - c.centerX()), Math.abs(unpackZ(column) - c.centerZ()));
                int k = d <= width ? 0 : (d - 1) / width;
                while (bands.size() <= k) {
                    bands.add(new long[16]);
                    sizes.add(0);
                }
                long[] band = bands.get(k);
                int n = sizes.get(k);
                if (n == band.length) bands.set(k, band = Arrays.copyOf(band, n * 2));
                band[n] = column;
                sizes.set(k, n + 1);
            }
        }
        List<Segment> out = new ArrayList<>();
        for (int k = 0; k < bands.size(); k++) {
            if (sizes.get(k) == 0) continue;
            out.add(new Segment((k == 0 ? 0 : k * width + 1) + "-" + (k + 1) * width, Arrays.copyOf(bands.get(k), sizes.get(k))));
        }
        return out;
    }

    /** Part of the hub a column belongs to, as in {@link #segments}: "hub", a highway id, or "between". */
    public static String part(HubGeometry g, int x, int z) {
        if (g.inHubAbs(x, z)) return "hub";
        HubHighway h = g.highwayAt(x, z);
        return h != null && !g.railingInBetween(x, z) ? h.id : "between";
    }

    /** Summary order of the parts. */
    public static List<String> parts() {
        List<String> out = new ArrayList<>();
        out.add("hub");
        for (HubHighway h : HubHighway.values()) out.add(h.id);
        out.add("between");
        return out;
    }

    /**
     * Whether someone could stand within 2 columns of (x, z), not on (x, z) itself, near the floor: a
     * support block from floor-y - 1 to the clearance top with two passable blocks above it. Unloaded
     * counts as possible.
     */
    public static boolean standable(HubGeometry g, BlockLookup world, int x, int z) {
        HubConfig c = g.config();
        int top = c.floorY() + Math.max(1, c.clearHeight());
        for (int sx = x - 2; sx <= x + 2; sx++) {
            for (int sz = z - 2; sz <= z + 2; sz++) {
                if (sx == x && sz == z) continue;
                for (int y = c.floorY() - 1; y <= top; y++) {
                    BlockKind k = world.kind(sx, y, sz);
                    if (k == BlockKind.UNLOADED) return true;
                    if ((k == BlockKind.VALID || k == BlockKind.SOLID || k == BlockKind.UNBREAKABLE)
                        && passable(world.kind(sx, y + 1, sz)) && passable(world.kind(sx, y + 2, sz))) return true;
                }
            }
        }
        return false;
    }

    /** Center of a group of targets and how many it holds. */
    public record Group(int x, int z, int size) {}

    /** Index of the column among the first {@code n} nearest to (px, pz), the earliest on ties; -1 when n is 0. */
    public static int nearest(long[] columns, int n, double px, double pz) {
        int best = -1;
        double bestD = Double.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            double x = unpackX(columns[i]) + 0.5 - px, z = unpackZ(columns[i]) + 0.5 - pz;
            double d = x * x + z * z;
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        return best;
    }

    /**
     * The longest prefix of {@code upcoming} (pass order) whose horizontal bounding box lies within
     * {@code span / 2} blocks of its rounded center, and that center.
     */
    public static Group group(List<Target> upcoming, double span) {
        Target first = upcoming.getFirst();
        int minX = first.x(), maxX = first.x(), minZ = first.z(), maxZ = first.z(), n = 0;
        for (Target t : upcoming) {
            int x0 = Math.min(minX, t.x()), x1 = Math.max(maxX, t.x()), z0 = Math.min(minZ, t.z()), z1 = Math.max(maxZ, t.z());
            int cx = Math.floorDiv(x0 + x1, 2), cz = Math.floorDiv(z0 + z1, 2);
            double rx = Math.max(cx - x0, x1 - cx), rz = Math.max(cz - z0, z1 - cz);
            if (rx * rx + rz * rz > span * span / 4) break;
            minX = x0;
            maxX = x1;
            minZ = z0;
            maxZ = z1;
            n++;
        }
        return new Group(Math.floorDiv(minX + maxX, 2), Math.floorDiv(minZ + maxZ, 2), n);
    }

    private static boolean passable(BlockKind k) {
        return k == BlockKind.AIR || k == BlockKind.REPLACEABLE;
    }

    public static ColumnWork column(HubGeometry g, BlockLookup world, int x, int z) {
        return column(g, world, x, z, true, true);
    }

    /**
     * Mines, fires, repairs (solid floor/railing blocks are mined first, then placed) and liquid fills; turned-off
     * repairs are skipped.
     */
    public static ColumnWork column(HubGeometry g, BlockLookup world, int x, int z, boolean repairFloor, boolean repairRailings) {
        return column(g, world, x, z, repairFloor, repairRailings, false);
    }

    /** {@code repairBetween}: the ground between highways must be a valid block too (holes filled, other blocks replaced). */
    public static ColumnWork column(HubGeometry g, BlockLookup world, int x, int z, boolean repairFloor, boolean repairRailings,
                                    boolean repairBetween) {
        HubConfig c = g.config();
        List<Target> targets = new ArrayList<>();
        Map<Skip, Integer> skips = new EnumMap<>(Skip.class);
        boolean unloaded = false;
        for (int y = c.floorY() + Math.max(1, c.clearHeight()); y >= c.floorY(); y--) {
            Category category = g.classify(x, y, z);
            if (category == Category.NONE) {
                if (repairBetween && y == c.floorY() && g.inBetween(x - c.centerX(), z - c.centerZ())) {
                    switch (world.kind(x, y, z)) {
                        case AIR, REPLACEABLE, LIQUID, FIRE -> targets.add(new Target(x, y, z, Action.PLACE));
                        case SOLID -> targets.add(new Target(x, y, z, Action.MINE_THEN_PLACE));
                        case UNBREAKABLE -> skips.merge(Skip.UNBREAKABLE, 1, Integer::sum);
                        case UNLOADED -> unloaded = true;
                        case VALID -> {}
                    }
                }
                continue;
            }
            Action action = g.action(x, y, z, category, world.kind(x, y, z));
            switch (action) {
                case MINE, EXTINGUISH, FILL_THEN_MINE -> targets.add(new Target(x, y, z, action));
                case PLACE, MINE_THEN_PLACE -> {
                    // Liquids are filled whatever the repair settings.
                    if ((category == Category.FLOOR ? repairFloor : repairRailings) || world.kind(x, y, z) == BlockKind.LIQUID) {
                        targets.add(new Target(x, y, z, action));
                    }
                    else skips.merge(Skip.NEEDS_REPAIR, 1, Integer::sum);
                }
                case SKIP -> skips.merge(Skip.UNBREAKABLE, 1, Integer::sum);
                case UNKNOWN -> unloaded = true;
                case OK -> {}
            }
        }
        return new ColumnWork(targets, skips, unloaded);
    }

    /** Whether the position must hold a valid block: repaired floor, railing or (with {@code repairBetween}) between ground. */
    public static boolean mustBeValid(HubGeometry g, int x, int y, int z, boolean repairFloor, boolean repairRailings,
                                      boolean repairBetween) {
        HubConfig c = g.config();
        return switch (g.classify(x, y, z)) {
            case FLOOR -> repairFloor;
            case RAILING -> repairRailings;
            case NONE -> repairBetween && y == c.floorY() && g.inBetween(x - c.centerX(), z - c.centerZ());
            default -> false;
        };
    }

    /** Per-segment pass results. */
    public static final class Summary {
        private static final int MINED = 0, FIRES = 1, REPAIRED = 2, FILLED = 3;
        private final Map<String, int[]> done = new java.util.LinkedHashMap<>();
        private final Map<String, Map<Skip, Integer>> skipped = new java.util.LinkedHashMap<>();

        /** A confirmed target: a mined block, a fire, a repair or a filled liquid. */
        public void cleared(String segment, Action action) {
            int i = switch (action) {
                case EXTINGUISH -> FIRES;
                case PLACE -> REPAIRED;
                case FILL_THEN_MINE -> FILLED;
                default -> MINED;
            };
            done.computeIfAbsent(segment, k -> new int[4])[i]++;
        }

        public void skip(String segment, Skip reason, int count) {
            if (count > 0) skipped.computeIfAbsent(segment, k -> new EnumMap<>(Skip.class)).merge(reason, count, Integer::sum);
        }

        /** Mined blocks and fires. */
        public int cleared() {
            return done.values().stream().mapToInt(a -> a[MINED] + a[FIRES]).sum();
        }

        public int repaired() {
            return done.values().stream().mapToInt(a -> a[REPAIRED]).sum();
        }

        public int skipped() {
            return skipped.values().stream().flatMap(m -> m.values().stream()).mapToInt(Integer::intValue).sum();
        }

        public List<String> lines(List<String> order) {
            List<String> lines = new ArrayList<>();
            lines.add("Cleared " + cleared() + ", repaired " + repaired() + ", skipped " + skipped() + ".");
            for (String segment : order) {
                int[] d = done.getOrDefault(segment, new int[4]);
                Map<Skip, Integer> s = skipped.getOrDefault(segment, Map.of());
                if (Arrays.stream(d).sum() == 0 && s.isEmpty()) continue;
                StringBuilder line = new StringBuilder(segment + ": mined " + d[MINED] + ", fires " + d[FIRES]
                    + ", repaired " + d[REPAIRED] + ", liquids filled " + d[FILLED]);
                s.forEach((reason, n) -> line.append(", ").append(n).append(" skipped (").append(reason.label).append(')'));
                lines.add(line.toString());
            }
            return lines;
        }
    }
}
