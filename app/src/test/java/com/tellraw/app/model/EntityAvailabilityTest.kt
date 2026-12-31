package com.tellraw.app.model

import org.junit.Assert.*
import org.junit.Test

class EntityAvailabilityTest {

    private fun j(vararg p: Int) = VersionSpec(VersionSpec.Edition.JAVA, p.toList())
    private fun b(vararg p: Int) = VersionSpec(VersionSpec.Edition.BEDROCK, p.toList())

    @Test
    fun javaMinVersionsCoverKnownBoundaries() {
        // 1.11 灾厄村民/卫道士；1.14 掠夺者；1.16 僵尸猪灵；1.19 悦灵；1.21.2 船；1.21.5 药水
        assertEquals("1.11", EntityAvailability.minLabel("minecraft:evocation_illager", EntityAvailability.Edition.JAVA))
        assertEquals("1.14", EntityAvailability.minLabel("minecraft:pillager", EntityAvailability.Edition.JAVA))
        assertEquals("1.16", EntityAvailability.minLabel("minecraft:zombified_piglin", EntityAvailability.Edition.JAVA))
        assertEquals("1.19", EntityAvailability.minLabel("minecraft:allay", EntityAvailability.Edition.JAVA))
        assertEquals("1.21.2", EntityAvailability.minLabel("minecraft:oak_boat", EntityAvailability.Edition.JAVA))
        assertEquals("1.21.5", EntityAvailability.minLabel("minecraft:splash_potion", EntityAvailability.Edition.JAVA))
        assertEquals("26.2", EntityAvailability.minLabel("minecraft:sulfur_cube", EntityAvailability.Edition.JAVA))
        assertEquals("26.3", EntityAvailability.minLabel("minecraft:cushion", EntityAvailability.Edition.JAVA))
        assertEquals("26.4", EntityAvailability.minLabel("minecraft:frostbite", EntityAvailability.Edition.JAVA))
        assertNull("基线实体不应有 min 条目", EntityAvailability.minLabel("minecraft:zombie", EntityAvailability.Edition.JAVA))

        assertNotNull(EntityAvailability.issue("minecraft:pillager", EntityAvailability.Edition.JAVA, j(1, 13, 2)))
        assertNull(EntityAvailability.issue("minecraft:pillager", EntityAvailability.Edition.JAVA, j(1, 14)))
        assertNull(EntityAvailability.issue("minecraft:pillager", EntityAvailability.Edition.JAVA, j(1, 20, 4)))
    }

    @Test
    fun bedrockMinVersionsAndEditionSupport() {
        assertNotNull(EntityAvailability.issue("minecraft:camel", EntityAvailability.Edition.BEDROCK, b(1, 19, 63)))
        assertNull(EntityAvailability.issue("minecraft:camel", EntityAvailability.Edition.BEDROCK, b(1, 20)))
        assertNotNull(EntityAvailability.issue("minecraft:cushion", EntityAvailability.Edition.BEDROCK, b(1, 26, 45)))
        assertNull(EntityAvailability.issue("minecraft:cushion", EntityAvailability.Edition.BEDROCK, b(1, 26, 50)))
        assertNotNull(EntityAvailability.issue("minecraft:sulfur_cube", EntityAvailability.Edition.BEDROCK, b(1, 26, 20)))
        assertNull(EntityAvailability.issue("minecraft:sulfur_cube", EntityAvailability.Edition.BEDROCK, b(1, 26, 30)))

        // Java 有而基岩没有的实体（mannequin）在基岩目标下应明确不支持
        val bedIssue = EntityAvailability.issue("minecraft:mannequin", EntityAvailability.Edition.BEDROCK, b(1, 26, 45))
        assertNotNull(bedIssue)
        assertTrue(bedIssue!!.unsupportedHere)

        val javaIssue = EntityAvailability.issue("minecraft:agent", EntityAvailability.Edition.JAVA, j(1, 20, 4))
        assertNotNull(javaIssue)
        assertTrue(javaIssue!!.unsupportedHere)
    }

    @Test
    fun traderLlamaAndEnderCrystalBoundaries() {
        // trader_llama 在基岩基线（1.14.60.5）前已存在，不应报 1.19.10 才加入
        assertNull(EntityAvailability.minLabel("minecraft:trader_llama", EntityAvailability.Edition.BEDROCK))
        assertNull(EntityAvailability.issue("minecraft:trader_llama", EntityAvailability.Edition.BEDROCK, b(1, 14, 60)))
        // Java 1.8.9 旧 ID ender_crystal 尚未加入（1.9 才有）
        assertNotNull(EntityAvailability.issue("minecraft:ender_crystal", EntityAvailability.Edition.JAVA, j(1, 8, 9)))
        assertNull(EntityAvailability.issue("minecraft:ender_crystal", EntityAvailability.Edition.JAVA, j(1, 9)))
    }
}
