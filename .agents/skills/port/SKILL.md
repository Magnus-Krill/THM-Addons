---
name: port
description: Continue the THM Addons Minecraft 26.3 port, preserving 26.2 behavior and tracking progress and graphics backend checks.
---

<!--
  This file is part of THM Addons — https://github.com/Leonn170709/THM-Addons
  Copyright (c) THM Addons contributors. Credit the devs, keep the link.
  By using this code you agree to the license terms and to keep your repo public.
-->

# Port THM Addons to 26.3

Use this skill when the user asks to continue the 26.3 port or invokes `$port` in Codex. Read the repository's `AGENTS.md`, `docs/PORT_26_3.md`, and `docs/gotcha.md`, then follow the workflow in `.claude/commands/port.md`. Treat any user-specified area as the focus; otherwise work through the remaining port plan until the code port and checks are complete.

Keep `docs/PORT_26_3.md` current after each porting session. Preserve the released 26.2 behavior. Autonomous client tests are allowed; use separate run directories and local test worlds. Verify OpenGL and Vulkan separately through F3 or runtime device information, and distinguish smoke coverage from complete feature verification.
