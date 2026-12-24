/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.mixin.meteor;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import it.unimi.dsi.fastutil.HashCommon;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.BlockUpdateEvent;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.systems.modules.render.blockesp.BlockESP;
import meteordevelopment.meteorclient.systems.modules.render.blockesp.ESPBlock;
import meteordevelopment.meteorclient.systems.modules.render.blockesp.ESPBlockData;
import meteordevelopment.meteorclient.systems.modules.render.blockesp.ESPChunk;
import meteordevelopment.meteorclient.systems.modules.render.blockesp.ESPGroup;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import xyz.thm.addon.mixin.accessor.ESPBlockAccessor;
import xyz.thm.addon.utils.BlockSearch;
import xyz.thm.addon.utils.RenderUtilsTHM;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/** Cached per-chunk meshes and a faster chunk search for Meteor's BlockESP. */
@Mixin(value = BlockESP.class, remap = false)
public abstract class BlockESPMixin {
    @Shadow @Final private Setting<List<Block>> blocks;
    @Shadow @Final private Setting<ESPBlockData> defaultBlockConfig;
    @Shadow @Final private Setting<Map<Block, ESPBlockData>> blockConfigs;
    @Shadow @Final private Setting<Boolean> tracers;
    @Shadow @Final private Long2ObjectMap<ESPChunk> chunks;
    @Shadow @Final private Set<ESPGroup> groups;
    @Shadow @Final private ExecutorService workerThread;

    @Shadow
    public abstract ESPBlock getBlock(int x, int y, int z);

    @Unique private static final Direction[] thm$SIDES = {Direction.SOUTH, Direction.NORTH, Direction.WEST, Direction.EAST, Direction.UP, Direction.DOWN};

    @Unique private final Long2ObjectMap<RenderUtilsTHM.CachedMesh> thm$meshes = new Long2ObjectOpenHashMap<>();
    /** Changes with a chunk's contents, so rendering needn't hash every block per frame. Guarded by {@code chunks}. */
    @Unique private final Long2LongOpenHashMap thm$versions = new Long2LongOpenHashMap();
    @Unique private long thm$version;
    /** Searches queued before the last clear are dropped. */
    @Unique private volatile int thm$generation;

    @Inject(method = {"onActivate", "onDeactivate"}, at = @At("HEAD"))
    private void thm$dropQueuedSearches(CallbackInfo ci) {
        synchronized (chunks) {
            thm$generation++;
            thm$versions.clear();
        }
    }

    @ModifyExpressionValue(method = "onActivate", at = @At(value = "INVOKE", target = "Lmeteordevelopment/meteorclient/utils/Utils;chunks()Ljava/lang/Iterable;"))
    private Iterable<ChunkAccess> thm$nearestFirst(Iterable<ChunkAccess> loaded) {
        List<ChunkAccess> sorted = new ArrayList<>();
        loaded.forEach(sorted::add);
        ChunkPos center = mc.player.chunkPosition();
        sorted.sort(Comparator.comparingInt(chunk -> chunk.getPos().distanceSquared(center)));
        return sorted;
    }

    @Inject(method = "searchChunk", at = @At("HEAD"), cancellable = true)
    private void thm$searchChunk(ChunkAccess chunk, CallbackInfo ci) {
        ci.cancel();
        Set<Block> targets = new ReferenceOpenHashSet<>(blocks.get());
        Level level = mc.level;
        int generation = thm$generation;
        workerThread.submit(() -> {
            if (generation == thm$generation) thm$load(chunk, targets, level, generation);
        });
    }

    // Everything but the final swap runs unlocked: only the worker changes chunk contents and groups.
    @Unique
    private void thm$load(ChunkAccess chunk, Set<Block> targets, Level level, int generation) {
        ChunkPos pos = chunk.getPos();
        ESPChunk next = thm$search(chunk, targets);
        ESPChunk old;
        ESPChunk[] around = new ESPChunk[4];
        synchronized (chunks) {
            old = chunks.get(pos.pack());
            for (int i = 0; i < 4; i++) around[i] = chunks.get(ChunkPos.pack(pos.x() + thm$SIDES[i].getStepX(), pos.z() + thm$SIDES[i].getStepZ()));
        }
        if (next.size() == 0 && old == null) return;

        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        if (next.size() > 0) {
            for (ESPBlock block : next.blocks.values()) thm$link(block, level, cursor);
        }
        boolean[] changed = new boolean[4];
        for (int i = 0; i < 4; i++) {
            if (around[i] == null || around[i].size() == 0) continue;
            for (ESPBlock block : around[i].blocks.values()) {
                if (thm$leaves(block, thm$SIDES[i].getOpposite())) changed[i] |= thm$link(block, level, cursor);
            }
        }
        List<ESPGroup> fresh = thm$group(next);
        if (old != null) thm$unlink(old);

        synchronized (chunks) {
            if (generation != thm$generation) return;
            if (next.size() == 0) {
                chunks.remove(pos.pack());
                thm$versions.remove(pos.pack());
            } else {
                chunks.put(pos.pack(), next);
                groups.addAll(fresh);
                thm$joinAcrossBorders(next);
                thm$touch(pos.x(), pos.z());
            }
            for (int i = 0; i < 4; i++) {
                if (changed[i]) thm$touch(pos.x() + thm$SIDES[i].getStepX(), pos.z() + thm$SIDES[i].getStepZ());
            }
        }
    }

    @Unique
    private static ESPChunk thm$search(ChunkAccess chunk, Set<Block> targets) {
        ChunkPos pos = chunk.getPos();
        ESPChunk schunk = new ESPChunk(pos.x(), pos.z());
        if (targets.isEmpty() || schunk.shouldBeDeleted()) return schunk;

        Long2ObjectMap<ESPBlock> found = new Long2ObjectOpenHashMap<>();
        LevelChunkSection[] sections = chunk.getSections();
        for (int i = 0; i < sections.length; i++) {
            if (sections[i].hasOnlyAir()) continue;
            int minY = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(i));
            BlockSearch.find(sections[i].getStates(), targets, (x, y, z, state) -> {
                ESPBlock block = new ESPBlock(pos.getMinBlockX() + x, minY + y, pos.getMinBlockZ() + z);
                ((ESPBlockAccessor) block).thm$setState(state);
                found.put(ESPBlock.getKey(block.x, block.y, block.z), block);
            });
        }
        if (!found.isEmpty()) schunk.blocks = found;
        return schunk;
    }

    @Unique
    private static boolean thm$link(ESPBlock block, Level level, BlockPos.MutableBlockPos cursor) {
        int before = block.neighbours;
        block.neighbours = BlockSearch.neighbours(level, block.x, block.y, block.z, ((ESPBlockAccessor) block).thm$getState(), cursor);
        return block.neighbours != before;
    }

    @Unique
    private static boolean thm$leaves(ESPBlock block, Direction side) {
        return (block.x + side.getStepX()) >> 4 != block.x >> 4 || (block.z + side.getStepZ()) >> 4 != block.z >> 4;
    }

    /** Flood fills the groups of a new chunk. Growing them block by block merges them over and over. */
    @Unique
    private static List<ESPGroup> thm$group(ESPChunk chunk) {
        List<ESPGroup> fresh = new ArrayList<>();
        if (chunk.size() == 0) return fresh;
        ArrayDeque<ESPBlock> queue = new ArrayDeque<>();
        for (ESPBlock start : chunk.blocks.values()) {
            if (start.group != null) continue;
            ESPGroup group = new ESPGroup(((ESPBlockAccessor) start).thm$getState().getBlock());
            fresh.add(group);
            group.add(start, false, false);
            queue.add(start);
            while (!queue.isEmpty()) {
                ESPBlock block = queue.poll();
                for (int i = 0; i < 6; i++) {
                    Direction side = thm$SIDES[i];
                    if ((block.neighbours & ESPBlock.SIDES[i]) == 0 || thm$leaves(block, side)) continue;
                    ESPBlock other = chunk.get(block.x + side.getStepX(), block.y + side.getStepY(), block.z + side.getStepZ());
                    if (other == null || other.group != null) continue;
                    group.add(other, false, false);
                    queue.add(other);
                }
            }
        }
        return fresh;
    }

    @Unique
    private void thm$joinAcrossBorders(ESPChunk chunk) {
        for (ESPBlock block : chunk.blocks.values()) {
            for (int i = 0; i < 4; i++) {
                Direction side = thm$SIDES[i];
                if ((block.neighbours & ESPBlock.SIDES[i]) == 0 || !thm$leaves(block, side)) continue;
                ESPBlock other = getBlock(block.x + side.getStepX(), block.y, block.z + side.getStepZ());
                if (other == null || other.group == null || other.group == block.group) continue;
                // merge() moves the argument's blocks, so pass the smaller group.
                if (other.group.blocks.size() > block.group.blocks.size()) other.group.merge(block.group);
                else block.group.merge(other.group);
            }
        }
    }

    /** Takes a chunk out of its groups in one pass per group; {@code ESPGroup#remove} searches the group for every block. */
    @Unique
    private void thm$unlink(ESPChunk chunk) {
        if (chunk.size() == 0) return;
        Set<ESPGroup> affected = new ReferenceOpenHashSet<>();
        for (ESPBlock block : chunk.blocks.values()) {
            block.loaded = false;
            if (block.group != null) affected.add(block.group);
            block.group = null;
        }
        for (ESPGroup group : affected) {
            ESPGroup rest = null;
            for (ESPBlock block : group.blocks) {
                if (!block.loaded) continue;
                if (rest == null) rest = new ESPGroup(((ESPBlockAccessor) block).thm$getState().getBlock());
                rest.add(block, false, false);
            }
            synchronized (chunks) {
                if (groups.remove(group) && rest != null) groups.add(rest);
            }
        }
    }

    @Unique
    private void thm$touch(int chunkX, int chunkZ) {
        long key = ChunkPos.pack(chunkX, chunkZ);
        if (chunks.containsKey(key)) thm$versions.put(key, ++thm$version);
    }

    // Queued behind Meteor's own task, which relinks the blocks around the change.
    @Inject(method = "onBlockUpdate", at = @At(value = "INVOKE", target = "Ljava/util/concurrent/ExecutorService;submit(Ljava/lang/Runnable;)Ljava/util/concurrent/Future;", shift = At.Shift.AFTER))
    private void thm$onBlockUpdate(BlockUpdateEvent event, CallbackInfo ci) {
        int x = event.pos.getX(), z = event.pos.getZ();
        workerThread.submit(() -> {
            synchronized (chunks) {
                for (int cx = (x - 1) >> 4; cx <= (x + 1) >> 4; cx++) {
                    for (int cz = (z - 1) >> 4; cz <= (z + 1) >> 4; cz++) thm$touch(cx, cz);
                }
            }
        });
    }

    @Inject(method = "onRender", at = @At("HEAD"), cancellable = true)
    private void thm$onRender(Render3DEvent event, CallbackInfo ci) {
        ci.cancel();
        long configKey = thm$configKey();
        synchronized (chunks) {
            for (var it = chunks.long2ObjectEntrySet().iterator(); it.hasNext(); ) {
                Long2ObjectMap.Entry<ESPChunk> entry = it.next();
                ESPChunk chunk = entry.getValue();
                if (chunk.shouldBeDeleted()) {
                    workerThread.submit(() -> thm$unlink(chunk));
                    thm$versions.remove(entry.getLongKey());
                    it.remove();
                    continue;
                }
                if (chunk.size() == 0) continue;

                RenderUtilsTHM.CachedMesh mesh = thm$meshes.computeIfAbsent(entry.getLongKey(), _ -> new RenderUtilsTHM.CachedMesh());
                mesh.render(event, HashCommon.mix(thm$versions.get(entry.getLongKey())) ^ configKey, e -> {
                    for (ESPBlock block : chunk.blocks.values()) block.render(e);
                });
            }

            thm$meshes.long2ObjectEntrySet().removeIf(entry -> {
                ESPChunk chunk = chunks.get(entry.getLongKey());
                if (chunk != null && chunk.size() > 0) return false;
                entry.getValue().close();
                return true;
            });

            if (tracers.get()) {
                for (ESPGroup group : groups) group.render(event);
            }
        }
    }

    @Inject(method = "onDeactivate", at = @At("TAIL"))
    private void thm$onDeactivate(CallbackInfo ci) {
        for (RenderUtilsTHM.CachedMesh mesh : thm$meshes.values()) mesh.close();
        thm$meshes.clear();
    }

    @Unique
    private long thm$configKey() {
        long key = thm$dataKey(defaultBlockConfig.get());
        for (Map.Entry<Block, ESPBlockData> entry : blockConfigs.get().entrySet()) {
            key = key * 31 + (HashCommon.mix((long) System.identityHashCode(entry.getKey())) ^ thm$dataKey(entry.getValue()));
        }
        return key;
    }

    @Unique
    private static long thm$dataKey(ESPBlockData data) {
        long colors = ((long) data.sideColor.getPacked() << 32) ^ (data.lineColor.getPacked() & 0xFFFFFFFFL);
        return HashCommon.mix(colors + data.shapeMode.ordinal());
    }
}
