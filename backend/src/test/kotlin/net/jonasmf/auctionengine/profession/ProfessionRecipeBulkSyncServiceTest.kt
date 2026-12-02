package net.jonasmf.auctionengine.profession

import net.jonasmf.auctionengine.config.IntegrationTestBase
import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.domain.profession.ModifiedCraftingCategory
import net.jonasmf.auctionengine.domain.profession.ModifiedCraftingSlot
import net.jonasmf.auctionengine.domain.profession.Profession
import net.jonasmf.auctionengine.domain.profession.ProfessionCategory
import net.jonasmf.auctionengine.domain.profession.Recipe
import net.jonasmf.auctionengine.domain.profession.RecipeReagent
import net.jonasmf.auctionengine.domain.profession.SkillTier
import net.jonasmf.auctionengine.locale.LocaleDTO
import net.jonasmf.auctionengine.profession.repository.RecipeRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate

class ProfessionRecipeBulkSyncServiceTest : IntegrationTestBase() {
    @Autowired
    lateinit var professionRecipeBulkSyncService: ProfessionRecipeBulkSyncService

    @Autowired
    lateinit var recipeRepository: RecipeRepository

    @Autowired
    lateinit var jdbcTemplate: JdbcTemplate

    @Test
    fun `repeated sync does not duplicate profession recipe graph or metadata`() {
        val profession = professionWithRecipe(100, 1000)
        val recipe = recipeDetail(1000, reagentIds = listOf(2000, 2001), includeSlot = true)
        val category = ModifiedCraftingCategory(3000, locale("Optional Category"))
        val slot = ModifiedCraftingSlot(4000, locale("Optional Slot"), listOf(category))
        val metadataLocaleTable = referencedLocaleTable("modified_crafting_category_metadata", "name_id")

        professionRecipeBulkSyncService.sync(listOf(profession), listOf(recipe), listOf(category), listOf(slot))
        val localeRowsAfterFirstSync = countRows(metadataLocaleTable)

        professionRecipeBulkSyncService.sync(listOf(profession), listOf(recipe), listOf(category), listOf(slot))

        assertEquals(localeRowsAfterFirstSync, countRows(metadataLocaleTable))
        assertEquals(1, countRows("profession"))
        assertEquals(1, countRows("skill_tier"))
        assertEquals(1, countRows("profession_category"))
        assertEquals(1, countRows("recipe"))
        assertEquals(2, countRows("recipe_reagent"))
        assertEquals(1, countRows("modified_crafting_slot"))
        assertEquals(1, countRows("modified_crafting_category"))
        assertEquals(1, countRows("modified_crafting_category_metadata"))
        assertEquals(1, countRows("modified_crafting_slot_metadata"))
        assertEquals(1, countRows("modified_crafting_slot_metadata_category"))
        assertEquals(
            1,
            countRowsWhere(
                metadataLocaleTable,
                "source_type = 'modified_crafting_category_metadata' AND source_key = '3000' AND source_field = 'name'",
            ),
        )
        assertEquals(
            1,
            countRowsWhere(
                metadataLocaleTable,
                "source_type = 'modified_crafting_slot_metadata' AND source_key = '4000' AND source_field = 'description'",
            ),
        )
    }

    @Test
    fun `sync removes stale recipe reagents and slots on rerun`() {
        val profession = professionWithRecipe(101, 1001)
        val category = ModifiedCraftingCategory(3001, locale("Optional Category"))
        val slot = ModifiedCraftingSlot(4001, locale("Optional Slot"), listOf(category))

        professionRecipeBulkSyncService.sync(
            professions = listOf(profession),
            recipes = listOf(recipeDetail(1001, reagentIds = listOf(2002, 2003), includeSlot = true)),
            modifiedCraftingCategories = listOf(category),
            modifiedCraftingSlots = listOf(slot),
        )
        professionRecipeBulkSyncService.sync(
            professions = listOf(profession),
            recipes = listOf(recipeDetail(1001, reagentIds = listOf(2002), includeSlot = false)),
            modifiedCraftingCategories = emptyList(),
            modifiedCraftingSlots = emptyList(),
        )

        assertEquals(1, countRows("recipe_reagent"))
        assertEquals(0, countRows("modified_crafting_slot"))
        assertEquals(0, countRows("modified_crafting_category"))
        assertEquals(0, countRows("modified_crafting_category_metadata"))
        assertEquals(0, countRows("modified_crafting_slot_metadata"))
    }

    @Test
    fun `sync allows duplicate slot types within the same recipe`() {
        val profession = professionWithRecipe(103, 1003)
        val category = ModifiedCraftingCategory(3003, locale("Optional Category"))
        val slotMetadata = ModifiedCraftingSlot(4003, locale("Optional Slot"), listOf(category))
        val recipe =
            recipeDetail(1003, reagentIds = emptyList(), includeSlot = false).copy(
                modifiedCraftingSlots =
                    listOf(
                        ModifiedCraftingSlot(id = 4003, description = locale("Optional Slot"), displayOrder = 0),
                        ModifiedCraftingSlot(id = 4003, description = locale("Optional Slot"), displayOrder = 1),
                    ),
            )

        professionRecipeBulkSyncService.sync(listOf(profession), listOf(recipe), listOf(category), listOf(slotMetadata))

        assertEquals(2, countRows("modified_crafting_slot"))
        assertEquals(
            2,
            countRowsWhere(
                "locale",
                "source_type = 'modified_crafting_slot' AND source_key LIKE '1003:%:4003' AND source_field = 'description'",
            ),
        )
    }

    @Test
    fun `sync persists data queryable for downstream item id extraction`() {
        val profession = professionWithRecipe(102, 1002)
        val recipe = recipeDetail(1002, reagentIds = listOf(2004, 2005), includeSlot = false)

        professionRecipeBulkSyncService.sync(listOf(profession), listOf(recipe), emptyList(), emptyList())

        assertEquals(listOf(2004, 2005), recipeRepository.findDistinctReagentItemIds().sorted())
        assertEquals(listOf(11002), recipeRepository.findDistinctCraftedItemIds().sorted())
        assertEquals(listOf(2004, 2005, 11002), recipeRepository.findDistinctReferencedItemIds())
    }

    @Test
    fun `removing a Forever recipe keeps the retail recipe with the same id and its modified slot`() {
        val category = ModifiedCraftingCategory(3004, locale("Optional Category"))
        val slot = ModifiedCraftingSlot(4004, locale("Optional Slot"), listOf(category))
        val profession = professionWithRecipe(104, 1004)
        val tier = profession.skillTiers.single()
        val recipe = recipeDetail(1004, reagentIds = emptyList(), includeSlot = true)
        professionRecipeBulkSyncService.sync(listOf(profession), listOf(recipe), listOf(category), listOf(slot))
        val foreverProfession = profession.copy(skillTiers = emptyList())
        professionRecipeBulkSyncService.syncProfessionSkillTier(
            foreverProfession,
            tier,
            listOf(recipe.copy(modifiedCraftingSlots = emptyList())),
            emptyList(),
            GameVersion.FOREVER,
        )

        val noRecipes = tier.copy(categories = emptyList())
        professionRecipeBulkSyncService.syncProfessionSkillTier(foreverProfession, noRecipes, emptyList(), emptyList(), GameVersion.FOREVER)

        assertEquals(0, countRowsWhere("recipe", "game_version_id = 2"))
        assertEquals(1, countRowsWhere("recipe", "game_version_id = 1"))
        assertEquals(1, countRows("modified_crafting_slot"))
    }

    private fun professionWithRecipe(
        professionId: Int,
        recipeId: Int,
    ): Profession =
        Profession(
            id = professionId,
            name = locale("Profession $professionId"),
            description = locale("Profession $professionId desc"),
            mediaUrl = "https://example.test/profession/$professionId",
            skillTiers =
                listOf(
                    SkillTier(
                        id = professionId + 10,
                        name = locale("Tier $professionId"),
                        minimumSkillLevel = 1,
                        maximumSkillLevel = 100,
                        categories =
                            listOf(
                                ProfessionCategory(
                                    name = locale("Category $professionId"),
                                    recipes = listOf(Recipe(id = recipeId, name = locale("Recipe $recipeId"))),
                                ),
                            ),
                    ),
                ),
        )

    private fun recipeDetail(
        recipeId: Int,
        reagentIds: List<Int>,
        includeSlot: Boolean,
    ): Recipe =
        Recipe(
            id = recipeId,
            name = locale("Recipe $recipeId"),
            description = locale("Recipe $recipeId desc"),
            craftedItemId = recipeId + 10_000,
            craftedQuantity = 1,
            reagents = reagentIds.map { reagentId -> RecipeReagent(reagentId, locale("Item $reagentId"), 2) },
            modifiedCraftingSlots =
                if (includeSlot) {
                    listOf(
                        ModifiedCraftingSlot(
                            id = 4000 + (recipeId - 1000),
                            description = locale("Slot $recipeId"),
                            displayOrder = 0,
                        ),
                    )
                } else {
                    emptyList()
                },
        )

    private fun locale(value: String) = LocaleDTO(en_US = value, en_GB = value)

    private fun countRows(tableName: String): Int =
        jdbcTemplate.queryForObject("SELECT COUNT(*) FROM $tableName", Int::class.java)!!

    private fun countRowsWhere(
        tableName: String,
        condition: String,
    ): Int = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM $tableName WHERE $condition", Int::class.java)!!

    private fun referencedLocaleTable(
        tableName: String,
        columnName: String,
    ): String =
        jdbcTemplate.queryForObject(
            """
            SELECT referenced_table_name
            FROM information_schema.KEY_COLUMN_USAGE
            WHERE table_schema = DATABASE()
              AND table_name = ?
              AND column_name = ?
              AND referenced_table_name IS NOT NULL
            """.trimIndent(),
            String::class.java,
            tableName,
            columnName,
        )!!
}
