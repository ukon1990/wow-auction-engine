# Addon data export

The backend writes static files for the `Tradewright_Data` addon to S3, so the desktop app can keep the addon filled
with server data without calling the API. Retail and WoW Forever only: the addon does not support MoP Classic.

The file contract between backend, desktop app and addon is in [`desktop-app.md`](desktop-app.md) (Market file,
History file, Community file). This page says how the backend fills it.

Code: `backend/.../addon/export/`.

## Market files

`AddonMarketExportService` writes one file per auction house after the house's snapshot, hourly stats and next update time are stored
(`BlizzardAuctionService.processAuctionData` → `requestExport`). The export is queued on the background lane at
`STATS` priority, not on the auction lane; a house asked for again while its export runs is exported once more
afterwards.

- Key `addon-data/v1/<retail|forever>/<us|eu|kr|tw>/<auctionHouseId>.lua.gz` in the region's `wah-data-*` bucket;
  `auctionHouseId` is the connected realm id (negative for commodity houses, `regionDbId * 1_000_000 + ahId` for
  Forever).
- Market key in the file: `<regionNumber>:<connectedRealmId>` (Retail realm), `<regionNumber>` (Retail commodities),
  `<regionNumber>:ah<ahId>` and `<regionNumber>:ah<ahId>:c` (Forever house and its commodities); region numbers
  1 US, 2 KR, 3 EU, 4 TW.
- Rows: `<itemKey>,<minBuyout>,<quantity>,<usualPrice>,<saleRatePermille>,<soldPerDayHundredths>`, `;` between rows,
  sorted by item id, empty field = unknown.
  - `itemKey`: the item id. The backend has no item levels or suffixes, so all variants of an item share one row
    (lowest buyout, summed quantity); the addon falls back from a full item key to the bare item id. Battle pets are
    `<itemId>:0:0:<speciesId>`.
  - `usualPrice`, sale rate and sold per day use the market browser's SQL (`RecipeReagentPricingSql.MARKET_USUAL_PRICE_SQL`,
    `saleRateSql` without an own subject, `SaleMetricSql`), so they match the website.
- `updatedAt` is the epoch seconds of the house's Blizzard snapshot; the `Load` call's fifth argument is the house's
  expected next snapshot (`auction_house.next_update`, epoch seconds, `nil` when unknown). It is part of the hash, so a
  new expected time rewrites the file even when the rows did not change.
- A Retail realm house file then has one `TradewrightData.Alias("<regionNumber>:<realmId>", "<regionNumber>:<connectedRealmId>")`
  line per realm of the connected realm (`connected_realm_realms`), plus the connected realm id itself when no member
  has it, sorted and without duplicates: the addon keys prices by `GetRealmID()`. Commodity and Forever files have
  none.

  ```lua
  TradewrightData.Load("market", "3:1084", 1777634100, "19019,1000,4,1100,250,150", 1777637700)
  TradewrightData.Alias("3:1084", "3:1084")
  TradewrightData.Alias("3:1085", "3:1084")
  ```

## History files

`AddonHistoryExportService` writes a house's price history as two files after every update of the house, queued next
to its market file (`requestExport`, `STATS` priority, single flight per house), so clients download the 30 days only
when they change. Same houses, bucket and headers as the market files. One task writes both, the rollup file first:

| File | Key | Days | Rewritten |
| --- | --- | --- | --- |
| history | `addon-data/v1/<retail\|forever>/<us\|eu\|kr\|tw>/<auctionHouseId>.history.lua.gz` | the nightly rollup's (`auction_stats_daily`); no rows without any rollup day in the window | when the rollup reached a new day (object metadata `through-day`, the newest rollup day it holds or `none`, checked with one `MAX(date)` query before anything is built) |
| recent | `….recent.lua.gz` | after the `through-day` of the history file as published: today so far, and the days the rollup has not reached | when its rows or aliases change (`rows-sha256`), in practice after every update |

- Both use the market file's key and the same `Load("history", …)` calls; only the recent file carries the `Alias`
  lines (they change with the realms, the history file only with the rollup). The addon merges the calls per item and
  day, a later call's price of a day winning. The app writes the recent files first and the history files after them,
  so a recent day the rollup has since reached takes the final value.
- The recent file starts after the history file's published day, not the database's: a rollup between the two, or a
  failed history upload, cannot leave a day out of both.
- Rows: `<itemKey>,<day>:<avgPrice>|<day>:<avgPrice>|…`, `;` between rows, sorted by item id (same item keys as the
  market file). `day` is the stat date as days since 1970-01-01 (`floor(epochSeconds / 86400)` of its UTC midnight),
  `avgPrice` the day's average price in copper, averaged over the item's variants like the item page's stored daily
  series (`loadStoredDailySeries`): `auction_stats_daily`'s average for rollup days, the average of the day's hourly
  prices so far (`auction_stats_hourly`) for recent days. The 30 days before today (UTC) up to tomorrow (stat dates
  are realm-local, so houses east of UTC are a day ahead); days without a price are left out, so are items without
  any.
- `updatedAt` is when the file was built (it is not part of the hash).
- Rows are packed into strings of at most 8,000,000 characters (`HISTORY_CHUNK_CHARS`). A bigger house gets several
  `Load("history", …)` calls with the same key, each with a disjoint set of items. Measured on production: Draenor
  (EU) was 2.7 MB gzip for 30 days, rewritten every hour before the split; its recent part is about a thirtieth of
  that.

  ```lua
  TradewrightData.Load("history", "3:1084", 1777634100, "19019,20563:1050|20564:1200;82800:0:0:1234,20564:5000")
  ```

## Community file

`AddonCommunityExportService` writes `addon-data/v1/<retail|forever>/community.lua.gz` to every regional bucket
after the nightly contribution refresh (`SaleStatsSchedule`, its own `STATS` task after `sale-stats-refresh`).

The table has the shape of the addon's sightings store (`Tradewright.SOURCE_DATA`, `Tradewright_SourceLogic.lua`)
with `collected = {}`, built from the `contrib_*` tables of all collectors:

| Table | From | Notes |
| --- | --- | --- |
| `npcs[npcID]` | `contrib_npc`, `contrib_place` | `name`, `faction` (`"both"` when collectors disagree), `places` |
| `objects[objectID]` | `contrib_object`, `contrib_place` | `name`, `places` |
| `sold[itemID][npcID]` | `contrib_vendor_item` | newest `price`, `limited`, `seenAt` |
| `taught` / `ranks[skillLineID][service]` | `contrib_trainer` | newest `skillRequired`, `cost`, `seenAt`; every trainer in `npcs` |
| `recipeItems[recipeName]` | `contrib_recipe_item` | item id |
| `tallies[0][sourceKey]` | `contrib_loot_source`, `contrib_loot_item` | `opened`, `coin`, `items` summed over collectors and epochs (difficulties are already merged on upload) |
| `yields[0][yieldKey]` | `contrib_salvage`, `contrib_salvage_item` | `casts`, `inputs`, `single`, `items`, `hits` summed |

Places are merged per 0.02 grid cell (the addon's `PLACE_GRID`), most reported first, at most 12 per map
(`PLACES_PER_MAP`). Not included yet: dungeons, instances, encounters, NPC facts (`profiles`, `texts`, `builds`),
`seenPlaces` and `epochBuilds`. Counts are from all patches.

### Layout and the constant limit

Lua allows 262,143 constants per function, and a full game version has more. The file therefore keeps the store's
shape but fills each table in pieces, at most 500 entries per function (each function has its own constant table):

```lua
do
local d = { npcs = {}, objects = {}, sold = {}, taught = {}, ranks = {}, recipeItems = {}, tallies = { [0] = {} }, yields = { [0] = {} }, collected = {} }
;(function(t)
t[100] = { name = "Kobold", faction = "both", places = { { 1429, 0.403, 0.505 } } }
end)(d.npcs)
;(function(t)
t["n100"] = { opened = 5, coin = 50, items = { [2589] = { held = 3, amount = 5 }, [2590] = 1 } }
end)(d.tallies[0])
TradewrightData.Load("community", "retail", 1777634100, d)
end
```

`updatedAt` is when the file was built.

## Index

`AddonDataIndexService` keeps `addon-data/v1/<retail|forever>/<us|eu|kr|tw>/index.json` (`application/json`,
`Cache-Control: public, max-age=60`), rewritten after every market or history export of a house in that region,
including market exports whose content did not change:

```json
{ "updatedAt": 1777634100, "houses": { "1084": { "market": 1777633800, "history": 1777590000, "recent": 1777634100, "nextUpdate": 1777637400 } } }
```

All times are epoch seconds. `market`, `history` and `recent` are the `updatedAt` in the house's files (null until one was
written), `nextUpdate` is `auction_house.next_update`: when the backend expects Blizzard's next snapshot (the last one
plus the house's shortest delay, or a retry time). The service keeps each index in memory (loaded from S3 once) and
writes them one at a time, so concurrent house updates do not lose entries; it assumes one backend instance per bucket.
The desktop app polls only this file and fetches a house's files when the index has a newer `updatedAt` than its
cache ([`desktop-app.md`](desktop-app.md)).

## Upload

Market, history and community files go through `AmazonS3Service.uploadBytes` with `Content-Type: text/plain; charset=utf-8`,
`Content-Encoding: gzip` and `Cache-Control: public, max-age=300`; clients use the ETag for conditional GETs. The
user metadata `rows-sha256` holds a hash of the content without `updatedAt` (market files: rows, aliases and next update). A file whose content did not change is
not written again, so its ETag and `updatedAt` stay. The index is described above.

The `addon-data/` prefix must be public-read like `media/` (bucket policy managed outside the repo, see
[`infra/README.md`](../infra/README.md)).
