/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.modules;

import org.junit.jupiter.api.Test;
import xyz.thm.addon.utils.BreakPredictor;
import net.minecraft.core.BlockPos;

import static org.junit.jupiter.api.Assertions.*;

class PvpSyncTest {
    private static final long MS = 1_000_000L;

    @Test void yawWindowLimitsShortBurstsAndTheWholeSecond() {
        PvpSync.YawWindow window = new PvpSync.YawWindow();
        assertTrue(window.allows(0, 90, 290));
        assertFalse(window.allows(0, 100, 290), "100 degrees in a third of a second is 300/s");

        window.add(0, 90);
        assertFalse(window.allows(100 * MS, 10, 290));
        // The burst left the short window but still counts for the whole second.
        assertTrue(window.allows(400 * MS, 90, 290));
        window.add(400 * MS, 90);
        window.add(800 * MS, 90);
        assertFalse(window.allows(900 * MS, 30, 290));
        assertTrue(window.allows(1_200 * MS, 30, 290));
    }

    @Test void untilDueCountsDownToTheEarliestBreak() {
        BreakPredictor breaks = new BreakPredictor();
        BlockPos pos = new BlockPos(0, 64, 0);
        assertEquals(Long.MAX_VALUE, breaks.untilDue(0, 0));
        breaks.stage(pos, 0, 0);
        breaks.stage(pos, 1, 100 * MS);
        // 70% lands at 700 ms; one tick and a 100 ms lead earlier.
        assertEquals(450 * MS, breaks.untilDue(100 * MS, 100 * MS));
        assertTrue(breaks.due(550 * MS, 100 * MS).contains(pos));
    }
}
