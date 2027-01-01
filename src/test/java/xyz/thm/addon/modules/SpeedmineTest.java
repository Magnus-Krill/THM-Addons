/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */







package xyz.thm.addon.modules;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.protocol.game.GamePacketTypes;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import xyz.thm.addon.utils.InventoryManager;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SpeedmineTest {
    @Test
    void autoMineSurroundCoversBothSidesOfThePlayersFootprint() {
        var targets = Speedmine.surroundTargets(new AABB(-0.2, 64.8, 0.2, 0.4, 66, 0.8), new BlockPos(0, 64, 0));

        assertTrue(targets.containsAll(Set.of(new BlockPos(-2, 64, 0), new BlockPos(1, 64, 0),
            new BlockPos(-2, 65, 0), new BlockPos(1, 65, 0), new BlockPos(-1, 66, 0), new BlockPos(0, 66, 0))));
        assertFalse(targets.contains(new BlockPos(-1, 64, 0)));
        assertFalse(targets.contains(new BlockPos(1, 66, 0)));
    }

    @Test
    void strongRetriesBeforeTheInitialBreakCannotClaimItsAirConfirmation() {
        var confirmations = new Speedmine.RebreakConfirmations();
        BlockPos pos = new BlockPos(1, 64, 0);
        confirmations.sent(pos, 0, false);
        assertFalse(confirmations.confirm(pos, 50_000_000));
        confirmations.sent(pos, 100_000_000, true);
        assertTrue(confirmations.confirm(pos, 150_000_000));
    }

    @Test
    void rebreakAttemptsOnlyCountOnceAfterMatchingServerAir() {
        var confirmations = new Speedmine.RebreakConfirmations();
        BlockPos pos = new BlockPos(1, 64, 0);
        assertFalse(confirmations.confirm(pos, 0), "Initial breaks and unsolicited air are not rebreaks.");
        confirmations.sent(pos, 0, true);
        confirmations.sent(pos, 50_000_000, true);
        assertFalse(confirmations.confirm(pos.east(), 100_000_000));
        assertTrue(confirmations.confirm(pos, 100_000_000));
        assertFalse(confirmations.confirm(pos, 110_000_000), "Duplicate air must not count twice.");
        confirmations.sent(pos, 150_000_000, true);
        assertTrue(confirmations.confirm(pos, 200_000_000), "A subsequent replacement can count again.");
    }

    @Test
    void switchingTargetsDoesNotLoseAnOutstandingRebreakConfirmation() {
        var confirmations = new Speedmine.RebreakConfirmations();
        BlockPos first = new BlockPos(1, 64, 0), second = first.east();
        confirmations.sent(first, 0, true);
        confirmations.sent(second, 50_000_000, true);
        assertTrue(confirmations.confirm(first, 100_000_000));
        assertTrue(confirmations.confirm(second, 150_000_000));
    }

    @Test
    void expiredAndClearedRebreaksDoNotCountAsSuccess() {
        var confirmations = new Speedmine.RebreakConfirmations();
        BlockPos pos = new BlockPos(1, 64, 0);
        confirmations.sent(pos, 0, true);
        confirmations.sent(pos, 1_900_000_000, true);
        assertFalse(confirmations.confirm(pos, 2_000_000_000L), "Retries must not indefinitely extend the same wait.");
        confirmations.sent(pos, 3_000_000_000L, true);
        confirmations.expire(5_000_000_000L);
        assertFalse(confirmations.confirm(pos, 5_000_000_000L));
        confirmations.sent(pos, 6_000_000_000L, true);
        confirmations.clear();
        assertFalse(confirmations.confirm(pos, 6_100_000_000L));
    }

    @ParameterizedTest
    @EnumSource(value = ServerboundPlayerActionPacket.Action.class, names = {"START_DESTROY_BLOCK", "STOP_DESTROY_BLOCK"})
    void miningPredictionRequiresTheExactDispatchedPacket(ServerboundPlayerActionPacket.Action action) {
        BlockPos pos = new BlockPos(1, 64, 0);
        var packet = new ServerboundPlayerActionPacket(action, pos, Direction.DOWN, 5);
        int[] predictions = {0};
        var dispatch = new Speedmine.MiningAction(packet, () -> predictions[0]++);
        assertEquals(0, predictions[0], "Creating a packet is not dispatch.");
        dispatch.sent(new ServerboundPlayerActionPacket(action, pos, Direction.DOWN, 5));
        assertEquals(0, predictions[0], "An equal packet from another action must not complete this one.");
        dispatch.sent(packet);
        assertEquals(1, predictions[0]);
        dispatch.sent(packet);
        assertEquals(1, predictions[0], "Prediction runs once within the action's sequence.");
    }

    @Test
    void blockedStartCannotEarnDamageBeforeSuccessfulRetry() {
        var progress = new Speedmine.MiningProgress();
        progress.advance(1_000_000_000L, 0.1f, 20, false);
        assertEquals(0, progress.fraction(1));
        assertEquals(0, progress.renderFraction(1_025_000_000L, 1));
        progress.start(2_000_000_000L, 0.1f, 20);
        assertEquals(0.1, progress.fraction(1), 1e-6, "Only the accepted START earns its first tick.");
        progress.advance(2_050_000_000L, 0.1f, 20, false);
        assertEquals(0.2, progress.fraction(1), 1e-6);
    }

    @Test
    void renderedProgressMovesSmoothlyWithoutChangingMiningWork() {
        var progress = new Speedmine.MiningProgress();
        progress.start(0, 0.1f, 20);
        double before = progress.fraction(1);
        for (int frame = 0; frame <= 50; frame++) {
            assertEquals(0.1 + frame * 0.002, progress.renderFraction(frame * 1_000_000L, 1), 1e-6);
            assertEquals(before, progress.fraction(1), "Frame rate must not advance mining.");
        }
        progress.advance(50_000_000L, 0.1f, 20, false);
        assertEquals(0.2, progress.renderFraction(50_000_000L, 1), 1e-6, "The next tick must not snap backwards.");
    }

    @Test
    void visualExtrapolationIsBoundedToOneTick() {
        var progress = new Speedmine.MiningProgress();
        progress.start(0, 0.1f, 20);
        assertEquals(progress.renderFraction(50_000_000L, 1), progress.renderFraction(5_000_000_000L, 1));
        assertEquals(0.1, progress.fraction(1), 1e-6);
    }

    @Test
    void rateChangesApplyToEveryTickLikeTheServer() {
        var progress = new Speedmine.MiningProgress();
        progress.start(0, 0.24f, 20);
        progress.advance(50_000_000L, 0.933f, 10, false);
        assertEquals(0.933, progress.fraction(2), 1e-4, "Efficiency applied after a swap counts for the START tick too.");
        progress.advance(150_000_000L, 0.2f, 10, false);
        assertEquals(0.6, progress.fraction(1), 1e-6, "Ticks before a TPS change keep the old tick rate.");
    }

    @Test
    void toolIsDueOneTickBeforeTheBreakFinishes() {
        var progress = new Speedmine.MiningProgress();
        assertFalse(progress.reachedNextTick(1, 0.7), "No break before START.");
        progress.start(0, 0.006f, 20);
        progress.advance(1_000_000_000L, 0.006f, 20, false);
        assertFalse(progress.reachedNextTick(0.0233, 0.7), "Obsidian with Efficiency V needs 30 ticks.");
        progress.advance(1_450_000_000L, 0.006f, 20, false);
        assertTrue(progress.reachedNextTick(0.0233, 0.7));
    }

    @Test
    void pausedMiningKeepsCountingServerTicks() {
        var progress = new Speedmine.MiningProgress();
        progress.start(0, 0.1f, 20);
        progress.advance(50_000_000L, 0, 20, true);
        assertEquals(0.2, progress.fraction(1), 1e-6, "A pause keeps the last damage rate.");
        progress.advance(100_000_000L, 0.1f, 20, false);
        assertEquals(0.3, progress.fraction(1), 1e-6);
    }

    @Test
    void clockRegressionCannotAwardMiningWorkTwice() {
        var progress = new Speedmine.MiningProgress();
        progress.start(100_000_000L, 0.1f, 20);
        progress.advance(50_000_000L, 0.1f, 20, false);
        progress.advance(150_000_000L, 0.1f, 20, false);
        assertEquals(0.2, progress.fraction(1), 1e-6);
    }

    @Test
    void primaryAndSecondaryThresholdsShareTheSameAccumulatedWork() {
        var progress = new Speedmine.MiningProgress();
        progress.start(0, 0.35f, 20);
        progress.advance(50_000_000L, 0.35f, 20, false);
        assertEquals(1, progress.fraction(0.7), 1e-6);
        assertEquals(0.7, progress.fraction(1), 1e-6);
    }

    @Test
    void bedrockSwingCheckUsesPacketTypesFromTheLimiter() {
        var blocked = Set.of(GamePacketTypes.SERVERBOUND_PUNCH);
        assertTrue(Speedmine.miningPacketBlocked(60, blocked, GamePacketTypes.SERVERBOUND_PUNCH));
        assertFalse(Speedmine.miningPacketBlocked(60, blocked, GamePacketTypes.SERVERBOUND_PLAYER_ACTION));
        assertFalse(Speedmine.miningPacketBlocked(0, blocked, GamePacketTypes.SERVERBOUND_PUNCH));
    }

    @Test
    void autoMineCanIdentifyExplicitlyBlockedMiningActions() {
        assertTrue(Speedmine.miningPacketBlocked(60, Set.of(GamePacketTypes.SERVERBOUND_PLAYER_ACTION),
            GamePacketTypes.SERVERBOUND_PLAYER_ACTION));
        assertFalse(Speedmine.miningPacketBlocked(60, Set.of(), GamePacketTypes.SERVERBOUND_PLAYER_ACTION));
    }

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
        assertEquals(expected, Speedmine.canClaimAir(grounded, gliding, allowGliding, creative, spectator, speed, maximum));
    }

    @ParameterizedTest
    @CsvSource({
        "false,false,false,0,false",
        "false,true,false,0,true",
        "false,false,true,10,true",
        "false,false,false,10,true",
        "true,true,false,0,false",
        "true,false,true,10,false",
        "true,true,true,10,false",
        "true,false,false,10,false"
    })
    void multitaskAllowsManualAndAutomaticItemUse(boolean multitask, boolean usingItem, boolean eating,
                                                int priority, boolean expectedPause) {
        assertEquals(expectedPause, Speedmine.shouldPauseMining(multitask, usingItem, eating, priority));
    }

    @Test
    void multitaskStillYieldsToOtherInventoryOwners() {
        for (int priority : new int[] {InventoryManager.Priority.TOTEM, InventoryManager.Priority.SURROUND,
            InventoryManager.Priority.PEARL_PHASE}) {
            assertTrue(Speedmine.shouldPauseMining(true, false, false, priority));
            assertTrue(Speedmine.shouldPauseMining(true, true, true, priority));
        }
    }

    @ParameterizedTest
    @CsvSource({
        "false,true,0,false",
        "false,true,10,false",
        "true,false,0,false",
        "true,false,10,false",
        "true,true,0,true",
        "true,true,10,true"
    })
    void bedrockEatingRequiresItsToggleAndManualOrAutoEating(boolean enabled, boolean eating,
                                                           int priority, boolean expected) {
        assertEquals(expected, Speedmine.canMineBedrockWhileEating(enabled, eating, priority));
    }

    @Test
    void bedrockEatingStillYieldsToOtherInventoryOwners() {
        for (int priority : new int[] {InventoryManager.Priority.TOTEM, InventoryManager.Priority.SURROUND,
            InventoryManager.Priority.PEARL_PHASE}) {
            assertFalse(Speedmine.canMineBedrockWhileEating(true, true, priority));
        }
    }

    @Test
    void bedrockEatingDoesNotUnpauseThePacketMiner() {
        assertTrue(Speedmine.canMineBedrockWhileEating(true, true, InventoryManager.Priority.EATING));
        assertTrue(Speedmine.shouldPauseMining(false, true, true, InventoryManager.Priority.EATING));
    }

    @ParameterizedTest
    @EnumSource(value = Speedmine.RebreakMode.class, names = {"Off", "Strict", "Bypass"})
    void replacementsCannotRebreakBeforeInitialServerConfirmation(Speedmine.RebreakMode mode) {
        assertFalse(mode.canRebreak(false, false, false));
        assertFalse(mode.canRebreak(false, true, true));
    }

    @Test
    void strictWaitsForEachServerResponse() {
        var mode = Speedmine.RebreakMode.Strict;
        assertTrue(mode.canRebreak(true, false, false));
        assertFalse(mode.canRebreak(true, true, false));
        assertTrue(mode.canRebreak(true, false, true));
        assertFalse(mode.canRebreak(true, true, true));
    }

    @Test
    void strongCanRebreakConsecutiveReplacementPacketsWithoutAnAirResponse() {
        var mode = Speedmine.RebreakMode.Strong;
        assertTrue(mode.canRebreak(true, false, false));
        assertTrue(mode.canRebreak(true, true, false));
        assertTrue(mode.isStrong(false), "Strong must skip the TPS start delay immediately.");
    }

    @Test
    void strongRecoversWhenBreakAndPlacementOmitTheInitialAirUpdate() {
        var mode = Speedmine.RebreakMode.Strong;
        assertTrue(mode.canRebreak(false, false, false), "A completed STOP must arm Strong without an air update.");
        assertTrue(mode.canRebreak(false, true, false), "Another replacement must not wait for the prior response.");
        assertTrue(mode.canRebreak(true, true, false));
        assertFalse(Speedmine.RebreakMode.Strict.canRebreak(false, false, false));
        assertFalse(Speedmine.RebreakMode.Bypass.canRebreak(false, false, false));
    }

    @Test
    void strongRetriesCompletedTargetWithoutBypassingAnotherBlocksValidation() {
        BlockPos target = new BlockPos(1, 64, 0), other = target.east();
        var completed = new Speedmine.PendingBreak(target, 2, true, false, 10000);
        var secondary = new Speedmine.PendingBreak(other, 5, true, true, 10000);
        var instant = new Speedmine.PendingBreak(other, 7, false, false, 10000);
        assertTrue(Speedmine.hasPendingNormalBreak(List.of(completed), null), "Strict keeps its confirmation wait.");
        assertFalse(Speedmine.hasPendingNormalBreak(List.of(completed, instant), target));
        assertTrue(Speedmine.hasPendingNormalBreak(List.of(completed, secondary), target));
        assertTrue(Speedmine.hasPendingNormalBreak(List.of(secondary), target));
        assertEquals(5, Speedmine.validationToolSlot(-1, List.of(completed, secondary), -1));
    }

    @Test
    void bypassOnlyStopsWaitingAfterAConfirmedRebreak() {
        var mode = Speedmine.RebreakMode.Bypass;
        assertTrue(mode.canRebreak(true, false, false));
        assertFalse(mode.canRebreak(true, true, false));
        assertFalse(mode.isStrong(false));
        assertTrue(mode.canRebreak(true, true, true));
        assertTrue(mode.isStrong(true));
        assertFalse(mode.canRebreak(true, true, false), "Starting another target must restore Strict behavior.");
    }

    @Test
    void offNeverUsesTheInstantRebreakPath() {
        assertFalse(Speedmine.RebreakMode.Off.canRebreak(true, false, false));
        assertFalse(Speedmine.RebreakMode.Off.canRebreak(true, false, true));
    }

    @ParameterizedTest
    @CsvSource({"1000,20,20", "1000,10,10", "1000,5,5", "50,20,1", "100,10,1", "1000,0,0", "1000,-5,0", "1000,30,20", "-50,20,0"})
    void progressAndStartBudgetFollowServerTicks(long millis, float tps, double ticks) {
        assertEquals(ticks, Speedmine.serverTicks(millis, tps), 1e-9);
    }

    @Test
    void changingTpsKeepsAlreadyEarnedProgress() {
        assertEquals(15, Speedmine.serverTicks(500, 20) + Speedmine.serverTicks(500, 10), 1e-9);
    }

    @Test
    void invalidEstimateFallsBackToVanillaRate() {
        assertEquals(20, Speedmine.serverTicks(1000, Float.NaN), 1e-9);
    }

    @Test
    void fullTpsMatchesUnsyncedStartsEvenWithoutCredit() {
        for (double credit : new double[] {0, 0.98, 1}) {
            assertTrue(Speedmine.canStart(true, 20, credit));
            assertTrue(Speedmine.canStart(false, 10, credit));
        }
        assertTrue(Speedmine.canStart(true, Float.NaN, 0));
    }

    @ParameterizedTest
    @CsvSource({"20,100", "19.99,99", "10,50", "5,25", "0,0"})
    void instantStartRateTracksTpsAcrossUnevenClientTicks(float tps, int expectedStarts) {
        double credit = 0;
        int starts = 0;
        for (int tick = 0; tick < 100; tick++) {
            credit = Speedmine.replenishStartCredit(credit, tick % 2 == 0 ? 49 : 51, tps);
            if (Speedmine.canStart(true, tps, credit)) {
                starts++;
                credit = Math.max(0, credit - 1);
            }
        }
        assertEquals(expectedStarts, starts);
    }

    @Test
    void startCreditCannotAccumulateAnUnlimitedBurstDuringPause() {
        double credit = Speedmine.replenishStartCredit(0, 60000, 10);
        assertTrue(Speedmine.canStart(true, 10, credit));
        assertTrue(Speedmine.canStart(true, 10, credit - 1));
        assertFalse(Speedmine.canStart(true, 10, credit - 2));
    }

    @ParameterizedTest
    @CsvSource({"false,false,false,false,false", "false,true,false,false,true", "false,false,true,false,true", "false,false,false,true,false", "true,false,false,false,true", "false,true,true,true,true"})
    void migrateLocalRemovalToSingleToggle(boolean current, boolean instant, boolean unvalidated,
                                          boolean slow, boolean expected) {
        CompoundTag original = new CompoundTag();
        ListTag values = new ListTag();
        values.add(booleanSetting("client-prediction", current));
        values.add(booleanSetting("instant-client-remove", instant));
        values.add(booleanSetting("validate-break", !unvalidated));
        values.add(booleanSetting("remove-slow-blocks", slow));
        values.add(booleanSetting("tps-sync", true));
        CompoundTag general = new CompoundTag();
        general.putString("name", "General");
        general.put("settings", values);
        ListTag groups = new ListTag();
        groups.add(general);
        CompoundTag savedSettings = new CompoundTag();
        savedSettings.put("groups", groups);
        original.put("settings", savedSettings);
        original.putBoolean("active", true);

        CompoundTag migrated = Speedmine.migrateSettings(original);
        assertTrue(migrated.getBooleanOr("active", false));
        assertEquals(5, values.size(), "Loading must not modify the original profile.");
        var migratedGroup = (CompoundTag) migrated.getCompoundOrEmpty("settings").getListOrEmpty("groups").get(0);
        var migratedValues = migratedGroup.getListOrEmpty("settings");
        assertEquals(2, migratedValues.size());
        assertEquals(expected, ((CompoundTag) migratedValues.get(0)).getBooleanOr("value", false));
        assertTrue(((CompoundTag) migratedValues.get(1)).getBooleanOr("value", false));
        assertEquals(migrated, Speedmine.migrateSettings(migrated));
    }

    @Test
    void migrationRenamesSavedKeepLabel() {
        CompoundTag swap = new CompoundTag();
        swap.putString("name", "swap-mode");
        swap.putString("value", "Keep for Next Tick");
        ListTag values = new ListTag();
        values.add(swap);
        CompoundTag general = new CompoundTag();
        general.putString("name", "General");
        general.put("settings", values);
        ListTag groups = new ListTag();
        groups.add(general);
        CompoundTag settings = new CompoundTag();
        settings.put("groups", groups);
        CompoundTag tag = new CompoundTag();
        tag.put("settings", settings);

        var migrated = (CompoundTag) ((CompoundTag) Speedmine.migrateSettings(tag).getCompoundOrEmpty("settings")
            .getListOrEmpty("groups").get(0)).getListOrEmpty("settings").get(0);
        assertEquals(Speedmine.SwapMode.Keep.toString(), migrated.getStringOr("value", ""));
    }

    @Test
    void migrationHandlesUnchangedLegacyDefaultsWithoutSettings() {
        CompoundTag tag = new CompoundTag();
        assertEquals(tag, Speedmine.migrateSettings(tag));
    }

    @Test
    void migrationAddsPredictionForLegacyProfileWithoutNewToggle() {
        CompoundTag tag = new CompoundTag();
        ListTag values = new ListTag();
        values.add(booleanSetting("instant-client-remove", true));
        CompoundTag general = new CompoundTag();
        general.putString("name", "General");
        general.put("settings", values);
        ListTag groups = new ListTag();
        groups.add(general);
        CompoundTag settings = new CompoundTag();
        settings.put("groups", groups);
        tag.put("settings", settings);

        var migratedGroup = (CompoundTag) Speedmine.migrateSettings(tag)
            .getCompoundOrEmpty("settings").getListOrEmpty("groups").get(0);
        assertEquals(1, migratedGroup.getListOrEmpty("settings").size());
        var prediction = (CompoundTag) migratedGroup.getListOrEmpty("settings").get(0);
        assertEquals("client-prediction", prediction.getStringOr("name", ""));
        assertTrue(prediction.getBooleanOr("value", false));
    }

    @Test
    void sameTickHoldsOnlyForTheFinishingTick() {
        var mode = Speedmine.SwapMode.SameTick;
        assertTrue(mode.shouldRelease(0, true, false, false, false, 0), "A slow break gives the slot back until its last tick.");
        assertFalse(mode.shouldRelease(0, true, true, false, false, 0), "Efficiency needs the tool through a server player tick.");
        assertTrue(mode.shouldRelease(0, false, false, true, true, 0), "No wait for confirmation.");
    }

    @Test
    void endOfTickHoldsOnlyForTheFinishingTick() {
        var mode = Speedmine.SwapMode.EndOfTick;
        assertTrue(mode.shouldRelease(0, true, false, false, false, 0));
        assertFalse(mode.shouldRelease(0, true, true, false, false, 0));
    }

    @Test
    void keepSpansThreeIdleTicksAndConsecutiveReplacements() {
        var mode = Speedmine.SwapMode.Keep;
        assertFalse(mode.shouldRelease(0, false, false, false, false, 0));
        assertFalse(mode.shouldRelease(2, false, false, false, false, 2), "A short pause between blocks keeps the tool's Efficiency on the server.");
        assertFalse(mode.shouldRelease(1, false, false, true, false, 1));
        assertFalse(mode.shouldRelease(5, false, false, true, false, 3), "TPS throttling must not release a queued rebreak.");
        assertFalse(mode.shouldRelease(0, false, false, false, false, 0), "Another STOP renews the hold.");
        assertTrue(mode.shouldRelease(3, false, false, false, false, 3));
    }

    @Test
    void keepDoesNotWaitForServerButRetainsActiveMining() {
        var mode = Speedmine.SwapMode.Keep;
        assertTrue(mode.shouldRelease(3, false, false, false, true, 0));
        assertFalse(mode.shouldRelease(10, true, false, false, false, 0));
    }

    @Test
    void confirmationModePreservesServerWaitAndIdleGrace() {
        var mode = Speedmine.SwapMode.ToolHold;
        assertFalse(mode.shouldRelease(100, false, false, false, true, 3));
        assertFalse(mode.shouldRelease(100, true, false, false, false, 3));
        assertFalse(mode.shouldRelease(100, false, false, false, false, 2));
        assertTrue(mode.shouldRelease(100, false, false, false, false, 3));
    }

    @ParameterizedTest
    @EnumSource(Speedmine.SwapMode.class)
    void normalBreaksHoldThroughSecondaryValidationInEveryMode(Speedmine.SwapMode selected) {
        var normal = selected.forBreak(false, false);
        assertEquals(Speedmine.SwapMode.ToolHold, normal);
        assertFalse(normal.shouldRelease(20, true, false, false, false, 3), "The secondary still needs a server tick with its tool.");
        assertFalse(normal.shouldRelease(20, false, false, false, true, 3), "Client prediction is not confirmation.");
        assertTrue(normal.shouldRelease(20, false, false, false, false, 3));
    }

    @ParameterizedTest
    @EnumSource(Speedmine.SwapMode.class)
    void instantAndPrimedBreaksKeepSelectedSwapTiming(Speedmine.SwapMode selected) {
        assertEquals(selected, selected.forBreak(true, false));
        assertEquals(selected, selected.forBreak(false, true));
    }

    @Test
    void bothCompletedBlocksRetainTheDelayedBlocksTool() {
        var firstClicked = new Speedmine.PendingBreak(new BlockPos(1, 64, 0), 2, true, true, 10000);
        var secondClicked = new Speedmine.PendingBreak(new BlockPos(2, 64, 0), 5, true, false, 10000);
        assertEquals(2, Speedmine.validationToolSlot(-1, List.of(secondClicked, firstClicked), -1));
        assertEquals(2, Speedmine.validationToolSlot(-1, List.of(firstClicked), -1),
            "Confirming the second block must not release the first block's tool.");
        assertEquals(5, Speedmine.validationToolSlot(-1, List.of(secondClicked), -1),
            "Confirming the first block must preserve the second block's validation.");
        assertEquals(-1, Speedmine.validationToolSlot(-1, List.of(), -1));
    }

    @Test
    void finishingPrimaryRestoresTheStillMiningSecondaryTool() {
        var secondClicked = new Speedmine.PendingBreak(new BlockPos(2, 64, 0), 5, true, false, 10000);
        assertEquals(2, Speedmine.validationToolSlot(2, List.of(secondClicked), -1));
        assertEquals(2, Speedmine.validationToolSlot(2, List.of(), 5));
    }

    @Test
    void predictedSecondaryKeepsItsToolWhilePrimaryStillMines() {
        var firstClicked = new Speedmine.PendingBreak(new BlockPos(1, 64, 0), 2, true, true, 10000);
        assertEquals(2, Speedmine.validationToolSlot(-1, List.of(firstClicked), 5));
        assertEquals(5, Speedmine.validationToolSlot(-1, List.of(), 5));
    }

    @Test
    void primedRebreakHoldDoesNotOverrideNormalValidation() {
        var rebreak = new Speedmine.PendingBreak(new BlockPos(3, 64, 0), 7, false, true, 10000);
        assertEquals(5, Speedmine.validationToolSlot(-1, List.of(rebreak), 5));
        assertEquals(-1, Speedmine.validationToolSlot(-1, List.of(rebreak), -1));
    }

    @ParameterizedTest
    @CsvSource({"true,ToolHold", "false,SameTick"})
    void migrateLegacyToolHold(boolean hold, Speedmine.SwapMode expected) {
        CompoundTag original = moduleSettings(booleanSetting("tool-hold", hold));
        CompoundTag migrated = Speedmine.migrateSettings(original);
        var group = (CompoundTag) migrated.getCompoundOrEmpty("settings").getListOrEmpty("groups").get(0);
        assertEquals(1, group.getListOrEmpty("settings").size());
        var mode = (CompoundTag) group.getListOrEmpty("settings").get(0);
        assertEquals("swap-mode", mode.getStringOr("name", ""));
        assertEquals(expected.toString(), mode.getStringOr("value", ""));
        assertEquals(migrated, Speedmine.migrateSettings(migrated));
    }

    @Test
    void explicitSwapModeWinsOverLegacyToolHold() {
        CompoundTag mode = new CompoundTag();
        mode.putString("name", "swap-mode");
        mode.putString("value", Speedmine.SwapMode.Keep.toString());
        CompoundTag migrated = Speedmine.migrateSettings(moduleSettings(booleanSetting("tool-hold", true), mode));
        var group = (CompoundTag) migrated.getCompoundOrEmpty("settings").getListOrEmpty("groups").get(0);
        assertEquals(1, group.getListOrEmpty("settings").size());
        assertEquals(mode, group.getListOrEmpty("settings").get(0));
    }

    private static CompoundTag moduleSettings(CompoundTag... entries) {
        ListTag values = new ListTag();
        for (CompoundTag entry : entries) values.add(entry);
        CompoundTag general = new CompoundTag();
        general.putString("name", "General");
        general.put("settings", values);
        ListTag groups = new ListTag();
        groups.add(general);
        CompoundTag settings = new CompoundTag();
        settings.put("groups", groups);
        CompoundTag module = new CompoundTag();
        module.put("settings", settings);
        return module;
    }

    private static CompoundTag booleanSetting(String name, boolean value) {
        CompoundTag setting = new CompoundTag();
        setting.putString("name", name);
        setting.putBoolean("value", value);
        return setting;
    }


    @Test void crystalSpotNeedsABaseAndFreeSpaceBesideOrOnTheBlock() {
        BlockPos pos = new BlockPos(0, 64, 0), side = pos.east();
        assertTrue(Speedmine.hasCrystalSpot(pos, side.below()::equals, side::equals));
        assertTrue(Speedmine.hasCrystalSpot(pos, pos::equals, pos.above()::equals));
        assertFalse(Speedmine.hasCrystalSpot(pos, side.below()::equals, pos.west()::equals));
        assertFalse(Speedmine.hasCrystalSpot(pos, pos.below()::equals, other -> true), "The opening itself is not free yet.");
    }
}
