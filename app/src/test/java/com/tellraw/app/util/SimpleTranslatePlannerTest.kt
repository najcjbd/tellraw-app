package com.tellraw.app.util

import com.tellraw.app.model.VersionSpec
import com.tellraw.app.util.SimpleTranslatePlanner.Alias
import com.tellraw.app.util.SimpleTranslatePlanner.Row
import com.tellraw.app.util.SimpleTranslatePlanner.Table
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SimpleTranslatePlannerTest {

    private val javaBase =
        """{"text":"Hello ","extra":[{"translate":"__simpler_translate__"},{"text":"!"}]}"""
    private val bedrockBase =
        """{"rawtext":[{"text":"Hello "},{"translate":"__simpler_translate__"},{"text":"!"}]}"""

    private fun plan(
        table: Table,
        includeDefaultFallback: Boolean = true,
        bedrockFirstMatch: Boolean = false,
        target: VersionSpec? = VersionSpec.LATEST
    ): SimpleTranslatePlanner.Result {
        val warnings = mutableListOf<String>()
        return SimpleTranslatePlanner.plan(
            table = table.copy(bedrockFirstMatch = bedrockFirstMatch),
            javaMessageJson = javaBase,
            bedrockMessageJson = bedrockBase,
            javaSelector = "@a",
            bedrockSelector = "@a",
            javaPrefix = null,
            bedrockPrefix = null,
            includeDefaultFallback = includeDefaultFallback,
            context = null,
            nbtSyntax = VersionDiff.NbtSyntax.MODERN,
            target = target,
            mNHandling = "font",
            mnCFEnabled = false,
            separatorAsTextComponent = false,
            bedrockColorToRgb = true,
            warnings = warnings
        )
    }

    @Test
    fun oldTargetDowngradesGeneratedExecuteToPlainTellraw() {
        val result = plan(
            Table(rows = listOf(Row(params = "tag=a", content = listOf(WithArgDraft.Text("A"))))),
            target = VersionSpec(VersionSpec.Edition.JAVA, listOf(1, 12, 2))
        )
        assertTrue(result.java.all { it.startsWith("tellraw ") })
        assertTrue(result.java.none { it.contains("execute ") })
        assertTrue(result.warnings.any { it.contains("不支持 execute") })
    }

    @Test
    fun emptyTableAndMissingMarkerReturnNoCommands() {
        val empty = plan(Table(rows = emptyList()))
        assertTrue(empty.java.isEmpty())
        assertTrue(empty.warnings.any { it.contains("没有") })

        val warnings = mutableListOf<String>()
        val missing = SimpleTranslatePlanner.plan(
            table = Table(rows = listOf(Row(params = "tag=a", content = listOf(WithArgDraft.Text("A"))))),
            javaMessageJson = """{"text":"x"}""",
            bedrockMessageJson = """{"rawtext":[{"text":"x"}]}""",
            javaSelector = "@a",
            bedrockSelector = "@a",
            javaPrefix = null,
            bedrockPrefix = null,
            includeDefaultFallback = false,
            context = null,
            nbtSyntax = VersionDiff.NbtSyntax.MODERN,
            target = VersionSpec.LATEST,
            mNHandling = "font",
            mnCFEnabled = false,
            separatorAsTextComponent = false,
            bedrockColorToRgb = true,
            warnings = warnings
        )
        assertTrue(missing.java.isEmpty())
        assertTrue(warnings.any { it.contains("没有进入") })
    }

    @Test
    fun tableCodecRoundTripAndDuplicateAliasWarning() {
        val table = Table(
            rows = listOf(Row(id = "r0", params = "tag=a", content = listOf(WithArgDraft.Text("A", color = "red")))),
            aliases = listOf(Alias("a", listOf(WithArgDraft.Text("b")))),
            bedrockFirstMatch = true
        )
        val decoded = SimpleTranslatePlanner.decode(SimpleTranslatePlanner.encode(table))!!
        assertEquals("tag=a", decoded.rows.single().params)
        assertEquals("red", (decoded.rows.single().content.single() as WithArgDraft.Text).color)
        assertEquals("a", decoded.aliases.single().from)
        assertTrue(decoded.bedrockFirstMatch)
        assertEquals(null, SimpleTranslatePlanner.decode("{bad"))

        val duplicate = plan(
            Table(
                rows = listOf(Row(params = "tag=a", content = listOf(WithArgDraft.Text("x")))),
                aliases = listOf(Alias("a", listOf(WithArgDraft.Text("b"))), Alias("a", listOf(WithArgDraft.Text("c"))))
            )
        )
        assertTrue(duplicate.warnings.any { it.contains("别名") && it.contains("重复") })
    }


    @Test
    fun javaReplacesTokenInPlaceAndKeepsSurroundingText() {
        val result = plan(
            Table(
                rows = listOf(
                    Row(params = "tag=a", content = listOf(WithArgDraft.Text("A"))),
                    Row(params = "scores={k=1}", content = listOf(WithArgDraft.Text("B")))
                )
            )
        )

        assertEquals(3, result.java.size)
        assertTrue(result.java[0], result.java[0].contains("execute as @a[tag=a] run tellraw @s"))
        assertTrue(result.java[0], result.java[0].contains("\"Hello A!\""))

        assertTrue(result.java[1], result.java[1].contains("unless entity @s[tag=a]"))
        assertTrue(result.java[1], result.java[1].contains("\"Hello B!\""))

        // token 前后有内容 -> 未命中任何行的收件人收到去掉 token 的完整消息
        assertTrue(result.java[2], result.java[2].contains("unless entity @s[tag=a]"))
        assertTrue(result.java[2], result.java[2].contains("unless entity @s[scores={k=1}]"))
        assertFalse(result.java[2], result.java[2].contains(SimpleTranslatePlanner.KEY))
    }

    @Test
    fun tokenOnlyMessageDoesNotSendEmptyFallback() {
        val result = plan(
            Table(rows = listOf(Row(params = "tag=a", content = listOf(WithArgDraft.Text("A"))))),
            includeDefaultFallback = false
        )
        assertEquals(1, result.java.size)
    }

    @Test
    fun aliasIsOneLevelOnly() {
        val result = plan(
            Table(
                rows = listOf(Row(params = "tag=a", content = listOf(WithArgDraft.Text("a")))),
                aliases = listOf(
                    Alias("a", listOf(WithArgDraft.Text("b"))),
                    Alias("b", listOf(WithArgDraft.Text("c")))
                )
            ),
            includeDefaultFallback = false
        )
        assertTrue(result.java[0], result.java[0].contains("\"Hello b!\""))
        assertFalse(result.java[0], result.java[0].contains("\"c\""))
    }

    @Test
    fun blankRowIsFallbackAndExcludesEarlierRows() {
        val result = plan(
            Table(
                rows = listOf(
                    Row(params = "tag=a", content = listOf(WithArgDraft.Text("A"))),
                    Row(params = "", content = listOf(WithArgDraft.Text("all")))
                )
            )
        )
        assertEquals(2, result.java.size)
        assertTrue(result.java[0], result.java[0].contains("execute as @a[tag=a]"))
        assertTrue(result.java[1], result.java[1].contains("execute as @a unless entity @s[tag=a]"))
        assertTrue(result.java[1], result.java[1].contains("\"Hello all!\""))
    }

    @Test
    fun rowsAfterBlankRowAreSkipped() {
        val result = plan(
            Table(
                rows = listOf(
                    Row(params = "", content = listOf(WithArgDraft.Text("all"))),
                    Row(params = "tag=a", content = listOf(WithArgDraft.Text("A")))
                )
            )
        )
        assertTrue(result.java.size == 1)
        assertTrue(result.warnings.any { it.contains("永远不会命中") })
    }

    @Test
    fun bedrockConditionalUsesInvertedEarlierParams() {
        val result = plan(
            Table(
                rows = listOf(
                    Row(params = "tag=a", content = listOf(WithArgDraft.Text("A"))),
                    Row(params = "scores={k=1}", content = listOf(WithArgDraft.Text("B")))
                )
            ),
            includeDefaultFallback = false
        )
        assertEquals(1, result.bedrock.size)
        val cmd = result.bedrock[0]
        assertTrue(cmd, cmd.contains("execute as @a run tellraw @s"))
        assertTrue(cmd, cmd.contains("\"translate\":\"%%2\""))
        assertTrue(cmd, cmd.contains("@s[tag=a]"))
        assertTrue(cmd, cmd.contains("@s[scores={k=1},tag=!a]"))
    }

    @Test
    fun bedrockConditionalDoesNotCreateDuplicateSelectorKeys() {
        val result = plan(
            Table(
                rows = listOf(
                    Row(params = "tag=a", content = listOf(WithArgDraft.Text("A"))),
                    Row(params = "tag=b", content = listOf(WithArgDraft.Text("B")))
                )
            ),
            includeDefaultFallback = false
        )
        val cmd = result.bedrock[0]
        assertFalse(cmd, cmd.contains("@s[tag=b,tag=!a]"))
        assertTrue(result.warnings.any { it.contains("无法排除") })
    }

    @Test
    fun bedrockConditionalDoesNotFakeScoreComplement() {
        val result = plan(
            Table(
                rows = listOf(
                    Row(params = "tag=a", content = listOf(WithArgDraft.Text("A"))),
                    Row(params = "scores={k=1}", content = listOf(WithArgDraft.Text("B"))),
                    Row(params = "tag=c", content = listOf(WithArgDraft.Text("C")))
                )
            ),
            includeDefaultFallback = false
        )
        val cmd = result.bedrock.single()
        // 第三个条件不能生成 scores={k=!1}：它会把"没有 k 分数"的人排掉。
        assertFalse(cmd, cmd.contains("k=!1"))
        assertTrue(result.warnings.any { it.contains("无法排除") })
    }

    @Test
    fun bedrockFirstMatchProducesMultipleCommands() {
        val result = plan(
            Table(
                rows = listOf(
                    Row(params = "tag=a", content = listOf(WithArgDraft.Text("A"))),
                    Row(params = "scores={k=1}", content = listOf(WithArgDraft.Text("B")))
                )
            ),
            bedrockFirstMatch = true
        )
        assertEquals(3, result.bedrock.size)
        assertTrue(result.bedrock[1], result.bedrock[1].contains("unless entity @s[tag=a]"))
    }

    @Test
    fun emptyRowContentStillLeavesValidComponent() {
        val result = plan(
            Table(rows = listOf(Row(params = "tag=a", content = emptyList()))),
            includeDefaultFallback = false
        )
        assertFalse(result.java[0], result.java[0].contains(":{}"))
        assertTrue(result.java[0], result.java[0].contains("\"Hello !\""))
    }

    @Test
    fun selectorPrefixInsideParamsIsRemovedWithWarning() {
        val result = plan(
            Table(rows = listOf(Row(params = "@a[tag=a]", content = listOf(WithArgDraft.Text("A")))))
        )
        assertTrue(result.java[0], result.java[0].contains("@a[tag=a]"))
        assertTrue(result.warnings.any { it.contains("不要写 @a") })
    }

    @Test
    fun sectionCodeInRowContentIsConverted() {
        val result = plan(
            Table(rows = listOf(Row(params = "tag=a", content = listOf(WithArgDraft.Text("§aX")))))
        )
        assertTrue(result.java[0], result.java[0].contains("\"color\":\"green\""))
    }

    @Test
    fun simplerMarkerSurvivesComponentConversion() {
        val token = TextComponentHelper.TextComponent(
            TextComponentHelper.ComponentType.TRANSLATE,
            TextComponentHelper.SIMPLE_TRANSLATE_KEY
        )
        val java = TextComponentHelper.convertToJavaJson(listOf(token))
        assertTrue(java, java.contains("\"translate\":\"${TextComponentHelper.SIMPLE_TRANSLATE_KEY}\""))

        val warnings = mutableListOf<String>()
        val bedrock = TextComponentHelper.convertToBedrockJson(listOf(token), warnings = warnings)
        assertTrue(bedrock, bedrock.contains("\"translate\":\"${TextComponentHelper.SIMPLE_TRANSLATE_KEY}\""))
        assertTrue(warnings.isEmpty())
    }

    @Test
    fun bedrockConditionalPadsEmptyArgToAvoidPercentFallback() {
        val warnings = mutableListOf<String>()
        val result = SimpleTranslatePlanner.plan(
            table = Table(rows = listOf(Row(params = "tag=a", content = listOf(WithArgDraft.Text("A"))))),
            javaMessageJson = """{"translate":"__simpler_translate__"}""",
            bedrockMessageJson = """{"rawtext":[{"translate":"__simpler_translate__"}]}""",
            javaSelector = "@a",
            bedrockSelector = "@a",
            javaPrefix = null,
            bedrockPrefix = null,
            includeDefaultFallback = false,
            context = null,
            nbtSyntax = VersionDiff.NbtSyntax.MODERN,
            target = VersionSpec.LATEST,
            mNHandling = "font",
            mnCFEnabled = false,
            separatorAsTextComponent = false,
            bedrockColorToRgb = true,
            warnings = warnings
        )
        val cmd = result.bedrock.single()
        val json = com.google.gson.JsonParser.parseString(cmd.substringAfter("tellraw @s ")).asJsonObject
        val row = json.getAsJsonArray("rawtext")[0].asJsonObject
        assertEquals("%%2", row.get("translate").asString)
        val with = row.getAsJsonObject("with").getAsJsonArray("rawtext")
        assertEquals(3, with.size())
        assertEquals("@s[tag=a]", with[0].asJsonObject.get("selector").asString)
        assertEquals("A", with[1].asJsonObject.get("text").asString)
        assertEquals("", with[2].asJsonObject.get("text").asString)
    }

    @Test
    fun bedrockConditionalMultiItemContentUsesNestedTranslateConcat() {
        val result = plan(
            Table(
                rows = listOf(
                    Row(
                        params = "tag=a",
                        content = listOf(
                            WithArgDraft.Text("A", color = "red"),
                            WithArgDraft.Text("B")
                        )
                    )
                )
            ),
            includeDefaultFallback = false
        )
        val cmd = result.bedrock.single()
        val json = com.google.gson.JsonParser.parseString(cmd.substringAfter("tellraw @s ")).asJsonObject
        val row = json.getAsJsonArray("rawtext")[0].asJsonObject
        val with = row.getAsJsonObject("with").getAsJsonArray("rawtext")
        assertEquals(3, with.size())
        val content = with[1].asJsonObject
        assertTrue(content.toString(), content.has("translate") && content.get("translate").asString.startsWith("%%s"))
        assertFalse(content.toString(), content.has("rawtext"))
        // 样式在行内容里结束，尾部必须补 §r
        assertTrue(cmd, cmd.contains("§r"))
    }

    @Test
    fun bedrockStyledRowContentResetsStyleAfterToken() {
        val result = plan(
            Table(rows = listOf(Row(params = "tag=a", content = listOf(WithArgDraft.Text("A", color = "red")))))
        )
        val cmd = result.bedrock.single()
        assertTrue(cmd, cmd.contains("§cA"))
        val idxA = cmd.indexOf("§cA")
        val idxReset = cmd.indexOf("§r", idxA)
        assertTrue(cmd, idxReset > idxA)
    }

    @Test
    fun bedrockConditionalPadsTwiceWhenContentCanVanish() {
        val warnings = mutableListOf<String>()
        val result = SimpleTranslatePlanner.plan(
            table = Table(rows = listOf(Row(params = "tag=a", content = listOf(WithArgDraft.Selector("@s[tag=b]"))))),
            javaMessageJson = """{"translate":"__simpler_translate__"}""",
            bedrockMessageJson = """{"rawtext":[{"translate":"__simpler_translate__"}]}""",
            javaSelector = "@a",
            bedrockSelector = "@a",
            javaPrefix = null,
            bedrockPrefix = null,
            includeDefaultFallback = false,
            context = null,
            nbtSyntax = VersionDiff.NbtSyntax.MODERN,
            target = VersionSpec.LATEST,
            mNHandling = "font",
            mnCFEnabled = false,
            separatorAsTextComponent = false,
            bedrockColorToRgb = true,
            warnings = warnings
        )
        val cmd = result.bedrock.single()
        val json = com.google.gson.JsonParser.parseString(cmd.substringAfter("tellraw @s ")).asJsonObject
        val with = json.getAsJsonArray("rawtext")[0].asJsonObject
            .getAsJsonObject("with").getAsJsonArray("rawtext")
        assertEquals(4, with.size())
        assertEquals("", with[2].asJsonObject.get("text").asString)
        assertEquals("", with[3].asJsonObject.get("text").asString)
    }
}
