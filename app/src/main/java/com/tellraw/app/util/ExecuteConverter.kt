package com.tellraw.app.util

import com.tellraw.app.model.VersionSpec
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.tellraw.app.model.EntityIdAliases
import com.tellraw.app.model.SnbtLite

/**
 * execute 前置命令解析 / 条件子命令互转。
 *
 * 本模块做三件事：
 *  1. tokenize、识别每个子命令的参数边界、决定"保留"还是"放弃"；
 *  2. 跟踪执行者（as / on / summon 改执行者，at / positioned / rotated … 只改坐标）；
 *  3. 把 if/unless 条件子命令在 Java 与基岩之间互转（items↔hasitem、score↔scores、
 *     data↔nbt=/hasitem），并原样保留 as/at/... 这些修饰子命令。
 *
 * 条件互转的取舍：**不把条件折进 `as` 的选择器**，只折进它自己写的目标选择器
 * （多数情况就是 `@s`），这样即使前面已有 `as`/`on`，`@s` 仍指"当时"的执行者，
 * 不会出现 `as @e[type=creeper] … as @a[c=5] …` 里把 @a 的条件折进 creeper 的错误。
 * 转不了的子条件一律"保留原样 + 提醒"（不静默丢弃内容）。
 */
object ExecuteConverter {

    /** 转换方向。 */
    enum class Direction { JAVA_TO_BEDROCK, BEDROCK_TO_JAVA }

    // 修饰子命令：只限定执行上下文，本 App 不转换它们，但语法完整就必须原样保留（不能因"没意义"而丢弃）。
    private val MODIFIERS = setOf(
        "align", "anchored", "as", "at", "facing", "in", "on", "positioned", "rotated", "summon"
    )

    private val POSITION_MODIFIERS = setOf(
        "align", "anchored", "at", "facing", "in", "positioned", "rotated"
    )

    // Java execute on 的全部合法关系（wiki“命令/execute § on”）；passengers 可能对应多个实体。
    private val ON_RELATIONS = setOf(
        "attacker", "controller", "leasher", "origin", "owner", "passengers", "target", "vehicle"
    )

    // 所有子命令关键字。用于判断"参数位置是否出现了关键字"——参数不可能是关键字，
    // 一旦出现说明该子命令参数缺失，借此把 `execute as if ...` 这类退化输入判为不完整而非吞掉下一个子命令。
    private val KEYWORDS = MODIFIERS + setOf("execute", "if", "unless", "run")

    // 放弃一条子命令后，"可以从中恢复解析"的关键字。注意此处不含 "execute"：
    // 中段再出现 execute 属于非法输入，不能当作可继续解析的锚点。
    private val RESUME_KEYWORDS = MODIFIERS + setOf("if", "unless", "run")

    // 坐标/方块位置在 token 层面是 3 个（x y z，如 `~ ~ ~`、`^ ^ ^`），因此占位符"<pos>"要展开成 3 个 token。
    private val POSITION_TOKENS = 3

    // 记分板整型全域（int 的最小值~最大值）。`if score @s <obj> matches <全域>` 可作"分数存在"判定：
    // 目标没有该记分项时该判定失败（execute.txt:1229-1230 的官方例子印证；execute需求 第十节 9）。
    private const val SCORE_FULL_RANGE = "-2147483648..2147483647"

    // 已知条件类型；不在此集合内即视为未知条件并放弃（链已断开，不做猜测）。
    private val KNOWN_CONDITIONS = setOf(
        "biome", "block", "blocks", "data", "dimension", "entity", "function",
        "items", "loaded", "predicate", "score", "slots", "stopwatch"
    )

    // Java 专有条件：基岩没有对应写法，只能保留 + 提醒（是否该"放弃"是 execute实例表 的规格冲突①，未裁决）。
    // 基岩 execute 只有 block/blocks/entity/score 四个条件；其余都是 Java 独有。
    private val JAVA_ONLY_CONDITIONS = setOf(
        "data", "items", "predicate", "function", "stopwatch", "loaded", "slots",
        "biome", "dimension"
    )

    /**
     * 解析 execute 前置命令（只解析、不转换条件）。
     *
     * @param prefix    用户在前置框输入的内容，可能带或不带开头的 "execute"
     * @param reminders 放弃/异常原因（中文）写回此列表
     * @return 保留下来的子命令 token 序列；不是合法 execute 前缀返回 null。
     *         `execute`（只有它）返回空列表，表示"合法但没有可保留的子命令"；
     *         空输入同样返回 null，因为空串并不是一个合法的 execute 前缀。
     */
    /**
     * 供网格逐步模拟使用的公开解析结果：修饰子命令原样 token，条件子命令带完整条件文本。
     * 顺序与输入一致；格式非法返回 null。
     */
    data class ExecutePart(val tokens: List<String>, val conditionText: String? = null)

    fun parseExecuteParts(
        prefix: String,
        reminders: MutableList<String> = mutableListOf()
    ): List<ExecutePart>? {
        val segs = parseSegments(prefix, reminders) ?: return null
        return segs.map { seg ->
            when (seg) {
                is Seg.Mod -> ExecutePart(seg.tokens)
                is Seg.Cond -> {
                    val tokens = buildList {
                        add(if (seg.unless) "unless" else "if")
                        add(seg.name)
                        addAll(seg.args)
                    }
                    ExecutePart(tokens, conditionText = tokens.joinToString(" "))
                }
            }
        }
    }

    fun parseExecutePrefix(prefix: String, reminders: MutableList<String>): List<String>? {
        val segs = parseSegments(prefix, reminders) ?: return null
        val kept = mutableListOf<String>()
        for (seg in segs) {
            when (seg) {
                is Seg.Mod -> kept.addAll(seg.tokens)
                is Seg.Cond -> {
                    kept.add(if (seg.unless) "unless" else "if")
                    kept.add(seg.name)
                    kept.addAll(seg.args)
                }
            }
        }
        return kept
    }

    /**
     * 解析 execute 前置命令，并把其中的条件子命令按 [direction] 互转。
     *
     * @return 转换后的完整前缀（以 `execute` 开头，不含 `run ...`）；非法前缀返回 null。
     *         `execute`（只有它）返回 "execute"。
     */
    fun convertExecutePrefix(
        prefix: String,
        direction: Direction,
        reminders: MutableList<String>,
        nbtSyntax: VersionDiff.NbtSyntax = VersionDiff.NbtSyntax.MODERN,
        versionTarget: VersionSpec? = null
    ): String? {
        val segs = parseSegments(prefix, reminders) ?: return null
        mergeSafetyNotice(segs, reminders)
        val out = mutableListOf("execute")
        var exec = ExecState(isPlayer = true, changed = false)
        for (seg in segs) {
            when (seg) {
                is Seg.Mod -> {
                    // 修饰子命令的选择器里可能写 nbt= / hasitem= / scores 的 =!（基岩独有）：
                    //  - Java->基岩：nbt= 换成 hasitem=
                    //  - 基岩->Java：hasitem= 换成 nbt=；scores 的 =! 拆成"紧跟这个 as 之后的逐项条件"
                    //    （Java 的选择器不支持 =!；拆出来后 @s 就是刚切过去的执行者，语义不变）
                    val toks = mutableListOf<String>()
                    val extra = mutableListOf<String>()
                    val selectorIndex = modifierSelectorIndex(seg.tokens)
                    seg.tokens.forEachIndexed { i, t ->
                        if (i == selectorIndex && t.startsWith("@")) {
                            val (conv, cond) = convertModifierSelector(
                                t, direction, reminders, nbtSyntax, versionTarget
                            )
                            toks.add(conv)
                            extra.addAll(cond)
                        } else {
                            toks.add(t)
                        }
                    }
                    val modName = seg.tokens.firstOrNull()
                    if (modName == "in" && toks.size > 1) {
                        toks[1] = convertDimension(toks[1], direction)
                    }
                    out.addAll(toks)
                    if (direction == Direction.JAVA_TO_BEDROCK && modName in setOf("on", "summon")) {
                        reminders.add(
                            "基岩 execute 没有 \"$modName\" 修饰（仅 Java 版）；已原样保留，基岩会解析失败。"
                        )
                    }
                    val positionOnly = modName in setOf(
                        "at", "positioned", "rotated", "facing", "anchored", "align", "in"
                    )
                    if (positionOnly && extra.isNotEmpty()) {
                        // 位置修饰后的 @s 仍是原执行者；把选择器里的否定条件放这里会判错对象
                        reminders.add(
                            "位置修饰子命令 \"$modName\" 的选择器带否定条件，Java 无法在不改变执行者的情况下表达，" +
                                "已忽略这些条件（位置筛选可能比原命令更宽）"
                        )
                    } else {
                        out.addAll(extra)
                    }
                    exec = applyModifier(toks, exec)
                }
                is Seg.Cond -> out.addAll(
                    convertCondition(seg, direction, exec, reminders, nbtSyntax, versionTarget)
                )
            }
        }
        return out.joinToString(" ")
    }

    /**
     * 对 execute 前缀里的原版物品/方块 ID 按目标版本做已知重命名改写与可用性提醒。
     * 覆盖 hasitem 的 `item=...`、NBT `id:"..."` 以及 Java `items ... <predicate>` 的开头 ID。
     */
    fun applyVanillaIdTargetPolicy(
        text: String,
        edition: com.tellraw.app.model.VanillaIdAvailability.Edition,
        versionTarget: VersionSpec?,
        reminders: MutableList<String>
    ): String {
        if (versionTarget == null || versionTarget == VersionSpec.LATEST) return text
        val expected = if (edition == com.tellraw.app.model.VanillaIdAvailability.Edition.JAVA)
            VersionSpec.Edition.JAVA else VersionSpec.Edition.BEDROCK
        if (versionTarget.edition != expected) return text
        val label = (if (expected == VersionSpec.Edition.JAVA) "Java " else "基岩 ") +
            versionTarget.parts.joinToString(".")
        val seen = mutableSetOf<String>()
        fun handle(rawId: String, kind: com.tellraw.app.model.VanillaIdAvailability.Kind): String {
            val rewritten = com.tellraw.app.model.VanillaIdAvailability.rewriteForTarget(
                rawId, edition, kind, versionTarget
            )
            val finalId = rewritten ?: rawId
            val key = "${kind.name}:$rawId->$finalId"
            if (seen.add(key)) {
                if (rewritten != null && rewritten != rawId) {
                    val kLabel = if (kind == com.tellraw.app.model.VanillaIdAvailability.Kind.ITEM) "物品" else "方块"
                    reminders.add("${kLabel} ID $rawId 已按目标版本改写为 $rewritten")
                }
                val issue = com.tellraw.app.model.VanillaIdAvailability.issue(
                    finalId, edition, kind, versionTarget
                )
                if (issue != null) {
                    val kLabel = if (kind == com.tellraw.app.model.VanillaIdAvailability.Kind.ITEM) "物品" else "方块"
                    reminders.add(
                        if (issue.removedAtLabel != null) {
                            "目标版本 $label 不支持$kLabel ${issue.id}（自 ${issue.removedAtLabel} 起已移除/更名）"
                        } else {
                            "目标版本 $label 尚未加入$kLabel ${issue.id}（从 ${issue.minLabel} 开始加入）"
                        }
                    )
                }
            }
            return finalId
        }
        var result = text
        result = Regex("(?i)(\\bitem=)([\"']?)([a-z0-9_:-]+)\\2").replace(result) { m ->
            val q = m.groupValues[2]
            m.groupValues[1] + q + handle(m.groupValues[3], com.tellraw.app.model.VanillaIdAvailability.Kind.ITEM) + q
        }
        result = Regex("(?i)(\\bid\\s*:\\s*)([\"'])([a-z0-9_:-]+)\\2").replace(result) { m ->
            val q = m.groupValues[2]
            m.groupValues[1] + q + handle(m.groupValues[3], com.tellraw.app.model.VanillaIdAvailability.Kind.ITEM) + q
        }
        // Java items entity <target> <slots> <predicate_spec>
        result = Regex("(?i)(\\bitems\\s+entity\\s+\\S+\\s+\\S+\\s+)([^\\s]+)").replace(result) { m ->
            val pred = m.groupValues[2]
            val bracket = pred.indexOf('[')
            val head = if (bracket >= 0) pred.substring(0, bracket) else pred
            val tail = if (bracket >= 0) pred.substring(bracket) else ""
            val rewrittenHead = if (head.startsWith("#") || head == "*" || head.startsWith("!") || head.isEmpty()) head
            else handle(head, com.tellraw.app.model.VanillaIdAvailability.Kind.ITEM)
            m.groupValues[1] + rewrittenHead + tail
        }
        // Java items block <x> <y> <z> <slots> <predicate_spec>
        result = Regex("(?i)(\\bitems\\s+block\\s+\\S+\\s+\\S+\\s+\\S+\\s+\\S+\\s+)([^\\s]+)").replace(result) { m ->
            val pred = m.groupValues[2]
            val bracket = pred.indexOf('[')
            val head = if (bracket >= 0) pred.substring(0, bracket) else pred
            val tail = if (bracket >= 0) pred.substring(bracket) else ""
            val rewrittenHead = if (head.startsWith("#") || head == "*" || head.startsWith("!") || head.isEmpty()) head
            else handle(head, com.tellraw.app.model.VanillaIdAvailability.Kind.ITEM)
            m.groupValues[1] + rewrittenHead + tail
        }
        return result
    }

    /**
     * 组合出最终命令：`<转换后的 execute 前缀> run <tellraw 命令>`（需求七.3"本 App 的产物是
     * 'execute 前缀 + tellraw 命令'这一整条命令"）。
     *
     * [convertedPrefix] 必须已含开头的 `execute`（[convertExecutePrefix] 的返回值满足此条件）。
     */
    fun composeTellrawCommand(convertedPrefix: String, tellrawCommand: String): String =
        "$convertedPrefix run $tellrawCommand"

    /**
     * 折进 / 合并守卫（本次修正 C；依据 execute需求 十.8、A5）。
     *
     * 把条件折进（合并进）选择器必须**同时**满足：
     *  ① 该区间内没有执行者变化（as / on / summon）；
     *  ② 没有执行点（坐标）变化（at / positioned / rotated / facing / anchored / align / in）；
     *  ③ 折后选中的是**同一个单一实体**。
     *
     * 本实现取最保守口径：只要同一 execute 链里出现**目标不一致的条件**（如 `if entity @s` 与
     * `if entity @a`），就判定"不能保证同一人"，**一律不合并**，只写一条提醒。
     * 反例：`execute as @a if entity @s if entity @a` —— @s 是执行者本人，@a 只要一人满足即可，
     * 二者不保证同一实体，禁止合并。（"宁可长不可错"）
     */
    private fun mergeSafetyNotice(segs: List<Seg>, reminders: MutableList<String>) {
        var execChanged = false
        var posChanged = false
        val targets = mutableListOf<String>()
        for (seg in segs) {
            when (seg) {
                is Seg.Mod -> when (seg.tokens.firstOrNull()) {
                    "as", "on", "summon" -> execChanged = true
                    "at", "positioned", "rotated", "facing", "anchored", "align", "in" -> posChanged = true
                }
                is Seg.Cond -> {
                    // 只关心"带目标的选择器类"条件：目标不一致就不可能合并成同一个单一实体。
                    // 归一化到选择器变量（去掉 [] 里的参数），这样 @s[tag=x] 与 @s[tag=y] 视为同一目标。
                    if (seg.name in setOf("entity", "items", "data", "score")) {
                        seg.args.firstOrNull { it.startsWith("@") || it == "*" }
                            ?.substringBefore('[')?.trim()
                            ?.let { targets.add(it) }
                    }
                }
            }
        }
        val distinct = targets.distinct()
        if (distinct.size <= 1) return
        val why = buildList {
            if (execChanged) add("链中有执行者变化")
            if (posChanged) add("链中有坐标变化")
        }
        reminders.add(
            "检测到多个条件的目标不一致（${distinct.joinToString("、")}）" +
                (if (why.isEmpty()) "" else "，" + why.joinToString("、")) +
                "；按修正 C 的三条件校验（无执行者变化 / 无坐标变化 / 同一单一实体）未通过，" +
                "**不做任何合并**（宁可长不可错）"
        )
    }

    /**
     * 基岩选择器里的"选择器级否定"（scores 的 `=!`、hasitem 的 quantity=0 等）转成 Java
     * 需要的命令级前置。
     *
     * @return Pair(Java 的 execute 前缀, 处理后的 tellraw 选择器)；无需转换返回 null。
     *         例：`@a[scores={n=!5}]` -> ("execute as @a unless entity @s[scores={n=5}]", "@s")
     */
    fun convertBedrockSelectorToJavaPrefix(
        selector: String,
        reminders: MutableList<String>
    ): Pair<String, String>? {
        val neg = bedrockSelectorNegation(selector, reminders, preferExecute = true) ?: return null
        val (asSelector, conditionTokens) = neg
        return "execute as $asSelector " + conditionTokens.joinToString(" ") to "@s"
    }

    /**
     * 拆出基岩选择器里"Java 无法用选择器表达、必须靠 execute"的部分。
     *
     * @return Pair(选择器本体（已去掉被拆出的参数，可能仍是 `@a[tag=x]` 这种）, 条件 token 列表)；
     *         没有需要拆出的内容时返回 null。
     *         例：`@a[tag=x,scores={n=!5}]` -> (`@a[tag=x]`, ["unless","entity","@s[scores={n=5}]"])
     *
     * 调用方负责：给"选择器本体"再过一遍目标版本的参数过滤，并把条件 token 折进 execute 前缀；
     * 若前缀里还要接用户自己写的前置命令，**用户写的在前，本结果接在其后**（execute需求 第十一节 9）。
     *
     * 正向"有某物品"**优先留在选择器里走 `nbt=`**（无论开关）；
     * 只有"选择器写不出的"（air / quantity=0 / 0..）或 1.20.5–1.21.4 的 equipment 谓词才拆进 execute。
     * [preferExecute] 保留参数以兼容旧调用，不再影响正向 hasitem 的去向。
     */
    fun bedrockSelectorNegation(
        selector: String,
        reminders: MutableList<String>,
        preferExecute: Boolean = false,
        nbtSyntax: VersionDiff.NbtSyntax = VersionDiff.NbtSyntax.MODERN
    ): Pair<String, List<String>>? {
        if (!selector.contains('[') || !selector.endsWith("]")) return null
        val varName = selector.substringBefore('[')
        val paramsPart = selector.substringAfter('[').dropLast(1)
        val params = ExecCondSupport.splitTopLevel(paramsPart, ',')

        val kept = mutableListOf<String>()
        val conditionTokens = mutableListOf<String>()
        var changed = false

        for (p in params) {
            val name = p.substringBefore('=').trim()
            when (name) {
                "scores" -> {
                    val content = p.substringAfter("scores=").trim().removeSurrounding("{", "}")
                    val pos = mutableListOf<String>()
                    val neg = mutableListOf<String>()
                    for (e in ExecCondSupport.splitTopLevel(content, ',')) {
                        val i = ExecCondSupport.indexOfTopLevel(e, '=')
                        if (i < 0) continue
                        val k = e.substring(0, i).trim()
                        val v = e.substring(i + 1).trim()
                        if (v.startsWith("!")) neg.add("$k=${v.substring(1)}") else pos.add("$k=$v")
                    }
                    if (pos.isNotEmpty()) kept.add("scores={${pos.joinToString(",")}}")
                    if (neg.isNotEmpty()) {
                        // 本次修正 D：`=!` 的口径 = "存在 ∧ ≠x"（execute需求 第十节 9）
                        conditionTokens.addAll(negatedScoreConditionTokens(neg, reminders))
                        changed = true
                    }
                }
                "hasitem" -> {
                    val value = p.substringAfter("hasitem=").trim()
                    val objects = parseHasitemValue(value)
                    if (objects == null) {
                        reminders.add("基岩 hasitem 结构无法解析，已原样保留：$p")
                        kept.add(p)
                        continue
                    }
                    // 正向"有某物品"首选 nbt=（能写进选择器就不要无谓地加 execute）；
                    // "选择器写不出的"（air / quantity=0 / 0..）才拆；
                    // 1.20.5–1.21.4 的 equipment 谓词不生效 -> 拆进 execute items。
                    val equipmentRerouted = VersionDiff.routesEquipmentViaItems(nbtSyntax) &&
                        objects.any { ExecCondSupport.isEquipmentLikeHasitem(it) }
                    if (!equipmentRerouted && objects.none { isNegationLikeHasitem(it) }) {
                        kept.add(p)
                        continue
                    }
                    if (equipmentRerouted) {
                        reminders.add(
                            "版本策略 1.20.5–1.21.4：armor/副手的选择器写法 nbt={equipment:…} 要 1.21.5 才生效" +
                                "（1.20.5–1.21.4 上它语法合法但永不匹配，实测），已把该条件改走 execute `items`"
                        )
                    }
                    changed = true
                    for (obj in objects) {
                        // 这里由调用方补 `as <varName>`，@s 指代正确
                        val conv = hasitemToJavaConditionTokens(
                            obj, enclosingUnless = false, target = "@s", reminders, nbtSyntax
                        )
                        if (conv == null) {
                            reminders.add("hasitem（$obj）无法回译成 Java 条件，已忽略该条件项目")
                        } else {
                            conditionTokens.addAll(conv)
                        }
                    }
                }
                else -> kept.add(p)
            }
        }

        if (!changed) return null
        val asSelector = if (kept.isEmpty()) varName else "$varName[${kept.joinToString(",")}]"
        return asSelector to conditionTokens
    }

    // ==================================================================
    //  解析为段落（修饰 / 条件）
    // ==================================================================

    private sealed class Seg {
        class Mod(val tokens: List<String>) : Seg()
        class Cond(val unless: Boolean, val name: String, val args: List<String>) : Seg()
    }

    private fun parseSegments(prefix: String, reminders: MutableList<String>): List<Seg>? {
        val tokens = tokenize(prefix) ?: return null
        if (tokens.isEmpty()) return null

        var idx: Int
        if (tokens[0] == "execute") {
            idx = 1
        } else if (tokens[0] in MODIFIERS) {
            idx = 0
        } else {
            return null
        }

        val segs = mutableListOf<Seg>()
        while (idx < tokens.size) {
            val name = tokens[idx]

            if (name == "run") {
                // 需求七.3 / 八【run】：输入里已有 run 时，只处理 run 之前的部分，
                // 之后的内容由本 App 依据"选择器 / 消息"两个输入框重新生成（原样丢弃并提醒）。
                val trailing = tokens.size - idx - 1
                if (trailing > 0) {
                    reminders.add(
                        if (tokens[idx + 1] == "tellraw") {
                            "输入里已包含 \"run tellraw …\"：已丢弃 run 之后的 $trailing 个 token，" +
                                "并按需求七.3 用选择器/消息框重新生成 tellraw（原内容不参与转换）"
                        } else {
                            "输入里已有 \"run\"：已丢弃 run 之后的 $trailing 个 token" +
                                "（需求八【run】：run 之后非空且不是 tellraw -> 直接丢弃）"
                        }
                    )
                }
                break
            }

            if (name in MODIFIERS) {
                val span = modifierSpan(tokens, idx)
                if (span != null) {
                    if (name == "on" && tokens.getOrNull(idx + 1) !in ON_RELATIONS) {
                        reminders.add(
                            "未知的 on 关系 \"${tokens.getOrNull(idx + 1)}\"；Java 只接受 " +
                                ON_RELATIONS.joinToString("/") + "，已原样保留"
                        )
                    }
                    segs.add(Seg.Mod(tokens.subList(idx, idx + span).toList()))
                    idx += span
                    continue
                }
                val resume = abandonAndResume(
                    tokens, idx, "修饰子命令 \"$name\" 参数不完整，已放弃", reminders
                ) ?: break
                idx = resume
                continue
            }

            if (name == "if" || name == "unless") {
                val condName = if (idx + 1 < tokens.size) tokens[idx + 1] else null
                if (condName != null && condName in KNOWN_CONDITIONS) {
                    val argCount = conditionArgCount(tokens, idx, condName)
                    if (argCount != null && idx + 2 + argCount <= tokens.size) {
                        segs.add(
                            Seg.Cond(
                                unless = name == "unless",
                                name = condName,
                                args = tokens.subList(idx + 2, idx + 2 + argCount).toList()
                            )
                        )
                        idx += 2 + argCount
                        continue
                    }
                    val resume = abandonAndResume(
                        tokens, idx, "条件子命令 \"$name $condName\" 参数不完整，已放弃", reminders
                    ) ?: break
                    idx = resume
                    continue
                }
                val reason = if (condName == null) {
                    "条件子命令 \"$name\" 后缺少条件类型，已放弃"
                } else {
                    "未知的条件类型 \"$condName\"（在 $name 之后），已放弃"
                }
                val resume = abandonAndResume(tokens, idx, reason, reminders) ?: break
                idx = resume
                continue
            }

            val resume = abandonAndResume(
                tokens, idx, "未知的子命令 \"$name\"，已放弃", reminders
            ) ?: break
            idx = resume
        }

        return segs
    }

    /**
     * 放弃 idx 处（含）的子命令后，寻找其后第一个可继续解析的已知关键字。
     * 返回 null 表示后缀里再没有已知关键字，调用方应结束解析。
     */
    private fun abandonAndResume(
        tokens: List<String>,
        idx: Int,
        message: String,
        reminders: MutableList<String>
    ): Int? {
        val resume = nextResumeIndex(tokens, idx + 1)
        val skipped = if (resume == null) tokens.size - idx - 1 else resume - idx - 1
        reminders.add("$message（跳过其后 $skipped 个 token），尝试从后续子命令继续解析")
        return resume
    }

    /** 从 from 起找第一个 RESUME_KEYWORDS 中的 token；找不到返回 null。 */
    private fun nextResumeIndex(tokens: List<String>, from: Int): Int? {
        var i = from
        while (i < tokens.size) {
            if (tokens[i] in RESUME_KEYWORDS) return i
            i++
        }
        return null
    }

    /**
     * 计算修饰子命令占用的 token 数（含关键字本身）。返回 null 表示参数不完整。
     */
    private fun modifierSpan(tokens: List<String>, idx: Int): Int? {
        val rest = tokens.size - idx - 1
        fun arg(i: Int): String? = if (idx + 1 + i < tokens.size) tokens[idx + 1 + i] else null

        return when (tokens[idx]) {
            "summon" -> when {
                rest < 1 || arg(0) in KEYWORDS -> null
                arg(1)?.trimStart()?.startsWith("{") == true -> 3
                else -> 2
            }

            "align", "anchored", "as", "at", "in", "on" ->
                if (rest >= 1 && arg(0) !in KEYWORDS) 2 else null

            "rotated" -> when {
                rest < 1 -> null
                arg(0) == "as" -> if (rest >= 2) 3 else null
                arg(0) in KEYWORDS -> null
                else -> if (rest >= 2) 3 else null
            }

            "facing" -> when {
                rest < 1 -> null
                arg(0) == "entity" -> if (rest >= 3) 4 else null
                arg(0) in KEYWORDS -> null
                else -> if (rest >= 3) 4 else null
            }

            "positioned" -> when {
                rest < 1 -> null
                arg(0) == "as" || arg(0) == "over" -> if (rest >= 2) 3 else null
                arg(0) in KEYWORDS -> null
                else -> if (rest >= 3) 4 else null
            }

            else -> null
        }
    }

    /**
     * 计算条件子命令除 "if/unless" 和条件名之外还需的参数个数。null 表示不完整。
     */
    private fun conditionArgCount(tokens: List<String>, idx: Int, condName: String): Int? {
        val source = if (idx + 2 < tokens.size) tokens[idx + 2] else null

        return when (condName) {
            "biome" -> POSITION_TOKENS + 1
            "block" -> POSITION_TOKENS + 1
            "blocks" -> POSITION_TOKENS * 3 + 1
            "loaded" -> POSITION_TOKENS
            // 参数个数一律按 execute.txt 的官方签名（JE 行）核对，不靠猜：
            //   predicate <predicate>            = 1
            //   dimension <dimension>            = 1
            //   entity <entities>                = 1
            //   function <name>                  = 1
            //   stopwatch <id> <range>           = 2
            "dimension", "entity", "function", "predicate" -> 1
            "stopwatch" -> 2
            // score：`<target> <targetObjective> matches <range>` 占 4 个；
            //        比较形式 `<target> <targetObjective> (=|<|<=|>|>=) <source> <sourceObjective>` 占 5 个
            "score" -> {
                val op = if (idx + 4 < tokens.size) tokens[idx + 4] else null
                if (op == "matches") 4 else 5
            }
            //   data block <source> <path>   = 1 + 3 + 1 = 5；data entity <source> <path> = 3
            // slots 是 Java 26.3 条件；按 execute.txt 的签名：
            //   slots entity <source> <slots>       = 3
            //   slots block <pos> <slots>           = 1 + 3 + 1 = 5
            "slots" -> when (source) {
                null -> null
                "block" -> 1 + POSITION_TOKENS + 1
                else -> 3
            }
            "data" -> when (source) {
                null -> null
                "block" -> 1 + POSITION_TOKENS + 1
                else -> 3
            }
            //   items block <source> <slots> <item_predicate>  = 1 + 3 + 1 + 1 = 6
            //   items entity <source> <slots> <item_predicate> = 4
            "items" -> when (source) {
                null -> null
                "block" -> 1 + POSITION_TOKENS + 1 + 1
                else -> 4
            }
            else -> null
        }
    }

    // ==================================================================
    //  执行者跟踪
    // ==================================================================

    private class ExecState(
        /** true=玩家, false=实体, null=无法确定（如 `on owner`）。 */
        val isPlayer: Boolean?,
        /** 整条链是否有过 as/on/summon。false 时执行者一定是玩家。 */
        val changed: Boolean
    )

    private fun applyModifier(tokens: List<String>, prev: ExecState): ExecState {
        return when (tokens[0]) {
            "as" -> ExecState(classifySelector(tokens[1], prev.isPlayer == true), true)
            "on" -> ExecState(null, true)          // owner/controller 可能是玩家，无法确定
            "summon" -> ExecState(false, true)      // summon 只能生成实体
            else -> prev                            // at/positioned/rotated/facing/anchored/in/align 只改坐标
        }
    }

    /**
     * 判断一个目标选择器（或玩家名）代表玩家还是实体。
     * 规则（execute需求 八）：玩家选择器且非 @r -> 玩家；type=player、或 @r[type=…] 只含 player -> 玩家；
     * @s -> 沿用当前执行者；其它 -> 实体；玩家名 -> 玩家。
     */
    private fun classifySelector(selector: String, currentIsPlayer: Boolean): Boolean? {
        val sel = selector.trim()
        if (!sel.startsWith("@")) return true // 玩家名
        val varName = sel.substringBefore('[')
        // 只取顶层参数里的 type=，避免把 scores={...,type=...} 内部的记分项当成实体类型
        val params = if ('[' in sel && sel.endsWith("]")) {
            ExecCondSupport.splitTopLevel(sel.substringAfter('[').dropLast(1), ',')
        } else emptyList()
        val typeVals = params.filter { it.trim().startsWith("type=") }
            .map { it.trim().substringAfter('=').trim().removeSurrounding("\"") }
        val hasNegPlayer = typeVals.any { it == "!player" || it == "!minecraft:player" }
        val nonPlayer = typeVals.filter { it != "player" && it != "minecraft:player" && !it.startsWith("!") }
        return when (varName) {
            "@a", "@p" -> true
            "@s" -> currentIsPlayer
            "@r" -> typeVals.isNotEmpty() && nonPlayer.isEmpty() && !hasNegPlayer
            "@e", "@n" -> typeVals.isNotEmpty() && nonPlayer.isEmpty() && !hasNegPlayer
            else -> null
        }
    }

    // ==================================================================
    //  条件转换
    // ==================================================================

    /** 条件转换结果。 */
    private sealed class CondOut {
        /** 已转换、或本来两版通用无需改动的 token。 */
        class Out(val tokens: List<String>) : CondOut()
        /** 无法转换：按需求十.5"实在不能转的才舍弃该子条件"丢弃这一条（其余继续）。 */
        object Drop : CondOut()
    }

    private fun originalTokens(cond: Seg.Cond): List<String> = buildList {
        add(if (cond.unless) "unless" else "if")
        add(cond.name)
        addAll(cond.args)
    }

    private fun dropAnd(reminders: MutableList<String>, reason: String): CondOut {
        reminders.add("$reason → 按需求十.5 舍弃该子条件（其余照常转换）")
        return CondOut.Drop
    }

    private fun convertCondition(
        cond: Seg.Cond,
        direction: Direction,
        exec: ExecState,
        reminders: MutableList<String>,
        nbtSyntax: VersionDiff.NbtSyntax = VersionDiff.NbtSyntax.MODERN,
        versionTarget: VersionSpec? = null
    ): List<String> {
        val out: CondOut = when (direction) {
            Direction.JAVA_TO_BEDROCK -> when (cond.name) {
                "items" -> convertItemsJavaToBedrock(cond, reminders)
                "score" -> convertScoreJavaToBedrock(cond, reminders)
                "data" -> convertDataJavaToBedrock(cond, exec, reminders)
                "entity" -> convertEntityJavaToBedrock(cond, reminders)
                else -> if (cond.name in JAVA_ONLY_CONDITIONS) {
                    reminders.add("子条件 \"${cond.name}\" 基岩无对应写法 → 按需求十.5 舍弃该条")
                    CondOut.Drop
                } else {
                    CondOut.Out(originalTokens(cond)) // block/blocks/entity/score 两版都有，原样保留
                }
            }
            Direction.BEDROCK_TO_JAVA -> when (cond.name) {
                "entity" -> {
                    // 保真路径里也可能带着老式 tag:{…} / components:{…} -> 统一按策略处理
                    val r = convertEntityBedrockToJava(cond, reminders, nbtSyntax)
                    if (r is CondOut.Out) CondOut.Out(applyVersionPolicy(r.tokens, nbtSyntax, reminders)) else r
                }
                // items/data/slots 本就是 Java 语法，目标版本即 Java，原样保留即正确；
                // 但要顺手把老式 tag:{…} 改写成数据组件写法（1.20.5 起 tag 失效）
                else -> CondOut.Out(applyVersionPolicy(originalTokens(cond), nbtSyntax, reminders))
            }
        }
        return when (out) {
            is CondOut.Out -> convertTypeIdsInTokens(out.tokens, direction, reminders, versionTarget)
            CondOut.Drop -> emptyList()
        }
    }

    // ==================================================================
    //  多命令 tag 方案
    // ==================================================================

    data class MultiCommandPlan(
        val commands: List<String>,
        val tags: List<String>,
        val warnings: List<String> = emptyList()
    )

    /**
     * 多命令 tag 方案：用多条命令复现“一条链同时满足多个 execute 条件”的结果。
     *
     * 判定口径（zh.minecraft.wiki“目标选择器”/“命令/execute”）：
     *  - `score @s <obj> matches <range>` -> 最终执行者选择器 `scores={<obj>=<range>}`；
     *  - `data entity @s {根复合标签}` -> `nbt={…}`；
     *  - `entity @s[<纯属性参数>]` -> 并进最终执行者选择器；`distance/dx/dy/dz`
     *    只在条件之前没有 at/positioned/rotated/facing/anchored/align/in 时折；
     *    `x/y/z`、`limit/sort/c` 一律走 tag；
     *  - `items`、`slots`、`block`、`blocks`、`biome`、`loaded`、`dimension`、
     *    `score` 的比较形式等逐条件 `run tag @s add <tag>`；
     *  - `predicate/function/stopwatch` 属顺序/随机/副作用敏感条件，走整链 tag；
     *  - `unless` 一律不折。
     *
     * 每个 tag 子命令都带上**该条件之前**写过的修饰子命令（as/at/positioned/on/...），
     * 条件之后的修饰不提前带。tag 永远加在最终执行者上，最终用
     * `execute as <带 tag 的最终执行者> run tellraw <原收信人>` 逐执行者发送；
     * 这样同一执行者必须满足全部条件，且纯条件下收信人集合/次数与原链一致。
     * 同一最终执行者被多个 base 分支命中时重复次数会合并（tag 优先策略，输出会警告）。
     * 单 as 链会把位置/维度修饰重放到 final；`@p/@n/@r` 否定、多个 as/on/summon 等无法保真时回退单链。
     * 条件之间还有修饰、或条件转换生成 as 时，退回整链 tag；`summon` 回退单链。
     * 目标版本缺少某条件时继续生成但明确标注“结果不等价”。
     */
    fun buildMultiCommandTagPlan(
        prefix: String,
        direction: Direction,
        tellrawTarget: String,
        tellrawJson: String,
        nbtSyntax: VersionDiff.NbtSyntax = VersionDiff.NbtSyntax.MODERN,
        @Suppress("UNUSED_PARAMETER") requireUnmergeable: Boolean = false,
        tagSuffix: String? = null,
        filterJavaSelector: ((String) -> String)? = null
    ): MultiCommandPlan? {
        val suffix = makeTagSuffix(tagSuffix)
        val warnings = mutableListOf<String>()
        if (hasConditionalRawtext(tellrawJson)) {
            warnings.add("消息含 Bedrock conditional with.rawtext；不进入多链 tag，保留原单链/条件结构")
            return null
        }
        val candidate = planRecipientCandidate(
            prefix, tellrawTarget, tellrawJson, direction, suffix, nbtSyntax, warnings, filterJavaSelector
        )
        if (candidate != null) {
            val message = planMessageSelectors(
                tellrawJson, direction, "tellraw_msg", suffix, nbtSyntax, warnings,
                filterJavaSelector
            )
            if (message.unsafe) return null
            return MultiCommandPlan(
                commands = candidate.pre + message.commands + candidate.finalLine +
                    candidate.cleanup + message.cleanup,
                tags = candidate.tags + message.tags,
                warnings = warnings.distinct()
            )
        }
        val recipient = planSelectorTag(
            tellrawTarget, direction, "tellraw_recv_$suffix", nbtSyntax, warnings,
            filterJavaSelector
        )
        val message = planMessageSelectors(
            tellrawJson, direction, "tellraw_msg", suffix, nbtSyntax, warnings,
            filterJavaSelector,
            prefixChangesExecutionContext(prefix) &&
                replayContext(prefix, listOf("__probe__")) == null
        )
        if (recipient.unsafe || message.unsafe) return null
        val executor = buildExecutorTagPlan(
            prefix, direction, recipient.selector, message.json,
            nbtSyntax, suffix, warnings
        )
        if (executor != null) {
            return MultiCommandPlan(
                commands = recipient.commands + message.commands +
                    executor.commands + recipient.cleanup + message.cleanup,
                tags = executor.tags + recipient.tags + message.tags,
                warnings = warnings.distinct()
            )
        }
        if (recipient.tags.isEmpty() && message.tags.isEmpty()) return null

        // 没有执行者 tag，但只要执行者链能在目标版本单链表达，就保留单链。
        val converted = convertExecutePrefix(prefix, direction, warnings, nbtSyntax) ?: return null
        val finalLine = if (converted.isBlank() || converted == "execute") {
            "tellraw ${recipient.selector} ${message.json}"
        } else {
            "$converted run tellraw ${recipient.selector} ${message.json}"
        }
        warnings.add("收信人/消息 selector 使用了 tag，但执行者链未拆 tag：已保留单链，请核对等价性")
        return MultiCommandPlan(
            commands = recipient.commands + message.commands + finalLine +
                recipient.cleanup + message.cleanup,
            tags = recipient.tags + message.tags,
            warnings = warnings.distinct()
        )
    }

    /**
     * 把原 execute 前缀里的修饰子命令重放到最终 tellraw：
     * - 只处理单个 as、且没有 on/summon 的常见链；
     * - 把 as 的选择器替换为带 tag 的最终执行者；
     * - 保留 at/positioned/rotated/facing/align/anchored/in 的原始顺序。
     */
    private fun finalContext(prefix: String, taggedExecutor: String): String? {
        val segs = parseSegments(prefix, mutableListOf()) ?: return null
        val mods = segs.filterIsInstance<Seg.Mod>()
        if (mods.any { it.tokens.firstOrNull() in setOf("on", "summon") }) return null
        val asMods = mods.filter { it.tokens.firstOrNull() == "as" }
        if (asMods.size != 1) return null
        val tokens = mutableListOf<String>()
        for (mod in mods) {
            if (mod.tokens.firstOrNull() == "as") {
                tokens.add("as")
                tokens.add(taggedExecutor)
            } else {
                tokens.addAll(mod.tokens)
            }
        }
        if (tokens.isEmpty()) return null
        return "execute ${tokens.joinToString(" ")}"
    }

    /** 用原 execute 修饰序列重放上下文，并用 tag 过滤最终执行者；summon 不能重放。 */
    private fun replayContext(segs: List<Seg>, tags: List<String>): String? {
        if (segs.any { it is Seg.Mod && it.tokens.firstOrNull() == "summon" }) return null
        val mods = segs.filterIsInstance<Seg.Mod>()
        if (mods.isEmpty() || tags.isEmpty()) return null
        val tokens = mods.flatMap { it.tokens }
        val filter = tags.joinToString(",") { "tag=$it" }
        return "execute ${tokens.joinToString(" ")} if entity @s[$filter]"
    }

    private fun replayContext(prefix: String, tags: List<String>): String? =
        parseSegments(prefix, mutableListOf())?.let { replayContext(it, tags) }

    /** summon 之后的位置/维度修饰可以重放；summon 本身不能重放。 */
    private fun postSummonContext(prefix: String, taggedExecutor: String): String? {
        val segs = parseSegments(prefix, mutableListOf()) ?: return null
        val lastSummon = segs.indexOfLast { it is Seg.Mod && it.tokens.firstOrNull() == "summon" }
        if (lastSummon < 0) return null
        val after = segs.drop(lastSummon + 1).filterIsInstance<Seg.Mod>()
            .filter { it.tokens.firstOrNull() in POSITION_MODIFIERS }
            .flatMap { it.tokens }
        return if (after.isEmpty()) "execute as $taggedExecutor"
        else "execute as $taggedExecutor ${after.joinToString(" ")}"
    }

    private fun hasPositionModifier(segs: List<Seg>): Boolean =
        segs.any { it is Seg.Mod && it.tokens.firstOrNull() in POSITION_MODIFIERS }

    private fun buildExecutorTagPlan(
        prefix: String,
        direction: Direction,
        tellrawTarget: String,
        tellrawJson: String,
        nbtSyntax: VersionDiff.NbtSyntax,
        suffix: String,
        warnings: MutableList<String>
    ): MultiCommandPlan? {
        val parseReminders = mutableListOf<String>()
        val rawSegs = parseSegments(prefix, parseReminders) ?: return null
        if (rawSegs.filterIsInstance<Seg.Cond>().size < 2) return null
        val target = tellrawTarget.trim()
        val replayProbe = replayContext(prefix, listOf("__probe__")) ?: postSummonContext(prefix, "__probe__")
        val canReplayContext = replayProbe != null
        val positionChanges = prefixChangesExecutionContext(prefix)
        if (!target.startsWith("@") ||
            (targetRequiresOriginalContext(target) && !canReplayContext && positionChanges)
        ) {
            return null
        }

        warnings.addAll(parseReminders)

        // 先把修饰子命令里的选择器互转；转换产生的额外条件（如基岩 scores=!）
        // 插在该修饰子命令之后，保持与单链转换相同的顺序。
        val steps = mutableListOf<Seg>()
        for (seg in rawSegs) {
            when (seg) {
                is Seg.Cond -> steps.add(seg)
                is Seg.Mod -> {
                    val toks = mutableListOf<String>()
                    var extra = emptyList<String>()
                    val selectorIndex = modifierSelectorIndex(seg.tokens)
                    seg.tokens.forEachIndexed { i, t ->
                        if (i == selectorIndex && t.startsWith("@")) {
                            val (conv, cond) = convertModifierSelector(t, direction, warnings, nbtSyntax)
                            toks.add(conv)
                            extra = cond
                        } else {
                            toks.add(t)
                        }
                    }
                    val positionOnly = seg.tokens.firstOrNull() in POSITION_MODIFIERS
                    if (positionOnly && extra.isNotEmpty()) {
                        warnings.add(
                            "位置修饰子命令 \"${seg.tokens.firstOrNull()}\" 的选择器带否定条件，无法在不改变执行者的情况下表达，" +
                                "tag 方案已忽略这些条件（与单链一致，结果不等价）"
                        )
                        extra = emptyList()
                    }
                    steps.add(Seg.Mod(toks))
                    if (extra.isNotEmpty()) {
                        val parsed = parseSegments("execute " + extra.joinToString(" "), warnings)
                            ?: return null
                        steps.addAll(parsed.filterIsInstance<Seg.Cond>())
                    }
                }
            }
        }

        val conds = steps.filterIsInstance<Seg.Cond>()
        if (conds.size < 2) return null
        val mods = steps.filterIsInstance<Seg.Mod>()

        // summon 每次生成新实体；逐条件 tag 会重复 summon，改用整链 tag（只生成一次）。
        if (mods.any { it.tokens.firstOrNull() == "summon" }) {
            return buildWholeChainTagPlan(
                prefix, direction, tellrawTarget, tellrawJson, warnings, nbtSyntax, suffix,
                "链含 summon，逐条件拆分会在每条命令重复生成实体"
            )
        }
        // in / 位置修饰能否重放由 replayContext 决定；无法重放时仍可走 as@e + in 的简化 final。

        val asMods = mods.filter { it.tokens.firstOrNull() == "as" }
        val asCount = asMods.size
        // 没有 as 时执行者是命令源，tag @s 在命令方块/控制台无效；回退单链。
        if (asCount == 0) return null
        val hasOn = mods.any { it.tokens.firstOrNull() == "on" }
        val executorChanged = hasOn || asCount > 1

        // 任何会重新抽取执行者/位置的修饰选择器（@r/@p/@n、limit/sort）都必须整链。
        if (mods.any { modifierNeedsWholeChain(it) }) {
            return buildWholeChainTagPlan(
                prefix, direction, tellrawTarget, tellrawJson, warnings, nbtSyntax, suffix,
                "修饰子命令选择器含 @r/@p/@n/limit/sort，逐条件 tag 会重新抽取执行者/位置"
            )
        }
        // predicate/function/stopwatch 有随机/副作用/时序；逐条件拆开会改变求值次数或顺序。
        val orderSensitive = setOf("function", "predicate", "stopwatch")
        if (conds.any { it.name in orderSensitive }) {
            return buildWholeChainTagPlan(
                prefix, direction, tellrawTarget, tellrawJson, warnings, nbtSyntax, suffix,
                "条件含 predicate/function/stopwatch，逐条件求值会改变随机/副作用/时序"
            )
        }

        var seenCondition = false
        var modifierAfterCondition = false
        for (step in steps) {
            when (step) {
                is Seg.Cond -> seenCondition = true
                is Seg.Mod -> if (seenCondition) modifierAfterCondition = true
            }
        }
        if (modifierAfterCondition) {
            return buildWholeChainTagPlan(
                prefix, direction, tellrawTarget, tellrawJson, warnings, nbtSyntax, suffix,
                "检测到条件之间还有 as/on/at/... 修饰，无法逐条件求交"
            )
        }

        val simpleBaseOnly = asCount == 1 && !executorChanged
        val base = asMods.firstOrNull()?.tokens?.getOrNull(1)
        if (simpleBaseOnly && (base == null || !base.startsWith("@"))) return null
        val executorBase = if (simpleBaseOnly) base!! else "@e"

        var finalExecutor = executorBase
        var folded = 0
        var posChanged = false
        var exec = ExecState(isPlayer = true, changed = false)
        val prefixMods = mutableListOf<List<String>>()
        val tagEntries = mutableListOf<Pair<List<String>, List<String>>>()

        for (step in steps) {
            when (step) {
                is Seg.Mod -> {
                    prefixMods.add(step.tokens)
                    if (step.tokens.firstOrNull() in POSITION_MODIFIERS) posChanged = true
                    exec = applyModifier(step.tokens, exec)
                }
                is Seg.Cond -> {
                    val condWarnings = mutableListOf<String>()
                    val tokens = convertCondition(step, direction, exec, condWarnings, nbtSyntax)
                    warnings.addAll(condWarnings)
                    if (tokens.isEmpty()) {
                        if (condWarnings.isEmpty()) {
                            warnings.add("条件 ${step.name} 在目标版本无对应写法，已跳过（tag 方案不等价）")
                        } else {
                            warnings.add("条件 ${step.name} 已被舍弃：多命令 tag 方案结果与原命令不等价")
                        }
                        continue
                    }
                    if (tokens.contains("as")) {
                        return buildWholeChainTagPlan(
                            prefix, direction, tellrawTarget, tellrawJson, warnings, nbtSyntax, suffix,
                            "条件转换生成了额外的 as，无法逐条件求交"
                        )
                    }
                    val foldParam = selectorFoldParam(step, tokens, posChanged)
                    if (foldParam != null) {
                        val merged = appendSelectorParam(finalExecutor, foldParam)
                        if (merged != null) {
                            finalExecutor = merged
                            folded++
                            continue
                        }
                    }
                    tagEntries.add(tokens to prefixMods.flatten())
                }
            }
        }

        if (tagEntries.isEmpty() || tagEntries.size + folded < 2) return null

        val tags = tagEntries.indices.map { "tellraw_a${it + 1}_$suffix" }
        val commands = mutableListOf<String>()
        tagEntries.forEachIndexed { index, (tokens, prefixTokens) ->
            val head = if (prefixTokens.isEmpty()) {
                "execute"
            } else {
                "execute ${prefixTokens.joinToString(" ")}"
            }
            commands.add("$head ${tokens.joinToString(" ")} run tag @s add ${tags[index]}")
        }
        val executorWithTags = appendSelectorParam(
            finalExecutor, tags.joinToString(",") { "tag=$it" }
        ) ?: return null
        val dimension = lastInDimension(prefix)
        val finalExecute = if (hasPositionModifier(steps)) {
            replayContext(steps, tags) ?: "execute as $executorWithTags"
        } else {
            "execute as $executorWithTags"
        }
        commands.add("$finalExecute run tellraw $target $tellrawJson")
        tags.forEach { tag ->
            val cleanup = "tag ${withTags(executorBase, listOf(tag))} remove $tag"
            commands.add(
                if (dimension != null) "execute in $dimension run $cleanup" else cleanup
            )
        }

        if (maySelectNonPlayer(target)) {
            warnings.add(
                "最终 tellraw 目标 $target 可能包含非玩家；原版 tellraw 只接受玩家，非玩家会导致命令失败" +
                    "（选择器已按你的要求原样保留，未强制过滤）。"
            )
        }
        if (executorChanged || target != "@s") {
            warnings.add(
                "tag 方案按最终执行者合并重复执行：同一最终执行者被多个 base 分支命中时，tellraw 次数可能减少" +
                    "（你选择的 tag 优先策略）。"
            )
        }
        if (folded > 0) {
            warnings.add("可折进最终执行者选择器的条件已折叠；其余条件拆成 tag（${tags.joinToString()}）")
        }
        warnings.add(
            "逐条件 tag 对纯条件是等价交集；含 predicate/function/stopwatch 等顺序敏感条件时已自动走整链。"
        )
        return MultiCommandPlan(commands, tags, warnings)
    }

    /**
     * 整链 tag：保留完整的转换后 execute 前缀，只打一次 tag 到最终执行者；
     * 最终再用 `execute as @e[tag] run tellraw ...` 逐最终执行者执行 tellraw。
     * 这样同一执行者满足全部条件才发，且尽量保留原链的执行次数（同最终执行者仍会合并）。
     */
    private fun buildWholeChainTagPlan(
        prefix: String,
        direction: Direction,
        tellrawTarget: String,
        tellrawJson: String,
        warnings: MutableList<String>,
        nbtSyntax: VersionDiff.NbtSyntax,
        tagSuffix: String?,
        reason: String
    ): MultiCommandPlan? {
        val target = tellrawTarget.trim()
        val canReplayContext = (replayContext(prefix, listOf("__probe__"))
            ?: postSummonContext(prefix, "__probe__")) != null
        val positionChanges = prefixChangesExecutionContext(prefix)
        if (!target.startsWith("@") ||
            (targetRequiresOriginalContext(target) && !canReplayContext && positionChanges)
        ) {
            return null
        }
        val warningStart = warnings.size
        val converted = convertExecutePrefix(prefix, direction, warnings, nbtSyntax) ?: return null
        if (converted.isBlank()) return null
        if (warnings.drop(warningStart).any { it.contains("舍弃") || it.contains("无对应") }) {
            warnings.add("整链 tag 方案结果与原命令不等价：目标版本缺少某些条件")
        }

        val suffix = makeTagSuffix(tagSuffix)
        val tag = "tellraw_all_$suffix"
        val withTag = withTags("@e", listOf(tag))
        val dimension = lastInDimension(prefix)
        val cleanup = "tag $withTag remove $tag"
        val convertedSegs = parseSegments(converted, mutableListOf()).orEmpty()
        val finalExecute = if (hasPositionModifier(convertedSegs) || converted.contains("summon")) {
            replayContext(convertedSegs, listOf(tag))
                ?: postSummonContext(converted, withTag)
                ?: "execute as $withTag"
        } else {
            "execute as $withTag"
        }
        val commands = listOf(
            "$converted run tag @s add $tag",
            "$finalExecute run tellraw $target $tellrawJson",
            if (dimension != null) "execute in $dimension run $cleanup" else cleanup
        )
        warnings.add(
            "执行者链使用整链 tag（$tag）：$reason；原链条件顺序/短路保持，所有命令必须按顺序执行，中途停止会残留 tag"
        )
        warnings.add(
            "tag 方案按最终执行者合并重复执行：同一最终执行者被多个 base 分支命中时，tellraw 次数可能减少" +
                "（你选择的 tag 优先策略）。"
        )
        if (maySelectNonPlayer(target)) {
            warnings.add(
                "最终 tellraw 目标 $target 可能包含非玩家；原版 tellraw 只接受玩家，非玩家会导致命令失败" +
                    "（选择器已按你的要求原样保留，未强制过滤）。"
            )
        }
        return MultiCommandPlan(commands, listOf(tag), warnings)
    }

    private data class RecipientCandidatePlan(
        val pre: List<String>,
        val finalLine: String,
        val cleanup: List<String>,
        val tags: List<String>
    )

    private data class SelectorTagResult(
        val selector: String,
        val commands: List<String>,
        val cleanup: List<String>,
        val tags: List<String>,
        val unsafe: Boolean = false
    )

    private data class MessageTagResult(
        val json: String,
        val commands: List<String>,
        val cleanup: List<String>,
        val tags: List<String>,
        val unsafe: Boolean = false
    )

    /**
     * 收信人/消息内 selector 的按需 tag：
     * 只把目标版本选择器表达不了的否定条件拆成 execute 条件，命中实体打 tag，
     * selector 改写为 base[tag=...]（@p/@n/@r 改写为 @e[tag=...] 避免二次抽样）。
     */
    /**
     * @p/@n/@r 收信人带否定条件时，先抽样一个 candidate，再对 candidate 做条件判断。
     * 这样不会变成“先筛全部再随机”。
     */
    private fun hasConditionalRawtext(json: String): Boolean {
        val root = runCatching { JsonParser.parseString(json) }.getOrNull() ?: return false
        fun scan(el: com.google.gson.JsonElement): Boolean {
            return when {
                el.isJsonArray -> el.asJsonArray.any { scan(it) }
                el.isJsonObject -> {
                    val o = el.asJsonObject
                    val with = o.get("with")
                    (with != null && with.isJsonObject && with.asJsonObject.has("rawtext")) ||
                        o.entrySet().any { scan(it.value) }
                }
                else -> false
            }
        }
        return scan(root)
    }

    private fun planRecipientCandidate(
        prefix: String,
        target: String,
        tellrawJson: String,
        direction: Direction,
        suffix: String,
        nbtSyntax: VersionDiff.NbtSyntax,
        warnings: MutableList<String>,
        filterJavaSelector: ((String) -> String)? = null
    ): RecipientCandidatePlan? {
        if (direction != Direction.BEDROCK_TO_JAVA) return null
        val raw = target.trim()
        val varName = raw.substringBefore('[')
        if (varName !in setOf("@p", "@n", "@r")) return null
        val (base, condTokens) = bedrockSelectorNegation(raw, warnings, nbtSyntax = nbtSyntax)
            ?: return null
        if (condTokens.isEmpty() || !base.startsWith("@")) return null
        val filteredBase = filterJavaSelector?.invoke(base)?.trim()?.takeIf { it.startsWith("@") } ?: base
        val cand = "tellraw_cand_$suffix"
        val recv = "tellraw_recv_$suffix"
        val pre = listOf(
            if (prefix.isBlank()) "tag $filteredBase add $cand"
            else "$prefix run tag $filteredBase add $cand",
            if (prefix.isBlank()) "execute as @e[tag=$cand] ${condTokens.joinToString(" ")} run tag @s add $recv"
            else "$prefix as @e[tag=$cand] ${condTokens.joinToString(" ")} run tag @s add $recv"
        )
        val finalLine = if (prefix.isBlank()) {
            "tellraw @e[tag=$recv] $tellrawJson"
        } else {
            "$prefix run tellraw @e[tag=$recv] $tellrawJson"
        }
        warnings.add("收信人 $raw 使用 candidate 预采样 tag：先抽一个目标，再判断否定条件")
        return RecipientCandidatePlan(
            pre = pre,
            finalLine = finalLine,
            cleanup = listOf(
                "tag @e[tag=$cand] remove $cand",
                "tag @e[tag=$recv] remove $recv"
            ),
            tags = listOf(cand, recv)
        )
    }

    private fun planSelectorTag(
        selector: String,
        direction: Direction,
        tag: String,
        nbtSyntax: VersionDiff.NbtSyntax,
        warnings: MutableList<String>,
        filterJavaSelector: ((String) -> String)? = null
    ): SelectorTagResult {
        val original = selector.trim()
        val filteredOriginal = if (direction == Direction.BEDROCK_TO_JAVA) {
            filterJavaSelector?.invoke(original)?.trim()?.takeIf { it.startsWith("@") } ?: original
        } else original
        val unchanged = SelectorTagResult(filteredOriginal, emptyList(), emptyList(), emptyList())
        if (direction != Direction.BEDROCK_TO_JAVA) return unchanged
        if (!original.startsWith("@")) return unchanged
        val neg = bedrockSelectorNegation(original, warnings, nbtSyntax = nbtSyntax) ?: return unchanged
        val (base, condTokens) = neg
        if (condTokens.isEmpty() || !base.startsWith("@")) return unchanged
        val unsafe = SelectorTagResult(original, emptyList(), emptyList(), emptyList(), unsafe = true)
        if (original.startsWith("@s")) {
            warnings.add("selector $original 的否定条件无法安全打 tag，保留原选择器")
            return unsafe
        }
        // @p/@n/@r、距离/坐标、limit/sort 会二次抽样或依赖原执行上下文；不硬拆。
        if (selectorNeedsOriginalContext(original)) {
            warnings.add("selector $original 依赖原执行位置/随机/数量，未拆 tag")
            return unsafe
        }
        if (condTokens.contains("as")) {
            warnings.add("selector $original 的条件转换生成了 as，无法安全打 tag")
            return unsafe
        }
        val filteredBase = filterJavaSelector?.invoke(base)?.trim().orEmpty().ifEmpty { base }
        if (!filteredBase.startsWith("@")) return unsafe
        val baseVar = filteredBase.substringBefore('[')
        if (baseVar == "@s") return unsafe
        val finalBase = if (baseVar in setOf("@p", "@n", "@r")) "@e" else filteredBase
        val taggedSelector = appendSelectorParam(finalBase, "tag=$tag") ?: return unchanged
        val command = "execute as $filteredBase ${condTokens.joinToString(" ")} run tag @s add $tag"
        val cleanup = "tag ${appendSelectorParam(finalBase, "tag=$tag") ?: return unchanged} remove $tag"
        warnings.add("selector $original 的目标版本否定条件已拆 tag：$tag")
        return SelectorTagResult(
            selector = taggedSelector,
            commands = listOf(command),
            cleanup = listOf(cleanup),
            tags = listOf(tag)
        )
    }

    /** 递归改写 tellraw 消息 JSON 内所有 selector 组件。 */
    private fun planMessageSelectors(
        json: String,
        direction: Direction,
        tagPrefix: String,
        suffix: String,
        nbtSyntax: VersionDiff.NbtSyntax,
        warnings: MutableList<String>,
        filterJavaSelector: ((String) -> String)? = null,
        requiresOriginalContext: Boolean = false
    ): MessageTagResult {
        val root = try {
            JsonParser.parseString(json)
        } catch (e: Exception) {
            warnings.add("tellraw 消息 JSON 无法解析，消息内 selector 未处理")
            return MessageTagResult(json, emptyList(), emptyList(), emptyList())
        }
        val commands = mutableListOf<String>()
        val cleanup = mutableListOf<String>()
        val tags = mutableListOf<String>()
        var changed = false
        var unsafe = false
        var index = 0

        fun visit(element: JsonElement) {
            when {
                element.isJsonObject -> {
                    val obj = element.asJsonObject
                    val selectorEl = obj.get("selector")
                    if (selectorEl != null && selectorEl.isJsonPrimitive && selectorEl.asJsonPrimitive.isString) {
                        val raw = selectorEl.asString
                        val tag = "${tagPrefix}_${index}_$suffix"
                        if (requiresOriginalContext && selectorNeedsOriginalContext(raw)) {
                            warnings.add("消息 selector $raw 依赖原执行位置/随机；tag 方案回退")
                            unsafe = true
                            return
                        }
                        val plan = planSelectorTag(
                            raw, direction, tag, nbtSyntax, warnings,
                            filterJavaSelector
                        )
                        if (plan.selector != raw) {
                            obj.addProperty("selector", plan.selector)
                            changed = true
                        }
                        if (plan.unsafe) unsafe = true
                        if (plan.tags.isNotEmpty()) {
                            commands.addAll(plan.commands)
                            cleanup.addAll(plan.cleanup)
                            tags.addAll(plan.tags)
                            index++
                        }
                    }
                    obj.entrySet().forEach { visit(it.value) }
                }
                element.isJsonArray -> element.asJsonArray.forEach { visit(it) }
            }
        }
        visit(root)
        if (!changed && tags.isEmpty()) {
            return MessageTagResult(json, emptyList(), emptyList(), emptyList(), unsafe)
        }
        return MessageTagResult(root.toString(), commands, cleanup, tags, unsafe)
    }

    /**
     * 命令方块链锚定：第一块在下方，后续每块向上，执行前回到第一块坐标。
     * 第 i 行使用 positioned ~ ~-i ~，让所有 tag 命令的初始执行位置一致。
     */
    fun anchorCommandChain(commands: List<String>): List<String> {
        return commands.mapIndexed { index, raw ->
            val line = raw.trim()
            if (line.isEmpty()) return@mapIndexed raw
            val pos = if (index == 0) "~ ~ ~" else "~ ~-$index ~"
            when {
                line == "execute" -> "execute positioned $pos"
                line.startsWith("execute ") ->
                    "execute positioned $pos " + line.removePrefix("execute ").trimStart()
                line.startsWith("tellraw") ||
                    line.startsWith("tag ") ||
                    line.startsWith("say ") ->
                    "execute positioned $pos run $line"
                else -> line
            }
        }
    }

    private fun makeTagSuffix(tagSuffix: String?): String {
        val raw = tagSuffix ?: java.lang.Long.toString(System.nanoTime(), 36).takeLast(6)
        // Java tag 名只允许 -+._A-Za-z0-9；这里统一只保留字母数字下划线。
        return raw.filter { it.isLetterOrDigit() || it == '_' }.ifEmpty { "tag" }
    }

    /** 最终/清理命令必须回到原链最后显式 in 的维度，否则 selectors/tag 找不到实体。 */
    private fun lastInDimension(prefix: String): String? {
        val parts = parseExecuteParts(prefix, mutableListOf()) ?: return null
        return parts.lastOrNull { it.tokens.firstOrNull() == "in" }?.tokens?.getOrNull(1)
    }

    private fun selectorHasSpatialParams(selector: String): Boolean {
        if ('[' !in selector || !selector.endsWith("]")) return false
        val body = selector.substringAfter('[').dropLast(1)
        return ExecCondSupport.splitTopLevel(body, ',')
            .map { it.substringBefore('=').trim() }
            .any { it in setOf("x", "y", "z", "distance", "dx", "dy", "dz") }
    }

    /** @r/@p/@n、limit/sort 会在每条命令里重新抽取执行者/位置，不能逐条件 tag。 */
    private fun baseNeedsWholeChain(selector: String?): Boolean {
        if (selector == null) return false
        val varName = selector.substringBefore('[').trim()
        if (varName in setOf("@r", "@p", "@n")) return true
        if ('[' !in selector || !selector.endsWith("]")) return false
        val body = selector.substringAfter('[').dropLast(1)
        return ExecCondSupport.splitTopLevel(body, ',')
            .map { it.substringBefore('=').trim() }
            .any { it in setOf("limit", "sort", "c") }
    }

    /** 修饰子命令里凡是会重新抽样执行者/位置的 selector 都要求整链。 */
    private fun modifierNeedsWholeChain(mod: Seg.Mod): Boolean {
        val tokens = mod.tokens
        if (tokens.firstOrNull() in setOf("at", "positioned", "rotated", "facing")) return true
        val selector = when (tokens.firstOrNull()) {
            "as" -> tokens.getOrNull(1)
            else -> null
        }
        return baseNeedsWholeChain(selector)
    }

    /** 收信人是否依赖原执行位置/随机/选择数量；这类目标无法用独立 final execute 保证同一上下文。 */
    private fun prefixChangesExecutionContext(prefix: String): Boolean =
        parseExecuteParts(prefix, mutableListOf())?.any {
            it.tokens.firstOrNull() in setOf("at", "positioned", "align", "anchored", "in")
        } == true

    private fun targetRequiresOriginalContext(selector: String): Boolean {
        val varName = selector.trim().substringBefore('[')
        if (varName in setOf("@p", "@n", "@r", "@c", "@v", "@initiator")) return true
        if (selectorHasSpatialParams(selector)) return true
        if ('[' !in selector || !selector.endsWith("]")) return false
        val body = selector.substringAfter('[').dropLast(1)
        return ExecCondSupport.splitTopLevel(body, ',')
            .map { it.substringBefore('=').trim() }
            .any { it in setOf("limit", "sort", "c") }
    }

    private fun selectorNeedsOriginalContext(selector: String): Boolean {
        val varName = selector.substringBefore('[').trim()
        if (varName in setOf("@s", "@p", "@n", "@r")) return true
        if (selectorHasSpatialParams(selector)) return true
        if ('[' !in selector || !selector.endsWith("]")) return false
        val body = selector.substringAfter('[').dropLast(1)
        return ExecCondSupport.splitTopLevel(body, ',')
            .map { it.substringBefore('=').trim() }
            .any { it in setOf("limit", "sort", "c") }
    }

    /** 这个收信人选择器是否可能选到非玩家（@a/@p 是玩家；@e/@n/@r/@c/@v/@initiator 不一定）。 */
    private fun maySelectNonPlayer(selector: String): Boolean {
        val v = selector.trim().substringBefore('[')
        return v !in setOf("@a", "@p", "@s")
    }

    /**
     * 能等价折进收信人选择器时返回参数串；否则 null（走 tag）。
     * 只处理 Java 输出的原生条件（score/data/entity）；items/slots/位置/函数等返回 null。
     */
    private fun selectorFoldParam(
        cond: Seg.Cond,
        convertedTokens: List<String>,
        posChanged: Boolean
    ): String? {
        if (cond.unless) return null
        return when (cond.name) {
            "score" -> {
                if (convertedTokens.size != 6 || convertedTokens[1] != "score") return null
                if (convertedTokens[2] != "@s" || convertedTokens[4] != "matches") return null
                "scores={${convertedTokens[3]}=${convertedTokens[5]}}"
            }
            "data" -> {
                if (convertedTokens.size != 5 || convertedTokens[1] != "data") return null
                if (convertedTokens[2] != "entity" || convertedTokens[3] != "@s") return null
                val nbt = convertedTokens[4].trim()
                if (!nbt.startsWith("{") || !nbt.endsWith("}")) return null
                "nbt=$nbt"
            }
            "entity" -> {
                if (convertedTokens.size != 3 || convertedTokens[1] != "entity") return null
                val selector = convertedTokens[2]
                if (!selector.startsWith("@s[") || !selector.endsWith("]")) return null
                val body = selector.substringAfter('[').dropLast(1)
                if (body.isBlank() || "hasitem=" in body) return null
                val params = ExecCondSupport.splitTopLevel(body, ',')
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                // limit/sort/c 是“选几个/按什么排序”，不是实体属性；x/y/z 会改变选择器原点，
                // 折进收信人选择器会影响其它参数/后续条件，必须走 tag。
                if (params.any {
                        it.substringBefore('=').trim() in setOf("limit", "sort", "c", "x", "y", "z")
                    }
                ) {
                    return null
                }
                val spatial = setOf("distance", "dx", "dy", "dz")
                if (posChanged && params.any { it.substringBefore('=').trim() in spatial }) return null
                // predicate= 在选择器里和 execute if predicate 的执行上下文不完全一致，保守地不折。
                if (params.any { it.substringBefore('=').trim() == "predicate" }) return null
                params.joinToString(",")
            }
            else -> null
        }
    }

    /**
     * 把参数并进选择器；scores 合并，tag 可重复，其余同名参数冲突时返回 null（调用方改走 tag）。
     */
    private fun appendSelectorParam(selector: String, param: String): String? {
        if (param.isBlank()) return selector
        val varName = selector.substringBefore('[').trim()
        if (!varName.startsWith("@")) return null
        val existing = if ('[' in selector && selector.endsWith("]")) {
            ExecCondSupport.splitTopLevel(selector.substringAfter('[').dropLast(1), ',')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toMutableList()
        } else {
            mutableListOf()
        }

        for (p in ExecCondSupport.splitTopLevel(param, ',')) {
            val entry = p.trim()
            if (entry.isEmpty()) continue
            val key = entry.substringBefore('=').trim()
            if (key == "scores") {
                val newContent = entry.substringAfter("scores=").trim().removeSurrounding("{", "}")
                val newEntries = ExecCondSupport.splitTopLevel(newContent, ',')
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                val idx = existing.indexOfFirst { it.startsWith("scores=") }
                if (idx >= 0) {
                    val oldContent = existing[idx].substringAfter("scores=").trim().removeSurrounding("{", "}")
                    val oldEntries = ExecCondSupport.splitTopLevel(oldContent, ',')
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                    val oldKeys = oldEntries.map { it.substringBefore('=').trim() }.toSet()
                    if (newEntries.any { it.substringBefore('=').trim() in oldKeys }) return null
                    existing[idx] = "scores={${(oldEntries + newEntries).joinToString(",")}}"
                } else {
                    existing.add("scores={${newEntries.joinToString(",")}}")
                }
            } else if (key == "tag") {
                existing.add(entry)
            } else {
                if (existing.any { it.substringBefore('=').trim() == key }) return null
                existing.add(entry)
            }
        }
        return if (existing.isEmpty()) varName else "$varName[${existing.joinToString(",")}]"
    }

    private fun withTags(selector: String, tags: List<String>): String {
        val params = tags.joinToString(",") { "tag=$it" }
        return if (selector.endsWith("]")) {
            selector.dropLast(1) + "," + params + "]"
        } else {
            "$selector[$params]"
        }
    }

    // ---------------------- Java -> 基岩 ----------------------

    /** `if|unless items entity <target> <slots> <item_predicate>` -> `if|unless entity <target>[hasitem=…]` */
    private fun convertItemsJavaToBedrock(cond: Seg.Cond, reminders: MutableList<String>): CondOut {
        val args = cond.args
        if (args.size < 4) return dropAnd(reminders, "items 参数不完整")
        if (args[0] != "entity") {
            return dropAnd(reminders, "if/unless items 的 block 形式基岩 hasitem 无法承载")
        }
        val target = args[1]
        val slots = args[2]
        val predicateRaw = args[3]
        if (target == "*") return dropAnd(reminders, "items 的目标 * (所有被追踪实体) 基岩无对应")
        val pred = ExecCondSupport.parseJavaPredicate(predicateRaw)
        if (pred.reason != null) return dropAnd(reminders, "物品谓词无法映射到 hasitem：${pred.reason}")
        pred.damage?.let {
            reminders.add(
                "物品谓词里的 damage 组件（有耐久物品的已损耗耐久）已写成基岩的 data=$it" +
                    "（数据组件.txt:569 / 谓词.txt:10-12）；若该物品不是有耐久的物品，基岩 data 的含义不同，请自行核对"
            )
        }
        val (loc, slot, err) = ExecCondSupport.javaSlotsToHasitem(slots, reminders)
        if (err != null) return dropAnd(reminders, "Java 槽位无法映射到 hasitem：$err")

        // 多槽位（通配/未定具体槽位）+ 数量约束：Java 是"存在某槽满足"（或关系），
        // 基岩 hasitem 是"且"、无法逐槽展开表达"或"（execute需求 第十节 13）。
        val multiSlot = slot == null
        var dropQuantity = false
        if (multiSlot && pred.count != null) {
            if (pred.count.startsWith("{")) {
                val hasZeroMin = Regex("min\\s*:\\s*0\\b").containsMatchIn(pred.count)
                if (hasZeroMin) {
                    // 含 0 的区间：保留"含 0"语义（0..N -> quantity=0..N）
                    reminders.add(
                        "多槽位近似：Java \"items … $slots $predicateRaw\" 是\"存在某槽满足\"（或关系），" +
                            "基岩 hasitem 是\"且\"、其 quantity 是\"该栏所有槽位的总量\"，二者不等价" +
                            "（execute需求 第十节 7/11）；已按 quantity=${ExecCondSupport.quantityForPredicate(pred)} 输出" +
                            "（区间含 0，保留\"含 0\"语义），请自行核对"
                    )
                } else {
                    // 非 0 起始区间：基岩的 quantity 是"该栏总量"，与 Java 的"堆叠数"不同义，
                    // 按裁决一并放开为"该栏里有这个物品"（不写 quantity）
                    dropQuantity = true
                    reminders.add(
                        "多槽位 + 非 0 起始区间，无法逐槽表达：原语义 Java \"$predicateRaw\" 中的 " +
                            "[${if (pred.countNegated) "!" else ""}count~${pred.count}] ＝ \"某一个槽的堆叠数落在该区间\"" +
                            "（多槽位之间是或关系）；基岩 hasitem 的 quantity 是\"该栏所有槽位的总量\"、语义不同，" +
                            "已退化为\"该栏里有这个物品\"（不写 slot、不写 quantity），请自行核对"
                    )
                }
            } else {
                dropQuantity = true
                val orig = if (pred.countNegated) "!count=${pred.count}" else "count=${pred.count}"
                reminders.add(
                    "多槽位 + 具体数量，无法逐槽表达：原语义 Java \"$predicateRaw\" 中的 [$orig] ＝ " +
                        "\"某一个槽正好 ${pred.count} 个\"（多槽位之间是或关系）；基岩 hasitem 为且关系、" +
                        "无法展开\"或\"，已退化为\"该栏里有这个物品\"（不写 slot、不写 quantity）"
                )
            }
        }
        val obj = ExecCondSupport.hasitemFromJavaPredicate(pred, loc, slot, dropQuantity = dropQuantity)
            ?: return dropAnd(reminders, "物品谓词无法映射到 hasitem")

        // 极性：unless + 无数量约束 = "没有该物品" -> 基岩 quantity=0（execute需求 A5/C18）
        // 但仅限单一执行者：对 @a/@e 而言，基岩 quantity=0 选择“某一个没有该物品的目标”，
        // 与 Java "没有任何目标有该物品" 量词不同。
        if (cond.unless && pred.count == null) {
            if (target != "@s" && !target.startsWith("@s[")) {
                return dropAnd(
                    reminders,
                    "\"unless items\" 的目标不是单一执行者 @s：基岩 quantity=0 会选择\"某一个没有该物品的目标\"，" +
                        "与 Java 的\"所有目标都没有\"量词不同，已舍弃该条件"
                )
            }
            reminders.add("\"没有该物品\"已用基岩 quantity=0 表示（execute需求 A5/C18）")
            return foldEntity("if", target, "hasitem={$obj,quantity=0}")
        }
        val kw = if (cond.unless) "unless" else "if"
        return foldEntity(kw, target, "hasitem={$obj}")
    }

    /** `if|unless score <target> <obj> matches <range>` -> `if|unless entity <target>[scores={<obj>=<range>}]` */
    private fun convertScoreJavaToBedrock(cond: Seg.Cond, reminders: MutableList<String>): CondOut {
        val args = cond.args
        // 比较形式（= < <= > >= 目标 记分项）：Java/基岩语法一致，原样保留
        if (args.size != 4) return CondOut.Out(originalTokens(cond))
        val target = args[0]
        // 非选择器（玩家名/UUID/*）：基岩也支持 matches 形式，原样保留
        if (!target.startsWith("@")) return CondOut.Out(originalTokens(cond))
        val objective = args[1]
        val range = args[3]
        val kw = if (cond.unless) "unless" else "if"
        return CondOut.Out(listOf(kw, "entity", foldParam(target, "scores={$objective=$range}")))
    }

    /**
     * `if|unless entity <sel>[nbt={…}]` -> `if|unless entity <sel>[hasitem=…]`（第十节【有/无某物品】）。
     *
     * 一次只支持一个 NBT 主片段（特别提醒.txt:5）：同一条件里多个 `nbt=` 会合成一个 hasitem 数组（AND）；
     * 其余参数原样保留。极性同 data：unless + 无数量 = "没有该物品" -> 基岩 `quantity=0`；
     * "该槽为空"（airExistence）则基岩用 `item=air`、极性翻转。
     */
    private fun convertEntityJavaToBedrock(cond: Seg.Cond, reminders: MutableList<String>): CondOut {
        val sel = cond.args.firstOrNull() ?: return dropAnd(reminders, "entity 条件缺少目标")
        if (!sel.startsWith("@") || !sel.contains('[') || !sel.endsWith("]")) {
            return CondOut.Out(originalTokens(cond))
        }
        val varName = sel.substringBefore('[')
        val paramsPart = sel.substringAfter('[').dropLast(1)

        val kept = mutableListOf<String>()
        val hasitemObjs = mutableListOf<String>()
        val extraParams = mutableListOf<String>()
        val unsupported = linkedSetOf<String>()
        var airExistence = false
        var sawNbt = false
        for (p in ExecCondSupport.splitTopLevel(paramsPart, ',')) {
            val name = p.substringBefore('=').trim()
            if (name != "nbt") {
                kept.add(p)
                continue
            }
            sawNbt = true
            val nbt = p.substringAfter("nbt=").trim()
            val mapping = ExecCondSupport.nbtToHasitemItems(nbt, reminders)
            if (mapping.airExistence) airExistence = true
            hasitemObjs.addAll(mapping.items)
            val parsed = SnbtLite.parseCompoundBody(nbt.trim().removeSurrounding("{", "}"))
            if (parsed != null) {
                for ((k, v) in parsed) {
                    when (k) {
                        "Tags" -> (v as? SnbtLite.Value.ListV)?.items?.forEach { item ->
                            (item as? SnbtLite.Value.Str)?.v?.takeIf { it.isNotBlank() }
                                ?.let { extraParams.add("tag=$it") }
                        }
                        "CustomName" -> (v as? SnbtLite.Value.Str)?.v?.let {
                            extraParams.add("name=" + quoteSelectorValue(SnbtLite.plainText(it)))
                        }
                        "Team" -> unsupported.add("Team（基岩无队伍）")
                        "Inventory", "SelectedItem", "equipment", "Items", "HandItems",
                        "ArmorItems", "item", "body_armor_item" -> Unit
                        else -> unsupported.add(k)
                    }
                }
            }
        }
        if (!sawNbt) return CondOut.Out(originalTokens(cond))
        if (unsupported.isNotEmpty()) {
            return dropAnd(
                reminders,
                "entity 条件里的 ${unsupported.joinToString("、")} 基岩无法用选择器表达"
            )
        }
        if (hasitemObjs.isEmpty() && extraParams.isEmpty()) {
            reminders.add("entity 条件里的 nbt 全部无法映射到基岩选择器")
            return dropAnd(reminders, "entity 条件的内容已全部舍弃")
        }
        if (airExistence && extraParams.isNotEmpty()) {
            return dropAnd(reminders, "nbt 同时包含空气槽与 Tags/CustomName，基岩极性无法保真")
        }
        if (cond.unless && hasitemObjs.isNotEmpty() && extraParams.isNotEmpty()) {
            return dropAnd(reminders, "unless + 物品 + Tags/CustomName 的合取取反无法保真")
        }

        val hasitem = if (hasitemObjs.size == 1) {
            "{${hasitemObjs[0]}}"
        } else {
            "[${hasitemObjs.joinToString(",") { "{$it}" }}]"
        }
        var kw = if (cond.unless) "unless" else "if"
        val params = mutableListOf<String>()
        params.addAll(kept)
        params.addAll(extraParams)
        if (hasitemObjs.isNotEmpty()) {
            if (extraParams.isEmpty() && airExistence) {
                if (kept.isNotEmpty()) {
                    return dropAnd(
                        reminders,
                        "nbt 的空气槽存在性条件与选择器参数 ${kept.joinToString(",")} 同时取反时无法保持分组，已舍弃该条件"
                    )
                }
                kw = if (cond.unless) "if" else "unless"
                params.add("hasitem=$hasitem")
                reminders.add(
                    "空气法极性：Java \"${if (cond.unless) "unless" else "if"} entity …\" 表示该槽位" +
                        (if (cond.unless) "没有物品（空）" else "有物品") +
                        "，已转成基岩 \"$kw entity …[hasitem={item=air}]\"（基岩 item=air 表示该槽为空）"
                )
            } else if (cond.unless && extraParams.isEmpty()) {
                if (kept.isNotEmpty()) {
                    return dropAnd(
                        reminders,
                        "\"unless + 物品 + 其他选择器参数 ${kept.joinToString(",")}\"语义为 NOT(全部同时成立)，基岩单个选择器无法表达，已舍弃该条件"
                    )
                }
                if (hasitemObjs.size > 1) {
                    return dropAnd(reminders, "\"unless + 多个 nbt\"语义为 NOT(全部同时成立)，基岩 hasitem 数组是且关系、无法表达")
                }
                if ("quantity=" in hasitemObjs[0]) {
                    return dropAnd(reminders, "\"unless + 带数量的 nbt\"无法用基岩 quantity=0 表达")
                }
                kw = "if"
                params.add("hasitem={${hasitemObjs[0]},quantity=0}")
                reminders.add("\"没有该物品\"已用基岩 quantity=0 表示（execute需求 A5/C18）")
            } else {
                params.add("hasitem=$hasitem")
            }
        }
        if (params.isEmpty()) return dropAnd(reminders, "entity 条件的内容已全部舍弃")
        return CondOut.Out(listOf(kw, "entity", "$varName[${params.joinToString(",")}]"))
    }

    /** `if|unless data entity <target> <nbt>` -> `if|unless entity <target>[hasitem=…]` */
    private fun quoteSelectorValue(v: String): String =
        if (v.any { it.isWhitespace() || it == ',' || it == ']' || it == '[' || it == '"' }) {
            "\"" + v.replace("\"", "\\\"") + "\""
        } else v

    private fun convertDataJavaToBedrock(
        cond: Seg.Cond,
        exec: ExecState,
        reminders: MutableList<String>
    ): CondOut {
        val args = cond.args
        if (args.size < 3) return dropAnd(reminders, "data 参数不完整")
        if (args[0] != "entity") {
            return dropAnd(reminders, "if/unless data 的 block/storage 形式基岩 hasitem 无法承载")
        }
        val target = args[1]
        val nbt = args[2]
        if (target == "*") return dropAnd(reminders, "data 的目标 * (所有被追踪实体) 基岩无对应")
        val mapping = ExecCondSupport.nbtToHasitemItems(nbt, reminders)
        // Tags / CustomName 也能用基岩选择器表达；Team 与其余键无法表达 -> 整条条件丢弃（避免放宽语义）。
        val extraParams = mutableListOf<String>()
        val unsupported = linkedSetOf<String>()
        val parsed = SnbtLite.parseCompoundBody(nbt.trim().removeSurrounding("{", "}"))
        if (parsed != null) {
            for ((k, v) in parsed) {
                when (k) {
                    "Tags" -> (v as? SnbtLite.Value.ListV)?.items?.forEach { item ->
                        (item as? SnbtLite.Value.Str)?.v?.takeIf { it.isNotBlank() }
                            ?.let { extraParams.add("tag=$it") }
                    }
                    "CustomName" -> (v as? SnbtLite.Value.Str)?.v?.let {
                        val plain = SnbtLite.plainText(it)
                        extraParams.add("name=" + quoteSelectorValue(plain))
                    }
                    "Team" -> unsupported.add("Team（基岩无队伍）")
                    "Inventory", "SelectedItem", "equipment", "Items", "HandItems",
                    "ArmorItems", "item", "body_armor_item" -> Unit
                    else -> unsupported.add(k)
                }
            }
        }
        if (unsupported.isNotEmpty()) {
            return dropAnd(
                reminders,
                "data 条件里的 ${unsupported.joinToString("、")} 基岩无法用选择器表达"
            )
        }
        if (mapping.items.isEmpty() && extraParams.isEmpty()) {
            return dropAnd(reminders, "data 条件里没有可映射到基岩的键")
        }
        if (mapping.airExistence && extraParams.isNotEmpty()) {
            return dropAnd(reminders, "data 条件同时包含空气槽与 Tags/CustomName，基岩极性无法保真")
        }
        if (nbt.contains("SelectedItem") && exec.isPlayer != true) {
            if (exec.isPlayer == false) {
                reminders.add("执行者被判定为实体，SelectedItem（玩家主手）对实体无效；基岩侧仍写 location=slot.weapon.mainhand")
            } else {
                reminders.add("执行者身份无法确定（on / 未知选择器），SelectedItem 是否适用待确认")
            }
        }
        // 2026-09-27 实测（Java 26.2）：玩家的主手在 SelectedItem 里，equipment.mainhand **对玩家不成立**；
        // 只有副手/头盔等仍在 equipment.offhand / equipment.head 里。
        if (nbt.contains("equipment") && nbt.contains("mainhand") && exec.isPlayer == true) {
            reminders.add(
                "注意：实测（Java 26.2）玩家的主手在 SelectedItem 里，equipment.mainhand 对玩家**不成立**" +
                    "（那是怪物的写法）。这里按你写的 equipment.mainhand 原样转换，若目标是玩家请改用 SelectedItem"
            )
        }
        val params = extraParams.toMutableList()
        if (mapping.items.isNotEmpty()) {
            val hasitem = if (mapping.items.size == 1) {
                "{${mapping.items[0]}}"
            } else {
                "[${mapping.items.joinToString(",") { "{$it}" }}]"
            }
            params.add("hasitem=$hasitem")
        }
        if (extraParams.isNotEmpty()) {
            reminders.add("data 条件里的 Tags/CustomName 已转成基岩 tag=/name=")
        }
        // 空气法极性（execute需求 第十节 15）：基岩 hasitem={item=air} 本身表示"该槽是空的"，
        // 因此 Java 的 unless（该槽为空）要换成基岩 if；Java 的 if（该槽有物品）要换成基岩 unless。
        var kw = if (cond.unless) "unless" else "if"
        if (mapping.airExistence) {
            kw = if (cond.unless) "if" else "unless"
            reminders.add(
                "空气法极性：Java \"${if (cond.unless) "unless" else "if"} data …\" 表示该槽位" +
                    (if (cond.unless) "没有物品（空）" else "有物品") +
                    "，已转成基岩 \"$kw entity …[hasitem={item=air}]\"（基岩 item=air 表示该槽为空）"
            )
        }
        return foldEntity(kw, target, params.joinToString(","))
    }

    /**
     * 把基岩 scores 的 `=!` 项转成 Java 条件 token。
     *
     * 口径（目标选择器.txt:464/470 + **2026-09-27 游戏内实测**）：
     * `k=!v` = "分数存在 ∧ 分数 ≠ v"，多项就是**逐项做这个判断再 AND**。
     *  - 每项：`if score @s k matches <全域> unless score @s k matches v`
     *    （未设置时 `<全域>` 判定失败 → 排除"分数不存在"的目标；`v` 可为区间如 `1..5`）
     *
     * 【实测纠正】原来多项用的是 `unless entity @s[scores={…}]`（= NOT(全部同时成立)，
     * execute需求 第八节② 的裁决）。实测用例：`tt=10`（已设置）、`tt2` 未设置 时，
     * 基岩 `scores={tt=!10,tt2=!5}` **不命中** —— 只有"逐项 AND"读法才会不命中，
     * "NOT(全部同时成立)"读法会命中。所以按逐项 AND 实现（文档读法）。
     *
     * 前提：@s 指代正确（调用方需保证已有 `as <选择器>` 或当前执行者即目标）。
     */
    private fun negatedScoreConditionTokens(
        neg: List<String>,
        reminders: MutableList<String>
    ): List<String> {
        val out = mutableListOf<String>()
        for (item in neg) {
            val i = ExecCondSupport.indexOfTopLevel(item, '=')
            if (i < 0) continue
            val k = item.substring(0, i).trim()
            val v = item.substring(i + 1).trim()
            out.addAll(
                listOf(
                    "if", "score", "@s", k, "matches", SCORE_FULL_RANGE,
                    "unless", "score", "@s", k, "matches", v
                )
            )
        }
        reminders.add(
            "scores 的每项 \"!\" 按\"分数存在 ∧ ≠该值\"**逐项**转换后再 AND（目标选择器.txt:464/470；" +
                "2026-09-27 游戏内实测确认：tt=10 而 tt2 未设置时基岩 scores={tt=!10,tt2=!5} 不命中 -> " +
                "是逐项语义，不是 NOT(全部同时成立)）"
        )
        return out
    }

    /**
     * 把条件折进 `if|unless entity <target>`。
     * target 是选择器 -> `if entity @…[...]`；target 是玩家名/UUID -> 补 `as <target>` 包装，
     * 让 `@s` 有指代（需求 3 的"必须加 as/@s 包装"）。
     */
    private fun foldEntity(kw: String, target: String, param: String): CondOut {
        return if (target.startsWith("@")) {
            CondOut.Out(listOf(kw, "entity", foldParam(target, param)))
        } else {
            // 玩家名/UUID 目标：不能 `as <name>` 再测 @s，否则后续条件会换成该玩家。
            // 选择器 name= 能保持原执行者；Bedrock 支持 name=。
            CondOut.Out(
                listOf(
                    kw, "entity",
                    foldParam(
                        "@e",
                        "type=player,name=" + quoteSelectorValue(target) + "," + param
                    )
                )
            )
        }
    }

    // ---------------------- 基岩 -> Java ----------------------

    /**
     * `if|unless entity <sel>[hasitem=… / scores={x=!…}]` -> Java 条件。
     * hasitem 折成 `if/unless data|items`；scores 的 `=!` 用反极性的 entity 条件表达；
     * 无法转换的部分按需求十.5 舍弃（只丢那一个参数）并提醒。
     */
    private fun convertEntityBedrockToJava(
        cond: Seg.Cond,
        reminders: MutableList<String>,
        nbtSyntax: VersionDiff.NbtSyntax = VersionDiff.NbtSyntax.MODERN
    ): CondOut {
        if (cond.args.size < 1) return dropAnd(reminders, "entity 条件缺少目标")
        val selector = cond.args[0]
        if (!selector.startsWith("@") || !selector.contains('[')) return CondOut.Out(originalTokens(cond))
        val varName = selector.substringBefore('[')
        val paramsPart = selector.substringAfter('[').dropLast(1)
        val params = ExecCondSupport.splitTopLevel(paramsPart, ',')

        val kept = mutableListOf<String>()
        val extra = mutableListOf<List<String>>()
        for (p in params) {
            val name = p.substringBefore('=').trim()
            when (name) {
                "hasitem" -> {
                    val objs = parseHasitemValue(p.substringAfter("hasitem=").trim())
                    if (objs == null) {
                        reminders.add("hasitem 结构无法解析，已舍弃该参数")
                        continue
                    }
                    if (objs.size > 1 && cond.unless) {
                        // unless entity @s[hasitem=[{A},{B}]] = NOT(A∧B)，Java 无法用顺序条件表达
                        return dropAnd(reminders, "\"unless + hasitem 数组\"语义为 NOT(A∧B)，Java 无可对应写法")
                    }
                    if (objs.size > 1 && varName != "@s") {
                        // 数组要求同一个目标同时满足 A 和 B；拆成多条 if items entity @a 会允许不同目标各满足一项
                        return dropAnd(
                            reminders,
                            "\"hasitem 数组\"要求同一个目标同时满足全部项目；Java 对 $varName 这类多目标选择器" +
                                "无法保持同一实体约束，已舍弃该条件"
                        )
                    }
                    for (obj in objs) {
                        // 条件目标用选择器本身（可能是 @a 等），不能一律折成 @s（修正 C：同一单一实体）
                        val conv = hasitemToJavaConditionTokens(obj, cond.unless, varName, reminders, nbtSyntax)
                        if (conv == null) reminders.add("hasitem（$obj）无法回译成 Java 条件，已舍弃该参数")
                        else extra.add(conv)
                    }
                }
                "scores" -> {
                    val content = p.substringAfter("scores=").trim().removeSurrounding("{", "}")
                    val pos = mutableListOf<String>()
                    val neg = mutableListOf<String>()
                    for (e in ExecCondSupport.splitTopLevel(content, ',')) {
                        val i = ExecCondSupport.indexOfTopLevel(e, '=')
                        if (i < 0) continue
                        val k = e.substring(0, i).trim()
                        val v = e.substring(i + 1).trim()
                        if (v.startsWith("!")) neg.add("$k=${v.substring(1)}") else pos.add("$k=$v")
                    }
                    if (pos.isNotEmpty()) kept.add("scores={${pos.joinToString(",")}}")
                    if (neg.isNotEmpty()) {
                        if (cond.unless && neg.size > 1) {
                            // ¬(a≠1 ∧ b≠2) = (a=1 ∨ 缺失) ∨ (b=2 ∨ 缺失)，顺序条件无法表达
                            return dropAnd(
                                reminders,
                                "\"unless entity\" 与多个 scores=! 叠加无法用 Java 顺序条件精确表达，已舍弃该条件"
                            )
                        }
                        // 目标就是执行者 @s、且不叠加 unless 时，可以精确表达：逐项"存在 ∧ ≠值"再 AND
                        // （2026-09-27 实测确认基岩就是逐项语义）。
                        // 其余情况（目标是别的选择器 / 叠加 unless）无法用顺序条件精确表达 -> 退化为
                        // 反极性的 entity 条件并提醒。
                        if (!cond.unless && varName == "@s") {
                            extra.add(negatedScoreConditionTokens(neg, reminders))
                        } else {
                            if (varName != "@s") reminders.add(
                                "scores 条件的目标是 $varName（非单一执行者 @s），无法逐项加\"分数存在 ∧ ≠值\"判定，" +
                                    "改用反极性 entity 条件近似（语义可能包含\"分数不存在\"）"
                            )
                            if (cond.unless) reminders.add(
                                "unless 与 scores=! 叠加无法用顺序条件精确表达，保留反极性 entity 形式（语义近似）"
                            )
                            val kw = if (cond.unless) "if" else "unless"
                            extra.add(listOf(kw, "entity", "$varName[scores={${neg.joinToString(",")}}]"))
                        }
                    }
                }
                else -> kept.add(p)
            }
        }

        val result = mutableListOf<List<String>>()
        val mergedHasitem = kept.isNotEmpty() && extra.isNotEmpty() && extra.all {
            it.size == 6 && it[0] == "if" && it[1] == "items" && it[2] == "entity" && it[3] == varName
        }
        if (mergedHasitem) {
            // 同一目标的其余选择器参数必须并进 items entity 的目标选择器，
            // 不能拆成 `if entity @e[type=z] if items entity @e ...`（两个 @e 可被不同实体分别满足）。
            val targetWithParams = "$varName[${kept.joinToString(",")}]"
            result.addAll(extra.map { toks -> toks.toMutableList().also { it[3] = targetWithParams } })
        } else {
            if (kept.isNotEmpty()) {
                result.add(listOf(if (cond.unless) "unless" else "if", "entity", "$varName[${kept.joinToString(",")}]"))
            }
            result.addAll(extra)
        }
        if (cond.unless && result.size > 1) {
            // ¬(A∧B) 无法用 Java 的顺序条件（¬A∧¬B）表达
            return dropAnd(
                reminders,
                "\"unless entity\" 含多个可拆分条件：Java 顺序条件只能表达 ¬A∧¬B，无法表达 ¬(A∧B)，已舍弃该条件"
            )
        }
        return if (result.isEmpty()) dropAnd(reminders, "entity 条件的内容已全部舍弃") else CondOut.Out(result.flatten())
    }

    /**
     * 基岩 hasitem 对象 -> Java 条件 token。
     * 特定槽位 -> `if|unless items entity <target> <slots> <pred>`；
     * 不限槽位 -> `if|unless data entity @s {Inventory:[…]}`（data 只接受单一实体）。
     * quantity=0（或 0..）：本项目语义为"没有"，极性翻转用 unless。
     *
     * [target] 是条件原本的目标选择器：`@s`（执行者）或 `@a` 等。
     * 不能一律写成 `@s`，否则会把"@a 里的某人"错误折成"执行者本人"（修正 C：同一单一实体）。
     */
    private fun hasitemToJavaConditionTokens(
        obj: String,
        enclosingUnless: Boolean,
        target: String,
        reminders: MutableList<String>,
        nbtSyntax: VersionDiff.NbtSyntax = VersionDiff.NbtSyntax.MODERN
    ): List<String>? {
        val h = ExecCondSupport.parseHasitemObject(obj)
        if (h.reason != null) {
            reminders.add("hasitem（$obj）无法解析：${h.reason}，已舍弃该条件项目（其余照常转换）")
            return null
        }
        val itemId = h.item!!

        // LEGACY（<1.20.5 没有 execute items，execute.txt:1259）：空槽也无法用 nbt 表达 -> 舍弃 + 提醒
        if (nbtSyntax == VersionDiff.NbtSyntax.LEGACY && ExecCondSupport.stripNs(itemId) == "air") {
            reminders.add(
                "按\"旧版\"策略：你的版本没有 execute items（1.20.5 才加入），且 item=air（表示该槽为空）" +
                    "也无法用 nbt 表达，已舍弃该条件项目"
            )
            return null
        }

        // ---- 空气法：基岩 item=air 表示"该槽位是空的"（execute需求 第十节 15）----
        if (ExecCondSupport.stripNs(itemId) == "air") {
            return airHasitemToJavaTokens(obj, h, enclosingUnless, target, reminders)
        }

        // quantity=0.. = "当前条件项目不做过滤"（目标选择器.txt:607；2026-09-27 游戏内实测确认：
        // 有 5 颗钻石时同样匹配）-> 条件形同虚设，**去掉它**才是等价转换（不是"没有该物品"）。
        val quantity = h.quantity
        if (quantity == "0..") {
            reminders.add(
                "基岩 \"$obj\" 的 quantity=0.. 表示\"当前条件项目不做过滤\"（目标选择器.txt:607，" +
                    "2026-09-27 实测：有 5 颗钻石时同样匹配）——条件形同虚设，" +
                    "已按等价转换去掉该条件（去掉后不再限制目标，与基岩一致），请自行核对"
            )
            return emptyList()
        }
        // "没有该物品"判定：quantity=0
        val meansNone = quantity == "0"
        val negate = if (meansNone) !enclosingUnless else enclosingUnless
        val kw = if (negate) "unless" else "if"

        // LEGACY（<1.20.5 没有 execute items，execute.txt:1259）-> 改用 nbt 形式的 data 条件
        if (nbtSyntax == VersionDiff.NbtSyntax.LEGACY) {
            // quantity=0 表示"没有该物品"：nbt 里不能写 count:0（那是"永不匹配"），
            // 要把数量约束去掉、用存在性 + unless 表达（这正是旧版能写的）
            val objForNbt = if (meansNone) {
                ExecCondSupport.splitTopLevel(obj, ',')
                    .filterNot { it.trim().startsWith("quantity=") }
                    .joinToString(",")
            } else obj
            val nbt = ExecCondSupport.hasitemObjectToJavaNbt(objForNbt, legacyCount = true, legacySlots = true)
            if (nbt == null) {
                reminders.add(
                    "按\"旧版\"策略：你的版本没有 execute items（1.20.5 才加入），" +
                        "且这个 hasitem 无法用 nbt 表达，已舍弃该条件项目"
                )
                return null
            }
            reminders.add(
                "按\"旧版\"策略：<1.20.5 没有 execute items（execute.txt:1259），已改用 nbt 形式 " +
                    "-> `$kw data entity $target $nbt`" +
                    (if (meansNone) "（quantity=0 表示\"没有该物品\"，已去掉数量约束、用存在性表达）" else "") +
                    (if (h.quantity != null && !meansNone)
                        "（quantity=${h.quantity} 是\"该栏总量\"，nbt 表达不了，请自行核对）" else "")
            )
            // armor/副手：旧版（pre-1.20.5）没有 equipment 字段，改用玩家 Inventory 数字槽
            // （头盔 103b/胸甲 102b/护腿 101b/靴子 100b/副手 -106b；2026-10-07 在 1.20.4 真机实测）。
            if (nbt.contains("Slot:103b") || nbt.contains("Slot:102b") ||
                nbt.contains("Slot:101b") || nbt.contains("Slot:100b") ||
                nbt.contains("Slot:-106b")
            ) {
                reminders.add(
                    "按\"旧版\"策略：旧版（pre-1.20.5）没有 equipment 字段，装备/副手已改用玩家 " +
                        "Inventory 数字槽（头盔 103b / 胸甲 102b / 护腿 101b / 靴子 100b / 副手 -106b；" +
                        "2026-10-07 在 1.20.4 真机实测）"
                )
            }
            return listOf(kw, "data", "entity", target, nbt)
        }

        // 基岩 data= 的提醒（2026-09-27：以前被静默丢掉，实测它仍然有效）
        if (h.data != null) {
            val n = h.data.toIntOrNull()
            reminders.add(
                if (n != null && n > 0)
                    "基岩 \"$obj\" 的 data=$n 是**有耐久物品的损耗值**，已映射成 Java 的 damage 组件测试 " +
                        "[damage=$n]（数据组件.txt:569 / 谓词.txt:10-12 / minecraft.wiki：1.20.5 起 tag 被数据组件取代）。" +
                        "若该物品不是有耐久的物品，data 的含义不同（旧式变体值），请自行核对"
                else if (n == 0)
                    "基岩 \"$obj\" 的 data=0 表示**未受损**；Java 里\"没有 damage 组件\"就是未受损（默认），" +
                        "所以未加组件测试，请自行核对"
                else
                    "基岩 \"$obj\" 的 data=${h.data} 不是 0..32767 的整数（文档要求），无法映射到 Java 的 damage 组件，已忽略该限制"
            )
        }

        // ---- 没写 location（= 目标的所有物品栏）：Java 里没有裸 `*` 这种槽位源
        //      （2026-09-27 实测：`*` 不存在），按第十节【有/无某物品】改用 data + nbt ----
        if (h.location == null) {
            if (h.slot != null) {
                reminders.add(
                    "基岩 \"$obj\" 写了 slot 却没写 location（目标选择器.txt:609：slot 必须配 location），" +
                        "已舍弃该条件项目"
                )
                return null
            }
            if (target != "@s") {
                reminders.add(
                    "基岩 \"$obj\" 没写 location，Java 只能用 `data entity <单一实体>` 表达，" +
                        "而这里的目标是 $target（可能不止一个实体），已舍弃该条件项目"
                )
                return null
            }
            val nbt = ExecCondSupport.hasitemToJavaNbt(itemId)
            reminders.add(
                "基岩 \"$obj\" 没写 location（= 目标的所有物品栏）；Java 的 items 没有裸 `*` 槽位源" +
                    "（2026-09-27 实测），已改用 $kw data entity @s $nbt" +
                    "（Inventory = 物品栏 36 格，不含副手/装备那 5 格；B12）" +
                    (if (meansNone) "；quantity=0 = \"没有该物品\"，极性用 unless" else "") +
                    (if (quantity != null && !meansNone && quantity != "0..")
                        "；quantity=$quantity 是\"该栏总量\"，nbt 表达不了，已放开为\"有该物品\"" else "") +
                    "，请自行核对"
            )
            return listOf(kw, "data", "entity", target, nbt)
        }

        // slot 取反（`=!N`，目标选择器.txt:609 允许）：Java 的 items 没有槽位取反写法，
        // 按裁决用"该槽位没有它"表达（execute + unless/if 极性反转），并提醒这是近似写法。
        val negSlot = ExecCondSupport.negatedSingleSlot(h.slot)
        if (negSlot != null) {
            val negSlots = ExecCondSupport.hasitemToJavaSlots(h.location, negSlot.toString())
            if (negSlots != null) {
                val negKw = if (kw == "if") "unless" else "if"
                reminders.add(
                    "基岩 \"$obj\" 的 slot=!$negSlot 是\"槽位取反\"（目标选择器.txt:609）；" +
                        "Java 的 items 没有槽位取反写法，已按\"$negSlots 这一格没有该物品\"表达为 " +
                        "\"$negKw items entity … $negSlots …\"（近似写法，请自行核对）" +
                        // 2026-09-27 实测：单槽位 location 的槽位编号是 0，
                        // 所以 !0 会排除这唯一槽位（基岩里永不成立），而这里写的是"该槽没有它"。
                        if (ExecCondSupport.isSingleSlotItemLocation(h.location)) {
                            "；注意：location=${h.location} 是单槽位（编号 0），基岩的 !0 会把它排除（原条件永不成立），" +
                                "本工具写成\"该槽没有该物品\"，两者不同，请自行核对"
                        } else ""
                )
                return listOf(
                    negKw, "items", "entity", target, negSlots,
                    ExecCondSupport.javaPredicateForHasitem(h)
                )
            }
        }

        // 槽位源（execute需求 第十节 13）：Java items 的 <slots> 必填；通配写作 `hotbar.*` / `inventory.*`
        // （2026-09-27 实测：`hotbar.*` 可用；**裸 `*` 不存在**，所以没有"任意槽位"的通配）。
        val slotsExpr = ExecCondSupport.hasitemToJavaSlots(h.location, h.slot)
        if (slotsExpr == null) {
            reminders.add(
                "基岩 \"$obj\" 的 location=${h.location} 没有 Java `items` 槽位对应写法" +
                    "（Java 也没有裸 `*` 通配，2026-09-27 实测），已舍弃该条件项目"
            )
            return null
        }

        // 具体槽位：quantity 即该槽堆叠数，可精确映射，保持原行为
        if (h.slot != null) {
            // slot 是范围/取反且没能走上面的精确分支时，槽位已被放开成通配，必须提醒（不许静默改义）
            if (h.slot.contains("..") || h.slot.contains("!")) {
                reminders.add(
                    "基岩 \"$obj\" 的 slot=${h.slot} 覆盖多个槽位；Java 的 items 没有槽位集合写法，" +
                        "已放开为 $slotsExpr 通配（近似，请自行核对）"
                )
            }
            return listOf(
                kw, "items", "entity", target, slotsExpr,
                ExecCondSupport.javaPredicateForHasitem(h)
            )
        }

        // 缺 slot 不等于"无法确定槽位"（execute需求 第十节 16）：slot 有默认值 slot=0..（目标选择器.txt:609），
        // location 是单槽位 / 带编号时唯一确定槽位 -> 照常精确转换，只给提醒，不许舍弃。
        val uniqueSlots = ExecCondSupport.resolveUniqueSlotJavaSlots(h.location, h.slot, reminders)
        if (uniqueSlots != null) {
            reminders.add(
                "基岩 \"$obj\" 没有写 slot，按默认 slot=0.. 处理（目标选择器.txt:609）；" +
                    "location=${h.location} 唯一确定槽位 -> Java $uniqueSlots，已照常精确转换"
            )
            return listOf(
                kw, "items", "entity", target, uniqueSlots,
                ExecCondSupport.javaPredicateForHasitem(h)
            )
        }

        // ---- 多槽位总量（未指定具体 slot）：Java items 无法表达"该栏所有槽位的总量" ----
        val id = ExecCondSupport.addNs(itemId)
        val pred: String
        when {
            meansNone -> {
                pred = id
                reminders.add(
                    "基岩 hasitem quantity=0 表示\"没有该物品\"（execute需求 A5/C18），" +
                        "已转为 Java $kw items entity … $slotsExpr"
                )
            }
            // 含 0 的区间（0..N）：保留上限，Java 侧写成 count~{min:0,max:N}
            quantity != null && quantity.startsWith("0..") -> {
                val max = quantity.substring(3)
                pred = "$id[count~{min:0,max:$max}]"
                reminders.add(
                    "含 0 区间近似：基岩 quantity=$quantity 是\"该栏所有槽位的总量在 0..$max\"（含 0，" +
                        "会选中没有该物品的目标；目标选择器.txt:603/607）；Java 的 items 只能测" +
                        "\"某一个槽的堆叠数\"，已写成 [count~{min:0,max:$max}]。" +
                        "注意（2026-09-27 实测，第六组）：Java 的 count~{min:0,…} **匹配不到空槽/完全没有该物品**，" +
                        "所以\"完全没有\"的目标会被漏掉，二者不等价、请自行核对"
                )
            }
            else -> {
                // 具体数量 / 其它区间 / =! ：Java 无法表达"该栏总量"，放开成"有该物品"
                pred = id
                reminders.add(
                    "多槽位总量近似：基岩 \"$obj\" 的 quantity=${quantity ?: "（默认 1..）"}" +
                        " 是\"该栏所有槽位的总量\"；Java 的 items 只能测单个槽的堆叠数、" +
                        "无法表达\"总量\"，已放开为\"有该物品\"（不写 count，槽位源用 $slotsExpr；" +
                        "execute需求 第十节 13），待确认，请自行核对"
                )
            }
        }
        if (quantity == null) {
            reminders.add(
                "基岩 \"$obj\" 不写 slot 表示\"location=${h.location} 的任意槽位只要有该物品即可\"" +
                    "（目标选择器.txt:609 默认 slot=0..）；Java 用 items + $slotsExpr 通配表达"
            )
        }
        return listOf(kw, "items", "entity", target, slotsExpr, pred)
    }

    /**
     * 空气法（execute需求 第十节 15）：基岩 `hasitem={item=air,location=…,slot=…}` 表示"该槽是空的"，
     * 回译为 Java `unless items entity <目标> <槽位> *`（`*` = 任意物品，谓词.txt:5）。
     *
     * 缺 slot **不等于**"无法确定槽位"（execute需求 第十节 16）：slot 有默认值 slot=0..（目标选择器.txt:609），
     * 单槽位 location 缺 slot 即该唯一槽、带编号 location 缺 slot 即内嵌编号，照常转换；
     * 只有多槽位 location + item=air、或 slot 为区间 + item=air 时才舍弃并提醒
     * （"至少有一个空格"Java 的 items 问不出来）。
     * 极性：基岩 `if`（该槽为空）-> Java `unless items … *`；基岩 `unless`（该槽有物品）-> Java `if items … *`。
     */
    private fun airHasitemToJavaTokens(
        obj: String,
        h: ExecCondSupport.Hasitem,
        enclosingUnless: Boolean,
        target: String,
        reminders: MutableList<String>
    ): List<String>? {
        // slot 取反（`=!N`）：与"slot=N 为空"的极性相反（Java 没有槽位取反写法，只能这样近似）
        val negSlot = ExecCondSupport.negatedSingleSlot(h.slot)
        if (negSlot != null) {
            val negSlots = ExecCondSupport.hasitemToJavaSlots(h.location, negSlot.toString())
            if (negSlots != null) {
                val kw = if (enclosingUnless) "unless" else "if"
                reminders.add(
                    "基岩 \"$obj\" 的 slot=!$negSlot 是\"槽位取反\"（目标选择器.txt:609）；" +
                        "空气法按\"$negSlots 这一格不是空的\"近似表达为 " +
                        "\"$kw items entity … $negSlots *\"（* = 任意物品，近似写法，请自行核对）" +
                        // 2026-09-27 实测（第五组）：单槽位 location 的槽位编号是 0，!0 会排除这唯一槽位
                        if (ExecCondSupport.isSingleSlotItemLocation(h.location)) {
                            "；注意：location=${h.location} 是单槽位（编号 0），基岩的 !0 会把它排除（原条件永不成立），" +
                                "本工具写成\"该槽不是空的\"，两者不同，请自行核对"
                        } else ""
                )
                return listOf(kw, "items", "entity", target, negSlots, "*")
            }
        }
        val slotsExpr = ExecCondSupport.resolveUniqueSlotJavaSlots(h.location, h.slot, reminders)
        if (slotsExpr == null) {
            val why = when {
                h.location == null ->
                    "location 未指定（没有写 location 参数），item=air 找不到对应的单一槽位"
                ExecCondSupport.isMultiSlotItemLocation(h.location) ->
                    "location=${h.location} 是多槽位物品栏（slot 默认 slot=0.." +
                        (if (h.slot != null) "，此处为 slot=${h.slot}" else "") +
                        "）——item=air 表示\"该栏里至少有一个空格\"，" +
                        "但 Java 的 items 只能问\"某一格有没有物品\"、问不出\"存在空格\""
                h.slot != null && h.slot.contains("..") ->
                    "slot=${h.slot} 是区间、覆盖多个槽位，问不出\"存在空格\""
                else ->
                    "location=${h.location} 没有 Java 槽位对应写法"
            }
            reminders.add(
                "hasitem（$obj）用 item=air 表示\"该槽为空\"，但 $why，已舍弃该条件项目"
            )
            return null
        }
        if (h.slot == null) {
            reminders.add(
                "基岩 \"$obj\" 用 item=air 表示\"该槽为空\"，缺 slot 按默认 slot=0.. 处理" +
                    "（目标选择器.txt:609）；location=${h.location} 唯一确定槽位 -> Java $slotsExpr"
            )
        }
        val kw = if (enclosingUnless) "if" else "unless"
        reminders.add(
            "空气法：基岩 \"$obj\"（item=air）表示\"该槽位是空的\"，已回译为 Java " +
                "\"$kw items entity $target $slotsExpr *\"（* = 任意物品）。" +
                "可用性提醒（2026-09-27 实测第二/五组 + 目标选择器.txt:604\"物品栏中空气的数量始终是0个\"）：" +
                "一般物品栏/装备槽里 item=air **实测不匹配**（转出来的基岩命令会永不成立）；" +
                "只有 slot.saddle / 马的 slot.armor / slot.equippable 是文档明确允许 air 的（目标选择器.txt:744-748）。" +
                "按玩家决定保留该写法，请务必自行核实"
        )
        return listOf(kw, "items", "entity", target, slotsExpr, "*")
    }

    // ---------------------- 小工具 ----------------------

    /**
     * 修饰子命令选择器的参数互转：
     *  - Java -> 基岩：`nbt=` -> `hasitem=`（基岩选择器不支持 nbt=）
     *  - 基岩 -> Java：`hasitem=` -> `nbt=`（Java 选择器不支持 hasitem=；转不了的原样保留 + 提醒）
     * 例：`as @a[nbt={Inventory:[{id:"minecraft:diamond"}]}]` -> `as @a[hasitem={item=diamond}]`
     */
    /** 只改写选择器里的 type= 实体 ID（两版别名），其他参数原样。 */
    private fun convertTypeParam(
        param: String,
        direction: Direction,
        reminders: MutableList<String>,
        versionTarget: VersionSpec? = null
    ): String {
        if (!param.startsWith("type=")) return param
        val raw = param.substringAfter('=').trim().removeSurrounding("\"")
        if (raw.startsWith("#") || raw.isBlank()) return param
        val neg = raw.startsWith("!")
        val id = if (neg) raw.substring(1) else raw
        val converted = when (direction) {
            Direction.JAVA_TO_BEDROCK -> EntityIdAliases.toBedrock(id)
            Direction.BEDROCK_TO_JAVA -> EntityIdAliases.toJavaForVersion(id, versionTarget)
        }
        if (converted == null) {
            reminders.add("实体 ID $id 无法用单一目标版本 ID 表达，已移除该 type 条件")
            return ""
        }
        if (converted != id) {
            reminders.add("实体 ID $id 已按目标版本改写为 $converted")
        }
        if (versionTarget != null) {
            val edition = when (direction) {
                Direction.BEDROCK_TO_JAVA -> com.tellraw.app.model.EntityAvailability.Edition.JAVA
                Direction.JAVA_TO_BEDROCK -> com.tellraw.app.model.EntityAvailability.Edition.BEDROCK
            }
            val issue = com.tellraw.app.model.EntityAvailability.issue(converted, edition, versionTarget)
            if (issue != null) {
                val label = (if (versionTarget.edition == com.tellraw.app.model.VersionSpec.Edition.JAVA) "Java " else "基岩 ") +
                    versionTarget.parts.joinToString(".")
                reminders.add(
                    if (issue.unsupportedHere) "目标版本 $label 不支持实体 ${issue.id}；该 type 条件会令选择器报错"
                    else "目标版本 $label 尚未加入实体 ${issue.id}（从 ${issue.minLabel} 开始加入）；该 type 条件会令选择器报错/条件永不匹配"
                )
            }
        }
        return "type=" + (if (neg) "!" else "") + converted
    }

    /** 条件里的选择器 token（`@e[...]` 等）也做 type= 实体 ID 改写。 */
    private fun convertTypeIdsInTokens(
        tokens: List<String>,
        direction: Direction,
        reminders: MutableList<String>,
        versionTarget: VersionSpec? = null
    ): List<String> = tokens.map { t ->
        if (!t.startsWith("@") || '[' !in t || !t.endsWith("]")) t
        else {
            val v = t.substringBefore('[')
            val body = t.substringAfter('[').dropLast(1)
            val parts = ExecCondSupport.splitTopLevel(body, ',')
                .mapNotNull { p -> convertTypeParam(p, direction, reminders, versionTarget).takeIf { it.isNotBlank() } }
            if (parts.isEmpty()) v else "$v[${parts.joinToString(",")}]"
        }
    }

    /** 修饰子命令里可带目标选择器的位置。 */
    private fun modifierSelectorIndex(tokens: List<String>): Int = when (tokens.firstOrNull()) {
        "as", "at" -> 1
        "positioned", "rotated" -> if (tokens.getOrNull(1) == "as") 2 else -1
        "facing" -> if (tokens.getOrNull(1) == "entity") 2 else -1
        else -> -1
    }

    private fun convertDimension(value: String, direction: Direction): String {
        val id = value.trim()
        val plain = id.removePrefix("minecraft:")
        return when (direction) {
            Direction.JAVA_TO_BEDROCK -> when (plain) {
                "the_nether" -> "nether"
                "overworld" -> "overworld"
                "the_end" -> "the_end"
                else -> id
            }
            Direction.BEDROCK_TO_JAVA -> when (plain) {
                "nether" -> "minecraft:the_nether"
                "overworld" -> "minecraft:overworld"
                "the_end" -> "minecraft:the_end"
                else -> id
            }
        }
    }

    private fun convertModifierSelector(
        token: String,
        direction: Direction,
        reminders: MutableList<String>,
        nbtSyntax: VersionDiff.NbtSyntax = VersionDiff.NbtSyntax.MODERN,
        versionTarget: VersionSpec? = null
    ): Pair<String, List<String>> {        val unchanged = token to emptyList<String>()
        if (!token.startsWith("@") || !token.contains('[') || !token.endsWith("]")) return unchanged
        val varName = token.substringBefore('[')
        val paramsPart = token.substringAfter('[').dropLast(1)
        val from = if (direction == Direction.JAVA_TO_BEDROCK) "nbt=" else "hasitem="
        // 基岩->Java 时还要看 scores 里的 `=!`（Java 的选择器不支持）
        val needScores = direction == Direction.BEDROCK_TO_JAVA && "!" in paramsPart
        if (from !in paramsPart && !needScores && "type=" !in paramsPart) return unchanged

        val kept = mutableListOf<String>()
        val objs = mutableListOf<String>()
        val extra = mutableListOf<String>()
        val airItems = mutableListOf<String>()
        for (p in ExecCondSupport.splitTopLevel(paramsPart, ',')) {
            val key = p.substringBefore('=').trim()
            if (direction == Direction.BEDROCK_TO_JAVA && key == "scores") {
                val content = p.substringAfter("scores=").trim().removeSurrounding("{", "}")
                val pos = mutableListOf<String>()
                val neg = mutableListOf<String>()
                for (e in ExecCondSupport.splitTopLevel(content, ',')) {
                    val i = ExecCondSupport.indexOfTopLevel(e, '=')
                    if (i < 0) continue
                    val k = e.substring(0, i).trim()
                    val v = e.substring(i + 1).trim()
                    if (v.startsWith("!")) neg.add("$k=${v.substring(1)}") else pos.add("$k=$v")
                }
                if (pos.isNotEmpty()) kept.add("scores={${pos.joinToString(",")}}")
                if (neg.isNotEmpty()) {
                    // 拆成"紧跟这个 as 之后的逐项条件"（此时 @s 就是刚切过去的执行者）
                    extra.addAll(negatedScoreConditionTokens(neg, reminders))
                    reminders.add(
                        "修饰子命令选择器里的 scores=! 是基岩独有写法：已从选择器里取出，" +
                            "改成紧跟该修饰子命令之后的逐项条件（$varName 里满足这些分数的人）"
                    )
                }
                continue
            }
            if (key != from.trimEnd('=')) {
                kept.add(p)
                continue
            }
            val value = p.substringAfter('=').trim()
            if (direction == Direction.JAVA_TO_BEDROCK) {
                val mapping = ExecCondSupport.nbtToHasitemItems(value, reminders)
                if (mapping.items.isEmpty()) {
                    reminders.add("nbt（$value）无法映射到基岩 hasitem，已舍弃该参数")
                    continue
                }
                if (mapping.airExistence) airItems.addAll(mapping.items)
                else objs.addAll(mapping.items)
            } else {
                val objects = parseHasitemValue(value)
                if (objects == null) {
                    reminders.add("hasitem（$value）结构无法解析，已从 Java 选择器移除该条件")
                    continue
                }
                val entityKind = SelectorEntityKind.analyze(token)
                for (obj in objects) {
                    val h = ExecCondSupport.parseHasitemObject(obj)
                    if (h.reason != null) {
                        reminders.add("hasitem（$obj）无法解析，已移除该条件")
                        continue
                    }
                    val plainItem = h.item?.trim()?.removeSurrounding("\"")
                        ?.let { ExecCondSupport.stripNs(it) }.orEmpty()
                    val absenceLike = plainItem.equals("air", ignoreCase = true) ||
                        h.quantity in setOf("0", "0..0", "0..")
                    if (absenceLike) {
                        val conv = hasitemToJavaConditionTokens(
                            obj, enclosingUnless = false, target = "@s",
                            reminders = reminders, nbtSyntax = nbtSyntax
                        )
                        if (conv != null) extra.addAll(conv)
                        continue
                    }
                    if (h.quantity != null && h.quantity.toIntOrNull() == null) {
                        reminders.add(
                            "hasitem（$obj）的 quantity=${h.quantity} 不是单值，Java 选择器 nbt 无法精确表达；已移除该条件"
                        )
                        continue
                    }
                    val legacy = nbtSyntax == VersionDiff.NbtSyntax.LEGACY
                    val nbt = ExecCondSupport.hasitemObjectToJavaNbt(
                        obj, legacyCount = legacy, legacySlots = legacy, entityKind = entityKind
                    )
                    if (nbt == null) {
                        reminders.add("hasitem（$obj）无法映射到 Java nbt，已移除该条件")
                        continue
                    }
                    if (legacy && entityKind == SelectorEntityKind.Kind.NON_PLAYER_ONLY &&
                        (nbt.contains("HandItems") || nbt.contains("ArmorItems"))
                    ) {
                        reminders.add(
                            "旧版（<1.20.5）非玩家没有 equipment 字段，已改用 HandItems/ArmorItems 近似；" +
                                "Java nbt 列表匹配不区分具体槽位，请自行核对"
                        )
                    }
                    objs.add(nbt)
                }
            }
        }
        val merged = if (direction == Direction.JAVA_TO_BEDROCK) {
            if (objs.isEmpty()) emptyList()
            else {
                val hi = if (objs.size == 1) "{${objs[0]}}" else "[${objs.joinToString(",") { "{$it}" }}]"
                listOf("hasitem=$hi")
            }
        } else {
            objs.map { "nbt=$it" }
        }
        if (direction == Direction.JAVA_TO_BEDROCK && airItems.isNotEmpty()) {
            val hi = if (airItems.size == 1) "{${airItems[0]}}" else "[${airItems.joinToString(",") { "{$it}" }}]"
            // 存在性路径 nbtToHasitemItems 用“空气法”表达“该槽为空”；as 修饰后 @s 就是刚选出的执行者，
            // 用 unless entity @s[hasitem=...] 翻转成“该槽有物品”，且不改变参数个数/选择器主体。
            extra.addAll(listOf("unless", "entity", "@s[hasitem=$hi]"))
            reminders.add("Java 的槽位存在性 nbt 条件已用基岩空气法 + unless entity 翻转；请核对目标版本/槽位")
        }
        val keptOut = kept.mapNotNull { p ->
            val c = convertTypeParam(p, direction, reminders, versionTarget)
            c.takeIf { it.isNotBlank() }
        }
        val all = keptOut + merged
        val newToken = if (all.isEmpty()) varName else "$varName[${all.joinToString(",")}]"
        return newToken to extra
    }

    /**
     * 按"新旧版本策略"处理一串 token（Java 输出用）：
     *  MODERN -> 老式 tag 改写成数据组件；LEGACY -> 数据组件降级回旧 tag；
     *  FOLLOW_INPUT -> 混用时先按新版处理并提醒（弹窗功能未做，见 need/新旧版本差异规范.txt 步骤 ④）。
     */
    private fun applyVersionPolicy(
        tokens: List<String>,
        syntax: VersionDiff.NbtSyntax,
        reminders: MutableList<String>
    ): List<String> = tokens.flatMap { t ->
        when (VersionDiff.decide(syntax, t)) {
            VersionDiff.Decision.TO_MODERN -> rewriteLegacyTags(listOf(t), reminders)
            VersionDiff.Decision.TO_LEGACY -> {
                val r = ExecCondSupport.rewriteModernComponents(t)
                if (!r.changed) {
                    listOf(t)
                } else {
                    reminders.add(
                        "按\"旧版\"策略把数据组件降级回旧 NBT：" + r.text +
                            (if (r.unmappable.isNotEmpty())
                                "；这些组件旧版没有对应写法、已丢掉：${r.unmappable.joinToString("、")}（请自行核对）"
                            else "") +
                            (if (r.unshaped.isNotEmpty())
                                "；这些键只改了名字、值形状可能不同：${r.unshaped.joinToString("、")}（请自行核对）"
                            else "")
                    )
                    listOf(r.text)
                }
            }
            VersionDiff.Decision.ASK -> {
                reminders.add(
                    "检测到新旧写法混用（tag: 与 components: 同时出现）：**请在弹出的对话框里选择**；" +
                        "在你选定之前，这里先按\"新版\"处理（把 tag 改写成数据组件），请自行核对"
                )
                rewriteLegacyTags(listOf(t), reminders)
            }
            VersionDiff.Decision.KEEP -> listOf(t)
        }
    }

    /** Java 版输出时把老式 `tag:{…}` 改写成数据组件写法（用户选的"提醒 + 尝试改写"）。 */
    private fun rewriteLegacyTags(tokens: List<String>, reminders: MutableList<String>): List<String> {
        var changed = false
        val out = tokens.map { t ->
            if ("tag:{" in t) {
                val (r, c) = ExecCondSupport.rewriteLegacyTag(t)
                if (c) { changed = true; r } else t
            } else t
        }
        if (changed) {
            reminders.add(
                "输入里有老式 tag:{…}：1.20.5 起 Java 用数据组件取代了 tag（实测 `tag:{}` 在 26.2 已不匹配），" +
                    "已改写为 components 写法（自定义数据 -> minecraft:custom_data，损耗值 Damage -> minecraft:damage）。" +
                    "若原键是原版标签（display / Enchantments / Unbreakable 等），组件名与之不同，请自行核对"
            )
        }
        return out
    }

    /** 往选择器里追加参数；选择器必须已带 `[...]` 或形如 `@a`。 */
    private fun foldParam(selector: String, param: String): String {
        return if (selector.endsWith("]")) {
            selector.dropLast(1) + ",$param]"
        } else {
            "$selector[$param]"
        }
    }

    /** 解析 `hasitem=` 的值：`{…}` -> 1 个对象；`[{…},{…}]` -> 多个；失败返回 null。 */
    private fun parseHasitemValue(value: String): List<String>? {
        val v = value.trim()
        return when {
            v.startsWith("[") && v.endsWith("]") -> {
                ExecCondSupport.splitTopLevel(v.substring(1, v.length - 1), ',')
                    .map { it.trim().removeSurrounding("{", "}") }
                    .filter { it.isNotBlank() }
            }
            v.startsWith("{") && v.endsWith("}") -> listOf(v.substring(1, v.length - 1))
            else -> null
        }
    }

    /**
     * 这个 hasitem 对象是不是"Java 选择器表达不了、必须从选择器里拆出来单独处理"的情况：
     * - `item=air`：表示该槽为空（按玩家 2026-09-27 的决定保留这种写法，并提醒其可用性风险）；
     * - `quantity=0`：本项目语义 = "没有该物品" -> `unless items …`；
     * - `quantity=0..`：表示"不做过滤"（目标选择器.txt:607 + 游戏内实测），条件形同虚设 -> 去掉。
     */
    private fun isNegationLikeHasitem(obj: String): Boolean {
        val h = ExecCondSupport.parseHasitemObject(obj)
        val item = h.item ?: return false
        if (ExecCondSupport.stripNs(item) == "air") return true
        return h.quantity == "0" || h.quantity == "0.."
    }

    /**
     * 按空格切分，但尊重 {} / [] / "" / '' 内部的空格（NBT、选择器、JSON/文本参数要算作一个 token）。
     * 引号内的 `\x` 视为转义序列。括号或引号不闭合、以及 `[{]}` 这类交叉不匹配 -> 返回 null。
     */
    private fun tokenize(input: String): List<String>? {
        val tokens = mutableListOf<String>()
        val cur = StringBuilder()
        val closers = ArrayDeque<Char>()
        var quote: Char? = null
        var i = 0

        while (i < input.length) {
            val c = input[i]

            if (quote != null) {
                cur.append(c)
                when {
                    c == '\\' && i + 1 < input.length -> {
                        cur.append(input[i + 1])
                        i += 2
                        continue
                    }
                    c == quote -> quote = null
                }
                i++
                continue
            }

            when (c) {
                '"', '\'' -> {
                    quote = c
                    cur.append(c)
                }
                '{' -> {
                    closers.addLast('}')
                    cur.append(c)
                }
                '[' -> {
                    closers.addLast(']')
                    cur.append(c)
                }
                '}', ']' -> {
                    if (closers.isEmpty() || closers.removeLast() != c) return null
                    cur.append(c)
                }
                ' ', '\t' -> {
                    if (cur.isNotEmpty()) {
                        tokens.add(cur.toString())
                        cur.clear()
                    }
                }
                else -> cur.append(c)
            }
            i++
        }

        if (quote != null || closers.isNotEmpty()) return null
        if (cur.isNotEmpty()) tokens.add(cur.toString())
        return tokens
    }
}
