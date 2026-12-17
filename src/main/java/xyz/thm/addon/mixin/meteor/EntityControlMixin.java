/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.mixin.meteor;

import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.systems.modules.movement.EntityControl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import static meteordevelopment.meteorclient.MeteorClient.mc;

@Mixin(value = EntityControl.class, remap = false)
public class EntityControlMixin {
    // Other addons can send a vehicle move packet after the player dismounts.
    @Inject(method = "onSendPacket", at = @At("HEAD"), cancellable = true)
    private void thm$requireVehicle(PacketEvent.Send event, CallbackInfo ci) {
        if (mc.player == null || mc.player.getVehicle() == null) ci.cancel();
    }
}
