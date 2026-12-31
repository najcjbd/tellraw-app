package com.tellraw.app.model

import org.junit.Assert.*
import org.junit.Test

class VanillaIdAvailabilityTest {

    private fun j(vararg p: Int) = VersionSpec(VersionSpec.Edition.JAVA, p.toList())
    private fun b(vararg p: Int) = VersionSpec(VersionSpec.Edition.BEDROCK, p.toList())
    private fun item() = VanillaIdAvailability.Kind.ITEM
    private fun block() = VanillaIdAvailability.Kind.BLOCK

    @Test
    fun javaVanillaRenamesAndAvailability() {
        // grass_block / grass / short_grass
        assertEquals("minecraft:short_grass",
            VanillaIdAvailability.rewriteForTarget("minecraft:grass", VanillaIdAvailability.Edition.JAVA, item(), j(1, 20, 4)))
        assertEquals("minecraft:grass",
            VanillaIdAvailability.rewriteForTarget("minecraft:short_grass", VanillaIdAvailability.Edition.JAVA, item(), j(1, 20, 2)))
        assertNull(VanillaIdAvailability.rewriteForTarget("minecraft:grass", VanillaIdAvailability.Edition.JAVA, item(), j(1, 20, 2)))
        assertEquals("minecraft:grass",
            VanillaIdAvailability.rewriteForTarget("minecraft:grass_block", VanillaIdAvailability.Edition.JAVA, item(), j(1, 12, 2)))
        assertNull(VanillaIdAvailability.rewriteForTarget("minecraft:grass_block", VanillaIdAvailability.Edition.JAVA, block(), j(1, 13, 2)))
        // 1.13/1.14/1.16/1.21.9 renames
        assertEquals("minecraft:green_dye",
            VanillaIdAvailability.rewriteForTarget("minecraft:cactus_green", VanillaIdAvailability.Edition.JAVA, item(), j(1, 14, 4)))
        assertEquals("minecraft:cactus_green",
            VanillaIdAvailability.rewriteForTarget("minecraft:green_dye", VanillaIdAvailability.Edition.JAVA, item(), j(1, 13, 2)))
        assertEquals("minecraft:oak_sign",
            VanillaIdAvailability.rewriteForTarget("minecraft:sign", VanillaIdAvailability.Edition.JAVA, item(), j(1, 14, 4)))
        assertEquals("minecraft:zombified_piglin_spawn_egg",
            VanillaIdAvailability.rewriteForTarget("minecraft:zombie_pigman_spawn_egg", VanillaIdAvailability.Edition.JAVA, item(), j(1, 16, 5)))
        assertEquals("minecraft:iron_chain",
            VanillaIdAvailability.rewriteForTarget("minecraft:chain", VanillaIdAvailability.Edition.JAVA, block(), j(1, 21, 11)))
        assertEquals("minecraft:chain",
            VanillaIdAvailability.rewriteForTarget("minecraft:iron_chain", VanillaIdAvailability.Edition.JAVA, block(), j(1, 21, 5)))
        // 未加入 / 已移除校验
        assertTrue(VanillaIdAvailability.issue("minecraft:short_grass", VanillaIdAvailability.Edition.JAVA, item(), j(1, 20, 2))!!.notYet)
        assertTrue(VanillaIdAvailability.issue("minecraft:grass", VanillaIdAvailability.Edition.JAVA, item(), j(1, 20, 4))!!.removed)
    }

    @Test
    fun bedrockVanillaAvailability() {
        assertTrue(VanillaIdAvailability.issue("minecraft:mace", VanillaIdAvailability.Edition.BEDROCK, item(), b(1, 20, 0))!!.notYet)
        assertNull(VanillaIdAvailability.issue("minecraft:mace", VanillaIdAvailability.Edition.BEDROCK, item(), b(1, 21, 0)))
        assertNull(VanillaIdAvailability.rewriteForTarget("minecraft:grass", VanillaIdAvailability.Edition.BEDROCK, item(), b(1, 21, 0)))
        // 低于基岩数据基线时不误报
        assertNull(VanillaIdAvailability.issue("minecraft:mace", VanillaIdAvailability.Edition.BEDROCK, item(), b(1, 14, 60)))
    }

    @Test fun java113ItemRenamesAndRenameChains() {
        assertEquals("minecraft:bricks", VanillaIdAvailability.rewriteForTarget(
            "minecraft:brick_block", VanillaIdAvailability.Edition.JAVA, item(), j(1, 13, 2)))
        assertEquals("minecraft:nether_quartz_ore", VanillaIdAvailability.rewriteForTarget(
            "minecraft:quartz_ore", VanillaIdAvailability.Edition.JAVA, item(), j(1, 13, 2)))
        assertEquals("minecraft:lit_redstone_lamp", VanillaIdAvailability.rewriteForTarget(
            "minecraft:redstone_lamp", VanillaIdAvailability.Edition.JAVA, block(), j(1, 12, 2)))
        assertEquals("minecraft:cobblestone_stairs", VanillaIdAvailability.rewriteForTarget(
            "minecraft:stone_stairs", VanillaIdAvailability.Edition.JAVA, block(), j(1, 13, 2)))
        assertEquals("minecraft:tallgrass", VanillaIdAvailability.rewriteForTarget(
            "minecraft:short_grass", VanillaIdAvailability.Edition.JAVA, item(), j(1, 12, 2)))
    }


    @Test fun correctedRenamesAnd263ColoredIds() {
        assertEquals("minecraft:melon_slice", VanillaIdAvailability.rewriteForTarget(
            "minecraft:melon", VanillaIdAvailability.Edition.JAVA, item(), j(1, 13, 2)))
        assertEquals("minecraft:snow_block", VanillaIdAvailability.rewriteForTarget(
            "minecraft:snow", VanillaIdAvailability.Edition.JAVA, block(), j(1, 13, 2)))
        assertEquals("minecraft:oak_fence_gate", VanillaIdAvailability.rewriteForTarget(
            "minecraft:fence_gate", VanillaIdAvailability.Edition.JAVA, block(), j(1, 13, 2)))
        assertEquals("minecraft:spawner", VanillaIdAvailability.rewriteForTarget(
            "minecraft:mob_spawner", VanillaIdAvailability.Edition.JAVA, block(), j(1, 13, 2)))
        // 26.3 的 ColorCollection 是 16 个带颜色 ID，不是虚构的通用 wool_slab/concrete_slab
        assertNull(VanillaIdAvailability.issue("minecraft:white_wool", VanillaIdAvailability.Edition.JAVA, item(), j(26, 2)))
        assertNull(VanillaIdAvailability.issue("minecraft:white_wool", VanillaIdAvailability.Edition.JAVA, item(), j(26, 3)))
        assertTrue(VanillaIdAvailability.issue("minecraft:white_wool_slab", VanillaIdAvailability.Edition.JAVA, item(), j(26, 2))!!.notYet)
        assertNull(VanillaIdAvailability.issue("minecraft:white_wool_slab", VanillaIdAvailability.Edition.JAVA, item(), j(26, 3)))
        assertNull(VanillaIdAvailability.issue("minecraft:wool_slab", VanillaIdAvailability.Edition.JAVA, item(), j(26, 3)))
        // 1.14 blocks 数据缺失版本不再误报 1.14.4
        assertNull(VanillaIdAvailability.issue("minecraft:barrel", VanillaIdAvailability.Edition.JAVA, block(), j(1, 14)))
    }
}
