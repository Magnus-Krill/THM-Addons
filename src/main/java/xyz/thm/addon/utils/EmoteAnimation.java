/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.utils;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.animation.AnimationChannel;
import net.minecraft.client.animation.AnimationChannel.Interpolations;
import net.minecraft.client.animation.Keyframe;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.io.Reader;
import java.util.*;

/** One emote from a Blockbench (Bedrock) {@code .animation.json}. Zero {@code seconds} plays until the player moves. */
record EmoteAnimation(float seconds, float loopLength, Map<String, Bone> bones, List<Sound> sounds) {
    /** Channels are null when the file doesn't animate them. */
    record Bone(Keyframe[] rotation, Keyframe[] position, Keyframe[] scale) {}

    record Sound(float time, Identifier id) {}

    static final Set<String> BONES = Set.of("root", "head", "body", "right_arm", "left_arm", "right_leg", "left_leg", "prop");
    // Model pixels to blocks, including the player renderer's scale.
    private static final float PIXEL = 0.9375f / 16;

    boolean untilMoved() {
        return seconds == 0;
    }

    static Map<String, EmoteAnimation> parse(Reader reader) {
        JsonElement animations = JsonParser.parseReader(reader).getAsJsonObject().get("animations");
        if (animations == null) throw new IllegalArgumentException("not a Bedrock animation file");
        Map<String, EmoteAnimation> result = new LinkedHashMap<>();
        for (var entry : animations.getAsJsonObject().entrySet()) {
            String name = entry.getKey().substring(entry.getKey().lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
            try {
                result.put(name, parseAnimation(entry.getValue().getAsJsonObject()));
            } catch (RuntimeException e) {
                throw new IllegalArgumentException(name + ": " + e.getMessage(), e);
            }
        }
        return result;
    }

    private static EmoteAnimation parseAnimation(JsonObject json) {
        Map<String, Bone> bones = new LinkedHashMap<>();
        float lastKey = 0;
        JsonObject boneJson = json.has("bones") ? json.getAsJsonObject("bones") : new JsonObject();
        for (var entry : boneJson.entrySet()) {
            if (!BONES.contains(entry.getKey())) throw new IllegalArgumentException("unknown bone " + entry.getKey());
            JsonObject channels = entry.getValue().getAsJsonObject();
            Bone bone = new Bone(keyframes(channels.get("rotation")), keyframes(channels.get("position")), keyframes(channels.get("scale")));
            for (Keyframe[] keys : Arrays.asList(bone.rotation, bone.position, bone.scale)) {
                if (keys != null) lastKey = Math.max(lastKey, keys[keys.length - 1].timestamp());
            }
            bones.put(entry.getKey(), bone);
        }

        List<Sound> sounds = new ArrayList<>();
        if (json.has("sound_effects")) {
            for (var entry : json.getAsJsonObject("sound_effects").entrySet()) {
                JsonArray effects = new JsonArray();
                if (entry.getValue().isJsonArray()) effects = entry.getValue().getAsJsonArray();
                else effects.add(entry.getValue());
                for (JsonElement effect : effects) {
                    sounds.add(new Sound(Float.parseFloat(entry.getKey()), Identifier.parse(effect.getAsJsonObject().get("effect").getAsString())));
                }
            }
        }

        float length = json.has("animation_length") ? json.get("animation_length").getAsFloat() : lastKey;
        String loop = json.has("loop") ? json.get("loop").getAsString() : "false";
        if (loop.equals("true")) return new EmoteAnimation(0, length, bones, sounds);
        if (loop.equals("hold_on_last_frame")) return new EmoteAnimation(0, 0, bones, sounds);
        if (!(length > 0)) throw new IllegalArgumentException("needs a length or a loop mode");
        return new EmoteAnimation(length, 0, bones, sounds);
    }

    private static Keyframe[] keyframes(JsonElement json) {
        if (json == null) return null;
        if (!json.isJsonObject() || json.getAsJsonObject().has("vector")) {
            return new Keyframe[] {new Keyframe(0, vector(json), Interpolations.LINEAR)};
        }

        List<Keyframe> keys = new ArrayList<>();
        for (var entry : json.getAsJsonObject().entrySet()) {
            float time = Float.parseFloat(entry.getKey());
            JsonElement value = entry.getValue();
            if (!value.isJsonObject() || value.getAsJsonObject().has("vector")) {
                keys.add(new Keyframe(time, vector(value), Interpolations.LINEAR));
                continue;
            }
            JsonObject key = value.getAsJsonObject();
            Vector3f post = vector(key.has("post") ? key.get("post") : key.get("pre"));
            Vector3f pre = key.has("pre") ? vector(key.get("pre")) : post;
            boolean smooth = key.has("lerp_mode") && key.get("lerp_mode").getAsString().equals("catmullrom");
            keys.add(new Keyframe(time, pre, post, smooth ? Interpolations.CATMULLROM : Interpolations.LINEAR));
        }
        if (keys.isEmpty()) return null;
        keys.sort(Comparator.comparingDouble(Keyframe::timestamp));
        return keys.toArray(Keyframe[]::new);
    }

    private static Vector3f vector(JsonElement json) {
        if (json == null) throw new IllegalArgumentException("keyframe without a value");
        if (json.isJsonObject()) json = json.getAsJsonObject().get("vector");
        try {
            if (json.isJsonPrimitive()) return new Vector3f(json.getAsFloat());
            JsonArray a = json.getAsJsonArray();
            return new Vector3f(a.get(0).getAsFloat(), a.get(1).getAsFloat(), a.get(2).getAsFloat());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Molang expressions aren't supported");
        }
    }

    static Vector3f sample(Keyframe[] keys, float t) {
        int next = 0;
        while (next < keys.length && keys[next].timestamp() <= t) next++;
        if (next == 0) return new Vector3f(keys[0].preTarget());
        if (next == keys.length) return new Vector3f(keys[next - 1].postTarget());

        Keyframe from = keys[next - 1], to = keys[next];
        float alpha = (t - from.timestamp()) / (to.timestamp() - from.timestamp());
        // Blockbench smooths a segment when either end is smooth.
        AnimationChannel.Interpolation curve = from.interpolation() == Interpolations.CATMULLROM ? from.interpolation() : to.interpolation();
        return curve.apply(new Vector3f(), alpha, keys, next - 1, next, 1);
    }

    private float localTime(float t) {
        return loopLength > 0 ? t % loopLength : t;
    }

    /** Animated channels replace the vanilla pose by weight {@code w}; other bones keep it. */
    void pose(PlayerModel model, float seconds, float w) {
        float t = localTime(seconds);
        for (var entry : bones.entrySet()) {
            ModelPart part = switch (entry.getKey()) {
                case "head" -> model.head;
                case "body" -> model.body;
                case "right_arm" -> model.rightArm;
                case "left_arm" -> model.leftArm;
                case "right_leg" -> model.rightLeg;
                case "left_leg" -> model.leftLeg;
                default -> null;
            };
            if (part == null) continue;

            Bone bone = entry.getValue();
            if (bone.rotation != null) {
                Vector3f r = sample(bone.rotation, t).mul(Mth.DEG_TO_RAD);
                part.xRot = Mth.lerp(w, part.xRot, r.x);
                part.yRot = Mth.lerp(w, part.yRot, r.y);
                part.zRot = Mth.lerp(w, part.zRot, r.z);
            }
            if (bone.position != null) {
                Vector3f p = sample(bone.position, t).mul(w);
                part.x += p.x;
                part.y -= p.y;
                part.z += p.z;
            }
            if (bone.scale != null) {
                Vector3f s = sample(bone.scale, t);
                part.xScale = Mth.lerp(w, part.xScale, s.x);
                part.yScale = Mth.lerp(w, part.yScale, s.y);
                part.zScale = Mth.lerp(w, part.zScale, s.z);
            }
            separate(model, part, bone, w);
        }
    }

    /** Keeps flush faces from z-fighting. Vanilla tilts the legs by the same angle. */
    private static void separate(PlayerModel model, ModelPart part, Bone bone, float w) {
        if (part == model.rightArm) part.x -= 0.03f * w;
        else if (part == model.leftArm) part.x += 0.03f * w;
        else if (bone.rotation != null && (part == model.rightLeg || part == model.leftLeg)) {
            float tilt = (part == model.rightLeg ? 0.005f : -0.005f) * w;
            part.yRot += tilt;
            part.zRot += tilt;
        }
    }

    /** Sounds after {@code from} up to and including {@code to}. */
    List<Identifier> soundsBetween(float from, float to) {
        List<Identifier> due = new ArrayList<>();
        for (Sound sound : sounds) {
            boolean crossed = loopLength > 0
                ? to >= sound.time && Math.floor((to - sound.time) / loopLength) > Math.floor((from - sound.time) / loopLength)
                : sound.time > from && sound.time <= to;
            if (crossed) due.add(sound.id);
        }
        return due;
    }

    void moveBody(PoseStack pose, float seconds, float w) {
        transform("root", pose, seconds, w);
    }

    /** X and Y are mirrored here because the renderer flips the model afterwards. */
    void transform(String name, PoseStack pose, float seconds, float w) {
        Bone bone = bones.get(name);
        if (bone == null) return;
        float t = localTime(seconds);
        if (bone.position != null) {
            Vector3f p = sample(bone.position, t).mul(w * PIXEL);
            pose.translate(-p.x, p.y, p.z);
        }
        if (bone.rotation != null) {
            Vector3f r = sample(bone.rotation, t).mul(w * Mth.DEG_TO_RAD);
            pose.mulPose(new Quaternionf().rotationZYX(r.z, -r.y, -r.x));
        }
        if (bone.scale != null) {
            Vector3f s = sample(bone.scale, t);
            pose.scale(Mth.lerp(w, 1, s.x), Mth.lerp(w, 1, s.y), Mth.lerp(w, 1, s.z));
        }
    }
}
