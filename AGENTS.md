<!--
  This file is part of THM Addons — https://github.com/Leonn170709/THM-Addons
  Copyright (c) THM Addons contributors. Credit the devs, keep the link.
  By using this code you agree to the license terms and to keep your repo public.
-->

# AGENTS.md

This file provides guidance to Codex when working with code in this repository.

## What this is

THM Addons is a **Meteor Client addon** (Fabric mod) for Minecraft 26.3 — highway automation,
travel, PvP, and QoL modules. It's not a standalone mod: it registers modules/HUDs/commands into
Meteor Client via `MeteorAddon`, and several modules require Baritone to be present.

Branches `1.21.11` and `26.2` keep the older versions. Branch `26.3` uses Mojang names, Java 25,
Fabric Loader 0.20.1, Fabric API 0.170.0+26.3, and Meteor 26.3-SNAPSHOT. API changes from 26.2: `docs/PORT_26_3.md`.

## Code comments & setting descriptions

Keep simple decision chains in the module. Do not extract helper classes solely to unit-test them.

Keep both as short as possible. A comment states the one non-obvious fact (a constraint, a
gotcha) and stops — no rationale essay, no restating what the code already says. A `Setting`
`.description(...)` is a short user-facing label, not documentation — say what it does, not how,
why, or which other settings it interacts with. If it needs more than one sentence, it's too long.

## Build & run

The wrapper uses Gradle 9.8.2 with Loom 1.19.3. Dependency versions live in `gradle/libs.versions.toml`.

- `./gradlew build` — full build with parallel JUnit tests and the Minecraft startup test on every run;
  failures fail the build. The jar lands in `build/libs`.
- `tools/scripts/test-async.sh` — background build and JUnit tests; prints the log and exit-code paths.
  JUnit schedules `MinecraftStartupTest` first alongside the Java tests. It runs four isolated
  clients concurrently, testing OpenGL and Vulkan with and without Patchy. Each verifies its
  backend and closes after one second at the main menu. Missing startup, crashes and a three-minute timeout fail.
  JUnit runs one concurrent test class per CPU thread. Other test methods in each class run sequentially by default.
- `./gradlew checkBuildRules` — standalone block-state checks for Baritone build rules; initializes vanilla registries without starting a client.
- `./gradlew checkShaders` — SPIR-V compiler and linker tests for the background and `post` shaders. Requires `glslangValidator` on PATH (`glslang` on Arch, `glslang-tools` on Ubuntu).
  Local `test`/`build` skips shader checks if the compiler is unavailable; CI requires it.
  No GPU or client is started.
- `./gradlew runClient` — launch a dev client with the addon loaded (via Fabric Loom). Autonomous
  client tests, including creating and joining local test worlds, are allowed for this repository.
- `./gradlew test` — JUnit 6 tests in `src/test/java` (also run by `build`). Apart from
  `MinecraftStartupTest`, they run without a game or Minecraft's bootstrap/registries (vanilla value
  classes like `BlockPos` are fine). Pull testable logic out of modules into `utils/` classes
  (e.g. `AdaptiveRate`, `GhostBlockProbe`) instead of testing a `Module`. Check runtime behavior
  with client tests. IntelliJ setup: `docs/running-tests-intellij.md`.

### Client validation

Use a separate run directory and local test worlds. Preserve existing worlds and player configs.
Test OpenGL and Vulkan separately; confirm the active backend in F3 or runtime device information.
Record startup, world join, errors, and observed results in `docs/PORT_26_3.md`. Distinguish compiler
checks, runtime checks, and visual checks. Shut down test clients cleanly when testing ends.

### API endpoints and authentication

`APIUtils.java` holds the HTTPS endpoint URLs and the updater's public verification key.
All THM API requests, including public GETs and the updater, require a valid token.
Keep tokens, webhook URLs and private signing keys out of Git.

`TrustedHttp` skips authenticated API traffic before DNS or connection setup unless the current token is a full UUID.
Member refreshes need a world and a token. Deferred member fetching remains eligible until a request can start.
Member HUD uses authenticated `GET /users` for linked accounts and Discord names. Queued requests use the current configured token; the server still validates ownership and membership.
Cape index entries may list `ranks`: only those ranks can select the cape (`CapeManager.canWear`, `POST /cape`), but it renders for everyone.
`THMSystem` publishes credential changes through volatile snapshots for worker reads.

Highway status and PoW send a compact `report` through `APIUtils`, with the token in the Bearer header.
Status sends the current road ID. PoW sends the road ID for the built segment. Both include the loaded addon version.
Main-highway work toward spawn reports `back`; automatic paving updates then target `backE`. Every axis is dug, so there is no dug variant.
Manual pause uses the saved build endpoint. Keep exact coordinates out of API reports.
`HighwayLengthHud` matches the current road locally and reads mapped lengths from public `GET /highway-lengths`.

Every outbound request — API calls and player-configured webhooks alike — goes through
`TrustedHttp`, not raw `HttpURLConnection`: it rejects non-http(s) schemes, resolves the hostname
and blocks loopback/RFC1918/link-local/CGNAT/metadata targets (SSRF), only follows same-host
redirects (capped at 3 hops), caps response/request bodies at `MAX_JSON_BYTES`, and refuses to let
a webhook body carry the API token or the cracked-account password. If an HTTPS (API/IMAGE) request
fails before anything is sent (DNS/TCP/TLS), it retries via 1.1.1.1 DNS-over-HTTPS over a direct
TLS socket (`exchangeDirect`, same cert/hostname checks) and sticks to that for the session. Logs
never contain the API URL/host (`TrustedHttp.describe` redacts them).

### Credit header

After creating or editing files, run `tools/scripts/add-credits.sh <file ...>` on every changed file.
It prepends the standard THM Addons license/credit header (see any existing file's top comment for
the exact text) if it's missing. It only handles `.java/.c/.kts`, `.md`, and
`.sh/.properties/.yml/.toml`-style comment syntax; other extensions are left alone. The script is
idempotent, so include all changed files with supported extensions even when they already have a
header.

## Architecture

**Entry point:** `THMAddon.java` implements `MeteorAddon`. `onInitialize()` is where every
module, command, HUD widget, and GUI theme gets registered — that method is the map of everything
this addon ships. `Main.java` is unrelated: it's the jar's `Main-Class`, only run if someone
double-clicks the jar directly (outside Fabric), and just shows a "wrong way to run this" dialog.

**Startup gating:** `onInitialize()` checks for required mods (Baritone) before registering
anything and hard-exits (`System.exit(1)`) if missing. The popup goes through `utils/StartupDialog`,
which forks a second JVM running `Main` (Swing): the game's JVM is `-Djava.awt.headless=true`, so
neither Swing nor Fabric Loader's own error window can open a window in it — Loader forks for the
same reason. `TinyFileDialogs` is only the fallback (it shells out to zenity/kdialog on Linux and
shows nothing when neither exists); last resort is the log plus stderr. Baritone is required at
startup, so `THMHwyMonitor` and `HighwayTools` are registered without a separate availability check.

**Package layout** (`src/main/java/xyz/thm/addon/`):
- `modules/` — one class per Meteor `Module` (highway, PvP, utility, etc.). Follow the existing
  pattern: `SettingGroup`s + `Setting<T>` builders from `meteordevelopment.meteorclient.settings`,
  `@EventHandler` methods for Meteor/Fabric events. Register modules in `THMAddon.onInitialize()`.
- `mixin/` — split by target: `meteor/` mixins patch Meteor Client's own classes (to extend modules
  Meteor doesn't expose hooks for), `sodium/`/`xaero/` patch those respective mods, `accessor/`
  holds `@Mixin` accessor interfaces for otherwise-private vanilla/Meteor fields, and the rest
  patch vanilla. Mixin classes must be listed in the matching `thm-addon*.mixins.json` file or
  they silently never load.
- `hud/` — HUD widgets registered via `Hud.get().register(X.INFO)`.
- `commands/` — chat commands registered via `Commands.add()`.
- `gui/` (+ `gui/themes`, `gui/widgets`) — custom GUI themes and screens. `HighwayBuilderScreen`
  replaces HighwayBuilder's flat settings list (tabs + search + status/start/stop/profiles). The
  swap happens in `GuiScreenMixin` on `Gui#setScreen`, not on `GuiTheme.moduleScreen`: third-party
  themes (e.g. Catppuccin) override that method with their own module screen. Defer live layout
  refreshes while the left mouse button is held to keep slider bounds stable.
  `ClickGuiAnimation` uses the active theme's Modules screen check and Meteor's transition progress.
  Apply offsets before each theme draws its panels. Keep Catppuccin's rounded-renderer hook optional.
  Liquid Glass captures the backdrop at the first pane each frame and refracts it before drawing
  each pane's controls and labels.
- `system/` — `THMSystem` (persisted addon-wide config/state) and `THMTab` (the "THM Addon" tab
  in Meteor's GUI, separate from module categories). The updater button sits at the top of this tab;
  channel and auto-update preferences live in `UpdaterScreen` and persist in `THMSystem.updaterSettings`.
  `Browse history` opens the build list with Install/Browse actions and an Installed marker for the JAR on disk.
  Its signed feed and JAR installation live in `utils/AddonUpdater`, with server setup in the gitignored
  `docs/UPDATER_SERVER.md`. Feed entries and downloaded JARs must match the installed `github:branch`
  and Minecraft version.
- The updater restarts through Prism when it recognizes the instance, or starts Fabric with the
  current Java settings and game arguments. Session arguments travel through pipes. On Windows,
  a locked addon JAR is replaced after Minecraft exits.
- `utils/` — shared helpers; notable ones: `THMUtils`, `ThmMembers`/`CapeManager` (backed by
  `APIUtils`), `utils/server/` (server status/reconnect), `utils/kitbot/` (KitBot chat
  integration), `utils/webp` (WebP image decoding for capes/icons), `PacketPlaceTracker` (shared
  one-packet-per-block tracking for packet placing: re-send only after the server reports air, or after three server time updates arrive without an answer (two when updates arrive further apart than a round trip); use it
  from any module with a packet place mode instead of re-sending every tick). `dueWithin(ticks)` counts
  its upcoming probes so callers can keep packet budget for them; `probeRoom` defers probes past a caller's budget.
  `AccountUtils` shares offline-UUID detection between `.uuid` and cracked-password visibility; hidden values remain saved.
- `settings/` — custom Meteor setting widget types (e.g. `StringMultiSelect`) beyond the stock ones.

**Categories vs. tabs:** Modules register under Meteor `Category`s (`THMAddon.MAIN` = "THM
Highway", `THMAddon.PVP` = "THM PVP") via `onRegisterCategories()`. `THMTab` is a separate,
addon-specific settings screen — don't confuse the two when adding a new module's config surface.

**Highway restock inventory:** `Manage-hotbar` defaults to supply slots 5-9 and uses active Hotbar Manager assignments when available. Hotbar Manager pauses during builder-owned restocks. Trash limits include hotbar stacks. Offhand refills preserve reserved hotbar slots. Keep the EChest reserve outside the hand used for packet-only replacement. Container targets round standing Y like the blockade iterators; single EChests need a clear lid.

**Highway shulker recovery:** `ShulkerRecovery` watches the restock shulker and, once its block is gone, holds every builder state until the item is back and the player stands where it broke it. Do not add per-break-site pickup checks.

**Highway restock stalls:** MineEnderChests clears obstructions and honors sign protection. Prioritize queued pickaxe restock before retrying the obstruction. ThrowOutTrash times out after repeated attempts without progress. Its drops stay within the PaketLimiter click budget; a cancelled drop empties only the client slot. `fast-restock` ends the post-drop wait only after thrown items were seen and have left the blockade area; otherwise thrown trash lands inside and is picked up again. It also lets `tickDrivingTrash` throw trash backwards while building, so ThrowOutTrash hands back at once when none is left. Loose paving blocks, food and ender chests are never thrown while driving; dug filler (`HighwayMaterials.DIGGING`) is trash even when it is in `blocks-to-place`. While digging, `isUnneededPaving` makes loose paving blocks trash too, even protected ones, but shulkers with them stay. Pick drops with `findTrashDropSlot`, which spares the kept filler stack. It also shortens the blockade teardown wait to 4 ticks. 6b6t main breaks at most one ender chest per tick, so more echest cycles per tick only waste placements. With a full inventory, mining drops trash first and ends early once none is left. A supply stack held with a full inventory takes a reserved hotbar slot, then replaces trash, then the smallest paving stack.

**Highway offhand build:** Disable silent hotbar swaps while `offhand-build` is on, including main-hand fallbacks and ender chest rebreaks. A usable offhand stack replaces a latched hotbar placement slot. Paving continues while KillAura fights if the active row needs no mining. Top-ups never leave a cursor remainder; that blocks later top-ups. After ender chest mining, offhand paving waits one round trip: the server may still hold chests there and would pave with them. With `multitask`, `tickOffhandMeal` borrows the offhand for a gap while digging; `borrowedOffhandSlot` remembers where the blocks went, and food counts must include the offhand.

**Highway restock placement:** Use normal placement for containers. Inventory's `enclosure-placement` defaults to Pace and uses the remaining shared packet budget. Normal places one block per tick. Confirm each target separately and retry in the selected mode. OnPlace's default-on `predict-rebreak` predicts air inside the sent STOP's sequence while server air updates stay fresh.

**Highway build profile:** Default-on `send-build-profile` posts a gzip `BuildProfile` to `/build-profiles` on stop and hourly. `tickBuildProfile` credits real time to `profilePhase`, which the previous tick set through `step`, `forwardWait` or a pause, and falls back to the state name. `BuildProfile.count` records setbacks. Name new steps so a slow phase explains itself without debug logs. Keep names, roads and coordinates out; labels allow only letters, digits, `.`, `-` and `_`, up to 32 characters, since the API rejects others. `changedSpeedSettings` is an allowlist; never add text settings such as the webhook.

**Highway packet budget:** The General toggle alone controls budgeting. Reset it before tick early
returns and initialize it before double mining. Fast Packet Build uses the allowance actually
left after mining, independently of Experimental. Preserve pending-target duplicate protection. Supported placements are tracked too, with a timed retry after one round trip: repeats before the answer wasted a quarter of the placement budget in large holes. A pending air placement no longer pauses placing ahead.

**Highway lookahead:** Rows ahead are created on solid ground, which drops their placements. `requeueDugPlaceTasks` restores them from the row template once the ground is dug. Instant blocks ahead are mined by the inline pass, also with Double Mine on while no slow break is running.

**Highway fluids:** `queueFluidSeals` fills fluid in or next to a row before `runForwardMineWork` opens it, for lookahead rows too, and holds the blocks in `fluidHeld` meanwhile. `FLUID_SEAL` tasks are dropped after `MAX_SEAL_TICKS` on one row; `LIQUID_PLACE` inside the row still holds it. Fluid in the dug tunnel behind the row stays unfilled.

**Highway packet digging:** The default-off `packet-dig` replaces `packet-borer` in saved settings
and presets. Send one START for instant-break highway targets without client prediction. Wait for
server block updates before crediting a dig and keep pending targets in the movement checks.

**Highway co-op mining:** Default-off `co-op-mining` skips blocks in `MiningClaims`, built from other players' break progress packets because the level keeps only one block per player. Entity IDs decide mining order and ties, since every client sees the same ones. Instant breaks send no progress, so only the order splits them.

**Highway legacy airplace:** Paving's default-off `legacy-air-place` restores the 1.21.11
center/UP click only for unsupported packet placements. Keep confirmation and duplicate guards.
Smart uses the closest usable contact face. Reachable unsupported targets in the active scheduler
row pause supported placements and placement lookahead until they are resolved.
Experimental Packet Build toggles independently test sequenced sends, timed Air Place retries,
and direct center/UP clicks. The default confirmation path still uses probes.
Each placement module has a default-off Packet toggle. Its Packet Mode dropdown defaults to Burst, which measured fastest on 6b6t.
Pace, Burst and Refill share the nine-placement budget per 320 ms. Burst also spends a reopened window from HighwayBuilder's render frame instead of the next tick; elsewhere it behaves like Pace. Refill returns slots continuously and loses about half its sends on 6b6t. Strict caps accepted placements at six per 10 ticks and ten per 2 s over sliding windows; rejected attempts don't count, so a reject doesn't extend the lockout. 6b6t main does not enforce it. Use nine as the local placement cap and skip batch delays. Direct sends, normal placements, and confirmation probes bypass the shared budget.
Use `PlacementUtils` to apply the mode at the send. HighwayBuilder's default-on `packet-build-predict-items` shrinks the held stack per packet placement; without it, a stack ending mid-burst wastes the rest of that burst. Use the hand holding the placement item and keep offhand placements free of hotbar changes.
With Check Behind, hold movement for reachable repairs even
when the active row has no forward boundary. Double Mine promotes N to P after a sent STOP.

**Local client diagnostics:** `-Dthm.localClientBridge=true` enables a private Unix socket.
Find its path in `latest.log` and send one JSON line per connection. Methods are `status`,
`settings` and `toggle` (optional `module`, default HighwayBuilder), `set` (`module`, `setting`, `value`), `modules`, `inventory`, `start` (optional `yaw`), `stop`, `goto` (`position` as "x,y,z", walks there with Baritone), `chat` (with a `message` string) and `join6b6t` from the title screen. Status includes hunger, saturation (synced only when hunger changes), effects, confirmed and refused breaks, `pacedSends`, Speedmine counters and `packets` (Paket Limiter ticks by packet count).
Run actions on the client thread and keep chat messages local. Exclude secrets from responses.

**Hub Cleaner:** `docs/hub-cleaner/SPEC.md` is the source of truth, including its design notes.
Geometry and detection live in `utils/hub/` without Minecraft classes. Diagonals must keep matching
HighwayBuilder's providers.

**Emotes:** `utils/Emotes` signals through the skin-layer byte in the client options, which vanilla relays to nearby players: bit 7 marks a signal, bits 0-5 hold the emote ID (0 stops), the position in `emotes/ids.json` plus one. Keep the hat bit, since changing it broadcasts server-wide, and restore the real layers after 10 ticks. Other client-options packets are held back meanwhile, so layer togglers cannot overwrite it. Leave ID 63 unused: NPCs may set every bit. Only append to `ids.json`. Animations are Blockbench Bedrock files read by `EmoteAnimation`; files in `thm/emotes` are local previews. Guide: `docs/emotes/README.md`. `EmoteMixin` poses limbs; `GhostRenderMixin` moves the body. Files carry `sound_effects`; a resource pack may add a looping `emote.<name>` song, but ship only redistributable music. `EmoteProps` renders the `prop` bone as an item that stays until its chunk unloads. KitBot sends the `flag` and `beacon` IDs itself, so keep the bit layout in sync with its `emote` worker method. `EmoteWheelScreen` is the vanilla `B` keybind; its center preview uses `Emotes.preview`, which poses a render state under a reserved ID.

**Highway KitBot novices:** `settingsView()` drops KitBot Integration for confirmed `ThmMembers.isNovice`
players; `disableKitbotForNovice` turns its toggles off on tick, activation, preset and profile loads.
An unknown rank keeps the settings. Kitbot Frontend and the chat router stay ungated.

**Highway KitBot stock guard:** Remaining supplies or an unchecked bank trigger bounded local
restock recovery before order entry. Reopen enabled sources and preserve the configured bank order;
do not treat the stock veto itself as a fatal error.

**Highway KitBot updates:** Send periodic and finish updates through `KitbotFrontend.sendUpdate`
to share the request window with restock orders. Defer during queued/active restock and collection;
update outcomes must not finish or fail a kit order. Main-road updates require outbound building.
Official Nether rings and diamonds use authenticated status checkpoints, without teleport or home handling. The None profile reports its mode from placement materials, with a stable floor and height fallback.

**Highway finish update:** `FinishUpdate` outlives the module on the event bus: it waits for the
KitBot window, sends the update, then runs the disconnect of an automatic stop. Finish and
periodic updates each have a default-on toggle; keep them and the interval outside `sgKitBotIntegration`, which Novices lose. Automatic updates send `$update <home> auto`.

**Highway Coordinator:** KitBot picks and reserves the road (`$goto free`/`dugfree`); the addon only
reads the home from its reply. `HighwayTraveler.startTrip`/`endTrip` borrow and restore the user's settings.

**Highway autosetup:** HighwayBuilder configures and enables Speed Mine, Reach, Velocity, and KillAura on startup and resume. It also enables Criticals with its existing settings. KillAura setup leaves addon settings such as Smart Timing alone.

**Highway speed:** Above 6.0 b/s the builder sprints through its own input; without sprint or at 6 hunger and below it is capped at 6.0. Sprint speeds turn on Auto Eat, since each broken block costs 0.005 exhaustion (about one hunger point every 4 s at 200 breaks per second). 7.9 b/s holds, 8.1 gets set back. AntiHunger is suspended while building: its airborne flag makes the server mine 5x slower and refuse every instant break that arrives after the move, and it cancels sprint packets. Default-on `save-hunger` replaces it: each sprint move is sent airborne, so the server charges no sprint food, followed by a ground flag for the digs.

**THMScaffold:** Replaces the legacy `scaffold-THM` module. `modules/THMScaffold` owns settings and
its optional packet budget in one source file. Radius controls the build area; fallback support searches use the player's block reach
on the placement plane. Air-place uses existing faces first and horizontal faces for direct clicks.
Packet-place-once controls confirmation waits; disabling it retries each tick within the placement
and packet budgets. Successful sends keep their per-tick reservation across radius and lookahead.
Meteor Scaffold is unmodified. The budget reserves complete placement transactions;
`PaketLimiter` always allows hotbar slot changes to preserve swap recovery.

**Shared inventory swaps:** `SwapManager` owns silent hotbar holds and nested temporary actions. `DeepSwapManager` stages inventory items with checked restoration and preserves managed hotbar slots. Swap worn chest items with `InventoryManager.swapChest`; Meteor's `SlotUtils.indexToId` returns the leggings for the chest slot. Use `InventoryManager.withItem` for temporary item use; do not add another global swap-back record. Inventory swaps never stop movement. Packet slot tracking advances on `PacketEvent.Sent`; multi-click inventory transactions check the limiter budget first.

**Swings:** Mining and attacks use `SwingMode.attackSwing`, which sends the punch packet. Placements and item use call `interactSwing`: since 26.3 the server swings by itself, so they cost no swing packet in any budget.

**Placement helpers:** `PlacementUtils` finds real support faces, samples visible click points for strict placements, and finds short support paths one step at a time. Placement modules keep their own packet budgets and confirmation rules.

**Loadouts:** New saves store stack components and minimum quantities through the 26.2 registry codec. Read legacy item-ID strings without inventing components. Preserve unreadable files and write replacements atomically. `checkInventoryRules` verifies item components, shulker contents and queue-through rays without a client.

**Highway utility settings:** General's `catch-up-pacing` carries deferred ticks through `DeltaTracker.Timer`. Inventory's `Anti-drop` filters Meteor drop events with a scoped cursor recovery bypass. Both default off and run only while HighwayBuilder is active. `ModulesMixin` migrates the former standalone settings.

**Optional utilities:** `ShulkerOverview` uses `RenderUtilsTHM.renderItemBadge` and bounds its component cache. AutoArmor mending rotation and AutoTotem pop refill are opt-in. AutoTool's default-off `inventory-switch` stages tools through `DeepSwapManager` and restores them once mining stops.

**Meteor BetterTab:** `BetterTabMixin` adds the Extra group; `utils/ExtraTab` holds its settings. `PlayerListHudMixin` scales the overlay through the GUI pose and lays out for the scaled width. Auto scale lifts the size limit, overrides vanilla's and Meteor's columns at the first header read, and sizes each column to its longest name. Filtering and sorting replace vanilla's comparator before Meteor's size limit.
With `fast-tab`, `GuiRenderStateMixin` finds an element's GUI layer through `utils/StratumIndex` instead of walking every layer; tab rows that overlap by a pixel stack hundreds of layers. `thm-addon.classtweaker` opens `GuiRenderState$Node`.

**Meteor Offhand:** `OffhandMixin` adds `held-item-filter`: Off, Only when holding, or Only when not holding. `held-items` supplies the whitelist/blocklist. Filtering includes Offhand's totem swaps and releases its lock when blocked. `ModuleMixin` migrates the old toggle.

**Meteor BlockESP:** `BlockESPMixin` keeps one `CachedMesh` per ESP chunk, keyed by `thm$versions`; bump it with `thm$touch` whenever a chunk changes. The worker searches, links (`utils/BlockSearch`) and flood-fills groups unlocked, and takes the `chunks` lock only to swap the result in. Merge the smaller group into the larger; growing groups block by block is quadratic.

**Meteor AutoFish:** `AutoFishMixin` adds default-off `random-rotate` and `random-move` after fish reels.
Wait for the bobber to disappear, step back and return, look away and back, then permit recasting.
Movement uses collision-checked sub-block steps and cancels for manual input, world changes, or timeout.

**Halo:** The optional `HaloPacketLimiterMixin` exempts packets sent from THM code from Halo's limiter, which drops digs past 100 per second and looks like a server limit. Meteor's own modules stay limited.

**Distant Horizons:** The optional `DistantHorizonsLightmapMixin` binds the level lightmap when DH requests it. Meteor Fullbright Gamma skips DH's normal lightmap hook; preserve both Blaze3D textures and native OpenGL IDs.

**Highway Traveler:** A suspected end is held still and re-checked before it counts; fast flight outruns chunk loading. `stop-at-end` Auto follows the THM profile, else the floor at the start; Highway Coordinator uses it. In flight, ends are scanned past the navigator's lookahead and approached in a straight line, since the navigator turns away from the end wall. Repair scans stop at the first unloaded row. In the paving profile only the floor triggers a repair. The builder starts only after the player has landed. The default VolytraFly mode drives that optional addon by module name and falls back to Bounce without it. VolytraFly releases keys it did not press itself, so its auto-pilot flies forward while Traveler sets the yaw and, after its `PlayerMoveEvent` handler, the climb. Flight modules and their settings are restored on deactivate.

**Highway fall-save:** Default-on `fall-save-setback` sends one upward move per fall so the server sets the player back to the last ground position. Air place only runs after that setback times out; HwyMonitor recovers a failed setback after landing.

**Highway pause:** Manual pause checkpoints stats and fully deactivates the builder. An independent return listener uses Baritone before reactivation; failures retain the pause. Return positions last for the client session and require the original world and dimension.

**Highway statistics:** Movement/world-change invalidation is commented out. Ignore saved invalidation flags and allow legacy artifacts without continuity metadata. Keep finite-coordinate validation and the adventure-lobby checkpoint behavior.

**Highway block rates:** `BlockRateSample` measures counted Dug/Paved work each monotonic-clock second and averages actual client ticks. Both control screens toggle `block-rate-debug`; `block-rate-mode` selects BPS or blocks/tick. Packet placements count only after the block appears; repeated sends share one expiring confirmation.

**Reconnect lobby portals:** Only armed reconnects walk to portals. Adventure Overworld is the main lobby; Adventure End is backup/transfer unless trusted cracked-auth evidence applies. Choose the nearest loaded portal from lobby entry and advance only on server-state changes.
6b6t's backup server can run in Survival; its system notice ("sent you back to the backup server") marks the connection as transfer.
Read gamemode from `mc.gameMode`, since tab-list mode can remain stale across transfers.

**Quick reconnect:** `utils/server/QuickReconnect` retries network failures after 3.5 s, doubling to 28 s, and turns AutoReconnect off on kicks a retry cannot fix. It acts only while AutoReconnect is on, since modules turn that off to stay disconnected. Disconnect reasons sent by modules must start with `[` or `THM`.

**Stats screenshots:** Capture after `Minecraft.renderFrame` draws the GUI. Disconnect proof must match the expected reason/stats and complete two visible frames; keep disconnect captures alive across `GameLeftEvent`.

**Screenshot clipboard:** Windows writes CF_DIB directly through Minecraft’s bundled JNA, using the game window as owner and retrying clipboard locks. Keep Linux clipboard tools Linux-only and preserve AWT errors if their fallback also fails.

**Highway status and PoW:** Append `:pave` for HighwayBuilding or `:dig` for HighwayDigging to status and PoW payloads, including off-main PoW. None omits the suffix. Send status on startup, profile changes and every five minutes. Kitbot validates the selected mode's block-to-distance floor; legacy PoW uses fresh status confirmation or estimation.

**Better Baritone Build:** `BetterBaritoneBuild` indexes opened chests, barrels, and placed shulkers per world/dimension.
`BaritoneBuilderMixin` captures missing materials directly; a temporary process fetches them without cancelling the build.
`BuildSchematic` applies local replacement/acceptance rules and optional log stripping without changing global Baritone settings.
Enable before starting a build to attach its schematic wrapper; keep an axe in the hotbar for stripping.

**Axis Viewer:** Nether highways include XaeroPlus rings, diamonds, the 50k grid, and 125k extensions.
Clip lines to the render camera's horizontal render distance before calling `RenderUtilsTHM`; reuse clipping scratch storage.
`utils/XaeroMap` draws these and other module lines (Tunnel Miner, Elytra Route, Highway Traveler, Hub Cleaner, HighwayBuilder) through XaeroPlus's `DrawManager` (no mixin), in memory only; call it only when `XaeroMap.LOADED`. `onDeactivate` runs while `isActive()` is still true, so suppliers check it instead.
HighwayBuilder's default-on `auto-align` uses the same segments at startup and checks lateral drift
each second during grounded forward building. Realignment preserves direction and statistics.
Migrate legacy `align-first` in module configs, profiles and named presets before applying settings.

**Monitor recovery:** Capture monitor-owned builder pause intent before disconnect cleanup. Cancel
Baritone on leaving the main server and prepare reconnect even when the monitor paused the builder.
Normal grounded drift uses `Misalignment`, including its server-state and maximum-distance gates;
airborne height changes alone do not trigger correction.

**Online player names:** `utils/server/OnlinePlayers.getNames()` merges known profiles with fresh
`/msg ` completion names for HUDs, friend sync, and KitBot. Requests are shared and demand-driven
(every 10 seconds); names expire after 30 seconds and clear on disconnect or connection changes.
Use real profiles/entities for UUIDs, skins, ping, and world operations. `isOnline()` returns null
when an absent player cannot be checked against fresh completion.

**Anarchy join:** `AnarchyJoinMixin` sends an empty `anarchymod:join` packet directly after
`ClientPacketListener.handleLogin` on recognized anarchy hosts, unless AnarchyMod is installed.
No Fabric payload registration is needed. `BlockedServersMixin` bypasses Mojang's blocklist when
`ThmMixinConfigPlugin` finds its Patchy target at runtime.

**Server diagnostics:** `.serverinfo` passively samples keepalives and world-time packets.
`utils/server/ServerTelemetry` keeps bounded clock/TPS samples. Uptime is a host-clock estimate,
not proof of OS/process uptime; epoch/random IDs remain unavailable. World age is separate.
`plugins` and `commands` use snapshots decoded from incoming server command packets, never the live
Fabric-merged dispatcher. Namespaces are hints, not an installed-plugin list. `plugins` falls back to
server version/about and root tab completions when empty; `plugins scan` explicitly retries. Match
request IDs, stop after two five-second attempts and clear connection state. General `all` stays
passive. Do not execute discovery chat commands or send payload probes. `channels` lists exposed metadata.

**Channel Logger:** Observe the client-side Netty packet codecs to preserve unknown payload bytes.
Copy payloads before asynchronous logging and keep the packet buffer's indices and reference count untouched.
Log to `logs/thm-channels/` with a separate file per connection and apply redaction before file or chat output.

**Crystal Aura:** `modules/CrystalAura` ports Lambda's opportunity scoring and prediction modes. Its visible title is THMcrystal aura; `thmcrystal-aura` keeps Meteor's registry intact. Async work stays bounded and runs world operations on the client thread. Default-off extrapolation, face place, place-on-break, anti-weakness, wall ranges, ticks-existed, attack factor, swap penalty, i-frame sync and mine-ignore come from Open Zio (MIT). Source and adaptations: `docs/crystal-aura-lambda-port.md`.

**Server motion:** `EntityServerMotionMixin` keeps the velocity from 26.3 movement steps. `MotionExtrapolation` starts from the last server position and falls back to rendered motion on older servers.

**Auto Mine Sync:** Crystal Aura can rank Speedmine Auto Mine targets by safe crystal openings. Simulate air only for target selection, then use the server block update for the actual crystal action. With default-on `attack-on-break`, `sentOpenings` counts an opening as air from the sent break until the server answers; delayed breaks still wait for the update.

**Mainhand:** Refills one hotbar slot through checked inventory swaps. Gapple Bind respects item use and interactive blocks, and temporary apple selection restores the previous slot unless the player changed it.

**Chunk refresh recovery:** `THMHwyMonitor` uses Baritone backsteps and `ChunkResync` to lower and restore the reported view distance. Resume requires server unload/reload evidence; never delete local chunks to force a resend. Vanilla clamps the server-side radius to 2.
Retreat uses the server's reported radius plus its tracking margin; travel and hold timeouts scale with distance.

**Server block updates:** `ClientLevelBlockUpdateMixin` handles Speedmine rebreak and Surround
replacement on the client thread before world application. Prediction retains the incoming state for rollback.
Speedmine also checks client replacements before and after placement ticks. Strong can retry its completed
target without an air confirmation; other pending normal breaks still keep validation priority.

**Speedmine Air Miner:** 26.2 and newer. The optional Air Miner group defaults off and claims ground around START/STOP mining packets, once per client tick. `utils/AirMiner` holds the claim for Speedmine and Nuker; it also repairs the false ground flag AntiHunger sends, and never starts a claim after a fall of more than three blocks. `PlayerAirMiningMixin` removes the local airborne mining penalty; Speedmine's custom progress uses the same eligibility. Claims expire and restore only on their original connection. Keep gliding opt-in and retain the speed cap. Source and manual checks: `docs/quiettee-air-miner.md`.

**Nuker:** `modules/Nuker` sends its own digs, so Speedmine never sees them. Blocks with one tick of damage of 0.7 or more break first, at one or two packets each, up to `packet-limit`. Default-off `packet-dig` skips client prediction like the builder and holds sent blocks back for a second unless they disappear first. Hard blocks start only once none is left: one waits for our STOP, one was stopped early and finishes on the server. A swapped tool mines from the next tick, since Efficiency counts from there.

**Speedmine timing:** Credit START and predict air only after `PacketEvent.Sent`, inside the action's
prediction sequence. Instant breaks send only START and bypass slots, queue and validation;
any START restarts the server's timer for a started primary. A STOP at 0.7 needs no validation; a first tick at 0.7 sends it in the same tick. Efficiency comes from the server item at tick start, since the server applies held-item attributes in its player tick. With an empty main hand, default-on `ready-tool` holds the tool for the looked-at block ahead of the click, so the first break already counts Efficiency. After a swap, `ToolLatency` keeps the lower Efficiency until a server tick must have passed, so the first blocks get START and STOP instead of a lone START the server may reject. Progress is the current per-tick damage times ticks since START plus one, like the server; rendering extrapolates the cached rate for at
most one tick without changing work. The rebreak monitor counts matching server air updates after a
confirmed initial break. Strong has no additional per-tick attempt cap.
The server keeps one delayed break and drops a sub-0.7 STOP meanwhile; the primary's STOP waits one extra
tick of damage then, and is sent again once that delayed break is confirmed. A break or delayed break
whose slot loses its tool (broken, moved) continues with the best hotbar tool. `cancel(pos)` drops a
queued or started block; a break already sent still finishes.

**Surround:** `modules/Surround` replaces SurroundPlus, retaining the `surround-plus` registry name
and showing as Surround. Both triggers repair client-world air; `onPacket` also preplaces on break effects
and server updates, skipping batch delay and queued rotation while keeping the tick limit. Predictions expire;
inventory swaps restore items and client/server slots. Compact dropdowns migrate previous toggle values.
Only Advanced starts collapsed; later layout changes remain saved.

**Surround Future mode:** `mode` Future runs its own path (`tickFuture`, `placeBatch`) and ignores packet modes, `replace-trigger` and THM shape settings. It repeats unconfirmed cells each tick, least recently tried first: up to `blocks-per-tick` per 300 ms burst, otherwise one. `pending` marks unconfirmed cells; repeats reuse the stored click and go out without prediction. Explosions refill at once. `migrateSettings` drops names it does not list, so add every new Surround setting there.

**PvP Sync:** `modules/PvpSync` decides which PvP modules coordinate; off, every module acts alone. AntiMine Pearl times the throw with `BreakPredictor` so the pearl lands as the block breaks: at 70% or 100%, learned per miner by `break-point` Auto from whether stage 9 was seen, or at once on the break effect. Toggles hold Surround placements and Crystal Aura attacks while the pearl flies, keep AntiMine and HoleJitter positions, and make Clip skip Surround refills. Rotating modules ask `PvpSync.allowsRotation` first: it holds turns shortly before a predicted throw and turns that exceed the shared yaw rate, until `max-hold` passes. Only the first rotation per tick rides the movement packet; further or direct rotations spend the `extra-packets` budget, which never yields to `max-hold`.

**Pearl Out:** `modules/PearlOut` stays on until it throws. Searches run off-thread in a pool of half the cores, on a client-thread snapshot, and finish on the client thread through `mc.execute` instead of waiting for a tick; failed searches retry after 250 ms. A 2° sweep simulates angles whose first three blocks from the pearl spawn are open, then refines the best landings at 0.5°. The pearl inherits the server's known movement: the last movement packet's delta, zero after a tick without one, and its on-ground flag. Vanilla teleports to the pearl's position from the tick before impact, so that point must be free, hazard-free and within `max-fall` of ground. The farthest landing from the nearest enemy wins if eight spread-shifted throws land within 4 blocks; the client thread re-simulates it before throwing.

**Projectile Thrower:** `modules/ProjectileThrower` solves the throw from vanilla flight values in `Ballistics`, including the 20° potion offset and your own movement. The use packet carries a fresh angle, since the queued rotation goes out a tick earlier.

**Spear Counter:** `modules/SpearCounter` raises a hotbar spear server-side only, since charged spears deal damage by relative speed. The server reports the use back, so it stops the client-side use each tick and cancels foreign release packets. Any raised enemy spear within `range` counts from every angle; a merely held one only while closing in. Its rotation skips `PvpSync.allowsRotation`, whose yaw limit would turn the spear away. Any sent slot change lowers the spear; `SwapManager` holds of higher priority take over lower ones.

**Auto Mace:** `modules/AutoMace` steers the real camera, since gliding follows it. Each dive tick simulates fixed look angles (`aim`) and takes the one in reach first. The hit goes out in `TickEvent.Post`, after the movement packet: one glide start stops the glide on the server, the attack smashes, a second resumes it. The server drops the fall distance to 1 while falling slower than 0.5 blocks per tick. With `chestplate` the glide ends by itself two ticks after the swap, and a miss falls unprotected until the elytra is back on.

**Warp:** `modules/Warp` raises Meteor's Timer while charge lasts and holds outgoing packets in `ClientConnectionChokeMixin`, below the send events, then replays them in order. Hold `ServerboundClientTickEndPacket` with the moves: 26.3 servers disconnect on two positions without one in between. A server correction drops held moves but still sends the rest. Aggro searches whole blocks with tick costs and steers through `PlayerMoveEvent`; modules that move the player must check `Warp.steering()`.

**AutoTrap and Self Trap:** AutoTrap plans around the target's current footprint and can build vertical supports for the roof.
Air Place prioritizes head-height walls, then the roof.
Logout traps use Meteor's recorded logout spots and share the live-trap placement budget. Surround's Self Trap adds head-height walls and an optional roof.
Both have a default-off predict toggle. `utils/BreakPredictor` resends one speculative placement per tick, shifted by ping, from 70% broadcast mining progress (vanilla's STOP floor) past full progress, and for a short window after each break effect to handle instant rebreak. 26.3 servers broadcast a level event per mining tick, sent after that tick's stage; `BreakPredictor.tick` counts them for the exact break tick and falls back to stage timing when they stop fitting one miner. Airplace clicks face the player or target so that a filled position spills into blocked entity space.

**PvP placement tracking:** Crystal Aura and Surround advance placement state only after `PacketEvent.Sent` matches the current use-on-block action. Roll back normal client prediction when sending fails.

**Dropdown tooltips:** Enum choices implement `settings/DescribedOption` for per-option descriptions.
Keep descriptions to one short sentence. Use `DropdownDescriptions.configure` for string menus.
`DropdownTooltipMixin` gives open menus tooltip priority over covered settings.

**Kitbot kits:** `KitbotKitCatalog` supplies chat parsing, suggestions, and frontend dropdowns from
public `GET /kits` and the authenticated member catalog at `POST /kits/member`.
Cache JSON and ETags under `thm/kitbot-kits`, using a separate file per token and for public data;
refresh on demand after six hours, retry failures after five minutes, and clear rejected tokens.
Keep requests in `TrustedHttp` and the endpoint in `APIUtils`. Kit menus
update while open; existing saved kit strings remain readable. Restock keeps its fixed kit choices.

**GUI sounds:** `settings/GuiSoundSettings` lives in `THMSystem.guiSettings` (Meteor's GUI tab). `WWidgetSoundMixin` plays hover, click, checkbox, dropdown, slider and typing sounds; `WSectionSoundMixin` plays expand sounds; `ModuleMixin` plays toggle sounds while a Meteor `WidgetScreen` is open. Module buttons are detected by their `Module` field, so third-party themes work too. `GuiTabScreenMixin` ticks the settings so visibility updates live.

**Ping:** `PingTracker` sends vanilla ping requests on demand and keeps the median of raw round trips from pongs on the network thread. It falls back to the tab-list latency.

**Paket Limiter test:** `Test Limit` tops each tick up to the step rate with ping requests and passes a step only when every pong returns. Test pings use negative times (the step rate) and their pongs are cancelled so `PingTracker` and F3 ignore them.

**Main-menu diagnostics:** `[THM/Init]` logs addon registration stages; `[THM/Menu]` logs screen and shader hooks. Menu setup runs after outer `Screen.init`, resize, and widget rebuild, since other clients can cancel inner `TitleScreen.init`. Keep setup idempotent and render logging limited to first use or state changes.

**Multiplayer folders:** Keep saved servers in Vanilla's `servers.dat`. `ServerFolders` stores folder IDs, order and aliases in `THMSystem`. Filter the displayed entries and map reordered rows back to their saved indices. The title-screen shortcut uses the first saved 6b6t host, then `6b6t.org`.

Background shaders use a cached texture with separate resolution/FPS settings in THM Menu. Keep shader updates independent of GUI frame rate and invalidate the texture on shader or size changes.
Apply title-window blur in the panorama callback after the background draw; an earlier GUI pass can reach `prepare()` before the background exists.
Minecraft compiles pipelines from resource files and caches them until a reload. Check `RenderUtilsTHM.Pipelines.compile` before the first draw.
The title window's `window-style` defaults to THM, picks any registered GUI theme or follows the active one. `MenuLook` maps theme shapes in window pixels through `BepRender`; Catppuccin is read reflectively. Liquid Glass draws its pane in the panorama callback instead of the blur.

**Rendering:** Every render call goes through the THM helpers — never `event.renderer.*` or
`Renderer2D` directly, so the optimizations live in one place:
- `utils/RenderUtilsTHM` — blocks, boxes, lines, tracers, entity boxes, fade/pulse/shrink modes,
  2D backgrounds. `renderBlocks`/`renderBlockSet` drop the faces two adjacent blocks share, so use
  them for any multi-block render instead of a box-per-position loop. `renderBlockFaded` and
  `renderBackground2D` reuse a scratch `Color` — never allocate a `Color`/`SettingColor` per block
  per frame in a render handler. For sets of hundreds of blocks, keep a `CachedMesh`: it holds the
  mesh in GPU buffers and rebuilds only when its content key changes. `renderTicked` rebuilds once per
  client tick, for renders that check block states. Close it on deactivate.
  THM renders collect in one frame batch that `drawFrame` draws in a single pass after every render handler.
  `utils/render/WorldRenderer` emits lines as instances for `Pipelines.LINES` (`shaders/world`), which
  anti-aliases them on both backends; `line-width` in the THM tab sets the thickness. Block sets join their edges into long lines.
- `RenderUtilsTHM.Pipelines` — the only place that builds a `RenderPipeline`. `drawFullscreen` runs the
  fullscreen passes and `withoutDepth` derives the see-through entity variants.
- `utils/render/GhostRenderer` — entities with their real model and skin. `submit()` draws them in
  the vanilla entity pass (blocks occlude, glass and portals don't); `renderThroughWalls()` draws
  after the world through pipelines with depth testing disabled. Chams model depth also uses Blaze3D pipelines.

**Shaders:** `.fsh` files in `src/main/resources/assets/thm-addon/shaders/` are main-menu
background shaders, auto-discovered by `ShaderManager` (no registration needed). `shaders/post/` holds the blur, glass and trip passes. Format/porting
rules: `docs/main-menu-shader-spec.md`; use the `/shadertoy-port` command to port one from
Shadertoy.

## Repository workflows

- For THM release notes or a jar/tag/GitHub release, use `.agents/skills/thm-release/SKILL.md`
  (`$thm-release` in Codex). It uses `.claude/commands/thm-release.md` for the note format and
  reads diffs rather than relying on commit messages.
- For a Shadertoy port, follow `.claude/commands/shadertoy-port.md`. It ports a Shadertoy shader
  into a `.fsh` file for the main-menu shader pool; it requires the user to paste GLSL because
  Shadertoy blocks scripted fetches, and it only supports single-pass shaders without buffers or
  feedback textures.
- For version ports, use `.claude/commands/port.md` (`/port` in Claude Code) or
  `.agents/skills/port/SKILL.md` (`$port` in Codex). Keep `docs/PORT_26_3.md` current after each port run
  and record confirmed constraints in `docs/gotcha.md`. Preserve 26.2 behavior and verify rendering
  on both OpenGL and Vulkan.

## Docs worth reading before touching these areas

- `docs/highway-settings.md` — user-facing behavior of HighwayBuilder/HwyMonitor/Highway Profiles.
- `docs/main-menu-shader-spec.md` — shader port format and constraints.
- `docs/highwaybuilder-stats-screenshot-simulation.md`, `docs/hwymonitor-reconnect-simulation.md`,
  `docs/highwaybuilder-reconnect-module-cache-change-log.txt` — simulation/behavior notes for
  those specific features.
- `docs/FEATURES.md` — the authoritative module/HUD/command list; update it when adding or renaming
  a user-facing module, HUD widget, or command.
- `meteor-addon-list.json` — what meteoraddons.com shows for this addon (only `description`,
  `tags`, `supported_versions`, `icon`, `discord`, `homepage` are read; everything else is
  scraped from `fabric.mod.json`). Update it on major changes only: a new MC version branch, a
  whole feature area added or dropped, a moved icon, a new Discord invite. Constraints: tags come
  from a fixed whitelist (PvP, Utility, Theme, Render, Movement, Building, World, Misc, QoL,
  Exploit, Fun, Automation) and invalid ones are silently dropped, the icon must be an https
  `raw.githubusercontent.com` URL, and the description must stay under 333 characters. The
  scanner reads it from the default branch, so it only takes effect once pushed.
