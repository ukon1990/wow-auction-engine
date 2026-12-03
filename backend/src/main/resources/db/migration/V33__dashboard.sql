-- Saved rule-based dashboards: user dashboards (owner_subject set) and admin-curated defaults (owner_subject NULL).
-- updated_at changes only when the content (title, description, tags, definition) changes, so copies can compare it
-- with parent_synced_at.
CREATE TABLE dashboard (
    id BIGINT NOT NULL AUTO_INCREMENT,
    owner_subject VARCHAR(255) DEFAULT NULL,
    kind VARCHAR(16) NOT NULL,
    title VARCHAR(120) NOT NULL,
    description VARCHAR(1000) DEFAULT NULL,
    tags JSON NOT NULL,
    is_public BOOLEAN NOT NULL DEFAULT FALSE,
    is_hidden BOOLEAN NOT NULL DEFAULT FALSE,
    parent_id BIGINT DEFAULT NULL,
    parent_synced_at TIMESTAMP(3) NULL DEFAULT NULL,
    position INT NOT NULL,
    definition JSON NOT NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_dashboard_owner_position (owner_subject, position),
    KEY idx_dashboard_kind_position (kind, position),
    KEY idx_dashboard_is_public (is_public),
    CONSTRAINT fk_dashboard_parent FOREIGN KEY (parent_id) REFERENCES dashboard (id) ON DELETE SET NULL,
    CONSTRAINT chk_dashboard_owner_kind CHECK ((kind = 'default') = (owner_subject IS NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Published defaults a user removed from their dashboards page.
CREATE TABLE dashboard_hidden_default (
    owner_subject VARCHAR(255) NOT NULL,
    dashboard_id BIGINT NOT NULL,
    PRIMARY KEY (owner_subject, dashboard_id),
    CONSTRAINT fk_dashboard_hidden_default_dashboard FOREIGN KEY (dashboard_id) REFERENCES dashboard (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
