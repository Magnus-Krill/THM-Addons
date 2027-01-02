/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.utils;

import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.mixin.ServerboundMovePlayerPacketAccessor;
import meteordevelopment.meteorclient.mixininterface.IServerboundMovePlayerPacket;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.orbit.EventPriority;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import xyz.thm.addon.modules.Nuker;
import xyz.thm.addon.modules.Speedmine;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/** Claims ground around dig packets, shared by Speedmine and Nuker. Adapted from Quiettee Utils (GPL-3.0). */
public final class AirMiner {
    private static final int CLAIM_TICKS = 2;
    private static final double MAX_SPEED = 1, MAX_FALL = 3;
    private static AirMiner instance;

    private int claimLeft;
    private boolean claimedThisTick;
    private Connection connection;
    /** The last ground flag the server got. AntiHunger sends a false one while you stand. */
    private boolean serverGround = true;
    private Packet<?> claim;
    private boolean claimSent;

    private AirMiner() { MeteorClient.EVENT_BUS.subscribe(this); }

    public static AirMiner get() {
        if (instance == null) instance = new AirMiner();
        return instance;
    }

    /** Whether digs in the air run at ground speed. */
    public boolean liftsPenalty() {
        return mc.player != null && covers(mc.player.onGround());
    }

    /** Holds a running claim for a break the server is still counting. */
    public void extend() {
        if (claimLeft > 0) claimLeft = Math.max(claimLeft, CLAIM_TICKS);
    }

    private boolean covers(boolean onGround) {
        if (mc.player == null || mc.getConnection() == null || Modules.get() == null) return false;
        // The first claim lands the fall on the server.
        if (!onGround && claimLeft == 0 && mc.player.fallDistance > MAX_FALL) return false;
        Speedmine speedmine = Modules.get().get(Speedmine.class);
        if (speedmine != null && speedmine.minesInAir()
            && canClaim(onGround, speedmine.airWhileGliding.get(), speedmine.airMaxSpeed.get())) return true;
        Nuker nuker = Modules.get().get(Nuker.class);
        return nuker != null && nuker.minesInAir() && canClaim(onGround, false, MAX_SPEED);
    }

    private static boolean canClaim(boolean onGround, boolean allowGliding, double maxSpeed) {
        return canClaim(onGround, mc.player.isFallFlying(), allowGliding, mc.player.isCreative(), mc.player.isSpectator(),
            mc.player.getDeltaMovement().horizontalDistance(), maxSpeed);
    }

    static boolean canClaim(boolean onGround, boolean gliding, boolean allowGliding, boolean creative,
                            boolean spectator, double speed, double maximum) {
        return !onGround && (!gliding || allowGliding) && !creative && !spectator && speed <= maximum;
    }

    private int window() {
        Speedmine speedmine = Modules.get().get(Speedmine.class);
        return speedmine != null && speedmine.minesInAir() ? speedmine.airClaimWindow.get() : CLAIM_TICKS;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    private void onTick(TickEvent.Pre event) {
        claimedThisTick = false;
        if (claimLeft > 0 && (--claimLeft == 0 || !covers(false))) restore();
    }

    @EventHandler(priority = EventPriority.LOWEST)
    private void onSend(PacketEvent.Send event) {
        if (event.isCancelled() || mc.player == null || mc.getConnection() == null) return;
        if (claim != null) {
            // AntiHunger may have cleared the flag again.
            if (event.packet == claim) ((ServerboundMovePlayerPacketAccessor) claim).meteor$setOnGround(true);
        } else if (event.packet instanceof ServerboundPlayerActionPacket action
            && (action.getAction() == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK
                || action.getAction() == ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK)
            && covers(mc.player.onGround() && serverGround)) {
            if (!claimedThisTick) {
                // Without the claim the server mines at the airborne rate and drops the early STOP.
                if (!sendClaim()) {
                    event.cancel();
                    return;
                }
                claimedThisTick = true;
                connection = mc.getConnection().getConnection();
            }
            claimLeft = window();
        } else if (event.packet instanceof ServerboundMovePlayerPacket && claimLeft > 0
            && event.connection == connection && covers(false)) {
            ((ServerboundMovePlayerPacketAccessor) event.packet).meteor$setOnGround(true);
        }
    }

    @EventHandler
    private void onSent(PacketEvent.Sent event) {
        if (event.packet == claim) claimSent = true;
        if (event.packet instanceof ServerboundMovePlayerPacket move) serverGround = move.isOnGround();
    }

    private boolean sendClaim() {
        ServerboundMovePlayerPacket packet = groundPacket(true);
        // Keeps NoFall from rewriting it.
        ((IServerboundMovePlayerPacket) packet).meteor$setTag(1337);
        claim = packet;
        claimSent = false;
        try {
            mc.getConnection().send(packet);
            return claimSent;
        } finally {
            claim = null;
        }
    }

    private void restore() {
        Connection claimed = connection;
        connection = null;
        claimLeft = 0;
        if (claimed != null && mc.player != null && serverGround != mc.player.onGround() && mc.getConnection() != null
            && mc.getConnection().getConnection() == claimed) mc.getConnection().send(groundPacket(mc.player.onGround()));
    }

    // Without a position: 26.3 servers disconnect on two positions in one client tick.
    private static ServerboundMovePlayerPacket groundPacket(boolean onGround) {
        return new ServerboundMovePlayerPacket.StatusOnly(onGround, mc.player.horizontalCollision);
    }
}
