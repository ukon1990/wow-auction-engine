package net.jonasmf.auctionengine.admin.monitoring

import net.ttddyy.dsproxy.proxy.ParameterSetOperation
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.sql.PreparedStatement
import java.sql.Types

class SlowQuerySqlTest {
    @Test
    fun `puts bound values back outside string literals`() {
        val sql = "SELECT id FROM item WHERE id = ? AND note = '?' AND name = ? AND deleted_at IS ?"
        val parameters =
            listOf(
                set("setLong", Int::class.java, Long::class.java, 1, 42L),
                set("setString", Int::class.java, String::class.java, 2, "O'Brien"),
                set("setNull", Int::class.java, Int::class.java, 3, Types.TIMESTAMP),
            )

        assertThat(inlineParameters(sql, parameters))
            .isEqualTo("SELECT id FROM item WHERE id = 42 AND note = '?' AND name = 'O''Brien' AND deleted_at IS NULL")
    }

    @Test
    fun `keeps real values only for reads outside user requests`() {
        assertThat(keepsFullSql("  select * from auction", "/auctions/search")).isTrue()
        assertThat(keepsFullSql("WITH x AS (SELECT 1) SELECT * FROM x", null)).isTrue()
        assertThat(keepsFullSql("INSERT INTO auction VALUES (?)", null)).isFalse()
        assertThat(keepsFullSql("SELECT * FROM profile_character", "/profile/characters")).isFalse()
    }

    private fun set(
        name: String,
        indexType: Class<*>,
        valueType: Class<*>,
        index: Int,
        value: Any,
    ) = ParameterSetOperation(PreparedStatement::class.java.getMethod(name, indexType, valueType), arrayOf(index, value))
}
