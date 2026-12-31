package com.tellraw.app.util

import com.google.gson.JsonParser
import com.tellraw.app.model.VersionSpec
import com.tellraw.app.util.ExecuteConverter.Direction
import com.tellraw.app.util.TextComponentHelper.ComponentType
import com.tellraw.app.util.TextComponentHelper.SubComponent
import com.tellraw.app.util.TextComponentHelper.SubComponentType
import com.tellraw.app.util.TextComponentHelper.TextComponent
import org.junit.Assert.*
import org.junit.Test

class AuditRound6Test {

    private fun bedrockWarnings(comp: List<TextComponent>): Pair<String, MutableList<String>> {
        val warnings = mutableListOf<String>()
        val out = TextComponentHelper.convertToBedrockJson(comp, warnings = warnings)
        return out to warnings
    }

    @Test
    fun styledSelectorWithArgumentDoesNotShiftSlotCount() {
        val parsed = CommandInputParser.parse(
            """{"translate":"x","with":[{"selector":"@s","color":"red"},{"text":"B"}]}"""
        )!!
        val (bedrock, warnings) = bedrockWarnings(parsed.components)
        val raw = JsonParser.parseString(bedrock).asJsonObject
            .getAsJsonArray("rawtext")[0].asJsonObject
            .getAsJsonObject("with").getAsJsonArray("rawtext")
        assertEquals(2, raw.size())
        assertEquals("@s", raw[0].asJsonObject.get("selector").asString)
        assertEquals("B", raw[1].asJsonObject.get("text").asString)
        assertTrue(warnings.toString(), warnings.any { it.contains("无法保留样式") })
    }

    @Test
    fun withTextAndExtraStayOneArgument() {
        val parsed = CommandInputParser.parse(
            """{"translate":"x","with":[{"text":"A","extra":[{"text":"B"}]}]}"""
        )!!
        val (bedrock, _) = bedrockWarnings(parsed.components)
        val raw = JsonParser.parseString(bedrock).asJsonObject
            .getAsJsonArray("rawtext")[0].asJsonObject
            .getAsJsonObject("with").getAsJsonArray("rawtext")
        assertEquals(1, raw.size())
        assertEquals("AB", raw[0].asJsonObject.get("text").asString)
    }

    @Test
    fun whitespaceOnlyWithArgumentIsKept() {
        val comp = TextComponent(
            ComponentType.TRANSLATE, "x",
            mutableListOf(SubComponent(SubComponentType.WITH, " "))
        )
        val java = TextComponentHelper.convertToJavaJson(listOf(comp))
        val arr = JsonParser.parseString(java).asJsonObject.getAsJsonArray("with")
        assertEquals(1, arr.size())
        assertEquals(" ", arr[0].asString)
    }

    @Test
    fun strayMarkerWithBackslashDoesNotUnescape() {
        val raw = "a\\b\u0FC8"
        val comps = TextComponentHelper.parseTextComponents(raw)
        assertEquals(1, comps.size)
        assertEquals(raw, comps[0].content)
    }

    @Test
    fun allTextFastPathPropagatesWarnings() {
        val warnings = mutableListOf<String>()
        TextComponentHelper.convertToJavaJson(
            listOf(TextComponent(ComponentType.TEXT, "§gX")),
            warnings = warnings,
            target = VersionSpec.parse("java:1.15.2")
        )
        assertTrue(warnings.toString(), warnings.any { it.contains("1.16") || it.contains("十六进制") })
    }

    @Test
    fun nestedExtraIsNormalizedOnlyOnce() {
        val parsed = CommandInputParser.parse(
            """[{"translate":"%s","with":[{"text":"§cA§lB","extra":[{"text":"§aC"}]}]}]"""
        )!!
        assertFalse(parsed.javaJson, parsed.javaJson.contains("§aC"))
        assertTrue(parsed.javaJson, parsed.javaJson.contains("\"color\":\"green\""))
    }

    @Test
    fun conditionalRawtextAllowsJavaTagNegationExclusion() {
        val raw = """{"rawtext":[
            {"translate":"%%2","with":{"rawtext":[{"selector":"@s[tag=!a]"},{"text":"A"}]}},
            {"translate":"%%2","with":{"rawtext":[{"selector":"@s[tag=b]"},{"text":"B"}]}}
        ]}"""
        val rows = ConditionalRawtextConverter.parse(raw)!!
        val commands = ConditionalRawtextConverter.toJava(rows)
        assertEquals(2, commands.size)
        assertTrue(commands[1], commands[1].contains("unless entity @s[tag=!a]"))
    }

    @Test
    fun executeModernNonPlayerMainhandUsesEquipment() {
        val reminders = mutableListOf<String>()
        val out = ExecuteConverter.convertExecutePrefix(
            "execute as @e[type=zombie,hasitem={item=diamond_sword,location=slot.weapon.mainhand}]",
            Direction.BEDROCK_TO_JAVA, reminders
        ).orEmpty()
        assertTrue(out, out.contains("equipment:{mainhand:"))
        assertFalse(out, out.contains("SelectedItem"))
    }

    @Test
    fun executeModifierAirExistenceFlipsToUnlessEntity() {
        val reminders = mutableListOf<String>()
        val out = ExecuteConverter.convertExecutePrefix(
            "execute as @a[nbt=equipment.head.id] run say hi",
            Direction.JAVA_TO_BEDROCK, reminders
        ).orEmpty()
        assertTrue(out, out.contains("as @a"))
        assertTrue(out, out.contains("unless entity @s[hasitem="))
        assertFalse(out, out.contains("as @a[hasitem={item=air"))
    }

    @Test
    fun executeModifierHasitemDataIsMapped() {
        val reminders = mutableListOf<String>()
        val out = ExecuteConverter.convertExecutePrefix(
            "execute as @e[type=zombie,hasitem={item=diamond_sword,location=slot.weapon.mainhand,data=5}]",
            Direction.BEDROCK_TO_JAVA, reminders
        ).orEmpty()
        assertTrue(out, out.contains("equipment:{mainhand:"))
        assertTrue(out, out.contains("\"minecraft:damage\":5"))
    }

    @Test
    fun rewriteLegacyTagDoesNotRewriteInsideGeneratedCustomData() {
        val (out, _) = ExecCondSupport.rewriteLegacyTag(
            """{id:"minecraft:stick",tag:{foo:1,tag:{bar:2},components:{x:1}}}"""
        )
        assertEquals(1, Regex("minecraft:custom_data").findAll(out).count())
        assertTrue(out, out.contains("tag:{bar:2}"))
    }

    @Test
    fun extraStyledChildRestoresParentStyleForFollowingSibling() {
        val parsed = CommandInputParser.parse(
            """{"translate":"x","with":[{"text":"A","color":"red","extra":[{"text":"B","color":"blue"},"C"]}]}"""
        )!!
        val (bedrock, _) = bedrockWarnings(parsed.components)
        val raw = JsonParser.parseString(bedrock).asJsonObject
            .getAsJsonArray("rawtext")[0].asJsonObject
            .getAsJsonObject("with").getAsJsonArray("rawtext")
        val text = raw[0].asJsonObject.get("text").asString
        // 外层红色 -> B 蓝色（结束后 §r 恢复红色）-> C 仍应为红色
        assertEquals("§cA§9B§r§cC§r", text)
    }

    @Test
    fun displayColorConvertsShapeBothWays() {
        val modern = VersionDiff.legacyTagBodyToComponents("display:{color:16711680}")
        assertTrue(modern, modern.contains("\"dyed_color\":{rgb:16711680}"))
        val legacy = VersionDiff.modernComponentsToLegacyTag("\"dyed_color\":{rgb:16711680}")!!.first
        assertTrue(legacy, legacy.contains("display:{color:16711680}"))
    }
}
