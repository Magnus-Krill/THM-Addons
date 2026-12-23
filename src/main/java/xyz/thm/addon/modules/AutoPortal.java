/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */







package xyz.thm.addon.modules;

import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.meteorclient.utils.player.SwingMode;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import xyz.thm.addon.THMAddon;
import xyz.thm.addon.settings.PacketPlacementSettings;
import xyz.thm.addon.utils.PlacementUtils;
import xyz.thm.addon.utils.RenderUtilsTHM;

import java.util.ArrayList;
import java.util.List;

public class AutoPortal extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final List<BlockPos> waitingForBreak = new ArrayList<>();
    private final Setting<Integer> placeDelay = sgGeneral.add(new IntSetting.Builder()
        .name("place-delay")
        .description("Ticks between each obsidian placement.")
        .defaultValue(1)
        .sliderRange(1, 20)
        .visible(this::usesLocalPlacementRate)
        .build()
    );
    private final Setting<Integer> blocksPerTick = sgGeneral.add(new IntSetting.Builder()
        .name("blocks-per-tick")
        .description("How many blocks to place each tick.")
        .defaultValue(1)
        .sliderRange(1, 5)
        .visible(this::usesLocalPlacementRate)
        .build()
    );
    private final PacketPlacementSettings packet = new PacketPlacementSettings(sgGeneral);
    private final Setting<Boolean> render = sgGeneral.add(new BoolSetting.Builder()
        .name("render")
        .description("Renders the portal frame as it's being placed.")
        .defaultValue(true)
        .build()
    );
    private final Setting<ShapeMode> shapeMode = sgGeneral.add(new EnumSetting.Builder<ShapeMode>()
        .name("shape-mode")
        .description("How the box is rendered.")
        .defaultValue(ShapeMode.Both)
        .build()
    );
    private final Setting<SettingColor> sideColor = sgGeneral.add(new ColorSetting.Builder()
        .name("side-color")
        .defaultValue(new SettingColor(100, 100, 255, 10))
        .build()
    );
    private final Setting<SettingColor> lineColor = sgGeneral.add(new ColorSetting.Builder()
        .name("line-color")
        .defaultValue(new SettingColor(100, 100, 255, 255))
        .build()
    );
    private final List<BlockPos> portalBlocks = new ArrayList<>();
    private int delay = 0;
    private int index = 0;
    public AutoPortal() {
        super(THMAddon.MAIN, "auto-portal", "For the Base Hunter who has places to be.");
    }
    @Override
    public void onActivate() {
        int obsidianCount = mc.player.getOffhandItem().is(Items.OBSIDIAN) ? mc.player.getOffhandItem().getCount() : 0;
        for (int i = 0; i < 36; i++) {
            if (mc.player.getInventory().getItem(i).getItem() == Items.OBSIDIAN) {
                obsidianCount += mc.player.getInventory().getItem(i).getCount();
            }
        }
        if (obsidianCount < 10) {
            error("Not enough obsidian to build the portal (need at least 10)!");
            toggle();
            return;
        }
        portalBlocks.clear();
        index = 0;
        delay = 0;
        Direction forward = mc.player.getDirection();
        Direction right = forward.getClockWise();
        BlockPos standingPos = mc.player.blockPosition();
        BlockPos blockBelow = standingPos.below();
        double blockHeight = mc.level.getBlockState(blockBelow).getCollisionShape(mc.level, blockBelow).max(Direction.Axis.Y);
        if (blockHeight < 1.0) {
            standingPos = standingPos.above();
        }
        BlockPos base = standingPos
            .relative(forward, 2)
            .relative(right, -1);
        int obsidianCheck = 0;
        List<BlockPos> checkPositions = List.of(
            base.relative(right, 1), base.relative(right, 2),
            base.relative(right, 0).above(1), base.relative(right, 0).above(2), base.relative(right, 0).above(3),
            base.relative(right, 3).above(1), base.relative(right, 3).above(2), base.relative(right, 3).above(3),
            base.relative(right, 1).above(4), base.relative(right, 2).above(4)
        );
        boolean obstructed = checkPositions.stream().anyMatch(pos -> !mc.level.getBlockState(pos).canBeReplaced());
        if (obstructed) {
            error("Portal area obstructed. Move and try again.");
            portalBlocks.clear();
            portalBlocks.addAll(checkPositions);
            index = checkPositions.size();
            return;
        }
        for (BlockPos checkPos : checkPositions) {
            if (mc.level.getBlockState(checkPos).getBlock().asItem() == Items.OBSIDIAN) {
                obsidianCheck++;
            }
        }
        if (obsidianCheck >= checkPositions.size()) {
            error("A portal already exists here!");
            toggle();
            return;
        }
        portalBlocks.add(base.relative(right, 1));
        portalBlocks.add(base.relative(right, 2));
        for (int i = 1; i <= 3; i++) {
            portalBlocks.add(base.relative(right, 0).above(i));
        }
        for (int i = 1; i <= 3; i++) {
            portalBlocks.add(base.relative(right, 3).above(i));
        }
        portalBlocks.add(base.relative(right, 1).above(4));
        portalBlocks.add(base.relative(right, 2).above(4));
    }
    @Override
    public void onDeactivate() {
        portalBlocks.clear();
        waitingForBreak.clear();
        index = 0;
        delay = 0;
    }
    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.player == null || mc.level == null) return;
        if (index >= portalBlocks.size()) {
            finishPortal();
            return;
        }
        var mode = packet.mode();
        boolean pace = mode.isPaced();
        if (!pace && ++delay < placeDelay.get()) return;
        int limit = PlacementUtils.placementsPerTick(mode, blocksPerTick.get());
        for (int placed = 0; placed < limit && index < portalBlocks.size(); index++) {
            BlockPos pos = portalBlocks.get(index);
            if (!mc.level.getBlockState(pos).canBeReplaced()) {
                if (mc.level.getBlockState(pos).is(Blocks.OBSIDIAN)) {
                    if (!pace) placed++;
                    continue;
                }
                if (!waitingForBreak.contains(pos)) {
                    if (mc.gameMode != null) {
                        mc.gameMode.startDestroyBlock(pos, Direction.UP);
                        SwingMode.Both.attackSwing(InteractionHand.MAIN_HAND);
                        waitingForBreak.add(pos);
                    }
                }
                return;
            }
            if (PlacementUtils.remainingPlacementPackets(mode) == 0) return;
            waitingForBreak.remove(pos);
            FindItemResult obsidian = InvUtils.findInHotbar(Items.OBSIDIAN);
            if (!obsidian.found() || !placeFrame(pos, obsidian)) return;
            placed++;
        }
        delay = 0;
        if (index >= portalBlocks.size()) finishPortal();
    }

    private boolean usesLocalPlacementRate() {
        return !packet.mode().isPaced();
    }

    private boolean placeFrame(BlockPos pos, FindItemResult obsidian) {
        var mode = packet.mode();
        if (!mode.isPacket()) return PlacementUtils.place(pos, obsidian, false, 0, mode);
        InteractionHand hand = obsidian.isOffhand() ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        if (hand == InteractionHand.MAIN_HAND && !InvUtils.swap(obsidian.slot(), false)) return false;
        return PlacementUtils.sendPlacement(pos, PlacementUtils.packetPlacementHit(pos, null), hand, mode);
    }

    private void finishPortal() {
        if (!portalBlocks.isEmpty()) {
            FindItemResult lighter = InvUtils.findInHotbar(Items.FLINT_AND_STEEL);
            if (lighter.found()) {
                if (PlacementUtils.remainingPlacementPackets(packet.mode()) == 0) return;
                InteractionHand hand = lighter.isOffhand() ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
                if (hand == InteractionHand.MAIN_HAND && !InvUtils.swap(lighter.slot(), false)) return;
                BlockPos base = portalBlocks.getFirst();
                BlockHitResult hit = PlacementUtils.packetPlacementHit(base.above(), Direction.DOWN);
                if (!PlacementUtils.sendPlacement(base.above(), hit, hand, packet.mode())) return;
            }
            info("Portal complete. AutoPortal disabled.");
        }
        toggle();
    }
    @EventHandler
    private void onRender(Render3DEvent event) {
        if (!render.get()) return;
        RenderUtilsTHM.renderBlocks(event, portalBlocks.subList(index, portalBlocks.size()),
            sideColor.get(), lineColor.get(), shapeMode.get());
    }
}
