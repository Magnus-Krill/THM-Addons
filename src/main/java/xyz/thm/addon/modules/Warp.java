/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.modules;

import meteordevelopment.meteorclient.events.entity.player.PlayerMoveEvent;
import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.mixininterface.IVec3;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.ColorSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.friends.Friends;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.world.Timer;
import meteordevelopment.meteorclient.utils.player.CustomPlayerInput;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.orbit.EventPriority;
import net.minecraft.client.player.ClientInput;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ServerboundKeepAlivePacket;
import net.minecraft.network.protocol.common.ServerboundPongPacket;
import net.minecraft.network.protocol.common.ServerboundResourcePackPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.ping.ServerboundPingRequestPacket;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import xyz.thm.addon.THMAddon;
import xyz.thm.addon.settings.DescribedOption;
import xyz.thm.addon.utils.PacketChoke;
import xyz.thm.addon.utils.RenderUtilsTHM;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.function.ToDoubleFunction;

/**
 * Spends saved-up movement in a burst, optionally straight into an enemy's hole.
 * Charge, boost and fake lag follow Open Zio's Warp and FakeLag (MIT).
 */
public class Warp extends Module {
    private static final int MAX_DROP = 3;
    /** Ticks to sprint one block, to jump onto one, and to fall 0 to 3 blocks. */
    private static final double WALK = 3.6, JUMP = 3;
    private static final double[] FALL = {0, 5, 8, 10};
    private static final double STEP = 0.6, JUMP_HEIGHT = 1.2;
    /** Collision height of blocks that can neither be entered nor stood on. */
    static final double BLOCKED = 2;
    /** Centre offset at which the hitbox still fits inside one block. */
    private static final double INSIDE = 0.19;

    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgRender = settings.createGroup("Render");

    private final Setting<Boolean> aggro = sgGeneral.add(new BoolSetting.Builder()
        .name("aggro").description("Warps into the nearest reachable enemy's hole.")
        .defaultValue(true).build());

    private final Setting<Integer> boost = sgGeneral.add(new IntSetting.Builder()
        .name("boost").description("Speed multiplier while warping.")
        .defaultValue(2).range(2, 20).sliderRange(2, 20).build());

    private final Setting<Integer> charge = sgGeneral.add(new IntSetting.Builder()
        .name("charge").description("Maximum extra movement ticks per warp.")
        .defaultValue(18).range(1, 40).sliderRange(1, 40).build());

    private final Setting<Integer> chargeSpeed = sgGeneral.add(new IntSetting.Builder()
        .name("charge-speed").description("Charge gained per tick of standing still.")
        .defaultValue(4).range(1, 4).sliderRange(1, 4).build());

    private final Setting<Recharge> recharge = sgGeneral.add(new EnumSetting.Builder<Recharge>()
        .name("recharge").description("Charge available when enabled.")
        .defaultValue(Recharge.Instant).build());

    private final Setting<Boolean> fakeLag = sgGeneral.add(new BoolSetting.Builder()
        .name("fake-lag").description("Holds packets during the warp and sends them all at the end.")
        .defaultValue(true).build());

    private final Setting<Boolean> autoDisable = sgGeneral.add(new BoolSetting.Builder()
        .name("auto-disable").description("Turns off after one warp.")
        .defaultValue(true).build());

    private final Setting<Boolean> render = sgRender.add(new BoolSetting.Builder()
        .name("render").description("Shows where others still see you.")
        .defaultValue(true).visible(fakeLag::get).build());

    private final Setting<SettingColor> sideColor = sgRender.add(new ColorSetting.Builder()
        .name("side-color").description("Fill color.")
        .defaultValue(new SettingColor(189, 129, 255, 50)).visible(() -> fakeLag.get() && render.get()).build());

    private final Setting<SettingColor> lineColor = sgRender.add(new ColorSetting.Builder()
        .name("line-color").description("Outline color.")
        .defaultValue(new SettingColor(189, 129, 255, 200)).visible(() -> fakeLag.get() && render.get()).build());

    private final PacketChoke<Packet<?>> choke = new PacketChoke<>();
    private final CustomPlayerInput input = new CustomPlayerInput();
    private ClientInput previousInput;
    private volatile boolean lagging, corrected;
    private boolean warping, reported;
    private double charged;
    private AABB origin;

    /** Set only during an aggro warp. */
    private List<BlockPos> path;
    private int step, ticksLeft;

    public Warp() {
        super(THMAddon.PVP, "warp", "Dashes forward in a burst, or straight into an enemy's hole.");
    }

    /** True while an aggro warp steers the player, so nothing else may move them. */
    public static boolean steering() {
        Modules modules = Modules.get();
        Warp warp = modules == null ? null : modules.get(Warp.class);
        return warp != null && warp.path != null;
    }

    @Override
    public void onActivate() {
        charged = recharge.get() == Recharge.Instant ? charge.get() : 0;
        reported = false;
        corrected = false;
    }

    @Override
    public void onDeactivate() {
        stop(true);
    }

    @Override
    public String getInfoString() {
        return String.valueOf((int) charged);
    }

    @EventHandler
    private void onGameLeft(GameLeftEvent event) {
        choke.clear();
        stop(false);
    }

    @EventHandler
    private void onReceive(PacketEvent.Receive event) {
        if (event.packet instanceof ClientboundPlayerPositionPacket) corrected = true;
    }

    /** Below other movement modules, so they cannot replace the charge or the first step. */
    @EventHandler(priority = EventPriority.LOWEST)
    private void onTickPre(TickEvent.Pre event) {
        if (mc.player == null || mc.level == null) return;
        if (corrected) {
            corrected = false;
            if (warping) {
                finish(false);
                return;
            }
        }
        if (path != null && (!mc.player.isAlive() || mc.player.input != input)) {
            finish(false);
            return;
        }
        if (aggro.get() || path != null) tickAggro();
        else tickPlain();
    }

    private void tickPlain() {
        boolean moving = mc.player.input.getMoveVector().lengthSquared() > 0;
        if (moving && charged > 0) start();
        else if (warping && charged <= 0) finish(true);
        else if (warping) stop(true);
    }

    private void tickAggro() {
        if (path == null) {
            if (warping) stop(true);
            if (!canSteer() || !findPath()) return;
            previousInput = mc.player.input;
            mc.player.input = input;
            input.stop();
            input.forward(true);
            input.sprint(true);
            start();
        }
        // The rest of an underestimated path runs at normal speed.
        if (charged <= 0) setTimer(Timer.OFF);
        if (mc.player.onGround() && standHeight(this::top, path.get(step)) - mc.player.getY() > STEP) mc.player.jumpFromGround();
    }

    private boolean canSteer() {
        return charged >= 1 && mc.player.isAlive() && mc.player.onGround() && !mc.player.isPassenger() && !mc.player.isFallFlying()
            && !mc.player.isInWater() && !mc.player.isInLava() && !mc.player.getAbilities().flying;
    }

    private boolean findPath() {
        // The server refills one move per tick, so only the boosted share uses charge.
        double budget = charged / chargePerMove();
        Set<BlockPos> goals = new HashSet<>();
        for (Player player : mc.level.players()) {
            if (player == mc.player || !player.isAlive() || player.isSpectator() || !Friends.get().shouldAttack(player)
                || player.distanceTo(mc.player) > budget / WALK + MAX_DROP) continue;
            // Half a block up, so ender chests and soul sand count as floor.
            goals.add(BlockPos.containing(player.getX(), player.getY() + 0.5, player.getZ()));
        }
        BlockPos start = mc.player.getOnPos().above();
        goals.remove(start);
        List<BlockPos> found = goals.isEmpty() ? null : findPath(this::top, start, goals, budget);
        if (found == null) {
            if (!reported) info("No enemy hole in reach yet, waiting.");
            reported = true;
            return false;
        }
        path = found;
        step = 0;
        ticksLeft = (int) budget + 20;
        return true;
    }

    private double chargePerMove() {
        return (boost.get() - 1.0) / boost.get();
    }

    private double top(BlockPos pos) {
        BlockState state = mc.level.getBlockState(pos);
        if (!state.getFluidState().isEmpty() || PearlOut.dangerous(state)) return BLOCKED;
        VoxelShape shape = state.getCollisionShape(mc.level, pos);
        return shape.isEmpty() ? 0 : shape.max(Direction.Axis.Y);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    private void onMove(PlayerMoveEvent event) {
        if (path == null || event.type != MoverType.SELF) return;
        BlockPos target = path.get(step);
        double dx = target.getX() + 0.5 - mc.player.getX(), dz = target.getZ() + 0.5 - mc.player.getZ();
        double distance = Math.sqrt(dx * dx + dz * dz);
        // Terminal ground speed for the current speed attribute, sprint and potions included.
        double speed = mc.player.getAttributeValue(Attributes.MOVEMENT_SPEED) * 2.158;
        double scale = distance > speed ? speed / distance : 1;
        ((IVec3) event.movement).meteor$set(dx * scale, event.movement.y, dz * scale);
    }

    @EventHandler
    private void onTickPost(TickEvent.Post event) {
        if (mc.player == null || mc.level == null) return;
        if (mc.player.position().distanceToSqr(mc.player.xo, mc.player.yo, mc.player.zo) == 0) {
            if (!warping) charged = Math.min(charge.get(), charged + chargeSpeed.get());
        } else if (warping) charged = Math.max(0, charged - chargePerMove());

        if (path == null) return;
        while (step < path.size() && reached(path.get(step), step == path.size() - 1)) step++;
        if (step == path.size()) finish(true);
        else if (--ticksLeft <= 0) {
            error("Got stuck on the way.");
            finish(true);
        }
    }

    private boolean reached(BlockPos pos, boolean last) {
        double above = mc.player.getY() - standHeight(this::top, pos);
        return Math.abs(pos.getX() + 0.5 - mc.player.getX()) <= INSIDE && Math.abs(pos.getZ() + 0.5 - mc.player.getZ()) <= INSIDE
            && above >= -0.01 && above <= 0.5 && (!last || mc.player.onGround());
    }

    private void start() {
        if (!warping && fakeLag.get()) {
            origin = mc.player.getBoundingBox();
            choke.clear();
            lagging = true;
        }
        warping = true;
        setTimer(boost.get());
    }

    private void finish(boolean sendMoves) {
        stop(sendMoves);
        if (autoDisable.get()) toggle();
    }

    /** Without {@code sendMoves} the held moves are dropped, since a server correction made them invalid. */
    private void stop(boolean sendMoves) {
        if (warping) setTimer(Timer.OFF);
        warping = false;
        if (path != null) {
            path = null;
            if (mc.player != null) {
                if (mc.player.input == input) mc.player.input = previousInput;
                mc.player.setDeltaMovement(0, mc.player.getDeltaMovement().y, 0);
            }
            previousInput = null;
        }
        if (!lagging) return;
        // Everything else held still goes out: a lost slot change would desync the hotbar.
        if (mc.getConnection() != null) {
            Connection connection = mc.getConnection().getConnection();
            choke.release(packet -> {
                if (sendMoves || !(packet instanceof ServerboundMovePlayerPacket)) connection.send(packet, null, true);
            });
        }
        lagging = false;
        choke.clear();
    }

    private void setTimer(double multiplier) {
        Modules.get().get(Timer.class).setOverride(multiplier);
    }

    /**
     * Called below Meteor's send events, so held packets already count as sent to other modules.
     * Tick-end packets are held too: 26.3 servers disconnect on two positions without one in between.
     */
    public boolean holdOutgoingPacket(Connection connection, Packet<?> packet) {
        if (!lagging || mc.getConnection() == null || connection != mc.getConnection().getConnection()) return false;
        if (packet instanceof ServerboundKeepAlivePacket || packet instanceof ServerboundPongPacket
            || packet instanceof ServerboundPingRequestPacket || packet instanceof ServerboundResourcePackPacket
            || packet instanceof ServerboundAcceptTeleportationPacket) return false;
        return choke.hold(packet);
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        if (lagging && render.get()) RenderUtilsTHM.renderBox(event, origin, sideColor.get(), lineColor.get(), ShapeMode.Both);
    }

    private record Node(BlockPos pos, Node parent, double cost) {}

    private static double standHeight(ToDoubleFunction<BlockPos> top, BlockPos feet) {
        return feet.getY() - 1 + top.applyAsDouble(feet.below());
    }

    /**
     * Feet positions from {@code start} to the cheapest goal within {@code maxTicks}, or null.
     * {@code top} gives a block's collision height: 0 when it can be entered, above 1 when it cannot be stood on.
     */
    static List<BlockPos> findPath(ToDoubleFunction<BlockPos> top, BlockPos start, Set<BlockPos> goals, double maxTicks) {
        PriorityQueue<Node> open = new PriorityQueue<>(Comparator.comparingDouble(Node::cost));
        Set<BlockPos> closed = new HashSet<>();
        open.add(new Node(start, null, 0));
        while (!open.isEmpty()) {
            Node node = open.poll();
            if (!closed.add(node.pos)) continue;
            if (goals.contains(node.pos)) {
                List<BlockPos> path = new ArrayList<>();
                for (Node n = node; n != null; n = n.parent) path.addFirst(n.pos);
                return path;
            }
            for (Direction direction : Direction.Plane.HORIZONTAL) {
                BlockPos side = node.pos.relative(direction);
                if (!fits(top, side)) {
                    if (fits(top, side.above())) visit(open, top, node, side.above(), WALK, maxTicks);
                    continue;
                }
                for (int drop = 0; drop <= MAX_DROP; drop++) {
                    BlockPos feet = side.below(drop);
                    if (top.applyAsDouble(feet.below()) == 0) continue;
                    visit(open, top, node, feet, WALK + FALL[drop], maxTicks);
                    break;
                }
                BlockPos diagonal = side.relative(direction.getClockWise());
                if (fits(top, node.pos.relative(direction.getClockWise())) && fits(top, diagonal)) {
                    visit(open, top, node, diagonal, WALK * Math.sqrt(2), maxTicks);
                }
            }
        }
        return null;
    }

    private static boolean fits(ToDoubleFunction<BlockPos> top, BlockPos feet) {
        return top.applyAsDouble(feet) == 0 && top.applyAsDouble(feet.above()) == 0;
    }

    private static void visit(PriorityQueue<Node> open, ToDoubleFunction<BlockPos> top, Node from, BlockPos feet, double cost, double maxTicks) {
        double floor = top.applyAsDouble(feet.below());
        if (floor <= 0 || floor > 1) return;
        double rise = standHeight(top, feet) - standHeight(top, from.pos);
        if (rise > STEP) {
            if (rise > JUMP_HEIGHT || top.applyAsDouble(from.pos.above(2)) != 0) return;
            cost += JUMP;
        }
        if (from.cost + cost <= maxTicks) open.add(new Node(feet, from, from.cost + cost));
    }

    public enum Recharge implements DescribedOption {
        Instant("Start fully charged."),
        Standing("Build charge by standing still.");
        private final String description;
        Recharge(String description) { this.description = description; }
        @Override public String description() { return description; }
    }
}
