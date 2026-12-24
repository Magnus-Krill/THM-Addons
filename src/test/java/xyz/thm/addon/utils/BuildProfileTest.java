/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
 */

package xyz.thm.addon.utils;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BuildProfileTest {
    private static final long TICK = 50_000_000L;

    @Test
    void reportsPhaseSharesWithoutPausesAndJumps() {
        var settings = new JsonObject();
        settings.addProperty("width", "7");
        var profile = new BuildProfile();
        long now = 1;
        // Restored statistics must not count as work.
        profile.tick("Move", now, 1000, 0, 1, 0, 50_000, 90_000, 7, 0, 100, 20, 60);
        for (int i = 1; i <= 900; i++) profile.tick("Move", now += TICK, 1000 + i * 0.25, 0, 1, 0, 50_000 + i, 90_000, 7, 0, 100, 20, 60);
        for (int i = 1; i <= 300; i++) profile.tick("Restock.Take", now += TICK, 1225, 0, 1, 0, 50_900, 90_000 + i, 9, 100, 200, 16, 60);
        // A relog: long gap, then a teleport.
        profile.tick("Move", now += 600 * TICK, 1225, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0);
        profile.tick("Move", now + 1, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0);
        profile.count("EChestTimeout");
        profile.count("EChestTimeout");

        assertEquals(60, profile.seconds());
        assertEquals("{\"v\":\"0.3.2\",\"c\":\"402e47c\",\"mc\":\"26.3\",\"m\":\"pave\",\"s\":60,\"d\":225,\"p\":900,\"b\":300,\"n\":100,\"k\":2,\"ping\":125,\"tps\":19,\"fps\":60,"
            + "\"t\":{\"Move\":[750,2,450],\"Restock.Take\":[250,1,150]},\"e\":{\"EChestTimeout\":2},\"o\":{\"width\":\"7\"}}", profile.toJson("0.3.2", "402e47c1d2", "26.3", "pave", settings).toString());
    }

    @Test
    void measuresDiagonalRoadsAlongTheRoad() {
        var profile = new BuildProfile();
        for (int i = 0; i <= 100; i++) profile.tick("Move", 1 + i * TICK, -i, i, -1, 1, 0, 0, 0, 0, 50, 20, 60);
        assertEquals(141, profile.toJson("1", "", "26.3", "dig", new JsonObject()).get("d").getAsInt());
    }
}
