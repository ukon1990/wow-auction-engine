# Dashboards

Saved, rule-based searches over the market or crafting data (epic #132, issues #133–#137). Users build their own
and may make them public; admins curate default dashboards that everyone sees. Every dashboard runs on the server
against the realm or house the viewer has selected, and the editor tests an unsaved definition live.

Approved design: <https://claude.ai/artifact/6JWkLq2gAXEg5ZZCdcprnR> (dashboards page, editor, public search,
admin defaults, API notes).

Status: implemented so far: table (`V33__dashboard.sql`) and definition schemas (#133); field catalogue,
evaluation, preview and saved-dashboard rows (#134); user, public and admin dashboard APIs (#135); seeded presets
(#137); dashboards page, editor with live testing and public search (#136); admin default dashboards page
(`/admin/dashboards`: order, publish, edit with "Test on", delete) (#137).

## Data

Two tables (Flyway `V33__dashboard.sql`). `dashboard`:

| Column | Notes |
| --- | --- |
| `id` | `BIGINT` auto increment |
| `owner_subject` | Cognito subject; `NULL` for defaults |
| `kind` | `user` or `default` |
| `title` | ≤ 120 chars |
| `description` | ≤ 1000 chars, nullable |
| `tags` | JSON array, ≤ 8 tags of ≤ 32 chars |
| `is_public` | user: public; default: published |
| `is_hidden` | user dashboards: hidden from the owner's page unless "Show hidden"; always false for defaults |
| `parent_id` | dashboard it was copied from; `ON DELETE SET NULL` |
| `parent_synced_at` | when the copy was made or last pulled from its parent |
| `position` | order within the owner's list, or within the defaults |
| `definition` | JSON, `DashboardDefinition` |
| `created_at`, `updated_at` | `updated_at` changes only on content edits (title, description, tags, definition) |

`dashboard_hidden_default (owner_subject, dashboard_id)`: the published defaults a user removed from their page
(primary key on both; deleting the default deletes its rows).

Indexes: `(owner_subject, position)`, `(kind, position)`, `(is_public)`. A copy shows "the original changed" when
the parent's `updated_at` is later than `parent_synced_at`. Public search shows how many copies a dashboard has
(rows with that `parent_id`). No author is shown on public dashboards.

## Definition

```json
{
  "source": "market",
  "ruleGroups": [
    { "rules": [
      { "field": "price", "condition": "lt", "target": { "field": "marketValue", "percent": 70 } },
      { "field": "soldPerDay", "condition": "ge", "target": { "value": "5" } } ] },
    { "rules": [
      { "field": "price", "condition": "lt", "target": { "field": "vendorSellPrice" } } ] }
  ],
  "columns": ["item", "price", "marketValue", "soldPerDay", "quantity"],
  "sort": { "field": "soldPerDay", "direction": "desc" }
}
```

- `source`: `market` or `crafting`.
- Rule groups are joined by OR; rules in a group by AND. No groups: every row of the source matches.
- `condition`: `gt ge eq le lt ne contains notContains`.
- `target`: `{ "value": "<string>" }` or `{ "field": "<id>", "percent": <1..1000, default 100> }`, exactly one of
  `value` and `field`, `percent` only with `field` (saving anything else answers 400; responses omit absent
  members). Values are strings in the definition and parsed by the field's type on the server.
- Limits: 5 groups, 10 rules per group, 2 text (`item`) rules per definition, 12 columns, value ≤ 100 chars, field
  ids ≤ 64 chars; 50 dashboards per user, 50 defaults.

## Fields

`GET /dashboards/fields?source=&gameVersion=&locale=` returns the catalogue: `id`, `type` (`gold`, `number`,
`percent`, `text`, `enum`), allowed conditions, `gameVersions` (the versions that have the field), `requiresSignIn`,
`sortable`, and enum options (`id`, `name`, `parentId`) named in `locale` (`de_DE` or `deDE`, default en_GB; unknown
answers 400) for `gameVersion` (default retail). `knownRecipe` options are `true` and `false` with the id as name: the
frontend labels them. Labels are frontend i18n strings keyed by field id. Each field id maps to a fixed SQL expression in
`dashboard/DashboardFields.kt`; this registry is the only place SQL for rules comes from.

| Source | Fields | Game versions |
| --- | --- | --- |
| market | `item price marketValue usualPrice quantity saleRate soldPerDay vendorSellPrice itemQuality itemClass itemSubclass expansion` | retail, forever, classic |
| market | `otherFactionPrice` | forever |
| market | `tsmMarketValue tsmHistorical tsmSaleRate tsmSoldPerDay` (optional; presets use our own data) | retail |
| crafting | `item profit roi reagentCost outputPrice outputListingAgeHours craftedQuantity saleRate soldPerDay profession` | retail, forever |
| crafting | `knownRecipe` (signed in; not sortable) | retail |

Value units: `gold` in copper; `percent` as the UI shows it (`25` = 25 %, so `tsmSaleRate` is the TSM sale rate × 100,
`saleRate` ours × 100, and `roi` the crafting ROI percent); `number` decimal (at most 1e15 in magnitude and 6 decimals); `enum` an option id (`itemSubclass` uses the subclass
`internal_id` with its class as `parentId`; `knownRecipe` is `true` or `false`). `knownRecipe` is retail only because
profiles are keyed by retail professions: it is true when one of the viewer's characters has a profession profile for
the recipe's profession and expansion (the same match as the crafting search's profile fit). Text `eq`/`ne` follow the
database collation (case-insensitive). The market `item` is the displayed name (the locale's, then en_GB, en_US and
`Item #<id>`; empty names count as missing), read from the locale table joined once, as in the market search.
The market `price` is the price the market browser shows: the variant's cheapest `auction.buyout` in the latest
snapshot (the unit price for retail commodities; for a stack on a realm house, as in the browser, the stack's buyout).
`marketValue` (label "Market value") is our own market value: the variant's 25th-percentile listing price in the same
snapshot (`auction.p25`, in the same unit as `price`, the value behind the market browser's "below typical" chip), or
the cheapest listing price when there is no p25 (`COALESCE(p25, buyout)`). TSM's value stays the optional
`tsmMarketValue`. `usualPrice` ("Usual price") is what the item usually costs, a reference a single snapshot cannot
inflate: TSM's region market value where there is one (retail), else the median of the house's daily average prices
of the last 7 days (`RecipeReagentPricingSql.MARKET_USUAL_PRICE_SQL`); missing for an item with neither.
`otherFactionPrice` ("Lowest price on other factions", Forever) is the cheapest buyout of the same variant on the
ruleset's other houses (`AuctionFactionSql.BEST_OTHER`, the figure behind the market browser's cross-faction gap);
missing when no other house lists it. On retail, stackable goods are commodities and prices are per unit. On Forever and MoP Classic realm
houses `price` and `p25` are per listing (a whole stack), so comparisons that mix stack sizes are rough there; per-unit
realm-house prices are a follow-up (they need a snapshot change).
`saleRate` ("Sale rate") and `soldPerDay` ("Sold per day") are the market and crafting searches' figures
(`SaleMetricSql`, see [auction-snapshot-storage.md](auction-snapshot-storage.md)): the TSM regional metric where one
exists (retail), else our own 14-day estimate of the variant (market) or the crafted output's variant (crafting) from
`auction_sale_daily`, so they work on every game version. The TSM-only figures stay the optional `tsmSaleRate` and
`tsmSoldPerDay`. Because the expressions read `tsm.`, the market search joins TSM whenever a rule or sort uses them.
In tables, `saleRate`/`tsmSaleRate` and `soldPerDay`/`tsmSoldPerDay` share the browser's sale columns (shown once: TSM where it has data, else our estimate, as in the market browser).

Missing values (no TSM metric, no vendor price): a comparison with a missing value is false, except `ne` and
`notContains`, which match it (`<expr> IS NULL OR <expr> <> ?`); a field target `ne` matches when either field is
missing.

A dashboard "works on" the game versions all its fields share.

## Evaluation

- `dashboard/DashboardEvaluator.kt`: a rule becomes `<expr> <op> ?` with a bound (positional) parameter; a field rule
  `<exprA> <op> <exprB> * ?` (percent / 100, bound; both fields of the same numeric type); `contains`/`notContains`
  become `LIKE`/`NOT LIKE ? ESCAPE '!'` with `%` around the escaped value. Groups become `((a AND b) OR (c))` and are
  added to the WHERE of the existing market (`AuctionSearchRepository`) or crafting (`CraftingSearchRepository`) search
  as a `RuleFilter`, with the same paging (25 rows), row mapping and indexes. The sort expression and direction come
  from the registry and the enum only. No SQL is ever built from user text. Without a sort the rows are ordered by
  item name, ascending; a sort on a field that is not sortable is an `invalidValue` problem, and the rows fall back
  to item name in the requested direction.
- The game version is the realm's (`AuctionContextService`, so `forever-…` and `classic-…` slugs work as in search).
- Problems (`group`, `rule`, `code`, `field`): `unknownField`, `fieldUnavailable` (the realm's game version lacks it,
  or it needs sign-in), `invalidValue` (value does not parse, the condition is not allowed for the field, the target
  has both or neither of `value` and `field`, the target field's type differs, more than 2 text rules, or the group is
  empty).
- A group with a problem is left out of the result and reported. When every group is left out the answer has no rows,
  only the problems: a rule is never silently false. Columns and the sort with problems are reported (no group or
  rule index) and ignored.
- Three separate budgets per minute per signed-in user or client address answer 429 ProblemDetail when spent:
  previews 30 (`wae.dashboards.previews-per-minute`), saved dashboard rows 120 (`wae.dashboards.rows-per-minute`)
  and public search 120 (`wae.dashboards.searches-per-minute`).
  Only the SSR server reaches the backend, and it sets `X-Forwarded-For` to the address express resolved with
  `TRUST_PROXY_HOPS` (default 1), so the backend keys on the right-most hop. The client address is right only when
  exactly that many proxies stand in front of the SSR server. Counts are in memory per backend instance; past 10 000
  caller/budget pairs in a minute, new callers share one overflow bucket per budget. SSR-side API calls carry no
  client address, so the dashboards UI (#136) loads rows and previews in the browser only, never during SSR.

## API

| Endpoint | Access |
| --- | --- |
| `GET /dashboards/fields?source=&gameVersion=&locale=` | anyone |
| `POST /dashboards/preview` (definition, region, realmSlug, locale, page ≤ 10000; rate limited) | anyone |
| `GET /dashboards/{id}/rows?region=&realmSlug=&locale=&page=` (page ≤ 10000; rate limited) | anyone for public or published default; owner for own |
| `GET /dashboards/defaults` (published, in admin order; `isHidden` per caller) | anyone |
| `GET /dashboards/public?query=&tag=&source=&page=` (rate limited) | anyone |
| `GET /dashboards/{id}` | anyone for public or published default; owner for own |
| `GET POST /profile/dashboards`, `PUT DELETE /profile/dashboards/{id}`, `PUT /profile/dashboards/order` | signed in, own only |
| `POST /profile/dashboards/{id}/copy`, `POST /profile/dashboards/{id}/pull-parent` | signed in |
| `PUT /profile/dashboards/defaults/{id}/hidden` (`{ hidden }`, 204; 404 unless a published default) | signed in, own state only |
| `GET POST /admin/dashboards`, `PUT DELETE /admin/dashboards/{id}`, `PUT /admin/dashboards/order` | `admin` |

Preview and rows answer `{ source, marketRows | craftingRows, page, problems }`; the rows reuse the market and
crafting search row schemas. Public, hidden and published are fields on the `PUT`.

- Dashboards in responses carry `copyCount` and `gameVersions` (the versions the source and every known field of the
  definition support, as in "works on"), never the owner.
- Defaults are never hidden for everyone: each signed-in user hides published defaults for themselves. On defaults,
  `isHidden` is the caller's choice (false for anonymous callers and in `/admin/dashboards`); the defaults list and
  public search still return hidden defaults, and the UI filters them.
  Hiding or un-hiding a default that is no longer published answers 404 (its hidden row stays until the default is
  deleted). A user dashboard's own `isHidden` is shown to its owner only; other viewers see false.
- Public search covers public user dashboards and published defaults (`kind: default`); filters and paging apply to
  both. It answers `{ items, page }`, 25 per page, newest content first. `query` (≤ 100 chars) matches title or
  description, `tag` (≤ 32) one tag exactly, both case-insensitive; `page` ≤ 10000; an unknown `source` answers 400.
- `parentId` and `parentChanged` follow the parent only while the caller can see it (on own lists, the owner):
  otherwise `parentId` is null and `parentChanged` false. `parentChanged` means the parent changed after the copy was
  made or last pulled.
- Create, copy and update answer the `Dashboard` (201, 201, 200); delete and order answer 204.
- Create and copy append at the end; the 51st dashboard (per user, or default) answers 409, and on copy a full list
  answers 409 before the source's visibility is checked. The limit, the copy's visibility check and pull-parent's
  parent check are part of the same SQL statement as the write; a lock conflict is retried once, then answers 409.
- A blank title answers 400. Tags are trimmed; blank, too long (after trimming) or duplicate (case-insensitive) tags
  answer 400. For defaults `isPublic` is published and `isHidden` is ignored.
- Order bodies are `{ ids }` (`maxItems: 100`) and must list every dashboard of the list exactly once (else 400).
- A copy is private, not hidden, and keeps the source as `parentId`. Pull-parent replaces only the definition (title,
  description, tags and switches stay) and syncs `parent_synced_at`; without a parent, or when the parent is no longer
  visible to the caller (deleted or made private), it answers 409.
- Another user's private dashboard answers 404 (get, update, delete, copy, pull-parent); unpublished defaults answer
  404 outside `/admin/dashboards` (admins included: only the admin endpoints list and edit them). `/profile` never
  reaches defaults and `/admin/dashboards` never reaches user dashboards (`DashboardScope` in
  `DashboardRepository.kt` fixes the SQL of each scope).

## Frontend

- Navigation order: Dashboards, Market, Crafting, …, Admin last. In `app.routes.ts` `dashboards` is the first child
  under `:region/:realm`, and `admin` stays last.
- Routes: `/:region/:realm/dashboards` (page), `…/dashboards/new`, `…/dashboards/:id/edit`, `…/dashboards/:id`
  (all rows), `…/dashboards/public`; `/admin/dashboards` and its editor.
- Dashboards page: one list, the user's own dashboards first (their order, drag or Move up/down), then the published
  defaults (admin order) with a "Default" badge. Hidden own dashboards and defaults the user hid (`PUT
  /profile/dashboards/defaults/{id}/hidden`) show only with "Show hidden". Empty dashboards (rows loaded with none
  and no rule problems, or "Doesn't work on …" for the realm's game version) are left out unless "Show empty (n)" is
  on (remembered per browser in `localStorage`); cards stay until their rows load, and a dashboard just saved from
  the editor stays listed. Each card has a "⋯" menu (Open, Copy or "Sign in to copy", Edit, Make public/private,
  Hide/Unhide, Move up/down, Delete) and a compact preview (item first, then the first two number or gold columns,
  five rows); the title opens all rows. The preview is a small table when the card is at least 640 px wide (measured
  in the browser; row cards on the server and before measuring) and two-line row cards below that; the full table on
  the rows page and in the editor switches to cards below 900 px page width. The "Market value" column shows
  `p25Price`, or the listing price when there is no p25. The realm is not repeated (the nav shows it).
- Rule problems from the API are shown on cards and the rows page ("This dashboard has rules that can't run here",
  with an editor link for the owner or an admin) instead of "No items match".
- Editor: form on the left (details, source, rule groups, columns, sort), live result on the right on desktop
  (sticky, count always visible), below on phones with a sticky "Show result (n)" bar. Save, Back and "Unsaved
  changes" sit beside the title. Each rule is one line: Field, condition (symbol shown, words in the list), value or
  "% of" a field, and "Compare to" ("An amount" or a compatible column). A rule without a value is "not applied
  yet": left out of the preview and blocks Save. New rules start on Price `<` (Profit `>` for crafting). Problems
  say what to enter. Edits re-run the preview (debounced). The admin editor adds "Test on" (realms and houses of
  the selected region grouped by game version) beside Back and Save.
- Public dashboards list published defaults too (Default badge); a default the user hid offers "Add to my
  dashboards" instead of Copy.
- Delete, Update from original and leaving with unsaved changes ask in the app's confirm dialog; actions confirm with
  a toast.
- Anonymous visitors see published defaults and public dashboards and are asked to sign in to save or copy.
  Profile-based defaults ask them to sign in.

## Presets

`dashboard/DashboardPresets.kt` seeds them through `SavedDashboardService` (not migration data), so admins edit,
unpublish, reorder or delete them like any default. The seed runs on backend start when
`app.dashboards.seed-presets` is true (default; `false` in the `test` profile) and inserts the presets only when there
are no defaults at all, logging one line. Check and inserts run in one transaction while a MariaDB named lock
(per schema, `dashboard-preset-seed:` + MD5 of the schema name, under 64 characters) is held, so only one instance seeds; a failure is logged and rolls the whole seed back, and
the next start retries. Admin edits are never overwritten; deleting every default re-seeds the presets on the next
start. "Works on" follows from the fields.

| Preset | Source | Rules (one group) | Sort | Works on |
| --- | --- | --- | --- | --- |
| Profitable crafts that sell | crafting | `profit >= 1g`, `roi >= 20`, `saleRate >= 10`, `soldPerDay >= 3`, `outputListingAgeHours < 24`, `roi <= 2000` | profit desc | retail, forever |
| Profitable crafts you know | crafting | the same and `knownRecipe = true` (sign-in) | profit desc | retail |
| Fast-selling crafts | crafting | `profit > 0`, `roi >= 10`, `saleRate >= 30`, `soldPerDay >= 20`, `outputListingAgeHours < 24`, `roi <= 2000` | soldPerDay desc | retail, forever |
| Deals below market value | market | `price <= 70 % of marketValue`, `price <= 70 % of usualPrice` and the flip guards | soldPerDay desc | all |
| Trade goods under market value | market | `itemClass = 7`, `price <= 80 % of marketValue`, `price <= 80 % of usualPrice` and the flip guards | soldPerDay desc | all |
| Dips below the region average | market | `price <= 75 % of tsmMarketValue`, `tsmMarketValue >= 90 % of tsmHistorical`, `price >= 1g`, `tsmSaleRate >= 20`, `tsmSoldPerDay >= 3` | tsmSoldPerDay desc | retail |
| Expensive items at half the region value | market | `price >= 1000g`, `price <= 50 % of tsmMarketValue`, `price <= 50 % of tsmHistorical`, `tsmSaleRate >= 5` | price desc | retail |
| Gear flips | market | two groups, `itemClass = 4` (armor) or `2` (weapon), each with `price <= 60 % of usualPrice`, `price >= 1g`, `saleRate >= 5` | price desc | all |
| Cross-faction: buy here, sell elsewhere | market | `price <= 70 % of otherFactionPrice`, `price >= 1g`, `saleRate >= 20`, `soldPerDay >= 3` | soldPerDay desc | forever |
| Cross-faction: buy elsewhere, sell here | market | `otherFactionPrice <= 70 % of price` and the same three guards | soldPerDay desc | forever |
| Nearly sold out | market | `quantity <= soldPerDay`, `price >= 1g`, `saleRate >= 30`, `soldPerDay >= 3` | soldPerDay desc | all |
| Below vendor sell price | market | `price < vendorSellPrice` | vendorSellPrice desc | all |

Flip guards: `price >= 1g`, `marketValue >= 500 % of vendorSellPrice`, `saleRate >= 20`, `soldPerDay >= 3`. All are
published.

The thresholds are the community conventions collected in the Tradewright addon's market research (none comes from
a peer-reviewed source), tried on production data:

- Profit is before the 5 % auction cut, so break-even is about 5.3 % return; 20 % leaves about 15 %, the low end of
  the usual 15–30 % target. Buying at 80 % of market value and selling at 100 % leaves the same 15 %.
- A listed price is not a sale: every preset except the vendor one asks for a sale rate and sales per day. Sale rate
  10 % is CraftSim's queue threshold; below about 3 sold a day our estimate rests on one or two vanished listings.
  Without these the old "Profitable crafts" listed 4,499 recipes on one retail realm, led by single 10,000,000g
  listings that never sell; with them 214.
- Crafts above 2,000 % return are left out: there the output price is almost always a listing nobody pays (a 15g
  elixir listed at 991g). Real high returns on production, such as Forever's Mooncloth at about 1,700 %, stay in;
  some cheap but real crafts above the limit are lost.
- The crafting search itself caps a crafted item's price at 3× its usual price, as it does for reagents, so an
  output listed at many times its usual price no longer shows that as profit. A single reagent unit listed far below
  the rest still makes a craft look cheap.
- A market value under 5× the vendor price is skipped: the deposit (a share of the vendor price) eats the margin.
  The 1g floor keeps copper-priced goods out, which filled the Forever lists.
- The snapshot's own p25 can sit far above what the item usually costs (joke listings lift it), so the two flip
  presets also ask for the same discount against `usualPrice`: the lower of two references decides. Two retail
  presets compare with TSM's 14-day and 60-day values instead; requiring the 14-day value at 90 % of the 60-day one or more separates a dip from a
  falling market, and the expensive-item preset takes the lower of the two references.
- Gear is bought at 60 % (the research's figure for bind-on-equip items) of the usual price and asked for a sale
  rate of only 5 %: it sells slowly, and the 3-a-day rule of the other flips would leave none. On retail the usual
  price is TSM's per item, so it ignores item-level variants.
- The cross-faction presets leave 30 % between the houses because the neutral house's cut is not known. Their sale
  figures are the selected house's, so "sell elsewhere" still needs a look at the other house, and prices on Forever
  realm houses are per listing (see Fields).
- "Nearly sold out" is the scarcity signal (under a day of sales listed). On retail the sales figure is the region's,
  so it is exact for commodities and rough for realm-house items.

Not expressible with today's fields: listing depth at the deal price (so no reset flips), destroy (disenchant,
mill, prospect) margins, and absolute floors per game version
(1g is small on retail). "Milling and prospecting" is still left out: the catalogue's mass mill and prospect recipes
list one arbitrary output (sometimes the herb or ore itself) and no field names the recipe.
