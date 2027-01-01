/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.modules;

import net.minecraft.util.Mth;
import xyz.thm.addon.utils.XaeroMap;
import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalXZ;
import baritone.api.utils.SettingsUtil;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.orbit.EventPriority;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import xyz.thm.addon.THMAddon;
import xyz.thm.addon.settings.DescribedOption;
import xyz.thm.addon.settings.PacketPlacementSettings;
import xyz.thm.addon.settings.StringMultiSelect;
import xyz.thm.addon.utils.DeepSwapManager;
import xyz.thm.addon.utils.InventoryManager;
import xyz.thm.addon.utils.GhostBlockProbe;
import xyz.thm.addon.utils.PacketPlaceTracker;
import xyz.thm.addon.utils.PlacementUtils;
import xyz.thm.addon.utils.RenderUtilsTHM;
import xyz.thm.addon.utils.SwapManager;
import xyz.thm.addon.utils.hub.BlockKind;
import xyz.thm.addon.utils.hub.HubConfig;
import xyz.thm.addon.utils.hub.HubDetector;
import xyz.thm.addon.utils.hub.HubGeometry;
import xyz.thm.addon.utils.hub.HubGeometry.Action;
import xyz.thm.addon.utils.hub.HubGeometry.Category;
import xyz.thm.addon.utils.hub.HubHighway;
import xyz.thm.addon.utils.hub.HubWorkOrder;
import xyz.thm.addon.utils.hub.HubWorkOrder.ColumnWork;
import xyz.thm.addon.utils.hub.HubWorkOrder.Skip;
import xyz.thm.addon.utils.hub.HubWorkOrder.Target;
import xyz.thm.addon.utils.hub.SentPlacements;

import java.io.IOException;
import java.lang.ref.WeakReference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class HubCleaner extends Module {
    public enum Mode implements DescribedOption {
        Detect("Maps the hub without touching blocks."),
        Clean("Mines junk and repairs the mapped hub and highways once.");

        private final String description;

        Mode(String description) {
            this.description = description;
        }

        @Override
        public String description() {
            return description;
        }
    }

    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgHighways = settings.createGroup("Highways");
    private final SettingGroup sgRender = settings.createGroup("Render");

    private final Setting<Mode> mode = sgGeneral.add(new EnumSetting.Builder<Mode>()
        .name("mode")
        .description("Detect maps the hub; Clean mines junk and repairs in one pass.")
        .defaultValue(Mode.Detect)
        .build()
    );

    private final Setting<Integer> centerX = sgGeneral.add(new IntSetting.Builder()
        .name("center-x")
        .description("Hub center X.")
        .defaultValue(0)
        .range(-30_000_000, 30_000_000)
        .sliderRange(-64, 64)
        .build()
    );

    private final Setting<Integer> centerZ = sgGeneral.add(new IntSetting.Builder()
        .name("center-z")
        .description("Hub center Z.")
        .defaultValue(0)
        .range(-30_000_000, 30_000_000)
        .sliderRange(-64, 64)
        .build()
    );

    private final Setting<Integer> floorY = sgGeneral.add(new IntSetting.Builder()
        .name("floor-y")
        .description("Y of the floor blocks.")
        .defaultValue(119)
        .range(-64, 319)
        .sliderRange(100, 127)
        .build()
    );

    private final Setting<Integer> clearHeight = sgGeneral.add(new IntSetting.Builder()
        .name("clear-height")
        .description("Air blocks kept above the floor.")
        .defaultValue(4)
        .range(1, 8)
        .sliderRange(1, 8)
        .build()
    );

    private final Setting<Integer> hubRadius = sgGeneral.add(new IntSetting.Builder()
        .name("hub-radius")
        .description("Radius of the full floor plane.")
        .defaultValue(5)
        .range(0, 512)
        .sliderRange(0, 128)
        .build()
    );

    private final Setting<HubConfig.Shape> hubShape = sgGeneral.add(new EnumSetting.Builder<HubConfig.Shape>()
        .name("hub-shape")
        .description("Shape of the hub floor.")
        .defaultValue(HubConfig.Shape.Square)
        .build()
    );

    private final Setting<StringMultiSelect> highways = sgGeneral.add(new GenericSetting.Builder<StringMultiSelect>()
        .name("highways")
        .description("Highways to map.")
        .defaultValue(defaultHighways())
        .build()
    );

    private final Setting<Integer> highwayLength = sgGeneral.add(new IntSetting.Builder()
        .name("highway-length")
        .description("Highway distance from the center to map.")
        .defaultValue(128)
        .range(1, 30_000_000)
        .sliderRange(16, 1024)
        .build()
    );

    private final Setting<Boolean> autoDetect = sgGeneral.add(new BoolSetting.Builder()
        .name("auto-detect")
        .description("Applies confident detection results when Clean starts, once per world.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> clearBetween = sgGeneral.add(new BoolSetting.Builder()
        .name("clear-between")
        .description("Clears junk between highways and above railings.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> repairFloor = sgGeneral.add(new BoolSetting.Builder()
        .name("repair-floor")
        .description("Repairs bad floor blocks.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> repairRailings = sgGeneral.add(new BoolSetting.Builder()
        .name("repair-railings")
        .description("Repairs bad railing blocks.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> repairBetween = sgGeneral.add(new BoolSetting.Builder()
        .name("repair-between")
        .description("Makes the ground between highways obsidian: fills holes, replaces other blocks.")
        .defaultValue(false)
        .build()
    );

    private final Setting<List<Block>> validBlocks = sgGeneral.add(new BlockListSetting.Builder()
        .name("valid-blocks")
        .description("Blocks that count as floor and railing.")
        .defaultValue(Blocks.OBSIDIAN, Blocks.CRYING_OBSIDIAN)
        .build()
    );

    private final Setting<Integer> breaksPerTick = sgGeneral.add(new IntSetting.Builder()
        .name("breaks-per-tick")
        .description("Maximum new break requests per tick in Clean.")
        .defaultValue(4)
        .range(1, 20)
        .sliderRange(1, 10)
        .build()
    );

    private final Setting<Integer> placesPerTick = sgGeneral.add(new IntSetting.Builder()
        .name("places-per-tick")
        .description("Maximum blocks placed per tick in Clean.")
        .defaultValue(2)
        .range(1, 10)
        .sliderRange(1, 10)
        .build()
    );

    private final Setting<Boolean> airPlace = sgGeneral.add(new BoolSetting.Builder()
        .name("air-place")
        .description("Places blocks with nothing to click against.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Boolean> ghostCheck = sgGeneral.add(new BoolSetting.Builder()
        .name("ghost-check")
        .description("Asks the server for the real floor and railing blocks near you.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> disconnectWhenDone = sgGeneral.add(new BoolSetting.Builder()
        .name("disconnect-when-done")
        .description("Disconnects when the pass finishes or can't go on.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> mainRailingStart = sgHighways.add(new IntSetting.Builder()
        .name("main-railing-start")
        .description("Blocks from the center where railings start on the +X, -X, +Z and -Z highways; 0 = hub edge.")
        .defaultValue(8)
        .range(0, 30_000_000)
        .sliderRange(0, 64)
        .visible(() -> !customRailingStarts().get())
        .build()
    );

    private final Setting<Integer> diagonalRailingStart = sgHighways.add(new IntSetting.Builder()
        .name("diagonal-railing-start")
        .description("Diagonal blocks from the center where railings start on the diagonal highways; 0 = hub edge.")
        .defaultValue(6)
        .range(0, 30_000_000)
        .sliderRange(0, 64)
        .visible(() -> !customRailingStarts().get())
        .build()
    );

    private final Setting<Boolean> customRailingStarts = sgHighways.add(new BoolSetting.Builder()
        .name("custom-railing-starts")
        .description("Sets the railing start of each highway separately.")
        .defaultValue(false)
        .build()
    );

    private final Map<HubHighway, Setting<Integer>> railingStarts = new LinkedHashMap<>();

    {
        for (HubHighway h : HubHighway.values()) {
            railingStarts.put(h, sgHighways.add(new IntSetting.Builder()
                .name("railing-start-" + settingSuffix(h))
                .description((h.diagonal ? "Diagonal blocks" : "Blocks") + " from the center where the " + h.id
                    + " highway's railings start; 0 = hub edge.")
                .defaultValue(h.diagonal ? 6 : 8)
                .range(0, 30_000_000)
                .sliderRange(0, 64)
                .visible(customRailingStarts::get)
                .build()
            ));
        }
    }

    // The group settings are built before the toggle they hide behind.
    private Setting<Boolean> customRailingStarts() {
        return customRailingStarts;
    }

    private static String railingText(HubHighway h, int start) {
        return start == 0 ? "from the hub edge" : "from " + start + (h.diagonal ? " diagonal" : "") + " blocks";
    }

    private int railingStart(HubHighway h) {
        if (customRailingStarts.get()) return railingStarts.get(h).get();
        return h.diagonal ? diagonalRailingStart.get() : mainRailingStart.get();
    }

    /** Sets railing starts; switches to per-highway values when a group's highways disagree. */
    private void setRailingStarts(Map<HubHighway, Integer> changes) {
        int[] wanted = new int[HubHighway.values().length];
        for (HubHighway h : HubHighway.values()) wanted[h.ordinal()] = changes.getOrDefault(h, railingStart(h));
        if (!customRailingStarts.get()) {
            Integer main = null, diagonal = null;
            boolean uniform = true;
            for (HubHighway h : HubHighway.values()) {
                int v = wanted[h.ordinal()];
                if (h.diagonal) {
                    if (diagonal == null) diagonal = v;
                    else uniform &= diagonal == v;
                } else {
                    if (main == null) main = v;
                    else uniform &= main == v;
                }
            }
            if (uniform) {
                mainRailingStart.set(main);
                diagonalRailingStart.set(diagonal);
                return;
            }
            customRailingStarts.set(true);
        }
        for (HubHighway h : HubHighway.values()) railingStarts.get(h).set(wanted[h.ordinal()]);
    }

    private final Setting<Integer> renderRange = sgRender.add(new IntSetting.Builder()
        .name("render-range")
        .description("Horizontal render distance around you.")
        .defaultValue(48)
        .range(8, 96)
        .sliderRange(8, 96)
        .build()
    );

    private final Setting<ShapeMode> shapeMode = sgRender.add(new EnumSetting.Builder<ShapeMode>()
        .name("shape-mode")
        .description("How blocks are drawn.")
        .defaultValue(ShapeMode.Both)
        .build()
    );

    private final Setting<Boolean> renderValidFloor = renderToggle("valid-floor", "Shows valid floor blocks.", true);
    private final Setting<SettingColor> validFloorColor = renderColor("valid-floor-color", new SettingColor(40, 200, 80, 60), renderValidFloor);
    private final Setting<Boolean> renderFloorRepair = renderToggle("floor-to-repair", "Shows floor blocks to repair.", true);
    private final Setting<SettingColor> floorRepairColor = renderColor("floor-to-repair-color", new SettingColor(255, 150, 0, 120), renderFloorRepair);
    private final Setting<Boolean> renderValidRailing = renderToggle("valid-railing", "Shows valid railing blocks.", true);
    private final Setting<SettingColor> validRailingColor = renderColor("valid-railing-color", new SettingColor(40, 160, 255, 90), renderValidRailing);
    private final Setting<Boolean> renderRailingRepair = renderToggle("railing-to-repair", "Shows railing blocks to repair.", true);
    private final Setting<SettingColor> railingRepairColor = renderColor("railing-to-repair-color", new SettingColor(200, 60, 255, 140), renderRailingRepair);
    private final Setting<Boolean> renderClear = renderToggle("blocks-to-clear", "Shows blocks to clear.", true);
    private final Setting<SettingColor> clearColor = renderColor("blocks-to-clear-color", new SettingColor(255, 40, 40, 120), renderClear);
    private final Setting<Boolean> renderBetween = renderToggle("between-to-clear", "Shows junk to clear between highways.", true);
    private final Setting<SettingColor> betweenColor = renderColor("between-to-clear-color", new SettingColor(255, 210, 0, 100), renderBetween);

    private final LongOpenHashSet validFloor = new LongOpenHashSet();
    private final LongOpenHashSet floorRepair = new LongOpenHashSet();
    private final LongOpenHashSet validRailing = new LongOpenHashSet();
    private final LongOpenHashSet railingRepair = new LongOpenHashSet();
    private final LongOpenHashSet toClear = new LongOpenHashSet();
    private final LongOpenHashSet betweenClear = new LongOpenHashSet();
    private final int[] skipped = new int[1];
    private final Color side = new Color(), line = new Color();
    private final RenderUtilsTHM.CachedMesh[] meshes = new RenderUtilsTHM.CachedMesh[6];
    private final BlockPos.MutableBlockPos lookupPos = new BlockPos.MutableBlockPos();

    private static final Color XAERO_COLOR = new Color(190, 90, 255);
    private HubGeometry geometry;
    /** Level the last detection was applied in; a rejoin or dimension change creates a new one. */
    private WeakReference<Level> appliedLevel = new WeakReference<>(null);
    private String lastRedetect;
    private ResourceKey<Level> dimension;
    private int refreshTicks;

    public static HubCleaner INSTANCE;

    private static final double AUTO_CONFIDENCE = 0.75;
    private static final int REDETECT_TICKS = 600;
    private static final long NO_COLUMN = Long.MIN_VALUE;
    /** Columns around the player checked for blocks in Speedmine's reach. */
    private static final int REACH_COLUMNS = 6;
    /** Speedmine mines two blocks at once; deeper queues outlive the request timeout. */
    private static final int MAX_PENDING = 4;
    /** Placements waiting for an answer; the server drops use packets past 9 bunched together. */
    private static final int MAX_UNANSWERED_PLACES = 8;
    /** Lower ground between highways is fine; deeper than Baritone's default fall is not. */
    private static final int MAX_DROP = 3, CLIMB_LIMIT = 200;
    /** Blocks that teleport you; never walked into, clicked or mined around while you stand over them. */
    private static final List<Block> PORTALS = List.of(Blocks.END_PORTAL, Blocks.END_GATEWAY);
    private static final int PROBES_PER_TICK = 1, PROBE_TIMEOUT = 40, REPROBE_TICKS = 600, HAND_WAIT = 200;
    /** Clean refuses plans larger than this; the between square grows with highway-length squared. */
    private static final long MAX_COLUMNS = 2_000_000;
    /** Ticks Speedmine may refuse the same block before it counts as a failed attempt. */
    private static final int BUSY_TICKS = 100;
    /** Ticks an unloaded focus waits before walking toward it. */
    private static final int UNLOADED_WAIT = 40;
    /** Band width from the center: all work in a band is done before the next one. */
    private static final int BAND = 48;
    /** Ring search radius cap for the nearest open column; past it, columns from the cursor on are compared. */
    private static final int FOCUS_RADIUS = 400;
    /** Columns from the cursor on compared when the ring search finds nothing; bounds CPU. */
    private static final int FOCUS_SCAN = 4096;
    private static final int AREA_MARGIN = 16, RETRIES = 3, GOAL_RANGE = 2, GROUP_RANGE = 1;
    private static final double RETRY_REACH = 3.5;
    /** Bounding-box diagonal of a target group walked to at once; half of it plus GROUP_RANGE stays in reach. */
    private static final double GROUP_SPAN = 8;
    /** Cursor column checks per tick and overlay size; both bound CPU on terrain-filled areas. */
    private static final int ADVANCE_BUDGET = 500, MAX_RENDERED = 8192;

    /** Ticks a placement waits for the server's answer; the tracker asks the server after 20. */
    private static final int PLACE_TIMEOUT = 40;
    /** Ticks an in-reach placement may find nothing to click against before it is skipped. */
    private static final int PLACE_WAIT = 100;
    /** Paper drops use packets past 9 per ~300 ms without any answer; placements and probes share this. */
    private static final int USE_BUDGET = 8, PROBE_ROOM = 4;
    private static final long USE_WINDOW_NANOS = 350_000_000L;
    /** Tracker probes due this soon are kept room for; their sends count for the whole window. */
    private static final int USE_WINDOW_TICKS = 7;
    /** Step-off goal: within this radius, at least 2 columns away so the hitbox is clear. */
    private static final int AWAY_RANGE = 3;
    private static final int OFFHAND = 45;

    /** A mine or placement waiting for the server; {@code support} is a helper block under a target. */
    private record Pending(String part, Action action, int sentTick, boolean place, boolean support) {}

    /** Column being worked on: the nearest open one in the current band. */
    private long focus = NO_COLUMN;
    private long settingsStamp;
    private int focusRetryTick;
    private final LongOpenHashSet segmentSet = new LongOpenHashSet();
    /** Every column of the plan; work in reach is done whatever band it is in. */
    private final Long2IntOpenHashMap bandOf = new Long2IntOpenHashMap();
    /** Columns seen without work this pass; the ring search skips them. */
    private final LongOpenHashSet clean = new LongOpenHashSet();
    /** Columns a server update touched; work found there after the cursor passed rewinds the pass. */
    private final LongOpenHashSet revisit = new LongOpenHashSet();
    /** Repair breaks whose hole still waits for its block; reserved against other repair breaks. */
    private final LongOpenHashSet repairHoles = new LongOpenHashSet();
    /** Breaks Speedmine already had before Clean asked; never cancelled by Clean. */
    private final LongOpenHashSet foreignMines = new LongOpenHashSet();
    /** Columns that stayed unloaded next to the player; counted as skipped. */
    private final LongOpenHashSet unloadedSkipped = new LongOpenHashSet();
    /** Unloaded columns already in the summary; a replan retries them without counting them again. */
    private final LongOpenHashSet unloadedCounted = new LongOpenHashSet();
    /** Targets waiting for obsidian; retried in the current band when it is back. */
    private final Long2ObjectOpenHashMap<String> deferred = new Long2ObjectOpenHashMap<>();
    private int segmentSetFor = -1;
    private List<HubWorkOrder.Segment> segmentSetOf;

    private final Long2ObjectOpenHashMap<Pending> pending = new Long2ObjectOpenHashMap<>();
    /** Tick each repaired block was last asked about; the client can show blocks the server does not have. */
    private final Long2IntOpenHashMap probedAt = new Long2IntOpenHashMap();
    /** Probes still waiting for the server's answer. */
    private final Long2IntOpenHashMap probeWait = new Long2IntOpenHashMap();
    /** The server also answers the cell on a probe's clicked side; a placement there would read that answer as a refusal. */
    private final Long2IntOpenHashMap probeEcho = new Long2IntOpenHashMap();
    /** A send counts against its slot's stack for at most 10 ticks while the server has not shrunk it. */
    private final SentPlacements slotUses = new SentPlacements(10);
    private int ghosts, unanswered, probesUnderYou;
    private int handWait;
    private final Long2IntOpenHashMap attempts = new Long2IntOpenHashMap();
    private final LongOpenHashSet givenUp = new LongOpenHashSet();
    /** Confirmed liquid fills per position; liquid that keeps flowing back is skipped. */
    private final Long2IntOpenHashMap fills = new Long2IntOpenHashMap();
    /** Send times of every use packet, ours or not. */
    private final LongArrayFIFOQueue useSends = new LongArrayFIFOQueue();
    private int placeWait;
    private long placeWaitKey = Long.MIN_VALUE;
    /** Why the last placement attempt at a target sent nothing; absent while it only has to wait. */
    private final Long2ObjectOpenHashMap<Skip> placeStuck = new Long2ObjectOpenHashMap<>();
    /** No valid block left: placements and blocks next to liquids are skipped, mining goes on. */
    private boolean noObsidian;
    private boolean goalTight;
    private boolean goalAvoid, cleaning, enabledSpeedmine, baritoneOverridden, groupFailed;
    /** Climbing out of a pit by placing blocks under you. */
    private boolean climbing;
    private int climbTick;
    private List<net.minecraft.world.item.Item> savedThrowaway, climbThrowaway;
    private boolean climbSavedPlace;
    private String stopReason;
    private boolean stopDone;
    private HubGeometry plan;
    private List<HubWorkOrder.Segment> segments;
    private HubWorkOrder.Summary summary;
    private int segment, column, tick, lastClearTick = -1000;
    private BlockPos goal;
    private int goalTick, goalRange, goalLimit, freeRetries, moveFailures, unloadedTicks, unloadedNearTicks, blockedTicks;
    private Boolean savedBreak, savedPlace, savedParkour;
    private Integer savedFall;
    private List<Block> savedAvoid, passAvoid;
    private long lastBusy = Long.MIN_VALUE;
    private int busyTicks;
    private boolean savedAutoMine, savedRebreak, autoMineOverridden;
    /** Columns whose skips are already in the summary; a replan passes them again. */
    private final LongOpenHashSet counted = new LongOpenHashSet();
    /** Column work for this tick; cleared every tick and on server block updates. */
    private final Long2ObjectOpenHashMap<ColumnWork> workCache = new Long2ObjectOpenHashMap<>();

    public HubCleaner() {
        super(THMAddon.MAIN, "hub-cleaner", "Maps and cleans a Nether hub and its highways.");
        INSTANCE = this;
    }

    private static StringMultiSelect defaultHighways() {
        List<String> ids = Arrays.stream(HubHighway.values()).map(h -> h.id).toList();
        StringMultiSelect select = new StringMultiSelect("Highways", () -> ids);
        select.selected().addAll(ids);
        return select;
    }

    private static String settingSuffix(HubHighway h) {
        return h.id.replace("+", "p").replace("-", "n").toLowerCase();
    }

    private Setting<Boolean> renderToggle(String name, String description, boolean value) {
        return sgRender.add(new BoolSetting.Builder().name(name).description(description).defaultValue(value).build());
    }

    private Setting<SettingColor> renderColor(String name, SettingColor value, Setting<Boolean> toggle) {
        return sgRender.add(new ColorSetting.Builder().name(name).description("Color.").defaultValue(value)
            .visible(toggle::get).build());
    }

    // ---- configuration ----

    /** The configured hub; these settings are the confirmed configuration. */
    public HubConfig config() {
        HubConfig.Highway[] hw = new HubConfig.Highway[HubHighway.values().length];
        for (HubHighway h : HubHighway.values()) {
            hw[h.ordinal()] = new HubConfig.Highway(highways.get().selected().contains(h.id), highwayLength.get(),
                railingStart(h));
        }
        return new HubConfig(centerX.get(), centerZ.get(), floorY.get(), clearHeight.get(), hubRadius.get(),
            hubShape.get(), hw, clearBetween.get() ? highwayLength.get() : 0);
    }

    private HubGeometry geometry() {
        HubConfig c = config();
        if (geometry == null || !geometry.config().equals(c)) geometry = new HubGeometry(c);
        return geometry;
    }

    private final Setting<Boolean> xaeroLayout = sgRender.add(new BoolSetting.Builder()
        .name("xaero-layout")
        .description("Draw the hub layout on XaeroPlus maps.")
        .defaultValue(false)
        .visible(() -> XaeroMap.LOADED)
        .onChanged(value -> updateXaero())
        .build()
    );

    private void updateXaero() {
        if (!XaeroMap.LOADED) return;
        XaeroMap.setLive(this, "THMHub", isActive() && xaeroLayout.get(), this::mapLayout, () -> XAERO_COLOR);
    }

    /** Hub edge, between square and enabled highways. */
    private List<int[]> mapLayout() {
        HubConfig c = cleaning ? plan.config() : config();
        int x = c.centerX(), z = c.centerZ();
        var lines = new ArrayList<int[]>();
        if (c.shape() == HubConfig.Shape.Circle) {
            double step = Math.PI / 32;
            for (int i = 0; i < 64; i++) {
                lines.add(new int[] {
                    x + (int) Math.round(Math.cos(i * step) * c.hubRadius()), z + (int) Math.round(Math.sin(i * step) * c.hubRadius()),
                    x + (int) Math.round(Math.cos((i + 1) * step) * c.hubRadius()), z + (int) Math.round(Math.sin((i + 1) * step) * c.hubRadius())});
            }
        } else addSquare(lines, x, z, c.hubRadius());
        if (c.between() > 0) addSquare(lines, x, z, c.between());
        for (HubHighway h : HubHighway.values()) {
            HubConfig.Highway highway = c.highway(h);
            if (highway.enabled()) lines.add(new int[] {x, z, x + h.ax * highway.length(), z + h.az * highway.length()});
        }
        return lines;
    }

    private static void addSquare(List<int[]> lines, int x, int z, int r) {
        lines.add(new int[] {x - r, z - r, x + r, z - r});
        lines.add(new int[] {x + r, z - r, x + r, z + r});
        lines.add(new int[] {x + r, z + r, x - r, z + r});
        lines.add(new int[] {x - r, z + r, x - r, z - r});
    }

    // ---- lifecycle ----

    @Override
    public void onActivate() {
        updateXaero();
        refreshTicks = 0;
        stopReason = null;
        stopDone = false;
        // Meteor re-activates active modules on join; never resume a pass by itself.
        if (mode.get() == Mode.Clean && mc.player != null && mc.player.tickCount < 20) {
            warning("Clean does not resume after joining; enable it again.");
            toggle();
            return;
        }
        if (mode.get() == Mode.Clean) startClean();
        else if (mc.level != null) detect();
    }

    @Override
    public void onDeactivate() {
        if (cleaning) endClean(stopReason == null ? "Stopped." : stopReason);
        stopDone = false;
        clearSets();
        for (RenderUtilsTHM.CachedMesh mesh : meshes) if (mesh != null) mesh.close();
    }

    // Before Meteor's own game-left handler turns modules off without a reason.
    @EventHandler(priority = EventPriority.HIGHEST)
    private void onGameLeft(GameLeftEvent event) {
        if (cleaning) stop("Disconnected.");
        clearSets();
        dimension = null;
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.level == null || mc.player == null) return;
        if (cleaning != (mode.get() == Mode.Clean)) {
            stop("Mode changed.");
            return;
        }
        if (!mc.level.dimension().equals(dimension)) {
            if (cleaning) {
                stop("Dimension changed.", true);
                return;
            }
            dimension = mc.level.dimension();
            refreshTicks = 0;
        }
        if (cleaning && !tickClean()) return;
        if (--refreshTicks > 0) return;
        refreshTicks = 20;
        refreshSets();
    }

    // ---- detection ----

    /** Runs the detector on the loaded chunks and prints the report. */
    public HubDetector.Report detect() {
        return detect(true);
    }

    private HubDetector.Report detect(boolean print) {
        if (mc.level == null) {
            error("Join a world first.");
            return null;
        }
        long start = System.nanoTime();
        HubDetector.Report report = HubDetector.detect(this::kindAt, config(), HubDetector.Options.DEFAULT);
        List<String> lines = reportLines(report);
        lines.add(String.format("Detection took %.1f ms.", (System.nanoTime() - start) / 1e6));
        if (print) for (String l : lines) info(l);
        writeReport(lines);
        return report;
    }

    private List<String> reportLines(HubDetector.Report r) {
        HubConfig p = r.proposal();
        List<String> lines = new ArrayList<>();
        lines.add(String.format("Center %d, %d%s (%.2f / %.2f), floor Y %d%s (%.2f)",
            p.centerX(), p.centerZ(), differs(p.centerX() != centerX.get() || p.centerZ() != centerZ.get(),
                centerX.get() + ", " + centerZ.get()), r.centerXConfidence(), r.centerZConfidence(),
            p.floorY(), differs(p.floorY() != floorY.get(), String.valueOf(floorY.get())), r.floorConfidence()));
        lines.add(String.format("Hub %s radius %d%s (%.2f%s)", p.shape(), p.hubRadius(),
            differs(p.hubRadius() != hubRadius.get() || p.shape() != hubShape.get(), hubShape.get() + " " + hubRadius.get()),
            r.radiusConfidence(), r.radiusLimitedByLoading() ? ", limited by loaded chunks" : ""));
        for (HubDetector.HighwayReport h : r.highways()) {
            String railing = h.railingFound() ? railingText(h.highway(), h.railingStart())
                + differs(h.railingStart() != railingStart(h.highway()), railingText(h.highway(), railingStart(h.highway())))
                : "not detected [settings " + railingText(h.highway(), railingStart(h.highway())) + "]";
            String state = h.found()
                ? String.format("found, built %d, visible %d, railings %s", h.builtLength(), h.visibleLength(), railing)
                : String.format("not found, visible %d", h.visibleLength());
            lines.add(String.format("%s: %s (%.2f)%s", h.highway().id, state, h.confidence(),
                h.note().isEmpty() ? "" : " - " + h.note()));
        }
        for (String note : r.notes()) lines.add("Note: " + note);
        return lines;
    }

    private static String differs(boolean differs, String current) {
        return differs ? " [settings " + current + "]" : "";
    }

    private void writeReport(List<String> lines) {
        Path file = MeteorClient.FOLDER.toPath().resolve("thm").resolve("hub-cleaner").resolve("last-detection.txt");
        try {
            Files.createDirectories(file.getParent());
            String dim = mc.level == null ? "?" : mc.level.dimension().identifier().toString();
            Files.writeString(file, LocalDateTime.now() + " " + dim + "\n" + String.join("\n", lines) + "\n");
        } catch (IOException e) {
            warning("Could not save the detection report: %s", e.getMessage());
        }
    }

    private BlockKind kindAt(int x, int y, int z) {
        if (mc.level == null || !mc.level.getChunkSource().hasChunk(x >> 4, z >> 4)) return BlockKind.UNLOADED;
        lookupPos.set(x, y, z);
        BlockState state = mc.level.getBlockState(lookupPos);
        if (state.isAir()) return BlockKind.AIR;
        Block block = state.getBlock();
        if (PORTALS.contains(block)) return BlockKind.UNBREAKABLE;
        if (validBlocks.get().contains(block)) return BlockKind.VALID;
        if (block instanceof BaseFireBlock) return BlockKind.FIRE;
        if (block instanceof LiquidBlock) return BlockKind.LIQUID;
        if (state.getDestroySpeed(mc.level, lookupPos) < 0) return BlockKind.UNBREAKABLE;
        if (state.canBeReplaced()) return BlockKind.REPLACEABLE;
        return BlockKind.SOLID;
    }

    // ---- cleaning ----

    private void stop(String reason) {
        stop(reason, false);
    }

    /** {@code done}: the pass finished or can't go on by itself, as opposed to a stop by you. */
    private void stop(String reason, boolean done) {
        stopReason = reason;
        stopDone = done;
        if (isActive()) toggle();
    }

    private void startClean() {
        if (mc.level == null || mc.player == null) {
            error("Join a world first.");
            toggle();
            return;
        }
        lastRedetect = null;
        if (autoDetect.get() && appliedLevel.get() != mc.level) autoDetect();
        plan = geometry();
        if (!nearArea(mc.player.getBlockX(), mc.player.getBlockZ())) {
            error("Stand in the hub or on a mapped highway first.");
            toggle();
            return;
        }
        if (!hasPickaxe() && !movePickaxe() && !pickaxeInInventory()) {
            error("No pickaxe in the inventory.");
            toggle();
            return;
        }
        long columns = estimatedColumns(plan.config());
        if (columns > MAX_COLUMNS) {
            error("highway-length is too large for Clean (%d columns, max %d).", columns, MAX_COLUMNS);
            toggle();
            return;
        }
        dimension = mc.level.dimension();
        setSegments(HubWorkOrder.bands(plan, BAND));
        summary = new HubWorkOrder.Summary();
        segment = column = tick = focusRetryTick = busyTicks = 0;
        focus = NO_COLUMN;
        clean.clear();
        unloadedSkipped.clear();
        unloadedCounted.clear();
        revisit.clear();
        repairHoles.clear();
        foreignMines.clear();
        deferred.clear();
        placeStuck.clear();
        counted.clear();
        lastClearTick = -1000;
        pending.clear();
        attempts.clear();
        givenUp.clear();
        fills.clear();
        probedAt.clear();
        probeWait.clear();
        probeEcho.clear();
        slotUses.clear();
        ghosts = unanswered = handWait = 0;
        // Sends from before the pass went unseen; the first window is assumed full.
        useSends.clear();
        for (int i = 0; i < USE_BUDGET; i++) useSends.enqueue(System.nanoTime());
        noObsidian = false;
        climbing = false;
        resetColumn();
        overrideBaritone();
        if (!Speedmine.INSTANCE.isActive()) {
            Speedmine.INSTANCE.toggle();
            enabledSpeedmine = true;
        }
        // Auto mine targets blocks near enemies, railings included.
        savedAutoMine = Speedmine.INSTANCE.autoMine.get();
        if (savedAutoMine) Speedmine.INSTANCE.autoMine.set(false);
        // Auto rebreak instantly mines a repair placed where a block was just mined.
        savedRebreak = Speedmine.INSTANCE.autoRebreak.get();
        if (savedRebreak) Speedmine.INSTANCE.autoRebreak.set(false);
        PacketPlaceTracker.probeRoom = this::useRoom;
        autoMineOverridden = true;
        cleaning = true;
        info("Cleaning %d columns.", segments.stream().mapToInt(s -> s.columns().length).sum());
    }

    private void autoDetect() {
        info("Detecting the hub before cleaning.");
        HubDetector.Report r = detect(true);
        if (r == null) return;
        appliedLevel = new WeakReference<>(mc.level);
        List<String> applied = confidentChanges(r, true, false);
        if (applied.isEmpty()) info("Detection confirms the settings.");
        else info("Applied: %s.", String.join(", ", applied));
    }

    /** Re-detects during Clean; a change must show up twice in a row before it replans. */
    private void redetect() {
        HubDetector.Report r = detect(false);
        if (r == null) return;
        List<String> changes = confidentChanges(r, false, true);
        String key = changes.toString();
        if (changes.isEmpty() || !key.equals(lastRedetect)) {
            lastRedetect = changes.isEmpty() ? null : key;
            return;
        }
        lastRedetect = null;
        confidentChanges(r, true, true);
        info("Detection changed: %s. Replanning.", String.join(", ", changes));
        replan();
    }

    /**
     * Confident detection results that differ from the settings: never a loading-limited radius, never a highway off.
     * During a pass center and floor Y stay pinned; the railing guard depends on them.
     */
    private List<String> confidentChanges(HubDetector.Report r, boolean apply, boolean pinned) {
        HubConfig p = r.proposal();
        List<String> out = new ArrayList<>();
        HubConfig base = pinned ? plan.config() : config();
        int cx = base.centerX(), cz = base.centerZ(), fy = base.floorY();
        if (!pinned && r.centerXConfidence() >= AUTO_CONFIDENCE && r.centerZConfidence() >= AUTO_CONFIDENCE
            && (p.centerX() != cx || p.centerZ() != cz)) {
            out.add("center " + p.centerX() + ", " + p.centerZ());
            cx = p.centerX();
            cz = p.centerZ();
            if (apply) {
                centerX.set(cx);
                centerZ.set(cz);
            }
        }
        if (!pinned && r.floorConfidence() >= AUTO_CONFIDENCE && p.floorY() != fy) {
            out.add("floor Y " + p.floorY());
            fy = p.floorY();
            if (apply) floorY.set(fy);
        }
        // The radius was measured around the proposed center and floor; it says nothing about others.
        boolean sameBase = p.centerX() == cx && p.centerZ() == cz && p.floorY() == fy;
        // Repaired between ground looks like hub to the detector.
        if (sameBase && !(pinned && repairBetween.get()) && r.radiusConfidence() >= AUTO_CONFIDENCE && !r.radiusLimitedByLoading()
            && (p.hubRadius() != hubRadius.get() || p.shape() != hubShape.get())) {
            out.add("hub " + p.shape() + " " + p.hubRadius());
            if (apply) {
                hubRadius.set(p.hubRadius());
                hubShape.set(p.shape());
            }
        }
        StringMultiSelect selection = highways.get().copy();
        Map<HubHighway, Integer> starts = new EnumMap<>(HubHighway.class);
        for (HubDetector.HighwayReport h : r.highways()) {
            if (!h.found() || h.confidence() < AUTO_CONFIDENCE) continue;
            // Like the radius and railing starts, a highway seen at another center or floor says nothing about this one.
            if (sameBase && selection.selected().add(h.highway().id)) out.add(h.highway().id + " on");
            if (sameBase && h.railingFound() && railingStart(h.highway()) != h.railingStart()) {
                out.add(h.highway().id + " railings " + railingText(h.highway(), h.railingStart()));
                starts.put(h.highway(), h.railingStart());
            }
        }
        if (apply) {
            highways.set(selection);
            if (!starts.isEmpty()) setRailingStarts(starts);
            refreshTicks = 0;
        }
        return out;
    }

    /** Rebuilds the plan from the settings and restarts from the first segment; finished columns pass quickly. */
    private void replan() {
        // Center and floor Y stay those of the pass, even if the settings changed since.
        HubConfig c = config().withCenter(plan.config().centerX(), plan.config().centerZ()).withFloorY(plan.config().floorY());
        long columns = estimatedColumns(c);
        if (columns > MAX_COLUMNS) {
            stop(String.format("highway-length is too large for Clean (%d columns, max %d).", columns, MAX_COLUMNS), true);
            return;
        }
        if (!c.equals(plan.config())) plan = c.equals(geometry().config()) ? geometry() : new HubGeometry(c);
        setSegments(HubWorkOrder.bands(plan, BAND));
        segment = column = 0;
        focus = NO_COLUMN;
        clean.clear();
        unloadedSkipped.clear();
        workCache.clear();
        cancelGoal();
        resetColumn();
    }

    private void setSegments(List<HubWorkOrder.Segment> bands) {
        segments = bands;
        bandOf.clear();
        for (int i = 0; i < bands.size(); i++) for (long c : bands.get(i).columns()) bandOf.put(c, i);
    }

    /** Summary part of a column: hub, a highway or between. */
    private String part(long column) {
        return HubWorkOrder.part(plan, HubWorkOrder.unpackX(column), HubWorkOrder.unpackZ(column));
    }

    private String part(Target t) {
        return HubWorkOrder.part(plan, t.x(), t.z());
    }

    private static long estimatedColumns(HubConfig c) {
        long b = Math.max(0, c.between()), r = Math.max(0, c.hubRadius()), n = (2 * b + 1) * (2 * b + 1) + (2 * r + 1) * (2 * r + 1);
        for (HubHighway h : HubHighway.values()) if (c.highway(h).enabled()) n += 11L * c.highway(h).length();
        return n;
    }

    private void endClean(String reason) {
        cleaning = false;
        try {
            endClimb();
            cancelGoal();
        } finally {
            PacketPlaceTracker.probeRoom = () -> Integer.MAX_VALUE;
            restoreBaritone();
            // Queued breaks would go on without the repairs after them.
            pending.forEach((key, p) -> {
                if (!p.place() && !foreignMines.contains(key)) Speedmine.INSTANCE.cancel(BlockPos.of(key));
            });
            // Auto-rebreak would mine the repair placed on the last broken block.
            if (autoMineOverridden) Speedmine.INSTANCE.lastBrokenPos = null;
            if (autoMineOverridden && savedAutoMine) Speedmine.INSTANCE.autoMine.set(true);
            if (autoMineOverridden && savedRebreak) Speedmine.INSTANCE.autoRebreak.set(true);
            autoMineOverridden = false;
            if (enabledSpeedmine && Speedmine.INSTANCE.isActive()) Speedmine.INSTANCE.toggle();
            enabledSpeedmine = false;
        }
        deferred.forEach(this::skipNoObsidian);
        deferred.clear();
        List<String> lines = summaryLines(reason);
        for (String l : lines) info(l);
        appendLog(lines);
        pending.clear();
        segments = null;
        bandOf.clear();
        if (stopDone && disconnectWhenDone.get() && mc.getConnection() != null) {
            mc.getConnection().getConnection().disconnect(net.minecraft.network.chat.Component.literal(
                "[Hub Cleaner] " + String.join("\n", lines.subList(0, Math.min(3, lines.size())))));
        }
    }

    private List<String> summaryLines(String reason) {
        List<String> lines = new ArrayList<>();
        lines.add(reason);
        if (segments == null || summary == null) return lines;
        if (segment < segments.size() && segments.get(segment).columns().length > 0) {
            long c = segments.get(segment).columns()[Math.min(column, segments.get(segment).columns().length - 1)];
            lines.add(String.format("Stopped in band %s at %d, %d.", segments.get(segment).name(),
                HubWorkOrder.unpackX(c), HubWorkOrder.unpackZ(c)));
        }
        lines.addAll(summary.lines(HubWorkOrder.parts()));
        if (ghosts > 0) lines.add(String.format("Found %d ghost blocks.", ghosts));
        if (unanswered > 0) lines.add(String.format("%d ghost probes got no answer or stayed under you; those blocks are unverified.", unanswered));
        return lines;
    }

    private void appendLog(List<String> lines) {
        Path file = MeteorClient.FOLDER.toPath().resolve("thm").resolve("hub-cleaner").resolve("clean-log.txt");
        try {
            Files.createDirectories(file.getParent());
            String dim = dimension == null ? "?" : dimension.identifier().toString();
            Files.writeString(file, LocalDateTime.now() + " " + dim + " " + plan.config() + "\n"
                + String.join("\n", lines) + "\n\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            warning("Could not save the clean log: %s", e.getMessage());
        }
    }

    private void overrideBaritone() {
        var s = BaritoneAPI.getSettings();
        savedBreak = s.allowBreak.value;
        savedPlace = s.allowPlace.value;
        savedParkour = s.allowParkour.value;
        savedFall = s.maxFallHeightNoWater.value;
        savedAvoid = s.blocksToAvoid.value;
        passAvoid = new ArrayList<>(savedAvoid);
        for (Block portal : PORTALS) if (!passAvoid.contains(portal)) passAvoid.add(portal);
        s.blocksToAvoid.value = passAvoid;
        s.allowBreak.value = false;
        s.allowPlace.value = false;
        s.allowParkour.value = false;
        s.maxFallHeightNoWater.value = Math.min(savedFall, MAX_DROP);
        settingsStamp = settingsFileStamp();
        baritoneOverridden = true;
    }

    private void restoreBaritone() {
        if (!baritoneOverridden) return;
        var s = BaritoneAPI.getSettings();
        // Values changed during the pass are the user's; keep them.
        if (!s.allowBreak.value) s.allowBreak.value = savedBreak;
        if (!s.allowPlace.value) s.allowPlace.value = savedPlace;
        if (!s.allowParkour.value) s.allowParkour.value = savedParkour;
        if (s.maxFallHeightNoWater.value == Math.min(savedFall, MAX_DROP)) s.maxFallHeightNoWater.value = savedFall;
        if (s.blocksToAvoid.value == passAvoid) s.blocksToAvoid.value = savedAvoid;
        baritoneOverridden = false;
        // A Baritone command during the pass saves every setting, the overrides included.
        if (settingsFileStamp() != settingsStamp) SettingsUtil.save(s);
    }

    private long settingsFileStamp() {
        try {
            return Files.getLastModifiedTime(mc.gameDirectory.toPath().resolve("baritone").resolve("settings.txt")).toMillis();
        } catch (IOException e) {
            return -1;
        }
    }

    private static IBaritone baritone() {
        return BaritoneAPI.getProvider().getPrimaryBaritone();
    }

    private void cancelGoal() {
        if (goal == null) return;
        goal = null;
        baritone().getCustomGoalProcess().setGoal(null);
        baritone().getPathingBehavior().cancelEverything();
    }

    /** One cleaning tick; false when the pass stopped. */
    private boolean tickClean() {
        tick++;
        workCache.clear();
        if (!Speedmine.INSTANCE.isActive()) {
            stop("Paused: Speedmine was turned off.");
            return false;
        }
        String problem = safetyProblem();
        if (problem != null) {
            stop(problem, true);
            return false;
        }
        expirePending();
        checkObsidian();
        if (climbing) {
            climb();
            return isActive();
        }
        if (autoDetect.get() && tick % REDETECT_TICKS == 0) {
            redetect();
            if (!cleaning) return false;
        }
        if (!advance()) {
            // Work sent behind the cursor still waits for its answer, and ghost probes can still reveal holes.
            if (!pending.isEmpty()) return isActive();
            cancelGoal();
            if (probeGhosts() || !probeWait.isEmpty()) return isActive();
            unanswered += probesUnderYou;
            stop("Pass finished.", true);
            return false;
        }
        requestWork();
        if (!cleaning) return false;
        move();
        probeGhosts();
        return isActive();
    }

    private String safetyProblem() {
        if (mc.player.getY() < plan.config().floorY() - MAX_DROP) return "Paused: you fell more than 3 blocks below the floor.";
        if (mc.player.isInLava() || mc.player.isOnFire()) return "Paused: lava or fire.";
        if (!nearArea(mc.player.getBlockX(), mc.player.getBlockZ())) return "Paused: you left the mapped area.";
        // A pickaxe in the main inventory is moved up; with a container open it waits.
        if (!hasPickaxe() && !movePickaxe() && !pickaxeInInventory()) return "Paused: no pickaxe left.";
        return null;
    }

    private boolean hasPickaxe() {
        return InvUtils.findInHotbar(stack -> stack.is(ItemTags.PICKAXES)).found();
    }

    private boolean pickaxeInInventory() {
        for (int i = 9; i < 36; i++) if (mc.player.getInventory().getItem(i).is(ItemTags.PICKAXES)) return true;
        return false;
    }

    /**
     * Swaps a pickaxe from the main inventory into an empty hotbar slot, or else one without obsidian or a totem; the
     * hotbar item takes the pickaxe's place.
     */
    private boolean movePickaxe() {
        return moveToHotbar(stack -> stack.is(ItemTags.PICKAXES));
    }

    /** The hotbar slot keeps no pickaxe, obsidian or totem; its item takes the moved one's place. */
    private boolean moveToHotbar(java.util.function.Predicate<ItemStack> wanted) {
        var inv = mc.player.getInventory();
        int source = -1, target = -1;
        for (int i = 9; i < 36 && source < 0; i++) if (wanted.test(inv.getItem(i))) source = i;
        if (source < 0) return false;
        DeepSwapManager swaps = DeepSwapManager.get();
        for (int i = 0; i < 9 && target < 0; i++) if (inv.getItem(i).isEmpty() && !swaps.reserved(i)) target = i;
        for (int i = 0; i < 9 && target < 0; i++) {
            ItemStack stack = inv.getItem(i);
            if (!swaps.reserved(i) && !isValidItem(stack) && !stack.is(ItemTags.PICKAXES)
                && !stack.is(net.minecraft.world.item.Items.TOTEM_OF_UNDYING)) target = i;
        }
        return target >= 0 && swaps.swapIntoHotbar(source, target);
    }

    private boolean nearArea(int x, int z) {
        HubConfig c = plan.config();
        int dx = x - c.centerX(), dz = z - c.centerZ();
        if (Math.max(Math.abs(dx), Math.abs(dz)) <= Math.max(c.hubRadius(), c.between()) + AREA_MARGIN) return true;
        for (HubHighway h : HubHighway.values()) {
            HubConfig.Highway spec = c.highway(h);
            if (!spec.enabled()) continue;
            int m = h.diagonal ? 2 * AREA_MARGIN : AREA_MARGIN, u = h.along(dx, dz);
            if (u > -m && h.step(u) <= spec.length() + AREA_MARGIN && Math.abs(h.lateral(dx, dz)) <= h.railingOffset() + m) return true;
        }
        return false;
    }

    private ColumnWork work(long column) {
        ColumnWork w = workCache.get(column);
        if (w == null) {
            w = HubWorkOrder.column(plan, this::kindAt, HubWorkOrder.unpackX(column), HubWorkOrder.unpackZ(column),
                repairFloor.get(), repairRailings.get(), repairBetween.get());
            workCache.put(column, w);
        }
        return w;
    }

    private Target openTarget(ColumnWork work) {
        boolean underLiquid = false;
        for (Target t : work.targets()) {
            long key = BlockPos.asLong(t.x(), t.y(), t.z());
            if (givenUp.contains(key)) continue;
            // The last plug of a liquid that kept flowing back stays.
            if (t.action() == Action.MINE && fills.get(key) >= RETRIES) {
                giveUp(t, key, Skip.LIQUID);
                continue;
            }
            if (!noObsidian) {
                if (HubWorkOrder.places(t.action())) return t;
                Target plug = edgeLiquid(t);
                if (plug == null) return t;
                if (!givenUp.contains(BlockPos.asLong(plug.x(), plug.y(), plug.z()))) return plug;
                giveUp(t, key, Skip.LIQUID);
                continue;
            }
            // Without obsidian a liquid can't be filled, mining next to or under one lets it flow in, and a repair's
            // mine would leave a hole.
            boolean liquid = t.action() == Action.FILL_THEN_MINE;
            if (!underLiquid && !liquid && !HubWorkOrder.places(t.action()) && t.action() != Action.MINE_THEN_PLACE
                && !touchesLiquid(t)) return t;
            underLiquid |= liquid;
            deferred.put(key, part(t));
        }
        return null;
    }

    private void giveUp(Target t, long key, Skip reason) {
        if (!givenUp.add(key)) return;
        summary.skip(part(t), reason, 1);
    }

    /** Liquid beside or above the block, outside the cleared space: plugged before mining lets it in. */
    private Target edgeLiquid(Target t) {
        for (Direction d : Direction.values()) {
            if (d == Direction.DOWN) continue;
            int x = t.x() + d.getStepX(), y = t.y() + d.getStepY(), z = t.z() + d.getStepZ();
            if (plan.classify(x, y, z) != Category.NONE || mc.level.getFluidState(new BlockPos(x, y, z)).isEmpty()) continue;
            return new Target(x, y, z, Action.FILL_THEN_MINE);
        }
        return null;
    }

    private boolean touchesLiquid(Target t) {
        BlockPos pos = new BlockPos(t.x(), t.y(), t.z());
        for (Direction d : Direction.values()) if (!mc.level.getFluidState(pos.relative(d)).isEmpty()) return true;
        return false;
    }

    /** Warns once when obsidian runs out, and again when it is back. */
    private void checkObsidian() {
        boolean none = obsidianCount() == 0;
        if (none == noObsidian) return;
        noObsidian = none;
        if (none) {
            warning("No %s left: repairs, liquids and blocks next to liquids are skipped; mining goes on.", validName());
            return;
        }
        info("%s found: repairs resume.", validName());
        // Earlier bands stay skipped; this band is searched again.
        skipDeferred(b -> b < segment);
        deferred.clear();
        clean.clear();
        column = 0;
        focus = NO_COLUMN;
    }

    private void skipDeferred(java.util.function.IntPredicate bands) {
        var it = deferred.long2ObjectEntrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            long key = e.getLongKey();
            String part = e.getValue();
            if (!bands.test(bandOf.getOrDefault(HubWorkOrder.pack(BlockPos.getX(key), BlockPos.getZ(key)), -1))) continue;
            it.remove();
            skipNoObsidian(key, part);
        }
    }

    private void skipNoObsidian(long key, String part) {
        if (!givenUp.add(key)) return;
        summary.skip(part, Skip.NO_OBSIDIAN, 1);
    }

    private boolean pendingIn(int x, int z) {
        for (long key : pending.keySet()) if (BlockPos.getX(key) == x && BlockPos.getZ(key) == z) return true;
        return false;
    }

    /** Moves the cursor past finished columns; false when the pass is complete. */
    private boolean advance() {
        int budget = ADVANCE_BUDGET;
        while (segment < segments.size()) {
            long[] columns = segments.get(segment).columns();
            if (column >= columns.length) {
                int done = segment;
                skipDeferred(b -> b <= done);
                segment++;
                column = 0;
                focus = NO_COLUMN;
                resetColumn();
                // A goal from the finished band would keep walking toward it.
                cancelGoal();
                continue;
            }
            if (budget-- <= 0) return true;
            if (unloadedSkipped.contains(columns[column])) {
                column++;
                continue;
            }
            ColumnWork work = work(columns[column]);
            if (openTarget(work) != null) {
                // Seen clean earlier (e.g. no obsidian next to a liquid that is gone): the search must find it again.
                clean.remove(columns[column]);
                return true;
            }
            if (work.unloaded() || pendingIn(HubWorkOrder.unpackX(columns[column]), HubWorkOrder.unpackZ(columns[column]))) return true;
            String name = part(columns[column]);
            if (counted.add(columns[column])) work.skips().forEach((reason, n) -> summary.skip(name, reason, n));
            column++;
        }
        return rewind();
    }

    /** Goes back to the earliest band with new work behind the cursor; false when there is none. */
    private boolean rewind() {
        int band = -1;
        for (var it = revisit.iterator(); it.hasNext(); ) {
            long c = it.nextLong();
            it.remove();
            int b = bandOf.get(c);
            ColumnWork w = work(c);
            if (!w.unloaded()) unloadedSkipped.remove(c);
            if ((band < 0 || b < band) && openTarget(w) != null) band = b;
        }
        if (band < 0) return false;
        segment = band;
        column = 0;
        focus = NO_COLUMN;
        resetColumn();
        return true;
    }

    /** Ticks waited on this target; another target starts over. */
    private int waited(long key) {
        if (key != placeWaitKey) {
            placeWaitKey = key;
            placeWait = 0;
        }
        return ++placeWait;
    }

    private void resetColumn() {
        moveFailures = unloadedTicks = unloadedNearTicks = blockedTicks = placeWait = 0;
        groupFailed = false;
    }

    /** Requests breaks and sends placements for the topmost open target of each column in reach, nearest first. */
    private void requestWork() {
        // Nothing new while a goal is active: Baritone could walk onto a block that is still breaking.
        if (goal != null) return;
        int sent = 0, placed = 0, mines = pendingMines();
        boolean mineBusy = false;
        for (long c : columnsNear(mc.player.getX(), mc.player.getZ(), REACH_COLUMNS)) {
            if (sent >= breaksPerTick.get() && placed >= placesPerTick.get()) break;
            Target t = openTarget(work(c));
            if (t == null) continue;
            String name = part(c);
            long key = BlockPos.asLong(t.x(), t.y(), t.z());
            // Top down: a block above may only look broken until the server answers.
            if (pending.containsKey(key) || pendingAbove(t) || blockedByPlayer(t) || selfBlocks(t)) continue;
            if (HubWorkOrder.places(t.action())) {
                if (placed >= placesPerTick.get()) continue;
                if (tryPlace(t, name)) placed++;
                if (!cleaning) return;
                continue;
            }
            if (mineBusy || sent >= breaksPerTick.get() || mines >= MAX_PENDING) continue;
            BlockPos pos = BlockPos.of(key);
            if (mineOutOfReach(pos)) continue;
            // A repair's break needs a block left for the hole it makes.
            if (t.action() == Action.MINE_THEN_PLACE && spareBlocks() <= 0) continue;
            // Queued by you or another module: Clean waits for it but never cancels it.
            boolean foreign = Speedmine.INSTANCE.isMining(pos);
            Speedmine.INSTANCE.requestBreak(pos);
            // Speedmine drops requests while busy without a queue.
            if (!Speedmine.INSTANCE.isMining(pos) && !mc.level.getBlockState(pos).isAir()) {
                if (lastBusy != key) busyTicks = 0;
                lastBusy = key;
                if (++busyTicks < BUSY_TICKS) {
                    mineBusy = true;
                    continue;
                }
                // Refused for too long: count an attempt and try the next block.
                busyTicks = 0;
                attempts.addTo(key, 1);
                failed(key, name, false);
                continue;
            }
            busyTicks = 0;
            if (foreign) foreignMines.add(key);
            else foreignMines.remove(key);
            pending.put(key, new Pending(name, t.action(), tick, false, false));
            attempts.addTo(key, 1);
            sent++;
            mines++;
        }
    }

    private boolean pendingAbove(Target t) {
        for (long key : pending.keySet()) {
            if (BlockPos.getX(key) == t.x() && BlockPos.getZ(key) == t.z() && BlockPos.getY(key) > t.y()) return true;
        }
        return false;
    }

    /** Valid blocks not yet promised to a sent placement, a repair break or a hole one left. */
    private int spareBlocks() {
        reconcileSlotUses();
        int reserved = slotUses.size();
        for (Pending p : pending.values()) if (!p.place() && p.action() == Action.MINE_THEN_PLACE) reserved++;
        // Kept while its placement is in flight: a refused one still needs the block.
        repairHoles.removeIf(k -> givenUp.contains(k)
            || kindAt(BlockPos.getX(k), BlockPos.getY(k), BlockPos.getZ(k)) == BlockKind.VALID);
        return obsidianCount() - reserved - repairHoles.size();
    }

    private int pendingMines() {
        int n = 0;
        for (Pending p : pending.values()) if (!p.place()) n++;
        return n;
    }

    /**
     * Sends one placement for the target, or for a helper block under it when nothing can be clicked; false when nothing
     * was sent.
     */
    private boolean tryPlace(Target t, String name) {
        long key = BlockPos.asLong(t.x(), t.y(), t.z());
        BlockPos pos = BlockPos.of(key);
        placeStuck.remove(key);
        if (t.action() == Action.FILL_THEN_MINE && fills.get(key) >= RETRIES) {
            givenUp.add(key);
            summary.skip(name, Skip.LIQUID, 1);
            return false;
        }
        // A repair break's block is promised to its hole.
        if (!repairHoles.contains(key) && spareBlocks() <= 0) return false;
        if (pending.values().stream().filter(Pending::place).count() >= MAX_UNANSWERED_PLACES) return false;
        // Room is kept for the tracker's probes about unanswered placements, which go out next tick.
        if (useRoom() <= PacketPlaceTracker.dueWithin(USE_WINDOW_TICKS)) return false;
        if (probeEcho.containsKey(key)) return false;
        if (!canPlaceAt(pos)) {
            // A mob in the spot, or a send still waiting for its answer.
            placeStuck.put(key, Skip.REFUSED);
            return false;
        }
        BlockPos at = pos;
        BlockHitResult hit = placeHit(pos);
        if (hit == null && !airPlace.get() && supportSpot(pos.below())) {
            hit = placeHit(pos.below());
            at = pos.below();
            if (probeEcho.containsKey(at.asLong())) return false;
        }
        if (hit == null && airPlace.get()) {
            Vec3 eye = mc.player.getEyePosition();
            BlockHitResult air = HighwayBuilderTHM.packetAirPlaceHit(pos, eye, false);
            double reach = mc.player.blockInteractionRange();
            if (eye.distanceToSqr(air.getLocation()) <= reach * reach) hit = air;
        }
        if (hit == null) {
            placeStuck.put(key, Skip.NO_SUPPORT);
            return false;
        }
        // None usable while a container is open: wait.
        int slot = obsidianSlot();
        if (slot < 0) return false;
        if (!sendPlace(at, hit, slot)) {
            placeStuck.put(key, Skip.REFUSED);
            return false;
        }
        long targetKey = at.asLong();
        if (key == placeWaitKey) placeWait = 0;
        // A helper spot that needs repairing anyway counts as a repair.
        boolean support = at != pos && !HubWorkOrder.mustBeValid(plan, at.getX(), at.getY(), at.getZ(),
            repairFloor.get(), repairRailings.get(), repairBetween.get());
        pending.put(targetKey, new Pending(name, at != pos ? Action.PLACE : t.action(), tick, true, support));
        attempts.addTo(targetKey, 1);
        return true;
    }

    private boolean sendPlace(BlockPos target, BlockHitResult click, int slot) {
        boolean[] sent = {false};
        // Sequenced: unsequenced sends went unanswered 10-19% of the time, against 0-1%.
        if (slot == OFFHAND) sent[0] = PlacementUtils.sendPlacement(target, click, InteractionHand.OFF_HAND, PacketPlacementSettings.Mode.Direct);
        else InventoryManager.withItem(this, slot, true, SwapManager.SURROUND,
            () -> sent[0] = PlacementUtils.sendPlacement(target, click, InteractionHand.MAIN_HAND, PacketPlacementSettings.Mode.Direct));
        if (!sent[0]) return false;
        PacketPlaceTracker.markSent(target, PacketPlaceTracker.DEFAULT_RESEND_TICKS);
        slotUses.add(slot, slotStack(slot).getCount(), tick);
        return true;
    }

    /**
     * HighwayBuilder's ghost block check: valid floor, railing and repaired ground in reach is re-asked from the server
     * every {@link #REPROBE_TICKS}; an air answer turns the ghost into air client-side, so it gets repaired.
     * True while blocks in reach are still to be asked.
     */
    private boolean probeGhosts() {
        for (var it = probeWait.long2IntEntrySet().fastIterator(); it.hasNext(); ) {
            var e = it.next();
            if (tick - e.getIntValue() < PROBE_TIMEOUT) continue;
            // Not asked again before REPROBE_TICKS, so a probe that never gets an answer can't hold the pass open.
            unanswered++;
            it.remove();
        }
        probeEcho.values().removeIf(sent -> tick - sent >= PROBE_TIMEOUT);
        probesUnderYou = 0;
        if (!ghostCheck.get()) return false;
        Vec3 eye = mc.player.getEyePosition();
        double reach = mc.player.blockInteractionRange();
        int r = (int) Math.ceil(reach), floor = plan.config().floorY();
        int px = mc.player.getBlockX(), pz = mc.player.getBlockZ();
        AABB box = mc.player.getBoundingBox();
        List<BlockPos> ask = new ArrayList<>();
        for (int x = px - r; x <= px + r; x++) {
            for (int z = pz - r; z <= pz + r; z++) {
                if (!bandOf.containsKey(HubWorkOrder.pack(x, z))) continue;
                boolean under = x < box.maxX && x + 1 > box.minX && z < box.maxZ && z + 1 > box.minZ;
                for (int y = floor; y <= floor + 1; y++) {
                    long key = BlockPos.asLong(x, y, z);
                    if (probeWait.containsKey(key) || probedAt.containsKey(key) && tick - probedAt.get(key) < REPROBE_TICKS) continue;
                    if (eye.distanceToSqr(x + 0.5, y + 0.5, z + 0.5) > reach * reach) continue;
                    if (kindAt(x, y, z) != BlockKind.VALID || !HubWorkOrder.mustBeValid(plan, x, y, z,
                        repairFloor.get(), repairRailings.get(), repairBetween.get())) continue;
                    // A ghost answered under you drops you into the hole; it is asked once you step off.
                    if (under) probesUnderYou++;
                    else ask.add(new BlockPos(x, y, z));
                }
            }
        }
        if (ask.isEmpty()) return false;
        if (PacketPlaceTracker.inertHand() == null) {
            if (handWait++ == 0) warning("Ghost check waits for an empty hand, pickaxe or totem.");
            if (handWait < HAND_WAIT) return true;
            // Unattended passes must still end: these blocks count as unverified.
            for (BlockPos pos : ask) probedAt.put(pos.asLong(), tick);
            unanswered += ask.size();
            return false;
        }
        handWait = 0;
        // Found while walking, a ghost could be left behind unrepaired.
        if (goal != null || pendingMines() < pending.size()
            || useRoom() - PacketPlaceTracker.dueWithin(USE_WINDOW_TICKS) <= PROBE_ROOM) return true;
        List<BlockPos> send = new ArrayList<>();
        List<GhostBlockProbe.Probe> probes = GhostBlockProbe.plan(ask);
        for (int i = 0; i < Math.min(PROBES_PER_TICK, probes.size()); i++) {
            send.add(probes.get(i).pos());
            if (ask.contains(probes.get(i).other())) send.add(probes.get(i).other());
        }
        PacketPlaceTracker.sendProbes(send);
        for (BlockPos pos : send) {
            probedAt.put(pos.asLong(), tick);
            probeWait.put(pos.asLong(), tick);
        }
        for (GhostBlockProbe.Probe probe : GhostBlockProbe.plan(send)) {
            if (!send.contains(probe.other())) probeEcho.put(probe.other().asLong(), tick);
        }
        return true;
    }

    /** Climbing out of a pit: Baritone may place valid blocks until the feet are above the floor. */
    private void startClimb() {
        cancelGoal();
        // Baritone builds from the hotbar or the offhand; findInHotbar also checks the offhand.
        if (!InvUtils.findInHotbar(this::isValidItem).found() && !moveToHotbar(this::isValidItem)) {
            stop("Stuck in a hole below the floor.", true);
            return;
        }
        var s = BaritoneAPI.getSettings();
        savedThrowaway = s.acceptableThrowawayItems.value;
        climbThrowaway = validBlocks.get().stream().map(Block::asItem).toList();
        s.acceptableThrowawayItems.value = climbThrowaway;
        climbSavedPlace = s.allowPlace.value;
        s.allowPlace.value = true;
        climbing = true;
        climbTick = tick;
        int floor = plan.config().floorY();
        baritone().getCustomGoalProcess().setGoalAndPath(
            new AreaGoal(mc.player.getBlockX(), mc.player.getBlockZ(), 1, 0, floor + 1, floor + 3));
    }

    private void climb() {
        IBaritone b = baritone();
        boolean busy = b.getPathingBehavior().isPathing() || b.getPathingBehavior().getInProgress().isPresent();
        if (mc.player.onGround() && BlockPos.containing(mc.player.position().add(0, 0.01, 0)).getY() > plan.config().floorY()) {
            endClimb();
        } else if (tick - climbTick > CLIMB_LIMIT || (!busy && tick - climbTick > 20)) {
            endClimb();
            stop("Stuck in a hole below the floor.", true);
        }
    }

    private void endClimb() {
        if (!climbing) return;
        climbing = false;
        var s = BaritoneAPI.getSettings();
        // Turned off during the climb: your edit, which the pass restore must keep too.
        if (s.allowPlace.value) s.allowPlace.value = climbSavedPlace;
        else savedPlace = false;
        if (s.acceptableThrowawayItems.value == climbThrowaway) s.acceptableThrowawayItems.value = savedThrowaway;
        baritone().getCustomGoalProcess().setGoal(null);
        baritone().getPathingBehavior().cancelEverything();
    }

    private boolean canPlaceAt(BlockPos pos) {
        return !pending.containsKey(pos.asLong()) && !givenUp.contains(pos.asLong()) && PacketPlaceTracker.canSend(pos)
            && mc.level.getBlockState(pos).canBeReplaced()
            && mc.level.isUnobstructed(Blocks.OBSIDIAN.defaultBlockState(), pos, CollisionContext.empty());
    }

    /** A helper block under a target: never in the cleared volume, where it would be mined again. */
    private boolean supportSpot(BlockPos pos) {
        Category c = plan.classify(pos.getX(), pos.getY(), pos.getZ());
        return c != Category.CLEAR && c != Category.BETWEEN && kindAt(pos.getX(), pos.getY(), pos.getZ()) != BlockKind.UNLOADED
            && canPlaceAt(pos);
    }

    /** The in-reach support face nearest to the eye, or null. */
    private BlockHitResult placeHit(BlockPos pos) {
        Vec3 eye = mc.player.getEyePosition();
        double reach = mc.player.blockInteractionRange(), bestD = reach * reach;
        BlockHitResult best = null;
        for (Direction side : Direction.values()) {
            BlockPos support = pos.relative(side);
            // A block being mined is no support.
            BlockState supportState = mc.level.getBlockState(support);
            if (pending.containsKey(support.asLong()) || PORTALS.contains(supportState.getBlock())
                || !PlacementUtils.isSupportBlock(supportState)) continue;
            BlockHitResult hit = PlacementUtils.packetPlacementHit(pos, side);
            double d = eye.distanceToSqr(hit.getLocation());
            if (d <= bestD) {
                bestD = d;
                best = hit;
            }
        }
        return best;
    }

    private int useRoom() {
        long now = System.nanoTime();
        while (!useSends.isEmpty() && now - useSends.firstLong() >= USE_WINDOW_NANOS) useSends.dequeueLong();
        return USE_BUDGET - useSends.size();
    }

    @EventHandler
    private void onSent(PacketEvent.Sent event) {
        if (cleaning && (event.packet instanceof ServerboundUseItemOnPacket || event.packet instanceof ServerboundUseItemPacket)) {
            useSends.enqueue(System.nanoTime());
        }
    }

    private boolean isValidItem(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem() instanceof BlockItem item && validBlocks.get().contains(item.getBlock());
    }

    /**
     * Offhand, hotbar, then main inventory while no container is open, skipping stacks already used up by placements
     * the server has not counted yet; -1 when none is usable now.
     */
    private int obsidianSlot() {
        reconcileSlotUses();
        if (hasItemsLeft(OFFHAND)) return OFFHAND;
        for (int i = 0; i < 9; i++) if (hasItemsLeft(i)) return i;
        if (mc.player.containerMenu != mc.player.inventoryMenu || !mc.player.containerMenu.getCarried().isEmpty()) return -1;
        for (int i = 9; i < 36; i++) if (hasItemsLeft(i)) return i;
        return -1;
    }

    private void reconcileSlotUses() {
        slotUses.reconcile(tick, slot -> slotStack(slot).getCount());
    }

    private boolean hasItemsLeft(int slot) {
        ItemStack stack = slotStack(slot);
        if (!isValidItem(stack)) return false;
        return stack.getCount() > slotUses.inSlot(slot);
    }

    private ItemStack slotStack(int slot) {
        return slot == OFFHAND ? mc.player.getOffhandItem() : mc.player.getInventory().getItem(slot);
    }

    private int obsidianCount() {
        int n = isValidItem(mc.player.getOffhandItem()) ? mc.player.getOffhandItem().getCount() : 0;
        for (int i = 0; i < 36; i++) if (isValidItem(mc.player.getInventory().getItem(i))) n += mc.player.getInventory().getItem(i).getCount();
        ItemStack carried = mc.player.containerMenu.getCarried();
        return isValidItem(carried) ? n + carried.getCount() : n;
    }

    private String validName() {
        return validBlocks.get().isEmpty() ? "valid blocks" : validBlocks.get().getFirst().getName().getString();
    }

    /**
     * Your own hitbox is in the way: inside a block to place, or standing on a block to mine. A block you stand on is
     * only mined above the floor with something solid right under it, so you drop one block at most; a floor block
     * never.
     */
    private boolean selfBlocks(Target t) {
        var box = mc.player.getBoundingBox();
        if (HubWorkOrder.places(t.action())) return box.intersects(t.x(), t.y(), t.z(), t.x() + 1, t.y() + 1, t.z() + 1);
        // Where you will be over the next ticks: sliding or mid-jump.
        Vec3 v = mc.player.getDeltaMovement();
        if (!underfoot(t, box.expandTowards(v.x * 3, 0, v.z * 3))) return false;
        if (t.y() <= plan.config().floorY()) return true;
        BlockPos below = new BlockPos(t.x(), t.y() - 1, t.z());
        BlockState state = mc.level.getBlockState(below);
        return pending.containsKey(below.asLong()) || state.getBlock() instanceof net.minecraft.world.level.block.FallingBlock
            || PORTALS.contains(state.getBlock()) || state.getCollisionShape(mc.level, below).isEmpty();
    }

    /** The block holds you up: under your hitbox at feet level, or under falling blocks (gravel, sand) you stand on. */
    private boolean underfoot(Target t, net.minecraft.world.phys.AABB box) {
        if (box.minX >= t.x() + 1 || box.maxX <= t.x() || box.minZ >= t.z() + 1 || box.maxZ <= t.z()) return false;
        int feet = net.minecraft.util.Mth.floor(mc.player.getY() - 0.2);
        if (t.y() > feet) return false;
        // In the air, the block you land on holds you up too.
        boolean airborne = !mc.player.onGround();
        for (int y = feet; y > t.y(); y--) {
            BlockState state = mc.level.getBlockState(new BlockPos(t.x(), y, t.z()));
            if (!(state.getBlock() instanceof net.minecraft.world.level.block.FallingBlock) && !(airborne && state.isAir())) return false;
        }
        return true;
    }

    /** Another player stands on or inside the block. */
    private boolean blockedByPlayer(Target t) {
        for (Player p : mc.level.players()) {
            if (p == mc.player) continue;
            if (p.getBoundingBox().intersects(t.x(), t.y(), t.z(), t.x() + 1, t.y() + 1.25, t.z() + 1)) return true;
        }
        return false;
    }

    private void expirePending() {
        var it = pending.long2ObjectEntrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            // fastutil entries are invalid after removal; copy them first.
            long key = e.getLongKey();
            Pending p = e.getValue();
            int age = tick - p.sentTick();
            BlockPos pos = BlockPos.of(key);
            // A placement whose tracker probe waits for room keeps waiting, up to 4 timeouts.
            if (p.place() ? age < PLACE_TIMEOUT || age < 4 * PLACE_TIMEOUT && !PacketPlaceTracker.canSend(pos) : age < 40 || (age < 600 && Speedmine.INSTANCE.isMining(pos))) continue;
            it.remove();
            // Left running, it could finish under you once walking starts.
            if (!p.place() && !foreignMines.contains(key)) Speedmine.INSTANCE.cancel(pos);
            failed(key, p.part(), p.support());
        }
    }

    private void failed(long key, String segmentName, boolean support) {
        if (attempts.get(key) < RETRIES || !givenUp.add(key)) return;
        // A helper block is not a target; its target is skipped on its own.
        if (!support) summary.skip(segmentName, Skip.REFUSED, 1);
    }

    /** Called on the client thread before a server update changes the world. */
    public void onServerBlockUpdate(ClientLevel level, BlockPos pos, BlockState state) {
        if (!cleaning || level != mc.level) return;
        long key = pos.asLong();
        long c = HubWorkOrder.pack(pos.getX(), pos.getZ());
        workCache.remove(c);
        // Gravel or a liquid can come back into a column already seen clean.
        clean.remove(c);
        if (bandOf.containsKey(c)) revisit.add(c);
        // A ghost probe's neighbour is answered with its current state, which is no answer to a send.
        boolean echo = probeEcho.containsKey(key);
        probeEcho.remove(key);
        if (probeWait.containsKey(key)) {
            probeWait.remove(key);
            if (state.canBeReplaced() && kindAt(pos.getX(), pos.getY(), pos.getZ()) == BlockKind.VALID) ghosts++;
        }
        Pending p = pending.get(key);
        if (p == null) return;
        if (echo && (p.place() ? state.canBeReplaced() : !state.isAir())) return;
        if (p.place()) {
            onPlaceAnswer(key, p, state);
            return;
        }
        // The server also answers a dig start with the current block; that is not a refusal.
        if (!state.isAir() && Speedmine.INSTANCE.isMining(pos)) return;
        pending.remove(key);
        if (state.isAir()) {
            summary.cleared(p.part(), p.action());
            if (p.action() == Action.MINE_THEN_PLACE) repairHoles.add(key);
            attempts.remove(key);
            lastClearTick = tick;
        } else {
            failed(key, p.part(), p.support());
        }
    }

    private void onPlaceAnswer(long key, Pending p, BlockState state) {
        if (state.canBeReplaced()) {
            // Flowing liquid sends its own updates; only air is a refusal.
            if (!state.isAir()) return;
            pending.remove(key);
            failed(key, p.part(), p.support());
            return;
        }
        pending.remove(key);
        attempts.remove(key);
        lastClearTick = tick;
        // Another solid block in the spot is no repair.
        if (p.support() || !validBlocks.get().contains(state.getBlock())) return;
        if (p.action() == Action.FILL_THEN_MINE) fills.addTo(key, 1);
        summary.cleared(p.part(), p.action());
    }

    private void move() {
        long current = focusColumn();
        if (current == NO_COLUMN) return;
        int x = HubWorkOrder.unpackX(current), z = HubWorkOrder.unpackZ(current);
        ColumnWork work = work(current);
        BlockPos target;
        if (work.unloaded()) {
            target = stand(x, z);
            double dx = mc.player.getX() - x - 0.5, dz = mc.player.getZ() - z - 0.5;
            ++unloadedTicks;
            if (dx * dx + dz * dz < 24 * 24 && ++unloadedNearTicks > 100) {
                skipUnloadedNear();
                return;
            }
            // Chunks are often still arriving (join, teleport); wait before walking toward them.
            if (goal == null && unloadedTicks <= UNLOADED_WAIT) return;
        } else {
            Target t = openTarget(work);
            if (t == null) return;
            BlockPos block = new BlockPos(t.x(), t.y(), t.z());
            if (selfBlocks(t)) {
                stepOff(x, z, work);
                return;
            }
            if (inReach(t, block)) {
                // Keep walking to the planned spot; stopping at the first block in reach walks one block at a time.
                if (goal != null && walking() && tick - goalTick <= goalLimit) return;
                if (goal != null) cancelGoal();
                if (blockedByPlayer(t)) {
                    if (++blockedTicks > 200) giveUpColumn(work, Skip.BLOCKED);
                } else if (HubWorkOrder.places(t.action()) && pending.isEmpty() && placeStuck.containsKey(block.asLong())
                    && waited(block.asLong()) > PLACE_WAIT) {
                    Skip reason = placeStuck.get(block.asLong());
                    givenUp.add(block.asLong());
                    summary.skip(part(t), reason, 1);
                    placeWait = 0;
                }
                return;
            }
            if (goal == null && !HubWorkOrder.standable(plan, this::kindAt, x, z)) {
                giveUpColumn(work, Skip.UNREACHABLE);
                return;
            }
            target = stand(x, z);
        }
        // Finish what is in reach before walking away from it.
        if (goal == null && !pending.isEmpty()) return;
        int range = GOAL_RANGE;
        if (!work.unloaded() && goal == null && !groupFailed) {
            List<Target> upcoming = targetsNear(x, z);
            if (!upcoming.isEmpty()) {
                HubWorkOrder.Group g = HubWorkOrder.group(upcoming, GROUP_SPAN);
                double dx = mc.player.getX() - g.x() - 0.5, dz = mc.player.getZ() - g.z() - 0.5;
                // Already standing at the group's center but still out of reach: fall back to the column.
                if (dx * dx + dz * dz > 2.25) {
                    target = stand(g.x(), g.z());
                    range = GROUP_RANGE;
                }
            }
        }
        pathTo(target, work, range);
    }

    private boolean inReach(Target t, BlockPos block) {
        if (!HubWorkOrder.places(t.action())) return !mineOutOfReach(block);
        // A clickable face is up to half a block nearer or farther than the center.
        double reach = mc.player.blockInteractionRange() - 0.5;
        return mc.player.getEyePosition().distanceToSqr(Vec3.atCenterOf(block)) <= reach * reach;
    }

    /** A break the server didn't confirm is retried from closer. */
    private boolean mineOutOfReach(BlockPos pos) {
        if (Speedmine.INSTANCE.outOfRange(pos)) return true;
        return attempts.get(pos.asLong()) > 0 && mc.player.getEyePosition().distanceToSqr(Vec3.atCenterOf(pos)) > RETRY_REACH * RETRY_REACH;
    }

    /** Walks off a block you stand on or in, then works it from beside it. */
    private void stepOff(int x, int z, ColumnWork work) {
        // Never walk while a break is running: the block could be the one you step onto.
        if (goal == null && pendingMines() > 0) return;
        if (goal == null) setGoal(stand(x, z), AWAY_RANGE, true);
        else if (goalAvoid) pathTo(goal, work, goalRange);
        else if (!walking()) cancelGoal();
    }

    private boolean walking() {
        IBaritone b = baritone();
        return b.getPathingBehavior().isPathing() || b.getPathingBehavior().getInProgress().isPresent();
    }

    /** Open targets around a column, nearest first; the column's own comes first. */
    private List<Target> targetsNear(int x, int z) {
        List<Target> out = new ArrayList<>();
        for (long c : columnsNear(x + 0.5, z + 0.5, (int) GROUP_SPAN)) {
            int cx = HubWorkOrder.unpackX(c), cz = HubWorkOrder.unpackZ(c);
            if (pendingIn(cx, cz)) continue;
            ColumnWork w = work(c);
            if (w.unloaded()) continue;
            Target t = openTarget(w);
            if (t != null) out.add(t);
        }
        return out;
    }

    /** Plan columns within r of (x, z), nearest first, whatever their band. */
    private long[] columnsNear(double x, double z, int r) {
        int bx = (int) Math.floor(x), bz = (int) Math.floor(z), n = 0;
        long[] out = new long[(2 * r + 1) * (2 * r + 1)];
        double[] dist = new double[out.length];
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                long c = HubWorkOrder.pack(bx + dx, bz + dz);
                if (!bandOf.containsKey(c)) continue;
                double ex = bx + dx + 0.5 - x, ez = bz + dz + 0.5 - z;
                // Insertion sort; at most a few hundred columns.
                double d = ex * ex + ez * ez;
                int i = n++;
                while (i > 0 && dist[i - 1] > d) {
                    out[i] = out[i - 1];
                    dist[i] = dist[i - 1];
                    i--;
                }
                out[i] = c;
                dist[i] = d;
            }
        }
        return Arrays.copyOf(out, n);
    }

    private LongOpenHashSet segmentSet() {
        if (segmentSetFor != segment || segmentSetOf != segments) {
            segmentSet.clear();
            if (segment < segments.size()) for (long c : segments.get(segment).columns()) segmentSet.add(c);
            segmentSetFor = segment;
            segmentSetOf = segments;
        }
        return segmentSet;
    }

    /** Keeps the focus column while it has work; otherwise picks the nearest open one. */
    private long focusColumn() {
        if (focus != NO_COLUMN) {
            ColumnWork w = work(focus);
            if (!unloadedSkipped.contains(focus) && (w.unloaded() || openTarget(w) != null)) return focus;
            focus = NO_COLUMN;
            if (goal != null && (goalRange != GROUP_RANGE || goalTight)) cancelGoal();
        }
        if (tick < focusRetryTick) return NO_COLUMN;
        double px = mc.player.getX(), pz = mc.player.getZ();
        LongOpenHashSet set = segmentSet();
        int bx = (int) Math.floor(px), bz = (int) Math.floor(pz);
        long best = NO_COLUMN, bestUnloaded = NO_COLUMN;
        double bestD = Double.MAX_VALUE, bestUnloadedD = Double.MAX_VALUE;
        // Rings outward, out to the far edge of the band; a ring r column center is at least r - 0.5 away.
        HubConfig cfg = plan.config();
        int limit = Math.min(FOCUS_RADIUS, Math.max(Math.abs(bx - cfg.centerX()), Math.abs(bz - cfg.centerZ()))
            + (segment + 1) * BAND + 8);
        for (int r = 0; r <= limit; r++) {
            if (best != NO_COLUMN && (r - 0.5) * (r - 0.5) > bestD) break;
            int side = Math.max(1, 2 * r);
            for (int k = 0; k < (r == 0 ? 1 : 4 * side); k++) {
                int dx, dz;
                if (r == 0) dx = dz = 0;
                else if (k < side) { dx = -r + k; dz = -r; }
                else if (k < 2 * side) { dx = r; dz = -r + k - side; }
                else if (k < 3 * side) { dx = r - (k - 2 * side); dz = r; }
                else { dx = -r; dz = r - (k - 3 * side); }
                long c = HubWorkOrder.pack(bx + dx, bz + dz);
                if (!set.contains(c) || clean.contains(c) || unloadedSkipped.contains(c)) continue;
                double ex = bx + dx + 0.5 - px, ez = bz + dz + 0.5 - pz, d = ex * ex + ez * ez;
                ColumnWork w = work(c);
                if (w.unloaded()) {
                    if (d < bestUnloadedD) {
                        bestUnloadedD = d;
                        bestUnloaded = c;
                    }
                } else if (openTarget(w) != null) {
                    if (d < bestD) {
                        bestD = d;
                        best = c;
                    }
                } else if (!pendingIn(bx + dx, bz + dz)) clean.add(c);
            }
        }
        if (best == NO_COLUMN) {
            long[] columns = segments.get(segment).columns();
            int end = Math.min(columns.length, column + FOCUS_SCAN);
            long[] open = new long[end - column];
            int n = 0;
            for (int i = column; i < end; i++) {
                long c = columns[i];
                if (clean.contains(c) || unloadedSkipped.contains(c)) continue;
                ColumnWork w = work(c);
                if (w.unloaded()) {
                    double ex = HubWorkOrder.unpackX(c) + 0.5 - px, ez = HubWorkOrder.unpackZ(c) + 0.5 - pz;
                    if (ex * ex + ez * ez < bestUnloadedD) {
                        bestUnloadedD = ex * ex + ez * ez;
                        bestUnloaded = c;
                    }
                } else if (openTarget(w) != null) open[n++] = c;
            }
            int i = HubWorkOrder.nearest(open, n, px, pz);
            best = i >= 0 ? open[i] : bestUnloaded;
        }
        if (best == NO_COLUMN) {
            focusRetryTick = tick + 10;
            return NO_COLUMN;
        }
        focus = best;
        resetColumn();
        if (goal != null && Math.hypot(goal.getX() - HubWorkOrder.unpackX(best), goal.getZ() - HubWorkOrder.unpackZ(best)) > GROUP_SPAN) {
            cancelGoal();
        }
        return focus;
    }

    /** Walking level of a column; Baritone stands on or next to it. */
    private BlockPos stand(int x, int z) {
        return new BlockPos(x, plan.config().floorY() + 1, z);
    }

    private void pathTo(BlockPos target, ColumnWork work, int range) {
        IBaritone b = baritone();
        if (goal == null) {
            setGoal(target, range);
            return;
        }
        boolean stalled = !b.getPathingBehavior().isPathing() && b.getPathingBehavior().getInProgress().isEmpty()
            && tick - goalTick > 20;
        if (!stalled && tick - goalTick <= goalLimit) return;
        if (stalled && BlockPos.containing(mc.player.position().add(0, 0.01, 0)).getY() < plan.config().floorY()) {
            // Without placing, Baritone cannot leave a 2-deep pit.
            startClimb();
            return;
        }
        if (goalRange == GROUP_RANGE && !goalTight) {
            // The group's spot did not bring the cursor block into reach; walk to its column next.
            groupFailed = true;
            cancelGoal();
            return;
        }
        BlockPos feet = BlockPos.containing(mc.player.position().add(0, 0.01, 0));
        if (stalled && !goalTight && areaGoal(goal, goalRange).isInGoal(feet.getX(), feet.getY(), feet.getZ())) {
            // Arrived but still out of reach (on a junk pile, a diagonal step-off): one step closer, at walking level.
            goalTight = true;
            goalRange--;
            goalTick = tick;
            b.getCustomGoalProcess().setGoalAndPath(areaGoal(goal, goalRange));
            return;
        }
        // Freshly cleared blocks may have opened a path; a few such retries are free.
        boolean free = tick - lastClearTick <= 40 && freeRetries++ < RETRIES;
        if (!free) moveFailures++;
        if (!free && moveFailures >= RETRIES) {
            if (work.unloaded()) skipUnloadedNear();
            else giveUpColumn(work, Skip.UNREACHABLE);
            cancelGoal();
            return;
        }
        goalTick = tick;
        b.getCustomGoalProcess().setGoalAndPath(areaGoal(goal, goalRange));
    }

    private void setGoal(BlockPos target, int range) {
        setGoal(target, range, false);
    }

    private void setGoal(BlockPos target, int range, boolean avoid) {
        goal = target;
        goalRange = range;
        goalAvoid = avoid;
        goalTight = false;
        goalTick = tick;
        freeRetries = 0;
        double dx = mc.player.getX() - target.getX() - 0.5, dz = mc.player.getZ() - target.getZ() - 0.5;
        // Walking takes about 4 ticks per block; leave room for detours.
        goalLimit = 400 + (int) (10 * Math.sqrt(dx * dx + dz * dz));
        baritone().getCustomGoalProcess().setGoalAndPath(areaGoal(target, range));
    }

    private Goal areaGoal(BlockPos target, int range) {
        int floor = plan.config().floorY();
        return new AreaGoal(target.getX(), target.getZ(), range, goalAvoid ? 2 : 0, floor - 1, goalTight ? floor + 1 : floor + 3);
    }

    /**
     * Within range of a column horizontally, at least {@code away} columns from it on some axis, feet between minY and
     * maxY; lower ground and junk piles both count.
     */
    private record AreaGoal(int x, int z, int range, int away, int minY, int maxY) implements Goal {
        @Override
        public boolean isInGoal(int px, int py, int pz) {
            long dx = px - x, dz = pz - z;
            return dx * dx + dz * dz <= (long) range * range && Math.max(Math.abs(dx), Math.abs(dz)) >= away && py >= minY && py <= maxY;
        }

        @Override
        public double heuristic(int px, int py, int pz) {
            double dx = px - x, dz = pz - z, d = Math.sqrt(dx * dx + dz * dz);
            double scale = d <= range ? 0 : (d - range) / d;
            int dy = py < minY ? minY - py : py > maxY ? py - maxY : 0;
            return GoalXZ.calculate(dx * scale, dz * scale) + dy * 2;
        }

        @Override
        public String toString() {
            return "AreaGoal{" + x + "," + z + " r=" + range + " away=" + away + " y=" + minY + ".." + maxY + "}";
        }
    }

    private void giveUpColumn(ColumnWork work, Skip reason) {
        for (Target t : work.targets()) {
            long key = BlockPos.asLong(t.x(), t.y(), t.z());
            String name = part(t);
            if (givenUp.add(key)) summary.skip(name, reason, 1);
        }
        resetColumn();
    }

    /** Skips the columns within 24 blocks that are still unloaded. */
    private void skipUnloadedNear() {
        for (long c : columnsNear(mc.player.getX(), mc.player.getZ(), 24)) {
            if (work(c).unloaded() && unloadedSkipped.add(c) && unloadedCounted.add(c)) summary.skip(part(c), Skip.UNLOADED, 1);
        }
        if (focus != NO_COLUMN && unloadedSkipped.add(focus) && unloadedCounted.add(focus)) summary.skip(part(focus), Skip.UNLOADED, 1);
        focus = NO_COLUMN;
        resetColumn();
        cancelGoal();
    }

    // ---- rendering ----

    private void clearSets() {
        validFloor.clear();
        floorRepair.clear();
        validRailing.clear();
        railingRepair.clear();
        toClear.clear();
        betweenClear.clear();
        skipped[0] = 0;
    }

    private void refreshSets() {
        clearSets();
        HubGeometry g = geometry();
        // Every position in the box is classified; keep it bounded.
        int px = mc.player.getBlockX(), pz = mc.player.getBlockZ(), r = renderRange.get();
        g.forEachInBox(px - r, pz - r, px + r, pz + r, (x, y, z, category) -> {
            if (renderedCount() >= MAX_RENDERED) return;
            Action action = g.action(x, y, z, category, kindAt(x, y, z));
            long key = BlockPos.asLong(x, y, z);
            switch (action) {
                case OK -> {
                    if (category == Category.FLOOR) validFloor.add(key);
                    else if (category == Category.RAILING) validRailing.add(key);
                }
                case PLACE, MINE_THEN_PLACE -> (category == Category.FLOOR ? floorRepair : railingRepair).add(key);
                case MINE, EXTINGUISH, FILL_THEN_MINE -> (category == Category.BETWEEN ? betweenClear : toClear).add(key);
                case SKIP -> skipped[0]++;
                case UNKNOWN -> {}
            }
        });
        if (!repairBetween.get()) return;
        int y = g.config().floorY(), cx = g.config().centerX(), cz = g.config().centerZ();
        for (int x = px - r; x <= px + r; x++) {
            for (int z = pz - r; z <= pz + r; z++) {
                if (renderedCount() >= MAX_RENDERED) return;
                if (g.classify(x, y, z) != Category.NONE || !g.inBetween(x - cx, z - cz)) continue;
                BlockKind kind = kindAt(x, y, z);
                if (kind != BlockKind.VALID && kind != BlockKind.UNLOADED && kind != BlockKind.UNBREAKABLE)
                    floorRepair.add(BlockPos.asLong(x, y, z));
            }
        }
    }

    private int renderedCount() {
        return validFloor.size() + floorRepair.size() + validRailing.size() + railingRepair.size() + toClear.size()
            + betweenClear.size();
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        render(event, 0, renderValidFloor, validFloorColor, validFloor);
        render(event, 1, renderFloorRepair, floorRepairColor, floorRepair);
        render(event, 2, renderValidRailing, validRailingColor, validRailing);
        render(event, 3, renderRailingRepair, railingRepairColor, railingRepair);
        render(event, 4, renderClear, clearColor, toClear);
        render(event, 5, renderBetween, betweenColor, betweenClear);
    }

    private void render(Render3DEvent event, int slot, Setting<Boolean> toggle, Setting<SettingColor> color, LongOpenHashSet set) {
        if (!toggle.get() || set.isEmpty()) return;
        SettingColor c = color.get();
        side.set(c);
        line.set(c.r, c.g, c.b, Math.min(255, c.a * 2 + 60));
        if (meshes[slot] == null) meshes[slot] = new RenderUtilsTHM.CachedMesh();
        meshes[slot].renderBlockSet(event, set, side, line, shapeMode.get());
    }
}
