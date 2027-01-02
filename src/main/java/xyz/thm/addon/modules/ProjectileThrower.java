/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.modules;

import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.EntityTypeListSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.ItemListSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.friends.Friends;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.Rotations;
import meteordevelopment.meteorclient.utils.player.SwingMode;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.EggItem;
import net.minecraft.world.item.EnderpearlItem;
import net.minecraft.world.item.ExperienceBottleItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SnowballItem;
import net.minecraft.world.item.ThrowablePotionItem;
import net.minecraft.world.item.WindChargeItem;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import xyz.thm.addon.THMAddon;
import xyz.thm.addon.utils.InventoryManager;
import xyz.thm.addon.utils.MotionExtrapolation;
import xyz.thm.addon.utils.PingTracker;
import xyz.thm.addon.utils.SwapManager;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/** Throws the listed projectiles at the target nearest to the crosshair. */
public class ProjectileThrower extends Module {
    private static final int MAX_TICKS = 100;
    private static final int OFFHAND = -1, NONE = -2;

    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<List<Item>> projectiles = sgGeneral.add(new ItemListSetting.Builder()
        .name("projectiles").description("Items to throw, first selected first.")
        .filter(item -> Ballistics.of(item) != null)
        .defaultValue(Items.SNOWBALL, Items.EGG, Items.BLUE_EGG, Items.BROWN_EGG).build());

    private final Setting<Integer> delay = sgGeneral.add(new IntSetting.Builder()
        .name("delay").description("Ticks to wait between throws; 0 throws every tick.")
        .defaultValue(0).range(0, 200).sliderRange(0, 20).build());

    private final Setting<Set<EntityType<?>>> entities = sgGeneral.add(new EntityTypeListSetting.Builder()
        .name("entities").description("Entities to throw at.")
        .onlyAttackable().defaultValue(EntityTypes.PLAYER).build());

    private final Setting<Double> range = sgGeneral.add(new DoubleSetting.Builder()
        .name("range").description("Maximum target distance.")
        .defaultValue(32).range(1, 128).sliderRange(4, 64).build());

    private final Setting<Boolean> ignoreFriends = sgGeneral.add(new BoolSetting.Builder()
        .name("ignore-friends").description("Never throws at friends.")
        .defaultValue(true).build());

    /** Vanilla flight values; {@code offset} is the pitch added to the vertical part of the throw. */
    record Ballistics(double power, double gravity, double drag, double offset, double eyeOffset) {
        static Ballistics of(Item item) {
            return switch (item) {
                case SnowballItem _, EggItem _, EnderpearlItem _ -> new Ballistics(1.5, 0.03, 0.99, 0, -0.1);
                case ThrowablePotionItem _ -> new Ballistics(0.5, 0.05, 0.99, -20, -0.1);
                case ExperienceBottleItem _ -> new Ballistics(0.7, 0.07, 0.99, -20, -0.1);
                case WindChargeItem _ -> new Ballistics(1.5, 0, 1, 0, 0);
                default -> null;
            };
        }

        /** Distance covered after {@code ticks} per unit of start speed. */
        private double reach(double ticks) {
            return drag == 1 ? ticks : drag * (1 - Math.pow(drag, ticks)) / (1 - drag);
        }

        private double drop(double ticks) {
            return drag == 1 ? 0 : gravity * drag / (1 - drag) * (ticks - reach(ticks));
        }

        /** Position relative to the spawn point. */
        Vec3 position(Vec3 velocity, double ticks) {
            return velocity.scale(reach(ticks)).subtract(0, drop(ticks), 0);
        }

        /** Start velocity that is at {@code target} after {@code ticks}. */
        private Vec3 velocity(Vec3 target, double ticks) {
            return target.add(0, drop(ticks), 0).scale(1 / reach(ticks));
        }
    }

    record Aim(float yaw, float pitch, Vec3 velocity, double ticks) {}

    private int timer;
    private Entity target;

    public ProjectileThrower() {
        super(THMAddon.PVP, "projectile-thrower", "Throws projectiles at the target nearest to your crosshair.");
    }

    @Override
    public void onActivate() {
        timer = 0;
        target = null;
    }

    @Override
    public String getInfoString() {
        return target == null ? null : target.getPlainTextName();
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        target = null;
        if (mc.player == null || mc.level == null || !mc.player.isAlive() || mc.player.isSpectator()) return;
        if (timer > 0) timer--;
        int slot = findSlot();
        if (slot == NONE) return;
        Ballistics ballistics = Ballistics.of(stack(slot).getItem());

        for (Entity entity : targets()) {
            Aim aim = aim(entity, ballistics);
            if (aim == null) continue;
            target = entity;
            if (timer > 0 || !PvpSync.allowsRotation(aim.yaw)) return;
            // The callback runs once the rotation was sent, at the start of the next tick.
            Rotations.rotate(aim.yaw, aim.pitch, 50, () -> throwAt(entity));
            timer = delay.get() + 1;
            return;
        }
    }

    private void throwAt(Entity entity) {
        if (!isActive() || mc.player == null || mc.level == null || !entity.isAlive() || entity.level() != mc.level) return;
        int slot = findSlot();
        if (slot == NONE) return;
        Aim aim = aim(entity, Ballistics.of(stack(slot).getItem()));
        if (aim == null) return;

        Runnable use = () -> {
            InteractionHand hand = slot == OFFHAND ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
            float yaw = mc.player.getYRot(), pitch = mc.player.getXRot();
            // The use packet carries its own rotation, so it gets the angle for where both of you are now.
            mc.player.setYRot(aim.yaw);
            mc.player.setXRot(aim.pitch);
            try {
                if (mc.gameMode.useItem(mc.player, hand).consumesAction()) SwingMode.Both.interactSwing(hand);
            } finally {
                mc.player.setYRot(yaw);
                mc.player.setXRot(pitch);
            }
        };
        if (slot != OFFHAND) InventoryManager.withItem(this, slot, false, SwapManager.WEAPON, use);
        else if (!mc.player.isUsingItem()) use.run();
    }

    /** Valid targets, nearest to the crosshair first. */
    private List<Entity> targets() {
        Vec3 eye = mc.player.getEyePosition(), look = mc.player.getLookAngle();
        List<Entity> targets = new ArrayList<>();
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (entity == mc.player || !entity.isAlive() || entity.isSpectator() || !entities.get().contains(entity.getType())
                || mc.player.isPassengerOfSameVehicle(entity) || entity.distanceTo(mc.player) > range.get()
                || ignoreFriends.get() && entity instanceof Player player && Friends.get().isFriend(player)) continue;
            targets.add(entity);
        }
        targets.sort(Comparator.comparingDouble(entity ->
            -entity.getBoundingBox().getCenter().subtract(eye).normalize().dot(look)));
        return targets;
    }

    /** First listed item that is carried and off cooldown, hotbar before inventory. */
    private int findSlot() {
        for (Item item : projectiles.get()) {
            if (Ballistics.of(item) == null) continue;
            for (int slot = OFFHAND; slot < 36; slot++) {
                ItemStack stack = stack(slot);
                if (stack.is(item) && !mc.player.getCooldowns().isOnCooldown(stack)) return slot;
            }
        }
        return NONE;
    }

    private ItemStack stack(int slot) {
        return slot == OFFHAND ? mc.player.getOffhandItem() : mc.player.getInventory().getItem(slot);
    }

    /** Aim at where the target will be on impact, or null when it is out of reach or behind blocks. */
    private Aim aim(Entity entity, Ballistics ballistics) {
        Vec3 spawn = mc.player.getEyePosition().add(0, ballistics.eyeOffset, 0);
        // The server adds your last tick's movement to the throw, without the vertical part on ground.
        Vec3 own = mc.player.position().subtract(mc.player.xo, mc.player.yo, mc.player.zo);
        if (mc.player.onGround()) own = new Vec3(own.x, 0, own.z);

        int latency = Math.round(PingTracker.rtt() / 50f);
        Aim aim = null;
        // The flight time depends on where the target ends up, so a few rounds settle both.
        for (int i = 0; i < 4; i++) {
            int lead = latency + (aim == null ? 0 : (int) Math.round(aim.ticks));
            aim = solve(MotionExtrapolation.predict(entity, lead).getCenter().subtract(spawn), own, ballistics);
            if (aim == null) return null;
        }
        return clear(spawn, aim, ballistics) ? aim : null;
    }

    // ponytail: assumes flight through air; water slows throws more.
    private boolean clear(Vec3 spawn, Aim aim, Ballistics ballistics) {
        Vec3 from = spawn;
        for (int tick = 1; tick < aim.ticks + 1; tick++) {
            Vec3 to = spawn.add(ballistics.position(aim.velocity, Math.min(tick, aim.ticks)));
            if (mc.level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE,
                CollisionContext.empty())).getType() != HitResult.Type.MISS) return false;
            from = to;
        }
        return true;
    }

    /** Flattest throw that reaches {@code target}, relative to the spawn point, or null when it is out of reach. */
    static Aim solve(Vec3 target, Vec3 own, Ballistics ballistics) {
        for (int tick = 1; tick <= MAX_TICKS; tick++) {
            if (speed(target, own, ballistics, tick) > ballistics.power) continue;
            // The needed speed falls with flight time, so the exact time lies within this tick.
            double low = tick - 1, high = tick;
            for (int i = 0; i < 20; i++) {
                double middle = (low + high) / 2;
                if (speed(target, own, ballistics, middle) > ballistics.power) low = middle;
                else high = middle;
            }
            Vec3 velocity = ballistics.velocity(target, high);
            Vec3 thrown = velocity.subtract(own);
            double slope = thrown.y / Math.max(1e-9, thrown.horizontalDistance());
            double offset = Math.toRadians(ballistics.offset);
            float yaw = (float) Mth.wrapDegrees(Math.toDegrees(Math.atan2(-thrown.x, thrown.z)));
            float pitch = (float) -Math.toDegrees(Math.atan((slope + Math.sin(offset)) / Math.cos(offset)));
            return new Aim(yaw, pitch, velocity, high);
        }
        return null;
    }

    private static double speed(Vec3 target, Vec3 own, Ballistics ballistics, double ticks) {
        return ballistics.velocity(target, ticks).subtract(own).length();
    }
}
