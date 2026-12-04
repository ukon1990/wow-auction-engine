# Auction Snapshot Storage and Querying

This project keeps a compact "current snapshot" of auctions in MariaDB alongside the aggregated hourly price statistics.

The snapshot schema is intentionally optimized for heavy hourly upserts first, while still supporting targeted read paths for browsing the latest active auctions.

## Data model

Since `V12__auction_prices.sql` the snapshot is stored in two tables: one aggregated row per item variant and one
row per raw Blizzard auction.

### `auction`

One row per item **variant** within a connected realm, upserted on every snapshot. It holds the aggregated prices the
read paths use (market browser, crafting, item detail).

Important columns:

- `id`: `<connected realm id>-<variant>` key built by the snapshot mapper
- `connected_realm_id`, `item_id` (base Blizzard item ID), `context`, `bonus_key`, `modifier_key`, pet columns: the
  variant identity (unique constraint `auction_unique_variant`). `connected_realm_id` also holds the synthetic WoW
  Forever house ids ([`wow-forever-api.md`](wow-forever-api.md)).
- `buyout`: cheapest buyout of the variant in the latest snapshot; `p25` / `p75`: 25th and 75th percentile buyout
- `quantity`: total quantity listed
- `first_seen` / `last_seen`: first and latest snapshot that contained the variant
- `cheapest_auction_id` / `cheapest_quantity` / `cheapest_since` (`V27`): Blizzard auction ID and remaining quantity
  of the cheapest listing, and the snapshot time it became the cheapest. The upsert keeps `cheapest_since` while the
  same auction stays cheapest and its quantity does not drop; a partially bought commodity listing keeps its ID but
  loses units, which resets `cheapest_since`. So `last_seen - cheapest_since` is how long the cheapest listing has gone
  unsold. Crafting flags an output as "not selling" when that is 24 h or more. All three columns are nullable; rows
  written before `V27` read as unknown.
- `update_history_id`: snapshot batch that last touched the row

Index for the read paths: `idx_auction_update_history_realm_item_buyout (update_history_id, connected_realm_id,
item_id, buyout, bonus_key, modifier_key, pet_species_id)`.

### `auction_price`

One row per raw Blizzard auction (`id` is the Blizzard auction ID), linked to its variant through `auction_id`. Holds
`buyout`, `bid`, `quantity`, `last_modified` and `time_left` (`V31`, ordinal of `AuctionTimeLeft`), and is pruned by the cleanup schedules. Item-detail listings read
from it. Keep new per-auction columns out of this table unless they are needed: it is the largest snapshot table.

### `auction_sale_daily`

Estimated sales (`V31`): one sparse row per `auction` row and UTC day with the units that were sold, expired or
cancelled, plus the copper paid for the sold ones. It makes sale rate and sold per day independent of TSM, per house
and per variant, for every game version.

- **Write:** while a snapshot is saved, `AuctionSnapshotPersistenceService` compares it with the stored listings of
  the previous snapshot (before the price upsert overwrites them) and `classifyEndedListings` decides per variant
  what happened; the rules are in its KDoc. Nothing is recorded when the previous snapshot is more than two hours
  older, or when the same snapshot is saved again.
- **Read:** `SaleMetricSql` returns the TSM regional metric where one exists and else the estimate over the last
  14 days: sold per day is sold over the days recorded so far (today included, at most 14), sale rate is `sold / (sold + expired + cancelled)` once at least 10 units
  ended. Market search, crafting search and the item detail header use it.
- **Limits:** a listing posted and bought between two snapshots is never seen, so the figures are a lower bound,
  most of all for fast commodities. Sold and cancelled are told apart by price and repost heuristics only
  (a new listing of the same quantity at the same or a lower price is a repost, on commodity houses too). A listing that disappears with under two hours left counts as expired, so a purchase in a
  listing's last two hours is missed.
- **Retention:** `app.scheduling.deleted-auction-cleanup.sale-retention` (30 days), deleted in batches by the
  price cleanup schedule through `auction_sale_daily_date_idx`.

## Tradeoff note

We intentionally keep the number of `auction` indexes low.

This table is write-heavy during hourly snapshot ingestion, so every added index increases insert/upsert cost. The current index set is meant to cover:

- snapshot persistence (upsert by variant)
- reads of the latest snapshot by update history, realm and item (market browser, crafting, item detail)

If a new query pattern becomes hot, check `EXPLAIN` against production-like data before adding another index.
