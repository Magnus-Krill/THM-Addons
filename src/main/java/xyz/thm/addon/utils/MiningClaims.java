/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.utils;

import net.minecraft.core.BlockPos;

import java.util.HashMap;
import java.util.Map;

/** Blocks other players are breaking. The level only keeps one per player, but double mining uses two. */
public final class MiningClaims {
    // Nobody reports an abandoned block, so a claim without progress runs out.
    static final long EXPIRY = 3_000_000_000L;

    private final Map<BlockPos, Claim> claims = new HashMap<>();

    private record Claim(int miner, long time) {}

    /** Records a broadcast mining stage; anything outside 0-9 means mining stopped. */
    public void progress(int miner, BlockPos pos, int stage, long now) {
        claims.values().removeIf(claim -> now - claim.time > EXPIRY);
        if (stage >= 0 && stage <= 9) claims.put(pos, new Claim(miner, now));
        else claims.computeIfPresent(pos, (key, claim) -> claim.miner == miner ? null : claim);
    }

    public boolean claimed(BlockPos pos, long now) {
        Claim claim = claims.get(pos);
        return claim != null && now - claim.time <= EXPIRY;
    }

    /** Both clients see the same entity IDs, so exactly one of them gives way. */
    public boolean yields(int self, BlockPos pos, long now) {
        return claimed(pos, now) && claims.get(pos).miner < self;
    }

    public void clear() { claims.clear(); }
}
