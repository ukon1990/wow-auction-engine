-- Log lines of requests that logged a warning or error or ended in a 5xx, keyed by correlation id, so the admin
-- analytics page can show what happened behind a failed API call. Kept for days only (app.analytics.request-log-*)
-- and capped in rows by the analytics retention job. New table only, so the previous app version keeps working.
CREATE TABLE request_log (
    id BIGINT NOT NULL AUTO_INCREMENT,
    correlation_id CHAR(36) NOT NULL,
    logged_at DATETIME(3) NOT NULL,
    level VARCHAR(5) NOT NULL,
    logger VARCHAR(255) NOT NULL,
    message TEXT NOT NULL,
    PRIMARY KEY (id),
    KEY idx_request_log_correlation (correlation_id),
    KEY idx_request_log_logged_at (logged_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
