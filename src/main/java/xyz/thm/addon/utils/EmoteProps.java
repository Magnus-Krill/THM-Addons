/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.utils;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BeaconRenderer;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.entity.BannerPatternLayers;
import net.minecraft.world.level.block.entity.BannerPatterns;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import xyz.thm.addon.system.THMSystem;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/** Items that emotes leave in the world. They exist only on this client, until their chunk unloads. */
public final class EmoteProps {
    static final String FLAG = "flag", BEACON = "beacon";
    private static final int MAX = 32;
    private static final float BEAM_START = 1.25f, BEAM_GROW = 0.4f;
    private static final int OPEN_SKY = 1024;

    private static final List<Prop> props = new ArrayList<>();

    private static final class Prop {
        final ClientLevel level;
        final String name;
        final ItemStack stack;
        final EmoteAnimation emote;
        final Vec3 pos;
        final float yaw;
        /** Where the prop ends up. */
        final Vec3 ground;
        /** Time of the last prop keyframe; leaving the emote earlier removes the prop. */
        final float planted;
        final BooleanSupplier playing;
        int age;
        int beamHeight;

        Prop(ClientLevel level, Player player, String name, ItemStack stack, EmoteAnimation emote, BooleanSupplier playing) {
            this.level = level;
            this.name = name;
            this.stack = stack;
            this.emote = emote;
            this.playing = playing;
            pos = player.position();
            yaw = player.yBodyRot;
            var keys = emote.bones().get("prop").position();
            planted = keys[keys.length - 1].timestamp();
            Vector3f end = at(planted);
            ground = pos.add(end.x, 0, end.z);
        }

        Vector3f at(float seconds) {
            PoseStack pose = new PoseStack();
            place(pose, seconds);
            return pose.last().pose().getTranslation(new Vector3f());
        }

        void place(PoseStack pose, float seconds) {
            pose.mulPose(Axis.YP.rotationDegrees(180 - yaw));
            emote.transform("prop", pose, seconds, 1);
        }
    }

    private EmoteProps() {}

    static void start(Player player, String name, EmoteAnimation emote, BooleanSupplier playing) {
        var bone = emote.bones().get("prop");
        ItemStack stack = item(name);
        if (stack.isEmpty() || bone == null || bone.position() == null) return;
        Prop prop = new Prop(mc.level, player, name, stack, emote, playing);
        // Planting again on the same spot replaces the old one.
        props.removeIf(old -> old.name.equals(name) && old.ground.distanceToSqr(prop.ground) < 0.25);
        if (props.size() >= MAX) props.removeFirst();
        props.add(prop);
    }

    private static ItemStack item(String name) {
        if (name.equals(BEACON)) return new ItemStack(Items.BEACON);
        if (!name.equals(FLAG)) return ItemStack.EMPTY;
        // A road: grey with a yellow center line.
        ItemStack flag = new ItemStack(Items.BANNER.pick(DyeColor.GRAY));
        var patterns = mc.level.registryAccess().lookupOrThrow(Registries.BANNER_PATTERN);
        flag.set(DataComponents.BANNER_PATTERNS, new BannerPatternLayers.Builder()
            .addIfRegistered(patterns, BannerPatterns.STRIPE_CENTER, DyeColor.YELLOW)
            .addIfRegistered(patterns, BannerPatterns.BORDER, DyeColor.BLACK).build());
        return flag;
    }

    /** What the player holds while the emote runs, or null to keep their own item. */
    static ItemStack held(String name, float seconds) {
        if (name.equals(BEACON)) return ItemStack.EMPTY;
        if (!name.equals(FLAG)) return null;
        return seconds < 2.2f ? new ItemStack(Items.MACE) : ItemStack.EMPTY;
    }

    static void tick() {
        props.removeIf(EmoteProps::isGone);
        for (Prop prop : props) tick(prop);
    }

    private static boolean isGone(Prop prop) {
        if (mc.level != prop.level || mc.player == null) return true;
        if (prop.age / 20f < prop.planted && !prop.playing.getAsBoolean()) return true;
        BlockPos block = BlockPos.containing(prop.ground);
        // Not ClientLevel.hasChunk: it is always true.
        if (!prop.level.getChunkSource().hasChunk(block.getX() >> 4, block.getZ() >> 4)) return true;
        double range = 16 * (mc.options.getEffectiveRenderDistance() + 1);
        return mc.player.position().subtract(prop.ground).horizontalDistanceSqr() > range * range;
    }

    private static void tick(Prop prop) {
        ClientLevel level = prop.level;
        Vec3 ground = prop.ground;
        float before = prop.age / 20f, now = ++prop.age / 20f;
        if (before < prop.planted) {
            float y = prop.at(now).y;
            if (y < 0.01f && y < prop.at(before).y - 0.01f) dust(prop);
        }
        if (!prop.name.equals(BEACON) || now < BEAM_START) return;

        if (prop.beamHeight == 0 || prop.age % 20 == 0) prop.beamHeight = beamHeight(level, ground);
        if (prop.age % 80 == 0) {
            level.playLocalSound(ground.x, ground.y, ground.z, SoundEvents.BEACON_AMBIENT, SoundSource.BLOCKS, 1, 1, false);
        }
        if (prop.beamHeight < OPEN_SKY && prop.age % 2 == 0) {
            var random = level.getRandom();
            level.addParticle(ParticleTypes.END_ROD, ground.x, ground.y + prop.beamHeight - 0.1, ground.z,
                random.nextGaussian() * 0.12, -0.03, random.nextGaussian() * 0.12);
        }
    }

    private static void dust(Prop prop) {
        BlockState below = prop.level.getBlockState(BlockPos.containing(prop.ground.x, prop.ground.y - 0.1, prop.ground.z));
        if (below.isAir()) return;
        var dust = new BlockParticleOption(ParticleTypes.BLOCK, below);
        for (int i = 0; i < 24; i++) {
            double angle = i * Math.PI / 12, x = Math.cos(angle), z = Math.sin(angle);
            prop.level.addParticle(dust, prop.ground.x + x * 0.4, prop.ground.y + 0.1, prop.ground.z + z * 0.4, x * 0.3, 0.2, z * 0.3);
        }
    }

    /** Stops at the first solid ceiling, such as the Nether roof. */
    private static int beamHeight(ClientLevel level, Vec3 ground) {
        var pos = BlockPos.containing(ground).mutable();
        int base = pos.getY();
        while (pos.getY() < level.getMaxY()) {
            pos.move(0, 1, 0);
            if (level.getBlockState(pos).isSolidRender()) return pos.getY() - base;
        }
        return OPEN_SKY;
    }

    /** Called from the vanilla entity pass. */
    public static void submit(PoseStack pose, SubmitNodeCollector queue) {
        if (props.isEmpty() || !THMSystem.get().showEmotes.get()) return;
        Vec3 cam = mc.gameRenderer.mainCamera().position();
        float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        for (Prop prop : props) {
            if (prop.level != mc.level) continue;
            float seconds = (prop.age + partial) / 20;
            BlockPos lit = BlockPos.containing(prop.ground.x, prop.ground.y + 0.5, prop.ground.z);
            int light = LightCoordsUtil.pack(prop.name.equals(BEACON) ? 15 : prop.level.getBrightness(LightLayer.BLOCK, lit),
                prop.level.getBrightness(LightLayer.SKY, lit));

            pose.pushPose();
            pose.translate(prop.pos.x - cam.x, prop.pos.y - cam.y, prop.pos.z - cam.z);
            prop.place(pose, seconds);
            // Item models are centered; this puts their bottom on the bone.
            pose.translate(0, 0.5f, 0);
            ItemStackRenderState item = new ItemStackRenderState();
            mc.getItemModelResolver().updateForTopItem(item, prop.stack, ItemDisplayContext.NONE, prop.level, null, 0);
            item.submit(pose, queue, light, OverlayTexture.NO_OVERLAY, 0);
            pose.popPose();

            if (prop.name.equals(BEACON) && prop.beamHeight > 0) beam(prop, seconds, partial, pose, queue, cam);
        }
    }

    private static void beam(Prop prop, float seconds, float partial, PoseStack pose, SubmitNodeCollector queue, Vec3 cam) {
        float grown = Math.clamp((seconds - BEAM_START) / BEAM_GROW, 0f, 1f);
        int color = 0xFF000000 | THMSystem.get().thmColor.get().getPacked();
        pose.pushPose();
        // The beam renderer adds half a block on X and Z.
        pose.translate(prop.ground.x - cam.x - 0.5, prop.ground.y - cam.y + 0.3, prop.ground.z - cam.z - 0.5);
        pose.scale(1, grown * (prop.beamHeight - 0.3f) / prop.beamHeight, 1);
        BeaconRenderer.submitBeaconBeam(pose, queue, BeaconRenderer.BEAM_LOCATION, 1,
            Math.floorMod(prop.level.getGameTime(), 40) + partial, 0, prop.beamHeight, color, 0.12f, 0.17f);
        pose.popPose();
    }
}
