# Testing

Pass this file to **workers** (backend/frontend) and **maintainability reviewer**.

**Backend:** also read [spring-boot-testing](../../spring-boot-testing/SKILL.md) and
[references/implementation.md](../../spring-boot-testing/references/implementation.md).
Overall strategy: `docs/architecture/testing.md`.

## Principles

- Tests are **simple and readable** — a reviewer should understand intent in one pass
- **Arrange / Act / Assert** — keep each section short; avoid walls of setup code
- **One behavior per test** — name tests after the scenario (`non-admin users cannot list auction houses`)
- Meaningful coverage over volume — happy path + validation + authz + empty/error
- For backend HTTP behaviour, start with `MVCIntegrationTest`: real filter/controller/service/repository flow and Testcontainers MariaDB. Assert observable responses and persisted effects. Keep unit tests for isolated algorithms (price stats, crafting cost, Blizzard mapping); avoid mock-heavy service suites.
- Time-dependent logic takes a `Clock`; tests fix it. Include an hour/day boundary case for snapshot and retention logic.
- Frontend: test what the user sees and does (by role and accessible name); mock HTTP with `HttpTestingController` or service fakes, not component internals.

## Fixtures & builders (mandatory for non-trivial setup)

Do not inline large object graphs in test methods. Extract when setup exceeds ~10 lines
or is reused.

| Layer               | Pattern                                                      | Location                                               |
| ------------------- | ------------------------------------------------------------ | ------------------------------------------------------ |
| Backend integration | Private `createX()` helpers or shared `object` fixtures      | Same test class, or `backend/src/test/kotlin/.../testsupport/` |
| Backend unit        | Small inputs and focused fakes only when needed              | Colocated or `testsupport/`                            |
| Frontend            | Factory functions for mock API responses / component inputs  | `*.spec.ts` top or `testing/` helper next to feature   |

**Builders** — fluent or function-style factories with sensible defaults and overrides:

```kotlin
// Prefer
val filter = marketFilter { realmId = 123; quality = 4 }

// Over
val body = mapOf("realmId" to 123, "quality" to 4, /* ...20 lines... */)
```

```typescript
// Prefer
const row = mockAuctionRow({ itemId: 210796 });

// Over
const row = { itemId: 210796, name: '...', quantity: 1, buyout: 0, ... };
```

Copy patterns from `testsupport/ProfessionProfileTestFixtures.kt`, `testsupport/AuctionSearchTestFixtures.kt` and `testsupport/builder/RealmBuilder.kt`.

## Coverage expectations

| Layer                     | Expectation                                                                    |
| ------------------------- | ------------------------------------------------------------------------------ |
| Backend API               | Controller-level tests on `MVCIntegrationTest` for new/changed endpoints       |
| Backend service           | Unit tests when logic is non-trivial                                           |
| Frontend                  | Colocated `*.spec.ts` — loading, empty, error, success                         |
| POST/PATCH/PUT validation | Test asserts Problem `errors[]` per field (see [api-errors.md](api-errors.md)) |
| Gaps                      | Flag new branches with no test; flag trivial `assertTrue(true)`-style tests    |
| Authz                     | Anonymous / other-user / admin per [authz.md](authz.md)                          |
| Mock-heavy tests          | Flag when the behavior under test is entirely mocked away                        |

## Reviewer checks

- [ ] New logic has tests; non-happy paths covered
- [ ] Authz cases tested for new/changed endpoints ([authz.md](authz.md))
- [ ] Tests readable — no setup walls; fixtures/builders used
- [ ] Test names describe behavior
- [ ] Integration tests for API mutations include validation error cases
- [ ] No duplicated setup across tests — extract shared fixture
- [ ] No fixed sleeps or real clocks in tests
- [ ] No new per-class `@MockitoBean` that forks the Spring context without need

## Commands

```bash
cd backend && ./mvnw test -Dtest='<Name>Test'   # one class; Docker required
cd backend && ./mvnw -B -ntp verify
cd frontend && bun run test:ci
```
