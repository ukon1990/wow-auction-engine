package net.jonasmf.auctionengine.admin.monitoring

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class MonitoringPrimitivesTest {
    @Test
    fun `ring keeps the newest items oldest first`() {
        val ring = BoundedRing<Int>(3)
        (1..5).forEach(ring::add)

        assertThat(ring.toList()).containsExactly(3, 4, 5)
    }

    @Test
    fun `histogram reports bucket percentiles capped by the maximum and resets`() {
        val histogram = LatencyHistogram()
        listOf(1L, 3, 40, 40, 900).forEach(histogram::record)

        val snapshot = histogram.snapshotAndReset()

        assertThat(snapshot.count).isEqualTo(5)
        assertThat(snapshot.percentileMs(0.5)).isEqualTo(50)
        assertThat(snapshot.percentileMs(0.95)).isEqualTo(900)
        assertThat(histogram.snapshot().count).isZero()
    }

    @Test
    fun `fingerprints never keep literals`() {
        val sql = "SELECT  name FROM t1 WHERE id IN (1, 2, 3) AND email = 'a@b.c' AND v2 > -4.5"

        assertThat(sqlFingerprint(sql)).isEqualTo("SELECT name FROM t1 WHERE id IN (?, …) AND email = ? AND v2 > ?")
    }

    @Test
    fun `bulk inserts of any batch size share one fingerprint`() {
        val two = sqlFingerprint("INSERT INTO t (a, b) VALUES (?, ?),(?, ?)")
        val three = sqlFingerprint("INSERT INTO t (a, b) VALUES (1, 'x'), (2, 'y'), (3, 'z')")

        assertThat(two).isEqualTo("INSERT INTO t (a, b) VALUES (?, …), …")
        assertThat(three).isEqualTo(two)
    }

    @Test
    fun `huge bulk statements fingerprint without overflowing the stack`() {
        val rows = List(1_000) { "(?, ?, ?)" }.joinToString(", ")
        val ids = List(2_000) { "?" }.joinToString(", ")

        assertThat(sqlFingerprint("INSERT INTO t (a, b, c) VALUES $rows ON DUPLICATE KEY UPDATE a = VALUES(a)"))
            .isEqualTo("INSERT INTO t (a, b, c) VALUES (?, …), … ON DUPLICATE KEY UPDATE a = VALUES(a)")
        assertThat(sqlFingerprint("SELECT a FROM t WHERE id IN ($ids) AND (b = ? OR c = ?)"))
            .isEqualTo("SELECT a FROM t WHERE id IN (?, …) AND (b = ? OR c = ?)")
        assertThat(sqlFingerprint("INSERT INTO t (a, b, c) VALUES ${List(500_000) { "(?, ?, ?)" }.joinToString(", ")}"))
            .startsWith("INSERT INTO t (a, b, c) VALUES (?, …), …")
    }

    @Test
    fun `buffer pool hit share is unknown without reads`() {
        assertThat(bufferPoolHitPercent(0, 0)).isNull()
        assertThat(bufferPoolHitPercent(1_000, 10)).isEqualTo(99.0)
    }
}
