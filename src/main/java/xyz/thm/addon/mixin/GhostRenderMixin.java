/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */







package xyz.thm.addon.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import xyz.thm.addon.interfaces.GhostPose;
import xyz.thm.addon.utils.Emotes;
import xyz.thm.addon.utils.render.GhostRenderer;

/** Ghost players (logout spots, pop chams): frozen limb pose and a see-through skin. Also moves emoting players. */
@Mixin(LivingEntityRenderer.class)
public abstract class GhostRenderMixin<T extends LivingEntity, S extends LivingEntityRenderState> {
    @Shadow public abstract Identifier getTextureLocation(S state);

    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;F)V", at = @At("TAIL"))
    private void thm$ghostLimbs(T entity, S state, float tickProgress, CallbackInfo ci) {
        if (!(entity instanceof GhostPose ghost)) return;

        state.walkAnimationPos = ghost.thm$limbPos();
        state.walkAnimationSpeed = ghost.thm$limbAmplitude();
    }

    @Inject(method = "getRenderType", at = @At("RETURN"), cancellable = true)
    private void thm$ghostTranslucent(S state, boolean showBody, boolean translucent, boolean showOutline, CallbackInfoReturnable<RenderType> cir) {
        RenderType layer = cir.getReturnValue();
        // Cutout layers ignore vertex alpha; entityTranslucent is the no-cull counterpart, and the model's
        // mirrored left limbs lose their faces on a culling layer.
        if (!GhostRenderer.isFading() || layer == null || layer.sortOnUpload()) return;

        cir.setReturnValue(RenderTypes.entityTranslucent(getTextureLocation(state)));
    }

    // Moves layers with their own model, such as elytra, along with the body.
    @Inject(method = "setupRotations", at = @At("TAIL"))
    private void thm$emoteBody(S state, PoseStack poseStack, float bodyRot, float entityScale, CallbackInfo ci) {
        if (state instanceof AvatarRenderState avatar) Emotes.moveBody(avatar, poseStack);
    }
}
