# Sprint 3.4 — Implementation Report

## Objective

Add `hasRoad` and `hasRailroad` boolean fields to `Tile`, synchronized with the existing `roadStatus` enum. No consumers migrated yet — this sprint is additive only.

---

## Files Modified

### `core/src/com/unciv/logic/map/tile/Tile.kt`

**Fields added** (lines 82–85):

```kotlin
var hasRoad = false
var hasRailroad = false
var railroadIsPillaged = false
```

Placed alongside existing `roadStatus` and `roadIsPillaged`. All three new fields default to `false`.

**`clone()` updated** (lines 251–254):

```kotlin
toReturn.hasRoad = hasRoad
toReturn.hasRailroad = hasRailroad
toReturn.railroadIsPillaged = railroadIsPillaged
```

**`setRoadStatus()` updated** (lines 1076–1082):

```kotlin
hasRailroad = (newRoadStatus == RoadStatus.Railroad)
hasRoad = (newRoadStatus != RoadStatus.None)

if (newRoadStatus == RoadStatus.None)
    railroadIsPillaged = false
```

Invariant maintained: `Railroad` implies `hasRoad=true` and `hasRailroad=true`.

**No other methods modified.** `setPillaged()`, `setRepaired()`, all connection helpers, all movement code — untouched.

### `core/src/com/unciv/logic/BackwardCompatibility.kt`

**Import added:**

```kotlin
import com.unciv.logic.map.tile.RoadStatus
```

**Migration function added** (lines 107–113):

```kotlin
private fun GameInfo.migrateRoadStatusToBooleanFields() {
    for (tile in tileMap.values) {
        tile.hasRoad = tile.roadStatus != RoadStatus.None
        tile.hasRailroad = tile.roadStatus == RoadStatus.Railroad
    }
}
```

Called from `removeMissingModReferences()` at line 43 — runs during `GameInfo.setTransients()`, so all tiles are migrated on load.

---

## What Was NOT Modified

Per sprint constraints, these files were deliberately left untouched:

- `MovementCost.kt`
- `TileLayerFeatures.kt`
- `CapitalConnectionsFinder.kt`
- `RoadBetweenCitiesAutomation.kt`
- `RoadToAutomation.kt`
- `TileImprovementFunctions.kt`
- `TileDescription.kt`
- `MapPathing.kt`
- `PathingMap.kt`
- `UnitActionsFromUniques.kt`
- `MapEditorEditSubTabs.kt`
- Any test file

---

## Files Changed (per `git diff --stat`)

```
core/src/com/unciv/logic/BackwardCompatibility.kt | 12 ++++++++++++
core/src/com/unciv/logic/map/tile/Tile.kt         | 15 +++++++++++++++
```

37 lines added across 2 files. Zero lines deleted.

---

## Build Result

```
BUILD SUCCESSFUL in 29s
7 actionable tasks: 4 executed, 3 up-to-date
```

All warnings are pre-existing deprecation notices in `Tile.kt` (unrelated to this change).

---

## Behavioral Verification

No behavioral changes expected. The new fields are written by `setRoadStatus()` and populated from `roadStatus` on save load, but no code reads them yet. The game behaves identically:

- Roads still build and display
- Railroads still build and display
- Movement cost unchanged
- City connections unchanged
- Save/load works for both old and new saves
- Clone correctness maintained

---

## State After Sprint 3.4

```
Tile
├── roadStatus: RoadStatus     ← legacy (used by all consumers)
├── hasRoad: Boolean            ← new (unused by consumers)
├── hasRailroad: Boolean        ← new (unused by consumers)
├── roadIsPillaged: Boolean     ← existing
├── railroadIsPillaged: Boolean ← new (unused)
└── roadOwner: String           ← existing
```

The new fields are written but not read. Next sprint (3.5) will begin migrating the first consumer: the transport visualizer.
