import { isPlatformBrowser } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  linkedSignal,
  PLATFORM_ID,
  Signal,
} from '@angular/core';
import { rxResource, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink, RouterLinkActive } from '@angular/router';
import { Observable } from 'rxjs';

import { AddonDataApiService } from '@api/generated';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { toQuality } from '@core/utils/filter';
import { gameVersionOptions } from '@core/utils/forever-realm';
import { PageFrameComponent, PillToggleComponent } from '@ui';

export type AddonGameVersion = 'retail' | 'forever';

/** The `gameVersion` query param, else the selected realm's version when it has addon data, else retail. */
export function injectAddonGameVersion(): Signal<AddonGameVersion> {
  const params = toSignal(inject(ActivatedRoute).queryParamMap);
  const realm = inject(RealmSelectionService).selected;
  return computed(() =>
    (params()?.get('gameVersion') ?? realm()?.gameVersion) === 'forever' ? 'forever' : 'retail',
  );
}

/**
 * Loads `stream` whenever `params` change and keeps the last answer while the next one loads, so filters
 * keep their focus. Profile API calls need the browser's session, so nothing loads on the server.
 */
export function addonResource<P, T>(
  params: () => P | undefined,
  stream: (params: P) => Observable<T>,
) {
  const browser = isPlatformBrowser(inject(PLATFORM_ID));
  const resource = rxResource({
    params: () => (browser ? params() : undefined),
    stream: ({ params }) => stream(params),
  });
  const value = linkedSignal<T | undefined, T | undefined>({
    source: () => (resource.hasValue() ? resource.value() : undefined),
    computation: (next, previous) => next ?? previous?.value,
  });
  return { value, error: computed(() => !!resource.error()) };
}

/** An item's name, or its id while the item is not in the catalogue yet. */
export function addonItemName(item: { readonly itemId: number; readonly name?: string | null }) {
  const itemId = item.itemId;
  return item.name ?? $localize`:@@addonData.item.unknown:Item ${itemId}:itemId:`;
}

export function addonQuality(quality: string | null | undefined) {
  return toQuality(quality ?? undefined);
}

/** "All characters" and one option per "Name-Realm" key. */
export function addonCharacterOptions(keys: readonly string[] = []) {
  return [
    { id: '', label: $localize`:@@addonData.character.all:All characters` },
    ...keys.map((key) => ({ id: key, label: key })),
  ];
}

/** Header cell classes shared by the addon data tables. */
export const ADDON_HEADER = 'ee-label px-3 py-2';
export const ADDON_NUMBER_HEADER = `${ADDON_HEADER} text-right`;

export const addonPeriodOptions = () => [
  { id: '7', label: $localize`:@@addonData.period.7:7 days` },
  { id: '30', label: $localize`:@@addonData.period.30:30 days` },
  { id: '90', label: $localize`:@@addonData.period.90:90 days` },
  { id: '3650', label: $localize`:@@addonData.period.all:All` },
];

/** Page chrome of /profile/addon-data: title, tabs, game version and the empty and error states. */
@Component({
  selector: 'app-addon-data-frame',
  imports: [PageFrameComponent, PillToggleComponent, RouterLink, RouterLinkActive],
  template: `
    <ee-page-frame
      i18n-title="@@addonData.title"
      title="Addon data"
      i18n-eyebrow="@@addonData.eyebrow"
      eyebrow="Profile"
    >
      <ng-content select="[addonDataIntro]" />
      <nav
        class="flex flex-wrap gap-1 border-b border-white/10"
        aria-label="Addon data"
        i18n-aria-label="@@addonData.tabs.label"
      >
        @for (tab of tabs; track tab.path) {
          <a
            #link="routerLinkActive"
            [class]="
              'rounded-t-md px-4 py-3 font-semibold ' +
              (link.isActive
                ? 'bg-surface-container-highest text-primary'
                : 'text-on-surface-variant hover:text-on-surface')
            "
            [routerLink]="tab.path"
            queryParamsHandling="preserve"
            routerLinkActive
            [routerLinkActiveOptions]="{ exact: true }"
            ariaCurrentWhenActive="page"
            >{{ tab.label }}</a
          >
        }
      </nav>
      @if (gameVersion(); as version) {
        <ee-pill-toggle
          label="Game version"
          i18n-label="@@addonData.gameVersion"
          [options]="gameVersions"
          [value]="version"
          (valueChange)="selectGameVersion($event)"
        />
      }
      @if (error()) {
        <p
          class="rounded-md border border-error/30 bg-error/10 px-3 py-2 text-sm text-error"
          role="alert"
          i18n="@@addonData.loadError"
        >
          Your addon data could not be loaded. Try again later.
        </p>
      } @else if (empty()) {
        <p
          class="rounded-lg border border-white/10 bg-surface-container-high p-6 text-on-surface-variant"
          i18n="@@addonData.empty"
        >
          No addon data for this game version yet.
          <a class="font-semibold text-primary underline" routerLink="/profile/addon-data"
            >Upload your SavedVariables folder</a
          >
          to see your inventory, sales and profit here.
        </p>
      } @else {
        <ng-content />
      }
    </ee-page-frame>
  `,
  host: { class: 'flex min-h-0 flex-1 flex-col' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AddonDataFrameComponent {
  private readonly api = inject(AddonDataApiService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);

  /** Shows the game version toggle; the upload tab has none. */
  readonly gameVersion = input<AddonGameVersion | null>(null);
  readonly error = input(false);

  /** No finished private import of this game version yet. */
  protected readonly empty = computed(() => {
    const imports = this.imports.value();
    return (
      !!imports &&
      !imports.some(
        (item) =>
          item.personal && item.status === 'complete' && item.gameVersion === this.gameVersion(),
      )
    );
  });
  private readonly imports = addonResource(
    () => this.gameVersion() ?? undefined,
    () => this.api.listAddonImports(),
  );

  protected readonly gameVersions = gameVersionOptions().filter(({ id }) => id !== 'classic');
  protected readonly tabs = [
    { path: '/profile/addon-data', label: $localize`:@@addonData.tabs.upload:Upload` },
    {
      path: '/profile/addon-data/inventory',
      label: $localize`:@@addonData.tabs.inventory:Inventory`,
    },
    {
      path: '/profile/addon-data/sales',
      label: $localize`:@@addonData.tabs.sales:Sales and purchases`,
    },
    { path: '/profile/addon-data/profit', label: $localize`:@@addonData.tabs.profit:Profit` },
  ];

  protected selectGameVersion(gameVersion: string): void {
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: { gameVersion },
      queryParamsHandling: 'merge',
    });
  }
}
