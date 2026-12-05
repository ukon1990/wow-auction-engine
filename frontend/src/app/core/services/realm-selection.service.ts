import { DOCUMENT, isPlatformBrowser } from '@angular/common';
import { computed, DestroyRef, inject, Injectable, PLATFORM_ID, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router } from '@angular/router';
import { filter, firstValueFrom, fromEvent, interval, merge } from 'rxjs';

import { Realm, RealmApiService, RealmDetail } from '@api/generated';
import { foreverSiblingSlug, isClassicRealm, isForeverRealm } from '@core/utils/forever-realm';

const STORAGE_KEY = 'wae.selectedRealm';
const FACTION_STORAGE_KEY = 'wae.preferredFaction';
const RECENT_STORAGE_KEY = 'wae.recentRealms';
const MAX_RECENT = 8;
/** Realms of the player's characters (addon data), listed after the visited ones and not counted against them. */
const CHARACTER_STORAGE_KEY = 'wae.characterRealms';
const MAX_CHARACTER_REALMS = 16;
/** Realms the player removed from the recent list; addon data does not add them back. */
const DISMISSED_STORAGE_KEY = 'wae.dismissedRealms';
const MAX_DISMISSED = 100;
const VALID_SLUG = /^[a-z0-9-]+$/i;

/** Sections MoP Classic lacks (`craftingAvailableGuard`); switching there opens its auctions. */
const CLASSIC_HIDDEN_SECTION = /^\/(crafting|world)(\/|$)/;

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

interface PersistedRecent extends PersistedSelection {
  readonly name: string;
}

function composeMarketDataVersion(detail: RealmDetail): string {
  const ah = detail.auctionHouse?.lastModified ?? '';
  const commodity = detail.commodity?.lastModified ?? '';
  return `ah=${ah}|commodity=${commodity}`;
}

function realmKey(realm: Pick<Realm, 'region' | 'slug'>): string {
  return `${realm.region}/${realm.slug.toLowerCase()}`;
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
  /** An old MoP Classic realm Blizzard still lists but whose house is (nearly) empty. */
  readonly inactive = signal(false);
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
  private readonly recentSignal = signal<readonly Realm[]>([]);
  private readonly characterSignal = signal<readonly Realm[]>([]);
  /** Recently used realms, newest first (at most 8), then the characters' realms; kept in this browser. */
  readonly recent = computed(() => [
    ...this.recentSignal(),
    ...this.characterSignal().filter(
      (realm) => !this.recentSignal().some((entry) => this.sameRealm(entry, realm)),
    ),
  ]);
  private catalogPromise: Promise<readonly Realm[]> | null = null;
  private inflightHydrate: Promise<boolean> | null = null;
  private inflightHydrateKey: string | null = null;

  constructor() {
    const stored = this.readStoredSelection();
    if (stored) {
      this.selectedSignal.set(this.placeholderRealm(stored.region, stored.slug));
    }
    this.recentSignal.set(this.readStoredRecent() ?? (stored ? [this.selectedSignal()!] : []));
    this.characterSignal.set(
      this.readStoredRealms(CHARACTER_STORAGE_KEY, MAX_CHARACTER_REALMS) ?? [],
    );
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
          // A selection the API already hydrated stays, so open pages do not reload their data.
          if (hydrated && !current.locale) {
            this.selectedSignal.set(hydrated);
            this.marketDataVersionSignal.set(null);
          } else if (!hydrated) {
            this.clearStoredSelection();
            this.selectedSignal.set(null);
          }
        }
        const inCatalogue = (realms: readonly Realm[]) =>
          realms.flatMap((realm) => this.findIn(list, realm.region, realm.slug) ?? []);
        this.setRecent(inCatalogue(this.recentSignal()));
        this.setCharacterRealms(inCatalogue(this.characterSignal()));
        return list;
      });
      // A failed load is tried again by the next caller.
      this.catalogPromise.catch(() => (this.catalogPromise = null));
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
        this.inactive.set(detail.inactive === true);
        this.persistSelection({ region: detail.realm.region, slug: detail.realm.slug });
        this.addRecent(detail.realm);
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
    this.addRecent(realm);
    this.marketDataVersionSignal.set(null);
  }

  /** Removes [realm] from the recent realms. */
  forget(realm: Realm): void {
    this.dismiss([realm]);
    this.setRecent(this.recentSignal().filter((entry) => !this.sameRealm(entry, realm)));
    this.setCharacterRealms(
      this.characterSignal().filter((entry) => !this.sameRealm(entry, realm)),
    );
  }

  clearRecent(): void {
    this.dismiss(this.recent());
    this.setRecent([]);
    this.setCharacterRealms([]);
  }

  /**
   * Lists the realms of the player's characters (from their addon data) after the visited ones, without taking their
   * places, leaving out realms the player removed from the list.
   */
  addKnown(realms: readonly Realm[]): void {
    const dismissed = new Set(this.readDismissed());
    const added = realms.filter((realm) => !dismissed.has(realmKey(realm)));
    this.setCharacterRealms([
      ...added,
      ...this.characterSignal().filter(
        (entry) => !added.some((realm) => this.sameRealm(entry, realm)),
      ),
    ]);
  }

  /**
   * Opens [realm] on the current section (path after `/:region/:realm`), without the old realm's query params.
   * Crafting and World fall back to auctions on MoP Classic.
   */
  switchTo(realm: Realm): Promise<boolean> {
    let section = this.currentSection().split(/[?#]/)[0];
    if (realm.gameVersion !== this.selectedSignal()?.gameVersion) {
      // Ids of items, NPCs and dashboards differ between game versions.
      section = section
        .replace(/^\/item\/.*/, '/auctions')
        .replace(/^\/(world|dashboards)\/.+/, '/$1');
    }
    if (isClassicRealm(realm) && CLASSIC_HIDDEN_SECTION.test(section)) section = '/auctions';
    this.select(realm);
    return this.router.navigateByUrl(`/${realm.region}/${realm.slug}${section || '/dashboards'}`);
  }

  isSelected(realm: Realm): boolean {
    const current = this.selectedSignal();
    return !!current && this.sameRealm(current, realm);
  }

  /** The URL after the selected realm's `/:region/:realm`, query included; empty off realm pages. */
  private currentSection(): string {
    const realm = this.selectedSignal();
    const url = this.router.url;
    const prefix = realm ? `/${realm.region}/${realm.slug}`.toLowerCase() : null;
    return prefix && url.toLowerCase().startsWith(prefix) ? url.slice(prefix.length) : '';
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
    const target = `/${realm.region}/${foreverSiblingSlug(realm, faction)}${this.currentSection()}`;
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

  private sameRealm(left: Realm, right: Realm): boolean {
    return left.region === right.region && left.slug.toLowerCase() === right.slug.toLowerCase();
  }

  private addRecent(realm: Realm): void {
    // Visiting a realm the player removed earlier lets addon data list it again.
    const dismissed = this.readDismissed();
    if (dismissed.includes(realmKey(realm))) {
      this.writeDismissed(dismissed.filter((key) => key !== realmKey(realm)));
    }
    this.setRecent([
      realm,
      ...this.recentSignal().filter((entry) => !this.sameRealm(entry, realm)),
    ]);
  }

  private setRecent(list: readonly Realm[]): void {
    const recent = list.slice(0, MAX_RECENT);
    this.recentSignal.set(recent);
    const stored = recent.map(({ region, slug, name }): PersistedRecent => ({
      region,
      slug,
      name,
    }));
    this.writeStorage(RECENT_STORAGE_KEY, JSON.stringify(stored));
  }

  private setCharacterRealms(list: readonly Realm[]): void {
    const unique = list.filter(
      (realm, index) => list.findIndex((entry) => this.sameRealm(entry, realm)) === index,
    );
    const realms = unique.slice(0, MAX_CHARACTER_REALMS);
    this.characterSignal.set(realms);
    this.writeStorage(
      CHARACTER_STORAGE_KEY,
      JSON.stringify(
        realms.map(({ region, slug, name }): PersistedRecent => ({ region, slug, name })),
      ),
    );
  }

  private dismiss(realms: readonly Realm[]): void {
    const keys = realms.map(realmKey);
    this.writeDismissed([...keys, ...this.readDismissed().filter((key) => !keys.includes(key))]);
  }

  private readDismissed(): string[] {
    try {
      const parsed: unknown = JSON.parse(this.readStorage(DISMISSED_STORAGE_KEY) ?? '[]');
      return Array.isArray(parsed) ? parsed.filter((key) => typeof key === 'string') : [];
    } catch {
      return [];
    }
  }

  private writeDismissed(keys: readonly string[]): void {
    this.writeStorage(DISMISSED_STORAGE_KEY, JSON.stringify(keys.slice(0, MAX_DISMISSED)));
  }

  /** Null when nothing was saved yet (or storage is unavailable), so the old single selection can seed the list. */
  private readStoredRecent(): Realm[] | null {
    return this.readStoredRealms(RECENT_STORAGE_KEY, MAX_RECENT);
  }

  private readStoredRealms(key: string, max: number): Realm[] | null {
    const raw = this.readStorage(key);
    if (raw === null) return null;
    try {
      const parsed: unknown = JSON.parse(raw);
      if (!Array.isArray(parsed)) return [];
      return parsed
        .flatMap((entry: Partial<PersistedRecent>) => {
          const region = typeof entry?.region === 'string' ? toRegionEnum(entry.region) : null;
          if (!region || typeof entry.slug !== 'string' || !VALID_SLUG.test(entry.slug)) return [];
          const realm = this.placeholderRealm(region, entry.slug);
          return [{ ...realm, name: typeof entry.name === 'string' ? entry.name : realm.name }];
        })
        .slice(0, max);
    } catch {
      return [];
    }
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
