/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */







package xyz.thm.addon.utils;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSetTimePacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.LongPredicate;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/**
 * Packet placing without client prediction leaves a sent block as air here until the server answers, so
 * callers would re-send it every tick. This keeps one packet per block: a block is only sent again once
 * the server reports it as still air. When the server stays silent it is asked with an inert
 * use-on-block (empty hand, pickaxe, totem), which can't place anything. Re-sending on a guess instead
 * makes air-place stack a block on top of the one that did go through.
 */
public final class PacketPlaceTracker {
    /** Default wait before asking the server about an unanswered block. */
    public static final int DEFAULT_RESEND_TICKS = 20;
    /** Use packets a probe may spend now; a module with its own use budget sets it, deferred probes stay due. */
    public static java.util.function.IntSupplier probeRoom = () -> Integer.MAX_VALUE;

    private static final PacketPlaceTracker INSTANCE = new PacketPlaceTracker();

    private final Long2LongOpenHashMap sentAt = new Long2LongOpenHashMap();
    private final Long2IntOpenHashMap resendTicks = new Long2IntOpenHashMap();
    // TCP keeps server order, so time updates after a processed probe follow its block update.
    // Some servers never answer probes on air; three silent updates prove the send was ignored.
    // Two suffice once updates arrive further apart than a round trip: the second left the server after it read the send.
    int silentTimeUpdates = 3;
    private volatile long timeUpdateNanos, timeUpdateInterval;
    private final Long2IntOpenHashMap sentTimeUpdate = new Long2IntOpenHashMap();
    private volatile int timeUpdates;
    // Filled from the netty thread, drained on tick.
    private final ConcurrentLinkedQueue<Long> answered = new ConcurrentLinkedQueue<>();
    private volatile boolean listening;
    private final ThreadLocal<UseOnSend> useOnSend = new ThreadLocal<>();

    PacketPlaceTracker() {}

    public static void init() {
        MeteorClient.EVENT_BUS.subscribe(INSTANCE);
    }

    static boolean trackUseOnSend(Connection connection, InteractionHand hand, BlockHitResult hit, Runnable action) {
        return INSTANCE.trackUseOn(connection, hand, hit, action);
    }

    static boolean trackItemUseSend(Connection connection, InteractionHand hand, Runnable action) {
        return INSTANCE.trackUseOn(connection, hand, null, action);
    }

    boolean trackUseOn(Connection connection, InteractionHand hand, BlockHitResult hit, Runnable action) {
        UseOnSend previous = useOnSend.get();
        UseOnSend attempt = new UseOnSend(connection, hand, hit);
        useOnSend.set(attempt);
        try {
            action.run();
            return attempt.sent;
        } finally {
            if (previous == null) useOnSend.remove();
            else useOnSend.set(previous);
        }
    }

    @EventHandler
    void onSent(PacketEvent.Sent event) {
        UseOnSend attempt = useOnSend.get();
        if (attempt == null || attempt.connection != event.connection) return;
        if (event.packet instanceof ServerboundUseItemOnPacket use && attempt.hand == use.getHand()
            && attempt.hit == use.getHitResult()) attempt.sent = true;
        if (event.packet instanceof ServerboundUseItemPacket use && attempt.hit == null && attempt.hand == use.getHand()) {
            attempt.sent = true;
        }
    }

    private static final class UseOnSend {
        final Connection connection;
        final InteractionHand hand;
        final BlockHitResult hit;
        boolean sent;

        UseOnSend(Connection connection, InteractionHand hand, BlockHitResult hit) {
            this.connection = connection;
            this.hand = hand;
            this.hit = hit;
        }
    }

    /** False while a packet for this block is still waiting for the server's answer. */
    public static boolean canSend(BlockPos pos) {
        return INSTANCE.canSend(pos.asLong());
    }

    public static void markSent(BlockPos pos, int resendTicks) {
        if (mc.level == null) return;
        INSTANCE.markSent(pos.asLong(), mc.level.getGameTime(), resendTicks);
    }

    public static void markSentForTimedRetry(BlockPos pos, int delay) {
        if (mc.level == null) return;
        INSTANCE.markSentForTimedRetry(pos.asLong(), mc.level.getGameTime(), delay);
    }

    void markSentForTimedRetry(long key, long now, int delay) {
        markSent(key, now, delay);
        // A negative interval expires locally instead of sending a probe.
        resendTicks.put(key, -Math.max(1, delay));
    }

    boolean canSend(long key) {
        return !sentAt.containsKey(key);
    }

    void markSent(long key, long now, int delay) {
        // Updates received before this send answer an earlier attempt, not this one.
        answered.removeIf(answer -> answer == key);
        sentAt.put(key, now);
        resendTicks.put(key, Math.max(1, delay));
        sentTimeUpdate.put(key, timeUpdates);
        listening = true;
    }

    /** Blocks this tracker will ask the server about within the given ticks; probes pair neighbours, so at most this many packets. */
    public static int dueWithin(int ticks) {
        if (mc.level == null) return 0;
        return INSTANCE.dueWithin(mc.level.getGameTime(), ticks);
    }

    int dueWithin(long now, int ticks) {
        int n = 0;
        for (var entry : sentAt.long2LongEntrySet()) {
            int interval = resendTicks.get(entry.getLongKey());
            if (interval > 0 && now - entry.getLongValue() >= interval - ticks) n++;
        }
        return n;
    }

    public static void forget(BlockPos pos) {
        if (pos == null) return;
        long key = pos.asLong();
        INSTANCE.forget(key);
        INSTANCE.answered.removeIf(answer -> answer == key);
        INSTANCE.listening = !INSTANCE.sentAt.isEmpty();
    }

    @EventHandler
    private void onReceive(PacketEvent.Receive event) {
        if (event.packet instanceof ClientboundSetTimePacket) {
            long now = System.nanoTime();
            if (timeUpdateNanos != 0) timeUpdateInterval = now - timeUpdateNanos;
            timeUpdateNanos = now;
            timeUpdates++;
        } else if (!listening) {
            return;
        } else if (event.packet instanceof ClientboundBlockUpdatePacket update) {
            answer(update.getPos().asLong());
        } else if (event.packet instanceof ClientboundSectionBlocksUpdatePacket delta) {
            delta.runUpdates((pos, state) -> answer(pos.asLong()));
        }
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        // Read before draining, so every answer received ahead of these updates is drained.
        int updates = timeUpdates;
        drainAnswers();
        if (sentAt.isEmpty() || mc.level == null || mc.player == null) {
            listening = !sentAt.isEmpty();
            return;
        }

        int rtt = PingTracker.rtt();
        silentTimeUpdates = rtt > 0 && timeUpdateInterval / 1_000_000 >= rtt + 100L ? 2 : 3;
        List<BlockPos> ask = tick(mc.level.getGameTime(), updates,
            key -> {
                BlockPos pos = BlockPos.of(key);
                return mc.level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null;
            },
            key -> mc.level.getBlockState(BlockPos.of(key)).canBeReplaced(), inertHand() != null);
        if (ask.isEmpty()) return;
        int room = Math.max(0, probeRoom.getAsInt());
        if (ask.size() > room) {
            long now = mc.level.getGameTime();
            // Still due next tick; an unsent probe must not count toward the silent-answer expiry.
            for (BlockPos pos : ask.subList(room, ask.size())) {
                sentAt.put(pos.asLong(), now - Math.abs(resendTicks.get(pos.asLong())));
                sentTimeUpdate.put(pos.asLong(), updates);
            }
            ask = ask.subList(0, room);
        }
        if (!ask.isEmpty()) sendProbes(ask);
    }

    void drainAnswers() {
        for (Long pos; (pos = answered.poll()) != null; ) {
            if (resendTicks.get(pos.longValue()) >= 0) forget(pos);
        }
    }

    void answer(long key) {
        answered.add(key);
    }

    List<BlockPos> tick(long now, int updates, LongPredicate loaded, LongPredicate replaceable, boolean canProbe) {
        List<BlockPos> ask = null;
        var it = sentAt.long2LongEntrySet().fastIterator();
        while (it.hasNext()) {
            var entry = it.next();
            long key = entry.getLongKey();
            // Unloaded chunks cannot answer probes and must not retain movement history.
            if (!loaded.test(key) || !replaceable.test(key)
                || resendTicks.get(key) >= 0 && updates - sentTimeUpdate.get(key) >= silentTimeUpdates) {
                it.remove();
                resendTicks.remove(key);
                sentTimeUpdate.remove(key);
                continue;
            }
            int interval = resendTicks.get(key);
            if (now >= entry.getLongValue() && now - entry.getLongValue() < Math.abs(interval)) continue;

            if (interval < 0 || !canProbe) {
                it.remove();
                resendTicks.remove(key);
                sentTimeUpdate.remove(key);
                continue;
            }
            if (ask == null) ask = new ArrayList<>();
            ask.add(BlockPos.of(key));
            entry.setValue(now);
        }
        listening = !sentAt.isEmpty();
        return ask == null ? List.of() : ask;
    }

    @EventHandler
    private void onGameLeft(GameLeftEvent event) {
        timeUpdateNanos = timeUpdateInterval = 0;
        sentAt.clear();
        resendTicks.clear();
        sentTimeUpdate.clear();
        answered.clear();
        listening = false;
    }

    private void forget(long key) {
        sentAt.remove(key);
        resendTicks.remove(key);
        sentTimeUpdate.remove(key);
    }

    /**
     * Asks the server for the real state of these blocks: it answers every in-reach use-on-block with the
     * hit block and the block on the hit side, so two neighbours share one packet.
     */
    public static void sendProbes(Collection<BlockPos> targets) {
        InteractionHand hand = inertHand();
        if (hand == null || mc.getConnection() == null) return;
        for (GhostBlockProbe.Probe probe : GhostBlockProbe.plan(targets)) {
            Direction side = probe.side();
            Vec3 hit = Vec3.atCenterOf(probe.pos()).add(side.getStepX() * 0.5, side.getStepY() * 0.5, side.getStepZ() * 0.5);
            // Sequence 0 is never a pending client prediction, so the ack changes nothing client-side.
            mc.getConnection().send(new ServerboundUseItemOnPacket(hand, new BlockHitResult(hit, side, probe.pos(), false), 0));
        }
    }

    /** A hand whose item does nothing when used on a block, so a probe can't place or strip anything. */
    public static InteractionHand inertHand() {
        if (mc.player == null) return null;
        if (isInert(mc.player.getOffhandItem())) return InteractionHand.OFF_HAND;
        if (isInert(mc.player.getMainHandItem())) return InteractionHand.MAIN_HAND;
        return null;
    }

    private static boolean isInert(ItemStack stack) {
        return stack.isEmpty() || stack.is(ItemTags.PICKAXES) || stack.is(Items.TOTEM_OF_UNDYING);
    }
}
