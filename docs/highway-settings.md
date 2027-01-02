<!--
  This file is part of THM Addons — https://github.com/Leonn170709/THM-Addons
  Copyright (c) THM Addons contributors. Credit the devs, keep the link.
  By using this code you agree to the license terms and to keep your repo public.
-->

# Highway Settings Guide

This public guide explains the user-facing settings in `THM-HighwayBuilder` (`HighwayBuilderTHM`), `THM Highway Monitor` (`THMHwyMonitor`), and the Highway Profiles section of the THM Addon tab.

## Kitbot road taxes

HighwayBuilder identifies the road locally and sends a road ID such as `ring-62500`.
Kitbot validates the ID against its own approved roads. Start and end coordinates stay on the client.
Credit starts at 100%. Kitbot deducts 20 percentage points for digging, 10 for ring or diamond
roads, and 20 for unofficial roads. Main axes are always official.

## Highway Profiles

Highway Profiles let you keep separate complete HighwayBuilder configurations for `None`, `HighwayBuilding`, and `HighwayDigging`.

1. Open the **THM Addon** tab.
2. Select a value under **Highway Profiles**.
3. Press **Apply Profile**.

Applying a different profile saves the complete current HighwayBuilder configuration under the profile you are leaving before loading the selected profile. Changes made while using a profile are restored the next time you return to it. Profile snapshots persist with the THM Addon configuration.

For users upgrading from an earlier version, the existing HighwayBuilder configuration becomes the `None` profile baseline. Selecting or applying `None` does not force preset values over those settings.

With status logging enabled, HighwayBuilder reports `pave` for `HighwayBuilding` and `dig` for
`HighwayDigging` on startup, work-mode changes and the usual five-minute status interval. With `None`,
HighwayBuilder reports the mode from its configured placement materials. Custom materials
without a clear mode use the floor and height when building starts. Kitbot uses the mode
for the status board, map checkpoints, and recent same-direction proof-of-work classification.

Status and proof-of-work submissions include the addon version. Proof of work also checks the
Axis Viewer network: axes, Nether rings, diamonds, grid roads and extensions keep their normal
rates. Work outside that network receives 20% distance credit. Rendering toggles do not affect
this check, and pausing preserves eligibility from the build position. Older clients keep their
existing rates until the server enables a minimum addon version.

The first time `HighwayBuilding` or `HighwayDigging` is applied, it starts from the current settings and applies these public seed values:

| Profile | Initial public seed values |
| --- | --- |
| `None` | No forced changes; preserves the current HighwayBuilder configuration. |
| `HighwayBuilding` | Width `5`, height `3`, `Replace` floor, railings and mine-above-railings enabled, Obsidian placement, Highway Monitor management when Baritone is installed, plus the proven paving setup: THM speed `4.98`, `blocks-per-tick` `6.96`, `save-pickaxes` `0`, `place-range` `5.4`, `placements-per-tick` `1.0`, `break-speed-multiplier` `1.465`, egap food restock at `14`, ender-chest search on with `11` saved, stats webhook+API on, `KitBotThenEnderChest` source order and KitBot updates on. |
| `HighwayDigging` | Width `5`, height `4`, `Replace` floor, railings and mine-above-railings enabled, Netherrack/Basalt/Blackstone/Soul Soil placement, and Highway Monitor management enabled when Baritone is installed. |

After that first seed, each profile loads its own saved values rather than reapplying defaults. The `toggle-modules` setting defaults to `true`; when enabled, **Apply Profile** also activates HighwayBuilder if it is currently off.

The tabbed HighwayBuilder screen can also save the current settings as a named custom preset. Each preset is stored as `<Name>.json` under `meteor-client/thm/highway-builder-presets`, loaded when HighwayBuilder is registered during Minecraft startup, and applied from the **Custom preset** selector with its **Apply** button. Imported files are size- and depth-limited and may contain only known HighwayBuilder groups and settings.

Restock and KitBot enclosures use Netherrack first, then any suitable full block, including protected Obsidian. Shulkers and falling blocks are excluded. With `offhand-build`, the builder uses the offhand and restores any item it swapped out. **Inventory → Enclosure Placement** defaults to **Pace**, which can use the shared budget of nine packets per 320 ms. **Normal** uses a normal block interaction for one eligible block per tick. Both modes confirm each block separately and use the selected mode for retries.

TPS safety enclosures also use Netherrack. After TPS recovers, the builder removes its enclosure blocks on all four sides before moving forward. Existing nearby blocks are left alone.

With `Manage-hotbar` enabled, HighwayBuilder defaults to food in slot 5, trash blocks in slot 6, ender chests in slot 7, a usable pickaxe in slot 8, and placement blocks in slot 9. Enable **Hotbar Manager** to use its per-slot item assignments while building. Use **Clear** to free a slot for supplies outside that layout. Hotbar Manager also works on its own, and pauses sorting during HighwayBuilder restocks. Offhand building-block refills use spare inventory stacks first and leave at least one item in reserved hotbar slots.

`keep-trash-block-stacks` counts hotbar and main-inventory stacks together. A limit of `1` keeps one trash block stack across both. Netherrack, basalt, blackstone and soul soil count as trash even when they are in `blocks-to-place`. Protected items remain excluded from trash cleanup, except loose obsidian, crying obsidian and netherite blocks while digging: those are trash unless they are in `blocks-to-place`. Shulkers with them stay.

Carried shulkers are checked before external restock sources. Exhausting loose ender chests does not hide ender chests still inside shulkers; `search-shulkers` and `mine-ender-chests` must be enabled to use them for obsidian.

THM Novices do not see the KitBot Integration group. HighwayBuilder turns its toggles off and resets the source order to `EnderChestThenKitBot`, including after loading a preset or profile. An unknown rank, for example before the member list loads, leaves the settings unchanged.

KitBot orders for ender chests or obsidian always check your inventory first. `EnderChestThenKitBot` also checks the ender chest bank before ordering. `KitBotThenEnderChest` skips the bank for these orders, including after a failed order. If stock remains or the bank still needs checking, the builder reopens local source selection through bounded restock recovery instead of immediately disconnecting. Existing recovery limits still stop persistent failures.

After KitBot confirms delivery, HighwayBuilder waits up to two minutes to collect every ordered shulker. Matching shulkers in the inventory, offhand, and cursor count toward the order. Once all are collected, it continues after the optional two-second `kitbot-collect-delay`. An incomplete delivery reports the collected and expected counts when the timeout expires.

Restock cleanup keeps the held tool when another tool has the same mining score. Offhand and packet-build loadouts let the restock state control the main hand while containers are being removed.

Offhand restocks keep their supplies through recovery instead of refilling with obsidian. Chest,
totem and tool swaps work with a full inventory, including `minimum-empty-slots` set to `0`. EChest mining tops up the offhand at sixteen chests or fewer and prefers direct stack swaps while keeping the configured reserve in inventory. It clears leftover cursor stacks and prepares replacement supplies before breaking the current chest. Matching reserve stacks are merged when only the reserve remains. The builder uses normal placement on the first tick the chest slot is available, independent of Paving's Packet Mode.

With `predict-rebreak` enabled, Instant Rebreak on Place predicts the chest breaking locally after sending the rebreak. Once primed, the builder can place the next chest on the next client tick. It waits for the server again after one second without a server air update at the chest position.

Single EChest restocks use the same standing height as the enclosure and clear solid blocks above the lid before opening.

## Quick Cheat Sheet

### Pause And Continue

Press **Pause builder** in the HighwayBuilder control screen to save the current statistics,
position and working direction. The builder turns off and releases movement controls so you can
move freely. **Continue builder** uses Baritone to return to the saved position, restores the
working direction and pitch, then resumes the same statistics session. The module keybind also
continues a paused builder. **Cancel return** stops Baritone and keeps the builder paused.
**Stop builder** finishes the paused statistics session without returning; distance ends at
the pause position. Speed and Timer are temporarily disabled during the return and restored afterwards.

Continue requires the same server/world and dimension. Failed paths, timeouts and disconnects
leave the builder paused for another attempt. Statistics use the existing disk checkpoint;
the return position lasts until the client closes. The classic settings screen also has a
**Pause / Continue builder** button.

Movement jumps and world/dimension changes no longer invalidate statistics. Saved invalidation
flags are ignored, and older sessions without continuity metadata can submit again. Coordinates
must still be finite. Adventure-mode backup/lobby visits preserve the last main-server position;
distance uses that checkpoint until Survival resumes.

Reconnect restores Timer's saved multiplier before checking the Speed/Timer baseline. TPS changes
in a transfer lobby do not cause a baseline mismatch. Active Timer overrides keep their saved value.

Container restocking accepts replaceable blocks at the shulker/EChest position. If a solid block
obstructs it, recovery keeps mining that block before tearing down the enclosure and retrying
the restock. Unbreakable blocks or a 30-second clearing timeout stop with the block and position.

### Reconnect Lobby Portals

During an armed Highway Monitor or Elytra Route reconnect, Adventure mode in the Overworld
identifies the main lobby. Adventure mode in the End identifies the backup/transfer server,
except while a trusted cracked-login prompt identifies the authentication flow.
Detection uses the live local gamemode, since tab-list entries can stay in Survival during a
transfer. Highway recovery and portal walking stay idle in the End backup lobby until transfer
back to the main server. Survival mode in the End remains a normal main-server session.

On lobby entry, reconnect chooses the nearest portal from the loaded chunks using the entry
position, then uses Baritone to walk into its bottom row. It waits for chunks if no portal is
loaded and retries interrupted paths. A path-complete message does not finish the lobby stage;
only a server-state change advances reconnect. Manual joins do not start portal walking.

### Basic Highway Shape

On a fresh start, `auto-align` walks to the nearest mapped Axis Viewer line at your current height
and follows the direction closest to your facing. During grounded forward building it checks
lateral drift once per second and realigns when more than 0.4 blocks off the working line.
Periodic realignment preserves the working direction and statistics and waits through restocks
and airborne movement. It needs a clear walk of at most 32 blocks. Saved `align-first` preferences
migrate in module configs, Highway Profiles and custom presets.

| Setting | Default / Range | What to change it for |
| --- | --- | --- |
| `auto-align` | `true` | Aligns to mapped highways before and during building. |
| `width` | `5`, range `1-7` | Highway floor width. |
| `height` | `3`, range `2-5` | Vertical clearance to mine. |
| `floor` | `Replace`; options `Replace`, `PlaceMissing` | Use `Replace` for normal rebuilding; use `PlaceMissing` when you only want missing floor blocks filled. |
| `railings` | `true` | Builds side rails. |
| `corner-support-block` | `false`; shown when `railings` is on | Adds blocks under railings to avoid air placement. |
| `mine-above-railings` | `true` | Clears blocks above the rail lines. |

### Movement, Speed, And Safety

| Setting | Default / Range | What to change it for |
| --- | --- | --- |
| `center-mode` | `Teleport`; options `Teleport`, `Walk` | Chooses how the module recenters before continuing. |
| `use-thm-speed` | `false` | Lets HighwayBuilder own horizontal movement speed while active. |
| `highway-speed` | `5.0`, range `1.0-8.0`; shown when `use-thm-speed` is on | Forward/backward speed used by THM speed control. Above `6.0` the builder sprints; without enough food it falls back to `6.0`. It also turns on Auto Eat. |
| `pause-on-lag` | `false` | Throttles actions from TPS and pauses below 10 TPS. |
| `catch-up-pacing` | `false` | Spreads out client catch-up ticks after freezes. |
| `tps-safety-enclosure` | `true` | Builds a small safety enclosure during confirmed low/unknown TPS pauses. |
| `destroy-crystal-traps` | `true` | Uses a bow to safely defuse crystal traps from range. |
| `manage-thm-highway-monitor` | `true`; shown only when Baritone is installed | Lets HighwayBuilder toggle/manage THM Highway Monitor. |
| `fall-save-setback` | `true`; shown when `manage-thm-highway-monitor` is on | Sends one upward move while falling below the highway so the server sets you back to your last ground position. If no setback arrives, HwyMonitor walks back after landing. |
| `fall-save-air-place` | `false`; shown when `manage-thm-highway-monitor` is on | Places safety blocks while descending at least 0.25 below the managed paving or digging level with support missing. |
| `fall-save-distance` | `3`, range `3-5`; shown when fall-save is on | How far below the hitbox fall-save can place. |
| `autosetup-modules` | `true` | Configures and enables Meteor Speed Mine, Reach, Velocity, and KillAura, enables Criticals, and sets HighwayBuilder place range. |
| `toggle-perspective` | `true` | Switches to third person while active, then restores the old camera. |
| `toggle-hud` | `true` | Toggles the highway HUD integration. |

### Digging

| Setting | Default / Range | What to change it for |
| --- | --- | --- |
| `double-mine` | `true` | Uses normal mine and packet mine together when applicable. |
| `co-op-mining` | `false` | Splits blocks with players within 10 blocks. Blocks another player is breaking are skipped, and builders start at opposite ends. Mines normally when nobody is near. Works best when both players enable it. |
| `fast-break` | `true`; shown when `double-mine` is on | Finishes double-mined blocks faster. |
| `blocks-per-tick` | `7`, range `1-30`, slider max `20` | Maximum instant-break mining throughput, including fractional values. |
| `adaptive-mining` | `false` | Drops blocks-per-tick by 3 when a broken block comes back (the server refused the break; min `1`), raises it 1 per 10 stable seconds up to `29`, staying one step below the last rate that failed (retried after 5 calm minutes). Starts from `blocks-per-tick`. The rate slider shows the current value live, and moving it by hand restarts adaptive from there. |
| `break-delay` | `0`, minimum `0` | Delay between normal break actions. |
| `dont-break-tools` | `false` | Stops using tools before they break. |
| `save-pickaxes` | `1`, range `0-36`; shown when `dont-break-tools` is off | Pickaxe reserve that triggers restock or shutdown. |
| `ignore-signs` | `false` | Preserves signs instead of mining them. |
| `break-advertisement-signs` | `true`; shown when `ignore-signs` is off | Only breaks signs that look like ads/invites. |
| `packet-dig` | `false` | Mines instant-break blocks in the highway queue and waits for server confirmation. Replaces Packet Borer and preserves its saved toggle. |

### Paving

| Setting | Default / Range | What to change it for |
| --- | --- | --- |
| `blocks-to-place` | `Obsidian`; full-cube blocks only | Blocks the builder may place. |
| `placements-per-tick` | `1.5`, range `0.1-100`, slider `0.1-10`, one decimal place | Maximum averaged place throughput; `1.5` bursts 1-2-1-2 blocks per tick for 30 blocks/s, `0.1` performs about one placement every 10 ticks. |
| `adaptive-placements` | `false` | Drops the place rate by 0.5 on a rubberband or a server-reverted placement (min `0.5`), raises it 0.1 per 10 stable seconds up to `3`, staying one step below the last rate that failed (retried after 5 calm minutes). Starts from `placements-per-tick`; ignored with unlimited `packet`. The rate slider shows the current value live, and moving it by hand restarts adaptive from there. |
| `place-range` | `4.5`, slider max `5.5` | Maximum block placement reach. |
| `place-delay` | `0`, minimum `0` | Delay between place actions. |
| `packet` | `false` | Places with raw packets only: the client never sets a block itself, so what you see is always the server's state (no ghost blocks). |
| `air-place-mode` | `Smart`; options `Never`, `Smart`, `Always`; shown when `packet` is on | Smart uses the nearest usable face and falls back to air placement. |
| `legacy-air-place` | `false`; shown when Packet permits air placement | Uses the 1.21.11 target-center click with face `UP` for unsupported blocks. |
| `packet-mode` | `Burst`; Packet on | Burst (recommended) uses the shared nine-per-320-ms budget and sends the next nine as soon as the window reopens, about 15% faster than Pace on 6b6t. Pace sends at most nine per tick within the same budget. Refill returns slots continuously, but 6b6t drops about half of its sends. Strict stays within strict NoCheatPlus FastPlace limits (six per 10 ticks, ten per 2 seconds) for servers that enforce them. Direct sends without the shared cap. |
| `packet-build-lookahead` | `true`; shown with unlimited `packet` | Also places upcoming rows in the same tick. Pauses while the active row has reachable air-placement targets. |
| `packet-build-predict-items` | `true`; Packet on | Counts each sent block off the stack right away, so a nearly empty stack is not sent a full burst the server rejects. |
| `silent-forward-place-swap` | `false`; hidden in legacy mode or with `offhand-build` | Restores your selected slot after scheduler placement. |
| `silent-forward-tool-swap` | `false`; hidden in legacy mode or with `offhand-build` | Restores your selected slot after scheduler mining. |

### Experimental

| Setting | Default / Range | What to change it for |
| --- | --- | --- |
| `enable-experimental` | `false` | Master switch: nothing else in this group does anything while it is off. |
| `packet-build-normal-rate` | `false`; shown in Direct | Uses normal placement rate and delay while placing with packets and waiting for server updates. |
| `packet-build-resend` | `20`, range `2-200`; shown when `packet-build-normal-rate` is on | Ticks before asking the server about an unanswered block. |
| `packet-build-sequenced` | `false`; Packet | Uses Minecraft interaction sequence numbers. |
| `packet-build-timed-air-retry` | `false`; Packet | Retries Air Place after a cooldown without probing or waiting for a server update. An unconfirmed success can produce an extra block. Choke Build uses the normal confirmation path. |
| `packet-build-air-retry-ticks` | `5`, range `1-20`; Timed Air Retry | Cooldown before retrying a target that still looks empty. |
| `packet-build-direct-air` | `false`; Packet | Clicks the target center with face `UP` even when supported. Respects `air-place-mode: Never`. |
| `choke-build` | `false`; shown when `enable-experimental` is on | Holds outgoing packets and releases them in order. A paced placement releases the queue early. |
| `choke-hold-ticks` | `5`, range `1-200` | Ticks to hold C2S packets. |
| `choke-release-ticks` | `5`, range `1-200` | Ticks to send normally after releasing queued packets. |
| `choke-max-hold-ticks` | `20`, range `1-200` | Forces a release when the hold reaches this many ticks. |
| `predictive-echest-rebreak` | `false`; shown for offhand OnPlace rebreak | Sends three STOP packets per tick to try to break each EChest sooner. |
| `ghost-block-check` | `false`; shown when `check-behind` is on | Has the server confirm the row behind before moving on. |
| `stall-ghost-probe` | `false`; shown when `enable-experimental` is on | Asks the server for the blocks ahead when you stop moving forward. |

### Inventory And Restock

| Setting | Default / Range | What to change it for |
| --- | --- | --- |
| `protected-items` | Ender chest, obsidian, netherite tools, elytra, totem, egaps, XP bottles | Items trash cleanup must never throw out. Pickaxes and chestplates are always kept. |
| `food-restock` | `false` | Restocks one configured food stack when food reaches the saved amount. |
| `food-management` | `None`; options `None`, `Auto Eat`, `Auto Gap` | Keeps the selected Meteor food module enabled while building. |
| `food-types` | Empty list; shown when food restock or food management is active | Food items counted for restock/food management. Multiple allowed — selection order is priority, top item preferred (its max stack size is used for restock math). Its own picker has Up/Down buttons to reorder. |
| `save-food` | `16`, range `1-32`; shown when `food-restock` is on | Food count threshold that queues restock. |
| `minimum-empty-slots` | `1`, minimum `0`, slider `0-9` | Empty inventory slots to preserve after mining obsidian. |

### Ender Chests

| Setting | Default / Range | What to change it for |
| --- | --- | --- |
| `mine-ender-chests` | `true` | Mines ender chests to convert them into obsidian. |
| `save-ender-chests` | `4`, range `4-64` | Loose ender chest reserve to keep in inventory. |
| `break-mode` | `Instant rebreak on place`; shown when `mine-ender-chests` and `offhand-build` are on | How a placed chest is broken again: `Speedmine rebreak`, `Instant rebreak`, `Instant rebreak on place` or `Normal breaking`. |
| `break-mode-no-offhand` | `Speedmine rebreak`; shown when `mine-ender-chests` is on and `offhand-build` is off | Same choice without the on-place mode, which needs the chest in the offhand. |
| `predict-rebreak` | `true`; shown for `Instant rebreak on place` | Predicts ender chest breaks locally. |
| `rebreak-delay` | `0`, slider max `20`; shown for `Instant rebreak` | Ticks between rebreak packets. |
| `silent-rebreak-swap` | `true`; shown with `offhand-build` off and a rebreak mode selected | Restores your selected slot after a rebreak or chest placement. |
| `use-break-speed-multiplier` | `true`; shown when `mine-ender-chests` is on | Temporarily boosts Timer while mining ender chests. |
| `break-speed-multiplier` | `1.5`, range `1-3`; shown when the boost is on | How much Timer is boosted. |

### Highway Updates

On main highways, rings and diamonds shown in Axis Viewer, HighwayBuilder always updates the highway (or its border-started home toward spawn) or saves loop progress, while building and when it stops. Elsewhere it requests no updates. This applies to every rank. `automatic-kitbot-updates` switches off the periodic updates and `kitbot-update-on-finish` the one at stop. Stay online after stopping until KitBot1 confirms; an automatic stop disconnects after that, even when the update waits in KitBot1's queue. A failed periodic teleport is tried again after five minutes.

| Setting | Default / Options | What to change it for |
| --- | --- | --- |
| `automatic-kitbot-updates` | `true` | Turn off to stop the periodic updates. |
| `kitbot-update-on-finish` | `true` | Turn off to stop the update sent when the builder stops. |
| `update-interval-minutes` | `30`, range `30-60` | Minutes between automatic updates (minimum 30 so KitBot1 is not flooded). Changing it restarts the countdown unless an update is pending. The countdown uses real time and survives relogs; it only starts fresh after the builder was inactive for more than 10 minutes. |

**Find free highway** in the builder screen (or the `highway-coordinator` module) uses your THM profile: the paving profile finds a highway to pave, the digging profile one to dig. It stops a running builder and lets its update finish. On a main Nether highway it stays there; elsewhere it asks KitBot1 for the least advanced one nobody works on and teleports. Then it travels to the real end with Highway Traveler and starts building there. Highway Traveler flies with the [VolytraFly](https://github.com/Volizray/VolytraFly-Addon) addon by default and turns on its Endless Elytra, which needs a chestplate in the inventory. It puts on an elytra from the inventory by itself and your chestplate back on after landing; without the addon it bounces. Press the button again to cancel.

Main-road updates share KitBot Frontend's request window with kit orders and require a main axis or diagonal. Building toward spawn updates the border-started home, such as `backE`.
The add-on detects approved Nether rings and diamonds from your building position and direction.
Send-Status reports the measured part of the leg.
Use `$update` to let KitBot read your latest authenticated mode and route. For a main highway, KitBot checks your position after teleporting to choose the axis.
Ring names such as `$update dug1.25m` and `$update 500k` also check the reported radius and mode.
Loop checkpoints require no teleport or home.
Updates wait during queued or active restocks and collection. A restock order waits for an
outstanding update's request window to close. Periodic update failures report a warning and leave
the restock order alone. Stopping during restock skips the finish update.

### Highway Monitor Recovery

**ChunkRefresh** pauses HighwayBuilder, Timer, and Speed, then walks one chunk backward. It reports a view distance of 2 while checking for a server unload of the stalled chunk. If that chunk remains tracked, it extends the retreat beyond the server's reported radius plus its tracking margin, with a minimum of four chunks. Travel timeouts scale with distance. Once the server confirms an unload, it stops retreating, restores the latest reported options, and returns to the first backstep. It resumes only after receiving fresh chunk data and finding that chunk loaded. Baritone cannot break or place during this recovery; its settings are restored afterward. Failures stop Baritone, restore the distance, and leave HighwayBuilder paused without an automatic disconnect. This mode also works with auto-reconnect off.

Vanilla 26.2 clamps the client request to a server-side minimum of 2 and retains a tracking margin. An unchanged options packet or a local chunk deletion cannot force a resend. A server that ignores the lower distance requires a longer retreat beyond its reported radius. The recovery still requires server unload and replacement packets. Diagonal backsteps move one chunk along each travel axis. F3+A+S alone refreshes outer chunks and cannot guarantee nearby chunks are reloaded.

| Setting | Default / Range | What to change it for |
| --- | --- | --- |
| `auto-recover` | `true` | Enables automatic monitor corrections while HighwayBuilder is active. |
| `true-center-mode` | `true` | Uses 0.5-centered highway math. |
| `check-interval` | `2`, range `1-20` | How often alignment is checked. |
| `max-correction-distance` | `10.0`, range `0.5-32.0` | Largest automatic horizontal correction allowed. |
| `repair-misalignments` | `false` | Steps back 2 blocks first so the builder can repair possible bad paving/digging. |
| `recover-forward-stalls` | `true`; shown when `auto-recover` is on | Escapes Forward/Center stalls with a forced backstep. |
| `recover-rubberband-ghostblocks` | `true`; shown when `auto-recover` is on | Enables recovery for long rubberband or ghostblock stalls. |
| `rubberband-recovery-mode` | `Reconnect`; options `Reconnect`, `ChunkRefresh` | Reconnect reloads the world; ChunkRefresh retreats and reloads affected chunks without leaving the server. |



## Full Manual

### THM-HighwayBuilder: General

| Setting | Default / Range / Options | Visible when | Behavior |
| --- | --- | --- | --- |
| `auto-align` | `true` | Always | Aligns before building and checks lateral drift each second. |
| `width` | `5`, range `1-7` | Always | Sets the highway floor width. |
| `height` | `3`, range `2-5` | Always | Sets the vertical tunnel clearance. |
| `floor` | `Replace`; options `Replace`, `PlaceMissing` | Always | `Replace` rebuilds floor blocks; `PlaceMissing` only fills gaps. |
| `railings` | `true` | Always | Builds railings alongside the highway. |
| `corner-support-block` | `false` | `railings` is on | Places support blocks under railings to avoid air placement requirements. |
| `mine-above-railings` | `true` | Always | Mines blocks above railings so the side lanes stay clear. |
| `rotation` | `None`; options `None`, `Mine`, `Place`, `Both` | Always | Rotates for mining, placing, both, or neither. |
| `center-mode` | `Teleport`; options `Teleport`, `Walk` | Always | Chooses how HighwayBuilder recenters when it needs to line up before continuing. |
| `use-thm-speed` | `false` | Always | Gives HighwayBuilder ownership of horizontal speed while it is running. |
| `highway-speed` | `5.0`, range `1.0-8.0` | `use-thm-speed` is on | Sets THM-controlled forward and backward speed. Above `6.0` the builder sprints, which uses more food. It also turns on Auto Eat and lets it eat enchanted apples. |
| `legacy-mode` | `false` | Always | Uses the older forward path instead of the rolling row scheduler. |
| `disconnect-on-toggle` | `true` | Always | Disconnects automatically when the module turns itself off, such as when blocks run out. |
| `pause-on-lag` | `false` | Always | Throttles mining/placing from TPS and pauses below 10 TPS. |
| `catch-up-pacing` | `false` | Always | Caps catch-up bursts at three client ticks per 60 ms and defers extra ticks. |
| `destroy-crystal-traps` | `true` | Always | Uses a bow to defuse crystal traps safely from distance. |
| `manage-thm-highway-monitor` | `true` when Baritone is installed | Baritone is installed | Lets HighwayBuilder enable and manage THM Highway Monitor while active. |
| `fall-save-setback` | `true` | `manage-thm-highway-monitor` is on | Sends one upward move per fall once the player is descending below the managed operating level without support. Waits one round trip plus 10 ticks for the setback; air placement only runs after that wait fails. Landing below the highway leaves recovery to HwyMonitor misalignment handling. |
| `fall-save-air-place` | `false` | `manage-thm-highway-monitor` is on | Places one safety block per tick while the player remains below the managed operating level, is still descending by position and velocity, and has no direct support. Turning monitor management off also turns fall-save off. |
| `fall-save-distance` | `3`, range `3-5` | Monitor management and `fall-save-air-place` are on | Vertical distance below the hitbox used by fall-save placement. |
| `autosetup-modules` | `true` | Always | Configures and enables Meteor Speed Mine, Reach, Velocity, and KillAura, enables Criticals, and sets HighwayBuilder place range. |
| `packet-budget` | `true` | Always | Caps mining and placing independently of Experimental. Disabling it removes this internal cap. Fast Packet uses the capacity left after mining in the same tick, including double mining. Active Paket Limiter Always Block rules exclude canceled packet types. |
| `packets-per-tick` | `33`, range `4-200` | `packet-budget` is on | The tick's packet allowance, including movement and optional silent swaps. |
| `check-behind` | `true` | Always | Repairs reachable gaps or obstructions behind the player. Legacy Mode rechecks floor and railings up to four rows back with normal placement and one row with Packet. |
| `ghost-block-check` | `false` | `enable-experimental` and `check-behind` are on | Before moving into the next row, has the server confirm the floor/railings of the row behind (one use-on-block packet per two blocks, needs an empty hand, pickaxe or totem). A ghost block turns into a hole client-side and is re-placed first. Forward scheduler only. |
| `stall-ghost-probe` | `false` | `enable-experimental` is on | After half a second of pushing forward on the ground without moving, probes the blocks the player walks into (one use-on-block packet per two blocks, needs an empty hand, pickaxe or totem) and repeats every half second while stuck. The server answers with the real states, which clears ghost blocks ahead. |
| `advertise` | `false` | Always | Sends THM advertisement messages in chat. |
| `advertise-interval` | `5`, range `1-60` minutes | `advertise` is on | Delay between advertisement messages. |
| `toggle-perspective` | `true` | Always | Switches to third person while active and restores the previous perspective afterward. |
| `toggle-hud` | `true` | Always | Toggles the highway HUD support for the module. |

### THM-HighwayBuilder: Digging

| Setting | Default / Range / Options | Visible when | Behavior |
| --- | --- | --- | --- |
| `instamine-bypass` | `false` | Always | Breaks basalt and blackstone one block per tick instead of many. Leave it off for full speed. |
| `double-mine` | `true` | Always | Mines with normal mine and packet mine together when applicable. |
| `co-op-mining` | `false` | Always | Skips blocks nearby players are breaking and starts from the opposite end. |
| `fast-break` | `true` | `double-mine` is on | Speeds up finishing blocks while double mining. |
| `dont-break-tools` | `false` | Always | Stops using tools before they break. |
| `durability-percentage` | `2`, range `1-100` | `dont-break-tools` is on | Tool durability percentage where the module stops using that tool. |
| `save-pickaxes` | `1`, range `0-36` | `dont-break-tools` is off | Pickaxe reserve that triggers restock or module shutdown when reached. |
| `restock-pickaxes-amount` | `1`, range `1-36`, slider `1-9` | `dont-break-tools` is off | How many pickaxes to pull during each pickaxe restock task. |
| `break-delay` | `0`, minimum `0` | Always | Delay in ticks between break actions. |
| `blocks-per-tick` | `7`, range `1-30`, slider max `20` | Always | Maximum instant-break mining actions per tick; fractional values are averaged over time. |
| `adaptive-mining` | `false` | Always | Auto-tunes blocks-per-tick between `1` and `29` from broken blocks the server puts back. |
| `ignore-signs` | `false` | Always | Preserves signs by not mining them. |
| `break-advertisement-signs` | `true` | `ignore-signs` is off | Only breaks signs that look like advertisements or invites. |
| `packet-dig` | `false` | Always | Sends one start packet per instant-break attempt. The server confirms removal before the builder counts it. Slower blocks and rotated mining use the regular mining path. |
| `mine-lookahead` | `true` | Always | Spends unused mine actions on reachable blocks in upcoming rows, also with `double-mine` on. |

With `legacy-mode` off, the builder fills lava and water next to a row before it opens the row, preferring trash blocks. Blocks that hold fluid back wait until it is filled, for at most five seconds per row.

### THM-HighwayBuilder: Paving

| Setting | Default / Range / Options | Visible when | Behavior |
| --- | --- | --- | --- |
| `blocks-to-place` | `Obsidian`; full-cube blocks only | Always | Blocks HighwayBuilder is allowed to place. |
| `place-range` | `4.5`, slider max `5.5` | Always | Maximum distance for block placement. |
| `place-delay` | `0`, minimum `0` | Always | Delay in ticks between place actions. |
| `tps-safety-enclosure` | `true` | Always | Builds a small enclosure during confirmed low or unknown TPS pauses after TPS settling. |
| `packet` | `false` | Always | Ordinary highway placements use raw place packets and appear after the server's block update. Burst, Paced modes and fast Direct automatically enable Packet Limiter on activation. Restock and KitBot enclosures use server confirmations. |
| `air-place-mode` | `Smart`; options `Never`, `Smart`, `Always` | `packet` is on | `Never` skips no-face placements, `Smart` uses the nearest usable face or falls back to air placement, and `Always` allows air placement. |
| `legacy-air-place` | `false` | `packet` is on and air placement is allowed | Uses the 1.21.11 target-center click with face `UP` when no neighbor is available. Confirmation and duplicate protection stay active. |
| `packet-mode` | `Burst` | Packet is on | Burst (recommended) uses the shared nine-per-320-ms budget and sends the next nine as soon as the window reopens, about 15% faster than Pace on 6b6t. Pace sends at most nine per tick within the same budget. Refill returns slots continuously, but 6b6t drops about half of its sends. Strict stays within strict NoCheatPlus FastPlace limits (six per 10 ticks, ten per 2 seconds) for servers that enforce them. Direct sends without the shared cap. |
| `packet-build-lookahead` | `true` | Unlimited `packet` is on | Places upcoming rows after the active row. Pauses while the active row has reachable air-placement targets. |
| `packet-build-predict-items` | `true` | Packet is on | Counts each sent block off the stack right away, so a nearly empty stack is not sent a full burst the server rejects. |
| `packet-build-normal-rate` | `false` | Experimental is on and Packet Mode is Direct | Uses normal placement rate and delay and waits for a server answer before retrying a target. |
| `packet-build-resend` | `20`, range `2-200` | `packet-build-normal-rate` is on | Ticks before probing an unanswered placement. |
| `choke-build` | `false` | `enable-experimental` is on | Holds outgoing packets and releases them in order. A paced placement releases the queue early. |
| `choke-hold-ticks` | `5`, range `1-200` | `choke-build` is on | Desired hold duration. |
| `choke-release-ticks` | `5`, range `1-200` | `choke-build` is on | Duration of normal sending after a release. |
| `choke-max-hold-ticks` | `20`, range `1-200` | `choke-build` is on | Maximum hold duration; releases early when below `choke-hold-ticks`. |
| `silent-forward-place-swap` | `false` | `legacy-mode` and `offhand-build` are off | Silently swaps to placement blocks for scheduler work, then restores your selected slot. |
| `silent-forward-tool-swap` | `false` | `legacy-mode` and `offhand-build` are off | Silently swaps to scheduler mining tools, then restores your selected slot. |
| `placements-per-tick` | `1.5`, range `0.1-100`, slider `0.1-10`, one decimal place | Always | Maximum averaged placement rate; `1.5` bursts 1-2-1-2 blocks per tick for 30 blocks/s, `0.1` performs about one placement every 10 ticks. |
| `adaptive-placements` | `false` | Always | Auto-tunes the place rate between `0.5` and `3` from rubberbands and reverted placements, including `packet-build-normal-rate`. |

### THM-HighwayBuilder: Inventory

| Setting | Default / Range / Options | Visible when | Behavior |
| --- | --- | --- | --- |
| `protected-items` | Ender chest, obsidian, netherite pickaxe/sword/shovel/axe, elytra, totem, enchanted golden apple, XP bottle | Always | Items trash cleanup must never throw out. Pickaxes and chestplates are always kept; everything else can be treated as trash. |
| `food-restock` | `false` | Always | Restocks one configured food stack when valid food count drops to the saved amount. |
| `food-management` | `None`; options `None`, `Auto Eat`, `Auto Gap` | Always | Keeps the selected Meteor food module enabled while HighwayBuilder is running. |
| `multitask` | `false` | Always | Keeps building while Auto Eat or Auto Gap eats from the offhand. While digging with `offhand-build`, the builder puts a golden apple there when Auto Eat is due and swaps the blocks back afterwards. Main-hand eating still pauses, since a hotbar swap ends it on the server. |
| `food-types` | Empty list, any number of items | `food-restock` is on or `food-management` is not `None` | Food items counted for restock and food module setup. Multiple can be selected; list order is priority (top = highest), used for the restock max-stack-size math. Picker screen has Up/Down/remove buttons per row instead of a plain checklist. |
| `save-food` | `16`, range `1-32` | `food-restock` is on | Restock threshold for the configured food count. |
| `keep-trash-block-stacks` | `1`, range `1-10` | Always | Total trash block stacks to keep across the hotbar and main inventory. |
| `fast-restock` | `true` | Always | Throws one trash stack behind the player twice a second while driving, so a restock only stops for trash that is left. Also skips most fixed waits: the blockade comes down after 4 ticks instead of 20, building resumes 4 ticks later instead of 12, and containers and ender chests are used right after placing. |
| `inventory-delay` | `3`, minimum `0` | Always | Delay in ticks between inventory interactions. |
| `shulker-pickup-wait` | `40`, range `0-200` | Always | Ticks to wait (plus your ping) before Baritone fetches a mined restock shulker. The builder holds until it is back in the inventory, then returns to where it stood. |
| `eject-useless-shulkers` | `true` | Always | Drops shulkers that do not contain protected items, place blocks, pickaxes, or food. |
| `search-ender-chest` | `false` | Always | Searches your ender chest for usable items. |
| `search-shulkers` | `true` | Always | Searches shulker contents for usable items. |
| `Manage-hotbar` | `true` | Always | Uses the default supply slots or the active Hotbar Manager layout. |
| `Anti-drop` | `false` | Always | Blocks protected item drops while HighwayBuilder is active. |
| `anti-drop-all-items` | `false` | Anti-drop | Blocks all item drops. |
| `anti-drop-items` | Obsidian, ender chests, diamond and netherite pickaxes | Anti-drop with all-items off | Sets which items to protect. |
| `anti-drop-check-shulkers` | `false` | Anti-drop with all-items off | Protects shulkers containing any listed item. |
| `save-hunger` | `true` | Always | Sprints without using food. Breaking blocks still does. |
| `offhand-build` | `true` | Always | Mines with the pickaxe in hand and places your block from the offhand. AutoTotem is paused and Meteor Offhand cannot swap the slot while building; the builder puts a totem there at low health or with an enemy near. While ender chests are being mined the offhand holds the chests instead, so a chest can be placed and mined in the same tick without swapping; the offhand returns to your placement block afterwards. |
| `minimum-empty-slots` | `1`, minimum `0`, slider `0-9` | Always | Empty inventory slots to preserve after obsidian mining. |

### THM-HighwayBuilder: Ender Chests

| Setting | Default / Range / Options | Visible when | Behavior |
| --- | --- | --- | --- |
| `mine-ender-chests` | `true` | Always | Mines ender chests to create obsidian. |
| `save-ender-chests` | `4`, range `4-64` | Always | Loose ender chests to reserve; falling one below this queues restock, and failure to replenish can hard-fail the module. |
| `break-mode` | `Instant rebreak on place`; options below | `mine-ender-chests` and `offhand-build` are on | Picks one breaking method for the mining cycle. **Speedmine rebreak**: breaks with THM Speedmine, turning its `auto-rebreak` on for the cycle and putting your own setting back afterwards. **Instant rebreak**: after placing a chest, sends a sequenced `STOP_DESTROY_BLOCK` plus a swing (the same shape Meteor's InstantRebreak uses); the server breaks it at once when its stored mining progress for that spot is far enough along, otherwise it records the attempt and finishes the block itself a few ticks later. **Instant rebreak on place**: sends the same packet immediately after a successful normal placement, then retries it while the chest remains visible instead of falling back to a normal break on the next tick. With `offhand-build`, the pickaxe stays in the main hand. **Normal breaking**: plain mining, no packet tricks. |
| `break-mode-no-offhand` | `Speedmine rebreak` | `mine-ender-chests` is on, `offhand-build` is off | Same modes as `break-mode` minus **Instant rebreak on place**, which needs the chest in the offhand. It's a separate setting because a select can't hide a single option. |
| `predict-rebreak` | `true` | Mode is `Instant rebreak on place` | Predicts ender chest breaks locally. |
| `rebreak-delay` | `0`, slider max `20` | Mode is `Instant rebreak` | Delay in ticks between rebreak packets. |
| `silent-rebreak-swap` | `true` | `mine-ender-chests` is on, `offhand-build` is off and a rebreak mode is selected | Restores your previously selected slot after a rebreak packet or a chest placement. |
| `use-break-speed-multiplier` | `true` | `mine-ender-chests` is on | Temporarily boosts Timer while mining ender chests, then restores the previous Timer state. |
| `break-speed-multiplier` | `1.5`, range `1-3` | `mine-ender-chests` and `use-break-speed-multiplier` are on | Timer multiplier used during ender chest mining. |

### THM-HighwayBuilder: Highway Updates

| Setting | Default / Range / Options | Visible when | Behavior |
| --- | --- | --- | --- |
| `automatic-kitbot-updates` | `true` | Always | Sends KitBot1 updates while building. |
| `kitbot-update-on-finish` | `true` | Always | Sends a KitBot1 update when the builder stops. |
| `update-interval-minutes` | `30`, range `30-60` | `automatic-kitbot-updates` on | Minutes between automatic updates; real-time countdown that survives relogs. |

### THM-HighwayBuilder: Experimental

| Setting | Default / Range | Shown when | What it does |
| --- | --- | --- | --- |
| `enable-experimental` | `false` | Always | Master switch for this group: every setting below is ignored (and hidden) while it is off. |
| `predictive-echest-rebreak` | `false` | Experimental enabled, offhand OnPlace mode | Sends three rebreak STOP packets per tick. |

### THM-HighwayBuilder: Debugging

`Toggle block rate debug` starts or stops a local chat update every second in both control screens. `block-rate-mode` selects BPS or average blocks per client tick; both show the actual BPS against the 30 BPS benchmark. Rates cover one real second, exclude restock and enclosure work, and read zero while the builder is off. Packet Dig counts server-confirmed removals. Packet placement attempts count only after the block appears, once per position. The Highway HUD shows `Dug` and `Paved` in BPS; use `show-dig-rate` and `show-place-rate` to hide either line.

| Setting | Default / Range / Options | Visible when | Behavior |
| --- | --- | --- | --- |
| `debug` | `false` | Always | Writes state transitions and movement input to `logs/thm/<start-time>/highwaybuilder-debug.log`. |
| `block-rate-debug` | `false` | Always | Prints Dug/Paved rates to local chat every second. |
| `block-rate-mode` | `BPS`; `BPS`, `BlocksPerTick` | Always | Selects the chat rate units. |
| `forward-scheduler-debug` | `false` | `legacy-mode` is off | Logs active row, queue, boundary, and actionability details for the forward scheduler. |
| `statistics-debug` | `false` | Always | Logs detailed stats validation decisions for mine/place work. |
| `restock-debug-log` | `false` | Always | Writes blockade/restock diagnostics to `logs/thm/<start-time>/highwaybuilder-restock-debug.log` and EChest place/rebreak timing to `logs/thm/<start-time>/highwaybuilder-echest-debug.log`. |
| `session-summary` | `false` | Always | When the builder turns off, prints duration, distance, blocks placed (with average/s), broken, restocks, e-chest refills, rubberbands, adaptive drops and ghost blocks. |

### THM-HighwayBuilder: Render

| Setting | Default / Range / Options | Visible when | Behavior |
| --- | --- | --- | --- |
| `render-reach` | `false` | Always | Outlines every non-air block within `place-range` through walls (white), with scheduler work in blue (ahead) and orange (behind). |
| `render-future-path` | `false` | Legacy Mode off | During forward building, shows a gold line along the planned route, outlines mining targets and fills placement targets for the five scheduled rows. Uses the existing target colors and replaces the regular 3D target overlays while visible. |
| `render-blocks-to-mine` | `true` | Always | Renders blocks selected for mining. |
| `blocks-to-mine-shape-mode` | `Both`; Meteor `ShapeMode` | Always | Controls whether mine targets render sides, lines, or both. |
| `blocks-to-mine-side-color` | RGBA `225,25,25,25` | Always | Fill color for mine target rendering. |
| `blocks-to-mine-line-color` | RGBA `225,25,25,255` | Always | Outline color for mine target rendering. |
| `render-blocks-to-place` | `true` | Always | Renders blocks selected for placement. |
| `blocks-to-place-shape-mode` | `Both`; Meteor `ShapeMode` | Always | Controls whether place targets render sides, lines, or both. |
| `blocks-to-place-side-color` | RGBA `25,25,225,25` | Always | Fill color for place target rendering. |
| `blocks-to-place-line-color` | RGBA `25,25,225,255` | Always | Outline color for place target rendering. |

### THM-HighwayBuilder: Logging

The **API Token** field sits above **Send Status** and the proof-of-work toggle. It edits the same saved token as the **THM Addon** tab. Get your token from the Discord bot's player panel.

| Setting | Default / Range / Options | Visible when | Behavior |
| --- | --- | --- | --- |
| `print-statistics` | `true` | Always | Prints HighwayBuilder statistics in chat when the module disables. |
| `auto-screenshot-statistics` | `false` | `print-statistics` is on | Captures chat or disconnect statistics after rendering. |
| `Send-Status` | `true` | Always | Sends build mode, direction, and measured official loop progress every five minutes. |
| `sends-statistics(API)` | `false` | Always | Submits proof of work when HighwayBuilder stops. |
| `send-build-profile` | `true` | Always | Sends a time breakdown to the THM API when the builder stops, and hourly while it runs. |
| `sends-statistics(Webhook)` | `false` | `print-statistics` is on | Sends HighwayBuilder statistics to a webhook when the module disables. |
| `webhook` | `MyWebhookInHere` | `print-statistics` and `sends-statistics(Webhook)` are on | Webhook URL used for statistics delivery. |

`send-build-profile` helps find what slows the builder down. A compressed report of about half a kilobyte holds:

- Addon version, commit, Minecraft version and pave or dig mode.
- Build seconds, distance, blocks placed and broken, placement packets sent, and rubberbands.
- Average ping, TPS and FPS.
- Per phase: the share of time in permille, how often it ran, and its longest run in tenths of a second.
- Setbacks such as ender chest timeouts, and restocks by kind.
- Speed-relevant settings changed from their default.

`Move` is unhindered walking. `WaitMine` and `WaitPlace` are holds at an unfinished row, split by cause: `Confirm` waits for
the server, `Budget` for the packet limit, `Reach` for range, `Break` for a slow block, `Fluid` for lava or water next to the row, `Partner` for a co-op partner and `Rate` for the configured rate.
Restock phases are split into steps such as `Restock.Take`.

Reports contain no name, road or coordinates; your API token only authorizes the upload. Builds under a minute are not sent,
and only survival builds on 6b6t count.

Proof screenshots wait for two completed visible frames. Disconnect captures wait up to 30 seconds
for the matching reason and statistics screen, with loading overlays cleared. Chat captures wait
up to five seconds for visible chat. A timeout releases the chat buffer and cancels the capture.

Every THM debug category also writes to `logs/thm/<start-time>/thm-debug-all.log`, with its source filename on each line. The start-time folder uses local `yyyy-MM-dd_HH.mm.ss` and is created when the first log line is written. Existing logs stay in `logs/thm/`. Logs rotate at 100 MB.

### THM-HighwayBuilder: Notifies

| Setting | Default / Range / Options | Visible when | Behavior |
| --- | --- | --- | --- |
| `desktop-notifies` | `true` | Always | Enables desktop notifications while HighwayBuilder is running. |
| `disconnect` | `true` | `desktop-notifies` is on | Notifies when HighwayBuilder disconnects you. |
| `restock-issues` | `true` | `desktop-notifies` is on | Notifies when restocking fails because of materials, slots, or container issues. |
| `out-of-blocks` | `true` | `desktop-notifies` is on | Notifies when no placeable blocks are left. |
| `pickaxe-shortage` | `true` | `desktop-notifies` is on | Notifies when there are not enough pickaxes to continue. |

### THM Highway Monitor: General

| Setting | Default / Range / Options | Visible when | Behavior |
| --- | --- | --- | --- |
| `auto-recover` | `true` | Always | Auto-corrects misalignment while THM HighwayBuilder is active. |
| `true-center-mode` | `true` | Always | Uses 0.5-centered highway math for alignment and recovery. |
| `check-interval` | `2`, range `1-20`, slider `1-10` | Always | Tick interval between alignment checks while HighwayBuilder is active. |
| `max-correction-distance` | `10.0`, range `0.5-32.0`, slider `0.5-16.0` | Always | Maximum horizontal distance the monitor may correct automatically. |
| `repair-misalignments` | `false` | Always | During normal recovery, steps backward 2 blocks first to let HighwayBuilder repair possible misaligned paving or digging. |
| `recover-forward-stalls` | `true` | `auto-recover` is on | Runs monitor recovery if HighwayBuilder remains stuck in Forward or Center, including a forced 2-block backstep. |
| `forward-stall-timeout-seconds` | `20`, range `10-900`, slider `10-300` | `auto-recover` and `recover-forward-stalls` are on | Seconds without meaningful Forward progress or Center transition before forced stall escape begins. |
| `recover-rubberband-ghostblocks` | `true` | `auto-recover` is on | Uses the selected recovery mode for long Forward rubberband or ghostblock stalls. |
| `rubberband-recovery-mode` | `Reconnect`; `Reconnect`, `ChunkRefresh` | `auto-recover` and `recover-rubberband-ghostblocks` are on | Reconnect uses AutoReconnect. ChunkRefresh uses Baritone and a temporary reported view distance of 2. |
| `recovery-cooldown` | `10`, range `1-100`, slider `1-40` | Always | Ticks to wait before checking again after a recovery attempt. |

### Recovery across disconnects

Death stops HighwayBuilder and any monitor recovery, disarms reconnect, and disconnects with the
run statistics on screen. Death and recovery failures log the distance locally. Both finalize the
run on disconnect and submit proof of work when API statistics are enabled and the run qualifies.

A disconnect during monitor-owned recovery preserves the builder's resume intent, even while the
monitor has temporarily disabled it. Leaving the main server cancels recovery pathing. Normal
misalignment correction applies the server-state and maximum-distance checks and waits until the
player is grounded, so transient falling or jumping does not trigger a height-only correction.

Packet placement version comparison: [1.21.11 versus 26.2](packet-airplace-comparison.md).
