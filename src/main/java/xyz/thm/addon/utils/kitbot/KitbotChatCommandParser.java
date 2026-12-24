/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */







package xyz.thm.addon.utils.kitbot;

import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import xyz.thm.addon.modules.KitbotFrontend;
import xyz.thm.addon.utils.server.OnlinePlayers;

import java.util.*;
import java.util.regex.Pattern;

public final class KitbotChatCommandParser {
    private static final Pattern QUEUED_REPLY = Pattern.compile("you have been added to the queue|Queued (?:your order|send to \\w+) \\(position \\d+\\)");

    private static final Pattern WHISPER_SENDER = Pattern.compile("^(?:\\[[^\\]»]*\\]\\s*)*(\\w+) whispers: ");

    /** True for public chat and for whispers from anyone but KitBot, which could copy its replies. */
    public static boolean isFromOtherPlayer(String message) {
        if (message.contains("»")) return true;
        var sender = WHISPER_SENDER.matcher(message);
        return sender.find() && !sender.group(1).equals(KitbotFrontend.KITBOT_NAME);
    }

    /** True when KitBot will run the request later because other work comes first. */
    public static boolean isQueuedReply(String message) {
        return QUEUED_REPLY.matcher(message).find();
    }

    private static final List<String> COMMANDS = List.of("goto", "update", "kit", "send", "token", "claim");
    private static final List<String> LOOP_UPDATES = List.of(
        "ringroad", "diamond", "dug/ringroad", "dug/diamond", "pave/ringroad", "pave/diamond");
    private static final java.util.regex.Pattern SHORT_RING = java.util.regex.Pattern.compile("(?:dug)?[1-9]\\d*(?:\\.\\d+)?[km]");
    private static final List<String> AMOUNTS = List.of(
        "1", "2", "3", "4", "5", "6", "7", "8",
        "9", "10", "11", "12", "13", "14", "15", "16"
    );
    /** KitBot picks the highway itself. */
    private static final List<String> FREE_GOTOS = List.of("free", "dugfree");
    private static final String GOTO_USAGE = "Usage: $goto <direction> (e.g. dugN, N, free, dugfree).";
    private static final String UPDATE_USAGE = "Usage: $update [direction or ring name] (e.g. dugN, dug1.25m).";
    private static final String KIT_USAGE = "Usage: $kit <kit> [amount].";
    private static final String SEND_USAGE = "Usage: $send <player> <kit> [amount].";

    private KitbotChatCommandParser() {}

    public enum ParseStatus {
        UNRECOGNIZED,
        INVALID,
        VALID
    }

    public enum CommandType {
        Goto,
        Update,
        Kit,
        Send,
        Token,
        Claim
    }

    public enum FollowUpKind {
        NONE,
        TPA,
        TPY
    }

    public record CommandRequest(
        CommandType type,
        KitbotFrontend.Mode mode,
        String direction,
        KitbotKitCatalog.Kit kit,
        String playerName,
        int amount
    ) {
        public FollowUpKind defaultFollowUpKind() {
            return switch (type) {
                case Goto -> FollowUpKind.TPA;
                case Update, Kit -> FollowUpKind.TPY;
                case Send, Token, Claim -> FollowUpKind.NONE;
            };
        }
    }

    public record ParseResult(ParseStatus status, CommandRequest request, String errorMessage) {
        public boolean isRecognized() {
            return status != ParseStatus.UNRECOGNIZED;
        }

        public boolean isValid() {
            return status == ParseStatus.VALID;
        }
    }

    static String loopUpdateTarget(String message) {
        String[] words = message.trim().toLowerCase(Locale.ROOT).split("\\s+");
        return words.length == 2 && words[0].equals("$update") && (LOOP_UPDATES.contains(words[1]) || SHORT_RING.matcher(words[1]).matches()) ? words[1] : null;
    }

    public static ParseResult parse(String rawText, Collection<String> onlinePlayers) {
        return parse(rawText, onlinePlayers, KitbotKitCatalog.getKits(), KitbotKitCatalog.getHighways());
    }

    static ParseResult parse(String rawText, Collection<String> onlinePlayers, List<KitbotKitCatalog.Kit> kits, List<String> highways) {
        if (rawText == null) return new ParseResult(ParseStatus.UNRECOGNIZED, null, null);

        String trimmed = rawText.trim();
        if (!trimmed.startsWith("$")) return new ParseResult(ParseStatus.UNRECOGNIZED, null, null);

        String body = trimmed.substring(1).trim();
        if (body.isEmpty()) return new ParseResult(ParseStatus.UNRECOGNIZED, null, null);

        String[] tokens = body.split("\\s+");
        String command = tokens[0].toLowerCase(Locale.ROOT);

        return switch (command) {
            case "goto" -> parseDirectional(CommandType.Goto, KitbotFrontend.Mode.Goto, tokens, GOTO_USAGE, highways);
            case "update" -> tokens.length == 1
                ? new ParseResult(ParseStatus.VALID, new CommandRequest(CommandType.Update, KitbotFrontend.Mode.Update, null, null, null, 1), null)
                : parseDirectional(CommandType.Update, KitbotFrontend.Mode.Update, tokens, UPDATE_USAGE, highways);
            case "kit" -> parseKit(tokens, kits);
            case "send" -> parseSend(tokens, onlinePlayers == null ? List.of() : onlinePlayers, kits);
            case "token" -> parseNoArg(CommandType.Token, KitbotFrontend.Mode.Token, tokens, "Usage: $token.");
            case "claim" -> parseNoArg(CommandType.Claim, KitbotFrontend.Mode.Claim, tokens, "Usage: $claim.");
            default -> new ParseResult(ParseStatus.UNRECOGNIZED, null, null);
        };
    }

    public static Suggestions buildSuggestions(String fullText, int cursor, Collection<String> onlinePlayers) {
        return buildSuggestions(fullText, cursor, onlinePlayers, KitbotKitCatalog.getKits(), KitbotKitCatalog.getHighways());
    }

    static Suggestions buildSuggestions(String fullText, int cursor, Collection<String> onlinePlayers,
                                        List<KitbotKitCatalog.Kit> kits, List<String> highways) {
        if (fullText == null || fullText.isEmpty() || fullText.charAt(0) != '$') {
            return Suggestions.empty().join();
        }

        int safeCursor = Math.max(0, Math.min(cursor, fullText.length()));
        SuggestionState state = SuggestionState.from(fullText, safeCursor);
        if (!state.validPrefix()) return Suggestions.empty().join();

        List<String> suggestions = suggest(state, onlinePlayers == null ? List.of() : onlinePlayers, kits, highways);
        if (suggestions.isEmpty()) return Suggestions.empty().join();

        SuggestionsBuilder builder = new SuggestionsBuilder(fullText, state.currentTokenStart());
        for (String suggestion : suggestions) builder.suggest(suggestion);
        return builder.build();
    }

    public static List<String> getOnlinePlayerNames() {
        return OnlinePlayers.getNames();
    }

    private static ParseResult parseDirectional(CommandType type, KitbotFrontend.Mode mode, String[] tokens, String usage, List<String> highways) {
        if (tokens.length != 2) return new ParseResult(ParseStatus.INVALID, null, usage);

        String direction = KitbotKitCatalog.findHighway(highways, tokens[1]);
        if (direction == null && type == CommandType.Goto) direction = KitbotKitCatalog.findHighway(FREE_GOTOS, tokens[1]);
        if (direction == null) return new ParseResult(ParseStatus.INVALID, null, usage);

        return new ParseResult(ParseStatus.VALID, new CommandRequest(type, mode, direction, null, null, 1), null);
    }

    private static ParseResult parseKit(String[] tokens, List<KitbotKitCatalog.Kit> kits) {
        if (tokens.length < 2 || tokens.length > 3) return new ParseResult(ParseStatus.INVALID, null, KIT_USAGE);

        KitbotKitCatalog.Kit kit = KitbotKitCatalog.find(kits, tokens[1]);
        if (kit == null) return new ParseResult(ParseStatus.INVALID, null, invalidKitMessage(kits));

        int amount = parseAmount(tokens, 2);
        if (amount == -1) return new ParseResult(ParseStatus.INVALID, null, invalidAmountMessage());

        return new ParseResult(ParseStatus.VALID, new CommandRequest(CommandType.Kit, KitbotFrontend.Mode.Kit, null, kit, null, amount), null);
    }

    private static ParseResult parseSend(String[] tokens, Collection<String> onlinePlayers, List<KitbotKitCatalog.Kit> kits) {
        if (tokens.length < 3 || tokens.length > 4) return new ParseResult(ParseStatus.INVALID, null, SEND_USAGE);

        if (!containsExact(onlinePlayers, tokens[1])) {
            return new ParseResult(ParseStatus.INVALID, null, "Player must match an online name exactly.");
        }

        KitbotKitCatalog.Kit kit = KitbotKitCatalog.find(kits, tokens[2]);
        if (kit == null) return new ParseResult(ParseStatus.INVALID, null, invalidKitMessage(kits));

        int amount = parseAmount(tokens, 3);
        if (amount == -1) return new ParseResult(ParseStatus.INVALID, null, invalidAmountMessage());

        return new ParseResult(ParseStatus.VALID, new CommandRequest(CommandType.Send, KitbotFrontend.Mode.Send, null, kit, tokens[1], amount), null);
    }

    private static ParseResult parseNoArg(CommandType type, KitbotFrontend.Mode mode, String[] tokens, String usage) {
        if (tokens.length != 1) return new ParseResult(ParseStatus.INVALID, null, usage);
        return new ParseResult(ParseStatus.VALID, new CommandRequest(type, mode, null, null, null, 1), null);
    }

    private static int parseAmount(String[] tokens, int index) {
        if (tokens.length <= index) return 1;
        try {
            int amount = Integer.parseInt(tokens[index]);
            return amount >= 1 && amount <= 16 ? amount : -1;
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    private static String invalidKitMessage(List<KitbotKitCatalog.Kit> kits) {
        if (kits.isEmpty()) return "Kit catalog unavailable. Check your API token and try again shortly.";
        return "Unknown kit. Valid kits: " + String.join(", ", kitLabels(kits)) + '.';
    }

    private static String invalidAmountMessage() {
        return "Amount must be between 1 and 16.";
    }

    private static boolean containsExact(Collection<String> values, String needle) {
        if (values == null || needle == null) return false;
        for (String value : values) {
            if (needle.equals(value)) return true;
        }
        return false;
    }

    private static List<String> kitLabels(List<KitbotKitCatalog.Kit> kits) {
        return kits.stream().map(KitbotKitCatalog.Kit::name).toList();
    }

    private static List<String> suggest(SuggestionState state, Collection<String> onlinePlayers, List<KitbotKitCatalog.Kit> kits, List<String> highways) {
        List<String> complete = state.completeTokens();
        String current = state.currentToken();

        if (complete.isEmpty()) return matchIgnoreCasePrefix(COMMANDS, current);

        String command = complete.getFirst().toLowerCase(Locale.ROOT);
        return switch (command) {
            case "goto", "update" -> suggestDirectional(state, command, highways);
            case "kit" -> suggestKit(state, kits);
            case "send" -> suggestSend(state, onlinePlayers, kits);
            case "token", "claim" -> Collections.emptyList();
            default -> Collections.emptyList();
        };
    }

    private static List<String> suggestDirectional(SuggestionState state, String command, List<String> highways) {
        List<String> complete = state.completeTokens();
        String current = state.currentToken();

        if (complete.size() == 1) {
            List<String> directions = matchIgnoreCasePrefix(highways, current);
            directions.addAll(matchIgnoreCasePrefix(command.equals("update") ? LOOP_UPDATES : FREE_GOTOS, current));
            return directions;
        }

        return Collections.emptyList();
    }

    private static List<String> suggestKit(SuggestionState state, List<KitbotKitCatalog.Kit> kits) {
        List<String> complete = state.completeTokens();
        String current = state.currentToken();

        if (complete.size() == 1) return matchIgnoreCasePrefix(kitLabels(kits), current);

        if (complete.size() == 2) {
            KitbotKitCatalog.Kit kit = KitbotKitCatalog.find(kits, complete.get(1));
            if (kit == null) return Collections.emptyList();
            return matchIgnoreCasePrefix(AMOUNTS, current);
        }

        return Collections.emptyList();
    }

    private static List<String> suggestSend(SuggestionState state, Collection<String> onlinePlayers, List<KitbotKitCatalog.Kit> kits) {
        List<String> complete = state.completeTokens();
        String current = state.currentToken();

        if (complete.size() == 1) return matchIgnoreCasePrefix(onlinePlayers, current);

        if (complete.size() == 2) {
            if (!containsExact(onlinePlayers, complete.get(1))) return Collections.emptyList();
            return matchIgnoreCasePrefix(kitLabels(kits), current);
        }

        if (complete.size() == 3) {
            if (!containsExact(onlinePlayers, complete.get(1))) return Collections.emptyList();
            if (KitbotKitCatalog.find(kits, complete.get(2)) == null) return Collections.emptyList();
            return matchIgnoreCasePrefix(AMOUNTS, current);
        }

        return Collections.emptyList();
    }

    private static List<String> matchIgnoreCasePrefix(Collection<String> candidates, String prefix) {
        List<String> matches = new ArrayList<>();
        String normalizedPrefix = prefix == null ? "" : prefix.toLowerCase(Locale.ROOT);
        for (String candidate : candidates) {
            if (candidate == null) continue;
            if (candidate.toLowerCase(Locale.ROOT).startsWith(normalizedPrefix)) matches.add(candidate);
        }
        return matches;
    }

    private record TokenSpan(String text, int start) {}

    private record SuggestionState(
        boolean validPrefix,
        List<String> completeTokens,
        String currentToken,
        int currentTokenStart
    ) {
        static SuggestionState from(String fullText, int cursor) {
            if (fullText == null || fullText.isEmpty() || fullText.charAt(0) != '$') {
                return new SuggestionState(false, List.of(), "", 0);
            }

            String beforeCursor = fullText.substring(0, Math.max(0, Math.min(cursor, fullText.length())));
            if (beforeCursor.isEmpty() || beforeCursor.charAt(0) != '$') {
                return new SuggestionState(false, List.of(), "", 0);
            }

            String afterPrefix = beforeCursor.substring(1);
            int leadingWhitespace = 0;
            while (leadingWhitespace < afterPrefix.length() && Character.isWhitespace(afterPrefix.charAt(leadingWhitespace))) {
                leadingWhitespace++;
            }

            String working = afterPrefix.substring(leadingWhitespace);
            int tokenBaseOffset = 1 + leadingWhitespace;
            List<TokenSpan> spans = new ArrayList<>();
            int index = 0;
            while (index < working.length()) {
                while (index < working.length() && Character.isWhitespace(working.charAt(index))) index++;
                if (index >= working.length()) break;
                int start = index;
                while (index < working.length() && !Character.isWhitespace(working.charAt(index))) index++;
                spans.add(new TokenSpan(working.substring(start, index), start));
            }

            boolean expectingNewToken = working.isEmpty() || Character.isWhitespace(working.charAt(working.length() - 1));
            List<String> completeTokens = new ArrayList<>();
            String currentToken = "";
            int currentTokenStart = tokenBaseOffset + working.length();

            if (expectingNewToken) {
                for (TokenSpan span : spans) completeTokens.add(span.text());
            } else if (!spans.isEmpty()) {
                for (int i = 0; i < spans.size() - 1; i++) completeTokens.add(spans.get(i).text());
                TokenSpan currentSpan = spans.getLast();
                currentToken = currentSpan.text();
                currentTokenStart = tokenBaseOffset + currentSpan.start();
            }

            return new SuggestionState(true, completeTokens, currentToken, currentTokenStart);
        }
    }
}
