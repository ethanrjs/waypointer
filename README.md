# Waypointer
Fabric mod for Hypixel Skyblock that aims to be the best possible waypoint manager.
<img width="2560" height="1369" alt="2026-11-15_02 21 56" src="https://github.com/user-attachments/assets/3e9e5119-6e8b-4f70-9dd8-030f452afd15" />

## Features

- Automatic loading waypoints
- Per-zone waypoints
- Mineshaft waypoints
- Dungeon rooms support
- Crystal Hollows structure detection (with sharing)
- In-Game Route Browser
- Subwaypoints
- Waypoint Painting
- Keybindings
- Waypoint skipping
- Wishing Compass solver
- Customizable waypoint visuals
- Works with shaders
- ...and so much more!

Supports ALL waypoint mods! (i think)

## Community routes

The 'Community' button next to the route search opens the catalog of routes
other players published. Publish your own routes with the `Publish` button in the route editor.



## Skyblocker structure sharing

This mod interoperates with the Skyblocker API and has safeguards to prevent abuse and spam. If you are on the Skyblocker team and want me to shut off access to the Skyblocker web socket for users, please create an issue. I can disable it immediately, remotely.

## Requirements

- Minecraft 26.1.x -> 26.3
- Java 25+
- Fabric Loader 0.19.3+
- [Fabric API](https://modrinth.com/mod/fabric-api):
  - Minecraft 26.1.x: a compatible 26.1.x release (the build target uses 0.154.2+26.1.2)
  - Minecraft 26.2: 0.154.2+26.2 or newer compatible 26.2 release
  - Minecraft 26.3: 0.162.0+26.3 or newer compatible 26.3 release
- [Hypixel Mod API](https://modrinth.com/mod/hypixel-mod-api) 1.0.2+

Building
```powersh
./gradlew buildAllTargets
```

## API
See [API.md](API.md) for more details and examples.

## License

[GNU General Public License v3.0](https://www.gnu.org/licenses/gpl-3.0.html) (`GPL-3.0-only`) — use, modify, and distribute the mod, including commercially, under GPLv3's terms. See `LICENSE` for the full text.
