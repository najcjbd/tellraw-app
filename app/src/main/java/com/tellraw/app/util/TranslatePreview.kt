package com.tellraw.app.util

/**
 * 网格/预览用的 translate 近似渲染：
 *  - 内置少量常见语言键的中文模板；
 *  - 支持 %s、%1$s、%%；
 *  - 未知键显示 key(args)；
 *  - 不做语言文件查找（本软件没有客户端语言包）。
 */
object TranslatePreview {

    private val TEMPLATES: Map<String, String> = linkedMapOf(
        "chat.type.text" to "%1\$s：%2\$s",
        "chat.type.announcement" to "[%1\$s] %2\$s",
        "chat.type.emote" to "* %1\$s %2\$s",
        "chat.type.admin" to "[%1\$s: %2\$s]",
        "multiplayer.player.joined" to "%s 加入了游戏",
        "multiplayer.player.left" to "%s 离开了游戏",
        "multiplayer.player.joined.renamed" to "%s（原 %s）加入了游戏",
        "item.minecraft.diamond" to "钻石",
        "item.minecraft.diamond_sword" to "钻石剑",
        "item.minecraft.stone" to "石头",
        "block.minecraft.stone" to "石头",
        "entity.minecraft.zombie" to "僵尸",
        "entity.minecraft.player" to "玩家"
    )

    private val BEDROCK_SLOT = Regex("%%([0-9]+|s)")
    private val JAVA_SLOT = Regex("(?<!%)%(?:\\d+\\$)?s")

    fun render(key: String, args: List<String>): String {
        // 自定义键也可能是格式化字符串，例如 "%s 和 %s" 或基岩版 "%%2『传送主城』"。
        val template = TEMPLATES[key] ?: key.takeIf { "%" in it }
        if (template == null) {
            return if (args.isEmpty()) key else "$key(" + args.joinToString(", ") + ")"
        }
        return when {
            JAVA_SLOT.containsMatchIn(template) -> format(template, args)
            BEDROCK_SLOT.containsMatchIn(template) -> formatBedrock(template, args)
            else -> format(template, args)
        }
    }

    private fun formatBedrock(template: String, args: List<String>): String {
        val sb = StringBuilder()
        var i = 0
        var seq = 0
        while (i < template.length) {
            val c = template[i]
            if (c != '%') { sb.append(c); i++; continue }
            if (i + 1 < template.length && template[i + 1] == '%') {
                val j0 = i + 2
                if (j0 < template.length && template[j0] == 's') {
                    sb.append(args.getOrElse(seq++) { "" })
                    i = j0 + 1
                    continue
                }
                var j = j0
                val num = StringBuilder()
                while (j < template.length && template[j].isDigit()) { num.append(template[j]); j++ }
                if (num.isNotEmpty()) {
                    val idx = num.toString().toIntOrNull() ?: 0
                    val arg = args.getOrNull(idx - 1)
                    if (idx >= 1 && arg != null) sb.append(arg) else sb.append('%').append(num)
                    i = j
                    continue
                }
                sb.append('%')
                i += 2
                continue
            }
            sb.append(c)
            i++
        }
        return sb.toString()
    }

    private fun format(template: String, args: List<String>): String {
        // Java 实测：只要引用了缺失的槽位（或非法槽位 0），整条模板原样显示
        var check = 0
        var seqCheck = 0
        while (check < template.length) {
            val c = template[check]
            if (c != '%') { check++; continue }
            if (check + 1 < template.length && template[check + 1] == '%') {
                check += 2; continue
            }
            var j = check + 1
            val num = StringBuilder()
            while (j < template.length && template[j].isDigit()) { num.append(template[j]); j++ }
            if (j < template.length && template[j] == '$') j++
            if (j < template.length && template[j] == 's') {
                val idx = if (num.isNotEmpty()) {
                    val n = num.toString().toIntOrNull() ?: return template
                    if (n <= 0) return template
                    n - 1
                } else seqCheck++
                if (idx !in args.indices) return template
                check = j + 1
                continue
            }
            check++
        }
        val sb = StringBuilder()
        var i = 0
        var seq = 0
        while (i < template.length) {
            val c = template[i]
            if (c != '%') {
                sb.append(c); i++; continue
            }
            if (i + 1 < template.length && template[i + 1] == '%') {
                sb.append('%'); i += 2; continue
            }
            var j = i + 1
            val num = StringBuilder()
            while (j < template.length && template[j].isDigit()) { num.append(template[j]); j++ }
            if (j < template.length && template[j] == '$') j++
            if (j < template.length && template[j] == 's') {
                val idx = if (num.isNotEmpty()) (num.toString().toIntOrNull() ?: 1) - 1 else seq++
                if (idx in args.indices) sb.append(args[idx])
                i = j + 1
                continue
            }
            sb.append(c); i++
        }
        return sb.toString()
    }
}
