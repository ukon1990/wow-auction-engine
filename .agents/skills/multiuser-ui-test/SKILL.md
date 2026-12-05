---
name: multiuser-ui-test
description: >-
    Live multi-role UI test of Tradewright: the orchestrator plus one background subagent per role
    (anonymous, signed-in user, admin), each in its own browser tab and cookie origin, exercising the same flows at
    the same time and reporting leaks, stale data and UX problems. Use for "multi-user test", "test as admin and
    user", "role test", or after changes to auth, admin, profile or anything where roles see different things.
---

# Multi-role UI test

Last verified: 2026-12-05 (admin item discovery endpoints leak check added from code, not yet run; admin sync-jobs, Run now and Blizzard API endpoints, and public `GET /api/status/blizzard` (200 for every role, auctions area only) added from code, not yet run; desktop App page and restore endpoint added from code, not yet run; recent realms per tab added from code, not yet run; delete all personal data isolation per role added from code, not yet run; World dungeons tab, search and dungeon page per role added from code, not yet run; World farming routes per role added from code, not yet run; World profession defaults from addon uploads and the sign-in switch added from code, not yet run; World profession choice per role added from code, not yet run; World place list worth split and NPC portraits per role added from code, not yet run; World NPC facts per role added from code, not yet run; destroy values per role added from code, not yet run; World item search per role added from code, not yet run; World flat map per role added from code, not yet run; World and Addon data nav entries by role added from code, not yet run; recipe proposals admin endpoint added from code, not yet run; addon contributors admin endpoint added from code, not yet run; addon import isolation added from code, not yet run; Forever faction switch and cross-faction checks added from code, not yet run; dashboards "Show empty" toggle added from code, not yet run; dashboards and admin default dashboards scenarios (including per-user hidden defaults) added from code, not yet run; admin analytics leak check added from code, not yet run; sale-rate check on Forever and MoP Classic added from code, not yet run; Forever, MoP Classic and admin monitoring steps added from code, not yet run; last run 2026-11-30 with anonymous; admin background endpoints leak check added from code, not yet run
and admin roles on branch `fixes/various-fixes`; no ordinary-user account was available, so the user role was not run)

Nothing is committed during the run. Read [gui-dogfood-test](../gui-dogfood-test/SKILL.md) first: stack startup,
accounts, browser-driving lessons and log severity are the same and are not repeated here.

## 0. Prerequisites

- Stack running as in `gui-dogfood-test` §2, **with Cognito configured on both backend and frontend**. Without it
  only the anonymous role is meaningful; tell the user and offer a single-role `gui-dogfood-test` instead.
- Test accounts from the user: one ordinary user, one admin (Cognito `admin` group); optionally a second ordinary
  user for "other user" checks on profile data. Store them in `$SCRATCH/brief.md`; never echo passwords in chat or
  in subagent prompts (point the subagents at the file).

## 1. One cookie origin per role

The session cookie (`wae_session`, plus `wae_refresh`) is host-scoped, so tabs on the same host share one login.
`localhost` and `127.0.0.1` are already allowed hosts (`frontend/angular.json` → `security.allowedHosts`) and give two
separate origins with no setup:

| Role                   | Origin                                                       |
| ---------------------- | ------------------------------------------------------------ |
| admin                  | `http://localhost:4200/en`                                   |
| user                   | `http://127.0.0.1:4200/en`                                   |
| anonymous / other user | `http://anon.localhost:4200/en` (needs the extra host below) |

For more roles, add `*.localhost` hosts (they resolve to loopback). Two allow-lists apply: the Vite dev server
(`--allowed-hosts`, one flag **per host**) and the SSR engine (`NG_ALLOWED_HOSTS`, comma-separated, on top of
`security.allowedHosts`). Restart `ng serve` with both:

```bash
cd frontend && NG_ALLOWED_HOSTS=localhost,127.0.0.1,anon.localhost,user2.localhost \
  bunx ng serve --allowed-hosts=localhost --allowed-hosts=127.0.0.1 \
  --allowed-hosts=anon.localhost --allowed-hosts=user2.localhost
```

- A comma-separated `--allowed-hosts` list is parsed as a project name and fails; repeat the flag.
- Missing `NG_ALLOWED_HOSTS` gives a blank SSR page with `Header "host" … is not allowed` in the frontend log.
- `/api` goes through the SSR proxy on the same origin, so no backend CORS change is needed.
- Kill servers by port, never with `pkill -f` on a pattern that matches your own command.

## 2. Tabs and roles

- **Orchestrator (you):** plays the admin in the first tab (`preview_start {url: "http://localhost:4200/en/login"}`)
  and drives the scenario.
- **Role subagents:** spawn one `general-purpose` agent per other role in a single message, named `user`,
  `anon`, `user2`. Each one creates its own tab with `mcp__Claude_Browser__tabs_create`, navigates to its origin,
  signs in when it has an account (credentials from `$SCRATCH/brief.md`), and reports its `tabId`.
- **Shared brief** (`$SCRATCH/brief.md`), given to every subagent:
    - use only your own `tabId`; never touch another tab;
    - use the UI like a person; `javascript_tool` is for inspection only (plus the read-only `fetch` leak checks below);
    - follow in-app links; type a URL only when the step says so (deep-link and leak checks);
    - act only when messaged, one step at a time; reply in 150 words or fewer;
    - append notes to `$SCRATCH/notes-<role>.md` as
      `ISSUE [high|med|low] route: steps → expected → actual`, `GOOD …`, `UX …`;
    - **any admin-only data or control visible to a non-admin is HIGH**, and so is another user's profile data.
- **Pacing:** drive subagents with `SendMessage`, one step at a time, and ask each "did your view update without a
  reload?" when the step changes shared data.

## 3. Scenario (adapt to the change under test)

1. **Same page, different roles:** all roles open the market browser for the same realm and item. Prices, counts
   and charts match across roles; admin-only actions appear only for admin. Repeat once on a WoW Forever house
   (`/en/eu/forever-normal-horde/auctions`) and a MoP Classic realm (`/en/eu/classic-everlook/auctions`): every
   role sees the version label, the same sale-rate and sold-per-day values and (Classic) no Crafting entry. On Forever,
   every role sees the faction badge and the same "Other factions" prices, and switching faction in one tab does not
   change another role's tab. Recent realms (`wae.recentRealms`) are per browser: switching realm from one role's
   header menu does not change another role's recent list or the realm `/` opens.
   Nav: every role sees "World" on retail and Forever (none on MoP Classic) with the same zones, flat-map bubbles,
   places, NPC portraits, place list worth with AH/Vendor/Coin tags, pin tooltip NPC facts and worth, dungeon floors and NPC page values and facts, and the same item results and "Where to get" places for an item search; "Addon data" (just before Admin) appears only for user and admin, never for anonymous, also not in SSR
   HTML.
   World professions: user toggles Skinning and Mining under "Your professions", waits about 2 s (the save is
   debounced), reloads: the same chips are pressed (saved to the profile) and the worth includes their parts, while
   user2's and admin's tabs keep their own choice (or the default: professions of their latest addon upload, else
   their profile's) and anonymous starts with none pressed; anonymous toggles keep only in that browser
   (`localStorage` `tw.world.professions`) and never change a signed-in tab. Signing in or out in a tab switches the
   chips to that account's choice or the browser's.
   World farming routes: every role opens "Farming routes" on the same Forever house and sees the same ranked routes
   for the same professions and level (public data, no sign-in prompt); a `?route=<mapId>` link from one tab opens the
   same loop in the others. The character level stays per browser (`localStorage` `tw.world.level`), never per account.
   World dungeons: every role sees the same "Dungeons" tab rows, search results and dungeon page (`world/dungeon/:id`)
   for the same professions (public data, no sign-in prompt); only the value parts follow each tab's professions.
   Destroy: anonymous and user2 (no own destroys) see the same community/researched destroy values and margins on
   auctions, crafting and the item detail Destroy section; user with own destroys of the group and "Prefer my own
   data" on sees "Yours" values and the "Your destroys" table ("Only you see this"), which never shows in the
   anonymous or user2 tab. user2 runs `fetch('/api/profile/addon-data/items/<itemId>')` and sees only their own
   (empty) `salvage`; anonymous gets `401`.
2. **Admin change, public effect:** admin edits something public (an item or recipe override, an expansion range;
   only with the user's approval, and revert it afterwards). The user and anonymous tabs check when and how the
   change shows up (after reload is acceptable; note it). Do it once with the admin selector on Forever and check
   the change shows on a Forever house only.
3. **Deep links:** anonymous and user open `/en/admin/status` and `/en/profile` directly. Expect redirect to
   `/login?returnTo=…` (anonymous) or a forbidden state (user on admin), with no admin data flashed during SSR.
4. **API leak checks:** anonymous and user run read-only `fetch('/api/admin/status')`, `/api/admin/performance`,
   `/api/admin/performance/database`, `/api/admin/background/maps`, `/api/admin/background/media-failures`, `/api/admin/background/storage`, `/api/admin/background/sync-jobs`, `/api/admin/background/blizzard-api`, `/api/admin/items/discovery?gameVersion=forever`, `/api/admin/items/discovery/progress`, `POST /api/admin/background/sync-jobs/{job}/run` (send only as anonymous and user: must answer 401/403), `/api/admin/analytics`, `/api/admin/analytics/summary`, `/api/admin/addon-contributors`, `/api/admin/recipe-proposals?gameVersion=retail` and the admin endpoints the
   change touched; expect `401`/`403`, never data. User and user2 check that each other's profile characters and
   addon imports (`DELETE`/`POST …/complete` on `/api/profile/addon-imports/{id}`) answer `404`, and that
   `GET /api/profile/addon-imports` lists only their own. Anonymous gets `401` from `DELETE /api/profile/addon-data`;
   when user deletes all personal data on Profile, user2's imports, inventory and ledger are unchanged and World or
   item-source player counts stay the same.
   Restore endpoint: anonymous `GET /api/profile/addon-data/export?gameVersion=retail` is `401`; user gets their own
   upload back (`404` without one, `429` after 6 calls in a minute); user2 never sees user's characters there.
   `/en/app` redirects to `/` for every role in a normal browser (the App page exists only inside the desktop app).
5. **Sessions:** user signs out from the profile page's **Session** card; the tab can no longer reach `/en/profile`. Admin's session in the other origin is
   unaffected. Back button after sign-out does not show private data.
6. **Dashboards:** user creates a dashboard and makes it public; anonymous and user2 find it under
   `dashboards/public` (no author shown), can open it and see rows; anonymous gets "Sign in to copy", user2 copies
   it and the copy opens in user2's editor. User then edits the original: user2's card shows "The original changed"
   with Update from original. User makes it private: user2's copy banner disappears after Update fails with a
   toast, and `fetch('/api/dashboards/<id>')` answers `404` for anonymous and user2. Anonymous opening
   `dashboards/new` or `:id/edit` lands on `/login?returnTo=…`. Admin then creates a default on
   `/en/admin/dashboards` (Test on a retail realm and a Forever house), leaves it as Draft: user and anonymous do not
   see it under Defaults; admin publishes it and moves it to the top: after reload both see it first. User and
   anonymous get `401`/`403` from `fetch('/api/admin/dashboards')`. User hides a default from its card menu: it stays
   visible for user2 and anonymous; user finds it under `dashboards/public` with "Add to my dashboards", which shows it
   on user's page again. A dashboard with no rows is missing for user until "Show empty (n)" is ticked; user2's
   choice is separate (per browser). Admin deletes the test default afterwards.
7. **Concurrent edits** (when the change has editable shared state): two roles save the same record; the result and
   messages are sensible, no silent overwrite without feedback.

## 4. Known pitfalls

Dated entries; recheck and delete when fixed.

- 2026-11-30: the built-in browser pane refuses `127.0.0.1`, so the user role needs a `*.localhost` origin (for
  example `user.localhost`, added to both allow-lists) instead of the `127.0.0.1` row in §1.
- 2026-11-30: the agent does not type passwords; the user signs in themselves in each role's tab, then tells the
  orchestrator to continue.

## 5. Report

Merge the notes into `docs/manual-tests/<YYYY-MM-DD>-<scope>-multiuser.md` (template in
`docs/manual-tests/README.md`), uncommitted:

- header: branch, commit, stack, roles and origins (no credentials);
- **Covered** / **Not reached**;
- **Fixed during the run** (only if the user asked for fixes);
- issues under **High / Medium / Low** as `| # | Area | Problem | Repro / evidence |`;
- what went well, setup friction, suggested next steps.

Give the user a short summary with the High issues and offer fixes or GitHub issues (filed only after they confirm).
Stop servers and close the subagent tabs you opened.

## 6. Keeping this skill current

Update §3 in the same PR as a change to auth, roles, admin pages or profile flows, bump "Last verified", and compare
against the `AGENTS.md` **Product** list. Move dated pitfalls into §4 after each run. The docs reviewer
(`wae-review-docs`) flags misses.
