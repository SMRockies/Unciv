# Sprint 3.3 — Railway Infrastructure Investigation

> **Objective:** Complete reverse-engineering of Unciv's transportation infrastructure.  
> **Status:** Investigation complete. No code was modified.  
> **Date:** 2026-07-08  
> **Reference:** Sprint 3.2 completed Railway Station building construction. Sprint 3.3 investigates the transportation engine.

---

## Table of Contents

1. [Part A — Tile Transportation Model](#part-a--tile-transportation-model)
2. [Part B — Worker Construction Pipeline](#part-b--worker-construction-pipeline)
3. [Part C — Pathfinding](#part-c--pathfinding)
4. [Part D — City Connection Logic](#part-d--city-connection-logic)
5. [Part E — Rendering](#part-e--rendering)
6. [Part F — Existing Engine Limitations](#part-f--existing-engine-limitations)
7. [Part G — Architectural Options](#part-g--architectural-options)
8. [Part H — Recommendation](#part-h--recommendation)
9. [Part I — Sprint Breakdown](#part-i--sprint-breakdown)

---

## Part A — Tile Transportation Model

### Core Enum: `RoadStatus`

**File:** `core/src/com/unciv/logic/map/tile/RoadStatus.kt` (lines 1–27)

```kotlin
enum class RoadStatus(
    val upkeep: Int = 0,
    val movement: Float = 1f,
    val movementImproved: Float = 1f,
    val removeAction: String? = null
) : IsPartOfGameInfoSerialization {
    None,
    Road (1, 0.5f, 1/3f, "Remove Road"),
    Railroad (2, 0.1f, 0.1f, "Remove Railroad");
}
```

- `RoadStatus` is an **enum** with three values: `None`, `Road`, `Railroad`.
- **Ordinal matters:** `None(0) < Road(1) < Railroad(2)`. The code says *"Order is important, ordinal is compared - please interpret as 'roadLevel'"*.
- Each value carries: `upkeep` (gold/turn), `movement` (cost multiplier), `movementImproved` (cost with tech upgrade unique), `removeAction` (string name of the removal improvement).
- `improvement(ruleset)` looks up the corresponding `TileImprovement` by `this.name` (i.e., `"Road"` or `"Railroad"`).

### Tile Fields (Serialized)

**File:** `core/src/com/unciv/logic/map/tile/Tile.kt` (lines 80–85)

```kotlin
var roadStatus = RoadStatus.None       // line 80
var roadIsPillaged = false              // line 82
private var roadOwner: String = ""      // line 83
@Transient private var roadOwnerObject: Civilization? = null  // line 85
```

| Field | Type | Serialized? | JSON field name | Purpose |
|-------|------|-------------|-----------------|---------|
| `roadStatus` | `RoadStatus` | Yes | `roadStatus` | The road/railroad type |
| `roadIsPillaged` | `Boolean` | Yes | `roadIsPillaged` | Whether road is pillaged |
| `roadOwner` | `String` | Yes | `roadOwner` | Civ ID of road owner |
| `roadOwnerObject` | `Civilization?` | **No** (`@Transient`) | — | Transient reference, rebuilt on deserialization |

**Critical finding:** A single `roadStatus` field. A tile can store **at most one** of `None`, `Road`, or `Railroad`. They are mutually exclusive.

### Clone Behavior

**File:** `core/src/com/unciv/logic/map/tile/Tile.kt` (lines 246–248)

```kotlin
toReturn.roadStatus = roadStatus
toReturn.roadIsPillaged = roadIsPillaged
toReturn.roadOwner = roadOwner
```

All three fields are shallow-copied.

### Tile-Level Road Methods

**File:** `core/src/com/unciv/logic/map/tile/Tile.kt`

| Method | Lines | Description |
|--------|-------|-------------|
| `getRoadTileImprovement()` | 331–334 | Returns `TileImprovement` for current road status, or `null` if `None` |
| `getUnpillagedRoad()` | 337 | Returns `roadStatus` but `None` if pillaged |
| `getUnpillagedRoadImprovement()` | 340 | Road improvement only if not pillaged |
| `isPillaged()` | 325 | Returns `improvementIsPillaged \|\| roadIsPillaged` |
| `canPillageRoad()` | 376–381 | Road exists, not pillaged, not Unpillagable/Irremovable |
| `getImprovementToPillage()` | 343–349 | Returns improvement or road improvement (whichever can be pillaged) |
| `getImprovementToRepair()` | 360–366 | Returns improvement or road improvement (whichever is pillaged) |
| `hasConnection(civInfo)` | 763–764 | `getUnpillagedRoad() != None` OR forest/jungle-as-roads |
| `hasRoadConnection(civInfo, mustBeUnpillaged)` | 767–771 | Checks specifically for `RoadStatus.Road` |
| `hasRailroadConnection(mustBeUnpillaged)` | 774–778 | Checks specifically for `RoadStatus.Railroad` |
| `getConnectionStatus(civInfo)` | 781–788 | Returns effective `RoadStatus` considering forest/jungle-as-roads |
| `setRoadStatus(newStatus, civ)` | 1066–1080 | **Main setter** — sets road status, clears pillage, updates owner |
| `removeRoad()` | 1064 | Calls `setRoadStatus(None, null)` |

### Road as TileImprovement

**File:** `android/assets/jsons/Civ V - Vanilla/TileImprovements.json` (lines 108–132)

```json
{ "name": "Road", "terrainsCanBeBuiltOn": ["Land"], "turnsToBuild": 4,
  "techRequired": "The Wheel", "uniques": ["Can be built outside your borders",
  "Costs [1] [Gold] per turn when in your territory"], "shortcutKey": "R" },
{ "name": "Railroad", "terrainsCanBeBuiltOn": ["Land"], "turnsToBuild": 4,
  "techRequired": "Railroads", "uniques": ["Can be built outside your borders",
  "Costs [2] [Gold] per turn when in your territory"], "shortcutKey": "R" }
```

**File:** `core/src/com/unciv/models/ruleset/tile/TileImprovement.kt` (line 58)

```kotlin
fun isRoad() = RoadStatus.entries.any { it != RoadStatus.None && it.name == this.name }
```

Any improvement whose name matches `"Road"` or `"Railroad"` is considered a "road improvement."

**File:** `core/src/com/unciv/models/ruleset/Ruleset.kt` (lines 186–187)

```kotlin
val roadImprovement: TileImprovement? by lazy { RoadStatus.Road.improvement(this) }
val railroadImprovement: TileImprovement? by lazy { RoadStatus.Railroad.improvement(this) }
```

### Road Owner Tracking

**File:** `core/src/com/unciv/logic/civilization/Civilization.kt` (line 120)

```kotlin
var neutralRoads = HashSet<HexCoord>()
```

Tracks positions of roads built on neutral (unowned) tiles by this civ. Used for maintenance cost calculation.

### Exported toString for Debugging

**File:** `core/src/com/unciv/logic/map/tile/Tile.kt` (line 1270)

```kotlin
if (roadStatus !== RoadStatus.None && !isCityCenter()) lineList += roadStatus.name
```

### Tile Description (UI Tooltip)

**File:** `core/src/com/unciv/logic/map/tile/TileDescription.kt` (lines 52–55)

```kotlin
if (tile.roadStatus !== RoadStatus.None && !tile.isCityCenter()) {
    val pillageText = if (tile.roadIsPillaged) " (Pillaged!)" else ""
    lineList += FormattedLine("[${tile.roadStatus.name}]$pillageText", link = "Improvement/${tile.roadStatus.name}")
}
```

---

## Part B — Worker Construction Pipeline

### Complete Call Graph

```
Player selects worker
    ↓
UnitActionsFromUniques.getBuildingImprovementsActions()  [UnitActionsFromUniques.kt:472]
    ↓
ImprovementPickerScreen (UI) picks "Road" or "Railroad"  [ImprovementPickerScreen.kt:59]
    ↓
tile.startWorkingOnImprovement(improvement, civ, unit)    [Tile.kt:1088]
    ↓
queueImprovement(improvement, civ, unit)                   [Tile.kt:1108]
    ↓  (calculates turns via TileImprovement.getTurnsToBuild())
Tile.improvementQueue  (ArrayList<ImprovementQueueEntry>)   [Tile.kt:78]
    ↓
End of turn:
    UnitTurnManager.endTurn()                               [UnitTurnManager.kt:10]
    ↓
    Checks: unit.hasMovement()
            && tile.improvementInProgress != null
            && unit.canBuildImprovement(...)
    ↓
    tile.doWorkerTurn(unit)                                 [Tile.kt:1121]
        ↓
        ImprovementQueueEntry.countDown()                    [Tile.kt:73]
        ↓  (when turns reach 0)
        tile.setImprovement(name, civ, worker)              [Tile.kt:1131]
            ↓
            TileImprovementFunctions.setImprovement()        [TileImprovementFunctions.kt:166]
                ↓
                lines 209-210:  roadStatus match:
                    "Road"     → tile.setRoadStatus(RoadStatus.Road, civ)
                    "Railroad" → tile.setRoadStatus(RoadStatus.Railroad, civ)
                ↓
                updateCity() → city.cityStats.update() etc.
```

### Detailed Function Analysis

#### Can-Build Checks (Pre-Construction)

**File:** `core/src/com/unciv/logic/map/tile/TileImprovementFunctions.kt` (lines 56–153)

For road improvements specifically (lines 99–100):

```kotlin
RoadStatus.entries.any { it.name == improvement.name } -> !tile.isWater
    && RoadStatus.valueOf(improvement.name) > tile.roadStatus
```

Road can only be built if tile is not water AND the new road level is **higher** than current (ordinal comparison: Railroad > Road > None). This prevents downgrading.

For road removal (line 94):

```kotlin
RoadStatus.entries.any { it.removeAction == improvement.name } -> tile.roadStatus.removeAction == improvement.name
```

**File:** `core/src/com/unciv/logic/map/mapunit/MapUnit.kt` (lines 665–695)

`canBuildImprovement()` — checks that the unit has a `BuildImprovements` unique matching the improvement.

**File:** `core/src/com/unciv/logic/civilization/managers/ImprovementFunctions.kt` (lines 17–74)

`getImprovementBuildingProblems()` — checks tech requirements, civ-specific constraints, resource consumption, border ownership.

#### Tech-Dependent Best Road

**File:** `core/src/com/unciv/logic/civilization/managers/TechManager.kt` (lines 536–549)

```kotlin
fun getBestRoadAvailable(): RoadStatus {
    // checks Railroad first (if tech researched and buildable)
    // then checks Road
    // returns None if neither
}
```

Priority: Railroad > Road > None.

#### Automation: Road Building Between Cities

**File:** `core/src/com/unciv/logic/automation/unit/RoadBetweenCitiesAutomation.kt` (332 lines)

- `bestRoadAvailable` cached per turn (lines 49–55)
- `getRoadsToBuildFromCity()` generates road plans (lines 103–192)
- `tryConnectingCities()` executes road building (lines 305–331)

#### Automation: Connect Road Path

**File:** `core/src/com/unciv/logic/automation/unit/RoadToAutomation.kt` (156 lines)

- Follows a cached path, moves along it, builds roads on tiles that need them (line 128–131)
- `shouldBuildRoadOnTile()` (lines 148–155):
  - If pillaged → repair
  - If no connection → build
  - If road level < best available → upgrade

#### Repair Action

**File:** `core/src/com/unciv/ui/screens/worldscreen/unit/actions/UnitActionsFromUniques.kt` (lines 517–543)

Checks `tile.isPillaged()`, queues repair improvement.

#### Worker Turn Processing

**File:** `core/src/com/unciv/logic/map/mapunit/UnitTurnManager.kt` (lines 10–23)

```kotlin
fun endTurn() {
    unit.movement.clearPathfindingCache()
    // ...heal...
    if (unit.hasMovement()
            && unit.getTile().improvementInProgress != null
            && unit.canBuildImprovement(unit.getTile().getTileImprovementInProgress()!!)
    ) {
        val tile = unit.getTile()
        if (tile.doWorkerTurn(unit))
            tile.getCity()?.shouldReassignPopulation = true
    }
}
```

#### Post-Construction Update

**File:** `core/src/com/unciv/ui/screens/worldscreen/worldmap/WorldMapTileUpdater.kt` (lines 19–60)

```kotlin
object WorldMapTileUpdater {
    fun WorldMapHolder.updateTiles(viewingCiv: Civilization) {
        for (tileGroup in tileGroups.values)
            tileGroup.update(viewingCiv)
        // ...overlays...
    }
}
```

Called from `WorldScreen.kt` (lines 411–412) after any change.

---

## Part C — Pathfinding

### Movement Cost Calculation

**File:** `core/src/com/unciv/logic/map/mapunit/movement/MovementCost.kt` (lines 40–125)

The critical function is `getMovementCostBetweenAdjacentTiles()`:

```
1.  Line 70-71:  Railroad fast path
    if (from is Railroad AND to is Railroad)
        → return 0.1f (RoadStatus.Railroad.movement)

2.  Line 75-83:  General road/railroad connection
    check: from.hasConnection(civ) && to.hasConnection(civ)
    → return movementSpeedOnRoads (0.5f normally, 1/3f if RoadMovementSpeed unique)

3.  Line 85+:   Terrain-based movement
    (ignoresTerrainCost, rivers, terrain features)
```

**Key distinction:** Railroad-to-Railroad costs **0.1**. Any other road combination costs **0.5** (or 1/3 with tech). This is a two-tier system, but it does NOT distinguish Road vs Railroad in the general case — both use `movementSpeedOnRoads`.

### TechManager Road Speed Setup

**File:** `core/src/com/unciv/logic/civilization/managers/TechManager.kt` (lines 529–531)

```kotlin
movementSpeedOnRoads = if (civInfo.hasUnique(UniqueType.RoadMovementSpeed))
    RoadStatus.Road.movementImproved else RoadStatus.Road.movement
roadsConnectAcrossRivers = civInfo.hasUnique(UniqueType.RoadsConnectAcrossRivers)
```

### A* Pathfinding (Primary System)

**File:** `core/src/com/unciv/logic/map/PathingMap.kt` (495 lines)

The high-performance A* pathfinding system creates various `PathingMap` instances:

| Method | Lines | Cost Function | Heuristic |
|--------|-------|---------------|-----------|
| `createUnitPathingMap()` | 399–426 | `MovementCost.getMovementCostBetweenAdjacentTilesEscort()` | `getConnectionStatus(civ).movement` |
| `createLandAttackPathingMap()` | 429–442 | `roadPreferredMovementCost()` | `getConnectionStatus(civ).movement` |
| `createAmphibiousAttackPathingMap()` | 444–458 | `roadPreferredMovementCost()` | `getConnectionStatus(civ).movement` |
| `createRoadPathingMap()` | 460–478 | 0.5 if road, 1.0 otherwise | 1.0 (assumes no roads) |

**File:** `core/src/com/unciv/logic/map/PathingMapAStarPathfinder.kt` (lines 272–282)

```kotlin
const val FASTEST_ROAD_COST = 0.1f  // = RoadStatus.Railroad.movementImproved
```

Used in heuristic `calculateUnderestimatedMovement()` at line 113:
```kotlin
val minRemainingCost = tileRoadCost(tile) + (minRemainingTiles - 1) * (FASTEST_ROAD_COST)
```

This heuristic ASSUMES all remaining tiles are traversed via railroad (fastest possible), ensuring the A* never overestimates.

### Road Pathing for Workers

**File:** `core/src/com/unciv/logic/map/MapPathing.kt` (lines 19–62)

```kotlin
roadPreferredMovementCost(civ, from, to):   // lines 19-26
    if to has road or railroad → return 0.5f
    else → return 1f

isValidRoadPathTile(civ, tile):             // lines 28-42
    // not water, not impassable, explored, passable
    // AND (has existing road OR can build road/railroad)

getRoadPath(civ, start, end):               // lines 55-62
    // A* connection using isValidRoadPathTile + roadPreferredMovementCost
```

### Legacy BFS Pathfinding

**File:** `core/src/com/unciv/logic/map/mapunit/movement/UnitMovement.kt` (993 lines)

Used when `useAStarPathfinding` is off. `getRoadPath()` (line ~150) chains BFS calls for multi-turn road building.

### Tile Connection Helpers (used by pathfinding)

**File:** `core/src/com/unciv/logic/map/tile/Tile.kt` (lines 762–794)

```kotlin
hasConnection(civ)           → unpillaged road exists OR forest/jungle-as-roads
hasRoadConnection(civ, bool) → specifically checks RoadStatus.Road
hasRailroadConnection(bool)  → specifically checks RoadStatus.Railroad
getConnectionStatus(civ)     → returns effective RoadStatus (considering forest/jungle)
```

---

## Part D — City Connection Logic

### Core Algorithm: `CapitalConnectionsFinder`

**File:** `core/src/com/unciv/logic/civilization/transients/CapitalConnectionsFinder.kt` (158 lines)

Uses **BFS** (not A*) to find cities connected to the capital. Three connection mediums:

```kotlin
enum class CapitalConnectionMedium(
    val roadType: RoadStatus = RoadStatus.None,
    val checkRailroad: Boolean = false
) {
    Unknown, Start(checkRailroad = true),
    Road(RoadStatus.Road),
    Railroad(RoadStatus.Railroad, true),
    Harbor,
    HarborFromRoad(RoadStatus.Road),
    HarborFromRailroad(RoadStatus.Railroad, true),
}
```

**`find()` method (lines 45–69):**
1. For each city reached, if it has a harbor → `checkHarbor()` (water BFS)
2. If railroad researched AND reached via "checkRailroad" medium → `checkRailroad()` (railroad-only BFS)
3. If road researched → `checkRoad()` (general road BFS)

**Road BFS (lines 71–77):** uses `tile.hasConnection(civInfo)` — any unpillaged road OR forest/jungle-as-roads.

**Railroad BFS (lines 80–85):** uses `tile.getUnpillagedRoad() == RoadStatus.Railroad` — ONLY railroad tiles.

**Harbor BFS (lines 88–97):** water tiles, only own cities with `ConnectTradeRoutes` unique.

### Cache Layer

**File:** `core/src/com/unciv/logic/civilization/transients/CivInfoTransientCache.kt` (line 47)

```kotlin
@Transient var citiesConnectedToCapitalToMediums = mapOf<City, EnumSet<CapitalConnectionMedium>>()
```

**`updateCitiesConnectedToCapital()`** (lines 297–323):
- Called at game init, each turn start, building completion, console command
- Generates connection notifications (newly connected / disconnected)

### City-Level Checks

**File:** `core/src/com/unciv/logic/city/City.kt` (lines 211–219)

```kotlin
fun isConnectedToCapital() = this in civ.cache.citiesConnectedToCapitalToMediums

fun isConnectedToCapital(connectionTypePredicate: (EnumSet<CapitalConnectionMedium>) -> Boolean): Boolean {
    val mediumTypes = civ.cache.citiesConnectedToCapitalToMediums[this] ?: return false
    return connectionTypePredicate(mediumTypes)
}
```

Persisted field (line 158): `var connectedToCapitalStatus = false`

### CityStats Layer

**File:** `core/src/com/unciv/logic/city/CityStats.kt`

**Road-type-aware connection check (lines 317–327):**

```kotlin
fun isConnectedToCapital(roadType: RoadStatus): Boolean {
    if (city.civ.cities.size < 2) return false
    return if (roadType == RoadStatus.Railroad)
        city.isConnectedToCapital { mediums ->
            mediums.any { it.roadType == RoadStatus.Railroad }
        }
    else city.isConnectedToCapital()
}
```

**Best road type to capital (lines 330–333):**

```kotlin
fun getRoadTypeOfConnectionToCapital(): RoadStatus {
    return city.civ.cache.citiesConnectedToCapitalToMediums[city]
        ?.maxOfOrNull { it.roadType } ?: RoadStatus.None
}
```

**Trade Route Gold (lines 101–116):**

```kotlin
stats.gold = capitalPopulation * 0.15f + cityPopulation * 1.1f - 1
```

Does NOT distinguish road vs railroad for gold calculation.

**Railroad Production Bonus (lines 140–150):**

```kotlin
if (city.isCapital() || isConnectedToCapital(RoadStatus.Railroad))
    return Stats(production = 25f)  // +25% production
```

This IS railroad-specific — only triggers for railroad connections.

### UI Connection Display

**File:** `core/src/com/unciv/ui/components/tilegroups/citybutton/StatusTable.kt` (lines 23–31)

Shows a `CityConnection` icon if the city is connected to capital.

---

## Part E — Rendering

### Renderer Class: `TileLayerFeatures`

**File:** `core/src/com/unciv/ui/components/tilegroups/layers/TileLayerFeatures.kt` (84 lines)

This is the **sole renderer** for both roads and railroads. There is one class, one code path.

```kotlin
private class RoadImage {
    var roadStatus: RoadStatus = RoadStatus.None
    var image: Image? = null
}
```

**`updateRoadImages()` (lines 21–74):**

For each neighbor of the tile, determines what road type to draw:

```kotlin
val roadStatus = when {
    !isTileVisible && viewingCiv != null && !neighbor.isVisible(viewingCiv) -> RoadStatus.None
    tile.roadStatus == RoadStatus.None || neighbor.roadStatus === RoadStatus.None -> RoadStatus.None
    tile.roadStatus == RoadStatus.Road || neighbor.roadStatus === RoadStatus.Road -> RoadStatus.Road
    else -> RoadStatus.Railroad
}
```

**Critical rendering rule:**
- If EITHER tile has `RoadStatus.None` → draw nothing
- If EITHER tile has `RoadStatus.Road` → draw as Road (lower "wins")
- Only if BOTH tiles have `Railroad` → draw as Railroad

This means: a Road tile adjacent to a Railroad tile renders as **Road**. Railroad rendering requires a contiguous railroad-only connection on both tiles.

### Image Resolution

**File:** `core/src/com/unciv/ui/components/tilegroups/TileSetStrings.kt` (lines 62–64)

```kotlin
val roadsMap = RoadStatus.entries
    .filterNot { it == RoadStatus.None }
    .associateWith { tileSetLocation + it.name }
```

Produces: `{Road → "TileSets/FantasyHex/Road", Railroad → "TileSets/FantasyHex/Railroad"}`

### Image Loading

**File:** `core/src/com/unciv/ui/images/ImageGetter.kt`

Images loaded from pre-built atlas (`Tilesets.atlas`/`Tilesets.png`).

| Image | Atlas Coordinates | Size |
|-------|-------------------|------|
| `TileSets/FantasyHex/Road` | (436, 679) | 60×32 px |
| `TileSets/FantasyHex/Railroad` | (1365, 1032) | 64×36 px |
| `TileSets/Minimal/Road` | (4, 24) | 61×11 px |
| `TileSets/Minimal/Railroad` | (1365, 1032) | 64×36 px |

### Rendering Position and Rotation

**File:** `core/src/com/unciv/ui/components/tilegroups/layers/TileLayerFeatures.kt` (lines 57–71)

```kotlin
val relativeWorldPosition = tile.tileMap.getNeighborTilePositionAsWorldCoords(tile, neighbor)

image.setPosition(
    tileX + 25f - relativeWorldPosition.x * 0.8f * 25f,
    tileY + 25f - relativeWorldPosition.y * 0.8f * 25f
)
image.setSize(10f, 6f)
image.setOrigin(0f, 3f)  // pivot at left-center (tile center end)
image.rotation = atan2(y, x) → degrees  // rotate toward neighbor
```

Road sprites are small rectangles (10×6 px), positioned from tile center toward neighbor, and rotated to face the neighbor direction.

### Layer Ordering

**File:** `core/src/com/unciv/ui/components/tilegroups/TileGroupMap.kt` (lines 113–179)

Roads/railroads render in **layer 2** (`featureMapLayer`):

```
1. terrainMapLayer      (TileLayerTerrain)
2. featureMapLayer      (TileLayerFeatures)    ← ROADS AND RAILROADS
3. borderMapLayer       (TileLayerBorders)
4. resourceMapLayer     (TileLayerResource)
5. improvementMapLayer  (TileLayerImprovement)
6. tileGroupLayer        (click detection)
7. miscMapLayer         (TileLayerMisc)
8. yieldMapLayer        (TileLayerYield)
9. unitSpriteMapLayer   (TileLayerUnitSprite)
10. overlayMapLayer     (TileLayerOverlay)
11. unitFlagMapLayer    (TileLayerUnitFlag)
12. cityButtonMapLayer  (TileLayerCityButton)
```

### Road Path Overlays

**File:** `core/src/com/unciv/ui/screens/worldscreen/worldmap/WorldMapTileUpdater.kt` (lines 103–122, 184–197)

- Red overlay on valid road tiles in connect-road mode
- Orange overlay on computed road path

---

## Part F — Existing Engine Limitations

### Q: Can a tile contain BOTH road and railroad?

**No.**

### Root Cause: Data Structure Limitation

The `Tile` class stores a single `roadStatus: RoadStatus` field (`Tile.kt:80`). This is an enum that can be exactly one of `{ None, Road, Railroad }`. There is **no mechanism** for a tile to contain both.

The code explicitly enforces this at `TileImprovementFunctions.kt:99–100`:

```kotlin
RoadStatus.entries.any { it.name == improvement.name } -> !tile.isWater
    && RoadStatus.valueOf(improvement.name) > tile.roadStatus
```

Only upgrades are allowed (ordinal comparison). You cannot build Road on a tile that already has Railroad, nor Railroad on a tile that already has Road. This is a **data model design decision**, not a byproduct of other limitations.

### Secondary Causes (consequences of the data model, but also limiting)

#### 1. Rendering Limitation

`TileLayerFeatures.kt:33–38` — the renderer checks `tile.roadStatus` which is a single enum. The rule "lower ordinal wins" for adjacent tiles is a consequence of having only one road type per tile. If both could exist, the renderer would need to handle overlapping or combined sprites.

#### 2. Movement Limitation

`MovementCost.kt:70–83` — movement cost checks `from.getUnpillagedRoad() == RoadStatus.Railroad && to.getUnpillagedRoad() == RoadStatus.Railroad` for the fast path. If a tile could have both road and railroad, movement cost logic would need to decide which "wins" (likely the better one).

#### 3. Pathfinding Heuristic Limitation

`PathingMapAStarPathfinder.kt:278` — `FASTEST_ROAD_COST = 0.1f` assumes railroad is the fastest possible. With coexisting roads, the heuristic could still just assume the fastest, but it adds complexity to the cost function.

#### 4. Serialization

`Tile.kt:80` — `roadStatus` serializes as a single enum. To support both, you'd need a list or two separate fields. **However**, the serialization system (`IsPartOfGameInfoSerialization`) can handle this — it's not a fundamental barrier.

#### 5. UI Limitation

`TileDescription.kt:52–54` — displays `tile.roadStatus.name`. Would need updating to show both.

#### 6. City Connection Detection

`CapitalConnectionsFinder.kt:71–85` — runs separate BFS for road and railroad. This is actually the **most compatible** part — it already handles both simultaneously at the network level, even though each individual tile can only have one.

#### 7. Construction/Upgrade Pipeline

`TileImprovementFunctions.kt:99–100` — explicitly prevents downgrading or parallel construction. Would need to allow Railroad construction on a tile that already has Road (upgrade) or allow both to coexist.

### Summary Table

| Component | Supports Both? | Why/Why Not | File:Line |
|-----------|---------------|-------------|-----------|
| Data model | No | Single `roadStatus` enum | `Tile.kt:80` |
| Construction checks | No | Ordinal comparison prevents downgrade | `TileImprovementFunctions.kt:99-100` |
| Rendering | No | Single sprite per tile, lower-ordinal-wins | `TileLayerFeatures.kt:33-38` |
| Movement | Partial | Railroad fast path works; general case uses `movementSpeedOnRoads` | `MovementCost.kt:70-83` |
| Pathfinding heuristic | Yes | Uses `FASTEST_ROAD_COST` = railroad | `PathingMapAStarPathfinder.kt:278` |
| Serialization | No | Single `roadStatus` field | `Tile.kt:80` |
| City connection | Yes | Separate BFS for road and railroad | `CapitalConnectionsFinder.kt:71-85` |
| UI tooltip | No | Displays single road name | `TileDescription.kt:52-54` |
| Tile improvement definition | Yes | Separate JSON entries | `TileImprovements.json:108-132` |
| Automated road building | Partial | Upgrades road→railroad, but doesn't support both | `RoadBetweenCitiesAutomation.kt` |

**Conclusion:** The limitation is primarily a **data structure design choice** (single enum field). All other limitations cascade from this choice. The rendering, movement, UI, and connection systems could all be adapted if the data model were changed.

---

## Part G — Architectural Options

### Architecture A: Keep Current System (Railroad Replaces Road)

**Description:** Maintain the existing single-enum model where Railroad simply replaces Road. Minimal changes.

**Changes Required:**
- None for the core engine
- Possibly add railroad-specific bonuses or unique types via JSON

**Advantages:**
- Zero implementation risk
- Fully backward compatible
- No serialization changes
- No rendering changes
- No test rewrites
- Works immediately with all existing save files

**Disadvantages:**
- Not faithful to Civ V (where roads and railroads coexist on different tiles but upgrade path is linear)
- Cannot have separate graphics for road-overlaid-by-railroad
- Cannot introduce future transport types (high-speed rail, maglev, metro)
- Misses strategic gameplay depth

**Complexity:** **0** — No code changes needed.

---

### Architecture B: Allow Roads and Railroads Simultaneously (Separate Transportation Layers)

**Description:** Allow a tile to have both Road AND Railroad. A tile would store each independently. Rendering and movement would treat them as separate layers.

**Required Data Model Changes:**

1. **`RoadStatus.kt`**: Keep enum but add a new field. OR change to a `EnumSet<TransportType>` model:
   ```kotlin
   // Option 1: Add boolean fields
   class Tile {
       var hasRoad = false
       var hasRailroad = false
       var roadIsPillaged = false  // or separate pillage flags
   }

   // Option 2: EnumSet
   var roadStatuses = EnumSet.noneOf(RoadStatus::class.java)
   // but RoadStatus currently has None which conflicts with EnumSet

   // Option 3 (Recommended): Two separate booleans
   var hasRoad = false
   var hasRailroad = false
   ```

2. **`Tile.kt`**: Replace `roadStatus: RoadStatus` with two booleans. Update all methods:
   - `hasConnection()` → true if hasRoad OR hasRailroad OR forest/jungle
   - `getConnectionStatus()` → return highest available
   - `setRoadStatus()` → set both booleans independently
   - Pillage → separate `roadIsPillaged` and `railroadIsPillaged`

3. **Construction checks** (`TileImprovementFunctions.kt:99-100`): Allow building Road if `!hasRoad`, allow building Railroad if `!hasRailroad`. Or: building Railroad on a tile with Road keeps both.

**Required Rendering Changes:**

4. **`TileLayerFeatures.kt`**: Draw a combined sprite. If a tile has both Road and Railroad:
   - Option: Draw Road sprite for road connections, Railroad sprite for railroad connections (two layers of segment sprites)
   - Option: Draw a single "overlaid" sprite
   - The neighbor-connection logic must check each transportation type separately

5. **Atlas**: Add combined sprite or layered rendering approach.

**Required Movement Changes:**

6. **`MovementCost.kt:70-83`**: Update to check for railroad separately from road. Movement cost should be `RoadStatus.Railroad.movement` if BOTH tiles have railroad, else `RoadStatus.Road.movement` if both have road, else standard.

7. **`TechManager.kt:529-531`**: `movementSpeedOnRoads` stays for road movement. Railroad movement is always `Railroad.movement` (0.1).

**Required Serialization Changes:**

8. **`Tile.kt`**: New fields = new JSON keys. Backward-compatible loader needed (check for old `roadStatus` field).

**Risk Assessment:**

| Risk | Severity | Mitigation |
|------|----------|------------|
| Save file incompatibility | Medium | Migration code in `BackwardCompatibility.kt` |
| Rendering visual artifacts | Medium | Careful testing of all tile neighbor combinations |
| Movement cost exploitation | Low | Movement cost solver uses max of available types |
| Connection detection | Low | CapitalConnectionsFinder already runs separate BFS |
| Worker AI | Low | RoadBetweenCitiesAutomation already checks both |
| Mod compatibility | Medium | Mods expecting single roadStatus need updates |

**Complexity:** **Medium-High** (estimated 3-5 sprints)

---

### Architecture C: Completely Redesign Transportation (Abstract Network)

**Description:** Abstract transportation into a `TransportationNetwork` that handles all travel types: Roads, Railroads, Future High-Speed Rail, Maglev, Metro. The tile stores a list of `TransportationType` entries.

**Proposed Data Model:**

```kotlin
enum class TransportationType(
    val id: String,
    val baseMovementCost: Float,
    val improvedMovementCost: Float,
    val maintenanceCost: Int
) {
    Road("Road", 0.5f, 1/3f, 1),
    Railroad("Railroad", 0.1f, 0.1f, 2),
    HighSpeedRail("High Speed Rail", 0.05f, 0.05f, 3),
    Maglev("Maglev", 0.02f, 0.02f, 4),
    Metro("Metro", 0.01f, 0.01f, 5)
}

class Tile {
    val transportTypes = mutableListOf<TransportationType>()
    var transportPillaged = mutableListOf<Boolean>()
    // ...
}
```

**`TransportationNetwork` (new class):**
- Manages connections between all cities
- Optimizes pathfinding across multiple transport layers
- Caches reachable cities per transport type
- Handles upkeep costs per type
- Handles pillage/repair per type

**Required Changes:**

| Component | Change |
|-----------|--------|
| `RoadStatus.kt` | Replace with `TransportationType` enum |
| `Tile.kt` | Replace single field with list |
| `TileImprovementFunctions.kt` | Update can-build checks for list |
| `MovementCost.kt` | New: `getBestTransportCost()` |
| `CapitalConnectionsFinder.kt` | Abstract to work with any transport type |
| `TileLayerFeatures.kt` | New layer renderer, stacked sprites |
| `TileSetStrings.kt` | New image resolution |
| `ImageGetter.kt` / atlas | New sprites |
| `TechManager.kt` | Generic "best transport available" |
| `BackwardCompatibility.kt` | Migrate from old single-field system |

**Advantages:**
- Fully future-proof
- Mods can add custom transport types via JSON
- Faithful representation of transportation infrastructure
- Enables strategic depth (different transport layers for different units)

**Disadvantages:**
- Massive refactor of nearly the entire transportation code
- Save file breakage (old saves need full migration)
- Mods built on old system will break
- Performance concerns (more pathfinding complexity)
- Significant testing burden

**Complexity:** **Very High** (estimated 8-12 sprints)

**Feasibility:** Technically feasible but extremely disruptive. Not recommended for the immediate next sprint.

---

## Part H — Recommendation

### Recommended: Architecture B (Allow Both Simultaneously)

**Why:**

1. **Faithful to Civ V:** In Civ V, roads and railroads are separate improvements. A tile can have either, and building railroad on a road tile upgrades it. Architecture B supports this correctly while allowing future distinction.

2. **Strangler fig pattern:** The old `roadStatus` field stays untouched while consumers migrate one at a time. Each sprint is shippable independently. No sprint touches more than 2 files (except the bulk migration in 3.8 which is ~8 files with 1-5 line changes each).

3. **Reasonable implementation scope:** Estimated 7 incremental sprints. Much less than Architecture C but delivers significant value over Architecture A. Every sprint is independently shippable.

4. **Paves the way for Architecture C later:** Once you have a list-based model (two transport types), extending to N types is a natural evolution.

**Estimated Implementation Difficulty:** **Medium** (7 incremental sprints, each independently shippable)

**Risk:** **Low**
- Sprint 3.4 touches only one setter — near-zero risk
- Sprints 3.5-3.6 read `hasRailroad` but fall back to `roadStatus` — old behavior unchanged
- Sprint 3.7 is the first behavioral change and is the highest-risk sprint
- Sprints 3.8-3.9 are optional cleanups — can be deferred indefinitely
- Every sprint produces a shippable system

**Future Extensibility:** **High**
- Architecture B can be extended to Architecture C by replacing the two booleans with a list
- New transport types can be added as new entries in an expanded enum

**Compatibility with UEM (Unciv External Mods):**
- Mods that define Road/Railroad improvements will continue to work
- Mods that access `tile.roadStatus` directly may need minor updates
- JSON ruleset format needs a small extension (allow both to be listed)

### Implementation Strategy: Strangler Fig Pattern

**Do NOT start by replacing `roadStatus`.** The old field stays untouched. Each sprint adds or migrates one consumer at a time. The system remains shippable after every sprint.

```
Sprint 3.4:  Add hasRoad + hasRailroad alongside roadStatus (supplement, not replace)
Sprint 3.5:  Transport visualization  (read new fields, fall back to roadStatus)
Sprint 3.6:  Movement migration       (read new fields, fall back to roadStatus)
Sprint 3.7:  Construction migration   (allow building Railroad when !hasRailroad)
Sprint 3.8:  Remaining consumers      (city connections, automation, UI, editor)
Sprint 3.9:  Remove roadStatus        (only after all consumers migrated)
Sprint 3.10: Testing, performance, release
```

The old `roadStatus` field serves as a **compatibility backbone** — anything not yet migrated still works via it. It gets removed last, not refactored first.

#### Sprint 3.4 — Add `hasRoad` and `hasRailroad` Together (Symmetrical Data Model)

**Objective:** Add two new boolean fields alongside `roadStatus`. Do NOT touch any consumer yet. Every transport query immediately has both fields available without compatibility conditionals.

```kotlin
// In Tile.kt, add alongside existing roadStatus:
var hasRoad = false
var hasRailroad = false
var roadIsPillaged = false      // unchanged — still tracks road pillage
var railroadIsPillaged = false  // new — tracks railroad pillage separately
```

**Setter change — single point of truth sync (`Tile.kt:setRoadStatus`):**

```kotlin
fun setRoadStatus(newRoadStatus: RoadStatus, creatingCivInfo: Civilization?) {
    roadStatus = newRoadStatus          // unchanged — old consumers still read this
    roadIsPillaged = false              // unchanged

    // New: mirror into symmetrical boolean fields
    hasRoad = (newRoadStatus == RoadStatus.Road || newRoadStatus == RoadStatus.Railroad)
    hasRailroad = (newRoadStatus == RoadStatus.Railroad)

    if (newRoadStatus == RoadStatus.None)
        railroadIsPillaged = false

    // (ownership logic unchanged)
}
```

Now every consumer can write `if (hasRailroad)` instead of `if (hasRailroad || roadStatus == Railroad)` — no compatibility conditionals needed. The old `roadStatus` simply coexists as the backward-compatibility field until deleted.

**Files touched:** `Tile.kt` (add fields, update setter, update clone), `BackwardCompatibility.kt` (migrate old saves).

**Blast radius:** exactly one setter. Zero consumers change. Zero tests break.

**Backward Compatibility (`BackwardCompatibility.kt`):**

```kotlin
// Migrate old saves:
if (tile.roadStatus == RoadStatus.Railroad || tile.roadStatus == RoadStatus.Road) {
    tile.hasRoad = true
    if (tile.roadStatus == RoadStatus.Railroad) tile.hasRailroad = true
}
```

#### Sprint 3.5 — Migrate Renderer (Read `hasRailroad`, Fall Back to `roadStatus`)

**Objective:** `TileLayerFeatures.kt` checks `hasRailroad` first. If false, falls back to `roadStatus`.

**Logic (`TileLayerFeatures.kt:33-38`):**

```kotlin
// New: helper function
fun Tile.getEffectiveRailroadStatus(): Boolean =
    hasRailroad || roadStatus == RoadStatus.Railroad

fun Tile.getEffectiveRoadStatus(): RoadStatus =
    if (roadStatus == RoadStatus.Railroad && !hasRailroad) RoadStatus.None
    else roadStatus
```

The renderer draws railroad spokes if `hasRailroad` is true, road spokes if `roadStatus` has a road. If both exist, road is drawn first (below), railroad on top.

**Files touched:** `TileLayerFeatures.kt` only.

**Zero data model changes.** Old saves with `roadStatus=Railroad` and `hasRailroad=false` render identically to before.

#### Sprint 3.6 — Migrate Movement (Read `hasRailroad`, Fall Back to `roadStatus`)

**Objective:** `MovementCost.kt` checks `hasRailroad` for the fast path. Falls back to `roadStatus`.

**Logic (`MovementCost.kt:70-71`):**

```kotlin
// Before:
if (from.getUnpillagedRoad() == RoadStatus.Railroad && to.getUnpillagedRoad() == RoadStatus.Railroad)

// After:
val fromHasRail = from.hasRailroad || from.roadStatus == RoadStatus.Railroad
val toHasRail = to.hasRailroad || to.roadStatus == RoadStatus.Railroad
if (fromHasRail && toHasRail) return RoadStatus.Railroad.movement + extraCost
```

**Files touched:** `MovementCost.kt` only.

**Zero behavioral change for old saves.** New saves where a tile has both road and railroad will use the railroad cost (faster wins).

#### Sprint 3.7 — Migrate Construction (First Behavioral Change)

**Objective:** Allow building Railroad on a tile that already has Road.

**This is the first sprint where player-visible behavior changes.**

**Logic (`TileImprovementFunctions.kt:99-100`):**

```kotlin
// Before:
RoadStatus.entries.any { it.name == improvement.name } -> !tile.isWater
    && RoadStatus.valueOf(improvement.name) > tile.roadStatus

// After:
improvement.name == RoadStatus.Road.name -> !tile.isWater
    && !tile.hasRoad
    && tile.roadStatus != RoadStatus.Railroad  // keep old guard for backward compat

improvement.name == RoadStatus.Railroad.name -> !tile.isWater
    && !tile.hasRailroad
```

**Setter must now handle "upgrade in place" (`Tile.kt:setRoadStatus`):**

```kotlin
fun setRoadStatus(newRoadStatus: RoadStatus, creatingCivInfo: Civilization?) {
    when (newRoadStatus) {
        RoadStatus.Railroad -> {
            hasRailroad = true
            railroadIsPillaged = false
            // Keep roadStatus as Road if tile also has a road
            if (roadStatus != RoadStatus.Road) roadStatus = RoadStatus.Railroad
        }
        RoadStatus.Road -> {
            hasRoad = true   // from this sprint onward we track hasRoad too
            roadIsPillaged = false
            roadStatus = RoadStatus.Road  // unchanged for old consumers
        }
        RoadStatus.None -> {
            hasRailroad = false
            hasRoad = false
            roadStatus = RoadStatus.None
        }
    }
    // (ownership logic unchanged)
}
```

**Files touched:** `Tile.kt`, `TileImprovementFunctions.kt`.

#### Sprint 3.8 — Migrate Remaining Consumers

**Objective:** Each consumer gets a targeted swap from `roadStatus == Railroad` to `hasRailroad`.

| Consumer | File | Swap |
|----------|------|------|
| City connection BFS | `CapitalConnectionsFinder.kt:84` | `getUnpillagedRoad() == Railroad` → `hasRailroad && !railroadIsPillaged` |
| Tile road helpers | `Tile.kt:763-794` | `hasConnection()`, `getConnectionStatus()` check both fields |
| Road automation | `RoadBetweenCitiesAutomation.kt` | Check `hasRailroad` for existing rails |
| Road pathing | `RoadToAutomation.kt:154` | `roadStatus != bestAvailable` → check both |
| Connect road action | `UnitActionsFromUniques.kt` | Verify against `hasRailroad` |
| Map editor | `MapEditorEditSubTabs.kt:227` | Toggle `hasRailroad` independently |
| UI tooltip | `TileDescription.kt:52-54` | Show both if both present |
| Tile `toString` | `Tile.kt:1270` | Show both if both present |

**Each swap is optional in this sprint.** Files not reached still work via `roadStatus`. The field is still maintained.

**Files touched:** ~8-10 files, each with a 1-5 line change.

#### Sprint 3.9 — Remove `roadStatus` (Cleanup)

**Objective:** Only after every consumer has been migrated.

```kotlin
// In Tile.kt:
// REMOVE: var roadStatus = RoadStatus.None
// RENAME: hasRoad → roadPresent  (or keep, whatever is cleaner)
```

- Delete the enum field
- Rename/clean up any remaining intermediate helpers
- Remove `RoadStatus` import from files that no longer need it
- Optionally keep `RoadStatus` enum for movement/upkeep constants (it is still useful for that)

**Files touched:** Depends on how many consumers were migrated in 3.8. Ideally: `Tile.kt`, `RoadStatus.kt` (prune), `BackwardCompatibility.kt` (prune migration code).

---

## Part I — Sprint Breakdown

### Sprint 3.3 — Transportation Investigation (THIS SPRINT)

- **Duration:** 1 sprint
- **Difficulty:** Low (investigation only)
- **Deliverable:** This document

### Sprint 3.4 — Add `hasRoad` + `hasRailroad` Together (Symmetrical Data Model)

**Strategy:** This is the ONLY sprint that changes the data model. Everything else is consumer migration.

- **Objective:** Add `hasRoad: Boolean`, `hasRailroad: Boolean`, `railroadIsPillaged: Boolean` to `Tile`. Update **one setter** (`setRoadStatus`) to mirror into the new fields. Both new fields are introduced together so every consumer can write simple conditionals like `if (hasRailroad)` without compatibility wrappers.
- **Files to modify:**
  - `Tile.kt` — add three fields (~5 lines), update `setRoadStatus` (~8 lines), update `clone()` (~3 lines)
  - `BackwardCompatibility.kt` — migrate old saves
- **Not modified:** No consumer. No test breaks.
- **Testing:** Save/load round-trip, clone correctness
- **Difficulty:** **Very Low** (add fields + one setter)
- **Estimated risk:** Near zero

### Sprint 3.5 — Transport Visualization

**Strategy:** Renderer reads `hasRoad`/`hasRailroad` directly — no compatibility conditionals needed since both fields were introduced in Sprint 3.4. Falls back to `roadStatus` only if both are false (legacy guard).

- **Objective:** `TileLayerFeatures.kt` draws road spokes when `hasRoad` is true, railroad spokes when `hasRailroad` is true. If both present, road drawn below, railroad on top. This is the visualization foundation — future transport types (waterways, air routes) will also render through this layer.
- **Files to modify:**
  - `TileLayerFeatures.kt` — update `updateRoadImages()` to check new fields, draw two independent layers of connection sprites
  - `TileSetStrings.kt` — no changes needed (images already resolve by name)
- **Not modified:** No data model change. No other consumer change.
- **Testing:** Visual verification: road-only, railroad-only, both, none. Old saves render identically.
- **Difficulty:** **Low-Medium** (rendering math, but contained to one file)
- **Estimated risk:** Low (old saves fall back to `roadStatus`, rendering is identical)

### Sprint 3.6 — Movement Migration

**Strategy:** Movement cost checks `hasRailroad` first. Falls back to `roadStatus`.

- **Objective:** `MovementCost.kt` fast-path checks `hasRailroad` or `roadStatus==Railroad`. Road path uses the higher of the two available types.
- **Files to modify:**
  - `MovementCost.kt` — update `getMovementCostBetweenAdjacentTiles` (lines 70-83)
  - `TechManager.kt` — verify `movementSpeedOnRoads` still correct (likely no change)
- **Not modified:** No data model change. PathingMap, AStar, heuristic all unchanged.
- **Testing:** Movement cost tests pass without change. Pathfinding tests pass without change.
- **Difficulty:** **Low** (two conditionals swapped)
- **Estimated risk:** Low

### Sprint 3.7 — Construction Migration (First Behavioral Change)

**Strategy:** Change the can-build check so Railroad can be built on a tile that already has Road.

- **Objective:** Allow worker to build Railroad when `!hasRailroad` (instead of checking `roadStatus < Railroad`). The setter now sets BOTH `hasRailroad=true` and keeps `roadStatus=Road` if a road exists.
- **Files to modify:**
  - `TileImprovementFunctions.kt` — update `canImprovementBeBuiltHere` (lines 99-100)
  - `Tile.kt` — update `setRoadStatus` to handle "upgrade in place" (keep road, add railroad)
  - `RoadStatus.kt` — no changes needed
- **Testing:** Build Railroad on bare tile, build Railroad on road tile, build Road on bare tile. Verify save/load.
- **Difficulty:** **Low** (two small logic changes)
- **Estimated risk:** Low-Medium (first behavioral change — test carefully)

### Sprint 3.8 — Remaining Consumers Migration

**Strategy:** Targeted swaps in each consumer. Each is optional — unmigrated files still work via `roadStatus`.

- **Objective:** Migrate city connections, automation, UI, editor, tooltips to use `hasRailroad`.
- **Files to modify (each ~1-5 lines):**
  - `Tile.kt` — update `hasConnection()`, `getConnectionStatus()`, `hasRailroadConnection()`, `canPillageRoad()`, pillage/repair, `toString()`
  - `CapitalConnectionsFinder.kt` — line 84: `getUnpillagedRoad() == Railroad` → `hasRailroad && !railroadIsPillaged`
  - `TileDescription.kt` — show both road and railroad if both present
  - `RoadBetweenCitiesAutomation.kt` — check `hasRailroad` for existing rails
  - `RoadToAutomation.kt` — check `hasRailroad`
  - `UnitActionsFromUniques.kt` — verify against `hasRailroad`
  - `MapEditorEditSubTabs.kt` — toggle `hasRailroad` independently
- **Testing:** Connection tests, automation tests, UI display, map editor
- **Difficulty:** **Low** (each change is 1-5 lines, no data model change)
- **Estimated risk:** Low

### Sprint 3.9 — Remove `roadStatus` (Cleanup)

**Strategy:** Only after every consumer has been migrated in 3.8. If any consumer was missed, this sprint reveals it immediately (compile error).

- **Objective:** Delete the `roadStatus` enum field. Rename `hasRoad` for consistency if desired. Remove migration code from `BackwardCompatibility.kt`.
- **Files to modify:**
  - `Tile.kt` — delete `roadStatus`, delete migration helpers that read it
  - `RoadStatus.kt` — optionally remove `None` if no longer needed, or keep for movement/upkeep constants
  - `BackwardCompatibility.kt` — remove migration for old roadStatus field
  - Any file that still references `roadStatus` directly (compile errors reveal these)
- **Testing:** Full test suite, save/load from old format one last time
- **Difficulty:** **Low** (delete dead code)
- **Estimated risk:** Low (compile-time safety)

### Sprint 3.10 — Testing, Performance, and Release

- **Objective:** End-to-end testing, performance profiling, bug fixes
- **Tasks:**
  - Load test large maps with mixed roads/railroads
  - Profile pathfinding performance (movement cost hot path)
  - Test save/load from old format (migration)
  - Test save/load from new format (round-trip)
  - Test mod compatibility (mods defining custom road improvements)
  - Documentation updates
- **Difficulty:** **Medium** (integration testing)
- **Estimated risk:** Medium

### Total Estimated Effort: 7 Sprints (3.3 through 3.10)

| Sprint | Focus | Strategy | Files Changed | Difficulty | Risk |
|--------|-------|----------|---------------|-----------|------|
| 3.3 | Investigation | — | 0 | Low | None |
| 3.4 | Add `hasRoad` + `hasRailroad` | Supplement, don't replace | 2 | Very Low | Near zero |
| 3.5 | Transport visualization | Read new, fall back to old | 1-2 | Low-Med | Low |
| 3.6 | Movement migration | Read new, fall back to old | 1-2 | Low | Low |
| 3.7 | Construction migration | First behavioral change | 2 | Low | Low-Med |
| 3.8 | Remaining consumers | Targeted swaps (each optional) | ~8 | Low | Low |
| 3.9 | Remove `roadStatus` | Delete dead code | 3 | Low | Low |
| 3.10 | Testing/release | Integration | 0 | Medium | Medium |

**Key insight:** Every sprint from 3.4 to 3.8 is shippable independently. If you stop after any sprint, the system works — old saves load correctly, old behavior is preserved, and any migrated consumers just work better.

---

## Complete File Reference

| File | Purpose | Referenced In |
|------|---------|---------------|
| `core/.../tile/RoadStatus.kt` | Enum: None, Road, Railroad with movement/upkeep | Part A |
| `core/.../tile/Tile.kt` | Core tile class with road fields and methods | Part A, B, C, D, F |
| `core/.../tile/TileImprovement.kt` | `isRoad()` on TileImprovement | Part A |
| `core/.../tile/TileImprovementFunctions.kt` | Can-build checks, set-improvement pipeline | Part A, B, F |
| `core/.../tile/TileDescription.kt` | Road display in tooltips | Part A |
| `core/.../map/MapPathing.kt` | Road pathfinding, preferred movement cost | Part B, C |
| `core/.../map/PathingMap.kt` | A* pathing map factory methods | Part C |
| `core/.../map/PathingMapAStarPathfinder.kt` | A* with `FASTEST_ROAD_COST = 0.1f` | Part C |
| `core/.../map/PathingMapCache.kt` | Route node caching, fixed-point movement | Part C |
| `core/.../map/AStar.kt` | Generic A* algorithm | Part C |
| `core/.../map/BFS.kt` | Generic BFS (used by city connections) | Part D |
| `core/.../mapunit/movement/MovementCost.kt` | Movement cost between tiles | Part C, F |
| `core/.../mapunit/movement/UnitMovement.kt` | Legacy BFS pathfinding | Part C |
| `core/.../mapunit/UnitTurnManager.kt` | Worker turn processing | Part B |
| `core/.../mapunit/MapUnit.kt` | `canBuildImprovement()` | Part B |
| `core/.../civilization/Civilization.kt` | `neutralRoads` field | Part A |
| `core/.../civilization/managers/TechManager.kt` | `getBestRoadAvailable()`, `movementSpeedOnRoads` | Part A, B, C |
| `core/.../civilization/managers/ImprovementFunctions.kt` | Civ-level improvement building checks | Part B |
| `core/.../civilization/transients/CapitalConnectionsFinder.kt` | BFS city connection detection | Part D |
| `core/.../civilization/transients/CivInfoTransientCache.kt` | Connection cache, update logic | Part D |
| `core/.../civilization/transients/CivInfoStatsForNextTurn.kt` | Road maintenance cost | Part A |
| `core/.../city/City.kt` | `isConnectedToCapital()`, `getRoadPath()` | Part D |
| `core/.../city/CityStats.kt` | Trade route gold, railroad production bonus | Part D |
| `core/.../automation/unit/RoadBetweenCitiesAutomation.kt` | Worker AI road building | Part B |
| `core/.../automation/unit/RoadToAutomation.kt` | Connect road automation | Part B |
| `core/.../automation/unit/WorkerAutomation.kt` | General worker AI | Part B |
| `core/.../models/ruleset/Ruleset.kt` | `roadImprovement`/`railroadImprovement` lazy lookups | Part A |
| `core/.../models/ruleset/unique/UniqueType.kt` | `RoadMaintenance`, `StatsFromTradeRoute`, etc. | Part D |
| `core/.../models/ruleset/unique/Conditionals.kt` | `ConditionalCityConnected` | Part D |
| `core/.../ui/components/tilegroups/TileGroup.kt` | Tile group layer ordering | Part E |
| `core/.../ui/components/tilegroups/TileGroupMap.kt` | Render layer ordering | Part E |
| `core/.../ui/components/tilegroups/TileSetStrings.kt` | Road/rail image path resolution | Part E |
| `core/.../ui/components/tilegroups/layers/TileLayerFeatures.kt` | **Main road/rail renderer** | Part E |
| `core/.../ui/components/tilegroups/layers/TileLayerOverlay.kt` | Tile overlays (road connect mode) | Part E |
| `core/.../ui/components/tilegroups/citybutton/StatusTable.kt` | City connection icon | Part D |
| `core/.../ui/images/ImageGetter.kt` | Atlas image loading | Part E |
| `core/.../ui/screens/pickerscreens/ImprovementPickerScreen.kt` | Pick improvement UI | Part B |
| `core/.../ui/screens/worldscreen/WorldScreen.kt` | Tile update triggers | Part B |
| `core/.../ui/screens/worldscreen/worldmap/WorldMapTileUpdater.kt` | Tile overlay updates | Part B, E |
| `core/.../ui/screens/worldscreen/worldmap/WorldMapHolder.kt` | Road path UI overlay | Part E |
| `core/.../ui/screens/worldscreen/unit/actions/UnitActionsFromUniques.kt` | Build/connect road actions | Part B |
| `core/.../ui/screens/mapeditorscreen/tabs/MapEditorEditSubTabs.kt` | Map editor road editing | Part A |
| `core/.../BackwardCompatibility.kt` | Old save migration | Part A |
| `android/assets/jsons/Civ V - Vanilla/TileImprovements.json` | Road/Railroad JSON definitions | Part A |
| `android/assets/Tilesets.atlas` | Packed sprite atlas | Part E |
| `android/assets/Tilesets.png` | Atlas texture | Part E |
| `tests/.../civilization/CapitalConnectionsFinderTests.kt` | Connection tests | Part D |
| `tests/.../map/TileImprovementConstructionTests.kt` | Construction tests | Part B |
| `tests/.../map/PathingMapTest.kt` | Pathfinding tests | Part C |
| `tests/.../map/PathfindingTests.kt` | Parameterized pathfinding tests | Part C |

---

*End of Sprint 3.3 Railway Infrastructure Investigation*
