/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.utils.hub;

/** Classifies positions of a {@link HubConfig}. Rules: {@code docs/hub-cleaner/SPEC.md}. */
public final class HubGeometry {
    /** {@code BETWEEN}: above the ground between highways; cleared like CLEAR, no floor rule. */
    public enum Category { NONE, FLOOR, RAILING, CLEAR, BETWEEN }

    public enum Action { OK, PLACE, MINE_THEN_PLACE, MINE, EXTINGUISH, FILL_THEN_MINE, SKIP, UNKNOWN }

    @FunctionalInterface
    public interface PositionConsumer {
        void accept(int x, int y, int z, Category category);
    }

    private final HubConfig config;
    private final HubHighway[] enabled;
    private final int[] lengths;
    private final int[] railingStarts;
    private final int extent;

    public HubGeometry(HubConfig config) {
        this.config = config;
        int count = 0;
        for (HubHighway h : HubHighway.values()) if (isEnabled(config, h)) count++;
        enabled = new HubHighway[count];
        lengths = new int[count];
        railingStarts = new int[count];
        int reach = Math.max(0, config.hubRadius());
        int i = 0;
        for (HubHighway h : HubHighway.values()) {
            if (!isEnabled(config, h)) continue;
            enabled[i] = h;
            lengths[i] = config.highway(h).length();
            railingStarts[i] = Math.max(0, config.highway(h).railingStart());
            reach = Math.max(reach, lengths[i] + h.railingOffset());
            i++;
        }
        extent = Math.max(reach, Math.max(0, config.between())) + 1;
    }

    private static boolean isEnabled(HubConfig config, HubHighway h) {
        HubConfig.Highway spec = config.highway(h);
        return spec.enabled() && spec.length() > 0;
    }

    public HubConfig config() {
        return config;
    }

    /** Half side of the square around the center that contains the whole volume. */
    public int extent() {
        return extent;
    }

    public boolean inHub(int dx, int dz) {
        int r = config.hubRadius();
        if (r < 0) return false;
        return switch (config.shape()) {
            case Square -> Math.max(Math.abs(dx), Math.abs(dz)) <= r;
            case Circle -> (long) dx * dx + (long) dz * dz <= (long) r * r + r;
        };
    }

    /** Inside the between-highways square (hub and corridors not excluded). */
    public boolean inBetween(int dx, int dz) {
        return config.between() > 0 && Math.max(Math.abs(dx), Math.abs(dz)) <= config.between();
    }

    public boolean inHubAbs(int x, int z) {
        return inHub(x - config.centerX(), z - config.centerZ());
    }

    public Category classify(int x, int y, int z) {
        int dy = y - config.floorY();
        if (dy < 0) return Category.NONE;
        int dx = x - config.centerX(), dz = z - config.centerZ();
        if (dy > Math.max(1, config.clearHeight())) return Category.NONE;
        // Above a railing counts as between-highways ground.
        if (dy >= 1 && onRailing(dx, dz)) {
            return dy == 1 ? Category.RAILING : inBetween(dx, dz) ? Category.BETWEEN : Category.NONE;
        }
        if (dy == 1 && config.clearHeight() < 1) return Category.NONE;
        boolean hub = inHub(dx, dz);
        if (dy == 0) {
            if (hub) return Category.FLOOR;
            for (int i = 0; i < enabled.length; i++) if (inBand(i, dx, dz, enabled[i].floorHalfWidth())) return Category.FLOOR;
            return Category.NONE;
        }
        if (hub) return Category.CLEAR;
        for (int i = 0; i < enabled.length; i++) if (inBand(i, dx, dz, enabled[i].railingOffset())) return Category.CLEAR;
        return inBetween(dx, dz) ? Category.BETWEEN : Category.NONE;
    }

    private boolean inBand(int i, int dx, int dz, int halfWidth) {
        HubHighway h = enabled[i];
        int s = h.step(h.along(dx, dz));
        return s >= 1 && s <= lengths[i] && Math.abs(h.lateral(dx, dz)) <= halfWidth;
    }

    private boolean onRailing(int dx, int dz) {
        for (int i = 0; i < enabled.length; i++) if (isRailing(i, dx, dz)) return true;
        return false;
    }

    /** Railing column whose blocks above are cleared with the between zone. */
    public boolean railingInBetween(int x, int z) {
        int dx = x - config.centerX(), dz = z - config.centerZ();
        return inBetween(dx, dz) && onRailing(dx, dz);
    }

    private boolean isRailing(int i, int dx, int dz) {
        HubHighway h = enabled[i];
        if (Math.abs(h.lateral(dx, dz)) != h.railingOffset()) return false;
        int s = h.step(h.along(dx, dz));
        if (s < 1 || s > lengths[i]) return false;
        // Another highway's road wins over a railing.
        for (int j = 0; j < enabled.length; j++) if (j != i && inBand(j, dx, dz, enabled[j].floorHalfWidth())) return false;
        return railingStarts[i] == 0 ? !inHub(dx, dz) : s >= railingStarts[i];
    }

    /** Highway whose corridor contains the column, or null (hub-only or unmapped). */
    public HubHighway highwayAt(int x, int z) {
        int dx = x - config.centerX(), dz = z - config.centerZ();
        for (int i = 0; i < enabled.length; i++) if (inBand(i, dx, dz, enabled[i].railingOffset())) return enabled[i];
        return null;
    }

    /** Every mapped position in the box (inclusive), column by column, bottom up. */
    public void forEachInBox(int minX, int minZ, int maxX, int maxZ, PositionConsumer out) {
        int cx = config.centerX(), cz = config.centerZ();
        minX = Math.max(minX, cx - extent);
        maxX = Math.min(maxX, cx + extent);
        minZ = Math.max(minZ, cz - extent);
        maxZ = Math.min(maxZ, cz + extent);
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) emitColumn(x, z, out);
        }
    }

    /** Every mapped position exactly once: hub columns, each highway's own columns, then the between columns. */
    public void forEach(PositionConsumer out) {
        int cx = config.centerX(), cz = config.centerZ();
        int r = Math.max(-1, config.hubRadius());
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) if (inHub(dx, dz)) emitColumn(cx + dx, cz + dz, out);
        }
        for (int i = 0; i < enabled.length; i++) {
            HubHighway h = enabled[i];
            int off = h.railingOffset();
            for (int s = 1; s <= lengths[i]; s++) {
                for (int u = h.firstU(s); u <= h.lastU(s); u++) {
                    for (int v = -off; v <= off; v++) {
                        if (h.diagonal && ((u ^ v) & 1) != 0) continue;
                        int dx = h.dx(u, v), dz = h.dz(u, v);
                        if (inHub(dx, dz) || ownedByEarlier(i, dx, dz)) continue;
                        emitColumn(cx + dx, cz + dz, out);
                    }
                }
            }
        }
        int b = config.between();
        for (int dx = -b; b > 0 && dx <= b; dx++) {
            for (int dz = -b; dz <= b; dz++) {
                if (!inHub(dx, dz) && highwayAt(cx + dx, cz + dz) == null) emitColumn(cx + dx, cz + dz, out);
            }
        }
    }

    private boolean ownedByEarlier(int i, int dx, int dz) {
        for (int j = 0; j < i; j++) if (inBand(j, dx, dz, enabled[j].railingOffset())) return true;
        return false;
    }

    private void emitColumn(int x, int z, PositionConsumer out) {
        int top = config.floorY() + Math.max(1, config.clearHeight());
        for (int y = config.floorY(); y <= top; y++) {
            Category c = classify(x, y, z);
            if (c != Category.NONE) out.accept(x, y, z, c);
        }
    }

    /** Like {@link #action(Category, BlockKind)}, but keeps valid blocks on any highway's railing line. */
    public Action action(int x, int y, int z, Category category, BlockKind kind) {
        Action a = action(category, kind);
        if (a != Action.MINE || kind != BlockKind.VALID || y - config.floorY() != 1) return a;
        return onRailingLine(x - config.centerX(), z - config.centerZ()) ? Action.OK : a;
    }

    /** On a railing line of any highway, enabled or not, and not on an enabled road. */
    private boolean onRailingLine(int dx, int dz) {
        for (int i = 0; i < enabled.length; i++) if (inBand(i, dx, dz, enabled[i].floorHalfWidth())) return false;
        // A wrong hub radius can reach past the highway length.
        int length = Math.max(Math.max(config.between(), 0), config.hubRadius());
        for (HubHighway h : HubHighway.values()) {
            if (Math.abs(h.lateral(dx, dz)) != h.railingOffset()) continue;
            int s = h.step(h.along(dx, dz));
            if (s >= 1 && s <= Math.max(length, config.highway(h).length())) return true;
        }
        return false;
    }

    public static Action action(Category category, BlockKind kind) {
        if (category == Category.NONE) return Action.OK;
        if (kind == BlockKind.UNLOADED) return Action.UNKNOWN;
        if (kind == BlockKind.UNBREAKABLE) return Action.SKIP;
        if (category == Category.CLEAR || category == Category.BETWEEN) {
            return switch (kind) {
                case AIR -> Action.OK;
                case FIRE -> Action.EXTINGUISH;
                case LIQUID -> Action.FILL_THEN_MINE;
                default -> Action.MINE;
            };
        }
        return switch (kind) {
            case VALID -> Action.OK;
            case SOLID -> Action.MINE_THEN_PLACE;
            default -> Action.PLACE;
        };
    }
}
