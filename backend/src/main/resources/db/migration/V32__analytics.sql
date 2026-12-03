-- Cookieless, anonymous analytics (docs/analytics.md). No IP address, user agent or user id is stored:
-- visitor_hash is a daily-salted hash whose salt lives only in memory, so it cannot be linked across days. It is null,
-- like every device field, for browsers that send Global Privacy Control.
CREATE TABLE analytics_event
(
    id            BIGINT AUTO_INCREMENT PRIMARY KEY,
    occurred_at   DATETIME(3)  NOT NULL,
    visitor_hash  BINARY(8)    NULL,
    type          VARCHAR(16)  NOT NULL,
    name          VARCHAR(160) NOT NULL,
    route         VARCHAR(120) NULL,
    value         DOUBLE       NULL,
    entity_id     BIGINT       NULL,
    role          VARCHAR(16)  NOT NULL,
    device        VARCHAR(16)  NULL,
    browser       VARCHAR(16)  NULL,
    os            VARCHAR(16)  NULL,
    screen        VARCHAR(4)   NULL,
    connection    VARCHAR(16)  NULL,
    locale        VARCHAR(8)   NULL,
    country       CHAR(2)      NULL,
    wow_region    VARCHAR(8)   NULL,
    realm         VARCHAR(64)  NULL,
    game_version  VARCHAR(16)  NULL,
    referrer_host VARCHAR(255) NULL,
    -- Error events only: the failed request's correlation id, to find it in the server logs.
    correlation_id CHAR(36)     NULL,
    INDEX idx_analytics_event_occurred_at (occurred_at),
    INDEX idx_analytics_event_type_occurred_at (type, occurred_at)
);

-- Server latency per route, one row per hour (drained from memory, so a restart loses the current hour).
CREATE TABLE analytics_route_hourly
(
    hour     DATETIME     NOT NULL,
    method   VARCHAR(8)   NOT NULL,
    route    VARCHAR(255) NOT NULL,
    requests BIGINT       NOT NULL,
    errors   BIGINT       NOT NULL,
    p50_ms   BIGINT       NOT NULL,
    p95_ms   BIGINT       NOT NULL,
    max_ms   BIGINT       NOT NULL,
    PRIMARY KEY (hour, method, route)
);

-- Server load per minute, rolled up from the in-memory 5-second performance samples.
CREATE TABLE server_metrics_minute
(
    minute                 DATETIME     NOT NULL PRIMARY KEY,
    samples                INT          NOT NULL,
    cpu_avg_percent        DOUBLE       NULL,
    cpu_max_percent        DOUBLE       NULL,
    heap_used_mb           BIGINT       NOT NULL,
    heap_max_mb            BIGINT       NOT NULL,
    gc_ms                  BIGINT       NOT NULL,
    threads_max            BIGINT       NOT NULL,
    pool_active_max        BIGINT       NOT NULL,
    pool_max               BIGINT       NOT NULL,
    pool_pending_max       BIGINT       NOT NULL,
    requests               BIGINT       NOT NULL,
    server_errors          BIGINT       NOT NULL,
    request_p95_ms         BIGINT       NOT NULL,
    query_p95_ms           BIGINT       NOT NULL,
    db_threads_running_max BIGINT       NULL,
    db_qps_avg             DOUBLE       NULL,
    jobs                   VARCHAR(255) NULL
);
