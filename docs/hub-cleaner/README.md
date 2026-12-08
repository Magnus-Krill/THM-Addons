<!--
  This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
  Copyright (c) THM Addons contributors. Credit the devs, keep the link.
  By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

-->





# Hub Cleaner

`hub-cleaner` (THM Highway category) maps a Nether hub and the first part of its eight highways,
and cleans them: it mines junk, removes fire, fills liquids and repairs the floor and railings
with obsidian.

## What "clean" means

- Floor at `floor-y` (default Y=119, you walk on Y=120), made of a `valid-blocks` block
  (obsidian or crying obsidian).
- Highways are 5 wide with a railing one block up on each side (`X_____X`), matching what
  THM-HighwayBuilder builds, diagonals included. Nothing is needed under a railing.
- Inside the hub, the whole floor plane is obsidian.
- Above the floor, `clear-height` blocks (default 4: Y=120..123) must be air, except railings.
- Between the highways, out to `highway-length` from the center, the same Y=120..123 is cleared.
  The ground there is left alone (with `repair-between`, it is made obsidian too), and
  blocks with no place to stand nearby are skipped.
- Near a small core the highways overlap. Where a railing spot lies on another highway's road,
  the road wins: no railing there.
  Junk obsidian there counts as junk. Bedrock is never touched.

## Detect, check, apply

1. Stand in the hub with the highways loaded and enable `hub-cleaner` (mode `Detect`). It
   scans the loaded chunks and prints a report in chat, also saved to
   `meteor-client/thm/hub-cleaner/last-detection.txt`:
   - center, floor Y and hub radius/shape, each with a confidence from 0 to 1;
   - for each highway: found or not with a confidence, how far it is loaded, and, if found, its built
     length and where the railings start.
   Values that differ from your settings are marked `[settings ...]`.
2. Correct any setting the report disagrees with. With `auto-detect` on, Clean applies the
   confident values when it starts. Toggle the module again to scan again.
3. Check the colored overlay. It shows what the settings say, around you (`render-range`):

| Color | Meaning |
| --- | --- |
| Green | Valid floor |
| Orange | Floor to repair (missing, wrong block or a hole) |
| Blue | Valid railing |
| Purple | Railing to repair |
| Red | Block to clear in the hub or on a highway (junk, fire, liquid, extra obsidian) |
| Yellow | Junk to clear between highways and above railings |

Every value stays editable; your values are what the module uses. Settings are saved with the
module config.

## Clean

1. With `auto-detect` on (default), Clean first runs Detect if nothing was applied since you joined
   or changed dimension, and applies only confident values. It never applies a hub radius limited
   by loaded chunks and never turns a highway off. Obsidian on a railing line is never mined,
   even with a wrong radius or highway selection, unless it lies on an enabled road. Railing lines
   follow the center and floor Y, so check those before cleaning. While cleaning it re-detects every 30 s and
   replans when the same confident change shows up twice in a row (more chunks loaded).
2. Stand in the hub or on a mapped highway with a pickaxe and obsidian in the
   inventory, set `mode` to `Clean` and enable the module.
3. It walks with Baritone and mines through Speedmine (which is turned on if needed and off
   again afterwards). It picks where to walk outward from the center in bands of 48 blocks:
   work within 48 blocks of the center first (core, highways and the ground between them,
   `clear-between`), then 49–96, and so on. Inside a band it walks to the nearest work (junk or
   repair, straight line around you) and does everything in reach, whatever part or band it
   belongs to. Each column is
   worked from the top down. A block only counts once the server confirms it.
4. Repairs: a missing floor or railing block is placed; a wrong block there (netherrack, a slab…)
   is mined first, then replaced. Liquids in the cleared space are filled with obsidian, which is
   then mined; a liquid that comes back a third time keeps its plug. Liquid just outside the
   cleared space, beside or above a block to mine, is plugged first. Blocks are placed by packet (like HighwayBuilder's packet build, without rotation)
   against a neighbouring block, at most `places-per-tick` per tick and 8 use packets per 350 ms, from the
   offhand, the hotbar or the inventory. With nothing to click against, a helper block goes under
   the target first (for example under a diagonal railing); `air-place` places without one.
   If you stand on a floor block to replace, or in a spot to fill, it steps aside first.
5. When the pass ends, or something stops it, the summary is printed and appended to
   `meteor-client/thm/hub-cleaner/clean-log.txt`. Example:
   `Cleared 14, repaired 8, skipped 1.` then `hub: mined 12, fires 2, repaired 8, liquids filled 0, 1 skipped (unbreakable)`.

While cleaning, Baritone may not break, place or parkour, and falls at most 3 blocks. If you
end up in a pit 2 deep, Baritone may place obsidian just long enough to climb out. Your Baritone
settings are restored when the module turns off (a value you changed during the pass is kept). It stops when you fall more than 3 blocks below the floor, stand
in lava or burn, move more than 16 blocks outside the mapped area, run out of pickaxes (a spare
pickaxe in the inventory is moved to the hotbar first), turn Speedmine off, disconnect or change dimension. With `disconnect-when-done` (on) it
then disconnects, unless you stopped it yourself (turning it off, changing mode or turning Speedmine off).

Out of obsidian, it warns in chat and keeps mining: repairs, liquids and junk under or next to a
liquid are skipped ("no obsidian") until you pick obsidian up again. Turning it on again starts a new
pass; clean columns are passed quickly. It does not resume by itself after joining a server. Blocks another player stands on are left alone.

## Settings

General

| Setting | Default | Meaning |
| --- | --- | --- |
| `mode` | `Detect` | `Detect` maps; `Clean` mines junk and repairs in one pass. |
| `center-x`, `center-z` | `0`, `0` | Hub center. |
| `floor-y` | `119` | Y of the floor blocks. |
| `clear-height` | `4` | Air blocks kept above the floor. |
| `hub-radius` | `5` | Radius of the full floor plane (5 = 11×11 core). |
| `hub-shape` | `Square` | `Square` or `Circle`. |
| `highways` | all 8 | Highways to map: `+X`, `-X`, `+Z`, `-Z`, `+X+Z`, `+X-Z`, `-X+Z`, `-X-Z`. |
| `highway-length` | `128` | Distance from the center to map. A diagonal of length L ends at (L, L). |
| `repair-floor`, `repair-railings` | on | Repairs the floor / railings; off lists them as skipped. Liquids are always filled. |
| `repair-between` | off | Makes the Y=119 ground between highways a valid block: fills holes, replaces netherrack and other blocks; needs `clear-between`. |
| `valid-blocks` | obsidian, crying obsidian | Blocks that count as floor and railing. |
| `auto-detect` | on | Applies confident detection results when Clean starts, once per world. |
| `clear-between` | on | Clears junk between highways and above railings, up to `highway-length`. |
| `breaks-per-tick` | `4` | New break requests per tick in Clean. |
| `places-per-tick` | `2` | Placements per tick in Clean (also capped at 8 use packets per 350 ms). |
| `air-place` | off | Places blocks with nothing to click against, instead of a helper block under them. |
| `ghost-check` | on | Asks the server for the real floor/railing blocks in reach (HighwayBuilder's ghost block check), so blocks only your client shows get repaired. |
| `disconnect-when-done` | on | Disconnects when the pass finishes or can't go on. |

Highways: where the railings start, counted from the hub center; `0` means at the hub edge.
`main-railing-start` (`8`) is in blocks for the +X, -X, +Z and -Z highways; `diagonal-railing-start`
(`6`) is in diagonal blocks (one block on each axis) for the diagonal highways. Turn on
`custom-railing-starts` to set each highway on its own (`railing-start-px` for `+X`, and so on).
Detection that finds different starts within a group turns it on.

Render: `render-range` (48, at most 96), `shape-mode`, and a toggle and color for each category above.

Rules, algorithm, design notes and known limits: [SPEC.md](SPEC.md).
