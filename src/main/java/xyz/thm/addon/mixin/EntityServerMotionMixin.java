/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.mixin;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.PositionPath;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import xyz.thm.addon.utils.MotionExtrapolation;

/** Keeps the velocity from the server's movement steps, which interpolation smooths away. */
@Mixin(Entity.class)
public abstract class EntityServerMotionMixin implements MotionExtrapolation.Tracked {
    @Unique private @Nullable Vec3 thm$lastServerPosition;
    @Unique private @Nullable Vec3 thm$velocity;
    @Unique private int thm$velocityTick;

    @Inject(method = "moveOrInterpolateTo(Lnet/minecraft/world/entity/PositionPath;FFZ)V", at = @At("HEAD"))
    private void thm$recordMotion(@Nullable PositionPath position, float yRot, float xRot, boolean hasRotation, CallbackInfo ci) {
        if (position == null) return;
        thm$velocity = MotionExtrapolation.velocity(thm$lastServerPosition, position);
        thm$velocityTick = ((Entity) (Object) this).tickCount;
        thm$lastServerPosition = position.endPosition();
    }

    @Override
    public @Nullable Vec3 thm$serverVelocity() { return thm$velocity; }

    @Override
    public int thm$velocityTick() { return thm$velocityTick; }
}
