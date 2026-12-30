package com.tellraw.app.util

import com.tellraw.app.util.TextComponentHelper.ComponentType
import com.tellraw.app.util.TextComponentHelper.SubComponent
import com.tellraw.app.util.TextComponentHelper.SubComponentType
import com.tellraw.app.util.TextComponentHelper.TextComponent
import org.junit.Assert.*
import org.junit.Test

class TranslateComponentTest {

    @Test
    fun fallbackAndEmptyWithArguments() {
        val comp = TextComponent(
            ComponentType.TRANSLATE, "chat.type.text",
            mutableListOf(
                SubComponent(SubComponentType.WITH, "a,,b"),
                SubComponent(SubComponentType.FALLBACK, "fb")
            )
        )
        val java = TextComponentHelper.convertToJavaJson(listOf(comp))
        assertTrue(java, java.contains("\"with\":[\"a\",\"\",\"b\"]"))
        assertTrue(java, java.contains("\"fallback\":\"fb\""))

        val warnings = mutableListOf<String>()
        TextComponentHelper.convertToBedrockJson(listOf(comp), warnings = warnings)
        assertTrue(warnings.any { it.contains("fallback") })
    }

    @Test
    fun emptyWithContentDoesNotEmitWith() {
        val comp = TextComponent(
            ComponentType.TRANSLATE, "item.minecraft.diamond",
            mutableListOf(SubComponent(SubComponentType.WITH, ""))
        )
        val java = TextComponentHelper.convertToJavaJson(listOf(comp))
        assertFalse(java, java.contains("\"with\""))
    }

    @Test
    fun nestedWithJsonPreservedForJava() {
        val comp = TextComponent(
            ComponentType.TRANSLATE, "chat.type.text",
            mutableListOf(
                SubComponent(
                    SubComponentType.WITH_JSON,
                    """[{"text":"A","color":"red"},{"text":"B","extra":[{"text":"!"}]}]"""
                )
            )
        )
        val java = TextComponentHelper.convertToJavaJson(listOf(comp))
        assertTrue(java, java.contains("\"color\":\"red\""))
        assertTrue(java, java.contains("\"extra\""))

        val warnings = mutableListOf<String>()
        val bedrock = TextComponentHelper.convertToBedrockJson(listOf(comp), warnings = warnings)
        assertTrue(bedrock, bedrock.contains("\"with\"") && bedrock.contains("\"rawtext\""))
        assertFalse(warnings.any { it.contains("不支持") })
    }

    @Test
    fun bedrockWithSupportsNestedTranslate() {
        val comp = TextComponent(
            ComponentType.TRANSLATE, "outer",
            mutableListOf(
                SubComponent(
                    SubComponentType.WITH_JSON,
                    """[{"translate":"%%"},{"text":"%"}]"""
                )
            )
        )
        val warnings = mutableListOf<String>()
        val bedrock = TextComponentHelper.convertToBedrockJson(listOf(comp), warnings = warnings)
        assertTrue(bedrock, bedrock.contains("\"translate\""))
        assertTrue(bedrock, bedrock.contains("\"text\""))
    }

    @Test
    fun rawNestedWithIsPreserved() {
        val r = CommandInputParser.parse(
            """{"translate":"x","with":[{"text":"A","color":"red"}]}"""
        )!!
        val with = r.components[0].subComponents.first { it.type == SubComponentType.WITH_JSON }.content
        assertTrue(with, with.trim().startsWith("["))
        assertTrue(r.javaJson, r.javaJson.contains("\"color\":\"red\""))
        assertFalse(r.warnings.any { it.contains("不是纯文本") })
    }

    @Test
    fun jsonLookingWithStaysPlainInTextMode() {
        // 明确选 with（纯文本）时，即使内容看起来像 JSON 也按纯文本处理
        val comp = TextComponent(
            ComponentType.TRANSLATE, "x",
            mutableListOf(SubComponent(SubComponentType.WITH, """{"text":"A"}"""))
        )
        val json = TextComponentHelper.convertToJavaJson(listOf(comp))
        val arr = com.google.gson.JsonParser.parseString(json).asJsonObject.getAsJsonArray("with")
        assertTrue(arr[0].isJsonPrimitive)
    }

    @Test
    fun withEscapedCommaStaysInsideArgument() {
        val args = TextComponentHelper.parseTranslateArgs("a\\,b,c")
        assertEquals(listOf("a,b", "c"), args)
    }

    @Test
    fun translatePreviewSubstitutesPlaceholders() {
        assertEquals("Steve：你好", TranslatePreview.render("chat.type.text", listOf("Steve", "你好")))
        assertEquals("%s 加入了游戏", TranslatePreview.render("multiplayer.player.joined", emptyList()))
        assertEquals("custom.key(a, b)", TranslatePreview.render("custom.key", listOf("a", "b")))
    }

    @Test
    fun insertComponentAtSplitsText() {
        val out = TextComponentHelper.insertComponentAt(
            "hello", 2, TextComponent(ComponentType.TRANSLATE, "chat.type.text")
        )
        val comps = TextComponentHelper.parseTextComponents(out)
        assertEquals(3, comps.size)
        assertEquals("he", comps[0].content)
        assertEquals(ComponentType.TRANSLATE, comps[1].type)
        assertEquals("llo", comps[2].content)
    }

    @Test
    fun componentTokensIndexTranslateComponentsInOrder() {
        val markers = TextComponentHelper.componentsToText(
            listOf(
                TextComponent(ComponentType.TEXT, "hi"),
                TextComponent(ComponentType.TRANSLATE, "key.one"),
                TextComponent(ComponentType.TEXT, "x"),
                TextComponent(ComponentType.TRANSLATE, "key.two")
            )
        )
        val tokens = TextComponentHelper.componentTokens(markers)
        assertEquals(2, tokens.size)
        assertEquals(1, tokens[0].ordinal)
        assertEquals(2, tokens[1].ordinal)
        assertEquals(2, tokens[0].start)
        assertEquals(10, tokens[1].start)
    }


    @Test
    fun removeSimpleTranslateBlocksHandlesEscapedUnderscores() {
        val block = """{"rows":[{"params":"tag=a","content":[{"text":"A"}]}]}"""
        val token = TextComponent(
            ComponentType.TRANSLATE,
            TextComponentHelper.SIMPLE_TRANSLATE_KEY,
            mutableListOf(SubComponent(SubComponentType.WITH_JSON, block))
        )
        val markers = TextComponentHelper.componentsToText(
            listOf(
                TextComponent(ComponentType.TEXT, "Hi "),
                token,
                TextComponent(ComponentType.TEXT, "!")
            )
        )
        val stripped = TextComponentHelper.removeSimpleTranslateBlocks(markers)
        assertFalse(stripped, stripped.contains("simpler"))
        assertFalse(stripped, stripped.contains("rows"))
        assertEquals("Hi !", TextComponentHelper.stripComponentMarkers(stripped))
    }

    @Test
    fun simplerTokenIsInvisibleToCursorMapping() {
        val token = TextComponent(
            ComponentType.TRANSLATE,
            TextComponentHelper.SIMPLE_TRANSLATE_KEY,
            mutableListOf(SubComponent(SubComponentType.WITH_JSON, """{"rows":[]}"""))
        )
        val markers = TextComponentHelper.componentsToText(
            listOf(TextComponent(ComponentType.TEXT, "Hi"), token)
        )
        assertEquals(ComponentType.TEXT, TextComponentHelper.getComponentTypeAtPosition(markers, 1))
        assertNull(TextComponentHelper.getComponentTypeAtPosition(markers, 2))
        assertNull(TextComponentHelper.getComponentContentAtPosition(markers, 2))
    }

    @Test
    fun stripMarkersIgnoresSimplerToken() {
        val token = TextComponent(
            ComponentType.TRANSLATE,
            TextComponentHelper.SIMPLE_TRANSLATE_KEY,
            mutableListOf(SubComponent(SubComponentType.WITH_JSON, """{"rows":[]}"""))
        )
        val markers = TextComponentHelper.componentsToText(
            listOf(TextComponent(ComponentType.TEXT, "Hi"), token)
        )
        val plain = TextComponentHelper.stripComponentMarkers(markers)
        assertEquals("Hi", plain)
        assertFalse(plain.contains("simpler"))
        assertFalse(plain.contains("rows"))
    }

    @Test
    fun translatePreviewSupportsPercentFormatStrings() {
        assertEquals("A 和 B", TranslatePreview.render("%s 和 %s", listOf("A", "B")))
        assertEquals("B/A", TranslatePreview.render("%2\$s/%1\$s", listOf("A", "B")))
        assertEquals("100%", TranslatePreview.render("100%%", emptyList()))
    }


    @Test
    fun bedrockSupportsSnowballMenuConditionalRawtext() {
        val comp = TextComponent(
            ComponentType.TRANSLATE, "%%2『传送主城』",
            mutableListOf(
                SubComponent(
                    SubComponentType.WITH_JSON,
                    """[{"selector":"@s[scores={menu=1}]"},{"text":"   §g➮§c"},{"text":"§r     "}]"""
                )
            )
        )
        val bedrock = TextComponentHelper.convertToBedrockJson(listOf(comp))
        assertTrue(bedrock, bedrock.contains("%%2『传送主城』"))
        assertTrue(bedrock, bedrock.contains("\"with\":{\"rawtext\""))
        assertTrue(bedrock, bedrock.contains("@s[scores={menu=1}]"))
        assertTrue(bedrock, bedrock.contains("§g➮§c"))
    }


    @Test
    fun conditionalRawtextKeepsOriginalTellrawTarget() {
        val raw = """{"rawtext":[
            {"translate":"%%2","with":{"rawtext":[{"selector":"@s[tag=a]"},{"text":"A"}]}}
        ]}"""
        val rows = ConditionalRawtextConverter.parse(raw)!!
        val commands = ConditionalRawtextConverter.toJava(rows, baseSelector = "@p")
        assertTrue(commands.single(), commands.single().contains("as @p[tag=a]"))
    }

    @Test
    fun conditionalRawtextKeepsNonPlayerSelectorParams() {
        val raw = """{"rawtext":[
            {"translate":"%%2","with":{"rawtext":[{"selector":"@a[tag=x]"},{"text":"A"}]}}
        ]}"""
        val rows = ConditionalRawtextConverter.parse(raw)!!
        val warnings = mutableListOf<String>()
        val command = ConditionalRawtextConverter.toJava(rows, warnings = warnings).single()
        assertTrue(command, command.contains("@a[tag=x]"))
        assertTrue(warnings.any { it.contains("@a") })
    }

    @Test
    fun conditionalRawtextFallsBackOnMissingAndNonNumericPlaceholders() {
        val missing = ConditionalRawtextConverter.parse(
            """{"rawtext":[{"translate":"%%3","with":{"rawtext":[{"selector":"@s[tag=a]"},{"text":"A"}]}}]}"""
        )!!
        val warnings = mutableListOf<String>()
        val command = ConditionalRawtextConverter.toJava(missing, warnings = warnings).single()
        assertTrue(command, command.contains("{\"text\":\"A\"}"))
        assertTrue(warnings.any { it.contains("没有对应参数") })

        val nonNumeric = ConditionalRawtextConverter.parse(
            """{"rawtext":[{"translate":"%%s","with":{"rawtext":[{"selector":"@s[tag=a]"},{"text":"A"}]}}]}"""
        )!!
        val w2 = mutableListOf<String>()
        val c2 = ConditionalRawtextConverter.toJava(nonNumeric, warnings = w2).single()
        assertTrue(c2, c2.contains("{\"text\":\"A\"}"))
        assertTrue(w2.any { it.contains("非数字") })
    }

    @Test
    fun conditionalRawtextCombinesBaseSelectorAndSkipsNegatedExclusion() {
        val rows = ConditionalRawtextConverter.parse(
            """{"rawtext":[
                {"translate":"%%2","with":{"rawtext":[{"selector":"@s[scores={k=!1}]"},{"text":"A"}]}},
                {"translate":"%%2","with":{"rawtext":[{"selector":"@s[tag=b]"},{"text":"B"}]}}
            ]}"""
        )!!
        val warnings = mutableListOf<String>()
        val commands = ConditionalRawtextConverter.toJava(
            rows, baseSelector = "@p[tag=x]", warnings = warnings
        )
        assertTrue(commands[0], commands[0].contains("as @p[tag=x]"))
        assertTrue(commands[0], commands[0].contains("if score"))
        assertFalse(commands[1], commands[1].contains("unless entity"))
        assertTrue(warnings.any { it.contains("无法精确表达") })
    }


    @Test
    fun conditionalUnconditionalRowStopsLaterRows() {
        val rows = ConditionalRawtextConverter.parse(
            """{"rawtext":[
                {"translate":"%%2","with":{"rawtext":[{"selector":"@s"},{"text":"A"}]}},
                {"translate":"%%2","with":{"rawtext":[{"selector":"@s[tag=x]"},{"text":"B"}]}}
            ]}"""
        )!!
        val warnings = mutableListOf<String>()
        val commands = ConditionalRawtextConverter.toJava(rows, warnings = warnings)
        assertEquals(1, commands.size)
        assertTrue(warnings.any { it.contains("永远不会命中") })
    }

    @Test
    fun conditionalFallsBackWithoutExecute() {
        val rows = ConditionalRawtextConverter.parse(
            """{"rawtext":[{"translate":"%%2","with":{"rawtext":[{"selector":"@s[tag=a]"},{"text":"A"}]}}]}"""
        )!!
        val warnings = mutableListOf<String>()
        val commands = ConditionalRawtextConverter.toJava(
            rows,
            target = com.tellraw.app.model.VersionSpec(
                com.tellraw.app.model.VersionSpec.Edition.JAVA, listOf(1, 12, 2)
            ),
            warnings = warnings
        )
        assertTrue(commands.single().startsWith("tellraw "))
        assertFalse(commands.single().contains("execute "))
        assertFalse(warnings.any { it.contains("不支持 execute") }) // single row, no exclusion needed
    }


    @Test
    fun conditionalRawtextKeepsLiteralTextAroundPlaceholder() {
        val raw = """{"rawtext":[
            {"translate":"%%2『传送主城』","with":{"rawtext":[{"selector":"@s[scores={menu=1}]"},{"text":"A"}]}}
        ]}"""
        val rows = ConditionalRawtextConverter.parse(raw)!!
        val command = ConditionalRawtextConverter.toJava(rows).single()
        assertTrue(command, command.contains("A"))
        assertTrue(command, command.contains("『传送主城』"))
    }

    @Test
    fun conditionalRawtextConvertsToFirstMatchJavaCommands() {
        val raw = """{"rawtext":[
            {"translate":"%%2","with":{"rawtext":[{"selector":"@s[scores={menu=1}]"},{"text":"A"}]}},
            {"translate":"%%2","with":{"rawtext":[{"selector":"@s[scores={menu=2}]"},{"text":"B"}]}}
        ]}"""
        val rows = ConditionalRawtextConverter.parse(raw)!!
        assertEquals(2, rows.size)
        val commands = ConditionalRawtextConverter.toJava(rows)
        assertEquals(2, commands.size)
        assertTrue(commands[0].contains("as @a[scores={menu=1}]"))
        assertTrue(commands[1].contains("unless entity @s[scores={menu=1}]"))
        assertTrue(commands[1].contains("tellraw @s"))
    }


    @Test
    fun translateKeyPlaceholdersConvertPerEdition() {
        val bedrockStyle = TextComponent(
            ComponentType.TRANSLATE, "%%2『传送主城』",
            mutableListOf(SubComponent(SubComponentType.WITH_JSON, """[{"text":"A"},{"text":"B"}]"""))
        )
        val java = TextComponentHelper.convertToJavaJson(listOf(bedrockStyle))
        assertTrue(java, java.contains("\"translate\":\"%2\$s『传送主城』\""))
        val bedrock = TextComponentHelper.convertToBedrockJson(listOf(bedrockStyle))
        assertTrue(bedrock, bedrock.contains("\"translate\":\"%%2『传送主城』\""))

        val javaStyle = TextComponent(
            ComponentType.TRANSLATE, "%1\$s 和 %2\$s",
            mutableListOf(SubComponent(SubComponentType.WITH_JSON, """[{"text":"A"},{"text":"B"}]"""))
        )
        val bedrock2 = TextComponentHelper.convertToBedrockJson(listOf(javaStyle))
        assertTrue(bedrock2, bedrock2.contains("\"translate\":\"%%1 和 %%2\""))
        val java2 = TextComponentHelper.convertToJavaJson(listOf(javaStyle))
        assertTrue(java2, java2.contains("\"translate\":\"%1\$s 和 %2\$s\""))

        val langKey = TextComponent(
            ComponentType.TRANSLATE, "multiplayer.player.joined",
            mutableListOf(SubComponent(SubComponentType.WITH_JSON, """[{"text":"Steve"}]"""))
        )
        assertTrue(
            TextComponentHelper.convertToJavaJson(listOf(langKey))
                .contains("\"translate\":\"multiplayer.player.joined\"")
        )
        assertTrue(
            TextComponentHelper.convertToBedrockJson(listOf(langKey))
                .contains("\"translate\":\"multiplayer.player.joined\"")
        )
    }

    @Test
    fun translateTemplateMissingArgsWarnsForEachEdition() {
        val bedrockStyle = TextComponent(
            ComponentType.TRANSLATE, "%%2『传送主城』",
            mutableListOf(SubComponent(SubComponentType.WITH_JSON, """[{"text":"A"}]"""))
        )
        val bw = mutableListOf<String>()
        TextComponentHelper.convertToBedrockJson(listOf(bedrockStyle), warnings = bw)
        assertTrue(bw.toString(), bw.any { it.contains("%%2") && it.contains("1 个参数") })

        val javaStyle = TextComponent(
            ComponentType.TRANSLATE, "%2\$s『传送主城』",
            mutableListOf(SubComponent(SubComponentType.WITH_JSON, """[{"text":"A"}]"""))
        )
        val jw = mutableListOf<String>()
        TextComponentHelper.convertToJavaJson(listOf(javaStyle), warnings = jw)
        assertTrue(jw.toString(), jw.any { it.contains("Java translate") && it.contains("1 个参数") })
    }

    @Test
    fun bedrockConditionalWithArgWarnsPositionalSlotRisk() {
        val comp = TextComponent(
            ComponentType.TRANSLATE, "%%2『传送主城』",
            mutableListOf(
                SubComponent(
                    SubComponentType.WITH_JSON,
                    """[{"selector":"@s[scores={menu=1}]"},{"text":"A"}]"""
                )
            )
        )
        val warnings = mutableListOf<String>()
        TextComponentHelper.convertToBedrockJson(listOf(comp), warnings = warnings)
        assertTrue(warnings.toString(), warnings.any { it.contains("含 selector/score") })
    }

    @Test
    fun translatePreviewSupportsBedrockSlots() {
        assertEquals("A『传送主城』", TranslatePreview.render("%%2『传送主城』", listOf("X", "A")))
        assertEquals("[A][B][]", TranslatePreview.render("[%%s][%%s][%%s]", listOf("A", "B")))
        assertEquals("[%0]", TranslatePreview.render("[%%0]", listOf("A")))
        assertEquals("[%]", TranslatePreview.render("[%%]", listOf("A")))
        assertEquals("[%2]", TranslatePreview.render("[%%2]", listOf("A")))
    }

    @Test
    fun conditionalRawtextParserDropsPaddingEmptyArg() {
        val raw = """{"rawtext":[
            {"translate":"%%2","with":{"rawtext":[{"selector":"@s[tag=a]"},{"text":"A"},{"text":""}]}}
        ]}"""
        val rows = ConditionalRawtextConverter.parse(raw)!!
        assertEquals(1, rows.size)
        val content = com.google.gson.JsonParser.parseString(rows[0].contentJson).asJsonArray
        assertEquals(1, content.size())
        assertEquals("A", content[0].asJsonObject.get("text").asString)
    }

    @Test
    fun bedrockConditionalWithWarningOnlyForAffectedOrUnpaddedSlots() {
        val unpadded = TextComponent(
            ComponentType.TRANSLATE, "%%2『X』",
            mutableListOf(
                SubComponent(
                    SubComponentType.WITH_JSON,
                    """[{"selector":"@s[scores={menu=1}]"},{"text":"A"}]"""
                )
            )
        )
        val w1 = mutableListOf<String>()
        TextComponentHelper.convertToBedrockJson(listOf(unpadded), warnings = w1)
        assertTrue(w1.toString(), w1.any { it.contains("含 selector/score") })

        val padded = TextComponent(
            ComponentType.TRANSLATE, "%%2『X』",
            mutableListOf(
                SubComponent(
                    SubComponentType.WITH_JSON,
                    """[{"selector":"@s[scores={menu=1}]"},{"text":"A"},{"text":""}]"""
                )
            )
        )
        val w2 = mutableListOf<String>()
        TextComponentHelper.convertToBedrockJson(listOf(padded), warnings = w2)
        assertTrue(w2.toString(), w2.none { it.contains("含 selector/score") })

        val riskyAfterSlot = TextComponent(
            ComponentType.TRANSLATE, "%%1",
            mutableListOf(
                SubComponent(
                    SubComponentType.WITH_JSON,
                    """[{"text":"A"},{"selector":"@s[scores={menu=1}]"}]"""
                )
            )
        )
        val w3 = mutableListOf<String>()
        TextComponentHelper.convertToBedrockJson(listOf(riskyAfterSlot), warnings = w3)
        assertTrue(w3.toString(), w3.none { it.contains("含 selector/score") })
    }

    @Test
    fun bedrockSequentialMissingSlotsDoNotWarn() {
        val comp = TextComponent(
            ComponentType.TRANSLATE, "[%%s][%%s][%%s]",
            mutableListOf(SubComponent(SubComponentType.WITH_JSON, """[{"text":"A"},{"text":"B"}]"""))
        )
        val warnings = mutableListOf<String>()
        TextComponentHelper.convertToBedrockJson(listOf(comp), warnings = warnings)
        assertTrue(warnings.toString(), warnings.none { it.contains("顺序槽") })
    }

    @Test
    fun bedrockConditionalWarningSkipsSafelyPaddedSingleSlot() {
        val comp = TextComponent(
            ComponentType.TRANSLATE, "%%2",
            mutableListOf(
                SubComponent(
                    SubComponentType.WITH_JSON,
                    """[{"selector":"@s[tag=x]"},{"text":"A"},{"text":""}]"""
                )
            )
        )
        val warnings = mutableListOf<String>()
        TextComponentHelper.convertToBedrockJson(listOf(comp), warnings = warnings)
        assertFalse(warnings.toString(), warnings.any { it.contains("含 selector/score") })
    }

    @Test
    fun bedrockConditionalWarningSkipsRiskyArgBeyondUsedSlot() {
        val comp = TextComponent(
            ComponentType.TRANSLATE, "%%1",
            mutableListOf(
                SubComponent(
                    SubComponentType.WITH_JSON,
                    """[{"text":"A"},{"selector":"@s[tag=x]"}]"""
                )
            )
        )
        val warnings = mutableListOf<String>()
        TextComponentHelper.convertToBedrockJson(listOf(comp), warnings = warnings)
        assertFalse(warnings.toString(), warnings.any { it.contains("含 selector/score") })
    }

    @Test
    fun bedrockSequentialMissingSlotDoesNotWarn() {
        val comp = TextComponent(
            ComponentType.TRANSLATE, "[%%s][%%s]",
            mutableListOf(SubComponent(SubComponentType.WITH_JSON, """[{"text":"A"}]"""))
        )
        val warnings = mutableListOf<String>()
        TextComponentHelper.convertToBedrockJson(listOf(comp), warnings = warnings)
        assertTrue(warnings.toString(), warnings.none { it.contains("顺序槽") })
    }

    @Test
    fun nestedConditionalInsideWithDoesNotTriggerOuterSlotWarning() {
        val comp = TextComponent(
            ComponentType.TRANSLATE, "%%1",
            mutableListOf(
                SubComponent(
                    SubComponentType.WITH_JSON,
                    """[{"translate":"%%s","with":{"rawtext":[{"selector":"@s[tag=x]"},{"text":"A"}]}}]"""
                )
            )
        )
        val warnings = mutableListOf<String>()
        TextComponentHelper.convertToBedrockJson(listOf(comp), warnings = warnings)
        assertFalse(warnings.toString(), warnings.any { it.contains("含 selector/score") })
    }

    @Test
    fun nestedBedrockWithRawtextBecomesJavaArray() {
        val parsed = CommandInputParser.parse(
            """{"rawtext":[{"translate":"O %%1","with":{"rawtext":[{"translate":"I %%1","with":{"rawtext":[{"text":"X"}]}}]}}]}"""
        )!!
        val java = parsed.javaJson
        val root = com.google.gson.JsonParser.parseString(java).asJsonObject
        val outerWith = root.getAsJsonArray("with")
        assertNotNull(outerWith)
        val nested = outerWith[0].asJsonObject
        assertEquals("I %1\$s", nested.get("translate").asString)
        assertTrue("嵌套 with.rawtext 应转为 Java 数组：$nested", nested.getAsJsonArray("with") != null)
        assertFalse("Java 输出不应残留 rawtext：$java", java.contains("rawtext"))
        assertTrue(parsed.warnings.toString(), parsed.warnings.any { it.contains("with.rawtext") })
    }

    @Test
    fun conditionalKeepsLiteralPercentAndZeroIndex() {
        val rows = ConditionalRawtextConverter.parse(
            """{"rawtext":[{"translate":"前缀%%2 50%% off","with":{"rawtext":[{"selector":"@s[tag=a]"},{"text":"A"}]}}]}"""
        )!!
        val command = ConditionalRawtextConverter.toJava(rows).single()
        assertTrue(command, command.contains("前缀A 50% off"))
        assertFalse(command, command.contains("%%"))
    }

    @Test
    fun conditionalOldJavaMultipleRowsWarnsFirstMatchLost() {
        val rows = ConditionalRawtextConverter.parse(
            """{"rawtext":[
                {"translate":"%%2","with":{"rawtext":[{"selector":"@s[tag=a]"},{"text":"A"}]}},
                {"translate":"%%2","with":{"rawtext":[{"selector":"@s[tag=b]"},{"text":"B"}]}}
            ]}"""
        )!!
        val warnings = mutableListOf<String>()
        val commands = ConditionalRawtextConverter.toJava(
            rows,
            target = com.tellraw.app.model.VersionSpec(
                com.tellraw.app.model.VersionSpec.Edition.JAVA, listOf(1, 12, 2)
            ),
            warnings = warnings
        )
        assertEquals(2, commands.size)
        assertTrue(commands.all { it.startsWith("tellraw ") })
        assertTrue(warnings.toString(), warnings.any { it.contains("不支持 execute") })
    }

    @Test
    fun translatePreviewShowsWholeRawTemplateWhenArgMissing() {
        assertEquals("%1\$s：%2\$s", TranslatePreview.render("chat.type.text", listOf("Steve")))
        assertEquals("%2\$s", TranslatePreview.render("%2\$s", listOf("A")))
        assertEquals("%s 和 %2\$s", TranslatePreview.render("%s 和 %2\$s", listOf("A")))
        assertEquals("%0\$s", TranslatePreview.render("%0\$s", listOf("A")))
    }

    @Test
    fun bedrockZeroPlaceholderConvertsToLiteralInJava() {
        val comp = TextComponent(
            ComponentType.TRANSLATE, "%%0",
            mutableListOf(SubComponent(SubComponentType.WITH_JSON, """[{"text":"A"}]"""))
        )
        val java = TextComponentHelper.convertToJavaJson(listOf(comp))
        assertTrue(java, java.contains("\"translate\":\"%0\""))
        assertFalse(java, java.contains("%0\$s"))
        assertEquals("[%0]", TranslatePreview.render("[%%0]", listOf("A")))
    }

    @Test
    fun styledEmptyTextStillCountsAsSafePadding() {
        val comp = TextComponent(
            ComponentType.TRANSLATE, "%%2",
            mutableListOf(
                SubComponent(
                    SubComponentType.WITH_JSON,
                    """[{"selector":"@s[tag=x]"},{"text":"A"},{"text":"","color":"red"}]"""
                )
            )
        )
        val warnings = mutableListOf<String>()
        TextComponentHelper.convertToBedrockJson(listOf(comp), warnings = warnings)
        assertFalse(warnings.toString(), warnings.any { it.contains("含 selector/score") })
    }

    @Test
    fun simpleTokenDoesNotShiftNormalTokenOrdinalOrPosition() {
        val simple = TextComponent(
            ComponentType.TRANSLATE, TextComponentHelper.SIMPLE_TRANSLATE_KEY,
            mutableListOf(SubComponent(SubComponentType.WITH_JSON, """{"rows":[]}"""))
        )
        val normal = TextComponent(
            ComponentType.TRANSLATE, "chat.type.text",
            mutableListOf(SubComponent(SubComponentType.WITH_JSON, """[{"text":"A"},{"text":"B"}]"""))
        )
        val markers = TextComponentHelper.componentsToText(listOf(simple, normal))
        val tokens = TextComponentHelper.componentTokens(markers)
        assertEquals(2, tokens.size)
        assertEquals(TextComponentHelper.SIMPLE_TRANSLATE_KEY, tokens[0].content)
        assertEquals(0, tokens[0].start)
        assertEquals(0, tokens[0].end)
        assertEquals(1, tokens[1].ordinal)
        assertEquals(0, tokens[1].start)
        assertEquals(
            """{"rows":[]}""",
            TextComponentHelper.simpleBlockJsonAt(markers, 0)
        )
        val updated = TextComponentHelper.applyTranslateWithAtOrdinal(
            markers, 1, "new.key", "", "[]", false
        )
        requireNotNull(updated)
        val comps = TextComponentHelper.parseTextComponents(updated)
        assertEquals(TextComponentHelper.SIMPLE_TRANSLATE_KEY, comps[0].content)
        assertEquals("new.key", comps[1].content)
    }

    @Test
    fun rawtextWordInWithDoesNotTriggerConditionalWarning() {
        val comp = TextComponent(
            ComponentType.TRANSLATE, "%%1",
            mutableListOf(SubComponent(SubComponentType.WITH_JSON, """[{"text":"rawtext"}]"""))
        )
        val warnings = mutableListOf<String>()
        TextComponentHelper.convertToJavaJson(listOf(comp), warnings = warnings)
        assertFalse(warnings.toString(), warnings.any { it.contains("conditional with.rawtext") })

        val real = TextComponent(
            ComponentType.TRANSLATE, "%%2",
            mutableListOf(
                SubComponent(
                    SubComponentType.WITH_JSON,
                    """{"rawtext":[{"selector":"@s[tag=x]"},{"text":"A"}]}"""
                )
            )
        )
        val w2 = mutableListOf<String>()
        TextComponentHelper.convertToJavaJson(listOf(real), warnings = w2)
        assertTrue(w2.toString(), w2.any { it.contains("conditional with.rawtext") })
    }

    @Test
    fun bedrockConditionalRiskDetectsPlainSelectorAndNotWildcardScore() {
        val selectorOnly = TextComponent(
            ComponentType.TRANSLATE, "%%2",
            mutableListOf(
                SubComponent(SubComponentType.WITH_JSON, """[{"selector":"@e"},{"text":"A"}]""")
            )
        )
        val w1 = mutableListOf<String>()
        TextComponentHelper.convertToBedrockJson(listOf(selectorOnly), warnings = w1)
        assertTrue(w1.toString(), w1.any { it.contains("含 selector/score") })

        val wildcardScore = TextComponent(
            ComponentType.TRANSLATE, "%%2",
            mutableListOf(
                SubComponent(
                    SubComponentType.WITH_JSON,
                    """[{"score":{"name":"*","objective":"t"}},{"text":"A"}]"""
                )
            )
        )
        val w2 = mutableListOf<String>()
        TextComponentHelper.convertToBedrockJson(listOf(wildcardScore), warnings = w2)
        assertFalse(w2.toString(), w2.any { it.contains("含 selector/score") })
    }

    @Test
    fun previewPrefersJavaWhenJavaPlaceholderPresentWithPercentLiterals() {
        assertEquals("A 100%2", TranslatePreview.render("%s 100%%2", listOf("A")))
        assertEquals("A 50%s", TranslatePreview.render("%s 50%%s", listOf("A")))
    }
}
