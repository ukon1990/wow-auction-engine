-- One row per background job run (BackgroundWorkLauncher): when it started and finished, how it ended and how many
-- rows it changed. Startup catch-up runs only jobs without a recent successful run. Kept 14 days.
CREATE TABLE sync_job_run
(
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    job_name    VARCHAR(255) NOT NULL,
    instance    VARCHAR(255) NOT NULL,
    started_at  DATETIME(3)  NOT NULL,
    finished_at DATETIME(3)  NULL,
    status      VARCHAR(16)  NOT NULL,
    changes     INT          NULL,
    error       VARCHAR(1000) NULL,
    INDEX idx_sync_job_run_job_started (job_name, started_at),
    INDEX idx_sync_job_run_started (started_at)
);

-- Outcome of Blizzard API calls per minute, region and API area; the public Blizzard status is read from it. Kept 30 days.
CREATE TABLE blizzard_api_status_minute
(
    minute        DATETIME    NOT NULL,
    region        VARCHAR(16) NOT NULL,
    area          VARCHAR(64) NOT NULL,
    ok            INT         NOT NULL,
    client_errors INT         NOT NULL,
    server_errors INT         NOT NULL,
    rate_limited  INT         NOT NULL,
    max_ms        INT         NOT NULL,
    PRIMARY KEY (minute, region, area)
);
