/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.gui;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.VertexConsumer;
import meteordevelopment.meteorclient.utils.Utils;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import net.minecraft.world.entity.Pose;
import org.joml.Matrix3x2f;
import org.joml.Matrix3x2fc;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import com.mojang.blaze3d.platform.InputConstants;
import xyz.thm.addon.system.THMSystem;
import xyz.thm.addon.utils.Emotes;

import java.util.List;

/** Hold the key, point at an emote and release. A short tap keeps the wheel open for clicking. */
public class EmoteWheelScreen extends Screen {
    private static final int SLOTS = 8;
    private static final float SLOT_ANGLE = Mth.TWO_PI / SLOTS;
    private static final long TAP_MS = 250;

    private static KeyMapping key;

    private final List<String> emotes = List.copyOf(Emotes.names());
    private final int pages = Mth.positiveCeilDiv(emotes.size(), SLOTS);
    private final long openedAt = Util.getMillis();
    private int page;
    private String hovered;
    private long hoveredAt;

    public EmoteWheelScreen() {
        super(Component.translatable("key.thm-addon.emote-wheel"));
    }

    public static void registerKey() {
        var category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("thm-addon", "general"));
        key = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.thm-addon.emote-wheel", InputConstants.KEY_B, category));
    }

    public static void openOnKey(Minecraft mc) {
        boolean pressed = false;
        while (key.consumeClick()) pressed = true;
        if (pressed && mc.player != null && mc.gui.screen() == null) mc.gui.setScreen(new EmoteWheelScreen());
    }

    /** Clockwise from the top, or -1 inside the center. */
    static int slotAt(double dx, double dy, double innerRadius) {
        if (dx * dx + dy * dy < innerRadius * innerRadius) return -1;
        return Math.floorMod(Math.round(Math.atan2(dx, -dy) / SLOT_ANGLE), SLOTS);
    }

    private String emoteAt(int slot) {
        int index = page * SLOTS + slot;
        return slot >= 0 && index < emotes.size() ? emotes.get(index) : null;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
        super.extractRenderState(graphics, mouseX, mouseY, a);
        int cx = width / 2, cy = height / 2;
        float outer = Math.min(120, height / 2f - 14), inner = outer * 0.42f;

        int slot = slotAt(mouseX - cx, mouseY - cy, inner);
        String emote = emoteAt(slot);
        if (emote != null && !emote.equals(hovered)) hoveredAt = Util.getMillis();
        hovered = emote;

        int filled = Math.min(SLOTS, emotes.size() - page * SLOTS);
        int highlight = 0xC0000000 | THMSystem.get().thmColor.get().getPacked() & 0xFFFFFF;
        graphics.guiRenderState.addGuiElement(new Ring(new Matrix3x2f(graphics.pose()), cx, cy, inner, outer,
            filled, emote == null ? -1 : slot, highlight));

        float middle = (inner + outer) / 2;
        for (int i = 0; i < filled; i++) {
            int x = Math.round(cx + middle * Mth.sin(i * SLOT_ANGLE));
            int y = Math.round(cy - middle * Mth.cos(i * SLOT_ANGLE));
            graphics.centeredText(font, Utils.nameToTitle(emoteAt(i)), x, y - font.lineHeight / 2, 0xFFFFFFFF);
        }
        if (pages > 1) graphics.centeredText(font, "Scroll: " + (page + 1) + "/" + pages, cx, Math.round(cy + outer) + 3, 0xFFFFFFFF);
        if (emote != null) preview(graphics, emote, cx, cy, inner);
    }

    /** The player performing the emote in the center. */
    private void preview(GuiGraphicsExtractor graphics, String emote, int cx, int cy, float inner) {
        if (minecraft.player == null || !(minecraft.getEntityRenderDispatcher().getRenderer(minecraft.player)
            .createRenderState(minecraft.player, 1) instanceof AvatarRenderState state)) return;
        state.shadowPieces.clear();
        state.outlineColor = 0;
        state.nameTag = null;
        state.pose = Pose.STANDING;
        state.isCrouching = state.isFallFlying = state.isPassenger = false;
        state.swimAmount = state.walkAnimationSpeed = 0;
        state.bodyRot = 200;
        state.yRot = state.xRot = 0;
        state.scale = 1;
        Emotes.preview(state, emote, (Util.getMillis() - hoveredAt) / 1000f);

        int half = Math.round(inner);
        graphics.entity(state, inner * 0.7f, new Vector3f(0, 1, 0), new Quaternionf().rotateZ(Mth.PI), null,
            cx - half, cy - half, cx + half, cy + half);
    }

    private void choose() {
        String emote = hovered;
        onClose();
        Emotes.play(emote);
    }

    private void released() {
        if (hovered != null) choose();
        else if (Util.getMillis() - openedAt > TAP_MS) onClose();
    }

    @Override
    public boolean keyReleased(KeyEvent event) {
        if (!key.matches(event)) return super.keyReleased(event);
        released();
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (!key.matchesMouse(event)) return super.mouseReleased(event);
        released();
        return true;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() != InputConstants.MOUSE_BUTTON_LEFT || hovered == null) return super.mouseClicked(event, doubleClick);
        choose();
        return true;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        page = Math.floorMod(page - (int) Math.signum(scrollY), pages);
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean isInGameUi() {
        return true;
    }

    @Override
    public void extractTransparentBackground(GuiGraphicsExtractor graphics) {
        graphics.fill(0, 0, width, height, 0x40000000);
    }

    private record Ring(Matrix3x2fc pose, int cx, int cy, float inner, float outer, int filled, int hovered, int highlight)
        implements GuiElementRenderState {
        private static final int STEPS = 9;
        private static final float GAP = 0.015f;

        @Override
        public void buildVertices(VertexConsumer vertices) {
            for (int slot = 0; slot < SLOTS; slot++) {
                int color = slot == hovered ? highlight : slot < filled ? 0xB0101018 : 0x50101018;
                float start = (slot - 0.5f) * SLOT_ANGLE + GAP, step = (SLOT_ANGLE - 2 * GAP) / STEPS;
                for (int i = 0; i < STEPS; i++) {
                    float from = start + i * step, to = from + step;
                    vertex(vertices, from, outer, color);
                    vertex(vertices, from, inner, color);
                    vertex(vertices, to, inner, color);
                    vertex(vertices, to, outer, color);
                }
            }
        }

        private void vertex(VertexConsumer vertices, float angle, float radius, int color) {
            vertices.addVertexWith2DPose(pose, cx + radius * Mth.sin(angle), cy - radius * Mth.cos(angle)).setColor(color);
        }

        @Override
        public RenderPipeline pipeline() {
            return RenderPipelines.GUI;
        }

        @Override
        public TextureSetup textureSetup() {
            return TextureSetup.noTexture();
        }

        @Override
        public ScreenRectangle scissorArea() {
            return null;
        }

        @Override
        public ScreenRectangle bounds() {
            int radius = Mth.ceil(outer);
            return new ScreenRectangle(cx - radius, cy - radius, 2 * radius, 2 * radius).transformMaxBounds(pose);
        }
    }
}
