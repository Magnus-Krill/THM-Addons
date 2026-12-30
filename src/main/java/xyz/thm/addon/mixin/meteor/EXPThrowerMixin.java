/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */







package xyz.thm.addon.mixin.meteor;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.systems.modules.Category;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.player.EXPThrower;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.player.Rotations;
import meteordevelopment.meteorclient.utils.player.SlotUtils;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import xyz.thm.addon.utils.InventoryManager;
import xyz.thm.addon.utils.PingTracker;

@Mixin(value = EXPThrower.class, remap = false)
public abstract class EXPThrowerMixin extends Module {
    public EXPThrowerMixin(Category category, String name, String description, String... aliases) {
        super(category, name, description, aliases);
    }

    @Unique private Setting<Boolean> thm$fromInventory;
    @Unique private Setting<Boolean> thm$autoRepair;
    // Ticks of throws whose XP may not have arrived yet.
    @Unique private final IntArrayList thm$inFlight = new IntArrayList();

    @Inject(method = "<init>", at = @At("TAIL"))
    private void thm$init(CallbackInfo ci) {
        thm$fromInventory = settings.getDefaultGroup().add(new BoolSetting.Builder()
            .name("from-inventory")
            .description("Throws from the inventory when the hotbar has none.")
            .defaultValue(true)
            .build()
        );
        thm$autoRepair = settings.getDefaultGroup().add(new BoolSetting.Builder()
            .name("auto-repair")
            .description("Throws until your Mending armor is repaired, then turns off.")
            .defaultValue(false)
            .build()
        );
    }

    @Inject(method = "onTick", at = @At("HEAD"), cancellable = true)
    private void thm$onTick(TickEvent.Pre event, CallbackInfo ci) {
        if (thm$autoRepair.get()) {
            int missing = thm$missingDurability();
            if (missing <= 0) {
                info("Armor repaired.");
                toggle();
                ci.cancel();
                return;
            }
            int now = mc.player.tickCount;
            int window = 20 + Math.max(0, PingTracker.rtt()) / 50;
            thm$inFlight.removeIf(t -> t > now || now - t >= window);
            // Count each bottle at its maximum (11 XP), so none is thrown unless surely needed.
            if (missing <= thm$pendingRepair() + thm$inFlight.size() * 22) {
                ci.cancel();
                return;
            }
        }

        // Hotbar/offhand bottles: Meteor's own throw handles it.
        if (InvUtils.findInHotbar(Items.EXPERIENCE_BOTTLE).found()) {
            if (thm$autoRepair.get()) thm$inFlight.add(mc.player.tickCount);
            return;
        }
        ci.cancel();

        FindItemResult exp = thm$fromInventory.get()
            ? InvUtils.find(stack -> stack.is(Items.EXPERIENCE_BOTTLE), SlotUtils.MAIN_START, SlotUtils.MAIN_END)
            : null;
        if (exp == null || !exp.found()) {
            if (thm$autoRepair.get()) {
                warning("Out of XP bottles.");
                toggle();
            }
            return;
        }

        if (thm$autoRepair.get()) thm$inFlight.add(mc.player.tickCount);
        int slot = exp.slot();
        Rotations.rotate(mc.player.getYRot(), 90, () -> {
            InventoryManager.withItem(this, slot, false, xyz.thm.addon.utils.SwapManager.WEAPON,
                () -> mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND));
        });
    }

    @Unique
    private int thm$missingDurability() {
        int missing = 0;
        for (EquipmentSlot slot : EquipmentSlot.VALUES) {
            if (slot.getType() != EquipmentSlot.Type.HUMANOID_ARMOR) continue;
            ItemStack stack = mc.player.getItemBySlot(slot);
            if (stack.isDamaged() && EnchantmentHelper.has(stack, EnchantmentEffectComponents.REPAIR_WITH_XP)) {
                missing += stack.getDamageValue();
            }
        }
        return missing;
    }

    /** Durability the nearby orbs will still repair (Mending: 2 per XP). */
    @Unique
    private int thm$pendingRepair() {
        int pending = 0;
        for (Entity e : mc.level.getEntities(mc.player, mc.player.getBoundingBox().inflate(8))) {
            if (e instanceof ExperienceOrb orb) pending += orb.getValue() * 2;
        }
        return pending;
    }
}
