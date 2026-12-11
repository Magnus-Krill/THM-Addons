/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.mixin;

import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import net.minecraft.client.renderer.state.gui.GuiItemRenderState;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.client.renderer.state.gui.GuiTextRenderState;
import net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import xyz.thm.addon.utils.StratumIndex;

// Feeds every element the layering search can see (not glyphs) into its stratum's index.
@Mixin(GuiRenderState.Node.class)
public abstract class GuiRenderStateNodeMixin implements StratumIndex.Member {
    @Unique private StratumIndex<GuiRenderState.Node> thm$stratum;
    @Unique private int thm$depth;

    @Override
    public StratumIndex<?> thm$stratum() {
        return thm$stratum;
    }

    @SuppressWarnings("unchecked")
    @Inject(method = "<init>", at = @At("TAIL"))
    private void thm$joinStratum(GuiRenderState.@Nullable Node parent, CallbackInfo ci) {
        thm$stratum = parent == null ? new StratumIndex<>() : (StratumIndex<GuiRenderState.Node>) ((StratumIndex.Member) parent).thm$stratum();
        thm$depth = thm$stratum.addLayer((GuiRenderState.Node) (Object) this);
    }

    @Inject(method = "addItem", at = @At("TAIL"))
    private void thm$indexItem(GuiItemRenderState state, CallbackInfo ci) {
        thm$stratum.add(state.bounds(), thm$depth);
    }

    @Inject(method = "addText", at = @At("TAIL"))
    private void thm$indexText(GuiTextRenderState state, CallbackInfo ci) {
        thm$stratum.add(state.bounds(), thm$depth);
    }

    @Inject(method = "addPicturesInPictureState", at = @At("TAIL"))
    private void thm$indexPicture(PictureInPictureRenderState state, CallbackInfo ci) {
        thm$stratum.add(state.bounds(), thm$depth);
    }

    @Inject(method = "addGuiElement", at = @At("TAIL"))
    private void thm$indexElement(GuiElementRenderState state, CallbackInfo ci) {
        thm$stratum.add(state.bounds(), thm$depth);
    }
}
