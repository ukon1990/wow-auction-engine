-- Trace spans (HTTP request, SQL, outbound calls, service methods, jobs) of requests that failed, logged a warning or
-- error, were slow or were sampled, keyed by correlation id (the trace id for jobs). Kept for days only
-- (app.analytics.trace-*) and capped in rows by the analytics retention job. New table only, so the previous app
-- version keeps working.
CREATE TABLE request_trace_span (
    id BIGINT NOT NULL AUTO_INCREMENT,
    correlation_id VARCHAR(36) NOT NULL,
    trace_id CHAR(32) NOT NULL,
    span_id CHAR(16) NOT NULL,
    parent_id CHAR(16) NULL,
    name VARCHAR(255) NOT NULL,
    started_at DATETIME(6) NOT NULL,
    duration_us BIGINT NOT NULL,
    attributes VARCHAR(1000) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_request_trace_span_correlation (correlation_id),
    KEY idx_request_trace_span_started_at (started_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
