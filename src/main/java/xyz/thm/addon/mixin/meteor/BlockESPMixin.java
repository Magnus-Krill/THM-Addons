/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.mixin.meteor;

import it.unimi.dsi.fastutil.HashCommon;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.renderer.Renderer3D;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.render.blockesp.BlockESP;
import meteordevelopment.meteorclient.systems.modules.render.blockesp.ESPBlock;
import meteordevelopment.meteorclient.systems.modules.render.blockesp.ESPBlockData;
import meteordevelopment.meteorclient.systems.modules.render.blockesp.ESPChunk;
import meteordevelopment.meteorclient.systems.modules.render.blockesp.ESPGroup;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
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
import xyz.thm.addon.utils.RenderUtilsTHM;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;

/** Cached per-chunk meshes and a palette-filtered chunk search for Meteor's BlockESP. */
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
    private void updateChunk(int x, int z) {
        throw new AssertionError();
    }

    @Unique private final Long2ObjectMap<RenderUtilsTHM.CachedMesh> thm$meshes = new Long2ObjectOpenHashMap<>();

    @Inject(method = "searchChunk", at = @At("HEAD"), cancellable = true)
    private void thm$searchChunk(ChunkAccess chunk, CallbackInfo ci) {
        ci.cancel();
        Set<Block> targets = new ReferenceOpenHashSet<>(blocks.get());
        workerThread.submit(() -> {
            if (!((Module) (Object) this).isActive()) return;
            ESPChunk schunk = thm$search(chunk, targets);
            if (schunk.size() == 0) return;

            ChunkPos pos = chunk.getPos();
            synchronized (chunks) {
                chunks.put(pos.pack(), schunk);
                schunk.update();
                updateChunk(pos.x() - 1, pos.z());
                updateChunk(pos.x() + 1, pos.z());
                updateChunk(pos.x(), pos.z() - 1);
                updateChunk(pos.x(), pos.z() + 1);
            }
        });
    }

    // Skips sections whose palette holds none of the targets instead of reading every block below the surface.
    @Unique
    private static ESPChunk thm$search(ChunkAccess chunk, Set<Block> targets) {
        ChunkPos pos = chunk.getPos();
        ESPChunk schunk = new ESPChunk(pos.x(), pos.z());
        if (targets.isEmpty() || schunk.shouldBeDeleted()) return schunk;

        BlockPos.MutableBlockPos blockPos = new BlockPos.MutableBlockPos();
        int minX = pos.getMinBlockX(), minZ = pos.getMinBlockZ();
        LevelChunkSection[] sections = chunk.getSections();
        for (int i = 0; i < sections.length; i++) {
            LevelChunkSection section = sections[i];
            if (section.hasOnlyAir() || !section.getStates().maybeHas(state -> targets.contains(state.getBlock()))) continue;
            int minY = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(i));
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        if (targets.contains(section.getBlockState(x, y, z).getBlock())) {
                            schunk.add(blockPos.set(minX + x, minY + y, minZ + z), false);
                        }
                    }
                }
            }
        }
        return schunk;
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
                    workerThread.submit(() -> {
                        for (ESPBlock block : chunk.blocks.values()) {
                            block.group.remove(block, false);
                            block.loaded = false;
                        }
                    });
                    it.remove();
                    continue;
                }
                if (chunk.size() == 0) continue;

                RenderUtilsTHM.CachedMesh mesh = thm$meshes.computeIfAbsent(entry.getLongKey(), _ -> new RenderUtilsTHM.CachedMesh());
                long key = thm$chunkKey(chunk) ^ configKey;
                if (!mesh.isCurrent(key)) {
                    // ESPBlock draws into event.renderer, so point it at the mesh while rebuilding.
                    Renderer3D renderer = event.renderer;
                    event.renderer = mesh.rebuild(event, key);
                    try {
                        for (ESPBlock block : chunk.blocks.values()) block.render(event);
                    } finally {
                        event.renderer = renderer;
                    }
                }
                mesh.draw(event);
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
    private static long thm$chunkKey(ESPChunk chunk) {
        long sum = 0, xor = 0;
        for (ESPBlock block : chunk.blocks.values()) {
            long h = HashCommon.mix(HashCommon.mix(BlockPos.asLong(block.x, block.y, block.z))
                + block.neighbours * 0x9E3779B97F4A7C15L
                + System.identityHashCode(((ESPBlockAccessor) block).thm$getState()));
            sum += h;
            xor ^= Long.rotateLeft(h, 29);
        }
        return HashCommon.mix(sum ^ HashCommon.mix(xor + chunk.size()));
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
