---
name: spring-boot-testing
description: >-
  Write readable Spring Boot 4 backend tests for The Ethereal Exchange (wow-auction-engine). Use for controller
  integration tests, Testcontainers (MariaDB, Floci), MockMvc, scheduled-job tests, or backend/ test coverage.
---

# Spring Boot testing: wow-auction-engine

## Default for backend behaviour

- Prefer **controller-level integration tests** for HTTP behaviour. Exercise the real security filter chain,
  validation, service and repository layers and Testcontainers MariaDB in one readable scenario. Assert the
  response status/body and the persisted or visible effect.
- Extend `backend/src/test/kotlin/net/jonasmf/auctionengine/config/MVCIntegrationTest.kt` for HTTP endpoints. Its
  `Actor` and `mvcGet/mvcPost/mvcPut/mvcPatch/mvcDelete` helpers sign requests with a Cognito-shaped JWT and finish
  async (suspend) handlers. Extend `IntegrationTestBase` directly for persistence, sync and scheduled-job behaviour
  without an endpoint; `FlociIntegrationTestBase` / `S3IntegrationTestBase` when DynamoDB or S3 is involved.
- Keep tests short and scenario-named (backtick names). Cover the normal flow plus the meaningful validation,
  **anonymous** (`actor = null` → 401 on private paths), **signed-in non-admin** (403 on admin paths), **other user**
  (404 for user-owned data such as characters), retry and failure cases.
- Time-dependent behaviour (snapshot hours, retention, cleanup, stale-update health) runs against a fixed
  `java.time.Clock` (`Clock.fixed(...)`; production wiring in `config/ClockConfig.kt`). Never assert against the real
  current time.
- Use focused unit tests for pure algorithms (price stats, crafting cost, Blizzard response mapping) when they read
  better than an HTTP scenario. Avoid large service tests that mock repositories and collaborators while missing the
  observable behaviour.
- Mock only true external boundaries: Blizzard and TSM HTTP (fixtures + stub configs from the `test` profile),
  Cognito (`UserService` and `JwtDecoder`, already `@MockitoBean` in `MVCIntegrationTest`). DynamoDB and S3 run
  against Floci containers, not mocks. Do not replace the database or service stack with mocks in controller tests.
- Avoid new `@MockitoBean`/`@MockBean` fields in individual test classes: each unique set creates a new Spring
  context and slows the suite (see `docs/testing/api-test-performance.md`).

See [implementation examples](references/implementation.md) for the current repository pattern.

## Data and cleanup

- `IntegrationTestBase` calls `TestDataCleaner.resetRelationalDatabase()` before each test; it truncates every
  MariaDB table, so new tables are covered automatically. New DynamoDB tables need a `clearDynamoTable(...)` call in
  the relevant base or test.
- Seed with small helpers named after domain setup (`ProfessionProfileTestFixtures`, `AuctionSearchTestFixtures`,
  `testsupport/builder/RealmBuilder.kt`). Use direct repository/JDBC setup only for prerequisite state, never to
  perform the action under test.
- Blizzard payloads live under `backend/src/test/resources/blizzard/`; refresh them with `bun run refresh:fixtures`
  (README → "Profession/Recipe Test Fixtures"), never by hand-editing large JSON.

## Run

From `backend/`, with Docker running:

```bash
./mvnw test -Dtest='ProfileControllerIntegrationTest'   # one class while iterating
./mvnw test
./mvnw -B -ntp verify                                    # full gate (ktlint check, JaCoCo)
```

Never start several backend test runs in parallel from different agents; Testcontainers and the CPU are shared.
Prefer AssertJ for non-HTTP assertions and MockMvc matchers for responses.

## Related

- Issue-work standards: [github-issue-work/focus/testing.md](../github-issue-work/focus/testing.md)
- Strategy: [`docs/architecture/testing.md`](../../../docs/architecture/testing.md)
