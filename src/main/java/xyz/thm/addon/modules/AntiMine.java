/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */







package xyz.thm.addon.modules;

import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.player.Rotations;
import meteordevelopment.meteorclient.utils.player.SlotUtils;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.orbit.EventPriority;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundBlockDestructionPacket;
import net.minecraft.network.protocol.game.ClientboundLevelEventPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.server.level.BlockDestructionProgress;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.Fireworks;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LevelEvent;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import xyz.thm.addon.THMAddon;
import xyz.thm.addon.settings.DescribedOption;
import xyz.thm.addon.settings.PacketPlacementSettings;
import xyz.thm.addon.utils.BreakPredictor;
import xyz.thm.addon.utils.InventoryManager;
import xyz.thm.addon.utils.PearlPhaser;
import xyz.thm.addon.utils.PingTracker;
import xyz.thm.addon.utils.PlacementUtils;
import xyz.thm.addon.utils.SwapManager;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Reacts to your surround being mined out.
 *
 * PEARL — phases into the block a player is breaking at your feet (moved here out of {@link Phase}).
 * The throw runs through this module's own {@link PearlPhaser}, so it has its own full copy of the
 * Pearl / Self Place settings — pitch, swap, attack, swing, self-fill, self-place and its rotate.
 *
 * CLIP — no pearls, just position. A crystal can't be placed where an entity's hitbox already is, so
 * standing on the corner shared by a mined-out 2x2 puts your 0.6-wide hitbox inside all four columns
 * at once and denies every one of them. With only one neighbour broken there is no corner to take, so
 * it straddles the edge between your block and that hole instead, denying both.
 * A one-high opening is too low to clip into, so Pearl Crawl throws a pearl there and you crawl in it.
 *
 * FIREWORK — plain rockets placed in a mined opening rise until a ceiling stops them and stay there
 * until their flight ends. Any entity in a crystal's space blocks it, so the opening is refilled with a
 * rocket until it closes. With predict-break the rocket goes in just before the block breaks: it spawns
 * inside the block, which does not stop it, and rises to the ceiling.
 */
public class AntiMine extends Module {

    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    public final Setting<Mode> mode = sgGeneral.add(new EnumSetting.Builder<Mode>()
        .name("mode")
        .description("How to avoid crystals when nearby blocks are mined.")
        .defaultValue(Mode.Clip)
        .build());

    public final Setting<Boolean> fireworkRotate = sgGeneral.add(new BoolSetting.Builder()
        .name("firework-rotate")
        .description("Looks at the floor before placing the firework.")
        .defaultValue(true)
        .visible(() -> mode.get() == Mode.Firework)
        .build());

    public final Setting<Boolean> fireworkRaytrace = sgGeneral.add(new BoolSetting.Builder()
        .name("firework-raytrace")
        .description("Clicks the most central floor point visible without a block in between.")
        .defaultValue(true)
        .visible(() -> mode.get() == Mode.Firework)
        .build());

    public final Setting<Boolean> pearlCrawl = sgGeneral.add(new BoolSetting.Builder()
        .name("pearl-crawl")
        .description("Pearls into one-high openings so you crawl there.")
        .defaultValue(true)
        .visible(() -> mode.get() == Mode.Clip)
        .build());

    public final Setting<Boolean> predict = sgGeneral.add(new BoolSetting.Builder()
        .name("predict-break")
        .description("Acts just as the block can first break.")
        .defaultValue(true)
        .visible(() -> mode.get() != Mode.Clip)
        .build());

    public final Setting<BreakPoint> breakPoint = sgGeneral.add(new EnumSetting.Builder<BreakPoint>()
        .name("break-point")
        .description("When the mined block breaks.")
        .defaultValue(BreakPoint.Auto)
        .visible(() -> mode.get() != Mode.Clip && predict.get())
        .build());

    public final Setting<Integer> predictLead = sgGeneral.add(new IntSetting.Builder()
        .name("predict-lead")
        .description("Extra lead time in milliseconds.")
        .defaultValue(0)
        .min(-100)
        .sliderRange(-50, 100)
        .visible(() -> mode.get() != Mode.Clip && predict.get())
        .build());

    public final Setting<Integer> breakStage = sgGeneral.add(new IntSetting.Builder()
        .name("break-stage")
        .description("How far the block has to be broken before phasing. 0 fires the moment mining starts, 9 waits until it is about to pop.")
        .defaultValue(0)
        .range(0, 9)
        .sliderRange(0, 9)
        .visible(() -> mode.get() == Mode.Pearl && !predict.get())
        .build());

    public final Setting<Boolean> pearlClip = sgGeneral.add(new BoolSetting.Builder()
        .name("clip-align")
        .description("Runs Clip's positioning once the pearl has phased you, to square the hitbox up on the opening.")
        .defaultValue(true)
        .visible(() -> mode.get() == Mode.Pearl)
        .build());

    public final Setting<Boolean> selfMine = sgGeneral.add(new BoolSetting.Builder()
        .name("trigger-on-self")
        .description("Also triggers on blocks you mine yourself. Off is the real fight case; on is how you test it solo.")
        .defaultValue(false)
        .visible(() -> mode.get() != Mode.Clip)
        .build());

    public final Setting<Boolean> debug = sgGeneral.add(new BoolSetting.Builder()
        .name("debug")
        .description("Prints which gate stopped a phase — breaking blocks seen, target found, pearl ready.")
        .defaultValue(false)
        .visible(() -> mode.get() == Mode.Pearl)
        .build());

    /**
     * Owns the Pearl / Self Place setting groups and the throw itself, minus attack and self-fill.
     * Its settings show for Pearl mode or Pearl Crawl.
     */
    private final PearlPhaser pearl = new PearlPhaser(settings, false, () -> mode.get() == Mode.Pearl || pearlCrawl.get());

    private BlockPos lastPearlTarget;
    private final BreakPredictor breaks = new BreakPredictor();
    /** Last stage seen per mined neighbour: {miner id, stage}. */
    private final Map<BlockPos, int[]> lastStages = new HashMap<>();
    /** Miners whose last block broke at 100% instead of 70%. */
    private final Map<Integer, Boolean> fullMiners = new HashMap<>();
    /** Both modes fire once per break — cleared again when the surround is whole. */
    private boolean triggered;
    private long lastDebug;
    /** Ticks left to wait for the pearl's teleport before clip-align gives up. */
    private int alignTicks;
    private static final int PHASE_WAIT = 60;
    // nanoTime by which the pearl must have landed; 0 when none is in flight.
    private long landBy;
    /** Mined neighbours to keep a firework in. */
    private final Set<BlockPos> openings = new HashSet<>();
    /** nanoTime until which a sent rocket is pending, per position. */
    private final Map<BlockPos, Long> rocketPending = new HashMap<>();
    private static final int ROCKET_GRID = 9;

    public AntiMine() {
        super(THMAddon.PVP, "anti-mine", "Phases, clips or fills fireworks when your surround gets mined out.");
    }

    @Override
    public void onDeactivate() {
        if (mc.player != null) mc.player.noPhysics = false;
        lastPearlTarget = null;
        triggered = false;
        alignTicks = 0;
        landBy = 0;
        breaks.clear();
        lastStages.clear();
        fullMiners.clear();
        openings.clear();
        rocketPending.clear();
    }

    @EventHandler
    private void onGameLeft(GameLeftEvent event) {
        lastStages.clear();
        fullMiners.clear();
        openings.clear();
        rocketPending.clear();
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.player == null || mc.level == null) return;

        if (mode.get() == Mode.Pearl) {
            // Only while the hitbox is genuinely inside a block. A permanent noClip drops you straight
            // through the floor, so you're never in a surround and nothing ever triggers.
            mc.player.noPhysics = PlacementUtils.isPhasing();
            tickPearl();
        } else {
            mc.player.noPhysics = false;
            if (mode.get() == Mode.Clip) tickClip();
            else tickFirework();
        }
    }

    // ── Pearl ─────────────────────────────────────────────────────────────────

    private void tickPearl() {
        tickPendingAlign();

        BlockPos target = findBreakingNeighbor();
        debug(target);

        if (!pearl.canThrow()) return;
        if (target == null) {
            lastPearlTarget = null;
            return;
        }
        if (predict.get()) throwDue();
        else pearlInto(target);
    }

    /** Throws one tick ahead of the earliest break (70% progress), so the pearl lands as the block goes. */
    private void throwDue() {
        for (BlockPos pos : breaks.due(System.nanoTime(), BreakPredictor.lead(PingTracker.rtt(), predictLead.get()))) {
            if (isNeighbor(pos)) {
                pearlInto(pos);
                return;
            }
        }
    }

    private void pearlInto(BlockPos target) {
        // One phase per block being mined, not one per tick while it's being mined
        if (target.equals(lastPearlTarget) || !pearl.canThrow()) return;
        lastPearlTarget = target;

        if (throwAt(pearlAim(target), pearl.autoPitch.get()) && pearlClip.get()) alignTicks = PHASE_WAIT;
    }

    private boolean throwAt(Vec3 aim, boolean solvePitch) {
        if (!pearl.throwPearl(aim, false, solvePitch)) return false;
        landBy = System.nanoTime() + (PingTracker.rtt() + 250L) * 1_000_000L;
        return true;
    }

    /** Break packets fire the pearl before the client world applies them, ahead of other modules. */
    @EventHandler(priority = EventPriority.HIGHEST)
    private void onReceive(PacketEvent.Receive event) {
        if (event.packet instanceof ClientboundPlayerPositionPacket) {
            mc.execute(() -> landBy = 0);
            return;
        }
        if (Surround.isMiningTick(event.packet)) {
            var effect = (ClientboundLevelEventPacket) event.packet;
            BlockPos mined = effect.getPos().immutable();
            boolean fourth = effect.getType() == LevelEvent.PARTICLES_AND_SOUND_DESTROY_PROGRESS;
            long now = System.nanoTime();
            mc.execute(() -> {
                if (!isActive() || !predict.get() || mc.player == null || mc.level == null || !breaks.tracks(mined)) return;
                breaks.tick(mined, fourth, now);
                if (mode.get() == Mode.Pearl) throwDue();
                else if (mode.get() == Mode.Firework) fireworkDue();
            });
            return;
        }
        BlockPos pos;
        int breaker = -1, stage = -1;
        if (event.packet instanceof ClientboundBlockDestructionPacket crack) {
            pos = crack.getPos().immutable();
            breaker = crack.getId();
            stage = crack.getProgress();
        } else if (Surround.isBreakEffect(event.packet)) {
            pos = ((ClientboundLevelEventPacket) event.packet).getPos().immutable();
        } else return;
        int by = breaker, progress = stage;
        boolean broken = breaker == -1;
        mc.execute(() -> {
            if (!isActive() || mode.get() == Mode.Clip || mc.player == null || mc.level == null || !isNeighbor(pos)) return;
            // The block is already gone: throw now, prediction or not.
            if (broken) {
                // Stage 9 was seen only if mining ran to 100%.
                int[] seen = lastStages.remove(pos);
                if (seen != null) fullMiners.put(seen[0], seen[1] >= 9);
                if (mode.get() == Mode.Pearl) pearlInto(pos);
                return;
            }
            if (!selfMine.get() && by == mc.player.getId()) return;
            if (progress >= 0 && progress <= 9) lastStages.put(pos, new int[]{by, progress});
            else lastStages.remove(pos);
            if (predict.get()) {
                breaks.stage(pos, progress, System.nanoTime(), breaksFull(by));
                if (mode.get() == Mode.Pearl) throwDue();
                else fireworkDue();
            } else if (mode.get() == Mode.Pearl && progress >= breakStage.get() && progress <= 9) pearlInto(pos);
        });
    }

    /** Clip and Firework react to the server's air update instead of waiting for the next tick. */
    public void onServerBlockUpdate(BlockPos pos) {
        if (!isActive() || mc.player == null || mc.level == null || !isNeighbor(pos)) return;
        if (mode.get() == Mode.Clip) tickClip();
        else if (mode.get() == Mode.Firework && mc.level.isEmptyBlock(pos)) {
            openings.add(pos.immutable());
            tickFirework();
        }
    }

    /** Until the predicted throw; MAX_VALUE when none is expected. */
    public static long nanosUntilThrow() {
        AntiMine module = instance();
        if (module == null || module.mode.get() != Mode.Pearl || !module.predict.get() || !module.pearl.canThrow()) return Long.MAX_VALUE;
        return module.breaks.untilDue(System.nanoTime(), BreakPredictor.lead(PingTracker.rtt(), module.predictLead.get()));
    }

    /** An AntiMine pearl has been thrown and not landed yet. */
    public static boolean pearlInFlight() {
        AntiMine module = instance();
        return module != null && module.landBy != 0 && System.nanoTime() - module.landBy < 0;
    }

    /** This module has moved or phased the player, or is about to. */
    public static boolean holdsPosition() {
        AntiMine module = instance();
        return module != null && (pearlInFlight() || module.triggered || PlacementUtils.isPhasing());
    }

    private static AntiMine instance() {
        Modules modules = Modules.get();
        AntiMine module = modules == null ? null : modules.get(AntiMine.class);
        return module != null && module.isActive() ? module : null;
    }

    /**
     * Where the pearl has to land: the floor of the boundary we share with {@code target}, not the
     * target's centre. The teleport drops you exactly where the pearl stopped — aiming at the centre of a
     * block that is still solid means hitting its side face partway up, which leaves you hovering against
     * the wall instead of straddling it. Aiming at the boundary at floor level lands you on the seam at
     * standing height whatever your sub-block offset is, which is the whole point of the phase.
     */
    private Vec3 pearlAim(BlockPos target) {
        BlockPos feet = mc.player.blockPosition();
        int dx = target.getX() - feet.getX();
        int dz = target.getZ() - feet.getZ();

        double x = dx == 0 ? mc.player.getX() : (dx > 0 ? target.getX() : feet.getX());
        double z = dz == 0 ? mc.player.getZ() : (dz > 0 ? target.getZ() : feet.getZ());
        return new Vec3(x, feet.getY(), z);
    }

    /** A tenth into the opening at floor level; landing there forces the crawl pose. */
    private Vec3 crawlAim(BlockPos target) {
        BlockPos feet = mc.player.blockPosition();
        return pearlAim(target).add((target.getX() - feet.getX()) * 0.1, 0, (target.getZ() - feet.getZ()) * 0.1);
    }

    /** Aligns once the pearl has actually landed us inside a block, or gives up. */
    private void tickPendingAlign() {
        if (alignTicks <= 0) return;
        alignTicks--;

        if (PlacementUtils.isPhasing()) {
            align();
            alignTicks = 0;
        }
    }

    /** Any block being broken that touches our own column at feet or head level. */
    private BlockPos findBreakingNeighbor() {
        Iterable<BlockDestructionProgress> infos = breakingInfos();

        for (BlockDestructionProgress info : infos) {
            if (!selfMine.get() && info.getId() == mc.player.getId()) continue;

            if (info.getProgress() < (predict.get() ? 0 : breakStage.get())) continue;

            if (isNeighbor(info.getPos())) return info.getPos();
        }
        return null;
    }

    /** Touches our own column at feet or head level. */
    private boolean isNeighbor(BlockPos pos) {
        BlockPos feet = mc.player.blockPosition();
        int dy = pos.getY() - feet.getY();
        return (dy == 0 || dy == 1) && Math.abs(pos.getX() - feet.getX()) + Math.abs(pos.getZ() - feet.getZ()) == 1;
    }

    private Iterable<BlockDestructionProgress> breakingInfos() {
        return () -> mc.level.destructionProgress().values().stream().flatMap(java.util.Collection::stream).iterator();
    }

    /** One line a second while debug is on, so a silent phase says which gate stopped it. */
    private void debug(BlockPos target) {
        if (!debug.get() || mc.level.getGameTime() - lastDebug < 20) return;
        lastDebug = mc.level.getGameTime();

        StringBuilder seen = new StringBuilder();
        for (BlockDestructionProgress info : breakingInfos()) {
            seen.append(' ').append(info.getPos().toShortString())
                .append("/by").append(info.getId())
                .append("/st").append(info.getProgress());
        }
        info("feet=%s breaking=[%s] target=%s pearl=%s cooldown=%s",
            mc.player.blockPosition().toShortString(),
            seen.toString().trim(),
            target,
            PlacementUtils.getEnderPearlSlot(),
            mc.player.getCooldowns().isOnCooldown(Items.ENDER_PEARL.getDefaultInstance()));
    }

    // ── Clip ──────────────────────────────────────────────────────────────────

    private void tickClip() {
        BlockPos feet = mc.player.blockPosition();
        // Re-arms only once the surround is whole again, so this is one clip per break, not one per tick
        if (!surroundBroken(feet)) {
            triggered = false;
            return;
        }
        if (triggered) return;
        triggered = align() || crawl(feet);
    }

    /**
     * Takes the corner of a mined-out 2x2 if there is one, else straddles the edge into whichever
     * single neighbour is open, so both blocks are denied.
     */
    private boolean align() {
        BlockPos feet = mc.player.blockPosition();

        BlockPos corner = bestOpenCorner(feet);
        if (corner != null) {
            mc.player.setPos(corner.getX(), mc.player.getY(), corner.getZ());
            return true;
        }

        for (Direction dir : Direction.Plane.HORIZONTAL) {
            BlockPos n = feet.relative(dir);
            if (open(n.getX(), n.getZ(), feet.getY())) {
                straddleInto(n);
                return true;
            }
        }
        return false;
    }

    /** Pearls onto the seam with a one-high opening; the server puts you in the crawl pose there. */
    private boolean crawl(BlockPos feet) {
        if (!pearlCrawl.get() || !pearl.canThrow()) return false;
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            BlockPos n = feet.relative(dir);
            if (open(n.getX(), n.getZ(), feet.getY(), 1)) return throwAt(crawlAim(n), true);
        }
        return false;
    }

    /** Some of the surround is gone but not all of it — i.e. we're in a hole, not standing in the open. */
    private boolean surroundBroken(BlockPos feet) {
        int holes = 0;
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            BlockPos n = feet.relative(dir);
            if (open(n.getX(), n.getZ(), feet.getY(), 1)) holes++;
        }
        return holes > 0 && holes < 4;
    }

    /**
     * The nearest of our feet block's four corners whose whole 2x2 of columns is mined out. Standing
     * exactly on it puts the hitbox in all four, so none of them can take a crystal.
     */
    private BlockPos bestOpenCorner(BlockPos feet) {
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;

        for (int dx = 0; dx <= 1; dx++) {
            for (int dz = 0; dz <= 1; dz++) {
                int cx = feet.getX() + dx, cz = feet.getZ() + dz;
                if (!open(cx - 1, cz - 1, feet.getY()) || !open(cx, cz - 1, feet.getY())
                    || !open(cx - 1, cz, feet.getY()) || !open(cx, cz, feet.getY())) continue;

                double dist = mc.player.distanceToSqr(cx, mc.player.getY(), cz);
                if (dist < bestDist) {
                    bestDist = dist;
                    best = new BlockPos(cx, feet.getY(), cz);
                }
            }
        }
        return best;
    }

    private boolean open(int x, int z, int y) {
        return open(x, z, y, 2);
    }

    /** The lowest {@code height} blocks of this column are walk-through. */
    private boolean open(int x, int z, int y, int height) {
        for (int dy = 0; dy < height; dy++) {
            BlockPos pos = new BlockPos(x, y + dy, z);
            if (!mc.level.getBlockState(pos).getCollisionShape(mc.level, pos).isEmpty()
                || PvpSync.clipAvoids(pos)) return false;
        }
        return true;
    }

    /** Sits on the boundary between our block and {@code target}, so the hitbox covers both. */
    private void straddleInto(BlockPos target) {
        BlockPos feet = mc.player.blockPosition();
        double x = mc.player.getX();
        double z = mc.player.getZ();

        int dx = target.getX() - feet.getX();
        int dz = target.getZ() - feet.getZ();
        if (dx != 0) x = target.getX() + (dx > 0 ? 0.0 : 1.0);
        if (dz != 0) z = target.getZ() + (dz > 0 ? 0.0 : 1.0);

        mc.player.setPos(x, mc.player.getY(), z);
    }

    // ── Firework ──────────────────────────────────────────────────────────────

    /** Keeps a rocket in each mined opening while it stays open; any entity there blocks crystals. */
    private void tickFirework() {
        long now = System.nanoTime();
        rocketPending.values().removeIf(until -> now - until >= 0);
        openings.removeIf(pos -> !isNeighbor(pos) || !mc.level.isEmptyBlock(pos));
        for (BlockPos pos : openings) tryFirework(pos);
        if (predict.get()) fireworkDue();
    }

    /** Sends rockets into blocks about to break, so one is inside the moment they go. */
    private void fireworkDue() {
        for (BlockPos pos : breaks.due(System.nanoTime(), BreakPredictor.lead(PingTracker.rtt(), predictLead.get()))) {
            if (isNeighbor(pos)) tryFirework(pos);
        }
    }

    private void tryFirework(BlockPos pos) {
        long now = System.nanoTime();
        Long until = rocketPending.get(pos);
        if (until != null && now - until < 0 || !rocketStays(pos)
            || !mc.level.getEntities((Entity) null, new AABB(pos)).isEmpty()) return;
        if (placeFirework(pos)) rocketPending.put(pos, now + (PingTracker.rtt() + 150L) * 1_000_000L);
    }

    /** A crystal fits here, and a rocket rising from the floor sticks under a ceiling inside the crystal's space. */
    private boolean rocketStays(BlockPos pos) {
        BlockState base = mc.level.getBlockState(pos.below());
        return (base.is(Blocks.OBSIDIAN) || base.is(Blocks.BEDROCK)) && (solid(pos.above()) || solid(pos.above(2)));
    }

    private boolean solid(BlockPos pos) {
        return !mc.level.getBlockState(pos).getCollisionShape(mc.level, pos).isEmpty();
    }

    private boolean placeFirework(BlockPos pos) {
        if (fireworkSlot() == -1) return false;
        BlockHitResult hit = fireworkRaytrace.get() ? PlacementUtils.visibleFaceHit(pos.below(), Direction.UP, ROCKET_GRID, pos)
            : new BlockHitResult(Vec3.atBottomCenterOf(pos), Direction.UP, pos.below(), false);
        if (hit == null) return false;
        Vec3 aim = hit.getLocation();
        if (fireworkRotate.get() && !PvpSync.allowsRotation(Rotations.getYaw(aim))) return false;

        Runnable action = () -> {
            int slot = fireworkSlot();
            if (slot == -1 || mc.player == null) return;
            if (slot == SlotUtils.OFFHAND) {
                PlacementUtils.sendPlacement(pos, hit, InteractionHand.OFF_HAND, PacketPlacementSettings.Mode.Normal);
                return;
            }
            InventoryManager.withItem(this, slot, true, SwapManager.SURROUND,
                () -> PlacementUtils.sendPlacement(pos, hit, InteractionHand.MAIN_HAND, PacketPlacementSettings.Mode.Normal));
        };
        if (fireworkRotate.get()) Rotations.rotate(Rotations.getYaw(aim), Rotations.getPitch(aim), 50, action);
        else action.run();
        return true;
    }

    /** Rockets with stars explode on the ceiling, so only plain ones count; the longest flight wins. */
    private int fireworkSlot() {
        int best = -1, bestFlight = -1;
        for (int i = -1; i < 36; i++) {
            int slot = i < 0 ? SlotUtils.OFFHAND : i;
            ItemStack stack = i < 0 ? mc.player.getOffhandItem() : mc.player.getInventory().getItem(i);
            if (!stack.is(Items.FIREWORK_ROCKET)) continue;
            Fireworks fireworks = stack.get(DataComponents.FIREWORKS);
            if (fireworks != null && !fireworks.explosions().isEmpty()) continue;
            int flight = fireworks == null ? 1 : fireworks.flightDuration();
            if (flight > bestFlight) {
                best = slot;
                bestFlight = flight;
            }
        }
        return best;
    }

    @Override
    public String getInfoString() {
        return mode.get().name();
    }

    private boolean breaksFull(int miner) {
        return switch (breakPoint.get()) {
            case Early -> false;
            case Full -> true;
            case Auto -> fullMiners.getOrDefault(miner, false);
        };
    }

    public enum BreakPoint implements DescribedOption {
        Auto, Early, Full;

        @Override
        public String description() {
            return switch (this) {
                case Auto -> "Learns each player's break point from their last block.";
                case Early -> "Breaks at 70% progress, like packet miners.";
                case Full -> "Breaks at 100% progress, like normal mining.";
            };
        }
    }

    public enum Mode implements DescribedOption {
        Pearl, Clip, Firework;

        @Override
        public String description() {
            return switch (this) {
                case Pearl -> "Pearl into a nearby block when mined.";
                case Clip -> "Move onto a nearby block boundary when mined.";
                case Firework -> "Fill mined blocks under a ceiling with a firework.";
            };
        }
    }
}
