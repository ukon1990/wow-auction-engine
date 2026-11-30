---
name: review-security-fallback
description: >-
  Manual security review when the security-review subagent is unavailable
  (quota, non-Cursor agent). Use for /review-security, "run security review
  locally", or when Task security-review fails with usage limits.
disable-model-invocation: true
---

# Security review (fallback — no subagent)

Use when **`security-review` subagent cannot run**. The **parent agent reviews
directly** — do not launch `Task` with `subagent_type: security-review`.

For subagent review when quota allows, use
`~/.cursor/skills-cursor/review-security/SKILL.md` instead.

## Scope

Same diff rules as [review-bugbot-fallback](../review-bugbot-fallback/SKILL.md):
branch vs base (`origin/master` for wow-auction-engine) or uncommitted when requested.

```bash
git diff <base>...HEAD --stat
gh pr view --json baseRefName 2>/dev/null || true
```

## Read first

| File                                                                                 | Why                     |
| ------------------------------------------------------------------------------------ | ----------------------- |
| [../github-issue-work/focus/authz.md](../github-issue-work/focus/authz.md)           | Authz matrix (required) |
| [../github-issue-work/focus/logging.md](../github-issue-work/focus/logging.md)       | What must never be logged |
| [../github-issue-work/focus/edge-cases.md](../github-issue-work/focus/edge-cases.md) | Abuse scenarios         |
| [../github-issue-work/focus/reviewers.md](../github-issue-work/focus/reviewers.md)   | Security section        |

## Required: authz matrix

For each **new/changed endpoint**, build and verify:

| Endpoint | Anonymous | Owner | Other user | Admin | Deny (403/404) |
| -------- | --------- | ----- | ---------- | ----- | -------------- |

Rules:

- Backend enforces (`config/SecurityConfig.kt` path rules, `@PreAuthorize("hasAuthority('admin')")`) — not UI guards (`authenticatedGuard`, `userHasRoleGuard`) alone
- User-owned data (profile characters, professions) is resolved from the JWT subject, never from a request id alone
- List endpoints filter unauthorized rows (no IDOR via pagination)
- Anonymous → 401 on private paths; non-admin → 403 on admin paths; another user's resource → 404
- Integration tests for rejected actors

## Also check

- **Injection** — SQL (parameterized?), path/query/body in logs
- **IDOR** — UUID/token ownership before read/write
- **Token abuse** — share tokens, brute force, expired/revoked
- **XSS** — user or Blizzard-sourced content rendered in UI; `[innerHTML]` only through `DomSanitizer`; `localStorage` parsing
- **Auth BFF** (`frontend/src/server/auth/*`) — cookie flags (`HttpOnly`, `Secure`, `SameSite`, `__Host-` on https), `returnTo` limited to same-origin paths, no tokens in URLs, logs or browser bundles, `WAE_AUTH_SESSION_SECRET` server-only
- **Admin SQL console** — admin-only, bounded result size and time, no write access beyond what is intended
- **SSRF** — outbound calls only to fixed Blizzard/TSM/AWS hosts; no user-supplied URLs fetched server-side
- **Secrets** — no credentials in code, fixtures, `environment*.ts`, logs or test resources
- **Uploads** (admin imports such as talent trees) — type and size limits, no client-supplied paths
- **Secrets** — no credentials in diff
- **DoS** — unbounded work per request (N+1, full re-aggregation on PATCH)

## Output

One-line status, then table (severity high → low):

| Severity | Location (file:line) | Finding |

If no issues: `Security review found no issues.`

Do **not** fix findings unless the user asks.

## Example invocation

User: "Security review PR #186 vs master"

```bash
gh pr diff 186 --name-only
git diff origin/master...HEAD -- backend/src/main/kotlin/ openapi/ frontend/src/server/
```

Read controllers + services for changed routes; fill authz matrix; report gaps.
