package com.tellraw.app.ui.screens

import android.content.Context
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.tellraw.app.MainActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Help
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.tellraw.app.R
import com.tellraw.app.data.repository.HistoryItem
import com.tellraw.app.data.remote.GithubRelease
import com.tellraw.app.model.SelectorType
import com.tellraw.app.ui.components.*
import com.tellraw.app.ui.viewmodel.TellrawViewModel
import com.tellraw.app.util.CommandInputParser
import com.tellraw.app.util.TextComponentHelper
import com.tellraw.app.util.VersionDiff
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    onNavigateToHelp: () -> Unit,
    onNavigateToGrid: () -> Unit,
    viewModel: TellrawViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val activity = context as? MainActivity
    
    val selectorInput by viewModel.selectorInput.collectAsState()
    val messageInput by viewModel.messageInput.collectAsState()
    val messageMarkers by viewModel.messageInputWithMarkers.collectAsState()
    val simpleTranslateNesting by viewModel.simpleTranslateNesting.collectAsState()
    val chainAnchorEnabled by viewModel.chainAnchorEnabled.collectAsState()
    var showSimpleTranslateGroups by rememberSaveable { mutableStateOf(false) }
    var simpleInitialBlock by rememberSaveable { mutableStateOf<String?>(null) }
    var simpleInsertPosition by rememberSaveable { mutableStateOf<Int?>(null) }
    val targetVersion by viewModel.targetVersion.collectAsState()
    val javaCommand by viewModel.javaCommand.collectAsState()
    val bedrockCommand by viewModel.bedrockCommand.collectAsState()
    val warnings by viewModel.warnings.collectAsState()
    val selectorType by viewModel.selectorType.collectAsState()
    val useJavaFontStyle by viewModel.useJavaFontStyle.collectAsState()
    val mnMixedMode by viewModel.mnMixedMode.collectAsState()
    val mnCFEnabled by viewModel.mnCFEnabled.collectAsState()
    val javaBedrockMixedMode by viewModel.javaBedrockMixedMode.collectAsState()
    val defaultUseText by viewModel.defaultUseText.collectAsState()
    val executePrefixEnabled by viewModel.executePrefixEnabled.collectAsState()
    val separatorAsTextComponent by viewModel.separatorAsTextComponent.collectAsState()
    val bedrockColorToRgb by viewModel.bedrockColorToRgb.collectAsState()
    val asSensitive by viewModel.asSensitive.collectAsState()
    val allowMultiCmdTag by viewModel.allowMultiCmdTag.collectAsState()
    val showRawConvertDialog by viewModel.showRawConvertDialog.collectAsState()
    val rawConvertInput by viewModel.rawConvertInput.collectAsState()
    val rawConvertJava by viewModel.rawConvertJava.collectAsState()
    val rawConvertBedrock by viewModel.rawConvertBedrock.collectAsState()
    val rawConvertWarnings by viewModel.rawConvertWarnings.collectAsState()
    val showVersionChoiceDialog by viewModel.showVersionChoiceDialog.collectAsState()
    val versionChoiceReason by viewModel.versionChoiceReason.collectAsState()
    val nbtSyntax by viewModel.nbtSyntax.collectAsState()
    val showSyntaxMixedDialog by viewModel.showSyntaxMixedDialog.collectAsState()
    val showMNDialog by viewModel.showMNDialog.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val showUpdateDialog by viewModel.showUpdateDialog.collectAsState()
    val showDisableCheckDialog by viewModel.showDisableCheckDialog.collectAsState()
    val showJavaBedrockMixedModeWarningDialog by viewModel.showJavaBedrockMixedModeWarningDialog.collectAsState()
    var showCommaChoiceDialog by rememberSaveable { mutableStateOf(false) }
    
    // 文本组件相关状态
    val selectedTextComponent by viewModel.selectedTextComponent.collectAsState()
    val expandedSubComponents by viewModel.expandedSubComponents.collectAsState()
    val selectedSubComponent by viewModel.selectedSubComponent.collectAsState()
    val hoveredComponentType by viewModel.hoveredComponentType.collectAsState()
    val hoveredComponentContent by viewModel.hoveredComponentContent.collectAsState()
    val withBuilderState by viewModel.withBuilderState.collectAsState()
    
    // 历史记录存储相关状态
    val showStorageSettingsDialog by viewModel.showStorageSettingsDialog.collectAsState()
    val showFilenameDialog by viewModel.showFilenameDialog.collectAsState()
    val showFileExistsDialog by viewModel.showFileExistsDialog.collectAsState()
    val historyStorageUri by viewModel.historyStorageUri.collectAsState()
    val historyStorageFilename by viewModel.historyStorageFilename.collectAsState()
    val isWritingToFile by viewModel.isWritingToFile.collectAsState()
    val writeFileMessage by viewModel.writeFileMessage.collectAsState()
    
    // 文件选择器相关状态
    val showDirectoryPickerDialog = rememberSaveable { mutableStateOf(false) }
    
    // 用于跟踪光标位置的状态
    val messageTextFieldValue = rememberSaveable(
        stateSaver = androidx.compose.ui.text.input.TextFieldValue.Saver
    ) { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(messageInput)) }
    
    // 进程重建后 TextFieldValue / 选择器 / 组件标记由 rememberSaveable 恢复，而 ViewModel 是空的：
    // 首次回填草稿，不能让 LaunchedEffect 用空值把它清掉，也不能把带组件的消息压平成纯文本。
    var savedSelector by rememberSaveable { mutableStateOf(selectorInput) }
    var savedMarkers by rememberSaveable { mutableStateOf(messageMarkers) }
    var restoredDraftPending by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        if (restoredDraftPending) {
            restoredDraftPending = false
            val restoredText = messageTextFieldValue.value.text
            val targetSelector = if (selectorInput.isEmpty()) savedSelector else selectorInput
            val targetMarkers = if (messageMarkers.isEmpty()) savedMarkers else messageMarkers
            val needSelector = selectorInput.isEmpty() && targetSelector.isNotEmpty()
            val needMarkers = messageMarkers.isEmpty() && targetMarkers.isNotEmpty()
            val needText = messageInput.isEmpty() && messageMarkers.isEmpty() && targetMarkers.isEmpty() &&
                restoredText.isNotEmpty()
            if (needSelector || needMarkers || needText) {
                viewModel.restoreDraft(targetSelector, targetMarkers)
                if (needText) viewModel.updateMessage(restoredText)
            }
        }
    }
    LaunchedEffect(selectorInput, messageMarkers) {
        if (!restoredDraftPending) {
            savedSelector = selectorInput
            savedMarkers = messageMarkers
        }
    }
    LaunchedEffect(messageInput) {
        if (messageTextFieldValue.value.text != messageInput) {
            // 保持当前的光标位置（如果可能的话）
            val currentCursorPosition = messageTextFieldValue.value.selection.start
            val newCursorPosition = minOf(currentCursorPosition, messageInput.length)
            
            messageTextFieldValue.value = androidx.compose.ui.text.input.TextFieldValue(
                text = messageInput,
                selection = androidx.compose.ui.text.TextRange(newCursorPosition)
            )
        }
    }
    
    fun insertComponentAtCursor(text: String) {
        val pos = messageTextFieldValue.value.selection.start
        val oldLen = viewModel.messageInput.value.length
        viewModel.insertTextWithComponent(pos, text)
        val newText = viewModel.messageInput.value
        val delta = (newText.length - oldLen).coerceAtLeast(0)
        messageTextFieldValue.value = androidx.compose.ui.text.input.TextFieldValue(
            text = newText,
            selection = androidx.compose.ui.text.TextRange((pos + delta).coerceIn(0, newText.length))
        )
    }

    fun insertPlainAtCursor(text: String) {
        val pos = messageTextFieldValue.value.selection.start
        val oldLen = viewModel.messageInput.value.length
        viewModel.insertPlainTextAt(pos, text)
        val newText = viewModel.messageInput.value
        val delta = (newText.length - oldLen).coerceAtLeast(0)
        messageTextFieldValue.value = androidx.compose.ui.text.input.TextFieldValue(
            text = newText,
            selection = androidx.compose.ui.text.TextRange((pos + delta).coerceIn(0, newText.length))
        )
    }

    // 历史记录状态
    val commandHistory by viewModel.commandHistory.collectAsState(initial = emptyList())
    val searchResults by viewModel.searchResults.collectAsState(initial = emptyList())
    val showHistoryDialog = rememberSaveable { mutableStateOf(false) }
    val showSettingsDialog = rememberSaveable { mutableStateOf(false) }

    // 初始化ViewModel（只在首次组合时调用一次，屏幕旋转时不会重复初始化）
    LaunchedEffect(Unit) {
        viewModel.initialize()
    }

    // 根据屏幕方向选择布局
    if (isLandscape) {
        LandscapeLayout(
            onNavigateToHelp = onNavigateToHelp,
            onNavigateToGrid = onNavigateToGrid,
            onOpenSimpleTranslate = { block ->
                simpleInitialBlock = block ?: viewModel.currentSimpleBlockJson()
                simpleInsertPosition = null
                showSimpleTranslateGroups = true
            },
            onCommaSelected = {
                if (!defaultUseText && selectedTextComponent == TextComponentHelper.ComponentType.TRANSLATE) {
                    if (selectedSubComponent == TextComponentHelper.SubComponentType.WITH) {
                        // 文本模式：插入 with 里的字面逗号
                        insertComponentAtCursor("\\,")
                    } else if (selectedSubComponent == TextComponentHelper.SubComponentType.WITH_JSON) {
                        // JSON 模式：逗号就是 JSON 元素分隔符
                        insertComponentAtCursor(",")
                    } else {
                        showCommaChoiceDialog = true
                    }
                } else if (defaultUseText) {
                    insertPlainAtCursor(",")
                } else {
                    insertComponentAtCursor(",")
                }
            },
            selectorInput = selectorInput,
            messageTextFieldValue = messageTextFieldValue,
            javaCommand = javaCommand,
            bedrockCommand = bedrockCommand,
            warnings = warnings,
            selectorType = selectorType,
            isLoading = isLoading,
            showHistoryDialog = showHistoryDialog,
            showSettingsDialog = showSettingsDialog,
            defaultUseText = defaultUseText,
            selectedTextComponent = selectedTextComponent,
            expandedSubComponents = expandedSubComponents,
            selectedSubComponent = selectedSubComponent,
            hoveredComponentType = hoveredComponentType,
            hoveredComponentContent = hoveredComponentContent,
            viewModel = viewModel
        )
    } else {
        PortraitLayout(
            onNavigateToHelp = onNavigateToHelp,
            onNavigateToGrid = onNavigateToGrid,
            onOpenSimpleTranslate = { block ->
                simpleInitialBlock = block ?: viewModel.currentSimpleBlockJson()
                simpleInsertPosition = null
                showSimpleTranslateGroups = true
            },
            onCommaSelected = {
                if (!defaultUseText && selectedTextComponent == TextComponentHelper.ComponentType.TRANSLATE) {
                    if (selectedSubComponent == TextComponentHelper.SubComponentType.WITH) {
                        // 文本模式：插入 with 里的字面逗号
                        insertComponentAtCursor("\\,")
                    } else if (selectedSubComponent == TextComponentHelper.SubComponentType.WITH_JSON) {
                        // JSON 模式：逗号就是 JSON 元素分隔符
                        insertComponentAtCursor(",")
                    } else {
                        showCommaChoiceDialog = true
                    }
                } else if (defaultUseText) {
                    insertPlainAtCursor(",")
                } else {
                    insertComponentAtCursor(",")
                }
            },
            selectorInput = selectorInput,
            messageTextFieldValue = messageTextFieldValue,
            javaCommand = javaCommand,
            bedrockCommand = bedrockCommand,
            warnings = warnings,
            selectorType = selectorType,
            isLoading = isLoading,
            showHistoryDialog = showHistoryDialog,
            showSettingsDialog = showSettingsDialog,
            defaultUseText = defaultUseText,
            selectedTextComponent = selectedTextComponent,
            expandedSubComponents = expandedSubComponents,
            selectedSubComponent = selectedSubComponent,
            hoveredComponentType = hoveredComponentType,
            hoveredComponentContent = hoveredComponentContent,
            viewModel = viewModel
        )
    }

    // 历史记录对话框
    if (isLandscape && (showSettingsDialog.value || showHistoryDialog.value ||
            showStorageSettingsDialog || showFilenameDialog != null || showFileExistsDialog != null ||
            showMNDialog != null || showDirectoryPickerDialog.value)
    ) {
        // 横屏面板不是 Dialog；用可点击遮罩拦住背后输入。
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.32f))
                .clickable {
                    showSettingsDialog.value = false
                    showHistoryDialog.value = false
                    viewModel.hideStorageSettingsDialog()
                    viewModel.hideFilenameDialog()
                    viewModel.hideFileExistsDialog()
                    if (showMNDialog != null) viewModel.dismissMNDialog()
                    showDirectoryPickerDialog.value = false
                }
        )
    }

    if (showHistoryDialog.value) {
        HistoryDialog(
            historyList = commandHistory,
            searchResults = searchResults,
            onDismiss = { showHistoryDialog.value = false },
            onLoadHistory = { history ->
                viewModel.loadFromHistory(history)
                showHistoryDialog.value = false
            },
            onDeleteHistory = { history ->
                viewModel.deleteHistoryItem(history)
            },
            onClearAll = {
                viewModel.clearAllHistory()
                showHistoryDialog.value = false
            },
            onSearch = { query -> viewModel.searchHistory(query) },
            onShowStorageSettings = { viewModel.showStorageSettings() }
        )
    }

    // §m§n代码处理对话框
    showMNDialog?.let { codeType ->
        MNCodeDialog(
            codeType = codeType,
            onDismiss = { viewModel.dismissMNDialog() },
            onUseJavaFontStyle = { useJava ->
                viewModel.setUseJavaFontStyle(useJava)
                viewModel.dismissMNDialog()
            },
            onMixedModeChoice = { code, choice, remember ->
                viewModel.handleMixedModeChoice(code, choice, remember)
                viewModel.dismissMNDialog()
            },
            mnMixedMode = mnMixedMode
        )
    }
    
    // 新旧写法混用 -> 问一嘴（版本差异规范 2.4）
    if (showSyntaxMixedDialog) {
        SyntaxMixedDialog(
            onChoice = { modern, remember -> viewModel.handleSyntaxMixedChoice(modern, remember) },
            onDismiss = { viewModel.dismissSyntaxMixedDialog() }
        )
    }

    // 设置对话框
    if (showSettingsDialog.value) {
        SettingsDialog(
            useJavaFontStyle = useJavaFontStyle,
            mnMixedMode = mnMixedMode,
            mnCFEnabled = mnCFEnabled,
            javaBedrockMixedMode = javaBedrockMixedMode,
            defaultUseText = defaultUseText,
            executePrefixEnabled = executePrefixEnabled,
            separatorAsTextComponent = separatorAsTextComponent,
            bedrockColorToRgb = bedrockColorToRgb,
            asSensitive = asSensitive,
            allowMultiCmdTag = allowMultiCmdTag,
            simpleTranslateNesting = simpleTranslateNesting,
            chainAnchorEnabled = chainAnchorEnabled,
            nbtSyntax = nbtSyntax,
            targetVersion = targetVersion,
            onTargetVersionChanged = { viewModel.setTargetVersion(it) },
            onDismiss = { showSettingsDialog.value = false },
            onUseJavaFontStyleChanged = { useJava ->
                viewModel.setUseJavaFontStyle(useJava)
            },
            onMNMixedModeChanged = { mixed ->
                viewModel.setMNMixedMode(mixed)
            },
            onMNCFEnabledChanged = { cfEnabled ->
                viewModel.setMNCFEnabled(cfEnabled)
            },
            onJavaBedrockMixedModeChanged = { enabled ->
                viewModel.setJavaBedrockMixedMode(enabled)
            },
            onDefaultUseTextChanged = { enabled ->
                viewModel.setDefaultUseText(enabled)
            },
            onExecutePrefixEnabledChanged = { enabled ->
                viewModel.setExecutePrefixEnabled(enabled)
            },
            onSeparatorAsTextComponentChanged = { enabled ->
                viewModel.setSeparatorAsTextComponent(enabled)
            },
            onBedrockColorToRgbChanged = { enabled ->
                viewModel.setBedrockColorToRgb(enabled)
            },
            onAsSensitiveChanged = { enabled ->
                viewModel.setAsSensitive(enabled)
            },
            onAllowMultiCmdTagChanged = { enabled ->
                viewModel.setAllowMultiCmdTag(enabled)
            },
            onSimpleTranslateNestingChanged = { enabled ->
                viewModel.setSimpleTranslateNesting(enabled)
            },
            onChainAnchorEnabledChanged = { enabled ->
                viewModel.setChainAnchorEnabled(enabled)
            },
            onNbtSyntaxChanged = { v ->
                viewModel.setNbtSyntax(v)
            },
            onOpenRawConvert = { viewModel.openRawConvertDialog() }
        )
    }
    
    // 更新对话框
    showUpdateDialog?.let { release ->
        UpdateDialog(
            release = release,
            onDismiss = { viewModel.dismissUpdateDialog() },
            onOpenUrl = { url -> viewModel.openDownloadUrl(url) }
        )
    }
    
    // 禁用版本检查对话框
    if (showDisableCheckDialog) {
        DisableCheckDialog(
            onConfirm = { viewModel.disableVersionCheck() },
            onDismiss = { viewModel.dismissDisableCheckDialog() }
        )
    }
    
    // JAVA/基岩混合模式警告对话框
    if (showJavaBedrockMixedModeWarningDialog) {
        JavaBedrockMixedModeWarningDialog(
            onConfirm = { viewModel.confirmJavaBedrockMixedMode() },
            onDismiss = { viewModel.dismissJavaBedrockMixedModeWarningDialog() }
        )
    }
    
    // V2：输入不被最新版支持 -> 同版本 / 最新版
    if (showVersionChoiceDialog) {
        VersionChoiceDialog(
            reason = versionChoiceReason,
            onSameVersion = { viewModel.handleVersionChoice(true) },
            onLatest = { viewModel.handleVersionChoice(false) },
            onDismiss = { viewModel.dismissVersionChoiceDialog() }
        )
    }

    // D4：整条命令 / 裸 JSON 转换对话框
    if (showRawConvertDialog) {
        RawCommandConvertDialog(
            input = rawConvertInput,
            javaCommand = rawConvertJava,
            bedrockCommand = rawConvertBedrock,
            warnings = rawConvertWarnings,
            onInputChange = { viewModel.updateRawConvertInput(it) },
            onApply = { viewModel.applyRawConvertToGenerator() },
            onDismiss = { viewModel.closeRawConvertDialog() }
        )
    }

    // 横屏的面板不是 Dialog，必须显式接管返回键；否则返回会直接退出 Activity。
    BackHandler(enabled = showSettingsDialog.value) { showSettingsDialog.value = false }
    BackHandler(enabled = showHistoryDialog.value) { showHistoryDialog.value = false }
    BackHandler(enabled = showStorageSettingsDialog) { viewModel.hideStorageSettingsDialog() }
    BackHandler(enabled = showFilenameDialog != null) { viewModel.hideFilenameDialog() }
    BackHandler(enabled = showFileExistsDialog != null) { viewModel.hideFileExistsDialog() }
    BackHandler(enabled = showMNDialog != null) { viewModel.dismissMNDialog() }
    BackHandler(enabled = showDirectoryPickerDialog.value) { showDirectoryPickerDialog.value = false }

    if (showSimpleTranslateGroups) {
        SimpleTranslateGroupDialog(
            initialBlockJson = simpleInitialBlock,
            onComplete = { blockJson, warnings ->
                viewModel.setSimpleTranslateOutput(blockJson, warnings, simpleInsertPosition)
            },
            onRemove = if (simpleInitialBlock != null) {
                { viewModel.removeSimpleTranslate() }
            } else null,
            onDismiss = {
                showSimpleTranslateGroups = false
                simpleInitialBlock = null
                simpleInsertPosition = null
            }
        )
    }

    // translate 的 with 参数构造器（竖屏/横屏共用）
    withBuilderState?.let { state ->
        WithBuilderDialog(
            state = state,
            simpleMode = simpleTranslateNesting,
            onOpenSimpleTranslate = {
                val targetPosition = state.targetPosition
                viewModel.closeWithBuilder()
                simpleInitialBlock = viewModel.currentSimpleBlockJson()
                simpleInsertPosition = targetPosition
                showSimpleTranslateGroups = true
            },
            onDismiss = { viewModel.closeWithBuilder() },
            onKeyChange = { viewModel.updateWithBuilderKey(it) },
            onFallbackChange = { viewModel.updateWithBuilderFallback(it) },
            onArgsChange = { viewModel.setWithBuilderArgs(it) },
            onModeChange = { viewModel.setWithBuilderMode(it) },
            onRawJsonChange = { viewModel.updateWithBuilderRawJson(it) },
            onApply = { viewModel.applyWithBuilder() }
        )
    }

    if (showCommaChoiceDialog) {
        AlertDialog(
            onDismissRequest = { showCommaChoiceDialog = false },
            title = { Text("逗号插入到哪里？") },
            text = {
                Text("当前选中了 translate 组件。with 要按纯文本还是 JSON 组件处理？")
            },
            confirmButton = {
                TextButton(onClick = {
                    if (selectedTextComponent != TextComponentHelper.ComponentType.TRANSLATE) {
                        viewModel.selectTextComponent(TextComponentHelper.ComponentType.TRANSLATE)
                    }
                    viewModel.selectSubComponent(TextComponentHelper.SubComponentType.WITH)
                    insertComponentAtCursor("\\,")
                    showCommaChoiceDialog = false
                }) { Text("纯文本 with（\\,）") }
            },
            dismissButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = {
                        if (selectedTextComponent != TextComponentHelper.ComponentType.TRANSLATE) {
                            viewModel.selectTextComponent(TextComponentHelper.ComponentType.TRANSLATE)
                        }
                        viewModel.selectSubComponent(TextComponentHelper.SubComponentType.WITH_JSON)
                        insertComponentAtCursor(",")
                        showCommaChoiceDialog = false
                    }) { Text("JSON 组件 with（,）") }
                    TextButton(onClick = {
                        insertPlainAtCursor(",")
                        showCommaChoiceDialog = false
                    }) { Text("普通文本逗号（,）") }
                    TextButton(onClick = { showCommaChoiceDialog = false }) { Text("取消") }
                }
            }
        )
    }

    // 历史记录存储设置对话框
    if (showStorageSettingsDialog) {
        HistoryStorageSettingsDialog(
            storageUri = historyStorageUri,
            filename = historyStorageFilename,
            onDismiss = { viewModel.hideStorageSettingsDialog() },
            onSelectDirectory = {
                activity?.checkAndRequestStoragePermission(
                    onGranted = {
                        showDirectoryPickerDialog.value = true
                    },
                    onDenied = {
                        // 权限被拒绝，不显示文件选择器
                    }
                )
            },
            onEditFilename = { viewModel.showFilenameDialog() },
            onClearSettings = { viewModel.clearHistoryStorageSettings() },
            onWriteToFile = {
                viewModel.writeHistoryToFile(context)
            },
            onGrantAllFilesAccess = {
                activity?.requestAllFilesAccessPermission()
            },
            isWriting = isWritingToFile,
            writeMessage = writeFileMessage
        )
    }
    
    // 文件选择器对话框
    if (showDirectoryPickerDialog.value) {
        DirectoryPickerDialog(
            initialPath = historyStorageUri,
            onDismiss = { showDirectoryPickerDialog.value = false },
            onDirectorySelected = { path ->
                viewModel.setHistoryStorageUri(path)
                showDirectoryPickerDialog.value = false
            }
        )
    }
    
    // 文件名输入对话框
    showFilenameDialog?.let { currentFilename ->
        FilenameInputDialog(
            currentFilename = currentFilename,
            onDismiss = { viewModel.hideFilenameDialog() },
            onConfirm = { filename ->
                viewModel.setHistoryStorageFilename(filename)
                viewModel.hideFilenameDialog()
            }
        )
    }
    
    // 文件已存在对话框
    showFileExistsDialog?.let { filename ->
        FileExistsDialog(
            filename = filename,
            onDismiss = { viewModel.hideFileExistsDialog() },
            onAppendToExisting = {
                viewModel.appendToExistingFile(context, commandHistory.toList())
                viewModel.hideFileExistsDialog()
            },
            onCustomize = {
                viewModel.showFilenameDialog()
                viewModel.hideFileExistsDialog()
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PortraitLayout(
    onNavigateToHelp: () -> Unit,
    onNavigateToGrid: () -> Unit,
    onOpenSimpleTranslate: (String?) -> Unit,
    onCommaSelected: () -> Unit,
    selectorInput: String,
    messageTextFieldValue: MutableState<androidx.compose.ui.text.input.TextFieldValue>,
    javaCommand: String,
    bedrockCommand: String,
    warnings: List<String>,
    selectorType: SelectorType,
    isLoading: Boolean,
    showHistoryDialog: MutableState<Boolean>,
    showSettingsDialog: MutableState<Boolean>,
    defaultUseText: Boolean,
    selectedTextComponent: TextComponentHelper.ComponentType?,
    expandedSubComponents: Set<String>,
    selectedSubComponent: TextComponentHelper.SubComponentType?,
    hoveredComponentType: TextComponentHelper.ComponentType?,
    hoveredComponentContent: String?,
    viewModel: TellrawViewModel
) {
    val messageMarkers by viewModel.messageInputWithMarkers.collectAsState()
    val executePrefixEnabled by viewModel.executePrefixEnabled.collectAsState()
    val executePrefixInput by viewModel.executePrefixInput.collectAsState()

    fun insertComponentAtCursor(text: String) {
        val pos = messageTextFieldValue.value.selection.start
        val oldLen = viewModel.messageInput.value.length
        viewModel.insertTextWithComponent(pos, text)
        val newText = viewModel.messageInput.value
        val delta = (newText.length - oldLen).coerceAtLeast(0)
        messageTextFieldValue.value = androidx.compose.ui.text.input.TextFieldValue(
            text = newText,
            selection = androidx.compose.ui.text.TextRange((pos + delta).coerceIn(0, newText.length))
        )
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 顶部应用栏
        TopAppBar(
            title = { Text(stringResource(R.string.app_title)) },
            actions = {
                IconButton(onClick = onNavigateToGrid) {
                    Icon(Icons.Default.Apps, contentDescription = "网格实体编辑器")
                }
                IconButton(onClick = { showHistoryDialog.value = true }) {
                    Icon(Icons.Default.History, contentDescription = stringResource(R.string.history))
                }
                IconButton(onClick = { showSettingsDialog.value = true }) {
                    Icon(Icons.Default.Settings, contentDescription = stringResource(R.string.settings_title))
                }
                IconButton(onClick = onNavigateToHelp) {
                    Icon(Icons.AutoMirrored.Filled.Help, contentDescription = stringResource(R.string.help))
                }
            }
        )

        // 选择器输入区域
        Card(
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.target_selector),
                    style = MaterialTheme.typography.titleMedium
                )
                
                OutlinedTextField(
                    value = selectorInput,
                    onValueChange = { viewModel.updateSelector(it) },
                    label = { Text(stringResource(R.string.input_selector)) },
                    modifier = Modifier.fillMaxWidth().testTag("selector_input"),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                    trailingIcon = {
                        if (selectorType != SelectorType.UNIVERSAL) {
                            SelectorTypeBadge(type = selectorType)
                        }
                    }
                )
                
                // 选择器类型提示
                if (selectorType != SelectorType.UNIVERSAL) {
                    Text(
                        text = stringResource(R.string.detected_selector_type, if (selectorType == SelectorType.JAVA) stringResource(R.string.selector_type_java) else stringResource(R.string.selector_type_bedrock)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        // 消息输入区域
        Card(
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.message_input_title),
                    style = MaterialTheme.typography.titleMedium
                )
                
                if (!defaultUseText) {
                    TranslateTokenBar(
                        markers = messageMarkers,
                        onOpen = { position, ordinal ->
                            viewModel.openWithBuilderForTranslate(position, ordinal)
                        },
                        onOpenSimple = onOpenSimpleTranslate
                    )
                }
                OutlinedTextField(
                    value = messageTextFieldValue.value,
                    onValueChange = { 
                        val oldText = messageTextFieldValue.value.text
                        val newText = it.text
                        val cursorPosition = it.selection.start
                        messageTextFieldValue.value = it
                        
                        if (!defaultUseText) {
                            val selectedComponent = selectedTextComponent
                            val currentSubComponent = selectedSubComponent
                            val edit = TextComponentHelper.diffTextEdit(oldText, newText)
                            val hasTarget = (currentSubComponent != null && selectedComponent != null &&
                                selectedComponent.hasSubComponent) ||
                                (selectedComponent != null && selectedComponent != TextComponentHelper.ComponentType.TEXT)
                            
                            if (edit.removedLength == 0 && edit.insertedText.isNotEmpty() && hasTarget) {
                                // 纯插入且选中了组件：按组件/副组件插入
                                viewModel.insertTextWithComponent(edit.start, edit.insertedText)
                            } else if (newText != oldText) {
                                // 替换/删除（含选中文字后粘贴）：按实际编辑区间重切，避免丢字符或串位
                                viewModel.updateMessage(newText)
                            }
                            
                            if (cursorPosition > 0) {
                                viewModel.updateHoveredComponentType(cursorPosition - 1)
                            }
                        } else if (newText != oldText) {
                            viewModel.updateMessage(newText)
                        }
                    },
                    label = { Text(stringResource(R.string.input_text)) },
                    modifier = Modifier.fillMaxWidth().testTag("message_input"),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                    maxLines = 3
                )

                
                // execute 前置命令框（需求七.1：单独一个框，避免"玩家文本本身就是 execute"的歧义）
                if (executePrefixEnabled) {
                    OutlinedTextField(
                        value = executePrefixInput,
                        onValueChange = { viewModel.updateExecutePrefix(it) },
                        label = { Text(stringResource(R.string.input_execute_prefix)) },
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                        maxLines = 3
                    )
                }
                
                // 监听光标位置变化（自动更新悬停组件类型）
                if (!defaultUseText) {
                    LaunchedEffect(messageTextFieldValue.value.selection) {
                        val cursorPosition = messageTextFieldValue.value.selection.start
                        if (cursorPosition > 0) {
                            viewModel.updateHoveredComponentType(cursorPosition - 1)
                        }
                    }
                }
                
                // 颜色代码快速输入
                ColorCodeQuickInput(
                    onCommaSelected = onCommaSelected,
                    onSeparatorSelected = if (!defaultUseText &&
                        selectedTextComponent == TextComponentHelper.ComponentType.SELECTOR
                    ) {
                        {
                            viewModel.insertTextWithComponent(
                                messageTextFieldValue.value.selection.start, ",'sep':"
                            )
                        }
                    } else null,
                    onCodeSelected = { code ->
                        val currentValue = messageTextFieldValue.value
                        val cursorPosition = currentValue.selection.start
                        val textBeforeCursor = currentValue.text.substring(0, cursorPosition)
                        val textAfterCursor = currentValue.text.substring(cursorPosition)
                        val newText = textBeforeCursor + code + textAfterCursor
                        val newCursorPosition = cursorPosition + code.length
                        
                        val newTextFieldValue = androidx.compose.ui.text.input.TextFieldValue(
                            text = newText,
                            selection = androidx.compose.ui.text.TextRange(newCursorPosition)
                        )
                        
                        messageTextFieldValue.value = newTextFieldValue
                        viewModel.updateMessage(newText)
                    }
                )
                
                // 文本组件选择器（当关闭"默认使用text文本组件"时显示）
                if (!defaultUseText) {
                    TextComponentSelector(
                        selectedComponent = selectedTextComponent,
                        selectedSubComponent = selectedSubComponent,
                        expandedSubComponents = expandedSubComponents,
                        onComponentSelected = { component ->
                            viewModel.selectTextComponent(component)
                        },
                        onSubComponentToggle = { component ->
                            viewModel.toggleSubComponents(component)
                        },
                        onSubComponentSelected = { subComponent ->
                            viewModel.selectSubComponent(
                                subComponent,
                                messageTextFieldValue.value.selection.start
                            )
                        },
                        onInsertPlainQuote = { insertComponentAtCursor("'") },
                        onOpenWithBuilder = {
                            viewModel.openWithBuilder(messageTextFieldValue.value.selection.start)
                        }
                    )
                }
            }
        }
        
        // 悬停显示的组件类型
        if (hoveredComponentType != null && !defaultUseText) {
            CurrentComponentIndicator(
                component = hoveredComponentType,
                componentContent = hoveredComponentContent
            )
        }

        // 警告信息（出现/消失时展开收拢，避免界面突然跳动）
        AnimatedVisibility(
            visible = warnings.isNotEmpty(),
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                warnings.forEach { warning ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer
                        )
                    ) {
                        Text(
                            text = warning,
                            modifier = Modifier.padding(12.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }
        }

        // 命令结果
        if (javaCommand.isNotEmpty() || bedrockCommand.isNotEmpty()) {
            CommandResults(
                javaCommand = javaCommand,
                bedrockCommand = bedrockCommand,
                onCopyJava = { viewModel.copyToClipboard(javaCommand) },
                onCopyBedrock = { viewModel.copyToClipboard(bedrockCommand) },
                onShareJava = { viewModel.shareCommand(javaCommand) },
                onShareBedrock = { viewModel.shareCommand(bedrockCommand) }
            )
        }

        // 操作按钮
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = { viewModel.clearAll() },
                modifier = Modifier.weight(1f)
            ) {
                Text(stringResource(R.string.clear_all))
            }
            
            if (isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(24.dp),
                    strokeWidth = 2.dp
                )
            }
        }
    }
}

internal data class TellrawPreviewRow(
    val condition: String,
    val recipient: String,
    val content: String
)

@Composable
internal fun TellrawPreviewDialog(
    input: String,
    onInputChange: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()?.removePrefix("\uFEFF")?.let { onInputChange(it) }
        }
    }
    val rows = remember(input, context) {
        input.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .mapNotNull { line ->
                val isTellrawLine = line.startsWith("tellraw ") ||
                    (line.startsWith("execute ") && " run tellraw " in line)
                if (!isTellrawLine) {
                    if (line.startsWith("execute ") || line.startsWith("tag ")) {
                        TellrawPreviewRow(
                            condition = if (line.startsWith("tag ")) "(cleanup)" else line.substringBefore(" run "),
                            recipient = "-",
                            content = line
                        )
                    } else null
                } else {
                    val parsed = runCatching {
                        CommandInputParser.parse(
                            line, context,
                            com.tellraw.app.util.VersionDiff.NbtSyntax.MODERN
                        )
                    }.getOrNull()
                    if (parsed == null) {
                        TellrawPreviewRow(line, "?", "无法解析")
                    } else {
                        TellrawPreviewRow(
                            condition = parsed.executePrefix ?: "(无 execute 前缀)",
                            recipient = parsed.javaSelector ?: "@a",
                            content = parsed.javaJson
                        )
                    }
                }
            }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.tellraw_preview)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    stringResource(R.string.tellraw_preview_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = input,
                    onValueChange = onInputChange,
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 4,
                    maxLines = 8
                )
                TextButton(onClick = {
                    importLauncher.launch(arrayOf("text/plain", "text/*", "application/octet-stream"))
                }) { Text(stringResource(R.string.tellraw_preview_import)) }
                if (rows.isEmpty()) {
                    Text(stringResource(R.string.tellraw_preview_empty))
                } else {
                    rows.forEachIndexed { index, row ->
                        Card(Modifier.fillMaxWidth()) {
                            Column(
                                Modifier.padding(8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text("#${index + 1}", style = MaterialTheme.typography.labelSmall)
                                Text(
                                    "${stringResource(R.string.tellraw_preview_condition)}: ${row.condition}",
                                    style = MaterialTheme.typography.labelSmall
                                )
                                Text(
                                    "${stringResource(R.string.tellraw_preview_recipient)}: ${row.recipient}",
                                    style = MaterialTheme.typography.labelSmall
                                )
                                Text(
                                    "${stringResource(R.string.tellraw_preview_content)}: ${row.content}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
        }
    )
}

@Composable
private fun TranslateTokenBar(
    markers: String,
    onOpen: (Int, Int) -> Unit,
    onOpenSimple: (String?) -> Unit
) {
    val tokens = remember(markers) {
        TextComponentHelper.componentTokens(markers)
            .filter { it.type == TextComponentHelper.ComponentType.TRANSLATE }
    }
    if (tokens.isEmpty()) return
    Column(
        modifier = Modifier.testTag("translate_token_bar"),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            stringResource(R.string.translate_tokens_label),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            tokens.forEach { token ->
                AssistChip(
                    onClick = {
                        if (token.content == TextComponentHelper.SIMPLE_TRANSLATE_KEY) {
                            onOpenSimple(TextComponentHelper.simpleBlockJsonAt(markers, token.start))
                        } else {
                            onOpen(token.start, token.ordinal)
                        }
                    },
                    label = {
                        if (token.content == TextComponentHelper.SIMPLE_TRANSLATE_KEY) {
                            Text(stringResource(R.string.with_builder_title))
                        } else {
                            Text(stringResource(R.string.translate_token_label, token.ordinal))
                        }
                    },
                    colors = AssistChipDefaults.assistChipColors(
                        labelColor = MaterialTheme.colorScheme.primary
                    )
                )
            }
        }
        Text(
            stringResource(R.string.translate_tokens_hint),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LandscapeLayout(
    onNavigateToHelp: () -> Unit,
    onNavigateToGrid: () -> Unit,
    onOpenSimpleTranslate: (String?) -> Unit,
    onCommaSelected: () -> Unit,
    selectorInput: String,
    messageTextFieldValue: MutableState<androidx.compose.ui.text.input.TextFieldValue>,
    javaCommand: String,
    bedrockCommand: String,
    warnings: List<String>,
    selectorType: SelectorType,
    isLoading: Boolean,
    showHistoryDialog: MutableState<Boolean>,
    showSettingsDialog: MutableState<Boolean>,
    defaultUseText: Boolean,
    selectedTextComponent: TextComponentHelper.ComponentType?,
    expandedSubComponents: Set<String>,
    selectedSubComponent: TextComponentHelper.SubComponentType?,
    hoveredComponentType: TextComponentHelper.ComponentType?,
    hoveredComponentContent: String?,
    viewModel: TellrawViewModel
) {
    val messageMarkers by viewModel.messageInputWithMarkers.collectAsState()
    val executePrefixEnabled by viewModel.executePrefixEnabled.collectAsState()
    val executePrefixInput by viewModel.executePrefixInput.collectAsState()

    fun insertComponentAtCursor(text: String) {
        val pos = messageTextFieldValue.value.selection.start
        val oldLen = viewModel.messageInput.value.length
        viewModel.insertTextWithComponent(pos, text)
        val newText = viewModel.messageInput.value
        val delta = (newText.length - oldLen).coerceAtLeast(0)
        messageTextFieldValue.value = androidx.compose.ui.text.input.TextFieldValue(
            text = newText,
            selection = androidx.compose.ui.text.TextRange((pos + delta).coerceIn(0, newText.length))
        )
    }
    Column(
        modifier = Modifier.fillMaxSize()
    ) {
        // 顶部应用栏（横屏紧凑版）
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = 2.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(R.string.app_title),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(end = 12.dp)
                )
                IconButton(
                    onClick = onNavigateToGrid,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        Icons.Default.Apps,
                        contentDescription = "网格实体编辑器",
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(
                    onClick = { showHistoryDialog.value = true },
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        Icons.Default.History, 
                        contentDescription = stringResource(R.string.history),
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(
                    onClick = { showSettingsDialog.value = true },
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        Icons.Default.Settings,
                        contentDescription = stringResource(R.string.settings_title),
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(
                    onClick = onNavigateToHelp,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.Help,
                        contentDescription = stringResource(R.string.help),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        // 横屏左右分栏布局
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 左侧：输入区域
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // 选择器输入区域
                Card(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.target_selector),
                            style = MaterialTheme.typography.titleMedium
                        )
                        
                        OutlinedTextField(
                            value = selectorInput,
                            onValueChange = { viewModel.updateSelector(it) },
                            label = { Text(stringResource(R.string.input_selector)) },
                            modifier = Modifier.fillMaxWidth(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                            trailingIcon = {
                                if (selectorType != SelectorType.UNIVERSAL) {
                                    SelectorTypeBadge(type = selectorType)
                                }
                            }
                        )
                        
                        // 选择器类型提示
                        if (selectorType != SelectorType.UNIVERSAL) {
                            Text(
                                text = stringResource(R.string.detected_selector_type, if (selectorType == SelectorType.JAVA) stringResource(R.string.selector_type_java) else stringResource(R.string.selector_type_bedrock)),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                // 消息输入区域
                Card(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.text_message),
                            style = MaterialTheme.typography.titleMedium
                        )
                        
                        if (!defaultUseText) {
                            TranslateTokenBar(
                                markers = messageMarkers,
                                onOpen = { position, ordinal ->
                                    viewModel.openWithBuilderForTranslate(position, ordinal)
                                },
                                onOpenSimple = onOpenSimpleTranslate
                            )
                        }
                                                OutlinedTextField(
                            value = messageTextFieldValue.value,
                            onValueChange = { 
                                val oldText = messageTextFieldValue.value.text
                                val newText = it.text
                                val cursorPosition = it.selection.start
                                messageTextFieldValue.value = it
                                
                                if (!defaultUseText) {
                                    val selectedComponent = selectedTextComponent
                                    val currentSubComponent = selectedSubComponent
                                    val edit = TextComponentHelper.diffTextEdit(oldText, newText)
                                    val hasTarget = (currentSubComponent != null && selectedComponent != null &&
                                        selectedComponent.hasSubComponent) ||
                                        (selectedComponent != null && selectedComponent != TextComponentHelper.ComponentType.TEXT)
                                    
                                    if (edit.removedLength == 0 && edit.insertedText.isNotEmpty() && hasTarget) {
                                        // 纯插入且选中了组件：按组件/副组件插入
                                        viewModel.insertTextWithComponent(edit.start, edit.insertedText)
                                    } else if (newText != oldText) {
                                        // 替换/删除（含选中文字后粘贴）：按实际编辑区间重切，避免丢字符或串位
                                        viewModel.updateMessage(newText)
                                    }
                                    
                                    if (cursorPosition > 0) {
                                        viewModel.updateHoveredComponentType(cursorPosition - 1)
                                    }
                                } else if (newText != oldText) {
                                    viewModel.updateMessage(newText)
                                }
                            },
                            label = { Text(stringResource(R.string.input_text)) },
                            modifier = Modifier.fillMaxWidth(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                            maxLines = 5
                        )

                        
                        // execute 前置命令框（需求七.1：单独一个框，避免"玩家文本本身就是 execute"的歧义）
                        if (executePrefixEnabled) {
                            OutlinedTextField(
                                value = executePrefixInput,
                                onValueChange = { viewModel.updateExecutePrefix(it) },
                                label = { Text(stringResource(R.string.input_execute_prefix)) },
                                modifier = Modifier.fillMaxWidth(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                                maxLines = 3
                            )
                        }
                        
                        // 监听光标位置变化（自动更新悬停组件类型）
                        if (!defaultUseText) {
                            LaunchedEffect(messageTextFieldValue.value.selection) {
                                val cursorPosition = messageTextFieldValue.value.selection.start
                                if (cursorPosition > 0) {
                                    viewModel.updateHoveredComponentType(cursorPosition - 1)
                                }
                            }
                        }
                        
                        // 颜色代码快速输入
                        ColorCodeQuickInput(
                            onCommaSelected = onCommaSelected,
                            onSeparatorSelected = if (!defaultUseText &&
                                selectedTextComponent == TextComponentHelper.ComponentType.SELECTOR
                            ) {
                                {
                                    viewModel.insertTextWithComponent(
                                        messageTextFieldValue.value.selection.start, ",'sep':"
                                    )
                                }
                            } else null,
                            onCodeSelected = { code ->
                                val currentValue = messageTextFieldValue.value
                                val cursorPosition = currentValue.selection.start
                                val textBeforeCursor = currentValue.text.substring(0, cursorPosition)
                                val textAfterCursor = currentValue.text.substring(cursorPosition)
                                val newText = textBeforeCursor + code + textAfterCursor
                                val newCursorPosition = cursorPosition + code.length
                                
                                val newTextFieldValue = androidx.compose.ui.text.input.TextFieldValue(
                                    text = newText,
                                    selection = androidx.compose.ui.text.TextRange(newCursorPosition)
                                )
                                
                                messageTextFieldValue.value = newTextFieldValue
                                viewModel.updateMessage(newText)
                            }
                        )
                        
                        // 文本组件选择器（当关闭"默认使用text文本组件"时显示）
                        if (!defaultUseText) {
                            TextComponentSelector(
                                selectedComponent = selectedTextComponent,
                                selectedSubComponent = selectedSubComponent,
                                expandedSubComponents = expandedSubComponents,
                                onComponentSelected = { component ->
                                    viewModel.selectTextComponent(component)
                                },
                                onSubComponentToggle = { component ->
                                    viewModel.toggleSubComponents(component)
                                },
                                onSubComponentSelected = { subComponent ->
                                    viewModel.selectSubComponent(
                                        subComponent,
                                        messageTextFieldValue.value.selection.start
                                    )
                                },
                                onInsertPlainQuote = { insertComponentAtCursor("'") },
                                onOpenWithBuilder = {
                                    viewModel.openWithBuilder(messageTextFieldValue.value.selection.start)
                                }
                            )
                        }
                    }
                }
                
                // 悬停显示的组件类型
                if (hoveredComponentType != null && !defaultUseText) {
                    CurrentComponentIndicator(
                        component = hoveredComponentType,
                        componentContent = hoveredComponentContent
                    )
                }

                // 操作按钮
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { viewModel.clearAll() },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.clear_all))
                    }
                    
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 2.dp
                        )
                    }
                }
            }

            // 右侧：输出区域
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // 警告信息（出现/消失时展开收拢）
                AnimatedVisibility(
                    visible = warnings.isNotEmpty(),
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        warnings.forEach { warning ->
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.errorContainer
                                )
                            ) {
                                Text(
                                    text = warning,
                                    modifier = Modifier.padding(12.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }
                }

                // 命令结果
                if (javaCommand.isNotEmpty() || bedrockCommand.isNotEmpty()) {
                    CommandResults(
                        javaCommand = javaCommand,
                        bedrockCommand = bedrockCommand,
                        onCopyJava = { viewModel.copyToClipboard(javaCommand) },
                        onCopyBedrock = { viewModel.copyToClipboard(bedrockCommand) },
                        onShareJava = { viewModel.shareCommand(javaCommand) },
                        onShareBedrock = { viewModel.shareCommand(bedrockCommand) }
                    )
                }
            }
        }
    }
}