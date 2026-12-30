/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.utils;

import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;

public final class BoatPlacement {
    private BoatPlacement() {
    }

    /** Hit on the first cell outside the clicked face that the box leaves free, or null if the ray misses. */
    public static BlockHitResult hit(AABB box, Vec3 eye, Vec3 location) {
        BlockHitResult face = AABB.clip(List.of(box), eye, eye.lerp(location, 1.01), BlockPos.ZERO);
        if (face == null) return null;

        Vec3 point = face.getLocation();
        BlockPos pos = BlockPos.containing(point.add(Vec3.atLowerCornerOf(face.getDirection().getUnitVec3i()).scale(1e-4)));
        // Boats block placement inside their own box.
        if (box.intersects(new AABB(pos))) pos = pos.relative(face.getDirection());

        // The server rejects click points too far from the clicked block.
        Vec3 click = new Vec3(
            Mth.clamp(point.x, pos.getX(), pos.getX() + 1.0),
            Mth.clamp(point.y, pos.getY(), pos.getY() + 1.0),
            Mth.clamp(point.z, pos.getZ(), pos.getZ() + 1.0));
        return new BlockHitResult(click, face.getDirection(), pos, false);
    }
}
