/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
 */

package xyz.thm.addon.utils.server;

import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.events.game.GameJoinedEvent;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.misc.AutoReconnect;
import meteordevelopment.orbit.EventHandler;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import xyz.thm.addon.THMAddon;

/**
 * Adds a fast fallback for short network failures that Meteor's AutoReconnect can miss when it
 * is disabled or configured with a long delay. Intentional restart delays and user-driven AutoLog
 * disconnects remain under their existing owners.
 */
public final class AutoReconnectFallbackService {
    public enum DisconnectAction {
        QUICK_RETRY,
        USE_CONFIGURED_RETRY,
        DO_NOT_RETRY,
        RESPECT_AUTO_LOG
    }

    private static final long QUICK_RETRY_DELAY_MS = 3_500L;
    private static final long MAX_RETRY_DELAY_MS = 30_000L;

    private static volatile AutoReconnectFallbackService INSTANCE;

    private DisconnectedScreen activeDisconnectedScreen;
    private long nextAttemptAtMs;
    private boolean retrySessionActive;
    private boolean autoReconnectWasActive;
    private int retryAttempts;
    private AutoReconnect managedAutoReconnect;

    private AutoReconnectFallbackService() {
        MeteorClient.EVENT_BUS.subscribe(this);
        ClientTickEvents.END_CLIENT_TICK.register(this::onClientTick);
    }

    public static AutoReconnectFallbackService getInstance() {
        if (INSTANCE == null) {
            synchronized (AutoReconnectFallbackService.class) {
                if (INSTANCE == null) INSTANCE = new AutoReconnectFallbackService();
            }
        }
        return INSTANCE;
    }

    /**
     * Called by the THM DisconnectedScreen mixin once the disconnect reason is available.
     * Ordinary/transient failures retry after a short delay. Restart messages keep the configured
     * Meteor/THM delay, while permanent failures and AutoLog are not retried.
     */
    public void onDisconnectedScreenOpened(DisconnectedScreen screen, String reason) {
        if (screen == null) return;

        boolean reconnectServiceArmed = ServerReconnectService.getInstance().isReconnectArmed();
        DisconnectAction action = resolveDisconnectAction(reason, reconnectServiceArmed);
        if (action == DisconnectAction.RESPECT_AUTO_LOG) {
            // AutoLog intentionally owns this logout and may have disabled AutoReconnect itself.
            clearRetrySession();
            return;
        }

        AutoReconnect autoReconnect = Modules.get().get(AutoReconnect.class);
        if (action == DisconnectAction.DO_NOT_RETRY) {
            ServerReconnectService.getInstance().abortReconnectForNonRetryableDisconnect(reason);
            if (autoReconnect != null && autoReconnect.isActive()) autoReconnect.disable();
            clearRetrySession();
            THMAddon.LOG.warn("[THM/Reconnect] Automatic retry stopped; this disconnect needs manual action: {}", safeReason(reason));
            return;
        }

        if (autoReconnect == null || autoReconnect.lastServerConnection == null) {
            THMAddon.LOG.warn("[THM/Reconnect] Cannot retry because Meteor has no saved server connection.");
            return;
        }

        if (action == DisconnectAction.USE_CONFIGURED_RETRY) {
            // Do not replace the longer delay selected for a planned server restart.
            if (!autoReconnect.isActive()) autoReconnect.enable();
            clearRetrySession();
            return;
        }

        if (!retrySessionActive) {
            retrySessionActive = true;
            autoReconnectWasActive = autoReconnect.isActive();
            managedAutoReconnect = autoReconnect;
        }

        activeDisconnectedScreen = screen;
        nextAttemptAtMs = System.currentTimeMillis() + retryDelayMsForAttempt(retryAttempts);

        // The fallback performs the quick attempt itself. Disable Meteor's screen-local timer
        // during this short cycle so the two retry mechanisms cannot race each other.
        if (autoReconnect.isActive()) autoReconnect.disable();
    }

    @EventHandler
    private void onGameJoined(GameJoinedEvent event) {
        finishRetryAfterJoin();
    }

    private void finishRetryAfterJoin() {
        if (!retrySessionActive) return;
        boolean reconnectFlowStillOwnsModule = ServerReconnectService.getInstance().isReconnectArmed();
        boolean shouldBeActive = autoReconnectWasActive || reconnectFlowStillOwnsModule;
        restoreAutoReconnectState(shouldBeActive);
        clearRetrySession();
    }

    private void onClientTick(Minecraft client) {
        if (!retrySessionActive) return;

        if (client.player != null && client.level != null) {
            finishRetryAfterJoin();
            return;
        }

        if (client.gui.screen() instanceof ConnectScreen) return;

        if (client.gui.screen() != activeDisconnectedScreen) {
            // The player left the disconnect screen rather than retrying.
            restoreAutoReconnectState(autoReconnectWasActive);
            clearRetrySession();
            return;
        }

        if (managedAutoReconnect != null && managedAutoReconnect.isActive()) {
            managedAutoReconnect.disable();
        }

        long now = System.currentTimeMillis();
        if (now < nextAttemptAtMs) return;

        AutoReconnect autoReconnect = Modules.get().get(AutoReconnect.class);
        if (autoReconnect == null || autoReconnect.lastServerConnection == null) return;

        var lastServer = autoReconnect.lastServerConnection;
        retryAttempts++;
        nextAttemptAtMs = now + retryDelayMsForAttempt(retryAttempts);
        THMAddon.LOG.info("[THM/Reconnect] Retrying saved server connection after a transient disconnect.");
        try {
            ConnectScreen.startConnecting(
                new TitleScreen(),
                client,
                lastServer.left(),
                lastServer.right(),
                false,
                null
            );
        } catch (Throwable error) {
            THMAddon.LOG.warn("[THM/Reconnect] Failed to start automatic retry; another attempt will be made.", error);
        }
    }

    private void restoreAutoReconnectState(boolean shouldBeActive) {
        AutoReconnect autoReconnect = managedAutoReconnect;
        if (autoReconnect == null) return;
        if (shouldBeActive) autoReconnect.enable();
        else autoReconnect.disable();
    }

    private void clearRetrySession() {
        activeDisconnectedScreen = null;
        nextAttemptAtMs = 0L;
        retrySessionActive = false;
        autoReconnectWasActive = false;
        retryAttempts = 0;
        managedAutoReconnect = null;
    }

    static long retryDelayMsForAttempt(int attempt) {
        int shift = Math.max(0, Math.min(attempt, 3));
        return Math.min(MAX_RETRY_DELAY_MS, QUICK_RETRY_DELAY_MS * (1L << shift));
    }

    static DisconnectAction resolveDisconnectAction(String reason, boolean reconnectServiceArmed) {
        DisconnectAction action = classifyDisconnect(reason);
        if (action == DisconnectAction.QUICK_RETRY
            && reconnectServiceArmed
            && !isExplicitTransientNetworkFailure(reason)) {
            return DisconnectAction.USE_CONFIGURED_RETRY;
        }
        return action;
    }

    private static boolean isExplicitTransientNetworkFailure(String reason) {
        String lower = reason == null ? "" : reason.toLowerCase(java.util.Locale.ROOT);
        return containsAny(lower,
            "timed out",
            "timeout",
            "connection reset",
            "connection refused",
            "connection closed",
            "connection lost",
            "connection aborted",
            "forcibly closed",
            "broken pipe",
            "network is unreachable",
            "no route to host",
            "end of stream",
            "socketexception",
            "connectexception",
            "read timed out",
            "failed to connect",
            "unknownhostexception",
            "no such host",
            "temporary failure in name resolution"
        );
    }

    static DisconnectAction classifyDisconnect(String reason) {
        String lower = reason == null ? "" : reason.toLowerCase(java.util.Locale.ROOT);

        if (lower.contains("[autolog]")) return DisconnectAction.RESPECT_AUTO_LOG;

        if (containsAny(lower,
            "server restart detected",
            "server is restarting",
            "restarting server"
        )) return DisconnectAction.USE_CONFIGURED_RETRY;

        if (containsAny(lower,
            "banned",
            "not whitelisted",
            "whitelist",
            "invalid session",
            "incorrect password",
            "wrong password",
            "invalid password",
            "anti bot protection",
            "anti-bot protection",
            "verification required",
            "outdated client",
            "outdated server",
            "incompatible client",
            "incompatible server",
            "incompatible version",
            "too many login attempts"
        )) return DisconnectAction.DO_NOT_RETRY;

        // Unknown disconnects default to retry: this covers short internet drops, timeouts,
        // connection resets, refused connections, and temporary server-side failures.
        return DisconnectAction.QUICK_RETRY;
    }

    private static boolean containsAny(String text, String... fragments) {
        for (String fragment : fragments) {
            if (text.contains(fragment)) return true;
        }
        return false;
    }

    private static String safeReason(String reason) {
        if (reason == null || reason.isBlank()) return "unknown disconnect reason";
        String cleaned = reason.replace('\n', ' ').replace('\r', ' ').trim();
        return cleaned.length() <= 240 ? cleaned : cleaned.substring(0, 237) + "...";
    }
}
