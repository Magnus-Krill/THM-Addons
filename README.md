<!--
  This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
  Copyright (c) THM Addons contributors. Credit the devs, keep the link.
  By using this code you agree to the license terms and to keep your repo public.
-->

# THM Addons for Meteor Client

A Meteor Client addon for highway automation, travel, PvP, and quality-of-life HUDs.

This branch (`26.2`) is the Minecraft 26.2 port. It builds and passes automated tests, but still needs in-game checks on OpenGL and Vulkan before release ([port status](docs/PORT_26_2.md)). The released 1.21.11 code lives on the [`1.21.11` branch](https://github.com/Magnus-Krill/THM-Addons/tree/1.21.11).

## Features

- Highway building, digging, monitoring and reconnect recovery, with HUD widgets.
- PvP modules in their own THM PVP category.
- Utility modules for inventory, rendering, AFK safety and performance.
- Optional Discord webhooks and Rich Presence.

See the [full feature list](docs/FEATURES.md).

## Requirements

| Component | Version |
| --- | --- |
| Minecraft | `26.2` |
| Java | `25` |
| Fabric Loader | `0.20.1` |
| Fabric API | `0.161.0+26.2` |
| Meteor Client | `26.2-SNAPSHOT` |
| Meteor Baritone | `26.2-SNAPSHOT` |

## Installation

Put the jar in your `mods` folder next to Meteor Client, Fabric API and Baritone, then start Minecraft with Fabric.

## Building

```bash
./gradlew build
```

The jar lands in `build/libs`. Shader checks also need `glslangValidator` (`glslang` on Arch, `glslang-tools` on Ubuntu); without it, local builds skip them.

## Documentation

- [Highway settings](docs/highway-settings.md)
- [Highway restock states](docs/highway-restock-states.md)
- [Better Baritone Build](docs/baritone-build.md)
- [Running tests in IntelliJ](docs/running-tests-intellij.md)

## Contributing

Issues and pull requests are welcome. Join the [Discord](https://discord.gg/thm) for questions.

## License

[GPL-3.0](LICENSE).

## Credits

Thanks to Stainless and BepHax.
