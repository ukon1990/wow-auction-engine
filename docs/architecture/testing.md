# Testing

**In short.** Backend behaviour is proven with controller-level integration tests against real MariaDB and Floci
(Testcontainers), with anonymous, user and admin cases for every endpoint whose access differs. Pure logic
(price statistics, crafting cost, Blizzard response mapping) gets focused unit tests. The frontend is covered by
Vitest specs run through Angular's unit-test builder. The running app is checked by hand or by an agent with the
manual-testing skills. CI runs lint, the backend `verify` and the frontend tests and build.

Related: [`../testing/api-test-performance.md`](../testing/api-test-performance.md) (keeping the backend suite fast),
[`../../frontend/docs/testing.md`](../../frontend/docs/testing.md) (frontend test runner details),
[`../manual-tests/README.md`](../manual-tests/README.md) (manual test reports),
`.agents/skills/spring-boot-testing/SKILL.md` (how to write backend tests).

## Layers

| Layer | Tool | Proves | Runs in |
| --- | --- | --- | --- |
| API integration | JUnit 5, MockMvc, Testcontainers MariaDB 11.4 + Floci | HTTP contract, authorisation, validation, persisted effects, sync jobs against fixtures | `cd backend && ./mvnw test` |
| API unit | JUnit 5, MockK | Pure logic: stats, crafting cost, mapping, region/realm rules | same |
| API static | ktlint, detekt, file-size check, JaCoCo | Style, smells, complexity ≤ 15, files ≤ 600/1000 lines, coverage report | `bun run lint:backend`, `./mvnw verify` |
| Contract | openapi-generator (server and client) | Spec bundles and both sides compile against it | `bash scripts/openapi/generate-all.sh`, Maven `generate-sources` |
| Schema | Flyway guardrails | Flyway stays the schema authority, `ddl-auto` is never `update` | `scripts/ci/check-flyway-guardrails.sh` |
| Frontend unit and component | Vitest via `@ethereal/angular-unit-test-alias` | Components, services, guards, pipes, SSR auth server code | `cd frontend && bun run test:ci` |
| Frontend static | ESLint (with local rules), Prettier, Angular build, XLF check | Lint, formatting, types, all locales compile, translation completeness | `bun run lint:frontend`, `format:check`, `build`, `i18n:check` |
| Manual / agent UI | Built-in browser, skills `gui-dogfood-test` and `multiuser-ui-test` | The real stack end to end, UX friction, role leaks | by hand for larger UI changes; reports in `docs/manual-tests/` |

There is no Playwright/e2e suite yet; the manual-testing skills cover that gap.

## Backend

- **Base classes** (`backend/src/test/kotlin/net/jonasmf/auctionengine/config/`):
  - `IntegrationTestBase`: `@SpringBootTest`, `test` profile, stub Blizzard auth and fixture web clients, MariaDB
    from `testsupport/container/SharedTestContainers`, and `TestDataCleaner.resetRelationalDatabase()` before each
    test (truncates every table).
  - `MVCIntegrationTest`: adds MockMvc with the real `SecurityConfig`; `JwtDecoder` and the Cognito `UserService`
    are mocked once here. `Actor(subject, groups)` with built-in `user` and `admin`; `mvcGet`, `mvcPost`, `mvcPut`,
    `mvcPatch`, `mvcDelete` take an actor (`null` = anonymous), set the `/api` context path and finish async
    dispatch.
  - `FlociIntegrationTestBase`, `S3IntegrationTestBase`: DynamoDB/S3 through the shared Floci container.
- **Default: controller integration tests.** One readable scenario exercises the filter chain, validation, service,
  repository and database. Assert the response and the persisted or visible effect. Avoid service tests that mock
  repositories and collaborators.
- **Required per new or changed endpoint:** the allowed caller, anonymous (`401` on private paths), signed-in
  non-admin on admin paths (`403`), another user on user-owned data (`404`), and validation errors as
  `application/problem+json` for mutations.
- **Mock only true external boundaries:** Blizzard and TSM HTTP run against fixtures under
  `backend/src/test/resources/blizzard/` (refresh with `bun run refresh:fixtures`); Cognito is mocked in
  `MVCIntegrationTest`. DynamoDB and S3 use Floci, never mocks.
- **Time:** inject `java.time.Clock` (`config/ClockConfig.kt`) and fix it in tests; include hour and day boundaries
  for snapshot, stats and retention logic.
- **Scheduled jobs:** scheduling is off in the `test` profile. Call the job's service directly and assert its effect;
  test the disabled flag with a property override only when the flag itself is the behaviour.
- **Test data:** small domain helpers in `testsupport/` (`ProfessionProfileTestFixtures`,
  `AuctionSearchTestFixtures`, `builder/RealmBuilder`). Use direct JDBC setup for prerequisites only, never for
  the action under test.
- **Docker is required.** Never run several backend suites at once (parallel agents or worktrees): they compete for
  containers and CPU.

## Frontend

- Specs live next to the code (`*.spec.ts`) in `src/` and `ethereal-ui/src/`; both run under the `EE` test target.
- Test what the user sees and does: query by role and accessible name, cover loading, empty, error and success.
- Mock HTTP with `HttpTestingController` or small service fakes; don't mock the component under test.
- `test:ci` regenerates the OpenAPI client first (`pretest:ci`).

## CI gates (`.github/workflows/ci.yml`, "App PR Checks")

- `static-analysis`: `bun run lint:check` (ESLint + rule tests, Kotlin file size, detekt rule tests, detekt).
- `classify-changes`: `scripts/deploy/classify_changes.py` skips backend or frontend jobs when a change can't affect
  them.
- `backend-build-and-test`: Flyway guardrails, then `./mvnw -B -ntp verify`, test report and JaCoCo summary.
- `frontend-build-and-test`: `format:check`, `test:ci --coverage`, `build`.
- `i18n:check` is not a CI gate yet: the catalogs carry existing debt (see `frontend/scripts/i18n/`). Reviewers judge
  new units only.

## What we don't test automatically

- Real Blizzard, TSM and Cognito calls (fixtures and mocks only).
- Production-sized data volumes and memory (see `docs/production-memory-footprint.md`).
- Full browser flows; use the manual-testing skills and record the run in `docs/manual-tests/`.
