/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */







package xyz.thm.addon.utils;

import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.player.SlotUtils;
import meteordevelopment.meteorclient.utils.player.SwingMode;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundAttackPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPunchPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import xyz.thm.addon.settings.DescribedOption;
import xyz.thm.addon.settings.PacketPlacementSettings;

import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/**
 * The straight-down phase-pearl throw, plus the "Pearl" and "Self Place" setting groups that configure
 * it. Construct one per module ({@code new PearlPhaser(settings)} in the module constructor) and call
 * {@link #throwPearl()} — each module then owns its own independent copy of every knob.
 */
public class PearlPhaser {

    private final Object selfPlaceOwner = new Object();

    public final Setting<Boolean> autoPitch;
    public final Setting<Integer> pitch;
    public final Setting<Boolean> swapAlternative;
    public final Setting<Boolean> swing;
    public final Setting<Boolean> antiAntiPhase;
    /** Null when built without extras. */
    public final Setting<Boolean> selfFill;
    private final PacketPlacementSettings packetPlacement;
    public final Setting<Boolean> selfPlace;
    public final Setting<SelfPlaceType> selfPlaceType;
    public final Setting<Boolean> optimize;
    public final Setting<Boolean> selfPlaceRotate;

    /** Everything, always visible. Unaimed owner — no auto-pitch, the slider is the only pitch there is. */
    public PearlPhaser(Settings settings) {
        this(settings, true, () -> true, false);
    }

    public PearlPhaser(Settings settings, boolean extras, BooleanSupplier visible) {
        this(settings, extras, visible, true);
    }

    /**
     * {@code extras = false} leaves out self-fill. {@code visible} hides every setting this
     * creates when it returns false — Meteor has no per-group visibility, so it's ANDed into each one.
     * {@code aimed} says whether the owner calls {@link #throwPearl(Vec3)}; only then can a pitch be
     * solved, so only then is the auto-pitch toggle shown.
     */
    public PearlPhaser(Settings settings, boolean extras, BooleanSupplier visible, boolean aimed) {
        SettingGroup sgPearl = settings.createGroup("Pearl");

        autoPitch = sgPearl.add(new BoolSetting.Builder()
            .name("auto-pitch")
            .description("Solves the pitch from where the pearl has to land. Off uses the pitch slider instead.")
            .defaultValue(true)
            .visible(() -> visible.getAsBoolean() && aimed)
            .build()
        );
        pitch = sgPearl.add(new IntSetting.Builder()
            .name("pitch")
            .description("The pitch angle to throw pearls.")
            .defaultValue(85)
            .range(70, 90)
            .visible(() -> visible.getAsBoolean() && (!aimed || !autoPitch.get()))
            .build()
        );
        swapAlternative = sgPearl.add(new BoolSetting.Builder()
            .name("swap-alternative")
            .description("Uses inventory swap for swapping to pearls.")
            .defaultValue(true)
            .visible(visible::getAsBoolean)
            .build()
        );
        swing = sgPearl.add(new BoolSetting.Builder()
            .name("swing")
            .description("Swings the hand when throwing pearls.")
            .defaultValue(true)
            .visible(visible::getAsBoolean)
            .build()
        );
        antiAntiPhase = sgPearl.add(new BoolSetting.Builder()
            .name("anti-anti-phase")
            .description("Breaks item frames, ladders, vines and scaffolding placed on you before the throw.")
            .defaultValue(true)
            .visible(visible::getAsBoolean)
            .build()
        );
        selfFill = !extras ? null : sgPearl.add(new BoolSetting.Builder()
            .name("self-fill")
            .description("Automatically fills blocks you are phasing on.")
            .defaultValue(false)
            .visible(visible::getAsBoolean)
            .build()
        );
        packetPlacement = new PacketPlacementSettings(sgPearl, visible::getAsBoolean);

        SettingGroup sgSelfPlace = settings.createGroup("Self Place");

        selfPlace = sgSelfPlace.add(new BoolSetting.Builder()
            .name("self-place")
            .description("Places fire or a cobweb at your position when phase is triggered.")
            .defaultValue(false)
            .visible(visible::getAsBoolean)
            .build()
        );
        selfPlaceType = sgSelfPlace.add(new EnumSetting.Builder<SelfPlaceType>()
            .name("type")
            .description("What to self-place: fire below you, or a cobweb at your feet.")
            .defaultValue(SelfPlaceType.Fire)
            .visible(() -> visible.getAsBoolean() && selfPlace.get())
            .build()
        );
        optimize = sgSelfPlace.add(new BoolSetting.Builder()
            .name("optimize")
            .description("Reuses the pearl throw rotation for self-place, instead of rotating twice.")
            .defaultValue(false)
            .visible(() -> visible.getAsBoolean() && selfPlace.get())
            .build()
        );
        selfPlaceRotate = sgSelfPlace.add(new BoolSetting.Builder()
            .name("rotate")
            .description("Silently rotates for the self-place action.")
            .defaultValue(true)
            .visible(() -> visible.getAsBoolean() && selfPlace.get() && !optimize.get())
            .build()
        );
    }

    /** True when a pearl is available and off cooldown. */
    public boolean canThrow() {
        return PlacementUtils.getEnderPearlSlot() != -1
            && !mc.player.getCooldowns().isOnCooldown(Items.ENDER_PEARL.getDefaultInstance());
    }

    /** Straight down into your own block, at the configured pitch. */
    public boolean throwPearl() {
        return throwPearl(null);
    }

    /**
     * {@code aim} non-null aims the throw at that exact world point instead — yaw <i>and</i> pitch are
     * solved from the real eye position, so any sub-block offset is accounted for and the {@code pitch}
     * setting doesn't apply.
     */
    public boolean throwPearl(Vec3 aim) {
        return throwPearl(aim, false);
    }

    /** Keep scaffolding intact when the owner uses a head cobweb. */
    public boolean throwPearl(Vec3 aim, boolean keepScaffolding) {
        return throwPearl(aim, keepScaffolding, autoPitch.get());
    }

    /** {@code solvePitch} ignores the pitch setting. True once the throw was sent. */
    public boolean throwPearl(Vec3 aim, boolean keepScaffolding, boolean solvePitch) {
        int pearlSlot = PlacementUtils.getEnderPearlSlot();
        if (pearlSlot == -1 || mc.player.getCooldowns().isOnCooldown(Items.ENDER_PEARL.getDefaultInstance())) {
            return false;
        }
        float yaw, throwPitch;
        if (aim != null) {
            // Solve from where the pearl actually spawns (ThrownItemEntity: player x/z, eyeY - 0.1), not
            // from the eye. Gravity is 0.03/tick against a 1.5 b/tick throw, so over the ~1 block this
            // covers the trajectory is a straight line and no ballistic solve is needed.
            float[] rotations = RotationUtils.getRotationsTo(mc.player.getEyePosition().subtract(0.0, 0.1, 0.0), aim);
            yaw = rotations[0];
            // Yaw stays solved either way — a fixed yaw would just miss the block sideways.
            throwPitch = solvePitch ? rotations[1] : pitch.get();
        } else {
            Vec3 pearlTargetVec = new Vec3(Math.floor(mc.player.getX()) + 0.5, 0.0, Math.floor(mc.player.getZ()) + 0.5);
            yaw = RotationUtils.getRotationsTo(mc.player.getEyePosition(), pearlTargetVec)[0] + 180.0f;
            throwPitch = pitch.get();
        }

        if (antiAntiPhase.get()) {
            breakFrames();
            breakClimbables(keepScaffolding);
        }
        if (selfFill != null && selfFill.get()) {
            handleSelfFill(yaw);
        }
        // Non-optimized: self-place has its own rotation and runs before the pearl swap.
        if (selfPlace.get() && !optimize.get()) {
            performSelfPlace(false);
        }

        if (pearlSlot >= 9 && !swapAlternative.get()) return false;
        RotationUtils rotationManager = RotationUtils.getInstance();
        return InventoryManager.withItem(this, pearlSlot, true, SwapManager.PEARL, () -> {
            rotationManager.setRotationSilent(yaw, throwPitch);
            try {
                if (selfPlace.get() && optimize.get()) performSelfPlace(true);
                ((xyz.thm.addon.mixin.accessor.ClientPlayerInteractionManagerTHMAccessor) mc.gameMode)
                    .thm$sendSequencedPacket(mc.level, sequence -> new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, sequence, yaw, throwPitch));
                if (swing.get()) SwingMode.Client.interactSwing(InteractionHand.MAIN_HAND);
            } finally { rotationManager.setRotationSilentSync(); }
        });
    }

    public PacketPlacementSettings.Mode placementMode() {
        return packetPlacement.mode();
    }

    private void breakFrames() {
        for (HangingEntity entity : mc.level.getEntitiesOfClass(HangingEntity.class, mc.player.getBoundingBox().inflate(0.3))) {
            // The first hit only knocks the item out of a filled frame.
            int hits = entity instanceof ItemFrame frame && !frame.getItem().isEmpty() ? 2 : 1;
            for (int i = 0; i < hits; i++) {
                mc.getConnection().send(new ServerboundAttackPacket(entity.getId()));
                mc.getConnection().send(ServerboundPunchPacket.INSTANCE);
            }
        }
    }

    /** START+STOP breaks these in one tick: scaffolding with anything, vines and ladders with a good axe. */
    private void breakClimbables(boolean keepScaffolding) {
        BlockPos feet = mc.player.blockPosition();
        for (BlockPos pos : new BlockPos[]{feet, feet.above()}) {
            BlockState state = mc.level.getBlockState(pos);
            if (!state.is(BlockTags.CLIMBABLE) || keepScaffolding && state.is(Blocks.SCAFFOLDING)) continue;
            int tool = state.getDestroySpeed(mc.level, pos) == 0 ? -1 : fastestTool(state);
            if (tool < 0 || !InventoryManager.withItem(this, tool, true, SwapManager.PEARL, () -> sendBreak(pos))) sendBreak(pos);
        }
    }

    private void sendBreak(BlockPos pos) {
        mc.getConnection().send(new ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, pos, Direction.UP));
        mc.getConnection().send(new ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK, pos, Direction.UP));
        mc.getConnection().send(ServerboundPunchPacket.INSTANCE);
    }

    /** Slot of a tool faster than the held item, or -1. */
    private int fastestTool(BlockState state) {
        int best = -1;
        float bestSpeed = mc.player.getMainHandItem().getDestroySpeed(state);
        for (int slot = 0; slot < (swapAlternative.get() ? 36 : 9); slot++) {
            float speed = mc.player.getInventory().getItem(slot).getDestroySpeed(state);
            if (speed <= bestSpeed) continue;
            best = slot;
            bestSpeed = speed;
        }
        return best;
    }

    private void handleSelfFill(float yaw) {
        float yaw1 = yaw % 360.0f;
        if (yaw1 < 0.0f) {
            yaw1 += 360.0f;
        }
        BlockPos blockPos = mc.player.blockPosition();
        if (yaw1 >= 22.5 && yaw1 < 67.5) {
            blockPos = blockPos.south().west();
        } else if (yaw1 >= 67.5 && yaw1 < 112.5) {
            blockPos = blockPos.west();
        } else if (yaw1 >= 112.5 && yaw1 < 157.5) {
            blockPos = blockPos.north().west();
        } else if (yaw1 >= 157.5 && yaw1 < 202.5) {
            blockPos = blockPos.north();
        } else if (yaw1 >= 202.5 && yaw1 < 247.5) {
            blockPos = blockPos.north().east();
        } else if (yaw1 >= 247.5 && yaw1 < 292.5) {
            blockPos = blockPos.east();
        } else if (yaw1 >= 292.5 && yaw1 < 337.5) {
            blockPos = blockPos.south().east();
        } else {
            blockPos = blockPos.south();
        }
        FindItemResult resistantBlock = PlacementUtils.findResistantBlock();
        if (resistantBlock.found() && blockPos != null && !mc.level.getBlockState(blockPos.below()).canBeReplaced()) {
            PlacementUtils.placeBlock(blockPos, resistantBlock, true, true, true, placementMode());
        }
    }

    private int findSelfPlaceItem() {
        Predicate<ItemStack> matches = selfPlaceType.get() == SelfPlaceType.Fire
            ? stack -> stack.is(Items.FLINT_AND_STEEL) || stack.is(Items.FIRE_CHARGE)
            : stack -> stack.is(Items.COBWEB);
        FindItemResult held = InvUtils.findInHotbar(matches);
        return held.found() ? held.slot() : InvUtils.find(matches, 9, 35).slot();
    }

    private void performSelfPlace(boolean optimized) {
        if (PlacementUtils.remainingPlacementPackets(placementMode()) == 0) return;
        int itemSlot = findSelfPlaceItem();
        if (itemSlot == -1) return;

        boolean offhand = itemSlot == SlotUtils.OFFHAND;
        if (!offhand && itemSlot >= 9 && !swapAlternative.get()) return;
        InteractionHand hand = offhand ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        RotationUtils rotationManager = RotationUtils.getInstance();
        Runnable place = () -> {
            try {
                if (selfPlaceType.get() == SelfPlaceType.Fire) {
                    BlockPos belowPos = mc.player.blockPosition().below();
                    Vec3 hitVec = Vec3.atCenterOf(belowPos).add(0, 0.5, 0);
                    if (!optimized && selfPlaceRotate.get()) {
                        rotationManager.setRotationSilent(mc.player.getYRot(), 90.0f);
                    }
                    PlacementUtils.sendPlacement(belowPos.above(), new BlockHitResult(hitVec, Direction.UP, belowPos, false),
                        hand, placementMode());
                } else {
                    BlockPos feetPos = mc.player.blockPosition();
                    Direction side = PlacementUtils.getPlaceSide(feetPos);
                    if (side == null) side = Direction.DOWN;
                    BlockPos neighbor = feetPos.relative(side);
                    Direction opposite = side.getOpposite();
                    Vec3 hitVec = Vec3.atCenterOf(neighbor).add(Vec3.atLowerCornerOf(opposite.getUnitVec3i()).scale(0.5));
                    if (!optimized && selfPlaceRotate.get()) {
                        float[] rot = RotationUtils.getRotationsTo(mc.player.getEyePosition(), hitVec);
                        rotationManager.setRotationSilent(rot[0], rot[1]);
                    }
                    PlacementUtils.sendPlacement(feetPos, new BlockHitResult(hitVec, opposite, neighbor, false),
                        hand, placementMode());
                }
            } finally {
                if (!optimized && selfPlaceRotate.get()) rotationManager.setRotationSilentSync();
            }
        };
        if (offhand) place.run();
        else InventoryManager.withItem(selfPlaceOwner, itemSlot, false, SwapManager.PEARL + 1, place);
    }

    public enum SelfPlaceType implements DescribedOption {
        Fire, Web;

        @Override
        public String description() {
            return switch (this) {
                case Fire -> "Place fire below you when phasing.";
                case Web -> "Place a cobweb at your feet when phasing.";
            };
        }
    }
}
