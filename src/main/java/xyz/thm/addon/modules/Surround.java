/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */







package xyz.thm.addon.modules;

import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.PlayerUtils;
import meteordevelopment.meteorclient.utils.player.Rotations;
import meteordevelopment.meteorclient.utils.player.SlotUtils;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.orbit.EventPriority;
import meteordevelopment.meteorclient.utils.player.SwingMode;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.BundlePacket;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LevelEvent;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import xyz.thm.addon.THMAddon;
import xyz.thm.addon.settings.PacketPlacementSettings;
import xyz.thm.addon.mixin.accessor.ClientLevelPredictionAccessor;
import xyz.thm.addon.settings.DescribedOption;
import xyz.thm.addon.utils.InventoryManager;
import xyz.thm.addon.utils.MotionExtrapolation;
import xyz.thm.addon.utils.PacketPlaceTracker;
import xyz.thm.addon.utils.BreakPredictor;
import xyz.thm.addon.utils.PingTracker;
import xyz.thm.addon.utils.PlacementUtils;
import xyz.thm.addon.utils.RenderUtilsTHM;

import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

public class Surround extends Module {
    public static Surround INSTANCE;
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgShape = settings.createGroup("Shape");
    private final SettingGroup sgPlace = settings.createGroup("Placement");
    private final SettingGroup sgMovement = settings.createGroup("Movement");
    private final SettingGroup sgAdvanced = settings.createGroup("Advanced", false);
    private final SettingGroup sgRender = settings.createGroup("Render");

    private final Setting<Mode> mode = sgGeneral.add(new EnumSetting.Builder<Mode>()
        .name("mode").description("How placements are planned and repeated.")
        .defaultValue(Mode.THM).onChanged(value -> {
            if (!isActive()) return;
            reset(true);
            onActivate();
        }).build());

    private final Setting<List<Block>> blocks = sgGeneral.add(new BlockListSetting.Builder()
        .name("blocks").description("Blocks to use for surrounding.")
        .defaultValue(Blocks.OBSIDIAN, Blocks.CRYING_OBSIDIAN, Blocks.NETHERITE_BLOCK).build());

    private final PacketPlacementSettings packet = new PacketPlacementSettings(sgGeneral, this::thm);

    private final Setting<Boolean> packetOnce = sgGeneral.add(new BoolSetting.Builder()
        .name("packet-place-once").description("Wait for server confirmation before retrying.")
        .defaultValue(true).visible(() -> thm() && packet.enabled()).build());

    private final Setting<ReplaceTrigger> replaceTrigger = sgGeneral.add(new EnumSetting.Builder<ReplaceTrigger>()
        .name("replace-trigger").description("When to replace broken blocks.")
        .defaultValue(ReplaceTrigger.onPacket).visible(this::thm).build());

    private final Setting<Integer> blocksPerTick = sgGeneral.add(new IntSetting.Builder()
        .name("blocks-per-tick").description("Maximum placements per tick.")
        .defaultValue(4).min(1).sliderMax(8).visible(() -> !thm() || usesLocalPlacementRate()).build());

    private final Setting<Integer> delay = sgGeneral.add(new IntSetting.Builder()
        .name("place-delay").description("Ticks between normal placement batches.")
        .defaultValue(0).min(0).sliderMax(10).visible(() -> thm() && usesLocalPlacementRate()).build());

    private final Setting<Coverage> coverage = sgShape.add(new EnumSetting.Builder<Coverage>()
        .name("coverage").description("Which levels to surround.")
        .defaultValue(Coverage.Feet).visible(this::thm).build());

    private final Setting<Boolean> selfTrap = sgShape.add(new BoolSetting.Builder()
        .name("self-trap").description("Add walls at head height.")
        .defaultValue(false).build());

    private final Setting<Boolean> selfTrapHead = sgShape.add(new BoolSetting.Builder()
        .name("head").description("Add a roof to Self Trap.")
        .defaultValue(true).visible(selfTrap::get).build());

    private final Setting<Boolean> antiStep = sgShape.add(new BoolSetting.Builder()
        .name("anti-step").description("Add a second roof layer.")
        .defaultValue(false).visible(() -> selfTrap.get() && selfTrapHead.get()).build());

    private final Setting<Boolean> extension = sgShape.add(new BoolSetting.Builder()
        .name("extension").description("Surround entities that block your surround.")
        .defaultValue(true).visible(() -> !thm()).build());

    private final Setting<Boolean> corners = sgShape.add(new BoolSetting.Builder()
        .name("corners").description("Fill the diagonal corners.")
        .defaultValue(false).visible(() -> !thm()).build());

    private final Setting<Boolean> blocker = sgShape.add(new BoolSetting.Builder()
        .name("blocker").description("Cover every side of blocks being mined.")
        .defaultValue(false).visible(() -> !thm()).build());

    private final Setting<Expansion> expansion = sgShape.add(new EnumSetting.Builder<Expansion>()
        .name("expansion").description("When to extend the surround.")
        .defaultValue(Expansion.Edges).visible(this::thm).build());

    private final Setting<Boolean> support = sgShape.add(new BoolSetting.Builder()
        .name("support").description("Add blocks below your feet.")
        .defaultValue(true).visible(this::thm).build());

    private final Setting<Boolean> rotate = sgPlace.add(new BoolSetting.Builder()
        .name("rotate").description("Rotate toward each placement.")
        .defaultValue(true).build());

    private final Setting<Boolean> airplace = sgPlace.add(new BoolSetting.Builder()
        .name("airplace").description("Place without an adjacent block.")
        .defaultValue(false).build());

    private final Setting<Boolean> airHead = sgPlace.add(new BoolSetting.Builder()
        .name("air-head").description("Airplace one block above your head.")
        .defaultValue(false).visible(() -> !thm() && airplace.get()).build());

    private final Setting<Boolean> inventorySwap = sgPlace.add(new BoolSetting.Builder()
        .name("inventory-swap").description("Use blocks from your main inventory.")
        .defaultValue(false).build());

    private final Setting<Boolean> multitask = sgPlace.add(new BoolSetting.Builder()
        .name("multitask").description("Place while using items.")
        .defaultValue(false).build());

    private final Setting<Boolean> strict = sgPlace.add(new BoolSetting.Builder()
        .name("strict-directions").description("Require a visible support face.")
        .defaultValue(true).build());

    private final Setting<CenterMode> centerMode = sgMovement.add(new EnumSetting.Builder<CenterMode>()
        .name("center-mode").description("How to center the player.")
        .defaultValue(CenterMode.NCP).visible(this::thm).build());

    private final Setting<Boolean> phased = sgMovement.add(new BoolSetting.Builder()
        .name("phased").description("Skip centering inside solid blocks.")
        .defaultValue(false).visible(() -> thm() && centerMode.get() == CenterMode.NCP).build());

    private final Setting<Boolean> onlyOnGround = sgMovement.add(new BoolSetting.Builder()
        .name("only-on-ground").description("Only place while on the ground.")
        .defaultValue(false).build());

    private final Setting<DisableOn> disableOn = sgMovement.add(new EnumSetting.Builder<DisableOn>()
        .name("disable-on").description("When movement disables Surround.")
        .defaultValue(DisableOn.Both).build());

    private final Setting<CrystalHandling> crystalHandling = sgAdvanced.add(new EnumSetting.Builder<CrystalHandling>()
        .name("crystal-handling").description("How to handle obstructing crystals.")
        .defaultValue(CrystalHandling.Both).visible(this::thm).build());

    private final Setting<PacketEvents> packetEvents = sgAdvanced.add(new EnumSetting.Builder<PacketEvents>()
        .name("packet-events").description("Extra packets that trigger placement checks.")
        .defaultValue(PacketEvents.Both).visible(() -> thm() && replaceTrigger.get() == ReplaceTrigger.onPacket).build());

    private final Setting<Double> shiftDelay = sgAdvanced.add(new DoubleSetting.Builder()
        .name("shift-delay").description("Ticks between rejected placement retries.")
        .defaultValue(1.0).min(0).sliderMax(5).visible(this::thm).build());

    private final Setting<Integer> confirmationTimeout = sgAdvanced.add(new IntSetting.Builder()
        .name("confirmation-timeout").description("Ticks before clearing an unconfirmed placement.")
        .defaultValue(20).min(1).max(200).sliderMax(100).build());

    private final Setting<Boolean> predict = sgAdvanced.add(new BoolSetting.Builder()
        .name("predict-break").description("Keep placements arriving as a block breaks, timed to your ping.")
        .defaultValue(false).visible(() -> thm() && replaceTrigger.get() == ReplaceTrigger.onPacket).build());

    private final Setting<Integer> predictLead = sgAdvanced.add(new IntSetting.Builder()
        .name("predict-lead").description("Extra lead time in milliseconds.")
        .defaultValue(0).min(-100).sliderRange(-50, 100)
        .visible(() -> thm() && predict.get() && replaceTrigger.get() == ReplaceTrigger.onPacket).build());

    private final Setting<Boolean> tagSwitch =sgAdvanced.add(new BoolSetting.Builder()
        .name("auto-disable").description("Disable once the surround is confirmed.")
        .defaultValue(false).build());

    private final Setting<RenderStyle> renderStyle = sgRender.add(new EnumSetting.Builder<RenderStyle>()
        .name("render-style").description("How to highlight placements.")
        .defaultValue(RenderStyle.Fade).build());

    private final Setting<ShapeMode> shapeMode = sgRender.add(new EnumSetting.Builder<ShapeMode>()
        .name("shape-mode").description("Draw sides, outlines, or both.")
        .defaultValue(ShapeMode.Both).visible(() -> renderStyle.get() != RenderStyle.Off).build());

    private final Setting<SettingColor> sideColor = sgRender.add(new ColorSetting.Builder()
        .name("side-color").description("Fill color.")
        .defaultValue(new SettingColor(THMAddon.THMSideColor.r, THMAddon.THMSideColor.g, THMAddon.THMSideColor.b, THMAddon.THMSideColor.a)).visible(() -> renderStyle.get() != RenderStyle.Off && shapeMode.get() != ShapeMode.Lines).build());

    private final Setting<SettingColor> lineColor = sgRender.add(new ColorSetting.Builder()
        .name("line-color").description("Outline color.")
        .defaultValue(new SettingColor(THMAddon.THMColor.r, THMAddon.THMColor.g, THMAddon.THMColor.b, THMAddon.THMColor.a)).visible(() -> renderStyle.get() != RenderStyle.Off && shapeMode.get() != ShapeMode.Sides).build());

    private final Setting<Double> fadeTime = sgRender.add(new DoubleSetting.Builder()
        .name("fade-time").description("Fade duration in seconds.")
        .defaultValue(0.5).min(0.1).sliderMax(2).visible(() -> renderStyle.get() == RenderStyle.Fade).build());

    private final Map<BlockPos, Placement> pending = new HashMap<>();
    private final Map<BlockPos, Long> lastAttempt = new HashMap<>();
    private final Map<BlockPos, Long> mining = new HashMap<>();
    private final BreakPredictor breaks = new BreakPredictor();
    private final Map<BlockPos, Long> renderMap = new HashMap<>();
    private final PlacementBudget budget = new PlacementBudget();
    private Set<BlockPos> targets = Set.of();
    private ClientLevel world;
    private double initialY;
    private volatile int generation;
    private boolean attackedThisTick;
    private boolean antiMineHeld;
    /** Future mode: attacked crystal IDs, the last burst, and step detection. */
    private final Map<Integer, Long> attackedCrystals = new HashMap<>();
    private long lastBurst;
    private int batchSent;
    private boolean wasOnGround, stepped;

    public Surround() {
        super(THMAddon.PVP, "surround-plus", "Builds and maintains a server-confirmed surround.");
        INSTANCE = this;
    }

    @Override
    public CompoundTag toTag() {
        CompoundTag tag = super.toTag();
        tag.putInt("surround-settings-version", 2);
        return tag;
    }

    @Override
    public Module fromTag(CompoundTag tag) { return super.fromTag(migrateSettings(tag)); }

    static CompoundTag migrateSettings(CompoundTag source) {
        CompoundTag migrated = source.copy();
        Map<String, CompoundTag> values = new TreeMap<>();
        Map<String, Boolean> expanded = new HashMap<>();
        boolean resetLayout = source.getIntOr("surround-settings-version", 0) < 2;
        for (Tag entry : source.getCompoundOrEmpty("settings").getListOrEmpty("groups")) {
            if (!(entry instanceof CompoundTag group)) continue;
            expanded.put(group.getStringOr("name", ""), group.getBooleanOr("sectionExpanded", false));
            for (Tag value : group.getListOrEmpty("settings")) {
                if (value instanceof CompoundTag setting) values.put(setting.getStringOr("name", ""), setting.copy());
            }
        }
        CompoundTag legacyPlacement = values.get("place-mode");
        if (legacyPlacement != null) {
            String legacyMode = legacyPlacement.getStringOr("value", "Normal");
            putFlag(values, "packet", legacyMode.equals("Packet") || legacyMode.equals("PacketRepeat"));
            if (legacyMode.equals("PacketRepeat")) putFlag(values, "packet-place-once", false);
        }
        putChoice(values, "coverage", Coverage.values()[(oldFlag(values, "head-level", false) ? 1 : 0)
            + (oldFlag(values, "cover-head", false) ? 2 : 0)]);
        putChoice(values, "expansion", Expansion.values()[(oldFlag(values, "extend", true) ? 1 : 0)
            + (oldFlag(values, "mine-extend", false) ? 2 : 0)]);
        putChoice(values, "disable-on", DisableOn.values()[(oldFlag(values, "disable-on-jump", true) ? 1 : 0)
            + (oldFlag(values, "disable-on-y-change", true) ? 2 : 0)]);
        putChoice(values, "crystal-handling", CrystalHandling.values()[(oldFlag(values, "attack-crystals", true) ? 1 : 0)
            + (oldFlag(values, "desync-protection", true) ? 2 : 0)]);
        putChoice(values, "packet-events", PacketEvents.values()[(oldFlag(values, "pre-place-explosion", true) ? 1 : 0)
            + (oldFlag(values, "pre-place-crystal-spawn", true) ? 2 : 0)]);
        putChoice(values, "render-style", !oldFlag(values, "render", true) ? RenderStyle.Off
            : oldFlag(values, "fade", true) ? RenderStyle.Fade : RenderStyle.Static);
        if (!values.containsKey("auto-disable") && values.containsKey("tag-switch")) {
            CompoundTag renamed = values.get("tag-switch").copy();
            renamed.putString("name", "auto-disable");
            values.put("auto-disable", renamed);
        }
        Map<String, ListTag> grouped = new LinkedHashMap<>();
        for (String group : List.of("General", "Shape", "Placement", "Movement", "Advanced", "Render")) grouped.put(group, new ListTag());
        for (var entry : values.entrySet()) {
            String group = switch (entry.getKey()) {
                case "mode", "blocks", "packet", "packet-mode", "packet-place-once", "replace-trigger", "blocks-per-tick", "place-delay" -> "General";
                case "coverage", "self-trap", "head", "anti-step", "extension", "corners", "blocker", "expansion", "support" -> "Shape";
                case "rotate", "airplace", "air-head", "inventory-swap", "multitask", "strict-directions" -> "Placement";
                case "center-mode", "phased", "only-on-ground", "disable-on" -> "Movement";
                case "crystal-handling", "packet-events", "shift-delay", "confirmation-timeout", "predict-break", "predict-lead", "auto-disable" -> "Advanced";
                case "render-style", "shape-mode", "side-color", "line-color", "fade-time" -> "Render";
                default -> null;
            };
            if (group != null) grouped.get(group).add(entry.getValue());
        }
        ListTag groups = new ListTag();
        grouped.forEach((name, settings) -> {
            CompoundTag group = new CompoundTag();
            group.putString("name", name);
            group.putBoolean("sectionExpanded", resetLayout ? !name.equals("Advanced") : expanded.getOrDefault(name, !name.equals("Advanced")));
            group.put("settings", settings);
            groups.add(group);
        });
        CompoundTag settings = new CompoundTag();
        settings.put("groups", groups);
        migrated.put("settings", settings);
        migrated.putInt("surround-settings-version", 2);
        return migrated;
    }

    private static boolean oldFlag(Map<String, CompoundTag> values, String name, boolean fallback) {
        CompoundTag setting = values.get(name);
        return setting == null ? fallback : setting.getBooleanOr("value", fallback);
    }

    private static void putFlag(Map<String, CompoundTag> values, String name, boolean value) {
        if (values.containsKey(name)) return;
        CompoundTag setting = new CompoundTag();
        setting.putString("name", name);
        setting.putBoolean("value", value);
        values.put(name, setting);
    }

    private static void putChoice(Map<String, CompoundTag> values, String name, Enum<?> choice) {
        if (values.containsKey(name)) return;
        CompoundTag setting = new CompoundTag();
        setting.putString("name", name);
        setting.putString("value", choice.toString());
        values.put(name, setting);
    }

    @Override
    public void onActivate() {
        reset(false);
        world = mc.level;
        if (mc.player == null || world == null) return;
        initialY = mc.player.getY();
        if (!thm()) return;
        if (centerMode.get() == CenterMode.Teleport) PlayerUtils.centerPlayer();
        rebuildTargets();
    }

    @Override
    public void onDeactivate() {
        reset(true);
    }

    private void reset(boolean rollback) {
        generation++;
        if (rollback && world != null && world == mc.level) {
            pending.forEach(this::rollback);
        }
        pending.clear();
        lastAttempt.clear();
        mining.clear();
        breaks.clear();
        renderMap.clear();
        attackedCrystals.clear();
        lastBurst = System.nanoTime() - BURST_INTERVAL;
        wasOnGround = stepped = false;
        targets = Set.of();
        budget.reset();
        world = null;
    }

    @EventHandler
    private void onGameLeft(GameLeftEvent event) { reset(false); }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (world != mc.level) {
            reset(false);
            world = mc.level;
            if (mc.player != null) initialY = mc.player.getY();
        }
        if (mc.player == null || world == null) return;
        budget.advanceTick();
        attackedThisTick = false;
        batchSent = 0;
        expirePlacements();
        long now = System.nanoTime();
        if (thm()) mining.entrySet().removeIf(entry -> now - entry.getValue() > 2_000_000_000L);
        renderMap.entrySet().removeIf(entry -> now - entry.getValue() > fadeTime.get() * 1_000_000_000L);
        // Rebase the height once AntiMine lets go of the player.
        boolean held = PvpSync.keepsAntiMinePosition();
        if (held || antiMineHeld) initialY = mc.player.getY();
        antiMineHeld = held;
        if (!thm()) {
            // A step keeps you on the ground at both ends; falls and knockback do not.
            boolean ground = mc.player.onGround();
            stepped = ground && wasOnGround && mc.player.getY() - initialY > 0.05
                && world.noCollision(mc.player, mc.player.getBoundingBox().move(0, 1, 0));
            initialY = mc.player.getY();
            wasOnGround = ground;
        }
        if (shouldDisable()) { toggle(); return; }
        if (!thm()) { tickFuture(); return; }
        if (centerMode.get() == CenterMode.NCP && !held && !PvpSync.keepsJitter() && !Warp.steering()) center();
        rebuildTargets();
        if (!canAct()) return;
        predictBreaks();
        fill();
        if (tagSwitch.get() && !targets.isEmpty() && targets.stream().allMatch(pos ->
            !world.getBlockState(pos).canBeReplaced() && !pending.containsKey(pos))) toggle();
    }

    private boolean thm() { return mode.get() == Mode.THM; }

    private boolean shouldDisable() {
        // Knockback also moves you up, so only count upward motion without a recent hit.
        if (!thm()) return disableOn.get().jump && mc.player.hurtTime <= 4 && mc.player.getDeltaMovement().y > 0
            || disableOn.get().height && stepped;
        return (disableOn.get().jump && mc.options.keyJump.isDown())
            || (disableOn.get().height && Math.abs(mc.player.getY() - initialY) > 0.05);
    }

    private boolean canAct() {
        if (!isActive() || world == null || world != mc.level || mc.player == null || mc.gameMode == null
            || mc.getConnection() == null || shouldDisable() || (onlyOnGround.get() && !mc.player.onGround())
            || PvpSync.surroundWaits()) return false;
        int priority = InventoryManager.getInstance().getCurrentPriority();
        if (priority > InventoryManager.Priority.SURROUND) return false;
        return multitask.get() || (!mc.player.isUsingItem() && !InventoryManager.getInstance().isEating());
    }

    private void rebuildTargets() {
        Set<BlockPos> feet = footprint(mc.player.getBoundingBox(), mc.player.blockPosition(), expansion.get().edges);
        targets = plan(feet, coverage.get().eyes || selfTrap.get(),
            coverage.get().roof || selfTrap.get() && selfTrapHead.get(), airplace.get(), support.get());
        if (selfTrap.get() && selfTrapHead.get() && antiStep.get()) for (BlockPos pos : feet) targets.add(pos.above(3));
        if (expansion.get().mining) {
            for (BlockPos pos : mining.keySet()) {
                if (!targets.contains(pos)) continue;
                for (Direction side : Direction.Plane.HORIZONTAL) {
                    BlockPos extra = pos.relative(side);
                    if (!feet.contains(extra) && !feet.contains(extra.below())) targets.add(extra);
                }
            }
        }
        lastAttempt.keySet().removeIf(pos -> !targets.contains(pos) && !pending.containsKey(pos));
        mining.keySet().removeIf(pos -> !targets.contains(pos));
    }

    static Set<BlockPos> footprint(AABB bounds, BlockPos base, boolean extend) {
        return extend ? PlacementUtils.horizontalFootprint(bounds, base.getY()) : Set.of(base);
    }

    static Set<BlockPos> plan(Set<BlockPos> feet, boolean eye, boolean roof, boolean air, boolean floor) {
        Set<BlockPos> result = new LinkedHashSet<>();
        if (floor) for (BlockPos pos : feet) result.add(pos.below());
        Set<BlockPos> ring = new LinkedHashSet<>();
        for (BlockPos pos : feet) for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos next = pos.relative(side);
            if (!feet.contains(next)) ring.add(next);
        }
        result.addAll(ring);
        if (eye) for (BlockPos pos : ring) result.add(pos.above());
        if (roof && !air && !ring.isEmpty()) {
            // Build outside the player, then attach the roof to the column.
            BlockPos column = ring.iterator().next();
            result.add(column.above());
            result.add(column.above(2));
        }
        if (roof) for (BlockPos pos : feet) result.add(pos.above(2));
        return result;
    }

    private void predictBreaks() {
        if (!predict.get()) { breaks.clear(); return; }
        for (BlockPos pos : breaks.due(System.nanoTime(), lead())) {
            Placement old = pending.get(pos);
            // An early send is rejected harmlessly; resend each tick instead of waiting a round trip.
            if (old != null) {
                if (!old.speculative) continue;
                pending.remove(pos);
            }
            PacketPlaceTracker.forget(pos);
            speculate(pos, world.getBlockState(pos));
        }
    }

    private long lead() {
        return BreakPredictor.lead(PingTracker.rtt(), predictLead.get());
    }

    private void fill() {
        for (BlockPos pos : targets) tryPlace(pos);
    }

    private void tryPlace(BlockPos pos) {
        tryPlace(pos, false);
    }

    private void tryPlace(BlockPos pos, boolean immediate) {
        var mode = packet.mode();
        if (!canAct() || PlacementUtils.remainingPlacementPackets(mode) == 0 || !targets.contains(pos) || pending.containsKey(pos)
            || !world.getBlockState(pos).canBeReplaced()) return;
        if ((!packet.enabled() || packetOnce.get()) && !PacketPlaceTracker.canSend(pos)) return;
        long now = System.nanoTime();
        Long previous = lastAttempt.get(pos);
        if (!immediate && previous != null && now - previous < shiftDelay.get() * 50_000_000L) return;
        int slot = findBlock();
        if (slot == -1) return;
        ItemStack stack = slot == SlotUtils.OFFHAND ? mc.player.getOffhandItem() : mc.player.getInventory().getItem(slot);
        Block block = ((BlockItem) stack.getItem()).getBlock();
        if (!canPlace(pos, block)) return;
        BlockHitResult hit = hit(pos);
        if (hit == null) {
            if (support.get() && targets.contains(pos.below())) tryPlace(pos.below());
            return;
        }
        if (rotate.get() && !PvpSync.allowsRotation(Rotations.getYaw(hit.getLocation()), immediate)) return;
        int limit = PlacementUtils.placementsPerTick(mode, blocksPerTick.get());
        int batchDelay = immediate || mode.isPaced() ? 0 : delay.get();
        if (!budget.reserve(limit, batchDelay)) return;
        Placement placement = new Placement(world.getBlockState(pos), now);
        pending.put(pos, placement);
        int expectedGeneration = generation;
        Runnable action = () -> {
            if (generation != expectedGeneration || pending.get(pos) != placement) return;
            rebuildTargets();
            if (!canAct() || mode != packet.mode() || PlacementUtils.remainingPlacementPackets(mode) == 0 || !targets.contains(pos)) {
                cancel(pos, placement);
                return;
            }
            int actualSlot = findBlock();
            if (actualSlot == -1) { cancel(pos, placement); return; }
            ItemStack actualStack = actualSlot == SlotUtils.OFFHAND ? mc.player.getOffhandItem() : mc.player.getInventory().getItem(actualSlot);
            BlockHitResult actualHit = hit(pos);
            if (actualHit == null || !canPlace(pos, ((BlockItem) actualStack.getItem()).getBlock())) {
                cancel(pos, placement);
                return;
            }
            if (!budget.dispatch(limit, batchDelay, () -> {
                if (immediate && rotate.get()) sendRotation(actualHit);
                return sendPlacement(pos, actualHit, actualSlot, mode);
            })) {
                pending.remove(pos);
                return;
            }
            lastAttempt.put(pos, System.nanoTime());
            placement.sent = true;
            placement.started = System.nanoTime();
            BlockState predicted = world.getBlockState(pos);
            if (!packet.enabled() && !predicted.canBeReplaced()) placement.predicted = predicted;
            if (packet.enabled() && packetOnce.get()) PacketPlaceTracker.markSent(pos, confirmationTimeout.get());
            if ((renderStyle.get() != RenderStyle.Off)) renderMap.put(pos, System.nanoTime());
        };
        if (rotate.get() && !immediate) Rotations.rotate(Rotations.getYaw(hit.getLocation()), Rotations.getPitch(hit.getLocation()), 50, action);
        else action.run();
    }

    private void sendRotation(BlockHitResult hit) {
        float yaw = (float) Rotations.getYaw(hit.getLocation()), pitch = (float) Rotations.getPitch(hit.getLocation());
        mc.getConnection().send(new ServerboundMovePlayerPacket.Rot(yaw, pitch, mc.player.onGround(), mc.player.horizontalCollision));
        Rotations.serverYaw = yaw;
        Rotations.serverPitch = pitch;
    }

    private boolean usesLocalPlacementRate() {
        return !packet.mode().isPaced();
    }

    private void cancel(BlockPos pos, Placement placement) {
        if (pending.remove(pos, placement)) budget.cancel();
    }

    private boolean canPlace(BlockPos pos, Block block) {
        if (!Level.isInSpawnableBounds(pos) || !world.getWorldBorder().isWithinBounds(pos)
            || !world.getChunkSource().hasChunk(pos.getX() >> 4, pos.getZ() >> 4)
            || !world.getBlockState(pos).canBeReplaced()) return false;
        if (crystalHandling.get().attack) {
            for (var entity : world.getEntities(null, new AABB(pos))) {
                if (entity instanceof EndCrystal crystal && crystal.isAlive()) {
                    if (!attackedThisTick) {
                        mc.getConnection().send(new ServerboundAttackPacket(crystal.getId()));
                        SwingMode.Both.attackSwing(InteractionHand.MAIN_HAND);
                        attackedThisTick = true;
                    }
                    return false;
                }
            }
        }
        return world.isUnobstructed(block.defaultBlockState(), pos, CollisionContext.empty());
    }

    private BlockHitResult hit(BlockPos pos) {
        BlockHitResult hit = PlacementUtils.findSupportHit(pos, strict.get());
        if (hit != null) return hit;
        return airplace.get() && !strict.get()
            ? PlacementUtils.towardHit(pos, mc.player.getBoundingBox().getCenter()) : null;
    }

    private int findBlock() {
        if (isBlock(mc.player.getOffhandItem())) return SlotUtils.OFFHAND;
        for (int slot = 0; slot < 9; slot++) if (isBlock(mc.player.getInventory().getItem(slot))) return slot;
        if (inventorySwap.get() && mc.player.containerMenu == mc.player.inventoryMenu && mc.player.containerMenu.getCarried().isEmpty()) {
            for (int slot = 9; slot < 36; slot++) if (isBlock(mc.player.getInventory().getItem(slot))) return slot;
        }
        if (!thm()) for (int slot = 0; slot < 9; slot++) if (mc.player.getInventory().getItem(slot).is(Items.ENDER_CHEST)) return slot;
        return -1;
    }

    private boolean isBlock(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem() instanceof BlockItem item && blocks.get().contains(item.getBlock());
    }

    private boolean sendPlacement(BlockPos pos, BlockHitResult hit, int slot, PacketPlacementSettings.Mode mode) {
        InteractionHand hand = slot == SlotUtils.OFFHAND ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        if (hand == InteractionHand.OFF_HAND) return PlacementUtils.sendPlacement(pos, hit, hand, mode);
        boolean[] sent = {false};
        InventoryManager.withItem(this, slot, mode.isPacket(), xyz.thm.addon.utils.SwapManager.SURROUND, multitask.get(),
            () -> sent[0] = PlacementUtils.sendPlacement(pos, hit, hand, mode));
        return sent[0];
    }

    /** A placement into {@code pos} is awaiting the server. */
    public boolean isPlacing(BlockPos pos) {
        return isActive() && pending.containsKey(pos);
    }

    /** Called on the client thread before vanilla applies an authoritative block update. */
    public void onServerBlockUpdate(ClientLevel level, BlockPos pos, BlockState state) {
        if (!isActive() || level != world || mc.player == null) return;
        Placement early = pending.get(pos);
        if (early != null && early.speculative && state.canBeReplaced()) {
            // This is the break update following the effect, not a second placement request.
            early.speculative = false;
            early.before = state;
            ((ClientLevelPredictionAccessor) level).thm$getBlockStatePredictionHandler().updateKnownServerState(pos, state);
            PacketPlaceTracker.forget(pos);
            if (packet.enabled() && packetOnce.get()) PacketPlaceTracker.markSent(pos, confirmationTimeout.get());
            return;
        }
        Placement placement = pending.remove(pos);
        if (placement != null) {
            if (!placement.sent) budget.cancel();
            // An explicit rejection must not wait for a missing prediction ACK.
            if (placement.predicted != null && level.getBlockState(pos) == placement.predicted) level.setBlock(pos, state, 19);
        }
        PacketPlaceTracker.forget(pos);
        if (!state.canBeReplaced()) lastAttempt.remove(pos);
        if (!thm() || replaceTrigger.get() != ReplaceTrigger.onPacket || !state.canBeReplaced() || !canAct()) return;
        rebuildTargets();
        if (!targets.contains(pos)) return;
        var prediction = ((ClientLevelPredictionAccessor) level).thm$getBlockStatePredictionHandler();
        prediction.updateKnownServerState(pos, state);
        // The newly sent placement retains this packet's air state for rollback.
        level.setBlock(pos, state, 19);
        tryPlace(pos.immutable(), true);
    }

    public void onServerChunkUpdate(ClientLevel level, LevelChunk chunk) {
        if (!isActive() || level != world || chunk == null || mc.player == null) return;
        Set<BlockPos> positions = new HashSet<>(targets);
        positions.addAll(pending.keySet());
        Map<BlockPos, BlockState> received = new HashMap<>();
        for (BlockPos pos : positions) {
            if ((pos.getX() >> 4) == chunk.getPos().x() && (pos.getZ() >> 4) == chunk.getPos().z()) {
                received.put(pos, chunk.getBlockState(pos));
            }
        }
        var prediction = ((ClientLevelPredictionAccessor) level).thm$getBlockStatePredictionHandler();
        received.forEach((pos, state) -> {
            prediction.updateKnownServerState(pos, state);
            onServerBlockUpdate(level, pos, state);
        });
    }

    private void expirePlacements() {
        long now = System.nanoTime();
        var iterator = pending.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            Placement placement = entry.getValue();
            if (thm() && placement.sent && packet.enabled() && !packetOnce.get()) {
                iterator.remove();
                continue;
            }
            if (placement.predicted != null && world.getBlockState(entry.getKey()).canBeReplaced()) {
                iterator.remove();
                continue;
            }
            if (now - placement.started < confirmationTimeout.get() * 50_000_000L) continue;
            if (!placement.sent) budget.cancel();
            boolean unconfirmed = placement.predicted != null && world.getBlockState(entry.getKey()) == placement.predicted;
            rollback(entry.getKey(), placement);
            iterator.remove();
            if (unconfirmed) {
                // Ask before retrying so an unanswered airplace cannot stack another block.
                PacketPlaceTracker.markSent(entry.getKey(), confirmationTimeout.get());
                PacketPlaceTracker.sendProbes(List.of(entry.getKey()));
            }
        }
    }

    private void rollback(BlockPos pos, Placement placement) {
        if (placement.predicted == null || world.getBlockState(pos) != placement.predicted) return;
        ((ClientLevelPredictionAccessor) world).thm$getBlockStatePredictionHandler().updateKnownServerState(pos, placement.before);
        world.setBlock(pos, placement.before, 19);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    private void onReceive(PacketEvent.Receive event) {
        if (event.isCancelled()) return;
        int expectedGeneration = generation;
        Packet<?> received = event.packet;
        if (!(received instanceof BundlePacket<?>) && !isAuxiliaryPacket(received)) return;
        List<Packet<?>> auxiliary = new ArrayList<>();
        if (received instanceof BundlePacket<?> bundle) {
            for (Packet<?> packet : bundle.subPackets()) if (isAuxiliaryPacket(packet)) auxiliary.add(packet);
        } else if (isAuxiliaryPacket(received)) auxiliary.add(received);
        if (auxiliary.isEmpty()) return;
        mc.execute(() -> {
            if (generation != expectedGeneration || !isActive() || world == null || world != mc.level || mc.player == null) return;
            auxiliary.forEach(this::onAuxiliaryPacket);
        });
    }

    private static boolean isAuxiliaryPacket(Packet<?> packet) {
        return packet instanceof ClientboundBlockDestructionPacket || packet instanceof ClientboundExplodePacket
            || isBreakEffect(packet) || isMiningTick(packet)
            || packet instanceof ClientboundAddEntityPacket spawn && spawn.getType() == EntityTypes.END_CRYSTAL;
    }

    static boolean isBreakEffect(Packet<?> packet) {
        return packet instanceof ClientboundLevelEventPacket effect && effect.getType() == LevelEvent.PARTICLES_AND_SOUND_DESTROY_BLOCK;
    }

    /** Sent by 26.3 servers for every tick a block is being mined. */
    static boolean isMiningTick(Packet<?> packet) {
        return packet instanceof ClientboundLevelEventPacket effect
            && (effect.getType() == LevelEvent.PARTICLES_DESTROY_PROGRESS || effect.getType() == LevelEvent.PARTICLES_AND_SOUND_DESTROY_PROGRESS);
    }

    private void onAuxiliaryPacket(Packet<?> received) {
        if (!thm()) { onFuturePacket(received); return; }
        if (isBreakEffect(received)) {
            preplaceBreak((ClientboundLevelEventPacket) received);
        } else if (isMiningTick(received)) {
            var effect = (ClientboundLevelEventPacket) received;
            if (predict.get()) breaks.tick(effect.getPos(), effect.getType() == LevelEvent.PARTICLES_AND_SOUND_DESTROY_PROGRESS, System.nanoTime());
        } else if (received instanceof ClientboundBlockDestructionPacket crack && (expansion.get().mining || predict.get())) {
            BlockPos pos = crack.getPos().immutable();
            if (targets.contains(pos)) {
                boolean active = crack.getProgress() >= 0 && crack.getProgress() <= 9;
                if (expansion.get().mining) {
                    if (active) mining.put(pos, System.nanoTime());
                    else mining.remove(pos);
                }
                if (predict.get()) breaks.stage(pos, crack.getProgress(), System.nanoTime());
            }
        } else if (received instanceof ClientboundAddEntityPacket spawn && spawn.getType() == EntityTypes.END_CRYSTAL) {
            if (crystalHandling.get().desync) {
                AABB crystal = new AABB(spawn.getX() - 1, spawn.getY(), spawn.getZ() - 1, spawn.getX() + 1, spawn.getY() + 2, spawn.getZ() + 1);
                for (var entry : new ArrayList<>(pending.entrySet())) {
                    if (entry.getValue().predicted != null && crystal.intersects(new AABB(entry.getKey()))) {
                        rollback(entry.getKey(), entry.getValue());
                        pending.remove(entry.getKey());
                    }
                }
            }
            if (packetEvents.get().crystals && replaceTrigger.get() == ReplaceTrigger.onPacket) fill();
        } else if (received instanceof ClientboundExplodePacket && packetEvents.get().explosions && replaceTrigger.get() == ReplaceTrigger.onPacket) fill();
    }

    private void preplaceBreak(ClientboundLevelEventPacket effect) {
        BlockPos pos = effect.getPos().immutable();
        speculate(pos, Block.stateById(effect.getData()));
        // Instant rebreak gives no progress packets, so keep a placement queued at the server.
        if (predict.get() && targets.contains(pos) && canAct()) breaks.broken(pos, System.nanoTime(), lead());
    }

    /** Places into {@code pos} as if it were already air, keeping the real state for rollback. */
    private void speculate(BlockPos pos, BlockState broken) {
        if (replaceTrigger.get() != ReplaceTrigger.onPacket || !canAct()) return;
        rebuildTargets();
        if (!targets.contains(pos) || pending.containsKey(pos)) return;
        BlockState original = world.getBlockState(pos);
        if (broken.canBeReplaced() || (!original.canBeReplaced() && original.getBlock() != broken.getBlock())) return;
        Placement placed = null;
        try {
            world.setBlock(pos, Blocks.AIR.defaultBlockState(), 19);
            tryPlace(pos, true);
            placed = pending.get(pos);
            if (placed != null && placed.sent) {
                placed.before = original.canBeReplaced() ? broken : original;
                placed.speculative = true;
                ((ClientLevelPredictionAccessor) world).thm$getBlockStatePredictionHandler().updateKnownServerState(pos, placed.before);
            }
        } finally {
            if (placed == null || placed.predicted == null) world.setBlock(pos, original, 19);
        }
    }

    // ── Future mode ───────────────────────────────────────────────────────────

    /** One placement per tick is always allowed; a larger batch needs this pause. */
    private static final long BURST_INTERVAL = 300_000_000L;
    private static final Direction[] SUPPORT_SIDES = {Direction.DOWN, Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};

    private void tickFuture() {
        long now = System.nanoTime();
        attackedCrystals.values().removeIf(time -> now - time > 1_000_000_000L);
        if (!canAct()) return;
        List<BlockPos> cells = futureCells();
        if (cells.isEmpty()) {
            if (tagSwitch.get() && !targets.isEmpty() && targets.stream().noneMatch(this::isOpen)) toggle();
            return;
        }
        BlockPos first = cells.stream().map(this::nextStep).filter(Objects::nonNull).findFirst().orElse(null);
        if (first == null || findBlock() == -1) return;
        if (!rotate.get()) { placeBatch(null, null); return; }
        Vec3 aim = futureHit(first).getLocation();
        if (!PvpSync.allowsRotation(Rotations.getYaw(aim))) return;
        int expectedGeneration = generation;
        Rotations.rotate(Rotations.getYaw(aim), Rotations.getPitch(aim), 50, () -> {
            if (generation == expectedGeneration) placeBatch(null, first);
        });
    }

    private void onFuturePacket(Packet<?> received) {
        if (received instanceof ClientboundBlockDestructionPacket crack) {
            if (crack.getProgress() < 0 || crack.getProgress() > 9) mining.remove(crack.getPos());
            else if (blocker.get() && targets.contains(crack.getPos())) mining.put(crack.getPos().immutable(), System.nanoTime());
        } else if (received instanceof ClientboundExplodePacket explosion) {
            // The blast just cleared its crystal, so refill around it before the next one lands.
            BlockPos center = BlockPos.containing(explosion.center());
            placeBatch(new AABB(center).inflate(0.5, 0, 0.5).expandTowards(0, 1, 0), null);
        }
    }

    /** Places the most overdue cells. {@code aimed} is already covered by this tick's rotation. */
    private void placeBatch(AABB area, BlockPos aimed) {
        if (!canAct()) return;
        int limit = System.nanoTime() - lastBurst >= BURST_INTERVAL ? blocksPerTick.get() : 1;
        // Ticks and explosions share one allowance.
        limit = Math.min(limit, blocksPerTick.get() - batchSent);
        int sent = 0;
        for (BlockPos cell : futureCells()) {
            if (area != null && !area.intersects(new AABB(cell))) continue;
            // A support placed here makes the cell itself placeable right after.
            BlockPos previous = null;
            for (BlockPos step = nextStep(cell); step != null && !step.equals(previous) && sent < limit; step = nextStep(cell)) {
                if (!placeFuture(step, aimed)) break;
                batchSent++;
                if (++sent > 1 || area != null) lastBurst = System.nanoTime();
                if (step.equals(cell)) break;
                previous = step;
            }
            if (sent >= limit) return;
        }
    }

    private boolean placeFuture(BlockPos pos, BlockPos aimed) {
        int slot = findBlock();
        BlockHitResult hit = futureHit(pos);
        if (slot == -1 || hit == null) return false;
        if (rotate.get() && !pos.equals(aimed)) {
            if (!mc.player.onGround() || !PvpSync.allowsRotation(Rotations.getYaw(hit.getLocation()), true)) return false;
            sendRotation(hit);
        }
        long now = System.nanoTime();
        for (EndCrystal crystal : world.getEntitiesOfClass(EndCrystal.class, new AABB(pos), EndCrystal::isAlive)) {
            if (attackedCrystals.putIfAbsent(crystal.getId(), now) != null) continue;
            mc.getConnection().send(new ServerboundAttackPacket(crystal.getId()));
            SwingMode.Both.attackSwing(InteractionHand.MAIN_HAND);
        }
        BlockState before = world.getBlockState(pos);
        if (!before.canBeReplaced() && !pending.containsKey(pos)) {
            mc.gameMode.startDestroyBlock(pos, Direction.UP);
            before = world.getBlockState(pos);
            if (!before.canBeReplaced()) return false;
        }
        boolean shown = !before.canBeReplaced();
        if (!sendPlacement(pos, hit, slot, shown ? PacketPlacementSettings.Mode.Direct : PacketPlacementSettings.Mode.Normal)) return false;
        lastAttempt.put(pos, now);
        if (!shown) {
            Placement placement = new Placement(before, now);
            placement.sent = true;
            placement.hit = hit;
            BlockState predicted = world.getBlockState(pos);
            if (!predicted.canBeReplaced()) placement.predicted = predicted;
            pending.put(pos, placement);
        }
        if (renderStyle.get() != RenderStyle.Off) renderMap.put(pos, now);
        return true;
    }

    /** Open or unconfirmed cells, least recently tried first, then farthest from the player. */
    private List<BlockPos> futureCells() {
        AABB body = mc.player.getBoundingBox();
        // Half blocks count as the level above, e.g. on an ender chest.
        int y = Mth.floor(body.minY + 0.5), roofY = Mth.ceil(body.maxY - 1e-7);
        Set<BlockPos> own = PlacementUtils.horizontalFootprint(body, y), feet = own;
        if (extension.get()) {
            List<AABB> blockers = world.getEntities(mc.player, body.inflate(FUTURE_RANGE, 0, FUTURE_RANGE), Surround::blocksPlacement)
                .stream().map(MotionExtrapolation::serverBox).toList();
            feet = extendFeet(own, y, blockers, this::isOpen);
        }
        List<BlockPos> cells = new ArrayList<>(plan(feet, false, false, false, false));
        if (corners.get()) for (BlockPos pos : own) for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos corner = pos.relative(side).relative(side.getClockWise());
            if (!feet.contains(corner)) cells.add(corner);
        }
        cells.sort(Comparator.comparingDouble(pos -> -mc.player.distanceToSqr(Vec3.atCenterOf(pos))));
        targets = new LinkedHashSet<>(cells);
        mining.keySet().removeIf(pos -> !targets.contains(pos) || world.getBlockState(pos).canBeReplaced());
        if (blocker.get()) for (BlockPos pos : mining.keySet()) for (Direction side : Direction.values()) targets.add(pos.relative(side));
        if (selfTrap.get()) {
            for (BlockPos pos : plan(own, false, false, false, false)) targets.add(pos.above());
            if (selfTrapHead.get()) for (BlockPos pos : own) {
                targets.add(pos.atY(roofY));
                if (antiStep.get()) targets.add(pos.atY(roofY + 1));
            }
        }
        if (airplace.get() && airHead.get()) own.stream().map(pos -> pos.atY(roofY)).filter(this::isClear).findFirst().ifPresent(targets::add);
        lastAttempt.keySet().retainAll(targets);
        List<BlockPos> missing = new ArrayList<>(targets);
        missing.removeIf(pos -> !canFill(pos));
        missing.sort(Comparator.comparingLong(pos -> lastAttempt.getOrDefault(pos, Long.MIN_VALUE)));
        return missing;
    }

    /** Adds the footprint of every entity that stands in an open ring cell, including chains of them. */
    static Set<BlockPos> extendFeet(Set<BlockPos> feet, int y, List<AABB> blockers, Predicate<BlockPos> open) {
        Set<BlockPos> result = new LinkedHashSet<>(feet);
        List<AABB> left = new ArrayList<>(blockers);
        while (left.removeIf(box -> {
            boolean touches = plan(result, false, false, false, false).stream()
                .anyMatch(pos -> open.test(pos) && box.intersects(new AABB(pos)));
            if (touches) result.addAll(PlacementUtils.horizontalFootprint(box, y));
            return touches;
        }));
        return result;
    }

    /** The cell itself, or the next support block it needs; null when neither can be placed. */
    private BlockPos nextStep(BlockPos cell) {
        if (futureHit(cell) != null) return cell;
        return PlacementUtils.findSupportStep(cell, SUPPORT_SIDES, 3, this::canFill, pos -> futureHit(pos) != null);
    }

    private BlockHitResult futureHit(BlockPos pos) {
        Placement placement = pending.get(pos);
        // The stored click lands elsewhere once its support is gone.
        return placement != null && placement.hit != null && (placement.hit.getBlockPos().equals(pos)
            || PlacementUtils.isSupportBlock(world.getBlockState(placement.hit.getBlockPos()))) ? placement.hit : hit(pos);
    }

    private static final double FUTURE_RANGE = 4.5;

    private boolean canFill(BlockPos pos) {
        return isOpen(pos) && Level.isInSpawnableBounds(pos) && world.getWorldBorder().isWithinBounds(pos)
            && world.getChunkSource().hasChunk(pos.getX() >> 4, pos.getZ() >> 4)
            && mc.player.distanceToSqr(Vec3.atCenterOf(pos)) <= FUTURE_RANGE * FUTURE_RANGE && isClear(pos);
    }

    /** Unconfirmed placements stay open, so they are repeated until the server answers. */
    private boolean isOpen(BlockPos pos) {
        BlockState state = world.getBlockState(pos);
        return pending.containsKey(pos) || state.canBeReplaced() || state.getDestroySpeed(world, pos) == 0;
    }

    private boolean isClear(BlockPos pos) {
        AABB box = new AABB(pos);
        boolean blocked = false, freshCrystal = false;
        for (Entity entity : world.getEntities((Entity) null, box.inflate(1))) {
            if (entity instanceof EndCrystal) freshCrystal |= entity.tickCount <= 2 && entity.getBoundingBox().intersects(box);
            else if (blocksPlacement(entity) && (entity == mc.player ? entity.getBoundingBox() : MotionExtrapolation.serverBox(entity)).intersects(box)) {
                if (entity == mc.player) return false;
                blocked = true;
            }
        }
        // A crystal that just spawned here proves the other entity already left on the server.
        return !blocked || freshCrystal;
    }

    private static boolean blocksPlacement(Entity entity) {
        return entity.blocksBuilding && !entity.isRemoved() && !entity.isSpectator() && !(entity instanceof EndCrystal);
    }

    private void center() {
        if (phased.get() && PlacementUtils.isPhasing()) return;
        BlockPos pos = mc.player.blockPosition();
        double dx = pos.getX() + .5 - mc.player.getX(), dz = pos.getZ() + .5 - mc.player.getZ();
        if (Math.abs(dx) < .1 && Math.abs(dz) < .1) {
            mc.player.setDeltaMovement(0, mc.player.getDeltaMovement().y(), 0);
            return;
        }
        mc.player.setPos(mc.player.getX() + dx * .5, mc.player.getY(), mc.player.getZ() + dz * .5);
        mc.player.setDeltaMovement(0, mc.player.getDeltaMovement().y(), 0);
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        if (renderStyle.get() == RenderStyle.Off) return;
        long now = System.nanoTime();
        renderMap.forEach((pos, time) -> {
            double progress = (renderStyle.get() == RenderStyle.Fade) ? Math.clamp(1 - (now - time) / (fadeTime.get() * 1_000_000_000L), 0, 1) : 1;
            RenderUtilsTHM.renderBlockFaded(event, pos, sideColor.get(), lineColor.get(), shapeMode.get(), progress);
        });
    }

    private static class Placement {
        BlockState before;
        long started;
        BlockState predicted;
        boolean sent;
        boolean speculative;
        /** Future mode repeats this click while the prediction covers the support face. */
        BlockHitResult hit;
        Placement(BlockState before, long started) { this.before = before; this.started = started; }
    }

    static class PlacementBudget {
        private long tick, lastSend = Long.MIN_VALUE / 2;
        private int sent, reserved;
        void advanceTick() { tick++; sent = 0; }
        void reset() { tick = 0; lastSend = Long.MIN_VALUE / 2; sent = 0; reserved = 0; }
        private boolean ready(int limit, int delay) {
            return sent < limit && (tick == lastSend || tick > lastSend + delay);
        }
        boolean reserve(int limit, int delay) {
            if (sent + reserved >= limit || !ready(limit, delay)) return false;
            reserved++;
            return true;
        }
        boolean dispatch(int limit, int delay, BooleanSupplier send) {
            reserved--;
            if (!ready(limit, delay) || !send.getAsBoolean()) return false;
            sent++;
            lastSend = tick;
            return true;
        }
        void cancel() { reserved--; }
    }

    public enum Mode implements DescribedOption {
        THM("Send once, then wait for the server."),
        Future("Place in bursts and repeat until the server confirms.");
        private final String description;
        Mode(String description) { this.description = description; }
        @Override public String description() { return description; }
    }

    public enum Coverage implements DescribedOption {
        Feet(false, false, "Surround your feet."),
        Eyes(true, false, "Surround your feet and eye level."),
        Roof(false, true, "Surround your feet and add a roof."),
        Full(true, true, "Surround your feet, eye level, and roof.");
        final boolean eyes;
        final boolean roof;
        private final String description;
        Coverage(boolean eyes, boolean roof, String description) {
            this.eyes = eyes;
            this.roof = roof;
            this.description = description;
        }
        @Override public String description() { return description; }
    }

    public enum Expansion implements DescribedOption {
        None(false, false, "Use a single block footprint."),
        Edges(true, false, "Cover every block beneath your feet."),
        Mining(false, true, "Extend beside blocks being mined."),
        Both(true, true, "Cover edges and extend beside mined blocks.");
        final boolean edges;
        final boolean mining;
        private final String description;
        Expansion(boolean edges, boolean mining, String description) {
            this.edges = edges;
            this.mining = mining;
            this.description = description;
        }
        @Override public String description() { return description; }
    }

    public enum DisableOn implements DescribedOption {
        Never(false, false, "Stay enabled when you move."),
        Jump(true, false, "Disable when you jump."),
        HeightChange(false, true, "Disable when your height changes."),
        Both(true, true, "Disable on jumps or height changes.");
        final boolean jump;
        final boolean height;
        private final String description;
        DisableOn(boolean jump, boolean height, String description) {
            this.jump = jump;
            this.height = height;
            this.description = description;
        }
        @Override public String description() { return description; }
    }

    public enum CrystalHandling implements DescribedOption {
        Off(false, false, "Skip crystal-specific handling."),
        Attack(true, false, "Attack crystals blocking placement."),
        Desync(false, true, "Clear unconfirmed blocks overlapping new crystals."),
        Both(true, true, "Attack blocking crystals and clear conflicting predictions.");
        final boolean attack;
        final boolean desync;
        private final String description;
        CrystalHandling(boolean attack, boolean desync, String description) {
            this.attack = attack;
            this.desync = desync;
            this.description = description;
        }
        @Override public String description() { return description; }
    }

    public enum PacketEvents implements DescribedOption {
        None(false, false, "Skip extra explosion and crystal checks."),
        Explosions(true, false, "Also check missing blocks on explosions."),
        Crystals(false, true, "Also check missing blocks on crystal spawns."),
        Both(true, true, "Also check on explosions and crystal spawns.");
        final boolean explosions;
        final boolean crystals;
        private final String description;
        PacketEvents(boolean explosions, boolean crystals, String description) {
            this.explosions = explosions;
            this.crystals = crystals;
            this.description = description;
        }
        @Override public String description() { return description; }
    }

    public enum RenderStyle implements DescribedOption {
        Off("Hide placement highlights."),
        Static("Show highlights without fading."),
        Fade("Fade placement highlights over time.");
        private final String description;
        RenderStyle(String description) {
            this.description = description;
        }
        @Override public String description() { return description; }
    }

    public enum ReplaceTrigger implements DescribedOption {
        onPacket, onClientWorld;
        @Override public String description() {
            return this == onPacket ? "Preplace on break packets and repair client-world air." : "Place when the client world shows air.";
        }
    }

    public enum CenterMode implements DescribedOption {
        Teleport, NCP, None;
        @Override public String description() {
            return switch (this) {
                case Teleport -> "Snap to the block center when enabled.";
                case NCP -> "Move gradually toward the block center.";
                case None -> "Leave your position unchanged.";
            };
        }
    }
}
