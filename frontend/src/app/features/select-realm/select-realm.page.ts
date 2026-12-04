import { isPlatformBrowser } from '@angular/common';
import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  PLATFORM_ID,
  signal,
} from '@angular/core';
import { RouterLink } from '@angular/router';
import { PillToggleComponent, SearchInputComponent, SkeletonDirective } from '@ui';

import { Realm } from '@api/generated';
import { AnalyticsService } from '@core/analytics/analytics.service';
import { AuthService } from '@core/services/auth.service';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import {
  factionOptions,
  gameVersionOptions,
  realmDisplayName,
  realmFactionNote,
  realmListName,
} from '@core/utils/forever-realm';

@Component({
  selector: 'app-select-realm-page',
  imports: [PillToggleComponent, RouterLink, SearchInputComponent, SkeletonDirective],
  templateUrl: './select-realm.page.html',
  host: {
    class: 'flex min-h-0 flex-1 flex-col',
  },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SelectRealmPage {
  private readonly auth = inject(AuthService);
  protected readonly selection = inject(RealmSelectionService);
  private readonly analytics = inject(AnalyticsService);
  private readonly platformId = inject(PLATFORM_ID);

  protected readonly query = signal('');
  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly realmSkeletonRows = [0, 1, 2, 3, 4, 5, 6, 7] as const;

  protected readonly recentName = realmDisplayName;
  protected readonly showSignIn = computed(() => this.auth.loaded() && !this.auth.user());
  protected readonly displayName = realmListName;
  protected readonly factionNote = realmFactionNote;
  protected readonly gameVersionOptions = gameVersionOptions();
  private readonly chosenGameVersion = signal<string | null>(null);
  protected readonly gameVersion = computed(
    () =>
      this.chosenGameVersion() ??
      this.selection.selected()?.gameVersion ??
      Realm.GameVersionEnum.Retail,
  );
  protected readonly showingForever = computed(
    () => this.gameVersion() === Realm.GameVersionEnum.Forever,
  );
  protected readonly factionOptions = factionOptions();
  protected readonly faction = this.selection.preferredFaction;
  /** Forever: only the chosen faction's house of each ruleset, one row per ruleset. */
  protected readonly realms = computed(() => {
    const list = this.selection
      .realms()
      .filter((realm) => realm.gameVersion === this.gameVersion())
      .filter((realm) => !this.showingForever() || realm.faction === this.faction());
    return this.showingForever()
      ? list.sort((left, right) =>
          (left.region + left.slug).localeCompare(right.region + right.slug),
        )
      : list;
  });
  protected readonly filtered = computed<readonly Realm[]>(() => {
    const needle = this.query().trim().toLowerCase();
    return this.realms()
      .filter((realm) =>
        [realm.name, realm.slug, realm.region, realmDisplayName(realm)].some((text) =>
          text.toLowerCase().includes(needle),
        ),
      )
      .slice(0, 50);
  });

  protected readonly resultsLabel = computed(() => {
    const total = this.realms().length;
    const shown = this.filtered().length;
    if (total === 0) return '';
    return shown < total
      ? $localize`:@@realmPicker.resultsPartial:Showing ${shown} of ${total} realms`
      : $localize`:@@realmPicker.resultsTotal:${total} realms`;
  });

  constructor() {
    afterNextRender(() => {
      if (!this.auth.loaded()) {
        void this.auth.refresh();
      }
    });

    if (!isPlatformBrowser(this.platformId)) {
      this.loading.set(false);
      return;
    }
    this.selection
      .ensureCatalogLoaded()
      .then(() => this.loading.set(false))
      .catch((err: unknown) => {
        console.error('Failed to load realms', err);
        this.error.set(
          $localize`:@@realmPicker.loadError:Could not load realm list. Please try again later.`,
        );
        this.loading.set(false);
      });
  }

  protected onQueryChanged(value: string): void {
    this.query.set(value);
  }

  protected onGameVersionSelected(gameVersion: string): void {
    this.chosenGameVersion.set(gameVersion);
    this.analytics.track('game_version_switched');
  }

  protected onFactionSelected(faction: string): void {
    this.selection.setPreferredFaction(faction as Realm.FactionEnum);
  }

  protected rememberSelection(realm: Realm): void {
    this.selection.select(realm);
    this.analytics.track('realm_selected');
  }

  protected removeLabel(realm: Realm): string {
    const name = realmDisplayName(realm);
    return $localize`:@@realmPicker.removeRecent:Remove ${name}:name: from recent realms`;
  }
}
