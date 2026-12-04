# Analytics

Cookieless, anonymous product analytics and persisted server load, shown on `/admin/analytics` (admins only). The
public privacy notice is `/privacy`.

## Privacy model

- **No cookies and no browser storage for analytics.** The browser sends events with `fetch(..., { keepalive: true })`
  to `POST /api/analytics/events`. Do Not Track is not used (it has no legal force and Firefox dropped it).
- **Global Privacy Control** limits what is kept instead of switching analytics off: the browser reads no screen or
  connection and sends no referrer, and the batch carries `limited: true`, so the backend stores no visitor hash,
  country, device, browser or OS. Those events count as page views, feature use, timings and errors, never as
  visitors.
- **Visitors.** The backend computes `sha256(dailySalt, ip, userAgent)` cut to 8 bytes (`VisitorHasher`). The salt
  is random, lives only in memory and is replaced every UTC day (and on restart, which overcounts returning visitors on
  that day). After the salt is gone a stored hash cannot be linked to a person or to another day. "Visitors" in the
  report are daily unique visitors summed over the range.
- **Never stored:** IP address, user agent, user id or token subject, query strings (also not the referrer's), search text,
  stack traces, client session ids.
- **Correlation ids, on errors only.** A failed API call (`api_0`, `api_5xx`) keeps that one request's
  `X-Correlation-ID`, so the error can be looked up in the server logs (Grafana). It is a fresh UUID per request, but
  the log line of that request also holds the tab's client session id, so these few rows are linkable to logs for
  as long as the logs are kept. No other event type stores it, and Global Privacy Control batches never do. The report
  shows the newest one per error (`lastCorrelationId`).
- **Stored per event (`analytics_event`):** type, route template (`/:region/:realm/item/:itemId`) or event / metric /
  error name, value (ms or CLS score), item id, role (`anonymous`, `user`, `admin`, from the bearer token the SSR proxy
  attaches, never from the body), device, browser and OS families (`UserAgentClassifier`), screen-width bucket,
  connection type, UI locale, country code, Blizzard region, realm slug, game version and, on the first page view, where the
  visit came from: the referrer host, its path when the other site sends one (most send only their origin, so
  `reddit.com` usually comes without the thread), and a link tag from the landing URL: `ref`, else
  `utm_source/utm_campaign`. Tag links you post, such as `?ref=reddit-woweconomy`, to tell them apart. The admin
  page lists tags and paths under each referrer (expand the row); tagged visits without a referrer are listed as
  "Tagged, no referrer".
- **Country.** Looked up in memory from a DB-IP Lite country `.mmdb` file (CC BY 4.0, attributed on the analytics
  page; `WAE_ANALYTICS_GEOIP_DATABASE`, read by `CountryLookup`). Without the file the country is null.
    - **Production:** the backend `Dockerfile` downloads the current month's file at image build time (falling back to
      last month) into `/app/geoip/` and sets the variable. A failed download still builds an image, just without
      countries.
    - **Locally:** download it once into the git-ignored `backend/.geoip/` and export the variable:
      `curl -fsSL https://download.db-ip.com/free/dbip-country-lite-$(date +%Y-%m).mmdb.gz | gunzip > backend/.geoip/dbip-country-lite.mmdb`
      and `WAE_ANALYTICS_GEOIP_DATABASE=$PWD/backend/.geoip/dbip-country-lite.mmdb`. Requests from localhost have no
      country.
- **Bots** (user agent pattern) are dropped. Each visitor hash may send at most `max-events-per-minute` events.
- **Admins are counted** like any other visitor (role `admin`), so the owner's own visits line up with the server
  load history.
- **Legal basis:** legitimate interest (GDPR Art. 6(1)(f)); see the privacy page.

The SSR server (`frontend/src/server.ts`) replaces `X-Forwarded-For` with `req.ip` (proxy hops from `TRUST_PROXY_HOPS`, default 1) when it proxies `/api`, so the
backend sees the client address behind Traefik rather than a header the client chose.

## Events

| type         | name                                                                                                                                                                                                                                                             | value                                                |
| ------------ | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ---------------------------------------------------- |
| `pageview`   | route template                                                                                                                                                                                                                                                   | -                                                    |
| `engagement` | route template                                                                                                                                                                                                                                                   | visible ms before leaving the page or hiding the tab |
| `event`      | `realm_selected`, `game_version_switched`, `faction_switched`, `auction_search`, `auction_sort`, `auction_filter`, `item_opened` (with item id), `crafting_search`, `crafting_sort`, `crafting_filter`, `sign_in`, `sign_up`, `profession_saved`, `wowhead_link` | -                                                    |
| `vital`      | `LCP`, `INP`, `CLS`, `FCP`, `TTFB` (`web-vitals`), `page_load`                                                                                                                                                                                                   | ms or score                                          |
| `api`        | API path with ids written `{id}`                                                                                                                                                                                                                                 | browser round trip ms                                |
| `error`      | `<Name>: <first line of message>` (150 chars) or `api_<status>`                                                                                                                                                                                                  | -                                                    |

The backend accepts only the feature event names in `FEATURE_EVENTS` (`AnalyticsIngestService.kt`); add a name there and
to `FeatureEvent` in `frontend/src/app/core/analytics/analytics.service.ts` together. Market and crafting feature events
come from query-parameter changes on those pages, so the pages themselves need no tracking code.

## Server load and route timings

Nothing is measured on the request path beyond what `RequestTimingFilter` already does.

- `ServerMetricsRecorder` runs at second 5 of every minute and rolls the in-memory 5-second samples of the previous
  minute (`PerformanceSampler`, see [admin-monitoring.md](admin-monitoring.md)) into one `server_metrics_minute` row:
  CPU, heap, GC, threads, pool use and waiters, request count and p95, SQL p95, DB threads and queries per second,
  and the background tasks that ran (`BackgroundWorkLauncher.drainTaskNames`).
- At the top of every hour it writes per-route latency since the previous hour (`RequestMetrics.drainHourRoutes`) to
  `analytics_route_hourly`. The report joins these with browser round trips on the route shape.
- A restart loses the current minute and hour.

## Request logs

`RequestLogCapture` is a Logback appender that buffers each request's log lines by correlation id (at most 500 open
requests, 50 lines each, 4000 characters per line with the stack trace). When `RequestLogFilter` sees the request end,
its lines are kept if it logged a warning or error or answered with a 5xx; otherwise they are dropped. Async (suspend)
requests are decided when their async dispatch ends (the filter restores the correlation id there). An exception
that escapes the handler is recorded as an ERROR line with its stack trace and counts as a 5xx, since the container
logs it later without the request's MDC. Kept lines are written to `request_log` every 5 seconds,
at most 5000 per flush. Lines without a correlation id (background jobs) are never captured.

The page opens them in a drilldown: clicking an error shows `GET /api/admin/analytics/request-logs/{correlationId}`;
clicking a slowest minute shows `GET /api/admin/analytics/minutes/{at}` (API routes of that hour, since route timings
are hourly, and the request log lines of that minute).

Error messages lose every URL and query string at ingest, except the file name of a script or style asset, so a failed
chunk load stays recognisable.

### Traces

Micrometer Observation with the OpenTelemetry bridge (`management.tracing.*`, nothing exported) records spans for
incoming requests, every JDBC statement inside a traced request or job (`SqlObservationListener` on datasource-proxy,
masked SQL only), outbound WebClient calls (Blizzard, TSM, wago.tools), `@Scheduled` methods, background jobs
(`BackgroundWorkLauncher`, span `job`) and `@Observed` service methods (auction and crafting search, item detail,
dashboard rows). `TraceCapture` is an OpenTelemetry `SpanProcessor` that buffers each trace in memory (at most 300
open traces, 150 spans each) and, when its root span ends, keeps it if the request answered with a 5xx, logged a
warning or error, took at least `WAE_ANALYTICS_TRACE_SLOW_MS`, or was sampled (`WAE_ANALYTICS_TRACE_SAMPLE_RATE`); jobs
only when they fail. Kept spans go to `request_trace_span` every 5 seconds under the request's correlation id (a job's
trace id), with only route templates, status, host, masked SQL and job or method names as attributes. The drilldowns
show them as a waterfall above the server log (`GET /api/admin/analytics/traces/{correlationId}` and `spans` in the
minute response). `WAE_TRACING_ENABLED=false` turns tracing off.

## Report

`GET /api/admin/analytics/summary` is the cheap live view for the admin mini monitor
([admin-monitoring.md](admin-monitoring.md#mini-monitor)): live visitors, today's visitors, page views and errors,
and the three busiest pages in the last 5 minutes.

`GET /api/admin/analytics?range=24h|7d|30d|90d` returns everything the page shows in one response, bucketed per hour
(24 h) or per day. Realms are reported per region, game version and slug, with the realm name and its auction house
(connected realm id and every realm on it) joined from the realm tables; items get their name and quality. Percentiles use MariaDB `PERCENTILE_CONT`. Server p95 per route is the worst hour in the range.

## Retention and configuration

`AnalyticsRetentionSchedule` runs daily at 03:20 UTC and two minutes after startup.

| Environment variable                     | Default  | Meaning                                                                  |
| ---------------------------------------- | -------- | ------------------------------------------------------------------------ |
| `WAE_ANALYTICS_ENABLED`                  | `true`   | Accept events and record server load                                     |
| `WAE_ANALYTICS_RETENTION`                | `P395D`  | Keep `analytics_event` rows this long                                    |
| `WAE_ANALYTICS_SERVER_METRICS_RETENTION` | `P90D`   | Keep `server_metrics_minute` and `analytics_route_hourly` rows this long |
| `WAE_ANALYTICS_REQUEST_LOG_RETENTION`    | `P7D`    | Keep `request_log` lines this long                                       |
| `WAE_ANALYTICS_REQUEST_LOG_MAX_ROWS`     | `200000` | Delete the oldest `request_log` lines beyond this many                   |
| `WAE_ANALYTICS_TRACE_RETENTION`          | `P7D`    | Keep `request_trace_span` rows this long                                 |
| `WAE_ANALYTICS_TRACE_MAX_ROWS`           | `300000` | Delete the oldest `request_trace_span` rows beyond this many             |
| `WAE_ANALYTICS_TRACE_SLOW_MS`            | `1000`   | Keep traces of requests at least this slow                               |
| `WAE_ANALYTICS_TRACE_SAMPLE_RATE`        | `0.01`   | Share of other requests whose trace is kept                              |
| `WAE_TRACING_ENABLED`                    | `true`   | Record spans at all                                                      |
| `WAE_ANALYTICS_MAX_EVENTS_PER_MINUTE`    | `120`    | Per visitor hash                                                         |
| `WAE_ANALYTICS_GEOIP_DATABASE`           | empty    | Path to a country `.mmdb` file; empty disables countries                 |

If you change what is collected or how long it is kept, update the privacy page
(`frontend/src/app/features/privacy/privacy.page.ts`) in the same change.
