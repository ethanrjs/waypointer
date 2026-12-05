# Third-Party Notices

## Brotli Java decoder

Waypointer embeds `org.brotli:dec:0.1.2` to import current Skytils V2 waypoint
shares.

- Project: https://github.com/google/brotli
- License: MIT License

Copyright (c) 2009, 2010, 2013-2016 by the Brotli Authors.

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in
all copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
THE SOFTWARE.

## Skyblocker dungeon coordinate algorithms

Parts of `DungeonMapMath` and the dungeon `Direction` model are adapted from
Skyblocker's dungeon room mapping and coordinate-transform algorithms.

- Project: https://github.com/SkyblockerMod/Skyblocker
- Source files:
  - `src/main/java/de/hysky/skyblocker/skyblock/dungeon/secrets/Room.java`
  - `src/main/java/de/hysky/skyblocker/skyblock/dungeon/DungeonMapUtils.java`
- License: GNU Lesser General Public License v3.0
- License text: https://github.com/SkyblockerMod/Skyblocker/blob/master/LICENSE

The adapted portions remain available under the GNU Lesser General Public
License v3.0. Waypointer's changes include representing coordinates with Java
primitive arrays, adding explicit bounds and failure handling, and separating
map-grid detection from room-local waypoint projection. The complete modified
source is distributed in this repository.

## Odin room detection data and algorithm

Waypointer bundles converted Catacombs room core hashes and per-room
metadata (secret, crypt, and trapped-chest counts) from Odin and ports
Odin-compatible dungeon room grid/core detection behavior for named dungeon
room detection.

- Project: https://github.com/odtheking/Odin
- Room data source commit: `cb333da402dfbea10cc0f06422646f334dace5bb`
- Room data source file: `src/main/resources/assets/odin/rooms.json`
- Algorithm source commit: `57c4fa5d7d92a67bda440aedcb45010dafae89c7`
- Algorithm source file: `src/main/kotlin/com/odtheking/odin/utils/skyblock/dungeon/ScanUtils.kt`
- License: BSD 3-Clause License

BSD 3-Clause License

Copyright (c) 2025, odtheking

Redistribution and use in source and binary forms, with or without
modification, are permitted provided that the following conditions are met:

1. Redistributions of source code must retain the above copyright notice, this
   list of conditions and the following disclaimer.

2. Redistributions in binary form must reproduce the above copyright notice,
   this list of conditions and the following disclaimer in the documentation
   and/or other materials provided with the distribution.

3. Neither the name of the copyright holder nor the names of its contributors
   may be used to endorse or promote products derived from this software
   without specific prior written permission.

THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS"
AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE
IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE
DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE
FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL
DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR
SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER
CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY,
OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE
OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.

## SecretRoutes room-name/core mapping data

Waypointer bundles a reduced table of SecretRoutes room names and core hashes
to match SecretRoutes imports to the Odin-lineage room catalog without relying
on room-name guesses. No SecretRoutes route packs are bundled.

- Project: https://github.com/yourboykyle/SecretRoutes
- Source commit: `a6a88c831206df5c16ec49d416c9d7e6b5a533e0`
- Source file: `src/main/resources/assets/secretroutesmod/rooms.json`
- License: GNU General Public License v3.0
- License text: https://github.com/yourboykyle/SecretRoutes/blob/a6a88c831206df5c16ec49d416c9d7e6b5a533e0/LICENSE

## Crystal Hollows detection and Wishing Compass solver

The wishing compass particle heuristics, target-filter constants, and zone
boxes are adapted from NotEnoughUpdates.

- Project: https://github.com/NotEnoughUpdates/NotEnoughUpdates
- Source file: `src/main/java/io/github/moulberry/notenoughupdates/miscfeatures/CrystalWishingCompassSolver.java`
- License: GNU Lesser General Public License v3.0

The Keeper offsets for the Mines of Divan centre and the sidebar/lobby approach
follow Skytils 1.x.

- Project: https://github.com/Skytils/SkytilsMod
- Source file: `features/impl/mining/CHWaypoints.kt`
- License: GNU Affero General Public License v3.0

Waypointer is GPL-3.0-only.

## Metal Detector chest positions

The Mines of Divan chest coordinates were cross-checked against Skyblocker's
MetalDetector.java. The distance filter is independently implemented.

- Project: https://github.com/SkyblockerMod/Skyblocker
- Source file: `src/main/java/de/hysky/skyblocker/skyblock/dwarven/MetalDetector.java`
- License: GNU Lesser General Public License v3.0

## Gradle wrapper startup scripts

`gradlew` and `gradlew.bat` are distributed under the Apache License, Version 2.0.
Their explanatory comments have been removed.

Copyright © 2015-2021 the original authors.
Copyright 2015 the original author or authors.

Licensed under the Apache License, Version 2.0 (the "License");
you may not use these files except in compliance with the License.
You may obtain a copy of the License at

https://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License.

## SkyHanni-REPO frozen corpse locations

`src/main/resources/assets/waypointer/mineshaft/frozen_corpses.json` is the
`constants/FrozenCorpses.json` list of Glacite Mineshaft corpse spawn spots
from SkyHanni-REPO.

- Project: https://github.com/SkyHanniStudios/SkyHanni-REPO
- License: MIT License

Copyright (c) 2022 hannibal2

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
