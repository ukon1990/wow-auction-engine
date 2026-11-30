# Worker brief: implement one issue end to end in a worktree

Give this file to a worker agent that implements **one** GitHub issue in its own git worktree while other workers
run in parallel. The orchestrator (or the user) merges the worker's branch; the branch must be complete, green and
rebased on the latest local `master` when the worker reports done.

## Hard rules

- Work only inside your worktree (your current directory). Never edit, check out, reset or commit in the primary
  checkout; it belongs to the orchestrator.
- Never push, open PRs, deploy, run infra syncs, or create/edit/close GitHub issues unless the brief explicitly says
  so. Reading issues (`node scripts/github-issues/view-issue.mjs <n> --json`) is fine.
- Don't merge into `master` yourself. You may `git rebase master` to pick up work merged by others.
- Stay within the issue's scope and acceptance criteria; out-of-scope ideas go in your final report.
- The scratchpad directory may be shared: prefix your files with the issue number (`123-backend.log`).

## Setup

1. Branch name: `<type>/<issue-number>-<slug>` (`suggestedBranch` from `view-issue.mjs --json`); rename with
   `git branch -m` if the worktree was created with another name.
2. Read `AGENTS.md` fully, then the skills that apply: `.agents/skills/github-issue-work/SKILL.md` and the relevant
   `focus/*.md` (`worker-backend.md`, `worker-frontend.md`, `authz.md`, `openapi.md`, `migrations.md`, `testing.md`,
   `i18n.md`, `a11y.md`, `api-errors.md`, `logging.md`), `kotlin-best-practices`, `spring-boot-testing`,
   `frontend-i18n`. The user has approved autonomous implementation for this run unless the brief says otherwise.
3. Install and generate: `bun install --frozen-lockfile` (root, includes `frontend/`), then
   `bash scripts/openapi/generate-all.sh` (the frontend client is gitignored).
4. Look at what already exists on `master` and reuse it (`ethereal-ui` components, test fixtures in
   `backend/src/test/.../testsupport/`, existing services). Don't build parallel versions.

### Your own database and ports

- On a non-`master` branch the backend uses its own MariaDB schema `branch_<branch>` cloned from `dbo`, so your
  data is isolated from other workers. `bun run db:branch:reset` recreates yours; never reset another branch's
  schema or `dbo`.
- Ports `8080` (backend) and `4200` (frontend) are shared by every worktree. Before starting a server, check
  `ss -ltnp | grep -E ':(8080|4200)'`; if busy, run on another port (`SERVER_PORT=8081 ./mvnw spring-boot:run`,
  `BACKEND_ORIGIN=http://localhost:8081 bunx ng serve --port 4201`) and stop what you started.
- Backend and frontend test suites must not run in parallel across workers. If the brief names a lock, run suites
  under it (`flock "$TMPDIR/wae-tests.lock" ./mvnw -B -ntp verify`).

## Implementation expectations

- Contract first (`openapi/` split YAML, regenerate), then backend (controller implements the generated interface →
  service → repository, Flyway migration), then frontend (feature folder, generated client, `ethereal-ui`, i18n with
  `@@` ids in all 8 locales).
- Authorization per endpoint (`SecurityConfig` path rules, `@PreAuthorize` for admin) with anonymous / user / admin /
  other-user tests on `MVCIntegrationTest`.
- Flyway: next free `V<n>__<desc>.sql` on the latest `master`. When you rebase at the end, renumber if someone took
  your number. Never edit a migration already on `master`.
- Docs: keep `AGENTS.md`, `docs/`, `frontend/Design.md` and the skills in step, as AGENTS.md "Keeping docs current"
  requires. New shared UI components get a Storybook story.
- If an acceptance criterion can't be met here (needs real Blizzard/Cognito credentials, production data, a real
  GitHub Actions run), implement what can be implemented, cover it with tests and fixtures, and list the gap in your
  report. Don't fake it.

## Gate (must pass before you report done)

1. `bun run lint:check` (fix backend formatting with `bun run format:backend`).
2. `cd backend && ./mvnw -B -ntp verify` (Docker required; under the shared lock if there is one).
3. `cd frontend && bun run format:check && bun run test:ci && bun run build`.
4. `cd frontend && bun run i18n:check -- --json` when UI strings changed: no new errors for your units.
5. Browser check of the changed flow (`github-issue-work` Phase 9, step 2) when UI changed.

If a check fails because of something pre-existing on `master` that is unrelated to your issue, don't paper over
it: note it in your report (fix it only if trivial and safe).

## Self-review

Review your diff (`git diff master...HEAD`) with `.agents/skills/review-local/SKILL.md` and
`.agents/skills/github-issue-work/focus/reviewers.md`: authz, error shapes, hard-coded strings, a11y, tests for the
edge cases, docs. Fix what you find.

## Finish

1. Commit with Conventional Commits and a scope (several commits are fine), ending each message with the attribution
   line the session asks for.
2. `git rebase master`. Resolve conflicts (keep both sides for XLF units, OpenAPI path lists and docs; regenerate
   `openapi/openapi.bundled.yml` and generated code instead of hand-merging; renumber migrations if needed). If the
   rebase brought in changes, re-run the gate.
3. Leave the worktree clean (`git status` empty) and stop any servers you started.
4. Final report (your last message), concise:
   - branch name and HEAD SHA; the `master` SHA you rebased on
   - what was built (5–10 bullets)
   - gate results (each command: pass/fail)
   - acceptance criteria not met and why
   - follow-ups and notes for the orchestrator (shared helpers others should reuse)

## Lessons from earlier workers

Add short, dated lessons here after parallel runs (what broke, which helper to reuse). Delete lessons that no longer
apply.
