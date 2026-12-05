/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
 */

package xyz.thm.addon.modules;

import it.unimi.dsi.fastutil.longs.Long2BooleanOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.events.entity.player.PlayerMoveEvent;
import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.gui.GuiTheme;
import meteordevelopment.meteorclient.gui.widgets.WLabel;
import meteordevelopment.meteorclient.gui.widgets.WWidget;
import meteordevelopment.meteorclient.gui.widgets.containers.WHorizontalList;
import meteordevelopment.meteorclient.gui.widgets.containers.WVerticalList;
import meteordevelopment.meteorclient.gui.widgets.pressable.WButton;
import meteordevelopment.meteorclient.mixin.ShulkerBoxMenuAccessor;
import meteordevelopment.meteorclient.mixininterface.IVec3;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.combat.AutoTotem;
import meteordevelopment.meteorclient.systems.modules.movement.Velocity;
import meteordevelopment.meteorclient.systems.modules.player.AutoEat;
import meteordevelopment.meteorclient.systems.modules.player.AutoGap;
import meteordevelopment.meteorclient.systems.modules.player.AutoTool;
import meteordevelopment.meteorclient.systems.modules.player.SpeedMine;
import meteordevelopment.meteorclient.utils.Utils;
import meteordevelopment.meteorclient.utils.misc.ListMode;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.player.PlayerUtils;
import meteordevelopment.meteorclient.utils.player.Rotations;
import meteordevelopment.meteorclient.utils.player.SlotUtils;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import meteordevelopment.meteorclient.utils.world.TickRate;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.orbit.EventPriority;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.gui.screens.inventory.ShulkerBoxScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.ClientInput;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.*;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.*;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import xyz.thm.addon.THMAddon;
import xyz.thm.addon.mixin.accessor.ClientPlayerInteractionManagerTHMAccessor;
import xyz.thm.addon.settings.DescribedOption;
import xyz.thm.addon.settings.PacketPlacementSettings;
import xyz.thm.addon.settings.PacketPlacementSettings.Mode;
import xyz.thm.addon.utils.*;
import xyz.thm.addon.utils.TntTunnelPlanner.*;

import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.IntFunction;
import java.util.function.Predicate;

/**
 * Digs a deterministic 3D layered zig-zag tunnel within a corner-defined box,
 * builds a TNT floor bed (Inverted-T or 3x1), seals lava with netherrack,
 * and restocks TNT/pickaxes from shulkers and Ender Chests using packet speeds.
 */
public class TntTunnelModule extends Module {
    public static TntTunnelModule INSTANCE;

    public enum ResumeMode implements DescribedOption {
        NearestOnPath,
        FromStart;

        @Override
        public String description() {
            return switch (this) {
                case NearestOnPath -> "Resume from the nearest tile on the deterministic path.";
                case FromStart -> "Always start from the first segment and corner.";
            };
        }
    }

    public enum AirPlaceMode implements DescribedOption {
        Smart,
        Always,
        Never;

        @Override
        public String description() {
            return switch (this) {
                case Smart -> "Use solid support faces when present and air-place gaps.";
                case Always -> "Always air-place unsupported targets.";
                case Never -> "Only place against solid adjacent faces.";
            };
        }
    }

    enum ModuleState {
        APPROACH,
        TUNNEL,
        THROW_TRASH,
        RESTOCK
    }

    private enum RestockKind {
        NONE,
        TNT,
        PICKAXE
    }

    private enum RestockPhase {
        INIT,
        CLEAR_SPOT,
        OPEN_CONTAINER,
        LOOT_CONTAINER,
        BREAK_CONTAINER,
        PICKUP_CONTAINER
    }

    private enum LootOutcome {
        PULLED,
        BUSY_BUDGET,
        NO_CHANGE_WAIT,
        NO_CHANGE_GIVE_UP
    }

    private final SettingGroup sgRegion = settings.createGroup("Region & Path");
    private final SettingGroup sgSpeed = settings.createGroup("Movement & Setup");
    private final SettingGroup sgDigging = settings.createGroup("Digging");
    private final SettingGroup sgPlacing = settings.createGroup("Placing");
    private final SettingGroup sgBudget = settings.createGroup("Rate & Packet Budget");
    private final SettingGroup sgInventory = settings.createGroup("Lava & Inventory");
    private final SettingGroup sgRestock = settings.createGroup("Restock (No KitBot)");
    private final SettingGroup sgRender = settings.createGroup("Render");

    // Region & Path

    private final Setting<BlockPos> corner1 = sgRegion.add(new BlockPosSetting.Builder()
            .name("corner-1")
            .description("First floor-level corner of the 3D tunnel region.")
            .defaultValue(new BlockPos(0, 15, 0))
            .onChanged(v -> invalidatePlan())
            .build());

    private final Setting<BlockPos> corner2 = sgRegion.add(new BlockPosSetting.Builder()
            .name("corner-2")
            .description("Opposite floor-level corner of the 3D tunnel region.")
            .defaultValue(new BlockPos(60, 15, 30))
            .onChanged(v -> invalidatePlan())
            .build());

    private final Setting<TunnelShape> tunnelShape = sgRegion.add(new EnumSetting.Builder<TunnelShape>()
            .name("tunnel-shape")
            .description("Inverted-T fills 3 bottom TNT blocks with 2-high walking stem.")
            .defaultValue(TunnelShape.InvertedT)
            .onChanged(v -> invalidatePlan())
            .build());

    private final Setting<Integer> tunnelSpacing = sgRegion.add(new IntSetting.Builder()
            .name("tunnel-spacing")
            .description("Center-to-center block spacing between parallel tunnels.")
            .defaultValue(5)
            .range(2, 64)
            .sliderRange(2, 20)
            .onChanged(v -> invalidatePlan())
            .build());

    private final Setting<Integer> layerSpacing = sgRegion.add(new IntSetting.Builder()
            .name("layer-spacing")
            .description("Vertical block spacing between 3D layers.")
            .defaultValue(5)
            .range(3, 64)
            .sliderRange(3, 20)
            .onChanged(v -> invalidatePlan())
            .build());

    private final Setting<PrimaryAxis> primaryAxis = sgRegion.add(new EnumSetting.Builder<PrimaryAxis>()
            .name("primary-axis")
            .description("Axis along which parallel tunnels run.")
            .defaultValue(PrimaryAxis.XAxis)
            .onChanged(v -> invalidatePlan())
            .build());

    private final Setting<StartCorner> startCorner = sgRegion.add(new EnumSetting.Builder<StartCorner>()
            .name("start-corner")
            .description("Fixed horizontal corner where the zig-zag path begins.")
            .defaultValue(StartCorner.NorthWest)
            .onChanged(v -> invalidatePlan())
            .build());



    private final Setting<ResumeMode> resumeMode = sgRegion.add(new EnumSetting.Builder<ResumeMode>()
            .name("resume-mode")
            .description("How activation chooses where to join the zig-zag path.")
            .defaultValue(ResumeMode.NearestOnPath)
            .build());

    // Movement & Setup

    private final Setting<Double> moveSpeed = sgSpeed.add(new DoubleSetting.Builder()
            .name("move-speed")
            .description("Forward movement speed in blocks per second.")
            .defaultValue(7.1)
            .range(1.0, 7.1)
            .sliderRange(1.5, 7.1)
            .decimalPlaces(2)
            .build());

    private final Setting<Boolean> sprint = sgSpeed.add(new BoolSetting.Builder()
            .name("sprint")
            .description("Sprint continuously while moving forward.")
            .defaultValue(true)
            .build());

    private final Setting<Boolean> pauseOnLag = sgSpeed.add(new BoolSetting.Builder()
            .name("pause-on-lag")
            .description("Throttle and pause movement when server TPS drops.")
            .defaultValue(true)
            .build());

    private final Setting<Double> minTps = sgSpeed.add(new DoubleSetting.Builder()
            .name("min-tps")
            .description("Pause actions when server TPS falls below this value.")
            .defaultValue(12.0)
            .range(1.0, 19.5)
            .sliderRange(5.0, 18.0)
            .visible(pauseOnLag::get)
            .build());

    private final Setting<Boolean> pauseWhileEating = sgSpeed.add(new BoolSetting.Builder()
            .name("pause-while-eating")
            .description("Pause tunneling while Auto Eat or Auto Gap is eating.")
            .defaultValue(true)
            .build());

    private final Setting<Boolean> autosetupPaketLimiter = sgSpeed.add(new BoolSetting.Builder()
            .name("autosetup-paket-limiter")
            .description("Enable THM paket-limiter while active to protect 6b6t packet limits.")
            .defaultValue(true)
            .build());

    private final Setting<Boolean> autosetupSpeedmine = sgSpeed.add(new BoolSetting.Builder()
            .name("autosetup-speedmine")
            .description("Configure Meteor SpeedMine for fast non-instamine breaks.")
            .defaultValue(true)
            .build());

    private final Setting<Boolean> autosetupVelocity = sgSpeed.add(new BoolSetting.Builder()
            .name("autosetup-velocity")
            .description("Configure Velocity against liquid, explosion, and block push.")
            .defaultValue(true)
            .build());

    // Digging

    private final Setting<Boolean> packetDig = sgDigging.add(new BoolSetting.Builder()
            .name("packet-dig")
            .description("Send single START packets to instamine blocks without client prediction.")
            .defaultValue(true)
            .build());

    private final Setting<Boolean> doubleMine = sgDigging.add(new BoolSetting.Builder()
            .name("double-mine")
            .description("Break non-instamine ores, basalt, and debris with two concurrent slots.")
            .defaultValue(true)
            .build());

    private final Setting<Boolean> fastBreak = sgDigging.add(new BoolSetting.Builder()
            .name("fast-break")
            .description("Finish non-instamine breaks at 70% progress.")
            .defaultValue(true)
            .visible(doubleMine::get)
            .build());

    private final Setting<Double> blocksPerTick = sgDigging.add(new DoubleSetting.Builder()
            .name("blocks-per-tick")
            .description("Max instamine breaks per tick, fractional allowed.")
            .defaultValue(19.0)
            .range(1.0, 30.0)
            .sliderRange(1.0, 25.0)
            .build());

    private final Setting<Integer> mineLookahead = sgDigging.add(new IntSetting.Builder()
            .name("mine-lookahead")
            .description("Forward tunnel steps ahead to break in advance.")
            .defaultValue(5)
            .range(1, 7)
            .sliderRange(1, 7)
            .build());

    private final Setting<Double> mineRange = sgDigging.add(new DoubleSetting.Builder()
            .name("mine-range")
            .description("Maximum mining reach.")
            .defaultValue(5.2)
            .range(2.5, 5.2)
            .sliderRange(3.0, 5.2)
            .decimalPlaces(2)
            .build());

    private final Setting<Boolean> dontBreakTools = sgDigging.add(new BoolSetting.Builder()
            .name("dont-break-tools")
            .description("Stop using a pickaxe below the durability threshold.")
            .defaultValue(true)
            .build());

    private final Setting<Integer> breakDurabilityPct = sgDigging.add(new IntSetting.Builder()
            .name("durability-percentage")
            .description("Minimum durability percentage before swapping pickaxes.")
            .defaultValue(3)
            .range(1, 25)
            .visible(dontBreakTools::get)
            .build());

    private final Setting<Integer> savePickaxes = sgDigging.add(new IntSetting.Builder()
            .name("save-pickaxes")
            .description("Reserve pickaxe count that triggers restocking.")
            .defaultValue(1)
            .range(0, 18)
            .sliderRange(0, 6)
            .build());

    // Placing

    private final PacketPlacementSettings packetPlace = new PacketPlacementSettings(sgPlacing, () -> true);

    private final Setting<AirPlaceMode> airPlaceMode = sgPlacing.add(new EnumSetting.Builder<AirPlaceMode>()
            .name("air-place-mode")
            .description("When to air-place TNT or lava seals.")
            .defaultValue(AirPlaceMode.Smart)
            .build());

    private final Setting<Double> placementsPerTick = sgPlacing.add(new DoubleSetting.Builder()
            .name("placements-per-tick")
            .description("Placements per tick in normal mode.")
            .defaultValue(2.0)
            .range(0.1, 10.0)
            .sliderRange(0.2, 6.0)
            .decimalPlaces(2)
            .build());

    private final Setting<Double> placeRange = sgPlacing.add(new DoubleSetting.Builder()
            .name("place-range")
            .description("Maximum placement reach.")
            .defaultValue(5.2)
            .range(2.5, 5.2)
            .sliderRange(3.0, 5.2)
            .decimalPlaces(2)
            .build());

    private final Setting<Integer> placeLookahead = sgPlacing.add(new IntSetting.Builder()
            .name("place-lookahead")
            .description("Forward tunnel steps ahead to place TNT and seals.")
            .defaultValue(5)
            .range(1, 7)
            .sliderRange(1, 7)
            .build());

    private final Setting<Boolean> checkBehind = sgPlacing.add(new BoolSetting.Builder()
            .name("check-behind")
            .description("Repair unconfirmed or missing TNT in the slice behind before advancing.")
            .defaultValue(true)
            .build());

    private final Setting<Boolean> ghostBlockCheck = sgPlacing.add(new BoolSetting.Builder()
            .name("ghost-block-check")
            .description("Probe behind TNT floor with inert packets to catch ghost blocks.")
            .defaultValue(false)
            .visible(checkBehind::get)
            .build());

    private final Setting<Boolean> stallGhostProbe = sgPlacing.add(new BoolSetting.Builder()
            .name("stall-ghost-probe")
            .description("Probe ahead headroom and floor if movement stalls on ghost blocks.")
            .defaultValue(true)
            .build());

    private final Setting<Boolean> openAirCenterOnly = sgPlacing.add(new BoolSetting.Builder()
            .name("open-air-center-only")
            .description("Place 1 center TNT over open air when no solid blocks exist nearby.")
            .defaultValue(true)
            .build());

    private final Setting<Integer> openAirRadius = sgPlacing.add(new IntSetting.Builder()
            .name("open-air-radius")
            .description("Search radius around each slice for nearby solid blocks.")
            .defaultValue(4)
            .range(2, 8)
            .sliderRange(2, 6)
            .visible(openAirCenterOnly::get)
            .build());

    private final Setting<Boolean> rotate = sgPlacing.add(new BoolSetting.Builder()
            .name("rotate")
            .description("Send server rotations when mining or placing.")
            .defaultValue(false)
            .build());

    // Rate & Packet Budget

    private final Setting<Double> sustainedMaxMineBps = sgBudget.add(new DoubleSetting.Builder()
            .name("sustained-max-mine-bps")
            .description("Sustained mining limit in blocks per second.")
            .defaultValue(0.0)
            .range(0.0, 80.0)
            .sliderRange(0.0, 50.0)
            .decimalPlaces(1)
            .build());

    private final Setting<Double> sustainedMaxPlaceBps = sgBudget.add(new DoubleSetting.Builder()
            .name("sustained-max-place-bps")
            .description("Sustained placement limit in blocks per second.")
            .defaultValue(0.0)
            .range(0.0, 60.0)
            .sliderRange(0.0, 40.0)
            .decimalPlaces(1)
            .build());

    private final Setting<Boolean> adaptiveRate = sgBudget.add(new BoolSetting.Builder()
            .name("adaptive-rate")
            .description("Back off action rate on server reverts or rubberbands.")
            .defaultValue(false)
            .build());

    private final Setting<Boolean> packetBudget = sgBudget.add(new BoolSetting.Builder()
            .name("packet-budget")
            .description("Cap outgoing mine and place packets per tick.")
            .defaultValue(true)
            .build());

    private final Setting<Integer> packetsPerTick = sgBudget.add(new IntSetting.Builder()
            .name("packets-per-tick")
            .description("Total action+overhead packets allowed per tick.")
            .defaultValue(23)
            .range(4, 60)
            .sliderRange(8, 40)
            .visible(packetBudget::get)
            .build());

    // Lava & Inventory

    private final Setting<Boolean> offhandTnt = sgInventory.add(new BoolSetting.Builder()
            .name("offhand-tnt")
            .description("Keep TNT in offhand so mining and placing run in the same tick.")
            .defaultValue(true)
            .onChanged(v -> syncOffhandAutoTotem())
            .build());

    private final Setting<Boolean> manageAutoTotem = sgInventory.add(new BoolSetting.Builder()
            .name("manage-auto-totem")
            .description("Disable Meteor AutoTotem while using offhand TNT and restore it later.")
            .defaultValue(true)
            .visible(offhandTnt::get)
            .onChanged(v -> syncOffhandAutoTotem())
            .build());

    private final Setting<Double> totemHealth = sgInventory.add(new DoubleSetting.Builder()
            .name("totem-health")
            .description("Swap a totem into offhand at or below this predicted effective health.")
            .defaultValue(10.0)
            .range(0.0, 36.0)
            .sliderRange(0.0, 20.0)
            .visible(offhandTnt::get)
            .build());

    private final Setting<Boolean> stopOnTntIgnition = sgInventory.add(new BoolSetting.Builder()
            .name("stop-on-tnt-ignition")
            .description("Equip a totem, enable AutoTotem, and stop when TNT ignites or explodes nearby.")
            .defaultValue(true)
            .build());

    private final Setting<Double> tntDangerRadius = sgInventory.add(new DoubleSetting.Builder()
            .name("tnt-danger-radius")
            .description("Radius in blocks from the player center to detect primed TNT or explosions.")
            .defaultValue(16.0)
            .range(4.0, 128.0)
            .sliderRange(6.0, 100.0)
            .visible(stopOnTntIgnition::get)
            .build());

    private final Setting<Boolean> enableAutoTotemOnTnt = sgInventory.add(new BoolSetting.Builder()
            .name("enable-auto-totem-on-tnt")
            .description("Enable Meteor AutoTotem automatically when TNT emergency stop triggers.")
            .defaultValue(true)
            .visible(stopOnTntIgnition::get)
            .build());

    private final Setting<Boolean> autoFillLava = sgInventory.add(new BoolSetting.Builder()
            .name("auto-fill-lava")
            .description("Seal lava inside and adjacent to the tunnel before advancing.")
            .defaultValue(true)
            .build());

    private final Setting<List<Block>> lavaFillBlocks = sgInventory.add(new BlockListSetting.Builder()
            .name("lava-fill-blocks")
            .description("Blocks used to seal lava pockets.")
            .defaultValue(Blocks.NETHERRACK)
            .filter(block -> Block.isShapeFullBlock(block.defaultBlockState()
                    .getCollisionShape(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, BlockPos.ZERO)))
            .build());

    private final Setting<Boolean> fallbackLavaTnt = sgInventory.add(new BoolSetting.Builder()
            .name("fallback-lava-with-tnt")
            .description("Use TNT to plug lava if no lava-fill blocks are available.")
            .defaultValue(false)
            .visible(autoFillLava::get)
            .build());

    private final Setting<Boolean> extinguishFire = sgInventory.add(new BoolSetting.Builder()
            .name("extinguish-fire")
            .description("Punch nearby fire so TNT never ignites prematurely.")
            .defaultValue(true)
            .build());

    private final Setting<Integer> keepNetherrackStacks = sgInventory.add(new IntSetting.Builder()
            .name("keep-netherrack-stacks")
            .description("Number of netherrack stacks to preserve for lava sealing.")
            .defaultValue(3)
            .range(1, 9)
            .sliderRange(1, 6)
            .build());

    private final Setting<Boolean> dropExcessTrash = sgInventory.add(new BoolSetting.Builder()
            .name("drop-excess-trash")
            .description("Drop excess trash when empty inventory slots get low.")
            .defaultValue(true)
            .build());

    private final Setting<Integer> minEmptySlots = sgInventory.add(new IntSetting.Builder()
            .name("min-empty-slots")
            .description("Minimum free inventory slots to maintain.")
            .defaultValue(4)
            .range(1, 12)
            .sliderRange(1, 8)
            .visible(dropExcessTrash::get)
            .build());

    private final Setting<List<Item>> preserveItems = sgInventory.add(new ItemListSetting.Builder()
            .name("preserve-items")
            .description("Items never dropped during trash cleanup.")
            .defaultValue(
                    Items.TNT, Items.ENDER_CHEST, Items.ANCIENT_DEBRIS, Items.NETHERITE_SCRAP,
                    Items.TOTEM_OF_UNDYING, Items.ENCHANTED_GOLDEN_APPLE, Items.GOLDEN_APPLE,
                    Items.EXPERIENCE_BOTTLE, Items.ELYTRA,
                    Items.OBSIDIAN, Items.CRYING_OBSIDIAN,
                    Items.NETHERITE_PICKAXE, Items.DIAMOND_PICKAXE,
                    Items.NETHERITE_SWORD, Items.NETHERITE_SHOVEL, Items.NETHERITE_AXE,
                    Items.CHORUS_FRUIT, Items.FIREWORK_ROCKET,
                    Items.GOLDEN_CARROT, Items.COOKED_BEEF)
            .visible(dropExcessTrash::get)
            .build());

    private final Setting<Boolean> ejectEmptyShulkers = sgInventory.add(new BoolSetting.Builder()
            .name("eject-empty-shulkers")
            .description("Drop emptied shulker boxes instead of keeping them.")
            .defaultValue(true)
            .build());

    // Restock

    private final Setting<Boolean> searchShulkers = sgRestock.add(new BoolSetting.Builder()
            .name("search-shulkers")
            .description("Place and loot TNT or pickaxe shulkers from inventory.")
            .defaultValue(true)
            .build());

    private final Setting<Boolean> searchEnderChest = sgRestock.add(new BoolSetting.Builder()
            .name("search-ender-chest")
            .description("Pull TNT shulkers or loose TNT from Ender Chest when out.")
            .defaultValue(true)
            .build());

    private final Setting<Integer> echestMaxShulkers = sgRestock.add(new IntSetting.Builder()
            .name("echest-max-shulkers")
            .description("Maximum TNT shulkers to take from the Ender Chest per refill.")
            .defaultValue(5)
            .range(1, 27)
            .sliderRange(1, 18)
            .visible(searchEnderChest::get)
            .build());

    private final Setting<Integer> tntRestockThreshold = sgRestock.add(new IntSetting.Builder()
            .name("tnt-restock-threshold")
            .description("Restock TNT when total carried TNT drops below this count.")
            .defaultValue(32)
            .range(1, 256)
            .sliderRange(8, 128)
            .build());

    private final Setting<Integer> tntRestockTarget = sgRestock.add(new IntSetting.Builder()
            .name("tnt-restock-target")
            .description("Stop pulling TNT once carried TNT reaches this count.")
            .defaultValue(320)
            .range(64, 1728)
            .sliderRange(64, 768)
            .build());

    private final Setting<Boolean> preferSilkEchest = sgRestock.add(new BoolSetting.Builder()
            .name("prefer-silk-echest")
            .description("Prefer a Silk Touch pickaxe when breaking the Ender Chest.")
            .defaultValue(true)
            .visible(searchEnderChest::get)
            .build());

    private final Setting<Boolean> pickaxeRestock = sgRestock.add(new BoolSetting.Builder()
            .name("pickaxe-restock")
            .description("Pull replacement pickaxes from shulkers or Ender Chest.")
            .defaultValue(true)
            .build());

    private final Setting<Integer> inventoryDelay = sgRestock.add(new IntSetting.Builder()
            .name("inventory-delay")
            .description("Ticks to wait between container click actions.")
            .defaultValue(3)
            .range(0, 15)
            .build());

    private final Setting<Boolean> disconnectOutOfTnt = sgRestock.add(new BoolSetting.Builder()
            .name("disconnect-out-of-tnt")
            .description("Disconnect if out of TNT and no restock source remains.")
            .defaultValue(false)
            .build());

    // Render

    private final Setting<Boolean> renderRegion = sgRender.add(new BoolSetting.Builder()
            .name("render-region")
            .description("Draw the selected 3D corner bounding box.")
            .defaultValue(true)
            .build());

    private final Setting<Boolean> renderPath = sgRender.add(new BoolSetting.Builder()
            .name("render-path")
            .description("Highlight the upcoming zig-zag path centerline.")
            .defaultValue(true)
            .build());

    private final Setting<Integer> pathPreviewBlocks = sgRender.add(new IntSetting.Builder()
            .name("path-preview-blocks")
            .description("How many upcoming blocks of zig-zag path to highlight.")
            .defaultValue(150)
            .range(20, 500)
            .sliderRange(50, 300)
            .visible(renderPath::get)
            .build());

    private final Setting<Boolean> showFullPath = sgRender.add(new BoolSetting.Builder()
            .name("show-full-path")
            .description("Also draw the complete fixed zig-zag path in faint lines.")
            .defaultValue(true)
            .visible(renderPath::get)
            .build());

    private final Setting<Boolean> previewWhenDisabled = sgRender.add(new BoolSetting.Builder()
            .name("preview-when-disabled")
            .description("Keep showing the region and zig-zag path while disabled.")
            .defaultValue(true)
            .build());

    private final Setting<Boolean> renderActiveTargets = sgRender.add(new BoolSetting.Builder()
            .name("render-active-targets")
            .description("Highlight upcoming mine, TNT, and lava seal positions.")
            .defaultValue(true)
            .build());

    private final Setting<ShapeMode> shapeMode = sgRender.add(new EnumSetting.Builder<ShapeMode>()
            .name("shape-mode")
            .description("How active block boxes are rendered.")
            .defaultValue(ShapeMode.Both)
            .build());

    private final Setting<SettingColor> pathColor = sgRender.add(new ColorSetting.Builder()
            .name("path-color")
            .description("Color of the zig-zag preview polyline.")
            .defaultValue(new SettingColor(0, 230, 255, 230))
            .visible(renderPath::get)
            .build());

    private final Setting<SettingColor> regionColor = sgRender.add(new ColorSetting.Builder()
            .name("region-color")
            .description("Outline color of the 3D corner box.")
            .defaultValue(new SettingColor(160, 80, 255, 160))
            .visible(renderRegion::get)
            .build());

    private final Setting<SettingColor> cornerColor = sgRender.add(new ColorSetting.Builder()
            .name("corner-color")
            .description("Highlight color for all 4 opposite corners of the box.")
            .defaultValue(new SettingColor(255, 220, 60, 210))
            .visible(renderRegion::get)
            .build());

    private final Setting<SettingColor> startBlockColor = sgRender.add(new ColorSetting.Builder()
            .name("start-block-color")
            .description("Highlight color for the fixed start corner block.")
            .defaultValue(new SettingColor(60, 255, 110, 230))
            .visible(renderRegion::get)
            .build());

    private final Setting<SettingColor> mineSideColor = sgRender.add(new ColorSetting.Builder()
            .name("mine-side-color")
            .description("Fill color for blocks queued to mine.")
            .defaultValue(new SettingColor(255, 90, 90, 25))
            .visible(renderActiveTargets::get)
            .build());

    private final Setting<SettingColor> mineLineColor = sgRender.add(new ColorSetting.Builder()
            .name("mine-line-color")
            .description("Line color for blocks queued to mine.")
            .defaultValue(new SettingColor(255, 90, 90, 200))
            .visible(renderActiveTargets::get)
            .build());

    private final Setting<SettingColor> tntSideColor = sgRender.add(new ColorSetting.Builder()
            .name("tnt-side-color")
            .description("Fill color for queued TNT placements.")
            .defaultValue(new SettingColor(255, 175, 40, 30))
            .visible(renderActiveTargets::get)
            .build());

    private final Setting<SettingColor> tntLineColor = sgRender.add(new ColorSetting.Builder()
            .name("tnt-line-color")
            .description("Line color for queued TNT placements.")
            .defaultValue(new SettingColor(255, 175, 40, 210))
            .visible(renderActiveTargets::get)
            .build());

    private final Setting<SettingColor> lavaSideColor = sgRender.add(new ColorSetting.Builder()
            .name("lava-side-color")
            .description("Fill color for lava cells being sealed.")
            .defaultValue(new SettingColor(255, 60, 0, 50))
            .visible(renderActiveTargets::get)
            .build());

    private final Setting<SettingColor> lavaLineColor = sgRender.add(new ColorSetting.Builder()
            .name("lava-line-color")
            .description("Line color for lava cells being sealed.")
            .defaultValue(new SettingColor(255, 60, 0, 230))
            .visible(renderActiveTargets::get)
            .build());

    // Runtime state

    private List<Segment> cachedPath = List.of();
    private PathCursor cursor = new PathCursor(0, 0);
    private ModuleState moduleState = ModuleState.APPROACH;
    private BlockPos approachTargetFloor;
    private boolean centeringMotionActive;
    private double centeringTargetX;
    private double centeringTargetZ;
    private Direction.Axis lastApproachAxis;

    private ClientInput prevInput;
    private CustomPlayerInput input;
    private boolean activatedPaketLimiter;
    private boolean activatedVelocity;
    private SpeedMineSnapshot speedMineSnapshot;

    private final SustainedActionLimiter mineRateLimiter = new SustainedActionLimiter();
    private final SustainedActionLimiter placeRateLimiter = new SustainedActionLimiter();
    private final AdaptiveRate adaptiveMineRate = new AdaptiveRate(1.0, 29.0, 1.5, 0.5, 40, 200);
    private final AdaptiveRate adaptivePlaceRate = new AdaptiveRate(0.25, 9.0, 0.2, 0.1, 40, 200);
    private final double[] mineCarry = new double[1];
    private final double[] placeCarry = new double[1];
    private int mineActionsThisTick;
    private int placeActionsThisTick;
    private int minePacketsLeft;
    private PacketBudget.Costs packetCostsThisTick;

    private static final long PENDING_DIG_TIMEOUT_NANOS = 200_000_000L;
    private static final long STALL_DIG_REFRESH_NANOS = 100_000_000L;

    private final Map<BlockPos, PendingDig> pendingDigs = new HashMap<>();
    private final Map<BlockPos, Integer> failedBreakRetries = new HashMap<>();
    private final Long2LongOpenHashMap recentlyPlacedAt = new Long2LongOpenHashMap();
    private final LongOpenHashSet revertWatch = new LongOpenHashSet();
    private final GhostBlockProbe ghostProbe = new GhostBlockProbe(20);
    private final ConcurrentLinkedQueue<long[]> ghostProbeUpdates = new ConcurrentLinkedQueue<>();
    private boolean ghostProbeListening;
    private boolean ghostProbeNoHandWarned;
    private int ghostStallTicks;
    private int blockedStallTicks;
    private double lastProgressX;
    private double lastProgressZ;
    private DoubleMineTarget normalMining;
    private DoubleMineTarget packetMining;
    private ServerboundPlayerActionPacket miningActionSending;
    private boolean miningActionSent;
    private boolean pausedForEating;
    private int eatingStartWaitTicks;
    private int eatingStartCooldownTicks;
    private boolean disabledAutoTotem;
    private volatile boolean tntEmergencyTriggered;
    private int syncId = -1;

    // Backward trash throw runtime
    private ModuleState throwReturnState = ModuleState.TUNNEL;
    private Direction throwDir = Direction.NORTH;
    private int throwStep;
    private int throwDelayTicks;
    private int throwWaitTicks;
    private int throwCooldownTicks;
    private boolean throwIncludeRegularTrash;
    private final Set<Integer> skippedTrashSlots = new HashSet<>();
    private int failedTrashSlot = -1;
    private ItemStack failedTrashStack = ItemStack.EMPTY;
    private int failedTrashRetries;

    // Restock runtime (Inventory shulkers + EnderChest, zero KitBot)
    private RestockKind restockKind = RestockKind.NONE;
    private RestockPhase restockPhase = RestockPhase.INIT;
    private BlockPos restockSpot;
    private boolean restockUsingEnderChest;
    private boolean restockPlacedByUs;
    private boolean restockEmptiedShulker;
    private int restockContainerHotbarSlot = -1;
    private int restockDelayTicks;
    private int restockWaitTicks;
    private int restockPickupClearTicks;
    private int echestShulkersPulled;
    private boolean restockPulledAny;
    private boolean restockPulledFromContainer;
    private boolean restockInventoryFull;
    private int restockLootNoChangeRetries;
    private boolean restockEnderChestExhausted;

    // Render scratch sets (avoid per-frame allocations)
    private final LongOpenHashSet renderMineSet = new LongOpenHashSet();
    private final LongOpenHashSet renderTntSet = new LongOpenHashSet();
    private final LongOpenHashSet renderLavaSet = new LongOpenHashSet();
    private final Color scratchCornerSide = new Color();
    private final Color scratchStartSide = new Color();
    private final Color scratchFaintPath = new Color();
    private final LongOpenHashSet protectedTntSet = new LongOpenHashSet();
    private final LongOpenHashSet protectedSupportSet = new LongOpenHashSet();
    private final LongOpenHashSet sessionPlacedSupport = new LongOpenHashSet();
    private final Long2BooleanOpenHashMap openAirSliceCache = new Long2BooleanOpenHashMap();
    private final Long2IntOpenHashMap sliceRankMap = new Long2IntOpenHashMap();

    public TntTunnelModule() {
        super(THMAddon.MAIN, "TNT-Tunnel", "Digs a deterministic 3D zig-zag tunnel with TNT bed and lava sealing.");
        INSTANCE = this;
    }

    private void invalidatePlan() {
        cachedPath = List.of();
    }

    private List<Segment> getOrBuildPath() {
        if (cachedPath.isEmpty()) {
            cachedPath = TntTunnelPlanner.buildPath(
                    corner1.get(),
                    corner2.get(),
                    tunnelSpacing.get(),
                    layerSpacing.get(),
                    primaryAxis.get(),
                    LayerOrder.TopDown,
                    startCorner.get());
        }
        return cachedPath;
    }

    @Override
    public WWidget getWidget(GuiTheme theme) {
        WVerticalList list = theme.verticalList();

        WHorizontalList row1 = list.add(theme.horizontalList()).expandX().widget();
        WButton c1Here = row1.add(theme.button("Set Corner 1 (Here)")).expandX().widget();
        c1Here.action = () -> setCornerFromPlayer(corner1, "Corner 1");
        WButton c2Here = row1.add(theme.button("Set Corner 2 (Here)")).expandX().widget();
        c2Here.action = () -> setCornerFromPlayer(corner2, "Corner 2");

        WHorizontalList row2 = list.add(theme.horizontalList()).expandX().widget();
        WButton c1Look = row2.add(theme.button("Corner 1 (Target)")).expandX().widget();
        c1Look.action = () -> setCornerFromCrosshair(corner1, "Corner 1");
        WButton c2Look = row2.add(theme.button("Corner 2 (Target)")).expandX().widget();
        c2Look.action = () -> setCornerFromCrosshair(corner2, "Corner 2");

        List<Segment> plan = getOrBuildPath();
        Bounds b = Bounds.of(corner1.get(), corner2.get());
        int totalSteps = plan.stream().mapToInt(Segment::steps).sum();
        BlockPos startPos = plan.isEmpty() ? corner1.get() : plan.getFirst().start();
        String startDir = plan.isEmpty() ? "-" : plan.getFirst().direction().name();
        WLabel summary = theme.label(String.format(
                Locale.ROOT,
                "Box: %dx%dx%d | Start: (%d,%d,%d) %s | Path: %d blocks",
                b.sizeX(), b.sizeY(), b.sizeZ(),
                startPos.getX(), startPos.getY(), startPos.getZ(), startDir, totalSteps));
        list.add(summary);
        return list;
    }

    private void setCornerFromPlayer(Setting<BlockPos> target, String label) {
        if (mc.player == null)
            return;
        // Player stands on floor+1, so floor Y is blockPosition().below().
        BlockPos floorPos = mc.player.blockPosition().below();
        target.set(floorPos);
        invalidatePlan();
        info("%s set to floor (%d, %d, %d).", label, floorPos.getX(), floorPos.getY(), floorPos.getZ());
    }

    private void setCornerFromCrosshair(Setting<BlockPos> target, String label) {
        if (mc.hitResult instanceof BlockHitResult bhr && bhr.getType() == HitResult.Type.BLOCK) {
            BlockPos pos = bhr.getBlockPos().immutable();
            target.set(pos);
            invalidatePlan();
            info("%s set to targeted block (%d, %d, %d).", label, pos.getX(), pos.getY(), pos.getZ());
        } else {
            setCornerFromPlayer(target, label);
        }
    }

    @Override
    public void onActivate() {
        if (mc.player == null || mc.level == null) {
            toggle();
            return;
        }

        invalidatePlan();
        List<Segment> path = getOrBuildPath();
        if (path.isEmpty()) {
            error("Unable to generate tunnel path from selected corners.");
            toggle();
            return;
        }

        adaptiveMineRate.reset(blocksPerTick.get());
        adaptivePlaceRate.reset(placementsPerTick.get());
        mineCarry[0] = 0.0;
        placeCarry[0] = 0.0;
        mineRateLimiter.clear();
        placeRateLimiter.clear();
        pendingDigs.clear();
        failedBreakRetries.clear();
        recentlyPlacedAt.clear();
        revertWatch.clear();
        sessionPlacedSupport.clear();
        openAirSliceCache.clear();
        resetGhostBlockCheck();
        lastProgressX = mc.player.getX();
        lastProgressZ = mc.player.getZ();
        clearDoubleMine(false);
        miningActionSending = null;
        miningActionSent = false;
        pausedForEating = false;
        eatingStartWaitTicks = 0;
        eatingStartCooldownTicks = 0;
        disabledAutoTotem = false;
        tntEmergencyTriggered = false;
        restockEnderChestExhausted = false;
        throwStep = 0;
        throwDelayTicks = 0;
        throwWaitTicks = 0;
        throwCooldownTicks = 0;
        throwIncludeRegularTrash = false;
        skippedTrashSlots.clear();
        resetFailedTrashRetry();
        resetRestockState();

        if (autosetupPaketLimiter.get())
            enablePaketLimiterIfNeeded();
        if (autosetupSpeedmine.get())
            enableSpeedMineIfNeeded();
        if (autosetupVelocity.get())
            enableVelocityIfNeeded();
        syncOffhandAutoTotem();

        prevInput = mc.player.input;
        mc.player.input = input = new CustomPlayerInput();

        if (resumeMode.get() == ResumeMode.NearestOnPath) {
            ResumeResult resume = TntTunnelPlanner.findResumeCursor(path, mc.player.position());
            cursor = resume != null ? resume.cursor() : new PathCursor(0, 0);
        } else {
            cursor = new PathCursor(0, 0);
        }

        Segment seg = path.get(cursor.segmentIndex());
        approachTargetFloor = seg.tileAt(cursor.stepOffset());
        double dx = mc.player.getX() - (approachTargetFloor.getX() + 0.5);
        double dy = mc.player.getY() - (approachTargetFloor.getY() + 1.0);
        double dz = mc.player.getZ() - (approachTargetFloor.getZ() + 0.5);
        double distSq = dx * dx + dy * dy + dz * dz;
        Direction right = seg.direction().getClockWise();
        double fwdOff = dx * seg.direction().getStepX() + dz * seg.direction().getStepZ();
        double latOff = dx * right.getStepX() + dz * right.getStepZ();
        boolean alignedOnLane = !seg.type().isVerticalTransition()
                && Math.abs(dy) <= 0.45 && Math.abs(fwdOff) <= 0.65 && Math.abs(latOff) <= 0.45
                && isPassableAir(approachTargetFloor.above()) && isPassableAir(approachTargetFloor.above(2))
                && isFloorSafeForStanding(approachTargetFloor, seg.type());
        centeringMotionActive = false;
        lastApproachAxis = null;
        moduleState = (distSq <= 0.35 * 0.35 || alignedOnLane) ? ModuleState.TUNNEL : ModuleState.APPROACH;
        info("Started on segment %d/%d step %d (%s dir=%s -> %s).",
                cursor.segmentIndex() + 1, path.size(), cursor.stepOffset(), seg.type(), seg.direction(), moduleState);
    }

    @Override
    public void onDeactivate() {
        cleanupRuntime();
    }

    @EventHandler
    private void onGameLeft(GameLeftEvent event) {
        cleanupRuntime();
    }

    private void cleanupRuntime() {
        if (input != null)
            input.stop();
        centeringMotionActive = false;
        lastApproachAxis = null;
        if (mc.player != null && prevInput != null && mc.player.input == input) {
            mc.player.input = prevInput;
        }
        prevInput = null;
        input = null;

        clearDoubleMine(mc.getConnection() != null);
        miningActionSending = null;
        miningActionSent = false;
        pausedForEating = false;
        eatingStartWaitTicks = 0;
        eatingStartCooldownTicks = 0;
        tntEmergencyTriggered = false;
        if (disabledAutoTotem) {
            try {
                AutoTotem autoTotem = Modules.get().get(AutoTotem.class);
                if (autoTotem != null && !autoTotem.isActive()) {
                    autoTotem.toggle();
                }
            } catch (RuntimeException ignored) {
            }
            disabledAutoTotem = false;
        }
        pendingDigs.clear();
        failedBreakRetries.clear();
        recentlyPlacedAt.clear();
        revertWatch.clear();
        sessionPlacedSupport.clear();
        openAirSliceCache.clear();
        resetGhostBlockCheck();
        mineRateLimiter.clear();
        placeRateLimiter.clear();
        SwapManager.get().release(this);
        DeepSwapManager.get().restore(this);

        restoreSpeedMineIfNeeded();

        if (activatedPaketLimiter) {
            PaketLimiter limiter = Modules.get().get(PaketLimiter.class);
            if (limiter != null && limiter.isActive())
                limiter.toggle();
            activatedPaketLimiter = false;
        }
        if (activatedVelocity) {
            Velocity velocity = Modules.get().get(Velocity.class);
            if (velocity != null && velocity.isActive())
                velocity.toggle();
            activatedVelocity = false;
        }
    }

    @SuppressWarnings("unchecked")
    private void enableSpeedMineIfNeeded() {
        SpeedMine sm = Modules.get().get(SpeedMine.class);
        if (sm == null)
            return;

        Setting<ListMode> filterSetting = sm.settings.get("blocks-filter", ListMode.class);
        Setting<List<Block>> blocksSetting = (Setting<List<Block>>) sm.settings.get("blocks");
        Setting<Boolean> instamineSetting = (Setting<Boolean>) sm.settings.get("instamine");
        Setting<Boolean> grimSetting = (Setting<Boolean>) sm.settings.get("grim-bypass");

        if (speedMineSnapshot == null) {
            speedMineSnapshot = new SpeedMineSnapshot(
                    sm.isActive(),
                    sm.mode.get(),
                    filterSetting != null ? filterSetting.get() : ListMode.Blacklist,
                    blocksSetting != null ? new ArrayList<>(blocksSetting.get()) : List.of(),
                    instamineSetting != null && instamineSetting.get(),
                    grimSetting != null && grimSetting.get());
        }

        sm.mode.set(SpeedMine.Mode.Damage);
        if (filterSetting != null)
            filterSetting.set(ListMode.Blacklist);
        if (blocksSetting != null) {
            List<Block> bl = new ArrayList<>();
            bl.add(Blocks.NETHERRACK);
            bl.add(Blocks.SHULKER_BOX);
            for (DyeColor color : DyeColor.values()) {
                bl.add(Blocks.DYED_SHULKER_BOX.pick(color));
            }
            blocksSetting.set(bl);
        }
        if (instamineSetting != null)
            instamineSetting.set(true);
        if (grimSetting != null)
            grimSetting.set(false);
        if (!sm.isActive())
            sm.toggle();
    }

    @SuppressWarnings("unchecked")
    private void restoreSpeedMineIfNeeded() {
        if (speedMineSnapshot == null)
            return;
        SpeedMine sm = Modules.get().get(SpeedMine.class);
        SpeedMineSnapshot snap = speedMineSnapshot;
        speedMineSnapshot = null;
        if (sm == null)
            return;

        sm.mode.set(snap.mode());
        Setting<ListMode> filterSetting = sm.settings.get("blocks-filter", ListMode.class);
        if (filterSetting != null)
            filterSetting.set(snap.filter());
        Setting<List<Block>> blocksSetting = (Setting<List<Block>>) sm.settings.get("blocks");
        if (blocksSetting != null)
            blocksSetting.set(new ArrayList<>(snap.blocks()));
        Setting<Boolean> instamineSetting = (Setting<Boolean>) sm.settings.get("instamine");
        if (instamineSetting != null)
            instamineSetting.set(snap.instamine());
        Setting<Boolean> grimSetting = (Setting<Boolean>) sm.settings.get("grim-bypass");
        if (grimSetting != null)
            grimSetting.set(snap.grimBypass());
        if (sm.isActive() != snap.wasActive())
            sm.toggle();
    }

    private void enablePaketLimiterIfNeeded() {
        PaketLimiter limiter = Modules.get().get(PaketLimiter.class);
        if (limiter != null && !limiter.isActive()) {
            limiter.applyPresets();
            activatedPaketLimiter = true;
        }
    }

    private void enableVelocityIfNeeded() {
        Velocity velocity = Modules.get().get(Velocity.class);
        if (velocity == null)
            return;
        velocity.knockback.set(true);
        velocity.knockbackHorizontal.set(0.0);
        velocity.knockbackVertical.set(0.0);
        velocity.explosions.set(true);
        velocity.explosionsHorizontal.set(0.0);
        velocity.explosionsVertical.set(0.0);
        velocity.liquids.set(true);
        velocity.liquidsHorizontal.set(0.0);
        velocity.liquidsVertical.set(0.0);
        velocity.entityPush.set(true);
        velocity.entityPushAmount.set(0.0);
        velocity.blocks.set(true);
        if (!velocity.isActive()) {
            velocity.toggle();
            activatedVelocity = true;
        }
    }

    /**
     * Called by {@link xyz.thm.addon.mixin.ClientLevelBlockUpdateMixin} on server
     * block updates.
     */
    public void onServerBlockUpdate(ClientLevel level, BlockPos pos, BlockState state) {
        if (!isActive() || level != mc.level)
            return;

        if (!state.canBeReplaced()) {
            recentlyPlacedAt.remove(pos.asLong());
        }
        PendingDig dig = pendingDigs.get(pos);
        if (state.isAir() || !state.getFluidState().isEmpty()) {
            failedBreakRetries.remove(pos);
        }
        if (dig != null && (state.isAir() || !state.getFluidState().isEmpty())) {
            pendingDigs.remove(pos);
            revertWatch.remove(pos.asLong());
        } else if (dig != null && !state.canBeReplaced()
                && System.nanoTime() - dig.sentAtNanos >= 80_000_000L) {
            pendingDigs.remove(pos);
            revertWatch.remove(pos.asLong());
            failedBreakRetries.merge(pos.immutable(), 1, Integer::sum);
        } else if (revertWatch.remove(pos.asLong()) && !state.canBeReplaced() && adaptiveRate.get()) {
            adaptiveMineRate.onTrouble();
            adaptivePlaceRate.onTrouble();
        }
    }

    @EventHandler
    private void onPacketSent(PacketEvent.Sent event) {
        if (event.packet != miningActionSending || miningActionSent)
            return;
        miningActionSent = true;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    private void onPacketReceive(PacketEvent.Receive event) {
        if (!isActive())
            return;
        var player = mc.player;
        if (stopOnTntIgnition.get() && !tntEmergencyTriggered && player != null) {
            double radius = tntDangerRadius.get();
            Vec3 center = player.getBoundingBox().getCenter();
            if (event.packet instanceof ClientboundAddEntityPacket addPkt
                    && (addPkt.getType() == EntityTypes.TNT || addPkt.getType() == EntityTypes.TNT_MINECART)) {
                if (isWithinRadiusFromCenter(center, addPkt.getX(), addPkt.getY(), addPkt.getZ(), radius)) {
                    mc.execute(() -> triggerTntEmergencyStop("Primed TNT spawned within danger radius"));
                }
            } else if (event.packet instanceof ClientboundExplodePacket explodePkt) {
                Vec3 c = explodePkt.center();
                if (shouldTriggerExplodePacket(explodePkt.radius(), center.distanceToSqr(c), radius)) {
                    mc.execute(() -> triggerTntEmergencyStop("Explosion packet detected within danger radius"));
                }
            } else if (event.packet instanceof ClientboundSoundPacket soundPkt
                    && soundPkt.getSound().value() == SoundEvents.TNT_PRIMED) {
                if (isWithinRadiusFromCenter(center, soundPkt.getX(), soundPkt.getY(), soundPkt.getZ(), radius)) {
                    mc.execute(() -> triggerTntEmergencyStop("TNT ignition sound detected within danger radius"));
                }
            } else if (event.packet instanceof ClientboundSoundEntityPacket soundEntPkt
                    && soundEntPkt.getSound().value() == SoundEvents.TNT_PRIMED) {
                int entityId = soundEntPkt.getId();
                mc.execute(() -> {
                    if (!isActive() || mc.level == null || mc.player == null)
                        return;
                    Entity entity = mc.level.getEntity(entityId);
                    if (entity != null && isWithinRadiusFromCenter(
                            mc.player.getBoundingBox().getCenter(),
                            entity.getX(), entity.getY(), entity.getZ(),
                            tntDangerRadius.get())) {
                        triggerTntEmergencyStop("TNT ignition sound detected within danger radius");
                    }
                });
            }
        }
        if (ghostProbeListening) {
            if (event.packet instanceof ClientboundBlockUpdatePacket g) {
                ghostProbeUpdates.add(new long[] { g.getPos().asLong(), g.getBlockState().canBeReplaced() ? 0L : 1L });
            } else if (event.packet instanceof ClientboundSectionBlocksUpdatePacket s) {
                s.runUpdates((p, st) -> ghostProbeUpdates.add(new long[] { p.asLong(), st.canBeReplaced() ? 0L : 1L }));
            }
        }
        if (event.packet instanceof ClientboundContainerSetContentPacket p) {
            if (p.containerId() != 0)
                this.syncId = p.containerId();
        } else if (event.packet instanceof ClientboundPlayerPositionPacket && adaptiveRate.get()) {
            adaptiveMineRate.onTrouble();
            adaptivePlaceRate.onTrouble();
        }
    }

    static boolean shouldApplyTunnelSpeedOverride(
            ModuleState state, SegmentType segType, boolean onGround, boolean centeringActive) {
        if (!onGround || centeringActive || state == null)
            return false;
        if (state == ModuleState.RESTOCK)
            return true;
        if (state == ModuleState.TUNNEL)
            return segType != null && !segType.isVerticalTransition();
        return false;
    }

    static double computeCenteringStepPerTick(double dist, double configuredSpeedPerTick) {
        if (dist <= 1e-4 || configuredSpeedPerTick <= 0.0)
            return 0.0;
        double walkCap = Math.min(configuredSpeedPerTick, 0.14);
        double tapered = dist <= 0.5 ? Math.max(0.04, dist * 0.28) : walkCap;
        return Math.min(dist, Math.min(walkCap, tapered));
    }

    static boolean shouldSprintDuringApproach(double horizDist, double dy, boolean onGround) {
        return onGround && horizDist > 3.5 && Math.abs(dy) <= 0.45;
    }

    static Direction selectStableApproachDirection(double dx, double dz, Direction.Axis preferredAxis) {
        double absX = Math.abs(dx);
        double absZ = Math.abs(dz);
        boolean useX;
        if (preferredAxis == Direction.Axis.X && absX >= 0.45 && (absZ - absX) < 0.45) {
            useX = true;
        } else if (preferredAxis == Direction.Axis.Z && absZ >= 0.45 && (absX - absZ) < 0.45) {
            useX = false;
        } else {
            useX = absX >= absZ;
        }
        if (useX) {
            return dx >= 0.0 ? Direction.EAST : Direction.WEST;
        }
        return dz >= 0.0 ? Direction.SOUTH : Direction.NORTH;
    }

    private SegmentType activeSegmentType() {
        if (moduleState != ModuleState.TUNNEL)
            return null;
        List<Segment> path = getOrBuildPath();
        if (cursor.segmentIndex() < 0 || cursor.segmentIndex() >= path.size())
            return null;
        return path.get(cursor.segmentIndex()).type();
    }

    @EventHandler(priority = EventPriority.LOWEST)
    private void onPlayerMove(PlayerMoveEvent event) {
        if (!isActive() || mc.player == null || input == null || event.type != MoverType.SELF)
            return;

        double y = event.movement.y;
        double speedPerTick = (moduleState == ModuleState.RESTOCK ? Math.min(moveSpeed.get(), 3.0) : moveSpeed.get())
                / 20.0;
        if (centeringMotionActive) {
            if (!mc.player.onGround())
                return;
            double dx = centeringTargetX - mc.player.getX();
            double dz = centeringTargetZ - mc.player.getZ();
            double dist = Math.hypot(dx, dz);
            if (dist <= 1e-4) {
                ((IVec3) event.movement).meteor$set(0.0, y, 0.0);
                return;
            }
            double maxStep = computeCenteringStepPerTick(dist, speedPerTick);
            double mx = (dx / dist) * maxStep;
            double mz = (dz / dist) * maxStep;
            ((IVec3) event.movement).meteor$set(mx, y, mz);
            return;
        }

        if (!shouldApplyTunnelSpeedOverride(moduleState, activeSegmentType(), mc.player.onGround(), false))
            return;

        float fwd = input.forwardAmount();
        float side = input.sidewaysAmount();

        if (fwd == 0.0f && side == 0.0f) {
            ((IVec3) event.movement).meteor$set(0.0, y, 0.0);
            return;
        }

        double lateralPerTick = Math.min(moveSpeed.get(), 3.2) / 20.0;

        double yaw = Math.toRadians(mc.player.getYRot());
        double sin = Math.sin(yaw);
        double cos = Math.cos(yaw);

        double mx = (-sin * fwd * speedPerTick) + (cos * side * lateralPerTick);
        double mz = (cos * fwd * speedPerTick) + (sin * side * lateralPerTick);
        double horizMag = Math.hypot(mx, mz);
        if (horizMag > speedPerTick && horizMag > 1e-6) {
            double scale = speedPerTick / horizMag;
            mx *= scale;
            mz *= scale;
        }
        ((IVec3) event.movement).meteor$set(mx, y, mz);
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        centeringMotionActive = false;
        if (mc.player == null || mc.level == null || mc.gameMode == null)
            return;

        if (checkPrimedTntDanger())
            return;

        if (throwCooldownTicks > 0)
            throwCooldownTicks--;
        expirePendingDigs();

        if (handleEatingPause())
            return;

        if (pauseOnLag.get() && TickRate.INSTANCE.getTickRate() < minTps.get()) {
            input.stop();
            return;
        }

        beginTickBudget();
        tickDoubleMine();
        maintainOffhandItem();

        if (moduleState != ModuleState.RESTOCK && moduleState != ModuleState.THROW_TRASH) {
            if (checkNeedRestock())
                return;
            if ((dropExcessTrash.get() || ejectEmptyShulkers.get())
                    && mc.player.containerMenu == mc.player.inventoryMenu
                    && shouldTriggerTrashThrow()) {
                startThrowTrash(moduleState);
                return;
            }
        }

        switch (moduleState) {
            case APPROACH -> tickApproach();
            case TUNNEL -> tickTunnel();
            case THROW_TRASH -> tickThrowTrash();
            case RESTOCK -> tickRestock();
        }

        if (adaptiveRate.get() && moduleState == ModuleState.TUNNEL) {
            adaptiveMineRate.onStableTick();
            adaptivePlaceRate.onStableTick();
        }
    }

    enum EatingPauseDecision {
        RESUME_OR_RUN,
        PAUSE_ACTIVE,
        PAUSE_PENDING_START
    }

    static EatingPauseDecision evaluateEatingPause(
            boolean featureEnabled,
            boolean activelyEating,
            boolean pendingAutoEatStart,
            int startWaitTicks,
            int startCooldownTicks,
            int maxStartWaitTicks) {
        if (!featureEnabled)
            return EatingPauseDecision.RESUME_OR_RUN;
        if (activelyEating)
            return EatingPauseDecision.PAUSE_ACTIVE;
        if (pendingAutoEatStart && startCooldownTicks <= 0 && startWaitTicks < maxStartWaitTicks) {
            return EatingPauseDecision.PAUSE_PENDING_START;
        }
        return EatingPauseDecision.RESUME_OR_RUN;
    }

    private boolean handleEatingPause() {
        if (eatingStartCooldownTicks > 0)
            eatingStartCooldownTicks--;

        AutoEat autoEat = Modules.get().get(AutoEat.class);
        AutoGap autoGap = Modules.get().get(AutoGap.class);
        boolean autoEatActive = autoEat != null && autoEat.isActive();
        boolean autoEatEating = autoEatActive && autoEat.eating;
        boolean autoGapEating = autoGap != null && autoGap.isActive() && autoGap.isEating();
        boolean invEating = InventoryManager.getInstance().isEating();
        boolean playerUsingFood = mc.player != null && mc.player.isUsingItem()
                && mc.player.getUseItem().has(DataComponents.FOOD);
        boolean activelyEating = autoEatEating || autoGapEating || invEating || playerUsingFood;

        // Only evaluate shouldEat() when not already eating so active slot state is untouched.
        boolean pendingAutoEatStart = !activelyEating && autoEatActive && autoEat.shouldEat();

        EatingPauseDecision decision = evaluateEatingPause(
                pauseWhileEating.get(),
                activelyEating,
                pendingAutoEatStart,
                eatingStartWaitTicks,
                eatingStartCooldownTicks,
                3);

        if (decision == EatingPauseDecision.RESUME_OR_RUN) {
            if (eatingStartWaitTicks > 0) {
                if (pendingAutoEatStart) {
                    eatingStartCooldownTicks = 20;
                }
                eatingStartWaitTicks = 0;
            }
            if (pausedForEating) {
                resumeAfterEatingPause();
            }
            return false;
        }

        if (decision == EatingPauseDecision.PAUSE_PENDING_START) {
            eatingStartWaitTicks++;
        } else {
            eatingStartWaitTicks = 0;
            eatingStartCooldownTicks = 0;
        }

        enterOrTickEatingPause();
        return true;
    }

    private void enterOrTickEatingPause() {
        if (input != null)
            input.stop();
        centeringMotionActive = false;
        lastApproachAxis = null;
        if (mc.options != null)
            mc.options.keyAttack.setDown(false);

        if (!pausedForEating) {
            pausedForEating = true;
            clearDoubleMine(true);
            SwapManager.get().release(this);
            if (mc.player != null && mc.player.containerMenu != mc.player.inventoryMenu) {
                if (!mc.player.containerMenu.getCarried().isEmpty()) {
                    InventoryManager.parkCursor();
                }
                closeScreen();
            }
            ghostStallTicks = 0;
            blockedStallTicks = 0;
        }
    }

    private void resumeAfterEatingPause() {
        pausedForEating = false;
        eatingStartWaitTicks = 0;
        ghostStallTicks = 0;
        blockedStallTicks = 0;
        resetGhostBlockCheck();
        if (mc.player != null) {
            lastProgressX = mc.player.getX();
            lastProgressZ = mc.player.getZ();
        }
    }

    private void beginTickBudget() {
        double mineRate = adaptiveRate.get() ? adaptiveMineRate.get() : blocksPerTick.get();
        double placeRate = adaptiveRate.get() ? adaptivePlaceRate.get() : placementsPerTick.get();
        mineActionsThisTick = Math.max(1, AdaptiveRate.actionsThisTick(mineRate, mineCarry));
        if (packetPlace.enabled()) {
            // Packet mode bursts multiple TNT/seal placements per tick using PlacementPacer
            // (or uncapped up to packet budget in Direct mode) + sustained place limit.
            int pacerLeft = packetPlace.mode() == Mode.Pace
                    ? Math.min(9, PlacementUtils.remainingPlacementPackets(packetPlace.mode()))
                    : Integer.MAX_VALUE;
            int sustainedLeft = sustainedMaxPlaceBps.get() > 0.0
                    ? placeRateLimiter.available(sustainedMaxPlaceBps.get(), System.nanoTime())
                    : Integer.MAX_VALUE;
            placeActionsThisTick = Math.max(1, Math.min(pacerLeft, sustainedLeft));
        } else {
            placeActionsThisTick = Math.max(1, AdaptiveRate.actionsThisTick(placeRate, placeCarry));
        }

        if (!packetBudget.get()) {
            packetCostsThisTick = null;
            minePacketsLeft = Integer.MAX_VALUE;
            return;
        }

        PaketLimiter limiter = Modules.get().get(PaketLimiter.class);
        boolean activeLimiter = limiter != null && limiter.isActive();
        packetCostsThisTick = HighwayBuilderTHM.packetBudgetCosts(
                true,
                packetsPerTick.get(),
                true,
                false,
                mineActionsThisTick,
                placeActionsThisTick,
                type -> activeLimiter && limiter.alwaysBlocks(type));
        minePacketsLeft = packetCostsThisTick.available();
        PacketBudget.Plan plan = PacketBudget.split(
                minePacketsLeft,
                0,
                packetDig.get() ? packetCostsThisTick.dig() : packetCostsThisTick.mine(false),
                packetCostsThisTick.use() + packetCostsThisTick.swing(),
                mineActionsThisTick,
                placeActionsThisTick);
        mineActionsThisTick = Math.max(1, plan.mine());
        if (!packetPlace.enabled()) {
            placeActionsThisTick = Math.max(1, plan.place());
        }
    }

    // =========================================================================
    // Offhand, Pickaxes & Trash Maintenance
    // =========================================================================

    static boolean shouldControlAutoTotem(
            boolean moduleActive,
            boolean offhandTntEnabled,
            boolean manageAutoTotemEnabled,
            boolean emergencyTriggered) {
        return moduleActive && offhandTntEnabled && manageAutoTotemEnabled && !emergencyTriggered;
    }

    static boolean isWithinRadiusFromCenter(
            Vec3 playerCenter,
            double targetX,
            double targetY,
            double targetZ,
            double radiusBlocks) {
        return playerCenter != null
                && radiusBlocks > 0.0
                && playerCenter.distanceToSqr(targetX, targetY, targetZ) <= radiusBlocks * radiusBlocks;
    }

    static boolean shouldTriggerExplodePacket(float blastRadius, double distSq, double radiusBlocks) {
        if (radiusBlocks <= 0.0 || distSq > radiusBlocks * radiusBlocks)
            return false;
        if (blastRadius >= 2.5f)
            return true;
        double smallBlastLimit = Math.min(radiusBlocks, 16.0);
        return distSq <= smallBlastLimit * smallBlastLimit;
    }

    private void syncOffhandAutoTotem() {
        AutoTotem autoTotem = Modules.get().get(AutoTotem.class);
        if (autoTotem == null)
            return;
        boolean wantControl = shouldControlAutoTotem(
                isActive(), offhandTnt.get(), manageAutoTotem.get(), tntEmergencyTriggered);
        if (wantControl) {
            if (autoTotem.isActive()) {
                autoTotem.toggle();
                disabledAutoTotem = true;
            }
        } else if (disabledAutoTotem) {
            if (!autoTotem.isActive()) {
                autoTotem.toggle();
            }
            disabledAutoTotem = false;
        }
    }

    private boolean hasNearbyPrimedTnt(double radiusBlocks) {
        if (mc.level == null || mc.player == null || radiusBlocks <= 0.0)
            return false;
        Vec3 center = mc.player.getBoundingBox().getCenter();
        AABB box = new AABB(center, center).inflate(radiusBlocks);
        for (PrimedTnt tnt : mc.level.getEntitiesOfClass(PrimedTnt.class, box, Entity::isAlive)) {
            if (isWithinRadiusFromCenter(center, tnt.getX(), tnt.getY(), tnt.getZ(), radiusBlocks)) {
                return true;
            }
        }
        return false;
    }

    private boolean checkPrimedTntDanger() {
        if (!stopOnTntIgnition.get())
            return false;
        if (tntEmergencyTriggered)
            return true;
        if (hasNearbyPrimedTnt(tntDangerRadius.get())) {
            triggerTntEmergencyStop("Primed TNT entity detected within danger radius");
            return true;
        }
        return false;
    }

    private void triggerTntEmergencyStop(String reason) {
        if (!isActive() || tntEmergencyTriggered || !stopOnTntIgnition.get())
            return;
        tntEmergencyTriggered = true;

        if (input != null)
            input.stop();
        centeringMotionActive = false;
        lastApproachAxis = null;
        clearDoubleMine(mc.getConnection() != null);
        if (mc.options != null)
            mc.options.keyAttack.setDown(false);
        SwapManager.get().release(this);

        boolean totemEquipped = equipTotemDirectly();

        AutoTotem autoTotem = Modules.get().get(AutoTotem.class);
        if (autoTotem != null && (enableAutoTotemOnTnt.get() || disabledAutoTotem)) {
            disabledAutoTotem = false;
            if (!autoTotem.isActive()) {
                autoTotem.toggle();
            }
        } else {
            disabledAutoTotem = false;
        }

        if (totemEquipped) {
            error("%s — equipped totem, enabled AutoTotem, and disabled TNT-Tunnel.", reason);
        } else {
            error("%s — no totem found in inventory; enabled AutoTotem and disabled TNT-Tunnel.", reason);
        }
        if (isActive()) {
            toggle();
        }
    }

    private boolean equipTotemDirectly() {
        if (mc.player == null || mc.gameMode == null || mc.getConnection() == null)
            return false;
        if (mc.player.getOffhandItem().is(Items.TOTEM_OF_UNDYING))
            return true;
        int totemSlot = findInventorySlot(s -> s.is(Items.TOTEM_OF_UNDYING));
        if (totemSlot == -1)
            return false;

        if (mc.player.isUsingItem() && mc.player.getUsedItemHand() == InteractionHand.OFF_HAND) {
            mc.gameMode.releaseUsingItem(mc.player);
        }
        if (!mc.player.containerMenu.getCarried().isEmpty()) {
            InventoryManager.parkCursor();
        }
        if (mc.player.containerMenu != mc.player.inventoryMenu) {
            closeScreen();
        }
        if (DeepSwapManager.get().swapIntoOffhand(totemSlot))
            return true;
        if (mc.player.containerMenu == mc.player.inventoryMenu && mc.player.containerMenu.getCarried().isEmpty()) {
            mc.gameMode.handleContainerInput(
                    mc.player.inventoryMenu.containerId,
                    SlotUtils.indexToId(totemSlot),
                    40,
                    ContainerInput.SWAP,
                    mc.player);
            if (mc.player.getOffhandItem().is(Items.TOTEM_OF_UNDYING))
                return true;
        }
        InvUtils.move().from(totemSlot).toOffhand();
        return mc.player.getOffhandItem().is(Items.TOTEM_OF_UNDYING);
    }

    private void maintainOffhandItem() {
        if (tntEmergencyTriggered)
            return;
        if (offhandTnt.get() && manageAutoTotem.get()) {
            syncOffhandAutoTotem();
        }
        if (!offhandTnt.get())
            return;
        if (mc.player.containerMenu != mc.player.inventoryMenu || !mc.player.containerMenu.getCarried().isEmpty())
            return;

        AutoTotem autoTotem = Modules.get().get(AutoTotem.class);
        if (!manageAutoTotem.get() && autoTotem != null && autoTotem.isLocked())
            return;

        float totalHp = mc.player.getHealth() + mc.player.getAbsorptionAmount();
        float effectiveHp = totalHp - PlayerUtils.possibleHealthReductions(true, true);
        if (effectiveHp <= totemHealth.get() || hasNearbyPrimedTnt(tntDangerRadius.get())) {
            if (!mc.player.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) {
                equipTotemDirectly();
            }
            return;
        }

        if (InventoryManager.clickBudget(1) == 0)
            return;

        if (moduleState == ModuleState.TUNNEL || moduleState == ModuleState.APPROACH) {
            ItemStack off = mc.player.getOffhandItem();
            int looseTnt = countItem(s -> s.is(Items.TNT));
            if (looseTnt > 0 && (!off.is(Items.TNT) || (off.getCount() <= 16 && looseTnt > off.getCount()))) {
                int bestSlot = -1;
                int bestCount = off.is(Items.TNT) ? off.getCount() : 0;
                for (int i = 0; i < 36; i++) {
                    ItemStack s = mc.player.getInventory().getItem(i);
                    if (s.is(Items.TNT) && s.getCount() > bestCount) {
                        bestCount = s.getCount();
                        bestSlot = i;
                    }
                }
                if (bestSlot != -1)
                    DeepSwapManager.get().swapIntoOffhand(bestSlot);
            }
        }
    }

    private boolean checkNeedRestock() {
        int tntCount = countItem(s -> s.is(Items.TNT));
        boolean lowTnt = tntCount == 0 || tntCount < tntRestockThreshold.get();
        if (lowTnt && hasPotentialTntRestockSource()) {
            startRestock(RestockKind.TNT);
            return true;
        }

        if (tntCount == 0 && !hasPotentialTntRestockSource()) {
            outOfTntStop("Out of TNT and no TNT shulker/Ender Chest source remains.");
            return true;
        }

        if (pickaxeRestock.get()) {
            int healthyPicks = countHealthyPickaxes();
            if (healthyPicks <= savePickaxes.get() && hasPotentialPickaxeRestockSource()) {
                startRestock(RestockKind.PICKAXE);
                return true;
            }
        }
        return false;
    }

    private boolean hasPotentialTntRestockSource() {
        return hasRestockSource(this::containsTnt);
    }

    private boolean hasPotentialPickaxeRestockSource() {
        return hasRestockSource(this::containsHealthyPickaxe);
    }

    private boolean hasRestockSource(Predicate<ItemStack> shulkerFilter) {
        if (searchShulkers.get() && findInventorySlot(shulkerFilter) != -1)
            return true;
        return searchEnderChest.get() && !restockEnderChestExhausted
                && countItem(s -> s.is(Items.ENDER_CHEST)) > 0;
    }

    private void outOfTntStop(String message) {
        input.stop();
        error(message);
        if (disconnectOutOfTnt.get() && mc.getConnection() != null) {
            mc.getConnection().getConnection().disconnect(Component.literal(message));
        }
        if (isActive())
            toggle();
    }

    private int countHealthyPickaxes() {
        int count = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack s = mc.player.getInventory().getItem(i);
            if (isHealthyPickaxe(s))
                count++;
        }
        return count;
    }

    private boolean isHealthyPickaxe(ItemStack stack) {
        if (!isPickaxeStack(stack))
            return false;
        if (!dontBreakTools.get())
            return true;
        int remaining = stack.getMaxDamage() - stack.getDamageValue();
        double minDur = stack.getMaxDamage() * (breakDurabilityPct.get() / 100.0);
        return remaining > minDur;
    }

    private boolean containsTnt(ItemStack shulker) {
        return countInShulker(shulker, s -> s.is(Items.TNT), false) > 0;
    }

    private boolean containsHealthyPickaxe(ItemStack shulker) {
        return countInShulker(shulker, this::isHealthyPickaxe, false) > 0;
    }

    static List<Integer> selectTrashSlotsToThrow(
            int slotCount,
            IntFunction<ItemStack> slotReader,
            boolean ejectEmptyShulkersEnabled,
            boolean includeRegularTrash,
            int keepFillStacks,
            Predicate<Item> isFillItem,
            Predicate<Item> isPreservedItem) {
        List<Integer> emptyShulkers = new ArrayList<>();
        List<Integer> fillSlots = new ArrayList<>();
        List<Integer> otherTrash = new ArrayList<>();

        for (int i = 0; i < slotCount; i++) {
            ItemStack stack = slotReader.apply(i);
            if (stack == null || stack.isEmpty())
                continue;
            if (isShulkerItem(stack.getItem())) {
                if (ejectEmptyShulkersEnabled && isEmptyShulkerStack(stack)) {
                    emptyShulkers.add(i);
                }
                continue;
            }
            if (!includeRegularTrash || isProtectedInventoryItem(stack, ejectEmptyShulkersEnabled, isPreservedItem))
                continue;
            Item item = stack.getItem();
            if (isFillItem.test(item)) {
                fillSlots.add(i);
            } else {
                otherTrash.add(i);
            }
        }

        List<Integer> result = new ArrayList<>(emptyShulkers);
        if (!includeRegularTrash)
            return result;

        result.addAll(otherTrash);
        int keepLimit = Math.max(0, keepFillStacks);
        if (fillSlots.size() > keepLimit) {
            // Keep the fullest stacks (up to keepFillStacks) and throw extra/partial
            // stacks behind.
            fillSlots.sort((a, b) -> Integer.compare(
                    slotReader.apply(b).getCount(),
                    slotReader.apply(a).getCount()));
            for (int idx = keepLimit; idx < fillSlots.size(); idx++) {
                result.add(fillSlots.get(idx));
            }
        }
        return result;
    }

    private List<Integer> findEmptyShulkerSlots() {
        return findTrashSlotsToThrow(false);
    }

    private List<Integer> findTrashSlotsToThrow() {
        return findTrashSlotsToThrow(dropExcessTrash.get());
    }

    private List<Integer> findTrashSlotsToThrow(boolean includeRegularTrash) {
        return selectTrashSlotsToThrow(
                36,
                slot -> mc.player.getInventory().getItem(slot),
                ejectEmptyShulkers.get(),
                includeRegularTrash,
                keepNetherrackStacks.get(),
                this::isLavaFillItem,
                item -> preserveItems.get().contains(item));
    }

    private boolean shouldTriggerTrashThrow() {
        if (throwCooldownTicks > 0)
            return false;
        int empty = countEmptyMainInventorySlots();
        boolean hasEmptyShulkers = !findEmptyShulkerSlots().isEmpty();
        boolean needsLowSlotTrash = dropExcessTrash.get() && empty < minEmptySlots.get()
                && !findTrashSlotsToThrow(true).isEmpty();
        if (!hasEmptyShulkers && !needsLowSlotTrash)
            return false;
        // Avoid throwing into a solid wall on the very first block before any tunnel is
        // open behind.
        return empty <= 1 || cursor.segmentIndex() > 0 || cursor.stepOffset() >= 2;
    }

    private void startThrowTrash(ModuleState returnState) {
        boolean includeRegularTrash = dropExcessTrash.get()
                && (returnState == ModuleState.RESTOCK || countEmptyMainInventorySlots() < minEmptySlots.get());
        startThrowTrash(returnState, includeRegularTrash);
    }

    private void startThrowTrash(ModuleState returnState, boolean includeRegularTrash) {
        input.stop();
        clearDoubleMine(true);
        throwReturnState = returnState;
        throwIncludeRegularTrash = includeRegularTrash;
        throwDir = resolveBackwardThrowDirection();
        throwStep = 0;
        throwDelayTicks = 0;
        throwWaitTicks = 0;
        skippedTrashSlots.clear();
        resetFailedTrashRetry();
        moduleState = ModuleState.THROW_TRASH;
    }

    private void resetFailedTrashRetry() {
        failedTrashSlot = -1;
        failedTrashStack = ItemStack.EMPTY;
        failedTrashRetries = 0;
    }

    private Direction resolveBackwardThrowDirection() {
        List<Segment> path = getOrBuildPath();
        if (path.isEmpty())
            return mc.player.getDirection().getOpposite();
        Segment seg = path.get(Math.min(cursor.segmentIndex(), path.size() - 1));
        if (cursor.stepOffset() < 2 && cursor.segmentIndex() > 0) {
            return path.get(cursor.segmentIndex() - 1).direction().getOpposite();
        }
        return seg.direction().getOpposite();
    }

    private void tickThrowTrash() {
        input.stop();
        if (mc.player.containerMenu != mc.player.inventoryMenu || !mc.player.containerMenu.getCarried().isEmpty()) {
            InventoryManager.parkCursor();
            throwDelayTicks = Math.max(1, inventoryDelay.get());
            return;
        }

        float oppYaw = directionYaw(throwDir);
        float pitch = -25.0f;
        mc.player.setYRot(oppYaw);
        mc.player.setXRot(pitch);

        if (throwStep == 0) {
            if (mc.getConnection() != null) {
                mc.getConnection().send(new ServerboundMovePlayerPacket.Rot(
                        oppYaw, pitch, mc.player.onGround(), mc.player.horizontalCollision));
            }
            throwStep = 1;
            throwDelayTicks = 1;
            return;
        }

        if (throwStep == 1) {
            if (throwDelayTicks > 0) {
                throwDelayTicks--;
                return;
            }

            List<Integer> queue = new ArrayList<>();
            for (int slot : findTrashSlotsToThrow(throwIncludeRegularTrash)) {
                if (!skippedTrashSlots.contains(slot))
                    queue.add(slot);
            }

            int dropped = 0;
            for (int slot : queue) {
                if (dropped >= 2)
                    break;
                if (InventoryManager.clickBudget(1) == 0) {
                    throwDelayTicks = 1;
                    return;
                }
                ItemStack beforeDrop = mc.player.getInventory().getItem(slot);
                if (beforeDrop.isEmpty())
                    continue;
                ItemStack snapshot = beforeDrop.copy();

                if (mc.getConnection() != null) {
                    // Flush rotation packet right before dropping so the server throws backward
                    // cleanly.
                    mc.getConnection().send(new ServerboundMovePlayerPacket.Rot(
                            oppYaw, pitch, mc.player.onGround(), mc.player.horizontalCollision));
                }
                InvUtils.drop().slot(slot);

                ItemStack afterDrop = mc.player.getInventory().getItem(slot);
                if (afterDrop.getCount() == snapshot.getCount()
                        && ItemStack.isSameItemSameComponents(snapshot, afterDrop)) {
                    if (failedTrashSlot == slot && ItemStack.isSameItemSameComponents(failedTrashStack, snapshot)
                            && failedTrashStack.getCount() == snapshot.getCount()) {
                        failedTrashRetries++;
                    } else {
                        failedTrashSlot = slot;
                        failedTrashStack = snapshot;
                        failedTrashRetries = 1;
                    }
                    if (failedTrashRetries >= 3) {
                        skippedTrashSlots.add(slot);
                        resetFailedTrashRetry();
                    }
                    throwDelayTicks = Math.max(1, inventoryDelay.get());
                    return;
                }

                resetFailedTrashRetry();
                dropped++;
            }

            if (dropped > 0 && queue.size() > dropped) {
                throwDelayTicks = Math.max(1, inventoryDelay.get());
                return;
            }

            throwStep = 2;
            throwWaitTicks = 16;
            return;
        }

        if (throwWaitTicks > 0) {
            throwWaitTicks--;
            return;
        }

        List<Segment> path = getOrBuildPath();
        if (!path.isEmpty()) {
            Segment seg = path.get(Math.min(cursor.segmentIndex(), path.size() - 1));
            mc.player.setYRot(directionYaw(seg.direction()));
            mc.player.setXRot(20.0f);
        }
        throwCooldownTicks = 60;
        resetGhostBlockCheck();
        moduleState = throwReturnState;
    }

    static boolean isPickaxeStack(ItemStack stack) {
        if (stack == null || stack.isEmpty())
            return false;
        if (stack.is(ItemTags.PICKAXES))
            return true;
        Item item = stack.getItem();
        return item == Items.NETHERITE_PICKAXE || item == Items.DIAMOND_PICKAXE
                || item == Items.IRON_PICKAXE || item == Items.GOLDEN_PICKAXE
                || item == Items.STONE_PICKAXE || item == Items.WOODEN_PICKAXE;
    }

    static boolean isShulkerItem(Item item) {
        return item instanceof BlockItem bi && bi.getBlock() instanceof ShulkerBoxBlock;
    }

    static boolean isEmptyShulkerStack(ItemStack stack) {
        return stack != null
                && !stack.isEmpty()
                && isShulkerItem(stack.getItem())
                && THMUtils.getContainerContents(stack).isEmpty();
    }

    static boolean isProtectedInventoryItem(
            ItemStack stack,
            boolean ejectEmptyShulkersEnabled,
            Predicate<Item> isPreservedItem) {
        if (stack == null || stack.isEmpty())
            return false;
        Item item = stack.getItem();
        if (isShulkerItem(item)) {
            return !ejectEmptyShulkersEnabled || !THMUtils.getContainerContents(stack).isEmpty();
        }
        return item == Items.TNT || item == Items.ENDER_CHEST || item == Items.ANCIENT_DEBRIS
                || item == Items.NETHERITE_SCRAP || item == Items.TOTEM_OF_UNDYING
                || item == Items.ENCHANTED_GOLDEN_APPLE || item == Items.GOLDEN_APPLE
                || item == Items.EXPERIENCE_BOTTLE || item == Items.ELYTRA
                || isPickaxeStack(stack)
                || (isPreservedItem != null && isPreservedItem.test(item));
    }

    static boolean isContainerInventoryEmpty(Container container) {
        if (container == null)
            return false;
        for (int i = 0; i < container.getContainerSize(); i++) {
            if (!container.getItem(i).isEmpty())
                return false;
        }
        return true;
    }

    static boolean shouldIgnoreRestockPickupDrop(ItemStack dropStack, boolean ejectEmptyShulkersEnabled,
            boolean restockUsingEnderChest, boolean restockEmptiedShulker) {
        return ejectEmptyShulkersEnabled
                && !restockUsingEnderChest
                && restockEmptiedShulker
                && isEmptyShulkerStack(dropStack);
    }

    private boolean isProtectedItem(ItemStack stack) {
        return isProtectedInventoryItem(stack, ejectEmptyShulkers.get(), item -> preserveItems.get().contains(item));
    }

    private boolean isLavaFillItem(Item item) {
        if (!(item instanceof BlockItem bi))
            return false;
        return lavaFillBlocks.get().contains(bi.getBlock());
    }

    // =========================================================================
    // Approach & Main Tunnel Loop
    // =========================================================================

    private void tickApproach() {
        List<Segment> path = getOrBuildPath();
        Segment seg = path.get(cursor.segmentIndex());
        BlockPos goal = seg.tileAt(cursor.stepOffset());
        approachTargetFloor = goal;

        Vec3 feet = mc.player.position();
        double targetX = goal.getX() + 0.5;
        double targetY = goal.getY() + 1.0;
        double targetZ = goal.getZ() + 0.5;

        double dx = targetX - feet.x;
        double dy = targetY - feet.y;
        double dz = targetZ - feet.z;

        double horizDist = Math.hypot(dx, dz);
        if (horizDist <= 0.22 && Math.abs(dy) <= 0.30) {
            centeringMotionActive = false;
            input.stop();
            mc.player.setSprinting(false);
            if (!mc.player.onGround()) {
                return;
            }
            lastApproachAxis = null;
            resetGhostBlockCheck();
            lastProgressX = mc.player.getX();
            lastProgressZ = mc.player.getZ();
            moduleState = ModuleState.TUNNEL;
            return;
        }

        // Within 0.9 blocks on the same Y level with clear tile: steer smoothly straight to center on ground.
        if (mc.player.onGround() && Math.abs(dy) <= 0.25 && horizDist <= 0.9
                && isPassableAir(goal.above()) && isPassableAir(goal.above(2))
                && !mc.level.getBlockState(goal).canBeReplaced()) {
            float approachYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
            mc.player.setYRot(approachYaw);
            mc.player.setXRot(20.0f);
            steerTowardExactCenter(targetX, targetZ);
            return;
        }

        // Dig a direct 1x2 + floor safe corridor toward goal without oscillating between X/Z axes.
        Direction moveDir = selectStableApproachDirection(dx, dz, lastApproachAxis);
        lastApproachAxis = moveDir.getAxis();

        BlockPos curFloor = mc.player.blockPosition().below();
        BlockPos stepAhead = curFloor.equals(goal) ? curFloor : curFloor.relative(moveDir);
        int stepTargetY = curFloor.getY();
        boolean steppingUp = dy > 0.55;
        boolean steppingDown = dy < -0.55;
        if (steppingUp)
            stepTargetY++;
        else if (steppingDown)
            stepTargetY--;

        BlockPos targetTile = new BlockPos(stepAhead.getX(), stepTargetY, stepAhead.getZ());
        List<BlockPos> airClear = steppingUp
                ? List.of(curFloor.above(3), targetTile.above(), targetTile.above(2), targetTile.above(3))
                : List.of(targetTile.above(), targetTile.above(2), targetTile.above(3));

        boolean sealed = sealLavaAndFire(
                List.of(targetTile, targetTile.below(), targetTile.above(), targetTile.above(2)));
        boolean mined = minePositions(airClear, true);
        ensureSolidSupportFloor(targetTile);

        boolean headroomClear = isPassableAir(targetTile.above()) && isPassableAir(targetTile.above(2))
                && (!steppingDown || isPassableAir(targetTile.above(3)))
                && (!steppingUp || isPassableAir(curFloor.above(3)));
        boolean canStep = sealed && !mined && headroomClear
                && !mc.level.getBlockState(targetTile).canBeReplaced();

        mc.player.setYRot(directionYaw(moveDir));
        mc.player.setXRot(20.0f);
        if (steppingDown && !mc.player.onGround() && mc.player.getDeltaMovement().y < -0.05) {
            centeringMotionActive = false;
            input.stop();
            mc.player.setSprinting(false);
            return;
        }
        if (canStep) {
            boolean sprinting = shouldSprintForward()
                    && shouldSprintDuringApproach(horizDist, dy, mc.player.onGround());
            input.setState(true, false, false, false, steppingUp && mc.player.onGround(), false, sprinting);
            mc.player.setSprinting(
                    sprinting && (!mc.player.horizontalCollision || mc.player.minorHorizontalCollision));
        } else if (Math.abs(dx) <= 0.35 && Math.abs(dz) <= 0.35 && dy > 0.55) {
            // Directly below vertical goal: jump + place netherrack underneath.
            input.setState(false, false, false, false, true, false, false);
            placeFillBlock(mc.player.blockPosition());
        } else {
            input.stop();
        }
    }

    private void tickTunnel() {
        List<Segment> path = getOrBuildPath();
        if (cursor.segmentIndex() >= path.size()) {
            completeRegion();
            return;
        }

        Segment seg = path.get(cursor.segmentIndex());
        BlockPos currentTile = seg.tileAt(cursor.stepOffset());

        // Emergency floor protection if player fell slightly below expected floor+1.
        if (!seg.type().isVerticalTransition()
                && (mc.player.getY() < currentTile.getY() + 0.85
                    || (mc.player.getY() < currentTile.getY() + 0.99
                        && mc.level.getBlockState(currentTile).canBeReplaced()
                        && mc.player.getBoundingBox().intersects(new AABB(currentTile))))) {
            input.setState(false, false, false, false, true, false, false);
            placeTntOrSupport(currentTile);
            return;
        }

        // Collect protected positions across the active slices so we never break our
        // own TNT or support.
        protectedTntSet.clear();
        protectedSupportSet.clear();
        openAirSliceCache.clear();
        renderMineSet.clear();
        renderTntSet.clear();
        renderLavaSet.clear();
        sliceRankMap.clear();
        sliceRankMap.defaultReturnValue(Integer.MAX_VALUE);

        int mineLimit = mineLookahead.get();
        int placeLimit = placeLookahead.get();
        int window = Math.max(mineLimit, placeLimit) + 1;
        List<BlockPos> sliceTiles = TntTunnelPlanner.upcomingTiles(path, cursor, window);
        BlockPos behindTile = resolveBehindTile(path, seg);
        Segment behindSeg = resolveBehindSegment(path, seg);
        if (behindTile != null && behindSeg != null) {
            CrossSection fullBehind = TntTunnelPlanner.crossSectionFor(behindTile, behindSeg.direction(),
                    tunnelShape.get(), behindSeg.type());
            if (!behindSeg.type().isVerticalTransition()) {
                for (BlockPos p : fullBehind.tntFloor()) {
                    if (mc.level.getBlockState(p).is(Blocks.TNT))
                        protectedTntSet.add(p.asLong());
                }
                for (BlockPos p : effectiveCrossSection(behindTile, behindSeg).tntFloor()) {
                    protectedTntSet.add(p.asLong());
                }
            } else {
                protectedSupportSet.add(behindTile.asLong());
            }
        }

        List<BlockPos> fireQueue = new ArrayList<>();
        List<BlockPos> lavaQueue = new ArrayList<>();
        List<BlockPos> nearMineQueue = new ArrayList<>();
        List<BlockPos> farMineQueue = new ArrayList<>();
        List<BlockPos> nearTntQueue = new ArrayList<>();
        List<BlockPos> farTntQueue = new ArrayList<>();
        List<BlockPos> supportQueue = new ArrayList<>();

        // Behind repair (only missing TNT / lava / obstruction, never mine placed TNT).
        if (checkBehind.get() && behindTile != null && behindSeg != null && !behindSeg.type().isVerticalTransition()) {
            CrossSection behindCs = effectiveCrossSection(behindTile, behindSeg);
            collectSliceTasks(behindCs, behindSeg.type(), 1, true, true, true, fireQueue, lavaQueue, nearMineQueue,
                    nearTntQueue, supportQueue);
        }

        for (int i = 0; i < sliceTiles.size(); i++) {
            BlockPos tile = sliceTiles.get(i);
            Segment tileSeg = findSegmentForTile(path, cursor.segmentIndex(), tile, seg);
            CrossSection baseCs = TntTunnelPlanner.crossSectionFor(tile, tileSeg.direction(), tunnelShape.get(),
                    tileSeg.type());
            CrossSection cs = effectiveCrossSection(tile, tileSeg);
            if (!tileSeg.type().isVerticalTransition()) {
                for (BlockPos p : baseCs.tntFloor()) {
                    if (mc.level.getBlockState(p).is(Blocks.TNT))
                        protectedTntSet.add(p.asLong());
                }
                for (BlockPos p : cs.tntFloor())
                    protectedTntSet.add(p.asLong());
            } else {
                protectedSupportSet.add(tile.asLong());
            }
            boolean urgentSlice = i <= 2;
            int sliceOrder = i == 0 ? 0 : i + 1;
            collectSliceTasks(
                    cs, tileSeg.type(), sliceOrder, false, i <= mineLimit, i <= placeLimit,
                    fireQueue, lavaQueue,
                    urgentSlice ? nearMineQueue : farMineQueue,
                    urgentSlice ? nearTntQueue : farTntQueue,
                    supportQueue);
        }

        // Order all breaking, sealing, and TNT placements strictly closest-slice-first,
        // then closest block to player's eyes within each slice.
        Vec3 eyePos = mc.player.getEyePosition();
        fireQueue = dedupAndSortClosestFirst(fireQueue, eyePos, sliceRankMap);
        lavaQueue = dedupAndSortClosestFirst(lavaQueue, eyePos, sliceRankMap);
        nearMineQueue = dedupAndSortClosestFirst(nearMineQueue, eyePos, sliceRankMap);
        farMineQueue = dedupAndSortClosestFirst(farMineQueue, eyePos, sliceRankMap);
        nearTntQueue = dedupAndSortClosestFirst(nearTntQueue, eyePos, sliceRankMap);
        farTntQueue = dedupAndSortClosestFirst(farTntQueue, eyePos, sliceRankMap);
        supportQueue = dedupAndSortClosestFirst(supportQueue, eyePos, sliceRankMap);

        for (BlockPos p : nearMineQueue)
            renderMineSet.add(p.asLong());
        for (BlockPos p : farMineQueue)
            renderMineSet.add(p.asLong());
        for (BlockPos p : nearTntQueue)
            renderTntSet.add(p.asLong());
        for (BlockPos p : farTntQueue)
            renderTntSet.add(p.asLong());
        for (BlockPos p : lavaQueue)
            renderLavaSet.add(p.asLong());

        // Prioritize Fire -> Lava Seal -> Urgent Mine (behind..+2).
        if (extinguishFire.get() && !fireQueue.isEmpty()) {
            extinguishFireTargets(fireQueue);
        }

        if (autoFillLava.get() && !lavaQueue.isEmpty()) {
            fillLavaTargets(lavaQueue);
        }

        boolean offhandReady = mc.player.getOffhandItem().is(Items.TNT);
        mineWorkInPriorityOrder(offhandReady, nearMineQueue, farMineQueue, supportQueue, nearTntQueue, farTntQueue);

        tickGhostBlockCheck(path, seg);
        advanceMovementAlongPath(path, seg, currentTile);
    }

    private void mineWorkInPriorityOrder(
            boolean offhandReady,
            List<BlockPos> nearMineQueue,
            List<BlockPos> farMineQueue,
            List<BlockPos> supportQueue,
            List<BlockPos> nearTntQueue,
            List<BlockPos> farTntQueue) {
        yieldNormalMiningForUrgentNear(nearMineQueue);
        if (normalMining == null && !nearMineQueue.isEmpty()) {
            minePositions(nearMineQueue, false, true);
        }

        if (offhandReady) {
            // With TNT in offhand (0 swap packets), place all already-air TNT ahead before
            // spending remaining packet budget on far lookahead mining in the same tick.
            if (!supportQueue.isEmpty()) {
                placeSupportTargets(supportQueue);
            }
            if (!nearTntQueue.isEmpty()) {
                placeTntTargets(nearTntQueue);
            }
            if (!farTntQueue.isEmpty()) {
                placeTntTargets(farTntQueue);
            }
        }

        boolean nearStillBlocking = hasUnbrokenNonPendingTarget(nearMineQueue);
        if (normalMining == null && !farMineQueue.isEmpty() && firstReadyInstamine(nearMineQueue) == null) {
            minePositions(farMineQueue, false, true);
        }

        if (normalMining == null && hasStubbornTarget(nearMineQueue)) {
            minePositions(nearMineQueue, false, false);
        }

        if (doubleMine.get() && (!nearMineQueue.isEmpty() || (!nearStillBlocking && !farMineQueue.isEmpty()))) {
            List<BlockPos> combinedMine = new ArrayList<>(
                    nearMineQueue.size() + (nearStillBlocking ? 0 : farMineQueue.size()));
            combinedMine.addAll(nearMineQueue);
            if (!nearStillBlocking) {
                combinedMine.addAll(farMineQueue);
            }
            if (!combinedMine.isEmpty()) {
                runDoubleMine(combinedMine);
            }
        }

        if (normalMining == null) {
            if (!nearMineQueue.isEmpty()) {
                minePositions(nearMineQueue, false, false);
            }
            if (!nearStillBlocking && packetMining == null && !farMineQueue.isEmpty()) {
                minePositions(farMineQueue, false, false);
            }
        }

        if (!offhandReady) {
            if (!supportQueue.isEmpty()) {
                placeSupportTargets(supportQueue);
            }
            if (!nearTntQueue.isEmpty() || !farTntQueue.isEmpty()) {
                // Preserve the held pickaxe while holding an active non-instamine break when
                // offhand TNT is not active.
                boolean skipForHotbarSwap = !offhandTnt.get() && (normalMining != null || packetMining != null);
                if (!skipForHotbarSwap) {
                    if (!nearTntQueue.isEmpty())
                        placeTntTargets(nearTntQueue);
                    if (!farTntQueue.isEmpty())
                        placeTntTargets(farTntQueue);
                }
            }
        }
    }

    private void collectSliceTasks(
        CrossSection cs,
        SegmentType segType,
        int sliceOrder,
        boolean behindOnly,
        boolean collectMine,
        boolean collectPlace,
        List<BlockPos> fireQueue,
        List<BlockPos> lavaQueue,
        List<BlockPos> mineQueue,
        List<BlockPos> tntPlaceQueue,
        List<BlockPos> supportQueue
    ) {
        if (extinguishFire.get() && collectMine) {
            for (BlockPos p : cs.lavaShell()) {
                BlockState s = mc.level.getBlockState(p);
                if ((s.is(Blocks.FIRE) || s.is(Blocks.SOUL_FIRE)) && isWithinMineRange(p)) {
                    addRankedTarget(fireQueue, p, sliceOrder);
                }
            }
        }
        if (collectPlace && autoFillLava.get()) {
            for (BlockPos p : cs.lavaShell()) {
                if (isFluidLavaOrWater(p) && isWithinPlaceRange(p)) addRankedTarget(lavaQueue, p, sliceOrder);
            }
        }

        for (BlockPos p : cs.headroomAir()) {
            BlockState s = mc.level.getBlockState(p);
            if (collectMine && (s.is(Blocks.FIRE) || s.is(Blocks.SOUL_FIRE)) && isWithinMineRange(p)) {
                addRankedTarget(fireQueue, p, sliceOrder);
            } else if (collectPlace && !s.getFluidState().isEmpty() && autoFillLava.get() && isWithinPlaceRange(p)) {
                addRankedTarget(lavaQueue, p, sliceOrder);
            } else if (collectMine && !s.isAir() && (!s.canBeReplaced() || !isPassableAir(p)) && isWithinMineRange(p)) {
                addRankedTarget(mineQueue, p, sliceOrder);
            }
        }

        for (BlockPos p : cs.tntFloor()) {
            BlockState s = mc.level.getBlockState(p);
            boolean wantsTnt = !segType.isVerticalTransition();
            if (wantsTnt && s.is(Blocks.TNT)) continue;
            if (!wantsTnt && !s.canBeReplaced() && s.getFluidState().isEmpty()) continue;

            if (collectPlace && !s.getFluidState().isEmpty() && autoFillLava.get() && isWithinPlaceRange(p)) {
                addRankedTarget(lavaQueue, p, sliceOrder);
            } else if (collectMine && (s.is(Blocks.FIRE) || s.is(Blocks.SOUL_FIRE)) && isWithinMineRange(p)) {
                addRankedTarget(fireQueue, p, sliceOrder);
            } else if (collectMine && !s.isAir() && (!s.canBeReplaced() || !isPassableAir(p)) && isWithinMineRange(p)) {
                addRankedTarget(mineQueue, p, sliceOrder);
            } else if (collectPlace && s.canBeReplaced() && isWithinPlaceRange(p)) {
                if (wantsTnt) addRankedTarget(tntPlaceQueue, p, sliceOrder);
                else addRankedTarget(supportQueue, p, sliceOrder);
            }
        }
    }

    private void addRankedTarget(List<BlockPos> queue, BlockPos pos, int sliceOrder) {
        queue.add(pos);
        long key = pos.asLong();
        if (sliceOrder < sliceRankMap.get(key)) {
            sliceRankMap.put(key, sliceOrder);
        }
    }

    private static List<BlockPos> dedupAndSortClosestFirst(
            List<BlockPos> raw, Vec3 origin, Long2IntOpenHashMap sliceRank) {
        if (raw.size() <= 1)
            return raw;
        List<BlockPos> dedup = new ArrayList<>(new LinkedHashSet<>(raw));
        dedup.sort(Comparator
                .comparingInt((BlockPos p) -> sliceRank.get(p.asLong()))
                .thenComparingDouble(p -> p.distToCenterSqr(origin.x, origin.y, origin.z)));
        return dedup;
    }

    private void advanceMovementAlongPath(List<Segment> path, Segment seg, BlockPos currentTile) {
        // Vertical transition steps
        if (seg.type() == SegmentType.VERTICAL) {
            handleVerticalSegmentMovement(path, seg, currentTile);
            return;
        }

        if (cursor.stepOffset() >= seg.steps()) {
            // Reached end vertex of current segment: ensure slice is ready, landed on stairs/vertical, and tapered cleanly.
            BlockPos endTile = seg.end();
            boolean endReady = isSliceReadyForWalk(endTile, seg);
            boolean landedOnEnd = !seg.type().isVerticalTransition()
                    || (mc.player.onGround() && Math.abs(mc.player.getY() - (endTile.getY() + 1.0)) <= 0.30);
            double errX = mc.player.getX() - (endTile.getX() + 0.5);
            double errZ = mc.player.getZ() - (endTile.getZ() + 0.5);

            if (!endReady || !landedOnEnd || errX * errX + errZ * errZ > 0.18 * 0.18) {
                mc.player.setYRot(directionYaw(seg.direction()));
                mc.player.setXRot(20.0f);
                if (endReady && landedOnEnd && mc.player.onGround()) {
                    steerTowardExactCenter(endTile.getX() + 0.5, endTile.getZ() + 0.5);
                } else {
                    centeringMotionActive = false;
                    input.stop();
                    mc.player.setSprinting(false);
                }
                return;
            }

            if (cursor.segmentIndex() + 1 >= path.size()) {
                completeRegion();
                return;
            }
            centeringMotionActive = false;
            cursor = new PathCursor(cursor.segmentIndex() + 1, 0);
            Segment nextSeg = path.get(cursor.segmentIndex());
            mc.player.setYRot(directionYaw(nextSeg.direction()));
            ghostStallTicks = 0;
            lastProgressX = mc.player.getX();
            lastProgressZ = mc.player.getZ();
            input.stop();
            return;
        }

        BlockPos nextTile = seg.tileAt(cursor.stepOffset() + 1);
        Segment nextSliceSeg = seg;
        Vec3 dirVec = Vec3.atLowerCornerOf(seg.direction().getUnitVec3i());
        double along = (mc.player.getX() - (currentTile.getX() + 0.5)) * dirVec.x
                + (mc.player.getZ() - (currentTile.getZ() + 0.5)) * dirVec.z;

        boolean isVerticalTrans = seg.type().isVerticalTransition();
        boolean descendingStair = seg.type() == SegmentType.STAIRCASE && nextTile.getY() < currentTile.getY();
        boolean ghostHold = checkBehind.get() && ghostBlockCheck.get() && !isVerticalTrans
                && isBehindGhostHold(path, along);
        double stepAllowance = Math.min(0.45, Math.max(0.15, moveSpeed.get() / 20.0));
        boolean nextTileNeededNow = descendingStair || along >= 0.20 - stepAllowance;
        boolean canWalkNext = isSliceReadyToEnter(currentTile, seg)
                && (!nextTileNeededNow || isSliceReadyToEnter(nextTile, nextSliceSeg))
                && (!checkBehind.get() || isBehindClean(path, seg))
                && !ghostHold;

        mc.player.setYRot(directionYaw(seg.direction()));
        mc.player.setXRot(20.0f);

        if (!canWalkNext) {
            input.stop();
            ghostStallTicks = 0;
            lastProgressX = mc.player.getX();
            lastProgressZ = mc.player.getZ();
            recoverFromBlockedStall(path, seg, currentTile, nextTile);
            return;
        }
        blockedStallTicks = 0;

        if (descendingStair && !mc.player.onGround() && along >= 0.30) {
            // Dropped off current stair step; let vanilla gravity land cleanly onto nextTile without overshooting.
            centeringMotionActive = false;
            input.stop();
            mc.player.setSprinting(false);
            ghostStallTicks = 0;
            lastProgressX = mc.player.getX();
            lastProgressZ = mc.player.getZ();
        } else {
            boolean needJump = seg.type() == SegmentType.STAIRCASE
                    && seg.end().getY() > seg.start().getY()
                    && nextTile.getY() > mc.player.blockPosition().below().getY()
                    && mc.player.onGround();

            boolean sprinting = !isVerticalTrans && shouldSprintForward();
            input.setState(true, false, false, false, needJump, false, sprinting);
            mc.player.setSprinting(
                    sprinting && (!mc.player.horizontalCollision || mc.player.minorHorizontalCollision));
            if (mc.player.onGround()) {
                applyLateralDriftCorrection(seg, currentTile);
            }

            double moved = Math.hypot(mc.player.getX() - lastProgressX, mc.player.getZ() - lastProgressZ);
            lastProgressX = mc.player.getX();
            lastProgressZ = mc.player.getZ();
            if (moved < 0.02) {
                if (++ghostStallTicks >= 4 && stallGhostProbe.get() && PacketPlaceTracker.inertHand() != null) {
                    ghostStallTicks = 0;
                    BlockPos aheadTile = nextTile.relative(seg.direction());
                    List<BlockPos> probes = List.of(
                            currentTile.above(), currentTile.above(2),
                            nextTile, nextTile.above(), nextTile.above(2),
                            aheadTile.above(), aheadTile.above(2));
                    PacketPlaceTracker.sendProbes(probes);
                }
            } else {
                ghostStallTicks = 0;
            }
        }

        // Advance stepOffset as player passes midpoint toward nextTile (require ground contact on stair steps).
        if (along >= 0.5
                && (!isVerticalTrans
                        || (mc.player.onGround() && Math.abs(mc.player.getY() - (nextTile.getY() + 1.0)) <= 0.30))) {
            cursor = new PathCursor(cursor.segmentIndex(), cursor.stepOffset() + 1);
        }
    }

    private void handleVerticalSegmentMovement(List<Segment> path, Segment seg, BlockPos currentTile) {
        if (cursor.stepOffset() >= seg.steps()) {
            if (cursor.segmentIndex() + 1 >= path.size()) {
                completeRegion();
                return;
            }
            cursor = new PathCursor(cursor.segmentIndex() + 1, 0);
            input.stop();
            return;
        }

        BlockPos nextTile = seg.tileAt(cursor.stepOffset() + 1);
        boolean goingUp = nextTile.getY() > currentTile.getY();
        mc.player.setYRot(directionYaw(seg.direction()));
        mc.player.setXRot(goingUp ? -40.0f : 75.0f);
        centeringMotionActive = false;
        if (mc.player.onGround()) {
            applyCenteringSteer(currentTile.getX() + 0.5, currentTile.getZ() + 0.5, seg.direction());
        } else {
            input.stop();
            mc.player.setSprinting(false);
        }

        if (goingUp) {
            BlockPos placeUnder = currentTile.above();
            input.jump(isPassableAir(currentTile.above(3)) && isPassableAir(nextTile.above(2)));
            if (mc.player.getY() >= placeUnder.getY() + 0.95 && mc.level.getBlockState(placeUnder).canBeReplaced()) {
                placeSupportTargets(List.of(placeUnder));
            }
            if (!mc.level.getBlockState(nextTile).canBeReplaced() && mc.player.getY() >= nextTile.getY() + 0.9) {
                cursor = new PathCursor(cursor.segmentIndex(), cursor.stepOffset() + 1);
            }
        } else {
            input.jump(false);
            BlockPos breakFloor = currentTile;
            if (!mc.level.getBlockState(breakFloor).isAir()) {
                minePositions(List.of(breakFloor), false);
            }
            boolean nextSolid = !mc.level.getBlockState(nextTile).canBeReplaced();
            if (mc.player.getY() <= nextTile.getY() + 1.10 && (!nextSolid || mc.player.onGround())) {
                cursor = new PathCursor(cursor.segmentIndex(), cursor.stepOffset() + 1);
            }
        }
    }

    private void applyLateralDriftCorrection(Segment seg, BlockPos tile) {
        double targetX = tile.getX() + 0.5;
        double targetZ = tile.getZ() + 0.5;
        Direction right = seg.direction().getClockWise();
        double lateralError = (mc.player.getX() - targetX) * right.getStepX()
                + (mc.player.getZ() - targetZ) * right.getStepZ();

        input.left(lateralError > 0.12);
        input.right(lateralError < -0.12);
    }

    private void steerTowardExactCenter(double targetX, double targetZ) {
        if (mc.player == null || !mc.player.onGround()) {
            centeringMotionActive = false;
            if (input != null)
                input.stop();
            return;
        }
        double dx = targetX - mc.player.getX();
        double dz = targetZ - mc.player.getZ();
        double dist = Math.hypot(dx, dz);
        if (dist <= 0.08) {
            centeringMotionActive = false;
            input.stop();
            return;
        }
        centeringMotionActive = true;
        centeringTargetX = targetX;
        centeringTargetZ = targetZ;

        double yawRad = Math.toRadians(mc.player.getYRot());
        double fwdX = -Math.sin(yawRad);
        double fwdZ = Math.cos(yawRad);
        double rightX = -fwdZ;
        double rightZ = fwdX;
        double fwdErr = dx * fwdX + dz * fwdZ;
        double rightErr = dx * rightX + dz * rightZ;
        input.setState(fwdErr > 0.04, fwdErr < -0.04, rightErr < -0.04, rightErr > 0.04, false, false, false);
        mc.player.setSprinting(false);
    }

    private boolean shouldSprintForward() {
        return sprint.get()
                && mc.player != null
                && !mc.player.isShiftKeyDown()
                && !mc.player.isInShallowWater()
                && !mc.player.isMobilityRestricted()
                && (mc.player.isCreative() || mc.player.getFoodData().hasEnoughFood());
    }

    private void applyCenteringSteer(double targetX, double targetZ, Direction facing) {
        double dx = targetX - mc.player.getX();
        double dz = targetZ - mc.player.getZ();
        Vec3 fwdVec = Vec3.atLowerCornerOf(facing.getUnitVec3i());
        Direction right = facing.getClockWise();
        double fwdErr = dx * fwdVec.x + dz * fwdVec.z;
        double rightErr = dx * right.getStepX() + dz * right.getStepZ();
        input.setState(fwdErr > 0.08, fwdErr < -0.08, rightErr < -0.08, rightErr > 0.08, false, false, false);
        if (mc.player != null) {
            mc.player.setSprinting(false);
        }
    }

    private boolean isSliceReadyToEnter(BlockPos tile, Segment seg) {
        CrossSection cs = effectiveCrossSection(tile, seg);
        for (BlockPos air : cs.headroomAir()) {
            BlockState s = mc.level.getBlockState(air);
            if (!isPassableAir(air) || !s.getFluidState().isEmpty())
                return false;
        }
        return isFloorSafeForStanding(tile, seg.type());
    }

    private boolean isFloorSafeForStanding(BlockPos tile, SegmentType segType) {
        BlockState floor = mc.level.getBlockState(tile);
        if (segType.isVerticalTransition()) {
            return !floor.canBeReplaced() && floor.getFluidState().isEmpty();
        }
        return floor.is(Blocks.TNT)
                || (!floor.canBeReplaced() && floor.getFluidState().isEmpty() && !isBreakableBlock(tile, floor));
    }

    private boolean isSliceReadyForWalk(BlockPos tile, Segment seg) {
        if (!isSliceReadyToEnter(tile, seg))
            return false;
        if (seg.type().isVerticalTransition())
            return true;
        CrossSection cs = effectiveCrossSection(tile, seg);
        for (BlockPos tnt : cs.tntFloor()) {
            BlockState s = mc.level.getBlockState(tnt);
            if (!s.is(Blocks.TNT) && isBreakableBlock(tnt, s))
                return false;
        }
        return true;
    }

    private boolean isBehindClean(List<Segment> path, Segment seg) {
        BlockPos behind = resolveBehindTile(path, seg);
        Segment behindSeg = resolveBehindSegment(path, seg);
        if (behind == null || behindSeg == null || behindSeg.type().isVerticalTransition())
            return true;
        CrossSection cs = effectiveCrossSection(behind, behindSeg);
        for (BlockPos p : cs.tntFloor()) {
            BlockState s = mc.level.getBlockState(p);
            if (s.is(Blocks.TNT))
                continue;
            // Don't pause forward movement while a packet placement is already in-flight;
            // only pause if missing & resendable.
            if (s.canBeReplaced() && isWithinPlaceRange(p)
                    && (!packetPlace.enabled() || (PacketPlaceTracker.canSend(p) && !isRecentlyPlaced(p)))) {
                return false;
            }
            if (isBreakableBlock(p, s) && isWithinMineRange(p) && !pendingDigs.containsKey(p)) {
                return false;
            }
        }
        return true;
    }

    private Segment resolveBehindSegment(List<Segment> path, Segment seg) {
        if (cursor.stepOffset() > 0)
            return seg;
        if (cursor.segmentIndex() > 0)
            return path.get(cursor.segmentIndex() - 1);
        return null;
    }

    private CrossSection effectiveCrossSection(BlockPos tile, Segment seg) {
        if (openAirCenterOnly.get()
                && tunnelShape.get() == TunnelShape.InvertedT
                && !seg.type().isVerticalTransition()
                && isOpenAirAroundSlice(tile)) {
            // In open Nether caves with no solid rock nearby, place 1 center TNT scaffold
            // to save 2 TNT per step.
            return TntTunnelPlanner.crossSectionFor(tile, seg.direction(), TunnelShape.Tower3x1, seg.type());
        }
        return TntTunnelPlanner.crossSectionFor(tile, seg.direction(), tunnelShape.get(), seg.type());
    }

    private boolean isOpenAirAroundSlice(BlockPos tile) {
        long key = tile.asLong();
        if (openAirSliceCache.containsKey(key))
            return openAirSliceCache.get(key);
        int radius = openAirRadius.get();
        boolean open = TntTunnelPlanner.isOpenAirAround(tile, radius, p -> {
            long pl = p.asLong();
            if (protectedSupportSet.contains(pl) || sessionPlacedSupport.contains(pl))
                return true;
            if (restockSpot != null && restockSpot.equals(p))
                return true;
            BlockState s = mc.level.getBlockState(p);
            if (s.isAir() || s.canBeReplaced() || !s.getFluidState().isEmpty())
                return true;
            return s.is(Blocks.TNT) || s.is(Blocks.ENDER_CHEST) || s.getBlock() instanceof ShulkerBoxBlock;
        });
        openAirSliceCache.put(key, open);
        return open;
    }

    private void resetGhostBlockCheck() {
        ghostProbe.reset();
        ghostProbeUpdates.clear();
        ghostProbeListening = false;
        ghostProbeNoHandWarned = false;
        ghostStallTicks = 0;
        blockedStallTicks = 0;
    }

    private static long linearStep(List<Segment> path, PathCursor cur) {
        long sum = 0;
        int limit = Math.min(cur.segmentIndex(), path.size());
        for (int i = 0; i < limit; i++) {
            sum += path.get(i).steps();
        }
        return sum + cur.stepOffset();
    }

    private boolean isBehindGhostHold(List<Segment> path, double along) {
        long behindStep = linearStep(path, cursor) - 1;
        if (behindStep < 0 || ghostProbe.isVerified(behindStep))
            return false;
        return along > 0.6;
    }

    private void tickGhostBlockCheck(List<Segment> path, Segment seg) {
        if (!checkBehind.get() || !ghostBlockCheck.get() || seg.type().isVerticalTransition()) {
            if (ghostProbeListening)
                resetGhostBlockCheck();
            return;
        }
        ghostProbeListening = true;

        long now = mc.level.getGameTime();
        for (long[] u; (u = ghostProbeUpdates.poll()) != null;) {
            ghostProbe.onBlockUpdate(u[0], u[1] != 0);
        }

        switch (ghostProbe.tick(now)) {
            case GHOST -> info("Ghost block detected behind you, re-placing before moving on.");
            case TIMEOUT -> PacketPlaceTracker.sendProbes(ghostProbe.unanswered(now));
            default -> {
            }
        }
        if (ghostProbe.isProbing())
            return;

        long behindStep = linearStep(path, cursor) - 1;
        if (behindStep < 0 || ghostProbe.isVerified(behindStep))
            return;

        BlockPos behindTile = resolveBehindTile(path, seg);
        Segment behindSeg = resolveBehindSegment(path, seg);
        if (behindTile == null || behindSeg == null || behindSeg.type().isVerticalTransition())
            return;

        CrossSection behindCs = effectiveCrossSection(behindTile, behindSeg);
        List<BlockPos> targets = new ArrayList<>(behindCs.tntFloor().size());
        for (BlockPos p : behindCs.tntFloor()) {
            if (mc.level.getBlockState(p).canBeReplaced())
                return;
            targets.add(p.immutable());
        }
        if (targets.isEmpty() || PacketPlaceTracker.inertHand() == null) {
            if (targets.isEmpty()) {
                ghostProbe.start(behindStep, List.of(), now);
            } else if (!ghostProbeNoHandWarned) {
                warning("Ghost block probe needs an empty hand, pickaxe, or totem; skipping.");
                ghostProbeNoHandWarned = true;
                ghostProbe.start(behindStep, List.of(), now);
            }
            return;
        }

        ghostProbe.start(behindStep, targets, now);
        PacketPlaceTracker.sendProbes(targets);
    }

    private BlockPos resolveBehindTile(List<Segment> path, Segment seg) {
        if (cursor.stepOffset() > 0)
            return seg.tileAt(cursor.stepOffset() - 1);
        if (cursor.segmentIndex() > 0) {
            Segment prev = path.get(cursor.segmentIndex() - 1);
            if (!prev.type().isVerticalTransition() && prev.steps() > 0) {
                return prev.tileAt(prev.steps() - 1);
            }
        }
        return null;
    }

    private Segment findSegmentForTile(List<Segment> path, int startIdx, BlockPos tile, Segment fallback) {
        for (int i = startIdx; i < Math.min(path.size(), startIdx + 3); i++) {
            Segment s = path.get(i);
            Bounds b = Bounds.of(s.start(), s.end());
            if (tile.getX() >= b.minX() && tile.getX() <= b.maxX()
                    && tile.getY() >= b.minY() && tile.getY() <= b.maxY()
                    && tile.getZ() >= b.minZ() && tile.getZ() <= b.maxZ()) {
                return s;
            }
        }
        return fallback;
    }

    private void completeRegion() {
        input.stop();
        info("Completed full 3D TNT zig-zag tunnel region!");
        toggle();
    }

    // =========================================================================
    // Mining & Placing Actions
    // =========================================================================

    private boolean extinguishFireTargets(List<BlockPos> queue) {
        boolean acted = false;
        for (BlockPos pos : queue) {
            if (!consumeMineBudget())
                break;
            BlockState s = mc.level.getBlockState(pos);
            if (!s.is(Blocks.FIRE) && !s.is(Blocks.SOUL_FIRE))
                continue;
            if (sendMiningAction(ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, pos, Direction.UP, true)) {
                acted = true;
            }
        }
        return acted;
    }

    private boolean minePositions(List<BlockPos> targets, boolean bypassProtected) {
        return minePositions(targets, bypassProtected, false);
    }

    private boolean ensureSelectedToolSlot(int toolSlot) {
        if (mc.player == null || toolSlot < 0 || toolSlot > 8)
            return false;
        if (mc.player.getInventory().getSelectedSlot() != toolSlot) {
            InvUtils.swap(toolSlot, false);
        }
        if (InventoryManager.getInstance().getServerSlot() != toolSlot) {
            InventoryManager.getInstance().setSlotForced(toolSlot);
        }
        return InventoryManager.getInstance().getServerSlot() == toolSlot;
    }

    private BlockPos firstReadyInstamine(List<BlockPos> queue) {
        for (BlockPos pos : queue) {
            if (!isWithinMineRange(pos) || pendingDigs.containsKey(pos))
                continue;
            BlockState state = mc.level.getBlockState(pos);
            if (!isBreakableBlock(pos, state) || isProtectedTarget(pos, state))
                continue;
            int toolSlot = findAndStageBestToolSlot(state, false);
            if (toolSlot == -1)
                continue;
            if (packetDig.get() && failedBreakRetries.getOrDefault(pos, 0) < 2
                    && isInstamineable(pos, state, toolSlot) && !rotate.get()) {
                return pos;
            }
        }
        return null;
    }

    private void yieldNormalMiningForUrgentNear(List<BlockPos> nearMineQueue) {
        if (normalMining == null)
            return;
        BlockPos urgentInsta = firstReadyInstamine(nearMineQueue);
        if (urgentInsta == null)
            return;
        int normalRank = sliceRankMap.get(normalMining.pos.asLong());
        int urgentRank = sliceRankMap.get(urgentInsta.asLong());
        if (normalRank > 2 || urgentRank < normalRank) {
            clearDoubleMine(true);
        }
    }

    private boolean isProtectedTarget(BlockPos pos, BlockState state) {
        return (state.is(Blocks.TNT) && protectedTntSet.contains(pos.asLong()))
                || protectedSupportSet.contains(pos.asLong());
    }

    private boolean hasUnbrokenNonPendingTarget(List<BlockPos> queue) {
        for (BlockPos pos : queue) {
            if (!isWithinMineRange(pos) || pendingDigs.containsKey(pos))
                continue;
            BlockState state = mc.level.getBlockState(pos);
            if (!isBreakableBlock(pos, state) || isProtectedTarget(pos, state))
                continue;
            return true;
        }
        return false;
    }

    private boolean hasStubbornTarget(List<BlockPos> queue) {
        for (BlockPos pos : queue) {
            if (failedBreakRetries.getOrDefault(pos, 0) >= 2 && isWithinMineRange(pos) && !pendingDigs.containsKey(pos)) {
                BlockState state = mc.level.getBlockState(pos);
                if (isBreakableBlock(pos, state) && !isProtectedTarget(pos, state)) {
                    return true;
                }
            }
        }
        return false;
    }

    private void recoverFromBlockedStall(List<Segment> path, Segment seg, BlockPos currentTile, BlockPos nextTile) {
        blockedStallTicks++;
        if (blockedStallTicks < 3)
            return;

        List<BlockPos> obstructing = new ArrayList<>();
        addBlockingSlicePositions(currentTile, seg, obstructing);
        addBlockingSlicePositions(nextTile, seg, obstructing);
        if (checkBehind.get()) {
            BlockPos behindTile = resolveBehindTile(path, seg);
            Segment behindSeg = resolveBehindSegment(path, seg);
            if (behindTile != null && behindSeg != null && !behindSeg.type().isVerticalTransition()) {
                addBlockingSlicePositions(behindTile, behindSeg, obstructing);
            }
        }

        long now = System.nanoTime();
        for (BlockPos pos : obstructing) {
            PendingDig dig = pendingDigs.get(pos);
            if (dig != null && now - dig.sentAtNanos >= STALL_DIG_REFRESH_NANOS) {
                pendingDigs.remove(pos);
                failedBreakRetries.merge(pos.immutable(), 1, Integer::sum);
            }
        }

        if (blockedStallTicks % 5 == 0) {
            for (BlockPos pos : obstructing) {
                failedBreakRetries.merge(pos.immutable(), 1, Integer::sum);
                if (packetMining != null && packetMining.pos.equals(pos)) {
                    packetMining = null;
                }
            }
            if (normalMining != null && !isWithinMineRange(normalMining.pos)) {
                clearDoubleMine(true);
            }
            if (!obstructing.isEmpty() && PacketPlaceTracker.inertHand() != null) {
                PacketPlaceTracker.sendProbes(obstructing);
            }
        }

        if (blockedStallTicks >= 8 && normalMining == null && !seg.type().isVerticalTransition()) {
            List<BlockPos> hitboxObstructions = new ArrayList<>();
            AABB scan = mc.player.getBoundingBox().expandTowards(
                    seg.direction().getStepX() * 0.65, 0.0, seg.direction().getStepZ() * 0.65);
            int minX = Mth.floor(scan.minX);
            int maxX = Mth.floor(scan.maxX);
            int minY = currentTile.getY() + 1;
            int maxY = currentTile.getY() + 2;
            int minZ = Mth.floor(scan.minZ);
            int maxZ = Mth.floor(scan.maxZ);
            for (int x = minX; x <= maxX; x++) {
                for (int y = minY; y <= maxY; y++) {
                    for (int z = minZ; z <= maxZ; z++) {
                        BlockPos p = new BlockPos(x, y, z);
                        BlockState st = mc.level.getBlockState(p);
                        if (isBreakableBlock(p, st) && isWithinMineRange(p) && !isProtectedTarget(p, st)) {
                            hitboxObstructions.add(p);
                        }
                    }
                }
            }
            if (!hitboxObstructions.isEmpty()) {
                for (BlockPos p : hitboxObstructions) {
                    failedBreakRetries.putIfAbsent(p, 2);
                }
                minePositions(hitboxObstructions, false, false);
            }
        }
    }

    private void addBlockingSlicePositions(BlockPos tile, Segment seg, List<BlockPos> out) {
        CrossSection cs = effectiveCrossSection(tile, seg);
        for (BlockPos p : cs.headroomAir()) {
            BlockState s = mc.level.getBlockState(p);
            if (!isPassableAir(p) && isBreakableBlock(p, s) && isWithinMineRange(p) && !out.contains(p)) {
                out.add(p.immutable());
            }
        }
        for (BlockPos p : cs.tntFloor()) {
            BlockState s = mc.level.getBlockState(p);
            if (!s.is(Blocks.TNT) && isBreakableBlock(p, s) && isWithinMineRange(p)
                    && !protectedSupportSet.contains(p.asLong())
                    && !out.contains(p)) {
                out.add(p.immutable());
            }
        }
    }

    private boolean minePositions(List<BlockPos> targets, boolean bypassProtected, boolean instamineOnly) {
        boolean anyMined = false;

        for (BlockPos pos : targets) {
            if (mineActionsThisTick <= 0 || minePacketsLeft <= 0)
                break;
            if (!isWithinMineRange(pos) || pendingDigs.containsKey(pos))
                continue;

            BlockState state = mc.level.getBlockState(pos);
            if (state.isAir() || (state.canBeReplaced() && isPassableAir(pos)))
                continue;
            if (!bypassProtected && isProtectedTarget(pos, state))
                continue;
            if (!isBreakableBlock(pos, state))
                continue;

            int toolSlot = findAndStageBestToolSlot(state, false);
            if (toolSlot == -1)
                return anyMined;

            int retries = failedBreakRetries.getOrDefault(pos, 0);
            boolean insta = packetDig.get() && retries < 2 && isInstamineable(pos, state, toolSlot) && !rotate.get();
            if (instamineOnly && !insta)
                continue;

            // Keep the active double-mine pickaxe uninterrupted if another slot would be
            // swapped.
            if ((normalMining != null || packetMining != null)
                    && toolSlot != mc.player.getInventory().getSelectedSlot()) {
                continue;
            }

            if (insta) {
                if (!consumeSustainedMine())
                    break;
                if (packetCostsThisTick != null && minePacketsLeft < packetCostsThisTick.dig())
                    break;
                if (!ensureSelectedToolSlot(toolSlot))
                    break;
                Direction face = RangeUtils.nearestFace(pos);
                if (sendMiningAction(ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, pos.immutable(),
                        face, true)) {
                    pendingDigs.put(pos.immutable(), new PendingDig(System.nanoTime()));
                    revertWatch.add(pos.asLong());
                    minePacketsLeft -= packetCostsThisTick != null ? packetCostsThisTick.dig() : 1;
                    mineActionsThisTick--;
                    anyMined = true;
                }
            } else {
                if (packetMining != null && (packetMining.pos.equals(pos) || retries >= 2)) {
                    packetMining = null;
                }
                if (!consumeSustainedMine())
                    break;
                if (!ensureSelectedToolSlot(toolSlot))
                    break;
                Runnable action = () -> BlockUtils.breakBlock(pos, true);
                if (rotate.get())
                    Rotations.rotate(Rotations.getYaw(pos), Rotations.getPitch(pos), action);
                else
                    action.run();
                minePacketsLeft -= packetCostsThisTick != null ? packetCostsThisTick.mine(false) : 2;
                mineActionsThisTick--;
                anyMined = true;
                break; // non-instamine normal block hold
            }
        }
        return anyMined;
    }

    private void runDoubleMine(List<BlockPos> candidates) {
        ArrayDeque<BlockPos> queue = new ArrayDeque<>(2);
        for (BlockPos pos : candidates) {
            if (queue.size() >= 2)
                break;
            if (pendingDigs.containsKey(pos) || !isWithinMineRange(pos))
                continue;
            if (failedBreakRetries.getOrDefault(pos, 0) >= 1)
                continue;
            BlockState state = mc.level.getBlockState(pos);
            if (!isBreakableBlock(pos, state))
                continue;
            if (protectedTntSet.contains(pos.asLong()) && state.is(Blocks.TNT))
                continue;
            if (normalMining != null && pos.equals(normalMining.pos))
                continue;
            if (packetMining != null && pos.equals(packetMining.pos))
                continue;

            int toolSlot = findAndStageBestToolSlot(state, false);
            if (toolSlot == -1)
                return;
            if (!isInstamineable(pos, state, toolSlot)) {
                queue.add(pos.immutable());
            }
        }

        if (!queue.isEmpty()) {
            BlockPos first = queue.peek();
            int toolSlot = findAndStageBestToolSlot(mc.level.getBlockState(first), false);
            if (toolSlot != -1 && !ensureSelectedToolSlot(toolSlot))
                return;

            if (normalMining == null && !queue.isEmpty() && consumeSustainedMine()) {
                DoubleMineTarget t = new DoubleMineTarget(queue.pop(), mc.level.getBlockState(first));
                if (sendMiningAction(ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, t.pos, t.dir, true)) {
                    t.startTick = mc.player.tickCount;
                    t.nextStopTick = t.startTick + 1;
                    normalMining = t;
                }
            }
            if (packetMining == null && normalMining != null && !queue.isEmpty() && consumeSustainedMine()) {
                BlockPos secondPos = queue.pop();
                if (sendMiningAction(ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK, normalMining.pos,
                        normalMining.dir, true)) {
                    normalMining.startTick = mc.player.tickCount;
                    normalMining.nextStopTick = mc.player.tickCount + 3;
                    normalMining.stopRetries = 0;
                    packetMining = normalMining;
                    normalMining = null;

                    if (consumeSustainedMine()) {
                        DoubleMineTarget next = new DoubleMineTarget(secondPos, mc.level.getBlockState(secondPos));
                        if (sendMiningAction(ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, next.pos,
                                next.dir, true)) {
                            next.startTick = mc.player.tickCount;
                            next.nextStopTick = next.startTick + 1;
                            normalMining = next;
                        }
                    }
                }
            }
        }

        if (normalMining != null || packetMining != null) {
            BlockState activeState = normalMining != null ? normalMining.state : packetMining.state;
            int toolSlot = findAndStageBestToolSlot(activeState, false);
            if (toolSlot != -1)
                ensureSelectedToolSlot(toolSlot);
        }
    }

    private void tickDoubleMine() {
        if (normalMining != null) {
            BlockState now = mc.level.getBlockState(normalMining.pos);
            if (now.getBlock() != normalMining.state.getBlock() || now.isAir()) {
                failedBreakRetries.remove(normalMining.pos);
                normalMining = null;
            } else {
                int toolSlot = findAndStageBestToolSlot(normalMining.state, false);
                int slot = toolSlot != -1 ? toolSlot : mc.player.getInventory().getSelectedSlot();
                if (toolSlot != -1)
                    ensureSelectedToolSlot(toolSlot);
                int age = mc.player.tickCount - normalMining.startTick;
                double progress = BlockUtils.getBreakDelta(slot, normalMining.state) * (age + 1);
                if (!isWithinMineRange(normalMining.pos) || !isBreakableBlock(normalMining.pos, now)) {
                    if (mc.getConnection() != null) {
                        sendMiningAction(ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK, normalMining.pos,
                                normalMining.dir, true);
                    }
                    normalMining = null;
                } else if (isInstamineable(normalMining.pos, now, slot)) {
                    normalMining = null;
                } else if ((progress >= 1.45 && age >= 12) || age > 70) {
                    if (mc.getConnection() != null) {
                        sendMiningAction(ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK, normalMining.pos,
                                normalMining.dir, true);
                    }
                    failedBreakRetries.merge(normalMining.pos.immutable(), 1, Integer::sum);
                    normalMining = null;
                } else if (progress >= (fastBreak.get() ? 0.7 : 1.0) && mc.player.tickCount >= normalMining.nextStopTick) {
                    if (sendMiningAction(ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK, normalMining.pos,
                            normalMining.dir, true)) {
                        normalMining.nextStopTick = mc.player.tickCount + 3;
                    }
                }
            }
        }

        if (packetMining != null) {
            BlockState now = mc.level.getBlockState(packetMining.pos);
            if (now.getBlock() != packetMining.state.getBlock() || now.isAir()) {
                failedBreakRetries.remove(packetMining.pos);
                packetMining = null;
            } else {
                int toolSlot = findAndStageBestToolSlot(packetMining.state, false);
                int slot = toolSlot != -1 ? toolSlot : mc.player.getInventory().getSelectedSlot();
                int age = mc.player.tickCount - packetMining.startTick;
                double progress = BlockUtils.getBreakDelta(slot, packetMining.state) * (age + 1);
                if (!isWithinMineRange(packetMining.pos) || !isBreakableBlock(packetMining.pos, now)) {
                    packetMining = null;
                } else if ((progress >= 1.5 && age >= 8) || age > 65) {
                    failedBreakRetries.merge(packetMining.pos.immutable(), 1, Integer::sum);
                    packetMining = null;
                } else if (progress >= (fastBreak.get() ? 0.7 : 1.0)
                        && mc.player.tickCount >= packetMining.nextStopTick
                        && packetMining.stopRetries < 2) {
                    if (toolSlot != -1)
                        ensureSelectedToolSlot(toolSlot);
                    if (sendMiningAction(ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK, packetMining.pos,
                            packetMining.dir, true)) {
                        packetMining.stopRetries++;
                        packetMining.nextStopTick = mc.player.tickCount + 3;
                    }
                }
            }
        }
    }

    private void clearDoubleMine(boolean abort) {
        if (abort && normalMining != null && mc.getConnection() != null) {
            sendMiningAction(ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK, normalMining.pos,
                    normalMining.dir, true);
        }
        normalMining = null;
        packetMining = null;
    }

    private boolean fillLavaTargets(List<BlockPos> targets) {
        int slot = findLavaFillSlot();
        if (slot == -1)
            return false;
        boolean placedAny = false;
        for (BlockPos pos : targets) {
            if (placeActionsThisTick <= 0)
                break;
            if (!isFluidLavaOrWater(pos) || !isWithinPlaceRange(pos))
                continue;
            if (tryPlaceConfigured(pos, slot)) {
                sessionPlacedSupport.add(pos.asLong());
                placeActionsThisTick--;
                placedAny = true;
            }
        }
        return placedAny;
    }

    private boolean sealLavaAndFire(List<BlockPos> positions) {
        boolean allClean = true;
        int fillSlot = findLavaFillSlot();
        for (BlockPos pos : positions) {
            BlockState s = mc.level.getBlockState(pos);
            if ((s.is(Blocks.FIRE) || s.is(Blocks.SOUL_FIRE)) && isWithinMineRange(pos)) {
                allClean = false;
                if (consumeMineBudget()) {
                    sendMiningAction(ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, pos, Direction.UP, true);
                }
            } else if (!s.getFluidState().isEmpty() && isWithinPlaceRange(pos)) {
                allClean = false;
                if (fillSlot != -1 && placeActionsThisTick > 0 && tryPlaceConfigured(pos, fillSlot)) {
                    placeActionsThisTick--;
                }
            }
        }
        return allClean;
    }

    private void ensureSolidSupportFloor(BlockPos floorPos) {
        if (mc.level.getBlockState(floorPos).canBeReplaced() && isWithinPlaceRange(floorPos)) {
            int slot = findSupportOrTntSlot(false);
            if (slot != -1 && placeActionsThisTick > 0 && tryPlaceConfigured(floorPos, slot)) {
                placeActionsThisTick--;
            }
        }
    }

    private boolean placeTntTargets(List<BlockPos> targets) {
        return placeTargets(targets, findTntPlaceSlot());
    }

    private boolean placeSupportTargets(List<BlockPos> targets) {
        return placeTargets(targets, findSupportOrTntSlot(false));
    }

    private boolean placeTargets(List<BlockPos> targets, int slot) {
        if (slot == -1)
            return false;
        boolean any = false;
        for (BlockPos pos : targets) {
            if (placeActionsThisTick <= 0)
                break;
            if (!isWithinPlaceRange(pos) || !mc.level.getBlockState(pos).canBeReplaced())
                continue;
            if (tryPlaceConfigured(pos, slot)) {
                sessionPlacedSupport.add(pos.asLong());
                placeActionsThisTick--;
                any = true;
            }
        }
        return any;
    }

    private int findSupportOrTntSlot(boolean preferTnt) {
        int primary = preferTnt ? findTntPlaceSlot() : findLavaFillSlot();
        if (primary != -1)
            return primary;
        return preferTnt ? findLavaFillSlot() : findTntPlaceSlot();
    }

    private boolean placeFillBlock(BlockPos pos) {
        int slot = findSupportOrTntSlot(false);
        return slot != -1 && placeActionsThisTick > 0 && tryPlaceConfigured(pos, slot);
    }

    private boolean placeTntOrSupport(BlockPos pos) {
        int slot = findSupportOrTntSlot(true);
        return slot != -1 && tryPlaceConfigured(pos, slot);
    }

    private boolean tryPlaceConfigured(BlockPos pos, int slot) {
        if (!isWithinPlaceRange(pos) || !BlockUtils.canPlace(pos))
            return false;

        Mode mode = packetPlace.mode();
        if (mode.isPacket()) {
            if (!PacketPlaceTracker.canSend(pos) || PlacementUtils.remainingPlacementPackets(mode) == 0)
                return false;
            Direction side = resolvePacketSupportSide(pos);
            if (side == null && airPlaceMode.get() == AirPlaceMode.Never)
                return false;

            BlockHitResult hit = side == null
                    ? airPlaceHit(pos, mc.player.getEyePosition())
                    : PlacementUtils.packetPlacementHit(pos, side);

            if (!consumeSustainedPlace())
                return false;
            int cost = packetCostsThisTick != null ? packetCostsThisTick.use() + packetCostsThisTick.swing() : 1;
            if (minePacketsLeft < cost)
                return false;

            boolean swapBack = slot != SlotUtils.OFFHAND
                    && (offhandTnt.get() || !mc.player.getInventory().getItem(slot).is(Items.TNT));
            FindItemResult item = new FindItemResult(slot, 1);
            boolean sent = PlacementUtils.placeBlockPacket(pos.immutable(), item, rotate.get(), 0, swapBack, hit,
                    packet -> PlacementUtils.sendPlacementPacket(packet, mode));
            if (sent) {
                minePacketsLeft -= cost;
                recentlyPlacedAt.put(pos.asLong(), System.nanoTime());
                if (side == null) {
                    PacketPlaceTracker.markSent(pos.immutable(), 3);
                }
                revertWatch.add(pos.asLong());
            }
            return sent;
        }

        if (!consumeSustainedPlace())
            return false;
        return PlacementUtils.place(pos.immutable(), slot, rotate.get(), 0, true, true, true, Mode.Normal);
    }

    private Direction resolvePacketSupportSide(BlockPos pos) {
        if (airPlaceMode.get() == AirPlaceMode.Always)
            return null;
        return HighwayBuilderTHM.nearestPacketSupport(pos, mc.player.getEyePosition(), side -> {
            BlockPos neighbor = pos.relative(side);
            return !pendingDigs.containsKey(neighbor)
                    && PlacementUtils.isSupportBlock(mc.level.getBlockState(neighbor));
        });
    }

    private static BlockHitResult airPlaceHit(BlockPos target, Vec3 eye) {
        Vec3 center = Vec3.atCenterOf(target);
        Vec3 toward = eye.subtract(center);
        Direction face = Math.abs(toward.x) > Math.abs(toward.z)
                ? (toward.x < 0 ? Direction.WEST : Direction.EAST)
                : (toward.z < 0 ? Direction.NORTH : Direction.SOUTH);
        return new BlockHitResult(center.add(face.getStepX() * 0.5, 0, face.getStepZ() * 0.5), face, target, false);
    }

    private boolean consumeMineBudget() {
        int cost = packetCostsThisTick != null ? packetCostsThisTick.dig() : 1;
        if (minePacketsLeft < cost || !consumeSustainedMine())
            return false;
        minePacketsLeft -= cost;
        return true;
    }

    private boolean consumeSustainedMine() {
        double maxBps = sustainedMaxMineBps.get();
        return maxBps <= 0.0 || mineRateLimiter.tryAcquire(maxBps, System.nanoTime());
    }

    private boolean consumeSustainedPlace() {
        double maxBps = sustainedMaxPlaceBps.get();
        return maxBps <= 0.0 || placeRateLimiter.tryAcquire(maxBps, System.nanoTime());
    }

    private boolean sendMiningAction(ServerboundPlayerActionPacket.Action action, BlockPos pos, Direction face,
            boolean sequenced) {
        if (mc.getConnection() == null || mc.gameMode == null || mc.level == null)
            return false;
        miningActionSent = false;
        try {
            if (sequenced) {
                ((ClientPlayerInteractionManagerTHMAccessor) mc.gameMode).thm$sendSequencedPacket(
                        mc.level,
                        seq -> {
                            miningActionSending = new ServerboundPlayerActionPacket(action, pos, face, seq);
                            return miningActionSending;
                        });
            } else {
                miningActionSending = new ServerboundPlayerActionPacket(action, pos, face);
                mc.getConnection().send(miningActionSending);
            }
            return miningActionSent;
        } finally {
            miningActionSending = null;
        }
    }

    private boolean isRecentlyPlaced(BlockPos pos) {
        long key = pos.asLong();
        if (!recentlyPlacedAt.containsKey(key))
            return false;
        if (System.nanoTime() - recentlyPlacedAt.get(key) >= 300_000_000L) {
            recentlyPlacedAt.remove(key);
            return false;
        }
        return true;
    }

    private void expirePendingDigs() {
        long now = System.nanoTime();
        var itDig = pendingDigs.entrySet().iterator();
        while (itDig.hasNext()) {
            var entry = itDig.next();
            BlockPos pos = entry.getKey();
            if (!mc.level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)) {
                itDig.remove();
                continue;
            }
            BlockState state = mc.level.getBlockState(pos);
            if (state.isAir() || (state.canBeReplaced() && isPassableAir(pos)) || !isBreakableBlock(pos, state)) {
                failedBreakRetries.remove(pos);
                itDig.remove();
            } else if (now - entry.getValue().sentAtNanos >= PENDING_DIG_TIMEOUT_NANOS) {
                failedBreakRetries.merge(pos.immutable(), 1, Integer::sum);
                itDig.remove();
            }
        }
        if (failedBreakRetries.size() > 64) {
            failedBreakRetries.keySet().removeIf(pos -> !mc.level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)
                    || !isWithinMineRange(pos)
                    || mc.level.getBlockState(pos).isAir());
        }
        if (!recentlyPlacedAt.isEmpty()) {
            var it = recentlyPlacedAt.long2LongEntrySet().fastIterator();
            while (it.hasNext()) {
                var e = it.next();
                if (now - e.getLongValue() >= 300_000_000L
                        || !mc.level.getBlockState(BlockPos.of(e.getLongKey())).canBeReplaced()) {
                    it.remove();
                }
            }
        }
    }

    // =========================================================================
    // Container Restock (Inventory Shulkers + EnderChest, zero KitBot)
    // =========================================================================

    private void resetRestockState() {
        restockKind = RestockKind.NONE;
        restockPhase = RestockPhase.INIT;
        restockSpot = null;
        restockUsingEnderChest = false;
        restockPlacedByUs = false;
        restockEmptiedShulker = false;
        restockContainerHotbarSlot = -1;
        restockDelayTicks = 0;
        restockWaitTicks = 0;
        restockPickupClearTicks = 0;
        echestShulkersPulled = 0;
        restockPulledAny = false;
        restockPulledFromContainer = false;
        restockInventoryFull = false;
        restockLootNoChangeRetries = 0;
        syncId = -1;
    }

    private void startRestock(RestockKind kind) {
        input.stop();
        clearDoubleMine(true);
        if (mc.player.getInventory().getSelectedSlot() >= 0) {
            SwapManager.get().release(this);
        }
        resetRestockState();
        restockKind = kind;
        moduleState = ModuleState.RESTOCK;
        info("Starting %s restock.", kind == RestockKind.TNT ? "TNT" : "Pickaxe");
    }

    private boolean isTargetContainerBlock(BlockState state) {
        return restockUsingEnderChest ? state.is(Blocks.ENDER_CHEST) : state.getBlock() instanceof ShulkerBoxBlock;
    }

    private void tickRestock() {
        if (restockPhase != RestockPhase.PICKUP_CONTAINER) {
            input.stop();
        }
        if (restockDelayTicks > 0) {
            restockDelayTicks--;
            return;
        }

        if (!mc.player.containerMenu.getCarried().isEmpty()) {
            InventoryManager.parkCursor();
            restockDelayTicks = Math.max(1, inventoryDelay.get());
            return;
        }

        switch (restockPhase) {
            case INIT -> tickRestockInit();
            case CLEAR_SPOT -> tickRestockClearSpot();
            case OPEN_CONTAINER -> tickRestockOpenContainer();
            case LOOT_CONTAINER -> tickRestockLootContainer();
            case BREAK_CONTAINER -> tickRestockBreakContainer();
            case PICKUP_CONTAINER -> tickRestockPickupContainer();
        }
    }

    private void tickRestockInit() {
        if (restockSpot == null) {
            List<Segment> path = getOrBuildPath();
            Segment seg = path.get(Math.min(cursor.segmentIndex(), path.size() - 1));
            restockSpot = mc.player.blockPosition().relative(seg.direction());
        }

        BlockState currentSpotState = mc.level.getBlockState(restockSpot);
        boolean placedShulkerWaiting = restockPlacedByUs && !restockUsingEnderChest
                && currentSpotState.getBlock() instanceof ShulkerBoxBlock;
        boolean placedEchestWaiting = restockPlacedByUs && restockUsingEnderChest
                && currentSpotState.is(Blocks.ENDER_CHEST);

        boolean targetMet = restockKind == RestockKind.TNT
                ? countItem(s -> s.is(Items.TNT)) >= tntRestockTarget.get()
                : countHealthyPickaxes() > savePickaxes.get();
        if (targetMet) {
            if (placedShulkerWaiting || placedEchestWaiting) {
                restockPhase = RestockPhase.BREAK_CONTAINER;
                return;
            }
            finishRestock();
            return;
        }

        if (placedShulkerWaiting) {
            if ((dropExcessTrash.get() || ejectEmptyShulkers.get())
                    && countEmptyMainInventorySlots() < 3 && !findTrashSlotsToThrow().isEmpty()) {
                startThrowTrash(ModuleState.RESTOCK);
                return;
            }
            restockEmptiedShulker = false;
            restockPulledFromContainer = false;
            restockInventoryFull = false;
            restockLootNoChangeRetries = 0;
            restockWaitTicks = 0;
            restockPhase = RestockPhase.CLEAR_SPOT;
            return;
        }

        restockPlacedByUs = false;
        restockEmptiedShulker = false;

        int shulkerSlot = searchShulkers.get()
                ? (restockKind == RestockKind.TNT ? findBestInventoryTntShulker() : findBestInventoryPickaxeShulker())
                : -1;

        if (shulkerSlot != -1) {
            int tntNeeded = restockKind == RestockKind.TNT
                    ? Math.max(1, tntRestockTarget.get() - countItem(s -> s.is(Items.TNT)))
                    : 0;
            int stacksNeeded = restockKind == RestockKind.TNT ? (tntNeeded + 63) / 64 : 1;
            // Placing shulker frees 1 slot; reserve +1 empty slot so the broken shulker can
            // always be picked back up.
            int desiredEmpty = Math.min(8, Math.max(2, stacksNeeded));
            if ((dropExcessTrash.get() || ejectEmptyShulkers.get())
                    && countEmptyMainInventorySlots() < desiredEmpty
                    && !findTrashSlotsToThrow().isEmpty()) {
                startThrowTrash(ModuleState.RESTOCK);
                return;
            }
            restockUsingEnderChest = false;
            restockContainerHotbarSlot = ensureHotbarSlot(shulkerSlot);
            if (restockContainerHotbarSlot == -1) {
                finishRestockOrFail("No hotbar slot free for shulker placement.");
                return;
            }
            restockPulledFromContainer = false;
            restockInventoryFull = false;
            restockLootNoChangeRetries = 0;
            restockWaitTicks = 0;
            restockPhase = RestockPhase.CLEAR_SPOT;
            return;
        }

        if (searchEnderChest.get() && !restockEnderChestExhausted) {
            int echestSlot = findInventorySlot(s -> s.is(Items.ENDER_CHEST));
            boolean alreadyPlaced = placedEchestWaiting || currentSpotState.is(Blocks.ENDER_CHEST);
            if (echestSlot != -1 || alreadyPlaced) {
                int desiredEmpty = restockKind == RestockKind.TNT ? Math.min(9, echestMaxShulkers.get() + 2) : 2;
                if ((dropExcessTrash.get() || ejectEmptyShulkers.get())
                        && countEmptyMainInventorySlots() < desiredEmpty
                        && !findTrashSlotsToThrow().isEmpty()) {
                    startThrowTrash(ModuleState.RESTOCK);
                    return;
                }
                restockUsingEnderChest = true;
                restockContainerHotbarSlot = alreadyPlaced ? -1 : ensureHotbarSlot(echestSlot);
                if (!alreadyPlaced && restockContainerHotbarSlot == -1) {
                    finishRestockOrFail("No hotbar slot free for Ender Chest placement.");
                    return;
                }
                restockPulledFromContainer = false;
                restockInventoryFull = false;
                restockLootNoChangeRetries = 0;
                restockWaitTicks = 0;
                restockPhase = RestockPhase.CLEAR_SPOT;
                return;
            }
        }

        finishRestockOrFail(restockKind == RestockKind.TNT
                ? "Out of TNT and no shulker or Ender Chest restock source found."
                : "Out of pickaxes and no shulker or Ender Chest restock source found.");
    }

    private void tickRestockClearSpot() {
        if (restockSpot == null) {
            restockPhase = RestockPhase.INIT;
            return;
        }

        // Clear the container slot (unless it already holds our target container) and
        // the block above its lid.
        BlockState spotState = mc.level.getBlockState(restockSpot);
        BlockState lidState = mc.level.getBlockState(restockSpot.above());

        boolean expectedContainer = isTargetContainerBlock(spotState);

        if (!spotState.canBeReplaced() && !expectedContainer) {
            minePositions(List.of(restockSpot), true);
            return;
        }
        if (!lidState.canBeReplaced()) {
            minePositions(List.of(restockSpot.above()), true);
            return;
        }

        // Ensure solid support underneath the container spot (TNT or netherrack) and
        // seal adjacent lava.
        BlockPos support = restockSpot.below();
        if (autoFillLava.get()) {
            sealLavaAndFire(List.of(restockSpot, restockSpot.above(), support));
        }
        BlockState supportState = mc.level.getBlockState(support);
        if (supportState.canBeReplaced() || !supportState.getFluidState().isEmpty()) {
            placeSupportTargets(List.of(support));
            return;
        }

        if (expectedContainer) {
            restockWaitTicks = 0;
            restockPhase = RestockPhase.OPEN_CONTAINER;
            return;
        }

        if (new AABB(restockSpot).intersects(mc.player.getBoundingBox())) {
            BlockPos stand = mc.player.blockPosition();
            applyCenteringSteer(stand.getX() + 0.5, stand.getZ() + 0.5, mc.player.getDirection());
            return;
        }
        if (restockContainerHotbarSlot == -1 || !isValidContainerItemInHotbar(restockContainerHotbarSlot)) {
            restockPhase = RestockPhase.INIT;
            return;
        }
        if (PlacementUtils.place(restockSpot, restockContainerHotbarSlot, rotate.get(), 0, true, true, false,
                Mode.Normal)) {
            restockPlacedByUs = true;
            restockDelayTicks = Math.max(2, inventoryDelay.get() + 1);
            restockWaitTicks = 0;
        } else if (++restockWaitTicks > 25) {
            restockWaitTicks = 0;
            restockPhase = RestockPhase.INIT;
        }
    }

    private void tickRestockOpenContainer() {
        BlockState spotState = mc.level.getBlockState(restockSpot);
        boolean isContainer = isTargetContainerBlock(spotState);

        if (!isContainer) {
            if (++restockWaitTicks > 40) {
                restockWaitTicks = 0;
                restockPhase = RestockPhase.CLEAR_SPOT;
            }
            return;
        }

        if (isMatchingContainerScreenOpen()) {
            restockWaitTicks = 0;
            restockLootNoChangeRetries = 0;
            restockPhase = RestockPhase.LOOT_CONTAINER;
            return;
        }

        // Wait briefly if another open screen is already waiting for
        // ContainerSetContent syncId.
        if (mc.gui.screen() != null) {
            if (++restockWaitTicks > 40) {
                closeScreen();
                restockWaitTicks = 0;
            }
            return;
        }

        syncId = -1;
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(restockSpot), Direction.UP, restockSpot, false);
        Runnable open = () -> mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit);
        if (rotate.get())
            Rotations.rotate(Rotations.getYaw(restockSpot), Rotations.getPitch(restockSpot), open);
        else
            open.run();
        restockDelayTicks = Math.max(4, inventoryDelay.get() + 2);
    }

    private void tickRestockLootContainer() {
        Container container = openContainerInventory();
        if (container == null) {
            restockPhase = RestockPhase.OPEN_CONTAINER;
            return;
        }

        if (restockUsingEnderChest) {
            // Pull up to echestMaxShulkers TNT shulkers (or loose TNT / pickaxes) while
            // keeping 1 slot free for EChest pickup.
            int maxShulkers = echestMaxShulkers.get();
            int carriedTntShulkers = restockKind == RestockKind.TNT ? countItemStacks(this::containsTnt) : 0;
            boolean tntShulkerCapReached = restockKind == RestockKind.TNT
                    && (echestShulkersPulled >= maxShulkers || carriedTntShulkers >= maxShulkers);

            int empty = countEmptyMainInventorySlots();
            if (!tntShulkerCapReached) {
                for (int i = 0; i < container.getContainerSize(); i++) {
                    ItemStack stack = container.getItem(i);
                    if (stack.isEmpty())
                        continue;

                    boolean isTntShulker = restockKind == RestockKind.TNT && searchShulkers.get() && containsTnt(stack);
                    boolean fits = empty > 1
                            || (stack.isStackable() && mergeableCapacityFor(stack) >= stack.getCount());
                    boolean want;
                    if (restockKind == RestockKind.TNT) {
                        want = fits && (isTntShulker
                                || (stack.is(Items.TNT) && countItem(s -> s.is(Items.TNT)) < tntRestockTarget.get()));
                    } else {
                        want = empty > 1
                                && (isHealthyPickaxe(stack) || (searchShulkers.get() && containsHealthyPickaxe(stack)));
                    }
                    if (!want)
                        continue;

                    LootOutcome outcome = tryPullFromOpenContainer(container, i);
                    if (outcome == LootOutcome.BUSY_BUDGET || outcome == LootOutcome.NO_CHANGE_WAIT) {
                        return;
                    }
                    if (outcome == LootOutcome.NO_CHANGE_GIVE_UP) {
                        break;
                    }
                    if (isTntShulker)
                        echestShulkersPulled++;
                    return;
                }
                if (!restockPulledAny && empty > 1) {
                    restockEnderChestExhausted = true;
                } else if (empty <= 1) {
                    restockInventoryFull = true;
                }
            }
            advanceRestockToBreak();
            return;
        }

        // Keep >= 1 free inventory slot so the broken shulker can always be picked up.
        boolean needMore = restockKind == RestockKind.TNT
                ? countItem(s -> s.is(Items.TNT)) < tntRestockTarget.get()
                : countHealthyPickaxes() <= savePickaxes.get();

        if (needMore) {
            int empty = countEmptyMainInventorySlots();
            boolean containerHasWanted = false;
            for (int i = 0; i < container.getContainerSize(); i++) {
                ItemStack stack = container.getItem(i);
                boolean want = restockKind == RestockKind.TNT ? stack.is(Items.TNT) : isHealthyPickaxe(stack);
                if (!want)
                    continue;
                containerHasWanted = true;

                boolean fits = empty > 1 || (stack.isStackable() && mergeableCapacityFor(stack) >= stack.getCount());
                if (!fits)
                    continue;

                LootOutcome outcome = tryPullFromOpenContainer(container, i);
                if (outcome == LootOutcome.BUSY_BUDGET || outcome == LootOutcome.NO_CHANGE_WAIT) {
                    return;
                }
                if (outcome == LootOutcome.NO_CHANGE_GIVE_UP) {
                    break;
                }
                return;
            }

            if (containerHasWanted && empty <= 1) {
                if ((dropExcessTrash.get() || ejectEmptyShulkers.get()) && !findTrashSlotsToThrow().isEmpty()) {
                    // Purge trash before breaking so a non-empty shulker isn't lost on the floor.
                    closeScreen();
                    restockDelayTicks = Math.max(4, inventoryDelay.get() + 2);
                    restockPhase = RestockPhase.INIT;
                    startThrowTrash(ModuleState.RESTOCK);
                    return;
                }
                restockInventoryFull = true;
            }
        }

        restockEmptiedShulker = !restockUsingEnderChest && isContainerInventoryEmpty(container);
        advanceRestockToBreak();
    }

    private LootOutcome tryPullFromOpenContainer(Container container, int slot) {
        if (InventoryManager.clickBudget(1) == 0) {
            restockDelayTicks = 1;
            return LootOutcome.BUSY_BUDGET;
        }
        ItemStack before = container.getItem(slot).copy();
        InvUtils.shiftClick().slotId(slot);
        InventoryManager.parkCursor();
        ItemStack after = container.getItem(slot);
        boolean moved = after.getCount() < before.getCount()
                || !ItemStack.isSameItemSameComponents(before, after);
        if (!moved) {
            if (++restockLootNoChangeRetries < 5) {
                restockDelayTicks = Math.max(2, inventoryDelay.get() + 1);
                return LootOutcome.NO_CHANGE_WAIT;
            }
            return LootOutcome.NO_CHANGE_GIVE_UP;
        }
        restockLootNoChangeRetries = 0;
        restockPulledAny = true;
        restockPulledFromContainer = true;
        restockDelayTicks = Math.max(1, inventoryDelay.get());
        return LootOutcome.PULLED;
    }

    private void advanceRestockToBreak() {
        closeScreen();
        restockDelayTicks = Math.max(4, inventoryDelay.get() + 2);
        restockPhase = RestockPhase.BREAK_CONTAINER;
        restockWaitTicks = 0;
    }

    private void tickRestockBreakContainer() {
        if (mc.gui.screen() != null) {
            closeScreen();
            restockDelayTicks = Math.max(2, inventoryDelay.get());
            return;
        }
        BlockState state = mc.level.getBlockState(restockSpot);
        boolean isContainer = isTargetContainerBlock(state);

        // Guard strictly so we NEVER break the TNT underneath after container pops!
        if (!isContainer) {
            restockWaitTicks = 0;
            restockPickupClearTicks = 0;
            restockPhase = RestockPhase.PICKUP_CONTAINER;
            return;
        }

        int toolSlot = findAndStageBestToolSlot(state, restockUsingEnderChest && preferSilkEchest.get());
        if (toolSlot != -1 && mc.player.getInventory().getSelectedSlot() != toolSlot) {
            InvUtils.swap(toolSlot, false);
        }
        Runnable mine = () -> BlockUtils.breakBlock(restockSpot, true);
        if (rotate.get())
            Rotations.rotate(Rotations.getYaw(restockSpot), Rotations.getPitch(restockSpot), mine);
        else
            mine.run();
    }

    private void tickRestockPickupContainer() {
        List<ItemEntity> drops = new ArrayList<>();
        AABB search = new AABB(restockSpot).inflate(3.5, 2.0, 3.5);
        for (ItemEntity e : mc.level.getEntitiesOfClass(ItemEntity.class, search,
                entity -> entity.isAlive() && !entity.isRemoved())) {
            ItemStack dropStack = e.getItem();
            Item item = dropStack.getItem();
            boolean ignoreDrop = shouldIgnoreRestockPickupDrop(
                    dropStack, ejectEmptyShulkers.get(), restockUsingEnderChest, restockEmptiedShulker);
            if (!ignoreDrop && (Utils.isShulker(item) || item == Items.ENDER_CHEST || item == Items.TNT)) {
                drops.add(e);
            }
        }

        restockWaitTicks++;
        if (!drops.isEmpty()) {
            restockPickupClearTicks = 0;
            ItemEntity nearest = drops.getFirst();
            double bestDistSq = mc.player.distanceToSqr(nearest.getX(), nearest.getY(), nearest.getZ());
            for (int i = 1; i < drops.size(); i++) {
                ItemEntity cand = drops.get(i);
                double dSq = mc.player.distanceToSqr(cand.getX(), cand.getY(), cand.getZ());
                if (dSq < bestDistSq) {
                    bestDistSq = dSq;
                    nearest = cand;
                }
            }

            steerTowardPickup(nearest);
            if (restockWaitTicks < 75)
                return;

            input.stop();
            if (countEmptyMainInventorySlots() == 0
                    && (dropExcessTrash.get() || ejectEmptyShulkers.get())
                    && !findTrashSlotsToThrow().isEmpty()) {
                restockWaitTicks = 0;
                startThrowTrash(ModuleState.RESTOCK);
                return;
            }
        } else {
            input.stop();
            // Wait long enough for 6b6t server drop-entity spawn & pickup confirmation
            // before leaving.
            if (restockWaitTicks < 8 || ++restockPickupClearTicks < 4)
                return;
        }

        input.stop();
        if (restockKind == RestockKind.TNT) {
            int tnt = countItem(s -> s.is(Items.TNT));
            boolean moreShulkerOrEcWork = tnt < tntRestockTarget.get()
                    && !restockInventoryFull
                    && hasPotentialTntRestockSource()
                    && (restockUsingEnderChest || restockPulledFromContainer);
            if (moreShulkerOrEcWork) {
                prepareNextRestockContainerCycle();
                return;
            }
            if (tnt == 0) {
                outOfTntStop("Out of TNT after checking available shulkers and Ender Chest.");
                return;
            }
        } else if (restockKind == RestockKind.PICKAXE && countHealthyPickaxes() <= savePickaxes.get()) {
            boolean moreWork = !restockInventoryFull
                    && hasPotentialPickaxeRestockSource()
                    && (restockUsingEnderChest || restockPulledFromContainer);
            if (moreWork) {
                prepareNextRestockContainerCycle();
                return;
            }
            if (countHealthyPickaxes() == 0) {
                error("Out of usable pickaxes after restock attempt.");
                toggle();
                return;
            }
        }

        finishRestock();
    }

    private void prepareNextRestockContainerCycle() {
        restockSpot = null;
        restockPlacedByUs = false;
        restockEmptiedShulker = false;
        restockContainerHotbarSlot = -1;
        restockPulledFromContainer = false;
        restockPhase = RestockPhase.INIT;
    }

    private void steerTowardPickup(ItemEntity drop) {
        double dx = drop.getX() - mc.player.getX();
        double dz = drop.getZ() - mc.player.getZ();
        double horizSq = dx * dx + dz * dz;
        if (horizSq <= 0.35 * 0.35) {
            input.stop();
            return;
        }
        BlockPos dropFloor = BlockPos.containing(drop.getX(), drop.getY() - 0.5, drop.getZ());
        if (mc.level.getBlockState(dropFloor).canBeReplaced()
                || !mc.level.getBlockState(dropFloor).getFluidState().isEmpty()) {
            input.stop();
            return;
        }
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        mc.player.setYRot(yaw);
        input.setState(true, false, false, false, false, false, false);
        mc.player.setSprinting(false);
    }

    private void finishRestock() {
        resetRestockState();
        resetGhostBlockCheck();
        if (mc.player != null) {
            lastProgressX = mc.player.getX();
            lastProgressZ = mc.player.getZ();
        }
        moduleState = ModuleState.TUNNEL;
    }

    private void finishRestockOrFail(String reason) {
        if (restockKind == RestockKind.TNT && countItem(s -> s.is(Items.TNT)) > 0) {
            warning(reason + " Continuing with remaining TNT.");
            finishRestock();
        } else {
            outOfTntStop(reason);
        }
    }

    private boolean isMatchingContainerScreenOpen() {
        if (syncId <= 0)
            return false;
        if (restockUsingEnderChest) {
            return mc.gui.screen() instanceof ContainerScreen screen && screen.getMenu().containerId == syncId;
        }
        return mc.gui.screen() instanceof ShulkerBoxScreen screen && screen.getMenu().containerId == syncId;
    }

    private Container openContainerInventory() {
        if (syncId <= 0)
            return null;
        if (restockUsingEnderChest && mc.gui.screen() instanceof ContainerScreen cs
                && cs.getMenu().containerId == syncId) {
            return cs.getMenu().getContainer();
        }
        if (!restockUsingEnderChest && mc.gui.screen() instanceof ShulkerBoxScreen ss
                && ss.getMenu().containerId == syncId) {
            return ((ShulkerBoxMenuAccessor) ss.getMenu()).meteor$getContainer();
        }
        return null;
    }

    private void closeScreen() {
        syncId = -1;
        if (mc.player != null && mc.gui.screen() != null) {
            mc.player.closeContainer();
        }
    }

    private boolean isValidContainerItemInHotbar(int slot) {
        if (slot < 0 || slot > 8)
            return false;
        Item item = mc.player.getInventory().getItem(slot).getItem();
        return restockUsingEnderChest ? item == Items.ENDER_CHEST : Utils.isShulker(item);
    }

    // =========================================================================
    // Inventory & Range Queries
    // =========================================================================

    private int findAndStageBestToolSlot(BlockState state, boolean preferSilk) {
        int bestSlot = -1;
        double bestScore = -1.0;

        for (int i = 0; i < 36; i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            if (stack.isEmpty())
                continue;
            if (stack.isDamageableItem() && isPickaxeStack(stack) && !isHealthyPickaxe(stack))
                continue;

            double score = AutoTool.getScore(
                    stack,
                    state,
                    false,
                    false,
                    preferSilk ? AutoTool.EnchantPreference.SilkTouch : AutoTool.EnchantPreference.None,
                    s -> true);
            if (preferSilk && Utils.hasEnchantment(stack, Enchantments.SILK_TOUCH))
                score += 100_000.0;
            if (score > bestScore) {
                bestScore = score;
                bestSlot = i;
            }
        }

        if (bestSlot == -1)
            return mc.player.getInventory().getSelectedSlot();
        if (bestSlot < 9)
            return bestSlot;

        int hotbarTarget = ensureHotbarSlot(bestSlot);
        return hotbarTarget != -1 ? hotbarTarget : mc.player.getInventory().getSelectedSlot();
    }

    private int ensureHotbarSlot(int invSlot) {
        if (invSlot < 9)
            return invSlot;
        int free = -1;
        for (int i = 0; i < 9; i++) {
            if (DeepSwapManager.get().reserved(i))
                continue;
            ItemStack s = mc.player.getInventory().getItem(i);
            if (s.isEmpty()) {
                free = i;
                break;
            }
            if (free == -1 && !isPickaxeStack(s) && !s.is(Items.TNT) && !s.is(Items.ENDER_CHEST)
                    && !Utils.isShulker(s.getItem())) {
                free = i;
            }
        }
        if (free == -1) {
            for (int i = 0; i < 9; i++) {
                if (!DeepSwapManager.get().reserved(i)) {
                    free = i;
                    break;
                }
            }
        }
        if (free == -1 || InventoryManager.clickBudget(1) == 0)
            return -1;
        return DeepSwapManager.get().swapIntoHotbar(invSlot, free) ? free : -1;
    }

    private int findTntPlaceSlot() {
        if (offhandTnt.get() && mc.player.getOffhandItem().is(Items.TNT))
            return SlotUtils.OFFHAND;
        int hotbar = findHotbarSlot(s -> s.is(Items.TNT));
        if (hotbar != -1)
            return hotbar;
        int inv = findInventorySlot(s -> s.is(Items.TNT));
        return inv != -1 ? ensureHotbarSlot(inv) : -1;
    }

    private int findLavaFillSlot() {
        if (isLavaFillItem(mc.player.getOffhandItem().getItem()))
            return SlotUtils.OFFHAND;
        int hotbar = findHotbarSlot(s -> isLavaFillItem(s.getItem()));
        if (hotbar != -1)
            return hotbar;
        int inv = findInventorySlot(s -> isLavaFillItem(s.getItem()));
        if (inv != -1)
            return ensureHotbarSlot(inv);
        return fallbackLavaTnt.get() ? findTntPlaceSlot() : -1;
    }

    private int findHotbarSlot(Predicate<ItemStack> pred) {
        return findSlot(9, pred);
    }

    private int findInventorySlot(Predicate<ItemStack> pred) {
        return findSlot(36, pred);
    }

    private int findSlot(int limit, Predicate<ItemStack> pred) {
        for (int i = 0; i < limit; i++) {
            if (pred.test(mc.player.getInventory().getItem(i)))
                return i;
        }
        return -1;
    }

    private int findBestInventoryTntShulker() {
        return findLeastFullShulker(s -> s.is(Items.TNT), true);
    }

    private int findBestInventoryPickaxeShulker() {
        return findLeastFullShulker(this::isHealthyPickaxe, false);
    }

    private int findLeastFullShulker(Predicate<ItemStack> match, boolean sumStackCount) {
        int bestSlot = -1;
        int bestUnits = Integer.MAX_VALUE;
        for (int i = 0; i < 36; i++) {
            int units = countInShulker(mc.player.getInventory().getItem(i), match, sumStackCount);
            if (units > 0 && units < bestUnits) {
                bestUnits = units;
                bestSlot = i;
            }
        }
        return bestSlot;
    }

    private int countInShulker(ItemStack shulker, Predicate<ItemStack> match, boolean sumStackCount) {
        if (!Utils.isShulker(shulker.getItem()))
            return 0;
        int total = 0;
        for (ItemStack inner : THMUtils.getContainerContents(shulker)) {
            if (match.test(inner)) {
                total += sumStackCount ? inner.getCount() : 1;
            }
        }
        return total;
    }

    private int countItem(Predicate<ItemStack> pred) {
        int count = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack s = mc.player.getInventory().getItem(i);
            if (pred.test(s))
                count += s.getCount();
        }
        ItemStack off = mc.player.getOffhandItem();
        if (pred.test(off))
            count += off.getCount();
        return count;
    }

    private int countItemStacks(Predicate<ItemStack> pred) {
        int stacks = 0;
        for (int i = 0; i < 36; i++) {
            if (pred.test(mc.player.getInventory().getItem(i)))
                stacks++;
        }
        return stacks;
    }

    private int countEmptyMainInventorySlots() {
        return countItemStacks(ItemStack::isEmpty);
    }

    private int mergeableCapacityFor(ItemStack stack) {
        if (!stack.isStackable())
            return 0;
        int cap = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack existing = mc.player.getInventory().getItem(i);
            if (ItemStack.isSameItemSameComponents(existing, stack)
                    && existing.getCount() < existing.getMaxStackSize()) {
                cap += existing.getMaxStackSize() - existing.getCount();
            }
        }
        return cap;
    }

    private boolean isWithinMineRange(BlockPos pos) {
        return isWithinReach(pos, mineRange.get());
    }

    private boolean isWithinPlaceRange(BlockPos pos) {
        return isWithinReach(pos, placeRange.get());
    }

    private boolean isWithinReach(BlockPos pos, double configuredRange) {
        double reach = Math.min(configuredRange, 5.2);
        return mc.level.getWorldBorder().isWithinBounds(pos)
                && RangeUtils.isInRange(reach, pos);
    }

    private boolean isInstamineable(BlockPos pos, BlockState state, int slot) {
        if (mc.player.isCreative())
            return true;
        ItemStack prev = mc.player.getMainHandItem();
        ItemStack tool = mc.player.getInventory().getItem(slot);
        // Estimate break speed directly with target tool without mutating player
        // inventory.
        float hardness = state.getDestroySpeed(mc.level, pos);
        if (hardness < 0.0f)
            return false;
        if (hardness == 0.0f)
            return true;
        float speed = tool.getDestroySpeed(state);
        if (speed > 1.0f) {
            int eff = Utils.getEnchantmentLevel(tool, Enchantments.EFFICIENCY);
            if (eff > 0)
                speed += eff * eff + 1;
        }
        if (mc.player.hasEffect(net.minecraft.world.effect.MobEffects.HASTE)) {
            speed *= 1.0f
                    + (mc.player.getEffect(net.minecraft.world.effect.MobEffects.HASTE).getAmplifier() + 1) * 0.2f;
        }
        if (!mc.player.onGround())
            speed /= 5.0f;
        if (mc.player.isEyeInFluid(FluidTags.WATER))
            speed /= 5.0f;
        float divisor = (!state.requiresCorrectToolForDrops() || tool.isCorrectToolForDrops(state)) ? 30.0f : 100.0f;
        return (speed / hardness / divisor) >= 1.0f && (!mc.gameMode.isDestroying() || tool == prev);
    }

    private boolean isBreakableBlock(BlockPos pos, BlockState state) {
        if (state.isAir() || !state.getFluidState().isEmpty())
            return false;
        if (state.getDestroySpeed(mc.level, pos) < 0.0f)
            return false;
        if (state.is(Blocks.NETHER_PORTAL) || state.is(Blocks.END_PORTAL) || state.is(Blocks.END_PORTAL_FRAME))
            return false;
        return !mc.player.blockActionRestricted(mc.level, pos, mc.gameMode.getPlayerMode());
    }

    private boolean isFluidLavaOrWater(BlockPos pos) {
        BlockState state = mc.level.getBlockState(pos);
        return state.getFluidState().is(FluidTags.LAVA) || state.getFluidState().is(FluidTags.WATER);
    }

    private boolean isPassableAir(BlockPos pos) {
        BlockState state = mc.level.getBlockState(pos);
        return state.getFluidState().isEmpty() && state.getCollisionShape(mc.level, pos).isEmpty();
    }

    private static float directionYaw(Direction dir) {
        return switch (dir) {
            case SOUTH -> 0.0f;
            case WEST -> 90.0f;
            case NORTH -> 180.0f;
            case EAST -> -90.0f;
            default -> 0.0f;
        };
    }

    // =========================================================================
    // Render 3D Path Highlight + Region + Active Targets
    // =========================================================================

    @EventHandler
    private void onRender3D(Render3DEvent event) {
        if (mc.level == null || mc.player == null)
            return;
        if (!isActive() && !previewWhenDisabled.get())
            return;

        List<Segment> path = getOrBuildPath();
        if (path.isEmpty())
            return;

        if (renderRegion.get()) {
            Bounds b = Bounds.of(corner1.get(), corner2.get());
            Color rc = regionColor.get();
            RenderUtilsTHM.renderBox(
                    event,
                    b.minX(), b.minY(), b.minZ(),
                    b.maxX() + 1.0, b.maxY() + 3.0, b.maxZ() + 1.0,
                    rc, rc, ShapeMode.Lines);

            Color cc = cornerColor.get();
            scratchCornerSide.set(cc.r, cc.g, cc.b, Math.min(80, Math.max(25, cc.a / 4)));
            int[] xs = b.minX() == b.maxX() ? new int[] { b.minX() } : new int[] { b.minX(), b.maxX() };
            int[] zs = b.minZ() == b.maxZ() ? new int[] { b.minZ() } : new int[] { b.minZ(), b.maxZ() };
            BlockPos startBlock = path.getFirst().start();
            for (int cx : xs) {
                for (int cz : zs) {
                    if (b.maxY() > b.minY()) {
                        RenderUtilsTHM.renderBox(
                                event,
                                cx, b.minY(), cz,
                                cx + 1.0, b.maxY() + 1.0, cz + 1.0,
                                scratchCornerSide, cc, ShapeMode.Lines);
                    }
                    if (!startBlock.equals(new BlockPos(cx, b.minY(), cz))) {
                        RenderUtilsTHM.renderBox(
                                event,
                                cx, b.minY(), cz,
                                cx + 1.0, b.minY() + 1.0, cz + 1.0,
                                scratchCornerSide, cc, ShapeMode.Both);
                    }
                    if (b.maxY() > b.minY() && !startBlock.equals(new BlockPos(cx, b.maxY(), cz))) {
                        RenderUtilsTHM.renderBox(
                                event,
                                cx, b.maxY(), cz,
                                cx + 1.0, b.maxY() + 1.0, cz + 1.0,
                                scratchCornerSide, cc, ShapeMode.Both);
                    }
                }
            }

            Color sc = startBlockColor.get();
            scratchStartSide.set(sc.r, sc.g, sc.b, Math.min(110, Math.max(40, sc.a / 3)));
            RenderUtilsTHM.renderBox(
                    event,
                    startBlock.getX(), startBlock.getY(), startBlock.getZ(),
                    startBlock.getX() + 1.0, startBlock.getY() + 1.0, startBlock.getZ() + 1.0,
                    scratchStartSide, sc, ShapeMode.Both);
        }

        if (renderPath.get()) {
            PathCursor previewCursor;
            if (isActive()) {
                previewCursor = cursor;
            } else if (resumeMode.get() == ResumeMode.NearestOnPath) {
                ResumeResult res = TntTunnelPlanner.findResumeCursor(path, mc.player.position());
                previewCursor = res != null ? res.cursor() : new PathCursor(0, 0);
            } else {
                previewCursor = new PathCursor(0, 0);
            }

            Color pc = pathColor.get();
            if (showFullPath.get()) {
                List<Vec3> fullLine = TntTunnelPlanner.samplePreviewPolyline(path, new PathCursor(0, 0), 1_000_000.0);
                scratchFaintPath.set(pc.r, pc.g, pc.b, Math.max(45, pc.a / 4));
                renderPolyline(event, fullLine, scratchFaintPath);
            }

            List<Vec3> polyline = TntTunnelPlanner.samplePreviewPolyline(path, previewCursor, pathPreviewBlocks.get());
            renderPolyline(event, polyline, pc);
        }

        if (isActive() && renderActiveTargets.get()) {
            RenderUtilsTHM.renderBlockSet(event, renderMineSet, mineSideColor.get(), mineLineColor.get(),
                    shapeMode.get());
            RenderUtilsTHM.renderBlockSet(event, renderTntSet, tntSideColor.get(), tntLineColor.get(), shapeMode.get());
            RenderUtilsTHM.renderBlockSet(event, renderLavaSet, lavaSideColor.get(), lavaLineColor.get(),
                    shapeMode.get());
        }
    }

    private static void renderPolyline(Render3DEvent event, List<Vec3> polyline, Color color) {
        for (int i = 0; i + 1 < polyline.size(); i++) {
            Vec3 a = polyline.get(i);
            Vec3 c = polyline.get(i + 1);
            RenderUtilsTHM.renderLine(event, a.x, a.y, a.z, c.x, c.y, c.z, color);
        }
    }

    // =========================================================================
    // Helper Records & Input Controller
    // =========================================================================

    private record PendingDig(long sentAtNanos) {
    }

    private record SpeedMineSnapshot(
            boolean wasActive,
            SpeedMine.Mode mode,
            ListMode filter,
            List<Block> blocks,
            boolean instamine,
            boolean grimBypass) {
    }

    private static final class DoubleMineTarget {
        final BlockPos pos;
        final BlockState state;
        final Direction dir;
        int startTick;
        int nextStopTick;
        int stopRetries;

        DoubleMineTarget(BlockPos pos, BlockState state) {
            this.pos = pos;
            this.state = state;
            this.dir = RangeUtils.nearestFace(pos);
        }
    }

    private static final class CustomPlayerInput extends ClientInput {
        private boolean forward;
        private boolean backward;
        private boolean left;
        private boolean right;
        private boolean jump;
        private boolean sneak;
        private boolean sprint;

        CustomPlayerInput() {
            sync();
            moveVector = Vec2.ZERO;
        }

        void setState(boolean forward, boolean backward, boolean left, boolean right, boolean jump, boolean sneak,
                boolean sprint) {
            if (this.forward == forward && this.backward == backward && this.left == left
                    && this.right == right && this.jump == jump && this.sneak == sneak && this.sprint == sprint) {
                return;
            }
            this.forward = forward;
            this.backward = backward;
            this.left = left;
            this.right = right;
            this.jump = jump;
            this.sneak = sneak;
            this.sprint = sprint;
            sync();
        }

        void left(boolean v) {
            setState(forward, backward, v, right, jump, sneak, sprint);
        }

        void right(boolean v) {
            setState(forward, backward, left, v, jump, sneak, sprint);
        }

        void jump(boolean v) {
            setState(forward, backward, left, right, v, sneak, sprint);
        }

        void stop() {
            setState(false, false, false, false, false, false, false);
            moveVector = Vec2.ZERO;
            if (MeteorClient.mc.player != null) {
                MeteorClient.mc.player.setSprinting(false);
            }
        }

        float forwardAmount() {
            return (forward ? 1.0f : 0.0f) - (backward ? 1.0f : 0.0f);
        }

        float sidewaysAmount() {
            return (left ? 1.0f : 0.0f) - (right ? 1.0f : 0.0f);
        }

        @Override
        public void tick() {
            moveVector = new Vec2(sidewaysAmount(), forwardAmount()).normalized();
        }

        private void sync() {
            keyPresses = new Input(forward, backward, left, right, jump, sneak, sprint);
        }
    }
}
