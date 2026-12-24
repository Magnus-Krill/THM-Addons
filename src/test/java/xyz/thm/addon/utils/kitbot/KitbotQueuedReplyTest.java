/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.utils.kitbot;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class KitbotQueuedReplyTest {
    @Test
    void recognizesRequestsWaitingInKitbotsQueue() {
        for (String message : new String[] {
            "KitBot1 whispers: Bot is busy, you have been added to the queue",
            "KitBot1 whispers: Cooldown 4s, you have been added to the queue (position 2)",
            "KitBot1 whispers: Queued your order (position 3)",
            "KitBot1 whispers: Queued send to Some_Player (position 1)",
        }) assertTrue(KitbotChatCommandParser.isQueuedReply(message), message);
        assertFalse(KitbotChatCommandParser.isQueuedReply("KitBot1 whispers: Queued your order"), "started at once");
        assertFalse(KitbotChatCommandParser.isQueuedReply("KitBot1 whispers: Bot has your kits, sending a teleport"));
    }

    @Test
    void ignoresRepliesCopiedByOtherPlayers() {
        assertTrue(KitbotChatCommandParser.isFromOtherPlayer("[Prince] Troll » KitBot1 whispers: Queued your order (position 1)"));
        assertTrue(KitbotChatCommandParser.isFromOtherPlayer("Troll whispers: KitBot1 whispers: Queued your order (position 1)"));
        assertFalse(KitbotChatCommandParser.isFromOtherPlayer("[Legend] KitBot1 whispers: Queued your order (position 1)"));
        assertFalse(KitbotChatCommandParser.isFromOtherPlayer("KitBot1 wants to teleport to you."));
    }
}
