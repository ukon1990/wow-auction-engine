package net.jonasmf.auctionengine.dashboard

import net.jonasmf.auctionengine.config.IntegrationTestBase
import net.jonasmf.auctionengine.generated.model.Dashboard
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.within
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

class DashboardRepositoryIntegrationTest : IntegrationTestBase() {
    @Autowired
    lateinit var repository: DashboardRepository

    @Autowired
    lateinit var jdbcTemplate: JdbcTemplate

    @Test
    fun `saves, loads, updates and deletes only within the owner scope`() {
        val id = repository.insert("user-1", dashboardRequest(), position = 0)

        val stored = repository.findById(id)!!
        assertThat(stored.ownerSubject).isEqualTo("user-1")
        assertThat(stored.dashboard.kind).isEqualTo(Dashboard.Kind.USER)
        assertThat(stored.dashboard.title).isEqualTo("Deals")
        assertThat(stored.dashboard.tags).containsExactly("gold")
        assertThat(stored.dashboard.definition).isEqualTo(dashboardDefinition())
        assertThat(stored.dashboard.parentChanged).isFalse()
        assertThat(stored.dashboard.createdAt).isCloseTo(OffsetDateTime.now(ZoneOffset.UTC), within(5, ChronoUnit.SECONDS))

        assertThat(repository.update(id, "user-2", dashboardRequest("Stolen"))).isFalse()
        assertThat(repository.update(id, null, dashboardRequest("Stolen"))).isFalse()
        assertThat(repository.update(id, "user-1", dashboardRequest("Renamed").copy(isPublic = true))).isTrue()
        assertThat(repository.findById(id)!!.dashboard).extracting("title", "isPublic").containsExactly("Renamed", true)

        assertThat(repository.delete(id, "user-2")).isFalse()
        assertThat(repository.delete(id, "user-1")).isTrue()
        assertThat(repository.findById(id)).isNull()
    }

    @Test
    fun `lists by owner and defaults in position order`() {
        repository.insert("user-1", dashboardRequest("B"), position = 1)
        repository.insert("user-1", dashboardRequest("A"), position = 0)
        repository.insert("user-2", dashboardRequest("Other"), position = 0)
        repository.insert(null, dashboardRequest("Draft"), position = repository.nextPosition(null))
        repository.insert(null, dashboardRequest("Published").copy(isPublic = true), position = repository.nextPosition(null))

        assertThat(repository.listByOwner("user-1").map { it.title }).containsExactly("A", "B")
        assertThat(repository.listDefaults(publishedOnly = false).map { it.title }).containsExactly("Draft", "Published")
        assertThat(repository.listDefaults(publishedOnly = true).map { it.title }).containsExactly("Published")
        assertThat(repository.countByOwner("user-1")).isEqualTo(2)
        assertThat(repository.nextPosition("user-1")).isEqualTo(2)
        assertThat(repository.nextPosition(null)).isEqualTo(2)
    }

    @Test
    fun `finds own, public and published dashboards only`() {
        val private = repository.insert("user-1", dashboardRequest(), position = 0)
        val public = repository.insert("user-1", dashboardRequest().copy(isPublic = true), position = 1)
        val draft = repository.insert(null, dashboardRequest(), position = 0)
        val published = repository.insert(null, dashboardRequest().copy(isPublic = true), position = 1)

        assertThat(repository.findVisible(private, "user-1")).isNotNull()
        assertThat(repository.findVisible(private, "user-2")).isNull()
        assertThat(repository.findVisible(private, null)).isNull()
        assertThat(repository.findVisible(public, null)).isNotNull()
        assertThat(repository.findVisible(draft, null)).isNull()
        assertThat(repository.findVisible(published, null)).isNotNull()
    }

    @Test
    fun `copies are marked changed only by content edits of the parent`() {
        val parent = dashboardRequest()
        val parentId = repository.insert(null, parent, position = 0)
        val copyId = repository.insert("user-1", parent, position = 0, parentId = parentId)
        assertThat(repository.countChildren(parentId)).isEqualTo(1)

        jdbcTemplate.update("UPDATE dashboard SET position = 5 WHERE id = ?", parentId)
        repository.update(parentId, null, parent.copy(isPublic = true, isHidden = true))
        assertThat(repository.findById(copyId)!!.dashboard.parentChanged).isFalse()

        repository.update(parentId, null, parent.copy(definition = dashboardDefinition(columns = 3)))
        assertThat(repository.findById(copyId)!!.dashboard.parentChanged).isTrue()

        repository.delete(parentId, null)
        val copy = repository.findById(copyId)!!.dashboard
        assertThat(copy.parentId).isNull()
        assertThat(copy.parentChanged).isFalse()
        assertThat(repository.countChildren(parentId)).isZero()
    }
}
