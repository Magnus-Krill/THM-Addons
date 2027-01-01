/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.utils.server;

import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static xyz.thm.addon.utils.server.QuickReconnect.Action.*;

class QuickReconnectTest {
    private static QuickReconnect.Action classify(String reason) {
        return QuickReconnect.classify(Component.literal(reason));
    }

    @Test
    void networkFailuresRetryQuickly() {
        assertEquals(QUICK, classify("Connection timed out"));
        assertEquals(QUICK, classify("Internal Exception: java.net.SocketException: Connection reset"));
        assertEquals(QUICK, QuickReconnect.classify(Component.translatable("disconnect.timeout")));
        assertEquals(QUICK, QuickReconnect.classify(Component.translatable("disconnect.endOfStream")));
    }

    @Test
    void unknownAndRestartDisconnectsKeepTheConfiguredDelay() {
        assertEquals(CONFIGURED, classify("Disconnected"));
        assertEquals(CONFIGURED, classify("Server restart detected"));
    }

    @Test
    void moduleDisconnectsNeverRetryQuickly() {
        assertEquals(CONFIGURED, classify("[AutoLog] Health was lower than 6."));
        assertEquals(CONFIGURED, classify("[THM Highway Builder] Restock timed out."));
        assertEquals(CONFIGURED, classify("THMHwyMonitor Safety Stop: realign timed out"));
    }

    @Test
    void permanentDisconnectsStop() {
        assertEquals(STOP, classify("You are banned from this server"));
        assertEquals(STOP, classify("6b6t Anti Bot Protection"));
        assertEquals(STOP, classify("Incorrect password"));
    }

    @Test
    void backoffIsBounded() {
        assertEquals(3_500L, QuickReconnect.delayMs(0));
        assertEquals(7_000L, QuickReconnect.delayMs(1));
        assertEquals(28_000L, QuickReconnect.delayMs(20));
    }
}
