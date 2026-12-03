import { isPlatformBrowser } from '@angular/common';
import { computed, inject, Injectable, linkedSignal, PLATFORM_ID } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { catchError, debounceTime, EMPTY, Subject, switchMap } from 'rxjs';

import { AddonDataApiService, WorldProfession, type WorthByProfession } from '@api/generated';
import { AuthService } from '@core/services/auth.service';

const STORAGE_KEY = 'tw.world.professions';
const ALL = Object.values(WorldProfession);

export const WORLD_PROFESSION_LABELS: Record<WorldProfession, string> = {
  skinning: $localize`:@@professionProfiles.profession.skinning:Skinning`,
  herbalism: $localize`:@@professionProfiles.profession.herbalism:Herbalism`,
  mining: $localize`:@@professionProfiles.profession.mining:Mining`,
  enchanting: $localize`:@@professionProfiles.profession.enchanting:Enchanting`,
  pickpocket: $localize`:@@itemSources.dropKind.pickpocket:Pickpocket`,
};
/** How a profession's part of a kill's value is named. */
const PART_LABELS: Record<WorldProfession, string> = {
  ...WORLD_PROFESSION_LABELS,
  enchanting: $localize`:@@world.profession.disenchant:Disenchant`,
};

/** The applied professions' parts of a worth that add anything, in enum order. */
export const professionParts = (
  worth: WorthByProfession | null | undefined,
  professions: readonly WorldProfession[] | undefined,
) =>
  ALL.filter((profession) => worth?.[profession] && professions?.includes(profession)).map(
    (profession) => ({ label: PART_LABELS[profession], value: worth![profession] }),
  );

/**
 * The professions World values count. Picked ones are saved to the profile when signed in (debounced), else kept in
 * this browser; a sign-in or sign-out starts again from that account's or this browser's choice. `request` is null
 * until the sign-in state is known; its `professions` is undefined for the server's default.
 */
@Injectable({ providedIn: 'root' })
export class WorldProfessionsService {
  private readonly auth = inject(AuthService);
  private readonly api = inject(AddonDataApiService);
  private readonly browser = isPlatformBrowser(inject(PLATFORM_ID));
  private readonly picked = linkedSignal<string | null | undefined, WorldProfession[] | undefined>({
    source: () => this.auth.user()?.email,
    computation: () => undefined,
  });
  private readonly saves = new Subject<WorldProfession[]>();

  readonly request = computed(() =>
    this.auth.loaded()
      ? { professions: this.picked() ?? (this.auth.user() ? undefined : this.read()) }
      : null,
  );

  constructor() {
    this.saves
      .pipe(
        debounceTime(800),
        switchMap((worldProfessions) =>
          this.api.getAddonSettings().pipe(
            switchMap((settings) => this.api.putAddonSettings({ ...settings, worldProfessions })),
            catchError(() => EMPTY),
          ),
        ),
        takeUntilDestroyed(),
      )
      .subscribe();
  }

  set(professions: readonly WorldProfession[]): void {
    const sorted = ALL.filter((profession) => professions.includes(profession));
    this.picked.set(sorted);
    if (this.auth.user()) this.saves.next(sorted);
    else if (this.browser)
      try {
        window.localStorage.setItem(STORAGE_KEY, JSON.stringify(sorted));
      } catch {
        // Storage may be disabled; the choice still lasts for this visit.
      }
  }

  private read(): WorldProfession[] | undefined {
    if (!this.browser) return undefined;
    try {
      const stored: unknown = JSON.parse(window.localStorage.getItem(STORAGE_KEY) ?? 'null');
      return Array.isArray(stored)
        ? ALL.filter((profession) => stored.includes(profession))
        : undefined;
    } catch {
      return undefined;
    }
  }
}
