/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */







package xyz.thm.addon.modules;

import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.gui.GuiTheme;
import meteordevelopment.meteorclient.gui.widgets.WLabel;
import meteordevelopment.meteorclient.gui.widgets.WWidget;
import meteordevelopment.meteorclient.gui.widgets.containers.WVerticalList;
import meteordevelopment.meteorclient.gui.widgets.containers.WHorizontalList;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.network.PacketUtils;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.orbit.EventPriority;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketType;
import net.minecraft.network.protocol.game.GamePacketTypes;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.ping.ClientboundPongResponsePacket;
import net.minecraft.network.protocol.ping.ServerboundPingRequestPacket;
import xyz.thm.addon.THMAddon;

import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;

public class PaketLimiter extends Module {
    private static final int TEST_CAP = 300;
    private static final int REPLY_TIMEOUT_TICKS = 100;

    /** Movement and keep-alive traffic: dropping any of it desyncs you, so it never counts against the limit. */
    private static final Set<PacketType<? extends Packet<?>>> PRESET_BYPASS = Set.of(
        net.minecraft.network.protocol.game.GamePacketTypes.SERVERBOUND_MOVE_PLAYER_POS,
        net.minecraft.network.protocol.game.GamePacketTypes.SERVERBOUND_MOVE_PLAYER_ROT,
        net.minecraft.network.protocol.game.GamePacketTypes.SERVERBOUND_MOVE_PLAYER_POS_ROT,
        net.minecraft.network.protocol.game.GamePacketTypes.SERVERBOUND_MOVE_PLAYER_STATUS_ONLY,
        net.minecraft.network.protocol.game.GamePacketTypes.SERVERBOUND_MOVE_VEHICLE,
        net.minecraft.network.protocol.game.GamePacketTypes.SERVERBOUND_ACCEPT_TELEPORTATION,
        net.minecraft.network.protocol.common.CommonPacketTypes.SERVERBOUND_KEEP_ALIVE,
        net.minecraft.network.protocol.common.CommonPacketTypes.SERVERBOUND_PONG,
        net.minecraft.network.protocol.game.GamePacketTypes.SERVERBOUND_PLAYER_COMMAND
    );

    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    public final Setting<Integer> limit = sgGeneral.add(new IntSetting.Builder()
        .name("packet-limit")
        .description("Max packets per tick (0 = no limit).")
        .defaultValue(33) //Qbasty increased the limit, I still suggest testing a few times
        .min(0)
        .sliderRange(0, 1000)
        .build()
    );

    public final Setting<Boolean> allowBursts = sgGeneral.add(new BoolSetting.Builder()
        .name("allow-bursts")
        .description("Let one tick exceed the packet limit, at most once every 20 ticks.")
        .defaultValue(true)
        .build()
    );

    public final Setting<Integer> burstLimit = sgGeneral.add(new IntSetting.Builder()
        .name("burst-limit")
        .description("Max packets on a burst tick.")
        .defaultValue(60)
        .min(0)
        .sliderRange(0, 1000)
        .visible(allowBursts::get)
        .build()
    );

    public final Setting<Set<PacketType<? extends Packet<?>>>> bypass = sgGeneral.add(new PacketListSetting.Builder()
        .name("bypass")
        .description("C2S packets that bypass the limiter.")
        .filter(aClass -> PacketUtils.getServerboundPackets().contains(aClass))
        .defaultValue(new ObjectOpenHashSet<>(PRESET_BYPASS))
        .build()
    );
    public final Setting<Set<PacketType<? extends Packet<?>>>> alwaysBlock = sgGeneral.add(new PacketListSetting.Builder()
        .name("always-block")
        .description("C2S packets to cancel; hotbar slot changes are always allowed.")
        .defaultValue(new ObjectOpenHashSet<PacketType<? extends Packet<?>>>(Set.of(
            net.minecraft.network.protocol.game.GamePacketTypes.SERVERBOUND_PUNCH,
            net.minecraft.network.protocol.game.GamePacketTypes.SERVERBOUND_CLIENT_TICK_END
        )))
        .filter(aClass -> PacketUtils.getServerboundPackets().contains(aClass))
        .build()
    );

    private final SettingGroup sgTest = settings.createGroup("Limit Test", false);

    private final Setting<Integer> testStart = sgTest.add(new IntSetting.Builder()
        .name("test-start")
        .description("Packets per tick in the first step.")
        .defaultValue(20)
        .range(1, TEST_CAP)
        .sliderRange(1, 100)
        .build()
    );

    private final Setting<Integer> testStep = sgTest.add(new IntSetting.Builder()
        .name("test-step")
        .description("Packets per tick added after each passed step.")
        .defaultValue(1)
        .range(1, 50)
        .sliderRange(1, 20)
        .build()
    );

    private final Setting<Integer> testMax = sgTest.add(new IntSetting.Builder()
        .name("test-max")
        .description("Packets per tick where the test ends.")
        .defaultValue(100)
        .range(1, TEST_CAP)
        .sliderRange(1, TEST_CAP)
        .build()
    );

    private final Setting<Integer> testSeconds = sgTest.add(new IntSetting.Builder()
        .name("test-seconds")
        .description("How long each step sends packets.")
        .defaultValue(5)
        .range(1, 30)
        .sliderRange(1, 15)
        .build()
    );

    private int sentThisTick = 0;
    private int tick = 0;
    private int lastBurstTick = -20;

    // Ticks by packet count since launch, for LocalClientBridge. The last bucket also holds everything above it.
    private final int[] countedTicks = new int[128], totalTicks = new int[128];
    private int totalThisTick, dropped;

    /** Packets per tick of the running test step, 0 when idle. */
    private volatile int testRate = 0;
    private final AtomicInteger testReplies = new AtomicInteger();
    private int testSent, testTicks, testPassed;
    private boolean sendingProbe;
    private String testStatus = "Not tested yet.";
    private WLabel testLabel;

    public PaketLimiter() {
        super(THMAddon.MAIN, "paket-limiter", "Limits outgoing packets per tick with a bypass list.");
    }

    @Override
    public void onActivate() {
        if (bypass.get().isEmpty()) applyPresets();
    }

    @Override
    public void onDeactivate() {
        if (testRate != 0) finishTest("Kicked or disabled at " + testRate + "/tick.");
    }

    @Override
    public String getInfoString() {
        return testRate == 0 ? null : "Test " + testRate;
    }

    @Override
    public WWidget getWidget(GuiTheme theme) {
        WVerticalList list = theme.verticalList();
        testLabel = list.add(theme.label(testStatus)).widget();
        WHorizontalList buttons = list.add(theme.horizontalList()).widget();
        buttons.add(theme.button("Test Limit")).widget().action = this::startTest;
        buttons.add(theme.button("Stop")).widget().action = () -> {
            if (testRate != 0) finishTest("Stopped at " + testRate + "/tick.");
        };
        var apply = buttons.add(theme.button("Apply Result")).widget();
        apply.tooltip = "Set packet-limit to the highest passed step.";
        apply.action = () -> {
            if (testRate == 0 && testPassed > 0) limit.set(testPassed);
        };
        return list;
    }

    private void startTest() {
        if (testRate != 0) return;
        if (mc.getConnection() == null || mc.player == null) {
            setTestStatus("Join a server first.");
            return;
        }
        if (Modules.get().isActive(HighwayBuilderTHM.class)) {
            setTestStatus("Stop HighwayBuilder first.");
            return;
        }
        if (!isActive()) toggle();
        testPassed = 0;
        startStep(testStart.get());
    }

    private void startStep(int rate) {
        testSent = 0;
        testTicks = 0;
        testReplies.set(0);
        testRate = rate;
        setTestStatus("Testing " + rate + "/tick...");
    }

    private void finishTest(String reason) {
        testRate = 0;
        setTestStatus(reason + (testPassed > 0 ? " Highest passed: " + testPassed + "/tick." : " No step passed."));
        info(testStatus);
    }

    private void setTestStatus(String status) {
        testStatus = status;
        if (testLabel != null) testLabel.set(status);
    }

    private void tickTest() {
        var connection = mc.getConnection();
        if (connection == null || mc.player == null) {
            finishTest("Disconnected at " + testRate + "/tick.");
            return;
        }
        if (Modules.get().isActive(HighwayBuilderTHM.class)) {
            finishTest("HighwayBuilder interrupted the test.");
            return;
        }

        int sendTicks = testSeconds.get() * 20;
        if (testTicks++ < sendTicks) {
            sendingProbe = true;
            try {
                // Other counted packets are part of the rate, so the result maps to packet-limit.
                for (int i = sentThisTick; i < testRate; i++) {
                    connection.send(new ServerboundPingRequestPacket(-testRate));
                    testSent++;
                }
            } finally {
                sendingProbe = false;
            }
            return;
        }

        int replies = testReplies.get();
        if (replies >= testSent) {
            if (testSent > 0) testPassed = testRate;
            if (testRate >= testMax.get()) finishTest("Reached test-max.");
            else startStep(Math.min(testRate + testStep.get(), testMax.get()));
        } else if (testTicks > sendTicks + REPLY_TIMEOUT_TICKS) {
            finishTest(replies == 0 && testPassed == 0
                ? "Server answered no test packets."
                : "Server dropped " + (testSent - replies) + " of " + testSent + " at " + testRate + "/tick.");
        }
    }

    // Test pings carry a negative time. Cancelled so they stay out of PingTracker and the F3 chart.
    @EventHandler(priority = EventPriority.HIGHEST + 1)
    private void onReceivePacket(PacketEvent.Receive event) {
        if (!(event.packet instanceof ClientboundPongResponsePacket pong) || pong.time() >= 0 || pong.time() < -TEST_CAP) return;
        if (pong.time() == -testRate) testReplies.incrementAndGet();
        event.cancel();
    }

    public void applyPresets() {
        bypass.get().clear();
        bypass.get().addAll(PRESET_BYPASS);
        if (!isActive()) toggle();
    }

    boolean alwaysBlocks(PacketType<?> type) {
        return isActive() && limit.get() != 0 && type != GamePacketTypes.SERVERBOUND_SET_CARRIED_ITEM
            && alwaysBlock.get().contains(type);
    }

    public int available(PacketType<?> type) {
        if (!isActive() || limit.get() == 0 || type == GamePacketTypes.SERVERBOUND_SET_CARRIED_ITEM) return Integer.MAX_VALUE;
        HighwayBuilderTHM builder = Modules.get().get(HighwayBuilderTHM.class);
        if (builder != null && mc.getConnection() != null && builder.isChokeHoldingOrFlushing(mc.getConnection().getConnection())) return Integer.MAX_VALUE;
        if (alwaysBlocks(type)) return 0;
        if (bypass.get().contains(type)) return Integer.MAX_VALUE;
        int maximum = limit.get();
        if (allowBursts.get() && (tick == lastBurstTick || tick - lastBurstTick >= 20)) maximum = Math.max(maximum, burstLimit.get());
        return Math.max(0, maximum - sentThisTick);
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (testRate != 0) tickTest();
        if (mc.player != null) {
            countedTicks[Math.min(sentThisTick, 127)]++;
            totalTicks[Math.min(totalThisTick, 127)]++;
        }
        sentThisTick = 0;
        totalThisTick = 0;
        tick++;
    }

    @EventHandler
    private void onPacketSent(PacketEvent.Sent event) {
        totalThisTick++;
    }

    /** Ticks by counted packets and by all packets including bypassed ones, plus packets dropped over the limit. */
    public Map<String, Object> diagnosticStatus() {
        return Map.of("limit", limit.get(), "dropped", dropped, "counted", nonZero(countedTicks), "total", nonZero(totalTicks));
    }

    private static Map<Integer, Integer> nonZero(int[] ticks) {
        Map<Integer, Integer> result = new TreeMap<>();
        for (int i = 0; i < ticks.length; i++) if (ticks[i] > 0) result.put(i, ticks[i]);
        return result;
    }

    @EventHandler(priority = EventPriority.HIGHEST + 2)
    private void onSendPacket(PacketEvent.Send event) {
        if (sendingProbe) return;
        HighwayBuilderTHM builder = Modules.get().get(HighwayBuilderTHM.class);
        if (builder != null && builder.isChokeHoldingOrFlushing(event.connection)) return;
        // Slot changes must reach the server, including a silent swap's restoration.
        if (event.packet instanceof net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket) return;
        int max = limit.get();
        if (max == 0) return;
        if (alwaysBlocks(event.packet.type())) {
            event.cancel();
            return;
        }
        if (bypass.get().contains(event.packet.type())) return;
        // A dropped click desyncs the slot, so the server could place the old item (e.g. crystals).
        if (event.packet instanceof ServerboundContainerClickPacket) {
            sentThisTick++;
            return;
        }

        if (sentThisTick >= max) {
            // ponytail: fixed 20-tick burst cooldown, make it a setting if someone asks
            if (!allowBursts.get()) {
                dropped++;
                event.cancel();
                return;
            }
            if (tick != lastBurstTick) { // not already bursting this tick — start a new one if off cooldown
                if (tick - lastBurstTick < 20) {
                    dropped++;
                    event.cancel();
                    return;
                }
                lastBurstTick = tick;
            }
            if (sentThisTick >= burstLimit.get()) {
                dropped++;
                event.cancel();
                return;
            }
        }
        sentThisTick++;
    }
}
