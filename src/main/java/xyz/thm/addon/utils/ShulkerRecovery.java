/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.utils;

import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.api.pathing.goals.GoalBlock;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.movement.speed.Speed;
import meteordevelopment.meteorclient.systems.modules.world.Timer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import xyz.thm.addon.modules.HighwayBuilderTHM;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/** Watches the restock shulker and holds HighwayBuilder until a mined one is back in the inventory. By Vortex7171. */
public final class ShulkerRecovery {
    private enum Phase { Watching, Waiting, Fetching, Returning }

    private static final int SEARCH_BREAK_SPOT_TICKS = 20 * 15;
    private static final int LOST_TICKS = 20 * 90;
    private static final int FETCH_LIMIT_TICKS = 20 * 240;
    private static final int RETURN_LIMIT_TICKS = 20 * 90;
    private static final int PATH_RETRY_TICKS = 20;
    private static final int DROP_SLOT_TICKS = 10;

    private final HighwayBuilderTHM builder;

    private Phase phase = Phase.Watching;
    private ClientLevel level;
    private BlockPos pos;
    private Item item;
    private int baseline;
    private Vec3 anchor;
    private float anchorYaw;
    private float anchorPitch;
    private int ticks;
    private int missingTicks;
    private int slotTicks;
    private boolean warnedFull;

    private IBaritone baritone;
    private BlockPos goal;
    private int pathTicks;
    private int failedPaths;
    private boolean restoreTimer;
    private boolean restoreSpeed;

    public ShulkerRecovery(HighwayBuilderTHM builder) {
        this.builder = builder;
    }

    public boolean isRecovering() {
        return pos != null && phase != Phase.Watching;
    }

    public boolean isPathing() {
        return baritone != null;
    }

    /** Returns true while the builder must not run its own state. */
    public boolean tick(int waitTicks, BlockPos[] candidates) {
        if (pos != null && level != mc.level) reset();
        if (pos == null) {
            watch(candidates);
            return false;
        }

        boolean present = mc.level.getBlockState(pos).getBlock() instanceof ShulkerBoxBlock;
        if (slotTicks > 0) slotTicks--;

        if (phase == Phase.Watching) {
            if (present) {
                baseline = Math.min(baseline, count());
                if (mc.player.onGround()) rememberAnchor();
                // Left behind without being broken.
                if (mc.player.blockPosition().distSqr(pos) > 36) reset();
                else freeSlotIfFull();
                return false;
            }
            phase = Phase.Waiting;
            ticks = 0;
            missingTicks = 0;
            failedPaths = 0;
        }

        // The server rejected the break, so go back and let the builder mine it again.
        if (present && atAnchor()) {
            stopPathing();
            phase = Phase.Watching;
            return false;
        }
        if (present) phase = Phase.Returning;
        else if (phase != Phase.Returning && count() > baseline) {
            builder.restockDebug("Shulker is back in the inventory.");
            stopPathing();
            phase = Phase.Returning;
            ticks = 0;
            failedPaths = 0;
        }

        switch (phase) {
            case Waiting -> {
                builder.step("WaitShulker");
                halt();
                freeSlotIfFull();
                if (++ticks >= waitTicks + Math.min(PingTracker.rtt() / 50, 100)) {
                    phase = Phase.Fetching;
                    ticks = 0;
                }
            }
            case Fetching -> {
                builder.step("FetchShulker");
                freeSlotIfFull();
                ItemEntity drop = findDrop();
                if (drop != null) {
                    missingTicks = 0;
                    moveTo(drop.position(), 0.3);
                } else if (++missingTicks > SEARCH_BREAK_SPOT_TICKS) moveTo(Vec3.atBottomCenterOf(pos), 0.3);
                else halt();
                if (missingTicks > LOST_TICKS || ++ticks > FETCH_LIMIT_TICKS) fail("could not pick up the mined shulker");
            }
            case Returning -> {
                builder.step("ReturnShulker");
                if (atAnchor()) {
                    mc.player.setYRot(anchorYaw);
                    mc.player.setXRot(anchorPitch);
                    if (!present) reset();
                } else {
                    moveTo(anchor, 0.3);
                    if (++ticks > RETURN_LIMIT_TICKS) fail("could not walk back after picking up the shulker");
                }
            }
            case Watching -> {}
        }
        return true;
    }

    /** Stops moving but keeps tracking, for eating, combat and server pauses. */
    public void pause() {
        stopPathing();
    }

    public void reset() {
        stopPathing();
        pos = null;
        item = null;
        level = null;
        anchor = null;
        phase = Phase.Watching;
    }

    private void watch(BlockPos[] candidates) {
        if (mc.player.getAbilities().instabuild) return;
        for (BlockPos candidate : candidates) {
            if (candidate == null) continue;
            if (!(mc.level.getBlockState(candidate).getBlock() instanceof ShulkerBoxBlock shulker)) continue;
            pos = candidate.immutable();
            level = mc.level;
            item = shulker.asItem();
            warnedFull = false;
            baseline = count();
            phase = Phase.Watching;
            rememberAnchor();
            return;
        }
    }

    private void rememberAnchor() {
        anchor = mc.player.position();
        anchorYaw = mc.player.getYRot();
        anchorPitch = mc.player.getXRot();
    }

    private boolean atAnchor() {
        double dx = anchor.x - mc.player.getX();
        double dz = anchor.z - mc.player.getZ();
        return dx * dx + dz * dz <= 0.3 * 0.3 && Math.abs(anchor.y - mc.player.getY()) <= 0.5;
    }

    private void freeSlotIfFull() {
        if (slotTicks > 0 || mc.player.getInventory().getFreeSlot() != -1) return;
        slotTicks = DROP_SLOT_TICKS;
        if (!builder.freeSlotForShulker() && !warnedFull) {
            warnedFull = true;
            builder.warning("Inventory is full with nothing to throw out. Free one slot for the shulker.");
        }
    }

    private int count() {
        int count = 0;
        for (int i = 0; i < mc.player.getInventory().getNonEquipmentItems().size(); i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            if (stack.getItem() == item) count += stack.getCount();
        }
        ItemStack offhand = mc.player.getOffhandItem();
        if (offhand.getItem() == item) count += offhand.getCount();
        return count;
    }

    private ItemEntity findDrop() {
        ItemEntity nearest = null;
        double best = Double.POSITIVE_INFINITY;
        for (ItemEntity entity : mc.level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(16))) {
            if (entity.getItem().getItem() != item) continue;
            double distance = entity.position().distanceToSqr(Vec3.atCenterOf(pos));
            if (distance < best) {
                nearest = entity;
                best = distance;
            }
        }
        return nearest;
    }

    /** Baritone between blocks, plain walking inside the target block or once Baritone has given up. */
    private void moveTo(Vec3 target, double radius) {
        BlockPos targetBlock = BlockPos.containing(target);
        double dx = target.x - mc.player.getX();
        double dz = target.z - mc.player.getZ();
        if (mc.player.blockPosition().equals(targetBlock) || failedPaths >= 3) {
            stopPathing();
            if (dx * dx + dz * dz <= radius * radius) builder.stopForShulker();
            else builder.walkForShulker(target);
            return;
        }

        if (baritone == null) startPathing();
        if (baritone == null) {
            builder.walkForShulker(target);
            return;
        }
        if (pathTicks > 0) pathTicks--;
        boolean idle = !baritone.getPathingBehavior().isPathing() && !baritone.getCustomGoalProcess().isActive();
        if (targetBlock.equals(goal) && !(idle && pathTicks == 0)) return;
        if (targetBlock.equals(goal)) failedPaths++;
        goal = targetBlock;
        pathTicks = PATH_RETRY_TICKS;
        baritone.getCustomGoalProcess().setGoalAndPath(new GoalBlock(targetBlock));
    }

    private void halt() {
        stopPathing();
        builder.stopForShulker();
    }

    private void startPathing() {
        baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
        if (baritone == null) return;
        builder.stopForShulker();
        Timer timer = Modules.get().get(Timer.class);
        restoreTimer = timer.isActive();
        if (restoreTimer) timer.disable();
        Speed speed = Modules.get().get(Speed.class);
        restoreSpeed = !builder.ownsSpeed() && speed.isActive();
        if (restoreSpeed) speed.disable();
    }

    private void stopPathing() {
        goal = null;
        // Other owners may be pathing, so only take back what was started here.
        if (baritone == null) return;
        baritone.getPathingBehavior().cancelEverything();
        baritone.getCustomGoalProcess().setGoal(null);
        baritone.getInputOverrideHandler().clearAllKeys();
        baritone = null;
        if (restoreTimer) Modules.get().get(Timer.class).enable();
        if (restoreSpeed) Modules.get().get(Speed.class).enable();
        builder.reclaimInput();
    }

    private void fail(String reason) {
        BlockPos at = pos;
        reset();
        builder.error("Stopped: %s broken at %d %d %d.", reason, at.getX(), at.getY(), at.getZ());
    }
}
