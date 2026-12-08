/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.utils.hub;

/** The eight highways leaving a hub. Lateral units follow HighwayBuilder's {@code rotateLeftSkipOne()}. */
public enum HubHighway {
    PX("+X", 1, 0, 0, -1),
    NX("-X", -1, 0, 0, 1),
    PZ("+Z", 0, 1, 1, 0),
    NZ("-Z", 0, -1, -1, 0),
    PXPZ("+X+Z", 1, 1, 1, -1),
    PXNZ("+X-Z", 1, -1, -1, -1),
    NXPZ("-X+Z", -1, 1, 1, 1),
    NXNZ("-X-Z", -1, -1, -1, 1);

    public final String id;
    public final int ax, az, lx, lz;
    public final boolean diagonal;

    HubHighway(String id, int ax, int az, int lx, int lz) {
        this.id = id;
        this.ax = ax;
        this.az = az;
        this.lx = lx;
        this.lz = lz;
        this.diagonal = ax != 0 && az != 0;
    }

    public int along(int dx, int dz) {
        return ax * dx + az * dz;
    }

    public int lateral(int dx, int dz) {
        return lx * dx + lz * dz;
    }

    /** Step index of an along coordinate; 0 or less is behind the hub center. */
    public int step(int u) {
        if (u < 1) return 0;
        return diagonal ? (u + 1) / 2 : u;
    }

    /** Largest |lateral| of a floor block. */
    public int floorHalfWidth() {
        return diagonal ? 4 : 2;
    }

    /** |lateral| of the railings. */
    public int railingOffset() {
        return diagonal ? 5 : 3;
    }

    /** Relative x of the column at step {@code s}'s along index {@code u} and lateral {@code v}. */
    public int dx(int u, int v) {
        // Diagonal: a and l are orthogonal with |a|² = |l|² = 2, so divide by 2; u and v share parity.
        return diagonal ? (ax * u + lx * v) / 2 : ax * u + lx * v;
    }

    public int dz(int u, int v) {
        return diagonal ? (az * u + lz * v) / 2 : az * u + lz * v;
    }

    /** First and last along index of step {@code s}. */
    public int firstU(int s) {
        return diagonal ? 2 * s - 1 : s;
    }

    public int lastU(int s) {
        return diagonal ? 2 * s : s;
    }

    public static HubHighway byId(String id) {
        for (HubHighway h : values()) if (h.id.equals(id)) return h;
        return null;
    }
}
