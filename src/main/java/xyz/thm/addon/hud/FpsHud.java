/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.hud;

import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.hud.HudElement;
import meteordevelopment.meteorclient.systems.hud.HudElementInfo;
import meteordevelopment.meteorclient.systems.hud.HudRenderer;
import meteordevelopment.meteorclient.systems.hud.elements.TextHud;
import xyz.thm.addon.THMAddon;

public class FpsHud extends HudElement {
    public static final HudElementInfo<FpsHud> INFO = new HudElementInfo<>(
        THMAddon.HUD_GROUP, "fps-hud", "Shows the FPS of every single frame.", FpsHud::new);

    private static final long SECOND = 1_000_000_000L;

    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Boolean> average = sgGeneral.add(new BoolSetting.Builder()
        .name("average")
        .description("Counts the frames of the last second instead of timing the last one.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Integer> updateDelay = sgGeneral.add(new IntSetting.Builder()
        .name("update-delay")
        .description("Milliseconds between updates; 0 updates every frame.")
        .defaultValue(0)
        .min(0)
        .sliderMax(1000)
        .build()
    );

    private final Setting<Boolean> shadow = sgGeneral.add(new BoolSetting.Builder()
        .name("shadow")
        .description("Renders shadow behind text.")
        .defaultValue(true)
        .build()
    );

    private final LongArrayFIFOQueue frames = new LongArrayFIFOQueue();
    private long lastFrame = System.nanoTime();
    private long lastUpdate = lastFrame - SECOND;
    private String fps = "0";

    public FpsHud() {
        super(INFO);
    }

    @Override
    public void render(HudRenderer renderer) {
        long now = System.nanoTime();
        frames.enqueue(now);
        while (now - frames.firstLong() >= SECOND) frames.dequeueLong();

        if (now - lastUpdate >= updateDelay.get() * 1_000_000L) {
            fps = Long.toString(average.get() ? frames.size() : SECOND / Math.max(1, now - lastFrame));
            lastUpdate = now;
        }
        lastFrame = now;

        double end = renderer.text("FPS: ", x, y, TextHud.getSectionColor(0), shadow.get());
        end = renderer.text(fps, end, y, TextHud.getSectionColor(1), shadow.get());
        setSize(end - x, renderer.textHeight(shadow.get()));
    }
}
