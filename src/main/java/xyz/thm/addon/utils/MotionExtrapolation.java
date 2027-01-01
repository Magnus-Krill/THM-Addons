/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.utils;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PositionPath;
import net.minecraft.world.entity.PositionStep;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.List;

/** Predicts where an entity's hitbox will be by continuing its last observed motion. Adapted from Open Zio (MIT). */
public final class MotionExtrapolation {
    // Faster than this per tick is a teleport or a lag spike, not movement worth continuing.
    private static final double MAX_SPEED = 1.0;

    // Players update every two ticks while moving, so a longer gap means they stopped.
    private static final int STOPPED_AFTER = 4;

    private MotionExtrapolation() {}

    /** Movement the server reported for an entity, held by the entity itself. */
    public interface Tracked {
        /** Blocks per tick, or null when the server sends no movement steps. */
        @Nullable Vec3 thm$serverVelocity();
        int thm$velocityTick();
    }

    /** Velocity over the last reported step; {@code previous} is where the entity was before {@code path}. */
    public static @Nullable Vec3 velocity(@Nullable Vec3 previous, PositionPath path) {
        if (!(path instanceof PositionPath.Stepped stepped)) return null;
        List<PositionStep> steps = stepped.steps();
        PositionStep last = steps.getLast();
        Vec3 from = steps.size() > 1 ? steps.get(steps.size() - 2).position() : previous;
        return from == null || last.tickOffset() <= 0 ? null : last.position().subtract(from).scale(1.0 / last.tickOffset());
    }

    /** Hitbox after {@code ticks} ticks, keeping horizontal input and applying gravity and block collisions. */
    public static AABB predict(Entity entity, int ticks) {
        AABB box = entity.getBoundingBox();
        double x = entity.getX() - entity.xo, y = entity.getY() - entity.yo, z = entity.getZ() - entity.zo;
        Vec3 velocity = ((Tracked) entity).thm$serverVelocity();
        if (velocity != null) {
            // The rendered position trails the server by the interpolation time.
            box = box.move(entity.getPositionCodec().getBase().subtract(entity.position()));
            int age = entity.tickCount - ((Tracked) entity).thm$velocityTick();
            if (age > STOPPED_AFTER) return box;
            ticks += age;
            x = velocity.x;
            y = velocity.y;
            z = velocity.z;
        }
        if (x * x + z * z > MAX_SPEED * MAX_SPEED || x * x + y * y + z * z < 1e-6) return box;
        boolean gliding = entity instanceof LivingEntity living && living.isFallFlying();
        for (int tick = 0; tick < ticks; tick++) {
            Vec3 moved = Entity.collideBoundingBox(entity, new Vec3(x, y, z), box, entity.level(), List.of());
            box = box.move(moved);
            if (gliding) continue;
            // Landing or a ceiling cancels vertical motion, like vanilla's collision response.
            y = moved.y != y ? 0 : (y - 0.08) * 0.98;
        }
        return box;
    }

    /** Hitbox at the last server position; the rendered one trails it by the interpolation time. */
    public static AABB serverBox(Entity entity) {
        // Client-made entities and passengers have no server position of their own.
        if (entity.isPassenger() || ((Tracked) entity).thm$serverVelocity() == null) return entity.getBoundingBox();
        return entity.getBoundingBox().move(entity.getPositionCodec().getBase().subtract(entity.position()));
    }

    public static Vec3 feet(AABB box) {
        return new Vec3((box.minX + box.maxX) / 2, box.minY, (box.minZ + box.maxZ) / 2);
    }
}
