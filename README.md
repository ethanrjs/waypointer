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

Imports waypoints from basically every other waypoint mod (Skytils, Skyblocker, SkyHanni, Odin, ColeWeight, Soopy, Firmament, SkySoft) and exports to most of them too.

## Community routes

The 'Community' button next to the route search opens the catalog of routes
other players published. Publish your own routes with the `Publish` button in the route editor.



## Skyblocker structure sharing

This mod interoperates with the Skyblocker API and has safeguards to prevent abuse and spam. If you are on the Skyblocker team and want me to shut off access to the Skyblocker web socket for users, please create an issue. I can disable it immediately, remotely.

## Requirements

- Minecraft 26.2 -> 26.3
- Java 25+
- Fabric Loader 0.18.4+
- [Fabric API](https://modrinth.com/mod/fabric-api):
  - Minecraft 26.2: 0.152.1+26.2 or newer
  - Minecraft 26.3: 0.162.0+26.3 or newer
- [Hypixel Mod API](https://modrinth.com/mod/hypixel-mod-api) 1.0.2+

## Building

Supported Minecraft versions live in `gradle/minecraft-targets.json`. The first entry is the default target.

```sh
./gradlew build                            # default target
./gradlew build -Pminecraft_version=26.3   # one other target
./gradlew buildAllTargets                  # every target, one after another
```

Each non-default target builds into `build/mc<version>/` so targets do not overwrite each other's jars or reports.
`buildAllTargets` runs the full test suite on the default target and only the tests that touch client or
version-specific code on the others (`-PtestScope=target`).

For targets that use the renderpearl render API (26.3), the client, test and gametest sources are compiled from a
copy under `build/mc<version>/generated/relocated-sources/` with the moved `com.mojang.blaze3d` packages rewritten.
The copy keeps every line in place, so a compiler error at `build/mc26.3/generated/relocated-sources/client/X.java:120`
is line 120 of `src/client/java/X.java`. Its shaders and access widener are generated the same way from the
`src/main/resources` copies. Code only one version needs lives in `src/client-<version>`, `src/test-<version>` and
`src/gametest-<version>`.

Dependencies are checked against the SHA-256 sums in `gradle/verification-metadata.xml`. After changing a
dependency or a target, refresh it on both targets (the `-PshaderPack` zip only pulls in the shader-test mods):

```sh
./gradlew --write-verification-metadata sha256 build compileGametestJava resolveAllDependencies -PshaderPack=<any.zip>
./gradlew --write-verification-metadata sha256 build compileGametestJava resolveAllDependencies -PshaderPack=<any.zip> \
  -Pminecraft_version=26.3 -PtestScope=target
```

The Minecraft jars Loom builds locally (`net.minecraft:minecraft-*`) and IDE sources and javadoc jars are trusted
without sums.

## License

[GNU General Public License v3.0](https://www.gnu.org/licenses/gpl-3.0.html) (`GPL-3.0-only`) — use, modify, and distribute the mod, including commercially, under GPLv3's terms. See `LICENSE` for the full text.
