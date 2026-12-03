---
name: gui-dogfood-test
description: >-
  Manual GUI test of Tradewright: one agent starts the local stack, drives the app in the built-in browser
  like a real user through the Product feature areas (or one area in scope), and writes a pain-point log with
  evidence. Use for "dogfood the app", "manual test", "click through", "UX pass", "test in the browser", or to
  verify a larger UI change end to end. For several roles at once use multiuser-ui-test.
---

# GUI dogfood test

Last verified: 2026-12-03 (Forever faction picker, header faction switch, drawer switch, Other factions column,
Cross-faction filter and item detail Across factions checked in the browser on a local stack; dashboards "Show empty" toggle added from code, not yet run; dashboards flow (one list, card menus, rule row, hidden defaults, problem notices, confirm dialog) and admin default dashboards step added from code, not yet run in the browser; analytics page, privacy page and cookieless tracking added; sale-rate columns on Forever and MoP Classic added from code, not yet run in the browser; auctions and crafting table/filter redesign and item detail redesign checked in the browser on a local stack; Forever and MoP Classic realm-select and admin game-version and admin performance/database monitoring steps added from code, not yet run in the browser; last full
run 2026-11-30 on branch `fixes/various-fixes`: anonymous flows plus a live admin account; sign-up and password reset
were not completed)

The product of this skill is the **pain-point log**: every place where a user would hesitate, get stuck, see
something wrong or need a workaround, with evidence. Fixing comes afterwards, and only if the user asks.

Rules for the run:

- **GUI only.** Use the app through the browser the way a user would. No `curl`/API shortcuts to get past a broken
  screen, no direct DB edits, no code changes during the run (inspection with `javascript_tool`, DB reads and log
  reads are fine).
- **Log a row the moment you hit friction**, not at the end.
- Credentials never go in chat or in the committed log; keep them in a scratchpad brief file.

## 1. Scope and plan

Agree the scope with the user's request:

- **Full pass:** every area in the `AGENTS.md` **Product** list (section 4 below is the default order).
- **Focused pass:** the areas a change touches, plus one neighbouring flow to catch regressions.

Write the scope, branch and commit (`git rev-parse --short HEAD`) at the top of the log before starting.

## 2. Start the stack

Check `df -h` first (Testcontainers and the Angular build need space). Then:

```bash
docker compose -f docker-compose-db.yml up -d          # MariaDB :59000, Floci :4566
bun run db:branch:reset:dry-run                         # on a feature branch: see which branch schema will be used
```

Backend and frontend need environment variables, so start them with Bash `run_in_background` (not `preview_start`,
which can't source `backend/.env.local`), logging to the scratchpad:

```bash
# backend (from repo root)
set -a; source backend/.env.local; set +a
cd backend && ./mvnw -q spring-boot:run > "$SCRATCH/backend.log" 2>&1

# frontend (from repo root)
cd frontend && bun run start > "$SCRATCH/frontend.log" 2>&1
```

Signed-in and admin flows need Cognito configuration on **both** processes; ask the user where they keep the
values and export them in the same shell before starting each server, never invent or echo them:

| Process | Variables | Without them |
| --- | --- | --- |
| backend | `WAE_COGNITO_ISSUER_URI` (JWT validation), `WAE_COGNITO_USER_POOL_ID` (admin users page) | no JWT is accepted: `/admin/**` and `/profile/**` are denied for everyone |
| frontend (`ng serve`) | `WAE_COGNITO_CLIENT_ID`, `WAE_COGNITO_HOSTED_UI_BASE_URL`, `WAE_AUTH_SESSION_SECRET` | `/auth/login` answers `503 auth_not_configured` |

If they are missing, log it once as setup friction and continue with the anonymous flows.

Wait until both answer (backend health is `204`; `503` means a stalled update or missing data):

```bash
until curl -fsS -o /dev/null -w '%{http_code}\n' http://localhost:8080/api/health; do sleep 5; done
until curl -fsS -o /dev/null http://localhost:4200/en; do sleep 5; done
```

- The first Blizzard sync starts about 30 s after backend start and needs real `BLIZZARD_CLIENT_ID/SECRET`. Empty
  realm or auction lists right after start are expected; wait for the sync log lines before logging "no data".
- Kill servers by port (`ss -ltnp | grep -E ':(8080|4200)'`), never with `pkill -f` on a pattern that matches your
  own shell command.
- To test a branch next to a running stack, use other ports: `SERVER_PORT=8091 APP_SCHEDULING_ENABLED=false` for
  the backend (schedulers off, so the branch schema keeps its cloned data) and
  `BACKEND_ORIGIN=http://localhost:8091 bunx ng serve --port 4211` for the frontend. With schedulers off, data that
  only fills from new snapshots (for example the crafting "Not selling" tag) stays empty.
- Branch schemas copy only bounded auction data: items without a recent snapshot show no current listings. That
  is a property of the copy, not a bug.
- Never run backend or frontend test suites while the run is going; they compete for Docker and CPU.

### Accounts

- **Anonymous** needs nothing.
- **Signed-in user** and **admin** need existing Cognito test accounts (there is no local sign-up bypass or seed
  user; sign-up sends real Cognito mail). Ask the user for them, store them in `$SCRATCH/accounts.md`, and never echo
  passwords. Admin means membership of the Cognito `admin` group.

## 3. Driving the built-in browser (lessons learned)

- Open the app with `preview_start {url: "http://localhost:4200/en"}` (or `navigate` in an existing tab). If the user
  already runs backend and frontend on `8080`/`4200`, use those and don't restart or stop them.
- The browser pane is narrow by default, so the app renders its mobile layout. Use `resize_window`
  (`width: 1440, height: 900`) for the desktop layout and reset with preset `desktop` when done.
- **Read before you click:** `read_page` / `find` give refs; `get_page_text` is cheaper than screenshots for text.
- **`get_page_text` reads only `<main>`.** Item detail and other dialogs render in the CDK overlay outside `<main>`;
  read them with a screenshot or `javascript_tool`
  (`document.querySelector('mat-dialog-container, [role=dialog]').innerText`).
- **Navigation is not instant.** Realm links and table rows change the route a second or two after the click while
  data loads (skeleton rows). Wait (`computer` → `wait`) and check the URL in the tab context before logging
  "click did nothing".
- **Realm cards:** `find "<realm>"` first returns the text node; the clickable targets are the links
  `/en/<region>/<realm-slug>/auctions` and `/crafting`. Click the link ref.
- **Prices in extracted text lose their coin icons:** `4,762 65` means 4,762 gold 65 silver. Zoom on the cell before
  logging a wrong price.
- **Prefer refs over coordinates.** Refs go stale after any re-render, so call `find` again before each click. Use
  `form_input` for `<select>` and Material selects that render a native control; for `mat-select` click the trigger,
  then the option.
- **Coordinates come from the latest screenshot frame**, not from ref geometry. Take a fresh screenshot after
  toasts, snack bars, expanding rows or dialogs move the layout.
- **Dialogs and long forms:** the Save button is often below the fold; use `find "Save"` then `scroll_to`.
- **Tables:** sorting, paging and filters change query params; check that a reload keeps the state.
- **`javascript_tool` is for inspection only** (read values, check `document.title`, list ARIA attributes), never to
  drive the UI.
- **Small numbers:** zoom (`computer` → `zoom`) before logging a wrong price or count; gold/silver/copper icons are small.
- **Expected console noise:** an anonymous visitor gets one `401` from `GET /auth/me` (session probe), and the
  admin recipes page gets a `404` from `GET /api/admin/professions/sync/active` when no sync runs. Anything else
  is worth a look.
- **Header and titles:** the header shows the selected realm (desktop) and the logo links to realm select; page
  titles read "<page> · Tradewright". Check both after navigating.
- **Every silent failure:** check `read_console_messages` (errors) and `read_network_requests` (status codes), then
  grep the backend log for the `correlationId` from the response header `X-Correlation-ID`. Cite the error and
  file:line in the log row.

## 4. Coverage (default order)

Work through these; mark each ✅ / ⚠️ / ❌ / ⏭️ in the coverage table.

1. **Realm select** (`/en`): choose region and realm; deep link to a guarded route without a realm redirects sensibly.
   Switch the **Retail | MoP Classic | Forever** toggle: a faction toggle appears and the list shows one row per ruleset
   for that faction as "Ruleset · Faction" (Blackwater = neutral note). The header shows "Forever · Ruleset" with a
   faction badge; its menu (and the faction buttons in the mobile drawer) opens the same page and filters on another
   house of the ruleset. On auctions, the "Other factions" column, the "Cross-faction" filter and the item detail
   "Across factions" section compare the three houses. On a Forever house the market browser,
   crafting and item detail show the sale-rate/sold-per-day columns, sort options and stat card (snapshot estimate, empty
   until the house has history), and Wowhead
   links and tooltips use Wowhead's `/forever` section. Reload `/en` with a Forever house selected: the toggle starts on Forever.
   On **MoP Classic** the list shows Classic realms by name and the header chip "MoP Classic · Realm"
   (`/en/eu/classic-everlook`):
   auctions show the expansion filter (Vanilla–MoP), the sale-rate/sold-per-day columns, MoP Classic Wowhead tooltips, no Crafting nav
   entry, and `/en/eu/classic-everlook/crafting` redirects to the auctions.
2. **Auctions / market browser** (`/en/:region/:realm/auctions`): search, filters, sorting, paging, empty results,
   one row per item variant (same name, different variant label and price),
   query params survive reload and back/forward. From 1024 px the filters sit beside the search field as
   dropdowns (one per option list, one "Ranges" dropdown for the min/max fields, toggles for yes/no filters); below
   that a Filters button opens a drawer. Active filters show as removable chips. Price is one line with a "below typical" chip for
   underpriced listings (typical price range in the tooltip), with 24h price and quantity changes. Check 1440, 1024, 768 and
   375 px: no horizontal scroll, rows become compact cards below 900 px. From 1680 px a clicked item opens beside
   the table instead of in the modal (Escape or the close button closes it; switching page closes it).
3. **Item detail** (`/en/:region/:realm/item/:itemId`): one detail request per item (no Realm/Region toggle; the
   header names the market), section links scroll, price history switches between Hourly, 14, 30 and 90 days,
   a crafted item shows Crafting (reagents link to their pages, profit/ROI chart with a dated tooltip, best time to
   sell) and a reagent shows "Used in". Hover item icons and names, chart points and heatmap cells: the tooltip sits
   above every panel and stays on screen near the edges. Legacy `auctions/item/:itemId` link still lands correctly.
4. **Crafting** (`/en/:region/:realm/crafting`): recipe costs, profit, filters; legacy `crafting/:recipeId/:itemId`.
   Sorted by profit (highest first) by default; recipes without a listing are hidden until the "Include recipes
   without a listing" filter is ticked; the item cell carries profession, recipe, variant and the "Not selling"
   tag; Quantity, 24h and ROI columns appear as the window gets wider; same filter
   layout, chips and card view as the auctions.
4a. **Dashboards** (`/en/:region/:realm/dashboards`, first nav item; Admin stays last): one list, own dashboards
   first (their order), then the defaults with a "Default" badge; no realm line (the nav shows it). Anonymous sees
   the defaults and a "Sign in to save or copy dashboards" panel; each card's "⋯" menu has Open and "Sign in to
   copy". Signed in: New dashboard → editor (title, tags, Public, source; Save, Back and "Unsaved changes" sit beside
   the title). A new rule starts as "Price <" with "Not applied yet" under it and is left out of the live result
   until a value is typed; each rule is one line (Field | condition symbol | value or "% of" | Compare to: "An amount"
   or a column), gold rules hint "12g 50s"; problems say what to enter. Reopen a saved dashboard: value rules load
   as values (not "100 % of …"). The live result is sticky on desktop (count stays visible); on a phone a "Show result
   (n)" bar jumps to it. Save returns to the page with the card focused and a "Saved" toast. Card menu: Open, Copy,
   Edit, Make public/private, Hide/Unhide (defaults too; Show hidden lists them), Move up/down (also drag the handle),
   Delete (app dialog, Cancel focused). Empty dashboards (no rows, or "Doesn't work on …") drop out once their rows
   load; "Show empty (n)" lists them again and survives a reload; a just-saved empty dashboard stays listed. Toasts
   confirm each action; no announcer text is visible on the page. Cards show item + 2 values, 5 rows, no inner
   scrollbar; the page has one scrollbar at 1440/1024/768/375. A dashboard whose rules can't run shows "This dashboard
   has rules that can't run here" (with Edit the rules for the owner) instead of "No items match". `dashboards/public`
   lists published defaults too (Default badge; a hidden default offers "Add to my dashboards"); search, tag chips,
   source and the selected panel keep their query params; `dashboards/:id` pages all rows and keeps the dashboard as
   tab title after paging. On a MoP Classic realm crafting cards say "Doesn't work on MoP Classic" and the editor's
   Crafting source is disabled. Leaving the editor with unsaved changes opens the app's "Discard changes" dialog.
5. **Login** (`/en/login`): sign-in with a test account, wrong password message, forgot-password screen (don't
   complete a reset on a shared account), sign-out. Return-to after login (`/login?returnTo=`).
6. **Profile** (`/en/profile`, `/en/profile/professions`): sign out from the **Session** card; add a character
   with the region and realm selects and **Look up character** (Blizzard lookup; ask the user for a real
   character name, an unknown name must show "No character with that name on this realm"), then **Add
   character**; profession allocations save and reload; leaving with unsaved changes triggers the
   pending-changes guard.
7. **Admin** (`/en/admin/...`, admin account): status console (charts in local time; performance charts show the
   chosen range (1 h / 6 h / 24 h) straight after a reload; route and SQL tables fill while other pages are used; Reset statistics empties
   them but keeps the charts; Database and storage section; the mini monitor toggle shows a corner widget on every
   page), analytics (Overview and Experience tabs fill after browsing a few pages; range toggle; the browser's
   `/api/analytics/events` requests carry no new cookie and no new storage keys appear; the **Visitors in the mini
   monitor** toggle adds a visitors part to the corner widget, sharing one card with the server part when both are on), users, auction houses
   (delays as "min / avg / max", "Over 2 h away" tag on far-off updates), expansions, items, recipes, profession
   talent trees, dashboards (last admin side-nav item: table with Order up/down, Works on chips, Published/Draft,
   Rows on the selected realm; New default and Edit open the shared editor; beside the title "Test on" (realms and
   houses of the selected region grouped Retail / Forever / MoP Classic, info icon), Back and Save; the live result
   follows the chosen realm; Publish/Unpublish flips the status (buttons named with the dashboard title); Delete opens
   the app dialog; a failed reorder reloads with a toast). On items, recipes and auction houses, the Retail/Forever selector defaults to the selected realm and switches the
   list. Read-only checks unless the user approved changes; never run destructive SQL.
8. **Privacy** (`/en/privacy`, linked from realm select): readable as anonymous, translated in other locales.
9. **Locales:** switch language in the UI; serve `-c de` if needed (`bunx ng serve -c de`, `/de`) and look for
   untranslated fragments, overflow and truncated buttons.
10. **Accessibility spot checks:** keyboard-only through one full flow, visible focus, dialog focus trap and return,
   form errors announced, page titles change per route.
11. **Responsive:** `resize_window` `mobile` on the market browser and item detail; reset to `desktop` afterwards.

## 5. Access-leak checks (required when admin or profile code changed)

- As **anonymous** and as a **signed-in non-admin**, in the browser tab: `fetch('/api/admin/status')` (and any admin
  endpoint the change touched) with `javascript_tool`, read-only. Expect `401` (anonymous; `403` when the backend
  runs without `WAE_COGNITO_ISSUER_URI`) / `403` (non-admin), never data.
- Admin navigation is hidden for non-admins; opening `/en/admin/status` directly redirects to `/login?returnTo=…`
  or shows a forbidden state, without flashing admin data.
- Another user's profile data: changing an id in a profile URL or request must answer `404`, not someone else's data.

## 6. Log format

Write to `docs/manual-tests/<YYYY-MM-DD>-<scope>-gui.md` (template in `docs/manual-tests/README.md`):

```
| # | Area | Step | Friction | Severity | Suggestion |
```

- **Severity:** `blocker` / `major` / `minor`, plus `(bug)` for defects and `(investigate)` when not reproduced.
  Good things get `—`.
- **Bugs:** include evidence: console error, HTTP status, `correlationId`, backend exception, file:line.
- **End sections:** accounts used (roles only, no credentials), access-leak results, coverage table, top 10 to fix
  first, what worked well, not covered and why.
- **Corrections:** if a row turns out to be a misread, delete it.

## 7. Report

Leave the log uncommitted unless asked. Give the user the coverage summary, the top issues with evidence and the
blockers that stopped parts of the run, then offer to fix findings or draft GitHub issues (filing only after they
confirm). Stop the servers you started.

## 8. Keeping this skill current

- When a PR adds or changes a user-facing flow (a new **Product** bullet in `AGENTS.md`, a new route in
  `app.routes.ts`, a new admin page, a login step), update section 4 in the same PR and bump "Last verified".
- After every run: fix steps that no longer match the UI, move new browser-driving lessons into section 3, and
  delete advice that is obsolete.
- The docs reviewer (`wae-review-docs`) flags PRs that change user-facing flows without touching this skill.
