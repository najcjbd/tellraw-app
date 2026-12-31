package com.tellraw.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** 复核审计报告中的选择器求值问题。 */
class SelectorEvaluatorAuditTest {

    private val stone5 = GridItem("minecraft:stone", 5)
    private val diamond = GridItem("minecraft:diamond", 1)

    private fun eval(
        selector: String,
        entities: List<GridEntity>,
        edition: String = "java",
        origin: Triple<Double, Double, Double> = Triple(0.0, -60.0, 0.0)
    ) = SelectorEvaluator.evaluate(selector, entities, origin = origin, edition = edition)

    @Test
    fun hasitemArrayRequiresAllObjects() {
        val onlyStone = GridEntity(
            "a", "minecraft:player",
            items = mapOf("hotbar.0" to stone5)
        )
        val both = onlyStone.copy(uid = "b", items = mapOf("hotbar.0" to stone5, "hotbar.1" to diamond))

        val r = eval("@a[hasitem=[{item=stone},{item=diamond}]]", listOf(onlyStone, both), edition = "bedrock")
        assertEquals(listOf("b"), r.matched.map { it.uid })
    }

    @Test
    fun randomSelectorsUseProvidedRandom() {
        val p1 = GridEntity("p1", "minecraft:player")
        val p2 = GridEntity("p2", "minecraft:player")
        val r = SelectorEvaluator.evaluate(
            "@r", listOf(p1, p2), random = Random(1234)
        )
        assertEquals(1, r.matched.size)
        val limited = SelectorEvaluator.evaluate(
            "@a[sort=random,limit=1]", listOf(p1, p2), random = Random(5678)
        )
        assertEquals(1, limited.matched.size)
    }

    @Test
    fun mainInventorySlotTranslationMatchesNbtSlot() {
        val item = GridItem("minecraft:netherite_ingot")
        val p = GridEntity("p", "minecraft:player", items = mapOf("inventory.21" to item))
        val hasitem = eval(
            "@a[hasitem={item=netherite_ingot,location=slot.inventory,slot=12}]",
            listOf(p),
            edition = "bedrock"
        )
        assertEquals(listOf("p"), hasitem.matched.map { it.uid })
        val items = GridConditionEvaluator.evaluate(
            "if items entity @s inventory.12 minecraft:netherite_ingot",
            p, listOf(p)
        )
        assertTrue(items.ok)
    }

    @Test
    fun playerMainhandIsSelectedItemNotEquipment() {
        val sword = GridItem("minecraft:diamond_sword")
        val player = GridEntity(
            "p", "minecraft:player",
            items = mapOf("weapon.mainhand" to sword)
        )
        val zombie = GridEntity(
            "z", "minecraft:zombie",
            items = mapOf("weapon.mainhand" to sword)
        )
        assertEquals(
            listOf("p"),
            eval(
                "@a[nbt={SelectedItem:{id:\"minecraft:diamond_sword\"}}]",
                listOf(player, zombie)
            ).matched.map { it.uid }
        )
        assertTrue(
            eval(
                "@a[nbt={equipment:{mainhand:{id:\"minecraft:diamond_sword\"}}}]",
                listOf(player)
            ).matched.isEmpty()
        )
        assertEquals(
            listOf("z"),
            eval(
                "@e[nbt={equipment:{mainhand:{id:\"minecraft:diamond_sword\"}}}]",
                listOf(player, zombie)
            ).matched.map { it.uid }
        )
        assertTrue(
            eval(
                "@e[nbt={SelectedItem:{id:\"minecraft:diamond_sword\"}}]",
                listOf(zombie)
            ).matched.isEmpty()
        )
    }

    @Test
    fun scoreRangeMatches() {
        val z = GridEntity("z", "minecraft:zombie", scores = mapOf("hp" to 5))
        assertTrue(eval("@e[scores={hp=1..5}]", listOf(z)).matched.isNotEmpty())
        assertTrue(eval("@e[scores={hp=6..}]", listOf(z)).matched.isEmpty())
        assertTrue(eval("@e[scores={hp=..4}]", listOf(z)).matched.isEmpty())
        assertTrue(eval("@e[scores={hp=!1..5}]", listOf(z)).matched.isEmpty())
        assertTrue(eval("@e[scores={hp=!6..}]", listOf(z)).matched.isNotEmpty())
    }

    @Test
    fun gamemodeAndLevelExcludeNonPlayers() {
        val zombie = GridEntity("z", "minecraft:zombie")
        val p = GridEntity("p", "minecraft:player", gamemode = "creative", level = 30)
        assertEquals(listOf("p"), eval("@e[gamemode=creative]", listOf(zombie, p)).matched.map { it.uid })
        assertTrue(eval("@e[gamemode=creative]", listOf(zombie)).matched.isEmpty())
        assertEquals(listOf("p"), eval("@e[level=20..40]", listOf(zombie, p)).matched.map { it.uid })
        assertTrue(eval("@e[level=20..40]", listOf(zombie)).matched.isEmpty())
        // 反选也不能把非玩家选进来
        assertTrue(eval("@e[gamemode=!creative]", listOf(zombie)).matched.isEmpty())
        assertTrue(eval("@e[level=!20..40]", listOf(zombie)).matched.isEmpty())
        // 玩家只是没填该字段：按“未设置、未参与筛选”处理，不应误杀
        val unknownPlayer = GridEntity("u", "minecraft:player")
        assertTrue(eval("@e[gamemode=creative]", listOf(unknownPlayer)).matched.isNotEmpty())
        assertTrue(eval("@e[level=20..40]", listOf(unknownPlayer)).matched.isNotEmpty())
    }

    @Test
    fun bedrockCOrdersByDistance() {
        val near = GridEntity("n", "minecraft:zombie", x = 1.0)
        val mid = GridEntity("m", "minecraft:zombie", x = 5.0)
        val far = GridEntity("f", "minecraft:zombie", x = 10.0)
        val list = listOf(far, mid, near)   // 故意乱序

        assertEquals(
            listOf("n", "m"),
            eval("@e[c=2]", list, edition = "bedrock").matched.map { it.uid }
        )
        assertEquals(
            listOf("f", "m"),
            eval("@e[c=-2]", list, edition = "bedrock").matched.map { it.uid }
        )
    }

    @Test
    fun bedrockRWithTypeCanSelectNonPlayers() {
        val p = GridEntity("p", "minecraft:player")
        val z = GridEntity("z", "minecraft:zombie")
        val r = eval("@r[type=zombie]", listOf(p, z), edition = "bedrock")
        assertEquals(listOf("z"), r.matched.map { it.uid })
    }

    @Test
    fun hasitemSlotRangeAndNegatedQuantity() {
        val e = GridEntity(
            "a", "minecraft:player",
            items = mapOf(
                "hotbar.0" to GridItem("minecraft:stone", 5),
                "hotbar.5" to GridItem("minecraft:diamond", 1)
            )
        )
        // slot=0..2 只覆盖 hotbar.0..2，diamond 在 5
        assertTrue(eval("@a[hasitem={item=diamond,location=slot.hotbar,slot=0..2}]", listOf(e), edition = "bedrock").matched.isEmpty())
        assertTrue(eval("@a[hasitem={item=diamond,location=slot.hotbar,slot=5}]", listOf(e), edition = "bedrock").matched.isNotEmpty())
        // quantity=!5：stone 正好 5，不应匹配；!6 应匹配
        assertTrue(eval("@a[hasitem={item=stone,location=slot.hotbar,slot=0,quantity=!5}]", listOf(e), edition = "bedrock").matched.isEmpty())
        assertTrue(eval("@a[hasitem={item=stone,location=slot.hotbar,slot=0,quantity=!6}]", listOf(e), edition = "bedrock").matched.isNotEmpty())
    }

    @Test
    fun hasitemQuantityZeroMeansNone() {
        val e = GridEntity(
            "a", "minecraft:player",
            items = mapOf("hotbar.0" to stone5)
        )
        assertTrue(
            eval("@a[hasitem={item=diamond,quantity=0}]", listOf(e), edition = "bedrock")
                .matched.isNotEmpty()
        )
        assertTrue(
            eval("@a[hasitem={item=stone,quantity=0}]", listOf(e), edition = "bedrock")
                .matched.isEmpty()
        )
    }

    @Test
    fun quantityZeroDotDotDoesNotFilter() {
        val withStone = GridEntity("a", "minecraft:player", items = mapOf("hotbar.0" to stone5))
        val empty = GridEntity("b", "minecraft:player")
        val r = eval(
            "@a[hasitem={item=stone,quantity=0..}]",
            listOf(withStone, empty),
            edition = "bedrock"
        )
        assertEquals(listOf("a", "b"), r.matched.map { it.uid }.sorted())
    }

    @Test
    fun singleSlotLocationAcceptsNumericZero() {
        val e = GridEntity(
            "a", "minecraft:player",
            items = mapOf("armor.head" to GridItem("minecraft:diamond_helmet"))
        )
        assertTrue(
            eval("@a[hasitem={item=diamond_helmet,location=slot.armor.head,slot=0}]", listOf(e), edition = "bedrock")
                .matched.isNotEmpty()
        )
        assertTrue(
            eval("@a[hasitem={item=diamond_helmet,location=slot.armor.head,slot=1}]", listOf(e), edition = "bedrock")
                .matched.isEmpty()
        )
        assertTrue(
            eval("@a[hasitem={item=diamond_helmet,location=slot.armor.head,slot=0,quantity=0}]", listOf(e), edition = "bedrock")
                .matched.isEmpty()
        )
    }

    @Test
    fun negativeLimitDoesNotCrash() {
        val z = GridEntity("z", "minecraft:zombie")
        val r = eval("@e[limit=-1]", listOf(z))
        assertTrue(r.matched.isEmpty())
        assertTrue(r.notes.isNotEmpty())
    }

    @Test
    fun zeroLimitIsInvalidInJava() {
        val z = GridEntity("z", "minecraft:zombie")
        val r = eval("@e[limit=0]", listOf(z))
        assertTrue(r.matched.isEmpty())
        assertTrue(r.notes.any { it.contains("正整数") })
    }

    @Test
    fun predicateIDsMatchWithOrWithoutNamespaceOnEitherSide() {
        val p = GridEntity("p", "minecraft:player", predicates = setOf("is_sneaking"))
        assertEquals(listOf("p"), eval("@a[predicate=minecraft:is_sneaking]", listOf(p)).matched.map { it.uid })
    }

    @Test
    fun javaBoatVariantsAreNotEquivalentTypes() {
        val oak = GridEntity("o", "minecraft:oak_boat")
        val spruce = GridEntity("s", "minecraft:spruce_boat")
        val r = eval("@e[type=oak_boat]", listOf(oak, spruce), edition = "java")
        assertEquals(listOf("o"), r.matched.map { it.uid })
        val bad = eval("@a[nbt={Health:}]", listOf(steve5()), edition = "java")
        assertTrue(bad.neutral)
    }

    private fun steve5() = GridEntity("p", "minecraft:player")

    @Test
    fun relativeCoordinatesAreParsedOnceForAllCandidates() {
        val e1 = GridEntity("e1", "minecraft:zombie", x = 15.0, y = -60.0, z = 0.0)
        val e2 = GridEntity("e2", "minecraft:zombie", x = 0.0, y = -60.0, z = 0.0)
        val r = SelectorEvaluator.evaluate(
            "@e[x=~10,distance=..10]", listOf(e1, e2),
            origin = Triple(0.0, -60.0, 0.0)
        )
        assertEquals(listOf("e1", "e2"), r.matched.map { it.uid }.sorted())
    }

    @Test
    fun nameParameterAcceptsJsonTextComponent() {
        val p = GridEntity("p", "minecraft:player", name = "Steve")
        val r = SelectorEvaluator.evaluate("@a[name={\"text\":\"Steve\"}]", listOf(p))
        assertEquals(listOf("p"), r.matched.map { it.uid })
    }

}
