/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.modules;

import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.friends.Friends;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.meteorclient.utils.player.SwingMode;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import xyz.thm.addon.THMAddon;
import xyz.thm.addon.mixin.accessor.ClientPlayerInteractionManagerTHMAccessor;
import xyz.thm.addon.utils.InventoryManager;
import xyz.thm.addon.utils.RotationUtils;
import xyz.thm.addon.utils.SwapManager;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ForkJoinPool;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/** Throws a pearl to the reachable safe spot farthest from nearby enemies, then turns itself off. */
public class PearlOut extends Module {
    private static final int MAX_TICKS = 120;
    /** Vanilla's throw spread is about one degree; gaps narrower than it are unsafe, so a 2° sweep misses nothing usable. */
    private static final float SPREAD = 1.2f, COARSE = 2, FINE = 0.5f;
    private static final int YAWS = (int) (360 / COARSE), PITCHES = (int) (178 / COARSE) + 1;
    /** Best coarse landings refined on the fine grid, and candidates spread-checked per parallel batch. */
    private static final int SEEDS = 24, BATCH = 48;
    /** Prefilter ray length; a path blocked this early never reaches min-distance. */
    private static final double FREE_RAY = 3;
    /** Half the cores, so the game keeps the rest; parallel streams inside a task stay in this pool. */
    private static final ForkJoinPool POOL = new ForkJoinPool(Math.max(1, Runtime.getRuntime().availableProcessors() / 2));
    private static final long RETRY_NANOS = 250_000_000L;
    private static final Comparator<Landing> FARTHEST = Comparator.comparingDouble(Landing::score).reversed();

    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Double> enemyRange = sgGeneral.add(new DoubleSetting.Builder()
        .name("enemy-range").description("Enemies within this range are escaped from.")
        .defaultValue(16).range(1, 64).sliderRange(4, 32).build());

    private final Setting<Double> minDistance = sgGeneral.add(new DoubleSetting.Builder()
        .name("min-distance").description("Minimum distance the pearl has to carry you.")
        .defaultValue(8).range(FREE_RAY, 60).sliderRange(FREE_RAY, 30).build());

    private final Setting<Double> maxFall = sgGeneral.add(new DoubleSetting.Builder()
        .name("max-fall").description("Maximum drop after landing.")
        .defaultValue(3).range(0, 20).sliderRange(0, 10).build());

    /** Everything a search reads besides the world, captured on the client thread. */
    private record Throw(Level level, Vec3 spawn, Vec3 shooter, EntityDimensions size, List<AABB> obstacles,
                         List<Vec3> enemies, double minDistance, double maxFall) {}

    private record Landing(float yaw, float pitch, Vec3 pos, double score) {}

    private CompletableFuture<Landing> search;
    private int generation;
    private boolean reported;
    private long retryAt;
    /** What the server knows: the last sent position, its delta and on-ground flag. */
    private Vec3 sentPos, sentMovement = Vec3.ZERO;
    private boolean sentOnGround, movedThisTick;

    public PearlOut() {
        super(THMAddon.PVP, "pearl-out", "Throws a pearl to the safest spot away from enemies.");
    }

    @Override
    public void onActivate() {
        search = null;
        reported = false;
        retryAt = 0;
        sentPos = null;
        sentMovement = Vec3.ZERO;
        movedThisTick = false;
        update();
    }

    @Override
    public void onDeactivate() {
        search = null;
        generation++;
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        update();
    }

    /** Mirrors the server's known movement, which a thrown pearl inherits. */
    @EventHandler
    private void onSent(PacketEvent.Sent event) {
        if (event.packet instanceof ServerboundMovePlayerPacket move && mc.player != null) {
            Vec3 last = sentPos != null ? sentPos : mc.player.position();
            Vec3 pos = new Vec3(move.getX(last.x), move.getY(last.y), move.getZ(last.z));
            sentMovement = pos.subtract(last);
            sentPos = pos;
            sentOnGround = move.isOnGround();
            movedThisTick = true;
        } else if (event.packet instanceof ServerboundClientTickEndPacket) {
            if (!movedThisTick) sentMovement = Vec3.ZERO;
            movedThisTick = false;
        }
    }

    private void update() {
        if (mc.player == null || mc.level == null || !ready() || search != null) return;
        if (retryAt != 0 && System.nanoTime() - retryAt < 0) return;
        Throw snapshot = snapshot();
        if (snapshot.enemies.isEmpty()) {
            stop("No enemy in range.");
            return;
        }
        int id = ++generation;
        search = CompletableFuture.supplyAsync(() -> best(snapshot), POOL).exceptionally(e -> null);
        // Runs on the client thread as soon as the search ends, not at the next tick.
        search.thenAccept(best -> mc.execute(() -> finish(id, best)));
    }

    private void finish(int id, Landing best) {
        if (id != generation || !isActive() || mc.player == null || mc.level == null) return;
        search = null;
        if (!ready()) return;
        if (best == null) {
            if (!reported) info("No safe path yet, still searching.");
            reported = true;
            retryAt = System.nanoTime() + RETRY_NANOS;
            return;
        }
        // You or the world moved while searching: search again right away.
        if (!holds(snapshot(), best)) {
            update();
            return;
        }
        boolean offhand = mc.player.getOffhandItem().is(Items.ENDER_PEARL);
        throwPearl(best.yaw, best.pitch, offhand, offhand ? -1 : pearlSlot());
        toggle();
    }

    /** False after turning off because no pearl can be thrown. */
    private boolean ready() {
        if (mc.player.getCooldowns().isOnCooldown(Items.ENDER_PEARL.getDefaultInstance())) {
            stop("Pearl is on cooldown.");
            return false;
        }
        if (!mc.player.getOffhandItem().is(Items.ENDER_PEARL) && pearlSlot() == -1) {
            stop("No ender pearl.");
            return false;
        }
        return true;
    }

    private void stop(String reason) {
        error(reason);
        toggle();
    }

    private Throw snapshot() {
        List<AABB> obstacles = new ArrayList<>();
        for (Entity entity : mc.level.getEntities(mc.player, mc.player.getBoundingBox().inflate(MAX_TICKS),
            entity -> entity.canBeHitByProjectile() && !mc.player.isPassengerOfSameVehicle(entity))) {
            obstacles.add(entity.getBoundingBox().inflate(0.3));
        }
        List<Vec3> enemies = new ArrayList<>();
        for (Player player : mc.level.players()) {
            if (player != mc.player && player.isAlive() && !player.isSpectator() && Friends.get().shouldAttack(player)
                && player.distanceTo(mc.player) <= enemyRange.get()) enemies.add(player.position());
        }
        // The server spawns the pearl at its own copy of your position and adds the last packet's movement.
        boolean tracked = sentPos != null;
        Vec3 feet = tracked ? sentPos : mc.player.position();
        Vec3 own = tracked ? sentMovement : mc.player.getKnownMovement();
        boolean onGround = tracked ? sentOnGround : mc.player.onGround();
        Vec3 spawn = feet.add(0, mc.player.getEyeHeight(mc.player.getPose()) - 0.1, 0);
        return new Throw(mc.level, spawn, new Vec3(own.x, onGround ? 0 : own.y, own.z),
            mc.player.getDimensions(Pose.STANDING), obstacles, enemies, minDistance.get(), maxFall.get());
    }

    private void throwPearl(float yaw, float pitch, boolean offhand, int slot) {
        Runnable send = () -> {
            RotationUtils rotations = RotationUtils.getInstance();
            rotations.setRotationSilent(yaw, pitch);
            try {
                InteractionHand hand = offhand ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
                ((ClientPlayerInteractionManagerTHMAccessor) mc.gameMode)
                    .thm$sendSequencedPacket(mc.level, sequence -> new ServerboundUseItemPacket(hand, sequence, yaw, pitch));
                SwingMode.Both.interactSwing(hand);
            } finally {
                rotations.setRotationSilentSync();
            }
        };
        if (offhand) send.run();
        else InventoryManager.withItem(this, slot, true, SwapManager.PEARL, send);
    }

    private int pearlSlot() {
        for (int i = 0; i < 36; i++) if (mc.player.getInventory().getItem(i).is(Items.ENDER_PEARL)) return i;
        return -1;
    }

    /**
     * Runs off-thread on read-only world access: a coarse sweep over open angles, a fine sweep around the
     * best landings, then the farthest landing from the nearest enemy whose spread neighbours land close by.
     */
    private static Landing best(Throw t) {
        List<Landing> landings = simulate(t, IntStream.range(0, YAWS * PITCHES).parallel()
            .mapToObj(i -> new float[]{(i % YAWS) * COARSE, -89 + (i / YAWS) * COARSE})
            .filter(angle -> free(t, angle[0], angle[1])));
        List<Landing> seeds = landings.subList(0, Math.min(SEEDS, landings.size()));
        landings.addAll(simulate(t, seeds.parallelStream().flatMap(seed -> IntStream.range(0, 49)
            .mapToObj(k -> new float[]{seed.yaw + (k % 7 - 3) * FINE, seed.pitch + (k / 7 - 3) * FINE}))
            .filter(angle -> Math.abs(angle[1]) <= 90)));
        landings.sort(FARTHEST);
        for (int from = 0; from < landings.size(); from += BATCH) {
            // findFirst keeps the order, so the farthest steady landing in the batch wins.
            Optional<Landing> steady = landings.subList(from, Math.min(from + BATCH, landings.size()))
                .parallelStream().filter(landing -> steady(t, landing)).findFirst();
            if (steady.isPresent()) return steady.get();
        }
        return null;
    }

    /** Landings sorted farthest first. */
    private static List<Landing> simulate(Throw t, Stream<float[]> angles) {
        List<Landing> landings = new ArrayList<>(angles.map(angle -> {
            Vec3 pos = land(t, angle[0], angle[1]);
            return pos == null ? null : new Landing(angle[0], angle[1], pos, nearest(pos, t.enemies));
        }).filter(Objects::nonNull).toList());
        landings.sort(FARTHEST);
        return landings;
    }

    private static Vec3 direction(float yaw, float pitch) {
        float yawRad = yaw * Mth.DEG_TO_RAD, pitchRad = pitch * Mth.DEG_TO_RAD;
        return new Vec3(-Mth.sin(yawRad) * Mth.cos(pitchRad), -Mth.sin(pitchRad), Mth.cos(yawRad) * Mth.cos(pitchRad));
    }

    private static boolean free(Throw t, float yaw, float pitch) {
        return clip(t, t.spawn, t.spawn.add(direction(yaw, pitch).scale(FREE_RAY))).getType() == HitResult.Type.MISS;
    }

    private static HitResult clip(Throw t, Vec3 from, Vec3 to) {
        return t.level.clipIncludingBorder(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()));
    }

    /** The throw must still land safely and close to the planned spot. */
    private static boolean holds(Throw t, Landing landing) {
        Vec3 pos = land(t, landing.yaw, landing.pitch);
        return pos != null && pos.distanceTo(landing.pos) <= 4;
    }

    /** Eight throws around the aim, as far off as vanilla's random spread reaches. */
    private static boolean steady(Throw t, Landing landing) {
        for (int i = 0; i < 8; i++) {
            double angle = i * Math.PI / 4;
            float yaw = landing.yaw + (float) (Math.cos(angle) * SPREAD), pitch = landing.pitch + (float) (Math.sin(angle) * SPREAD);
            if (!holds(t, new Landing(yaw, pitch, landing.pos, 0))) return false;
        }
        return true;
    }

    private static double nearest(Vec3 pos, List<Vec3> enemies) {
        double nearest = Double.MAX_VALUE;
        for (Vec3 enemy : enemies) nearest = Math.min(nearest, pos.distanceTo(enemy));
        return nearest;
    }

    /** Where you stand after the throw, or null when it hits an entity, leaves loaded chunks or lands unsafely. */
    private static Vec3 land(Throw t, float yaw, float pitch) {
        Vec3 velocity = direction(yaw, pitch).scale(1.5).add(t.shooter);
        Vec3 pos = t.spawn;
        for (int tick = 0; tick < MAX_TICKS; tick++) {
            boolean inWater = t.level.getFluidState(BlockPos.containing(pos)).is(FluidTags.WATER);
            velocity = velocity.subtract(0, 0.03, 0).scale(inWater ? 0.8 : 0.99);
            Vec3 next = pos.add(velocity);
            if (next.y < t.level.getMinY()
                || !t.level.getChunkSource().hasChunk(SectionPos.posToSectionCoord(next.x), SectionPos.posToSectionCoord(next.z))) return null;
            for (AABB box : t.obstacles) {
                if (box.clip(pos, next).isPresent()) return null;
            }
            // You arrive where the pearl was at the start of the hitting tick.
            if (clip(t, pos, next).getType() != HitResult.Type.MISS) return pos.distanceTo(t.spawn) < t.minDistance ? null : ground(t, pos);
            pos = next;
        }
        return null;
    }

    /** Your feet after falling from the teleport point, or null on a long drop or hazard. */
    private static Vec3 ground(Throw t, Vec3 feet) {
        AABB box = t.size.makeBoundingBox(feet);
        if (!t.level.noBlockCollision(null, box) || hazard(t, box)) return null;
        for (double drop = 0; drop <= t.maxFall; drop += 0.25) {
            AABB moved = box.move(0, -drop, 0);
            if (hazard(t, moved)) return null;
            AABB below = moved.move(0, -0.25, 0);
            if (!t.level.noBlockCollision(null, below) || t.level.containsAnyLiquid(below)) return hazard(t, below) ? null : feet.subtract(0, drop, 0);
        }
        return null;
    }

    private static boolean hazard(Throw t, AABB box) {
        return t.level.getBlockStatesIfLoaded(box).anyMatch(PearlOut::dangerous);
    }

    private static boolean dangerous(BlockState state) {
        return state.getFluidState().is(FluidTags.LAVA) || state.is(BlockTags.FIRE) || state.is(Blocks.CACTUS)
            || state.is(Blocks.MAGMA_BLOCK) || state.is(Blocks.SWEET_BERRY_BUSH) || state.is(Blocks.COBWEB)
            || state.is(Blocks.POWDER_SNOW) || state.is(Blocks.WITHER_ROSE);
    }
}
