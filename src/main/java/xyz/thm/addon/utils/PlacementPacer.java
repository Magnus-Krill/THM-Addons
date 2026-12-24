/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.utils;

import xyz.thm.addon.settings.PacketPlacementSettings.Mode;

import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

final class PlacementPacer {
    static final int LIMIT = 9;
    // 6b6t drops placements past nine in a 310 ms window; 320 ms leaves room for jitter. Refill returns slots continuously instead.
    private static final long WINDOW = 320_000_000L;
    static long pacedSends;

    private long startedAt;
    private int sent;
    // Refill: each placement costs one window; every elapsed nanosecond returns LIMIT.
    private long credit = Long.MAX_VALUE;
    private long refilledAt;
    private boolean refillTimed;
    private int inFlight;
    // Strict: NoCheatPlus FastPlace counts six per 10 server ticks and ten across two 1 s buckets, cancelled ones included.
    private static final int STRICT_SHORT = 6, STRICT_FULL = 10;
    private static final long STRICT_SHORT_WINDOW = 550_000_000L, STRICT_FULL_WINDOW = 2_100_000_000L;
    private final long[] recent = new long[STRICT_FULL];
    private int recentCount, recentNext;

    boolean send(Mode mode, LongSupplier clock, BooleanSupplier dispatch) {
        if (!mode.isPaced()) return dispatch.getAsBoolean();
        if (remaining(mode, clock.getAsLong()) == 0) return false;
        inFlight++;
        try {
            if (!dispatch.getAsBoolean()) return false;
            recordSend(clock.getAsLong());
            return true;
        } finally {
            inFlight--;
        }
    }

    int remaining(Mode mode, long now) {
        long window = WINDOW;
        refill(now, window);
        if (sent != 0 && now - startedAt >= window) sent = 0;
        long left = switch (mode) {
            case Refill -> credit / window;
            case Strict -> Math.min(STRICT_SHORT - sentWithin(now, STRICT_SHORT_WINDOW), STRICT_FULL - sentWithin(now, STRICT_FULL_WINDOW));
            default -> LIMIT - sent;
        };
        return (int) Math.max(0, left - inFlight);
    }

    private void refill(long now, long window) {
        long capacity = LIMIT * window;
        if (!refillTimed || credit > capacity) {
            credit = Math.min(credit, capacity);
            refillTimed = true;
            refilledAt = now;
            return;
        }
        if (now <= refilledAt) return;
        credit = Math.min(capacity, credit + (now - refilledAt) * LIMIT);
        refilledAt = now;
    }

    private void recordSend(long now) {
        long window = WINDOW;
        refill(now, window);
        credit -= window;
        pacedSends++;
        if (sent == 0 || now - startedAt >= window) {
            startedAt = now;
            sent = 0;
        }
        sent++;
        recent[recentNext] = now;
        recentNext = (recentNext + 1) % recent.length;
        recentCount = Math.min(recentCount + 1, recent.length);
    }

    private int sentWithin(long now, long window) {
        int count = 0;
        for (int i = 0; i < recentCount; i++) if (now - recent[i] < window) count++;
        return count;
    }

    void reset() {
        sent = 0;
        recentCount = 0;
        credit = Long.MAX_VALUE;
        refillTimed = false;
    }
}
