/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.modules;

import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.util.Mth;
import xyz.thm.addon.THMAddon;

import java.util.ArrayDeque;

/** Decides which PvP modules wait for or yield to each other. Off: every module acts alone. */
public class PvpSync extends Module {
    private final SettingGroup sgPearl = settings.createGroup("Pearl");
    private final SettingGroup sgPosition = settings.createGroup("Position");
    private final SettingGroup sgRotation = settings.createGroup("Rotation");

    private final Setting<Boolean> surroundWaits = sgPearl.add(new BoolSetting.Builder()
        .name("surround-waits").description("Surround holds placements while AntiMine's pearl flies.")
        .defaultValue(true).build());

    private final Setting<Boolean> crystalWaits = sgPearl.add(new BoolSetting.Builder()
        .name("crystal-waits").description("Crystal Aura holds attacks while AntiMine's pearl flies.")
        .defaultValue(true).build());

    private final Setting<Boolean> pearlFirst = sgPearl.add(new BoolSetting.Builder()
        .name("pearl-first").description("Other modules stop rotating shortly before AntiMine throws.")
        .defaultValue(true).build());

    private final Setting<Integer> pearlWindow = sgPearl.add(new IntSetting.Builder()
        .name("pearl-window").description("Milliseconds before the throw without other rotations.")
        .defaultValue(350).range(50, 1000).sliderRange(50, 1000).visible(pearlFirst::get).build());

    private final Setting<Boolean> keepPosition = sgPosition.add(new BoolSetting.Builder()
        .name("keep-position").description("Surround keeps the spot AntiMine moved you to.")
        .defaultValue(true).build());

    private final Setting<Boolean> keepJitter = sgPosition.add(new BoolSetting.Builder()
        .name("keep-jitter").description("Surround does not re-center HoleJitter's offset.")
        .defaultValue(true).build());

    private final Setting<Boolean> jitterWaits = sgPosition.add(new BoolSetting.Builder()
        .name("jitter-waits").description("HoleJitter pauses while AntiMine holds your position.")
        .defaultValue(true).build());

    private final Setting<Boolean> clipAvoidsRefill = sgPosition.add(new BoolSetting.Builder()
        .name("clip-avoids-refill").description("AntiMine Clip skips holes Surround is refilling.")
        .defaultValue(true).build());

    private final Setting<Boolean> yawLimit = sgRotation.add(new BoolSetting.Builder()
        .name("yaw-limit").description("Holds rotations that would turn faster than the limit.")
        .defaultValue(true).build());

    private final Setting<Integer> maxYawRate = sgRotation.add(new IntSetting.Builder()
        .name("max-yaw-rate").description("Degrees per second all modules may turn together.")
        .defaultValue(290).range(45, 1080).sliderRange(90, 720).visible(yawLimit::get).build());

    private final Setting<Integer> maxHold = sgRotation.add(new IntSetting.Builder()
        .name("max-hold").description("Milliseconds a rotation may be held before it goes through anyway.")
        .defaultValue(500).range(0, 3000).sliderRange(0, 2000).visible(yawLimit::get).build());

    private final YawWindow turns = new YawWindow();
    private float lastYaw = Float.NaN;
    private long heldSince;

    public PvpSync() {
        super(THMAddon.PVP, "pvp-sync", "Decides how PvP modules coordinate with each other.");
    }

    @Override
    public void onActivate() {
        turns.clear();
        lastYaw = Float.NaN;
        heldSince = 0;
    }

    @EventHandler
    private void onSent(PacketEvent.Sent event) {
        float yaw;
        if (event.packet instanceof ServerboundMovePlayerPacket move && move.hasRotation()) yaw = move.getYRot(0);
        else if (event.packet instanceof ServerboundUseItemPacket use) yaw = use.getYRot();
        else return;
        if (!Float.isNaN(lastYaw)) turns.add(System.nanoTime(), Math.abs(Mth.wrapDegrees(yaw - lastYaw)));
        lastYaw = yaw;
    }

    private static PvpSync active() {
        Modules modules = Modules.get();
        PvpSync sync = modules == null ? null : modules.get(PvpSync.class);
        return sync != null && sync.isActive() ? sync : null;
    }

    public static boolean surroundWaits() {
        PvpSync sync = active();
        return sync != null && sync.surroundWaits.get() && AntiMine.pearlInFlight();
    }

    public static boolean crystalWaits() {
        PvpSync sync = active();
        return sync != null && sync.crystalWaits.get() && AntiMine.pearlInFlight();
    }

    public static boolean keepsAntiMinePosition() {
        PvpSync sync = active();
        return sync != null && sync.keepPosition.get() && AntiMine.holdsPosition();
    }

    public static boolean keepsJitter() {
        PvpSync sync = active();
        return sync != null && sync.keepJitter.get() && Modules.get().isActive(HoleJitter.class);
    }

    public static boolean jitterWaits() {
        PvpSync sync = active();
        return sync != null && sync.jitterWaits.get() && AntiMine.holdsPosition();
    }

    public static boolean clipAvoids(BlockPos pos) {
        PvpSync sync = active();
        return sync != null && sync.clipAvoidsRefill.get() && Surround.INSTANCE != null && Surround.INSTANCE.isPlacing(pos);
    }

    /** False while a pearl throw is near or turning to {@code yaw} would break the yaw budget. */
    public static boolean allowsRotation(double yaw) {
        PvpSync sync = active();
        if (sync == null) return true;
        long now = System.nanoTime();
        if (sync.pearlFirst.get() && AntiMine.nanosUntilThrow() < sync.pearlWindow.get() * 1_000_000L) return false;
        if (!sync.yawLimit.get() || Float.isNaN(sync.lastYaw)) return true;
        // A silent rotation turns there and back.
        double turn = 2 * Math.abs(Mth.wrapDegrees(yaw - sync.lastYaw));
        if (sync.turns.allows(now, turn, sync.maxYawRate.get())) {
            sync.heldSince = 0;
            return true;
        }
        if (sync.heldSince == 0) sync.heldSince = now;
        if (now - sync.heldSince < sync.maxHold.get() * 1_000_000L) return false;
        sync.heldSince = 0;
        return true;
    }

    /** Yaw turned over the last second, checked both per third and per whole second. */
    static final class YawWindow {
        static final long SECOND = 1_000_000_000L, THIRD = SECOND / 3;
        private record Turn(long at, double degrees) {}
        private final ArrayDeque<Turn> turns = new ArrayDeque<>();

        void add(long now, double degrees) {
            prune(now);
            if (degrees > 0) turns.add(new Turn(now, degrees));
        }

        boolean allows(long now, double degrees, double perSecond) {
            prune(now);
            double second = degrees, third = degrees;
            for (Turn turn : turns) {
                second += turn.degrees;
                if (now - turn.at < THIRD) third += turn.degrees;
            }
            return third * 3 <= perSecond && second <= perSecond;
        }

        void clear() { turns.clear(); }

        private void prune(long now) {
            while (!turns.isEmpty() && now - turns.peekFirst().at >= SECOND) turns.removeFirst();
        }
    }
}
