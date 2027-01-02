/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.utils;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AirMinerTest {
    @ParameterizedTest
    @CsvSource({
        "false,false,false,false,false,0.5,1,true",
        "false,false,false,false,false,1,1,true",
        "false,false,false,false,false,1.01,1,false",
        "false,false,false,false,false,0,0,true",
        "true,false,false,false,false,0,1,false",
        "false,true,false,false,false,0,1,false",
        "false,true,true,false,false,0.5,1,true",
        "false,false,false,true,false,0,1,false",
        "false,false,false,false,true,0,1,false"
    })
    void airMiningOnlyClaimsWithinConfiguredMovementAndGameModes(boolean grounded, boolean gliding,
            boolean allowGliding, boolean creative, boolean spectator, double speed, double maximum, boolean expected) {
        assertEquals(expected, AirMiner.canClaim(grounded, gliding, allowGliding, creative, spectator, speed, maximum));
    }
}
