/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */







package xyz.thm.addon.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.Scoreboard;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import xyz.thm.addon.utils.ExtraTab;
import xyz.thm.addon.utils.FastTab;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

@Mixin(PlayerTabOverlay.class)
public abstract class PlayerListHudMixin {
    @Shadow @Final private Minecraft minecraft;
    @Shadow private boolean visible;
    @Shadow private Component header;
    @Shadow private Component footer;

    // Auto scale state for the frame being built: name widths in list order, then each column's x and width.
    @Unique private int[] thmAddon$nameWidths = new int[0];
    @Unique private int thmAddon$names;
    @Unique private int[] thmAddon$colX = new int[0];
    @Unique private int[] thmAddon$colW = new int[0];
    @Unique private boolean thmAddon$columns;

    @Shadow protected abstract void extractPingIcon(GuiGraphicsExtractor graphics, int slotWidth, int xo, int yo, PlayerInfo info);

    @Inject(method = "setVisible", at = @At("HEAD"))
    private void thmAddon$opened(boolean visible, CallbackInfo ci) {
        if (visible && !this.visible) ExtraTab.opened();
    }

    @Redirect(method = "getPlayerInfos", at = @At(value = "INVOKE", target = "Ljava/util/stream/Stream;sorted(Ljava/util/Comparator;)Ljava/util/stream/Stream;"))
    private Stream<PlayerInfo> thmAddon$filterAndSort(Stream<PlayerInfo> stream, Comparator<PlayerInfo> vanilla) {
        return stream.filter(ExtraTab::shown).sorted(ExtraTab.comparator(vanilla));
    }

    // Lays out for the scaled width so the list stays centred and wraps at the real screen edge.
    @ModifyVariable(method = "extractRenderState", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private int thmAddon$scaledWidth(int screenWidth) {
        return Math.round(screenWidth / ExtraTab.scale());
    }

    @Inject(method = "extractRenderState", at = @At("HEAD"))
    private void thmAddon$pushScale(GuiGraphicsExtractor graphics, int screenWidth, Scoreboard scoreboard, Objective objective, CallbackInfo ci) {
        float scale = ExtraTab.scale(), open = ExtraTab.openProgress();
        float center = graphics.guiWidth() / 2f;
        thmAddon$names = 0;
        thmAddon$columns = false;
        graphics.pose().pushMatrix();
        graphics.pose().translate(center, 0).scale(open, open).translate(-center, 0).scale(scale, scale);
    }

    @ModifyArg(method = "getPlayerInfos", at = @At(value = "INVOKE", target = "Ljava/util/stream/Stream;limit(J)Ljava/util/stream/Stream;"))
    private long thmAddon$autoScaleLimit(long limit) {
        return ExtraTab.autoScale() ? Long.MAX_VALUE : limit;
    }

    // Runs after vanilla and Meteor sized the columns and before anything is drawn, so it overrides both.
    @Inject(method = "extractRenderState", at = @At(value = "FIELD", target = "Lnet/minecraft/client/gui/components/PlayerTabOverlay;header:Lnet/minecraft/network/chat/Component;", opcode = Opcodes.GETFIELD, ordinal = 0))
    private void thmAddon$autoScale(GuiGraphicsExtractor graphics, int screenWidth, Scoreboard scoreboard, Objective objective, CallbackInfo ci,
                                    @Local(argsOnly = true, ordinal = 0) LocalIntRef width, @Local(name = "slots") int slots,
                                    @Local(name = "showHead") boolean showHead,
                                    @Local(name = "widthForScore") int widthForScore, @Local(name = "rows") LocalIntRef rows,
                                    @Local(name = "cols") LocalIntRef cols, @Local(name = "slotWidth") LocalIntRef slotWidth,
                                    @Local(name = "xxo") LocalIntRef xxo, @Local(name = "maxLineWidth") LocalIntRef maxLineWidth) {
        if (!ExtraTab.autoScale() || thmAddon$names < slots) return;
        float max = ExtraTab.scale.get().floatValue();
        boolean hidePing = ExtraTab.hideLatency.get();
        int extra = (showHead ? 9 : 0) + widthForScore + (hidePing ? 2 : 13)
            + (!hidePing && ExtraTab.module.accurateLatency.get() ? 30 : 0);
        int textWidth = (int) (screenWidth / max) - 50;
        int fixedHeight = 20 + thmAddon$lines(header, textWidth) + thmAddon$lines(footer, textWidth);
        ExtraTab.Fit fit = ExtraTab.fit(thmAddon$nameWidths, slots, extra, fixedHeight, screenWidth, graphics.guiHeight(), max);

        int w = (int) (screenWidth / fit.scale());
        int c = fit.cols();
        if (thmAddon$colW.length < c) {
            thmAddon$colW = new int[c];
            thmAddon$colX = new int[c];
        }
        int total = (c - 1) * 5;
        for (int col = 0; col < c; col++) total += thmAddon$colW[col] = ExtraTab.columnWidth(thmAddon$nameWidths, slots, fit.rows(), col, extra);
        int x = w / 2 - total / 2;
        for (int col = 0; col < c; col++) {
            thmAddon$colX[col] = x;
            x += thmAddon$colW[col] + 5;
        }
        thmAddon$columns = true;
        width.set(w);
        cols.set(c);
        rows.set(fit.rows());
        slotWidth.set(thmAddon$colW[0]);
        maxLineWidth.set(total);
        xxo.set(thmAddon$colX[0]);
        graphics.pose().scale(fit.scale(), fit.scale());
    }

    // Vanilla spaces columns by one shared width; auto scale gives each column its own.
    @ModifyVariable(method = "extractRenderState", at = @At("STORE"), name = "xo")
    private int thmAddon$columnX(int xo, @Local(name = "col") int col, @Local(name = "slotWidth") LocalIntRef slotWidth) {
        if (!thmAddon$columns) return xo;
        slotWidth.set(thmAddon$colW[col]);
        return thmAddon$colX[col];
    }

    @Unique
    private int thmAddon$lines(Component text, int width) {
        return text == null ? 0 : minecraft.font.split(text, width).size() * 9 + 1;
    }

    @Inject(method = "extractRenderState", at = @At("RETURN"))
    private void thmAddon$popScale(GuiGraphicsExtractor graphics, int screenWidth, Scoreboard scoreboard, Objective objective, CallbackInfo ci) {
        graphics.pose().popMatrix();
    }

    @ModifyExpressionValue(method = "extractRenderState", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientPacketListener;onlineMode()Z"))
    private boolean thmAddon$offlineHeads(boolean online) {
        return online || ExtraTab.on() && ExtraTab.offlineHeads.get() && !FastTab.hideHeads();
    }

    @Redirect(method = "extractRenderState", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/PlayerTabOverlay;extractPingIcon(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIILnet/minecraft/client/multiplayer/PlayerInfo;)V"))
    private void thmAddon$latency(PlayerTabOverlay hud, GuiGraphicsExtractor graphics, int slotWidth, int xo, int yo, PlayerInfo info) {
        if (ExtraTab.on() && ExtraTab.hideLatency.get()) return;
        if (ExtraTab.on() && ExtraTab.module.accurateLatency.get() && !ExtraTab.coloredLatency.get()) {
            Font font = Minecraft.getInstance().font;
            String text = Mth.clamp(info.getLatency(), 0, 9999) + "ms";
            graphics.text(font, text, xo + slotWidth - font.width(text), yo, -1);
            return;
        }
        extractPingIcon(graphics, slotWidth, xo, yo, info);
    }

    @Inject(method = "getPlayerInfos", at = @At("HEAD"), cancellable = true)
    private void thmAddon$cachedEntries(CallbackInfoReturnable<List<PlayerInfo>> cir) {
        List<PlayerInfo> cached = FastTab.entries();
        if (cached != null) cir.setReturnValue(cached);
    }

    @Inject(method = "getPlayerInfos", at = @At("RETURN"))
    private void thmAddon$storeEntries(CallbackInfoReturnable<List<PlayerInfo>> cir) {
        FastTab.storeEntries(cir.getReturnValue());
    }

    // Redirecting the call site rather than injecting into getPlayerName keeps this independent of the
    // order Meteor's own HEAD injection into that method is applied in - a miss still runs the full
    // Meteor + THM name pipeline, we just stop it running once per player per frame.
    @Redirect(method = "extractRenderState", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/PlayerTabOverlay;getNameForDisplay(Lnet/minecraft/client/multiplayer/PlayerInfo;)Lnet/minecraft/network/chat/Component;"))
    private Component thmAddon$cachedName(PlayerTabOverlay hud, PlayerInfo entry) {
        Component cached = FastTab.name(entry);
        Component name = cached != null ? cached : FastTab.store(entry, hud.getNameForDisplay(entry));
        if (ExtraTab.autoScale()) {
            if (thmAddon$names == thmAddon$nameWidths.length) thmAddon$nameWidths = Arrays.copyOf(thmAddon$nameWidths, Math.max(64, thmAddon$names * 2));
            thmAddon$nameWidths[thmAddon$names++] = minecraft.font.width(name);
        }
        return name;
    }

    // Every head is two textured quads with a texture nothing else in the frame uses, so the GUI renderer
    // has to break its batch per player - a thousand-entry tab list is a thousand extra draw calls, which
    // is what actually costs the framerate. Caching cannot help with that; not drawing them can.
    @Redirect(method = "extractRenderState", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/PlayerFaceExtractor;extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/resources/Identifier;IIIZZI)V"))
    private void thmAddon$skipHead(GuiGraphicsExtractor context, Identifier texture, int x, int y, int size, boolean hat, boolean upsideDown, int color) {
        if (!FastTab.hideHeads()) PlayerFaceExtractor.extractRenderState(context, texture, x, y, size, hat, upsideDown, color);
    }

    // this lookup is a linear scan of the loaded players, per tab entry, and its only use is deciding
    // whether the head is drawn upside down - dead work once the head isn't drawn at all
    @Redirect(method = "extractRenderState", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientLevel;getPlayerByUUID(Ljava/util/UUID;)Lnet/minecraft/world/entity/player/Player;"))
    private Player thmAddon$skipUpsideDownLookup(ClientLevel world, UUID uuid) {
        return FastTab.hideHeads() ? null : world.getPlayerByUUID(uuid);
    }
}
