# Kotlin backend conventions

Pass to **backend workers** and **maintainability reviewer** for every `backend/` slice.

Also read: [touch-map.md](../../github-issue-planning/touch-map.md), `AGENTS.md` § Backend.

**Skills** (read when writing or reviewing `backend/...*.kt`):

- [kotlin-best-practices](../../kotlin-best-practices/SKILL.md) — scope functions, backing properties, visibility, kotlinlang.org idioms
- [spring-boot-testing](../../spring-boot-testing/SKILL.md) — Testcontainers, controller integration tests

**Required focus files for backend work** (read before implementing):

- [migrations.md](migrations.md) — Flyway, indexes, pagination, safe rollout
- [logging.md](logging.md) — MDC, correlation ID, SSR server ↔ API propagation
- [authz.md](authz.md) — per-endpoint authz matrix (anonymous / user / admin)

## Kotlin style (latest conventions)

Follow [Kotlin coding conventions](https://kotlinlang.org/docs/coding-conventions.html) via
[kotlin-best-practices](../../kotlin-best-practices/SKILL.md) (naming, idioms, layout) and match existing `backend/` code.

- **Readable names** — full words; functions read as verbs; types as nouns; no `*Util` files
- **Immutability** — `val` by default; `data class` for DTOs/domain records; `listOf`/`setOf` when not mutating
- **Expression style** — expression `if`/`when`; default params over overloads; expression-bodied single-line functions
- **Early returns** — guard clauses over deep nesting
- **Small functions** — one responsibility; extract when logic branches multiply
- **Constructor injection** — Spring `@Service` / `@Component` primary constructors; no field injection
- **Extension functions** — row and DTO mappers as narrow-visibility extension functions in the feature package, not instance methods on unrelated types
- **Null safety** — avoid `!!`; use `?.`, `?:`, `requireNotNull`, or explicit checks
- **Sealed types / enums** — for closed sets (region, item quality, sync status); prefer `enum class` over string constants
- **Time and money** — `Instant`/`OffsetDateTime` in UTC for moments; gold amounts as `Long` copper, never `Double`
- **Exceptions** — typed domain exceptions (`NotFoundException`, `ForbiddenException`); map to ProblemDetails at boundary

## Companion objects — avoid unless necessary

**Default: do not add `companion object`.** Prefer:

| Instead of companion    | Use                                                                 |
| ----------------------- | ------------------------------------------------------------------- |
| Static factory on class | Top-level `fun createX(...)` in same file                           |
| Constants               | `private const val` at file level or nested in config object        |
| `fromValue` parsing     | Top-level function or enum method on the enum itself (no companion) |
| Testcontainers setup    | `companion object` in test base only — acceptable                   |

Acceptable companion uses: JUnit/Testcontainers shared containers, rare enum `fromValue` when matching existing enum pattern.

Flag new companions used for generic helpers, constants blobs, or “utility” namespaces — extract to a named file/object or top-level functions.

## Layering (reusable, clean code)

```
Controller (generated *Api) → Service (authz + validation + orchestration) → Repository
```

- Controllers stay thin — no SQL, no business rules
- Admin services sit behind `@PreAuthorize("hasAuthority('admin')")`; user-owned data is resolved from the JWT subject ([authz.md](authz.md))
- Repositories own SQL/JPA only: JPA for simple entities, `JdbcTemplate`/`JdbcClient` and `repository/JdbcBatchSupport.kt` for bulk writes and heavy reads
- Feature packages (`auction`, `profession`, `realm`, …): put new code next to its feature, not in shared grab-bag packages
- Scheduled and sync jobs (`schedules/`, Blizzard/TSM sync) are idempotent, safe to run twice and bounded in memory
- Validation collects field errors → ProblemDetails ([api-errors.md](api-errors.md))
- OpenAPI-generated types at the edge; domain types inside services ([openapi.md](openapi.md))

Copy patterns from similar features before inventing new structure ([code-quality.md](code-quality.md) similar-code search).

## Reviewer checks

- [ ] Matches Kotlin conventions ([kotlin-best-practices](../../kotlin-best-practices/SKILL.md), kotlinlang.org) and project layering
- [ ] No unnecessary `companion object`
- [ ] migrations.md, logging.md, authz.md requirements met for this slice
- [ ] Reuses existing services/validators/repos where semantics match
