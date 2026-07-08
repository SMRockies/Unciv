package com.unciv.testing

import com.unciv.json.json
import com.unciv.logic.GameInfo
import com.unciv.logic.city.CityConstructions
import com.unciv.logic.map.HexCoord
import com.unciv.models.metadata.BaseRuleset
import com.unciv.models.ruleset.Building
import com.unciv.models.ruleset.RulesetCache
import com.unciv.models.stats.INamed
import com.unciv.ui.screens.civilopediascreen.CivilopediaCategories
import org.junit.Assert
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Sprint 3.2 — Railway Station production readiness tests.
 *
 * Verifies:
 *  - Railway Station loads from UEM extension mod
 *  - Correct properties (cost, maintenance, requiredTech)
 *  - Construction lifecycle (build → store in city)
 *  - Persistence (save/reload round-trip)
 */
@RunWith(GdxTestRunner::class)
class UEMBuildingTests {

    @Before
    fun setUp() {
        if (RulesetCache.isEmpty())
            RulesetCache.loadRulesets(consoleMode = true, noMods = false)
    }

    // ─── Milestone 3.2.4 — Regression ───────────────────────────────────────

    @Test
    fun uemModHasRailwayStation() {
        val uem = RulesetCache["UEM"]
        Assert.assertNotNull("UEM should load from mods/UEM/jsons", uem)
        Assert.assertFalse("UEM should not be a base ruleset", uem!!.modOptions.isBaseRuleset)
        Assert.assertTrue("UEM Buildings.json should define Railway Station",
            uem.buildings.containsKey("Railway Station"))
    }

    @Test
    fun railwayStationHasCorrectJsonProperties() {
        val uem = RulesetCache["UEM"]!!
        val station = uem.buildings["Railway Station"]!!
        Assert.assertEquals("Railroads", station.requiredTech)
        Assert.assertEquals(300, station.cost)
        Assert.assertEquals(3, station.maintenance)
    }

    @Test
    fun combinedRulesetIncludesRailwayStationAndAllBaseBuildings() {
        val baseRuleset = RulesetCache[BaseRuleset.Civ_V_GnK.fullName]!!
        val combined = RulesetCache.getComplexRuleset(
            linkedSetOf("UEM"), BaseRuleset.Civ_V_GnK.fullName)

        Assert.assertTrue("G&K buildings preserved",
            combined.buildings.keys.containsAll(baseRuleset.buildings.keys))
        Assert.assertTrue("Railway Station in combined",
            combined.buildings.containsKey("Railway Station"))

        val station = combined.buildings["Railway Station"]!!
        Assert.assertEquals("Railroads", station.requiredTech)
        Assert.assertEquals(300, station.cost)
        Assert.assertEquals(3, station.maintenance)

        val cpBuildings = CivilopediaCategories.Building
            .getCategoryIterator(combined, null)
        Assert.assertTrue("Civilopedia not empty", cpBuildings.isNotEmpty())
        Assert.assertTrue("Railway Station in Civilopedia",
            cpBuildings.any { (it as? INamed)?.name == "Railway Station" })
    }

    // ─── Milestone 3.2.1 & 3.2.2 — Construction Lifecycle ──────────────────

    @Test
    fun railwayStationStoresInCity() {
        val game = TestGame()
        val station = addRailwayStationToRuleset(game)
        val civ = game.addCiv()
        val city = game.addCity(civ, game.getTile(HexCoord.Zero))

        city.cityConstructions.addBuilding(station)

        Assert.assertTrue("isBuilt true after addBuilding",
            city.cityConstructions.isBuilt("Railway Station"))
        Assert.assertTrue("builtBuildings contains Railway Station",
            city.cityConstructions.builtBuildings.contains("Railway Station"))
    }

    @Test
    fun railwayStationConstructMethodStoresInCity() {
        val game = TestGame()
        val station = addRailwayStationToRuleset(game)
        val civ = game.addCiv()
        val city = game.addCity(civ, game.getTile(HexCoord.Zero))

        station.construct(city.cityConstructions)

        Assert.assertTrue("isBuilt true after construct()",
            city.cityConstructions.isBuilt("Railway Station"))
    }

    @Test
    fun railwayStationRejectedWhenTechNotResearched() {
        val game = TestGame()
        val station = addRailwayStationToRuleset(game)
        val civ = game.addCiv()
        val city = game.addCity(civ, game.getTile(HexCoord.Zero))

        val reasons = station.getRejectionReasons(city.cityConstructions)
        val techRejection = reasons.firstOrNull { it.type.name == "RequiresTech" }

        Assert.assertNotNull("RequiresTech rejection when Railroads not researched",
            techRejection)
    }

    // ─── Milestone 3.2.3 — Persistence ──────────────────────────────────────

    @Test
    fun railwayStationAppearsInSerializedJson() {
        val game = TestGame()
        val station = addRailwayStationToRuleset(game)
        val civ = game.addCiv()
        val city = game.addCity(civ, game.getTile(HexCoord.Zero))
        city.cityConstructions.addBuilding(station)

        val json = json().toJson(game.gameInfo)
        Assert.assertFalse("JSON not empty", json.isEmpty())
        Assert.assertTrue("Serialized JSON contains 'Railway Station'",
            json.contains("Railway Station"))
    }

    @Test
    fun railwayStationBuiltBuildingsSurvivesJsonRoundTrip() {
        val game = TestGame()
        val station = addRailwayStationToRuleset(game)
        val civ = game.addCiv()
        val city = game.addCity(civ, game.getTile(HexCoord.Zero))
        city.cityConstructions.addBuilding(station)

        // Serialize and deserialize the CityConstructions directly
        val json = json().toJson(city.cityConstructions)
        val deserialized = json().fromJson(CityConstructions::class.java, json)

        Assert.assertTrue("builtBuildings survives JSON round-trip",
            deserialized.builtBuildings.contains("Railway Station"))
    }

    // ─── Helpers ────────────────────────────────────────────────────────────

    private fun addRailwayStationToRuleset(game: TestGame): Building {
        val station = Building().apply {
            name = "Railway Station"
            cost = 300
            maintenance = 3
            requiredTech = "Railroads"
            ruleset = game.gameInfo.ruleset
        }
        game.gameInfo.ruleset.buildings["Railway Station"] = station
        return station
    }
}
