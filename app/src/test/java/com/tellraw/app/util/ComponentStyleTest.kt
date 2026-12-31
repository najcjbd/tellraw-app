package com.tellraw.app.util

import com.tellraw.app.util.TextComponentHelper.ComponentStyle
import com.tellraw.app.util.TextComponentHelper.ComponentType
import com.tellraw.app.util.TextComponentHelper.TextComponent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ComponentStyleTest {

    @Test
    fun markerRoundTripKeepsStyleOnNonTextComponent() {
        val original = TextComponent(
            ComponentType.TRANSLATE,
            "chat.type.text",
            style = ComponentStyle(color = "red", bold = true, font = "minecraft:uniform")
        )
        val markers = TextComponentHelper.componentsToText(listOf(original))
        val parsed = TextComponentHelper.parseTextComponents(markers).single()
        assertEquals("chat.type.text", parsed.content)
        assertEquals("red", parsed.style.color)
        assertEquals(true, parsed.style.bold)
        assertEquals("minecraft:uniform", parsed.style.font)
    }

    @Test
    fun javaEmitsStyleFieldsOnTranslateScoreAndSelector() {
        val components = listOf(
            TextComponent(ComponentType.TRANSLATE, "chat.type.text", style = ComponentStyle(color = "red", bold = true)),
            TextComponent(ComponentType.SCORE, "Steve:kills", style = ComponentStyle(color = "gold")),
            TextComponent(ComponentType.SELECTOR, "@p", style = ComponentStyle(italic = true))
        )
        val java = TextComponentHelper.convertToJavaJson(components)
        assertTrue(java, java.contains("\"translate\":\"chat.type.text\""))
        assertTrue(java, java.contains("\"color\":\"red\""))
        assertTrue(java, java.contains("\"bold\":true"))
        assertTrue(java, java.contains("\"color\":\"gold\""))
        assertTrue(java, java.contains("\"italic\":true"))
    }

    @Test
    fun bedrockUsesSectionCodesForTextAndWarnsForStructuralComponents() {
        val textWarnings = mutableListOf<String>()
        val text = TextComponent(
            ComponentType.TEXT, "Hello",
            style = ComponentStyle(color = "red", bold = true)
        )
        val bedrockText = TextComponentHelper.convertToBedrockJson(listOf(text), warnings = textWarnings)
        assertTrue(bedrockText, bedrockText.contains("§c§lHello"))
        assertTrue(textWarnings.isEmpty())

        val warnings = mutableListOf<String>()
        val translate = TextComponent(
            ComponentType.TRANSLATE, "chat.type.text",
            style = ComponentStyle(color = "red")
        )
        val translated = TextComponentHelper.convertToBedrockJson(listOf(translate), warnings = warnings)
        assertTrue(translated, translated.contains("\"text\":\"§c\""))
        assertTrue(translated, translated.contains("\"translate\":\"chat.type.text\""))
    }

    @Test
    fun structuralKeysAreNotKeptAsStyle() {
        val r = CommandInputParser.parse(
            """{"text":"A","extra":[{"text":"B"}]}"""
        )!!
        val java = TextComponentHelper.convertToJavaJson(r.components)
        assertEquals("""{"text":"AB"}""", java)
        assertTrue(r.components.none { it.style.extra.has("extra") })

        val tr = CommandInputParser.parse(
            """{"translate":"k","with":["a"],"fallback":"f"}"""
        )!!
        val style = tr.components.single().style
        assertEquals(0, style.extra.size())
    }

    @Test
    fun scoreNameWithCommaAndColonSurvivesRoundTrip() {
        val r = CommandInputParser.parse(
            """{"score":{"name":"@e[tag=a,limit=1]","objective":"obj"}}"""
        )!!
        val java = com.google.gson.JsonParser.parseString(r.javaJson).asJsonObject
        val score = java.getAsJsonObject("score")
        assertEquals("@e[tag=a,limit=1]", score.get("name").asString)
        assertEquals("obj", score.get("objective").asString)

        val nbt = CommandInputParser.parse(
            """{"score":{"name":"@e[nbt={id:\"minecraft:pig\"}]","objective":"obj"}}"""
        )!!
        val nbtJava = com.google.gson.JsonParser.parseString(nbt.javaJson).asJsonObject
        assertEquals(
            """@e[nbt={id:"minecraft:pig"}]""",
            nbtJava.getAsJsonObject("score").get("name").asString
        )
    }

    @Test
    fun keybindAndNbtComponentsRoundTrip() {
        val keybind = CommandInputParser.parse(
            """{"keybind":"key.jump","color":"red"}"""
        )!!
        assertEquals(ComponentType.KEYBIND, keybind.components.single().type)
        assertTrue(keybind.javaJson, keybind.javaJson.contains("\"keybind\":\"key.jump\""))
        assertTrue(keybind.javaJson, keybind.javaJson.contains("\"color\":\"red\""))

        val nbt = CommandInputParser.parse(
            """{"nbt":"Health","interpret":true,"source":"entity","separator":", "}"""
        )!!
        val nbtComponent = nbt.components.single()
        assertEquals(ComponentType.NBT, nbtComponent.type)
        val markers = TextComponentHelper.componentsToText(nbt.components)
        val parsed = TextComponentHelper.parseTextComponents(markers).single()
        assertEquals("Health", TextComponentHelper.parseNbtContent(parsed.content)?.get("path")?.asString)
        assertTrue(nbt.javaJson, nbt.javaJson.contains("\"nbt\":\"Health\""))
        assertTrue(nbt.javaJson, nbt.javaJson.contains("\"interpret\":true"))

        val entityNbt = CommandInputParser.parse(
            """{"nbt":"Health","entity":"@s"}"""
        )!!
        assertTrue(entityNbt.javaJson, entityNbt.javaJson.contains("\"entity\":\"@s\""))

        val warnings = mutableListOf<String>()
        TextComponentHelper.convertToBedrockJson(nbt.components, warnings = warnings)
        assertTrue(warnings.any { it.contains("nbt") })
    }

    @Test
    fun selectorSeparatorCanCarryComponentStyle() {
        val r = CommandInputParser.parse(
            """{"selector":"@a","separator":{"text":" | ","color":"red"}}"""
        )!!
        val java = com.google.gson.JsonParser.parseString(r.javaJson).asJsonObject
        val separator = java.getAsJsonObject("separator")
        assertEquals(" | ", separator.get("text").asString)
        assertEquals("red", separator.get("color").asString)
    }

    @Test
    fun sectionCodesInsideWithJsonAreConvertedForJava() {
        val comp = TextComponentHelper.TextComponent(
            ComponentType.TRANSLATE,
            "chat.type.text",
            mutableListOf(
                TextComponentHelper.SubComponent(
                    TextComponentHelper.SubComponentType.WITH_JSON,
                    """[{"text":"§cHi"}]"""
                )
            )
        )
        val java = TextComponentHelper.convertToJavaJson(listOf(comp))
        assertTrue(java, java.contains("\"text\":\"Hi\""))
        assertTrue(java, java.contains("\"color\":\"red\""))
    }

    @Test
    fun javaOutputFlattensNestedExtrasAndMergesAdjacentSameStyleText() {
        val components = listOf(
            TextComponent(ComponentType.TEXT, "9", style = ComponentStyle(strikethrough = true)),
            TextComponent(ComponentType.TEXT, "1", style = ComponentStyle(strikethrough = true)),
            TextComponent(ComponentType.TEXT, "91", style = ComponentStyle(strikethrough = true)),
            TextComponent(
                ComponentType.TEXT, "78",
                style = ComponentStyle(strikethrough = true, underlined = true)
            )
        )
        val java = TextComponentHelper.convertToJavaJson(components)
        val root = com.google.gson.JsonParser.parseString(java).asJsonObject
        assertEquals("", root.get("text").asString)
        val extras = root.getAsJsonArray("extra")
        assertEquals(2, extras.size())
        assertEquals("9191", extras[0].asJsonObject.get("text").asString)
        assertTrue(extras[0].asJsonObject.get("strikethrough").asBoolean)
        assertEquals("78", extras[1].asJsonObject.get("text").asString)
        assertTrue(extras[1].asJsonObject.get("underlined").asBoolean)
        assertTrue(extras.all { !it.asJsonObject.has("extra") })
    }

    @Test
    fun unstyledSelectorDoesNotNeedFalseInheritanceFlags() {
        val components = listOf(
            TextComponent(ComponentType.TEXT, "91", style = ComponentStyle(strikethrough = true)),
            TextComponent(
                ComponentType.TEXT, "78",
                style = ComponentStyle(strikethrough = true, underlined = true)
            ),
            TextComponent(ComponentType.SELECTOR, "@a")
        )
        val java = TextComponentHelper.convertToJavaJson(components)
        val root = com.google.gson.JsonParser.parseString(java).asJsonObject
        val selector = root.getAsJsonArray("extra").first { it.asJsonObject.has("selector") }.asJsonObject
        assertFalse(selector.has("strikethrough"))
        assertFalse(selector.has("underlined"))
        assertFalse(selector.has("color"))
    }

    @Test
    fun bedrockStylesSelectorThroughPrecedingFormatState() {
        val components = listOf(
            TextComponent(ComponentType.TEXT, "A"),
            TextComponent(ComponentType.SELECTOR, "@a", style = ComponentStyle(color = "red"))
        )
        val bedrock = TextComponentHelper.convertToBedrockJson(components)
        val arr = com.google.gson.JsonParser.parseString(bedrock).asJsonObject.getAsJsonArray("rawtext")
        val selectorIndex = arr.indexOfFirst { it.asJsonObject.has("selector") }
        assertTrue(selectorIndex > 0)
        assertEquals("§c", arr[selectorIndex - 1].asJsonObject.get("text").asString)
    }

    @Test
    fun bedrockIgnoresUnsupportedUnderlineAndStrikethroughAsColors() {
        val components = listOf(
            TextComponent(ComponentType.TEXT, "91", style = ComponentStyle(strikethrough = true)),
            TextComponent(
                ComponentType.TEXT, "78",
                style = ComponentStyle(strikethrough = true, underlined = true)
            ),
            TextComponent(ComponentType.SELECTOR, "@a")
        )
        val warnings = mutableListOf<String>()
        val bedrock = TextComponentHelper.convertToBedrockJson(components, warnings = warnings)
        // 基岩版 §m/§n 是颜色码，不能拿来表示删除线/下划线
        assertFalse(bedrock, bedrock.contains("§m"))
        assertFalse(bedrock, bedrock.contains("§n"))
        val arr = com.google.gson.JsonParser.parseString(bedrock).asJsonObject.getAsJsonArray("rawtext")
        assertEquals("91", arr[0].asJsonObject.get("text").asString)
        assertEquals("78", arr[1].asJsonObject.get("text").asString)
        assertTrue(warnings.toString(), warnings.any { it.contains("删除线") })
        assertTrue(warnings.toString(), warnings.any { it.contains("下划线") })
    }

    @Test
    fun bedrockInlineSectionMarksStateUnknownAndResetsNextText() {
        val components = listOf(
            TextComponent(ComponentType.TEXT, "§cA"),
            TextComponent(ComponentType.TEXT, "B")
        )
        val arr = com.google.gson.JsonParser.parseString(
            TextComponentHelper.convertToBedrockJson(components)
        ).asJsonObject.getAsJsonArray("rawtext")
        assertEquals("§cA", arr[0].asJsonObject.get("text").asString)
        assertEquals("§rB", arr[1].asJsonObject.get("text").asString)
    }

    @Test
    fun javaFlattensNestedExtraAndMaterializesInheritedStyle() {
        val r = CommandInputParser.parse(
            """{"text":"A","color":"red","extra":[{"text":"B","extra":[{"text":"C"}]}]}"""
        )!!
        val root = com.google.gson.JsonParser.parseString(
            TextComponentHelper.convertToJavaJson(r.components)
        ).asJsonObject
        assertEquals("ABC", root.get("text").asString)
        assertEquals("red", root.get("color").asString)
        assertFalse(root.has("extra"))
    }

    @Test
    fun scoreObjectiveAndBackslashSurviveRoundTrip() {
        val r = CommandInputParser.parse(
            """{"score":{"name":"a\\b","objective":"c:d,e"}}"""
        )!!
        val score = com.google.gson.JsonParser.parseString(r.javaJson)
            .asJsonObject.getAsJsonObject("score")
        assertEquals("""a\b""", score.get("name").asString)
        assertEquals("c:d,e", score.get("objective").asString)
    }

    @Test
    fun bedrockMultiComponentHonoursMnCFMode() {
        val components = listOf(
            TextComponent(ComponentType.TEXT, "§ma"),
            TextComponent(ComponentType.SELECTOR, "@a")
        )
        val bedrock = TextComponentHelper.convertToBedrockJson(
            components, mnCFEnabled = true
        )
        assertFalse(bedrock, bedrock.contains("§m"))
        assertTrue(bedrock, bedrock.contains("\"text\":\"a\""))
    }

    @Test
    fun sectionCodesInWithStringItemsAreConvertedForJava() {
        val comp = TextComponentHelper.TextComponent(
            ComponentType.TRANSLATE,
            "k",
            mutableListOf(
                TextComponentHelper.SubComponent(
                    TextComponentHelper.SubComponentType.WITH_JSON,
                    """["§cA"]"""
                )
            )
        )
        val java = TextComponentHelper.convertToJavaJson(listOf(comp))
        assertTrue(java, java.contains("\"color\":\"red\""))
        assertTrue(java, java.contains("\"text\":\"A\""))
    }


    @Test
    fun javaSeparatorSectionCodesBecomeColorFields() {
        val r = CommandInputParser.parse(
            """{"selector":"@a","separator":"§c-"}"""
        )!!
        val sep = com.google.gson.JsonParser.parseString(r.javaJson)
            .asJsonObject.getAsJsonObject("separator")
        assertEquals("-", sep.get("text").asString)
        assertEquals("red", sep.get("color").asString)
    }


    @Test
    fun parserKeepsStyleOnTranslateInsteadOfDroppingIt() {
        val r = CommandInputParser.parse("""{"translate":"chat.type.text","color":"red","bold":true}""")!!
        val component = r.components.single()
        assertEquals("red", component.style.color)
        assertEquals(true, component.style.bold)
        assertTrue(r.javaJson, r.javaJson.contains("\"color\":\"red\""))
        assertTrue(r.warnings.joinToString("\n"), r.warnings.none { it.contains("样式字段暂未保留") })
    }

    @Test
    fun textStyleIsNotDoubleAppliedInBedrock() {
        val r = CommandInputParser.parse("""{"text":"A","color":"red","extra":[{"text":"B"}]}""")!!
        val bedrock = TextComponentHelper.convertToBedrockJson(r.components)
        assertTrue(bedrock, bedrock.contains("§cA"))
        assertTrue("父样式应通过格式状态延续，而不是重复写 §c：$bedrock", bedrock.contains("\"text\":\"B\""))
        assertFalse(bedrock, bedrock.contains("§cB"))
    }

    @Test
    fun simpleTranslateTextStyleUsesFieldsAndBedrockCodes() {
        val table = SimpleTranslatePlanner.Table(
            rows = listOf(
                SimpleTranslatePlanner.Row(
                    params = "tag=a",
                    content = listOf(
                        WithArgDraft.Text("A", color = "red", bold = true)
                    )
                )
            )
        )
        val warnings = mutableListOf<String>()
        val result = SimpleTranslatePlanner.plan(
            table = table,
            javaMessageJson = """{"translate":"__simpler_translate__"}""",
            bedrockMessageJson = """{"rawtext":[{"translate":"__simpler_translate__"}]}""",
            javaSelector = "@a",
            bedrockSelector = "@a",
            javaPrefix = null,
            bedrockPrefix = null,
            includeDefaultFallback = false,
            context = null,
            nbtSyntax = VersionDiff.NbtSyntax.MODERN,
            target = null,
            mNHandling = "font",
            mnCFEnabled = false,
            separatorAsTextComponent = false,
            bedrockColorToRgb = true,
            warnings = warnings
        )
        assertTrue(result.java.single(), result.java.single().contains("\"color\":\"red\""))
        assertTrue(result.java.single(), result.java.single().contains("\"bold\":true"))
        assertTrue(result.bedrock.single(), result.bedrock.single().contains("§c§lA"))
        assertTrue(warnings.joinToString("\n"), warnings.none { it.contains("无法表达") })
    }


    @Test
    fun objectComponentsRoundTripAndRespectJavaVersion() {
        val atlas = CommandInputParser.parse(
            """{"object":"atlas","atlas":"minecraft:blocks","sprite":"block/stone","color":"red"}"""
        )!!
        assertEquals(ComponentType.OBJECT, atlas.components.single().type)
        assertTrue(atlas.javaJson, atlas.javaJson.contains("\"object\":\"atlas\""))
        assertTrue(atlas.javaJson, atlas.javaJson.contains("\"sprite\":\"block/stone\""))
        assertTrue(atlas.javaJson, atlas.javaJson.contains("\"color\":\"red\""))

        val playerObj = CommandInputParser.parse(
            """{"object":"player","player":{"name":"Steve"}}"""
        )!!
        assertEquals(ComponentType.OBJECT, playerObj.components.single().type)
        assertTrue(playerObj.javaJson, playerObj.javaJson.contains("\"object\":\"player\""))

        val warnings = mutableListOf<String>()
        TextComponentHelper.convertToBedrockJson(atlas.components, warnings = warnings)
        assertTrue(warnings.toString(), warnings.any { it.contains("object") })

        val oldWarnings = mutableListOf<String>()
        TextComponentHelper.convertToJavaJson(
            atlas.components, warnings = oldWarnings,
            target = com.tellraw.app.model.VersionSpec(
                com.tellraw.app.model.VersionSpec.Edition.JAVA, listOf(1, 21, 5)
            )
        )
        assertTrue(oldWarnings.toString(), oldWarnings.any { it.contains("object") && it.contains("26.1") })
        val newWarnings = mutableListOf<String>()
        TextComponentHelper.convertToJavaJson(
            atlas.components, warnings = newWarnings,
            target = com.tellraw.app.model.VersionSpec(
                com.tellraw.app.model.VersionSpec.Edition.JAVA, listOf(26, 1)
            )
        )
        assertFalse(newWarnings.toString(), newWarnings.any { it.contains("object") && it.contains("不支持") })
    }

    @Test
    fun bedrockNestedWithTranslateStyleWarnsWithoutShiftingArgs() {
        val comps = CommandInputParser.parse(
            """[{"translate":"a","with":[{"translate":"b","color":"red","bold":true}]}]"""
        )!!.components
        val warnings = mutableListOf<String>()
        val bedrock = TextComponentHelper.convertToBedrockJson(comps, warnings = warnings)
        // 基岩 with.rawtext 的每个元素是一个参数；不能为保留颜色把 1 个参数拆成 3 个（会错位 %1/%2）
        val root = com.google.gson.JsonParser.parseString(bedrock).asJsonObject
        val translateObj = root.getAsJsonArray("rawtext")[0].asJsonObject
        val with = translateObj.getAsJsonObject("with").getAsJsonArray("rawtext")
        assertEquals(1, with.size())
        assertTrue(warnings.toString(), warnings.any { it.contains("translate 参数无法保留样式") })
    }
}
