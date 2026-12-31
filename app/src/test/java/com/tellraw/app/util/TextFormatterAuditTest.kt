package com.tellraw.app.util

import com.google.gson.JsonParser
import com.tellraw.app.util.TextComponentHelper.ComponentType
import com.tellraw.app.util.TextComponentHelper.TextComponent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 复核审计报告中的 § 渲染/继承问题（纯 JVM）。 */
class TextFormatterAuditTest {

    private fun java(text: String, warnings: MutableList<String>? = null): String =
        TextFormatter.convertToJavaJson(text, context = null, warnings = warnings)

    @Test
    fun resetDoesNotInheritRootColor() {
        val root = JsonParser.parseString(java("§cA§rB")).asJsonObject
        assertEquals("A", root.get("text").asString)
        assertEquals("red", root.get("color").asString)
        val b = root.getAsJsonArray("extra")[0].asJsonObject
        assertEquals("B", b.get("text").asString)
        assertEquals("white", b.get("color").asString)
    }

    @Test
    fun colorCodeKeepsFormats() {
        val root = JsonParser.parseString(java("A§lB§cC")).asJsonObject
        val extra = root.getAsJsonArray("extra")
        val b = extra[0].asJsonObject
        assertEquals(true, b.get("bold").asBoolean)
        val c = extra[1].asJsonObject
        assertEquals("red", c.get("color").asString)
        assertEquals("§c 不能清除粗体", true, c.get("bold").asBoolean)
    }

    @Test
    fun boldRedIsRepresentableInEitherOrder() {
        for (text in listOf("§l§cX", "§c§lX")) {
            val root = JsonParser.parseString(java(text)).asJsonObject
            assertEquals(text, "X", root.get("text").asString)
            assertEquals(text, "red", root.get("color").asString)
            assertEquals(text, true, root.get("bold").asBoolean)
        }
    }

    @Test
    fun uppercaseSectionCodesAreRecognized() {
        val root = JsonParser.parseString(java("§AHello")).asJsonObject
        assertEquals("Hello", root.get("text").asString)
        assertEquals("green", root.get("color").asString)
    }

    @Test
    fun legacyHexColorIsWarned() {
        val warnings = mutableListOf<String>()
        java("§x§F§F§0§0§0§0Hi", warnings)
        assertTrue(warnings.joinToString(), warnings.any { it.contains("§x") })
    }

    @Test
    fun literalMarkersInTextComponentAreNotParsed() {
        val components = listOf(TextComponent(ComponentType.TEXT, "a\u0FC8text\u0F34b"))
        val json = TextComponentHelper.convertToJavaJson(components, context = null)
        assertTrue(json, json.contains("a\u0FC8text\u0F34b"))
    }

    @Test
    fun plainWithSectionsAreStyledNotLiteral() {
        val components = listOf(
            TextComponent(
                ComponentType.TRANSLATE, "k",
                mutableListOf(TextComponentHelper.SubComponent(TextComponentHelper.SubComponentType.WITH, "§cApple"))
            )
        )
        val json = TextComponentHelper.convertToJavaJson(components, context = null)
        assertFalse(json, json.contains("§cApple"))
        assertTrue(json, json.contains("\"text\":\"Apple\""))
        assertTrue(json, json.contains("\"color\":\"red\""))
    }

    @Test
    fun nonTextSiblingsDoNotInheritRootTextStyles() {
        val components = listOf(
            TextComponent(ComponentType.TEXT, "§c§lA"),
            TextComponent(ComponentType.SELECTOR, "@a")
        )
        val json = TextComponentHelper.convertToJavaJson(components, context = null)
        val root = JsonParser.parseString(json).asJsonObject
        val selectorPart = root.getAsJsonArray("extra").first {
            it.asJsonObject.has("selector")
        }.asJsonObject
        assertFalse("selector 不应继承颜色", selectorPart.has("color"))
        assertFalse("selector 不应继承粗体", selectorPart.get("bold")?.asBoolean ?: false)
    }

    @Test
    fun textComponentSectionCodesAreSplitInMixedComponentOutput() {
        val components = listOf(
            TextComponent(ComponentType.TEXT, "§cA§aB"),
            TextComponent(ComponentType.SCORE, "Steve:kills")
        )
        val json = TextComponentHelper.convertToJavaJson(components, context = null)
        assertFalse("TEXT 里的 § 代码不应原样出现在 JSON：$json", json.contains("§"))
        assertTrue(json, json.contains("\"color\":\"red\""))
        assertTrue(json, json.contains("\"color\":\"green\""))
        assertTrue(json, json.contains("\"score\""))
    }

    @Test
    fun oldJavaTargetDowngradesHexColorsToLegacyNames() {
        val old = com.tellraw.app.model.VersionSpec(
            com.tellraw.app.model.VersionSpec.Edition.JAVA, listOf(1, 15, 2)
        )
        val warnings = mutableListOf<String>()
        val json = TextFormatter.convertToJavaJson(
            "§gX", "font", false, null, warnings, false,
            VersionDiff.NbtSyntax.MODERN, true, old
        )
        assertTrue("1.15 应降级为旧颜色：$json", json.contains("yellow"))
        assertFalse("1.15 不应出现 #RRGGBB：$json", json.contains("#"))
        assertTrue(warnings.toString(), warnings.any { it.contains("1.16") })

        val newJson = TextFormatter.convertToJavaJson(
            "§gX", "font", false, null, null, false,
            VersionDiff.NbtSyntax.MODERN, true,
            com.tellraw.app.model.VersionSpec(
                com.tellraw.app.model.VersionSpec.Edition.JAVA, listOf(1, 16, 1)
            )
        )
        assertTrue(newJson, newJson.contains("#DDD605"))
    }

    @Test
    fun componentHexStyleFallsBackForOldJavaTarget() {
        val comp = TextComponentHelper.TextComponent(
            ComponentType.TEXT, "X",
            style = TextComponentHelper.ComponentStyle(color = "#FF0000")
        )
        val warnings = mutableListOf<String>()
        val oldJson = TextComponentHelper.convertToJavaJson(
            listOf(comp), warnings = warnings,
            target = com.tellraw.app.model.VersionSpec(
                com.tellraw.app.model.VersionSpec.Edition.JAVA, listOf(1, 15, 2)
            )
        )
        assertTrue("旧版应使用最接近旧颜色：$oldJson", oldJson.contains("dark_red"))
        assertFalse(oldJson, oldJson.contains("#FF0000"))
        assertTrue(warnings.toString(), warnings.any { it.contains("十六进制颜色") })
    }
}
