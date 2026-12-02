-- Saved rule-based dashboards: user dashboards (owner_subject set) and admin-curated defaults (owner_subject NULL).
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
    parent_synced_at TIMESTAMP NULL DEFAULT NULL,
    position INT NOT NULL,
    definition JSON NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_dashboard_owner_position (owner_subject, position),
    KEY idx_dashboard_kind_position (kind, position),
    KEY idx_dashboard_is_public (is_public),
    CONSTRAINT fk_dashboard_parent FOREIGN KEY (parent_id) REFERENCES dashboard (id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
