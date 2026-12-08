/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.utils.hub;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntUnaryOperator;

/** Placements sent from a slot whose stack the server has not shrunk yet; the client count stays stale until then. */
public final class SentPlacements {
    private record Use(int slot, int count, int tick) {}

    private final List<Use> uses = new ArrayList<>();
    private final int maxAge;

    /** {@code maxAge}: ticks a send counts against its slot while the server has not shrunk the stack. */
    public SentPlacements(int maxAge) {
        this.maxAge = maxAge;
    }

    /** {@code count}: the slot's stack size when the placement was sent. */
    public void add(int slot, int count, int tick) {
        uses.add(new Use(slot, count, tick));
    }

    /** Drops sends the server has counted, oldest first, and sends older than {@code maxAge}. */
    public void reconcile(int tick, IntUnaryOperator countOf) {
        uses.removeIf(u -> tick - u.tick() > maxAge);
        // Sends before the first answer share one count; each item gone answers one send.
        for (int slot : uses.stream().mapToInt(Use::slot).distinct().toArray()) {
            int count = countOf.applyAsInt(slot);
            int answered = uses.stream().filter(u -> u.slot() == slot).findFirst().orElseThrow().count() - count;
            for (var it = uses.listIterator(); it.hasNext(); ) {
                Use u = it.next();
                if (u.slot() != slot) continue;
                if (answered-- > 0) it.remove();
                // The remaining sends start from the count seen now, so this drop isn't counted twice.
                else if (u.count() > count) it.set(new Use(slot, count, u.tick()));
            }
        }
    }

    public int inSlot(int slot) {
        int n = 0;
        for (Use u : uses) if (u.slot() == slot) n++;
        return n;
    }

    public int size() {
        return uses.size();
    }

    public void clear() {
        uses.clear();
    }
}
