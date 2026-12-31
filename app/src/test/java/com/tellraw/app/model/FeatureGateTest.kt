package com.tellraw.app.model

import org.junit.Assert.*
import org.junit.Test

class FeatureGateTest {
    private fun v(s: String) = VersionSpec.parse(s)

    @Test fun tellrawAvailability() {
        assertFalse(FeatureGate.isAvailable(FeatureGate.Feature.TELLRAW, v("1.7.1")))
        assertTrue(FeatureGate.isAvailable(FeatureGate.Feature.TELLRAW, v("1.7.2")))
        assertFalse(FeatureGate.isAvailable(FeatureGate.Feature.TELLRAW, v("bedrock:1.8.9")))
        assertTrue(FeatureGate.isAvailable(FeatureGate.Feature.TELLRAW, v("bedrock:1.9.0")))
    }

    @Test fun javaGates() {
        assertFalse(FeatureGate.isAvailable(FeatureGate.Feature.EXECUTE_ITEMS, v("1.20.4")))
        assertTrue(FeatureGate.isAvailable(FeatureGate.Feature.EXECUTE_ITEMS, v("1.20.5")))
        assertFalse(FeatureGate.isAvailable(FeatureGate.Feature.EXECUTE_STOPWATCH, v("1.21.10")))
        assertTrue(FeatureGate.isAvailable(FeatureGate.Feature.EXECUTE_STOPWATCH, v("1.21.11")))
        assertFalse(FeatureGate.isAvailable(FeatureGate.Feature.EXECUTE_SLOTS, v("26.2")))
        assertTrue(FeatureGate.isAvailable(FeatureGate.Feature.EXECUTE_SLOTS, v("26.3")))
        // 旧版 Java 1.8–1.12 已经支持 team 选择器（1.12.2/1.11.2/1.8.9 实测）
        assertTrue(FeatureGate.isAvailable(FeatureGate.Feature.TEAM_PARAM, v("1.8.9")))
        assertTrue(FeatureGate.isAvailable(FeatureGate.Feature.TEAM_PARAM, v("1.12.2")))
        // 十六进制文本颜色 Java 1.16+（1.15.2 实测 #RRGGBB 被忽略）
        assertFalse(FeatureGate.isAvailable(FeatureGate.Feature.HEX_COLOR, v("1.15.2")))
        assertTrue(FeatureGate.isAvailable(FeatureGate.Feature.HEX_COLOR, v("1.16")))
    }

    @Test fun bedrockGates() {
        assertFalse(FeatureGate.isAvailable(FeatureGate.Feature.FAMILY_PARAM, v("bedrock:1.16.99")))
        assertTrue(FeatureGate.isAvailable(FeatureGate.Feature.FAMILY_PARAM, v("bedrock:1.16.100")))
        assertFalse(FeatureGate.isAvailable(FeatureGate.Feature.HAS_PROPERTY_PARAM, v("bedrock:1.20.60")))
        assertTrue(FeatureGate.isAvailable(FeatureGate.Feature.HAS_PROPERTY_PARAM, v("bedrock:1.20.70")))
        assertFalse(FeatureGate.isAvailable(FeatureGate.Feature.HASITEM_PARAM, v("java:1.21.5"))) // 基岩独有
    }

    @Test fun latestMeansAvailable() {
        assertTrue(FeatureGate.isAvailable(FeatureGate.Feature.EXECUTE_SLOTS, null))
        assertTrue(FeatureGate.isAvailable(FeatureGate.Feature.EXECUTE_SLOTS, VersionSpec.LATEST))
    }

    @Test fun removedFeatures() {
        assertFalse(FeatureGate.isRemovedIn(FeatureGate.RemovedFeature.MAP_COLOR, v("26.2")))
        assertTrue(FeatureGate.isRemovedIn(FeatureGate.RemovedFeature.MAP_COLOR, v("26.3")))
        assertTrue(FeatureGate.isRemovedIn(FeatureGate.RemovedFeature.MAP_COLOR, null))          // 最新 -> 已移除
        assertFalse(FeatureGate.isRemovedIn(FeatureGate.RemovedFeature.HURT_BY_TIMESTAMP, v("1.21.11")))
        assertTrue(FeatureGate.isRemovedIn(FeatureGate.RemovedFeature.HURT_BY_TIMESTAMP, v("26.2")))
    }

    @Test fun executeIfFunctionBoundaryIs1202() {
        assertFalse(FeatureGate.isAvailable(FeatureGate.Feature.EXECUTE_IF_FUNCTION, v("1.20.1")))
        assertTrue(FeatureGate.isAvailable(FeatureGate.Feature.EXECUTE_IF_FUNCTION, v("1.20.2")))
    }

}
