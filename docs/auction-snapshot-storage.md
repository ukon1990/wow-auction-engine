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
`buyout`, `bid`, `quantity` and `last_modified`, and is pruned by the cleanup schedules. Item-detail listings read
from it. Keep new per-auction columns out of this table unless they are needed: it is the largest snapshot table.

## Tradeoff note

We intentionally keep the number of `auction` indexes low.

This table is write-heavy during hourly snapshot ingestion, so every added index increases insert/upsert cost. The current index set is meant to cover:

- snapshot persistence (upsert by variant)
- reads of the latest snapshot by update history, realm and item (market browser, crafting, item detail)

If a new query pattern becomes hot, check `EXPLAIN` against production-like data before adding another index.
