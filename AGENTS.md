# Tradewright: agent guide

Tradewright (short `tw`, named after the Tradewright AH addon; formerly The Ethereal Exchange, repository
`wow-auction-engine`, WAE) collects World of Warcraft auction, realm and profession data from the Blizzard APIs and
shows market prices and crafting costs. Kotlin/Spring Boot backend in `backend/`, Angular SSR frontend in
`frontend/`, OpenAPI contract in `openapi/`. Logo and favicon come from the addon (`frontend/public/`).

Human onboarding (env setup, troubleshooting) lives in [`README.md`](README.md); this file is the short, current
reference for agents. Frontend conventions: [`frontend/AGENTS.md`](frontend/AGENTS.md).

## Product

Feature areas. This list is also the coverage checklist for the manual-testing skills.

- **Realm select** (`/realms`): pick region and realm; a Retail/MoP Classic/Forever toggle switches game version.
  `/` opens the last realm's dashboards in the browser (`lastRealmRedirectGuard`; blank on the server), else
  `/realms`. Up to 8 recent realms (`wae.recentRealms`, any game version), then up to 16 realms of the player's characters
  from addon data (`wae.characterRealms`: after a website upload, and in the desktop app at start and every sync
  check) except ones the player removed (`wae.dismissedRealms`), show as removable cards above the picker
  ("Welcome back, traveler", "Clear list"); the header realm name is a menu of them (the mobile drawer has a
  collapsed realm row) with "Choose another realm…"; switching keeps the section and drops query params (Crafting
  and World fall back to Auctions on MoP Classic).
  MoP Classic realms are `/:region/classic-<slug>` (header "MoP Classic · Realm", no Crafting); old MoP realms
  Blizzard still lists but whose house had no update of 50+ auctions in two days are left out of the picker and show
  an "almost no auctions" note when opened by URL; WoW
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
  900 px (the page scrolls, "Load more" ends the list, filters open as a bottom sheet). Sale rate and sold per day
  come from TSM where it has the item, else from an estimate over the house's
  own snapshots ([`docs/auction-snapshot-storage.md`](docs/auction-snapshot-storage.md)); crafting and item detail
  too. On Forever houses an "Other factions" column shows the ruleset's other houses and the cross-faction gap, with
  a "Cross-faction" filter (`factionDeal=buy|sell`) and sort (`factionGap`). Retail and Forever rows carry the destroy
  value (disenchant, mill, prospect) and its margin over the listing, with a `destroy=destroyable|profitable` filter
  and `destroyMargin` sort ([`docs/destroy-value.md`](docs/destroy-value.md)).
- **Item detail** (`/:region/:realm/item/:itemId`, also a modal, or a pane beside the auctions and crafting tables
  from 1680 px): one page with section links. The server picks the
  market (commodity or realm house, `resolvedScope`); price history (hourly, 14, 30 or 90 days), listings, crafting
  (recipe cost, profit chart, best time to sell) when a recipe makes the item, and "Used in" (crafting search with
  `reagentItemId`) when it is a reagent. On Forever houses "Across factions" compares the item's price on all three
  houses of the ruleset (`factionComparison`). Retail and Forever also show contributed sources and a minimap-based
  map ("Where to get it") and a "Destroy" section (`GET /items/{itemId}/destroy`: yields per source, the signed-in
  player's own first). Wowhead links and tooltips follow the realm's game version.
- **Crafting** (`/:region/:realm/crafting`): recipe costs and profit from current prices (AH, else players' recent
  scans, else contributed vendor prices; a cheaper vendor price wins; an AH price is capped at 3× the item's usual
  price when only absurd listings are left, and so is the crafted item's price), minus the expected auction deposit
  loss (players' median deposit × (1 − sale rate) ÷ sale rate, the row's sale rate, 0.5 without one; the addon's
  rule, [`docs/game-maps.md`](docs/game-maps.md#auction-deposits-in-crafting-profit)), most profitable first;
  same filter layout and cards as the auctions, including the destroy value and "destroy profit" (value − material
  cost). Hidden for MoP Classic
  (`craftingAvailableGuard`): Blizzard has no Classic profession data.
- **World** (`/:region/:realm/world`, Retail and Forever; hidden for MoP Classic like Crafting): zones with players'
  contributed places (cities, caves, floors and dungeons nested), a keyboard combobox search over NPCs, objects,
  zones, items and dungeons (an item, `?item=`, narrows pins and list to the places that drop or sell it), one flat
  pan-and-zoom map of every world (continent minimap tiles over the world map art, count bubbles far out, pins and
  dungeon entrances close up, NPC pins as round portraits where Blizzard has one, NPCs only sighted (addon
  `seenPlaces`) as lighter dashed "Seen near here" pins, kind filters; pin tooltips and cards show NPC facts (title, level, classification,
  type, reactions to both factions), worth per kill with its coin/vendor/auction split and kills, players and most
  seen at once; the zone under the view's centre is the current one, `?zone=`; clicking a pin highlights that NPC's or object's other spawns and outlines close groups ("spawn areas"), with its card beside the pin outside the map), dungeons
  and caves as their own map with floor buttons and "Back to <zone>", and a place list led by worth per kill/loot
  (AH / Vendor / Coin tags), sortable by value. A "Dungeons" tab beside "Places" and "Farming routes"
  (`?list=dungeons`, also opened from a link under the intro) lists the dungeons players ran with runs, players, mobs
  and value per run, searchable and sortable; dungeon pages (`world/dungeon/:instanceId`, also from the search) show
  its mobs and combined drops per run. NPC and object pages
  (`world/npc/:id`, `world/object/:id`) show drops per way of looting with server-computed value per kill/loot on the
  selected house, wares, training, the dungeons an NPC was seen in and a small "Where" map. Contribute notes link the addon on CurseForge. A
  "Your professions" picker (World page and NPC/object pages; Skinning, Herbalism, Mining, Enchanting, Pickpocket)
  adds what they bring to each kill: places and pages show worth with your professions ("Base …" plus "+ Skinning
  …", "+ Disenchant …"), and "Best value" sorts by it. The choice is saved to the account when signed in (one for
  all game versions; without one, the professions of the latest addon upload, else of the profile) or kept in this
  browser when anonymous ([`docs/game-maps.md`](docs/game-maps.md#world-value)). A "Farming routes" tab beside the
  place list ranks one route per map for gold or the `?item=` item (rating, per hour, lap time, stops, patch chip),
  with an optional character level kept in this browser; picking one (`?route=<mapId>`) flies the map to its loop,
  drawn as a closed line with numbered stops whose cards link the NPCs and objects
  ([`docs/game-maps.md`](docs/game-maps.md#farming-routes)).
- **Login** (`/login`): sign-in, sign-up, confirm, forgot/reset and change password through the SSR server's
  `/auth/*` routes (Cognito).
- **Profile** (`/profile`, `/profile/professions`): signed-in users; professions page has a pending-changes guard;
  "Your data" deletes all personal addon data (see Addon data).
- **Addon data** (`/profile/addon-data`): signed-in users upload their Tradewright SavedVariables folder; the browser
  parses it in a web worker (`utilities/process/tradewright-upload.ts`) and sends normalized JSON to
  `/profile/addon-imports`. Each upload has a private part (only the owner sees it) and an opt-in anonymous
  contribution (it also sends dungeon runs and names, and NPC sightings, `seenPlaces`); Forever characters need a ruleset per realm (asked only when the files lack or disagree on it), and
  Forever scans go to the auction house in their key (AuctionDB format 5) or a chosen one. Imports are kept per game version. Tabs
  `/profile/addon-data/{inventory,sales,profit}` (Retail/Forever via `gameVersion` query param) show holdings valued
  at current prices, the sales ledger and income/profit; item detail shows a private "Your stock and sales" block.
  Contributions carry the game build of each epoch; community statistics (drop rates, value per kill, salvage yields,
  sale rates) prefer the current patch and say which patches they use (`dataBuild`, shown as a patch chip by `shared/data-build`), and "players" counts accounts,
  not addon installs ([`docs/game-maps.md`](docs/game-maps.md)).
  The contribution also carries the auction deposit per unit per item (`itemDepositPerUnit`, `contrib_item_deposit`)
  for crafting profit. The salvage log (disenchants, mills, prospects) is stored privately too: it feeds the owner's destroy values and
  the item summary's `salvage` history. Deleting an import removes only its private data; contributions are never
  withdrawn by users (only an admin block removes them). Profile's "Your data" section has "Delete all my personal
  data" (`DELETE /profile/addon-data`, confirm dialog): every game version's characters, holdings, ledger, income,
  salvage log, import history and addon settings go, and the kept contributions get a random owner, unlinked from
  the account. `GET /profile/addon-data/export?gameVersion=` gives the caller's own private data back in the upload's
  shapes (characters plus the personal section, 6 per account and minute, `wae.addon.exports-per-minute`) for the
  desktop app's restore ([`docs/desktop-app.md`](docs/desktop-app.md)).
- **Desktop app** (`desktop/`, [`docs/desktop-app.md`](docs/desktop-app.md)): Kotlin/Compose Desktop shell showing the
  live site in an embedded Chromium (KCEF) for Windows, macOS and Linux. The player picks the WoW folder (Retail and
  Forever installs are found, Classic listed as unsupported); the app installs and updates the whole addon suite from
  a signed manifest on S3 (`releases/addons/`), keeps the data addon `Tradewright_Data` filled with the per-house
  market files and the community file the backend exports (`addon-data/v1/`), watches SavedVariables and updates
  itself (signed `releases/desktop/` manifest). Signing in is required and happens once, on the site
  inside the app: signed out, every page but sign-in and privacy goes to `/login`, and the app only updates itself. Inside the app the
  site header gets an **App | Website** switch (disabled while signed out; Ctrl+1/Ctrl+2) and a sync chip; Website
  returns to the last site page. The App view (`/app`, `desktopAppGuard`, otherwise redirects to `/`) has a side
  menu: Overview (status cards, installs, recent activity), Sync (two-way sync of the player's addon data, on by
  default, with a conflict dialog "Choose which data to keep" shown on any page; contribute anonymously, opt-in),
  Market data (houses per install, from the characters plus added realms), Addons (install/update; automatic while
  the game is closed), Settings (account and computer name, sync, WoW folder, start with the computer, tray,
  notifications, language, restore, delete all personal data), and a first-run setup (`/app/setup`: WoW folder,
  addons, synced account). Restore uses `GET /profile/addon-data/export` → `Data_Personal.lua`, merged at the next
  login; in the app, deleting all personal data also empties that file.
- **Privacy** (`/privacy`): public notice for the cookieless analytics and the essential cookies; linked from realm
  select.
- **Admin** (`/admin/{status,analytics,users,auction-houses,expansions,items,recipes,profession-talent-trees,dashboards,addon-contributors}`):
  `admin` Cognito group only (`userHasRoleGuard`); includes the SQL/status console. Dashboards curates the default
  dashboards (order, publish, edit in the shared editor with a "Test on" realm picker, delete). Contributors lists addon contributors with block and remove. Recipes has a Proposals view of contributed recipes that differ from the catalogue (apply as override or dismiss). Items, recipes and auction houses have a
  game-version selector (`gameVersion` query param, default from the selected realm). Items has two tabs: Items
  (overrides) and Discovery (`?tab=discovery`, own game-version toggle): live progress of the item discovery run on
  this server, whatever started it (checking, downloaded x of y, failed), the last finished run, ids found per source,
  the items Blizzard did not return with Retry per item and "Retry all N given up", and "Run discovery now" (all game versions; at most 5 000 downloads per version and run, ids only players contributed last). Expansion ranges apply to retail
  and to MoP Classic items up to Mists of Pandaria.
  The status page also shows server-side performance history (charts, warnings, per-route and per-SQL statistics),
  database storage and counters, a Background tab (sync jobs: latest run per background job and one job's history
  from `sync_job_run`, with the Blizzard API status per region; map picture builds with resume and full rebuild, failed
  Blizzard media fetches with retry, on-demand S3 storage per prefix), and an optional floating mini monitor on every page
  ([`docs/admin-monitoring.md`](docs/admin-monitoring.md)). The analytics page shows cookieless, anonymous usage
  (visitors, pages, features, game versions, realms, countries, Web Vitals, round trips, errors) and persisted
  per-minute server load, in searchable, sortable tables; errors and slow minutes open a drilldown with a trace waterfall
  (`request_trace_span`) and the server log lines of failed requests (`request_log`); both can feed the mini monitor ([`docs/analytics.md`](docs/analytics.md)).
- **Background sync** (no UI): scheduled Blizzard and TSM syncs, auction snapshots, stats and cleanup (auction updates
  on their own 3-thread lane, all other jobs one at a time, stats before maintenance: `schedules/BackgroundWorkLauncher.kt`), a nightly
  refresh of community sale rates and salvage yields from contributed Tradewright data (`contrib_sale_stat`,
  `contrib_salvage_stat`), an hourly item discovery per game version that fetches item data (its own Blizzard
  namespace; a Forever 404 asks Classic Era, `static-classic1x`, which has the vanilla items Forever's namespace lacks) for ids seen in that version's auctions of today and yesterday, recipes and addon contributions (loot,
  vendors, salvage, contributed recipes, deposits, scans; `item/ItemSyncService.kt`; admin Items → Discovery shows
  and starts it)
  (`schedules/`, `auction/`), health at `GET /api/health`. Every run is recorded in `sync_job_run` (start, finish,
  status, rows changed, error; 14 days). After a restart the startup runs of connected realms, items, TSM, media,
  professions, cleanups and analytics retention start only when the job has no successful run within its interval
  and no attempt in the last 15 minutes (so a job that crashes the server cannot loop; admins start any job with
  "Run now", `POST /api/admin/background/sync-jobs/{job}/run`) (`app.scheduling.startup-catch-up`, `WAE_STARTUP_CATCH_UP`, default true; false skips them all). Blizzard API
  calls are counted per minute, region and area (`blizzard_api_status_minute`, 30 days); `GET /api/status/blizzard`
  derives OK/DEGRADED/DOWN per region from the auction endpoints over the last 10 minutes (admins see every API area,
  `GET /api/admin/background/blizzard-api`), and the site header shows a dismissible notice when the selected realm's
  region is not OK. After each Retail or Forever house update public gzip
  Lua files of its market and 30-day price history (the rollup days only when the rollup moved on, the days since
  as a small `recent` file; `addon-data/v1/…` on S3, plus a per-region `index.json` with
  update times the desktop app polls) are written for the `Tradewright_Data` addon, and nightly one
  community file per game version from the contributed sightings
  ([`docs/addon-data-export.md`](docs/addon-data-export.md)). Seeds the preset default dashboards on start when none
  exist (`app.dashboards.seed-presets`). WoW Forever and MoP Classic houses update in their own
  loops; item catalogues sync once per game version, profession/recipe catalogues for retail and Forever
  ([`docs/wow-forever-api.md`](docs/wow-forever-api.md), [`docs/wow-classic-api.md`](docs/wow-classic-api.md)).
  The hourly media backfill also copies NPC portraits (Blizzard creature display "zoom") of contributed NPCs to S3
  (`npc_portrait`, failures in `blizzard_media_fetch_failure`); the World, NPC and item-source APIs return
  `portraitUrl`.
  Map pictures are built by one background worker from game tables and tiles the backend reads from wago.tools at
  runtime (outbound HTTPS, rate-limited; [`docs/game-maps.md`](docs/game-maps.md)).

## Runnable pieces

| Service                       | Dir         | Dev command                                                                       | Port                                                |
| ----------------------------- | ----------- | --------------------------------------------------------------------------------- | --------------------------------------------------- |
| MariaDB + Floci (DynamoDB/S3) | repo root   | `docker compose -f docker-compose-db.yml up -d`                                   | MariaDB `59000` (root/root, db `dbo`), Floci `4566` |
| Backend                       | `backend/`  | `bun run start:backend` (`./mvnw spring-boot:run`), env from `backend/.env.local` | `http://localhost:8080/api`, health `/api/health`   |
| Frontend (SSR dev)            | `frontend/` | `bun run start:frontend` (`ng serve`)                                             | `http://localhost:4200/en`                          |
| Desktop app                   | `desktop/`  | `bun run start:desktop` (local frontend; `start:desktop:production` for the live site) | DevTools on `TRADEWRIGHT_DEBUG_PORT` (optional)     |
| Storybook (`ethereal-ui`)     | `frontend/` | `bun run start:storybook`                                                         | `6006`                                              |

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
  the stack trace of code holding a connection longer than that. `AUCTION_ENGINE_DB_CONNECTION_TIMEOUT_MS` (default
  10000): how long a request waits for a free connection. `AUCTION_ENGINE_DB_LOCK_WAIT_SECONDS` (default 15): how
  long a statement waits for a table metadata lock before it fails (MariaDB's own default is a day, which lets a
  table locked from outside drain the pool); migrations wait `AUCTION_ENGINE_DB_MIGRATION_LOCK_WAIT_SECONDS`
  (default 3600).
- Analytics (`docs/analytics.md`): `WAE_ANALYTICS_ENABLED`, `WAE_ANALYTICS_RETENTION`,
  `WAE_ANALYTICS_SERVER_METRICS_RETENTION`, `WAE_ANALYTICS_REQUEST_LOG_RETENTION`, `WAE_ANALYTICS_REQUEST_LOG_MAX_ROWS`,
  `WAE_ANALYTICS_TRACE_RETENTION`, `WAE_ANALYTICS_TRACE_MAX_ROWS`, `WAE_ANALYTICS_TRACE_SLOW_MS`,
  `WAE_ANALYTICS_TRACE_SAMPLE_RATE`, `WAE_TRACING_ENABLED`, `WAE_ANALYTICS_MAX_EVENTS_PER_MINUTE` and the optional country database
  `WAE_ANALYTICS_GEOIP_DATABASE` (backend).
- `WAE_STARTUP_CATCH_UP` (backend, default true): run background jobs once at startup when they are due (no recent
  success, no attempt in 15 minutes); false skips them ([`docs/admin-monitoring.md`](docs/admin-monitoring.md)).
- `WAE_WOWHEAD_NPC_NAMES_ENABLED` (backend, default true): hourly Wowhead lookup of names, levels and
  classification of contributed NPCs the addon could not name (dungeon mobs); outbound HTTPS to
  `nether.wowhead.com`, 1 request a second ([`docs/game-maps.md`](docs/game-maps.md)).
- Desktop app (`desktop/`, details in [`docs/desktop-app.md`](docs/desktop-app.md)): `--site <url>` / `-Psite=<url>` or `TRADEWRIGHT_URL` (site, default
  production; the argument wins), `TRADEWRIGHT_HOME` (app folder, default `~/.tradewright-app`), `TRADEWRIGHT_DEBUG_PORT` (DevTools port,
  development only), `TRADEWRIGHT_RELEASES_URL` (release feed, `file://` works) and `TRADEWRIGHT_DATA_BASE_<REGION>`
  (market/community file base per region, e.g. Floci).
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
- Desktop app: Gradle wrapper (`desktop/gradlew`, JDK 25 toolchain), Compose Desktop, KCEF;
  `bun run test:desktop` (`cd desktop && ./gradlew test createDistributable` for packaging) (CI `.github/workflows/desktop.yml`). The repo's detekt, ktlint
  and file-size checks do not cover `desktop/` yet; keep its files under the same limits.
  Release signing keys: `bun run desktop:release-key:app` / `desktop:release-key:addons` (writes the public key, prints
  the private key for the GitHub environment secret; [`infra/README.md`](infra/README.md)).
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

## Definition of done

Every code change, with or without an issue, passes the review gates of
[`github-issue-work`](.agents/skills/github-issue-work/SKILL.md) (Phase 7–8) before it is reported as done, committed
or merged, unless the user says to skip them: the bugbot, security, maintainability and docs reviewers, plus i18n
when `frontend/` changed (`.cursor/agents/wae-review-*.md`), fixed until the skill's review pass criteria hold (no Critical or High finding left). Say in
the report which reviewers ran and what they found.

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

Desktop-only changes (`desktop/**`, `desktop.yml`, `docs/desktop-app.md`) skip `ci.yml` and therefore the deploy; a
tag `desktop-v<x.y.z>` builds and publishes the installers through `desktop.yml` (environment `desktop-release`).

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
