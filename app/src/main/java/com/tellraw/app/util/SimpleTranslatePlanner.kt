package com.tellraw.app.util

import android.content.Context
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.tellraw.app.model.FeatureGate
import com.tellraw.app.model.SelectorType
import com.tellraw.app.model.VersionSpec
import com.tellraw.app.util.TextComponentHelper.ComponentType
import com.tellraw.app.util.TextComponentHelper.SubComponent
import com.tellraw.app.util.TextComponentHelper.SubComponentType
import com.tellraw.app.util.TextComponentHelper.TextComponent

/**
 * Simpler translate 的数据模型与生成器。
 *
 * 语义：消息里的 Simpler token 是一个"按收件人替换"的位置。
 *  - 每个收信人行 = 选择器参数 + 替换内容；
 *  - 生成时把 token 原位替换成该行内容，保留 token 前后的文本/组件；
 *  - Java 多条 tellraw 做第一匹配；基岩默认一条 conditional rawtext，
 *    能在选择器里表达排除时也做第一匹配，否则明确提醒重叠。
 */
object SimpleTranslatePlanner {

    const val KEY = TextComponentHelper.SIMPLE_TRANSLATE_KEY

    data class Row(
        val id: String = "",
        val params: String = "",
        val content: List<WithArgDraft> = listOf(WithArgDraft.Text(""))
    )

    data class Alias(
        val from: String = "",
        val to: List<WithArgDraft> = listOf(WithArgDraft.Text(""))
    )

    data class Table(
        val rows: List<Row> = emptyList(),
        val aliases: List<Alias> = emptyList(),
        val bedrockFirstMatch: Boolean = false,
        val scoreMode: Boolean = false,
        val scoreObjective: String = ""
    )

    data class Result(
        val java: List<String>,
        val bedrock: List<String>,
        val warnings: List<String>
    )

    // ---------------------------------------------------------------- 编解码

    fun decode(json: String?): Table? {
        if (json.isNullOrBlank()) return null
        return runCatching {
            val root = JsonParser.parseString(json).asJsonObject
            val rows = root.getAsJsonArray("rows")?.mapIndexed { i, el ->
                val o = el.asJsonObject
                Row(
                    id = "r$i",
                    params = o.get("params")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
                    content = WithArgCodec.parseArgs(
                        o.getAsJsonArray("content")?.toString() ?: "[]"
                    )
                )
            }.orEmpty()
            val aliases = root.getAsJsonArray("aliases")?.map { el ->
                val o = el.asJsonObject
                Alias(
                    from = o.get("from")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
                    to = WithArgCodec.parseArgs(
                        o.getAsJsonArray("to")?.toString() ?: "[]"
                    )
                )
            }.orEmpty()
            Table(
                rows = rows,
                aliases = aliases,
                bedrockFirstMatch = root.get("bedrockFirstMatch")?.takeIf { it.isJsonPrimitive }?.asBoolean == true,
                scoreMode = root.get("scoreMode")?.takeIf { it.isJsonPrimitive }?.asBoolean == true,
                scoreObjective = root.get("scoreObjective")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
            )
        }.getOrNull()
    }

    fun encode(table: Table): String {
        val root = JsonObject()
        root.addProperty("bedrockFirstMatch", table.bedrockFirstMatch)
        if (table.scoreMode) {
            root.addProperty("scoreMode", true)
            root.addProperty("scoreObjective", table.scoreObjective)
        }
        root.add("rows", JsonArray().apply {
            table.rows.forEach { row ->
                add(JsonObject().apply {
                    addProperty("params", row.params)
                    add("content", JsonParser.parseString(WithArgCodec.serialize(row.content)))
                })
            }
        })
        root.add("aliases", JsonArray().apply {
            table.aliases.forEach { alias ->
                add(JsonObject().apply {
                    addProperty("from", alias.from)
                    add("to", JsonParser.parseString(WithArgCodec.serialize(alias.to)))
                })
            }
        })
        return root.toString()
    }

    fun hasMarker(json: String): Boolean =
        runCatching { containsMarker(JsonParser.parseString(json)) }.getOrDefault(false)

    fun stripJavaMarker(json: String): String =
        replaceJavaMarker(json, null) ?: json

    fun stripBedrockMarker(json: String): String =
        replaceBedrockMarker(json, emptyList()) ?: json

    private fun containsMarker(el: JsonElement): Boolean = when {
        el.isJsonObject -> {
            val o = el.asJsonObject
            if (o.get("translate")?.takeIf { it.isJsonPrimitive }?.asString == KEY) {
                true
            } else {
                o.entrySet().any { containsMarker(it.value) }
            }
        }
        el.isJsonArray -> el.asJsonArray.any { containsMarker(it) }
        else -> false
    }

    // ---------------------------------------------------------------- 生成

    /**
     * @param javaMessageJson 已经转换好的完整 Java 消息 JSON（其中含 Simpler marker）
     * @param bedrockMessageJson 已经转换好的完整基岩 rawtext JSON（其中含 Simpler marker）
     * @param includeDefaultFallback token 前后是否有真实内容；有则未命中任何行的收件人收到去掉 token 的消息
     */
    fun plan(
        table: Table,
        javaMessageJson: String,
        bedrockMessageJson: String,
        javaSelector: String,
        bedrockSelector: String,
        javaPrefix: String?,
        bedrockPrefix: String?,
        includeDefaultFallback: Boolean,
        context: Context?,
        nbtSyntax: VersionDiff.NbtSyntax,
        target: VersionSpec?,
        mNHandling: String,
        mnCFEnabled: Boolean,
        separatorAsTextComponent: Boolean,
        bedrockColorToRgb: Boolean,
        warnings: MutableList<String>,
        allowMultiCmdTag: Boolean = false,
        chainAnchor: Boolean = false,
        javaRawPrefix: String? = null
    ): Result {
        if (table.rows.isEmpty()) {
            warnings.add(
                if (table.scoreMode) "分数索引模式没有任何内容行；token 已忽略"
                else "Simpler translate 没有任何收信人行；token 已忽略"
            )
            return Result(emptyList(), emptyList(), warnings.distinct())
        }
        val javaHasMarker = hasMarker(javaMessageJson)
        val bedrockHasMarker = hasMarker(bedrockMessageJson)
        if (!javaHasMarker) warnings.add("Simpler token 没有进入 Java 消息 JSON；请重新插入 token")
        if (!bedrockHasMarker) warnings.add("Simpler token 没有进入基岩消息 JSON；请重新插入 token")
        if (!javaHasMarker && !bedrockHasMarker) {
            return Result(emptyList(), emptyList(), warnings.distinct())
        }

        val aliasMap = linkedMapOf<String, List<WithArgDraft>>()
        table.aliases.forEachIndexed { index, alias ->
            val from = alias.from
            if (from.isBlank()) return@forEachIndexed
            if (aliasMap.containsKey(from)) {
                warnings.add("别名「$from」重复，第 ${index + 1} 条会覆盖前面的")
            }
            aliasMap[from] = alias.to
        }

        fun applyAliases(args: List<WithArgDraft>): List<WithArgDraft> = args.flatMap { draft ->
            when (draft) {
                is WithArgDraft.Text -> aliasMap[draft.text] ?: listOf(draft)
                is WithArgDraft.Translate -> listOf(draft.copy(args = applyAliases(draft.args)))
                else -> listOf(draft)
            }
        }

        val prepared = mutableListOf<PreparedRow>()
        var fallbackSeen = false
        table.rows.forEachIndexed { index, row ->
            val label = if (table.scoreMode) "分数值 ${index + 1}" else "第 ${index + 1} 行"
            val params = if (table.scoreMode) "" else normalizeParams(row.params, label, warnings)
            if (!table.scoreMode) {
                if (fallbackSeen) {
                    warnings.add("$label 在无参数回退行之后，永远不会命中，已跳过")
                    return@forEachIndexed
                }
                if (params.isBlank()) fallbackSeen = true
            }

            val contents = applyAliases(row.content)
            val components = draftsToComponents(contents, label, warnings)
            val javaContent = TextComponentHelper.convertToJavaJson(
                components, mNHandling, mnCFEnabled, context, warnings,
                separatorAsTextComponent, nbtSyntax, bedrockColorToRgb, target
            )
            val bedrockContent = TextComponentHelper.convertToBedrockJson(
                components, mNHandling, mnCFEnabled, context, warnings, nbtSyntax, target
            )
            val rowJava = replaceJavaMarker(
                javaMessageJson,
                if (components.isEmpty()) {
                    JsonObject().apply { addProperty("text", "") }
                } else {
                    runCatching { JsonParser.parseString(javaContent) }.getOrNull()
                }
            )
            val bedrockItems = rawtextItems(bedrockContent)
            val rowBedrock = replaceBedrockMarker(bedrockMessageJson, bedrockItems)
            if (rowJava == null || rowBedrock == null) {
                warnings.add("$label 无法把内容替换进消息 JSON，已跳过")
                return@forEachIndexed
            }
            prepared.add(
                PreparedRow(
                    index, params, rowJava, rawtextItems(rowBedrock), params.isBlank(),
                    bedrockContentItems = rawtextItems(bedrockContent)
                )
            )
        }
        if (prepared.isEmpty()) {
            return Result(emptyList(), emptyList(), warnings.distinct())
        }
        if (table.scoreMode) {
            return planScoreMode(
                table, prepared, javaMessageJson, bedrockMessageJson,
                javaSelector, bedrockSelector, javaPrefix, bedrockPrefix,
                includeDefaultFallback, context, nbtSyntax, target, warnings
            )
        }

        val baseJavaSelector = javaSelector.ifBlank { "@a" }
        val baseBedrockSelector = bedrockSelector.ifBlank { "@a" }
        val defaultJava = replaceJavaMarker(javaMessageJson, null) ?: javaMessageJson
        val defaultBedrockItems = rawtextItems(
            replaceBedrockMarker(bedrockMessageJson, emptyList()) ?: bedrockMessageJson
        )

        val java = mutableListOf<String>()
        val earlierJava = mutableListOf<String>()
        var javaFallback: PreparedRow? = null
        prepared.forEach { row ->
            if (row.params.isBlank()) {
                javaFallback = row
                java.add(
                    javaAsCommand(
                        baseJavaSelector, "", earlierJava, row.javaJson, javaPrefix,
                        context, nbtSyntax, target, warnings,
                        allowMultiCmdTag, chainAnchor, javaRawPrefix, row.index
                    )
                )
            } else {
                // 与当前行互斥的较早行不需要排除，也不应因此触发“无法精确排除”提醒
                val relevantEarlier = earlierJava.filter { !provablyDisjoint(it, row.params, forBedrock = false) }
                java.add(
                    javaAsCommand(
                        baseJavaSelector, row.params, relevantEarlier, row.javaJson, javaPrefix,
                        context, nbtSyntax, target, warnings,
                        allowMultiCmdTag, chainAnchor, javaRawPrefix, row.index
                    )
                )
                earlierJava.add(row.params)
            }
        }
        if (javaFallback == null && includeDefaultFallback) {
            java.add(
                javaAsCommand(
                    baseJavaSelector, "", earlierJava, defaultJava, javaPrefix,
                    context, nbtSyntax, target, warnings,
                    allowMultiCmdTag, chainAnchor, javaRawPrefix, -1
                )
            )
        }

        val bedrock = if (table.bedrockFirstMatch) {
            buildBedrockFirstMatch(
                prepared, baseBedrockSelector, bedrockPrefix, includeDefaultFallback,
                defaultBedrockItems, context, nbtSyntax, target, warnings
            )
        } else {
            buildBedrockConditional(
                prepared, defaultBedrockItems, includeDefaultFallback,
                baseBedrockSelector, bedrockPrefix, context, nbtSyntax, target, warnings
            )
        }

        return Result(java, bedrock, warnings.distinct())
    }

    private fun planScoreMode(
        table: Table,
        prepared: List<PreparedRow>,
        javaMessageJson: String,
        bedrockMessageJson: String,
        javaSelector: String,
        bedrockSelector: String,
        javaPrefix: String?,
        bedrockPrefix: String?,
        includeDefaultFallback: Boolean,
        context: Context?,
        nbtSyntax: VersionDiff.NbtSyntax,
        target: VersionSpec?,
        warnings: MutableList<String>
    ): Result {
        val objective = table.scoreObjective.trim()
        if (objective.isEmpty()) {
            warnings.add("分数索引模式需要填写记分项 objective")
            return Result(emptyList(), emptyList(), warnings.distinct())
        }
        if (objective.any { it.isWhitespace() || it in ",{}[]=" }) {
            warnings.add("记分项名称「$objective」包含空格、逗号、括号或等号，无法生成")
            return Result(emptyList(), emptyList(), warnings.distinct())
        }
        val count = prepared.size
        val baseJavaSelector = javaSelector.ifBlank { "@a" }
        val baseBedrockSelector = bedrockSelector.ifBlank { "@a" }
        val java = mutableListOf<String>()
        val legacyJavaNoScores = target != null && target != VersionSpec.LATEST &&
            target.edition == VersionSpec.Edition.JAVA && !target.atLeast(1, 13)
        if (legacyJavaNoScores) {
            warnings.add(
                "目标 Java 版本 <1.13 的选择器不支持 scores=，无法按分数值筛选收信人；已跳过 Java 分数索引命令（基岩输出不受影响）"
            )
        } else {
            prepared.forEachIndexed { i, row ->
                val value = i + 1
                val rowSelector = appendScoresCondition(baseJavaSelector, "$objective=$value", warnings)
                if (rowSelector == null) {
                    return@forEachIndexed
                }
                java.add(
                    javaAsCommand(
                        rowSelector, "", emptyList(), row.javaJson, javaPrefix,
                        context, nbtSyntax, target, warnings
                    )
                )
            }
            if (includeDefaultFallback) {
                val defaultJava = replaceJavaMarker(javaMessageJson, null) ?: javaMessageJson
                val filteredBase = filterJava(baseJavaSelector, context, nbtSyntax, target, warnings)
                if (!FeatureGate.isAvailable(FeatureGate.Feature.EXECUTE_MODERN, target)) {
                    warnings.add("目标版本不支持 execute；分数索引的越界/无分数回退无法排除已命中的玩家")
                } else {
                    val base = javaPrefix?.trim()?.takeIf { it.isNotEmpty() } ?: "execute"
                    java.add(
                        "$base as $filteredBase unless entity @s[scores={$objective=1..$count}] run tellraw @s $defaultJava"
                    )
                }
            }
        }

        val defaultBedrockItems = rawtextItems(
            replaceBedrockMarker(bedrockMessageJson, emptyList()) ?: bedrockMessageJson
        )
        val scoreArgs = JsonArray()
        scoreArgs.add(JsonObject().apply {
            add("score", JsonObject().apply {
                addProperty("name", "*")
                addProperty("objective", objective)
            })
        })
        prepared.forEach { row -> scoreArgs.add(bundleBedrockContentArg(row.bedrockContentItems)) }
        val scoreComponent = JsonObject().apply {
            addProperty("translate", "%%%%s")
            add("with", JsonObject().apply { add("rawtext", scoreArgs) })
        }
        val rowBedrockItems = rawtextItems(
            replaceBedrockMarker(bedrockMessageJson, listOf(scoreComponent)) ?: bedrockMessageJson
        )
        val raw = rawtextJson(rowBedrockItems)
        val bedrock = mutableListOf<String>()
        val gatedRaw = appendScoresCondition(baseBedrockSelector, "$objective=1..$count", warnings)
            ?: return Result(java, emptyList(), warnings.distinct())
        val gatedSelector = filterBedrock(
            gatedRaw,
            context, nbtSyntax, target, warnings
        )
        val base = bedrockPrefix?.trim()?.takeIf { it.isNotEmpty() } ?: "execute"
        if (!FeatureGate.isAvailable(FeatureGate.Feature.EXECUTE_MODERN, target)) {
            bedrock.add("tellraw $gatedSelector $raw")
        } else {
            bedrock.add("$base as $gatedSelector run tellraw @s $raw")
        }
        if (includeDefaultFallback) {
            val defRaw = rawtextJson(defaultBedrockItems)
            if (!FeatureGate.isAvailable(FeatureGate.Feature.EXECUTE_MODERN, target)) {
                warnings.add("目标版本不支持 execute；分数索引的越界/无分数回退无法排除已命中的玩家")
            } else {
                val filteredBase = filterBedrock(baseBedrockSelector, context, nbtSyntax, target, warnings)
                bedrock.add(
                    "$base as $filteredBase unless entity @s[scores={$objective=1..$count}] run tellraw @s $defRaw"
                )
            }
        }
        return Result(java, bedrock, warnings.distinct())
    }

    private fun appendScoresCondition(
        baseSelector: String,
        condition: String,
        warnings: MutableList<String>
    ): String? {
        val trimmed = baseSelector.trim().ifBlank { "@a" }
        val open = trimmed.indexOf('[')
        if (open < 0 || !trimmed.endsWith("]")) return "$trimmed[scores={$condition}]"
        val inner = trimmed.substring(open + 1, trimmed.lastIndexOf(']'))
        val parts = splitTopLevel(inner, ',').toMutableList()
        val scoreIndex = parts.indexOfFirst { it.trim().startsWith("scores=") }
        if (scoreIndex < 0) {
            parts.add("scores={$condition}")
            return trimmed.substring(0, open + 1) + parts.joinToString(",") + "]"
        }
        val existing = parts[scoreIndex].trim().removePrefix("scores=").trim()
        if (existing.startsWith("{") && existing.endsWith("}")) {
            val key = condition.substringBefore('=')
            val keyPattern = Regex("(?:^|,)\\s*" + Regex.escape(key) + "\\s*=")
            val mergedInner = existing.substring(1, existing.length - 1).trim()
            if (keyPattern.containsMatchIn(mergedInner)) {
                warnings.add("基础选择器已包含同一记分项 $key 的 scores 条件，无法安全叠加分数索引门控；已跳过该部分命令")
                return null
            }
            val newScores = if (mergedInner.isEmpty()) "{$condition}" else "{${mergedInner},$condition}"
            parts[scoreIndex] = "scores=$newScores"
            return trimmed.substring(0, open + 1) + parts.joinToString(",") + "]"
        }
        warnings.add("基础选择器的 scores 条件无法合并，无法安全叠加分数索引门控；已跳过该部分命令")
        return null
    }

    private fun bundleBedrockContentArg(items: List<JsonElement>): JsonElement {
        if (items.isEmpty()) return JsonObject().apply { addProperty("text", "") }
        val single = items.singleOrNull()
        val singleObj = single?.takeIf { it.isJsonObject }?.asJsonObject
        val mayVanish = singleObj?.let { it.has("selector") || it.has("score") } == true
        val hasStyle = items.any { '§' in it.toString() }
        if (items.size == 1 && !mayVanish && !hasStyle) return single!!.deepCopy()
        val list = items.map { it.deepCopy() }.toMutableList()
        if (hasStyle) list.add(JsonObject().apply { addProperty("text", "§r") })
        return JsonObject().apply {
            addProperty("translate", "%%s".repeat(list.size))
            add("with", JsonObject().apply {
                add("rawtext", JsonArray().apply { list.forEach { add(it) } })
            })
        }
    }

    // ---------------------------------------------------------------- 命令拼装

    private fun javaAsCommand(
        baseSelector: String,
        params: String,
        earlier: List<String>,
        json: String,
        prefix: String?,
        context: Context?,
        nbtSyntax: VersionDiff.NbtSyntax,
        target: VersionSpec?,
        warnings: MutableList<String>,
        allowMultiCmdTag: Boolean = false,
        chainAnchor: Boolean = false,
        rawPrefix: String? = null,
        rowIndex: Int = -1
    ): String {
        val merged = appendSelectorParams(baseSelector, params)
        val negation = ExecuteConverter.bedrockSelectorNegation(
            merged, warnings, preferExecute = true, nbtSyntax = nbtSyntax
        )
        val asSelector: String
        val inner: List<String>
        if (negation != null) {
            val (rawAs, conditions) = negation
            asSelector = filterJava(rawAs, context, nbtSyntax, target, warnings)
            inner = if (conditions.isEmpty()) listOf("as", asSelector)
            else listOf("as", asSelector) + conditions
        } else {
            asSelector = filterJava(merged, context, nbtSyntax, target, warnings)
            inner = listOf("as", asSelector)
        }
        val exclusions = exclusionsForJava(earlier, context, nbtSyntax, target, warnings)
        val base = prefix?.trim()?.takeIf { it.isNotEmpty() } ?: "execute"
        if (!FeatureGate.isAvailable(FeatureGate.Feature.EXECUTE_MODERN, target)) {
            if (exclusions.isNotBlank()) {
                warnings.add("目标版本不支持 execute，第一匹配排除无法表达；后面的行可能与前面重复显示")
            }
            val direct = filterJava(merged, context, nbtSyntax, target, warnings)
            return "tellraw $direct $json"
        }
        val combined = "$base ${inner.joinToString(" ")}$exclusions"

        // 原始 Bedrock 条件前缀（items/hasitem/...）无法直接写进 Java execute 时，
        // 复用主生成的多命令 tag 规划；目标选择器/排除已经在 combined 里。
        if (allowMultiCmdTag && negation == null && !rawPrefix.isNullOrBlank()) {
            val tagPrefix = "$rawPrefix as $asSelector$exclusions"
            val plan = ExecuteConverter.buildMultiCommandTagPlan(
                tagPrefix,
                ExecuteConverter.Direction.BEDROCK_TO_JAVA,
                "@s",
                json,
                nbtSyntax,
                tagSuffix = "simple${rowIndex}"
            )
            if (plan != null) {
                warnings.addAll(plan.warnings)
                val label = if (rowIndex >= 0) "Simpler 第 ${rowIndex + 1} 行" else "Simpler 回退行"
                warnings.add(
                    "$label 使用多命令 tag：临时标签 ${plan.tags.joinToString()}；请按顺序执行并保留清理命令"
                )
                val commands = if (chainAnchor) ExecuteConverter.anchorCommandChain(plan.commands)
                else plan.commands
                return commands.joinToString("\n")
            }
        }
        return "$combined run tellraw @s $json"
    }

    private fun javaExclusionUnsupported(params: String): Boolean {
        if (params.contains("quantity=0")) return true
        return splitTopLevel(params, ',').any { part ->
            val eq = indexOfTopLevel(part, '=')
            eq > 0 && part.substring(0, eq).trim() == "scores" &&
                part.substring(eq + 1).contains("=!")
        }
    }

    private fun exclusionsForJava(
        earlier: List<String>,
        context: Context?,
        nbtSyntax: VersionDiff.NbtSyntax,
        target: VersionSpec?,
        warnings: MutableList<String>
    ): String = earlier.mapNotNull { params ->
        if (javaExclusionUnsupported(params)) {
            warnings.add("Java 选择器无法精确表达反选参数「$params」，该排除条件已省略（后面行可能重复显示）")
            return@mapNotNull null
        }
        val filtered = filterJava("@s[$params]", context, nbtSyntax, target, warnings)
        val inner = when {
            filtered.startsWith("@s[") && filtered.endsWith("]") ->
                filtered.substring(3, filtered.length - 1)
            filtered == "@s" -> ""
            else -> filtered
        }
        if (inner.isBlank()) {
            warnings.add("Java 选择器无法表达收信人参数「$params」，该排除条件已省略（后面行可能重复显示）")
            null
        } else {
            " unless entity @s[$inner]"
        }
    }.joinToString("")

    private fun buildBedrockFirstMatch(
        prepared: List<PreparedRow>,
        baseSelector: String,
        prefix: String?,
        includeDefaultFallback: Boolean,
        defaultItems: List<JsonElement>,
        context: Context?,
        nbtSyntax: VersionDiff.NbtSyntax,
        target: VersionSpec?,
        warnings: MutableList<String>
    ): List<String> {
        val out = mutableListOf<String>()
        val earlier = mutableListOf<String>()
        var fallback: PreparedRow? = null
        prepared.forEach { row ->
            if (row.fallback) {
                fallback = row
                out.add(
                    bedrockAsCommand(
                        baseSelector, "", earlier, row.bedrockItems, prefix,
                        context, nbtSyntax, target, warnings
                    )
                )
            } else {
                val relevantEarlier = earlier.filter { !provablyDisjoint(it, row.params, forBedrock = true) }
                out.add(
                    bedrockAsCommand(
                        baseSelector, row.params, relevantEarlier, row.bedrockItems, prefix,
                        context, nbtSyntax, target, warnings
                    )
                )
                earlier.add(row.params)
            }
        }
        if (fallback == null && includeDefaultFallback) {
            out.add(
                bedrockAsCommand(
                    baseSelector, "", earlier, defaultItems, prefix,
                    context, nbtSyntax, target, warnings
                )
            )
        }
        return out
    }

    private fun bedrockAsCommand(
        baseSelector: String,
        params: String,
        earlier: List<String>,
        items: List<JsonElement>,
        prefix: String?,
        context: Context?,
        nbtSyntax: VersionDiff.NbtSyntax,
        target: VersionSpec?,
        warnings: MutableList<String>
    ): String {
        val merged = appendSelectorParams(baseSelector, params)
        val selector = filterBedrock(merged, context, nbtSyntax, target, warnings)
        val exclusions = exclusionsForBedrock(earlier, context, nbtSyntax, target, warnings)
        val base = prefix?.trim()?.takeIf { it.isNotEmpty() } ?: "execute"
        val raw = rawtextJson(items)
        if (!FeatureGate.isAvailable(FeatureGate.Feature.EXECUTE_MODERN, target)) {
            if (exclusions.isNotBlank()) {
                warnings.add("目标版本不支持 execute，第一匹配排除无法表达；后面的行可能与前面重复显示")
            }
            return "tellraw $selector $raw"
        }
        return "$base as $selector$exclusions run tellraw @s $raw"
    }

    private fun exclusionsForBedrock(
        earlier: List<String>,
        context: Context?,
        nbtSyntax: VersionDiff.NbtSyntax,
        target: VersionSpec?,
        warnings: MutableList<String>
    ): String = earlier.mapNotNull { params ->
        val filtered = filterBedrock("@s[$params]", context, nbtSyntax, target, warnings)
        val inner = when {
            filtered.startsWith("@s[") && filtered.endsWith("]") ->
                filtered.substring(3, filtered.length - 1)
            filtered == "@s" -> ""
            else -> filtered
        }
        if (inner.isBlank()) {
            warnings.add("基岩选择器无法表达收信人参数「$params」，该排除条件已省略（后面行可能重复显示）")
            null
        } else {
            " unless entity @s[$inner]"
        }
    }.joinToString("")

    private fun buildBedrockConditional(
        prepared: List<PreparedRow>,
        defaultItems: List<JsonElement>,
        includeDefaultFallback: Boolean,
        baseSelector: String,
        prefix: String?,
        context: Context?,
        nbtSyntax: VersionDiff.NbtSyntax,
        target: VersionSpec?,
        warnings: MutableList<String>
    ): List<String> {
        if (!FeatureGate.isAvailable(FeatureGate.Feature.EXECUTE_MODERN, target)) {
            // 旧基岩没有 execute as @a：conditional rawtext 里的 @s[...] 只会检查命令执行者，
            // 不会按每个收信人判断。改为逐行普通 tellraw，把行条件并回收信人选择器。
            val hasFallbackRow = prepared.any { it.fallback }
            val out = mutableListOf<String>()
            prepared.forEach { row ->
                val merged = if (row.fallback) baseSelector else appendSelectorParams(baseSelector, row.params)
                val selector = filterBedrock(merged, context, nbtSyntax, target, warnings)
                out.add("tellraw $selector ${rawtextJson(row.bedrockItems)}")
            }
            if (!hasFallbackRow && includeDefaultFallback) {
                val selector = filterBedrock(baseSelector, context, nbtSyntax, target, warnings)
                out.add("tellraw $selector ${rawtextJson(defaultItems)}")
            }
            if (out.size > 1) {
                warnings.add("目标版本不支持 execute：基岩 conditional rawtext 的 @s 条件无法按收信人判断，已改为逐行普通 tellraw（可能重复显示）")
            }
            return out
        }
        val rows = JsonArray()
        val earlierInverted = mutableListOf<Pair<String, String>>()
        val earlierRows = mutableListOf<Pair<String, List<Pair<String, String>>>>()
        var fallback: PreparedRow? = null
        var overlapWarned = false

        fun addConditional(params: String, items: List<JsonElement>) {
            val selectorText = if (params.isBlank()) "@s" else "@s[$params]"
            val selector = filterBedrock(selectorText, context, nbtSyntax, target, warnings)
            val contentArg = when {
                items.isEmpty() -> JsonObject().apply { addProperty("text", "") }
                items.size == 1 -> items[0].deepCopy()
                else -> JsonObject().apply {
                    // 多个内容项要合成一个参数：内层 translate 用 %%s 顺序拼接（缺参为空，不会回退成 %s）
                    addProperty("translate", "%%s".repeat(items.size))
                    add("with", JsonObject().apply {
                        add("rawtext", JsonArray().apply { items.forEach { add(it.deepCopy()) } })
                    })
                }
            }
            val args = JsonArray()
            args.add(JsonObject().apply { addProperty("selector", selector) })
            args.add(contentArg)
            // 未命中时服务端会删掉 selector，内容会前移到参数 1；显式空文本会被保留并占住参数 2，
            // 这样 %%2 得到空串，而不是缺参回退成字面 %2。
            val emptyArg = fun() = JsonObject().apply { addProperty("text", "") }
            args.add(emptyArg())
            // 内容本身若是可能被服务端删掉的 selector/score，再多补一个空参数兜底
            val contentMayVanish = contentArg.isJsonObject && contentArg.asJsonObject.let {
                it.has("selector") || it.has("score")
            }
            if (contentMayVanish) args.add(emptyArg())
            rows.add(JsonObject().apply {
                addProperty("translate", "%%2")
                add("with", JsonObject().apply { add("rawtext", args) })
            })
        }

        // 单条条件 rawtext 只有一个选择器；同一参数键（例如多个 tag=）无法可靠 AND 排除。
        fun usableEarlier(currentKeys: Set<String>): List<String> {
            val grouped = earlierInverted.groupBy { it.first }
            return grouped
                .filterKeys { key -> key !in currentKeys && grouped[key]?.size == 1 }
                .values
                .map { it[0].second }
        }

        fun warnOverlap() {
            if (overlapWarned) return
            warnings.add("基岩 conditional rawtext 无法排除部分更早的收信人；重叠的收件人会收到多条消息（需要严格第一匹配请勾选“基岩也用多条 tellraw”）")
            overlapWarned = true
        }

        prepared.forEach { row ->
            if (row.fallback) {
                fallback = row
                return@forEach
            }
            val exclusions = usableEarlier(paramKeys(row.params))
            val usedParts = exclusions.toSet()
            val uncovered = earlierRows.any { (earlierParams, parts) ->
                parts.none { it.second in usedParts } && !provablyDisjoint(earlierParams, row.params, forBedrock = true)
            }
            if (uncovered) warnOverlap()
            addConditional(
                (listOf(row.params) + exclusions).joinToString(","),
                row.bedrockItems
            )
            val parts = mutableListOf<Pair<String, String>>()
            val inverted = invertParams(row.params)
            if (inverted != null) {
                splitTopLevel(inverted, ',').forEach { part ->
                    val eq = indexOfTopLevel(part, '=')
                    if (eq > 0) {
                        val pair = part.substring(0, eq).trim() to part
                        parts.add(pair)
                        earlierInverted.add(pair)
                    }
                }
            }
            earlierRows.add(row.params to parts)
        }

        val wantsFallback = fallback != null || includeDefaultFallback
        if (wantsFallback) {
            val items = fallback?.bedrockItems ?: defaultItems
            val exclusions = usableEarlier(emptySet())
            val usedParts = exclusions.toSet()
            if (earlierRows.any { (_, parts) -> parts.none { it.second in usedParts } }) {
                warnOverlap()
            }
            addConditional(exclusions.joinToString(","), items)
        } else {
            // 未命中任何行的收件人本来就不该收到任何内容（token 是整条消息时）。
            // token 前后有文字时，includeDefaultFallback 会为其余人补一条回退消息。
        }
        if (rows.size() == 0) return emptyList()

        val selector = filterBedrock(baseSelector, context, nbtSyntax, target, warnings)
        val base = prefix?.trim()?.takeIf { it.isNotEmpty() } ?: "execute"
        val raw = JsonObject().apply { add("rawtext", rows) }
        if (!FeatureGate.isAvailable(FeatureGate.Feature.EXECUTE_MODERN, target)) {
            return listOf("tellraw $selector $raw")
        }
        return listOf("$base as $selector run tellraw @s $raw")
    }

    data class PreparedRow(
        val index: Int,
        val params: String,
        val javaJson: String,
        val bedrockItems: List<JsonElement>,
        val fallback: Boolean,
        val bedrockContentItems: List<JsonElement> = emptyList()
    )

    // ---------------------------------------------------------------- 内容模型

    private fun draftsToComponents(
        drafts: List<WithArgDraft>,
        label: String,
        warnings: MutableList<String>
    ): List<TextComponent> {
        val out = mutableListOf<TextComponent>()
        drafts.forEach { draft ->
            when (draft) {
                is WithArgDraft.Text -> {
                    out.add(
                        TextComponent(
                            ComponentType.TEXT,
                            draft.text,
                            style = componentStyle(draft.retained, draft)
                        )
                    )
                }
                is WithArgDraft.Translate -> {
                    if (draft.key.isBlank()) {
                        warnings.add("$label 的 translate key 为空，已跳过该组件")
                    } else {
                        val comp = TextComponent(
                            ComponentType.TRANSLATE,
                            draft.key,
                            style = componentStyle(draft.retained)
                        )
                        if (draft.args.isNotEmpty()) {
                            comp.subComponents.add(
                                SubComponent(
                                    SubComponentType.WITH_JSON,
                                    WithArgCodec.serialize(draft.args)
                                )
                            )
                        }
                        draft.fallback?.let {
                            comp.subComponents.add(SubComponent(SubComponentType.FALLBACK, it))
                        }
                        out.add(comp)
                    }
                }
                is WithArgDraft.Selector -> {
                    val comp = TextComponent(
                        ComponentType.SELECTOR,
                        draft.selector,
                        style = componentStyle(draft.retained)
                    )
                    draft.separator?.let {
                        comp.subComponents.add(SubComponent(SubComponentType.SEPARATOR, it))
                    }
                    out.add(comp)
                }
                is WithArgDraft.Score -> {
                    out.add(
                        TextComponent(
                            ComponentType.SCORE,
                            TextComponentHelper.encodeScorePart(draft.name) + ":" +
                                TextComponentHelper.encodeScorePart(draft.objective),
                            style = componentStyle(draft.retained)
                        )
                    )
                }
                is WithArgDraft.Keybind -> {
                    out.add(
                        TextComponent(
                            ComponentType.KEYBIND,
                            draft.keybind,
                            style = componentStyle(draft.retained)
                        )
                    )
                }
                is WithArgDraft.Nbt -> {
                    out.add(
                        TextComponent(
                            ComponentType.NBT,
                            TextComponentHelper.encodeNbtContent(
                                draft.path, draft.source, draft.target,
                                draft.interpret, draft.separator
                            ),
                            style = componentStyle(draft.retained)
                        )
                    )
                }
                is WithArgDraft.Raw -> {
                    val el = draft.element
                    when {
                        el.isJsonPrimitive && el.asJsonPrimitive.isString ->
                            out.add(TextComponent(ComponentType.TEXT, el.asString))
                        el.isJsonPrimitive ->
                            out.add(TextComponent(ComponentType.TEXT, el.asString))
                        else -> warnings.add("$label 的原始 JSON 项不是文本组件，已跳过：$el")
                    }
                }
            }
        }
        return out
    }

    private fun componentStyle(
        retained: JsonObject,
        text: WithArgDraft.Text? = null
    ): TextComponentHelper.ComponentStyle {
        val o = retained.deepCopy()
        if (text != null) {
            text.color?.let { o.addProperty("color", it) }
            text.bold?.let { o.addProperty("bold", it) }
            text.italic?.let { o.addProperty("italic", it) }
            text.underlined?.let { o.addProperty("underlined", it) }
            text.strikethrough?.let { o.addProperty("strikethrough", it) }
            text.obfuscated?.let { o.addProperty("obfuscated", it) }
        }
        return TextComponentHelper.ComponentStyle.fromJson(o)
    }

    // ---------------------------------------------------------------- JSON 替换

    private fun replaceJavaMarker(json: String, replacement: JsonElement?): String? {
        val root = runCatching { JsonParser.parseString(json) }.getOrNull() ?: return null
        val replaced = replaceElement(root, replacement)
        return TextComponentHelper.flattenJavaJsonExtras(replaced.toString())
    }

    private fun replaceElement(el: JsonElement, replacement: JsonElement?): JsonElement {
        if (el.isJsonObject) {
            val o = el.asJsonObject
            if (o.get("translate")?.takeIf { it.isJsonPrimitive }?.asString == KEY) {
                return replacement?.deepCopy()
                    ?: JsonObject().apply { addProperty("text", "") }
            }
            val copy = JsonObject()
            o.entrySet().forEach { (k, v) -> copy.add(k, replaceElement(v, replacement)) }
            return copy
        }
        if (el.isJsonArray) {
            val out = JsonArray()
            el.asJsonArray.forEach { item ->
                if (item.isJsonObject &&
                    item.asJsonObject.get("translate")?.takeIf { it.isJsonPrimitive }?.asString == KEY
                ) {
                    if (replacement == null) {
                        // 删掉 token
                    } else if (replacement.isJsonArray) {
                        replacement.asJsonArray.forEach { out.add(it.deepCopy()) }
                    } else {
                        out.add(replacement.deepCopy())
                    }
                } else {
                    out.add(replaceElement(item, replacement))
                }
            }
            return out
        }
        return el.deepCopy()
    }

    /** 基岩 rawtext：把 marker 元素替换成内容 rawtext 的条目（拍平，不留下空对象）。 */
    private fun replaceBedrockMarker(json: String, replacementItems: List<JsonElement>): String? {
        val root = runCatching { JsonParser.parseString(json).asJsonObject }.getOrNull() ?: return null
        val rawtext = root.getAsJsonArray("rawtext") ?: return null
        val out = JsonArray()
        rawtext.forEach { item ->
            if (item.isJsonObject &&
                item.asJsonObject.get("translate")?.takeIf { it.isJsonPrimitive }?.asString == KEY
            ) {
                replacementItems.forEach { out.add(it.deepCopy()) }
                if (replacementItems.any { '§' in it.toString() }) {
                    // 基岩格式状态跨组件延续；行内容带样式时补 §r，避免样式漏到 token 之后的文字
                    out.add(JsonObject().apply { addProperty("text", "§r") })
                }
            } else {
                out.add(replaceElement(item, null))
            }
        }
        return JsonObject().apply { add("rawtext", out) }.toString()
    }

    private fun rawtextItems(json: String): List<JsonElement> {
        val root = runCatching { JsonParser.parseString(json) }.getOrNull() ?: return emptyList()
        if (root.isJsonObject) {
            val arr = root.asJsonObject.getAsJsonArray("rawtext")
            if (arr != null) return arr.toList()
        }
        return listOf(root)
    }

    private fun rawtextJson(items: List<JsonElement>): String =
        JsonObject().apply {
            add("rawtext", JsonArray().apply { items.forEach { add(it.deepCopy()) } })
        }.toString()

    // ---------------------------------------------------------------- 选择器

    private fun appendSelectorParams(base: String, params: String): String {
        val p = params.trim().trimStart(',').trimEnd(',')
        if (p.isBlank()) return base
        val trimmed = base.trim()
        if (trimmed.isEmpty()) return "@a[$p]"
        val open = trimmed.indexOf('[')
        if (open < 0 || !trimmed.endsWith("]")) return "$trimmed[$p]"
        val inner = trimmed.substring(open + 1, trimmed.lastIndexOf(']'))
        val joiner = if (inner.isBlank()) "" else ","
        return trimmed.substring(0, open + 1) + inner + joiner + p + "]"
    }

    private fun parseParamsByKey(params: String): Map<String, List<String>> {
        val out = linkedMapOf<String, MutableList<String>>()
        splitTopLevel(params, ',').forEach { part ->
            val eq = indexOfTopLevel(part, '=')
            if (eq > 0) {
                val key = part.substring(0, eq).trim()
                val value = part.substring(eq + 1).trim()
                if (key.isNotEmpty() && value.isNotEmpty()) out.getOrPut(key) { mutableListOf() }.add(value)
            }
        }
        return out
    }

    /**
     * 仅对能确定互斥的条件返回 true（例如同一分数的不同值/不相交区间、不同 team/type/name、tag=x 与 tag=!x）。
     * 不确定时一律返回 false，保证不会漏掉真正可能重叠的提醒。
     */
    private fun provablyDisjoint(a: String, b: String, forBedrock: Boolean): Boolean {
        if (a.isBlank() || b.isBlank()) return false
        val pa = parseParamsByKey(a)
        val pb = parseParamsByKey(b)
        if (pa.isEmpty() || pb.isEmpty()) return false
        for ((key, valuesA) in pa) {
            val valuesB = pb[key] ?: continue
            for (va in valuesA) for (vb in valuesB) {
                if (selectorValuesDisjoint(key, va, vb, forBedrock)) return true
            }
        }
        return false
    }

    private fun selectorValuesDisjoint(key: String, a: String, b: String, forBedrock: Boolean): Boolean = when (key) {
        "scores" -> scoresConditionDisjoint(a, b)
        "tag" -> {
            val na = normalizeNegatedSelectorValue(a)
            val nb = normalizeNegatedSelectorValue(b)
            if (na == null || nb == null) false
            else na.first != nb.first && na.second == nb.second
        }
        // 基岩没有 team 选择器参数（会被过滤掉）；两行都会退化成同一选择器，不能当互斥
        "team" -> if (forBedrock) false else selectorSingleValueDisjoint(key, a, b)
        "name", "type" -> selectorSingleValueDisjoint(key, a, b)
        else -> false
    }

    private fun selectorSingleValueDisjoint(key: String, a: String, b: String): Boolean {
        val na = normalizeNegatedSelectorValue(a)
        val nb = normalizeNegatedSelectorValue(b)
        if (na == null || nb == null) return false
        val va = normalizeTypeValue(key, na.second)
        val vb = normalizeTypeValue(key, nb.second)
        return when {
            va == null || vb == null -> false
            na.first != nb.first -> va == vb
            !na.first && !nb.first -> va != vb
            else -> false
        }
    }

    private fun normalizeTypeValue(key: String, value: String): String? {
        if (key != "type") return value
        // type=#tag 可能命中多种实体，不能仅凭值不同判定互斥
        if (value.startsWith("#")) return null
        return value.removePrefix("minecraft:")
    }

    private fun normalizeNegatedSelectorValue(raw: String): Pair<Boolean, String>? {
        val trimmed = raw.trim()
        val negated = trimmed.startsWith("!")
        val body = (if (negated) trimmed.drop(1) else trimmed)
            .trim().removeSurrounding("\"")
        if (body.isEmpty()) return null
        if (body.any { it.isWhitespace() || it in ",{}[]!*" }) return null
        return negated to body
    }

    private fun scoresConditionDisjoint(a: String, b: String): Boolean {
        val sa = a.trim()
        val sb = b.trim()
        if (!sa.startsWith("{") || !sa.endsWith("}") || !sb.startsWith("{") || !sb.endsWith("}")) return false
        val mapA = parseScoreEntries(sa.substring(1, sa.length - 1))
        val mapB = parseScoreEntries(sb.substring(1, sb.length - 1))
        for ((objective, specsA) in mapA) {
            val specsB = mapB[objective] ?: continue
            for (va in specsA) for (vb in specsB) {
                if (scoreSpecsDisjoint(va, vb)) return true
            }
        }
        return false
    }

    private fun parseScoreEntries(inner: String): Map<String, List<String>> {
        val out = linkedMapOf<String, MutableList<String>>()
        splitTopLevel(inner, ',').forEach { part ->
            val eq = indexOfTopLevel(part, '=')
            if (eq > 0) {
                val key = part.substring(0, eq).trim()
                val value = part.substring(eq + 1).trim()
                if (key.isNotEmpty() && value.isNotEmpty()) out.getOrPut(key) { mutableListOf() }.add(value)
            }
        }
        return out
    }

    private fun scoreSpecsDisjoint(a: String, b: String): Boolean {
        val sa = a.trim()
        val sb = b.trim()
        if (sa.startsWith("!") || sb.startsWith("!")) {
            val negA = sa.startsWith("!")
            val negB = sb.startsWith("!")
            if (negA == negB) return false
            val negSpec = (if (negA) sa.drop(1) else sb.drop(1)).trim()
            val posSpec = (if (negA) sb else sa).trim()
            val neg = parseScoreInterval(negSpec) ?: return false
            val pos = parseScoreInterval(posSpec) ?: return false
            val nLo: Long? = neg.first
            val nHi: Long? = neg.second
            val pLo: Long? = pos.first
            val pHi: Long? = pos.second
            // 正条件区间完全落在被排除区间内 => 二者互斥
            val lowerOk = nLo == null || (pLo != null && pLo >= nLo)
            val upperOk = nHi == null || (pHi != null && pHi <= nHi)
            return lowerOk && upperOk
        }
        val ia = parseScoreInterval(sa) ?: return false
        val ib = parseScoreInterval(sb) ?: return false
        val aLo: Long? = ia.first
        val aHi: Long? = ia.second
        val bLo: Long? = ib.first
        val bHi: Long? = ib.second
        val aBelow = aHi != null && bLo != null && bLo > aHi
        val bBelow = bHi != null && aLo != null && aLo > bHi
        return aBelow || bBelow
    }

    private fun parseScoreInterval(spec: String): Pair<Long?, Long?>? {
        val s = spec.trim()
        if (s.isEmpty() || s.startsWith("!")) return null
        if (".." in s) {
            val parts = s.split("..", limit = 2)
            val lo = parts[0].trim().let { if (it.isEmpty()) null else (it.toLongOrNull() ?: return null) }
            val hi = parts[1].trim().let { if (it.isEmpty()) null else (it.toLongOrNull() ?: return null) }
            if (lo != null && hi != null && lo > hi) return null
            return lo to hi
        }
        val v = s.toLongOrNull() ?: return null
        return v to v
    }

    private fun normalizeParams(raw: String, label: String, warnings: MutableList<String>): String {
        var p = raw.trim().trimStart(',').trimEnd(',')
        if (p.startsWith("@")) {
            val open = p.indexOf('[')
            p = if (open >= 0 && p.endsWith("]")) {
                p.substring(open + 1, p.length - 1).trim().trimStart(',').trimEnd(',')
            } else ""
            warnings.add("$label 只填选择器参数（tag/scores 等），不要写 @a；已自动去掉选择器前缀")
        }
        if (p.startsWith("[") && p.endsWith("]")) {
            p = p.substring(1, p.length - 1).trim()
            warnings.add("$label 参数外层的 [] 已去掉")
        }
        if (!hasBalancedBrackets(p)) {
            warnings.add("$label 参数里含有未配对的 []，生成结果可能无效")
        }
        return p
    }

    private fun hasBalancedBrackets(text: String): Boolean {
        var depth = 0
        var quote: Char? = null
        var escaped = false
        for (ch in text) {
            if (escaped) {
                escaped = false
                continue
            }
            if (ch == '\\') {
                escaped = true
                continue
            }
            if (quote != null) {
                if (ch == quote) quote = null
                continue
            }
            if (ch == '"' || ch == '\'') {
                quote = ch
                continue
            }
            when (ch) {
                '[' -> depth++
                ']' -> {
                    depth--
                    if (depth < 0) return false
                }
            }
        }
        return depth == 0
    }

    private fun filterJava(
        selector: String,
        context: Context?,
        nbtSyntax: VersionDiff.NbtSyntax,
        target: VersionSpec?,
        warnings: MutableList<String>
    ): String {
        if (context == null) return selector
        val (filtered, _, reminders) = SelectorConverter.filterSelectorParameters(
            selector, SelectorType.JAVA, context, nbtSyntax, target
        )
        warnings.addAll(reminders)
        return filtered
    }

    private fun filterBedrock(
        selector: String,
        context: Context?,
        nbtSyntax: VersionDiff.NbtSyntax,
        target: VersionSpec?,
        warnings: MutableList<String>
    ): String {
        if (context == null) return selector
        val (filtered, _, reminders) = SelectorConverter.filterSelectorParameters(
            selector, SelectorType.BEDROCK, context, nbtSyntax, target
        )
        warnings.addAll(reminders)
        return filtered
    }

    private fun paramKeys(params: String): Set<String> =
        splitTopLevel(params, ',').mapNotNull { part ->
            val eq = indexOfTopLevel(part, '=')
            if (eq > 0) part.substring(0, eq).trim() else null
        }.toSet()

    /**
     * 单条条件 row 的补集必须能用一个选择器条件表示：
     * 只有单个 tag/team 参数才存在这种补集；多个参数是 AND，其补集是 OR，不能用 AND 的选择器表达。
     */
    private fun invertParams(params: String): String? {
        val parts = splitTopLevel(params, ',')
        if (parts.size != 1) return null
        val part = parts[0]
        val eq = indexOfTopLevel(part, '=')
        if (eq <= 0) return null
        val key = part.substring(0, eq).trim()
        val value = part.substring(eq + 1).trim()
        return when (key) {
            // team 仅 Java 选择器支持；基岩没有 team 参数，不能作为基岩排除条件
            "tag" -> if (value.startsWith("!")) "$key=${value.drop(1)}" else "$key=!$value"
            // scores 取反的语义是"存在且不等于"，不是补集：没有该分数的人也会漏掉。
            // 单条条件 rawtext 无法表达"分数不存在", 因此不生成排除，交给重叠提醒。
            else -> null
        }
    }

    private fun splitTopLevel(text: String, separator: Char): List<String> {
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
                separator -> if (brace == 0 && bracket == 0) {
                    out.add(text.substring(start, i).trim())
                    start = i + 1
                }
            }
            i++
        }
        if (start <= text.length) out.add(text.substring(start).trim())
        return out.filter { it.isNotEmpty() }
    }

    private fun indexOfTopLevel(text: String, needle: Char): Int {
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
                needle -> if (brace == 0 && bracket == 0) return i
            }
            i++
        }
        return -1
    }
}
