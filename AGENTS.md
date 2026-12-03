# Tradewright: agent guide

Tradewright (short `tw`, named after the Tradewright AH addon; formerly The Ethereal Exchange, repository
`wow-auction-engine`, WAE) collects World of Warcraft auction, realm and profession data from the Blizzard APIs and
shows market prices and crafting costs. Kotlin/Spring Boot backend in `backend/`, Angular SSR frontend in
`frontend/`, OpenAPI contract in `openapi/`. Logo and favicon come from the addon (`frontend/public/`).

Human onboarding (env setup, troubleshooting) lives in [`README.md`](README.md); this file is the short, current
reference for agents. Frontend conventions: [`frontend/AGENTS.md`](frontend/AGENTS.md).

## Product

Feature areas. This list is also the coverage checklist for the manual-testing skills.

- **Realm select** (`/`): pick region and realm; a Retail/MoP Classic/Forever toggle switches game version.
  MoP Classic realms are `/:region/classic-<slug>` (header "MoP Classic · Realm", no Crafting); WoW
  Forever auction houses are `/:region/forever-<ruleset>-<faction>` (header "Forever · Ruleset" plus a faction badge
  whose menu, and the mobile drawer, switch to the same page on the ruleset's Alliance, Horde or Blackwater house; no
  Wowhead tooltips); the picker asks for a faction first and lists one row per ruleset; picker rows omit the version
  prefix; guarded routes below need a selected realm (`realmSelectedGuard`).
- **Dashboards** (`/:region/:realm/dashboards`, first nav item): saved rule-based searches over market or crafting
  rows, run on the selected realm ([`docs/dashboards.md`](docs/dashboards.md)). Defaults (admin-curated) for
  everyone, which signed-in users can hide (and unhide under "Show hidden"); signed-in users build their own (`new`,
  `:id/edit`, live preview), reorder, hide, publish and copy; `public` searches shared ones and published defaults;
  `:id` shows all rows. Anonymous visitors see defaults and public dashboards and get
  sign-in prompts; crafting dashboards say "Doesn't work on MoP Classic" there. Admin is always the last nav item.
- **Auctions / market browser** (`/:region/:realm/auctions`): searchable, filterable item table with query params,
  24h price and quantity changes, filter dropdowns beside the search with active-filter chips, compact cards below
  900 px. Sale rate and sold per day come from TSM where it has the item, else from an estimate over the house's
  own snapshots ([`docs/auction-snapshot-storage.md`](docs/auction-snapshot-storage.md)); crafting and item detail
  too. On Forever houses an "Other factions" column shows the ruleset's other houses and the cross-faction gap, with
  a "Cross-faction" filter (`factionDeal=buy|sell`) and sort (`factionGap`).
- **Item detail** (`/:region/:realm/item/:itemId`, also a modal, or a pane beside the auctions and crafting tables
  from 1680 px): one page with section links. The server picks the
  market (commodity or realm house, `resolvedScope`); price history (hourly, 14, 30 or 90 days), listings, crafting
  (recipe cost, profit chart, best time to sell) when a recipe makes the item, and "Used in" (crafting search with
  `reagentItemId`) when it is a reagent. On Forever houses "Across factions" compares the item's price on all three
  houses of the ruleset (`factionComparison`). Wowhead links and tooltips follow the realm's game version.
- **Crafting** (`/:region/:realm/crafting`): recipe costs and profit from current prices, most profitable first;
  same filter layout and cards as the auctions. Hidden for MoP Classic
  (`craftingAvailableGuard`): Blizzard has no Classic profession data.
- **Login** (`/login`): sign-in, sign-up, confirm, forgot/reset and change password through the SSR server's
  `/auth/*` routes (Cognito).
- **Profile** (`/profile`, `/profile/professions`): signed-in users; professions page has a pending-changes guard.
- **Privacy** (`/privacy`): public notice for the cookieless analytics and the essential cookies; linked from realm
  select.
- **Admin** (`/admin/{status,analytics,users,auction-houses,expansions,items,recipes,profession-talent-trees,dashboards}`):
  `admin` Cognito group only (`userHasRoleGuard`); includes the SQL/status console. Dashboards curates the default
  dashboards (order, publish, edit in the shared editor with a "Test on" realm picker, delete). Items, recipes and auction houses have a
  game-version selector (`gameVersion` query param, default from the selected realm). Expansion ranges apply to retail
  and to MoP Classic items up to Mists of Pandaria.
  The status page also shows server-side performance history (charts, warnings, per-route and per-SQL statistics),
  database storage and counters, and an optional floating mini monitor on every page
  ([`docs/admin-monitoring.md`](docs/admin-monitoring.md)). The analytics page shows cookieless, anonymous usage
  (visitors, pages, features, game versions, realms, countries, Web Vitals, round trips, errors) and persisted
  per-minute server load; both can feed the mini monitor ([`docs/analytics.md`](docs/analytics.md)).
- **Background sync** (no UI): scheduled Blizzard and TSM syncs, auction snapshots, stats and cleanup
  (`schedules/`, `auction/`), health at `GET /api/health`. Seeds the preset default dashboards on start when none
  exist (`app.dashboards.seed-presets`). WoW Forever and MoP Classic houses update in their own
  loops; item catalogues sync once per game version, profession/recipe catalogues for retail and Forever
  ([`docs/wow-forever-api.md`](docs/wow-forever-api.md), [`docs/wow-classic-api.md`](docs/wow-classic-api.md)).

## Runnable pieces

| Service | Dir | Dev command | Port |
| --- | --- | --- | --- |
| MariaDB + Floci (DynamoDB/S3) | repo root | `docker compose -f docker-compose-db.yml up -d` | MariaDB `59000` (root/root, db `dbo`), Floci `4566` |
| Backend | `backend/` | `bun run start:backend` (`./mvnw spring-boot:run`), env from `backend/.env.local` | `http://localhost:8080/api`, health `/api/health` |
| Frontend (SSR dev) | `frontend/` | `bun run start:frontend` (`ng serve`) | `http://localhost:4200/en` |
| Storybook (`ethereal-ui`) | `frontend/` | `bun run start:storybook` | `6006` |

- The frontend dev server runs `frontend/src/server.ts`, which proxies `/api` to `BACKEND_ORIGIN`
  (default `http://localhost:8080`) and hosts the auth BFF under `/auth`.
- Other locales: `cd frontend && bunx ng serve -c de` (served under `/de`); locales `de es fr it ko pt ru zh`.
- Production SSR server listens on `PORT` (default `4000`). `TRUST_PROXY_HOPS` (default `1`) is the number of
  proxies in front of it (ALB or ingress; `0` when clients connect directly); it sets the client address sent to the
  backend as `X-Forwarded-For`, which per-client rate limits rely on.
- Sign-in locally needs `WAE_COGNITO_CLIENT_ID`, `WAE_COGNITO_HOSTED_UI_BASE_URL` and `WAE_AUTH_SESSION_SECRET` in
  the **frontend** process environment; without them `/auth/login` answers `503 auth_not_configured`. The backend
  validates JWTs only when `WAE_COGNITO_ISSUER_URI` is set; admin user management needs `WAE_COGNITO_USER_POOL_ID`.
  There are no seed users or dev auth bypass.
- `AUCTION_ENGINE_DB_POOL_SIZE` (backend, default 30): Hikari connection pool size; pool size × backend instances
  must stay below MariaDB's `max_connections`. `AUCTION_ENGINE_DB_LEAK_DETECTION_MS` (default 30000, 0 off) logs
  the stack trace of code holding a connection longer than that.
- Analytics (`docs/analytics.md`): `WAE_ANALYTICS_ENABLED`, `WAE_ANALYTICS_RETENTION`,
  `WAE_ANALYTICS_SERVER_METRICS_RETENTION`, `WAE_ANALYTICS_MAX_EVENTS_PER_MINUTE` and the optional country database
  `WAE_ANALYTICS_GEOIP_DATABASE` (backend).
- Pages need synced data: the first Blizzard sync starts about 30 s after backend start and needs
  `BLIZZARD_CLIENT_ID`/`BLIZZARD_CLIENT_SECRET`.

### Branch databases (local only)

Non-`master` branches use their own MariaDB schema `branch_<name>`, cloned from `dbo`
(`backend/.../config/BranchDatabaseConfig.kt`). Reset with `bun run db:branch:reset` (`:dry-run` to preview);
drop schemas of deleted branches with `bun run db:branch:prune`. Parallel worktrees therefore never share data.

## Toolchain

- Java 25 (Temurin, pinned in `backend/.sdkmanrc`), Kotlin 2.4, Spring Boot 4.1, Maven wrapper (`backend/mvnw`),
  MariaDB, Floci, Testcontainers (Docker required for backend tests).
- Bun 1.3 (root and `frontend/`), Angular 21 SSR, Angular Material + CDK, TanStack angular-table, Highcharts,
  Storybook, Vitest (through `@ethereal/angular-unit-test-alias`), ESLint with local rules, Prettier.
- Backend quality:
  - Full gate: `cd backend && ./mvnw -B -ntp verify` (tests, ktlint check, JaCoCo).
  - Format: `bun run format:backend` (`./mvnw ktlint:format`).
  - Lint: `bun run lint:backend` (file-size limits, detekt rule tests, detekt). One file:
    `./mvnw -B -ntp antrun:run@detekt -Ddetekt.input=<file>`.
  - Limits: complexity 15 (detekt), files 600 lines in `src/main`, 1000 in `src/test`
    (`tools/check-kotlin-file-size.mjs`).
- Frontend quality (`cd frontend && bun run …`): `lint`, `format:check`, `test:ci`, `build`, `i18n:check`.
  Root `bun run lint:check` runs frontend and backend lint; `bun run format` formats both.
- OpenAPI: edit split YAML in `openapi/` (`openapi.yml`, `paths/`, `components/`).
  `bash scripts/openapi/generate-all.sh` bundles and regenerates the backend interfaces and the frontend client
  (`frontend/src/app/api/generated/`, gitignored; `cd frontend && bun run generate:api`). The Maven build
  regenerates the server side on `generate-sources`.
- Test fixtures from Blizzard: `bun run refresh:fixtures` (see README "Profession/Recipe Test Fixtures").
- Optional git hooks: `git config core.hooksPath .githooks` (ktlint, detekt, Prettier, ESLint on staged files).

## Backend

`backend/src/main/kotlin/net/jonasmf/auctionengine/`, feature packages (`analytics`, `auction`, `admin`, `dashboard`, `item`, `profession`,
`realm`, `profile`, `tsm`, `media`, `locale`, `health`) plus cross-cutting `config`, `integration` (Blizzard, TSM),
`schedules`, `repository` (JDBC helpers), `dbo`, `domain`, `interceptor`.

- **Spec-first OpenAPI:** no controller route without a spec entry; implement the generated interfaces.
- **Persistence:** MariaDB through JPA (`ddl-auto=validate`) and `JdbcTemplate`/`JdbcClient` for bulk and
  query-heavy paths; DynamoDB and S3 for snapshot storage (`docs/auction-snapshot-storage.md`).
- **Flyway** is the only schema authority: `backend/src/main/resources/db/migration/`, forward-only, never edit an
  applied migration. Migrations must keep the previous app version working during rollout.
  CI guardrail: `scripts/ci/check-flyway-guardrails.sh`. Reset runbook: `docs/flyway-reset-bootstrap-runbook.md`.
- **Security:** stateless Cognito JWT resource server; `cognito:groups` become authorities. `/admin/**` and
  `/profile/**` need authentication; admin endpoints also `@PreAuthorize("hasAuthority('admin')")`. Everything
  else is public read-only data. Config: `config/SecurityConfig.kt`.
- **Errors:** `ProblemDetail` (`application/problem+json`); admin controllers via `admin/AdminControllerAdvice.kt`,
  dashboards via `dashboard/DashboardControllerAdvice.kt`.
- **Logging:** `interceptor/RequestCorrelationFilter.kt` puts `correlationId` and `clientSessionId` in MDC. Never
  log tokens, secrets or full Blizzard responses.
- **Scheduled jobs** run in the default profile and are disabled in the `test` profile.

## Frontend

See [`frontend/AGENTS.md`](frontend/AGENTS.md) (Angular rules, a11y, testing),
[`frontend/Design.md`](frontend/Design.md) (Ethereal Arcana design tokens) and
[`.agents/skills/github-issue-work/ui-catalog.md`](.agents/skills/github-issue-work/ui-catalog.md) (shared
`ethereal-ui` components). Contract calls go through the generated client only. User-facing strings use Angular
i18n and are checked with `bun run i18n:check` (see `.agents/skills/frontend-i18n/SKILL.md`).

## Git / PRs

- Default and production branch: **`master`**. Pushing to `master` runs CI and then the production deploy.
- Feature branches `<type>/<issue-number>-<slug>` from `origin/master`.
- Conventional Commits with a scope, for example `feat(crafting): show profit per craft`.
- PRs target `master` and follow `.github/pull_request_template.md`, including a `## Development` section with one
  `Closes #N` per issue. Commit, push and open PRs only when the user asks.
- When asked to rebase onto a named branch, run the rebase directly and resolve conflicts.

## Keeping docs current

Update **this file** in the same PR when you add or change a runnable service, port, root or frontend
`package.json` script, environment variable, toolchain version, skill under `.agents/skills/`, reviewer under
`.cursor/agents/`, or product feature area (add it to **Product**).

When a user-facing flow changes, update the manual-testing skills (`gui-dogfood-test`, `multiuser-ui-test`) in the
same PR and bump their "Last verified" line. Keep `docs/` (index in [`docs/README.md`](docs/README.md)),
`frontend/Design.md` and `infra/README.md` in step. The **docs** reviewer (`wae-review-docs`) flags misses.

## GitHub issue tooling

Issues live on GitHub; skills use `gh` and the helpers in `scripts/github-issues/`:

- `node scripts/github-issues/view-issue.mjs <number>`: issue, parent and sub-issues as one brief.
- `node scripts/github-issues/scaffold-issue.mjs` / `split-feature.mjs`: create epics, features and tasks
  (always `--dry-run` first, confirm with the user).
- `node scripts/github-issues/audit.mjs [--close]`: probe-based check of open features
  (`scripts/github-issues/audit/features.json`).
- Topics, labels and split templates: `scripts/github-issues/planning/`.

Never create, edit or close issues without the user's confirmation.

## Deploy

Production runs on small regional EC2 instances with Docker; CI classifies changes and deploys from `master`
(`.github/workflows/deploy-production.yml`, details in [`infra/README.md`](infra/README.md)). Agents do not deploy,
run infra syncs or touch production unless the user asks.

## Skills

See `.agents/skills/`:

- Issues: `github-issues` (start here), `github-issue-planning`, `github-issue-work` (+ `ui-catalog.md`, `focus/`),
  `github-issue-triage`
- Backend: `kotlin-best-practices`, `spring-boot-testing`
- Frontend: `frontend-i18n`
- Review: `review-local`, `review-bugbot-fallback`, `review-security-fallback`
- Manual testing: `gui-dogfood-test` (one agent drives the app in the browser and logs friction),
  `multiuser-ui-test` (one subagent per role: anonymous, user, admin). Reports go to `docs/manual-tests/`.

Reviewer agents in `.cursor/agents/`: `wae-review-bugbot`, `-security`, `-maintainability`, `-i18n`, `-docs`.
Parallel worktree workers get [`docs/agents/worker-brief.md`](docs/agents/worker-brief.md).

## Testing notes

- Backend tests (`cd backend && ./mvnw test`, one class: `./mvnw test -Dtest=ClassName`) use the `test` profile,
  Testcontainers MariaDB and Floci. Docker must be running.
- Base classes in `backend/src/test/kotlin/net/jonasmf/auctionengine/config/`: `IntegrationTestBase` (Spring
  context, DB reset via `TestDataCleaner`), `MVCIntegrationTest` (MockMvc with real `SecurityConfig`;
  `mvcGet/mvcPost/...` take an `Actor`: `user`, `admin` or `null` for anonymous), `FlociIntegrationTestBase`,
  `S3IntegrationTestBase`. Blizzard responses are fixtures under `backend/src/test/resources/blizzard/`.
- Every new endpoint gets controller-level tests for anonymous, user and admin where access differs. See
  `.agents/skills/spring-boot-testing/SKILL.md`.
- Frontend: `cd frontend && bun run test:ci` (runs `generate:api` first). The generated client must exist before
  `ng test` or `ng serve`. Details: [`frontend/docs/testing.md`](frontend/docs/testing.md).
- Never run several backend or frontend test suites at the same time from parallel agents; run them centrally.
- Before a PR: `bun run lint:check`, `cd backend && ./mvnw -B -ntp verify`, `cd frontend && bun run test:ci`,
  `bun run build` and `bun run i18n:check` (when UI strings changed).
- Test strategy: [`docs/architecture/testing.md`](docs/architecture/testing.md); manual testing:
  [`docs/manual-tests/README.md`](docs/manual-tests/README.md).
