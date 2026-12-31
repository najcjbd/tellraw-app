package com.tellraw.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 复核审计报告中的网格条件求值问题。 */
class GridConditionAuditTest {

    private val steve = GridEntity("p1", "minecraft:player", name = "Steve")

    private fun eval(
        cond: String,
        entity: GridEntity = steve,
        all: List<GridEntity> = listOf(entity),
        target: VersionSpec? = null,
        world: GridConditionEvaluator.GridWorld = GridConditionEvaluator.GridWorld(),
        origin: Triple<Double, Double, Double> = Triple(0.0, -60.0, 0.0)
    ) = GridConditionEvaluator.evaluate(cond, entity, all, target, world, origin)

    @Test
    fun ifEntityNonSelfSelectorChecksExistence() {
        val zombie = GridEntity("z", "minecraft:zombie")
        val r = GridConditionEvaluator.evaluate(
            "if entity @e[type=zombie]", steve, listOf(steve, zombie)
        )
        assertTrue(r.ok)
    }

    @Test
    fun bedrockRejectsJavaOnlyDataAndPredicate() {
        val bedrock = VersionSpec.parse("1.21.100")
        val data = eval("if data entity @s {Health:1}", target = bedrock)
        assertTrue(data.ok)
        assertTrue(data.notes.any { it.contains("Java 专有") })
        val predicate = eval("if predicate my:x", target = bedrock)
        assertTrue(predicate.ok)
        assertTrue(predicate.notes.any { it.contains("Java 专有") })
    }


    @Test
    fun hugeBlocksRegionIsNeutralWithNote() {
        val world = GridConditionEvaluator.GridWorld(
            blocks = mapOf("0,0,0" to GridConditionEvaluator.GridBlock("minecraft:stone"))
        )
        val r = eval("if blocks 0 0 0 999999 999999 999999 0 0 0 all", world = world)
        assertTrue(r.ok)
        assertTrue(r.notes.joinToString(), r.notes.any { it.contains("体积") })
    }


    @Test
    fun unlessUnknownConditionDoesNotFilter() {
        val r = eval("unless block 0 -60 0 stone")   // 没有方块数据
        assertTrue(r.ok)
        assertTrue(r.notes.isNotEmpty())

        val unknown = eval("unless totally_unknown arg")
        assertTrue(unknown.ok)

        val bedrockItems = eval(
            "unless items entity @s weapon.mainhand minecraft:stone",
            target = VersionSpec.parse("1.21.100")
        )
        assertTrue(bedrockItems.ok)
    }

    @Test
    fun bedrockBlockConditionUsesWorldData() {
        val world = GridConditionEvaluator.GridWorld(
            blocks = mapOf("0,-60,0" to GridConditionEvaluator.GridBlock("minecraft:stone"))
        )
        val bedrock = VersionSpec.parse("1.21.100")
        assertTrue(eval("if block 0 -60 0 stone", world = world, target = bedrock).ok)
        assertFalse(eval("if block 0 -60 0 dirt", world = world, target = bedrock).ok)
    }

    @Test
    fun unlessEntityWithUnsupportedSelectorParamIsNeutral() {
        // Bedrock 目标下 nbt= 不参与筛选；unless 不能把它反转为“全部排除”
        val r = eval(
            "unless entity @e[nbt={Health:20f}]",
            target = VersionSpec.parse("1.21.100")
        )
        assertTrue(r.ok)
        assertTrue(r.notes.isNotEmpty())
    }

    @Test
    fun ifEntityDistanceUsesResolvedOrigin() {
        val farZombie = GridEntity("z", "minecraft:zombie", x = 100.0)
        val r = eval(
            "if entity @e[type=zombie,distance=..5]",
            entity = farZombie,
            all = listOf(farZombie),
            origin = Triple(0.0, -60.0, 0.0)
        )
        assertFalse(r.ok)
    }

    @Test
    fun positionedAsUsesSelectedEntityPosition() {
        val a = GridEntity("a", "minecraft:player", x = 10.0)
        val z = GridEntity("z", "minecraft:zombie", x = 100.0, y = -60.0, z = 3.0)
        val base = Triple(0.0, -60.0, 0.0)
        val r = GridConditionEvaluator.resolveOrigin(
            "positioned as @e[type=zombie]", listOf(a, z), a, base
        )
        assertEquals(100.0, r.origin.first, 0.0)
        assertEquals(-60.0, r.origin.second, 0.0)
        assertEquals(3.0, r.origin.third, 0.0)
    }

    @Test
    fun positionedOverKeepsOriginAndNotes() {
        val base = Triple(5.0, -60.0, 7.0)
        val r = GridConditionEvaluator.resolveOrigin(
            "positioned over world_surface", emptyList(), null, base
        )
        assertEquals(base, r.origin)
        assertTrue(r.notes.isNotEmpty())
    }

    @Test
    fun missingDimensionDoesNotInheritCurrentWorldState() {
        val world = GridConditionEvaluator.GridWorld(
            dimension = "minecraft:overworld",
            biome = "minecraft:plains",
            loaded = true,
            blocks = mapOf("0,-60,0" to GridConditionEvaluator.GridBlock("minecraft:stone")),
            functions = setOf("test:fn"),
            stopwatches = mapOf("sw" to 1.0),
            dimensions = mapOf(
                "minecraft:the_nether" to GridConditionEvaluator.DimensionWorld(
                    biome = "minecraft:nether_wastes", loaded = false,
                    blocks = mapOf("1,2,3" to GridConditionEvaluator.GridBlock("minecraft:netherrack"))
                )
            )
        )
        val nether = world.forDimension("nether")
        assertEquals("minecraft:the_nether", nether.dimension)
        assertEquals("minecraft:nether_wastes", nether.biome)
        assertFalse(nether.loaded)
        assertTrue(nether.blocks.containsKey("1,2,3"))

        val end = world.forDimension("the_end")
        assertEquals("minecraft:the_end", end.dimension)
        assertEquals("", end.biome)
        assertTrue(end.blocks.isEmpty())
        assertTrue(end.functions.isEmpty())
        assertTrue(end.stopwatches.isEmpty())
    }


    @Test
    fun itemsAndSlotsUseExternalToInternalInventoryMapping() {
        val p = EditableGridEntity(
            uid = "p", id = "minecraft:player",
            inventory = "27=minecraft:diamond,9=minecraft:dirt"
        ).toGridEntity()
        val items = eval(
            "if items entity @s inventory.18 minecraft:diamond",
            entity = p, all = listOf(p)
        )
        assertTrue(items.notes.joinToString(), items.ok)
        val slots = eval(
            "if slots entity @s inventory.18",
            entity = p, all = listOf(p)
        )
        assertTrue(slots.notes.joinToString(), slots.ok)
        val inv0 = eval(
            "if items entity @s inventory.0 minecraft:dirt",
            entity = p, all = listOf(p)
        )
        assertTrue(inv0.notes.joinToString(), inv0.ok)

        val hotbar = EditableGridEntity(
            uid = "h", id = "minecraft:player",
            inventory = "0=minecraft:stone"
        ).toGridEntity()
        assertTrue(
            eval(
                "if items entity @s container.0 minecraft:stone",
                entity = hotbar, all = listOf(hotbar)
            ).ok
        )
    }

    @Test
    fun itemsIdNegationIsRejectedAsUnsupportedJavaSyntax() {
        val p = EditableGridEntity(uid = "p", id = "minecraft:player").toGridEntity()
        val r = eval(
            "if items entity @s hotbar.0 !minecraft:diamond",
            entity = p, all = listOf(p)
        )
        assertTrue(r.notes.any { it.contains("物品 ID 前取反") })
    }


    @Test
    fun bareInventorySlotAndInvalidIdNegationAreNeutral() {
        val p = EditableGridEntity(
            uid = "p", id = "minecraft:player", inventory = "9=minecraft:diamond"
        ).toGridEntity()
        val bare = eval(
            "if items entity @s inventory minecraft:diamond",
            entity = p, all = listOf(p)
        )
        assertTrue(bare.notes.joinToString(), bare.ok)

        val unlessNeg = eval(
            "unless items entity @s hotbar.0 !minecraft:diamond",
            entity = p, all = listOf(p)
        )
        assertTrue("unless 遇到不支持的语法不能反向排除所有实体", unlessNeg.ok)
        assertTrue(unlessNeg.notes.any { it.contains("物品 ID 前取反") })
    }


    @Test
    fun invalidSlotRangesAndNegativeSlotsAreRejectedLikeVanilla() {
        val p = EditableGridEntity(
            uid = "p", id = "minecraft:player", inventory = "9=minecraft:dirt"
        ).toGridEntity()
        val range = eval("if items entity @s inventory.0..8 minecraft:dirt", entity = p, all = listOf(p))
        assertTrue(range.ok)
        assertTrue(range.notes.joinToString(), range.notes.any { it.contains("原版不支持 0..8") })
        val negative = eval("if slots entity @s inventory.-1", entity = p, all = listOf(p))
        assertTrue(negative.ok)
        assertTrue(negative.notes.joinToString(), negative.notes.any { it.contains("原版不支持") })
    }


    @Test
    fun unmodeledItemTagAndMalformedNbtStayNeutralUnderUnless() {
        assertTrue(eval("unless items entity @s weapon.mainhand #minecraft:swords").ok)
        assertTrue(eval("unless entity @s[nbt={Health:}]").ok)
        val sel = SelectorEvaluator.evaluate("@a[nbt={Health:}]", listOf(steve))
        assertTrue(sel.neutral)
        assertEquals(listOf("p1"), sel.matched.map { it.uid })
    }


    @Test
    fun itemTagPredicateMatchesVanillaTags() {
        val p = EditableGridEntity(
            uid = "p", id = "minecraft:player", inventory = "0=minecraft:diamond_sword"
        ).toGridEntity()
        val ok = eval(
            "if items entity @s hotbar.0 #minecraft:swords",
            entity = p, all = listOf(p)
        )
        assertTrue(ok.notes.joinToString(), ok.ok)
        val unknown = eval(
            "if items entity @s hotbar.0 #minecraft:not_a_tag",
            entity = p, all = listOf(p)
        )
        assertTrue(unknown.notes.joinToString(), unknown.notes.any { it.contains("标签") })
    }

    @Test
    fun customVanillaSlotSourceSnbtIsEvaluated() {
        val p = EditableGridEntity(uid = "p", id = "minecraft:player").toGridEntity()
        val range = eval(
            """if slots entity @s {type:"minecraft:slot_range",slots:"weapon"}""",
            entity = p, all = listOf(p)
        )
        assertTrue(range.notes.joinToString(), range.ok)
        val group = eval(
            """if slots entity @s {type:"minecraft:group",terms:[{type:"minecraft:slot_range",slots:"weapon"}]}""",
            entity = p, all = listOf(p)
        )
        assertTrue(group.notes.joinToString(), group.ok)
        val empty = eval(
            """if slots entity @s {type:"minecraft:empty"}""",
            entity = p, all = listOf(p)
        )
        assertFalse(empty.ok)
        val zeroLimit = eval(
            """if slots entity @s {type:"minecraft:limit_slots",limit:0,slot_source:{type:"minecraft:slot_range",slots:"weapon"}}""",
            entity = p, all = listOf(p)
        )
        assertFalse(zeroLimit.ok)
        val contentItems = eval(
            """if items entity @s {type:"minecraft:slot_range",slots:"hotbar.*"} minecraft:diamond""",
            entity = EditableGridEntity(uid="x", id="minecraft:player", inventory="0=minecraft:diamond").toGridEntity(),
            all = listOf(EditableGridEntity(uid="x", id="minecraft:player", inventory="0=minecraft:diamond").toGridEntity())
        )
        assertTrue(contentItems.notes.joinToString(), contentItems.ok)
    }


    @Test
    fun vanillaItemAndBlockIdsAreVersionCheckedInGrid() {
        // 1.21.5 目标：grass 已更名，按 short_grass 匹配
        val p2 = EditableGridEntity(
            uid = "p2", id = "minecraft:player", inventory = "0=minecraft:short_grass"
        ).toGridEntity()
        val grass = eval(
            "if items entity @s hotbar.0 minecraft:grass",
            entity = p2, all = listOf(p2),
            target = VersionSpec(VersionSpec.Edition.JAVA, listOf(1, 21, 5))
        )
        assertTrue(grass.notes.joinToString(), grass.ok)
        assertTrue(grass.notes.joinToString(), grass.notes.any { it.contains("grass") && it.contains("short_grass") })
        // 1.20.5 目标：copper_golem_statue 尚未加入 -> 中性并提示
        val p3 = EditableGridEntity(uid = "p3", id = "minecraft:player", inventory = "0=minecraft:copper_golem_statue").toGridEntity()
        val futureItem = eval(
            "if items entity @s hotbar.0 minecraft:copper_golem_statue",
            entity = p3, all = listOf(p3),
            target = VersionSpec(VersionSpec.Edition.JAVA, listOf(1, 20, 5))
        )
        assertTrue(futureItem.notes.joinToString(), futureItem.notes.any { it.contains("copper_golem_statue") && it.contains("尚未加入") })
        // 方块 ID 跨版本改写：1.12.2 的 grass 对应现代 grass_block
        val world = GridConditionEvaluator.GridWorld(
            blocks = mapOf("0,-60,0" to GridConditionEvaluator.GridBlock("minecraft:grass_block"))
        )
        val blk = eval(
            "if block 0 -60 0 minecraft:grass_block",
            world = world,
            target = VersionSpec(VersionSpec.Edition.JAVA, listOf(1, 12, 2))
        )
        assertTrue(blk.notes.joinToString(), blk.ok)
        assertTrue(blk.notes.joinToString(), blk.notes.any { it.contains("grass_block") && it.contains("grass") })
    }


    @Test
    fun filteredAndContentsSlotSourcesAreEvaluated() {
        val p = EditableGridEntity(
            uid = "p", id = "minecraft:player", equipment = "mainhand=minecraft:diamond_sword"
        ).toGridEntity()
        val ok = eval(
            """if slots entity @s {type:"filtered",slot_source:{type:"slot_range",slots:"weapon"},item_filter:{items:"minecraft:diamond_sword"}}""",
            entity = p, all = listOf(p)
        )
        assertTrue(ok.notes.joinToString(), ok.ok)
        val bad = eval(
            """if slots entity @s {type:"filtered",slot_source:{type:"slot_range",slots:"weapon"},item_filter:{items:"minecraft:stone"}}""",
            entity = p, all = listOf(p)
        )
        assertFalse(bad.ok)
        val countOk = eval(
            """if slots entity @s {type:"filtered",slot_source:{type:"slot_range",slots:"weapon"},item_filter:{items:["minecraft:diamond_sword"],count:{min:1,max:1}}}""",
            entity = p, all = listOf(p)
        )
        assertTrue(countOk.notes.joinToString(), countOk.ok)
        val countBad = eval(
            """if slots entity @s {type:"filtered",slot_source:{type:"slot_range",slots:"weapon"},item_filter:{items:"minecraft:diamond_sword",count:{min:2}}}""",
            entity = p, all = listOf(p)
        )
        assertFalse(countBad.ok)
        val box = EditableGridEntity(
            uid = "b", id = "minecraft:player",
            equipment = "mainhand=minecraft:shulker_box{container:[{slot:0,item:{id:\"minecraft:stone\",count:2}}]}"
        ).toGridEntity()
        val contents = eval(
            """if slots entity @s {type:"contents",slot_source:{type:"slot_range",slots:"weapon"},component:"container"}""",
            entity = box, all = listOf(box)
        )
        assertTrue(contents.notes.joinToString(), contents.ok)
        val contentsItem = eval(
            """if items entity @s {type:"contents",slot_source:{type:"slot_range",slots:"weapon"},component:"container"} minecraft:stone""",
            entity = box, all = listOf(box)
        )
        assertTrue(contentsItem.notes.joinToString(), contentsItem.ok)
        val contentsBadItem = eval(
            """if items entity @s {type:"contents",slot_source:{type:"slot_range",slots:"weapon"},component:"container"} minecraft:diamond""",
            entity = box, all = listOf(box)
        )
        assertFalse(contentsBadItem.ok)
        val emptyBox = EditableGridEntity(
            uid = "e", id = "minecraft:player",
            equipment = "mainhand=minecraft:shulker_box{container:[]}"
        ).toGridEntity()
        val emptyContents = eval(
            """if slots entity @s {type:"contents",slot_source:{type:"slot_range",slots:"weapon"},component:"container"}""",
            entity = emptyBox, all = listOf(emptyBox)
        )
        assertFalse(emptyContents.ok)
    }

    @Test
    fun filteredSlotSourceMatchesRealSlotRangeAndEmptyPredicateSemantics() {
        val offhand = EditableGridEntity(
            uid = "o", id = "minecraft:player",
            equipment = "offhand=minecraft:diamond_sword"
        ).toGridEntity()
        val weaponFilter = eval(
            """if slots entity @s {type:"filtered",slot_source:{type:"slot_range",slots:"weapon"},item_filter:{items:"minecraft:diamond_sword"}}""",
            entity = offhand, all = listOf(offhand)
        )
        assertFalse("26.3 裸 weapon 只指主手，不含副手", weaponFilter.ok)
        val offhandFilter = eval(
            """if slots entity @s {type:"filtered",slot_source:{type:"slot_range",slots:"weapon.offhand"},item_filter:{items:"minecraft:diamond_sword"}}""",
            entity = offhand, all = listOf(offhand)
        )
        assertTrue(offhandFilter.notes.joinToString(), offhandFilter.ok)
        val empty = EditableGridEntity(uid = "e", id = "minecraft:player").toGridEntity()
        val emptyFilter = eval(
            """if slots entity @s {type:"filtered",slot_source:{type:"slot_range",slots:"weapon"},item_filter:{}}""",
            entity = empty, all = listOf(empty)
        )
        assertTrue("空 item_filter 能选中空槽位", emptyFilter.ok)
        val nonEmptyFilter = eval(
            """if slots entity @s {type:"filtered",slot_source:{type:"slot_range",slots:"weapon"},item_filter:{items:"minecraft:stone"}}""",
            entity = empty, all = listOf(empty)
        )
        assertFalse(nonEmptyFilter.ok)
        val stringInner = eval(
            """if slots entity @s {type:"filtered",slot_source:"weapon",item_filter:{}}""",
            entity = offhand, all = listOf(offhand)
        )
        assertTrue(stringInner.notes.joinToString(), stringInner.notes.any { it.contains("嵌套 slot_source") })
        val predicateFilter = eval(
            """if slots entity @s {type:"filtered",slot_source:{type:"slot_range",slots:"weapon.offhand"},item_filter:{predicates:{"minecraft:lore":"x"}}}""",
            entity = offhand, all = listOf(offhand)
        )
        assertFalse(predicateFilter.ok)
        assertTrue(predicateFilter.notes.joinToString(), predicateFilter.notes.any { it.contains("predicates") })
        val malformedPredicates = eval(
            """if slots entity @s {type:"filtered",slot_source:{type:"slot_range",slots:"weapon.offhand"},item_filter:{predicates:["x"]}}""",
            entity = offhand, all = listOf(offhand)
        )
        assertFalse(malformedPredicates.ok)
        assertTrue(malformedPredicates.notes.joinToString(), malformedPredicates.notes.any { it.contains("predicates") })

        val damaged = EditableGridEntity(
            uid = "d", id = "minecraft:player",
            equipment = "mainhand=minecraft:diamond_sword d=5"
        ).toGridEntity()
        val damageOk = eval(
            """if slots entity @s {type:"filtered",slot_source:{type:"slot_range",slots:"weapon"},item_filter:{components:{"minecraft:damage":5}}}""",
            entity = damaged, all = listOf(damaged)
        )
        assertTrue(damageOk.notes.joinToString(), damageOk.ok)
        val comp = EditableGridEntity(
            uid = "c", id = "minecraft:player",
            equipment = "mainhand=minecraft:diamond_sword{minecraft:custom_data:{foo:1}}"
        ).toGridEntity()
        val positivePredicate = eval(
            """if slots entity @s {type:"filtered",slot_source:{type:"slot_range",slots:"weapon"},item_filter:{predicates:{"minecraft:custom_data":{foo:1}}}}""",
            entity = comp, all = listOf(comp)
        )
        assertTrue(positivePredicate.notes.joinToString(), positivePredicate.ok)
    }

    @Test
    fun customSnbtSlotSourceIsGatedToJava263() {
        val p = EditableGridEntity(
            uid = "p", id = "minecraft:player", equipment = "mainhand=minecraft:diamond_sword"
        ).toGridEntity()
        val old = eval(
            """if items entity @s {type:"slot_range",slots:"weapon"} minecraft:diamond_sword""",
            entity = p, all = listOf(p), target = VersionSpec.parse("java:1.21.5")
        )
        assertTrue(old.ok)
        assertTrue(old.notes.joinToString(), old.notes.any { it.contains("需要 Java 26.3") })
        val modern = eval(
            """if items entity @s {type:"slot_range",slots:"weapon"} minecraft:diamond_sword""",
            entity = p, all = listOf(p), target = VersionSpec.parse("java:26.3")
        )
        assertTrue(modern.ok)
        assertTrue(modern.notes.joinToString(), modern.notes.none { it.contains("需要 Java 26.3") })
    }

    @Test
    fun limitSlotsAppliesAcrossWholeSlotRange() {
        val p = EditableGridEntity(
            uid = "p", id = "minecraft:player", inventory = "1=minecraft:diamond_sword"
        ).toGridEntity()
        val limitedOne = eval(
            """if items entity @s {type:"limit_slots",limit:1,slot_source:{type:"slot_range",slots:"hotbar.*"}} minecraft:diamond_sword""",
            entity = p, all = listOf(p)
        )
        assertFalse("limit 1 只应检查第一个槽位 hotbar.0", limitedOne.ok)
        val limitedTwo = eval(
            """if items entity @s {type:"limit_slots",limit:2,slot_source:{type:"slot_range",slots:"hotbar.*"}} minecraft:diamond_sword""",
            entity = p, all = listOf(p)
        )
        assertTrue(limitedTwo.notes.joinToString(), limitedTwo.ok)
    }

    @Test
    fun emptyContainerBlockAndAnimalSlotsExist() {
        val world = GridConditionEvaluator.GridWorld(
            blocks = mapOf(
                "0,-60,0" to GridConditionEvaluator.GridBlock("minecraft:chest"),
                "1,-60,0" to GridConditionEvaluator.GridBlock("minecraft:hopper")
            )
        )
        val chest0 = eval(
            "if slots block 0 -60 0 container.0",
            world = world
        )
        assertTrue(chest0.notes.joinToString(), chest0.ok)
        val chest27 = eval(
            "if slots block 0 -60 0 container.27",
            world = world
        )
        assertFalse(chest27.ok)
        val chestFiltered = eval(
            """if slots block 0 -60 0 {type:"filtered",slot_source:{type:"slot_range",slots:"container.*"},item_filter:{}}""",
            world = world
        )
        assertTrue(chestFiltered.notes.joinToString(), chestFiltered.ok)
        val hopper9 = eval(
            "if slots block 1 -60 0 container.9",
            world = world
        )
        assertFalse(hopper9.ok)
        val donkey = GridEntity("d", "minecraft:donkey")
        val animal0 = eval(
            "if slots entity @s container.0",
            entity = donkey, all = listOf(donkey)
        )
        assertTrue(animal0.notes.joinToString(), animal0.ok)
    }

    @Test
    fun unlessHugeBlocksRegionStaysNeutral() {
        val world = GridConditionEvaluator.GridWorld(
            blocks = mapOf("0,0,0" to GridConditionEvaluator.GridBlock("minecraft:stone"))
        )
        val r = eval("unless blocks 0 0 0 999999 999999 999999 0 0 0 all", world = world)
        assertTrue(r.ok)
        assertTrue(r.notes.joinToString(), r.notes.any { it.contains("体积") })
    }

    @Test
    fun predicateConditionNormalizesNamespaceLikeSelector() {
        val e = GridEntity("p", "minecraft:player", predicates = setOf("minecraft:is_sneaking"))
        val cond = eval("if predicate is_sneaking", entity = e, all = listOf(e))
        assertTrue(cond.notes.joinToString(), cond.ok)
        val sel = SelectorEvaluator.evaluate("@a[predicate=is_sneaking]", listOf(e))
        assertEquals(listOf("p"), sel.matched.map { it.uid })
        // 网格记录里写无命名空间、条件写带命名空间也必须视为同一个谓词
        val bare = GridEntity("p2", "minecraft:player", predicates = setOf("is_sneaking"))
        val cond2 = eval("if predicate minecraft:is_sneaking", entity = bare, all = listOf(bare))
        assertTrue(cond2.notes.joinToString(), cond2.ok)
    }

    @Test
    fun blockStateAndTagConditionsStayNeutralWhenUnmodeled() {
        val world = GridConditionEvaluator.GridWorld(
            blocks = mapOf("0,0,0" to GridConditionEvaluator.GridBlock("minecraft:oak_stairs"))
        )
        val state = eval("if block 0 0 0 minecraft:oak_stairs[facing=east]", world = world)
        assertTrue(state.ok)
        assertTrue(state.notes.joinToString(), state.notes.any { it.contains("方块状态") })
        val tag = eval("if block 0 0 0 #minecraft:stairs", world = world)
        assertTrue(tag.ok)
        assertTrue(tag.notes.joinToString(), tag.notes.any { it.contains("方块标签") })
    }

    @Test
    fun commandSourceHasNoEntityExecutorForAtS() {
        val p = GridEntity("p", "minecraft:player")
        val r = GridCommandPlanParser.evaluateChain(
            "positioned ~ ~ ~ if entity @s", "@a", listOf(p)
        )
        requireNotNull(r)
        assertTrue(r.matched.isEmpty())
    }

    @Test
    fun vanillaItemTagsResolveNestedReferences() {
        val swords = ItemTags.itemsForTag("minecraft:swords")!!
        assertTrue(swords.contains("minecraft:diamond_sword"))
        val armor = ItemTags.itemsForTag("minecraft:enchantable/armor")!!
        assertTrue(armor.contains("minecraft:diamond_helmet"))
        assertTrue(armor.contains("minecraft:diamond_boots"))
        val swallow = ItemTags.itemsForTag("minecraft:sulfur_cube_swallowable")!!
        assertTrue(swallow.isNotEmpty())
    }

}
