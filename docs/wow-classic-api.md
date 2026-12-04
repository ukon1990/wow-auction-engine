# WoW Classic API reference

How the Blizzard Game Data API exposes Mists of Pandaria (MoP) Classic and how the backend models it. Observed by
probing the live API (December 2026). Only MoP Classic is supported; see the end for Era and Anniversary.

## Namespaces

| Flavour | Static | Dynamic | Profile |
| --- | --- | --- | --- |
| MoP Classic (progression), `GameVersion.CLASSIC` | `static-classic-{region}` | `dynamic-classic-{region}` | `profile-classic-{region}` |
| Classic Era (not supported) | `static-classic1x-{region}` | `dynamic-classic1x-{region}` | `profile-classic1x-{region}` |
| Anniversary (not supported) | `static-classicann-{region}` | `dynamic-classicann-{region}` | `profile-classicann-{region}` |

`BlizzardApiSupport` builds them from `GameVersion.code`.

## Endpoints (MoP Classic)

- `connected-realm/index`, `connected-realm/{id}`, `realm/index` work as on retail, but the connected-realm payload has
  no `mythic_leaderboards` and realm regions are named "Classic Europe" etc. Realm and connected-realm ids do not
  collide with retail ids.
- **Auctions are retail-shaped**, unlike the official docs (which list `/connected-realm/{id}/auctions/index` and
  `/auctions/{auctionHouseId}`; both answer 404 for MoP Classic): `GET /data/wow/connected-realm/{id}/auctions`
  returns `auctions[]` (`bid`, `buyout`, `quantity`, `time_left`, `item.modifiers`, pet fields) with a
  `Last-Modified` header.
- `GET /data/wow/auctions/commodities` answers 200 without an `auctions` key in every region (empty today).
- `item/{id}` and `media/item/{id}` work; icons come from `render.worldofwarcraft.com/classic-{region}/…`.
- **No professions or recipes:** `profession/index` and `recipe/{id}` answer 404. No rulesets, no WoW Token outside CN.

## How the backend models it

- Realms sync next to retail (`ConnectedRealmService.updateRealms`, isolated so a Classic failure never blocks retail)
  with `game_version_id = 3`. Slugs are stored as `classic-<blizzard slug>` so `(region, slug)` lookups and URLs stay
  unambiguous (`/eu/classic-everlook`).
- **Inactive realms:** the index still lists the pre-merge Classic realms (Faerlina, Benediction, Whitemane, …).
  Their dumps answer 200 with no or a handful of auctions; empty ones write no update history. A MoP house that was
  fetched but had no update of at least `INACTIVE_CLASSIC_AUCTION_THRESHOLD` (50) auctions in two days is left out
  of `GET /realms` and its realm detail says `inactive: true` (`RealmCatalogJdbcRepository`). The list refreshes
  with the hourly realm sync, which clears the `realmCatalog` cache.
- One regional commodity house per region at `-(1000 + region row id)` (`CommodityRealms.idFor(region, CLASSIC)`),
  e.g. EU `-1002`. It accepts empty payloads.
- `BlizzardAuctionApiClient` picks namespace and path from `AuctionHouse.gameVersion`. Classic houses run in their own
  single-flight loop (`AuctionHouseSchedule`); only retail drives the stalled-update health check.
- Items sync per game version (`ItemSyncService`). Profession/recipe syncs skip versions with `hasProfessions = false`,
  and the frontend hides Crafting for Classic realms.
- **Expansions:** Classic has no items that did not exist in retail, so the retail item-id ranges are reused. The
  admin "apply ranges" action tags retail items and Classic items up to `GameVersion.maxExpansionId` (5, Mists of
  Pandaria). Like retail, new items get their expansion when an admin applies the ranges.
- TSM data, crafting rules and profile fit stay retail-only; sale rate and sold per day come from the snapshot
  estimate ([`auction-snapshot-storage.md`](auction-snapshot-storage.md)).
- Wowhead tooltips use `https://nether.wowhead.com/mop-classic/tooltip/…?dataEnv=15`.
- Fixtures under `backend/src/test/resources/blizzard/classic/` are hand-trimmed probes of connected realm 4440
  (Everlook, EU); `bun run refresh:fixtures` does not regenerate them.

## Classic Era and Anniversary

Both list Alliance (2), Horde (6) and Blackwater (7) houses in `connected-realm/{id}/auctions/index`, but every
`auctions/{ahId}` request answered 404 in all four regions (December 2026), so there is no auction data to show.
Supporting them later would need per-faction synthetic houses (like WoW Forever) and the `classic1x`/`classicann`
namespace tokens, which differ from a plain `GameVersion.code`.
