/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.utils;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BoatPlacementTest {
    private static final AABB BOAT = new AABB(-0.1875, 64, -0.1875, 1.1875, 64.5625, 1.1875);

    private static void check(Vec3 eye, Vec3 location, BlockPos pos, Direction face) {
        BlockHitResult hit = BoatPlacement.hit(BOAT, eye, location);
        assertEquals(pos, hit.getBlockPos());
        assertEquals(face, hit.getDirection());
        assertFalse(BOAT.intersects(new AABB(pos)));
        Vec3 offset = hit.getLocation().subtract(Vec3.atCenterOf(pos));
        assertTrue(Math.abs(offset.x) <= 0.5 && Math.abs(offset.y) <= 0.5 && Math.abs(offset.z) <= 0.5);
    }

    @Test
    void placesOnTopAndBesideTheBoat() {
        check(new Vec3(0.5, 66, 0.5), new Vec3(0.5, 64.5625, 0.5), new BlockPos(0, 65, 0), Direction.UP);
        check(new Vec3(3, 64.3, 0.5), new Vec3(1.1875, 64.3, 0.5), new BlockPos(2, 64, 0), Direction.EAST);
        check(new Vec3(-2, 64.3, 0.5), new Vec3(-0.1875, 64.3, 0.5), new BlockPos(-2, 64, 0), Direction.WEST);
    }

    @Test
    void ignoresRaysThatMiss() {
        assertNull(BoatPlacement.hit(BOAT, new Vec3(3, 66, 0.5), new Vec3(1.5, 66, 0.5)));
    }
}
