/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.utils;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.player.PlayerModel;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.io.StringReader;
import java.util.HashSet;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class EmotesTest {
    private static final int HAT = 0x40, ALL_LAYERS = 0x7F;

    @Test
    void soundsPlayOncePerPassAndRepeatWithTheLoop() {
        String sounds = "\"animation_length\": 1, \"sound_effects\": {\"0.5\": [{\"effect\": \"a\"}, {\"effect\": \"b\"}], \"0.8\": {\"effect\": \"c\"}}";
        var once = parse("{\"animations\": {\"x\": {" + sounds + "}}}").get("x");
        var loop = parse("{\"animations\": {\"x\": {\"loop\": true, " + sounds + "}}}").get("x");
        assertEquals(2, once.soundsBetween(0.45f, 0.5f).size());
        assertEquals(0, once.soundsBetween(0.5f, 0.55f).size());
        int first = 0, looped = 0;
        for (int tick = 1; tick <= 60; tick++) {
            first += once.soundsBetween((tick - 1) / 20f, tick / 20f).size();
            looped += loop.soundsBetween((tick - 1) / 20f, tick / 20f).size();
        }
        assertEquals(3, first);
        assertEquals(9, looped);
    }

    @Test
    void propsEndUpOnTheGroundInFrontOfThePlayer() {
        for (String name : new String[] {EmoteProps.FLAG, EmoteProps.BEACON}) {
            var keys = Emotes.BUNDLED.get(name).bones().get("prop").position();
            Vector3f end = new Vector3f(keys[keys.length - 1].postTarget());
            assertTrue(end.y <= 0 && end.z < -8, name);
        }
    }

    @Test
    void everyBundledEmoteHasOneNetworkIdAndLeavesAllBitsFree() {
        assertEquals(new HashSet<>(Emotes.IDS), Emotes.BUNDLED.keySet());
        assertEquals(Emotes.IDS.size(), Emotes.BUNDLED.size());
        assertTrue(Emotes.IDS.size() <= 62);
        assertFalse(Emotes.IDS.contains("stop"));
    }

    @Test
    void everyEmoteSurvivesTheSignedNetworkByteAndKeepsTheHat() {
        for (String emote : Emotes.IDS) {
            for (int layers : new int[] {0, HAT, ALL_LAYERS}) {
                byte sent = (byte) Emotes.encode(layers, emote);
                assertTrue(Emotes.isSignal(sent));
                assertEquals(emote, Emotes.decode(sent));
                assertEquals(layers & HAT, sent & HAT);
            }
        }
    }

    @Test
    void stopAndUnknownEmotesDecodeToNothing() {
        assertNull(Emotes.decode((byte) Emotes.encode(ALL_LAYERS, null)));
        assertNull(Emotes.decode((byte) Emotes.encode(ALL_LAYERS, "local-preview")));
        assertNull(Emotes.decode((byte) 0xBF));
        assertNull(Emotes.decode((byte) 0xFF));
    }

    @Test
    void vanillaLayersAreNeverASignal() {
        for (int layers = 0; layers <= ALL_LAYERS; layers++) assertFalse(Emotes.isSignal((byte) layers));
    }

    @Test
    void readsEveryKeyframeFormBlockbenchExports() {
        var emote = parse("""
            {"animations": {"animation.thm.Test": {"loop": "hold_on_last_frame", "bones": {"head": {
              "scale": 2,
              "position": {"vector": [1, 2, 3]},
              "rotation": {"1.0": {"pre": [10, 0, 0], "post": ["50", 0, 0]}, "0.0": [0, 0, 0], "2.0": {"post": [70, 0, 0], "lerp_mode": "linear"}}
            }}}}}""").get("test");
        assertTrue(emote.untilMoved());
        var head = emote.bones().get("head");
        assertEquals(new Vector3f(2), EmoteAnimation.sample(head.scale(), 5));
        assertEquals(new Vector3f(1, 2, 3), EmoteAnimation.sample(head.position(), 0));
        assertEquals(5, EmoteAnimation.sample(head.rotation(), 0.5f).x, 1e-4);
        assertEquals(60, EmoteAnimation.sample(head.rotation(), 1.5f).x, 1e-4);
        assertEquals(70, EmoteAnimation.sample(head.rotation(), 9).x, 1e-4);
    }

    @Test
    void rejectsFilesTheGameCannotPlay() {
        assertRejected("unknown bone", "\"loop\": true, \"bones\": {\"tail\": {}}");
        assertRejected("Molang", "\"loop\": true, \"bones\": {\"head\": {\"rotation\": [\"math.sin(1)\", 0, 0]}}");
        assertRejected("length", "\"bones\": {\"head\": {\"rotation\": [0, 0, 0]}}");
    }

    /** Limb tips measured in Blockbench 5.2.4 with docs/emotes/player.geo.json. */
    @Test
    void posesMatchBlockbench() {
        var emotes = parse("""
            {"animations": {
              "sit": {"loop": true, "bones": {"root": {"position": [0, -10, 0]}, "right_arm": {"rotation": [-34, 0, 0]}, "right_leg": {"rotation": [-86, 11, 0]}}},
              "lay": {"loop": true, "bones": {"root": {"rotation": [-90, 0, 0], "position": [0, 3.5, -15]}}},
              "dab": {"loop": true, "bones": {"right_arm": {"rotation": [-109, -57, 0]}, "left_arm": {"rotation": [0, 0, -115]}}},
              "shift": {"loop": true, "bones": {"left_arm": {"position": [5, 0, 0]}}}
            }}""");
        assertTip(emotes.get("sit"), "right_arm", 5, 3.7f, -5.6f);
        assertTip(emotes.get("sit"), "right_leg", 3.8f, 1.3f, -9.8f);
        assertTip(emotes.get("lay"), "right_arm", 5, 3.5f, -3);
        assertTip(emotes.get("lay"), "left_leg", -1.9f, 3.5f, -13);
        assertTip(emotes.get("dab"), "right_arm", -2.9f, 25.3f, -5.1f);
        assertTip(emotes.get("dab"), "left_arm", -14.1f, 26.2f, 0);
        assertTip(emotes.get("shift"), "left_arm", -10, 12, 0);
    }

    private static void assertTip(EmoteAnimation emote, String limb, float x, float y, float z) {
        ModelPart root = LayerDefinition.create(PlayerModel.createMesh(CubeDeformation.NONE, false), 64, 64).bakeRoot();
        emote.pose(new PlayerModel(root, false), 0, 1);

        // Same order as LivingEntityRenderer.submit.
        PoseStack pose = new PoseStack();
        emote.moveBody(pose, 0, 1);
        pose.scale(-1, -1, 1);
        pose.scale(0.9375f, 0.9375f, 0.9375f);
        pose.translate(0, -1.501f, 0);
        root.getChild(limb).translateAndRotate(pose);
        Vector3f tip = pose.last().pose().transformPosition(new Vector3f(0, 10 / 16f, 0)).mul(16 / 0.9375f);
        assertEquals(x, tip.x, 0.15, limb + " x");
        assertEquals(y, tip.y, 0.15, limb + " y");
        assertEquals(z, tip.z, 0.15, limb + " z");
    }

    private static Map<String, EmoteAnimation> parse(String json) {
        return EmoteAnimation.parse(new StringReader(json));
    }

    private static void assertRejected(String reason, String animation) {
        var error = assertThrows(IllegalArgumentException.class, () -> parse("{\"animations\": {\"bad\": {" + animation + "}}}"));
        assertTrue(error.getMessage().contains("bad: ") && error.getMessage().contains(reason), error.getMessage());
    }
}
