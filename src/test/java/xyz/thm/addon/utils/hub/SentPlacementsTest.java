/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.utils.hub;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SentPlacementsTest {
    @Test
    void eachStackDropAnswersOneSendOnlyOnce() {
        SentPlacements sent = new SentPlacements(10);
        // Two sends from a stack of 2 before the server answered either.
        sent.add(0, 2, 0);
        sent.add(0, 2, 0);
        sent.reconcile(1, slot -> 1);
        assertEquals(1, sent.inSlot(0));
        // No new answer: the same count must not free the second send.
        sent.reconcile(2, slot -> 1);
        assertEquals(1, sent.inSlot(0));
        sent.reconcile(3, slot -> 0);
        assertEquals(0, sent.size());
    }

    @Test
    void sendsExpireAndSlotsStaySeparate() {
        SentPlacements sent = new SentPlacements(10);
        sent.add(0, 5, 0);
        sent.add(1, 5, 8);
        sent.reconcile(11, slot -> 5);
        assertEquals(0, sent.inSlot(0));
        assertEquals(1, sent.inSlot(1));
    }

    @Test
    void aRefilledStackAnswersNothing() {
        SentPlacements sent = new SentPlacements(10);
        sent.add(0, 3, 0);
        sent.reconcile(1, slot -> 64);
        assertEquals(1, sent.inSlot(0));
    }
}
