/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */







package xyz.thm.addon.gui;

import meteordevelopment.meteorclient.gui.GuiTheme;
import meteordevelopment.meteorclient.gui.GuiThemes;
import meteordevelopment.meteorclient.gui.WidgetScreen;
import meteordevelopment.meteorclient.gui.WindowScreen;
import meteordevelopment.meteorclient.gui.widgets.WKeybind;
import meteordevelopment.meteorclient.gui.widgets.WLabel;
import meteordevelopment.meteorclient.gui.widgets.containers.WHorizontalList;
import meteordevelopment.meteorclient.gui.widgets.containers.WTable;
import meteordevelopment.meteorclient.gui.widgets.containers.WVerticalList;
import meteordevelopment.meteorclient.gui.widgets.input.WDropdown;
import meteordevelopment.meteorclient.gui.widgets.input.WTextBox;
import meteordevelopment.meteorclient.gui.widgets.pressable.WButton;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.settings.Settings;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import net.minecraft.client.gui.screens.Screen;
import org.lwjgl.sdl.SDLMouse;
import xyz.thm.addon.hud.HighwayHud;
import xyz.thm.addon.modules.HighwayBuilderTHM;
import xyz.thm.addon.modules.HighwayCoordinator;
import xyz.thm.addon.settings.DropdownDescriptions;
import xyz.thm.addon.system.THMSystem;
import xyz.thm.addon.utils.HighwayPresetManager;
import xyz.thm.addon.utils.TimeFormat;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.*;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/** Tabbed control screen for HighwayBuilder: status, start/stop, profiles, per-area settings and search. */
public class HighwayBuilderScreen extends WindowScreen {
    private static final String BASICS = "Basics", ALL = "All";
    private static final String[] BASIC_SETTINGS = {
        "auto-align", "width", "height", "floor", "railings", "blocks-to-place",
        "blocks-per-tick", "adaptive-mining", "placements-per-tick", "adaptive-placements", "packet", "packet-mode",
        "check-behind", "pause-on-lag", "use-thm-speed",
        "food-restock", "mine-ender-chests", "save-ender-chests"
    };

    // Kept between openings so you come back to the tab you were using.
    private static String activeTab = BASICS;
    private static String selectedCustomPreset = "";
    private static String presetStatus = "";

    private final HighwayBuilderTHM module;
    private final Map<String, Settings> tabs = new LinkedHashMap<>();
    private WLabel statusLabel, statsLabel, rateLabel;
    private WButton toggleButton, pauseButton, coordinatorButton;
    private WVerticalList content;
    private String search = "";
    private int shownAdaptiveWrites;

    public HighwayBuilderScreen(GuiTheme theme, HighwayBuilderTHM module) {
        super(theme, module.title);
        this.module = module;

        tabs.put(BASICS, view(BASICS, BASIC_SETTINGS));
        for (SettingGroup group : module.settingsView()) tabs.put(group.name, view(group));
        tabs.put(ALL, module.settings);
        if (!tabs.containsKey(activeTab)) activeTab = BASICS;
    }

    // Module fields of each theme's module screen class, found once.
    private static final Map<Class<?>, List<Field>> MODULE_FIELDS = new HashMap<>();

    /**
     * Any theme's module screen for HighwayBuilder becomes this one. Found by the module the screen holds,
     * because themes build their own module screens (Meteor's ModuleScreen, CatppuccinModuleScreen, ...).
     */
    public static Screen replaceModuleScreen(Screen screen) {
        if (!(screen instanceof WidgetScreen) || screen instanceof HighwayBuilderScreen) return screen;
        if (!screen.getClass().getSimpleName().endsWith("ModuleScreen")) return screen;
        if (THMSystem.get() == null || !THMSystem.get().tabbedHighwayGui.get()) return screen;

        HighwayBuilderTHM builder = Modules.get().get(HighwayBuilderTHM.class);
        if (builder == null || !holdsModule(screen, builder)) return screen;
        return new HighwayBuilderScreen(GuiThemes.get(), builder);
    }

    private static boolean holdsModule(Screen screen, Module module) {
        for (Field field : MODULE_FIELDS.computeIfAbsent(screen.getClass(), HighwayBuilderScreen::moduleFields)) {
            try {
                if (field.get(screen) == module) return true;
            } catch (IllegalAccessException ignored) {
            }
        }
        return false;
    }

    private static List<Field> moduleFields(Class<?> type) {
        List<Field> fields = new ArrayList<>();
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field field : c.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) || !Module.class.isAssignableFrom(field.getType())) continue;
                try {
                    field.setAccessible(true);
                    fields.add(field);
                } catch (RuntimeException ignored) {
                }
            }
        }
        return fields;
    }

    /** Views over settings that stay owned by the module, so editing and saving are unchanged. */
    private Settings view(String name, String[] settingNames) {
        Settings view = new Settings();
        SettingGroup group = view.createGroup(name);
        for (String settingName : settingNames) {
            Setting<?> setting = module.settings.get(settingName);
            if (setting != null) group.add(setting);
        }
        return view;
    }

    private Settings view(SettingGroup source) {
        Settings view = new Settings();
        SettingGroup group = view.createGroup(source.name);
        for (Setting<?> setting : source) group.add(setting);
        return view;
    }

    @Override
    public void initWidgets() {
        statusLabel = add(theme.label("")).expandX().widget();
        statsLabel = add(theme.label("")).expandX().widget();
        rateLabel = add(theme.label("")).expandX().widget();
        updateStatus();

        WHorizontalList controls = add(theme.horizontalList()).expandX().widget();
        toggleButton = controls.add(theme.button(module.isActive() ? "Stop builder" : "Start builder")).expandX().widget();
        toggleButton.action = () -> {
            if (module.isManuallyPaused()) module.stopPausedBuilder();
            else module.toggle();
            updateStatus();
        };
        pauseButton = controls.add(theme.button("Pause builder")).expandX().widget();
        pauseButton.action = () -> {
            if (module.isReturningFromPause()) module.cancelPauseReturn();
            else if (module.isManuallyPaused()) module.continuePausedBuilder();
            else module.pauseBuilder();
            updateStatus();
        };
        coordinatorButton = controls.add(theme.button("Find free highway")).expandX().widget();
        coordinatorButton.tooltip = "Travels to the end of your highway, or of a free one from KitBot, and starts building.";
        coordinatorButton.action = () -> {
            Modules.get().get(HighwayCoordinator.class).toggle();
            updateStatus();
        };
//        WButton rates = controls.add(theme.button("Toggle block rate debug")).expandX().widget();
//        rates.tooltip = "Starts or stops one chat update per second.";
//        rates.action = module::toggleBlockRateDebug;
        updateStatus();

        WHorizontalList profiles = add(theme.horizontalList()).expandX().widget();
        profiles.add(theme.label("Profile:"));
        for (THMSystem.Mode mode : THMSystem.Mode.values()) {
            WButton button = profiles.add(theme.button(mode.name())).expandX().widget();
            button.tooltip = THMSystem.get().mode.get() == mode ? "Active profile" : "Apply this profile";
            button.action = () -> {
                THMSystem.get().mode.set(mode);
                THMSystem.get().applyProfile();
                reload();
            };
        }

        List<String> customPresets = HighwayPresetManager.names();
        if (!customPresets.isEmpty()) {
            if (!customPresets.contains(selectedCustomPreset)) selectedCustomPreset = customPresets.getFirst();
            WHorizontalList customProfiles = add(theme.horizontalList()).expandX().widget();
            customProfiles.add(theme.label("Custom preset:"));
            WDropdown<String> presetSelect = customProfiles
                .add(theme.dropdown(customPresets.toArray(String[]::new), selectedCustomPreset))
                .expandX()
                .widget();
            presetSelect.action = () -> selectedCustomPreset = presetSelect.get();
            DropdownDescriptions.configure(presetSelect, value -> "Use this saved highway preset.");
            WButton applyPreset = customProfiles.add(theme.button("Apply")).widget();
            applyPreset.action = () -> {
                selectedCustomPreset = presetSelect.get();
                presetStatus = HighwayPresetManager.apply(selectedCustomPreset)
                    ? "Applied " + selectedCustomPreset + "."
                    : "Preset not found.";
                reload();
            };
        }

        WButton savePresetButton = add(theme.button("Save current preset")).expandX().widget();
        savePresetButton.action = () -> mc.gui.setScreen(new PresetNameScreen());
        if (!presetStatus.isEmpty()) add(theme.label(presetStatus)).expandX();

        add(theme.horizontalSeparator()).expandX();

        WTable tabRow = add(theme.table()).expandX().widget();
        int i = 0;
        for (String name : tabs.keySet()) {
            WButton tab = tabRow.add(theme.button(name)).expandX().widget();
            if (name.equals(activeTab)) tab.tooltip = "Open tab";
            tab.action = () -> {
                activeTab = name;
                reload();
            };
            if (++i % 4 == 0) tabRow.row();
        }

        WHorizontalList searchRow = add(theme.horizontalList()).expandX().widget();
        searchRow.add(theme.label("Search:"));
        WTextBox searchBox = searchRow.add(theme.textBox("", "all settings")).expandX().widget();

        add(theme.horizontalSeparator()).expandX();

        // Only the results are rebuilt while typing, so the search box keeps focus.
        content = add(theme.verticalList()).expandX().widget();
        fillContent("");
        searchBox.action = () -> fillContent(searchBox.get().trim());

        add(theme.horizontalSeparator()).expandX();

        WButton classic = add(theme.button("Classic settings list")).expandX().widget();
        classic.tooltip = "Switch back to Meteor's list; change it again in the THM tab.";
        classic.action = () -> {
            THMSystem.get().tabbedHighwayGui.set(false);
            mc.gui.setScreen(theme.moduleScreen(module));
        };

        WHorizontalList bind = add(theme.horizontalList()).expandX().widget();
        bind.add(theme.label("Bind:"));
        WKeybind keybind = bind.add(theme.keybind(module.keybind)).expandX().widget();
        keybind.actionOnSet = () -> Modules.get().setModuleToBind(module);
    }

    private void fillContent(String search) {
        this.search = search;
        shownAdaptiveWrites = module.adaptiveRateWrites();
        content.clear();

        if (search.isEmpty()) {
            content.add(theme.settings(tabs.get(activeTab), "")).expandX();
            return;
        }

        // Searching looks through every group, but only groups with a hit are listed.
        Settings results = new Settings();
        int hits = 0;
        for (SettingGroup group : module.settingsView()) {
            SettingGroup matches = null;
            for (Setting<?> setting : group) {
                if (!matches(setting, search)) continue;
                if (matches == null) matches = results.createGroup(group.name);
                matches.add(setting);
                hits++;
            }
        }

        if (hits == 0) content.add(theme.label("No setting matches \"" + search + "\".")).expandX();
        else content.add(theme.settings(results, search)).expandX();
    }

    private static boolean matches(Setting<?> setting, String search) {
        return setting.title.toLowerCase(Locale.ROOT).contains(search.toLowerCase(Locale.ROOT));
    }

    @Override
    public void tick() {
        super.tick();
        // Live labels can invalidate the layout while a slider is using its current bounds.
        if (mouseHeld()) return;
        updateStatus();

        // Settings.tick would rebuild the list from every group, dropping the tab and search.
        boolean visibilityChanged = false;
        for (SettingGroup group : module.settings) {
            for (Setting<?> setting : group) {
                boolean visible = setting.isVisible();
                if (visible != setting.lastWasVisible) visibilityChanged = true;
                setting.lastWasVisible = visible;
            }
        }
        boolean adaptiveMoved = module.adaptiveRateWrites() != shownAdaptiveWrites;
        if (visibilityChanged || adaptiveMoved) fillContent(search);
    }

    private static boolean mouseHeld() {
        return (SDLMouse.SDL_GetMouseState(null, (java.nio.FloatBuffer) null) & SDLMouse.SDL_BUTTON_LMASK) != 0;
    }

    private void updateStatus() {
        if (statusLabel == null) return;

        if (toggleButton != null) {
            toggleButton.set(module.isActive() || module.isManuallyPaused() ? "Stop builder" : "Start builder");
            toggleButton.tooltip = module.isManuallyPaused() ? "Finish the saved session without returning." : null;
        }
        if (pauseButton != null) {
            pauseButton.set(module.isReturningFromPause() ? "Cancel return"
                : module.isManuallyPaused() ? "Continue builder" : "Pause builder");
            pauseButton.tooltip = module.isReturningFromPause() ? "Stop returning and keep the builder paused."
                : module.isManuallyPaused() ? "Return to the saved position and resume building."
                : "Save statistics and the return position, then release movement controls.";
        }
        HighwayCoordinator coordinator = Modules.get().get(HighwayCoordinator.class);
        if (coordinatorButton != null) coordinatorButton.set(coordinator.isActive() ? "Cancel search" : "Find free highway");
        statusLabel.set(coordinator.isActive() ? coordinator.status() : module.isManuallyPaused()
            ? module.isReturningFromPause() ? "Returning to paused position" : "Paused"
            : module.isActive()
            ? String.format(Locale.ROOT, "%s  -  heading %s", module.currentStateName(), module.dir == null ? "?" : module.dir.toString())
            : "Off");
        statsLabel.set(String.format(Locale.ROOT, "placed %d   broken %d   Dug %.1f/s   Paved %.1f/s",
            module.blocksPlaced, module.blocksBroken, module.getMeasuredBreaksPerSecond(), module.getMeasuredPlacesPerSecond()));
        rateLabel.set(String.format(Locale.ROOT, "mine %.1f/tick   place %.1f/tick   restock %s",
            module.currentMineRate(), module.currentPlaceRate(),
            TimeFormat.eta(HighwayHud.getRestockBlocks(), module.getMeasuredPlacesPerSecond())));
    }

    private final class PresetNameScreen extends WindowScreen {
        private WTextBox name;
        private WLabel error;

        private PresetNameScreen() {
            super(HighwayBuilderScreen.this.theme, "Save HighwayBuilder preset");
        }

        @Override
        public void initWidgets() {
            name = add(theme.textBox("", "preset name")).minWidth(260).expandX().widget();
            name.setFocused(true);
            error = add(theme.label("")).expandX().widget();

            WHorizontalList actions = add(theme.horizontalList()).expandX().widget();
            WButton save = actions.add(theme.button("Save")).expandX().widget();
            actions.add(theme.button("Cancel")).expandX().widget().action = this::onClose;
            save.action = this::save;
            enterAction = this::save;
        }

        private void save() {
            try {
                selectedCustomPreset = HighwayPresetManager.save(name.get());
                presetStatus = "Saved " + selectedCustomPreset + ".json.";
                HighwayBuilderScreen.this.reload();
                onClose();
            } catch (IOException e) {
                error.set(e.getMessage() == null ? "Could not save preset." : e.getMessage());
            }
        }
    }
}
