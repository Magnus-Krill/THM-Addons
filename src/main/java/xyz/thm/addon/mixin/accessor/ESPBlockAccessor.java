/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.mixin.accessor;

import meteordevelopment.meteorclient.systems.modules.render.blockesp.ESPBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = ESPBlock.class, remap = false)
public interface ESPBlockAccessor {
    @Accessor("state")
    BlockState thm$getState();

    @Accessor("state")
    void thm$setState(BlockState state);
}
