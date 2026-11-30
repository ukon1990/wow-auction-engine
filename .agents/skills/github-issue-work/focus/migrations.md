# Migrations & data access

Pass to **backend workers** and **maintainability reviewer** when schema or SQL changes.

Location: `backend/src/main/resources/db/migration/V{N}__<description>.sql`

## Flyway rules

- One logical change per file; forward-only; never edit a migration that has reached `master`
- Pushing to `master` deploys to production: a migration must work while the previous app version is still running (add nullable or defaulted columns first, drop later in a separate change)
- Hibernate runs `ddl-auto=validate`: JPA entity changes need a matching migration in the same change
- MariaDB syntax; check `scripts/ci/check-flyway-guardrails.sh` and `docs/flyway-reset-bootstrap-runbook.md`
- Large tables (auctions, stats, snapshots): avoid table-rewriting `ALTER`s in hot paths; prefer additive changes and batched backfills
- Backfill existing rows before `NOT NULL` without default
- Add **indexes** for new filter/join/sort columns used in repositories
- **Unique constraints** where the app assumes uniqueness (item id per locale, realm per region, one stats row per item and hour, etc.)
- Gold amounts as `BIGINT` copper; timestamps in UTC
- Do not rely on app startup to repair schema

## Query & API shape

- No unbounded list queries — paginate in SQL and OpenAPI ([openapi.md](openapi.md))
- Avoid N+1: batch fetches or joins in repository layer
- Match read/write split patterns in [touch-map.md](../../github-issue-planning/touch-map.md)

## Reviewer checks

- [ ] Migration file present for every schema change
- [ ] Indexes for new query patterns (grep repository SQL)
- [ ] Safe rollout for existing data and for the previous app version (defaults, backfill, nullable transition)
- [ ] List endpoints bounded (max page size, cursor/offset)
- [ ] Layering: controller → service → repository (no controller → repository)
