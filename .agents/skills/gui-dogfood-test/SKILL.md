---
name: gui-dogfood-test
description: >-
    Manual GUI test of Tradewright: one agent starts the local stack, drives the app in the built-in browser
    like a real user through the Product feature areas (or one area in scope), and writes a pain-point log with
    evidence. Use for "dogfood the app", "manual test", "click through", "UX pass", "test in the browser", or to
    verify a larger UI change end to end. For several roles at once use multiuser-ui-test.
---

# GUI dogfood test

Last verified: 2026-12-05 (the characters' realms listed after the 8 visited recent realms added from code, not yet run in the browser; desktop app confirm dialog, sync conflict "This computer" with open Forever questions and the Addons page without a release added from code, not yet run; admin Items Discovery tab checked in the browser on a branch stack (Forever run, failures table, per-item Retry); admin Background "Sync jobs" table with Blizzard status chips and the header Blizzard API notice added from code, not yet run in the browser; desktop App page and restore endpoint added from code, not yet run; inactive MoP Classic realms left out of the realm picker and their "almost no auctions" note added from code, not yet run in the browser; crafting "Deposit loss (expected)" under Profit and in item detail's "Per craft" box
added from code, not yet run in the browser; World "Seen near here" sighting pins (lighter, dashed) on the World map and NPC "Where" map added from code, not yet run in the browser; Profile split into Account, Your game data, Security and Danger zone, and World "Beta" badges in the nav and on the World, NPC/object and dungeon headings, checked in the browser at desktop and 375 px; Profile "Delete all my personal data" with confirm dialog and Addon data per-import confirm dialog replacing "Withdraw all contributions", from code, not yet run in the browser; World dungeons: "Dungeons players ran…" shortcut, "Dungeons" tab with `?list=dungeons`, search results, dungeon page with mobs and drops tables and NPC "Seen in" links checked in the browser on a Forever house with temporary fake rows, empty states checked; World "Farming routes" per-loot headline, On the way list, level clamp and `?route=` cleanup from code, Places clearing the route and the level clamp checked in the browser; World "Farming routes" tab (goal Gold/Item, character level, ranked routes, `?route=` loop with numbered stops and stop cards, Clear route) checked in the browser on a Forever house with branch data; patch chips on contributed data ("Patch 1.60.1", "Includes older patches", gold "Only from an older patch (…)", none without a known patch) added from code, not yet run in the browser; World professions defaulting to the latest addon upload's, from code, not yet run; World "Your professions" chips (Skinning, Herbalism, Mining, Enchanting, Pickpocket) on the World and NPC/object pages, worth with professions, "Base …" and "+ Skinning …"/"+ Disenchant …" tags added from code, not yet run against a backend with these fields; World place list value first (coin display, AH/Vendor/Coin tags, mix bar, one "Mob · N kills · M items · x, y" line, vendors "Sells N items") and NPC portraits on pins, tooltips, list rows, the NPC page header and item sources added from code, not yet run in the browser; World pin tooltips with NPC facts and worth split, and NPC facts on the NPC page header, added from code, not yet run in the browser; Destroy section strings "Destroy · casts: N", "Yours · casts: N" and "Not enough casts for a value yet: N of 20." from code; item links with a "Class · Subclass" subtitle in admin Items, World, item sources and the detail panel, small links in reagent lists and chips, added from code, not yet run in the browser; destroy value columns, Destroy filter and sort on auctions and crafting, the item detail Destroy section and the "Prefer my own data" rename added from code; columns, card line and Destroy section checked in the browser with mocked API data, not yet against a backend with destroy yields; World search as a keyboard combobox with items and the "Where to get" item filter added from code, not yet run in the browser; World minimap build status note and faster atlas polling while building added from code, not yet run in the browser; Forever ruleset prefilled from the files and AuctionDB format 5 accepted, added from code, not yet run in the browser; World atlas minimap tiles at every zoom from code, not yet run in the browser; World flat map of every world (atlas, count bubbles, dungeon entrances, floors) added from code, not yet run in the browser; World and item maps moved to Leaflet (pan, zoom, tiles) and checked in the browser on the World and NPC pages with the single-picture fallback, tiled maps not yet seen; World pages, World and Addon data nav entries and CurseForge links added from code, not yet run in the browser; admin recipes Proposals view added from code, not yet run in the browser; sale rate and average sale price by source on item detail, the community mark in market/crafting rows and the "Prefer my own sale rates" setting added from code, not yet run in the browser; item detail sources sections and "Where to get it" map added from code, not yet run in the browser; addon data contribute/withdraw and admin Contributors page added from code, not yet run in the browser; addon data upload, Inventory/Sales/Profit tabs and the item detail "Your stock and sales" block added from code, not yet run in the browser; addon data upload added from code, not yet run in the browser; talent-tree import game version added from code, not yet run in the browser; Forever faction picker, header faction switch, drawer switch, Other factions column,; patch chips on contributed data ("Patch 1.60.1", "Includes older patches", red "Only from an older patch (…)") added from code, not yet run in the browser; admin status Background tab added from code, not yet run in the browser; phone layout (page scroll, Load more, filter sheet, item detail tabs and stat grid, "Used in" rows, header data-age badge) checked on the Android emulator and at 375 px, 768 px, 1024 px, 1440 px and 1920 px; recent realms on `/realms`, `/` redirect to the last realm and the header/drawer realm switcher checked in the browser at desktop and 375 px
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

| Process               | Variables                                                                                | Without them                                                              |
| --------------------- | ---------------------------------------------------------------------------------------- | ------------------------------------------------------------------------- |
| backend               | `WAE_COGNITO_ISSUER_URI` (JWT validation), `WAE_COGNITO_USER_POOL_ID` (admin users page) | no JWT is accepted: `/admin/**` and `/profile/**` are denied for everyone |
| frontend (`ng serve`) | `WAE_COGNITO_CLIENT_ID`, `WAE_COGNITO_HOSTED_UI_BASE_URL`, `WAE_AUTH_SESSION_SECRET`     | `/auth/login` answers `503 auth_not_configured`                           |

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
- **Header and titles:** the header shows the selected realm (desktop) and the logo links to `/` (the last realm's dashboards) and the realm name opens the recent-realms menu; page
  titles read "<page> · Tradewright". Check both after navigating.
- **Every silent failure:** check `read_console_messages` (errors) and `read_network_requests` (status codes), then
  grep the backend log for the `correlationId` from the response header `X-Correlation-ID`. Cite the error and
  file:line in the log row.

- **Phones:** below 900 px the document scrolls (not `<main>`), lists end in "Load more" and filters open as a
  bottom sheet. Check the document height grows past the viewport and nothing is wider than it
  (`document.documentElement.scrollWidth`). For a real device, boot an Android emulator
  (`~/Android/Sdk/emulator/emulator -avd <name>`), run `adb reverse tcp:4200 tcp:4200` (and `tcp:4566` for Floci
  item icons), open the URL with `adb shell am start -a android.intent.action.VIEW -d http://localhost:4200/en/`,
  and drive Chrome through DevTools (`adb forward tcp:9222 localabstract:chrome_devtools_remote`) plus
  `adb exec-out screencap -p` for screenshots.

## 4. Coverage (default order)

Work through these; mark each ✅ / ⚠️ / ❌ / ⏭️ in the coverage table.

1. **Realm select** (`/en/realms`): fresh browser `/en` → `/en/realms`; choose region and realm; deep link to a guarded
   route without a realm redirects sensibly. Reload `/en` → that realm's dashboards. Pick two more realms (one MoP
   Classic) from the header realm menu: the recent cards on `/en/realms` follow (newest first, × removes, "Clear list"),
   the section is kept and Crafting falls back to Auctions on Classic. After an addon-data upload (or in the desktop
   app once it reads SavedVariables) the characters' realms are listed after the visited ones (also with 8 visited); a realm
   removed with × or "Clear list" does not come back until visited. Phone width: the drawer realm row starts
   collapsed and expands on tap; recent cards stack in one column.
   Switch the **Retail | MoP Classic | Forever** toggle: a faction toggle appears and the list shows one row per ruleset
   for that faction as "Ruleset · Faction" (Blackwater = neutral note). The header shows "Forever · Ruleset" with a
   faction badge; its menu (and the faction buttons in the mobile drawer) opens the same page and filters on another
   house of the ruleset. On auctions, the "Other factions" column, the "Cross-faction" filter and the item detail
   "Across factions" section compare the three houses. On a Forever house the market browser,
   crafting and item detail show the sale-rate/sold-per-day columns, sort options and stat card (snapshot estimate, empty
   until the house has history; a sale rate from players' contributed sales comes first and carries the Community
   badge), and Wowhead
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
   Destroy (retail and Forever, none on MoP Classic): "Destroy value" (D/M/P letter, value, Yours/Community/
   Researched chip with a tooltip) and "Destroy margin" ("+5s 70c · 27%", green or red, sortable; the value in its
   tooltip) after Avg sold/day; below 20 casts the value cell reads "12 casts" (tooltip "Not enough casts for a
   value (12 of 20)") and the margin "—". The value column drops out first when the table gets narrow (Forever's
   Other factions column, the 1680 px pane); cards show one line "Mill → 27s 10c (+27%)". The Destroy filter
   ("Can be destroyed", "Profitable to destroy") shows as a chip "Destroy: Profitable to destroy" and survives a reload.
3. **Item detail** (`/en/:region/:realm/item/:itemId`): one detail request per item (no Realm/Region toggle; the
   header names the market), section links scroll, price history switches between Hourly, 14, 30 and 90 days,
   a crafted item shows Crafting (reagents link to their pages, profit/ROI chart with a dated tooltip, best time to
   sell) and a reagent shows "Used in". Hover item icons and names, chart points and heatmap cells: the tooltip sits
   above every panel and stays on screen near the edges. Legacy `auctions/item/:itemId` link still lands correctly.
   On retail and Forever realms (not MoP Classic), anonymous too: contributed sources (Sold by, Dropped by, From
   salvage, Taught by) show only when they have data, each with its basis (players, kills/loots, casts), plus one
   "Have Tradewright? Contribute your addon data" note linking to `/profile/addon-data` (with "No one has shared…"
   when nothing exists); their section links scroll. "Where to get it" map: zone picker nests caves/cities/floors
   under the zone, filter chips toggle pins, the map pans and zooms like the World map (below), pins show their
   name on hover, a cave/city marker on the zone switches the map, and a map without a picture shows only the list.
   Sale rate and Avg. sale price cards say their source: "· Yours" (your posts, with the community value beside
   it), "· Community" ("From N players, M posts, 30 days"), "· TSM" (retail), or "From N of M players needed."
   with a Contribute link; none on MoP Classic. Market and crafting rows mark own sale rates (person icon, "Yours")
   and community ones (people icon, "Community"), with a tooltip on hover.
   An herb, ore or disenchantable gear item shows a "Destroy" section after Crafting (section link "Destroy · casts:
   N"): heading ("Milling X", "Disenchanting uncommon armor, item level 26–30" on Forever), four stat cards
   (value per item, per cast with herbs/ore per cast, margin vs. buying, results unpriced), the results table with
   AH/Scan/Vendor chips and legend; a "Yield source" toggle ("Yours · casts: N", "Community · casts: N") when both your own and the
   community's yields exist (Yours disabled with "Your own yields show from 20 casts (N so far)." below 20); fewer than 20 casts show
   "Not enough casts for a value yet: N of 20." and no stat cards. Signed out, or without own yields or own destroys:
   "Upload your
   addon data to see your own yields." Signed in with own destroys: "Your destroys" table with "Only you see this".
   Items without yields have no section and no link.
4. **Crafting** (`/en/:region/:realm/crafting`): recipe costs, profit, filters; legacy `crafting/:recipeId/:itemId`.
   Sorted by profit (highest first) by default; recipes without a listing are hidden until the "Include recipes
   without a listing" filter is ticked; the item cell carries profession, recipe, variant and the "Not selling"
   tag; Quantity, 24h and ROI columns appear as the window gets wider; same filter
   layout, chips and card view as the auctions. Price sources: when a reagent is priced from a vendor or a
   player's scan, Mat. cost shows a summary ("2 AH · 1 vendor"), also in the card view; item detail's Crafting
   table shows an AH/Scan/Vendor chip per reagent ("missing price" when none) with a legend below it. "Destroy
   value" and "Destroy profit" (value × crafted quantity − material cost, sortable) follow ROI with the auctions'
   rules; Destroy profit appears from 1184 px, Destroy value from 1600 px; the Destroy filter works the same.
   When players contributed a deposit for the crafted item, Profit shows "Deposit loss (expected)" below it (minus
   amount, the sale rate's person/groups icon for an own/community sale rate, hover hint "Deposit × unsold postings
   per sale, from the sale rate") and the profit is already lower by it; item detail's "Per craft" box shows the
   same line above Profit.
   4b. **World** (`/en/:region/:realm/world`, Retail and Forever; no nav entry and a redirect to the auctions on MoP
   Classic): a purple "Beta" badge (tooltip "Based on data players submit; still being built and checked") sits on
   the World nav entry (header and drawer) and beside the World, NPC/object and dungeon page headings; zone list nests cities/caves/floors/dungeons under their zone with place counts; `?zone=<mapId>` deep
   links; basis chips (players, kills, node loots, value per kill); kind chips hide pins and list rows. The map
   (Leaflet) is one flat map of every world and flies to the zone on load; zooming and dragging never switch maps:
   far out, continent minimap tiles on the world/cosmic art (unbuilt continents keep the art and appear after a few
   minutes; meanwhile a status note on the map says "Building the minimap of <map>: N% (about M minutes left)" or
   "Waiting to build …", with "N more maps …" and "The first time takes a while; the map updates on its own", and it
   disappears once the tiles are built) with a count bubble per continent or zone (clicking flies there); closer, pins of the zones in view
   and "Name · dungeon · N places ›" entrance markers. NPCs with a portrait (fetched in the background after their
   data is contributed, so new NPCs show circles at first) are round pictures ringed in the kind's colour, sized like
   the circles. NPCs only sighted (addon `seenPlaces`, where the player stood) show lighter pins with a dashed ring,
   and their tooltip and card start with "Seen near here" (also on the NPC page's "Where" map tooltip). Panning to
   another zone changes the heading, place list and
   `?zone=` without a new history entry; picking a zone in the list or search flies there. A dungeon (marker, list,
   "Dungeons and floors" chip or `?zone=<id>`) opens as its own map with floor buttons and "‹ Back to <zone>", which
   returns to the flat map where it was. Drag pans, the wheel only zooms (around the cursor) after the map is
   clicked or focused, so page scrolling over it is not caught; pinch zooms on touch; +/− buttons, "Reset view"
   (whole world), and with keyboard focus (gold ring) arrows pan and +/− zoom. Pins keep their size while zooming,
   show a tooltip on hover (name · role, "<title>", "Level 10–12 · Rare elite · Beast (Wolf) · Skinnable", coloured
   "Alliance: hostile"/"Horde: neutral" chips, big gold worth "per kill" with "(coin … · vendor … · auction …)", and
   "N kills · drops M items · seen by P players · up to K at once"; facts nobody saw are left out) and are not tab
   stops; clicking one shows a card with the same details and "Open NPC page";
   Place list rows (buttons, Tab and Enter work): portrait or kind dot, name, one quiet line "Mob · 10 kills · 4
   items · 17.5, 70.5" (vendors "Vendor · x, y", trainers "Trainer · trains players · x, y"), on the right the worth
   per kill/loot as gold/silver/copper with small AH / Vendor / Coin tags (zero parts left out) and a thin mix bar
   below; vendors show "Sells N items" instead. "Best value here" sorts the list (by worth with professions).
   "Your professions" chips under the basis chips (Skinning, Herbalism, Mining, Enchanting, Pickpocket; pressed =
   counted, starting from the saved choice, else the professions of the latest addon upload for that game version,
   else the profile's professions, else none) refetch the places on toggle;
   with any applied part, rows, tooltips and cards show the worth with professions big, "Base …" small, secondary
   "+ Skinning …"/"+ Disenchant …" tags (zero parts left out) and a secondary segment in the mix bar. Signed in, the
   choice is saved to the profile after about a second (survives reload and other browsers); anonymous, it stays in
   this browser. Search (2+ characters) shows NPCs, objects, zones and items as you type, as a
   combobox: ↓/↑ move across the groups (wrapping), Home/End jump, Enter opens the active result, Escape closes and a
   second Escape clears, Tab leaves, clicks still work. Picking an item keeps the World page, adds `?item=<id>`, flies
   to the zone with most of its places, shows only the places that drop or sell it (pins and list, also when
   switching zones) and a "Where to get <item> ×" chip whose item link opens the item and whose × shows all again.
   "Farming routes" (beside "Places" above the list) asks for routes only when opened: Goal Gold/Item (Item without a
   picked item says to pick one in the search; with `?item=` it reads "Route for <item>" and is preselected),
   "Character level" (kept in this browser, `tw.world.level`; 150 becomes 100), then up to 10 routes best first, each
   with map name, Good/OK/Few loots chip, the headline per loot (coins for gold; for an item, items per loot and
   "· N% chance"), then "Est. … / h" (coins or a number) · "N min per lap · N stops · N kills per lap · N loots from N
   players", patch chip, and the "Estimate based on submitted data…" note. Picking one adds
   `?route=<mapId>&zone=<mapId>`, flies the map to the loop (dashed closed line, numbered stops, small pins of the
   "On the way" targets; place pins and kind chips hidden), and lists the stops (numbered buttons open the stop's card
   on the map with NPC/object links) and, when there are any, "On the way": mobs or nodes of the other kind on the map,
   linked, with worth per loot, not counted in the route. Reloading the URL restores it with the tab open; "Clear
   route" or "Places" drop `?route=` and bring the places back, and a `?route=` map without a route is dropped.
   Loading, error and "No routes yet" states; usable with the keyboard alone.
   Dungeons: the "Dungeons players ran, with value per run ›" button under the intro opens the "Dungeons" tab (third
   beside "Places" and "Farming routes", `?list=dungeons`, kept on reload) and scrolls to it: a "Search dungeons"
   field filtering by name, then a table sortable by Dungeon, Runs and Value per run (default, most valuable first):
   name or "Instance #<id>" linking to the dungeon page, "N players · N mobs per run · Level a–b" and the patch chip,
   value per run with "Base …" and "+ Skinning …" parts. Loading, error, "No one has shared dungeon runs…" and "Nothing
   found." states. World search lists matching dungeons last, under "Dungeons"; picking one opens its page.
   Dungeon page (`world/dungeon/:instanceId`): "‹ World" back to the Dungeons tab, chips "N runs · From N players · N
   mobs per run · Level …", patch chip, "Value per run" with parts, "Your professions", the "Values are based on data
   players submit…" note, a Mobs table (portrait, NPC link with the place tooltip on hover/focus, NPC facts, Met per
   run ("—" when the game hid them), Looted per run, Value per kill, Value per run; sortable) and a "Drops per run"
   table (item link, Way Kill/Gather/Pickpocket, Per run, Value per run; sortable). Unknown ids say "No one has shared
   runs of this dungeon yet."; tables scroll sideways on phones without a page scrollbar.
   NPC and object pages
   (`world/npc/:id`, `world/object/:id`): header with the NPC's portrait when it has one, the NPC facts (title, level line, reaction chips; no faction of
   the players who saw it), chips incl. "up to K at once" and Wowhead link (NPCs), "Seen in" dungeon links (NPCs met in
   dungeons), one Drops table per way of looting
   (kill, pickpocket, skinning/gathering, object, fishing) with value per kill/loot and its coin · vendor · auction
   split, AH/Vendor tags per item, the same "Your professions" chips with "With your professions …", "Base …" and
   "+ <profession> …" chips for mobs and objects with a value, Sells and Trains tables, a small Where map; an unknown id shows the contribute note.
   Contributed statistics say which game patch they come from: a quiet chip "Patch 1.60.1" (current patch only),
   "Includes older patches" (tooltip and screen-reader text: not enough current-patch data yet), or a gold warning
   "Only from an older patch (1.59.2)"; no chip when the backend sends none or no patch is known (data from before
   builds were uploaded). They show in the NPC/object page header and each
   Drops table header, World pin tooltips and cards (list rows show only the red warning), item detail "Dropped by"
   and "From salvage" rows, the Destroy section next to the yield source (community) and the community sale rate
   caption (community values only, not next to your own).
   Every contribute note (item sources, sale stats, World, addon data upload intro) has "Get Tradewright on
   CurseForge" opening in a new tab. Signed in, "Addon data" sits in the nav just before Admin.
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
6. **Profile** (`/en/profile`, `/en/profile/professions`): `/en/profile` has the sections **Account** (email with
   **Sign out** beside it), **Your game data** (Profession profiles and Addon data link cards side by side),
   **Security** (change-password form) and a red-bordered **Danger zone** last; from 1024 px Account and Security
   sit left of Your game data with the Danger zone full width below, on a phone they stack in that order. Sign out
   from **Account**; add a character
   with the region and realm selects and **Look up character** (Blizzard lookup; ask the user for a real
   character name, an unknown name must show "No character with that name on this realm"), then **Add
   character**; profession allocations save and reload; leaving with unsaved changes triggers the
   pending-changes guard. **Addon data** (`/en/profile/addon-data`): pick a Tradewright SavedVariables folder
   (ask the user for one; never copy their files), check the detected game version and characters, choose the
   ruleset per Forever realm (only realms whose characters lack a ruleset in the files or disagree are asked), upload with the private switch on and contribute off (progress shows three parts).
   Under the private switch, **Prefer my own data** (sales and destroys) is ticked by default; toggling it saves at once with a
   "Setting saved." toast and survives a reload.
   Then the **Inventory**, **Sales and purchases** and **Profit** tabs (`/inventory`, `/sales`, `/profit`; the
   Retail/Forever toggle stays in the URL across tabs): stat cards, item search and character filter, "No price"
   rows, kind chips with counts, period select and pagination (no buyer names anywhere), profit cards by source,
   the gold-per-day chart (axis titles, legend) and the by-item table. On an item you hold or traded, item detail
   shows "Your stock and sales" with "Only you see this" (hidden when signed out or without data). Without an
   import of that game version the tabs show a link to Upload. Upload again with contribute on (progress shows one
   more part; a Forever folder with scans whose characters do not share one ruleset and faction asks "Which
   auction house did you scan?" and keeps Upload disabled until answered), then delete an import from the history (confirm dialog with Cancel focused and a red Delete; the
   contributed data stays, and the note under the history links to Profile). Finally, on `/en/profile`, **Danger
   zone** → **Delete all my personal data**: the dialog lists what goes (characters, inventory, ledger and sales,
   income, salvage log, upload history, addon settings, every game version), says contributions stay unlinked and
   that it cannot be undone; Cancel changes nothing, Delete all shows a toast and Addon data then has no imports.
   **App view (desktop app only):** `/en/app` in a normal browser redirects to `/` and the header has no App | Website
   switch. To test it, run the desktop app against the local frontend (`cd desktop && TRADEWRIGHT_HOME=<scratch>
   TRADEWRIGHT_URL=http://localhost:4200/en/app TRADEWRIGHT_DEBUG_PORT=9333 ./gradlew run`; drive the page over the
   DevTools port; give it a fake WoW folder in a scratch directory, never your real one). Signed out every page but
   sign-in and privacy goes to `/login` and the switch is greyed out. Signed in: first run lands on `/app/setup`
   (WoW folder, addons, synced account); the header's App | Website switch (Ctrl+1/Ctrl+2) and sync chip;
   Website returns to the last site page; `/app` Overview, `/app/sync` (switches, Sync now, Restore, history),
   `/app/market-data` (houses, Add a realm), `/app/addons`, `/app/settings`; long folder paths shorten in the
   middle with a copy button; a conflict (both computers changed) opens "Choose which data to keep" on any page. "This computer" with
   Forever ruleset questions still open must not bring the conflict back on the next start. Turning sync or
   contribute on saves without a prompt; turning "start with your computer" on and installing an app update ask in
   the app's own dialog (site colours, Cancel focused, Escape = no). Addons with no published release show "No addon
   release is available yet." and no Update button.
7. **Admin** (`/en/admin/...`, admin account): status console (charts in local time; performance charts show the
   chosen range (1 h / 6 h / 24 h) straight after a reload; route and SQL tables fill while other pages are used; Reset statistics empties
   them but keeps the charts; Database and storage section; Background tab: Sync jobs table (latest run per job, click a job for its history, region status chips), map builds with progress, Continue missing, Full rebuild behind a confirm, media failures with Retry selected/Run backfill now, Scan storage fills per-bucket prefix tables; the mini monitor toggle shows a corner widget on every
   page), analytics (Overview and Experience tabs fill after browsing a few pages; range toggle; the browser's
   `/api/analytics/events` requests carry no new cookie and no new storage keys appear; the **Visitors in the mini
   monitor** toggle adds a visitors part to the corner widget, sharing one card with the server part when both are on), users, auction houses
   (delays as "min / avg / max", "Over 2 h away" tag on far-off updates), expansions, items (class and subclass as
   a "Class · Subclass" subtitle under the name, no Class column; the **Discovery** tab (`?tab=discovery`, survives
   reload) has its own game-version toggle and shows ids per source, waiting/given-up counts, the failures table
   (filter, sort, pages) with Retry per item and "Retry all N given up", and "Run discovery now" (disabled while a run
   is active), which shows "checking for missing items…", then "downloading x / y downloaded, z failed" with a
   progress bar), recipes, profession
   talent trees (the import shows the detected Retail/Forever version and refuses Classic, mixed or build-less files),
   contributors (`/addon-contributors`: hash, account, rows, last upload; **Block and remove** asks for
   confirmation, only on a test contributor the user approved),
   dashboards (last admin side-nav item: table with Order up/down, Works on chips, Published/Draft,
   Rows on the selected realm; New default and Edit open the shared editor; beside the title "Test on" (realms and
   houses of the selected region grouped Retail / Forever / MoP Classic, info icon), Back and Save; the live result
   follows the chosen realm; Publish/Unpublish flips the status (buttons named with the dashboard title); Delete opens
   the app dialog; a failed reorder reloads with a toast). On items, recipes and auction houses, the Retail/Forever selector defaults to the selected realm and switches the
   list. Recipes (Retail/Forever) has an "All recipes / Overrides / Proposals N" toggle: Proposals lists
   contributed recipes that differ from the catalogue (differs in, players, agreement, last reported); a row opens
   the field-by-field detail (catalogue struck through, game client value) with **Apply as override** and
   **Dismiss**, each behind a confirmation. Hidden for MoP Classic.
   Read-only checks unless the user approved changes; never run destructive SQL.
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
