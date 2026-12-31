package com.tellraw.app.util

import com.tellraw.app.model.VersionSpec

/**
 * 新旧版本差异的**统一表**（见 `ttellraw/need/新旧版本差异规范.txt`）。
 *
 * 为什么要单独一个文件：这个应用里"跟游戏版本有关"的差异**只有一族** ——
 * 物品 NBT 与数据组件（分界线 1.20.5 / 24w09a）。以前这些知识散落在
 * [SelectorConverter] / [ExecCondSupport] 多处，于是出现"改了一处、漏了另一处"
 * （`count:Nb`、`tag:`、`equipment.mainhand` 三次事故都是这样来的）。
 *
 * 规范：**所有生成 / 改写只查这张表**，别处不许硬编码键名；出 bug 只改这一处。
 *
 * 依据：
 *  - `ttellraw/数据组件.txt:1238`（1.20.5 加入数据组件）、`:566-569`（damage = 物品的损坏值）
 *  - `ttellraw/nbt1.txt:182`（旧物品 NBT 章节在 1.20.5 及以后不适用）
 *  - minecraft.wiki /w/Data_component_format（1.20.5 "Replaced tag and all underlying
 *    item-specific tags with data components"；`custom_data` = 任意自定义数据）
 */
object VersionDiff {

    /** 版本策略（用户可选，默认 [NbtSyntax.MODERN]）。 */
    enum class NbtSyntax {
        /** 一律按 1.20.5+ 的数据组件写法输出。 */
        MODERN,
        /**
         * 1.20.5–1.21.4：数据组件可用（与 [MODERN] 同），但 `{equipment:…}` 谓词 **1.21.5 才生效**
         * （实测：1.20.5–1.21.4 上语法合法却永不匹配）-> armor/副手改走 `execute if items`。
         */
        MODERN_PRE_1_21_5,
        /** 一律按 1.20.4- 的旧 NBT 写法输出。 */
        LEGACY,
        /** 全是新版就新版、全是旧版就旧版、新旧混用问一嘴。 */
        FOLLOW_INPUT;

        companion object {
            /** 配置里的字符串 -> 枚举；非法值一律回落成 MODERN（默认）。 */
            fun from(value: String?): NbtSyntax = when (value) {
                "legacy" -> LEGACY
                "follow" -> FOLLOW_INPUT
                "modern-pre-1.21.5", "1.20.5-1.21.4" -> MODERN_PRE_1_21_5
                else -> MODERN
            }
        }
    }

    // ==================================================================
    //  策略决策：输入形态 -> 怎么处理
    // ==================================================================

    /** 一段 NBT 文本里"新旧写法"的形态（结构标记就是 `tag:{` 与 `components:{`）。 */
    enum class InputShape { ONLY_LEGACY, ONLY_MODERN, MIXED, NEITHER }

    fun shapeOf(text: String): InputShape {
        val old = findLegacyTagStart(text) != null
        val modern = findModernComponentsStart(text) != null
        return when {
            old && modern -> InputShape.MIXED
            old -> InputShape.ONLY_LEGACY
            modern -> InputShape.ONLY_MODERN
            else -> InputShape.NEITHER
        }
    }

    /** 输入里"1.21.5+ 的装备谓词"标记：`{equipment:…}` / `equipment.head` / `"equipment"`（引号键由扫描器处理）。 */
    private val EQUIPMENT_MARKER = Regex("\\bequipment\\s*[:.{]")

    fun hasEquipmentMarker(text: String): Boolean {
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '"' || c == '\'') {
                val quote = c
                val st = i + 1
                var j = st
                while (j < text.length) {
                    if (text[j] == '\\' && j + 1 < text.length) { j += 2; continue }
                    if (text[j] == quote) break
                    j++
                }
                if (j >= text.length) return false
                var k = j + 1
                while (k < text.length && text[k].isWhitespace()) k++
                if (text.substring(st, j).trim() == "equipment" && k < text.length && text[k] == ':') {
                    return true
                }
                i = j + 1
                continue
            }
            val m = EQUIPMENT_MARKER.find(text, i)
            if (m != null && m.range.first == i) {
                val prev = if (i > 0) text[i - 1] else null
                if (prev == null || !(prev.isLetterOrDigit() || prev == '_' || prev == '-')) return true
            }
            i++
        }
        return false
    }

    /**
     * FOLLOW_INPUT（或未指定）时，按输入里的"版本特有"标记推断出一个**具体**策略：
     *  ① 出现 `equipment` 标记      -> MODERN（玩家在 1.21.5+，保留 equipment 谓词）
     *  ② 形态是混用（tag:+components:）-> FOLLOW_INPUT（**原样交回**，保住既有的"混用弹窗"逻辑）
     *  ③ 形态只有旧写法（tag:）      -> LEGACY（那是 pre-1.20.5 的信号）
     *  ④ 其余（只有现代写法/无标记） -> MODERN_PRE_1_21_5（安全侧：armor/副手走 items，覆盖 1.20.5–26.2）
     */
    fun inferConcreteSyntax(vararg texts: String?): NbtSyntax {
        val all = texts.filterNotNull().filter { it.isNotBlank() }
        if (all.any { hasEquipmentMarker(it) }) return NbtSyntax.MODERN
        val shapes = all.map { shapeOf(it) }
        val hasLegacy = shapes.any { it == InputShape.ONLY_LEGACY || it == InputShape.MIXED }
        val hasModern = shapes.any { it == InputShape.ONLY_MODERN || it == InputShape.MIXED }
        if (hasLegacy && hasModern) return NbtSyntax.FOLLOW_INPUT
        if (hasLegacy) return NbtSyntax.LEGACY
        return NbtSyntax.MODERN_PRE_1_21_5
    }

    /**
     * 具体目标版本 -> 物品 NBT 语法（目标版本是硬约束）。
     * 只有 Java 目标有约束；基岩目标返回 null（Java 输出仍面向最新版）。
     * Java ≥1.21.5 -> MODERN；1.20.5–1.21.4 -> MODERN_PRE_1_21_5；<1.20.5 -> LEGACY。
     */
    fun syntaxForTarget(version: VersionSpec?): NbtSyntax? {
        if (version == null || version == VersionSpec.LATEST) return null
        if (version.edition != VersionSpec.Edition.JAVA) return null
        return when {
            version.atLeast(1, 21, 5) -> NbtSyntax.MODERN
            version.atLeast(1, 20, 5) -> NbtSyntax.MODERN_PRE_1_21_5
            else -> NbtSyntax.LEGACY
        }
    }

    /** 按策略决定怎么处理。 */
    enum class Decision {        /** 原样（不改写）。 */
        KEEP,
        /** 改写成新版（数据组件）。 */
        TO_MODERN,
        /** 改写成旧版（旧 NBT）。 */
        TO_LEGACY,
        /** 新旧混用 + 跟随输入 -> 需要问用户（弹窗）。 */
        ASK,
    }

    /**
     * 策略（你的裁决）：
     *  - MODERN（默认）：只要出现旧写法（含混用）就改写成新版；全是新版/无关 -> 原样
     *  - LEGACY：只要出现新写法（含混用）就改写成旧版；全是旧版/无关 -> 原样
     *  - FOLLOW_INPUT：全是旧 -> 原样（**按你的裁决 B：尊重玩家写法**）；全是新 -> 原样；
     *    混用 -> 问一嘴（弹窗）；无关 -> 原样
     */
    fun decide(syntax: NbtSyntax, text: String): Decision {
        val shape = shapeOf(text)
        return when (syntax) {
            // MODERN_PRE_1_21_5 在"tag/components 轴"上与 MODERN 完全一致（1.20.5+ 已有数据组件）；
            // 它的唯一差别是 armor/副手的谓词改写（见 [routesEquipmentViaItems]）。
            NbtSyntax.MODERN, NbtSyntax.MODERN_PRE_1_21_5 -> when (shape) {
                InputShape.ONLY_LEGACY, InputShape.MIXED -> Decision.TO_MODERN
                else -> Decision.KEEP
            }
            NbtSyntax.LEGACY -> when (shape) {
                InputShape.ONLY_MODERN, InputShape.MIXED -> Decision.TO_LEGACY
                else -> Decision.KEEP
            }
            NbtSyntax.FOLLOW_INPUT -> when (shape) {
                InputShape.MIXED -> Decision.ASK
                else -> Decision.KEEP
            }
        }
    }

    /**
     * 这个策略下 armor/副手**必须改走** `execute if items`：
     * 选择器谓词 `nbt={equipment:…}` 只有 1.21.5+ 才匹配，1.20.5–1.21.4 上会静默失效。
     * （LEGACY 不在此列：pre-1.20.5 没有 `execute items`，那另有一套写法。）
     */
    fun routesEquipmentViaItems(syntax: NbtSyntax): Boolean = syntax == NbtSyntax.MODERN_PRE_1_21_5

    fun findLegacyTagStart(text: String, start: Int = 0): Int? =
        findCompoundKeyStart(text, "tag", start)

    fun findModernComponentsStart(text: String, start: Int = 0): Int? =
        findCompoundKeyStart(text, "components", start)

    /**
     * 查找作为复合键使用的 key（支持 `tag:{`、`"tag":{`、`tag={…}`），
     * 跳过字符串值；`foo-tag:` / `my_tag:` 之类更长键名不算。
     */
    private fun findCompoundKeyStart(s: String, key: String, start: Int = 0): Int? {
        var i = start
        while (i < s.length) {
            val c = s[i]
            if (c == '"' || c == '\'') {
                val st = i
                val q = c
                val sb = StringBuilder()
                var j = i + 1
                while (j < s.length) {
                    if (s[j] == '\\' && j + 1 < s.length) {
                        sb.append(s[j + 1]); j += 2; continue
                    }
                    if (s[j] == q) break
                    sb.append(s[j]); j++
                }
                if (j >= s.length) return null
                if (sb.toString().trim() == key) {
                    var k = j + 1
                    while (k < s.length && s[k].isWhitespace()) k++
                    if (k < s.length && (s[k] == ':' || s[k] == '=')) {
                        k++
                        while (k < s.length && s[k].isWhitespace()) k++
                        if (k < s.length && s[k] == '{') return st
                    }
                }
                i = j + 1
                continue
            }
            if (c.isLetter() || c == '_') {
                val st = i
                while (i < s.length && (s[i].isLetterOrDigit() || s[i] == '_' || s[i] == '-' || s[i] == '.')) i++
                val word = s.substring(st, i)
                val prev = if (st > 0) s[st - 1] else null
                val boundaryOk = prev == null || prev == '{' || prev == ',' || prev.isWhitespace()
                if (word == key && boundaryOk) {
                    var k = i
                    while (k < s.length && s[k].isWhitespace()) k++
                    if (k < s.length && (s[k] == ':' || s[k] == '=')) {
                        k++
                        while (k < s.length && s[k].isWhitespace()) k++
                        if (k < s.length && s[k] == '{') return st
                    }
                }
                continue
            }
            i++
        }
        return null
    }

    /** 在复合体顶层找某个键对应条目的范围（含键和值，不含逗号）。 */
    private fun topLevelEntryRange(body: String, key: String): IntRange? {
        var depth = 0
        var quote: Char? = null
        var entryStart = 0
        fun inspect(end: Int): IntRange? {
            val raw = body.substring(entryStart, end)
            val lead = raw.indexOfFirst { !it.isWhitespace() }
            if (lead < 0) return null
            val trail = raw.indexOfLast { !it.isWhitespace() }
            val kStart = entryStart + lead
            val kEnd = entryStart + trail + 1
            val part = body.substring(kStart, kEnd)
            var sep = -1
            var d = 0; var q: Char? = null
            var idx = 0
            while (idx < part.length) {
                val ch = part[idx]
                if (q != null) {
                    if (ch == '\\' && idx + 1 < part.length) { idx += 2; continue }
                    if (ch == q) q = null
                    idx++; continue
                }
                when (ch) {
                    '"', '\'' -> q = ch
                    '{', '[' -> d++
                    '}', ']' -> d--
                    ':', '=' -> if (d == 0) { sep = idx; idx = part.length }
                }
                idx++
            }
            if (sep <= 0) return null
            val k = part.substring(0, sep).trim().removeSurrounding("\"").removeSurrounding("'")
            if (k != key) return null
            return kStart..(kEnd - 1)
        }
        var i = 0
        while (i < body.length) {
            val c = body[i]
            if (quote != null) {
                if (c == '\\') { i += 2; continue }
                if (c == quote) quote = null
                i++; continue
            }
            when (c) {
                '"', '\'' -> quote = c
                '{', '[' -> depth++
                '}', ']' -> depth--
                ',' -> if (depth == 0) {
                    inspect(i)?.let { return it }
                    entryStart = i + 1
                }
            }
            i++
        }
        return inspect(body.length)
    }

    /** 把条目范围替换为新的 `key:value` 文本；[newKey] 非 null 时同时替换键名。 */
    private fun replaceEntryValue(entry: String, newValue: String, newKey: String? = null): String? {
        var depth = 0
        var quote: Char? = null
        var i = 0
        while (i < entry.length) {
            val c = entry[i]
            if (quote != null) {
                if (c == '\\') { i += 2; continue }
                if (c == quote) quote = null
                i++; continue
            }
            when (c) {
                '"', '\'' -> quote = c
                '{', '[' -> depth++
                '}', ']' -> depth--
                ':', '=' -> if (depth == 0) {
                    val rawKey = entry.substring(0, i)
                    val indent = rawKey.takeWhile { it.isWhitespace() }
                    val key = newKey ?: rawKey.trim()
                    return "$indent$key:$newValue"
                }
            }
            i++
        }
        return null
    }

    /**
     * 改写物品堆栈顶层的 Count（旧）<-> count（新）。
     * 仅处理同时含顶层 id 与目标键的复合体，避免误改 custom_data 中的普通字段。
     */
    fun rewriteStackCounts(text: String, toModern: Boolean): Pair<String, Boolean> {
        var changed = false
        fun transform(s: String): String {
            val sb = StringBuilder()
            var i = 0
            while (i < s.length) {
                val c = s[i]
                if (c == '"' || c == '\'') {
                    val q = c
                    sb.append(c); i++
                    while (i < s.length) {
                        val ch = s[i]
                        sb.append(ch); i++
                        if (ch == '\\' && i < s.length) { sb.append(s[i]); i++; continue }
                        if (ch == q) break
                    }
                    continue
                }
                if (c == '{') {
                    val close = matchBrace(s, i)
                    if (close == null) { sb.append(c); i++; continue }
                    val inner = transform(s.substring(i + 1, close))
                    val idRange = topLevelEntryRange(inner, "id")
                    val oldKey = if (toModern) "Count" else "count"
                    val cntRange = topLevelEntryRange(inner, oldKey)
                    var outInner = inner
                    if (idRange != null && cntRange != null) {
                        val part = inner.substring(cntRange.first, cntRange.last + 1)
                        val sep = part.indexOfFirst { it == ':' || it == '=' }
                        if (sep > 0) {
                            val rawVal = part.substring(sep + 1).trim()
                            val newVal = if (toModern) {
                                legacyValueToModern("Count", rawVal)
                            } else {
                                modernValueToLegacy("count", rawVal)
                            }
                            if (newVal != null) {
                                val entryText = inner.substring(cntRange.first, cntRange.last + 1)
                                val newKey = if (toModern) "count" else "Count"
                                val replaced = replaceEntryValue(entryText, newVal, newKey)
                                if (replaced != null) {
                                    outInner = inner.replaceRange(
                                        cntRange.first, cntRange.last + 1, replaced
                                    )
                                    changed = true
                                }
                            }
                        }
                    }
                    sb.append('{').append(outInner).append('}')
                    i = close + 1
                    continue
                }
                sb.append(c); i++
            }
            return sb.toString()
        }
        val out = transform(text)
        return out to changed
    }

    /** 旧写法里"自定义数据"的整体搬运规则：`tag:{…}` -> `components:{"minecraft:custom_data":{…}}`。 */
    const val LEGACY_CUSTOM_DATA_TAG = "tag:"
    const val MODERN_CUSTOM_DATA_KEY = "custom_data"

    /**
     * 键名对照：旧键名 -> 新组件 ID。
     * 注意 `Damage`/`Count` 不只改名、**值的形状也变了**（见 [legacyValueToModern]）。
     */
    val KEY_RENAMES: Map<String, String> = linkedMapOf(
        "Damage" to "minecraft:damage",
        "Count" to "count",
        "Unbreakable" to "unbreakable",
        "Enchantments" to "enchantments",
        "AttributeModifiers" to "attribute_modifiers",
        "CanDestroy" to "can_break",
        "CanPlaceOn" to "can_place_on",
        "HideFlags" to "tooltip_display",
        "RepairCost" to "repair_cost",
        "SkullOwner" to "profile",
        "Potion" to "potion_contents",
        "Charged" to "charged_projectiles",
    )

    /**
     * 只出现在**物品堆栈层级**的键（`id` / `Count` / `tag` 的兄弟），不在 tag 体内。
     */
    val STACK_LEVEL_RENAMES: Map<String, String> = linkedMapOf(
        "Count" to "count",
    )

    /**
     * 出现在 **tag 体内**的键 -> 新组件 ID（1.20.5 起它们都变成平级组件）。
     * `Count` 不在此表（它是堆栈层级）。
     */
    val TAG_BODY_RENAMES: Map<String, String> = linkedMapOf(
        "Damage" to "minecraft:damage",
        "Unbreakable" to "unbreakable",
        "Enchantments" to "enchantments",
        "AttributeModifiers" to "attribute_modifiers",
        "CanDestroy" to "can_break",
        "CanPlaceOn" to "can_place_on",
        "HideFlags" to "tooltip_display",
        "RepairCost" to "repair_cost",
        "SkullOwner" to "profile",
        "Potion" to "potion_contents",
        "Charged" to "charged_projectiles",
    )

    /** 旧写法里 `display:<复合>` 的子键 -> 新组件 ID（这三个在新版是**平级**组件，display 壳被拆掉）。 */
    val DISPLAY_CONTAINER = "display"

    /** `display.<子键>` -> 新组件 ID（旧写法把这三个塞在 display 复合里）。 */
    val DISPLAY_RENAMES: Map<String, String> = linkedMapOf(
        "Name" to "custom_name",
        "Lore" to "lore",
        "color" to "dyed_color",
    )

    // ==================================================================
    //  § 颜色码：基岩版"独有颜色"的精确 RGB（见 ttellraw/§.txt）
    // ==================================================================

    /**
     * 基岩版独有颜色码（小写字母）-> 精确 RGB Hex。
     * Java 版没有这些**具名**颜色，但文本组件支持 `color:"#RRGGBB"`，所以可直接写精确值
     * （而不是近似到 16 具名色）。数据来源：`ttellraw/§.txt`（§g–§v 的 Hex 列）。
     * 注：§m/§n 是"双关"（基岩=颜色 material_redstone/copper、Java=删除线/下划线），
     * 由本项目的 §m/§n 模式单独处理，这里**不含**它们。
     */
    val BEDROCK_ONLY_COLOR_RGB: Map<Char, String> = linkedMapOf(
        'g' to "#DDD605", // minecoin_gold
        'h' to "#E3D4D1", // material_quartz
        'i' to "#CECACA", // material_iron
        'j' to "#443A3B", // material_netherite
        'p' to "#DEB12D", // material_gold
        'q' to "#47A036", // material_emerald
        's' to "#2CBAA8", // material_diamond
        't' to "#21497B", // material_lapis
        'u' to "#9A5CC6", // material_amethyst
        'v' to "#EB7114", // material_resin
    )

    /** 基岩版独有颜色（§m=material_redstone、§n=material_copper）的精确 RGB，用于 §m/§n 的"颜色方式"。 */
    val BEDROCK_MN_COLOR_RGB: Map<Char, String> = linkedMapOf(
        'm' to "#971607", // material_redstone
        'n' to "#B4684D", // material_copper
    )

    /** 新组件 ID -> 旧键名（反向用；同名冲突时取先注册的那个）。 */
    val MODERN_TO_LEGACY_KEY: Map<String, String> = buildMap {
        for ((legacy, modern) in KEY_RENAMES) putIfAbsent(modern, legacy)
        for ((sub, modern) in DISPLAY_RENAMES) putIfAbsent(modern, "display.$sub")
    }

    /**
     * 旧值 -> 新值（形状也变了的逐键实现）。
     * 返回 null 表示"只改键名、值原样 + 提醒"（不为难自己猜）。
     * 已实现：`Count:1b` -> `count:1`（1.20.5 起 count 是整数，实测 v2=0 / v3=1）。
     */
    fun legacyValueToModern(legacyKey: String, legacyValue: String): String? = when (legacyKey) {
        "display.color", "color" -> legacyValue.trim().takeIf { it.toIntOrNull() != null }?.let { "{rgb:$it}" }
        "Count", "Damage", "RepairCost" ->
            stripByteSuffix(legacyValue)?.takeIf { it.toIntOrNull() != null }
        // 附魔：旧的 [{id:"x",lvl:N}] -> 新的**直接** {id:N}
        // （minecraft.wiki 原例 `/give @s wooden_sword[enchantments={sharpness:3,knockback:2}]`
        //   —— **没有** levels 外壳；这一点是自检包 z7 实测纠正的）
        "Enchantments" -> legacyEnchantmentsToModern(legacyValue)
        // 药水：旧的字符串 id -> 新的 {potion:"…"}
        "Potion" -> legacyValue.trim().removeSurrounding("\"")
            .takeIf { it.isNotBlank() }?.let { "{potion:\"$it\"}" }
        // 可破坏/可放置方块：旧的是一个**列表**，新要**块谓词对象** {blocks:…}
        // （z12 实测：直接给列表会被拒、整个文件都不加载；z13 实测 {blocks:[…]} 才对）
        "CanDestroy", "CanPlaceOn" ->
            legacyValue.trim().takeIf { it.startsWith("[") || it.startsWith("\"") }
                ?.let { "{blocks:$it}" }
        else -> null
    }

    private fun stripByteSuffix(v: String): String? =
        v.trim().removeSuffix("b").removeSuffix("B").trim().takeIf { it.isNotBlank() }

    /** `[{id:"minecraft:x",lvl:2},{…}]` -> `{"minecraft:x":2,…}`（**没有 levels 外壳**）。解析不了返回 null。 */
    private fun legacyEnchantmentsToModern(value: String): String? {
        val body = value.trim().removeSurrounding("[", "]")
        if (value.trim() == "[]") return "{}"
        val entries = ExecCondSupport.splitTopLevel(body, ',')
        if (entries.isEmpty()) return null
        val pairs = mutableListOf<String>()
        for (e in entries) {
            val id = Regex("id\\s*:\\s*\"([^\"]+)\"").find(e)?.groupValues?.get(1) ?: return null
            val lvl = Regex("lvl\\s*:\\s*(-?\\d+)").find(e)?.groupValues?.get(1) ?: return null
            pairs.add("\"$id\":$lvl")
        }
        return "{${pairs.joinToString(",")}}"
    }

    /**
     * 新值 -> 旧值。返回 null 表示"只改键名、值原样 + 提醒"。
     * 已实现：`count:1` -> `Count:1b`。
     */
    fun modernValueToLegacy(modernKey: String, modernValue: String): String? = when (modernKey.removePrefix("minecraft:")) {
        "count" -> modernValue.trim().takeIf { it.toIntOrNull() != null }?.let { "${it}b" }
        "damage", "repair_cost" -> modernValue.trim().takeIf { it.toIntOrNull() != null }
        // 附魔：新的 {id:N} -> 旧的 [{id:"id",lvl:N}]（没有 levels 外壳，见 legacyEnchantmentsToModern）
        "enchantments" -> modernEnchantmentsToLegacy(modernValue)
        // 药水：新的 {potion:"…"} -> 旧的字符串 id
        // 染色：新的 dyed_color:{rgb:N} -> 旧 display:{color:N}（整数）
        "dyed_color" -> Regex("rgb\\s*:\\s*(-?\\d+)").find(modernValue)?.groupValues?.get(1)
        "potion_contents" -> Regex("potion\\s*:\\s*\"([^\"]+)\"").find(modernValue)?.groupValues?.get(1)
        // 块谓词 {blocks:…} -> 旧的列表/字符串
        "can_break", "can_place_on" -> {
            val body = modernValue.trim()
            if (!body.startsWith("{")) null
            else {
                val inner = body.removeSurrounding("{", "}")
                val r = topLevelEntryRange(inner, "blocks")
                if (r == null) null else {
                    val entry = inner.substring(r.first, r.last + 1)
                    val sep = entry.indexOfFirst { it == ':' || it == '=' }
                    if (sep < 0) null else {
                        val v = entry.substring(sep + 1).trim()
                        v.takeIf { it.startsWith("[") || it.startsWith("\"") }
                    }
                }
            }
        }
        else -> null
    }

    /** `{"minecraft:x":2,…}` -> `[{id:"minecraft:x",lvl:2},…]`。解析不了返回 null。 */
    private fun modernEnchantmentsToLegacy(value: String): String? {
        val body = value.trim()
        if (!body.startsWith("{")) return null
        val inner = body.removeSurrounding("{", "}")
        if (inner.isBlank()) return "[]"
        val out = mutableListOf<String>()
        for (e in ExecCondSupport.splitTopLevel(inner, ',')) {
            val i = e.lastIndexOf(':')
            if (i < 0) return null
            val id = e.substring(0, i).trim().removeSurrounding("\"")
            val lvl = e.substring(i + 1).trim().toIntOrNull() ?: return null
            out.add("{id:\"$id\",lvl:$lvl}")
        }
        return "[${out.joinToString(",")}]"
    }

    /**
     * 旧 `tag:{…}` 的复合体 -> 新写法的组件列表（每个元素形如 `"minecraft:damage":3`）。
     *
     * 规则（wiki："Replaced tag and all underlying item-specific tags with data components"）：
     *  - **认得的原版键** -> 各自变成平级组件（值形状按表换算；换算不了的**只改键名**，键名交给调用方提醒）
     *  - `display:{…}` 里的 Name/Lore/color -> 平级的 custom_name / lore / dyed_color（display 壳拆掉）；
     *    display 里其它子键仍算自定义数据
     *  - `Unbreakable:1b` -> `unbreakable:{}`（存在即"不毁"）；`0b` -> 新版就是"没有该组件"，不输出
     *  - **不认得的键** -> 收集进 `custom_data`（wiki：custom_data = 任意自定义数据）
     *
     * 返回 (组件列表, 值形状没能换算的键名列表)；花括号不配对返回 null（不猜）。
     */
    fun legacyTagBodyToComponentMap(body: String): Pair<List<String>, List<String>>? {
        val components = mutableListOf<String>()
        val custom = mutableListOf<String>()
        val unshaped = mutableListOf<String>()

        fun putComponent(modernId: String, key: String, rawValue: String) {
            val v = legacyValueToModern(key, rawValue) ?: run { unshaped.add(key); rawValue }
            components.add("\"$modernId\":$v")
        }

        for (entry in ExecCondSupport.splitTopLevel(body, ',')) {
            val kv = splitKeyValue(entry)
            if (kv == null) { custom.add(entry); continue }
            val key = kv.first
            val value = kv.second

            if (key == DISPLAY_CONTAINER && value.startsWith("{")) {
                val end = matchBrace(value, 0) ?: return null
                val rest = mutableListOf<String>()
                for (sub in ExecCondSupport.splitTopLevel(value.substring(1, end), ',')) {
                    val j = ExecCondSupport.indexOfTopLevel(sub, ':')
                    if (j < 0) { rest.add(sub); continue }
                    val subKey = sub.substring(0, j).trim().removeSurrounding("\"")
                    val subVal = sub.substring(j + 1).trim()
                    val modern = DISPLAY_RENAMES[subKey]
                    if (modern == null) rest.add(sub) else putComponent(modern, "$DISPLAY_CONTAINER.$subKey", subVal)
                }
                if (rest.isNotEmpty()) custom.add("$DISPLAY_CONTAINER:{${rest.joinToString(",")}}")
                continue
            }

            if (key == "Unbreakable") {
                when (value.trim().removeSuffix("b").removeSuffix("B").trim()) {
                    "1", "true" -> components.add("\"unbreakable\":{}")
                    "0", "false" -> { /* 旧版"不毁=假" -> 新版 = 没有这个组件 */ }
                    else -> { unshaped.add(key); components.add("\"unbreakable\":$value") }
                }
                continue
            }

            val modern = TAG_BODY_RENAMES[key]
            if (modern != null) putComponent(modern, key, value) else custom.add(entry)
        }

        if (custom.isNotEmpty()) {
            components.add("\"minecraft:$MODERN_CUSTOM_DATA_KEY\":{${custom.joinToString(",")}}")
        }
        return components to unshaped
    }

    /**
     * 兼容旧调用：把 tag 体直接转成 `components:{…}` 文本。
     * （不认识的键进 custom_data；解析失败时整体按自定义数据处理，与旧行为一致。）
     */
    fun legacyTagBodyToComponents(body: String): String {
        val parsed = legacyTagBodyToComponentMap(body)
            ?: return "components:{\"minecraft:$MODERN_CUSTOM_DATA_KEY\":{$body}}"
        // 一个组件都没有（例如旧版写着 Unbreakable:0b = "不毁=假" = 新版默认状态）
        // -> 返回空串，由调用方把整个 tag:{} 去掉（并清掉多余的逗号）
        if (parsed.first.isEmpty()) return ""
        return "components:{${parsed.first.joinToString(",")}}"
    }

    /**
     * 新 `components:{…}` 的复合体 -> 旧 `tag:{…}` 的复合体（LEGACY 模式用，正向的镜像）。
     *  - `minecraft:custom_data:{…}` -> 它的键**摊回** tag
     *  - 认得的组件 -> 旧键名（值形状按 [modernValueToLegacy] 反向换算；换算不了**只改键名**）
     *  - `custom_name` / `lore` / `dyed_color` -> 包进 `display:{…}`
     *  - `unbreakable:{}` -> `Unbreakable:1b`
     *  - 堆栈层级的组件（如 `count`）不该出现在 tag 里 -> 归到"无处安放"，由调用方提醒
     *
     * 返回 (tag 体, 值形状未换算的键, 无处安放的组件)；花括号不配对返回 null（不猜）。
     */
    fun modernComponentsToLegacyTag(componentsBody: String): Triple<String, List<String>, List<String>>? {
        val tagEntries = mutableListOf<String>()
        val unshaped = mutableListOf<String>()
        val unmappable = mutableListOf<String>()

        fun unwrap(body: String, openAt: Int): String? =
            matchBrace(body, openAt)?.let { body.substring(openAt + 1, it) }

        fun putLegacy(legacyKey: String, modernKey: String, rawValue: String, wrap: String? = null) {
            val v = modernValueToLegacy(modernKey, rawValue) ?: run { unshaped.add(legacyKey); rawValue }
            val entry = "$legacyKey:$v"
            if (wrap == null) tagEntries.add(entry) else tagEntries.add("$wrap:{$entry}")
        }

        val displayParts = mutableListOf<String>()
        for (entry in ExecCondSupport.splitTopLevel(componentsBody, ',')) {
            val kv = splitKeyValue(entry)
            if (kv == null) { unmappable.add(entry); continue }
            // 新组件 ID 可能带命名空间（minecraft:enchantments）——表里统一按不带命名空间查
            val key = kv.first.removePrefix("minecraft:")
            val value = kv.second

            when {
                // 自定义数据摊回 tag
                key == MODERN_CUSTOM_DATA_KEY -> {
                    if (!value.startsWith("{")) { unmappable.add(key); continue }
                    val inner = unwrap(value, 0) ?: return null
                    tagEntries.addAll(ExecCondSupport.splitTopLevel(inner, ','))
                }
                key == "unbreakable" -> {
                    tagEntries.add("Unbreakable:1b")
                }
                key in DISPLAY_RENAMES.values -> {
                    val legacySub = DISPLAY_RENAMES.entries.firstOrNull { it.value == key }?.key
                    if (legacySub == null) {
                        unmappable.add(key)
                    } else {
                        // 旧格式只有一个 display 复合 -> 先攒着，最后合并
                        val v = modernValueToLegacy(key, value) ?: run { unshaped.add(key); value }
                        displayParts.add("$legacySub:$v")
                    }
                }
                key in STACK_LEVEL_RENAMES.values -> {
                    // count 是物品堆栈层级，不该塞进 tag
                    unmappable.add(key)
                }
                else -> {
                    val legacy = MODERN_TO_LEGACY_KEY[key] ?: MODERN_TO_LEGACY_KEY["minecraft:$key"]
                    if (legacy == null || legacy.startsWith("$DISPLAY_CONTAINER.")) unmappable.add(key)
                    else putLegacy(legacy, key, value)
                }
            }
        }
        if (displayParts.isNotEmpty()) {
            tagEntries.add("$DISPLAY_CONTAINER:{${displayParts.joinToString(",")}}")
        }
        return Triple(tagEntries.joinToString(","), unshaped, unmappable)
    }

    /** 正向：旧 tag 体 -> 新 components 体（含"值形状未换算"的键名）。 */
    fun legacyTagBodyToComponentsBody(body: String): Pair<String, List<String>>? {
        val parsed = legacyTagBodyToComponentMap(body) ?: return null
        return parsed.first.joinToString(",") to parsed.second
    }

    /**
     * 把一条 `键:值` 拆开。**键可能带命名空间**（`minecraft:custom_data`），
     * 所以不能简单取第一个冒号——要按"键 = 标识符[:标识符]"的形状匹配。
     * 解析不了返回 null。
     */
    private fun splitKeyValue(entry: String): Pair<String, String>? {
        val t = entry.trim()
        val m = Regex("^\"?([A-Za-z0-9_]+(?::[A-Za-z0-9_./-]+)?)\"?\\s*:\\s*(.*)$", RegexOption.DOT_MATCHES_ALL)
            .find(t) ?: return null
        val key = m.groupValues[1]
        val value = m.groupValues[2].trim()
        return if (value.isEmpty()) null else key to value
    }

    /** 返回 s[open]（'{'）配对 '}' 的下标；找不到返回 null。跳过引号内的字符。 */
    private fun matchBrace(s: String, open: Int): Int? {
        var depth = 0
        var quote: Char? = null
        var i = open
        while (i < s.length) {
            val c = s[i]
            if (quote != null) {
                if (c == '\\' && i + 1 < s.length) { i += 2; continue }
                if (c == quote) quote = null
            } else when (c) {
                '"', '\'' -> quote = c
                '{' -> depth++
                '}' -> { depth--; if (depth == 0) return i }
            }
            i++
        }
        return null
    }
}
