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

    /** 屏蔽选择器 scores={...} 里的计分项名（它们是记分板目标名，不是 NBT 键）。 */
    private fun maskSelectorScores(text: String): String {
        val chars = text.toCharArray()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '"' || c == '\'') {
                val q = c; i++
                while (i < text.length) {
                    if (text[i] == '\\' && i + 1 < text.length) { i += 2; continue }
                    if (text[i] == q) { i++; break }
                    i++
                }
                continue
            }
            if (text.startsWith("scores", i) &&
                (i == 0 || !(text[i - 1].isLetterOrDigit() || text[i - 1] == '_'))
            ) {
                var j = i + 6
                while (j < text.length && text[j].isWhitespace()) j++
                if (j < text.length && text[j] == '=') {
                    j++
                    while (j < text.length && text[j].isWhitespace()) j++
                    if (j < text.length && text[j] == '{') {
                        var depth = 0; var q: Char? = null; var k = j
                        while (k < text.length) {
                            val ch = text[k]
                            if (q != null) {
                                if (ch == '\\' && k + 1 < text.length) { k += 2; continue }
                                if (ch == q) q = null
                            } else when (ch) {
                                '"', '\'' -> q = ch
                                '{' -> depth++
                                '}' -> { depth--; if (depth == 0) { k++; break } }
                            }
                            k++
                        }
                        for (x in j until minOf(k, chars.size)) chars[x] = ' '
                        i = k
                        continue
                    }
                }
            }
            i++
        }
        return String(chars)
    }

    /** 只匹配作为键使用的写法（JSON 引号键/SNBT 键），跳过字符串值里的同名文本。 */
    fun detect(text: String): Hit? {
        val found = mutableSetOf<FeatureGate.RemovedFeature>()
        val masked = maskSelectorScores(text)

        fun classify(key: String, sep: Char) {
            when (key) {
                "map_color" -> if (sep == ':' || sep == '=') found.add(FeatureGate.RemovedFeature.MAP_COLOR)
                "HurtByTimestamp" -> if (sep == ':') found.add(FeatureGate.RemovedFeature.HURT_BY_TIMESTAMP)
                "swing_animation" -> if (sep == ':' || sep == '=') found.add(FeatureGate.RemovedFeature.SWING_ANIMATION)
                "condition" -> if (sep == ':') found.add(FeatureGate.RemovedFeature.PREDICATE_CONDITION_KEY)
            }
        }

        var i = 0
        while (i < masked.length) {
            val c = masked[i]
            if (c == '"' || c == '\'') {
                val quote = c
                val sb = StringBuilder()
                var j = i + 1
                while (j < masked.length) {
                    if (masked[j] == '\\' && j + 1 < masked.length) {
                        sb.append(text[j + 1])
                        j += 2
                        continue
                    }
                    if (masked[j] == quote) break
                    sb.append(masked[j])
                    j++
                }
                if (j >= masked.length) break
                var k = j + 1
                while (k < masked.length && masked[k].isWhitespace()) k++
                if (k < masked.length && (masked[k] == ':' || masked[k] == '=')) {
                    classify(sb.toString().trim(), masked[k])
                }
                i = j + 1
                continue
            }
            if (c.isLetter() || c == '_') {
                val st = i
                while (i < masked.length && (masked[i].isLetterOrDigit() || masked[i] == '_')) i++
                val key = masked.substring(st, i)
                var k = i
                while (k < masked.length && masked[k].isWhitespace()) k++
                if (k < masked.length && (masked[k] == ':' || masked[k] == '=')) {
                    classify(key, masked[k])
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