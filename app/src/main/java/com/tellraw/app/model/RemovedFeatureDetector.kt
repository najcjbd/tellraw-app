package com.tellraw.app.model

/**
 * 检测用户输入里"最新版已不支持"的写法（V2 弹窗触发依据）。
 * 命中时给出一个"同版本"建议（该写法仍可用的最后一个版本）。
 */
object RemovedFeatureDetector {

    data class Hit(
        val feature: FeatureGate.RemovedFeature,
        val marker: String,
        val suggested: VersionSpec
    )

    private fun spec(vararg p: Int) = VersionSpec(VersionSpec.Edition.JAVA, p.toList())

    /** 只匹配作为键使用的写法（JSON 引号键/SNBT 键），跳过字符串值里的同名文本。 */
    fun detect(text: String): Hit? {
        val found = mutableSetOf<FeatureGate.RemovedFeature>()

        fun classify(key: String, sep: Char) {
            when (key) {
                "map_color" -> if (sep == ':' || sep == '=') found.add(FeatureGate.RemovedFeature.MAP_COLOR)
                "HurtByTimestamp" -> if (sep == ':') found.add(FeatureGate.RemovedFeature.HURT_BY_TIMESTAMP)
                "swing_animation" -> if (sep == ':' || sep == '=') found.add(FeatureGate.RemovedFeature.SWING_ANIMATION)
                "condition" -> if (sep == ':') found.add(FeatureGate.RemovedFeature.PREDICATE_CONDITION_KEY)
            }
        }

        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '"' || c == '\'') {
                val quote = c
                val sb = StringBuilder()
                var j = i + 1
                while (j < text.length) {
                    if (text[j] == '\\' && j + 1 < text.length) {
                        sb.append(text[j + 1])
                        j += 2
                        continue
                    }
                    if (text[j] == quote) break
                    sb.append(text[j])
                    j++
                }
                if (j >= text.length) break
                var k = j + 1
                while (k < text.length && text[k].isWhitespace()) k++
                if (k < text.length && (text[k] == ':' || text[k] == '=')) {
                    classify(sb.toString().trim(), text[k])
                }
                i = j + 1
                continue
            }
            if (c.isLetter() || c == '_') {
                val st = i
                while (i < text.length && (text[i].isLetterOrDigit() || text[i] == '_')) i++
                val key = text.substring(st, i)
                var k = i
                while (k < text.length && text[k].isWhitespace()) k++
                if (k < text.length && (text[k] == ':' || text[k] == '=')) {
                    classify(key, text[k])
                }
                continue
            }
            i++
        }

        return when {
            FeatureGate.RemovedFeature.MAP_COLOR in found ->
                Hit(FeatureGate.RemovedFeature.MAP_COLOR, "map_color", spec(26, 2))
            FeatureGate.RemovedFeature.HURT_BY_TIMESTAMP in found ->
                Hit(FeatureGate.RemovedFeature.HURT_BY_TIMESTAMP, "HurtByTimestamp", spec(26, 1))
            FeatureGate.RemovedFeature.SWING_ANIMATION in found ->
                Hit(FeatureGate.RemovedFeature.SWING_ANIMATION, "swing_animation", spec(26, 2))
            FeatureGate.RemovedFeature.PREDICATE_CONDITION_KEY in found ->
                Hit(FeatureGate.RemovedFeature.PREDICATE_CONDITION_KEY, "condition", spec(26, 2))
            else -> null
        }
    }
}