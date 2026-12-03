# Codebase touch map (wow-auction-engine)

Companion to [topics.json](../../../scripts/github-issues/planning/topics.json). Use when scaffolding is not enough and
you need layering conventions or “where does X usually go?”.

## Standard backend feature flow

New persisted entity or API surface:

Code is organised by **feature package** under `backend/src/main/kotlin/net/jonasmf/auctionengine/<feature>/`
(`auction`, `admin`, `item`, `profession`, `realm`, `profile`, `tsm`, `media`, …).

1. **Migration** — `backend/src/main/resources/db/migration/V{N}__<name>.sql`
2. **Entity / DBO** — `dbo/rds/<domain>/` (JPA) or row models next to the JDBC repository
3. **Repository** — `<feature>/repository/` (`*Repository.kt` for JPA, `*JDBCRepository.kt` / `*Sql.kt` for JDBC)
4. **Service** — `<feature>/<Name>Service.kt` (validation, orchestration)
5. **OpenAPI** — `openapi/paths/` + `openapi/components/`, then `bash scripts/openapi/generate-all.sh`
6. **Controller** — `<feature>/<Name>Controller.kt`, implements the generated `*Api` interface
7. **Tests** — `backend/src/test/kotlin/.../<feature>/*Test.kt` on `MVCIntegrationTest` / `IntegrationTestBase`

Existing patterns to copy:

| Pattern        | Example                                              |
| -------------- | ---------------------------------------------------- |
| Market search  | `auction/AuctionController.kt` / `AuctionSearchService.kt` |
| Item detail    | `AuctionItemDetailService.kt`, `auction/repository/AuctionItemDetail*.kt` |
| Crafting       | `auction/CraftingController.kt` / `CraftingSearchService.kt` |
| Admin-only     | `admin/AdminController.kt`, `admin/AdminControllerAdvice.kt`, `admin/<area>/` |
| Read-heavy SQL | `auction/repository/AuctionSearchRepository.kt`, `CraftingSearchRepository.kt` |
| User-owned data | `profile/` (owner from JWT subject) |
| Blizzard sync  | `integration/blizzard/*`, `realm/ConnectedRealmSchedule.kt`, `profession/ProfessionRecipeSchedule.kt`, `schedules/*` |

## Standard frontend feature flow

1. **Route** — `frontend/src/app/app.routes.ts` (+ guards if needed)
2. **Feature folder** — `features/<name>/` with standalone components
3. **API** — call generated `*ApiService` from `api/generated/`
4. **UI primitives** — reuse `ethereal-ui` components (do not duplicate form controls)
5. **i18n** — `i18n` attributes / `$localize`; extract with `cd frontend && bun run extract-i18n`
6. **Tests** — colocated `*.spec.ts`; Vitest via `ng test`

SSR/BFF auth lives under `frontend/src/server/`.

## Domain → primary entry points

### Auth & users

- Login/profile: `features/login/`, `features/profile/`
- BFF session store: `frontend/src/server/auth/`
- Backend auth: `config/SecurityConfig.kt` (Cognito JWT); `integration/blizzard/AuthService.kt` is Blizzard OAuth, not user auth
- Admin users: `features/admin/user-administration/`, admin OpenAPI paths

### Auction market

- Browser + detail: `features/market-browser/`, `features/auctions/`
- Search API: `auction/AuctionController.kt`, `AuctionSearchService.kt`, `AuctionItemDetailService.kt`
- Stats/history: `auction/stats/`, `auction/repository/*Stats*`, `ItemPrice*Repository.kt`
- Snapshots and cleanup: `auction/snapshot/`, `auction/cleanup/` (see `docs/auction-snapshot-storage.md`)

### Crafting

- Browser: `features/crafting/`
- API: `auction/CraftingController.kt`, `CraftingSearchService.kt`, `auction/repository/Crafting*.kt`
- Recipe sync: `profession/ProfessionRecipeBulkSyncService.kt`, `profession/ProfessionRecipeSchedule.kt`

### Dashboards

- Pages and editor: `features/dashboards/` (own, defaults, public search, rows page, editor with live preview)
- Admin defaults: `features/admin/dashboards/`
- API: `dashboard/` (backend), `openapi/paths/dashboard.yml`
- Schema: `V33__dashboard.sql`; design notes: `docs/dashboards.md`

### Realms

- Realm picker: `features/select-realm/`
- API: `realm/RealmController.kt`, `ConnectedRealmService.kt`, `RealmQueryService.kt`

### Admin

- Status + SQL editor: `features/admin/status/`
- Analytics dashboard: `features/admin/analytics/`; tracking: `core/analytics/`; privacy page: `features/privacy/`;
  backend `analytics/` (`docs/analytics.md`)
- Expansions: `features/admin/expansions/`
- Users: `features/admin/user-administration/`
- Auction houses, items, recipes, talent trees: `features/admin/{auction-house,items,recipes,profession-talent-trees}/`
- Default dashboards: `features/admin/dashboards/` (shares the editor from `features/dashboards/`)
- Backend: `admin/AdminController.kt`, `admin/{auctionhouse,expansion,item,profession,recipe}/`, `admin/UserService.kt`

### Blizzard integration

- API clients: `integration/blizzard/`
- Fixtures: `backend/src/test/resources/blizzard/`, `tools/refresh-fixtures/`

## OpenAPI workflow (required for API changes)

```
edit openapi/
  → bash scripts/openapi/generate-backend.sh   # Kotlin interfaces
  → bash scripts/openapi/generate-frontend.sh  # TypeScript client
  → implement controller methods
  → commit spec + generated output together
```

Or from repo root: `bash scripts/openapi/generate-all.sh`

Never edit `frontend/src/app/api/generated/` by hand.

Entry spec: `openapi/openapi.yml` (split YAML under `paths/` and `components/schemas/`).

## Tests map

| Area                | Location                                              | Notes                |
| ------------------- | ----------------------------------------------------- | -------------------- |
| Backend unit        | `backend/src/test/kotlin/.../<feature>/*Test.kt`      | Algorithms, mappers  |
| Backend integration | `backend/src/test/kotlin/.../<feature>/*ControllerTest.kt` | `MVCIntegrationTest`, MariaDB Testcontainers |
| Frontend unit       | `frontend/src/app/**/*.spec.ts`                       | Vitest via `ng test` |
| ethereal-ui         | `frontend/ethereal-ui/src/**/*.spec.ts`               | Component tests      |

Run:

```bash
cd backend && ./mvnw test
cd frontend && bun run test:ci
```

## Docs map

| Topic         | Path                    |
| ------------- | ----------------------- |
| Agent guide   | `AGENTS.md`             |
| Frontend AGENTS | `frontend/AGENTS.md`  |
| Design tokens | `frontend/Design.md`    |
| Docs index    | `docs/README.md`        |
| ethereal-ui   | `frontend/ethereal-ui/` |
| Infra         | `infra/`                |
| Deploy        | `scripts/deploy/`       |

## Splitting epics

Use `scripts/github-issues/split-feature.mjs`. See
[github-issue-planning/SKILL.md](SKILL.md) and
[github-issues/SKILL.md](../github-issues/SKILL.md).

When implementing new domains, update `scripts/github-issues/planning/topics.json` and
add an audit matcher in `scripts/github-issues/audit/features.json`.
