/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.modules;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AutoMaceTest {
    private static final AABB TARGET = new AABB(-0.3, 64, -0.3, 0.3, 65.8, 0.3);

    private static AutoMace.Aim aim(Vec3 from, Vec3 velocity, int boost, Vec3 targetVelocity, java.util.function.Predicate<AABB> free) {
        return AutoMace.aim(from, velocity, 0.08, boost, 0.4, TARGET, targetVelocity, 3, free);
    }

    @Test
    void divesHitFromAboveAndFromTheSide() {
        assertTrue(aim(new Vec3(0, 94, 0), new Vec3(0, 1.5, 0), 20, Vec3.ZERO, box -> true).hitTick() > 0);
        assertTrue(aim(new Vec3(12, 94, -5), new Vec3(0.3, 1.2, 0), 20, Vec3.ZERO, box -> true).hitTick() > 0);
        assertTrue(aim(new Vec3(10, 94, 0), Vec3.ZERO, 0, new Vec3(0, 0, 0.28), box -> true).hitTick() > 0);
    }

    @Test
    void blockedPathsAreNotHits() {
        assertEquals(-1, aim(new Vec3(0, 94, 0), Vec3.ZERO, 20, Vec3.ZERO, box -> box.minY > 80).hitTick());
        // A roof over the target leaves only the way in from the side.
        AABB roof = new AABB(-2, 70, -2, 2, 71, 2);
        var side = aim(new Vec3(0, 94, 0), Vec3.ZERO, 20, Vec3.ZERO, box -> !box.intersects(roof));
        assertNotEquals(90, side.pitch());
    }

    @Test
    void straightDownGlideOnlyFalls() {
        Vec3 velocity = AutoMace.glide(Vec3.ZERO, new Vec3(0, -1, 0), 90, 0.08);
        assertEquals(-0.0784, velocity.y, 1e-6);
        assertEquals(0, velocity.horizontalDistance(), 1e-9);
    }

    @Test
    void densityWinsOnHighFallsAndBreachOnShortOnesAgainstArmor() {
        assertTrue(AutoMace.smashDamage(30, 5, 0, 0, 0) > AutoMace.smashDamage(30, 0, 4, 0, 0));
        assertTrue(AutoMace.smashDamage(3, 0, 4, 20, 12) > AutoMace.smashDamage(3, 5, 0, 20, 12));
    }
}
