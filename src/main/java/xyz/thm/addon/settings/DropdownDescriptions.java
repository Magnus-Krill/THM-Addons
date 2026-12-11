/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */







package xyz.thm.addon.settings;

import meteordevelopment.meteorclient.gui.utils.AlignmentX;
import meteordevelopment.meteorclient.gui.widgets.input.WDropdown;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.utils.entity.SortPriority;
import meteordevelopment.meteorclient.utils.misc.ListMode;
import meteordevelopment.meteorclient.utils.world.Dimension;
import xyz.thm.addon.utils.kitbot.KitbotKitCatalog;

import java.util.function.Function;

public final class DropdownDescriptions {
    private DropdownDescriptions() {}

    public static String description(Object value) {
        return switch (value) {
            case DescribedOption option -> option.description();
            case AlignmentX alignment -> switch (alignment) {
                case Left -> "Align module names to the left.";
                case Center -> "Center module names.";
                case Right -> "Align module names to the right.";
            };
            case ShapeMode mode -> switch (mode) {
                case Lines -> "Draw outlines only.";
                case Sides -> "Draw filled faces only.";
                case Both -> "Draw filled faces and outlines.";
            };
            case ListMode mode -> switch (mode) {
                case Whitelist -> "Use only listed blocks.";
                case Blacklist -> "Avoid listed blocks.";
            };
            case SortPriority priority -> switch (priority) {
                case LowestDistance -> "Target nearest players first.";
                case HighestDistance -> "Target farthest players first.";
                case LowestHealth -> "Target players with the least health first.";
                case HighestHealth -> "Target players with the most health first.";
                case ClosestAngle -> "Target players closest to your crosshair first.";
            };
            case Dimension dimension -> switch (dimension) {
                case Overworld -> "Use Overworld coordinates.";
                case Nether -> "Use Nether coordinates.";
                case End -> "Use End coordinates.";
            };
            case null, default -> null;
        };
    }

    public static void configure(WDropdown<?> dropdown, Function<Object, String> descriptions) {
        ((DescribedDropdown) dropdown).thm$setDescriptions(descriptions);
    }

    public static String providedString(String setting, Object value) {
        return switch (setting) {
            case "packet-mode" -> switch (value.toString()) {
                case "Pace" -> "Share the nine-packet limit across modules in Pace mode.";
                case "Burst" -> "Recommended. Like Pace, but HighwayBuilder sends the next nine as soon as the window reopens.";
                case "Refill" -> "Share the nine-packet limit, refilled continuously for about 29 per second.";
                case "Strict" -> "Stay within strict NoCheatPlus FastPlace: six per 10 ticks, ten per 2 seconds.";
                case "Direct" -> "Send placement packets without the shared limit.";
                default -> null;
            };
            case "show-branch" -> switch (value.toString()) {
                case "All" -> "Show members from every branch.";
                case "Main" -> "Show main-branch members only.";
                case "PvP" -> "Show PvP-branch members only.";
                default -> null;
            };
            case "thm-cape" -> value.equals("None") ? "Hide your THM cape." : "Use this THM cape.";
            case "shader" -> value.equals("None") ? "Use the vanilla panorama." : "Use this menu background shader.";
            case "window-style" -> value.equals("GUI Theme") ? "Match the active GUI theme." : "Use this theme's look.";
            case "kit", "send-kit" -> {
                KitbotKitCatalog.Kit kit = KitbotKitCatalog.find(value.toString());
                yield kit == null ? "Kit catalog unavailable." : kit.description();
            }
            case "update-highway", "goto-highway" -> KitbotKitCatalog.describeHighway(value.toString());
            default -> null;
        };
    }
}
