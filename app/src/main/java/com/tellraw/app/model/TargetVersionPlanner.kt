package com.tellraw.app.model

/**
 * 按目标版本规划输出（V2）：
 *  - tellraw 不可用 -> 改 `say`；
 *  - 用到的特性越界 -> 逐条提醒（调用方据此转换或舍弃）。
 */
object TargetVersionPlanner {

    enum class OutputKind { TELLRAW, SAY }

    data class Plan(val kind: OutputKind, val notes: List<String>)

    fun plan(
        target: VersionSpec?,
        uses: Set<FeatureGate.Feature> = emptySet()
    ): Plan {
        val notes = mutableListOf<String>()
        if (!FeatureGate.isAvailable(FeatureGate.Feature.TELLRAW, target)) {
            val where = target?.let { "${it.edition} ${it.parts.joinToString(".")}" } ?: "目标版本"
            notes.add("$where 不支持 tellraw（Java 1.7.2+ / 基岩 1.9.0+ 才有）-> 已改用 say")
            return Plan(OutputKind.SAY, notes)
        }
        for (f in uses) {
            if (!FeatureGate.isAvailable(f, target)) {
                notes.add("目标版本不支持特性 $f -> 需按版本转换，或舍弃并提醒")
            }
        }
        return Plan(OutputKind.TELLRAW, notes)
    }

    /**
     * 前置 execute 前缀里用了目标版本没有的子命令 -> 返回该写法的名字（如 `items`）；
     * 都可用 / 目标是最新版 -> null。无法等效改写的整段丢弃并提醒。
     */
    fun unsupportedExecuteToken(prefix: String, target: VersionSpec?): String? {
        if (target == null || target == VersionSpec.LATEST) return null
        if (!FeatureGate.isAvailable(FeatureGate.Feature.EXECUTE_MODERN, target) &&
            prefix.trimStart().startsWith("execute")
        ) {
            return "execute"
        }
        val checks = listOf(
            "items" to FeatureGate.Feature.EXECUTE_ITEMS,
            "stopwatch" to FeatureGate.Feature.EXECUTE_STOPWATCH,
            "slots" to FeatureGate.Feature.EXECUTE_SLOTS,
            "function" to FeatureGate.Feature.EXECUTE_IF_FUNCTION
        )
        val tokens = topLevelTokens(prefix)
        val used = mutableSetOf<String>()
        for (i in 0 until tokens.size - 1) {
            if (tokens[i].equals("if", ignoreCase = true) || tokens[i].equals("unless", ignoreCase = true)) {
                used.add(tokens[i + 1].lowercase())
            }
        }
        for ((token, feature) in checks) {
            if (token in used && !FeatureGate.isAvailable(feature, target)) {
                return token
            }
        }
        return null
    }

    /**
     * 扫描真正会进入输出的选择器 / execute 前缀，判断用到了哪些版本特性；
     * 引号/NBT 字符串里的同名文本不算，也不把另一版本输出的参数算进来。
     */
    fun featuresUsedBy(selector: String?, executePrefix: String?): Set<FeatureGate.Feature> {
        val used = linkedSetOf<FeatureGate.Feature>()
        fun scanSelector(sel: String) {
            val s = sel.trim()
            if (s.isEmpty() || !s.startsWith("@")) return
            val base = s.substringBefore('[').substringBefore(' ').trim()
            if (base == "@n") used.add(FeatureGate.Feature.AT_N)
            val open = s.indexOf('[')
            if (open >= 0 && s.endsWith("]")) {
                val body = s.substring(open + 1, s.length - 1)
                for (part in splitTopLevelParams(body)) {
                    val key = part.substringBefore('=').trim()
                    when (key) {
                        "family" -> used.add(FeatureGate.Feature.FAMILY_PARAM)
                        "hasitem" -> used.add(FeatureGate.Feature.HASITEM_PARAM)
                        "has_property" -> used.add(FeatureGate.Feature.HAS_PROPERTY_PARAM)
                        "haspermission" -> used.add(FeatureGate.Feature.HASPERMISSION_PARAM)
                    }
                }
            }
        }
        scanSelector(selector?.trim().orEmpty())
        if (!executePrefix.isNullOrBlank()) {
            val tokens = topLevelTokens(executePrefix)
            for (t in tokens) if (t.startsWith("@")) scanSelector(t)
            for (i in 0 until tokens.size - 1) {
                if (!tokens[i].equals("if", true) && !tokens[i].equals("unless", true)) continue
                when (tokens[i + 1].lowercase()) {
                    "items" -> {
                        used.add(FeatureGate.Feature.EXECUTE_ITEMS)
                        val slots = tokens.getOrNull(i + 4)
                        if (slots != null && slots.trimStart().startsWith("{")) {
                            used.add(FeatureGate.Feature.EXECUTE_ITEMS_SLOT_SOURCE)
                        }
                    }
                    "stopwatch" -> used.add(FeatureGate.Feature.EXECUTE_STOPWATCH)
                    "slots" -> used.add(FeatureGate.Feature.EXECUTE_SLOTS)
                    "function" -> used.add(FeatureGate.Feature.EXECUTE_IF_FUNCTION)
                }
            }
        }
        return used
    }

    private fun splitTopLevelParams(text: String): List<String> {
        val out = mutableListOf<String>()
        var start = 0
        var brace = 0
        var bracket = 0
        var quote: Char? = null
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (quote != null) {
                if (c == '\\') i++ else if (c == quote) quote = null
            } else when (c) {
                '"', '\'' -> quote = c
                '{' -> brace++
                '}' -> brace--
                '[' -> bracket++
                ']' -> bracket--
                ',' -> if (brace == 0 && bracket == 0) {
                    out.add(text.substring(start, i).trim())
                    start = i + 1
                }
            }
            i++
        }
        out.add(text.substring(start).trim())
        return out.filter { it.isNotEmpty() }
    }

    private fun topLevelTokens(text: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var bracket = 0
        var brace = 0
        var quote: Char? = null
        var i = 0
        fun flush() {
            if (cur.isNotEmpty()) {
                out.add(cur.toString())
                cur.setLength(0)
            }
        }
        while (i < text.length) {
            val c = text[i]
            if (quote != null) {
                cur.append(c)
                if (c == '\\' && i + 1 < text.length) {
                    cur.append(text[i + 1])
                    i += 2
                    continue
                }
                if (c == quote) quote = null
                i++
                continue
            }
            when (c) {
                '"', '\'' -> { quote = c; cur.append(c) }
                '[', '{' -> { if (c == '[') bracket++ else brace++; cur.append(c) }
                ']', '}' -> { if (c == ']' && bracket > 0) bracket--; if (c == '}' && brace > 0) brace--; cur.append(c) }
                ' ', '\t', '\n', '\r' -> if (bracket == 0 && brace == 0) flush() else cur.append(c)
                else -> cur.append(c)
            }
            i++
        }
        flush()
        return out
    }
}
