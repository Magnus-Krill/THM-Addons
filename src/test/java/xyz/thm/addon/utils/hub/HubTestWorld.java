/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.utils.hub;

import meteordevelopment.meteorclient.utils.misc.HorizontalDirection;
import net.minecraft.core.BlockPos;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/** Netherrack world with a hub and highways built the way HighwayBuilder builds them. */
final class HubTestWorld implements BlockLookup {
    static final int FLOOR = 119;

    private final Map<Long, BlockKind> blocks = new HashMap<>();
    private final int loadedRadius;

    HubTestWorld(int loadedRadius) {
        this.loadedRadius = loadedRadius;
    }

    @Override
    public BlockKind kind(int x, int y, int z) {
        if (Math.max(Math.abs(x), Math.abs(z)) > loadedRadius) return BlockKind.UNLOADED;
        return blocks.getOrDefault(BlockPos.asLong(x, y, z), BlockKind.SOLID);
    }

    void set(int x, int y, int z, BlockKind kind) {
        blocks.put(BlockPos.asLong(x, y, z), kind);
    }

    /** Full floor plane with four blocks of air above; replaces railings built inside it. */
    HubTestWorld hub(int cx, int cz, int radius, boolean circle) {
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (circle && dx * dx + dz * dz > radius * radius + radius) continue;
                set(cx + dx, FLOOR, cz + dz, BlockKind.VALID);
                for (int y = FLOOR + 1; y <= FLOOR + 4; y++) set(cx + dx, y, cz + dz, BlockKind.AIR);
            }
        }
        return this;
    }

    /** Builds {@code steps} rows from {@code (cx, cz)}; railings only from {@code railingFrom} on. */
    HubTestWorld highway(HorizontalDirection dir, int cx, int cz, int steps, int railingFrom) {
        Footprint f = Footprint.of(dir, cx, FLOOR + 1, cz, steps, 4);
        for (BlockPos p : f.clear) if (kind(p.getX(), p.getY(), p.getZ()) != BlockKind.VALID) set(p.getX(), p.getY(), p.getZ(), BlockKind.AIR);
        for (BlockPos p : f.floor) set(p.getX(), p.getY(), p.getZ(), BlockKind.VALID);
        for (int i = 0; i < f.railingSteps.length; i++) {
            BlockPos p = f.railingList[i];
            set(p.getX(), p.getY(), p.getZ(), f.railingSteps[i] >= railingFrom ? BlockKind.VALID : BlockKind.AIR);
        }
        return this;
    }

    HubTestWorld allHighways(int cx, int cz, int steps) {
        for (HorizontalDirection d : HorizontalDirection.values()) highway(d, cx, cz, steps, 1);
        return this;
    }

    /** Knocks holes into a fraction of the hub floor. */
    HubTestWorld holes(int cx, int cz, int radius, double share, long seed) {
        Random random = new Random(seed);
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (random.nextDouble() < share) set(cx + dx, FLOOR, cz + dz, BlockKind.AIR);
            }
        }
        return this;
    }

    /**
     * Replays HighwayBuilder's StraightBlockPosProvider / DiagonalBlockPosProvider for width 5:
     * getFloor(), getRailings(0), getFront() and getRailings(1) (mine-above-railings), stepping the
     * player one block along {@code dir} per row.
     */
    static final class Footprint {
        final Set<BlockPos> floor = new LinkedHashSet<>();
        final Set<BlockPos> railing = new LinkedHashSet<>();
        final Set<BlockPos> clear = new LinkedHashSet<>();
        BlockPos[] railingList;
        int[] railingSteps;

        static Footprint of(HorizontalDirection dir, int px, int py, int pz, int steps, int height) {
            Footprint f = new Footprint();
            HorizontalDirection left = dir.rotateLeftSkipOne(), right = left.opposite();
            int widthLeft = 2, widthRight = 2, width = 5;
            var rails = new java.util.ArrayList<BlockPos>();
            var railSteps = new java.util.ArrayList<Integer>();
            for (int k = 0; k < steps; k++) {
                int x = px + dir.offsetX * k, z = pz + dir.offsetZ * k;
                BlockPos player = new BlockPos(x, py, z);
                if (!dir.diagonal) {
                    BlockPos base = off(off(player, dir, 1), left, widthLeft);
                    for (int w = 0; w < width; w++) {
                        BlockPos col = off(base, right, w);
                        f.floor.add(col.below());
                        for (int y = 0; y < height; y++) f.clear.add(col.above(y));
                    }
                    BlockPos l = off(off(player, dir, 1), left, widthLeft + 1);
                    BlockPos r = off(off(player, dir, 1), right, widthRight + 1);
                    for (BlockPos rail : new BlockPos[] {l, r}) {
                        f.railing.add(rail);
                        rails.add(rail);
                        railSteps.add(k + 1);
                        for (int y = 1; y < height; y++) f.clear.add(rail.above(y));
                    }
                } else {
                    BlockPos first = off(off(player, dir.rotateLeft(), 1), left, widthLeft - 1);
                    BlockPos second = off(off(player, dir, 1), left, widthLeft);
                    for (int i = 0; i < 2; i++) {
                        BlockPos base = i == 0 ? first : second;
                        for (int w = 0; w < (i == 0 ? width - 1 : width); w++) {
                            BlockPos col = off(base, right, w);
                            f.floor.add(col.below());
                            for (int y = 0; y < height; y++) f.clear.add(col.above(y));
                        }
                    }
                    BlockPos l = off(off(player, dir.rotateLeft(), 1), left, widthLeft);
                    BlockPos r = off(off(player, dir.rotateRight(), 1), right, widthRight);
                    for (BlockPos rail : new BlockPos[] {l, r}) {
                        f.railing.add(rail);
                        rails.add(rail);
                        railSteps.add(k + 1);
                        for (int y = 1; y < height; y++) f.clear.add(rail.above(y));
                    }
                }
            }
            f.railingList = rails.toArray(new BlockPos[0]);
            f.railingSteps = railSteps.stream().mapToInt(Integer::intValue).toArray();
            return f;
        }

        private static BlockPos off(BlockPos p, HorizontalDirection d, int n) {
            return p.offset(d.offsetX * n, 0, d.offsetZ * n);
        }
    }
}
