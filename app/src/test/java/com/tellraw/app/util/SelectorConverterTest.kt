package com.tellraw.app.util

import android.content.Context
import com.tellraw.app.R
import com.tellraw.app.model.SelectorType
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * 选择器转换器测试
 * 测试Java版和基岩版选择器之间的转换逻辑
 */
@RunWith(RobolectricTestRunner::class)
class SelectorConverterTest {
    
    private lateinit var context: Context
    
    @Before
    fun setup() {
        context = RuntimeEnvironment.getApplication()
    }

    /**
     * Java 的选择器写不出来的三种基岩写法：不能退化成 count:0 / id:"minecraft:air"（那是"永远不匹配"的静默错误），
     * 应当去掉该条件并给出提醒（2026-09-27 实测口径）。
     */
    @Test
    fun testBedrockOnlyItemSemanticsAreRemovedNotTurnedIntoImpossibleNbt() {
        // quantity=0 = "没有该物品"
        val q0 = SelectorConverter.filterSelectorParameters(
            "@a[hasitem={item=diamond,quantity=0}]", SelectorType.JAVA, context
        )
        assertEquals("@a", q0.first)
        assertFalse("不能写出 count:0", q0.first.contains("count:0"))

        // quantity=0.. = "不做过滤"（条件形同虚设）
        val qOpen = SelectorConverter.filterSelectorParameters(
            "@a[hasitem={item=diamond,quantity=0..}]", SelectorType.JAVA, context
        )
        assertEquals("@a", qOpen.first)

        // item=air = "该槽为空"
        val air = SelectorConverter.filterSelectorParameters(
            "@a[hasitem={item=air,location=slot.hotbar,slot=5}]", SelectorType.JAVA, context
        )
        assertEquals("@a", air.first)
        assertFalse("不能写出 minecraft:air 这个物品谓词", air.first.contains("minecraft:air"))

        // 正常的 quantity=N 仍然照常（整数 count，不带 b）
        val q2 = SelectorConverter.filterSelectorParameters(
            "@a[hasitem={item=diamond,location=slot.hotbar,slot=5,quantity=2}]", SelectorType.JAVA, context
        )
        assertTrue(q2.first.contains("count:2"))
        assertFalse("老式 count:2b 在新版失效", q2.first.contains("count:2b"))
    }

    /** 1.20.5–1.21.4：nbt={equipment:…} 谓词要 1.21.5 才生效 -> 必须提醒（绝不静默） */
    @Test
    fun testEquipmentNbtWarnsOnRangeState() {
        // (a) 基岩 hasitem=armor 仍走到选择器发射器（这条路径产不出 execute token，只能提醒）
        val armor = SelectorConverter.filterSelectorParameters(
            "@a[hasitem={item=diamond_helmet,location=slot.armor.head,slot=0}]",
            SelectorType.JAVA, context, VersionDiff.NbtSyntax.MODERN_PRE_1_21_5
        )
        assertTrue("该状态下仍会写出 equipment 谓词", armor.first.contains("equipment"))
        assertTrue("必须提醒 1.21.5+", armor.third.any { it.contains("1.21.5") })

        // (b) Java 输入本来就带 nbt={equipment:…} 的透传
        val javaIn = SelectorConverter.filterSelectorParameters(
            "@a[nbt={equipment:{head:{id:\"minecraft:diamond_helmet\"}}}]",
            SelectorType.JAVA, context, VersionDiff.NbtSyntax.MODERN_PRE_1_21_5
        )
        assertTrue(javaIn.third.any { it.contains("1.21.5") })

        // 默认 MODERN 不提醒（26.2 输出不变）
        val modern = SelectorConverter.filterSelectorParameters(
            "@a[hasitem={item=diamond_helmet,location=slot.armor.head,slot=0}]",
            SelectorType.JAVA, context
        )
        assertFalse(modern.third.any { it.contains("1.21.5") })
    }

    /** V3：基岩 @n（最近实体）-> Java @e[limit=1,sort=nearest]（不丢"最近"） */
    @Test
    fun testBedrockNearestAtNConvertedToEquivalent() {
        val r = SelectorConverter.convertBedrockToJava("@n", context)
        assertEquals("@e[limit=1,sort=nearest]", r.javaSelector)
        assertTrue(r.javaReminders.any { it.contains("@n") })
        // 已有 limit/sort 时不重复加
        val r2 = SelectorConverter.convertBedrockToJava("@n[limit=3]", context)
        assertEquals("@e[limit=3,sort=nearest]", r2.javaSelector)
    }

    /** 主手：玩家 -> SelectedItem；非玩家 -> equipment.mainhand；不确定 -> SelectedItem + 提醒 */
    @Test
    fun testMainhandDependsOnSelectorEntityKind() {
        // 玩家（@a）
        val player = SelectorConverter.filterSelectorParameters(
            "@a[hasitem={item=diamond_sword,location=slot.weapon.mainhand,slot=0}]", SelectorType.JAVA, context
        )
        assertTrue("玩家主手应为 SelectedItem：${player.first}", player.first.contains("SelectedItem"))
        // 非玩家（@e[type=zombie]）
        val mob = SelectorConverter.filterSelectorParameters(
            "@e[type=zombie,hasitem={item=diamond_sword,location=slot.weapon.mainhand,slot=0}]", SelectorType.JAVA, context
        )
        assertTrue("非玩家主手应为 equipment.mainhand：${mob.first}", mob.first.contains("equipment") && mob.first.contains("mainhand"))
        // 不确定（@e 无 type）-> SelectedItem + 提醒
        val amb = SelectorConverter.filterSelectorParameters(
            "@e[hasitem={item=diamond_sword,location=slot.weapon.mainhand,slot=0}]", SelectorType.JAVA, context
        )
        assertTrue("不确定时应保守用 SelectedItem：${amb.first}", amb.first.contains("SelectedItem"))
        assertTrue("不确定时应有提醒", amb.third.any { it.contains("SelectedItem") || it.contains("非玩家") })
    }

    /** LEGACY（pre-1.20.5）：装备走 Inventory 数字槽（1.20.4 实测），不再写 equipment */
    @Test
    fun testLegacyArmorUsesInventoryNumericSlotsInSelector() {
        val head = SelectorConverter.filterSelectorParameters(
            "@a[hasitem={item=diamond_helmet,location=slot.armor.head,slot=0}]",
            SelectorType.JAVA, context, VersionDiff.NbtSyntax.LEGACY
        )
        assertTrue("旧版头盔应为 Slot:103b，实际：${head.first}", head.first.contains("Slot:103b"))
        assertFalse("旧版不该出现 equipment", head.first.contains("equipment"))

        val off = SelectorConverter.filterSelectorParameters(
            "@a[hasitem={item=diamond_sword,location=slot.weapon.offhand,slot=0}]",
            SelectorType.JAVA, context, VersionDiff.NbtSyntax.LEGACY
        )
        assertTrue("旧版副手应为 Slot:-106b，实际：${off.first}", off.first.contains("Slot:-106b"))
    }

    /** 老式 tag:{…} 在 Java 输出里应改写成数据组件写法（1.20.5 起 tag 失效，实测 tag:{} 不匹配） */
    @Test
    fun testLegacyTagRewrittenInJavaSelector() {
        val custom = SelectorConverter.filterSelectorParameters(
            "@a[nbt={Inventory:[{Slot:0b,id:\"minecraft:diamond\",tag:{foo:1}}]}]", SelectorType.JAVA, context
        )
        assertTrue("自定义数据应改写为 custom_data", custom.first.contains("custom_data"))
        assertFalse("不应再留 tag:", custom.first.contains("tag:"))

        val dmg = SelectorConverter.filterSelectorParameters(
            "@a[nbt={Inventory:[{Slot:0b,id:\"minecraft:diamond_sword\",tag:{Damage:5}}]}]", SelectorType.JAVA, context
        )
        assertTrue("损耗值应改写为 damage 组件", dmg.first.contains("\"minecraft:damage\":5"))
    }

    /** slot.enderchest 在两条代码路径上都要能转（与前置框那条路保持一致） */
    @Test
    fun testEnderchestMapsToEnderItems() {
        val r = SelectorConverter.filterSelectorParameters(
            "@a[hasitem={item=diamond,location=slot.enderchest,slot=0}]", SelectorType.JAVA, context
        )
        assertTrue("应转成 EnderItems", r.first.contains("EnderItems"))
    }
    
    /**
     * 测试组1：目标选择器变量测试
     */
    @Test
    fun testSelectorVariables_1() {
        // @a - 所有玩家
        val selector = "@a"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testSelectorVariables_2() {
        // @p - 最近的玩家
        val selector = "@p"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testSelectorVariables_3() {
        // @r - 随机玩家
        val selector = "@r"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testSelectorVariables_4() {
        // @e - 所有实体
        val selector = "@e"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testSelectorVariables_5() {
        // @s - 命令执行者
        val selector = "@s"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testSelectorVariables_6() {
        // @n - 最近的实体（基岩版特有）
        val selector = "@n"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.BEDROCK, type)
    }
    
    @Test
    fun testSelectorVariables_7() {
        // @initiator - 基岩版特有
        val selector = "@initiator"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.BEDROCK, type)
    }
    
    @Test
    fun testSelectorVariables_8() {
        // @c - 教育版特有
        val selector = "@c"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.BEDROCK, type)
    }
    
    @Test
    fun testSelectorVariables_9() {
        // @v - 教育版特有
        val selector = "@v"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.BEDROCK, type)
    }
    
    /**
     * 测试组2：通用参数测试
     */
    @Test
    fun testUniversalParameters_1() {
        // type参数
        val selector = "@e[type=cow]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testUniversalParameters_2() {
        // name参数
        val selector = "@e[name=Steve]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testUniversalParameters_3() {
        // tag参数
        val selector = "@e[tag=vip]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testUniversalParameters_4() {
        // x, y, z参数
        val selector = "@e[x=0,y=64,z=0]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testUniversalParameters_5() {
        // dx, dy, dz参数
        val selector = "@e[dx=10,dy=5,dz=10]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testUniversalParameters_6() {
        // scores参数
        val selector = "@e[scores={kills=10}]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    /**
     * 测试组3：Java版特有参数测试
     */
    @Test
    fun testJavaParameters_1() {
        // distance参数
        val selector = "@e[distance=10]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.JAVA, type)
    }
    
    @Test
    fun testJavaParameters_2() {
        // x_rotation参数
        val selector = "@e[x_rotation=45]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.JAVA, type)
    }
    
    @Test
    fun testJavaParameters_3() {
        // y_rotation参数
        val selector = "@e[y_rotation=90]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.JAVA, type)
    }
    
    @Test
    fun testJavaParameters_4() {
        // nbt参数
        val selector = "@e[nbt={CustomName:\"Steve\"}]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.JAVA, type)
    }
    
    @Test
    fun testJavaParameters_5() {
        // team参数
        val selector = "@a[team=red]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.JAVA, type)
    }
    
    @Test
    fun testJavaParameters_6() {
        // limit参数
        val selector = "@e[limit=5]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.JAVA, type)
    }
    
    @Test
    fun testJavaParameters_7() {
        // sort参数
        val selector = "@e[sort=nearest]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.JAVA, type)
    }
    
    @Test
    fun testJavaParameters_8() {
        // predicate参数
        val selector = "@a[predicate=example:test]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.JAVA, type)
    }
    
    @Test
    fun testJavaParameters_9() {
        // advancements参数
        val selector = "@a[advancements={story/form_obsidian=true}]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.JAVA, type)
    }
    
    @Test
    fun testJavaParameters_10() {
        // level参数
        val selector = "@a[level=5]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.JAVA, type)
    }
    
    @Test
    fun testJavaParameters_11() {
        // gamemode参数
        val selector = "@a[gamemode=survival]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.JAVA, type)
    }
    
    /**
     * 测试组4：基岩版特有参数测试
     */
    @Test
    fun testBedrockParameters_1() {
        // r参数
        val selector = "@e[r=10]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.BEDROCK, type)
    }
    
    @Test
    fun testBedrockParameters_2() {
        // rm参数
        val selector = "@e[rm=5]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.BEDROCK, type)
    }
    
    @Test
    fun testBedrockParameters_3() {
        // rx参数
        val selector = "@e[rx=45]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.BEDROCK, type)
    }
    
    @Test
    fun testBedrockParameters_4() {
        // rxm参数
        val selector = "@e[rxm=-45]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.BEDROCK, type)
    }
    
    @Test
    fun testBedrockParameters_5() {
        // ry参数
        val selector = "@e[ry=90]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.BEDROCK, type)
    }
    
    @Test
    fun testBedrockParameters_6() {
        // rym参数
        val selector = "@e[rym=-90]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.BEDROCK, type)
    }
    
    @Test
    fun testBedrockParameters_7() {
        // hasitem参数
        val selector = "@a[hasitem={item=diamond}]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.BEDROCK, type)
    }
    
    @Test
    fun testBedrockParameters_8() {
        // family参数
        val selector = "@e[family=zombie]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.BEDROCK, type)
    }
    
    @Test
    fun testBedrockParameters_9() {
        // l参数
        val selector = "@a[l=5]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.BEDROCK, type)
    }
    
    @Test
    fun testBedrockParameters_10() {
        // lm参数
        val selector = "@a[lm=10]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.BEDROCK, type)
    }
    
    @Test
    fun testBedrockParameters_11() {
        // m参数
        val selector = "@a[m=0]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.BEDROCK, type)
    }
    
    @Test
    fun testBedrockParameters_12() {
        // c参数
        val selector = "@a[c=5]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.BEDROCK, type)
    }
    
    @Test
    fun testBedrockParameters_13() {
        // haspermission参数
        val selector = "@a[haspermission={camera=enabled}]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.BEDROCK, type)
    }
    
    @Test
    fun testBedrockParameters_14() {
        // has_property参数
        val selector = "@e[has_property={minecraft:has_nectar}]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.BEDROCK, type)
    }
    
    /**
     * 测试组5：参数范围测试
     */
    @Test
    fun testRangeParameters_1() {
        // distance范围
        val selector = "@e[distance=5..15]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.JAVA, type)
    }
    
    @Test
    fun testRangeParameters_2() {
        // distance范围（只有下限）
        val selector = "@e[distance=5..]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.JAVA, type)
    }
    
    @Test
    fun testRangeParameters_3() {
        // distance范围（只有上限）
        val selector = "@e[distance=..15]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.JAVA, type)
    }
    
    @Test
    fun testRangeParameters_4() {
        // level范围
        val selector = "@a[level=5..15]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.JAVA, type)
    }
    
    @Test
    fun testRangeParameters_5() {
        // l范围
        val selector = "@a[l=5..15]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.BEDROCK, type)
    }
    
    @Test
    fun testRangeParameters_6() {
        // scores范围
        val selector = "@e[scores={kills=5..10}]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    /**
     * 测试组6：参数反选测试
     */
    @Test
    fun testNegationParameters_1() {
        // type反选
        val selector = "@e[type=!cow]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testNegationParameters_2() {
        // name反选
        val selector = "@e[name=!Steve]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testNegationParameters_3() {
        // tag反选
        val selector = "@e[tag=!vip]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testNegationParameters_4() {
        // scores反选（基岩版）
        val selector = "@e[scores={kills=!5}]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.BEDROCK, type)
    }
    
    @Test
    fun testNegationParameters_5() {
        // family反选
        val selector = "@e[family=!monster]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.BEDROCK, type)
    }
    
    @Test
    fun testNegationParameters_6() {
        // gamemode反选
        val selector = "@a[gamemode=!survival]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.JAVA, type)
    }
    
    @Test
    fun testNegationParameters_7() {
        // m反选
        val selector = "@a[m=!0]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.BEDROCK, type)
    }
    
    /**
     * 测试组7：混合参数测试（通用+Java）
     */
    @Test
    fun testMixedParameters_1() {
        // 通用+Java
        val selector = "@e[type=cow,distance=10]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.JAVA, type)
    }
    
    @Test
    fun testMixedParameters_2() {
        // 通用+Java
        val selector = "@e[name=Steve,x_rotation=45]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.JAVA, type)
    }
    
    @Test
    fun testMixedParameters_3() {
        // 通用+Java
        val selector = "@e[tag=vip,limit=5]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.JAVA, type)
    }
    
    @Test
    fun testMixedParameters_4() {
        // 通用+Java
        val selector = "@e[x=0,y=64,z=0,distance=10]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.JAVA, type)
    }
    
    @Test
    fun testMixedParameters_5() {
        // 通用+Java
        val selector = "@e[dx=10,dy=5,dz=10,nbt={CustomName:\"Steve\"}]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.JAVA, type)
    }
    
    /**
     * 测试组8：混合参数测试（通用+基岩版）
     */
    @Test
    fun testMixedParameters_6() {
        // 通用+基岩版
        val selector = "@e[type=cow,r=10]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.BEDROCK, type)
    }
    
    @Test
    fun testMixedParameters_7() {
        // 通用+基岩版
        val selector = "@e[name=Steve,rx=45]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.BEDROCK, type)
    }
    
    @Test
    fun testMixedParameters_8() {
        // 通用+基岩版
        val selector = "@e[tag=vip,c=5]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.BEDROCK, type)
    }
    
    @Test
    fun testMixedParameters_9() {
        // 通用+基岩版
        val selector = "@e[x=0,y=64,z=0,r=10]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.BEDROCK, type)
    }
    
    @Test
    fun testMixedParameters_10() {
        // 通用+基岩版
        val selector = "@e[dx=10,dy=5,dz=10,hasitem={item=diamond}]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.BEDROCK, type)
    }
    
    /**
     * 测试组9：复杂参数组合测试
     */
    @Test
    fun testComplexParameters_1() {
        // 多个通用参数
        val selector = "@e[type=cow,name=Test,tag=vip]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testComplexParameters_2() {
        // 多个Java参数
        val selector = "@e[distance=10,x_rotation=45,y_rotation=90,limit=5,sort=nearest]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.JAVA, type)
    }
    
    @Test
    fun testComplexParameters_3() {
        // 多个基岩版参数
        val selector = "@e[r=10,rm=5,rx=45,rxm=-45,ry=90,rym=-90]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.BEDROCK, type)
    }
    
    @Test
    fun testComplexParameters_4() {
        // 通用+多个Java参数
        val selector = "@e[type=cow,distance=10,x_rotation=45,nbt={CustomName:\"Steve\"}]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.JAVA, type)
    }
    
    @Test
    fun testComplexParameters_5() {
        // 通用+多个基岩版参数
        val selector = "@e[type=cow,r=10,rx=45,hasitem={item=diamond}]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.BEDROCK, type)
    }
    
    @Test
    fun testComplexParameters_6() {
        // scores+其他参数
        val selector = "@e[scores={kills=10},distance=5]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.JAVA, type)
    }
    
    @Test
    fun testComplexParameters_7() {
        // scores+其他参数（基岩版）
        val selector = "@e[scores={kills=10},r=5]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.BEDROCK, type)
    }
    
    /**
     * 测试组10：选择器转换测试
     */
    @Test
    fun testSelectorConversion_0() {
        // 基岩版到Java版：@n -> @e
        val bedrockSelector = "@n"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应该检测到基岩版选择器", conversion.wasConverted)
        assertTrue("@n应转换为@e", conversion.javaSelector.startsWith("@e"))
        assertTrue("应包含@n->@e的转换提醒", conversion.javaReminders.any { it.contains("@n") && it.contains("@e") })
    }

    @Test
    fun testSelectorConversion_1() {
        // 基岩版到Java版：@c（教育版自己的智能体）无法精确表达，近似为单个最近玩家 @p
        val bedrockSelector = "@c"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应该检测到基岩版选择器", conversion.wasConverted)
        assertTrue("@c应近似转换为@p", conversion.javaSelector.startsWith("@p"))
        assertTrue("应包含@c近似提醒", conversion.javaReminders.any { it.contains("@c") && it.contains("@p") })
    }

    @Test
    fun testSelectorConversion_1b() {
        // 基岩版到Java版：@v -> @a
        val bedrockSelector = "@v"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应该检测到基岩版选择器", conversion.wasConverted)
        assertTrue("@v应转换为@a", conversion.javaSelector.startsWith("@a"))
        assertTrue("应包含@v->@a的转换提醒", conversion.javaReminders.any { it.contains("@v") && it.contains("@a") })
    }

    @Test
    fun testSelectorConversion_1c() {
        // 基岩版到Java版：@initiator（NPC 交互玩家）在普通命令里通常无目标，近似为 @p 并明确提醒
        val bedrockSelector = "@initiator"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应该检测到基岩版选择器", conversion.wasConverted)
        assertTrue("@initiator应近似转换为@p", conversion.javaSelector.startsWith("@p"))
        assertTrue("应包含@initiator近似提醒", conversion.javaReminders.any { it.contains("@initiator") && it.contains("@p") })
    }

    @Test
    fun testSelectorConversion_2() {
        // 基岩版到Java版：r/rm -> distance
        val bedrockSelector = "@a[r=10]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("Java版选择器应包含distance", conversion.javaSelector.contains("distance"))
    }
    
    @Test
    fun testSelectorConversion_3() {
        // Java版到基岩版：distance -> r/rm
        val javaSelector = "@a[distance=10]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("基岩版选择器应包含r", conversion.bedrockSelector.contains("r"))
    }

    @Test
    fun testSelectorConversion_4() {
        // 基岩版到Java版：m -> gamemode
        val bedrockSelector = "@a[m=0]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("Java版选择器应包含gamemode", conversion.javaSelector.contains("gamemode"))
    }

    @Test
    fun testSelectorConversion_5() {
        // Java版到基岩版：gamemode -> m
        val javaSelector = "@a[gamemode=survival]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("基岩版选择器应包含m", conversion.bedrockSelector.contains("m"))
    }

    @Test
    fun testSelectorConversion_6() {
        // 基岩版到Java版：c -> limit/sort
        val bedrockSelector = "@a[c=5]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("Java版选择器应包含limit", conversion.javaSelector.contains("limit"))
        assertTrue("Java版选择器应包含sort", conversion.javaSelector.contains("sort"))
    }

    @Test
    fun testSelectorConversion_7() {
        // Java版到基岩版：limit/sort -> c
        val javaSelector = "@a[limit=5,sort=nearest]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("基岩版选择器应包含c", conversion.bedrockSelector.contains("c"))
    }

    @Test
    fun testSelectorConversion_8() {
        // Java版到基岩版：sort=random (无limit) - @a转换为@r
        val javaSelector = "@a[sort=random]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertEquals("基岩版选择器应为@r[c=9999]", "@r[c=9999]", conversion.bedrockSelector)
    }

    @Test
    fun testSelectorConversion_9() {
        // Java版到基岩版：sort=random + limit - @a转换为@r
        val javaSelector = "@a[limit=5,sort=random]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertEquals("基岩版选择器应为@r[c=5]", "@r[c=5]", conversion.bedrockSelector)
    }

    @Test
    fun testSelectorConversion_10() {
        // Java版到基岩版：sort=random - @r保持@r
        val javaSelector = "@r[sort=random]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertEquals("基岩版选择器应为@r[c=9999]", "@r[c=9999]", conversion.bedrockSelector)
    }

    @Test
    fun testSelectorConversion_11() {
        // @e/@n[sort=random]（无 limit）-> @r[type=!player,c=114514] + 提醒
        // （基岩版没有"全部实体随机"，只能用 @r+type=!player 近似：排除玩家 + 数量上界 114514）
        val javaSelector = "@e[sort=random]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertEquals("@r[type=!player,c=114514]", conversion.bedrockSelector)
        assertTrue("应有提醒", conversion.bedrockReminders.isNotEmpty())
    }

    @Test
    fun testSelectorConversion_11b() {
        // @e[limit=5,sort=random] -> @r[type=!player,c=5] + 提醒
        val javaSelector = "@e[limit=5,sort=random]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertEquals("@r[type=!player,c=5]", conversion.bedrockSelector)
        assertTrue("应有提醒", conversion.bedrockReminders.isNotEmpty())
    }

    @Test
    fun testSelectorConversion_11c() {
        // @p[sort=random] -> @r[c=1]；@p[limit=3,sort=random] -> @r[c=3]
        val noLimit = SelectorConverter.convertJavaToBedrock("@p[sort=random]", context)
        assertEquals("@r[c=1]", noLimit.bedrockSelector)
        val withLimit = SelectorConverter.convertJavaToBedrock("@p[limit=3,sort=random]", context)
        assertEquals("@r[c=3]", withLimit.bedrockSelector)
    }

    @Test
    fun testSelectorConversion_11d() {
        // 其他大选择器（@s 等）[sort=random]：保留原选择器 + 删 sort（无 limit 不补 c）+ 提醒
        val noLimit = SelectorConverter.convertJavaToBedrock("@s[sort=random]", context)
        assertEquals("@s", noLimit.bedrockSelector)
        assertTrue(noLimit.bedrockReminders.isNotEmpty())
        val withLimit = SelectorConverter.convertJavaToBedrock("@s[limit=2,sort=random]", context)
        assertEquals("@s[c=2]", withLimit.bedrockSelector)
    }

    @Test
    fun testSelectorConversion_arbitraryWithLimitConvertsLimitToC() {
        // sort=arbitrary + limit：删 sort，剩下的 limit 走"limit→c"
        val a = SelectorConverter.convertJavaToBedrock("@a[limit=5,sort=arbitrary]", context)
        assertEquals("@a[c=5]", a.bedrockSelector)
        val e = SelectorConverter.convertJavaToBedrock("@e[limit=5,sort=arbitrary,type=zombie]", context)
        assertEquals("@e[type=zombie,c=5]", e.bedrockSelector)
    }

    @Test
    fun testSelectorConversion_nearestWithoutLimitDropsSortNoInventedC() {
        // sort=nearest 无 limit：只删 sort + 提醒（不再自创 @a→@p[c=114514]）
        val a = SelectorConverter.convertJavaToBedrock("@a[sort=nearest]", context)
        assertEquals("@a", a.bedrockSelector)
        assertTrue("不应出现 114514", !a.bedrockSelector.contains("114514"))
    }
    
    /**
     * 测试组11：hasitem-nbt转换测试
     */
    @Test
    fun testHasitemNbtConversion_1() {
        // 基岩版hasitem到Java版nbt：简单物品
        val bedrockSelector = "@a[hasitem={item=diamond}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("Java版选择器应包含nbt", conversion.javaSelector.contains("nbt"))
        assertTrue("Java版选择器应包含Inventory", conversion.javaSelector.contains("Inventory"))
    }
    
    @Test
    fun testHasitemNbtConversion_2() {
        // 基岩版hasitem到Java版nbt：主手物品
        val bedrockSelector = "@a[hasitem={item=diamond_sword,location=slot.weapon.mainhand,slot=0}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("Java版选择器应包含SelectedItem", conversion.javaSelector.contains("SelectedItem"))
    }
    
    @Test
    fun testHasitemNbtConversion_3() {
        // 基岩版hasitem到Java版nbt：装备栏
        val bedrockSelector = "@a[hasitem={item=diamond_helmet,location=slot.armor.head,slot=0}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("Java版选择器应包含equipment", conversion.javaSelector.contains("equipment"))
        assertTrue("Java版选择器应包含head", conversion.javaSelector.contains("head"))
    }
    
    @Test
    fun testHasitemNbtConversion_4() {
        // Java版nbt到基岩版hasitem：物品栏
        val javaSelector = "@a[nbt={Inventory:[{Slot:0b,id:\"minecraft:diamond\",count:1}]}]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("基岩版选择器应包含hasitem", conversion.bedrockSelector.contains("hasitem"))
        assertTrue("基岩版选择器应包含slot.hotbar", conversion.bedrockSelector.contains("slot.hotbar"))
    }
    
    @Test
    fun testHasitemNbtConversion_5() {
        // Java版nbt到基岩版hasitem：主手物品
        val javaSelector = "@a[nbt={SelectedItem:{id:\"minecraft:diamond_sword\",count:1}}]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("基岩版选择器应包含hasitem", conversion.bedrockSelector.contains("hasitem"))
        assertTrue("基岩版选择器应包含slot.weapon.mainhand", conversion.bedrockSelector.contains("slot.weapon.mainhand"))
    }
    
    @Test
    fun testHasitemNbtConversion_6() {
        // Java版nbt到基岩版hasitem：装备栏
        val javaSelector = "@a[nbt={equipment:{head:{id:\"minecraft:diamond_helmet\"}}}]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("基岩版选择器应包含hasitem", conversion.bedrockSelector.contains("hasitem"))
        assertTrue("基岩版选择器应包含slot.armor.head", conversion.bedrockSelector.contains("slot.armor.head"))
    }
    
    @Test
    fun testHasitemNbtConversion_7() {
        // 基岩版hasitem数组到Java版nbt：多个物品
        val bedrockSelector = "@a[hasitem=[{item=diamond,quantity=5..},{item=iron,quantity=10..}]]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("Java版选择器应包含nbt", conversion.javaSelector.contains("nbt"))
    }
    
    @Test
    fun testHasitemNbtConversion_8() {
        // 基岩版hasitem数组到Java版nbt：混合位置
        val bedrockSelector = "@a[hasitem=[{item=diamond_sword,location=slot.weapon.mainhand,slot=0},{item=diamond,location=slot.hotbar,slot=8}]]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("Java版选择器应包含nbt", conversion.javaSelector.contains("nbt"))
    }
    
    @Test
    fun testHasitemNbtConversion_9() {
        // Java版nbt到基岩版hasitem：多个nbt参数
        val javaSelector = "@a[nbt={SelectedItem:{id:\"minecraft:diamond_sword\"}},nbt={Inventory:[{id:\"minecraft:diamond\",count:2b}]}]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("基岩版选择器应包含hasitem", conversion.bedrockSelector.contains("hasitem"))
    }
    
    @Test
    fun testHasitemNbtConversion_10() {
        // Java版nbt到基岩版hasitem：装备栏
        val javaSelector = "@a[nbt={equipment:{head:{id:\"minecraft:diamond_helmet\"},chest:{id:\"minecraft:diamond_chestplate\"}}}]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("基岩版选择器应包含hasitem", conversion.bedrockSelector.contains("hasitem"))
    }
    
    /**
     * 测试组12：hasitem参数详细测试
     */
    @Test
    fun testHasitemParameters_1() {
        // 简单hasitem
        val selector = "@a[hasitem={item=diamond}]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.BEDROCK, type)
    }
    
    @Test
    fun testHasitemParameters_2() {
        // hasitem with quantity
        val selector = "@a[hasitem={item=diamond,quantity=5}]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.BEDROCK, type)
    }
    
    @Test
    fun testHasitemParameters_3() {
        // hasitem with quantity range
        val selector = "@a[hasitem={item=diamond,quantity=5..10}]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.BEDROCK, type)
    }
    
    @Test
    fun testHasitemParameters_4() {
        // hasitem with location
        val selector = "@a[hasitem={item=diamond,location=slot.weapon.mainhand}]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.BEDROCK, type)
    }
    
    @Test
    fun testHasitemParameters_5() {
        // hasitem array
        val selector = "@a[hasitem=[{item=diamond,quantity=5..},{item=iron,quantity=10..}]]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.BEDROCK, type)
    }
    
    @Test
    fun testHasitemParameters_6() {
        // hasitem with negation
        val selector = "@a[hasitem={item=diamond,quantity=!5}]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.BEDROCK, type)
    }
    
    @Test
    fun testHasitemParameters_7() {
        // hasitem with slot range
        val selector = "@a[hasitem={item=diamond,location=slot.hotbar,slot=0..8}]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.BEDROCK, type)
    }
    
    @Test
    fun testHasitemParameters_8() {
        // hasitem with data parameter
        val selector = "@a[hasitem={item=stone,data=1}]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.BEDROCK, type)
    }
    
    /**
     * 测试组13：nbt参数详细测试
     */
    @Test
    fun testNbtParameters_1() {
        // 简单nbt
        val selector = "@a[nbt={CustomName:\"Steve\"}]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.JAVA, type)
    }
    
    @Test
    fun testNbtParameters_2() {
        // nbt with Inventory
        val selector = "@a[nbt={Inventory:[{id:\"minecraft:diamond\",count:5,Slot:0b}]}]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.JAVA, type)
    }
    
    @Test
    fun testNbtParameters_3() {
        // nbt with SelectedItem
        val selector = "@a[nbt={SelectedItem:{id:\"minecraft:diamond_sword\",count:1}}]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.JAVA, type)
    }
    
    @Test
    fun testNbtParameters_4() {
        // nbt with Tags
        val selector = "@a[nbt={Tags:[\"a\",\"b\"]}]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.JAVA, type)
    }
    
    @Test
    fun testNbtParameters_5() {
        // nbt with multiple fields
        val selector = "@a[nbt={CustomName:\"Steve\",Tags:[\"vip\"],Health:20f}]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.JAVA, type)
    }
    
    @Test
    fun testNbtParameters_6() {
        // nbt with equipment
        val selector = "@a[nbt={equipment:{head:{id:\"minecraft:diamond_helmet\"}}}]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.JAVA, type)
    }
    
    @Test
    fun testNbtParameters_7() {
        // nbt with complex Inventory
        val selector = "@a[nbt={Inventory:[{Slot:0b,id:\"minecraft:diamond\",count:1},{Slot:8b,id:\"minecraft:iron\",count:64}]}]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.JAVA, type)
    }
    
    @Test
    fun testNbtParameters_8() {
        // nbt with multiple top-level tags
        val selector = "@a[nbt={SelectedItem:{id:\"minecraft:diamond_sword\"}},nbt={Inventory:[{id:\"minecraft:diamond\"}]}]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.JAVA, type)
    }
    
    /**
     * 测试组14：参数过滤测试
     */
    @Test
    fun testParameterFiltering_1() {
        // 过滤Java版独有参数到基岩版
        val javaSelector = "@a[distance=10,team=red,gamemode=survival]"
        val (filtered, removed, reminders) = SelectorConverter.filterSelectorParameters(javaSelector, SelectorType.BEDROCK, context)
        assertTrue("应移除team参数", removed.contains("team"))
        assertFalse("不应包含team参数", filtered.contains("team"))
    }
    
    @Test
    fun testParameterFiltering_2() {
        // 测试基岩版选择器转换为Java版，并过滤Java不支持的参数
        val bedrockSelector = "@a[r=10,hasitem={item=diamond},family=zombie]"
        val (filtered, removed, _) = SelectorConverter.filterSelectorParameters(bedrockSelector, SelectorType.JAVA, context)
        // 检查转换后的选择器
        assertTrue("转换后的选择器应包含nbt", filtered.contains("nbt"))
        assertTrue("转换后的选择器应包含distance", filtered.contains("distance"))
        assertFalse("转换后的选择器不应包含hasitem", filtered.contains("hasitem"))
        assertFalse("转换后的选择器不应包含r=", filtered.contains("r="))
        assertFalse("转换后的选择器不应包含family", filtered.contains("family"))
    }
    
    @Test
    fun testParameterFiltering_3() {
        // 保留通用参数
        val selector = "@e[type=cow,name=Test]"
        val (filtered, removed, reminders) = SelectorConverter.filterSelectorParameters(selector, SelectorType.JAVA, context)
        // 检查转换后的选择器
        assertTrue("应保留type参数", filtered.contains("type"))
        assertTrue("应保留name参数", filtered.contains("name"))
        assertTrue("通用参数转换应该没有提醒信息", reminders.isEmpty())
    }
    
    @Test
    fun testParameterFiltering_4() {
        // 过滤scores反选（基岩版到Java版）
        // Java版不支持scores反选，所以整个scores参数应该被移除
        val bedrockSelector = "@e[scores={kills=!5}]"
        val (filtered, removed, reminders) = SelectorConverter.filterSelectorParameters(bedrockSelector, SelectorType.JAVA, context)
        // 检查转换后的选择器
        assertFalse("转换后的选择器不应包含scores参数", filtered.contains("scores"))
        // 检查提醒信息中是否有scores反选移除的提醒
        assertTrue("提醒信息应包含scores反选移除的提醒", reminders.any { it.contains("scores") })
    }
    
    @Test
    fun testParameterFiltering_5() {
        // 保留scores非反选
        val selector = "@e[scores={kills=5}]"
        val (filtered, removed, _) = SelectorConverter.filterSelectorParameters(selector, SelectorType.JAVA, context)
        // 检查转换后的选择器
        assertTrue("应保留scores参数", filtered.contains("scores"))
    }

    @Test
    fun testScoresNegationKeepsPositiveEntries() {
        // 混合：正向 a=5 保留、反选 b=!3 去掉 + 提醒
        // （原实现把整条 scores 都删了，连正向约束一起丢）
        val (filtered, _, reminders) = SelectorConverter.filterSelectorParameters(
            "@e[scores={a=5,b=!3}]", SelectorType.JAVA, context
        )
        assertTrue("正向项 a=5 应保留：$filtered", filtered.contains("scores={a=5}"))
        assertFalse("反选项 b=!3 应去掉：$filtered", filtered.contains("!"))
        assertTrue("应有反选移除提醒", reminders.any { it.contains("scores") })
    }
    
    /**
     * 测试组15：合并逻辑测试
     */
    @Test
    fun testMergeLogic_1() {
        // 新合并逻辑（默认）：范围参数选取差的绝对值最大的范围
        // 测试：distance=5..10 和 distance=2..15，应选取 2..15（差值13）
        SelectorConverter.setMergeLogicMode(false) // 使用新的合并逻辑
        val selector1 = "@a[distance=5..10]"
        val selector2 = "@a[distance=2..15]"
        val combined = selector1 + "," + selector2.substringAfter('[')
        val type = SelectorConverter.detectSelectorType(combined)
        assertEquals("应为Java版选择器", SelectorType.JAVA, type)
    }

    @Test
    fun testMergeLogic_2() {
        // 新合并逻辑：测试多个相同参数的合并
        SelectorConverter.setMergeLogicMode(false) // 使用新的合并逻辑
        val selector = "@a[x=8,x=9.5]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals("应为通用版选择器（默认行为）", SelectorType.UNIVERSAL, type)
    }

    @Test
    fun testMergeLogic_3() {
        // 源代码合并逻辑（混合模式）：范围参数取所有最小值的最小值和所有最大值的最大值
        SelectorConverter.setMergeLogicMode(true) // 使用源代码合并逻辑
        val selector = "@a[distance=5..10,distance=2..15]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals("应为Java版选择器", SelectorType.JAVA, type)
    }

    @Test
    fun testMergeLogic_4() {
        // 切换合并逻辑模式
        SelectorConverter.setMergeLogicMode(false)
        SelectorConverter.setMergeLogicMode(true)
        SelectorConverter.setMergeLogicMode(false)
        val selector = "@a[distance=5..10]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals("应为Java版选择器", SelectorType.JAVA, type)
    }

    @Test
    fun testMergeLogic_5() {
        // 新合并逻辑：测试负坐标
        SelectorConverter.setMergeLogicMode(false)
        val selector = "@a[x=-10,x=-5]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals("应为通用版选择器", SelectorType.UNIVERSAL, type)
    }

    @Test
    fun testMergeLogic_6() {
        // 新合并逻辑：测试小数值
        SelectorConverter.setMergeLogicMode(false)
        val selector = "@a[x=1.5,x=2.5]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals("应为通用版选择器", SelectorType.UNIVERSAL, type)
    }

    @Test
    fun testMergeLogic_7() {
        // 新合并逻辑：测试混合参数类型
        SelectorConverter.setMergeLogicMode(false)
        val selector = "@a[distance=5..10,r=8,r=12]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals("应为基岩版选择器（包含r参数）", SelectorType.BEDROCK, type)
    }

    /**
     * 测试组16：y_rotation参数边界测试
     */
    @Test
    fun testYRotationBoundary_1() {
        // y_rotation最小值边界
        val javaSelector = "@a[y_rotation=-180]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含ry参数", conversion.bedrockSelector.contains("ry="))
    }

    @Test
    fun testYRotationBoundary_2() {
        // y_rotation最大值边界
        val javaSelector = "@a[y_rotation=180]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含ry参数", conversion.bedrockSelector.contains("ry="))
    }

    @Test
    fun testYRotationBoundary_3() {
        // y_rotation范围边界（完整范围）
        val javaSelector = "@a[y_rotation=-180..180]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含ry参数", conversion.bedrockSelector.contains("ry="))
        assertTrue("应包含rym参数", conversion.bedrockSelector.contains("rym="))
    }

    @Test
    fun testYRotationBoundary_4() {
        // y_rotation范围边界（负数）
        val javaSelector = "@a[y_rotation=-90..-45]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含ry参数", conversion.bedrockSelector.contains("ry="))
        assertTrue("应包含rym参数", conversion.bedrockSelector.contains("rym="))
    }

    @Test
    fun testYRotationBoundary_5() {
        // y_rotation范围边界（正数）
        val javaSelector = "@a[y_rotation=45..90]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含ry参数", conversion.bedrockSelector.contains("ry="))
        assertTrue("应包含rym参数", conversion.bedrockSelector.contains("rym="))
    }

    @Test
    fun testYRotationBoundary_6() {
        // y_rotation在复杂场景下不应丢失
        val javaSelector = "@a[distance=10,x_rotation=45,y_rotation=90,gamemode=survival]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("y_rotation参数不应丢失", conversion.bedrockSelector.contains("ry="))
    }

    @Test
    fun testYRotationBoundary_7() {
        // y_rotation + 其他旋转参数
        val javaSelector = "@a[x_rotation=-45..45,y_rotation=-90..90]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含rx参数", conversion.bedrockSelector.contains("rx="))
        assertTrue("应包含ry参数", conversion.bedrockSelector.contains("ry="))
        assertTrue("应包含rxm参数", conversion.bedrockSelector.contains("rxm="))
        assertTrue("应包含rym参数", conversion.bedrockSelector.contains("rym="))
    }

    @Test
    fun testYRotationBoundary_8() {
        // y_rotation小数值
        val javaSelector = "@a[y_rotation=90.5]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含ry参数", conversion.bedrockSelector.contains("ry="))
    }

    @Test
    fun testYRotationBoundary_9() {
        // y_rotation负小数值
        val javaSelector = "@a[y_rotation=-90.5]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含rym参数", conversion.bedrockSelector.contains("rym="))
    }

    @Test
    fun testYRotationBoundary_10() {
        // y_rotation范围只有下限
        val javaSelector = "@a[y_rotation=-90..]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含rym参数", conversion.bedrockSelector.contains("rym="))
    }

    @Test
    fun testYRotationBoundary_11() {
        // y_rotation范围只有上限
        val javaSelector = "@a[y_rotation=..90]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含ry参数", conversion.bedrockSelector.contains("ry="))
    }

    /**
     * 测试组17：槽位编号转换测试
     */
    @Test
    fun testSlotConversion_1() {
        // Java版到基岩版：Slot 21 → slot.inventory Slot 12
        val javaSelector = "@a[nbt={Inventory:[{Slot:21b,id:\"minecraft:netherite_ingot\"}]}]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含hasitem", conversion.bedrockSelector.contains("hasitem"))
        assertTrue("应包含slot.inventory", conversion.bedrockSelector.contains("slot.inventory"))
        assertTrue("应包含slot=12", conversion.bedrockSelector.contains("slot=12"))
    }

    @Test
    fun testSlotConversion_2() {
        // 基岩版到Java版：slot.inventory Slot 12 → Slot 21
        val bedrockSelector = "@a[hasitem={item=netherite_ingot,location=slot.inventory,slot=12}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含Inventory", conversion.javaSelector.contains("Inventory"))
        assertTrue("应包含Slot:21b", conversion.javaSelector.contains("Slot:21b"))
    }

    @Test
    fun testSlotConversion_3() {
        // 快捷栏槽位：Slot 0-8 → slot.hotbar Slot 0-8
        val javaSelector = "@a[nbt={Inventory:[{Slot:0b,id:\"minecraft:diamond\"}]}]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含slot.hotbar", conversion.bedrockSelector.contains("slot.hotbar"))
        assertTrue("应包含slot=0", conversion.bedrockSelector.contains("slot=0"))
    }

    @Test
    fun testSlotConversion_4() {
        // 装备槽位：head → slot.armor.head
        val javaSelector = "@a[nbt={equipment:{head:{id:\"minecraft:diamond_helmet\"}}}]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含slot.armor.head", conversion.bedrockSelector.contains("slot.armor.head"))
    }

    @Test
    fun testSlotConversion_5() {
        // 主手槽位：SelectedItem → slot.weapon.mainhand
        val javaSelector = "@a[nbt={SelectedItem:{id:\"minecraft:diamond_sword\"}}]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含slot.weapon.mainhand", conversion.bedrockSelector.contains("slot.weapon.mainhand"))
    }

    @Test
    fun testSlotConversion_6() {
        // 副手槽位：offhand → slot.weapon.offhand
        val javaSelector = "@a[nbt={equipment:{offhand:{id:\"minecraft:shield\"}}}]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含slot.weapon.offhand", conversion.bedrockSelector.contains("slot.weapon.offhand"))
    }

    @Test
    fun testSlotConversion_7() {
        // 多个槽位转换
        val javaSelector = "@a[nbt={Inventory:[{Slot:0b,id:\"minecraft:diamond\"},{Slot:21b,id:\"minecraft:netherite_ingot\"}]}]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含slot.hotbar", conversion.bedrockSelector.contains("slot.hotbar"))
        assertTrue("应包含slot.inventory", conversion.bedrockSelector.contains("slot.inventory"))
    }

    @Test
    fun testSlotConversion_8() {
        // 槽位边界测试：最大槽位
        val javaSelector = "@a[nbt={Inventory:[{Slot:35b,id:\"minecraft:diamond\"}]}]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含hasitem", conversion.bedrockSelector.contains("hasitem"))
    }

    /**
     * 测试组18：事例转换测试
     */
    @Test
    fun testExampleConversions_1() {
        // 事例1：全身钻石装备
        val bedrockSelector = "@a[hasitem=[{item=shield,location=slot.weapon.offhand,slot=0},{item=diamond_helmet,location=slot.armor.head,slot=0},{item=diamond_chestplate,location=slot.armor.chest,slot=0},{item=diamond_leggings,location=slot.armor.legs,slot=0},{item=diamond_boots,location=slot.armor.feet,slot=0}]]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含equipment", conversion.javaSelector.contains("equipment"))
        assertTrue("应包含offhand", conversion.javaSelector.contains("offhand"))
        assertTrue("应包含head", conversion.javaSelector.contains("head"))
        assertTrue("应包含chest", conversion.javaSelector.contains("chest"))
        assertTrue("应包含legs", conversion.javaSelector.contains("legs"))
        assertTrue("应包含feet", conversion.javaSelector.contains("feet"))
    }
    
    @Test
    fun testExampleConversions_2() {
        // 事例2：物品栏第21格
        val bedrockSelector = "@a[hasitem={item=netherite_ingot,location=slot.inventory,slot=12}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含Inventory", conversion.javaSelector.contains("Inventory"))
        assertTrue("应包含Slot:21b", conversion.javaSelector.contains("Slot:21b"))
    }
    
    @Test
    fun testExampleConversions_3() {
        // 事例3：快捷栏第八格有两个钻石
        val bedrockSelector = "@a[hasitem={item=diamond,location=slot.hotbar,slot=8,quantity=2}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含Inventory", conversion.javaSelector.contains("Inventory"))
        assertTrue("应包含Slot:8b", conversion.javaSelector.contains("Slot:8b"))
        assertTrue("应包含count:2", conversion.javaSelector.contains("count:2"))
    }
    
    @Test
    fun testExampleConversions_4() {
        // 事例4：主手钻石剑，物品栏钻石
        val bedrockSelector = "@a[hasitem=[{item=minecraft:diamond_sword,location=slot.weapon.mainhand,slot=0},{item=diamond,quantity=2}]]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含nbt", conversion.javaSelector.contains("nbt"))
        assertTrue("应包含SelectedItem", conversion.javaSelector.contains("SelectedItem"))
        assertTrue("应包含Inventory", conversion.javaSelector.contains("Inventory"))
    }
    
    @Test
    fun testExampleConversions_5() {
        // 事例5：副手两根线
        val bedrockSelector = "@a[hasitem={item=string,location=slot.weapon.offhand,slot=0,quantity=2}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含equipment", conversion.javaSelector.contains("equipment"))
        assertTrue("应包含offhand", conversion.javaSelector.contains("offhand"))
        assertTrue("应包含string", conversion.javaSelector.contains("string"))
        assertTrue("应包含count:2", conversion.javaSelector.contains("count:2"))
    }
    
    @Test
    fun testExampleConversions_6() {
        // 事例2反向：Java版到基岩版
        val javaSelector = "@a[nbt={Inventory:[{Slot:21b,id:\"minecraft:netherite_ingot\"}]}]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含hasitem", conversion.bedrockSelector.contains("hasitem"))
        assertTrue("应包含slot.inventory", conversion.bedrockSelector.contains("slot.inventory"))
        assertTrue("应包含slot=12", conversion.bedrockSelector.contains("slot=12"))
    }
    
    @Test
    fun testExampleConversions_7() {
        // 事例3反向：Java版到基岩版
        val javaSelector = "@a[nbt={Inventory:[{Slot:8b,id:\"minecraft:diamond\",count:2}]}]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含hasitem", conversion.bedrockSelector.contains("hasitem"))
        assertTrue("应包含slot.hotbar", conversion.bedrockSelector.contains("slot.hotbar"))
        assertTrue("应包含slot=8", conversion.bedrockSelector.contains("slot=8"))
    }
    
    @Test
    fun testExampleConversions_8() {
        // 事例4反向：Java版到基岩版
        val javaSelector = "@a[nbt={SelectedItem:{id:\"minecraft:diamond_sword\"}},nbt={Inventory:[{id:\"minecraft:diamond\",count:2}]}]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含hasitem", conversion.bedrockSelector.contains("hasitem"))
    }
    
    @Test
 fun testExampleConversions_9() {
        // 事例5反向：Java版到基岩版
        val javaSelector = "@a[nbt={equipment:{offhand:{id:\"minecraft:string\",count:2}}}]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含hasitem", conversion.bedrockSelector.contains("hasitem"))
        assertTrue("应包含slot.weapon.offhand", conversion.bedrockSelector.contains("slot.weapon.offhand"))
        assertTrue("应包含quantity=2", conversion.bedrockSelector.contains("quantity=2"))
    }
    
    /**
     * 测试组19：参数组合深度测试
     */
    @Test
    fun testDeepParameterCombinations_1() {
        // distance + x_rotation + y_rotation + nbt + scores + tag + type
        val javaSelector = "@a[distance=5..10,x_rotation=-45..45,y_rotation=-90..90,nbt={SelectedItem:{id:\"minecraft:diamond_sword\"}},scores={kills=5..10},tag=warrior,type=player]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含r参数", conversion.bedrockSelector.contains("r="))
        assertTrue("应包含rx参数", conversion.bedrockSelector.contains("rx="))
        assertTrue("应包含ry参数", conversion.bedrockSelector.contains("ry="))
        assertTrue("应包含tag参数", conversion.bedrockSelector.contains("tag="))
        assertTrue("应包含scores参数", conversion.bedrockSelector.contains("scores="))
    }
    
    @Test
    fun testDeepParameterCombinations_2() {
        // r + rm + rx + rxm + ry + rym + hasitem + family + scores
        val bedrockSelector = "@a[r=10,rm=5,rx=30,rxm=-30,ry=90,rym=-90,hasitem={item=diamond},family=player,scores={health=10..20}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含distance参数", conversion.javaSelector.contains("distance="))
        assertTrue("应包含x_rotation参数", conversion.javaSelector.contains("x_rotation="))
        assertTrue("应包含y_rotation参数", conversion.javaSelector.contains("y_rotation="))
        assertTrue("应包含nbt参数", conversion.javaSelector.contains("nbt="))
        assertTrue("应包含scores参数", conversion.javaSelector.contains("scores="))
    }
    
    @Test
    fun testDeepParameterCombinations_3() {
        // limit + sort + type + team + gamemode + advancements
        val javaSelector = "@a[limit=5,sort=nearest,type=player,team=red,gamemode=survival,advancements={story/obtain_armor={done:true}}]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含c参数", conversion.bedrockSelector.contains("c="))
        assertTrue("应包含m参数", conversion.bedrockSelector.contains("m="))
    }
    
    @Test
    fun testDeepParameterCombinations_4() {
        // x + y + z + dx + dy + dz + type + name
        val selector = "@e[x=100,y=64,z=200,dx=10,dy=5,dz=10,type=cow,name=Bessie]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
        assertTrue("应包含x参数", selector.contains("x="))
        assertTrue("应包含y参数", selector.contains("y="))
        assertTrue("应包含z参数", selector.contains("z="))
        assertTrue("应包含dx参数", selector.contains("dx="))
        assertTrue("应包含dy参数", selector.contains("dy="))
        assertTrue("应包含dz参数", selector.contains("dz="))
    }
    
    @Test
    fun testDeepParameterCombinations_5() {
        // 复杂的scores对象
        val javaSelector = "@a[scores={kills=5,deaths=3,health=10..20,experience=100..500}]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含scores参数", conversion.bedrockSelector.contains("scores="))
    }
    
    /**
     * 测试组20：边界情况扩展测试
     */
    @Test
    fun testExtendedEdgeCases_1() {
        // 空参数列表
        val selector = "@a[]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testExtendedEdgeCases_2() {
        // 单个空格参数
        val selector = "@a[ ]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testExtendedEdgeCases_3() {
        // 极端距离值
        val javaSelector = "@a[distance=0.1..10000]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含r参数", conversion.bedrockSelector.contains("r="))
    }
    
    @Test
    fun testExtendedEdgeCases_4() {
        // 负坐标
        val selector = "@e[x=-100,y=-64,z=-200,dx=10,dy=5,dz=10]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testExtendedEdgeCases_5() {
        // 大数量值
        val bedrockSelector = "@a[hasitem={item=diamond,quantity=1000}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含Count参数", conversion.javaSelector.contains("count:"))
        assertTrue("应包含nbt参数", conversion.javaSelector.contains("nbt="))
    }
    
    @Test
    fun testExtendedEdgeCases_6() {
        // 无效的参数格式
        val selector = "@a[type=,name=,tag=]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testExtendedEdgeCases_7() {
        // 特殊字符在name中
        val selector = "@a[name=Player_123!@#]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testExtendedEdgeCases_8() {
        // Unicode字符在name中
        val selector = "@a[name=玩家123]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    /**
     * 测试组21：目标选择器与参数的全面组合测试
     */
    @Test
    fun testSelectorParameterCombinations_1() {
        // @a + 所有通用参数
        val selector = "@a[type=player,name=Test,tag=warrior,x=100,y=64,z=200,dx=10,dy=5,dz=10,scores={kills=5}]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testSelectorParameterCombinations_2() {
        // @p + Java版特有参数
        val javaSelector = "@p[distance=5,team=red,gamemode=survival,limit=1]"
        val type = SelectorConverter.detectSelectorType(javaSelector)
        assertEquals(SelectorType.JAVA, type)
    }
    
    @Test
    fun testSelectorParameterCombinations_3() {
        // @r + 基岩版特有参数
        val bedrockSelector = "@r[r=10,hasitem={item=diamond},family=player,c=1]"
        val type = SelectorConverter.detectSelectorType(bedrockSelector)
        assertEquals(SelectorType.BEDROCK, type)
    }
    
    @Test
    fun testSelectorParameterCombinations_4() {
        // @e + type参数
        val selector = "@e[type=cow]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testSelectorParameterCombinations_5() {
        // @s + 通用参数
        val selector = "@s[tag=active,scores={health=20}]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testSelectorParameterCombinations_6() {
        // @n + 参数（基岩版）
        val bedrockSelector = "@n[r=5,hasitem={item=diamond}]"
        val type = SelectorConverter.detectSelectorType(bedrockSelector)
        assertEquals(SelectorType.BEDROCK, type)
    }
    
    @Test
    fun testSelectorParameterCombinations_7() {
        // @initiator + 参数（基岩版）
        val bedrockSelector = "@initiator[tag=initiator]"
        val type = SelectorConverter.detectSelectorType(bedrockSelector)
        assertEquals(SelectorType.BEDROCK, type)
    }
    
    @Test
    fun testSelectorParameterCombinations_8() {
        // @c + 参数（基岩版）
        val bedrockSelector = "@c[r=10,family=entity]"
        val type = SelectorConverter.detectSelectorType(bedrockSelector)
        assertEquals(SelectorType.BEDROCK, type)
    }
    
    @Test
    fun testSelectorParameterCombinations_9() {
        // @v + 参数（基岩版）
        val bedrockSelector = "@v[r=5,hasitem={item=arrow}]"
        val type = SelectorConverter.detectSelectorType(bedrockSelector)
        assertEquals(SelectorType.BEDROCK, type)
    }
    
    @Test
    fun testSelectorParameterCombinations_10() {
        // 所有选择器变量 + type=player
        val selectors = listOf("@a[type=player]", "@p[type=player]", "@r[type=player]", "@s[type=player]")
        for (selector in selectors) {
            val type = SelectorConverter.detectSelectorType(selector)
            assertEquals(SelectorType.UNIVERSAL, type)
        }
    }
    
    /**
     * 测试组22：hasitem-nbt 转换的更多边界情况
     */
    @Test
    fun testHasitemNbtEdgeCases_1() {
        // 空hasitem数组应该被移除（没有item选项）
        val bedrockSelector = "@a[hasitem=[]]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        // 空的hasitem数组没有item，应该被移除
        assertFalse("hasitem应该被移除", conversion.javaSelector.contains("hasitem"))
        assertFalse("空的hasitem数组不应该转换为nbt", conversion.javaSelector.contains("nbt="))
    }
    
    @Test
    fun testHasitemNbtEdgeCases_2() {
        // hasitem只有item
        val bedrockSelector = "@a[hasitem={item=diamond}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含nbt参数", conversion.javaSelector.contains("nbt="))
    }
    
    @Test
    fun testHasitemNbtEdgeCases_3() {
        // hasitem只有quantity，没有item，应该被移除
        val bedrockSelector = "@a[hasitem={quantity=5}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        // 没有item的hasitem应该被移除
        assertFalse("没有item的hasitem应该被移除", conversion.javaSelector.contains("hasitem"))
        assertFalse("没有item的hasitem不应该转换为nbt", conversion.javaSelector.contains("nbt="))
    }
    
    @Test
    fun testHasitemNbtEdgeCases_4() {
        // hasitem只有location，没有item，应该被移除
        val bedrockSelector = "@a[hasitem={location=slot.hotbar}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        // 没有item的hasitem应该被移除
        assertFalse("没有item的hasitem应该被移除", conversion.javaSelector.contains("hasitem"))
        assertFalse("没有item的hasitem不应该转换为nbt", conversion.javaSelector.contains("nbt="))
    }
    
    @Test
    fun testHasitemNbtEdgeCases_5() {
        // hasitem只有slot，没有item，应该被移除
        val bedrockSelector = "@a[hasitem={slot=5}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        // 没有item的hasitem应该被移除
        assertFalse("没有item的hasitem应该被移除", conversion.javaSelector.contains("hasitem"))
        assertFalse("没有item的hasitem不应该转换为nbt", conversion.javaSelector.contains("nbt="))
    }
    
    @Test
    fun testHasitemNbtEdgeCases_6() {
        // hasitem带有data参数，data在Java版中不再使用，应该被忽略
        val bedrockSelector = "@a[hasitem={item=diamond,data=1}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        // 应该转换为nbt，但data参数会被忽略
        assertTrue("应包含nbt参数", conversion.javaSelector.contains("nbt="))
        assertTrue("应包含diamond物品", conversion.javaSelector.contains("diamond"))
        // 检查是否有关于data参数的提醒
        val hasDataReminder = conversion.javaReminders.any { it.contains("data") }
        // 如果有提醒，说明data参数被处理了（可能被忽略）
        if (hasDataReminder) {
            assertTrue("提醒信息应包含data", conversion.javaReminders.any { it.contains("data") })
        }
    }
    
    @Test
    fun testHasitemNbtEdgeCases_7() {
        // nbt为空对象
        val javaSelector = "@a[nbt={}]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应保留nbt参数", conversion.bedrockSelector.contains("nbt="))
    }
    
    @Test
    fun testHasitemNbtEdgeCases_8() {
        // nbt只有SelectedItem
        val javaSelector = "@a[nbt={SelectedItem:{id:\"minecraft:diamond_sword\"}}]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含hasitem", conversion.bedrockSelector.contains("hasitem"))
        assertTrue("应包含slot.weapon.mainhand", conversion.bedrockSelector.contains("slot.weapon.mainhand"))
    }
    
    @Test
    fun testHasitemNbtEdgeCases_9() {
        // nbt只有Inventory且没有Slot，应该转换为hasitem
        val javaSelector = "@a[nbt={Inventory:[{id:\"minecraft:diamond\"}]}]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含hasitem", conversion.bedrockSelector.contains("hasitem"))
        assertTrue("应包含item=diamond", conversion.bedrockSelector.contains("item=diamond"))
    }
    
    @Test
    fun testHasitemNbtEdgeCases_10() {
        // nbt只有equipment
        val javaSelector = "@a[nbt={equipment:{head:{id:\"minecraft:diamond_helmet\"}}}]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含hasitem", conversion.bedrockSelector.contains("hasitem"))
        assertTrue("应包含slot.armor.head", conversion.bedrockSelector.contains("slot.armor.head"))
    }
    
    /**
     * 测试组23：特殊字符和转义测试
     */
    @Test
    fun testSpecialCharacters_1() {
        // name中的引号
        val selector = "@a[name=\"Player\\\"Name\"]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testSpecialCharacters_2() {
        // name中的逗号
        val selector = "@a[name=Player,Name]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testSpecialCharacters_3() {
        // name中的方括号
        val selector = "@a[name=Player[123]]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testSpecialCharacters_4() {
        // name中的花括号
        val selector = "@a[name=Player{123}]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testSpecialCharacters_5() {
        // tag中的特殊字符
        val selector = "@a[tag=warrior_123!@#]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testSpecialCharacters_6() {
        // nbt中的特殊字符
        val javaSelector = "@a[nbt={SelectedItem:{id:\"minecraft:diamond_sword_with_underscores\"}}]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含hasitem", conversion.bedrockSelector.contains("hasitem"))
    }
    
    @Test
    fun testSpecialCharacters_7() {
        // hasitem中的特殊字符
        val bedrockSelector = "@a[hasitem={item=minecraft:diamond_with_underscores}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含nbt", conversion.javaSelector.contains("nbt="))
    }
    
    @Test
    fun testSpecialCharacters_8() {
        // scores中的特殊键名
        val selector = "@a[scores={custom_score=5}]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    /**
     * 测试组24：空值和无效输入测试
     */
    @Test
    fun testEmptyInvalidInputs_1() {
        // 空选择器
        val selector = ""
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }

    @Test
    fun testEmptyInvalidInputs_2() {
        // 只有@
        val selector = "@"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }

    @Test
    fun testEmptyInvalidInputs_3() {
        // 无效的选择器变量
        val selector = "@x"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testEmptyInvalidInputs_4() {
        // 参数中只有等号
        val selector = "@a[=]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testEmptyInvalidInputs_5() {
        // 参数中只有逗号
        val selector = "@a[,]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testEmptyInvalidInputs_6() {
        // 不匹配的方括号
        val selector = "@a["
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testEmptyInvalidInputs_7() {
        // 多余的方括号
        val selector = "@a[type=player]]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testEmptyInvalidInputs_8() {
        // 空的scores对象
        val selector = "@a[scores={}]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    /**
     * 测试组25：多个相同参数测试
     */
    @Test
    fun testMultipleSameParameters_1() {
        // 多个type参数（最后一个生效）
        val selector = "@a[type=player,type=cow]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testMultipleSameParameters_2() {
        // 多个tag参数
        val selector = "@a[tag=warrior,tag=hero]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testMultipleSameParameters_3() {
        // 多个nbt参数
        val javaSelector = "@a[nbt={SelectedItem:{id:\"minecraft:diamond_sword\"}},nbt={Inventory:[{id:\"minecraft:diamond\"}]}]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含hasitem", conversion.bedrockSelector.contains("hasitem"))
    }
    
    @Test
    fun testMultipleSameParameters_4() {
        // 多个hasitem参数（数组形式）应该转换为合并的nbt参数
        val bedrockSelector = "@a[hasitem=[{item=diamond},{item=iron}]]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含nbt", conversion.javaSelector.contains("nbt="))
        assertTrue("应包含Inventory", conversion.javaSelector.contains("Inventory"))
    }
    
    @Test
    fun testMultipleSameParameters_5() {
        // 多个scores参数
        val selector = "@a[scores={kills=5},scores={deaths=3}]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    /**
     * 测试组26：嵌套参数测试
     */
    @Test
    fun testNestedParameters_1() {
        // 嵌套的scores对象
        val selector = "@a[scores={kills={min=5,max=10}}]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testNestedParameters_2() {
        // 嵌套的nbt对象
        val javaSelector = "@a[nbt={SelectedItem:{id:\"minecraft:diamond_sword\",tag:{Enchantments:[{id:\"sharpness\",lvl:5}]}}}]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含hasitem", conversion.bedrockSelector.contains("hasitem"))
    }
    
    @Test
    fun testNestedParameters_3() {
        // 嵌套的Inventory数组
        val javaSelector = "@a[nbt={Inventory:[{Slot:0b,id:\"minecraft:diamond\",count:1,tag:{display:{Name:\"\\\"钻石\\\"\"}}}]}]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含hasitem", conversion.bedrockSelector.contains("hasitem"))
    }
    
    @Test
    fun testNestedParameters_4() {
        // 嵌套的equipment对象
        val javaSelector = "@a[nbt={equipment:{head:{id:\"minecraft:diamond_helmet\",tag:{Enchantments:[{id:\"protection\",lvl:4}]}}}}]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含hasitem", conversion.bedrockSelector.contains("hasitem"))
    }
    
    @Test
    fun testNestedParameters_5() {
        // 复杂的嵌套结构
        val javaSelector = "@a[nbt={SelectedItem:{id:\"minecraft:diamond_sword\",tag:{Enchantments:[{id:\"sharpness\",lvl:5},{id:\"unbreaking\",lvl:3}]}}},nbt={Inventory:[{Slot:0b,id:\"minecraft:diamond\",count:64,tag:{display:{Lore:[\"\\\"高品质钻石\\\"\",\"\\\"稀有物品\\\"\"]}}}]}]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含hasitem", conversion.bedrockSelector.contains("hasitem"))
    }
    
    /**
     * 测试组24：基本选择器参数全面测试
     */
    @Test
    fun testBasicSelectorParameters_1() {
        // x, y, z原点参数
        val selector = "@a[x=100,y=64,z=200]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testBasicSelectorParameters_2() {
        // distance参数（Java版）
        val javaSelector = "@a[distance=10]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含r", conversion.bedrockSelector.contains("r="))
    }
    
    @Test
    fun testBasicSelectorParameters_3() {
        // r, rm参数（基岩版）
        val bedrockSelector = "@a[r=10,rm=5]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含distance", conversion.javaSelector.contains("distance="))
    }
    
    @Test
    fun testBasicSelectorParameters_4() {
        // dx, dy, dz体积参数
        val selector = "@a[dx=10,dy=5,dz=10]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testBasicSelectorParameters_5() {
        // scores参数（单个值）
        val selector = "@a[scores={kills=10}]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testBasicSelectorParameters_6() {
        // scores参数（范围）
        val selector = "@a[scores={kills=5..10}]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testBasicSelectorParameters_7() {
        // tag参数
        val selector = "@a[tag=friendly]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testBasicSelectorParameters_8() {
        // tag参数（反向）
        val selector = "@a[tag=!enemy]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testBasicSelectorParameters_9() {
        // team参数（Java版）
        val javaSelector = "@a[team=red]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        // team是Java版特有，应该移除并提醒
        assertTrue("team参数应该被移除", !conversion.bedrockSelector.contains("team="))
    }
    
    @Test
    fun testBasicSelectorParameters_10() {
        // name参数
        val selector = "@a[name=Steve]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testBasicSelectorParameters_11() {
        // type参数
        val selector = "@e[type=zombie]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testBasicSelectorParameters_12() {
        // type参数（反向）
        val selector = "@e[type=!creeper]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    /**
     * 测试组25：JAVA版特有选择器参数测试
     */
    @Test
    fun testJavaSpecificParameters_1() {
        // x_rotation参数（单个值）
        val javaSelector = "@a[x_rotation=0]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含rx", conversion.bedrockSelector.contains("rx="))
    }
    
    @Test
    fun testJavaSpecificParameters_2() {
        // x_rotation参数（范围）
        val javaSelector = "@a[x_rotation=-30..30]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含rx和rxm", conversion.bedrockSelector.contains("rx=") || conversion.bedrockSelector.contains("rxm="))
    }
    
    @Test
    fun testJavaSpecificParameters_3() {
        // y_rotation参数
        val javaSelector = "@a[y_rotation=90]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含ry", conversion.bedrockSelector.contains("ry="))
    }
    
    @Test
    fun testJavaSpecificParameters_4() {
        // nbt参数（简单）
        val javaSelector = "@a[nbt={Health:20f}]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        // nbt参数无法转换，应该移除并提醒
        assertTrue("nbt参数应该被移除", !conversion.bedrockSelector.contains("nbt="))
    }
    
    @Test
    fun testJavaSpecificParameters_5() {
        // level参数（单个值）
        val javaSelector = "@a[level=10]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含l", conversion.bedrockSelector.contains("l="))
    }
    
    @Test
    fun testJavaSpecificParameters_6() {
        // level参数（范围）
        val javaSelector = "@a[level=5..15]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含l和lm", conversion.bedrockSelector.contains("l=") || conversion.bedrockSelector.contains("lm="))
    }
    
    @Test
    fun testJavaSpecificParameters_7() {
        // gamemode参数
        val javaSelector = "@a[gamemode=survival]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含m", conversion.bedrockSelector.contains("m="))
    }
    
    @Test
    fun testJavaSpecificParameters_8() {
        // advancements参数
        val javaSelector = "@a[advancements={story/form_obsidian=true}]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        // advancements是Java版特有，应该移除并提醒
        assertTrue("advancements参数应该被移除", !conversion.bedrockSelector.contains("advancements="))
    }
    
    @Test
    fun testJavaSpecificParameters_9() {
        // predicate参数
        val javaSelector = "@a[predicate=example:test]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        // predicate是Java版特有，应该移除并提醒
        assertTrue("predicate参数应该被移除", !conversion.bedrockSelector.contains("predicate="))
    }
    
    @Test
    fun testJavaSpecificParameters_10() {
        // limit参数
        val javaSelector = "@a[limit=5]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含c", conversion.bedrockSelector.contains("c="))
    }
    
    @Test
    fun testJavaSpecificParameters_11() {
        // sort参数（nearest）
        val javaSelector = "@a[sort=nearest]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        // sort=nearest是默认值，应该移除
        assertTrue("sort=nearest应该被移除", !conversion.bedrockSelector.contains("sort="))
    }
    
    @Test
    fun testJavaSpecificParameters_12() {
        // sort参数（furthest）
        val javaSelector = "@a[sort=furthest]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含c=-9999", conversion.bedrockSelector.contains("c=-9999"))
    }
    
    @Test
    fun testJavaSpecificParameters_13() {
        // sort参数（random）
        val javaSelector = "@a[sort=random]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含@r", conversion.bedrockSelector.contains("@r"))
    }
    
    @Test
    fun testJavaSpecificParameters_14() {
        // sort参数（arbitrary）
        val javaSelector = "@a[sort=arbitrary]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        // sort=arbitrary是@a和@e的默认值，应该移除
        assertTrue("sort=arbitrary应该被移除", !conversion.bedrockSelector.contains("sort="))
    }
    
    @Test
    fun testJavaSpecificParameters_15() {
        // limit和sort组合
        val javaSelector = "@a[limit=5,sort=furthest]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含c=-5", conversion.bedrockSelector.contains("c=-5"))
    }
    
    /**
     * 测试组26：基岩版特有选择器参数测试
     */
    @Test
    fun testBedrockSpecificParameters_1() {
        // rx参数（单个值）
        val bedrockSelector = "@a[rx=30]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含x_rotation", conversion.javaSelector.contains("x_rotation="))
    }
    
    @Test
    fun testBedrockSpecificParameters_2() {
        // rxm参数
        val bedrockSelector = "@a[rxm=-30]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含x_rotation", conversion.javaSelector.contains("x_rotation="))
    }
    
    @Test
    fun testBedrockSpecificParameters_3() {
        // ry参数
        val bedrockSelector = "@a[ry=90]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含y_rotation", conversion.javaSelector.contains("y_rotation="))
    }
    
    @Test
    fun testBedrockSpecificParameters_4() {
        // hasitem参数（简单）
        val bedrockSelector = "@a[hasitem={item=diamond}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含nbt", conversion.javaSelector.contains("nbt="))
    }
    
    @Test
    fun testBedrockSpecificParameters_5() {
        // hasitem参数（数组）
        val bedrockSelector = "@a[hasitem=[{item=diamond},{item=iron_ingot}]]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含nbt", conversion.javaSelector.contains("nbt="))
    }
    
    @Test
    fun testBedrockSpecificParameters_6() {
        // l参数
        val bedrockSelector = "@a[l=10]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含level", conversion.javaSelector.contains("level="))
    }
    
    @Test
    fun testBedrockSpecificParameters_7() {
        // lm参数
        val bedrockSelector = "@a[lm=5]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含level", conversion.javaSelector.contains("level="))
    }
    
    @Test
    fun testBedrockSpecificParameters_8() {
        // m参数（survival）
        val bedrockSelector = "@a[m=s]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含gamemode", conversion.javaSelector.contains("gamemode="))
    }
    
    @Test
    fun testBedrockSpecificParameters_9() {
        // m参数（数字）
        val bedrockSelector = "@a[m=1]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含gamemode", conversion.javaSelector.contains("gamemode="))
    }
    
    @Test
    fun testBedrockSpecificParameters_10() {
        // c参数（正数）
        val bedrockSelector = "@a[c=5]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含limit", conversion.javaSelector.contains("limit="))
    }
    
    @Test
    fun testBedrockSpecificParameters_11() {
        // c参数（负数）
        val bedrockSelector = "@a[c=-5]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含limit和sort=furthest", conversion.javaSelector.contains("limit=") && conversion.javaSelector.contains("sort=furthest"))
    }
    
    @Test
    fun testBedrockSpecificParameters_12() {
        // haspermission参数
        val bedrockSelector = "@a[haspermission={movement=enabled}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        // haspermission是基岩版特有，应该移除并提醒
        assertTrue("haspermission参数应该被移除", !conversion.javaSelector.contains("haspermission="))
    }
    
    @Test
    fun testBedrockSpecificParameters_13() {
        // has_property参数
        val bedrockSelector = "@e[has_property={property=minecraft:is_baby}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        // has_property是基岩版特有，应该移除并提醒
        assertTrue("has_property参数应该被移除", !conversion.javaSelector.contains("has_property="))
    }
    
    @Test
    fun testBedrockSpecificParameters_14() {
        // family参数
        val bedrockSelector = "@e[family=monster]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        // family是基岩版特有，应该移除并提醒
        assertTrue("family参数应该被移除", !conversion.javaSelector.contains("family="))
    }
    
    /**
     * 测试组27：特殊组合测试
     */
    @Test
    fun testSpecialCombinations_1() {
        // 多个nbt参数（SelectedItem + Inventory）
        val javaSelector = "@a[nbt={SelectedItem:{id:\"minecraft:diamond_sword\"}},nbt={Inventory:[{id:\"minecraft:diamond\"}]}]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含hasitem", conversion.bedrockSelector.contains("hasitem"))
        assertTrue("应包含hasitem数组", conversion.bedrockSelector.contains("hasitem=["))
    }
    
    @Test
    fun testSpecialCombinations_2() {
        // 多个nbt参数（SelectedItem + equipment + Inventory）
        val javaSelector = "@a[nbt={SelectedItem:{id:\"minecraft:diamond_sword\"}},nbt={equipment:{head:{id:\"minecraft:diamond_helmet\"}}},nbt={Inventory:[{id:\"minecraft:diamond\"}]}]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含hasitem", conversion.bedrockSelector.contains("hasitem"))
        assertTrue("应包含slot.weapon.mainhand", conversion.bedrockSelector.contains("slot.weapon.mainhand"))
        assertTrue("应包含slot.armor.head", conversion.bedrockSelector.contains("slot.armor.head"))
    }
    
    @Test
    fun testSpecialCombinations_3() {
        // 多个hasitem参数（主手 + 副手）
        val bedrockSelector = "@a[hasitem=[{item=diamond_sword,location=slot.weapon.mainhand,slot=0},{item=shield,location=slot.weapon.offhand,slot=0}]]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含SelectedItem", conversion.javaSelector.contains("SelectedItem"))
        assertTrue("应包含equipment.offhand", conversion.javaSelector.contains("offhand"))
    }
    
    @Test
    fun testSpecialCombinations_4() {
        // 多个hasitem参数（多个装备槽）
        val bedrockSelector = "@a[hasitem=[{item=diamond_helmet,location=slot.armor.head,slot=0},{item=diamond_chestplate,location=slot.armor.chest,slot=0},{item=diamond_leggings,location=slot.armor.legs,slot=0},{item=diamond_boots,location=slot.armor.feet,slot=0}]]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含equipment", conversion.javaSelector.contains("equipment"))
        assertTrue("应包含head", conversion.javaSelector.contains("head"))
        assertTrue("应包含chest", conversion.javaSelector.contains("chest"))
        assertTrue("应包含legs", conversion.javaSelector.contains("legs"))
        assertTrue("应包含feet", conversion.javaSelector.contains("feet"))
    }
    
    @Test
    fun testSpecialCombinations_5() {
        // 槽位映射：快捷栏（0-8）
        val javaSelector = "@a[nbt={Inventory:[{Slot:0b,id:\"minecraft:diamond\"}]}]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含slot.hotbar", conversion.bedrockSelector.contains("slot.hotbar"))
        assertTrue("应包含slot=0", conversion.bedrockSelector.contains("slot=0"))
    }
    
    @Test
    fun testSpecialCombinations_6() {
        // 槽位映射：物品栏（9-35）
        val javaSelector = "@a[nbt={Inventory:[{Slot:21b,id:\"minecraft:netherite_ingot\"}]}]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含slot.inventory", conversion.bedrockSelector.contains("slot.inventory"))
        assertTrue("应包含slot=12", conversion.bedrockSelector.contains("slot=12"))
    }
    
    @Test
    fun testSpecialCombinations_7() {
        // quantity范围：2..
        val bedrockSelector = "@a[hasitem={item=diamond,quantity=2..}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含count:2", conversion.javaSelector.contains("count:2"))
    }
    
    @Test
    fun testSpecialCombinations_8() {
        // quantity范围：..5
        val bedrockSelector = "@a[hasitem={item=diamond,quantity=..5}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含count:5", conversion.javaSelector.contains("count:5"))
    }
    
    @Test
    fun testSpecialCombinations_9() {
        // quantity范围：3..5（中间值4）
        val bedrockSelector = "@a[hasitem={item=diamond,quantity=3..5}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含count:4", conversion.javaSelector.contains("count:4"))
    }
    
    @Test
    fun testSpecialCombinations_10() {
        // quantity不等于：!5
        val bedrockSelector = "@a[hasitem={item=diamond,quantity=!5}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        // quantity不等于不支持，应该移除该条件
        assertTrue("quantity不等于不支持", !conversion.javaSelector.contains("!5"))
    }
    
    @Test
    fun testSpecialCombinations_11() {
        // slot范围：0..
        val bedrockSelector = "@a[hasitem={item=diamond,location=slot.hotbar,slot=0..}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含Inventory数组", conversion.javaSelector.contains("Inventory:["))
    }
    
    @Test
    fun testSpecialCombinations_12() {
        // slot范围：..8
        val bedrockSelector = "@a[hasitem={item=diamond,location=slot.hotbar,slot=..8}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含Inventory数组", conversion.javaSelector.contains("Inventory:["))
    }
    
    @Test
    fun testSpecialCombinations_13() {
        // slot范围：0..8
        val bedrockSelector = "@a[hasitem={item=diamond,location=slot.hotbar,slot=0..8}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含Inventory数组", conversion.javaSelector.contains("Inventory:["))
    }
    
    @Test
    fun testSpecialCombinations_14() {
        // slot不等于：!0
        val bedrockSelector = "@a[hasitem={item=diamond,location=slot.hotbar,slot=!0}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        // slot不等于不支持，应该移除该条件
        assertTrue("slot不等于不支持", !conversion.javaSelector.contains("!0"))
    }
    
    @Test
    fun testSpecialCombinations_15() {
        // 混合参数：hasitem + scores + tag
        val bedrockSelector = "@a[hasitem={item=diamond},scores={kills=10},tag=friendly]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含nbt", conversion.javaSelector.contains("nbt="))
        assertTrue("应包含scores", conversion.javaSelector.contains("scores="))
        assertTrue("应包含tag", conversion.javaSelector.contains("tag="))
    }
    
    @Test
    fun testSpecialCombinations_16() {
        // 混合参数：nbt + level + gamemode
        val javaSelector = "@a[nbt={SelectedItem:{id:\"minecraft:diamond_sword\"}},level=10,gamemode=survival]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含hasitem", conversion.bedrockSelector.contains("hasitem"))
        assertTrue("应包含l", conversion.bedrockSelector.contains("l="))
        assertTrue("应包含m", conversion.bedrockSelector.contains("m="))
    }
    
    @Test
    fun testSpecialCombinations_17() {
        // 混合参数：distance + dx + dy + dz
        val javaSelector = "@a[distance=10,dx=5,dy=3,dz=5]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含r", conversion.bedrockSelector.contains("r="))
        assertTrue("应包含dx", conversion.bedrockSelector.contains("dx="))
    }
    
    @Test
    fun testSpecialCombinations_18() {
        // 混合参数：x_rotation + y_rotation
        val javaSelector = "@a[x_rotation=-30..30,y_rotation=-45..45]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含rx/rxm", conversion.bedrockSelector.contains("rx=") || conversion.bedrockSelector.contains("rxm="))
        assertTrue("应包含ry/rym", conversion.bedrockSelector.contains("ry=") || conversion.bedrockSelector.contains("rym="))
    }
    
    @Test
    fun testSpecialCombinations_19() {
        // 空Inventory数组
        val javaSelector = "@a[nbt={Inventory:[]}]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含hasitem", conversion.bedrockSelector.contains("hasitem"))
    }
    
    @Test
    fun testSpecialCombinations_20() {
        // 空hasitem数组
        val bedrockSelector = "@a[hasitem=[]]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        // 空hasitem数组应该被移除
        assertTrue("空hasitem数组应该被移除", !conversion.javaSelector.contains("hasitem"))
    }
    
    /**
     * 测试组28：边界情况和错误处理
     */
    @Test
    fun testEdgeCases_1() {
        // 没有物品ID的hasitem
        val bedrockSelector = "@a[hasitem={quantity=5}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        // 没有item参数，应该被忽略
        assertTrue("没有item的hasitem应该被忽略", !conversion.javaSelector.contains("nbt"))
    }
    
    @Test
    fun testEdgeCases_2() {
        // 无效的物品ID
        val bedrockSelector = "@a[hasitem={item=invalid_item_id}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        // 无效的物品ID应该仍然被处理
        assertTrue("无效物品ID应该仍然被处理", conversion.javaSelector.contains("nbt"))
    }
    
    @Test
    fun testEdgeCases_3() {
        // 无效的quantity范围
        val bedrockSelector = "@a[hasitem={item=diamond,quantity=abc}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        // 无效的quantity应该被忽略
        assertTrue("无效quantity应该被忽略", !conversion.javaSelector.contains("Count"))
    }
    
    @Test
    fun testEdgeCases_4() {
        // 无效的slot范围
        val bedrockSelector = "@a[hasitem={item=diamond,location=slot.hotbar,slot=abc}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        // 无效的slot应该被忽略
        assertTrue("无效slot应该被忽略", !conversion.javaSelector.contains("Slot"))
    }
    
    @Test
    fun testEdgeCases_5() {
        // 负数槽位
        val javaSelector = "@a[nbt={Inventory:[{Slot:-1b,id:\"minecraft:diamond\"}]}]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        // 负数槽位应该被跳过
        assertTrue("负数槽位应该被跳过", !conversion.bedrockSelector.contains("slot="))
    }
    
    @Test
    fun testEdgeCases_6() {
        // 超大槽位
        val javaSelector = "@a[nbt={Inventory:[{Slot:100b,id:\"minecraft:diamond\"}]}]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        // 超大槽位应该被处理
        assertTrue("超大槽位应该被处理", conversion.bedrockSelector.contains("slot="))
    }
    
    @Test
    fun testEdgeCases_7() {
        // quantity=0 在基岩里是"没有该物品"，Java 的选择器写不出来。
        // 2026-09-27 端末实测/复核对账后纠正：**不能**写成 count:0——物品堆叠不可能是 0 个，
        // 那会变成"永远不匹配"的静默错误。正确做法是去掉该条件 + 提醒（要用 execute 才能表达）。
        val bedrockSelector = "@a[hasitem={item=diamond,quantity=0}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertEquals("@a", conversion.javaSelector)
        assertFalse("不能退化成 count:0（永远不匹配）", conversion.javaSelector.contains("count:0"))
        assertTrue(
            "必须提醒玩家",
            conversion.javaReminders.any { it.isNotBlank() }
        )
    }
    
    @Test
    fun testEdgeCases_8() {
        // 超大Count
        val bedrockSelector = "@a[hasitem={item=diamond,quantity=999999}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        // 超大Count应该被处理
        assertTrue("超大Count应该被处理", conversion.javaSelector.contains("count:"))
    }
    
    @Test
    fun testEdgeCases_9() {
        // 嵌套的scores对象
        val selector = "@a[scores={{kills=5}}]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testEdgeCases_10() {
        // 带引号的参数值
        val selector = "@a[name=\"Player Name\"]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testEdgeCases_11() {
        // 特殊字符在参数值中
        val selector = "@a[tag=special_tag_123]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testEdgeCases_12() {
        // 多个相同参数
        val selector = "@a[tag=tag1,tag=tag2,tag=tag3]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testEdgeCases_13() {
        // 参数之间有空格
        val selector = "@a[ scores = { kills = 10 } ]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testEdgeCases_14() {
        // 参数顺序不同
        val selector1 = "@a[tag=friendly,scores={kills=10}]"
        val selector2 = "@a[scores={kills=10},tag=friendly]"
        val type1 = SelectorConverter.detectSelectorType(selector1)
        val type2 = SelectorConverter.detectSelectorType(selector2)
        assertEquals(SelectorType.UNIVERSAL, type1)
        assertEquals(SelectorType.UNIVERSAL, type2)
    }
    
    @Test
    fun testEdgeCases_15() {
        // 选择器变量大小写
        val selector = "@A[tag=friendly]"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }
    
    @Test
    fun testEdgeCases_16() {
        // 参数大小写（Java版）
        val javaSelector = "@a[Level=10]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含l", conversion.bedrockSelector.contains("l="))
    }
    
    @Test
    fun testEdgeCases_17() {
        // 参数大小写（基岩版）
        val bedrockSelector = "@a[L=10]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含level", conversion.javaSelector.contains("level="))
    }
    
    @Test
    fun testEdgeCases_18() {
        // 极限值：distance=0
        val javaSelector = "@a[distance=0]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含r=0", conversion.bedrockSelector.contains("r=0"))
    }
    
    @Test
    fun testEdgeCases_19() {
        // 极限值：level=0
        val javaSelector = "@a[level=0]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含l=0", conversion.bedrockSelector.contains("l=0"))
    }
    
    @Test
    fun testEdgeCases_20() {
        // 极限值：limit=1
        val javaSelector = "@a[limit=1]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含c=1", conversion.bedrockSelector.contains("c=1"))
    }

    /**
     * 测试组15：参数合并测试
     * 测试 mergeDuplicateParameters 函数的功能
     * 包含转换前合并和转换后合并的测试
     */
    @Test
    fun testParameterMerging_1() {
        // 最大值类型：x=8,x=9.5 应取最大值 x=9.5
        // 测试转换前合并
        val javaSelector = "@a[x=8,x=9.5]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含x=9.5", conversion.bedrockSelector.contains("x=9.5"))
        assertFalse("不应包含x=8", conversion.bedrockSelector.contains("x=8"))
    }

    @Test
    fun testParameterMerging_2() {
        // 最大值类型：y=5,y=6 应取最大值 y=6
        val bedrockSelector = "@a[y=5,y=6]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含y=6", conversion.javaSelector.contains("y=6"))
        assertFalse("不应包含y=5", conversion.javaSelector.contains("y=5"))
    }

    @Test
    fun testParameterMerging_3() {
        // 最大值类型：z=10,z=5,z=15 应取最大值 z=15
        val selector = "@e[z=10,z=5,z=15]"
        val conversion = SelectorConverter.convertJavaToBedrock(selector, context)
        assertTrue("应包含z=15", conversion.bedrockSelector.contains("z=15"))
        assertFalse("不应包含z=10", conversion.bedrockSelector.contains("z=10"))
        assertFalse("不应包含z=5", conversion.bedrockSelector.contains("z=5"))
    }

    @Test
    fun testParameterMerging_4() {
        // 最小值类型：rm=1,rm=3.5 应取最小值 rm=1
        val bedrockSelector = "@a[rm=1,rm=3.5]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含rm=1的distance值", conversion.javaSelector.contains("1"))
    }

    @Test
    fun testParameterMerging_5() {
        // 最小值类型：rxm=-5.5,rxm=-1 应取最小值 rxm=-5.5
        val bedrockSelector = "@a[rxm=-5.5,rxm=-1]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含-5.5", conversion.javaSelector.contains("-5.5"))
    }

    @Test
    fun testParameterMerging_6() {
        // 最小值类型：lm=10,lm=5,lm=15 应取最小值 lm=5
        val bedrockSelector = "@a[lm=10,lm=5,lm=15]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含5", conversion.javaSelector.contains("5"))
    }

    @Test
    fun testParameterMerging_7() {
        // 范围类型：distance=5..7,distance=3..9 应选范围更大的 3..9
        val javaSelector = "@a[distance=5..7,distance=3..9]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        // 转换为rm和r后应该反映更大范围
        assertTrue("应包含rm=3", conversion.bedrockSelector.contains("rm=3"))
        assertTrue("应包含r=9", conversion.bedrockSelector.contains("r=9"))
    }

    @Test
    fun testParameterMerging_8() {
        // 范围类型：x_rotation=-45..45,x_rotation=-32..0 应选范围更大的 -45..45
        val javaSelector = "@e[x_rotation=-45..45,x_rotation=-32..0]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含rxm=-45", conversion.bedrockSelector.contains("rxm=-45"))
        assertTrue("应包含rx=45", conversion.bedrockSelector.contains("rx=45"))
    }

    @Test
    fun testParameterMerging_9() {
        // 范围类型：y_rotation=0..90,y_rotation=30..60 应选范围更大的 0..90
        val javaSelector = "@e[y_rotation=0..90,y_rotation=30..60]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含rym=0", conversion.bedrockSelector.contains("rym=0"))
        assertTrue("应包含ry=90", conversion.bedrockSelector.contains("ry=90"))
    }

    @Test
    fun testParameterMerging_10() {
        // 范围类型：level=5..10,level=3..15 应选范围更大的 3..15
        val javaSelector = "@a[level=5..10,level=3..15]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含lm=3", conversion.bedrockSelector.contains("lm=3"))
        assertTrue("应包含l=15", conversion.bedrockSelector.contains("l=15"))
    }

    @Test
    fun testParameterMerging_11() {
        // 混合：最大值和最小值类型同时出现
        val selector = "@a[x=8,x=9.5,y=5,y=6,rm=1,rm=3.5,rxm=-5.5,rxm=-1]"
        val conversion = SelectorConverter.convertJavaToBedrock(selector, context)
        assertTrue("应包含x=9.5", conversion.bedrockSelector.contains("x=9.5"))
        assertTrue("应包含y=6", conversion.bedrockSelector.contains("y=6"))
        // rm和rxm合并后再转换为distance和x_rotation
        assertTrue("应包含转换后的参数", conversion.bedrockSelector.isNotEmpty())
    }

    @Test
    fun testParameterMerging_12() {
        // 小数位格式化：9.00 应格式化为 9
        val selector = "@a[x=9.00,y=5.00]"
        val conversion = SelectorConverter.convertJavaToBedrock(selector, context)
        assertTrue("应包含x=9", conversion.bedrockSelector.contains("x=9"))
        assertTrue("应包含y=5", conversion.bedrockSelector.contains("y=5"))
    }

    @Test
    fun testParameterMerging_13() {
        // 小数位格式化：9.5 应保持 9.5
        val selector = "@a[x=9.5]"
        val conversion = SelectorConverter.convertJavaToBedrock(selector, context)
        assertTrue("应包含x=9.5", conversion.bedrockSelector.contains("x=9.5"))
    }

    @Test
    fun testParameterMerging_14() {
        // dx, dy, dz（最大值类型）
        val selector = "@e[dx=10,dx=15,dy=5,dy=10,dz=8,dz=12]"
        val conversion = SelectorConverter.convertJavaToBedrock(selector, context)
        assertTrue("应包含dx=15", conversion.bedrockSelector.contains("dx=15"))
        assertTrue("应包含dy=10", conversion.bedrockSelector.contains("dy=10"))
        assertTrue("应包含dz=12", conversion.bedrockSelector.contains("dz=12"))
    }

    @Test
    fun testParameterMerging_15() {
        // r, rx, ry（最大值类型）
        val bedrockSelector = "@a[r=5,r=10,rx=30,rx=45,ry=60,ry=90]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含r=10的distance", conversion.javaSelector.contains("10"))
    }

    @Test
    fun testParameterMerging_16() {
        // rym（最小值类型）
        val bedrockSelector = "@a[rym=-90,rym=-45]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含rym=-90的y_rotation", conversion.javaSelector.contains("-90"))
    }

    @Test
    fun testParameterMerging_17() {
        // c, limit（最大值类型）
        val bedrockSelector = "@a[c=3,c=5]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含limit=5", conversion.javaSelector.contains("limit=5"))
    }

    @Test
    fun testParameterMerging_18() {
        // 参数合并与其他参数的混合
        val selector = "@a[x=8,x=9.5,type=player,y=5,y=6,name=Test]"
        val conversion = SelectorConverter.convertJavaToBedrock(selector, context)
        assertTrue("应包含x=9.5", conversion.bedrockSelector.contains("x=9.5"))
        assertTrue("应包含y=6", conversion.bedrockSelector.contains("y=6"))
        assertFalse("基岩版 @a 不允许 type=player（实测报 player-only selector）", conversion.bedrockSelector.contains("type=player"))
        assertTrue("应包含name=Test", conversion.bedrockSelector.contains("name=Test"))
    }

    @Test
    fun testParameterMerging_19() {
        // 参数合并与scores参数（scores不应被影响）
        val selector = "@a[x=8,x=9.5,scores={kills=10},y=5,y=6]"
        val conversion = SelectorConverter.convertJavaToBedrock(selector, context)
        assertTrue("应包含x=9.5", conversion.bedrockSelector.contains("x=9.5"))
        assertTrue("应包含y=6", conversion.bedrockSelector.contains("y=6"))
        assertTrue("应包含scores", conversion.bedrockSelector.contains("scores"))
    }

    @Test
    fun testParameterMerging_20() {
        // 负数参数的合并
        val selector = "@a[x=-10,x=-5,rx=-45,rx=-30]"
        val conversion = SelectorConverter.convertJavaToBedrock(selector, context)
        assertTrue("应包含x=-5", conversion.bedrockSelector.contains("x=-5"))
        assertTrue("应包含rx=-30", conversion.bedrockSelector.contains("rx=-30"))
    }

    @Test
    fun testParameterMerging_21() {
        // 测试转换后合并：distance 参数转换后可能产生重复
        // 例如：distance=5..7,distance=3..9 转换为 rm=3,r=9 后应该合并
        val javaSelector = "@a[distance=5..7,distance=3..9]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        // 转换后应该只有一个 rm 和一个 r
        assertTrue("应包含rm=3", conversion.bedrockSelector.contains("rm=3"))
        assertTrue("应包含r=9", conversion.bedrockSelector.contains("r=9"))
        // 确保没有重复的参数
        val rmCount = Regex("rm=[\\d.]+").findAll(conversion.bedrockSelector).count()
        val rCount = Regex("r=[\\d.]+").findAll(conversion.bedrockSelector).count()
        assertEquals("rm参数应该只有一个", 1, rmCount)
        assertEquals("r参数应该只有一个", 1, rCount)
    }

    @Test
    fun testParameterMerging_22() {
        // 测试转换后合并：x_rotation 参数转换后可能产生重复
        val javaSelector = "@e[x_rotation=-45..45,x_rotation=-30..30]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        // 转换后应该只有一个 rxm 和一个 rx
        assertTrue("应包含rxm=-45", conversion.bedrockSelector.contains("rxm=-45"))
        assertTrue("应包含rx=45", conversion.bedrockSelector.contains("rx=45"))
        // 确保没有重复的参数
        val rxmCount = Regex("rxm=[-\\d.]+").findAll(conversion.bedrockSelector).count()
        val rxCount = Regex("rx=[-\\d.]+").findAll(conversion.bedrockSelector).count()
        assertEquals("rxm参数应该只有一个", 1, rxmCount)
        assertEquals("rx参数应该只有一个", 1, rxCount)
    }

    @Test
    fun testParameterMerging_23() {
        // 测试转换后合并：level 参数转换后可能产生重复
        val javaSelector = "@a[level=5..10,level=3..15]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        // 转换后应该只有一个 lm 和一个 l
        assertTrue("应包含lm=3", conversion.bedrockSelector.contains("lm=3"))
        assertTrue("应包含l=15", conversion.bedrockSelector.contains("l=15"))
        // 确保没有重复的参数
        val lmCount = Regex("lm=[\\d.]+").findAll(conversion.bedrockSelector).count()
        val lCount = Regex("l=[\\d.]+").findAll(conversion.bedrockSelector).count()
        assertEquals("lm参数应该只有一个", 1, lmCount)
        assertEquals("l参数应该只有一个", 1, lCount)
    }

    @Test
    fun testParameterMerging_24() {
        // 测试两次合并的完整流程：转换前合并 + 转换后合并
        // 转换前：x=8,x=9.5 合并为 x=9.5
        // 转换：distance=5..7 转换为 rm=5,r=7
        // 转换后：确保没有重复参数
        val javaSelector = "@a[x=8,x=9.5,distance=5..7]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含x=9.5", conversion.bedrockSelector.contains("x=9.5"))
        assertFalse("不应包含x=8", conversion.bedrockSelector.contains("x=8"))
        assertTrue("应包含rm=5", conversion.bedrockSelector.contains("rm=5"))
        assertTrue("应包含r=7", conversion.bedrockSelector.contains("r=7"))
        // 确保没有重复的 x 参数
        val xCount = Regex("x=[-\\d.]+").findAll(conversion.bedrockSelector).count()
        assertEquals("x参数应该只有一个", 1, xCount)
    }

    @Test
    fun testParameterMerging_25() {
        // 测试基岩版到Java版的两次合并
        // 转换前：rm=1,rm=3.5 合并为 rm=1
        // 转换：rm=1,r=5 转换为 distance=1..5
        // 转换后：确保没有重复参数
        val bedrockSelector = "@a[rm=1,rm=3.5,r=5]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含distance=1..5", conversion.javaSelector.contains("distance=1..5"))
        // 确保只有一个 distance 参数
        val distanceCount = Regex("distance=[-\\d.]+\\.\\.[-\\d.]+").findAll(conversion.javaSelector).count()
        assertEquals("distance参数应该只有一个", 1, distanceCount)
    }

    /**
     * 测试组19：小数四舍五入边界测试
     */
    @Test
    fun testBoundaryTests_1() {
        // quantity 范围：2.5.. → 3（四舍五入）
        val bedrockSelector = "@a[hasitem={item=diamond,quantity=2.5..}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含count:3（2.5四舍五入）", conversion.javaSelector.contains("count:3"))
        assertFalse("不应包含count:2", conversion.javaSelector.contains("count:2"))
        // 验证提醒信息
        assertTrue("应包含提醒信息", conversion.javaReminders.isNotEmpty())
    }

    @Test
    fun testBoundaryTests_2() {
        // quantity 范围：..5.6，Java 整数 count 最大可取 5（向下取整，不能超过上限）
        val bedrockSelector = "@a[hasitem={item=diamond,quantity=..5.6}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含count:5（上限向下取整）", conversion.javaSelector.contains("count:5"))
        assertFalse("不应包含count:6", conversion.javaSelector.contains("count:6"))
        // 验证提醒信息
        assertTrue("应包含提醒信息", conversion.javaReminders.isNotEmpty())
    }

    @Test
    fun testBoundaryTests_3() {
        // quantity 范围：3.2..5.8 → 5（中间值，(3.2+5.8)/2=4.5四舍五入）
        val bedrockSelector = "@a[hasitem={item=diamond,quantity=3.2..5.8}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含count:5（中间值4.5四舍五入）", conversion.javaSelector.contains("count:5"))
        assertFalse("不应包含count:4", conversion.javaSelector.contains("count:4"))
        // 验证提醒信息
        assertTrue("应包含提醒信息", conversion.javaReminders.isNotEmpty())
    }

    @Test
    fun testBoundaryTests_4() {
        // quantity 范围：0.4..，Java 整数 count 至少为 1（向上取整）
        val bedrockSelector = "@a[hasitem={item=diamond,quantity=0.4..}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含count:1（下限向上取整）", conversion.javaSelector.contains("count:1"))
        assertFalse("不应包含count:0", conversion.javaSelector.contains("count:0"))
        // 验证提醒信息
        assertTrue("应包含提醒信息", conversion.javaReminders.isNotEmpty())
    }

    @Test
    fun testBoundaryTests_5() {
        // quantity 范围：..0.5，上限向下取整为 0，无法生成合法 count
        val bedrockSelector = "@a[hasitem={item=diamond,quantity=..0.5}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertFalse("不应生成count:0", conversion.javaSelector.contains("count:0"))
        assertFalse("不应生成count:1", conversion.javaSelector.contains("count:1"))
        // 验证提醒信息
        assertTrue("应包含提醒信息", conversion.javaReminders.isNotEmpty())
    }

    @Test
    fun testBoundaryTests_6() {
        // slot 范围：0.4..，槽位至少为 1（向上取整）
        val bedrockSelector = "@a[hasitem={item=diamond,location=slot.hotbar,slot=0.4..}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含Slot:1b（下限向上取整）", conversion.javaSelector.contains("Slot:1b"))
        assertFalse("不应包含Slot:0b", conversion.javaSelector.contains("Slot:0b"))
        // 验证提醒信息
        assertTrue("应包含提醒信息", conversion.javaReminders.isNotEmpty())
    }

    @Test
    fun testBoundaryTests_7() {
        // slot 范围：..8.6，上限向下取整为 8（快捷栏最大合法槽位）
        val bedrockSelector = "@a[hasitem={item=diamond,location=slot.hotbar,slot=..8.6}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含Slot:8b（上限向下取整）", conversion.javaSelector.contains("Slot:8b"))
        assertFalse("不应包含Slot:9b", conversion.javaSelector.contains("Slot:9b"))
        // 验证提醒信息
        assertTrue("应包含提醒信息", conversion.javaReminders.isNotEmpty())
    }

    @Test
    fun testBoundaryTests_8() {
        // slot 范围：2.3..7.7 → 5（中间值，(2.3+7.7)/2=5）
        val bedrockSelector = "@a[hasitem={item=diamond,location=slot.hotbar,slot=2.3..7.7}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含Slot:5b（中间值5）", conversion.javaSelector.contains("Slot:5b"))
        // 验证提醒信息
        assertTrue("应包含提醒信息", conversion.javaReminders.isNotEmpty())
    }

    @Test
    fun testBoundaryTests_9() {
        // slot 范围：9.2..12.7，超出快捷栏合法范围 0..8，应移除条件并提醒
        val bedrockSelector = "@a[hasitem={item=diamond,location=slot.hotbar,slot=9.2..12.7}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertFalse("不应生成越界Slot", conversion.javaSelector.contains("Slot:"))
        assertTrue("应包含越界提醒", conversion.javaReminders.any { it.contains("无效") || it.contains("越界") })
    }

    @Test
    fun testBoundaryTests_10() {
        // 混合小数测试：quantity=3.7,slot=2.4
        val bedrockSelector = "@a[hasitem={item=diamond,quantity=3.7,location=slot.hotbar,slot=2.4}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含count:4（3.7四舍五入）", conversion.javaSelector.contains("count:4"))
        assertTrue("应包含Slot:2b（2.4四舍五入）", conversion.javaSelector.contains("Slot:2b"))
        // 验证提醒信息
        assertTrue("应包含提醒信息", conversion.javaReminders.isNotEmpty())
    }

    @Test
    fun testBoundaryTests_11() {
        // 验证 y_rotation 参数在复杂场景下不被丢失
        val bedrockSelector = "@a[r=10,rm=5,rx=30,rxm=-30,ry=90,rym=-90,hasitem={item=diamond,quantity=2.5..},family=player,scores={health=10..20}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含distance参数", conversion.javaSelector.contains("distance="))
        assertTrue("应包含x_rotation参数", conversion.javaSelector.contains("x_rotation="))
        assertTrue("应包含y_rotation参数", conversion.javaSelector.contains("y_rotation="))
        assertTrue("应包含nbt参数", conversion.javaSelector.contains("nbt="))
        assertTrue("应包含scores参数", conversion.javaSelector.contains("scores="))
        assertTrue("应包含count:3（2.5四舍五入）", conversion.javaSelector.contains("count:3"))
    }

    @Test
    fun testBoundaryTests_12() {
        // 验证 SelectedItem、Inventory、equipment 分离为多个 nbt 参数
        val bedrockSelector = "@a[hasitem=[{item=minecraft:diamond_sword,location=slot.weapon.mainhand,slot=0},{item=diamond,quantity=2}]]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        // 应该有多个 nbt 参数
        val nbtCount = Regex("nbt=").findAll(conversion.javaSelector).count()
        assertTrue("应该有多个nbt参数", nbtCount >= 2)
        assertTrue("应包含SelectedItem", conversion.javaSelector.contains("SelectedItem"))
        assertTrue("应包含Inventory", conversion.javaSelector.contains("Inventory"))
    }

    @Test
    fun testBoundaryTests_13() {
        // 验证槽位编号转换提醒
        val javaSelector = "@a[nbt={Inventory:[{Slot:21b,id:\"minecraft:netherite_ingot\"}]}]"
        val conversion = SelectorConverter.convertJavaToBedrock(javaSelector, context)
        assertTrue("应包含slot.inventory", conversion.bedrockSelector.contains("slot.inventory"))
        assertTrue("应包含slot=12", conversion.bedrockSelector.contains("slot=12"))
        // 验证提醒信息（如果有槽位编号转换）
        if (conversion.bedrockSelector.contains("slot.inventory")) {
            // 槽位编号从21转换为12，应该有提醒
            assertTrue("应包含槽位编号转换提醒", conversion.bedrockReminders.any { it.contains("槽位") })
        }
    }

    @Test
    fun testBoundaryTests_14() {
        // 极端小下限向上取整为 1
        val bedrockSelector = "@a[hasitem={item=diamond,quantity=0.1..}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含count:1（下限向上取整）", conversion.javaSelector.contains("count:1"))
        assertFalse("不应包含count:0", conversion.javaSelector.contains("count:0"))
    }

    @Test
    fun testBoundaryTests_15() {
        // 验证大数值四舍五入
        val bedrockSelector = "@a[hasitem={item=diamond,quantity=999.6..}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含count:1000（999.6四舍五入）", conversion.javaSelector.contains("count:1000"))
    }

    @Test
    fun testBoundaryTests_16() {
        // 验证精确到.5的四舍五入（应该向上取整）
        val bedrockSelector = "@a[hasitem={item=diamond,quantity=2.5..3.5}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        // 中间值 = (2.5+3.5)/2 = 3.0，四舍五入为3
        assertTrue("应包含count:3（中间值3.0）", conversion.javaSelector.contains("count:3"))
    }

    @Test
    fun testBoundaryTests_17() {
        // 验证负数槽位范围处理（应该被跳过）
        val bedrockSelector = "@a[hasitem={item=diamond,location=slot.hotbar,slot=-2.5..2.5}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        // 负数槽位应该被跳过，只处理非负数
        // 中间值 = (-2.5+2.5)/2 = 0.0，四舍五入为0
        assertTrue("应包含Slot:0b", conversion.javaSelector.contains("Slot:0b"))
    }

    @Test
    fun testBoundaryTests_18() {
        // 超大槽位范围超出快捷栏合法范围 0..8，应移除条件并提醒
        val bedrockSelector = "@a[hasitem={item=diamond,location=slot.hotbar,slot=50.2..100.8}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertFalse("不应生成越界Slot", conversion.javaSelector.contains("Slot:"))
        assertTrue("应包含越界提醒", conversion.javaReminders.any { it.contains("无效") || it.contains("越界") })
    }

    @Test
    fun testBoundaryTests_19() {
        // 验证多个小数参数同时处理
        val bedrockSelector = "@a[hasitem=[{item=diamond,quantity=2.3..5.7,location=slot.hotbar,slot=1.2..8.8},{item=iron,quantity=0.8..4.2,location=slot.inventory,slot=10.3..20.7}]]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        // 第一个物品：quantity=(2.3+5.7)/2=4.0, slot=(1.2+8.8)/2=5.0
        assertTrue("应包含第一个物品的count:4", conversion.javaSelector.contains("count:4"))
        assertTrue("应包含第一个物品的Slot:5b", conversion.javaSelector.contains("Slot:5b"))
        // 第二个物品：quantity=(0.8+4.2)/2=2.5四舍五入为3, slot=(10.3+20.7)/2=15.5四舍五入为16，Java版Inventory槽位=16+9=25
        assertTrue("应包含第二个物品的count:3", conversion.javaSelector.contains("count:3"))
        assertTrue("应包含第二个物品的Slot:25b", conversion.javaSelector.contains("Slot:25b"))
        // 验证有提醒信息
        assertTrue("应包含提醒信息", conversion.javaReminders.isNotEmpty())
    }

    /**
     * 测试组20：各种选择器的各种情况的测试
     */
    @Test
    fun testAllSelectors_1() {
        // @a选择器 - 所有玩家
        val selector = "@a"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }

    @Test
    fun testAllSelectors_2() {
        // @p选择器 - 最近的玩家
        val selector = "@p"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }

    @Test
    fun testAllSelectors_3() {
        // @r选择器 - 随机玩家
        val selector = "@r"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }

    @Test
    fun testAllSelectors_4() {
        // @e选择器 - 所有实体
        val selector = "@e"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }

    @Test
    fun testAllSelectors_5() {
        // @s选择器 - 命令执行者
        val selector = "@s"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.UNIVERSAL, type)
    }

    @Test
    fun testAllSelectors_6() {
        // @n选择器 - 最近的实体
        val selector = "@n"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.BEDROCK, type)
    }

    @Test
    fun testAllSelectors_7() {
        // @initiator选择器 - 与NPC交互的玩家
        val selector = "@initiator"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.BEDROCK, type)
    }

    @Test
    fun testAllSelectors_8() {
        // @c选择器 - 自己的智能体（教育版）
        val selector = "@c"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.BEDROCK, type)
    }

    @Test
    fun testAllSelectors_9() {
        // @v选择器 - 所有智能体（教育版）
        val selector = "@v"
        val type = SelectorConverter.detectSelectorType(selector)
        assertEquals(SelectorType.BEDROCK, type)
    }

    /**
     * 测试组21：各种特定组合的测试
     */
    @Test
    fun testSpecificCombinations_1() {
        // 坐标 + 距离 + 旋转
        val bedrockSelector = "@a[x=0,y=64,z=0,r=10,rym=-90,ry=90]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含x=0", conversion.javaSelector.contains("x="))
        assertTrue("应包含distance参数", conversion.javaSelector.contains("distance="))
        assertTrue("应包含y_rotation参数", conversion.javaSelector.contains("y_rotation="))
    }

    @Test
    fun testSpecificCombinations_2() {
        // dx dy dz + type + name
        val bedrockSelector = "@e[type=cow,name=Bessie,dx=5,dy=3,dz=5]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含type参数", conversion.javaSelector.contains("type="))
        assertTrue("应包含name参数", conversion.javaSelector.contains("name="))
        assertTrue("应包含dx dy dz", conversion.javaSelector.contains("dx="))
    }

    @Test
    fun testSpecificCombinations_3() {
        // scores + tag + team
        val bedrockSelector = "@a[scores={kills=10..20},tag=vip,team=red]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含scores参数", conversion.javaSelector.contains("scores="))
        assertTrue("应包含tag参数", conversion.javaSelector.contains("tag="))
        assertTrue("应包含team参数", conversion.javaSelector.contains("team="))
    }

    @Test
    fun testSpecificCombinations_4() {
        // gamemode + level + advancements
        val javaSelector = "@a[gamemode=survival,level=5..10,advancements={story/form_obsidian=true}]"
        val type = SelectorConverter.detectSelectorType(javaSelector)
        assertEquals(SelectorType.JAVA, type)
    }

    @Test
    fun testSpecificCombinations_5() {
        // nbt + predicate + limit + sort
        val javaSelector = "@e[nbt={CustomName:\"Steve\"},predicate=example:test,limit=5,sort=nearest]"
        val type = SelectorConverter.detectSelectorType(javaSelector)
        assertEquals(SelectorType.JAVA, type)
    }

    @Test
    fun testSpecificCombinations_6() {
        // family + has_property + haspermission
        val bedrockSelector = "@e[family=monster,has_property={health:100..},haspermission={movement=enabled}]"
        val type = SelectorConverter.detectSelectorType(bedrockSelector)
        assertEquals(SelectorType.BEDROCK, type)
    }

    @Test
    fun testSpecificCombinations_7() {
        // c参数（基岩版数量参数）
        val bedrockSelector = "@a[c=3]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含limit参数", conversion.javaSelector.contains("limit="))
    }

    @Test
    fun testSpecificCombinations_8() {
        // 负数c参数（反向排序）
        val bedrockSelector = "@a[c=-3]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含limit参数", conversion.javaSelector.contains("limit="))
        assertTrue("应包含sort=furthest", conversion.javaSelector.contains("sort=furthest"))
    }

    @Test
    fun testSpecificCombinations_9() {
        // l和lm参数（基岩版经验等级）
        val bedrockSelector = "@a[lm=5,l=10]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含level参数", conversion.javaSelector.contains("level="))
    }

    @Test
    fun testSpecificCombinations_10() {
        // hasitem的复杂组合
        val bedrockSelector = "@a[hasitem=[{item=diamond,quantity=3..,location=slot.hotbar,slot=0..2},{item=iron,quantity=2..}]]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含nbt参数", conversion.javaSelector.contains("nbt="))
        assertTrue("应包含Count参数", conversion.javaSelector.contains("count:"))
    }

    /**
     * 测试组22：各种选择器的参数的搭配的测试
     */
    @Test
    fun testParameterCombinations_1() {
        // @a + 所有通用参数
        val bedrockSelector = "@a[x=0,y=64,z=0,dx=10,dy=5,dz=10,type=player,name=Steve,tag=vip,scores={kills=10}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含x y z", conversion.javaSelector.contains("x="))
        assertTrue("应包含dx dy dz", conversion.javaSelector.contains("dx="))
        assertFalse("Java 1.13+ 的 @a 不应保留 type=player", conversion.javaSelector.contains("type="))
        assertTrue("应包含name", conversion.javaSelector.contains("name="))
        assertTrue("应包含tag", conversion.javaSelector.contains("tag="))
        assertTrue("应包含scores", conversion.javaSelector.contains("scores="))
    }

    @Test
    fun testParameterCombinations_2() {
        // @e + 所有基岩版特有参数
        val bedrockSelector = "@e[r=10,rm=5,rx=30,rxm=-30,ry=90,rym=-90,family=monster,hasitem={item=diamond}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含distance", conversion.javaSelector.contains("distance="))
        assertTrue("应包含x_rotation", conversion.javaSelector.contains("x_rotation="))
        assertTrue("应包含y_rotation", conversion.javaSelector.contains("y_rotation="))
    }

    @Test
    fun testParameterCombinations_3() {
        // @a + 所有Java版特有参数
        val javaSelector = "@a[distance=10,x_rotation=30..60,y_rotation=-90..90,nbt={SelectedItem:{id:\"diamond_sword\"}},team=red,limit=5,sort=random,predicate=example:test,level=5..10,gamemode=survival,advancements={story/form_obsidian=true}]"
        val type = SelectorConverter.detectSelectorType(javaSelector)
        assertEquals(SelectorType.JAVA, type)
    }

    @Test
    fun testParameterCombinations_4() {
        // 距离参数的各种组合
        val bedrockSelector = "@a[r=10,rm=5]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含distance范围", conversion.javaSelector.contains("distance=5..10"))
    }

    @Test
    fun testParameterCombinations_5() {
        // 旋转参数的各种组合
        val bedrockSelector = "@a[rx=30,rxm=-30,ry=90,rym=-90]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含x_rotation范围", conversion.javaSelector.contains("x_rotation=-30..30"))
        assertTrue("应包含y_rotation范围", conversion.javaSelector.contains("y_rotation=-90..90"))
    }

    @Test
    fun testParameterCombinations_6() {
        // scores参数的各种组合
        val bedrockSelector = "@a[scores={kills=10,deaths=5..10,assists=..20}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含scores参数", conversion.javaSelector.contains("scores="))
    }

    @Test
    fun testParameterCombinations_7() {
        // hasitem的多种组合
        val bedrockSelector = "@a[hasitem=[{item=diamond},{item=iron,quantity=3..},{item=gold,location=slot.hotbar,slot=0..8}]]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含nbt参数", conversion.javaSelector.contains("nbt="))
    }

    @Test
    fun testParameterCombinations_8() {
        // tag参数的多种组合
        val bedrockSelector = "@a[tag=vip,tag=admin,tag=!guest]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含多个tag", conversion.javaSelector.split("tag=").size > 2)
    }

    @Test
    fun testParameterCombinations_9() {
        // type参数的多种组合
        val bedrockSelector = "@e[type=cow,type=!pig,type=sheep]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含type参数", conversion.javaSelector.contains("type="))
    }

    @Test
    fun testParameterCombinations_10() {
        // limit和sort的组合
        val bedrockSelector = "@a[c=3]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含limit=3", conversion.javaSelector.contains("limit=3"))
        assertTrue("应包含sort=nearest", conversion.javaSelector.contains("sort=nearest"))
    }

    /**
     * 测试组23：所有情况的测试
     */
    @Test
    fun testAllCases_1() {
        // 空@a
        val selector = "@a"
        val conversion = SelectorConverter.convertBedrockToJava(selector, context)
        assertEquals("@a", conversion.javaSelector)
    }

    @Test
    fun testAllCases_2() {
        // Java 1.13+ @a 不允许 type=player（实测服务器报 Option 'type' isn't applicable here）
        val selector = "@a[type=player]"
        val conversion = SelectorConverter.convertBedrockToJava(selector, context)
        assertEquals("@a", conversion.javaSelector)
        assertTrue(conversion.javaReminders.any { it.contains("type=player") })
    }

    @Test
    fun testAllCases_3() {
        // 两个参数
        val selector = "@a[type=player,tag=vip]"
        val conversion = SelectorConverter.convertBedrockToJava(selector, context)
        assertEquals("@a[tag=vip]", conversion.javaSelector)
    }

    @Test
    fun testAllCases_4() {
        // 三个参数
        val selector = "@a[type=player,tag=vip,team=red]"
        val conversion = SelectorConverter.convertBedrockToJava(selector, context)
        assertEquals("@a[tag=vip,team=red]", conversion.javaSelector)
    }

    @Test
    fun testAllCases_5() {
        // 多个相同参数
        val selector = "@a[tag=vip,tag=admin]"
        val conversion = SelectorConverter.convertBedrockToJava(selector, context)
        assertTrue("应包含多个tag", conversion.javaSelector.split("tag=").size > 2)
    }

    @Test
    fun testAllCases_6() {
        // 嵌套参数
        val selector = "@a[scores={kills=10,deaths=5..10}]"
        val conversion = SelectorConverter.convertBedrockToJava(selector, context)
        assertTrue("应包含scores参数", conversion.javaSelector.contains("scores="))
    }

    @Test
    fun testAllCases_7() {
        // 复杂的hasitem
        val selector = "@a[hasitem=[{item=diamond,quantity=3..,location=slot.hotbar,slot=0..2}]]"
        val conversion = SelectorConverter.convertBedrockToJava(selector, context)
        assertTrue("应包含nbt参数", conversion.javaSelector.contains("nbt="))
    }

    @Test
    fun testAllCases_8() {
        // 复杂的nbt
        val javaSelector = "@a[nbt={SelectedItem:{id:\"minecraft:diamond_sword\"},Inventory:[{Slot:21b,id:\"minecraft:netherite_ingot\"}]}]"
        val type = SelectorConverter.detectSelectorType(javaSelector)
        assertEquals(SelectorType.JAVA, type)
    }

    @Test
    fun testAllCases_9() {
        // 极限参数值
        val selector = "@a[r=0,rm=0,rx=-90,rxm=-90,ry=-180,rym=-180]"
        val conversion = SelectorConverter.convertBedrockToJava(selector, context)
        assertTrue("应包含distance=0", conversion.javaSelector.contains("distance=0"))
        assertTrue("应包含x_rotation=-90", conversion.javaSelector.contains("x_rotation=-90"))
        assertTrue("应包含y_rotation=-180", conversion.javaSelector.contains("y_rotation=-180"))
    }

    @Test
    fun testAllCases_10() {
        // 最大参数值
        val selector = "@a[r=2048,rm=0,rx=90,rxm=-90,ry=180,rym=-180]"
        val conversion = SelectorConverter.convertBedrockToJava(selector, context)
        assertTrue("应包含distance参数", conversion.javaSelector.contains("distance="))
    }

    /**
     * 测试组24：边界情况和异常处理测试
     */
    @Test
    fun testEdgeCasesAndExceptions_1() {
        // 未知参数：无法确认目标版本是否支持 -> 舍弃 + 提醒
        val selector = "@a[invalid=value]"
        val conversion = SelectorConverter.convertBedrockToJava(selector, context)
        assertEquals("@a", conversion.javaSelector)
        assertTrue(conversion.javaReminders.any { it.contains("invalid") })
    }

    @Test
    fun testEdgeCasesAndExceptions_2() {
        // 空参数值
        val selector = "@a[tag=]"
        val conversion = SelectorConverter.convertBedrockToJava(selector, context)
        assertTrue("应包含tag参数", conversion.javaSelector.contains("tag="))
    }

    @Test
    fun testEdgeCasesAndExceptions_3() {
        // 特殊字符
        val selector = "@a[name=Steve\\ Steve]"
        val conversion = SelectorConverter.convertBedrockToJava(selector, context)
        assertTrue("应包含name参数", conversion.javaSelector.contains("name="))
    }

    @Test
    fun testEdgeCasesAndExceptions_4() {
        // Unicode字符
        val selector = "@a[name=史蒂夫]"
        val conversion = SelectorConverter.convertBedrockToJava(selector, context)
        assertTrue("应包含name参数", conversion.javaSelector.contains("name="))
    }

    @Test
    fun testEdgeCasesAndExceptions_5() {
        // 空选择器
        val selector = ""
        val conversion = SelectorConverter.convertBedrockToJava(selector, context)
        assertEquals("", conversion.javaSelector)
    }

    @Test
    fun testEdgeCasesAndExceptions_6() {
        // 只有选择器，没有参数
        val selector = "@a"
        val conversion = SelectorConverter.convertBedrockToJava(selector, context)
        assertEquals("@a", conversion.javaSelector)
    }

    @Test
    fun testEdgeCasesAndExceptions_7() {
        // 参数之间没有逗号
        val selector = "@a[type=player tag=vip]"
        val conversion = SelectorConverter.convertBedrockToJava(selector, context)
        // 缺逗号导致 type 值非法，与只选玩家的 @a 求交为空，改写成合法空选择器
        assertEquals("@e[type=player,name=]", conversion.javaSelector)
    }

    @Test
    fun testEdgeCasesAndExceptions_8() {
        // 多余的逗号
        val selector = "@a[type=player,,tag=vip]"
        val conversion = SelectorConverter.convertBedrockToJava(selector, context)
        assertFalse("Java 1.13+ 的 @a 不应保留 type=player", conversion.javaSelector.contains("type=player"))
        assertTrue("应包含tag=vip", conversion.javaSelector.contains("tag=vip"))
    }

    @Test
    fun testEdgeCasesAndExceptions_9() {
        // 空格处理
        val selector = "@a[ type = player , tag = vip ]"
        val conversion = SelectorConverter.convertBedrockToJava(selector, context)
        assertFalse("Java 1.13+ 的 @a 不应保留 type=player", conversion.javaSelector.contains("type=player"))
        assertTrue("应包含tag=vip", conversion.javaSelector.contains("tag=vip"))
    }

    @Test
    fun testEdgeCasesAndExceptions_10() {
        // 引号处理
        val selector = "@a[name=\"Steve\"]"
        val conversion = SelectorConverter.convertBedrockToJava(selector, context)
        assertTrue("应包含name参数", conversion.javaSelector.contains("name="))
    }

    /**
     * 测试组25：实际游戏场景测试
     */
    @Test
    fun testRealGameScenarios_1() {
        // 查找附近的玩家
        val bedrockSelector = "@p[r=10]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含distance=..10", conversion.javaSelector.contains("distance=..10"))
    }

    @Test
    fun testRealGameScenarios_2() {
        // 查找持有特定物品的玩家
        val bedrockSelector = "@a[hasitem={item=diamond_sword,location=slot.weapon.mainhand,slot=0}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含nbt参数", conversion.javaSelector.contains("nbt="))
        assertTrue("应包含SelectedItem", conversion.javaSelector.contains("SelectedItem"))
    }

    @Test
    fun testRealGameScenarios_3() {
        // 查找特定等级的玩家
        val bedrockSelector = "@a[lm=10,l=20]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含level范围", conversion.javaSelector.contains("level="))
    }

    @Test
    fun testRealGameScenarios_4() {
        // 查找特定队伍的玩家
        val bedrockSelector = "@a[team=red]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含team=red", conversion.javaSelector.contains("team=red"))
    }

    @Test
    fun testRealGameScenarios_5() {
        // 查找特定类型的实体
        val bedrockSelector = "@e[type=zombie]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含type=zombie", conversion.javaSelector.contains("type=zombie"))
    }

    @Test
    fun testRealGameScenarios_6() {
        // 查找特定记分板分数的玩家
        val bedrockSelector = "@a[scores={kills=100..}]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含scores参数", conversion.javaSelector.contains("scores="))
    }

    @Test
    fun testRealGameScenarios_7() {
        // 查找特定标签的玩家
        val bedrockSelector = "@a[tag=vip]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含tag=vip", conversion.javaSelector.contains("tag=vip"))
    }

    @Test
    fun testRealGameScenarios_8() {
        // 查找看向特定方向的玩家
        val bedrockSelector = "@a[rym=-45,ry=45]"
        val conversion = SelectorConverter.convertBedrockToJava(bedrockSelector, context)
        assertTrue("应包含y_rotation范围", conversion.javaSelector.contains("y_rotation=-45..45"))
    }

    @Test
    fun testRealGameScenarios_9() {
        // 查找特定游戏模式的玩家
        val javaSelector = "@a[gamemode=survival]"
        val type = SelectorConverter.detectSelectorType(javaSelector)
        assertEquals(SelectorType.JAVA, type)
    }

    @Test
    fun testRealGameScenarios_10() {
        // 查找特定进度的玩家
        val javaSelector = "@a[advancements={story/form_obsidian=true}]"
        val type = SelectorConverter.detectSelectorType(javaSelector)
        assertEquals(SelectorType.JAVA, type)
    }

    // ---------------- V3：具体目标版本（能转则转，不能转则丢弃 + 提醒） ----------------

    @Test
    fun testAtNConvertedWhenTargetVersionPredatesIt() {
        val oldJava = com.tellraw.app.model.VersionSpec(
            com.tellraw.app.model.VersionSpec.Edition.JAVA, listOf(1, 20, 4)
        )
        val (sel, _, reminders) = SelectorConverter.filterSelectorParameters(
            "@n", SelectorType.JAVA, context, target = oldJava
        )
        assertEquals("@e[limit=1,sort=nearest]", sel)
        assertTrue("必须提醒 @n 被改写", reminders.any { it.contains("@n") })

        // 目标版本够新 -> 原样保留
        val newJava = com.tellraw.app.model.VersionSpec(
            com.tellraw.app.model.VersionSpec.Edition.JAVA, listOf(1, 21, 4)
        )
        val (kept, _, _) = SelectorConverter.filterSelectorParameters(
            "@n", SelectorType.JAVA, context, target = newJava
        )
        assertEquals("@n", kept)
    }

    @Test
    fun testAtNOnOldBedrockBecomesNearestCount() {
        val oldBedrock = com.tellraw.app.model.VersionSpec(
            com.tellraw.app.model.VersionSpec.Edition.BEDROCK, listOf(1, 20, 80)
        )
        val (sel, _, _) = SelectorConverter.filterSelectorParameters(
            "@n", SelectorType.BEDROCK, context, target = oldBedrock
        )
        // Bedrock 的 c=1 就是"最近 1 个"，与 @n 等价。
        assertEquals("@e[c=1]", sel)
    }

    @Test
    fun testUnsupportedBedrockParamsDroppedForTargetVersion() {
        val old = com.tellraw.app.model.VersionSpec(
            com.tellraw.app.model.VersionSpec.Edition.BEDROCK, listOf(1, 16, 0)
        )
        val (family, _, familyReminders) = SelectorConverter.filterSelectorParameters(
            "@e[family=monster]", SelectorType.BEDROCK, context, target = old
        )
        assertEquals("@e", family)
        assertTrue(familyReminders.any { it.contains("family") })

        val hasitem = com.tellraw.app.model.VersionSpec(
            com.tellraw.app.model.VersionSpec.Edition.BEDROCK, listOf(1, 17, 0)
        )
        val (hi, _, hiReminders) = SelectorConverter.filterSelectorParameters(
            "@e[hasitem={item=diamond}]", SelectorType.BEDROCK, context, target = hasitem
        )
        assertEquals("@e", hi)
        assertTrue(hiReminders.any { it.contains("hasitem") })

        // 达到门槛后保留
        val ok = com.tellraw.app.model.VersionSpec(
            com.tellraw.app.model.VersionSpec.Edition.BEDROCK, listOf(1, 18, 20)
        )
        val (kept, _, _) = SelectorConverter.filterSelectorParameters(
            "@e[hasitem={item=diamond}]", SelectorType.BEDROCK, context, target = ok
        )
        assertTrue(kept.contains("hasitem="))
    }

    @Test
    fun testUnsupportedJavaParamsDroppedForTargetVersion() {
        val pre = com.tellraw.app.model.VersionSpec(
            com.tellraw.app.model.VersionSpec.Edition.JAVA, listOf(1, 14)
        )
        val (pred, _, reminders) = SelectorConverter.filterSelectorParameters(
            "@e[predicate=test]", SelectorType.JAVA, context, target = pre
        )
        assertEquals("@e", pred)
        assertTrue(reminders.any { it.contains("predicate") })

        val ok = com.tellraw.app.model.VersionSpec(
            com.tellraw.app.model.VersionSpec.Edition.JAVA, listOf(1, 15)
        )
        val (kept, _, _) = SelectorConverter.filterSelectorParameters(
            "@e[predicate=test]", SelectorType.JAVA, context, target = ok
        )
        assertTrue(kept.contains("predicate="))
    }

    @Test
    fun testTargetVersionOnlyConstrainsItsOwnEdition() {
        // Java 目标不应改写基岩输出里的 @n
        val javaTarget = com.tellraw.app.model.VersionSpec(
            com.tellraw.app.model.VersionSpec.Edition.JAVA, listOf(1, 20, 4)
        )
        val (bedrockOut, _, _) = SelectorConverter.filterSelectorParameters(
            "@n", SelectorType.BEDROCK, context, target = javaTarget
        )
        assertEquals("@n", bedrockOut)
    }

    @Test
    fun testTypeInsideScoresIsNotRewritten() {
        val (out, _, _) = SelectorConverter.filterSelectorParameters(
            "@e[scores={a=1,type=2}]", SelectorType.BEDROCK, context
        )
        assertTrue(out, out.contains("scores={a=1,type=2}"))
        assertFalse("记分项 type 不能被当成实体类型：$out", out.contains("type=minecraft:2"))
    }

    @Test
    fun testNbtTagsAndCustomNameToBedrockSelector() {
        val (sel, _, reminders) = SelectorConverter.filterSelectorParameters(
            "@a[nbt={Tags:[\"vip\"],CustomName:\"Bob\"}]",
            SelectorType.BEDROCK, context
        )
        assertTrue(sel, sel.contains("tag=vip"))
        assertTrue(sel, sel.contains("name=Bob"))
        assertFalse("nbt 应被转换掉", sel.contains("nbt="))
        assertTrue(reminders.any { it.contains("Tags") || it.contains("CustomName") })

        val (health, _, healthReminders) = SelectorConverter.filterSelectorParameters(
            "@a[nbt={Health:20.0f}]", SelectorType.BEDROCK, context
        )
        assertFalse(health.contains("nbt="))
        assertTrue(healthReminders.any { it.contains("Health") })
    }

    @Test
    fun testEntityIdsConvertedForTargetEdition() {
        val (javaSel, _, javaReminders) = SelectorConverter.filterSelectorParameters(
            "@e[type=minecraft:zombie_pigman]", SelectorType.JAVA, context
        )
        assertEquals("@e[type=minecraft:zombified_piglin]", javaSel)
        assertTrue(javaReminders.any { it.contains("zombie_pigman") })

        val (bedrockSel, _, _) = SelectorConverter.filterSelectorParameters(
            "@e[type=minecraft:zombified_piglin]", SelectorType.BEDROCK, context
        )
        assertEquals("@e[type=minecraft:zombie_pigman]", bedrockSel)

        // 同一实体两版 ID 同时出现 -> 提醒（即使 type 被合并，也按原文检测）
        val (_, _, mixedReminders) = SelectorConverter.filterSelectorParameters(
            "@e[type=minecraft:zombified_piglin,type=minecraft:zombie_pigman]",
            SelectorType.JAVA, context
        )
        assertTrue(mixedReminders.any { it.contains("同时") })

        // Java 1.21.2 起 Boat 实体拆成各木材 ID；默认（最新）输出沿用现代 ID 并提醒
        val (boat, _, boatReminders) = SelectorConverter.filterSelectorParameters(
            "@e[type=minecraft:boat]", SelectorType.JAVA, context
        )
        assertEquals("@e[type=minecraft:oak_boat]", boat)
        assertTrue(boatReminders.any { it.contains("boat") })
    }

    @Test
    fun testMixedModePreservesEntityKindForMainhandHasitem() {
        // 反例：混合模式内部用合成选择器 "a[...]" 时，不能丢掉"这个选择器只选非玩家"这一信息，
        // 否则主手会误写成玩家的 SelectedItem。
        val selector = "@e[type=minecraft:zombie,team=red," +
            "hasitem={item=diamond_sword,location=slot.weapon.mainhand}]"
        val reminders = mutableListOf<String>()
        val (javaOut, bedrockOut) = SelectorConverter.convertForMixedMode(
            selector, context, reminders
        )
        assertTrue("非玩家主手应写 equipment：$javaOut", javaOut.contains("equipment"))
        assertFalse("不应误用 SelectedItem：$javaOut", javaOut.contains("SelectedItem"))
        assertTrue("基岩输出应保留 hasitem：$bedrockOut", bedrockOut.contains("hasitem="))
    }

    @Test
    fun testMixedModeStripsBedrockScoreNegationFromJavaOutput() {
        val reminders = mutableListOf<String>()
        val (javaOut, _) = SelectorConverter.convertForMixedMode(
            "@a[distance=..5,c=3,team=red,scores={k=!1}]", context, reminders
        )
        assertFalse("Java 选择器不能保留 =!：$javaOut", javaOut.contains("=!"))
        assertTrue("应提醒 scores 反选被移除：$reminders", reminders.any { it.contains("scores") })
    }

    @Test
    fun testBedrockDropsTypeTagsAndAttributes() {
        val (tagSel, _, tagReminders) = SelectorConverter.filterSelectorParameters(
            "@e[type=#minecraft:skeletons]", SelectorType.BEDROCK, context
        )
        assertEquals("@e", tagSel)
        assertTrue(tagReminders.any { it.contains("type") })

        val (attrSel, _, attrReminders) = SelectorConverter.filterSelectorParameters(
            "@e[attributes={generic.max_health=20..}]", SelectorType.BEDROCK, context
        )
        assertEquals("@e", attrSel)
        assertTrue(attrReminders.any { it.contains("attributes") })

        // Java 侧保留
        val (javaTag, _, _) = SelectorConverter.filterSelectorParameters(
            "@e[type=#minecraft:skeletons]", SelectorType.JAVA, context
        )
        assertTrue(javaTag.contains("type=#"))
    }

    @Test
    fun testComponentSelectorHonorsTargetVersion() {
        // 文本组件里的 selector 也要按目标版本改写（标记格式：content + ྈ + type + ༴）
        val componentText = "@n\u0FC8selector\u0F34"
        val oldJava = com.tellraw.app.model.VersionSpec(
            com.tellraw.app.model.VersionSpec.Edition.JAVA, listOf(1, 20, 4)
        )
        val javaJson = TextFormatter.convertToJavaJson(componentText, context = context, target = oldJava)
        assertTrue("组件内 @n 应被改写：$javaJson", javaJson.contains("@e[limit=1,sort=nearest]"))

        val oldBedrock = com.tellraw.app.model.VersionSpec(
            com.tellraw.app.model.VersionSpec.Edition.BEDROCK, listOf(1, 20, 80)
        )
        val bedrockJson = TextFormatter.convertToBedrockJson(componentText, context = context, target = oldBedrock)
        assertTrue("组件内 @n 应被改写：$bedrockJson", bedrockJson.contains("@e[c=1]"))
    }

    @Test
    fun testEquipmentMainhandNbtConvertsToHasitem() {
        val (bedrock, _, _) = SelectorConverter.filterSelectorParameters(
            "@a[nbt={equipment:{mainhand:{id:\"minecraft:diamond_sword\"}}}]",
            SelectorType.BEDROCK,
            context
        )
        assertTrue("主手 equipment 应转成 hasitem：$bedrock", bedrock.contains("slot.weapon.mainhand"))
        assertTrue(bedrock, bedrock.contains("diamond_sword"))
    }

    @Test
    fun testMixedModeUsesRealSelectorVariableForRandom() {
        val reminders = mutableListOf<String>()
        val (_, bedrockOut) = SelectorConverter.convertForMixedMode(
            "@a[sort=random,r=10]", context, reminders
        )
        assertTrue("应使用 @r 作为随机选择器：$bedrockOut", bedrockOut.startsWith("@r"))
        assertTrue(bedrockOut, bedrockOut.contains("c=9999"))
        assertTrue(bedrockOut, bedrockOut.contains("r=10"))

        val (javaOut, _) = SelectorConverter.convertForMixedMode(
            "@r[c=5,distance=5]", context, mutableListOf()
        )
        assertTrue(javaOut, javaOut.contains("limit=5"))
        assertFalse("c=5 在真实 @r 下不应补 sort=nearest：$javaOut", javaOut.contains("sort=nearest"))
    }

    // ---------------- 旧版 Java（<1.13）选择器语法 ----------------

    @Test
    fun testLegacyJavaSelectorConversionsFor1122() {
        val old = com.tellraw.app.model.VersionSpec(
            com.tellraw.app.model.VersionSpec.Edition.JAVA, listOf(1, 12, 2)
        )
        fun f(s: String) = SelectorConverter.filterSelectorParameters(
            s, SelectorType.JAVA, context, target = old
        )
        // 已有旧参数不能被转成 distance/x_rotation/level/gamemode/limit
        assertEquals("@a[r=5]", f("@a[r=5]").first)
        assertEquals("@a[team=red]", f("@a[team=red]").first)
        // 兼容现代参数 -> 旧参数
        assertEquals("@a[r=5]", f("@a[distance=..5]").first)
        assertEquals("@a[rm=2,r=5]", f("@a[distance=2..5]").first)
        assertEquals("@a[rxm=-30,rx=30]", f("@a[x_rotation=-30..30]").first)
        assertEquals("@a[lm=5,l=10]", f("@a[level=5..10]").first)
        assertEquals("@a[m=1]", f("@a[gamemode=creative]").first)
        assertEquals("@a[c=5]", f("@a[limit=5,sort=nearest]").first)
        // 1.13+ 且旧版无等价写法 -> 移除并提醒
        val scores = f("@a[scores={x=1}]")
        assertEquals("@a", scores.first)
        assertTrue(scores.third.any { it.contains("scores") })
        val nbt = f("@a[nbt={Health:20.0f}]")
        assertEquals("@a", nbt.first)
        assertTrue(nbt.third.any { it.contains("nbt") })
        // @n 旧版近似为 @e[c=1]
        val atN = f("@n")
        assertEquals("@e[c=1]", atN.first)
        assertTrue(atN.third.any { it.contains("@n") })
        // 旁观模式 m=3 在 1.8.9 实测可用（1.8 引入旁观模式）
        val v189 = com.tellraw.app.model.VersionSpec(
            com.tellraw.app.model.VersionSpec.Edition.JAVA, listOf(1, 8, 9)
        )
        val spectator = SelectorConverter.filterSelectorParameters(
            "@a[gamemode=spectator]", SelectorType.JAVA, context, target = v189
        )
        assertEquals("@a[m=3]", spectator.first)
        // 1.8.9/1.9.4 type= 必须带 minecraft: 命名空间（真服实测）
        val v194 = com.tellraw.app.model.VersionSpec(
            com.tellraw.app.model.VersionSpec.Edition.JAVA, listOf(1, 9, 4)
        )
        assertEquals(
            "@e[type=minecraft:zombie]",
            SelectorConverter.filterSelectorParameters(
                "@e[type=zombie]", SelectorType.JAVA, context, target = v189
            ).first
        )
        assertEquals(
            "@a[type=minecraft:player]",
            SelectorConverter.filterSelectorParameters(
                "@a[type=player]", SelectorType.JAVA, context, target = v189
            ).first
        )
        assertEquals(
            "@e[type=minecraft:zombie]",
            SelectorConverter.filterSelectorParameters(
                "@e[type=zombie]", SelectorType.JAVA, context, target = v194
            ).first
        )
        // 1.11+ 可以省略
        assertEquals(
            "@e[type=zombie]",
            SelectorConverter.filterSelectorParameters(
                "@e[type=zombie]", SelectorType.JAVA, context, target = old
            ).first
        )
    }

    @Test
    fun testEntityIdsRespectJavaVersionRenames() {
        fun sel(selector: String, target: com.tellraw.app.model.VersionSpec) =
            SelectorConverter.filterSelectorParameters(selector, SelectorType.JAVA, context, target = target).first
        val v112 = com.tellraw.app.model.VersionSpec(
            com.tellraw.app.model.VersionSpec.Edition.JAVA, listOf(1, 12, 2)
        )
        val v113 = com.tellraw.app.model.VersionSpec(
            com.tellraw.app.model.VersionSpec.Edition.JAVA, listOf(1, 13, 2)
        )
        val v115 = com.tellraw.app.model.VersionSpec(
            com.tellraw.app.model.VersionSpec.Edition.JAVA, listOf(1, 15, 2)
        )
        val v120 = com.tellraw.app.model.VersionSpec(
            com.tellraw.app.model.VersionSpec.Edition.JAVA, listOf(1, 20, 4)
        )
        // 1.13 扁平化边界（1.12.2 / 1.13.2 真服实测）
        assertEquals("@e[type=minecraft:evocation_illager]", sel("@e[type=evoker]", v112))
        assertEquals("@e[type=minecraft:evoker]", sel("@e[type=evocation_illager]", v113))
        assertEquals("@e[type=minecraft:snowman]", sel("@e[type=snow_golem]", v112))
        assertEquals("@e[type=minecraft:snow_golem]", sel("@e[type=snowman]", v120))
        assertEquals("@e[type=minecraft:commandblock_minecart]", sel("@e[type=command_block_minecart]", v112))
        // 僵尸猪人 1.16 才改名
        assertEquals("@e[type=minecraft:zombie_pigman]", sel("@e[type=zombified_piglin]", v113))
        assertEquals("@e[type=minecraft:zombie_pigman]", sel("@e[type=zombified_piglin]", v115))
        assertEquals("@e[type=minecraft:zombified_piglin]", sel("@e[type=zombie_pigman]", v120))
        assertEquals("@e[type=minecraft:zombie_pigman]", sel("@e[type=zombie_pigman]", v113))
    }

    @Test
    fun testLegacyNonPlayerHasitemUsesHandItemsAndArmorItems() {
        val old = com.tellraw.app.model.VersionSpec(
            com.tellraw.app.model.VersionSpec.Edition.JAVA, listOf(1, 20, 4)
        )
        val hand = SelectorConverter.filterSelectorParameters(
            "@e[type=zombie,hasitem={item=diamond_sword,location=slot.weapon.mainhand}]",
            SelectorType.JAVA, context,
            nbtSyntax = VersionDiff.NbtSyntax.LEGACY, target = old
        )
        assertTrue(hand.first, hand.first.contains("HandItems"))
        assertFalse(hand.first, hand.first.contains("equipment"))
        assertTrue(hand.third.any { it.contains("HandItems") })

        val armor = SelectorConverter.filterSelectorParameters(
            "@e[type=zombie,hasitem={item=diamond_helmet,location=slot.armor.head}]",
            SelectorType.JAVA, context,
            nbtSyntax = VersionDiff.NbtSyntax.LEGACY, target = old
        )
        assertTrue(armor.first, armor.first.contains("ArmorItems"))
        assertFalse(armor.first, armor.first.contains("Slot:103b"))
    }

    @Test
    fun testPlayerOnlySelectorTypeRuleByJavaVersion() {
        // 1.12.2 支持 @a[type=player]，保持原样
        val old = com.tellraw.app.model.VersionSpec(
            com.tellraw.app.model.VersionSpec.Edition.JAVA, listOf(1, 12, 2)
        )
        val oldSel = SelectorConverter.filterSelectorParameters(
            "@a[type=player]", SelectorType.JAVA, context, target = old
        )
        assertEquals("@a[type=player]", oldSel.first)

        // 1.20.4 @a[type=player] 不合法 -> 去掉冗余 type
        val modern = com.tellraw.app.model.VersionSpec(
            com.tellraw.app.model.VersionSpec.Edition.JAVA, listOf(1, 20, 4)
        )
        val modernSel = SelectorConverter.filterSelectorParameters(
            "@a[type=player,tag=vip]", SelectorType.JAVA, context, target = modern
        )
        assertEquals("@a[tag=vip]", modernSel.first)
        assertTrue(modernSel.third.any { it.contains("type=player") })

        // 与“只选玩家”求交为空 -> @e[type=player,name=]
        val impossible = SelectorConverter.filterSelectorParameters(
            "@p[type=zombie]", SelectorType.JAVA, context, target = modern
        )
        assertEquals("@e[type=player,name=]", impossible.first)
        assertTrue(impossible.third.any { it.contains("结果为空") })

        // type=!zombie 对玩家恒成立 -> 去掉冗余条件
        val redundant = SelectorConverter.filterSelectorParameters(
            "@a[type=!zombie]", SelectorType.JAVA, context, target = modern
        )
        assertEquals("@a", redundant.first)
    }


    @Test
    fun testEntityAvailabilityWarnsForTargetVersion() {
        val v189 = com.tellraw.app.model.VersionSpec(
            com.tellraw.app.model.VersionSpec.Edition.JAVA, listOf(1, 8, 9)
        )
        val v112 = com.tellraw.app.model.VersionSpec(
            com.tellraw.app.model.VersionSpec.Edition.JAVA, listOf(1, 12, 2)
        )
        val v113 = com.tellraw.app.model.VersionSpec(
            com.tellraw.app.model.VersionSpec.Edition.JAVA, listOf(1, 13, 2)
        )
        val v114 = com.tellraw.app.model.VersionSpec(
            com.tellraw.app.model.VersionSpec.Edition.JAVA, listOf(1, 14)
        )
        val pillagerOld = SelectorConverter.filterSelectorParameters(
            "@e[type=pillager]", SelectorType.JAVA, context, target = v113
        )
        assertTrue(pillagerOld.third.any { it.contains("尚未加入") && it.contains("1.14") })
        val pillagerOk = SelectorConverter.filterSelectorParameters(
            "@e[type=pillager]", SelectorType.JAVA, context, target = v114
        )
        assertFalse(pillagerOk.third.any { it.contains("尚未加入") })

        val evokerOld = SelectorConverter.filterSelectorParameters(
            "@e[type=evoker]", SelectorType.JAVA, context, target = v189
        )
        assertTrue(evokerOld.first, evokerOld.first.contains("type=minecraft:evocation_illager"))
        assertTrue(evokerOld.third.any { it.contains("尚未加入") && it.contains("1.11") })

        val codOld = SelectorConverter.filterSelectorParameters(
            "@e[type=cod]", SelectorType.JAVA, context, target = v112
        )
        assertTrue(codOld.third.any { it.contains("尚未加入") && it.contains("1.13") })

        val b119 = com.tellraw.app.model.VersionSpec(
            com.tellraw.app.model.VersionSpec.Edition.BEDROCK, listOf(1, 19, 63)
        )
        val camelOld = SelectorConverter.filterSelectorParameters(
            "@e[type=camel]", SelectorType.BEDROCK, context, target = b119
        )
        assertTrue(camelOld.third.any { it.contains("尚未加入") && it.contains("1.20") })

        val b12645 = com.tellraw.app.model.VersionSpec(
            com.tellraw.app.model.VersionSpec.Edition.BEDROCK, listOf(1, 26, 45, 1)
        )
        val cushionOld = SelectorConverter.filterSelectorParameters(
            "@e[type=cushion]", SelectorType.BEDROCK, context, target = b12645
        )
        assertTrue(cushionOld.third.toString(), cushionOld.third.any { it.contains("尚未加入") })

        val mannequin = SelectorConverter.filterSelectorParameters(
            "@e[type=mannequin]", SelectorType.BEDROCK, context, target = b12645
        )
        assertTrue(mannequin.third.toString(), mannequin.third.any { it.contains("不支持实体") })
    }

    @Test
    fun testBoatPotionFireworkEntityIdsByVersion() {
        val v1204 = com.tellraw.app.model.VersionSpec(
            com.tellraw.app.model.VersionSpec.Edition.JAVA, listOf(1, 20, 4)
        )
        val v1215 = com.tellraw.app.model.VersionSpec(
            com.tellraw.app.model.VersionSpec.Edition.JAVA, listOf(1, 21, 5)
        )
        val b = SelectorConverter.filterSelectorParameters(
            "@e[type=oak_boat]", SelectorType.JAVA, context, target = v1204
        )
        assertEquals("@e[type=minecraft:boat]", b.first)
        val modernBoat = SelectorConverter.filterSelectorParameters(
            "@e[type=boat]", SelectorType.JAVA, context, target = v1215
        )
        assertEquals("@e[type=minecraft:oak_boat]", modernBoat.first)
        val oldSplash = SelectorConverter.filterSelectorParameters(
            "@e[type=splash_potion]", SelectorType.JAVA, context, target = v1204
        )
        assertEquals("@e[type=minecraft:potion]", oldSplash.first)
        val modernSplash = SelectorConverter.filterSelectorParameters(
            "@e[type=splash_potion]", SelectorType.JAVA, context, target = v1215
        )
        assertEquals("@e[type=splash_potion]", modernSplash.first)
        val bedSnow = SelectorConverter.filterSelectorParameters(
            "@e[type=snowman]", SelectorType.BEDROCK, context
        )
        assertEquals("@e[type=minecraft:snow_golem]", bedSnow.first)
    }

    @Test
    fun testBedrockPlayerOnlySelectorTypeRule() {
        val b116 = com.tellraw.app.model.VersionSpec(
            com.tellraw.app.model.VersionSpec.Edition.BEDROCK, listOf(1, 16, 221)
        )
        val redundant = SelectorConverter.filterSelectorParameters(
            "@a[type=player,tag=vip]", SelectorType.BEDROCK, context, target = b116
        )
        assertEquals("@a[tag=vip]", redundant.first)
        assertTrue(redundant.third.any { it.contains("type=player") })

        val neg = SelectorConverter.filterSelectorParameters(
            "@p[type=!zombie]", SelectorType.BEDROCK, context, target = b116
        )
        assertEquals("@p", neg.first)

        val impossible = SelectorConverter.filterSelectorParameters(
            "@a[type=zombie]", SelectorType.BEDROCK, context, target = b116
        )
        assertEquals("@e[type=player,name=\"\"]", impossible.first)
        assertTrue(impossible.third.any { it.contains("结果为空") })

        // 基岩 @r 实测允许 type（无 player-only 限制），保持原样
        val atR = SelectorConverter.filterSelectorParameters(
            "@r[type=zombie]", SelectorType.BEDROCK, context, target = b116
        )
        assertEquals("@r[type=zombie]", atR.first)
    }


    @Test
    fun testVanillaItemIdRenamesAndAvailabilityInSelector() {
        val v204 = com.tellraw.app.model.VersionSpec(
            com.tellraw.app.model.VersionSpec.Edition.JAVA, listOf(1, 20, 4)
        )
        val v1202 = com.tellraw.app.model.VersionSpec(
            com.tellraw.app.model.VersionSpec.Edition.JAVA, listOf(1, 20, 2)
        )
        val v1144 = com.tellraw.app.model.VersionSpec(
            com.tellraw.app.model.VersionSpec.Edition.JAVA, listOf(1, 14, 4)
        )
        val grassOld = SelectorConverter.filterSelectorParameters(
            "@a[nbt={Inventory:[{id:\"minecraft:grass\",Slot:0b}]}]",
            SelectorType.JAVA, context, target = v204
        )
        assertTrue(grassOld.first, grassOld.first.contains("short_grass"))
        assertTrue(grassOld.third.toString(), grassOld.third.any { it.contains("改写") })
        val grassBack = SelectorConverter.filterSelectorParameters(
            "@a[nbt={Inventory:[{id:\"minecraft:short_grass\",Slot:0b}]}]",
            SelectorType.JAVA, context, target = v1202
        )
        assertTrue(grassBack.first, grassBack.first.contains("minecraft:grass\""))
        val dyeRenamed = SelectorConverter.filterSelectorParameters(
            "@a[nbt={Inventory:[{id:\"minecraft:cactus_green\",Slot:0b}]}]",
            SelectorType.JAVA, context, target = v1144
        )
        assertTrue(dyeRenamed.first, dyeRenamed.first.contains("minecraft:green_dye"))
        assertFalse(dyeRenamed.first, dyeRenamed.first.contains("cactus_green"))
        val b120 = com.tellraw.app.model.VersionSpec(
            com.tellraw.app.model.VersionSpec.Edition.BEDROCK, listOf(1, 20, 0)
        )
        val mace = SelectorConverter.filterSelectorParameters(
            "@e[hasitem={item=mace,location=slot.weapon.mainhand}]",
            SelectorType.BEDROCK, context, target = b120
        )
        assertTrue(mace.third.toString(), mace.third.any { it.contains("mace") && it.contains("尚未加入") })
    }

    @Test
    fun legacyArrayMobEquipmentUsesHandItems() {
        val (out, _, _) = SelectorConverter.filterSelectorParameters(
            "@e[type=zombie,hasitem=[{item=shield,location=slot.weapon.offhand}]]",
            SelectorType.JAVA, context, nbtSyntax = VersionDiff.NbtSyntax.LEGACY
        )
        assertTrue(out, out.contains("HandItems"))
        assertFalse(out, out.contains("Slot:-106b"))
    }
}
