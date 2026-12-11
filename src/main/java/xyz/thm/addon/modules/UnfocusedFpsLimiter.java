/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */







package xyz.thm.addon.modules;

import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.OptionInstance;
import net.minecraft.sounds.SoundSource;
import xyz.thm.addon.THMAddon;


public class UnfocusedFpsLimiter extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Integer> unfocusedFps = sgGeneral.add(new IntSetting.Builder()
        .name("unfocused-fps")
        .description("The FPS limit when the game window is not focused.")
        .defaultValue(30)
        .min(1)
        .max(260)
        .sliderRange(1, 260)
        .build()
    );

    private final Setting<Boolean> limitSound = sgGeneral.add(new BoolSetting.Builder()
        .name("limit-sound")
        .description("Limits the sound volume when the game window is not focused.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> soundVolume = sgGeneral.add(new IntSetting.Builder()
        .name("sound-volume")
        .description("The sound volume percentage when the game window is not focused (0-100%).")
        .defaultValue(50)
        .min(0)
        .max(100)
        .sliderRange(0, 100)
        .visible(() -> limitSound.get())
        .build()
    );

    // Master volume from before the window lost focus; null while focused.
    private Double restoreVolume;

    public UnfocusedFpsLimiter() {
        super(THMAddon.MAIN, "unfocused-fps", "Limits the FPS and optionally sound when the game is unfocused or not the main task.");
    }

    // Caps the effective limit only, so the framerate option itself stays editable.
    public int limit(int fps) {
        return isActive() && !mc.isWindowActive() ? Math.min(fps, unfocusedFps.get()) : fps;
    }

    @Override
    public void onDeactivate() {
        restoreVolume();
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.isWindowActive() || !limitSound.get()) {
            restoreVolume();
            return;
        }
        OptionInstance<Double> master = mc.options.getSoundSourceOptionInstance(SoundSource.MASTER);
        if (restoreVolume == null) restoreVolume = master.get();
        double target = soundVolume.get() / 100.0;
        if (Math.abs(master.get() - target) > 0.01) master.set(target);
    }

    private void restoreVolume() {
        if (restoreVolume == null) return;
        mc.options.getSoundSourceOptionInstance(SoundSource.MASTER).set(restoreVolume);
        restoreVolume = null;
    }
}
