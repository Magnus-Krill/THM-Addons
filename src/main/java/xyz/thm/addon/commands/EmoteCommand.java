/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.commands;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import meteordevelopment.meteorclient.commands.Command;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;
import net.minecraft.commands.SharedSuggestionProvider;
import xyz.thm.addon.utils.Emotes;

import java.util.Locale;

public class EmoteCommand extends Command {
    public EmoteCommand() {
        super("emote", "Plays an emote nearby THM Addon users can see.");
    }

    @Override
    public void build(LiteralArgumentBuilder<ClientSuggestionProvider> builder) {
        builder.then(literal("stop").executes(context -> {
            Emotes.stop();
            return SINGLE_SUCCESS;
        }));
        builder.then(argument("name", StringArgumentType.word())
            .suggests((context, suggestions) -> SharedSuggestionProvider.suggest(Emotes.names(), suggestions))
            .executes(context -> {
                Emotes.play(StringArgumentType.getString(context, "name").toLowerCase(Locale.ROOT));
                return SINGLE_SUCCESS;
            }));
    }
}
