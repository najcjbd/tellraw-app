package com.tellraw.app.model

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class GridEntityStoreTest {

    @Test
    fun tagsAndScoresParsing() {
        val e = EditableGridEntity(tags = "a, b，c", scores = "kills=3,deaths=x,empty=")
        assertEquals(setOf("a", "b", "c"), e.tagSet())
        assertEquals(mapOf("kills" to 3), e.scoreMap())
    }

    @Test
    fun toGridEntityFillsFamiliesAndDefaults() {
        val e = EditableGridEntity(id = "zombie", y = -60.0)
        val g = e.toGridEntity()
        assertEquals("minecraft:zombie", g.id)
        assertEquals(-60.0, g.y, 0.0)
        assertTrue(g.families.isNotEmpty())
    }

    @Test
    fun equipmentAndInventoryParsing() {
        val e = EditableGridEntity(
            equipment = "head=diamond_helmet,mainhand=diamond_sword,offhand=shield",
            inventory = "0=stone x64,hotbar.1=bread*3"
        )
        val items = e.itemMap()
        assertEquals(GridItem("minecraft:diamond_helmet"), items["armor.head"])
        assertEquals(GridItem("minecraft:diamond_sword"), items["weapon.mainhand"])
        assertEquals(GridItem("minecraft:shield"), items["weapon.offhand"])
        assertEquals(GridItem("minecraft:stone", 64), items["hotbar.0"])
        assertEquals(GridItem("minecraft:bread", 3), items["hotbar.1"])
        val dmg = EditableGridEntity(inventory = "0=diamond_sword x1 d=5").itemMap()
        assertEquals(GridItem("minecraft:diamond_sword", 1, 5), dmg["hotbar.0"])
        val comp = EditableGridEntity(
            inventory = """0=diamond_sword x1 {minecraft:custom_data:{id:"test:bar"}}"""
        ).itemMap()["hotbar.0"]
        assertTrue(comp?.components?.containsKey("minecraft:custom_data") == true)
        assertEquals(GridItem("minecraft:dirt"), EditableGridEntity(inventory = "12=dirt").itemMap()["inventory.12"])
    }

    @Test
    fun gamemodeLevelRotationParsing() {
        val g = EditableGridEntity(
            gamemode = "creative", level = "30", rotationX = "-45.5", rotationY = "90"
        ).toGridEntity()
        assertEquals("creative", g.gamemode)
        assertEquals(30, g.level)
        assertEquals(-45.5, g.rotationX!!, 0.0)
        assertEquals(90.0, g.rotationY!!, 0.0)
        // 空值 = 未设置
        val empty = EditableGridEntity().toGridEntity()
        assertNull(empty.gamemode)
        assertNull(empty.level)
        assertNull(empty.rotationX)
    }

    @Test
    fun bedrockParticleEffectsListParsingAndValidation() {
        val compact = EditableGridEntity(
            particleEffects = "digging=minecraft:warden_dig, sparkle=minecraft:villager_happy"
        )
        assertEquals(
            mapOf("digging" to "minecraft:warden_dig", "sparkle" to "minecraft:villager_happy"),
            compact.particleEffectMap()
        )
        assertEquals(emptyList<String>(), compact.particleEffectIssues())
        assertEquals(compact.particleEffectMap(), compact.toGridEntity().particleEffects)

        val json = EditableGridEntity(
            particleEffects = """{"nectar_dripping":"minecraft:nectar_drip_particle"}"""
        )
        assertEquals(mapOf("nectar_dripping" to "minecraft:nectar_drip_particle"), json.particleEffectMap())
        assertEquals(emptyList<String>(), json.particleEffectIssues())

        val bad = EditableGridEntity(particleEffects = "digging=warden_dig")
        assertTrue(bad.particleEffectIssues().any { it.contains("缺少命名空间") })
        val badJson = EditableGridEntity(particleEffects = "{not json")
        assertTrue(badJson.particleEffectIssues().any { it.contains("无法解析") })
    }

    @Test
    fun storeRoundTrip() {
        val dir = Files.createTempDirectory("grid").toFile()
        val file = File(dir, "grid_entities.json")
        val store = GridEntityStore(file)
        val list = listOf(
            EditableGridEntity(uid = "u1", id = "minecraft:player", name = "Steve", x = 1.0, z = -2.0),
            EditableGridEntity(uid = "u2", id = "minecraft:zombie", tags = "monster", x = 3.0,
                particleEffects = "digging=minecraft:warden_dig")
        )
        store.save(list)
        val loaded = store.load()
        assertEquals(2, loaded.size)
        assertEquals("Steve", loaded[0].name)
        assertEquals("monster", loaded[1].tags)
        assertEquals("digging=minecraft:warden_dig", loaded[1].particleEffects)
        assertEquals(-60.0, loaded[1].y, 0.0)
    }

    @Test
    fun corruptFileFallsBackToEmpty() {
        val dir = Files.createTempDirectory("grid").toFile()
        val file = File(dir, "grid.json")
        file.writeText("not json")
        assertTrue(GridEntityStore(file).load().isEmpty())
    }

    @Test
    fun nullJsonElementsAndMixedCaseIdsAreSanitized() {
        val dir = Files.createTempDirectory("gridnull").toFile()
        val f = File(dir, "entities.json")
        f.writeText("""[null,{"uid":"u1","id":" Zombie ","name":null},{"uid":"u2","id":"minecraft:player"}]""")
        val list = GridEntityStore(f).load()
        assertEquals(2, list.size)
        assertEquals("minecraft:zombie", list[0].toGridEntity().id)
        val cf = File(dir, "custom.json")
        cf.writeText("""[null,{"id":"p1","displayName":"Steve"}]""")
        assertEquals(1, CustomEntityStore(cf).load().size)
    }
}
