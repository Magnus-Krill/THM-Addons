/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.mixin;

import net.minecraft.network.protocol.Packet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Halo drops every dig past 100 per second. Packets sent by THM code neither count nor get dropped. */
@Pseudo
@Mixin(targets = "dev.halo.client.modules.client.PacketRateLimiter", remap = false)
public abstract class HaloPacketLimiterMixin {
    @Unique private static final StackWalker thm$STACK = StackWalker.getInstance();

    @Inject(method = "shouldCancelPacket", at = @At("HEAD"), cancellable = true, require = 0)
    private void thm$passOwnPackets(Packet<?> packet, CallbackInfoReturnable<Boolean> cir) {
        if (thm$STACK.walk(frames -> frames.anyMatch(frame -> frame.getClassName().startsWith("xyz.thm.addon.")))) cir.setReturnValue(false);
    }
}
