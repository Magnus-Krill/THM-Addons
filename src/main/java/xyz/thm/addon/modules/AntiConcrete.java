/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */







package xyz.thm.addon.modules;

import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.entity.SortPriority;
import meteordevelopment.meteorclient.utils.entity.TargetUtils;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.player.SlotUtils;
import meteordevelopment.meteorclient.utils.player.Rotations;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import xyz.thm.addon.THMAddon;
import xyz.thm.addon.settings.PacketPlacementSettings;
import xyz.thm.addon.utils.PlacementUtils;
import xyz.thm.addon.settings.DescribedOption;
import xyz.thm.addon.utils.InventoryManager;

public class AntiConcrete extends Module {
    public AntiConcrete() {
        super(THMAddon.PVP, "AntiConcrete",
            "Places a button under yourself when enemies are nearby or dropping blocks above you.");
    }

    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final PacketPlacementSettings packetPlacement = new PacketPlacementSettings(sgGeneral);

    // -------------------- General Settings -------------------- //
    private final Setting<Mode> mode = sgGeneral.add(new EnumSetting.Builder<Mode>()
        .name("mode")
        .description("When to place the button, or Mine to break concrete inside you.")
        .defaultValue(Mode.Strict)
        .build()
    );

    private final Setting<Integer> range = sgGeneral.add(new IntSetting.Builder()
        .name("smart-range")
        .description("Enemy range to trigger placing.")
        .defaultValue(3)
        .min(1)
        .sliderRange(1, 7)
        .build()
    );

    private final Setting<Boolean> silentSwap = sgGeneral.add(new BoolSetting.Builder()
        .name("silent-inventory-swap")
        .description("Temporarily moves a button to hotbar slot.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> hotbarSlotSetting = sgGeneral.add(new IntSetting.Builder()
        .name("hotbar-slot")
        .description("Which hotbar slot to place the button into (1-9).")
        .defaultValue(1)
        .min(1)
        .sliderMax(9)
        .build()
    );

    private final Setting<Integer> returnDelay = sgGeneral.add(new IntSetting.Builder()
        .name("return-delay")
        .description("Delay before returning button to inventory (in ticks). 20 ticks = 1 second.")
        .defaultValue(40)
        .min(1)
        .sliderMax(200)
        .build()
    );

    private final Setting<Boolean> rotate = sgGeneral.add(new BoolSetting.Builder()
        .name("rotate")
        .description("Rotate toward blocks when placing.")
        .defaultValue(true)
        .build()
    );

    // -------------------- State / Cooldowns -------------------- //
    private int returnTimer = 0;
    private int originalSlot = -1; // store original inventory slot index when we moved item
    private boolean waitingToReturn = false;
    private int noButtonCooldown = 0;
    private int placeCooldown = 0; // short cooldown to avoid placing every tick

    private static final int HOTBAR_MAX_INDEX = 8; // 0..8

    // -------------------- Event Handlers -------------------- //
    @EventHandler
    public void onTick(TickEvent.Pre event) {
        // safety null checks
        if (mc.player == null || mc.level == null) return;

        // handle returning a swapped button
        if (waitingToReturn) {
            if (--returnTimer <= 0) {
                // try to move back only if hotbar still has the button at configured slot
                int hotbarIndex = hotbarSlotSetting.get() - 1;
                if (hotbarIndex < 0) hotbarIndex = 0;
                if (originalSlot >= 0) {
                    // guard: ensure indexes are sane
                    try {
                        InventoryManager.swapSlots(SlotUtils.indexToId(originalSlot), hotbarIndex);
                    } catch (Exception e) { THMAddon.LOG.debug("AntiConcrete: returning swapped button failed", e); }
                }
                waitingToReturn = false;
                originalSlot = -1;
            }
        }

        if (noButtonCooldown > 0) noButtonCooldown--;
        if (placeCooldown > 0) placeCooldown--;

        if (mode.get() == Mode.Mine) {
            mineConcreteInside();
            return;
        }

        // target check
        if (TargetUtils.getPlayerTarget(range.get(), SortPriority.LowestDistance) != null) {
            if (mode.get() == Mode.Smart) {
                if (isConcreteAbove()) tryPlaceButton();
            } else {
                tryPlaceButton();
            }
        }
    }

    // -------------------- Core Logic -------------------- //
    private void mineConcreteInside() {
        BlockPos feet = mc.player.blockPosition();
        for (BlockPos pos : new BlockPos[]{feet, feet.above()}) {
            if (!isFallingTrapBlock(mc.level.getBlockState(pos).getBlock())) continue;
            // Speedmine's auto-rebreak re-mines the spot if more concrete lands
            if (!Speedmine.INSTANCE.isActive()) Speedmine.INSTANCE.toggle();
            Speedmine.INSTANCE.requestBreak(pos);
        }
    }

    private void tryPlaceButton() {
        // don't spam placements
        if (placeCooldown > 0) return;

        BlockPos currentPos = mc.player.blockPosition();

        // don't place if there's already a button block or if there is no solid block to place onto
        Block blockAt = mc.level.getBlockState(currentPos).getBlock();
        if (isButtonBlock(blockAt)) return;

        if (!BlockUtils.canPlace(currentPos)) return;

        FindItemResult button = InvUtils.findInHotbar(stack -> isButton(stack.getItem()));

        originalSlot = -1;
        boolean swapped = false;

        if (!button.found() && silentSwap.get()) {
            // find in inventory (not hotbar)
            FindItemResult invButton = InvUtils.find(stack -> isButton(stack.getItem()));
            if (invButton.found() && invButton.slot() > HOTBAR_MAX_INDEX) {
                int hotbarSlot = Math.max(0, Math.min(HOTBAR_MAX_INDEX, hotbarSlotSetting.get() - 1));
                originalSlot = invButton.slot();
                // move it to hotbar slot
                InventoryManager.swapSlots(SlotUtils.indexToId(invButton.slot()), hotbarSlot);
                swapped = true;

                // re-find in hotbar
                button = InvUtils.findInHotbar(stack -> isButton(stack.getItem()));
            }
        }

        if (!button.found()) {
            if (noButtonCooldown == 0) {
                warning("No button in hotbar or inventory.");
                noButtonCooldown = 40; // 2 seconds
            }
            return;
        }

        if (rotate.get() && !PvpSync.allowsRotation(Rotations.getYaw(net.minecraft.world.phys.Vec3.atCenterOf(currentPos)))) return;
        // rotate only briefly — rotate to center of block (yaw/pitch)
        if (rotate.get()) {
            Rotations.rotate(Rotations.getYaw(net.minecraft.world.phys.Vec3.atCenterOf(currentPos)), Rotations.getPitch(net.minecraft.world.phys.Vec3.atCenterOf(currentPos)));
        }

        // place and set cooldown to avoid placing every tick
        if (PlacementUtils.place(currentPos, button, rotate.get(), 0, packetPlacement.mode())) placeCooldown = 6;

        // schedule return of swapped item
        if (swapped && originalSlot != -1) {
            returnTimer = Math.max(1, returnDelay.get());
            waitingToReturn = true;
        }
    }

    private boolean isConcreteAbove() {
        BlockPos base = mc.player.blockPosition();

        for (int i = 1; i <= 3; i++) {
            if (isFallingTrapBlock(mc.level.getBlockState(base.above(i)).getBlock())) return true;
        }

        AABB box = new AABB(
            mc.player.getX() - 0.5, mc.player.getY() + 1, mc.player.getZ() - 0.5,
            mc.player.getX() + 0.5, mc.player.getY() + 4, mc.player.getZ() + 0.5
        );

        for (Entity entity : mc.level.getEntities(null, box)) {
            if (entity instanceof FallingBlockEntity falling) {
                if (isFallingTrapBlock(falling.getBlockState().getBlock())) return true;
            }
        }

        return false;
    }

    private boolean isFallingTrapBlock(Block block) {
        return block.toString().contains("concrete_powder") ||
            block == Blocks.GRAVEL || block == Blocks.SAND || block == Blocks.RED_SAND ||
            block == Blocks.SUSPICIOUS_SAND || block == Blocks.SUSPICIOUS_GRAVEL;
    }

    private boolean isButtonBlock(Block block) {
        return block.toString().toLowerCase().contains("button");
    }

    private boolean isButton(Item item) {
        return item.toString().toLowerCase().contains("button");
    }

    // -------------------- Enums -------------------- //
    public enum Mode implements DescribedOption {
        Strict,
        Smart,
        Mine;

        @Override
        public String description() {
            return switch (this) {
                case Strict -> "Place a button when enemies are nearby.";
                case Smart -> "Place a button when enemies drop concrete above you.";
                case Mine -> "Mine concrete inside your hitbox.";
            };
        }
    }
}
