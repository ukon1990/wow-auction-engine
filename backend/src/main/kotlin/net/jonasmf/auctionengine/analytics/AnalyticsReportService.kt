package net.jonasmf.auctionengine.analytics

import net.jonasmf.auctionengine.generated.model.AdminAnalyticsApiRoute
import net.jonasmf.auctionengine.generated.model.AdminAnalyticsBreakdowns
import net.jonasmf.auctionengine.generated.model.AdminAnalyticsCount
import net.jonasmf.auctionengine.generated.model.AdminAnalyticsError
import net.jonasmf.auctionengine.generated.model.AdminAnalyticsKpis
import net.jonasmf.auctionengine.generated.model.AdminAnalyticsPoint
import net.jonasmf.auctionengine.generated.model.AdminAnalyticsReport
import net.jonasmf.auctionengine.generated.model.AdminAnalyticsResponsePoint
import net.jonasmf.auctionengine.generated.model.AdminAnalyticsSummary
import net.jonasmf.auctionengine.generated.model.AdminAnalyticsVital
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.web.server.ResponseStatusException
import java.time.Clock
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.math.roundToLong

private val RANGES =
    mapOf("24h" to Duration.ofHours(24), "7d" to Duration.ofDays(7), "30d" to Duration.ofDays(30), "90d" to Duration.ofDays(90))
private const val TOP = 20
private const val SMALL = 10
private const val LIVE_PAGES = 3
private val LIVE_WINDOW = Duration.ofMinutes(5)
private val MINI_MONITOR_WINDOW = Duration.ofMinutes(10)
private val PATH_VARIABLE = Regex("\\{[^}]*}")
private const val REALM_KEY = "CONCAT(COALESCE(wow_region, ''), '|', COALESCE(game_version, ''), '|', realm)"
private const val ITEM_KEY = "CONCAT(entity_id, '|', COALESCE(game_version, ''))"

/** Builds the admin analytics report; every query is bounded by the range and by a row limit. */
@Service
class AnalyticsReportService(
    private val events: AnalyticsRepository,
    private val server: ServerMetricsRepository,
    private val clock: Clock,
) {
    fun report(
        range: String,
        excludeAdmins: Boolean = false,
    ): AdminAnalyticsReport {
        val events = if (excludeAdmins) events.withoutAdmins() else events
        val length = RANGES[range] ?: throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown range: $range")
        val to = LocalDateTime.now(clock)
        val from = to.minus(length)
        val bucket = if (length <= Duration.ofDays(1)) Bucket.HOUR else Bucket.DAY
        return AdminAnalyticsReport(
            range = range,
            from = from.atOffset(ZoneOffset.UTC),
            to = to.atOffset(ZoneOffset.UTC),
            bucket = if (bucket == Bucket.HOUR) AdminAnalyticsReport.Bucket.HOUR else AdminAnalyticsReport.Bucket.DAY,
            kpis = events.kpis(from, to).toKpis(),
            previous = events.kpis(from.minus(length), from).toKpis(),
            liveVisitors = events.liveVisitors(to.minus(LIVE_WINDOW)),
            traffic = events.series(from, to, bucket).map { it.toPoint(null) },
            gameVersions = events.series(from, to, bucket, "game_version").map { it.toPoint(it.key) },
            breakdowns = breakdowns(events, from, to),
            vitals = vitals(events, from, to, byRoute = false),
            pageVitals = vitals(events, from, to, byRoute = true),
            responseTimes = responseTimes(events, from, to, bucket),
            apiRoutes = apiRoutes(events, from, to),
            errors =
                events.errors(from, to, TOP).map {
                    AdminAnalyticsError(
                        name = it.name,
                        count = it.count,
                        visitors = it.visitors,
                        lastSeen = it.lastSeen.atOffset(ZoneOffset.UTC),
                        route = it.route,
                        lastCorrelationId = it.lastCorrelationId,
                    )
                },
            serverLoad = server.load(from, to, bucket),
            slowestMinutes = server.slowestMinutes(from, to, SMALL),
        )
    }

    /** Live and today's numbers for the mini monitor: four small queries over today's rows only. */
    fun summary(): AdminAnalyticsSummary {
        val now = LocalDateTime.now(clock)
        val today = now.toLocalDate().atStartOfDay()
        val liveSince = now.minus(LIVE_WINDOW)
        val kpis = events.kpis(today, now)
        return AdminAnalyticsSummary(
            liveVisitors = events.liveVisitors(liveSince),
            visitorsToday = kpis.visitors,
            pageViewsToday = kpis.pageViews,
            errorsToday = events.errorCount(today),
            livePages = events.countBy(liveSince, now, "name", "pageview", LIVE_PAGES).map { it.toCount() },
            lastMinutes = events.series(now.minus(MINI_MONITOR_WINDOW), now, Bucket.MINUTE).map { it.toPoint(null) },
        )
    }

    private fun breakdowns(
        events: AnalyticsRepository,
        from: LocalDateTime,
        to: LocalDateTime,
    ): AdminAnalyticsBreakdowns {
        fun pageviews(
            key: String,
            limit: Int = TOP,
            where: String = "",
        ) = events.countBy(from, to, key, "pageview", limit, where).map { it.toCount() }
        // Visible time can arrive in several parts per page view (tab switches), so it is summed per view.
        val engaged = events.countBy(from, to, "name", "engagement", TOP).associate { it.key to (it.value ?: 0.0) * it.count }
        val roundTrips = events.p75By(from, to, "country", "api")
        return AdminAnalyticsBreakdowns(
            pages = pageviews("name").map { page -> page.copy(valueMs = engaged[page.key]?.let { (it / page.count).roundToLong() }) },
            entryPages = events.entryPages(from, to, TOP).map { it.toCount() },
            referrers = pageviews("referrer_host", where = "AND (referrer_host IS NOT NULL OR referrer_tag IS NOT NULL)"),
            referrerTags = pageviews("CONCAT(COALESCE(referrer_host, ''), '|', referrer_tag)", where = "AND referrer_tag IS NOT NULL"),
            referrerPaths = pageviews("CONCAT(referrer_host, '|', referrer_path)", where = "AND referrer_path IS NOT NULL"),
            countries = pageviews("country"),
            regions = pageviews("wow_region"),
            realms = realms(events, pageviews(REALM_KEY, where = "AND realm IS NOT NULL")),
            gameVersions = pageviews("game_version"),
            roles = pageviews("role"),
            devices = pageviews("device"),
            browsers = pageviews("browser"),
            os = pageviews("os"),
            screens = pageviews("screen"),
            connections = pageviews("connection"),
            locales = pageviews("locale"),
            features = events.countBy(from, to, "name", "event", TOP).map { it.toCount() },
            items = items(events, from, to),
            roundTripByCountry =
                roundTrips.sortedByDescending { it.count }.take(TOP).map {
                    AdminAnalyticsCount(it.key, it.count, 0, 0, it.p75.roundToLong())
                },
        )
    }

    /** Adds the realm's name as `label` and its auction house as `detail`; keys are `region|gameVersion|slug`. */
    private fun realms(
        events: AnalyticsRepository,
        rows: List<AdminAnalyticsCount>,
    ): List<AdminAnalyticsCount> {
        val names = events.realmNames(rows.map { it.key.substringAfterLast('|') }.toSet())
        return rows.map { row ->
            val (region, _, slug) = row.key.split('|')
            val (name, house) = names[region to slug] ?: (null to null)
            row.copy(label = name, detail = house)
        }
    }

    private fun items(
        events: AnalyticsRepository,
        from: LocalDateTime,
        to: LocalDateTime,
    ): List<AdminAnalyticsCount> {
        val rows =
            events
                .countBy(from, to, ITEM_KEY, "event", TOP, "AND name = 'item_opened' AND entity_id IS NOT NULL")
                .map { it.toCount() }
        val names = events.itemNames(rows.mapNotNull { it.key.substringBefore('|').toLongOrNull() }.toSet())
        return rows.map { row ->
            val id = row.key.substringBefore('|').toLongOrNull()
            val version = row.key.substringAfter('|').ifBlank { "retail" }
            // An id missing from the event's game version still has a name in another catalogue.
            val item = id?.let { names[it to version] ?: names.entries.firstOrNull { (key) -> key.first == it }?.value }
            row.copy(label = item?.name, detail = item?.quality, iconUrl = item?.iconUrl)
        }
    }

    private fun vitals(
        events: AnalyticsRepository,
        from: LocalDateTime,
        to: LocalDateTime,
        byRoute: Boolean,
    ): List<AdminAnalyticsVital> {
        val key = if (byRoute) "CONCAT(COALESCE(route, ''), '|', name)" else "name"
        val p75 = events.p75By(from, to, key, "vital").associate { it.key to it.p75 }
        return events
            .vitalRatings(from, to, byRoute)
            .map {
                val p75Key = if (byRoute) "${it.route.orEmpty()}|${it.name}" else it.name
                AdminAnalyticsVital(it.name, it.count, p75[p75Key] ?: 0.0, it.good, it.needsWork, it.poor, it.route)
            }.sortedByDescending { it.count }
            .take(if (byRoute) TOP * VITALS.size else VITALS.size)
    }

    private fun responseTimes(
        events: AnalyticsRepository,
        from: LocalDateTime,
        to: LocalDateTime,
        bucket: Bucket,
    ): List<AdminAnalyticsResponsePoint> {
        val roundTrips =
            events.p75By(from, to, bucket.of("occurred_at"), "api").associate { LocalDateTime.parse(it.key.replace(' ', 'T')) to it.p75 }
        val serverTimes = server.routeTimings(from, to, bucket).associateBy { it.bucket!! }
        return (roundTrips.keys + serverTimes.keys).sorted().map { at ->
            AdminAnalyticsResponsePoint(
                at = at.atOffset(ZoneOffset.UTC),
                roundTripP75Ms = roundTrips[at]?.roundToLong(),
                serverP50Ms = serverTimes[at]?.p50Ms,
                serverP95Ms = serverTimes[at]?.p95Ms,
            )
        }
    }

    /** API routes of the hour around [at]: server route timings are kept per hour. */
    fun routesAround(at: LocalDateTime): List<AdminAnalyticsApiRoute> {
        val hour = at.truncatedTo(java.time.temporal.ChronoUnit.HOURS)
        return apiRoutes(events, hour, hour.plusHours(1))
    }

    /** Joins server route patterns and browser paths on their shape, with every path variable written `{id}`. */
    private fun apiRoutes(
        events: AnalyticsRepository,
        from: LocalDateTime,
        to: LocalDateTime,
    ): List<AdminAnalyticsApiRoute> {
        val roundTrips = events.p75By(from, to, "name", "api").associateBy { normalizeRoute(it.key) }
        // Methods sharing a path (GET and PUT) are added up; p50 is weighted by requests, p95 is the worst.
        val serverRoutes =
            server.routeTimings(from, to, null).groupBy { normalizeRoute(it.route.orEmpty()) }.mapValues { (_, rows) ->
                val requests = rows.sumOf { it.requests }
                rows.first().copy(
                    method = rows.mapNotNull { it.method }.distinct().joinToString("/"),
                    requests = requests,
                    errors = rows.sumOf { it.errors },
                    p50Ms = if (requests == 0L) 0 else rows.sumOf { it.p50Ms * it.requests } / requests,
                    p95Ms = rows.maxOf { it.p95Ms },
                )
            }
        return (roundTrips.keys + serverRoutes.keys)
            .map { route ->
                val serverRow = serverRoutes[route]
                val browser = roundTrips[route]
                AdminAnalyticsApiRoute(
                    route = route,
                    calls = serverRow?.requests ?: browser?.count ?: 0,
                    errors = serverRow?.errors ?: 0,
                    method = serverRow?.method,
                    serverP50Ms = serverRow?.p50Ms,
                    serverP95Ms = serverRow?.p95Ms,
                    roundTripP75Ms = browser?.p75?.roundToLong(),
                )
            }.sortedByDescending { it.roundTripP75Ms ?: it.serverP95Ms ?: 0 }
            .take(TOP)
    }
}

internal fun normalizeRoute(route: String): String = route.substringBefore('?').removePrefix("/api").replace(PATH_VARIABLE, "{id}")

private fun KpiRow.toKpis() = AdminAnalyticsKpis(visitors, pageViews, signedInVisitors, averageEngagedMs?.roundToLong() ?: 0)

private fun SeriesRow.toPoint(key: String?) = AdminAnalyticsPoint(bucket.atOffset(ZoneOffset.UTC), visitors, pageViews, key)

private fun CountRow.toCount() =
    AdminAnalyticsCount(key, count, visitors, signedIn, value?.roundToLong(), lastSeen = lastSeen?.atOffset(ZoneOffset.UTC))
