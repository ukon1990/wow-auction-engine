import { DOCUMENT, isPlatformBrowser } from '@angular/common';
import { inject, Injectable, PLATFORM_ID } from '@angular/core';
import { ActivatedRouteSnapshot, NavigationEnd, Router } from '@angular/router';
import { filter } from 'rxjs';
import { Metric, onCLS, onFCP, onINP, onLCP, onTTFB } from 'web-vitals';

import { AnalyticsEvent } from '@api/generated';
import { RealmSelectionService } from '@core/services/realm-selection.service';

export type FeatureEvent =
  | 'realm_selected'
  | 'game_version_switched'
  | 'faction_switched'
  | 'auction_search'
  | 'auction_sort'
  | 'auction_filter'
  | 'item_opened'
  | 'crafting_search'
  | 'crafting_sort'
  | 'crafting_filter'
  | 'sign_in'
  | 'sign_up'
  | 'profession_saved'
  | 'wowhead_link';

const ENDPOINT = '/api/analytics/events';
const FLUSH_MS = 10_000;
const MAX_BATCH = 50;
const MAX_ERROR_LENGTH = 150;
const SEARCH_PARAMS = /^(q|query|search|name|text)$/i;
const IGNORED_PARAMS = /^(page|pageSize|size|item|modal|ref|utm_\w+)$/i;

/** `/:region/:realm/item/:itemId` from the matched route configs. */
export function routeTemplate(root: ActivatedRouteSnapshot): string {
  const segments: string[] = [];
  for (let route: ActivatedRouteSnapshot | null = root; route; route = route.firstChild) {
    if (route.routeConfig?.path) segments.push(route.routeConfig.path);
  }
  return `/${segments.join('/')}`;
}

/** The API path with every id written `{id}`, matching the backend's route patterns. */
export function apiRoute(url: string): string {
  const path = new URL(url, 'http://x').pathname.replace(/^\/api/, '');
  if (/^\/realms\/[^/]+\/[^/]+$/.test(path)) return '/realms/{id}/{id}';
  return path.replace(/\/\d+(?=\/|$)/g, '/{id}');
}

export function errorName(error: unknown): string {
  const value = error as { name?: string; message?: string } | null;
  const name = value?.name || 'Error';
  // Messages can hold request URLs with search text; keep neither URLs nor query strings.
  const message = (value?.message ?? String(error))
    .split('\n')[0]
    .replace(/https?:\/\/\S+|\?\S*/g, '…');
  return `${name}: ${message}`.slice(0, MAX_ERROR_LENGTH);
}

function screenBucket(width: number): AnalyticsEvent.ScreenEnum {
  if (width < 576) return 'xs';
  if (width < 768) return 'sm';
  if (width < 1024) return 'md';
  if (width < 1440) return 'lg';
  return 'xl';
}

/**
 * Cookieless, anonymous usage analytics (docs/analytics.md). Nothing is stored in the browser; events are batched
 * and sent to the backend, which keeps only coarse fields. With Global Privacy Control the browser reads no device
 * details and the backend counts page views only (no visitor, country or device); Do Not Track is not used.
 */
@Injectable({ providedIn: 'root' })
export class AnalyticsService {
  private readonly router = inject(Router);
  private readonly realms = inject(RealmSelectionService);
  private readonly document = inject(DOCUMENT);
  private readonly browser = isPlatformBrowser(inject(PLATFORM_ID));
  private queue: AnalyticsEvent[] = [];
  private enabled = false;
  private route = '/';
  private query = new URLSearchParams();
  private visibleSince = 0;
  private referrerSent = false;
  /** Global Privacy Control: send nothing that describes the device or where the visitor came from. */
  private readonly limited =
    (globalThis.navigator as (Navigator & { globalPrivacyControl?: boolean }) | undefined)
      ?.globalPrivacyControl === true;

  start(): void {
    if (!this.browser || this.enabled) return;
    this.enabled = true;
    const window = this.document.defaultView!;
    this.router.events
      .pipe(filter((event): event is NavigationEnd => event instanceof NavigationEnd))
      .subscribe((event) => this.onNavigation(event.urlAfterRedirects));
    this.document.addEventListener('visibilitychange', () => this.onVisibilityChange());
    window.addEventListener('pagehide', () => this.flush());
    this.document.addEventListener('click', (event) => this.onClick(event), { capture: true });
    window.setInterval(() => this.flush(), FLUSH_MS);
    const vital = (metric: Metric) =>
      this.push({ type: 'vital', name: metric.name, value: metric.value });
    [onLCP, onINP, onCLS, onFCP, onTTFB].forEach((listen) => listen(vital));
    window.addEventListener('load', () =>
      setTimeout(() => {
        const [navigation] = performance.getEntriesByType(
          'navigation',
        ) as PerformanceNavigationTiming[];
        if (navigation?.loadEventEnd)
          this.push({ type: 'vital', name: 'page_load', value: navigation.loadEventEnd });
      }),
    );
  }

  track(name: FeatureEvent, entityId?: number): void {
    this.push({ type: 'event', name, entityId });
  }

  /** [correlationId] is kept with a failed call only, so the error can be found in the server logs. */
  trackApi(url: string, durationMs: number, status: number, correlationId?: string): void {
    const name = apiRoute(url);
    if (name.startsWith('/analytics/')) return;
    this.push({ type: 'api', name, value: durationMs });
    if (status === 0 || status >= 500) {
      this.push({
        type: 'error',
        name: `api_${status}`,
        correlationId: this.limited ? undefined : correlationId,
      });
    }
  }

  trackError(error: unknown): void {
    this.push({ type: 'error', name: errorName(error) });
  }

  private onNavigation(url: string): void {
    const snapshot = this.router.routerState.snapshot.root;
    const route = routeTemplate(snapshot);
    const query = new URL(url, 'http://x').searchParams;
    if (route === this.route && this.visibleSince) {
      this.trackQueryChange(route, this.query, query);
    } else {
      this.endPageView();
      this.route = route;
      this.visibleSince = performance.now();
      const firstView = !this.referrerSent;
      this.referrerSent = true;
      this.push({
        type: 'pageview',
        name: route,
        referrer: firstView && !this.limited ? this.externalReferrer() : undefined,
        referrerTag: firstView && !this.limited ? referrerTag(query) : undefined,
      });
      const itemId = Number(this.deepestParams(snapshot)['itemId']);
      if (itemId) this.track('item_opened', itemId);
    }
    this.query = query;
  }

  private trackQueryChange(route: string, before: URLSearchParams, after: URLSearchParams): void {
    const keys = new Set([...before.keys(), ...after.keys()]);
    const changed = [...keys].filter(
      (key) => !IGNORED_PARAMS.test(key) && before.get(key) !== after.get(key),
    );
    if (!changed.length) return;
    const page = route.endsWith('/auctions')
      ? 'auction'
      : route.endsWith('/crafting')
        ? 'crafting'
        : null;
    if (!page) return;
    const kind = changed.some((key) => SEARCH_PARAMS.test(key))
      ? 'search'
      : changed.every((key) => /^sort/i.test(key))
        ? 'sort'
        : 'filter';
    this.track(`${page}_${kind}`);
  }

  private onVisibilityChange(): void {
    if (this.document.visibilityState === 'hidden') {
      this.endPageView();
      this.flush();
    } else {
      this.visibleSince = performance.now();
    }
  }

  private onClick(event: Event): void {
    const link = (event.target as Element | null)?.closest?.('a[href]') as HTMLAnchorElement | null;
    if (link && /(^|\.)wowhead\.com$/.test(link.hostname)) this.track('wowhead_link');
  }

  /** Adds the visible time of the current page as one engagement event. */
  private endPageView(): void {
    if (!this.visibleSince) return;
    const engagedMs = Math.round(performance.now() - this.visibleSince);
    this.visibleSince = 0;
    if (engagedMs > 0) this.push({ type: 'engagement', name: this.route, value: engagedMs });
  }

  private push(event: AnalyticsEvent): void {
    if (!this.enabled) return;
    const realm = this.realms.selected();
    this.queue.push({
      route: this.route,
      wowRegion: realm?.region,
      realm: realm?.slug,
      gameVersion: realm?.gameVersion,
      locale: this.document.documentElement.lang || undefined,
      ...(this.limited ? {} : this.deviceDetails()),
      ...event,
    });
    if (this.queue.length >= MAX_BATCH) this.flush();
  }

  private flush(): void {
    while (this.queue.length) {
      const events = this.queue.splice(0, MAX_BATCH);
      void fetch(ENDPOINT, {
        method: 'POST',
        keepalive: true,
        credentials: 'same-origin',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ limited: this.limited, events }),
      }).catch(() => undefined);
    }
  }

  private externalReferrer(): string | undefined {
    const referrer = this.document.referrer;
    if (!referrer) return undefined;
    try {
      return new URL(referrer).host === this.document.location.host ? undefined : referrer;
    } catch {
      return undefined;
    }
  }

  private deepestParams(root: ActivatedRouteSnapshot): Record<string, string> {
    let route = root;
    while (route.firstChild) route = route.firstChild;
    return route.params;
  }

  private deviceDetails(): Pick<AnalyticsEvent, 'screen' | 'connection'> {
    const connection = (navigator as Navigator & { connection?: { effectiveType?: string } })
      .connection;
    return {
      screen: screenBucket(this.document.defaultView?.innerWidth ?? 0),
      connection: connection?.effectiveType,
    };
  }
}

/** The `ref` link tag, else `utm_source/utm_campaign`, so posted links can be told apart. */
function referrerTag(query: URLSearchParams): string | undefined {
  const utm = [query.get('utm_source'), query.get('utm_campaign')].filter(Boolean).join('/');
  return (query.get('ref') || utm).slice(0, 64) || undefined;
}
