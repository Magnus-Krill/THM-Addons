/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.utils;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.mojang.blaze3d.vertex.PoseStack;
import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.utils.player.ChatUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.CameraType;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.resources.sounds.EntityBoundSoundInstance;
import net.minecraft.network.protocol.common.ServerboundClientInformationPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import xyz.thm.addon.THMAddon;
import xyz.thm.addon.mixin.accessor.PlayerModelPartsAccessor;
import xyz.thm.addon.system.THMSystem;

import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/** Player emotes, shared with nearby addon users through the skin-layer byte that servers relay. */
public final class Emotes {
    // Vanilla never sets bit 7. Hat changes are broadcast server-wide, so that bit stays untouched.
    private static final int SIGNAL = 0x80, HAT = 0x40, ID = 0x3F;
    // Long enough for a lagging server to see the signal before the real layers return.
    private static final int SIGNAL_TICKS = 10;
    private static final int PREVIEW_ID = Integer.MIN_VALUE;
    private static final float FADE_SECONDS = 0.25f;

    private static final String FOLDER = "/assets/thm-addon/emotes/";
    // Position + 1 is the network ID: only append. 63 stays free for NPCs that set every layer bit.
    static final List<String> IDS = new Gson().fromJson(resource("ids.json"), new TypeToken<List<String>>() {}.getType());
    static final Map<String, EmoteAnimation> BUNDLED = EmoteAnimation.parse(resource("emotes.animation.json"));
    private static Map<String, EmoteAnimation> local = Map.of();

    private static final Emotes INSTANCE = new Emotes();
    private static final Map<Integer, Playing> playing = new HashMap<>();
    private static int signalTicks;
    private static boolean restoreCamera;

    private record Playing(String name, EmoteAnimation emote, int startAge, Vec3 startPos) {}

    private Emotes() {}

    private static Reader resource(String name) {
        return new InputStreamReader(Emotes.class.getResourceAsStream(FOLDER + name), StandardCharsets.UTF_8);
    }

    public static void init() {
        MeteorClient.EVENT_BUS.subscribe(INSTANCE);
        loadLocal();
    }

    /** Rereads the player's own files, so an animator sees each export without a restart. */
    private static void loadLocal() {
        File folder = new File(MeteorClient.FOLDER, "thm/emotes");
        folder.mkdirs();
        File[] files = folder.listFiles((dir, name) -> name.endsWith(".animation.json"));
        Map<String, EmoteAnimation> loaded = new LinkedHashMap<>();
        for (File file : files == null ? new File[0] : files) {
            try (Reader reader = Files.newBufferedReader(file.toPath())) {
                loaded.putAll(EmoteAnimation.parse(reader));
            } catch (IOException | RuntimeException e) {
                THMAddon.LOG.warn("Failed to load emote file {}", file.getName(), e);
                if (mc.player != null) ChatUtils.warning("Emote file %s: %s", file.getName(), e.getMessage());
            }
        }
        local = loaded;
    }

    public static List<String> bundledNames() {
        return IDS;
    }

    public static Set<String> names() {
        Set<String> names = new LinkedHashSet<>(IDS);
        names.addAll(local.keySet());
        return names;
    }

    private static void start(Player player, String name, EmoteAnimation emote) {
        Playing p = new Playing(name, emote, player.tickCount, player.position());
        playing.put(player.getId(), p);
        EmoteProps.start(player, name, emote, () -> playing.get(player.getId()) == p);
        Identifier song = Identifier.fromNamespaceAndPath("thm-addon", "emote." + name);
        if (THMSystem.get().emoteMusic.get() && mc.getSoundManager().getSoundEvent(song) != null) {
            mc.getSoundManager().play(new Song(song, player, p));
        }
    }

    /** Follows the player and loops until their emote ends. Uses the jukebox volume. */
    private static final class Song extends EntityBoundSoundInstance {
        private final int entityId;
        private final Playing emote;

        private Song(Identifier song, Player player, Playing emote) {
            super(SoundEvent.createVariableRangeEvent(song), SoundSource.RECORDS, 0.6f, 1, player, 0);
            this.entityId = player.getId();
            this.emote = emote;
            looping = true;
        }

        @Override
        public void tick() {
            super.tick();
            if (playing.get(entityId) != emote) stop();
        }
    }

    /** Playing the running emote again stops it. */
    public static void play(String name) {
        if (mc.player == null) return;
        if (ChunkResync.isActive()) {
            ChatUtils.warning("Can't emote during a chunk refresh.");
            return;
        }
        Playing current = playing.get(mc.player.getId());
        if (current != null && current.name.equals(name)) {
            stop();
            return;
        }
        loadLocal();
        EmoteAnimation emote = local.getOrDefault(name, BUNDLED.get(name));
        if (emote == null) {
            ChatUtils.warning("Unknown emote: %s", name);
            return;
        }

        start(mc.player, name, emote);
        if (!IDS.contains(name)) ChatUtils.info("Previewing %s. Only you can see it.", name);
        if (IDS.contains(name) || current != null) signal(name);
        if (THMSystem.get().emoteThirdPerson.get() && mc.options.getCameraType().isFirstPerson()) {
            mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
            restoreCamera = true;
        }
    }

    public static void stop() {
        if (mc.player != null && playing.remove(mc.player.getId()) != null && !ChunkResync.isActive()) signal(null);
    }

    private static void signal(String name) {
        ClientInformation o = mc.options.buildPlayerInformation();
        mc.player.connection.broadcastClientInformation(new ClientInformation(o.language(), o.viewDistance(),
            o.chatVisibility(), o.chatColors(), encode(o.modelCustomisation(), name), o.mainHand(),
            o.textFilteringEnabled(), o.allowsListing(), o.particleStatus()));
        signalTicks = SIGNAL_TICKS;
    }

    /** Null and names without an ID encode a stop. */
    static int encode(int layers, String name) {
        return SIGNAL | layers & HAT | IDS.indexOf(name) + 1;
    }

    static boolean isSignal(int layers) {
        return (layers & SIGNAL) != 0;
    }

    /** Null for a stop or an emote this version doesn't know. */
    static String decode(int layers) {
        int id = layers & ID;
        return id == 0 || id > IDS.size() ? null : IDS.get(id - 1);
    }

    // Reads packets instead of entity state: a signal and its reset can arrive within one client tick.
    @EventHandler
    private void onReceive(PacketEvent.Receive event) {
        if (!(event.packet instanceof ClientboundSetEntityDataPacket packet)) return;
        int layersId = PlayerModelPartsAccessor.thm$getModelParts().id();
        for (var item : packet.packedItems()) {
            if (item.id() == layersId && item.value() instanceof Byte layers && isSignal(layers)) {
                mc.execute(() -> onSignal(packet.id(), decode(layers)));
            }
        }
    }

    private static void onSignal(int entityId, String name) {
        if (mc.level == null || !(mc.level.getEntity(entityId) instanceof Player player) || player == mc.player) return;
        if (name == null) playing.remove(entityId);
        else if (THMSystem.get().showEmotes.get()) {
            start(player, name, BUNDLED.get(name));
        }
    }

    // Skin-layer togglers would overwrite the signal before the server relays it. onTick sends the latest options.
    @EventHandler
    private void onSend(PacketEvent.Send event) {
        if (signalTicks > 0 && !ChunkResync.isActive() && event.packet instanceof ServerboundClientInformationPacket packet
            && !isSignal(packet.information().modelCustomisation())) event.cancel();
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (signalTicks > 0 && --signalTicks == 0 && mc.player != null) {
            // Not broadcastOptions: it skips options it believes it already sent.
            mc.player.connection.send(new ServerboundClientInformationPacket(mc.options.buildPlayerInformation()));
        }
        playing.entrySet().removeIf(entry -> hasEnded(entry.getKey(), entry.getValue()));
        playing.forEach(Emotes::playSounds);
        EmoteProps.tick();

        if (restoreCamera && (mc.player == null || !playing.containsKey(mc.player.getId()))) {
            restoreCamera = false;
            if (mc.options.getCameraType() == CameraType.THIRD_PERSON_FRONT) mc.options.setCameraType(CameraType.FIRST_PERSON);
        }
    }

    private static void playSounds(int entityId, Playing p) {
        Entity entity = mc.level == null ? null : mc.level.getEntity(entityId);
        if (entity == null || entityId == PREVIEW_ID) return;
        float now = seconds(entity.tickCount, p);
        for (Identifier sound : p.emote.soundsBetween(now - 0.05f, now)) {
            mc.level.playLocalSound(entity, SoundEvent.createVariableRangeEvent(sound), SoundSource.PLAYERS, 0.6f, 1);
        }
    }

    private static boolean hasEnded(int entityId, Playing p) {
        Entity entity = mc.level == null ? null : mc.level.getEntity(entityId);
        if (entity == null || entity.tickCount < p.startAge) return true;
        // One block leaves room for remote players still interpolating to where they stopped.
        if (p.emote.untilMoved()) return entity.position().distanceToSqr(p.startPos) > 1;
        return seconds(entity.tickCount, p) > p.emote.seconds();
    }

    /** Poses a wheel preview without touching the real player. The next tick drops the entry. */
    public static void preview(AvatarRenderState state, String name, float seconds) {
        EmoteAnimation emote = local.getOrDefault(name, BUNDLED.get(name));
        if (emote == null) return;
        state.id = PREVIEW_ID;
        state.ageInTicks = 20 * (emote.untilMoved() ? seconds : seconds % emote.seconds());
        playing.put(PREVIEW_ID, new Playing(name, emote, 0, Vec3.ZERO));
    }

    public static void pose(PlayerModel model, AvatarRenderState state) {
        Playing p = visible(state);
        if (p == null) return;
        float seconds = seconds(state.ageInTicks, p);
        p.emote.pose(model, seconds, weight(state, p));

        ItemStack held = EmoteProps.held(p.name, seconds);
        if (held == null) return;
        var resolver = mc.getItemModelResolver();
        resolver.updateForTopItem(state.rightHandItemState, held, ItemDisplayContext.THIRD_PERSON_RIGHT_HAND, mc.level, null, 0);
        state.leftHandItemState.clear();
    }

    public static void moveBody(AvatarRenderState state, PoseStack pose) {
        Playing p = visible(state);
        if (p != null) p.emote.moveBody(pose, seconds(state.ageInTicks, p), weight(state, p));
    }

    private static Playing visible(AvatarRenderState state) {
        Playing p = playing.get(state.id);
        if (p == null || state.deathTime > 0 || state.hasPose(Pose.SLEEPING)) return null;
        boolean fullBodyBusy = state.isFallFlying || state.swimAmount > 0 || state.isPassenger;
        return p.emote.untilMoved() && fullBodyBusy ? null : p;
    }

    private static float seconds(float age, Playing p) {
        return (age - p.startAge) / 20;
    }

    private static float weight(AvatarRenderState state, Playing p) {
        float t = seconds(state.ageInTicks, p);
        float left = p.emote.untilMoved() ? FADE_SECONDS : p.emote.seconds() - t;
        return Mth.clamp(Math.min(t, left) / FADE_SECONDS, 0, 1);
    }
}
