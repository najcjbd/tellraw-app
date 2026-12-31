package com.tellraw.app.model

import com.tellraw.app.util.ExecuteConverter
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 解析“多命令 tag 方案”，并在网格实体上模拟：
 *
 *   execute as @a <条件> run tag @s add t1
 *   execute as @a <条件> run tag @s add t2
 *   tellraw @a[tag=t1,tag=t2] {...}
 *   tag @a[tag=t1] remove t1
 *   tag @a[tag=t2] remove t2
 *
 * 模拟时：
 *  - 每条 tag add 行按候选实体逐个求值（[GridConditionEvaluator] 会把 @s 当候选实体），
 *    通过的实体获得虚拟 tag；
 *  - 最终 tellraw 行用 [SelectorEvaluator] 求值，tag= 参数就能选中对应实体；
 *  - remove 行在 tellraw 之后执行，不参与“谁收到 tellraw”的选择。
 *
 * 这是离线近似：未建模条件会保留提醒，并按“未参与筛选”处理（与网格既有口径一致）。
 */
object GridCommandPlanParser {

    data class TaggedCondition(
        val tag: String,
        val prefix: String,
        val tagTarget: String,
        val remove: Boolean = false
    )

    data class TagPlan(
        val tellrawSelector: String,
        val conditions: List<TaggedCondition>,
        val notes: List<String> = emptyList(),
        /** 最终行是 `execute <prefix> run tellraw …` 时的前缀；普通 `tellraw …` 为 null。 */
        val finalPrefix: String? = null
    )

    data class Result(val matched: List<GridEntity>, val notes: List<String>)

    fun parse(input: String): TagPlan? {
        val lines = input.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.size < 2) return null

        val notes = mutableListOf<String>()
        var tellrawSelector: String? = null
        var finalPrefix: String? = null
        val conditions = mutableListOf<TaggedCondition>()
        var seenTellraw = false

        fun parseTellrawSelector(text: String): String? {
            val rest = text.removePrefix("tellraw").trimStart()
            val sp = firstTopLevelSpace(rest)
            if (sp <= 0) {
                notes.add("tellraw 行缺少选择器，已忽略该行")
                return null
            }
            return rest.substring(0, sp).trim()
        }

        for (line in lines) {
            when {
                line == "tellraw" || line.startsWith("tellraw ") -> {
                    val sel = parseTellrawSelector(line) ?: continue
                    seenTellraw = true
                    if (tellrawSelector == null) tellrawSelector = sel
                    else if (tellrawSelector != sel) notes.add("检测到多条不同的 tellraw 行，按第一条模拟")
                }
                line == "execute" || line.startsWith("execute ") -> {
                    val runIdx = findTopLevelRun(line) ?: continue
                    val prefix = stripInjectedAnchor(line.substring(0, runIdx).trim())
                    val rest = line.substring(runIdx + 3).trimStart()
                    if (rest.startsWith("tag ")) {
                        if (seenTellraw) {
                            notes.add("tellraw 之后的 tag 行不影响收信人选择模拟")
                            continue
                        }
                        val body = rest.removePrefix("tag ").trim()
                        val addIdx = body.indexOf(" add ")
                        val removeIdx = body.indexOf(" remove ")
                        val idx = if (addIdx > 0) addIdx else removeIdx
                        if (idx <= 0) continue
                        val remove = addIdx <= 0
                        val tagTarget = body.substring(0, idx).trim()
                        val keywordLen = if (remove) 8 else 5
                        val tag = body.substring(idx + keywordLen).trim().substringBefore(' ')
                        if (tagTarget.isBlank() || tag.isBlank()) continue
                        conditions.add(TaggedCondition(tag, prefix, tagTarget, remove))
                    } else if (rest == "tellraw" || rest.startsWith("tellraw ")) {
                        val sel = parseTellrawSelector(rest) ?: continue
                        seenTellraw = true
                        if (tellrawSelector == null) {
                            tellrawSelector = sel
                            finalPrefix = prefix.takeIf { it != "execute" }
                        } else if (tellrawSelector != sel) {
                            notes.add("检测到多条不同的 tellraw 行，按第一条模拟")
                        }
                    }
                }
                line.startsWith("tag ") -> {
                    if (seenTellraw) {
                        notes.add("tellraw 之后的 tag 行不影响收信人选择模拟")
                        continue
                    }
                    val body = line.removePrefix("tag ").trim()
                    val addIdx = body.indexOf(" add ")
                    val removeIdx = body.indexOf(" remove ")
                    val idx = if (addIdx > 0) addIdx else removeIdx
                    if (idx > 0) {
                        val remove = addIdx <= 0
                        val tagTarget = body.substring(0, idx).trim()
                        val keywordLen = if (remove) 8 else 5
                        val tag = body.substring(idx + keywordLen).trim().substringBefore(' ')
                        if (tagTarget.isNotBlank() && tag.isNotBlank()) {
                            conditions.add(TaggedCondition(tag, "execute", tagTarget, remove))
                        }
                    } else {
                        notes.add("无法识别的 tag 行：$line")
                    }
                }
            }
        }

        val selector = tellrawSelector ?: return null
        if (conditions.isEmpty()) {
            notes.add("没有识别到 tag add 行；按普通 tellraw 选择器求值")
        }
        return TagPlan(selector, conditions, notes.distinct(), finalPrefix)
    }

    /**
     * 单条 execute 链的逐步求值（供网格普通命令使用），与 tag 方案共用同一 context 引擎。
     * 返回最终收信人集合；无法解析返回 null。
     */
    fun evaluateChain(
        prefix: String,
        targetSelector: String,
        entities: List<GridEntity>,
        executor: GridEntity? = null,
        target: VersionSpec? = null,
        world: GridConditionEvaluator.GridWorld = GridConditionEvaluator.GridWorld(),
        baseOrigin: Triple<Double, Double, Double> = Triple(0.0, -60.0, 0.0),
        edition: String = "java"
    ): Result? {
        if (prefix.isBlank()) return null
        val notes = mutableListOf<String>()
        val trimmed = prefix.trimStart()
        if (trimmed.startsWith("if ") || trimmed.startsWith("unless ")) {
            // 只写条件的“附加条件”：按收信人逐个过滤，而不是先用命令源门控再让 @a 选全部。
            val recipients = SelectorEvaluator.evaluate(
                selector = targetSelector,
                entities = entities,
                executor = executor,
                edition = edition,
                origin = baseOrigin,
                target = target
            ).also { notes.addAll(it.notes) }.matched
            val matched = recipients.filter { e ->
                val r = GridConditionEvaluator.evaluate(
                    trimmed, e, entities, target, world, baseOrigin
                )
                notes.addAll(r.notes)
                r.ok
            }
            return Result(matched, notes.distinct())
        }
        val transients = mutableListOf<GridEntity>()
        val contexts = evaluateParts(
            trimmed, entities, executor, edition, baseOrigin, target, world, notes, transients
        )
        val pool = entities + transients
        val matched = contexts.flatMap { ctx ->
            SelectorEvaluator.evaluate(
                selector = targetSelector,
                entities = pool,
                executor = ctx.entity,
                edition = edition,
                origin = ctx.origin,
                target = target
            ).also { notes.addAll(it.notes) }.matched
        }.distinctBy { it.uid }
        return Result(matched, notes.distinct())
    }

    private fun prefixHasSummon(prefix: String): Boolean =
        ExecuteConverter.parseExecuteParts(prefix, mutableListOf())
            ?.any { it.tokens.firstOrNull() == "summon" } == true

    fun evaluate(
        plan: TagPlan,
        entities: List<GridEntity>,
        baseOrigin: Triple<Double, Double, Double>,
        executor: GridEntity? = null,
        target: VersionSpec? = null,
        world: GridConditionEvaluator.GridWorld = GridConditionEvaluator.GridWorld()
    ): Result {
        val notes = plan.notes.toMutableList()
        val virtualTags = mutableMapOf<String, MutableSet<String>>()
        val edition = if (target?.edition == VersionSpec.Edition.BEDROCK) "bedrock" else "java"

        fun currentEntities(): List<GridEntity> = entities.map { e ->
            val added = virtualTags[e.uid]
            if (added.isNullOrEmpty()) e else e.copy(tags = e.tags + added)
        }

        for (condition in plan.conditions) {
            if (prefixHasSummon(condition.prefix)) {
                notes.add("summon 只在单链模拟中支持；tag 方案里未建模")
                continue
            }
            val contexts = evaluateParts(
                prefix = condition.prefix,
                entities = currentEntities(),
                executor = executor,
                edition = edition,
                baseOrigin = baseOrigin,
                target = target,
                world = world,
                notes = notes
            )
            if (contexts.isEmpty()) {
                notes.add("该 tag 条件的执行者为空（as/on 没有选中实体，或关系未设置）")
                continue
            }
            for (ctx in contexts) {
                val targets = if (condition.tagTarget == "@s") listOf(ctx.entity)
                else SelectorEvaluator.evaluate(
                    selector = condition.tagTarget,
                    entities = currentEntities(),
                    executor = ctx.entity,
                    edition = edition,
                    origin = ctx.origin,
                    target = target
                ).also { notes.addAll(it.notes) }.matched
                for (m in targets) {
                    if (condition.remove) {
                        virtualTags[m.uid]?.remove(condition.tag)
                    } else {
                        virtualTags.getOrPut(m.uid) { mutableSetOf() }.add(condition.tag)
                    }
                }
            }
        }

        val augmented = currentEntities()
        val matched = if (plan.finalPrefix != null) {
            if (prefixHasSummon(plan.finalPrefix)) {
                notes.add("summon 只在单链模拟中支持；tag 最终行未建模")
                return Result(emptyList(), notes.distinct())
            }
            val contexts = evaluateParts(
                prefix = plan.finalPrefix,
                entities = augmented,
                executor = executor,
                edition = edition,
                baseOrigin = baseOrigin,
                target = target,
                world = world,
                notes = notes
            )
            contexts.flatMap { ctx ->
                SelectorEvaluator.evaluate(
                    selector = plan.tellrawSelector,
                    entities = augmented,
                    executor = ctx.entity,
                    edition = edition,
                    origin = ctx.origin,
                    target = target
                ).also { notes.addAll(it.notes) }.matched
            }.distinctBy { it.uid }
        } else {
            val final = SelectorEvaluator.evaluate(
                selector = plan.tellrawSelector,
                entities = augmented,
                executor = executor,
                edition = edition,
                origin = baseOrigin,
                target = target
            )
            notes.addAll(final.notes)
            final.matched
        }
        return Result(matched, notes.distinct())
    }

    /**
     * 按 tag 命令里的 as/on 修饰，把执行者解析到最后一批实体。
     * at/positioned 交给 [GridConditionEvaluator.resolveOrigin]；其余修饰不影响筛选。
     * summon 生成物未知，返回空（并提示）。
     */
    private data class ExecContext(
        val entity: GridEntity,
        val origin: Triple<Double, Double, Double>,
        val yaw: Double = 0.0,
        val pitch: Double = 0.0,
        val dimension: String = "minecraft:overworld",
        val anchorEyes: Boolean = false
    )

    private fun ExecContext.contextKey(): String =
        "${entity.uid}|${origin.first}|${origin.second}|${origin.third}|$yaw|$pitch|$dimension|$anchorEyes"

    /**
     * 逐步执行 execute 前缀：as/on 换执行者，at/positioned/rotated/facing/align/anchored 更新
     * 执行位置、旋转、维度和锚点，if/unless 立即对当时上下文求值。
     */
    private fun evaluateParts(
        prefix: String,
        entities: List<GridEntity>,
        executor: GridEntity?,
        edition: String,
        baseOrigin: Triple<Double, Double, Double>,
        target: VersionSpec?,
        world: GridConditionEvaluator.GridWorld,
        notes: MutableList<String>,
        transients: MutableList<GridEntity>? = null
    ): List<ExecContext> {
        val parts = ExecuteConverter.parseExecuteParts(prefix, notes) ?: return emptyList()
        // 没有执行者时，命令由命令源从 baseOrigin 执行；不能把每个候选实体都当成 @s。
        val sourceEntity = executor ?: GridEntity(
            uid = "__command_source", id = "minecraft:player",
            x = baseOrigin.first, y = baseOrigin.second, z = baseOrigin.third
        )
        val hasEntityModifier = parts.any {
            it.tokens.firstOrNull() in setOf("as", "on")
        }
        val hasSummon = parts.any { it.tokens.firstOrNull() == "summon" }
        var contexts = when {
            executor != null -> listOf(
                ExecContext(
                    entity = executor,
                    origin = baseOrigin,
                    yaw = executor.rotationY ?: 0.0,
                    pitch = executor.rotationX ?: 0.0,
                    dimension = world.dimension
                )
            )
            !hasEntityModifier || hasSummon -> listOf(
                ExecContext(sourceEntity, baseOrigin, 0.0, 0.0, world.dimension)
            )
            else -> entities.map {
                ExecContext(
                    entity = it,
                    origin = baseOrigin,
                    yaw = it.rotationY ?: 0.0,
                    pitch = it.rotationX ?: 0.0,
                    dimension = world.dimension
                )
            }
        }

        fun selectEntities(selector: String, ctx: ExecContext): List<GridEntity> =
            SelectorEvaluator.evaluate(
                selector = selector,
                entities = if (transients == null) entities else entities + transients,
                executor = ctx.entity,
                edition = edition,
                origin = ctx.origin,
                target = target
            ).also { notes.addAll(it.notes) }.matched

        fun angleValue(text: String, base: Double): Double {
            val t = text.trim()
            return when {
                t == "~" -> base
                t.startsWith("~") -> base + (t.substring(1).toDoubleOrNull() ?: 0.0)
                else -> t.toDoubleOrNull() ?: base
            }
        }

        var summonCounter = 0
        for (part in parts) {
            val conditionText = part.conditionText
            if (conditionText != null) {
                contexts = contexts.mapNotNull { ctx ->
                    val worldForCtx = world.forDimension(ctx.dimension)
                    val r = GridConditionEvaluator.evaluate(
                        conditionText, ctx.entity,
                        if (transients == null) entities else entities + transients,
                        target, worldForCtx, ctx.origin,
                        ctx.yaw, ctx.pitch, ctx.anchorEyes
                    )
                    notes.addAll(r.notes)
                    if (r.ok) ctx else null
                }
                continue
            }

            val tokens = part.tokens
            when (tokens.firstOrNull()) {
                "as" -> {
                    val selector = tokens.getOrNull(1)
                    if (selector == null) {
                        notes.add("as 缺少选择器，已忽略")
                    } else {
                        contexts = contexts.flatMap { ctx ->
                            selectEntities(selector, ctx).map {
                                ctx.copy(entity = it)
                            }
                        }.distinctBy { it.contextKey() }
                        if (contexts.isEmpty()) notes.add("as $selector 没有选中网格实体")
                    }
                }
                "on" -> {
                    val relation = tokens.getOrNull(1)
                    if (relation == null) {
                        notes.add("on 缺少关系，已忽略")
                    } else {
                        val next = mutableListOf<ExecContext>()
                        var missing = 0
                        for (ctx in contexts) {
                            val uids = ctx.entity.relations[relation].orEmpty()
                            if (uids.isEmpty()) missing++
                            for (uid in uids) {
                                val related = (if (transients == null) entities else entities + transients)
                                    .firstOrNull { it.uid == uid }
                                if (related == null) {
                                    notes.add("on $relation 指向的实体 $uid 不在场上")
                                } else {
                                    // on 只换执行者，不改变执行位置/旋转/维度。
                                    next.add(ctx.copy(entity = related))
                                }
                            }
                        }
                        if (missing > 0) notes.add("$missing 个执行者没有设置 on $relation 关系")
                        contexts = next.distinctBy { it.contextKey() }
                    }
                }
                "at" -> {
                    val selector = tokens.getOrNull(1)
                    if (selector == null) {
                        notes.add("at 缺少选择器，已忽略")
                    } else {
                        contexts = contexts.flatMap { ctx ->
                            val targets = selectEntities(selector, ctx)
                            if (targets.isEmpty()) {
                                notes.add("at $selector 没有选中实体，分支终止")
                                emptyList()
                            } else {
                                targets.map { first ->
                                    ctx.copy(
                                        origin = Triple(first.x, first.y, first.z),
                                        yaw = first.rotationY ?: ctx.yaw,
                                        pitch = first.rotationX ?: ctx.pitch
                                    )
                                }
                            }
                        }
                    }
                }
                "positioned" -> {
                    val first = tokens.getOrNull(1)
                    when (first) {
                        "as" -> {
                            val selector = tokens.getOrNull(2)
                            if (selector == null) {
                                notes.add("positioned as 缺少选择器，已忽略")
                            } else {
                                contexts = contexts.flatMap { ctx ->
                                    val targets = selectEntities(selector, ctx)
                                    if (targets.isEmpty()) {
                                        notes.add("positioned as $selector 没有选中实体，分支终止")
                                        emptyList()
                                    } else {
                                        targets.map { targetEntity ->
                                            ctx.copy(
                                                origin = Triple(
                                                    targetEntity.x, targetEntity.y, targetEntity.z
                                                ),
                                                anchorEyes = false
                                            )
                                        }
                                    }
                                }.distinctBy { it.contextKey() }
                            }
                        }
                        "over" -> notes.add("execute positioned over（高度图）未建模，原点保持不变")
                        else -> {
                            val ys = tokens.getOrNull(2)
                            val zs = tokens.getOrNull(3)
                            if (first == null || ys == null || zs == null) {
                                notes.add("positioned 参数不完整，已忽略")
                            } else if (
                                first.startsWith("^") || ys.startsWith("^") || zs.startsWith("^")
                            ) {
                                contexts = contexts.map { ctx ->
                                    val p = localToWorld(first, ys, zs, ctx, notes)
                                    ctx.copy(origin = p, anchorEyes = false)
                                }
                            } else {
                                contexts = contexts.map { ctx ->
                                    ctx.copy(
                                        origin = Triple(
                                            coord(first, ctx.origin.first, notes),
                                            coord(ys, ctx.origin.second, notes),
                                            coord(zs, ctx.origin.third, notes)
                                        ),
                                        anchorEyes = false
                                    )
                                }
                            }
                        }
                    }
                }
                "rotated" -> {
                    val first = tokens.getOrNull(1)
                    if (first == "as") {
                        val selector = tokens.getOrNull(2)
                        if (selector == null) {
                            notes.add("rotated as 缺少选择器，已忽略")
                        } else {
                            contexts = contexts.flatMap { ctx ->
                                val targets = selectEntities(selector, ctx)
                                if (targets.isEmpty()) {
                                    notes.add("rotated as $selector 没有选中实体，分支终止")
                                    emptyList()
                                } else {
                                    targets.map { targetEntity ->
                                        if (targetEntity.rotationY == null && targetEntity.rotationX == null) {
                                            notes.add("rotated as 的目标没有设置视角，旋转保持不变")
                                            ctx
                                        } else {
                                            ctx.copy(
                                                yaw = targetEntity.rotationY ?: ctx.yaw,
                                                pitch = targetEntity.rotationX ?: ctx.pitch
                                            )
                                        }
                                    }
                                }
                            }.distinctBy { it.contextKey() }
                        }
                    } else {
                        val yawText = tokens.getOrNull(1)
                        val pitchText = tokens.getOrNull(2)
                        if (yawText == null || pitchText == null) {
                            notes.add("rotated 参数不完整，已忽略")
                        } else {
                            contexts = contexts.map { ctx ->
                                ctx.copy(
                                    yaw = angleValue(yawText, ctx.yaw),
                                    pitch = angleValue(pitchText, ctx.pitch)
                                )
                            }
                        }
                    }
                }
                "facing" -> {
                    if (tokens.getOrNull(1) == "entity") {
                        val selector = tokens.getOrNull(2)
                        val anchor = tokens.getOrNull(3)
                        if (selector == null || anchor == null) {
                            notes.add("facing entity 参数不完整，已忽略")
                        } else {
                            contexts = contexts.flatMap { ctx ->
                                val targets = selectEntities(selector, ctx)
                                if (targets.isEmpty()) {
                                    notes.add("facing entity $selector 没有选中实体，分支终止")
                                    emptyList()
                                } else {
                                    targets.map { targetEntity ->
                                        val targetY = targetEntity.y +
                                            if (anchor == "eyes") eyeHeight(targetEntity) else 0.0
                                        ctx.copyFromFacing(targetEntity.x, targetY, targetEntity.z)
                                    }
                                }
                            }.distinctBy { it.contextKey() }
                        }
                    } else {
                        val xs = tokens.getOrNull(1)
                        val ys = tokens.getOrNull(2)
                        val zs = tokens.getOrNull(3)
                        if (xs == null || ys == null || zs == null) {
                            notes.add("facing 参数不完整，已忽略")
                        } else {
                            contexts = contexts.map { ctx ->
                                val tx = coord(xs, ctx.origin.first, notes)
                                val ty = coord(ys, ctx.origin.second, notes)
                                val tz = coord(zs, ctx.origin.third, notes)
                                ctx.copyFromFacing(tx, ty, tz)
                            }
                        }
                    }
                }
                "align" -> {
                    val axes = tokens.getOrNull(1).orEmpty()
                    if (axes.isEmpty()) {
                        notes.add("align 缺少轴，已忽略")
                    } else {
                        contexts = contexts.map { ctx ->
                            ctx.copy(
                                origin = Triple(
                                    if ('x' in axes) floor(ctx.origin.first) else ctx.origin.first,
                                    if ('y' in axes) floor(ctx.origin.second) else ctx.origin.second,
                                    if ('z' in axes) floor(ctx.origin.third) else ctx.origin.third
                                )
                            )
                        }
                    }
                }
                "anchored" -> {
                    when (tokens.getOrNull(1)) {
                        "eyes" -> contexts = contexts.map { it.copy(anchorEyes = true) }
                        "feet" -> contexts = contexts.map { it.copy(anchorEyes = false) }
                        else -> notes.add("anchored 参数不是 eyes/feet，已忽略")
                    }
                }
                "in" -> {
                    val dimension = tokens.getOrNull(1)
                    if (dimension == null) {
                        notes.add("in 缺少维度，已忽略")
                    } else {
                        contexts = contexts.map { it.copy(dimension = dimension) }
                        notes.add(
                            "in $dimension 已切换执行维度；方块/群系等世界条件按该维度的数据求值"
                        )
                    }
                }
                "summon" -> {
                    val rawId = tokens.getOrNull(1)
                    if (rawId == null) {
                        notes.add("summon 缺少实体 ID，执行者解析停止")
                        contexts = emptyList()
                    } else {
                        val normalizedId = if (rawId.contains(':')) rawId else "minecraft:$rawId"
                        val id = EntityIdAliases.toJava(normalizedId) ?: normalizedId
                        val category = EntityRegistry.categoryOf(id)
                        val width = when (category) {
                            EntityRegistry.Category.PROJECTILE -> 0.25
                            EntityRegistry.Category.VEHICLE -> 1.375
                            else -> 0.6
                        }
                        val height = when (category) {
                            EntityRegistry.Category.PROJECTILE -> 0.25
                            EntityRegistry.Category.VEHICLE -> 0.5625
                            else -> 1.8
                        }
                        val nbtToken = tokens.getOrNull(2)?.takeIf { it.trim().startsWith("{") }
                        val modernEquipment = target == null ||
                            (target.edition == VersionSpec.Edition.JAVA && target.atLeast(1, 21, 5))
                        val parsed = parseSummonNbt(nbtToken, notes, modernEquipment)
                        notes.add(
                            "summon $id 已按临时实体模拟：使用当前坐标/维度、0 视角；" +
                                (if (nbtToken != null) "已解析 Tags/CustomName/装备等常用 NBT，其余 NBT 仅保留供 nbt= 查询" else "空 tags/scores、无装备")
                        )
                        contexts = contexts.map { ctx ->
                            val ghost = GridEntity(
                                uid = "__summon_${ctx.entity.uid}_${summonCounter++}",
                                id = id,
                                name = parsed?.name,
                                tags = parsed?.tags ?: emptySet(),
                                items = parsed?.items ?: emptyMap(),
                                x = ctx.origin.first,
                                y = ctx.origin.second,
                                z = ctx.origin.third,
                                families = EntityFamilies.familiesOf(id),
                                rotationX = 0.0,
                                rotationY = 0.0,
                                hitboxWidth = width,
                                hitboxHeight = height,
                                extraNbt = parsed?.extraNbt ?: (nbtToken ?: "")
                            )
                            transients?.add(ghost)
                            ctx.copy(entity = ghost, yaw = 0.0, pitch = 0.0)
                        }
                    }
                }
                else -> Unit
            }
        }
        return contexts
    }

    private data class SummonNbtParts(
        val name: String? = null,
        val tags: Set<String> = emptySet(),
        val items: Map<String, GridItem> = emptyMap(),
        val extraNbt: String = ""
    )

    private fun parseSummonNbt(
        token: String?,
        notes: MutableList<String>,
        modernEquipment: Boolean
    ): SummonNbtParts? {
        if (token == null) return null
        val map = SnbtLite.parseCompoundLenient(token) ?: run {
            notes.add("summon 的 NBT 解析失败，仅保留原文供 nbt= 查询")
            return null
        }
        fun parseTagList(v: SnbtLite.Value?): Set<String> =
            (v as? SnbtLite.Value.ListV)?.items?.mapNotNull { (it as? SnbtLite.Value.Str)?.v }?.toSet()
                ?: emptySet()
        fun parseItemStack(v: SnbtLite.Value?): GridItem? {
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
        val items = linkedMapOf<String, GridItem>()
        fun putItem(key: String, v: SnbtLite.Value?) {
            parseItemStack(v)?.let { items[key] = it } ?: return
        }
        if (modernEquipment) {
            if (map.containsKey("HandItems") || map.containsKey("ArmorItems")) {
                notes.add("Java 1.21.5+ 实体装备字段是 equipment；HandItems/ArmorItems 已被原版忽略，未写入模拟实体")
            }
            (map["equipment"] as? SnbtLite.Value.Compound)?.map?.let { eq ->
                val keyMap = mapOf(
                    "mainhand" to "weapon.mainhand", "offhand" to "weapon.offhand",
                    "head" to "armor.head", "chest" to "armor.chest",
                    "legs" to "armor.legs", "feet" to "armor.feet", "body" to "armor.body"
                )
                eq.forEach { (k, v) -> keyMap[k]?.let { putItem(it, v) } }
            }
        } else {
            if (map.containsKey("equipment")) {
                notes.add("Java 1.21.5 之前实体装备字段是 HandItems/ArmorItems；equipment 已被原版忽略，未写入模拟实体")
            }
            (map["HandItems"] as? SnbtLite.Value.ListV)?.items?.let { list ->
                if (list.isNotEmpty()) putItem("weapon.mainhand", list.getOrNull(0))
                if (list.size > 1) putItem("weapon.offhand", list.getOrNull(1))
            }
            (map["ArmorItems"] as? SnbtLite.Value.ListV)?.items?.let { list ->
                // Java ArmorItems 顺序：feet, legs, chest, head
                if (list.isNotEmpty()) putItem("armor.feet", list.getOrNull(0))
                if (list.size > 1) putItem("armor.legs", list.getOrNull(1))
                if (list.size > 2) putItem("armor.chest", list.getOrNull(2))
                if (list.size > 3) putItem("armor.head", list.getOrNull(3))
            }
        }
        val name = (map["CustomName"] as? SnbtLite.Value.Str)?.v?.let { SnbtLite.plainText(it) }
        val retained = map.toMutableMap()
        if (modernEquipment) {
            retained.remove("HandItems")
            retained.remove("ArmorItems")
        } else {
            retained.remove("equipment")
        }
        return SummonNbtParts(
            name = name,
            tags = parseTagList(map["Tags"]),
            items = items,
            extraNbt = if (retained.isEmpty()) "" else SnbtLite.serializeCompound(retained)
        )
    }

    private fun eyeHeight(e: GridEntity): Double =
        if (e.isPlayer) 1.62 else e.hitboxHeight * 0.85

    private fun ExecContext.copyFromFacing(tx: Double, ty: Double, tz: Double): ExecContext {
        val fromY = origin.second + if (anchorEyes) eyeHeight(entity) else 0.0
        val dx = tx - origin.first
        val dy = ty - fromY
        val dz = tz - origin.third
        val horizontal = sqrt(dx * dx + dz * dz)
        if (horizontal < 1e-9 && kotlin.math.abs(dy) < 1e-9) return this
        val yaw = Math.toDegrees(atan2(-dx, dz))
        val pitch = Math.toDegrees(atan2(-dy, horizontal))
        return copy(yaw = yaw, pitch = pitch)
    }

    private fun localToWorld(
        xText: String,
        yText: String,
        zText: String,
        ctx: ExecContext,
        notes: MutableList<String>
    ): Triple<Double, Double, Double> {
        val left = xText.trim().removePrefix("^").toDoubleOrNull()
            ?: return Triple(
                coord(xText, ctx.origin.first, notes),
                coord(yText, ctx.origin.second, notes),
                coord(zText, ctx.origin.third, notes)
            )
        val up = yText.trim().removePrefix("^").toDoubleOrNull()
            ?: return ctx.origin
        val forward = zText.trim().removePrefix("^").toDoubleOrNull()
            ?: return ctx.origin
        val yaw = Math.toRadians(ctx.yaw)
        val pitch = Math.toRadians(ctx.pitch)
        val baseY = ctx.origin.second + if (ctx.anchorEyes) eyeHeight(ctx.entity) else 0.0
        val fx = -sin(yaw) * cos(pitch)
        val fy = -sin(pitch)
        val fz = cos(yaw) * cos(pitch)
        val lx = cos(yaw)
        val lz = sin(yaw)
        val ux = sin(yaw) * sin(pitch)
        val uy = cos(pitch)
        val uz = -cos(yaw) * sin(pitch)
        return Triple(
            ctx.origin.first + left * lx + up * ux + forward * fx,
            baseY + up * uy + forward * fy,
            ctx.origin.third + left * lz + up * uz + forward * fz
        )
    }

    private fun coord(text: String, base: Double, notes: MutableList<String>): Double {
        val t = text.trim()
        return when {
            t == "~" -> base
            t.startsWith("~") -> base + (t.substring(1).toDoubleOrNull() ?: 0.0)
            t.startsWith("^") -> {
                notes.add("局部坐标 ^ 只应成组出现，已按相对坐标 ~ 处理")
                base
            }
            else -> t.toDoubleOrNull() ?: base
        }
    }

    /** 按空格切分，但保留 {} / [] / "" / '' 内部的空格。 */
    private fun splitTopLevelTokens(input: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var depth = 0
        var quote: Char? = null
        var i = 0
        while (i < input.length) {
            val c = input[i]
            if (quote != null) {
                cur.append(c)
                if (c == '\\' && i + 1 < input.length) {
                    cur.append(input[i + 1])
                    i += 2
                    continue
                }
                if (c == quote) quote = null
                i++
                continue
            }
            when (c) {
                '"', '\'' -> {
                    quote = c
                    cur.append(c)
                }
                '{', '[' -> {
                    depth++
                    cur.append(c)
                }
                '}', ']' -> {
                    if (depth > 0) depth--
                    cur.append(c)
                }
                ' ', '\t' -> {
                    if (depth == 0) {
                        if (cur.isNotEmpty()) {
                            out.add(cur.toString())
                            cur.clear()
                        }
                    } else {
                        cur.append(c)
                    }
                }
                else -> cur.append(c)
            }
            i++
        }
        if (cur.isNotEmpty()) out.add(cur.toString())
        return out
    }

    // ---------- 顶层空格 / run 查找 ----------

    /** 第一个括号/引号外、深度为 0 的空格下标；找不到返回 -1。 */
    /** 生成器为命令方块链注入的定位锚点；网格只有同一个 baseOrigin，模拟时应忽略它。 */
    private fun stripInjectedAnchor(prefix: String): String {
        val re = Regex("^execute\\s+positioned\\s+~\\s+~-?\\d*\\s+~\\s+")
        val m = re.find(prefix.trim()) ?: return prefix.trim()
        val rest = prefix.trim().substring(m.range.last + 1).trimStart()
        return if (rest.isEmpty()) "execute" else "execute $rest"
    }

    private fun firstTopLevelSpace(s: String): Int {
        var depth = 0
        var quote: Char? = null
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (quote != null) {
                if (c == '\\') {
                    i += 2
                    continue
                }
                if (c == quote) quote = null
                i++
                continue
            }
            when (c) {
                '"', '\'' -> quote = c
                '{', '[' -> depth++
                '}', ']' -> if (depth > 0) depth--
                ' ', '\t' -> if (depth == 0) return i
            }
            i++
        }
        return -1
    }

    /** 顶层 `run` 的起始下标；找不到返回 null。 */
    private fun findTopLevelRun(s: String): Int? {
        var depth = 0
        var quote: Char? = null
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (quote != null) {
                if (c == '\\') {
                    i += 2
                    continue
                }
                if (c == quote) quote = null
                i++
                continue
            }
            when (c) {
                '"', '\'' -> quote = c
                '{', '[' -> depth++
                '}', ']' -> if (depth > 0) depth--
                ' ', '\t' -> {
                    if (depth == 0 && s.startsWith("run", i + 1)) {
                        val end = i + 4
                        if (end >= s.length || s[end].isWhitespace()) return i + 1
                    }
                }
            }
            i++
        }
        return null
    }
}
