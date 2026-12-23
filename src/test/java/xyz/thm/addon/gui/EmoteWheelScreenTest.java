/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.gui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class EmoteWheelScreenTest {
    @Test
    void slotsRunClockwiseFromTheTopAroundAnEmptyCenter() {
        assertEquals(-1, EmoteWheelScreen.slotAt(0, 0, 50));
        assertEquals(-1, EmoteWheelScreen.slotAt(30, 30, 50));
        assertEquals(0, EmoteWheelScreen.slotAt(0, -80, 50));
        assertEquals(0, EmoteWheelScreen.slotAt(-10, -80, 50));
        assertEquals(1, EmoteWheelScreen.slotAt(80, -80, 50));
        assertEquals(2, EmoteWheelScreen.slotAt(80, 0, 50));
        assertEquals(4, EmoteWheelScreen.slotAt(0, 80, 50));
        assertEquals(6, EmoteWheelScreen.slotAt(-80, 0, 50));
        assertEquals(7, EmoteWheelScreen.slotAt(-500, -500, 50));
    }
}
