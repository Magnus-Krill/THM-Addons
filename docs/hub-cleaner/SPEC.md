<!--
  This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
  Copyright (c) THM Addons contributors. Credit the devs, keep the link.
  By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

-->





# Hub Cleaner specification

Source of truth for the `hub-cleaner` module. Update this file whenever a rule changes.

## Coordinates

All geometry is relative to the hub center `(cx, cz)` and the floor level `floorY`.
`dx = x - cx`, `dz = z - cz`, `dy = y - floorY`.

Defaults: center `(0, 0)`, `floorY = 119` (players walk on Y=120), `clearHeight = 4`
(Y=120..123).

## Highways

Eight highways leave the hub. Each has an along unit `a` and a lateral unit `l`, taken
from Meteor's `HorizontalDirection` as HighwayBuilder uses it (`l = dir.rotateLeftSkipOne()`).

| ID | Direction | a (x, z) | l (x, z) |
| --- | --- | --- | --- |
| `+X` | East | (1, 0) | (0, -1) |
| `-X` | West | (-1, 0) | (0, 1) |
| `+Z` | South | (0, 1) | (1, 0) |
| `-Z` | North | (0, -1) | (-1, 0) |
| `+X+Z` | SouthEast | (1, 1) | (1, -1) |
| `+X-Z` | NorthEast | (1, -1) | (-1, -1) |
| `-X+Z` | SouthWest | (-1, 1) | (1, 1) |
| `-X-Z` | NorthWest | (-1, -1) | (-1, 1) |

For a column, `u = a·(dx, dz)` and `v = l·(dx, dz)`.

### Cardinal footprint (`StraightBlockPosProvider`, width 5)

- Step `s = u`, `s >= 1`.
- Floor: `|v| <= 2` at `dy = 0`.
- Railing: `|v| = 3` at `dy = 1`. Nothing is required under a railing (`|v| = 3, dy = 0`), except
  with `repair-between`, which makes that ground valid like the rest of the between ground.
- Corridor (cleared): `|v| <= 3`, `dy = 1..clearHeight`, minus railing positions.

### Diagonal footprint (`DiagonalBlockPosProvider`, width 5)

Derived from HighwayBuilder's iterators: from a player block `P` on the centerline,
`getFloor()` returns 4 blocks on the next anti-diagonal (`u = 1`, `v = -3, -1, 1, 3`) and 5 on
the one after (`u = 2`, `v = -4..4` even). `getRailings(0)` returns `u = 1, v = ±5` at player
level. `getFront()` covers the floor columns from `dy = 1` to `height`; `mine-above-railings`
adds the railing columns above `dy = 1`. Each player step moves `u` by 2.

- Step `s = (u + 1) / 2` (integer division), `u >= 1`. Step `s` is anti-diagonals `2s-1`
  and `2s`; its centerline block is `(cx + s·ax, cz + s·az)`.
- Floor: `|v| <= 4` at `dy = 0` (`u` and `v` always share parity).
- Railing: `|v| = 5` at `dy = 1` (only on odd `u`).
- Corridor (cleared): `|v| <= 5`, `dy = 1..clearHeight`, minus railing positions.

These footprints must keep matching HighwayBuilder's block position providers.

### Length and railing start

- `length` `L`: steps `1..L` are mapped. For a diagonal, `L` is the axis distance of the
  last centerline block, e.g. `L = 100` ends at `(100, 100)`.
- `railingStart`: `0` = automatic (railing positions count only outside the hub);
  `n >= 1` = railing positions count from step `n` on, including inside the hub.

## Hub

- Square: `max(|dx|, |dz|) <= R`. Circle: `dx² + dz² <= R² + R`. Default: Square, `R = 5` (11×11 core).
- Every hub column has floor at `dy = 0` and is cleared at `dy = 1..clearHeight`.

## Between highways

- `between` (`B`) = `highway-length` while `clear-between` is on, else 0. The zone is the square
  `max(|dx|, |dz|) <= B` minus the hub and every enabled highway corridor.
- Its columns are cleared at `dy = 1..clearHeight`. The ground there (`dy = 0`) has no rule and is never touched.
- Railing columns inside the square also belong to it above the railing (`dy = 2..clearHeight`):
  clearing them is optional once the road is clear, so they wait for the between pass and are
  only mined if reachable. With `clear-between` off they are never touched.

## Classification

Only enabled highways count. For each position:

1. `dy = 0`: `FLOOR` if in the hub or in a highway floor band (step `1..L`).
2. `dy = 1`: `RAILING` if it is a railing position of a highway (step `<= L`, railing start
   rule above) and not inside another enabled highway's floor band. Another road wins over a
   railing, so the roads near a small core stay walkable. A railing wins over the hub and
   over another highway's railing band.
3. `dy = 2..clearHeight` above a railing position: `BETWEEN` if in the between-highways zone,
   else `NONE`.
4. `dy = 1..clearHeight`: `CLEAR` if in the hub or a highway corridor (step `1..L`).
5. `dy = 1..clearHeight`: `BETWEEN` if in the between-highways zone.
6. Anything else: `NONE` (outside the mapped volume, never touched).

## Block kinds and actions

The module maps block states to kinds; the rules never see Minecraft blocks.

| Kind | Meaning |
| --- | --- |
| `UNLOADED` | Chunk not loaded |
| `AIR` | Air |
| `VALID` | In `valid-blocks` (obsidian, crying obsidian) |
| `SOLID` | Any other breakable block that cannot be placed into |
| `REPLACEABLE` | Breakable, placement replaces it (e.g. vines) |
| `LIQUID` | Water or lava (source or flowing) |
| `FIRE` | Fire or soul fire |
| `UNBREAKABLE` | Bedrock or any block with negative hardness |

| Category | Kind | Action |
| --- | --- | --- |
| `FLOOR`/`RAILING` | `VALID` | `OK` |
| `FLOOR`/`RAILING` | `AIR`, `REPLACEABLE`, `LIQUID`, `FIRE` | `PLACE` |
| `FLOOR`/`RAILING` | `SOLID` | `MINE_THEN_PLACE` |
| `CLEAR` | `AIR` | `OK` |
| `CLEAR` | `VALID`, `SOLID`, `REPLACEABLE` | `MINE` (obsidian included) |
| `CLEAR` | `FIRE` | `EXTINGUISH` |
| `CLEAR` | `LIQUID` | `FILL_THEN_MINE` |
| `BETWEEN` | (same as `CLEAR`) | |
| `CLEAR`/`BETWEEN` at `dy = 1` on any highway's railing line | `VALID` | `OK` (kept) |
| any | `UNBREAKABLE` | `SKIP` (never mined) |
| any | `UNLOADED` | `UNKNOWN` |

Railing line: `|v|` = railing offset of any of the 8 highways, enabled or not, at step
`1..max(L, B, R)` (R = hub radius), and not inside an enabled highway's floor band (another road still wins).
Railings are never mined, even when the hub radius or the highway list is wrong.

Never mine below `floorY` or outside the mapped volume. Placing outside it is limited to helper
blocks under a target (see "Repairs and liquids").

## Detection (`HubDetector`)

Input: block-kind lookup over loaded chunks and the configured values as the expectation.
Only `VALID` versus not-`VALID` matters, plus `UNLOADED`.

1. **Floor Y**: in a 25x25 window around the expected center, for each Y within ±8 of the
   expected floor, count `VALID` blocks whose block above is not `VALID`. Highest count wins;
   ties go to the Y closest to the expectation.
2. **Center**: each highway family is scanned outside the expected center, in rows across the
   highway, within ±16 blocks of the expected centerline. Rows more than half `VALID` (hub)
   are skipped. Each candidate centerline scores `+1` per `VALID` floor-band block, `+1` per
   `VALID` railing and `-1` per `VALID` block 1..4 positions outside the railing. `±X` gives
   `cz`, `±Z` gives `cx`, `+X+Z/-X-Z` gives `cx - cz`, `+X-Z/-X+Z` gives `cx + cz`.
   Cardinals are preferred; diagonals fill a missing axis.
3. **Hub radius and shape**: rings around the center, excluding every highway corridor of all
   eight directions. A ring's fill is `VALID / loaded` at floor Y. The radius is the last ring
   with fill `>= 0.5`, stopping after two consecutive rings below it. Square and circle rings
   are both measured; the shape with the larger fill contrast (3 rings inside versus 3 outside)
   wins. Rings less than half loaded stop the scan (hub may extend past the loaded area).
4. **Highways**: per direction, rows start at the first step outside the hub. Visible length
   is the last step before an unloaded row. A row's fill is `VALID / floor-band size`. A
   highway is found when the mean fill of its first 32 loaded rows is `>= 0.5` over at least
   3 rows. Built length is the last row with fill `>= 0.5` before 8 consecutive rows below it.
5. **Railing start**: for each side, railings must be present in at least 4 of the first 8 rows
   outside the hub. The start is the innermost step of the contiguous run (one missing row
   tolerated) reaching inward from there. The highway's start is the smaller side value;
   differing sides are noted. No railing on either side keeps the configured start.

Confidence values are 0..1.

- Hub radius: rings in which every column is near a highway are unknown, and are skipped when
  measuring. If no ring that can be seen belongs to the plane, the configured radius is kept
  (capped at the last unknown ring) with confidence 0.5 and a note. Up to about ring 11, eight
  highways cover every ring, so a core that small cannot be measured.

## Settings

General: `mode` (Detect / Clean), `center-x`, `center-z`, `floor-y`, `clear-height`,
`hub-radius`, `hub-shape`, `highways`, `highway-length`, `repair-floor`, `repair-railings`, `repair-between`,
`auto-detect`, `clear-between`, `valid-blocks`, `breaks-per-tick`, `places-per-tick`, `air-place`, `ghost-check`, `disconnect-when-done`.
Highways: `main-railing-start` (default 8) for the 4 main highways and `diagonal-railing-start` (default 6)
for the 4 diagonals; with `custom-railing-starts` on, `railing-start-<id>` for each highway instead (`0` = automatic).
Applying a detection sets the group values, or turns `custom-railing-starts` on when highways of a group differ.
Render: `render-range`, `shape-mode`, and for valid floor, floor to repair, valid railing,
railing to repair, blocks to clear and between-highways junk: a toggle and a color. The overlay
refreshes every 20 ticks and draws at most 8192 blocks.

Settings are saved by Meteor's module config and are the confirmed configuration.
The last detection report is written to `thm/hub-cleaner/last-detection.txt`.

## Clean pass

- `auto-detect` (default on): when Clean starts and no detection has been applied in the current
  level (a rejoin or dimension change starts a new one), it runs Detect and applies only values
  with confidence >= 0.75: center, floor Y, hub radius/shape (never when limited by loaded chunks,
  and only when measured at the center and floor Y that end up used), found highways (turned on,
  never off) and railing starts where railings were seen; highways and railing starts also only at
  the center and floor Y in use. Everything else keeps the
  settings.
  During the pass it re-detects every 600 ticks (`redetect`, about 20 ms). When the same
  confident changes show up twice in a row, they are applied and the plan is rebuilt from the
  first band (`replan`); cleared columns are passed over quickly, and a new highway is not
  missed. During a pass only hub radius/shape, highways and railing starts change; center and
  floor Y stay pinned, since the railing guard depends on them. With `repair-between` on, the hub
  radius/shape stay pinned too: repaired between ground looks like hub to the detector. A replan also picks up manual
  setting changes, except center and floor Y, and stops the pass when the new plan is over the size limit.
- One pass over a plan built at start (`HubWorkOrder.bands`); only a replan rebuilds it.
  Clean refuses plans over 2,000,000 columns (the between square grows with
  `highway-length` squared). The plan is every mapped column once, in bands of 48 blocks from
  the center by `max(|dx|, |dz|)`: `0-48`, `49-96`, `97-144` … All work in a band is done before
  the next one, so it never walks far out for one hole and comes back for junk near the center.
  Hub, highways and between-highways ground are mixed inside a band; there is no walk back to
  the center. Inside a band the columns keep the `HubWorkOrder.segments` order (hub snake strips
  7 deep from the center strip, then each highway outward, then the between strips), which only
  matters for the cursor and the fallback scan.
- Parts: the summary still counts per part (`HubWorkOrder.part`): `hub`, a highway (the first
  enabled one whose corridor holds the column) or `between` (railing columns inside the between
  zone included).
- Column work (`HubWorkOrder.column`) reads the column top-down. MINE, EXTINGUISH, FILL_THEN_MINE,
  PLACE and MINE_THEN_PLACE are targets; floor or railing work with `repair-floor` /
  `repair-railings` off counts as skipped (repair turned off). Bedrock counts as skipped
  (unbreakable). With `repair-between` (off by default), the floor-Y ground between highways, inside
  the `clear-between` square, must be a valid block: a hole (air, liquid, fire, replaceable) is a
  PLACE target, another solid block (netherrack…) MINE_THEN_PLACE, bedrock is skipped. This includes
  the ground under railings (`|v| = 3`, diagonals `|v| = 5`). Any unloaded position marks the column unloaded. Only the topmost open target
  of a column is worked; the column is read again after each server answer.
- Each tick: safety checks, then expire stale requests, advance the cursor, request breaks, move.
  Column work is cached for the tick and dropped on a server block update.
- Cursor: advances past columns with no open target and no pending request (at most 500 column
  checks per tick). A column's skips are added to the summary once, when the cursor first leaves it.
- Bands keep their order, and a band ends when the cursor passes its last column. Inside the
  current band the work goes to the nearest batch, not in pass order: the focus column is the
  open column of the band nearest to the player in a straight line (X and Z). It is found by
  searching rings around the player out to the band's far edge (at most 400 blocks); columns seen
  without work are remembered for the pass and skipped. If no ring has work, the nearest of the
  next 4096 columns from the cursor is taken (`HubWorkOrder.nearest`). Only when
  no loaded column has work does the focus go to the nearest unloaded column. The focus is
  kept until its column has no open target.
- Requests: none while a Baritone goal is active. Otherwise scan the plan's columns within 6 of the player, nearest first, whatever their band or part. For each column, take the topmost open
  target and request it through `Speedmine.requestBreak`. A target is only requested when it is
  in Speedmine's range, not already pending, and no other player stands on or in it. A block
  the server did not confirm is retried only within 3.5 blocks of the eye: it walks closer first. At most
  `breaks-per-tick` requests per tick and 4 pending at once (Speedmine mines two at a time;
  a deeper queue outlives the request timeout). If Speedmine refuses the same block for 100
  ticks, that counts as a failed attempt and the next block is tried. Speedmine handles tool swaps, packets, TPS and
  its packet limiter.
- Pending: a block counts as cleared only when the server sends air for it
  (`ClientLevel.setServerVerifiedBlockState`). A non-air answer while Speedmine is still mining
  the block is the server acknowledging the dig start (`ack`), not a refusal. A non-air answer
  otherwise, or 40 ticks without an answer
  while Speedmine is no longer mining it (600 ticks at most), is a failed attempt. After 3
  attempts the block is skipped ("not confirmed by the server"). A block already queued in Speedmine
  before Clean asked is waited for but never cancelled by Clean. Nothing lower in a column is worked
  while a block above it waits for its answer. A repair break starts only while a valid block is
  left for its hole, counting blocks promised to sent placements, other repair breaks and their holes;
  other placements only use blocks nobody was promised.
- Standable check: before walking to a column (when no goal is active), there must be a support block within 2 columns,
  not the column itself, from `floor-y - 1` to the clearance top, with two passable blocks
  (air or replaceable) above it. Otherwise the column is skipped as unreachable without
  pathing. Floating junk over a pit is skipped this way.
- Movement: when the focus's topmost target is out of range, and no request is still pending,
  the topmost open targets of the loaded plan columns within 8 of the focus are sorted by
  distance from it and grouped. The group is the longest prefix whose horizontal bounding box has a
  diagonal of at most 8 (`HubWorkOrder.group`). Baritone gets an area goal of radius 1 around the group center
  and keeps walking until it arrives, even once the focus block is in reach. If that spot does
  not bring the focus block into reach (Baritone stops, or the player is already there), the
  next goal is an area goal of radius 2 around the focus column. The same column goal is used for
  an unloaded column, after waiting 40 ticks in case its chunk is still arriving.
  Area goal (`AreaGoal`): horizontal distance to the column at most the radius, feet between
  `floor-y - 1` and `floor-y + 3`, so lower ground and junk piles count as arrived. When a walk
  stalls with your feet below `floor-y` (a pit 2 deep, which Baritone cannot leave without
  placing), Baritone climbs out: a valid block is moved to the hotbar if none is there nor in the
  offhand (Baritone builds from either),
  `allowPlace` is turned on with `acceptableThrowawayItems` set to the valid blocks, and the goal is
  walking level within 1 column. Both settings are put back once the feet are above `floor-y` on
  the ground. No valid block, Baritone giving up, or 200 ticks: stop ("Stuck in
  a hole below the floor.").
  A goal is cancelled when its band ends, and when a new focus is more than 8 blocks from it.
  A stall (not pathing or calculating after 20 ticks), or walking longer than 400 ticks plus 10
  per block of distance, is a failure, unless a block was cleared in the last 40 ticks: then the
  goal is re-issued for free, at most 3 times per goal. A stall while already inside the goal
  (target still out of reach, e.g. standing on a junk pile or after a diagonal step-off) first
  narrows the goal once: radius 1 less, feet at walking level (`floor-y + 1` at most). After 3 failures, the column's targets are skipped as unreachable. For an unloaded column, the
  unloaded plan columns within 24 blocks are skipped.
- Unloaded: if the focus column is still unloaded after 100 ticks while you are within 24
  blocks, the plan's columns within 24 blocks that are still unloaded are skipped (counted
  in columns).
- Another player on or in the focus's target for 200 ticks: the column's targets are skipped.
- Baritone settings while cleaning: `allowBreak`, `allowPlace` and `allowParkour` are false,
  and `maxFallHeightNoWater` is at most 3. `blocksToAvoidBreaking` is left alone (with
  `allowBreak` off Baritone breaks nothing). The previous values are restored when the module
  turns off for any reason, except a value you changed during the pass, which is kept. Programmatic
  changes are not saved by Baritone, but any Baritone command saves every setting, the
  overrides included. If `baritone/settings.txt` changed during the pass, it is saved again
  after the restore. A crash after such a command leaves the overrides in the file.
- Stops (module turns off, summary printed): pass finished (the cursor is past the last column and
  no break, placement or ghost probe is waiting for its answer, and no probe is left to send in reach;
  a server update that leaves work in a passed column sends the cursor back to that band first); you more than 3 blocks below `floor-y` (lower ground between highways is fine); in lava or
  burning; more than 16 blocks outside the mapped area (32 lateral units on diagonals); no
  pickaxe left in the inventory; Speedmine turned off; disconnect; dimension change; mode changed.
  `disconnect-when-done` (default on) disconnects after the summary when the pass finished, after a
  safety stop (fall, lava or fire, left the area, no pickaxe) and after a dimension change; not when
  you turn it off, change mode or turn Speedmine off. The disconnect screen shows the reason and totals.
  Starting requires standing in the mapped area with a pickaxe in the inventory.
  With no pickaxe in the hotbar, one from the main inventory is swapped in
  (`DeepSwapManager.swapIntoHotbar`: an empty hotbar slot first, else one without a `valid-blocks`
  item or a totem; the hotbar item takes the pickaxe's place). With a container open it waits,
  also when starting.
  Nothing is restocked from containers. A pass never
  resumes on its own after joining a server (Meteor re-activates modules on join).
- Speedmine `auto-rebreak` is off during a pass and restored afterwards: it instantly mines a
  block placed where it just broke one, so a floor replaced after mining was broken again every tick.
- Speedmine `auto-mine` is off during a pass and restored afterwards: it mines blocks near
  enemies, railings included.
- Summary: "Cleared N, repaired R, skipped M." plus one line per part (mined, fires,
  repaired, liquids filled, skipped by reason). Cleared counts mined blocks and fires. It is printed in chat and appended to `thm/hub-cleaner/clean-log.txt`
  with the time, dimension and config.

## Repairs and liquids

- Targets: `PLACE` (floor or railing that is air, replaceable, liquid or fire), `MINE_THEN_PLACE`
  (any other block there: it is mined like junk, then the column gives `PLACE`), and
  `FILL_THEN_MINE` (liquid in the cleared space: obsidian is placed into it, then mined as junk).
  Liquids are filled whatever the repair settings.
- Each tick, in the same loop as break requests (columns within 6, nearest first, topmost open
  target per column), at most `places-per-tick` placements, at most 8 placements waiting for their
  answer, and only while fewer than 8 use packets (placements, probes, any use-item from you or another module) went out in the last
  350 ms: Paper drops use packets past 9 per ~300 ms without answering them. Room is kept for the
  tracker probes due within the 350 ms window (7 ticks) (`PacketPlaceTracker.dueWithin`). None while Baritone is
  walking, and none into the cell on the clicked side of an unanswered ghost probe (its answer
  would read as a refusal). An update in such a cell for a pending break or placement is no answer.
- Click: the neighbouring support block (not replaceable, no fluid, no GUI, not pending a break)
  whose face center is nearest the eye and within `blockInteractionRange`. Without one: with
  `air-place` off, a helper block goes under the target first, if that spot is outside the cleared
  volume (category `NONE`, `FLOOR` or `RAILING`), loaded, replaceable and unobstructed; with `air-place` on,
  HighwayBuilder's air-place hit (horizontal face toward the eye) on the target itself. A target
  that is still impossible after 100 ticks in reach with nothing pending is skipped: "nothing to
  place against" without a click, "not confirmed by the server" when a mob blocks the spot or the
  swap is refused. A helper block that is refused 3 times is not counted itself; its target
  is. A helper spot that must be valid anyway (`mustBeValid`) counts as a repair. An open container only waits.
- Send: `PlacementUtils.sendPlacement` in packet mode (sequenced, no client prediction, no
  rotation), through `InventoryManager.withItem` with a silent swap (offhand first, then hotbar,
  then the main inventory while no container is open). The client stack does not shrink until the
  server says so, so a slot is skipped once this pass's unconfirmed sends from it (10 ticks at
  most) reach its count. `PacketPlaceTracker.markSent` keeps one
  packet per block and asks the server after 20 ticks of silence.
- Confirmation: the server's block update for the position. A `valid-blocks` block is a repair or
  a fill; another solid block is not counted; air is a refusal (failed
  attempt); a liquid or other replaceable state is a flow update and keeps waiting. 40 ticks
  without an answer is a failed attempt. 3 attempts skip the block ("not confirmed by the server").
- End portals and end gateways (the teleporting blocks, not the frames) are never mined, clicked
  or placed into (they count as unbreakable), a block you stand on is not mined with one under it,
  and both are added to Baritone's `blocksToAvoid` for the pass (restored after, like the other
  Baritone overrides). Baritone already never walks into an end portal.
- Ghost blocks (`ghost-check`, on): the client can show a valid block the server does not have.
  Each tick one HighwayBuilder probe (`PacketPlaceTracker.sendProbes`: a use-on-block with an
  inert hand, two neighbours per packet) asks the server about valid blocks that must stay valid
  (`HubWorkOrder.mustBeValid`: repaired floor, railings, and between ground with `repair-between`)
  within `blockInteractionRange` of the eye, in mapped columns, at most every 600 ticks per block.
  While Clean runs, the tracker's own probes also wait for room in the use budget. Such a
  placement waits up to 4 timeouts for its probe. The first 350 ms of a pass send no use packets,
  since earlier ones were not seen.
  Blocks under your hitbox wait until you step off (an air answer would drop you into the hole).
  An air answer turns the block into air client-side, so the column is searched again and repaired;
  it is counted in the summary. A probe with no answer in 40 ticks is not asked again for 600 ticks
  and is listed as unverified in the summary, as are blocks still under you when the pass ends. Needs an
  empty hand, pickaxe or totem in a hand, otherwise it waits up to 200 ticks, then lists those blocks
  as unverified. None while walking (a ghost found
  then could be left behind), while a placement waits for its answer, or when fewer than 5 of the
  8 use packets per 350 ms are left.
- A liquid position filled 3 times keeps its third plug: it is not mined, and counts as skipped
  ("liquid kept flowing back").
- Before a block is mined, liquid beside or above it outside the cleared space (category `NONE`)
  is plugged with obsidian first (counted as a liquid filled, never mined). If that plug is given
  up, the block is skipped ("liquid kept flowing back").
- Reach for movement: a placement target is in reach when its center is within
  `blockInteractionRange - 0.5` of the eye, so a face is clickable (mining keeps Speedmine's range).
- Your hitbox: a block holds you up when it is under your hitbox at `floor(feetY - 0.2)`, or under
  falling blocks (gravel, sand) you stand on; in the air, also under the air you fall through. The
  hitbox is stretched by 3 ticks of horizontal speed, so a slide or jump counts where it ends. Such a block is never mined at floor level, and above
  the floor only when the block right under it is solid (has collision, is not a falling block, is
  not breaking), so you drop one block at most. A block whose space you occupy is not placed. When
  that block is the focus, Baritone gets an area goal within 3 columns that is at least 2 columns
  away on some axis ("step off"), only once no break is pending; stalls count as movement failures.
- No new break requests while any Baritone goal is active, and no goal starts while a break is
  pending, so you never walk onto a block that is still breaking.
- Out of obsidian (no `valid-blocks` item anywhere in the inventory, checked every tick): a chat
  warning, then mining goes on. Each target reached is skipped ("no obsidian") when it is a
  placement, a wrong block that would be replaced (mining it would leave a hole), a liquid, anything
  under a skipped liquid in its column, or a block with a liquid on any of its 6 sides (mining it
  would let the liquid in). These wait: picking obsidian up again
  (cursor stack included) says so in chat and searches the current band again. Waiting targets
  count as skipped when their band ends, when obsidian comes back after their band, or at the end.
- A column seen clean is searched again after a server block update in it (gravel, liquid).

## Design notes

Why some rules are the way they are. Change them only with a reason that beats these.

Geometry and detection

- The lateral unit is `rotateLeftSkipOne()`, HighwayBuilder's `leftDir`, so left/right in reports
  are the builder's sides.
- When the two sides of a highway start their railings at different steps, the inner one is used:
  a railing placed by mistake can be removed, a mined one cannot.
- `railingStart = 0` means "hub edge", which avoids shape-dependent arithmetic. Railing holes at
  the hub edge keep it, so griefed railings near the hub are still repaired.
- Another road wins over a railing: with a small core the eight highways overlap up to about 8
  blocks out, and the roads must stay walkable.
- Above a railing is between-highways ground: it is not needed once the road is clear.
- Hub rings fully covered by highways are unknown; counting them as hub read an 11×11 core as
  radius 11.
- Detection never changes `clear-height` or `highway-length` (they set the amount of work and cannot
  be detected), and never turns off a highway it cannot see (not visible is not missing).

Auto-detect and the railing guard

- Auto-detect applies only confident values, never a radius limited by loaded chunks, and never
  turns a highway off. Applying everything once gave radius 111 with `-X` off, and railings were
  mined as hub junk. The railing-line guard makes that impossible even with wrong settings.
- During a pass, center and floor Y stay pinned because the railing guard depends on them; with
  `repair-between` the hub radius stays pinned too, since repaired between ground looks like hub.
  A redetect change must show up twice in a row so a noisy result cannot restart the pass.

Mining and movement

- Mining goes through `Speedmine.requestBreak`, which already owns tool swaps, the packet limiter,
  TPS sync and confirmation. A request is pending only once Speedmine accepts it: it drops
  requests while busy, without a queue.
- At most 4 breaks pending: Speedmine mines two at a time, and a deeper queue outlives the
  request timeout.
- No requests while walking and no walking while a break is pending: Speedmine drops started
  breaks that leave its range, and cannot cancel one it started (you could walk onto it).
- A non-air answer while Speedmine still mines the block is the server acknowledging the dig start.
- Unconfirmed breaks are retried from within 3.5 blocks: in testing, breaks at 3.9–5.3 blocks went
  unconfirmed while the same blocks broke from closer. The cause is unproven.
- The plan is fixed at start (only a replan rebuilds it), in 48-block bands with the nearest work
  first inside a band: a per-part order walked far out a highway for one hole and came back for
  junk near the center.
- Goals aim at the center of a group at most 8 across: half of that plus the goal radius stays
  within Speedmine's reach. Stopping at the first block in reach mined 1–2 blocks per walk.
- The standable check runs before pathing; otherwise every unreachable column costs three
  Baritone attempts, which adds up between the highways.
- An unloaded column that stays unloaded skips the unloaded columns within 24 blocks; one timeout
  per column would cost seconds per column on a far, unloaded highway.
- Up to 3 blocks below the floor is allowed because the ground between highways is often lower;
  Baritone's fall height is capped at 3 so it cannot drop into a deep pit.
- The area margin is 16 blocks because Baritone may detour around obstacles.
- Climbing out of a pit uses Baritone's own pillaring (`allowPlace` with valid blocks only), which
  already handles head blocks and odd pits.
- Baritone settings are saved again after the restore if `settings.txt` changed: any Baritone
  command during a pass saves every setting, the overrides included.
- Speedmine `auto-rebreak` is off during a pass (it re-mined every block placed where it had just
  broken one), and so is `auto-mine` (it mines near enemies, railings included).
- Turning the module off is the only pause: Baritone and Speedmine are restored in one place, and
  a new pass moves past clean columns quickly.

Placing and liquids

- Repairs run in the same pass as mining: each column is read top-down, so a floor block is placed
  once the junk above it is gone, and a wrong block is mined and replaced without a second pass.
- Placements are packets without rotation, like HighwayBuilder's packet build, and sequenced: the
  unsequenced packet left 10–19% of placements unanswered, against 0–1% sequenced.
- All use packets share one budget of 8 per 350 ms: Paper drops use packets past 9 per ~300 ms
  without answering them. At most 8 placements wait for an answer, since a network stall can
  otherwise bunch more at the server.
- Sequenced sends do not shrink the client stack, so sends are counted per slot.
- A helper block under the target is the default, not air-place: diagonal railings have no face
  neighbour on the railing line, and the spot under them is outside the cleared volume.
- Only air is a placement refusal: flowing liquid sends block updates of its own before the server
  handles the placement.
- A liquid filled 3 times keeps its third plug, and liquid at the edge of the cleared space is
  plugged before mining next to it; otherwise the liquid ends up back on the road.
- Out of obsidian it keeps mining, but skips junk under or next to a liquid: without obsidian the
  liquid cannot be stopped once it flows in.
- Blocks that hold you up are never mined into a drop (a hole under the floor can be a long fall),
  and a block cannot be placed into your hitbox; stepping off keeps such targets in reach,
  where skipping them would let the cursor pass them.
- Ghost check: the client can show a floor block the server has as air. It looks done, so without
  probes it is never repaired. Probes wait while a placement is unanswered.
- End gateways are added to Baritone's `blocksToAvoid` because its own list misses them.
- `disconnect-when-done` only disconnects when the pass ends by itself or cannot go on; stops you
  cause keep you online.

## Known limits

- Hub Cleaner moves only pickaxes to the hotbar; other tools come from Speedmine's own tool choice.
- A pickaxe only in the offhand counts as present.
- Speedmine's `auto-mine`/`auto-rebreak` stay off if the game crashes mid-pass.
- A column seen clean is not searched again after its chunk reloads.
- Deferred no-obsidian targets that vanished still count as skips.
- "Nearest" is a straight line, not a path length.
- With `allowBreak` off, columns walled in by junk 2 or more high are skipped as unreachable.
