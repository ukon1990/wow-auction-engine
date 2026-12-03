# Search database performance: auctions, crafting and item detail

Profiling of the database work behind `/:region/:realm/auctions`, `/:region/:realm/crafting` and the item detail
page both of them link to. Measured 2026-11-30 on `master` (`ad3e03f`).

**Bottom line:** every search recomputes the whole realm from raw `auction` rows, twice, and joins the full item
catalogue before it sorts and cuts 25 rows. Nothing is precomputed or cached. Locally that costs 1.5–2.5 s per
search; the item detail charts additionally scan every history row of the realm and get slower with each day of
retained history. A precomputed per-realm price table brought the same searches down to 1–20 ms in a prototype.

## Fixed since this analysis

The numbers below describe the code before these changes.

- **Sale-rate / sold-per-day sort** no longer returns HTTP 500 (improvement 1).
- **Item detail history scans** (improvement 2): the daily series, both crafting analytics statements and the
  per-item crafting statement now reach `auction_stats_hourly` through `date = spine date` plus the item id, so each
  day is a primary-key lookup.

Old and new statements, captured from the running backend and replayed against 14 days of hourly history (1.04 M
rows for the realm, 168 K for commodities). Best of three runs; every pair returned identical rows.

| Statement | Before | After |
| --- | --- | --- |
| Daily series, realm scope, single-variant item | 1309 ms | 1 ms |
| Daily series, explicit variant | 1273 ms | 2 ms |
| Daily series, commodity scope | 144 ms | 2 ms |
| Daily series, item with ~1 000 variants per day (pet cage) | 1715 ms | 787 ms |
| Crafting analytics, daily | 1245 ms | 5 ms |
| Crafting analytics, heatmap | 2803 ms | 42 ms |
- **Crafting rows for the item** (item detail finding 3): the repository first resolves the recipe ids that craft
  the item (one ~25 ms lookup) and inlines them as constants wherever the statement touches a recipe view. MariaDB
  pushes constants into the views, so the recipe and reagent catalogue is no longer materialized per reference.
  Measured with two backends side by side on the same data, three runs each, responses byte-identical:

| Item detail request | Before | After |
| --- | --- | --- |
| Commodity item, realm scope | 790–1000 ms | 141–268 ms |
| Commodity item, commodity scope | 783–817 ms | 154–163 ms |
| Explicit variant with preferred recipe | 774–803 ms | 143–150 ms |
| Item crafted by 25 recipes | 760–815 ms | 146–163 ms |
| Item without a recipe | 147–154 ms | 143–153 ms |

Still open in item detail:

- **The header statement** (~135 ms) is now most of the remaining ~150 ms; it materializes the full recipe ranking
  inside `v_auction_market_item_details` for one item (finding 4).
- **Items with very many variants** are still slow in the daily series, because percentiles are computed over every
  variant, hour and day (about 350 K points for the pet cage).
- The page still requests the detail twice (finding 5).

- **Auction search** (findings 1–5 under "Auction search", both defects): rewritten on 2026-12-02.
  - The market table now lists **every priced variant** as its own row instead of collapsing an item to its
    cheapest variant, so nothing is ranked or pivoted per request. Realm and commodity listings never overlap
    (0 shared items in the data), so a row is simply one `auction` row.
  - **One statement instead of two.** A `search_keys` CTE holds the row id and only the columns the request
    filters or sorts on; the page is cut there with `COUNT(*) OVER ()`, and the item view, the variant keys,
    percentiles and TSM metrics are joined for the page rows only. A separate count runs only for a page past
    the end.
  - **Narrow sort rows.** The two `VARCHAR(255)` variant keys and the `TEXT` names no longer travel through the
    sort (names are cast to a bounded `CHAR`), which is what pushed the temp tables to disk.
  - No schema change: the existing snapshot index plus the primary key covers everything the key step reads,
    except `quantity` when sorting or filtering on it.
  - The total is the same for every sort order, and sorting by sale rate or sold/day no longer depends on a
    second code path.

Same data and requests before and after (Draenor, 45 297 variant rows after versus 24 985 item rows before;
median of three, milliseconds):

| Request | Before | After |
| --- | --- | --- |
| Default listing (name asc) | 1670 | 370 |
| Sort by price | 1065 | 144 |
| Sort by quantity | 1053 | 226 |
| Sort by sale rate | 1107 | 179 |
| Sort by quality / item class | 1520–1533 | 506–514 |
| Text search (182 → 706 rows) | 1450 | 370 |
| Text search, no hits | 1476 | 306 |
| Quality / class / expansion / has-recipe filter | 601–704 | 183–208 |
| Price range filter | 1476 | 300 |
| Sold-per-day filter | 1327 | 176 |
| Page 900 | 1525 | 370 |

What is left in the auction search is the item side: the name sort joins `v_item` and `locale` for every row
(about 140 ms) and sorts 45 K names (about 120 ms), and each reference to `v_auction_market_item_details`
materializes the item id list and the recipe ranking (about 60 ms).

- **Crafting search** (findings 1 and 3 under "Crafting search"): restructured on 2026-12-02 so each expensive
  building block is evaluated once instead of once per reference. The result set is unchanged: the old and new
  statements return the same 9 142 rows for Draenor (and the same 71 for a filtered search).
  - **Reagent prices** are a `MIN(buyout)` index lookup per reagent item instead of ranking listings through
    six CTEs, and the picked price travels with the reagent line instead of being joined a second time.
  - **Recipe outputs** carry their own output count, which removes two correlated subqueries, and are read
    three times instead of about ten.
  - **Output listings** come from one join of the recipe rows to the two latest snapshots, with the previous-day
    price joined on the listing's own key. This replaces eight CTEs and three anti-joins.
  - **One statement instead of two**: the total comes from `COUNT(*) OVER ()`; a separate count runs only for a
    page past the end.

| Crafting request (Draenor, median of three, ms) | Before | After |
| --- | --- | --- |
| Default listing | 2599 | 735–965 |
| Sort by profit | 2605 | 733–989 |
| Profession filter | ~2125 | 563–576 |
| Text search | ~2330 | 596–605 |
| Minimum profit filter | ~2300 | 653–689 |

The "after" ranges are from two runs; the machine was busy with other builds during the second. Filters are
still applied after everything is computed (finding 2), so a narrow filter saves little, and the order of rows
that tie on every sort key is still not deterministic.

Everything else in "Improvements" is still open.

## How this was measured

- Local stack: MariaDB 10.11 in Docker (default 128 MB buffer pool, NVMe), backend and frontend dev servers,
  24-core workstation. Production was not measured; there is no access to it from here.
- Data: `dbo` with 3.0 M `auction` rows (1.0 GB data, 1.0 GB indexes) for 93 EU connected realms plus the EU
  commodity house. Test realm Draenor (connected realm 1403): 64 K current rows in the first half of the session,
  37 K after the backend ingested a fresh snapshot mid-session. Commodity house (`-2`): 12 K current rows.
- Pages were driven in the built-in browser; request timings come from the browser's resource timing. The API matrix
  was then repeated with `curl` (3 runs each).
- The exact SQL was captured with the MariaDB general log and replayed with `ANALYZE FORMAT=JSON` and status
  counter deltas (`Handler_*`, `Created_tmp_disk_tables`, `Innodb_buffer_pool_read_requests`).
- Local `dbo` had no hourly history (data was stale, so cleanup had removed it). History queries were replayed
  against a throwaway schema with 14 days of hourly rows for five realms (4.3 M rows, 1.16 GB), built by copying
  one real day 14 times. That schema, the prototype tables and the logging change were removed afterwards.

Limits: single region, fast local disk, no network between app and database, and the crafting search's
previous-day join could not be exercised with real previous-day rows. Treat absolute numbers as a floor.

## What the user sees (local, warm cache)

Draenor, page size 25, milliseconds, three consecutive runs.

| Request | Time (ms) | Rows matched |
| --- | --- | --- |
| Auctions, default (name asc) | 2426 / 1966 / 1509 | 25 122 |
| Auctions, `query=thalassian` | 1482 / 1466 / 1496 | 182 |
| Auctions, `query=zzzz` (no hits) | 1446 / 1477 / 1504 | 0 |
| Auctions, sort by price or quantity | 1096 / 1074 / 1065 | 25 214 |
| Auctions, sort by sale rate or sold/day | **HTTP 500** | – |
| Auctions, quality / class / expansion / has-recipe filter | 620–760 | 2 220–5 478 |
| Auctions, price or sold/day range filter | 1320–1380 | 3 454–17 553 |
| Auctions, page 1000 or page size 100 | 1430–1470 | 25 122 |
| Crafting, default | 2569 / 2411 / 2358 | 10 373 |
| Crafting, profession filter (667 rows) | 2125 / 2168 / 2124 | 667 |
| Crafting, `query=zzzz` (no hits) | 2287 / 2284 / 2326 | 0 |
| Crafting, any sort or range filter | 2170–2410 | – |
| Item detail, one scope | 813–876 | – |
| Crafting analytics for one item, no history | 113 | – |
| Filters (auctions, crafting), realm detail | 4–20 | – |

Other realms: Argent Dawn (81 K current rows) 2.0–2.4 s warm and 3.5 s on the first request; Silvermoon 1.9 s warm,
2.5 s first; crafting 2.6–2.9 s on all of them.

Concurrency, same default auction search fired in parallel:

| Parallel requests | Median | Max |
| --- | --- | --- |
| 1 | 2.0 s | 2.0 s |
| 4 | 3.6 s | 3.7 s |
| 8 | 9.2 s | 9.2 s |
| 16 | 17.9 s | 18.9 s |

Crafting degraded less (8 parallel: 3.4 s median), item detail 8 parallel: 1.3 s median.

## Where the time goes

### Auction search (`AuctionSearchRepository`)

One search is three sequential statements: realm context, `COUNT(*)`, page. Count and page each rebuild the same
CTE chain (`latest_history → auction_base → auction_ranked → current_auction → market_prices`).

Default search on the 64 K-row snapshot, from `ANALYZE`:

| Step | Count query | Page query |
| --- | --- | --- |
| Read 76 K `auction` rows (realm + commodity) through the snapshot index | ~220 ms | ~230 ms |
| `ROW_NUMBER()` over all rows (filesort + temp table) | ~190 ms | ~190 ms |
| Pivot to one row per item (`GROUP BY`, temp table), 29 K rows | ~270 ms | ~270 ms |
| Join 29 K items to `v_auction_market_item_details` (13 joins per item) | ~130 ms | ~250 ms |
| Sort 29 K rows by name, keep 25 | – | ~20 ms |
| Total | 843 ms | 1051 ms |

Findings:

1. **The whole snapshot is recomputed per request, twice.** Cost is proportional to the realm's current listing
   count, not to the 25 rows returned. `buildAuctionSearchPagedSql` already supports `COUNT(*) OVER ()` but both
   callers pass `includeTotalItems = false` and run a separate count.
2. **The snapshot index is not covering.** `idx_auction_update_history_realm_item_buyout` lacks `p25`, `p75` and
   `quantity`, so every row needs a primary-key lookup. For 37 K rows: 438 logical page reads index-only versus
   150 034 with the lookups (11 ms versus 90 ms warm). On a cold or undersized buffer pool each of those can be a
   disk read, which is where the first-request penalty (0.5–1.4 s locally) comes from.
3. **Each search writes 4–5 temp tables to disk.** `bonus_key` and `modifier_key` (`VARCHAR(255)`) are carried
   through the window sort and pivot, which pushes the temp tables past the in-memory limit. This is the likely
   reason parallel searches collapse (8 parallel: 9 s each).
4. **The full dimension view is joined for every item before sorting.** `v_auction_market_item_details` selects 13
   locale columns per name, sits on `v_item` (a `DISTINCT` plus two self-joins for overrides) and materializes a
   ranked recipe subquery (~50 ms) on every execution.
5. **Text search does not reduce the work.** `LIKE '%q%'` runs on `COALESCE(...)` over the view after everything
   above, so a search with zero hits costs the same 1.5 s as the default listing.
6. Quality, class, subclass, expansion and has-recipe filters are pushed into the snapshot CTE and roughly halve
   the time. Price, quantity and TSM range filters are not and save nothing.
7. Index statistics on `auction` were last refreshed on 2026-10-08; the optimizer estimated 90 rows where 38 177
   were read. The plan happened to be acceptable, but nothing keeps it that way.

### Crafting search (`CraftingSearchRepository`, `RecipeReagentPricingSql`)

Same count + page pattern, each ~1.1–1.4 s. The statement is 20 KB and expands to **151 query blocks**: MariaDB
re-evaluates a CTE at every reference.

| Object | Times evaluated in one page query | Rows read |
| --- | --- | --- |
| Recipe catalogue (`v_recipe`, `v_recipe_crafted_output`) | 12–15 | ~150 K |
| Reagent catalogue (`v_recipe_reagent`) | 7 | ~170 K |
| `auction` (reagent prices, realm and commodity outputs) | 10 scans | ~127 K |
| Temp tables created | 125 | – |
| Logical page reads | 1.55 M | – |

Findings:

1. **Profit for all ~10 K recipe variants is computed on every request, twice.** `recipe_reagent_cost` alone takes
   ~570 ms.
2. **Filters are applied at the very end** (`FROM computed c WHERE …`). Narrowing to one profession (667 rows) or to
   nothing at all still costs 2.1–2.3 s.
3. Output prices are looked up through `auction_unique_variant (connected_realm_id, item_id)`, which also reads
   rows from older snapshots and then discards them. For Draenor 93 K of 131 K rows belong to old snapshots.
4. The previous-day comparison joins `auction_stats_hourly` once for the realm and once for commodities. It uses
   the primary-key prefix `(connected_realm_id, date, item_id)` and should stay cheap, but it was not measurable
   locally.

### Item detail (`AuctionItemDetailRepository`, `AuctionItemDetailSql`)

Reached from every row on both pages. One request fans out to about eight parallel statements.

| Statement | No history | 14 days of history | Rows scanned |
| --- | --- | --- | --- |
| Daily price series (`v_auction_house_prices`, `date BETWEEN`) | 20 ms | **1.3–1.7 s** | 1 044 820 |
| Crafting analytics, two statements | 113 ms | **1.3 s + 2.9 s** | 2.3 M |
| Hourly series (joins a date spine, `date =`) | 5 ms | 4 ms (items with many variants: 0.4–0.5 s) | 14 lookups |
| Crafting rows for the item | 670–710 ms | same or worse | 90 K hourly rows |
| Header | 135 ms | 135 ms | – |

Findings:

1. **The daily series scans the realm's entire history.** The primary key is
   `(connected_realm_id, date, item_id, …)`; with a date range the item id cannot be used as a key part, so the
   query reads every variant of the realm for 14 days. The hash partitioning on `to_days(date)` does not prune
   for ranges (all 31 partitions are opened). This grows linearly with retained history and realm size.
2. **Crafting analytics has the same range scan four times.** Two of them filter by
   `EXISTS (SELECT 1 FROM recipe_reagent_ids …)`, which an item-leading index alone does not fix.
3. The per-item crafting statement materializes the whole recipe and reagent catalogue seven times and reads the
   realm's complete hourly rows for the day four times, to price the reagents of one item.
4. The header reads one item but materializes the full recipe ranking inside the view first.
5. **The page requests the detail twice** (`scope=realm`, then `scope=commodity` when the item is a commodity), so
   all of the above runs twice.
6. **Connection pool:** no Hikari settings were configured, so the pool was the default 10 (now 30,
   `AUCTION_ENGINE_DB_POOL_SIZE`). One detail request holds
   about eight connections; two simultaneous item views saturate the pool that the scheduled sync jobs also use.

### Cross-cutting

- **No result caching.** A realm's data only changes when a new snapshot is ingested (about hourly), and the
  frontend already tracks a `marketDataVersion`, yet every request recomputes. Only the filter options have a 30 s
  cache.
- **Round trips.** Each search is three sequential statements, and the frontend calls `GET /realms/{region}/{slug}`
  before every search (three times on page load). Production runs one external MariaDB for app servers in three AWS
  regions, so each statement also pays network latency that the local numbers do not include.
- **`auction` is expensive to keep in memory:** `VARCHAR(70)` primary key, 378 bytes per row, and a seven-column
  secondary index with two `VARCHAR(255)` columns whose leading column (`update_history_id`) changes on every row
  at every snapshot. Indexes are as large as the data.

### Defects found on the way

- **Sorting the market table by "Sale rate" or "Avg sold/day" without filters returns HTTP 500**
  (`Unknown column 'p.sale_rate' in 'ORDER BY'`). `buildLightweightOrderBySql` prefixes the TSM columns with the
  `market_prices` alias. The UI shows "Could not load search results".
- The total row count differs between sort orders (25 122 for name sort, 25 214 for price sort): the lightweight
  count does not join the item view, so listings without an item row are counted but never shown.

## Why production is worse

- **History.** Hourly stats are about 2 M rows per day for the EU alone (270 bytes each). At the 14-day retention
  that is roughly 28 M rows and 7.5 GB for one region, and the item detail scans grow in step. Every extra day of
  retention adds to each item view.
- **Memory.** The search reads tens of thousands of scattered `auction` rows per request. With all regions in one
  table on a shared host, those pages are far less likely to be cached than on a single-region dev box.
- **Concurrency.** Disk temp tables and a 10-connection pool mean a handful of simultaneous users multiply each
  other's latency, as the parallel test shows even on 24 cores.
- **Latency.** Three to eight statements per request across regions.

## Improvements

Ordered by payoff per effort. "Validated" means measured in the throwaway schema during this analysis.

### Quick, low risk

| # | Change | Expected effect |
| --- | --- | --- |
| 1 | Fix the sale-rate / sold-per-day sort (`tsm.` alias in the lightweight path). | Removes the 500. |
| 2 | Rewrite the daily series and crafting analytics to join a date spine with `date = spine.date` and drive reagent lookups from the reagent id list, as the hourly series already does. | **Validated:** 830 ms → 1 ms per lookup on the existing primary key, no new index. Alternative: index `(connected_realm_id, item_id, date)`, validated 1.3 s → 3 ms, but 366 MB per 4.3 M rows. |
| 3 | Request item detail once; return both scopes or decide the scope server side. | Halves item detail load. |
| 4 | Cache search pages, counts and item detail in the backend keyed by `(realm, snapshot id, request)`; evict on snapshot ingest. Send `Cache-Control`/`ETag` based on the snapshot. | Repeat and paging requests become free; data is immutable between snapshots. |
| 5 | Return the total from the page query, or cache the count per `(realm, snapshot, filters)` so paging and sorting do not recount. | Up to half of every search. |
| 6 | Configure Hikari explicitly and cap the item detail fan-out (two or three statements at a time, or fewer statements). | Removes pool starvation. |
| 7 | Refresh persistent statistics on `auction` after ingest, or on a schedule. | Stable plans. |

### Structural: precompute at ingest

| # | Change | Expected effect |
| --- | --- | --- |
| 8 | **`market_price_current`**: one row per `(connected_realm_id, item_id)` with the cheapest variant, written in the snapshot transaction. Search reads it instead of ranking raw `auction` rows. | **Validated prototype:** default page 1–5 ms, count 15 ms, price sort 18 ms, text search 12 ms, against 1000–1500 ms today. No window function, no disk temp tables. |
| 9 | **Materialized item dimension** (one row per item and locale, or per item with a names table), refreshed by the item and recipe sync, with indexes on name, quality, class and expansion. Replaces `v_auction_market_item_details` in search. | Part of the prototype above; lets `ORDER BY name LIMIT 25` stop after 25 rows. |
| 10 | **`crafting_current`**: reagent cost, output price and profit per recipe variant and realm, computed once per snapshot (realm rows when the realm or the commodity snapshot changes). | Crafting search becomes an indexed read of ~10 K rows instead of 151 query blocks; filters and sorts can use indexes. |
| 11 | If the current SQL stays for a while: make the snapshot index covering (add `p25`, `p75`, `quantity`), and materialize the recipe and reagent catalogue once per statement (temporary table) instead of 7–15 times. | Roughly 100–200 ms warm per auction search, much more when cold; several hundred ms per crafting search. |

### Later

- Name search: a prefix or `FULLTEXT` index on the materialized names instead of `LIKE '%q%'` over a view.
- Partition the stats tables by `RANGE` on date so date ranges prune and retention becomes `DROP PARTITION`.
- Shrink `auction`: surrogate integer key instead of `VARCHAR(70)`, and move old-snapshot rows out so indexes on
  `(connected_realm_id, item_id)` only see current listings.
- Frontend: skip the realm re-fetch before each search when the realm has not changed.

## Reproducing

1. `SET GLOBAL log_output='TABLE'; SET GLOBAL general_log=ON;`, exercise the page, read `mysql.general_log`, then
   switch both back.
2. Replay a statement with `ANALYZE FORMAT=JSON <sql>` and compare `r_rows`/`r_loops` per table and the
   `r_total_time_ms` of each materialized block.
3. For history: copy one day of `auction_stats_hourly` for a few realms into a scratch schema 14 times with
   shifted dates, create `v_auction_house_prices` there, and replay the item detail statements.
