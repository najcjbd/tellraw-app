package com.tellraw.app.util

import android.content.Context
import com.tellraw.app.R
import com.tellraw.app.model.*
import com.tellraw.app.model.SnbtLite
import java.util.regex.Pattern
import kotlin.math.roundToInt

object SelectorConverter {
    
    // 控制是否使用JAVA/基岩混合模式
    // true: 当同时存在Java版和基岩版特有参数时，调用convertForMixedMode
    // false: 使用单向转换逻辑
    private var javaBedrockMixedModeEnabled = false
    
    // 控制是否使用混合模式合并逻辑
    // true: 使用源代码合并逻辑（取所有最小值的最小值和所有最大值的最大值）
    // false: 使用新的合并逻辑（选取差的绝对值最大的范围）
    private var useMixedModeMergeLogic = false
    
    /**
     * 设置是否启用JAVA/基岩混合模式
     * @param enabled true表示启用混合模式，false表示使用单向转换
     */
    fun setJavaBedrockMixedModeEnabled(enabled: Boolean) {
        javaBedrockMixedModeEnabled = enabled
    }
    
    /**
     * 设置是否使用混合模式合并逻辑
     * @param useMixedMode true: 使用源代码合并逻辑，false: 使用新的合并逻辑
     */
    fun setMergeLogicMode(useMixedMode: Boolean) {
        useMixedModeMergeLogic = useMixedMode
    }
    
    /**
     * 检测选择器是否同时包含Java版和基岩版特有参数
     */
    private fun hasBothJavaAndBedrockParams(selector: String): Boolean {
        if ('[' !in selector || ']' !in selector) {
            return false
        }
        
        val paramsPart = selector.substringAfter('[').substringBeforeLast(']')
        var javaCount = 0
        var bedrockCount = 0
        
        for (param in paramsPart.split(',')) {
            val trimmedParam = param.trim()
            if ('=' in trimmedParam) {
                val paramName = trimmedParam.split('=')[0].trim()
                if (paramName in JAVA_SPECIFIC_PARAMS) {
                    javaCount++
                } else if (paramName in BEDROCK_SPECIFIC_PARAMS) {
                    bedrockCount++
                }
            }
        }
        
        return javaCount > 0 && bedrockCount > 0
    }
    
    // Java版特有参数
    private val JAVA_SPECIFIC_PARAMS = listOf(
        "distance", "x_rotation", "y_rotation", "nbt", "team", "limit", "sort",
        "predicate", "advancements", "level", "gamemode", "attributes"
    )
    
    // 基岩版特有参数（注意：scores 参数在 Java 版和基岩版中都存在，但基岩版支持反选）
    private val BEDROCK_SPECIFIC_PARAMS = listOf(
        "r", "rm", "rx", "rxm", "ry", "rym", "hasitem", "family", "l", "lm",
        "m", "haspermission", "has_property", "c"
    )
    
    // 基岩版特有选择器变量
    private val BEDROCK_SPECIFIC_SELECTORS = listOf("@initiator", "@c", "@v", "@n")
    
    // 颜色代码映射表 - Java版到基岩版的对应关系
    private val JAVA_COLORS = mapOf(
        "black" to "§0",
        "dark_blue" to "§1", 
        "dark_green" to "§2",
        "dark_aqua" to "§3",
        "dark_red" to "§4",
        "dark_purple" to "§5",
        "gold" to "§6",
        "gray" to "§7",
        "dark_gray" to "§8",
        "blue" to "§9",
        "green" to "§a",
        "aqua" to "§b",
        "red" to "§c",
        "light_purple" to "§d",
        "yellow" to "§e",
        "white" to "§f"
    )
    
    // 基岩版特有颜色代码映射
    private val BEDROCK_COLORS = mapOf(
        "§g" to "§6",  // minecoin_gold -> gold
        "§h" to "§f",  // material_quartz -> white
        "§i" to "§7",  // material_iron -> gray
        "§j" to "§8",  // material_netherite -> dark_gray
        "§m" to "§4",  // material_redstone -> dark_red (特殊处理)
        "§n" to "§c",  // material_copper -> red (特殊处理)
        "§p" to "§6",  // material_gold -> gold
        "§q" to "§a",  // material_emerald -> green
        "§s" to "§b",  // material_diamond -> aqua
        "§t" to "§1",  // material_lapis -> dark_blue
        "§u" to "§d",  // material_amethyst -> light_purple
        "§v" to "§6",  // material_resin -> gold,
    )

    // 字符串资源的默认值映射（用于测试环境中资源不可用时）
    private val STRING_DEFAULTS = mapOf(
        R.string.bedrock_selector_converted to "基岩版选择器 %s 在Java版不支持，已转换为 %s",
        R.string.bedrock_scores_negation_removed to "基岩版scores反选参数%s在Java版不支持，已移除",
        R.string.java_sort_nearest_converted to "Java版sort=nearest已转换为基岩版c=%s",
        R.string.java_sort_furthest_converted to "Java版sort=furthest已转换为基岩版c=%s",
        R.string.java_sort_furthest_converted_all to "Java版sort=furthest已转换为基岩版c=-9999。注意：sort=furthest是按顺序从远到近的全部，c=-9999是按顺序从远到近的最近9999个实体",
        R.string.java_sort_arbitrary_not_supported to "Java版sort=arbitrary在基岩版不支持，已移除",
        R.string.java_sort_random_converted to "Java版%1\$s[sort=random]已转换为基岩版@r[c=%2\$s]",
        R.string.java_sort_random_to_c to "Java版sort=random在基岩版无法保留随机选择，已改为只保留数量限制 c=%s",
        R.string.java_sort_random_entities_converted to "Java版%1\$s[sort=random]已转换为基岩版@r[type=!player,c=%2\$s]（近似）。注意：① 实体数量超过 %2\$s 时结果不完整；② 该写法排除了玩家，而原 %1\$s 没排除",
        R.string.java_sort_not_supported to "Java版sort=%s在基岩版不支持，已移除",
        R.string.java_limit_converted to "Java版limit=%s已转换为基岩版c=%s",
        R.string.limit_description to "limit限制数量，c由近到远",
        R.string.bedrock_param_no_equivalent to "警告：基岩版%s参数在Java版无对应功能，已移除",
        R.string.bedrock_family_param_not_supported to "警告：基岩版%s参数在Java版无对应功能，已移除。建议用type参数指定实体类型",
        R.string.java_team_param_not_supported to "警告：Java版%s参数在基岩版不支持，已移除。基岩版无队伍系统",
        R.string.java_predicate_param_not_supported to "警告：Java版%s参数在基岩版不支持，已移除。基岩版无谓词系统",
        R.string.java_advancements_param_not_supported to "警告：Java版%s参数在基岩版不支持，已移除。基岩版无进度系统",
        R.string.java_param_not_supported to "警告：Java版%s参数在基岩版不支持，已移除",
        R.string.param_unparsable_removed to "警告：无法解析的参数 %s 已移除",
        R.string.bedrock_param_not_supported to "警告：基岩版%s参数在Java版不支持，已移除",
        R.string.at_n_converted_for_target_version to "目标版本 %s 没有 @n，已改写为 @e 的等效 limit/sort 写法",
        R.string.param_removed_for_target_version to "目标版本 %1\$s 不支持 %2\$s=，已移除（无等效写法）",
        R.string.bedrock_type_tag_not_supported to "基岩版不支持 type=#类型标签，已移除该条件",
        R.string.entity_id_converted to "实体 ID %1\$s 已按目标版本改写为 %2\$s",
        R.string.entity_id_no_single_target_form to "实体 ID %1\$s 无法用单一 %2\$s ID 表达，已移除该 type 条件",
        R.string.unknown_selector_param_removed to "未知的目标选择器参数 %s 已舍弃（无法确认目标版本是否支持）",
        R.string.nbt_tags_name_converted to "NBT 的 Tags/CustomName 已转换成基岩 tag=/name= 参数",
        R.string.nbt_keys_not_convertible_to_bedrock to "NBT 键 %s 无法转换成基岩选择器，已丢弃",
        R.string.java_distance_converted to "Java版distance=%s已转换为基岩版rm=%s,r=%s",
        R.string.java_distance_to_rm to "Java版distance=%s已转换为基岩版rm=%s",
        R.string.java_distance_to_r to "Java版distance=%s已转换为基岩版r=%s",
        R.string.java_distance_exact to "Java版distance=%s已转换为基岩版rm=%s,r=%s",
        R.string.java_x_rotation_converted to "Java版x_rotation=%s已转换为基岩版rxm=%s,rx=%s",
        R.string.java_x_rotation_to_rxm to "Java版x_rotation=%s已转换为基岩版rxm=%s",
        R.string.java_x_rotation_to_rx to "Java版x_rotation=%s已转换为基岩版rx=%s",
        R.string.java_x_rotation_exact to "Java版x_rotation=%s已转换为基岩版rxm=%s,rx=%s",
        R.string.java_y_rotation_converted to "Java版y_rotation=%s已转换为基岩版rym=%s,ry=%s",
        R.string.java_y_rotation_to_rym to "Java版y_rotation=%s已转换为基岩版rym=%s",
        R.string.java_y_rotation_to_ry to "Java版y_rotation=%s已转换为基岩版ry=%s",
        R.string.java_y_rotation_exact to "Java版y_rotation=%s已转换为基岩版rym=%s,ry=%s",
        R.string.java_level_converted to "Java版level=%s已转换为基岩版lm=%s,l=%s",
        R.string.java_level_to_lm to "Java版level=%s已转换为基岩版lm=%s",
        R.string.java_level_to_l to "Java版level=%s已转换为基岩版l=%s",
        R.string.java_level_exact to "Java版level=%s已转换为基岩版lm=%s,l=%s",
        R.string.java_negation_spectator_converted to "Java版反选旁观模式(gamemode=!)在基岩版不支持，已转换为反选生存模式",
        R.string.java_spectator_converted to "Java版旁观模式(gamemode=%s)在基岩版不支持，已转换为生存模式",
        R.string.java_gamemode_converted to "Java版gamemode=%1\$s已转换为基岩版m=%2\$s",
        R.string.bedrock_rm_r_converted to "基岩版rm=%1\$s,r=%2\$s已转换为Java版distance=%3\$s",
        R.string.bedrock_rm_converted to "基岩版rm=%1\$s已转换为Java版distance=%2\$s",
        R.string.bedrock_r_converted to "基岩版r=%1\$s已转换为Java版distance=%2\$s",
        R.string.java_distance_to_bedrock to "Java版distance=%s已转换为基岩版%s",
        R.string.bedrock_rotation_converted to "基岩版%s=%s,%s=%s已转换为Java版%s=%s",
        R.string.bedrock_rotation_min_converted to "基岩版%s=%s已转换为Java版%s=%s",
        R.string.bedrock_rotation_max_converted to "基岩版%s=%s已转换为Java版%s=%s",
        R.string.java_rotation_converted to "Java版%s=%s已转换为基岩版%s=%s,%s=%s",
        R.string.java_rotation_to_min to "Java版%s=%s已转换为基岩版%s=%s",
        R.string.java_rotation_to_max to "Java版%s=%s已转换为基岩版%s=%s",
        R.string.bedrock_lm_l_converted to "基岩版lm=%s,l=%s已转换为Java版level=%s",
        R.string.bedrock_lm_converted to "基岩版lm=%s已转换为Java版level=%s",
        R.string.bedrock_l_converted to "基岩版l=%s已转换为Java版level=%s",
        R.string.java_level_to_bedrock to "Java版level=%s已转换为基岩版%s",
        R.string.bedrock_negation_default_converted to "基岩版反选默认模式(m=!)在Java版不支持，已转换为反选生存模式",
        R.string.bedrock_default_converted to "基岩版默认模式(m=%s)在Java版不支持，已转换为生存模式",
        R.string.java_level_in_scores_converted to "Java版level=%s已转换为基岩版lm=%s,l=%s",
        R.string.bedrock_c_negative_converted to "基岩版c=%s已转换为Java版limit=%s,sort=furthest",
        R.string.bedrock_c_converted to "基岩版c=%1\$s已转换为Java版limit=%2\$s,sort=nearest",
        R.string.java_nbt_param_not_supported to "警告：Java版nbt参数在基岩版不支持，已尝试转换为hasitem，失败则移除",
        R.string.hasitem_converted to "hasitem已转换为nbt格式，可能无法完全保留原意",
        R.string.hasitem_conversion_failed to "hasitem转换失败，保留原参数",
        R.string.nbt_converted to "nbt已转换为hasitem格式，可能无法完全保留原意",
        R.string.hasitem_location_not_supported to "警告：基岩版location=%s在Java版无对应功能，已移除",
        R.string.hasitem_quantity_min_only to "注意：quantity=%s.. 已转换为 %s",
        R.string.hasitem_quantity_max_only to "注意：quantity=..%s 已转换为 %s",
        R.string.hasitem_quantity_range to "注意：quantity=%1\$s..%2\$s 已转换为 %3\$s（中间值）",
        R.string.hasitem_quantity_negation_not_supported to "警告：quantity反选（!）在Java版不支持，已移除",
        R.string.hasitem_slot_min_only to "注意：slot=%s.. 已转换为 %s",
        R.string.hasitem_slot_max_only to "注意：slot=..%s 已转换为 %s",
        R.string.hasitem_slot_range to "注意：slot=%1\$s..%2\$s 已转换为 %3\$s（中间值）",
        R.string.hasitem_slot_negation_not_supported to "警告：slot反选（!）在Java版不支持，已移除",
        R.string.equipment_mainhand_ambiguous to "目标选择器无法确定会选到玩家还是非玩家：玩家主手要写 {SelectedItem:{...}}、非玩家主手要写 {equipment:{mainhand:{...}}}。这里按玩家（SelectedItem）处理，请自行核对",
        R.string.equipment_nbt_needs_1_21_5 to "版本策略 1.20.5–1.21.4：Java 的 nbt={equipment:…} 谓词要 1.21.5 才生效；在 1.20.5–1.21.4 上它会静默不匹配（永不命中）。请改用 execute if items entity <目标> <槽位> <物品>",
        // TextFormatter 中使用的资源
        R.string.java_font_bedrock_color to "Java版用字体，基岩版用颜色代码",
        R.string.both_color_mode to "两版都用颜色代码",
        R.string.command_must_start_with_tellraw to "命令必须以 'tellraw ' 开头",
        R.string.command_format_incorrect to "格式错误，应为: tellraw <选择器> <消息>",
        R.string.selector_must_start_with_at to "选择器必须以 @ 开头",
        R.string.selector_invalid to "选择器无效，必须是 @a、@p、@r、@e 或 @s",
        R.string.message_json_invalid to "消息JSON格式无效",
        R.string.message_json_invalid_with_error to "消息JSON格式无效: %s",
        R.string.java_bedrock_mixed_mode_active to "JAVA/基岩混合模式开启：找到两版特有参数，自动转换"
    )

    /**
     * 安全地获取字符串资源
     * 如果资源不可用（例如在测试环境中），返回默认值
     */
    private fun getStringSafely(context: Context, resId: Int, vararg formatArgs: Any): String {
        return try {
            context.getString(resId, *formatArgs)
        } catch (e: Exception) {
            // 资源不可用时，使用默认值
            val defaultTemplate = STRING_DEFAULTS[resId] ?: "警告：资源ID $resId 不可用"
            return try {
                String.format(defaultTemplate, *formatArgs)
            } catch (e: Exception) {
                // 格式化失败时返回原始模板
                defaultTemplate
            }
        }
    }

    /**
     * 检测 scores 参数中是否有反选
     * 例如：[scores={m=!5}] 包含反选，返回 true
     */
    private fun hasScoresNegation(paramsPart: String): Boolean {
        val scoresPattern = "scores=\\{([^}]*)\\}".toRegex()
        val scoresMatch = scoresPattern.find(paramsPart)
        if (scoresMatch != null) {
            val scoresContent = scoresMatch.groupValues[1]
            // 检查是否有反选模式（!= 或 ! 在值部分）
            val negationPattern = "\\w+\\s*=\\s*!".toRegex()
            return negationPattern.containsMatchIn(scoresContent)
        }
        return false
    }
    
    /**
     * 检测目标选择器是Java版还是基岩版
     */
    fun detectSelectorType(selector: String): SelectorType {
        val selectorVar = selector.split('[')[0]
        
        // 检查基岩版特有选择器变量
        if (selectorVar in BEDROCK_SPECIFIC_SELECTORS) {
            return SelectorType.BEDROCK
        }
        
        if ('[' in selector && ']' in selector) {
            val paramsPart = selector.substringAfter('[').substringBeforeLast(']')
            // 用括号/引号感知的拆分：nbt={...} 内部的逗号不能当作选择器参数
            val params = ExecCondSupport.splitTopLevel(paramsPart, ',').map { it.trim() }
            
            var javaCount = 0
            var bedrockCount = 0
            
            // 检查是否有 scores 反选
            val hasScoresNegation = hasScoresNegation(paramsPart)
            if (hasScoresNegation) {
                bedrockCount++
            }
            
            for (param in params) {
                if ('=' in param) {
                    val paramName = param.split('=')[0].trim()
                    if (paramName in JAVA_SPECIFIC_PARAMS) {
                        javaCount++
                    } else if (paramName in BEDROCK_SPECIFIC_PARAMS) {
                        bedrockCount++
                    }
                }
            }
            
            return when {
                javaCount > bedrockCount -> SelectorType.JAVA
                bedrockCount > javaCount -> SelectorType.BEDROCK
                else -> {
                    // 当Java参数和基岩参数数量相等时，尝试使用其他启发式方法
                    // 如果参数完全相等或只有通用参数，使用更细致的判断
                    if (javaCount == 0 && bedrockCount == 0 && '[' in selector && ']' in selector) {
                        // 只有通用参数，返回UNIVERSAL
                        SelectorType.UNIVERSAL
                    } else if (hasScoresNegation) {
                        // 如果有 scores 反选，识别为基岩版
                        SelectorType.BEDROCK
                    } else {
                        // 默认返回bedrock
                        SelectorType.BEDROCK
                    }
                }
            }
        }
        
        return SelectorType.UNIVERSAL // 默认返回通用版
    }
    
    /**
     * 将基岩版选择器转换为Java版
     */
    fun convertBedrockToJava(selector: String, context: android.content.Context): SelectorConversionResult {
        val reminders = mutableListOf<String>()
        
        // 基岩版特有选择器变量到 Java 的近似映射
        // （@c=教育版自己的智能体，@v=教育版全部智能体，@initiator=NPC 交互玩家；Java 不存在对应概念）
        val selectorMapping = mapOf(
            "@initiator" to "@p",
            "@c" to "@p",
            "@v" to "@a"
        )
        
        val selectorVar = selector.split('[')[0]
        val paramsPart = if ('[' in selector && ']' in selector) {
            selector.substringAfter('[').substringBeforeLast(']')
        } else ""
        
        var newSelector = selector
        var wasConverted = false
        
        // @n（最近实体）：Java 用 @e[limit=1,sort=nearest] 等效（@n 本身要 Java 1.21+/基岩 1.21.100+）
        if (selectorVar == "@n") {
            val p0 = paramsPart
            val hasLimit = Regex("(^|,)limit=").containsMatchIn(p0)
            val hasSort = Regex("(^|,)sort=").containsMatchIn(p0)
            val extra = mutableListOf<String>()
            if (!hasLimit) extra.add("limit=1")
            if (!hasSort) extra.add("sort=nearest")
            val body = (if (p0.isEmpty()) "" else "$p0,") + extra.joinToString(",")
            newSelector = if (body.isEmpty()) "@e" else "@e[$body]"
            reminders.add(
                "基岩 \"@n\"（最近实体）已转换为 Java 等效写法 " +
                    "@e[limit=1,sort=nearest]（兼容所有 Java 版本；@n 本身仅 Java 1.21+/基岩 1.21.100+ 才有）"
            )
            wasConverted = true
        } else if (selectorVar in selectorMapping) {
            val mapped = selectorMapping[selectorVar]!!
            newSelector = mapped + if (paramsPart.isNotEmpty()) "[$paramsPart]" else ""
            reminders.add(getStringSafely(context, R.string.bedrock_selector_converted, selectorVar, mapped))
            reminders.add(
                "注意：基岩/教育版选择器 $selectorVar 在 Java 没有等价概念（智能体/NPC 交互玩家），" +
                    "已按 $mapped 近似，实际选中目标可能不同"
            )
            wasConverted = true
        }
        
        // 转换参数
        val (convertedSelector, removedParams, paramReminders) = filterSelectorParameters(newSelector, SelectorType.JAVA, context)
        reminders.addAll(paramReminders)
        
        // 返回转换后的选择器
        var javaSelector = convertedSelector

        // 如果参数发生了变化，也认为发生了转换
        if (javaSelector != newSelector) {
            wasConverted = true
        }
        
        // 检测是否需要使用JAVA/基岩混合模式
        var bedrockSelector = selector  // 初始化bedrockSelector为原始选择器
        if (javaBedrockMixedModeEnabled && hasBothJavaAndBedrockParams(selector)) {
            // 使用混合模式转换
            val (javaMixedOutput, bedrockMixedOutput) = convertForMixedMode(selector, context, reminders)
            javaSelector = javaMixedOutput
            bedrockSelector = bedrockMixedOutput  // 更新bedrockSelector
            wasConverted = true
        }

        return SelectorConversionResult(
            javaSelector = javaSelector,
            bedrockSelector = bedrockSelector,
            javaReminders = reminders,
            bedrockReminders = emptyList(),
            wasConverted = wasConverted
        )
    }
    
    /**
     * 将Java版选择器转换为基岩版
     */
    fun convertJavaToBedrock(selector: String, context: Context): SelectorConversionResult {
        val reminders = mutableListOf<String>()
        
        // 转换参数
        val (convertedSelector, removedParams, paramReminders) = filterSelectorParameters(selector, SelectorType.BEDROCK, context)
        reminders.addAll(paramReminders)

        // 返回转换后的选择器
        var bedrockSelector = convertedSelector

        // 如果参数发生了变化，也认为发生了转换
        var wasConverted = bedrockSelector != selector || removedParams.isNotEmpty()
        
        // 检测是否需要使用JAVA/基岩混合模式
        var javaSelector = selector  // 初始化javaSelector为原始选择器
        if (javaBedrockMixedModeEnabled && hasBothJavaAndBedrockParams(selector)) {
            // 使用混合模式转换
            val (javaMixedOutput, bedrockMixedOutput) = convertForMixedMode(selector, context, reminders)
            javaSelector = javaMixedOutput  // 更新javaSelector
            bedrockSelector = bedrockMixedOutput
            wasConverted = true
        }

        return SelectorConversionResult(
            javaSelector = javaSelector,
            bedrockSelector = bedrockSelector,
            javaReminders = emptyList(),
            bedrockReminders = reminders,
            wasConverted = wasConverted
        )
    }
    
    /**
     * 转换选择器参数格式
     */
    private fun convertSelectorParameters(selector: String): Pair<String, List<String>> {
        val reminders = mutableListOf<String>()

        if ('[' !in selector || ']' !in selector) {
            return selector to reminders
        }

        val selectorVar = selector.split('[')[0]
        var paramsPart = selector.substringAfter('[').substringBeforeLast(']')

        // 去除不必要的空格
        paramsPart = removeUnnecessarySpaces(paramsPart)

        return selectorVar + "[" + paramsPart + "]" to reminders
    }
    
    /**
     * 根据目标版本过滤选择器参数，对于可转换的参数进行转换，
     * 只有完全不支持的参数才被剔除
     * 与Python版本的filter_selector_parameters函数逻辑一致
     * 返回: Triple<完整的选择器字符串(包括变量和参数), 移除的参数列表, 转换提醒>
     */
    /** 目标版本的展示名（用于提醒文案），例如 `Java版 1.20.4`。 */
    private fun describeVersion(context: Context, v: VersionSpec): String {
        val platform = getStringSafely(
            context,
            if (v.edition == VersionSpec.Edition.JAVA) R.string.selector_type_java
            else R.string.selector_type_bedrock
        )
        return "$platform ${v.parts.joinToString(".")}"
    }

    fun filterSelectorParameters(
        selector: String,
        targetVersion: SelectorType,
        context: android.content.Context,
        nbtSyntax: com.tellraw.app.util.VersionDiff.NbtSyntax = com.tellraw.app.util.VersionDiff.NbtSyntax.MODERN,
        target: VersionSpec? = null,
        entityKindOverride: SelectorEntityKind.Kind? = null
    ): Triple<String, List<String>, List<String>> {
        val conversionReminders = mutableListOf<String>()

        // 具体版本只约束"它所属的那个平台"：Java 目标不影响基岩输出，反之亦然。
        val versionTarget = target
            ?.takeIf { it != VersionSpec.LATEST }
            ?.takeIf {
                (targetVersion == SelectorType.JAVA && it.edition == VersionSpec.Edition.JAVA) ||
                    (targetVersion == SelectorType.BEDROCK && it.edition == VersionSpec.Edition.BEDROCK)
            }

        val legacyJavaSelector = targetVersion == SelectorType.JAVA &&
            isLegacyJavaSelectorTarget(versionTarget)
        // @n 在旧版本不存在 -> 改写成等效选择器（保留用户已写的参数）。
        var effectiveSelector = selector
        if (versionTarget != null &&
            selector.substringBefore('[') == "@n" &&
            !FeatureGate.isAvailable(FeatureGate.Feature.AT_N, versionTarget)
        ) {
            val oldParams = if ('[' in selector && ']' in selector) {
                selector.substringAfter('[').substringBeforeLast(']')
            } else ""
            if (legacyJavaSelector) {
                // Java 1.8–1.12 没有 limit/sort，但有旧 c；@e[c=1] 近似最近 1 个实体。
                val extras = mutableListOf<String>()
                if (!Regex("(^|,)c=").containsMatchIn(oldParams)) extras.add("c=1")
                val body = (if (oldParams.isEmpty()) "" else "$oldParams,") + extras.joinToString(",")
                effectiveSelector = if (body.isEmpty()) "@e" else "@e[$body]"
                conversionReminders.add(
                    "目标版本 ${describeVersion(context, versionTarget)} 不支持 @n（也没有 limit/sort）；" +
                        "已改写为 @e[c=1] 近似最近一个实体，旧版 c 的排序语义请自行核对"
                )
            } else {
                val extras = mutableListOf<String>()
                if (!Regex("(^|,)limit=").containsMatchIn(oldParams)) extras.add("limit=1")
                if (!Regex("(^|,)sort=").containsMatchIn(oldParams)) extras.add("sort=nearest")
                val body = (if (oldParams.isEmpty()) "" else "$oldParams,") + extras.joinToString(",")
                effectiveSelector = if (body.isEmpty()) "@e" else "@e[$body]"
                conversionReminders.add(
                    getStringSafely(context, R.string.at_n_converted_for_target_version, describeVersion(context, versionTarget))
                )
            }
        }

        // Java版特有参数（完全不支持，无法转换）
        val javaSpecificParams = listOf(
            "predicate", "advancements", "team", "attributes"
        )

        // 基岩版特有参数（完全不支持，无法转换）
        val bedrockSpecificParams = listOf(
            "haspermission", "has_property", "family"
        )

        // 已知参数全集（两版合计）。不在表里的参数无法确认目标版本是否支持 -> 舍弃 + 提醒。
        val knownParams = setOf(
            "x", "y", "z", "dx", "dy", "dz", "distance", "type", "name", "tag",
            "scores", "limit", "sort", "team", "predicate", "advancements", "nbt",
            "level", "gamemode", "x_rotation", "y_rotation", "attributes",
            "family", "hasitem", "haspermission", "has_property",
            "r", "rm", "rx", "rxm", "ry", "rym", "l", "lm", "m", "c"
        )

        // 如果没有参数部分，直接返回
        if ('[' !in effectiveSelector || ']' !in effectiveSelector) {
            return Triple(effectiveSelector, emptyList(), conversionReminders)
        }

        // 提取参数部分
        var selectorVar = effectiveSelector.split('[')[0]
        var paramsPart = effectiveSelector.substringAfter('[').substringBeforeLast(']')

        // 注意：scores 参数内部的记分项不应该被当作选择器参数处理
        // 例如：[scores={level=6}] 中的 level 是记分项名字，不是经验等级参数
        // 只有独立的 level 参数（不在 scores 内部）才需要转换
        // 因此这里不需要处理 scores 参数内部的 level

        // 没有等号的裸片段（例如 @a[tag=a,b] 里的 b）会被 mergeDuplicateParameters 静默丢掉，
        // 而丢掉会改变命令的含义（@a[tag=a,b] -> @a[tag=a]），所以必须告知玩家
        val unparsableParams = mutableListOf<String>()
        for (token in splitParamsTopLevel(paramsPart)) {
            if (token.isNotBlank() && '=' !in token) {
                unparsableParams.add(token)
                conversionReminders.add(getStringSafely(context, R.string.param_unparsable_removed, token))
            }
        }

        // 第一次参数合并：在参数转换之前合并输入的重复参数
        // 这样可以减少需要转换的参数数量
        // 例如：x=8,x=9.5 合并为 x=9.5，后续只需要转换一次
        val mergedParamsPart = mergeDuplicateParameters(paramsPart)
        paramsPart = mergedParamsPart

        // 双版本实体 ID：两版写法都识别；按目标版本改写成该版本认可的 ID。
        // 同一条输入里同时出现同一实体的两版 ID -> 提醒（多半是写重了/混用了两版语法）。
        EntityIdAliases.detectMixedEditionIds(effectiveSelector)?.let { conversionReminders.add(it) }
        paramsPart = convertEntityTypeIds(
            paramsPart, targetVersion, context, conversionReminders, versionTarget
        )

        // 处理 scores 参数的反选（基岩版特有功能）
        // 注意：必须在 mergeDuplicateParameters 之后处理，因为mergeDuplicateParameters可能改变了参数格式
        if (targetVersion == SelectorType.JAVA && "scores=" in paramsPart) {
            // 查找所有scores参数并检查是否包含反选
            val scoresPattern = "scores=\\{".toRegex()
            val scoresToProcess = mutableListOf<Pair<Int, String>>()  // (startIndex, "scores={...}")

            var match = scoresPattern.find(paramsPart)
            while (match != null) {
                val startIndex = match.range.first
                // 提取完整的scores内容
                val scoresContent = extractBraceContent(paramsPart.substring(startIndex + 7))
                if (scoresContent != null) {
                    val fullMatch = "scores=" + scoresContent
                    scoresToProcess.add(Pair(startIndex, fullMatch))
                }
                match = scoresPattern.find(paramsPart, startIndex + 1)
            }

            // 处理每个scores参数
            val scoreNegPattern = "\\w+\\s*=\\s*!".toRegex()
            for ((_, fullMatch) in scoresToProcess) {
                val scoresContent = fullMatch.substring(8, fullMatch.length - 1)  // 去掉 "scores={" 和 "}"

                // 反选（`k=!v`）在 Java 选择器里写不出（它的语义是"存在 ∧ ≠x"，需要 execute）。
                // 尽力而为：**保留正向项、只去掉反选项**（原实现把整个 scores 删掉，连正向约束一起丢了）。
                val entries = ExecCondSupport.splitTopLevel(scoresContent, ',')
                val negated = entries.filter { scoreNegPattern.containsMatchIn(it) }
                if (negated.isEmpty()) continue  // 没有反选 -> 原样保留

                val keptEntries = entries.filterNot { scoreNegPattern.containsMatchIn(it) }
                conversionReminders.add(
                    getStringSafely(context, R.string.bedrock_scores_negation_removed, negated.joinToString(","))
                )
                val index = paramsPart.indexOf(fullMatch)
                if (index < 0) continue
                if (keptEntries.isEmpty()) {
                    // 整条 scores 都是反选 -> 连同相邻逗号一起删掉
                    val replacement = when {
                        index > 0 && paramsPart[index - 1] == ',' ->
                            paramsPart.substring(0, index - 1) + paramsPart.substring(index + fullMatch.length)
                        index + fullMatch.length < paramsPart.length && paramsPart[index + fullMatch.length] == ',' ->
                            paramsPart.substring(0, index) + paramsPart.substring(index + fullMatch.length + 1)
                        else ->
                            paramsPart.substring(0, index) + paramsPart.substring(index + fullMatch.length)
                    }
                    paramsPart = replacement
                } else {
                    paramsPart = paramsPart.substring(0, index) +
                        "scores={${keptEntries.joinToString(",")}}" +
                        paramsPart.substring(index + fullMatch.length)
                }
            }

            // 清理可能的双逗号和空括号
            while (",," in paramsPart) {
                paramsPart = paramsPart.replace(",,", ",")
            }
            paramsPart = paramsPart.replace(",\\]".toRegex(), "]")
            paramsPart = paramsPart.replace("\\[,".toRegex(), "[")
        }

        // 处理hasitem到nbt的转换（基岩版到Java版）
        if (targetVersion == SelectorType.JAVA && "hasitem=" in paramsPart) {
            val legacy = nbtSyntax == com.tellraw.app.util.VersionDiff.NbtSyntax.LEGACY
            // 主手写法取决于目标是玩家还是非玩家（玩家 SelectedItem / 非玩家 equipment.mainhand）
            val entityKind = entityKindOverride ?: SelectorEntityKind.analyze(effectiveSelector)
            val (converted, hasitemToNbtReminders) = convertHasitemToNbt(paramsPart, context, legacy, entityKind)
            paramsPart = converted
            conversionReminders.addAll(hasitemToNbtReminders)
        }

        // 1.20.5–1.21.4：nbt={equipment:…} 谓词永不匹配（1.21.5 才生效，实测）-> 绝不能静默。
        // 兜住两种情况：(a) 仍走到选择器发射器的 armor/副手 hasitem；(b) Java 输入本来就带该谓词的透传。
        if (targetVersion == SelectorType.JAVA &&
            nbtSyntax == com.tellraw.app.util.VersionDiff.NbtSyntax.MODERN_PRE_1_21_5 &&
            "nbt={equipment:" in paramsPart
        ) {
            conversionReminders.add(getStringSafely(context, R.string.equipment_nbt_needs_1_21_5))
        }

        // 处理nbt到hasitem的转换（Java版到基岩版）
        if (targetVersion == SelectorType.BEDROCK && "nbt=" in paramsPart) {
            val (converted, nbtToHasitemReminders) = convertNbtToHasitem(paramsPart, context)
            paramsPart = converted
            conversionReminders.addAll(nbtToHasitemReminders)
        }
        
        // 先提取并保存scores参数，避免scores内部的参数名被误处理（Java到基岩版转换）
        val scoresMatches = mutableListOf<Pair<String, String>>()  // (placeholder, original)

        // 根据目标版本进行参数转换
        if (targetVersion == SelectorType.JAVA) {
            if (legacyJavaSelector) {
                // Java 1.8–1.12 使用旧选择器参数（r/rm、rx/ry、m、l/lm、c），不能用 1.13+ 的
                // distance/x_rotation/level/gamemode/limit/sort。这里做反向转换与不支持项移除。
                paramsPart = convertLegacyJavaSelectorParams(
                    paramsPart, versionTarget, conversionReminders, context
                )
            } else {
                // 基岩版到Java版的参数转换
                paramsPart = convertR_RmToDistance(paramsPart, conversionReminders, context)
                paramsPart = convertRotationParameter(paramsPart, "x_rotation", "rxm", "rx", conversionReminders, context, toJava = true)
                paramsPart = convertRotationParameter(paramsPart, "y_rotation", "rym", "ry", conversionReminders, context, toJava = true)
                paramsPart = convertL_LmToLevel(paramsPart, conversionReminders, context)
                paramsPart = convertMToGamemode(paramsPart, conversionReminders, context)
                paramsPart = convertCToLimitSort(paramsPart, conversionReminders, context, selectorVar)
            }
        } else if (targetVersion == SelectorType.BEDROCK) {
            // Java版到基岩版的参数转换
            paramsPart = convertDistanceParameters(paramsPart, conversionReminders, context)
            paramsPart = convertRotationParameters(paramsPart, conversionReminders, context)
            paramsPart = convertLevelParameters(paramsPart, conversionReminders, context)

            // 处理gamemode到m的转换（Java版到基岩版）
            paramsPart = convertGamemodeToM(paramsPart, conversionReminders, context)

            // 提取scores参数到占位符，避免sort/limit转换时误匹配scores内部的参数名
            // 使用智能提取方法，正确处理嵌套的花括号
            paramsPart = extractComplexParameters(paramsPart, "scores", scoresMatches)

            // 处理sort参数和limit参数的联合转换（Java版到基岩版）
            // 根据sort.txt的要求:
            // 1. sort=arbitrary直接删除(当大选择器为@a或@e时),否则提醒用户
            // 2. sort=furthest没有limit时转c=-9999并提醒,有limit时转c=-limit值
            // 3. c=-x转换成limit=x,sort=furthest(c=-9999也转为limit=9999,sort=furthest)
            // 4. limit=数字没有sort时转c=数字并提醒
            // 5. limit=数字,sort=random时,@a或@r转@r[c=数字],否则只保留c=数字并提醒
            // 6. 只有sort=random没有limit时,@a或@r转@r[c=9999],否则删除sort=random并提醒

            val sortPattern = "(?<!__SCORES_)(^|,)sort=([^,\\]]+)".toRegex()
            val limitPattern = "(?<!__SCORES_)(^|,)limit=([+-]?\\d+)".toRegex()

            // 先查找sort和limit参数
            val sortMatch = sortPattern.find(paramsPart)
            val limitMatch = limitPattern.find(paramsPart)
            val sortValue: String? = sortMatch?.groupValues?.get(2)
            val limitValue: String? = limitMatch?.groupValues?.get(2)

            // 处理sort和limit参数
            if (sortValue != null) {
                when (sortValue) {
                    "furthest" -> {
                        // 当limit=数字,sort=furthest时，基岩版转换为c=-数字
                        // 当只有sort=furthest，没有limit时，基岩版转换为c=-9999
                        val cValue = if (limitValue != null) "-$limitValue" else "-9999"
                        paramsPart = paramsPart.replace(sortPattern) { match ->
                            val prefix = match.groupValues[1]  // 前缀 (^或,)
                            "$prefix"
                        }
                        if (limitValue != null) {
                            paramsPart = paramsPart.replace(limitPattern) { match ->
                                val prefix = match.groupValues[1]  // 前缀 (^或,)
                                "$prefix"
                            }
                        }
                        // 添加c参数
                        if (Regex("c=[+-]?\\d+").containsMatchIn(paramsPart)) {
                            paramsPart = paramsPart.replace(Regex("c=[+-]?\\d+"), "c=$cValue")
                        } else {
                            paramsPart = if (paramsPart.endsWith("[")) {
                                paramsPart.dropLast(1) + "c=$cValue]"
                            } else if (paramsPart.endsWith("]")) {
                                paramsPart.dropLast(1) + ",c=$cValue]"
                            } else {
                                if (paramsPart.isEmpty()) "c=$cValue" else "$paramsPart,c=$cValue"
                            }
                        }
                        // 只有"无 limit -> c=-9999"才提醒（那是近似：只取最近/最远 9999 个）；
                        // 有 limit 时 c=-limit 是精确对应，不提醒。
                        if (cValue == "-9999") {
                            conversionReminders.add(getStringSafely(context, R.string.java_sort_furthest_converted_all))
                        }
                    }
                    "arbitrary" -> {
                        paramsPart = paramsPart.replace(sortPattern) { match ->
                            val prefix = match.groupValues[1]  // 前缀 (^或,)
                            "$prefix"
                        }
                        // sort=arbitrary 基岩版无对应；删掉 sort 后，剩下的 limit 继续走"limit→c"规则
                        // （不能留下非法 `limit=`，也不该连数量一起丢）
                        if (limitValue != null) {
                            paramsPart = paramsPart.replace(limitPattern) { match ->
                                val prefix = match.groupValues[1]  // 前缀 (^或,)
                                "$prefix"
                            }
                            paramsPart = appendCParam(paramsPart, limitValue)
                            conversionReminders.add(getStringSafely(context, R.string.java_limit_converted, limitValue, limitValue))
                            conversionReminders.add(getStringSafely(context, R.string.limit_description))
                        }
                        // 当大选择器为 @a 或 @e 时，直接删除（不提醒）
                        // 当为其他大选择器时，删除并提醒用户
                        if (selectorVar != "@a" && selectorVar != "@e") {
                            conversionReminders.add(getStringSafely(context, R.string.java_sort_arbitrary_not_supported))
                        }
                    }
                    "random" -> {
                        // 中心思想：基岩版没有 sort，只能"尽力还原 + 提醒"。
                        //   c=n 是"最近 n 个"、c=-n 是"最远 n 个"；只有 @r 的 c=n 才是"随机 n 个"。
                        //   @a / @r -> @r[c=9999]（有 limit=N 时 c=N）
                        //   @e / @n -> @r[type=!player,c=(limit?:114514)] + 提醒（数量可能>c、且排除了玩家）
                        //   @p      -> @r[c=(limit?:1)] + 提醒
                        //   其他    -> 保留原选择器：有 limit 就 [c=N]+提醒，没有 limit 就只删 sort+提醒
                        val sourceSelectorForRandom = selectorVar
                        val keepOriginal = selectorVar != "@a" && selectorVar != "@r" &&
                            selectorVar != "@e" && selectorVar != "@n" && selectorVar != "@p"
                        // 先删掉 sort（两种情况都要删）
                        paramsPart = paramsPart.replace(sortPattern) { match ->
                            val prefix = match.groupValues[1]  // 前缀 (^或,)
                            "$prefix"
                        }
                        if (keepOriginal) {
                            if (limitValue != null) {
                                paramsPart = paramsPart.replace(limitPattern) { match ->
                                    val prefix = match.groupValues[1]  // 前缀 (^或,)
                                    "$prefix"
                                }
                                paramsPart = appendCParam(paramsPart, limitValue)
                                conversionReminders.add(getStringSafely(context, R.string.java_sort_random_to_c, limitValue))
                            } else {
                                conversionReminders.add(getStringSafely(context, R.string.java_sort_not_supported, sortValue))
                            }
                        } else {
                            val cValue = when (selectorVar) {
                                "@a", "@r" -> limitValue ?: "9999"
                                "@e", "@n" -> limitValue ?: "114514"
                                else -> limitValue ?: "1"   // @p
                            }
                            if (limitValue != null) {
                                paramsPart = paramsPart.replace(limitPattern) { match ->
                                    val prefix = match.groupValues[1]  // 前缀 (^或,)
                                    "$prefix"
                                }
                            }
                            paramsPart = appendCParam(paramsPart, cValue)
                            if (selectorVar == "@e" || selectorVar == "@n") {
                                // 基岩版没有"全部实体随机"：@r + type=!player 近似（排除玩家 + 数量上界）
                                if (!Regex("(^|,)type=").containsMatchIn(paramsPart)) {
                                    paramsPart = "type=!player,$paramsPart"
                                }
                                selectorVar = "@r"
                                conversionReminders.add(getStringSafely(context, R.string.java_sort_random_entities_converted, sourceSelectorForRandom, cValue))
                            } else {
                                // @a/@r/@p
                                selectorVar = "@r"
                                conversionReminders.add(getStringSafely(context, R.string.java_sort_random_converted, sourceSelectorForRandom, cValue))
                            }
                        }
                    }
                    "nearest" -> {
                        if (limitValue != null) {
                            // 有limit：sort=nearest 是 Java 的默认排序，直接由 c 表达
                            paramsPart = paramsPart.replace(sortPattern) { match ->
                                val prefix = match.groupValues[1]  // 前缀 (^或,)
                                "$prefix"
                            }
                            paramsPart = paramsPart.replace(limitPattern) { match ->
                                val prefix = match.groupValues[1]  // 前缀 (^或,)
                                "$prefix" + "c=$limitValue"
                            }
                            conversionReminders.add(getStringSafely(context, R.string.java_sort_nearest_converted, limitValue))
                        } else {
                            // 没有limit：基岩版表达不了"最近优先的全部" -> 只删 sort + 提醒
                            // （不再自创 @a→@p[c=114514]：那会把"群发"变成"只发最近一个"，语义变了）
                            paramsPart = paramsPart.replace(sortPattern) { match ->
                                val prefix = match.groupValues[1]  // 前缀 (^或,)
                                "$prefix"
                            }
                            conversionReminders.add(getStringSafely(context, R.string.java_sort_not_supported, sortValue))
                        }
                    }
                    else -> {
                        paramsPart = paramsPart.replace(sortPattern) { match ->
                            val prefix = match.groupValues[1]  // 前缀 (^或,)
                            "$prefix"
                        }
                        conversionReminders.add(getStringSafely(context, R.string.java_sort_not_supported, sortValue))
                    }
                }
            } else {
                // 没有sort参数，只转换limit
                if (limitValue != null) {
                    conversionReminders.add(getStringSafely(context, R.string.java_limit_converted, limitValue, limitValue))
                    conversionReminders.add(getStringSafely(context, R.string.limit_description))
                    paramsPart = paramsPart.replace(limitPattern) { match ->
                        val prefix = match.groupValues[1]  // 前缀 (^或,)
                        "$prefix" + "c=$limitValue"
                    }
                }
            }
        }

        // 恢复scores参数
        for ((placeholder, original) in scoresMatches) {
            paramsPart = paramsPart.replace(placeholder, original)
        }
        
        // 分割参数，但要处理包含大括号的参数
        // 使用更智能的方法来分割参数，避免在{}内部分割（与Python版本一致）
        val params = mutableListOf<String>()
        var currentParam = ""
        var braceCount = 0
        var bracketCount = 0
        var inStringValue = false
        var stringChar = '"'

        for (char in paramsPart) {
            when {
                !inStringValue && (char == '"' || char == '\'') -> {
                    inStringValue = true
                    stringChar = char
                    currentParam += char
                }
                inStringValue && char == stringChar -> {
                    inStringValue = false
                    currentParam += char
                }
                !inStringValue && char == '{' -> {
                    braceCount++
                    currentParam += char
                }
                !inStringValue && char == '}' -> {
                    braceCount--
                    currentParam += char
                }
                !inStringValue && char == '[' -> {
                    bracketCount++
                    currentParam += char
                }
                !inStringValue && char == ']' -> {
                    bracketCount--
                    currentParam += char
                }
                !inStringValue && char == ',' && braceCount == 0 && bracketCount == 0 -> {
                    // 在最外层遇到逗号，分割参数
                    if (currentParam.trim().isNotEmpty()) {
                        params.add(currentParam.trim())
                    }
                    currentParam = ""
                }
                else -> {
                    currentParam += char
                }
            }
        }

        // 添加最后一个参数
        if (currentParam.trim().isNotEmpty()) {
            params.add(currentParam.trim())
        }
        
        // 过滤参数并收集提醒信息
        val filteredParams = mutableListOf<String>()
        val removedParams = mutableListOf<String>()
        removedParams.addAll(unparsableParams)
        // Java 1.13+ 的 @a/@p/@r 本身只选玩家，服务器明确拒绝再写 type=（"Option 'type' isn't applicable here"）。
        // 基岩 1.16 实测 @a/@p 也报 "Type argument applied to player-only selector"（@r 允许 type）。
        val playerRuleLabel = if (targetVersion == SelectorType.JAVA) "Java 1.13+" else "基岩版"
        var playerOnlyBaseTypeRule = when (targetVersion) {
            SelectorType.JAVA -> selectorVar in setOf("@a", "@p", "@r") && !legacyJavaSelector
            SelectorType.BEDROCK -> selectorVar in setOf("@a", "@p")
            else -> false
        }
        var emptyPlayerSelector = false

        for (param in params) {
            if ('=' in param) {
                val paramName = param.split('=')[0].trim()
                if (playerOnlyBaseTypeRule && paramName == "type") {
                    val rawType = param.substringAfter('=').trim()
                        .removeSurrounding("\"").removeSurrounding("'")
                    val neg = rawType.startsWith("!")
                    val bodyRaw = (if (neg) rawType.drop(1) else rawType).trim()
                    val body = bodyRaw.lowercase()
                    val isPlayer = body == "player" || body == "minecraft:player"
                    if (!neg && isPlayer) {
                        conversionReminders.add(
                            "$playerRuleLabel 的 $selectorVar 本身只选玩家，不允许再写 type=player；已移除该冗余参数"
                        )
                        continue
                    }
                    if (neg && !isPlayer && !body.startsWith("#") && body.isNotEmpty()) {
                        conversionReminders.add(
                            "$playerRuleLabel 的 $selectorVar 只选玩家，type=!$bodyRaw 对玩家恒成立；已移除该冗余参数"
                        )
                        continue
                    }
                    if (body.startsWith("#")) {
                        if (targetVersion == SelectorType.BEDROCK) {
                            removedParams.add(paramName)
                            conversionReminders.add(
                                getStringSafely(context, R.string.bedrock_type_tag_not_supported, paramName)
                            )
                            continue
                        }
                        // Java 实体类型标签是否包含 player 无法从选择器静态确定；改用 @e[type=#tag]
                        // 保留标签过滤本身，并提醒 base 已变化。
                        selectorVar = "@e"
                        playerOnlyBaseTypeRule = false
                        conversionReminders.add(
                            "Java 1.13+ 不允许 $paramName=#标签 与 @a/@p/@r 组合；已改为 @e[$param]，" +
                                "若该类型标签包含 player 可能额外选中/漏选，请自行核对"
                        )
                        filteredParams.add(param)
                        continue
                    }
                    // 正条件 type=非玩家 或 type=!player：与“只选玩家”的 base 求交为空。
                    emptyPlayerSelector = true
                    conversionReminders.add(
                        "$playerRuleLabel 的 $selectorVar 只选玩家，$param 与它组合结果为空；已改写为空选择器" +
                            (if (targetVersion == SelectorType.JAVA) "@e[type=player,name=]" else "@e[type=player,name=\"\"]") +
                            "（其余参数不再保留）"
                    )
                    break
                }

                // 旧版 Java 选择器（<1.13）不支持下面这些 1.13+ 参数；转换后若有残留必须去掉
                if (legacyJavaSelector && paramName in setOf(
                        "scores", "nbt", "advancements", "predicate", "attributes",
                        "distance", "x_rotation", "y_rotation", "level", "gamemode",
                        "limit", "sort"
                    )
                ) {
                    removedParams.add(paramName)
                    val verLabel = versionTarget?.let { describeVersion(context, it) } ?: "旧版 Java"
                    conversionReminders.add(
                        "目标版本 $verLabel 的选择器不支持 $paramName 参数（1.13+ 才有），已移除"
                    )
                    continue
                }

                // 具体目标版本不支持该参数 -> Java 侧写不出等效条件，明确丢弃 + 提醒
                // （不能静默留下一个目标版本会报错的参数，也不能当成"没选中"）。
                if (versionTarget != null) {
                    val gate = when (targetVersion) {
                        SelectorType.JAVA -> when (paramName) {
                            "predicate" -> FeatureGate.Feature.PREDICATE_PARAM
                            "advancements" -> FeatureGate.Feature.ADVANCEMENTS_PARAM
                            "team" -> FeatureGate.Feature.TEAM_PARAM
                            "nbt" -> FeatureGate.Feature.NBT_PREDICATE
                            else -> null
                        }
                        SelectorType.BEDROCK -> when (paramName) {
                            "family" -> FeatureGate.Feature.FAMILY_PARAM
                            "hasitem" -> FeatureGate.Feature.HASITEM_PARAM
                            "haspermission" -> FeatureGate.Feature.HASPERMISSION_PARAM
                            "has_property" -> FeatureGate.Feature.HAS_PROPERTY_PARAM
                            else -> null
                        }
                        else -> null
                    }
                    if (gate != null && !FeatureGate.isAvailable(gate, versionTarget)) {
                        removedParams.add(paramName)
                        conversionReminders.add(
                            getStringSafely(
                                context,
                                R.string.param_removed_for_target_version,
                                describeVersion(context, versionTarget), paramName
                            )
                        )
                        continue
                    }
                }
                
                // 特殊处理haspermission参数，它包含大括号
                if (paramName == "haspermission" && targetVersion == SelectorType.JAVA) {
                    removedParams.add(paramName)
                    conversionReminders.add(getStringSafely(context, R.string.bedrock_param_no_equivalent, paramName))
                    continue  // 跳过此参数，不添加到filteredParams中
                }

                // 根据目标版本过滤参数
                if (targetVersion == SelectorType.JAVA && paramName in bedrockSpecificParams) {
                    removedParams.add(paramName)
                    when (paramName) {
                        "family" -> conversionReminders.add(getStringSafely(context, R.string.bedrock_family_param_not_supported, paramName))
                        "haspermission" -> conversionReminders.add(getStringSafely(context, R.string.bedrock_param_no_equivalent, paramName))
                        "has_property" -> conversionReminders.add(getStringSafely(context, R.string.bedrock_param_no_equivalent, paramName))
                        else -> conversionReminders.add(getStringSafely(context, R.string.bedrock_param_not_supported, paramName))
                    }
                    // 不将此参数添加到filteredParams中，即跳过此参数
                    continue  // 跳过此参数，不添加到filteredParams中
                }
                // 基岩版不支持实体类型标签（type=#...）；types 列表也没有对应写法 -> 丢弃并提醒
                else if (targetVersion == SelectorType.BEDROCK && paramName == "type" &&
                    param.substringAfter('=').trim().removeSurrounding("\"").startsWith("#")
                ) {
                    removedParams.add(paramName)
                    conversionReminders.add(
                        getStringSafely(context, R.string.bedrock_type_tag_not_supported, paramName)
                    )
                    continue
                }
                else if (targetVersion == SelectorType.BEDROCK && paramName in javaSpecificParams) {
                    removedParams.add(paramName)
                    when (paramName) {
                        "team" -> conversionReminders.add(getStringSafely(context, R.string.java_team_param_not_supported, paramName))
                        "predicate" -> conversionReminders.add(getStringSafely(context, R.string.java_predicate_param_not_supported, paramName))
                        "advancements" -> conversionReminders.add(getStringSafely(context, R.string.java_advancements_param_not_supported, paramName))
                        else -> conversionReminders.add(getStringSafely(context, R.string.java_param_not_supported, paramName))
                    }
                    // 不将此参数添加到filteredParams中，即跳过此参数
                    continue  // 跳过此参数，不添加到filteredParams中
                }
                else if (paramName.lowercase() !in knownParams) {
                    removedParams.add(paramName)
                    conversionReminders.add(
                        getStringSafely(context, R.string.unknown_selector_param_removed, paramName)
                    )
                    continue
                }
                else {
                    filteredParams.add(param)
                }
            } else {
                // 没有等号的参数（一些特殊参数）：保留（已有 unparsable 提醒）
                filteredParams.add(param)
            }
        }
        
        if (emptyPlayerSelector) {
            val emptySelector = if (targetVersion == SelectorType.BEDROCK) {
                "@e[type=player,name=\"\"]"
            } else {
                "@e[type=player,name=]"
            }
            return Triple(emptySelector, removedParams, conversionReminders)
        }
        // 重构选择器
        val newSelector = if (filteredParams.isNotEmpty()) {
            val newParamsPart = "[" + filteredParams.joinToString(",") + "]"
            selectorVar + newParamsPart
        } else {
            // 如果过滤后没有参数，只返回选择器变量
            selectorVar
        }

        // 清理多余的逗号和空括号
        var finalSelector = newSelector
            .replace(",,", ",")
            .replace(",\\]".toRegex(), "]")
            .replace("\\[".toRegex(), "[")

        // 第二次参数合并：在参数转换之后合并可能产生的重复参数
        // 例如：转换过程可能产生新的重复参数，需要再次合并
        if ('[' in finalSelector && ']' in finalSelector) {
            val selectorVarPart = finalSelector.split('[')[0]
            val finalParamsPart = finalSelector.substringAfter('[').substringBeforeLast(']')

            // 合并重复参数
            val finalMergedParamsPart = mergeDuplicateParameters(finalParamsPart)

            // 重构选择器
            finalSelector = if (finalMergedParamsPart.isNotEmpty()) {
                "$selectorVarPart[$finalMergedParamsPart]"
            } else {
                selectorVarPart
            }
        }

        // 新旧版本差异：按策略处理（只对 Java 版输出做；Bedrock 没有数据组件）
        //  默认 MODERN：老式 tag:{…} 改写成数据组件（1.20.5 起 tag 失效，实测 tag:{} 在 26.2 不匹配）
        //  LEGACY：数据组件降级回旧 tag（旧版没有 components）
        if (targetVersion == SelectorType.JAVA) {
            when (VersionDiff.decide(nbtSyntax, finalSelector)) {
                VersionDiff.Decision.TO_MODERN -> {
                    val (rewritten, changed) = ExecCondSupport.rewriteLegacyTag(finalSelector)
                    if (changed) {
                        finalSelector = rewritten
                        conversionReminders.add(getStringSafely(context, R.string.legacy_tag_rewritten))
                    }
                }
                VersionDiff.Decision.TO_LEGACY -> {
                    val r = ExecCondSupport.rewriteModernComponents(finalSelector)
                    if (r.changed) {
                        finalSelector = r.text
                        conversionReminders.add(
                            getStringSafely(
                                context, R.string.modern_components_downgraded,
                                (r.unmappable + r.unshaped).distinct().joinToString("、")
                            )
                        )
                    }
                }
                VersionDiff.Decision.ASK -> {
                    val (rewritten, changed) = ExecCondSupport.rewriteLegacyTag(finalSelector)
                    if (changed) finalSelector = rewritten
                    conversionReminders.add(getStringSafely(context, R.string.syntax_mixed_treated_as_modern))
                }
                VersionDiff.Decision.KEEP -> {}
            }
        }

        val checkedSelector = applyVanillaIdVersionPolicy(
            finalSelector, targetVersion, versionTarget, context, conversionReminders
        )
        return Triple(checkedSelector, removedParams, conversionReminders)
    }

    /**
     * 选择器里可能带物品/方块 ID（Bedrock hasitem `item=`、Java NBT `id:"..."`）：
     * 按目标版本做已知重命名改写，并对未加入/已移除的 ID 给出提醒。
     */
    private fun applyVanillaIdVersionPolicy(
        selector: String,
        targetVersion: SelectorType,
        versionTarget: VersionSpec?,
        context: Context,
        reminders: MutableList<String>
    ): String {
        if (versionTarget == null) return selector
        val edition = when (targetVersion) {
            SelectorType.JAVA -> VanillaIdAvailability.Edition.JAVA
            SelectorType.BEDROCK -> VanillaIdAvailability.Edition.BEDROCK
            else -> return selector
        }
        var result = selector
        val seen = mutableSetOf<String>()
        fun handle(rawId: String, kind: VanillaIdAvailability.Kind): String {
            val rewritten = VanillaIdAvailability.rewriteForTarget(rawId, edition, kind, versionTarget)
            val finalId = rewritten ?: rawId
            val key = "${kind.name}:$rawId->$finalId"
            if (seen.add(key)) {
                if (rewritten != null && rewritten != rawId) {
                    val label = if (kind == VanillaIdAvailability.Kind.ITEM) "物品" else "方块"
                    reminders.add("${label} ID $rawId 已按目标版本改写为 $rewritten")
                }
                val issue = VanillaIdAvailability.issue(finalId, edition, kind, versionTarget)
                if (issue != null) {
                    val label = if (kind == VanillaIdAvailability.Kind.ITEM) "物品" else "方块"
                    val ver = describeVersion(context, versionTarget)
                    reminders.add(
                        if (issue.removedAtLabel != null) {
                            "目标版本 $ver 不支持$label ${issue.id}（自 ${issue.removedAtLabel} 起已移除/更名）"
                        } else {
                            "目标版本 $ver 尚未加入$label ${issue.id}（从 ${issue.minLabel} 开始加入）"
                        }
                    )
                }
            }
            return finalId
        }
        // 基岩 hasitem 的 item=<id>（含引号形式）
        result = Regex("(?i)(\\bitem=)([\"']?)([a-z0-9_:-]+)\\2").replace(result) { m ->
            val q = m.groupValues[2]
            m.groupValues[1] + q + handle(m.groupValues[3], VanillaIdAvailability.Kind.ITEM) + q
        }
        // Java NBT 物品 id:"..." / id:'...'；未知/实体 id 不会被表命中，不改写
        result = Regex("(?i)(\\bid\\s*:\\s*)([\"'])([a-z0-9_:-]+)\\2").replace(result) { m ->
            val q = m.groupValues[2]
            m.groupValues[1] + q + handle(m.groupValues[3], VanillaIdAvailability.Kind.ITEM) + q
        }
        return result
    }
    
    /**
     * 把 type= 里的实体 ID 改写成目标版本认可的写法（两版 ID 都能被识别）。
     * 无法用单一目标 ID 表达时（如基岩统一的 boat）移除该条件并提醒。
     */
    private fun convertEntityTypeIds(
        paramsPart: String,
        targetVersion: SelectorType,
        context: Context,
        reminders: MutableList<String>,
        versionTarget: VersionSpec? = null
    ): String {
        // 只处理顶层参数：不能用正则扫全串，否则 scores={a=1,type=2} 里的 type= 也会被误改
        val parts = ExecCondSupport.splitTopLevel(paramsPart, ',')
        val out = parts.mapNotNull { p ->
            val trimmed = p.trim()
            if (!trimmed.startsWith("type=")) return@mapNotNull p
            val raw = trimmed.substringAfter('=').trim().removeSurrounding("\"")
            if (raw.startsWith("#") || raw.isBlank()) return@mapNotNull p
            val neg = raw.startsWith("!")
            val id = if (neg) raw.substring(1) else raw
            val converted = when (targetVersion) {
                SelectorType.JAVA -> EntityIdAliases.toJavaForVersion(id, versionTarget)
                SelectorType.BEDROCK -> EntityIdAliases.toBedrock(id)
                else -> id
            }
            if (converted == null) {
                reminders.add(
                    getStringSafely(
                        context, R.string.entity_id_no_single_target_form,
                        id, if (targetVersion == SelectorType.JAVA) "Java版" else "基岩版"
                    )
                )
                null
            } else {
                if (converted != id) {
                    reminders.add(getStringSafely(context, R.string.entity_id_converted, id, converted))
                }
                if (versionTarget != null) {
                    val edition = when (targetVersion) {
                        SelectorType.JAVA -> EntityAvailability.Edition.JAVA
                        SelectorType.BEDROCK -> EntityAvailability.Edition.BEDROCK
                        else -> null
                    }
                    val issue = edition?.let { EntityAvailability.issue(converted, it, versionTarget) }
                    if (issue != null) {
                        val verLabel = describeVersion(context, versionTarget)
                        reminders.add(
                            if (issue.unsupportedHere) {
                                "目标版本 $verLabel 不支持实体 ${issue.id}（该版本没有此实体）；该 type= 条件会令选择器报错，请改用该版本存在的实体或删除条件"
                            } else {
                                "目标版本 $verLabel 尚未加入实体 ${issue.id}（从 ${issue.minLabel} 开始加入）；该 type= 条件会令选择器报错/条件永不匹配，请改用该版本存在的实体或删除条件"
                            }
                        )
                    }
                }
                "type=" + (if (neg) "!" else "") + converted
            }
        }
        return out.joinToString(",")
    }

    /**
     * 将Java版的distance参数转换为基岩版的r/rm参数
     */
    private fun convertDistanceParameters(paramsPart: String, conversionReminders: MutableList<String>, context: Context): String {
        var result = paramsPart
        // 先提取并保存scores参数，避免scores内部的参数名被误处理
        // 使用智能提取方法，正确处理嵌套的花括号
        val scoresMatches = mutableListOf<Pair<String, String>>()  // (placeholder, original)
        result = extractComplexParameters(result, "scores", scoresMatches)
        
        // 处理distance参数（此时scores参数已被替换为占位符，不会误匹配）
        val distancePattern = "(?<!__SCORES_)(^|,)distance=([^,\\]]+)".toRegex()
        
        // 处理所有的distance参数，提取所有的值并计算范围
        val distanceMatches = distancePattern.findAll(result).toList()
        
        if (distanceMatches.isNotEmpty()) {
            // 提取所有distance值
            val allRmValues = mutableListOf<Double>()
            val allRValues = mutableListOf<Double>()
            
            for (match in distanceMatches) {
                val distanceValue = match.groupValues[2]
                
                if (".." in distanceValue) {
                    val parts = distanceValue.split("..")
                    if (parts[0].isNotEmpty()) {
                        allRmValues.add(parts[0].toDouble())
                    }
                    if (parts[1].isNotEmpty()) {
                        allRValues.add(parts[1].toDouble())
                    }
                } else {
                    allRmValues.add(distanceValue.toDouble())
                    allRValues.add(distanceValue.toDouble())
                }
            }
            
            // 计算最终范围
            val finalRm = if (allRmValues.isNotEmpty()) allRmValues.minOrNull() else null
            val finalR = if (allRValues.isNotEmpty()) allRValues.maxOrNull() else null
            
            // 移除所有distance参数
            result = result.replace(distancePattern) { match ->
                val prefix = match.groupValues[1]
                prefix
            }
            
            // 清理多余的逗号
            while (",," in result) {
                result = result.replace(",,", ",")
            }
            result = result.replace("^,".toRegex(), "")
            result = result.replace(",$".toRegex(), "")
            
            // 恢复scores参数
            for ((placeholder, original) in scoresMatches) {
                result = result.replace(placeholder, original)
            }
            
            // 添加r和rm参数
            if (finalRm != null && finalR != null) {
                val rmStr = if (finalRm % 1.0 == 0.0) finalRm.toInt().toString() else finalRm.toString()
                val rStr = if (finalR % 1.0 == 0.0) finalR.toInt().toString() else finalR.toString()
                result = addParameterToResult(result, "rm=$rmStr,r=$rStr")
                conversionReminders.add(getStringSafely(context, R.string.java_distance_converted, "multiple", rmStr, rStr))
            } else if (finalRm != null) {
                val rmStr = if (finalRm % 1.0 == 0.0) finalRm.toInt().toString() else finalRm.toString()
                result = addParameterToResult(result, "rm=$rmStr")
                conversionReminders.add(getStringSafely(context, R.string.java_distance_to_rm, "multiple", rmStr))
            } else if (finalR != null) {
                val rStr = if (finalR % 1.0 == 0.0) finalR.toInt().toString() else finalR.toString()
                result = addParameterToResult(result, "r=$rStr")
                conversionReminders.add(getStringSafely(context, R.string.java_distance_to_r, "multiple", rStr))
            }
        } else {
            // 恢复scores参数
            for ((placeholder, original) in scoresMatches) {
                result = result.replace(placeholder, original)
            }
        }
        
        return result
    }
    
    /**
     * 将Java版的x_rotation/y_rotation参数转换为基岩版的rx/rxm和ry/rym参数
     */
    private fun convertRotationParameters(paramsPart: String, conversionReminders: MutableList<String>, context: Context): String {
        var result = paramsPart

        // 先提取并保存scores参数，避免scores内部的参数名被误处理
        // 使用智能提取方法，正确处理嵌套的花括号
        val scoresMatches = mutableListOf<Pair<String, String>>()  // (placeholder, original)
        result = extractComplexParameters(result, "scores", scoresMatches)
        
        // 处理x_rotation参数（此时scores参数已被替换为占位符，不会误匹配）
        val xRotationPattern = "(?<!__SCORES_)(^|,)x_rotation=([^,\\]]+)".toRegex()
        val xRotationMatches = xRotationPattern.findAll(result).toList()

        if (xRotationMatches.isNotEmpty()) {
            // 提取所有x_rotation值
            val allRxmValues = mutableListOf<Double>()
            val allRxValues = mutableListOf<Double>()

            for (match in xRotationMatches) {
                val rotationValue = match.groupValues[2]

                if (".." in rotationValue) {
                    val parts = rotationValue.split("..")
                    if (parts[0].isNotEmpty()) {
                        allRxmValues.add(parts[0].toDouble())
                    }
                    if (parts[1].isNotEmpty()) {
                        allRxValues.add(parts[1].toDouble())
                    }
                } else {
                    allRxmValues.add(rotationValue.toDouble())
                    allRxValues.add(rotationValue.toDouble())
                }
            }

            // 计算最终范围
            val finalRxm = if (allRxmValues.isNotEmpty()) allRxmValues.minOrNull() else null
            val finalRx = if (allRxValues.isNotEmpty()) allRxValues.maxOrNull() else null

            // 移除所有x_rotation参数
            result = result.replace(xRotationPattern) { match ->
                val prefix = match.groupValues[1]
                prefix
            }

            // 清理多余的逗号
            while (",," in result) {
                result = result.replace(",,", ",")
            }
            result = result.replace("^,".toRegex(), "")
            result = result.replace(",$".toRegex(), "")

            // 添加rx和rxm参数（不要立即恢复scores参数，等y_rotation处理完再恢复）
            if (finalRxm != null && finalRx != null) {
                val rxmStr = if (finalRxm % 1.0 == 0.0) finalRxm.toInt().toString() else finalRxm.toString()
                val rxStr = if (finalRx % 1.0 == 0.0) finalRx.toInt().toString() else finalRx.toString()
                result = addParameterToResult(result, "rxm=$rxmStr,rx=$rxStr")
                conversionReminders.add(getStringSafely(context, R.string.java_x_rotation_converted, "multiple", rxmStr, rxStr))
            } else if (finalRxm != null) {
                val rxmStr = if (finalRxm % 1.0 == 0.0) finalRxm.toInt().toString() else finalRxm.toString()
                result = addParameterToResult(result, "rxm=$rxmStr")
                conversionReminders.add(getStringSafely(context, R.string.java_x_rotation_to_rxm, "multiple", rxmStr))
            } else if (finalRx != null) {
                val rxStr = if (finalRx % 1.0 == 0.0) finalRx.toInt().toString() else finalRx.toString()
                result = addParameterToResult(result, "rx=$rxStr")
                conversionReminders.add(getStringSafely(context, R.string.java_x_rotation_to_rx, "multiple", rxStr))
            }
        }

        // 处理y_rotation参数（此时scores参数仍为占位符，不会误匹配）
        val yRotationPattern = "(?<!__SCORES_)(^|,)y_rotation=([^,\\]]+)".toRegex()
        val yRotationMatches = yRotationPattern.findAll(result).toList()

        if (yRotationMatches.isNotEmpty()) {
            // 提取所有y_rotation值
            val allRymValues = mutableListOf<Double>()
            val allRyValues = mutableListOf<Double>()

            for (match in yRotationMatches) {
                val rotationValue = match.groupValues[2]

                if (".." in rotationValue) {
                    val parts = rotationValue.split("..")
                    if (parts[0].isNotEmpty()) {
                        allRymValues.add(parts[0].toDouble())
                    }
                    if (parts[1].isNotEmpty()) {
                        allRyValues.add(parts[1].toDouble())
                    }
                } else {
                    allRymValues.add(rotationValue.toDouble())
                    allRyValues.add(rotationValue.toDouble())
                }
            }

            // 计算最终范围
            val finalRym = if (allRymValues.isNotEmpty()) allRymValues.minOrNull() else null
            val finalRy = if (allRyValues.isNotEmpty()) allRyValues.maxOrNull() else null

            // 移除所有y_rotation参数
            result = result.replace(yRotationPattern) { match ->
                val prefix = match.groupValues[1]
                prefix
            }

            // 清理多余的逗号
            while (",," in result) {
                result = result.replace(",,", ",")
            }
            result = result.replace("^,".toRegex(), "")
            result = result.replace(",$".toRegex(), "")

            // 添加ry和rym参数（不要立即恢复scores参数）
            if (finalRym != null && finalRy != null) {
                val rymStr = if (finalRym % 1.0 == 0.0) finalRym.toInt().toString() else finalRym.toString()
                val ryStr = if (finalRy % 1.0 == 0.0) finalRy.toInt().toString() else finalRy.toString()
                result = addParameterToResult(result, "rym=$rymStr,ry=$ryStr")
                conversionReminders.add(getStringSafely(context, R.string.java_y_rotation_converted, "multiple", rymStr, ryStr))
            } else if (finalRym != null) {
                val rymStr = if (finalRym % 1.0 == 0.0) finalRym.toInt().toString() else finalRym.toString()
                result = addParameterToResult(result, "rym=$rymStr")
                conversionReminders.add(getStringSafely(context, R.string.java_y_rotation_to_rym, "multiple", rymStr))
            } else if (finalRy != null) {
                val ryStr = if (finalRy % 1.0 == 0.0) finalRy.toInt().toString() else finalRy.toString()
                result = addParameterToResult(result, "ry=$ryStr")
                conversionReminders.add(getStringSafely(context, R.string.java_y_rotation_to_ry, "multiple", ryStr))
            }
        }

        // 在x_rotation和y_rotation都处理完后，统一恢复scores参数
        for ((placeholder, original) in scoresMatches) {
            result = result.replace(placeholder, original)
        }
        
        return result
    }
    
    /**
     * 将Java版的level参数转换为基岩版的l/lm参数
     */
    private fun convertLevelParameters(paramsPart: String, conversionReminders: MutableList<String>, context: Context): String {
        var result = paramsPart
        
        // 先提取并保存scores参数，避免scores内部的参数名被误处理
        // 使用智能提取方法，正确处理嵌套的花括号
        val scoresMatches = mutableListOf<Pair<String, String>>()  // (placeholder, original)
        result = extractComplexParameters(result, "scores", scoresMatches)
        
        // 处理level参数（此时scores参数已被替换为占位符，不会误匹配）
        val levelPattern = "(?<!__SCORES_)(^|,)level=([^,\\]]+)".toRegex()
        val levelMatches = levelPattern.findAll(result).toList()
        
        if (levelMatches.isNotEmpty()) {
            // 提取所有level值
            val allLmValues = mutableListOf<Double>()
            val allLValues = mutableListOf<Double>()
            
            for (match in levelMatches) {
                val levelValue = match.groupValues[2]
                
                if (".." in levelValue) {
                    val parts = levelValue.split("..")
                    if (parts[0].isNotEmpty()) {
                        allLmValues.add(parts[0].toDouble())
                    }
                    if (parts[1].isNotEmpty()) {
                        allLValues.add(parts[1].toDouble())
                    }
                } else {
                    allLmValues.add(levelValue.toDouble())
                    allLValues.add(levelValue.toDouble())
                }
            }
            
            // 计算最终范围
            val finalLm = if (allLmValues.isNotEmpty()) allLmValues.minOrNull() else null
            val finalL = if (allLValues.isNotEmpty()) allLValues.maxOrNull() else null
            
            // 移除所有level参数
            result = result.replace(levelPattern) { match ->
                val prefix = match.groupValues[1]
                prefix
            }
            
            // 清理多余的逗号
            while (",," in result) {
                result = result.replace(",,", ",")
            }
            result = result.replace("^,".toRegex(), "")
            result = result.replace(",$".toRegex(), "")
            
            // 恢复scores参数
            for ((placeholder, original) in scoresMatches) {
                result = result.replace(placeholder, original)
            }
            
            // 添加l和lm参数
            if (finalLm != null && finalL != null) {
                val lmStr = if (finalLm % 1.0 == 0.0) finalLm.toInt().toString() else finalLm.toString()
                val lStr = if (finalL % 1.0 == 0.0) finalL.toInt().toString() else finalL.toString()
                result = addParameterToResult(result, "lm=$lmStr,l=$lStr")
                conversionReminders.add(getStringSafely(context, R.string.java_level_converted, "multiple", lmStr, lStr))
            } else if (finalLm != null) {
                val lmStr = if (finalLm % 1.0 == 0.0) finalLm.toInt().toString() else finalLm.toString()
                result = addParameterToResult(result, "lm=$lmStr")
                conversionReminders.add(getStringSafely(context, R.string.java_level_to_lm, "multiple", lmStr))
            } else if (finalL != null) {
                val lStr = if (finalL % 1.0 == 0.0) finalL.toInt().toString() else finalL.toString()
                result = addParameterToResult(result, "l=$lStr")
                conversionReminders.add(getStringSafely(context, R.string.java_level_to_l, "multiple", lStr))
            }
        } else {
            // 恢复scores参数
            for ((placeholder, original) in scoresMatches) {
                result = result.replace(placeholder, original)
            }
        }
        
        return result
    }
    
    /**
     * 将Java版的gamemode参数转换为基岩版的m参数
     */
    private fun convertGamemodeToM(paramsPart: String, conversionReminders: MutableList<String>, context: Context): String {
        var result = paramsPart
        
        // Java版游戏模式到基岩版的映射
        val javaToBedrockGamemode = mapOf(
            "survival" to "survival",
            "creative" to "creative",
            "adventure" to "adventure",
            "spectator" to "spectator"
        )
        
        // 先提取并保存scores参数，避免scores内部的参数名被误处理
        // 使用智能提取方法，正确处理嵌套的花括号
        val scoresMatches = mutableListOf<Pair<String, String>>()  // (placeholder, original)
        result = extractComplexParameters(result, "scores", scoresMatches)
        
        // 从gamemode到m的转换（Java版到基岩版）
        // 此时scores参数已被替换为占位符，不会误匹配
        val gamemodePattern = "(?<!__SCORES_)(^|,)gamemode=(!?)([^,\\]]+)".toRegex()
        
        result = result.replace(gamemodePattern) { match ->
            val prefix = match.groupValues[1]  // 前缀 (^或,)
            val negation = match.groupValues[2]  // ! 或空
            val gamemodeValue = match.groupValues[3].trim().lowercase()

            if (gamemodeValue in javaToBedrockGamemode) {
                conversionReminders.add(getStringSafely(context, R.string.java_gamemode_converted, gamemodeValue, javaToBedrockGamemode[gamemodeValue]!!))
                "$prefix" + "m=${negation}${javaToBedrockGamemode[gamemodeValue]!!}"
            } else {
                // 保持原值
                match.value
            }
        }
        
        // 恢复scores参数
        for ((placeholder, original) in scoresMatches) {
            result = result.replace(placeholder, original)
        }
        
        return result
    }
    
    /**
     * 去除参数中不必要的空格
     */
    private fun removeUnnecessarySpaces(paramsPart: String): String {
        var result = paramsPart
        
        // 保护字符串内容
        val strings = mutableListOf<String>()
        val stringPattern = Pattern.compile("\"([^\"]*)\"")
        val matcher = stringPattern.matcher(result)
        
        val protectedResult = StringBuffer()
        while (matcher.find()) {
            strings.add(matcher.group(0)!!)
            matcher.appendReplacement(protectedResult, "__STRING_${strings.size - 1}__")
        }
        matcher.appendTail(protectedResult)
        result = protectedResult.toString()
        
        // 去除等号周围的空格
        result = result.replace("\\s*=\\s*".toRegex(), "=")
        // 去除逗号后的空格
        result = result.replace(",\\s*".toRegex(), ",")
        // 去除方括号内的前后空格
        result = result.replace("\\[\\s+".toRegex(), "[")
        result = result.replace("\\s+]".toRegex(), "]")
        
        // 恢复字符串内容
        for ((index, string) in strings.withIndex()) {
            result = result.replace("__STRING_" + index + "__", string)
        }
        
        return result
    }
    
    // 以下是各种参数转换的具体实现
    
    private fun isLegacyJavaSelectorTarget(target: VersionSpec?): Boolean =
        target != null && target != VersionSpec.LATEST &&
            target.edition == VersionSpec.Edition.JAVA && !target.atLeast(1, 13)

    private fun convertLegacyJavaSelectorParams(
        paramsPart: String,
        versionTarget: VersionSpec?,
        reminders: MutableList<String>,
        context: Context
    ): String {
        val kept = mutableListOf<String>()
        var distLo: String? = null
        var distHi: String? = null
        var xLo: String? = null
        var xHi: String? = null
        var yLo: String? = null
        var yHi: String? = null
        var lvlLo: String? = null
        var lvlHi: String? = null
        var limitVal: String? = null
        var sortVal: String? = null
        var cPresent = false

        fun numLess(a: String, b: String): Boolean =
            (a.toDoubleOrNull() ?: Double.MAX_VALUE) < (b.toDoubleOrNull() ?: Double.MAX_VALUE)
        fun maxBound(cur: String?, v: String?): String? =
            when {
                v == null -> cur
                cur == null -> v
                numLess(cur, v) -> v
                else -> cur
            }
        fun minBound(cur: String?, v: String?): String? =
            when {
                v == null -> cur
                cur == null -> v
                numLess(v, cur) -> v
                else -> cur
            }

        fun parseRange(raw: String): Pair<String?, String?>? {
            val t = raw.trim()
            if (".." in t) {
                val a = t.substringBefore("..").trim()
                val b = t.substringAfter("..").trim()
                if (a.isNotEmpty() && a.toDoubleOrNull() == null) return null
                if (b.isNotEmpty() && b.toDoubleOrNull() == null) return null
                if (a.isEmpty() && b.isEmpty()) return null
                return a.ifEmpty { null } to b.ifEmpty { null }
            }
            if (t.toDoubleOrNull() == null) return null
            return t to t
        }

        for (part in ExecCondSupport.splitTopLevel(paramsPart, ',')) {
            val eq = ExecCondSupport.indexOfTopLevel(part, '=')
            if (eq <= 0) {
                kept.add(part)
                continue
            }
            val key = part.substring(0, eq).trim()
            val value = part.substring(eq + 1).trim()
            when (key.lowercase()) {
                "distance" -> {
                    val range = parseRange(value)
                    if (range == null) {
                        reminders.add("旧版 Java 选择器不支持 distance=$value（无法转换），已移除")
                    } else {
                        distLo = maxBound(distLo, range.first)
                        distHi = minBound(distHi, range.second)
                        reminders.add(
                            "Java <1.13 无 distance：已改写为旧参数" +
                                (if (distLo != null) " rm=$distLo" else "") +
                                (if (distHi != null) " r=$distHi" else "") + "（请自行核对）"
                        )
                    }
                }
                "x_rotation", "y_rotation" -> {
                    val range = parseRange(value)
                    val isX = key.lowercase() == "x_rotation"
                    if (range == null) {
                        reminders.add("旧版 Java 选择器不支持 $key=$value（无法转换），已移除")
                    } else if (isX) {
                        xLo = maxBound(xLo, range.first)
                        xHi = minBound(xHi, range.second)
                        reminders.add("Java <1.13 无 x_rotation：已改写为旧参数 rxm/rx（请自行核对）")
                    } else {
                        yLo = maxBound(yLo, range.first)
                        yHi = minBound(yHi, range.second)
                        reminders.add("Java <1.13 无 y_rotation：已改写为旧参数 rym/ry（请自行核对）")
                    }
                }
                "level" -> {
                    val range = parseRange(value)
                    if (range == null || (range.first != null && range.first!!.toIntOrNull() == null) ||
                        (range.second != null && range.second!!.toIntOrNull() == null)
                    ) {
                        reminders.add("旧版 Java 选择器不支持 level=$value（无法转换），已移除")
                    } else {
                        lvlLo = maxBound(lvlLo, range.first)
                        lvlHi = minBound(lvlHi, range.second)
                        reminders.add("Java <1.13 无 level：已改写为旧参数 lm/l（请自行核对）")
                    }
                }
                "gamemode" -> {
                    val neg = value.startsWith("!")
                    val gm = if (neg) value.drop(1).trim() else value
                    val mapped = when (gm.lowercase()) {
                        "survival", "s", "0" -> "0"
                        "creative", "c", "1" -> "1"
                        "adventure", "a", "2" -> "2"
                        "spectator", "sp", "3" ->
                            if (versionTarget?.atLeast(1, 8) == true) "3" else null
                        else -> null
                    }
                    if (mapped == null || neg) {
                        reminders.add("旧版 Java 选择器不支持 gamemode=$value（无法安全转换），已移除")
                    } else {
                        kept.add("m=$mapped")
                        reminders.add("Java <1.13 用 m=0/1/2/3：已将 gamemode=$value 改写为 m=$mapped（请自行核对）")
                    }
                }
                "limit" -> {
                    if (value.toIntOrNull() == null) {
                        reminders.add("旧版 Java 选择器不支持 limit=$value，已移除")
                    } else {
                        limitVal = value
                    }
                }
                "sort" -> sortVal = value
                "c" -> {
                    cPresent = true
                    kept.add(part)
                }
                "type" -> {
                    val tv = value.removeSurrounding("\"").removeSurrounding("'").trim()
                    if (tv.startsWith("#") || tv.startsWith("!#")) {
                        reminders.add("Java <1.13 不支持 type=#实体标签（1.13+ 才有），已移除该条件")
                    } else {
                        kept.add(part)
                    }
                }
                "scores", "nbt", "advancements", "predicate", "attributes" -> {
                    reminders.add(
                        "目标 Java <1.13 不支持 $key 选择器参数（1.13+ 才有），已移除"
                    )
                }
                else -> kept.add(part)
            }
        }

        if (limitVal != null) {
            if (cPresent) {
                reminders.add("已存在 c 参数，未再把 limit=$limitVal 转为 c（请自行核对）")
            } else if (sortVal == null || sortVal == "nearest" || sortVal == "arbitrary") {
                kept.add("c=$limitVal")
                reminders.add("Java <1.13 无 limit：已改写为旧参数 c=$limitVal（排序语义请自行核对）")
            } else {
                reminders.add("Java <1.13 不支持 sort=$sortVal，已移除 limit=$limitVal（请自行核对）")
            }
        } else if (sortVal != null && sortVal != "nearest" && sortVal != "arbitrary") {
            reminders.add("Java <1.13 不支持 sort=$sortVal，已移除")
        }

        if (distLo != null) kept.add("rm=$distLo")
        if (distHi != null) kept.add("r=$distHi")
        if (xLo != null) kept.add("rxm=$xLo")
        if (xHi != null) kept.add("rx=$xHi")
        if (yLo != null) kept.add("rym=$yLo")
        if (yHi != null) kept.add("ry=$yHi")
        if (lvlLo != null) kept.add("lm=$lvlLo")
        if (lvlHi != null) kept.add("l=$lvlHi")
        return kept.joinToString(",")
    }

    private fun convertR_RmToDistance(paramsPart: String, reminders: MutableList<String>, context: Context): String {
        var result = paramsPart

        // 先提取并保存scores参数，避免scores内部的参数名被误处理
        val scoresMatches = mutableListOf<Pair<String, String>>()  // (placeholder, original)
        val scoresPattern = "scores=\\{[^}]*\\}".toRegex()

        result = result.replace(scoresPattern) { match ->
            val placeholder = "__SCORES_${scoresMatches.size}__"
            scoresMatches.add(Pair(placeholder, match.value))
            placeholder
        }

        // 此时scores参数已被替换为占位符，不会误匹配
        val rPattern = "(?<!__SCORES_)(^|,)r=([^,\\]]+)".toRegex(RegexOption.IGNORE_CASE)
        val rmPattern = "(?<!__SCORES_)(^|,)rm=([^,\\]]+)".toRegex(RegexOption.IGNORE_CASE)

        // 处理所有的r参数，取最大值
        val rMatches = rPattern.findAll(result).toList()
        val rValue: String? = if (rMatches.isNotEmpty()) {
            val maxVal = rMatches.map { it.groupValues[2].toDouble() }.maxOrNull()
            if (maxVal != null) {
                if (maxVal % 1.0 == 0.0) maxVal.toInt().toString() else maxVal.toString()
            } else null
        } else null

        // 处理所有的rm参数，取最小值
        val rmMatches = rmPattern.findAll(result).toList()
        val rmValue: String? = if (rmMatches.isNotEmpty()) {
            val minVal = rmMatches.map { it.groupValues[2].toDouble() }.minOrNull()
            if (minVal != null) {
                if (minVal % 1.0 == 0.0) minVal.toInt().toString() else minVal.toString()
            } else null
        } else null

        if (rValue != null || rmValue != null) {
            val distanceValue = when {
                rmValue != null && rValue != null -> rmValue + ".." + rValue
                rmValue != null -> rmValue + ".."
                rValue != null -> "..$rValue"
                else -> ""
            }

            if (distanceValue.isNotEmpty()) {
                when {
                    rmValue != null && rValue != null ->
                        reminders.add(getStringSafely(context, R.string.bedrock_rm_r_converted, rmValue, rValue, distanceValue))
                    rmValue != null ->
                        reminders.add(getStringSafely(context, R.string.bedrock_rm_converted, rmValue, distanceValue))
                    rValue != null ->
                        reminders.add(getStringSafely(context, R.string.bedrock_r_converted, rValue, distanceValue))
                }

                // 移除原有的r和rm参数（包括前面的逗号）
                result = result.replace(rPattern) { match ->
                    val prefix = match.groupValues[1]  // 前缀 (^或,)
                    "$prefix"
                }
                result = result.replace(rmPattern) { match ->
                    val prefix = match.groupValues[1]  // 前缀 (^或,)
                    "$prefix"
                }

                // 清理多余的逗号（移除参数后可能产生多个连续逗号）
                while (",," in result) {
                    result = result.replace(",,", ",")
                }
                result = result.replace("^,".toRegex(), "")
                result = result.replace(",$".toRegex(), "")

                // 恢复scores参数
                for ((placeholder, original) in scoresMatches) {
                    result = result.replace(placeholder, original)
                }

                // 添加distance参数
                result = addParameterToResult(result, "distance=$distanceValue")
            } else {
                // 恢复scores参数（如果没有匹配到r或rm）
                for ((placeholder, original) in scoresMatches) {
                    result = result.replace(placeholder, original)
                }
            }
        } else {
            // 恢复scores参数（如果没有匹配到r或rm）
            for ((placeholder, original) in scoresMatches) {
                result = result.replace(placeholder, original)
            }
        }

        return result
    }
    
    private fun convertRotationParameter(
        paramsPart: String,
        paramName: String,
        minParam: String,
        maxParam: String,
        reminders: MutableList<String>,
        context: Context,
        toJava: Boolean = true
    ): String {
        var result = paramsPart

        // 先提取并保存scores参数，避免scores内部的参数名被误处理
        // 使用智能提取方法，正确处理嵌套的花括号
        val scoresMatches = mutableListOf<Pair<String, String>>()  // (placeholder, original)
        result = extractComplexParameters(result, "scores", scoresMatches)

        if (toJava) {
            // 从基岩版转Java版：将 minParam 和 maxParam 合并为 paramName
            // 此时scores参数已被替换为占位符，不会误匹配
            val minPattern = "(?<!__SCORES_)(^|,)$minParam=([^,\\]]+)".toRegex(RegexOption.IGNORE_CASE)
            val maxPattern = "(?<!__SCORES_)(^|,)$maxParam=([^,\\]]+)".toRegex(RegexOption.IGNORE_CASE)

            // 处理所有的minParam参数，取最小值
            val minMatches = minPattern.findAll(result).toList()
            val minValue: String? = if (minMatches.isNotEmpty()) {
                val minVal = minMatches.map { it.groupValues[2].toDouble() }.minOrNull()
                if (minVal != null) {
                    if (minVal % 1.0 == 0.0) minVal.toInt().toString() else minVal.toString()
                } else null
            } else null

            // 处理所有的maxParam参数，取最大值
            val maxMatches = maxPattern.findAll(result).toList()
            val maxValue: String? = if (maxMatches.isNotEmpty()) {
                val maxVal = maxMatches.map { it.groupValues[2].toDouble() }.maxOrNull()
                if (maxVal != null) {
                    if (maxVal % 1.0 == 0.0) maxVal.toInt().toString() else maxVal.toString()
                } else null
            } else null

            if (minValue != null || maxValue != null) {
                val rotationValue = when {
                    minValue != null && maxValue != null -> minValue + ".." + maxValue
                    minValue != null -> minValue + ".."
                    maxValue != null -> "..$maxValue"
                    else -> ""
                }

                if (rotationValue.isNotEmpty()) {
                    when {
                        minValue != null && maxValue != null ->
                            reminders.add(getStringSafely(context, R.string.bedrock_rotation_converted, minParam, minValue, maxParam, maxValue, paramName, rotationValue))
                        minValue != null ->
                            reminders.add(getStringSafely(context, R.string.bedrock_rotation_min_converted, minParam, minValue, paramName, rotationValue))
                        maxValue != null ->
                            reminders.add(getStringSafely(context, R.string.bedrock_rotation_max_converted, maxParam, maxValue, paramName, rotationValue))
                    }

                    // 移除原有参数
                    result = result.replace(minPattern) { match ->
                        val prefix = match.groupValues[1]  // 前缀 (^或,)
                        "$prefix"
                    }
                    result = result.replace(maxPattern) { match ->
                        val prefix = match.groupValues[1]  // 前缀 (^或,)
                        "$prefix"
                    }

                    // 清理多余的逗号（移除参数后可能产生多个连续逗号）
                    while (",," in result) {
                        result = result.replace(",,", ",")
                    }
                    result = result.replace("^,".toRegex(), "")
                    result = result.replace(",$".toRegex(), "")

                    // 恢复scores参数
                    for ((placeholder, original) in scoresMatches) {
                        result = result.replace(placeholder, original)
                    }

                    // 添加新参数
                    result = addParameterToResult(result, paramName + "=" + rotationValue)
                } else {
                    // 恢复scores参数（如果没有匹配到参数）
                    for ((placeholder, original) in scoresMatches) {
                        result = result.replace(placeholder, original)
                    }
                }
            } else {
                // 恢复scores参数（如果没有匹配到参数）
                for ((placeholder, original) in scoresMatches) {
                    result = result.replace(placeholder, original)
                }
            }
        } else {
            // 从Java版转基岩版：将 paramName 拆分为 minParam 和 maxParam
            // 此时scores参数已被替换为占位符，不会误匹配
            val paramPattern = "(?<!__SCORES_)(^|,)$paramName=([^,\\]]+)".toRegex()
            val paramMatch = paramPattern.find(result)

            if (paramMatch != null) {
                val paramValue = paramMatch.groupValues[2]

                // 解析范围值
                val rotationParts = if (".." in paramValue) {
                    paramValue.split("..")
                } else {
                    listOf(paramValue, paramValue)
                }

                val minValue = rotationParts.getOrNull(0)?.takeIf { it.isNotEmpty() }
                val maxValue = rotationParts.getOrNull(1)?.takeIf { it.isNotEmpty() }

                // 添加提醒信息
                when {
                    minValue != null && maxValue != null ->
                        reminders.add(getStringSafely(context, R.string.java_rotation_converted, paramName, paramValue, minParam, minValue, maxParam, maxValue))
                    minValue != null ->
                        reminders.add(getStringSafely(context, R.string.java_rotation_to_min, paramName, paramValue, minParam, minValue))
                    maxValue != null ->
                        reminders.add(getStringSafely(context, R.string.java_rotation_to_max, paramName, paramValue, maxParam, maxValue))
                }

                // 移除原有参数
                result = result.replace(paramPattern) { match ->
                    val prefix = match.groupValues[1]  // 前缀 (^或,)
                    "$prefix"
                }

                // 清理多余的逗号（移除参数后可能产生多个连续逗号）
                while (",," in result) {
                    result = result.replace(",,", ",")
                }
                result = result.replace("^,".toRegex(), "")
                result = result.replace(",$".toRegex(), "")

                // 恢复scores参数
                for ((placeholder, original) in scoresMatches) {
                    result = result.replace(placeholder, original)
                }

                // 添加新参数
                if (minValue != null && maxValue != null) {
                    result = addParameterToResult(result, minParam + "=" + minValue)
                    result = addParameterToResult(result, maxParam + "=" + maxValue)
                } else if (minValue != null) {
                    result = addParameterToResult(result, minParam + "=" + minValue)
                } else if (maxValue != null) {
                    result = addParameterToResult(result, maxParam + "=" + maxValue)
                }
            } else {
                // 恢复scores参数（如果没有匹配到参数）
                for ((placeholder, original) in scoresMatches) {
                    result = result.replace(placeholder, original)
                }
            }
        }

        return result
    }

    private fun convertL_LmToLevel(paramsPart: String, reminders: MutableList<String>, context: Context): String {
        var result = paramsPart

        // 先提取并保存scores参数，避免scores内部的参数名被误处理
        // 使用智能提取方法，正确处理嵌套的花括号
        val scoresMatches = mutableListOf<Pair<String, String>>()  // (placeholder, original)
        result = extractComplexParameters(result, "scores", scoresMatches)

        // 此时scores参数已被替换为占位符，不会误匹配
        val lPattern = "(?<!__SCORES_)(^|,)l=([^,\\]]+)".toRegex(RegexOption.IGNORE_CASE)
        val lmPattern = "(?<!__SCORES_)(^|,)lm=([^,\\]]+)".toRegex(RegexOption.IGNORE_CASE)

        // 处理所有的l参数，取最大值
        val lMatches = lPattern.findAll(result).toList()
        val lValue: String? = if (lMatches.isNotEmpty()) {
            val maxVal = lMatches.map { it.groupValues[2].toDouble() }.maxOrNull()
            if (maxVal != null) {
                if (maxVal % 1.0 == 0.0) maxVal.toInt().toString() else maxVal.toString()
            } else null
        } else null

        // 处理所有的lm参数，取最小值
        val lmMatches = lmPattern.findAll(result).toList()
        val lmValue: String? = if (lmMatches.isNotEmpty()) {
            val minVal = lmMatches.map { it.groupValues[2].toDouble() }.minOrNull()
            if (minVal != null) {
                if (minVal % 1.0 == 0.0) minVal.toInt().toString() else minVal.toString()
            } else null
        } else null

        if (lValue != null || lmValue != null) {
            val levelValue = when {
                lmValue != null && lValue != null -> lmValue + ".." + lValue
                lmValue != null -> lmValue + ".."
                lValue != null -> "..$lValue"
                else -> ""
            }

            if (levelValue.isNotEmpty()) {
                when {
                    lmValue != null && lValue != null ->
                        reminders.add(getStringSafely(context, R.string.bedrock_lm_l_converted, lmValue, lValue, levelValue))
                    lmValue != null ->
                        reminders.add(getStringSafely(context, R.string.bedrock_lm_converted, lmValue, levelValue))
                    lValue != null ->
                        reminders.add(getStringSafely(context, R.string.bedrock_l_converted, lValue, levelValue))
                }

                // 移除原有的l和lm参数（包括前面的逗号）
                result = result.replace(lPattern) { match ->
                    val prefix = match.groupValues[1]  // 前缀 (^或,)
                    "$prefix"
                }
                result = result.replace(lmPattern) { match ->
                    val prefix = match.groupValues[1]  // 前缀 (^或,)
                    "$prefix"
                }

                // 清理多余的逗号（移除参数后可能产生多个连续逗号）
                while (",," in result) {
                    result = result.replace(",,", ",")
                }
                result = result.replace("^,".toRegex(), "")
                result = result.replace(",$".toRegex(), "")

                // 恢复scores参数
                for ((placeholder, original) in scoresMatches) {
                    result = result.replace(placeholder, original)
                }

                // 添加level参数
                result = addParameterToResult(result, "level=$levelValue")
            } else {
                // 恢复scores参数（如果没有匹配到l或lm）
                for ((placeholder, original) in scoresMatches) {
                    result = result.replace(placeholder, original)
                }
            }
        } else {
            // 恢复scores参数（如果没有匹配到l或lm）
            for ((placeholder, original) in scoresMatches) {
                result = result.replace(placeholder, original)
            }
        }

        return result
    }
    
    private fun convertMToGamemode(paramsPart: String, reminders: MutableList<String>, context: Context): String {
        var result = paramsPart

        // 先提取并保存scores参数，避免scores内部的参数名被误处理
        // 使用智能提取方法，正确处理嵌套的花括号
        val scoresMatches = mutableListOf<Pair<String, String>>()  // (placeholder, original)
        result = extractComplexParameters(result, "scores", scoresMatches)

        // 基岩版游戏模式到Java版的映射
        val bedrockToJavaGamemode = mapOf(
            "survival" to "survival",
            "creative" to "creative",
            "adventure" to "adventure",
            "default" to "survival",
            "s" to "survival",
            "c" to "creative",
            "a" to "adventure",
            "d" to "survival",
            "0" to "survival",
            "1" to "creative",
            "2" to "adventure",
            "spectator" to "spectator"
        )

        // 从m到gamemode的转换（基岩版到Java版）
        // 此时scores参数已被替换为占位符，不会误匹配
        val mPattern = "(?<!__SCORES_)(^|,)m=(!?)([^,\\]]+)".toRegex(RegexOption.IGNORE_CASE)

        // 使用findAll来处理所有的m参数
        val mMatches = mPattern.findAll(result).toList()
        if (mMatches.isNotEmpty()) {
            // 从后向前替换，避免索引偏移问题
            for (match in mMatches.reversed()) {
                val prefix = match.groupValues[1]  // 前缀 (^或,)
                val negation = match.groupValues[2]  // ! 或空
                val mValue = match.groupValues[3].trim().lowercase()
                val matchText = match.value

                // 如果是默认模式，需要提醒用户并转换为生存模式
                if (mValue == "default" || mValue == "d") {
                    if (negation.isNotEmpty()) {
                        reminders.add(getStringSafely(context, R.string.bedrock_negation_default_converted))
                    } else {
                        reminders.add(getStringSafely(context, R.string.bedrock_default_converted, mValue))
                    }
                    val replacement = "${prefix}gamemode=${negation}survival"
                    result = result.replaceRange(match.range, replacement)
                } else if (mValue in bedrockToJavaGamemode) {
                    val replacement = "${prefix}gamemode=${negation}${bedrockToJavaGamemode[mValue]!!}"
                    result = result.replaceRange(match.range, replacement)
                } else {
                    reminders.add("基岩选择器参数 m=$mValue 无法映射到 Java 游戏模式，已移除该参数")
                    result = result.replaceRange(match.range, if (prefix == ",") "" else "")
                    if (prefix.isEmpty()) {
                        // 移除第一个参数后清理残留逗号
                        result = result.trimStart(',').replace(Regex(",+"), ",")
                    }
                }
            }
        }

        // 恢复scores参数
        for ((placeholder, original) in scoresMatches) {
            result = result.replace(placeholder, original)
        }

        return result
    }
    
    // 特殊处理scores参数中的!=反选：在Java版输出中移除整个scores参数
    fun processScoresNegation(selector: String, targetVersion: SelectorType, context: Context): Pair<String, List<String>> {
        val conversionReminders = mutableListOf<String>()
        
        if ('[' !in selector || ']' !in selector) {
            return selector to conversionReminders
        }
        
        val selectorVar = selector.split('[')[0]
        var paramsPart = selector.substringAfter('[').substringBeforeLast(']')
        
        // 特殊处理scores参数中的!=反选：在Java版输出中移除整个scores参数
        if (targetVersion == SelectorType.JAVA && "scores=" in paramsPart) {
            val scoresPattern = "scores=\\{([^}]*)\\}".toRegex()
            paramsPart = paramsPart.replace(scoresPattern) { match ->
                val fullMatch = match.value
                val scoresContent = match.groupValues[1]
                
                // 检查是否有反选模式
                if ("![" in scoresContent || "!" in scoresContent) {
                    // Java版不支持scores反选，直接移除整个scores参数
                    conversionReminders.add(getStringSafely(context, R.string.bedrock_scores_negation_removed, fullMatch))
                    ""  // 返回空字符串，表示移除整个参数
                } else {
                    fullMatch
                }
            }
        }
        // 处理scores参数中的level参数（Java版到基岩版转换）
        else if (targetVersion == SelectorType.BEDROCK && "scores=" in paramsPart) {
            val scoresPattern = "scores=\\{([^}]*)\\}".toRegex()
            paramsPart = paramsPart.replace(scoresPattern) { match ->
                val fullMatch = match.value
                val scoresContent = match.groupValues[1]

                // 处理level参数
                val levelPattern = "level=([^,\\}]+)".toRegex()
                val newScoresContent = scoresContent.replace(levelPattern) { levelMatch ->
                    val levelValue = levelMatch.groupValues[1]
                    conversionReminders.add(getStringSafely(context, R.string.java_level_in_scores_converted, levelValue, levelValue, levelValue))
                    "lm=$levelValue,l=$levelValue"
                }
                
                // 如果scores内容发生了变化，返回新的scores参数
                if (newScoresContent != scoresContent) {
                    "scores={$newScoresContent}"
                } else {
                    fullMatch
                }
            }
        }
        
        return selectorVar + "[" + paramsPart + "]" to conversionReminders
    }
    
    
    
    private fun convertCToLimitSort(paramsPart: String, reminders: MutableList<String>, context: Context, selectorVar: String = ""): String {
        var result = paramsPart

        // 先提取并保存scores参数，避免scores内部的参数名被误处理
        // 使用智能提取方法，正确处理嵌套的花括号
        val scoresMatches = mutableListOf<Pair<String, String>>()  // (placeholder, original)
        result = extractComplexParameters(result, "scores", scoresMatches)

        // 此时scores参数已被替换为占位符，不会误匹配
        val cPattern = "(?<!__SCORES_)(^|,)c=([+-]?\\d+)".toRegex(RegexOption.IGNORE_CASE)

        // 使用findAll来处理所有的c参数
        val cMatches = cPattern.findAll(result).toList()
        if (cMatches.isNotEmpty()) {
            // 获取第一个c参数的值（通常只有一个c参数）
            val cValue = cMatches.first().groupValues[2]

            if (cValue.startsWith("-")) {
                val absCVal = cValue.substring(1)
                reminders.add(getStringSafely(context, R.string.bedrock_c_negative_converted, cValue, absCVal))

                // 移除所有的c参数和已有的sort参数
                result = result.replace(cPattern) { match ->
                    val prefix = match.groupValues[1]  // 前缀 (^或,)
                    "$prefix"
                }
                val existingSortPattern = "(^|,)sort=([^,\\]]+)".toRegex()
                if (existingSortPattern.containsMatchIn(result)) {
                    result = result.replace(existingSortPattern) { match ->
                        val prefix = match.groupValues[1]  // 前缀 (^或,)
                        "$prefix"
                    }
                }

                // 清理多余的逗号（移除参数后可能产生多个连续逗号）
                while (",," in result) {
                    result = result.replace(",,", ",")
                }
                result = result.replace("^,".toRegex(), "")
                result = result.replace(",$".toRegex(), "")

                // 恢复scores参数
                for ((placeholder, original) in scoresMatches) {
                    result = result.replace(placeholder, original)
                }

                // 添加limit和sort参数（sort=furthest应该覆盖原有的sort参数）
                result = addParameterToResult(result, "limit=$absCVal")
                result = addParameterToResult(result, "sort=furthest")
            } else {
                reminders.add(getStringSafely(context, R.string.bedrock_c_converted, cValue, cValue))
                // 移除所有的c参数（包括前面的逗号）
                result = result.replace(cPattern) { match ->
                    val prefix = match.groupValues[1]  // 前缀 (^或,)
                    "$prefix"
                }

                // 清理多余的逗号（移除参数后可能产生多个连续逗号）
                while (",," in result) {
                    result = result.replace(",,", ",")
                }
                result = result.replace("^,".toRegex(), "")
                result = result.replace(",$".toRegex(), "")

                // 恢复scores参数
                for ((placeholder, original) in scoresMatches) {
                    result = result.replace(placeholder, original)
                }

                // 添加limit和sort参数
                result = addParameterToResult(result, "limit=$cValue")
                // @r 本身就是"随机选取"，不需要再补 sort=nearest
                // （sort.txt:8：基岩版 @r[c=9999] -> JAVA版 @r[limit=9999]，没有 sort）
                if (selectorVar != "@r") {
                    result = addParameterToResult(result, "sort=nearest")
                }
            }
        } else {
            // 恢复scores参数（如果没有匹配到c）
            for ((placeholder, original) in scoresMatches) {
                result = result.replace(placeholder, original)
            }
        }

        return result
    }
    
    /** 把 `c=值` 写进 paramsPart（已有 `c=` 就替换，否则追加）。paramsPart 是不含外层 `[]` 的参数字符串。 */
    private fun appendCParam(paramsPart: String, cValue: String): String = when {
        Regex("c=[+-]?\\d+").containsMatchIn(paramsPart) ->
            paramsPart.replace(Regex("c=[+-]?\\d+"), "c=$cValue")
        paramsPart.isEmpty() -> "c=$cValue"
        else -> "$paramsPart,c=$cValue"
    }

    private fun addParameterToResult(paramsPart: String, newParam: String): String {
        if (paramsPart.isEmpty()) {
            return newParam
        }
        
        // 清理参数，但保留占位符（如 __SCORES_0__）
        var cleanParams = paramsPart
        cleanParams = cleanParams.replace(",,", ",")
        cleanParams = cleanParams.replace("^,".toRegex(), "")
        cleanParams = cleanParams.replace(",$".toRegex(), "")
        
        if (cleanParams.isEmpty()) {
            return newParam
        }
        
        return cleanParams + "," + newParam
    }

/**
     * 智能提取包含嵌套括号的复杂参数
     * 正确处理nbt和hasitem等参数中包含嵌套花括号和方括号的情况
     *
     * @param paramsPart 参数部分字符串
     * @param paramName 参数名称（如"nbt"或"hasitem"）
     * @param matches 用于存储提取结果的列表
     * @return 替换为占位符后的参数部分字符串
     */
    private fun extractComplexParameters(paramsPart: String, paramName: String, matches: MutableList<Pair<String, String>>): String {
        var result = paramsPart
        var searchStart = 0

        while (searchStart < result.length) {
            // 查找下一个 paramName=（支持数组格式 hasitem=[{...}] 和对象格式 hasitem={{...}}）
            val paramIndex = result.indexOf("$paramName=", searchStart)
            if (paramIndex == -1) break

            // 检查后面是否是=后跟{或[
            val afterEqualsIndex = paramIndex + paramName.length + 1
            if (afterEqualsIndex >= result.length) break

            val nextChar = result[afterEqualsIndex]

            if (nextChar == '{') {
                // 对象格式：paramName={{...}}
                val braceContent = extractBraceContent(result.substring(afterEqualsIndex))
                if (braceContent != null) {
                    val fullMatch = "$paramName=" + braceContent
                    val placeholder = "__${paramName.uppercase()}_${matches.size}__"
                    matches.add(Pair(placeholder, fullMatch))
                    result = result.substring(0, paramIndex) + placeholder + result.substring(paramIndex + fullMatch.length)
                    searchStart = paramIndex + placeholder.length
                } else {
                    // extractBraceContent 返回 null，尝试使用简单提取方法
                    // 处理像 scores={health=10..20} 这样的简单参数
                    val simpleContent = extractSimpleContent(result.substring(afterEqualsIndex))
                    if (simpleContent != null) {
                        val fullMatch = "$paramName=" + simpleContent
                        val placeholder = "__${paramName.uppercase()}_${matches.size}__"
                        matches.add(Pair(placeholder, fullMatch))
                        result = result.substring(0, paramIndex) + placeholder + result.substring(paramIndex + fullMatch.length)
                        searchStart = paramIndex + placeholder.length
                    } else {
                        searchStart = paramIndex + 1
                    }
                }
            } else if (nextChar == '[') {
                // 数组格式：paramName=[{...}]
                val bracketContent = extractArrayContent(result.substring(afterEqualsIndex))
                if (bracketContent != null) {
                    val fullMatch = "$paramName=[" + bracketContent + "]"
                    val placeholder = "__${paramName.uppercase()}_${matches.size}__"
                    matches.add(Pair(placeholder, fullMatch))
                    result = result.substring(0, paramIndex) + placeholder + result.substring(paramIndex + fullMatch.length)
                    searchStart = paramIndex + placeholder.length
                } else {
                    searchStart = paramIndex + 1
                }
            } else {
                // 不是 { 或 [，跳过
                searchStart = afterEqualsIndex
            }
        }

        return result
    }

    /**
     * 提取简单参数内容（不包含嵌套的花括号或方括号）
     * 用于处理像 scores={health=10..20} 这样的简单参数
     *
     * @param str 从等号后面开始的字符串，例如 "{health=10..20}"
     * @return 提取的内容，包含外层花括号，例如 "{health=10..20}"
     */
    private fun extractSimpleContent(str: String): String? {
        if (str.isEmpty() || str.first() != '{') return null

        var braceCount = 0
        var result = StringBuilder()

        for (char in str) {
            when (char) {
                '{' -> {
                    braceCount++
                    result.append(char)
                }
                '}' -> {
                    braceCount--
                    result.append(char)
                    if (braceCount == 0) {
                        // 找到匹配的结束括号
                        return result.toString()
                    }
                }
                else -> {
                    if (braceCount > 0) {
                        result.append(char)
                    }
                }
            }
        }

        return null
    }

    /**
     * 合并重复参数
     *
     * 规则：
     * - 最大值类型（x, y, z, dx, dy, dz, r, rx, ry, l, c, limit）：取最大值
     * - 最小值类型（rm, rxm, rym, lm）：取最小值
     * - 范围类型（distance, x_rotation, y_rotation, level）：选择范围最大的（最小值更小且最大值更大）
     *
     * 输出时不加无意义的小数位（如.00）
     *
     * @param paramsPart 参数部分字符串（不包含方括号）
     * @return 合并后的参数部分字符串
     */
    /**
     * 按最外层逗号切分参数串（忽略大括号 {} 与引号 "" / '' 内部，以及 \ 转义）
     * 用来在 mergeDuplicateParameters 重建参数串之前，找出"没有等号的裸片段"
     */
    private fun splitParamsTopLevel(paramsPart: String): List<String> {
        val params = mutableListOf<String>()
        var currentParam = ""
        var braceCount = 0
        var inStringValue = false
        var stringChar = '"'
        var escaped = false

        for (char in paramsPart) {
            when {
                inStringValue && char == '\\' && !escaped -> {
                    escaped = true
                    currentParam += char
                }
                inStringValue && char == stringChar && !escaped -> {
                    inStringValue = false
                    currentParam += char
                }
                inStringValue -> {
                    escaped = false
                    currentParam += char
                }
                char == '"' || char == '\'' -> {
                    inStringValue = true
                    stringChar = char
                    currentParam += char
                }
                char == '{' -> {
                    braceCount++
                    currentParam += char
                }
                char == '}' -> {
                    braceCount--
                    currentParam += char
                }
                char == ',' && braceCount == 0 -> {
                    if (currentParam.trim().isNotEmpty()) {
                        params.add(currentParam.trim())
                    }
                    currentParam = ""
                }
                else -> currentParam += char
            }
        }

        if (currentParam.trim().isNotEmpty()) {
            params.add(currentParam.trim())
        }
        return params
    }

    private fun mergeDuplicateParameters(paramsPart: String, mixedMode: Boolean = useMixedModeMergeLogic): String {
        if (paramsPart.isEmpty()) {
            return paramsPart
        }

        // 定义参数类型
        val maxParams = setOf("x", "y", "z", "dx", "dy", "dz", "r", "rx", "ry", "l", "c", "limit")
        val minParams = setOf("rm", "rxm", "rym", "lm")
        val rangeParams = setOf("distance", "x_rotation", "y_rotation", "level")

        // 先提取并保存scores参数，避免scores内部的参数名被误处理
        // 使用智能提取方法，正确处理嵌套的花括号
        val scoresMatches = mutableListOf<Pair<String, String>>()  // (placeholder, original)
        var result = extractComplexParameters(paramsPart, "scores", scoresMatches)

        // 提取hasitem参数（避免被误处理）
        // 使用智能提取方法，正确处理嵌套的花括号和方括号
        val hasitemMatches = mutableListOf<Pair<String, String>>()
        result = extractComplexParameters(result, "hasitem", hasitemMatches)

        // 提取nbt参数（避免被误处理）
        // 使用智能提取方法，正确处理嵌套的花括号
        val nbtMatches = mutableListOf<Pair<String, String>>()
        result = extractComplexParameters(result, "nbt", nbtMatches)

        // 收集所有参数
        val paramMap = mutableMapOf<String, MutableList<Pair<String, String>>>()  // (参数名, (原始值, 格式化后的值))

        // 智能分割参数
        val params = mutableListOf<String>()
        var currentParam = ""
        var braceCount = 0
        var bracketCount = 0
        var inStringValue = false
        var stringChar = '"'
        var escaped = false

        for (char in result) {
            when {
                inStringValue && char == '\\' && !escaped -> {
                    escaped = true
                    currentParam += char
                }
                inStringValue && char == stringChar && !escaped -> {
                    inStringValue = false
                    currentParam += char
                }
                !inStringValue && (char == '"' || char == '\'') -> {
                    inStringValue = true
                    stringChar = char
                    currentParam += char
                }
                !inStringValue && char == '{' -> {
                    braceCount++
                    currentParam += char
                }
                !inStringValue && char == '}' -> {
                    braceCount--
                    currentParam += char
                }
                !inStringValue && char == '[' -> {
                    bracketCount++
                    currentParam += char
                }
                !inStringValue && char == ']' -> {
                    bracketCount--
                    currentParam += char
                }
                !inStringValue && char == ',' && braceCount == 0 && bracketCount == 0 -> {
                    if (currentParam.trim().isNotEmpty()) {
                        params.add(currentParam.trim())
                    }
                    currentParam = ""
                }
                else -> {
                    currentParam += char
                }
            }
            if (escaped) escaped = false
        }

        if (currentParam.trim().isNotEmpty()) {
            params.add(currentParam.trim())
        }

        // 分类参数
        for (param in params) {
            if ('=' in param) {
                val equalIndex = param.indexOf('=')
                val paramName = param.substring(0, equalIndex).trim()
                // 跳过占位符参数
                if (paramName.startsWith("__") && paramName.endsWith("__")) {
                    continue
                }
                val paramValue = param.substring(equalIndex + 1).trim()

                if (!paramMap.containsKey(paramName)) {
                    paramMap[paramName] = mutableListOf()
                }
                paramMap[paramName]!!.add(Pair(paramValue, formatNumber(paramValue)))
            }
        }

        // 合并参数
        val mergedParams = mutableListOf<String>()
        
        for ((paramName, values) in paramMap) {
            when {
                paramName in maxParams -> {
                    // 取最大值
                    val maxValue = values.maxByOrNull { parseSingleValue(it.first) }
                    if (maxValue != null) {
                        mergedParams.add("$paramName=${maxValue.second}")
                    }
                }
                paramName in minParams -> {
                    // 取最小值
                    val minValue = values.minByOrNull { parseSingleValue(it.first) }
                    if (minValue != null) {
                        mergedParams.add("$paramName=${minValue.second}")
                    }
                }
                paramName in rangeParams -> {
                    // 范围类型：根据 useMixedModeMergeLogic 选择不同的合并逻辑
                    if (mixedMode) {
                        // 使用源代码合并逻辑（取所有最小值的最小值和所有最大值的最大值）
                        // 这与 convertDistanceParameters、convertRotationParameters、convertLevelParameters 中的逻辑相同
                        val allMinValues = mutableListOf<Double>()
                        val allMaxValues = mutableListOf<Double>()

                        for (value in values) {
                            val range = parseRange(value.first)
                            if (range != null) {
                                val minVal = range.first
                                val maxVal = range.second
                                if (minVal != null) {
                                    allMinValues.add(minVal)
                                }
                                if (maxVal != null) {
                                    allMaxValues.add(maxVal)
                                }
                            }
                        }

                        // 优先使用有限的最小值，如果没有有限值才使用无限值
                        val finiteMinValues = allMinValues.filter { it != Double.MAX_VALUE && it != Double.POSITIVE_INFINITY }
                        val finalMin = if (finiteMinValues.isNotEmpty()) finiteMinValues.minOrNull() else allMinValues.minOrNull()
                        // 优先使用有限的最大值，如果没有有限值才使用无限值
                        val finiteMaxValues = allMaxValues.filter { it != Double.MAX_VALUE && it != Double.POSITIVE_INFINITY }
                        val finalMax = if (finiteMaxValues.isNotEmpty()) finiteMaxValues.maxOrNull() else allMaxValues.maxOrNull()

                        // 格式化输出
                        val rangeValue = when {
                            finalMin != null && finalMax != null -> "${formatSingleNumber(finalMin.toString())}..${formatSingleNumber(finalMax.toString())}"
                            finalMin != null -> "${formatSingleNumber(finalMin.toString())}.."
                            finalMax != null -> "..${formatSingleNumber(finalMax.toString())}"
                            else -> continue
                        }

                        mergedParams.add("$paramName=$rangeValue")
                    } else {
                        // 默认合并逻辑
                        // 检查是否包含单边范围（只有最小值或只有最大值）
                        val hasLeftOnly = values.any { parseRange(it.first)?.first != null && parseRange(it.first)?.second == null }
                        val hasRightOnly = values.any { parseRange(it.first)?.first == null && parseRange(it.first)?.second != null }
                        
                        if (hasLeftOnly || hasRightOnly) {
                            // 包含单边范围：先分别处理左单边和右单边，然后合成完整范围
                            val allMinValues = mutableListOf<Double>()
                            val allMaxValues = mutableListOf<Double>()

                            for (value in values) {
                                val range = parseRange(value.first)
                                if (range != null) {
                                    val minVal = range.first
                                    val maxVal = range.second
                                    if (minVal != null) {
                                        allMinValues.add(minVal)
                                    }
                                    if (maxVal != null) {
                                        allMaxValues.add(maxVal)
                                    }
                                }
                            }

                            // 合并所有最小值取最小，所有最大值取最大
                            val finalMin = if (allMinValues.isNotEmpty()) allMinValues.minOrNull() else null
                            val finalMax = if (allMaxValues.isNotEmpty()) allMaxValues.maxOrNull() else null

                            // 格式化输出
                            val rangeValue = when {
                                finalMin != null && finalMax != null -> "${formatSingleNumber(finalMin.toString())}..${formatSingleNumber(finalMax.toString())}"
                                finalMin != null -> "${formatSingleNumber(finalMin.toString())}.."
                            finalMax != null -> "..${formatSingleNumber(finalMax.toString())}"
                            else -> continue
                        }

                            mergedParams.add("$paramName=$rangeValue")
                        } else {
                            // 完整范围：选取差的绝对值最大的范围，差值相等时选最后一个
                            var selectedRange: Pair<Double?, Double?>? = null
                            var maxDiff = 0.0

                            for (value in values) {
                                val range = parseRange(value.first)
                                if (range != null && range.first != null && range.second != null) {
                                    val diff = kotlin.math.abs(range.second!! - range.first!!)
                                    if (diff >= maxDiff) {
                                        maxDiff = diff
                                        selectedRange = range
                                    }
                                }
                            }

                            if (selectedRange != null) {
                                // 格式化输出
                                val rangeValue = when {
                                    selectedRange.first == null && selectedRange.second != null ->
                                        "..${formatSingleNumber(selectedRange.second.toString())}"
                                    selectedRange.first != null && selectedRange.second == null ->
                                        "${formatSingleNumber(selectedRange.first.toString())}.."
                                    selectedRange.first != null && selectedRange.second != null ->
                                        "${formatSingleNumber(selectedRange.first.toString())}..${formatSingleNumber(selectedRange.second.toString())}"
                                    else -> continue
                                }
                                mergedParams.add("$paramName=$rangeValue")
                            }
                        }
                    }
                }
                else -> {
                    // 其他参数类型，保留所有（不合并）
                    // 特殊处理：nbt 参数可以有多个，不应该被合并
                    // 根据特别提醒.txt的要求：SelectedItem, Inventory, equipment这三大nbt参数不能放在同一个nbt大括里面
                    // 其他参数（如 tag, type, name 等）如果有多个，也应该全部保留
                    for (value in values) {
                        mergedParams.add("$paramName=${value.second}")
                    }
                }
            }
        }
        
        // 恢复占位符参数
        for ((placeholder, original) in scoresMatches) {
            mergedParams.add(original)
        }
        for ((placeholder, original) in hasitemMatches) {
            mergedParams.add(original)
        }
        for ((placeholder, original) in nbtMatches) {
            mergedParams.add(original)
        }

        val mergedResult = mergedParams.joinToString(",")
        return mergedResult
    }

    /**
     * 格式化数字，去除无意义的小数位
     * 例如：9.00 -> 9, 9.5 -> 9.5
     */
    private fun formatNumber(value: String): String {
        // 检查是否是范围格式（如 "5..7"）
        if (".." in value) {
            val parts = value.split("..")
            val minPart = parts.getOrNull(0)?.takeIf { it.isNotEmpty() }
            val maxPart = parts.getOrNull(1)?.takeIf { it.isNotEmpty() }

            return when {
                minPart != null && maxPart != null -> "${formatSingleNumber(minPart)}..${formatSingleNumber(maxPart)}"
                minPart != null -> "${formatSingleNumber(minPart)}.."
                maxPart != null -> "..${formatSingleNumber(maxPart)}"
                else -> value
            }
        }

        // 单个值
        return formatSingleNumber(value)
    }

    /**
     * 格式化单个数字
     */
    private fun formatSingleNumber(value: String): String {
        try {
            val num = value.toDouble()
            // 如果是特殊值，返回空字符串（用于范围格式化）
            if (num == Double.POSITIVE_INFINITY || num == Double.MAX_VALUE) {
                return ""
            }
            // 如果是整数，返回整数形式；否则返回原始形式
            return if (num % 1.0 == 0.0) {
                num.toInt().toString()
            } else {
                value
            }
        } catch (e: NumberFormatException) {
            // 不是数字，返回原始值
            return value
        }
    }

    /**
     * 解析单个值用于比较
     */
    private fun parseSingleValue(value: String): Double {
        // 如果是范围格式，返回最大值（用于比较）
        if (".." in value) {
            val parts = value.split("..")
            return parts.lastOrNull { it.isNotEmpty() }?.toDoubleOrNull() ?: 0.0
        }
        return value.toDoubleOrNull() ?: 0.0
    }

    /**
     * 解析范围值
     * 返回 Pair<最小值, 最大值>
     */
    private fun parseRange(value: String): Pair<Double?, Double?>? {
        if (".." in value) {
            val parts = value.split("..")
            val minVal = parts.getOrNull(0)?.takeIf { it.isNotEmpty() }?.toDoubleOrNull()
            val maxVal = parts.getOrNull(1)?.takeIf { it.isNotEmpty() }?.toDoubleOrNull()

            if (minVal != null && maxVal != null) {
                return Pair(minVal, maxVal)
            } else if (minVal != null) {
                // 只有下限，如 5..，表示从5到正无穷
                return Pair(minVal, null)
            } else if (maxVal != null) {
                // 只有上限，如 ..10，表示从负无穷到10（实际最小值为0或负无穷，具体由参数语义决定）
                return Pair(null, maxVal)
            }
        }

        // 单个值，视为范围大小为0
        val singleVal = value.toDoubleOrNull() ?: return null
        return Pair(singleVal, singleVal)
    }

    /**
     * 处理 hasitem 参数转换为 nbt 参数（基岩版到Java版）
     * 支持完整的转换逻辑，包括装备槽位和物品栏槽位
     */
    private fun convertHasitemToNbt(paramsPart: String, context: Context, legacy: Boolean = false, entityKind: SelectorEntityKind.Kind = SelectorEntityKind.Kind.AMBIGUOUS): Pair<String, List<String>> {
        val reminders = mutableListOf<String>()
        var result = paramsPart

        // 处理空数组格式：hasitem=[]
        val emptyArrayPattern = "hasitem=\\[\\]".toRegex()
        val emptyArrayMatch = emptyArrayPattern.find(paramsPart)

        if (emptyArrayMatch != null) {
            val fullMatch = emptyArrayMatch.value
            // 移除空数组
            val index = result.indexOf(fullMatch)
            if (index >= 0) {
                val replacement = when {
                    index > 0 && result[index - 1] == ',' -> result.substring(0, index - 1) + result.substring(index + fullMatch.length)
                    index + fullMatch.length < result.length && result[index + fullMatch.length] == ',' -> result.substring(0, index) + result.substring(index + fullMatch.length + 1)
                    else -> result.substring(0, index) + result.substring(index + fullMatch.length)
                }
                result = replacement
            }
        }

        // 处理数组格式：hasitem=[{...},{...}]
        val arrayPattern = "hasitem=\\[\\{".toRegex()
        val arrayMatch = arrayPattern.find(result)

        if (arrayMatch != null) {
            val startIndex = arrayMatch.range.first
            // 找到'['的位置，从那里开始提取数组内容
            val bracketIndex = result.indexOf('[', startIndex)
            if (bracketIndex >= 0) {
                val arrayContent = extractArrayContent(result.substring(bracketIndex))

                if (arrayContent != null) {
                    // 直接使用原始字符串中的完整匹配，而不是重新构建
                    val fullMatch = result.substring(startIndex, bracketIndex + arrayContent.length + 1)
                    val nbtResult = parseHasitemArray(arrayContent, reminders, context, legacy, entityKind)

                if (nbtResult.isNotEmpty()) {
                        // 添加提醒信息：hasitem 已转换为 nbt 格式
                        if (nbtResult.contains("nbt={SelectedItem:") || nbtResult.contains("nbt={equipment:") || nbtResult.contains("nbt={Inventory:")) {
                            // 如果有多个独立的 nbt 参数，提醒用户这些参数不能放在同一个 nbt 大括号里
                            reminders.add(getStringSafely(context, R.string.hasitem_converted))
                        }
                        // 精确替换
                        val index = result.indexOf(fullMatch)
                        if (index >= 0) {
                            result = result.substring(0, index) + nbtResult + result.substring(index + fullMatch.length)
                        }
                    } else {
                        // 空数组或转换失败，移除整个 hasitem 参数
                        val index = result.indexOf(fullMatch)
                        if (index >= 0) {
                            val replacement = when {
                                index > 0 && result[index - 1] == ',' -> result.substring(0, index - 1) + result.substring(index + fullMatch.length)
                                index + fullMatch.length < result.length && result[index + fullMatch.length] == ',' -> result.substring(0, index) + result.substring(index + fullMatch.length + 1)
                                else -> result.substring(0, index) + result.substring(index + fullMatch.length)
                            }
                            result = replacement
                        }
                    }
                }
            }
        }


        // 处理简单格式：hasitem={...}
        val simplePattern = "hasitem=\\{".toRegex()
        val simpleMatch = simplePattern.find(result)

        if (simpleMatch != null) {
            val startIndex = simpleMatch.range.first
            // 找到'{'的位置，从那里开始提取对象内容
            val braceIndex = result.indexOf('{', startIndex)
            if (braceIndex >= 0) {
                val objectContent = extractObjectContent(result.substring(braceIndex))

                if (objectContent != null) {
                    // 直接使用原始字符串中的完整匹配，而不是重新构建
                    // +2 是为了包含 objectContent 后面的 '}' 字符
                    val fullMatch = result.substring(startIndex, braceIndex + objectContent.length + 2)
                    val nbtResult = parseHasitemSingle(objectContent, reminders, context, legacy, entityKind)

                if (nbtResult.isNotEmpty()) {
                        // 精确替换
                        val index = result.indexOf(fullMatch)
                        if (index >= 0) {
                            result = result.substring(0, index) + nbtResult + result.substring(index + fullMatch.length)
                        }
                    } else {
                        // 无效参数或转换失败，移除整个 hasitem 参数
                        val index = result.indexOf(fullMatch)
                        if (index >= 0) {
                            val replacement = when {
                                index > 0 && result[index - 1] == ',' -> result.substring(0, index - 1) + result.substring(index + fullMatch.length)
                                index + fullMatch.length < result.length && result[index + fullMatch.length] == ',' -> result.substring(0, index) + result.substring(index + fullMatch.length + 1)
                                else -> result.substring(0, index) + result.substring(index + fullMatch.length)
                            }
                            result = replacement
                        }
                    }
                }
            }
        }

        // 清理多余的逗号和空括号
        result = result.replace(",,", ",")
        result = result.replace(",\\]".toRegex(), "]")
        result = result.replace("\\[".toRegex(), "[")

        return result to reminders
    }

    /**
     * 提取完整的数组内容
     */
    private fun extractArrayContent(str: String): String? {
        var bracketCount = 0
        var braceCount = 0
        var result = StringBuilder()
        var started = false

        for (char in str) {
            when (char) {
                '[' -> {
                    bracketCount++
                    if (!started) {
                        started = true  // 跳过第一个 '['
                    } else {
                        result.append(char)  // 保留内层的 '['
                    }
                }
                ']' -> {
                    bracketCount--
                    if (bracketCount == 0 && started) {
                        // 遇到外层的 ']'，结束
                        return result.toString()
                    } else {
                        result.append(char)  // 保留内层的 ']'
                    }
                }
                '{' -> {
                    braceCount++
                    if (started) {
                        result.append(char)
                    }
                }
                '}' -> {
                    braceCount--
                    if (started) {
                        result.append(char)
                    }
                }
                else -> {
                    if (started) {
                        result.append(char)
                    }
                }
            }
        }

        return null
    }

    /**
     * 提取完整的对象内容
     */
    private fun extractObjectContent(str: String): String? {
        var braceCount = 0
        var result = StringBuilder()
        var started = false

        for (char in str) {
            when (char) {
                '{' -> {
                    braceCount++
                    if (!started) {
                        started = true  // 跳过第一个 '{'
                    } else {
                        result.append(char)  // 保留内层的 '{'
                    }
                }
                '}' -> {
                    braceCount--
                    if (braceCount == 0 && started) {
                        // 遇到外层的 '}'，结束
                        val extracted = result.toString()
                        return extracted
                    } else {
                        result.append(char)  // 保留内层的 '}'
                    }
                }
                else -> {
                    if (started) {
                        result.append(char)
                    }
                }
            }
        }

        return null
    }

    /**
     * 解析单个 hasitem 条目
     */
    private fun parseHasitemSingle(content: String, reminders: MutableList<String>, context: Context, legacy: Boolean = false, entityKind: SelectorEntityKind.Kind = SelectorEntityKind.Kind.AMBIGUOUS): String {
        val params = mutableMapOf<String, String>()
        val parts = parseHasitemObjectParams(content)

        for (part in parts) {
            if ("=" in part) {
                val equalIndex = part.indexOf('=')
                val key = part.substring(0, equalIndex).trim()
                val value = part.substring(equalIndex + 1).trim()
                params[key] = value
            }
        }

        val item = params["item"]

        // 如果没有item参数，或者item参数为空，返回空字符串（表示移除该参数）
        if (item.isNullOrBlank()) {
            return ""
        }

        val quantity = params["quantity"]
        val location = params["location"]
        val slot = params["slot"]

        // 处理物品ID
        val itemId = if (item.startsWith("minecraft:")) item else "minecraft:$item"

        // ---- 三种"Java 的选择器表达不出来"的写法：去掉该参数并提醒（2026-09-27 实测口径）----
        //  item=air        : 基岩表示"该槽为空"（实测：一般物品栏/装备槽里 item=air 永不匹配）。
        //                    Java 的选择器写不出"空槽"（air 不会作为物品堆叠存在），只能靠 execute。
        //  quantity=0      : 基岩表示"没有该物品"，Java 的选择器写不出"没有"。
        //  quantity=0..    : 基岩表示"当前条件项目不做过滤"（实测：有钻石时同样匹配），条件形同虚设。
        // 三者都不能写成 `count:0` / `id:"minecraft:air"`——那会变成"永远不匹配"的静默错误。
        // （App 的选择器框会先用 execute 前缀接走这三类；这里兜底 + 覆盖混合模式那条路。）
        if (itemId == "minecraft:air") {
            reminders.add(getStringSafely(context, R.string.hasitem_air_cannot_express))
            return ""
        }
        if (quantity == "0" || quantity == "0..0" || quantity == "0..") {
            reminders.add(
                getStringSafely(
                    context,
                    if (quantity == "0" || quantity == "0..0") R.string.hasitem_quantity_zero_cannot_express
                    else R.string.hasitem_quantity_open_range_removed
                )
            )
            return ""
        }

        // 处理 quantity 范围
        val processedQuantity = processQuantityRange(quantity, reminders, context)
        // 新版 count:N（整数，堆栈用数据组件）；旧版（pre-1.20.5）是堆栈层级的 Count:Nb（大写 C、字节值）
        val countPart = if (processedQuantity == null) ""
            else if (legacy) ",Count:${processedQuantity}b" else ",count:${processedQuantity}"
        // 旧版（pre-1.20.5）没有 equipment 字段：
        //  - 玩家：副手/装备用 Inventory 数字槽（头盔 103b/胸甲 102b/护腿 101b/靴子 100b/副手 -106b；1.20.4 实机）
        //  - 非玩家生物：旧版实体 NBT 是 HandItems/ArmorItems；且 Java nbt 的列表匹配是无序子集，
        //    无法区分主手/副手或具体护甲槽，只能近似（1.20.4 实机验证）
        val legacyInv = { s: Int -> "nbt={Inventory:[{Slot:${s}b,id:\"$itemId\"$countPart}]}" }
        val legacyMobHand = {
            reminders.add(
                "旧版（<1.20.5）非玩家没有 equipment 字段，已改用 HandItems 近似；" +
                    "Java nbt 的列表匹配不区分主手/副手，只能判断该物品在双手中"
            )
            "nbt={HandItems:[{id:\"$itemId\"$countPart}]}"
        }
        val legacyMobArmor = {
            reminders.add(
                "旧版（<1.20.5）非玩家没有 equipment 字段，已改用 ArmorItems 近似；" +
                    "Java nbt 的列表匹配不区分具体护甲槽位"
            )
            "nbt={ArmorItems:[{id:\"$itemId\"$countPart}]}"
        }

        // 根据位置类型转换
        return when (location) {
            // 主手：玩家用 SelectedItem、非玩家用 equipment.mainhand（旧版非玩家用 HandItems）
            "slot.weapon.mainhand" -> when (entityKind) {
                SelectorEntityKind.Kind.NON_PLAYER_ONLY ->
                    if (legacy) legacyMobHand() else "nbt={equipment:{mainhand:{id:\"$itemId\"$countPart}}}"
                SelectorEntityKind.Kind.PLAYER_ONLY ->
                    "nbt={SelectedItem:{id:\"$itemId\"$countPart}}"
                else -> {
                    reminders.add(getStringSafely(context, R.string.equipment_mainhand_ambiguous))
                    "nbt={SelectedItem:{id:\"$itemId\"$countPart}}"
                }
            }
            "slot.weapon.offhand" -> when {
                legacy && entityKind == SelectorEntityKind.Kind.NON_PLAYER_ONLY -> legacyMobHand()
                legacy -> legacyInv(-106)
                else -> "nbt={equipment:{offhand:{id:\"$itemId\"$countPart}}}"
            }
            "slot.armor.head" -> when {
                legacy && entityKind == SelectorEntityKind.Kind.NON_PLAYER_ONLY -> legacyMobArmor()
                legacy -> legacyInv(103)
                else -> "nbt={equipment:{head:{id:\"$itemId\"$countPart}}}"
            }
            "slot.armor.chest" -> when {
                legacy && entityKind == SelectorEntityKind.Kind.NON_PLAYER_ONLY -> legacyMobArmor()
                legacy -> legacyInv(102)
                else -> "nbt={equipment:{chest:{id:\"$itemId\"$countPart}}}"
            }
            "slot.armor.legs" -> when {
                legacy && entityKind == SelectorEntityKind.Kind.NON_PLAYER_ONLY -> legacyMobArmor()
                legacy -> legacyInv(101)
                else -> "nbt={equipment:{legs:{id:\"$itemId\"$countPart}}}"
            }
            "slot.armor.feet" -> when {
                legacy && entityKind == SelectorEntityKind.Kind.NON_PLAYER_ONLY -> legacyMobArmor()
                legacy -> legacyInv(100)
                else -> "nbt={equipment:{feet:{id:\"$itemId\"$countPart}}}"
            }
            "slot.hotbar", "slot.inventory" -> {
                // 物品栏 → Inventory
                // 转换规则：
                // - 基岩版 slot.hotbar,slot=0-8 → Java版 Inventory Slot 0-8（直接对应）
                // - 基岩版 slot.inventory,slot=0-... → Java版 Inventory Slot 9-...（需要+9）
                val slotNumbers = parseSlotRange(slot, location, reminders, context)
                if (slotNumbers.isEmpty()) {
                    if (slot == null || slot.isBlank()) {
                        reminders.add("hasitem $location 未指定 slot：Java 选择器 nbt 无法表示“该栏任意槽位”，已移除该条件")
                    }
                    ""
                } else {
                    // 构建多个槽位的 NBT
                    // parseSlotRange 已经返回了转换后的 Java 版槽位编号
                    val nbtItems = slotNumbers.map { slotNum ->
                        "{Slot:${slotNum}b,id:\"$itemId\"$countPart}"
                    }
                    "nbt={Inventory:[${nbtItems.joinToString(",")}]}"
                }
            }
            "slot.enderchest" -> {
                // 末影箱 -> EnderItems（Slot 就是箱内编号，不做 +9）
                // 2026-09-27 实测：基岩 slot.enderchest 可用 -> 与前置框那条路保持一致
                val slotNumbers = parseSlotRange(slot, location, reminders, context)
                if (slotNumbers.isEmpty()) {
                    if (slot == null || slot.isBlank()) {
                        reminders.add("hasitem $location 未指定 slot：Java 选择器 nbt 无法表示“该栏任意槽位”，已移除该条件")
                    }
                    ""
                } else {
                    val nbtItems = slotNumbers.map { "{Slot:${it}b,id:\"$itemId\"$countPart}" }
                    "nbt={EnderItems:[${nbtItems.joinToString(",")}]}"
                }
            }
            null -> {
                // 没有指定位置，使用通用格式（不指定槽位）
                "nbt={Inventory:[{id:\"$itemId\"$countPart}]}"
            }
            else -> {
                // 不支持的位置
                reminders.add(getStringSafely(context, R.string.hasitem_location_not_supported, location))
                ""
            }
        }
    }

    /**
     * 解析 hasitem 数组
     * 根据特别提醒.txt的要求:SelectedItem, Inventory, equipment这三大nbt参数不能放在同一个nbt大括里面
     * 需要返回多个独立的nbt参数
     */
    private fun parseHasitemArray(content: String, reminders: MutableList<String>, context: Context, legacy: Boolean = false, entityKind: SelectorEntityKind.Kind = SelectorEntityKind.Kind.AMBIGUOUS): String {
        // 如果内容为空，返回空字符串（表示移除该参数）
        if (content.trim().isEmpty()) {
            return ""
        }

        val objects = mutableListOf<String>()
        var braceCount = 0
        var currentObj = ""

        for (char in content + ",") {
            when (char) {
                '{' -> {
                    braceCount++
                    if (braceCount == 1) {
                        currentObj = "{"
                    } else {
                        currentObj += char
                    }
                }
                '}' -> {
                    braceCount--
                    currentObj += char
                    if (braceCount == 0 && currentObj.isNotEmpty()) {
                        // 去掉外层花括号
                        objects.add(currentObj.substring(1, currentObj.length - 1))
                        currentObj = ""
                    }
                }
                else -> {
                    if (braceCount > 0) {
                        currentObj += char
                    }
                }
            }
        }

        // 解析每个对象，分类处理
        val equipmentItems = mutableMapOf<String, String>()  // head, chest, legs, feet, offhand
        val inventoryItems = mutableListOf<String>()  // 物品栏物品
        val enderItems = mutableListOf<String>()  // 末影箱物品（Java 的 EnderItems）
        val selectedItem = mutableListOf<String>()  // 主手物品
        val legacyMobHandItems = mutableListOf<String>()
        val legacyMobArmorItems = mutableListOf<String>()
        var legacyMobHandWarned = false
        var legacyMobArmorWarned = false

        for (obj in objects) {
            val params = mutableMapOf<String, String>()
            // 使用智能解析来分割参数，正确处理嵌套的NBT结构
            val parts = parseHasitemObjectParams(obj)

            for (part in parts) {
                if ("=" in part) {
                    val equalIndex = part.indexOf('=')
                    val key = part.substring(0, equalIndex).trim()
                    val value = part.substring(equalIndex + 1).trim()
                    params[key] = value
                }
            }

            val item = params["item"]
            // 如果item为空或只有quantity/location/slot参数，跳过此对象
            if (item.isNullOrBlank()) {
                continue
            }

            val quantity = params["quantity"]
            val location = params["location"]
            val slot = params["slot"]

            // 处理物品ID
            val itemId = if (item.startsWith("minecraft:")) item else "minecraft:$item"

            // 与单对象那条路一致：item=air / quantity=0 / quantity=0.. 这三种 Java 的选择器写不出来，
            // 不能写成 count:0 / id:"minecraft:air"（那是"永远不匹配"的静默错误）-> 去掉该对象 + 提醒
            if (itemId == "minecraft:air") {
                reminders.add(getStringSafely(context, R.string.hasitem_air_cannot_express))
                continue
            }
            if (quantity == "0" || quantity == "0..") {
                reminders.add(
                    getStringSafely(
                        context,
                        if (quantity == "0") R.string.hasitem_quantity_zero_cannot_express
                        else R.string.hasitem_quantity_open_range_removed
                    )
                )
                continue
            }

            // 处理 quantity 范围
            val processedQuantity = processQuantityRange(quantity, reminders, context)
            val countPart = if (processedQuantity == null) ""
                else if (legacy) ",Count:${processedQuantity}b" else ",count:${processedQuantity}"
            // 旧版（pre-1.20.5）没有 equipment 字段：玩家副手/装备走 Inventory 数字槽
            // （头盔 103b/胸甲 102b/护腿 101b/靴子 100b/副手 -106b；1.20.4 实测）；
            // 非玩家生物走 HandItems / ArmorItems（列表匹配不区分具体槽位）。
            fun legacyInv(s: Int) = inventoryItems.add("{Slot:${s}b,id:\"$itemId\"$countPart}")
            fun legacyMobHand() {
                if (!legacyMobHandWarned) {
                    legacyMobHandWarned = true
                    reminders.add(
                        "旧版（<1.20.5）非玩家没有 equipment 字段，已改用 HandItems 近似；" +
                            "Java nbt 的列表匹配不区分主手/副手"
                    )
                }
                legacyMobHandItems.add("{id:\"$itemId\"$countPart}")
            }
            fun legacyMobArmor() {
                if (!legacyMobArmorWarned) {
                    legacyMobArmorWarned = true
                    reminders.add(
                        "旧版（<1.20.5）非玩家没有 equipment 字段，已改用 ArmorItems 近似；" +
                            "Java nbt 的列表匹配不区分具体护甲槽位"
                    )
                }
                legacyMobArmorItems.add("{id:\"$itemId\"$countPart}")
            }

            // 根据位置类型分类
            when (location) {
                "slot.weapon.mainhand" -> when (entityKind) {
                    SelectorEntityKind.Kind.NON_PLAYER_ONLY ->
                        if (legacy) legacyMobHand()
                        else equipmentItems["mainhand"] = "{id:\"$itemId\"$countPart}"
                    SelectorEntityKind.Kind.PLAYER_ONLY ->
                        selectedItem.add("{id:\"$itemId\"$countPart}")
                    else -> {
                        reminders.add(getStringSafely(context, R.string.equipment_mainhand_ambiguous))
                        selectedItem.add("{id:\"$itemId\"$countPart}")
                    }
                }
                "slot.weapon.offhand" -> if (legacy) {
                    if (entityKind == SelectorEntityKind.Kind.NON_PLAYER_ONLY) legacyMobHand() else legacyInv(-106)
                } else equipmentItems["offhand"] = "{id:\"$itemId\"$countPart}"
                "slot.armor.head" -> if (legacy) {
                    if (entityKind == SelectorEntityKind.Kind.NON_PLAYER_ONLY) legacyMobArmor() else legacyInv(103)
                } else equipmentItems["head"] = "{id:\"$itemId\"$countPart}"
                "slot.armor.chest" -> if (legacy) {
                    if (entityKind == SelectorEntityKind.Kind.NON_PLAYER_ONLY) legacyMobArmor() else legacyInv(102)
                } else equipmentItems["chest"] = "{id:\"$itemId\"$countPart}"
                "slot.armor.legs" -> if (legacy) {
                    if (entityKind == SelectorEntityKind.Kind.NON_PLAYER_ONLY) legacyMobArmor() else legacyInv(101)
                } else equipmentItems["legs"] = "{id:\"$itemId\"$countPart}"
                "slot.armor.feet" -> if (legacy) {
                    if (entityKind == SelectorEntityKind.Kind.NON_PLAYER_ONLY) legacyMobArmor() else legacyInv(100)
                } else equipmentItems["feet"] = "{id:\"$itemId\"$countPart}"
                "slot.hotbar", "slot.inventory" -> {
                    // 物品栏 → Inventory
                    // 转换规则：
                    // - 基岩版 slot.hotbar,slot=0-8 → Java版 Inventory Slot 0-8（直接对应）
                    // - 基岩版 slot.inventory,slot=0-... → Java版 Inventory Slot 9-...（需要+9）
                    val slotNumbers = parseSlotRange(slot, location, reminders, context)
                    if (slotNumbers.isEmpty()) {
                        if (slot == null || slot.isBlank()) {
                            reminders.add("hasitem $location 未指定 slot：Java 选择器 nbt 无法表示“该栏任意槽位”，已移除该条件")
                        }
                    } else {
                        // 构建多个槽位的 NBT
                        // parseSlotRange 已经返回了转换后的 Java 版槽位编号
                        for (slotNum in slotNumbers) {
                            inventoryItems.add("{Slot:${slotNum}b,id:\"$itemId\"$countPart}")
                        }
                    }
                }
                "slot.enderchest" -> {
                    // 末影箱 -> EnderItems（Slot 就是箱内编号，不做 +9）
                    val slotNumbers = parseSlotRange(slot, location, reminders, context)
                    if (slotNumbers.isEmpty()) {
                        if (slot == null || slot.isBlank()) {
                            reminders.add("hasitem $location 未指定 slot：Java 选择器 nbt 无法表示“该栏任意槽位”，已移除该条件")
                        }
                    } else {
                        for (slotNum in slotNumbers) {
                            enderItems.add("{Slot:${slotNum}b,id:\"$itemId\"$countPart}")
                        }
                    }
                }
                null -> {
                    // 没有指定位置，使用通用格式（不指定槽位）
                    inventoryItems.add("{id:\"$itemId\"$countPart}")
                }
                else -> {
                    reminders.add("hasitem 的 location \"$location\" 在 Java NBT 中没有对应写法，已移除该条件对象")
                }
            }
        }

        // 构建多个独立的nbt参数
        // 根据特别提醒.txt:SelectedItem, Inventory, equipment这三大nbt参数不能放在同一个nbt大括里面
        val nbtParams = mutableListOf<String>()

        // 添加 SelectedItem (独立的nbt参数)
        if (selectedItem.isNotEmpty()) {
            nbtParams.add("nbt={SelectedItem:${selectedItem[0]}}")
        }

        // 旧版非玩家生物的 HandItems / ArmorItems（近似）
        if (legacyMobHandItems.isNotEmpty()) {
            nbtParams.add("nbt={HandItems:[${legacyMobHandItems.joinToString(",")}]}")
        }
        if (legacyMobArmorItems.isNotEmpty()) {
            nbtParams.add("nbt={ArmorItems:[${legacyMobArmorItems.joinToString(",")}]}")
        }

        // 添加 equipment (独立的nbt参数)
        if (equipmentItems.isNotEmpty()) {
            val equipmentParts = equipmentItems.map { (key, value) -> "$key:$value" }
            nbtParams.add("nbt={equipment:{${equipmentParts.joinToString(",")}}}")
        }

        // 添加 Inventory (独立的nbt参数)
        if (inventoryItems.isNotEmpty()) {
            nbtParams.add("nbt={Inventory:[${inventoryItems.joinToString(",")}]}")
        }

        // 添加 EnderItems (独立的nbt参数)
        if (enderItems.isNotEmpty()) {
            nbtParams.add("nbt={EnderItems:[${enderItems.joinToString(",")}]}")
        }

        // 返回多个独立的nbt参数,用逗号分隔
        return if (nbtParams.isNotEmpty()) {
            nbtParams.joinToString(",")
        } else {
            ""
        }
    }

    /**
     * 解析 hasitem 对象的参数
     * 使用智能解析来正确处理嵌套的NBT结构
     */
    private fun parseHasitemObjectParams(obj: String): List<String> {
        val params = mutableListOf<String>()
        var braceCount = 0
        var bracketCount = 0
        var currentParam = ""
        var inStringValue = false
        var stringChar = '"'

        for (char in obj + ",") {
            when {
                !inStringValue && (char == '"' || char == '\'') -> {
                    inStringValue = true
                    stringChar = char
                    currentParam += char
                }
                inStringValue && char == stringChar -> {
                    inStringValue = false
                    currentParam += char
                }
                !inStringValue && char == '{' -> {
                    braceCount++
                    currentParam += char
                }
                !inStringValue && char == '}' -> {
                    braceCount--
                    currentParam += char
                }
                !inStringValue && char == '[' -> {
                    bracketCount++
                    currentParam += char
                }
                !inStringValue && char == ']' -> {
                    bracketCount--
                    currentParam += char
                }
                !inStringValue && char == ',' && braceCount == 0 && bracketCount == 0 -> {
                    if (currentParam.trim().isNotEmpty()) {
                        params.add(currentParam.trim())
                    }
                    currentParam = ""
                }
                else -> {
                    currentParam += char
                }
            }
        }

        return params
    }

    /**
     * 处理 nbt 参数转换为 hasitem 参数（Java版到基岩版）
     * 支持处理多个nbt参数,例如: @a[nbt={SelectedItem:{...}},nbt={Inventory:[...]}]
     */
    private fun convertNbtToHasitem(paramsPart: String, context: Context): Pair<String, List<String>> {
        val reminders = mutableListOf<String>()
        var result = paramsPart

        // 收集所有nbt参数的内容
        val allHasitemItems = mutableListOf<String>()
        var nbtMatches = mutableListOf<Pair<Int, String>>()  // (startIndex, fullMatch)
        var hasInventoryKey = false  // 标志：是否存在 Inventory 键
        val extraParams = mutableListOf<String>()
        val unconvertible = linkedSetOf<String>()

        // 查找所有nbt参数 - 使用更好的方法
        var searchStart = 0
        while (searchStart < result.length) {
            // 查找下一个nbt={
            val nbtIndex = result.indexOf("nbt={", searchStart)
            if (nbtIndex == -1) break

            // 提取完整的nbt内容（从第一个{开始到匹配的}结束）
            val nbtContent = extractNbtContent(result.substring(nbtIndex + 4))

            if (nbtContent != null) {
                val fullMatch = "nbt={" + nbtContent.substring(1, nbtContent.length - 1) + "}"
                nbtMatches.add(Pair(nbtIndex, fullMatch))

                // 检测是否存在 Inventory 键
                if ("Inventory" in nbtContent) {
                    hasInventoryKey = true
                }

                // 解析这个nbt参数
                val hasitemItems = parseNbtToHasitemItems(nbtContent, reminders, context)
                allHasitemItems.addAll(hasitemItems)
                extractNbtSelectorParams(nbtContent, extraParams, unconvertible)

                // 从当前nbt参数结束位置开始搜索下一个
                searchStart = nbtIndex + fullMatch.length
            } else {
                // 提取失败，跳过这个参数
                searchStart = nbtIndex + 1
            }
        }

        // 如果有nbt参数被转换,替换所有的nbt参数为一个hasitem参数
        if (nbtMatches.isNotEmpty()) {
            // 移除所有nbt参数
            for ((_, fullMatch) in nbtMatches) {
                result = result.replace(fullMatch, "")
            }

            // 清理多余的逗号
            result = result.replace(",,", ",")
            result = result.replace(",\\]".toRegex(), "]")

            // 如果成功解析出了hasitem物品，添加hasitem参数
            if (allHasitemItems.isNotEmpty()) {
                // 构建hasitem参数
                val hasitemResult = if (allHasitemItems.size == 1) {
                    "hasitem={${allHasitemItems[0]}}"
                } else {
                    "hasitem=[${allHasitemItems.joinToString(",") { "{$it}" }}]"
                }

                // 添加hasitem参数
                if (result.endsWith("]")) {
                    result = result.dropLast(1) + ",$hasitemResult]"
                } else if (result.endsWith("[")) {
                    result = result.dropLast(1) + "$hasitemResult]"
                } else {
                    result = "$result,$hasitemResult"
                }
            } else if (hasInventoryKey) {
                // 存在 Inventory 键但没有成功解析出hasitem物品，生成空的 hasitem 数组
                // 例如：nbt={Inventory:[]} -> hasitem=[]
                val hasitemResult = "hasitem=[]"

                // 添加hasitem参数
                if (result.endsWith("]")) {
                    result = result.dropLast(1) + ",$hasitemResult]"
                } else if (result.endsWith("[")) {
                    result = result.dropLast(1) + "$hasitemResult]"
                } else {
                    result = "$result,$hasitemResult"
                }
            } else {
                // 没有成功解析出hasitem物品，完全移除nbt参数并提醒用户
                // 但是如果原始nbt参数是空对象（nbt={}），应该保留它
                val isEmptyNbt = nbtMatches.any { (_, fullMatch) -> fullMatch == "nbt={}" }
                if (isEmptyNbt) {
                    // 恢复空nbt参数
                    result = if (result.isEmpty()) {
                        "nbt={}"
                    } else {
                        "$result,nbt={}"
                    }
                } else {
                    reminders.add(getStringSafely(context, R.string.java_nbt_param_not_supported))
                }
            }
        }

        // Tags / CustomName -> 基岩 tag= / name=（去重）
        for (p in extraParams.distinct()) {
            val already = result.split(',', '[', ']').any { it.trim() == p }
            if (!already) {
                result = if (result.isBlank()) p else "$result,$p"
            }
        }
        if (extraParams.isNotEmpty()) {
            reminders.add(getStringSafely(context, R.string.nbt_tags_name_converted))
        }
        if (unconvertible.isNotEmpty()) {
            reminders.add(
                getStringSafely(
                    context, R.string.nbt_keys_not_convertible_to_bedrock,
                    unconvertible.joinToString("、")
                )
            )
        }

        return result to reminders
    }

    /** 从 nbt 里提取基岩选择器能表达的 Tags/CustomName（Team 与其余键记为不可转）。 */
    private fun extractNbtSelectorParams(
        nbtContent: String,
        extra: MutableList<String>,
        unconvertible: MutableSet<String>
    ) {
        val map = SnbtLite.parseCompoundBody(nbtContent.trim().removeSurrounding("{", "}")) ?: return
        for ((k, v) in map) {
            when (k) {
                "Tags" -> (v as? SnbtLite.Value.ListV)?.items?.forEach { item ->
                    (item as? SnbtLite.Value.Str)?.v?.takeIf { it.isNotBlank() }?.let { extra.add("tag=$it") }
                }
                "CustomName" -> (v as? SnbtLite.Value.Str)?.v?.let {
                    val plain = SnbtLite.plainText(it)
                    extra.add("name=" + quoteSelectorValue(plain))
                }
                "Team" -> unconvertible.add("Team")
                "Inventory", "SelectedItem", "equipment", "Items", "HandItems", "ArmorItems", "item",
                "body_armor_item" -> Unit  // 由 hasitem 处理
                else -> unconvertible.add(k)
            }
        }
    }

    private fun quoteSelectorValue(v: String): String =
        if (v.any { it.isWhitespace() || it == ',' || it == ']' || it == '[' || it == '"' }) {
            "\"" + v.replace("\"", "\\\"") + "\""
        } else v

    /**
     * 提取完整的 nbt 内容
     * 提取从字符串开头开始到匹配的闭合花括号或方括号结束的所有内容
     * 保留key、方括号和所有的内层花括号
     * 正确处理字符串内容中的引号和转义字符
     */
    private fun extractNbtContent(str: String): String? {
        if (str.isEmpty()) return null

        var braceCount = 0
        var bracketCount = 0
        var result = StringBuilder()
        var inStringValue = false
        var stringChar = '"'
        var escaped = false

        // 确定最外层的括号类型
        var outerType: Char? = null
        for (char in str) {
            if (char == '{' && outerType == null) {
                outerType = '{'
                break
            } else if (char == '[' && outerType == null) {
                outerType = '['
                break
            }
        }

        for (char in str) {
            // 处理转义字符
            if (inStringValue && char == '\\' && !escaped) {
                escaped = true
                result.append(char)
                continue
            }

            when {
                inStringValue && char == stringChar && !escaped -> {
                    // 字符串结束
                    inStringValue = false
                    result.append(char)
                }
                !inStringValue && (char == '"' || char == '\'') -> {
                    // 字符串开始
                    inStringValue = true
                    stringChar = char
                    result.append(char)
                }
                !inStringValue && char == '{' -> {
                    braceCount++
                    result.append(char)
                }
                !inStringValue && char == '}' -> {
                    result.append(char)
                    braceCount--
                    if (outerType == '{' && braceCount == 0) {
                        // 最外层是花括号，遇到匹配的'}'，结束
                        return result.toString()
                    } else if (outerType == '[' && braceCount == 0 && bracketCount == 0) {
                        // 最外层是方括号，所有括号都关闭，结束
                        return result.toString()
                    }
                }
                !inStringValue && char == '[' -> {
                    bracketCount++
                    result.append(char)
                }
                !inStringValue && char == ']' -> {
                    result.append(char)
                    bracketCount--
                    if (outerType == '[' && bracketCount == 0) {
                        // 最外层是方括号，遇到匹配的']'，结束
                        return result.toString()
                    } else if (outerType == '{' && braceCount == 0 && bracketCount == 0) {
                        // 最外层是花括号，所有括号都关闭，结束
                        return result.toString()
                    }
                }
                else -> {
                    result.append(char)
                }
            }

            // 重置转义标志
            if (escaped) {
                escaped = false
            }
        }

        return null
    }

    /**
     * 解析 nbt 内容转换为 hasitem 物品列表
     * 返回hasitem物品的字符串列表,不进行格式化拼接
     */
    private fun parseNbtToHasitemItems(nbtContent: String, reminders: MutableList<String>, context: Context): List<String> {
        val hasitemItems = mutableListOf<String>()

        // 解析 SelectedItem - 使用智能提取方法
        val selectedItemMatch = extractKeyValue(nbtContent, "SelectedItem")
        if (selectedItemMatch != null) {
            val hasitemItem = parseNbtItemToHasitem(selectedItemMatch, "slot.weapon.mainhand", "0")
            if (hasitemItem.isNotEmpty()) {
                hasitemItems.add(hasitemItem)
            }
        }

        // 解析 equipment - 使用智能提取方法
        val equipmentMatch = extractKeyValue(nbtContent, "equipment")
        if (equipmentMatch != null) {
            // 移除外层花括号
            val innerContent = if (equipmentMatch.startsWith("{") && equipmentMatch.endsWith("}")) {
                equipmentMatch.substring(1, equipmentMatch.length - 1)
            } else {
                equipmentMatch
            }

            // 解析equipment的各个槽位
            val equipmentItems = parseEquipmentContent(innerContent, reminders, context)
            hasitemItems.addAll(equipmentItems)
        }

        // 解析 Inventory - 使用智能提取方法
        val inventoryMatch = extractKeyValue(nbtContent, "Inventory")
        if (inventoryMatch != null) {
            // 移除外层方括号
            val innerContent = if (inventoryMatch.startsWith("[") && inventoryMatch.endsWith("]")) {
                inventoryMatch.substring(1, inventoryMatch.length - 1)
            } else {
                inventoryMatch
            }

            // 解析Inventory中的每个物品
            val inventoryItems = parseInventoryContent(innerContent, reminders, context)
            hasitemItems.addAll(inventoryItems)
        }

        return hasitemItems
    }

    /**
     * 从 NBT 内容中提取键值对
     * 例如从 "SelectedItem:{id:\"...\"}" 提取 "{id:\"...\"}"
     */
    private fun extractKeyValue(nbtContent: String, key: String): String? {
        // 查找键的位置，使用更严格的边界匹配
        // 确保不会匹配其他键名中包含此键名作为子串的情况（例如不会从 "SelectedItem" 中匹配 "Inventory"）
        val keyPattern = Regex("(^|,|\\{)\\s*$key\\s*:\\s*")
        val match = keyPattern.find(nbtContent) ?: return null

        val startIndex = match.range.last + 1
        // 从键的后面开始解析
        val remaining = nbtContent.substring(startIndex).trim()

        // 如果remaining为空，返回null
        if (remaining.isEmpty()) return null

        // 判断值的类型
        val firstChar = remaining.firstOrNull()
        return when (firstChar) {
            '{' -> extractBraceContent(remaining)
            '[' -> extractBracketContent(remaining)
            '"' -> {
                // 字符串值
                val endQuote = remaining.indexOf('"', 1)
                if (endQuote > 0) {
                    remaining.substring(0, endQuote + 1)
                } else {
                    remaining
                }
            }
            else -> {
                // 其他值（数字、布尔值等）
                // 提取直到遇到逗号、花括号或字符串结束
                var braceCount = 0
                var result = StringBuilder()
                var inStringValue = false
                var stringChar = '"'
                
                for (char in remaining) {
                    when {
                        !inStringValue && (char == '"' || char == '\'') -> {
                            inStringValue = true
                            stringChar = char
                            result.append(char)
                        }
                        inStringValue && char == stringChar -> {
                            inStringValue = false
                            result.append(char)
                        }
                        !inStringValue && char == '{' -> {
                            braceCount++
                            result.append(char)
                        }
                        !inStringValue && char == '}' -> {
                            if (braceCount > 0) {
                                braceCount--
                                result.append(char)
                            } else {
                                // 遇到外层的 '}'，结束
                                break
                            }
                        }
                        !inStringValue && char == ',' && braceCount == 0 -> {
                            // 遇到分隔符，结束
                            break
                        }
                        else -> {
                            result.append(char)
                        }
                    }
                }
                
                val resultStr = result.toString().trim()
                if (resultStr.isEmpty()) null else resultStr
            }
        }
    }

    /**
     * 提取花括号内容（包括外层花括号）
     */
    private fun extractBraceContent(str: String): String? {
        if (str.isEmpty() || str.first() != '{') return null

        var braceCount = 0
        var result = StringBuilder()

        for (char in str) {
            when (char) {
                '{' -> {
                    braceCount++
                    result.append(char)
                }
                '}' -> {
                    braceCount--
                    result.append(char)
                    if (braceCount == 0) {
                        // 最外层的 '}'，结束
                        return result.toString()
                    }
                }
                else -> {
                    if (braceCount > 0) {
                        result.append(char)
                    }
                }
            }
        }

        return null
    }

    /**
     * 提取方括号内容（包括外层方括号）
     */
    private fun extractBracketContent(str: String): String? {
        var bracketCount = 0
        var result = StringBuilder()

        for (char in str) {
            when (char) {
                '[' -> {
                    bracketCount++
                    result.append(char)
                }
                ']' -> {
                    bracketCount--
                    result.append(char)
                    if (bracketCount == 0) {
                        return result.toString()
                    }
                }
                else -> {
                    if (bracketCount > 0) {
                        result.append(char)
                    }
                }
            }
        }

        return null
    }

    /**
     * 解析 nbt 内容转换为 hasitem
     * 格式化输出为hasitem参数格式
     */
    private fun parseNbtToHasitem(nbtContent: String, reminders: MutableList<String>, context: Context): String {
        val hasitemItems = parseNbtToHasitemItems(nbtContent, reminders, context)

        return if (hasitemItems.size == 1) {
            "{${hasitemItems[0]}}"
        } else if (hasitemItems.size > 1) {
            "[${hasitemItems.joinToString(",") { "{$it}" }}]"
        } else {
            ""
        }
    }

    /**
     * 解析 equipment 内容
     */
    private fun parseEquipmentContent(equipmentData: String, reminders: MutableList<String>, context: Context): List<String> {
        val items = mutableListOf<String>()

        // 解析equipment中的每个槽位
        // 使用智能解析，正确处理嵌套的NBT结构
        var braceCount = 0
        var currentKey = ""
        var currentValue = ""
        var inKey = true

        for (char in equipmentData.trim()) {
            when {
                char == '{' -> {
                    braceCount++
                    if (braceCount == 1 && inKey) {
                        // 开始值部分
                        inKey = false
                        currentValue = "{"
                    } else {
                        currentValue += char
                    }
                }
                char == '}' -> {
                    braceCount--
                    if (braceCount == 0 && !inKey) {
                        currentValue += char
                        // 完成一个槽位的解析
                        if (currentKey.isNotEmpty() && currentValue.isNotEmpty()) {
                            val location = when (currentKey.trim()) {
                                "mainhand" -> "slot.weapon.mainhand"
                                "head" -> "slot.armor.head"
                                "chest" -> "slot.armor.chest"
                                "legs" -> "slot.armor.legs"
                                "feet" -> "slot.armor.feet"
                                "offhand" -> "slot.weapon.offhand"
                                else -> null
                            }
                            if (location != null) {
                                val hasitemItem = parseNbtItemToHasitem(currentValue, location, "0")
                                if (hasitemItem.isNotEmpty()) {
                                    items.add(hasitemItem)
                                }
                            }
                        }
                        // 重置状态
                        currentKey = ""
                        currentValue = ""
                        inKey = true
                    } else {
                        currentValue += char
                    }
                }
                char == ':' && braceCount == 0 -> {
                    // 键值分隔符
                    inKey = false
                }
                char == ',' && braceCount == 0 -> {
                    // 分隔符，跳过
                }
                else -> {
                    if (inKey) {
                        currentKey += char
                    } else {
                        currentValue += char
                    }
                }
            }
        }

        return items
    }

    /**
     * 解析 Inventory 内容
     */
    private fun parseInventoryContent(inventoryData: String, reminders: MutableList<String>, context: Context): List<String> {
        val items = mutableListOf<String>()

        // 解析Inventory中的每个物品
        // 使用智能解析，正确处理嵌套的NBT结构
        var braceCount = 0
        var currentItem = ""

        for (char in inventoryData.trim()) {
            when {
                char == '{' -> {
                    braceCount++
                    currentItem += char
                }
                char == '}' -> {
                    braceCount--
                    currentItem += char
                    if (braceCount == 0 && currentItem.isNotEmpty()) {
                        // 完成一个物品的解析
                        val hasitemItem = parseInventoryItemToHasitem(currentItem, reminders, context)
                        if (hasitemItem.isNotEmpty()) {
                            items.add(hasitemItem)
                        }
                        currentItem = ""
                    }
                }
                else -> {
                    if (braceCount > 0) {
                        currentItem += char
                    }
                }
            }
        }

        return items
    }

    /**
     * 解析单个 Inventory 物品转换为 hasitem 格式
     */
    private fun parseInventoryItemToHasitem(itemData: String, reminders: MutableList<String>, context: Context): String {
        // 提取 Slot（支持带b后缀和不带b后缀）
        val slotPattern = "Slot\\s*:\\s*(-?\\d+)[bB]?".toRegex()
        val slotMatch = slotPattern.find(itemData)
        val slotNum = slotMatch?.groupValues?.get(1)?.toIntOrNull()

        // Java 1.9–1.21.4 玩家 Inventory 数字槽：-106 副手、100-103 靴/腿/胸/头
        if (slotNum != null && slotNum < 0 && slotNum != -106) {
            reminders.add("注意：Java版 Inventory 槽位 $slotNum 无效，已忽略该物品")
            return ""
        }

        // 如果没有Slot，不添加location和slot参数
        if (slotNum == null) {
            // 提取 id
            val idPattern = "id\\s*:\\s*[\"']([^\"']+)[\"']".toRegex()
            val idMatch = idPattern.find(itemData)
            val itemId = idMatch?.groupValues?.get(1) ?: return ""

            // 移除 minecraft: 前缀
            val cleanItemId = if (itemId.startsWith("minecraft:")) {
                itemId.substring(10)
            } else {
                itemId
            }

            // 提取 Count（nbt中使用大写Count，也支持小写count，也支持不带b后缀）
            val countPattern = "[Cc]ount\\s*:\\s*(\\d+)[bB]?".toRegex()
            val countMatch = countPattern.find(itemData)

            val itemStr = mutableListOf("item=$cleanItemId")

            if (countMatch != null) {
                // 转换为quantity（hasitem中使用quantity）
                itemStr.add("quantity=${countMatch.groupValues[1]}")
            }

            return itemStr.joinToString(",")
        }

        // 如果有Slot，确定位置类型
        // 转换规则：
        // - Java版 Slot 0-8 → 基岩版 slot.hotbar 0-8（直接对应）
        // - Java版 Slot 9-35 → 基岩版 slot.inventory (Slot-9)
        val (location, hasitemSlot) = when (slotNum) {
            -106 -> "slot.weapon.offhand" to "0"
            100 -> "slot.armor.feet" to "0"
            101 -> "slot.armor.legs" to "0"
            102 -> "slot.armor.chest" to "0"
            103 -> "slot.armor.head" to "0"
            in 0..8 -> "slot.hotbar" to slotNum.toString()
            in 9..35 -> {
                reminders.add("注意：Java版 Inventory 槽位 $slotNum 已转换为基岩版 slot.inventory 槽位 ${slotNum - 9}")
                "slot.inventory" to (slotNum - 9).toString()
            }
            else -> {
                reminders.add("注意：Java版 Inventory 槽位 $slotNum 超出 0-35，已忽略该物品")
                return ""
            }
        }

        return parseNbtItemToHasitem(itemData, location, hasitemSlot)
    }

    /**
     * 解析单个 NBT 物品转换为 hasitem 格式
     */
    private fun parseNbtItemToHasitem(
        itemData: String,
        location: String,
        slot: String
    ): String {
        // 提取 id
        val idPattern = "id\\s*:\\s*[\"']([^\"']+)[\"']".toRegex()
        val idMatch = idPattern.find(itemData)
        val itemId = idMatch?.groupValues?.get(1) ?: return ""

        // 移除 minecraft: 前缀
        val cleanItemId = if (itemId.startsWith("minecraft:")) {
            itemId.substring(10)
        } else {
            itemId
        }

        // 提取 Count（nbt中使用大写Count，也支持小写count，也支持不带b后缀）
        val countPattern = "[Cc]ount\\s*:\\s*(\\d+)[bB]?".toRegex()
        val countMatch = countPattern.find(itemData)

        val itemStr = mutableListOf("item=$cleanItemId")
        itemStr.add("location=$location")
        itemStr.add("slot=$slot")

        if (countMatch != null) {
            // 转换为quantity（hasitem中使用quantity）
            itemStr.add("quantity=${countMatch.groupValues[1]}")
        }

        return itemStr.joinToString(",")
    }

    /**
     * 处理 quantity 范围
     * 返回处理后的数量（整数），并添加提醒信息
     */
    private fun processQuantityRange(
        quantity: String?,
        reminders: MutableList<String>,
        context: Context
    ): String? {
        if (quantity == null) return null

        return when {
            // 注意：这里原来有个 `quantity == "0.." -> null` 的特判（"不做过滤"），
            // 但那会让输出变成"必须有该物品"，与语义相反。
            // 按 2026-09-26 定的规则：0.. 取单值 0 -> count:0（= 没有这个物品，等同 scores 的 !x），
            // 所以交给下面的 endsWith("..") 分支处理（取 0 并提醒）。
            quantity.endsWith("..") -> {
                // 2.. 或 2.5.. 取向上取整的值（整数堆叠数至少 >= min）
                val value = quantity.substringBefore("..").toDoubleOrNull()?.let { kotlin.math.ceil(it).toInt() }
                if (value != null && value >= 1) {
                    // 模板要两个参数（原值、转换后的值）：只传一个会在真机上抛
                    // MissingFormatArgumentException 并被兜底吞掉，用户看到的是一串 %1$s
                    reminders.add(getStringSafely(context, R.string.hasitem_quantity_min_only, value, value))
                    value.toString()
                } else if (value != null) {
                    reminders.add("hasitem quantity=$quantity 取整后小于 1，Java 物品数量没有对应写法，已移除数量限制")
                    null
                } else null
            }
            quantity.startsWith("..") -> {
                // ..5 或 ..5.6 取向下取整的值（整数堆叠数最多 <= max）
                val value = quantity.substringAfter("..").toDoubleOrNull()?.let { kotlin.math.floor(it).toInt() }
                if (value != null && value >= 1) {
                    reminders.add(getStringSafely(context, R.string.hasitem_quantity_max_only, value, value))
                    value.toString()
                } else if (value != null) {
                    reminders.add("hasitem quantity=$quantity 取整后小于 1，Java 物品数量没有对应写法，已移除数量限制")
                    null
                } else null
            }
            ".." in quantity -> {
                // 3..5 取中间值（四舍五入）
                val parts = quantity.split("..")
                if (parts.size == 2) {
                    val min = parts[0].toDoubleOrNull()
                    val max = parts[1].toDoubleOrNull()
                    if (min != null && max != null) {
                        val midValue = ((min + max) / 2.0).roundToInt()
                        if (midValue < 1) {
                            reminders.add("hasitem quantity=$quantity 取整后小于 1，Java 物品数量没有对应写法，已移除该条件")
                            null
                        } else {
                            reminders.add(getStringSafely(context, R.string.hasitem_quantity_range, min.roundToInt(), max.roundToInt(), midValue))
                            midValue.toString()
                        }
                    } else null
                } else null
            }
            quantity.startsWith("!") -> {
                // !5 不支持，返回 null 并提醒
                reminders.add(getStringSafely(context, R.string.hasitem_quantity_negation_not_supported))
                null
            }
            else -> {
                // 单个数字，直接使用（四舍五入）
                val value = quantity.toDoubleOrNull()?.roundToInt()
                if (value != null && value >= 1) {
                    val originalValue = quantity.toDoubleOrNull()
                    if (originalValue != null && originalValue % 1.0 != 0.0) {
                        // 如果是小数，添加提醒信息
                        reminders.add(getStringSafely(context, R.string.hasitem_quantity_rounded, originalValue, value))
                    }
                    value.toString()
                } else {
                    if (!quantity.startsWith("!")) {
                        reminders.add("hasitem quantity=$quantity 取整后小于 1，Java 物品数量没有对应写法，已移除数量限制")
                    }
                    null
                }
            }
        }
    }

    /**
     * 解析 slot 范围（基岩版到Java版）
     * 返回Java版的槽位编号列表
     *
     * 转换规则：
     * - 基岩版 slot.hotbar,slot=0-8 → Java版 Inventory Slot 0-8（直接对应）
     * - 基岩版 slot.inventory,slot=0 → Java版 Inventory Slot 9（需要 +9）
     */
    private fun parseSlotRange(
        slot: String?,
        location: String,
        reminders: MutableList<String>,
        context: Context
    ): List<Int> {
        if (slot == null) return emptyList()

        val slotNumbers = mutableListOf<Int>()

        when {
            slot.endsWith("..") -> {
                // 0.. 或 0.5.. 取向上取整的值
                val value = slot.substringBefore("..").toDoubleOrNull()?.let { kotlin.math.ceil(it).toInt() }
                if (value != null) {
                    slotNumbers.add(value)
                    reminders.add(getStringSafely(context, R.string.hasitem_slot_min_only, value))
                }
            }
            slot.startsWith("..") -> {
                // ..8 或 ..8.6 取向下取整的值
                val value = slot.substringAfter("..").toDoubleOrNull()?.let { kotlin.math.floor(it).toInt() }
                if (value != null) {
                    slotNumbers.add(value)
                    reminders.add(getStringSafely(context, R.string.hasitem_slot_max_only, value))
                }
            }
            ".." in slot -> {
                // 3..5 取中间值（四舍五入）
                val parts = slot.split("..")
                if (parts.size == 2) {
                    val min = parts[0].toDoubleOrNull()
                    val max = parts[1].toDoubleOrNull()
                    if (min != null && max != null) {
                        val midValue = ((min + max) / 2.0).roundToInt()
                        slotNumbers.add(midValue)
                        reminders.add(getStringSafely(context, R.string.hasitem_slot_range, min.roundToInt(), max.roundToInt(), midValue))
                    }
                }
            }
            slot.startsWith("!") -> {
                // !0 不支持
                reminders.add(getStringSafely(context, R.string.hasitem_slot_negation_not_supported))
            }
            else -> {
                // 单个槽位（四舍五入）
                val value = slot.toDoubleOrNull()?.roundToInt()
                if (value != null) {
                    val originalValue = slot.toDoubleOrNull()
                    if (originalValue != null && originalValue % 1.0 != 0.0) {
                        // 如果是小数，添加提醒信息
                        reminders.add(getStringSafely(context, R.string.hasitem_slot_rounded, originalValue, value))
                    }
                    slotNumbers.add(value)
                }
            }
        }

        val maxInput = when (location) {
            "slot.hotbar" -> 8
            "slot.inventory", "slot.enderchest" -> 26
            else -> Int.MAX_VALUE
        }
        // 转换槽位编号：基岩版到Java版；非法/越界槽位不能生成错误 Slot
        return slotNumbers.mapNotNull { slotNum ->
            if (slotNum < 0 || slotNum > maxInput) {
                reminders.add("hasitem $location 的槽位 $slotNum 无效（范围 0..$maxInput），已忽略该槽位")
                null
            } else when (location) {
                "slot.hotbar" -> slotNum  // slot.hotbar 0-8 → Inventory 0-8
                "slot.inventory" -> slotNum + 9  // slot.inventory 0 → Inventory 9
                else -> slotNum
            }
        }
    }
    
    /**
     * JAVA/基岩混合模式转换
     * 当输入的选择器同时包含Java版和基岩版特有参数时：
     * - Java版输出：保留Java版特有参数，转换基岩版参数，然后合并
     * - 基岩版输出：保留基岩版特有参数，转换Java版参数，然后合并
     */
    fun convertForMixedMode(
        selector: String,
        context: Context,
        reminders: MutableList<String>,
        nbtSyntax: com.tellraw.app.util.VersionDiff.NbtSyntax = com.tellraw.app.util.VersionDiff.NbtSyntax.MODERN
    ): Pair<String, String> {
        // 提取选择器变量和参数
        if ('[' !in selector || ']' !in selector) {
            // 没有参数，直接返回
            return selector to selector
        }
        
        val selectorVar = selector.substringBefore('[')
        val paramsPart = selector.substringAfter('[').substringBeforeLast(']')
        
        // 分割参数
        val params = mutableListOf<String>()
        var currentParam = ""
        var braceCount = 0
        var bracketCount = 0
        var inStringValue = false
        var stringChar = '"'
        
        for (char in paramsPart) {
            when {
                !inStringValue && (char == '"' || char == '\'') -> {
                    inStringValue = true
                    stringChar = char
                    currentParam += char
                }
                inStringValue && char == stringChar -> {
                    inStringValue = false
                    currentParam += char
                }
                !inStringValue && char == '{' -> {
                    braceCount++
                    currentParam += char
                }
                !inStringValue && char == '}' -> {
                    braceCount--
                    currentParam += char
                }
                !inStringValue && char == '[' -> {
                    bracketCount++
                    currentParam += char
                }
                !inStringValue && char == ']' -> {
                    bracketCount--
                    currentParam += char
                }
                !inStringValue && char == ',' && braceCount == 0 && bracketCount == 0 -> {
                    if (currentParam.trim().isNotEmpty()) {
                        params.add(currentParam.trim())
                    }
                    currentParam = ""
                }
                else -> {
                    currentParam += char
                }
            }
        }
        
        if (currentParam.trim().isNotEmpty()) {
            params.add(currentParam.trim())
        }
        
        // 分类参数：Java版特有、基岩版特有、通用
        val javaParams = mutableListOf<String>()
        val bedrockParams = mutableListOf<String>()
        val commonParams = mutableListOf<String>()
        
        for (param in params) {
            if ('=' in param) {
                val paramName = param.split('=')[0].trim()
                when {
                    paramName in JAVA_SPECIFIC_PARAMS -> javaParams.add(param)
                    paramName in BEDROCK_SPECIFIC_PARAMS -> bedrockParams.add(param)
                    else -> commonParams.add(param)
                }
            } else {
                commonParams.add(param)
            }
        }
        
        // 只有同时包含Java版和基岩版特有参数时，才进行混合模式转换
        if (javaParams.isEmpty() || bedrockParams.isEmpty()) {
            // 没有同时包含两版特有参数，返回原始选择器
            return selector to selector
        }
        
        // 构建Java版输出：保留Java版特有参数，转换基岩版参数，合并通用参数
        val javaConvertedParams = javaParams.toMutableList()
        
        // 转换基岩版参数到Java版。
        // 合成选择器的变量名不能丢实体种类：hasitem 主手要看"玩家 SelectedItem / 非玩家 equipment"，
        // 因此把真实选择器分析出的种类显式传进去（反例：@e[type=zombie,…,hasitem=…]）。
        val realEntityKind = SelectorEntityKind.analyze(selector)
        val tempBedrockParamsPart = bedrockParams.joinToString(",")
        val (javaConvertedBedrock, _, javaReminders) = filterSelectorParameters(
            "$selectorVar[$tempBedrockParamsPart]",
            SelectorType.JAVA,
            context,
            nbtSyntax,
            null,
            realEntityKind
        )
        reminders.addAll(javaReminders)
        val javaVar = javaConvertedBedrock.substringBefore('[')
        // 提取转换后的参数
        if ('[' in javaConvertedBedrock && ']' in javaConvertedBedrock) {
            val convertedParams = javaConvertedBedrock.substringAfter('[').substringBeforeLast(']')
            if (convertedParams.isNotEmpty()) {
                javaConvertedParams.addAll(convertedParams.split(',').map { it.trim() })
            }
        }
        
        // 添加通用参数
        javaConvertedParams.addAll(commonParams)
        
        val javaOutput = if (javaConvertedParams.isNotEmpty()) {
            "$javaVar[${javaConvertedParams.joinToString(",")}]"
        } else {
            javaVar
        }

        // 合并Java版输出中的重复参数
        // 在JAVA/基岩混合模式下，使用混合模式合并逻辑（取所有最小值的最小值和所有最大值的最大值）
        val javaOutputWithMergedParams = if ('[' in javaOutput && ']' in javaOutput) {
            val javaSelectorVarPart = javaOutput.substringBefore('[')
            val javaParamsPart = javaOutput.substringAfter('[').substringBeforeLast(']')
            val mergedJavaParams = mergeDuplicateParameters(javaParamsPart, mixedMode = true)
            if (mergedJavaParams.isNotEmpty()) {
                "$javaSelectorVarPart[$mergedJavaParams]"
            } else {
                javaSelectorVarPart
            }
        } else {
            javaOutput
        }

        // 构建基岩版输出：保留基岩版特有参数，转换Java版参数，合并通用参数
        val bedrockConvertedParams = bedrockParams.toMutableList()
        
        // 转换Java版参数到基岩版
        val tempJavaParamsPart = javaParams.joinToString(",")
        val (bedrockConvertedJava, _, bedrockReminders) = filterSelectorParameters(
            "$selectorVar[$tempJavaParamsPart]",
            SelectorType.BEDROCK,
            context,
            nbtSyntax,
            null,
            realEntityKind
        )
        reminders.addAll(bedrockReminders)
        val bedrockVar = bedrockConvertedJava.substringBefore('[')
        // 提取转换后的参数
        if ('[' in bedrockConvertedJava && ']' in bedrockConvertedJava) {
            val convertedParams = bedrockConvertedJava.substringAfter('[').substringBeforeLast(']')
            if (convertedParams.isNotEmpty()) {
                bedrockConvertedParams.addAll(convertedParams.split(',').map { it.trim() })
            }
        }
        
        // 添加通用参数
        bedrockConvertedParams.addAll(commonParams)
        
        val bedrockOutput = if (bedrockConvertedParams.isNotEmpty()) {
            "$bedrockVar[${bedrockConvertedParams.joinToString(",")}]"
        } else {
            bedrockVar
        }

        // 合并基岩版输出中的重复参数
        val bedrockOutputWithMergedParams = if ('[' in bedrockOutput && ']' in bedrockOutput) {
            val bedrockSelectorVarPart = bedrockOutput.substringBefore('[')
            val bedrockParamsPart = bedrockOutput.substringAfter('[').substringBeforeLast(']')
            val mergedBedrockParams = mergeDuplicateParameters(bedrockParamsPart, mixedMode = true)
            if (mergedBedrockParams.isNotEmpty()) {
                "$bedrockSelectorVarPart[$mergedBedrockParams]"
            } else {
                bedrockSelectorVarPart
            }
        } else {
            bedrockOutput
        }
        
        // 混合后的 Java 选择器也要过一遍 Java 过滤：common 参数里的 scores=! 等基岩写法必须处理
        val (javaFiltered, _, filterReminders) = filterSelectorParameters(
            javaOutputWithMergedParams, SelectorType.JAVA, context, nbtSyntax, null, realEntityKind
        )
        reminders.addAll(filterReminders)

        // 添加提醒信息
        reminders.add(getStringSafely(context, R.string.java_bedrock_mixed_mode_active))

        return javaFiltered to bedrockOutputWithMergedParams
    }
}