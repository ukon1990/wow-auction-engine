# Authorization (authz)

Pass to **security reviewer**, **backend workers**, and **maintainability reviewer** when
endpoints or data access change.

Patterns: `config/SecurityConfig.kt` (path rules: `/admin/**` and `/profile/**` authenticated, rest public),
`@PreAuthorize("hasAuthority('admin')")` on admin controllers, owner checks by JWT subject in profile services.
Roles come from the Cognito `cognito:groups` claim; the only group is `admin`.

## Authz matrix (required per new/changed endpoint)

For each endpoint, document and verify:

| Endpoint | Anonymous | Owner | Other user | Admin | Deny semantics |
| -------- | --------- | ----- | ---------- | ----- | -------------- |
| `GET …`  | …         | …     | …          | …     | 403 vs 404     |
| `POST …` | …         | …     | …          | …     | …              |

Copy semantics from similar controllers (`admin/AdminController.kt`, `admin/auctionhouse/`, `profile/`) and their tests
(`AdminControllerTest`, `ProfileControllerIntegrationTest`): anonymous → 401, non-admin on admin → 403,
another user's resource → 404.

## Rules

- **Every mutation** checks actor identity and ownership (or role) in service layer — not only in UI
- **List/search endpoints** filter rows the caller may not see (no IDOR via pagination)
- **403 vs 404** — match existing feature: hide existence of private resources when appropriate
- **Admin paths** live under `/admin/**` and use `@PreAuthorize("hasAuthority('admin')")` consistently
- **New private paths** are added to `SecurityConfig`; never rely on `permitAll` plus a UI guard
- **Frontend guards** (`authenticatedGuard`, `userHasRoleGuard`) are UX only — backend must enforce
- **Public market data** (auctions, items, crafting, realms) stays read-only; never mix admin-only fields into public DTOs

## Tests

Controller integration tests per endpoint (`MVCIntegrationTest`, see `spring-boot-testing`):

- Happy path for allowed actor
- Rejected path for wrong user / anonymous (`403` or `404` per convention)
- Admin-only paths without admin role

## Reviewer checks

- [ ] Matrix filled for all new/changed routes
- [ ] Service enforces authz; controller does not skip service
- [ ] No path leaks private fields on public DTOs
- [ ] Authz tests exist for non-owner and anonymous cases
