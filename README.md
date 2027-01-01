<!--
  This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
  Copyright (c) THM Addons contributors. Credit the devs, keep the link.
  By using this code you agree to the license terms and to keep your repo public.
-->

# THM Addons for Meteor Client

A Meteor Client addon for highway automation, travel, PvP, and quality-of-life HUDs

## Features

- Highway building, digging, monitoring and reconnect recovery, with HUD widgets.
- PvP modules in their own THM PVP category.
- Utility modules for inventory, rendering, AFK safety and performance.
- Optional Discord webhooks and Rich Presence.

See the [full feature list](docs/FEATURES.md).

## Requirements

| Component | Version |
| --- | --- |
| Minecraft | `26.3` |
| Java | `25` |
| Fabric Loader | `0.20.1` |
| Fabric API | `0.170.0+26.3` |
| Meteor Client | `26.3-SNAPSHOT` |
| Meteor Baritone | `26.3-SNAPSHOT` |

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

Thanks to Stainless, BepHax and more addons.

[Vortex7171](https://github.com/Vortex7171) contributed the shulker recovery, quick reconnects and updater startup fix.
