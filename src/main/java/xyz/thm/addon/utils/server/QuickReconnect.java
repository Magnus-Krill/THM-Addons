/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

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
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import xyz.thm.addon.THMAddon;

import java.util.Locale;

/**
 * Shortens AutoReconnect's delay after network failures and stops it on kicks a retry cannot fix.
 * By Vortex7171.
 */
public final class QuickReconnect {
    enum Action { QUICK, CONFIGURED, STOP }

    private static final long BASE_DELAY_MS = 3_500L;
    private static final String[] PERMANENT = {
        "banned", "whitelist", "invalid session", "incorrect password", "wrong password", "invalid password",
        "anti bot protection", "anti-bot protection", "verification required", "outdated client", "outdated server",
        "incompatible client", "incompatible server", "incompatible version", "too many login attempts"
    };
    private static final String[] TRANSIENT = {
        "timed out", "timeout", "connection reset", "connection refused", "connection closed", "connection lost",
        "connection aborted", "forcibly closed", "broken pipe", "network is unreachable", "no route to host",
        "end of stream", "socketexception", "connectexception", "failed to connect", "unknownhostexception",
        "unknown host", "no such host", "temporary failure in name resolution"
    };

    private static DisconnectedScreen screen;
    private static long retryAtMs;
    private static int attempts;

    private QuickReconnect() {}

    public static void init() {
        MeteorClient.EVENT_BUS.subscribe(new JoinListener());
        ClientTickEvents.END_CLIENT_TICK.register(QuickReconnect::tick);
    }

    private static final class JoinListener {
        @EventHandler
        private void onGameJoined(GameJoinedEvent event) {
            attempts = 0;
        }
    }

    public static void onDisconnected(DisconnectedScreen opened, Component reason) {
        // Resizing runs init again.
        if (opened == screen) return;
        screen = opened;
        retryAtMs = 0;

        switch (classify(reason)) {
            case QUICK -> retryAtMs = System.currentTimeMillis() + delayMs(attempts);
            case STOP -> {
                ServerReconnectService.getInstance().abortReconnect(reason.getString());
                AutoReconnect autoReconnect = Modules.get().get(AutoReconnect.class);
                if (!autoReconnect.isActive()) return;
                autoReconnect.toggle();
                THMAddon.LOG.warn("[THM/Reconnect] AutoReconnect turned off: this disconnect needs manual action.");
            }
            case CONFIGURED -> {}
        }
    }

    private static void tick(Minecraft mc) {
        if (screen == null) return;
        if (mc.gui.screen() != screen) {
            screen = null;
            return;
        }
        if (retryAtMs == 0 || System.currentTimeMillis() < retryAtMs) return;

        // Off means the player or a module chose to stay disconnected.
        AutoReconnect autoReconnect = Modules.get().get(AutoReconnect.class);
        if (!autoReconnect.isActive() || autoReconnect.lastServerConnection == null) return;

        attempts++;
        var server = autoReconnect.lastServerConnection;
        ConnectScreen.startConnecting(new TitleScreen(), mc, server.left(), server.right(), false, null);
    }

    /** 3.5 s, doubling up to 28 s. */
    static long delayMs(int attempt) {
        return BASE_DELAY_MS << Math.clamp(attempt, 0, 3);
    }

    static Action classify(Component reason) {
        // Translated text depends on the game language, the key does not.
        if (reason.getContents() instanceof TranslatableContents contents) {
            String key = contents.getKey();
            if (key.equals("disconnect.timeout") || key.equals("disconnect.endOfStream")
                || key.equals("disconnect.unknownHost")) return Action.QUICK;
        }
        String text = reason.getString().toLowerCase(Locale.ROOT);
        // Modules name themselves in the disconnects they cause.
        if (text.startsWith("[") || text.startsWith("thm")) return Action.CONFIGURED;
        for (String part : PERMANENT) if (text.contains(part)) return Action.STOP;
        for (String part : TRANSIENT) if (text.contains(part)) return Action.QUICK;
        return Action.CONFIGURED;
    }
}
