# Multi-role test: full UI/UX pass, 2026-11-30

Branch `master` at `7d41f08`. Second stack started next to the user's own one: backend `:8090`
(`APP_SCHEDULING_ENABLED=false`, so it does not double-sync the shared `dbo` schema), frontend dev server `:4210`
(`BACKEND_ORIGIN=http://localhost:8090`). Data: EU realms synced, Draenor used throughout (24,922 market rows,
10,244 crafting rows). Viewport 1440×900 unless noted.

Roles and origins: anonymous `anon.localhost:4210`, admin `localhost:4210` (signed in by the user in the browser
pane; the agent does not type passwords). No separate ordinary-user account was used; the built-in browser refused
`127.0.0.1`, so a third origin would need another `*.localhost` host.

**Covered:** realm select, market browser (search, sort, paging, reload), item detail (modal and full page, bad
id), crafting (sort, row detail), login / create-account screens (client side only), anonymous deep links and API
leak checks, mobile width on the market browser, locale switch, logs. Admin (second pass): every admin page
read-only (status, users, auction houses, expansions, items incl. edit drawer opened and closed, recipes, talent
trees), profile, professions (character lookup with a made-up name, nothing saved), sign-out and back button,
session isolation between origins.
**Not reached:** ordinary non-admin user (admin-page `403` and hidden admin menu for a real user), concurrent edits,
admin write actions (none approved), pending-changes guard on professions (needs a saved character),
change password, real sign-up/reset, translated UI (dev server serves `en` only).

## High

| # | Area | Problem | Repro / evidence |
| --- | --- | --- | --- |
| H1 | Backend / security | Blizzard OAuth access token is logged in full at INFO on every refresh. AGENTS.md: "Never log tokens". Production log shipping would hold live tokens. | `integration/blizzard/AuthService.kt:67` → `LOG.info("Token refreshed successfully. Access Token: ${response.accessToken}")`; seen in backend log at startup. |
| H2 | Crafting | Sorting by Profit (the obvious "what should I craft" action) is useless: the top of the list is all 9,999,999g joke listings with 1 on the AH and 0% sale rate (ROI 847,875%). | `/en/eu/draenor/crafting` → click PROFIT. Rows: Khorium Band of Shadows, Khorium Band of Leaves, Arcane Khorium Band… all 9,999,999g buyout. Needs outlier handling (use p25 / min sale rate / min quantity default) or a "sellable only" filter on by default. |
| H4 | Admin / auction houses | 92 of 93 realm auction houses are parked: updated 10/8/26, **next update 1/23/27**. Their delay reads `153831 / 153831 / 120` (min / avg / max), so min and avg are larger than max. HEAD `7d41f08` caps the min delay, but only when a house next updates successfully, which for these rows is January, so existing data never heals. `avgDelay` is still uncapped. | `/en/admin/auction-houses`, sorted by Next update: first row is Commodity (today), the next 24 are all `1/23/27`. `AuctionHouseService.kt:80-85,108`. Needs a one-off repair (reset `next_update` where it is far in the future, or recompute on startup) and a cap on avg; the page should flag "next update > 2 h away" in red. |
| H3 | Global shell | No visible realm anywhere and no way back to realm select from the header. The logo/title is not a link; the only route back is the breadcrumb on the item page, and its "EU" crumb points at the realm, not the region. | `read_page` on any page: no link to `/en`; breadcrumb `EU` → `/en/eu/draenor` (same as `Draenor`). |

## Medium

| # | Area | Problem | Repro / evidence |
| --- | --- | --- | --- |
| M1 | Icons (all detail views) | Most card icons render as plain empty circles: Copy link, Open page, Region price, Price spread, Item info, Current listings. `ee-symbol-icon` only knows ~35 names and its `@default` draws a circle. | Item modal: icons `link`, `open_in_new`, `info`, `receipt_long`, … → `ethereal-ui/src/lib/components/primitives/symbol-icon.component.ts:186`. Add the missing glyphs, or fail loudly in dev. |
| M2 | Header | "Last modified" text is wrong in all states: on the realm picker it reads `Last modified:` with nothing after it; with a realm it shows the same time twice (`30/11/2026, 15:22 - 30/11/2026, 15:22`). The condition is inverted: both times are joined when they are *equal*, only the AH time is shown when they *differ*. | `src/app/app.ts:85-98` (`isSameTimeForRealmAndCommodity() ? both : auctionHouseText`). Hide the line without a realm; label the two times (realm / commodities) when they differ. |
| M3 | Header | Settings and Analytics icon buttons do nothing (no handler, no link). They look like primary actions. | `ethereal-ui/.../shell/top-nav.component.html:83-85`. Hide until implemented. |
| M4 | Item detail | Price spread shows P25 `—` and P75 `—` while the table row for the same item shows p25/p75 values (Spectral Flask of Power: table p25 37g55, p75 38g; detail P25/P75 empty). | Market browser `?query=flask` sort by sale rate → open Spectral Flask of Power. |
| M5 | Item detail | Charts with little history render as empty axes with no message (Daily market: no line at all; Hourly: one dot at the far right). Hourly x-axis labels are rotated and crowded. No legend explaining left axis (quantity) vs right axis (price). | Spectral Flask of Power modal → Daily market / Hourly market. Add "Not enough history yet" empty state and a legend. |
| M6 | Market browser | Crafted reagents with several quality ranks show as identical rows ("Flask of Alchemical Chaos" twice, both COMMON, different prices). No rank shown. | `?query=flask&sortBy=saleRate&sortDirection=desc&page=1`. Show rank badge/tier icon. |
| M7 | Market browser | Subclass filter is a flat list with duplicated names (Alchemy ×2, Inscription ×4, Enchanting ×4, Other ×4) and does not narrow by the chosen Class. | Deep Filters → Subclass. Group by class or depend on Class selection. |
| M8 | Crafting | Clicking a recipe opens the generic item modal; the reagent breakdown (the thing a crafter wants) is the last section, below three charts. | Crafting → any row → scroll to "Crafting". Move breakdown to the top for the crafting entry point. |
| M9 | Tables (desktop) | At 1440px wide, item names, Class and headers are truncated (`"Adorable Ascended" C…`, `Miscellan…`, `AVG SOLD…`, `PROFESSI…`, `MAT. CO…`); crafting needs horizontal scroll and ROI is clipped (`847,875.…`). The table sits in a small inner scroll box showing ~6 rows. | Screenshots of `/auctions` and `/crafting` at 1440×900. |
| M10 | Login | "Password is required" is shown on first load before the user has touched anything (both Sign in and Create account tabs). Email has no required marker and empty email shows no error. | `/en/login` fresh load. `login.page.ts:61-69` (`email()` without `required`, errors not gated on touched/submit). |
| M11 | Sign up | Password rules are validated only in `reset` mode, not `signup`; users learn the Cognito policy only after a rejected submit, and the rules are not shown up front. | `login.page.ts:70-78` (`if (this.mode() !== 'reset') return undefined`). |

| M12 | Admin / status | Status page shows infra metrics only (threads, JVM, CPU, table sizes). Nothing about the app: sync job state, last snapshot per auction house, stuck houses (see H4), `item_fetch_failure` count (114 rows). H4 was only visible on a different page. | `/en/admin/status`. |
| M13 | Admin / status | Chart times are an hour behind the "Last updated" time (`Last updated: 16:21:55`, x-axis `15:21`), i.e. UTC vs local. All 20 x-axis ticks read `15:21` with 3 samples. The Threads gauge is drawn full and pink/red at 20 of 21 "max used", which looks like an alert but is normal. | `/en/admin/status`. |
| M14 | Profile / professions | Adding a character asks for a free-text **Region** and **Realm slug**. Users don't know slugs, and the app already has the realm list. Lookup errors appear in the right-hand panel, away from the form. | `/en/profile/professions` → `+`. Use the realm picker (default to the selected realm). |
| M15 | Profile | Sign out lives inside the "Change password" card next to "Update password", and that is the only place it exists. The header account button has no menu. | `/en/profile`. |

## Low

| # | Area | Problem | Repro / evidence |
| --- | --- | --- | --- |
| L1 | Realm select | Realm cards are links with no accessible name (`link [ref] href="/en/eu/aegwynn"` with empty name). | `read_page` on `/en`. |
| L2 | Login | Email input has no accessible name (label not associated). | `find "email"` → `textbox type="email"` without name. |
| L3 | Realm select | Realm list lives in a small nested scroll box; "Aggra (Português)" is labelled English; every realm shows `Europe/Paris`, which adds noise. | `/en`. |
| L4 | Header | Anonymous visitors see an "Open profile" account button (both branches of `accountLabel` are the same string, `app.ts:119-124`). Should read "Sign in". | `/en` as anonymous. |
| L5 | Navigation | The AUCTIONS nav item loses its active underline as soon as a query param is added (`?query=flask`). | `/auctions` vs `/auctions?query=flask`. |
| L6 | Page titles | Titles are generic (`Auctions`, `Item`, `Crafting`, `Login`), no item or realm name and no app name; SSR first paint is "The Ethereal Exchange" then changes. | Tab titles during the run. |
| L7 | Item page URL | "Open page" produces `?bonusKey=&modifierKey=&petSpeciesId=-1&scope=commodity`; empty and sentinel params make the shareable link noisy. | Spectral Flask of Power → Open page. |
| L8 | Item page | "Crafted by recipes: 1" / "Used as reagent: 1" are plain numbers, not links to the recipes. | Item info card. |
| L9 | Errors | Unknown item id shows a generic "Could not load this item" (backend says 404); unknown realm slug silently redirects to `/` with no message. | `/en/eu/draenor/item/99999999`, `/en/eu/notarealm/auctions`. |
| L10 | Default sort | Market browser and crafting default to Item A→Z, so the first page is quoted junk items (`"01000010"`) and recipes with no data (all dashes). Sale rate / profit desc would be more useful. | First load of both pages. |
| L11 | Mobile | Market browser card list is fine (no horizontal scroll) but sits in a short inner scroll area (~1.5 cards visible); "Last modified" text crowds the header. | 375×812. |
| L13 | Admin / auction houses | The Delay column header is truncated (`DELAY (MIN / AV…`) and numbers are raw minutes (`153831`). Row actions are behind an icon that renders as a circle (M1). | `/en/admin/auction-houses`. |
| L14 | Formats | Three different date/number formats: header `30/11/2026, 15:22`, admin tables `5/6/26, 9:16 PM`, table sizes `2 706 304` (space grouping in English). | Header, `/admin/users`, `/admin/status`. |
| L15 | Admin / expansions | A Delete button sits next to Edit on every built-in expansion (Vanilla … Midnight). It's easy to misclick on core reference data. | `/en/admin/expansions`. |
| L16 | Admin / talent trees | "Region" is a free-text box (`eu`); the native file inputs use the OS language ("Velg filer") inside the English UI. | `/en/admin/profession-talent-trees`. |
| L17 | Admin / items | Edit drawer: Class/Subclass selects are editable without an "override" checkbox, unlike the other fields; Level fields are blank instead of showing the base value as placeholder. | Items → Edit on Worn Shortsword. |
| L18 | Admin menu | Expansions, Recipes and Profession talent trees icons render as circles (M1); Users and Auction houses share an icon. | Admin dropdown. |
| L19 | Session | After sign-in the tab title stays "Login" on the home page; sign-out gives no confirmation toast. | Sign-in → `/en`; Profile → Sign out. |
| L20 | API | `GET /api/profile/characters/{id}` answers Spring's default `405` JSON, not `application/problem+json`. | `fetch('/api/profile/characters/1')`. |
| L12 | Price cell | In crafting Buyout, the `p25`/`p75` labels wrap onto their own lines and collide with the values. | Zoom on Buyout column, profit sort. |

## Access-leak checks (anonymous)

| Check | Expected | Actual |
| --- | --- | --- |
| `GET /api/admin/status` | 401 | 401, empty body ✅ |
| `GET /api/admin/users` | 401 | 401 ✅ |
| `GET /api/profile`, `/api/profile/characters` | 401 | 401 ✅ |
| `/en/admin/status` deep link | redirect to login, no admin flash | → `/en/login?returnTo=%2Fadmin%2Fstatus` ✅ (no "sign in to continue" message, though) |

## Session checks (admin)

| Check | Expected | Actual |
| --- | --- | --- |
| Admin signed in on `localhost`, `/auth/me` on `anon.localhost` | 401 | 401 ✅ origins isolated |
| `GET /api/admin/status` as admin | 200 | 200 ✅ |
| `GET /api/profile/characters` as admin | own list | `200 []` ✅ |
| Sign out, then `/auth/me` and `/api/admin/status` | 401 | 401 / 401 ✅, no cookies left |
| Back button after sign-out | no private data | → `/en/login?returnTo=%2Fprofile` ✅ |

## What went well

- Market search is fast and debounced; search, sort and page all go into the URL and survive reload.
- Item detail modal with "Copy link" / "Open page" is a good pattern; current listings table is clear.
- Crafting reagent breakdown (qty, unit, line total, profit, ROI) is exactly the right information.
- Mobile market browser switches to a readable card layout with a Filters button and no horizontal overflow.
- Anonymous access control is tight; no admin or profile data reachable.
- Admin pages are consistent (filters, Apply/Reset, labelled row actions with tooltips); the destructive talent-tree
  import is clearly warned.
- Sign-out is clean: cookies cleared, APIs 401, back button lands on login with `returnTo`.
- Logs are clean apart from the token line: correlation ids on every request, no backend errors during the run.

## Setup friction

- No `backend/.env.local`; env vars come from the shell. The skill assumes the file exists.
- Running a second backend on the same `dbo` would start a second set of scheduled syncs; `APP_SCHEDULING_ENABLED=false`
  avoids it. Worth adding to the skill.
- Signed-in roles need the user to sign in themselves in the browser pane (agent cannot enter passwords).

## Suggested next steps

1. Fix H1 (one line), unpark the auction houses and cap avg delay (H4), H2 (outlier handling for profit), add a
   realm switcher/home link (H3).
2. Fill in the missing icons (M1) and fix the header "Last modified" logic (M2); hide dead buttons (M3).
3. Rerun with an ordinary (non-admin) account to check the admin `403` path and the hidden admin menu.
