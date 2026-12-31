package com.tellraw.app.ui.screens

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.tellraw.app.MainActivity
import com.tellraw.app.R
import com.tellraw.app.model.CustomEntity
import com.tellraw.app.model.CustomEntityStore
import com.tellraw.app.model.EditableGridEntity
import com.tellraw.app.model.EntityAvatars
import com.tellraw.app.model.EntityIdAliases
import com.tellraw.app.model.EntityRegistry
import com.tellraw.app.model.FeatureGate
import com.tellraw.app.model.GridConditionEvaluator
import com.tellraw.app.model.GridCommandPlanParser
import com.tellraw.app.model.GridEntityStore
import com.tellraw.app.model.GridRelations
import com.tellraw.app.model.GridDimensionState
import com.tellraw.app.model.GridSettingsStore
import com.tellraw.app.model.GridUiSettings
import com.tellraw.app.model.GridItem
import com.tellraw.app.model.JavaParticleSchema
import com.tellraw.app.model.KnownNbt
import com.tellraw.app.model.SnbtLite
import com.tellraw.app.model.SelectorEvaluator
import com.tellraw.app.model.VersionSpec
import com.tellraw.app.ui.components.ImageFilePickerDialog
import com.tellraw.app.ui.viewmodel.TellrawViewModel
import com.google.gson.Gson
import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken
import com.tellraw.app.util.CommandInputParser
import com.tellraw.app.util.TextComponentHelper
import com.tellraw.app.util.TranslatePreview
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.math.floor
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.sqrt

private const val GRID_BASE_BLOCK_DP = 16f
private const val LONG_PRESS_MS = 500L

private data class Viewport(val camX: Double = 0.0, val camZ: Double = 0.0, val zoom: Float = 1f)

/** 旋转/进程内重建时保住正在编辑的实体草稿。 */
private val EditableGridEntitySaver: Saver<EditableGridEntity?, List<Any>> = Saver(
    save = { e ->
        if (e == null) emptyList()
        else listOf(
            e.uid, e.id, e.name, e.tags, e.team,
            e.x, e.y, e.z, e.scores, e.equipment, e.inventory,
            e.gamemode, e.level, e.rotationX, e.rotationY, e.nbt,
            e.properties, e.permissions, e.predicates, e.advancements,
            e.customKey ?: "", e.relations ?: "", e.particleEffects
        )
    },
    restore = { v ->
        if (v.isEmpty()) null
        else EditableGridEntity(
            uid = v[0] as String,
            id = v[1] as String,
            name = v[2] as String,
            tags = v[3] as String,
            team = v[4] as String,
            x = v[5] as Double,
            y = v[6] as Double,
            z = v[7] as Double,
            scores = v[8] as String,
            equipment = v[9] as String,
            inventory = v[10] as String,
            gamemode = v[11] as String,
            level = v[12] as String,
            rotationX = v[13] as String,
            rotationY = v[14] as String,
            nbt = v[15] as String,
            properties = v[16] as String,
            permissions = v[17] as String,
            predicates = v[18] as String,
            advancements = v[19] as String,
            customKey = (v[20] as String).ifBlank { null },
            relations = (v.getOrNull(21) as? String).orEmpty(),
            particleEffects = (v.getOrNull(22) as? String).orEmpty()
        )
    }
)

private val QuickNbtMapSaver = listSaver<SnapshotStateMap<String, String>, String>(
    save = { map -> map.entries.flatMap { listOf(it.key, it.value) } },
    restore = { flat ->
        mutableStateMapOf<String, String>().apply {
            flat.chunked(2).forEach { if (it.size == 2) put(it[0], it[1]) }
        }
    }
)

private val DimensionStatesSaver = Saver<Map<String, GridDimensionState>, String>(
    save = { states -> Gson().toJson(states) },
    restore = { raw ->
        runCatching {
            Gson().fromJson(
                raw,
                object : TypeToken<Map<String, GridDimensionState>>() {}.type
            ) as? Map<String, GridDimensionState> ?: emptyMap()
        }.getOrDefault(emptyMap())
    }
)

private fun snap(v: Double): Double = round(v * 2.0) / 2.0

private fun entityColor(category: EntityRegistry.Category): Color = when (category) {
    EntityRegistry.Category.PLAYER -> Color(0xFF3949AB)
    EntityRegistry.Category.HOSTILE -> Color(0xFFD32F2F)
    EntityRegistry.Category.PASSIVE -> Color(0xFF2E7D32)
    EntityRegistry.Category.PROJECTILE -> Color(0xFFF57C00)
    EntityRegistry.Category.VEHICLE -> Color(0xFF6A1B9A)
    EntityRegistry.Category.OTHER -> Color(0xFF546E7A)
}

private fun displayNameOf(
    e: EditableGridEntity,
    customs: List<CustomEntity>
): String {
    val custom = e.customKey?.let { key -> customs.firstOrNull { it.id == key } }
    return e.name.ifBlank {
        custom?.displayName?.takeIf { it.isNotBlank() }
            ?: custom?.officialId?.takeIf { it.isNotBlank() }
            ?: EntityRegistry.displayName(e.id)
    }
}

/**
 * 网格实体编辑器（D5）：
 *  - 俯视网格：双指缩放/平移、单指拖空白平移、拖实体移动；
 *  - 长按空白放置实体并配置，长按实体重新配置，点实体改坐标；
 *  - 顶部 x/z 跳转；默认 y=-60；
 *  - 下方列出当前 tellraw 会选中的实体，以及每个实体会显示什么。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun GridEditorScreen(
    viewModel: TellrawViewModel,
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val selectorFromMain by viewModel.selectorInput.collectAsState()
    val messageMarkers by viewModel.messageInputWithMarkers.collectAsState()
    val targetVersion by viewModel.targetVersion.collectAsState()
    val targetSpec = remember(targetVersion) {
        if (targetVersion.isBlank() || targetVersion == "-1") null else VersionSpec.parse(targetVersion)
    }

    val entityStore = remember { GridEntityStore(File(context.filesDir, "grid_entities.json")) }
    val customStore = remember { CustomEntityStore(File(context.filesDir, "custom_entities.json")) }
    val settingsStore = remember { GridSettingsStore(File(context.filesDir, "grid_settings.json")) }
    val savedUi = remember { settingsStore.load() }
    val entities: SnapshotStateList<EditableGridEntity> = remember {
        mutableStateListOf<EditableGridEntity>().apply { addAll(entityStore.load()) }
    }
    val customs: SnapshotStateList<CustomEntity> = remember {
        mutableStateListOf<CustomEntity>().apply { addAll(customStore.load()) }
    }

    fun persistEntities() = entityStore.save(entities.toList())
    fun persistCustoms() {
        customStore.save(customs.toList())
    }

    /**
     * 载具/乘客同坐标：骑手（有 vehicle 关系的实体）跟随载具；乘客（passengers 关系里的实体）跟随载具。
     * 只在显式保存/拖动结束后调用，避免拖动过程中每帧级联。
     */
    fun syncRelationPositions() {
        val synced = GridRelations.syncPositions(entities.toList())
        if (synced != entities.toList()) {
            entities.clear()
            entities.addAll(synced)
        }
    }

    /** 同坐标的 vehicle/passengers 是一个整体，拖动任意一个成员都移动整组。 */
    fun moveRelationGroup(uid: String, dx: Double, dy: Double, dz: Double) {
        val byUid = entities.associateBy { it.uid }
        val group = linkedSetOf(uid)
        val queue = ArrayDeque<String>()
        queue.add(uid)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            val relations = GridRelations.decode(byUid[current]?.relations)
            for (key in listOf("vehicle", "passengers")) {
                for (other in relations[key].orEmpty()) {
                    if (group.add(other)) queue.add(other)
                }
            }
        }
        for (i in entities.indices) {
            if (entities[i].uid in group) {
                val e = entities[i]
                entities[i] = e.copy(x = e.x + dx, y = e.y + dy, z = e.z + dz)
            }
        }
    }

    var selectorText by rememberSaveable { mutableStateOf(selectorFromMain.ifBlank { savedUi.selector }) }
    var writeBackNotice by rememberSaveable { mutableStateOf("") }
    var conditions by rememberSaveable { mutableStateOf(savedUi.conditions) }
    var randomNonce by rememberSaveable { mutableStateOf(0) }
    // 旋转后 LaunchedEffect 会重跑；记住上次已同步的主选择器，避免把网格内草稿又覆盖掉。
    var lastSyncedMainSelector by rememberSaveable { mutableStateOf(selectorFromMain) }
    LaunchedEffect(selectorFromMain) {
        if (selectorFromMain.isBlank()) {
            lastSyncedMainSelector = ""
        } else if (selectorFromMain != lastSyncedMainSelector) {
            selectorText = selectorFromMain
            lastSyncedMainSelector = selectorFromMain
        }
    }

    var showTellrawPreview by rememberSaveable { mutableStateOf(false) }
    var tellrawPreviewInput by rememberSaveable { mutableStateOf("") }

    val importCommandLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()?.removePrefix("\uFEFF")?.takeIf { it.isNotBlank() }?.let { text ->
                selectorText = text.trim()
            }
        }
    }

    var viewport by remember {
        mutableStateOf(Viewport(savedUi.camX, savedUi.camZ, savedUi.zoom.coerceIn(0.25f, 4f)))
    }
    val viewportState = rememberUpdatedState(viewport)
    var jumpX by rememberSaveable { mutableStateOf("0") }
    var jumpZ by rememberSaveable { mutableStateOf("0") }

    // 执行者 / 原点（对应 execute 的 as / at / positioned）
    var executorUid by rememberSaveable { mutableStateOf<String?>(savedUi.executorUid) }
    var useExecutorOrigin by rememberSaveable { mutableStateOf(savedUi.useExecutorOrigin) }
    var manualOX by rememberSaveable { mutableStateOf(savedUi.manualOX) }
    var manualOY by rememberSaveable { mutableStateOf(savedUi.manualOY) }
    var manualOZ by rememberSaveable { mutableStateOf(savedUi.manualOZ) }
    var showExecutorPicker by rememberSaveable { mutableStateOf(false) }
    var showWorldSettings by rememberSaveable { mutableStateOf(false) }
    var showDimensionMenu by remember { mutableStateOf(false) }

    var worldDimension by rememberSaveable { mutableStateOf(savedUi.worldDimension) }
    var worldBiome by rememberSaveable { mutableStateOf(savedUi.worldBiome) }
    var worldLoaded by rememberSaveable { mutableStateOf(savedUi.worldLoaded) }
    var worldBlocks by rememberSaveable { mutableStateOf(savedUi.worldBlocks) }
    var worldFunctions by rememberSaveable { mutableStateOf(savedUi.worldFunctions) }
    var worldStopwatches by rememberSaveable { mutableStateOf(savedUi.worldStopwatches) }
    val initialDimensionStates = remember(savedUi) {
        savedUi.worldDimensionStates.toMutableMap().apply {
            this[savedUi.worldDimension] = GridDimensionState(
                biome = savedUi.worldBiome,
                loaded = savedUi.worldLoaded,
                blocks = savedUi.worldBlocks,
                functions = savedUi.worldFunctions,
                stopwatches = savedUi.worldStopwatches
            )
        }
    }
    var dimensionStates by rememberSaveable(stateSaver = DimensionStatesSaver) {
        mutableStateOf(initialDimensionStates)
    }

    fun switchWorldDimension(target: String) {
        fun existingKey(map: Map<String, GridDimensionState>, raw: String): String {
            val normalized = GridConditionEvaluator.GridWorld.normalizeDimension(raw)
            return map.keys.firstOrNull {
                GridConditionEvaluator.GridWorld.normalizeDimension(it) == normalized
            } ?: normalized
        }
        val currentKey = existingKey(dimensionStates, worldDimension)
        val next = dimensionStates + (currentKey to GridDimensionState(
            biome = worldBiome,
            loaded = worldLoaded,
            blocks = worldBlocks,
            functions = worldFunctions,
            stopwatches = worldStopwatches
        ))
        val targetKey = existingKey(next, target)
        dimensionStates = next
        worldDimension = targetKey
        val data = next[targetKey] ?: GridDimensionState()
        worldBiome = data.biome
        worldLoaded = data.loaded
        worldBlocks = data.blocks
        worldFunctions = data.functions
        worldStopwatches = data.stopwatches
    }

    fun currentUiSettings() = GridUiSettings(
        selector = selectorText,
        conditions = conditions,
        worldDimension = worldDimension,
        worldBiome = worldBiome,
        worldLoaded = worldLoaded,
        worldBlocks = worldBlocks,
        worldFunctions = worldFunctions,
        worldStopwatches = worldStopwatches,
        worldDimensionStates = dimensionStates + (
            worldDimension to GridDimensionState(
                biome = worldBiome,
                loaded = worldLoaded,
                blocks = worldBlocks,
                functions = worldFunctions,
                stopwatches = worldStopwatches
            )
        ),
        executorUid = executorUid,
        useExecutorOrigin = useExecutorOrigin,
        manualOX = manualOX,
        manualOY = manualOY,
        manualOZ = manualOZ,
        camX = viewport.camX,
        camZ = viewport.camZ,
        zoom = viewport.zoom
    )

    // 网格设置持久化（防抖；输入过程中不会每个字符都写盘）
    LaunchedEffect(
        selectorText, conditions, worldDimension, worldBiome, worldLoaded,
        worldBlocks, worldFunctions, worldStopwatches, dimensionStates, executorUid,
        useExecutorOrigin, manualOX, manualOY, manualOZ, viewport
    ) {
        kotlinx.coroutines.delay(400)
        settingsStore.save(currentUiSettings())
    }

    // 离开页面时补一次保存，避免最后 400ms 内的修改被防抖吞掉
    DisposableEffect(Unit) {
        onDispose { settingsStore.save(currentUiSettings()) }
    }

    var showEditor by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable(stateSaver = EditableGridEntitySaver) {
        mutableStateOf<EditableGridEntity?>(null)
    }
    var editingIsNew by rememberSaveable { mutableStateOf(false) }
    var showCoordEditor by rememberSaveable { mutableStateOf(false) }
    var showCustomManager by rememberSaveable { mutableStateOf(false) }
    var showResetConfirm by rememberSaveable { mutableStateOf(false) }
    var showAvatarPicker by rememberSaveable { mutableStateOf(false) }
    var pickedAvatarPath by rememberSaveable { mutableStateOf<String?>(null) }
    val activity = context as? MainActivity

    val density = LocalDensity.current
    val baseBlockPx = with(density) { GRID_BASE_BLOCK_DP.dp.toPx() }
    var canvasSize by remember { mutableStateOf(Size.Zero) }
    val canvasSizeState = rememberUpdatedState(canvasSize)
    val blockPx = { vp: Viewport -> baseBlockPx * vp.zoom }

    fun worldToScreen(x: Double, z: Double, vp: Viewport, size: Size): Offset {
        val b = blockPx(vp)
        return Offset(
            (size.width / 2f + ((x - vp.camX) * b).toFloat()),
            (size.height / 2f + ((z - vp.camZ) * b).toFloat())
        )
    }

    fun screenToWorld(p: Offset, vp: Viewport, size: Size): Pair<Double, Double> {
        val b = blockPx(vp)
        return Pair(
            vp.camX + (p.x - size.width / 2f) / b,
            vp.camZ + (p.y - size.height / 2f) / b
        )
    }

    fun hitTest(p: Offset, vp: Viewport, size: Size): EditableGridEntity? {
        val radius = with(density) { 18.dp.toPx() }
        return entities.lastOrNull { e ->
            val c = worldToScreen(e.x, e.z, vp, size)
            sqrt((c.x - p.x) * (c.x - p.x) + (c.y - p.y) * (c.y - p.y)) <= radius
        }
    }

    // 允许直接粘贴整条 execute … run tellraw … / tellraw …；能解析时用命令里的选择器与前缀。
    // 多行输入优先按“tag add + tellraw + tag remove”方案模拟。
    val parsedCommand = remember(selectorText) {
        val t = selectorText.trim()
        if (t.startsWith("execute") || t.startsWith("tellraw")) {
            // 非法数值等可能抛异常；粘贴整条命令不应让网格页面崩溃
            runCatching { CommandInputParser.parse(selectorText, context) }.getOrNull()
        } else null
    }
    val tagPlan = remember(selectorText) { GridCommandPlanParser.parse(selectorText) }
    val effectiveSelector = tagPlan?.tellrawSelector
        ?: parsedCommand?.selector?.takeIf { it.isNotBlank() }
        ?: selectorText
    val effectiveConditions = if (tagPlan != null) {
        // 多命令 tag 方案已包含命令前缀；附加条件仍作为额外筛选叠加，不静默忽略。
        conditions
    } else {
        listOfNotNull(
            parsedCommand?.executePrefix?.takeIf { it.isNotBlank() },
            conditions.takeIf { it.isNotBlank() }
        ).joinToString(" ")
    }

    val executorEntity = entities.firstOrNull { it.uid == executorUid }?.toGridEntity()
    val baseOrigin: Triple<Double, Double, Double> = when {
        useExecutorOrigin && executorEntity != null ->
            Triple(executorEntity.x, executorEntity.y, executorEntity.z)
        useExecutorOrigin -> Triple(0.0, -60.0, 0.0)
        else -> Triple(
            manualOX.toDoubleOrNull() ?: 0.0,
            manualOY.toDoubleOrNull() ?: -60.0,
            manualOZ.toDoubleOrNull() ?: 0.0
        )
    }
    val allGridEntities = remember(entities.toList()) { entities.map { it.toGridEntity() } }
    val dimensionWorlds = remember(
        dimensionStates, worldDimension, worldBiome, worldLoaded,
        worldBlocks, worldFunctions, worldStopwatches
    ) {
        val states = dimensionStates.toMutableMap()
        states[worldDimension] = GridDimensionState(
            biome = worldBiome,
            loaded = worldLoaded,
            blocks = worldBlocks,
            functions = worldFunctions,
            stopwatches = worldStopwatches
        )
        states.mapValues { (_, s) ->
            GridConditionEvaluator.DimensionWorld(
                biome = s.biome,
                loaded = s.loaded,
                blocks = parseWorldBlocks(s.blocks),
                functions = splitList(s.functions).toSet(),
                stopwatches = parseStopwatches(s.stopwatches)
            )
        }
    }
    val worldState = remember(
        worldDimension, worldBiome, worldLoaded, worldBlocks, worldFunctions, worldStopwatches,
        dimensionWorlds
    ) {
        GridConditionEvaluator.GridWorld(
            dimension = worldDimension.ifBlank { "minecraft:overworld" },
            biome = worldBiome,
            loaded = worldLoaded,
            blocks = parseWorldBlocks(worldBlocks),
            functions = splitList(worldFunctions).toSet(),
            stopwatches = parseStopwatches(worldStopwatches),
            dimensions = dimensionWorlds
        )
    }
    val resolvedOrigin = remember(effectiveConditions, allGridEntities, executorEntity, baseOrigin, targetSpec) {
        GridConditionEvaluator.resolveOrigin(
            effectiveConditions, allGridEntities, executorEntity, baseOrigin, targetSpec
        )
    }
    val evaluationOrigin = resolvedOrigin.origin
    val planEvaluation = remember(
        tagPlan, allGridEntities, targetSpec, worldState, baseOrigin, executorEntity, randomNonce
    ) {
        tagPlan?.let {
            GridCommandPlanParser.evaluate(
                it, allGridEntities, baseOrigin,
                executor = executorEntity, target = targetSpec, world = worldState
            )
        }
    }
    val chainEvaluation = remember(
        effectiveConditions, effectiveSelector, allGridEntities, targetSpec, worldState,
        baseOrigin, executorEntity, randomNonce
    ) {
        val ec = effectiveConditions.trimStart()
        val chainLike = ec.startsWith("execute ") ||
            ec.substringBefore(' ').lowercase() in setOf(
                "as", "at", "in", "on", "positioned", "rotated", "facing", "align", "anchored", "summon"
            )
        if (planEvaluation == null && chainLike) {
            GridCommandPlanParser.evaluateChain(
                prefix = effectiveConditions,
                targetSelector = effectiveSelector,
                entities = allGridEntities,
                executor = executorEntity,
                target = targetSpec,
                world = worldState,
                baseOrigin = baseOrigin,
                edition = if (targetSpec?.edition == VersionSpec.Edition.BEDROCK) "bedrock" else "java"
            )
        } else null
    }
    val evaluation = remember(
        effectiveSelector, allGridEntities, targetSpec,
        executorUid, resolvedOrigin, planEvaluation, chainEvaluation, randomNonce
    ) {
        when {
            planEvaluation != null -> SelectorEvaluator.Result(planEvaluation.matched, planEvaluation.notes)
            chainEvaluation != null -> SelectorEvaluator.Result(chainEvaluation.matched, chainEvaluation.notes)
            else -> SelectorEvaluator.evaluate(
                selector = effectiveSelector,
                entities = allGridEntities,
                executor = executorEntity,
                edition = if (targetSpec?.edition == VersionSpec.Edition.BEDROCK) "bedrock" else "java",
                origin = evaluationOrigin,
                target = targetSpec
            )
        }
    }
    val conditionResults = remember(
        evaluation, effectiveConditions, allGridEntities, targetSpec, worldState, evaluationOrigin, chainEvaluation
    ) {
        if (planEvaluation == null && chainEvaluation != null) {
            emptyList()
        } else {
            evaluation.matched.map { ge ->
                GridConditionEvaluator.evaluate(
                    effectiveConditions, ge, allGridEntities, targetSpec, worldState, evaluationOrigin,
                    yaw = ge.rotationY ?: 0.0,
                    pitch = ge.rotationX ?: 0.0
                ) to ge
            }
        }
    }
    val filteredMatched = if (planEvaluation == null && chainEvaluation != null) {
        chainEvaluation.matched
    } else {
        conditionResults.filter { it.first.ok }.map { it.second }
    }
    val conditionNotes = (
        conditionResults.flatMap { it.first.notes } +
            resolvedOrigin.notes +
            (parsedCommand?.warnings ?: emptyList())
        ).distinct()
    val matchedUids = remember(filteredMatched) { filteredMatched.map { it.uid }.toSet() }

    // 自定义头像：只在用户填了本地头像路径时加载（不联网）
    // 内置实体头像（wiki EntitySprite），自定义头像优先
    fun resetGrid() {
        entities.clear()
        persistEntities()
        val resetSelector = selectorFromMain.ifBlank { "@a" }
        selectorText = resetSelector
        lastSyncedMainSelector = selectorFromMain
        conditions = ""
        worldDimension = "minecraft:overworld"
        worldBiome = ""
        worldLoaded = true
        worldBlocks = ""
        worldFunctions = ""
        worldStopwatches = ""
        dimensionStates = mapOf("minecraft:overworld" to GridDimensionState())
        executorUid = null
        useExecutorOrigin = true
        manualOX = "0"
        manualOY = "-60"
        manualOZ = "0"
        viewport = Viewport()
        jumpX = "0"
        jumpZ = "0"
        tellrawPreviewInput = ""
        writeBackNotice = "已重置网格"
        randomNonce++
        editing = null
        editingIsNew = false
        showEditor = false
        showCoordEditor = false
        showExecutorPicker = false
        showWorldSettings = false
        showDimensionMenu = false
        settingsStore.save(GridUiSettings(selector = resetSelector))
    }

    val builtinAvatarMap = remember(entities.map { it.uid to it.id }) {
        entities.associate { e -> e.uid to EntityAvatars.load(context, e.id) }
    }
    val avatarMap = remember(customs.toList()) {
        customs.mapNotNull { c ->
            val path = c.avatarPath ?: return@mapNotNull null
            val bmp = runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull()
                ?: return@mapNotNull null
            c.id to bmp
        }.toMap()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("网格实体编辑器") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = { showCustomManager = true }) {
                        Icon(Icons.Default.Person, contentDescription = "自定义实体")
                    }
                    IconButton(onClick = {
                        editing = EditableGridEntity(x = viewport.camX, z = viewport.camZ, y = -60.0)
                        editingIsNew = true
                        showEditor = true
                    }) {
                        Icon(Icons.Default.Add, contentDescription = "添加实体")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "目标版本：" + (targetSpec?.let {
                        (if (it.edition == VersionSpec.Edition.JAVA) "Java " else "基岩 ") +
                            it.parts.joinToString(".")
                    } ?: "-1（最新）"),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(
                    onClick = { showResetConfirm = true },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("重置网格", style = MaterialTheme.typography.labelMedium)
                }
            }

            // ---- x/z 跳转 + 缩放 ----
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = jumpX,
                    onValueChange = { jumpX = it },
                    label = { Text("x") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                OutlinedTextField(
                    value = jumpZ,
                    onValueChange = { jumpZ = it },
                    label = { Text("z") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Button(onClick = {
                    val x = jumpX.toDoubleOrNull()
                    val z = jumpZ.toDoubleOrNull()
                    if (x != null && z != null) viewport = viewport.copy(camX = x, camZ = z)
                }) { Text("跳转") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = {
                    viewport = viewport.copy(zoom = (viewport.zoom / 1.25f).coerceIn(0.25f, 4f))
                }) { Icon(Icons.Default.ZoomOut, contentDescription = "缩小") }
                Text("${(viewport.zoom * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
                IconButton(onClick = {
                    viewport = viewport.copy(zoom = (viewport.zoom * 1.25f).coerceIn(0.25f, 4f))
                }) { Icon(Icons.Default.ZoomIn, contentDescription = "放大") }
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = { viewport = Viewport() }) { Text("居中 (0,0)") }
                Text(
                    "视角 x=${"%.1f".format(viewport.camX)} z=${"%.1f".format(viewport.camZ)}",
                    style = MaterialTheme.typography.labelSmall
                )
            }

            // ---- 执行者 / 原点（as / at / positioned）----
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { showExecutorPicker = true }) {
                    Text(
                        "执行者：" + (
                            entities.firstOrNull { it.uid == executorUid }
                                ?.let { displayNameOf(it, customs) } ?: "无"
                        )
                    )
                }
                Spacer(Modifier.width(8.dp))
                Checkbox(
                    checked = useExecutorOrigin,
                    onCheckedChange = { useExecutorOrigin = it }
                )
                Text("at 执行者位置", style = MaterialTheme.typography.labelMedium)
            }
            if (!useExecutorOrigin) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(manualOX, { manualOX = it }, label = { Text("原点 x") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(6.dp))
                    OutlinedTextField(manualOY, { manualOY = it }, label = { Text("y") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(6.dp))
                    OutlinedTextField(manualOZ, { manualOZ = it }, label = { Text("z") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f))
                }
            }
            Text(
                "原点：(${"%.1f".format(evaluationOrigin.first)}, " +
                    "${"%.1f".format(evaluationOrigin.second)}, ${"%.1f".format(evaluationOrigin.third)})" +
                    (if (selectorText.contains(Regex("(^|[,])x="))) "；选择器自带 x/y/z 会覆盖原点" else ""),
                style = MaterialTheme.typography.labelSmall
            )

            // ---- 画布 ----
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(380.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                    .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                    .onSizeChanged { canvasSize = Size(it.width.toFloat(), it.height.toFloat()) }
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val size = canvasSizeState.value
                            if (size == Size.Zero) {
                                down.consume()
                                return@awaitEachGesture
                            }
                            val vp0 = viewportState.value
                            var vp = vp0
                            val hit = hitTest(down.position, vp0, size)
                            var draggedUid: String? = hit?.uid
                            var moved = 0f
                            var longFired = false
                            var multiTouch = false
                            var resyncSingle = false
                            var lastPos = down.position
                            down.consume()
                            while (true) {
                                val ev = withTimeoutOrNull(
                                    if (!longFired && moved < viewConfiguration.touchSlop) LONG_PRESS_MS
                                    else Long.MAX_VALUE
                                ) { awaitPointerEvent() }
                                if (ev == null) {
                                    if (!longFired) {
                                        longFired = true
                                        if (hit != null) {
                                            editing = hit
                                            editingIsNew = false
                                            showEditor = true
                                        } else {
                                            val (wx, wz) = screenToWorld(lastPos, viewportState.value, size)
                                            editing = EditableGridEntity(
                                                x = snap(wx), z = snap(wz), y = -60.0
                                            )
                                            editingIsNew = true
                                            showEditor = true
                                        }
                                    }
                                    continue
                                }
                                val pressed = ev.changes.filter { it.pressed }
                                if (pressed.size >= 2) {
                                    multiTouch = true
                                    resyncSingle = true
                                    val zoomChange = ev.calculateZoom()
                                    val pan = ev.calculatePan()
                                    vp = viewportState.value
                                    val nz = (vp.zoom * zoomChange).coerceIn(0.25f, 4f)
                                    val oldB = baseBlockPx * vp.zoom
                                    val newB = baseBlockPx * nz
                                    val centroid = ev.calculateCentroid(useCurrent = false)
                                    val cx = centroid.x - size.width / 2f
                                    val cy = centroid.y - size.height / 2f
                                    viewport = Viewport(
                                        camX = vp.camX + cx / oldB - cx / newB - pan.x / newB,
                                        camZ = vp.camZ + cy / oldB - cy / newB - pan.y / newB,
                                        zoom = nz
                                    )
                                    if (draggedUid != null) {
                                        syncRelationPositions()
                                        persistEntities()
                                    }
                                    draggedUid = null
                                    ev.changes.forEach { it.consume() }
                                } else if (pressed.size == 1) {
                                    val change = pressed[0]
                                    if (resyncSingle) {
                                        // 双指变单指：先对齐位置，避免用旧手指坐标算出一个大 delta
                                        lastPos = change.position
                                        resyncSingle = false
                                        continue
                                    }
                                    val delta = change.position - lastPos
                                    lastPos = change.position
                                    moved += delta.getDistance()
                                    if (moved > viewConfiguration.touchSlop) {
                                        vp = viewportState.value
                                        val b = baseBlockPx * vp.zoom
                                        val uid = draggedUid
                                        if (uid != null) {
                                            moveRelationGroup(uid, (delta.x / b).toDouble(), 0.0, (delta.y / b).toDouble())
                                        } else {
                                            viewport = vp.copy(
                                                camX = vp.camX - delta.x / b,
                                                camZ = vp.camZ - delta.y / b
                                            )
                                        }
                                        change.consume()
                                    }
                                }
                                if (pressed.isEmpty()) break
                            }
                            if (!longFired && !multiTouch && moved <= viewConfiguration.touchSlop) {
                                if (hit != null) {
                                    editing = hit
                                    editingIsNew = false
                                    showCoordEditor = true
                                }
                            } else if (draggedUid != null) {
                                syncRelationPositions()
                                persistEntities()
                            }
                        }
                    }
            ) {
                Canvas(
                    Modifier
                        .fillMaxSize()
                        .testTag("grid_canvas")
                        .semantics { contentDescription = "网格实体画布" }
                ) {
                    val vp = viewport
                    val bpx = baseBlockPx * vp.zoom
                    val left = vp.camX - size.width / 2.0 / bpx
                    val right = vp.camX + size.width / 2.0 / bpx
                    val top = vp.camZ - size.height / 2.0 / bpx
                    val bottom = vp.camZ + size.height / 2.0 / bpx

                    val minor = Color.Gray.copy(alpha = 0.18f)
                    val major = Color.Gray.copy(alpha = 0.38f)
                    for (gx in floor(left).toInt()..kotlin.math.ceil(right).toInt()) {
                        val sx = (size.width / 2f + ((gx - vp.camX) * bpx).toFloat())
                        drawLine(
                            if (gx % 5 == 0) major else minor,
                            Offset(sx, 0f), Offset(sx, size.height),
                            strokeWidth = if (gx % 5 == 0) 1.5f else 0.7f
                        )
                    }
                    for (gz in floor(top).toInt()..kotlin.math.ceil(bottom).toInt()) {
                        val sy = (size.height / 2f + ((gz - vp.camZ) * bpx).toFloat())
                        drawLine(
                            if (gz % 5 == 0) major else minor,
                            Offset(0f, sy), Offset(size.width, sy),
                            strokeWidth = if (gz % 5 == 0) 1.5f else 0.7f
                        )
                    }

                    val paint = Paint().apply {
                        isAntiAlias = true
                        textAlign = Paint.Align.CENTER
                        color = android.graphics.Color.WHITE
                        textSize = 12.sp.toPx()
                    }
                    val labelPaint = Paint().apply {
                        isAntiAlias = true
                        textAlign = Paint.Align.CENTER
                        color = android.graphics.Color.DKGRAY
                        textSize = 10.sp.toPx()
                    }
                    for (e in entities) {
                        val c = Offset(
                            size.width / 2f + ((e.x - vp.camX) * bpx).toFloat(),
                            size.height / 2f + ((e.z - vp.camZ) * bpx).toFloat()
                        )
                        val radius = 14.dp.toPx()
                        val color = entityColor(EntityRegistry.categoryOf(e.id))
                        if (e.uid in matchedUids) {
                            drawCircle(Color(0xFFFFD54F), radius + 4.dp.toPx(), c, style = Stroke(3.dp.toPx()))
                        }
                        val avatar = e.customKey?.let { avatarMap[it] } ?: builtinAvatarMap[e.uid]
                        if (avatar != null) {
                            val r = radius.roundToInt()
                            clipPath(Path().apply {
                                addOval(
                                    androidx.compose.ui.geometry.Rect(
                                        c.x - radius, c.y - radius, c.x + radius, c.y + radius
                                    )
                                )
                            }) {
                                drawImage(
                                    avatar,
                                    dstOffset = IntOffset(
                                        (c.x - radius).roundToInt(), (c.y - radius).roundToInt()
                                    ),
                                    dstSize = IntSize(r * 2, r * 2)
                                )
                            }
                        } else {
                            drawCircle(color, radius, c)
                            val label = displayNameOf(e, customs).take(1)
                            drawContext.canvas.nativeCanvas.drawText(label, c.x, c.y + 4.dp.toPx(), paint)
                        }
                        drawContext.canvas.nativeCanvas.drawText(
                            displayNameOf(e, customs), c.x, c.y + radius + 13.dp.toPx(), labelPaint
                        )
                    }
                }
                if (entities.isEmpty()) {
                    Text(
                        "长按空白处添加实体",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
                Text(
                    "长按空白放置 · 长按实体重配 · 点实体改坐标 · 拖动移动 · 双指缩放",
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(6.dp)
                )
            }

            // ---- 选择器与求值结果 ----
            OutlinedTextField(
                value = selectorText,
                onValueChange = { selectorText = it },
                label = { Text("tellraw 选择器 / 整条命令 / 多行 tag 方案（tag add + tellraw + tag remove）") },
                singleLine = false,
                minLines = 1,
                maxLines = 8,
                modifier = Modifier.fillMaxWidth(),
                trailingIcon = {
                    TextButton(onClick = {
                        if (tagPlan != null) {
                            writeBackNotice = "多行 tag 方案包含临时 tag，无法无损写回主生成；请保留此方案或使用整条命令转换"
                        } else if (viewModel.applyGridWriteBack(selectorText)) {
                            lastSyncedMainSelector = viewModel.selectorInput.value
                            writeBackNotice = "已写回主界面"
                        } else {
                            writeBackNotice = "无法解析为选择器或整条命令"
                        }
                    }) {
                        Text("写回主界面")
                    }
                }
            )
            if (writeBackNotice.isNotBlank()) {
                Text(
                    writeBackNotice,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            OutlinedTextField(
                value = conditions,
                onValueChange = { conditions = it },
                label = { Text("附加条件（所有 if/unless 子条件）") },
                modifier = Modifier.fillMaxWidth()
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(onClick = { showWorldSettings = true }) { Text("世界条件…") }
                OutlinedButton(onClick = {
                    importCommandLauncher.launch(arrayOf("text/plain", "text/*", "application/octet-stream"))
                }) { Text(stringResource(R.string.grid_import_command)) }
                OutlinedButton(onClick = {
                    tellrawPreviewInput = selectorText
                    showTellrawPreview = true
                }) { Text("Tellraw 预览") }
                Box {
                    OutlinedButton(onClick = { showDimensionMenu = true }) {
                        Text("维度：${worldDimension.ifBlank { "minecraft:overworld" }}")
                    }
                    DropdownMenu(
                        expanded = showDimensionMenu,
                        onDismissRequest = { showDimensionMenu = false }
                    ) {
                        (listOf("minecraft:overworld", "minecraft:the_nether", "minecraft:the_end") +
                            dimensionStates.keys).distinct().forEach { dim ->
                                DropdownMenuItem(
                                    text = { Text(dim) },
                                    onClick = {
                                        if (dim != worldDimension) switchWorldDimension(dim)
                                        showDimensionMenu = false
                                    }
                                )
                            }
                    }
                }
                TextButton(onClick = { randomNonce++ }) { Text("重新随机") }
                Text(
                    "维度=${worldState.dimension} 群系=${worldState.biome.ifBlank { "未设置" }} " +
                        "方块=${worldState.blocks.size} 函数=${worldState.functions.size}",
                    style = MaterialTheme.typography.labelSmall
                )
            }
            val summonGhostCount = filteredMatched.count { it.uid.startsWith("__summon_") }
            Text(
                "将选中 ${filteredMatched.size} / ${entities.size + summonGhostCount} 个实体" +
                    (if (summonGhostCount > 0) "（含 $summonGhostCount 个 summon 临时实体）" else "") +
                    (if (tagPlan != null) "（按多命令 tag 方案模拟）"
                    else if (conditions.isNotBlank()) "（已按附加条件筛选）" else ""),
                style = MaterialTheme.typography.titleSmall
            )
            if (conditionNotes.isNotEmpty()) {
                conditionNotes.forEach { note ->
                    Text("• $note", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error)
                }
            }
            if (evaluation.notes.isNotEmpty()) {
                evaluation.notes.forEach { note ->
                    Text("• $note", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error)
                }
            }

            if (filteredMatched.isEmpty()) {
                Text("（没有实体会被选中）", style = MaterialTheme.typography.bodySmall)
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                        .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f),
                            RoundedCornerShape(8.dp))
                        .padding(6.dp)
                ) {
                    items(filteredMatched, key = { it.uid }) { ge ->
                        val editable = entities.firstOrNull { it.uid == ge.uid }
                        if (editable != null) {
                            val name = displayNameOf(editable, customs)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        editing = editable
                                        editingIsNew = false
                                        showEditor = true
                                    }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                EntityAvatar(editable, customs, avatarMap)
                                Spacer(Modifier.width(8.dp))
                                Column {
                                    Text("$name · ${EntityRegistry.displayName(editable.id)}",
                                        style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        "(${fmt(editable.x)}, ${fmt(editable.y)}, ${fmt(editable.z)})" +
                                            (if (editable.tags.isBlank()) "" else "  tags=${editable.tags}") +
                                            (if (editable.team.isBlank()) "" else "  team=${editable.team}"),
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                    Text(
                                        "显示：" + previewMessage(messageMarkers, editable, name),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            HorizontalDivider()
                        } else if (ge.uid.startsWith("__summon_")) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        "summon 临时实体 · ${EntityRegistry.displayName(ge.id)}",
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    Text(
                                        "(${fmt(ge.x)}, ${fmt(ge.y)}, ${fmt(ge.z)})  " +
                                            "默认 NBT/装备未建模",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            title = { Text("重置网格") },
            text = { Text("将清空所有已放置实体、当前选择器/条件、世界条件、执行者与视角设置；自定义实体保留。") },
            confirmButton = {
                TextButton(onClick = {
                    showResetConfirm = false
                    resetGrid()
                }) { Text("重置", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) { Text("取消") }
            }
        )
    }

    if (showTellrawPreview) {
        TellrawPreviewDialog(
            input = tellrawPreviewInput,
            onInputChange = { tellrawPreviewInput = it },
            onDismiss = { showTellrawPreview = false }
        )
    }

    if (showWorldSettings) {
        WorldSettingsDialog(
            dimension = worldDimension,
            biome = worldBiome,
            loaded = worldLoaded,
            blocks = worldBlocks,
            functions = worldFunctions,
            stopwatches = worldStopwatches,
            dimensionStates = dimensionStates,
            onChange = { d, b, l, bl, f, st, states ->
                worldDimension = d
                worldBiome = b
                worldLoaded = l
                worldBlocks = bl
                worldFunctions = f
                worldStopwatches = st
                dimensionStates = states
            },
            onDismiss = { showWorldSettings = false }
        )
    }

    if (showExecutorPicker) {
        Dialog(onDismissRequest = { showExecutorPicker = false }) {
            Surface(shape = RoundedCornerShape(16.dp), tonalElevation = 6.dp) {
                Column(Modifier.padding(12.dp)) {
                    Text("选择执行者（@s / 默认原点）", style = MaterialTheme.typography.titleSmall)
                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        item {
                            ListItem(
                                headlineContent = { Text("无（原点 0,-60,0）") },
                                modifier = Modifier.clickable {
                                    executorUid = null
                                    showExecutorPicker = false
                                }
                            )
                        }
                        items(entities, key = { it.uid }) { e ->
                            ListItem(
                                headlineContent = { Text(displayNameOf(e, customs)) },
                                supportingContent = { Text("(${fmt(e.x)}, ${fmt(e.y)}, ${fmt(e.z)})") },
                                modifier = Modifier.clickable {
                                    executorUid = e.uid
                                    showExecutorPicker = false
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    // ---- 完整配置对话框 ----
    if (showEditor) {
        val current = editing
        if (current != null) {
            EntityEditorDialog(
                initial = current,
                isNew = editingIsNew,
                customs = customs.toList(),
                allEntities = entities.toList(),
                avatarMap = avatarMap,
                onDismiss = { showEditor = false; editing = null },
                onDelete = {
                    entities.removeAll { it.uid == current.uid }
                    if (executorUid == current.uid) executorUid = null
                    for (i in entities.indices) {
                        val e = entities[i]
                        val cleaned = GridRelations.removeUid(e.relations, current.uid)
                        if (cleaned != e.relations.orEmpty()) entities[i] = e.copy(relations = cleaned)
                    }
                    syncRelationPositions()
                    persistEntities()
                    showEditor = false
                    editing = null
                },
                onConfirm = { rawUpdated ->
                    var updated = rawUpdated
                    val old = entities.firstOrNull { it.uid == updated.uid }
                    // 有关系组时，编辑器里改坐标应移动整组，而不是被同步逻辑静默改回。
                    if (old != null) {
                        val dx = rawUpdated.x - old.x
                        val dy = rawUpdated.y - old.y
                        val dz = rawUpdated.z - old.z
                        if (dx != 0.0 || dy != 0.0 || dz != 0.0) {
                            moveRelationGroup(updated.uid, dx, dy, dz)
                        }
                    }
                    val rel = GridRelations.decode(updated.relations)
                    // 骑手跟随载具：保存时把当前实体移到所选载具坐标
                    val vehicle = rel["vehicle"]?.firstOrNull()?.let { uid ->
                        entities.firstOrNull { it.uid == uid }
                    }
                    if (vehicle != null) {
                        updated = updated.copy(x = vehicle.x, y = vehicle.y, z = vehicle.z)
                    }
                    // vehicle ↔ passengers 双向引用；坐标同步统一交给 syncRelationPositions
                    val next = GridRelations.applyReciprocal(entities.toList(), old, updated)
                    entities.clear()
                    entities.addAll(next)
                    syncRelationPositions()
                    persistEntities()
                    showEditor = false
                    editing = null
                }
            )
        }
    }

    // ---- 点按：只改 x/y/z ----
    if (showCoordEditor) {
        val current = editing
        if (current != null) {
            CoordEditorDialog(
                entity = current,
                onDismiss = { showCoordEditor = false; editing = null },
                onConfirm = { updated ->
                    val old = entities.firstOrNull { it.uid == updated.uid }
                    if (old != null) {
                        moveRelationGroup(
                            updated.uid,
                            updated.x - old.x,
                            updated.y - old.y,
                            updated.z - old.z
                        )
                    } else {
                        entities.add(updated)
                    }
                    syncRelationPositions()
                    persistEntities()
                    showCoordEditor = false
                    editing = null
                }
            )
        }
    }

    if (showAvatarPicker) {
        ImageFilePickerDialog(
            onDismiss = { showAvatarPicker = false },
            onImageSelected = { path ->
                pickedAvatarPath = path
                showAvatarPicker = false
            }
        )
    }

    // ---- 自定义实体管理 ----
    if (showCustomManager) {
        CustomEntityManagerDialog(
            customs = customs.toList(),
            pickedAvatarPath = pickedAvatarPath,
            onPickAvatar = {
                activity?.checkAndRequestStoragePermission(
                    onGranted = { showAvatarPicker = true },
                    onDenied = { }
                ) ?: run { showAvatarPicker = true }
            },
            onAvatarConsumed = { pickedAvatarPath = null },
            onDismiss = { showCustomManager = false },
            onChange = { list ->
                customs.clear()
                customs.addAll(list)
                persistCustoms()
            }
        )
    }
}

private fun fmt(v: Double): String =
    if (v == v.toLong().toDouble()) v.toLong().toString() else "%.2f".format(v)

/** 每个实体实际会看到的文本：selector 组件按该实体解析，score 组件取它的分数。 */
private fun previewMessage(
    message: String,
    entity: EditableGridEntity,
    displayName: String
): String {
    if (message.isBlank()) return "（消息为空）"
    val components = TextComponentHelper.parseTextComponents(message).filterNot {
        it.type == TextComponentHelper.ComponentType.TRANSLATE &&
            it.content == TextComponentHelper.SIMPLE_TRANSLATE_KEY
    }
    if (components.none { it.type != TextComponentHelper.ComponentType.TEXT }) {
        return components.joinToString("") { it.content }.ifBlank { "（消息为空）" }
    }
    return components.joinToString("") { c ->
        when (c.type) {
            TextComponentHelper.ComponentType.TEXT -> c.content
            TextComponentHelper.ComponentType.SELECTOR -> {
                val sel = c.content.substringBefore(':').trim()
                if (sel == "@s" || sel == "@p" || sel == "@n") displayName else c.content
            }
            TextComponentHelper.ComponentType.SCORE -> {
                val objective = c.content.substringAfter(':', "").substringBefore(':').trim()
                entity.scoreMap()[objective]?.toString() ?: displayName
            }
            TextComponentHelper.ComponentType.KEYBIND -> c.content
            TextComponentHelper.ComponentType.NBT -> "[nbt]"
            TextComponentHelper.ComponentType.OBJECT -> {
                val o = TextComponentHelper.parseObjectContent(c.content)
                when (o?.get("object")?.takeIf { it.isJsonPrimitive }?.asString?.removePrefix("minecraft:")) {
                    "atlas" -> "sprite:" + (o.get("sprite")?.takeIf { it.isJsonPrimitive }?.asString ?: "?")
                    "player" -> "[player]"
                    else -> "[object]"
                }
            }
            TextComponentHelper.ComponentType.TRANSLATE -> {
                val withSub = c.subComponents
                    .firstOrNull { it.type == TextComponentHelper.SubComponentType.WITH_JSON }
                    ?: c.subComponents.find { it.type == TextComponentHelper.SubComponentType.WITH }
                val args = if (withSub == null || withSub.content.isEmpty()) emptyList()
                    else TextComponentHelper.parseTranslateArgs(
                        withSub.content,
                        withSub.type == TextComponentHelper.SubComponentType.WITH_JSON
                    )
                TranslatePreview.render(c.content, args)
            }
        }
    }.ifBlank { "（消息为空）" }
}

@Composable
private fun SmallAvatar(id: String, path: String?, sizeDp: Int = 24) {
    val ctx = LocalContext.current
    val bmp = remember(id, path) {
        path?.let { p -> runCatching { BitmapFactory.decodeFile(p)?.asImageBitmap() }.getOrNull() }
            ?: EntityAvatars.load(ctx, id)
    }
    if (bmp != null) {
        Image(
            bitmap = bmp,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(sizeDp.dp).clip(CircleShape)
        )
    } else {
        Box(
            modifier = Modifier
                .size(sizeDp.dp)
                .clip(CircleShape)
                .background(entityColor(EntityRegistry.categoryOf(id)))
        )
    }
}

@Composable
private fun EntityAvatar(
    entity: EditableGridEntity,
    customs: List<CustomEntity>,
    avatarMap: Map<String, androidx.compose.ui.graphics.ImageBitmap>,
    size: Dp = 30.dp
) {
    val ctx = LocalContext.current
    val builtin = remember(entity.id) { EntityAvatars.load(ctx, entity.id) }
    val avatar = entity.customKey?.let { avatarMap[it] } ?: builtin
    if (avatar != null) {
        Image(
            bitmap = avatar,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
        )
    } else {
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(entityColor(EntityRegistry.categoryOf(entity.id))),
            contentAlignment = Alignment.Center
        ) {
            Text(
                displayNameOf(entity, customs).take(1),
                color = Color.White,
                style = MaterialTheme.typography.labelMedium
            )
        }
    }
}

@Composable
private fun CoordEditorDialog(
    entity: EditableGridEntity,
    onDismiss: () -> Unit,
    onConfirm: (EditableGridEntity) -> Unit
) {
    var x by rememberSaveable(entity.uid) { mutableStateOf(entity.x.toString()) }
    var y by rememberSaveable(entity.uid) { mutableStateOf(entity.y.toString()) }
    var z by rememberSaveable(entity.uid) { mutableStateOf(entity.z.toString()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("修改坐标") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row {
                    OutlinedTextField(x, { x = it }, label = { Text("x") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    OutlinedTextField(y, { y = it }, label = { Text("y") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    OutlinedTextField(z, { z = it }, label = { Text("z") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onConfirm(entity.copy(
                    x = x.toDoubleOrNull() ?: entity.x,
                    y = y.toDoubleOrNull() ?: entity.y,
                    z = z.toDoubleOrNull() ?: entity.z
                ))
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EntityEditorDialog(
    initial: EditableGridEntity,
    isNew: Boolean,
    customs: List<CustomEntity>,
    allEntities: List<EditableGridEntity>,
    avatarMap: Map<String, androidx.compose.ui.graphics.ImageBitmap>,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
    onConfirm: (EditableGridEntity) -> Unit
) {
    var id by rememberSaveable(initial.uid) { mutableStateOf(initial.id) }
    var name by rememberSaveable(initial.uid) { mutableStateOf(initial.name) }
    var tags by rememberSaveable(initial.uid) { mutableStateOf(initial.tags) }
    var team by rememberSaveable(initial.uid) { mutableStateOf(initial.team) }
    var x by rememberSaveable(initial.uid) { mutableStateOf(initial.x.toString()) }
    var y by rememberSaveable(initial.uid) { mutableStateOf(initial.y.toString()) }
    var z by rememberSaveable(initial.uid) { mutableStateOf(initial.z.toString()) }
    var scores by rememberSaveable(initial.uid) { mutableStateOf(initial.scores) }
    var equipment by rememberSaveable(initial.uid) { mutableStateOf(initial.equipment) }
    var inventory by rememberSaveable(initial.uid) { mutableStateOf(initial.inventory) }
    var gamemode by rememberSaveable(initial.uid) { mutableStateOf(initial.gamemode) }
    var level by rememberSaveable(initial.uid) { mutableStateOf(initial.level) }
    var rotationX by rememberSaveable(initial.uid) { mutableStateOf(initial.rotationX) }
    var rotationY by rememberSaveable(initial.uid) { mutableStateOf(initial.rotationY) }
    var nbt by rememberSaveable(initial.uid) { mutableStateOf(initial.nbt) }
    var showQuickNbt by rememberSaveable { mutableStateOf(false) }

    // 手动 NBT 里若写了 Tags/CustomName/Team，同步到上方字段（与 NBT 同一份数据）
    LaunchedEffect(nbt) {
        val ext = KnownNbt.readExternal(nbt) ?: return@LaunchedEffect
        ext.tags?.let { tags = it }
        ext.name?.let { name = it }
        ext.team?.let { team = it }
    }
    var properties by rememberSaveable(initial.uid) { mutableStateOf(initial.properties) }
    var permissions by rememberSaveable(initial.uid) { mutableStateOf(initial.permissions) }
    var particleEffects by rememberSaveable(initial.uid) { mutableStateOf(initial.particleEffects) }
    var predicates by rememberSaveable(initial.uid) { mutableStateOf(initial.predicates) }
    var advancements by rememberSaveable(initial.uid) { mutableStateOf(initial.advancements) }
    var customKey by rememberSaveable(initial.uid) { mutableStateOf(initial.customKey.orEmpty()) }
    var relationsText by rememberSaveable(initial.uid) { mutableStateOf(initial.relations.orEmpty()) }
    var relationPickerKey by rememberSaveable { mutableStateOf("") }
    var showPicker by rememberSaveable { mutableStateOf(false) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            tonalElevation = 6.dp,
            modifier = Modifier.fillMaxWidth().heightIn(max = 640.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(if (isNew) "放置实体" else "配置实体",
                    style = MaterialTheme.typography.titleMedium)

                OutlinedTextField(
                    value = displayNameOf(
                        EditableGridEntity(id = id, name = name, customKey = customKey), customs
                    ) + "  ($id)",
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("类型") },
                    modifier = Modifier.fillMaxWidth(),
                    trailingIcon = {
                        IconButton(onClick = { showPicker = true }) {
                            Icon(Icons.Default.Search, contentDescription = "选择类型")
                        }
                    }
                )

                OutlinedTextField(name, {
                        name = it
                        nbt = KnownNbt.stripExternal(nbt) ?: nbt
                    }, label = { Text("名称（同 NBT CustomName，可空）") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(tags, {
                        tags = it
                        nbt = KnownNbt.stripExternal(nbt) ?: nbt
                    }, label = { Text("tags（同 NBT Tags，逗号分隔）") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(team, {
                        team = it
                        nbt = KnownNbt.stripExternal(nbt) ?: nbt
                    }, label = { Text("队伍（同 NBT Team，可空）") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                Row {
                    OutlinedTextField(x, { x = it }, label = { Text("x") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    OutlinedTextField(y, { y = it }, label = { Text("y（默认 -60）") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    OutlinedTextField(z, { z = it }, label = { Text("z") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f))
                }
                OutlinedTextField(scores, { scores = it },
                    label = { Text("分数（kills=3,deaths=1）") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(equipment, { equipment = it },
                    label = { Text("装备（head=...,mainhand=sword d=5）") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(inventory, { inventory = it },
                    label = { Text("物品栏（0-8 快捷栏，9+ 主栏；1=sword x1 {damage:5}）") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                Row {
                    OutlinedTextField(gamemode, { gamemode = it },
                        label = { Text("游戏模式") },
                        singleLine = true, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    OutlinedTextField(level, { level = it },
                        label = { Text("等级") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(nbt, { nbt = it },
                    label = { Text("手动 NBT（可多键，逗号分隔：Health:20.0f, Tags:[\"a\"]）") },
                    modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = { showQuickNbt = true }) {
                        Text("快捷 NBT（血量 / 开关 / 标签…）")
                    }
                }
                OutlinedTextField(properties, { properties = it },
                    label = { Text("基岩属性（is_baby=1, fire）") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(permissions, { permissions = it },
                    label = { Text("基岩权限（camera=enabled）") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(particleEffects, { particleEffects = it },
                    label = { Text("资源包粒子列表（particle_effects：name=minecraft:xxx 或 JSON）") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                val peIssues = EditableGridEntity(particleEffects = particleEffects).particleEffectIssues()
                if (peIssues.isNotEmpty()) {
                    Text(
                        peIssues.joinToString("；"),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                OutlinedTextField(predicates, { predicates = it },
                    label = { Text("Java 谓词 ID（逗号分隔）") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(advancements, { advancements = it },
                    label = { Text("Java 已完成进度（id 或 id|criterion）") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                Row {
                    OutlinedTextField(rotationX, { rotationX = it },
                        label = { Text("垂直视角 -90..90") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    OutlinedTextField(rotationY, { rotationY = it },
                        label = { Text("水平视角 -180..180") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true, modifier = Modifier.weight(1f))
                }
                val relationMap = GridRelations.decode(relationsText)
                Text("execute on 关系", style = MaterialTheme.typography.titleSmall)
                Text(
                    "关系指向场上的实体；vehicle 的骑手会移到载具坐标，passengers 的乘客会移到当前载体坐标。",
                    style = MaterialTheme.typography.labelSmall
                )
                for (key in GridRelations.KEYS) {
                    val selectedUids = relationMap[key].orEmpty()
                    val names = selectedUids.mapNotNull { uid ->
                        allEntities.firstOrNull { it.uid == uid }?.let { displayNameOf(it, customs) }
                    }
                    val dangling = names.size != selectedUids.size
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(GridRelations.label(key), style = MaterialTheme.typography.bodySmall)
                            Text(
                                when {
                                    dangling -> "有引用已失效（可清除）"
                                    names.isEmpty() -> "未设置"
                                    else -> names.joinToString("、")
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = when {
                                    dangling -> MaterialTheme.colorScheme.error
                                    names.isEmpty() -> MaterialTheme.colorScheme.onSurfaceVariant
                                    else -> MaterialTheme.colorScheme.primary
                                }
                            )
                        }
                        TextButton(onClick = { relationPickerKey = key }) { Text("选择…") }
                        if (selectedUids.isNotEmpty()) {
                            TextButton(onClick = {
                                relationsText = GridRelations.withSelection(relationsText, key, emptyList())
                            }) { Text("清除") }
                        }
                    }
                }

                if (customKey.isNotBlank()) {
                    Text("自定义条目：$customKey", style = MaterialTheme.typography.labelSmall)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    if (!isNew) {
                        TextButton(onClick = onDelete) {
                            Icon(Icons.Default.Delete, contentDescription = null)
                            Text("删除")
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text("取消") }
                    Button(onClick = {
                        onConfirm(
                            initial.copy(
                                id = id,
                                name = name,
                                tags = tags,
                                team = team,
                                x = x.toDoubleOrNull() ?: initial.x,
                                y = y.toDoubleOrNull() ?: initial.y,
                                z = z.toDoubleOrNull() ?: initial.z,
                                scores = scores,
                                equipment = equipment,
                                inventory = inventory,
                                gamemode = gamemode,
                                level = level,
                                rotationX = rotationX,
                                rotationY = rotationY,
                                nbt = nbt,
                                properties = properties,
                                permissions = permissions,
                                particleEffects = particleEffects,
                                predicates = predicates,
                                advancements = advancements,
                                customKey = customKey.ifBlank { null },
                                relations = relationsText.ifBlank { null }
                            )
                        )
                    }) { Text("保存") }
                }
            }
        }
    }

    if (showQuickNbt) {
        QuickNbtDialog(
            entityId = id,
            nbtText = nbt,
            onDismiss = { showQuickNbt = false },
            onApply = { nbt = it; showQuickNbt = false }
        )
    }

    if (showPicker) {
        EntityPickerDialog(
            customs = customs,
            onDismiss = { showPicker = false },
            onPickBuiltin = { entity ->
                id = entity.id
                customKey = ""
                showPicker = false
            },
            onPickCustom = { custom ->
                id = custom.builtinId ?: "minecraft:player"
                customKey = custom.id
                if (name.isBlank()) name = custom.displayName ?: custom.officialId ?: ""
                showPicker = false
            }
        )
    }

    if (relationPickerKey.isNotBlank()) {
        val key = relationPickerKey
        EntityRelationPickerDialog(
            relationKey = key,
            selectedUids = GridRelations.decode(relationsText)[key].orEmpty(),
            entities = allEntities.filter { it.uid != initial.uid },
            customs = customs,
            avatarMap = avatarMap,
            multi = key == "passengers",
            onDismiss = { relationPickerKey = "" },
            onConfirm = { uids ->
                relationsText = GridRelations.withSelection(relationsText, key, uids)
                relationPickerKey = ""
            }
        )
    }
}

@Composable
private fun EntityRelationPickerDialog(
    relationKey: String,
    selectedUids: List<String>,
    entities: List<EditableGridEntity>,
    customs: List<CustomEntity>,
    avatarMap: Map<String, androidx.compose.ui.graphics.ImageBitmap>,
    multi: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (List<String>) -> Unit
) {
    var selectedRaw by rememberSaveable(relationKey) {
        mutableStateOf(selectedUids.distinct().joinToString("|"))
    }
    val selected = remember(selectedRaw) {
        selectedRaw.split('|').filter { it.isNotBlank() }.toSet()
    }
    var nbtEntity by remember { mutableStateOf<EditableGridEntity?>(null) }

    fun toggle(uid: String) {
        val next = if (multi) {
            if (uid in selected) selected - uid else selected + uid
        } else {
            if (uid in selected) emptySet() else setOf(uid)
        }
        selectedRaw = next.joinToString("|")
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(16.dp), tonalElevation = 6.dp) {
            Column(Modifier.padding(12.dp)) {
                Text("选择 ${GridRelations.label(relationKey)}", style = MaterialTheme.typography.titleMedium)
                Text(
                    "大头照下面是自定义名/生物名。点按头像查看该实体的 NBT；勾选框决定关系。" +
                        if (multi) "passengers 可多选。" else "此关系只能选一个实体。",
                    style = MaterialTheme.typography.labelSmall
                )
                Spacer(Modifier.height(8.dp))
                if (entities.isEmpty()) {
                    Text("场上没有其他可选实体", style = MaterialTheme.typography.bodySmall)
                }
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 116.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(max = 460.dp)
                ) {
                    items(entities, key = { it.uid }) { e ->
                        val isSelected = e.uid in selected
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { nbtEntity = e }
                            ) {
                                EntityAvatar(e, customs, avatarMap, size = 64.dp)
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                displayNameOf(e, customs),
                                style = MaterialTheme.typography.labelLarge,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                maxLines = 2
                            )
                            Text(
                                EntityRegistry.displayName(e.id),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                maxLines = 1
                            )
                            Checkbox(checked = isSelected, onCheckedChange = { toggle(e.uid) })
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) { Text("取消") }
                    Button(onClick = {
                        // 失效引用不应被“确定”重新写回。
                        onConfirm(selected.filter { uid -> entities.any { it.uid == uid } })
                    }) { Text("确定") }
                }
            }
        }
    }

    val preview = nbtEntity
    if (preview != null) {
        EntityNbtPreviewDialog(preview, customs, onDismiss = { nbtEntity = null })
    }
}

@Composable
private fun EntityNbtPreviewDialog(
    entity: EditableGridEntity,
    customs: List<CustomEntity>,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(16.dp), tonalElevation = 6.dp) {
            Column(Modifier.padding(16.dp)) {
                Text(displayNameOf(entity, customs), style = MaterialTheme.typography.titleMedium)
                Text(entity.id, style = MaterialTheme.typography.labelSmall)
                Text(
                    "NBT 预览（由网格字段/关系生成，不是服务端实时 data get）",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    entityNbtText(entity),
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState())
                )
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("关闭") }
                }
            }
        }
    }
}

private fun entityNbtText(e: EditableGridEntity): String = buildString {
    append("{\n")
    append(SelectorEvaluator.derivedNbtText(e.toGridEntity()).prependIndent("  "))
    val rel = e.relationMap()
    if (rel.isNotEmpty()) {
        append("\n  // execute on: ${rel.entries.joinToString("; ") { (k, v) -> "$k=${v.joinToString("|")}" }}")
    }
    val pe = e.particleEffectMap()
    if (pe.isNotEmpty()) {
        append("\n  // Bedrock resource_pack description.particle_effects: " +
            pe.entries.joinToString(", ") { (k, v) -> "$k=\"$v\"" })
    }
    val peIssues = e.particleEffectIssues()
    if (peIssues.isNotEmpty()) {
        append("\n  // 粒子列表警告: ${peIssues.joinToString("；")}")
    }
    append("\n}")
}

/**
 * 快捷 NBT：与手动 NBT 双向同步。
 * - 打开时从当前 NBT 文本回填已知键（Health/NoAI/…）；
 * - 修改任一快捷键会把它合并回 NBT（未知键原样保留）；
 * - 手动文本里改已知键，再打开时快捷字段就是新值。
 */
@Composable
private fun QuickNbtDialog(
    entityId: String,
    nbtText: String,
    onDismiss: () -> Unit,
    onApply: (String) -> Unit
) {
    var text by rememberSaveable { mutableStateOf(nbtText) }
    var invalid by rememberSaveable { mutableStateOf(false) }
    val quick = rememberSaveable(entityId, nbtText, saver = QuickNbtMapSaver) {
        mutableStateMapOf<String, String>().apply { KnownNbt.fillQuick(nbtText, this, entityId) }
    }
    var branchKey by rememberSaveable { mutableStateOf("") }
    val manualParticleSchema = remember(text, entityId) {
        if (entityId != "minecraft:area_effect_cloud") null
        else SnbtLite.parseCompoundBody(text)?.get("custom_particle")
            ?.let { JavaParticleSchema.validate(it) }
    }

    fun rebuild() {
        val merged = KnownNbt.merge(text, quick, entityId)
        if (merged == null) {
            invalid = true
        } else {
            text = merged
            invalid = false
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(16.dp), tonalElevation = 6.dp) {
            Column(
                Modifier.padding(16.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("快捷 NBT", style = MaterialTheme.typography.titleMedium)
                Text(
                    "已知键会与手动 NBT 双向同步；未知键原样保留。" +
                        "Tags / CustomName / Team 用上方的 tags / 名称 / 队伍字段（同样会同步到 NBT）。",
                    style = MaterialTheme.typography.labelSmall
                )
                if (invalid) {
                    Text("手动 NBT 无法解析，请先修正下面的文本。",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.labelSmall)
                }

                KnownNbt.specsFor(entityId).forEach { spec ->
                    if (spec.kind == KnownNbt.Kind.BOOL) {
                        val v = quick[spec.key].orEmpty()
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(spec.label, modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodySmall)
                            FilterChip(
                                selected = v == "true",
                                onClick = {
                                    quick[spec.key] = if (v == "true") "" else "true"
                                    rebuild()
                                },
                                label = { Text("开") }
                            )
                            Spacer(Modifier.width(4.dp))
                            FilterChip(
                                selected = v == "false",
                                onClick = {
                                    quick[spec.key] = if (v == "false") "" else "false"
                                    rebuild()
                                },
                                label = { Text("关") }
                            )
                        }
                    } else if (spec.kind == KnownNbt.Kind.LIST || spec.kind == KnownNbt.Kind.COMPOUND) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(spec.label, style = MaterialTheme.typography.bodySmall)
                                val preview = quick[spec.key].orEmpty()
                                Text(
                                    if (preview.isBlank()) "（未设置）" else preview.take(90),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            OutlinedButton(onClick = { branchKey = spec.key }) { Text("编辑…") }
                        }
                    } else {
                        OutlinedTextField(
                            value = quick[spec.key].orEmpty(),
                            onValueChange = {
                                quick[spec.key] = it
                                rebuild()
                            },
                            label = { Text(spec.label + if (spec.hint.isBlank()) "" else " · ${spec.hint}") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = when (spec.kind) {
                                    KnownNbt.Kind.INT, KnownNbt.Kind.INT32, KnownNbt.Kind.BYTE -> KeyboardType.Number
                                    KnownNbt.Kind.FLOAT, KnownNbt.Kind.DOUBLE -> KeyboardType.Decimal
                                    else -> KeyboardType.Text
                                }
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                OutlinedTextField(
                    value = text,
                    onValueChange = {
                        text = it
                        val p = SnbtLite.parseCompoundBody(it)
                        if (p == null) {
                            invalid = true
                        } else {
                            invalid = false
                            quick.clear()
                            KnownNbt.fillQuick(it, quick, entityId)
                        }
                    },
                    label = { Text("手动 NBT（多个键用逗号分隔）") },
                    modifier = Modifier.fillMaxWidth()
                )
                if (manualParticleSchema != null && !manualParticleSchema.ok) {
                    Text(
                        "custom_particle：${manualParticleSchema.errors.joinToString("；")}",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.labelSmall
                    )
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("取消") }
                    Button(onClick = { onApply(text) }) { Text("应用") }
                }
            }
        }
    }

    val branchSpec = KnownNbt.specsFor(entityId).firstOrNull { it.key == branchKey }
    if (branchSpec != null) {
        NbtBranchDialog(
            spec = branchSpec,
            entityId = entityId,
            value = quick[branchSpec.key].orEmpty(),
            onDismiss = { branchKey = "" },
            onApply = { raw ->
                quick[branchSpec.key] = raw
                rebuild()
                branchKey = ""
            }
        )
    }
}

/** 列表/复合键的分支编辑器：直接编辑该键的 SNBT 值。 */
@Composable
private fun NbtBranchDialog(
    spec: KnownNbt.Spec,
    value: String,
    entityId: String = "",
    onDismiss: () -> Unit,
    onApply: (String) -> Unit
) {
    var text by rememberSaveable(value) { mutableStateOf(value) }
    val particleSchema = if (
        entityId == "minecraft:area_effect_cloud" && spec.key == "custom_particle" && text.isNotBlank()
    ) JavaParticleSchema.validateText(text) else null
    val valid = text.isBlank() || (SnbtLite.parseValue(text) != null && (particleSchema?.ok ?: true))
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(16.dp), tonalElevation = 6.dp) {
            Column(
                Modifier.padding(16.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("编辑 ${spec.label}", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (spec.kind == KnownNbt.Kind.LIST) "列表值（[...]）" else "复合值（{...}）",
                    style = MaterialTheme.typography.labelSmall
                )
                if (spec.key == "custom_particle") {
                    Text(
                        "Java 26.3 粒子 schema：${JavaParticleSchema.TYPES.size} 种原版粒子；" +
                            "trail.target 与 vibration.destination.pos 必须是 3 个坐标。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("SNBT 值；留空=移除该键") },
                    minLines = 5,
                    modifier = Modifier.fillMaxWidth()
                )
                if (!valid) {
                    Text(
                        if (SnbtLite.parseValue(text) == null) "SNBT 无法解析"
                        else (particleSchema?.errors?.joinToString("；") ?: "SNBT 不符合 schema"),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.labelSmall
                    )
                } else if (particleSchema != null && particleSchema.warnings.isNotEmpty()) {
                    Text(
                        particleSchema.warnings.joinToString("；"),
                        color = MaterialTheme.colorScheme.tertiary,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("取消") }
                    Button(enabled = valid, onClick = { onApply(text.trim()) }) { Text("应用") }
                }
            }
        }
    }
}


/**
 * 方块表：
 *  - JSON：{"0,64,0":{"block":"minecraft:chest","items":[{"slot":0,"id":"minecraft:diamond","count":3}]}}
 *  - 简写：0,64,0=chest | 0:minecraft:diamond x3,1:minecraft:stone
 */
private fun parseWorldBlocks(text: String): Map<String, GridConditionEvaluator.GridBlock> {
    val t = text.trim()
    if (t.startsWith("{")) {
        try {
            val root = JsonParser.parseString(t).asJsonObject
            val out = linkedMapOf<String, GridConditionEvaluator.GridBlock>()
            for ((pos, el) in root.entrySet()) {
                if (!el.isJsonObject) continue
                val o = el.asJsonObject
                val id = o.get("block")?.asString ?: o.get("id")?.asString ?: continue
                val items = linkedMapOf<Int, GridItem>()
                o.getAsJsonArray("items")?.forEach { itemEl ->
                    if (!itemEl.isJsonObject) return@forEach
                    val io = itemEl.asJsonObject
                    val iid = io.get("id")?.asString ?: return@forEach
                    val slot = io.get("slot")?.asInt ?: 0
                    val count = io.get("count")?.asInt ?: 1
                    val damage = io.get("damage")?.asInt
                    val comps = io.get("components")?.let { compEl ->
                        (SnbtLite.parseValue(compEl.toString()) as? SnbtLite.Value.Compound)?.map
                            ?: SnbtLite.parseCompoundLenient(compEl.toString())
                    } ?: emptyMap()
                    items[slot] = GridItem(normItemId(iid), count, damage, comps)
                }
                out[pos.trim()] = GridConditionEvaluator.GridBlock(id, items)
            }
            return out
        } catch (e: Exception) {
            // 落到简写解析
        }
    }
    return text.split(';', '\n').mapNotNull { entry ->
        val i = entry.indexOf('=')
        if (i <= 0) return@mapNotNull null
        val pos = entry.substring(0, i).trim()
        val rest = entry.substring(i + 1).trim()
        val parts = rest.split('|', limit = 2)
        val id = parts[0].trim()
        val items = if (parts.size == 2) parseSimpleBlockItems(parts[1]) else emptyMap()
        pos to GridConditionEvaluator.GridBlock(id, items)
    }.toMap()
}

private fun normItemId(id: String): String = if (id.contains(':')) id else "minecraft:$id"

private fun parseSimpleBlockItems(text: String): Map<Int, GridItem> =
    text.split(',', ';').mapNotNull { entry ->
        val m = Regex("^\\s*(\\d+)\\s*:\\s*([^\\s,;]+)\\s*(?:x\\s*(\\d+))?\\s*$").find(entry)
            ?: return@mapNotNull null
        // 槽位/数量可能超出 Int：忽略这一项，而不是让整个编辑器崩溃
        val slot = m.groupValues[1].toIntOrNull() ?: return@mapNotNull null
        val id = normItemId(m.groupValues[2])
        val count = m.groupValues[3].toIntOrNull() ?: 1
        slot to GridItem(id, count)
    }.toMap()

private fun parseStopwatches(text: String): Map<String, Double> =
    text.split(',', '，', ';', '\n').mapNotNull { entry ->
        val i = entry.indexOf('=')
        if (i <= 0) null
        else entry.substring(0, i).trim() to (entry.substring(i + 1).trim().toDoubleOrNull() ?: return@mapNotNull null)
    }.toMap()

private fun splitList(text: String): List<String> =
    text.split(',', '，', ';', '\n').map { it.trim() }.filter { it.isNotEmpty() }

@Composable
private fun WorldSettingsDialog(
    dimension: String,
    biome: String,
    loaded: Boolean,
    blocks: String,
    functions: String,
    stopwatches: String,
    dimensionStates: Map<String, GridDimensionState>,
    onChange: (String, String, Boolean, String, String, String, Map<String, GridDimensionState>) -> Unit,
    onDismiss: () -> Unit
) {
    var d by rememberSaveable { mutableStateOf(dimension) }
    var b by rememberSaveable { mutableStateOf(biome) }
    var l by rememberSaveable { mutableStateOf(loaded) }
    var bl by rememberSaveable { mutableStateOf(blocks) }
    var f by rememberSaveable { mutableStateOf(functions) }
    var st by rememberSaveable { mutableStateOf(stopwatches) }
    var states by rememberSaveable(stateSaver = DimensionStatesSaver) {
        mutableStateOf(dimensionStates)
    }
    var newDimension by rememberSaveable { mutableStateOf("") }

    fun existingKey(map: Map<String, GridDimensionState>, raw: String): String {
        val normalized = GridConditionEvaluator.GridWorld.normalizeDimension(raw)
        return map.keys.firstOrNull {
            GridConditionEvaluator.GridWorld.normalizeDimension(it) == normalized
        } ?: normalized
    }

    fun persistCurrent() {
        states = states + (existingKey(states, d) to GridDimensionState(b, l, bl, f, st))
    }

    fun switchTo(target: String) {
        persistCurrent()
        val key = existingKey(states, target)
        d = key
        val data = states[key] ?: GridDimensionState()
        b = data.biome
        l = data.loaded
        bl = data.blocks
        f = data.functions
        st = data.stopwatches
    }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(16.dp), tonalElevation = 6.dp) {
            Column(
                Modifier.padding(16.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("世界条件", style = MaterialTheme.typography.titleMedium)
                Text(
                    "方块/群系/loaded/函数/stopwatch 按维度分别保存；in 切换维度时使用对应数据。",
                    style = MaterialTheme.typography.labelSmall
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    (states.keys + d).distinct().forEach { dim ->
                        FilterChip(
                            selected = d == dim,
                            onClick = { if (d != dim) switchTo(dim) },
                            label = { Text(dim.substringAfterLast(':')) }
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        newDimension,
                        { newDimension = it },
                        label = { Text("新增维度 ID") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(6.dp))
                    OutlinedButton(
                        enabled = newDimension.isNotBlank(),
                        onClick = {
                            val target = newDimension.trim()
                            persistCurrent()
                            val normalized = GridConditionEvaluator.GridWorld.normalizeDimension(target)
                            val existing = states.keys.firstOrNull {
                                GridConditionEvaluator.GridWorld.normalizeDimension(it) == normalized
                            }
                            if (existing != null) {
                                switchTo(existing)
                            } else {
                                states = states + (normalized to GridDimensionState())
                                d = normalized
                                b = ""
                                l = true
                                bl = ""
                                f = ""
                                st = ""
                            }
                            newDimension = ""
                        }
                    ) { Text("添加") }
                }
                OutlinedTextField(d, { d = it }, label = { Text("维度 dimension") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(b, { b = it }, label = { Text("生物群系 biome（可空）") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(l, { l = it })
                    Text("区块已加载 loaded")
                }
                OutlinedTextField(
                    bl, { bl = it },
                    label = { Text("方块表：JSON（含 items）或 x,y,z=block | slot:item xN; …") },
                    minLines = 3, modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(f, { f = it },
                    label = { Text("返回 true 的函数（逗号分隔）") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(st, { st = it },
                    label = { Text("stopwatch：id=秒, …") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("取消") }
                    Button(onClick = {
                        onChange(
                            d, b, l, bl, f, st,
                            states + (existingKey(states, d) to GridDimensionState(b, l, bl, f, st))
                        )
                        onDismiss()
                    }) { Text("应用") }
                }
            }
        }
    }
}

@Composable
private fun EntityPickerDialog(
    customs: List<CustomEntity>,
    onDismiss: () -> Unit,
    onPickBuiltin: (EntityRegistry.Entity) -> Unit,
    onPickCustom: (CustomEntity) -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(16.dp), tonalElevation = 6.dp) {
            Column(Modifier.padding(12.dp)) {
                OutlinedTextField(
                    value = query, onValueChange = { query = it },
                    label = { Text("搜索实体（中文名 / id）") },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    if (customs.isNotEmpty()) {
                        item { Text("自定义", style = MaterialTheme.typography.labelMedium) }
                        items(customs, key = { "c_" + it.id }) { c ->
                            ListItem(
                                leadingContent = {
                                    SmallAvatar(c.builtinId ?: "minecraft:player", c.avatarPath)
                                },
                                headlineContent = {
                                    Text(c.displayName ?: c.officialId ?: c.id)
                                },
                                supportingContent = {
                                    Text("${c.builtinId ?: "minecraft:player"} · 自定义")
                                },
                                modifier = Modifier.clickable { onPickCustom(c) }
                            )
                        }
                    }
                    val filtered = EntityRegistry.ALL.filter {
                        query.isBlank() || it.zhName.contains(query, true) ||
                            it.id.contains(query, true)
                    }
                    item { Text("内置实体（${filtered.size}）", style = MaterialTheme.typography.labelMedium) }
                    items(filtered, key = { it.id }) { e ->
                        ListItem(
                            leadingContent = { SmallAvatar(e.id, null) },
                            headlineContent = { Text(e.zhName) },
                            supportingContent = { Text(e.id) },
                            modifier = Modifier.clickable { onPickBuiltin(e) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CustomEntityManagerDialog(
    customs: List<CustomEntity>,
    pickedAvatarPath: String? = null,
    onPickAvatar: () -> Unit = {},
    onAvatarConsumed: () -> Unit = {},
    onDismiss: () -> Unit,
    onChange: (List<CustomEntity>) -> Unit
) {
    var officialId by rememberSaveable { mutableStateOf("") }
    var displayName by rememberSaveable { mutableStateOf("") }
    var builtinId by rememberSaveable { mutableStateOf("minecraft:player") }
    var avatarPath by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(pickedAvatarPath) {
        if (!pickedAvatarPath.isNullOrBlank()) {
            avatarPath = pickedAvatarPath
            // 消费后清空，避免下一次新建条目自动带上上一次的头像
            onAvatarConsumed()
        }
    }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(16.dp), tonalElevation = 6.dp) {
            Column(
                Modifier.padding(16.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("自定义实体 / 玩家", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(officialId, { officialId = it },
                    label = { Text("正版 ID / 唯一标识（必填）") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                OutlinedTextField(displayName, { displayName = it },
                    label = { Text("显示名（中文键）") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                OutlinedTextField(builtinId, { builtinId = it },
                    label = { Text("外观实体 id（默认 minecraft:player）") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                OutlinedTextField(avatarPath, { avatarPath = it },
                    label = { Text("头像路径（可空）") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    trailingIcon = {
                        TextButton(onClick = onPickAvatar) { Text("选择图片") }
                    })
                if (avatarPath.isNotBlank()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SmallAvatar(builtinId.ifBlank { "minecraft:player" }, avatarPath)
                        Spacer(Modifier.width(8.dp))
                        Text(avatarPath, style = MaterialTheme.typography.labelSmall)
                    }
                }
                Button(
                    onClick = {
                        if (officialId.isNotBlank()) {
                            val c = CustomEntity(
                                id = officialId.trim(),
                                officialId = officialId.trim(),
                                displayName = displayName.ifBlank { null },
                                avatarPath = avatarPath.ifBlank { null },
                                builtinId = builtinId.ifBlank { "minecraft:player" }
                            )
                            onChange(customs.filterNot { it.id == c.id } + c)
                            officialId = ""
                            displayName = ""
                            avatarPath = ""
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("添加 / 更新") }

                if (customs.isNotEmpty()) {
                    Text("已有条目", style = MaterialTheme.typography.labelMedium)
                    customs.forEach { c ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "${c.displayName ?: c.officialId ?: c.id}  (${c.builtinId ?: "minecraft:player"})",
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { onChange(customs.filterNot { it.id == c.id }) }) {
                                Icon(Icons.Default.Delete, contentDescription = "删除")
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("关闭") }
                }
            }
        }
    }
}

