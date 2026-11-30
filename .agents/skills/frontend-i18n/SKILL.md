---
name: frontend-i18n
description: >-
  Audit and update Angular UI translations (XLF catalogs) for The Ethereal Exchange (wow-auction-engine) frontend.
  Use when adding UI strings, checking missing or stale translations, syncing locale files after extract-i18n, or
  working on localization.
---

# Frontend UI i18n (Angular XLF)

The frontend localizes UI strings with **Angular compile-time i18n** and XLIFF 1.2 catalogs under
`frontend/src/locale/`. Each locale is a separate build served under its own prefix (`/en`, `/de`, …).

## Quick reference

| Item | Location |
|------|----------|
| Source catalog (English) | `frontend/src/locale/messages.xlf` |
| Locale catalogs | `frontend/src/locale/messages.{locale}.xlf` |
| Locale registry for the scripts | `frontend/scripts/i18n/config.mjs` |
| Angular build locale map | `frontend/angular.json` → `projects.EE.i18n` |
| Runtime locale list and labels | `frontend/src/app/core/services/locale-support.ts`, `locale.service.ts` |
| Strings allowed to stay English | `frontend/scripts/i18n/allowlist.mjs` |

**Supported locales:** `en` (source), `de`, `es`, `fr`, `it`, `ko`, `pt`, `ru`, `zh`.

The build fails on missing translations (`i18nMissingTranslation: error`), so a missing target is a broken build,
not a cosmetic issue.

Game data (item, realm, recipe names) is localized by the **API** from Blizzard data, not by XLF.

## Marking strings in code

Every unit gets an explicit, stable, dotted id (`@@feature.area.key`); this repository has no hash ids.

```html
<h1 i18n="@@auctions.title">Market Browser</h1>
<input placeholder="Search items" i18n-placeholder="@@auctions.search.placeholder" />
```

```ts
return $localize`:@@crafting.results.empty:No recipes match these filters.`;
```

Also mark `aria-label`, `title`, `alt`, tooltips, snack-bar messages and validation errors. Reuse an existing id only
when the meaning is identical.

## Standard workflow

From `frontend/`:

```bash
bun run extract-i18n             # 1. refresh messages.xlf from code
bun run i18n:scaffold-locales    # 2. rewrite locale files from source (keeps targets whose English is unchanged)
bun run i18n:check               # 3. audit
# 4. translate the gaps (below), then re-check
bun run build                    # 5. every locale compiles
```

`bun run i18n:sync` runs steps 1–3.

## Checking translations (for agents)

**Always start with the check script**; don't diff large XLF files by hand.

```bash
cd frontend
bun run i18n:status                              # one line per locale
bun run i18n:check                               # human-readable report (errors fail the command)
bun run i18n:check -- --json                     # machine-readable, preferred for agents
bun run i18n:check -- --locale de                # single locale
bun run i18n:check -- --fail-on untranslated     # also fail on targets that equal English
bun run i18n:export-gaps -- --locale de --out /tmp/de-gaps.json
```

The catalogs carry **pre-existing debt** (missing, stale and obsolete units in every locale). When reviewing or
finishing a change, judge the units your diff added or changed (filter `issues[]` by `unitId`), and report the rest
as existing debt instead of fixing it in an unrelated change.

### JSON report fields

- `ok`: whether the command exits cleanly under `--fail-on` rules
- `sourceUnits`: count of units in `messages.xlf`
- `registry`: whether `config.mjs` and `angular.json` locale lists match
- `locales.{code}`: per-locale stats (`translated`, `untranslated`, `stale`, `missingTarget`, `missingIds`, `extraIds`)
- `issues[]`: flat list with `severity`, `code`, `locale`, `message`, `unitId`, `location`, `sourcePreview`

### Issue codes

| Code | Severity | Meaning |
|------|----------|---------|
| `unit.missing` | error | unit id in source but absent from the locale file (run `i18n:scaffold-locales`) |
| `unit.missing_target` | error | locale file has the unit but no `<target>` |
| `unit.stale_source` | error | English `<source>` changed; translation needs updating |
| `unit.obsolete` | error | locale has a unit that was removed from source (scaffold removes it) |
| `unit.untranslated` | warning | `<target>` equals English (fine for allowlisted brands/acronyms) |
| `unit.cross_locale_de` | warning | a non-German locale copied the German `<target>` |
| `registry.*` | error | locale list or files out of sync between `config.mjs` and `angular.json` |

## Adding or fixing translations

1. `bun run i18n:check -- --json` and filter `issues` for the locale and units in scope.
2. **New or missing targets:** edit `src/locale/messages.{locale}.xlf` and set the `<target>` inside the matching
   `<trans-unit id="...">`, or use the batch flow: `i18n:export-gaps` → translate the JSON →
   `bun run i18n:apply-patches -- --locale de --file /tmp/de-patches.json` (`--dry-run` first).
3. **Stale** (`unit.stale_source`): the English meaning changed; re-translate, don't just copy.
4. Keep placeholders (`<x id="PH" .../>`, ICU plurals/selects) intact and in a sensible order for the language.
5. Use WoW's official localized terms where they exist (Auction House, profession names) rather than literal
   translations.
6. Re-run `bun run i18n:check` and `bun run build`.

Brand names and acronyms allowed to stay English go in `scripts/i18n/allowlist.mjs`.

## Adding a new locale

1. Add the code to `TARGET_LOCALES` in `frontend/scripts/i18n/config.mjs`.
2. Add the code → file mapping in `frontend/angular.json` → `projects.EE.i18n.locales`, plus a serve/build
   configuration like the existing ones.
3. Add it to `SUPPORTED_APP_LOCALES` and `LOCALE_OPTIONS` in `locale-support.ts`.
4. `bun run i18n:scaffold-locales`, translate, `bun run i18n:check`, `bun run build`.

## Manual check

Serve a locale with `cd frontend && bunx ng serve -c de` and open `http://localhost:4200/de` to spot overflow,
truncated buttons and untranslated fragments (see the `gui-dogfood-test` skill).

## Pitfalls

- `scaffold-locales` keeps a target only when its English `<source>` is unchanged: stale units lose their old
  target (it becomes `unit.missing_target`) and obsolete units are dropped. If the old wording helps re-translate,
  read it from `git diff` before or after scaffolding. Never regenerate locale files any other way.
- Match units by the `@@` id; never rename an id just to fix wording (that drops every translation).
- Verify with `bun run build` after large translation changes.
