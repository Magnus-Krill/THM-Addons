/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
 */

package xyz.thm.addon.utils;

import meteordevelopment.meteorclient.systems.modules.render.blockesp.ESPBlock;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.Strategy;
import net.minecraft.world.level.material.FluidState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BlockSearchTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void findsEveryTargetAmongMixedBlocks() {
        var states = new PalettedContainer<>(Blocks.AIR.defaultBlockState(), Strategy.createForBlockStates(Block.BLOCK_STATE_REGISTRY));
        Block[] fill = {Blocks.NETHERRACK, Blocks.OBSIDIAN, Blocks.LAVA, Blocks.CHEST, Blocks.OBSIDIAN};
        Set<BlockPos> expected = new HashSet<>();
        for (int i = 0; i < 4096; i++) {
            int x = i & 15, z = i >> 4 & 15, y = i >> 8;
            Block block = fill[(i * 7 + y) % fill.length];
            states.set(x, y, z, block.defaultBlockState());
            if (block == Blocks.OBSIDIAN || block == Blocks.CHEST) expected.add(new BlockPos(x, y, z));
        }

        Set<BlockPos> found = new HashSet<>();
        BlockSearch.find(states, Set.of(Blocks.OBSIDIAN, Blocks.CHEST), (x, y, z, state) -> {
            assertEquals(states.get(x, y, z), state);
            found.add(new BlockPos(x, y, z));
        });
        assertEquals(expected, found);
    }

    @Test
    void neighbourMaskMatchesMeteorsFlags() {
        Map<BlockPos, BlockState> world = new HashMap<>();
        BlockState obsidian = Blocks.OBSIDIAN.defaultBlockState(), chest = Blocks.CHEST.defaultBlockState();
        for (BlockPos pos : new BlockPos[]{new BlockPos(0, 64, 1), new BlockPos(-1, 64, 0), new BlockPos(0, 65, 0), new BlockPos(1, 63, 0), new BlockPos(-1, 64, 1)}) world.put(pos, obsidian);
        world.put(new BlockPos(1, 64, 0), Blocks.NETHERRACK.defaultBlockState());
        assertEquals(ESPBlock.FO | ESPBlock.LE | ESPBlock.TO | ESPBlock.BO_RI | ESPBlock.FO_LE, mask(world, obsidian));

        // Chest shapes are inset, so side by side they don't touch.
        assertEquals(0, mask(Map.of(new BlockPos(1, 64, 0), chest), chest));
    }

    private static int mask(Map<BlockPos, BlockState> world, BlockState state) {
        return BlockSearch.neighbours(new BlockGetter() {
            @Override
            public BlockEntity getBlockEntity(BlockPos pos) {
                return null;
            }

            @Override
            public BlockState getBlockState(BlockPos pos) {
                return world.getOrDefault(pos.immutable(), Blocks.AIR.defaultBlockState());
            }

            @Override
            public FluidState getFluidState(BlockPos pos) {
                return getBlockState(pos).getFluidState();
            }

            @Override
            public int getHeight() {
                return 256;
            }

            @Override
            public int getMinY() {
                return 0;
            }
        }, 0, 64, 0, state, new BlockPos.MutableBlockPos());
    }
}
