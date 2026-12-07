/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.utils.hub;

import xyz.thm.addon.settings.DescribedOption;

import java.util.Arrays;

/**
 * Immutable hub layout. {@code highways} is indexed by {@link HubHighway#ordinal()}. {@code between} is the
 * half side of the square, around the center, whose ground between highways is cleared; 0 = none.
 */
public record HubConfig(int centerX, int centerZ, int floorY, int clearHeight, int hubRadius, Shape shape,
                        Highway[] highways, int between) {
    public enum Shape implements DescribedOption {
        Square("Square floor plane."),
        Circle("Round floor plane.");

        private final String description;

        Shape(String description) {
            this.description = description;
        }

        @Override
        public String description() {
            return description;
        }
    }

    /** {@code railingStart} 0 = railings only outside the hub. */
    public record Highway(boolean enabled, int length, int railingStart) {}

    public HubConfig {
        if (highways.length != HubHighway.values().length) throw new IllegalArgumentException("Need 8 highways.");
        highways = highways.clone();
    }

    public static HubConfig defaults() {
        return uniform(0, 0, 119, 4, 5, Shape.Square, true, 128).withBetween(128);
    }

    public static HubConfig uniform(int cx, int cz, int floorY, int clearHeight, int radius, Shape shape,
                                    boolean enabled, int length) {
        Highway[] hw = new Highway[HubHighway.values().length];
        Arrays.fill(hw, new Highway(enabled, length, 0));
        return new HubConfig(cx, cz, floorY, clearHeight, radius, shape, hw, 0);
    }

    public Highway highway(HubHighway h) {
        return highways[h.ordinal()];
    }

    public HubConfig withHighway(HubHighway h, Highway value) {
        Highway[] hw = highways.clone();
        hw[h.ordinal()] = value;
        return new HubConfig(centerX, centerZ, floorY, clearHeight, hubRadius, shape, hw, between);
    }

    public HubConfig withCenter(int x, int z) {
        return new HubConfig(x, z, floorY, clearHeight, hubRadius, shape, highways, between);
    }

    public HubConfig withHub(int radius, Shape s) {
        return new HubConfig(centerX, centerZ, floorY, clearHeight, radius, s, highways, between);
    }

    public HubConfig withFloorY(int y) {
        return new HubConfig(centerX, centerZ, y, clearHeight, hubRadius, shape, highways, between);
    }

    public HubConfig withBetween(int halfSide) {
        return new HubConfig(centerX, centerZ, floorY, clearHeight, hubRadius, shape, highways, halfSide);
    }

    @Override
    public Highway[] highways() {
        return highways.clone();
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof HubConfig c && centerX == c.centerX && centerZ == c.centerZ && floorY == c.floorY
            && clearHeight == c.clearHeight && hubRadius == c.hubRadius && shape == c.shape
            && Arrays.equals(highways, c.highways) && between == c.between;
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(new int[] {centerX, centerZ, floorY, clearHeight, hubRadius, shape.ordinal(),
            Arrays.hashCode(highways), between});
    }

    @Override
    public String toString() {
        return "HubConfig[center=" + centerX + "," + centerZ + " floorY=" + floorY + " clear=" + clearHeight
            + " radius=" + hubRadius + " " + shape + " highways=" + Arrays.toString(highways) + " between=" + between + "]";
    }
}
