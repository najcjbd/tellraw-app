package com.tellraw.app.data.repository

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SettingsRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        private const val CONFIG_FILENAME = "tellraw_config.json"
        private const val KEY_MN_HANDLING_MODE = "mn_handling_mode"
        private const val KEY_MN_MIXED_MODE = "mn_mixed_mode"
        private const val KEY_MN_CF_ENABLED = "mn_cf_enabled"
        private const val KEY_JAVA_BEDROCK_MIXED_MODE = "java_bedrock_mixed_mode"
        private const val KEY_DEFAULT_USE_TEXT = "default_use_text"
        private const val KEY_EXECUTE_PREFIX_ENABLED = "execute_prefix_enabled"
        private const val KEY_SEPARATOR_AS_TEXT_COMPONENT = "separator_as_text_component"
        // 新旧版本差异的统一策略（见 need/新旧版本差异规范.txt）：modern / modern-pre-1.21.5 / legacy / follow
        private const val KEY_NBT_SYNTAX = "nbt_syntax"
        const val NBT_SYNTAX_MODERN = "modern"
        const val NBT_SYNTAX_MODERN_PRE_1_21_5 = "modern-pre-1.21.5"
        const val NBT_SYNTAX_LEGACY = "legacy"
        const val NBT_SYNTAX_FOLLOW = "follow"
        private const val KEY_EXECUTE_PREFIX_INPUT = "execute_prefix_input"
        private const val KEY_BEDROCK_COLOR_TO_RGB = "bedrock_color_to_rgb"
        private const val KEY_AS_SENSITIVE = "as_sensitive"
        private const val KEY_ALLOW_MULTI_CMD_TAG = "allow_multi_cmd_tag"
        private const val KEY_SIMPLE_TRANSLATE_NESTING = "simple_translate_nesting"
        private const val KEY_CHAIN_ANCHOR_ENABLED = "chain_anchor_enabled"
        private const val KEY_TARGET_VERSION = "target_version"
        private const val KEY_HISTORY_STORAGE_URI = "history_storage_uri"
        private const val KEY_HISTORY_STORAGE_FILENAME = "history_storage_filename"
        private const val VALUE_MODE_FONT = "font"
        private const val VALUE_MODE_COLOR = "color"
        private const val DEFAULT_HISTORY_FILENAME = "TellrawCommand.txt"
    }
    
    // §m§n处理模式
    private val _mnHandlingMode = MutableStateFlow(true) // 默认使用字体方式
    val mnHandlingMode: Flow<Boolean> = _mnHandlingMode.asStateFlow()
    
    // 混合模式开关
    private val _mnMixedMode = MutableStateFlow(false)
    val mnMixedMode: Flow<Boolean> = _mnMixedMode.asStateFlow()
    
    // §m/§n_c/f开关
    private val _mnCFEnabled = MutableStateFlow(false)
    val mnCFEnabled: Flow<Boolean> = _mnCFEnabled.asStateFlow()
    
    // JAVA/基岩混合模式开关
    private val _javaBedrockMixedMode = MutableStateFlow(false)
    val javaBedrockMixedMode: Flow<Boolean> = _javaBedrockMixedMode.asStateFlow()
    
    // 默认使用text文本组件开关
    private val _defaultUseText = MutableStateFlow(true)
    val defaultUseText: Flow<Boolean> = _defaultUseText.asStateFlow()
    
    // execute前置命令开关
    private val _executePrefixEnabled = MutableStateFlow(false)
    val executePrefixEnabled: Flow<Boolean> = _executePrefixEnabled.asStateFlow()
    
    // separator使用文本组件开关
    private val _separatorAsTextComponent = MutableStateFlow(false)
    val separatorAsTextComponent: Flow<Boolean> = _separatorAsTextComponent.asStateFlow()

    /** execute 前置框的文本内容（默认空）。 */
    private val _executePrefixInput = MutableStateFlow("")
    val executePrefixInput: Flow<String> = _executePrefixInput.asStateFlow()

    /** 基岩版独有 § 颜色码是否转成 Java 的精确 RGB color（默认开）。 */
    private val _bedrockColorToRgb = MutableStateFlow(true)
    val bedrockColorToRgb: Flow<Boolean> = _bedrockColorToRgb.asStateFlow()

    /** 目标选择器参数对 as 是否敏感（默认是）。 */
    private val _asSensitive = MutableStateFlow(true)
    val asSensitive: Flow<Boolean> = _asSensitive.asStateFlow()

    /** 是否允许用“临时 tag + 多命令”表达单条 execute 链无法表达的条件（默认否）。 */
    private val _allowMultiCmdTag = MutableStateFlow(false)
    val allowMultiCmdTag: Flow<Boolean> = _allowMultiCmdTag.asStateFlow()

    /** 简单 translate 嵌套：消息框显示可点击的 TranslateN 令牌（默认开）。 */
    private val _simpleTranslateNesting = MutableStateFlow(true)
    val simpleTranslateNesting: Flow<Boolean> = _simpleTranslateNesting.asStateFlow()

    /** 多命令 tag 输出按命令方块链锚定到第一块（默认开）。 */
    private val _chainAnchorEnabled = MutableStateFlow(true)
    val chainAnchorEnabled: Flow<Boolean> = _chainAnchorEnabled.asStateFlow()

    /** 目标版本（配置文件里输入；-1 = 最新）。 */
    private val _targetVersion = MutableStateFlow("-1")
    val targetVersion: Flow<String> = _targetVersion.asStateFlow()

    /** 新旧版本差异策略：默认"新版"（数据组件）。 */
    private val _nbtSyntax = MutableStateFlow(NBT_SYNTAX_MODERN)
    val nbtSyntax: Flow<String> = _nbtSyntax.asStateFlow()
    
    // 历史记录存储目录URI
    private val _historyStorageUri = MutableStateFlow<String?>(null)
    val historyStorageUri: Flow<String?> = _historyStorageUri.asStateFlow()
    
    // 历史记录存储文件名
    private val _historyStorageFilename = MutableStateFlow(DEFAULT_HISTORY_FILENAME)
    val historyStorageFilename: Flow<String> = _historyStorageFilename.asStateFlow()
    
    /**
     * 初始化配置
     */
    suspend fun init() {
        loadConfig()
    }
    
    /**
     * 加载配置
     * @return 加载后的设置值对象
     */
    suspend fun loadConfig(): LoadedSettings {
        return withContext(Dispatchers.IO) {
            try {
                val configFile = File(context.filesDir, CONFIG_FILENAME)
                if (!configFile.exists()) {
                    return@withContext LoadedSettings(
                        mnHandlingMode = _mnHandlingMode.value,
                        mnMixedMode = _mnMixedMode.value,
                        mnCFEnabled = _mnCFEnabled.value,
                        javaBedrockMixedMode = _javaBedrockMixedMode.value,
                        defaultUseText = _defaultUseText.value,
                        executePrefixEnabled = _executePrefixEnabled.value,
                        separatorAsTextComponent = _separatorAsTextComponent.value,
                        nbtSyntax = _nbtSyntax.value,
                        executePrefixInput = _executePrefixInput.value,
                        bedrockColorToRgb = _bedrockColorToRgb.value,
                        asSensitive = _asSensitive.value,
                        allowMultiCmdTag = _allowMultiCmdTag.value,
                        simpleTranslateNesting = _simpleTranslateNesting.value,
                        chainAnchorEnabled = _chainAnchorEnabled.value,
                        targetVersion = _targetVersion.value,
                        historyStorageUri = _historyStorageUri.value,
                        historyStorageFilename = _historyStorageFilename.value
                    )
                }
                
                val json = configFile.readText()
                importSettingsFromJson(json)
                
                // 返回加载后的设置值
                LoadedSettings(
                    mnHandlingMode = _mnHandlingMode.value,
                    mnMixedMode = _mnMixedMode.value,
                    mnCFEnabled = _mnCFEnabled.value,
                    javaBedrockMixedMode = _javaBedrockMixedMode.value,
                    defaultUseText = _defaultUseText.value,
                    executePrefixEnabled = _executePrefixEnabled.value,
                    separatorAsTextComponent = _separatorAsTextComponent.value,
                    nbtSyntax = _nbtSyntax.value,
                    executePrefixInput = _executePrefixInput.value,
                    bedrockColorToRgb = _bedrockColorToRgb.value,
                    asSensitive = _asSensitive.value,
                    allowMultiCmdTag = _allowMultiCmdTag.value,
                    simpleTranslateNesting = _simpleTranslateNesting.value,
                    chainAnchorEnabled = _chainAnchorEnabled.value,
                    targetVersion = _targetVersion.value,
                    historyStorageUri = _historyStorageUri.value,
                    historyStorageFilename = _historyStorageFilename.value
                )
            } catch (e: Exception) {
                // 加载失败，返回当前值
                LoadedSettings(
                    mnHandlingMode = _mnHandlingMode.value,
                    mnMixedMode = _mnMixedMode.value,
                    mnCFEnabled = _mnCFEnabled.value,
                    javaBedrockMixedMode = _javaBedrockMixedMode.value,
                    defaultUseText = _defaultUseText.value,
                    executePrefixEnabled = _executePrefixEnabled.value,
                    separatorAsTextComponent = _separatorAsTextComponent.value,
                    nbtSyntax = _nbtSyntax.value,
                    executePrefixInput = _executePrefixInput.value,
                    bedrockColorToRgb = _bedrockColorToRgb.value,
                    asSensitive = _asSensitive.value,
                    allowMultiCmdTag = _allowMultiCmdTag.value,
                    simpleTranslateNesting = _simpleTranslateNesting.value,
                    chainAnchorEnabled = _chainAnchorEnabled.value,
                    targetVersion = _targetVersion.value,
                    historyStorageUri = _historyStorageUri.value,
                    historyStorageFilename = _historyStorageFilename.value
                )
            }
        }
    }
    
    /**
     * 加载后的设置值
     */
    data class LoadedSettings(
        val mnHandlingMode: Boolean,
        val mnMixedMode: Boolean,
        val mnCFEnabled: Boolean,
        val javaBedrockMixedMode: Boolean,
        val defaultUseText: Boolean,
        val executePrefixEnabled: Boolean,
        val separatorAsTextComponent: Boolean,
        val nbtSyntax: String,
        val executePrefixInput: String,
        val bedrockColorToRgb: Boolean,
        val asSensitive: Boolean,
        val allowMultiCmdTag: Boolean,
        val simpleTranslateNesting: Boolean,
        val chainAnchorEnabled: Boolean,
        val targetVersion: String,
        val historyStorageUri: String?,
        val historyStorageFilename: String
    )
    
    /**
     * 保存配置
     */
    suspend fun saveConfig(): Boolean {
        return withContext(Dispatchers.IO) {
            try {
                val configFile = File(context.filesDir, CONFIG_FILENAME)
                configFileMutex.withLock {
                    // 快照必须在锁内取，否则会和 HistoryRepository 的合并写互相覆盖
                    writeFileAtomically(configFile, exportSettingsAsJson())
                }
                true
            } catch (e: Exception) {
                false
            }
        }
    }
    
    /**
     * 从 JSON 字符串导入配置
     */
    private suspend fun importSettingsFromJson(jsonString: String): Boolean {
        return withContext(Dispatchers.IO) {
            try {
                val mnHandlingMode = extractJsonValue(jsonString, KEY_MN_HANDLING_MODE) ?: VALUE_MODE_FONT
                val mnMixedMode = extractJsonValue(jsonString, KEY_MN_MIXED_MODE) == "true"
                val mnCfEnabled = extractJsonValue(jsonString, KEY_MN_CF_ENABLED) == "true"
                val javaBedrockMixedMode = extractJsonValue(jsonString, KEY_JAVA_BEDROCK_MIXED_MODE) == "true"
                val defaultUseText = extractJsonValue(jsonString, KEY_DEFAULT_USE_TEXT) != "false"
                val executePrefixEnabled = extractJsonValue(jsonString, KEY_EXECUTE_PREFIX_ENABLED) == "true"
                // 默认false，缺失该键时必须按false处理，不能用!=判断
                val separatorAsTextComponent = extractJsonValue(jsonString, KEY_SEPARATOR_AS_TEXT_COMPONENT) == "true"
                // 默认"新版"；非法值一律回落成"新版"
                val nbtSyntax = extractJsonValue(jsonString, KEY_NBT_SYNTAX)
                    ?.takeIf { it in listOf(NBT_SYNTAX_MODERN, NBT_SYNTAX_MODERN_PRE_1_21_5, NBT_SYNTAX_LEGACY, NBT_SYNTAX_FOLLOW) }
                    ?: NBT_SYNTAX_MODERN
                val historyStorageUri = extractJsonValue(jsonString, KEY_HISTORY_STORAGE_URI) ?: ""
                val rawFilename = extractJsonValue(jsonString, KEY_HISTORY_STORAGE_FILENAME) ?: DEFAULT_HISTORY_FILENAME
                val historyStorageFilename = rawFilename.trim().replace("\"", "").replace("/", "").replace("\\", "")
                val executePrefixInput = extractJsonValue(jsonString, KEY_EXECUTE_PREFIX_INPUT) ?: ""
                val bedrockColorToRgb = extractJsonValue(jsonString, KEY_BEDROCK_COLOR_TO_RGB) != "false"
                val asSensitive = extractJsonValue(jsonString, KEY_AS_SENSITIVE) != "false"
                val allowMultiCmdTag = extractJsonValue(jsonString, KEY_ALLOW_MULTI_CMD_TAG) == "true"
                val simpleTranslateNesting = extractJsonValue(jsonString, KEY_SIMPLE_TRANSLATE_NESTING) != "false"
                val chainAnchorEnabled = extractJsonValue(jsonString, KEY_CHAIN_ANCHOR_ENABLED) != "false"
                // -1 = 最新；其余必须能被 VersionSpec 解析，否则回落 -1
                val rawTargetVersion = extractJsonValue(jsonString, KEY_TARGET_VERSION)
                val targetVersion = when {
                    rawTargetVersion == null -> "-1"
                    rawTargetVersion.isBlank() -> ""
                    rawTargetVersion == "-1" || com.tellraw.app.model.VersionSpec.parse(rawTargetVersion) != null -> rawTargetVersion
                    else -> "-1"
                }
                
                _mnHandlingMode.value = mnHandlingMode == VALUE_MODE_FONT
                _mnMixedMode.value = mnMixedMode
                _mnCFEnabled.value = mnCfEnabled
                _javaBedrockMixedMode.value = javaBedrockMixedMode
                _defaultUseText.value = defaultUseText
                _executePrefixEnabled.value = executePrefixEnabled
                _separatorAsTextComponent.value = separatorAsTextComponent
                _nbtSyntax.value = nbtSyntax
                _executePrefixInput.value = executePrefixInput
                _bedrockColorToRgb.value = bedrockColorToRgb
                _asSensitive.value = asSensitive
                _allowMultiCmdTag.value = allowMultiCmdTag
                _simpleTranslateNesting.value = simpleTranslateNesting
                _chainAnchorEnabled.value = chainAnchorEnabled
                _targetVersion.value = targetVersion
                _historyStorageUri.value = historyStorageUri.takeIf { it.isNotEmpty() }
                _historyStorageFilename.value = historyStorageFilename
                
                true
            } catch (e: Exception) {
                false
            }
        }
    }
    
    /**
     * 导出配置为 JSON 字符串
     */
    private fun exportSettingsAsJson(): String {
        val mnHandlingMode = if (_mnHandlingMode.value) VALUE_MODE_FONT else VALUE_MODE_COLOR
        val mnMixedMode = _mnMixedMode.value
        val mnCfEnabled = _mnCFEnabled.value
        val javaBedrockMixedMode = _javaBedrockMixedMode.value
        val defaultUseText = _defaultUseText.value
        val executePrefixEnabled = _executePrefixEnabled.value
        val separatorAsTextComponent = _separatorAsTextComponent.value
        val nbtSyntax = _nbtSyntax.value
        val executePrefixInput = _executePrefixInput.value
        val bedrockColorToRgb = _bedrockColorToRgb.value
        val asSensitive = _asSensitive.value
        val allowMultiCmdTag = _allowMultiCmdTag.value
        val simpleTranslateNesting = _simpleTranslateNesting.value
        val chainAnchorEnabled = _chainAnchorEnabled.value
        val targetVersion = _targetVersion.value
        val historyStorageUri = _historyStorageUri.value ?: ""
        val historyStorageFilename = _historyStorageFilename.value
        
        return """
            {
              "$KEY_MN_HANDLING_MODE": "${jsonEscape(mnHandlingMode)}",
              "$KEY_MN_MIXED_MODE": $mnMixedMode,
              "$KEY_MN_CF_ENABLED": $mnCfEnabled,
              "$KEY_JAVA_BEDROCK_MIXED_MODE": $javaBedrockMixedMode,
              "$KEY_DEFAULT_USE_TEXT": $defaultUseText,
              "$KEY_EXECUTE_PREFIX_ENABLED": $executePrefixEnabled,
              "$KEY_SEPARATOR_AS_TEXT_COMPONENT": $separatorAsTextComponent,
              "$KEY_NBT_SYNTAX": "${jsonEscape(nbtSyntax)}",
              "$KEY_EXECUTE_PREFIX_INPUT": "${jsonEscape(executePrefixInput)}",
              "$KEY_BEDROCK_COLOR_TO_RGB": $bedrockColorToRgb,
              "$KEY_AS_SENSITIVE": $asSensitive,
              "$KEY_ALLOW_MULTI_CMD_TAG": $allowMultiCmdTag,
              "$KEY_SIMPLE_TRANSLATE_NESTING": $simpleTranslateNesting,
              "$KEY_CHAIN_ANCHOR_ENABLED": $chainAnchorEnabled,
              "$KEY_TARGET_VERSION": "${jsonEscape(targetVersion)}",
              "$KEY_HISTORY_STORAGE_URI": "${jsonEscape(historyStorageUri)}",
              "$KEY_HISTORY_STORAGE_FILENAME": "${jsonEscape(historyStorageFilename)}"
            }
        """.trimIndent()
    }
    
    /**
     * 从 JSON 字符串中提取值
     */
    private fun extractJsonValue(jsonString: String, key: String): String? =
        extractConfigValue(jsonString, key)

    // §m§n处理模式相关方法
    
    /**
     * 获取§m§n处理模式
     * @return true表示使用字体方式，false表示使用颜色代码方式
     */
    suspend fun getMNHandlingMode(): Boolean {
        return _mnHandlingMode.value
    }
    
    /**
     * 设置§m§n处理模式
     * @param useFontMode true表示使用字体方式，false表示使用颜色代码方式
     */
    suspend fun setMNHandlingMode(useFontMode: Boolean) {
        _mnHandlingMode.value = useFontMode
        saveConfig()
    }
    
    /**
     * 获取混合模式开关
     * @return true表示混合模式开启，false表示关闭
     */
    suspend fun getMNMixedMode(): Boolean {
        return _mnMixedMode.value
    }
    
    /**
     * 设置混合模式开关
     * @param enabled true表示开启混合模式，false表示关闭
     */
    suspend fun setMNMixedMode(enabled: Boolean) {
        _mnMixedMode.value = enabled
        saveConfig()
    }
    
    /**
     * 获取§m/§n_c/f设置
     * @return true表示启用_c/_f后缀，false表示禁用
     */
    suspend fun getMNCFEnabled(): Boolean {
        return _mnCFEnabled.value
    }
    
    /**
     * 设置§m/§n_c/f开关
     * @param enabled true表示启用_c/_f后缀，false表示禁用
     */
    suspend fun setMNCFEnabled(enabled: Boolean) {
        _mnCFEnabled.value = enabled
        saveConfig()
    }
    
    /**
     * 获取JAVA/基岩混合模式开关
     * @return true表示开启混合模式，false表示关闭
     */
    suspend fun getJavaBedrockMixedMode(): Boolean {
        return _javaBedrockMixedMode.value
    }
    
    /**
     * 设置JAVA/基岩混合模式开关
     * @param enabled true表示开启混合模式，false表示关闭
     */
    suspend fun setJavaBedrockMixedMode(enabled: Boolean) {
        _javaBedrockMixedMode.value = enabled
        saveConfig()
    }
    
    /**
     * 获取默认使用text文本组件开关
     * @return true表示默认使用text文本组件，false表示不使用
     */
    suspend fun getDefaultUseText(): Boolean {
        return _defaultUseText.value
    }
    
    /**
     * 设置默认使用text文本组件开关
     * @param enabled true表示默认使用text文本组件，false表示不使用
     */
    suspend fun setDefaultUseText(enabled: Boolean) {
        _defaultUseText.value = enabled
        saveConfig()
    }
    
    /**
     * 获取execute前置命令开关
     * @return true表示启用execute前置命令，false表示不启用
     */
    suspend fun getExecutePrefixEnabled(): Boolean {
        return _executePrefixEnabled.value
    }
    
    /**
     * 设置execute前置命令开关
     * @param enabled true表示启用execute前置命令，false表示不启用
     */
    suspend fun setExecutePrefixEnabled(enabled: Boolean) {
        _executePrefixEnabled.value = enabled
        saveConfig()
    }
    
    /**
     * 获取separator使用文本组件开关
     * @return true表示separator使用文本组件，false表示使用纯字符串
     */
    suspend fun getSeparatorAsTextComponent(): Boolean {
        return _separatorAsTextComponent.value
    }

    /** 读取"新旧版本差异"策略（modern / legacy / follow）。 */
    fun getNbtSyntax(): String {
        return _nbtSyntax.value
    }
    
    /**
     * 设置separator使用文本组件开关
     * @param enabled true表示separator使用文本组件，false表示使用纯字符串
     */
    suspend fun setSeparatorAsTextComponent(enabled: Boolean) {
        _separatorAsTextComponent.value = enabled
        saveConfig()
    }

    /** 设置"新旧版本差异"策略（modern / legacy / follow）。 */
    suspend fun setNbtSyntax(value: String) {
        _nbtSyntax.value = value
        saveConfig()
    }

    /** execute 前置框的文本内容。 */
    fun getExecutePrefixInput(): String {
        return _executePrefixInput.value
    }

    /** 保存 execute 前置框的文本内容。 */
    suspend fun setExecutePrefixInput(value: String) {
        _executePrefixInput.value = value
        saveConfig()
    }

    /** 基岩版独有 § 颜色码 -> Java 精确 RGB（默认开）。 */
    fun getBedrockColorToRgb(): Boolean = _bedrockColorToRgb.value

    suspend fun setBedrockColorToRgb(enabled: Boolean) {
        _bedrockColorToRgb.value = enabled
        saveConfig()
    }

    /** 目标选择器参数对 as 是否敏感（默认 true）。 */
    fun getAsSensitive(): Boolean = _asSensitive.value

    suspend fun setAsSensitive(enabled: Boolean) {
        _asSensitive.value = enabled
        saveConfig()
    }

    /** 是否允许“临时 tag + 多命令”方案（默认 false）。 */
    fun getAllowMultiCmdTag(): Boolean = _allowMultiCmdTag.value

    suspend fun setAllowMultiCmdTag(enabled: Boolean) {
        _allowMultiCmdTag.value = enabled
        saveConfig()
    }

    fun getSimpleTranslateNesting(): Boolean = _simpleTranslateNesting.value

    suspend fun setSimpleTranslateNesting(enabled: Boolean) {
        _simpleTranslateNesting.value = enabled
        saveConfig()
    }

    fun getChainAnchorEnabled(): Boolean = _chainAnchorEnabled.value

    suspend fun setChainAnchorEnabled(enabled: Boolean) {
        _chainAnchorEnabled.value = enabled
        saveConfig()
    }

    /** 目标版本（-1 = 最新）。 */
    fun getTargetVersion(): String = _targetVersion.value

    suspend fun setTargetVersion(value: String) {
        _targetVersion.value = value
        saveConfig()
    }
    
    // 历史记录存储相关方法
    
    /**
     * 获取历史记录存储目录URI
     */
    suspend fun getHistoryStorageUri(): String? {
        return _historyStorageUri.value
    }
    
    /**
     * 设置历史记录存储目录URI
     */
    suspend fun setHistoryStorageUri(uri: String) {
        _historyStorageUri.value = uri.takeIf { it.isNotEmpty() }
        saveConfig()
    }
    
    /**
     * 获取历史记录存储文件名
     */
    suspend fun getHistoryStorageFilename(): String {
        return _historyStorageFilename.value
    }
    
    /**
     * 设置历史记录存储文件名
     */
    suspend fun setHistoryStorageFilename(filename: String) {
        val cleanFilename = filename.trim().replace("\"", "").replace("/", "").replace("\\", "")
        _historyStorageFilename.value = cleanFilename.takeIf { it.isNotEmpty() } ?: DEFAULT_HISTORY_FILENAME
        saveConfig()
    }
    
    /**
     * 清除历史记录存储设置
     */
    suspend fun clearHistoryStorageSettings() {
        _historyStorageUri.value = null
        _historyStorageFilename.value = DEFAULT_HISTORY_FILENAME
        saveConfig()
    }
}
/** 配置文件里的字符串值必须转义，否则引号/反斜杠/换行会破坏整个 JSON。 */
internal fun jsonEscape(value: String): String {
    val sb = StringBuilder(value.length + 8)
    for (c in value) {
        when (c) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            '\b' -> sb.append("\\b")
            '\u000C' -> sb.append("\\f")
            else -> if (c < ' ') sb.append("\\u%04x".format(c.code)) else sb.append(c)
        }
    }
    return sb.toString()
}

internal fun jsonUnescape(value: String): String {
    if ('\\' !in value) return value
    val sb = StringBuilder(value.length)
    var i = 0
    while (i < value.length) {
        val c = value[i]
        if (c != '\\' || i + 1 >= value.length) {
            sb.append(c)
            i++
            continue
        }
        when (val n = value[i + 1]) {
            '"' -> sb.append('"')
            '\\' -> sb.append('\\')
            '/' -> sb.append('/')
            'b' -> sb.append('\b')
            'f' -> sb.append('\u000C')
            'n' -> sb.append('\n')
            'r' -> sb.append('\r')
            't' -> sb.append('\t')
            'u' -> {
                val code = if (i + 5 < value.length) {
                    value.substring(i + 2, i + 6).toIntOrNull(16)
                } else null
                if (code != null) {
                    sb.append(code.toChar())
                    i += 6
                    continue
                }
                sb.append(n)
            }
            else -> sb.append(n)
        }
        i += 2
    }
    return sb.toString()
}

/** 读取配置中的单个键；字符串值支持转义，布尔/数字按未加引号处理。 */
internal fun extractConfigValue(jsonString: String, key: String): String? {
    val quoted = Regex("\"${Regex.escape(key)}\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
        .find(jsonString)
    if (quoted != null) return jsonUnescape(quoted.groupValues[1]).trim()
    val raw = Regex("\"${Regex.escape(key)}\"\\s*:\\s*([^,\\s}]+)")
        .find(jsonString)
    return raw?.groupValues?.get(1)?.trim()
}


/** 设置/历史共用 tellraw_config.json，写入必须串行且原子，避免互相清空或断电留下半截文件。 */
internal val configFileMutex = Mutex()

internal fun writeFileAtomically(target: File, content: String) {
    val tmp = File(target.parentFile, target.name + ".tmp")
    tmp.writeText(content)
    if (!tmp.renameTo(target)) {
        target.writeText(content)
        tmp.delete()
    }
}
