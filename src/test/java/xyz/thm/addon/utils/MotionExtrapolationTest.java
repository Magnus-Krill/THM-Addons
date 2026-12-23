/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.utils;

import net.minecraft.world.entity.PositionPath;
import net.minecraft.world.entity.PositionStep;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class MotionExtrapolationTest {
    @Test
    void velocityComesFromTheLastServerStep() {
        PositionStep turn = new PositionStep(new Vec3(1, 0, 0), 2), last = new PositionStep(new Vec3(1, 0, 0.5), 1);
        assertEquals(new Vec3(0.5, 0, 0), MotionExtrapolation.velocity(Vec3.ZERO, PositionPath.stepped(List.of(turn))));
        assertEquals(new Vec3(0, 0, 0.5), MotionExtrapolation.velocity(Vec3.ZERO, PositionPath.stepped(List.of(turn, last))));
        assertNull(MotionExtrapolation.velocity(null, PositionPath.stepped(List.of(turn))));
        assertNull(MotionExtrapolation.velocity(Vec3.ZERO, PositionPath.of(last.position())));
    }
}
