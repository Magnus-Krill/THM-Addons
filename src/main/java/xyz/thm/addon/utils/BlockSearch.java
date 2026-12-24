/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
 */

package xyz.thm.addon.utils;

import meteordevelopment.meteorclient.systems.modules.render.blockesp.ESPBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.Set;

/** Section search and neighbour masks for BlockESP. */
public final class BlockSearch {
    private BlockSearch() {}

    public interface Hit {
        void accept(int x, int y, int z, BlockState state);
    }

    /** Reports section-local positions of the targets. Skips sections whose palette holds none of them. */
    public static void find(PalettedContainer<BlockState> states, Set<Block> targets, Hit hit) {
        if (!states.maybeHas(state -> targets.contains(state.getBlock()))) return;
        BlockState lastHit = null, lastMiss = null;
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    BlockState state = states.get(x, y, z);
                    if (state == lastMiss) continue;
                    if (state != lastHit) {
                        if (!targets.contains(state.getBlock())) {
                            lastMiss = state;
                            continue;
                        }
                        lastHit = state;
                    }
                    hit.accept(x, y, z, state);
                }
            }
        }
    }

    /** Same mask as {@code ESPBlock#update}, without its shared cursor, so it can run outside the render lock. */
    public static int neighbours(BlockGetter level, int x, int y, int z, BlockState state, BlockPos.MutableBlockPos cursor) {
        int mask = 0;
        if (touches(level, x, y, z, state, Direction.SOUTH, cursor)) mask |= ESPBlock.FO;
        if (touches(level, x, y, z, state, Direction.NORTH, cursor)) mask |= ESPBlock.BA;
        if (touches(level, x, y, z, state, Direction.WEST, cursor)) mask |= ESPBlock.LE;
        if (touches(level, x, y, z, state, Direction.EAST, cursor)) mask |= ESPBlock.RI;
        if (touches(level, x, y, z, state, Direction.UP, cursor)) mask |= ESPBlock.TO;
        if (touches(level, x, y, z, state, Direction.DOWN, cursor)) mask |= ESPBlock.BO;

        Block block = state.getBlock();
        if (level.getBlockState(cursor.set(x + 1, y, z + 1)).getBlock() == block) mask |= ESPBlock.FO_RI;
        if (level.getBlockState(cursor.set(x + 1, y, z - 1)).getBlock() == block) mask |= ESPBlock.BA_RI;
        if (level.getBlockState(cursor.set(x - 1, y, z - 1)).getBlock() == block) mask |= ESPBlock.BA_LE;
        if (level.getBlockState(cursor.set(x - 1, y, z + 1)).getBlock() == block) mask |= ESPBlock.FO_LE;
        if (level.getBlockState(cursor.set(x, y + 1, z + 1)).getBlock() == block) mask |= ESPBlock.TO_FO;
        if (level.getBlockState(cursor.set(x, y + 1, z - 1)).getBlock() == block) mask |= ESPBlock.TO_BA;
        if (level.getBlockState(cursor.set(x + 1, y + 1, z)).getBlock() == block) mask |= ESPBlock.TO_RI;
        if (level.getBlockState(cursor.set(x - 1, y + 1, z)).getBlock() == block) mask |= ESPBlock.TO_LE;
        if (level.getBlockState(cursor.set(x, y - 1, z + 1)).getBlock() == block) mask |= ESPBlock.BO_FO;
        if (level.getBlockState(cursor.set(x, y - 1, z - 1)).getBlock() == block) mask |= ESPBlock.BO_BA;
        if (level.getBlockState(cursor.set(x + 1, y - 1, z)).getBlock() == block) mask |= ESPBlock.BO_RI;
        if (level.getBlockState(cursor.set(x - 1, y - 1, z)).getBlock() == block) mask |= ESPBlock.BO_LE;
        return mask;
    }

    private static boolean touches(BlockGetter level, int x, int y, int z, BlockState state, Direction side, BlockPos.MutableBlockPos cursor) {
        cursor.set(x + side.getStepX(), y + side.getStepY(), z + side.getStepZ());
        BlockState other = level.getBlockState(cursor);
        if (other.getBlock() != state.getBlock()) return false;

        VoxelShape shape = state.getShape(level, cursor), otherShape = other.getShape(level, cursor);
        if (shape.isEmpty()) shape = Shapes.block();
        if (otherShape.isEmpty()) otherShape = Shapes.block();
        Direction.Axis axis = side.getAxis();
        return side.getAxisDirection() == Direction.AxisDirection.POSITIVE
            ? shape.max(axis) == 1 && otherShape.min(axis) == 0
            : shape.min(axis) == 0 && otherShape.max(axis) == 1;
    }
}
