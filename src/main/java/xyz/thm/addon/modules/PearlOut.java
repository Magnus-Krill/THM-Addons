/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.modules;

import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.friends.Friends;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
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
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ForkJoinPool;
import java.util.stream.IntStream;

/** Throws a pearl to the reachable safe spot farthest from nearby enemies, then turns itself off. */
public class PearlOut extends Module {
    private static final int MAX_TICKS = 120;
    /** Vanilla's throw spread is about one degree. */
    private static final float SPREAD = 1.2f, STEP = 0.5f;
    private static final int YAWS = (int) (360 / STEP), PITCHES = (int) (179 / STEP) + 1;
    /** Prefilter ray length; a path blocked this early never reaches min-distance. */
    private static final double FREE_RAY = 3;
    /** Half the cores, so the game keeps the rest; parallel streams inside a task stay in this pool. */
    private static final ForkJoinPool POOL = new ForkJoinPool(Math.max(1, Runtime.getRuntime().availableProcessors() / 2));
    private static final long RETRY_NANOS = 250_000_000L;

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

    private final Setting<Integer> paths = sgGeneral.add(new IntSetting.Builder()
        .name("paths").description("Most open throw angles simulated per search.")
        .defaultValue(30_000).range(1_000, 300_000).sliderRange(5_000, 100_000).build());

    /** Everything a search reads besides the world, captured on the client thread. */
    private record Throw(Level level, Vec3 spawn, Vec3 shooter, EntityDimensions size, List<AABB> obstacles,
                         List<Vec3> enemies, double minDistance, double maxFall, int paths) {}

    private record Landing(float yaw, float pitch, Vec3 pos, double score) {}

    private CompletableFuture<Landing> search;
    private boolean reported;
    private long retryAt;

    public PearlOut() {
        super(THMAddon.PVP, "pearl-out", "Throws a pearl to the safest spot away from enemies.");
    }

    @Override
    public void onActivate() {
        search = null;
        reported = false;
        retryAt = 0;
    }

    @Override
    public void onDeactivate() {
        search = null;
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.level == null) return;
        if (mc.player.getCooldowns().isOnCooldown(Items.ENDER_PEARL.getDefaultInstance())) {
            stop("Pearl is on cooldown.");
            return;
        }
        boolean offhand = mc.player.getOffhandItem().is(Items.ENDER_PEARL);
        int slot = offhand ? -1 : pearlSlot();
        if (!offhand && slot == -1) {
            stop("No ender pearl.");
            return;
        }
        if (search == null) {
            if (retryAt != 0 && System.nanoTime() - retryAt < 0) return;
            Throw snapshot = snapshot();
            if (snapshot.enemies.isEmpty()) {
                stop("No enemy in range.");
                return;
            }
            search = CompletableFuture.supplyAsync(() -> best(snapshot), POOL).exceptionally(e -> null);
            return;
        }
        if (!search.isDone()) return;
        Landing best = search.join();
        search = null;
        // The world or your movement may have changed while searching.
        if (best == null || !holds(snapshot(), best)) {
            if (!reported) info("No safe path yet, still searching.");
            reported = true;
            retryAt = System.nanoTime() + RETRY_NANOS;
            return;
        }
        throwPearl(best.yaw, best.pitch, offhand, slot);
        toggle();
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
        Vec3 own = mc.player.getKnownMovement();
        return new Throw(mc.level, new Vec3(mc.player.getX(), mc.player.getEyeY() - 0.1, mc.player.getZ()),
            new Vec3(own.x, mc.player.onGround() ? 0 : own.y, own.z), mc.player.getDimensions(Pose.STANDING),
            obstacles, enemies, minDistance.get(), maxFall.get(), paths.get());
    }

    private void throwPearl(float yaw, float pitch, boolean offhand, int slot) {
        Runnable send = () -> {
            RotationUtils rotations = RotationUtils.getInstance();
            rotations.setRotationSilent(yaw, pitch);
            try {
                InteractionHand hand = offhand ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
                ((ClientPlayerInteractionManagerTHMAccessor) mc.gameMode)
                    .thm$sendSequencedPacket(mc.level, sequence -> new ServerboundUseItemPacket(hand, sequence, yaw, pitch));
                mc.player.swing(hand);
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
     * Runs off-thread on read-only world access. Only angles whose first blocks are open get simulated;
     * the farthest landing from the nearest enemy wins if its spread neighbours land close by too.
     */
    private static Landing best(Throw t) {
        List<Integer> open = new ArrayList<>(IntStream.range(0, YAWS * PITCHES).parallel()
            .filter(i -> free(t, yaw(i), pitch(i))).boxed().toList());
        if (open.size() > t.paths) {
            Collections.shuffle(open);
            open = open.subList(0, t.paths);
        }
        List<Landing> landings = new ArrayList<>(open.parallelStream().map(i -> {
            float yaw = yaw(i), pitch = pitch(i);
            Vec3 pos = land(t, yaw, pitch);
            return pos == null ? null : new Landing(yaw, pitch, pos, nearest(pos, t.enemies));
        }).filter(Objects::nonNull).toList());
        landings.sort(Comparator.comparingDouble(Landing::score).reversed());
        for (Landing landing : landings) {
            if (steady(t, landing)) return landing;
        }
        return null;
    }

    private static float yaw(int index) { return (index % YAWS) * STEP; }

    private static float pitch(int index) { return -89.5f + (index / YAWS) * STEP; }

    private static Vec3 direction(float yaw, float pitch) {
        float yawRad = yaw * Mth.DEG_TO_RAD, pitchRad = pitch * Mth.DEG_TO_RAD;
        return new Vec3(-Mth.sin(yawRad) * Mth.cos(pitchRad), -Mth.sin(pitchRad), Mth.cos(yawRad) * Mth.cos(pitchRad));
    }

    private static boolean free(Throw t, float yaw, float pitch) {
        return clip(t, t.spawn, t.spawn.add(direction(yaw, pitch).scale(FREE_RAY))).getType() == HitResult.Type.MISS;
    }

    private static HitResult clip(Throw t, Vec3 from, Vec3 to) {
        return t.level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()));
    }

    /** The throw must still land safely and close to the planned spot from where you are now. */
    private static boolean holds(Throw now, Landing landing) {
        Vec3 pos = land(now, landing.yaw, landing.pitch);
        return pos != null && pos.distanceTo(landing.pos) <= 4;
    }

    private static boolean steady(Throw t, Landing landing) {
        float[][] offsets = {{SPREAD, 0}, {-SPREAD, 0}, {0, SPREAD}, {0, -SPREAD}};
        for (float[] offset : offsets) {
            if (!holds(t, new Landing(landing.yaw + offset[0], landing.pitch + offset[1], landing.pos, 0))) return false;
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
