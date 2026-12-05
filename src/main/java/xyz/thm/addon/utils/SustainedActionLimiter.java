/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
 */

package xyz.thm.addon.utils;

import java.util.ArrayDeque;

/**
 * Sliding 1-second timestamp limiter for keeping sustained block-action packet rate
 * under server ceilings (e.g., 25 actions/sec on 6b6t where 30+ gets rejected).
 */
public final class SustainedActionLimiter {
    private static final long WINDOW_NANOS = 1_000_000_000L;
    private final ArrayDeque<Long> timestamps = new ArrayDeque<>();

    public void clear() {
        timestamps.clear();
    }

    public int available(double maxActionsPerSecond, long nowNanos) {
        if (!(maxActionsPerSecond > 0) || Double.isInfinite(maxActionsPerSecond)) return Integer.MAX_VALUE;
        prune(nowNanos);
        int cap = Math.max(1, (int) Math.floor(maxActionsPerSecond + 1e-9));
        return Math.max(0, cap - timestamps.size());
    }

    public boolean tryAcquire(double maxActionsPerSecond, long nowNanos) {
        if (!(maxActionsPerSecond > 0) || Double.isInfinite(maxActionsPerSecond)) return true;
        if (available(maxActionsPerSecond, nowNanos) <= 0) return false;
        timestamps.addLast(nowNanos);
        return true;
    }

    public int usedInWindow(long nowNanos) {
        prune(nowNanos);
        return timestamps.size();
    }

    private void prune(long nowNanos) {
        while (!timestamps.isEmpty()) {
            long oldest = timestamps.peekFirst();
            if (nowNanos - oldest >= WINDOW_NANOS || nowNanos < oldest) {
                timestamps.removeFirst();
            } else {
                break;
            }
        }
    }
}
