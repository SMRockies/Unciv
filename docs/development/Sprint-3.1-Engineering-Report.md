# Sprint 3.1 Engineering Report

## 1. Sprint Overview

Sprint 3.1 completed the first real content-loading test for the Unciv Extension Mod, abbreviated UEM.

The sprint goal was intentionally narrow: register one custom building, `Railway Station`, through Unciv's existing ruleset and extension-mod loading pipeline. The sprint was not about balancing, gameplay design, map generation, or production chains. It was an infrastructure sprint whose success condition was that a UEM-defined object could travel from JSON on disk into the combined runtime ruleset and then into Civilopedia.

`Railway Station` was chosen as the first test object because it is simple enough to isolate the loader. The object only needs a name, production cost, maintenance, and required technology:

```json
[
    {
        "name": "Railway Station",
        "cost": 300,
        "maintenance": 3,
        "requiredTech": "Railroads"
    }
]
```

This made it a good probe object. If the building failed to appear, the likely cause would be ruleset discovery, JSON loading, merge behavior, or Civilopedia indexing rather than gameplay logic. Later UEM work such as Railway Junctions, Port Extensions, Air Base Extensions, and Spaceport Extensions will need gameplay behavior. Sprint 3.1 deliberately stopped before that point.

The final architecture for the sprint is:

```text
Civ V - Gods & Kings
    +
UEM extension mod
    =
Combined ruleset
```

## 2. Initial State

Before Sprint 3.1, two earlier pieces of work were already complete.

Sprint 1 had implemented the Giant Map Size engine change. The game compiled and ran with that engine modification.

Sprint 2 had created the first version of UEM. UEM had a `ModOptions.json`, appeared in the Mod Manager, appeared in the Ruleset selection UI, and the game could launch with the current setup. That meant some part of mod or ruleset registration was working.

The current project architecture was already decided by the time Sprint 3.1 completed:

```text
Architecture B:

Base Ruleset:
    Civ V - Gods & Kings

Enabled Extension Mod:
    UEM
```

The important distinction is that UEM is not a standalone base ruleset. It should not duplicate all of `Civ V - Gods & Kings`. It should contribute only its own additions and removals, and the engine should combine those additions with the selected base ruleset.

What already worked:

- The Unciv source tree built and launched.
- Built-in base rulesets loaded.
- `Civ V - Gods & Kings` was available as a base ruleset.
- UEM metadata existed.
- The first custom building JSON existed.
- The `Building` data model could represent the `Railway Station` object.

What did not work yet:

- The UEM `Buildings.json` file was not being discovered by the runtime loader.
- `Railway Station` was not present in the combined ruleset.
- Civilopedia did not show `Railway Station`.

## 3. Initial Failure

The visible failure was simple: `Railway Station` never appeared.

The first custom building file existed at:

```text
UEM/jsons/Buildings.json
```

The expected result was:

```text
ruleset.buildings["Railway Station"] != null
```

The observed result was:

```text
ruleset.buildings["Railway Station"] == null
```

Temporary debug instrumentation was inserted near the building-loading code in `Ruleset.load()`:

```kotlin
val railwayStation = "Railway Station"

println("Loaded buildings = ${buildings.size}")
println("Contains Railway Station = ${buildings.containsKey(railwayStation)}")
println(buildings[railwayStation])
```

Observed runtime output:

```text
Loaded buildings = 100
Contains Railway Station = false
null

Loaded buildings = 124
Contains Railway Station = false
null

Loaded 4 rulesets in 196ms
```

The building counts corresponded to base ruleset building loads, not to the UEM extension file. The important clue was not only that the object was absent, but that no load event showed a one-building UEM `Buildings.json`.

A second symptom made the issue look broader: while using UEM, Civilopedia sometimes lost the Buildings category entirely. That suggested the problem could be in ruleset assembly rather than only a malformed building entry.

The issue was difficult to diagnose because multiple things appeared partially correct:

- UEM appeared in UI surfaces.
- The game launched.
- The `Building` class accepted the fields used by `Railway Station`.
- The validator did not reject the object.
- `Ruleset.load()` clearly had code to read `Buildings.json`.
- The debug output showed buildings being loaded, just not the UEM building.

The central mistake would have been assuming that "UEM appears somewhere in the UI" meant "UEM's JSON is being loaded from the intended runtime path." That assumption was false.

No screenshots were required for the investigation. The final verification was done by an automated regression test that checks the loaded ruleset and Civilopedia category directly.

## 4. Investigation Timeline

### Stage 1: Validate the Building Object Hypothesis

Initial hypothesis:

```text
Railway Station might be invalid as a Building object.
```

Reason for the hypothesis:

If `Building.kt` required fields that were absent from `Buildings.json`, deserialization might silently fail, skip the object, or produce an unusable object.

Files inspected:

- `core/src/com/unciv/models/ruleset/Building.kt`
- `core/src/com/unciv/models/ruleset/Ruleset.kt`

Findings:

`Building` has default values for many fields. `uniques`, `production`, `quote`, `icon`, `specialistSlots`, and `stats` were not required for basic registration. `requiredTech`, `cost`, and `maintenance` are valid fields.

Conclusion:

The object shape was valid. The failure was not caused by missing optional building properties.

### Stage 2: Check Whether the Validator Rejected the Object

Hypothesis:

```text
Ruleset validation might reject Railway Station after deserialization.
```

Reason for the hypothesis:

Unciv has ruleset validators and unique validators. An invalid object can sometimes fail later than JSON parsing.

Files inspected:

- `core/src/com/unciv/models/ruleset/validation/RulesetValidator.kt`
- `core/src/com/unciv/models/ruleset/validation/UniqueValidator.kt`
- `core/src/com/unciv/models/ruleset/Building.kt`

Findings:

The validator did not reject the object. The debug output also showed that `Railway Station` was already absent immediately after the building file read, before later validation could be responsible.

Conclusion:

Validation was not the root cause.

### Stage 3: Instrument `Ruleset.load()`

Hypothesis:

```text
The building file is loaded, but the object is not added to ruleset.buildings.
```

Reason for the hypothesis:

The known loading code was:

```kotlin
val buildingsFile = RulesetFile.Buildings.file()

if (buildingsFile.exists())
    buildings += createHashmap(
        json().fromJsonFile(Array<Building>::class.java, buildingsFile)
    )
```

Files inspected:

- `core/src/com/unciv/models/ruleset/Ruleset.kt`

Temporary instrumentation:

```kotlin
println("Loaded buildings = ${buildings.size}")
println("Contains Railway Station = ${buildings.containsKey("Railway Station")}")
println(buildings["Railway Station"])
```

Evidence:

The logs showed building counts of `100` and `124`, both without `Railway Station`.

Conclusion:

The loader was reading built-in base ruleset building files, not UEM's `Buildings.json`.

### Stage 4: Identify Every `Buildings.json` File in the Repository

Hypothesis:

```text
There may be multiple Buildings.json files, and the wrong one is being read.
```

Reason for the hypothesis:

The debug output showed real building loads. The question became which files those loads represented.

Command used:

```powershell
rg --files -g "*Buildings.json" -g "ModOptions.json"
```

Findings:

Relevant files included:

```text
android/assets/jsons/Civ V - Vanilla/Buildings.json
android/assets/jsons/Civ V - Gods & Kings/Buildings.json
UEM/jsons/Buildings.json
```

Later, after the solution, the authoritative UEM file became:

```text
android/assets/mods/UEM/jsons/Buildings.json
```

Conclusion:

The repository had a UEM file, but the investigation still needed to determine whether any runtime path scanned it.

### Stage 5: Trace `DesktopLauncher.main()`

Hypothesis:

```text
Startup might load rulesets from a path different from the source tree location.
```

Reason for the hypothesis:

Desktop Gradle applications often run with an assets directory as their working directory. That can make paths like `mods` resolve somewhere unexpected.

Files inspected:

- `desktop/src/com/unciv/app/desktop/DesktopLauncher.kt`
- `desktop/src/com/unciv/app/desktop/DesktopGame.kt`
- `desktop/build.gradle.kts`

Findings:

Normal desktop startup constructs `DesktopGame`, which extends `UncivGame`. The Gradle desktop run configuration uses:

```kotlin
val assetsDir = file("../android/assets")
workingDir = assetsDir
```

Conclusion:

For local desktop and test runs, relative runtime paths resolve under:

```text
android/assets/
```

Therefore, runtime `mods/UEM/jsons` means:

```text
android/assets/mods/UEM/jsons
```

### Stage 6: Trace `UncivGame.create()`

Hypothesis:

```text
Rulesets might be loaded from UncivGame.create(), not directly from DesktopLauncher.
```

Reason for the hypothesis:

The normal desktop startup path constructs the game object and hands control to LibGDX lifecycle methods.

Files inspected:

- `core/src/com/unciv/UncivGame.kt`

Findings:

Normal startup calls:

```kotlin
Concurrency.run("LoadJSON") {
    RulesetCache.loadRulesets()
    ...
}
```

Conclusion:

The normal startup path is:

```text
DesktopLauncher.main()
    -> DesktopGame(...)
    -> UncivGame.create()
    -> RulesetCache.loadRulesets()
```

### Stage 7: Reverse-Engineer `RulesetCache.loadRulesets()`

Hypothesis:

```text
RulesetCache determines exactly which folders are scanned.
```

Reason for the hypothesis:

The failure had become a discovery problem, so the cache loader was the critical code.

Files inspected:

- `core/src/com/unciv/models/ruleset/RulesetCache.kt`
- `core/src/com/unciv/models/metadata/BaseRuleset.kt`
- `core/src/com/unciv/logic/files/UncivFiles.kt`

Findings:

Built-in rulesets are loaded from:

```kotlin
val fileName = "jsons/${ruleset.fullName}"
return if (consoleMode) FileHandle(fileName)
else Gdx.files.internal(fileName)
```

Installed mods are loaded from:

```kotlin
val modsHandles = if (consoleMode) FileHandle("mods").list()
    else UncivGame.Current.files.getModsFolder().list()
```

`getModsFolder()` resolves to:

```kotlin
fun getModsFolder() = getLocalFile("mods")
```

Conclusion:

Only these locations are scanned:

```text
Built-ins:
android/assets/jsons/<Ruleset Name>

Installed extension mods:
android/assets/mods/<Mod Name>/jsons
```

The old location was not scanned:

```text
UEM/jsons
```

### Stage 8: Investigate `ModOptions.extends`

Hypothesis:

```text
The "extends": "Civ V - Gods & Kings" field might automatically connect UEM to the base ruleset.
```

Reason for the hypothesis:

The original UEM `ModOptions.json` included:

```json
"extends": "Civ V - Gods & Kings"
```

Files inspected:

- `core/src/com/unciv/models/ruleset/ModOptions.kt`
- `core/src/com/unciv/models/ruleset/validation/ModCompatibility.kt`
- `core/src/com/unciv/models/ruleset/unique/UniqueType.kt`

Findings:

`ModOptions` has no `extends` field. It has fields such as `isBaseRuleset`, `buildingsToRemove`, `modUrl`, `defaultBranch`, `author`, `topics`, and `uniques`.

The supported compatibility mechanism is:

```text
Mod requires [modFilter]
```

This is represented by `UniqueType.ModRequires`.

Conclusion:

`extends` is ignored by this version of Unciv. UEM must be combined with `Civ V - Gods & Kings` by being installed as an extension mod and selected in `gameParameters.mods`.

### Stage 9: Investigate Base Ruleset vs Extension Mod Identity

Hypothesis:

```text
UEM appearing in the Ruleset dropdown might mean it was accidentally registered as a base ruleset.
```

Reason for the hypothesis:

The project decision said UEM must be an extension mod, but earlier local state had experimented with adding UEM to `BaseRuleset`.

Files inspected:

- `core/src/com/unciv/models/metadata/BaseRuleset.kt`
- `core/src/com/unciv/models/ruleset/RulesetCache.kt`
- `core/src/com/unciv/ui/screens/newgamescreen/ModCheckboxTable.kt`

Findings:

`BaseRuleset.entries` drives built-in ruleset discovery. If UEM is added there, the engine looks for:

```text
android/assets/jsons/UEM
```

That is the built-in base-ruleset path, not the extension-mod path.

Extension mods are discovered by scanning `mods`, and are shown by `ModCheckboxTable` when:

```kotlin
!mod.modOptions.isBaseRuleset
```

Conclusion:

UEM should not be added to `BaseRuleset`. It should live under `android/assets/mods/UEM/jsons` for local development and have no `isBaseRuleset` flag.

### Stage 10: Investigate Ruleset Merging

Hypothesis:

```text
Even if UEM loads, buildings might be lost during Ruleset.add().
```

Reason for the hypothesis:

Civilopedia sometimes losing the Buildings category pointed toward a merge issue.

Files inspected:

- `core/src/com/unciv/models/ruleset/Ruleset.kt`
- `core/src/com/unciv/models/ruleset/RulesetCache.kt`

Findings:

The merge path is:

```kotlin
RulesetCache.getComplexRuleset(baseRuleset, extensionRulesets)
    -> val newRuleset = Ruleset()
    -> newRuleset.add(baseRuleset)
    -> newRuleset.add(extensionRuleset)
```

`Ruleset.add()` must include:

```kotlin
buildings.putAll(ruleset.buildings)
```

During investigation, this line was identified as critical. The final source is assumed to contain the correct merge behavior.

Conclusion:

The current sprint solution depends on correct merge behavior and verifies it with a test. The final test confirms that the combined ruleset contains all `Civ V - Gods & Kings` buildings plus `Railway Station`.

### Stage 11: Inspect Civilopedia Category Construction

Hypothesis:

```text
Railway Station might be present in ruleset.buildings but excluded from Civilopedia.
```

Reason for the hypothesis:

The success criteria included Civilopedia visibility, not just ruleset registration.

Files inspected:

- `core/src/com/unciv/ui/screens/civilopediascreen/CivilopediaCategories.kt`
- `core/src/com/unciv/ui/screens/civilopediascreen/ICivilopediaText.kt`
- `core/src/com/unciv/models/ruleset/Building.kt`

Findings:

The Buildings category uses:

```kotlin
{ ruleset, _ -> ruleset.buildings.values.filter { !it.isAnyWonder() } }
```

`Railway Station` is a normal building, not a wonder, so if it exists in `ruleset.buildings`, it should appear in the Buildings category.

Conclusion:

Civilopedia did not require a special registration step. The category is a view over `ruleset.buildings`.

### Stage 12: Implement the Extension-Mod Structure

Final implementation decision:

```text
Move UEM into the runtime extension-mod path:

android/assets/mods/UEM/jsons/ModOptions.json
android/assets/mods/UEM/jsons/Buildings.json
```

The old root-level path was removed:

```text
UEM/jsons
```

The empty built-in path was removed:

```text
android/assets/jsons/UEM
```

The UEM `ModOptions.json` now uses:

```json
"uniques": [
    "Mod requires [Civ V - Gods & Kings]"
]
```

Conclusion:

This matches the existing Unciv extension-mod pipeline without introducing a custom loader or standalone base ruleset.

### Stage 13: Add Regression Verification

Final test added:

```kotlin
fun uemLoadsRailwayStationAsExtensionMod()
```

The test verifies:

- `RulesetCache.loadRulesets(consoleMode = true, noMods = false)` discovers UEM.
- UEM is not a base ruleset.
- UEM's own `buildings` map contains `Railway Station`.
- The combined `Civ V - Gods & Kings + UEM` ruleset retains all base buildings.
- The combined ruleset contains `Railway Station`.
- Civilopedia's Buildings category is non-empty.
- Civilopedia's Buildings category includes `Railway Station`.

Conclusion:

The sprint moved from manual debug logs to an automated guardrail.

## 5. Files Investigated

| File | Purpose | What was learned |
| ---- | ------- | ---------------- |
| `desktop/src/com/unciv/app/desktop/DesktopLauncher.kt` | Desktop application entrypoint | Normal desktop startup constructs `DesktopGame`; special console paths can call `RulesetCache.loadRulesets()` directly. |
| `desktop/src/com/unciv/app/desktop/DesktopGame.kt` | Desktop game wrapper | Extends `UncivGame`, so normal ruleset loading happens in the LibGDX lifecycle. |
| `desktop/build.gradle.kts` | Desktop Gradle run configuration | Local desktop/test working directory is `android/assets`, making `mods/UEM/jsons` resolve under `android/assets/mods/UEM/jsons`. |
| `core/src/com/unciv/UncivGame.kt` | Main game lifecycle | `UncivGame.create()` calls `RulesetCache.loadRulesets()` in the `LoadJSON` background task. |
| `core/src/com/unciv/models/ruleset/RulesetCache.kt` | Ruleset discovery, caching, and merging | Built-ins are loaded from `jsons/<ruleset>`, mods from `mods/<mod>/jsons`, and combined rulesets are created with `getComplexRuleset()`. |
| `core/src/com/unciv/models/ruleset/Ruleset.kt` | Ruleset object, JSON loading, merge behavior | `Ruleset.load()` reads `Buildings.json`; `Ruleset.add()` merges objects into combined rulesets. |
| `core/src/com/unciv/models/ruleset/Building.kt` | Building data model | The `Railway Station` JSON fields are valid for a basic `Building`. |
| `core/src/com/unciv/models/ruleset/ModOptions.kt` | Mod metadata model | `extends` is not supported; compatibility must be expressed through `uniques`. |
| `core/src/com/unciv/models/ruleset/validation/ModCompatibility.kt` | Extension mod compatibility filtering | Extension mods use `Mod requires [modFilter]` and `Mod incompatible with [modFilter]`. |
| `core/src/com/unciv/models/ruleset/unique/UniqueType.kt` | Unique declarations | Confirmed the exact compatibility unique text: `Mod requires [modFilter]`. |
| `core/src/com/unciv/models/metadata/BaseRuleset.kt` | Built-in base ruleset list | Adding UEM here would make it a built-in base ruleset, which is not Architecture B. |
| `core/src/com/unciv/logic/files/UncivFiles.kt` | Runtime data-folder resolution | Normal installed mods come from `UncivGame.Current.files.getModsFolder()`. |
| `core/src/com/unciv/logic/GameStarter.kt` | New game construction | New games call `RulesetCache.getComplexRuleset(gameInfo.gameParameters)`. |
| `core/src/com/unciv/logic/GameInfo.kt` | Save/load transients | Loaded games reconstruct combined rulesets through `RulesetCache.getComplexRuleset(gameParameters)`. |
| `core/src/com/unciv/models/metadata/GameParameters.kt` | Base ruleset and mod selection state | `baseRuleset` stores the base, and `mods` stores enabled extension mods. |
| `core/src/com/unciv/ui/screens/newgamescreen/NewGameScreen.kt` | New game ruleset update flow | The setup screen previews combined rulesets by calling `RulesetCache.getComplexRuleset()`. |
| `core/src/com/unciv/ui/screens/newgamescreen/GameOptionsTable.kt` | Base ruleset and mod UI | Base ruleset selection and mod selection update `gameParameters`. |
| `core/src/com/unciv/ui/screens/newgamescreen/ModCheckboxTable.kt` | Extension mod checkbox list | Only non-base rulesets are shown as extension mods. |
| `core/src/com/unciv/ui/screens/civilopediascreen/CivilopediaCategories.kt` | Civilopedia category definitions | Buildings category is generated from `ruleset.buildings.values`. |
| `core/src/com/unciv/ui/screens/civilopediascreen/ICivilopediaText.kt` | Civilopedia object interface | Civilopedia entries do not expose `name` directly; tests must inspect named implementations through `INamed`. |
| `tests/src/com/unciv/testing/BasicTests.kt` | Regression test location | A focused test was added to prove UEM loads as an extension and appears in Civilopedia. |
| `.gitignore` | Repository tracking rules | Runtime mods are ignored by default, so UEM's JSON files needed explicit exceptions. |

## 6. Runtime Call Chain

Normal desktop startup:

```text
DesktopLauncher.main()
    |
    v
DesktopGame(config, customDataDir)
    |
    v
UncivGame.create()
    |
    v
Concurrency.run("LoadJSON")
    |
    v
RulesetCache.loadRulesets()
```

Ruleset discovery:

```text
RulesetCache.loadRulesets()
    |
    |-- BaseRuleset.entries
    |       |
    |       v
    |   loadBuiltinRuleset()
    |       |
    |       v
    |   Ruleset().load("jsons/<BaseRuleset.fullName>")
    |
    |-- mods folder
            |
            v
        loadSingleRuleset(modFolder)
            |
            v
        Ruleset().load("mods/<Mod Name>/jsons")
```

Building load:

```text
Ruleset.load(folderHandle)
    |
    v
RulesetFile.Buildings.file()
    |
    v
folderHandle.child("Buildings.json")
    |
    v
json().fromJsonFile(Array<Building>::class.java, buildingsFile)
    |
    v
createHashmap(...)
    |
    v
ruleset.buildings
```

Combined ruleset creation:

```text
GameParameters
    |
    |-- baseRuleset = "Civ V - Gods & Kings"
    |-- mods = ["UEM"]
    |
    v
RulesetCache.getComplexRuleset(gameParameters)
    |
    v
new Ruleset()
    |
    |-- newRuleset.add(Civ V - Gods & Kings)
    |-- newRuleset.add(UEM)
    |
    v
combinedRuleset.buildings
```

Civilopedia:

```text
CivilopediaCategories.Building
    |
    v
ruleset.buildings.values.filter { !it.isAnyWonder() }
    |
    v
Building entries, including Railway Station
```

## 7. Investigation Pathways

### Validator Pathway

The validator was suspected because ruleset objects can be rejected after parsing. The test object was intentionally small, and missing fields might have been treated as errors.

The validator pathway was rejected because `Railway Station` was absent immediately after `Buildings.json` loading. Validation could not remove an object that never entered the map.

### Building Parser Pathway

The building parser was suspected because the JSON might not match the `Building` class.

`Building.kt` showed that the JSON fields were valid and that most gameplay-specific fields have defaults. This pathway was rejected.

### Ruleset Loader Pathway

The loader was suspected once debug output showed base buildings loading but not `Railway Station`.

`Ruleset.load()` confirmed that every ruleset or mod gets a `folderHandle`, and every ruleset file is resolved through `folderHandle.child(filename)`. That made the investigation focus on which `folderHandle` was used for UEM.

This pathway was correct.

### Runtime Path Pathway

The runtime path was suspected because source-tree paths and runtime paths differed.

`desktop/build.gradle.kts` confirmed that desktop and test runs use `android/assets` as their working directory. Therefore, extension mods live under `android/assets/mods`, not root-level `UEM`.

This pathway was correct.

### ModOptions Pathway

`extends` was suspected because UEM's `ModOptions.json` included `"extends": "Civ V - Gods & Kings"`.

`ModOptions.kt` disproved this. The field does not exist in the model, so it does not control loading or inheritance. `ModCompatibility.kt` and `UniqueType.kt` showed the supported mechanism: `Mod requires [modFilter]`.

This pathway changed the final `ModOptions.json`.

### BaseRuleset Pathway

UEM appearing in the Ruleset dropdown suggested it may have been treated as a base ruleset.

`BaseRuleset.kt` showed that adding UEM to `BaseRuleset.entries` would make the loader search `android/assets/jsons/UEM`. That is not an extension-mod path.

This pathway confirmed that UEM must not be represented as a built-in base ruleset.

### Ruleset Merge Pathway

Civilopedia sometimes losing Buildings suggested a merge problem.

`RulesetCache.getComplexRuleset()` and `Ruleset.add()` showed the combined ruleset flow. Correct merge behavior requires `buildings.putAll(ruleset.buildings)`.

The final regression test verifies this behavior, even though the structural path issue was the primary reason UEM's building did not load.

### Civilopedia Pathway

Civilopedia was suspected because the building might be loaded but hidden from the UI.

`CivilopediaCategories.Building` showed that normal buildings are directly listed from `ruleset.buildings`. No separate Civilopedia registration was needed.

This pathway proved that loading into the combined ruleset was sufficient for Civilopedia visibility.

## 8. Root Cause Analysis

### Issue 1: UEM JSON Was Outside the Runtime Scan Path

Problem:

```text
Railway Station existed at UEM/jsons/Buildings.json.
```

Evidence:

`RulesetCache` only scans built-in `jsons/<ruleset>` paths and installed mod `mods/<mod>/jsons` paths.

Investigation:

The loader was traced from `DesktopLauncher` to `UncivGame.create()` to `RulesetCache.loadRulesets()` to `Ruleset.load()`. The root-level `UEM/jsons` directory never appeared in that call chain.

Resolution:

Move UEM into:

```text
android/assets/mods/UEM/jsons
```

Lessons learned:

Source-tree organization is not the same as runtime discovery. Extension mods must exist under the runtime `mods` folder.

### Issue 2: `extends` Is Not a Supported `ModOptions` Field

Problem:

The original `ModOptions.json` used:

```json
"extends": "Civ V - Gods & Kings"
```

Evidence:

`ModOptions.kt` has no `extends` field.

Investigation:

`ModOptions.kt`, `ModCompatibility.kt`, and `UniqueType.kt` were inspected. Compatibility is declared through `uniques`, especially `Mod requires [modFilter]`.

Resolution:

Replace `extends` with:

```json
"uniques": [
    "Mod requires [Civ V - Gods & Kings]"
]
```

Lessons learned:

Do not infer mod inheritance semantics from JSON keys unless the model class supports them.

### Issue 3: UEM Was Temporarily Treated Like a Base Ruleset During Investigation

Problem:

Adding UEM to `BaseRuleset.kt` makes it a built-in base ruleset and sends the loader to:

```text
android/assets/jsons/UEM
```

Evidence:

`BaseRuleset.entries` is used by `RulesetCache.loadRulesets()` to load built-in rulesets.

Investigation:

`BaseRuleset.kt` and `RulesetCache.kt` were traced together. This showed that built-in base rulesets and extension mods are loaded through different branches.

Resolution:

Keep UEM out of `BaseRuleset.kt`. UEM is not a standalone ruleset.

Lessons learned:

The Ruleset dropdown and extension-mod checkbox list represent different concepts. UEM belongs in the extension-mod pipeline.

### Issue 4: Runtime Mods Were Ignored by Git

Problem:

`android/assets/mods/` is ignored because it is normally a runtime/generated folder.

Evidence:

`git status` did not show the new UEM JSON files until `.gitignore` exceptions were added.

Investigation:

`git check-ignore -v` showed that `mods/` rules were swallowing the UEM files.

Resolution:

Add targeted exceptions:

```gitignore
!android/assets/mods/
android/assets/mods/*
!android/assets/mods/UEM/
!android/assets/mods/UEM/jsons/
!android/assets/mods/UEM/jsons/*.json
```

Lessons learned:

When committing a development mod inside a runtime directory, ignore rules need precise exceptions.

## 9. Code Changes

### `.gitignore`

Lines changed:

Targeted exceptions were added after the generic `mods/` ignore rule.

Old behavior:

`android/assets/mods/` and nested files were ignored.

New behavior:

Most runtime mods remain ignored, but UEM JSON files under `android/assets/mods/UEM/jsons` are tracked.

Reason:

UEM must live in the runtime extension-mod path for local development and tests, but must also be committed.

Expected impact:

The repository can now permanently store UEM's development JSON while avoiding accidental commits of other downloaded mods.

### `android/assets/mods/UEM/jsons/Buildings.json`

Lines changed:

New file.

Old behavior:

`Railway Station` existed only in `UEM/jsons/Buildings.json`, which was not scanned.

New behavior:

`Railway Station` exists in the runtime extension-mod loading path.

Reason:

`RulesetCache.loadRulesets()` discovers installed mods from `mods/<Mod Name>/jsons`.

Expected impact:

UEM's `Buildings.json` is read into UEM's individual `Ruleset`, then merged into the combined ruleset.

### `android/assets/mods/UEM/jsons/ModOptions.json`

Lines changed:

New file in the runtime mod path.

Old behavior:

The old UEM metadata used unsupported `extends`.

New behavior:

UEM declares compatibility through:

```json
"uniques": [
    "Mod requires [Civ V - Gods & Kings]"
]
```

Reason:

This is the supported Unciv extension-mod compatibility mechanism.

Expected impact:

UEM is treated as an extension mod and can be shown/enabled in the appropriate mod UI for `Civ V - Gods & Kings`.

### `tests/src/com/unciv/testing/BasicTests.kt`

Lines changed:

One focused test and two imports were added.

Old behavior:

No automated test proved that UEM loaded from the extension-mod path or appeared in Civilopedia.

New behavior:

`uemLoadsRailwayStationAsExtensionMod()` verifies:

- UEM is discovered by `RulesetCache.loadRulesets(consoleMode = true, noMods = false)`.
- UEM is not a base ruleset.
- UEM's own `buildings` map contains `Railway Station`.
- The combined ruleset retains all `Civ V - Gods & Kings` buildings.
- The combined ruleset contains `Railway Station`.
- Civilopedia's Buildings category is non-empty.
- Civilopedia's Buildings category contains `Railway Station`.

Reason:

The sprint needed a regression guard for the exact failure that triggered the investigation.

Expected impact:

Future changes to ruleset discovery, mod paths, or Civilopedia category construction will fail fast if they break UEM registration.

### Files deliberately not changed for Sprint 3.1

`core/src/com/unciv/models/ruleset/Ruleset.kt` was inspected and temporarily instrumented during investigation, but the final Sprint 3.1 implementation does not require new production behavior there. The extension system already supports this use case when the mod is placed in the correct path and the merge logic is intact.

`core/src/com/unciv/models/metadata/BaseRuleset.kt` should not include UEM for Architecture B. UEM is an extension mod, not a built-in base ruleset.

`android/assets/jsons/Civ V - Gods & Kings/Buildings.json` is not part of the UEM Sprint 3.1 solution. Base ruleset building definitions do not need to be changed to register `Railway Station` as UEM content.

## 10. Architecture Decision

UEM uses Architecture B:

```text
Base Ruleset:
    Civ V - Gods & Kings

Extension Mod:
    UEM
```

Architecture A would have made UEM a standalone base ruleset. That would mean UEM either duplicates or owns a full ruleset definition. It would make the initial registration problem appear easier because the engine could load `android/assets/jsons/UEM`, but it would create long-term maintenance problems:

- UEM would need to track every upstream base ruleset object.
- Base ruleset changes would need to be duplicated or merged manually.
- The project would blur the difference between base game content and UEM extensions.
- Future UEM additions would be harder to reason about as deltas.

Architecture B keeps UEM as a delta over `Civ V - Gods & Kings`.

Trade-offs:

| Concern | Architecture A: Standalone Ruleset | Architecture B: Extension Mod |
| ------- | ---------------------------------- | ------------------------------ |
| Initial loading | Simpler if placed in `android/assets/jsons/UEM` | Requires correct `mods/UEM/jsons` path |
| Maintenance | High duplication risk | Low duplication risk |
| Relationship to G&K | Fork or replacement | Explicit extension |
| Future UEM additions | Mixed with copied base content | Isolated as UEM content |
| Debuggability | Full ruleset can hide deltas | Deltas are easier to inspect |

The project chose Architecture B because UEM is intended to extend `Civ V - Gods & Kings`, not replace it.

This decision matters for every future sprint. New UEM content should be added under:

```text
android/assets/mods/UEM/jsons
```

not under:

```text
android/assets/jsons/UEM
```

and not under:

```text
UEM/jsons
```

## 11. Final Verification

Automated verification command:

```powershell
.\gradlew.bat tests:test --tests com.unciv.testing.BasicTests.uemLoadsRailwayStationAsExtensionMod
```

Result:

```text
BUILD SUCCESSFUL
```

Compile verification command:

```powershell
.\gradlew.bat desktop:classes
```

Result:

```text
BUILD SUCCESSFUL
```

The regression test proves:

- UEM loads from `mods/UEM/jsons`.
- UEM is not a base ruleset.
- `Railway Station` belongs to UEM's loaded `buildings` map.
- `Railway Station.requiredTech` is `Railroads` in JSON.
- The combined ruleset contains all `Civ V - Gods & Kings` buildings.
- The combined ruleset contains `Railway Station`.
- Civilopedia's Buildings category still exists.
- `Railway Station` appears in Civilopedia's Buildings category.

Modern Era placement:

`Railway Station` uses `requiredTech: "Railroads"`. In the `Civ V - Gods & Kings` tech tree, that technology determines the building's era grouping in Civilopedia through `Building.getSortGroup()` and `Building.getSubCategory()`, which look up the required technology's era.

No GUI screenshot was captured for this sprint. The automated test is the permanent proof because it checks the underlying runtime objects directly.

## 12. Lessons Learned

Unciv ruleset loading is path-driven. A valid JSON file in the source tree is irrelevant unless it is under a folder scanned by `RulesetCache`.

For local desktop/test runs, `mods/UEM/jsons` resolves under:

```text
android/assets/mods/UEM/jsons
```

`ModOptions.extends` is not part of this Unciv version. Compatibility and requirements belong in `modOptions.uniques`.

Civilopedia is not a separate registration system for buildings. If a non-wonder building exists in `ruleset.buildings`, it appears in `CivilopediaCategories.Building`.

Debugging future JSON loading problems should start with these questions:

1. Which exact physical file exists?
2. Which `folderHandle` was passed to `Ruleset.load()`?
3. Does `RulesetFile.<Type>.file()` point to the expected file?
4. Does the individual mod ruleset contain the object?
5. Does the combined ruleset contain the object?
6. Does the UI category read from that combined ruleset map?

Avoid assuming that UI presence means content loading. UEM appearing somewhere in the UI did not prove that `Buildings.json` was being loaded.

Automated tests are better than temporary debug prints for this class of issue. The final regression test now captures the complete failure path.

## 13. Future Impact

Sprint 3.1 establishes the path and verification pattern for all future UEM additions.

Railway Junction:

Future railway infrastructure can be added as UEM JSON content and verified through the same combined ruleset path. The next sprint can focus on behavior instead of discovery.

Port Extension:

Port-related buildings or improvements can be added under UEM without copying base coastal buildings. Tests can assert that base buildings remain present while UEM-specific additions are merged.

Air Base Extension:

Aviation-related content can use the same extension pattern. The key concern will shift from loading to uniques, requirements, and UI presentation.

Spaceport Extension:

Late-game infrastructure can be registered through UEM and grouped by required technologies. Sprint 3.1 already proves that required technology metadata survives loading.

Great Coastal Builder:

If this future unit depends on UEM buildings or improvements, developers can first verify the relevant objects exist in the combined ruleset before debugging unit behavior.

Great Aviation Builder:

This can follow the same workflow as the coastal builder. The extension framework is now proven, so future work can concentrate on unit actions and automation.

Overall impact:

Sprint 3.1 turns UEM from metadata-only into a functioning extension-content mod. It creates the first content object and the first regression test that protects the extension pipeline.

## 14. Appendix

### Useful Debug Commands

Find ruleset files:

```powershell
rg --files -g "*Buildings.json" -g "ModOptions.json"
```

Search for loader calls:

```powershell
rg "loadRulesets\(|getComplexRuleset|Ruleset.load|loadSingleRuleset" -n
```

Search for mod compatibility support:

```powershell
rg "ModRequires|Mod requires|ModCompatibility|isExtensionMod" core/src -n
```

Check whether UEM files are ignored by Git:

```powershell
git check-ignore -v android/assets/mods/UEM/jsons/Buildings.json
git check-ignore -v android/assets/mods/UEM/jsons/ModOptions.json
```

Show final status:

```powershell
git status --short --untracked-files=all
```

### Useful Gradle Commands

Focused UEM regression test:

```powershell
.\gradlew.bat tests:test --tests com.unciv.testing.BasicTests.uemLoadsRailwayStationAsExtensionMod
```

Desktop compile:

```powershell
.\gradlew.bat desktop:classes
```

Broader test task:

```powershell
.\gradlew.bat tests:test
```

### Useful Runtime Logs

Original debug output:

```text
Loaded buildings = 100
Contains Railway Station = false
null

Loaded buildings = 124
Contains Railway Station = false
null

Loaded 4 rulesets in 196ms
```

Interpretation:

The loader was reading base ruleset building files, not UEM's one-building file.

Final verification output:

```text
BUILD SUCCESSFUL
```

from:

```powershell
.\gradlew.bat tests:test --tests com.unciv.testing.BasicTests.uemLoadsRailwayStationAsExtensionMod
```

### Useful Breakpoints

Recommended breakpoints for future ruleset loading issues:

- `DesktopLauncher.main()`
- `UncivGame.create()`
- `RulesetCache.loadRulesets()`
- `RulesetCache.loadSingleRuleset()`
- `Ruleset.load(folderHandle)`
- `RulesetFile.Buildings.file()`
- `Ruleset.add(ruleset)`
- `RulesetCache.getComplexRuleset()`
- `CivilopediaCategories.Building.getCategoryIterator`

### Useful Classes

- `RulesetCache`
- `Ruleset`
- `RulesetFile`
- `Building`
- `ModOptions`
- `ModCompatibility`
- `GameParameters`
- `GameStarter`
- `GameInfo`
- `CivilopediaCategories`
- `ICivilopediaText`

### Useful Call Chains

Startup load:

```text
DesktopLauncher.main()
-> DesktopGame(...)
-> UncivGame.create()
-> RulesetCache.loadRulesets()
```

Built-in ruleset load:

```text
RulesetCache.loadRulesets()
-> BaseRuleset.entries
-> loadBuiltinRuleset()
-> Ruleset.load("jsons/<BaseRuleset.fullName>")
```

Extension mod load:

```text
RulesetCache.loadRulesets()
-> getModsFolder().list()
-> loadSingleRuleset(modFolder)
-> Ruleset.load(modFolder.child("jsons"))
```

Combined ruleset:

```text
GameParameters(baseRuleset = "Civ V - Gods & Kings", mods = ["UEM"])
-> RulesetCache.getComplexRuleset()
-> Ruleset.add(Civ V - Gods & Kings)
-> Ruleset.add(UEM)
-> combined ruleset
```

Civilopedia:

```text
combinedRuleset.buildings
-> CivilopediaCategories.Building
-> Railway Station
```

