package com.tellraw.app.util

import com.tellraw.app.model.FeatureGate
import com.tellraw.app.model.VersionSpec

/** Java 1.16 前不支持 #RRGGBB 文本颜色；需要降级为最接近的旧版具名颜色。 */
object JavaColorCompat {
    private val LEGACY_RGB: List<Pair<String, Int>> = listOf(
        "black" to 0x000000, "dark_blue" to 0x0000AA, "dark_green" to 0x00AA00,
        "dark_aqua" to 0x00AAAA, "dark_red" to 0xAA0000, "dark_purple" to 0xAA00AA,
        "gold" to 0xFFAA00, "gray" to 0xAAAAAA, "dark_gray" to 0x555555,
        "blue" to 0x5555FF, "green" to 0x55FF55, "aqua" to 0x55FFFF,
        "red" to 0xFF5555, "light_purple" to 0xFF55FF, "yellow" to 0xFFFF55,
        "white" to 0xFFFFFF
    )

    fun supportsHex(target: VersionSpec?): Boolean {
        if (target == null || target == VersionSpec.LATEST) return true
        if (target.edition != VersionSpec.Edition.JAVA) return true
        return FeatureGate.isAvailable(FeatureGate.Feature.HEX_COLOR, target)
    }

    fun legacyNameForHex(hex: String): String? {
        val s = hex.trim()
        if (!s.startsWith("#") || s.length != 7) return null
        val rgb = s.substring(1).toIntOrNull(16) ?: return null
        val r = (rgb shr 16) and 0xFF
        val g = (rgb shr 8) and 0xFF
        val b = rgb and 0xFF
        return LEGACY_RGB.minByOrNull { (_, v) ->
            val dr = r - ((v shr 16) and 0xFF)
            val dg = g - ((v shr 8) and 0xFF)
            val db = b - (v and 0xFF)
            dr * dr + dg * dg + db * db
        }?.first
    }

    fun sanitizeForJava(
        color: String?,
        target: VersionSpec?,
        warnings: MutableList<String>?
    ): String? {
        if (color == null || supportsHex(target) || !color.startsWith("#")) return color
        val mapped = legacyNameForHex(color)
        if (mapped != null) {
            warnings?.add("目标 Java <1.16 不支持十六进制颜色 $color；已改用最接近的旧版颜色 $mapped")
            return mapped
        }
        warnings?.add("目标 Java <1.16 不支持十六进制颜色 $color（无法解析，已保留）")
        return color
    }
}
