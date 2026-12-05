/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
 */

package xyz.thm.addon.utils;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SustainedActionLimiterTest {
    @Test
    void enforcesPerSecondCapAndRefillsAfterOneSecondWindow() {
        SustainedActionLimiter limiter = new SustainedActionLimiter();
        long t0 = 1_000_000_000L;

        for (int i = 0; i < 25; i++) {
            assertTrue(limiter.tryAcquire(25.0, t0 + i * 1_000_000L));
        }
        assertFalse(limiter.tryAcquire(25.0, t0 + 100_000_000L));
        assertEquals(0, limiter.available(25.0, t0 + 500_000_000L));
        assertEquals(25, limiter.usedInWindow(t0 + 500_000_000L));

        // Once the first timestamps age past 1s, capacity reopens smoothly.
        assertTrue(limiter.tryAcquire(25.0, t0 + 1_000_000_000L));
    }

    @Test
    void zeroLimitDisablesThrottling() {
        SustainedActionLimiter limiter = new SustainedActionLimiter();
        assertEquals(Integer.MAX_VALUE, limiter.available(0.0, 0L));
        assertTrue(limiter.tryAcquire(0.0, 0L));
    }
}
