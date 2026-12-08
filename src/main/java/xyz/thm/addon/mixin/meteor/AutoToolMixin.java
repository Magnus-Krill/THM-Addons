/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.mixin.meteor;

import meteordevelopment.meteorclient.events.entity.player.StartBreakingBlockEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Category;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.player.AutoTool;
import meteordevelopment.meteorclient.systems.modules.world.InfinityMiner;
import meteordevelopment.meteorclient.utils.misc.ListMode;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import xyz.thm.addon.utils.DeepSwapManager;

import java.util.List;

/** Stages a better main-inventory tool into the hotbar so AutoTool's own hotbar pass selects it. */
@Mixin(value = AutoTool.class, remap = false)
public abstract class AutoToolMixin extends Module {
    @Shadow @Final private SettingGroup sgGeneral;
    @Shadow @Final private Setting<AutoTool.EnchantPreference> prefer;
    @Shadow @Final private Setting<Boolean> silkTouchForEnderChest;
    @Shadow @Final private Setting<Boolean> fortuneForOresCrops;
    @Shadow @Final private Setting<ListMode> listMode;
    @Shadow @Final private Setting<List<Item>> whitelist;
    @Shadow @Final private Setting<List<Item>> blacklist;
    @Shadow protected abstract boolean shouldStopUsing(ItemStack itemStack);

    @Unique private Setting<Boolean> thm$inventorySwitch;
    @Unique private LocalPlayer thm$player;
    @Unique private int thm$hotbar = -1;
    @Unique private int thm$previousSlot;

    public AutoToolMixin(Category category, String name, String description) {
        super(category, name, description);
    }

    @Inject(method = "<init>", at = @At("TAIL"))
    private void thm$addInventorySwitch(CallbackInfo ci) {
        thm$inventorySwitch = sgGeneral.add(new BoolSetting.Builder()
            .name("inventory-switch")
            .description("Borrows better tools from the inventory while mining.")
            .defaultValue(false)
            .build());
    }

    @Inject(method = "onStartBreakingBlock", at = @At("HEAD"))
    private void thm$stageInventoryTool(StartBreakingBlockEvent event, CallbackInfo ci) {
        if (!thm$inventorySwitch.get() || mc.player.isCreative() || Modules.get().isActive(InfinityMiner.class)) return;
        BlockState state = mc.level.getBlockState(event.blockPos);
        if (!BlockUtils.canBreak(event.blockPos, state) || thm$bestInventorySlot(state) < 0) return;

        int previous = thm$hotbar >= 0 ? thm$previousSlot : mc.player.getInventory().getSelectedSlot();
        thm$restore();
        int source = thm$bestInventorySlot(state);
        if (source < 0) return;
        int hotbar = DeepSwapManager.get().stage(this, source);
        if (hotbar < 0) return;
        thm$hotbar = hotbar;
        thm$previousSlot = previous;
        thm$player = mc.player;
    }

    @Inject(method = "onTick", at = @At("HEAD"))
    private void thm$restoreAfterMining(TickEvent.Post event, CallbackInfo ci) {
        if (thm$hotbar < 0 || mc.options.keyAttack.isDown() || mc.gameMode.isDestroying()) return;
        if (mc.player == thm$player && mc.player.getInventory().getSelectedSlot() == thm$hotbar) InvUtils.swap(thm$previousSlot, false);
        thm$restore();
    }

    @Override
    public void onDeactivate() {
        thm$restore();
    }

    @Unique
    private void thm$restore() {
        DeepSwapManager.get().restore(this);
        thm$hotbar = -1;
        thm$player = null;
    }

    /** Main-inventory slot whose tool beats every hotbar tool, or -1. */
    @Unique
    private int thm$bestInventorySlot(BlockState state) {
        double hotbarScore = -1, bestScore = -1;
        int best = -1;
        for (int i = 0; i < 36; i++) {
            double score = thm$score(mc.player.getInventory().getItem(i), state);
            if (i < 9) hotbarScore = Math.max(hotbarScore, score);
            else if (score > bestScore) {
                bestScore = score;
                best = i;
            }
        }
        return bestScore > hotbarScore ? best : -1;
    }

    @Unique
    private double thm$score(ItemStack stack, BlockState state) {
        boolean listed = (listMode.get() == ListMode.Whitelist ? whitelist.get() : blacklist.get()).contains(stack.getItem());
        if (!listMode.get().allows(listed)) return -1;
        return AutoTool.getScore(stack, state, silkTouchForEnderChest.get(), fortuneForOresCrops.get(), prefer.get(), s -> !shouldStopUsing(s));
    }
}
