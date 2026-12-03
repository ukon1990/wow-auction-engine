# Destroy value

What destroying (disenchanting, milling or prospecting) one item brings on the selected house, shown on the auctions
and crafting rows and in the item detail "Destroy" section (#148). Retail and WoW Forever only; MoP Classic has no
salvage data.

## Groups

Inputs that salvage alike share a group (`yield_key`, the addon's `GroupKey`):

| Action | Key | Item → group |
| --- | --- | --- |
| Mill | `m:<herb item id>` | the item itself, when a group has yields |
| Prospect | `p:<ore item id>` | the item itself, when a group has yields |
| Disenchant, retail | `d:<expansion>:<quality>:<W\|A>` | weapons (class 2, `W`) and armor (class 4, `A`) of uncommon (2), rare (3) or epic (4) quality; expansion is `expansion.major_version - 1` (0 = Classic); item level is ignored, as the catalogue only knows base levels |
| Disenchant, Forever | `d:0:<quality>:<W\|A>:<band>` | as retail, expansion always 0, band = item level rounded up to a multiple of 5 |

Gear never mills or prospects. Should an item have both a mill and a prospect group, the one worth more wins. Gear
the game will not disenchant (the addon's `NoDisenchantData`) is not excluded yet.

## Sources

Per group, best first (`pick` in `DestroyValueSql`):

1. **own**: the signed-in player's salvage log (`addon_salvage_event` / `addon_salvage_result`, readable imports only),
   when they prefer their own data (`addon_setting.prefer_own_sale_rates`, the "Prefer my own data" setting) and
   have at least 20 casts in the group;
2. **community**: `contrib_salvage_stat` with at least 20 casts;
3. **researched**: `salvage_researched` (Forever disenchanting);
4. community below 20 casts, then own below 20 casts: the rows show the source and casts but no value.

Yields are per destroyed item (`per_input` = Σ amount ÷ Σ inputs), never per cast: retail milling destroys about
nine herbs per cast. `chance` is the share of single casts that gave the result.

### Community yields

`SalvageStatsRepository.refresh` builds `contrib_salvage_stat` from the contributed records (`contrib_salvage`, one per
collector, epoch and addon key) and their results (`contrib_salvage_item`), summed per group over every collector;
`players` counts the accounts. Per group only records of current-patch epochs count when they have at least 20 casts,
else all records; `build_scope` and `build` say which (the shared patch rule, see docs/game-maps.md). Contributed Forever disenchant keys get expansion 0 and their item level band. A
contribution, withdrawal, import deletion or contributor block recomputes the groups that owner touched, before and
after the change (`SaleStatsService.refreshingOwner`); it reads without locks and then replaces those rows, so it does
not hold up other uploads, but may miss one committed at the same moment until the nightly full refresh
(`SaleStatsSchedule`). A refresh of some groups reads only their raw keys (`idx_contrib_salvage_key`). Left out, so
one contributor cannot break values or make a group yield something it cannot:

- mill and prospect records without `inputs` (older addon versions); disenchant records without them count one input
  per cast;
- records with fewer inputs than casts or more single casts than casts;
- records giving more than 10 of one result per input;
- `m:` keys of items the catalogue does not list as herbs (item class 7 Trade Goods, subclass 9 Herb) and `p:` keys
  of items it does not list as ore or gems (subclass 7 Metal & Stone, 4 Jewelcrafting; crushing gems counts as
  prospecting). Retail and Forever use the same subclass ids;
- results the action cannot give (`plausibleResultJoin` in `DestroyValueSql`, also applied to own yields): only
  Trade Goods (class 7) of these subclasses count, taken from the classes of real contributed results and of
  `salvage_researched`:

  | Action | Subclass | Examples |
  | --- | --- | --- |
  | Mill | 16 Inscription | pigments (Alabaster to Luminous and Serene Pigment) |
  | Prospect, crush | 4 Jewelcrafting | retail gems and powders (Tigerseye, Adamantite Powder, Crumbled Stone) |
  | Prospect, crush | 11 Other | WoW Forever's gems (Tigerseye, Malachite), retail Crystalline Powder |
  | Disenchant | 12 Enchanting | dusts, essences, shards and crystals (Strange Dust, Nexus Crystal) |

`chance` is at most 1, even for records with more hits than single casts. A group needs 20 casts, not a number of
players, to give a value: one contributor's yields count, but only with plausible results, at most 10 per input,
capped as below. Destroy values are capped at 1 million gold (`DESTROY_MAX_VALUE`), so implausible own yields or prices cannot overflow a row's copper amounts.

### Researched yields

`salvage_researched` is a static seed in `V41__destroy_value.sql`, taken from the addon's `Tradewright_SalvageData.lua`
with its item level ranges expanded to 5-level bands. Updating it takes a new migration.

## Value

`value = Σ over results (per_input × price × cut)`, rounded to whole copper, where price follows the crafting reagent
chain (`RecipeReagentPricingSql.priceChainSql`: the house's or commodity house's lowest buyout, capped at 3× the
item's usual price, TSM's region market value or else the 7-day median of the houses' daily averages, see
[game-maps.md](game-maps.md#contributed-prices-in-crafting-costs); else contributed scans of the last 3 days, else
contributed vendor prices; a cheaper vendor price wins) and `cut` is 0.95 for AH and
scan prices, 1 for vendor prices. Unpriced results add nothing.

- Auctions: `destroyMargin = destroyValue − listing price`.
- Crafting: `destroyMargin = destroyValue × crafted quantity − reagent cost` ("destroy profit").

## SQL and performance

`auction/repository/DestroyValueSql.kt` builds CTEs per game version and house: `destroy_yield` (all sources of all
groups), `destroy_price` (the price chain over the distinct result items) and `destroy_item` (one row per item key:
the disenchant group, or `i:<item id>` for mill and prospect groups). Rows join `destroy_item` on a key computed from
`v_item`, `item_quality` and `expansion`, a lookup on the derived table's automatic key. The CTEs depend on the
number of groups, not of listings.

The market search joins it only for the page rows, and in `search_keys` only when sorting or filtering by destroy
value. Measured on a branch database (EU retail realm with ~38k listings plus the commodity house, 816 synthetic
yield rows): name sort 350 → 375 ms, price sort 170 → 195 ms, `destroyMargin` sort 330 ms, `destroy=profitable`
320 ms; crafting 840 → 890 ms (~900 ms sorted by destroy profit); Forever name sort 275 → 300 ms.

## Endpoints

- `GET /auctions/search`, `GET /crafting/search`: row fields `destroyAction` (`disenchant|mill|prospect`),
  `destroyValue`, `destroyMargin`, `destroySource` (`own|community|researched`), `destroyCasts`; `sortBy=destroyMargin`
  (rows without a value last in both directions); `destroy=destroyable|profitable`. The filter endpoints offer the
  `destroy` select.
- `GET /items/{itemId}/destroy?region&realmSlug&locale` (public, optional JWT for own yields): the group (`action`,
  `groupKey`, `quality`, `gearType`, Forever `itemLevelMin`/`itemLevelMax`), `buyPrice`, `minCasts` and `yields`
  best first, each with `trusted`, `casts`, `players`, `dataBuild` (community only), `inputsPerCast`, `valuePerItem`, `margin`, `unpricedShare` and
  `results` (per input and per cast, chance, price and its source, value). 404 when the item has no yields, on MoP
  Classic or for an unknown realm.
- `GET /profile/addon-data/items/{itemId}` (owner only): `salvage`, the caller's 100 newest destroys of the item with
  their results and the addon's worths.
