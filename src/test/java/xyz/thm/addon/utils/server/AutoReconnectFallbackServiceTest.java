/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 */

package xyz.thm.addon.utils.server;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static xyz.thm.addon.utils.server.AutoReconnectFallbackService.DisconnectAction.*;

class AutoReconnectFallbackServiceTest {
    @Test
    void transientNetworkFailuresRetryQuicklyByDefault() {
        assertEquals(QUICK_RETRY, AutoReconnectFallbackService.classifyDisconnect("Connection timed out"));
        assertEquals(QUICK_RETRY, AutoReconnectFallbackService.classifyDisconnect("Connection reset by peer"));
        assertEquals(QUICK_RETRY, AutoReconnectFallbackService.classifyDisconnect("Network is unreachable"));
        assertEquals(QUICK_RETRY, AutoReconnectFallbackService.classifyDisconnect("Temporary server error"));
        assertEquals(QUICK_RETRY, AutoReconnectFallbackService.classifyDisconnect(null));
    }

    @Test
    void repeatedFailuresUseBoundedBackoff() {
        assertEquals(3_500L, AutoReconnectFallbackService.retryDelayMsForAttempt(0));
        assertEquals(7_000L, AutoReconnectFallbackService.retryDelayMsForAttempt(1));
        assertEquals(14_000L, AutoReconnectFallbackService.retryDelayMsForAttempt(2));
        assertEquals(28_000L, AutoReconnectFallbackService.retryDelayMsForAttempt(3));
        assertEquals(28_000L, AutoReconnectFallbackService.retryDelayMsForAttempt(20));
    }

    @Test
    void armedRecoveryKeepsItsConfiguredDelayForAmbiguousDisconnects() {
        assertEquals(USE_CONFIGURED_RETRY,
            AutoReconnectFallbackService.resolveDisconnectAction("Disconnected", true));
        assertEquals(QUICK_RETRY,
            AutoReconnectFallbackService.resolveDisconnectAction("Connection reset by peer", true));
        assertEquals(QUICK_RETRY,
            AutoReconnectFallbackService.resolveDisconnectAction("Connection timed out", true));
        assertEquals(DO_NOT_RETRY,
            AutoReconnectFallbackService.resolveDisconnectAction("You are banned", true));
    }

    @Test
    void plannedServerRestartsKeepTheirConfiguredDelay() {
        assertEquals(USE_CONFIGURED_RETRY,
            AutoReconnectFallbackService.classifyDisconnect("Server restart detected"));
    }

    @Test
    void autologDisconnectsRemainUnderAutologControl() {
        assertEquals(RESPECT_AUTO_LOG,
            AutoReconnectFallbackService.classifyDisconnect("[AutoLog] Health was lower than 6."));
    }

    @Test
    void permanentDisconnectReasonsRequireManualAction() {
        assertEquals(DO_NOT_RETRY, AutoReconnectFallbackService.classifyDisconnect("You are banned from this server"));
        assertEquals(DO_NOT_RETRY, AutoReconnectFallbackService.classifyDisconnect("You are not whitelisted"));
        assertEquals(DO_NOT_RETRY, AutoReconnectFallbackService.classifyDisconnect("Invalid session"));
        assertEquals(DO_NOT_RETRY, AutoReconnectFallbackService.classifyDisconnect("6b6t Anti Bot Protection"));
        assertEquals(DO_NOT_RETRY, AutoReconnectFallbackService.classifyDisconnect("Outdated client"));
        assertEquals(DO_NOT_RETRY, AutoReconnectFallbackService.classifyDisconnect("Incompatible version"));
    }
}
