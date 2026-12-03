import { DOCUMENT, isPlatformBrowser } from '@angular/common';
import { computed, DestroyRef, inject, Injectable, PLATFORM_ID, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router } from '@angular/router';
import { filter, firstValueFrom, fromEvent, interval, merge } from 'rxjs';

import { Realm, RealmApiService, RealmDetail } from '@api/generated';
import { foreverSiblingSlug, isForeverRealm } from '@core/utils/forever-realm';

const STORAGE_KEY = 'wae.selectedRealm';
const FACTION_STORAGE_KEY = 'wae.preferredFaction';

/** Matches `/:region/:slug` at the start of the URL (region = Blizzard API code). */
const REALM_PATH = /^\/(us|eu|kr|tw)\/([^/]+)/i;

/** Forever slugs `forever-<ruleset>-<faction>`, mirroring backend `ForeverHouses.House.slug`. */
const FOREVER_SLUG = /^forever-(.+)-([a-z]+)$/;

/** MoP Classic slugs are the Blizzard slug prefixed with `classic-` (backend `RealmDTO.toDBO`). */
const CLASSIC_SLUG_PREFIX = 'classic-';

/** How often an open tab asks whether the selected house has new auction data. */
const MARKET_DATA_POLL_MS = 5 * 60_000;

interface PersistedSelection {
  readonly region: Realm.RegionEnum;
  readonly slug: string;
}

function composeMarketDataVersion(detail: RealmDetail): string {
  const ah = detail.auctionHouse?.lastModified ?? '';
  const commodity = detail.commodity?.lastModified ?? '';
  return `ah=${ah}|commodity=${commodity}`;
}

function toRegionEnum(region: string): Realm.RegionEnum | null {
  const lower = region.toLowerCase();
  const allowed = Object.values(Realm.RegionEnum) as readonly string[];
  return allowed.includes(lower) ? (lower as Realm.RegionEnum) : null;
}

@Injectable({ providedIn: 'root' })
export class RealmSelectionService {
  readonly commodityDetails = signal<RealmDetail['commodity'] | null>(null);
  readonly auctionHouseDetails = signal<RealmDetail['auctionHouse'] | null>(null);
  private readonly realmApi = inject(RealmApiService);
  private readonly platformId = inject(PLATFORM_ID);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private readonly realmsSignal = signal<readonly Realm[]>([]);
  readonly realms = this.realmsSignal.asReadonly();
  private readonly selectedSignal = signal<Realm | null>(null);
  readonly selected = this.selectedSignal.asReadonly();
  readonly isForever = computed(() => isForeverRealm(this.selectedSignal()));
  /** WoW Forever faction the realm picker opens; follows the last Forever house selected. */
  private readonly preferredFactionSignal = signal<Realm.FactionEnum>(Realm.FactionEnum.Alliance);
  readonly preferredFaction = this.preferredFactionSignal.asReadonly();
  /** Composed from selected-realm and commodity `lastModified`; null until `getRealm` succeeds in the browser. */
  private readonly marketDataVersionSignal = signal<string | null>(null);
  /** When set, market browser may serve cached search/filter responses for this snapshot. */
  readonly marketDataVersion = this.marketDataVersionSignal.asReadonly();
  private catalogPromise: Promise<readonly Realm[]> | null = null;
  private inflightHydrate: Promise<boolean> | null = null;
  private inflightHydrateKey: string | null = null;

  constructor() {
    const stored = this.readStoredSelection();
    if (stored) {
      this.selectedSignal.set(this.placeholderRealm(stored.region, stored.slug));
    }
    const storedFaction = this.readStorage(FACTION_STORAGE_KEY);
    if (Object.values(Realm.FactionEnum).some((faction) => faction === storedFaction)) {
      this.preferredFactionSignal.set(storedFaction as Realm.FactionEnum);
    }

    if (isPlatformBrowser(this.platformId)) {
      this.router.events
        .pipe(
          filter((event): event is NavigationEnd => event instanceof NavigationEnd),
          takeUntilDestroyed(this.destroyRef),
        )
        .subscribe(() => {
          const match = this.router.url.match(REALM_PATH);
          if (!match) return;
          const [, region, slug] = match;
          void this.hydrateSelectedFromApi(region, slug);
        });
      // New snapshot times change marketDataVersion, which makes the open searches and dashboards reload.
      const document = inject(DOCUMENT);
      merge(interval(MARKET_DATA_POLL_MS), fromEvent(document, 'visibilitychange'))
        .pipe(
          filter(() => document.visibilityState === 'visible'),
          takeUntilDestroyed(this.destroyRef),
        )
        .subscribe(() => void this.hydrateStoredSelectionFromApi(true));
    }
  }

  /**
   * Full realm list — only needed on the realm-picker page. Idempotent.
   */
  ensureCatalogLoaded(): Promise<readonly Realm[]> {
    if (!this.catalogPromise) {
      this.catalogPromise = firstValueFrom(this.realmApi.listRealms()).then((realms) => {
        const list = realms ?? [];
        this.realmsSignal.set(list);
        const current = this.selectedSignal();
        if (current) {
          const hydrated = this.findIn(list, current.region, current.slug);
          if (hydrated) {
            this.selectedSignal.set(hydrated);
            this.marketDataVersionSignal.set(null);
          } else {
            this.clearStoredSelection();
            this.selectedSignal.set(null);
          }
        }
        return list;
      });
    }
    return this.catalogPromise;
  }

  /**
   * Validates the URL against the API and replaces the selection with the full {@link Realm}.
   * Used by the route guard (browser) and after navigations under `/:region/:realm`.
   */
  hydrateSelectedFromApi(region: string, slug: string): Promise<boolean> {
    if (!isPlatformBrowser(this.platformId)) {
      return Promise.resolve(false);
    }
    const normalizedRegion = toRegionEnum(region);
    if (!normalizedRegion) return Promise.resolve(false);

    const key = `${normalizedRegion}:${slug.toLowerCase()}`;
    if (this.inflightHydrate && this.inflightHydrateKey === key) {
      return this.inflightHydrate;
    }

    const promise = firstValueFrom(this.realmApi.getRealm(normalizedRegion, slug))
      .then((detail) => {
        const current = this.selectedSignal();
        const unchanged =
          current?.locale &&
          current.region === detail.realm.region &&
          current.slug === detail.realm.slug &&
          this.marketDataVersionSignal() === composeMarketDataVersion(detail);
        // A refresh without new data keeps the signals, so nothing reloads.
        if (unchanged) return true;
        this.selectedSignal.set(detail.realm);
        if (detail.realm.faction) this.setPreferredFaction(detail.realm.faction);
        this.commodityDetails.set(detail.commodity);
        this.auctionHouseDetails.set(detail.auctionHouse);
        this.persistSelection({ region: detail.realm.region, slug: detail.realm.slug });
        this.marketDataVersionSignal.set(composeMarketDataVersion(detail));
        return true;
      })
      .catch(() => false);

    this.inflightHydrate = promise;
    this.inflightHydrateKey = key;
    return promise.finally(() => {
      if (this.inflightHydrateKey === key && this.inflightHydrate === promise) {
        this.inflightHydrate = null;
        this.inflightHydrateKey = null;
      }
    });
  }

  hydrateStoredSelectionFromApi(refresh = false): Promise<boolean> {
    const selected = this.selectedSignal();
    if (!selected || (selected.locale && !refresh)) {
      return Promise.resolve(Boolean(selected));
    }
    return this.hydrateSelectedFromApi(selected.region, selected.slug);
  }

  /**
   * SSR-only: set selection from URL so shell/menu can render without calling the API.
   */
  selectPlaceholderFromUrl(region: string, slug: string): void {
    const normalizedRegion = toRegionEnum(region);
    if (!normalizedRegion) return;
    this.selectedSignal.set(this.placeholderRealm(normalizedRegion, slug));
    this.marketDataVersionSignal.set(null);
  }

  findBy(region: string, slug: string): Realm | null {
    return this.findIn(this.realmsSignal(), region, slug);
  }

  select(realm: Realm): void {
    this.selectedSignal.set(realm);
    if (realm.faction) this.setPreferredFaction(realm.faction);
    this.persistSelection({ region: realm.region, slug: realm.slug });
    this.marketDataVersionSignal.set(null);
  }

  setPreferredFaction(faction: Realm.FactionEnum): void {
    this.preferredFactionSignal.set(faction);
    this.writeStorage(FACTION_STORAGE_KEY, faction);
  }

  /** Opens the current page on [faction]'s house of the selected Forever ruleset, keeping path and query. */
  switchFaction(faction: Realm.FactionEnum): Promise<boolean> {
    const realm = this.selectedSignal();
    if (!realm || !isForeverRealm(realm) || realm.faction === faction)
      return Promise.resolve(false);
    this.setPreferredFaction(faction);
    const current = `/${realm.region}/${realm.slug}`;
    const url = this.router.url;
    const target = url.toLowerCase().startsWith(current)
      ? `/${realm.region}/${foreverSiblingSlug(realm, faction)}${url.slice(current.length)}`
      : `/${realm.region}/${foreverSiblingSlug(realm, faction)}`;
    return this.router.navigateByUrl(target);
  }

  clear(): void {
    this.selectedSignal.set(null);
    this.clearStoredSelection();
    this.marketDataVersionSignal.set(null);
  }

  private placeholderRealm(region: Realm.RegionEnum, slug: string): Realm {
    const [, ruleset, faction] = FOREVER_SLUG.exec(slug) ?? [];
    return {
      region,
      slug,
      name: slug,
      gameVersion: faction
        ? Realm.GameVersionEnum.Forever
        : slug.startsWith(CLASSIC_SLUG_PREFIX)
          ? Realm.GameVersionEnum.Classic
          : Realm.GameVersionEnum.Retail,
      ruleset: ruleset as Realm.RulesetEnum | undefined,
      faction: faction as Realm.FactionEnum | undefined,
      category: '',
      locale: '',
      timezone: '',
    };
  }

  private findIn(list: readonly Realm[], region: string, slug: string): Realm | null {
    const normalizedRegion = region.toLowerCase();
    const normalizedSlug = slug.toLowerCase();
    return (
      list.find(
        (realm) =>
          realm.region.toLowerCase() === normalizedRegion &&
          realm.slug.toLowerCase() === normalizedSlug,
      ) ?? null
    );
  }

  private readStoredSelection(): PersistedSelection | null {
    if (!isPlatformBrowser(this.platformId)) return null;
    try {
      const raw = window.localStorage.getItem(STORAGE_KEY);
      if (!raw) return null;
      const parsed = JSON.parse(raw) as Partial<PersistedSelection>;
      if (!parsed.region || !parsed.slug) return null;
      const allowedRegions = Object.values(Realm.RegionEnum) as readonly string[];
      if (!allowedRegions.includes(parsed.region)) return null;
      return { region: parsed.region, slug: parsed.slug };
    } catch {
      return null;
    }
  }

  private persistSelection(selection: PersistedSelection): void {
    this.writeStorage(STORAGE_KEY, JSON.stringify(selection));
  }

  private readStorage(key: string): string | null {
    if (!isPlatformBrowser(this.platformId)) return null;
    try {
      return window.localStorage.getItem(key);
    } catch {
      return null;
    }
  }

  private writeStorage(key: string, value: string): void {
    if (!isPlatformBrowser(this.platformId)) return;
    try {
      window.localStorage.setItem(key, value);
    } catch {
      // Storage may be disabled in private browsing; the value still lives in its signal.
    }
  }

  private clearStoredSelection(): void {
    if (!isPlatformBrowser(this.platformId)) return;
    try {
      window.localStorage.removeItem(STORAGE_KEY);
    } catch {
      // Same caveat as above.
    }
  }
}
