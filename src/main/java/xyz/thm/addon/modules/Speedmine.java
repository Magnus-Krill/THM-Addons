/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */







package xyz.thm.addon.modules;

import meteordevelopment.meteorclient.events.entity.player.StartBreakingBlockEvent;
import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.mixin.ServerboundMovePlayerPacketAccessor;
import meteordevelopment.meteorclient.mixininterface.IServerboundMovePlayerPacket;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.friends.Friends;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.misc.Keybind;
import meteordevelopment.meteorclient.utils.player.Rotations;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import meteordevelopment.meteorclient.utils.world.TickRate;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.orbit.EventPriority;
import meteordevelopment.meteorclient.utils.player.SwingMode;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketType;
import net.minecraft.network.protocol.game.GamePacketTypes;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectUtil;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LevelEvent;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import xyz.thm.addon.THMAddon;
import xyz.thm.addon.mixin.accessor.ClientLevelPredictionAccessor;
import xyz.thm.addon.mixin.accessor.ClientPlayerInteractionManagerTHMAccessor;
import xyz.thm.addon.mixin.accessor.PlayerInventoryAccessor;
import xyz.thm.addon.settings.DescribedOption;
import xyz.thm.addon.system.THMSystem;
import xyz.thm.addon.utils.DeepSwapManager;
import xyz.thm.addon.utils.InventoryManager;
import xyz.thm.addon.utils.MotionExtrapolation;
import xyz.thm.addon.utils.PlacementUtils;
import xyz.thm.addon.utils.RangeUtils;
import xyz.thm.addon.utils.SwapManager;
import xyz.thm.addon.utils.ToolLatency;
import xyz.thm.addon.utils.RenderUtilsTHM;
import xyz.thm.addon.utils.ThmMembers;

import java.util.*;
import java.util.function.Function;
import java.util.function.Predicate;

import static xyz.thm.addon.THMAddon.THMColor;

//Thank you very much mushek
/** Packet miner with server-timed progress and sequenced client prediction. */
public class Speedmine extends Module {

    private final SettingGroup sgMine   = settings.getDefaultGroup();
    private final SettingGroup sgAuto   = settings.createGroup("Auto Mine", false);
    private final SettingGroup sgRender = settings.createGroup("Render");
    private final SettingGroup sgAir = settings.createGroup("Air Miner", false);

    private final Setting<Boolean> airMine = sgAir.add(new BoolSetting.Builder()
        .name("air-mine")
        .description("Mine at ground speed while airborne.")
        .defaultValue(false)
        .onChanged(enabled -> { if (!enabled) restoreAirGround(); })
        .build());

    private final Setting<Boolean> airWhileGliding = sgAir.add(new BoolSetting.Builder()
        .name("air-while-gliding")
        .description("Allow airborne mining while gliding.")
        .defaultValue(false)
        .visible(airMine::get)
        .build());

    private final Setting<Double> airMaxSpeed = sgAir.add(new DoubleSetting.Builder()
        .name("air-max-speed")
        .description("Maximum horizontal speed for ground claims.")
        .defaultValue(1).min(0).sliderRange(0, 3)
        .visible(airMine::get)
        .build());

    private final Setting<Integer> airClaimWindow = sgAir.add(new IntSetting.Builder()
        .name("air-claim-window")
        .description("Ticks to retain the mining ground claim.")
        .defaultValue(2).min(1).sliderRange(1, 10)
        .visible(airMine::get)
        .build());

    private int airClaimLeft;
    private long airClaimTick = -1;
    private boolean airInjecting;
    private Connection airClaimConnection;

    // ── Auto Mine (target selection, ported from BlackOut's AutoMine) ─────────

    public final Setting<Boolean> autoMine = sgAuto.add(new BoolSetting.Builder()
        .name("auto-mine")
        .description("Automatically pick blocks to break around nearby enemies.")
        .defaultValue(false)
        .build());

    public final Setting<Keybind> autoMineBind = sgAuto.add(new KeybindSetting.Builder()
        .name("auto-mine-bind")
        .description("Switches auto-mine on and off. Leave unbound to have auto-mine run whenever the module is on.")
        .defaultValue(Keybind.none())
        .visible(autoMine::get)
        .build());

    private final Setting<BindMode> autoMineBindMode = sgAuto.add(new EnumSetting.Builder<BindMode>()
        .name("auto-mine-bind-mode")
        .description("How the auto-mine bind works.")
        .defaultValue(BindMode.Toggle)
        .visible(() -> autoMine.get() && autoMineBind.get().isSet())
        .build());

    private final Setting<Boolean> debugAutoMine = sgAuto.add(new BoolSetting.Builder()
        .name("debug-auto-mine")
        .description("Report Auto Mine targets and idle reasons in chat.")
        .defaultValue(false)
        .onChanged(enabled -> { this.lastAutoMineStatus = null; this.nextAutoMineReportTick = 0; })
        .visible(autoMine::get)
        .build());

    public final Setting<Boolean> autoMineOnly = sgAuto.add(new BoolSetting.Builder()
        .name("auto-mine-only")
        .description("Ignore blocks you click yourself — only auto-mine targets get broken.")
        .defaultValue(false)
        .visible(autoMine::get)
        .build());

    public final Setting<Boolean> feetFirst = sgAuto.add(new BoolSetting.Builder()
        .name("feet-first")
        .description("Break the lowest targets first, so an enemy's feet go before their head. Applies to bedrock too.")
        .defaultValue(false)
        .visible(autoMine::get)
        .build());

    private final Setting<Boolean> crystalFirst = sgAuto.add(new BoolSetting.Builder()
        .name("crystal-first")
        .description("Prefer blocks next to a free crystal spot.")
        .defaultValue(true)
        .visible(autoMine::get)
        .build());

    private final Setting<Boolean> ignoreNaked = sgAuto.add(new BoolSetting.Builder()
        .name("ignore-naked")
        .description("Skip enemies without armor.")
        .defaultValue(false)
        .visible(autoMine::get)
        .build());

    private final Setting<Boolean> crawlEscape = sgAuto.add(new BoolSetting.Builder()
        .name("crawl-escape")
        .description("Mine the block that keeps you crawling while an enemy is near.")
        .defaultValue(false)
        .visible(autoMine::get)
        .build());

    public final Setting<Double> enemyRange = sgAuto.add(new DoubleSetting.Builder()
        .name("enemy-range")
        .description("How far away an enemy can be to be considered.")
        .defaultValue(10).min(1).max(20).sliderRange(1, 20)
        .visible(autoMine::get)
        .build());

    public final Setting<Boolean> antiPhase = sgAuto.add(new BoolSetting.Builder()
        .name("anti-phase")
        .description("Mine the blocks an enemy is standing inside.")
        .defaultValue(true)
        .visible(autoMine::get)
        .build());

    public final Setting<Boolean> antiSurround = sgAuto.add(new BoolSetting.Builder()
        .name("anti-surround")
        .description("Mine the blocks boxing an enemy in.")
        .defaultValue(true)
        .visible(autoMine::get)
        .build());

    public final Setting<Boolean> neverMineOwn = sgAuto.add(new BoolSetting.Builder()
        .name("never-mine-own")
        .description("Never auto-mine blocks touching you.")
        .defaultValue(true)
        .visible(autoMine::get)
        .build());

    public final Setting<Boolean> autoDoubleMine = sgAuto.add(new BoolSetting.Builder()
        .name("auto-double-mine")
        .description("Break two auto-mine targets at once, using double-break.")
        .defaultValue(true)
        .visible(autoMine::get)
        .build());

    public final Setting<Boolean> mineBedrock = sgAuto.add(new BoolSetting.Builder()
        .name("mine-bedrock")
        .description("Also target bedrock, broken vanilla-style with hand swings instead of packets.")
        .defaultValue(false)
        .visible(autoMine::get)
        .build());

    public final Setting<Boolean> bedrockOnly = sgAuto.add(new BoolSetting.Builder()
        .name("bedrock-only")
        .description("Only break bedrock, ignore every other block.")
        .defaultValue(false)
        .visible(() -> autoMine.get() && mineBedrock.get())
        .build());

    public final Setting<Boolean> bedrockWhileEating = sgAuto.add(new BoolSetting.Builder()
        .name("bedrock-while-eating")
        .description("Continue mining bedrock while eating.")
        .defaultValue(false)
        .visible(() -> autoMine.get() && mineBedrock.get())
        .build());

    public final Setting<Boolean> bedrockRotate = sgAuto.add(new BoolSetting.Builder()
        .name("bedrock-rotate")
        .description("Silently look at the bedrock before breaking it. Usually not needed.")
        .defaultValue(false)
        .visible(() -> autoMine.get() && mineBedrock.get())
        .build());

    public final Setting<Boolean> rotate = sgMine.add(new BoolSetting.Builder()
        .name("rotate")
        .description("Silently look at each block before mining it. Bedrock has its own toggle.")
        .defaultValue(true)
        .build());

    public final Setting<Boolean> grimBypass = sgMine.add(new BoolSetting.Builder()
        .name("grim-bypass")
        .description("Send STOP_DESTROY_BLOCK before START to bypass Grim's sequence check.")
        .defaultValue(true)
        .build());

    public final Setting<Boolean> doubleBreak = sgMine.add(new BoolSetting.Builder()
        .name("double-break")
        .description("Track a primary and secondary block simultaneously.")
        .defaultValue(true)
        .build());

    public final Setting<Boolean> queueEnabled = sgMine.add(new BoolSetting.Builder()
        .name("queue")
        .description("Queue extra blocks when both break slots are occupied.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> queueThrough = sgMine.add(new BoolSetting.Builder()
        .name("queue-through").description("Clicks through queued blocks to queue the next block.")
        .defaultValue(false).visible(queueEnabled::get).build());
    private final Setting<Integer> queueLimit = sgMine.add(new IntSetting.Builder()
        .name("queue-limit").description("Maximum queued mining targets.")
        .defaultValue(32).range(1, 200).sliderRange(1, 64).visible(queueEnabled::get).build());
    private final ToolLatency toolLatency = new ToolLatency();
    private boolean queueClickConsumed;

    public final Setting<Double> breakThreshold = sgMine.add(new DoubleSetting.Builder()
        .name("break-threshold")
        .description("Mining progress needed before sending STOP.")
        .defaultValue(0.7).min(0.1).max(1.0).decimalPlaces(2)
        .build());

    public final Setting<Boolean> clientPrediction = sgMine.add(new BoolSetting.Builder()
        .name("client-prediction")
        .description("Predict completed breaks locally, including rebreaks.")
        .defaultValue(true)
        .build());

    public final Setting<Boolean> autoRebreak = sgMine.add(new BoolSetting.Builder()
        .name("auto-rebreak")
        .description("Rebreak the last position if a block reappears there.")
        .defaultValue(true)
        .build());

    public final Setting<RebreakMode> rebreakMode = sgMine.add(new EnumSetting.Builder<RebreakMode>()
        .name("rebreak-mode")
        .description("How instant rebreaks wait for server confirmation.")
        .defaultValue(RebreakMode.Strong)
        .visible(autoRebreak::get)
        .build());

    public final Setting<RebreakTrigger> rebreakTrigger = sgMine.add(new EnumSetting.Builder<RebreakTrigger>()
        .name("rebreak-trigger")
        .description("Use client-world checks, optionally with early packet triggers.")
        .defaultValue(RebreakTrigger.onPacket)
        .visible(autoRebreak::get)
        .build());

    private final Setting<Boolean> debugRebreak = sgMine.add(new BoolSetting.Builder()
        .name("debug-rebreak")
        .description("Show server-confirmed rebreaks per second.")
        .defaultValue(false)
        .onChanged(enabled -> resetRebreakMonitor())
        .build());

    private final Setting<Boolean> antiBreak = sgMine.add(new BoolSetting.Builder()
        .name("anti-break")
        .description("Skip tools that are about to break.")
        .defaultValue(true)
        .build());

    private final Setting<Integer> minDurability = sgMine.add(new IntSetting.Builder()
        .name("min-durability")
        .description("Lowest remaining durability a tool may mine with.")
        .defaultValue(10)
        .sliderRange(1, 100)
        .min(1)
        .visible(antiBreak::get)
        .build());

    private final Setting<Boolean> inventoryTools = sgMine.add(new BoolSetting.Builder()
        .name("inventory-tools")
        .description("Move a better tool from the inventory into the hotbar.")
        .defaultValue(true)
        .build());

    public final Setting<Boolean> silentSwap = sgMine.add(new BoolSetting.Builder()
        .name("silent-swap")
        .description("Swap to the best tool via packet without visually changing your held item.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> readyTool = sgMine.add(new BoolSetting.Builder()
        .name("ready-tool")
        .description("Hold the tool silently while you look at a block with an empty hand.")
        .defaultValue(true)
        .visible(() -> silentSwap.get() && this.swapMode.get() != SwapMode.SameTick)
        .build());

    public final Setting<SwapMode> swapMode = sgMine.add(new EnumSetting.Builder<SwapMode>()
        .name("swap-mode")
        .description("Swap timing for instant breaks and rebreaks.")
        .defaultValue(SwapMode.Keep)
        .visible(silentSwap::get)
        .onChanged(mode -> releaseHeldSlot())
        .build());

    public final Setting<Boolean> tpsSync = sgMine.add(new BoolSetting.Builder()
        .name("tps-sync")
        .description("Match mining progress and start rate to server TPS.")
        .defaultValue(false)
        .build());

    public final Setting<Boolean> multitask = sgMine.add(new BoolSetting.Builder()
        .name("multitask")
        .description("Continue mining while using items.")
        .defaultValue(false)
        .build());

    public final Setting<Double> range = sgMine.add(new DoubleSetting.Builder()
        .name("range")
        .description("Maximum block-breaking distance.")
        .defaultValue(5.2).min(1).max(6).decimalPlaces(1)
        .build());

    private final Setting<SettingColor> renderColor = sgRender.add(new ColorSetting.Builder()
        .name("color")
        .defaultValue(THMColor)
        .build());

    private final Setting<SettingColor> bedrockColor = sgRender.add(new ColorSetting.Builder()
        .name("bedrock-color")
        .description("Color of the bedrock blocks currently being broken.")
        .defaultValue(new SettingColor(255, 70, 70, 255))
        .visible(mineBedrock::get)
        .build());

    private final Setting<ShapeMode> bedrockShape = sgRender.add(new EnumSetting.Builder<ShapeMode>()
        .name("bedrock-shape")
        .description("How the bedrock being broken is drawn.")
        .defaultValue(ShapeMode.Both)
        .visible(mineBedrock::get)
        .build());

    // ── State ─────────────────────────────────────────────────────────────────

    public static Speedmine INSTANCE;

    private MineContext primary;
    private MineContext secondary;
    public  BlockPos    lastBrokenPos;
    private BlockPos lastCrystalOpening;
    private boolean lastBreakConfirmed;
    private boolean rebreakPending;
    private boolean bypassConfirmed;
    private long rebreakDeadlineMs;
    private BlockState packetReplacement;
    private long rebreakSentTick = -1;
    private boolean rebreakPredicted;
    private Packet<?> airPacket;
    private boolean airPacketSent;
    private long rebreakMonitorStartNs;
    private int rebreakCount;
    private String rebreakRate = "0.0";
    private final RebreakConfirmations rebreakConfirmations = new RebreakConfirmations();
    private MiningAction miningAction;
    private BlockPos lastStartedPos;
    /** Primary STOP sent while the server still held a delayed break; it may have been dropped. */
    private BlockPos stopBehindDelayed;
    /** The delayed break finished; resend the STOP until it is sent. */
    private boolean resendStopDue;
    public final Deque<BlockPos> queue = new ArrayDeque<>();

    /** Tool slot owned by this miner; InventoryManager tracks the actual server slot. */
    private int heldSlot       = -1;
    private int idleTicks      = 0;
    private final List<PendingBreak> pendingBreaks = new ArrayList<>(3);
    private long lastStartCreditMs;
    private double startCredit = 1;
    private long clientTick;
    private long lastMiningActionTick;
    // The server counts whole ticks, so a START sent late in a tick still counts from its start.
    private long tickNs = System.nanoTime();
    private ItemStack attributeItem = ItemStack.EMPTY;
    private static final BlockPos NO_TARGET = new BlockPos(0, Integer.MIN_VALUE, 0);
    // Bridge diagnostics.
    private static final boolean DIAG = Boolean.getBoolean("thm.localClientBridge");
    private int diagClicks, diagQueued, diagStarts, diagStops, diagAirUpdates;
    private final ArrayDeque<String> diagEvents = new ArrayDeque<>();

    private BlockPos bedrockPos;
    private boolean  warnedSwingBlocked;
    private String autoMineStatus;
    private String lastAutoMineStatus;
    private long nextAutoMineReportTick;
    private boolean autoMineBindOn, autoMineBindDown;
    private int autoAirRejected, autoSelfRejected, autoRangeRejected, autoDisabledRejected, autoUnbreakableRejected;

    // ── Constructor ───────────────────────────────────────────────────────────

    public Speedmine() {
        super(THMAddon.PVP, "speedmine", "Grim-safe packet miner with queue and double break.");
        INSTANCE = this;
    }

    // ── Module lifecycle ──────────────────────────────────────────────────────

    @Override
    public Module fromTag(CompoundTag tag) {
        return super.fromTag(migrateSettings(tag));
    }

    static CompoundTag migrateSettings(CompoundTag tag) {
        CompoundTag migrated = tag.copy();
        for (Tag entry : migrated.getCompoundOrEmpty("settings").getListOrEmpty("groups")) {
            if (!(entry instanceof CompoundTag group) || !group.getStringOr("name", "").equals("General")) continue;
            var values = group.getListOrEmpty("settings");
            CompoundTag prediction = null;
            CompoundTag swap = null;
            Boolean legacyHold = null;
            boolean enabled = false;
            for (int i = values.size() - 1; i >= 0; i--) {
                if (!(values.get(i) instanceof CompoundTag setting)) continue;
                String name = setting.getStringOr("name", "");
                switch (name) {
                    case "client-prediction" -> {
                        prediction = setting;
                        enabled |= setting.getBooleanOr("value", false);
                    }
                    case "swap-mode" -> swap = setting;
                    case "tool-hold" -> legacyHold = setting.getBooleanOr("value", true);
                    case "instant-client-remove" -> enabled |= setting.getBooleanOr("value", false);
                    case "validate-break" -> enabled |= !setting.getBooleanOr("value", true);
                }
                if (name.equals("instant-client-remove") || name.equals("validate-break") || name.equals("remove-slow-blocks") || name.equals("tool-hold")) values.remove(i);
            }
            if (enabled) {
                if (prediction == null) {
                    prediction = new CompoundTag();
                    prediction.putString("name", "client-prediction");
                    values.add(prediction);
                }
                prediction.putBoolean("value", true);
            }
            if (swap == null && legacyHold != null) {
                swap = new CompoundTag();
                swap.putString("name", "swap-mode");
                swap.putString("value", legacyHold ? SwapMode.ToolHold.toString() : SwapMode.SameTick.toString());
                values.add(swap);
            }
            // Meteor stores enum labels.
            if (swap != null && swap.getStringOr("value", "").equals("Keep for Next Tick")) swap.putString("value", SwapMode.Keep.toString());
        }
        return migrated;
    }

    @Override
    public void onActivate() {
        airClaimLeft = 0;
        airClaimTick = -1;
        airClaimConnection = null;
        lastStartCreditMs = System.currentTimeMillis();
        startCredit = 1;
        clientTick = 0;
        lastMiningActionTick = 0;
        autoMineStatus = lastAutoMineStatus = null;
        nextAutoMineReportTick = 0;
        autoMineBindOn = autoMineBindDown = false;
        resetRebreakMonitor();
    }

    @Override
    public void onDeactivate() {
        restoreAirGround();
        releaseHeldSlot();
        DeepSwapManager.get().restore(this);
        primary            = null;
        secondary          = null;
        lastBrokenPos      = null;
        lastCrystalOpening = null;
        lastBreakConfirmed = false;
        rebreakPending = false;
        bypassConfirmed = false;
        packetReplacement = null;
        resetRebreakMonitor();
        lastStartedPos = null;
        stopBehindDelayed = null;
        resendStopDue = false;
        bedrockPos         = null;
        warnedSwingBlocked = false;
        pendingBreaks.clear();
        queue.clear();
        toolLatency.clear();
        queueClickConsumed = false;
    }

    @EventHandler
    private void onGameLeft(GameLeftEvent event) {
        heldSlot = -1;
        onDeactivate();
    }

    public boolean liftsAirMiningPenalty() {
        return isActive() && airMine.get() && mc.player != null && mc.getConnection() != null
            && canClaimAir(mc.player.onGround(), mc.player.isFallFlying(), airWhileGliding.get(),
                mc.player.isCreative(), mc.player.isSpectator(), mc.player.getDeltaMovement().horizontalDistance(), airMaxSpeed.get());
    }

    static boolean canClaimAir(boolean onGround, boolean gliding, boolean allowGliding, boolean creative,
                               boolean spectator, double speed, double maximum) {
        return !onGround && (!gliding || allowGliding) && !creative && !spectator && speed <= maximum;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    private void onAirPacket(PacketEvent.Send event) {
        if (event.isCancelled() || airInjecting || mc.player == null || mc.getConnection() == null) return;
        if (event.packet instanceof ServerboundPlayerActionPacket action
            && (action.getAction() == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK
                || action.getAction() == ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK)
            && liftsAirMiningPenalty()) {
            if (airClaimTick != clientTick) {
                // Without the claim the server mines at the airborne rate and drops the early STOP.
                if (!sendAirGround(true)) {
                    event.cancel();
                    return;
                }
                airClaimTick = clientTick;
                airClaimConnection = mc.getConnection().getConnection();
            }
            airClaimLeft = airClaimWindow.get();
        } else if (event.packet instanceof ServerboundMovePlayerPacket move && airClaimLeft > 0
            && event.connection == airClaimConnection && liftsAirMiningPenalty()) {
            ((ServerboundMovePlayerPacketAccessor) move).meteor$setOnGround(true);
        }
    }

    private boolean sendAirGround(boolean onGround) {
        airInjecting = true;
        try {
            ServerboundMovePlayerPacket packet = new ServerboundMovePlayerPacket.PosRot(mc.player.getX(), mc.player.getY(), mc.player.getZ(),
                mc.player.getYRot(), mc.player.getXRot(), onGround, mc.player.horizontalCollision);
            if (onGround) ((IServerboundMovePlayerPacket) packet).meteor$setTag(1337);
            airPacket = packet;
            airPacketSent = false;
            mc.getConnection().send(packet);
            return airPacketSent;
        } finally {
            airInjecting = false;
            airPacket = null;
        }
    }

    private void restoreAirGround() {
        Connection claimed = airClaimConnection;
        airClaimConnection = null;
        airClaimLeft = 0;
        airClaimTick = -1;
        if (claimed != null && mc.player != null && mc.getConnection() != null
            && mc.getConnection().getConnection() == claimed) sendAirGround(mc.player.onGround());
    }

    /** Called on the client thread before a server update changes the world. */
    public void onServerBlockUpdate(ClientLevel level, BlockPos pos, BlockState state) {
        if (!isActive() || level != mc.level || mc.player == null) return;
        confirmBreak(pos, state);
        CrystalAura aura = CrystalAura.activeMiningSync();
        if (aura != null) aura.onMiningOpeningAnswered(pos, state.isAir());
        if (!pos.equals(lastBrokenPos)) return;
        packetReplacement = state.isAir() ? null : state;
        if (rebreakTrigger.get() == RebreakTrigger.onPacket && packetReplacement != null) {
            tryRebreak(pos, packetReplacement, true, false);
        }
    }

    private void confirmBreak(BlockPos pos, BlockState state) {
        if (!state.isAir()) return;
        diagAirUpdates++;
        if (DIAG) diag("air " + pos.toShortString());
        boolean delayedDone = secondary != null && pos.equals(secondary.pos)
            || pendingBreaks.stream().anyMatch(pending -> pending.secondary() && pending.pos().equals(pos));
        if (rebreakConfirmations.confirm(pos, System.nanoTime())) rebreakCount++;
        if (pos.equals(lastStartedPos) && (pos.equals(lastBrokenPos) || (primary != null && pos.equals(primary.pos)))) {
            lastBrokenPos = pos.immutable();
            if (primary != null && pos.equals(primary.pos)) lastCrystalOpening = primary.crystalOpening ? lastBrokenPos : null;
            lastBreakConfirmed = true;
            if (rebreakPending) bypassConfirmed = true;
            rebreakPending = false;
        }
        pendingBreaks.removeIf(pending -> pending.pos().equals(pos));
        if (primary != null && pos.equals(primary.pos)) primary = null;
        if (secondary != null && pos.equals(secondary.pos)) secondary = null;
        if (pos.equals(stopBehindDelayed)) {
            stopBehindDelayed = null;
            resendStopDue = false;
        } else if (delayedDone && stopBehindDelayed != null) {
            resendStopDue = true;
            resendDroppedStop();
        }
    }

    /**
     * The server keeps one delayed break and ignores a STOP below 0.7 while it has one. It keeps that
     * block as its target, so a STOP after the delayed break finishes breaks it.
     */
    private void resendDroppedStop() {
        if (mc.player == null) return;
        pendingBreaks.replaceAll(this::retool);
        BlockPos pos = stopBehindDelayed;
        PendingBreak pending = pos == null || !pos.equals(lastStartedPos) ? null
            : pendingBreaks.stream().filter(p -> p.normal() && p.pos().equals(pos)).findFirst().orElse(null);
        if (pending == null || pending.state() == null) {
            stopBehindDelayed = null;
            resendStopDue = false;
            return;
        }
        if (mc.level == null || shouldPauseMining()) return;
        int slot = pending.toolSlot() >= 0 ? pending.toolSlot() : findBestToolSlot(pending.state(), 9);
        MineContext ctx = new MineContext(pos, pending.state(), true, slot);
        ctx.started = true;
        withMiningTool(ctx, silentSwap.get(), () -> ctx.stopSent = sendSequencedAction(ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK, ctx, false));
        if (!ctx.stopSent) return;
        stopBehindDelayed = null;
        resendStopDue = false;
    }

    // ── Events ────────────────────────────────────────────────────────────────

    @EventHandler
    private void onStartBreaking(StartBreakingBlockEvent event) {
        if (mc.level == null || mc.player == null) return;
        // Hands manual clicks straight back to vanilla — auto-mine owns the module
        if (!interceptsManualBreak(event.blockPos)) return;
        BlockState state = mc.level.getBlockState(event.blockPos);
        if (!BlockUtils.canBreak(event.blockPos, state)) return;
        event.cancel();
        BlockPos target = event.blockPos;
        if (isMining(target)) {
            if (!queueEnabled.get() || !queueThrough.get() || queueClickConsumed) return;
            var eye = mc.player.getEyePosition();
            var end = eye.add(mc.player.getLookAngle().scale(range.get()));
            var context = new net.minecraft.world.level.ClipContext(eye, end,
                net.minecraft.world.level.ClipContext.Block.OUTLINE, net.minecraft.world.level.ClipContext.Fluid.NONE, mc.player);
            var hit = RangeUtils.clipSkipping(mc.level, context, this::isMining);
            if (hit == null) return;
            target = hit.getBlockPos();
            state = mc.level.getBlockState(target);
            if (!BlockUtils.canBreak(target, state) || outOfRange(target)) return;
        }
        queueClickConsumed = true;
        diagClicks++;
        handleBlockClick(target, state);
    }

    /** Vanilla fires no start event while it keeps mining the same block, so one started out of range would never reach us. */
    private void takeOverVanillaBreak() {
        if (mc.gameMode == null) return;
        var gameMode = (ClientPlayerInteractionManagerTHMAccessor) mc.gameMode;
        BlockPos pos = gameMode.thm$getDestroyBlockPos();
        if (!interceptsManualBreak(pos) || !BlockUtils.canBreak(pos, mc.level.getBlockState(pos))) return;
        mc.gameMode.stopDestroyBlock();
        // Vanilla resumes a matching target even after stopping.
        gameMode.thm$setDestroyBlockPos(NO_TARGET);
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.level == null || mc.player == null) return;

        clientTick++;
        attributeItem = InventoryManager.getInstance().getServerItem();
        tickAutoMineBind();
        takeOverVanillaBreak();
        if (!mc.options.keyAttack.isDown()) queueClickConsumed = false;
        toolLatency.record(System.nanoTime(), efficiency(attributeItem), ToolLatency.window(TickRate.INSTANCE.getTickRate()));
        if (airClaimLeft > 0 && (--airClaimLeft == 0 || !liftsAirMiningPenalty())) restoreAirGround();
        long now = System.currentTimeMillis();
        startCredit = replenishStartCredit(startCredit, now - lastStartCreditMs, effectiveTps());
        lastStartCreditMs = now;
        pendingBreaks.removeIf(pending -> now >= pending.deadlineMs());
        // The server finishes a delayed break with the held tool: replace one that broke.
        pendingBreaks.replaceAll(this::retool);
        if (rebreakPending && now >= rebreakDeadlineMs) rebreakPending = false;
        updateRebreakMonitor();

        boolean paused = shouldPauseMining();
        long progressNow = tickNs = System.nanoTime();
        if (primary != null) primary.advance(progressNow, paused);
        if (secondary != null) secondary.advance(progressNow, paused);

        InventoryManager inventory = InventoryManager.getInstance();
        if (debugAutoMine.get()) {
            autoMineStatus = !autoMine.get() ? "Disabled."
                : !autoMineHeld() ? "Waiting for auto-mine-bind."
                : inventory.getCurrentPriority() > InventoryManager.Priority.NORMAL && inventory.getCurrentPriority() != InventoryManager.Priority.EATING
                    ? "Paused by another inventory action."
                    : "Paused while using an item or eating.";
        }
        if (paused) {
            releaseHeldSlot();
            boolean eating = inventory.isEating()
                || (mc.player.isUsingItem() && mc.player.getUseItem().has(DataComponents.FOOD));
            if (canMineBedrockWhileEating(bedrockWhileEating.get(), eating, inventory.getCurrentPriority())) tickAutoMine();
            else bedrockPos = null;
            return;
        }
        int validationSlot = validationToolSlot();
        if (!silentSwap.get()) {
            releaseHeldSlot();
            if (validationSlot != -1) {
                ((PlayerInventoryAccessor) mc.player.getInventory()).setSelectedSlot(validationSlot);
                if (inventory.getServerSlot() != validationSlot) inventory.setSlotForced(validationSlot);
            }
        } else if (validationSlot != -1) holdTool(validationSlot);
        else {
            boolean keeps = swapMode.get() == SwapMode.Keep || swapMode.get() == SwapMode.ToolHold;
            // The server applies Efficiency in its player tick, so the tool must be held one tick before a break finishes.
            if (primary != null && (keeps || primary.dueNextTick())) holdTool(primary.startSlot);
            else if (secondary != null && (keeps || secondary.dueNextTick())) holdTool(secondary.startSlot);
            else if (swapMode.get() == SwapMode.SameTick) releaseHeldSlot();
            else if (keeps && heldSlot != -1 && !pendingBreaks.isEmpty()) holdTool(heldSlot);
            else if (primary == null && secondary == null) {
                // Efficiency counts only after a server tick with the tool held, so swapping on the click makes the first break slow.
                int ready = readySlot();
                if (ready != -1) holdTool(ready);
            }
        }

        if (resendStopDue) resendDroppedStop();
        if (primary != null && !primary.started && !shouldRemove(primary.pos)) sendStart(primary);
        tickAutoMine();

        rebreakReplacement();

        pruneCompletedOrInvalid();

        if (secondary != null && secondary.progress() >= 1.0) finishBreak(secondary, silentSwap.get());
        if (primary != null && primary.progress() >= 1.0 && !waitsForDelayedSlot(primary)) finishBreak(primary, silentSwap.get());

        drainQueue();
    }

    @EventHandler(priority = EventPriority.LOWEST)
    private void onTickPost(TickEvent.Post event) {
        if (mc.player == null || mc.level == null) return;
        if (debugAutoMine.get()) {
            if (autoMine.get() && autoMineHeld() && miningPacketBlocked(GamePacketTypes.SERVERBOUND_PLAYER_ACTION)) {
                autoMineStatus = "Paket Limiter blocks mining actions.";
            }
            if (autoMineStatus != null && !autoMineStatus.equals(lastAutoMineStatus) && clientTick >= nextAutoMineReportTick) {
                info("Auto Mine: %s", autoMineStatus);
                lastAutoMineStatus = autoMineStatus;
                nextAutoMineReportTick = clientTick + 40;
            }
        }
        // Placers can refill predicted air after our Pre handler.
        rebreakReplacement();
        boolean mining = primary != null || secondary != null || !queue.isEmpty();
        boolean rebreakArmed = autoRebreak.get() && rebreakMode.get() != RebreakMode.Off && rebreakMode.get().isPrimed(lastBreakConfirmed) && lastBrokenPos != null
            && lastBrokenPos.equals(lastStartedPos) && !outOfRange(lastBrokenPos);
        boolean replacement = rebreakArmed && BlockUtils.canBreak(lastBrokenPos, mc.level.getBlockState(lastBrokenPos));
        boolean pending = !pendingBreaks.isEmpty();
        // Keep a staged tool while rebreak is armed instead of swapping it back after every break.
        if (!mining && !pending && !rebreakArmed) DeepSwapManager.get().restore(this);
        if (heldSlot == -1) return;
        if (!silentSwap.get() || shouldPauseMining()) {
            releaseHeldSlot();
            return;
        }
        if (!mining && !pending && heldSlot == readySlot()) return;
        idleTicks = mining || pending ? 0 : Math.min(IDLE_RELEASE_TICKS, idleTicks + 1);
        // Check after this tick's placements before releasing the keep-mode hold.
        SwapMode mode = validationToolSlot() != -1 ? SwapMode.ToolHold : swapMode.get();
        boolean finishing = primary != null && primary.dueNextTick() || secondary != null && secondary.dueNextTick();
        if (mode.shouldRelease(clientTick - lastMiningActionTick, mining, finishing, replacement, pending, idleTicks)) releaseHeldSlot();
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        if (mc.level == null || mc.player == null) return;

        for (BlockPos pos : queue) renderBlock(event, pos);
        if (bedrockPos != null) {
            RenderUtilsTHM.renderBlockShape(event, bedrockPos, mc.level.getBlockState(bedrockPos),
                RenderUtilsTHM.withAlpha(bedrockColor.get(), bedrockColor.get().a / 3),
                bedrockColor.get(), bedrockShape.get());
        }
        if (secondary != null) renderMineContext(event, secondary);
        if (primary   != null) renderMineContext(event, primary);

        if (lastBrokenPos != null && autoRebreak.get()
                && !mc.level.getBlockState(lastBrokenPos).isAir()) {
            renderBlock(event, lastBrokenPos);
        }
    }

    // ── Core break logic ──────────────────────────────────────────────────────

    private void rebreakReplacement() {
        if (lastBrokenPos == null) return;
        boolean packet = rebreakTrigger.get() == RebreakTrigger.onPacket && packetReplacement != null;
        tryRebreak(lastBrokenPos, packet ? packetReplacement : mc.level.getBlockState(lastBrokenPos), packet, false);
    }

    private void tryRebreak(BlockPos pos, BlockState state, boolean packet, boolean crystalOpening) {
        boolean strong = rebreakMode.get().isStrong(bypassConfirmed);
        // Without prediction the cell stays solid locally, so only a server update proves another replacement this tick.
        if (!packet && !rebreakPredicted && rebreakSentTick == clientTick) return;
        if (mc.gameMode == null || !autoRebreak.get() || !pos.equals(lastBrokenPos) || !pos.equals(lastStartedPos)
            || !rebreakMode.get().canRebreak(lastBreakConfirmed, rebreakPending, bypassConfirmed)
            || primary != null || secondary != null || hasPendingNormalBreak(pendingBreaks, strong ? pos : null)
            || outOfRange(pos) || state.isAir() || !BlockUtils.canBreak(pos, state)) return;
        if (shouldPauseMining()) return;
        if (!strong && !canStart()) return;

        MineContext ctx = new MineContext(pos, state, false);
        ctx.rebreak = true;
        ctx.packetRebreak = packet;
        ctx.crystalOpening = crystalOpening || pos.equals(lastCrystalOpening);
        if (rotate.get() && !lookAt(pos)) return;
        if (finishBreak(ctx, silentSwap.get()) && !strong && tpsSync.get()) startCredit = Math.max(0, startCredit - 1);
    }

    private void handleBlockClick(BlockPos pos, BlockState state) {
        handleBlockClick(pos, state, true, true, false);
    }

    private void handleBlockClick(BlockPos pos, BlockState state, boolean allowRebreak, boolean allowQueue, boolean crystalOpening) {
        if (isMining(pos)) return;
        if (allowRebreak && autoRebreak.get() && rebreakMode.get() != RebreakMode.Off && rebreakMode.get().isPrimed(lastBreakConfirmed)
            && pos.equals(lastBrokenPos) && pos.equals(lastStartedPos)) {
            boolean packet = rebreakTrigger.get() == RebreakTrigger.onPacket && packetReplacement != null;
            tryRebreak(pos, packet ? packetReplacement : state, packet, crystalOpening);
            return;
        }
        if (shouldPauseMining()) return;
        if (!canStart()) {
            if (allowQueue) enqueue(pos);
            return;
        }

        MineContext ctx = new MineContext(pos, state, true);
        ctx.crystalOpening = crystalOpening;
        boolean canAddSecondary = secondary == null && doubleBreak.get();

        if (ctx.instaBreak) {
            // Instant STARTs skip the slots and queue, but restart the server's timer for a started primary.
            if (primary != null && primary.started) {
                if (canAddSecondary && stopWithTool(primary, silentSwap.get())) {
                    secondary = primary;
                    secondary.isPrimary = false;
                    primary = null;
                } else primary.timing.start(tickNs, primary.tickDamage, effectiveTps());
            }
            ctx.isPrimary = false;
            sendStart(ctx);
            if (!ctx.started && allowQueue && queueEnabled.get()) enqueue(pos);
            return;
        }

        if (hasPendingNormalBreak()) {
            if (allowQueue && queueEnabled.get()) enqueue(pos);
            return;
        }

        if (primary == null) {
            primary = ctx;
            sendStart(primary);
        } else if (canAddSecondary) {
            if (!stopWithTool(primary, silentSwap.get())) {
                if (allowQueue && queueEnabled.get()) enqueue(pos);
                return;
            }
            secondary = primary;
            secondary.isPrimary = false;
            primary   = ctx;
            sendStart(primary);
        } else {
            if (allowQueue && queueEnabled.get()) enqueue(pos);
        }
    }

    private void enqueue(BlockPos pos) {
        if (queue.size() < queueLimit.get() && !queue.contains(pos)) {
            queue.addLast(pos.immutable());
            diagQueued++;
            if (DIAG) diag("queue " + mc.level.getBlockState(pos).getBlock().getName().getString() + " " + pos.toShortString()
                + " pending=" + hasPendingNormalBreak() + " primary=" + (primary == null ? "-" : primary.pos.toShortString())
                + " secondary=" + (secondary == null ? "-" : secondary.pos.toShortString()));
        }
    }

    private static int efficiency(ItemStack stack) {
        for (var entry : stack.getEnchantments().entrySet()) if (entry.getKey().is(Enchantments.EFFICIENCY)) return entry.getIntValue();
        return 0;
    }

    private void pruneCompletedOrInvalid() {
        if (primary   != null && shouldRemove(primary.pos))   primary   = null;
        if (secondary != null && shouldRemove(secondary.pos)) secondary = null;
        queue.removeIf(this::shouldRemove);
    }

    private boolean shouldRemove(BlockPos pos) {
        return mc.level.getBlockState(pos).isAir() || outOfRange(pos);
    }

    private void drainQueue() {
        if (hasPendingNormalBreak() || queue.isEmpty() || !canStart()) return;

        if (primary == null || (doubleBreak.get() && secondary == null)) {
            BlockPos pos = queue.pollFirst();
            handleBlockClick(pos, mc.level.getBlockState(pos));
        }
        // Blocks that finish in their START's tick leave the slot free for the next one.
        for (int n = queue.size(); n > 0 && primary == null && !hasPendingNormalBreak() && canStart(); n--) {
            BlockPos pos = queue.pollFirst();
            handleBlockClick(pos, mc.level.getBlockState(pos));
        }
    }

    // ── Packet building ───────────────────────────────────────────────────────

    private void sendStart(MineContext ctx) {
        if (ctx.started || !ctx.active) return;
        if (rotate.get() && !lookAt(ctx.pos)) return;
        ctx.instaBreak = ctx.tickDamage >= 1.0f;
        ctx.serverFinal = !ctx.instaBreak && ctx.tickDamage >= Math.max(SERVER_STOP_PROGRESS, breakThreshold.get());
        if (DIAG) diag(String.format("begin %s %s %.3f/tick %s", ctx.state.getBlock().getName().getString(), ctx.pos.toShortString(),
            ctx.tickDamage, ctx.instaBreak ? "instant" : ctx.serverFinal ? "same-tick" : "multi-tick"));
        withMiningTool(ctx, silentSwap.get(), () -> {
            if (grimBypass.get() && !sendSequencedAction(ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK, ctx, false)) return;
            // An instant START breaks the block by itself; finishBreak sends it.
            if (!ctx.instaBreak && !sendSequencedAction(ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, ctx, false)) return;
            if (ctx.crystalOpening) {
                CrystalAura aura = CrystalAura.activeMiningSync();
                if (aura != null) aura.awaitMiningOpening(ctx.pos);
            }
            ctx.started = true;
            ctx.timing.start(tickNs, ctx.tickDamage, effectiveTps());
            rebreakPending = false;
            bypassConfirmed = false;
            packetReplacement = null;
            lastBreakConfirmed = false;
            lastStartedPos = ctx.pos;
            if (tpsSync.get()) startCredit = Math.max(0, startCredit - 1);
            // The server counts exactly one tick for a STOP in the START's tick, so a delayed break cannot drop it.
            boolean finished = (ctx.serverFinal || ctx.progress() >= 1.0 && !waitsForDelayedSlot(ctx)) && finishBreak(ctx, silentSwap.get());
            if (ctx.instaBreak && !finished) ctx.started = false;
        });
    }

    /** STOP must use the same tool as START. */
    private boolean stopWithTool(MineContext ctx, boolean silent) {
        if (!ctx.started || mc.level == null || mc.player == null) return false;
        if (rotate.get() && !lookAt(ctx.pos)) return false;
        ctx.stopSent = false;
        withMiningTool(ctx, silent, () -> ctx.stopSent = sendSequencedAction(ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK, ctx, false));
        return ctx.stopSent;
    }

    private boolean behindDelayed(MineContext ctx) {
        return ctx.isPrimary && ctx.requiresValidation() && (secondary != null && secondary.requiresValidation()
            || pendingBreaks.stream().anyMatch(pending -> pending.normal() && pending.secondary() && !pending.pos().equals(ctx.pos)));
    }

    /** Behind a delayed break, a STOP the server counts one tick short is dropped, so wait one tick more. */
    private boolean waitsForDelayedSlot(MineContext ctx) {
        return behindDelayed(ctx) && !ctx.timing.reached(breakThreshold.get() + ctx.tickDamage);
    }

    private boolean finishBreak(MineContext ctx, boolean silent) {
        if (!ctx.active || (!ctx.started && !ctx.rebreak) || mc.level == null || mc.player == null || mc.gameMode == null) return false;

        CrystalAura aura = ctx.crystalOpening ? CrystalAura.activeMiningSync() : null;
        // Crystal scoring needs the server's block state for a coordinated opening.
        boolean clientRemove = clientPrediction.get() && aura == null;
        // Instant STARTs break on their own and do not prime the server's target for subsequent STOPs.
        var action = ctx.instaBreak
            ? ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK
            : ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK;
        boolean behindDelayed = behindDelayed(ctx);
        // Behind a delayed break, keep validation so a STOP the server counts one tick short is resent.
        if (ctx.isPrimary && !behindDelayed && ctx.timing.reached(SERVER_STOP_PROGRESS)) ctx.serverFinal = true;
        ctx.stopSent = false;
        withMiningTool(ctx, silent, () -> ctx.stopSent = sendSequencedAction(action, ctx, clientRemove));
        if (!ctx.stopSent) return false;
        if (behindDelayed) stopBehindDelayed = ctx.pos;
        if (aura != null) {
            aura.awaitMiningOpening(ctx.pos);
            // A delayed break finishes later, so only a break the server does at once counts as open.
            if (!ctx.requiresValidation()) aura.onMiningOpeningSent(ctx.pos);
        }
        if (ctx.requiresValidation() || (silent && swapMode.get() == SwapMode.ToolHold)) trackValidation(ctx);

        if (clientRemove) {
            mc.level.levelEvent(LevelEvent.PARTICLES_AND_SOUND_DESTROY_BLOCK, ctx.pos, Block.getId(ctx.state));
        }

        // A secondary finishing after its primary must not replace the rebreak target.
        if (ctx.pos.equals(lastStartedPos)) {
            if (!ctx.pos.equals(lastBrokenPos)) lastBreakConfirmed = false;
            lastBrokenPos = ctx.pos;
            lastCrystalOpening = ctx.crystalOpening ? ctx.pos : null;
        }
        if (ctx.rebreak) {
            rebreakSentTick = clientTick;
            rebreakPredicted = clientRemove;
            rebreakPending = true;
            rebreakDeadlineMs = System.currentTimeMillis() + 2000;
            packetReplacement = null;
            if (debugRebreak.get()) rebreakConfirmations.sent(ctx.pos, System.nanoTime(), lastBreakConfirmed);
        }
        ctx.active    = false;
        if (ctx == primary)        primary   = null;
        else if (ctx == secondary) secondary = null;
        if (silent && hasPendingNormalBreak()) holdTool(validationToolSlot());
        return true;
    }

    private void trackValidation(MineContext ctx) {
        double ticksPerMs = serverTicks(1, TickRate.INSTANCE.getTickRate()) * ctx.tickDamage;
        long deadline = System.currentTimeMillis() + (long) Math.clamp(
            ticksPerMs > 0 ? 1 / ticksPerMs + 1000 : 30000, 2000, 30000);
        // At most two normal validations and the latest instant/rebreak hold.
        pendingBreaks.removeIf(pending -> !pending.normal() || pending.pos().equals(ctx.pos));
        pendingBreaks.add(new PendingBreak(ctx.pos, ctx.startSlot, ctx.requiresValidation(), !ctx.isPrimary, deadline, ctx.state));
    }

    // ── Silent swap ───────────────────────────────────────────────────────────

    private void withMiningTool(MineContext ctx, boolean silent, Runnable action) {
        SwapMode mode = swapMode.get().forBreak(ctx.instaBreak || ctx.serverFinal, ctx.rebreak);
        if (validationToolSlot() != -1) mode = SwapMode.ToolHold;
        if (silent && mode == SwapMode.SameTick) {
            // Release after the packet, so a tool held through the last player tick keeps its Efficiency.
            withSilentTool(ctx.state, action);
            releaseHeldSlot();
        } else {
            if (silent && !holdTool(ctx.startSlot)) return;
            if (!silent) equipTool(ctx);
            action.run();
        }
        int validationSlot = validationToolSlot();
        if (validationSlot != -1) {
            if (silent) holdTool(validationSlot);
            else {
                ((PlayerInventoryAccessor) mc.player.getInventory()).setSelectedSlot(validationSlot);
                InventoryManager inventory = InventoryManager.getInstance();
                if (inventory.getServerSlot() != validationSlot) inventory.setSlotForced(validationSlot);
            }
        }
        lastMiningActionTick = clientTick;
    }

    /** Restores the previous server slot, including an existing silent hold. */
    public void withSilentTool(BlockState state, Runnable action) {
        if (mc.player == null) { action.run(); return; }
        int best = findBestToolSlot(state, 9);
        if (best != -1) SwapManager.get().withSlot(this, best, SwapManager.MINING, true, multitask.get(), action);
    }

    // ── Auto Mine ─────────────────────────────────────────────────────────────

    /**
     * Picks blocks to break around nearby enemies, in BlackOut AutoMine's priority order, and
     * hands them to the normal packet miner. Bedrock can't be
     * packet-mined, so it goes down Nuker's vanilla progress+swing path instead.
     */
    private void tickAutoMine() {
        if (!autoMine.get() || !autoMineHeld()) {
            bedrockPos = null;
            if (debugAutoMine.get()) autoMineStatus = !autoMine.get() ? "Disabled." : "Waiting for auto-mine-bind.";
            return;
        }

        // Warn about blocked swings even when no bedrock is in range yet
        if (mineBedrock.get()) canSwing();

        bedrockPos = null;
        boolean doubleMine = autoDoubleMine.get() && doubleBreak.get();
        int budget = doubleMine ? 2 : 1;

        List<BlockPos> targets = findAutoTargets();
        // Auto-mine outranks the queue: drop the backlog instead of mining it first
        if (!targets.isEmpty() && !shouldPauseMining()) queue.clear();

        BlockPos crystalOpening = null;
        if (!targets.isEmpty() && hasAutoMineSlot(doubleMine) && !hasPendingNormalBreak() && canStart()) {
            CrystalAura aura = CrystalAura.activeMiningSync();
            if (aura != null) {
                crystalOpening = aura.findMiningOpening(targets.stream().filter(pos -> !isMining(pos)).toList());
                if (crystalOpening != null) {
                    targets.remove(crystalOpening);
                    targets.addFirst(crystalOpening);
                }
            }
        }

        for (BlockPos target : targets) {
            BlockState state = mc.level.getBlockState(target);
            if (state.is(Blocks.BEDROCK)) {
                // Bedrock is mined one at a time — it's a vanilla progress bar, not a packet break
                if (bedrockPos == null) mineBedrock(target);
                continue;
            }
            if (budget == 0 || isMining(target)) continue;
            if (!hasAutoMineSlot(doubleMine)) continue;
            budget--;
            handleBlockClick(target, state, true, false, target.equals(crystalOpening));
        }
        if (debugAutoMine.get() && !targets.isEmpty()) {
            if (bedrockPos != null) autoMineStatus = "Targeting bedrock at " + bedrockPos.toShortString();
            else if (primary != null) autoMineStatus = "Targeting block at " + primary.pos.toShortString();
            else if (secondary != null) autoMineStatus = "Targeting block at " + secondary.pos.toShortString();
            else if (hasPendingNormalBreak()) autoMineStatus = "Waiting for server break confirmation.";
            else if (!canStart()) autoMineStatus = "Waiting for TPS mining credit.";
            else autoMineStatus = "Targets selected; waiting for mining slots.";
        }
    }

    private boolean hasAutoMineSlot(boolean doubleMine) {
        return primary == null && secondary == null || doubleMine && (primary == null || secondary == null);
    }

    /** A bound key is hold-to-mine; an unbound one means "always on". */
    private boolean autoMineHeld() {
        return !autoMineBind.get().isSet() || autoMineBindOn;
    }

    private void tickAutoMineBind() {
        boolean down = autoMineBind.get().isSet() && mc.gui.screen() == null && autoMineBind.get().isPressed();
        boolean pressed = down && !autoMineBindDown;
        autoMineBindDown = down;
        boolean on = autoMineBindMode.get() == BindMode.Hold ? down : autoMineBindOn ^ pressed;
        if (on == autoMineBindOn) return;
        autoMineBindOn = on;
        if (autoMine.get()) info("Auto Mine " + (on ? "(highlight)on" : "(highlight)off") + "(default).");
    }

    /** Every valid target around nearby enemies, nearest first. */
    private List<BlockPos> findAutoTargets() {
        List<Player> enemies = new ArrayList<>();
        int friends = 0, members = 0, distant = 0, naked = 0;
        for (Player player : mc.level.players()) {
            if (player == mc.player || !player.isAlive() || player.isSpectator() || player.getAbilities().invulnerable) continue;
            if (Friends.get().isFriend(player)) { friends++; continue; }
            if (THMSystem.get().ignoreThmMembers.get() && ThmMembers.isThmMember(player)) { members++; continue; }
            if (player.distanceTo(mc.player) > enemyRange.get()) { distant++; continue; }
            if (ignoreNaked.get() && !wearsArmor(player)) { naked++; continue; }
            enemies.add(player);
        }
        if (enemies.isEmpty()) {
            if (debugAutoMine.get()) autoMineStatus = String.format(Locale.ROOT,
                "No eligible players (friends=%d, THM=%d, distant=%d, naked=%d).", friends, members, distant, naked);
            return List.of();
        }
        if (crawlEscape.get() && !bedrockOnly.get() && mc.player.isVisuallyCrawling()) {
            List<BlockPos> ceiling = new ArrayList<>();
            for (BlockPos pos : PlacementUtils.horizontalFootprint(mc.player.getBoundingBox(), mc.player.blockPosition().getY() + 1)) {
                if (BlockUtils.canBreak(pos, mc.level.getBlockState(pos)) && !outOfRange(pos)) ceiling.add(pos);
            }
            if (!ceiling.isEmpty()) return ceiling;
        }

        // Digging an enemy out beats chipping at their surround
        autoAirRejected = autoSelfRejected = autoRangeRejected = autoDisabledRejected = autoUnbreakableRejected = 0;
        List<BlockPos> targets = new ArrayList<>();
        if (antiPhase.get())    targets.addAll(collect(enemies, this::phaseBlocks));
        if (targets.isEmpty() && antiSurround.get()) targets.addAll(collect(enemies, this::surroundBlocks));
        if (debugAutoMine.get() && targets.isEmpty()) {
            autoMineStatus = mineBedrock.get() && miningPacketBlocked(GamePacketTypes.SERVERBOUND_PUNCH)
                ? "Paket Limiter blocks bedrock hand swings."
                : !antiPhase.get() && !antiSurround.get() ? "Both anti-phase and anti-surround are disabled."
                : String.format(Locale.ROOT, "No target blocks (air=%d, own=%d, range=%d, disabled=%d, unbreakable=%d).",
                    autoAirRejected, autoSelfRejected, autoRangeRejected, autoDisabledRejected, autoUnbreakableRejected);
        }
        return targets;
    }

    private List<BlockPos> collect(List<Player> enemies, Function<Player, List<BlockPos>> candidates) {
        List<BlockPos> out = new ArrayList<>();
        for (Player enemy : enemies) {
            for (BlockPos pos : candidates.apply(enemy)) {
                if (pos == null) continue;
                if (outOfRange(pos)) { autoRangeRejected++; continue; }
                if (!out.contains(pos)) out.add(pos);
            }
        }
        Comparator<BlockPos> byDistance =
            Comparator.comparingDouble(pos -> mc.player.getEyePosition().distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(pos)));
        // ponytail: absolute Y, not per-enemy feet level — right for one enemy, good enough for a pile of them
        if (crystalFirst.get()) {
            Set<BlockPos> spots = new HashSet<>();
            for (BlockPos pos : out) if (hasCrystalSpot(pos, this::isCrystalBase, this::isCrystalSpace)) spots.add(pos);
            byDistance = Comparator.<BlockPos>comparingInt(pos -> spots.contains(pos) ? 0 : 1).thenComparing(byDistance);
        }
        out.sort(feetFirst.get() ? Comparator.<BlockPos>comparingInt(BlockPos::getY).thenComparing(byDistance) : byDistance);
        return out;
    }

    /** A crystal can already stand beside or on top of the block, so it hits as soon as the block breaks. */
    static boolean hasCrystalSpot(BlockPos pos, Predicate<BlockPos> base, Predicate<BlockPos> space) {
        if (base.test(pos) && space.test(pos.above())) return true;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos spot = pos.relative(side);
            if (base.test(spot.below()) && space.test(spot)) return true;
        }
        return false;
    }

    private boolean isCrystalBase(BlockPos pos) {
        BlockState state = mc.level.getBlockState(pos);
        return state.is(Blocks.OBSIDIAN) || state.is(Blocks.BEDROCK);
    }

    private boolean isCrystalSpace(BlockPos pos) {
        return mc.level.getBlockState(pos).isAir() && mc.level.getEntities((Entity) null, new AABB(pos).expandTowards(0, 1, 0),
            entity -> !entity.isSpectator() && !(entity instanceof EndCrystal)).isEmpty();
    }

    private static boolean wearsArmor(Player player) {
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            if (slot.getType() == EquipmentSlot.Type.HUMANOID_ARMOR && !player.getItemBySlot(slot).isEmpty()) return true;
        }
        return false;
    }

    /** Every block the enemy's hitbox overlaps. */
    private List<BlockPos> phaseBlocks(Player enemy) {
        List<BlockPos> out = new ArrayList<>();
        AABB bounds = MotionExtrapolation.serverBox(enemy).deflate(1e-7);
        for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(bounds.getMinPosition()),
                                             BlockPos.containing(bounds.getMaxPosition()))) {
            if (mineable(pos)) out.add(pos.immutable());
        }
        return out;
    }

    /** Everything boxing the enemy in: surround ring, head-level ring, and the block above their head. */
    private List<BlockPos> surroundBlocks(Player enemy) {
        List<BlockPos> out = new ArrayList<>();
        AABB box = MotionExtrapolation.serverBox(enemy);
        // An airborne enemy leaves the ring before it breaks.
        if (mc.level.noCollision(enemy, box.expandTowards(0, -0.1, 0))) return out;
        for (BlockPos pos : surroundTargets(box, BlockPos.containing(MotionExtrapolation.feet(box)))) {
            if (mineable(pos)) out.add(pos);
        }
        return out;
    }

    static Set<BlockPos> surroundTargets(AABB bounds, BlockPos base) {
        Set<BlockPos> feet = Surround.footprint(bounds, base.atY(Mth.floor(bounds.minY + 1e-7)), true);
        Set<BlockPos> ring = Surround.plan(feet, false, false, false, false);
        int headY = Mth.floor(bounds.maxY - 1e-7);
        Set<BlockPos> targets = new LinkedHashSet<>(ring);
        for (BlockPos pos : ring) targets.add(pos.atY(headY));
        for (BlockPos pos : feet) targets.add(pos.atY(headY + 1));
        return targets;
    }

    /** True if the block is inside or directly against our own hitbox — breaking it drops or exposes us. */
    private boolean touchesSelf(BlockPos pos) {
        return mc.player.getBoundingBox().inflate(1).intersects(
            pos.getX(), pos.getY(), pos.getZ(), pos.getX() + 1, pos.getY() + 1, pos.getZ() + 1);
    }

    private boolean mineable(BlockPos pos) {
        BlockState state = mc.level.getBlockState(pos);
        if (state.isAir()) { autoAirRejected++; return false; }
        if (neverMineOwn.get() && touchesSelf(pos)) { autoSelfRejected++; return false; }
        // Bedrock's hardness is -1, so BlockUtils.canBreak always rejects it — it has to be checked first
        if (state.is(Blocks.BEDROCK)) {
            if (!mineBedrock.get()) { autoDisabledRejected++; return false; }
            return canSwing();
        }
        if (shouldPauseMining() || bedrockOnly.get()) { autoDisabledRejected++; return false; }
        if (!BlockUtils.canBreak(pos, state)) { autoUnbreakableRejected++; return false; }
        return true;
    }

    // ── Bedrock (vanilla progress + swing, like Nuker — packets can't break it) ───

    /**
     * The server's bedrock plugin needs the punch packet, which PaketLimiter's own default
     * preset puts in its always-block list — so bedrock silently wouldn't break with it enabled.
     */
    private boolean canSwing() {
        boolean blocked = miningPacketBlocked(GamePacketTypes.SERVERBOUND_PUNCH);
        if (!blocked) {
            warnedSwingBlocked = false;
            return true;
        }

        if (!warnedSwingBlocked) {
            warnedSwingBlocked = true;
            warning("Bedrock needs hand swings. Remove SERVERBOUND_PUNCH from Paket Limiter's always-block list.");
        }
        return false;
    }

    private boolean miningPacketBlocked(PacketType<?> type) {
        PaketLimiter limiter = Modules.get().get(PaketLimiter.class);
        return limiter != null && limiter.isActive() && miningPacketBlocked(limiter.limit.get(), limiter.alwaysBlock.get(), type);
    }

    static boolean miningPacketBlocked(int limit, Set<? extends PacketType<?>> blocked, PacketType<?> type) {
        return limit != 0 && blocked.contains(type);
    }

    /**
     * Vanilla break: bedrock is a server-side progress bar driven by holding the dig, not something a
     * START/STOP packet pair can pop, so it has to go through {@code updateBlockBreakingProgress} —
     * which tracks exactly one position, hence one block at a time.
     *
     * No tool swap — bedrock breaks at the same speed with anything, so whatever is held works.
     */
    private void mineBedrock(BlockPos pos) {
        if (mc.gameMode == null) return;

        bedrockPos = pos;
        if (bedrockRotate.get() && !lookAt(pos)) return;

        mc.gameMode.continueDestroyBlock(pos, RangeUtils.nearestFace(pos));
        SwingMode.Both.attackSwing(InteractionHand.MAIN_HAND);
    }

    // ── Silent tool hold ──────────────────────────────────────────────────────

    /** Ticks with nothing left to mine before the slot is handed back to the client's real one. */
    private static final int IDLE_RELEASE_TICKS = 3;
    private static final float SERVER_STOP_PROGRESS = 0.7f;

    /** A delayed secondary completes in a server tick, using the tool held then. */
    private int validationToolSlot() {
        return validationToolSlot(
            secondary != null && secondary.requiresValidation() ? secondary.startSlot : -1,
            pendingBreaks, primary != null && primary.requiresValidation() ? primary.startSlot : -1);
    }

    static int validationToolSlot(int secondarySlot, List<PendingBreak> pendingBreaks, int primarySlot) {
        for (PendingBreak pending : pendingBreaks) {
            if (pending.normal() && pending.secondary()) return pending.toolSlot();
        }
        if (secondarySlot != -1) return secondarySlot;
        for (PendingBreak pending : pendingBreaks) {
            if (pending.normal()) return pending.toolSlot();
        }
        return primarySlot;
    }

    private boolean hasPendingNormalBreak() {
        return hasPendingNormalBreak(pendingBreaks, null);
    }

    static boolean hasPendingNormalBreak(List<PendingBreak> pendingBreaks, BlockPos completedTarget) {
        return pendingBreaks.stream().anyMatch(pending -> pending.normal() && !pending.pos().equals(completedTarget));
    }

    private PendingBreak retool(PendingBreak p) {
        if (p.state() == null || usableTool(p.toolSlot(), p.state())) return p;
        return new PendingBreak(p.pos(), findBestToolSlot(p.state(), 9), p.normal(), p.secondary(), p.deadlineMs(), p.state());
    }

    record PendingBreak(BlockPos pos, int toolSlot, boolean normal, boolean secondary, long deadlineMs, BlockState state) {
        PendingBreak(BlockPos pos, int toolSlot, boolean normal, boolean secondary, long deadlineMs) {
            this(pos, toolSlot, normal, secondary, deadlineMs, null);
        }
    }

    private boolean holdTool(int slot) {
        if (slot < 0 || !SwapManager.get().hold(this, slot, SwapManager.MINING, multitask.get())) return false;
        heldSlot = slot;
        return true;
    }

    /** Hotbar tool for the block under the crosshair while the main hand is empty, or -1. */
    private int readySlot() {
        if (!readyTool.get() || !silentSwap.get() || mc.gui.screen() != null || !mc.player.getMainHandItem().isEmpty()
            || !(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK
            || !interceptsManualBreak(hit.getBlockPos())) return -1;
        BlockState state = mc.level.getBlockState(hit.getBlockPos());
        int slot = BlockUtils.canBreak(hit.getBlockPos(), state) ? findBestToolSlot(state, 9) : -1;
        return usableTool(slot, state) ? slot : -1;
    }

    private void releaseHeldSlot() {
        SwapManager.get().release(this);
        heldSlot = -1;
        idleTicks = 0;
    }

    // ── Sequenced packet helpers ──────────────────────────────────────────────

    private boolean sendSequencedAction(ServerboundPlayerActionPacket.Action action, MineContext ctx, boolean predict) {
        if (mc.gameMode == null || mc.level == null || mc.getConnection() == null) return false;
        MiningAction previous = miningAction;
        try {
            ((ClientPlayerInteractionManagerTHMAccessor) mc.gameMode).thm$sendSequencedPacket(mc.level, sequence -> {
                var packet = new ServerboundPlayerActionPacket(action, ctx.pos, Direction.DOWN, sequence);
                miningAction = new MiningAction(packet, predict ? () -> {
                    if (ctx.packetRebreak) {
                        var prediction = ((ClientLevelPredictionAccessor) mc.level).thm$getBlockStatePredictionHandler();
                        // The replacement may still be air locally; retain its server state for rollback.
                        prediction.retainKnownServerState(ctx.pos, ctx.state, mc.player);
                        prediction.updateKnownServerState(ctx.pos, ctx.state);
                    }
                    mc.level.setBlock(ctx.pos, Blocks.AIR.defaultBlockState(), 3);
                } : null);
                return packet;
            });
            return miningAction != previous && miningAction.sent;
        } finally {
            miningAction = previous;
        }
    }

    @EventHandler
    private void onMiningPacketSent(PacketEvent.Sent event) {
        if (event.packet instanceof ServerboundPlayerActionPacket action) {
            if (action.getAction() == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK) diagStarts++;
            else if (action.getAction() == ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK) diagStops++;
            InventoryManager inventory = InventoryManager.getInstance();
            if (DIAG && mc.player != null) diag(action.getAction() + " " + action.getPos().toShortString() + " slot=" + inventory.getServerSlot() + ":"
                + inventory.getServerItem().getItem() + " ground=" + mc.player.onGround() + " airClaim=" + airClaimLeft);
            if (action.getAction() == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK
                && (miningAction == null || miningAction.packet != event.packet)) foreignStart(action.getPos());
        } else if (event.packet instanceof net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket slot && DIAG) diag("SLOT " + slot.getSlot());
        if (event.packet == airPacket) airPacketSent = true;
        if (miningAction != null && mc.getConnection() != null
            && event.connection == mc.getConnection().getConnection()) miningAction.sent(event.packet);
    }

    /** A START from vanilla or another module moves the server's target and restarts its timer, so STOPs for ours stop counting. */
    private void foreignStart(BlockPos pos) {
        if (mc.level == null || mc.player == null) return;
        if (DIAG) diag("foreign START " + pos.toShortString() + " from " + StackWalker.getInstance().walk(frames -> frames
            .map(f -> f.getClassName().substring(f.getClassName().lastIndexOf('.') + 1) + "." + f.getMethodName())
            .filter(n -> !n.startsWith("Speedmine") && !n.startsWith("Connection") && !n.startsWith("EventBus") && !n.startsWith("Listener"))
            .limit(8).collect(java.util.stream.Collectors.joining(" < "))));
        if (primary != null) primary.started = false;
        // An instant START keeps the server's target.
        if (mc.level.getBlockState(pos).getDestroyProgress(mc.player, mc.level, pos) < 1) lastStartedPos = pos.immutable();
    }

    static final class MiningAction {
        private final ServerboundPlayerActionPacket packet;
        private final Runnable prediction;
        private boolean sent;

        MiningAction(ServerboundPlayerActionPacket packet, Runnable prediction) {
            this.packet = packet;
            this.prediction = prediction;
        }

        void sent(Packet<?> candidate) {
            if (candidate != packet || sent) return;
            sent = true;
            // Sent runs before vanilla closes this action's prediction sequence.
            if (prediction != null) prediction.run();
        }
    }

    // ── Tool selection ────────────────────────────────────────────────────────

    private void equipTool(MineContext ctx) {
        if (silentSwap.get()) return;
        int slot = ctx.startSlot >= 0 ? ctx.startSlot : findBestToolSlot(ctx.state, 9);
        if (slot != -1 && mc.player != null) {
            ((PlayerInventoryAccessor) mc.player.getInventory()).setSelectedSlot(slot);
            InventoryManager inventory = InventoryManager.getInstance();
            if (inventory.getServerSlot() != slot) inventory.setSlotForced(slot);
        }
    }

    // Staging only while idle: the swap could move another break's hotbar tool.
    private int toolSlot(BlockState state) {
        int best = findBestToolSlot(state, inventoryTools.get() && primary == null && secondary == null ? 36 : 9);
        if (best < 9) return best;
        int staged = DeepSwapManager.get().stage(this, best, multitask.get());
        if (staged < 0 && pendingBreaks.isEmpty()) {
            // A tool kept for rebreaks blocks staging a different one.
            DeepSwapManager.get().restore(this);
            staged = DeepSwapManager.get().stage(this, best, multitask.get());
        }
        return staged >= 0 ? staged : findBestToolSlot(state, 9);
    }

    // Hotbar first, so ties keep the hotbar tool.
    /** Below anti-break's durability floor. */
    private boolean worn(ItemStack stack) {
        return antiBreak.get() && stack.isDamageableItem() && stack.getMaxDamage() - stack.getDamageValue() <= minDurability.get();
    }

    /** The slot still holds a tool that mines this block faster than a hand and anti-break allows. */
    private boolean usableTool(int slot, BlockState state) {
        if (slot < 0 || mc.player == null) return false;
        ItemStack stack = mc.player.getInventory().getItem(slot);
        return stack.getDestroySpeed(state) > 1 && !worn(stack);
    }

    private int findBestToolSlot(BlockState state, int slots) {
        if (mc.player == null) return -1;
        int   best      = -1;
        float bestSpeed = -1;
        for (int i = 0; i < slots; i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            if (worn(stack)) continue;
            float s = stack.getDestroySpeed(state);
            if (s > 1) {
                for (var entry : stack.getEnchantments().entrySet()) {
                    if (entry.getKey().is(Enchantments.EFFICIENCY)) {
                        int level = entry.getIntValue();
                        s += level * level + 1;
                        break;
                    }
                }
            }
            if (state.requiresCorrectToolForDrops() && !stack.isCorrectToolForDrops(state)) s /= 100;
            else s /= 30;
            if (s > bestSpeed) { bestSpeed = s; best = i; }
        }
        return best;
    }

    // ── Util ─────────────────────────────────────────────────────────────────

    private boolean shouldPauseMining() {
        InventoryManager inventory = InventoryManager.getInstance();
        return shouldPauseMining(multitask.get(), mc.player.isUsingItem(), inventory.isEating(), inventory.getCurrentPriority());
    }

    static boolean shouldPauseMining(boolean multitask, boolean usingItem, boolean eating, int priority) {
        return (!multitask && (usingItem || eating))
            || (priority > InventoryManager.Priority.NORMAL && (!multitask || priority != InventoryManager.Priority.EATING));
    }

    static boolean canMineBedrockWhileEating(boolean enabled, boolean eating, int priority) {
        return enabled && eating && !shouldPauseMining(true, true, true, priority);
    }

    private void resetRebreakMonitor() {
        rebreakMonitorStartNs = System.nanoTime();
        rebreakCount = 0;
        rebreakRate = "0.0";
        rebreakConfirmations.clear();
    }

    private void updateRebreakMonitor() {
        if (!debugRebreak.get()) return;
        long now = System.nanoTime();
        rebreakConfirmations.expire(now);
        long elapsed = now - rebreakMonitorStartNs;
        if (elapsed < 1_000_000_000L) return;
        rebreakRate = String.format(Locale.ROOT, "%.1f", rebreakCount * 1_000_000_000.0 / elapsed);
        info("Rebreaks/s: %s confirmed", rebreakRate);
        rebreakMonitorStartNs = now;
        rebreakCount = 0;
    }

    private void diag(String event) {
        if (!DIAG) return;
        if (diagEvents.size() == 200) diagEvents.pollFirst();
        diagEvents.addLast(clientTick + " " + event);
    }

    public Map<String, Object> diagnosticStatus() {
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("active", isActive());
        status.put("clicks", diagClicks);
        status.put("queued", diagQueued);
        status.put("starts", diagStarts);
        status.put("stops", diagStops);
        status.put("airUpdates", diagAirUpdates);
        status.put("events", List.copyOf(diagEvents));
        status.put("primary", primary == null ? null : primary.state.getBlock().getName().getString() + " " + primary.progress());
        status.put("secondary", secondary == null ? null : secondary.state.getBlock().getName().getString());
        status.put("queue", queue.size());
        status.put("pendingNormal", hasPendingNormalBreak());
        status.put("onGround", mc.player != null && mc.player.onGround());
        return status;
    }

    @Override
    public String getInfoString() {
        return debugRebreak.get() ? rebreakRate + " rebreaks/s" : null;
    }

    private float effectiveTps() {
        return tpsSync.get() ? TickRate.INSTANCE.getTickRate() : 20;
    }

    private boolean canStart() {
        return canStart(tpsSync.get(), effectiveTps(), startCredit);
    }

    static boolean canStart(boolean sync, float tps, double credit) {
        return !sync || !Float.isFinite(tps) || tps >= 20 || credit >= 1;
    }

    static double replenishStartCredit(double credit, long elapsedMillis, float tps) {
        // Retain fractional overflow so tick jitter does not discard earned starts.
        return Math.min(2, credit + serverTicks(elapsedMillis, tps));
    }

    static double serverTicks(long elapsedMillis, float tps) {
        return Math.max(0, elapsedMillis) / 1000.0 * Math.clamp(Float.isFinite(tps) ? tps : 20, 0, 20);
    }

    public void requestBreak(BlockPos pos) {
        if (mc.level == null || mc.player == null) return;
        BlockState state = mc.level.getBlockState(pos);
        if (state.isAir()) return;
        if (!isMining(pos)) handleBlockClick(pos, state);
    }

    void requestFreshBreak(BlockPos pos) {
        if (mc.level == null || mc.player == null) return;
        BlockState state = mc.level.getBlockState(pos);
        if (!state.isAir()) handleBlockClick(pos, state, false, true, false);
    }

    boolean interceptsManualBreak(BlockPos pos) {
        return isActive() && !(autoMine.get() && autoMineOnly.get()) && !outOfRange(pos);
    }

    /** Drops a block that is queued or started; a break already sent to the server still finishes. */
    public void cancel(BlockPos pos) {
        queue.remove(pos);
        if (primary != null && primary.pos.equals(pos)) primary = null;
        if (secondary != null && secondary.pos.equals(pos)) {
            // The server is already finishing a stopped secondary with the held tool.
            if (secondary.stopSent) trackValidation(secondary);
            secondary = null;
        }
    }

    public boolean isMining(BlockPos pos) {
        return (primary   != null && primary.pos.equals(pos))
            || (secondary != null && secondary.pos.equals(pos))
            || pendingBreaks.stream().anyMatch(pending -> pending.normal() && pending.pos().equals(pos))
            || queue.contains(pos);
    }

    /** Server-side only look at {@code pos} — the camera doesn't move. */
    /** Anticheats check the look they already received, so the rotation goes out before the dig packet. False when PvP Sync holds it. */
    private boolean lookAt(BlockPos pos) {
        float yaw = (float) Rotations.getYaw(pos);
        if (!PvpSync.allowsRotation(yaw, true)) return false;
        mc.getConnection().send(new ServerboundMovePlayerPacket.Rot(yaw, (float) Rotations.getPitch(pos),
            mc.player.onGround(), mc.player.horizontalCollision));
        return true;
    }

    public boolean outOfRange(BlockPos pos) {
        return !RangeUtils.isInRange(range.get(), pos);
    }

    // ── Rendering ─────────────────────────────────────────────────────────────

    private void renderMineContext(Render3DEvent event, MineContext ctx) {
        RenderUtilsTHM.renderBlockShapeScaled(event, ctx.pos, ctx.state,
            ctx.timing.renderFraction(System.nanoTime(), ctx.isPrimary ? breakThreshold.get() : 1),
            renderColor.get(), renderColor.get(), ShapeMode.Lines);
    }

    private void renderBlock(Render3DEvent event, BlockPos pos) {
        RenderUtilsTHM.renderBlockShape(event, pos, mc.level.getBlockState(pos),
            renderColor.get(), renderColor.get(), ShapeMode.Lines);
    }

    public enum BindMode implements DescribedOption {
        Toggle("Press the bind to switch auto-mine on or off."),
        Hold("Auto-mine only while the bind is held.");

        private final String description;

        BindMode(String description) {
            this.description = description;
        }

        @Override
        public String description() {
            return description;
        }
    }

    public enum RebreakTrigger implements DescribedOption {
        onPacket("Rebreak on server updates and client-world replacements."),
        onClientWorld("Check for replacement blocks each client tick.");

        private final String description;

        RebreakTrigger(String description) {
            this.description = description;
        }

        @Override
        public String description() {
            return description;
        }
    }

    public enum RebreakMode implements DescribedOption {
        Off("Disable instant rebreaks."),
        Strict("Wait for server confirmation between rebreaks."),
        Strong("Skip confirmation waits and TPS start delays."),
        Bypass("Use Strict until a rebreak is confirmed, then Strong.");

        private final String description;

        RebreakMode(String description) {
            this.description = description;
        }

        @Override
        public String description() {
            return description;
        }

        boolean isStrong(boolean confirmedRebreak) {
            return this == Strong || (this == Bypass && confirmedRebreak);
        }

        boolean isPrimed(boolean confirmedBreak) {
            // A break and replacement in one server tick can omit the air update.
            return confirmedBreak || this == Strong;
        }

        boolean canRebreak(boolean primed, boolean waiting, boolean confirmedRebreak) {
            return this != Off && isPrimed(primed) && (!waiting || isStrong(confirmedRebreak));
        }
    }

    public enum SwapMode implements DescribedOption {
        Keep("Keep", "Keep the tool for three idle ticks and consecutive rebreaks."),
        SameTick("Same Tick", "Restore the previous slot right after the finishing mining packet."),
        EndOfTick("End of Tick", "Restore the selected slot at the end of the finishing tick."),
        ToolHold("Tool Hold", "Hold the tool through server validation and three idle ticks.");

        private final String title;
        private final String description;

        SwapMode(String title, String description) {
            this.title = title;
            this.description = description;
        }

        @Override
        public String description() {
            return description;
        }

        SwapMode forBreak(boolean instant, boolean primedRebreak) {
            return instant || primedRebreak ? this : ToolHold;
        }

        boolean shouldRelease(long ticksSinceAction, boolean mining, boolean finishing, boolean replacement, boolean pending, int idleTicks) {
            return switch (this) {
                case SameTick, EndOfTick -> !finishing;
                case Keep -> !mining && !replacement && ticksSinceAction >= IDLE_RELEASE_TICKS;
                case ToolHold -> !mining && !pending && idleTicks >= IDLE_RELEASE_TICKS;
            };
        }

        @Override
        public String toString() {
            return title;
        }
    }

    // ── MineContext ───────────────────────────────────────────────────────────

    static final class RebreakConfirmations {
        private final Map<BlockPos, Long> awaiting = new HashMap<>();

        void sent(BlockPos pos, long now, boolean initialConfirmed) {
            // A late initial air response must not count as a successful Strong retry.
            if (!initialConfirmed) return;
            expire(now);
            awaiting.putIfAbsent(pos.immutable(), now + 2_000_000_000L);
        }

        boolean confirm(BlockPos pos, long now) {
            Long deadline = awaiting.remove(pos);
            return deadline != null && now < deadline;
        }

        void expire(long now) {
            awaiting.values().removeIf(deadline -> now >= deadline);
        }

        void clear() {
            awaiting.clear();
        }
    }

    /** Mirrors the server: the current per-tick damage times the ticks since START, plus one. */
    static final class MiningProgress {
        private long lastNs;
        private double ticks;
        private double delta;
        private double ticksPerNs;
        private boolean started;

        void start(long now, float delta, float tps) {
            lastNs = now;
            ticks = 0;
            this.delta = finite(delta);
            ticksPerNs = serverTicks(1000, tps) / 1_000_000_000.0;
            started = true;
        }

        void advance(long now, float delta, float tps, boolean paused) {
            if (!started) return;
            ticks += Math.max(0, now - lastNs) * ticksPerNs;
            lastNs = Math.max(lastNs, now);
            ticksPerNs = serverTicks(1000, tps) / 1_000_000_000.0;
            // The server keeps counting while packets are held back.
            if (!paused) this.delta = finite(delta);
        }

        private static double finite(float delta) {
            return Float.isFinite(delta) ? Math.max(0, delta) : 0;
        }

        private double damage(double extraTicks) {
            return started ? delta * (ticks + extraTicks + 1) : 0;
        }

        double fraction(double threshold) {
            return Math.clamp(damage(0) / threshold, 0, 1);
        }

        boolean reached(double threshold) {
            return damage(0) >= threshold;
        }

        boolean reachedNextTick(double delta, double threshold) {
            return started && delta * (ticks + 2) >= threshold;
        }

        double renderFraction(long now, double threshold) {
            // Extrapolate at most one client tick without changing mining work.
            return Math.clamp(damage(Math.clamp(now - lastNs, 0, 50_000_000L) * ticksPerNs) / threshold, 0, 1);
        }
    }

    /** Adds targets at or past {@code fraction} of their break progress. */
    void addNearlyBroken(double fraction, java.util.Set<BlockPos> out) {
        for (MineContext ctx : new MineContext[]{primary, secondary}) {
            if (ctx != null && ctx.progress() >= fraction) out.add(ctx.pos);
        }
    }

    public class MineContext {

        public final BlockPos   pos;
        public final BlockState state;
        public final long       startMs;
        public final float      hardness;
        public boolean          isPrimary;
        public boolean          instaBreak;
        /** Its STOP reaches the server's 0.7, so the server breaks it without a delayed slot. */
        private boolean serverFinal;
        /** Hotbar slot holding the tool this block was started with; -1 if none. */
        public int              startSlot;
        public boolean          active = true;
        private boolean rebreak;
        private boolean packetRebreak;
        private boolean crystalOpening;
        private boolean started;
        private boolean stopSent;
        private float tickDamage;
        private final MiningProgress timing = new MiningProgress();

        public MineContext(BlockPos pos, BlockState state, boolean isPrimary) {
            this(pos, state, isPrimary, toolSlot(state));
        }

        private MineContext(BlockPos pos, BlockState state, boolean isPrimary, int startSlot) {
            this.pos            = pos.immutable();
            this.state          = state;
            this.hardness       = mc.level != null ? state.getDestroySpeed(mc.level, pos) : 0;
            this.isPrimary      = isPrimary;
            this.startSlot      = startSlot;
            this.startMs        = System.currentTimeMillis();
            this.tickDamage     = calcDelta();
            this.instaBreak     = tickDamage >= 1.0f;
        }

        private boolean requiresValidation() {
            return !instaBreak && !serverFinal && !rebreak;
        }

        public double progress() {
            return timing.fraction(isPrimary ? breakThreshold.get() : 1);
        }

        private void advance(long now, boolean paused) {
            // The tool broke or left the hotbar: go on with the best one left instead of at hand speed.
            if (mc.player != null && !usableTool(startSlot, state)) {
                startSlot = findBestToolSlot(state, 9);
            }
            tickDamage = paused ? 0 : calcDelta();
            timing.advance(now, tickDamage, effectiveTps(), paused);
        }

        private float calcDelta() {
            return calcDelta(false);
        }

        /** Whether holding the tool from now lets the server finish this break next tick. */
        private boolean dueNextTick() {
            return started && timing.reachedNextTick(calcDelta(true), isPrimary ? breakThreshold.get() : 1);
        }

        /** {@code held}: as if the tool had been held through a server tick. */
        private float calcDelta(boolean held) {
            if (mc.player == null || mc.level == null) return 0;
            if (hardness <= 0) return hardness == 0f ? Float.MAX_VALUE : 0f;

            ItemStack tool = mc.player.getInventory().getItem(startSlot < 0 ? mc.player.getInventory().getSelectedSlot() : startSlot);

            int divisor = state.requiresCorrectToolForDrops() && !tool.isCorrectToolForDrops(state) ? 100 : 30;

            float speed = tool.getDestroySpeed(state);

            if (!tool.isEmpty() && speed > 1.0f) {
                // The server applies Efficiency in its player tick, so a tool swapped in this tick still has the old item's.
                int effLevel = held ? efficiency(tool)
                    : toolLatency.minimum(System.nanoTime(), ToolLatency.window(TickRate.INSTANCE.getTickRate()), efficiency(attributeItem));
                if (effLevel > 0) speed += effLevel * effLevel + 1;
            }

            if (MobEffectUtil.hasDigSpeed(mc.player)) {
                speed *= 1.0f + (MobEffectUtil.getDigSpeedAmplification(mc.player) + 1) * 0.2f;
            }

            if (mc.player.hasEffect(MobEffects.MINING_FATIGUE)) {
                float penalty = switch (mc.player.getEffect(MobEffects.MINING_FATIGUE).getAmplifier()) {
                    case 0  -> 0.3f;
                    case 1  -> 0.09f;
                    case 2  -> 0.0027f;
                    default -> 8.1e-4f;
                };
                speed *= penalty;
            }

            speed *= (float) mc.player.getAttributeValue(Attributes.BLOCK_BREAK_SPEED);

            if (mc.player.isEyeInFluid(FluidTags.WATER)) {
                speed *= (float) mc.player.getAttributeValue(Attributes.SUBMERGED_MINING_SPEED);
            }

            if (!mc.player.onGround() && !liftsAirMiningPenalty()) speed /= 5.0f;

            return speed / hardness / divisor;
        }
    }
}
