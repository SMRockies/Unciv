# Sprint 3.2 — Railway Station Production Plan

## Objective

Transform Railway Station from a registered JSON object into a fully functional in-game building.

## Current State

- UEM extension mod loads correctly
- Railway Station defined in Buildings.json (cost=300, maintenance=3, requiredTech=Railroads)
- Ruleset merge works (verified by existing test)
- Railway Station visible in Civilopedia (verified by existing test)
- No custom code needed — generic Building class handles all behavior

## Analysis

### How Building Infrastructure Works

| Step | Code Path | File |
|------|-----------|------|
| JSON loads into Ruleset.buildings | `Ruleset.load()` → `createHashmap(json().fromJsonFile(...))` | `core/.../Ruleset.kt:397` |
| Extension mod merged into base | `Ruleset.add()` → `buildings.putAll(ruleset.buildings)` | `core/.../Ruleset.kt:232` |
| Production queue filters | `shouldBeDisplayed()` checks rejection reasons | `core/.../Building.kt:251` |
| Rejection check for tech | `requiredTechs()` → yields `RequiresTech` if not researched | `core/.../Building.kt:372` |
| Construction complete | `Building.construct()` → `cityConstructions.addBuilding()` | `core/.../Building.kt:489` |
| Stored in city | `builtBuildings.add(buildingName)` (HashSet<String>) | `core/.../CityConstructions.kt:629` |
| Rebuilt on load | `setTransients()` → map names to Building objects | `core/.../CityConstructions.kt:341` |
| Serialization | `builtBuildings` serialized automatically via `IsPartOfGameInfoSerialization` | `core/.../CityConstructions.kt:82` |

### Railway Station JSON

```json
// android/assets/mods/UEM/jsons/Buildings.json
{
    "name": "Railway Station",
    "cost": 300,
    "maintenance": 3,
    "requiredTech": "Railroads"
}
```

All fields match existing building patterns. No rejection reasons will fire for a standard building with only `requiredTech`.

## Milestone Details

### Milestone 3.2.1 — Production Availability

**Files involved:** None (all logic is generic)
**Verification:** Railway Station appears in production queue after Railroads researched.

The `shouldBeDisplayed()` path:
1. `isBuilt("Railway Station")` → false (not yet built)
2. `isUnavailableBySettings()` → false (not a wonder, no special settings)
3. Uniques check → none defined, no rejections
4. `requiredTech == "Railroads"` → only fires if not researched
5. No other rejection conditions match

**Result: Should work without changes.**

### Milestone 3.2.2 — Construction Lifecycle

**Files involved:** None (all logic is generic)
**Verification:** Building can be produced, completes, and appears in city.

The `construct()` → `addBuilding()` path:
1. `construct()` calls `cityConstructions.addBuilding(this)`
2. `addBuilding()` adds to `builtBuildings` HashSet and `builtBuildingObjects` ArrayList
3. `updateUniques()` refreshes building effects
4. City recognizes `isBuilt("Railway Station")` = true

### Milestone 3.2.3 — Persistence

**Files involved:**
- `core/.../CityConstructions.kt:82` — `builtBuildings: HashSet<String>` (serialized)
- `core/.../CityConstructions.kt:66` — `builtBuildingObjects: ArrayList<Building>` (transient, rebuilt)

Save/load path:
1. Save: `builtBuildings = {"Railway Station"}` is serialized to JSON
2. Load: `setTransients()` → maps "Railway Station" → Building object from ruleset
3. Building object retrieved from `ruleset.buildings["Railway Station"]`

**Result: Should work without changes.**

### Milestone 3.2.4 — Regression Test

**Files involved:**
- `tests/.../BasicTests.kt` — add test alongside existing `uemLoadsRailwayStationAsExtensionMod`
- Optionally `tests/.../UEMBuildingTests.kt` — new test file

## Test Plan

### Existing Test (passes)

```kotlin
// tests/.../BasicTests.kt:71
fun uemLoadsRailwayStationAsExtensionMod() {
    RulesetCache.loadRulesets(consoleMode = true, noMods = false)
    val uem = RulesetCache["UEM"]
    assertNotNull(uem)
    assertTrue(uem.buildings.containsKey("Railway Station"))
    
    val combined = RulesetCache.getComplexRuleset(linkedSetOf("UEM"), ...)
    assertTrue(combined.buildings.containsKey("Railway Station"))
    assertTrue(civilopedia iterator contains "Railway Station")
}
```

### New Test — Full Construction Verification

```kotlin
fun railwayStationConstructsNormally() {
    val station = combinedRuleset.buildings["Railway Station"]
    assertEquals("Railroads", station.requiredTech)
    assertEquals(300, station.cost)
    assertEquals(3, station.maintenance)
    
    // Create game with construction ready
    // Add Railway Station to city
    // Verify isBuilt
    // Serialize/deserialize
    // Verify persists
}
```

## Risk Assessment

| Risk | Impact | Likelihood | Mitigation |
|------|--------|-----------|------------|
| Need additional JSON fields | Low | Low | Add yields/uniques to Buildings.json |
| Image/icon missing | Low (cosmetic) | Medium | Add `"iconColor"` or image reference |
| Test game needs UEM ruleset | Medium | Low | Use `ruleset.add(uemRuleset)` or load via `getComplexRuleset` |

## Files That May Need Changes

| File | Change | Status |
|------|--------|--------|
| `android/assets/mods/UEM/jsons/Buildings.json` | Possibly add yields/uniques/icons | TBD by requirements |
| `tests/src/com/unciv/testing/BasicTests.kt` | Add construction & serialization tests | **Planned** |
| `tests/src/com/unciv/logic/UEMBuildingTests.kt` | New file (optional, preferred if many UEM tests) | Optional |

## Results — All Milestones Complete

### ✅ Milestone 3.2.1 — Production Availability (PASS)
- Railway Station appears in production queue after Railroads researched.
- Has correct cost (300), maintenance (3), requiredTech (Railroads).
- Rejection reasons correctly report `RequiresTech` when Railroads not researched.
- Verified by: `railwayStationRejectedWhenTechNotResearched`

### ✅ Milestone 3.2.2 — Construction Lifecycle (PASS)
- `Building.construct()` stores building in city via `CityConstructions.addBuilding()`.
- `isBuilt("Railway Station")` returns true after construction.
- Building stored in both `builtBuildings` (HashSet) and `builtBuildingObjects` (ArrayList).
- Verified by: `railwayStationStoresInCity`, `railwayStationConstructMethodStoresInCity`

### ✅ Milestone 3.2.3 — Persistence (PASS)
- Serialized JSON contains "Railway Station" string.
- `CityConstructions.builtBuildings` round-trips through JSON serialization/deserialization.
- Building name survives save/reload as it's stored in `HashSet<String>`.
- Verified by: `railwayStationAppearsInSerializedJson`, `railwayStationBuiltBuildingsSurvivesJsonRoundTrip`

### ✅ Milestone 3.2.4 — Regression Test (PASS)
- Existing test enhanced to check requiredTech, cost, maintenance.
- UEM mod loading + combined ruleset + Civilopedia verified.
- New `UEMBuildingTests.kt` provides comprehensive coverage.

## Files Changed

| File | Change | Status |
|------|--------|--------|
| `tests/src/com/unciv/testing/BasicTests.kt` | Enhanced regression test with property checks (cost, requiredTech, maintenance) | ✅ Done |
| `tests/src/com/unciv/testing/UEMBuildingTests.kt` | **New file** — 7 tests covering construction lifecycle, rejection reasons, serialization, regression | ✅ Done |
| `.opencode/plans/Sprint-3.2-Railway-Station-Production-Plan.md` | Sprint plan documentation | ✅ Done |

## No Code Changes to Core Engine

The Railway Station requires **zero changes** to core game code. All building infrastructure — JSON loading, ruleset merging, production queue filtering, construction lifecycle, save/load serialization — is fully generic and works with any building JSON.

## Verification Commands

```bash
# Run all Railway Station tests
./gradlew :tests:test --tests "com.unciv.testing.BasicTests.uemLoadsRailwayStationAsExtensionMod" --tests "com.unciv.testing.UEMBuildingTests"

# Run with existing regression suite
./gradlew :tests:test --tests "com.unciv.testing.BasicTests" --tests "com.unciv.testing.UEMBuildingTests" --tests "com.unciv.logic.GameSerializationTests"
```
