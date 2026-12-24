/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.modules;

import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.misc.HorizontalDirection;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import xyz.thm.addon.THMAddon;
import xyz.thm.addon.system.THMSystem;
import xyz.thm.addon.utils.THMUtils;
import xyz.thm.addon.utils.server.ServerStatusHandler;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Travels to the real end of the current or a free highway from KitBot and starts HighwayBuilder there. */
public class HighwayCoordinator extends Module {
    private static final Pattern ASSIGNED = Pattern.compile("highway (dug)?([NS][EW]?|[EW]), (?:please wait|you may)");
    private static final int MAX_REQUESTS = 3;
    private static final int ARRIVAL_TIMEOUT_TICKS = 90 * 20;
    private static final int SETTLE_TICKS = 60;
    private static final double TELEPORT_DISTANCE = 500;

    private enum Phase { Request, Assigning, Teleport, Settle, Travel, Build }

    private Phase phase = Phase.Request;
    private boolean digging;
    private HorizontalDirection direction;
    private Vec3 requestedFrom;
    private int requests;
    private int ticks;
    private boolean restarted;

    public HighwayCoordinator() {
        super(THMAddon.MAIN, "highway-coordinator", "Finds a free highway, goes to its end and starts Highway Builder.");
    }

    @Override
    public void onActivate() {
        enter(Phase.Request);
        HighwayBuilderTHM builder = builder();
        THMSystem.Mode mode = THMSystem.get().getMode();
        String problem = mc.player == null || THMUtils.isNot6B6T() ? "Join 6b6t first."
            : mode == THMSystem.Mode.None ? "Apply the paving or digging profile first."
            : builder.isManuallyPaused() ? "Stop the paused builder first."
            : null;
        if (problem != null) {
            stop(problem);
            return;
        }

        digging = mode == THMSystem.Mode.HighwayDigging;
        direction = null;
        requests = 0;
        restarted = false;
        // Stopping sends the update for the highway being left.
        if (builder.isActive()) builder.toggle();
        if (traveler().isActive()) traveler().toggle();
        info("Looking for a highway to %s.", digging ? "dig" : "pave");
    }

    @Override
    public void onDeactivate() {
        if (phase == Phase.Assigning) KitbotFrontend.cancelGoto();
        if (phase == Phase.Travel) {
            if (traveler().isActive()) traveler().toggle();
            // Otherwise the builder is repairing for Traveler and would start it again.
            else if (builder().isActive()) builder().toggle();
        }
        traveler().endTrip();
    }

    public String status() {
        String road = direction == null ? "" : " " + THMUtils.highwayCode(direction);
        return switch (phase) {
            case Request -> "Waiting for KitBot1";
            case Assigning -> "KitBot1 is finding a free highway";
            case Teleport -> "Teleporting to" + road;
            case Settle, Travel -> "Traveling to the end of" + road;
            case Build -> "Starting builder on" + road;
        };
    }

    @EventHandler
    private void onGameLeft(GameLeftEvent event) {
        toggle();
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.player == null || mc.level == null) return;
        ticks++;
        if (builder().isActive() && (phase != Phase.Travel || traveler().isActive())) {
            info("Highway Builder was started. Search cancelled.");
            toggle();
            return;
        }
        switch (phase) {
            case Request -> {
                if (builder().isUpdatingOnFinish() || KitbotFrontend.hasActiveWindow()) return;
                if (isOnMainServerNether()) direction = heading(THMUtils.getCurrentHighway());
                if (direction != null) {
                    info("Already on %s. Traveling to its end.", THMUtils.highwayCode(direction));
                    enter(Phase.Settle);
                    return;
                }
                requests++;
                if (KitbotFrontend.sendGotoFree(digging)) enter(Phase.Assigning);
                else stop("Could not ask KitBot1 for a highway. Try again in a minute.");
            }
            case Assigning -> tickAssigning();
            case Teleport -> {
                if (hasArrived()) enter(Phase.Settle);
                else if (ticks >= ARRIVAL_TIMEOUT_TICKS) stop("The teleport did not arrive.");
            }
            case Settle -> {
                if (ticks < SETTLE_TICKS || !mc.player.onGround()) return;
                mc.player.setYRot(direction.yaw);
                enter(Phase.Travel);
                traveler().startTrip(digging);
            }
            case Travel -> {
                // Traveler hands damaged pave to the builder and takes over again afterwards.
                if (traveler().isActive() || builder().isActive()) return;
                if (traveler().reachedEnd()) enter(Phase.Build);
                else stop("Traveling stopped before the end of the highway.");
            }
            case Build -> {
                // Traveler gives up on landing after a while.
                if (mc.player.onGround()) startBuilder();
                else if (ticks >= ARRIVAL_TIMEOUT_TICKS) stop("Could not land on the highway.");
            }
        }
    }

    private void tickAssigning() {
        HorizontalDirection assigned = assignedDirection(KitbotFrontend.getCurrentDetail(), digging);
        if (assigned != null) direction = assigned;
        switch (KitbotFrontend.getCurrentLifecycleState()) {
            case Succeeded -> {
                if (direction == null) {
                    stop("KitBot1 did not name a highway.");
                    return;
                }
                requestedFrom = mc.player.position();
                enter(Phase.Teleport);
            }
            case Failed, NoCurrentOrder -> {
                KitbotFrontend.FailureReason reason = KitbotFrontend.getCurrentFailureReason();
                // A timeout clears the reason with the request.
                boolean retry = reason == null || reason == KitbotFrontend.FailureReason.TransportFailure
                    || reason == KitbotFrontend.FailureReason.TimedOut || reason == KitbotFrontend.FailureReason.Cooldown;
                direction = null;
                // KitBot keeps the failed highway reserved, so a retry gets another one.
                if (retry && requests < MAX_REQUESTS) enter(Phase.Request);
                else stop("No highway assigned.");
            }
            default -> { }
        }
    }

    /** The heading of the highway KitBot names, or null for other messages and the other kind of work. */
    static HorizontalDirection assignedDirection(String message, boolean digging) {
        Matcher matcher = ASSIGNED.matcher(message == null ? "" : message);
        return matcher.find() && (matcher.group(1) != null) == digging ? heading(matcher.group(2)) : null;
    }

    static HorizontalDirection heading(String code) {
        for (HorizontalDirection candidate : HorizontalDirection.values()) {
            if (THMUtils.highwayCode(candidate).equals(code)) return candidate;
        }
        return null;
    }

    private boolean isOnMainServerNether() {
        return mc.level.dimension() == Level.NETHER
            && ServerStatusHandler.getInstance().getCommittedState() == ServerStatusHandler.ServerState.MAIN_SERVER;
    }

    private boolean hasArrived() {
        if (!isOnMainServerNether()) return false;
        double x = mc.player.getX(), z = mc.player.getZ();
        if (!THMUtils.highwayCode(direction).equals(THMUtils.getCurrentHighway(x, z, true, direction))) return false;
        return Math.hypot(x - requestedFrom.x, z - requestedFrom.z) > TELEPORT_DISTANCE
            || mc.level.players().stream().anyMatch(player -> player.getName().getString().equals(KitbotFrontend.KITBOT_NAME));
    }

    private void startBuilder() {
        HighwayBuilderTHM builder = builder();
        mc.player.setYRot(direction.yaw);
        builder.toggle();
        if (!builder.isActive()) {
            stop("Highway Builder did not start.");
        } else if (builder.getWorkingDirection() != direction) {
            // A session saved on another highway brought its old heading; stopping finishes it.
            builder.toggle();
            if (restarted) stop("Highway Builder kept another heading.");
            restarted = true;
        } else {
            info("Building %s.", THMUtils.highwayCode(direction));
            toggle();
        }
    }

    private void enter(Phase next) {
        phase = next;
        ticks = 0;
    }

    private void stop(String reason) {
        warning(reason);
        if (isActive()) toggle();
    }

    private static HighwayBuilderTHM builder() {
        return Modules.get().get(HighwayBuilderTHM.class);
    }

    private static HighwayTraveler traveler() {
        return Modules.get().get(HighwayTraveler.class);
    }
}
