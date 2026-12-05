/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.utils;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static xyz.thm.addon.settings.PacketPlacementSettings.Mode.*;

class PlacementPacerTest {
    @Test
    void paceReplacesLowerAndHigherLocalTickCaps() {
        assertEquals(9, PlacementUtils.placementsPerTick(Pace, 1));
        assertEquals(9, PlacementUtils.placementsPerTick(Pace, 30));
        assertEquals(1, PlacementUtils.placementsPerTick(Normal, 1));
        assertEquals(30, PlacementUtils.placementsPerTick(Direct, 30));
    }

    @Test
    void onlyPacedSendsShareNineSlotsAcrossModules() {
        PlacementPacer pacer = new PlacementPacer();
        long start = 40_000_000L;
        for (int i = 0; i < 4; i++) assertTrue(pacer.send(Pace, () -> start, () -> true));
        assertEquals(5, pacer.remaining(Pace, start));
        for (int i = 0; i < 12; i++) assertTrue(pacer.send(Direct, () -> start, () -> true));
        assertEquals(5, pacer.remaining(Pace, start));

        for (int i = 0; i < 5; i++) assertTrue(pacer.send(Pace, () -> start + 10_000_000, () -> true));
        assertFalse(pacer.send(Pace, () -> start + 309_999_999, () -> fail("Tenth paced placement dispatched")));
        assertTrue(pacer.send(Direct, () -> start + 309_999_999, () -> true));
        assertTrue(pacer.send(Normal, () -> start + 309_999_999, () -> true));
        assertEquals(0, pacer.remaining(Pace, start + 309_999_999));
        assertTrue(pacer.send(Pace, () -> start + 310_000_000, () -> true));
        assertEquals(8, pacer.remaining(Pace, start + 310_000_000));
    }

    @Test
    void rejectedSendsDoNotStartTheWindowOrSpendAPlacement() {
        PlacementPacer pacer = new PlacementPacer();
        assertFalse(pacer.send(Pace, () -> 10, () -> false));
        long first = 100_000_000L;
        assertTrue(pacer.send(Pace, () -> first, () -> true));
        assertFalse(pacer.send(Pace, () -> first + 10, () -> false));
        assertEquals(8, pacer.remaining(Pace, first + 309_999_999));
        pacer.reset();
        assertEquals(9, pacer.remaining(Pace, first + 310_000_000));
    }

    @Test
    void refillReturnsSlotsContinuouslyAndSendsOneTwoPerTickAfterTheBurst() {
        PlacementPacer pacer = new PlacementPacer();
        long tick = 50_000_000L;
        int burst = 0;
        while (pacer.send(Refill, () -> tick, () -> true)) burst++;
        assertEquals(9, burst);
        assertEquals(0, pacer.remaining(Refill, tick + 34_444_444));
        assertEquals(1, pacer.remaining(Refill, tick + 34_444_445));

        int total = 0;
        for (int i = 1; i <= 31; i++) {
            long now = tick * (i + 1);
            int sent = 0;
            while (pacer.send(Refill, () -> now, () -> true)) sent++;
            assertTrue(sent == 1 || sent == 2, "tick " + i + " sent " + sent);
            total += sent;
        }
        assertEquals(45, total, "31 ticks are 1550 ms, worth 45 placements at 9 per 310 ms");
    }

    @Test
    void strictStaysWithinSixPerTenTicksAndTenPerTwoSeconds() {
        PlacementPacer pacer = new PlacementPacer();
        int burst = 0;
        while (pacer.send(Strict, () -> 0, () -> true)) burst++;
        assertEquals(6, burst);
        assertEquals(0, pacer.remaining(Strict, 549_999_999));
        assertEquals(4, pacer.remaining(Strict, 550_000_000));

        int total = 6;
        for (long now = 550_000_000L; now < 2_100_000_000L; now += 50_000_000L) {
            long t = now;
            while (pacer.send(Strict, () -> t, () -> true)) total++;
        }
        assertEquals(10, total, "ten placements fill both 1 s buckets");
        assertEquals(6, pacer.remaining(Strict, 2_100_000_000L));
    }

    @Test
    void strictCountsPlacementsFromOtherPacedModes() {
        PlacementPacer pacer = new PlacementPacer();
        for (int i = 0; i < 6; i++) assertTrue(pacer.send(Burst, () -> 0, () -> true));
        assertFalse(pacer.send(Strict, () -> 0, () -> fail("Strict ignored Burst sends")));
    }

    @Test
    void paceAndRefillSpendTheSameSharedPlacements() {
        PlacementPacer pacer = new PlacementPacer();
        for (int i = 0; i < 9; i++) assertTrue(pacer.send(Pace, () -> 0, () -> true));
        assertFalse(pacer.send(Refill, () -> 0, () -> fail("Refill ignored Pace sends")));
        assertTrue(pacer.send(Refill, () -> 34_444_445, () -> true));
        assertFalse(pacer.send(Pace, () -> 34_444_445, () -> fail("Pace ignored a Refill send")));
    }
}
