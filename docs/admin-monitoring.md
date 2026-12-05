# Admin performance and database monitoring

`/admin/status` shows how the backend and MariaDB are doing. Each regional backend monitors itself; nothing is
stored in the database, and history is lost when the backend restarts.

## Page layout

Tabs, kept in `?tab=`:

- **Overview**: live stat cards and gauges, warnings, and the performance charts.
- **Requests & SQL**: the SQL editor and one search over these sub-tabs:
  - Running queries: live, with real values.
  - SQL statements: grouped, with values masked.
  - Slow queries.
  - Routes.
  - Slow requests.

  Lists are paged with 25 rows per page, and long text is shortened with an ellipsis. Clicking a SQL row opens
  the full SQL with Copy, Explain and Analyze. Explain and Analyze work on running queries only, because masked
  SQL has no values.
- **Database**: storage overview, tables and largest indexes as sub-tabs.
- **Background** (`/admin/background/*`, `AdminBackgroundController`): downloads that run without a page.
  - Map pictures: this backend's queued and running builds (refreshed every 5 s), builds failed in the last hour
    with their error and a Retry, and "Continue missing" (resume) or "Full rebuild" for one version, for a list of map
    ids or every shown map. A rebuild draws every tile again over the stored keys of the map's fingerprint
    folder and writes `meta.json` and the map's pointer last, so the old picture is served until it finishes; "Continue
    missing" also re-checks maps against a new game build and keeps unchanged ones
    ([storage](game-maps.md#storage-and-serving)). State is in memory; a full queue skips maps (the count is shown).
  - Media fetches: counts and a paged list of `blizzard_media_fetch_failure` (item appearances, recipes,
    professions, NPC portraits). Retry deletes the chosen rows, or every row matching the filter, so the next
    backfill tries them again, disabled ones included; "Run backfill now" starts it at once.
  - S3 storage: on demand only, lists every bucket and sums objects and bytes per two-level prefix with a cost
    estimate at S3 Standard rates. One LIST request per 1,000 objects; the result stays in memory.

## Server-side history

`admin/monitoring/PerformanceSampler` runs every `app.monitoring.sample-interval-ms` (5 s) and keeps
`history-size` (17 280, 24 hours, about 8 MB of heap) samples in an in-memory ring. A sample holds:

- JVM: heap and non-heap, process and system CPU, threads, GC count and time in the interval.
- Hikari pool: active, idle, total, waiting threads, max.
- Requests and SQL in the interval: count, 5xx, p50/p95/max latency.
- MariaDB, from one `SHOW GLOBAL STATUS`: threads connected and running, statements per second, buffer pool hit rate.

Sampling needs `@EnableScheduling` (`app.scheduling.enabled`), so it is off in the `test` profile; tests call
`sample()` directly.

The Overview charts offer 1 h, 6 h and 24 h (`GET /admin/performance?range=`). The server averages longer
ranges into epoch-aligned buckets so a response never holds more than 720 points: 30 s buckets for 6 h and 2 min
for 24 h. Counts are summed, maxima and p95 take the worst value in the bucket, and gauges are averaged.

The page loads the chosen range once. After that, at the sample interval, it asks with `since=<its newest point>`
and replaces that point, because the newest bucket is still filling. It no longer builds history in the
browser. The live `GET /admin/status` poll (running queries, stat cards, gauges) is unchanged.

## Request and SQL statistics

- `RequestTimingFilter` times every request by Spring route pattern (never raw paths). Routes are capped at
  `max-routes`; requests of at least `slow-request-ms` are kept as slow requests with their correlation id.
- `DataSourceConfig` wraps the pool with datasource-proxy; `QueryMetrics` times every statement per fingerprint.
  Fingerprints mask string and number literals; bind values are never read.
- The monitoring endpoints themselves (`/admin/status`, `/admin/performance*`, `/health`) are not counted.
- Slow reads (`SELECT`/`WITH`) also keep the statement with its real bind values (`fullSql`). This is only
  in the 50-entry recent slow query list, and only outside user requests (`/profile`, `/auth`), so they can be
  explained. Values are cut to 200 characters. Everything else stays masked.
- `POST /admin/performance/reset` clears route and SQL statistics; samples stay.

Warnings (`heap_high`, `cpu_high`, `pool_saturated`, `slow_requests`, `server_errors`) come from the latest sample.

## Database and storage

`GET /admin/performance/database` (`DatabaseStatsReader`) is read on page open and on **Refresh database**, never
polled. It returns:

- Schema totals: data, index and free bytes; tables and estimated rows.
- Connections, buffer pool size, use, dirty pages and hit rate since start.
- Slow queries, temporary tables on disk, row lock waits, deadlocks and network bytes.
- Per table: engine, rows, sizes, fragmentation, partitions, plus row reads, writes and I/O wait from
  `performance_schema` when it is on.
- The 30 largest indexes from `mysql.innodb_index_stats`, which needs read access to the `mysql` schema.

## Sync jobs and Blizzard API status

The Background tab opens with **Sync jobs**: the latest run of every background job (`GET
/admin/background/sync-jobs`), with start, duration, status (running, succeeded, failed, interrupted), rows changed
and error; clicking a job shows its latest 50 runs (`?job=`). `BackgroundWorkLauncher` writes one `sync_job_run` row
per run; rows a stopped process left running become `INTERRUPTED` at the next start. Jobs report changes with
`reportChanges` (connected realms synced, items fetched, media updated). Failures caught inside a job (for example one
game version of the item sync) still end as succeeded.

On restart, `launchIfDue` starts a job's startup run only when its last successful run is older than its interval
(connected realms, items and media 1 hour, TSM and analytics retention 1 day, professions 7 days) and no attempt
started in the last 15 minutes. A job that fails or takes the server down (its run ends `INTERRUPTED`) therefore
starts at most once per 15 minutes instead of on every restart. **Run now** on a job's history (`POST
/admin/background/sync-jobs/{job}/run`) starts it on this instance regardless; the regular schedules are unchanged. `app.scheduling.startup-catch-up=false` (`WAE_STARTUP_CATCH_UP`) skips every startup run.

The **Blizzard API** table lists the status per region and API area (`GET /admin/background/blizzard-api`); players
only see the auctions area (`GET /status/blizzard`, the site-wide notice), since that is what leaves prices stale. `BlizzardApiStatusTracker` counts each Blizzard call (API and OAuth token) per minute,
region and area in memory and adds finished minutes to `blizzard_api_status_minute`. A region is DOWN when its calls
and area in the last 10 minutes all failed (server errors, timeouts, rate limits, calls without an access token),
DEGRADED when over a fifth failed; client errors such as 404 for unknown items do not count, but a refused token
request does. The Background tab's other tables (map builds, media failures, S3 prefixes) use the shared admin
table; media failures are selected by clicking rows.

## Mini monitor

An admin can tick **Mini monitor on every page** on the status page and **Visitors in the mini monitor** on the
analytics page. Each choice is kept in `localStorage` (`wae.admin.monitor-widget`, `wae.admin.analytics-widget`).

- **Server part:** polls `GET /admin/performance/summary` at the sample interval and shows heap, CPU, p95 and pool.
- **Visitors part:** polls `GET /admin/analytics/summary` every 15 s and shows live visitors (last 5 minutes),
  today's visitors and page views, the busiest pages right now and today's errors
  ([analytics.md](analytics.md)).

With both on they share one card and one sparkline over the last 10 minutes: heap % and live visitors are plotted
by time, so a visitor peak lines up with the heap use at that moment.

## Configuration

`app.monitoring.*` in `application.yml`: `enabled` (`WAE_MONITORING_ENABLED`), `sample-interval-ms`
(`WAE_MONITORING_SAMPLE_INTERVAL_MS`), `history-size`, `slow-request-ms`, `slow-query-ms`, `max-routes`,
`max-query-fingerprints`, `recent-slow-size`.
