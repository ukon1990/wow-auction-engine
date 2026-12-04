import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  ElementRef,
  inject,
  input,
  linkedSignal,
  output,
  signal,
} from '@angular/core';

import { Realm } from '@api/generated';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { factionOptions, realmDisplayName } from '@core/utils/forever-realm';
import { PillToggleComponent, SearchInputComponent, SelectInputComponent } from '@ui';
import { DesktopGameVersion } from '@core/services/desktop-bridge.service';

const REGION_OPTIONS = ['us', 'eu', 'kr', 'tw'].map((id) => ({ id, label: id.toUpperCase() }));
const MAX_RESULTS = 8;

/** Picks a realm (Forever: a house) of the install's game version to add its market data. */
@Component({
  selector: 'app-add-realm',
  imports: [PillToggleComponent, SearchInputComponent, SelectInputComponent],
  template: `
    <fieldset class="grid gap-3 rounded-lg border border-white/10 p-3">
      <legend class="px-1 text-sm font-semibold" i18n="@@desktopApp.addRealm.legend">
        Add a realm
      </legend>
      <div class="flex flex-wrap items-end gap-3">
        <ee-select-input
          class="w-28"
          label="Region"
          i18n-label="@@desktopApp.addRealm.region"
          [options]="regionOptions"
          [value]="region()"
          (valueChanged)="region.set($event)"
        />
        @if (gameVersion() === 'forever') {
          <ee-pill-toggle
            label="Faction"
            i18n-label="@@desktopApp.addRealm.faction"
            [options]="factions"
            [value]="faction()"
            (selected)="faction.set($event)"
          />
        } @else {
          <ee-search-input
            class="min-w-48 flex-1"
            label="Realm"
            i18n-label="@@desktopApp.addRealm.search"
            placeholder="Search realms"
            i18n-placeholder="@@desktopApp.addRealm.searchPlaceholder"
            [showLabel]="true"
            [value]="query()"
            (valueChanged)="query.set($event)"
          />
        }
      </div>
      @if (results().length) {
        <ul
          class="flex flex-wrap gap-2"
          i18n-aria-label="@@desktopApp.addRealm.results"
          aria-label="Realms"
        >
          @for (realm of results(); track realm.slug) {
            <li>
              <button
                type="button"
                class="min-h-11 rounded-full border border-white/10 bg-surface-container px-3 text-sm hover:bg-white/5 focus:outline-none focus-visible:ring-2 focus-visible:ring-primary-container disabled:opacity-60"
                [disabled]="adding() === realm.slug"
                [attr.aria-busy]="adding() === realm.slug"
                (click)="add(realm)"
              >
                <span i18n="@@desktopApp.addRealm.add">Add {{ name(realm) }}</span>
              </button>
            </li>
          }
        </ul>
      } @else if (gameVersion() !== 'forever' && query().trim()) {
        <p class="text-sm text-on-surface-variant" i18n="@@desktopApp.addRealm.none">
          No realm matches.
        </p>
      }
    </fieldset>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AddRealmComponent {
  private readonly realmSelection = inject(RealmSelectionService);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  readonly gameVersion = input.required<DesktopGameVersion>();
  readonly defaultRegion = input<string | null>(null);
  /** The realm slug being added, while its houses are looked up. */
  readonly adding = input<string | null>(null);
  readonly realmChosen = output<Realm>();

  protected readonly regionOptions = REGION_OPTIONS;
  protected readonly factions = factionOptions();
  protected readonly region = linkedSignal(() => this.defaultRegion() ?? 'eu');
  protected readonly faction = signal<string>(Realm.FactionEnum.Alliance);
  protected readonly query = signal('');
  protected readonly results = computed(() => {
    const realms = this.realmSelection
      .realms()
      .filter(
        (realm) => realm.region === this.region() && realm.gameVersion === this.gameVersion(),
      );
    if (this.gameVersion() === 'forever') {
      return realms.filter((realm) => realm.faction === this.faction());
    }
    const query = this.query().trim().toLowerCase();
    if (!query) return [];
    return realms.filter((realm) => realm.name.toLowerCase().includes(query)).slice(0, MAX_RESULTS);
  });

  constructor() {
    afterNextRender(() => void this.realmSelection.ensureCatalogLoaded().catch(() => undefined));
  }

  protected name(realm: Realm): string {
    return realmDisplayName(realm);
  }

  protected add(realm: Realm): void {
    this.realmChosen.emit(realm);
  }

  /** Moves focus to the first control, after the last house row was removed. */
  focus(): void {
    this.host.nativeElement.querySelector<HTMLElement>('select, input, button')?.focus();
  }
}
