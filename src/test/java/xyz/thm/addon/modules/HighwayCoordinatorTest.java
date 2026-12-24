/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.modules;

import meteordevelopment.meteorclient.utils.misc.HorizontalDirection;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HighwayCoordinatorTest {
    @Test
    void readsTheAssignedHighwayFromKitbotReplies() {
        String going = "KitBot1 whispers: Going to highway %s, please wait to teleport";
        assertEquals(HorizontalDirection.NorthWest, HighwayCoordinator.assignedDirection(going.formatted("dugNW"), true));
        assertEquals(HorizontalDirection.South, HighwayCoordinator.assignedDirection(going.formatted("S"), false));
        assertEquals(HorizontalDirection.East, HighwayCoordinator.assignedDirection("Bot has arrived at highway E, you may teleport", false));
        assertNull(HighwayCoordinator.assignedDirection(going.formatted("dugNW"), false));
        assertNull(HighwayCoordinator.assignedDirection(going.formatted("backE"), false));
        assertNull(HighwayCoordinator.assignedDirection("Cooldown 5s, you have been added to the queue (position 1)", false));
        assertNull(HighwayCoordinator.assignedDirection(null, false));
        assertEquals(HorizontalDirection.SouthEast, HighwayCoordinator.heading("SE"));
        assertNull(HighwayCoordinator.heading(null));
    }
}
