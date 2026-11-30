# Backend test performance (`./mvnw test`)

**In short.** The suite runs in one Surefire JVM against one shared MariaDB and one Floci Testcontainer. Runtime is
dominated by Spring context starts and the per-test `TRUNCATE` of every table. The rules that keep it fast: **do not
add new context cache keys** without a reason, and **keep tests as integration scenarios**, not many tiny tests with
heavy setup. No baseline has been recorded yet; add one here when you measure.

Strategy and required coverage: [`../architecture/testing.md`](../architecture/testing.md).

## What dominates runtime

1. **Spring `ApplicationContext` starts.** One full start per distinct cache key, not per test class.
2. **Data cleanup.** `IntegrationTestBase` calls
   [`TestDataCleaner`](../../backend/src/test/kotlin/net/jonasmf/auctionengine/testsupport/database/TestDataCleaner.kt)
   before every test, which truncates every MariaDB table. Cost grows with tables × tests.
3. **Containers.** MariaDB and Floci start once per JVM
   ([`SharedTestContainers`](../../backend/src/test/kotlin/net/jonasmf/auctionengine/testsupport/container/SharedTestContainers.kt)).

## Spring context cache keys

| Key | Cause |
| --- | --- |
| Integration default | `IntegrationTestBase`: `@SpringBootTest`, `test` profile, `StubAuthWebClientConfig` + `BlizzardFixtureIntegrationConfig` |
| MVC | `MVCIntegrationTest`: adds MockMvc, `SecurityConfig`, issuer property and `@MockitoBean` `JwtDecoder` + `UserService` |
| Snapshot service | `AuctionHouseServiceTest`: its own `@MockitoBean` fields |
| Cleanup disabled | `DeletedAuctionCleanupServiceWhenDisabledTest`: `@TestPropertySource` disabling the job |
| Recipe sync fixtures | `ProfessionRecipeSyncServiceIntegrationTest`: own `@SpringBootTest` + `@Import` of a fixture web client |

(`AuctionSearchLocalProfileIntegrationTest` and `ItemDetailLocalProfileIntegrationTest` are `@Disabled` manual
profiling tests and don't count.)

Anything that changes the context definition creates another key and another cold start: `@MockitoBean` /
`@MockitoSpyBean` fields, `@TestPropertySource`, `@Import(...)`, `@DirtiesContext`, different active profiles,
`webEnvironment = RANDOM_PORT`.

Rules:

- Extend `MVCIntegrationTest` or `IntegrationTestBase` as they are. Put new fakes for external boundaries into the
  shared test configurations instead of per-class `@Import`s or `@MockitoBean`s.
- Prefer a fake bean behind an interface over `@MockitoBean` when several tests need it.
- Do not use `@DirtiesContext`; reset state through `TestDataCleaner` or the fake's own reset.
- When you add a key, add a row to the table above with the reason.

## Forks

- Tests share one database schema and truncate it, so they must not run in parallel forks or in parallel JVMs
  against the same container. Run one suite at a time, also across agents and worktrees.

## Keeping tests fast

- One scenario test that creates data once and asserts several visible effects beats several tests that each seed
  the same graph.
- Keep Blizzard fixtures small; load only the slices a test needs (`testsupport/BlizzardFixtures.kt`).
- Avoid fixed sleeps; poll async work with a short timeout loop, or call the job's service synchronously.

## Measuring

```bash
cd backend && time ./mvnw -B -ntp test
grep -h "Time elapsed" target/surefire-reports/*.txt | sort -t: -k3 -rn | head   # slowest classes
```

Record the date, commit, machine and total time here when you take a baseline.
