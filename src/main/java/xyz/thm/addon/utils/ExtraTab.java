/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.utils;

import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.systems.friends.Friends;
import meteordevelopment.meteorclient.systems.modules.render.BetterTab;
import net.minecraft.Optionull;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.world.level.GameType;
import net.minecraft.world.scores.PlayerTeam;
import xyz.thm.addon.settings.DescribedOption;

import java.util.Comparator;

/** Better Tab extras from Open Zio's ExtraTab (MIT); settings are created by {@code BetterTabMixin}. */
public final class ExtraTab {
    private static final long OPEN_MS = 200;
    private static final float MIN_SCALE = 0.25f;

    public static BetterTab module;
    public static Setting<Display> display;
    public static Setting<Double> scale;
    public static Setting<Boolean> autoScale;
    public static Setting<Boolean> smooth;
    public static Setting<Boolean> hideLatency;
    public static Setting<Boolean> coloredLatency;
    public static Setting<Boolean> offlineHeads;
    public static Setting<Boolean> sort;
    public static Setting<SortMode> sortMode;
    public static Setting<Boolean> reverse;

    private static long openedAt;

    private ExtraTab() {}

    public static boolean on() {
        return module != null && module.isActive();
    }

    public static float scale() {
        return on() && !autoScale.get() ? scale.get().floatValue() : 1;
    }

    public static boolean autoScale() {
        return on() && autoScale.get();
    }

    public record Fit(int cols, int rows, float scale) {}

    /** Picks the columns that fit every player on screen at the largest scale; each column is as wide as its longest name. */
    public static Fit fit(int[] nameWidths, int count, int slotExtra, int fixedHeight, int screenWidth, int screenHeight, float maxScale) {
        Fit best = new Fit(1, count, 0);
        for (int c = 1; c <= Math.max(1, count); c++) {
            int rows = (count + c - 1) / c, cols = Math.max(1, (count + rows - 1) / rows);
            // vanilla keeps 25 px free on each side and 5 px between columns
            int width = 50 + (cols - 1) * 5;
            for (int col = 0; col < cols; col++) width += columnWidth(nameWidths, count, rows, col, slotExtra);
            float widthScale = screenWidth / (float) width;
            // ponytail: assumes more columns never get narrower in total, which holds unless names vary wildly by position
            if (widthScale <= best.scale()) break;
            float scale = Math.min(widthScale, screenHeight / (float) (fixedHeight + rows * 9));
            if (scale > best.scale()) best = new Fit(cols, rows, scale);
            if (rows == 1) break;
        }
        return new Fit(best.cols(), best.rows(), Math.clamp(best.scale(), MIN_SCALE, maxScale));
    }

    public static int columnWidth(int[] nameWidths, int count, int rows, int col, int slotExtra) {
        int max = 0;
        for (int i = col * rows; i < Math.min(count, (col + 1) * rows); i++) max = Math.max(max, nameWidths[i]);
        return max + slotExtra;
    }

    public static void opened() {
        openedAt = System.currentTimeMillis();
    }

    /** Eased open progress, 1 once the animation is done or off. */
    public static float openProgress() {
        if (!on() || !smooth.get()) return 1;
        float t = Math.min(1, (System.currentTimeMillis() - openedAt) / (float) OPEN_MS);
        return 1 - (float) Math.pow(1 - t, 5);
    }

    public static boolean shown(PlayerInfo info) {
        if (!on()) return true;
        return switch (display.get()) {
            case All -> true;
            case Friends -> Friends.get().isFriend(info);
            case ThmMembers -> {
                ThmMembers.Member member = ThmMembers.getMemberByMcName(info.getProfile().name());
                yield member != null && !ThmMembers.isKillOnSight(member) && !ThmMembers.isIgnore(member);
            }
        };
    }

    public static Comparator<PlayerInfo> comparator(Comparator<PlayerInfo> vanilla) {
        if (!on() || !sort.get()) return vanilla;
        Comparator<PlayerInfo> c = Comparator.<PlayerInfo>comparingInt(p -> p.getGameMode() == GameType.SPECTATOR ? 1 : 0)
            .thenComparing(p -> Optionull.mapOrDefault(p.getTeam(), PlayerTeam::getName, ""))
            .thenComparingInt(ExtraTab::weight)
            .thenComparing(p -> p.getProfile().name(), String::compareToIgnoreCase);
        return reverse.get() ? c.reversed() : c;
    }

    private static int weight(PlayerInfo info) {
        return switch (sortMode.get()) {
            case Alphabet -> 0;
            case Friends -> Friends.get().isFriend(info) ? -1 : 0;
            case Latency -> info.getLatency();
            case Length -> -Minecraft.getInstance().font.width(info.getProfile().name());
        };
    }

    public enum Display implements DescribedOption {
        All("Show every player."),
        Friends("Show only friends."),
        ThmMembers("Show only THM members.");

        private final String description;

        Display(String description) {
            this.description = description;
        }

        @Override public String description() {
            return description;
        }

        @Override public String toString() {
            return this == ThmMembers ? "THM Members" : name();
        }
    }

    public enum SortMode implements DescribedOption {
        Alphabet("Sort by name."),
        Friends("Put friends first."),
        Latency("Put the lowest ping first."),
        Length("Put the longest names first.");

        private final String description;

        SortMode(String description) {
            this.description = description;
        }

        @Override public String description() {
            return description;
        }
    }
}
