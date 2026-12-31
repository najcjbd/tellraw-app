package com.tellraw.app.util

/**
 * 文本组件工具类
 * 处理文本组件的标记、解析和转换
 */
import android.content.Context
import androidx.annotation.StringRes
import com.tellraw.app.R
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.tellraw.app.model.SelectorType
import com.tellraw.app.util.SelectorConverter

object TextComponentHelper {
    
    // 特殊标记字符
    const val MARKER_START = '\u0FC8'  // ྈ
    const val MARKER_END = '\u0F34'    // ༴

    /** Simpler translate 在消息里的保留组件键；数据在 with_json 子组件中。 */
    const val SIMPLE_TRANSLATE_KEY = "__simpler_translate__"

    private const val STYLE_MARKER_KEY = "style"
    
    // 文本组件类型（Java版和基岩版tellraw都支持的组件）
    enum class ComponentType(val key: String, @StringRes val displayNameResId: Int, val hasSubComponent: Boolean = false) {
        TEXT("text", R.string.component_text),
        TRANSLATE("translate", R.string.component_translate, true),
        SCORE("score", R.string.component_score),
        SELECTOR("selector", R.string.component_selector, true),
        KEYBIND("keybind", R.string.component_keybind),
        NBT("nbt", R.string.component_nbt),
        OBJECT("object", R.string.component_object)
    }
    
    // 副组件类型
    enum class SubComponentType(val key: String, @StringRes val displayNameResId: Int, val parentComponent: ComponentType?) {
        WITH("with", R.string.component_with, ComponentType.TRANSLATE),
        WITH_JSON("with_json", R.string.component_with_json, ComponentType.TRANSLATE),
        FALLBACK("fallback", R.string.component_fallback, ComponentType.TRANSLATE),
        SEPARATOR("separator", R.string.component_separator, ComponentType.SELECTOR)
    }
    
    /**
     * 文本组件数据类
     */
    data class TextComponent(
        val type: ComponentType,
        val content: String,
        val subComponents: MutableList<SubComponent> = mutableListOf(),
        val style: ComponentStyle = ComponentStyle()
    )

    /**
     * 任意组件都能携带的样式。Java 输出 color/bold/... 字段；
     * 基岩 rawtext 只能在 text 里用 §，所以非 TEXT 组件的样式会按平台提示。
     */
    data class ComponentStyle(
        val color: String? = null,
        val bold: Boolean? = null,
        val italic: Boolean? = null,
        val underlined: Boolean? = null,
        val strikethrough: Boolean? = null,
        val obfuscated: Boolean? = null,
        val font: String? = null,
        val insertion: String? = null,
        val clickEvent: JsonObject? = null,
        val hoverEvent: JsonObject? = null,
        val extra: JsonObject = JsonObject()
    ) {
        fun isEmpty(): Boolean =
            color == null && bold == null && italic == null && underlined == null &&
                strikethrough == null && obfuscated == null && font == null &&
                insertion == null && clickEvent == null && hoverEvent == null &&
                extra.size() == 0

        fun overlay(child: ComponentStyle): ComponentStyle = ComponentStyle(
            color = child.color ?: color,
            bold = child.bold ?: bold,
            italic = child.italic ?: italic,
            underlined = child.underlined ?: underlined,
            strikethrough = child.strikethrough ?: strikethrough,
            obfuscated = child.obfuscated ?: obfuscated,
            font = child.font ?: font,
            insertion = child.insertion ?: insertion,
            clickEvent = child.clickEvent ?: clickEvent,
            hoverEvent = child.hoverEvent ?: hoverEvent,
            extra = JsonObject().apply {
                extra.entrySet().forEach { (k, v) -> add(k, v) }
                child.extra.entrySet().forEach { (k, v) -> add(k, v) }
            }
        )

        fun legacyPrefix(warnings: MutableList<String>? = null): String {
            val sb = StringBuilder()
            if (color != null) {
                val code = JAVA_COLOR_NAME_TO_CODE[color.lowercase()]
                if (code != null) sb.append('§').append(code)
                else warnings?.add("基岩 § 样式不支持颜色 $color，已忽略")
            }
            if (bold == true) sb.append("§l")
            if (italic == true) sb.append("§o")
            if (underlined == true) {
                // 基岩版 §n 是 material_copper 颜色，不是下划线格式
                warnings?.add("基岩版不支持 rawtext 下划线格式（§n 在基岩版是颜色代码），已忽略 underlined")
            }
            if (strikethrough == true) {
                // 基岩版 §m 是 material_redstone 颜色，不是删除线格式
                warnings?.add("基岩版不支持 rawtext 删除线格式（§m 在基岩版是颜色代码），已忽略 strikethrough")
            }
            if (obfuscated == true) sb.append("§k")
            return sb.toString()
        }

        /** 写入 Java 组件 JSON；[onlyMissing] 用于 TEXT：正文里的 § 优先。 */
        fun applyJavaFields(
            target: MutableMap<String, Any>,
            onlyMissing: Boolean = true,
            versionTarget: com.tellraw.app.model.VersionSpec? = null,
            warnings: MutableList<String>? = null
        ) {
            fun put(key: String, value: Any?) {
                if (value == null) return
                if (onlyMissing && target.containsKey(key)) return
                target[key] = value
            }
            put("color", JavaColorCompat.sanitizeForJava(color, versionTarget, warnings))
            put("bold", bold)
            put("italic", italic)
            put("underlined", underlined)
            put("strikethrough", strikethrough)
            put("obfuscated", obfuscated)
            put("font", font)
            put("insertion", insertion)
            put("clickEvent", clickEvent)
            put("hoverEvent", hoverEvent)
            extra.entrySet().forEach { (k, v) ->
                if (!(onlyMissing && target.containsKey(k))) target[k] = v
            }
        }

        fun toJsonObject(): JsonObject {
            val o = extra.deepCopy()
            color?.let { o.addProperty("color", it) }
            bold?.let { o.addProperty("bold", it) }
            italic?.let { o.addProperty("italic", it) }
            underlined?.let { o.addProperty("underlined", it) }
            strikethrough?.let { o.addProperty("strikethrough", it) }
            obfuscated?.let { o.addProperty("obfuscated", it) }
            font?.let { o.addProperty("font", it) }
            insertion?.let { o.addProperty("insertion", it) }
            clickEvent?.let { o.add("clickEvent", it) }
            hoverEvent?.let { o.add("hoverEvent", it) }
            return o
        }

        companion object {
            private val STYLE_KEYS = setOf(
                "color", "bold", "italic", "underlined", "strikethrough",
                "obfuscated", "font", "insertion", "clickEvent", "hoverEvent"
            )
            private val STRUCTURAL_KEYS = setOf(
                "text", "translate", "with", "fallback", "selector", "separator",
                "score", "keybind", "nbt", "source", "interpret", "object", "extra",
                "atlas", "sprite", "player", "hat"
            )

            fun fromJson(obj: JsonObject): ComponentStyle {
                fun str(key: String): String? =
                    obj.get(key)?.takeIf {
                        it.isJsonPrimitive && it.asJsonPrimitive.isString
                    }?.asString
                fun bool(key: String): Boolean? =
                    obj.get(key)?.takeIf {
                        it.isJsonPrimitive && it.asJsonPrimitive.isBoolean
                    }?.asBoolean
                fun event(key: String): JsonObject? =
                    obj.get(key)?.takeIf { it.isJsonObject }?.asJsonObject?.deepCopy()
                val extra = JsonObject()
                obj.entrySet().forEach { (k, v) ->
                    if (k !in STYLE_KEYS && k !in STRUCTURAL_KEYS) extra.add(k, v)
                }
                return ComponentStyle(
                    color = str("color"),
                    bold = bool("bold"),
                    italic = bool("italic"),
                    underlined = bool("underlined"),
                    strikethrough = bool("strikethrough"),
                    obfuscated = bool("obfuscated"),
                    font = str("font"),
                    insertion = str("insertion"),
                    clickEvent = event("clickEvent"),
                    hoverEvent = event("hoverEvent"),
                    extra = extra
                )
            }
        }
    }
    
    /**
     * 副组件数据类
     */
    data class SubComponent(
        val type: SubComponentType,
        val content: String
    )
    
    /**
     * 将原始文本（带组件标记）解析为组件列表
     * 标记格式：content + 副组件 + MARKER_START + type.key + MARKER_END
     * 即类型标记是它前面那段内容的后缀，副组件写在内容之后、类型标记之前
     */
    // ---------------- 标记符转义 ----------------
    // 用户输入里的 \、_、ྈ、༴ 会先转义，解析时再还原；
    // 这样玩家输入的敏感符号不会被当成组件/副组件标记。

    private fun escapeContent(value: String): String =
        value.replace("\\", "\\\\")
            .replace("_", "\\_")
            .replace(MARKER_START.toString(), "\\" + MARKER_START)
            .replace(MARKER_END.toString(), "\\" + MARKER_END)

    private fun unescapeContent(value: String): String {
        val sb = StringBuilder(value.length)
        var i = 0
        while (i < value.length) {
            if (value[i] == '\\' && i + 1 < value.length) {
                sb.append(value[i + 1]); i += 2
            } else {
                sb.append(value[i]); i++
            }
        }
        return sb.toString()
    }

    private fun isEscaped(text: String, index: Int): Boolean {
        var count = 0
        var i = index - 1
        while (i >= 0 && text[i] == '\\') { count++; i-- }
        return count % 2 == 1
    }

    private fun indexOfUnescaped(text: String, needle: String, start: Int): Int {
        var i = start
        while (i <= text.length - needle.length) {
            if (text.startsWith(needle, i) && !isEscaped(text, i)) return i
            i++
        }
        return -1
    }

    fun parseTextComponents(text: String): List<TextComponent> {
        // 没有组件标记：原样作为一个 TEXT 组件（不能 unescape，否则玩家输入的 \ 会消失）
        if (MARKER_START !in text) {
            return if (text.isEmpty()) emptyList() else listOf(TextComponent(ComponentType.TEXT, text))
        }
        val components = mutableListOf<TextComponent>()
        var i = 0
        var componentStart = 0  // 追踪当前组件内容的开始位置
        
        while (i < text.length) {
            if (text[i] == '\\') { i += 2; continue }
            // 查找组件开始标记（转义的不算）
            if (text[i] == MARKER_START && !isEscaped(text, i)) {
                // 查找组件类型
                val typeEnd = indexOfUnescaped(text, MARKER_END.toString(), i + 1)
                
                if (typeEnd == -1) {
                    // 没有找到类型结束标记：说明这不是合法组件标记，必须保留原始反斜杠，不能 unescape
                    components.add(TextComponent(ComponentType.TEXT, text.substring(componentStart)))
                    // 必须把 componentStart 推到底：否则结尾的"处理剩余普通文本"会把同一段再加一遍
                    // （实测 @aྈselector༴abྈ -> extra 里 abྈ 出现两次）
                    componentStart = text.length
                    break
                }
                
                val typeKey = text.substring(i + 1, typeEnd)
                val type = ComponentType.values().find { it.key == typeKey }
                
                if (type == null) {
                    // 未知的组件类型，将标记作为普通文本处理
                    components.add(TextComponent(ComponentType.TEXT, unescapeContent(text.substring(componentStart, typeEnd + 1))))
                    componentStart = typeEnd + 1
                    i = typeEnd + 1
                    continue
                }
                
                // 提取组件内容（从componentStart到i的文本），再从中解析出副组件
                val componentContent = text.substring(componentStart, i)
                val component = parseSingleComponentWithContent(type, componentContent)
                    ?: TextComponent(type, unescapeContent(componentContent))
                components.add(component)
                
                // 更新位置
                componentStart = typeEnd + 1
                i = typeEnd + 1
            } else {
                i++
            }
        }
        
        // 处理剩余的普通文本
        if (componentStart < text.length) {
            val remainingText = text.substring(componentStart)
            components.add(TextComponent(ComponentType.TEXT, unescapeContent(remainingText)))
        }
        
        return components
    }
    
    /**
     * 解析单个组件（已知组件类型）
     * 副组件格式：__type.key__content__，写在主内容之后
     * 只有"类型合法 + 父组件匹配 + 以__结束"的才算有效副组件，
     * 避免把用户输入里的 __with__ 之类误认成副组件标记
     */
    private fun parseSingleComponentWithContent(type: ComponentType, content: String): TextComponent? {
        // 查找副组件
        val subComponents = mutableListOf<SubComponent>()
        var style = ComponentStyle()
        var mainContentEnd = content.length  // 主内容的结束位置（遇到第一个有效副组件时前移）
        var searchStart = 0
        
        while (searchStart < content.length) {
            // 查找副组件开始标记：__type.key__（转义的 __ 不算）
            val subComponentStart = indexOfUnescaped(content, "__", searchStart)
            if (subComponentStart == -1) break
            
            // 查找副组件类型
            val typeStart = subComponentStart + 2  // 跳过__
            val typeEnd = indexOfUnescaped(content, "__", typeStart)
            if (typeEnd == -1) break
            
            val subTypeKey = content.substring(typeStart, typeEnd)
            val contentStart = typeEnd + 2
            val contentEnd = indexOfUnescaped(content, "__", contentStart)
            if (contentEnd == -1) break
            if (subTypeKey == STYLE_MARKER_KEY) {
                if (subComponents.isEmpty() && style.isEmpty()) {
                    mainContentEnd = subComponentStart
                }
                val json = unescapeContent(content.substring(contentStart, contentEnd))
                runCatching { JsonParser.parseString(json).asJsonObject }.getOrNull()?.let {
                    style = ComponentStyle.fromJson(it)
                }
                searchStart = contentEnd + 2
                continue
            }
            // 副组件类型必须与父组件匹配：WITH只属于translate，SEPARATOR只属于selector
            val subType = SubComponentType.values().find { it.key == subTypeKey && it.parentComponent == type }
            if (subType == null) {
                // 不是有效的副组件类型，跳过
                searchStart = typeEnd + 2
                continue
            }
            
            if (subComponents.isEmpty() && style.isEmpty()) {
                // 主内容到第一个有效副组件/样式为止
                mainContentEnd = subComponentStart
            }
            val subContent = unescapeContent(content.substring(contentStart, contentEnd))
            subComponents.add(SubComponent(subType, subContent))
            
            searchStart = contentEnd + 2  // 跳过结束标记__
        }
        
        // 主内容：到第一个有效副组件为止（没有副组件时就是整个内容）
        val mainContent = unescapeContent(content.substring(0, mainContentEnd))
        
        return TextComponent(type, mainContent, subComponents, style)
    }
    
    /**
     * 将组件列表转换为标记文本
     * 格式：content + 副组件 + MARKER_START + type.key + MARKER_END
     * 副组件格式：__type.key__content__
     * 即类型标记是该组件内容的后缀
     */
    fun componentsToText(components: List<TextComponent>): String {
        return components.joinToString("") { component ->
            val subComponentText = component.subComponents.joinToString("") { sub ->
                "__${sub.type.key}__${escapeContent(sub.content)}__"
            }
            val styleText = if (component.style.isEmpty()) "" else {
                "__${STYLE_MARKER_KEY}__${escapeContent(component.style.toJsonObject().toString())}__"
            }
            "${escapeContent(component.content)}$subComponentText$styleText$MARKER_START${component.type.key}$MARKER_END"
        }
    }
    
    /**
     * 前台纯文本被增删后，按旧组件结构重新切分内容（结构保持不变）。
     * 只用于存在非 TEXT 组件的情况；截断时副组件同样按绝对位置截取。
     */
    fun remapComponentContents(
        oldComponents: List<TextComponent>,
        frontendMessage: String
    ): List<TextComponent> {
        val result = mutableListOf<TextComponent>()
        val newLength = frontendMessage.length
        var currentPos = 0

        for (oldComponent in oldComponents) {
            val componentLength =
                oldComponent.content.length + oldComponent.subComponents.sumOf { it.content.length }

            if (currentPos + componentLength <= newLength) {
                val newContent =
                    frontendMessage.substring(currentPos, currentPos + oldComponent.content.length)
                val newSubComponents = oldComponent.subComponents.mapIndexed { index, oldSub ->
                    val offset = oldComponent.content.length +
                        oldComponent.subComponents.take(index).sumOf { it.content.length }
                    val subContent = frontendMessage.substring(
                        currentPos + offset, currentPos + offset + oldSub.content.length
                    )
                    SubComponent(oldSub.type, subContent)
                }.toMutableList()

                result.add(TextComponent(oldComponent.type, newContent, newSubComponents, oldComponent.style))
                currentPos += newContent.length + newSubComponents.sumOf { it.content.length }
            } else {
                val remainingLength = newLength - currentPos
                if (remainingLength > 0) {
                    val newContent = frontendMessage.substring(
                        currentPos, currentPos + minOf(oldComponent.content.length, remainingLength)
                    )
                    val newSubComponents = mutableListOf<SubComponent>()
                    // 副组件的绝对起点 = 当前组件起点 + 旧主内容长度
                    var subOffset = currentPos + oldComponent.content.length
                    for (oldSub in oldComponent.subComponents) {
                        if (subOffset < newLength) {
                            val remainingSubLength = newLength - subOffset
                            val subContent = frontendMessage.substring(
                                subOffset, subOffset + minOf(oldSub.content.length, remainingSubLength)
                            )
                            newSubComponents.add(SubComponent(oldSub.type, subContent))
                            subOffset += oldSub.content.length
                        }
                    }

                    result.add(TextComponent(oldComponent.type, newContent, newSubComponents, oldComponent.style))
                    currentPos += newContent.length + newSubComponents.sumOf { it.content.length }
                }
            }
        }

        if (currentPos < newLength) {
            result.add(TextComponent(ComponentType.TEXT, frontendMessage.substring(currentPos)))
        }
        // 内容被删空的组件不应继续留在标记里（与 deleteComponentMarkers 的清理口径一致）
        return result.filterNot { it.content.isEmpty() && it.subComponents.isEmpty() && it.style.isEmpty() }
    }

    /** 前台文本的一处编辑（公共前后缀之外的替换区间）。 */
    data class TextEdit(val start: Int, val removedLength: Int, val insertedText: String)

    fun diffTextEdit(oldText: String, newText: String): TextEdit {
        var prefix = 0
        val maxPrefix = minOf(oldText.length, newText.length)
        while (prefix < maxPrefix && oldText[prefix] == newText[prefix]) prefix++
        var suffix = 0
        val maxSuffix = minOf(oldText.length - prefix, newText.length - prefix)
        while (suffix < maxSuffix &&
            oldText[oldText.length - 1 - suffix] == newText[newText.length - 1 - suffix]
        ) suffix++
        val removed = oldText.length - prefix - suffix
        val inserted = newText.substring(prefix, newText.length - suffix)
        return TextEdit(prefix, removed, inserted)
    }

    /**
     * 按"这次实际改了哪一段"来重切内容：
     * - 单点插入落在某个内容段内/边界时，插到该段（边界优先归前一段）；
     * - 替换/删除完全落在同一段内时，只改这一段。
     * 跨段编辑返回 null，由调用方回退到长度重切。
     */
    fun remapComponentContentsForEdit(
        oldComponents: List<TextComponent>,
        oldPlainText: String,
        newPlainText: String
    ): List<TextComponent>? {
        if (oldComponents.isEmpty()) return null
        val expected = oldComponents.joinToString("") { c ->
            c.content + c.subComponents.joinToString("") { it.content }
        }
        if (expected != oldPlainText) return null

        data class Seg(val compIndex: Int, val subIndex: Int, val start: Int, val end: Int)

        val segments = mutableListOf<Seg>()
        var pos = 0
        oldComponents.forEachIndexed { ci, c ->
            val mainEnd = pos + c.content.length
            segments.add(Seg(ci, -1, pos, mainEnd))
            pos = mainEnd
            c.subComponents.forEachIndexed { si, sub ->
                val end = pos + sub.content.length
                segments.add(Seg(ci, si, pos, end))
                pos = end
            }
        }

        val edit = diffTextEdit(oldPlainText, newPlainText)
        // 在开头插入文本且第一个组件不是 TEXT（如 translate/selector）：新建 TEXT 放在前面，
        // 不能把字符写进 translation key 或选择器内容里。
        if (edit.removedLength == 0 && edit.start == 0 && edit.insertedText.isNotEmpty() &&
            oldComponents.first().type != ComponentType.TEXT
        ) {
            return listOf(TextComponent(ComponentType.TEXT, edit.insertedText)) + oldComponents
        }
        val seg: Seg = if (edit.removedLength == 0) {
            val insertAt = edit.start
            segments.lastOrNull { it.start < insertAt && insertAt <= it.end }
                ?: segments.firstOrNull { insertAt >= it.start && insertAt <= it.end }
                ?: return null
        } else {
            val end = edit.start + edit.removedLength
            segments.firstOrNull { edit.start >= it.start && end <= it.end } ?: return null
        }

        fun applyToText(old: String, segStart: Int): String {
            val rel = edit.start - segStart
            return old.substring(0, rel) + edit.insertedText + old.substring(rel + edit.removedLength)
        }

        val updated = oldComponents.toMutableList()
        val c = updated[seg.compIndex]
        if (seg.subIndex < 0) {
            updated[seg.compIndex] = c.copy(content = applyToText(c.content, seg.start))
        } else {
            val subs = c.subComponents.toMutableList()
            val oldSub = subs[seg.subIndex]
            subs[seg.subIndex] = SubComponent(oldSub.type, applyToText(oldSub.content, seg.start))
            updated[seg.compIndex] = c.copy(subComponents = subs)
        }
        // 删除后变空的组件直接移除，避免留下空 translate/score/selector
        return updated.filterNot { it.content.isEmpty() && it.subComponents.isEmpty() && it.style.isEmpty() }
    }

    /**
     * 在"纯文本位置"插入一个完整组件；如果位置落在 TEXT 组件内部，会把它拆成前后两段。
     * 位置按 content + 子组件内容的长度计算（标记符不参与）。
     */
    fun insertComponentAt(originalText: String, insertPosition: Int, component: TextComponent): String {
        val components = parseTextComponents(originalText).toMutableList()
        if (components.isEmpty()) return componentToText(component)
        var pos = 0
        for (i in components.indices) {
            val c = components[i]
            if (c.type == ComponentType.TRANSLATE && c.content == SIMPLE_TRANSLATE_KEY) continue
            val len = c.content.length + c.subComponents.sumOf { it.content.length }
            if (insertPosition in pos..(pos + len)) {
                val offset = insertPosition - pos
                if (c.type == ComponentType.TEXT && component.type == ComponentType.TEXT &&
                    c.style == component.style &&
                    offset in 0..c.content.length
                ) {
                    // TEXT 插 TEXT：合并，避免每敲一个字就多一个组件
                    components[i] = c.copy(
                        content = c.content.substring(0, offset) + component.content + c.content.substring(offset)
                    )
                } else if (c.type == ComponentType.TEXT && offset in 0..c.content.length) {
                    val before = c.content.substring(0, offset)
                    val after = c.content.substring(offset)
                    val repl = mutableListOf<TextComponent>()
                    if (before.isNotEmpty()) repl.add(TextComponent(ComponentType.TEXT, before, style = c.style))
                    repl.add(component)
                    if (after.isNotEmpty()) repl.add(TextComponent(ComponentType.TEXT, after, style = c.style))
                    components.removeAt(i)
                    components.addAll(i, repl)
                } else if (offset == 0) {
                    // 光标在该组件起点：插在它前面
                    components.add(i, component)
                } else {
                    components.add(i + 1, component)
                }
                return componentsToText(components)
            }
            pos += len
        }
        components.add(component)
        return componentsToText(components)
    }

    /**
     * 将单个组件转换为标记文本
     */
    fun componentToText(component: TextComponent): String {
        return componentsToText(listOf(component))
    }

    /**
     * 光标所在位置的 translate 组件下标（没有返回 null）。
     * 位置按 content + 子组件内容长度计算；区间含两端，光标停在 translate 末尾也能命中。
     */
    fun findTranslateIndexAt(components: List<TextComponent>, position: Int): Int? {
        if (position < 0) return null
        var pos = 0
        for ((index, component) in components.withIndex()) {
            if (component.type == ComponentType.TRANSLATE &&
                component.content == SIMPLE_TRANSLATE_KEY
            ) continue
            val len = component.content.length + component.subComponents.sumOf { it.content.length }
            if (component.type == ComponentType.TRANSLATE && position in pos..(pos + len)) {
                return index
            }
            pos += len
        }
        return null
    }

    /**
     * 把构造器的结果写回标记文本：
     * - 光标命中 translate -> 替换键、fallback 与 with；
     * - 没有 translate -> 在光标处新建（复用 [insertComponentAt] 的拆分规则）。
     *
     * [argsJson] 会先规范成紧凑 JSON 数组；空数组表示不写 with 子组件。
     */
    fun applyTranslateWithAt(
        markers: String,
        targetPosition: Int,
        key: String,
        fallback: String,
        argsJson: String,
        fallbackPresent: Boolean = fallback.isNotEmpty()
    ): String {
        require(key.isNotBlank()) { "translate key is blank" }
        val normalized = WithArgCodec.normalizeArgsJson(argsJson)
        val hasArgs = normalized != "[]"
        val components = parseTextComponents(markers).toMutableList()
        val index = findTranslateIndexAt(components, targetPosition)

        if (index == null) {
            return insertComponentAt(
                markers,
                targetPosition,
                buildTranslateComponent(key, fallback, fallbackPresent, normalized.takeIf { hasArgs })
            )
        }

        components[index] = components[index].copy(
            content = key,
            subComponents = buildTranslateSubComponents(fallback, fallbackPresent, normalized.takeIf { hasArgs })
        )
        return componentsToText(components)
    }

    /** 按 TranslateN 序号（只数普通 translate）精确写回，避免光标边界命中前一个 translate。 */
    fun applyTranslateWithAtOrdinal(
        markers: String,
        ordinal: Int,
        key: String,
        fallback: String,
        argsJson: String,
        fallbackPresent: Boolean = fallback.isNotEmpty()
    ): String? {
        require(key.isNotBlank()) { "translate key is blank" }
        val normalized = WithArgCodec.normalizeArgsJson(argsJson)
        val hasArgs = normalized != "[]"
        val components = parseTextComponents(markers).toMutableList()
        val index = components.withIndex()
            .filter {
                it.value.type == ComponentType.TRANSLATE &&
                    it.value.content != SIMPLE_TRANSLATE_KEY
            }
            .getOrNull(ordinal - 1)?.index ?: return null
        components[index] = components[index].copy(
            content = key,
            subComponents = buildTranslateSubComponents(
                fallback, fallbackPresent, normalized.takeIf { hasArgs }
            )
        )
        return componentsToText(components)
    }

    private fun buildTranslateComponent(
        key: String,
        fallback: String,
        fallbackPresent: Boolean,
        argsJson: String?
    ): TextComponent = TextComponent(
        ComponentType.TRANSLATE,
        key,
        buildTranslateSubComponents(fallback, fallbackPresent, argsJson)
    )

    private fun buildTranslateSubComponents(
        fallback: String,
        fallbackPresent: Boolean,
        argsJson: String?
    ): MutableList<SubComponent> {
        val subs = mutableListOf<SubComponent>()
        if (fallbackPresent) subs.add(SubComponent(SubComponentType.FALLBACK, fallback))
        if (argsJson != null) subs.add(SubComponent(SubComponentType.WITH_JSON, argsJson))
        return subs
    }
    
    /** TEXT 组件的 § 样式解析：复用纯文本转换器，得到可合并的 JSON 对象。 */
    /** 基岩 with JSON 里的 text 仍用 §；转 Java 时把 § 展开成字段，其他组件递归。 */
    private fun normalizeWithJsonForJava(
        el: JsonElement,
        mNHandling: String,
        mnCFEnabled: Boolean,
        context: Context?,
        warnings: MutableList<String>?,
        separatorAsTextComponent: Boolean,
        nbtSyntax: VersionDiff.NbtSyntax,
        bedrockColorToRgb: Boolean,
        target: com.tellraw.app.model.VersionSpec?
    ): JsonElement {
        return when {
            el.isJsonArray -> JsonArray().apply {
                el.asJsonArray.forEach {
                    add(normalizeWithJsonForJava(
                        it, mNHandling, mnCFEnabled, context, warnings,
                        separatorAsTextComponent, nbtSyntax, bedrockColorToRgb, target
                    ))
                }
            }
            el.isJsonObject -> {
                val o = el.asJsonObject
                val out = o.deepCopy()
                if (o.has("object") && target?.edition == com.tellraw.app.model.VersionSpec.Edition.JAVA &&
                    !com.tellraw.app.model.FeatureGate.isAvailable(
                        com.tellraw.app.model.FeatureGate.Feature.OBJECT_TEXT, target
                    )
                ) {
                    warnings?.add("嵌套 object 文本组件需要 Java 26.1+；目标版本输出可能无效")
                }
                val translateEl = o.get("translate")
                if (translateEl != null && translateEl.isJsonPrimitive &&
                    translateEl.asString != SIMPLE_TRANSLATE_KEY
                ) {
                    out.addProperty("translate", convertTranslateKeyToJava(translateEl.asString))
                }
                val fallbackEl = o.get("fallback")
                if (fallbackEl != null && fallbackEl.isJsonPrimitive) {
                    out.addProperty("fallback", convertTranslateKeyToJava(fallbackEl.asString))
                }
                if (o.has("with")) {
                    val withEl = o.get("with")
                    val rawtext = withEl?.takeIf { it.isJsonObject }
                        ?.asJsonObject?.get("rawtext")?.takeIf { it.isJsonArray }
                    val normalizedWith = if (rawtext != null) {
                        warnings?.add("嵌套 translate 的 with.rawtext 已展开为 Java with 数组；条件显示语义在 Java 下可能不同")
                        normalizeWithJsonForJava(
                            rawtext, mNHandling, mnCFEnabled, context, warnings,
                            separatorAsTextComponent, nbtSyntax, bedrockColorToRgb, target
                        )
                    } else {
                        normalizeWithJsonForJava(
                            withEl, mNHandling, mnCFEnabled, context, warnings,
                            separatorAsTextComponent, nbtSyntax, bedrockColorToRgb, target
                        )
                    }
                    if (normalizedWith.isJsonArray && normalizedWith.asJsonArray.size() == 0) {
                        out.remove("with")
                    } else {
                        out.add("with", normalizedWith)
                    }
                }
                o.get("extra")?.let {
                    out.add("extra", normalizeWithJsonForJava(
                        it, mNHandling, mnCFEnabled, context, warnings,
                        separatorAsTextComponent, nbtSyntax, bedrockColorToRgb, target
                    ))
                }
                if (!JavaColorCompat.supportsHex(target)) {
                    val colorEl = o.get("color")
                    if (colorEl != null && colorEl.isJsonPrimitive && colorEl.asString.startsWith("#")) {
                        out.addProperty(
                            "color",
                            JavaColorCompat.sanitizeForJava(colorEl.asString, target, warnings) ?: colorEl.asString
                        )
                    }
                }
                val textEl = o.get("text")
                if (textEl != null && textEl.isJsonPrimitive && '§' in textEl.asString) {
                    val converted = runCatching {
                        com.google.gson.Gson().fromJson(
                            TextFormatter.convertToJavaJson(
                                textEl.asString, mNHandling, mnCFEnabled, context, warnings,
                                separatorAsTextComponent, nbtSyntax, bedrockColorToRgb, target,
                                parseMarkers = false
                            ),
                            JsonObject::class.java
                        )
                    }.getOrNull()
                    if (converted != null) {
                        val normalizedExtra = out.remove("extra")?.takeIf { it.isJsonArray }
                        converted.entrySet().forEach { (k, v) ->
                            when (k) {
                                "extra" -> {
                                    val merged = JsonArray()
                                    v.takeIf { it.isJsonArray }?.asJsonArray?.forEach { merged.add(it) }
                                    normalizedExtra?.asJsonArray?.forEach { merged.add(it) }
                                    if (merged.size() > 0) out.add("extra", merged)
                                }
                                "text" -> out.add("text", v)
                                else -> out.add(k, v)
                            }
                        }
                        if (normalizedExtra != null && !out.has("extra")) out.add("extra", normalizedExtra)
                    }
                }
                out
            }
            el.isJsonPrimitive && el.asJsonPrimitive.isString && '§' in el.asString -> {
                runCatching {
                    com.google.gson.Gson().fromJson(
                        TextFormatter.convertToJavaJson(
                            el.asString, mNHandling, mnCFEnabled, context, warnings,
                            separatorAsTextComponent, nbtSyntax, bedrockColorToRgb, target,
                            parseMarkers = false
                        ),
                        JsonElement::class.java
                    )
                }.getOrElse { el.deepCopy() }
            }
            else -> el.deepCopy()
        }
    }
    private fun filterJsonSelectors(
        el: JsonElement,
        type: SelectorType,
        context: Context?,
        nbtSyntax: VersionDiff.NbtSyntax,
        target: com.tellraw.app.model.VersionSpec?,
        warnings: MutableList<String>?
    ): JsonElement {
        if (context == null) return el.deepCopy()
        return when {
            el.isJsonArray -> JsonArray().apply {
                el.asJsonArray.forEach {
                    add(filterJsonSelectors(it, type, context, nbtSyntax, target, warnings))
                }
            }
            el.isJsonObject -> JsonObject().apply {
                el.asJsonObject.entrySet().forEach { (k, v) ->
                    if (k == "selector" && v.isJsonPrimitive && v.asJsonPrimitive.isString) {
                        val (filtered, _, reminders) = SelectorConverter.filterSelectorParameters(
                            v.asString, type, context, nbtSyntax, target
                        )
                        warnings?.addAll(reminders)
                        addProperty(k, filtered)
                    } else {
                        add(k, filterJsonSelectors(v, type, context, nbtSyntax, target, warnings))
                    }
                }
            }
            else -> el.deepCopy()
        }
    }

    /** 目标版本只能 say 时的最佳努力扁平化：尽量保留文字/translate 参数，不假装能解析 selector/score。 */
    fun flattenToPlainText(components: List<TextComponent>): String {
        fun draftText(draft: WithArgDraft): String = when (draft) {
            is WithArgDraft.Text -> draft.text
            is WithArgDraft.Translate -> {
                val args = draft.args.map(::draftText)
                TranslatePreview.render(draft.key, args)
            }
            is WithArgDraft.Selector -> draft.selector
            is WithArgDraft.Score -> "${draft.name}:${draft.objective}"
            is WithArgDraft.Keybind -> draft.keybind
            is WithArgDraft.Nbt -> draft.path
            is WithArgDraft.Raw -> draft.element.takeIf { it.isJsonPrimitive }?.asString ?: draft.element.toString()
        }
        fun componentText(c: TextComponent): String = when (c.type) {
            ComponentType.TEXT -> c.content
            ComponentType.TRANSLATE -> {
                val sub = c.subComponents.firstOrNull {
                    it.type == SubComponentType.WITH_JSON || it.type == SubComponentType.WITH
                }
                val args = if (sub == null || sub.content.isBlank()) emptyList() else {
                    if (sub.type == SubComponentType.WITH_JSON) {
                        runCatching { WithArgCodec.parseArgs(sub.content).map(::draftText) }.getOrDefault(emptyList())
                    } else {
                        parseTranslateWithContent(sub.content).map { it }
                    }
                }
                TranslatePreview.render(c.content, args)
            }
            ComponentType.SELECTOR -> c.content
            ComponentType.SCORE -> parseScoreContent(c.content).joinToString(",") { "${it.first}:${it.second}" }
            ComponentType.KEYBIND -> c.content
            ComponentType.NBT -> parseNbtContent(c.content)?.get("path")?.asString ?: c.content
            ComponentType.OBJECT -> parseObjectContent(c.content)?.let { o ->
                val type = o.get("object")?.takeIf { it.isJsonPrimitive }?.asString ?: "object"
                if (type.endsWith("atlas")) "sprite:" + (o.get("sprite")?.takeIf { it.isJsonPrimitive }?.asString ?: "?")
                else if (type.endsWith("player")) "[player]"
                else "[object]"
            } ?: "[object]"
        }
        return components.joinToString("") { componentText(it) }
    }

    private fun plainTextComponentMap(
        content: String,
        mNHandling: String,
        mnCFEnabled: Boolean,
        context: Context?,
        warnings: MutableList<String>?,
        separatorAsTextComponent: Boolean,
        nbtSyntax: VersionDiff.NbtSyntax,
        bedrockColorToRgb: Boolean,
        target: com.tellraw.app.model.VersionSpec?
    ): Map<String, Any?> {
        val json = TextFormatter.convertToJavaJson(
            content, mNHandling, mnCFEnabled, context, warnings,
            separatorAsTextComponent, nbtSyntax, bedrockColorToRgb, target,
            parseMarkers = false
        )
        @Suppress("UNCHECKED_CAST")
        val map = com.google.gson.Gson().fromJson(json, Map::class.java) as? Map<String, Any?>
        return map ?: mapOf("text" to content)
    }

    /**
     * 将组件内容中的§代码转换为Java版JSON属性
     */
    private fun processSectionCodesToJson(content: String, mNHandling: String, mnCFEnabled: Boolean, bedrockColorToRgb: Boolean = true): Map<String, Any> {
        val result = mutableMapOf<String, Any>()
        val tokens = tokenizeText(content, bedrockColorToRgb)
        
        for (token in tokens) {
            val (tokenType, tokenValue) = token
            
            when (tokenType) {
                "color" -> {
                    // 基岩独有颜色（§g..§v）-> 精确 RGB
                    if (bedrockColorToRgb && tokenValue.length == 1 && tokenValue[0] in VersionDiff.BEDROCK_ONLY_COLOR_RGB) {
                        result["color"] = VersionDiff.BEDROCK_ONLY_COLOR_RGB.getValue(tokenValue[0])
                    } else if (tokenValue in JAVA_COLORS) {
                        result["color"] = JAVA_COLORS[tokenValue]!!
                    }
                }
                "format" -> {
                    when (tokenValue) {
                        "k" -> result["obfuscated"] = true
                        "l" -> result["bold"] = true
                        "m" -> {
                            if (mNHandling == "font") {
                                result["strikethrough"] = true
                            } else {
                                result["color"] = if (bedrockColorToRgb) VersionDiff.BEDROCK_MN_COLOR_RGB.getValue('m') else "dark_red"
                            }
                        }
                        "n" -> {
                            if (mNHandling == "font") {
                                result["underlined"] = true
                            } else {
                                result["color"] = if (bedrockColorToRgb) VersionDiff.BEDROCK_MN_COLOR_RGB.getValue('n') else "red"
                            }
                        }
                        "o" -> result["italic"] = true
                        "r" -> {
                            // 重置当前样式
                            result.clear()
                        }
                    }
                }
            }
        }
        
        return result
    }
    
    /**
     * 将组件内容中的§代码转换为基岩版文本
     */
    private fun processSectionCodesToBedrock(content: String, mNHandling: String, mnCFEnabled: Boolean): String {
        var processedText = content
        if (mnCFEnabled) {
            // 与纯文本路径一致：_c/_f 模式下移除普通 §m/§n，只保留显式选择后的颜色码。
            processedText = processedText.replace(Regex("§m(?!_)"), "")
            processedText = processedText.replace(Regex("§n(?!_)"), "")
        }
        processedText = processedText.replace("§m_f", "§m").replace("§m_c", "§m")
        processedText = processedText.replace("§n_f", "§n").replace("§n_c", "§n")
        return processedText
    }
    
    /**
     * 简单的文本分词（提取颜色和格式代码）
     */
    private fun tokenizeText(text: String, bedrockColorToRgb: Boolean = true): List<Pair<String, String>> {
        val tokens = mutableListOf<Pair<String, String>>()
        // bedrockColorToRgb 时把基岩独有颜色码（§g..§v）也当"颜色"对待，供后面写精确 RGB；
        // 否则维持原样（当普通文本）。
        val knownColorCodes = setOf("0", "1", "2", "3", "4", "5", "6", "7", "8", "9", "a", "b", "c", "d", "e", "f") +
            if (bedrockColorToRgb) VersionDiff.BEDROCK_ONLY_COLOR_RGB.keys.map { it.toString() } else emptyList()
        val knownFormatCodes = setOf("k", "l", "m", "n", "o", "r")
        
        var i = 0
        var currentType = "text"
        var currentValue = StringBuilder()
        
        while (i < text.length) {
            if (i + 1 < text.length && text[i] == '§') {
                // 保存之前的文本
                if (currentValue.isNotEmpty()) {
                    tokens.add(Pair(currentType, currentValue.toString()))
                    currentValue.clear()
                }
                
                // 处理颜色或格式代码
                val code = text.substring(i + 1, i + 2)
                if (code in knownColorCodes) {
                    currentType = "color"
                    currentValue.append(code)
                } else if (code in knownFormatCodes) {
                    currentType = "format"
                    currentValue.append(code)
                } else {
                    // 未知代码，作为普通文本
                    currentType = "text"
                    currentValue.append(text[i])
                    currentValue.append(code)
                }
                
                i += 2
            } else {
                // 普通文本
                if (currentType == "text") {
                    currentValue.append(text[i])
                } else {
                    // 保存之前的代码
                    if (currentValue.isNotEmpty()) {
                        tokens.add(Pair(currentType, currentValue.toString()))
                        currentValue.clear()
                    }
                    currentType = "text"
                    currentValue.append(text[i])
                }
                i++
            }
        }
        
        // 保存最后一个token
        if (currentValue.isNotEmpty()) {
            tokens.add(Pair(currentType, currentValue.toString()))
        }
        
        return tokens
    }
    
    /**
     * Java版颜色代码映射
     */
    private val JAVA_COLORS = mapOf(
        "0" to "black",
        "1" to "dark_blue",
        "2" to "dark_green",
        "3" to "dark_aqua",
        "4" to "dark_red",
        "5" to "dark_purple",
        "6" to "gold",
        "7" to "gray",
        "8" to "dark_gray",
        "9" to "blue",
        "a" to "green",
        "b" to "aqua",
        "c" to "red",
        "d" to "light_purple",
        "e" to "yellow",
        "f" to "white"
    )

    private val JAVA_COLOR_NAME_TO_CODE: Map<String, Char> =
        JAVA_COLORS.entries.associate { (code, name) -> name to code[0] }

    /** 取某个 Simpler token 里保存的参数表 JSON；position 使用可见文本坐标（token 本身长度为 0）。 */
    fun simpleBlockJsonAt(text: String, position: Int): String? {
        val components = parseTextComponents(text)
        var pos = 0
        for (component in components) {
            if (component.type == ComponentType.TRANSLATE &&
                component.content == SIMPLE_TRANSLATE_KEY
            ) {
                if (position == pos) {
                    return component.subComponents
                        .firstOrNull { it.type == SubComponentType.WITH_JSON }?.content
                }
                continue
            }
            val len = component.content.length +
                component.subComponents.sumOf { it.content.length }
            pos += len
        }
        return null
    }

    /** 从正常消息中移除 Simpler translate 保留组件（它由主生成单独展开）。 */
    fun removeSimpleTranslateBlocks(text: String): String {
        // 不能直接查 SIMPLE_TRANSLATE_KEY：componentsToText 会把 "_" 转义成 "\_"
        if (MARKER_START !in text) return text
        val components = parseTextComponents(text)
        val kept = components.filterNot {
            it.type == ComponentType.TRANSLATE && it.content == SIMPLE_TRANSLATE_KEY
        }
        return if (kept.size == components.size) text else componentsToText(kept)
    }

    /** 消息里每个顶层组件在纯文本中的位置；Translate 额外带 1 基序号。 */
    data class ComponentToken(
        val type: ComponentType,
        val ordinal: Int,
        val start: Int,
        val end: Int,
        val content: String = ""
    )

    fun componentTokens(text: String): List<ComponentToken> {
        val components = parseTextComponents(text)
        val out = mutableListOf<ComponentToken>()
        var pos = 0
        var translateOrdinal = 0
        for (component in components) {
            if (component.type == ComponentType.TRANSLATE &&
                component.content == SIMPLE_TRANSLATE_KEY
            ) {
                // Simpler token 不占可见长度，也不影响普通 TranslateN 的序号
                out.add(ComponentToken(component.type, 0, pos, pos, component.content))
                continue
            }
            val len = component.content.length +
                component.subComponents.sumOf { it.content.length }
            if (component.type == ComponentType.TRANSLATE) {
                translateOrdinal++
                out.add(ComponentToken(component.type, translateOrdinal, pos, pos + len, component.content))
            }
            pos += len
        }
        return out
    }

    /**
     * 获取指定位置的文本组件类型
     * position 是去掉标记后的纯文本下标，与输入框里的光标位置一致
     */
    fun getComponentTypeAtPosition(text: String, position: Int): ComponentType? {
        if (position < 0) return null
        
        val components = parseTextComponents(text)
        var currentPos = 0
        
        for (component in components) {
            // Simpler token 不可见，不参与光标位置映射。
            if (component.type == ComponentType.TRANSLATE &&
                component.content == SIMPLE_TRANSLATE_KEY
            ) continue
            // 计算组件内容长度（不包括标记）
            val contentLength = component.content.length + 
                                component.subComponents.sumOf { it.content.length }
            
            if (position >= currentPos && position < currentPos + contentLength) {
                return component.type
            }
            
            currentPos += contentLength
        }
        
        return null
    }
    
    /**
     * 获取指定位置的文本组件内容
     * position 是去掉标记后的纯文本下标，与输入框里的光标位置一致
     * @return 组件的完整内容字符串（包括副组件内容）
     */
    fun getComponentContentAtPosition(text: String, position: Int): String? {
        if (position < 0) return null
        
        val components = parseTextComponents(text)
        var currentPos = 0
        
        for (component in components) {
            if (component.type == ComponentType.TRANSLATE &&
                component.content == SIMPLE_TRANSLATE_KEY
            ) continue
            // 计算组件内容长度（不包括标记）
            val contentLength = component.content.length + 
                                component.subComponents.sumOf { it.content.length }
            
            if (position >= currentPos && position < currentPos + contentLength) {
                // 返回组件的完整内容（包括副组件）
                return buildString {
                    append(component.content)
                    component.subComponents.forEach { sub ->
                        append(sub.content)
                    }
                }
            }
            
            currentPos += contentLength
        }
        
        return null
    }
    
    /**
     * 在指定位置插入文本，根据当前组件状态应用组件标记
     * 实现逻辑：新文本会"汇入"到光标位置的组件中，直到遇到下一个组件标记
     */
    fun insertTextWithComponent(
        originalText: String,
        insertPosition: Int,
        textToInsert: String,
        currentComponent: ComponentType?
    ): String {
        if (textToInsert.isEmpty()) return originalText
        
        // 没有选中组件 / 选中 TEXT：插入一个 TEXT 组件（内部会转义敏感符号）
        if (currentComponent == null || currentComponent == ComponentType.TEXT) {
            return insertComponentAt(
                originalText, insertPosition, TextComponent(ComponentType.TEXT, textToInsert)
            )
        }
        
        // 解析原始文本
        val components = parseTextComponents(originalText)
        
        // 如果没有组件，创建新组件
        if (components.isEmpty()) {
            return componentToText(TextComponent(currentComponent, textToInsert))
        }
        
        // 找到光标位置所在的组件
        var currentPos = 0
        var targetComponentIndex = -1
        var offsetInTargetComponent = 0
        
        for (i in components.indices) {
            val component = components[i]
            if (component.type == ComponentType.TRANSLATE &&
                component.content == SIMPLE_TRANSLATE_KEY
            ) continue
            val componentTextLength = component.content.length + 
                                       component.subComponents.sumOf { it.content.length }
            
            if (insertPosition >= currentPos && insertPosition < currentPos + componentTextLength) {
                targetComponentIndex = i
                offsetInTargetComponent = insertPosition - currentPos
                break
            }
            
            currentPos += componentTextLength
        }
        
        // 如果光标在所有组件之后，检查是否可以与最后一个组件合并
        if (targetComponentIndex == -1) {
            val lastComponent = components.lastOrNull()
            if (lastComponent != null && lastComponent.type == currentComponent &&
                lastComponent.subComponents.isEmpty() &&
                !(lastComponent.type == ComponentType.TRANSLATE && lastComponent.content == SIMPLE_TRANSLATE_KEY)
            ) {
                // 与最后一个组件合并
                val mergedContent = lastComponent.content + textToInsert
                val mergedComponent = TextComponent(
                    currentComponent, mergedContent, lastComponent.subComponents, lastComponent.style
                )
                val result = StringBuilder()
                for (i in 0 until components.size - 1) {
                    result.append(componentToText(components[i]))
                }
                result.append(componentToText(mergedComponent))
                return result.toString()
            } else {
                // 创建新组件
                val result = StringBuilder()
                components.forEach { result.append(componentToText(it)) }
                result.append(componentToText(TextComponent(currentComponent, textToInsert)))
                return result.toString()
            }
        }
        
        // 光标在某个组件内
        val targetComponent = components[targetComponentIndex]
        
        // 如果目标组件类型与当前选中组件类型相同，直接合并内容
        if (targetComponent.type == currentComponent) {
            val mainLen = targetComponent.content.length
            val replacement: TextComponent
            if (offsetInTargetComponent <= mainLen) {
                val newContent = targetComponent.content.substring(0, offsetInTargetComponent) +
                    textToInsert +
                    targetComponent.content.substring(offsetInTargetComponent)
                replacement = targetComponent.copy(content = newContent)
            } else {
                // 光标落在副组件内容里：插入到对应的副组件，而不是按主内容长度截 substring（会越界崩溃）
                val subs = targetComponent.subComponents.toMutableList()
                var remaining = offsetInTargetComponent - mainLen
                var inserted = false
                for (i in subs.indices) {
                    if (remaining <= subs[i].content.length) {
                        val c = subs[i].content
                        subs[i] = SubComponent(
                            subs[i].type,
                            c.substring(0, remaining) + textToInsert + c.substring(remaining)
                        )
                        inserted = true
                        break
                    }
                    remaining -= subs[i].content.length
                }
                replacement = if (inserted) {
                    targetComponent.copy(subComponents = subs)
                } else {
                    // 兜底：追加到最后一个副组件（或主内容）末尾
                    if (subs.isNotEmpty()) {
                        val last = subs.last()
                        subs[subs.lastIndex] = SubComponent(last.type, last.content + textToInsert)
                        targetComponent.copy(subComponents = subs)
                    } else {
                        targetComponent.copy(content = targetComponent.content + textToInsert)
                    }
                }
            }
            
            val result = StringBuilder()
            for (i in 0 until targetComponentIndex) {
                result.append(componentToText(components[i]))
            }
            result.append(componentToText(replacement))
            for (i in targetComponentIndex + 1 until components.size) {
                result.append(componentToText(components[i]))
            }
            return result.toString()
        }
        
        // 类型不同或有副组件，使用原有逻辑
        val result = StringBuilder()
        
        // 添加前面的组件
        for (i in 0 until targetComponentIndex) {
            result.append(componentToText(components[i]))
        }
        
        // 检查是否在组件内容范围内
        if (offsetInTargetComponent < targetComponent.content.length) {
            // 在主组件内容内插入
            val newContent = targetComponent.content.substring(0, offsetInTargetComponent) + 
                           textToInsert + 
                           targetComponent.content.substring(offsetInTargetComponent)
            result.append(componentToText(
                TextComponent(targetComponent.type, newContent, targetComponent.subComponents, targetComponent.style)
            ))
        } else {
            // 在副组件内或之后，需要计算在哪个副组件中
            var remainingOffset = offsetInTargetComponent - targetComponent.content.length
            val updatedSubComponents = targetComponent.subComponents.toMutableList()
            var insertedInSub = false
            
            for (i in updatedSubComponents.indices) {
                if (remainingOffset < updatedSubComponents[i].content.length) {
                    // 在该副组件内插入
                    val newSubContent = updatedSubComponents[i].content.substring(0, remainingOffset) + 
                                       textToInsert + 
                                       updatedSubComponents[i].content.substring(remainingOffset)
                    updatedSubComponents[i] = SubComponent(
                        updatedSubComponents[i].type,
                        newSubContent
                    )
                    insertedInSub = true
                    break
                }
                remainingOffset -= updatedSubComponents[i].content.length
            }
            
            if (!insertedInSub) {
                // 在所有副组件之后，添加到主组件内容末尾
                val newContent = targetComponent.content + textToInsert
                result.append(componentToText(
                    TextComponent(targetComponent.type, newContent, targetComponent.subComponents, targetComponent.style)
                ))
            } else {
                result.append(componentToText(
                    TextComponent(targetComponent.type, targetComponent.content, updatedSubComponents, targetComponent.style)
                ))
            }
        }
        
        // 添加后面的组件
        for (i in targetComponentIndex + 1 until components.size) {
            result.append(componentToText(components[i]))
        }
        
        return result.toString()
    }
    

    private data class SlotUsage(val positionalMax: Int = 0, val sequential: Int = 0) {
        val needed: Int get() = maxOf(positionalMax, sequential)
    }

    /**
     * 基岩 rawtext 自定义模板用 %%s / %%N，Java 用 %s / %N$s。
     * 只改槽位写法，不改 %% 字面转义；真实语言键不含占位符，保持原样。
     */
    fun convertTranslateKeyToJava(key: String): String {
        if ('%' !in key) return key
        val sb = StringBuilder()
        var i = 0
        while (i < key.length) {
            val c = key[i]
            if (c == '%' && i + 1 < key.length && key[i + 1] == '%') {
                val j = i + 2
                if (j < key.length && key[j].isDigit()) {
                    var k = j
                    while (k < key.length && key[k].isDigit()) k++
                    val digits = key.substring(j, k)
                    if (digits.all { it == '0' }) {
                        // 基岩 %%0 是字面 %0，不是 Java 的第 0 个槽位
                        sb.append('%').append(digits)
                    } else {
                        sb.append('%').append(digits).append("\$s")
                    }
                    i = k
                    continue
                }
                if (j < key.length && key[j] == 's') {
                    sb.append("%s")
                    i = j + 1
                    continue
                }
                sb.append("%%")
                i += 2
                continue
            }
            sb.append(c)
            i++
        }
        return sb.toString()
    }

    fun convertTranslateKeyToBedrock(key: String): String {
        if ('%' !in key) return key
        val sb = StringBuilder()
        var i = 0
        while (i < key.length) {
            val c = key[i]
            if (c == '%') {
                if (i + 1 < key.length && key[i + 1] == '%') {
                    sb.append("%%")
                    i += 2
                    continue
                }
                var j = i + 1
                if (j < key.length && key[j].isDigit()) {
                    val start = j
                    while (j < key.length && key[j].isDigit()) j++
                    if (j + 1 < key.length && key[j] == '\$' && key[j + 1] == 's') {
                        sb.append("%%").append(key, start, j)
                        i = j + 2
                        continue
                    }
                }
                if (i + 1 < key.length && key[i + 1] == 's') {
                    sb.append("%%s")
                    i += 2
                    continue
                }
                sb.append('%')
                i++
                continue
            }
            sb.append(c)
            i++
        }
        return sb.toString()
    }

    private fun javaSlotUsage(key: String): SlotUsage {
        var posMax = 0
        var seq = 0
        var i = 0
        while (i < key.length) {
            if (key[i] != '%') { i++; continue }
            if (i + 1 < key.length && key[i + 1] == '%') { i += 2; continue }
            var j = i + 1
            var num = 0
            var hasNum = false
            while (j < key.length && key[j].isDigit()) {
                hasNum = true
                num = num * 10 + (key[j] - '0')
                j++
            }
            var positional = false
            if (j < key.length && key[j] == '\$') { positional = true; j++ }
            if (j < key.length && key[j] == 's') {
                if (hasNum || positional) posMax = maxOf(posMax, if (hasNum) num else 1)
                else seq++
                i = j + 1
            } else {
                i++
            }
        }
        return SlotUsage(posMax, seq)
    }

    private fun bedrockSlotUsage(key: String): SlotUsage {
        var posMax = 0
        var seq = 0
        var i = 0
        while (i < key.length) {
            if (key[i] != '%') { i++; continue }
            if (i + 1 >= key.length || key[i + 1] != '%') { i++; continue }
            val j0 = i + 2
            if (j0 < key.length && key[j0] == 's') {
                seq++
                i = j0 + 1
                continue
            }
            var j = j0
            var num = 0
            var hasNum = false
            while (j < key.length && key[j].isDigit()) {
                hasNum = true
                num = num * 10 + (key[j] - '0')
                j++
            }
            if (hasNum) {
                if (num >= 1) posMax = maxOf(posMax, num)
                i = j
            } else {
                i += 2
            }
        }
        return SlotUsage(posMax, seq)
    }

    private fun bedrockPositionalIndices(key: String): Set<Int> {
        val out = mutableSetOf<Int>()
        var i = 0
        while (i < key.length) {
            if (key[i] == '%' && i + 1 < key.length && key[i + 1] == '%') {
                val j0 = i + 2
                if (j0 < key.length && key[j0] == 's') {
                    i = j0 + 1
                    continue
                }
                var j = j0
                var num = 0
                var hasNum = false
                while (j < key.length && key[j].isDigit()) {
                    hasNum = true
                    num = num * 10 + (key[j] - '0')
                    j++
                }
                if (hasNum) {
                    if (num >= 1) out.add(num)
                    i = j
                } else {
                    i += 2
                }
            } else {
                i++
            }
        }
        return out
    }

    private val EMPTY_TEXT_STYLE_KEYS = setOf(
        "text", "color", "bold", "italic", "underlined", "strikethrough",
        "obfuscated", "font", "clickEvent", "hoverEvent", "insertion", "shadow_color"
    )

    private val SECTION_CODE = Regex("§.")

    private fun isEmptyTextArg(value: Any?): Boolean {
        val map = value as? Map<*, *> ?: return false
        val text = map["text"] as? String ?: return false
        return text.replace(SECTION_CODE, "").isEmpty() && map.keys.all { it in EMPTY_TEXT_STYLE_KEYS }
    }

    /**
     * 单槽条件行 + 尾部显式空文本占位（命中显示内容，未命中落空）在实测规则下是安全的，不再提醒。
     */
    private fun isSafelyPaddedConditional(
        key: String,
        withRawtext: List<Any>,
        need: SlotUsage
    ): Boolean {
        if (need.sequential != 0 || need.positionalMax <= 0) return false
        val slots = bedrockPositionalIndices(key)
        if (slots.size != 1 || slots.first() != need.positionalMax) return false
        val n = need.positionalMax
        if (withRawtext.size <= n) return false
        val risky = withRawtext.indices.count { hasConditionalWithArg(withRawtext[it]) }
        if (risky != 1) return false
        if (!withRawtext.drop(n).all { isEmptyTextArg(it) }) return false
        return withRawtext.size - 1 >= n
    }

    private fun hasConditionalWithArg(value: Any?): Boolean {
        val map = value as? Map<*, *> ?: return false
        val selector = map["selector"]
        if (selector is String) {
            val t = selector.trim()
            if ('[' in t) return true
            val base = t.substringBefore('[')
            return base !in setOf("@s", "@a", "@p", "@r")
        }
        val score = map["score"] as? Map<*, *> ?: return false
        val name = (score["name"] as? String)?.trim()
        // name="*" 的 score 在基岩里始终占参数位，不会像 selector 那样被服务端删除
        return name != "*"
    }

    /**
     * 转换为Java版JSON
     */
    fun convertToJavaJson(
    components: List<TextComponent>,
    mNHandling: String = "font",
    mnCFEnabled: Boolean = false,
    context: Context? = null,
    warnings: MutableList<String>? = null,
    separatorAsTextComponent: Boolean = false,
    nbtSyntax: VersionDiff.NbtSyntax = VersionDiff.NbtSyntax.MODERN,
    bedrockColorToRgb: Boolean = true,
    target: com.tellraw.app.model.VersionSpec? = null
): String {
        if (components.isEmpty()) return "{}"

        // 统一展开：expandComponents 现在是幂等的（会保留组件上已有的副组件），
        // 所以不再需要"条目数 ≤ 1 就算已展开"这种靠猜的启发式。
        // 那个启发式会让同一个空 score 组件在"直接转换"与"先展开"两条路上给出不同结果
        // （空内容时 0 ≤ 1 成立 -> 跳过展开 -> {"name":"","objective":""}；
        //  先展开则被改写成 ":" -> {"name":"*","objective":"*"}）。
        val expandedComponents = expandComponents(components)

        // 检查是否所有组件都是TEXT组件
        val allTextComponents = expandedComponents.all {
            it.type == ComponentType.TEXT && it.subComponents.isEmpty() && it.style.isEmpty()
        }
        if (allTextComponents) {
            // 所有组件都是TEXT组件，合并内容并使用原有的text文本处理逻辑
            val combinedText = expandedComponents.joinToString("") { it.content }
            return flattenJavaJsonExtras(
                TextFormatter.convertToJavaJson(
                    combinedText, mNHandling, mnCFEnabled, context, warnings = warnings,
                    nbtSyntax = nbtSyntax, bedrockColorToRgb = bedrockColorToRgb,
                    target = target, parseMarkers = false
                )
            )
        }

        if (expandedComponents.size == 1 && expandedComponents[0].type == ComponentType.TEXT &&
            expandedComponents[0].subComponents.isEmpty() && expandedComponents[0].style.isEmpty()
        ) {
            // 单个纯文本组件（这个分支现在不会被触发，因为上面已经处理了所有TEXT组件的情况）
            val plainText = expandedComponents[0].content
            val formatMap = processSectionCodesToJson(plainText, mNHandling, mnCFEnabled, bedrockColorToRgb)
            if (formatMap.isEmpty()) {
                return """{"text":"$plainText"}"""
            } else {
                val result = formatMap.toMutableMap()
                result["text"] = plainText
                return flattenJavaJsonExtras(mapToJson(result))
            }
        }

        val mainComponent = expandedComponents[0]
        val result = mutableMapOf<String, Any>()

        when (mainComponent.type) {
            ComponentType.TEXT -> {
                val textMap = plainTextComponentMap(
                    mainComponent.content, mNHandling, mnCFEnabled, context, warnings,
                    separatorAsTextComponent, nbtSyntax, bedrockColorToRgb, target
                )
                textMap.forEach { (k, v) -> if (v != null) result[k] = v }
            }
            ComponentType.TRANSLATE -> {
                if (mainComponent.content == SIMPLE_TRANSLATE_KEY) {
                    // 保留成标记对象，交给 Simpler translate 生成器按收信人替换。
                    result["translate"] = SIMPLE_TRANSLATE_KEY
                } else {
                val javaKey = convertTranslateKeyToJava(mainComponent.content)
                result["translate"] = javaKey
                mainComponent.subComponents.find { it.type == SubComponentType.FALLBACK }?.let {
                    result["fallback"] = convertTranslateKeyToJava(it.content)
                }
                var withArgCount = 0
                if (mainComponent.subComponents.isNotEmpty()) {
                    val withSubComponent = withSubComponent(mainComponent, warnings)
                    if (withSubComponent != null) {
                        val jsonMode = withSubComponent.type == SubComponentType.WITH_JSON
                        if (isConditionalRawtextWith(withSubComponent)) {
                            warnings?.add("基岩 conditional with.rawtext 不能直接等价转 Java；请改用 execute/多条 tellraw 或保留基岩版")
                        }
                        val items = parseWithItems(withSubComponent.content, jsonMode)
                        if (jsonMode && items.isEmpty() && withSubComponent.content.isNotBlank()) {
                            warnings?.add("with(JSON) 解析失败，已忽略该 with")
                        }
                        val withComponents = items.mapNotNull { item ->
                            if (item.json != null) {
                                normalizeWithJsonForJava(
                                    filterJsonSelectors(
                                        item.json, SelectorType.JAVA, context,
                                        nbtSyntax, target, warnings
                                    ),
                                    mNHandling, mnCFEnabled, context, warnings,
                                    separatorAsTextComponent, nbtSyntax, bedrockColorToRgb, target
                                )
                            } else {
                                val param = item.raw
                                val map = plainTextComponentMap(
                                    param, mNHandling, mnCFEnabled, context, warnings,
                                    separatorAsTextComponent, nbtSyntax, bedrockColorToRgb, target
                                )
                                if (map.keys.all { it == "text" }) {
                                    map["text"] as? String ?: param
                                } else {
                                    map
                                }
                            }
                        }
                        withArgCount = withComponents.size
                        if (withComponents.isNotEmpty()) {
                            result["with"] = withComponents
                        }
                    }
                }
                val javaNeed = javaSlotUsage(javaKey)
                if (javaNeed.needed > withArgCount) {
                    warnings?.add("Java translate 模板需要 ${javaNeed.needed} 个参数，但只提供了 $withArgCount 个参数；按 Java 实测规则会整条模板原样显示")
                }
                }
            }
            ComponentType.SCORE -> {
                // 记分板分数格式：{"score":{"name":"...","objective":"..."}}
                // 内容格式：name:objective（已展开，每个组件只包含一个条目）
                val scoreEntries = parseScoreContent(mainComponent.content)

                if (scoreEntries.isEmpty()) {
                    // 空内容按通配符处理，与 expandComponents 把空score改写成":"后的结果保持一致
                    result["score"] = mapOf(
                        "name" to "*",
                        "objective" to "*"
                    )
                } else {
                    val (firstName, firstObjective) = scoreEntries[0]
                    result["score"] = mapOf(
                        "name" to firstName,
                        "objective" to firstObjective
                    )
                }
            }
            ComponentType.SELECTOR -> {
                // 选择器：完整调用选择器转换逻辑（已展开，每个组件只包含一个条目）
                val selectorString = mainComponent.content
                val (selectorEntries, separatorEntries) = parseSelectorContent(selectorString)

                if (selectorEntries.isEmpty()) {
                    // 空内容，作为空selector处理
                    result["selector"] = ""
                } else {
                    // 对selector调用完整的转换逻辑
                    val convertedSelector = if (context != null) {
                        // 使用convertForMixedMode获取Java版和基岩版结果
                        val reminders = mutableListOf<String>()
                        val (javaSelector, _) = SelectorConverter.convertForMixedMode(selectorEntries[0], context, reminders, nbtSyntax)
                        // 混合模式没转换时用原选择器；无论哪条路都再按目标版本过滤一次
                        // （越界参数丢弃 + 提醒、@n 改写）。
                        val baseSelector = if (javaSelector == selectorEntries[0]) selectorEntries[0] else javaSelector
                        val (filteredSelector, _, filterReminders) = SelectorConverter.filterSelectorParameters(
                            baseSelector,
                            SelectorType.JAVA,
                            context,
                            nbtSyntax,
                            target
                        )
                        reminders.addAll(filterReminders)
                        // 组件内选择器产生的提醒交给调用方（原来直接丢弃，导致"提醒用户"全都提醒不了）
                        warnings?.addAll(reminders)
                        filteredSelector
                    } else {
                        // 没有Context，保持原样
                        selectorEntries[0]
                    }

                    result["selector"] = convertedSelector

                    // 从副组件中提取separator
                    val separatorSubComponent = mainComponent.subComponents.find { it.type == SubComponentType.SEPARATOR }
                    if (separatorSubComponent != null) {
                        result["separator"] = separatorJsonValue(
                            separatorSubComponent.content, separatorAsTextComponent,
                            mNHandling, mnCFEnabled, context, warnings, nbtSyntax, target
                        )
                    } else if (separatorEntries.isNotEmpty() && separatorEntries[0] != null) {
                        // 如果没有副组件中的separator，使用parseSelectorContent返回的separator
                        result["separator"] = separatorJsonValue(
                            separatorEntries[0]!!, separatorAsTextComponent,
                            mNHandling, mnCFEnabled, context, warnings, nbtSyntax, target
                        )
                    }
                }
            }
            ComponentType.KEYBIND -> {
                if (target?.edition == com.tellraw.app.model.VersionSpec.Edition.JAVA &&
                    !com.tellraw.app.model.FeatureGate.isAvailable(
                        com.tellraw.app.model.FeatureGate.Feature.KEYBIND_TEXT, target
                    )
                ) {
                    warnings?.add("目标 Java 版本不支持 keybind 文本组件；输出可能无效")
                }
                result["keybind"] = mainComponent.content
            }
            ComponentType.NBT -> {
                if (target?.edition == com.tellraw.app.model.VersionSpec.Edition.JAVA &&
                    !com.tellraw.app.model.FeatureGate.isAvailable(
                        com.tellraw.app.model.FeatureGate.Feature.NBT_TEXT, target
                    )
                ) {
                    warnings?.add("目标 Java 版本不支持 nbt 文本组件；输出可能无效")
                }
                writeNbtSpec(
                    parseNbtContent(mainComponent.content), mainComponent.content, result, warnings
                )
            }
            ComponentType.OBJECT -> {
                val def = parseObjectContent(mainComponent.content)
                if (def == null) warnings?.add("object 文本组件内容解析失败，已忽略")
                else appendObjectFields(def, result, warnings, target)
            }
        }

        if (!(mainComponent.type == ComponentType.TRANSLATE &&
                mainComponent.content == SIMPLE_TRANSLATE_KEY)
        ) {
            mainComponent.style.applyJavaFields(result, versionTarget = target, warnings = warnings)
        }

        // 添加extra（如果有子组件）
        if (expandedComponents.size > 1) {
            val extra = expandedComponents.subList(1, expandedComponents.size).map { sub ->
                val subMap = mutableMapOf<String, Any>()
                when (sub.type) {
                    ComponentType.TEXT -> {
                        plainTextComponentMap(
                            sub.content, mNHandling, mnCFEnabled, context, warnings,
                            separatorAsTextComponent, nbtSyntax, bedrockColorToRgb, target
                        ).forEach { (k, v) -> if (v != null) subMap[k] = v }
                    }
                    ComponentType.TRANSLATE -> {
                        if (sub.content == SIMPLE_TRANSLATE_KEY) {
                            subMap["translate"] = SIMPLE_TRANSLATE_KEY
                        } else {
                        val javaKey = convertTranslateKeyToJava(sub.content)
                        subMap["translate"] = javaKey
                        sub.subComponents.find { it.type == SubComponentType.FALLBACK }?.let {
                            subMap["fallback"] = convertTranslateKeyToJava(it.content)
                        }
                        var withArgCount = 0
                        if (sub.subComponents.isNotEmpty()) {
                            val withSubComponent = withSubComponent(sub, warnings)
                            if (withSubComponent != null) {
                                val jsonMode = withSubComponent.type == SubComponentType.WITH_JSON
                        if (isConditionalRawtextWith(withSubComponent)) {
                            warnings?.add("基岩 conditional with.rawtext 不能直接等价转 Java；请改用 execute/多条 tellraw 或保留基岩版")
                        }
                                val items = parseWithItems(withSubComponent.content, jsonMode)
                                if (jsonMode && items.isEmpty() && withSubComponent.content.isNotBlank()) {
                                    warnings?.add("with(JSON) 解析失败，已忽略该 with")
                                }
                                val withComponents = items.mapNotNull { item ->
                                    if (item.json != null) {
                                        normalizeWithJsonForJava(
                                            filterJsonSelectors(
                                                item.json, SelectorType.JAVA, context,
                                                nbtSyntax, target, warnings
                                            ),
                                            mNHandling, mnCFEnabled, context, warnings,
                                            separatorAsTextComponent, nbtSyntax, bedrockColorToRgb, target
                                        )
                                    } else {
                                        val param = item.raw
                                        val map = plainTextComponentMap(
                                            param, mNHandling, mnCFEnabled, context, warnings,
                                            separatorAsTextComponent, nbtSyntax, bedrockColorToRgb, target
                                        )
                                        if (map.keys.all { it == "text" }) {
                                            map["text"] as? String ?: param
                                        } else {
                                            map
                                        }
                                    }
                                }
                                withArgCount = withComponents.size
                                if (withComponents.isNotEmpty()) {
                                    subMap["with"] = withComponents
                                }
                            }
                        }
                        val javaNeed = javaSlotUsage(javaKey)
                        if (javaNeed.needed > withArgCount) {
                            warnings?.add("Java translate 模板需要 ${javaNeed.needed} 个参数，但只提供了 $withArgCount 个参数；按 Java 实测规则会整条模板原样显示")
                        }
                        }
                    }
                    ComponentType.SCORE -> {
                        // SCORE组件已展开，每个组件只包含一个条目
                        val scoreEntries = parseScoreContent(sub.content)

                        if (scoreEntries.isEmpty()) {
                            // 空内容按通配符处理，与 mainComponent 保持一致
                            subMap["score"] = mapOf(
                                "name" to "*",
                                "objective" to "*"
                            )
                        } else {
                            val (firstName, firstObjective) = scoreEntries[0]
                            subMap["score"] = mapOf(
                                "name" to firstName,
                                "objective" to firstObjective
                            )
                        }
                    }
                    ComponentType.SELECTOR -> {
                        // SELECTOR组件已展开，每个组件只包含一个条目
                        val selectorString = sub.content
                        val (selectorEntries, separatorEntries) = parseSelectorContent(selectorString)

                        if (selectorEntries.isEmpty()) {
                            // 空内容，保持为selector字段（与mainComponent一致）
                            subMap["selector"] = ""
                        } else {
                            // 对selector调用完整的转换逻辑
                            val convertedSelector = if (context != null) {
                                // 使用convertForMixedMode获取Java版和基岩版结果
                                val reminders = mutableListOf<String>()
                                val (javaSelector, _) = SelectorConverter.convertForMixedMode(selectorEntries[0], context, reminders, nbtSyntax)
                                // 无论混合模式是否转换，都再按目标版本过滤一次（越界参数丢弃 + 提醒）。
                                val baseSelector = if (javaSelector == selectorEntries[0]) selectorEntries[0] else javaSelector
                                val (filteredSelector, _, filterReminders) = SelectorConverter.filterSelectorParameters(
                                    baseSelector,
                                    SelectorType.JAVA,
                                    context,
                                    nbtSyntax,
                                    target
                                )
                                reminders.addAll(filterReminders)
                                // 组件内选择器产生的提醒交给调用方（原来直接丢弃）
                                warnings?.addAll(reminders)
                                filteredSelector
                            } else {
                                // 没有Context，保持原样
                                selectorEntries[0]
                            }

                            subMap["selector"] = convertedSelector

                            // 从副组件中提取separator
                            val separatorSubComponent = sub.subComponents.find { it.type == SubComponentType.SEPARATOR }
                            if (separatorSubComponent != null) {
                                subMap["separator"] = separatorJsonValue(
                                    separatorSubComponent.content, separatorAsTextComponent,
                                    mNHandling, mnCFEnabled, context, warnings, nbtSyntax, target
                                )
                            } else if (separatorEntries.isNotEmpty() && separatorEntries[0] != null) {
                                // 如果没有副组件中的separator，使用parseSelectorContent返回的separator
                                subMap["separator"] = separatorJsonValue(
                                    separatorEntries[0]!!, separatorAsTextComponent,
                                    mNHandling, mnCFEnabled, context, warnings, nbtSyntax, target
                                )
                            }
                        }
                    }
                    ComponentType.KEYBIND -> {
                        if (target?.edition == com.tellraw.app.model.VersionSpec.Edition.JAVA &&
                            !com.tellraw.app.model.FeatureGate.isAvailable(
                                com.tellraw.app.model.FeatureGate.Feature.KEYBIND_TEXT, target
                            )
                        ) {
                            warnings?.add("目标 Java 版本不支持 keybind 文本组件；输出可能无效")
                        }
                        subMap["keybind"] = sub.content
                    }
                    ComponentType.NBT -> {
                        if (target?.edition == com.tellraw.app.model.VersionSpec.Edition.JAVA &&
                            !com.tellraw.app.model.FeatureGate.isAvailable(
                                com.tellraw.app.model.FeatureGate.Feature.NBT_TEXT, target
                            )
                        ) {
                            warnings?.add("目标 Java 版本不支持 nbt 文本组件；输出可能无效")
                        }
                        writeNbtSpec(
                            parseNbtContent(sub.content), sub.content, subMap, warnings
                        )
                    }
                    ComponentType.OBJECT -> {
                        val def = parseObjectContent(sub.content)
                        if (def == null) warnings?.add("嵌套 object 文本组件内容解析失败，已忽略")
                        else appendObjectFields(def, subMap, warnings, target)
                    }
                }
                if (!(sub.type == ComponentType.TRANSLATE &&
                        sub.content == SIMPLE_TRANSLATE_KEY)
                ) {
                    sub.style.applyJavaFields(subMap, versionTarget = target, warnings = warnings)
                }
                subMap
            }
            // 多组件最终会输出 JSON 数组，每个组件自带样式，不再需要给 extra 补 white/false。
            // TEXT 的 § 分段可能已经产生 extra，这里要合并而不是覆盖
            val merged: MutableList<Any?> =
                (result["extra"] as? List<*>)?.toMutableList() ?: mutableListOf()
            merged.addAll(extra)
            result["extra"] = merged
        }

        return flattenJavaJsonExtras(mapToJson(result))
    }

    private val JAVA_STYLE_KEYS = listOf(
        "color", "bold", "italic", "underlined", "strikethrough", "obfuscated",
        "font", "insertion", "clickEvent", "hoverEvent"
    )

    /**
     * Java 的 extra 会继承父样式。为了输出可读，先把继承字段显式下沉，再展平成一级 extra，
     * 最后合并相邻且样式完全相同的 text 片段。
     */
    fun flattenJavaJsonExtras(json: String): String {
        val root = runCatching { JsonParser.parseString(json).asJsonObject }.getOrNull()
            ?: return json
        val flat = mutableListOf<JsonObject>()

        fun overlayStyle(target: JsonObject, inherited: JsonObject) {
            JAVA_STYLE_KEYS.forEach { key ->
                if (!target.has(key) && inherited.has(key)) {
                    target.add(key, inherited.get(key).deepCopy())
                }
            }
        }

        fun walk(obj: JsonObject, inherited: JsonObject) {
            val current = obj.deepCopy()
            overlayStyle(current, inherited)
            val extra = current.remove("extra")?.takeIf { it.isJsonArray }?.asJsonArray
            flat.add(current)
            extra?.forEach { child ->
                if (child.isJsonObject) walk(child.asJsonObject, current)
            }
        }

        // 根节点的 extra 来自“多个独立组件”，不能继承根组件样式；
        // 每个组件内部自己的 extra（例如 § 分段）才继承该组件的样式。
        val rootCopy = root.deepCopy()
        val rootExtra = rootCopy.remove("extra")?.takeIf { it.isJsonArray }?.asJsonArray
        flat.add(rootCopy)
        rootExtra?.forEach { child ->
            if (child.isJsonObject) walk(child.asJsonObject, JsonObject())
        }

        val merged = mutableListOf<JsonObject>()
        for (item in flat) {
            val prev = merged.lastOrNull()
            val onlyTextAndStyle = item.keySet().all { it == "text" || it in JAVA_STYLE_KEYS }
            val prevOnlyTextAndStyle = prev != null && prev.keySet().all {
                it == "text" || it in JAVA_STYLE_KEYS
            }
            if (prev != null && onlyTextAndStyle && prevOnlyTextAndStyle &&
                item.has("text") && prev.has("text") &&
                JAVA_STYLE_KEYS.all { prev.get(it) == item.get(it) }
            ) {
                prev.addProperty("text", prev.get("text").asString + item.get("text").asString)
            } else {
                merged.add(item)
            }
        }

        if (merged.isEmpty()) return "{}"
        if (merged.size == 1) return merged[0].toString()
        // 数组/extra 的第一个元素会成为后续元素的父节点并继承样式。
        // 用一个无样式空根节点 + 扁平 extra，保证每个组件真正样式自包含。
        val first = merged.first()
        if (first.keySet().all { it == "text" || it in JAVA_STYLE_KEYS } &&
            first.get("text")?.takeIf { it.isJsonPrimitive }?.asString.isNullOrEmpty() &&
            JAVA_STYLE_KEYS.none { first.has(it) }
        ) {
            merged.removeAt(0)
        }
        if (merged.size == 1) return merged[0].toString()
        return JsonObject().apply {
            addProperty("text", "")
            add("extra", JsonArray().apply { merged.forEach { add(it) } })
        }.toString()
    }
    
    /**
     * 转换为基岩版rawtext
     */
    fun convertToBedrockJson(
    components: List<TextComponent>, 
    mNHandling: String = "font", 
    mnCFEnabled: Boolean = false,
    context: Context? = null,
    warnings: MutableList<String>? = null,
    nbtSyntax: VersionDiff.NbtSyntax = VersionDiff.NbtSyntax.MODERN,
    target: com.tellraw.app.model.VersionSpec? = null
): String {
        if (components.isEmpty()) return """{"rawtext":[]}"""

        // 展开组件，将score和selector组件中的多个条目分割成独立的文本组件
        val expandedComponents = expandComponents(components)

        // 检查是否所有组件都是TEXT组件
        val allTextComponents = expandedComponents.all {
            it.type == ComponentType.TEXT && it.subComponents.isEmpty() &&
                it.style.isEmpty() && '§' !in it.content
        }
        if (allTextComponents) {
            // 所有组件都是无格式纯 TEXT 时才能安全合并；含 § 的 TEXT 要走格式状态机。
            val combinedText = expandedComponents.joinToString("") { it.content }
            return TextFormatter.convertToBedrockJson(
                combinedText, mNHandling, mnCFEnabled, context = context, warnings = warnings,
                nbtSyntax = nbtSyntax, target = target, parseMarkers = false
            )
        }

        val rawtext = mutableListOf<Map<String, Any>>()
        var currentStyle = ""
        val unknownStyle = "\u0001"
        fun styleTransition(desired: String): String {
            if (currentStyle == desired) return ""
            return buildString {
                if (currentStyle.isNotEmpty()) append("§r")
                append(desired)
            }
        }
        expandedComponents.forEach { component ->
            val item = mutableMapOf<String, Any>()

            when (component.type) {
                ComponentType.TEXT -> {
                    if (component.style.font != null || component.style.insertion != null ||
                        component.style.clickEvent != null || component.style.hoverEvent != null ||
                        component.style.extra.size() > 0
                    ) {
                        warnings?.add("基岩 rawtext 不支持 font/clickEvent/hoverEvent/insertion 等样式字段；Java 输出已保留")
                    }
                    // 处理§代码
                    val desired = component.style.legacyPrefix(warnings)
                    val body = processSectionCodesToBedrock(component.content, mNHandling, mnCFEnabled)
                    item["text"] = styleTransition(desired) + body
                    currentStyle = if ('§' in body) unknownStyle else desired
                }
                ComponentType.TRANSLATE -> {
                    val bedrockKey = convertTranslateKeyToBedrock(component.content)
                    item["translate"] = bedrockKey
                    if (component.content == SIMPLE_TRANSLATE_KEY) {
                        // marker 原样保留，由 Simpler translate 生成器替换。
                    } else {
                        if (component.subComponents.any { it.type == SubComponentType.FALLBACK }) {
                            warnings?.add("基岩版不支持 translate 的 fallback，已忽略")
                        }
                        var withArgCount = 0
                        val withRawtext = mutableListOf<Any>()
                        if (component.subComponents.isNotEmpty()) {
                            val withSubComponent = withSubComponent(component, warnings)
                            if (withSubComponent != null) {
                                val jsonMode = withSubComponent.type == SubComponentType.WITH_JSON
                                // with：纯文本参数 -> text；JSON 嵌套组件 -> 基岩 rawtext 对象列表
                                // （基岩 rawtext 的 with 支持 {"rawtext":[...]}，可含嵌套 translate）
                                val items = parseWithItems(withSubComponent.content, jsonMode)
                                if (jsonMode && items.isEmpty() && withSubComponent.content.isNotBlank()) {
                                    warnings?.add("with(JSON) 解析失败，已忽略该 with")
                                }
                                for (item in items) {
                                    if (item.json != null) {
                                        jsonWithToBedrock(
                                            filterJsonSelectors(
                                                item.json, SelectorType.BEDROCK, context,
                                                nbtSyntax, target, warnings
                                            ),
                                            warnings,
                                            withRawtext
                                        )
                                    } else {
                                        withRawtext.add(
                                            mapOf<String, Any>(
                                                "text" to processSectionCodesToBedrock(item.raw, mNHandling, mnCFEnabled)
                                            )
                                        )
                                    }
                                }
                                withArgCount = withRawtext.size
                                if (withRawtext.isNotEmpty()) {
                                    item["with"] = mapOf("rawtext" to withRawtext)
                                }
                            }
                        }
                        val withNeed = bedrockSlotUsage(bedrockKey)
                        if (withNeed.positionalMax > withArgCount) {
                            warnings?.add(
                                "基岩 translate 模板引用了 %%${withNeed.positionalMax}，但只有 $withArgCount 个参数；缺参的位置槽会显示成 %N"
                            )
                        }
                        if (withArgCount > 0) {
                            val riskyPositions = withRawtext.indices
                                .filter { hasConditionalWithArg(withRawtext[it]) }
                                .map { it + 1 }
                            val usedSlots = maxOf(withNeed.positionalMax, withNeed.sequential)
                            val affectsUsed = if (usedSlots > 0) {
                                riskyPositions.any { it <= usedSlots }
                            } else {
                                riskyPositions.isNotEmpty()
                            }
                            if (affectsUsed && !isSafelyPaddedConditional(bedrockKey, withRawtext, withNeed)) {
                                warnings?.add(
                                    "基岩 translate 的 with 含 selector/score；未命中时服务端会删除该参数，模板槽位可能前移或缺项（位置槽缺参会显示成 %N）"
                                )
                            }
                        }
                    }
                }
                ComponentType.SCORE -> {
                    // SCORE组件已展开，每个组件只包含一个条目
                    val scoreEntries = parseScoreContent(component.content)

                    if (scoreEntries.isEmpty()) {
                        // 空内容按通配符处理，与 Java 版保持一致
                        item["score"] = mapOf(
                            "name" to "*",
                            "objective" to "*"
                        )
                    } else {
                        val (firstName, firstObjective) = scoreEntries[0]
                        item["score"] = mapOf(
                            "name" to firstName,
                            "objective" to firstObjective
                        )
                    }
                }
                ComponentType.SELECTOR -> {
                    // SELECTOR组件已展开，每个组件只包含一个条目
                    val selectorString = component.content
                    val (selectorEntries, separatorEntries) = parseSelectorContent(selectorString)

                    if (selectorEntries.isEmpty()) {
                        // 空内容，作为空selector处理
                        item["selector"] = ""
                    } else {
                        // 检测是否有separator
                        // 注意：selector组件在这里已经被展开，separator变成了SEPARATOR子组件，
                        // 内容里不再有 ,'sep': 字样，所以必须同时看子组件（否则这条提醒永远不会触发）
                        if (separatorEntries.any { it != null } ||
                            component.subComponents.any { it.type == SubComponentType.SEPARATOR }
                        ) {
                            warnings?.add(context?.getString(R.string.bedrock_separator_not_supported) ?: "基岩版不支持separator参数，已忽略所有sep:定义")
                        }

                        // 对selector调用完整的转换逻辑
                        val convertedSelector = if (context != null) {
                            // 使用convertForMixedMode获取Java版和基岩版结果
                            val reminders = mutableListOf<String>()
                            val (_, bedrockSelector) = SelectorConverter.convertForMixedMode(selectorEntries[0], context, reminders, nbtSyntax)
                            // 无论混合模式是否转换，都再按目标版本过滤一次（越界参数丢弃 + 提醒、@n 改写）。
                            val baseSelector = if (bedrockSelector == selectorEntries[0]) selectorEntries[0] else bedrockSelector
                            val (filteredSelector, _, filterReminders) = SelectorConverter.filterSelectorParameters(
                                baseSelector,
                                SelectorType.BEDROCK,
                                context,
                                nbtSyntax,
                                target
                            )
                            reminders.addAll(filterReminders)
                            // 组件内选择器产生的提醒交给调用方（原来直接丢弃，导致"删除并提醒"全都提醒不了）
                            warnings?.addAll(reminders)
                            filteredSelector
                        } else {
                            // 没有Context，保持原样
                            selectorEntries[0]
                        }

                        item["selector"] = convertedSelector

                        // 基岩版不支持separator参数，忽略所有sep:定义
                    }
                }
                ComponentType.KEYBIND, ComponentType.NBT, ComponentType.OBJECT -> {
                    warnings?.add(
                        "基岩 rawtext 不支持 ${component.type.key} 文本组件；Java 输出已保留"
                    )
                    item["text"] = ""
                }
            }

            if (component.type != ComponentType.TEXT) {
                if (component.style.font != null || component.style.insertion != null ||
                    component.style.clickEvent != null || component.style.hoverEvent != null ||
                    component.style.extra.size() > 0
                ) {
                    warnings?.add("基岩 rawtext 不支持 font/clickEvent/hoverEvent/insertion；Java 输出已保留")
                }
                val desired = component.style.legacyPrefix(warnings)
                val transition = styleTransition(desired)
                if (transition.isNotEmpty()) rawtext.add(mapOf("text" to transition))
                currentStyle = desired
            }
            rawtext.add(item)
        }

        return """{"rawtext":${listToJson(rawtext)}}"""
    }

    /**
     * 解析score组件内容
     * 格式：name:objective（支持用逗号分隔多个）
     * 转义规则：如果name或objective包含逗号，用\,表示
     */
    private fun parseScoreContent(content: String): List<Pair<String, String>> {
        val result = mutableListOf<Pair<String, String>>()
        var currentEntry = StringBuilder()
        var i = 0

        while (i < content.length) {
            when {
                content[i] == '\\' && i + 1 < content.length -> {
                    val next = content[i + 1]
                    if (next == ',') {
                        // 转义的逗号属于当前条目
                        currentEntry.append(',')
                    } else {
                        // 保留 \: 和 \\，留给 parseSingleScoreEntry 区分分隔冒号
                        currentEntry.append('\\').append(next)
                    }
                    i += 2
                }
                content[i] == ',' -> {
                    if (currentEntry.isNotEmpty()) {
                        result.add(parseSingleScoreEntry(currentEntry.toString()))
                    }
                    currentEntry.clear()
                    i++
                }
                else -> {
                    currentEntry.append(content[i])
                    i++
                }
            }
        }

        if (currentEntry.isNotEmpty()) {
            result.add(parseSingleScoreEntry(currentEntry.toString()))
        }

        return result
    }

    /** 解析单个score条目：第一个未转义的 ':' 分隔 name/objective；两边支持 \: \, \\。 */
    private fun parseSingleScoreEntry(entry: String): Pair<String, String> {
        var split = -1
        var i = 0
        while (i < entry.length) {
            if (entry[i] == '\\' && i + 1 < entry.length) {
                i += 2
                continue
            }
            if (entry[i] == ':') {
                split = i
                break
            }
            i++
        }

        fun unescape(s: String): String {
            val sb = StringBuilder(s.length)
            var j = 0
            while (j < s.length) {
                if (s[j] == '\\' && j + 1 < s.length) {
                    sb.append(s[j + 1])
                    j += 2
                } else {
                    sb.append(s[j])
                    j++
                }
            }
            return sb.toString()
        }

        val rawName = if (split < 0) entry else entry.substring(0, split)
        val rawObjective = if (split < 0) "" else entry.substring(split + 1)
        val name = unescape(rawName).ifEmpty { "*" }
        val objective = unescape(rawObjective).ifEmpty { "*" }
        return Pair(name, objective)
    }

    /** score 的 name/objective 在文本模型里用 \: \, \\ 安全拼接。 */
    fun encodeScorePart(value: String): String =
        value.replace("\\", "\\\\")
            .replace(":", "\\:")
            .replace(",", "\\,")

    fun encodeNbtContent(
        path: String,
        source: String? = null,
        target: String? = null,
        interpret: Boolean? = null,
        separator: String? = null
    ): String = JsonObject().apply {
        addProperty("path", path)
        source?.let { addProperty("source", it) }
        target?.let { addProperty("target", it) }
        interpret?.let { addProperty("interpret", it) }
        separator?.let { addProperty("separator", it) }
    }.toString()

    fun parseObjectContent(content: String): JsonObject? =
        runCatching { JsonParser.parseString(content).asJsonObject }.getOrNull()

    private fun appendObjectFields(def: JsonObject, out: MutableMap<String, Any>, warnings: MutableList<String>?, target: com.tellraw.app.model.VersionSpec?) {
        if (target?.edition == com.tellraw.app.model.VersionSpec.Edition.JAVA &&
            !com.tellraw.app.model.FeatureGate.isAvailable(
                com.tellraw.app.model.FeatureGate.Feature.OBJECT_TEXT, target
            )
        ) {
            warnings?.add("目标 Java 版本不支持 object 文本组件（Java 26.1+）；输出可能无效")
        }
        def.entrySet().forEach { (k, v) -> out[k] = v }
    }

    fun parseNbtContent(content: String): JsonObject? =
        runCatching { JsonParser.parseString(content).asJsonObject }.getOrNull()

    private fun writeNbtSpec(
        spec: JsonObject?,
        rawContent: String,
        target: MutableMap<String, Any>,
        warnings: MutableList<String>?
    ) {
        target["nbt"] = spec?.get("path")?.takeIf { it.isJsonPrimitive }?.asString ?: rawContent
        val source = spec?.get("source")?.takeIf { it.isJsonPrimitive }?.asString
        val sourceTarget = spec?.get("target")?.takeIf { it.isJsonPrimitive }?.asString
        if (source != null) {
            if (source in setOf("entity", "block", "storage") && sourceTarget != null) {
                target[source] = sourceTarget
            } else {
                warnings?.add("NBT 组件缺少 $source 目标，已省略来源字段；请在 NBT 编辑器里填写目标")
            }
        }
        spec?.get("interpret")?.takeIf { it.isJsonPrimitive }?.asBoolean?.let { target["interpret"] = it }
        spec?.get("separator")?.let { sep ->
            if (sep.isJsonPrimitive) {
                val raw = sep.asString
                if (raw.startsWith("{") || raw.startsWith("[")) {
                    runCatching { com.google.gson.JsonParser.parseString(raw) }.getOrNull()
                        ?.let { target["separator"] = it }
                        ?: run { target["separator"] = raw }
                } else target["separator"] = raw
            } else if (sep.isJsonObject || sep.isJsonArray) {
                target["separator"] = sep
            }
        }
    }
        
    /**
     * 解析selector组件内容
     * 格式：selector（支持用逗号分隔多个）
     * 特殊语法：,'sep':值（用于指定前面所有@选择器的分隔符）
     *   带单引号是字面文本：,'sep':'kk' 的值是 kk；,'sep':'air' 就是文本 air
     *   不带单引号才是关键字：,'sep':air 让前面的第一个@忽略所有separator
     * 转义规则：selector里方括号 [...] 内的逗号属于该选择器内部；也可以写 \, 表示一个转义逗号
     * @return Pair<选择器列表, 分隔符列表>（分隔符列表与选择器列表一一对应，无分隔符则为null）
     */
    private fun parseSelectorContent(rawContent: String): Pair<List<String>, List<String?>> {
        // 先把"不该当作条目分隔符"的逗号（方括号内、\, 转义）换成等长的占位字符，
        // 后面的扫描逻辑因此可以保持原样；字符串长度不变，位置索引依然对齐
        val content = maskSeparatorCommas(rawContent)

        // 第一步：提取所有sep:定义和它们的位置
        // 规则：,'sep':作为一个整体，在selector文本组件有最高优先级
        // ,'sep':后面的文本一直到下一个,(不包含,)为一个整体，或者是如果后面没有,时，那么就是一直到结束的文本的separator
        val sepDefinitions = mutableListOf<Triple<Int, String, Int>>()  // (原始位置索引, 分隔符, selector索引)
        // 哪些 sep:定义是不带引号的 air（关键字：让前面的第一个@忽略所有separator）
        val airKeywordPositions = mutableSetOf<Int>()
        var i = 0
        
        while (i < content.length) {
            if (content.substring(i).startsWith(",'sep':")) {
                // 找到sep:定义
                val sepStart = i
                var sepEnd = i + 7  // ,'sep':的长度
                
                // 提取separator值
                // 规则：,'sep':后面的文本一直到下一个,(不包含,)为一个整体，或者是如果后面没有,时，那么就是一直到结束的文本
                val remainingText = content.substring(sepEnd)
                val nextCommaIndex = remainingText.indexOf(',')
                val rawSeparatorValue = if (nextCommaIndex != -1) {
                    remainingText.substring(0, nextCommaIndex).trim()
                } else {
                    remainingText.trim()
                }
                // 外面的单引号表示"引号里是字面文本"：,'sep':'kk' -> kk，,'sep':'air' -> 文本 air
                // 不带单引号才是关键字：,'sep':air
                val isQuotedLiteral = rawSeparatorValue.length >= 2 &&
                    rawSeparatorValue.first() == '\'' && rawSeparatorValue.last() == '\''
                val separatorValue = if (isQuotedLiteral) {
                    // 引号里出现两个连续单引号表示一个字面单引号：
                    // ,'sep':'''' -> 分隔符就是 ' ；,'sep':'a''b' -> a'b
                    rawSeparatorValue.substring(1, rawSeparatorValue.length - 1).replace("''", "'")
                } else {
                    rawSeparatorValue
                }
                if (!isQuotedLiteral && separatorValue == "air") {
                    airKeywordPositions.add(sepStart)
                }
                
                sepDefinitions.add(Triple(sepStart, separatorValue.ifEmpty { "," }, -1))  // selector索引暂时设为-1
                
                // 跳过sep:定义和separator值
                if (nextCommaIndex != -1) {
                    i = sepEnd + nextCommaIndex
                } else {
                    i = content.length
                }
            } else {
                i++
            }
        }
        
        // 第二步：提取selector条目（不包括sep:定义），同时记录每个selector的原始位置
        
                // 规则：选择器的读取是从@一直到后面一个@(不包含后面一个@)，或者是如果后面没有@了那就表明一直到这个文本组件的结束或者一直到后面的,(不包含,)
        
                // 规则：如果同一selector文本组件第一个@前面有文本，那就第一个@前面的文本作为独立的selector组件参数(第一个@前面的'sep':直接被忽略)
        
                // 规则：,'sep':作为一个整体，在selector文本组件有最高优先级，读取selector时必须跳过sep:定义
        
                val selectors = mutableListOf<String>()
        
                val selectorPositions = mutableListOf<Int>()  // 每个selector的原始位置
        
                var startIndex = -1
                var lastEntryEnd = 0   // 上一个已消费条目（含分隔符）之后的位置，用于识别"无@条目"
        
                var lastAtPos = -1
        
                i = 0
        
                
        
                // 跳过sep:定义查找下一个@
        
                fun skipSepDefinitions(startIndex: Int): Int {
        
                    var idx = startIndex
        
                    while (idx < content.length) {
        
                        if (content.substring(idx).startsWith(",'sep':")) {
        
                            // 跳过,'sep':'
        
                            idx += 7  // ,'sep':的长度
        
                            // 找到sep:定义后面的下一个逗号（跳过sep:定义的值）
                            val nextCommaIndex = content.indexOf(',', idx)
                            if (nextCommaIndex != -1) {
                                // 找到下一个逗号，跳过它（因为这个逗号是sep:定义的一部分）
                                idx = nextCommaIndex + 1
                            } else {
                                // 没有找到逗号，到达文本末尾
                                idx = content.length
                            }
        
                        } else {
        
                            break
        
                        }
        
                    }
        
                    return idx
        
                }
        
                
        
                while (i < content.length) {
        
                    // 跳过sep:定义
        
                    if (content.substring(i).startsWith(",'sep':")) {
        
                        i = skipSepDefinitions(i)
        
                        continue
        
                    }
        
                    
        
                    if (content[i] == '@') {
        
                        if (startIndex == -1) {
        
                            // 第一个@，记录起点
        
                            // 检查前面是否有非@文本（第一个@前面的'sep':直接被忽略）
        
                            if (i > 0 && lastAtPos == -1) {
        
                                // 前面有非@文本，添加为selector
        
                                // 但是需要跳过sep:定义
        
                                // 从 lastEntryEnd 开始取：被"无@条目"逻辑消费过的部分不能再算一次
                                // （否则 mknbt,@p 会把 mknbt 加两遍）
                                var textBeforeAt = content.substring(lastEntryEnd, i)
        
                                // 移除sep:定义
                                
                                                                while (textBeforeAt.contains(",'sep':")) {
                                                                    val sepStart = textBeforeAt.indexOf(",'sep':")        
                                    if (sepStart == -1) break
        
                                    val sepEnd = sepStart + 7
        
                                    val remainingText = textBeforeAt.substring(sepEnd)
        
                                    val nextCommaIndex = remainingText.indexOf(',')
        
                                    if (nextCommaIndex != -1) {
        
                                        textBeforeAt = textBeforeAt.substring(0, sepStart) + textBeforeAt.substring(sepEnd + nextCommaIndex + 1)
        
                                    } else {
        
                                        textBeforeAt = textBeforeAt.substring(0, sepStart)
        
                                    }
        
                                }
        
                                // 去掉尾随逗号：mknbt,@p 会切出 "mknbt,"，逗号不属于选择器名
                                // （同文件另外两条路径都做了这件事，这里原先漏了）
                                if (textBeforeAt.endsWith(",")) {
                                    textBeforeAt = textBeforeAt.substring(0, textBeforeAt.length - 1)
                                }
                                if (textBeforeAt.isNotEmpty()) {
        
                                    selectors.add(textBeforeAt)
        
                                    selectorPositions.add(0)  // 第一个selector的位置是0
        
                                }
        
                            }
        
                            startIndex = i
        
                        } else {
        
                            // 找到下一个@，提取从startIndex到i-1的selector
        
                            var selector = content.substring(startIndex, i)
        
                            // 检查selector是否包含sep:定义，如果包含，只取sep:定义之前的部分
                            val sepStart = selector.indexOf(",'sep':")
                            if (sepStart != -1) {
                                selector = selector.substring(0, sepStart)
                            }
        
                            // 检查selector是否以逗号结尾，如果是，则去掉末尾的逗号
                            if (selector.endsWith(",")) {
                                selector = selector.substring(0, selector.length - 1)
                            }
        
                            selectors.add(selector)
        
                            selectorPositions.add(startIndex)
        
                            startIndex = i
        
                        }
        
                        lastAtPos = i
        
                        i++
        
                    } else if (content[i] == ',') {
        
                        // 逗号，处理当前条目
        
                        if (startIndex != -1) {
        
                            var selector = content.substring(startIndex, i)
        
                            // 检查selector是否包含sep:定义，如果包含，只取sep:定义之前的部分
                            val sepStart = selector.indexOf(",'sep':")
                            if (sepStart != -1) {
                                selector = selector.substring(0, sepStart)
                            }
                            
                            // 检查selector是否以逗号结尾，如果是，则去掉末尾的逗号
                            if (selector.endsWith(",")) {
                                selector = selector.substring(0, selector.length - 1)
                            }
        
                            selectors.add(selector)
                            selectorPositions.add(startIndex)
                            startIndex = -1
                            lastEntryEnd = skipSepDefinitions(i + 1)   // 这段（含分隔符）已消费掉

                            // 跳过sep:定义
                            i = lastEntryEnd - 1  // -1 因为循环末尾会i++
                        } else {
                    // 先看"这个逗号之前"有没有一段无@文本（@a,mknbt,@p 里的 mknbt）。
                    // 原实现只向后（前瞻）看，导致夹在中间的无@条目被整段丢掉 —— 违反意见.txt:21-25
                    val bareBefore = content.substring(lastEntryEnd, i).trim()
                    if (bareBefore.isNotEmpty()) {
                        selectors.add(bareBefore)
                        selectorPositions.add(lastEntryEnd)
                        lastEntryEnd = i + 1
                        i++
                        continue
                    }

                    // 规则：如果有,相隔并且无@，就作为一个无@文本组件参数
                    // 检查逗号后面是否有非@文本
                    var nextIndex = i + 1
                    var foundAt = false
                    var foundComma = false
                    var textEndIndex = i + 1
                    
                    while (nextIndex < content.length) {
                        // 跳过sep:定义
                        if (content.substring(nextIndex).startsWith(",'sep':")) {
                            val sepEnd = nextIndex + 7
                            val remainingText = content.substring(sepEnd)
                            val nextCommaIndex = remainingText.indexOf(',')
                            if (nextCommaIndex != -1) {
                                nextIndex = sepEnd + nextCommaIndex + 1
                            } else {
                                nextIndex = content.length
                            }
                            continue
                        }
                        
                        if (content[nextIndex] == '@') {
                            // 后面有@，停止
                            foundAt = true
                            break
                        } else if (content[nextIndex] == ',') {
                            // 后面有逗号，将逗号之间的文本作为无@文本组件参数
                            foundComma = true
                            textEndIndex = nextIndex
                            break
                        } else {
                            nextIndex++
                        }
                    }
                    
                    // 如果找到了逗号，将逗号之间的文本作为无@文本组件参数
                    if (foundComma && !foundAt) {
                        val textBetweenCommas = content.substring(i + 1, textEndIndex).trim()
                        if (textBetweenCommas.isNotEmpty()) {
                            selectors.add(textBetweenCommas)
                            selectorPositions.add(i + 1)
                        }
                        i = textEndIndex
                        continue
                    }
                }
                i++
            } else {
                i++
            }
        }
        
        // 处理最后一个@到末尾的selector
        if (startIndex != -1) {
            var selector = content.substring(startIndex)
            
            // 检查selector是否包含sep:定义，如果包含，只取sep:定义之前的部分
            val sepStart = selector.indexOf(",'sep':")
            if (sepStart != -1) {
                selector = selector.substring(0, sepStart)
            }
            
            // 检查selector是否以逗号结尾，如果是，则去掉末尾的逗号
            if (selector.endsWith(",")) {
                selector = selector.substring(0, selector.length - 1)
            }
            
            selectors.add(selector)
            selectorPositions.add(startIndex)
        } else if (lastAtPos == -1 && content.isNotEmpty()) {
            // 没有@：整个内容作为一个选择器。
            // 但 ,'sep':… 必须先剥掉 —— separator 只修饰@选择器（意见.txt:32），
            // 否则会生成 {"selector":"mknbt,'sep':kk"} 这种把语法漏进选择器的结果
            var onlySelector = content
            val onlySepIndex = onlySelector.indexOf(",'sep':")
            if (onlySepIndex != -1) {
                onlySelector = onlySelector.substring(0, onlySepIndex)
            }
            if (onlySelector.endsWith(",")) {
                onlySelector = onlySelector.substring(0, onlySelector.length - 1)
            }
            if (onlySelector.isNotEmpty()) {
                selectors.add(onlySelector)
                selectorPositions.add(0)
            }
        } else if (startIndex == -1 && lastAtPos != -1) {
            // @ 之后、最后一个逗号之后剩下的无@条目（例如 @a,mknbt 里的 mknbt）
            var bareTail = content.substring(lastEntryEnd).trim()
            val tailSepIndex = bareTail.indexOf(",'sep':")
            if (tailSepIndex != -1) {
                bareTail = bareTail.substring(0, tailSepIndex)
            }
            if (bareTail.endsWith(",")) {
                bareTail = bareTail.substring(0, bareTail.length - 1)
            }
            if (bareTail.isNotEmpty()) {
                selectors.add(bareTail)
                selectorPositions.add(lastEntryEnd)
            }
        }
        
        // 第三步：为每个sep:定义找到对应的selector索引
        // 规则：sep:定义修饰它前面的所有@选择器，直到遇到没有被separator修饰的@选择器
        // 限制：
        // 1. separator只能修饰@选择器（mknbt、uuid等非@选择器忽略separator）
        // 2. 第一个@前面的sep:定义直接被忽略
        // 3. 'sep':'air'的特殊情况优先级最高：前面的第一个@选择器会自动忽略所有separator参数
        
        // 为每个sep:定义找到对应的selector索引
        // sepIndex应该是sepPos前面的最后一个selector的索引
        // 这样循环从sepIndex开始，修饰sepPos前面的所有@选择器
        for (sepIdx in sepDefinitions.indices) {
            val sepPos = sepDefinitions[sepIdx].first
            // 找到sepPos前面的最后一个selector
            var lastSelectorBeforeSep = -1
            for (selectorIdx in selectorPositions.indices) {
                if (selectorPositions[selectorIdx] < sepPos) {
                    lastSelectorBeforeSep = selectorIdx
                } else {
                    break
                }
            }
            sepDefinitions[sepIdx] = Triple(sepPos, sepDefinitions[sepIdx].second, lastSelectorBeforeSep)
        }
        
        // 初始化separators列表，全部为null
        val separators = mutableListOf<String?>()
        for (idx in selectors.indices) {
            separators.add(null)
        }
        
        // 找到第一个@选择器的位置
        var firstAtSelectorIndex = -1
        for (idx in selectors.indices) {
            if (selectors[idx].startsWith("@")) {
                firstAtSelectorIndex = idx
                break
            }
        }
        
        // 标记哪些@选择器被'sep':'air'影响（忽略所有separator参数）
        val airIgnoredSelectors = mutableSetOf<Int>()
        
        // 用于记录哪些selector被哪些separator修饰
        val selectorToSep = mutableMapOf<Int, Int>()  // selector索引 -> 修饰它的sep索引
        
        // 先处理'sep':'air'，标记被影响的选择器
        for ((sepPos, separatorValue, sepIndex) in sepDefinitions) {
            if (sepIndex == -1) continue
            if (sepPos !in airKeywordPositions) continue
            
            // 找到sep:定义前面的第一个@选择器
            // 注意：sepIndex 本身就是"该 sep 前面最后一个 selector"，也就是"它前面的第一个@"，
            // 所以起点必须是 sepIndex；原来写 sepIndex-1 会保护到左边那个选择器（意见.txt:36-37）
            var targetIndex = -1
            for (index in sepIndex downTo 0) {
                if (selectors[index].startsWith("@")) {
                    targetIndex = index
                    break
                }
            }
            if (targetIndex != -1) {
                // 标记这个@选择器为忽略所有separator
                airIgnoredSelectors.add(targetIndex)
            }
        }
        
        // 处理sep:定义（跳过'sep':'air'和被'sep':'air'影响的选择器）
        for ((sepPos, separatorValue, sepIndex) in sepDefinitions) {
            if (sepIndex == -1) continue
            if (sepPos in airKeywordPositions) continue  // 关键字air不是分隔符，已经在上面单独处理过了
            
            // 检查sep:定义是否在第一个@选择器之前
            if (firstAtSelectorIndex != -1 && sepIndex < firstAtSelectorIndex) {
                // 第一个@前面的sep:定义直接被忽略
                continue
            }
            
            // 从sepIndex开始往前查找，修饰所有@选择器
            // 规则：separator会修饰他前面所有@选择器，直到遇到没有被separator修饰的@选择器
            // 注意：被'sep':'air'影响的选择器会被跳过，但不影响其他separator的修饰逻辑
            // 注意：遇到非@选择器（如mknbt、uuid等）时停止查找
            for (index in sepIndex downTo 0) {
                if (!selectors[index].startsWith("@")) {
                    // 遇到非@选择器，停止查找
                    break
                }
                
                // 这是一个@选择器
                
                // 如果被'sep':'air'影响，跳过这个选择器，但不停止查找
                if (airIgnoredSelectors.contains(index)) {
                    continue
                }
                
                if (!selectorToSep.containsKey(index)) {
                    // 这个@选择器还没有被修饰，应用separator
                    separators[index] = separatorValue
                    selectorToSep[index] = sepIndex
                } else {
                    // 这个@选择器已经被其他separator修饰了，停止查找
                    // （被'sep':'air'影响的选择器不会在这里停止，因为上面已经continue了）
                    break
                }
            }
        }
        
        return Pair(
            selectors.map { unmaskSeparatorCommas(it) },
            separators.map { value -> value?.let { unmaskSeparatorCommas(it) } }
        )
    }

    // "不该当作条目分隔符"的逗号，在扫描期间使用的占位字符
    private const val COMMA_PLACEHOLDER = '\uE000'

    /**
     * 把"不该当作条目分隔符"的逗号换成占位字符，配合 unmaskSeparatorCommas 还原
     * 规则：方括号 [...] 内的逗号属于该选择器内部；\, 是转义逗号
     */
    private fun maskSeparatorCommas(content: String): String {
        if (!content.contains('[') && !content.contains("\\,")) return content

        val chars = content.toCharArray()
        var depth = 0
        var i = 0
        while (i < chars.size) {
            when {
                chars[i] == '\\' && i + 1 < chars.size && chars[i + 1] == ',' -> {
                    chars[i + 1] = COMMA_PLACEHOLDER
                    i += 2
                }
                chars[i] == '[' -> {
                    depth++
                    i++
                }
                chars[i] == ']' -> {
                    if (depth > 0) depth--
                    i++
                }
                chars[i] == ',' && depth > 0 -> {
                    chars[i] = COMMA_PLACEHOLDER
                    i++
                }
                else -> i++
            }
        }
        return String(chars)
    }

    /**
     * 还原占位字符：方括号内的逗号还原成逗号，\, 转义还原成逗号（去掉反斜杠）
     */
    private fun unmaskSeparatorCommas(value: String): String {
        if (!value.contains(COMMA_PLACEHOLDER)) return value
        return value.replace(COMMA_PLACEHOLDER, ',').replace("\\,", ",")
    }

    /**
     * 解析translate组件的with参数
     * @return 参数列表
     */
    /** 一个 with 项：普通文本（raw）或嵌套 JSON 文本组件。 */
    data class WithItem(val raw: String = "", val json: JsonElement? = null) {
        fun plainText(): String = if (json != null) jsonPlainText(json) else raw
    }

    /**
     * 解析 translate 的 with：
     *  - `[...]` / `{...}` -> JSON 文本组件（保留样式/嵌套）；
     *  - 其他 -> 逗号分隔的纯文本（支持 `\,` 转义）。
     */
    fun parseWithItems(content: String, jsonMode: Boolean = false): List<WithItem> {
        val t = content.trim()
        if (t.isEmpty()) {
            // 纯文本 with 显式写了空白参数（例如 " "）时不能当“没有参数”吞掉
            return if (!jsonMode && content.isNotEmpty()) listOf(WithItem(raw = content)) else emptyList()
        }
        if (jsonMode) {
            try {
                val el = JsonParser.parseString(t)
                if (el.isJsonArray) return el.asJsonArray.map { WithItem(json = it) }
                if (el.isJsonObject) {
                    val rawtext = el.asJsonObject.get("rawtext")
                    if (rawtext != null && rawtext.isJsonArray) {
                        return rawtext.asJsonArray.map { WithItem(json = it) }
                    }
                    return listOf(WithItem(json = el))
                }
            } catch (e: Exception) {
                return emptyList()   // 明确选了 JSON 但解析失败：由调用方提醒
            }
            return emptyList()
        }
        return parseTranslateWithContent(content).map { WithItem(raw = it) }
    }

    private fun isConditionalRawtextWith(sub: SubComponent): Boolean {
        if (sub.type != SubComponentType.WITH_JSON) return false
        val el = runCatching { JsonParser.parseString(sub.content) }.getOrNull() ?: return false
        fun scan(e: JsonElement): Boolean = when {
            e.isJsonObject -> {
                val o = e.asJsonObject
                o.has("rawtext") || o.entrySet().any { scan(it.value) }
            }
            e.isJsonArray -> e.asJsonArray.any { scan(it) }
            else -> false
        }
        return scan(el)
    }

    /** 取 translate 的 with 子组件：优先 with_json；两者同时存在时按 JSON 并提醒。 */
    fun withSubComponent(component: TextComponent, warnings: MutableList<String>? = null): SubComponent? {
        val json = component.subComponents.firstOrNull { it.type == SubComponentType.WITH_JSON }
        val plain = component.subComponents.firstOrNull { it.type == SubComponentType.WITH }
        if (json != null && plain != null) {
            warnings?.add("translate 同时有 with 和 with(JSON)，已按 with(JSON) 处理")
        }
        return json ?: plain
    }

    fun isJsonWith(component: TextComponent): Boolean =
        component.subComponents.any { it.type == SubComponentType.WITH_JSON }

    /**
     * 在 with（纯文本）与 with(JSON) 之间切换时继承内容：
     *  - 文本 -> JSON：每个参数包成 {"text": ...}；
     *  - JSON -> 文本：取纯文本，逗号写成 \, 防止被当分隔符；
     *  - JSON 的样式在降级为纯文本时会丢失（这是纯文本模式的必然结果）。
     * 多次切换对纯文本内容是稳定的；带样式的组件切回纯文本后无法恢复样式。
     */
    fun migrateWithMode(component: TextComponent, toJson: Boolean): TextComponent {
        val subComponents = component.subComponents.toMutableList()
        val plain = subComponents.firstOrNull { it.type == SubComponentType.WITH }
        val json = subComponents.firstOrNull { it.type == SubComponentType.WITH_JSON }
        if (toJson) {
            if (json == null && plain != null) {
                val args = if (plain.content.isEmpty()) emptyList()
                    else parseTranslateWithContent(plain.content)
                val arr = args.map { mapOf("text" to it) }
                subComponents.remove(plain)
                subComponents.add(
                    SubComponent(SubComponentType.WITH_JSON, com.google.gson.Gson().toJson(arr))
                )
            } else if (json != null) {
                subComponents.remove(plain)
            }
        } else {
            if (plain == null && json != null) {
                val args = parseWithItems(json.content, jsonMode = true).map { item ->
                    item.plainText().replace(",", "\\,")
                }
                subComponents.remove(json)
                subComponents.add(SubComponent(SubComponentType.WITH, args.joinToString(",")))
            } else if (plain != null) {
                subComponents.remove(json)
            }
        }
        return component.copy(subComponents = subComponents)
    }

    /** 公开给网格预览：translate 的 with 参数（嵌套组件取纯文本）。 */
    fun parseTranslateArgs(content: String, jsonMode: Boolean = false): List<String> =
        parseWithItems(content, jsonMode).map { it.plainText() }

    private fun jsonPlainText(el: JsonElement): String {
        if (el.isJsonPrimitive) return el.asString
        if (el.isJsonArray) return el.asJsonArray.joinToString("") { jsonPlainText(it) }
        if (!el.isJsonObject) return ""
        val o = el.asJsonObject
        val sb = StringBuilder()
        when {
            o.has("text") && o.get("text").isJsonPrimitive -> sb.append(o.get("text").asString)
            o.has("translate") && o.get("translate").isJsonPrimitive -> sb.append(o.get("translate").asString)
            o.has("selector") && o.get("selector").isJsonPrimitive -> sb.append(o.get("selector").asString)
            o.has("score") && o.get("score").isJsonObject -> {
                val sc = o.getAsJsonObject("score")
                sb.append(sc.get("name")?.takeIf { it.isJsonPrimitive }?.asString ?: "")
                sb.append(":")
                sb.append(sc.get("objective")?.takeIf { it.isJsonPrimitive }?.asString ?: "")
            }
        }
        o.get("extra")?.takeIf { it.isJsonArray }?.let { ex ->
            for (e in ex.asJsonArray) sb.append(jsonPlainText(e))
        }
        o.get("rawtext")?.takeIf { it.isJsonArray }?.let { ex ->
            for (e in ex.asJsonArray) sb.append(jsonPlainText(e))
        }
        return sb.toString()
    }

    private fun hasBasicStyle(o: JsonObject): Boolean {
        val color = o.get("color") ?: null
        if (color != null && color.isJsonPrimitive) return true
        return listOf("bold", "italic", "underlined", "strikethrough", "obfuscated").any { key ->
            val e = o.get(key) ?: return@any false
            e.isJsonPrimitive && e.asJsonPrimitive.isBoolean && e.asBoolean
        }
    }

    /** 基岩 rawtext 用格式化代码表示样式；嵌套 text 参数也转成 § 前缀。 */
    private fun bedrockStylePrefix(o: JsonObject, warnings: MutableList<String>?): String {
        val sb = StringBuilder()
        val color = o.get("color")?.takeIf { it.isJsonPrimitive }?.asString
        if (color != null) {
            val code = mapOf(
                "black" to "0", "dark_blue" to "1", "dark_green" to "2",
                "dark_aqua" to "3", "dark_red" to "4", "dark_purple" to "5",
                "gold" to "6", "gray" to "7", "dark_gray" to "8", "blue" to "9",
                "green" to "a", "aqua" to "b", "red" to "c", "light_purple" to "d",
                "yellow" to "e", "white" to "f"
            )[color.lowercase()]
            if (code != null) sb.append('§').append(code)
            else warnings?.add("基岩 with 不支持颜色 $color，已忽略")
        }
        fun flag(key: String): Boolean {
            val e = o.get(key) ?: return false
            return e.isJsonPrimitive && e.asJsonPrimitive.isBoolean && e.asBoolean
        }
        if (flag("bold")) sb.append("§l")
        if (flag("italic")) sb.append("§o")
        if (flag("underlined")) warnings?.add("基岩版不支持下划线格式（§n 在基岩版是颜色代码），已忽略 underlined")
        if (flag("strikethrough")) warnings?.add("基岩版不支持删除线格式（§m 在基岩版是颜色代码），已忽略 strikethrough")
        if (flag("obfuscated")) sb.append("§k")
        return sb.toString()
    }

    /** 把 Java JSON 组件转成基岩 rawtext 项（with 对象形式）。 */
    private fun jsonWithToBedrock(
        el: JsonElement,
        warnings: MutableList<String>?,
        out: MutableList<Any>
    ) {
        when {
            el.isJsonPrimitive -> out.add(mapOf("text" to el.asString))
            el.isJsonArray -> el.asJsonArray.forEach { jsonWithToBedrock(it, warnings, out) }
            el.isJsonObject -> {
                val o = el.asJsonObject
                // 兼容已经写成基岩 rawtext 对象的嵌套组件：保留原展开行为（多 rawtext 项）
                val rawtext = o.get("rawtext")?.takeIf { it.isJsonArray }
                if (rawtext != null) {
                    jsonWithToBedrock(rawtext, warnings, out)
                    o.get("extra")?.let { jsonWithToBedrock(it, warnings, out) }
                    return
                }
                out.add(bedrockArgumentOf(o, warnings))
            }
        }
    }

    private fun bedrockArgumentOf(o: JsonObject, warnings: MutableList<String>?): Map<String, Any> {
        val unsupportedStyle = listOf("font", "clickEvent", "hoverEvent", "insertion")
            .firstOrNull { o.has(it) }
        if (unsupportedStyle != null) {
            warnings?.add("基岩 with 的嵌套组件样式未保留（$unsupportedStyle）")
        }
        fun extraWarnings() {
            if (o.has("extra")) {
                warnings?.add("基岩 with 的一个参数不能拆分 extra；样式/非文本 extra 已尽力并入同一参数")
            }
        }
        fun textArgument(): Map<String, Any> {
            if (o.has("extra")) extraWarnings()
            val style = bedrockStylePrefix(o, warnings)
            val body = buildString {
                val main = o.get("text")
                when {
                    main == null -> Unit
                    main.isJsonPrimitive -> append(main.asString)
                    else -> {
                        warnings?.add("基岩 with 里的 text 不是字符串，已按 JSON 文本转换")
                        append(main.toString())
                    }
                }
                append(appendExtraText(o.get("extra"), warnings, style))
            }
            val styled = if (style.isEmpty()) body else style + body + "§r"
            return mapOf("text" to styled)
        }
        return when {
            o.has("text") -> textArgument()
            o.has("translate") -> {
                val style = bedrockStylePrefix(o, warnings)
                if (style.isNotEmpty()) warnings?.add("基岩 rawtext with 的 translate 参数无法保留样式（不拆分参数）")
                if (o.has("extra")) {
                    warnings?.add("基岩 rawtext with 的 translate 参数无法并入 extra，已忽略 extra")
                }
                val keyEl = o.get("translate")
                val rawKey = if (keyEl.isJsonPrimitive) keyEl.asString else {
                    warnings?.add("基岩 with 里的 translate 键不是字符串，已按 JSON 文本转换")
                    keyEl.toString()
                }
                val key = if (rawKey == SIMPLE_TRANSLATE_KEY) rawKey else convertTranslateKeyToBedrock(rawKey)
                val m = mutableMapOf<String, Any>("translate" to key)
                o.get("with")?.let { m["with"] = bedrockWithValue(it, warnings) }
                m
            }
            o.has("selector") -> {
                val style = bedrockStylePrefix(o, warnings)
                if (style.isNotEmpty()) warnings?.add("基岩 rawtext with 的 selector 参数无法保留样式（不拆分参数）")
                if (o.has("extra")) {
                    warnings?.add("基岩 rawtext with 的 selector 参数无法并入 extra，已忽略 extra")
                }
                val selEl = o.get("selector")
                val sel = if (selEl.isJsonPrimitive) selEl.asString else {
                    warnings?.add("基岩 with 里的 selector 不是字符串，已按 JSON 文本转换")
                    selEl.toString()
                }
                mapOf("selector" to sel)
            }
            o.has("score") && o.get("score").isJsonObject -> {
                val style = bedrockStylePrefix(o, warnings)
                if (style.isNotEmpty()) warnings?.add("基岩 rawtext with 的 score 参数无法保留样式（不拆分参数）")
                if (o.has("extra")) {
                    warnings?.add("基岩 rawtext with 的 score 参数无法并入 extra，已忽略 extra")
                }
                val sc = o.getAsJsonObject("score")
                mapOf(
                    "score" to mapOf(
                        "name" to (sc.get("name")?.takeIf { it.isJsonPrimitive }?.asString ?: "*"),
                        "objective" to (sc.get("objective")?.takeIf { it.isJsonPrimitive }?.asString ?: "*")
                    )
                )
            }
            o.has("keybind") || o.has("nbt") || o.has("object") -> {
                warnings?.add("基岩 rawtext with 不支持 keybind/nbt/object 组件；该项已保留为空文本以维持参数序号")
                mapOf("text" to "")
            }
            o.has("extra") -> {
                warnings?.add("基岩 rawtext with 无法识别宿主组件，已按 extra 文本近似")
                mapOf("text" to appendExtraText(o.get("extra"), warnings, "").let { if (it.isEmpty()) "" else it + "§r" })
            }
            else -> {
                warnings?.add("基岩 rawtext with 无法识别该组件；已保留为空文本以维持参数序号：$o")
                mapOf("text" to "")
            }
        }
    }

    private fun appendExtraText(
        extraEl: JsonElement?,
        warnings: MutableList<String>?,
        parentStyle: String
    ): String {
        val arr = extraEl?.takeIf { it.isJsonArray }?.asJsonArray ?: return ""
        val sb = StringBuilder()
        for (e in arr) {
            when {
                e.isJsonPrimitive -> sb.append(e.asString)
                e.isJsonObject -> {
                    val eo = e.asJsonObject
                    val style = bedrockStylePrefix(eo, warnings)
                    val main = eo.get("text")
                    if (main != null && main.isJsonPrimitive) {
                        if (style.isNotEmpty()) sb.append(style)
                        sb.append(main.asString)
                        sb.append(appendExtraText(eo.get("extra"), warnings, parentStyle + style))
                        if (style.isNotEmpty()) {
                            // extra 的样式重置后要恢复父样式，否则后面的同级文本会丢掉外层颜色/格式
                            sb.append("§r")
                            sb.append(parentStyle)
                        }
                    } else if (eo.has("extra")) {
                        sb.append(appendExtraText(eo.get("extra"), warnings, parentStyle + style))
                    } else {
                        warnings?.add("基岩 with 的 extra 含非文本组件，无法并入同一参数，已省略")
                    }
                }
                else -> warnings?.add("基岩 with 的 extra 含非文本项，已省略")
            }
        }
        return sb.toString()
    }

    private fun bedrockWithValue(el: JsonElement, warnings: MutableList<String>?): Any {
        if (el.isJsonArray) {
            val arr = el.asJsonArray
            if (arr.all { it.isJsonPrimitive }) return arr.map { it.asString }
            val list = mutableListOf<Any>()
            jsonWithToBedrock(el, warnings, list)
            return mapOf("rawtext" to list)
        }
        if (el.isJsonObject) {
            val list = mutableListOf<Any>()
            jsonWithToBedrock(el, warnings, list)
            return mapOf("rawtext" to list)
        }
        return if (el.isJsonPrimitive) el.asString else ""
    }

    private fun parseTranslateWithContent(content: String): List<String> {
        val result = mutableListOf<String>()
        var currentEntry = StringBuilder()
        var i = 0

        while (i < content.length) {
            if (content[i] == '\\' && i + 1 < content.length && content[i + 1] == ',') {
                // 转义的逗号，添加单个逗号
                currentEntry.append(',')
                i += 2
            } else if (content[i] == ',') {
                // 分隔符，处理当前条目
                result.add(currentEntry.toString())
                currentEntry.clear()
                i++
            } else {
                currentEntry.append(content[i])
                i++
            }
        }

        // 处理最后一个条目
        result.add(currentEntry.toString())

        return result
    }

    /**
     * 展开组件列表，将score和selector组件中的多个条目分割成独立的文本组件
     * 这样每个score或selector条目都会成为独立的文本组件，而不是放在同一个组件的extra中
     */
    fun expandComponents(components: List<TextComponent>): List<TextComponent> {
        val expanded = mutableListOf<TextComponent>()

        for (component in components) {
            when (component.type) {
                ComponentType.TEXT -> {
                    // TEXT组件直接使用原有的text文本处理逻辑
                    // 将TEXT组件的内容提取出来，作为纯文本处理
                    expanded.add(
                        TextComponent(ComponentType.TEXT, component.content, style = component.style)
                    )
                }
                ComponentType.SCORE -> {
                    val scoreEntries = parseScoreContent(component.content)
                    if (scoreEntries.isEmpty()) {
                        // 空内容，保持为score组件（与SELECTOR一致）
                        expanded.add(TextComponent(ComponentType.SCORE, ":", style = component.style))
                    } else {
                        // 每个score条目都作为独立的score组件
                        for ((name, objective) in scoreEntries) {
                            expanded.add(TextComponent(
                                ComponentType.SCORE,
                                encodeScorePart(name) + ":" + encodeScorePart(objective),
                                style = component.style
                            ))
                        }
                    }
                }
                ComponentType.SELECTOR -> {
                    val (selectorEntries, separatorEntries) = parseSelectorContent(component.content)
                    if (selectorEntries.isEmpty()) {
                        // 空内容，保留为selector组件（内容为空字符串），副组件一并保留
                        expanded.add(
                            TextComponent(ComponentType.SELECTOR, "", component.subComponents, component.style)
                        )
                    } else {
                        // 每个selector条目都作为独立的selector组件
                        for ((index, selector) in selectorEntries.withIndex()) {
                            val subComponents = mutableListOf<SubComponent>()
                            // 保留组件上已有的副组件（例如界面上设好的 separator）。
                            // 只有单条目时才有意义——多条目时无法判断该挂到哪一个上。
                            // 有了这个，expandComponents 才是幂等的：对"已展开"的组件再展开一次
                            // 不会把 separator 丢掉。
                            if (selectorEntries.size == 1) {
                                component.subComponents.forEach { existing ->
                                    if (subComponents.none { it.type == existing.type }) {
                                        subComponents.add(existing)
                                    }
                                }
                            }
                            // 添加separator作为副组件
                            val sep = if (index < separatorEntries.size) separatorEntries[index] else null
                            if (sep != null && subComponents.none { it.type == SubComponentType.SEPARATOR }) {
                                subComponents.add(SubComponent(SubComponentType.SEPARATOR, sep))
                            }
                            val newComponent = TextComponent(ComponentType.SELECTOR, selector, subComponents, component.style)
                            expanded.add(newComponent)
                        }
                    }
                }
                else -> {
                    // 其他组件类型保持不变
                    expanded.add(component)
                }
            }
        }

        return expanded
    }
    private fun mapToJson(map: Map<String, Any>): String {
        val entries = map.entries.joinToString(",") { (key, value) ->
            "\"$key\":${valueToJson(value)}"
        }
        return "{$entries}"
    }
    
    /**
     * 简化的List转JSON
     */
    private fun listToJson(list: List<Any>): String {
        val items = list.joinToString(",") { valueToJson(it) }
        return "[$items]"
    }
    
    /**
     * 值转JSON
     */
    private fun valueToJson(value: Any): String {
        return when (value) {
            is String -> "\"${escapeJsonString(value)}\""
            is Number -> value.toString()
            is Boolean -> value.toString()
            is Map<*, *> -> {
                @Suppress("UNCHECKED_CAST")
                mapToJson(value as Map<String, Any>)
            }
            is List<*> -> {
                @Suppress("UNCHECKED_CAST")
                listToJson(value as List<Any>)
            }
            is JsonElement -> value.toString()
            else -> "\"${escapeJsonString(value.toString())}\""
        }
    }

    /**
     * separator 的输出形态：
     * 默认输出纯字符串；开关打开时输出文本组件 {"text": "..."}，方便玩家手动替换该组件（如加颜色）
     */
    private fun separatorJsonValue(
        content: String,
        asTextComponent: Boolean,
        mNHandling: String,
        mnCFEnabled: Boolean,
        context: Context?,
        warnings: MutableList<String>?,
        nbtSyntax: VersionDiff.NbtSyntax,
        target: com.tellraw.app.model.VersionSpec?
    ): Any {
        val trimmed = content.trim()
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            runCatching { JsonParser.parseString(trimmed) }.getOrNull()?.let { return it }
        }
        if ('§' in content) {
            runCatching {
                JsonParser.parseString(
                    TextFormatter.convertToJavaJson(
                        content, mNHandling, mnCFEnabled, context, warnings,
                        false, nbtSyntax, true, target, parseMarkers = false
                    )
                )
            }.getOrNull()?.let { return it }
        }
        return if (asTextComponent) mapOf("text" to content) else content
    }

    /**
     * 按JSON规范转义字符串内容（反斜杠、双引号、控制字符）
     * 只转义反斜杠是不够的：结尾的反斜杠会把闭合引号吃掉，产出非法JSON
     */
    private fun escapeJsonString(value: String): String {
        val builder = StringBuilder(value.length + 8)
        for (ch in value) {
            when (ch) {
                '"' -> builder.append("\\\"")
                '\\' -> builder.append("\\\\")
                '\n' -> builder.append("\\n")
                '\r' -> builder.append("\\r")
                '\t' -> builder.append("\\t")
                else -> if (ch < ' ') {
                    builder.append("\\u").append(ch.code.toString(16).padStart(4, '0'))
                } else {
                    builder.append(ch)
                }
            }
        }
        return builder.toString()
    }
    
    /**
     * 移除所有组件标记，返回纯文本
     */
    fun stripComponentMarkers(text: String): String {
        // 如果没有标记符，直接返回
        if (!text.contains(MARKER_START) || !text.contains(MARKER_END)) {
            return text
        }
        
        // 解析组件列表
        val components = parseTextComponents(text).filterNot {
            it.type == ComponentType.TRANSLATE && it.content == SIMPLE_TRANSLATE_KEY
        }
        
        // 提取纯文本内容（包括副组件内容）
        return components.joinToString("") { component ->
            // 主内容
            val mainContent = component.content
            // 副组件内容（跳过__type.key__content__标记，只提取内容）
            val subContent = component.subComponents.joinToString("") { it.content }
            mainContent + subContent
        }
    }
}
