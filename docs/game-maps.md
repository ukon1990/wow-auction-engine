# Game maps, contributed item sources and prices

Item detail shows where an item comes from (sold by, dropped by, salvage, taught by) from players' contributed
Tradewright data, and a "Where to get it" map with the places the addon saw.

## Data

- Contributions live in the `contrib_*` tables (V32+), keyed by game version and hashed collector. Aggregates are
  computed on read (`gamedata/ItemSourceRepository.kt`), so an admin block is a delete. Users cannot withdraw
  contributions: deleting an import or all personal data keeps them, and "Delete all my personal data" (Profile)
  hands the account's imports and collectors to one random `anonymous:<uuid>` owner (and a random collector hash),
  so player counts stay right and nothing links them to the account.
- Item ids in the contributions (loot, vendor wares, salvage, recipes, deposits, scanned prices) feed the hourly
  item discovery of their game version (`ItemJdbcRepository.findMissingItemIds`), so dropped and sold items get
  names and icons even when they are never on the auction house. A run downloads at most 5 000 ids per version,
  contributed-only ids last, so made-up ids in an upload cannot crowd out auction and recipe ids or exceed the per-run cap. Ids Blizzard does not return (for Forever: from
  neither `static-forever` nor Classic Era) are listed on admin Items → Discovery tab (`?tab=discovery`), with Retry.
- Places keep the addon's `{ uiMapID, x, y }` (0..1 on that map).
- Sightings (V52, `contrib_place.seen`): the upload also sends each NPC's `seenPlaces`
  (`TradewrightSourcesDB.npcs[id].seenPlaces`: where the player stood when the NPC's nameplate came into view; the
  addon skips spots near a known loot place), stored as places with `seen` set (in the key, so a spot can be both).
  They are approximate: the NPC was within nameplate range of the spot, not on it. Zone places and NPC/object pages
  return `seen: true` per spot (a spot both looted and sighted counts as looted; loot places come first under the
  place caps); atlas counts, bubbles, kind filters and spawn areas include them, and the World map draws them as
  lighter dashed "Seen near here" pins. Farming routes and item sources ("Where to get it") use loot places only, like
  the addon's `RouteLogic`.
- NPC facts (V42, `contrib_npc` columns, `NpcFacts` in the spec): the browser reads each NPC's level range, its
  profile (`TradewrightSourcesDB.profiles[]` with texts from `texts[]`: title, classification, creature type id or
  text, family text, race, skinning kind, packed reaction `alliance * 10 + horde` turned into hostile/neutral/friendly)
  and the most seen at once and within ten minutes over its maps. Per collector, levels and counts only widen and the
  other facts take the newest upload's value; on read (`gamedata/NpcFactsRepository.kt`) the widest level range, the
  largest counts and per fact the newest import's value win. Family ids without a name are not sent. `contrib_npc.faction`
  is the faction of the players who saw the NPC, not the NPC's own, and is not shown.
- NPC names come from the addon (`contrib_npc.name`, newest import's non-null one). Inside instances the game client
  hides unit names and facts, so dungeon mobs arrive without them. An hourly background job
  (`gamedata/wowhead/WowheadNpcLookup.kt`, V51 `wowhead_npc`) looks up contributed NPCs without a contributed name on
  Wowhead's tooltip endpoint (`nether.wowhead.com/tooltip/npc/<id>?dataEnv=1` for retail, `/forever/tooltip/...` for
  Forever, `/mop-classic/...&dataEnv=15` for MoP Classic, English only, the sections the frontend links), one request
  a second and at most 200 a run, retrying 5xx with backoff. A MariaDB `GET_LOCK('wowhead-npc-lookup')` lets only one
  of the backends sharing the database run a batch (the others skip that run). A 429 is retried once after its
  `Retry-After` (at most 60 s, else 2 s); a second 429 ends the run with one warning (status only). It stores the name, level range and
  classification (elite, rare, rare elite; Wowhead's Forever tooltips do not mark bosses) per game version, NPC and
  locale; a miss is stored with no name and asked again after 30 days (`wae.world.npc-names.retry-misses-after`).
  Reads fall back to it in one place: `npcNameOf` (`gamedata/ItemSourceRepository.kt`, used by every NPC name in World
  places, NPC pages, dungeon mobs, routes, item sources and search) and `NpcFactsRepository` (levels and
  classification when no collector read levels). Contributed values always win. Only the NPC id and game version are
  sent. Off with `WAE_WOWHEAD_NPC_NAMES_ENABLED=false` (`wae.world.npc-names.enabled`; off in tests).
- Players are people: every `players` count and minimum-player threshold counts distinct accounts
  (`addon_collector.owner_subject`), not collectors (one per addon install). Counts still sum per collector and epoch,
  as two installs record different events. No account identity leaves the server.
- Patches (V47, #149): the upload sends the game build of each epoch (`epochBuilds` from
  `TradewrightSourcesDB.epochBuilds[epoch]`, an index into `builds[] = { build, version }`), stored per collector and
  epoch in `contrib_epoch_build`; epochs of older uploads have an unknown build. The current patch of a game version is
  the version (major.minor.patch) of the newest build number contributed for it that is not newer than the live build
  wago.tools lists for the product (`wow`, `wowf`; read hourly in the background by `GameMapCatalog.refreshLiveBuilds`
  into `LIVE_BUILDS`, never on request threads). So one player's upload moves it to a new patch, but PTR, beta or
  bogus builds cannot: they are dropped at import and ignored if already stored. While the live build is unknown
  (MoP Classic, or wago.tools unreachable since start) the newest contributed build counts. Community statistics
  follow one rule (`addon/ContribBuildScope.kt`): per group (a loot source, a salvage key or group, an item's sales)
  only current-patch data is used when it alone meets the minimum sample (20 kills or loots of the source, 20 salvage
  casts, `wae.addon.min-sale-players` posting accounts for sale rates), else all data. Gathering a corpse follows the
  rule of the NPC's kills, so gathered items and the kills they are divided by (value per kill with a profession) come
  from the same patches. A group is `current` when the rule chose current data or all of its rows (for sales: every
  sale, not every account) are current. Zone kill and node-loot totals sum the scoped places. Responses carry `dataBuild`
  `{scope: current|mixed|olderOnly, build}` (`build` the current patch, for `olderOnly` the newest older one if known;
  absent while no build is known): drop tables, value per kill and place cards (`WorldSource`, `WorldPlace`), item
  sources (`droppedBy`, `salvage`), destroy yields and community sale stats. Sales have no epoch, so a sale counts as
  current from the first upload of the current patch (`contrib_epoch_build.created_at`). Stored statistics
  (`contrib_salvage_stat`, `contrib_sale_stat`) follow a new patch at their next refresh (the owner's upload or the
  nightly run); until then they read as `olderOnly` once their stored patch is no longer the current one. Vendor,
  trainer and place facts are newest-wins facts, not samples, and are not scoped. The frontend chip
  (`shared/data-build`) shows "Patch X" for `current`, "Includes older patches" for `mixed` (the reason as tooltip
  and screen-reader text), a gold warning "Only from an older patch (X)" for `olderOnly` (compact rows show only this
  one), and nothing without a `build` (all data predates uploads with builds). The sale-rate chip shows only when the
  community values are the ones shown.

## Map pictures (`gamedata/map/`)

- Read from the game's own files through wago.tools (`/api/builds`, `/db2/<Table>/csv`, `/api/casc/<fileId>`),
  product `wow` for retail and `wowf` for Forever. Nothing comes from player uploads.
- Outdoor maps from continents down (the main `UiMapAssignment` has `WMOGroupID` 0, the map has a WDT and the uiMap
  type is continent, zone, dungeon, micro or orphan): the continent's minimap tiles from the WDT `MAID` chunk, cropped
  to the assignment's world rectangle, so the addon's 0..1 coordinates fit without conversion. This ports
  `build-minimap-tiles.mjs` and `Tradewright_MapTileLogic.lua` from the Tradewright repository.
- Caves, buildings, dungeons and floors (WMO maps), world and cosmic maps, and maps without minimap tiles: the game's
  map art (`UiMapXMapArt`, `UiMapArtTile`, layer 0), which already fits the uiMap's 0..1 space.

### Tile pyramids

- Large maps (continents cut from minimap tiles, whatever their size) are drawn at the textures' own resolution
  (256 px per 533⅓ yards, Eastern Kingdoms about 20 000 × 13 000 px, maxZoom 7), so their zones need no tiles of their
  own on the World page; others at most 4096 px on the longer side.
- The whole picture is never held: the most detailed level is drawn one 256 px row of tiles at a time from the
  textures that row needs (fetched per row, kept only while a row touches them), and each lower level is halved from
  2 × 2 tiles of the level above as their rows complete (one row of tiles per level in memory, about 20 MB for a
  continent). Tiles are uploaded as they are made (`MapPictureRenderer.renderPyramid`).
- Tiles no texture covers (open sea, outside the map) are not stored; their requests answer 404 once the map is built,
  and the frontend draws nothing there. Tiles only partly covered (coasts, the padded right and bottom edges, and
  lower-level tiles built from such children) are PNG with alpha, transparent where the map has nothing, so a
  continent sits on the world map art without black borders; fully covered tiles are JPEG.
- Builds resume: before a build, the picture's fingerprint prefix is listed once; stored tiles are not drawn again (nor their textures
  downloaded) and are read back only where a missing tile of the level below, or the preview, needs them. An
  interrupted continent build (restart, crash, wago.tools failure) therefore continues where it stopped. A stored tile
  that cannot be read back is logged, and the level below is drawn without it.

### Storage and serving

- S3 (Europe bucket), `maps/<gameVersion>/pictures/<fingerprint>`. The fingerprint hashes what the picture is drawn
  from: the texture file ids and their places, the size cap and the picture format (`PICTURE_FORMAT` in
  `MapPictureService`, raised whenever pictures are drawn differently). A new game build therefore draws only maps whose
  textures or layout changed; a texture Blizzard repaints under the same file id is not noticed (admin "full rebuild").
  `maps/<gameVersion>/current/<uiMapId>.json` (`StoredPicture`) points each map at its picture and names the game build
  it was last checked against. A map not checked against the current build is queued when its tiles are asked for (or
  by an import, or the admin); the check reads only the tables and the continent's WDT, and the old picture is served
  until a changed one is built. Pictures from before fingerprints stay under `maps/<gameVersion>/<build>-v<format>/<uiMapId>`
  and are adopted (pointer written, nothing drawn) on their first check: in the same build directly, else from the
  newest of the last 3 older build folders when that build's tables give the same fingerprint (otherwise that picture is
  served while the new one is drawn). Each picture prefix holds:
    - tiles `…/<z>/<x>/<y>.jpg` (256 × 256, JPEG 0.82, or PNG for partly transparent tiles under the same key and URL;
      the tile endpoint answers with the type its first bytes show): level `maxZoom` is the full picture, each lower
      level halves it, level 0 fits one tile; `width`/`height` bound the picture.
    - `….jpg`, the first level within 2048 px as one picture (for maps whose tiles predate `meta.json`).
    - `…/meta.json` `{width, height, maxZoom, tileSize, build}` (`build` is `<fingerprint>-v<format>`), written last as the "complete" marker, then the pointer; `picture` in
      the listings comes from the pointer (cached in memory for 5 minutes per map, also when missing; a listing or atlas reads
      the uncached ones 8 at a time).
    - Size: a continent stores about 4/3 × its land tiles at 15–30 KB, roughly 50–130 MB per continent picture;
      zones a few MB.
- `GET /api/maps/{gameVersion}/{uiMapId}/tiles/{z}/{x}/{y}` and `GET …/picture` serve them with a one-day
  `Cache-Control`; the frontend adds `?v=<build>` (the picture's `build`) to tile URLs, so a picture drawn again is not
  hidden by cached tiles. A tile asked for with `v` comes from that picture's own prefix while it exists, so a page
  opened before a newer picture never gets (and caches) tiles of the other one.
  A map without `meta.json` counts as not built: stored tiles are served while the rest is queued.
- A request never builds a picture. If none is stored, the answer is 404 when the map has no picture or is not shown,
  otherwise 503 with `Retry-After: 60` while it is queued.
- Shown maps: those with contributed places, their parents up to the root (zone, continent, world, cosmic) and the
  other floors of their multi-floor maps (`GameMapTables.shown`). Only these get pictures, so anonymous requests cannot
  make the server fetch every map. Completing a contributing import queues the maps it added places to, and their
  parents.

### Build queues

- Two single-thread workers, each deduplicated per map with a bounded queue: one for large maps (continents, 15–40
  minutes each because wago.tools rate-limits the thousands of texture downloads) and one for everything else, so
  zones and dungeons never wait behind a continent. Builds log progress every 1000 tiles.
- wago.tools rate-limits (HTTP 429 with `Retry-After`); a 429 pauses every wago.tools request (both builders) for its
  `Retry-After`, then the request retries, up to 20 times; two downloads at a
  time. A failure leaves the stored tiles for the next try.
- Client tables stay in memory for 6 hours per game version; after a failed load the older tables stay in use and the
  next try waits 5 minutes. An optional table (floors, map links, dungeon journal) whose columns changed is logged and
  left out, which turns off only that part. Localized names and continent tile lists are kept per build.
- A map whose build failed is not tried again for an hour; a map without tiles or art is remembered per build.
- Progress is kept in memory per map while it is queued or building (`MapPictureService.buildStatus`): when it
  started, tiles stored (kept tiles of a resumed build count as done) and the pyramid's tile count, known once the
  first texture sets the size (all levels, an upper bound since empty tiles are left out). The atlas reports it as
  `building`; it is gone once the build finishes or fails.
- Admins see and steer the queues from the status page's Background tab (`docs/admin-monitoring.md`): queue builds
  again (clearing the hour's failure and "no picture" findings) or rebuild built maps, overwriting tiles in place.

### World atlas (`GET /api/world/{gameVersion}/atlas?locale=&itemId=`)

The World page draws one flat map in the coordinate space of the game version's root map: the parentless uiMap of
the highest kind (retail Cosmic 946, Forever Azeroth 947). `WorldAtlas` is `{rootId, maps}`; each `WorldAtlasMap` has
`id`, `name`, `type`, `parentId`, `hasPicture`, `picture` (tile metadata, null until built), `places` (on the map),
`totalPlaces` (with every map inside it), the same per kind in `placesByKind` and `totalPlacesByKind` (`{node, mob,
vendor, trainer}`, classified like zone places' `role`; with `itemId`, only the places of the NPCs and objects of the
item's sources, as `GET /items/{itemId}/sources` `places`; cached like the zone list per item), and:

- `rect`: the map on the root (0..1), composed up the parent chain from each map's place on its parent: through the
  parent's `UiMapAssignment` on the same map (the one holding the child's middle, else the first), else the client's
  `UiMapLink` (Cosmic → Azeroth, Outland, Draenor, Shadowlands). Each place is shrunk around its middle to the shape
  of the map's picture (links and some assignments, such as retail Eastern Kingdoms on Azeroth, do not keep it), so a
  picture drawn into its `rect` is not stretched. Null for maps in a space of their own (dungeons,
  instances, maps outside the root), which open as their own map.
- `entrance`: for maps without `rect`, the root spot of their entrance from the dungeon journal
  (`JournalInstance` → `JournalInstanceEntrance` world position on a parent's map); about 500 of retail's 900 dungeon
  maps have one. Null otherwise.
- `floor`: `{group, index, name}` from `UiMapGroupMember` when the map is one floor of several; floors of one group are
  all listed, so the frontend can offer floor buttons.
- `minimapMapId`: the game map whose minimap tiles make the picture (continents, zones and smaller open-world maps);
  null when the picture is map art.
- `building`: `{state: queued|building, done, total, etaSeconds}` while this server builds the picture (`total` 0 and
  `etaSeconds` null until known; the ETA is from the rate of tiles stored since the start), else null. In memory per
  backend instance.

WoW Forever has no `UiMapLink`, `UiMapGroupMember` or dungeon journal (wago.tools answers 400, read as "no table"):
its continents sit on Azeroth through assignments, and floors and entrances are null. Places of a map come from
`GET /api/world/{gameVersion}/zones/{mapId}/places`.

### World page (frontend)

`features/world/world.page.ts` with `shared/map-picture/` (`MapPictureComponent` with an `atlas`, `atlas-layers.ts`)
and `features/world/world-atlas.helpers.ts`:

- One Leaflet map (`CRS.Simple`) in root coordinates: the root is 256 map units wide (zoom z draws it 256 · 2^z px
  wide), 3:2 like the map art until the root has a built picture. Every map with a `rect` sits there; nothing is
  switched while zooming or dragging.
- Pictures, deeper maps above: maps with a built `picture` get a tile layer whose 256 px tiles are canvases drawn from
  the map's own pyramid tiles (`tileDraws`): the level whose pixels match the map's size on screen, scaled up beyond
  its greatest level, clipped to the map. Only cosmic and world maps show their art (tiles, else the single picture);
  continents and zones only their minimap tiles (`minimapMapId` set), never their art, so no rectangle of art covers
  the world map. A continent's rect may reach past the root (Forever's Kalimdor from x −0.19, Eastern Kingdoms to
  1.16): its assignment spans sea the world art leaves out, which its transparent sea tiles do not cover. A zone draws
  nothing of its own when a map above it has the same `minimapMapId`: that map's tiles show the zone, and until they
  are built the zone waits too (no patchwork on the world art; only the continent's build is queued). Zones on
  another game map than their continent keep their own. Source tiles are drawn at whole canvas pixels and the canvases
  use `mix-blend-mode: plus-lighter`, so no seams show between tiles at fractional zooms. Built continent and zone tiles show at every zoom (zoomed out from
  the pyramid's coarse levels, a few tiles), so the world map art shows only under the sea and where a continent's
  tiles are not built yet. Tiles are fetched with an abort signal that is fired when Leaflet unloads the tile; a 503
  tile is asked for again after 30 s.
- Continents and zones without a built picture, in view and at least a quarter of it wide, get one tile request
  (`tiles/0/0/0`) to queue their build; the page fetches the atlas again every 3 minutes, every 20 s while a map in
  view or the selected map or one of its parents is `building`, and redraws only when the atlas without `building`
  changed, keeping the view. A status note on the map names the first such map (selected chain first), waiting or
  its percentage and minutes left, how many more are building, and that the map updates on its own. A failed fetch is tried again every 10 s; until the first one succeeds the page says the
  map is being prepared.
- Going down from the root, maps with places that are at least 40% of the view wide are expanded: their own places
  show as pins (`getWorldZonePlaces`, fetched once per map and placed through the map's rect), smaller maps inside as
  one count bubble. Bubbles, entrances and the "has places" checks count `totalPlacesByKind` of the kinds not hidden
  by the kind filters, of the picked item (`?item=`, fetched with `itemId`) only; the kind filters show the places of
  each kind in view (expanded maps, their dungeons and the bubbles). Dungeons (no rect) of an expanded map show at
  their `entrance`. Pins are drawn again only when the expanded maps change, not on every move.
- The current map is, of the maps with places (`totalPlaces`, the root included) under the view's centre, the one
  closest in width to the view, so zoomed out it is the world or a continent; the selected map stays when another
  fits as well (floors on one spot). It sets the heading, the place list and `?zone=` (replacing the history entry).
  Picking a zone in the list, search or a bubble always flies the map to it, also when it is already the current one;
  a fetched atlas does not move the map. The hidden flat map (a dungeon is open) reports no view.
- An item picked in the search (`?item=<id>`, kept by every zone change) narrows pins and place list to the places
  of `getItemSources` (NPCs and objects that drop or sell it) and flies once to the map with most of them.
- Maps without a rect (dungeons, caves, floors) open as their own map (`?zone=<id>`) with floor buttons for their
  `floor.group` and "Back to <zone>", which returns to the flat map where it was. The zone list and the "Dungeons and
  floors" chips reach them without the map, including those without an entrance.

## World value

`gamedata/WorldValue.kt`, on `GET /api/world/{gameVersion}/zones/{mapId}/places` and the NPC and object pages when
`region` and `realmSlug` are given:

- `worth` (`LootWorth`): one kill's (or object loot's) coin and items, each item at the better of its vendor price
  and, when it sells at least once a day, its AH price after the 5% cut (Tradewright's `FarmLogic`).
- `worthByProfession` (#150): `base` (= `worth.total`), `skinning`, `herbalism`, `mining` (the corpse's counted gather
  loot of that profession's results ÷ the kills of the collectors and epochs that have a counted gather record for
  the NPC, which is gathers per kill × value per gather for a player who gathers; 0 when they recorded no kills),
  `pickpocket` (one pickpocket's coin and items, only with pickpockets recorded) and `enchanting` (per kill, amount ×
  max(0, community disenchant value − item value) of the gear the kills dropped, from `DestroyValueSql`, see
  [destroy-value.md](destroy-value.md)). `worthWithProfessions` is `base` plus the applied professions' parts; the
  World page sorts by it client-side.
- Professions (`professions` query parameter, comma list of `WorldProfession`, empty for none, unknown gives 400):
  without it, a signed-in caller's saved choice (`addon_setting.world_professions`, V45, `worldProfessions` on
  `GET/PUT /api/profile/addon-data/settings`; a PUT without it keeps it), else the Skinning, Herbalism, Mining and
  Enchanting skill lines (393, 182, 186, 333) of the characters in their current personal addon import of that game
  version (`addon_character.skill_line_ids`, V46, sent as `characters[].professions` from the addon's profession
  keys; retail and Forever), else of their profile characters (`user_character_profession_profile`, retail only),
  else none. Responses carry the applied `professions`. Pickpocketing is never a default (no class data).
- Differences from issue #150: there is no per-character choice (the defaults merge all characters of the import),
  and the saved choice is one list for all game versions. Once saved, it replaces the defaults for good: the UI has
  no way back to "unsaved", so later uploads or profile changes no longer change the World professions.

### Gathering filter

The addon files corpse loot under gather keys (`g<npcId>`, `source_kind = 'gather'`), and on WoW Forever it files the
kill loot there again. A gather result counts (`countedLootSql` in `gamedata/GatherLootSql.kt`) only when it is a
gathering material and the gather record has more of it than the kill record of the same collector, epoch and NPC;
what counts is the difference (`countedSql`, for `amount` and `held`), so a Forever record that mixes the kill copy
with real skinning keeps the skinned part. The cost: on retail, a real gather of an item the kills also dropped
counts only beyond the kill amount. A gather record with no counted result is left out (`countedSourceSql`), so
Forever's pure copies disappear. Applied to the item sources ("Skinning and gathering"), the NPC page drop tables,
the place list's item counts and the values. The checks are joins by primary key (`countedLootJoins`: the kill row,
the item's base and override rows, its subclass), not a lookup in `v_item`, which MariaDB materialises over the
whole catalogue: over all 537 Forever loot rows of the branch data the filter takes about 1 ms instead of 21 ms.

Gathering materials are Trade Goods (class 7) of these subclasses (retail and Forever use the same ids):

| Subclass | Profession | Seen as gather results |
| --- | --- | --- |
| 6 Leather | skinning | Light, Medium, Heavy and Thick Leather, Heavy and Thick Hide |
| 9 Herb | herbalism | none yet (herb-gathered corpses) |
| 7 Metal & Stone | mining | only Forever kill copies (Solid Stone) so far |
| 1 Parts | none (engineering salvage) | none yet |
| 10 Elemental | none (mining or herbalism on elemental and plant mobs) | only Forever kill copies (Elemental Earth) |

Parts and Elemental show under "Skinning and gathering" and on the NPC page but add to no profession's value:
engineering is no World profession, and Elemental results do not say which profession gathered them. Left out
because they appeared only as kill copies: cloth (5), meat (8), other trade goods (11: gems, fangs, claws), junk (15),
consumables, gear and recipes. Forever's gather `opened` still counts the copied kills, so its value per gather loot
on the NPC page is diluted; the per-kill values do not depend on it.

## Farming routes

`GET /api/world/{gameVersion}/routes` (#151, `gamedata/route/`; `region` and `realmSlug` required, `goal=gold|item`
with `itemId`, optional `mapId`, `professions` as for zone places, `level`): one route per map, up to 10, best first.
`RouteRepository` reads each map's places, loot tallies (loots opened and coin per loot kind) and priced loot whole,
without the World page's place cap, under the gathering filter and the patch rule; `RouteTargets` and `RouteRating`
port the addon's maths, `RoutePlanner` is the loop. The item goal looks at every map with a place of an NPC or object
whose counted loot held the item.

Which targets count, what they are worth per loot, and how routes are rated and ranked follow the Tradewright addon's
`RouteLogic` (`Targets`, `SourceCounts`, `GatheringProfession`, `SourceWorth`, `WantedPerLoot`, `ItemRoutes`,
`RateRoutes`); the constants (`FEW_LOOTS`, `GOOD_SHARE`, `MAX_ROUTES`) live in `RouteRating.kt`.

- **Tallies:** a mob is up to three tallies (kills, gathering from its corpse, pickpocketing), a node or chest one.
  Each tally's worth per loot is its coin and items over **its own** loots opened (`SourceWorth`): gathering is divided
  by the gathers done, not by the gatherers' kills as on the World page.
- **Which count** (`SourceCounts`): kills always, pockets with Pickpocket. A corpse's and an object's gathering
  profession is the one whose materials (Trade Goods 6 Leather, 7 Metal & Stone, 9 Herb) most of its loots held
  (`GatheringProfession`); with that profession the **whole** tally counts (elemental, parts and other items too),
  without it none of it. An object with no gathering materials is a chest and counts for everyone; as in the addon,
  one held herb or ore makes it a node. Every tally needs loots opened; a mob that was only skinned or only
  pickpocketed is still a target.
- **Target:** `perLoot` is its counting tallies' worth added up, `loots` the most loots opened of any of them; the
  wanted item's `wantedPerLoot` is its amount per loot added up over them and `share` the largest held ÷ opened.
  Disenchanting is not part of it (the addon's `SourceWorth` has no such term), so Enchanting changes no route.
- **Item goal:** a map's route has the targets with the item; the map's targets of a type (mob or node) the route has
  none of are `onTheWay`, ordered by worth per loot and then the addon's key (`npc:12`, compared as text); they are
  not in the stops, figures, rating or order.
- **Figures:** `loots` = Σ target loots; `perLoot` = round(Σ target perLoot × loots ÷ loots); `wantedPerLoot` and
  `share` weighted the same way. For the item goal `perLoot` is still the whole worth per loot, as in the addon.
- **Rating:** `fewLoots` under 20 loots (`FEW_LOOTS`), else `good` at 75% (`GOOD_SHARE`) or more of the best
  `perLoot` among routes that are not `fewLoots`, else `ok`. Sorted by rating (good, ok, fewLoots), then `perLoot`,
  then map id (the addon leaves ties to table order). `dataBuild` is the oldest patch rule among the targets; `players`
  the most accounts behind any one spot.
- **Expected loot** (`drops`, the addon's `TargetDrops`): per item of the counting targets (not on the way), a
  target's amount per loot and value per loot are its tallies' `SourceWorth` figures added up, its chance the largest
  held ÷ opened, its way that of the tally with the largest share (`wayOfGetting`: kill, pickpocket, the gathering
  profession or chest); the route weights them by loots like the figures. Most valuable first, then item id, at most
  30 (`MAX_DROPS`). The World panel lists them under the stops with per lap = amount per loot × kills per lap.

What the website adds to the addon's routes:

- **Gold goal:** the addon only routes items; the gold route of a map takes every counting target with the same sums,
  and a map whose targets are all worth nothing has none.
- **Level:** with `level`, mobs whose lowest seen level is more than 3 above it, and "??" bosses, are left out; a map
  loses its route when more of its targets are out of range than in. Unknown levels count as in range.
- **Item values:** the website's item value (`FarmLogic.ItemValue` on the requested house's prices) and community
  loot under the patch rule (#149) instead of the player's own loot.
- **Loop and per hour:** below; display only.

The loop and per hour are **website-only estimates** for display; they never change the rating or the order:

- **Stops:** the targets' spots in yards (the map's size from its main UiMapAssignment, else 3000 yards wide at the
  picture's shape), grouped greedily: a spot joins the first stop whose middle is within 60 yards. A target's kills
  per lap at a stop are its spots there, at most its `seenAtOnce`.
- **Loop:** the 60 most valuable stops, nearest neighbour from the best one, then 2-opt (at most 50 rounds); then one
  stop at a time is dropped while that raises per hour (a far stop that costs more time than it gives), so the stops
  can leave out targets the figures count.
- **Time:** lap = loop length ÷ 7 yd/s (running, straight lines) + 8 s per kill or node, + 3 s per kill when an
  applied profession gathers from the corpse. Per hour = per lap × 3600 ÷ max(lap, 300 s respawn): a short lap waits
  for its spawns; copper for gold, the item for the item goal. The response states these assumptions
  (`assumptions`).
- **Cost:** three queries per map (places, tallies, priced loot) plus its NPC facts, cached per game version, house
  and map; professions, level and goal are applied in memory, so other options on a house reuse them. Finished
  responses are cached per game version, house, goal, item, map, professions, level and locale. Both caches keep
  entries for `wae.world.routes-cache` (default 5 minutes), are bounded (500 responses, 1000 maps) and compute a key
  once when requests for it arrive together. Measured on the branch data (Forever, 14 maps, at most 357 places on
  one): the gold goal for a new house takes about 0.45–0.55 s (3.8 s for the very first request after a start, which
  also loads the game's map tables); other professions, levels or an item on that house then take 25–90 ms, and a
  repeated request about 10 ms. Without the place cap, a map's cost grows with its places.

## Dungeons

Issue #152; `gamedata/DungeonService.kt`, `DungeonRepository.kt`, `DungeonValue.kt`. Uploads send the addon's
`dungeons[epoch][instanceID] = { runs, seen, looted }` and `instances[instanceID] = name`; they are stored per
collector and epoch in `contrib_dungeon_run`, `contrib_dungeon_npc` and `contrib_instance` (V49), counts only growing
within an epoch like loot tallies, names as the client gave them (no locale). A row may hold at most 500 mobs of one
NPC per run (400 otherwise); only rows of a collector's epoch with runs count.

- `GET /api/world/{gameVersion}/dungeons` and `/dungeons/{instanceId}` (Retail and Forever, public): runs, players
  (accounts), mobs met per run (per mob the larger of seen and looted, as retail hides creatures in dungeons), level
  range from the mobs' NPC facts, and on a house **value per run**. Players can't loot every mob, so a dungeon is
  valued from the mobs observed per run (per mob max(seen, looted) / runs, the "mobs per run" count, `observedPerRun`)
  × the drop rates and value per kill from the loot tallies, part by part (`worthByProfession`, the World page's value
  per kill), with the applied professions. Mobs seen but never looted have no tallies and add 0. The detail adds the
  mobs and a combined drop table per item and way of looting: observed per run × amount per loot (gathering per
  gathering kill and only with the item's profession, pickpocketing only with Pickpocket; those rows are marked as
  estimates). The addon can't see nameplates inside instances, so seen is often 0 and the numbers equal the
  looted-based ones until uploads carry seen counts.
- Patch rule: a dungeon's runs are its sample (at least 5 current-patch runs); seen and looted follow the runs' epochs.
  Value per kill keeps each mob's own loot rule.
- The load per game version and house is cached for `wae.world.dungeons-cache` (default 5 minutes); professions
  apply after it.
- World search returns `dungeons` with runs by name; an NPC page lists the `dungeons` with runs it was met or looted in.
- Frontend: the World page's "Dungeons" tab (`?list=dungeons`, `world-dungeons.component.ts`) and the dungeon page
  (`world/dungeon/:instanceId`, `world-dungeon.page.ts`); uploads send both sections from
  `utilities/process/addon-contribution-section.ts`.

## Decisions

- Pictures are built on demand in the background from wago.tools, not by an admin script reading a local game
  install: no CASC reader or upload step is needed, and new builds are picked up on their own.
- JPEG (tiles 0.82, single picture 0.85 at most 2048 px), not WebP: the JDK writes it without extra libraries. PNG
  only for partly transparent tiles, which JPEG cannot hold; kept under the `.jpg` key so tile URLs stay one pattern.
- Tiles (like web maps) so the item map can zoom in to the textures' detail without sending one huge image.
- Continents at full resolution, streamed row by row and halved level by level, instead of capping them: the World
  page's flat map shows the minimap down to native detail, and memory stays bounded on small instances.
- Build progress lives in S3 (the stored tiles), not in a table: resuming needs one listing and no schema.
- WMO maps (caves, buildings, dungeons, floors) use the game's map art instead of stitched WMO minimaps.
- Only maps with contributed places get pictures, so anonymous requests cannot make the server fetch every map.

## Contributed prices in crafting costs

`RecipeReagentPricingSql.priceChainSql` prices each reagent per game version and house: the current AH listing,
else the highest of the contributors' newest scans from the last 3 days (`contrib_auction_price`, realm or commodity
house; Forever rows use the auction house id from the addon's scan key, else the house the uploader chose), else the
highest contributed vendor price, rounded up to copper. A vendor price below the AH or scan price
wins and is shown as "Vendor". Taking the highest report means one contributor cannot push prices down; admins can
block a contributor, which removes their rows. Profit history charts still use AH prices only.

When a house is nearly sold out and only absurd listings are left, the AH price is capped at 3× the item's usual price
(`USUAL_PRICE_CAP`): TSM's region market value on retail, else the median of the house's (and commodity house's) daily
average prices of the last 7 days (`auction_stats_daily`). Both are primary-key lookups per item. Without a usual price
the AH price stays as it is. A capped price keeps its "AH" chip with a "capped" hint (`priceCapped` on the item detail
reagents and the destroy results); destroy values use the same chain.

## Auction deposits in crafting profit

Crafting profit (search rows, sort, filters and the item detail's Crafting section) subtracts the expected auction
deposit loss per craft, the Tradewright addon's `FlipLogic.ExpectedDepositLoss` (`DepositLossSql.kt`) at the item's
sale rate: deposit per unit × crafted quantity × (1 − sale rate) ÷ sale rate, i.e. the deposit times the unsold
postings per sale. The sale rate is the one the crafting row already shows (own, community, TSM, else the estimate
from the house's snapshots; on item detail the same order via the item's sale stats); at most 1, and 0.5 when the
item has none or it is 0. The deposit per unit is the median over contributors of `contrib_item_deposit` (the addon's
`TradewrightAuctionDB.auction.itemDepositPerUnit`, recorded when the player posts with their chosen duration; newest
upload per collector wins, per game version, no house). Without a known deposit the loss is 0. Rows return
`depositLoss` and `depositPerUnit` next to `saleRate` and `saleRateSource`. Destroy profit and the profit history
chart are unchanged.
