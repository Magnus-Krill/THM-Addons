/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.mixin.meteor;

import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.hud.Hud;
import meteordevelopment.meteorclient.systems.hud.HudElement;
import meteordevelopment.meteorclient.systems.hud.XAnchor;
import meteordevelopment.meteorclient.systems.hud.YAnchor;
import meteordevelopment.meteorclient.systems.hud.elements.TextHud;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** Sets the update delay of every text element at once; each stays adjustable on its own. */
@Mixin(value = Hud.class, remap = false)
public abstract class HudMixin {
    @Shadow @Final private SettingGroup sgGeneral;
    @Shadow @Final private List<HudElement> elements;
    @Unique private Setting<Integer> thm$updateDelay;

    @Inject(method = "<init>", at = @At("TAIL"))
    private void thm$init(CallbackInfo ci) {
        thm$updateDelay = sgGeneral.add(new IntSetting.Builder()
            .name("update-delay")
            .description("Update delay in ticks for all text elements.")
            .defaultValue(4)
            .min(0)
            .sliderMax(20)
            .onChanged(delay -> {
                for (HudElement element : elements) if (element instanceof TextHud text) text.updateDelay.set(delay);
            })
            .build()
        );
    }

    @Inject(method = "add(Lmeteordevelopment/meteorclient/systems/hud/HudElement;IILmeteordevelopment/meteorclient/systems/hud/XAnchor;Lmeteordevelopment/meteorclient/systems/hud/YAnchor;)V", at = @At("HEAD"))
    private void thm$applyDelay(HudElement element, int x, int y, XAnchor xAnchor, YAnchor yAnchor, CallbackInfo ci) {
        // Presets keep their own delay until this one is changed.
        if (thm$updateDelay.wasChanged() && element instanceof TextHud text) text.updateDelay.set(thm$updateDelay.get());
    }
}
