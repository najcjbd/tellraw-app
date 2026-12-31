package com.tellraw.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JavaParticleSchemaTest {

    private fun check(text: String) = JavaParticleSchema.validateText(text)

    @Test
    fun coversAllJava263VanillaParticleIds() {
        assertEquals(128, JavaParticleSchema.TYPES.size)
        assertEquals(JavaParticleSchema.TYPES.size, JavaParticleSchema.PARTICLE_IDS.size)
        assertTrue(JavaParticleSchema.TYPES.containsKey("minecraft:smoke"))
        assertTrue(JavaParticleSchema.TYPES.containsKey("minecraft:trail"))
        assertTrue(JavaParticleSchema.TYPES.containsKey("minecraft:vibration"))
        assertTrue(JavaParticleSchema.TYPES.containsKey("minecraft:geyser"))
        assertTrue(JavaParticleSchema.TYPES.containsKey("minecraft:geyser_base"))
        assertTrue(JavaParticleSchema.TYPES.containsKey("minecraft:tinted_leaves"))
        assertTrue(JavaParticleSchema.TYPES.containsKey("minecraft:sulfur_cube_goo"))
        assertEquals(JavaParticleSchema.ConfigKind.TRAIL, JavaParticleSchema.kindOf("trail"))
        assertEquals(JavaParticleSchema.ConfigKind.BLOCK_STATE, JavaParticleSchema.kindOf("minecraft:block"))
    }

    @Test
    fun trailTargetRequires3dCoordinates() {
        // 26.3 真实服务端实测输出：{duration:20,color:16711680,type:"minecraft:trail",target:[1.0d,2.0d,3.0d]}
        val ok = check("""{type:"minecraft:trail",target:[1.0d,2.0d,3.0d],color:16711680,duration:20}""")
        assertTrue(ok.errors.toString(), ok.ok)
        val shortTarget = check("""{type:"minecraft:trail",target:[1.0d,2.0d],color:1,duration:20}""")
        assertFalse(shortTarget.ok)
        assertTrue(shortTarget.errors.joinToString(), shortTarget.errors.any { it.contains("3 个坐标") })
        val missingTarget = check("""{type:"minecraft:trail",color:1,duration:20}""")
        assertFalse(missingTarget.ok)
        assertTrue(missingTarget.errors.joinToString(), missingTarget.errors.any { it.contains("3D 坐标") })
        val nonNumber = check("""{type:"minecraft:trail",target:[1.0,"x",3.0],color:1,duration:20}""")
        assertFalse(nonNumber.ok)
    }

    @Test
    fun vibrationDestinationRequiresBlockAnd3dPos() {
        val ok = check("""{type:"minecraft:vibration",destination:{type:"block",pos:[1,2,3]},arrival_in_ticks:20}""")
        assertTrue(ok.errors.toString(), ok.ok)
        val shortPos = check("""{type:"minecraft:vibration",destination:{type:"block",pos:[1,2]},arrival_in_ticks:20}""")
        assertFalse(shortPos.ok)
        assertTrue(shortPos.errors.joinToString(), shortPos.errors.any { it.contains("3 个整数坐标") })
        val floatPos = check("""{type:"minecraft:vibration",destination:{type:"block",pos:[1.5,2,3]},arrival_in_ticks:20}""")
        assertFalse(floatPos.ok)
        val wrongType = check("""{type:"minecraft:vibration",destination:{type:"entity",pos:[1,2,3]},arrival_in_ticks:20}""")
        assertFalse(wrongType.ok)
        assertTrue(wrongType.errors.joinToString(), wrongType.errors.any { it.contains("destination.type") })
    }

    @Test
    fun particleConfigSchemasMatchReal263() {
        assertTrue(check("""{type:"minecraft:smoke"}""").ok)
        assertTrue(check("""{type:"minecraft:dust",color:[1.0,0.0,0.0],scale:2.0}""").ok)
        assertFalse(check("""{type:"minecraft:dust",color:[1.0,0.0,0.0],scale:5.0}""").ok)
        assertFalse(check("""{type:"minecraft:dust",color:[1.0,0.0,0.0]}""").ok)
        assertTrue(check("""{type:"minecraft:dust_color_transition",from_color:[1.0,0.0,0.0],to_color:[0.0,0.0,1.0],scale:1.0}""").ok)
        assertTrue(check("""{type:"minecraft:block",block_state:"minecraft:stone"}""").ok)
        assertTrue(check("""{type:"minecraft:block",block_state:{id:"minecraft:stone"}}""").ok)
        assertFalse("26.3 实测 block_state 复合不再接受旧 Name", check("""{type:"minecraft:block",block_state:{Name:"minecraft:stone"}}""").ok)
        assertTrue(check("""{type:"minecraft:item",item:"minecraft:stone"}""").ok)
        assertTrue(check("""{type:"minecraft:item",item:{id:"minecraft:stone",count:1}}""").ok)
        assertTrue(check("""{type:"minecraft:geyser",water_blocks:3}""").ok)
        assertFalse(check("""{type:"minecraft:geyser"}""").ok)
        assertTrue(check("""{type:"minecraft:geyser_base",water_blocks:3,burst_impulse_base:1.0}""").ok)
        assertTrue(check("""{type:"minecraft:sculk_charge",roll:1.5}""").ok)
        assertTrue(check("""{type:"minecraft:shriek",delay:20}""").ok)
        assertTrue(check("""{type:"minecraft:dragon_breath"}""").ok)
        assertTrue(check("""{type:"minecraft:dragon_breath",power:2.0}""").ok)
    }

    @Test
    fun colorParticleTypesRequireArgbOrPackedInt() {
        assertTrue(check("""{type:"minecraft:flash",color:[1.0,0.5,0.25,1.0]}""").ok)
        assertTrue(check("""{type:"minecraft:flash",color:16711680}""").ok)
        assertFalse("26.3 实测 flash 颜色必须是 4 元素", check("""{type:"minecraft:flash",color:[1.0,0.0,0.0]}""").ok)
        assertFalse("entity_effect 必须带 color", check("""{type:"minecraft:entity_effect"}""").ok)
        assertTrue(check("""{type:"minecraft:entity_effect",color:-65536}""").ok)
        assertTrue(check("""{type:"minecraft:tinted_leaves",color:[1.0,0.0,0.0,1.0]}""").ok)
        assertFalse(check("""{type:"minecraft:tinted_leaves"}""").ok)
        assertTrue(check("""{type:"minecraft:effect"}""").ok)
        assertTrue(check("""{type:"minecraft:effect",color:[1.0,0.5,0.25],power:1.5}""").ok)
        assertTrue(check("""{type:"minecraft:instant_effect"}""").ok)
    }

    @Test
    fun unknownAndMalformedParticlesAreRejected() {
        val unknown = check("""{type:"minecraft:not_a_particle"}""")
        assertFalse(unknown.ok)
        assertTrue(unknown.errors.joinToString(), unknown.errors.any { it.contains("未知粒子类型") })
        assertFalse(check("""{color:[1,0,0]}""").ok)
        assertFalse(check("""{type:"minecraft:smoke""" ).ok)
        assertFalse(JavaParticleSchema.validate(SnbtLite.Value.Str("smoke")).ok)
    }
}
