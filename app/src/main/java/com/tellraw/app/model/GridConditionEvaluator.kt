package com.tellraw.app.model

import com.tellraw.app.util.ExecCondSupport
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/**
 * 网格里的 execute 条件求值（近似）：把 `if/unless` 条件作用到**候选实体**上，
 * 用于回答"哪些实体会通过这条带条件的命令"。
 *
 * 支持：
 *  - if/unless entity <选择器>      （候选实体是否被该选择器选中；@s = 候选）
 *  - if/unless data entity <目标> <NBT>（目标为 @s 时直接查候选；其他目标按候选近似）
 *  - if/unless predicate <ID>       （Java 谓词）
 *  - if/unless items/slots entity|block …（内置与 26.3 自定义 slot_source；未建模项提示）
 *  - block/biome/dimension/function/stopwatch 等世界条件
 */
object GridConditionEvaluator {

    data class Result(val ok: Boolean, val notes: List<String>)

    private data class SlotCandidate(val key: String, val item: GridItem?)

    private fun interface SlotMatch {
        fun select(key: String, item: GridItem?): List<SlotCandidate>

        fun selectAll(slots: List<SlotCandidate>): List<SlotCandidate> =
            slots.flatMap { select(it.key, it.item) }
    }

    /** 方块表里的一格：方块 ID + 可选的方块容器物品（槽位号 -> 物品）。 */
    data class GridBlock(
        val id: String,
        val items: Map<Int, GridItem> = emptyMap()
    )

    /** 网格的世界状态（用于 block/biome/dimension/function/stopwatch/items/slots 等条件）。 */
    data class DimensionWorld(
        val biome: String = "",
        val loaded: Boolean = true,
        val blocks: Map<String, GridBlock> = emptyMap(),
        val functions: Set<String> = emptySet(),
        val stopwatches: Map<String, Double> = emptyMap()
    )

    data class GridWorld(
        val dimension: String = "minecraft:overworld",
        val biome: String = "",
        val loaded: Boolean = true,
        val blocks: Map<String, GridBlock> = emptyMap(),   // "x,y,z" -> 方块
        val functions: Set<String> = emptySet(),
        val stopwatches: Map<String, Double> = emptyMap(),
        val dimensions: Map<String, DimensionWorld> = emptyMap()
    ) {
        /** 按执行维度取对应世界数据；没有配置该维度时使用空世界，避免继承当前维度数据。 */
        fun forDimension(dim: String): GridWorld {
            val normalized = normalizeDimension(dim)
            val data = dimensions[dim] ?: dimensions.entries
                .firstOrNull { normalizeDimension(it.key) == normalized }?.value
                ?: if (normalized == normalizeDimension(dimension)) {
                    DimensionWorld(biome, loaded, blocks, functions, stopwatches)
                } else DimensionWorld()
            return copy(
                dimension = normalized,
                biome = data.biome,
                loaded = data.loaded,
                blocks = data.blocks,
                functions = data.functions,
                stopwatches = data.stopwatches
            )
        }

        companion object {
            fun normalizeDimension(dim: String): String {
                val raw = dim.trim().ifBlank { "minecraft:overworld" }
                if (':' in raw) {
                    return when (raw.lowercase()) {
                        "minecraft:nether" -> "minecraft:the_nether"
                        "minecraft:end" -> "minecraft:the_end"
                        else -> raw
                    }
                }
                return when (raw.lowercase()) {
                    "overworld" -> "minecraft:overworld"
                    "nether", "the_nether" -> "minecraft:the_nether"
                    "end", "the_end" -> "minecraft:the_end"
                    else -> "minecraft:$raw"
                }
            }
        }
    }

    fun evaluate(
        conditionText: String,
        entity: GridEntity,
        all: List<GridEntity>,
        target: VersionSpec? = null,
        world: GridWorld = GridWorld(),
        origin: Triple<Double, Double, Double> = Triple(0.0, -60.0, 0.0),
        yaw: Double = 0.0,
        pitch: Double = 0.0,
        anchorEyes: Boolean = false
    ): Result {
        val notes = mutableListOf<String>()
        val tokens = tokenize(conditionText)
        if (tokens.isEmpty()) return Result(true, notes)
        var i = 0
        while (i < tokens.size) {
            val t = tokens[i]
            if (t != "if" && t != "unless") {
                i++
                continue
            }
            val neg = t == "unless"
            val name = tokens.getOrNull(i + 1)
            if (name == null) {
                notes.add("条件 \"$t\" 后面没有内容，已忽略")
                break
            }
            var ok: Boolean
            var neutral = false
            var consumed = 2
            when (name.lowercase()) {
                "entity" -> {
                    val sel = tokens.getOrNull(i + 2)
                    if (sel == null) {
                        notes.add("if/unless entity 缺少选择器，已忽略")
                        ok = true
                        neutral = true
                    } else {
                        val r = SelectorEvaluator.evaluate(
                            sel, all, executor = entity,
                            edition = if (target?.edition == VersionSpec.Edition.BEDROCK) "bedrock" else "java",
                            // 距离/体积应按执行原点算，不能用候选实体自己的坐标
                            origin = origin,
                            target = target
                        )
                        notes.addAll(r.notes)
                        val selfSelector = sel.trim().substringBefore('[') == "@s"
                        ok = if (selfSelector) r.matched.any { it.uid == entity.uid }
                        else r.matched.isNotEmpty()
                        // 选择器里有“未参与筛选”的参数时，unless 也不能反转
                        neutral = r.neutral
                        consumed = 3
                    }
                }
                "data" -> {
                    if (target?.edition == VersionSpec.Edition.BEDROCK) {
                        notes.add("data 条件是 Java 专有；基岩目标下未参与筛选")
                        ok = true
                        neutral = true
                        consumed = 5
                    } else {
                    val source = tokens.getOrNull(i + 2)
                    val tgt = tokens.getOrNull(i + 3)
                    val nbt = tokens.getOrNull(i + 4)
                    if (source != "entity" || tgt == null || nbt == null) {
                        notes.add("只建模了 if/unless data entity <@s> <NBT>；该条件未参与筛选")
                        ok = true
                        neutral = true
                    } else {
                        if (tgt != "@s" && tgt != "@p" && tgt != "@n") {
                            notes.add("if/unless data 的目标是 $tgt，网格按候选实体近似判断")
                        }
                        if (SnbtLite.parseCompound(nbt) == null) {
                            notes.add("nbt 结构无法解析，已忽略该条件：$nbt")
                            ok = true
                            neutral = true
                        } else {
                            ok = SelectorEvaluator.matchesNbt(entity, nbt, notes, target)
                        }
                        consumed = 5
                    }
                    }
                }
                "predicate" -> {
                    if (target?.edition == VersionSpec.Edition.BEDROCK) {
                        notes.add("predicate 条件是 Java 专有；基岩目标下未参与筛选")
                        ok = true
                        neutral = true
                        consumed = 3
                    } else {
                    val id = tokens.getOrNull(i + 2)
                    if (id == null) {
                        notes.add("predicate 条件缺少 ID，已忽略")
                        ok = true
                        neutral = true
                    } else {
                        fun predNorm(v: String): String {
                            val s = v.trim().removeSurrounding("\"")
                            return if (s.contains(':')) s else "minecraft:$s"
                        }
                        val want = predNorm(id)
                        ok = entity.predicates.any { predNorm(it) == want }
                        consumed = 3
                    }
                    }
                }
                "score" -> {
                    val tgt = tokens.getOrNull(i + 2)
                    val obj = tokens.getOrNull(i + 3)
                    val kw2 = tokens.getOrNull(i + 4)
                    if (tgt == null || obj == null) {
                        notes.add("score 条件参数不完整，已忽略")
                        ok = true
                        neutral = true
                    } else if (kw2 == "matches") {
                        val range = tokens.getOrNull(i + 5)
                        val (lo, hi) = parseRange(range ?: "")
                        val v = entity.scores[obj]
                        if (tgt == "@s") {
                            ok = v != null &&
                                v.toDouble() >= (lo ?: Double.NEGATIVE_INFINITY) &&
                                v.toDouble() <= (hi ?: Double.POSITIVE_INFINITY)
                            if (v == null) {
                                notes.add("score 条件的目标没有记分项 $obj，按失败处理")
                            }
                            consumed = 6
                        } else {
                            notes.add("score 条件的目标不是 @s，按候选近似未筛选")
                            ok = true
                            neutral = true
                            consumed = 6
                        }
                    } else {
                        notes.add("score 的比较形式需要源目标分数，网格未建模，未参与筛选")
                        ok = true
                        neutral = true
                        consumed = 6
                    }
                }
                "block", "blocks" -> {
                    if (world.blocks.isEmpty()) {
                        notes.add("未提供方块数据，$name 条件未参与筛选（可在“世界条件”里填写）")
                        ok = true
                        neutral = true
                        consumed = conditionSpan(tokens, i + 1)
                    } else if (name == "block") {
                        val p = readPos(tokens, i + 2, origin, notes, yaw, pitch, anchorEyes, eyeHeight(entity))
                        val want = tokens.getOrNull(i + 5)
                        if (p == null || want == null) {
                            notes.add("block 条件参数不完整，已忽略")
                            ok = true
                            neutral = true
                        } else {
                            var wantBlock = want
                            var blockUnavailable = false
                            if (target != null && !want.startsWith("#")) {
                                val ed = if (target.edition == VersionSpec.Edition.BEDROCK)
                                    VanillaIdAvailability.Edition.BEDROCK else VanillaIdAvailability.Edition.JAVA
                                val baseId = want.substringBefore('[')
                                val rewritten = VanillaIdAvailability.rewriteForTarget(
                                    baseId, ed, VanillaIdAvailability.Kind.BLOCK, target
                                )
                                if (rewritten != null && rewritten != baseId) {
                                    notes.add("方块 ID $baseId 已按目标版本改写为 $rewritten")
                                    wantBlock = rewritten + want.removePrefix(baseId)
                                }
                                val issue = VanillaIdAvailability.issue(
                                    wantBlock.substringBefore('['), ed, VanillaIdAvailability.Kind.BLOCK, target
                                )
                                if (issue != null) {
                                    notes.add(
                                        if (issue.removedAtLabel != null)
                                            "目标版本不支持方块 ${issue.id}（自 ${issue.removedAtLabel} 起已移除/更名），block 条件未参与筛选"
                                        else
                                            "目标版本尚未加入方块 ${issue.id}（从 ${issue.minLabel} 开始加入），block 条件未参与筛选"
                                    )
                                    blockUnavailable = true
                                }
                            }
                            if (blockUnavailable) {
                                ok = true
                                neutral = true
                            } else {
                                val actual = world.blocks[posKey(p)]
                                fun normBlockForTarget(raw: String): String {
                                    if (target == null) return normBlock(raw)
                                    val ed = if (target.edition == VersionSpec.Edition.BEDROCK)
                                        VanillaIdAvailability.Edition.BEDROCK else VanillaIdAvailability.Edition.JAVA
                                    val r = VanillaIdAvailability.rewriteForTarget(
                                        raw, ed, VanillaIdAvailability.Kind.BLOCK, target
                                    )
                                    return normBlock(r ?: raw)
                                }
                                val hasStates = wantBlock.contains('[')
                                val baseWant = wantBlock.substringBefore('[')
                                if (baseWant.startsWith("#")) {
                                    notes.add("block 条件的 #方块标签未建模，未参与筛选")
                                    ok = true
                                    neutral = true
                                } else {
                                    // baseWant 已经按目标版本改写过一次，不能再次改写（会沿重命名链多退一步）
                                    val idMatch = actual != null &&
                                        normBlockForTarget(actual.id) == normBlock(baseWant)
                                    if (idMatch && hasStates) {
                                        notes.add("block 条件的方块状态部分 $wantBlock 未建模，按方块 ID 近似（未参与状态筛选）")
                                        ok = true
                                        neutral = true
                                    } else {
                                        ok = idMatch
                                    }
                                }
                            }
                            consumed = 6
                        }
                    } else {
                        val a = readPos(tokens, i + 2, origin, notes, yaw, pitch, anchorEyes, eyeHeight(entity))
                        val b = readPos(tokens, i + 5, origin, notes, yaw, pitch, anchorEyes, eyeHeight(entity))
                        val dest = readPos(tokens, i + 8, origin, notes, yaw, pitch, anchorEyes, eyeHeight(entity))
                        val mode = tokens.getOrNull(i + 11)
                        if (a == null || b == null || dest == null || mode == null) {
                            notes.add("blocks 条件参数不完整，已忽略")
                            ok = true
                            neutral = true
                        } else {
                            val volume = (kotlin.math.abs(b.first - a.first) + 1L) *
                                (kotlin.math.abs(b.second - a.second) + 1L) *
                                (kotlin.math.abs(b.third - a.third) + 1L)
                            if (volume > 4096) {
                                notes.add("blocks 区域体积 $volume 过大（上限 4096），该条件未参与筛选")
                                ok = true
                                neutral = true
                            } else {
                                ok = compareRegions(world, a, b, dest, mode, notes)
                            }
                            consumed = 12
                        }
                    }
                }
                "biome" -> {
                    if (target != null && target.edition == VersionSpec.Edition.BEDROCK) {
                        notes.add("基岩没有 biome 条件；未参与筛选")
                        ok = true
                        neutral = true
                    } else if (world.biome.isBlank()) {
                        notes.add("未提供生物群系，biome 条件未参与筛选")
                        ok = true
                        neutral = true
                    } else {
                        ok = normBlock(world.biome) == normBlock(tokens.getOrNull(i + 5) ?: "")
                    }
                    consumed = conditionSpan(tokens, i + 1)
                }
                "dimension" -> {
                    if (target != null && target.edition == VersionSpec.Edition.BEDROCK) {
                        notes.add("基岩没有 dimension 条件；未参与筛选")
                        ok = true
                        neutral = true
                    } else {
                        ok = normBlock(world.dimension) == normBlock(tokens.getOrNull(i + 2) ?: "")
                    }
                    consumed = 3
                }
                "loaded" -> {
                    if (target != null && target.edition == VersionSpec.Edition.BEDROCK) {
                        notes.add("基岩没有 loaded 条件；未参与筛选")
                        ok = true
                        neutral = true
                    } else {
                        ok = world.loaded
                    }
                    consumed = conditionSpan(tokens, i + 1)
                }
                "function" -> {
                    if (target != null && target.edition == VersionSpec.Edition.BEDROCK) {
                        notes.add("基岩没有 function 条件；未参与筛选")
                        ok = true
                        neutral = true
                    } else {
                        ok = world.functions.contains(tokens.getOrNull(i + 2))
                    }
                    consumed = 3
                }
                "stopwatch" -> {
                    if (target != null && target.edition == VersionSpec.Edition.BEDROCK) {
                        notes.add("基岩没有 stopwatch 条件；未参与筛选")
                        ok = true
                        neutral = true
                    } else {
                        val id = tokens.getOrNull(i + 2)
                        val (lo, hi) = parseRange(tokens.getOrNull(i + 3) ?: "")
                        val v = id?.let { world.stopwatches[it] }
                        if (v == null) {
                            notes.add("stopwatch $id 未在世界条件里设置，未参与筛选")
                            ok = true
                            neutral = true
                        } else {
                            ok = v >= (lo ?: Double.NEGATIVE_INFINITY) && v <= (hi ?: Double.POSITIVE_INFINITY)
                        }
                    }
                    consumed = 4
                }
                "items" -> {
                    val javaOk = target?.let {
                        it.edition == VersionSpec.Edition.JAVA && it.atLeast(1, 20, 5)
                    } ?: true
                    if (!javaOk) {
                        notes.add("items 条件需要 Java ≥1.20.5 且基岩没有该条件；未参与筛选")
                        ok = true
                        neutral = true
                        consumed = conditionSpan(tokens, i + 1)
                    } else {
                        val r = evalItems(tokens, i, entity, world, origin, notes, yaw, pitch, anchorEyes, target)
                        if (r == null) {
                            notes.add("items 条件参数不完整，已忽略")
                            ok = true
                            neutral = true
                            consumed = conditionSpan(tokens, i + 1)
                        } else {
                            ok = r.ok
                            consumed = r.consumed
                            neutral = r.neutral
                        }
                    }
                }
                "slots" -> {
                    val javaOk = target?.let {
                        it.edition == VersionSpec.Edition.JAVA && it.atLeast(26, 3)
                    } ?: true
                    if (!javaOk) {
                        notes.add("slots 条件需要 Java 26.3 且基岩没有该条件；未参与筛选")
                        ok = true
                        neutral = true
                        consumed = conditionSpan(tokens, i + 1)
                    } else {
                        val r = evalSlots(tokens, i, entity, world, origin, notes, yaw, pitch, anchorEyes)
                        if (r == null) {
                            notes.add("slots 条件参数不完整，已忽略")
                            ok = true
                            neutral = true
                            consumed = conditionSpan(tokens, i + 1)
                        } else {
                            ok = r.ok
                            consumed = r.consumed
                            neutral = r.neutral
                        }
                    }
                }
                else -> {
                    notes.add("条件 \"$name\" 未支持，未参与筛选")
                    ok = true
                    neutral = true
                }
            }
            if (!neutral) {
                if (neg) ok = !ok
                if (!ok) return Result(false, notes.distinct())
            }
            i += consumed
        }
        return Result(true, notes.distinct())
    }

    /** 跳过一条未建模条件，避免把它的参数当成新的 if/unless。 */
    private fun conditionSpan(tokens: List<String>, start: Int): Int {
        var j = start + 1
        while (j < tokens.size && tokens[j] != "if" && tokens[j] != "unless") j++
        return j - start
    }

    data class OriginResult(val origin: Triple<Double, Double, Double>, val notes: List<String>)

    /** 条件求值结果；neutral = 数据/版本不足，未参与筛选（unless 也不能反转它）。 */
    private data class CondEval(val ok: Boolean, val consumed: Int, val neutral: Boolean = false)

    /**
     * 解析 execute 前缀里的 positioned / at，得到"选择器外部"的默认原点。
     * 选择器自己写的 x/y/z 优先级更高（在 SelectorEvaluator 内部覆盖）。
     */
    fun resolveOrigin(
        prefix: String,
        all: List<GridEntity>,
        executor: GridEntity?,
        base: Triple<Double, Double, Double>,
        target: VersionSpec? = null
    ): OriginResult {
        val notes = mutableListOf<String>()
        var origin = base
        val tokens = tokenize(prefix)
        var i = 0
        while (i < tokens.size) {
            when (tokens[i].lowercase()) {
                "at" -> {
                    val sel = tokens.getOrNull(i + 1)
                    if (sel == null) {
                        notes.add("at 缺少选择器，已忽略")
                    } else {
                        val r = SelectorEvaluator.evaluate(
                            sel, all, executor = executor,
                            edition = if (target?.edition == VersionSpec.Edition.BEDROCK) "bedrock" else "java",
                            origin = origin, target = target
                        )
                        notes.addAll(r.notes)
                        val first = r.matched.firstOrNull()
                        if (first != null) {
                            origin = Triple(first.x, first.y, first.z)
                        } else {
                            notes.add("at $sel 没有选中实体，原点保持不变")
                        }
                    }
                    i += 2
                }
                "positioned" -> {
                    val first = tokens.getOrNull(i + 1)
                    when (first) {
                        "as" -> {
                            val sel = tokens.getOrNull(i + 2)
                            if (sel == null) {
                                notes.add("positioned as 缺少选择器，已忽略")
                                i += 1
                            } else {
                                val r = SelectorEvaluator.evaluate(
                                    sel, all, executor = executor,
                                    edition = if (target?.edition == VersionSpec.Edition.BEDROCK) "bedrock" else "java",
                                    origin = origin, target = target
                                )
                                notes.addAll(r.notes)
                                val firstEntity = r.matched.firstOrNull()
                                if (firstEntity != null) {
                                    origin = Triple(firstEntity.x, firstEntity.y, firstEntity.z)
                                } else {
                                    notes.add("positioned as $sel 没有选中实体，原点保持不变")
                                }
                                i += 3
                            }
                        }
                        "over" -> {
                            notes.add("execute positioned over（高度图）未建模，原点保持不变")
                            i += 3
                        }
                        else -> {
                            val xs = first
                            val ys = tokens.getOrNull(i + 2)
                            val zs = tokens.getOrNull(i + 3)
                            if (xs == null || ys == null || zs == null) {
                                notes.add("positioned 参数不完整，已忽略")
                                i += 1
                            } else {
                                origin = Triple(
                                    coord(xs, origin.first, notes),
                                    coord(ys, origin.second, notes),
                                    coord(zs, origin.third, notes)
                                )
                                i += 4
                            }
                        }
                    }
                }
                "in" -> {
                    notes.add("execute in（维度）未建模，原点按当前世界处理")
                    i += 2
                }
                "anchored" -> {
                    val a = tokens.getOrNull(i + 1)
                    if (a == "eyes") notes.add("anchored eyes 只影响局部坐标/朝向，不改变执行位置")
                    i += 2
                }
                "rotated", "facing", "align", "on" -> {
                    notes.add("execute ${tokens[i]} 未建模（不改变选择器筛选结果）")
                    i += 2
                }
                else -> i++
            }
        }
        return OriginResult(origin, notes.distinct())
    }

    private fun coord(text: String, base: Double, notes: MutableList<String>): Double {
        val t = text.trim()
        if (t.startsWith("^")) {
            notes.add("局部坐标 ^ 未建模，按波浪号相对坐标处理")
            return base
        }
        if (t == "~") return base
        if (t.startsWith("~")) return base + (t.substring(1).toDoubleOrNull() ?: 0.0)
        return t.toDoubleOrNull() ?: base
    }

    // ---------- items / slots ----------

    /** 返回 (条件是否成立, 消耗的 token 数)。 */
    private fun evalItems(
        tokens: List<String>,
        i: Int,
        entity: GridEntity,
        world: GridWorld,
        origin: Triple<Double, Double, Double>,
        notes: MutableList<String>,
        yaw: Double,
        pitch: Double,
        anchorEyes: Boolean,
        versionTarget: VersionSpec?
    ): CondEval? {
        val source = tokens.getOrNull(i + 2) ?: return null
        if (source == "entity") {
            val target = tokens.getOrNull(i + 3) ?: return null
            val slots = tokens.getOrNull(i + 4) ?: return null
            val predicate = tokens.getOrNull(i + 5) ?: return null
            if (predicate.trim().startsWith("!")) {
                // Java 原版不接受 ID 前取反；按“未建模条件”处理，unless 也不能反向排除全部实体。
                notes.add("items 谓词不支持在物品 ID 前取反（Java 用 *[!测试项]）；该条件未参与筛选")
                return CondEval(true, 6, neutral = true)
            }
            if (slots.trim().startsWith("{") && versionTarget != null &&
                !FeatureGate.isAvailable(FeatureGate.Feature.EXECUTE_ITEMS_SLOT_SOURCE, versionTarget)
            ) {
                notes.add("items 的自定义 SNBT 槽位源需要 Java 26.3；目标版本不支持，未参与筛选")
                return CondEval(true, 6, neutral = true)
            }
            val slotMatcher = slotSourceMatcher(slots, notes)
            if (slotMatcher == null) {
                notes.add("items 条件的槽位源 $slots 未建模，已按未参与筛选处理")
                return CondEval(true, 6, neutral = true)
            }
            val (ok, neutral) = if (target == "@s" || target.startsWith("@s")) {
                if (target != "@s") {
                    notes.add("items 源 $target 的方括号条件未参与求值，网格按当前候选实体的物品近似")
                }
                matchesItemPredicate(entitySlotCandidates(entity), slots, predicate, notes, slotMatcher, versionTarget)
            } else {
                notes.add("items 条件的目标不是 @s（$target），网格按候选实体近似")
                matchesItemPredicate(entitySlotCandidates(entity), slots, predicate, notes, slotMatcher, versionTarget)
            }
            return CondEval(ok, 6, neutral = neutral)
        }
        if (source == "block") {
            val pos = readPos(tokens, i + 3, origin, notes, yaw, pitch, anchorEyes, eyeHeight(entity)) ?: return null
            val slots = tokens.getOrNull(i + 6) ?: return null
            val predicate = tokens.getOrNull(i + 7) ?: return null
            if (predicate.trim().startsWith("!")) {
                notes.add("items 谓词不支持在物品 ID 前取反（Java 用 *[!测试项]）；该条件未参与筛选")
                return CondEval(true, 8, neutral = true)
            }
            val block = world.blocks[posKey(pos)]
            if (block == null) {
                notes.add("方块表里没有 ${posKey(pos)} 的容器数据，items 条件未参与筛选")
                return CondEval(true, 8, neutral = true)
            }
            if (slots.trim().startsWith("{") && versionTarget != null &&
                !FeatureGate.isAvailable(FeatureGate.Feature.EXECUTE_ITEMS_SLOT_SOURCE, versionTarget)
            ) {
                notes.add("items 的自定义 SNBT 槽位源需要 Java 26.3；目标版本不支持，未参与筛选")
                return CondEval(true, 8, neutral = true)
            }
            val slotMatcher = slotSourceMatcher(slots, notes)
            if (slotMatcher == null) {
                notes.add("items 条件的槽位源 $slots 未建模，已按未参与筛选处理")
                return CondEval(true, 8, neutral = true)
            }
            val (ok, neutral) = matchesItemPredicate(blockSlotCandidates(block), slots, predicate, notes, slotMatcher, versionTarget)
            return CondEval(ok, 8, neutral = neutral)
        }
        return null
    }

    private fun evalSlots(
        tokens: List<String>,
        i: Int,
        entity: GridEntity,
        world: GridWorld,
        origin: Triple<Double, Double, Double>,
        notes: MutableList<String>,
        yaw: Double,
        pitch: Double,
        anchorEyes: Boolean
    ): CondEval? {
        val source = tokens.getOrNull(i + 2) ?: return null
        if (source == "entity") {
            val target = tokens.getOrNull(i + 3) ?: return null
            val slots = tokens.getOrNull(i + 4) ?: return null
            val slotMatcher = slotSourceMatcher(slots, notes)
            if (slotMatcher == null) {
                notes.add("slots 条件的槽位源 $slots 未建模，已按未参与筛选处理")
                return CondEval(true, 5, neutral = true)
            }
            val ok = if (target == "@s" || target.startsWith("@s")) {
                if (target != "@s") {
                    notes.add("slots 源 $target 的方括号条件未参与求值，网格按当前候选实体近似")
                }
                entityHasSlots(entity, slotMatcher)
            } else {
                notes.add("slots 条件的目标不是 @s（$target），网格按候选实体近似")
                entityHasSlots(entity, slotMatcher)
            }
            return CondEval(ok, 5)
        }
        if (source == "block") {
            val pos = readPos(tokens, i + 3, origin, notes, yaw, pitch, anchorEyes, eyeHeight(entity)) ?: return null
            val slots = tokens.getOrNull(i + 6) ?: return null
            val block = world.blocks[posKey(pos)]
            if (block == null) {
                notes.add("方块表里没有 ${posKey(pos)} 的容器数据，slots 条件未参与筛选")
                return CondEval(true, 7, neutral = true)
            }
            val slotMatcher = slotSourceMatcher(slots, notes)
            if (slotMatcher == null) {
                notes.add("slots 条件的槽位源 $slots 未建模，已按未参与筛选处理")
                return CondEval(true, 7, neutral = true)
            }
            return CondEval(blockHasSlots(block, slotMatcher), 7)
        }
        return null
    }

    /** Java items/slots 的 inventory.N 是 0-26 外部槽；网格内部键/NBT 是 9-35。 */
    private fun translateInventorySlotSource(source: String): String {
        if (source == "inventory") return source
        if (!source.startsWith("inventory.")) return source
        val rest = source.removePrefix("inventory.").ifEmpty { return source }
        if (rest == "*") return source
        fun shift(text: String): String =
            text.toIntOrNull()?.takeIf { it >= 0 }?.let { (it + 9).toString() } ?: text
        val body = if (rest.startsWith("!")) "!" + shift(rest.substring(1)) else rest
        val translated = if (".." in body) {
            val lo = body.substringBefore("..")
            val hi = body.substringAfter("..")
            (if (lo.isBlank()) "" else shift(lo.removePrefix("!"))) + ".." +
                (if (hi.isBlank()) "" else shift(hi))
        } else if (body.startsWith("!")) {
            "!" + shift(body.substring(1))
        } else {
            shift(body)
        }
        return "inventory.$translated"
    }

    private fun blockItems(block: GridBlock): Map<String, GridItem> =
        block.items.mapKeys { "container.${it.key}" }

    private fun slotMatches(source: String, key: String): Boolean {
        val src = translateInventorySlotSource(source.removePrefix("slot."))
        val k = key.removePrefix("slot.")
        if (src.startsWith("container") && !k.startsWith("container")) {
            return containerMatchesPlayer(src, k)
        }
        if (src == "*") return true
        // 26.3 SlotRanges 实测：裸 weapon 只指主手（等同 weapon.mainhand），不是 weapon.*。
        if (src == "weapon") return k == "weapon.mainhand"
        if (src.endsWith(".*")) return k.startsWith(src.dropLast(1)) || k == src.dropLast(2)
        // 槽位区间，例如 hotbar.0..8 / inventory.0..8（后者已翻译成内部 9..17）。
        if (".." in src) {
            val type = src.substringBefore('.')
            if (!k.startsWith("$type.")) return false
            val idx = k.substringAfterLast('.').toIntOrNull() ?: return false
            val range = src.substringAfter('.')
            val lo = range.substringBefore("..").toIntOrNull()
            val hi = range.substringAfter("..").toIntOrNull()
            if (lo != null && idx < lo) return false
            if (hi != null && idx > hi) return false
            return true
        }
        // 槽位名不带编号时，视为该类的任意槽
        if (src.count { it == '.' } == 0) return k == src || k.startsWith("$src.")
        return k == src
    }

    /**
     * 实体 items 的 Java 槽位源 `container.N`：0-8 是 hotbar，9-35 是 inventory。
     * 内部键仍用 hotbar.N / inventory.N（inventory 已带 +9 偏移）。
     */
    private fun containerMatchesPlayer(src: String, key: String): Boolean {
        if (src == "container" || src == "container.*") {
            return key.startsWith("hotbar.") || key.startsWith("inventory.")
        }
        val rest = src.removePrefix("container.").trim()
        val idx = key.substringAfterLast('.').toIntOrNull() ?: return false
        val isHotbar = key.startsWith("hotbar.")
        val isInventory = key.startsWith("inventory.")
        if (!isHotbar && !isInventory) return false
        if (rest == "*") return true
        if (".." in rest) {
            val lo = rest.substringBefore("..").toIntOrNull()
            val hi = rest.substringAfter("..").toIntOrNull()
            if (lo != null && idx < lo) return false
            if (hi != null && idx > hi) return false
            return true
        }
        val wanted = rest.toIntOrNull() ?: return false
        return idx == wanted
    }

    private fun matchesItemPredicate(
        allSlots: List<SlotCandidate>,
        slots: String,
        predicate: String,
        notes: MutableList<String>,
        slotMatcher: SlotMatch? = null,
        target: VersionSpec? = null
    ): Pair<Boolean, Boolean> {
        val selected = slotMatcher?.selectAll(allSlots)
            ?: allSlots.filter { slotMatches(slots, it.key) }
        val candidates = selected.mapNotNull { it.item }.filter { it.count > 0 }
        val p = predicate.trim()
        if (p.isEmpty()) return candidates.any { true } to false

        val bracketIndex = p.indexOf('[')
        val idPart = (if (bracketIndex >= 0) p.substring(0, bracketIndex) else p).trim()
        val bracket = if (bracketIndex >= 0 && p.endsWith("]")) {
            p.substring(bracketIndex + 1, p.length - 1)
        } else ""

        fun normalizeForTarget(raw: String): String {
            if (target == null) return normBlock(raw)
            val ed = if (target.edition == VersionSpec.Edition.BEDROCK)
                VanillaIdAvailability.Edition.BEDROCK else VanillaIdAvailability.Edition.JAVA
            val r = VanillaIdAvailability.rewriteForTarget(raw, ed, VanillaIdAvailability.Kind.ITEM, target)
            return normBlock(r ?: raw)
        }
        var wantTag: Set<String>? = null
        if (idPart.startsWith("#")) {
            val tagItems = ItemTags.itemsForTag(idPart)
            if (tagItems == null) {
                notes.add("物品标签谓词 $idPart 未在标签表中找到，已按未参与筛选处理")
                return true to true
            }
            wantTag = tagItems.map { normalizeForTarget(it) }.toSet()
        }
        if (idPart.startsWith("!")) {
            // Java 原版实测：item_predicate 的 ID 前不能写 !（! 只能加在 [] 内的测试项前），
            // 盲拆成“存在任意非该 ID 物品”会得到原版根本不会执行的结果。
            notes.add("items 谓词不支持在物品 ID 前取反（Java 用 *[!测试项]）；该条件未参与筛选")
            return true to true
        }
        var idRaw = idPart
        if (target != null && wantTag == null && idRaw != "*" && idRaw.isNotEmpty()) {
            val ed = if (target.edition == VersionSpec.Edition.BEDROCK)
                VanillaIdAvailability.Edition.BEDROCK else VanillaIdAvailability.Edition.JAVA
            val rewritten = VanillaIdAvailability.rewriteForTarget(idRaw, ed, VanillaIdAvailability.Kind.ITEM, target)
            if (rewritten != null && rewritten != idRaw) {
                notes.add("物品 ID $idRaw 已按目标版本改写为 $rewritten")
                idRaw = rewritten
            }
            val issue = VanillaIdAvailability.issue(idRaw, ed, VanillaIdAvailability.Kind.ITEM, target)
            if (issue != null) {
                notes.add(
                    if (issue.removedAtLabel != null)
                        "目标版本不支持物品 ${issue.id}（自 ${issue.removedAtLabel} 起已移除/更名），items 条件未参与筛选"
                    else
                        "目标版本尚未加入物品 ${issue.id}（从 ${issue.minLabel} 开始加入），items 条件未参与筛选"
                )
                return true to true
            }
        }
        // idRaw 已按目标版本改写过一次；这里只做命名空间归一，不能再次应用重命名链
        val wantId = if (idRaw == "*" || idRaw.isEmpty()) null else normBlock(idRaw)

        // 测试项：`,` 是 AND（外层），`|` 是 OR（内层，优先级高）
        val groups = if (bracket.isBlank()) emptyList()
        else ExecCondSupport.splitTopLevel(bracket, ',')
        val parsedGroups = groups.map { g ->
            ExecCondSupport.splitTopLevel(g, '|').map { parseItemTerm(it.trim()) }
        }

        fun matchesTerm(item: GridItem, term: ItemTerm): Boolean {
            val hit = when (term.kind) {
                ItemTerm.Kind.COUNT -> {
                    val c = item.count.toDouble()
                    when {
                        term.op == null -> true
                        term.range == null -> false
                        else -> c >= (term.range.first ?: Double.NEGATIVE_INFINITY) &&
                            c <= (term.range.second ?: Double.POSITIVE_INFINITY)
                    }
                }
                ItemTerm.Kind.COMPONENT -> {
                    val key = normalizeComponent(term.key)
                    val actual: SnbtLite.Value? = when (key) {
                        "damage", "minecraft:damage" ->
                            item.damage?.let { SnbtLite.Value.Num(it.toDouble()) }
                                ?: item.components["minecraft:damage"]
                                ?: item.components["damage"]
                        else -> item.components[key] ?: item.components[term.key]
                    }
                    when {
                        term.op == null -> actual != null
                        actual == null -> false
                        term.op == "=" -> term.value != null &&
                            SnbtLite.serialize(term.value) == SnbtLite.serialize(actual)
                        term.op == "~" -> term.value != null && SnbtLite.matches(term.value, actual)
                        else -> false
                    }
                }
            }
            return if (term.neg) !hit else hit
        }

        // 同一件物品必须同时满足所有 AND 组；组内任一 OR 项即可。
        return candidates.any { item ->
            val actualId = normalizeForTarget(item.id)
            ((wantTag != null && actualId in wantTag) ||
                (wantTag == null && (wantId == null || actualId == wantId))) &&
                parsedGroups.all { orGroup ->
                    orGroup.isEmpty() || orGroup.any { term -> matchesTerm(item, term) }
                }
        } to false
    }

    private data class ItemTerm(
        val kind: Kind,
        val key: String = "",
        val op: String? = null,
        val range: Pair<Double?, Double?>? = null,
        val value: SnbtLite.Value? = null,
        val neg: Boolean = false
    ) {
        enum class Kind { COUNT, COMPONENT }
    }

    private fun parseItemTerm(raw: String): ItemTerm {
        val neg = raw.startsWith("!")
        val body = if (neg) raw.substring(1) else raw
        if (body == "count" || body.startsWith("count=") || body.startsWith("count~")) {
            val op = when {
                body.startsWith("count=") -> "="
                body.startsWith("count~") -> "~"
                else -> null
            }
            val valText = if (op != null) body.substringAfter(op) else ""
            val range = when {
                valText.isBlank() -> null
                valText.startsWith("{") -> {
                    val map = SnbtLite.parseCompoundBody(valText)
                    if (map == null) null else {
                        (map["min"] as? SnbtLite.Value.Num)?.v to
                            (map["max"] as? SnbtLite.Value.Num)?.v
                    }
                }
                ".." in valText -> valText.substringBefore("..").toDoubleOrNull() to
                    valText.substringAfter("..").toDoubleOrNull()
                else -> {
                    val n = valText.toDoubleOrNull()
                    n to n
                }
            }
            return ItemTerm(ItemTerm.Kind.COUNT, op = op, range = range, neg = neg)
        }
        val eq = ExecCondSupport.indexOfTopLevel(body, '=')
        val tilde = ExecCondSupport.indexOfTopLevel(body, '~')
        val opIndex = when {
            eq >= 0 -> eq
            tilde >= 0 -> tilde
            else -> -1
        }
        val key = if (opIndex >= 0) body.substring(0, opIndex).trim() else body.trim()
        val op = when {
            opIndex < 0 -> null
            body[opIndex] == '=' -> "="
            else -> "~"
        }
        val value = if (opIndex >= 0) SnbtLite.parseValue(body.substring(opIndex + 1).trim()) else null
        return ItemTerm(ItemTerm.Kind.COMPONENT, key = key, op = op, value = value, neg = neg)
    }

    /** 26.3 slot_source.filtered 的 item_filter：items / count / components 的常用 SNBT 形式。 */
    private fun matchesItemFilterMap(item: GridItem?, filter: Map<String, SnbtLite.Value>, notes: MutableList<String>): Boolean {
        // 空槽位在 26.3 的 ItemPredicate 里等价于空气/数量 0：空 item_filter 能选中它，带 items/count/components 的过滤则不能。
        val effective = item ?: GridItem(id = "minecraft:air", count = 0)
        val itemsVal = filter["items"]
        if (itemsVal != null) {
            val ids = when (itemsVal) {
                is SnbtLite.Value.Str -> listOf(itemsVal.v)
                is SnbtLite.Value.ListV -> itemsVal.items.mapNotNull { (it as? SnbtLite.Value.Str)?.v }
                else -> emptyList()
            }
            if (ids.isEmpty()) return false
            val itemId = normBlock(effective.id)
            val matched = ids.any { raw ->
                if (raw.startsWith("#")) {
                    ItemTags.itemsForTag(raw)?.any { normBlock(it) == itemId } == true
                } else normBlock(raw) == itemId
            }
            if (!matched) return false
        }
        (filter["count"] as? SnbtLite.Value.Num)?.let { if (effective.count.toDouble() != it.v) return false }
        (filter["count"] as? SnbtLite.Value.Compound)?.let { c ->
            val min = (c.map["min"] as? SnbtLite.Value.Num)?.v
            val max = (c.map["max"] as? SnbtLite.Value.Num)?.v
            if (min != null && effective.count < min) return false
            if (max != null && effective.count > max) return false
        }
        fun componentValue(rawKey: String): SnbtLite.Value? {
            val key = normalizeComponent(rawKey)
            if (key == "damage" || key == "minecraft:damage") {
                effective.damage?.let { return SnbtLite.Value.Num(it.toDouble()) }
            }
            return effective.components[key] ?: effective.components[rawKey]
        }
        filter["components"]?.let { raw ->
            val comps = raw as? SnbtLite.Value.Compound ?: run {
                notes.add("filtered 的 components 不是复合 SNBT，按不匹配处理")
                return false
            }
            comps.map.forEach { (k, v) ->
                val actual = componentValue(k)
                // 1.26.3 的 components 精确匹配；网格物品通常只带用户填写组件，按部分匹配近似
                if (actual != null && !SnbtLite.matches(v, actual)) {
                    notes.add("filtered 的组件 $k 与网格物品记录不一致，按不匹配处理")
                    return false
                }
                if (actual == null) {
                    notes.add("filtered 的组件 $k 在网格物品上未建模，按不匹配处理")
                    return false
                }
            }
        }
        filter["predicates"]?.let { raw ->
            val preds = raw as? SnbtLite.Value.Compound ?: run {
                notes.add("filtered 的 predicates 不是复合 SNBT，按不匹配处理")
                return false
            }
            notes.add("filtered 的 predicates 仅按组件 SNBT 部分匹配近似，未建模的谓词可能判错")
            preds.map.forEach { (k, v) ->
                val actual = componentValue(k)
                if (actual == null || !SnbtLite.matches(v, actual)) {
                    notes.add("filtered 的 predicates 组件 $k 与网格物品记录不一致，按不匹配处理")
                    return false
                }
            }
        }
        return true
    }

    private fun componentId(key: String): String {
        val k = key.trim().lowercase()
        return if (k.contains(':')) k else "minecraft:$k"
    }

    private fun parseComponentItemStack(v: SnbtLite.Value?): GridItem? {
        val m = (v as? SnbtLite.Value.Compound)?.map ?: return null
        val id = (m["id"] as? SnbtLite.Value.Str)?.v ?: return null
        val count = ((m["count"] ?: m["Count"]) as? SnbtLite.Value.Num)?.v?.toInt() ?: 1
        val damage = ((m["damage"] ?: m["Damage"]) as? SnbtLite.Value.Num)?.v?.toInt()
        val comps = (m["components"] as? SnbtLite.Value.Compound)?.map
            ?: (m["components"] as? SnbtLite.Value.Str)?.v
                ?.let { SnbtLite.parseCompoundLenient(it) }
            ?: emptyMap()
        return GridItem(
            id = if (id.contains(':')) id else "minecraft:$id",
            count = count,
            damage = damage,
            components = comps
        )
    }

    /** 26.3 contents 槽位源：展开物品容器组件里的槽位（保留空槽位以匹配 limit/filtered 语义）。 */
    private fun expandComponentContents(item: GridItem, component: String): List<SlotCandidate> {
        val wanted = componentId(component)
        val raw = item.components.entries
            .firstOrNull { componentId(it.key) == wanted }?.value
            ?: return emptyList()
        val listValue = when (raw) {
            is SnbtLite.Value.ListV -> raw
            is SnbtLite.Value.Str -> SnbtLite.parseValue(raw.v) as? SnbtLite.Value.ListV
            else -> null
        }
        val entries = listValue?.items ?: return emptyList()
        if (entries.isEmpty()) return emptyList()
        val slotItems = mutableMapOf<Int, GridItem?>()
        var maxSlot = -1
        entries.forEachIndexed { index, entry ->
            val m = (entry as? SnbtLite.Value.Compound)?.map
            val slot = (m?.get("slot") as? SnbtLite.Value.Num)?.v?.toInt() ?: index
            val stackVal = if (m != null && m.containsKey("item")) m["item"] else entry
            slotItems[slot] = parseComponentItemStack(stackVal)
            if (slot > maxSlot) maxSlot = slot
        }
        if (maxSlot < 0) return emptyList()
        return (0..maxSlot).map { i -> SlotCandidate("contents.$i", slotItems[i]) }
    }

    private fun normalizeComponent(key: String): String {
        val k = key.trim()
        return when {
            k == "damage" -> "damage"
            k.startsWith("minecraft:") -> k
            else -> "minecraft:$k"
        }
    }

    private fun entitySlotCandidates(e: GridEntity): List<SlotCandidate> {
        val known = linkedSetOf<String>()
        when (EntityRegistry.categoryOf(e.id)) {
            EntityRegistry.Category.PLAYER -> {
                for (i in 0..8) known += "hotbar.$i"
                // 网格主栏键使用 NBT 内部槽 9-35；external inventory.0-26 会在 slotMatches 里 +9。
                for (i in 0..35) known += "inventory.$i"
                known += listOf("armor.head", "armor.chest", "armor.legs", "armor.feet")
                known += listOf("weapon.mainhand", "weapon.offhand")
            }
            EntityRegistry.Category.HOSTILE, EntityRegistry.Category.PASSIVE -> {
                known += listOf("armor.head", "armor.chest", "armor.legs", "armor.feet")
                known += listOf("weapon.mainhand", "weapon.offhand")
                // 只有能装东西的动物才有 container 槽（见下方 container.N 范围）
            }
            else -> Unit
        }
        if (e.id.removePrefix("minecraft:") in setOf("donkey", "mule", "llama", "trader_llama")) {
            for (i in 0..14) known += "container.$i"
        }
        known += e.items.keys
        return known.map { key ->
            SlotCandidate(key, e.items[key] ?: e.items[key.removePrefix("slot.")])
        }
    }

    private fun blockSlotCandidates(block: GridBlock): List<SlotCandidate> {
        val containerBlocks = setOf(
            "chest", "trapped_chest", "barrel", "furnace", "blast_furnace", "smoker",
            "dispenser", "dropper", "hopper", "brewing_stand", "shulker_box"
        )
        val base = block.id.removePrefix("minecraft:")
        val hasContainer = base in containerBlocks || base.endsWith("_shulker_box")
        val keys = linkedSetOf<String>()
        if (hasContainer) {
            val capacity = when (base) {
                "chest", "trapped_chest", "barrel", "shulker_box" -> 27
                "dispenser", "dropper" -> 9
                "hopper" -> 5
                "furnace", "blast_furnace", "smoker" -> 3
                "brewing_stand" -> 5
                else -> if (base.endsWith("_shulker_box")) 27 else 27
            }
            val maxKey = block.items.keys.maxOrNull() ?: -1
            val count = maxOf(capacity, maxKey + 1)
            for (i in 0 until count) keys += "container.$i"
        }
        for (i in block.items.keys) keys += "container.$i"
        return keys.map { key ->
            SlotCandidate(key, block.items[key.removePrefix("container.").toIntOrNull()])
        }
    }

    private fun entityHasSlots(e: GridEntity, matchSlot: SlotMatch): Boolean =
        matchSlot.selectAll(entitySlotCandidates(e)).isNotEmpty()

    private fun blockHasSlots(block: GridBlock, matchSlot: SlotMatch): Boolean =
        matchSlot.selectAll(blockSlotCandidates(block)).isNotEmpty()

    /** 原版 SlotRanges 实际认识的内置槽位名/通配符；不支持 `0..8` 区间或负槽位。 */
    private fun isKnownSlotSourceName(raw: String): Boolean {
        val name = raw.trim().removePrefix("slot.")
        val fixed = setOf(
            "contents", "weapon", "weapon.mainhand", "weapon.offhand", "weapon.*",
            "armor.head", "armor.chest", "armor.legs", "armor.feet", "armor.body", "armor.*",
            "saddle", "horse.chest", "player.cursor", "player.crafting.*",
            "container.*", "hotbar.*", "inventory.*", "enderchest.*",
            "mob.inventory.*", "horse.*"
        )
        if (name in fixed) return true
        val m = Regex("^(container|hotbar|inventory|enderchest|mob\\.inventory|horse|player\\.crafting)\\.(\\d+)$")
            .matchEntire(name) ?: return false
        val n = m.groupValues[2].toIntOrNull() ?: return false
        val max = when (m.groupValues[1]) {
            "container" -> 53
            "hotbar" -> 8
            "inventory", "enderchest" -> 26
            "mob.inventory" -> 7
            "horse" -> 14
            "player.crafting" -> 3
            else -> -1
        }
        return n in 0..max
    }

    /**
     * 解析 Java 26.3 的 <slots> / slot_source：
     *  - 内置槽位名/通配符（weapon.mainhand、container.* 等；校验原版名称）；
     *  - 自定义 SNBT：slot_range / group / empty / limit_slots / filtered / contents。
     */
    private fun slotSourceMatcher(token: String, notes: MutableList<String>): SlotMatch? {
        val t = token.trim()
        if (!t.startsWith("{")) {
            if (!isKnownSlotSourceName(t)) {
                notes.add("槽位源 $t 不是原版认识的槽位名/通配符（原版不支持 0..8 区间或负槽位），已按未参与筛选处理")
                return null
            }
            return SlotMatch { key, item ->
                if (slotMatches(t, key)) listOf(SlotCandidate(key, item)) else emptyList()
            }
        }
        val map = SnbtLite.parseCompound(t) ?: run {
            notes.add("自定义 slot_source SNBT 解析失败：$t")
            return null
        }
        fun str(key: String): String? = (map[key] as? SnbtLite.Value.Str)?.v
        val type = str("type")?.removePrefix("minecraft:")?.lowercase()
            ?: run {
                notes.add("自定义 slot_source 缺少 type 字段：$t")
                return null
            }
        fun innerSource(): SlotMatch? {
            val innerVal = map["slot_source"]
            return when (innerVal) {
                is SnbtLite.Value.Compound -> slotSourceMatcher(SnbtLite.serialize(innerVal), notes)
                is SnbtLite.Value.Str -> {
                    notes.add("嵌套 slot_source 必须是复合 SNBT（原版不接受字符串 ${innerVal.v}），已按未参与筛选处理")
                    null
                }
                else -> null
            }
        }
        return when (type) {
            "slot_range" -> {
                val slots = str("slots")
                if (slots.isNullOrBlank()) {
                    notes.add("slot_range 缺少 slots 字段：$t")
                    null
                } else if (!isKnownSlotSourceName(slots)) {
                    notes.add("slot_range 的 slots=$slots 原版不认识（不支持 0..8 这类区间或负槽位，请改用 hotbar.* 等通配符），已按未参与筛选处理")
                    null
                } else {
                    val src = str("source")
                    if (src != null && src !in setOf("this", "container", "block")) {
                        notes.add("slot_range 的 source=$src 未建模，按当前网格目标近似")
                    }
                    SlotMatch { key, item ->
                        if (slotMatches(slots, key)) listOf(SlotCandidate(key, item)) else emptyList()
                    }
                }
            }
            "group" -> {
                val terms = (map["terms"] as? SnbtLite.Value.ListV)?.items
                if (terms == null || terms.isEmpty()) {
                    notes.add("group slot_source 缺少 terms：$t")
                    null
                } else {
                    val matchers = terms.map { term ->
                        when (term) {
                            is SnbtLite.Value.Compound -> slotSourceMatcher(SnbtLite.serialize(term), notes)
                            else -> null
                        }
                    }
                    if (matchers.any { it == null }) {
                        notes.add("group slot_source 含未建模的引用项，已按未参与筛选处理：$t")
                        null
                    } else {
                        val usable = matchers.filterNotNull()
                        object : SlotMatch {
                            override fun select(key: String, item: GridItem?) =
                                usable.flatMap { it.select(key, item) }
                            override fun selectAll(slots: List<SlotCandidate>) =
                                usable.flatMap { it.selectAll(slots) }
                        }
                    }
                }
            }
            "empty" -> SlotMatch { _, _ -> emptyList() }
            "limit_slots" -> {
                val limit = (map["limit"] as? SnbtLite.Value.Num)?.v?.toInt()
                val inner = innerSource()
                if (limit == null || inner == null) {
                    notes.add("limit_slots 缺少 limit/slot_source，已按未参与筛选处理：$t")
                    null
                } else if (limit <= 0) {
                    SlotMatch { _, _ -> emptyList() }
                } else {
                    notes.add("limit_slots 按前 $limit 个候选槽位近似（槽位顺序可能与游戏内不同）")
                    object : SlotMatch {
                        override fun select(key: String, item: GridItem?) =
                            inner.select(key, item).take(limit)
                        override fun selectAll(slots: List<SlotCandidate>) =
                            inner.selectAll(slots).take(limit)
                    }
                }
            }
            "filtered" -> {
                val inner = innerSource()
                val filter = map["item_filter"] as? SnbtLite.Value.Compound
                if (inner == null || filter == null) {
                    notes.add("filtered slot_source 缺少 slot_source/item_filter，已按未参与筛选处理：$t")
                    null
                } else {
                    object : SlotMatch {
                        override fun select(key: String, item: GridItem?) =
                            inner.select(key, item).filter { candidate ->
                                matchesItemFilterMap(candidate.item, filter.map, notes)
                            }
                        override fun selectAll(slots: List<SlotCandidate>) =
                            inner.selectAll(slots).filter { candidate ->
                                matchesItemFilterMap(candidate.item, filter.map, notes)
                            }
                    }
                }
            }
            "contents" -> {
                val inner = innerSource()
                val component = (map["component"] as? SnbtLite.Value.Str)?.v?.trim()
                val validComponents = setOf("container", "bundle_contents", "charged_projectiles")
                val compShort = component?.removePrefix("minecraft:")?.lowercase()
                if (inner == null || component.isNullOrBlank()) {
                    notes.add("contents slot_source 缺少 slot_source/component，已按未参与筛选处理：$t")
                    null
                } else if (compShort !in validComponents) {
                    notes.add("contents slot_source 的 component=$component 原版不支持（仅 container/bundle_contents/charged_projectiles），已按未参与筛选处理")
                    null
                } else {
                    fun expand(candidate: SlotCandidate): List<SlotCandidate> {
                        val it = candidate.item ?: return emptyList()
                        return expandComponentContents(it, component)
                    }
                    object : SlotMatch {
                        override fun select(key: String, item: GridItem?) =
                            inner.select(key, item).flatMap { expand(it) }
                        override fun selectAll(slots: List<SlotCandidate>) =
                            inner.selectAll(slots).flatMap { expand(it) }
                    }
                }
            }
            else -> {
                notes.add("自定义 slot_source 类型 ${type} 未建模，已按未参与筛选处理")
                null
            }
        }
    }

    private fun parseRange(v: String): Pair<Double?, Double?> {
        val t = v.trim()
        return if (".." in t) {
            t.substringBefore("..").toDoubleOrNull() to t.substringAfter("..").toDoubleOrNull()
        } else {
            val n = t.toDoubleOrNull()
            n to n
        }
    }

    private fun normBlock(s: String): String =
        if (s.contains(':')) s.lowercase() else "minecraft:${s.lowercase()}"

    private fun posKey(p: Triple<Int, Int, Int>): String = "${p.first},${p.second},${p.third}"

    private fun readPos(
        tokens: List<String>,
        start: Int,
        origin: Triple<Double, Double, Double>,
        notes: MutableList<String>,
        yaw: Double = 0.0,
        pitch: Double = 0.0,
        anchorEyes: Boolean = false,
        eyeY: Double = 1.62
    ): Triple<Int, Int, Int>? {
        val x = tokens.getOrNull(start) ?: return null
        val y = tokens.getOrNull(start + 1) ?: return null
        val z = tokens.getOrNull(start + 2) ?: return null
        if (x.startsWith("^") || y.startsWith("^") || z.startsWith("^")) {
            val left = x.trim().removePrefix("^").toDoubleOrNull() ?: 0.0
            val up = y.trim().removePrefix("^").toDoubleOrNull() ?: 0.0
            val forward = z.trim().removePrefix("^").toDoubleOrNull() ?: 0.0
            val yawRad = Math.toRadians(yaw)
            val pitchRad = Math.toRadians(pitch)
            val baseY = origin.second + if (anchorEyes) eyeY else 0.0
            val fx = -sin(yawRad) * cos(pitchRad)
            val fy = -sin(pitchRad)
            val fz = cos(yawRad) * cos(pitchRad)
            val lx = cos(yawRad)
            val lz = sin(yawRad)
            val ux = sin(yawRad) * sin(pitchRad)
            val uy = cos(pitchRad)
            val uz = -cos(yawRad) * sin(pitchRad)
            return Triple(
                floor(origin.first + left * lx + up * ux + forward * fx).toInt(),
                floor(baseY + up * uy + forward * fy).toInt(),
                floor(origin.third + left * lz + up * uz + forward * fz).toInt()
            )
        }
        fun c(v: String, base: Double): Int {
            val t = v.trim()
            return when {
                t == "~" -> floor(base).toInt()
                t.startsWith("~") -> floor(base + (t.substring(1).toDoubleOrNull() ?: 0.0)).toInt()
                else -> t.toDoubleOrNull()?.let { floor(it).toInt() }
                    ?: floor(base).toInt()
            }
        }
        return Triple(c(x, origin.first), c(y, origin.second), c(z, origin.third))
    }

    private fun eyeHeight(e: GridEntity): Double =
        if (e.isPlayer) 1.62 else e.hitboxHeight * 0.85

    private fun compareRegions(
        world: GridWorld,
        a: Triple<Int, Int, Int>,
        b: Triple<Int, Int, Int>,
        dest: Triple<Int, Int, Int>,
        mode: String,
        notes: MutableList<String>
    ): Boolean {
        val x1 = minOf(a.first, b.first); val x2 = maxOf(a.first, b.first)
        val y1 = minOf(a.second, b.second); val y2 = maxOf(a.second, b.second)
        val z1 = minOf(a.third, b.third); val z2 = maxOf(a.third, b.third)
        val volume = (x2 - x1 + 1L) * (y2 - y1 + 1L) * (z2 - z1 + 1L)
        if (volume > 4096) {
            notes.add("blocks 区域体积 $volume 过大（上限 4096），该条件未参与筛选")
            return true
        }
        val masked = mode.equals("masked", true)
        for (x in x1..x2) for (y in y1..y2) for (z in z1..z2) {
            val srcRaw = world.blocks["$x,$y,$z"]?.id
            if (masked && (srcRaw == null || normBlock(srcRaw) == "minecraft:air")) continue
            val src = srcRaw ?: return false
            val dx = dest.first + (x - x1)
            val dy = dest.second + (y - y1)
            val dz = dest.third + (z - z1)
            val dst = world.blocks["$dx,$dy,$dz"]?.id ?: return false
            if (normBlock(src) != normBlock(dst)) return false
        }
        return true
    }

    fun tokenize(s: String): List<String> {
        val out = mutableListOf<String>()
        val sb = StringBuilder()
        var brace = 0
        var quote: Char? = null
        for (c in s) {
            when {
                quote != null -> {
                    sb.append(c)
                    if (c == quote) quote = null
                }
                c == '"' || c == '\'' -> {
                    quote = c
                    sb.append(c)
                }
                c == '{' || c == '[' -> {
                    brace++
                    sb.append(c)
                }
                c == '}' || c == ']' -> {
                    brace--
                    sb.append(c)
                }
                c.isWhitespace() && brace == 0 -> {
                    if (sb.isNotEmpty()) {
                        out.add(sb.toString())
                        sb.clear()
                    }
                }
                else -> sb.append(c)
            }
        }
        if (sb.isNotEmpty()) out.add(sb.toString())
        return out
    }
}
