/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
 */

package xyz.thm.addon.utils;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.Map;
import java.util.TreeMap;

/** Splits build time by phase and counts setbacks. Holds no name, road or coordinates in its report. */
public final class BuildProfile {
    /** Longer gaps and jumps are pauses, teleports or restored statistics. */
    private static final long MAX_GAP_NANOS = 1_000_000_000L;
    private static final int MAX_STEP = 8, MAX_INCREASE = 200;

    private static final class Phase {
        private long total, visits, run, longest;
    }

    private final Map<String, Phase> phases = new TreeMap<>();
    private final Map<String, Integer> events = new TreeMap<>();
    private long lastNanos, total, lastSends, sends;
    private double lastX, lastZ, distance;
    private int lastPlaced, lastBroken, placed, broken, lastRubberbands, rubberbands;
    private String lastPhase = "";
    private double pingTime, tpsTime, fpsTime;

    /** Credits the time since the last call to {@code phase}. {@code dirX/dirZ} are the road's -1..1 steps. */
    public void tick(String phase, long now, double x, double z, int dirX, int dirZ, int placedTotal, int brokenTotal,
                     int rubberbandTotal, long sendTotal, int ping, double tps, int fps) {
        long gap = now - lastNanos;
        boolean continuous = lastNanos != 0 && gap <= MAX_GAP_NANOS;
        if (continuous) {
            Phase current = phases.computeIfAbsent(phase, name -> new Phase());
            if (!phase.equals(lastPhase)) {
                current.visits++;
                current.run = 0;
            }
            current.total += gap;
            current.run += gap;
            current.longest = Math.max(current.longest, current.run);
            total += gap;
            double step = ((x - lastX) * dirX + (z - lastZ) * dirZ) / Math.hypot(dirX, dirZ);
            if (Math.abs(step) <= MAX_STEP) distance += step;
            placed += increase(placedTotal - lastPlaced);
            broken += increase(brokenTotal - lastBroken);
            rubberbands += increase(rubberbandTotal - lastRubberbands);
            pingTime += (double) ping * gap;
            tpsTime += tps * gap;
            fpsTime += (double) fps * gap;
            sends += increase((int) (sendTotal - lastSends));
        }
        lastNanos = now;
        lastX = x;
        lastZ = z;
        lastPlaced = placedTotal;
        lastBroken = brokenTotal;
        lastRubberbands = rubberbandTotal;
        lastSends = sendTotal;
        lastPhase = continuous ? phase : "";
    }

    private static int increase(int change) {
        return change > 0 && change <= MAX_INCREASE ? change : 0;
    }

    public void count(String event) {
        events.merge(event, 1, Integer::sum);
    }

    public long seconds() {
        return total / 1_000_000_000L;
    }

    /** Phases hold [permille, visits, longest visit in 0.1 s]; shares below one permille are left out. */
    public JsonObject toJson(String version, String commit, String minecraft, String mode, JsonObject settings) {
        JsonObject json = new JsonObject();
        json.addProperty("v", version);
        if (!commit.isEmpty()) json.addProperty("c", commit.substring(0, Math.min(7, commit.length())));
        json.addProperty("mc", minecraft);
        json.addProperty("m", mode);
        json.addProperty("s", seconds());
        json.addProperty("d", Math.max(0, Math.round(distance)));
        json.addProperty("p", placed);
        json.addProperty("b", broken);
        json.addProperty("n", sends);
        json.addProperty("k", rubberbands);
        json.addProperty("ping", Math.round(pingTime / total));
        json.addProperty("tps", Math.round(tpsTime / total));
        json.addProperty("fps", Math.round(fpsTime / total));
        JsonObject shares = new JsonObject();
        phases.forEach((name, phase) -> {
            long share = Math.round(phase.total * 1000.0 / total);
            if (share == 0) return;
            JsonArray values = new JsonArray();
            values.add(share);
            values.add(phase.visits);
            values.add(phase.longest / 100_000_000L);
            shares.add(name, values);
        });
        json.add("t", shares);
        JsonObject counts = new JsonObject();
        events.forEach(counts::addProperty);
        json.add("e", counts);
        json.add("o", settings);
        return json;
    }
}
