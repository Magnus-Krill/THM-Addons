/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */







package xyz.thm.addon.gui;

import meteordevelopment.meteorclient.gui.GuiTheme;
import meteordevelopment.meteorclient.gui.GuiThemes;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.PlainTextButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.ServerList;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.util.ARGB;
import xyz.thm.addon.THMAddon;
import xyz.thm.addon.gui.themes.LiquidGlassTheme;
import xyz.thm.addon.mixin.accessor.GuiThemesAccessor;
import xyz.thm.addon.system.THMSystem;
import xyz.thm.addon.utils.THMUtils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

// ponytail: ported from BleachHack's BleachTitleScreen/ParticleManager/Particle/Window - an
// OS-window-styled frame (same chrome as BleachHack's gui/window/Window.java, recolored to
// THMAddon.THMColor/THMSideColor) wrapping the title screen's actual buttons, which
// TitleScreenMenuMixin repositions into it and ButtonWidgetStyleMixin re-skins. Everything here
// is plain DrawContext.fill/text - same cost as any other GUI widget, no custom GL state - so
// it doesn't add meaningfully to title screen render time.
public class MainMenuFx {
    public static final String JOIN_6B6T = "Join 6b6t";

    public static void join6b6t(Screen parent, Minecraft client) {
        if (!client.allowsMultiplayer()) return;
        ServerList servers = new ServerList(client);
        servers.load();
        ServerData target = new ServerData("6b6t", "6b6t.org", ServerData.Type.OTHER);
        for (int i = 0; i < servers.size(); i++) {
            ServerData server = servers.get(i);
            if (THMUtils.is6b6tAddress(server.ip)) {
                target = server;
                break;
            }
        }
        ConnectScreen.startConnecting(parent, client, ServerAddress.parseString(target.ip.strip()), target, false, null);
    }

    // Brand colors are now live and player-editable from the THM tab (THMSystem.thmColor /
    // thmSideColor); these read the current setting each call (fall back to the THMAddon defaults
    // if the system isn't up yet). The main color is the "line" color (border/title bar/buttons/
    // text/particles), the side color the translucent "fill" color (window body) - the same
    // line/side split THM's block-ESP renders use. All ARGB ints (getPacked() returns ARGB).
    private static int thmColor() {
        THMSystem sys = THMSystem.get();
        return sys != null ? sys.thmColor.get().getPacked() : THMAddon.THMColor.getPacked();
    }

    private static int thmSide() {
        THMSystem sys = THMSystem.get();
        return sys != null ? sys.thmSideColor.get().getPacked() : THMAddon.THMSideColor.getPacked();
    }

    // Public so the THM Meteor theme (ThmTheme / ThmChrome) reuses the exact same window chrome
    // colors when restyling Meteor's own GUI to match this window - recomputed live from thmColor().
    public static int borderTop()      { return ARGB.srgbLerp(0.3f, 0xff000000, thmColor()); }
    public static int borderBottom()   { return thmColor(); }
    public static int titlebarLeft()   { return ARGB.srgbLerp(0.75f, 0xff000000, thmColor()); }
    public static int titlebarRight()  { return ARGB.srgbLerp(0.55f, 0xff000000, thmColor()); }
    // Body/fill is the side color directly (already a translucent tint, like the block side color);
    // it sits over a blurred backdrop so a see-through pane stays readable.
    public static int bodyFill()       { return thmSide(); }
    public static int buttonFill()     { return withAlpha(ARGB.srgbLerp(0.7f, 0xff000000, thmColor()), 0xe0); }
    public static int buttonFillHover(){ return withAlpha(thmColor(), 0xe0); }

    public static final String FOLLOW_THEME = "GUI Theme";

    public static String[] windowStyles() {
        String[] names = GuiThemes.getNames();
        String[] styles = new String[names.length + 1];
        styles[0] = FOLLOW_THEME;
        System.arraycopy(names, 0, styles, 1, names.length);
        return styles;
    }

    // Set each title-screen frame by GuiBackgroundMixin; the window then skips its own body and border.
    private static boolean glassDrawn;

    private static GuiTheme windowTheme() {
        THMSystem sys = THMSystem.get();
        String style = sys == null ? FOLLOW_THEME : sys.mainMenuStyle.get();
        for (GuiTheme theme : GuiThemesAccessor.thm$getThemes()) {
            if (theme.name.equals(style)) return theme;
        }
        return GuiThemes.get();
    }

    // Resolved at most every 100 ms; Catppuccin is read reflectively.
    private static MenuLook look;
    private static long lookAt;

    private static MenuLook look() {
        long now = System.nanoTime();
        if (now - lookAt > 100_000_000L) {
            look = MenuLook.of(windowTheme());
            lookAt = now;
        }
        return look;
    }

    private static int accent() {
        MenuLook l = look();
        return l == null ? thmColor() : MenuLook.argb(l.accent());
    }

    /** Draws the Liquid Glass pane behind the title window; false when another style applies. */
    public static boolean drawGlass(int[] bounds) {
        glassDrawn = windowTheme() instanceof LiquidGlassTheme theme
            && theme.drawWindowGlass(bounds[0], bounds[1], bounds[2] - bounds[0], bounds[3] - bounds[1], windowRadius());
        return glassDrawn;
    }

    /** Corner radius of the title window in window pixels. */
    public static double windowRadius() {
        MenuLook l = look();
        return l == null ? 0 : MenuLook.pixels(l.radius(), Minecraft.getInstance().getWindow().getGuiScale());
    }

    // Header text above the buttons - edit this to change it. Defaults to "Minecraft" (the
    // word the vanilla logo it replaces used to show).
    private static final String HEADER_TEXT = "Minecraft";
    private static final float HEADER_SCALE = 3f;

    private static final List<Particle> particles = new ArrayList<>();
    private static final Random RAND = new Random();

    // Shader-only preview toggle. Static/unpersisted (a dev/design aid, resets on relaunch);
    // lives here rather than in the mixin so MainMenuSettingsScreen can flip it on. Read by
    // TitleScreenMenuMixin to strip the UI down to just the shader background.
    public static boolean previewMode = false;

    public static void tick(int mouseX, int mouseY) {
        if (!THMSystem.get().mainMenuParticles.get()) return;

        particles.add(new Particle(mouseX, mouseY));
        particles.removeIf(Particle::update);
    }

    /** Window bounds matching BleachHack's own layout: centered, 3/4 of the screen. */
    public static int[] windowBounds(int screenWidth, int screenHeight) {
        return new int[] {
            screenWidth / 8, screenHeight / 8,
            screenWidth - screenWidth / 8, screenHeight - screenHeight / 8 + 2
        };
    }

    /** Run after screen initialization so other mods' buttons are included. */
    public static void layoutTitleButtons(Screen screen) {
        if (previewMode) return;
        if (!THMSystem.get().mainMenuWindow.get()) {
            layoutVanillaJoinButton(screen);
            return;
        }
        int[] bounds = windowBounds(screen.width, screen.height);
        int centerX = screen.width / 2;
        int step = titleRowStep(bounds);
        int top = titleRowTop(bounds, step);
        List<AbstractWidget> icons = new ArrayList<>();
        List<AbstractWidget> extraButtons = new ArrayList<>();
        int sidebarX = bounds[0] + 10;
        int sidebarWidth = Math.clamp(centerX - 100 - sidebarX - 10, 48, 110);
        for (var child : screen.children()) {
            if (!(child instanceof AbstractWidget widget)) continue;
            String label = widget.getMessage().getString();
            if (label.equals("THM Menu")) {
                widget.setPosition(sidebarX, bounds[3] - 28);
                widget.setWidth(sidebarWidth);
            } else if (label.equals(JOIN_6B6T)) {
                widget.setPosition(centerX - 100, top + 5 * step);
                widget.setWidth(200);
            } else if (label.equals(I18n.get("menu.singleplayer")) || label.equals(I18n.get("menu.playdemo"))) {
                widget.setPosition(centerX - 100, top);
            } else if (label.equals(I18n.get("menu.multiplayer")) || label.equals(I18n.get("menu.resetdemo"))) {
                widget.setPosition(centerX - 100, top + step);
            } else if (label.equals(I18n.get("menu.online"))) {
                widget.setPosition(centerX - 100, top + 2 * step);
            } else if (label.equals(I18n.get("menu.options"))) {
                widget.setPosition(centerX - 100, top + 4 * step);
            } else if (label.equals(I18n.get("menu.quit"))) {
                widget.setPosition(centerX + 2, top + 4 * step);
            } else {
                if (widget instanceof Button && !(widget instanceof PlainTextButton) && widget.visible) {
                    if (widget.getWidth() <= 40 || label.equals(I18n.get("options.language")) || label.equals(I18n.get("options.accessibility"))
                        || label.equals(I18n.get("gui.friends.open"))) icons.add(widget);
                    else if (!label.equals("Show UI")) extraButtons.add(widget);
                }
                continue;
            }
            ThmStyledButtons.mark(widget);
        }
        extraButtons.sort(Comparator.comparingInt(widget -> widget.getMessage().getString().equalsIgnoreCase("Boze") ? 0 : 1));
        int extraY = bounds[1] + 20;
        for (AbstractWidget widget : extraButtons) {
            if (widget.getWidth() > 40) widget.setWidth(sidebarWidth);
            widget.setPosition(sidebarX + (sidebarWidth - widget.getWidth()) / 2, extraY);
            ThmStyledButtons.mark(widget);
            extraY += Math.max(20, widget.getHeight()) + 4;
        }
        int totalWidth = icons.stream().mapToInt(AbstractWidget::getWidth).sum() + Math.max(0, icons.size() - 1) * 4;
        int x = centerX - totalWidth / 2;
        for (AbstractWidget icon : icons) {
            icon.setPosition(x, top + 3 * step);
            ThmStyledButtons.mark(icon);
            x += icon.getWidth() + 4;
        }
    }

    private static void layoutVanillaJoinButton(Screen screen) {
        AbstractWidget join = findTitleWidget(screen, JOIN_6B6T);
        if (join == null) return;
        AbstractWidget multiplayer = findTitleWidget(screen, I18n.get("menu.multiplayer"));
        AbstractWidget options = findTitleWidget(screen, I18n.get("menu.options"));
        AbstractWidget quit = findTitleWidget(screen, I18n.get("menu.quit"));
        int centerX = screen.width / 2;
        int buttonWidth = multiplayer == null ? 200 : multiplayer.getWidth();
        int bottom = Math.max(options == null ? 0 : options.getBottom(), quit == null ? 0 : quit.getBottom());
        int joinY = bottom == 0 ? screen.height - 54 : bottom + 4;
        int shift = Math.max(0, joinY + join.getHeight() + 12 - screen.height);
        if (shift > 0) {
            for (var child : screen.children()) {
                if (child instanceof Button button && button != join && !(button instanceof PlainTextButton)
                    && button.getX() >= centerX - 100 && button.getRight() <= centerX + 100
                    && button.getY() >= bottom - 116 && button.getBottom() <= bottom) {
                    button.setY(button.getY() - shift);
                }
            }
        }
        join.setPosition(centerX - buttonWidth / 2, joinY - shift);
        join.setWidth(buttonWidth);
        AbstractWidget menu = findTitleWidget(screen, "THM Menu");
        if (menu != null) {
            int y = screen.height - 22;
            if (join.getBottom() > y) menu.setPosition(8, 8);
            else menu.setPosition(centerX - menu.getWidth() / 2, y);
        }
    }

    private static AbstractWidget findTitleWidget(Screen screen, String label) {
        for (var child : screen.children()) {
            if (child instanceof AbstractWidget widget && widget.getMessage().getString().equals(label)) return widget;
        }
        return null;
    }

    private static int titleRowStep(int[] bounds) {
        return bounds[3] - bounds[1] < 210 ? 21 : 24;
    }

    private static int titleRowTop(int[] bounds, int step) {
        return Math.min(bounds[1] + (bounds[3] - bounds[1]) / 4 + 38, bounds[3] - 26 - 5 * step);
    }

    /** Window frame + big title - draw this BEFORE the screen's buttons so they sit on top of it. */
    public static void renderWindow(GuiGraphicsExtractor context, Font tr, int screenWidth, int screenHeight) {
        if (!THMSystem.get().mainMenuWindow.get()) return;

        int[] bounds = windowBounds(screenWidth, screenHeight);
        int x1 = bounds[0], y1 = bounds[1], x2 = bounds[2], y2 = bounds[3];
        int centerX = x1 + (x2 - x1) / 2;
        int step = titleRowStep(bounds);
        float scale = step < 24 ? 2f : HEADER_SCALE;
        int headerY = Math.min(y1 + (y2 - y1) / 4 - 25, titleRowTop(bounds, step) - (int) (10 * scale) - 13);

        renderChrome(context, tr, x1, y1, x2, y2, "THM Addons", look(), glassDrawn);
        renderBigTitle(context, tr, centerX, headerY, scale, accent());

        String version = "THM Addon v" + THMAddon.VERSION;
        context.text(tr, version, centerX - tr.width(version) / 2, headerY + (int) (10 * scale) + 2, accent());
    }

    /** Mouse particle trail - draw this AFTER the screen's buttons so it drifts over everything. */
    public static void renderParticles(GuiGraphicsExtractor context) {
        if (!THMSystem.get().mainMenuParticles.get()) return;

        int color = accent();
        for (Particle p : particles) {
            for (double[] pos : p.points) {
                int px = (int) pos[0], py = (int) pos[1];
                context.fill(px, py, px + 1, py + 1, color);
            }
        }
    }

    /** BleachHack-styled flat button chrome, drawn in place of a repositioned vanilla button. */
    public static void renderButton(GuiGraphicsExtractor context, Font tr, int x1, int y1, int x2, int y2, String text, boolean hovered, boolean active) {
        MenuLook look = look();
        if (look == null) {
            border(context, x1, y1, x2, y2);
            context.fill(x1 + 1, y1 + 1, x2 - 1, y2 - 1, hovered && active ? buttonFillHover() : buttonFill());
        } else {
            look.button(context, x1, y1, x2, y2, hovered && active);
        }

        int color = !active ? 0xffa0a0a0 : look == null ? 0xffffffff : MenuLook.argb(look.text());
        String label = tr.plainSubstrByWidth(text, Math.max(0, x2 - x1 - 8));
        int textWidth = tr.width(label);
        context.text(tr, label, x1 + (x2 - x1) / 2 - textWidth / 2, y1 + (y2 - y1) / 2 - 4, color);
    }

    // Found it: both earlier attempts here passed 0xffffff as the text color, which is only
    // 6 hex digits - i.e. alpha byte 0x00, fully transparent. Every OTHER text draw in this
    // file (version/button/title text, all confirmed visible in screenshots) uses a color with
    // alpha explicitly set (THM_COLOR, -1, ...). Scaled via the same pushMatrix/translate/scale
    // wrapper as before, just with that one-byte bug fixed and a plain String instead of a
    // MutableText (no need for per-character styling here).
    private static void renderBigTitle(GuiGraphicsExtractor context, Font tr, int centerX, int y, float scale, int color) {
        float textWidth = tr.width(HEADER_TEXT) * scale;

        context.pose().pushMatrix();
        context.pose().translate(centerX - textWidth / 2f, (float) y);
        context.pose().scale(scale, scale);
        context.text(tr, HEADER_TEXT, 0, 0, color);
        context.pose().popMatrix();
    }

    // Same chrome as BleachHack's Window, recolored to the THM gold accent: gradient border,
    // title bar, translucent body, close/minimize glyphs (wired up - see isCloseButton/
    // isMinimizeButton below, hit-tested by callers against the same coordinates used to draw
    // them here).
    // Public so MainMenuSettingsScreen (the non-Meteor settings screen) can reuse the same look.
    public static void renderChrome(GuiGraphicsExtractor context, Font tr, int x1, int y1, int x2, int y2, String title) {
        renderChrome(context, tr, x1, y1, x2, y2, title, look(), false);
    }

    private static void renderChrome(GuiGraphicsExtractor context, Font tr, int x1, int y1, int x2, int y2, String title,
                                     MenuLook look, boolean glassBehind) {
        int text = -1;
        if (look == null) {
            border(context, x1, y1, x2, y2);
            context.fill(x1 + 1, y1 + 12, x2 - 1, y2 - 1, bodyFill());
            horizontalGradient(context, x1 + 1, y1 + 1, x2 - 1, y1 + 12, titlebarLeft(), titlebarRight());
        } else {
            look.window(context, x1, y1, x2, y2, 12, glassBehind && look.glass());
            text = MenuLook.argb(look.text());
        }

        context.text(tr, title, x1 + 4, y1 + 3, text);

        context.text(tr, "x", x2 - 10, y1 + 3, 0, false);
        context.text(tr, "x", x2 - 11, y1 + 2, -1, false);
        context.text(tr, "_", x2 - 21, y1 + 2, 0, false);
        context.text(tr, "_", x2 - 22, y1 + 1, -1, false);
    }

    private static void border(GuiGraphicsExtractor context, int x1, int y1, int x2, int y2) {
        context.fill(x1, y1 + 1, x1 + 1, y2 - 1, borderTop());
        horizontalGradient(context, x1 + 1, y1, x2 - 1, y1 + 1, borderTop(), borderBottom());
        context.fill(x2 - 1, y1 + 1, x2, y2 - 1, borderBottom());
        horizontalGradient(context, x1 + 1, y2 - 1, x2 - 1, y2, borderTop(), borderBottom());
    }

    /** Hit-box for the "x" glyph drawn by renderChrome, in the same x1/y1/x2/y2 coordinates. */
    public static boolean isCloseButton(int x1, int y1, int x2, int y2, double mouseX, double mouseY) {
        return mouseX >= x2 - 11 && mouseX < x2 - 1 && mouseY >= y1 && mouseY < y1 + 11;
    }

    /** Hit-box for the "_" glyph drawn by renderChrome, in the same x1/y1/x2/y2 coordinates. */
    public static boolean isMinimizeButton(int x1, int y1, int x2, int y2, double mouseX, double mouseY) {
        return mouseX >= x2 - 23 && mouseX < x2 - 12 && mouseY >= y1 && mouseY < y1 + 11;
    }

    // 1.21.11's DrawContext.fillGradient(...) only interpolates vertically - see BleachHack's
    // own Window.horizontalGradient for the same workaround on this MC version.
    private static void horizontalGradient(GuiGraphicsExtractor context, int x1, int y1, int x2, int y2, int color1, int color2) {
        int width = x2 - x1;
        if (width <= 0) return;

        for (int i = 0; i < width; i++) {
            float t = width <= 1 ? 0f : (float) i / (width - 1);
            context.fill(x1 + i, y1, x1 + i + 1, y2, ARGB.srgbLerp(t, color1, color2));
        }
    }

    private static int withAlpha(int argb, int alpha) {
        return (argb & 0x00ffffff) | (alpha << 24);
    }

    private static class Particle {
        final int x, y;
        final int lifespan;
        final List<double[]> points = new ArrayList<>();
        int tick;
        long lastTick;

        Particle(int x, int y) {
            this.x = x;
            this.y = y;
            this.lifespan = RAND.nextInt(20);
            this.lastTick = System.currentTimeMillis();
            for (int j = 0; j < RAND.nextInt(10); j++) {
                double angle = RAND.nextDouble() * Math.PI * 2;
                double radius = RAND.nextDouble() * 3;
                points.add(new double[] { x + Math.cos(angle) * radius, y + Math.sin(angle) * radius });
            }
        }

        /** @return true once the particle has finished its life and should be removed */
        boolean update() {
            if (System.currentTimeMillis() < lastTick + 16) return false;
            lastTick = System.currentTimeMillis();
            tick++;

            if (tick > lifespan) {
                points.clear();
                return true;
            }

            for (int i = 0; i < points.size(); i++) {
                double[] pos = points.get(i);
                points.set(i, new double[] { pos[0] + (pos[0] - x) / tick, pos[1] + (pos[1] - y) / tick });
            }
            return false;
        }
    }
}
