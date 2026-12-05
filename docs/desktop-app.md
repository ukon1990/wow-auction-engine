# Tradewright desktop app

The desktop app (`desktop/`) keeps the Tradewright addon suite current, fills the data-only addon
`Tradewright_Data` with the website's market, community and personal data, and uploads what the addon recorded
after each play session. It shows the live website in an embedded Chromium (KCEF); the site detects the app and
shows an extra **App** page (`/app`). This file is the contract between the four parts: backend exports, the
desktop shell, the website and the addon.

## Parts and who does what

| Part | Does |
| --- | --- |
| Backend | Writes one market file and a price history in two parts (rollup days, days since) per auction house after each update and a per-region `index.json` of their times, one community file per game version nightly, serves the personal restore (`GET /profile/addon-data/export`). |
| Addon release CI (addon repo) | Uploads the suite zip and `manifest.json` to `releases/addons/`. |
| Desktop shell | WoW folder, installs, addon updates, data file downloads, `Tradewright_Data` files, SavedVariables watcher, self-update, bridge. Talks only to static files and the site. |
| Website (App page) | Sign-in, parsing and uploading SavedVariables (existing code), choosing which houses to download, restore, deleting personal data. |
| `Tradewright_Data` addon | Loads the app-written files and offers read functions to the Tradewright suite. |

## WoW folder and installs

The user chooses a World of Warcraft folder (the one that holds `_retail_`, `_forever_`, …) per game version;
one folder may serve all of them. **A folder is never saved automatically**: `detectWowFolders` only lists what it
finds, and the setup's first step (and Settings → Change) saves the player's choice. Detection looks at the usual
places (Windows `C:\Program Files (x86)\World of Warcraft` and `C:\Program Files\…`, macOS
`/Applications/World of Warcraft`; on Linux both Program Files folders of `~/.wine`, every `~/Games/*` (Lutris)
and Steam `compatdata/*/pfx` prefix) and, on Linux, searches the drives mounted under `/mnt/*`, `/media/<user>/*`
and `/run/media/<user>/*`: breadth-first over folders, at most 6 levels deep, never through symbolic links,
skipping hidden and system folders (`$RECYCLE.BIN`, `System Volume Information`, `node_modules`, `Windows`,
`WindowsApps`, `found.*`), game-related names (`Battle.net`, `Blizzard`, `Games`, `Spill`, `Program Files`, …) and
everything below them first, for at most 3 seconds. A folder counts when a flavour folder in it holds `WTF`,
`Interface` or the game's executable (other Battle.net games have a `_retail_` too). Folders are listed once per
real path, the last played first: `lastPlayedAt` is the newest mtime of any `WTF/Account/*/SavedVariables/*.lua`
or `Wow*.exe` / `World of Warcraft*.app` of the flavour. Settings from before per-version folders (`wowFolder`)
move to every version that folder holds.

Each flavour folder of a chosen folder is an install:

| Folder | `gameVersion` | Supported |
| --- | --- | --- |
| `_retail_` | `retail` | yes |
| `_forever_` | `forever` | yes |
| `_classic_` | `classic` | listed, not managed (the addon does not support MoP Classic yet) |

Accounts are the folders under `<install>/WTF/Account/` except `SavedVariables`, listed with the newest modified
Tradewright SavedVariables file first (then by name; accounts without the files last). The Tradewright files are
`<install>/WTF/Account/<account>/SavedVariables/{Tradewright,Tradewright_AuctionData,Tradewright_Inventory,Tradewright_Professions}.lua`.
The game counts as running when a process named `Wow`, `WowT`, `WowB`, `WowClassic`, `WowClassicT` or
`WowClassicB` (with or without `.exe`; under Wine the loader's first argument counts too) or, on macOS,
`World of Warcraft`, `World of Warcraft Classic`, `World of Warcraft Test`, `World of Warcraft Beta` or
`World of Warcraft Public Test` exists; the app never replaces addon folders or writes SavedVariables while it runs (writing `Tradewright_Data`
files is fine: the game reads them only at login or `/reload`).

## Static files (S3)

Public-read prefixes in the regional `wah-data-*` buckets (`us` → `wah-data-us`, `eu` → `wah-data-eu`,
`kr`/`tw` → `wah-data-as`). The app's base URL per region is configurable (`TRADEWRIGHT_DATA_BASE_<REGION>`) so
it can point at Floci locally.

- `addon-data/v1/<gameVersion>/<region>/<auctionHouseId>.lua.gz`: one market file per auction house, the
  backend's `auction_house` id (Retail realm houses are connected realm ids, commodities negative ids,
  Forever `regionDbId * 1_000_000 + ahId`). `Content-Encoding: gzip`, ETag; the app uses `If-None-Match`.
- `addon-data/v1/<gameVersion>/<region>/<auctionHouseId>.history.lua.gz`: the house's daily average prices of the
  nightly rollup's days of the last 30 (rewritten when the rollup reaches a new day), and `….recent.lua.gz`: the days
  after it, today so far (rewritten after every house update); 404 until the first one.
- `addon-data/v1/<gameVersion>/<region>/index.json`: per house the `updatedAt` of its market, history and recent files and
  the expected next update (`nextUpdate`), all epoch seconds ([`addon-data-export.md`](addon-data-export.md#index)).
- `addon-data/v1/<gameVersion>/community.lua.gz`: community data for a game version.
- `releases/addons/manifest.json` (+ `manifest.json.sig`) and `releases/addons/Tradewright-<version>.zip`: the
  suite (all folders, `Tradewright_Data` included, with empty data files).
- `releases/desktop/manifest.json` (+ `manifest.json.sig`) and the installers: the app's own update feed.

The release base URL is `https://wah-data-eu.s3.eu-west-1.amazonaws.com/` (`TRADEWRIGHT_RELEASES_URL` overrides it;
a `file://` URL works for local testing).

### Manifest signatures

Both manifests are used only with a valid `<manifest>.sig` next to them: the base64 Ed25519 signature over the
exact manifest bytes (`openssl pkeyutl -sign -rawin`). Each feed has its own key, so the addon repository never
holds the key that can ship an app installer: the app embeds both public keys
(`desktop/src/main/resources/release-public-key-app.pem` and `release-public-key-addons.pem`;
`-PappReleaseKey=<pem>` and `-PaddonReleaseKey=<pem>` replace them in a local build) and checks each manifest with
its feed's key. Unsigned or badly signed manifests count as "no update" (one log line; `updateAddons` and
`installAppUpdate` answer 409). Until `desktop/scripts/release-key.sh app|addons` has replaced a placeholder key,
the app refuses that feed's updates and `status.updateSigning` says `"missing"` for it. Release CI signs with
`desktop/scripts/sign-manifest.sh <manifest>` (private key in `RELEASE_SIGNING_KEY`, mapped from the environment
secret `APP_RELEASE_SIGNING_KEY` of the `desktop-release` environment here and `ADDON_RELEASE_SIGNING_KEY` of the
addon repository's `addon-release` environment; never repository secrets, see `infra/README.md`) and uploads the
`.sig` before the manifest. The zip and installers are
bound to the signed manifest by their `sha256`. On Windows, when the running app is Authenticode-signed, the msi
must be validly signed too (by the same subject) before `msiexec` starts.

### Addon manifest (`releases/addons/manifest.json`)

```json
{
  "version": "1.3.0",
  "publishedAt": "2026-12-04T12:00:00Z",
  "zip": "Tradewright-1.3.0.zip",
  "sha256": "<hex of the zip>",
  "folders": ["Tradewright", "Tradewright_AuctionData", "Tradewright_Professions", "Tradewright_Inventory", "Tradewright_UI", "Tradewright_Bags", "Tradewright_Data"],
  "interface": { "retail": [120105, 120107], "forever": [16001] }
}
```

`zip` is relative to the manifest. The zip holds the `folders` at its root. The installed version is the
`## Version:` line of `Interface/AddOns/Tradewright/Tradewright_Mainline.toc` (`Tradewright.toc` as fallback).
The app replaces exactly the `folders` (and removes retired `AuctionHelper*` folders), keeping the
`Tradewright_Data/Data_*.lua` files (market, history, community, personal). A manifest whose version is lower than
the installed one is refused (409, so an
old signed manifest cannot downgrade the suite); the same version reinstalls it (repair).

### App manifest (`releases/desktop/manifest.json`)

```json
{
  "version": "0.2.0",
  "publishedAt": "2026-12-04T12:00:00Z",
  "files": {
    "windows": { "url": "Tradewright-0.2.0.msi", "sha256": "…" },
    "macos": { "url": "Tradewright-0.2.0.dmg", "sha256": "…" },
    "linux-deb": { "url": "tradewright_0.2.0_amd64.deb", "sha256": "…" },
    "linux-portable": { "url": "Tradewright-0.2.0-linux-x86_64.tar.gz", "sha256": "…" }
  }
}
```

`linux-portable` is the Compose app folder (`createDistributable`) as a tarball; the app updates it by unpacking
next to itself and swapping folders on the next start. Releases come from tags `desktop-v<x.y.z>`
(`.github/workflows/desktop.yml`): Windows and macOS installers are signed when the signing secrets exist
(`WINDOWS_CERT_PFX_BASE64`, `WINDOWS_CERT_PASSWORD`; `MACOS_CERT_P12_BASE64`, `MACOS_CERT_PASSWORD`,
`MACOS_SIGNING_IDENTITY`, `MACOS_NOTARY_APPLE_ID`, `MACOS_NOTARY_PASSWORD`, `MACOS_NOTARY_TEAM_ID`), otherwise
unsigned. Upload to S3 needs `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY` and the variable
`DESKTOP_RELEASE_BUCKET`.

### Market file

A Lua chunk, one call per house:

```lua
TradewrightData.Load("market", "<marketKey>", <updatedAtEpochSeconds>, "<rows>", <nextUpdateEpochSeconds|nil>)
```

`nextUpdate` is when the backend expects the house's next Blizzard snapshot (`auction_house.next_update`); the addon's
window footer says when new data is due and that a `/reload` loads it once the app fetched it.

`marketKey` is the addon's market prefix: `<regionNumber>:<connectedRealmId>` for a Retail realm house,
`<regionNumber>` for Retail commodities, `<regionNumber>:ah<ahId>` for a Forever house and
`<regionNumber>:ah<ahId>:c` for its commodities. Region numbers are the game's (`GetCurrentRegion()`:
1 us, 2 kr, 3 eu, 4 tw).

`rows` is one packed string (keeps the file far below the 262,143-constant limit): rows separated by `;`, fields
by `,`:

```
<itemKey>,<minBuyout>,<quantity>,<usualPrice>,<saleRatePermille>,<soldPerDayHundredths>
```

A Retail realm house file also maps every realm of the connected realm to the house, because the addon keys
prices by its own realm id (`GetRealmID()`):

```lua
TradewrightData.Alias("<regionNumber>:<realmId>", "<regionNumber>:<connectedRealmId>")
```

`itemKey` is the item part of the addon's storage key (`<itemID>` or `<itemID>:<ilvl>:<suffix>:<pet>`); prices in
copper; empty field = unknown. The backend writes bare item ids (no item level or suffix; battle pets
`<itemID>:0:0:<speciesID>`), so `GetMarket` falls back from a full item key to its item id.

### History file

`Data_History.lua`, the houses' recent files and then their history files concatenated like `Data_Market.lua`:

```lua
TradewrightData.Load("history", "<marketKey>", <updatedAtEpochSeconds>, "<rows>")
TradewrightData.Alias("<regionNumber>:<realmId>", "<regionNumber>:<connectedRealmId>")
```

Same market keys and item keys as the market file; the recent files carry its `Alias` lines. Rows separated by `;`,
days by `|`:

```
<itemKey>,<day>:<avgPrice>|<day>:<avgPrice>|…
```

`day` is days since 1970-01-01 UTC (`floor(epochSeconds / 86400)`), `avgPrice` the day's average price in copper;
the last 30 days and today so far, days without data left out. A house has several `Load("history", …)` calls with the
same key (its recent and its rollup part; a big house's parts split further, each string below 8 MB): the addon merges
them per item and day, a later call's price of a day winning, so the rollup's final value beats a recent one.

### Community file

```lua
TradewrightData.Load("community", "<gameVersion>", <updatedAtEpochSeconds>, { ... })
```

The table has the shape of the addon's shipped sightings (`Tradewright.SOURCE_DATA`, see the addon's
`Tradewright_SourceLogic.lua`): `npcs`, `objects`, `sold`, `taught`, `tallies`, `yields`, … with
`collected = {}`.

### Personal file

Written by the app on restore, from the JSON the website builds out of `GET /profile/addon-data/export`:

```lua
do local d = { characters = {…}, ledger = { events = {}, income = {…} }, … }
;(function(t)
t[1]={…}
…
end)(d.ledger.events)
;(function(t)
t[501]={…}
…
end)(d.ledger.events)
TradewrightData.Load("personal", "<gameVersion>", <exportedAtEpochSeconds>, d)
end
```

Lua 5.1 allows 262,143 constants per function, which one table expression of a big seller's ledger exceeds, so the
file is chunked like the community file: every table of more than 500 entries (at any depth: ledger events,
salvage log, holdings, income, characters, …) is written as `{}` and filled in pieces of at most 500 entries, lists
by explicit index (order and `nil` holes are kept), maps by key; a nested big table is filled after its parent.

The table holds, in the addon's own saved shapes: `characters` (`TradewrightProfessionsDB.characters` entries:
`meta`, `professions`), `holdings` and `warbandBank` (`TradewrightInventoryDB`), `ledger = { events = {…},
income = {…} }`, `salvageLog`, and `mode` (`"replace"` from the two-way sync, see below). There is no account
field: the addon applies the payload only to the characters it lists, so the logged-in character must be in
`characters`. The app serializes the JSON generically; the website does the shaping:

- objects → tables, arrays → lists, `null` → `nil` (object entries holding `null` are left out);
- other primitives must be `true`, `false` or a finite number, written anew from the parsed value (never copied
  from the request); anything else (an unquoted token such as `(function() … end)()`) fails the call with 400;
- keys that are canonical integers (`-?[1-9][0-9]*` or `0`, up to 15 digits) → numeric keys `[123]`, because the
  addon's saved files key item counts, income days etc. by number (`"007"` stays a string);
- other keys that are Lua names (not keywords) stay bare (`meta=`), everything else → `["key"]`;
- strings escape `"`, `\`, newline and carriage return; other control characters become `\ddd`.

Only integer-string keys become numbers, so a profession table keyed by a numeric skill-line id arrives with numeric
keys; the addon converts profession keys to strings when it merges.

## `Tradewright_Data` addon API

Global `TradewrightData` (all reads are cheap; market houses are unpacked on first use):

| Function | Returns |
| --- | --- |
| `TradewrightData.Load(kind, key, updatedAt, payload)` | Used by the data files only. |
| `TradewrightData.IsAvailable()` | `true` when any data file loaded. |
| `TradewrightData.Alias(fromKey, toKey)` | Used by the market file: `GetMarket(fromKey, …)` reads `toKey`. |
| `TradewrightData.GetMarket(marketKey, itemKey)` | `{ minBuyout, quantity, usualPrice, saleRate, soldPerDay, updatedAt }` or `nil`. |
| `TradewrightData.GetMarketUpdatedAt(marketKey)` | epoch seconds or `nil`. |
| `TradewrightData.GetHistory(marketKey, itemKey)` | `{ [day] = price }` (day = days since epoch UTC, price in copper) or `nil`; same aliases and item-id fallback as `GetMarket`. The suite merges it per day at read time into its own price history (the player's own days always win); nothing is stored. |
| `TradewrightData.GetCommunity(gameVersion)` | the community table or `nil`. |
| `TradewrightData.GetPersonal(gameVersion)` | `table, exportedAt` or `nil`. |
| `TradewrightData.MarkPersonalApplied(gameVersion, exportedAt)` | Remembers (in `TradewrightDataDB`) that a restore was merged, so it is merged once. |

The suite uses it as an optional dependency: server prices as the usual-price baseline and fallback price,
community data as one more sightings store after the shipped data, and the personal restore merged once at
load (ledger events, holdings and characters the local files lack).

## Sign-in

Users sign in once, on the website inside the app; the app has no login of its own and keeps the site's cookies
(session cookies too) in `~/.tradewright-app/kcef-cache`, so the session survives restarts. Signing in is required:
until the site reports a signed-in session the app only updates itself. The page sends `session { signedIn }` after
`ready` and on every auth change; the app keeps it in memory only (every launch starts signed out). While signed
out: no data downloads (the 5-minute loop and `checkUpdates` skip them, again after a sign-out), `updateAddons`
and `writePersonal` answer 401, and `savedVariablesChanged` events are held and sent after sign-in (one per
account). `setHouses`, `clearPersonal`, the app's own update check and `installAppUpdate` work regardless. The
window title and tray tooltip say "Sign in to Tradewright" while signed out.

The main frame shows only the site's origin and the one Cognito hosted UI host, `https://<host>` without a port
(default the production `wah-wow-auction-engine-prod.auth.eu-north-1.amazoncognito.com`, from
`infra/regions.json`; `--auth-host <host>` or `TRADEWRIGHT_AUTH_HOST` for another pool); every other main-frame
navigation is cancelled, and http(s) links open
in the system browser. Popups (`target=_blank`, `window.open`) never open a second window: the site's own open in
place, other sites (Wowhead, CurseForge, …) in the system browser.

## Bridge (website ↔ app)

Only pages on the app's site origin get `window.tradewrightApp`. Requests are JSON:
`await window.tradewrightApp.request({ command, ...args })`. Events arrive as
`window` `tradewright-app` `CustomEvent`s with `detail = { type, ... }`.

| Command | Args | Result |
| --- | --- | --- |
| `status` | | `{ appVersion, os, wowFolders: { retail?, forever?, classic? }, updateAvailable, latestAppVersion, updateSigning: { app, addons }, signedIn, deviceId, deviceName }`; `updateSigning.app` and `.addons` are `"ok"` or `"missing"` (no signing key for that feed). |
| `session` | `signedIn` | The site's sign-in state (see Sign-in). |
| `detectWowFolders` | | `[{ path, installs: [{ gameVersion, lastPlayedAt }], lastPlayedAt }]`, the last played first (never played last); saves nothing. |
| `setWowFolders` | `folders: { retail?, forever?, classic? }` | Saves the folder per game version; each path must come from the last `detectWowFolders` answer and hold that version (else 400). Replaces the whole choice; result as `installs`. |
| `chooseWowFolder` | `gameVersion?` | Opens a native folder picker and saves the folder for that version, or for every version it holds; result as `installs`. |
| `installs` | | `[{ id, gameVersion, path, supported, gameRunning, accounts: [{ name, savedVariablesModifiedAt, baseline: { importId, localModifiedAt } \| null }], addon: { installedVersion, latestVersion, dataAddon } }]`; `id` equals `gameVersion` today; `savedVariablesModifiedAt` and `localModifiedAt` are epoch seconds. |
| `readSavedVariables` | `installId, account` | `[{ name, size, text }]` for the four Tradewright files that exist. |
| `setHouses` | `installId, houses: [{ region, auctionHouseId }]` | Saves which market files to keep current. |
| `setSyncBaseline` | `installId, account, importId, localModifiedAt` | Saves the account's sync baseline (integers; epoch seconds). |
| `trayStatus` | `text` | Sets the tray menu's status line (at most 100 characters), for example "In sync · prices 4 min old". |
| `notify` | `title, body` | Desktop notification from the tray, at most one a minute; `{ shown }`. Clicking it opens the window. |
| `dataStatus` | | `[{ installId, region, auctionHouseId, updatedAt, checkedAt }]`, community too (`auctionHouseId: null`); `updatedAt`, `checkedAt` epoch seconds. |
| `checkUpdates` | | Checks app, addon and data now; `{ app, addon, data }`. |
| `updateAddons` | `installId` | Installs or updates the suite; `{ version }`. Refuses while the game runs and a manifest older than the installed suite. Signed in only. |
| `writePersonal` | `installId, gameVersion, exportedAt, payload` | Writes `Data_Personal.lua`. Signed in only. |
| `clearPersonal` | | Empties `Data_Personal.lua` in every install. |
| `installAppUpdate` | | Asks in the app's own dialog, downloads and verifies the new installer, starts it and quits. |
| `getSettings` / `setSettings` | `{ syncPersonal, contribute, startWithSystem, autoUpdateAddons, closeToTray, notifyUpdates, deviceName, siteLocale }` | App settings, see below. |

| Event | Detail |
| --- | --- |
| `ready` | Bridge installed on this page. |
| `savedVariablesChanged` | `installId, account` (after logout or `/reload`, debounced). |
| `dataUpdated` | `installId` |
| `updateAvailable` | `kind: "app" \| "addon"`, `version` |
| `addonsUpdated` | `installId, version` (an automatic addon update finished) |
| `syncRequested` | The tray's "Sync now": the page runs its sync check. |

Details the app fixes:

- **Errors** reject the Promise with an `Error` whose `code` is HTTP-like: `400` invalid arguments (unknown or
  unsupported install, account that is not a folder under `WTF/Account`, folder not from the last detection, region not `us|eu|kr|tw`, wrong types),
  `401` not signed in (`updateAddons`, `writePersonal`), `403` page not on the site's origin, `404` unknown command,
  `409` not now (game running or an older manifest version for `updateAddons`, `Tradewright_Data` not installed for `writePersonal`, no newer app
  version or no validly signed manifest, self-update in development, `declined` in a confirmation dialog), `500`
  anything else. The page never passes paths of its own: `setWowFolders` takes only paths the app detected.
- **Confirmations** are the app's own dialog window (Compose, styled like the site's confirm dialog, not the page's):
  before `installAppUpdate`, and before `setSettings` turns `startWithSystem` from false to true (it changes the
  computer). `syncPersonal` and `contribute` save without one: they only steer what the page uploads. Cancel, Escape
  or closing the dialog → 409 `declined`, nothing changes.
- **Install ids** are the game version (`retail`, `forever`, `classic`): one install per version, each from its
  chosen folder. Commands that act
  on an install accept only supported ones.
- **`readSavedVariables`** answers with the whole text of each file through CEF's message router. Its answers go
  through shared memory, tested with an 80 MB file (about 1.5 s on Linux), so no file serving is needed. Files
  are decoded as UTF-8.
- **`setHouses`** takes at most 64 houses and refreshes and rewrites the data files of that install at once;
  `dataUpdated` follows.
- **`checkUpdates`** returns `{ app: <status>, addon: { latestVersion }, data: <dataStatus> }`.
- **`setSettings`** takes any subset of the settings and returns the saved settings:

  | Setting | Default | Meaning |
  | --- | --- | --- |
  | `syncPersonal` | `true` | Two-way sync of the player's addon data. |
  | `contribute` | `false` | Anonymous contribution after each session. |
  | `startWithSystem` | `false` | Login item, starting hidden in the tray. |
  | `autoUpdateAddons` | `true` | When a signed addon manifest is newer, signed in and the game is not running, the app installs it into every supported install that has an older suite (on sign-in, every 6 hours and on `checkUpdates`, under the data-file lock) and sends `addonsUpdated`. |
  | `closeToTray` | `true` | Closing the window hides it to the tray; `false` quits. Without a system tray closing always quits. |
  | `notifyUpdates` | `false` | A desktop notification once per available addon or app version. |
  | `deviceName` | host name | Shown with this device's uploads; trimmed, 1–64 characters. |
  | `siteLocale` | `en` | One of `en de es fr it ko pt ru zh`; the window opens `<site origin>/<siteLocale>/app` at the next start (`TRADEWRIGHT_URL` overrides the whole start URL in development). |

- **`deviceId`** is a random UUID created once and kept in `settings.json`; `status.deviceName` is the
  `deviceName` setting.
- **`writePersonal`** needs `gameVersion` equal to the install's, `exportedAt` epoch seconds and an object
  `payload`.
- **Events** are not replayed: one sent while no site page is loaded (for example `updateAvailable` at start) is
  lost, so the page reads `status` and `installs` after `ready`.

## Two-way sync

The player's own addon data (`syncPersonal`, on by default) moves both ways between the SavedVariables and the
server. The page decides; the app stores the baseline and writes files. The page runs the check on start, every
10 minutes and after `savedVariablesChanged`.

- **Baseline** per install and account (`setSyncBaseline`, returned in `installs`): the server import id and the
  local SavedVariables mtime at the last successful sync.
- **Local changed**: `savedVariablesModifiedAt > baseline.localModifiedAt`. **Server changed**: the newest complete
  personal import id ≠ `baseline.importId` and not uploaded by this `deviceId`.
- **Only local changed** → upload (with `deviceId` and `deviceName`); baseline = the new import id and the current
  mtime.
- **Only server changed** → `writePersonal` with `mode = "replace"` (the addon replaces holdings, warband bank and
  professions of the payload's characters and unions ledger events, income and salvage); baseline = the server
  import id and the current mtime. The addon's merge at the next login changes the files, which then counts as a
  local change and uploads the merged state.
- **Both changed** → conflict: nothing moves; the App page asks "This computer" or "Server (device, time)", and
  `notify` tells the player. This computer → the baseline first takes the server's import (keeping the old
  local time, so the files still count as changed), then upload: an upload that has to wait (Forever questions, a
  restart) stays due instead of asking again. Server → write as above.
- **Two computers at once**: uploads send `expectedImportId` (the baseline import id, `0` without one; stored with
  the import as `expected_import_id`). `POST .../complete` locks the caller's imports of that game version and
  answers 409 (`code` `sync-conflict`, `currentImportId`) when the newest complete personal import is another one;
  the import stays uncompleted (the page deletes it) and the next check sees the conflict. Without the field
  (website uploads) there is no check.
- **No baseline yet** (first sync on a device): a server import and local files both exist → the conflict
  question; only one side exists → take that side.
- **`syncPersonal` off** → no uploads or downloads of personal data (the contribution still uploads after each
  session when `contribute` is on).

## Desktop shell

- Development: `bun run start:desktop` (root) opens the app against the local frontend on 4200,
  `start:desktop:production` against the live site, `test:desktop` runs the tests.
- Linux: CEF runs with `--ozone-platform=x11` (through KCEF's app handler; KCEF's `addArgs` never reach the
  browser's command line), because the app window is an X11/XWayland window. On a Wayland desktop CEF would
  otherwise open its own empty native window next to the app window.
- Files live in `~/.tradewright-app/` (`TRADEWRIGHT_HOME` overrides it; owner-only permissions on POSIX):
  `settings.json` (device id, WoW folder per game version, houses per install, ETag/`updatedAt`/`checkedAt` per data file, app
  settings, sync baselines), `data/<gameVersion>/<region>/<id>.lua`, `data/<gameVersion>/<region>/<id>.history.lua`, `<id>.recent.lua`,
  `data/<gameVersion>/community.lua` (gunzipped cache), `data/<gameVersion>/<region>/index.json`, `kcef-bundle/` and `kcef-cache/` (the browser),
  `updates/` (downloaded installers).
- Data checks poll each region's `index.json` (ETag, cached as `data/<gameVersion>/<region>/index.json`) and download
  a house's market, history or recent file only when the index has a newer `updatedAt` than the cached one (or nothing is
  cached). The next check is at the earliest `nextUpdate` of the player's houses, at least 1 and at most 30 minutes
  away; 2 minutes when a house is past its `nextUpdate` or the index is ahead of the file (the export is still running).
  Without an index (404), for a house not in it, or when its `nextUpdate` is more than 2 hours past (the index is no
  longer written), its files are checked with `If-None-Match` every 5 minutes. Signed out no data checks run;
  `checkUpdates` runs one at once, with the same rules. The community file (written nightly) is checked every 6 hours and comes from
  the bucket of the install's first house (`eu` without houses). 404 and 403 count as "no file yet". `Data_Market.lua` is the
  cached house files of the install concatenated, `Data_History.lua` their cached recent and then history files concatenated,
  `Data_Community.lua` the cached community file; all are
  written through a temp file and a move, only when `Tradewright_Data` exists, and again after `updateAddons`.
- The app and addon manifests are checked at start and every 6 hours.
- KCEF downloads the CEF runtime into `kcef-bundle/` at first start without a pinned hash, so until then its
  integrity relies on TLS to the KCEF download host; release builds should bundle the CEF runtime in the installer
  instead (follow-up).
- Addon install: the zip is checked against `sha256`, unpacked into a hidden folder in `AddOns` (entries outside
  it fail the install, entries outside `folders` are skipped), then each folder is swapped in, rolled back on
  failure; when an old folder cannot be moved back, the hidden `.tradewright-old-*` folder is kept and its path
  logged. Deleting never follows symbolic links: a symlinked addon folder (a developer's checkout) is replaced by
  removing only the link. Addon installs, data refreshes and personal writes share one lock, so they never overlap.
- Self-update by system: Windows runs `msiexec /i`, macOS `open` on the dmg, the deb `xdg-open`; a portable Linux
  copy (the app folder is writable, a deb installs under `/opt`) unpacks the tarball to `<appDir>.update`, starts
  itself with `--after-update <pid>`, and that start waits for the old process, swaps the folders and starts the
  new launcher. Under `./gradlew run` self-update and autostart are off.
- Closing the window hides it to the tray (`closeToTray`); without a system tray it quits. The tray menu: a
  disabled status line (the page's `trayStatus` text; "Sign in to Tradewright" while signed out), Open Tradewright,
  Sync now (sends `syncRequested`, opens nothing), Check for updates, Quit.
  Start with system writes `HKCU\Software\Microsoft\Windows\CurrentVersion\Run`, `~/.config/autostart/tradewright.desktop`
  or `~/Library/LaunchAgents/net.jonasmf.tradewright.plist`, each starting the app with `--hidden` (tray only).
- Command line `--site <url>` (Gradle: `-Psite=<url>`) or environment `TRADEWRIGHT_URL` (start page in development, the argument wins; its origin becomes the site origin; default
  `https://tw.jonaskf.net/<siteLocale>/app`), `TRADEWRIGHT_RELEASES_URL`, `TRADEWRIGHT_DATA_BASE_<REGION>`,
  `TRADEWRIGHT_HOME`, `TRADEWRIGHT_DEBUG_PORT` (DevTools port, development only), `--auth-host <host>` or
`TRADEWRIGHT_AUTH_HOST` (the Cognito hosted UI host the window may show, see Sign-in; the argument wins).
