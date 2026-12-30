/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */







package xyz.thm.addon.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import meteordevelopment.meteorclient.systems.modules.Modules;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.Slice;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import xyz.thm.addon.modules.HighwayBuilderTHM;
import xyz.thm.addon.utils.BoatPlacement;
import xyz.thm.addon.utils.StatsScreenshotChatGuard;

@Mixin(Minecraft.class)
public abstract class MinecraftClientMixin {
    @Inject(method = "startUseItem", at = @At("HEAD"))
    private void thm$restoreManualItem(CallbackInfo ci) {
        xyz.thm.addon.utils.SwapManager.get().onUserAction();
    }

    @Inject(method = "startAttack", at = @At("HEAD"))
    private void thm$restoreManualWeapon(org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> ci) {
        Minecraft client = (Minecraft) (Object) this;
        var miner = Modules.get().get(xyz.thm.addon.modules.Speedmine.class);
        if (client.hitResult != null && client.hitResult.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK
            && miner != null && miner.isActive()) return;
        xyz.thm.addon.utils.SwapManager.get().onUserAction();
    }

    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "runTick", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/DeltaTracker$Timer;advanceGameTime(J)I"))
    private int thm$paceCatchUp(int wanted) {
        Modules modules = Modules.get();
        HighwayBuilderTHM builder = modules == null ? null : modules.get(HighwayBuilderTHM.class);
        return builder == null ? wanted
            : builder.limitCatchUpTicks(wanted, (DeltaTracker.Timer) ((Minecraft) (Object) this).getDeltaTracker());
    }


    @Inject(method = "renderFrame", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/GameRenderer;render()V", shift = At.Shift.AFTER))
    private void thm$captureRenderedStatistics(CallbackInfo ci) {
        StatsScreenshotChatGuard.afterGuiRender();
    }

    // Vanilla's doItemUse returns early while ClientPlayerEntity#isRiding() - true only while
    // steering a boat with a movement key held - so item use in a moving boat is a client-side
    // stop only; the server accepts the packets fine.
    @Redirect(
        method = "startUseItem",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;isHandsBusy()Z")
    )
    private boolean thm$allowItemUseWhileRiding(LocalPlayer player) {
        return false;
    }

    /** Sneaking with a block treats a boat like a solid block. */
    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(
        method = "startUseItem",
        at = @At(value = "FIELD", target = "Lnet/minecraft/client/Minecraft;hitResult:Lnet/minecraft/world/phys/HitResult;"),
        slice = @Slice(from = @At(value = "INVOKE", target = "Lnet/minecraft/world/InteractionHand;values()[Lnet/minecraft/world/InteractionHand;"))
    )
    private HitResult thm$placeAgainstBoat(HitResult original, @Local ItemStack stack) {
        LocalPlayer player = ((Minecraft) (Object) this).player;
        if (!player.isSecondaryUseActive() || !(stack.getItem() instanceof BlockItem)
            || !(original instanceof EntityHitResult entityHit) || !(entityHit.getEntity() instanceof AbstractBoat boat)) return original;
        BlockHitResult hit = BoatPlacement.hit(boat.getBoundingBox(), player.getEyePosition(), entityHit.getLocation());
        // Clicking an occupied cell would place one block further out.
        return hit != null && player.level().getBlockState(hit.getBlockPos()).canBeReplaced() ? hit : original;
    }

    @Redirect(
        method = "handleKeybinds",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/MultiPlayerGameMode;releaseUsingItem(Lnet/minecraft/world/entity/player/Player;)V"
        )
    )
    private void thm$preserveHighwayBuilderBowDraw(MultiPlayerGameMode interactionManager, Player player) {
        HighwayBuilderTHM builder = Modules.get().get(HighwayBuilderTHM.class);
        if (builder != null && builder.isActive() && builder.drawingBow) return;
        // Meteor handles input while a disconnect redraws the screen, after gameMode is cleared.
        if (interactionManager != null) interactionManager.releaseUsingItem(player);
    }
}
