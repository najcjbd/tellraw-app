package com.tellraw.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.tellraw.app.R
import com.tellraw.app.util.CommandInputParser
import com.tellraw.app.util.ConditionalRawtextConverter
import com.tellraw.app.util.SimpleTranslatePlanner
import com.tellraw.app.util.SimpleTranslatePlanner.Alias
import com.tellraw.app.util.SimpleTranslatePlanner.Row
import com.tellraw.app.util.SimpleTranslatePlanner.Table
import com.tellraw.app.util.VersionDiff
import com.tellraw.app.util.WithArgCodec
import com.tellraw.app.util.WithArgDraft

/**
 * Simpler translate：按收信人选择器参数替换消息里的 token。
 *
 * 表格只填参数（tag/scores 等）；基础选择器来自主界面。
 * 生成由 [SimpleTranslatePlanner] 完成，本对话框只负责编辑和还原。
 */
@Composable
fun SimpleTranslateGroupDialog(
    initialBlockJson: String? = null,
    onComplete: (blockJson: String, warnings: List<String>) -> Unit,
    onRemove: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val initialTable = remember(initialBlockJson) { SimpleTranslatePlanner.decode(initialBlockJson) }
    val rowsSaver = remember {
        Saver<SnapshotStateList<Row>, String>(
            save = { rows -> SimpleTranslatePlanner.encode(Table(rows = rows.toList())) },
            restore = { json ->
                val restored = SimpleTranslatePlanner.decode(json)?.rows.orEmpty()
                mutableStateListOf<Row>().apply {
                    addAll(restored.ifEmpty { listOf(Row(id = "r0")) })
                }
            }
        )
    }
    val aliasesSaver = remember {
        Saver<SnapshotStateList<Alias>, String>(
            save = { aliases -> SimpleTranslatePlanner.encode(Table(aliases = aliases.toList())) },
            restore = { json ->
                mutableStateListOf<Alias>().apply {
                    addAll(SimpleTranslatePlanner.decode(json)?.aliases.orEmpty())
                }
            }
        )
    }
    val rows = rememberSaveable(initialBlockJson, saver = rowsSaver) {
        mutableStateListOf<Row>().apply {
            addAll(initialTable?.rows.orEmpty().ifEmpty { listOf(Row(id = "r0")) })
        }
    }
    val aliases = rememberSaveable(initialBlockJson, saver = aliasesSaver) {
        mutableStateListOf<Alias>().apply { addAll(initialTable?.aliases.orEmpty()) }
    }
    var nextRow by rememberSaveable { mutableStateOf(nextRowNumber(rows.toList())) }
    var expandedId by rememberSaveable { mutableStateOf<String?>(null) }
    var expandedAliasIndex by rememberSaveable { mutableStateOf<Int?>(null) }
    var restoreInput by rememberSaveable { mutableStateOf("") }
    var notice by rememberSaveable { mutableStateOf("") }
    var bedrockFirstMatch by rememberSaveable(initialBlockJson) {
        mutableStateOf(initialTable?.bedrockFirstMatch == true)
    }
    var scoreMode by rememberSaveable(initialBlockJson) {
        mutableStateOf(initialTable?.scoreMode == true)
    }
    var scoreObjective by rememberSaveable(initialBlockJson) {
        mutableStateOf(initialTable?.scoreObjective.orEmpty())
    }

    fun apply() {
        val problems = validate(rows.toList(), aliases.toList(), scoreMode, scoreObjective)
        if (problems.isNotEmpty()) {
            notice = problems.joinToString("\n")
            return
        }
        val table = Table(
            rows.toList(), aliases.toList(), bedrockFirstMatch,
            scoreMode, if (scoreMode) scoreObjective.trim() else ""
        )
        val notes = buildList {
            if (!scoreMode && rows.size > 1 && rows.take(rows.size - 1).any { it.params.isBlank() }) {
                add("无参数行不是最后一行，后面的行会被生成器跳过")
            }
        }
        onComplete(SimpleTranslatePlanner.encode(table), notes)
        onDismiss()
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp), tonalElevation = 6.dp) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .heightIn(max = 780.dp)
                    .imePadding()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Simpler translate", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (scoreMode) {
                        "收信人选择器 = 主界面选择器 + scores={记分项=1..N}。第 N 行由分数值 N 选中：" +
                            "基岩用分数值动态索引（%%%%s），Java 按分数值拆多条命令；越界/无该分数按未命中处理。"
                    } else {
                        "收信人选择器 = 主界面选择器 + 这里填的参数。每行只替换消息里 Simpler token 的位置，" +
                            "token 前后的文字会保留。Java 按行第一匹配。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = scoreMode,
                        onCheckedChange = { scoreMode = it }
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        "按分数值选择内容（第 1 行 = 分数 1，第 2 行 = 分数 2…）",
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                if (scoreMode) {
                    OutlinedTextField(
                        value = scoreObjective,
                        onValueChange = { scoreObjective = it },
                        label = { Text("记分项 objective，例如 answer") },
                        supportingText = { Text("越界/无分数由 scores={记分项=1..N} 门控，按未命中处理") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Text(
                    if (scoreMode) "分数值 → 替换内容" else "收信人参数 → 替换内容",
                    style = MaterialTheme.typography.titleSmall
                )
                rows.forEachIndexed { index, row ->
                    Surface(tonalElevation = 1.dp) {
                        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    if (scoreMode) "第 ${index + 1} 行（分数 ${index + 1}）" else "#${index + 1}",
                                    style = MaterialTheme.typography.labelMedium
                                )
                                if (!scoreMode && row.params.isBlank()) {
                                    Text(
                                        "  回退行（匹配其余所有人）",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.tertiary,
                                        maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(Modifier.weight(1f))
                                TextButton(onClick = {
                                    rows.removeAt(index)
                                    if (expandedId == row.id) expandedId = null
                                }) { Text("删除") }
                            }
                            if (!scoreMode) {
                                OutlinedTextField(
                                    value = row.params,
                                    onValueChange = { rows[index] = row.copy(params = it) },
                                    label = { Text("参数，例如 tag=vip 或 scores={level=5..}") },
                                    supportingText = { Text("不要写 @a；留空表示“其余所有人”") },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true
                                )
                            }
                            Text(
                                contentSummary(row.content),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            TextButton(onClick = {
                                expandedId = if (expandedId == row.id) null else row.id
                            }) {
                                Text(if (expandedId == row.id) "收起内容" else "编辑内容")
                            }
                            if (expandedId == row.id) {
                                MessageContentEditor(
                                    args = row.content,
                                    onArgsChange = { rows[index] = row.copy(content = it) }
                                )
                            }
                        }
                    }
                }
                OutlinedButton(onClick = {
                    val id = "r${nextRow++}"
                    rows.add(Row(id = id))
                    expandedId = id
                }) { Text(if (scoreMode) "添加分数值内容" else "添加收信人参数") }

                HorizontalDivider()
                Text("别名表（只替换整段文字，且只解析一层）", style = MaterialTheme.typography.titleSmall)
                Text(
                    "内容里有一段文字完全等于左边时，整段换成右边；替换结果里的同名文字不会再次替换。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                aliases.forEachIndexed { index, alias ->
                    Surface(tonalElevation = 1.dp) {
                    Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        OutlinedTextField(
                            value = alias.from,
                            onValueChange = { aliases[index] = alias.copy(from = it) },
                            label = { Text("被替换的整段文字") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                contentSummary(alias.to),
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            TextButton(onClick = {
                                expandedAliasIndex = if (expandedAliasIndex == index) null else index
                            }) { Text("编辑别名内容") }
                            TextButton(onClick = {
                                aliases.removeAt(index)
                                expandedAliasIndex = expandedAliasIndex?.let { e ->
                                    when {
                                        e == index -> null
                                        e > index -> e - 1
                                        else -> e
                                    }
                                }
                            }) { Text("删除") }
                        }
                        if (expandedAliasIndex == index) {
                            MessageContentEditor(
                                args = alias.to,
                                onArgsChange = { aliases[index] = alias.copy(to = it) }
                            )
                        }
                    }
                    }
                }
                OutlinedButton(onClick = {
                    aliases.add(Alias(from = "", to = listOf(WithArgDraft.Text(""))))
                }) { Text("添加别名") }

                if (!scoreMode) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = bedrockFirstMatch,
                            onCheckedChange = { bedrockFirstMatch = it }
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            "基岩也用多条 tellraw 做第一匹配（不用单条条件 rawtext）",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }

                HorizontalDivider()
                Text("从生成结果还原", style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(
                    value = restoreInput,
                    onValueChange = { restoreInput = it },
                    label = { Text("粘贴 tellraw / execute+tellraw 行，或基岩 conditional rawtext") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                TextButton(onClick = {
                    val looksBedrock = restoreInput.contains("\"rawtext\"")
                    val javaRestore = if (looksBedrock) RestoreResult(emptyList())
                    else restoreRowsFromJava(restoreInput, context, VersionDiff.NbtSyntax.MODERN)
                    val bedrockRestore = if (looksBedrock || javaRestore.rows.isEmpty()) {
                        restoreRowsFromBedrock(restoreInput)
                    } else RestoreResult(emptyList())
                    val restored = if (javaRestore.rows.isNotEmpty()) javaRestore else bedrockRestore
                    if (restored.rows.isEmpty()) {
                        notice = "没有识别到可还原的收信人内容"
                    } else {
                        rows.clear()
                        restored.rows.forEachIndexed { i, row -> rows.add(row.copy(id = "r$i")) }
                        nextRow = restored.rows.size
                        expandedId = null
                        scoreMode = restored.scoreMode
                        scoreObjective = if (restored.scoreMode) restored.scoreObjective else ""
                        notice = "已还原 ${restored.rows.size} 条" +
                            if (javaRestore.rows.isNotEmpty()) " Java 收信人内容" else " 基岩条件内容" +
                            if (restored.scoreMode) "（分数索引：${restored.scoreObjective}）" else ""
                    }
                }) { Text("还原到参数表") }
                if (notice.isNotBlank()) {
                    Text(
                        notice,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (notice.startsWith("已还原")) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.error
                    )
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    if (onRemove != null) {
                        TextButton(onClick = {
                            onRemove()
                            onDismiss()
                        }) { Text("移除 Simpler") }
                    }
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
                    Button(onClick = { apply() }) { Text("完成") }
                }
            }
        }
    }
}

private fun nextRowNumber(rows: List<Row>): Int {
    val max = rows.mapNotNull { row ->
        row.id.takeIf { it.startsWith("r") }?.drop(1)?.toIntOrNull()
    }.maxOrNull() ?: -1
    return max + 1
}

private fun validate(
    rows: List<Row>,
    aliases: List<Alias>,
    scoreMode: Boolean = false,
    scoreObjective: String = ""
): List<String> {
    val problems = mutableListOf<String>()
    if (rows.isEmpty()) {
        problems.add(if (scoreMode) "至少添加一条内容" else "至少添加一条收信人参数")
    }
    if (scoreMode) {
        val obj = scoreObjective.trim()
        if (obj.isEmpty()) {
            problems.add("分数索引模式需要填写记分项 objective")
        } else if (obj.any { it.isWhitespace() || it in ",{}[]=" }) {
            problems.add("记分项名称不能包含空格、逗号、括号或等号")
        }
    }
    val seenParams = mutableSetOf<String>()
    rows.forEachIndexed { index, row ->
        val label = if (scoreMode) "分数值 ${index + 1}" else "第 ${index + 1} 行"
        if (!scoreMode) {
            val p = row.params.trim()
            if (p.startsWith("@")) {
                problems.add("$label 不要写 @a/@p；只写方括号里的参数")
            }
            if (p.isNotEmpty() && !seenParams.add(p)) {
                problems.add("$label 的参数与前面重复；第一匹配下它永远不会命中")
            }
        }
        if (!WithArgCodec.isComplete(row.content)) {
            problems.add("$label 有未填完的文本组件（例如空 translate key / score）")
        }
    }
    val seenAliases = mutableSetOf<String>()
    aliases.forEachIndexed { index, alias ->
        if (alias.from.isNotBlank() && !seenAliases.add(alias.from)) {
            problems.add("别名「${alias.from}」重复")
        }
        if (!WithArgCodec.isComplete(alias.to)) {
            problems.add("第 ${index + 1} 条别名的替换内容有未填完的文本组件")
        }
    }
    return problems
}

private fun contentSummary(args: List<WithArgDraft>): String =
    WithArgCodec.serialize(args).let { if (it.length <= 100) it else it.take(100) + "…" }

internal data class RestoreResult(
    val rows: List<Row>,
    val scoreMode: Boolean = false,
    val scoreObjective: String = ""
)

private data class ParsedJavaLine(
    val params: String,
    val content: List<WithArgDraft>,
    val prefix: String
)

internal fun restoreRowsFromJava(
    text: String,
    context: android.content.Context?,
    nbtSyntax: VersionDiff.NbtSyntax
): RestoreResult {
    val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }.mapNotNull { line ->
        val parsed = runCatching { CommandInputParser.parse(line, context, nbtSyntax) }.getOrNull()
            ?: return@mapNotNull null
        val args = runCatching { parseJavaContent(parsed.javaJson) }.getOrNull()
            ?: return@mapNotNull null
        if (args.isEmpty()) return@mapNotNull null
        val prefix = parsed.executePrefix.orEmpty()
        val selector = findLastAsSelector(prefix) ?: parsed.selector ?: "@a"
        val params = if ('[' in selector && selector.endsWith("]")) {
            selector.substringAfter('[').dropLast(1)
        } else ""

        ParsedJavaLine(params, args, prefix)
    }
    if (lines.isEmpty()) return RestoreResult(emptyList())

    // 识别分数索引模式生成的 Java 多条命令：as <base>[scores={obj=1}], [scores={obj=2}], ...
    val scoreCandidates = lines.filterNot { it.prefix.contains(" unless entity @s[scores=") }
    val scoreEntry = Regex("(?:^|,)\\s*scores\\s*=\\s*\\{\\s*([^,{}]+?)\\s*=\\s*(\\d+)\\s*\\}\\s*(?=,|$)")
    var scoreObjective: String? = null
    var allScoreRows = scoreCandidates.isNotEmpty()
    val strippedRows = mutableListOf<Pair<String, List<WithArgDraft>>>()
    for ((index, line) in scoreCandidates.withIndex()) {
        val match = scoreEntry.find(line.params)
        if (match == null) {
            allScoreRows = false
            break
        }
        val objective = match.groupValues[1].trim()
        val value = match.groupValues[2].toIntOrNull()
        if (objective.isEmpty() || value != index + 1) {
            allScoreRows = false
            break
        }
        if (scoreObjective == null) scoreObjective = objective
        else if (scoreObjective != objective) {
            allScoreRows = false
            break
        }
        val remaining = (line.params.substring(0, match.range.first) +
            line.params.substring(match.range.last + 1)).trim().trim(',').trim()
        strippedRows.add(remaining to line.content)
    }
    if (allScoreRows && scoreObjective != null && strippedRows.isNotEmpty()) {
        return RestoreResult(
            rows = strippedRows.mapIndexed { i, (params, content) ->
                Row(id = "r$i", params = params, content = content)
            },
            scoreMode = true,
            scoreObjective = scoreObjective
        )
    }

    val normalRows = lines.mapIndexed { i, line ->
        Row(id = "r$i", params = line.params, content = line.content)
    }
    return RestoreResult(rows = stripCommonSurrounding(normalRows))
}

/**
 * 生成器每行输出的都是完整消息（含 token 前后文本），且末尾会有一条回退行（内容=去掉 token 的默认消息）。
 * 若所有行共享前后缀且末尾回退行去壳后为空，则剥离公共前后缀并去掉这条回退行；否则原样返回。
 */
private fun stripCommonSurrounding(rows: List<Row>): List<Row> {
    if (rows.size < 2) return rows
    // Java 合并 extra 后每行可能只剩一个 TEXT 组件（"Hello A!" / "Hello B!" / 回退 "Hello !"）；
    // 此时按字符串公共前后缀剥离，避免把整句都当成行内容。
    if (rows.all { it.content.size == 1 && it.content[0] is WithArgDraft.Text }) {
        val texts = rows.map { (it.content[0] as WithArgDraft.Text).text }
        val minLen = texts.minOf { it.length }
        var prefix = 0
        while (prefix < minLen && texts.all { it[prefix] == texts[0][prefix] }) prefix++
        var suffix = 0
        while (suffix < minLen - prefix &&
            texts.all { it[it.length - 1 - suffix] == texts[0][texts[0].length - 1 - suffix] }
        ) suffix++
        if (prefix > 0 || suffix > 0) {
            val trimmed = texts.map { it.substring(prefix, it.length - suffix) }
            if (trimmed.last().isEmpty() && trimmed.any { it.isNotEmpty() }) {
                var out = rows.mapIndexed { i, row ->
                    row.copy(
                        content = listOf((row.content[0] as WithArgDraft.Text).copy(text = trimmed[i]))
                    )
                }
                while (out.size > 1 && (out.last().content[0] as WithArgDraft.Text).text.isEmpty()) {
                    out = out.dropLast(1)
                }
                return out.mapIndexed { i, row -> row.copy(id = "r$i") }
            }
        }
    }
    val lists = rows.map { it.content }
    val minSize = lists.minOf { it.size }
    if (minSize < 2) return rows
    var prefix = 0
    while (prefix < minSize) {
        val ref = lists[0][prefix]
        if (lists.all { it.size > prefix && it[prefix] == ref }) prefix++ else break
    }
    var suffix = 0
    while (true) {
        val next = suffix + 1
        if (lists.any { it.size - next < prefix }) break
        val ref = lists[0].takeLast(next)
        if (lists.all { it.takeLast(next) == ref }) suffix = next else break
    }
    if (prefix == 0 && suffix == 0) return rows
    val trimmed = lists.map { it.subList(prefix, it.size - suffix).toMutableList() }
    // 只有末尾回退行被剥空时才认为这些前后缀是外围消息文本，避免误删行内容自身的公共前后缀
    if (trimmed.last().isNotEmpty() || trimmed.all { it.isEmpty() }) return rows
    var out = rows.mapIndexed { i, row -> row.copy(content = trimmed[i]) }
    while (out.size > 1 && out.last().content.isEmpty()) out = out.dropLast(1)
    return out.mapIndexed { i, row -> row.copy(id = "r$i") }
}

/** 把 Java 根组件 + extra 拆成平铺的 with 项；否则第一匹配还原会丢掉 extra 里的兄弟组件。 */
private fun parseJavaContent(json: String): List<WithArgDraft> {
    val root = JsonParser.parseString(json)
    if (root.isJsonArray) return WithArgCodec.parseArgs(root.toString())
    if (!root.isJsonObject) return WithArgCodec.parseArgs(json)
    val obj = root.asJsonObject
    val extra = obj.getAsJsonArray("extra") ?: return WithArgCodec.parseArgs(json)
    val flat = JsonArray()
    val own = obj.deepCopy()
    own.remove("extra")
    val ownText = own.get("text")?.takeIf { it.isJsonPrimitive }?.asString
    val placeholder = own.keySet().all { it == "text" } && ownText == ""
    if (!placeholder) flat.add(own)
    extra.forEach { flat.add(it) }
    if (flat.size() == 0) return emptyList()
    return WithArgCodec.parseArgs(flat.toString())
}

/** 从 execute 前缀里取最后一个顶层 `as <selector>`；选择器内的空格/嵌套括号/引号都按原样保留。 */
private fun findLastAsSelector(prefix: String): String? {
    val tokens = topLevelTokens(prefix)
    var found: String? = null
    for (i in 0 until tokens.size - 1) {
        if (tokens[i] == "as" && tokens[i + 1].startsWith("@")) found = tokens[i + 1]
    }
    return found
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
            '[', '{' -> { bracket++; cur.append(c) }
            ']', '}' -> { if (bracket > 0) bracket--; if (brace > 0) brace--; cur.append(c) }
            ' ', '\t', '\n', '\r' -> if (bracket == 0 && brace == 0) flush() else cur.append(c)
            else -> cur.append(c)
        }
        i++
    }
    flush()
    return out
}

private fun extractRawtextElements(text: String): List<JsonElement> {
    val out = mutableListOf<JsonElement>()
    var i = 0
    while (i < text.length) {
        if (text[i] != '{') { i++; continue }
        var depth = 0
        var quote: Char? = null
        var escaped = false
        var j = i
        var end = -1
        while (j < text.length) {
            val c = text[j]
            if (quote != null) {
                if (escaped) escaped = false
                else if (c == '\\') escaped = true
                else if (c == quote) quote = null
            } else when (c) {
                '"' -> quote = c
                '{' -> depth++
                '}' -> { depth--; if (depth == 0) { end = j; break } }
            }
            j++
        }
        if (end < 0) break
        val obj = runCatching { JsonParser.parseString(text.substring(i, end + 1)).asJsonObject }.getOrNull()
        obj?.get("rawtext")?.takeIf { it.isJsonArray }?.asJsonArray?.forEach { out.add(it) }
        i = end + 1
    }
    return out
}

private fun unwrapScoreContentArg(arg: JsonElement): List<JsonElement> {
    val obj = arg.takeIf { it.isJsonObject }?.asJsonObject ?: return listOf(arg)
    val innerKey = obj.get("translate")?.takeIf { it.isJsonPrimitive }?.asString
    val inner = obj.get("with")?.takeIf { it.isJsonObject }
        ?.asJsonObject?.getAsJsonArray("rawtext")
    if (innerKey != null && Regex("^(?:%%s)+$").matches(innerKey) && inner != null) {
        val items = inner.map { it.deepCopy() }.toMutableList()
        val last = items.lastOrNull()?.takeIf { it.isJsonObject }?.asJsonObject
        if (last != null && last.keySet().all { it == "text" } &&
            last.get("text")?.takeIf { it.isJsonPrimitive }?.asString == "§r"
        ) {
            items.removeAt(items.size - 1)
        }
        return items
    }
    return listOf(arg)
}

internal fun restoreRowsFromBedrock(text: String): RestoreResult {
    val elements = extractRawtextElements(text)
    if (elements.isEmpty()) return RestoreResult(emptyList())

    // 分数索引模式：translate "%%%%s" + with.rawtext[score(...), row1, row2, ...]
    val scoreRows = mutableListOf<Row>()
    var objective: String? = null
    var sawScore = false
    var scoreBroken = false
    for (el in elements) {
        val row = el.takeIf { it.isJsonObject }?.asJsonObject ?: continue
        val key = row.get("translate")?.takeIf { it.isJsonPrimitive }?.asString ?: continue
        if (key != "%%%%s") continue
        val args = row.get("with")?.takeIf { it.isJsonObject }
            ?.asJsonObject?.getAsJsonArray("rawtext") ?: continue
        val scoreObj = args.firstOrNull()?.takeIf { it.isJsonObject }
            ?.asJsonObject?.get("score")?.takeIf { it.isJsonObject }?.asJsonObject
        val objName = scoreObj?.get("objective")?.takeIf { it.isJsonPrimitive }?.asString
        if (objName == null) { scoreBroken = true; break }
        if (objective == null) objective = objName else if (objective != objName) {
            scoreBroken = true; break
        }
        sawScore = true
        for (i in 1 until args.size()) {
            val content = JsonArray()
            unwrapScoreContentArg(args[i]).forEach { content.add(it) }
            val drafts = runCatching { WithArgCodec.parseArgs(content.toString()) }.getOrNull()
                ?: continue
            if (drafts.isNotEmpty()) {
                scoreRows.add(Row(id = "s${scoreRows.size}", content = drafts))
            }
        }
    }
    if (sawScore && !scoreBroken && scoreRows.isNotEmpty()) {
        return RestoreResult(
            rows = scoreRows.mapIndexed { i, row -> row.copy(id = "r$i") },
            scoreMode = true,
            scoreObjective = objective.orEmpty()
        )
    }

    // 常规 conditional rawtext：过滤掉周围文本，只把 translate 条件行交给转换器处理
    val condArray = JsonArray()
    elements.forEach { el ->
        val o = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
        val key = o.get("translate")?.takeIf { it.isJsonPrimitive }?.asString ?: return@forEach
        val args = o.get("with")?.takeIf { it.isJsonObject }
            ?.asJsonObject?.getAsJsonArray("rawtext") ?: return@forEach
        val selector = args.firstOrNull()?.takeIf { it.isJsonObject }
            ?.asJsonObject?.get("selector")?.takeIf { it.isJsonPrimitive }?.asString
            ?: return@forEach
        if ("%%" in key && selector.startsWith("@")) condArray.add(el.deepCopy())
    }
    if (condArray.size() > 0) {
        val condJson = JsonObject().apply { add("rawtext", condArray) }.toString()
        val parsed = ConditionalRawtextConverter.parse(condJson).orEmpty()
        val restored = parsed.mapNotNull { cr ->
            val drafts = runCatching { WithArgCodec.parseArgs(cr.contentJson) }
                .getOrNull()?.toMutableList() ?: return@mapNotNull null
            val last = drafts.lastOrNull() as? WithArgDraft.Text
            if (last != null && last.text == "§r" && last.color == null && last.retained.isEmpty()) {
                drafts.removeAt(drafts.size - 1)
            }
            if (drafts.isEmpty()) null else Row(params = cr.params, content = drafts)
        }
        if (restored.isNotEmpty()) {
            val normalized = stripCommonSurrounding(
                restored.mapIndexed { i, row -> row.copy(id = "r$i") }
            )
            return RestoreResult(rows = normalized)
        }
    }

    // 非生成器格式的兜底：仍按 selector + 后面参数还原
    val fallback = mutableListOf<Row>()
    elements.forEach { el ->
        val row = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
        val args = row.get("with")?.takeIf { it.isJsonObject }
            ?.asJsonObject?.getAsJsonArray("rawtext") ?: return@forEach
        if (args.size() < 2) return@forEach
        val selector = args[0].takeIf { it.isJsonObject }
            ?.asJsonObject?.get("selector")?.takeIf { it.isJsonPrimitive }?.asString
            ?: return@forEach
        val params = if ('[' in selector && selector.endsWith("]")) {
            selector.substringAfter('[').dropLast(1)
        } else ""
        val content = JsonArray()
        for (i in 1 until args.size()) {
            val itemEl = args[i]
            val nested = itemEl.takeIf { it.isJsonObject }
                ?.asJsonObject?.getAsJsonArray("rawtext")
            if (nested != null) nested.forEach { content.add(it) } else content.add(itemEl)
        }
        val drafts = runCatching { WithArgCodec.parseArgs(content.toString()) }.getOrNull()
            ?: return@forEach
        if (drafts.isNotEmpty()) fallback.add(Row(id = "b${fallback.size}", params = params, content = drafts))
    }
    return RestoreResult(rows = fallback.mapIndexed { i, row -> row.copy(id = "r$i") })
}
