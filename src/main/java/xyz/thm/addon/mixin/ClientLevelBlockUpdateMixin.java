/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */







package xyz.thm.addon.mixin;

import meteordevelopment.meteorclient.systems.modules.Modules;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import xyz.thm.addon.modules.AntiMine;
import xyz.thm.addon.modules.BetterEchestFarmer;
import xyz.thm.addon.modules.HighwayBuilderTHM;
import xyz.thm.addon.modules.HubCleaner;
import xyz.thm.addon.modules.Speedmine;
import xyz.thm.addon.modules.Surround;

@Mixin(ClientLevel.class)
public class ClientLevelBlockUpdateMixin {
    @Inject(method = "setServerVerifiedBlockState", at = @At("HEAD"))
    private void thm$beforeServerBlockUpdate(BlockPos pos, BlockState state, int flags, CallbackInfo ci) {
        // First: it reads the cell before Surround can rewrite it.
        HubCleaner hubCleaner = HubCleaner.INSTANCE;
        if (hubCleaner != null) hubCleaner.onServerBlockUpdate((ClientLevel) (Object) this, pos, state);
        Surround surround = Surround.INSTANCE;
        if (surround != null) surround.onServerBlockUpdate((ClientLevel) (Object) this, pos, state);
        Speedmine speedmine = Speedmine.INSTANCE;
        if (speedmine != null) speedmine.onServerBlockUpdate((ClientLevel) (Object) this, pos, state);
    }

    @Inject(method = "setServerVerifiedBlockState", at = @At("TAIL"))
    private void thm$afterServerBlockUpdate(BlockPos pos, BlockState state, int flags, CallbackInfo ci) {
        Modules modules = Modules.get();
        if (modules == null) return;
        HighwayBuilderTHM builder = modules.get(HighwayBuilderTHM.class);
        if (builder != null) builder.onServerBlockUpdate((ClientLevel) (Object) this, pos, state);
        AntiMine antiMine = modules.get(AntiMine.class);
        if (antiMine != null) antiMine.onServerBlockUpdate(pos);
        BetterEchestFarmer farmer = modules.get(BetterEchestFarmer.class);
        if (farmer != null) farmer.onServerBlockUpdate(pos, state);
    }
}
