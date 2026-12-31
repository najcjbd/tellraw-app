package com.tellraw.app.model

/**
 * 实体是否已在目标版本加入（按真实服务端实测/官方服务端数据整理）。
 *
 * 数据来源：
 *  - Java：1.8.9–26.4 官方服务端实体注册表/映射（1.8.9–1.13.2 为旧版 jar 提取，
 *    1.11.2–1.13.2 另经真实服务端选择器验证；1.14+ 来自官方映射）。
 *  - 基岩：1.14.60.5–1.26.71.1 官方 BDS 行为包/实测整合（选择器 type= 接受列表；1.16.221 已逐项实测）。
 *  - 仅收录“首次加入版本”的非基线实体；基线（Java 1.8.9 / 基岩 1.14.60.5 已有）不告警。
 */
object EntityAvailability {

    enum class Edition { JAVA, BEDROCK }

    /** null 表示该版本根本不支持这个已登记的实体。 */
    data class Issue(val id: String, val minLabel: String?, val unsupportedHere: Boolean)

    private fun n(id: String): String {
        val t = id.trim().removeSurrounding("\"").lowercase()
        return if (t.contains(':')) t else "minecraft:$t"
    }

    private val JAVA_MIN: Map<String, String> = mapOf(
        "minecraft:acacia_boat" to "1.21.2",
        "minecraft:acacia_chest_boat" to "1.21.2",
        "minecraft:allay" to "1.19",
        "minecraft:area_effect_cloud" to "1.9",
        "minecraft:armadillo" to "1.20.5",
        "minecraft:axolotl" to "1.17",
        "minecraft:bamboo_chest_raft" to "1.21.2",
        "minecraft:bamboo_raft" to "1.21.2",
        "minecraft:bee" to "1.15",
        "minecraft:birch_boat" to "1.21.2",
        "minecraft:birch_chest_boat" to "1.21.2",
        "minecraft:block_display" to "1.19.4",
        "minecraft:bogged" to "1.20.5",
        "minecraft:breeze" to "1.20.3",
        "minecraft:breeze_wind_charge" to "1.20.5",
        "minecraft:camel" to "1.19.3",
        "minecraft:camel_husk" to "1.21.11",
        "minecraft:cat" to "1.14",
        "minecraft:cherry_boat" to "1.21.2",
        "minecraft:cherry_chest_boat" to "1.21.2",
        "minecraft:chest_boat" to "1.19",
        "minecraft:cod" to "1.13",
        "minecraft:command_block_minecart" to "1.13",
        "minecraft:copper_golem" to "1.21.9",
        "minecraft:creaking" to "1.21.2",
        "minecraft:creaking_transient" to "1.21.2",
        "minecraft:cushion" to "26.3",
        "minecraft:dark_oak_boat" to "1.21.2",
        "minecraft:dark_oak_chest_boat" to "1.21.2",
        "minecraft:dolphin" to "1.13",
        "minecraft:donkey" to "1.11",
        "minecraft:dragon_fireball" to "1.9",
        "minecraft:drowned" to "1.13",
        "minecraft:elder_guardian" to "1.11",
        "minecraft:end_crystal" to "1.13",
        "minecraft:evocation_fangs" to "1.11",
        "minecraft:evocation_illager" to "1.11",
        "minecraft:evoker" to "1.13",
        "minecraft:evoker_fangs" to "1.13",
        "minecraft:experience_bottle" to "1.13",
        "minecraft:experience_orb" to "1.13",
        "minecraft:eye_of_ender" to "1.13",
        "minecraft:firework_rocket" to "1.13",
        "minecraft:fishing_bobber" to "1.13",
        "minecraft:fox" to "1.14",
        "minecraft:frog" to "1.19",
        "minecraft:frostbite" to "26.4",
        "minecraft:glow_item_frame" to "1.17",
        "minecraft:glow_squid" to "1.17",
        "minecraft:goat" to "1.17",
        "minecraft:happy_ghast" to "1.21.6",
        "minecraft:hoglin" to "1.16",
        "minecraft:husk" to "1.11",
        "minecraft:ice_ball" to "26.4",
        "minecraft:illusion_illager" to "1.12",
        "minecraft:illusioner" to "1.13",
        "minecraft:interaction" to "1.19.4",
        "minecraft:iron_golem" to "1.13",
        "minecraft:item_display" to "1.19.4",
        "minecraft:jungle_boat" to "1.21.2",
        "minecraft:jungle_chest_boat" to "1.21.2",
        "minecraft:lingering_potion" to "1.21.5",
        "minecraft:llama" to "1.11",
        "minecraft:llama_spit" to "1.11",
        "minecraft:mangrove_boat" to "1.21.2",
        "minecraft:mangrove_chest_boat" to "1.21.2",
        "minecraft:mannequin" to "1.21.9",
        "minecraft:marker" to "1.17",
        "minecraft:mule" to "1.11",
        "minecraft:nautilus" to "1.21.11",
        "minecraft:oak_boat" to "1.21.2",
        "minecraft:oak_chest_boat" to "1.21.2",
        "minecraft:ominous_item_spawner" to "1.20.5",
        "minecraft:pale_oak_boat" to "1.21.2",
        "minecraft:pale_oak_chest_boat" to "1.21.2",
        "minecraft:panda" to "1.14",
        "minecraft:parched" to "1.21.11",
        "minecraft:parrot" to "1.12",
        "minecraft:phantom" to "1.13",
        "minecraft:piglin" to "1.16",
        "minecraft:piglin_brute" to "1.16.2",
        "minecraft:pillager" to "1.14",
        "minecraft:polar_bear" to "1.10",
        "minecraft:poplar_boat" to "26.3",
        "minecraft:poplar_chest_boat" to "26.3",
        "minecraft:pufferfish" to "1.13",
        "minecraft:ravager" to "1.14",
        "minecraft:salmon" to "1.13",
        "minecraft:shulker" to "1.9",
        "minecraft:shulker_bullet" to "1.9",
        "minecraft:skeleton_horse" to "1.11",
        "minecraft:sniffer" to "1.19.4",
        "minecraft:snow_golem" to "1.13",
        "minecraft:spectral_arrow" to "1.9",
        "minecraft:splash_potion" to "1.21.5",
        "minecraft:spruce_boat" to "1.21.2",
        "minecraft:spruce_chest_boat" to "1.21.2",
        "minecraft:stray" to "1.11",
        "minecraft:strider" to "1.16",
        "minecraft:sulfur_cube" to "26.2",
        "minecraft:tadpole" to "1.19",
        "minecraft:text_display" to "1.19.4",
        "minecraft:trader_llama" to "1.14",
        "minecraft:trident" to "1.13",
        "minecraft:tropical_fish" to "1.13",
        "minecraft:turtle" to "1.13",
        "minecraft:vex" to "1.11",
        "minecraft:vindication_illager" to "1.11",
        "minecraft:vindicator" to "1.13",
        "minecraft:wandering_trader" to "1.14",
        "minecraft:warden" to "1.19",
        "minecraft:wind_charge" to "1.20.3",
        "minecraft:wither_skeleton" to "1.11",
        "minecraft:zoglin" to "1.16",
        "minecraft:zombie_horse" to "1.11",
        "minecraft:zombie_nautilus" to "1.21.11",
        "minecraft:zombie_villager" to "1.11",
        "minecraft:zombified_piglin" to "1.16"
    )

    private val BEDROCK_MIN: Map<String, String> = mapOf(
        "minecraft:allay" to "1.19",
        "minecraft:armadillo" to "1.20.80",
        "minecraft:axolotl" to "1.17",
        "minecraft:bogged" to "1.21",
        "minecraft:breeze" to "1.21",
        "minecraft:breeze_wind_charge_projectile" to "1.21",
        "minecraft:camel" to "1.20",
        "minecraft:camel_husk" to "1.21.130",
        "minecraft:chest_boat" to "1.19",
        "minecraft:copper_golem" to "1.21.110",
        "minecraft:creaking" to "1.21.50",
        "minecraft:cushion" to "1.26.50",
        "minecraft:frog" to "1.19",
        "minecraft:frostbite" to "1.26.70",
        "minecraft:glow_squid" to "1.17",
        "minecraft:goat" to "1.17",
        "minecraft:happy_ghast" to "1.21.90",
        "minecraft:hoglin" to "1.16.0",
        "minecraft:ice_ball" to "1.26.70",
        "minecraft:nautilus" to "1.21.130",
        "minecraft:ominous_item_spawner" to "1.21",
        "minecraft:parched" to "1.21.130",
        "minecraft:piglin" to "1.16.0",
        "minecraft:piglin_brute" to "1.16.20",
        "minecraft:sniffer" to "1.20",
        "minecraft:strider" to "1.16.0",
        "minecraft:sulfur_cube" to "1.26.30",
        "minecraft:tadpole" to "1.19",
        "minecraft:trader_llama" to "1.19.10",
        "minecraft:warden" to "1.19",
        "minecraft:wind_charge_projectile" to "1.21",
        "minecraft:zoglin" to "1.16.0",
        "minecraft:zombie_nautilus" to "1.21.130"
    )

    private val NOT_IN_JAVA: Set<String> = setOf(
        "minecraft:agent",
        "minecraft:breeze_wind_charge_projectile",
        "minecraft:fishing_hook",
        "minecraft:npc",
        "minecraft:thrown_trident",
        "minecraft:tripod_camera",
        "minecraft:tropicalfish",
        "minecraft:villager_v2",
        "minecraft:wind_charge_projectile",
        "minecraft:wither_skull_dangerous",
        "minecraft:zombie_villager_v2"
    )

    private val NOT_IN_BEDROCK: Set<String> = setOf(
        "minecraft:acacia_boat",
        "minecraft:acacia_chest_boat",
        "minecraft:agent",
        "minecraft:bamboo_chest_raft",
        "minecraft:bamboo_raft",
        "minecraft:birch_boat",
        "minecraft:birch_chest_boat",
        "minecraft:block_display",
        "minecraft:breeze_wind_charge",
        "minecraft:cherry_boat",
        "minecraft:cherry_chest_boat",
        "minecraft:commandblock_minecart",
        "minecraft:creaking_transient",
        "minecraft:dark_oak_boat",
        "minecraft:dark_oak_chest_boat",
        "minecraft:end_crystal",
        "minecraft:evocation_fangs",
        "minecraft:evoker",
        "minecraft:evoker_fangs",
        "minecraft:experience_bottle",
        "minecraft:experience_orb",
        "minecraft:eye_of_ender",
        "minecraft:firework_rocket",
        "minecraft:fishing_bobber",
        "minecraft:furnace_minecart",
        "minecraft:giant",
        "minecraft:glow_item_frame",
        "minecraft:illusion_illager",
        "minecraft:illusioner",
        "minecraft:interaction",
        "minecraft:item_display",
        "minecraft:item_frame",
        "minecraft:jungle_boat",
        "minecraft:jungle_chest_boat",
        "minecraft:mangrove_boat",
        "minecraft:mangrove_chest_boat",
        "minecraft:mannequin",
        "minecraft:marker",
        "minecraft:oak_boat",
        "minecraft:oak_chest_boat",
        "minecraft:pale_oak_boat",
        "minecraft:pale_oak_chest_boat",
        "minecraft:poplar_boat",
        "minecraft:poplar_chest_boat",
        "minecraft:potion",
        "minecraft:snowman",
        "minecraft:spawner_minecart",
        "minecraft:spectral_arrow",
        "minecraft:spruce_boat",
        "minecraft:spruce_chest_boat",
        "minecraft:text_display",
        "minecraft:trident",
        "minecraft:tripod_camera",
        "minecraft:tropical_fish",
        "minecraft:villager_golem",
        "minecraft:vindication_illager",
        "minecraft:wind_charge",
        "minecraft:zombified_piglin"
    )

    private fun minSpec(label: String, edition: Edition): VersionSpec? =
        VersionSpec.parse((if (edition == Edition.JAVA) "java:" else "bedrock:") + label)

    fun minLabel(id: String, edition: Edition): String? {
        val key = n(id)
        return (if (edition == Edition.JAVA) JAVA_MIN else BEDROCK_MIN)[key]
    }

    fun issue(id: String, edition: Edition, target: VersionSpec?): Issue? {
        if (target == null || target == VersionSpec.LATEST) return null
        val expectedEdition = if (edition == Edition.JAVA) VersionSpec.Edition.JAVA else VersionSpec.Edition.BEDROCK
        if (target.edition != expectedEdition) return null
        val key = n(id)
        val unsupported = if (edition == Edition.JAVA) key in NOT_IN_JAVA else key in NOT_IN_BEDROCK
        if (unsupported) return Issue(key, null, true)
        val raw = (if (edition == Edition.JAVA) JAVA_MIN else BEDROCK_MIN)[key] ?: return null
        val min = minSpec(raw, edition) ?: return null
        return if (target < min) Issue(key, raw, false) else null
    }

    fun isAvailable(id: String, edition: Edition, target: VersionSpec?): Boolean? {
        if (target == null || target == VersionSpec.LATEST) return true
        val expectedEdition = if (edition == Edition.JAVA) VersionSpec.Edition.JAVA else VersionSpec.Edition.BEDROCK
        if (target.edition != expectedEdition) return null
        val key = n(id)
        val unsupported = if (edition == Edition.JAVA) key in NOT_IN_JAVA else key in NOT_IN_BEDROCK
        if (unsupported) return false
        val raw = minLabel(key, edition) ?: return null
        val min = minSpec(raw, edition) ?: return null
        return target >= min
    }
}
