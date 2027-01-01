/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.modules;

import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.friends.Friends;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.movement.NoFall;
import meteordevelopment.meteorclient.systems.modules.movement.elytrafly.ElytraFly;
import meteordevelopment.meteorclient.utils.Utils;
import meteordevelopment.meteorclient.utils.entity.EntityUtils;
import meteordevelopment.meteorclient.utils.player.SwingMode;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ServerboundAttackPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.Fireworks;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import xyz.thm.addon.THMAddon;
import xyz.thm.addon.mixin.accessor.ClientPlayerInteractionManagerTHMAccessor;
import xyz.thm.addon.settings.DescribedOption;
import xyz.thm.addon.utils.InventoryManager;
import xyz.thm.addon.utils.MotionExtrapolation;
import xyz.thm.addon.utils.PingTracker;
import xyz.thm.addon.utils.SwapManager;
import xyz.thm.addon.utils.THMUtils;

import java.util.Set;
import java.util.function.Predicate;

/** Climbs with fireworks, dives onto a target and smashes it, then climbs again. */
public class AutoMace extends Module {
    public enum Targeting implements DescribedOption {
        Switch("Pick the best target before every climb."),
        Single("Stay on one target until it dies or leaves.");
        private final String description;
        Targeting(String description) { this.description = description; }
        @Override public String description() { return description; }
    }

    private enum Phase { IDLE, CLIMB, DIVE }

    /** {@code hitTick} is -1 when the path never gets in reach. */
    record Aim(float yaw, float pitch, int hitTick, double miss) {
        boolean betterThan(Aim other) {
            if (other == null) return true;
            if ((hitTick >= 0) != (other.hitTick >= 0)) return hitTick >= 0;
            return hitTick >= 0 ? hitTick < other.hitTick : miss < other.miss;
        }
    }

    private static final int HORIZON = 80, CLIMB_TIMEOUT = 100, RETRY_TICKS = 10, BLOCKED_TICKS = 40, MAX_MISSES = 5, ROCKET_DELAY = 10;
    private static final int MAX_LEAD = 15;
    /** Vanilla needs more than 1.5 blocks of fall for a smash. */
    private static final double MIN_FALL = 1.5;
    private static final double MIN_DROP = 8;
    private static final float[] DIVE_YAWS = {0, 10, -10, 25, -25, 60, -60, 180};
    private static final float[] CLIMB_YAWS = {0, 45, -45, 90, -90, 135, -135, 180};

    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgHit = settings.createGroup("Hit");

    private final Setting<Targeting> targeting = sgGeneral.add(new EnumSetting.Builder<Targeting>()
        .name("targeting").description("When to change targets.")
        .defaultValue(Targeting.Switch).build());

    private final Setting<Set<EntityType<?>>> entities = sgGeneral.add(new EntityTypeListSetting.Builder()
        .name("entities").description("Entities to attack.")
        .onlyAttackable().defaultValue(EntityTypes.PLAYER).build());

    private final Setting<Integer> targetRange = sgGeneral.add(new IntSetting.Builder()
        .name("target-range").description("How far away a target can be.")
        .defaultValue(50).range(10, 100).sliderRange(10, 80).build());

    private final Setting<Integer> dropHeight = sgGeneral.add(new IntSetting.Builder()
        .name("drop-height").description("Blocks to climb above the target.")
        .defaultValue(30).range(10, 100).sliderRange(10, 80).build());

    private final Setting<Integer> climbAngle = sgGeneral.add(new IntSetting.Builder()
        .name("climb-angle").description("How steeply to climb.")
        .defaultValue(70).range(45, 90).sliderRange(45, 90).build());

    private final Setting<Boolean> autoJump = sgGeneral.add(new BoolSetting.Builder()
        .name("auto-jump").description("Take off from the ground.")
        .defaultValue(true).build());

    private final Setting<Double> reach = sgHit.add(new DoubleSetting.Builder()
        .name("reach").description("Attack distance.")
        .defaultValue(3).range(1, 6).sliderRange(1, 6).build());

    private final Setting<Boolean> chestplate = sgHit.add(new BoolSetting.Builder()
        .name("chestplate").description("Wear a chestplate for the hit. A miss can mean fall damage.")
        .defaultValue(false).build());

    private final Setting<Integer> chestAdvance = sgHit.add(new IntSetting.Builder()
        .name("chest-advance").description("Ticks before the hit to put the chestplate on.")
        .defaultValue(2).range(2, 10).sliderRange(2, 10).visible(chestplate::get).build());

    private final Setting<Boolean> debug = sgHit.add(new BoolSetting.Builder()
        .name("debug").description("Reports the fall distance of each hit in chat.")
        .defaultValue(false).build());

    private Phase phase = Phase.IDLE;
    private LivingEntity target;
    private int lastTargetId;
    private int tick, phaseTicks, retryAt, boostEnd, lastRocket, misses, platedTicks;
    private float climbYaw, climbPitch;

    public AutoMace() {
        super(THMAddon.PVP, "auto-mace", "Climbs with fireworks and dives onto targets for mace smashes.");
    }

    @Override
    public void onActivate() {
        reset();
        lastTargetId = -1;
        if (Modules.get().isActive(NoFall.class)) warning("NoFall can reset your fall distance and cancel the smash.");
        if (Modules.get().isActive(ElytraFly.class)) warning("ElytraFly changes the glide, so dives can miss.");
    }

    @Override
    public void onDeactivate() {
        if (mc.player != null && platedTicks >= 0 && !mc.player.onGround()) equipElytra();
        reset();
    }

    private void reset() {
        phase = Phase.IDLE;
        target = null;
        tick = phaseTicks = retryAt = boostEnd = misses = 0;
        lastRocket = -ROCKET_DELAY;
        platedTicks = -1;
        if (mc.player != null) SwapManager.get().release(this);
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.level == null || !mc.player.isAlive() || mc.player.isSpectator()) {
            if (phase != Phase.IDLE) reset();
            return;
        }
        tick++;
        phaseTicks++;
        if (platedTicks >= 0) platedTicks++;
        if (phase != Phase.IDLE && !valid(target, targetRange.get() * 1.25)) idle(0);

        switch (phase) {
            case IDLE -> {
                // Left falling after a chestplate hit.
                if (!mc.player.onGround() && !mc.player.isFallFlying() && mc.player.fallDistance > MIN_FALL) takeOff();
                if (tick < retryAt || mc.player.isUsingItem()) return;
                if (targeting.get() == Targeting.Switch || !valid(target, targetRange.get())) target = findTarget();
                if (target == null) return;
                String missing = bestMace() < 0 ? "No mace in the hotbar."
                    : !wearsElytra() && elytraSlot() < 0 ? "No elytra."
                    : rocketSlot() < 0 ? "No fireworks without explosions." : null;
                if (missing != null) {
                    error(missing);
                    toggle();
                    return;
                }
                start(Phase.CLIMB);
                climb();
            }
            case CLIMB -> climb();
            case DIVE -> dive();
        }
    }

    // Post, so the server already has this tick's position.
    @EventHandler
    private void onTickPost(TickEvent.Post event) {
        if (phase != Phase.DIVE || mc.player == null || mc.level == null || target == null || !target.isAlive()) return;
        boolean gliding = mc.player.isFallFlying() && platedTicks < 0;
        // The server stops the glide in its own tick after the chestplate is on.
        if (!gliding && platedTicks < 2 || mc.player.fallDistance <= MIN_FALL) return;
        if (MotionExtrapolation.serverBox(target).distanceToSqr(mc.player.getEyePosition()) > Mth.square(reach.get())
            || !mc.player.hasLineOfSight(target)) return;
        int mace = bestMace();
        if (mace < 0) return;

        double fall = mc.player.fallDistance;
        boolean sent = SwapManager.get().withSlot(this, mace, SwapManager.WEAPON, true, () -> {
            // Vanilla only smashes when not gliding; a second glide start stops the glide, a third resumes it.
            if (gliding) sendGlide();
            mc.getConnection().send(new ServerboundAttackPacket(target.getId()));
            SwingMode.Both.attackSwing(InteractionHand.MAIN_HAND);
            if (gliding) sendGlide();
        });
        if (!sent) return;
        if (debug.get()) info("Hit sent after a %.1f block fall.", fall);
        // The server stops the fall on a smash and reports it a round trip later.
        mc.player.setDeltaMovement(mc.player.getDeltaMovement().x, 0.01, mc.player.getDeltaMovement().z);
        mc.player.resetFallDistance();
        lastTargetId = target.getId();
        idle(0);
    }

    private void climb() {
        double height = mc.player.position().y - target.getY();
        if (phaseTicks > CLIMB_TIMEOUT) {
            idle(RETRY_TICKS);
            return;
        }
        if (!mc.player.isFallFlying() || platedTicks >= 0) {
            takeOff();
            return;
        }
        if (phaseTicks % 5 == 1 || climbPitch == 0) planClimb(mc.player.position(), height);
        double room = clearDistance(mc.player.position(), climbYaw, climbPitch, 8);
        if (height >= dropHeight.get() || height >= MIN_DROP && room < 4) {
            start(Phase.DIVE);
            dive();
            return;
        }
        if (room < 2) {
            idle(RETRY_TICKS);
            return;
        }
        look(climbYaw, climbPitch);
        if (tick >= boostEnd) useRocket();
    }

    private void dive() {
        if (mc.player.onGround() || platedTicks > chestAdvance.get() + 5) {
            start(Phase.CLIMB);
            climb();
            return;
        }
        AABB box = MotionExtrapolation.serverBox(target);
        Vec3 moving = targetVelocity();
        Aim aim = aim(mc.player.position(), mc.player.getDeltaMovement(), mc.player.getGravity(), boostEnd - tick, mc.player.getEyeHeight(), box, moving, reach.get(), this::isFree);
        if (platedTicks < 0) {
            look(aim.yaw, aim.pitch);
            misses = aim.hitTick >= 0 ? 0 : misses + 1;
            if (misses > MAX_MISSES) {
                lastTargetId = target.getId();
                // High up the target is probably covered, so wait instead of burning fireworks.
                if (mc.player.getY() - target.getY() < MIN_DROP) start(Phase.CLIMB);
                else idle(BLOCKED_TICKS);
                return;
            }
            // Without a boost the climb would carry on for another second.
            if (phaseTicks <= 2 && boostEnd - tick < 8) useRocket();
            if (!isActive()) return;
            if (chestplate.get() && aim.hitTick >= 0 && aim.hitTick <= chestAdvance.get() + 1) {
                int slot = chestplateSlot();
                if (slot >= 0 && swapChest(slot)) platedTicks = 0;
            }
        }
        // The mace's own damage counts only after a server tick with it held.
        if (platedTicks >= 0 || aim.hitTick >= 0 && aim.hitTick <= 4) {
            int mace = bestMace();
            if (mace >= 0) SwapManager.get().hold(this, mace, SwapManager.WEAPON, false);
        }
    }

    private void start(Phase next) {
        phase = next;
        phaseTicks = misses = 0;
        climbPitch = 0;
        SwapManager.get().release(this);
    }

    private void idle(int delay) {
        start(Phase.IDLE);
        retryAt = tick + delay;
        // Never keep gliding nose down without a target.
        if (mc.player.isFallFlying()) mc.player.setXRot(0);
    }

    private void takeOff() {
        if (!wearsElytra()) {
            if (!equipElytra()) return;
        }
        platedTicks = -1;
        if (mc.player.onGround()) {
            if (autoJump.get()) mc.player.jumpFromGround();
        } else if (mc.player.getDeltaMovement().y < 0 && mc.player.tryToStartFallFlying()) sendGlide();
    }

    private void planClimb(Vec3 from, double height) {
        Vec3 offset = target.position().subtract(from);
        float toTarget = yaw(offset);
        double wanted = Math.max(MIN_DROP, dropHeight.get() - height);
        double best = Double.NEGATIVE_INFINITY;
        for (float pitch : new float[]{-climbAngle.get(), -89}) {
            double sin = Math.sin(Math.toRadians(-pitch)), cos = Math.cos(Math.toRadians(-pitch));
            for (float turn : CLIMB_YAWS) {
                float yaw = toTarget + turn;
                double clear = clearDistance(from, yaw, pitch, wanted / sin);
                Vec3 end = Vec3.directionFromRotation(0, yaw).scale(clear * cos);
                double score = clear * sin * 2 - Math.hypot(offset.x - end.x, offset.z - end.z) * 0.5;
                if (score <= best) continue;
                best = score;
                climbYaw = yaw;
                climbPitch = pitch;
            }
        }
    }

    /** Free blocks along a straight line, at most {@code max}. */
    private double clearDistance(Vec3 from, float yaw, float pitch, double max) {
        Vec3 step = Vec3.directionFromRotation(pitch, yaw);
        double distance = 0;
        while (distance < max && isFree(mc.player.getBoundingBox().move(from.subtract(mc.player.position())).expandTowards(step))) {
            from = from.add(step);
            distance++;
        }
        return distance;
    }

    private boolean isFree(AABB box) {
        return mc.level.noBlockCollision(mc.player, box) && !mc.level.containsAnyLiquid(box);
    }

    /** Simulates fixed look angles and returns the one that gets in reach first, or else closest. */
    static Aim aim(Vec3 from, Vec3 velocity, double gravity, int boostTicks, double eyeHeight, AABB target, Vec3 targetVelocity,
                   double reach, Predicate<AABB> free) {
        float toTarget = yaw(target.getCenter().subtract(from));
        Aim best = null;
        for (float pitch = 90; pitch >= 20; pitch -= 5) {
            for (float turn : DIVE_YAWS) {
                // Straight down looks the same from every side.
                if (pitch == 90 && turn != 0) continue;
                float yaw = Mth.wrapDegrees(toTarget + turn);
                Aim aim = simulate(from, velocity, gravity, boostTicks, eyeHeight, target, targetVelocity, reach, yaw, pitch, box -> true);
                // Collision checks are slow, so only a new favourite gets them.
                if (aim.betterThan(best)) aim = simulate(from, velocity, gravity, boostTicks, eyeHeight, target, targetVelocity, reach, yaw, pitch, free);
                if (aim.betterThan(best)) best = aim;
            }
        }
        return best;
    }

    private static Aim simulate(Vec3 pos, Vec3 velocity, double gravity, int boostTicks, double eyeHeight, AABB target, Vec3 targetVelocity,
                                double reach, float yaw, float pitch, Predicate<AABB> free) {
        Vec3 look = Vec3.directionFromRotation(pitch, yaw);
        double miss = Double.MAX_VALUE;
        for (int tick = 1; tick <= HORIZON; tick++) {
            velocity = glide(velocity, look, pitch, gravity);
            // Gliding players are 0.6 blocks high.
            if (!free.test(new AABB(pos.x - 0.3, pos.y, pos.z - 0.3, pos.x + 0.3, pos.y + 0.6, pos.z + 0.3).expandTowards(velocity))) break;
            pos = pos.add(velocity);
            AABB box = target.move(targetVelocity.scale(Math.min(tick, MAX_LEAD)));
            double distance = Math.sqrt(box.distanceToSqr(pos.add(0, eyeHeight, 0)));
            miss = Math.min(miss, distance);
            // Above 0.5 down the server keeps the fall distance.
            if (distance <= reach - 0.25 && velocity.y < -0.5) return new Aim(yaw, pitch, tick, miss);
            if (pos.y < box.minY - reach) break;
            if (tick <= boostTicks) velocity = velocity.add(look.scale(0.1)).add(look.scale(1.5).subtract(velocity).scale(0.5));
        }
        return new Aim(yaw, pitch, -1, miss);
    }

    /** One tick of vanilla elytra movement. */
    static Vec3 glide(Vec3 velocity, Vec3 look, float pitch, double gravity) {
        double angle = Math.toRadians(pitch), flat = look.horizontalDistance(), speed = velocity.horizontalDistance();
        double lift = Mth.square(Math.cos(angle));
        velocity = velocity.add(0, gravity * (-1 + lift * 0.75), 0);
        if (flat > 1e-6) {
            Vec3 ahead = new Vec3(look.x / flat, 0, look.z / flat);
            if (velocity.y < 0) velocity = velocity.add(ahead.add(0, 1, 0).scale(velocity.y * -0.1 * lift));
            if (angle < 0) velocity = velocity.add(ahead.scale(-1).add(0, 3.2, 0).scale(speed * -Math.sin(angle) * 0.04));
            velocity = velocity.add((ahead.x * speed - velocity.x) * 0.1, 0, (ahead.z * speed - velocity.z) * 0.1);
        }
        return velocity.multiply(0.99, 0.98, 0.99);
    }

    /** Damage of a smash after armor, without Protection. */
    static double smashDamage(double fall, int density, int breach, double armor, double toughness) {
        double damage = 6 + (fall <= 3 ? 4 * fall : fall <= 8 ? 12 + 2 * (fall - 3) : 22 + fall - 8) + 0.5 * density * fall;
        double blocked = Mth.clamp(armor - damage / (2 + toughness / 4), armor * 0.2, 20) / 25;
        return damage * (1 - Math.max(0, blocked - 0.15 * breach));
    }

    /** Hotbar mace that hurts the target most from the current height, or -1. */
    private int bestMace() {
        double fall = target == null ? dropHeight.get() : Math.max(mc.player.fallDistance, mc.player.getY() - target.getY());
        double armor = target == null ? 0 : target.getArmorValue();
        double toughness = target == null ? 0 : target.getAttributeValue(Attributes.ARMOR_TOUGHNESS);
        int best = -1;
        double bestDamage = 0;
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = mc.player.getInventory().getItem(slot);
            if (!stack.is(Items.MACE)) continue;
            double damage = smashDamage(Math.max(2, fall), Utils.getEnchantmentLevel(stack, Enchantments.DENSITY),
                Utils.getEnchantmentLevel(stack, Enchantments.BREACH), armor, toughness);
            if (damage <= bestDamage) continue;
            best = slot;
            bestDamage = damage;
        }
        return best;
    }

    /** Exploding rockets hurt the player riding them. */
    private int rocketSlot() {
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = mc.player.getInventory().getItem(slot);
            if (!stack.is(Items.FIREWORK_ROCKET)) continue;
            Fireworks fireworks = stack.get(DataComponents.FIREWORKS);
            if (fireworks == null || fireworks.explosions().isEmpty()) return slot;
        }
        return -1;
    }

    private void useRocket() {
        if (tick - lastRocket < ROCKET_DELAY || mc.player.isUsingItem()) return;
        int slot = rocketSlot();
        if (slot < 0) {
            error("No fireworks left.");
            toggle();
            return;
        }
        Fireworks fireworks = mc.player.getInventory().getItem(slot).get(DataComponents.FIREWORKS);
        int flight = fireworks == null ? 1 : fireworks.flightDuration();
        float yaw = mc.player.getYRot(), pitch = mc.player.getXRot();
        boolean[] sent = {false};
        InventoryManager.withItem(this, slot, true, SwapManager.WEAPON, () -> {
            ((ClientPlayerInteractionManagerTHMAccessor) mc.gameMode).thm$sendSequencedPacket(mc.level,
                sequence -> new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, sequence, yaw, pitch));
            sent[0] = true;
        });
        if (!sent[0]) return;
        lastRocket = tick;
        // Shortest vanilla lifetime, counted from when the server answers.
        boostEnd = tick + Mth.ceil(PingTracker.rtt() / 50.0) + 10 * (flight + 1);
    }

    private LivingEntity findTarget() {
        LivingEntity best = null;
        double bestCost = Double.MAX_VALUE;
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof LivingEntity living) || !valid(living, targetRange.get()) || !mc.player.hasLineOfSight(living)) continue;
            double cost = cost(living);
            if (cost >= bestCost) continue;
            best = living;
            bestCost = cost;
        }
        return best;
    }

    /** Lower is better: near, weak, slow and under open sky. */
    private double cost(LivingEntity entity) {
        double cost = entity.distanceTo(mc.player) + (entity.getHealth() + entity.getAbsorptionAmount()) * 0.5
            + Math.hypot(entity.getX() - entity.xo, entity.getZ() - entity.zo) * 20;
        if (entity.isFallFlying()) cost += 40;
        Vec3 head = entity.position().add(0, entity.getBbHeight(), 0);
        if (mc.level.clip(new ClipContext(head, head.add(0, 12, 0), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player))
            .getType() != HitResult.Type.MISS) cost += 30;
        // Someone just hit is still invulnerable for half a second.
        if (entity.getId() == lastTargetId) cost += 10;
        return cost;
    }

    private boolean valid(LivingEntity entity, double range) {
        if (entity == null || entity == mc.player || !entity.isAlive() || entity.isRemoved() || entity.level() != mc.level
            || !entities.get().contains(entity.getType()) || entity.isUnderWater() || entity.distanceTo(mc.player) > range) return false;
        return !(entity instanceof Player player) || Friends.get().shouldAttack(player) && EntityUtils.getGameMode(player) != GameType.CREATIVE
            && EntityUtils.getGameMode(player) != GameType.SPECTATOR;
    }

    private Vec3 targetVelocity() {
        Vec3 velocity = ((MotionExtrapolation.Tracked) target).thm$serverVelocity();
        boolean stopped = target.tickCount - ((MotionExtrapolation.Tracked) target).thm$velocityTick() > 4;
        if (velocity == null) velocity = new Vec3(target.getX() - target.xo, 0, target.getZ() - target.zo);
        else if (stopped) velocity = Vec3.ZERO;
        return new Vec3(velocity.x, 0, velocity.z);
    }

    private static float yaw(Vec3 offset) {
        return (float) Math.toDegrees(Math.atan2(offset.z, offset.x)) - 90;
    }

    private void look(float yaw, float pitch) {
        // The short way round, so the camera does not spin.
        mc.player.setYRot(mc.player.getYRot() + Mth.wrapDegrees(yaw - mc.player.getYRot()));
        mc.player.setXRot(pitch);
    }

    private void sendGlide() {
        mc.getConnection().send(new ServerboundPlayerCommandPacket(mc.player, ServerboundPlayerCommandPacket.Action.START_FALL_FLYING));
    }

    private boolean wearsElytra() {
        return LivingEntity.canGlideUsing(mc.player.getItemBySlot(EquipmentSlot.CHEST), EquipmentSlot.CHEST);
    }

    private int elytraSlot() {
        for (int slot = 0; slot < 36; slot++) {
            if (LivingEntity.canGlideUsing(mc.player.getInventory().getItem(slot), EquipmentSlot.CHEST)) return slot;
        }
        return -1;
    }

    private int chestplateSlot() {
        for (int slot = 0; slot < 36; slot++) if (mc.player.getInventory().getItem(slot).is(ItemTags.CHEST_ARMOR)) return slot;
        return -1;
    }

    private boolean equipElytra() {
        int slot = elytraSlot();
        return slot >= 0 && swapChest(slot);
    }

    private boolean swapChest(int slot) {
        THMUtils.fakeInventoryOpen(true);
        try {
            return InventoryManager.swapChest(slot);
        } finally {
            THMUtils.fakeInventoryOpen(false);
        }
    }

    @Override
    public String getInfoString() {
        return target == null ? null : EntityUtils.getName(target);
    }
}
