/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */







package xyz.thm.addon.mixin.meteor;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import it.unimi.dsi.fastutil.Pair;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.friends.Friends;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.combat.AutoLog;
import meteordevelopment.meteorclient.systems.modules.misc.AutoReconnect;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.ChatFormatting;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundGameEventPacket;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import net.minecraft.network.protocol.game.ClientboundSetHealthPacket;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import xyz.thm.addon.modules.HighwayBuilderTHM;
import xyz.thm.addon.modules.THMHwyMonitor;
import xyz.thm.addon.utils.ThmMembers;
import xyz.thm.addon.utils.server.ServerReconnectService;

import java.util.Set;

import static meteordevelopment.meteorclient.MeteorClient.mc;

@Mixin(value = AutoLog.class, remap = false)
public class AutoLogMixin {
    @Unique private Setting<Boolean> thm$disableHwyMonitorReconnect;
    @Unique private Setting<Boolean> thm$disableHighwayBuilder;
    @Unique private Setting<Boolean> thm$onlyMainServer;
    @Unique private Setting<Boolean> thm$trustThmMembers;
    @Unique private Setting<Boolean> thm$fastChecks;
    @Unique private Setting<Integer> thm$trustedRange;

    // Network-thread state: packets reach it before the main thread applies them.
    @Unique private final Int2ObjectMap<Pair<EntityType<?>, Vec3>> thm$netEntities = new Int2ObjectOpenHashMap<>();
    @Unique private volatile GameType thm$netGameType;
    @Unique private volatile Vec3 thm$netPos;
    @Unique private volatile boolean thm$netLogged;

    @Shadow @Final private Setting<Integer> health;
    @Shadow @Final private Setting<Boolean> onlyTrusted;
    @Shadow @Final private Setting<Boolean> toggleOff;
    @Shadow @Final private Setting<Boolean> toggleAutoReconnect;
    @Shadow @Final private Setting<Set<EntityType<?>>> entities;
    @Shadow @Final private Setting<Boolean> useTotalCount;
    @Shadow @Final private Setting<Integer> combinedEntityThreshold;
    @Shadow @Final private Setting<Integer> individualEntityThreshold;
    @Shadow @Final private Setting<Integer> range;

    @Shadow private void onTick(TickEvent.Post event) {}

    @Inject(method = "<init>", at = @At("TAIL"))
    private void thm$init(CallbackInfo ci) {
        SettingGroup sgThm = ((Module) (Object) this).settings.createGroup("THM");

        thm$disableHwyMonitorReconnect = sgThm.add(new BoolSetting.Builder()
            .name("disable-hwymonitor-reconnect")
            .description("Disables THM Hwy Monitor and Meteor AutoReconnect when Auto Log fires.")
            .defaultValue(true)
            .build()
        );

        thm$disableHighwayBuilder = sgThm.add(new BoolSetting.Builder()
            .name("disable-highwaybuilder")
            .description("Lets THM Highway Builder own Auto Log disconnects, so its stats show.")
            .defaultValue(true)
            .build()
        );

        thm$onlyMainServer = sgThm.add(new BoolSetting.Builder()
            .name("only-main-server")
            .description("Only logs out in Survival, never in lobbies.")
            .defaultValue(false)
            .build()
        );

        thm$trustThmMembers = sgThm.add(new BoolSetting.Builder()
            .name("trust-thm-members")
            .description("Treats THM members as trusted for Only Trusted.")
            .defaultValue(true)
            .build()
        );

        thm$fastChecks = sgThm.add(new BoolSetting.Builder()
            .name("fast-checks")
            .description("Also checks every frame and on incoming packets, independent of FPS.")
            .defaultValue(true)
            .build()
        );

        thm$trustedRange = sgThm.add(new IntSetting.Builder()
            .name("trusted-range")
            .description("Only-trusted logs only within this many blocks. 0 means any distance.")
            .defaultValue(0)
            .min(0)
            .sliderRange(0, 128)
            .visible(onlyTrusted::get)
            .build()
        );
    }

    @Inject(method = "onActivate", at = @At("TAIL"))
    private void thm$onActivate(CallbackInfo ci) {
        synchronized (thm$netEntities) { thm$netEntities.clear(); }
        thm$netGameType = null;
        thm$netPos = null;
    }

    // Gate before the checks, so toggle-off can't fire on a suppressed lobby logout.
    @Inject(method = {"onTick", "onReceivePacket"}, at = @At("HEAD"), cancellable = true)
    private void thm$gate(CallbackInfo ci) {
        if (!thm$allowedHere()) ci.cancel();
    }

    @Unique
    private boolean thm$allowedHere() {
        if (!thm$isEnabled(thm$onlyMainServer)) return true;
        GameType type = thm$netGameType;
        if (type == null && mc.gameMode != null) type = mc.gameMode.getPlayerMode();
        return type == GameType.SURVIVAL;
    }

    // Packets apply at frame start; checking here skips the wait for the next tick end.
    @Unique @EventHandler
    private void thm$onFrame(Render3DEvent event) {
        if (thm$isEnabled(thm$fastChecks) && mc.player != null && mc.level != null) onTick(TickEvent.Post.get());
    }

    // The main thread has applied queued teleports by now.
    @Unique @EventHandler
    private void thm$onTickPre(TickEvent.Pre event) {
        thm$netPos = null;
    }

    // Runs on the Netty thread, so low FPS can't delay it. Closing the socket here is what vanilla does on errors.
    @Unique @EventHandler
    private void thm$onNetPacket(PacketEvent.Receive event) {
        Packet<?> packet = event.packet;
        if (packet instanceof ClientboundLoginPacket p) thm$resetNet(p.commonPlayerSpawnInfo().gameType());
        else if (packet instanceof ClientboundRespawnPacket p) thm$resetNet(p.commonPlayerSpawnInfo().gameType());
        else if (packet instanceof ClientboundGameEventPacket p && p.getEvent() == ClientboundGameEventPacket.CHANGE_GAME_MODE) thm$netGameType = GameType.byId((int) p.getParam());
        else if (packet instanceof ClientboundPlayerPositionPacket p && p.relatives().isEmpty()) thm$netPos = p.change().position();
        else if (packet instanceof ClientboundRemoveEntitiesPacket p) {
            synchronized (thm$netEntities) { for (int id : p.getEntityIds()) thm$netEntities.remove(id); }
        }

        if (!thm$isEnabled(thm$fastChecks) || thm$netLogged || !thm$allowedHere()) return;

        if (packet instanceof ClientboundSetHealthPacket p && p.getHealth() > 0 && p.getHealth() <= health.get()) {
            thm$netLog(event.connection, Component.literal("Health was lower than " + health.get() + "."));
        } else if (packet instanceof ClientboundAddEntityPacket p) {
            if (onlyTrusted.get() && p.getType() == EntityTypes.PLAYER && thm$withinTrustedRange(new Vec3(p.getX(), p.getY(), p.getZ()))) {
                var connection = mc.getConnection();
                PlayerInfo info = connection == null ? null : connection.getPlayerInfo(p.getUUID());
                if (info == null || !Friends.get().isFriend(info) && !thm$isTrustedMember(info.getProfile().name())) {
                    String name = info == null ? p.getUUID().toString() : info.getProfile().name();
                    thm$netLog(event.connection, Component.literal("Non-trusted player '" + ChatFormatting.RED + name + ChatFormatting.WHITE + "' appeared in your render distance."));
                    return;
                }
            }
            if (!entities.get().contains(p.getType())) return;
            synchronized (thm$netEntities) {
                // ponytail: spawn positions only; fine for crystals, moving entities fall back to the main-thread checks.
                thm$netEntities.put(p.getId(), Pair.of(p.getType(), new Vec3(p.getX(), p.getY(), p.getZ())));
                if (thm$entityLimitHit(p.getType())) thm$netLog(event.connection, Component.literal("Number of selected entities within range exceeded the limit."));
            }
        }
    }

    // Players outside trusted-range count as friends for Meteor's only-trusted tick check.
    @Redirect(method = "onTick", at = @At(value = "INVOKE", target = "Lmeteordevelopment/meteorclient/systems/friends/Friends;isFriend(Lnet/minecraft/world/entity/player/Player;)Z"))
    private boolean thm$isFriendInRange(Friends friends, Player player) {
        return friends.isFriend(player) || !thm$withinTrustedRange(player.position());
    }

    @Unique
    private boolean thm$withinTrustedRange(Vec3 target) {
        int range = thm$trustedRange == null ? 0 : thm$trustedRange.get();
        if (range <= 0) return true;
        Vec3 pos = thm$netPos;
        if (pos == null && mc.player != null) pos = mc.player.position();
        return pos == null || target.distanceToSqr(pos) <= (double) range * range;
    }

    @WrapOperation(method = "onTick", at = @At(value = "INVOKE",
        target = "Lmeteordevelopment/meteorclient/systems/friends/Friends;isFriend(Lnet/minecraft/world/entity/player/Player;)Z"))
    private boolean thm$trustMembers(Friends friends, Player player, Operation<Boolean> original) {
        return original.call(friends, player) || thm$isTrustedMember(player.getGameProfile().name());
    }

    @Unique
    private boolean thm$isTrustedMember(String name) {
        return thm$isEnabled(thm$trustThmMembers) && ThmMembers.isThmMember(name);
    }

    @Unique
    private void thm$resetNet(GameType type) {
        synchronized (thm$netEntities) { thm$netEntities.clear(); }
        thm$netGameType = type;
        thm$netPos = null;
    }

    @Unique
    private boolean thm$entityLimitHit(EntityType<?> spawned) {
        Vec3 pos = thm$netPos;
        if (pos == null && mc.player != null) pos = mc.player.position();
        if (pos == null) return false;

        double rangeSq = range.get() * range.get();
        int count = 0;
        for (Pair<EntityType<?>, Vec3> entity : thm$netEntities.values()) {
            if ((useTotalCount.get() || entity.left() == spawned) && entity.right().distanceToSqr(pos) <= rangeSq) count++;
        }
        return count >= (useTotalCount.get() ? combinedEntityThreshold.get() : individualEntityThreshold.get());
    }

    @Unique
    private void thm$netLog(Connection connection, Component reason) {
        thm$netLogged = true;
        Component text = Component.literal("[AutoLog] ").append(reason);
        connection.disconnect(text);

        mc.execute(() -> {
            thm$netLogged = false;
            if (thm$isEnabled(thm$disableHwyMonitorReconnect)) thm$prepareHwyMonitorTerminalLogout(reason.getString());
            if (thm$isEnabled(thm$disableHwyMonitorReconnect) || toggleAutoReconnect.get()) thm$forceAutoReconnectOff();
            Module self = (Module) (Object) this;
            if (toggleOff.get() && self.isActive()) self.toggle();
        });
    }

    @Inject(method = "disconnect(Lnet/minecraft/network/chat/Component;)V", at = @At("HEAD"), cancellable = true)
    private void thm$onDisconnect(Component reason, CallbackInfo ci) {
        String reasonText = thm$reasonText(reason);

        if (thm$isEnabled(thm$disableHwyMonitorReconnect)) {
            thm$prepareHwyMonitorTerminalLogout(reasonText);
            thm$forceAutoReconnectOff();
        }

        if (!thm$isEnabled(thm$disableHighwayBuilder)) return;

        HighwayBuilderTHM builder = Modules.get().get(HighwayBuilderTHM.class);
        if (builder == null || !builder.isActive()) return;

        if (builder.hardFailFromAutoLog(reason)) ci.cancel();
    }

    @Unique
    private boolean thm$isEnabled(Setting<Boolean> setting) {
        return setting != null && setting.get();
    }

    @Unique
    private String thm$reasonText(Component reason) {
        String text = reason == null ? null : reason.getString();
        return text == null || text.isBlank() ? "unknown" : text;
    }

    @Unique
    private void thm$prepareHwyMonitorTerminalLogout(String reason) {
        try {
            THMHwyMonitor monitor = Modules.get().get(THMHwyMonitor.class);
            if (monitor != null) monitor.prepareForTerminalLogout("autolog:" + reason);
            else THMHwyMonitor.signalNonRestartHardFailFromHighwayBuilder();
        } catch (NoClassDefFoundError | ExceptionInInitializerError ignored) {
            // Baritone-dependent monitor not available.
        }

        ServerReconnectService.getInstance().disarmReconnect("AutoLog terminal logout: " + reason);
    }

    @Unique
    private void thm$forceAutoReconnectOff() {
        AutoReconnect autoReconnect = Modules.get().get(AutoReconnect.class);
        if (autoReconnect != null && autoReconnect.isActive()) autoReconnect.toggle();
    }
}
