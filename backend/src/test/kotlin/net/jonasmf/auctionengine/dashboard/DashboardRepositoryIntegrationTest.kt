package net.jonasmf.auctionengine.dashboard

import io.mockk.every
import io.mockk.spyk
import net.jonasmf.auctionengine.config.IntegrationTestBase
import net.jonasmf.auctionengine.dashboard.DashboardScope.Defaults
import net.jonasmf.auctionengine.dashboard.DashboardScope.Owner
import net.jonasmf.auctionengine.generated.model.Dashboard
import net.jonasmf.auctionengine.generated.model.DashboardRequest
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.within
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.DefaultApplicationArguments
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

class DashboardRepositoryIntegrationTest : IntegrationTestBase() {
    @Autowired
    lateinit var repository: DashboardRepository

    @Autowired
    lateinit var jdbcTemplate: JdbcTemplate

    @Autowired
    lateinit var savedDashboardService: SavedDashboardService

    @Autowired
    lateinit var transactionTemplate: TransactionTemplate

    private val user1 = Owner("user-1")
    private val user2 = Owner("user-2")

    private fun insert(
        scope: DashboardScope,
        request: DashboardRequest,
    ) = repository.insert(scope, request)!!

    @Test
    fun `saves, loads, updates and deletes only within the scope`() {
        val id = insert(user1, dashboardRequest())

        val stored = repository.find(user1, id)!!
        assertThat(stored.kind).isEqualTo(Dashboard.Kind.USER)
        assertThat(stored.title).isEqualTo("Deals")
        assertThat(stored.tags).containsExactly("gold")
        assertThat(stored.definition).isEqualTo(dashboardDefinition())
        assertThat(stored.parentChanged).isFalse()
        assertThat(stored.copyCount).isZero()
        assertThat(stored.createdAt).isCloseTo(OffsetDateTime.now(ZoneOffset.UTC), within(5, ChronoUnit.SECONDS))
        assertThat(repository.find(user2, id)).isNull()
        assertThat(repository.find(Defaults, id)).isNull()

        assertThat(repository.update(user2, id, dashboardRequest("Stolen"))).isFalse()
        assertThat(repository.update(Defaults, id, dashboardRequest("Stolen"))).isFalse()
        assertThat(repository.update(user1, id, dashboardRequest("Renamed").copy(isPublic = true))).isTrue()
        assertThat(repository.find(user1, id)!!).extracting("title", "isPublic").containsExactly("Renamed", true)

        assertThat(repository.delete(user2, id)).isFalse()
        assertThat(repository.delete(Defaults, id)).isFalse()
        assertThat(repository.delete(user1, id)).isTrue()
        assertThat(repository.find(user1, id)).isNull()
    }

    @Test
    fun `appends, lists and reorders per scope`() {
        val second = insert(user1, dashboardRequest("B"))
        val first = insert(user1, dashboardRequest("A"))
        insert(user2, dashboardRequest("Other"))
        val default = insert(Defaults, dashboardRequest("Draft"))
        insert(Defaults, dashboardRequest("Published").copy(isPublic = true))

        assertThat(repository.list(user1).map { it.title }).containsExactly("B", "A")
        assertThat(repository.list(Defaults).map { it.title }).containsExactly("Draft", "Published")
        assertThat(repository.count(user1)).isEqualTo(2)
        assertThat(repository.count(Defaults)).isEqualTo(2)

        repository.reorder(user1, listOf(first, second))
        repository.reorder(user2, listOf(second, first)) // not user-2's: no effect
        repository.reorder(user1, listOf(default)) // a default: no effect
        assertThat(repository.list(user1).map { it.title }).containsExactly("A", "B")
        assertThat(repository.list(Defaults).first().id).isEqualTo(default)
    }

    @Test
    fun `finds own, public and published dashboards only`() {
        val private = insert(user1, dashboardRequest())
        val public = insert(user1, dashboardRequest().copy(isPublic = true))
        val draft = insert(Defaults, dashboardRequest())
        val published = insert(Defaults, dashboardRequest().copy(isPublic = true))

        assertThat(repository.findVisible(private, "user-1")).isNotNull()
        assertThat(repository.findVisible(private, "user-2")).isNull()
        assertThat(repository.findVisible(private, null)).isNull()
        assertThat(repository.findVisible(public, null)).isNotNull()
        assertThat(repository.findVisible(draft, null)).isNull()
        assertThat(repository.findVisible(published, null)).isNotNull()
    }

    @Test
    fun `copies are marked changed only by content edits of the parent and pull its definition`() {
        val parent = dashboardRequest().copy(isPublic = true)
        val parentId = insert(Defaults, parent)
        val copyId = repository.copy(user1, parentId)!!
        assertThat(repository.find(user1, copyId)!!).extracting("parentId", "isPublic", "position").containsExactly(parentId, false, 0)
        assertThat(repository.find(Defaults, parentId)!!.copyCount).isEqualTo(1)

        jdbcTemplate.update("UPDATE dashboard SET position = 5 WHERE id = ?", parentId)
        repository.update(Defaults, parentId, parent.copy(isPublic = true, isHidden = true))
        assertThat(repository.find(user1, copyId)!!.parentChanged).isFalse()

        val changed = dashboardDefinition(columns = 3)
        repository.update(Defaults, parentId, parent.copy(definition = changed))
        assertThat(repository.find(user1, copyId)!!.parentChanged).isTrue()

        assertThat(repository.pullParent(user2, copyId)).isFalse()
        assertThat(repository.pullParent(user1, copyId)).isTrue()
        val pulled = repository.find(user1, copyId)!!
        assertThat(pulled.definition).isEqualTo(changed)
        assertThat(pulled.parentChanged).isFalse()

        repository.update(Defaults, parentId, parent.copy(isPublic = false, definition = dashboardDefinition(columns = 5)))
        assertThat(repository.find(user1, copyId)!!).extracting("parentId", "parentChanged").containsExactly(null, false)
        assertThat(repository.pullParent(user1, copyId)).isFalse()
        assertThat(repository.copy(user1, parentId)).isNull()

        repository.delete(Defaults, parentId)
        val copy = repository.find(user1, copyId)!!
        assertThat(copy.parentId).isNull()
        assertThat(copy.parentChanged).isFalse()
    }

    @Test
    fun `the preset seeder fills empty defaults once and never touches existing ones`() {
        val seeder = DashboardPresetSeeder(savedDashboardService, jdbcTemplate, transactionTemplate)

        seeder.run(DefaultApplicationArguments())
        seeder.run(DefaultApplicationArguments())

        val seeded = repository.list(Defaults)
        assertThat(seeded.map { it.title }).containsExactlyElementsOf(DASHBOARD_PRESETS.map { it.title })
        assertThat(seeded).allMatch { it.isPublic }

        seeded.drop(1).forEach { repository.delete(Defaults, it.id) }
        seeder.run(DefaultApplicationArguments())
        assertThat(repository.list(Defaults)).hasSize(1)
    }

    @Test
    fun `a preset seed that fails partway leaves no defaults behind`() {
        val failing = spyk(savedDashboardService)
        every { failing.create(Defaults, match { it.title == DASHBOARD_PRESETS[2].title }, false) } throws IllegalStateException("boom")

        DashboardPresetSeeder(failing, jdbcTemplate, transactionTemplate).run(DefaultApplicationArguments())

        assertThat(repository.list(Defaults)).isEmpty()
    }
}
