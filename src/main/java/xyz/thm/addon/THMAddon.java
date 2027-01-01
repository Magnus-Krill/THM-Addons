/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */







package xyz.thm.addon;

import com.mojang.logging.LogUtils;
import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.addons.GithubRepo;
import meteordevelopment.meteorclient.addons.MeteorAddon;
import meteordevelopment.meteorclient.commands.Commands;
import meteordevelopment.meteorclient.gui.GuiThemes;
import meteordevelopment.meteorclient.gui.tabs.Tabs;
import meteordevelopment.meteorclient.systems.hud.Hud;
import meteordevelopment.meteorclient.systems.hud.HudGroup;
import meteordevelopment.meteorclient.systems.modules.Category;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.Utils;
import meteordevelopment.meteorclient.utils.notebot.decoder.SongDecoders;
import meteordevelopment.meteorclient.utils.render.DisplayItemUtils;
import meteordevelopment.meteorclient.utils.render.color.Color;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.metadata.ModMetadata;
import net.minecraft.SharedConstants;
import net.minecraft.world.item.Items;
import org.slf4j.Logger;
import xyz.thm.addon.commands.*;
import xyz.thm.addon.gui.EmoteWheelScreen;
import xyz.thm.addon.gui.themes.*;
import xyz.thm.addon.gui.themes.bephax.BepGuiTheme;
import xyz.thm.addon.hud.*;
import xyz.thm.addon.modules.*;
import xyz.thm.addon.system.THMTab;
import xyz.thm.addon.utils.*;
import xyz.thm.addon.utils.kitbot.KitbotAvailabilityTracker;
import xyz.thm.addon.utils.kitbot.KitbotChatRouter;
import xyz.thm.addon.utils.kitbot.KitbotKitCatalog;
import xyz.thm.addon.utils.server.OnlinePlayers;
import xyz.thm.addon.utils.server.QuickReconnect;
import xyz.thm.addon.utils.server.ServerReconnectService;
import xyz.thm.addon.utils.server.ServerStatusHandler;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

public class THMAddon extends MeteorAddon implements ClientModInitializer {
    public static final String MOD_ID = "thm-addon";
    public static ModMetadata MOD_META;
    public static final Logger LOG = LogUtils.getLogger();
    public static final Category CATEGORY = new Category("THMAddon");
    public static final ModMetadata METADATA;
    public static final String VERSION;
    public static final Category MAIN;
    public static final Category PVP;
    public static final HudGroup HUD_GROUP = new HudGroup("THM");
    public static final Color THMSideColor = new Color(145, 60, 255, 75);
    public static final Color THMColor = new Color(145, 60, 255, 255);

    static {METADATA = FabricLoader.getInstance().getModContainer(MOD_ID).orElseThrow().getMetadata();
        VERSION = METADATA.getVersion().getFriendlyString();
        MAIN = new Category("THM Highway", () -> DisplayItemUtils.toStack(Items.OBSIDIAN));
        PVP = new Category("THM PVP", () -> DisplayItemUtils.toStack(Items.END_CRYSTAL));}

    public static File GetConfigFile(String key, String filename) {
        return new File(new File(new File(new File(MeteorClient.FOLDER, "thm"), key), Utils.getFileWorldName()), filename);
    }
    @Override
    public void onInitializeClient() {
        ClientLifecycleEvents.CLIENT_STARTED.register(mc -> AddonUpdater.checkOnStartup());
        ClientTickEvents.END_CLIENT_TICK.register(AddonUpdater::promptOnTitle);
        EmoteWheelScreen.registerKey();
        ClientTickEvents.END_CLIENT_TICK.register(EmoteWheelScreen::openOnKey);
    }

    @Override
    public void onInitialize() {
        LOG.info("[THM/Init] Initializing THM Addon {}; Minecraft={}", VERSION, SharedConstants.getCurrentVersion().name());
        FabricLoader loader = FabricLoader.getInstance();

        record ModOption(String modId, String displayName, String url) {}
        record RequiredMod(String groupName, String downloadUrl, ModOption... options) {}
        String Version = SharedConstants.getCurrentVersion().name();

        List<RequiredMod> required = List.of(
            new RequiredMod("Baritone",
                "https://meteorclient.com/api/downloadBaritone?version=" + Version,
                new ModOption("baritone-meteor", "Baritone Meteor Fork (Recommended)", null),
                new ModOption("baritone", "Baritone (Original)", null)
            )
            // Add more RequiredMod entries here as needed
        );

        List<RequiredMod> missing = new ArrayList<>();
        for (RequiredMod req : required) {
            boolean anyLoaded = Arrays.stream(req.options())
                .anyMatch(opt -> loader.isModLoaded(opt.modId()));
            if (!anyLoaded) missing.add(req);
        }

        if (!missing.isEmpty()) {
            StringBuilder msg = new StringBuilder("THM Addon is missing required dependencies:\n\n");
            List<String> downloadUrls = new ArrayList<>();

            for (RequiredMod req : missing) {
                if (req.options().length == 1) {
                    msg.append("- ").append(req.options()[0].displayName()).append("\n\n");
                } else {
                    msg.append(req.groupName()).append(" - install one of:\n");
                    for (ModOption opt : req.options()) {
                        msg.append("  - ").append(opt.displayName()).append("\n");
                    }
                    msg.append("\n");
                }

                // Only add download URL if the group has one declared
                if (req.downloadUrl() != null && !req.downloadUrl().isEmpty()) {
                    downloadUrls.add(req.downloadUrl());
                }
            }

            boolean hasDownload = !downloadUrls.isEmpty();
            String downloadUrl = hasDownload ? downloadUrls.getFirst() : null;
            msg.append("The game will now close.");

            String depList = missing.stream().map(RequiredMod::groupName).collect(Collectors.joining(", "));
            LOG.error("[THM Addon] Missing dependencies: {}", depList);

            if (!StartupDialog.show("THM Addon - Missing Dependencies", msg.toString(), downloadUrl)) {
                // Nothing could be shown (no display at all): say it where it can still be read.
                LOG.error("[THM Addon] Could not show a popup. {}", msg.toString().replace('\n', ' '));
                System.err.println(msg);
                if (hasDownload) StartupDialog.openBrowser(downloadUrl);
            }

            System.exit(1);
        }

        MOD_META = FabricLoader.getInstance().getModContainer(MOD_ID).orElseThrow().getMetadata();
        ServerStatusHandler.getInstance();
        ServerReconnectService.getInstance();
        QuickReconnect.init();
        OnlinePlayers.initialize();
        KitbotAvailabilityTracker.getInstance();
        KitbotChatRouter.getInstance();
        KitbotKitCatalog.getKits();
        StatsScreenshotChatGuard.getInstance();
        ThmMembers.initialize();
        CapeManager.initialize();
        TotemTracker.initialize();
        ChunkResync.init();
        Emotes.init();
        PacketPlaceTracker.init();
        PingTracker.init();
        InventoryManager.getInstance();
        SwapManager.get();
        DeepSwapManager.get();

        LOG.info("[THM/Init] Services initialized; registering modules");

        // Modules
        Modules.get().add(new HighwayTraveler());
        HighwayBuilderTHM highwayBuilder = new HighwayBuilderTHM();
        Modules.get().add(highwayBuilder);
        Modules.get().add(new HighwayCoordinator());
        Modules.get().add(new HotbarManager());
        HighwayPresetManager.initialize(highwayBuilder);
        Modules.get().add(new AxisViewer());
        Modules.get().add(new DiscordNotifs());
        Modules.get().add(new THMScaffold());
        Modules.get().add(new ShulkerOverview());
        Modules.get().add(new Nuker());
        Modules.get().add(new PaketLimiter());
        Modules.get().add(new PacketLoggerTHM());
        Modules.get().add(new ChannelLogger());
        Modules.get().add(new UnfocusedFpsLimiter());
        Modules.get().add(new AntiConcrete());
        Modules.get().add(new AntiConcreteDetection());
        Modules.get().add(new AntiFeetPlace());
        Modules.get().add(new AntiMine());
        Modules.get().add(new HoleJitter());
        Modules.get().add(new PvpSync());
        Modules.get().add(new PearlOut());
        Modules.get().add(new SpearCounter());
        Modules.get().add(new Warp());
        Modules.get().add(new AutoMace());
        Modules.get().add(new MaceRocketTest());
        Modules.get().add(new AutoConcrete());
        Modules.get().add(new Speedmine());
        Modules.get().add(new AutoTrapPlus());
        Modules.get().add(new AutoIgnore());
        Modules.get().add(new ArmorNotify());
        Modules.get().add(new BetterEchestFarmer());
        Modules.get().add(new Surround());
        Modules.get().add(new AntiPhase());
        Modules.get().add(new CrystalAura());
        Modules.get().add(new Mainhand());
        Modules.get().add(new Phase());
        Modules.get().add(new AutoPortal());
        Modules.get().add(new DiscordRPC());
        Modules.get().add(new TunnelMinerModule());
        Modules.get().add(new ElytraRoute());
        Modules.get().add(new SignRender());
        Modules.get().add(new AfkLogout());
        Modules.get().add(new FriendsSyncModule());
        Modules.get().add(new FlightBypass());
        Modules.get().add(new KitbotFrontend());
        Modules.get().add(new THMStashMover());
        Modules.get().add(new Loadouts());
        Modules.get().add(new NotebotStealer());
        SongDecoders.registerDecoder("notebot", new FutureSongDecoder());
        FutureSongDecoder.importFutureSongs();
        // Baritone is a hard requirement (checked above), so these need no availability guard.
        Modules.get().add(new THMHwyMonitor());
        Modules.get().add(new HighwayTools());
        Modules.get().add(new BetterBaritoneBuild());
        Modules.get().add(new HubCleaner());

        LOG.info("[THM/Init] Modules registered; registering commands and HUD");

        //Commands
        Commands.add(new Center());
        Commands.add(new EclipCommand());
        Commands.add(new EmoteCommand());
        Commands.add(new DesyncCommand());
        Commands.add(new UUIDCommand());
        Commands.add(new ServerInfoCommand());
        Commands.add(new THMStashMoverCommand());
        Commands.add(new Loadout());


        MeteorClient.EVENT_BUS.subscribe(RenderUtilsTHM.class);

        //Hud
        Hud.get().register(OnlineFriendsList.INFO);
        Hud.get().register(DubCounter.INFO);
        Hud.get().register(HighwayHud.INFO);
        Hud.get().register(HighwayLengthHud.INFO);
        Hud.get().register(WelcomerHud.INFO);
        Hud.get().register(CrystalMetrics.INFO);
        Hud.get().register(MemberHud.INFO);
        Hud.get().register(KosHud.INFO);
        Hud.get().register(TunnelMinerHud.INFO);
        Hud.get().register(ElytraFlightHud.INFO);
        Hud.get().register(AfkLogoutHud.INFO);
        Hud.get().register(ItemCounterHud.INFO);
        Hud.get().register(THMStashMoverPairHud.INFO);
        Hud.get().register(TotemPopHud.INFO);
        Hud.get().register(PlayerListHud.INFO);
        Hud.get().register(PacketsHud.INFO);
        Hud.get().register(FpsHud.INFO);

        LOG.info("[THM/Init] Commands and HUD registered; registering themes");

        //Themes
        GuiThemes.add(new DarkTheme());
        GuiThemes.add(new SnowyTheme());
        GuiThemes.add(new LambdaTheme());
        GuiThemes.add(new StardustTheme());
        GuiThemes.add(new MidnightTheme());
        GuiThemes.add(new MonochromeTheme());
        GuiThemes.add(new Nether());
        GuiThemes.add(new ThmTheme());
        if (!loader.isModLoaded("bephax")) GuiThemes.add(new BepGuiTheme());
        GuiThemes.add(new VioletGlassTheme());
        GuiThemes.add(new LiquidGlassTheme());

        //System/Tab
        Tabs.add(new THMTab());
        LocalClientBridge.start(highwayBuilder);
        LOG.info("[THM/Init] Addon registration complete; themes/tab registered, bozeLoaded={}", loader.isModLoaded("boze-loader"));

    }

    @Override
    public void onRegisterCategories() {

        Modules.registerCategory(MAIN);
        Modules.registerCategory(PVP);
    }

    @Override
    public String getPackage() {
        return "xyz.thm.addon";
    }

    @Override
    public String getWebsite() {
        return "https://github.com/Magnus-Krill/THM-Addons";
    }

    @Override
    public GithubRepo getRepo() {
        String branch = FabricLoader
            .getInstance()
            .getModContainer("thm-addon")
            .get().getMetadata()
            .getCustomValue("github:branch")
            .getAsString().trim();
        return branch.isEmpty() ? null : new GithubRepo("Magnus-Krill", "THM-Addons", branch, null);
    }

    @Override
    public String getCommit() {
        String commit = FabricLoader
            .getInstance()
            .getModContainer("thm-addon")
            .get().getMetadata()
            .getCustomValue("github:sha")
            .getAsString();
        return commit.isEmpty() ? null : commit.trim();
    }


    private static void addOptionalModule(String className) {
        try {
            Object instance = Class.forName(className).getDeclaredConstructor().newInstance();
            if (instance instanceof meteordevelopment.meteorclient.systems.modules.Module module) {
                Modules.get().add(module);
            }
        } catch (ClassNotFoundException ignored) {
        } catch (ReflectiveOperationException | LinkageError e) {
            LOG.warn("Failed to load optional module {}", className, e);
        }
    }
}
