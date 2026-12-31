/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.modules;

import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.systems.friends.Friends;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.Rotations;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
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

import java.util.Locale;

/** Charged spears deal damage by relative speed, so a braced spear hurts the charger even while standing still. */
public class SpearCounter extends Module {
    /** Vanilla spears need 4.6 blocks per second of relative speed to deal damage. */
    private static final double MIN_CLOSING = 4.6 / 20;
    private static final double REACH = 4.5, MIN_REACH = 2;
    /** Cosine of the widest angle between the enemy's path and the line to us. */
    private static final double MAX_ANGLE = 0.5;
    /** Blocks per tick; faster jumps say nothing about the next position. */
    private static final double MAX_LEAD_SPEED = 4;
    /** Ticks to stay braced after the threat was last seen. */
    private static final int LINGER = 6;

    private final Setting<Integer> earlyTicks = settings.getDefaultGroup().add(new IntSetting.Builder()
        .name("early-ticks").description("Extra ticks to raise the spear before contact.")
        .defaultValue(5).range(0, 40).sliderRange(0, 20).build());

    private final Setting<Integer> range = settings.getDefaultGroup().add(new IntSetting.Builder()
        .name("range").description("How close an enemy with a raised spear has to be.")
        .defaultValue(48).range(8, 128).sliderRange(8, 96).build());

    private final Setting<Boolean> ignoreFriends = settings.getDefaultGroup().add(new BoolSetting.Builder()
        .name("ignore-friends").description("Never counters friends.")
        .defaultValue(true).build());

    private final Setting<Boolean> debugLog = settings.getDefaultGroup().add(new BoolSetting.Builder()
        .name("debug-log").description("Writes what the counter does to latest.log.")
        .defaultValue(true).build());

    private Player target;
    private int slot, linger, bracedTicks;
    private volatile boolean braced;
    private ServerboundUseItemPacket use;
    private boolean releasing, confirmed;
    private float sentYaw, sentPitch;
    private String lastFailure;

    public SpearCounter() {
        super(THMAddon.PVP, "spear-counter", "Silently raises a hotbar spear at enemies attacking you with one.");
    }

    @Override
    public void onActivate() {
        target = null;
        braced = false;
        linger = 0;
        lastFailure = null;
        log("on: spear slot %d, range %d, early-ticks %d, ignore-friends %s, rtt %d ms", mc.player == null ? -1 : findSpear(),
            range.get(), earlyTicks.get(), ignoreFriends.get(), PingTracker.rtt());
    }

    @Override
    public void onDeactivate() {
        lower("turned off");
        log("off");
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.level == null || !mc.player.isAlive() || mc.player.isSpectator()) {
            lower("dead or no world");
            return;
        }

        int best = findSpear();
        if (debugLog.get() && mc.player.tickCount % 10 == 0) logSpearHolders(best);
        Player threat = best < 0 ? null : findThreat(mc.player.getInventory().getItem(best).get(DataComponents.KINETIC_WEAPON));
        if (threat != null) {
            if (threat != target) log("target %s", threat.getPlainTextName());
            target = threat;
            linger = LINGER;
        } else if (target != null && (best < 0 || --linger <= 0 || target.isRemoved() || !target.isAlive())) lower(best < 0 ? "no spear in hotbar" : "threat gone");
        if (target == null) return;

        if (braced) {
            KineticWeapon spear = mc.player.getInventory().getItem(slot).get(DataComponents.KINETIC_WEAPON);
            // The damage window is limited, so a long wait needs a fresh raise.
            if (spear == null || ++bracedTicks > spear.computeDamageUseDuration()) release("damage window over or spear gone");
        }

        // Raising the spear blocks item use on the server, so eating comes first.
        if (wantsToConsume()) {
            release("eating");
            return;
        }

        // The server stabs along the head yaw of its previous tick, but the current pitch.
        float yaw = (float) Rotations.getYaw(aimPoint(target, latencyTicks() + 1));
        float pitch = (float) Rotations.getPitch(aimPoint(target, latencyTicks()));
        if (!braced && threat != null) brace(best, yaw, pitch);
        if (!braced) return;
        // The server reports the raised spear back; using the visible item would slow us and send a release.
        if (mc.player.isUsingItem()) {
            if (!confirmed) log("server confirmed the raised spear after %d ticks", bracedTicks);
            confirmed = true;
            mc.player.stopUsingItem();
        }
        if (debugLog.get()) logAim(yaw, pitch);
        // Not gated by PvpSync: its yaw limit would turn the raised spear away from the attacker.
        Rotations.rotate(yaw, pitch, 100);
    }

    @Override
    public String getInfoString() {
        if (mc.player == null) return null;
        if (braced) return target == null ? null : target.getPlainTextName();
        return findSpear() < 0 ? "no spear" : null;
    }

    private boolean wantsToConsume() {
        return mc.options.keyUse.isDown() && (mc.player.getInventory().getSelectedItem().has(DataComponents.CONSUMABLE)
            || mc.player.getOffhandItem().has(DataComponents.CONSUMABLE));
    }

    private void brace(int spearSlot, float yaw, float pitch) {
        if (mc.player.isUsingItem()) {
            logFailure("already using an item");
            return;
        }
        if (!SwapManager.get().hold(this, spearSlot, SwapManager.SPEAR, false)) {
            logFailure("slot swap refused");
            return;
        }
        confirmed = false;
        slot = spearSlot;
        bracedTicks = 0;
        ((ClientPlayerInteractionManagerTHMAccessor) mc.gameMode).thm$sendSequencedPacket(mc.level,
            sequence -> use = new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, sequence, yaw, pitch));
        if (braced) {
            lastFailure = null;
            log("raised slot %d at yaw %.1f pitch %.1f, ready in %d ticks", slot, yaw, pitch,
                mc.player.getInventory().getItem(slot).get(DataComponents.KINETIC_WEAPON).delayTicks());
        } else {
            logFailure("use packet not sent");
            SwapManager.get().release(this);
        }
    }

    private void lower(String reason) {
        release(reason);
        target = null;
    }

    private void release(String reason) {
        if (braced) log("lowered after %d ticks: %s", bracedTicks, reason);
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
        if (event.packet instanceof ServerboundMovePlayerPacket move && move.hasRotation()) {
            sentYaw = move.getYRot(0);
            sentPitch = move.getXRot(0);
        }
        if (event.packet == use) braced = true;
        // Any slot change lowers the spear on the server; the next tick raises it again.
        else if (event.packet instanceof ServerboundSetCarriedItemPacket swap) {
            if (braced) log("lowered after %d ticks: slot changed to %d", bracedTicks, swap.getSlot());
            braced = false;
        }
    }

    @EventHandler
    private void onReceive(PacketEvent.Receive event) {
        if (!debugLog.get() || !(event.packet instanceof ClientboundDamageEventPacket damage)) return;
        mc.execute(() -> {
            if (mc.player == null || mc.level == null) return;
            boolean hurtUs = damage.entityId() == mc.player.getId();
            if (!hurtUs && damage.sourceCauseId() != mc.player.getId()) return;
            Entity other = mc.level.getEntity(hurtUs ? damage.sourceCauseId() : damage.entityId());
            log("%s %s (%s), distance %.1f, braced %s for %d ticks", hurtUs ? "HIT BY" : "WE HIT",
                other == null ? "unknown" : other.getPlainTextName(), damage.sourceType().getRegisteredName(),
                other == null ? -1 : other.distanceTo(mc.player), braced, bracedTicks);
        });
    }

    private void log(String format, Object... args) {
        if (debugLog.get()) THMAddon.LOG.info("[SpearCounter] {}", String.format(Locale.ROOT, format, args));
    }

    private void logFailure(String reason) {
        if (!reason.equals(lastFailure)) log("could not raise: %s", reason);
        lastFailure = reason;
    }

    private void logSpearHolders(int spearSlot) {
        for (Player player : mc.level.players()) {
            boolean raised = player.isUsingItem() && player.getUseItem().has(DataComponents.KINETIC_WEAPON);
            if (player == mc.player || !raised && !player.isHolding(stack -> stack.has(DataComponents.KINETIC_WEAPON))) continue;
            Vec3 offset = center(player).subtract(mc.player.getEyePosition()), velocity = velocity(player);
            log("sees %s: raised %s, friend %s, distance %.1f, speed %.1f b/s, contact in %.1f ticks, our spear slot %d, braced %s",
                player.getPlainTextName(), raised, Friends.get().isFriend(player), offset.length(), velocity.length() * 20,
                ticksUntilContact(offset, velocity.subtract(mc.player.getKnownSpeed())), spearSlot, braced);
        }
    }

    private void logAim(float yaw, float pitch) {
        Vec3 offset = center(target).subtract(mc.player.getEyePosition());
        if (offset.length() > 16) return;
        log("aim %s: distance %.1f, closing %.1f b/s, aim %.1f/%.1f, last sent %.1f/%.1f, braced %d ticks, confirmed %s",
            target.getPlainTextName(), offset.length(), closingSpeed(offset, velocity(target).subtract(mc.player.getKnownSpeed())) * 20,
            yaw, pitch, sentYaw, sentPitch, bracedTicks, confirmed);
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
        double raiseTicks = spear.delayTicks() + latencyTicks() + earlyTicks.get();
        double best = Double.POSITIVE_INFINITY;
        Player threat = null;
        for (Player player : mc.level.players()) {
            if (player == mc.player || !player.isAlive() || player.isSpectator() || ignoreFriends.get() && Friends.get().isFriend(player)) continue;
            boolean raised = player.isUsingItem() && player.getUseItem().has(DataComponents.KINETIC_WEAPON);
            if (!raised && !player.getMainHandItem().has(DataComponents.KINETIC_WEAPON) && !player.getOffhandItem().has(DataComponents.KINETIC_WEAPON)) continue;
            Vec3 offset = center(player).subtract(mc.player.getEyePosition());
            if (offset.length() > range.get()) continue;
            double urgency = urgency(raised, ticksUntilContact(offset, velocity(player).subtract(mc.player.getKnownSpeed())), offset.length(), raiseTicks);
            if (urgency >= best) continue;
            best = urgency;
            threat = player;
        }
        return threat;
    }

    /** Lower is more urgent, infinity is no threat. A raised spear always counts, since flyers turn in at the last moment. */
    static double urgency(boolean raised, double contactTicks, double distance, double raiseTicks) {
        if (contactTicks <= raiseTicks) return contactTicks;
        return raised ? raiseTicks + distance : Double.POSITIVE_INFINITY;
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

    private Vec3 aimPoint(Player player, int ticks) {
        Vec3 eye = mc.player.getEyePosition();
        Vec3 velocity = velocity(player);
        if (velocity.length() > MAX_LEAD_SPEED) velocity = Vec3.ZERO;
        return eye.add(lead(center(player).subtract(eye), velocity, ticks));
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
