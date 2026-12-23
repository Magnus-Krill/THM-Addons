<!--
  This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
  Copyright (c) THM Addons contributors. Credit the devs, keep the link.
  By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

-->





# Minecraft 26.3 port

Branch `26.3` starts from `26.2`. It keeps modules, saved settings and presets.

## What changed

- **Rendering:** Mojang moved the GPU API to `com.mojang.renderpearl`. All THM pipelines now live in
  `RenderUtilsTHM.Pipelines`. The blur, glass and trip shaders moved from Java strings to `shaders/post/*.fsh`.
- **Shaders:** Both backends compile GLSL to SPIR-V, so every `out` has an explicit location.
- **Swings:** `ServerboundSwingPacket` became `ServerboundPunchPacket`, which covers mining and attacks only.
  Placements and item use no longer send a swing. The packet budgets of HighwayBuilder and Scaffold
  dropped that cost, so the same budget fits more placements.
- **Input:** SDL replaced GLFW. Key codes and mouse button numbers changed (left is 1, right is 3).
  Meteor converts saved keybinds.
- **Rotations:** Meteor runs rotation callbacks at the start of the next tick, before module tick handlers.
- **Saved packet lists:** `serverbound/minecraft:swing` loads as `serverbound/minecraft:punch`.

## Checks

Recorded on 2026-12-24.

- [x] JUnit tests, build rules, inventory rules and shader checks.
- [x] Startup on OpenGL and Vulkan, with and without Patchy. The startup client applies every mixin and
  compiles every THM pipeline, including the ghost variants.
- [x] The same four startups with Distant Horizons 3.4.1.
- [ ] Startup with Catppuccin on 26.3.
