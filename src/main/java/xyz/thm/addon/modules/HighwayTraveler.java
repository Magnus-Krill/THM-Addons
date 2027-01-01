/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */







package xyz.thm.addon.modules;

import net.minecraft.world.level.Level;
import net.minecraft.resources.ResourceKey;
import meteordevelopment.meteorclient.utils.render.color.Color;
import xyz.thm.addon.utils.XaeroMap;
import meteordevelopment.meteorclient.events.entity.player.PlayerMoveEvent;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.mixininterface.IVec3;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.movement.elytrafly.ElytraFlightModes;
import meteordevelopment.meteorclient.systems.modules.movement.elytrafly.ElytraFly;
import meteordevelopment.meteorclient.utils.misc.HorizontalDirection;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.orbit.EventPriority;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EndPortalBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import xyz.thm.addon.THMAddon;
import xyz.thm.addon.settings.DescribedOption;
import xyz.thm.addon.system.THMSystem;
import xyz.thm.addon.utils.ElytraNavigator;
import xyz.thm.addon.utils.ElytraPathPlanner;
import xyz.thm.addon.utils.InventoryManager;
import xyz.thm.addon.utils.THMUtils;

import java.util.*;
import java.util.function.BiPredicate;

/**
 * WARNING: The Wasp travel method utilizes rigid flight vectors to override standard Minecraft physics.
 * This poses a high risk of rubberbanding, desyncs, or triggering standard anarchy anti-cheats (like NCP or Grim)
 * when compared to the existing, more natural Elytra Bounce logic. Use Wasp mode with caution on strict servers.
 */
public class HighwayTraveler extends Module {

    public enum TravelMethod implements DescribedOption {
        VOLYTRA("VolytraFly"),
        WALK("Walk"),
        WASP("Wasp"),
        FLY("Fly"),
        BOUNCE("Bounce");

        public final String label;
        TravelMethod(String l) { label = l; }

        @Override
        public String toString() { return label; }

        @Override
        public String description() {
            return switch (this) {
                case VOLYTRA -> "Fly with the VolytraFly addon, without wearing down your elytra.";
                case WALK -> "Walk along the highway.";
                case WASP -> "Travel using Wasp flight.";
                case FLY -> "Fly with Meteor's Elytra Fly.";
                case BOUNCE -> "Bounce along the floor with your elytra.";
            };
        }
    }

    public enum TravelDirection implements DescribedOption {
        AUTO("Auto"),
        POS_X("East (+X)"),
        NEG_X("West (-X)"),
        POS_Z("South (+Z)"),
        NEG_Z("North (-Z)"),
        POS_X_POS_Z("SE (+X +Z)"),
        POS_X_NEG_Z("NE (+X -Z)"),
        NEG_X_POS_Z("SW (-X +Z)"),
        NEG_X_NEG_Z("NW (-X -Z)");

        public final String label;
        TravelDirection(String l) { label = l; }

        @Override
        public String toString() { return label; }

        @Override
        public String description() {
            return switch (this) {
                case AUTO -> "Use your facing direction when enabled.";
                case POS_X -> "Travel east along positive X.";
                case NEG_X -> "Travel west along negative X.";
                case POS_Z -> "Travel south along positive Z.";
                case NEG_Z -> "Travel north along negative Z.";
                case POS_X_POS_Z -> "Travel southeast along positive X and Z.";
                case POS_X_NEG_Z -> "Travel northeast along positive X and negative Z.";
                case NEG_X_POS_Z -> "Travel southwest along negative X and positive Z.";
                case NEG_X_NEG_Z -> "Travel northwest along negative X and Z.";
            };
        }
    }

    public enum StopAtEnd implements DescribedOption {
        OFF("Off"),
        AUTO("Auto"),
        PAVE("Pave"),
        DUG("Dug");

        public final String label;
        StopAtEnd(String l) { label = l; }

        @Override
        public String toString() { return label; }

        @Override
        public String description() {
            return switch (this) {
                case OFF -> "Keep traveling.";
                case AUTO -> "Follow your THM profile, or the floor you start on without one.";
                case PAVE -> "Stop where the obsidian floor ends.";
                case DUG -> "Stop where the dug tunnel ends.";
            };
        }
    }

    private enum TravelState { FORWARD, STOPPED, PATH_FOLLOW, BACKUP }
    private enum ObstacleKind { CLEAR, JUMPABLE, WALL }

    private final SettingGroup sgGeneral  = settings.getDefaultGroup();
    private final SettingGroup sgObstacle = settings.createGroup("Obstacle Avoidance");
    private final SettingGroup sgAutoRepair = settings.createGroup("Auto Repair Handoff");
    private final SettingGroup sgBounce = settings.createGroup("Elytra Bounce", false);

    private final Setting<TravelDirection> dirSetting = sgGeneral.add(
        new EnumSetting.Builder<TravelDirection>()
            .name("direction")
            .description("Highway direction. AUTO snaps to your current facing when the module is enabled.")
            .defaultValue(TravelDirection.AUTO)
            .build()
    );

    private final Setting<TravelMethod> methodSetting = sgGeneral.add(
        new EnumSetting.Builder<TravelMethod>()
            .name("method")
            .description("The travel method to use.")
            .defaultValue(TravelMethod.VOLYTRA)
            .build()
    );

    private final Setting<Double> waspHorizontalSpeed = sgGeneral.add(
        new DoubleSetting.Builder()
            .name("horizontal-speed")
            .description("Horizontal speed for Wasp mode.")
            .defaultValue(1.8)
            .min(0.1)
            .sliderMax(5.0)
            .visible(() -> methodSetting.get() == TravelMethod.WASP)
            .build()
    );

    private final Setting<Double> waspFallSpeed = sgGeneral.add(
        new DoubleSetting.Builder()
            .name("fall-speed")
            .description("Vertical fall speed for Wasp mode.")
            .defaultValue(0.01)
            .min(0.0)
            .sliderMax(0.5)
            .visible(() -> methodSetting.get() == TravelMethod.WASP)
            .build()
    );

    private final Setting<Boolean> flyHoldY = sgGeneral.add(
        new BoolSetting.Builder()
            .name("fly-hold-y")
            .description("Keeps VolytraFly and Fly mode at a fixed Y level.")
            .defaultValue(true)
            .visible(this::flies)
            .build()
    );

    private final Setting<Integer> flyYLevel = sgGeneral.add(
        new IntSetting.Builder()
            .name("fly-y-level")
            .description("Y level to climb back to as soon as you drop below.")
            .defaultValue(122)
            .range(-64, 320)
            .sliderRange(0, 256)
            .visible(() -> flies() && flyHoldY.get())
            .build()
    );

    private final Setting<StopAtEnd> stopAtEnd = sgGeneral.add(
        new EnumSetting.Builder<StopAtEnd>()
            .name("stop-at-end")
            .description("Stops at the end of the paved or dug highway.")
            .defaultValue(StopAtEnd.OFF)
            .build()
    );

    private final Setting<Integer> endRows = sgGeneral.add(
        new IntSetting.Builder()
            .name("end-rows")
            .description("Unpaved rows in a row that count as the end of the pave.")
            .defaultValue(3)
            .range(2, 10)
            .sliderRange(2, 8)
            .visible(() -> stopAtEnd.get() == StopAtEnd.PAVE || stopAtEnd.get() == StopAtEnd.AUTO)
            .build()
    );

    private final Setting<Boolean> sprintSetting = sgGeneral.add(
        new BoolSetting.Builder()
            .name("sprint")
            .description("Sprint continuously while traveling.")
            .defaultValue(true)
            .build()
    );

    private final Setting<Boolean> autoJumpSetting = sgObstacle.add(
        new BoolSetting.Builder()
            .name("auto-jump")
            .description("Jump over 1-block-tall obstacles in the path.")
            .defaultValue(true)
            .build()
    );

    private final Setting<Boolean> avoidSetting = sgObstacle.add(
        new BoolSetting.Builder()
            .name("pathfind")
            .description("BFS pathfind around walls and multi-block obstacles.")
            .defaultValue(true)
            .build()
    );

    private final Setting<Integer> searchWidthSetting = sgObstacle.add(
        new IntSetting.Builder()
            .name("search-width")
            .description("Max lateral blocks to explore when routing around an obstacle.")
            .defaultValue(8)
            .min(2)
            .sliderMax(24)
            .build()
    );

    private final Setting<Integer> lookAheadSetting = sgObstacle.add(
        new IntSetting.Builder()
            .name("look-ahead")
            .description("How many blocks ahead to scan for obstacles.")
            .defaultValue(3)
            .min(1)
            .sliderMax(6)
            .build()
    );

    private final Setting<Boolean> autoRepairSwap = sgAutoRepair.add(
        new BoolSetting.Builder()
            .name("auto-repair-swap")
            .description("Hands control to Highway Builder when the highway ahead is broken.")
            .defaultValue(false)
            .build()
    );

    private final Setting<Integer> repairScanBlocks = sgAutoRepair.add(
        new IntSetting.Builder()
            .name("repair-scan")
            .description("How many blocks ahead to check for a broken highway.")
            .defaultValue(20)
            .min(5)
            .sliderMax(64)
            .visible(autoRepairSwap::get)
            .build()
    );

    private final Setting<Integer> repairCheckInterval = sgAutoRepair.add(
        new IntSetting.Builder()
            .name("repair-check-interval")
            .description("How often to re-scan the highway ahead for breaks.")
            .defaultValue(10)
            .min(1)
            .sliderMax(40)
            .visible(autoRepairSwap::get)
            .build()
    );

    private final Setting<Boolean> repairToleratesBounce = sgAutoRepair.add(
        new BoolSetting.Builder()
            .name("tolerate-bounce")
            .description("Ignores bounce altitude changes, so they aren't read as a broken highway.")
            .defaultValue(true)
            .visible(autoRepairSwap::get)
            .build()
    );

    private final Setting<Double> handoffLandingDelay = sgAutoRepair.add(
        new DoubleSetting.Builder()
            .name("landing-delay")
            .description("Seconds to hold still and land before handing over to Highway Builder.")
            .defaultValue(5)
            .min(0)
            .sliderMax(20)
            .visible(autoRepairSwap::get)
            .build()
    );

    private final Setting<Boolean> bounceAutoJump = sgBounce.add(
        new BoolSetting.Builder()
            .name("auto-jump")
            .description("Automatically jumps to keep the elytra bounce going.")
            .defaultValue(true)
            .visible(this::bounces)
            .build()
    );

    private final Setting<Boolean> bounceLockPitch = sgBounce.add(
        new BoolSetting.Builder()
            .name("pitch-lock")
            .description("Whether to lock your pitch angle while bouncing.")
            .defaultValue(true)
            .visible(this::bounces)
            .build()
    );

    private final Setting<Double> bouncePitch = sgBounce.add(
        new DoubleSetting.Builder()
            .name("pitch")
            .description("The pitch angle to look at while bouncing.")
            .defaultValue(85)
            .range(0, 90)
            .sliderRange(0, 90)
            .visible(() -> bounces() && bounceLockPitch.get())
            .build()
    );

    private final Setting<Boolean> bounceRestart = sgBounce.add(
        new BoolSetting.Builder()
            .name("restart")
            .description("Unequips and re-equips the elytra to restart flight after a rubberband.")
            .defaultValue(true)
            .visible(this::bounces)
            .build()
    );

    private final Setting<Integer> bounceRestartDelay = sgBounce.add(
        new IntSetting.Builder()
            .name("restart-delay")
            .description("Ticks to keep the elytra off before re-equipping and taking off again.")
            .defaultValue(10)
            .min(0)
            .sliderRange(0, 20)
            .visible(() -> bounces() && bounceRestart.get())
            .build()
    );

    private final Setting<Boolean> bounceManualTakeoff = sgBounce.add(
        new BoolSetting.Builder()
            .name("manual-takeoff")
            .description("Does not automatically take off; you still have to jump to start gliding.")
            .defaultValue(false)
            .visible(this::bounces)
            .build()
    );

    private static final int OBSTACLE_WAIT_TICKS = 10;
    private static final int BOUNCE_Y_TOLERANCE = 2;
    // How far past a gap the highway has to go on for the gap to count as damage rather than the end.
    private static final int REPAIR_GAP_SCAN = 32;

    private TravelState     travelState = TravelState.FORWARD;
    private TravelDirection activeDir   = TravelDirection.POS_Z;
    private float           hwYaw       = 0f;
    private int             fwdX        = 0;
    private int             fwdZ        = 1;

    private final Deque<BlockPos> path = new ArrayDeque<>();

    private int     backupTicks       = 0;
    private Vec3   prevPos           = Vec3.ZERO;
    private int     noMoveTicks       = 0;
    private int     obstacleWaitTicks = 0;
    private int     repairCheckTicks  = 0;
    private int     handoffTicks       = -1;
    private boolean bounceRubberbanded  = false;
    private int     bounceRestartTicks  = 0;
    private double  bouncePrevFov       = 0;
    private int     stashedElytraSlot   = -1;
    private int     baseFeetY           = Integer.MIN_VALUE;
    private boolean handoffToBuilder    = true;

    private record TripSettings(TravelDirection direction, StopAtEnd stopAtEnd, boolean repair) {}

    // The user's settings while a coordinated trip replaces them.
    private TripSettings tripSettings;
    private boolean reachedEnd;
    // What Auto read from the floor at the start, so the end of the pave does not turn it into Dug.
    private StopAtEnd floorPart = StopAtEnd.AUTO;

    private static final int END_MAX_SCAN = 12;
    // The last rows of a tunnel are ragged and can stop the player a few blocks before the solid wall.
    private static final int DUG_END_MIN_SCAN = 8;
    // Has to outrange the navigator, which turns away from the end wall long before END_MAX_SCAN.
    private static final int FLY_END_SCAN = 64;
    // Steps to fly straight on towards an end still too far away to stop for, 0 for none.
    private int endApproachSteps;
    private static final int END_LANDING_TICKS = 40;

    // Fly mode: Elytra Route's navigator dodges obstacles, VolytraFly or ElytraFly does the flying.
    private static final double FLY_LANE_LOOKAHEAD = 12.0;
    private static final int FLY_GOAL_DISTANCE = 100_000;
    private static final int FLY_GOAL_STEP = 10_000;
    // Climbs a little past the level so slow sinking doesn't drop it straight back below.
    private static final double HOLD_Y_OVERSHOOT = 0.25;
    private static final int FLY_FLOOR_SEARCH = 8;
    private static final int HANDOFF_MAX_AIR_TICKS = 200;
    private int handoffAirTicks;
    // Fast flight outruns chunk loading, so a suspected end is held still and re-checked before it counts.
    private static final int END_CONFIRM_TICKS = 40;
    private static final int END_CONFIRM_MAX_TICKS = 200;
    private static final double WASP_HOLD_FALL_SPEED = 0.5;
    private static final int WASP_HOLD_FLOOR_DEPTH = 64;
    private int endConfirmTicks = -1;
    private int endPresentTicks;
    // A lane gap that runs into unloaded chunks is held like a suspected end until the scan resolves.
    private int gapWaitTicks = -1;
    private RepairScan waitRepairScan;
    enum RepairScan { BROKEN, UNLOADED, NONE }
    enum GapWait { HANDOFF, WAIT, STOP }
    enum EndCheck { PRESENT, UNLOADED, CONTINUES }
    private BlockPos suspectedEnd;
    // Found highway ends, as map crosses until the game closes.
    private static final Map<ResourceKey<Level>, List<int[]>> REACHED_ENDS = new HashMap<>();
    private static final Color XAERO_COLOR = new Color(255, 170, 0);
    private final ElytraNavigator.Config navConfig = new ElytraNavigator.Config();
    private final FlyTerrain flyTerrain = new FlyTerrain();
    private final ElytraNavigator navigator = new ElytraNavigator(flyTerrain, navConfig);
    private double laneX0, laneZ0;
    // Hold-Y hysteresis: climb from one block below the level back up to it, sink from one block above.
    private boolean flyClimbing, flySinking;
    // Cleared whenever another method is selected, so switching to Fly later sets up floor and lane first.
    private boolean flyInitialized;
    private TravelMethod activeMethod;
    // The lane sits on the highway's centre line once found; until then it is retried every second.
    private boolean laneCentered;
    private int laneCenterTicks;
    private static final int LANE_SEARCH_WIDTH = 4;
    private static final int LANE_CHECK_STEPS = 3;
    // A railing (with a block above it) can put the feet up to two blocks above the highway.
    private static final int LANE_DROP_SEARCH = 2;
    private static final double LANE_CENTER_TOLERANCE = 0.3;
    // Without a centre line found, takeoff waits this long before going ahead from where the player stands.
    private static final int LANE_CENTER_WAIT_TICKS = 40;
    private int laneCenterWaitTicks;
    private static final int LANE_WALK_TICKS = 100;
    private int laneWalkTicks;
    private boolean flyJumped;
    private static final double FLY_FALL_GLIDE_DISTANCE = 2.0;
    // Elytra swaps leave the chest slot empty or on a chestplate for a moment.
    private static final int NO_ELYTRA_TICKS = 40;
    private static final int EQUIP_ELYTRA_TICKS = 10;
    private int noElytraTicks;
    private Item replacedChestplate;

    private static final Map<String, Object> VOLYTRA_SETTINGS = Map.of(
        "endless-elytra", true, "only-on-when-hovering", false,
        "auto-pilot", false, "minimum-height", -128.0, "autohighway", false, "autonav", false,
        "bypass-mode", false, "building-mode", false, "exploration", false, "overdrive", false);
    private final Map<Setting<?>, Object> volytraSaved = new LinkedHashMap<>();
    // VolytraFly lets go of every key it did not press itself, so its auto-pilot flies forward and Traveler sets the climb.
    private Setting<Boolean> volytraForward;
    private int volytraVertical;
    private static final double VOLYTRA_CLIMB = 0.5;
    private final Map<Module, Boolean> activeBeforeFlight = new LinkedHashMap<>();

    public HighwayTraveler() {
        super(THMAddon.MAIN, "highway-traveler",
            "Travels along anarchy highways with smart BFS obstacle avoidance.");
    }

    /** Travels along the player's yaw to the end the THM profile works on, repairing pave on the way. {@link #endTrip} restores the settings. */
    public void startTrip() {
        if (tripSettings == null) tripSettings = new TripSettings(dirSetting.get(), stopAtEnd.get(), autoRepairSwap.get());
        dirSetting.set(TravelDirection.AUTO);
        stopAtEnd.set(StopAtEnd.AUTO);
        if (stopPart() == StopAtEnd.PAVE) autoRepairSwap.set(true);
        if (isActive()) toggle();
        toggle();
    }

    public void endTrip() {
        if (tripSettings == null) return;
        dirSetting.set(tripSettings.direction());
        stopAtEnd.set(tripSettings.stopAtEnd());
        autoRepairSwap.set(tripSettings.repair());
        tripSettings = null;
    }

    /** The end to stop at, with Auto resolved; stays Auto until the highway floor is known. */
    private StopAtEnd stopPart() {
        if (stopAtEnd.get() != StopAtEnd.AUTO) return stopAtEnd.get();
        THMSystem.Mode mode = THMSystem.get().getMode();
        if (mode == THMSystem.Mode.None && floorPart == StopAtEnd.AUTO && baseFeetY != Integer.MIN_VALUE) {
            boolean paved = checkEnd(mc.player.getBlockX() - fwdX, mc.player.getBlockZ() - fwdZ, fwdX, fwdZ, 3,
                mc.level::hasChunk, (x, z) -> !isPaveFloor(x, z)) == EndCheck.CONTINUES;
            floorPart = paved ? StopAtEnd.PAVE : StopAtEnd.DUG;
        }
        return autoPart(mode, floorPart);
    }

    static StopAtEnd autoPart(THMSystem.Mode mode, StopAtEnd floorPart) {
        return switch (mode) {
            case HighwayBuilding -> StopAtEnd.PAVE;
            case HighwayDigging -> StopAtEnd.DUG;
            case None -> floorPart;
        };
    }

    public boolean reachedEnd() {
        return reachedEnd;
    }

    private final Setting<Boolean> xaeroPath = sgGeneral.add(new BoolSetting.Builder()
        .name("xaero-path")
        .description("Draw the travelled highway and found ends on XaeroPlus maps.")
        .defaultValue(false)
        .visible(() -> XaeroMap.LOADED)
        .onChanged(value -> updateXaero())
        .build()
    );

    private void updateXaero() {
        if (!XaeroMap.LOADED) return;
        XaeroMap.set("THMTraveler", xaeroPath.get() && (isActive() || !REACHED_ENDS.isEmpty()), dimension -> {
            var segments = new ArrayList<int[]>(REACHED_ENDS.getOrDefault(dimension, List.of()));
            if (isActive() && mc.player != null && mc.level != null && dimension == mc.level.dimension()) {
                HorizontalDirection direction = HorizontalDirection.get(hwYaw);
                int x = mc.player.getBlockX(), z = mc.player.getBlockZ();
                int toX = suspectedEnd != null ? suspectedEnd.getX() : x + direction.offsetX * 100_000;
                int toZ = suspectedEnd != null ? suspectedEnd.getZ() : z + direction.offsetZ * 100_000;
                segments.add(new int[] {x, z, toX, toZ});
            }
            return segments;
        }, dimension -> XAERO_COLOR);
    }

    @Override
    public void onActivate() {
        updateXaero();
        reachedEnd = false;
        if (mc.player == null) return;

        applyDirectionSetting();

        travelState = TravelState.FORWARD;
        path.clear();
        noMoveTicks        = 0;
        backupTicks        = 0;
        obstacleWaitTicks  = 0;
        repairCheckTicks   = 0;
        handoffTicks       = -1;
        endConfirmTicks    = -1;
        gapWaitTicks       = -1;
        suspectedEnd       = null;
        bounceRubberbanded = false;
        bounceRestartTicks = bounceRestartDelay.get();
        stashedElytraSlot  = -1;
        baseFeetY          = Integer.MIN_VALUE;
        floorPart          = StopAtEnd.AUTO;
        handoffToBuilder   = true;
        bouncePrevFov      = mc.options.fovEffectScale().get();
        prevPos     = new Vec3(mc.player.getX(), mc.player.getY(), mc.player.getZ());
        flyInitialized = false;
        flyJumped = false;

        noElytraTicks = 0;
        activeMethod = method();
        if (activeMethod != methodSetting.get()) warning("VolytraFly is not installed. Bouncing instead.");
        if (flies() && !initFly()) return;

        if (bounces()) bounceRecast(mc.player);

        info("Heading " + activeDir.label + " (yaw " + (int) hwYaw + ")");
    }

    /** Sets up Fly mode from the current position; false (and module off) without a flight module or a floor below. */
    private boolean initFly() {
        if (!(method() == TravelMethod.VOLYTRA ? startVolytra() : startElytraFly())) {
            toggle();
            return false;
        }
        baseFeetY = findFloorFeetY(mc.player);
        if (baseFeetY == Integer.MIN_VALUE) {
            error("Fly mode: no highway floor found below you.");
            toggle();
            return false;
        }
        laneX0 = mc.player.getBlockX() + 0.5;
        laneZ0 = mc.player.getBlockZ() + 0.5;
        laneCentered = centerLaneOnHighway();
        laneCenterTicks = 0;
        laneCenterWaitTicks = 0;
        laneWalkTicks = 0;
        flyJumped = false;
        flyClimbing = false;
        flySinking = false;
        navigator.reset();
        flyInitialized = true;
        return true;
    }

    /**
     * Moves the Fly lane onto the highway's centre line: the nearest sideways offset from the current lane whose
     * cross-sections pass Highway Builder's own check (width, floor, cleared space), either just ahead or just behind,
     * so a gap right in front still leaves the intact highway behind to centre on. Also tries up to two blocks lower,
     * since standing on a railing puts the feet above the highway; the match sets the highway's walking height.
     * False when none is found nearby.
     */
    private boolean centerLaneOnHighway() {
        HighwayBuilderTHM builder = Modules.get().get(HighwayBuilderTHM.class);
        if (builder == null || mc.player == null) return false;

        HorizontalDirection travelDir = HorizontalDirection.get(hwYaw);
        HorizontalDirection lateral = travelDir.rotateLeftSkipOne();
        BlockPos base = lanePointAtPlayer();
        // Offsets 0, -1, 1, -2, 2, ...: the closest centre line wins.
        for (int i = 0; i <= LANE_SEARCH_WIDTH * 2; i++) {
            int off = (i + 1) / 2 * (i % 2 == 1 ? -1 : 1);
            for (int dy = 0; dy >= -LANE_DROP_SEARCH; dy--) {
                BlockPos candidate = base.offset(lateral.offsetX * off, dy, lateral.offsetZ * off);
                if (builder.sectionsHealthy(travelDir, candidate, 1, LANE_CHECK_STEPS)
                    || builder.sectionsHealthy(travelDir, candidate, -LANE_CHECK_STEPS, -1)) {
                    laneX0 = candidate.getX() + 0.5;
                    laneZ0 = candidate.getZ() + 0.5;
                    baseFeetY = candidate.getY();
                    return true;
                }
            }
        }
        return false;
    }

    /** The lane point level with the player, at the highway's walking height. */
    private BlockPos lanePointAtPlayer() {
        double len = Math.hypot(fwdX, fwdZ);
        double dirX = fwdX / len, dirZ = fwdZ / len;
        double along = (mc.player.getX() - laneX0) * dirX + (mc.player.getZ() - laneZ0) * dirZ;
        return BlockPos.containing(laneX0 + dirX * along, baseFeetY, laneZ0 + dirZ * along);
    }

    private TravelMethod method() {
        TravelMethod method = methodSetting.get();
        return method == TravelMethod.VOLYTRA && volytraFly() == null ? TravelMethod.BOUNCE : method;
    }

    private boolean bounces() {
        return method() == TravelMethod.BOUNCE;
    }

    private boolean flies() {
        return method() == TravelMethod.FLY || method() == TravelMethod.VOLYTRA;
    }

    /** The optional VolytraFly addon's module, or null. */
    private static Module volytraFly() {
        return Modules.get().get("volytra-fly");
    }

    private static boolean wearsElytra(LocalPlayer p) {
        return LivingEntity.canGlideUsing(p.getItemBySlot(EquipmentSlot.CHEST), EquipmentSlot.CHEST);
    }

    /** Turns VolytraFly on with the settings Traveler needs; {@link #stopFlight()} puts everything back. */
    @SuppressWarnings("unchecked")
    private boolean startVolytra() {
        setForFlight(Modules.get().get(ElytraFly.class), false);
        Module volytra = volytraFly();
        VOLYTRA_SETTINGS.forEach((name, value) -> {
            Setting<?> setting = volytra.settings.get(name);
            // Older VolytraFly versions lack some of these.
            if (setting == null || !value.getClass().isInstance(setting.get())) return;
            volytraSaved.putIfAbsent(setting, setting.get());
            setUnchecked(setting, value);
        });
        volytraForward = (Setting<Boolean>) volytra.settings.get("auto-pilot");
        setForFlight(volytra, true);
        return true;
    }

    private void setForFlight(Module module, boolean active) {
        if (module == null || module.isActive() == active) return;
        activeBeforeFlight.putIfAbsent(module, module.isActive());
        module.toggle();
    }

    private void stopFlight() {
        volytraForward = null;
        volytraVertical = 0;
        // Off before on, so the two flight modules never run together.
        activeBeforeFlight.forEach((module, active) -> { if (!active) module.disable(); });
        activeBeforeFlight.forEach((module, active) -> { if (active) module.enable(); });
        activeBeforeFlight.clear();
        volytraSaved.forEach(HighwayTraveler::setUnchecked);
        volytraSaved.clear();
    }

    @SuppressWarnings("unchecked")
    private static void setUnchecked(Setting<?> setting, Object value) {
        ((Setting<Object>) setting).set(value);
    }

    private boolean startElytraFly() {
        ElytraFly elytraFly = Modules.get().get(ElytraFly.class);
        ElytraFlightModes mode = elytraFly.flightMode.get();
        if (mode != ElytraFlightModes.Vanilla && mode != ElytraFlightModes.Packet) {
            error("Fly mode needs Elytra Fly in Vanilla or Packet mode.");
            return false;
        }
        if (elytraFly.autoPilot.get()) {
            error("Fly mode: disable Elytra Fly auto-pilot.");
            return false;
        }
        if (volytraFly() != null) setForFlight(volytraFly(), false);
        setForFlight(elytraFly, true);
        return true;
    }

    /** Walking height of the highway: the player's own block on the ground, else the first solid block below. */
    private int findFloorFeetY(LocalPlayer p) {
        if (p.onGround()) return p.getBlockY();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(p.getBlockX(), p.getBlockY(), p.getBlockZ());
        for (int i = 0; i < FLY_FLOOR_SEARCH; i++) {
            pos.move(0, -1, 0);
            if (solid(pos)) return pos.getY() + 1;
        }
        return Integer.MIN_VALUE;
    }

    @Override
    public void onDeactivate() {
        releaseAll();
        mc.options.keyJump.setDown(false);
        mc.options.keyShift.setDown(false);
        stopFlight();
        bounceRubberbanded = false;
        handoffTicks = -1;
        endConfirmTicks = -1;
        gapWaitTicks = -1;
        // If the module gets toggled off mid unequip-recast, don't leave the elytra sitting
        // unworn in the player's inventory - put it straight back on.
        if (stashedElytraSlot != -1) reequipElytra();
        if (mc.player != null) {
            restoreChestplate(mc.player);
            mc.player.setXRot(0);
            if (bouncePrevFov != 0 && !sprintSetting.get()) mc.options.fovEffectScale().set(bouncePrevFov);
        }
    }

    @Override
    public String getInfoString() {
        return activeDir != null ? activeDir.name() : "?";
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.level == null) return;
        LocalPlayer p = mc.player;

        if (method() != activeMethod) {
            activeMethod = method();
            flyInitialized = false;
            stopFlight();
            // Bounce holds jump and may have the elytra stashed.
            climb(0);
            bounceRubberbanded = false;
            if (stashedElytraSlot != -1) reequipElytra();
        }

        noElytraTicks = wearsElytra(p) ? 0 : noElytraTicks + 1;
        // Not at once: VolytraFly may be in the middle of its own swap.
        if (activeMethod != TravelMethod.WALK && stashedElytraSlot == -1 && noElytraTicks % EQUIP_ELYTRA_TICKS == EQUIP_ELYTRA_TICKS - 1) {
            equipElytra(p);
        }

        if (handoffTicks >= 0) {
            tickAwaitingHandoff(p);
            return;
        }

        // Before the end scan, so the repair check can tell a gap from the end right after switching to Fly.
        if (flies() && !flyInitialized && !initFly()) return;

        if (endConfirmTicks >= 0) {
            if (stopAtEnd.get() != StopAtEnd.OFF) {
                tickEndConfirm(p);
                return;
            }
            endConfirmTicks = -1;
            suspectedEnd = null;
        }

        if (gapWaitTicks >= 0 && stopPart() == StopAtEnd.PAVE) {
            tickGapWait(p);
            return;
        }
        gapWaitTicks = -1;

        endApproachSteps = 0;
        if (stopAtEnd.get() != StopAtEnd.OFF && travelState != TravelState.BACKUP) {
            BlockPos end = findHighwayEnd(p);
            if (end != null) {
                suspectedEnd = end;
                endConfirmTicks = 0;
                endPresentTicks = 0;
                tickEndConfirm(p);
                return;
            }
        }

        if (autoRepairSwap.get() && ++repairCheckTicks >= repairCheckInterval.get()) {
            repairCheckTicks = 0;
            if (scanForRepair(Integer.MIN_VALUE, repairScanBlocks.get()) == RepairScan.BROKEN) {
                beginHandoffWait(p);
                return;
            }
        }

        if (flies()) {
            tickFly(p);
            return;
        }

        if (travelState != TravelState.PATH_FOLLOW) {
            p.setYRot(hwYaw);
        }

        Vec3 pos = new Vec3(p.getX(), p.getY(), p.getZ());
        noMoveTicks = pos.subtract(prevPos).lengthSqr() < 1e-4 ? noMoveTicks + 1 : 0;
        prevPos     = pos;

        if (noMoveTicks > 25 && travelState != TravelState.BACKUP && travelState != TravelState.STOPPED) {
            beginBackup();
            return;
        }

        switch (travelState) {
            case FORWARD     -> tickForward(p);
            case STOPPED     -> tickStopped(p);
            case PATH_FOLLOW -> tickPathFollow(p);
            case BACKUP      -> tickBackup(p);
        }

        if (holding()) return;
        if (method() == TravelMethod.WASP && !p.isFallFlying() && wearsElytra(p)
            && (travelState == TravelState.FORWARD || travelState == TravelState.PATH_FOLLOW)) takeOff(p);
        if (sprintSetting.get() && travelState != TravelState.BACKUP && travelState != TravelState.STOPPED) {
            p.setSprinting(true);
        }

        // Bounce owns pitch (needs to dive to build speed) while it's active; otherwise keep it level.
        if (!bounces()) p.setXRot(0);
    }

    /**
     * Auto elytra bounce, ported from Elytra Fly's Bounce mode (same recast-on-rubberband
     * mechanics) so traveling doesn't depend on that module being separately active. Traveler
     * already owns yaw/forward-key steering itself, so (unlike Elytra Fly's Bounce) this only
     * drives takeoff, pitch and the rubberband recast — not direction or movement keys.
     */
    @EventHandler
    private void onBouncePostTick(TickEvent.Post event) {
        if (!bounces() || mc.player == null || holding()) return;
        LocalPlayer p = mc.player;

        if (mc.options.keyJump.isDown() && !p.isFallFlying() && !bounceManualTakeoff.get()) {
            mc.getConnection().send(new ServerboundPlayerCommandPacket(p, ServerboundPlayerCommandPacket.Action.START_FALL_FLYING));
        }

        if (!bounceConditionsMet(p)) return;

        if (!bounceRubberbanded) {
            if (bouncePrevFov != 0 && !sprintSetting.get()) mc.options.fovEffectScale().set(0.0);
            if (bounceAutoJump.get()) mc.options.keyJump.setDown(true);
            if (bounceLockPitch.get()) p.setXRot(bouncePitch.get().floatValue());
        }

        if (!sprintSetting.get()) {
            if (p.isFallFlying()) p.setSprinting(p.onGround());
            else p.setSprinting(true);
        }

        if (bounceRubberbanded && bounceRestart.get()) {
            if (bounceRestartTicks > 0) {
                bounceRestartTicks--;
            } else {
                reequipElytra();
                mc.getConnection().send(new ServerboundPlayerCommandPacket(p, ServerboundPlayerCommandPacket.Action.START_FALL_FLYING));
                bounceRubberbanded = false;
                bounceRestartTicks = bounceRestartDelay.get();
            }
        }
    }

    @EventHandler
    private void onBouncePreTick(TickEvent.Pre event) {
        if (!bounces() || mc.player == null || holding()) return;
        if (bounceConditionsMet(mc.player) && sprintSetting.get()) mc.player.setSprinting(true);
    }

    @EventHandler
    private void onBouncePacketReceive(PacketEvent.Receive event) {
        if (!bounces() || mc.player == null || holding()) return;
        if (event.packet instanceof ClientboundPlayerPositionPacket) {
            bounceRubberbanded = true;
            mc.player.stopFallFlying();
            // A plain stopGliding() call is client-side only and sometimes doesn't actually clear
            // the server's flying state, leaving the bounce stuck mid-air unable to restart.
            // Physically unequipping the elytra forces a real stop; re-equipping (see
            // onBouncePostTick's restart block) after restart-delay ticks is guaranteed clean.
            if (bounceRestart.get()) forceUnequipElytra();
        }
    }

    @EventHandler
    private void onBouncePacketSend(PacketEvent.Send event) {
        if (!bounces() || mc.player == null || holding() || sprintSetting.get()) return;
        if (event.packet instanceof ServerboundPlayerCommandPacket cmd && cmd.getAction() == ServerboundPlayerCommandPacket.Action.START_FALL_FLYING) {
            mc.player.setSprinting(true);
        }
    }

    /**
     * Handles PlayerMoveEvent to apply strict Wasp vector calculations.
     *
     * @param event The player move event.
     */
    @EventHandler(priority = EventPriority.LOW)
    private void onPlayerMove(PlayerMoveEvent event) {
        if (mc.player == null) return;
        // After VolytraFly has set its own movement.
        if (volytraForward != null && volytraVertical != 0 && mc.player.isFallFlying()) {
            ((IVec3) event.movement).meteor$set(event.movement.x, volytraVertical * VOLYTRA_CLIMB, event.movement.z);
        }
        boolean wasp = method() == TravelMethod.WASP;
        // Bounce glides too, so it needs the same brake.
        if (holding() && (wasp || mc.player.isFallFlying())) {
            // Vanilla glide keeps its own velocity past the end, also after touchdown; stop, and sink only onto a floor.
            Vec3 vel = mc.player.getDeltaMovement();
            mc.player.setDeltaMovement(0, vel.y, 0);
            if (!wasp || !mc.player.isFallFlying()) {
                ((IVec3) event.movement).meteor$set(0, event.movement.y, 0);
                return;
            }
            BlockPos feet = mc.player.blockPosition();
            double landingY = landingSurfaceY(feet);
            double descent = holdDescent(waspFallSpeed.get(), mc.player.getY(), baseFeetY, landingY);
            ((IVec3) event.movement).meteor$set(0, -descent, 0);
            return;
        }
        if (!wasp || !mc.player.isFallFlying() || travelState == TravelState.STOPPED || travelState == TravelState.BACKUP) return;

        float yaw = travelState == TravelState.PATH_FOLLOW ? mc.player.getYRot() : hwYaw;

        double cos = Math.cos(Math.toRadians(yaw + 90));
        double sin = Math.sin(Math.toRadians(yaw + 90));

        double speed = waspHorizontalSpeed.get();
        double x = cos * speed;
        double z = sin * speed;
        double y = -waspFallSpeed.get();

        ((IVec3) event.movement).meteor$set(x, y, z);
    }

    private boolean bounceConditionsMet(LocalPlayer p) {
        BlockState blockState = p.getInBlockState();
        boolean isClimbing = blockState.is(BlockTags.CLIMBABLE) && !blockState.is(BlockTags.CAN_GLIDE_THROUGH);
        return !p.getAbilities().flying && !p.isPassenger() && !isClimbing && !p.isInWater() && !p.hasEffect(MobEffects.LEVITATION);
    }

    private boolean bounceStartGliding(LocalPlayer p) {
        for (EquipmentSlot slot : EquipmentSlot.VALUES) {
            if (LivingEntity.canGlideUsing(p.getItemBySlot(slot), slot)) {
                mc.executeIfPossible(p::startFallFlying);
                return true;
            }
        }
        return false;
    }

    private void bounceRecast(LocalPlayer p) {
        if (bounceConditionsMet(p) && bounceStartGliding(p)) {
            mc.getConnection().send(new ServerboundPlayerCommandPacket(p, ServerboundPlayerCommandPacket.Action.START_FALL_FLYING));
        }
    }

    /**
     * Stashes the worn elytra into a free inventory slot, even mid-air - a real unequip forces the
     * server to actually stop flight, unlike a client-side {@code stopGliding()} call that can leave
     * server/client flying state desynced. {@link #reequipElytra()} puts it back once
     * {@code bounceRestartTicks} elapses. No-op if there's no elytra worn, or one is already stashed.
     */
    private boolean forceUnequipElytra() {
        if (mc.player == null || stashedElytraSlot != -1) return false;

        ItemStack chest = mc.player.getItemBySlot(EquipmentSlot.CHEST);
        if (chest.isEmpty() || !LivingEntity.canGlideUsing(chest, EquipmentSlot.CHEST)) return false;

        // Hotbar+main only: empty armor/offhand slots reject an elytra.
        int emptySlot = InvUtils.find(ItemStack::isEmpty, 0, 35).slot();
        if (emptySlot == -1) return false;

        if (!swapChest(emptySlot)) return false;
        stashedElytraSlot = emptySlot;
        return true;
    }

    private void reequipElytra() {
        if (mc.player == null || stashedElytraSlot == -1) return;

        if (swapChest(stashedElytraSlot)) stashedElytraSlot = -1;
    }

    private boolean swapChest(int inventorySlot) {
        THMUtils.fakeInventoryOpen(true);
        try {
            return InventoryManager.swapChest(inventorySlot);
        } finally {
            THMUtils.fakeInventoryOpen(false);
        }
    }

    /** Puts on the least worn elytra from the inventory. */
    private void equipElytra(LocalPlayer p) {
        int best = -1, bestDurability = 0;
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = p.getInventory().getItem(slot);
            if (!LivingEntity.canGlideUsing(stack, EquipmentSlot.CHEST)) continue;
            int durability = stack.getMaxDamage() - stack.getDamageValue();
            if (best != -1 && durability <= bestDurability) continue;
            best = slot;
            bestDurability = durability;
        }
        ItemStack worn = p.getItemBySlot(EquipmentSlot.CHEST).copy();
        if (best != -1 && swapChest(best) && worn.is(ItemTags.CHEST_ARMOR)) replacedChestplate = worn.getItem();
    }

    /** Puts the chestplate {@link #equipElytra} took off back on, once landed. */
    private void restoreChestplate(LocalPlayer p) {
        if (replacedChestplate == null || !p.onGround()) return;
        if (!p.getItemBySlot(EquipmentSlot.CHEST).is(ItemTags.CHEST_ARMOR)) {
            int slot = InvUtils.find(stack -> stack.is(replacedChestplate), 0, 35).slot();
            if (slot == -1 || !swapChest(slot)) {
                warning("Could not put your chestplate back on.");
                return;
            }
        }
        replacedChestplate = null;
    }

    private void tickForward(LocalPlayer p) {
        // The end check tolerates short gaps and holes beside pave, so walking on would drop into them.
        if (stopPart() == StopAtEnd.PAVE && laneFloorMissingAhead(p)) {
            gapWaitTicks = 0;
            tickGapWait(p);
            return;
        }

        switch (detectObstacle(p)) {
            case CLEAR    -> pressFwd();
            case JUMPABLE -> {
                pressFwd();
                if (autoJumpSetting.get() && p.onGround()) p.jumpFromGround();
            }
            case WALL -> {
                if (!avoidSetting.get()) {
                    pressFwd();
                    return;
                }
                releaseAll();
                p.setSprinting(false);
                obstacleWaitTicks = 0;
                travelState = TravelState.STOPPED;
            }
        }
    }

    private void tickStopped(LocalPlayer p) {
        releaseAll();
        p.setSprinting(false);

        if (++obstacleWaitTicks < OBSTACLE_WAIT_TICKS) return;

        obstacleWaitTicks = 0;

        Deque<BlockPos> route = bfsRoute(p);
        if (route != null && !route.isEmpty()) {
            path.clear();
            path.addAll(route);
            travelState = TravelState.PATH_FOLLOW;
        } else {
            beginBackup();
        }
    }

    private static final int STEER_LOOKAHEAD = 3;

    private void tickPathFollow(LocalPlayer p) {
        Vec3 pos = new Vec3(p.getX(), p.getY(), p.getZ());

        while (!path.isEmpty()) {
            BlockPos wp = path.peek();
            double   dx = (wp.getX() + 0.5) - pos.x;
            double   dz = (wp.getZ() + 0.5) - pos.z;
            if (dx * dx + dz * dz < 0.49) path.poll();
            else break;
        }

        if (path.isEmpty()) {
            p.setYRot(hwYaw);
            travelState = TravelState.FORWARD;
            return;
        }

        BlockPos aim = null;
        int      i   = 0;
        for (BlockPos wp : path) {
            aim = wp;
            if (++i >= STEER_LOOKAHEAD) break;
        }

        double dx = (aim.getX() + 0.5) - pos.x;
        double dz = (aim.getZ() + 0.5) - pos.z;
        p.setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));

        BlockPos nextWp = path.peek();
        if (nextWp.getY() > p.blockPosition().getY() && p.onGround()) p.jumpFromGround();

        pressFwd();
    }

    private void beginBackup() {
        travelState = TravelState.BACKUP;
        backupTicks = 0;
        path.clear();
        noMoveTicks = 0;
    }

    private void tickBackup(LocalPlayer p) {
        releaseAll();
        mc.options.keyDown.setDown(true);
        if (++backupTicks >= 30) {
            mc.options.keyDown.setDown(false);
            travelState = TravelState.FORWARD;
        }
    }

    /** A gap needs repair only when the highway continues beyond it, unless stop-at-end is off. */
    private RepairScan scanForRepair(int scanFeetY, int scanBlocks) {
        HighwayBuilderTHM builder = Modules.get().get(HighwayBuilderTHM.class);
        if (builder == null || mc.player == null) return RepairScan.NONE;

        HorizontalDirection travelDir = HorizontalDirection.get(hwYaw);
        boolean fly = flies();
        if (fly && (!flyInitialized || !laneCentered)) return RepairScan.NONE;

        BlockPos origin;
        int tolerance;
        if (fly) {
            origin = lanePointAtPlayer();
            tolerance = 0;
        } else {
            int feetY = scanFeetY == Integer.MIN_VALUE ? (int) Math.round(mc.player.getY()) : scanFeetY;
            origin = new BlockPos(mc.player.getBlockX(), feetY, mc.player.getBlockZ());
            tolerance = scanFeetY == Integer.MIN_VALUE && repairToleratesBounce.get() ? BOUNCE_Y_TOLERANCE : 0;
        }

        // Paving only repairs the floor; blocks on the highway or at its ceiling are left to obstacle avoidance.
        boolean floorOnly = THMSystem.get().mode.get() == THMSystem.Mode.HighwayBuilding;
        // Unloaded rows read as air, so the scan stops where the loaded world does.
        int scan = loadedStepsAhead(builder, travelDir, origin, scanBlocks);
        int broken = builder.firstBrokenStepAhead(travelDir, origin, scan, tolerance, floorOnly);
        if (broken == -1) return scan < scanBlocks ? RepairScan.UNLOADED : RepairScan.NONE;
        if (stopAtEnd.get() == StopAtEnd.OFF) return RepairScan.BROKEN;
        int last = loadedStepsAhead(builder, travelDir, origin, broken + REPAIR_GAP_SCAN);
        if (builder.highwayContinuesAhead(travelDir, origin, broken + 1, last, tolerance, floorOnly)) {
            return RepairScan.BROKEN;
        }
        return last < broken + REPAIR_GAP_SCAN ? RepairScan.UNLOADED : RepairScan.NONE;
    }

    /** Steps ahead of {@code origin}, up to {@code max}, before the first whose builder cross-section reads an unloaded chunk. */
    private int loadedStepsAhead(HighwayBuilderTHM builder, HorizontalDirection travelDir, BlockPos origin, int max) {
        for (int step = 1; step <= max; step++) {
            if (!builder.isCrossSectionLoaded(origin, travelDir, step)) return step - 1;
        }
        return max;
    }

    private boolean holding() {
        return handoffTicks >= 0 || endConfirmTicks >= 0 || gapWaitTicks >= 0;
    }

    private void holdStill(LocalPlayer p) {
        // The bounce handlers that would re-equip it are paused while holding.
        if (stashedElytraSlot != -1) reequipElytra();
        releaseAll();
        climb(0);
        p.setSprinting(false);
        // Bounce pitch would dive while its handlers are paused.
        p.setXRot(0);
    }

    private boolean waitScanDue(int waitedTicks) {
        int interval = Math.max(1, repairCheckInterval.get());
        return waitedTicks % interval == 0 || waitedTicks + 1 >= END_CONFIRM_MAX_TICKS;
    }

    /** Broken highway goes to the builder; a gap into unloaded chunks waits up to the end-confirm cap; anything else stops. */
    static GapWait gapWaitDecision(RepairScan repairScan, boolean autoRepair, int waitedTicks) {
        if (repairScan == RepairScan.BROKEN && autoRepair) return GapWait.HANDOFF;
        return repairScan == RepairScan.UNLOADED && waitedTicks < END_CONFIRM_MAX_TICKS ? GapWait.WAIT : GapWait.STOP;
    }

    /** Holds still at a missing lane floor until the repair scan tells damage from the end. */
    private void tickGapWait(LocalPlayer p) {
        holdStill(p);
        // Not laneFloorMissingAhead: a Wasp sinking off the walking height would end the wait above the same gap.
        // Unloaded chunks stay unresolved so travel does not resume towards the same gap.
        if (!laneFloorGapAhead(p, true)) {
            gapWaitTicks = -1;
            noMoveTicks = 0;
            return;
        }

        if (waitScanDue(gapWaitTicks)) {
            waitRepairScan = scanForRepair(baseFeetY, repairScanBlocks.get());
        }
        switch (gapWaitDecision(waitRepairScan, autoRepairSwap.get(), gapWaitTicks)) {
            case WAIT -> gapWaitTicks++;
            case HANDOFF -> {
                gapWaitTicks = -1;
                beginHandoffWait(p);
            }
            case STOP -> {
                gapWaitTicks = -1;
                warning("No pave ahead in the lane. Stopping.");
                reachedEnd = waitRepairScan == RepairScan.NONE;
                handoffToBuilder = false;
                beginHandoffWait(p);
                handoffTicks = 0;
            }
        }
    }

    /** Holds still until a suspected end has stayed for {@link #END_CONFIRM_TICKS}; resumes as soon as it is gone. */
    private void tickEndConfirm(LocalPlayer p) {
        holdStill(p);

        if (!endStillOnApproach(p)) {
            endConfirmTicks = -1;
            suspectedEnd = null;
            return;
        }
        endConfirmTicks++;
        EndCheck end = checkEnd(suspectedEnd.getX(), suspectedEnd.getZ());
        switch (end) {
            case CONTINUES -> {
                endConfirmTicks = -1;
                suspectedEnd = null;
                info("The highway goes on.");
                return;
            }
            case UNLOADED -> {
                endPresentTicks = 0;
                if (endConfirmTicks >= END_CONFIRM_MAX_TICKS) stopAtUnloadedEnd(p);
                return;
            }
            case PRESENT -> {
                if (++endPresentTicks < END_CONFIRM_TICKS) return;
            }
        }

        if (endPresentTicks == END_CONFIRM_TICKS || waitScanDue(endConfirmTicks)) {
            int ahead = Math.max(0, (suspectedEnd.getX() - p.getBlockX()) * fwdX
                + (suspectedEnd.getZ() - p.getBlockZ()) * fwdZ);
            waitRepairScan = scanForRepair(suspectedEnd.getY(), Math.max(repairScanBlocks.get(), ahead + REPAIR_GAP_SCAN));
        }

        switch (gapWaitDecision(waitRepairScan, autoRepairSwap.get(), endConfirmTicks)) {
            case WAIT -> { }
            case HANDOFF -> {
                endConfirmTicks = -1;
                beginHandoffWait(p);
            }
            case STOP -> {
                if (waitRepairScan == RepairScan.UNLOADED) {
                    stopAtUnloadedEnd(p);
                } else {
                    endConfirmTicks = -1;
                    reachEnd(p, suspectedEnd);
                }
            }
        }
    }

    private void stopAtUnloadedEnd(LocalPlayer p) {
        endConfirmTicks = -1;
        suspectedEnd = null;
        handoffToBuilder = false;
        beginHandoffWait(p);
        handoffTicks = 0;
        warning("Highway continuation did not load; stopping.");
    }

    private boolean endStillOnApproach(LocalPlayer p) {
        if (suspectedEnd == null) return false;
        BlockPos from = flies() && flyInitialized ? lanePointAtPlayer() : p.blockPosition();
        int dx = suspectedEnd.getX() - from.getX(), dz = suspectedEnd.getZ() - from.getZ();
        return fwdX * dx + fwdZ * dz > 0 && Math.abs(-fwdZ * dx + fwdX * dz) <= 1;
    }

    /**
     * Broken highway detected — stop moving/bouncing and start the landing-delay countdown
     * instead of handing off immediately, so the player actually lands on the highway before
     * Highway Builder starts placing at whatever mid-air/bounce height it was interrupted at.
     */
    private void beginHandoffWait(LocalPlayer p) {
        releaseAll();
        mc.options.keyJump.setDown(false);
        p.setSprinting(false);
        p.setXRot(0);
        // Don't leave a mid-recast elytra stashed away for the whole landing-delay wait (the bounce
        // handlers that would normally resolve it are suppressed once handoffTicks >= 0) - put it
        // back on right away so the player isn't stuck bare-chested falling with no glide control.
        if (stashedElytraSlot != -1) reequipElytra();
        handoffTicks = (int) Math.round(handoffLandingDelay.get() * 20);
        handoffAirTicks = 0;
    }

    private void tickAwaitingHandoff(LocalPlayer p) {
        releaseAll();
        mc.options.keyJump.setDown(false);
        p.setSprinting(false);

        // The delay only counts on the ground; ElytraFly hovers once forward is released, so sneak down.
        boolean airborne = p.isFallFlying() || !p.onGround();
        if (airborne && handoffAirTicks++ < HANDOFF_MAX_AIR_TICKS) {
            climb(flies() && p.isFallFlying() ? -1 : 0);
            return;
        }
        climb(0);

        if (airborne && handoffToBuilder) {
            warning("Could not land on the highway; not starting the repair.");
            handoffToBuilder = false;
            handoffTicks = 0;
        }

        if (--handoffTicks > 0) return;
        handoffTicks = -1;

        if (isActive()) toggle();
        if (!handoffToBuilder) return;

        // Builder fully deactivates itself for the repair->travel handoff (so it doesn't keep
        // holding player input/movement while "paused" - see HighwayBuilderTHM's
        // travelHandoffDeactivateArmed), so it should always be inactive here. Reactivating it
        // resumes its stats session from the cached snapshot rather than starting fresh.
        HighwayBuilderTHM builder = Modules.get().get(HighwayBuilderTHM.class);
        if (builder != null) builder.startRepairForTraveler(stopAtEnd.get() != StopAtEnd.OFF);
    }

    /**
     * First block ahead where the chosen highway part ends, or null. Pave: the floor under the walking height stops
     * being obsidian for {@code end-rows} rows in a row. Dug: feet and head height are walled off across the whole lane, so a
     * lone block in the way is still routed around. Looks further ahead the faster the player moves; in flight
     * an end beyond that only sets {@link #endApproachSteps}.
     */
    private BlockPos findHighwayEnd(LocalPlayer p) {
        // Taken once on first ground contact: bounce bobs, and detours may step onto a railing.
        if (baseFeetY == Integer.MIN_VALUE && p.onGround()) baseFeetY = p.getBlockY();
        if (baseFeetY == Integer.MIN_VALUE) return null;

        Vec3 vel = p.getDeltaMovement();
        boolean dug = stopPart() == StopAtEnd.DUG;
        int minStop = dug ? DUG_END_MIN_SCAN : 2;
        int stop = Math.clamp(2 + (int) Math.ceil(Math.hypot(vel.x, vel.z) * 4), minStop, END_MAX_SCAN);
        int scan = flies() ? FLY_END_SCAN : stop;
        int x = p.getBlockX(), z = p.getBlockZ();
        if (flies()) {
            // Fly mode judges the centre line: under a railing there is no pave, which read as the end on takeoff.
            if (!laneCentered && !dug) return null;
            BlockPos lane = lanePointAtPlayer();
            x = lane.getX();
            z = lane.getZ();
        }

        for (int step = 1; step <= scan; step++) {
            int cx = x + fwdX * step, cz = z + fwdZ * step;
            if (!mc.level.hasChunk(cx >> 4, cz >> 4)) return null;

            if (checkEnd(cx, cz) != EndCheck.PRESENT) continue;
            if (step <= stop) return new BlockPos(cx, baseFeetY, cz);
            endApproachSteps = step - minStop;
            return null;
        }
        return null;
    }

    private EndCheck checkEnd(int x, int z) {
        if (stopPart() == StopAtEnd.PAVE) {
            return checkEnd(x, z, fwdX, fwdZ, endRows.get(), mc.level::hasChunk, (px, pz) -> !isPaveFloor(px, pz));
        }
        EndCheck wall = checkEnd(x, z, fwdX, fwdZ, 1, mc.level::hasChunk, this::isDugWall);
        // A blockade inside the tunnel is flown around unless the builder may clear it.
        if (wall == EndCheck.PRESENT && flies() && !autoRepairSwap.get()
            && Modules.get().get(HighwayBuilderTHM.class).highwayContinuesAhead(
                HorizontalDirection.get(hwYaw), new BlockPos(x, baseFeetY, z), 1, REPAIR_GAP_SCAN, 0)) {
            return EndCheck.CONTINUES;
        }
        return wall;
    }

    static EndCheck checkEnd(int x, int z, int forwardX, int forwardZ, int rows,
                             BiPredicate<Integer, Integer> hasChunk, BiPredicate<Integer, Integer> blocksTravel) {
        EndCheck result = EndCheck.PRESENT;
        for (int row = 0; row < rows; row++) {
            for (int lane = -1; lane <= 1; lane++) {
                int laneX = x + forwardX * row - forwardZ * lane;
                int laneZ = z + forwardZ * row + forwardX * lane;
                if (!hasChunk.test(laneX >> 4, laneZ >> 4)) {
                    result = EndCheck.UNLOADED;
                } else if (!blocksTravel.test(laneX, laneZ)) {
                    return EndCheck.CONTINUES;
                }
            }
        }
        return result;
    }

    private boolean laneFloorMissingAhead(LocalPlayer p) {
        // Off the walking height (railing, jump) the floor below is not the lane's.
        if (baseFeetY == Integer.MIN_VALUE || p.getBlockY() != baseFeetY) return false;
        return laneFloorGapAhead(p, false);
    }

    /** Two blocks: releasing forward still slides the player about a third of a block. */
    private boolean laneFloorGapAhead(LocalPlayer p, boolean unloadedCounts) {
        for (int step = 1; step <= 2; step++) {
            int x = p.getBlockX() + fwdX * step, z = p.getBlockZ() + fwdZ * step;
            if (!mc.level.hasChunk(x >> 4, z >> 4)) {
                if (unloadedCounts) return true;
                continue;
            }
            if (!isPaveFloor(x, z)) return true;
        }
        return false;
    }

    private boolean isPaveFloor(int x, int z) {
        return isPaveBlock(mc.level.getBlockState(new BlockPos(x, baseFeetY - 1, z)));
    }

    private boolean isPaveBlock(BlockState state) {
        return state.is(Blocks.OBSIDIAN) || state.is(Blocks.CRYING_OBSIDIAN);
    }

    private boolean isRoadSurface(BlockState state) {
        return isPaveBlock(state) || stopPart() == StopAtEnd.DUG && state.is(Blocks.NETHERRACK);
    }

    private boolean isDugWall(int x, int z) {
        // Fluids count: lava often stands at the end of a tunnel.
        return flyTerrain.blocked(x, baseFeetY, z) && flyTerrain.blocked(x, baseFeetY + 1, z);
    }

    private void reachEnd(LocalPlayer p, BlockPos end) {
        reachedEnd = true;
        var ends = REACHED_ENDS.computeIfAbsent(p.level().dimension(), dimension -> new ArrayList<>());
        ends.add(new int[] {end.getX() - 20, end.getZ() - 20, end.getX() + 20, end.getZ() + 20});
        ends.add(new int[] {end.getX() - 20, end.getZ() + 20, end.getX() + 20, end.getZ() - 20});
        String part = stopPart() == StopAtEnd.PAVE ? "paved" : "dug";
        info("Reached the end of the %s highway at %d %d %d.", part, end.getX(), end.getY(), end.getZ());
        handoffToBuilder = false;
        beginHandoffWait(p);
        // Only wait to land when actually in the air; on foot stop right away.
        handoffTicks = p.onGround() && !p.isFallFlying() ? 0 : END_LANDING_TICKS;
    }

    private void tickFly(LocalPlayer p) {
        p.setXRot(0);

        if (!laneCentered && ++laneCenterTicks >= 20) {
            laneCenterTicks = 0;
            laneCentered = centerLaneOnHighway();
        }

        if (!p.isFallFlying()) {
            releaseAll();
            climb(0);
            if (!wearsElytra(p)) {
                if (noElytraTicks < NO_ELYTRA_TICKS) return;
                // Vanilla stops gliding at one durability left.
                error(InvUtils.find(stack -> stack.has(DataComponents.GLIDER)).found()
                    ? "Your elytras are worn out. Mend one first." : "No elytra found in your inventory.");
                toggle();
                return;
            }
            if (p.onGround()) {
                // Like Highway Builder, walk onto the centre line first, then take off from there.
                flyJumped = false;
                if (walkToLaneCenter(p)) return;
            }
            takeOff(p);
            return;
        }

        navConfig.preferredY = flyHoldY.get() ? flyYLevel.get() : baseFeetY + 1;
        navConfig.minY = mc.level.getMinY();
        navConfig.maxY = mc.level.getMaxY();
        navConfig.range = 64;
        navConfig.lookahead = 16.0;

        var box = p.getBoundingBox();
        double cx = (box.minX + box.maxX) * 0.5, cy = (box.minY + box.maxY) * 0.5, cz = (box.minZ + box.maxZ) * 0.5;
        Vec3 vel = p.getDeltaMovement();
        double len = Math.hypot(fwdX, fwdZ);
        double dirX = fwdX / len, dirZ = fwdZ / len;
        // The goal moves ahead in coarse steps, so it stays FLY_GOAL_DISTANCE ahead without changing every tick.
        double progress = Math.max(0.0, (cx - laneX0) * dirX + (cz - laneZ0) * dirZ);
        double goalAlong = Math.floor(progress / FLY_GOAL_STEP) * FLY_GOAL_STEP + FLY_GOAL_DISTANCE;
        int goalX = (int) Math.round(laneX0 + dirX * goalAlong);
        int goalZ = (int) Math.round(laneZ0 + dirZ * goalAlong);

        ElytraNavigator.Steer steer = straightToEnd(cx, cy, cz);
        if (steer == null) steer = navigator.update(cx, cy, cz, vel.x, vel.z, goalX, goalZ, 2.0);
        if (steer.mode() == ElytraNavigator.Mode.FAILED) {
            warning("Fly mode: no way around the obstacle. Landing.");
            handoffToBuilder = false;
            beginHandoffWait(p);
            handoffTicks = END_LANDING_TICKS;
            return;
        }

        double tx = steer.x(), tz = steer.z();
        if (steer.mode() == ElytraNavigator.Mode.DIRECT) {
            // Straight flight aims back onto the highway lane, so detours don't leave the player beside it.
            // The navigator only checked its own target, so the lane point is used only when the way there is open.
            double along = (cx - laneX0) * dirX + (cz - laneZ0) * dirZ + FLY_LANE_LOOKAHEAD;
            double lx = laneX0 + dirX * along, lz = laneZ0 + dirZ * along;
            if (ElytraPathPlanner.lineClear(flyTerrain, cx, cy, cz, lx, cy, lz, navConfig.radius)) {
                tx = lx;
                tz = lz;
            }
        }

        p.setYRot((float) Math.toDegrees(Math.atan2(-(tx - cx), tz - cz)));
        pressFwd();
        // Detours keep the navigator's own climbing; straight flight holds the configured level.
        int vertical = flyHoldY.get() && steer.mode() == ElytraNavigator.Mode.DIRECT
            ? holdYVertical(p.getY(), flyYLevel.get())
            : steer.vertical();
        climb(vertical);
    }

    /** Along the lane up to where the end is stopped for, or null without an end ahead or with something in the way. */
    private ElytraNavigator.Steer straightToEnd(double cx, double cy, double cz) {
        if (endApproachSteps == 0) return null;
        BlockPos lane = lanePointAtPlayer();
        double x = lane.getX() + 0.5 + fwdX * endApproachSteps, z = lane.getZ() + 0.5 + fwdZ * endApproachSteps;
        return ElytraPathPlanner.lineClear(flyTerrain, cx, cy, cz, x, cy, z, navConfig.radius)
            ? new ElytraNavigator.Steer(ElytraNavigator.Mode.DIRECT, x, cy, z, 0) : null;
    }

    /** +1 climb, -1 sink, 0 hold. */
    private void climb(int vertical) {
        mc.options.keyJump.setDown(vertical > 0);
        mc.options.keyShift.setDown(vertical < 0);
        volytraVertical = vertical;
    }

    /** Jumps and opens the elytra once the player falls again. */
    private void takeOff(LocalPlayer p) {
        if (p.onGround()) {
            if (p.getDeltaMovement().y <= 0) p.jumpFromGround();
            flyJumped = true;
        } else if ((flyJumped || p.fallDistance > FLY_FALL_GLIDE_DISTANCE) && p.getDeltaMovement().y < 0) {
            // Not on stepping down from a railing on the way to the centre, only after the takeoff jump or a real fall.
            mc.getConnection().send(new ServerboundPlayerCommandPacket(p, ServerboundPlayerCommandPacket.Action.START_FALL_FLYING));
            p.startFallFlying();
        }
    }

    /**
     * Walks sideways onto the lane's centre line, stepping off a railing if needed. True while still walking; false
     * once centred, when no centre line has been found within {@link #LANE_CENTER_WAIT_TICKS}, or when the walk takes
     * longer than {@link #LANE_WALK_TICKS} (e.g. blocked by the railing from outside), so takeoff goes on.
     */
    private boolean walkToLaneCenter(LocalPlayer p) {
        if (!laneCentered) return ++laneCenterWaitTicks < LANE_CENTER_WAIT_TICKS;
        if (++laneWalkTicks >= LANE_WALK_TICKS) {
            releaseAll();
            return false;
        }

        BlockPos lane = lanePointAtPlayer();
        double dx = lane.getX() + 0.5 - p.getX(), dz = lane.getZ() + 0.5 - p.getZ();
        if (dx * dx + dz * dz <= LANE_CENTER_TOLERANCE * LANE_CENTER_TOLERANCE) {
            releaseAll();
            return false;
        }
        p.setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
        pressFwd();
        return true;
    }

    /** +1 climb, -1 sink, 0 hold: climbs as soon as the feet are below the level (block Y 121 for 122) until slightly above it. */
    private int holdYVertical(double feetY, int level) {
        if (feetY < level) flyClimbing = true;
        else if (feetY >= level + HOLD_Y_OVERSHOOT) flyClimbing = false;

        if (feetY >= level + 1) flySinking = true;
        else if (feetY <= level + HOLD_Y_OVERSHOOT) flySinking = false;

        if (flyClimbing) return 1;
        return flySinking ? -1 : 0;
    }

    /** Navigator view of the world: solid, liquid or fire cells are walls; unloaded columns are unknown. */
    private final class FlyTerrain implements ElytraPathPlanner.Terrain {
        private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

        @Override
        public boolean blocked(int x, int y, int z) {
            if (mc.level == null) return true;
            if (y < mc.level.getMinY() || y > mc.level.getMaxY()) return true;
            if (!loaded(x, z)) return false;
            BlockState state = mc.level.getBlockState(pos.set(x, y, z));
            if (state.isAir()) return false;
            if (!state.getFluidState().isEmpty()) return true;
            if (state.is(Blocks.FIRE) || state.is(Blocks.SOUL_FIRE) || state.is(Blocks.COBWEB)) return true;
            return !state.getCollisionShape(mc.level, pos).isEmpty();
        }

        @Override
        public boolean loaded(int x, int z) {
            return mc.level != null && mc.level.hasChunk(x >> 4, z >> 4);
        }
    }

    private ObstacleKind detectObstacle(LocalPlayer p) {
        BlockPos feet  = p.blockPosition();
        int      steps = lookAheadSetting.get();

        for (int step = 1; step <= steps; step++) {
            BlockPos diag = new BlockPos(feet.getX() + fwdX * step, feet.getY(), feet.getZ() + fwdZ * step);

            boolean blocked;
            if (fwdX != 0 && fwdZ != 0) {

                BlockPos cornerX = new BlockPos(feet.getX() + fwdX * step, feet.getY(), feet.getZ());
                BlockPos cornerZ = new BlockPos(feet.getX(), feet.getY(), feet.getZ() + fwdZ * step);
                blocked = solid(diag) || (solid(cornerX) && solid(cornerZ));
            } else {
                blocked = solid(diag);
            }

            if (!blocked) continue;

            boolean headBlocked  = solid(diag.above());
            boolean aboveBlocked = solid(diag.above(2));

            if (step == 1) {
                if (!headBlocked && !aboveBlocked) return ObstacleKind.JUMPABLE;
                return ObstacleKind.WALL;
            }
            if (headBlocked || aboveBlocked) return ObstacleKind.WALL;
        }
        return ObstacleKind.CLEAR;
    }

    private static final int[][] DIRS4 = {{1,0},{-1,0},{0,1},{0,-1}};

    private Deque<BlockPos> bfsRoute(LocalPlayer p) {
        int sx = p.blockPosition().getX();
        int sy = p.blockPosition().getY();
        int sz = p.blockPosition().getZ();
        int W  = searchWidthSetting.get();

        Map<Long, Long>    cameFrom = new LinkedHashMap<>();
        Map<Long, Integer> yAt      = new HashMap<>();

        long startKey = xzKey(sx, sz);
        cameFrom.put(startKey, -1L);
        yAt.put(startKey, sy);

        Queue<long[]> queue  = new ArrayDeque<>();
        queue.add(new long[]{sx, sy, sz});

        long   goalKey = Long.MIN_VALUE;
        int    iter    = 0;
        int    maxIter = W * W * 8;
        double dirLen = Math.sqrt((double)(fwdX * fwdX + fwdZ * fwdZ));

        while (!queue.isEmpty() && iter++ < maxIter) {
            long[] cur = queue.poll();
            int cx = (int) cur[0], cy = (int) cur[1], cz = (int) cur[2];

            double fwd = ((cx - sx) * fwdX + (cz - sz) * fwdZ) / dirLen;
            double lat = ((cx - sx) * fwdZ - (cz - sz) * fwdX) / dirLen;

            if (fwd >= 4 && Math.abs(lat) <= 1) {
                goalKey = xzKey(cx, cz);
                break;
            }
            if (Math.abs(lat) > W) continue;

            for (int[] d : DIRS4) {
                int nx = cx + d[0], nz = cz + d[1];
                long key = xzKey(nx, nz);
                if (cameFrom.containsKey(key)) continue;

                Integer ny = walkableYNear(nx, cy, nz, 3);
                if (ny == null) continue;

                cameFrom.put(key, xzKey(cx, cz));
                yAt.put(key, ny);
                queue.add(new long[]{nx, ny, nz});
            }
        }

        if (goalKey == Long.MIN_VALUE) return null;

        Deque<BlockPos> result = new ArrayDeque<>();
        long key = goalKey;
        while (key != -1L) {
            int x = decodeX(key);
            int z = decodeZ(key);
            int y = yAt.getOrDefault(key, sy);
            result.addFirst(new BlockPos(x, y, z));

            Long parent = cameFrom.get(key);
            if (parent == null || parent == -1L) break;
            key = parent;
        }

        if (!result.isEmpty()) result.pollFirst();

        return result;
    }

    private Integer walkableYNear(int x, int nearY, int z, int range) {
        for (int dy = 0; dy <= range; dy++) {
            if (dy > 0 && canStand(x, nearY + dy, z)) return nearY + dy;
            if (canStand(x, nearY - dy, z))            return nearY - dy;
        }
        return null;
    }

    private boolean canStand(int x, int y, int z) {
        BlockPos feet = new BlockPos(x, y, z);
        return solid(feet.below()) && passable(feet) && passable(feet.above());
    }

    static double holdDescent(double fall, double feetY, int laneFeetY, double landingY) {
        boolean hasSurface = !Double.isNaN(landingY);
        if (hasSurface) fall = Math.max(fall, WASP_HOLD_FALL_SPEED);
        if (laneFeetY == Integer.MIN_VALUE || feetY < laneFeetY) return fall;
        // Let collision stop Wasp on a reachable step. Capping to the surface can stop it just short.
        if (hasSurface && landingY >= laneFeetY - BOUNCE_Y_TOLERANCE) return fall;
        return Math.min(fall, feetY - laneFeetY);
    }

    /** Collision-surface height below the feet, or NaN when a liquid or no floor intervenes. */
    private double landingSurfaceY(BlockPos feet) {
        for (int i = 1; i <= WASP_HOLD_FLOOR_DEPTH; i++) {
            BlockPos pos = feet.below(i);
            var state = mc.level.getBlockState(pos);
            if (!state.getFluidState().isEmpty()) return Double.NaN;
            var shape = state.getCollisionShape(mc.level, pos);
            if (!shape.isEmpty() && solid(pos) && (baseFeetY == Integer.MIN_VALUE || isRoadSurface(state))) {
                return pos.getY() + shape.max(Direction.Axis.Y);
            }
        }
        return Double.NaN;
    }

    private boolean solid(BlockPos pos) {
        if (mc.level == null) return false;
        var state = mc.level.getBlockState(pos);

        if (state.isAir()) return false;
        if (state.getBlock() instanceof LiquidBlock) return false;
        if (!state.getFluidState().isEmpty()) return false;
        if (state.getBlock() instanceof NetherPortalBlock) return false;
        if (state.getBlock() instanceof EndPortalBlock) return false;

        return !state.getCollisionShape(mc.level, pos).isEmpty();
    }

    private boolean passable(BlockPos pos) { return !solid(pos); }

    private static long xzKey(int x, int z) {
        return ((long)(x + 30_000_000) << 32) | ((z + 30_000_000) & 0xFFFFFFFFL);
    }

    private static int decodeX(long key) { return (int)(key >> 32) - 30_000_000; }
    private static int decodeZ(long key) { return (int)(key & 0xFFFFFFFFL) - 30_000_000; }

    private void flyForward(boolean forward) {
        if (volytraForward != null && volytraForward.get() != forward) volytraForward.set(forward);
    }

    private void pressFwd() {
        flyForward(true);
        mc.options.keyUp.setDown(true);
        mc.options.keyDown.setDown(false);
        mc.options.keyLeft.setDown(false);
        mc.options.keyRight.setDown(false);
    }

    private void releaseAll() {
        flyForward(false);
        mc.options.keyUp.setDown(false);
        mc.options.keyDown.setDown(false);
        mc.options.keyLeft.setDown(false);
        mc.options.keyRight.setDown(false);
    }

    private void applyDirectionSetting() {
        TravelDirection d = dirSetting.get();
        if (d == TravelDirection.AUTO) {
            d = snapYawToHighway(mc.player.getYRot());
        }
        activeDir = d;
        hwYaw     = yawOf(d);
        int[] s   = stepOf(d);
        fwdX      = s[0];
        fwdZ      = s[1];
    }

    private TravelDirection snapYawToHighway(float rawYaw) {
        float yaw = ((rawYaw % 360f) + 360f) % 360f;
        TravelDirection best     = TravelDirection.POS_Z;
        float           bestDiff = Float.MAX_VALUE;

        for (TravelDirection d : TravelDirection.values()) {
            if (d == TravelDirection.AUTO) continue;
            float dy   = ((yawOf(d) % 360f) + 360f) % 360f;
            float diff = Math.abs(yaw - dy);
            if (diff > 180f) diff = 360f - diff;
            if (diff < bestDiff) { bestDiff = diff; best = d; }
        }
        return best;
    }

    private static float yawOf(TravelDirection d) {
        return switch (d) {
            case POS_Z       ->    0f;
            case NEG_X       ->   90f;
            case NEG_Z       ->  180f;
            case POS_X       ->  -90f;
            case NEG_X_POS_Z ->   45f;
            case POS_X_POS_Z ->  -45f;
            case NEG_X_NEG_Z ->  135f;
            case POS_X_NEG_Z -> -135f;
            default          ->    0f;
        };
    }

    private static int[] stepOf(TravelDirection d) {
        return switch (d) {
            case POS_X       -> new int[]{ 1,  0};
            case NEG_X       -> new int[]{-1,  0};
            case POS_Z       -> new int[]{ 0,  1};
            case NEG_Z       -> new int[]{ 0, -1};
            case POS_X_POS_Z -> new int[]{ 1,  1};
            case POS_X_NEG_Z -> new int[]{ 1, -1};
            case NEG_X_POS_Z -> new int[]{-1,  1};
            case NEG_X_NEG_Z -> new int[]{-1, -1};
            default          -> new int[]{ 0,  1};
        };
    }
}
