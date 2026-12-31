/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.modules;

import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.systems.friends.Friends;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.Rotations;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.component.KineticWeapon;
import net.minecraft.world.phys.Vec3;
import xyz.thm.addon.THMAddon;
import xyz.thm.addon.mixin.accessor.ClientPlayerInteractionManagerTHMAccessor;
import xyz.thm.addon.utils.InventoryManager;
import xyz.thm.addon.utils.MotionExtrapolation;
import xyz.thm.addon.utils.PingTracker;
import xyz.thm.addon.utils.SwapManager;

/** Charged spears deal damage by relative speed, so a braced spear hurts the charger even while standing still. */
public class SpearCounter extends Module {
    /** Vanilla spears need 4.6 blocks per second of relative speed to deal damage. */
    private static final double MIN_CLOSING = 4.6 / 20;
    private static final double REACH = 4.5, MIN_REACH = 2;
    /** Cosine of the widest angle between the enemy's path and the line to us. */
    private static final double MAX_ANGLE = 0.8;
    /** Ticks to stay braced after the threat was last seen. */
    private static final int LINGER = 6;

    private final Setting<Integer> earlyTicks = settings.getDefaultGroup().add(new IntSetting.Builder()
        .name("early-ticks").description("Extra ticks to raise the spear before contact.")
        .defaultValue(5).range(0, 40).sliderRange(0, 20).build());

    private Player target;
    private int slot, linger, bracedTicks;
    private volatile boolean braced;
    private ServerboundUseItemPacket use;
    private boolean releasing;

    public SpearCounter() {
        super(THMAddon.PVP, "spear-counter", "Silently raises a hotbar spear at enemies charging you with one.");
    }

    @Override
    public void onActivate() {
        target = null;
        braced = false;
        linger = 0;
    }

    @Override
    public void onDeactivate() {
        lower();
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.level == null || !mc.player.isAlive() || mc.player.isSpectator()) {
            lower();
            return;
        }

        int best = findSpear();
        Player threat = best < 0 ? null : findThreat(mc.player.getInventory().getItem(best).get(DataComponents.KINETIC_WEAPON));
        if (threat != null) {
            target = threat;
            linger = LINGER;
        } else if (target != null && (best < 0 || --linger <= 0 || target.isRemoved() || !target.isAlive())) lower();
        if (target == null) return;

        if (braced) {
            KineticWeapon spear = mc.player.getInventory().getItem(slot).get(DataComponents.KINETIC_WEAPON);
            // The damage window is limited, so a long wait needs a fresh raise.
            if (spear == null || ++bracedTicks > spear.computeDamageUseDuration()) release();
        }

        Vec3 aim = aimPoint(target);
        float yaw = (float) Rotations.getYaw(aim), pitch = (float) Rotations.getPitch(aim);
        if (!braced && threat != null) brace(best, yaw, pitch);
        if (!braced) return;
        // The server reports the raised spear back; using the visible item would slow us and send a release.
        if (mc.player.isUsingItem()) mc.player.stopUsingItem();
        if (PvpSync.allowsRotation(yaw)) Rotations.rotate(yaw, pitch, 100);
    }

    private void brace(int spearSlot, float yaw, float pitch) {
        if (mc.player.isUsingItem() || !SwapManager.get().hold(this, spearSlot, SwapManager.SPEAR, false)) return;
        slot = spearSlot;
        bracedTicks = 0;
        ((ClientPlayerInteractionManagerTHMAccessor) mc.gameMode).thm$sendSequencedPacket(mc.level,
            sequence -> use = new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, sequence, yaw, pitch));
        if (!braced) SwapManager.get().release(this);
    }

    private void lower() {
        release();
        target = null;
    }

    private void release() {
        if (braced && mc.player != null && mc.getConnection() != null) {
            releasing = true;
            try {
                mc.getConnection().send(new ServerboundPlayerActionPacket(
                    ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM, BlockPos.ZERO, Direction.DOWN));
            } finally {
                releasing = false;
            }
        }
        braced = false;
        use = null;
        SwapManager.get().release(this);
    }

    @EventHandler
    private void onSend(PacketEvent.Send event) {
        if (braced && !releasing && event.packet instanceof ServerboundPlayerActionPacket action
            && action.getAction() == ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM) event.cancel();
    }

    @EventHandler
    private void onSent(PacketEvent.Sent event) {
        if (event.packet == use) braced = true;
        // Any slot change lowers the spear on the server; the next tick raises it again.
        else if (event.packet instanceof ServerboundSetCarriedItemPacket) braced = false;
    }

    private int findSpear() {
        int best = -1;
        float multiplier = 0;
        for (int i = 0; i < 9; i++) {
            KineticWeapon spear = mc.player.getInventory().getItem(i).get(DataComponents.KINETIC_WEAPON);
            if (spear == null || spear.damageConditions().isEmpty() || spear.damageMultiplier() <= multiplier) continue;
            best = i;
            multiplier = spear.damageMultiplier();
        }
        return best;
    }

    private Player findThreat(KineticWeapon spear) {
        double soonest = spear.delayTicks() + latencyTicks() + earlyTicks.get();
        Player threat = null;
        for (Player player : mc.level.players()) {
            if (player == mc.player || !player.isAlive() || player.isSpectator() || Friends.get().isFriend(player)
                || !player.isUsingItem() || !player.getUseItem().has(DataComponents.KINETIC_WEAPON)) continue;
            double ticks = ticksUntilContact(center(player).subtract(mc.player.getEyePosition()),
                velocity(player).subtract(mc.player.getKnownSpeed()));
            if (ticks > soonest) continue;
            soonest = ticks;
            threat = player;
        }
        return threat;
    }

    /** Ticks until something at {@code offset} moving at {@code velocity} is in spear reach, or infinity if it isn't charging us. */
    static double ticksUntilContact(Vec3 offset, Vec3 velocity) {
        double distance = offset.length();
        double closing = closingSpeed(offset, velocity);
        if (closing < MIN_CLOSING || closing < MAX_ANGLE * velocity.length()) return Double.POSITIVE_INFINITY;
        return Math.max(0, distance - REACH) / closing;
    }

    /** Where to aim after {@code lead} ticks, stopping at the minimum reach so the aim never flips past us. */
    static Vec3 lead(Vec3 offset, Vec3 velocity, double lead) {
        double closing = closingSpeed(offset, velocity);
        if (closing > 0) lead = Math.min(lead, Math.max(0, offset.length() - MIN_REACH) / closing);
        return offset.add(velocity.scale(lead));
    }

    private static double closingSpeed(Vec3 offset, Vec3 velocity) {
        return -velocity.dot(offset.normalize());
    }

    private Vec3 aimPoint(Player player) {
        Vec3 eye = mc.player.getEyePosition();
        return eye.add(lead(center(player).subtract(eye), velocity(player), latencyTicks()));
    }

    private static int latencyTicks() {
        return PingTracker.rtt() / 50 + 1;
    }

    /** Hitbox center at the last server position, since the rendered one trails behind. */
    private static Vec3 center(Player player) {
        Entity mover = player.getRootVehicle();
        Vec3 center = player.getBoundingBox().getCenter();
        return ((MotionExtrapolation.Tracked) mover).thm$serverVelocity() == null ? center
            : center.add(mover.getPositionCodec().getBase().subtract(mover.position()));
    }

    private static Vec3 velocity(Player player) {
        Entity mover = player.getRootVehicle();
        Vec3 server = ((MotionExtrapolation.Tracked) mover).thm$serverVelocity();
        if (server == null) return mover.position().subtract(mover.xo, mover.yo, mover.zo);
        // Moving players update every two ticks, so a longer gap means they stopped.
        return mover.tickCount - ((MotionExtrapolation.Tracked) mover).thm$velocityTick() > 4 ? Vec3.ZERO : server;
    }
}
