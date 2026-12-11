/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.mixin;

import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import xyz.thm.addon.utils.FastTab;
import xyz.thm.addon.utils.StratumIndex;

import java.util.List;

@Mixin(GuiRenderState.class)
public abstract class GuiRenderStateMixin {
    @Shadow @Final private List<GuiRenderState.Node> strata;
    @Shadow private GuiRenderState.Node current;

    @Shadow public abstract void up();

    // Same result as vanilla's walk down the layer chain, found with one index lookup.
    @SuppressWarnings("unchecked")
    @Inject(method = "navigateToAboveHighestElementWithIntersectingBounds", at = @At("HEAD"), cancellable = true)
    private void thm$navigateIndexed(ScreenRectangle bounds, CallbackInfo ci) {
        if (!FastTab.on()) return;
        var stratum = (StratumIndex<GuiRenderState.Node>) ((StratumIndex.Member) strata.getLast()).thm$stratum();
        if (!stratum.indexed()) return;

        int depth = stratum.highest(bounds);
        current = stratum.layer(Math.max(depth, 0));
        if (depth >= 0) up();
        ci.cancel();
    }
}
