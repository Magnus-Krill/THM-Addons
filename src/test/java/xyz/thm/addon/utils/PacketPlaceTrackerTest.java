/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */







package xyz.thm.addon.utils;

import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.utils.player.SlotUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PacketPlaceTrackerTest {
    @Test
    void placementUsesTheInventoryOffhandSlotAndRejectsContainerSlotNumbers() {
        int offhand = SlotUtils.OFFHAND;
        assertEquals(InteractionHand.OFF_HAND, PlacementUtils.placementHand(offhand));
        assertEquals(InteractionHand.MAIN_HAND, PlacementUtils.placementHand(0));
        assertEquals(InteractionHand.MAIN_HAND, PlacementUtils.placementHand(8));
        assertNull(PlacementUtils.placementHand(9));
        assertNull(PlacementUtils.placementHand(45));
    }

    @ParameterizedTest
    @EnumSource(InteractionHand.class)
    void placementCountsOnlyTheMatchingSentEvent(InteractionHand hand) {
        var tracker = new PacketPlaceTracker();
        var connection = new Connection(PacketFlow.CLIENTBOUND);
        var otherConnection = new Connection(PacketFlow.CLIENTBOUND);
        var otherHand = hand == InteractionHand.MAIN_HAND ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        var hit = new BlockHitResult(Vec3.ZERO, Direction.UP, BlockPos.ZERO, false);
        var otherHit = new BlockHitResult(Vec3.ZERO, Direction.UP, BlockPos.ZERO, false);
        var use = new ServerboundUseItemOnPacket(hand, hit, 1);

        assertFalse(tracker.trackUseOn(connection, hand, hit, () -> {
            tracker.onSent(new PacketEvent.Sent(use, otherConnection));
            tracker.onSent(new PacketEvent.Sent(new ServerboundUseItemOnPacket(hand, otherHit, 2), connection));
            tracker.onSent(new PacketEvent.Sent(new ServerboundUseItemOnPacket(otherHand, hit, 3), connection));
        }));
        assertTrue(tracker.trackUseOn(connection, hand, hit, () -> tracker.onSent(new PacketEvent.Sent(use, connection))));
        assertFalse(tracker.trackUseOn(connection, hand, hit, () -> {}));
    }

    @Test
    void answersReceivedBeforeASendDoNotReleaseIt() {
        var tracker = new PacketPlaceTracker();
        long pos = new BlockPos(5, 64, -2).asLong();
        tracker.answer(pos);
        tracker.markSent(pos, 100, 20);
        tracker.drainAnswers();
        assertFalse(tracker.canSend(pos));
        tracker.answer(pos);
        tracker.drainAnswers();
        assertTrue(tracker.canSend(pos));
    }

    @Test
    void unansweredPlacementsWaitForServerProofBeforeRelease() {
        var tracker = new PacketPlaceTracker();
        BlockPos pos = new BlockPos(5, 64, -2);
        tracker.markSent(pos.asLong(), 100, 20);
        assertFalse(tracker.canSend(pos.asLong()));
        assertTrue(tracker.tick(119, 0, key -> true, key -> true, true).isEmpty());
        assertEquals(List.of(pos), tracker.tick(120, 0, key -> true, key -> true, true));
        assertTrue(tracker.tick(121, 0, key -> true, key -> true, true).isEmpty());
        assertEquals(List.of(pos), tracker.tick(100_000, 0, key -> true, key -> true, true));
        assertFalse(tracker.canSend(pos.asLong()), "A lagging server must not release a placement.");
        assertTrue(tracker.tick(100_001, 2, key -> true, key -> true, true).isEmpty());
        assertFalse(tracker.canSend(pos.asLong()));
        assertTrue(tracker.tick(100_002, 3, key -> true, key -> true, true).isEmpty());
        assertTrue(tracker.canSend(pos.asLong()), "Three server time updates without an answer prove it was ignored.");
    }

    @Test
    void twoTimeUpdatesReleaseWhenUpdatesOutlastARoundTrip() {
        var tracker = new PacketPlaceTracker();
        tracker.silentTimeUpdates = 2;
        BlockPos pos = new BlockPos(5, 64, -2);
        tracker.markSent(pos.asLong(), 100, 20);
        tracker.tick(101, 1, key -> true, key -> true, true);
        assertFalse(tracker.canSend(pos.asLong()));
        tracker.tick(102, 2, key -> true, key -> true, true);
        assertTrue(tracker.canSend(pos.asLong()));
    }

    @Test
    void dueWithinCountsOnlyProbesAboutToGoOut() {
        var tracker = new PacketPlaceTracker();
        tracker.markSent(new BlockPos(1, 64, 0).asLong(), 100, 20);
        tracker.markSent(new BlockPos(2, 64, 0).asLong(), 110, 20);
        tracker.markSentForTimedRetry(new BlockPos(3, 64, 0).asLong(), 100, 20);
        assertEquals(0, tracker.dueWithin(117, 2));
        assertEquals(1, tracker.dueWithin(118, 2));
        assertEquals(2, tracker.dueWithin(128, 2));
    }

    @Test
    void timedRetryReleasesAnUnansweredTargetWithoutSendingAProbe() {
        var tracker = new PacketPlaceTracker();
        var target = new BlockPos(4, 64, 7);
        var normal = target.east();
        tracker.markSentForTimedRetry(target.asLong(), 100, 5);
        tracker.markSent(normal.asLong(), 100, 5);

        assertTrue(tracker.tick(104, 0, key -> true, key -> true, true).isEmpty());
        assertFalse(tracker.canSend(target.asLong()));
        assertEquals(List.of(normal), tracker.tick(105, 0, key -> true, key -> true, true));
        assertTrue(tracker.canSend(target.asLong()));
        assertFalse(tracker.canSend(normal.asLong()));

        tracker.markSentForTimedRetry(target.asLong(), 106, 5);
        assertTrue(tracker.tick(107, 0, key -> true, key -> key != target.asLong(), true).isEmpty());
        assertTrue(tracker.canSend(target.asLong()));
    }

    @Test
    void unloadingReleasesPendingPlacementWithoutReadingOrProbingTheChunk() {
        var tracker = new PacketPlaceTracker();
        long pos = new BlockPos(5, 64, -2).asLong();
        tracker.markSent(pos, 100, 20);
        assertTrue(tracker.tick(101, 0, key -> false, key -> {
            fail("Unloaded chunks must not be queried");
            return true;
        }, true).isEmpty());
        assertTrue(tracker.canSend(pos));
        tracker.markSent(pos, 200, 40);
        assertTrue(tracker.tick(220, 0, key -> true, key -> true, true).isEmpty());
        assertEquals(1, tracker.tick(240, 0, key -> true, key -> true, true).size());
    }

    @Test
    void solidConfirmationAndMissingInertHandRetainTheirCleanupBehavior() {
        var tracker = new PacketPlaceTracker();
        long pos = BlockPos.ZERO.asLong();
        tracker.markSent(pos, 100, 20);
        assertTrue(tracker.tick(101, 0, key -> true, key -> false, true).isEmpty());
        assertTrue(tracker.canSend(pos));
        tracker.markSent(pos, 200, 20);
        assertTrue(tracker.tick(219, 0, key -> true, key -> true, false).isEmpty());
        assertFalse(tracker.canSend(pos));
        assertTrue(tracker.tick(220, 0, key -> true, key -> true, false).isEmpty());
        assertTrue(tracker.canSend(pos));
    }

    @Test
    void travellingDoesNotRetainPreviouslyUnloadedPositions() {
        var tracker = new PacketPlaceTracker();
        for (int step = 0; step < 2_000; step++) {
            int currentX = step * 16;
            tracker.markSent(new BlockPos(currentX, 64, 0).asLong(), step, 20);
            tracker.tick(step, 0, key -> Math.abs(BlockPos.of(key).getX() - currentX) <= 32, key -> true, true);
        }
        for (int step = 0; step < 1_997; step++) {
            assertTrue(tracker.canSend(new BlockPos(step * 16, 64, 0).asLong()));
        }
        assertFalse(tracker.canSend(new BlockPos(1_999 * 16, 64, 0).asLong()));
    }
}
