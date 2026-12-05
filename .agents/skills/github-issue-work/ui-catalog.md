# UI component catalog (wow-auction-engine)

Reference for the **UI/UX expert** and **frontend workers**. Source of truth:
`frontend/ethereal-ui/src/lib/components/`.

**Rule:** Feature code uses existing ethereal-ui components. Do not duplicate form controls,
tables, charts, or layout shells. New primitives belong in `ethereal-ui/` with a Storybook story.

## Storybook

```bash
cd frontend && bun run storybook        # dev (ethereal-ui project)
cd frontend && bun run build-storybook
```

Stories live in `frontend/ethereal-ui/src/stories/ethereal-ui/`. New **shared** components get at least one
dedicated story export — add to the matching group file or a new `*.stories.ts` sibling.

Pattern: `@storybook/angular` `Meta` + `StoryObj`, `moduleMetadata({ imports: [...] })`.
Copy from existing stories under `frontend/ethereal-ui/src/stories/`.

## Shell & layout

| Component              | Path under ethereal-ui        | Use for                          |
| ---------------------- | ----------------------------- | -------------------------------- |
| `PageFrameComponent`   | `shell/page-frame.component`  | Page layout frame; content marked `eePageActions` sits beside the title (wraps below on phones) |
| `TopNavComponent`      | `shell/top-nav.component`     | Top navigation; `showRealm` adds the realm link (desktop) and drawer row (mobile) |
| `SideNavComponent`     | `shell/side-nav.component`    | Side navigation                  |

App-level confirm dialog (not in ethereal-ui): `ConfirmDialogService.confirm({ message, confirmLabel, destructive })`
in `frontend/src/app/core/services/confirm-dialog.service.ts` (CDK dialog, focus trap, Cancel focused, Escape) instead
of `window.confirm`.

## Forms

| Component              | Path under ethereal-ui        | Use for                          |
| ---------------------- | ----------------------------- | -------------------------------- |
| `TextInputComponent`   | `forms/text-input.component`  | Text fields                      |
| `SelectInputComponent` | `forms/select-input.component`| Select dropdowns                 |
| `CheckboxInputComponent`| `forms/checkbox-input.component` | Boolean toggles               |
| `SearchInputComponent` | `forms/search-input.component`| Search fields                    |
| `PillToggleComponent`  | `forms/pill-toggle.component` | Toggle pill groups               |
| `SwitchComponent`      | `forms/switch.component`      | On/off switch (`role="switch"`, label/description, disabled reason) |

Form controls give the input an `id`, wire the label with `for`, and show errors only after the field is
touched (or the form submitted); errors and hints are linked through `aria-describedby`. Shared logic lives in
`forms/field-feedback.ts` (`visibleErrorLines`, `isShownInvalid`, `describedByIds`); reuse it for new controls.
Text, select and pill-toggle inputs take `describedByExtra` for messages rendered outside the control (a
problem under a row of controls); pill-toggle options can be `disabled` one by one. `ee-table` marks a sorted column
with `aria-sort` even when header sorting is off (the sort comes from elsewhere).
`ee-select-input` marks the selected `<option>` itself, so a bound `value` survives options rendering later.

## Primitives

| Component              | Path under ethereal-ui        | Use for                          |
| ---------------------- | ----------------------------- | -------------------------------- |
| `IconButtonComponent`  | `primitives/icon-button`      | Icon-only actions                |
| `BadgeComponent`       | `primitives/badge`            | Status pills                     |
| `QualityBadgeComponent`| `primitives/quality-badge`    | WoW item quality colors          |
| `CurrencyAmountComponent`| `primitives/currency-amount`| Gold/silver/copper display; `compact` drops silver/copper from 1,000 gold |
| `TrendComponent`       | `primitives/trend`            | Percentage change as ▲/▼ with colour; muted when stable or unknown |
| `DropdownComponent`    | `primitives/dropdown`         | Menu actions                     |
| `SlideOverPanelComponent`| `primitives/slide-over-panel`| Side panels                     |
| `GlassPanelComponent`  | `primitives/glass-panel`      | Glass-style containers           |
| `CopyButtonComponent`  | `primitives/copy-button`      | Copy-to-clipboard                |
| `TooltipCardComponent` | `primitives/tooltip-card`     | Tooltip overlays                 |
| `TooltipLayerService`  | `services/tooltip-layer.service` | Show any tooltip (template or sanitised HTML) in the fixed root layer; follows the pointer, stays on screen |
| `SymbolIconComponent`  | `primitives/symbol-icon`      | Material symbol icons; names are typed as `SymbolIconName` (`SYMBOL_ICON_NAMES`), so add the SVG case before using a new name (dashboards added `dashboard`, `drag_indicator`, `arrow_upward`, `arrow_downward`, `visibility_off`, `public`) |

## Market & tables

| Component              | Path under ethereal-ui        | Use for                          |
| ---------------------- | ----------------------------- | -------------------------------- |
| `TableComponent`       | `table/table.component`       | Data tables (TanStack); `compactCards` for two-line cards in card view |
| `PaginationComponent`  | `table/pagination.component`  | Table pagination                 |
| `FilterPanelComponent` | `market/filter-panel`         | Filter controls as a panel (mobile drawer); `bare` for use inside a dropdown |
| `FilterBarComponent`   | `market/filter-bar`           | Filters as a row of dropdowns, selects and toggles beside a search field |
| `FilterChipsComponent` | `market/filter-chips`         | Active filters as removable chips (`activeFilterChips`) |
| `ItemTooltipCardComponent`| `market/item-tooltip-card` | Item tooltip cards               |
| `ItemStatCardComponent`| `market/item-stat-card`       | Item stat summaries              |
| `HeatmapGridComponent` | `market/heatmap-grid`         | Crafting heatmaps                |
| `AdminEditableCellComponent`| `market/admin-editable-cell`| Inline admin editing          |
| `ChartComponent`       | `charts/chart.component`      | Highcharts wrapper               |
| `ChartPanelComponent`  | `charts/chart-panel`          | Chart with panel chrome; `emptyMessage` replaces the chart when no series has 2+ points |

Also in the library: `shell/top-nav-item` and `shell/top-nav-dropdown-item` (used by `TopNavComponent`),
`table/columns/` (shared TanStack column helpers) and `market/chart-panel` (market-styled chart panel).
`CheckboxColumn` (`table/columns/checkbox-column`): ticked/empty box for a boolean cell, e.g. row selection in an
`ee-table` with `clickableRows` (admin media failures).

Helpers:

- `eeDate` pipe (`pipes/locale-date.pipe`, `formatLocaleDate`): format dates with the app's format locale
  (`EE_FORMAT_LOCALE`) instead of `toLocaleString`/`DatePipe`, so one page never mixes locales.
- `NAV_ACTIVE_MATCH_OPTIONS` (`shell/nav-active-match`): `routerLinkActive` options that ignore query params,
  so a nav item stays active while filters change the URL.

## Existing story files

Under `frontend/ethereal-ui/src/stories/ethereal-ui/`; update or add one when a shared component changes.

| Group | Stories |
| ----- | ------- |
| `primitives/` | currency-amount, dropdown, glass-panel, icon-button, quality-badge, skeleton, slide-over, symbol-icon-grid |
| `form/` | text-input, select-input, checkbox-input, search-input, pill-toggle, admin-editable-cell, reactive-forms, signal-forms |
| `navigation/` | page-frame, side-navigation, top-navigation |
| `table/`, `market/table/` | table, filter-panel, heatmap-grid, item-stat-card, item-tooltip-card |
| `charts/` | chart-panel |
| `compositions/` | market-browser (full page composition) |

## Feature-local components

Keep **feature-local** components in `features/<name>/` when:

- Layout is unique to one route (e.g. `market-quality-cell.component.ts`)
- Composition of existing ethereal-ui pieces is enough

Examples: `features/market-browser/market-item-cell.component.ts`,
`features/crafting/crafting-percent-cell.component.ts`.

## When to propose a new shared component

Propose **new ethereal-ui** (not feature-local) when:

- The same UI pattern appears in 2+ features or is listed in issue acceptance criteria for multiple screens
- It wraps design-system tokens the way existing ethereal-ui components do
- It is a primitive (button-like, card-like, form control), not page-specific layout

New shared components **must** include a Storybook story before the frontend slice is done.

## UX patterns to copy

| Pattern                        | Reference                                         |
| ------------------------------ | ------------------------------------------------- |
| Market browser table + filters | `features/market-browser/market-browser.page.ts`  |
| Item detail + charts           | `features/market-browser/market-item-detail.page.ts` |
| Crafting browser               | `features/crafting/crafting-browser.page.ts`      |
| Admin SQL editor               | `features/admin/status/admin-sql-editor.component.ts` |
| Admin data tables              | `features/admin/expansions/expansions.page.ts`    |
