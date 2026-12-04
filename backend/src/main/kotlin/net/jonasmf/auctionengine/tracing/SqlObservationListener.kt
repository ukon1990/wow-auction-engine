package net.jonasmf.auctionengine.tracing

import io.micrometer.observation.Observation
import io.micrometer.observation.ObservationRegistry
import net.jonasmf.auctionengine.admin.monitoring.sqlFingerprint
import net.ttddyy.dsproxy.ExecutionInfo
import org.springframework.beans.factory.ObjectProvider
import net.ttddyy.dsproxy.QueryInfo
import net.ttddyy.dsproxy.listener.QueryExecutionListener

/** A `sql` span per JDBC statement, only inside an already traced request or job, with the masked statement. */
class SqlObservationListener(
    registryProvider: ObjectProvider<ObservationRegistry>,
) : QueryExecutionListener {
    private val registry by lazy { registryProvider.getObject() }
    private val current = ThreadLocal<Observation>()

    override fun beforeQuery(
        execInfo: ExecutionInfo,
        queryInfoList: List<QueryInfo>,
    ) {
        if (registry.currentObservation == null || queryInfoList.isEmpty()) return
        val sql = queryInfoList.first().query
        current.set(
            Observation
                .createNotStarted("sql", registry)
                .contextualName("sql")
                .highCardinalityKeyValue("sql", sqlFingerprint(sql).take(MAX_SQL_LENGTH))
                .start(),
        )
    }

    override fun afterQuery(
        execInfo: ExecutionInfo,
        queryInfoList: List<QueryInfo>,
    ) {
        val observation = current.get() ?: return
        current.remove()
        execInfo.throwable?.let(observation::error)
        observation.stop()
    }

    private companion object {
        const val MAX_SQL_LENGTH = 300
    }
}
