# Manual tests

Reports from manual and agent-driven UI test runs:

- `<YYYY-MM-DD>-<scope>-gui.md`: one agent clicking through the app (skill
  [`gui-dogfood-test`](../../.agents/skills/gui-dogfood-test/SKILL.md)).
- `<YYYY-MM-DD>-<scope>-multiuser.md`: several roles at once (skill
  [`multiuser-ui-test`](../../.agents/skills/multiuser-ui-test/SKILL.md)).

Reports are left uncommitted unless someone asks to keep one. Commit a report when it records a decision or a
baseline worth comparing against later. Never put credentials, tokens or personal e-mail addresses in a report; name
accounts by role.

## GUI run template

```markdown
# GUI dogfood: <scope>, <YYYY-MM-DD>

Branch `<branch>` at `<commit>`. Stack: backend `:8080`, frontend `:4200` (dev server), MariaDB branch schema
`<schema>`. Roles used: anonymous / user / admin. Data: <first sync done? which region and realm>.

## Pain-point log

| # | Area | Step | Friction | Severity | Suggestion |
| --- | --- | --- | --- | --- | --- |
| 1 | Auctions | Sort by buyout | Sort resets after paging | major (bug): `?sort=` dropped, see network log | Keep sort in query params |
| 2 | Item detail | Open price chart | Chart loads fast and reads well | — | — |

Severity: `blocker` / `major` / `minor`, with `(bug)` for defects and `(investigate)` when not reproduced; `—` for
things that work well.

## Access-leak checks

| Check | Role | Expected | Actual |
| --- | --- | --- | --- |
| `GET /api/admin/status` | anonymous | 401 | |
| `GET /api/admin/status` | user | 403 | |
| `/en/admin/status` deep link | user | redirect / forbidden, no admin data | |

## Coverage

| Area | Result | Notes |
| --- | --- | --- |
| Realm select | ✅ / ⚠️ / ❌ / ⏭️ | |
| Auctions / market browser | | |
| Item detail | | |
| Crafting | | |
| Login | | |
| Profile | | |
| Admin | | |
| Locales | | |
| Accessibility spot checks | | |
| Mobile width | | |

## Top 10 to fix first

1. …

## What worked well

- …

## Not covered and why

- …
```

## Multi-role run template

```markdown
# Multi-role test: <scope>, <YYYY-MM-DD>

Branch `<branch>` at `<commit>`. Roles and origins: admin `localhost:4200`, user `127.0.0.1:4200`,
anonymous `anon.localhost:4200`.

**Covered:** …
**Not reached:** …

## Fixed during the run

- … (only when fixes were requested)

## High

| # | Area | Problem | Repro / evidence |
| --- | --- | --- | --- |

## Medium

| # | Area | Problem | Repro / evidence |
| --- | --- | --- | --- |

## Low

| # | Area | Problem | Repro / evidence |
| --- | --- | --- | --- |

## What went well

- …

## Setup friction

- …

## Suggested next steps

- …
```
