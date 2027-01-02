/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */







package xyz.thm.addon.modules;

import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import meteordevelopment.meteorclient.events.entity.player.BlockBreakingCooldownEvent;
import meteordevelopment.meteorclient.events.meteor.KeyInputEvent;
import meteordevelopment.meteorclient.events.meteor.MouseClickEvent;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.renderer.text.TextRenderer;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.Utils;
import meteordevelopment.meteorclient.utils.misc.Keybind;
import meteordevelopment.meteorclient.utils.misc.Names;
import meteordevelopment.meteorclient.utils.misc.input.KeyAction;
import meteordevelopment.meteorclient.utils.player.Rotations;
import meteordevelopment.meteorclient.utils.render.NametagUtils;
import meteordevelopment.meteorclient.utils.render.RenderUtils;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.meteorclient.utils.world.BlockIterator;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.orbit.EventPriority;
import meteordevelopment.meteorclient.utils.player.SwingMode;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.GamePacketTypes;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LevelEvent;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;
import xyz.thm.addon.mixin.accessor.ClientPlayerInteractionManagerTHMAccessor;
import xyz.thm.addon.mixin.accessor.PlayerInventoryAccessor;
import xyz.thm.addon.settings.DescribedOption;
import xyz.thm.addon.utils.AirMiner;
import xyz.thm.addon.utils.DeepSwapManager;
import xyz.thm.addon.utils.InventoryManager;
import xyz.thm.addon.utils.PingTracker;
import xyz.thm.addon.utils.RangeUtils;
import xyz.thm.addon.utils.RenderUtilsTHM;
import xyz.thm.addon.utils.SwapManager;

import java.util.*;
import java.util.function.Predicate;

public class Nuker extends Module {
    /** The server breaks a block whose STOP arrives at this progress. */
    private static final double STOP_PROGRESS = 0.7;
    private static final int IDLE_RELEASE_TICKS = 10;

    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgWhitelist = settings.createGroup("Whitelist");
    private final SettingGroup sgRender = settings.createGroup("Render");

    private final Setting<Shape> shape = sgGeneral.add(new EnumSetting.Builder<Shape>()
        .name("shape")
        .description("The shape of nuking algorithm.")
        .defaultValue(Shape.Sphere)
        .build()
    );

    private final Setting<Mode> mode = sgGeneral.add(new EnumSetting.Builder<Mode>()
        .name("mode")
        .description("The way the blocks are broken.")
        .defaultValue(Mode.Flatten)
        .build()
    );

    private final Setting<Double> range = sgGeneral.add(new DoubleSetting.Builder()
        .name("range")
        .description("The break range.")
        .defaultValue(4)
        .min(0)
        .visible(() -> shape.get() != Shape.Cube)
        .build()
    );

    private final Setting<Integer> rangeUp = sgGeneral.add(new IntSetting.Builder().name("up").description("The break range.").defaultValue(1).min(0).visible(() -> shape.get() == Shape.Cube).build());
    private final Setting<Integer> rangeDown = sgGeneral.add(new IntSetting.Builder().name("down").description("The break range.").defaultValue(1).min(0).visible(() -> shape.get() == Shape.Cube).build());
    private final Setting<Integer> rangeLeft = sgGeneral.add(new IntSetting.Builder().name("left").description("The break range.").defaultValue(1).min(0).visible(() -> shape.get() == Shape.Cube).build());
    private final Setting<Integer> rangeRight = sgGeneral.add(new IntSetting.Builder().name("right").description("The break range.").defaultValue(1).min(0).visible(() -> shape.get() == Shape.Cube).build());
    private final Setting<Integer> rangeForward = sgGeneral.add(new IntSetting.Builder().name("forward").description("The break range.").defaultValue(1).min(0).visible(() -> shape.get() == Shape.Cube).build());
    private final Setting<Integer> rangeBack = sgGeneral.add(new IntSetting.Builder().name("back").description("The break range.").defaultValue(1).min(0).visible(() -> shape.get() == Shape.Cube).build());

    private final Setting<Boolean> raycast = sgGeneral.add(new BoolSetting.Builder()
        .name("raycast")
        .description("Only break blocks with line of sight, using walls-range for the rest. Off breaks through walls at full range.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Double> wallsRange = sgGeneral.add(new DoubleSetting.Builder().name("walls-range").description("Range in which to break when behind blocks.").defaultValue(4.0).min(0).sliderMax(6).visible(raycast::get).build());
    private final Setting<Integer> packetLimit = sgGeneral.add(new IntSetting.Builder().name("packet-limit").description("Packets one tick may send.").defaultValue(33).range(4, 200).sliderRange(8, 40).build());
    private final Setting<Boolean> packetDig = sgGeneral.add(new BoolSetting.Builder().name("packet-dig").description("Breaks blocks without predicting their removal.").defaultValue(false).build());
    private final Setting<Boolean> airMine = sgGeneral.add(new BoolSetting.Builder().name("air-mine").description("Mine at ground speed while airborne.").defaultValue(true).build());
    private final Setting<Boolean> standingLast = sgGeneral.add(new BoolSetting.Builder().name("standing-block-last").description("Saves the blocks you stand on for last.").defaultValue(true).build());

    private final Setting<SortMode> sortMode = sgGeneral.add(new EnumSetting.Builder<SortMode>().name("sort-mode").description("The blocks you want to mine first.").defaultValue(SortMode.Closest).build());
    private final Setting<Boolean> suitableTools = sgGeneral.add(new BoolSetting.Builder().name("only-suitable-tools").description("Only mines when using an appropriate tool for the block.").defaultValue(false).build());
    private final Setting<Boolean> interact = sgGeneral.add(new BoolSetting.Builder().name("interact").description("Interacts with the block instead of mining.").defaultValue(false).onChanged(on -> { if (on && isActive()) stopMining(); }).build());
    private final Setting<Boolean> rotate = sgGeneral.add(new BoolSetting.Builder().name("rotate").description("Rotates server-side to the block being mined.").defaultValue(false).build());

    private final Setting<NukerSwapModes> swapMode = sgGeneral.add(new EnumSetting.Builder<NukerSwapModes>().name("swap-mode").description("How Nuker swaps to the best tool.").defaultValue(NukerSwapModes.Silent).build());
    private final Setting<Boolean> avoidLiquidContact = sgGeneral.add(new BoolSetting.Builder().name("avoid-liquid-contact").description("Skips mining blocks that are touching water or lava.").defaultValue(false).build());
    private final Setting<Boolean> mineBedrock = sgGeneral.add(new BoolSetting.Builder().name("mine-bedrock").description("Allows Nuker to mine bedrock.").defaultValue(false).build());
    private final Setting<Double> bedrockRange = sgGeneral.add(new DoubleSetting.Builder().name("bedrock-range").description("Range for bedrock mining.").defaultValue(10.0).min(0.0).sliderRange(0.0, 20.0).visible(mineBedrock::get).build());
    private final Setting<Boolean> keepOuterBedrock = sgGeneral.add(new BoolSetting.Builder().name("keep-outer-bedrock").description("Never mine the world's top or bottom bedrock layer, so you can't punch through the nether roof or into the void.").defaultValue(true).visible(mineBedrock::get).build());

    private final Setting<ListMode> listMode = sgWhitelist.add(new EnumSetting.Builder<ListMode>().name("list-mode").description("Selection mode.").defaultValue(ListMode.Blacklist).build());
    private final Setting<List<Block>> blacklist = sgWhitelist.add(new BlockListSetting.Builder().name("blacklist").description("The blocks you don't want to mine.").visible(() -> listMode.get() == ListMode.Blacklist).build());
    private final Setting<List<Block>> whitelist = sgWhitelist.add(new BlockListSetting.Builder().name("whitelist").description("The blocks you want to mine.").visible(() -> listMode.get() == ListMode.Whitelist).build());
    private final Setting<Keybind> selectBlockBind = sgWhitelist.add(new KeybindSetting.Builder().name("select-block-bind").description("Adds targeted block to list when this button is pressed.").defaultValue(Keybind.none()).build());

    private final Setting<Boolean> swing = sgRender.add(new BoolSetting.Builder().name("swing").description("Whether to swing hand client-side.").defaultValue(true).build());
    private final Setting<Boolean> enableRenderBounding = sgRender.add(new BoolSetting.Builder().name("bounding-box").description("Enable rendering bounding box for Cube and Uniform Cube.").defaultValue(true).build());
    private final Setting<ShapeMode> shapeModeBox = sgRender.add(new EnumSetting.Builder<ShapeMode>().name("nuke-box-mode").description("How the shape for the bounding box is rendered.").defaultValue(ShapeMode.Both).build());
    private final Setting<SettingColor> sideColorBox = sgRender.add(new ColorSetting.Builder().name("side-color").description("The side color of the bounding box.").defaultValue(new SettingColor(16,106,144, 100)).build());
    private final Setting<SettingColor> lineColorBox = sgRender.add(new ColorSetting.Builder().name("line-color").description("The line color of the bounding box.").defaultValue(new SettingColor(16,106,144, 255)).build());
    private final Setting<Boolean> enableRenderBreaking = sgRender.add(new BoolSetting.Builder().name("broken-blocks").description("Enable rendering shapes for broken blocks.").defaultValue(true).build());
    private final Setting<ShapeMode> shapeModeBreak = sgRender.add(new EnumSetting.Builder<ShapeMode>().name("nuke-block-mode").description("How the shapes for broken blocks are rendered.").defaultValue(ShapeMode.Both).visible(enableRenderBreaking::get).build());
    private final Setting<SettingColor> sideColor = sgRender.add(new ColorSetting.Builder().name("target-side-color").description("The side color of target block rendering.").defaultValue(new SettingColor(255, 0, 0, 80)).visible(enableRenderBreaking::get).build());
    private final Setting<SettingColor> lineColor = sgRender.add(new ColorSetting.Builder().name("target-line-color").description("The line color of target block rendering.").defaultValue(new SettingColor(255, 0, 0, 255)).visible(enableRenderBreaking::get).build());

    private final List<BlockPos> blocks = new ArrayList<>();
    private final Set<BlockPos> interacted = new ObjectOpenHashSet<>();
    private final InventoryManager inventoryManager = InventoryManager.getInstance();

    private final BlockPos.MutableBlockPos pos1 = new BlockPos.MutableBlockPos();
    private final BlockPos.MutableBlockPos pos2 = new BlockPos.MutableBlockPos();

    /** Started, breaks at our STOP. The server holds only one. */
    private DoubleMineTarget normalMining;
    /** Stopped early, the server finishes it on its own. */
    private DoubleMineTarget packetMining;
    private int lastServerSlot = -1;
    private int hotbarOnlyTicks;
    private int idleTicks;
    private int packetsLeft;
    private final HighwayBuilderTHM.PendingPacketDigs pendingDigs = new HighwayBuilderTHM.PendingPacketDigs();
    private ServerboundPlayerActionPacket dig;
    private boolean digPredicted;
    private boolean digSent;
    private int maxh;
    private int maxv;
    private BlockPos activeBedrockPos;

    public Nuker() {
        super(Categories.World, "nuker", "Nuker with many additions");
    }

    @Override
    public void onActivate() {
        interacted.clear();
        activeBedrockPos = null;
        normalMining = null;
        packetMining = null;
        lastServerSlot = -1;
        hotbarOnlyTicks = 0;
        idleTicks = 0;
    }

    @Override
    public void onDeactivate() {
        activeBedrockPos = null;
        stopMining();
    }

    private void stopMining() {
        pendingDigs.clear();
        normalMining = null;
        packetMining = null;
        releaseTool();
    }

    public boolean minesInAir() {
        return isActive() && airMine.get() && !interact.get();
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        if (enableRenderBounding.get() && shape.get() != Shape.Sphere && mode.get() != Mode.Smash) {
            int minX = Math.min(pos1.getX(), pos2.getX());
            int minY = Math.min(pos1.getY(), pos2.getY());
            int minZ = Math.min(pos1.getZ(), pos2.getZ());
            int maxX = Math.max(pos1.getX(), pos2.getX());
            int maxY = Math.max(pos1.getY(), pos2.getY());
            int maxZ = Math.max(pos1.getZ(), pos2.getZ());
            RenderUtilsTHM.renderBox(event, minX, minY, minZ, maxX, maxY, maxZ, sideColorBox.get(), lineColorBox.get(), shapeModeBox.get());
        }

    }

    @EventHandler
    private void onRender2D(meteordevelopment.meteorclient.events.render.Render2DEvent event) {
        if (normalMining != null) normalMining.renderLetter(event.graphics);
        if (packetMining != null) packetMining.renderLetter(event.graphics);
    }

    @EventHandler
    private void onMouseClick(MouseClickEvent event) {
        if (event.action == KeyAction.Press) addTargetedBlockToList();
    }

    @EventHandler
    private void onKey(KeyInputEvent event) {
        if (event.action == KeyAction.Press) addTargetedBlockToList();
    }

    @EventHandler
    private void onTickPre(TickEvent.Pre event) {
        tickBedrockMining();
        blocks.clear();

        double pX = mc.player.getX();
        double pY = mc.player.getY();
        double pZ = mc.player.getZ();
        Vec3 eyePos = mc.player.getEyePosition();
        BlockPos playerBlockPos = mc.player.blockPosition();

        if (shape.get() == Shape.UniformCube) range.set((double) Math.round(range.get()));

        double pX_ = pX;
        double pZ_ = pZ;
        int r = (int) Math.round(range.get());

        if (shape.get() == Shape.UniformCube) {
            pX_ += 1;
            pos1.set(pX_ - r, pY - r + 1, pZ - r + 1);
            pos2.set(pX_ + r - 1, pY + r, pZ + r);
            maxh = 0;
            maxv = 0;
        } else if (shape.get() == Shape.Cube) {
            Direction direction = mc.player.getDirection();
            switch (direction) {
                case NORTH -> {
                    pZ_ += 1;
                    pX_ += 1;
                    pos1.set(pX_ - (rangeRight.get() + 1), Math.ceil(pY) - rangeDown.get(), pZ_ - (rangeBack.get() + 1));
                    pos2.set(pX_ + rangeLeft.get(), Math.ceil(pY + rangeUp.get() + 1), pZ_ + rangeForward.get());
                }
                case EAST -> {
                    pos1.set(pX_ - rangeForward.get(), Math.ceil(pY) - rangeDown.get(), pZ_ - rangeRight.get());
                    pos2.set(pX_ + rangeBack.get() + 1, Math.ceil(pY + rangeUp.get() + 1), pZ_ + rangeLeft.get() + 1);
                }
                case SOUTH -> {
                    pX_ += 1;
                    pZ_ += 1;
                    pos1.set(pX_ - (rangeLeft.get() + 1), Math.ceil(pY) - rangeDown.get(), pZ_ - (rangeForward.get() + 1));
                    pos2.set(pX_ + rangeRight.get(), Math.ceil(pY + rangeUp.get() + 1), pZ_ + rangeBack.get());
                }
                case WEST -> {
                    pX_ += 1;
                    pos1.set(pX_ - (rangeBack.get() + 1), Math.ceil(pY) - rangeDown.get(), pZ_ - rangeLeft.get());
                    pos2.set(pX_ + rangeForward.get(), Math.ceil(pY + rangeUp.get() + 1), pZ_ + rangeRight.get() + 1);
                }
                default -> {}
            }
            maxh = 1 + Math.max(Math.max(Math.max(rangeBack.get(), rangeRight.get()), rangeForward.get()), rangeLeft.get());
            maxv = 1 + Math.max(rangeUp.get(), rangeDown.get());
        }

        if (mode.get() == Mode.Flatten) pos1.setY((int) Math.floor(pY + 0.5));

        AABB box = new AABB(net.minecraft.world.phys.Vec3.atCenterOf(pos1), net.minecraft.world.phys.Vec3.atCenterOf(pos2));

        // +2 vertically: range is measured from the eyes now, which sit ~1.62 above the feet the
        // iterator's radius is relative to.
        BlockIterator.register(Math.max((int) Math.ceil(range.get() + 1), maxh), Math.max((int) Math.ceil(range.get() + 2), maxv), (blockPos, blockState) -> {
            Vec3 center = net.minecraft.world.phys.Vec3.atCenterOf(blockPos);

            switch (shape.get()) {
                case Sphere -> {
                    if (!RangeUtils.isInRange(range.get(), blockPos, eyePos)) return;
                }
                case UniformCube -> {
                    if (chebyshevDist(playerBlockPos.getX(), playerBlockPos.getY(), playerBlockPos.getZ(), blockPos.getX(), blockPos.getY(), blockPos.getZ()) >= range.get()) return;
                }
                case Cube -> {
                    if (!box.contains(center)) return;
                }
            }

            if (!mc.level.getWorldBorder().isWithinBounds(blockPos)) return;
            if (mode.get() == Mode.Flatten && blockPos.getY() + 0.5 < pY) return;
            if (mode.get() == Mode.Smash && blockState.getDestroySpeed(mc.level, blockPos) != 0) return;
            if (!BlockUtils.canBreak(blockPos, blockState) && !interact.get()) return;
            if (avoidLiquidContact.get() && touchesLiquid(blockPos)) return;
            if (isOutOfRange(blockPos)) return;
            if (listMode.get() == ListMode.Whitelist && !whitelist.get().contains(blockState.getBlock())) return;
            if (listMode.get() == ListMode.Blacklist && blacklist.get().contains(blockState.getBlock())) return;
            if (interact.get() && interacted.contains(blockPos)) return;

            blocks.add(blockPos.immutable());
        });

        BlockIterator.after(() -> {
            if (sortMode.get() == SortMode.TopDown) {
                blocks.sort(Comparator.comparingDouble(v -> -v.getY()));
            } else if (sortMode.get() != SortMode.None) {
                blocks.sort(Comparator.comparingDouble(v -> Utils.squaredDistance(pX, pY, pZ, v.getX() + 0.5, v.getY() + 0.5, v.getZ() + 0.5) * (sortMode.get() == SortMode.Closest ? 1 : -1)));
            }

            if (blocks.isEmpty()) interacted.clear();
            packetsLeft = packetBudget();
            if (interact.get()) interactBlocks();
            else mineBlocks();
            lastServerSlot = inventoryManager.getServerSlot();
        });
    }

    /** The face to click and the point on it to aim at — nearest exposed side, corner-accurate. */
    private Direction clickFace(BlockPos pos) {
        return RangeUtils.nearestExposedFace(pos);
    }

    private Vec3 aimPoint(BlockPos pos) {
        return RangeUtils.nearestPointOnFace(pos, clickFace(pos));
    }

    /** The side HighwayBuilder clicks, unless a look has to match it. */
    private Direction digFace(BlockPos pos) {
        return rotate.get() ? clickFace(pos) : BlockUtils.getDirection(pos);
    }

    private int packetBudget() {
        // Movement and a ground claim go out on top of the digs.
        int budget = packetLimit.get() - (minesInAir() ? 2 : 1);
        PaketLimiter limiter = Modules.get().get(PaketLimiter.class);
        return limiter == null ? budget : Math.min(budget, limiter.available(interact.get()
            ? GamePacketTypes.SERVERBOUND_USE_ITEM_ON : GamePacketTypes.SERVERBOUND_PLAYER_ACTION));
    }

    private void interactBlocks() {
        for (BlockPos pos : blocks) {
            if (!aim(pos, 1)) return;
            Direction face = clickFace(pos);
            BlockUtils.interact(new BlockHitResult(RangeUtils.nearestPointOnFace(pos, face), face, pos, true), InteractionHand.MAIN_HAND, swing.get());
            interacted.add(pos);
            render(pos);
        }
    }

    /** Instant blocks first. Hard ones only once no instant block is left in range. */
    private void mineBlocks() {
        if (hotbarOnlyTicks > 0) hotbarOnlyTicks--;
        int held = swapMode.get() == NukerSwapModes.None ? mc.player.getInventory().getSelectedSlot() : inventoryManager.getServerSlot();
        Map<BlockState, Integer> tools = new HashMap<>();
        blocks.removeIf(pos -> tools.computeIfAbsent(mc.level.getBlockState(pos), state -> bestSlot(state, held)) == -1);
        if (standingLast.get()) saveStandingBlocks();
        tickDoubleMine();
        // Unpredicted blocks stay in the world until the server answers.
        pendingDigs.expire(System.nanoTime(), pos -> BlockUtils.canBreak(pos, mc.level.getBlockState(pos)));
        blocks.removeIf(pendingDigs::contains);

        int instantSlot = -1, hardSlot = -1;
        for (BlockPos pos : blocks) {
            BlockState state = mc.level.getBlockState(pos);
            // A break above may have removed or changed it.
            if (!BlockUtils.canBreak(pos, state)) continue;
            int tool = tools.computeIfAbsent(state, s -> bestSlot(s, held));
            if (tool == -1) continue;
            if (breakDelta(held, state) >= STOP_PROGRESS && !isWorn(held)) instantSlot = held;
            else if (breakDelta(tool, state) >= STOP_PROGRESS) {
                if (instantSlot == -1) instantSlot = tool;
            } else if (hardSlot == -1) hardSlot = tool;
        }

        if (blocks.isEmpty() && normalMining == null && packetMining == null) {
            if (++idleTicks == IDLE_RELEASE_TICKS) releaseTool();
            return;
        }
        idleTicks = 0;

        int sent = packetsLeft;
        if (instantSlot != -1) {
            if (holdTool(instantSlot)) breakInstantBlocks(instantSlot);
        } else if (activeBedrockPos == null) startDoubleMine(hardSlot);
        if (packetsLeft < sent && swing.get()) SwingMode.Both.attackSwing(InteractionHand.MAIN_HAND);
    }

    /** Drops the blocks under your feet while anything else is left to mine. */
    private void saveStandingBlocks() {
        AABB feet = mc.player.getBoundingBox().expandTowards(0, -0.6, 0);
        Predicate<BlockPos> standing = pos -> pos.getY() + 0.5 < mc.player.getY() && feet.intersects(new AABB(pos));
        if (packetMining != null && !standing.test(packetMining.pos) || !blocks.stream().allMatch(standing)) blocks.removeIf(standing);
    }

    private void breakInstantBlocks(int slot) {
        freeServerTarget();
        for (BlockPos pos : blocks) {
            BlockState state = mc.level.getBlockState(pos);
            double delta = breakDelta(slot, state);
            if (delta < STOP_PROGRESS || !BlockUtils.canBreak(pos, state)) continue;
            boolean instant = delta >= 1;
            if (!aim(pos, instant ? 1 : 2)) return;
            Direction face = digFace(pos);
            boolean predict = !packetDig.get();
            if (!sendDig(ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, pos, face, predict && instant)) return;
            // The server counts one tick of damage for a STOP in the START's tick.
            if (!instant && !sendDig(ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK, pos, face, predict)) return;
            if (!predict) pendingDigs.sent(pos, System.nanoTime(), slot, false);
            render(pos);
        }
    }

    /** Any START resets the block the server is counting, so hand it over as the delayed break or drop it. */
    private void freeServerTarget() {
        if (normalMining != null && packetMining == null && normalMining.stop(false)) packetMining = normalMining;
        normalMining = null;
    }

    private void tickDoubleMine() {
        if (packetMining != null) {
            if (packetMining.isGone() || packetMining.isOverdue()) packetMining = null;
            else AirMiner.get().extend();
        }
        if (normalMining != null && (normalMining.isGone() || !blocks.contains(normalMining.pos))) normalMining = null;
        // Behind a delayed break the server drops an early STOP, so wait one tick more.
        if (normalMining != null && normalMining.progress(packetMining == null ? 1 : 0) >= STOP_PROGRESS
            && holdTool(normalMining.slot) && normalMining.stop(true)) normalMining = null;
    }

    private void startDoubleMine(int bestSlot) {
        DoubleMineTarget mining = packetMining != null ? packetMining : normalMining;
        // The server finishes both blocks with the held tool.
        int slot = mining != null ? mining.slot : bestSlot;
        if (slot == -1 || !holdTool(slot)) return;
        for (BlockPos pos : blocks) {
            if (normalMining != null && packetMining != null) return;
            BlockState state = mc.level.getBlockState(pos);
            if (normalMining != null && normalMining.pos.equals(pos) || packetMining != null && packetMining.pos.equals(pos)
                || !BlockUtils.canBreak(pos, state) || bestSlot(state, slot) != slot) continue;
            if (normalMining != null) {
                if (!normalMining.stop(false)) return;
                packetMining = normalMining;
                normalMining = null;
            }
            DoubleMineTarget target = new DoubleMineTarget(pos, slot);
            if (!target.start()) return;
            normalMining = target;
            render(pos);
        }
    }

    /** Reserves the packets and sends the look first, since servers check the one they already have. */
    private boolean aim(BlockPos pos, int packets) {
        int cost = packets + (rotate.get() ? 1 : 0);
        if (packetsLeft < cost) return false;
        if (rotate.get()) {
            Vec3 aim = aimPoint(pos);
            float yaw = (float) Rotations.getYaw(aim);
            if (!PvpSync.allowsRotation(yaw, true)) return false;
            mc.getConnection().send(new ServerboundMovePlayerPacket.Rot(yaw, (float) Rotations.getPitch(aim),
                mc.player.onGround(), mc.player.horizontalCollision));
        }
        packetsLeft -= cost;
        return true;
    }

    private boolean sendDig(ServerboundPlayerActionPacket.Action action, BlockPos pos, Direction face, boolean predict) {
        digSent = false;
        digPredicted = predict;
        ((ClientPlayerInteractionManagerTHMAccessor) mc.gameMode).thm$sendSequencedPacket(mc.level,
            sequence -> dig = new ServerboundPlayerActionPacket(action, pos, face, sequence));
        dig = null;
        return digSent;
    }

    @EventHandler
    private void onPacketSent(PacketEvent.Sent event) {
        if (dig == null || event.packet != dig) return;
        digSent = true;
        if (!digPredicted) return;
        // Inside the prediction sequence, so the server's answer can roll it back.
        BlockState state = mc.level.getBlockState(dig.getPos());
        mc.level.levelEvent(LevelEvent.PARTICLES_AND_SOUND_DESTROY_BLOCK, dig.getPos(), Block.getId(state));
        mc.level.setBlock(dig.getPos(), state.getFluidState().createLegacyBlock(), Block.UPDATE_ALL);
    }

    private void render(BlockPos pos) {
        if (enableRenderBreaking.get()) RenderUtils.renderTickingBlock(pos, sideColor.get(), lineColor.get(), shapeModeBreak.get(), 0, 8, true, false);
    }

    // Tools

    /** True once the server has held the tool for a tick, since Efficiency only counts from then on. */
    private boolean holdTool(int slot) {
        if (slot >= 9) {
            if (swapMode.get() == NukerSwapModes.InventoryNormal) DeepSwapManager.get().swapIntoHotbar(slot, mc.player.getInventory().getSelectedSlot());
            else if (DeepSwapManager.get().stage(this, slot) < 0) {
                DeepSwapManager.get().restore(this);
                hotbarOnlyTicks = 10;
            }
            return false;
        }
        switch (swapMode.get()) {
            case None -> {}
            case Normal, InventoryNormal -> {
                ((PlayerInventoryAccessor) mc.player.getInventory()).setSelectedSlot(slot);
                if (inventoryManager.getServerSlot() != slot) inventoryManager.setSlotForced(slot);
            }
            case Silent, InventorySilent -> {
                if (!SwapManager.get().hold(this, slot, SwapManager.MINING, false)) return false;
            }
        }
        return lastServerSlot == slot;
    }

    private void releaseTool() {
        SwapManager.get().release(this);
        DeepSwapManager.get().restore(this);
    }

    /** Fastest slot for the block, {@code held} on ties, or -1. */
    private int bestSlot(BlockState state, int held) {
        boolean swaps = swapMode.get() != NukerSwapModes.None;
        boolean inventory = swapMode.get() == NukerSwapModes.InventoryNormal || swapMode.get() == NukerSwapModes.InventorySilent;
        int best = -1;
        double bestDelta = -1;
        if (!swaps || !isWorn(held)) {
            best = held;
            bestDelta = breakDelta(held, state);
        }
        for (int slot = 0; swaps && slot < (inventory && hotbarOnlyTicks == 0 ? 36 : 9); slot++) {
            double delta = breakDelta(slot, state);
            if (delta <= bestDelta || isWorn(slot)) continue;
            best = slot;
            bestDelta = delta;
        }
        if (best != -1 && suitableTools.get() && !mc.player.getInventory().getItem(best).isCorrectToolForDrops(state)) return -1;
        return best;
    }

    /** Less durability than one tick of instant breaks can cost. */
    private boolean isWorn(int slot) {
        ItemStack stack = mc.player.getInventory().getItem(slot);
        return stack.isDamageableItem() && stack.getMaxDamage() - stack.getDamageValue() <= Math.min(40, stack.getMaxDamage() / 4);
    }

    /** Share of the block one tick of mining removes. */
    private double breakDelta(int slot, BlockState state) {
        if (mc.player.isCreative()) return 1;
        double delta = BlockUtils.getBreakDelta(slot, state);
        return AirMiner.get().liftsPenalty() ? delta * 5 : delta;
    }

    private void tickBedrockMining() {
        if (!mineBedrock.get()) {
            activeBedrockPos = null;
            return;
        }
        if (mode.get() == Mode.Smash) {
            activeBedrockPos = null;
            return;
        }

        if (activeBedrockPos != null && mc.level.getBlockState(activeBedrockPos).getBlock() != Blocks.BEDROCK) activeBedrockPos = null;
        if (activeBedrockPos != null && isOutOfBedrockRange(activeBedrockPos)) activeBedrockPos = null;
        if (activeBedrockPos != null && isOuterLayer(activeBedrockPos)) activeBedrockPos = null;
        if (activeBedrockPos != null && !mc.level.getWorldBorder().isWithinBounds(activeBedrockPos)) activeBedrockPos = null;
        if (activeBedrockPos != null && mode.get() == Mode.Flatten && activeBedrockPos.getY() + 0.5 < mc.player.getY()) activeBedrockPos = null;

        if (activeBedrockPos == null) {
            activeBedrockPos = findNearestBedrock();
            if (activeBedrockPos == null) return;
        }

        Direction direction = clickFace(activeBedrockPos);
        if (rotate.get()) {
            Vec3 aim = RangeUtils.nearestPointOnFace(activeBedrockPos, direction);
            Rotations.rotate(Rotations.getYaw(aim), Rotations.getPitch(aim));
        }
        mc.gameMode.continueDestroyBlock(activeBedrockPos, direction);
        if (swing.get()) SwingMode.Both.attackSwing(InteractionHand.MAIN_HAND);
    }

    private boolean touchesLiquid(BlockPos pos) {
        if (isWaterOrLava(pos)) return true;
        for (Direction direction : Direction.values()) {
            if (isWaterOrLava(pos.relative(direction))) return true;
        }
        return false;
    }

    private boolean isWaterOrLava(BlockPos pos) {
        FluidState fluidState = mc.level.getFluidState(pos);
        return fluidState.is(FluidTags.WATER) || fluidState.is(FluidTags.LAVA);
    }

    private BlockPos findNearestBedrock() {
        double range = getBedrockRange();
        double rangeSq = range * range;

        BlockPos origin = mc.player.blockPosition();
        int radius = (int) Math.ceil(range) + 2; // range is eye-relative, origin is feet-relative
        BlockPos best = null;
        double bestDistSq = Double.MAX_VALUE;

        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -radius; dy <= radius; dy++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    BlockPos pos = origin.offset(dx, dy, dz);
                    if (mc.level.getBlockState(pos).getBlock() != Blocks.BEDROCK) continue;
                    if (isOuterLayer(pos)) continue;
                    if (!mc.level.getWorldBorder().isWithinBounds(pos)) continue;

                    double distSq = RangeUtils.squaredDistance(pos, mc.player.getEyePosition());
                    if (distSq > rangeSq) continue;
                    if (mode.get() == Mode.Flatten && pos.getY() + 0.5 < mc.player.getY()) continue;
                    if (distSq < bestDistSq) {
                        bestDistSq = distSq;
                        best = pos.immutable();
                    }
                }
            }
        }

        return best;
    }

    /** The world's very top and very bottom layer — the nether roof's top skin and the void floor. */
    private boolean isOuterLayer(BlockPos pos) {
        if (!keepOuterBedrock.get()) return false;
        int bottom = mc.level.getMinY();
        return pos.getY() <= bottom || pos.getY() >= bottom + mc.level.getHeight() - 1;
    }

    private boolean isOutOfBedrockRange(BlockPos pos) {
        return !RangeUtils.isInRange(getBedrockRange(), pos);
    }

    private double getBedrockRange() {
        return Math.max(0.0, bedrockRange.get());
    }

    private boolean isOutOfRange(BlockPos blockPos) {
        if (!raycast.get()) return false;

        // Aim just inside the nearest face rather than at the centre, so a block only its near side
        // can see still counts as visible. Nudged inwards because a point exactly on the face is a
        // coin flip for the raycast.
        Vec3 pos = RangeUtils.nearestPoint(blockPos).lerp(net.minecraft.world.phys.Vec3.atCenterOf(blockPos), 0.05);
        ClipContext raycastContext = new ClipContext(mc.player.getEyePosition(), pos, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player);
        BlockHitResult result = mc.level.clip(raycastContext);
        if (result == null || !result.getBlockPos().equals(blockPos)) {
            return !RangeUtils.isInRange(wallsRange.get(), blockPos);
        }
        return false;
    }

    private void addTargetedBlockToList() {
        if (!selectBlockBind.get().isPressed() || mc.gui.screen() != null) return;

        HitResult hitResult = mc.hitResult;
        if (!(hitResult instanceof BlockHitResult bhr)) return;

        BlockPos pos = bhr.getBlockPos();
        Block targetBlock = mc.level.getBlockState(pos).getBlock();

        List<Block> list = listMode.get() == ListMode.Whitelist ? whitelist.get() : blacklist.get();
        String modeName = listMode.get().name();

        if (list.contains(targetBlock)) {
            list.remove(targetBlock);
            info("Removed " + Names.get(targetBlock) + " from " + modeName);
        } else {
            list.add(targetBlock);
            info("Added " + Names.get(targetBlock) + " to " + modeName);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    private void onBlockBreakingCooldown(BlockBreakingCooldownEvent event) {
        event.cooldown = 0;
    }

    private class DoubleMineTarget {
        private final BlockPos pos;
        private final BlockState state;
        private final Direction face;
        private final int slot;
        private final int startTick = mc.player.tickCount;
        private final Vector3d vec3 = new Vector3d(0);

        private DoubleMineTarget(BlockPos pos, int slot) {
            this.pos = pos;
            this.state = mc.level.getBlockState(pos);
            this.face = digFace(pos);
            this.slot = slot;
        }

        private boolean start() {
            return aim(pos, 1) && sendDig(ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, pos, face, false);
        }

        private boolean stop(boolean breaks) {
            if (!aim(pos, 1) || !sendDig(ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK, pos, face, breaks && !packetDig.get())) return false;
            if (breaks && packetDig.get()) pendingDigs.sent(pos, System.nanoTime(), slot, false);
            return true;
        }

        private boolean isGone() {
            return mc.level.getBlockState(pos).getBlock() != state.getBlock();
        }

        /** The server should have finished and answered by now. */
        private boolean isOverdue() {
            return progress(-10 - PingTracker.rtt() / 50) >= 1;
        }

        /** The server counts the ticks since START plus one. */
        private double progress(int extraTicks) {
            return breakDelta(slot, state) * (mc.player.tickCount - startTick + extraTicks);
        }

        private void renderLetter(net.minecraft.client.gui.GuiGraphicsExtractor graphics) {
            vec3.set(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
            if (!NametagUtils.to2D(vec3, 2)) return;

            NametagUtils.begin(vec3, graphics);
            TextRenderer.get().begin(graphics, 1.0, false, true);

            String letter = this == packetMining ? "P" : "N";
            double w = TextRenderer.get().getWidth(letter) / 2.0;
            TextRenderer.get().render(letter, -w, 0.0, Color.WHITE, true);

            TextRenderer.get().end();
            NametagUtils.end(graphics);
        }
    }

    public enum ListMode implements DescribedOption {
        Whitelist,
        Blacklist;

        @Override
        public String description() {
            return switch (this) {
                case Whitelist -> "Mine only listed blocks.";
                case Blacklist -> "Skip listed blocks.";
            };
        }
    }

    public enum Mode implements DescribedOption {
        All,
        Flatten,
        Smash;

        @Override
        public String description() {
            return switch (this) {
                case All -> "Mine all eligible blocks in range.";
                case Flatten -> "Mine blocks at or above your feet.";
                case Smash -> "Mine only instantly breakable blocks.";
            };
        }
    }

    public enum SortMode implements DescribedOption {
        None,
        Closest,
        Furthest,
        TopDown;

        @Override
        public String description() {
            return switch (this) {
                case None -> "Use the scan order.";
                case Closest -> "Mine nearest blocks first.";
                case Furthest -> "Mine farthest blocks first.";
                case TopDown -> "Mine highest blocks first.";
            };
        }
    }

    public enum Shape implements DescribedOption {
        Cube,
        UniformCube,
        Sphere;

        @Override
        public String description() {
            return switch (this) {
                case Cube -> "Mine within the configured cuboid.";
                case UniformCube -> "Mine within a cube of equal dimensions.";
                case Sphere -> "Mine within a sphere.";
            };
        }
    }

    public static int chebyshevDist(int x1, int y1, int z1, int x2, int y2, int z2) {
        int dX = Math.abs(x2 - x1);
        int dY = Math.abs(y2 - y1);
        int dZ = Math.abs(z2 - z1);
        return Math.max(Math.max(dX, dY), dZ);
    }

    public enum NukerSwapModes implements DescribedOption {
        None,
        Normal,
        Silent,
        InventoryNormal,
        InventorySilent;

        @Override
        public String description() {
            return switch (this) {
                case None -> "Keep your current tool.";
                case Normal -> "Select the best hotbar tool visibly.";
                case Silent -> "Select the best hotbar tool silently.";
                case InventoryNormal -> "Move an inventory tool to the hotbar and keep it.";
                case InventorySilent -> "Use an inventory tool and restore its slot.";
            };
        }
    }
}
