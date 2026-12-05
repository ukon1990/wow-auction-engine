# WoW Forever API reference

How the Blizzard Game Data API exposes WoW Forever auction houses and how the backend models them. Observed by
probing the live API (December 2026); the house map is community-sourced, so recheck it when Blizzard adds houses.

## Namespaces

| Kind | Namespace |
| --- | --- |
| Dynamic (rulesets, auctions) | `dynamic-forever-{region}` |
| Static (items, media, professions, skill tiers, recipes) | `static-forever-{region}` (resolves to the versioned build) |
| Profile | `profile-forever-{region}` |

`BlizzardApiSupport.dynamicNamespace/staticNamespace/profileNamespace(region, GameVersion.FOREVER)` build them.
Static endpoints work as on retail, but item ids collide with retail ids and carry different data, so the catalogue
is keyed by `(id, game_version_id)`.

`static-forever` is incomplete: many vanilla items listed on Forever auction houses (for example 13062) answer
404 there but exist in Classic Era (`static-classic1x-{region}`), so `ItemApiClient` asks Classic Era after a
Forever 404 and stores the item as Forever. Some ids (2847xx–2882xx) exist in no namespace; they stay in admin Items →
Discovery as failures.

## Endpoints

- No realm or connected-realm index (404). Forever has no realms, only auction houses per ruleset and faction.
- `GET /data/wow/ruleset/index` → `{rulesets: [{id}]}`. EU/US list 1, 2, 3 and 15; KR/TW list 1 and 2.
- `GET /data/wow/ruleset/{rulesetId}/auctions/index` → `{auctions: [{id, name}]}`, ids 110–125 (no 122). Every
  ruleset returns the same list.
- `GET /data/wow/ruleset/{rulesetId}/auctions/{ahId}` → retail-shaped `auctions[]`. An empty house has no
  `auctions` key. The same house is returned through any ruleset path.
- `GET /data/wow/ruleset/{rulesetId}/auctions/{ahId}/commodities` → `auctions[]` with `unit_price`, like the retail
  regional commodities, but per house.

## Rulesets and houses

Ruleset ids: PvP 1, Normal 2, RP 3, Hardcore 4, RP-PvP 15.

| Ruleset | Alliance | Horde | Blackwater |
| --- | --- | --- | --- |
| PvP (1) | 110 | 113 | 116 |
| Normal (2) | 111 | 114 | 117 |
| Hardcore (4) | 112 | 115 | 118 |
| RP (3) | 119 | 120 | 121 |
| RP-PvP (15) | 123 | 124 | 125 |

The map lives in `auction/snapshot/ForeverHouses.kt`.

## How the backend models a house

- Each house is a synthetic connected realm (one `realm`, `connected_realm` and `auction_house` row, all with
  `game_version_id = 2`). Id `regionDbId * 1_000_000 + ahId` (region rows: US 1, EU 2, KR 3, TW 4), so EU Normal –
  Alliance is `2000111`. Its commodity house is the negative id (`-2000111`). `ForeverHouses.byConnectedId` maps
  either id back to ruleset and faction.
- Realm rows: name `Normal – Alliance`, slug `forever-normal-alliance` (commodity house: `…-commodity`), timezone UTC.
- Discovery runs with the realm sync (`ConnectedRealmService.updateRealms`): it reads the ruleset index and one house
  index per region and creates houses only for rulesets in the index (Hardcore is not listed today). Unknown house
  ids are logged and skipped.
- `BlizzardAuctionApiClient` fetches a house through its own ruleset path in the dynamic-forever namespace, and
  `/commodities` for the negative id.
- `AuctionHouseSchedule` runs Forever houses in their own single-flight loop, so retail updates never wait on
  Forever downloads.

## Catalogue and retail-only areas

- Catalogue syncs (items, professions/recipes) loop `GameVersion.entries` from `staticDataRegion`; each version is
  isolated, so a failing retail sync does not skip Forever.
- Catalogue keys: `item` and `recipe` `(id, game_version_id, is_override)`, `profession` and `skill_tier`
  `(id, game_version_id)`, `item_fetch_failure` `(item_id, game_version_id)`; `recipe_reagent` and
  `recipe_crafted_output` reference `(recipe_id, game_version_id, is_override)`. The views (`v_item`, `v_recipe`,
  `v_recipe_reagent`, `v_recipe_crafted_output`, `v_auction_market_item_details`) expose `game_version_id`.
- Forever locale rows use source keys with a `forever:` prefix (`GameVersion.localeKey`); retail keys are unchanged.
- Forever skips item appearance links and modified crafting slots; its media live under `media/forever/…` in S3.
  The hourly media backfill repairs item, recipe and profession icons of every game version that the sync could
  not resolve (failures are tracked per version in `blizzard_media_fetch_failure`, V30).
- NPC portraits (`GET /data/wow/creature/{id}` → first `creature_displays[].id` →
  `GET /data/wow/media/creature-display/{displayId}`, asset `zoom`) are requested in the version's static namespace
  (`static-forever-{region}` for Forever) and stored under `media/[forever/]npc/<npcId>` in S3 (`npc_portrait`).
  Whether the Forever namespace serves creature endpoints was not probed live when this was added; if it answers
  404, every Forever NPC is recorded in `blizzard_media_fetch_failure` (`NPC_PORTRAIT`), backs off, is disabled after
  10 failures and `portraitUrl` stays null, so the pages fall back to the plain pins.
- Icons are per version, not shared with retail. In a December 2026 sample of 150 ids per version, 53 Forever items
  had no retail media at all (404), and some shared ids show a different icon (for example item 19228: retail file
  351042, Forever 134493; 1 of 150 Classic ids differed too). `modified_crafting_slot.recipe_id` has no foreign key any more (V28).
- Admin items, recipes and auction houses take a `gameVersion` query param (`retail` default, `forever`); the pages
  pre-select the selected realm's version. Retail-only: admin expansions, TSM metrics (sale figures fall back to the
  snapshot estimate, see [`auction-snapshot-storage.md`](auction-snapshot-storage.md)), crafting profile fit and admin
  crafting rules. For the admin selector, a new game version needs its `GameVersion` entry
  and the enum value in `openapi/components/parameters/game-version.yml` and the `Realm.gameVersion` schema.
- Blizzard's Forever item API answers 404 for many items listed on Forever houses; `ItemApiClient` then fetches them
  from Classic Era (`static-classic1x-{region}`) and stores them as Forever items. Ids missing from both stay in
  `item_fetch_failure` (admin Items → Discovery tab); the market list and item detail show them as `Item #<id>`.
- Market filter definitions follow the realm's data: no expansion filter when the version's items have no expansion.
- The Forever loop does not drive the stalled-update health check (`RuntimeHealthTracker`); only retail does.

## Rollout and follow-ups

- V28 rebuilds the catalogue keys listed above (item, recipe, recipe_reagent, recipe_crafted_output, profession,
  skill_tier, profession_category, item_fetch_failure). Stop the old container before the new one starts syncing:
  the old app does not know the synthetic ids or the new keys.
- Follow-up migration: drop `realm.game_build` and `auction_house.game_build` once no old version runs.
- Fixtures under `backend/src/test/resources/blizzard/forever/` are hand-trimmed probes; `bun run refresh:fixtures`
  does not regenerate them.
- The retail and Forever auction loops run at the same time, so peak snapshot heap and DB write load can roughly double
  on a regional host. Watch heap after deploy (see `production-memory-footprint.md`).
- The admin "sync professions" action refreshes the retail catalogue only; Forever is synced by the schedule.

## Comparing the houses of a ruleset

The three houses of a ruleset (Alliance, Horde, Blackwater) are siblings: `ForeverHouses.rulesetHouses(id)` lists
them and `AuctionContextService` puts the existing ones in `AuctionContext.factionHouses`. Every comparison merges a
house's realm and commodity side, and every house is shown alike: which ones a player can use depends on their
characters, which we don't know.

- Item detail returns `factionComparison`: lowest buyout, quantity, 24h change and last update per house
  (`FactionPriceRepository`).
- The market search joins the other houses' latest prices per variant (`AuctionFactionSql`) and returns
  `factionPrices` and `factionGapPercent` per row. `factionDeal=buy|sell` with `minFactionGapPercent` (default 10)
  filters, `sortBy=factionGap` sorts; other game versions ignore them.
- The frontend switches house in place (`RealmSelectionService.switchFaction`) and remembers the faction
  (`wae.preferredFaction`) for the realm picker.
- MoP Classic has one combined list per connected realm, so it has nothing to compare.
