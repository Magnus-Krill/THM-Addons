/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */






package xyz.thm.addon.gui;

import meteordevelopment.meteorclient.gui.GuiTheme;
import meteordevelopment.meteorclient.gui.themes.meteor.MeteorGuiTheme;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.utils.render.color.Color;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.ARGB;
import xyz.thm.addon.gui.themes.LiquidGlassTheme;
import xyz.thm.addon.gui.themes.ThmTheme;
import xyz.thm.addon.gui.themes.VioletGlassTheme;
import xyz.thm.addon.gui.themes.bephax.BepGuiTheme;
import xyz.thm.addon.gui.themes.bephax.BepRender;

/** A GUI theme's window and button shapes for the vanilla title screen. Radii are in window pixels. */
record MenuLook(double radius, double buttonRadius, Color header, Color body, Color outline, Color headerLine,
                Color button, Color buttonHover, Color buttonOutline, Color buttonOutlineHover,
                Color text, Color accent, boolean glass) {
    private static final String CATPPUCCIN = "me.pindour.catppuccin.gui.themes.catppuccin.CatppuccinGuiTheme";

    /** Null means the classic THM chrome. */
    static MenuLook of(GuiTheme theme) {
        if (theme instanceof BepGuiTheme t) {
            return new MenuLook(t.radius(), t.radius(), t.headerBackground.get(), t.windowBackground.get(), null, t.accentColor.get(),
                t.widgetBackground.get(), t.widgetBackground.get(false, true), t.outlineColor.get(), t.outlineColor.get(false, true),
                t.textColor.get(), t.accentColor.get(), false);
        }
        if (theme instanceof LiquidGlassTheme t) {
            Color body = t.backgroundColor.get();
            return new MenuLook(t.scale(17), t.scale(10), body, body, null, t.outlineColor.get(false, true),
                body, t.backgroundColor.get(false, true), t.outlineColor.get(), t.outlineColor.get(false, true),
                t.textColor.get(), t.accentColor.get(), true);
        }
        if (theme instanceof VioletGlassTheme t) {
            return new MenuLook(t.scale(8), t.scale(9), t.headerColor.get(), t.backgroundColor.get(), t.outlineColor.get(),
                t.accentColor.get(), t.backgroundColor.get(), t.backgroundColor.get(false, true),
                t.outlineColor.get(), t.outlineColor.get(false, true), t.textColor.get(), t.accentColor.get(), false);
        }
        if (theme instanceof MeteorGuiTheme t && !(theme instanceof ThmTheme)) {
            return new MenuLook(0, 0, t.accentColor.get(), t.backgroundColor.get(), null, null,
                t.backgroundColor.get(), t.backgroundColor.get(false, true), t.outlineColor.get(), t.outlineColor.get(false, true),
                t.textColor.get(), t.accentColor.get(), false);
        }
        if (theme.getClass().getName().equals(CATPPUCCIN)) return catppuccin(theme);
        return null;
    }

    // Catppuccin is optional, so its theme is read reflectively.
    @SuppressWarnings("unchecked")
    private static MenuLook catppuccin(GuiTheme theme) {
        try {
            Class<?> type = theme.getClass();
            double opacity = Math.clamp((double) type.getMethod("windowOpacity").invoke(theme), 0, 1);
            Color body = color(theme, "mantleColor").copy();
            body.a = (int) Math.round(body.a * opacity);
            Object background = type.getField("backgroundColor").get(theme);
            Object outline = type.getField("outlineColor").get(theme);
            var state = background.getClass().getMethod("get", boolean.class, boolean.class);
            double radius = theme.scale(((Setting<Integer>) type.getField("cornerRadius").get(theme)).get());
            double small = theme.scale(((Setting<Integer>) type.getField("smallCornerRadius").get(theme)).get());
            return new MenuLook(radius, small, color(theme, "crustColor"), body, null, null,
                (Color) state.invoke(background, false, false), (Color) state.invoke(background, false, true),
                (Color) state.invoke(outline, false, false), (Color) state.invoke(outline, false, true),
                color(theme, "textColor"), color(theme, "accentColor"), false);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    private static Color color(GuiTheme theme, String method) throws ReflectiveOperationException {
        return (Color) theme.getClass().getMethod(method).invoke(theme);
    }

    static int argb(Color c) {
        return ARGB.color(c.a, c.r, c.g, c.b);
    }

    /** Window frame in GUI coordinates; {@code headerHeight} is the title bar height. */
    void window(GuiGraphicsExtractor context, int x1, int y1, int x2, int y2, int headerHeight, boolean glassBehind) {
        double s = pushPixels(context);
        BepRender.QuadSink sink = sink(context);
        double x = x1 * s, y = y1 * s, w = (x2 - x1) * s, h = (y2 - y1) * s, hh = headerHeight * s, radius = pixels(this.radius, s);
        double line = Math.max(1, Math.round(s / 2));
        if (!glassBehind) {
            BepRender.fill(sink, x, y, w, hh, radius, BepRender.TOP, header);
            BepRender.fill(sink, x, y + hh, w, h - hh, radius, BepRender.BOTTOM, body);
            if (outline != null) BepRender.outline(sink, x, y, w, h, radius, line, BepRender.ALL, outline);
        }
        if (headerLine != null) sink.quad(x + radius, y + hh - line, w - radius * 2, line, headerLine);
        context.pose().popMatrix();
    }

    void button(GuiGraphicsExtractor context, int x1, int y1, int x2, int y2, boolean hovered) {
        double s = pushPixels(context);
        BepRender.QuadSink sink = sink(context);
        double x = x1 * s, y = y1 * s, w = (x2 - x1) * s, h = (y2 - y1) * s;
        double r = Math.min(pixels(buttonRadius, s), h / 2);
        BepRender.fill(sink, x, y, w, h, r, BepRender.ALL, hovered ? buttonHover : button);
        BepRender.outline(sink, x, y, w, h, r, Math.max(1, Math.round(s / 2)), BepRender.ALL,
            hovered ? buttonOutlineHover : buttonOutline);
        context.pose().popMatrix();
    }

    // Title-screen widgets are about 1.5x larger than click GUI widgets at GUI scale 1.
    static double pixels(double meteorPixels, double guiScale) {
        return meteorPixels * guiScale / 1.5;
    }

    // Switches to window pixels so corners match the click GUI; callers pop the matrix.
    private static double pushPixels(GuiGraphicsExtractor context) {
        float s = (float) Minecraft.getInstance().getWindow().getGuiScale();
        context.pose().pushMatrix();
        context.pose().scale(1 / s, 1 / s);
        return s;
    }

    private static BepRender.QuadSink sink(GuiGraphicsExtractor context) {
        return (x, y, w, h, color) -> context.fill((int) Math.round(x), (int) Math.round(y),
            (int) Math.round(x + w), (int) Math.round(y + h), argb(color));
    }
}
