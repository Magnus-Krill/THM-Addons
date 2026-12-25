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
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.player.SwingMode;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import xyz.thm.addon.THMAddon;
import xyz.thm.addon.settings.DescribedOption;

import java.util.Set;

/** Forged glide dives, or small dips above the target, each ending in a mace smash. */
public class MaceRocketTest extends Module {
    public enum Mode implements DescribedOption {
        Dive("Fall from the full height."),
        Dips("Stay above the target and bob down for each hit.");
        private final String description;
        Mode(String description) { this.description = description; }
        @Override public String description() { return description; }
    }

    private enum Phase { RISE, HOVER, DIVE, HIT, RETURN, DIPS }

    private static final double HIT_HEIGHT = 2.5;
    // Faster than this, sinking to the hover height is treated as a dive.
    private static final double SINK_SPEED = 0.2;
    // Per tick. A vanilla rocket reaches about 1.7 down.
    private static final double DIP_SPEED = 1.5;
    private static final int DIP_CYCLE = 12;
    private static final int DIP_START = 5;

    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Mode> mode = sgGeneral.add(new EnumSetting.Builder<Mode>()
        .name("mode")
        .description("How to drop onto the target.")
        .defaultValue(Mode.Dive)
        .build()
    );
    private final Setting<Double> height = sgGeneral.add(new DoubleSetting.Builder()
        .name("height")
        .description("Blocks to dive.")
        .defaultValue(20)
        .range(5, 200)
        .sliderRange(5, 100)
        .visible(() -> mode.get() == Mode.Dive)
        .build()
    );
    private final Setting<Double> speed = sgGeneral.add(new DoubleSetting.Builder()
        .name("dive-speed")
        .description("Blocks per tick.")
        .defaultValue(2.9)
        .range(0.1, 10)
        .sliderRange(0.5, 4)
        .visible(() -> mode.get() == Mode.Dive)
        .build()
    );
    private final Setting<Double> dipHeight = sgGeneral.add(new DoubleSetting.Builder()
        .name("dip-height")
        .description("Blocks to drop per hit.")
        .defaultValue(2.5)
        .range(2, 6)
        .sliderRange(2, 6)
        .visible(() -> mode.get() == Mode.Dips)
        .build()
    );
    private final Setting<Double> riseSpeed = sgGeneral.add(new DoubleSetting.Builder()
        .name("rise-speed")
        .description("Blocks per tick back up.")
        .defaultValue(2.9)
        .range(0.1, 10)
        .sliderRange(0.5, 4)
        .build()
    );
    private final Setting<Integer> hoverTicks = sgGeneral.add(new IntSetting.Builder()
        .name("hover-ticks")
        .description("Ticks to hover before each dive, at least 75 without a rocket.")
        .defaultValue(10)
        .range(1, 200)
        .sliderRange(1, 80)
        .visible(() -> mode.get() == Mode.Dive)
        .build()
    );
    private final Setting<Boolean> rocket = sgGeneral.add(new BoolSetting.Builder()
        .name("rocket")
        .description("Use fireworks from the hotbar: one per dive, or nonstop with Dips.")
        .defaultValue(true)
        .build()
    );
    private final Setting<Set<EntityType<?>>> entities = sgGeneral.add(new EntityTypeListSetting.Builder()
        .name("entities")
        .description("Entities to attack.")
        .onlyAttackable()
        .defaultValue(EntityTypes.PLAYER, EntityTypes.ZOMBIE)
        .build()
    );
    private final Setting<Double> targetRange = sgGeneral.add(new DoubleSetting.Builder()
        .name("target-range")
        .description("Horizontal distance to look for a target below.")
        .defaultValue(8)
        .range(1, 32)
        .build()
    );

    private Phase phase;
    private int ticks;
    private LivingEntity target;
    private double hoverY;
    private double diveStart;

    public MaceRocketTest() {
        super(THMAddon.PVP, "mace-rocket-test", "Repeats mace dives or dips onto a target while gliding.");
    }

    @Override
    public void onActivate() {
        String problem = mc.player == null || mc.level == null ? "Join a server first."
            : !mc.player.isFallFlying() ? "Glide above the target first."
            : !InvUtils.findInHotbar(Items.MACE).found() ? "No mace in the hotbar."
            : rocket.get() && !InvUtils.findInHotbar(Items.FIREWORK_ROCKET).found() ? "No fireworks in the hotbar."
            : (target = findTarget()) == null ? "No selected target below."
            : null;
        if (problem != null) {
            error(problem);
            toggle();
            return;
        }
        rise();
    }

    @Override
    public void onDeactivate() {
        target = null;
    }

    // Post, so the next tick's own movement packet carries the forged position.
    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.player == null || mc.level == null || !mc.player.isAlive() || target == null) {
            toggle();
            return;
        }
        // A dead target must not cut off restarting the glide after the hit.
        if (!target.isAlive() && phase != Phase.HIT && phase != Phase.RETURN) {
            nextTarget();
            return;
        }
        ticks++;
        mc.player.setXRot(90);
        mc.player.setDeltaMovement(Vec3.ZERO);

        switch (phase) {
            case RISE -> {
                step(hoverY, mc.player.getY() > hoverY ? SINK_SPEED : riseSpeed.get());
                if (Math.abs(mc.player.getY() - hoverY) < 0.1 && horizontalDistance(target) < 0.1) next(mode.get() == Mode.Dips ? Phase.DIPS : Phase.HOVER);
                else if (ticks > 1200) stop("Can't reach the hover height, probably set back.");
            }
            case HOVER -> {
                step(hoverY, SINK_SPEED);
                // Without a rocket, wait until the server has simulated enough gravity for the dive.
                int wait = rocket.get() ? hoverTicks.get() : Math.max(75, hoverTicks.get());
                if (rocket.get() && ticks == wait && !useRocket()) return;
                if (ticks == wait + 1) select(InvUtils.findInHotbar(Items.MACE));
                if (ticks == wait + 3) {
                    diveStart = mc.player.getY();
                    next(Phase.DIVE);
                }
            }
            case DIVE -> {
                double bottom = target.getY() + HIT_HEIGHT;
                step(bottom, speed.get());
                if (mc.player.getY() <= bottom + 0.01) next(Phase.HIT);
                else if (ticks > height.get() / speed.get() + 20) stop("Dive interrupted, probably set back.");
            }
            case HIT -> {
                // Vanilla only smashes when not gliding, sending the glide start again stops it.
                if (ticks == 1) sendGlide();
                if (ticks == 2) {
                    info("Hit sent after a %.1f block dive.", diveStart - mc.player.getY());
                    mc.gameMode.attack(mc.player, target);
                    SwingMode.Both.attackSwing(InteractionHand.MAIN_HAND);
                    next(Phase.RETURN);
                }
            }
            case RETURN -> {
                if (ticks == 3) {
                    sendGlide();
                    mc.player.startFallFlying();
                }
                if (ticks > 3) {
                    if (target.isAlive()) rise();
                    else nextTarget();
                }
            }
            case DIPS -> dips();
        }
    }

    // Only the last fall counts, a rise resets the fall distance.
    private void dips() {
        if (!mc.player.isFallFlying()) {
            stop("Not gliding any more.");
            return;
        }
        // A new rocket every second cycle, before the old one ends.
        int rocketTick = ticks % (2 * DIP_CYCLE);
        if (rocket.get() && rocketTick == 1 && !useRocket()) return;
        if (rocketTick == 2) select(InvUtils.findInHotbar(Items.MACE));

        // The server keeps only 1 block of fall distance while it expects a glide slower than 0.5 down, so look down.
        mc.player.setXRot(90);
        hoverY = hoverHeight();
        int dipTicks = Mth.ceil(dipHeight.get() / DIP_SPEED);
        int dipTick = ticks % DIP_CYCLE - DIP_START;
        double dip = 0;
        if (dipTick >= 0 && dipTick < dipTicks) dip = dipHeight.get() * (dipTick + 1) / dipTicks;
        else if (dipTick == dipTicks) {
            // The packet of the lowest point was just sent: stop gliding, hit and glide on within the same tick.
            sendGlide();
            mc.gameMode.attack(mc.player, target);
            SwingMode.Both.attackSwing(InteractionHand.MAIN_HAND);
            sendGlide();
        }
        step(hoverY - dip, DIP_SPEED);
    }

    private void step(double y, double max) {
        double dx = target.getX() - mc.player.getX();
        double dz = target.getZ() - mc.player.getZ();
        double scale = Math.min(1, 0.4 / Math.max(1.0E-6, Math.hypot(dx, dz)));
        double dy = Mth.clamp(y - mc.player.getY(), -max, max);
        mc.player.setPos(mc.player.getX() + dx * scale, mc.player.getY() + dy, mc.player.getZ() + dz * scale);
    }

    private LivingEntity findTarget() {
        LivingEntity best = null;
        double bestDistance = targetRange.get();
        for (Entity entity : mc.level.entitiesForRendering()) {
            double distance = horizontalDistance(entity);
            if (entity instanceof LivingEntity living && living != mc.player && living.isAlive() && entities.get().contains(living.getType())
                && living.getY() < mc.player.getY() && distance < bestDistance) {
                best = living;
                bestDistance = distance;
            }
        }
        return best;
    }

    private double horizontalDistance(Entity entity) {
        return Math.hypot(entity.getX() - mc.player.getX(), entity.getZ() - mc.player.getZ());
    }

    private boolean select(FindItemResult item) {
        return item.found() && InvUtils.swap(item.slot(), false);
    }

    private boolean useRocket() {
        if (!select(InvUtils.findInHotbar(Items.FIREWORK_ROCKET))) {
            stop("No fireworks left.");
            return false;
        }
        mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
        return true;
    }

    private void sendGlide() {
        mc.player.connection.send(new ServerboundPlayerCommandPacket(mc.player, ServerboundPlayerCommandPacket.Action.START_FALL_FLYING));
    }

    private double hoverHeight() {
        return target.getY() + HIT_HEIGHT + (mode.get() == Mode.Dips ? dipHeight.get() : height.get());
    }

    private void rise() {
        hoverY = hoverHeight();
        next(Phase.RISE);
    }

    private void nextTarget() {
        target = findTarget();
        if (target == null) stop("No selected target below.");
        else rise();
    }

    private void next(Phase to) {
        phase = to;
        ticks = 0;
    }

    private void stop(String reason) {
        warning(reason);
        toggle();
    }
}
