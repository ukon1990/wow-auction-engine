package net.jonasmf.auctionengine.dashboard

import net.jonasmf.auctionengine.config.IntegrationTestBase
import net.jonasmf.auctionengine.generated.model.Dashboard
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate

class DashboardRepositoryIntegrationTest : IntegrationTestBase() {
    @Autowired
    lateinit var repository: DashboardRepository

    @Autowired
    lateinit var jdbcTemplate: JdbcTemplate

    @Test
    fun `saves, loads and updates a dashboard`() {
        val id = repository.insert("user-1", Dashboard.Kind.USER, dashboardRequest(), position = 0)

        val stored = repository.findById(id)!!
        assertThat(stored.ownerSubject).isEqualTo("user-1")
        assertThat(stored.dashboard.title).isEqualTo("Deals")
        assertThat(stored.dashboard.tags).containsExactly("gold")
        assertThat(stored.dashboard.definition).isEqualTo(dashboardDefinition())
        assertThat(stored.dashboard.parentChanged).isFalse()

        assertThat(repository.update(id, dashboardRequest("Renamed").copy(isPublic = true))).isTrue()
        assertThat(repository.findById(id)!!.dashboard).extracting("title", "isPublic").containsExactly("Renamed", true)
        assertThat(repository.delete(id)).isTrue()
        assertThat(repository.findById(id)).isNull()
    }

    @Test
    fun `lists by owner and by kind in position order`() {
        repository.insert("user-1", Dashboard.Kind.USER, dashboardRequest("B"), position = 1)
        repository.insert("user-1", Dashboard.Kind.USER, dashboardRequest("A"), position = 0)
        repository.insert("user-2", Dashboard.Kind.USER, dashboardRequest("Other"), position = 0)
        repository.insert(null, Dashboard.Kind.DEFAULT, dashboardRequest("Default"), position = repository.nextPositionForDefaults())

        assertThat(repository.listByOwner("user-1").map { it.title }).containsExactly("A", "B")
        assertThat(repository.listByKind(Dashboard.Kind.DEFAULT).map { it.title }).containsExactly("Default")
        assertThat(repository.countByOwner("user-1")).isEqualTo(2)
        assertThat(repository.nextPositionForOwner("user-1")).isEqualTo(2)
        assertThat(repository.nextPositionForDefaults()).isEqualTo(1)
    }

    @Test
    fun `copies track their parent and lose it when the parent is deleted`() {
        val parentId = repository.insert(null, Dashboard.Kind.DEFAULT, dashboardRequest(), position = 0)
        val copyId = repository.insert("user-1", Dashboard.Kind.USER, dashboardRequest(), position = 0, parentId = parentId)
        assertThat(repository.countChildren(parentId)).isEqualTo(1)

        jdbcTemplate.update("UPDATE dashboard SET updated_at = updated_at + INTERVAL 1 MINUTE WHERE id = ?", parentId)
        assertThat(repository.findById(copyId)!!.dashboard.parentChanged).isTrue()

        repository.delete(parentId)
        val copy = repository.findById(copyId)!!.dashboard
        assertThat(copy.parentId).isNull()
        assertThat(copy.parentChanged).isFalse()
    }
}
