package com.tellraw.app.ui.viewmodel

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tellraw.app.MainActivity
import com.tellraw.app.R
import com.tellraw.app.data.repository.HistoryItem
import com.tellraw.app.data.repository.HistoryRepository
import com.tellraw.app.data.repository.SettingsRepository
import com.tellraw.app.data.repository.VersionCheckRepository
import com.tellraw.app.data.remote.GithubRelease
import com.tellraw.app.model.SelectorType
import com.tellraw.app.util.CommandInputParser
import com.tellraw.app.util.ConditionalRawtextConverter
import com.tellraw.app.util.ExecuteConverter
import com.tellraw.app.util.SelectorConverter
import com.tellraw.app.util.TextFormatter
import com.tellraw.app.util.TextComponentHelper
import com.tellraw.app.util.WithArgCodec
import com.tellraw.app.util.WithArgDraft
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import javax.inject.Inject

@HiltViewModel
class TellrawViewModel @Inject constructor(
    private val versionCheckRepository: VersionCheckRepository,
    private val settingsRepository: SettingsRepository,
    private val historyRepository: HistoryRepository,
    @Suppress("StaticFieldLeak")
    @ApplicationContext private val applicationContext: Context  // 注入Application Context，不会造成内存泄漏
) : ViewModel() {
    
    private val _selectorInput = MutableStateFlow("")
    val selectorInput: StateFlow<String> = _selectorInput.asStateFlow()
    
    private val _messageInput = MutableStateFlow("")  // 前台显示的纯文本（不包含标记符）
    val messageInput: StateFlow<String> = _messageInput.asStateFlow()
    
    private val _messageInputWithMarkers = MutableStateFlow("")  // 后台存储的带标记符文本
    val messageInputWithMarkers: StateFlow<String> = _messageInputWithMarkers.asStateFlow()
    
    private val _javaCommand = MutableStateFlow("")
    val javaCommand: StateFlow<String> = _javaCommand.asStateFlow()
    
    private val _bedrockCommand = MutableStateFlow("")
    val bedrockCommand: StateFlow<String> = _bedrockCommand.asStateFlow()
    
    private val _warnings = MutableStateFlow<List<String>>(emptyList())
    val warnings: StateFlow<List<String>> = _warnings.asStateFlow()
    
    private val _selectorType = MutableStateFlow(SelectorType.UNIVERSAL)
    val selectorType: StateFlow<SelectorType> = _selectorType.asStateFlow()
    
    private val _useJavaFontStyle = MutableStateFlow(true)
    val useJavaFontStyle: StateFlow<Boolean> = _useJavaFontStyle.asStateFlow()
    
    private val _mnMixedMode = MutableStateFlow(false)
    val mnMixedMode: StateFlow<Boolean> = _mnMixedMode.asStateFlow()
    
    private val _mnCFEnabled = MutableStateFlow(false)
    val mnCFEnabled: StateFlow<Boolean> = _mnCFEnabled.asStateFlow()
    
    private val _javaBedrockMixedMode = MutableStateFlow(false)
    val javaBedrockMixedMode: StateFlow<Boolean> = _javaBedrockMixedMode.asStateFlow()
    
    private val _defaultUseText = MutableStateFlow(true)
    val defaultUseText: StateFlow<Boolean> = _defaultUseText.asStateFlow()
    
    private val _executePrefixEnabled = MutableStateFlow(false)
    val executePrefixEnabled: StateFlow<Boolean> = _executePrefixEnabled.asStateFlow()
    
    // 新旧版本差异的统一策略（need/新旧版本差异规范.txt）：modern / legacy / follow
    private val _nbtSyntax = MutableStateFlow("modern")
    val nbtSyntax: StateFlow<String> = _nbtSyntax.asStateFlow()

    // 新旧写法混用（tag: 与 components:）时的"问一嘴"对话框（版本差异规范 2.4）
    private val _showSyntaxMixedDialog = MutableStateFlow(false)
    val showSyntaxMixedDialog: StateFlow<Boolean> = _showSyntaxMixedDialog.asStateFlow()

    /** 用户在对话框里做的选择，只对**当前输入**生效（输入变化时清掉）。 */
    private var syntaxOverride: com.tellraw.app.util.VersionDiff.NbtSyntax? = null

    /** 上一次"混用"是否已经问过（只在"从没混用 -> 出现混用"这一刻问一次，避免打字时反复弹）。 */
    private var syntaxMixAsked = false

    // execute 前置命令输入框的内容（需求七.1：与消息文本框分开，避免"玩家文本本身就是 execute"的歧义）
    private val _executePrefixInput = MutableStateFlow("")
    val executePrefixInput: StateFlow<String> = _executePrefixInput.asStateFlow()
    private var executePrefixSaveJob: Job? = null
    private var executePrefixPersisted = ""

    /** 非 updateExecutePrefix 路径写入前缀时，取消旧防抖任务并立即持久化，避免旧输入稍后覆盖新值。 */
    private fun persistExecutePrefixNow(prefix: String) {
        executePrefixSaveJob?.cancel()
        executePrefixSaveJob = null
        executePrefixPersisted = prefix
        viewModelScope.launch { settingsRepository.setExecutePrefixInput(prefix) }
    }
    
    private val _separatorAsTextComponent = MutableStateFlow(false)
    val separatorAsTextComponent: StateFlow<Boolean> = _separatorAsTextComponent.asStateFlow()

    /** 基岩独有 § 颜色码 -> Java 精确 RGB（默认开）。 */
    private val _bedrockColorToRgb = MutableStateFlow(true)
    val bedrockColorToRgb: StateFlow<Boolean> = _bedrockColorToRgb.asStateFlow()

    private val _asSensitive = MutableStateFlow(true)
    val asSensitive: StateFlow<Boolean> = _asSensitive.asStateFlow()
    private val _allowMultiCmdTag = MutableStateFlow(false)
    val allowMultiCmdTag: StateFlow<Boolean> = _allowMultiCmdTag.asStateFlow()

    private val _simpleTranslateNesting = MutableStateFlow(true)
    val simpleTranslateNesting: StateFlow<Boolean> = _simpleTranslateNesting.asStateFlow()

    private val _chainAnchorEnabled = MutableStateFlow(true)
    val chainAnchorEnabled: StateFlow<Boolean> = _chainAnchorEnabled.asStateFlow()

    private val _simpleTranslateWarnings = MutableStateFlow<List<String>>(emptyList())
    private val _simpleBlockActive = MutableStateFlow(false)
    val simpleBlockActive: StateFlow<Boolean> = _simpleBlockActive.asStateFlow()
    private var _simpleBlockJson: String = ""
    /** Simpler 为了编辑 token 临时关掉 defaultUseText；移除时恢复。 */
    private var simpleForcedTextMode = false

    private fun setSimpleBlockJson(value: String) {
        _simpleBlockJson = value
        _simpleBlockActive.value = value.isNotBlank()
    }

    /** 目标版本（配置文件输入；-1 = 最新）。 */
    private val _targetVersion = MutableStateFlow("-1")
    val targetVersion: StateFlow<String> = _targetVersion.asStateFlow()

    // V2：输入不被最新版支持时的"同版本 vs 最新版"弹窗
    private val _showVersionChoiceDialog = MutableStateFlow(false)
    val showVersionChoiceDialog: StateFlow<Boolean> = _showVersionChoiceDialog.asStateFlow()
    private val _versionChoiceReason = MutableStateFlow("")
    val versionChoiceReason: StateFlow<String> = _versionChoiceReason.asStateFlow()
    private var versionOverride: com.tellraw.app.model.VersionSpec? = null
    private var versionChoiceAsked = false
    private var pendingRemovedSuggestion: com.tellraw.app.model.VersionSpec? = null

    // D4：整条命令 / 裸 JSON 转换
    private val _showRawConvertDialog = MutableStateFlow(false)
    val showRawConvertDialog: StateFlow<Boolean> = _showRawConvertDialog.asStateFlow()
    private val _rawConvertInput = MutableStateFlow("")
    val rawConvertInput: StateFlow<String> = _rawConvertInput.asStateFlow()
    private val _rawConvertJava = MutableStateFlow("")
    val rawConvertJava: StateFlow<String> = _rawConvertJava.asStateFlow()
    private val _rawConvertBedrock = MutableStateFlow("")
    val rawConvertBedrock: StateFlow<String> = _rawConvertBedrock.asStateFlow()
    private val _rawConvertWarnings = MutableStateFlow<List<String>>(emptyList())
    val rawConvertWarnings: StateFlow<List<String>> = _rawConvertWarnings.asStateFlow()
    
    // 文本组件选择相关状态
    private val _selectedTextComponent = MutableStateFlow<TextComponentHelper.ComponentType?>(null)
    val selectedTextComponent: StateFlow<TextComponentHelper.ComponentType?> = _selectedTextComponent.asStateFlow()
    
    // 光标位置状态（用于保持用户的光标位置）
    private val _cursorPosition = MutableStateFlow(0)
    val cursorPosition: StateFlow<Int> = _cursorPosition.asStateFlow()
    
    private val _expandedSubComponents = MutableStateFlow<Set<String>>(emptySet())
    val expandedSubComponents: StateFlow<Set<String>> = _expandedSubComponents.asStateFlow()
    
    private val _selectedSubComponent = MutableStateFlow<TextComponentHelper.SubComponentType?>(null)
    val selectedSubComponent: StateFlow<TextComponentHelper.SubComponentType?> = _selectedSubComponent.asStateFlow()
    
    // translate 的 with 参数可视化构造器
    private val _withBuilderState = MutableStateFlow<WithBuilderState?>(null)
    val withBuilderState: StateFlow<WithBuilderState?> = _withBuilderState.asStateFlow()
    
    // 当前光标位置的组件类型（用于悬停显示）
    private val _hoveredComponentType = MutableStateFlow<TextComponentHelper.ComponentType?>(null)
    val hoveredComponentType: StateFlow<TextComponentHelper.ComponentType?> = _hoveredComponentType.asStateFlow()
    
    // 当前光标位置的组件内容（用于悬停显示）
    private val _hoveredComponentContent = MutableStateFlow<String?>(null)
    val hoveredComponentContent: StateFlow<String?> = _hoveredComponentContent.asStateFlow()
    
    // 初始化标志，防止在屏幕旋转时重复初始化
    private var isInitialized = false
    
    // 在构造函数中初始化配置
    init {
        loadConfiguration()
    }
    
    /**
     * 加载配置（从JSON文件）
     */
    private fun loadConfiguration() {
        if (isInitialized) {
            return
        }
        isInitialized = true
        
        initializeVersionCheck()
        viewModelScope.launch {
            // 从JSON文件加载配置并获取设置值
            val loadedSettings = settingsRepository.loadConfig()
            
            // 检查历史记录存储设置，如果配置了存储位置但没有权限，则清空设置
            val historyStorageUri = loadedSettings.historyStorageUri
            // 权限暂时缺失时保留用户配置的目录，等待重新授权；不能直接清空导致配置永久丢失。
            _historyStorageUri.value = historyStorageUri
            if (historyStorageUri != null && !hasStoragePermission()) {
                _warnings.value = _warnings.value + "历史记录目录已配置，但当前没有存储权限；请重新授权后再写入/读取历史"
            }
            
            // 处理配置文件中的互斥逻辑：混合模式与 §m/§n_c/f 互斥；
            // 只有两个同时为真（旧配置/手工改坏）时才退回"选择§m/§n的处理"，
            // 不能把用户正常保存的单项开关在启动时清掉。
            val mnHandlingMode = loadedSettings.mnHandlingMode
            val mixedMode = loadedSettings.mnMixedMode
            val cfEnabled = loadedSettings.mnCFEnabled
            
            when {
                mixedMode && cfEnabled -> {
                    // 两个互斥项同时开启：只保留"选择§m/§n的处理"
                    settingsRepository.setMNMixedMode(false)
                    settingsRepository.setMNCFEnabled(false)
                    _mnMixedMode.value = false
                    _mnCFEnabled.value = false
                    // 保留原有的mn_handling_mode
                    _useJavaFontStyle.value = mnHandlingMode
                }
                mixedMode -> {
                    // 只开启混合模式
                    _mnMixedMode.value = true
                    _mnCFEnabled.value = false
                    _useJavaFontStyle.value = true // 默认值，但UI中不显示
                }
                cfEnabled -> {
                    // 只开启§m/§n_c/f
                    _mnMixedMode.value = false
                    _mnCFEnabled.value = true
                    _useJavaFontStyle.value = true // 默认值，但UI中不显示
                }
                else -> {
                    // 都没开启时，使用原有的mn_handling_mode
                    _mnMixedMode.value = false
                    _mnCFEnabled.value = false
                    _useJavaFontStyle.value = mnHandlingMode
                }
            }
            
            // 加载JAVA/基岩混合模式（同时恢复合并逻辑，否则重启后行为变化）
            _javaBedrockMixedMode.value = loadedSettings.javaBedrockMixedMode
            SelectorConverter.setMergeLogicMode(loadedSettings.javaBedrockMixedMode)
            
            // 加载默认使用text文本组件设置
            _defaultUseText.value = loadedSettings.defaultUseText
            
            // 加载execute前置命令设置
            _executePrefixEnabled.value = loadedSettings.executePrefixEnabled
            _executePrefixInput.value = loadedSettings.executePrefixInput
            executePrefixPersisted = loadedSettings.executePrefixInput
            _nbtSyntax.value = loadedSettings.nbtSyntax
            
            // 加载separator使用文本组件设置
            _separatorAsTextComponent.value = loadedSettings.separatorAsTextComponent
            _bedrockColorToRgb.value = loadedSettings.bedrockColorToRgb
            _asSensitive.value = loadedSettings.asSensitive
            _allowMultiCmdTag.value = loadedSettings.allowMultiCmdTag
            _simpleTranslateNesting.value = loadedSettings.simpleTranslateNesting
            _chainAnchorEnabled.value = loadedSettings.chainAnchorEnabled
            _targetVersion.value = loadedSettings.targetVersion
            
            // 加载历史记录文件名
            _historyStorageFilename.value = loadedSettings.historyStorageFilename
            
            // 加载历史记录
            historyRepository.init()
            // 配置加载完成后再生成一次，避免恢复的草稿/恢复的输入仍按默认设置生成
            generateCommands()
        }
    }
    
    /**
     * 初始化版本检查和加载设置（保留向后兼容）
     */
    fun initialize() {
        loadConfiguration()
    }
    
    /**
     * 检查是否有存储权限
     */
    private fun hasStoragePermission(): Boolean {
        return if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            // 与 MainActivity 保持一致：按路径读写外部存储需要“所有文件访问”
            android.os.Environment.isExternalStorageManager()
        } else {
            // Android 10及以下需要检查存储权限
            ContextCompat.checkSelfPermission(
                applicationContext,
                android.Manifest.permission.READ_EXTERNAL_STORAGE
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(
                applicationContext,
                android.Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        }
    }
    
    private val _showMNDialog = MutableStateFlow<String?>(null)
    val showMNDialog: StateFlow<String?> = _showMNDialog.asStateFlow()
    
    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()
    
    // 跟踪§m和§n的使用次数
    private val _mCodeCount = MutableStateFlow(0)
    val mCodeCount: StateFlow<Int> = _mCodeCount.asStateFlow()
    
    private val _nCodeCount = MutableStateFlow(0)
    val nCodeCount: StateFlow<Int> = _nCodeCount.asStateFlow()
    
    // 上一次的消息内容，用于检测新增的§m和§n
    private var lastMessageContent = ""
    
    // 后台存储的消息（混合模式下转换为§m_f/§m_c/§n_f/§n_c）
    private var backendMessageContent = ""
    
    // frontendMessage中§m/§n的位置映射（混合模式下使用）
    // 记录每个§m/§n在frontendMessage中的位置和对应的backendMessage中的位置和类型
    private data class MNMapping(
        val frontendPos: Int,          // 在frontendMessage中的位置
        val backendPos: Int,           // 在backendMessage中的位置
        val type: String,              // "m" 或 "n"
        val mode: String               // "f" (font) 或 "c" (color)
    )
    private var mnMappings = mutableListOf<MNMapping>()
    /** 本次使用期间的 §m/§n 选择（m/n -> f/c）；不做磁盘持久化，清空全部或进程结束时失效。 */
    private val mnSessionModes = mutableMapOf<String, String>()
    /** 同一次编辑里新增了 §m 和 §n 时，排队逐个询问。 */
    private val mnPendingDialogTypes = mutableListOf<String>()
    
    // 上一次的输入文本内容，用于文本组件系统检测变化（类似于lastMessageContent）
    private var lastMessageInput = ""
    
    // 版本检查相关状态
    private val _showUpdateDialog = MutableStateFlow<GithubRelease?>(null)
    val showUpdateDialog: StateFlow<GithubRelease?> = _showUpdateDialog.asStateFlow()
    
    private val _showDisableCheckDialog = MutableStateFlow(false)
    val showDisableCheckDialog: StateFlow<Boolean> = _showDisableCheckDialog.asStateFlow()
    
    private val _showJavaBedrockMixedModeWarningDialog = MutableStateFlow(false)
    val showJavaBedrockMixedModeWarningDialog: StateFlow<Boolean> = _showJavaBedrockMixedModeWarningDialog.asStateFlow()
    
    fun showJavaBedrockMixedModeWarningDialog() {
        _showJavaBedrockMixedModeWarningDialog.value = true
    }

    fun dismissJavaBedrockMixedModeWarningDialog() {
        _showJavaBedrockMixedModeWarningDialog.value = false
    }
    
    // 历史记录相关状态
    val commandHistory: Flow<List<HistoryItem>> = historyRepository.historyList
    
    // 搜索结果状态
    private val _searchResults = MutableStateFlow<List<HistoryItem>>(emptyList())
    private var lastHistoryQuery = ""
    val searchResults: StateFlow<List<HistoryItem>> = _searchResults.asStateFlow()
    
    // 历史记录存储相关状态
    private val _historyStorageUri = MutableStateFlow<String?>(null)
    val historyStorageUri: StateFlow<String?> = _historyStorageUri.asStateFlow()
    
    private val _historyStorageFilename = MutableStateFlow("TellrawCommand.txt")
    val historyStorageFilename: StateFlow<String> = _historyStorageFilename.asStateFlow()
    
    private val _showStorageSettingsDialog = MutableStateFlow(false)
    val showStorageSettingsDialog: StateFlow<Boolean> = _showStorageSettingsDialog.asStateFlow()
    
    private val _showFilenameDialog = MutableStateFlow<String?>(null)
    val showFilenameDialog: StateFlow<String?> = _showFilenameDialog.asStateFlow()
    
    private val _showFileExistsDialog = MutableStateFlow<String?>(null)
    val showFileExistsDialog: StateFlow<String?> = _showFileExistsDialog.asStateFlow()
    
    private val _isWritingToFile = MutableStateFlow(false)
    val isWritingToFile: StateFlow<Boolean> = _isWritingToFile.asStateFlow()
    
    private val _writeFileMessage = MutableStateFlow<String?>(null)
    val writeFileMessage: StateFlow<String?> = _writeFileMessage.asStateFlow()
    
    fun updateSelector(selector: String) {
        syntaxOverride = null
        versionOverride = null
        _selectorInput.value = selector
        detectSelectorType()
        generateCommands()
    }
    
    /** 把纯文本包装成一个 TEXT 组件标记（内部会转义 \、_、ྈ、༴）。 */
    private fun markersForPlainText(text: String): String =
        if (text.isEmpty()) "" else TextComponentHelper.componentsToText(
            listOf(
                TextComponentHelper.TextComponent(
                    TextComponentHelper.ComponentType.TEXT, text
                )
            )
        )

    private fun simpleToken(blockJson: String) = com.tellraw.app.util.TextComponentHelper.TextComponent(
        com.tellraw.app.util.TextComponentHelper.ComponentType.TRANSLATE,
        com.tellraw.app.util.TextComponentHelper.SIMPLE_TRANSLATE_KEY,
        mutableListOf(
            com.tellraw.app.util.TextComponentHelper.SubComponent(
                com.tellraw.app.util.TextComponentHelper.SubComponentType.WITH_JSON,
                blockJson
            )
        )
    )

    private fun isSimpleToken(c: com.tellraw.app.util.TextComponentHelper.TextComponent) =
        c.type == com.tellraw.app.util.TextComponentHelper.ComponentType.TRANSLATE &&
            c.content == com.tellraw.app.util.TextComponentHelper.SIMPLE_TRANSLATE_KEY

    /** 替换已有 Simpler token（原位保留），没有则放在末尾。 */
    private fun appendSimpleToken(markers: String): String =
        placeSimpleToken(markers, null)

    private fun placeSimpleToken(markers: String, insertPosition: Int?): String {
        if (_simpleBlockJson.isBlank()) {
            return com.tellraw.app.util.TextComponentHelper.removeSimpleTranslateBlocks(markers)
        }
        val token = simpleToken(_simpleBlockJson)
        val components = com.tellraw.app.util.TextComponentHelper
            .parseTextComponents(markers)
            .toMutableList()
        val existing = components.indexOfFirst(::isSimpleToken)
        if (existing >= 0) {
            components[existing] = token
            return com.tellraw.app.util.TextComponentHelper.componentsToText(components)
        }
        if (insertPosition != null) {
            return com.tellraw.app.util.TextComponentHelper.insertComponentAt(
                markers, insertPosition, token
            )
        }
        components.add(token)
        return com.tellraw.app.util.TextComponentHelper.componentsToText(components)
    }

    fun currentSimpleBlockJson(): String? =
        _simpleBlockJson.takeIf { it.isNotBlank() }

    fun updateMessage(message: String) {
        _messageInput.value = message
        
        // 如果关闭了"默认使用text"，需要在后台同步处理带标记符的文本
        if (!_defaultUseText.value) {
            // 使用位置映射更新带标记符的文本（类似于updateBackendMessage）
            updateComponentMarkers(message)
        } else {
            // 默认使用 text 模式也走组件重切：已有 translate/score/selector 不应因为再输入一个字就被压平。
            updateComponentMarkers(message)
            lastMessageInput = message
        }
        
        // 检测新增的§m和§n代码
        detectAndCountMNCodes(message)
        
        // 更新悬停组件类型（光标在末尾）
        // 如果message为空，清除hoveredComponentType
        if (message.isEmpty()) {
            _hoveredComponentType.value = null
            _hoveredComponentContent.value = null
        } else {
            updateHoveredComponentType(message.length - 1)
        }
        
        // 始终生成命令，不等待对话框关闭
        generateCommands()
    }
    
    /**
     * 更新文本组件标记符（简化版，支持新的标记符格式）
     */
    private fun updateComponentMarkers(frontendMessage: String) {
        // 如果前台文本为空，清空后台文本和映射。Simpler token 不是用户可见文本，要保留。
        if (frontendMessage.isEmpty()) {
            _messageInputWithMarkers.value = appendSimpleToken("")
            lastMessageInput = ""
            return
        }
        
        // 解析当前的带标记符文本，获取旧组件列表
        val allOldComponents = TextComponentHelper.parseTextComponents(_messageInputWithMarkers.value)
        val simpleIndex = allOldComponents.indexOfFirst(::isSimpleToken)
        val oldComponents = allOldComponents.filterNot(::isSimpleToken)
        
        // 如果没有旧组件，将前台文本作为纯文本处理
        if (oldComponents.isEmpty()) {
            var markers = markersForPlainText(frontendMessage)
            if (_simpleBlockJson.isNotBlank() && simpleIndex >= 0) {
                markers = TextComponentHelper.insertComponentAt(markers, 0, simpleToken(_simpleBlockJson))
            } else {
                markers = appendSimpleToken(markers)
            }
            _messageInputWithMarkers.value = markers
            lastMessageInput = frontendMessage
            return
        }
        
        // 计算前台文本和旧纯文本的长度（不能拿带标记的字符串来比）
        val oldPlainText = oldComponents.joinToString("") { c ->
            c.content + c.subComponents.joinToString("") { it.content }
        }
        val oldLength = oldPlainText.length
        val newLength = frontendMessage.length
        
        if (oldLength == newLength && oldPlainText == frontendMessage) {
            // 内容相同，不更新
            return
        }
        
        // 内容不同，重新构建带标记符的文本
        // 检查是否所有组件都是TEXT组件
        val allTextComponents = oldComponents.all {
            it.type == TextComponentHelper.ComponentType.TEXT &&
                it.subComponents.isEmpty() &&
                it.style.isEmpty()
        }
        val newComponents = if (allTextComponents) {
            // 所有组件都是TEXT组件，将整个输入内容作为一个TEXT组件处理
            mutableListOf(TextComponentHelper.TextComponent(TextComponentHelper.ComponentType.TEXT, frontendMessage))
        } else {
            // 有非TEXT组件：先按本次实际编辑区间重切；跨段编辑再回退到长度重切
            TextComponentHelper.remapComponentContentsForEdit(
                oldComponents, oldPlainText, frontendMessage
            ) ?: TextComponentHelper.remapComponentContents(oldComponents, frontendMessage)
        }
        
        var markers = TextComponentHelper.componentsToText(newComponents)
        if (_simpleBlockJson.isNotBlank() && simpleIndex >= 0) {
            // Simple token 不可见；编辑后按旧可见偏移 + 本次编辑区间把它放回原位置
            val oldSimpleOffset = allOldComponents.take(simpleIndex)
                .sumOf { c -> c.content.length + c.subComponents.sumOf { it.content.length } }
            val edit = TextComponentHelper.diffTextEdit(oldPlainText, frontendMessage)
            val mapped = when {
                oldSimpleOffset <= edit.start -> oldSimpleOffset
                oldSimpleOffset >= edit.start + edit.removedLength ->
                    oldSimpleOffset + edit.insertedText.length - edit.removedLength
                else -> edit.start + edit.insertedText.length
            }.coerceIn(0, frontendMessage.length)
            markers = TextComponentHelper.insertComponentAt(
                markers, mapped, simpleToken(_simpleBlockJson)
            )
        } else {
            markers = appendSimpleToken(markers)
        }
        _messageInputWithMarkers.value = markers
        lastMessageInput = frontendMessage
    }
    
    /**
     * 检测并计数§m和§n代码的使用
     */
    private fun detectAndCountMNCodes(message: String) {
        // 如果启用了_c/_f后缀，不检测普通的§m§n
        if (_mnCFEnabled.value) {
            // 更新上一次的消息内容
            lastMessageContent = message
            backendMessageContent = message
            return
        }
        
        // 统计当前消息中所有的§m和§n数量
        val currentMCount = countOccurrences(message, "§m")
        val currentNCount = countOccurrences(message, "§n")
        
        // 检测新增的§m代码
        val newMCount = currentMCount - countOccurrences(lastMessageContent, "§m")
        if (newMCount > 0) {
            _mCodeCount.value += newMCount
            // 只在混合模式下弹出对话框；本次使用期间记住过就不再问
            if (_mnMixedMode.value) enqueueMNDialog("m")
        }
        
        // 检测新增的§n代码
        val newNCount = currentNCount - countOccurrences(lastMessageContent, "§n")
        if (newNCount > 0) {
            _nCodeCount.value += newNCount
            // 只在混合模式下弹出对话框；本次使用期间记住过就不再问
            if (_mnMixedMode.value) enqueueMNDialog("n")
        }
        
        // 更新上一次的消息内容
        lastMessageContent = message
        
        // 在混合模式下，更新后台存储
        if (_mnMixedMode.value) {
            updateBackendMessage(message)
        } else {
            backendMessageContent = message
        }
        
        // 更新计数器为实际数量（修复删除时计数器不准确的问题）
        _mCodeCount.value = currentMCount
        _nCodeCount.value = currentNCount
    }
    
    private fun enqueueMNDialog(type: String) {
        if (mnSessionModes[type] != null) return
        val visible = _showMNDialog.value
        val visibleType = when (visible) {
            "§m" -> "m"
            "§n" -> "n"
            else -> null
        }
        if (visibleType == type) return
        if (type !in mnPendingDialogTypes) mnPendingDialogTypes.add(type)
        showNextMNDialog()
    }

    private fun showNextMNDialog() {
        if (_showMNDialog.value != null) return
        while (mnPendingDialogTypes.isNotEmpty()) {
            val type = mnPendingDialogTypes.removeAt(0)
            if (mnSessionModes[type] != null) continue
            _showMNDialog.value = if (type == "m") "§m" else "§n"
            return
        }
    }

    /** 组件模式/构造器直接改 markers 后，混合模式的后台文本也要重建，否则生成命令仍是旧内容。 */
    private fun refreshMixedBackendIfNeeded() {
        if (!_mnMixedMode.value) return
        // 走完整检测：组件模式插入 §m/§n 时也要计数、询问并应用会话偏好
        detectAndCountMNCodes(TextComponentHelper.stripComponentMarkers(_messageInputWithMarkers.value))
    }
    
    /**
     * 更新后台消息（混合模式下将§m/§n转换为§m_f/§m_c/§n_f/§n_c）
     * 使用位置映射来保留用户的选择
     */
    private fun updateBackendMessage(frontendMessage: String) {        // 构建新的backendMessage
        val newBackend = StringBuilder()
        val newMappings = mutableListOf<MNMapping>()
        
        var frontendIndex = 0
        var backendIndex = 0
        val oldByType = mnMappings.groupBy { it.type }
        val oldIndexByType = mutableMapOf<String, Int>()
        
        while (frontendIndex < frontendMessage.length) {
            // 检查是否是§m或§n
            if (frontendIndex + 1 < frontendMessage.length && 
                (frontendMessage[frontendIndex] == '§') &&
                (frontendMessage[frontendIndex + 1] == 'm' || frontendMessage[frontendIndex + 1] == 'n')) {
                
                val code = frontendMessage.substring(frontendIndex, frontendIndex + 2)
                val type = if (code == "§m") "m" else "n"
                
                // 按"同类型出现顺序"继承旧选择：插入/删除字符导致位置偏移时也不会丢
                val ordinal = oldIndexByType.getOrDefault(type, 0)
                oldIndexByType[type] = ordinal + 1
                val oldMapping = oldByType[type]?.getOrNull(ordinal)
                
                if (oldMapping != null) {
                    // 保留旧的选择
                    val backendCode = if (oldMapping.type == "m") {
                        "§m_${oldMapping.mode}"
                    } else {
                        "§n_${oldMapping.mode}"
                    }
                    newBackend.append(backendCode)
                    newMappings.add(MNMapping(
                        frontendPos = frontendIndex,
                        backendPos = backendIndex,
                        type = type,
                        mode = oldMapping.mode
                    ))
                    backendIndex += 4
                } else {
                    // 新增的§m/§n：本次使用期间记住过就沿用，否则默认字体方式
                    val mode = mnSessionModes[type] ?: "f"
                    val backendCode = if (type == "m") "§m_$mode" else "§n_$mode"
                    newBackend.append(backendCode)
                    newMappings.add(MNMapping(
                        frontendPos = frontendIndex,
                        backendPos = backendIndex,
                        type = type,
                        mode = mode
                    ))
                    backendIndex += 4
                }
                
                frontendIndex += 2
            } else {
                // 普通字符
                newBackend.append(frontendMessage[frontendIndex])
                frontendIndex++
                backendIndex++
            }
        }
        
        backendMessageContent = newBackend.toString()
        mnMappings = newMappings
    }
    
    /**
     * 处理混合模式下的 §m/§n 选择。
     * "记住选择" 只是本次使用期间的偏好：进程被杀或点“清空全部”后失效，不写磁盘。
     */
    fun handleMixedModeChoice(codeType: String, choice: String, remember: Boolean = false) {
        if (!_mnMixedMode.value) return
        val type = if (codeType == "§m") "m" else "n"
        val mode = if (choice == "color") "c" else "f"

        // 本条消息里同类型的代码统一应用这次选择（对话框只针对这一种代码问一次）
        var changed = false
        for (i in mnMappings.indices) {
            if (mnMappings[i].type == type && mnMappings[i].mode != mode) {
                mnMappings[i] = mnMappings[i].copy(mode = mode)
                changed = true
            }
        }
        if (changed) rebuildBackendFromMappings()

        if (remember) mnSessionModes[type] = mode else mnSessionModes.remove(type)
    }

    /** 按 mnMappings 的 mode 重写 backendMessageContent（代码长度固定 4 字符，位置不变）。 */
    private fun rebuildBackendFromMappings() {
        var content = backendMessageContent
        for (m in mnMappings) {
            if (m.backendPos + 4 > content.length) continue
            val code = if (m.type == "m") "§m_${m.mode}" else "§n_${m.mode}"
            content = content.substring(0, m.backendPos) + code + content.substring(m.backendPos + 4)
        }
        backendMessageContent = content
    }
    
    /**
     * 计算字符串中某个子串的出现次数
     */
    private fun countOccurrences(text: String, substring: String): Int {
        var count = 0
        var index = 0
        while (index < text.length) {
            val foundIndex = text.indexOf(substring, index)
            if (foundIndex != -1) {
                count++
                index = foundIndex + substring.length
            } else {
                break
            }
        }
        return count
    }
    
    fun setUseJavaFontStyle(useJavaFont: Boolean) {
        _useJavaFontStyle.value = useJavaFont
        // 保存设置到数据库
        viewModelScope.launch {
            settingsRepository.setMNHandlingMode(useJavaFont)
            // 自动保存配置到JSON文件
            settingsRepository.saveConfig()
        }
        generateCommands()
    }
    
    fun setMNMixedMode(enabled: Boolean) {
        _mnMixedMode.value = enabled
        if (enabled) {
            // 互斥项立即关掉，保证下面的 detect 不会因为 _c/_f 还开着而提前返回
            _mnCFEnabled.value = false
            _useJavaFontStyle.value = true
        }
        // 保存设置到数据库
        viewModelScope.launch {
            settingsRepository.setMNMixedMode(enabled)
            // 如果开启混合模式，自动关闭§m/§n_c/f
            if (enabled) {
                settingsRepository.setMNCFEnabled(false)
                _mnCFEnabled.value = false
                // 清空mn_handling_mode（设置为默认值）
                settingsRepository.setMNHandlingMode(true)
                _useJavaFontStyle.value = true
            }
            // 自动保存配置到JSON文件
            settingsRepository.saveConfig()
        }
        if (enabled) {
            // 开启混合模式时，已有 §m/§n 也算“新增”：重建 backend，并逐个询问
            lastMessageContent = ""
            detectAndCountMNCodes(_messageInput.value)
        }
        generateCommands()
    }
    
    fun setMNCFEnabled(enabled: Boolean) {
        _mnCFEnabled.value = enabled
        if (enabled) {
            _mnMixedMode.value = false
            _useJavaFontStyle.value = true
        }
        // 保存设置到数据库
        viewModelScope.launch {
            settingsRepository.setMNCFEnabled(enabled)
            // 如果开启§m/§n_c/f，自动关闭混合模式
            if (enabled) {
                settingsRepository.setMNMixedMode(false)
                _mnMixedMode.value = false
                // 清空mn_handling_mode（设置为默认值）
                settingsRepository.setMNHandlingMode(true)
                _useJavaFontStyle.value = true
            }
            // 自动保存配置到JSON文件
            settingsRepository.saveConfig()
        }
        generateCommands()
    }
    
    fun setJavaBedrockMixedMode(enabled: Boolean) {
        if (enabled) {
            // 开启混合模式时显示警告对话框
            showJavaBedrockMixedModeWarningDialog()
        } else {
            // 直接关闭混合模式
            _javaBedrockMixedMode.value = enabled
            // 关闭混合模式时，使用新合并逻辑
            SelectorConverter.setMergeLogicMode(false)
            viewModelScope.launch {
                settingsRepository.setJavaBedrockMixedMode(enabled)
                settingsRepository.saveConfig()
            }
            generateCommands()
        }
    }

    /**
     * 确认开启JAVA/基岩混合模式（在警告对话框中点击确定后调用）
     */
    fun confirmJavaBedrockMixedMode() {
        _javaBedrockMixedMode.value = true
        // 开启混合模式时，使用源代码合并逻辑
        SelectorConverter.setMergeLogicMode(true)
        viewModelScope.launch {
            settingsRepository.setJavaBedrockMixedMode(true)
            settingsRepository.saveConfig()
        }
        dismissJavaBedrockMixedModeWarningDialog()
        generateCommands()
    }
    
    fun setDefaultUseText(enabled: Boolean) {
        _defaultUseText.value = enabled
        viewModelScope.launch {
            settingsRepository.setDefaultUseText(enabled)
            settingsRepository.saveConfig()
        }
        generateCommands()
    }
    
    fun setExecutePrefixEnabled(enabled: Boolean) {
        _executePrefixEnabled.value = enabled
        viewModelScope.launch {
            settingsRepository.setExecutePrefixEnabled(enabled)
            settingsRepository.saveConfig()
        }
        generateCommands()
    }
    
    /** 用户在"新旧写法混用"对话框里做了选择：整条都按那一个处理（remember = 写进配置）。 */
    fun handleSyntaxMixedChoice(modern: Boolean, remember: Boolean) {
        val chosen = if (modern) {
            com.tellraw.app.util.VersionDiff.NbtSyntax.MODERN
        } else {
            com.tellraw.app.util.VersionDiff.NbtSyntax.LEGACY
        }
        syntaxOverride = chosen
        if (remember) {
            val value = if (modern) "modern" else "legacy"
            _nbtSyntax.value = value
            viewModelScope.launch {
                settingsRepository.setNbtSyntax(value)
                settingsRepository.saveConfig()
            }
        }
        _showSyntaxMixedDialog.value = false
        generateCommands()
    }

    /** 关掉对话框（不改策略，本次也不覆盖）。 */
    fun dismissSyntaxMixedDialog() {
        _showSyntaxMixedDialog.value = false
    }

    /** 设置"新旧版本差异"策略（modern / legacy / follow）。 */
    fun setNbtSyntax(value: String) {
        syntaxOverride = null
        _nbtSyntax.value = value
        viewModelScope.launch {
            settingsRepository.setNbtSyntax(value)
            settingsRepository.saveConfig()
        }
        generateCommands()
    }

    /** 更新 execute 前置命令框的内容（需求七.1）。文本内容会持久化（防抖 400ms，避免逐字写盘）。 */
    fun updateExecutePrefix(prefix: String) {
        syntaxOverride = null
        versionOverride = null
        _executePrefixInput.value = prefix
        executePrefixSaveJob?.cancel()
        executePrefixSaveJob = viewModelScope.launch {
            delay(400)
            settingsRepository.setExecutePrefixInput(prefix)
            executePrefixPersisted = prefix
        }
        generateCommands()
    }
    
    fun setSeparatorAsTextComponent(enabled: Boolean) {
        _separatorAsTextComponent.value = enabled
        viewModelScope.launch {
            settingsRepository.setSeparatorAsTextComponent(enabled)
            settingsRepository.saveConfig()
        }
        generateCommands()
    }

    /** 目标版本（-1 = 最新）。 */
    /** 一次性的版本/语法选择不能粘到后续输入上。 */
    private fun resetTransientOverrides() {
        syntaxOverride = null
        versionOverride = null
        versionChoiceAsked = false
        pendingRemovedSuggestion = null
    }

    fun setTargetVersion(value: String) {
        resetTransientOverrides()
        // 允许清空正在编辑（空 = 最新版）；不能立刻回写成 "-1"，否则用户删字符时会变成 "-1java:..."
        _targetVersion.value = value.trim()
        viewModelScope.launch { settingsRepository.setTargetVersion(_targetVersion.value) }
        generateCommands()
    }

    /** 解析后的目标版本；-1 返回 [com.tellraw.app.model.VersionSpec.LATEST]。 */
    fun targetVersionSpec(): com.tellraw.app.model.VersionSpec =
        com.tellraw.app.model.VersionSpec.parse(_targetVersion.value)
            ?: com.tellraw.app.model.VersionSpec.LATEST

    /** V2 弹窗：同版本对应（用被移除写法仍可用的最后版本）或最新版。 */
    fun handleVersionChoice(sameVersion: Boolean) {
        versionOverride = if (sameVersion) pendingRemovedSuggestion
            else com.tellraw.app.model.VersionSpec.LATEST
        _showVersionChoiceDialog.value = false
        generateCommands()
    }

    fun dismissVersionChoiceDialog() { _showVersionChoiceDialog.value = false }

    /** 基岩独有 § 颜色码 -> Java 精确 RGB。 */
    fun setAsSensitive(enabled: Boolean) {
        _asSensitive.value = enabled
        viewModelScope.launch { settingsRepository.setAsSensitive(enabled) }
        generateCommands()
    }

    fun setAllowMultiCmdTag(enabled: Boolean) {
        _allowMultiCmdTag.value = enabled
        viewModelScope.launch { settingsRepository.setAllowMultiCmdTag(enabled) }
        generateCommands()
    }

    fun setSimpleTranslateNesting(enabled: Boolean) {
        _simpleTranslateNesting.value = enabled
        viewModelScope.launch { settingsRepository.setSimpleTranslateNesting(enabled) }
    }

    fun setChainAnchorEnabled(enabled: Boolean) {
        _chainAnchorEnabled.value = enabled
        viewModelScope.launch { settingsRepository.setChainAnchorEnabled(enabled) }
        generateCommands()
        if (_showRawConvertDialog.value) runRawConvert()
    }

    /** 保存 Simpler translate 参数表；生成时由 token 原位替换，不再单独追加输出。 */
    fun setSimpleTranslateOutput(
        blockJson: String,
        warnings: List<String>,
        insertPosition: Int? = null
    ) {
        setSimpleBlockJson(blockJson)
        _simpleBlockActive.value = blockJson.isNotBlank()
        _simpleTranslateWarnings.value = warnings
        val markers = placeSimpleToken(_messageInputWithMarkers.value, insertPosition)
        _messageInputWithMarkers.value = markers
        _messageInput.value = TextComponentHelper.stripComponentMarkers(
            TextComponentHelper.removeSimpleTranslateBlocks(markers)
        )
        lastMessageInput = _messageInput.value
        if (_defaultUseText.value) {
            simpleForcedTextMode = true
            _defaultUseText.value = false
        }
        generateCommands()
    }

    /** 移除 Simpler token 和参数表；如果是为了 Simpler 临时关掉了文本模式，恢复它。 */
    fun removeSimpleTranslate() {
        setSimpleBlockJson("")
        _simpleTranslateWarnings.value = emptyList()
        val markers = TextComponentHelper.removeSimpleTranslateBlocks(_messageInputWithMarkers.value)
        _messageInputWithMarkers.value = markers
        _messageInput.value = TextComponentHelper.stripComponentMarkers(markers)
        lastMessageInput = _messageInput.value
        if (simpleForcedTextMode) {
            _defaultUseText.value = true
            simpleForcedTextMode = false
        }
        generateCommands()
    }

    private fun renderTagPlanCommands(commands: List<String>): String =
        if (_chainAnchorEnabled.value) {
            ExecuteConverter.anchorCommandChain(commands).joinToString("\n")
        } else {
            commands.joinToString("\n")
        }

    fun setBedrockColorToRgb(enabled: Boolean) {
        _bedrockColorToRgb.value = enabled
        viewModelScope.launch {
            settingsRepository.setBedrockColorToRgb(enabled)
        }
        generateCommands()
    }

    // ---- D4：整条命令 / 裸 JSON 转换 ----

    fun openRawConvertDialog() {
        _showRawConvertDialog.value = true
        runRawConvert()
    }

    fun closeRawConvertDialog() {
        _showRawConvertDialog.value = false
    }

    fun updateRawConvertInput(text: String) {
        _rawConvertInput.value = text
        runRawConvert()
    }

    /** 识别输入（rawtext / Java 组件 / tellraw / execute+tellraw）并产出双版本命令。 */
    private fun runRawConvert() {
        val input = _rawConvertInput.value
        if (input.isBlank()) {
            _rawConvertJava.value = ""
            _rawConvertBedrock.value = ""
            _rawConvertWarnings.value = emptyList()
            return
        }
        val targetForRaw = targetVersionSpec()
        val nbtSyntax = com.tellraw.app.util.VersionDiff.syntaxForTarget(targetForRaw)
            ?: (syntaxOverride ?: com.tellraw.app.util.VersionDiff.NbtSyntax.from(_nbtSyntax.value))
        val r = try {
            com.tellraw.app.util.CommandInputParser.parse(
                input, applicationContext, nbtSyntax, targetForRaw,
                mNHandling = if (_useJavaFontStyle.value) "font" else "color",
                mnCFEnabled = _mnCFEnabled.value,
                separatorAsTextComponent = _separatorAsTextComponent.value,
                bedrockColorToRgb = _bedrockColorToRgb.value
            )
        } catch (e: Exception) {
            null
        }
        if (r == null) {
            _rawConvertJava.value = ""
            _rawConvertBedrock.value = ""
            _rawConvertWarnings.value = listOf(applicationContext.getString(R.string.raw_convert_unrecognized))
            return
        }
        val jTellraw = "tellraw ${r.javaSelector ?: "@a"} ${r.javaJson}"
        val bTellraw = "tellraw ${r.bedrockSelector ?: "@a"} ${r.bedrockJson}"
        val prefix = r.executePrefix
        val prefixWarnings = mutableListOf<String>()
        fun convertPrefix(direction: ExecuteConverter.Direction): String? {
            if (prefix == null) return null
            val reminders = mutableListOf<String>()
            val converted = ExecuteConverter.convertExecutePrefix(
                prefix, direction, reminders, nbtSyntax, targetForRaw
            )
            prefixWarnings.addAll(reminders)
            if (converted == null) {
                prefixWarnings.add("execute 前缀无法安全转换到目标版本，已保留原文：$prefix")
                return prefix
            }
            return converted
        }
        // 只有输入版本明确且与目标版本不同时才转换；同版本不能把 Java 前缀当基岩再转一次。
        if (prefix != null && r.sourceEdition == CommandInputParser.SourceEdition.UNKNOWN) {
            prefixWarnings.add("输入版本无法从 JSON 判断，execute 前缀按原文保留；请确认目标版本语法")
        }
        val javaPrefix = when (r.sourceEdition) {
            CommandInputParser.SourceEdition.BEDROCK -> convertPrefix(ExecuteConverter.Direction.BEDROCK_TO_JAVA)
            else -> prefix
        }
        val bedrockPrefix = when (r.sourceEdition) {
            CommandInputParser.SourceEdition.JAVA -> convertPrefix(ExecuteConverter.Direction.JAVA_TO_BEDROCK)
            else -> prefix
        }
        val gatedJavaPrefix = javaPrefix?.let {
            gateExecuteForTargetVersion(it, ExecuteConverter.Direction.BEDROCK_TO_JAVA, targetForRaw, prefixWarnings)
        }
        val gatedBedrockPrefix = bedrockPrefix?.let {
            gateExecuteForTargetVersion(it, ExecuteConverter.Direction.JAVA_TO_BEDROCK, targetForRaw, prefixWarnings)
        }
        val rawJavaJson = if (r.sourceEdition == CommandInputParser.SourceEdition.BEDROCK) {
            TextComponentHelper.convertToJavaJson(r.components, context = null)
        } else r.javaJson
        val rawJavaSelector = r.selector ?: r.javaSelector ?: "@a"
        val recipientNeedsRaw = rawJavaSelector.contains("=!") || rawJavaSelector.contains("quantity=0")
        val messageNeedsRaw = rawJavaJson.contains("=!") || rawJavaJson.contains("quantity=0")
        val javaTagPlan = if (_allowMultiCmdTag.value && prefix != null &&
            r.sourceEdition == CommandInputParser.SourceEdition.BEDROCK
        ) {
            ExecuteConverter.buildMultiCommandTagPlan(
                prefix, ExecuteConverter.Direction.BEDROCK_TO_JAVA,
                if (recipientNeedsRaw) rawJavaSelector else (r.javaSelector ?: "@a"),
                if (messageNeedsRaw) rawJavaJson else r.javaJson,
                nbtSyntax,
                filterJavaSelector = { selectorText ->
                    SelectorConverter.filterSelectorParameters(
                        selectorText, SelectorType.JAVA, applicationContext,
                        nbtSyntax, targetForRaw
                    ).first
                }
            )
        } else null
        val bedrockTagPlan = if (_allowMultiCmdTag.value && prefix != null &&
            r.sourceEdition == CommandInputParser.SourceEdition.JAVA
        ) {
            ExecuteConverter.buildMultiCommandTagPlan(
                prefix, ExecuteConverter.Direction.JAVA_TO_BEDROCK,
                r.bedrockSelector ?: "@a", r.bedrockJson, nbtSyntax
            )
        } else null
        val conditionalRows = if (r.sourceEdition == CommandInputParser.SourceEdition.BEDROCK) {
            ConditionalRawtextConverter.parse(r.bedrockJson)
        } else null
        val conditionalWarnings = mutableListOf<String>()
        _rawConvertJava.value = if (conditionalRows != null) {
            ConditionalRawtextConverter.toJava(
                conditionalRows,
                javaPrefix.orEmpty(),
                r.javaSelector ?: "@a",
                applicationContext,
                nbtSyntax,
                targetVersionSpec(),
                conditionalWarnings
            ).joinToString("\n")
        } else if (javaTagPlan != null) {
            renderTagPlanCommands(javaTagPlan.commands)
        } else if (gatedJavaPrefix != null) {
            ExecuteConverter.composeTellrawCommand(gatedJavaPrefix, jTellraw)
        } else jTellraw
        _rawConvertBedrock.value = if (bedrockTagPlan != null) {
            renderTagPlanCommands(bedrockTagPlan.commands)
        } else if (gatedBedrockPrefix != null) {
            ExecuteConverter.composeTellrawCommand(gatedBedrockPrefix, bTellraw)
        } else bTellraw
        _rawConvertWarnings.value = buildList {
            addAll(r.warnings)
            addAll(prefixWarnings)
            addAll(conditionalWarnings)
            if (conditionalRows != null) {
                add("已将基岩 conditional rawtext 转为 Java 多条 tellraw（第一匹配）；请核对条件是否覆盖原结构")
            }
            if (conditionalRows == null) {
                javaTagPlan?.let {
                    addAll(it.warnings)
                    add("已使用多命令 tag 方案（Java）：临时标签 ${it.tags.joinToString()}，末尾会自动 remove；请按顺序执行全部命令，中途停止会残留标签")
                }
            }
            bedrockTagPlan?.let {
                addAll(it.warnings)
                add("已使用多命令 tag 方案（基岩）：临时标签 ${it.tags.joinToString()}，末尾会自动 remove；请按顺序执行全部命令，中途停止会残留标签")
            }
        }
    }

    /** 进程重建后把 rememberSaveable 恢复的草稿回填到新的 ViewModel。 */
    fun restoreDraft(selector: String, markers: String) {
        var changed = false
        if (_selectorInput.value.isBlank() && selector.isNotBlank()) {
            _selectorInput.value = selector
            changed = true
        }
        if (_messageInputWithMarkers.value.isBlank() && markers.isNotBlank()) {
            _messageInputWithMarkers.value = markers
            _messageInput.value = TextComponentHelper.stripComponentMarkers(
                TextComponentHelper.removeSimpleTranslateBlocks(markers)
            )
            lastMessageInput = _messageInput.value
            changed = true
        }
        if (changed) {
            detectSelectorType()
            detectAndCountMNCodes(_messageInput.value)
            generateCommands()
        }
    }

    /** 把网格里的选择器/整条命令/多行 tag 方案安全写回主界面，避免把多行命令塞进选择器框。 */
    fun applyGridWriteBack(text: String): Boolean {
        val nbtSyntax = com.tellraw.app.util.VersionDiff.NbtSyntax.from(_nbtSyntax.value)
        val plan = com.tellraw.app.model.GridCommandPlanParser.parse(text)
        if (plan != null) {
            _selectorInput.value = plan.tellrawSelector
            detectSelectorType()
            val prefix = plan.finalPrefix
            if (!prefix.isNullOrBlank()) {
                _executePrefixInput.value = prefix
                _executePrefixEnabled.value = true
                persistExecutePrefixNow(prefix)
                viewModelScope.launch {
                    settingsRepository.setExecutePrefixEnabled(true)
                }
            }
            generateCommands()
            return true
        }

        val parsed = runCatching {
            CommandInputParser.parse(text, applicationContext, nbtSyntax, targetVersionSpec())
        }.getOrNull()
        if (parsed != null && parsed.selector != null) {
            _selectorInput.value = parsed.selector
            detectSelectorType()
            // 写回的是完整命令：旧的 Simpler translate 参数表不再适用，必须清掉，避免把旧 token 又插回去
            setSimpleBlockJson("")
            _simpleBlockActive.value = false
            _simpleTranslateWarnings.value = emptyList()
            if (simpleForcedTextMode) {
                simpleForcedTextMode = false
                _defaultUseText.value = true
            }
            val markers = TextComponentHelper.componentsToText(parsed.components)
            _messageInputWithMarkers.value = appendSimpleToken(markers)
            _messageInput.value = TextComponentHelper.stripComponentMarkers(
                TextComponentHelper.removeSimpleTranslateBlocks(_messageInputWithMarkers.value)
            )
            lastMessageInput = _messageInput.value
            if (_defaultUseText.value && parsed.components.any {
                    it.type != TextComponentHelper.ComponentType.TEXT ||
                        it.subComponents.isNotEmpty() ||
                        !it.style.isEmpty()
                }
            ) {
                _defaultUseText.value = false
                viewModelScope.launch {
                    settingsRepository.setDefaultUseText(false)
                    settingsRepository.saveConfig()
                }
            }
            detectAndCountMNCodes(_messageInput.value)
            val prefix = parsed.executePrefix.orEmpty()
            _executePrefixInput.value = prefix
            _executePrefixEnabled.value = prefix.isNotBlank()
            persistExecutePrefixNow(prefix)
            viewModelScope.launch {
                settingsRepository.setExecutePrefixEnabled(prefix.isNotBlank())
            }
            generateCommands()
            return true
        }

        val trimmed = text.trim()
        if (trimmed.isNotEmpty() && !trimmed.contains('\n')) {
            updateSelector(trimmed)
            return true
        }
        return false
    }

    /** 把解析结果填回生成器：选择器 / 消息（组件）/ execute 前缀；转换时生成的 if/unless 由生成器既有逻辑重算。 */
    fun applyRawConvertToGenerator() {
        val nbtSyntax = com.tellraw.app.util.VersionDiff.syntaxForTarget(
            versionOverride ?: targetVersionSpec()
        ) ?: syntaxOverride ?: com.tellraw.app.util.VersionDiff.NbtSyntax.from(_nbtSyntax.value)
        val r = try {
            com.tellraw.app.util.CommandInputParser.parse(
                _rawConvertInput.value, applicationContext, nbtSyntax,
                versionOverride ?: targetVersionSpec(),
                mNHandling = if (_useJavaFontStyle.value) "font" else "color",
                mnCFEnabled = _mnCFEnabled.value,
                separatorAsTextComponent = _separatorAsTextComponent.value,
                bedrockColorToRgb = _bedrockColorToRgb.value
            )
        } catch (e: Exception) {
            _rawConvertWarnings.value = listOf(applicationContext.getString(R.string.raw_convert_unrecognized))
            return
        } ?: return
        syntaxOverride = null
        versionOverride = null

        if (r.selector != null) {
            _selectorInput.value = r.selector
            detectSelectorType()
        }

        val markers = TextComponentHelper.componentsToText(r.components)
        _messageInputWithMarkers.value = markers
        setSimpleBlockJson("")
        _simpleTranslateWarnings.value = emptyList()
        if (simpleForcedTextMode) {
            _defaultUseText.value = true
            simpleForcedTextMode = false
        }
        // 必须保留 TEXT 里的 § 样式码（不能用只保留可见字符的版本，否则纯文本模式会丢颜色/格式）
        _messageInput.value = TextComponentHelper.stripComponentMarkers(markers)
        // 填回的是组件命令时，默认 text 模式会丢掉组件结构 -> 自动切到组件模式
        if (_defaultUseText.value && r.components.any {
                it.type != TextComponentHelper.ComponentType.TEXT ||
                    it.subComponents.isNotEmpty() ||
                    !it.style.isEmpty()
            }
        ) {
            _defaultUseText.value = false
            viewModelScope.launch {
                settingsRepository.setDefaultUseText(false)
                settingsRepository.saveConfig()
            }
        }
        lastMessageInput = _messageInput.value

        val prefix = r.executePrefix.orEmpty()
        _executePrefixInput.value = prefix
        persistExecutePrefixNow(prefix)
        if (prefix.isNotBlank()) {
            _executePrefixEnabled.value = true
            viewModelScope.launch {
                settingsRepository.setExecutePrefixEnabled(true)
            }
        } else {
            _executePrefixEnabled.value = false
            viewModelScope.launch {
                settingsRepository.setExecutePrefixEnabled(false)
            }
        }
        // 让 §m/§n 计数与混合模式后台文本和回填内容同步，避免接着输入时误触发/漏触发询问
        detectAndCountMNCodes(_messageInput.value)

        _showRawConvertDialog.value = false
        generateCommands()
    }

    fun dismissMNDialog() {
        _showMNDialog.value = null
        showNextMNDialog()
        generateCommands()
    }
    
    private fun detectSelectorType() {
        val selector = _selectorInput.value
        if (selector.isNotEmpty()) {
            _selectorType.value = SelectorConverter.detectSelectorType(selector)
        }
    }
    
    private fun generateCommands() {
        viewModelScope.launch {
            _isLoading.value = true
            
            val selector = _selectorInput.value
            val message = _messageInput.value
            val rawMarkers = _messageInputWithMarkers.value
            val hasSimpleToken = TextComponentHelper.parseTextComponents(rawMarkers).any(::isSimpleToken)
            val simpleTable = com.tellraw.app.util.SimpleTranslatePlanner.decode(_simpleBlockJson)
            val messageWithMarkers = if (simpleTable != null) {
                appendSimpleToken(rawMarkers)
            } else {
                TextComponentHelper.removeSimpleTranslateBlocks(rawMarkers)
            }
            val outsideToken = TextComponentHelper.parseTextComponents(messageWithMarkers)
                .filterNot(::isSimpleToken)
            val hasSurrounding = outsideToken.any {
                it.content.isNotEmpty() || it.subComponents.isNotEmpty()
            }

            // 检查消息是否为空（使用带标记符的文本检查，因为纯文本可能为空但带标记符不为空）
            val hasContent = hasSurrounding || (simpleTable != null && simpleTable.rows.isNotEmpty())
            if ((selector.isEmpty() && simpleTable == null) || !hasContent) {
                _javaCommand.value = ""
                _bedrockCommand.value = ""
                _warnings.value = if (hasSimpleToken && simpleTable == null) {
                    listOf("Simpler token 的数据丢失，已忽略该 token；请重新打开 Simpler translate 完成一次参数表")
                } else emptyList()
                _isLoading.value = false
                return@launch
            }
            
            try {
                // 混合模式的后台文本是扁平文本；消息里有组件时必须优先保留组件结构
                val hasStructuredComponents = !_defaultUseText.value &&
                    TextComponentHelper.parseTextComponents(messageWithMarkers)
                        .filterNot(::isSimpleToken)
                        .any {
                            it.type != TextComponentHelper.ComponentType.TEXT ||
                                it.subComponents.isNotEmpty() ||
                                !it.style.isEmpty()
                        }
                val mixedPlainOnly = _mnMixedMode.value && !hasStructuredComponents

                // 确定要使用的消息
                val messageToUse = when {
                    simpleTable != null -> messageWithMarkers
                    mixedPlainOnly -> backendMessageContent
                    _defaultUseText.value -> message
                    else -> messageWithMarkers
                }
                
                // 确定m_n_handling参数
                val mNHandling = when {
                    mixedPlainOnly -> "font"
                    _useJavaFontStyle.value -> "font"
                    else -> "color"
                }
                
                // 收集所有要提醒用户的信息（选择器参数的转换提醒 + 文本格式警告）
                val allReminders = mutableListOf<String>()
                if (selector.isBlank() && simpleTable != null) {
                    allReminders.add("主界面选择器为空：Simpler translate 将按基础选择器 @a 生成")
                }
                if (hasSimpleToken && simpleTable == null) {
                    allReminders.add("Simpler token 的数据丢失，已忽略该 token；请重新打开 Simpler translate 完成一次参数表")
                }
                if (_mnMixedMode.value && hasStructuredComponents) {
                    allReminders.add(
                        "混合模式只处理一条扁平文本消息（纯文本也按 TEXT 组件存，但这里特指没有 translate/score/selector 等结构化组件、副组件或独立样式）；" +
                            "当前消息含结构化组件，已保留组件结构，§m/§n 的 _c/_f 会话选择不作用于该消息"
                    )
                }

                // 版本策略要在选择器/文本组件转换**之前**定出来：混合模式与组件内嵌 selector 都要按它过滤。
                // 具体目标版本是硬约束：Java 目标决定物品 NBT 语法（旧 NBT / 数据组件 / 装备走 items）。
                val target = versionOverride ?: targetVersionSpec()
                val targetSyntax = com.tellraw.app.util.VersionDiff.syntaxForTarget(target)
                val configuredSyntax = com.tellraw.app.util.VersionDiff.NbtSyntax.from(_nbtSyntax.value)
                if (targetSyntax != null &&
                    configuredSyntax != com.tellraw.app.util.VersionDiff.NbtSyntax.FOLLOW_INPUT &&
                    configuredSyntax != targetSyntax
                ) {
                    val syntaxLabel = applicationContext.getString(
                        when (targetSyntax) {
                            com.tellraw.app.util.VersionDiff.NbtSyntax.LEGACY -> R.string.nbt_syntax_legacy
                            com.tellraw.app.util.VersionDiff.NbtSyntax.MODERN_PRE_1_21_5 -> R.string.nbt_syntax_modern_pre_1_21_5
                            else -> R.string.nbt_syntax_modern
                        }
                    )
                    val platform = applicationContext.getString(
                        if (target.edition == com.tellraw.app.model.VersionSpec.Edition.JAVA)
                            R.string.selector_type_java else R.string.selector_type_bedrock
                    )
                    allReminders.add(
                        applicationContext.getString(
                            R.string.target_version_forces_syntax,
                            "$platform ${target.parts.joinToString(".")}",
                            syntaxLabel
                        )
                    )
                }
                val nbtSyntax = targetSyntax
                    ?: syntaxOverride
                    ?: effectiveNbtSyntax(selector, _executePrefixInput.value)

                // 检查是否启用了JAVA/基岩混合模式
                val (javaSelector, bedrockSelector) = if (_javaBedrockMixedMode.value) {
                    val mixedReminders = mutableListOf<String>()
                    val (javaOut, bedrockOut) = SelectorConverter.convertForMixedMode(selector, applicationContext, mixedReminders, nbtSyntax)
                    allReminders.addAll(mixedReminders)
                    javaOut to bedrockOut
                } else {
                    selector to selector
                }
                
                // 选择器级否定（基岩 `=!` / `hasitem quantity=0`）：Java 的选择器写不出来，要用 execute 前缀
                // （需求二.3、需求第十一节 9）。组合规则：用户前置框写的前缀在前、必须遵从，缺的接在其后。
                val javaUserPrefix = convertedUserPrefix(
                    ExecuteConverter.Direction.BEDROCK_TO_JAVA,
                    applicationContext.getString(R.string.selector_type_java),
                    allReminders,
                    target
                )
                val javaNegation = ExecuteConverter.bedrockSelectorNegation(
                    javaSelector, allReminders, preferExecute = _executePrefixEnabled.value, nbtSyntax = nbtSyntax
                )
                // 目标选择器（tellraw 的收信人）与"要折进 execute 的 token"。
                // 注：拆出来后 condTokens 可能为空（例如 quantity=0.. 这种"形同虚设"的条件被去掉），
                // 这时不需要 execute 前缀，只用清理过的选择器即可。
                var javaTarget: String
                var javaInnerTokens: List<String>?
                if (javaNegation != null) {
                    val (asSelectorRaw, condTokens) = javaNegation
                    // 选择器本体也要过一遍 Java 侧参数过滤（family/predicate 这类基岩参数要转或去掉）
                    val (asSelector, _, asReminders) =
                        SelectorConverter.filterSelectorParameters(
                            asSelectorRaw, SelectorType.JAVA, applicationContext, nbtSyntax, target
                        )
                    allReminders.addAll(asReminders)
                    if (condTokens.isEmpty()) {
                        javaTarget = asSelector
                        javaInnerTokens = null
                    } else {
                        javaTarget = "@s"
                        javaInnerTokens = listOf("as", asSelector) + condTokens
                    }
                } else {
                    val (javaFilteredSelector, _, javaReminders) =
                        SelectorConverter.filterSelectorParameters(
                            javaSelector, SelectorType.JAVA, applicationContext, nbtSyntax, target
                        )
                    allReminders.addAll(javaReminders)
                    javaTarget = javaFilteredSelector
                    javaInnerTokens = null
                }
                if (javaInnerTokens != null &&
                    !com.tellraw.app.model.FeatureGate.isAvailable(
                        com.tellraw.app.model.FeatureGate.Feature.EXECUTE_MODERN, target
                    )
                ) {
                    allReminders.add("目标版本不支持 execute；选择器否定/as 改写无法表达，已退回普通选择器，部分条件可能丢失")
                    javaInnerTokens = null
                    javaTarget = SelectorConverter.filterSelectorParameters(
                        javaSelector, SelectorType.JAVA, applicationContext, nbtSyntax, target
                    ).first
                }

                // as 不敏感：只有 tellraw 目标自己不需要 as 时，才让内容选择器驱动 as。
                // Simpler translate 需要自己控制每个收信人的 as，不能把目标选择器改写到消息里。
                var contentAs: com.tellraw.app.util.ContentAsRewriter.Result? = null
                if (!_asSensitive.value && javaNegation == null && simpleTable == null) {
                    if (!com.tellraw.app.model.FeatureGate.isAvailable(
                            com.tellraw.app.model.FeatureGate.Feature.EXECUTE_MODERN, target
                        )
                    ) {
                        allReminders.add("目标版本不支持 execute；未把内容选择器的否定条件改写为 as/at")
                    } else {
                        val r = com.tellraw.app.util.ContentAsRewriter.rewrite(
                            javaTarget, messageToUse, _executePrefixInput.value, nbtSyntax,
                            applicationContext, target
                        )
                        allReminders.addAll(r.notes)
                        if (r.applied) contentAs = r
                    }
                }
                if (javaNegation != null && _asSensitive.value &&
                    Regex("\\bas\\b").containsMatchIn(_executePrefixInput.value)
                ) {
                    allReminders.add("输入里原本已有 as；目标选择器否定又追加了 as，请确认执行者")
                }

                // 生成Java版命令（内容选择器若被 as 改写，用改写后的消息）
                val javaWarnings = mutableListOf<String>()
                val javaJson = TextFormatter.convertToJavaJson(
                    contentAs?.message ?: messageToUse, mNHandling, _mnCFEnabled.value,
                    applicationContext, javaWarnings, _separatorAsTextComponent.value,
                    nbtSyntax, _bedrockColorToRgb.value, target
                )
                allReminders.addAll(javaWarnings)
                // 保留 selector 原文的另一份 JSON：tag 层需要先看到 `=!` 等目标版本写不出的条件，
                // 否则上面的正常转换已把它们过滤掉，tag 永远没机会触发。
                val javaTagWarnings = mutableListOf<String>()
                val javaJsonForTag = if (_allowMultiCmdTag.value && contentAs == null) {
                    TextFormatter.convertToJavaJson(
                        messageToUse, mNHandling, _mnCFEnabled.value,
                        null, javaTagWarnings, _separatorAsTextComponent.value,
                        nbtSyntax, _bedrockColorToRgb.value, target
                    )
                } else javaJson

                val finalJavaTarget = contentAs?.targetSelector ?: javaTarget
                val finalJavaInnerTokens: List<String>? = when {
                    contentAs != null -> contentAs.extraTokens
                    javaInnerTokens != null -> javaInnerTokens
                    else -> null
                }
                val javaPlain = "tellraw $finalJavaTarget $javaJson"
                val rawSelectorNeedsTag = javaJsonForTag.contains("=!") ||
                    javaJsonForTag.contains("quantity=0")
                val tagNeedsRaw = javaNegation != null || rawSelectorNeedsTag
                val tagTarget = if (javaNegation != null) javaSelector else finalJavaTarget
                val tagJson = if (tagNeedsRaw) javaJsonForTag else javaJson
                val tagFilterWarnings = mutableListOf<String>()
                val javaTagPlan = if (simpleTable == null && _allowMultiCmdTag.value && _executePrefixEnabled.value &&
                    javaUserPrefix != null && _executePrefixInput.value.isNotBlank() &&
                    contentAs == null && (finalJavaInnerTokens == null || javaNegation != null)
                ) {
                    ExecuteConverter.buildMultiCommandTagPlan(
                        _executePrefixInput.value,
                        ExecuteConverter.Direction.BEDROCK_TO_JAVA,
                        tagTarget,
                        tagJson,
                        nbtSyntax,
                        filterJavaSelector = { selectorText ->
                            val (filtered, _, reminders) = SelectorConverter.filterSelectorParameters(
                                selectorText, SelectorType.JAVA, applicationContext,
                                nbtSyntax, target
                            )
                            tagFilterWarnings.addAll(reminders)
                            filtered
                        }
                    )
                } else null
                val javaCommand = if (javaTagPlan != null) {
                    allReminders.addAll(javaTagPlan.warnings)
                    allReminders.addAll(javaTagWarnings)
                    allReminders.addAll(tagFilterWarnings)
                    allReminders.add(
                        "已使用多命令 tag 方案（Java）：临时标签 ${javaTagPlan.tags.joinToString()}，末尾会自动 remove；" +
                            "请按顺序执行全部命令，中途停止会残留标签"
                    )
                    renderTagPlanCommands(javaTagPlan.commands)
                } else when {
                    finalJavaInnerTokens == null ->
                        if (javaUserPrefix != null) {
                            ExecuteConverter.composeTellrawCommand(javaUserPrefix, javaPlain)
                        } else {
                            javaPlain
                        }
                    else -> ExecuteConverter.composeTellrawCommand(
                        mergeExecutePrefix(javaUserPrefix, finalJavaInnerTokens), javaPlain
                    )
                }
                
                // 生成基岩版命令（基岩原生支持 `=!`，不需要靠 execute 承载否定）
                val (bedrockFilteredSelector, _, bedrockReminders) = SelectorConverter.filterSelectorParameters(bedrockSelector, SelectorType.BEDROCK, applicationContext, nbtSyntax, target)
                allReminders.addAll(bedrockReminders)
                val bedrockWarnings = mutableListOf<String>()
                val bedrockJson = TextFormatter.convertToBedrockJson(messageToUse, mNHandling, _mnCFEnabled.value, applicationContext, bedrockWarnings, nbtSyntax, target)
                allReminders.addAll(bedrockWarnings)
                val bedrockUserPrefix = convertedUserPrefix(
                    ExecuteConverter.Direction.JAVA_TO_BEDROCK,
                    applicationContext.getString(R.string.selector_type_bedrock),
                    allReminders,
                    target
                )
                val bedrockPlain = "tellraw $bedrockFilteredSelector $bedrockJson"
                val bedrockTagPlan = if (simpleTable == null && _allowMultiCmdTag.value && _executePrefixEnabled.value &&
                    bedrockUserPrefix != null && _executePrefixInput.value.isNotBlank()
                ) {
                    ExecuteConverter.buildMultiCommandTagPlan(
                        _executePrefixInput.value,
                        ExecuteConverter.Direction.JAVA_TO_BEDROCK,
                        bedrockFilteredSelector,
                        bedrockJson,
                        nbtSyntax
                    )
                } else null
                val bedrockCommand = if (bedrockTagPlan != null) {
                    allReminders.addAll(bedrockTagPlan.warnings)
                    allReminders.add(
                        "已使用多命令 tag 方案（基岩）：临时标签 ${bedrockTagPlan.tags.joinToString()}，末尾会自动 remove；" +
                            "请按顺序执行全部命令，中途停止会残留标签"
                    )
                    renderTagPlanCommands(bedrockTagPlan.commands)
                } else if (bedrockUserPrefix != null) {
                    ExecuteConverter.composeTellrawCommand(bedrockUserPrefix, bedrockPlain)
                } else {
                    bedrockPlain
                }

                // Simpler translate：把完整消息里的 marker 按行替换，保留 token 前后的文本。
                var simplePlan: com.tellraw.app.util.SimpleTranslatePlanner.Result? = null
                if (simpleTable != null) {
                    val simpleWarnings = mutableListOf<String>()
                    simplePlan = com.tellraw.app.util.SimpleTranslatePlanner.plan(
                        table = simpleTable,
                        javaMessageJson = javaJson,
                        bedrockMessageJson = bedrockJson,
                        javaSelector = javaSelector,
                        bedrockSelector = bedrockSelector,
                        javaPrefix = javaUserPrefix,
                        bedrockPrefix = bedrockUserPrefix,
                        includeDefaultFallback = hasSurrounding,
                        context = applicationContext,
                        nbtSyntax = nbtSyntax,
                        target = target,
                        mNHandling = mNHandling,
                        mnCFEnabled = _mnCFEnabled.value,
                        separatorAsTextComponent = _separatorAsTextComponent.value,
                        bedrockColorToRgb = _bedrockColorToRgb.value,
                        warnings = simpleWarnings,
                        allowMultiCmdTag = _allowMultiCmdTag.value,
                        chainAnchor = _chainAnchorEnabled.value,
                        javaRawPrefix = _executePrefixInput.value.takeIf {
                            _executePrefixEnabled.value && it.isNotBlank()
                        }
                    )
                    allReminders.addAll(simpleWarnings)
                }
                
                // 新旧写法混用 -> 问一嘴（版本差异规范 2.4）。
                // 只在"从没混用 -> 出现混用"这一刻问一次；用户在对话框里的选择会覆盖本次输出。
                if (syntaxOverride == null) {
                    val mixed = listOf(selector, _executePrefixInput.value).any {
                        com.tellraw.app.util.VersionDiff.decide(
                            com.tellraw.app.util.VersionDiff.NbtSyntax.FOLLOW_INPUT, it
                        ) == com.tellraw.app.util.VersionDiff.Decision.ASK
                    }
                    if (mixed && !syntaxMixAsked) {
                        syntaxMixAsked = true
                        _showSyntaxMixedDialog.value = true
                    } else if (!mixed) {
                        syntaxMixAsked = false
                    }
                }

                // V2：按目标版本规划（tellraw 不可用 -> say；越界特性 -> 提醒）
                // 输入用到"最新版已移除"的写法时，问一次：同版本对应 / 最新版。
                // 只扫描选择器/前置命令；消息正文里出现 "items"/"@n" 等词不算使用了该特性
                val combinedInput = "$selector ${_executePrefixInput.value}"
                val removedHit = com.tellraw.app.model.RemovedFeatureDetector.detect(combinedInput)
                if (versionOverride == null && _targetVersion.value == "-1" && removedHit != null) {
                    if (!versionChoiceAsked) {
                        versionChoiceAsked = true
                        pendingRemovedSuggestion = removedHit.suggested
                        _versionChoiceReason.value =
                            "${removedHit.marker} 在最新版已不支持；可改用同版本（" +
                                "${removedHit.suggested.edition} ${removedHit.suggested.parts.joinToString(".")}）或最新版"
                        _showVersionChoiceDialog.value = true
                    }
                } else if (removedHit == null) {
                    versionChoiceAsked = false
                }
                // 只对目标版本实际使用的那一版输出做特性扫描；引号/NBT 字符串里的文字不算
                val targetIsBedrock = target?.edition == com.tellraw.app.model.VersionSpec.Edition.BEDROCK
                val featureSelector = if (targetIsBedrock) bedrockFilteredSelector else finalJavaTarget
                val featurePrefix = if (targetIsBedrock) {
                    bedrockUserPrefix
                } else {
                    listOfNotNull(
                        javaUserPrefix,
                        javaInnerTokens?.joinToString(" "),
                        contentAs?.extraTokens?.joinToString(" ")
                    ).joinToString(" ").takeIf { it.isNotBlank() }
                }
                val used = com.tellraw.app.model.TargetVersionPlanner.featuresUsedBy(
                    featureSelector, featurePrefix
                )
                val plan = com.tellraw.app.model.TargetVersionPlanner.plan(target, used)
                allReminders.addAll(plan.notes)
                var finalJava: String
                var finalBedrock: String
                if (plan.kind == com.tellraw.app.model.TargetVersionPlanner.OutputKind.SAY) {
                    // say 不支持文本组件和 execute；尽量保留文字与 translate 参数，并明确说明不可表达的部分。
                    val sayComponents = com.tellraw.app.util.TextComponentHelper
                        .parseTextComponents(messageToUse)
                        .filterNot(::isSimpleToken)
                    val sayText = com.tellraw.app.util.TextComponentHelper.flattenToPlainText(sayComponents)
                    if (sayComponents.any {
                            it.type == com.tellraw.app.util.TextComponentHelper.ComponentType.SELECTOR ||
                                it.type == com.tellraw.app.util.TextComponentHelper.ComponentType.SCORE ||
                                it.type == com.tellraw.app.util.TextComponentHelper.ComponentType.KEYBIND ||
                                it.type == com.tellraw.app.util.TextComponentHelper.ComponentType.NBT ||
                                it.type == com.tellraw.app.util.TextComponentHelper.ComponentType.OBJECT
                        }
                    ) {
                        allReminders.add("say 不能解析 selector/score/keybind/nbt/object；这些组件已按原始标识文字输出")
                    }
                    if (selector.isNotBlank() && selector != "@a") {
                        allReminders.add("say 不能限定收件人：原选择器 $selector 已丢弃，消息会广播给所有人")
                    }
                    if (_executePrefixInput.value.isNotBlank()) {
                        allReminders.add("say 不支持 execute 前缀：原前缀已丢弃")
                    }
                    finalJava = "say $sayText"
                    finalBedrock = "say $sayText"
                    if (simpleTable != null) {
                        allReminders.add("目标版本只能用 say，Simpler translate 无法按收信人替换内容；本次已忽略参数表")
                    }
                } else {
                    val sp = simplePlan
                    if (simpleTable != null && sp != null &&
                        (sp.java.isNotEmpty() || sp.bedrock.isNotEmpty())
                    ) {
                        finalJava = sp.java.joinToString("\n")
                        finalBedrock = sp.bedrock.joinToString("\n")
                    } else if (simpleTable != null) {
                        allReminders.add("Simpler token 没有进入消息 JSON；已退化为去掉 token 的普通 tellraw")
                        finalJava = com.tellraw.app.util.SimpleTranslatePlanner.stripJavaMarker(javaCommand)
                        finalBedrock = com.tellraw.app.util.SimpleTranslatePlanner.stripBedrockMarker(bedrockCommand)
                    } else {
                        finalJava = javaCommand
                        finalBedrock = bedrockCommand
                    }
                }
                _javaCommand.value = finalJava
                _bedrockCommand.value = finalBedrock
                
                // 显示提醒（去重后）
                _warnings.value = (allReminders + _simpleTranslateWarnings.value).distinct()
            } catch (e: IllegalArgumentException) {
                // 处理未知§组合的异常
                _javaCommand.value = ""
                _bedrockCommand.value = ""
                _warnings.value = listOf(e.message ?: applicationContext.getString(R.string.command_generation_error))
            } catch (e: Exception) {
                // 处理其他可能的异常，防止卡死
                _javaCommand.value = ""
                _bedrockCommand.value = ""
                _warnings.value = listOf(applicationContext.getString(R.string.command_generation_error_with_message, e.message ?: ""))
            } finally {
                _isLoading.value = false
            }
        }
    }
    
    /**
     * 当前生效的版本策略：配置项是"跟随输入"时，按输入里的版本特有写法推断成一个具体策略
     * （见 VersionDiff.inferConcreteSyntax）；其余情况直接用配置项。
     */
    private fun effectiveNbtSyntax(vararg texts: String?): com.tellraw.app.util.VersionDiff.NbtSyntax {
        val configured = com.tellraw.app.util.VersionDiff.NbtSyntax.from(_nbtSyntax.value)
        return if (configured == com.tellraw.app.util.VersionDiff.NbtSyntax.FOLLOW_INPUT) {
            com.tellraw.app.util.VersionDiff.inferConcreteSyntax(*texts)
        } else configured
    }

    /**
     * 把用户在"前置命令框"写的 execute 前缀转换成目标版本（需求七.1 / 七.3）。
     *
     * 开关关闭、前置框为空时返回 null（现状行为）；前缀不是合法 execute 前缀时给出提醒并返回 null
     * （"能转的尽量转，不能转的提醒后忽略"）。
     *
     * @param direction Java 输出用 BEDROCK_TO_JAVA（把基岩独有的条件写法转过来），
     *                  基岩输出用 JAVA_TO_BEDROCK；另一个方向的写法会被原样保留。
     */
    private fun convertedUserPrefix(
        direction: ExecuteConverter.Direction,
        versionName: String,
        warnings: MutableList<String>,
        target: com.tellraw.app.model.VersionSpec? = null
    ): String? {
        if (!_executePrefixEnabled.value) return null
        val prefix = _executePrefixInput.value.trim()
        if (prefix.isEmpty()) return null

        val converted = ExecuteConverter.convertExecutePrefix(
            prefix, direction, warnings,
            com.tellraw.app.util.VersionDiff.syntaxForTarget(target)
                ?: syntaxOverride
                ?: effectiveNbtSyntax(_executePrefixInput.value),
            target
        )
        if (converted == null) {
            warnings.add(applicationContext.getString(R.string.execute_prefix_invalid_ignored, versionName))
            return null
        }
        val gated = gateExecuteForTargetVersion(converted, direction, target, warnings)
            ?: return null
        warnings.add(applicationContext.getString(R.string.execute_prefix_applied, versionName, gated))
        return gated
    }

    /**
     * 目标版本硬约束：前置 execute 里用了该版本没有的子命令 -> 无法等效改写，
     * 整个前缀丢弃并提醒（"不能转的舍弃 + 提醒"）。
     */
    private fun gateExecuteForTargetVersion(
        converted: String,
        direction: ExecuteConverter.Direction,
        target: com.tellraw.app.model.VersionSpec?,
        warnings: MutableList<String>
    ): String? {
        if (target == null || target == com.tellraw.app.model.VersionSpec.LATEST) return converted
        val applies = when (direction) {
            ExecuteConverter.Direction.BEDROCK_TO_JAVA ->
                target.edition == com.tellraw.app.model.VersionSpec.Edition.JAVA
            ExecuteConverter.Direction.JAVA_TO_BEDROCK ->
                target.edition == com.tellraw.app.model.VersionSpec.Edition.BEDROCK
        }
        if (!applies) return converted
        val platform = applicationContext.getString(
            if (target.edition == com.tellraw.app.model.VersionSpec.Edition.JAVA)
                R.string.selector_type_java else R.string.selector_type_bedrock
        )
        val label = "$platform ${target.parts.joinToString(".")}"
        fun drop(reason: String): String? {
            warnings.add(applicationContext.getString(R.string.execute_prefix_unsupported_for_target, label, reason))
            return null
        }
        val unsupported =
            com.tellraw.app.model.TargetVersionPlanner.unsupportedExecuteToken(converted, target)
        if (unsupported != null) return drop(unsupported)
        val idEdition = if (direction == ExecuteConverter.Direction.BEDROCK_TO_JAVA)
            com.tellraw.app.model.VanillaIdAvailability.Edition.JAVA
        else com.tellraw.app.model.VanillaIdAvailability.Edition.BEDROCK
        return ExecuteConverter.applyVanillaIdTargetPolicy(converted, idEdition, target, warnings)
    }

    /**
     * 合并两个 execute 前缀（需求第十一节 9：用户写的必须遵从，缺什么补在后面）。
     *
     * execute 是线性执行、后写的会覆盖前面的执行者/坐标，所以"用户写的在前、我们补的在后"
     * 既保留了用户写的子命令，又能让我们补出的 `as <选择器>` / 条件真正生效。
     */
    private fun mergeExecutePrefix(userPrefix: String?, ourTokens: List<String>): String {
        val ourBody = ourTokens.joinToString(" ")
        return if (userPrefix == null) "execute $ourBody" else "$userPrefix $ourBody"
    }
    
    /**
     * 生成Java版tellraw命令，与Python版本一致
     */
    private fun generateJavaCommand(
        selector: String,
        message: String,
        mNHandling: String,
        mnCFEnabled: Boolean = false
    ): String {
        // 过滤Java版不支持的参数
        val (filteredSelector, _) = SelectorConverter.filterSelectorParameters(selector, SelectorType.JAVA, applicationContext)

        // 转换文本为Java版JSON格式
        val javaJson = TextFormatter.convertToJavaJson(message, mNHandling, mnCFEnabled, applicationContext)
        return "tellraw $filteredSelector $javaJson"
    }
    
    /**
     * 生成基岩版tellraw命令，与Python版本一致
     */
    private fun generateBedrockCommand(
        selector: String,
        message: String,
        mNHandling: String,
        mnCFEnabled: Boolean = false
    ): String {
        // 过滤基岩版不支持的参数
        val (filteredSelector, _) = SelectorConverter.filterSelectorParameters(selector, SelectorType.BEDROCK, applicationContext)
        
        // 转换文本为基岩版JSON格式
        val bedrockWarnings = mutableListOf<String>()
        val bedrockJson = TextFormatter.convertToBedrockJson(message, mNHandling, mnCFEnabled, applicationContext, bedrockWarnings)
        
        // 如果有警告，显示给用户
        if (bedrockWarnings.isNotEmpty()) {
            _warnings.value = bedrockWarnings
        }
        
        return "tellraw $filteredSelector $bedrockJson"
    }
    
    fun copyToClipboard(text: String) {
        val clipboard = applicationContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText("Tellraw Command", text)
        clipboard.setPrimaryClip(clip)
    }

    fun shareCommand(command: String) {
        val shareIntent = Intent().apply {
            action = Intent.ACTION_SEND
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, command)
            putExtra(Intent.EXTRA_SUBJECT, applicationContext.getString(R.string.share_subject))
        }
        val chooser = Intent.createChooser(
            shareIntent, applicationContext.getString(R.string.share_tellraw_command)
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            applicationContext.startActivity(chooser)
        } catch (e: Exception) {
            // 没有可用的分享目标：忽略，避免从 Application context 启动时崩溃
        }
    }

    fun clearAll() {
        resetTransientOverrides()
        val selector = _selectorInput.value
        val message = _messageInput.value
        val javaCommand = _javaCommand.value
        val bedrockCommand = _bedrockCommand.value
        
        // 如果有内容，先保存到历史记录
        if (selector.isNotEmpty() || message.isNotEmpty()) {
            viewModelScope.launch {
                historyRepository.addHistory(
                    HistoryItem(
                        selector = selector,
                        message = message,
                        javaCommand = javaCommand,
                        bedrockCommand = bedrockCommand,
                        timestamp = System.currentTimeMillis(),
                        markers = _messageInputWithMarkers.value,
                        executePrefix = _executePrefixInput.value,
                        targetVersion = _targetVersion.value,
                        nbtSyntax = _nbtSyntax.value
                    )
                )
            }
        }
        
        _selectorInput.value = ""
        _messageInput.value = ""
        _messageInputWithMarkers.value = ""
        _javaCommand.value = ""
        _bedrockCommand.value = ""
        _simpleTranslateWarnings.value = emptyList()
        setSimpleBlockJson("")
        if (simpleForcedTextMode) {
            _defaultUseText.value = true
            simpleForcedTextMode = false
        }
        _warnings.value = emptyList()
        _selectorType.value = SelectorType.UNIVERSAL
        _selectedTextComponent.value = null
        _selectedSubComponent.value = null
        _expandedSubComponents.value = emptySet()
        
        // 重置§m和§n计数器
        _mCodeCount.value = 0
        _nCodeCount.value = 0
        lastMessageContent = ""
        
        // 重置后台消息和映射表（含本次使用期间“记住”的 §m/§n 选择）
        backendMessageContent = ""
        mnMappings.clear()
        mnSessionModes.clear()
        mnPendingDialogTypes.clear()
        
        // 重置对话框状态
        _showMNDialog.value = null
        
        // 清空悬停组件类型和内容
        _hoveredComponentType.value = null
        _hoveredComponentContent.value = null
    }
    
    // 历史记录管理函数
    
    /**
     * 删除指定的历史记录
     */
    fun deleteHistoryItem(history: HistoryItem) {
        viewModelScope.launch {
            historyRepository.deleteHistory(history)
            refreshSearchResults()
        }
    }
    
    /**
     * 清空所有历史记录
     */
    fun clearAllHistory() {
        viewModelScope.launch {
            historyRepository.clearHistory()
            refreshSearchResults()
        }
    }
    
    /**
     * 从历史记录加载命令
     */
    fun loadFromHistory(history: HistoryItem) {
        resetTransientOverrides()
        _selectorInput.value = history.selector
        _executePrefixInput.value = history.executePrefix
        _executePrefixEnabled.value = history.executePrefix.isNotBlank()
        persistExecutePrefixNow(history.executePrefix)
        _targetVersion.value = history.targetVersion.ifBlank { "-1" }
        _nbtSyntax.value = history.nbtSyntax.ifBlank { "modern" }
        viewModelScope.launch {
            settingsRepository.setExecutePrefixEnabled(history.executePrefix.isNotBlank())
            settingsRepository.setTargetVersion(_targetVersion.value)
            settingsRepository.setNbtSyntax(_nbtSyntax.value)
        }
        _messageInput.value = history.message
        val historyMarkers = history.markers.ifBlank { markersForPlainText(history.message) }
        val historySimpleBlock = TextComponentHelper.parseTextComponents(historyMarkers)
            .firstOrNull(::isSimpleToken)
            ?.subComponents
            ?.firstOrNull { it.type == TextComponentHelper.SubComponentType.WITH_JSON }
            ?.content
        setSimpleBlockJson(historySimpleBlock.orEmpty())
        _simpleTranslateWarnings.value = emptyList()
        _messageInputWithMarkers.value = historyMarkers
        // 历史里的组件命令：默认 text 模式下也要切到组件模式，否则重新生成会丢组件
        val historyComponents = TextComponentHelper.parseTextComponents(historyMarkers)
        if (_defaultUseText.value && historyComponents.any {
                it.type != TextComponentHelper.ComponentType.TEXT ||
                    it.subComponents.isNotEmpty() ||
                    !it.style.isEmpty()
            }
        ) {
            _defaultUseText.value = false
            viewModelScope.launch {
                settingsRepository.setDefaultUseText(false)
                settingsRepository.saveConfig()
            }
        }
        _javaCommand.value = history.javaCommand
        _bedrockCommand.value = history.bedrockCommand
        _warnings.value = emptyList()
        _hoveredComponentType.value = null
        _hoveredComponentContent.value = null
        _selectedTextComponent.value = null
        _selectedSubComponent.value = null
        detectSelectorType()
        
        // 重置§m和§n计数器
        _mCodeCount.value = 0
        _nCodeCount.value = 0
        lastMessageContent = history.message
        
        // 在混合模式下，重新构建映射表
        if (_mnMixedMode.value) {
            backendMessageContent = ""
            mnMappings.clear()
            updateBackendMessage(history.message)
        } else {
            backendMessageContent = history.message
            mnMappings.clear()
        }
        
        // 重置对话框状态
        _showMNDialog.value = null
    }
    
    // 搜索历史记录
    fun searchHistory(query: String) {
        lastHistoryQuery = query
        viewModelScope.launch {
            val results = historyRepository.searchHistory(query)
            _searchResults.value = results
        }
    }
    
    private suspend fun refreshSearchResults() {
        if (lastHistoryQuery.isNotBlank()) {
            _searchResults.value = historyRepository.searchHistory(lastHistoryQuery)
        }
    }
    
    // 版本检查相关方法
    
    /**
     * 初始化版本检查
     */
    private fun initializeVersionCheck() {
        applicationContext.let { ctx ->
            // 保存当前版本（从BuildConfig获取）
            try {
                val version = ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName
                versionCheckRepository.saveCurrentVersion(version)
            } catch (e: Exception) {
                // 如果获取版本失败，使用默认值
                versionCheckRepository.saveCurrentVersion("1.0.0")
            }
            
            // 检查更新
            checkForUpdates()
        }
    }
    
    /**
     * 检查更新
     */
    fun checkForUpdates() {
        viewModelScope.launch {
            val result = versionCheckRepository.checkForUpdates()
            result.onSuccess { release ->
                if (release != null) {
                    _showUpdateDialog.value = release
                }
            }
        }
    }
    
    /**
     * 打开下载链接
     */
    fun openDownloadUrl(url: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            applicationContext.startActivity(intent)
        } catch (e: Exception) {
            // 没有可用浏览器：忽略
        }
    }
    
    /**
     * 关闭更新对话框
     */
    fun dismissUpdateDialog() {
        _showUpdateDialog.value = null
    }
    
    /**
     * 显示禁用版本检查对话框
     */
    fun showDisableCheckDialog() {
        _showDisableCheckDialog.value = true
    }
    
    /**
     * 关闭禁用版本检查对话框
     */
    fun dismissDisableCheckDialog() {
        _showDisableCheckDialog.value = false
    }
    
    /**
     * 禁用版本检查
     */
    fun disableVersionCheck() {
        versionCheckRepository.disableVersionCheck()
        dismissUpdateDialog()
        dismissDisableCheckDialog()
    }
    
    /**
     * 获取版本检查状态
     */
    fun isVersionCheckDisabled(): Boolean {
        return versionCheckRepository.isVersionCheckDisabled()
    }
    
    // 历史记录存储相关方法
    
    /**
     * 加载历史记录存储设置
     */
    private suspend fun loadHistoryStorageSettings() {
        _historyStorageUri.value = settingsRepository.getHistoryStorageUri()
        // 清理文件名：移除引号和其他非法字符
        val rawFilename = settingsRepository.getHistoryStorageFilename()
        val cleanFilename = rawFilename.trim().replace("\"", "").replace("/", "").replace("\\", "")
        _historyStorageFilename.value = cleanFilename
    }
    
    /**
     * 显示存储设置对话框
     */
    fun showStorageSettings() {
        viewModelScope.launch {
            loadHistoryStorageSettings()
            _showStorageSettingsDialog.value = true
        }
    }
    
    /**
     * 隐藏存储设置对话框
     */
    fun hideStorageSettingsDialog() {
        _showStorageSettingsDialog.value = false
    }
    
    /**
     * 设置历史记录存储URI
     * 检查文件是否存在并处理：有文件提示"文件已存在"，无文件则创建
     */
    fun setHistoryStorageUri(uri: String) {
        viewModelScope.launch {
            settingsRepository.setHistoryStorageUri(uri)
            _historyStorageUri.value = uri
            // 让 HistoryRepository 立即切到新文件并刷新列表/搜索结果
            historyRepository.setStorageUri(uri)
            refreshSearchResults()

            // 检查文件状态
            val filename = _historyStorageFilename.value
            val file = java.io.File(uri, filename)
            
            if (file.exists()) {
                _writeFileMessage.value = "存储目录已设置，目录下已存在同名文件：$filename"
            } else {
                val dir = java.io.File(uri)
                if (dir.exists() && dir.isDirectory && dir.canWrite()) {
                    _writeFileMessage.value = "存储目录已设置：$uri，可写入。点击「选择/创建此文件」按钮创建文件"
                } else {
                    _writeFileMessage.value = "存储目录已设置，但可能没有写权限或目录不存在。点击「选择/创建此文件」按钮尝试创建文件"
                }
            }
        }
    }
    
    /**
     * 显示文件名对话框
     */
    fun showFilenameDialog() {
        _showFilenameDialog.value = _historyStorageFilename.value
    }
    
    /**
     * 隐藏文件名对话框
     */
    fun hideFilenameDialog() {
        _showFilenameDialog.value = null
    }
    
    /**
     * 设置历史记录存储文件名
     * 检查文件是否存在并处理
     */
    fun setHistoryStorageFilename(filename: String) {
        viewModelScope.launch {
            // 清理文件名：移除引号和其他非法字符；清空后回退默认文件名，避免 File(dir, "") 指向目录
            val cleanFilename = filename.trim().replace("\"", "").replace("/", "").replace("\\", "")
                .ifBlank { "TellrawCommand.txt" }
            settingsRepository.setHistoryStorageFilename(cleanFilename)
            _historyStorageFilename.value = cleanFilename
            historyRepository.setStorageFilename(cleanFilename)
            refreshSearchResults()

            // 检查文件状态
            val storagePath = _historyStorageUri.value
            if (storagePath != null) {
                val file = java.io.File(storagePath, cleanFilename)
                
                if (file.exists()) {
                    _writeFileMessage.value = "文件名已设置为：$cleanFilename，该文件已存在"
                } else {
                    _writeFileMessage.value = "文件名已设置为：$cleanFilename，文件尚未创建。点击「选择/创建此文件」按钮创建文件"
                }
            } else {
                _writeFileMessage.value = "文件名已设置为：$cleanFilename，但未设置存储目录。请先选择存储目录"
            }
        }
    }
    
    /**
     * 显示文件已存在对话框
     */
    fun showFileExistsDialog(filename: String) {
        _showFileExistsDialog.value = filename
    }
    
    /**
     * 隐藏文件已存在对话框
     */
    fun hideFileExistsDialog() {
        _showFileExistsDialog.value = null
    }
    
    /**
     * 清除历史记录存储设置
     */
    fun clearHistoryStorageSettings() {
        viewModelScope.launch {
            settingsRepository.setHistoryStorageUri("")
            settingsRepository.setHistoryStorageFilename("TellrawCommand.txt")
            _historyStorageUri.value = null
            _historyStorageFilename.value = "TellrawCommand.txt"
            historyRepository.clearStorageSettings()
            refreshSearchResults()
        }
    }
    
    /**
     * 选择/创建文件
     * 检查文件是否存在：如果文件存在，提示"文件已存在"；如果文件不存在，创建文件并提示"成功使用该目录"
     */
    fun writeHistoryToFile(context: Context) {
        val activity = context as? MainActivity

        // 主动申请权限
        activity?.requestAllFilesAccessIfNeeded(
            onGranted = {
                doSelectOrCreateFile(context)
            },
            onDenied = {
                _writeFileMessage.value = context.getString(R.string.permission_denied)
                _isWritingToFile.value = false
            }
        )
    }
    
    /**
     * 实际执行选择/创建文件
     */
    private fun doSelectOrCreateFile(context: Context) {
        viewModelScope.launch {
            _isWritingToFile.value = true
            _writeFileMessage.value = null
            
            try {
                val storagePath = settingsRepository.getHistoryStorageUri()
                val filename = settingsRepository.getHistoryStorageFilename()
                
                if (storagePath == null) {
                    // 未选择文件夹
                    _writeFileMessage.value = "请先选择存储目录"
                    _isWritingToFile.value = false
                    return@launch
                }
                
                // 使用文件管理器选择的目录
                val file = java.io.File(storagePath, filename)
                
                // 检查文件是否存在
                if (file.exists()) {
                    // 文件已存在
                    _writeFileMessage.value = context.getString(R.string.file_exists_hint)
                } else {
                    // 文件不存在，创建它
                    try {
                        file.createNewFile()
                        _writeFileMessage.value = context.getString(R.string.file_created_successfully)
                    } catch (e: Exception) {
                        _writeFileMessage.value = context.getString(R.string.file_create_failed) + ": ${e.message}"
                    }
                }
            } catch (e: Exception) {
                _writeFileMessage.value = context.getString(R.string.create_file_failed) + ": ${e.message}"
            } finally {
                _isWritingToFile.value = false
            }
        }
    }
    
    /**
     * 追加写入到文件
     */
    private fun appendToFile(file: java.io.File, historyList: List<HistoryItem>) {
        for (item in historyList) {
            val content = historyRepository.buildSingleHistoryItem(item)
            file.appendText(content)
        }
    }
    
    /**
     * 创建新文件并写入
     */
    fun createNewFile(context: Context, newFilename: String, historyList: List<HistoryItem>) {
        viewModelScope.launch {
            _isWritingToFile.value = true
            _writeFileMessage.value = null
            
            try {
                val storagePath = settingsRepository.getHistoryStorageUri()
                
                if (storagePath == null) {
                    writeToFileInSandbox(context, newFilename, historyList)
                    return@launch
                }
                
                val file = java.io.File(storagePath, newFilename)
                
                // 如果新文件已存在，追加写入
                if (file.exists()) {
                    appendToFile(file, historyList)
                } else {
                    // 创建新文件并写入
                    file.createNewFile()
                    appendToFile(file, historyList)
                }
                
                // 更新文件名设置（同时同步 HistoryRepository，避免它之后写配置时把旧文件名写回）
                settingsRepository.setHistoryStorageFilename(newFilename)
                historyRepository.setStorageFilename(newFilename)
                _historyStorageFilename.value = newFilename
                
                _writeFileMessage.value = context.getString(R.string.write_success, historyList.size)
            } catch (e: Exception) {
                _writeFileMessage.value = context.getString(R.string.create_file_failed) + ": ${e.message}"
            } finally {
                _isWritingToFile.value = false
                hideFileExistsDialog()
            }
        }
    }
    
    /**
     * 将历史记录写入应用沙盒（追加模式）
     */
    private suspend fun writeToFileInSandbox(context: Context, filename: String, historyList: List<HistoryItem>) {
        try {
            val file = java.io.File(context.filesDir, filename)
            
            // 确保文件存在
            if (!file.exists()) {
                file.createNewFile()
            }
            
            // 追加写入历史记录
            for (item in historyList) {
                val content = historyRepository.buildHistoryContent(item)
                file.appendText(content)
            }
            
            _writeFileMessage.value = context.getString(R.string.write_success, historyList.size)
        } catch (e: Exception) {
            _writeFileMessage.value = context.getString(R.string.create_file_failed) + ": ${e.message}"
        } finally {
            _isWritingToFile.value = false
        }
    }
    
    /**
     * 使用现有文件追加历史记录
     */
    fun appendToExistingFile(context: Context, historyList: List<HistoryItem>) {
        viewModelScope.launch {
            _isWritingToFile.value = true
            _writeFileMessage.value = null
            
            try {
                val storagePath = settingsRepository.getHistoryStorageUri()
                val filename = settingsRepository.getHistoryStorageFilename()
                
                if (storagePath == null) {
                    // 未选择文件夹，在沙盒中追加
                    appendToFileInSandbox(context, filename, historyList)
                    return@launch
                }
                
                // 使用文件管理器选择的目录
                val file = java.io.File(storagePath, filename)
                
                // 生成历史记录内容
                val content = StringBuilder()
                for (item in historyList) {
                    content.append(historyRepository.buildHistoryContent(item))
                }
                
                // 追加写入文件
                file.appendText(content.toString())
                
                _writeFileMessage.value = context.getString(R.string.append_success, historyList.size)
            } catch (e: Exception) {
                _writeFileMessage.value = context.getString(R.string.append_file_failed) + ": ${e.message}"
            } finally {
                _isWritingToFile.value = false
            }
        }
    }
    
    /**
     * 在应用沙盒中追加历史记录
     */
    private suspend fun appendToFileInSandbox(context: Context, filename: String, historyList: List<HistoryItem>) {
        try {
            val file = java.io.File(context.filesDir, filename)
            
            // 生成历史记录内容
            val content = StringBuilder()
            for (item in historyList) {
                content.append(historyRepository.buildHistoryContent(item))
            }
            
            // 追加写入文件
            file.appendText(content.toString())
            
            _writeFileMessage.value = context.getString(R.string.append_success, historyList.size)
        } catch (e: Exception) {
            _writeFileMessage.value = context.getString(R.string.append_file_failed) + ": ${e.message}"
        } finally {
            _isWritingToFile.value = false
        }
    }
    
    // ==================== 文本组件相关方法 ====================
    
    /**
     * 选择文本组件
     * 如果再次点击相同的组件，则取消选择
     */
    fun selectTextComponent(component: TextComponentHelper.ComponentType) {
        if (_selectedTextComponent.value == component) {
            // 再次点击相同的组件，切换选中/取消选中
            if (_selectedSubComponent.value == null) {
                // 当前选中的是主组件，取消选择
                _selectedTextComponent.value = null
                _selectedSubComponent.value = null
                _expandedSubComponents.value = emptySet()
            } else {
                // 当前选中的是副组件，切换回主组件
                _selectedSubComponent.value = null
            }
        } else {
            // 选择新组件，清空之前的状态
            _selectedTextComponent.value = component
            _selectedSubComponent.value = null
            _expandedSubComponents.value = emptySet()
        }
    }
    
    /**
     * 展开/收起副组件
     */
    fun toggleSubComponents(component: TextComponentHelper.ComponentType) {
        val currentExpanded = _expandedSubComponents.value.toMutableSet()
        if (currentExpanded.contains(component.key)) {
            currentExpanded.remove(component.key)
            _selectedSubComponent.value = null
        } else {
            currentExpanded.add(component.key)
        }
        _expandedSubComponents.value = currentExpanded
    }
    
    /**
     * 选择副组件
     */
    fun selectSubComponent(
        subComponent: TextComponentHelper.SubComponentType,
        insertPosition: Int = -1
    ) {
        _selectedSubComponent.value = subComponent
        // 选 with / with(JSON) 时立即把内容继承到新模式（如果光标在某个 translate 里）
        if (insertPosition >= 0 && _selectedTextComponent.value == TextComponentHelper.ComponentType.TRANSLATE &&
            (subComponent == TextComponentHelper.SubComponentType.WITH ||
                subComponent == TextComponentHelper.SubComponentType.WITH_JSON)
        ) {
            val components = TextComponentHelper.parseTextComponents(_messageInputWithMarkers.value).toMutableList()
            var pos = 0
            for (i in components.indices) {
                val c = components[i]
                if (isSimpleToken(c)) continue
                val len = c.content.length + c.subComponents.sumOf { it.content.length }
                if (c.type == TextComponentHelper.ComponentType.TRANSLATE &&
                    insertPosition in pos..(pos + len)
                ) {
                    val migrated = TextComponentHelper.migrateWithMode(
                        c, subComponent == TextComponentHelper.SubComponentType.WITH_JSON
                    )
                    if (migrated.subComponents != c.subComponents) {
                        components[i] = migrated
                        val markers = TextComponentHelper.componentsToText(components)
                        _messageInputWithMarkers.value = markers
                        _messageInput.value = TextComponentHelper.stripComponentMarkers(markers)
                        lastMessageInput = _messageInput.value
                        refreshMixedBackendIfNeeded()
                        generateCommands()
                    }
                    break
                }
                pos += len
            }
        }
    }
    
    /**
     * 打开 translate 的 with 参数构造器。
     * 光标命中已有 translate 时编辑它；否则应用时在光标处新建。
     */
    fun openWithBuilder(insertPosition: Int) {
        openWithBuilderInternal(insertPosition, forcedTranslateOrdinal = null)
    }

    /** 点击 TranslateN 令牌时按序号强制选中，避免相邻组件在边界位置命中前一个。 */
    fun openWithBuilderForTranslate(insertPosition: Int, ordinal: Int) {
        openWithBuilderInternal(insertPosition, forcedTranslateOrdinal = ordinal)
    }

    private fun openWithBuilderInternal(insertPosition: Int, forcedTranslateOrdinal: Int?) {
        val markers = _messageInputWithMarkers.value
        val components = TextComponentHelper.parseTextComponents(markers)
        val normalTranslates = components.withIndex().filter {
            it.value.type == TextComponentHelper.ComponentType.TRANSLATE &&
                !isSimpleToken(it.value)
        }
        val index = (forcedTranslateOrdinal?.let { wanted ->
            normalTranslates.getOrNull(wanted - 1)?.index
        } ?: TextComponentHelper.findTranslateIndexAt(components, insertPosition))
            ?.takeIf { !isSimpleToken(components[it]) }
        val targetOrdinal = index?.let { idx ->
            normalTranslates.indexOfFirst { it.index == idx }.takeIf { it >= 0 }?.plus(1)
        }
        val component = index?.let { components[it] }
        val key = component?.content.orEmpty()
        val fallbackSub = component?.subComponents
            ?.firstOrNull { it.type == TextComponentHelper.SubComponentType.FALLBACK }
        val fallback = fallbackSub?.content.orEmpty()
        val withSub = component?.let { TextComponentHelper.withSubComponent(it) }
        
        var args: List<WithArgDraft> = emptyList()
        var mode = WithBuilderMode.VISUAL
        var rawJson = WithArgCodec.serializePretty(args)
        var rawError: String? = null
        
        if (withSub != null) {
            if (withSub.type == TextComponentHelper.SubComponentType.WITH_JSON) {
                val normalized = if (withSub.content.isBlank()) {
                    "[]"
                } else {
                    try {
                        WithArgCodec.normalizeArgsJson(withSub.content)
                    } catch (e: Exception) {
                        null
                    }
                }
                if (normalized == null) {
                    // 无法解析：保留原文让用户在 JSON 页修正，绝不能静默丢弃
                    mode = WithBuilderMode.JSON
                    rawJson = withSub.content
                    rawError = applicationContext.getString(R.string.with_builder_json_error)
                } else {
                    args = WithArgCodec.parseArgs(normalized)
                    rawJson = WithArgCodec.serializePretty(args)
                }
            } else {
                args = TextComponentHelper.parseWithItems(withSub.content, jsonMode = false)
                    .map { WithArgDraft.Text(it.raw) }
                rawJson = WithArgCodec.serializePretty(args)
            }
        }
        
        _withBuilderState.value = WithBuilderState(
            targetPosition = insertPosition.coerceAtLeast(0),
            targetTranslateOrdinal = targetOrdinal,
            isNew = component == null,
            key = key,
            fallback = fallback,
            fallbackPresent = fallbackSub != null,
            args = args,
            mode = mode,
            rawJson = rawJson,
            rawError = rawError
        )
    }
    
    fun closeWithBuilder() {
        _withBuilderState.value = null
    }
    
    private fun builderJsonError(e: Exception): String {
        val detail = e.message?.takeIf { it.isNotBlank() }
        val prefix = applicationContext.getString(R.string.with_builder_json_error)
        return if (detail == null) prefix else "$prefix: $detail"
    }
    
    fun updateWithBuilderKey(key: String) {
        _withBuilderState.value = _withBuilderState.value?.copy(key = key)
    }
    
    fun updateWithBuilderFallback(fallback: String) {
        val state = _withBuilderState.value ?: return
        // 保留“显式空 fallback”和“没有 fallback”的区别；用户清空已有内容时按移除处理
        val present = when {
            fallback.isNotEmpty() -> true
            state.fallback.isNotEmpty() -> false
            else -> state.fallbackPresent
        }
        _withBuilderState.value = state.copy(fallback = fallback, fallbackPresent = present)
    }
    
    fun setWithBuilderArgs(args: List<WithArgDraft>) {
        val state = _withBuilderState.value ?: return
        _withBuilderState.value = state.copy(
            args = args,
            rawJson = WithArgCodec.serializePretty(args),
            rawError = null
        )
    }
    
    fun setWithBuilderMode(mode: WithBuilderMode) {
        val state = _withBuilderState.value ?: return
        when (mode) {
            WithBuilderMode.JSON -> {
                // 已经在该页时不要重置用户正在编辑的原文/错误
                if (state.mode == WithBuilderMode.JSON) return
                _withBuilderState.value = state.copy(
                    mode = WithBuilderMode.JSON,
                    rawJson = WithArgCodec.serializePretty(state.args),
                    rawError = null
                )
            }
            WithBuilderMode.VISUAL -> {
                if (state.mode == WithBuilderMode.VISUAL) return
                val parsed = try {
                    WithArgCodec.parseArgs(state.rawJson)
                } catch (e: Exception) {
                    _withBuilderState.value = state.copy(
                        rawError = builderJsonError(e)
                    )
                    return
                }
                _withBuilderState.value = state.copy(
                    mode = WithBuilderMode.VISUAL,
                    args = parsed,
                    rawError = null
                )
            }
        }
    }
    
    fun updateWithBuilderRawJson(text: String) {
        val state = _withBuilderState.value ?: return
        val error = try {
            WithArgCodec.normalizeArgsJson(text)
            null
        } catch (e: Exception) {
            builderJsonError(e)
        }
        _withBuilderState.value = state.copy(rawJson = text, rawError = error)
    }
    
    fun applyWithBuilder() {
        val state = _withBuilderState.value ?: return
        if (state.key.isBlank()) return
        
        val argsJson = try {
            if (state.mode == WithBuilderMode.JSON) {
                WithArgCodec.normalizeArgsJson(state.rawJson)
            } else {
                WithArgCodec.serialize(state.args)
            }
        } catch (e: Exception) {
            _withBuilderState.value = state.copy(
                mode = WithBuilderMode.JSON,
                rawJson = if (state.mode == WithBuilderMode.VISUAL) {
                    WithArgCodec.serializePretty(state.args)
                } else state.rawJson,
                rawError = builderJsonError(e)
            )
            return
        }
        
        val markers = try {
            val ordinal = state.targetTranslateOrdinal
            if (ordinal != null && !state.isNew) {
                TextComponentHelper.applyTranslateWithAtOrdinal(
                    _messageInputWithMarkers.value,
                    ordinal,
                    state.key,
                    state.fallback,
                    argsJson,
                    state.fallbackPresent
                ) ?: TextComponentHelper.applyTranslateWithAt(
                    _messageInputWithMarkers.value,
                    state.targetPosition,
                    state.key,
                    state.fallback,
                    argsJson,
                    state.fallbackPresent
                )
            } else {
                TextComponentHelper.applyTranslateWithAt(
                    _messageInputWithMarkers.value,
                    state.targetPosition,
                    state.key,
                    state.fallback,
                    argsJson,
                    state.fallbackPresent
                )
            }
        } catch (e: Exception) {
            _withBuilderState.value = state.copy(
                rawError = builderJsonError(e)
            )
            return
        }
        
        _messageInputWithMarkers.value = appendSimpleToken(markers)
        _messageInput.value = TextComponentHelper.stripComponentMarkers(
            TextComponentHelper.removeSimpleTranslateBlocks(_messageInputWithMarkers.value)
        )
        lastMessageInput = _messageInput.value
        
        if (_defaultUseText.value) {
            _defaultUseText.value = false
            viewModelScope.launch {
                settingsRepository.setDefaultUseText(false)
                settingsRepository.saveConfig()
            }
        }
        
        _selectedTextComponent.value = TextComponentHelper.ComponentType.TRANSLATE
        _selectedSubComponent.value =
            if (argsJson != "[]") TextComponentHelper.SubComponentType.WITH_JSON else null
        _expandedSubComponents.value =
            _expandedSubComponents.value + TextComponentHelper.ComponentType.TRANSLATE.key
        _withBuilderState.value = null
        refreshMixedBackendIfNeeded()
        generateCommands()
    }
    
    /**
     * 更新光标悬停位置的组件类型
     */
    fun updateHoveredComponentType(position: Int) {
        // 使用带标记符的文本获取组件类型和内容
        val componentType = TextComponentHelper.getComponentTypeAtPosition(_messageInputWithMarkers.value, position)
        _hoveredComponentType.value = componentType
        
        // 同时更新组件内容
        val componentContent = TextComponentHelper.getComponentContentAtPosition(_messageInputWithMarkers.value, position)
        _hoveredComponentContent.value = componentContent
    }
    
    /**
     * 删除文本，同时删除对应的组件标记（改进版）
     * 使用位置映射来精确删除，并更新lastMessageInput
     */
    fun deleteTextWithComponent(deletePosition: Int, deletedLength: Int, newText: String) {
        // 更新前台显示的纯文本
        _messageInput.value = newText
        
        // 在后台处理带标记符的文本
        if (!_defaultUseText.value) {
            // 使用位置映射删除文本（类似于updateBackendMessage）
            deleteComponentMarkers(deletePosition, deletedLength, newText)
        } else {
            // 默认 text 模式也要保留已有组件结构
            updateComponentMarkers(newText)
        }
        
        // 更新lastMessageInput
        lastMessageInput = newText
        
        // 更新悬停组件类型
        // 输入框被清空时必须一并清掉悬停状态，否则会残留上一个组件的简介（意见.txt:1-3）
        if (newText.isEmpty()) {
            _hoveredComponentType.value = null
            _hoveredComponentContent.value = null
        } else {
            updateHoveredComponentType(deletePosition - 1)
        }
        
        // 生成命令
        refreshMixedBackendIfNeeded()
        generateCommands()
    }
    
    /**
     * 删除文本组件标记符（改进版，更接近deleteBackendCharacters的做法）
     * 使用位置映射来精确删除前台和后台的文本，并更新lastMessageInput
     */
    private fun deleteComponentMarkers(deletePosition: Int, deletedLength: Int, newText: String) {
        // 如果新文本为空，清空后台文本和映射；Simpler token 仍然保留
        if (newText.isEmpty()) {
            _messageInputWithMarkers.value = appendSimpleToken("")
            lastMessageInput = ""
            return
        }
        
        // 解析当前的带标记符文本，获取组件列表
        val oldComponents = TextComponentHelper.parseTextComponents(_messageInputWithMarkers.value)
        
        // 如果没有旧组件，将前台文本作为纯文本处理
        if (oldComponents.isEmpty()) {
            _messageInputWithMarkers.value = appendSimpleToken(markersForPlainText(newText))
            lastMessageInput = newText
            return
        }
        
        // 找到删除位置所在的组件
        var currentPos = 0
        var targetComponentIndex = -1
        var offsetInTargetComponent = 0
        
        for (i in oldComponents.indices) {
            val component = oldComponents[i]
            if (isSimpleToken(component)) continue
            val componentLength = component.content.length + component.subComponents.sumOf { it.content.length }
            
            if (deletePosition >= currentPos && deletePosition < currentPos + componentLength) {
                targetComponentIndex = i
                offsetInTargetComponent = deletePosition - currentPos
                break
            }
            
            currentPos += componentLength
        }
        
        if (targetComponentIndex == -1) {
            // 没有找到对应的组件，使用updateComponentMarkers重建
            updateComponentMarkers(newText)
            return
        }
        
        // 修改目标组件的内容
        val targetComponent = oldComponents[targetComponentIndex]
        val newComponents = oldComponents.toMutableList()
        
        // 检查删除范围是否在组件内容范围内
        val componentContentLength = targetComponent.content.length + targetComponent.subComponents.sumOf { it.content.length }
        val deleteEndPos = deletePosition + deletedLength
        
        if (deleteEndPos <= componentContentLength) {
            // 完全在组件内删除
            if (offsetInTargetComponent < targetComponent.content.length) {
                // 在主组件内容内删除
                val newContent = targetComponent.content.substring(0, offsetInTargetComponent) +
                               targetComponent.content.substring(Math.min(offsetInTargetComponent + deletedLength, targetComponent.content.length))
                
                newComponents[targetComponentIndex] = TextComponentHelper.TextComponent(
                    targetComponent.type,
                    newContent,
                    targetComponent.subComponents,
                    targetComponent.style
                )
            } else {
                // 在副组件内删除
                // 找到要删除的副组件
                val subComponentOffset = offsetInTargetComponent - targetComponent.content.length
                var subCurrentPos = 0
                var targetSubComponentIndex = -1
                
                for (subIndex in targetComponent.subComponents.indices) {
                    val subLength = targetComponent.subComponents[subIndex].content.length
                    if (subComponentOffset >= subCurrentPos && subComponentOffset < subCurrentPos + subLength) {
                        targetSubComponentIndex = subIndex
                        break
                    }
                    subCurrentPos += subLength
                }
                
                if (targetSubComponentIndex != -1) {
                    // 找到了副组件，更新副组件内容
                    val targetSubComponent = targetComponent.subComponents[targetSubComponentIndex]
                    val offsetInSubComponent = subComponentOffset - subCurrentPos
                    val deleteEndInSubComponent = Math.min(offsetInSubComponent + deletedLength, targetSubComponent.content.length)
                    
                    val newSubContent = targetSubComponent.content.substring(0, offsetInSubComponent) +
                                        targetSubComponent.content.substring(deleteEndInSubComponent)
                    
                    val updatedSubComponents = targetComponent.subComponents.toMutableList()
                    updatedSubComponents[targetSubComponentIndex] = TextComponentHelper.SubComponent(targetSubComponent.type, newSubContent)
                    
                    newComponents[targetComponentIndex] = TextComponentHelper.TextComponent(
                        targetComponent.type,
                        targetComponent.content,
                        updatedSubComponents,
                        targetComponent.style
                    )
                }
            }
        } else {
            // 删除范围跨越多个组件
            // 简化处理：直接使用updateComponentMarkers重建
            updateComponentMarkers(newText)
            return
        }
        
        // 检查组件是否为空，如果为空则删除整个组件
        val updatedComponent = newComponents[targetComponentIndex]
        if (updatedComponent.content.isEmpty() && updatedComponent.subComponents.isEmpty()) {
            newComponents.removeAt(targetComponentIndex)
        }
        
        // 重新构建带标记符的文本
        _messageInputWithMarkers.value = appendSimpleToken(
            TextComponentHelper.componentsToText(newComponents)
        )
        lastMessageInput = newText
    }
    
    /** 在纯文本位置插入一个普通 TEXT 组件（用于"逗号作为普通文本"等）。 */
    fun insertPlainTextAt(insertPosition: Int, text: String) {
        if (_defaultUseText.value) {
            // 默认 text 模式：直接改纯文本
            val plain = _messageInput.value
            val pos = insertPosition.coerceIn(0, plain.length)
            _messageInput.value = plain.substring(0, pos) + text + plain.substring(pos)
            updateComponentMarkers(_messageInput.value)
            lastMessageInput = _messageInput.value
            refreshMixedBackendIfNeeded()
            generateCommands()
            return
        }
        val comp = TextComponentHelper.TextComponent(TextComponentHelper.ComponentType.TEXT, text)
        val newMarkers = TextComponentHelper.insertComponentAt(
            _messageInputWithMarkers.value, insertPosition, comp
        )
        _messageInputWithMarkers.value = newMarkers
        _messageInput.value = TextComponentHelper.stripComponentMarkers(newMarkers)
        lastMessageInput = _messageInput.value
        refreshMixedBackendIfNeeded()
        generateCommands()
    }

    /**
     * 带组件标记的文本插入（改进版）
     * 使用位置映射来精确插入，并更新lastMessageInput
     */
    fun insertTextWithComponent(insertPosition: Int, textToInsert: String) {
        val currentComponent = _selectedTextComponent.value
        val currentSubComponent = _selectedSubComponent.value
        
        // 处理副组件逻辑
        if (currentSubComponent != null && currentComponent != null && currentComponent.hasSubComponent) {
            // 副组件：如果选中了副组件（如translate的with），输入的内容作为副组件内容
            val components = TextComponentHelper.parseTextComponents(_messageInputWithMarkers.value)
            val updatedComponents = processSubComponentInsertion(components, insertPosition, textToInsert, currentComponent, currentSubComponent)
            val newText = TextComponentHelper.componentsToText(updatedComponents)
            _messageInputWithMarkers.value = newText
        } else if (currentComponent != null && currentComponent != TextComponentHelper.ComponentType.TEXT) {
            // 主组件：选中了主组件，输入的内容作为主组件内容
            // 检查是否需要创建新组件还是汇入现有组件
            val newText = TextComponentHelper.insertTextWithComponent(
                _messageInputWithMarkers.value,
                insertPosition,
                textToInsert,
                currentComponent
            )
            _messageInputWithMarkers.value = newText
        } else if (currentComponent == TextComponentHelper.ComponentType.TEXT) {
            // 选中了TEXT组件，调用insertTextWithComponent创建text组件标记
            val newText = TextComponentHelper.insertTextWithComponent(
                _messageInputWithMarkers.value,
                insertPosition,
                textToInsert,
                currentComponent
            )
            _messageInputWithMarkers.value = newText
        } else {
            // 未选中组件：插入 TEXT 组件（会转义敏感符号）
            _messageInputWithMarkers.value = TextComponentHelper.insertComponentAt(
                _messageInputWithMarkers.value, insertPosition,
                TextComponentHelper.TextComponent(TextComponentHelper.ComponentType.TEXT, textToInsert)
            )
        }
        
        // 更新前台显示的纯文本（去除标记符）
        _messageInputWithMarkers.value = appendSimpleToken(_messageInputWithMarkers.value)
        val plainText = TextComponentHelper.stripComponentMarkers(_messageInputWithMarkers.value)
        _messageInput.value = plainText
        
        // 更新lastMessageInput
        lastMessageInput = plainText
        
        refreshMixedBackendIfNeeded()
        generateCommands()
    }
    
    /**
     * 处理副组件的插入逻辑
     */
    private fun processSubComponentInsertion(
        components: List<TextComponentHelper.TextComponent>,
        insertPosition: Int,
        textToInsert: String,
        targetComponent: TextComponentHelper.ComponentType,
        targetSubComponent: TextComponentHelper.SubComponentType
    ): List<TextComponentHelper.TextComponent> {
        val result = mutableListOf<TextComponentHelper.TextComponent>()
        var currentPos = 0
        var processed = false

        for (component in components) {
            if (component.type == TextComponentHelper.ComponentType.TRANSLATE &&
                component.content == TextComponentHelper.SIMPLE_TRANSLATE_KEY
            ) {
                result.add(component)
                continue
            }
            val componentLength = component.content.length + component.subComponents.sumOf { it.content.length }

            if (!processed && component.type == targetComponent &&
                insertPosition >= currentPos && insertPosition <= currentPos + componentLength
            ) {
                val offset = insertPosition - currentPos
                if (offset < component.content.length) {
                    val newContent = component.content.substring(0, offset) +
                        textToInsert + component.content.substring(offset)
                    result.add(component.copy(content = newContent))
                } else {
                    // 光标在副组件里：按实际位置插入（而不是一律追加到末尾）
                    var remaining = offset - component.content.length
                    val subs = component.subComponents.toMutableList()
                    var inserted = false
                    for (i in subs.indices) {
                        val len = subs[i].content.length
                        if (remaining <= len) {
                            val c = subs[i].content
                            subs[i] = TextComponentHelper.SubComponent(
                                subs[i].type,
                                c.substring(0, remaining) + textToInsert + c.substring(remaining)
                            )
                            inserted = true
                            break
                        }
                        remaining -= len
                    }
                    if (inserted) {
                        result.add(component.copy(subComponents = subs))
                    } else {
                        // 光标在组件末尾：按选中的副组件追加（需要时先做 with 模式迁移）
                        val migrated = if (targetSubComponent == TextComponentHelper.SubComponentType.WITH ||
                            targetSubComponent == TextComponentHelper.SubComponentType.WITH_JSON
                        ) {
                            TextComponentHelper.migrateWithMode(
                                component,
                                targetSubComponent == TextComponentHelper.SubComponentType.WITH_JSON
                            )
                        } else component
                        val updated = migrated.subComponents.toMutableList()
                        val index = updated.indexOfFirst { it.type == targetSubComponent }
                        if (index >= 0) {
                            val old = updated[index]
                            updated[index] = TextComponentHelper.SubComponent(old.type, old.content + textToInsert)
                        } else {
                            updated.add(TextComponentHelper.SubComponent(targetSubComponent, textToInsert))
                        }
                        result.add(TextComponentHelper.TextComponent(migrated.type, migrated.content, updated, migrated.style))
                    }
                }
                processed = true
            } else {
                result.add(component)
            }

            currentPos += componentLength
        }

        if (!processed) {
            // 光标不在目标组件里（常见于空输入/刚选类型）：新建一个组件，别把字符吞掉
            val newComponent = TextComponentHelper.TextComponent(
                targetComponent,
                "",
                mutableListOf(TextComponentHelper.SubComponent(targetSubComponent, textToInsert))
            )
            val markers = TextComponentHelper.componentsToText(components)
            val inserted = TextComponentHelper.insertComponentAt(markers, insertPosition, newComponent)
            return TextComponentHelper.parseTextComponents(inserted)
        }
        return result
    }
    
    /**
     * 清除组件标记（当关闭"默认使用text文本组件"选项时）
     */
    fun clearComponentMarkers() {
        val plainText = TextComponentHelper.stripComponentMarkers(_messageInputWithMarkers.value)
        if (plainText != _messageInputWithMarkers.value) {
            _messageInputWithMarkers.value = appendSimpleToken(markersForPlainText(plainText))
            _messageInput.value = plainText
            // 清空悬停组件类型和内容
            _hoveredComponentType.value = null
            _hoveredComponentContent.value = null
            refreshMixedBackendIfNeeded()
            generateCommands()
        }
    }
    override fun onCleared() {
        val pending = _executePrefixInput.value
        if (pending != executePrefixPersisted) {
            executePrefixSaveJob?.cancel()
            // 离开界面时把防抖中的输入落盘，避免 400ms 内退出丢失
            runBlocking(Dispatchers.IO) {
                settingsRepository.setExecutePrefixInput(pending)
            }
            executePrefixPersisted = pending
        }
        super.onCleared()
    }

}