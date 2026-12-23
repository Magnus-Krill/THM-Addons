/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.utils;

import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Picks when to send placements so one lands in the first server tick after a block breaks.
 * Times are local nanoTime; {@code lead} is the round trip a sent packet needs to reach the server
 * relative to the delayed state we see.
 */
public final class BreakPredictor {
    static final long TICK = 50_000_000L;
    static final long LATE_MARGIN = 150_000_000L;
    static final long REBREAK_WINDOW = 300_000_000L;
    static final long STALE = 5_000_000_000L;

    private final Map<BlockPos, Entry> entries = new HashMap<>();

    private static final class Entry {
        int firstStage;
        long firstTime, start, end, lastSent = Long.MIN_VALUE / 2;
        boolean rebreak, full;
        // Tick events seen since START, or -1 once they stopped matching a single miner.
        int ticks, stage;
        double minRate, maxRate = 1;
        Entry(int stage, long now) { firstStage = this.stage = stage; firstTime = now; bound(); }

        /** The server floors progress to tenths, and progress is the rate times ticks plus one. */
        void bound() {
            minRate = Math.max(minRate, stage / 10.0 / (ticks + 1));
            maxRate = Math.min(maxRate, (stage + 1) / 10.0 / (ticks + 1));
        }
    }

    /** Records a broadcast mining stage; anything outside 0-9 means mining stopped. */
    public void stage(BlockPos pos, int stage, long now) {
        stage(pos, stage, now, false);
    }

    /** {@code full} aims at 100% progress instead of the earliest accepted STOP at 70%. */
    public void stage(BlockPos pos, int stage, long now, boolean full) {
        Entry entry = entries.get(pos);
        if (stage < 0 || stage > 9) {
            // The break effect arrives before the closing -1, so keep its rebreak window.
            if (entry != null && !entry.rebreak) entries.remove(pos);
            return;
        }
        if (entry == null || entry.rebreak || stage < entry.firstStage) {
            Entry fresh = new Entry(stage, now);
            if (entry != null) fresh.lastSent = entry.lastSent;
            entries.put(pos, fresh);
            return;
        }
        entry.stage = stage;
        entry.full = full;
        if (stage == entry.firstStage || entry.ticks > 0) return;
        double perStage = (now - entry.firstTime) / (double) (stage - entry.firstStage);
        // Stages go out as progress crosses each tenth; vanilla accepts STOP from 70% progress.
        entry.start = now + (long) (((full ? 10 : 7) - stage) * perStage);
        entry.end = now + (long) ((10 - stage) * perStage) + LATE_MARGIN;
    }

    /**
     * Counts a 26.3 per-tick mining event, sent right after that tick's stage. {@code fourth} marks the
     * event with sound. Older servers send none, which leaves the estimate to {@link #stage}.
     */
    public void tick(BlockPos pos, boolean fourth, long now) {
        Entry entry = entries.get(pos);
        if (entry == null || entry.rebreak || entry.ticks < 0) return;
        entry.ticks++;
        entry.bound();
        // Exact tenths can round either way.
        // A second miner, a changed tool or a missed START no longer fits one steady rate.
        if (fourth != (entry.ticks % 4 == 0) || entry.minRate > entry.maxRate * 1.0001) {
            entry.ticks = -1;
            return;
        }
        if (entry.minRate == 0) return;
        double rate = (entry.minRate + entry.maxRate) / 2;
        entry.start = now + (ticksTo(entry.full ? 1 : 0.7, rate) - entry.ticks) * TICK;
        entry.end = now + (ticksTo(1, entry.minRate) - entry.ticks) * TICK + LATE_MARGIN;
    }

    private static long ticksTo(double progress, double rate) {
        return (long) Math.ceil(progress / rate - 1e-9) - 1;
    }

    /** Opens a window for an instant rebreak right after {@code pos} broke; the caller has just sent once. */
    public void broken(BlockPos pos, long now, long lead) {
        Entry entry = new Entry(0, now);
        entry.rebreak = true;
        entry.start = now;
        entry.end = now + lead + REBREAK_WINDOW;
        entry.lastSent = now;
        entries.put(pos, entry);
    }

    /** Positions to send one placement to this tick; marks them sent and drops finished windows. */
    public List<BlockPos> due(long now, long lead) {
        List<BlockPos> result = new ArrayList<>();
        var iterator = entries.entrySet().iterator();
        while (iterator.hasNext()) {
            var mapped = iterator.next();
            Entry entry = mapped.getValue();
            if (entry.end == 0) {
                if (now - entry.firstTime > STALE) iterator.remove();
                continue;
            }
            long arrival = now + lead;
            if (arrival > entry.end) { iterator.remove(); continue; }
            // One early packet is harmless: the server rejects it while the block still stands.
            if (arrival + TICK < entry.start || now - entry.lastSent < TICK * 9 / 10) continue;
            entry.lastSent = now;
            result.add(mapped.getKey());
        }
        return result;
    }

    /** Nanoseconds until {@link #due} next returns a position; MAX_VALUE without an estimate. */
    public long untilDue(long now, long lead) {
        long best = Long.MAX_VALUE;
        for (Entry entry : entries.values()) {
            if (entry.end != 0 && now + lead <= entry.end) best = Math.min(best, Math.max(0, entry.start - TICK - now - lead));
        }
        return best;
    }

    public boolean tracks(BlockPos pos) { return entries.containsKey(pos); }

    public void clear() { entries.clear(); }

    /** Round trip plus a manual offset, in nanoseconds. */
    public static long lead(int pingMs, int extraMs) {
        return Math.max(0, pingMs + extraMs) * 1_000_000L;
    }
}
