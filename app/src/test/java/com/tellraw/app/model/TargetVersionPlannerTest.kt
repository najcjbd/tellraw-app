package com.tellraw.app.model

import com.tellraw.app.model.FeatureGate.Feature
import org.junit.Assert.*
import org.junit.Test

class TargetVersionPlannerTest {
    private fun v(s: String) = VersionSpec.parse(s)

    @Test fun oldVersionsFallBackToSay() {
        val p = TargetVersionPlanner.plan(v("1.7.1"))
        assertEquals(TargetVersionPlanner.OutputKind.SAY, p.kind)
        assertTrue(p.notes.any { it.contains("say") })
        val b = TargetVersionPlanner.plan(v("bedrock:1.8.9"))
        assertEquals(TargetVersionPlanner.OutputKind.SAY, b.kind)
    }

    @Test fun tellrawAvailableUsesTellraw() {
        assertEquals(TargetVersionPlanner.OutputKind.TELLRAW, TargetVersionPlanner.plan(v("1.7.2")).kind)
        assertEquals(TargetVersionPlanner.OutputKind.TELLRAW, TargetVersionPlanner.plan(v("bedrock:1.9.0")).kind)
        assertEquals(TargetVersionPlanner.OutputKind.TELLRAW, TargetVersionPlanner.plan(null).kind)
    }

    @Test fun featureNotes() {
        val p = TargetVersionPlanner.plan(
            v("1.20.4"),
            setOf(Feature.EXECUTE_ITEMS, Feature.EXECUTE_STOPWATCH, Feature.EQUIPMENT_PREDICATE)
        )
        assertEquals(TargetVersionPlanner.OutputKind.TELLRAW, p.kind)
        assertEquals(3, p.notes.size)
        // 26.2 上 slots 还不存在
        assertTrue(TargetVersionPlanner.plan(v("26.2"), setOf(Feature.EXECUTE_SLOTS)).notes.isNotEmpty())
        assertTrue(TargetVersionPlanner.plan(v("26.3"), setOf(Feature.EXECUTE_SLOTS)).notes.isEmpty())
    }

    @Test fun unsupportedExecuteTokens() {
        // items 需要 1.20.5（24w10a）
        assertEquals(
            "items",
            TargetVersionPlanner.unsupportedExecuteToken(
                "execute if items entity @s armor.head *", v("1.20.4")
            )
        )
        assertNull(
            TargetVersionPlanner.unsupportedExecuteToken(
                "execute if items entity @s armor.head *", v("1.20.5")
            )
        )
        // stopwatch 需要 1.21.11(25w41a)
        assertEquals(
            "stopwatch",
            TargetVersionPlanner.unsupportedExecuteToken("execute if stopwatch 5", v("1.21.4"))
        )
        // slots 只有 26.3+
        assertEquals(
            "slots",
            TargetVersionPlanner.unsupportedExecuteToken("execute if slots block ~ ~ ~", v("26.2"))
        )
        assertNull(
            TargetVersionPlanner.unsupportedExecuteToken("execute if slots block ~ ~ ~", v("26.3"))
        )
        // run function / tag 值里的 function/items 不是条件名，不应误判
        assertNull(
            TargetVersionPlanner.unsupportedExecuteToken(
                "execute as @a run function ns:f", v("1.19.3")
            )
        )
        assertNull(
            TargetVersionPlanner.unsupportedExecuteToken(
                "execute if entity @s[tag=items]", v("1.20.4")
            )
        )
        assertEquals(
            "function",
            TargetVersionPlanner.unsupportedExecuteToken(
                "execute if function ns:f", v("1.19.3")
            )
        )
        // 目标最新版不门控
        assertNull(TargetVersionPlanner.unsupportedExecuteToken("execute if items entity @s armor.head *", null))
    }

    @Test fun quotedNbtTextDoesNotCountAsExecuteCondition() {
        assertNull(
            TargetVersionPlanner.unsupportedExecuteToken(
                """execute if entity @s[nbt={display:{Name:'"if items"'}}]""", v("1.20.4")
            )
        )
    }

    @Test fun featuresUsedByIgnoresQuotedTextAndCrossEditionParams() {
        assertTrue(
            TargetVersionPlanner.featuresUsedBy("@a[family=undead]", null)
                .contains(Feature.FAMILY_PARAM)
        )
        assertTrue(
            TargetVersionPlanner.featuresUsedBy("@n", null).contains(Feature.AT_N)
        )
        assertTrue(
            TargetVersionPlanner.featuresUsedBy("""@a[tag="@n"]""", null).none { it == Feature.AT_N }
        )
        assertTrue(
            TargetVersionPlanner.featuresUsedBy("""@a[nbt={display:{Name:'"hasitem={item=diamond}"'}}]""", null)
                .none { it == Feature.HASITEM_PARAM }
        )
        assertTrue(
            TargetVersionPlanner.featuresUsedBy(
                "@a", """execute if entity @s[nbt={display:{Name:'"if items"'}}]"""
            ).none { it == Feature.EXECUTE_ITEMS }
        )
        assertTrue(
            TargetVersionPlanner.featuresUsedBy("@a", "execute if items entity @s armor.head *")
                .contains(Feature.EXECUTE_ITEMS)
        )
        assertTrue(
            TargetVersionPlanner.featuresUsedBy("@a", "execute if slots block ~ ~ ~")
                .contains(Feature.EXECUTE_SLOTS)
        )
        assertTrue(
            TargetVersionPlanner.featuresUsedBy("@a", "execute if stopwatch sw 1..5")
                .contains(Feature.EXECUTE_STOPWATCH)
        )
    }
}
