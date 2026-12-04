# Addon data export

The backend writes static files for the `Tradewright_Data` addon to S3, so the desktop app can keep the addon filled
with server data without calling the API. Retail and WoW Forever only: the addon does not support MoP Classic.

The file contract between backend, desktop app and addon is in [`desktop-app.md`](desktop-app.md) (Market file,
Community file). This page says how the backend fills it.

Code: `backend/.../addon/export/`.

## Market files

`AddonMarketExportService` writes one file per auction house after the house's snapshot and hourly stats are stored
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
- `updatedAt` is the epoch seconds of the house's Blizzard snapshot.
- A Retail realm house file then has one `TradewrightData.Alias("<regionNumber>:<realmId>", "<regionNumber>:<connectedRealmId>")`
  line per realm of the connected realm (`connected_realm_realms`), plus the connected realm id itself when no member
  has it, sorted and without duplicates: the addon keys prices by `GetRealmID()`. Commodity and Forever files have
  none.

  ```lua
  TradewrightData.Load("market", "3:1084", 1777634100, "19019,1000,4,1100,250,150")
  TradewrightData.Alias("3:1084", "3:1084")
  TradewrightData.Alias("3:1085", "3:1084")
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

## Upload

Both kinds go through `AmazonS3Service.uploadBytes` with `Content-Type: text/plain; charset=utf-8`,
`Content-Encoding: gzip` and `Cache-Control: public, max-age=300`; clients use the ETag for conditional GETs. The
user metadata `rows-sha256` holds a hash of the content without `updatedAt` (market files: rows and aliases). A file whose content did not change is
not written again, so its ETag and `updatedAt` stay.

The `addon-data/` prefix must be public-read like `media/` (bucket policy managed outside the repo, see
[`infra/README.md`](../infra/README.md)).
