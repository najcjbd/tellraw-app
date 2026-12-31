package com.tellraw.app.ui.components

import com.tellraw.app.util.SimpleTranslatePlanner
import com.tellraw.app.util.SimpleTranslatePlanner.Row
import com.tellraw.app.util.SimpleTranslatePlanner.Table
import com.tellraw.app.util.VersionDiff
import com.tellraw.app.util.WithArgDraft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SimpleTranslateRestoreTest {

    private fun plan(table: Table, javaMsg: String, bedrockMsg: String, fallback: Boolean): SimpleTranslatePlanner.Result {
        val warnings = mutableListOf<String>()
        return SimpleTranslatePlanner.plan(
            table = table,
            javaMessageJson = javaMsg,
            bedrockMessageJson = bedrockMsg,
            javaSelector = "@a",
            bedrockSelector = "@a",
            javaPrefix = null,
            bedrockPrefix = null,
            includeDefaultFallback = fallback,
            context = null,
            nbtSyntax = VersionDiff.NbtSyntax.MODERN,
            target = com.tellraw.app.model.VersionSpec.LATEST,
            mNHandling = "font",
            mnCFEnabled = false,
            separatorAsTextComponent = false,
            bedrockColorToRgb = true,
            warnings = warnings
        )
    }

    @Test
    fun restoresSelectorModeBedrockDropsPaddingAndUnwrapsMultiContent() {
        val msgJava = """{"translate":"__simpler_translate__"}"""
        val msgBedrock = """{"rawtext":[{"translate":"__simpler_translate__"}]}"""
        val result = plan(
            Table(rows = listOf(
                Row(params = "tag=a", content = listOf(
                    WithArgDraft.Text("A", color = "red"),
                    WithArgDraft.Text("B")
                )),
                Row(params = "tag=b", content = listOf(WithArgDraft.Text("C")))
            )),
            msgJava, msgBedrock, fallback = false
        )
        val cmd = result.bedrock.single()
        val restored = restoreRowsFromBedrock(cmd)
        assertFalse(restored.scoreMode)
        assertEquals("cmd=$cmd restored=${restored.rows}", 2, restored.rows.size)
        val first = restored.rows[0].content
        assertEquals("cmd=$cmd rows=${restored.rows}", 2, first.size)
        assertEquals("§cA", (first[0] as WithArgDraft.Text).text)
        assertEquals("§rB", (first[1] as WithArgDraft.Text).text)
        assertEquals("C", (restored.rows[1].content.single() as WithArgDraft.Text).text)
    }

    @Test
    fun restoresScoreModeBedrockAndIgnoresFallbackLine() {
        val result = plan(
            Table(
                rows = listOf(
                    Row(content = listOf(WithArgDraft.Text("A"))),
                    Row(content = listOf(
                        WithArgDraft.Text("B", color = "gold"),
                        WithArgDraft.Text("C")
                    ))
                ),
                scoreMode = true,
                scoreObjective = "t"
            ),
            """{"text":"Hi ","extra":[{"translate":"__simpler_translate__"},{"text":"!"}]}""",
            """{"rawtext":[{"text":"Hi "},{"translate":"__simpler_translate__"},{"text":"!"}]}""",
            fallback = true
        )
        val cmdText = result.bedrock.joinToString("\n")
        val restored = restoreRowsFromBedrock(cmdText)
        assertTrue(restored.scoreMode)
        assertEquals("t", restored.scoreObjective)
        assertEquals("cmd=$cmdText restored=${restored.rows}", 2, restored.rows.size)
        val second = restored.rows[1].content
        assertEquals("rows=${restored.rows}", 2, second.size)
        assertEquals("§6B", (second[0] as WithArgDraft.Text).text)
        assertEquals("§rC", (second[1] as WithArgDraft.Text).text)
    }

    @Test
    fun restoresJavaScoreModeWithTagAndSkipsFallback() {
        val result = plan(
            Table(
                rows = listOf(
                    Row(content = listOf(WithArgDraft.Text("A"))),
                    Row(content = listOf(WithArgDraft.Text("B")))
                ),
                scoreMode = true,
                scoreObjective = "t"
            ),
            """{"text":"Hi ","extra":[{"translate":"__simpler_translate__"},{"text":"!"}]}""",
            """{"rawtext":[{"text":"Hi "},{"translate":"__simpler_translate__"},{"text":"!"}]}""",
            fallback = true
        )
        // 加上带 tag 的基础选择器重新生成
        val tagged = plan(
            Table(
                rows = listOf(
                    Row(content = listOf(WithArgDraft.Text("A"))),
                    Row(content = listOf(WithArgDraft.Text("B")))
                ),
                scoreMode = true,
                scoreObjective = "t"
            ),
            """{"translate":"__simpler_translate__"}""",
            """{"rawtext":[{"translate":"__simpler_translate__"}]}""",
            fallback = false
        )
        // 直接构造带基础 tag 的 Java 命令，验证 as 选择器解析与门控识别
        val lines = tagged.java.joinToString("\n") + "\n" +
            "execute as @a[tag=vip] unless entity @s[scores={t=1..2}] run tellraw @s {\"text\":\"!\"}"
        val restored = restoreRowsFromJava(lines, null, VersionDiff.NbtSyntax.MODERN)
        assertTrue(restored.scoreMode)
        assertEquals("t", restored.scoreObjective)
        assertEquals(2, restored.rows.size)
        assertTrue(result.java.isNotEmpty())
    }

    @Test
    fun javaRestoreHandlesBracketsInsideNbtAndLastAsSelector() {
        val line = "execute as @e[type=armor_stand] as @a[nbt={foo:[1,2]}] run tellraw @s {\"text\":\"Hi\"}"
        val restored = restoreRowsFromJava(line, null, VersionDiff.NbtSyntax.MODERN)
        assertFalse(restored.scoreMode)
        assertEquals(1, restored.rows.size)
        assertEquals("nbt={foo:[1,2]}", restored.rows[0].params)
        assertEquals(listOf("Hi"), restored.rows[0].content.map { (it as WithArgDraft.Text).text })
    }

    @Test
    fun selectorModeRestoreStripsSurroundingTextAndSyntheticFallbackRow() {
        val result = plan(
            Table(rows = listOf(
                Row(params = "tag=a", content = listOf(WithArgDraft.Text("A"))),
                Row(params = "tag=b", content = listOf(WithArgDraft.Text("B")))
            )),
            """{"text":"Hello ","extra":[{"translate":"__simpler_translate__"},{"text":"!"}]}""",
            """{"rawtext":[{"text":"Hello "},{"translate":"__simpler_translate__"},{"text":"!"}]}""",
            fallback = true
        )
        val restored = restoreRowsFromBedrock(result.bedrock.single())
        assertFalse(restored.scoreMode)
        assertEquals("rows=${restored.rows}", 2, restored.rows.size)
        assertEquals(listOf("A"), restored.rows[0].content.map { (it as WithArgDraft.Text).text })
        assertEquals(listOf("B"), restored.rows[1].content.map { (it as WithArgDraft.Text).text })
    }

    @Test
    fun javaRestoreStripsSurroundingPrefixSuffixFromSingleTextRows() {
        val result = plan(
            Table(rows = listOf(
                Row(params = "tag=a", content = listOf(WithArgDraft.Text("A"))),
                Row(params = "tag=b", content = listOf(WithArgDraft.Text("B")))
            )),
            """{"text":"Hello ","extra":[{"translate":"__simpler_translate__"},{"text":"!"}]}""",
            """{"rawtext":[{"text":"Hello "},{"translate":"__simpler_translate__"},{"text":"!"}]}""",
            fallback = true
        )
        val restored = restoreRowsFromJava(result.java.joinToString("\n"), null, VersionDiff.NbtSyntax.MODERN)
        assertEquals("rows=${restored.rows}", 2, restored.rows.size)
        assertEquals(listOf("A"), restored.rows[0].content.map { (it as WithArgDraft.Text).text })
        assertEquals(listOf("B"), restored.rows[1].content.map { (it as WithArgDraft.Text).text })
    }
}
