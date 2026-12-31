package com.tellraw.app.model

/**
 * Java Edition 26.3 粒子数据格式 schema（对应 /particle、区域效果云 custom_particle、
 * 群系/魔咒 JSON 中的粒子对象）。字段与 26.3 server.jar 的 ParticleTypes / ParticleOption codec
 * 及真实服务端 data get 核对。
 */
object JavaParticleSchema {

    enum class ConfigKind {
        SIMPLE,
        BLOCK_STATE,
        POWER,
        DUST,
        DUST_TRANSITION,
        SPELL,
        COLOR,
        ITEM,
        SCULK_CHARGE,
        SHRIEK,
        TRAIL,
        VIBRATION,
        GEYSER,
        GEYSER_BASE
    }

    val TYPES: Map<String, ConfigKind> = linkedMapOf<String, ConfigKind>().apply {
        // 26.3 原版全部 128 种粒子；未列出的默认是 SimpleParticleType（无配置字段）。
        listOf(
            "angry_villager", "bubble", "sulfur_bubbles", "noxious_gas", "noxious_gas_cloud",
            "cloud", "copper_fire_flame", "crit", "damage_indicator", "dripping_lava",
            "falling_lava", "landing_lava", "dripping_water", "falling_water", "elder_guardian",
            "enchanted_hit", "enchant", "end_rod", "explosion_emitter", "explosion", "gust",
            "small_gust", "gust_emitter_large", "gust_emitter_small", "sonic_boom", "firework",
            "fishing", "flame", "infested", "cherry_leaves", "pale_oak_leaves",
            "red_poplar_leaves", "orange_poplar_leaves", "yellow_poplar_leaves",
            "sculk_soul", "sculk_charge_pop", "soul_fire_flame", "soul", "happy_villager",
            "composter", "heart", "pause_mob_growth", "reset_mob_growth", "item_slime",
            "item_cobweb", "item_snowball", "large_smoke", "lava", "mycelium", "note", "poof",
            "portal", "rain", "smoke", "white_smoke", "sneeze", "spit", "squid_ink",
            "sweep_attack", "totem_of_undying", "underwater", "splash", "witch", "bubble_pop",
            "current_down", "bubble_column_up", "nautilus", "dolphin", "campfire_cosy_smoke",
            "campfire_signal_smoke", "dripping_honey", "falling_honey", "landing_honey",
            "falling_nectar", "falling_spore_blossom", "ash", "crimson_spore", "warped_spore",
            "spore_blossom_air", "dripping_obsidian_tear", "falling_obsidian_tear",
            "landing_obsidian_tear", "reverse_portal", "white_ash", "small_flame", "snowflake",
            "dripping_dripstone_lava", "falling_dripstone_lava", "dripping_dripstone_water",
            "falling_dripstone_water", "glow_squid_ink", "glow", "wax_on", "wax_off",
            "electric_spark", "scrape", "egg_crack", "dust_plume", "trial_spawner_detection",
            "trial_spawner_detection_ominous", "vault_connection", "ominous_spawning",
            "raid_omen", "trial_omen", "firefly", "sulfur_cube_goo"
        ).forEach { put("minecraft:$it", ConfigKind.SIMPLE) }
        listOf("block", "block_marker", "falling_dust", "dust_pillar", "block_crumble")
            .forEach { put("minecraft:$it", ConfigKind.BLOCK_STATE) }
        put("minecraft:dragon_breath", ConfigKind.POWER)
        put("minecraft:dust", ConfigKind.DUST)
        put("minecraft:dust_color_transition", ConfigKind.DUST_TRANSITION)
        listOf("effect", "instant_effect").forEach { put("minecraft:$it", ConfigKind.SPELL) }
        listOf("entity_effect", "flash", "tinted_leaves").forEach { put("minecraft:$it", ConfigKind.COLOR) }
        put("minecraft:item", ConfigKind.ITEM)
        put("minecraft:sculk_charge", ConfigKind.SCULK_CHARGE)
        put("minecraft:shriek", ConfigKind.SHRIEK)
        put("minecraft:trail", ConfigKind.TRAIL)
        put("minecraft:vibration", ConfigKind.VIBRATION)
        put("minecraft:geyser", ConfigKind.GEYSER)
        listOf("geyser_base", "geyser_poof", "geyser_plume")
            .forEach { put("minecraft:$it", ConfigKind.GEYSER_BASE) }
    }

    val PARTICLE_IDS: List<String> get() = TYPES.keys.toList()

    data class Result(val ok: Boolean, val errors: List<String>, val warnings: List<String>) {
        val message: String
            get() = (errors + warnings).joinToString("；")
    }

    fun normalizeType(raw: String): String {
        val t = raw.trim().lowercase()
        return if (t.contains(':')) t else "minecraft:$t"
    }

    fun kindOf(type: String): ConfigKind? = TYPES[normalizeType(type)]

    fun validateText(text: String): Result {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return Result(true, emptyList(), emptyList())
        val value = SnbtLite.parseValue(trimmed)
            ?: return Result(false, listOf("custom_particle 不是合法 SNBT"), emptyList())
        return validate(value)
    }

    fun validate(value: SnbtLite.Value?): Result {
        val errors = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        val map = (value as? SnbtLite.Value.Compound)?.map
        if (map == null) {
            return Result(false, listOf("粒子对象必须是复合 SNBT { type:\"minecraft:...\", ... }"), emptyList())
        }
        val rawType = (map["type"] as? SnbtLite.Value.Str)?.v?.trim()
        if (rawType.isNullOrEmpty()) {
            errors.add("缺少粒子类型字段 type")
            return Result(false, errors, warnings)
        }
        val type = normalizeType(rawType)
        val kind = TYPES[type]
        if (kind == null) {
            errors.add("未知粒子类型 $type（26.3 原版共 ${TYPES.size} 种，未收录模组粒子）")
            return Result(false, errors, warnings)
        }

        fun num(key: String): Double? = (map[key] as? SnbtLite.Value.Num)?.v
        fun requireNum(key: String, range: ClosedFloatingPointRange<Double>? = null): Double? {
            val v = num(key)
            if (v == null) {
                errors.add("$type 缺少数值字段 $key")
                return null
            }
            if (range != null && v !in range) errors.add("$type 的 $key=$v 超出范围 ${range.start}..${range.endInclusive}")
            return v
        }
        fun requireInt(key: String, min: Int? = null, max: Int? = null): Int? {
            val v = num(key)
            if (v == null) {
                errors.add("$type 缺少整数字段 $key")
                return null
            }
            val i = v.toInt()
            if (v != i.toDouble()) errors.add("$type 的 $key 必须是整数")
            if (min != null && i < min) errors.add("$type 的 $key 不能小于 $min")
            if (max != null && i > max) errors.add("$type 的 $key 不能大于 $max")
            return i
        }
        fun listValue(key: String): List<SnbtLite.Value>? =
            (map[key] as? SnbtLite.Value.ListV)?.items
        fun requireVec3(key: String, intOnly: Boolean): List<SnbtLite.Value>? {
            val list = listValue(key)
            if (list == null) {
                errors.add("$type 缺少 3D 坐标列表 $key")
                return null
            }
            if (list.size != 3) {
                errors.add("$type 的 $key 必须是 3 个坐标（X,Y,Z），实际 ${list.size} 个")
                return null
            }
            list.forEachIndexed { i, v ->
                val n = (v as? SnbtLite.Value.Num)?.v
                if (n == null) errors.add("$type 的 $key[$i] 不是数字")
                else if (intOnly && n != n.toInt().toDouble()) errors.add("$type 的 $key[$i] 必须是整数")
            }
            return list
        }
        fun checkColor(key: String, listSizes: Set<Int>) {
            val v = map[key] ?: run { errors.add("$type 缺少颜色字段 $key"); return }
            when (v) {
                is SnbtLite.Value.Num -> Unit
                is SnbtLite.Value.ListV -> {
                    if (v.items.size !in listSizes) {
                        errors.add("$type 的 $key 颜色列表长度应为 ${listSizes.joinToString("/")}，实际 ${v.items.size}")
                    }
                    v.items.forEachIndexed { i, e ->
                        val n = (e as? SnbtLite.Value.Num)?.v
                        if (n == null) errors.add("$type 的 $key[$i] 不是数字")
                        else if (n < 0.0 || n > 1.0) errors.add("$type 的 $key[$i]=$n 应在 0.0..1.0")
                    }
                }
                else -> errors.add("$type 的 $key 应为整数或浮点列表")
            }
        }
        fun checkUnknown(allowed: Set<String>) {
            map.keys.filter { it != "type" && it !in allowed }.forEach {
                warnings.add("$type 未使用字段 $it（原版可能忽略）")
            }
        }

        when (kind) {
            ConfigKind.SIMPLE -> checkUnknown(emptySet())
            ConfigKind.BLOCK_STATE -> {
                checkUnknown(setOf("block_state"))
                when (val bs = map["block_state"]) {
                    is SnbtLite.Value.Str -> if (bs.v.isBlank()) errors.add("$type 的 block_state 不能为空")
                    is SnbtLite.Value.Compound -> {
                        // 26.3 实测：方块状态复合使用 {id:"minecraft:stone"}（不再接受旧 Name）
                        val id = (bs.map["id"] ?: bs.map["Id"]) as? SnbtLite.Value.Str
                        if (id == null || id.v.isBlank()) errors.add("$type 的 block_state 复合缺少 id")
                        val props = bs.map["properties"] ?: bs.map["Properties"]
                        if (props != null && props !is SnbtLite.Value.Compound) {
                            errors.add("$type 的 block_state.properties 必须是复合")
                        }
                    }
                    null -> errors.add("$type 缺少 block_state（字符串方块 ID 或 {id,properties}）")
                    else -> errors.add("$type 的 block_state 必须是字符串或复合")
                }
            }
            ConfigKind.POWER -> {
                checkUnknown(setOf("power"))
                if (map.containsKey("power")) requireNum("power", 0.0..Float.MAX_VALUE.toDouble())
            }
            ConfigKind.DUST -> {
                checkUnknown(setOf("color", "scale"))
                checkColor("color", setOf(3))
                requireNum("scale", 0.01..4.0)
            }
            ConfigKind.DUST_TRANSITION -> {
                checkUnknown(setOf("from_color", "to_color", "scale"))
                checkColor("from_color", setOf(3))
                checkColor("to_color", setOf(3))
                requireNum("scale", 0.01..4.0)
            }
            ConfigKind.SPELL -> {
                checkUnknown(setOf("color", "power"))
                if (map.containsKey("color")) checkColor("color", setOf(3))
                if (map.containsKey("power")) requireNum("power", 0.0..Float.MAX_VALUE.toDouble())
            }
            ConfigKind.COLOR -> {
                checkUnknown(setOf("color"))
                // 26.3 实测：entity_effect / flash / tinted_leaves 的颜色是 4 元素 ARGB 列表或整数
                checkColor("color", setOf(4))
            }
            ConfigKind.ITEM -> {
                checkUnknown(setOf("item"))
                when (val item = map["item"]) {
                    is SnbtLite.Value.Str -> if (item.v.isBlank()) errors.add("$type 的 item 不能为空")
                    is SnbtLite.Value.Compound -> {
                        val id = (item.map["id"] ?: item.map["Id"]) as? SnbtLite.Value.Str
                        if (id == null || id.v.isBlank()) errors.add("$type 的 item 复合缺少 id")
                    }
                    null -> errors.add("$type 缺少 item（物品 ID 或 {id:...}）")
                    else -> errors.add("$type 的 item 必须是字符串或复合")
                }
            }
            ConfigKind.SCULK_CHARGE -> {
                checkUnknown(setOf("roll"))
                requireNum("roll")
            }
            ConfigKind.SHRIEK -> {
                checkUnknown(setOf("delay"))
                requireInt("delay", 0)
            }
            ConfigKind.TRAIL -> {
                checkUnknown(setOf("target", "color", "duration"))
                requireVec3("target", intOnly = false)
                requireInt("color")
                requireInt("duration", 1)
            }
            ConfigKind.VIBRATION -> {
                checkUnknown(setOf("destination", "arrival_in_ticks"))
                val dest = (map["destination"] as? SnbtLite.Value.Compound)?.map
                if (dest == null) {
                    errors.add("$type 缺少 destination 复合")
                } else {
                    val dt = (dest["type"] as? SnbtLite.Value.Str)?.v?.let { normalizeType(it) }
                    if (dt != "minecraft:block") {
                        errors.add("$type 的 destination.type 必须是 block（或 minecraft:block）")
                    }
                    val pos = dest["pos"] as? SnbtLite.Value.ListV
                    if (pos == null) {
                        errors.add("$type 的 destination 缺少 3D 坐标 pos")
                    } else if (pos.items.size != 3) {
                        errors.add("$type 的 destination.pos 必须是 3 个整数坐标，实际 ${pos.items.size} 个")
                    } else {
                        pos.items.forEachIndexed { i, v ->
                            val n = (v as? SnbtLite.Value.Num)?.v
                            if (n == null || n != n.toInt().toDouble()) {
                                errors.add("$type 的 destination.pos[$i] 必须是整数")
                            }
                        }
                    }
                }
                requireInt("arrival_in_ticks", 0)
            }
            ConfigKind.GEYSER -> {
                checkUnknown(setOf("water_blocks"))
                requireInt("water_blocks", 0)
            }
            ConfigKind.GEYSER_BASE -> {
                checkUnknown(setOf("water_blocks", "burst_impulse_base"))
                requireInt("water_blocks", 0)
                requireNum("burst_impulse_base", 0.0..Float.MAX_VALUE.toDouble())
            }
        }
        return Result(errors.isEmpty(), errors.distinct(), warnings.distinct())
    }
}
