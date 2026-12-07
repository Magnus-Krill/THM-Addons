/*
 * This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
 * Copyright (c) THM Addons contributors. Credit the devs, keep the link.
 * By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

 */





package xyz.thm.addon.utils.hub;

/** What the hub rules need to know about a block. The module maps block states to these. */
public enum BlockKind {
    UNLOADED,
    AIR,
    /** One of the configured structure blocks. */
    VALID,
    SOLID,
    /** Breakable, and a placement replaces it. */
    REPLACEABLE,
    LIQUID,
    FIRE,
    UNBREAKABLE
}
