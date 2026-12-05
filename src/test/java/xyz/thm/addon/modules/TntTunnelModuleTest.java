/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
 */

package xyz.thm.addon.modules;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponentInitializers;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import xyz.thm.addon.utils.TntTunnelPlanner;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class TntTunnelModuleTest {
    @BeforeAll
    static void bootstrapRegistries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var registries = VanillaRegistries.createLookup();
        BuiltInRegistries.DATA_COMPONENT_INITIALIZERS.build(registries)
                .forEach(DataComponentInitializers.PendingComponents::apply);
    }

    private static Item dyedShulker(DyeColor color) {
        return Blocks.DYED_SHULKER_BOX.pick(color).asItem();
    }

    private static ItemStack shulkerWith(Item item, ItemStack... contents) {
        ItemStack box = new ItemStack(item);
        if (contents.length > 0) {
            box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(contents)));
        }
        return box;
    }

    @Test
    void emptyShulkersAndPreserveItemsDetermineProtection() {
        ItemStack emptyPlain = new ItemStack(Items.SHULKER_BOX);
        ItemStack emptyComponent = new ItemStack(dyedShulker(DyeColor.BLUE));
        emptyComponent.set(DataComponents.CONTAINER, ItemContainerContents.EMPTY);
        ItemStack tntShulker = shulkerWith(dyedShulker(DyeColor.RED), new ItemStack(Items.TNT, 64));
        ItemStack miscShulker = shulkerWith(dyedShulker(DyeColor.WHITE), new ItemStack(Items.NETHERRACK, 1));
        Set<Item> preserve = Set.of(Items.OBSIDIAN, Items.NETHERITE_SWORD, Items.COOKED_BEEF);

        assertTrue(TntTunnelModule.isEmptyShulkerStack(emptyPlain));
        assertTrue(TntTunnelModule.isEmptyShulkerStack(emptyComponent));
        assertFalse(TntTunnelModule.isEmptyShulkerStack(tntShulker));
        assertFalse(TntTunnelModule.isEmptyShulkerStack(miscShulker));

        assertFalse(TntTunnelModule.isProtectedInventoryItem(emptyPlain, true, preserve::contains));
        assertFalse(TntTunnelModule.isProtectedInventoryItem(emptyComponent, true, preserve::contains));
        assertTrue(TntTunnelModule.isProtectedInventoryItem(emptyPlain, false, preserve::contains));
        assertTrue(TntTunnelModule.isProtectedInventoryItem(tntShulker, true, preserve::contains));
        assertTrue(TntTunnelModule.isProtectedInventoryItem(miscShulker, true, preserve::contains));

        // Core bot/high-value supplies + preserve-items stay protected; arbitrary
        // nether loot does not.
        assertTrue(TntTunnelModule.isProtectedInventoryItem(new ItemStack(Items.TNT), true, preserve::contains));
        assertTrue(TntTunnelModule.isProtectedInventoryItem(new ItemStack(Items.OBSIDIAN), true, preserve::contains));
        assertTrue(TntTunnelModule.isProtectedInventoryItem(new ItemStack(Items.NETHERITE_SWORD), true,
                preserve::contains));
        assertFalse(
                TntTunnelModule.isProtectedInventoryItem(new ItemStack(Items.GOLDEN_SWORD), true, preserve::contains));
        assertFalse(TntTunnelModule.isProtectedInventoryItem(new ItemStack(Items.BASALT), true, preserve::contains));
        assertFalse(
                TntTunnelModule.isProtectedInventoryItem(new ItemStack(Items.BONE_BLOCK), true, preserve::contains));
    }

    @Test
    void selectTrashSlotsThrowsUnpreservedNetherLootAndQueuesEmptyShulkersFirst() {
        ItemStack[] slots = new ItemStack[36];
        slots[0] = new ItemStack(Items.DIAMOND_PICKAXE);
        slots[1] = new ItemStack(Items.TNT, 64);
        slots[2] = new ItemStack(Items.NETHERRACK, 64);
        slots[3] = new ItemStack(Items.NETHERRACK, 12);
        slots[4] = new ItemStack(Items.BASALT, 16);
        slots[5] = new ItemStack(Items.SHULKER_BOX);
        slots[6] = shulkerWith(dyedShulker(DyeColor.LIME), new ItemStack(Items.TNT, 32));
        slots[7] = shulkerWith(dyedShulker(DyeColor.YELLOW), new ItemStack(Items.GOLDEN_APPLE, 1));
        ItemStack explicitlyEmpty = new ItemStack(dyedShulker(DyeColor.BLACK));
        explicitlyEmpty.set(DataComponents.CONTAINER, ItemContainerContents.EMPTY);
        slots[8] = explicitlyEmpty;
        slots[9] = new ItemStack(Items.OBSIDIAN, 16);
        slots[10] = new ItemStack(Items.BONE_BLOCK, 5);
        slots[11] = new ItemStack(Items.GOLDEN_SWORD, 1);

        Set<Item> fillItems = Set.of(Items.NETHERRACK);
        Set<Item> preserveItems = Set.of(Items.OBSIDIAN, Items.NETHERITE_SWORD);

        // Empty shulkers first, then all unpreserved items (basalt, bone block, golden
        // sword),
        // keeping the fullest netherrack stack (slot 2) and dropping partial excess
        // (slot 3).
        List<Integer> all = TntTunnelModule.selectTrashSlotsToThrow(
                36, i -> slots[i], true, true, 1, fillItems::contains, preserveItems::contains);
        assertEquals(List.of(5, 8, 4, 10, 11, 3), all);

        // Empty shulkers only (e.g. dropExcessTrash off or inventory not below
        // minEmptySlots):
        List<Integer> shulkersOnly = TntTunnelModule.selectTrashSlotsToThrow(
                36, i -> slots[i], true, false, 1, fillItems::contains, preserveItems::contains);
        assertEquals(List.of(5, 8), shulkersOnly);

        // With ejectEmptyShulkers disabled, only regular unpreserved trash/excess
        // drops:
        List<Integer> trashOnly = TntTunnelModule.selectTrashSlotsToThrow(
                36, i -> slots[i], false, true, 1, fillItems::contains, preserveItems::contains);
        assertEquals(List.of(4, 10, 11, 3), trashOnly);
    }

    @Test
    void restockPickupIgnoresOnlyEmptiedEmptyShulkerDrops() {
        SimpleContainer openContainer = new SimpleContainer(27);
        assertTrue(TntTunnelModule.isContainerInventoryEmpty(openContainer));
        openContainer.setItem(0, new ItemStack(Items.TNT, 1));
        assertFalse(TntTunnelModule.isContainerInventoryEmpty(openContainer));

        ItemStack emptyDrop = new ItemStack(Items.SHULKER_BOX);
        ItemStack partialDrop = shulkerWith(Items.SHULKER_BOX, new ItemStack(Items.TNT, 16));
        ItemStack echestDrop = new ItemStack(Items.ENDER_CHEST);

        assertTrue(TntTunnelModule.shouldIgnoreRestockPickupDrop(emptyDrop, true, false, true));
        assertFalse(TntTunnelModule.shouldIgnoreRestockPickupDrop(emptyDrop, false, false, true));
        assertFalse(TntTunnelModule.shouldIgnoreRestockPickupDrop(emptyDrop, true, false, false));
        assertFalse(TntTunnelModule.shouldIgnoreRestockPickupDrop(emptyDrop, true, true, true));
        assertFalse(TntTunnelModule.shouldIgnoreRestockPickupDrop(partialDrop, true, false, true));
        assertFalse(TntTunnelModule.shouldIgnoreRestockPickupDrop(echestDrop, true, false, true));
    }

    @Test
    void eatingPauseYieldsBeforeAndDuringAutoEatAndResumesCleanly() {
        assertEquals(
                TntTunnelModule.EatingPauseDecision.PAUSE_PENDING_START,
                TntTunnelModule.evaluateEatingPause(true, false, true, 0, 0, 3));
        assertEquals(
                TntTunnelModule.EatingPauseDecision.PAUSE_ACTIVE,
                TntTunnelModule.evaluateEatingPause(true, true, false, 0, 0, 3));
        assertEquals(
                TntTunnelModule.EatingPauseDecision.PAUSE_ACTIVE,
                TntTunnelModule.evaluateEatingPause(true, true, true, 5, 20, 3));

        // Prevents deadlocking forever if AutoEat cannot start with full hotbar:
        assertEquals(
                TntTunnelModule.EatingPauseDecision.RESUME_OR_RUN,
                TntTunnelModule.evaluateEatingPause(true, false, true, 3, 0, 3));
        assertEquals(
                TntTunnelModule.EatingPauseDecision.RESUME_OR_RUN,
                TntTunnelModule.evaluateEatingPause(true, false, true, 0, 5, 3));

        // Resumes immediately once done or if setting is disabled:
        assertEquals(
                TntTunnelModule.EatingPauseDecision.RESUME_OR_RUN,
                TntTunnelModule.evaluateEatingPause(true, false, false, 0, 0, 3));
        assertEquals(
                TntTunnelModule.EatingPauseDecision.RESUME_OR_RUN,
                TntTunnelModule.evaluateEatingPause(false, true, true, 0, 0, 3));
    }

    @Test
    void autoTotemControlAndTntDangerRadiusBehaveAsConfigured() {
        assertTrue(TntTunnelModule.shouldControlAutoTotem(true, true, true, false));
        assertFalse(TntTunnelModule.shouldControlAutoTotem(false, true, true, false));
        assertFalse(TntTunnelModule.shouldControlAutoTotem(true, false, true, false));
        assertFalse(TntTunnelModule.shouldControlAutoTotem(true, true, false, false));
        assertFalse(TntTunnelModule.shouldControlAutoTotem(true, true, true, true));

        Vec3 center = new Vec3(10.5, 65.9, -20.5);
        assertTrue(TntTunnelModule.isWithinRadiusFromCenter(center, 74.5, 65.9, -20.5, 64.0));
        assertFalse(TntTunnelModule.isWithinRadiusFromCenter(center, 74.6, 65.9, -20.5, 64.0));
        assertTrue(TntTunnelModule.isWithinRadiusFromCenter(center, 110.5, 65.9, -20.5, 100.0));
        assertFalse(TntTunnelModule.isWithinRadiusFromCenter(null, 10.5, 65.9, -20.5, 100.0));

        // Large blasts (TNT/Crystal/Creeper/Bed >= 2.5) trigger across the full configured radius (e.g. 100b),
        // while tiny blasts (e.g. Ghast fireball 1.0) only trigger within close 16b proximity.
        assertTrue(TntTunnelModule.shouldTriggerExplodePacket(4.0f, 99.0 * 99.0, 100.0));
        assertFalse(TntTunnelModule.shouldTriggerExplodePacket(1.0f, 50.0 * 50.0, 100.0));
        assertTrue(TntTunnelModule.shouldTriggerExplodePacket(1.0f, 12.0 * 12.0, 100.0));
        assertFalse(TntTunnelModule.shouldTriggerExplodePacket(4.0f, 101.0 * 101.0, 100.0));
    }

    @Test
    void movementSpeedOverrideAndCenteringGuardsPreventAirborneAndApproachSpikes() {
        assertTrue(TntTunnelModule.shouldApplyTunnelSpeedOverride(
                TntTunnelModule.ModuleState.TUNNEL, TntTunnelPlanner.SegmentType.LANE, true, false));
        assertTrue(TntTunnelModule.shouldApplyTunnelSpeedOverride(
                TntTunnelModule.ModuleState.TUNNEL, TntTunnelPlanner.SegmentType.CONNECTOR, true, false));
        assertFalse(TntTunnelModule.shouldApplyTunnelSpeedOverride(
                TntTunnelModule.ModuleState.TUNNEL, TntTunnelPlanner.SegmentType.STAIRCASE, true, false));
        assertFalse(TntTunnelModule.shouldApplyTunnelSpeedOverride(
                TntTunnelModule.ModuleState.TUNNEL, TntTunnelPlanner.SegmentType.VERTICAL, true, false));
        assertFalse(TntTunnelModule.shouldApplyTunnelSpeedOverride(
                TntTunnelModule.ModuleState.TUNNEL, TntTunnelPlanner.SegmentType.LANE, false, false));
        assertFalse(TntTunnelModule.shouldApplyTunnelSpeedOverride(
                TntTunnelModule.ModuleState.TUNNEL, TntTunnelPlanner.SegmentType.LANE, true, true));
        assertFalse(TntTunnelModule.shouldApplyTunnelSpeedOverride(
                TntTunnelModule.ModuleState.APPROACH, TntTunnelPlanner.SegmentType.LANE, true, false));
        assertTrue(TntTunnelModule.shouldApplyTunnelSpeedOverride(
                TntTunnelModule.ModuleState.RESTOCK, null, true, false));
        assertFalse(TntTunnelModule.shouldApplyTunnelSpeedOverride(
                TntTunnelModule.ModuleState.RESTOCK, null, false, false));

        // Centering stays <= vanilla walk speed (0.14 b/tick) and tapers smoothly without a step cliff at 0.6.
        assertEquals(0.14, TntTunnelModule.computeCenteringStepPerTick(1.0, 0.355), 1e-6);
        assertEquals(0.14, TntTunnelModule.computeCenteringStepPerTick(0.6, 0.355), 1e-6);
        assertEquals(0.14, TntTunnelModule.computeCenteringStepPerTick(0.5, 0.355), 1e-6);
        assertEquals(0.07, TntTunnelModule.computeCenteringStepPerTick(0.25, 0.355), 1e-6);
        assertEquals(0.04, TntTunnelModule.computeCenteringStepPerTick(0.09, 0.355), 1e-6);
        assertEquals(0.0, TntTunnelModule.computeCenteringStepPerTick(0.0, 0.355), 1e-6);

        assertTrue(TntTunnelModule.shouldSprintDuringApproach(5.0, 0.0, true));
        assertFalse(TntTunnelModule.shouldSprintDuringApproach(2.5, 0.0, true));
        assertFalse(TntTunnelModule.shouldSprintDuringApproach(5.0, -1.0, true));
        assertFalse(TntTunnelModule.shouldSprintDuringApproach(5.0, 1.0, true));
        assertFalse(TntTunnelModule.shouldSprintDuringApproach(5.0, 0.0, false));

        assertEquals(Direction.SOUTH, TntTunnelModule.selectStableApproachDirection(3.0, 2.8, Direction.Axis.Z));
        assertEquals(Direction.EAST, TntTunnelModule.selectStableApproachDirection(3.0, 2.0, Direction.Axis.Z));
        assertEquals(Direction.SOUTH, TntTunnelModule.selectStableApproachDirection(-0.3, 2.0, Direction.Axis.X));

        List<TntTunnelPlanner.Segment> topDownPath = TntTunnelPlanner.buildPath(
                new BlockPos(0, 60, 0),
                new BlockPos(20, 70, 8),
                4,
                5,
                TntTunnelPlanner.PrimaryAxis.XAxis,
                TntTunnelPlanner.LayerOrder.TopDown,
                TntTunnelPlanner.StartCorner.NorthWest);
        assertEquals(70, topDownPath.getFirst().start().getY());
        assertTrue(topDownPath.stream().anyMatch(
                s -> s.type().isVerticalTransition() && s.end().getY() < s.start().getY()));
        assertFalse(topDownPath.stream().anyMatch(
                s -> s.type().isVerticalTransition() && s.end().getY() > s.start().getY()));
    }
}
