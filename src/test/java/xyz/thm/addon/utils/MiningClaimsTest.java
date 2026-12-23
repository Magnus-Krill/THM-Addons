/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.utils;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MiningClaimsTest {
    private static final BlockPos A = new BlockPos(0, 0, 0), B = new BlockPos(1, 0, 0);

    @Test
    void keepsBothDoubleMinedBlocksAndSettlesTiesOnce() {
        MiningClaims claims = new MiningClaims();
        claims.progress(5, A, 0, 0);
        claims.progress(5, B, 0, 0);
        assertTrue(claims.claimed(A, 1) && claims.claimed(B, 1));
        assertTrue(claims.yields(9, A, 1));
        assertFalse(claims.yields(3, A, 1));

        claims.progress(7, A, -1, 1);
        assertTrue(claims.claimed(A, 1), "another miner stopping leaves the claim");
        claims.progress(5, A, -1, 1);
        assertFalse(claims.claimed(A, 1));
        assertFalse(claims.claimed(B, MiningClaims.EXPIRY + 1), "abandoned blocks free up");
    }
}
