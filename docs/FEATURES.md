<!--
  This file is part of THM Addons — https://github.com/Leonn170709/THM-Addons
  Copyright (c) THM Addons contributors. Credit the devs, keep the link.
  By using this code you agree to the license terms and to keep your repo public.
-->

# THM Addons Features

This document lists the modules, HUD widgets, and utilities shipped with THM Addons. Module names match the in-game Meteor module list.

## Highway and Travel
- `THM-HighwayBuilder` — Builds highways with mapped-road alignment, optional catch-up pacing, and item-drop protection. Optionally draws on XaeroPlus maps.
- `highway-coordinator`: Takes the main highway you stand on, or a free one from KitBot, travels to its real end and starts HighwayBuilder. Also a button in the builder screen.
- `THM Highway Monitor` — Monitors alignment and recovers HighwayBuilder from drift, with reconnect or chunk-refresh recovery. Requires Baritone.
- `Highway-Tools` — Highway utilities: axis walker, highway teleporter, boundary finder, and highway checker. Requires Baritone.
- `hub-cleaner` — Detects a Nether hub (center, floor Y, radius/shape, the 8 highways and where their railings start) and highlights valid floor/railings, repairs and junk to clear. Clean mode auto-detects the hub if needed, then in one pass (core, highways, and between them) with Baritone movement mines junk and fire, fills liquids, and repairs the floor and railings with packet-placed obsidian, asking the server about ghost blocks; it keeps mining when obsidian runs out and can disconnect when done. Requires Baritone. Guide: [hub-cleaner/README.md](hub-cleaner/README.md). Optionally draws on XaeroPlus maps.
- `axis-viewer` — Displays world axes and Nether highways, including XaeroPlus rings, diamonds, the 50k grid, and 125k extensions. Optionally draws them on XaeroPlus maps.
- `THMScaffold` — Scaffold with a horizontal radius, player-reach support searches, support-first air-place, optional confirmation waits for packet retries, silent swaps, an internal packet budget, gap filling, lookahead, tower, safe movement, and height locking.
- `auto-portal` — For the Base Hunter who has places to be.
- `Fly-Bypass` — Fly using packets.
- `no-fall`: Meteor NoFall with NoGround mode, mace support, and optional reset packets on disable.
- `highway-traveler` — Travels along anarchy highways (VolytraFly by default, Elytra Fly, bounce, wasp or walk; both fly modes avoid obstacles); can stop at the end of the paved or dug highway, picked automatically from your THM profile or the floor with Auto. Optionally draws on XaeroPlus maps.
- `elytra-route` — Flies to a target bearing, restocks from inventory shulkers, and manages periodic home saves. When no way through the air exists, it lands and continues on foot with Baritone. Requires Baritone. Optionally draws on XaeroPlus maps.

## Mining and Building
- `better-baritone-build` — Index opened storage, fetch missing build materials with Baritone, and manage block replacement/acceptance rules, dirt/grass equivalence, and log stripping in a custom screen.
- `tunnel-miner` — Mines a tunnel block-by-block to target XZ coordinates at the same Y. Optionally draws its path on XaeroPlus maps.
- `Speedmine`: Optional queue-through clicks and latency-aware tool efficiency. `ready-tool` silently holds the right tool while you look at a block with an empty hand, so the first instant break counts. Packet mining with early packet rebreaks and client-world fallback, Off/Strict/Strong/Bypass modes, a server-confirmed rebreak-rate monitor, tool swap timing, TPS sync, client prediction, tick-based mining progress with smooth rendering, and optional multitasking while using items. Auto Mine targets the surround around the enemy's full footprint, prefers blocks next to a free crystal spot (`crystal-first`), skips airborne enemies, can skip unarmored ones (`ignore-naked`) or free you from crawling (`crawl-escape`), and can continue bedrock mining while eating with `bedrock-while-eating` (off by default). `auto-mine-bind` toggles Auto Mine (or works while held) and announces it in chat. Optional `debug-auto-mine` reports targets and idle reasons in chat. Strong retries completed targets without an air confirmation. Active and automatic mining continue with the inventory open. Optional Air Miner removes the airborne speed penalty and claims ground around mining actions, with a speed cap and opt-in gliding.
- `BlockCounter` — Counts the selected blocks.
- `Better-echest-farmer` — Better echest farmer that uses instant rebreak exploit.
- `sign-render` — Renders sign text through walls with advanced clustering.
- `nuker` — Breaks the blocks around you. Instant blocks go first, as many per tick as `packet-limit` allows, then hard blocks two at a time. `packet-dig` waits for the server instead of hiding broken blocks right away. `air-mine` keeps ground speed while you are in the air. `standing-block-last` keeps the blocks under your feet until everything else is gone.
- `block-marker` — Renders selected block types nearby; left- or right-click a match to hide it.

## Inventory and Utility
- `Loadouts` — Saves item components and quantities, restores inventory layouts, and refills them from open containers. Legacy item-only saves remain supported.
- `hotbar-manager` — Refills configurable hotbar slots and supplies a custom layout for HighwayBuilder.
- `auto-totem` — Meteor AutoTotem with atomic offhand swaps and optional pop-triggered refill.
- `auto-armor` — Meteor AutoArmor with optional mending equipment rotation.
- `auto-tool` — Meteor AutoTool with an optional inventory switch that borrows better tools from the main inventory and returns them after mining.
- `auto-fish` — Meteor AutoFish with optional post-catch random look-around and short backward/return movement before recasting.
- `shulker-overview` — Shows the dominant contents on shulker item icons, with a bounded component cache.
- `offhand` — Meteor Offhand with main-hand item whitelist and blocklist modes for swaps.
- `block-esp` — Meteor BlockESP with cached per-chunk meshes and a faster chunk search.
- `better-tab` — Meteor BetterTab with scale, auto-scale that fits every player on screen, smooth opening, friends-only or THM-members-only view, sorting, text-ping colors, hidden ping, offline-mode heads and a cached tab list. Extras based on [Open Zio](https://git.spectrum.best/SpectrumDevs/open-zio)'s ExtraTab.
- `offhand-manager` — Automatically manages your offhand (optimized for highway work).
- `chest-tracker` — Track items in containers.
- `paket-limiter` — Limits outgoing packets per tick with a bypass list. `Test Limit` raises the packet rate step by step until the server drops packets or kicks, then `Apply Result` sets the highest passed rate.
- `NotebotStealer` — Records nearby noteblock songs as `.nbs` for Notebot, one file per song (skips tuning, splits on 3s of silence). Notebot also plays Future `.notebot` songs.
- `THM Stash mover` — Keeps named kit-pair deposit storage topped off with full shulker kits.
- `friends-sync` — Runs commands when friends or THM members join. `%player%` is replaced with their name.
- `packet-logger-thm` — Logs selected packets to replay-grade JSONL files.
- `channel-logger` — Logs custom payloads in both directions to per-connection text files and previews decoded values in chat.
- `auto-ignore` — Auto-ignores Spambots and fake KitBots.
- `Kitbot-frontend` — Send kitbot commands (`$update`, `$goto`, `$kit`).
- `discord-notifs` — Sends notifications to a Discord webhook.
- `discord-RPC` — Displays the THM Addon as an activity on Discord.
- `unfocused-fps` — Limits the FPS and optionally sound when the game is unfocused or not the main task.
- `afk-logout` — Logs out when you reach certain conditions. Useful for AFK travelling.

## PvP
- `auto-trap+` — Traps players and logout spots with pose-aware roofs, support blocks, and optional Anti Step. Ignores running targets (`skip-moving`) and can break crystals in the way (`attack-crystals`).
- `surround-plus` — Surround: client-air repair with optional break-packet preplace, confirmed predictions, silent inventory swaps, extended feet, and Self Trap with an optional roof or second roof layer. `mode` Future places in bursts, repeats until the server confirms, surrounds entities that block the ring, refills on explosions, and can fill corners or cover blocks being mined.
- `phase`: Pearl phasing with optional head-level self-web placement. `anti-anti-phase` breaks item frames, ladders, vines and scaffolding placed on you first.
- `anti-phase` — Places scaffolding inside players so their pearls land instead of phasing them.
- `AutoConcrete` — Drops falling blocks above enemies' heads.
- `AntiConcrete` — Places a button under yourself when enemies are nearby or dropping blocks above you.
- `AntiConcreteDetection` — Breaks buttons and torches inside enemy hit-box.
- `AntiFeetPlace` — Interrupts enemies FeetPlace with a chosen block (ender chest by default).
- `armor-notify` — Notifies you when your armor pieces are low.
- **THMcrystal aura** (`thmcrystal-aura`) — Lambda-based crystal PvP with obsidian support, five prediction modes, lethal finishers, optional target extrapolation, face placing, place-on-break, anti-weakness, wall ranges, attack timing guards, mine-ignore, and Speedmine Auto Mine coordination that can attack as soon as the opening break is sent (`attack-on-break`).
- `mainhand` — Refills a hotbar slot with totems, with optional danger-based selection and a golden-apple bind. Based on [Open Zio](https://github.com/minecraftlover74/open-zio).
- `anti-mine` — Phases, clips, pearl-crawls, or fills mined openings with fireworks when your surround gets mined out.
- `hole-jitter` — Random sub-block clips to break enemy crystal aura prediction.
- `pvp-sync` — Decides which PvP modules wait for each other: pearl holds, position holds, and a shared yaw-rate limit.
- `pearl-out` — Searches open pearl paths off-thread and throws to the safe spot farthest from enemies, then turns off.
- `projectile-thrower` — Throws the selected projectiles (snowballs, eggs, pearls, potions, XP bottles, wind charges) at the target nearest to your crosshair. Leads moving targets and aims up to make up for the drop. `delay` 0 throws every tick.
- `spear-counter` — Silently raises a hotbar spear and keeps it aimed at enemies attacking with one from any angle, so they take speed-based damage too. Pauses while you eat.
- `warp` — Spends saved-up movement in a burst while holding packets, so you appear to teleport. `aggro` paths into the nearest reachable enemy's hole and waits if none is in reach. Charge and fake lag follow [Open Zio](https://git.spectrum.best/SpectrumDevs/open-zio).
- `auto-mace` — Climbs with fireworks, dives onto the best target and smashes it while gliding, then repeats. Picks the strongest hotbar mace for the fall and the target's armor, and can wear a chestplate for the hit.
- `mace-rocket-test` — Repeats mace smashes while gliding: full dives from a set height, or small dips above the target, with an entity selector and optional rockets.
- `Loadouts` — Save and load inventory configurations.

## HUD Widgets
- `online-friends` — Displays online friends from your friend list.
- `Dubs Count` — Displays how many dubs are in render distance.
- `Highway-hud` — View highway distance, block counts, Dug/Paved rates, and restock ETA.
- `highway-length-hud` — Shows the mapped length and paved distance of the current 6b6t highway.
- `THM-welcomer` — Advanced Welcomer.
- `crystal-metrics` — ThunderHack style monitor.
- `THM Member Hud` — Shows all online THM members and ranks.
- `KOS Hud` — Shows all online Kill-on-Sight (KOS) players.
- `tunnel-miner-hud` — Displays Tunnel Miner stats.
- `elytra-flight-hud` — Displays Elytra Route flight stats.
- `afk-logout-hud` — Displays AFK Logout remaining time.
- `totem-pop-hud` — Shows how many totems of undying you've popped, like an item count.
- `player-list-hud` — Lists players in render distance, with configurable ping/distance/hp/armor/totem columns.
- `packets-hud` — Sent, received and total packets per second or per tick, with separate sent/received packet filters.
- `fps-hud` — FPS timed from every single frame, without smoothing. `average` counts the last second instead; `update-delay` limits updates in milliseconds.
- Meteor's HUD settings have `update-delay`, which sets the update delay of all text elements at once.

## Keybinds
- `B` — Emote wheel. Hold it, point at an emote and release, or tap it and click. Scroll for more pages. Rebind it under Options → Controls → THM Addons.
- `F3 + A + S` — Hold F3 and A, press S: requests an outer-chunk refresh by briefly reporting view distance 2, then restoring the previous options. Nearby chunks can remain loaded.

## Commands
- `center`
- `eclip`
- `desync`
- `uuid`
- `emote` — Plays `wave`, `clap`, `cheer`, `salute`, `point`, `facepalm`, `dab`, `dance`, `spin`, `tpose`, `sit`, `lay`, `flag`, `griddy` or `beacon`; `stop` ends it. Looping emotes end when you move. Nearby players with THM Addons see them on any server that relays skin layers; others only see your skin layers flicker briefly. `flag` hammers a flag into the ground and `beacon` slams down a beacon whose beam ends at the first ceiling. Both have sounds, and the props stay until their chunk unloads or you leave the server. KitBot performs one of the two at random while it updates a highway. Keybinds for single emotes are in the THM tab under Emotes. Emotes are Blockbench animations; see [Making emotes](emotes/README.md).
- `serverinfo` — Server diagnostics with estimated uptime, TPS, host, brand/version, ping, players, world age, distances, traffic, session duration, plugin/mod hints, server commands, and channels. Command lists exclude client-only commands. `plugins` uses server tab completions when no hints are exposed; `plugins scan` retries explicitly. `keepalives` lists the last 30 keepalive IDs behind the uptime estimate. The general overview stays passive. Lists accept a page number.

## UI

- Drag servers into folders in the multiplayer list. Right-click a folder to create a subfolder. Search by name, alias, or address.
- **Join 6b6t** below Options and Quit Game uses the first saved 6b6t address or falls back to `6b6t.org`. Toggle it in **THM Menu → Join 6b6t Button**.
- **Anti-bot verification**: the 6b6t anti-bot disconnect screen gets an always-on "Open verification link" button (adapted from Powie69's 6Bees).
- THM capes use Minecraft's normal cape renderer.
- THM world lines are anti-aliased; set their thickness with `line-width` in the THM tab under THM Rendering.
- The THM tab shows the cracked-account password only for offline UUIDs; hiding it preserves its saved value.
- Custom THM categories: `THM Highway` and `THM PVP`.
- Sneak and right-click a boat with a block in hand to place it on top of or beside the boat. Sneak-clicking a chest boat then places the block instead of opening it.
- Disconnect button on the vanilla "Loading terrain" screen, which otherwise has no way out when it hangs.
- GUI themes: `Dark`, `Snowy`, `Lambda`, `Stardust`, `Midnight`, `Monochrome`, `Nether`, `BepHax`, `Violet Glass`, `Liquid Glass`.
- **GUI → Appearance → Click GUI Animation** changes how the Modules screen opens and closes. Choose Fade, Scatter, Drop, Unfold, Split, or Ripple. Set **Animation Speed** to 25–300% for any preset.
- **GUI → Sounds** plays sounds for module and option hover, module toggles, right click, button clicks, checkboxes, sliders, dropdowns, typing, and expanding or collapsing categories and sections. Each event has its own sound, volume, and pitch, hidden while the event is off. On by default.
