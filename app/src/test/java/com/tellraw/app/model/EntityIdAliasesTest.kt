package com.tellraw.app.model

import org.junit.Assert.*
import org.junit.Test

class EntityIdAliasesTest {

    @Test
    fun bothEditionIdsMapToSameCanonical() {
        assertEquals("minecraft:zombified_piglin", EntityIdAliases.canonical("minecraft:zombie_pigman"))
        assertEquals("minecraft:zombified_piglin", EntityIdAliases.canonical("zombified_piglin"))
        assertEquals("minecraft:evoker", EntityIdAliases.canonical("minecraft:evocation_illager"))
        assertEquals("minecraft:villager", EntityIdAliases.canonical("minecraft:villager_v2"))
        assertEquals("minecraft:zombie", EntityIdAliases.canonical("minecraft:zombie"))
    }

    @Test
    fun javaVariantsInSameGroupDoNotCollapseToFirst() {
        assertEquals("minecraft:oak_boat", EntityIdAliases.canonical("minecraft:oak_boat"))
        assertEquals("minecraft:spruce_boat", EntityIdAliases.canonical("minecraft:spruce_boat"))
        assertEquals("minecraft:spruce_chest_boat", EntityIdAliases.canonical("spruce_chest_boat"))
    }

    @Test
    fun conversionForTargetEdition() {
        assertEquals("minecraft:zombified_piglin", EntityIdAliases.toJava("minecraft:zombie_pigman"))
        assertEquals("minecraft:zombie_pigman", EntityIdAliases.toBedrock("minecraft:zombified_piglin"))
        assertEquals("minecraft:evoker", EntityIdAliases.toJava("minecraft:evocation_illager"))
        assertEquals("minecraft:evocation_illager", EntityIdAliases.toBedrock("minecraft:evoker"))
        assertEquals("minecraft:villager", EntityIdAliases.toJava("minecraft:villager_v2"))
        // 基岩当前写法优先；旧 ID 也能识别并升级
        assertEquals("minecraft:vindicator", EntityIdAliases.toBedrock("minecraft:vindication_illager"))
        assertEquals(
            "minecraft:eye_of_ender_signal",
            EntityIdAliases.toBedrock("minecraft:eye_of_ender")
        )
        // 基岩统一的 boat 无法用单一 Java ID 表达
        assertNull(EntityIdAliases.toJava("minecraft:boat"))
        assertEquals("minecraft:boat", EntityIdAliases.toBedrock("minecraft:spruce_boat"))
        // 未知 ID / 无需改写时保留用户写法
        assertEquals("minecraft:unknown_mob", EntityIdAliases.toJava("minecraft:unknown_mob"))
        assertEquals("player", EntityIdAliases.toJava("player"))
        assertEquals("player", EntityIdAliases.toBedrock("player"))
        assertEquals("zombie", EntityIdAliases.toJava("zombie"))
    }

    @Test
    fun javaEntityIdsRespectVersionRenames() {
        val v112 = VersionSpec(VersionSpec.Edition.JAVA, listOf(1, 12, 2))
        val v113 = VersionSpec(VersionSpec.Edition.JAVA, listOf(1, 13, 2))
        val v115 = VersionSpec(VersionSpec.Edition.JAVA, listOf(1, 15, 2))
        val v120 = VersionSpec(VersionSpec.Edition.JAVA, listOf(1, 20, 4))

        // 1.13 扁平化：1.12.2 只认旧 ID，1.13+ 只认新 ID（已在真实服务端验证）
        assertEquals("minecraft:evocation_illager", EntityIdAliases.toJavaForVersion("minecraft:evoker", v112))
        assertEquals("minecraft:evoker", EntityIdAliases.toJavaForVersion("minecraft:evocation_illager", v113))
        assertEquals("minecraft:vindication_illager", EntityIdAliases.toJavaForVersion("minecraft:vindicator", v112))
        assertEquals("minecraft:illusion_illager", EntityIdAliases.toJavaForVersion("minecraft:illusioner", v112))
        assertEquals("minecraft:snowman", EntityIdAliases.toJavaForVersion("minecraft:snow_golem", v112))
        assertEquals("minecraft:snow_golem", EntityIdAliases.toJavaForVersion("minecraft:snowman", v120))
        assertEquals("minecraft:villager_golem", EntityIdAliases.toJavaForVersion("minecraft:iron_golem", v112))
        assertEquals("minecraft:ender_crystal", EntityIdAliases.toJavaForVersion("minecraft:end_crystal", v112))
        assertEquals("minecraft:eye_of_ender_signal", EntityIdAliases.toJavaForVersion("minecraft:eye_of_ender", v112))
        assertEquals("minecraft:xp_bottle", EntityIdAliases.toJavaForVersion("minecraft:experience_bottle", v112))
        assertEquals("minecraft:xp_orb", EntityIdAliases.toJavaForVersion("minecraft:experience_orb", v112))
        assertEquals("minecraft:commandblock_minecart", EntityIdAliases.toJavaForVersion("minecraft:command_block_minecart", v112))

        // 僵尸猪人改名是 1.16：1.13.2/1.15.2 仍用 zombie_pigman
        assertEquals("minecraft:zombie_pigman", EntityIdAliases.toJavaForVersion("minecraft:zombified_piglin", v113))
        assertEquals("minecraft:zombie_pigman", EntityIdAliases.toJavaForVersion("minecraft:zombified_piglin", v115))
        assertEquals("minecraft:zombie_pigman", EntityIdAliases.toJavaForVersion("minecraft:zombie_pigman", v113))
        assertEquals("minecraft:zombified_piglin", EntityIdAliases.toJavaForVersion("minecraft:zombie_pigman", v120))
        assertEquals("minecraft:zombie_pigman", EntityIdAliases.toJavaForVersion("minecraft:zombified_piglin", v112))

        // 1.8.9/1.9.4 的 type= 必须带命名空间（真服实测），1.11+ 可省略
        val v189 = VersionSpec(VersionSpec.Edition.JAVA, listOf(1, 8, 9))
        val v194 = VersionSpec(VersionSpec.Edition.JAVA, listOf(1, 9, 4))
        val v111 = VersionSpec(VersionSpec.Edition.JAVA, listOf(1, 11, 2))
        assertEquals("minecraft:zombie", EntityIdAliases.toJavaForVersion("zombie", v189))
        assertEquals("minecraft:player", EntityIdAliases.toJavaForVersion("player", v189))
        assertEquals("minecraft:zombie", EntityIdAliases.toJavaForVersion("zombie", v194))
        assertEquals("zombie", EntityIdAliases.toJavaForVersion("zombie", v111))
        assertEquals("zombie", EntityIdAliases.toJavaForVersion("zombie", v112))

        // 船/potion 实体 ID 的版本边界（1.21.2 / 1.21.5）
        val v204 = VersionSpec(VersionSpec.Edition.JAVA, listOf(1, 20, 4))
        val v215 = VersionSpec(VersionSpec.Edition.JAVA, listOf(1, 21, 5))
        assertEquals("minecraft:boat", EntityIdAliases.toJavaForVersion("minecraft:oak_boat", v204))
        assertEquals("minecraft:oak_boat", EntityIdAliases.toJavaForVersion("boat", v215))
        assertEquals("minecraft:chest_boat", EntityIdAliases.toJavaForVersion("minecraft:chest_boat", v204))
        assertEquals("minecraft:oak_chest_boat", EntityIdAliases.toJavaForVersion("minecraft:chest_boat", v215))
        assertEquals("minecraft:potion", EntityIdAliases.toJavaForVersion("minecraft:splash_potion", v204))
        assertEquals("splash_potion", EntityIdAliases.toJavaForVersion("splash_potion", v215))
        assertEquals("minecraft:splash_potion", EntityIdAliases.toJavaForVersion("potion", v215))
        assertEquals("minecraft:firework_rocket", EntityIdAliases.toJavaForVersion("fireworks_rocket", v113))
        assertEquals("minecraft:fireworks_rocket", EntityIdAliases.toJavaForVersion("firework_rocket", v112))
    }

    @Test
    fun bedrockAliasesNormalizeLegacyJavaNames() {
        assertEquals("minecraft:snow_golem", EntityIdAliases.toBedrock("minecraft:snowman"))
        assertEquals("minecraft:iron_golem", EntityIdAliases.toBedrock("minecraft:villager_golem"))
        assertEquals("minecraft:fireworks_rocket", EntityIdAliases.toBedrock("minecraft:firework_rocket"))
        assertEquals("minecraft:tropicalfish", EntityIdAliases.toBedrock("minecraft:tropical_fish"))
    }

    @Test
    fun mixedEditionIdsWarn() {
        assertNull(EntityIdAliases.detectMixedEditionIds("@e[type=minecraft:zombified_piglin]"))
        assertNull(EntityIdAliases.detectMixedEditionIds("@e[type=minecraft:zombie]"))
        val warning = EntityIdAliases.detectMixedEditionIds(
            "@e[type=minecraft:zombified_piglin,type=minecraft:zombie_pigman]"
        )
        assertNotNull(warning)
        assertTrue(warning!!.contains("zombified_piglin"))
        assertTrue(warning.contains("zombie_pigman"))
        // 反选也算
        assertNotNull(
            EntityIdAliases.detectMixedEditionIds("@e[type=!minecraft:evoker,type=minecraft:evocation_illager]")
        )
        // scores 内部的 type= 不是实体类型，不能误报
        assertNull(EntityIdAliases.detectMixedEditionIds("@e[scores={a=1,type=2}]"))
    }

    @Test
    fun counterpartForPicker() {
        assertEquals("minecraft:zombie_pigman", EntityIdAliases.counterpart("minecraft:zombified_piglin"))
        assertEquals("minecraft:zombified_piglin", EntityIdAliases.counterpart("minecraft:zombie_pigman"))
        assertNull(EntityIdAliases.counterpart("minecraft:zombie"))
    }

    @Test
    fun registryAndFamiliesRecognizeAliases() {
        assertEquals("僵尸猪灵", EntityRegistry.displayName("minecraft:zombie_pigman"))
        assertEquals(EntityRegistry.Category.HOSTILE, EntityRegistry.categoryOf("minecraft:zombie_pigman"))
        assertTrue(EntityFamilies.familiesOf("minecraft:zombie_pigman").isNotEmpty())
    }

    @Test
    fun sameEditionRenamePairsAreNotMixedEditionWarnings() {
        assertNull(EntityIdAliases.detectMixedEditionIds("@e[type=minecraft:snowman,type=minecraft:snow_golem]"))
        assertNull(EntityIdAliases.detectMixedEditionIds("@e[type=minecraft:villager,type=minecraft:villager_v2]"))
    }


    @Test
    fun splashPotionIsModernJavaIdNotLegacyPotion() {
        assertEquals("minecraft:splash_potion", EntityIdAliases.canonical("minecraft:splash_potion"))
        assertEquals("minecraft:splash_potion", EntityIdAliases.toJava("minecraft:splash_potion"))
        assertEquals("minecraft:splash_potion", EntityIdAliases.toBedrock("minecraft:splash_potion"))
    }
}
