package com.tellraw.app.util

import com.tellraw.app.model.*
import com.tellraw.app.util.ExecuteConverter.Direction
import com.tellraw.app.util.TextComponentHelper.ComponentStyle
import com.tellraw.app.util.TextComponentHelper.ComponentType
import com.tellraw.app.util.TextComponentHelper.TextComponent
import org.junit.Assert.*
import org.junit.Test

class AuditRound7Test {

    @Test
    fun styledTextMarkerFastPathKeepsStyle() {
        val comp = TextComponent(ComponentType.TEXT, "Hi", style = ComponentStyle(color = "red"))
        val markers = TextComponentHelper.componentsToText(listOf(comp))
        val java = TextFormatter.convertToJavaJson(markers)
        assertTrue(java, java.contains("\"color\":\"red\""))
        val bedrock = TextFormatter.convertToBedrockJson(markers)
        assertTrue(bedrock, bedrock.contains("§cHi"))
    }

    @Test
    fun localCoordinatesUseCorrectUpVector() {
        val p = GridEntity("p", "minecraft:player")
        val world = GridConditionEvaluator.GridWorld(
            blocks = mapOf("0,-60,-1" to GridConditionEvaluator.GridBlock("minecraft:stone"))
        )
        val up = GridCommandPlanParser.evaluateChain(
            "positioned 0 -60 0 rotated 0 -45 if block ^ ^1 ^ minecraft:stone",
            "@a", listOf(p), world = world
        )
        assertNotNull(up)
        assertEquals(listOf("p"), up!!.matched.map { it.uid })

        val world2 = GridConditionEvaluator.GridWorld(
            blocks = mapOf("0,-60,1" to GridConditionEvaluator.GridBlock("minecraft:stone"))
        )
        val fwd = GridCommandPlanParser.evaluateChain(
            "positioned 0 -60 0 if block ^ ^ ^1 minecraft:stone",
            "@a", listOf(p), world = world2
        )
        assertNotNull(fwd)
        assertEquals(listOf("p"), fwd!!.matched.map { it.uid })
    }

    @Test
    fun selectorRejectsInvalidSyntaxLikeRealGame() {
        val e = GridEntity("e", "minecraft:zombie")
        val p = GridEntity("p", "minecraft:player", gamemode = "survival")
        val spec = GridEntity("s", "minecraft:player", gamemode = "spectator")
        assertTrue(SelectorEvaluator.evaluate("@e[sort=bogus]", listOf(e)).matched.isEmpty())
        assertTrue(SelectorEvaluator.evaluate("@e[limit=1]", listOf(e), edition = "bedrock").matched.isEmpty())
        assertTrue(SelectorEvaluator.evaluate("@e[sort=nearest]", listOf(e), edition = "bedrock").matched.isEmpty())
        assertTrue(SelectorEvaluator.evaluate("@e[c=0]", listOf(e), edition = "bedrock").matched.isEmpty())
        assertTrue(SelectorEvaluator.evaluate("@e[distance=abc]", listOf(e)).matched.isEmpty())
        assertTrue(SelectorEvaluator.evaluate("@e[x=abc]", listOf(e)).matched.isEmpty())
        assertTrue(SelectorEvaluator.evaluate("@a[scores={foo=abc}]", listOf(p)).matched.isEmpty())
        // Bedrock m=d 是 default（按生存近似），不是 spectator
        assertEquals(listOf("p"), SelectorEvaluator.evaluate("@a[m=d]", listOf(p, spec), edition = "bedrock").matched.map { it.uid })
        assertEquals(listOf("s"), SelectorEvaluator.evaluate("@a[m=spectator]", listOf(p, spec), edition = "bedrock").matched.map { it.uid })
    }

    @Test
    fun executeUnlessWithExtraSelectorParamDoesNotMisgroup() {
        val reminders = mutableListOf<String>()
        val out = ExecuteConverter.convertExecutePrefix(
            "execute unless entity @s[tag=admin,nbt={SelectedItem:{id:\"minecraft:diamond\"}}] run say hi",
            Direction.JAVA_TO_BEDROCK, reminders
        ).orEmpty()
        assertFalse(out, out.contains("quantity=0"))
        assertTrue(reminders.toString(), reminders.any { it.contains("无法") || it.contains("舍弃") })
    }

    @Test
    fun reverseDataMapsPlayerInventoryEquipmentSlots() {
        val reminders = mutableListOf<String>()
        val out = ExecuteConverter.convertExecutePrefix(
            "execute if data entity @s {Inventory:[{Slot:103b,id:\"minecraft:diamond_helmet\"}]} run say hi",
            Direction.JAVA_TO_BEDROCK, reminders
        ).orEmpty()
        assertTrue(out, out.contains("slot.armor.head"))
    }

    @Test
    fun stackCountAndTagConvertBothDirections() {
        val modern = ExecCondSupport.rewriteLegacyTag(
            """{id:"minecraft:diamond_sword",Count:2b,tag:{Damage:1b}}"""
        ).first
        assertTrue(modern, modern.contains("count:2"))
        assertTrue(modern, modern.contains("minecraft:damage"))
        assertFalse(modern, modern.contains("Count:"))

        val back = ExecCondSupport.rewriteModernComponents(
            """{id:"minecraft:diamond_sword",count:2,components:{"minecraft:damage":1}}"""
        )
        assertTrue(back.text, back.text.contains("Count:2b"))
        assertTrue(back.text, back.text.contains("tag:{Damage:1}"))
    }

    @Test
    fun versionDiffRecognizesQuotedKeysAndRejectsFakeKeys() {
        assertEquals(VersionDiff.InputShape.ONLY_LEGACY, VersionDiff.shapeOf("""{id:"x","tag":{"Damage":1b}}"""))
        assertEquals(VersionDiff.InputShape.ONLY_MODERN, VersionDiff.shapeOf("""{id:"x","components":{"minecraft:damage":1}}"""))
        assertEquals(VersionDiff.InputShape.NEITHER, VersionDiff.shapeOf("""{foo-tag:{x:1}}"""))
        assertFalse(VersionDiff.hasEquipmentMarker("""{foo-equipment:{x:1}}"""))
        assertTrue(VersionDiff.hasEquipmentMarker("""{equipment:{head:{}}}"""))
    }

    @Test
    fun canBreakReverseDoesNotLeakStateTag() {
        val legacy = VersionDiff.modernComponentsToLegacyTag(
            """can_break:{blocks:["minecraft:stone"],state:{}}"""
        )!!.first
        assertEquals("""CanDestroy:["minecraft:stone"]""", legacy)
        assertFalse(legacy, legacy.contains("state"))
    }

    @Test
    fun versionSpecOverflowReturnsNull() {
        assertNull(VersionSpec.parse("1.99999999999999999999"))
        assertNull(VersionSpec.parse("java:99999999999999999999.1"))
    }

    @Test
    fun snbtListMatchingBacktracksAndLenientParserPreservesStrings() {
        val q = SnbtLite.parseCompound("""{Items:[{id:"minecraft:diamond"},{id:"minecraft:diamond",Count:2}]}""")!!
        val a = SnbtLite.parseCompound("""{Items:[{id:"minecraft:diamond",Count:2},{id:"minecraft:diamond"}]}""")!!
        assertTrue(SnbtLite.matches(SnbtLite.Value.Compound(q), SnbtLite.Value.Compound(a)))

        val parsed = SnbtLite.parseCompoundLenient("""{minecraft:custom_data:{a:1},b:"x,foo:bar:y"}""")
        assertNotNull(parsed)
        assertEquals("x,foo:bar:y", (parsed!!["b"] as SnbtLite.Value.Str).v)
        assertTrue(parsed.containsKey("minecraft:custom_data"))
    }

    @Test
    fun removedFeatureDetectorSkipsScoreboardObjectiveNames() {
        assertNull(RemovedFeatureDetector.detect("@a[scores={map_color=1}]"))
        assertNull(RemovedFeatureDetector.detect("@a[scores={swing_animation=1..}]"))
        assertNotNull(RemovedFeatureDetector.detect("{map_color:123}"))
    }

    @Test
    fun targetVersionPlannerScansExecutePrefixSelectorsAndSlotSources() {
        assertTrue(FeatureGate.Feature.AT_N in TargetVersionPlanner.featuresUsedBy(null, "execute as @n run"))
        assertTrue(FeatureGate.Feature.FAMILY_PARAM in TargetVersionPlanner.featuresUsedBy("@a[family=undead]", null))
        val slotSource = TargetVersionPlanner.featuresUsedBy(
            null,
            """execute if items entity @s {type:"filtered",slot_source:{type:"slot_range",slots:"weapon"}} minecraft:diamond"""
        )
        assertTrue(slotSource.toString(), FeatureGate.Feature.EXECUTE_ITEMS_SLOT_SOURCE in slotSource)
        val p = TargetVersionPlanner.plan(VersionSpec.parse("java:26.2"), slotSource)
        assertTrue(p.notes.toString(), p.notes.any { it.contains("EXECUTE_ITEMS_SLOT_SOURCE") })
    }

    @Test
    fun knownNbtValidatesRangesAndPreservesInvalidQuickOriginal() {
        val byteSpec = KnownNbt.Spec("Color", "Color", KnownNbt.Kind.BYTE)
        assertNull(KnownNbt.nbtTextOf(byteSpec, "300"))
        val floatSpec = KnownNbt.Spec("Health", "Health", KnownNbt.Kind.FLOAT)
        assertNull(KnownNbt.nbtTextOf(floatSpec, "NaN"))
        val cloud = KnownNbt.specsFor("minecraft:area_effect_cloud")
        assertTrue(cloud.first { it.key == "Duration" }.kind == KnownNbt.Kind.INT32)
        val merged = KnownNbt.merge("""NoAI:1b,Health:20.0f""", mapOf("NoAI" to "maybe", "Health" to "25"))
        requireNotNull(merged)
        assertTrue(merged, merged.contains("NoAI:1b"))
        assertTrue(merged, merged.contains("Health:25.0f"))
    }

    @Test
    fun commandParserKeepsStyleAcrossEmptyArrayAndPreservesObjectSeparator() {
        val parsed = CommandInputParser.parse("""[{"text":"§cRed"},{"extra":[]},{"text":"plain"}]""")!!
        assertTrue(parsed.components.any { it.type == ComponentType.TEXT && it.content == "§r" })

        val nbt = CommandInputParser.parse("""{"nbt":"Inventory","entity":"@s","separator":{"text":"; "}}""")!!
        assertTrue(nbt.javaJson, nbt.javaJson.contains("\"separator\""))
        assertTrue(nbt.javaJson, nbt.javaJson.contains("; "))
    }

    @Test
    fun gridNbtUsesVersionAwarePlayerEquipmentShape() {
        val p = GridEntity(
            "p", "minecraft:player",
            items = mapOf(
                "weapon.mainhand" to GridItem("minecraft:diamond_sword", 1),
                "armor.head" to GridItem("minecraft:diamond_helmet", 1)
            )
        )
        val v1204 = VersionSpec.parse("java:1.20.4")
        val old = SelectorEvaluator.evaluate(
            """@a[nbt={Inventory:[{Slot:103b,id:"minecraft:diamond_helmet"}]}]""",
            listOf(p), target = v1204
        )
        assertEquals(listOf("p"), old.matched.map { it.uid })
        val oldEquip = SelectorEvaluator.evaluate(
            """@a[nbt={equipment:{head:{id:"minecraft:diamond_helmet"}}}]""",
            listOf(p), target = v1204
        )
        assertTrue(oldEquip.matched.isEmpty())

        val v1215 = VersionSpec.parse("java:1.21.5")
        val modern = SelectorEvaluator.evaluate(
            """@a[nbt={equipment:{head:{id:"minecraft:diamond_helmet"}}}]""",
            listOf(p), target = v1215
        )
        assertEquals(listOf("p"), modern.matched.map { it.uid })
    }


}
