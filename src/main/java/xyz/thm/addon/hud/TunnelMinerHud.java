/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */







package xyz.thm.addon.hud;

import meteordevelopment.meteorclient.systems.hud.HudElement;
import meteordevelopment.meteorclient.systems.hud.HudElementInfo;
import meteordevelopment.meteorclient.systems.hud.HudRenderer;
import meteordevelopment.meteorclient.utils.render.color.Color;
import xyz.thm.addon.THMAddon;
import xyz.thm.addon.modules.TunnelMinerModule;

public class TunnelMinerHud extends HudElement {
    public static final HudElementInfo<TunnelMinerHud> INFO = new HudElementInfo<>(THMAddon.HUD_GROUP, "tunnel-miner-hud", "Displays Tunnel Miner stats.", TunnelMinerHud::new);

    public TunnelMinerHud() {
        super(INFO);
    }

    private String text;
    private long textBuiltAt;

    @Override
    public void render(HudRenderer renderer) {
        TunnelMinerModule miner = TunnelMinerModule.INSTANCE;
        if (miner == null || !miner.isActive()) {
            text = null;
            setSize(renderer.textWidth("Tunnel Miner: Inactive", true), renderer.textHeight(true));
            renderer.text("Tunnel Miner: Inactive", x, y, Color.GRAY, true);
            return;
        }

        long now = System.nanoTime();
        if (text == null || now - textBuiltAt >= 1_000_000_000L) {
            double eta = miner.getEtaSeconds();
            int blocksLeft = miner.getBlocksLeft();
            if (eta < 0) text = "Tunnel: " + blocksLeft + " blocks left";
            else {
                String time = eta >= 3600 ? String.format("%.2fh", eta / 3600.0)
                    : eta >= 60 ? String.format("%.1fm", eta / 60.0)
                    : String.format("%.0fs", eta);
                text = "Tunnel: " + blocksLeft + " blocks left (ETA: " + time + ")";
            }
            textBuiltAt = now;
        }

        setSize(renderer.textWidth(text, true), renderer.textHeight(true));
        renderer.text(text, x, y, Color.WHITE, true);
    }
}
