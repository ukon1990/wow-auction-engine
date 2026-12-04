# Mobile pass, 2026-12-04

Anonymous visitor, public pages only. Devices: Android 17 emulator (Chrome, 411×834 CSS px, real touch and
on-screen keyboard), plus a 375×812 iPhone-sized viewport in the desktop app's browser. No iOS Simulator (Linux
host). Commit tested: `1faf17ee`. Realms: EU Aerie Peak (Retail), EU Forever PvP Alliance.

Pages: realm select, dashboards, public dashboards, auctions (with filter drawer), item detail (Linen Cloth),
crafting, World (places and dungeons), login, privacy, nav drawer, Forever auctions and World.

No page scrolls sideways at either width. Everything below is about scrolling, touch targets and density.

## Pain points

### P1: hurts every visit

1. **The page scrolls inside `<main>`, not the document.** On every route the document is exactly the viewport
   tall (834 px) and `main.flex-1` scrolls (item detail: 770 visible of 3,307 px). On a phone:
    - Chrome's and Safari's address bars never collapse, so about 60 px of screen is lost for good.
    - iOS's tap-the-status-bar to scroll to top doesn't work.
    - Pull-to-refresh is unreliable.
    - The browser doesn't restore the scroll position on back.
2. **Auctions and crafting scroll inside a box within that box.** The card list has a fixed-height panel of its
   own, with pagination pinned at its bottom, so about 3 cards are visible. Swipes either move the list or the page,
   depending on where the finger lands.
3. **Inputs zoom the page on iOS.** Every search box, Min/Max box and login field is 14 px. iOS Safari zooms in on
   focus for anything under 16 px and stays zoomed in.
4. **Tap targets are too small.** Pagination buttons are 21×22, filter checkboxes 16×16, and the realm name in the
   header, the faction badge (75×24), the game version toggle, the item section tabs, the history range buttons and
   the dashboard "Show all" links are 20–29 px tall. Platform guidance is 44 px (iOS) and 48 dp (Android).

### P2: specific pages

5. **Item detail**
    - The section nav (Overview / Price history / Used in / Listings) wraps to two rows, is translucent, and stays
      pinned over the chart and section headings while scrolling.
    - Each stat (lowest price, quantity, sold per day, average sale price, spread, most profitable use) is its own
      full-width card, so the summary alone fills about 1.5 screens.
    - The "Used in" table is cut off on the right ("Blacksmith…" and the profit column) with no hint that it
      scrolls sideways. The profession tabs above it are cut off too ("ENGINE…").
6. **Filter drawer (auctions and crafting)** works, but has no sticky "Show N results" button. You close it to see
   the effect, and the checkboxes are 16 px. My first tap on the filter button in the browser run did nothing.
7. **The header subtitle is cut off** ("Auctions 2 months ago · Commodities 37 minu…") and pushes the realm name
   into a 20 px tall link.
8. **Forever auctions** still showed the loading skeleton ("Loading market items...") after 7 s on the emulator.
9. **Dashboards:** anonymous visitors see the drag handle on each card even though they can't reorder.
   The first paint is plain "Loading dashboards..." text, while auctions uses a skeleton.

### P3: content and polish

10. Auctions sorts by item name by default, so a phone user's first screen is quoted junk items ("01000010",
    "Beaten by the House"). Crafting opens on absurd rows (2.4M profit, ROI >9,999 %, 0 sold/day), twice.
11. Item icons are absolute Floci URLs (`http://localhost:4566/...`). That's fine for one machine, but a phone
    testing over the LAN (or `adb reverse` without 4566) shows broken images. Proxy media through the SSR origin in
    dev.
12. Realm select says "Showing 1 of 268 realms" while searching ("1 match" reads better). The header kept saying
    "Forever" after switching the toggle to Retail, until a realm was picked.
13. Up to 226 text nodes under 12 px on crafting (card labels such as "24h", "Mat. cost", "Avg sold/day").

What works well: the nav drawer (big rows, faction switch inline), the login form, privacy, World's empty state,
recent-realm redirect from `/` (`1faf17ee`), the realm search, card layout instead of tables below 900 px.

## Status after `feat/mobile-layout`

Fixed and checked on the Android emulator and in the browser at 375, 768, 1024, 1440 and 1920 px:
1 (document scrolls, sticky header, search row and item tabs), 2 (no inner list box; "Load more"),
3 (16 px text fields), 4 (44 px targets on the paginator, sort bar, chips, pill toggles, checkbox rows, header realm
menu, dashboard card links, breadcrumb), 5 (one-row item tabs with short labels, two-column stat tiles, "Used in"
as rows, wrapping profession chips), 6 (filter bottom sheet with "Show N items"), 7 (realm name plus a data-age
badge; full ages in the realm menu).

Still open: 8 (slow Forever auctions), the dashboard drag handle for anonymous visitors and its plain loading text
(9), the default sorts (10), dev media URLs (11), the realm count wording (12) and small labels (13). Inline text
links ("Forgot password?", "Back to dashboards", the privacy link) stay text-sized.

## Plan

Order by impact per effort. Each step is one small PR.

1. **Let the document scroll** (fixes 1, most of 2). In the app shell, drop the fixed-height layout below 900 px:
   `html, body` scroll, the header goes `position: sticky; top: 0`, `main` gets no `overflow`. Use `100dvh` and
   `env(safe-area-inset-*)` for anything full-height. Check that scroll-to-top on route change, item modal and
   detail pane still work.
2. **Remove the inner scroll on mobile lists.** Below 900 px the auctions and crafting card list grows with its
   content. Move pagination below the list (or switch to "Load more"), and keep the sort and filter row sticky
   under the header.
3. **16 px inputs on mobile.** One `@media (max-width: 899px)` rule in the shared input and search field styles
   (`ethereal-ui`): `font-size: max(16px, 1rem)`.
4. **Touch target tokens.** Add `--tap-min: 44px` to `frontend/Design.md` tokens. Apply it as min height and width
   to the shared button, chip, segmented toggle, paginator and checkbox (pad the hit area if the visual must stay
   small). Lint for it in Storybook.
5. **Item detail on mobile.**
    - Section nav becomes one row that scrolls sideways, with an opaque background.
    - Stats become a 2-column grid of compact tiles.
    - "Used in" becomes cards (as on auctions) below 600 px. The profession tabs become a sideways-scrolling chip row
      with a fade at the edge.
6. **Filter drawer:** a sticky footer with "Reset" and "Show N results", 44 px rows for checkboxes, and a check of
   why the first tap on "Open filters" did nothing.
7. **Header:** show only the realm name on phones and move the freshness line into the drawer (or a tap on the
   realm).
8. **Smaller fixes:** hide the drag handle for anonymous users, use a skeleton on dashboards, use better default
   sorts on mobile (sale rate or volume; crafting already hides unrealistic rows in "Profitable crafts that sell",
   so apply that floor to the default view), use "1 match" wording, serve dev media through the SSR origin, and
   look into the slow Forever auctions load.
9. **Regression check:** add a mobile project to the `gui-dogfood-test` skill (Android emulator via `adb reverse
tcp:4200` and `tcp:4566`, DevTools over `adb forward tcp:9222 localabstract:chrome_devtools_remote`) and rerun this
   pass.

Steps 1–4 are shared-component and shell changes that fix most of the list above. Steps 5–8 are per page.
