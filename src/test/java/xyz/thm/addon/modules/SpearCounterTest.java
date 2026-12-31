/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.modules;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpearCounterTest {
    private static final Vec3 AHEAD = new Vec3(0, 0, 24.5);

    @Test
    void timesAHeadOnCharge() {
        assertEquals(10, SpearCounter.ticksUntilContact(AHEAD, new Vec3(0, 0, -2)), 1e-9);
        assertEquals(0, SpearCounter.ticksUntilContact(new Vec3(0, 0, 3), new Vec3(0, 0, -2)), 1e-9);
    }

    @Test
    void ignoresPassingRetreatingAndSlowPlayers() {
        for (Vec3 velocity : new Vec3[] {new Vec3(2, 0, -1), new Vec3(0, 0, 2), new Vec3(0, 0, -0.2), Vec3.ZERO})
            assertTrue(Double.isInfinite(SpearCounter.ticksUntilContact(AHEAD, velocity)), velocity.toString());
    }

    @Test
    void aimNeverLeadsPastUs() {
        assertEquals(new Vec3(0, 0, 20.5), SpearCounter.lead(AHEAD, new Vec3(0, 0, -2), 2));
        assertEquals(2, SpearCounter.lead(new Vec3(0, 0, 5), new Vec3(0, 0, -3), 10).z, 1e-9);
    }

    @Test
    void raisedSpearsCountFromEveryAngleButChargesComeFirst() {
        double none = Double.POSITIVE_INFINITY;
        double circling = SpearCounter.urgency(true, none, 10, 15);
        assertTrue(Double.isFinite(circling));
        assertTrue(SpearCounter.urgency(false, 14, 40, 15) < circling);
        assertTrue(circling < SpearCounter.urgency(true, none, 30, 15));
        assertTrue(Double.isInfinite(SpearCounter.urgency(false, none, 5, 15)));
    }
}
