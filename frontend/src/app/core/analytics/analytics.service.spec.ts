import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';

import { RealmSelectionService } from '@core/services/realm-selection.service';
import { AnalyticsService, apiRoute, errorName } from './analytics.service';

@Component({ template: '' })
class BlankPage {}

interface SentBatch {
  readonly events: readonly {
    type: string;
    name: string;
    entityId?: number;
    referrer?: string;
    referrerTag?: string;
  }[];
}

describe('AnalyticsService', () => {
  let fetchSpy: ReturnType<typeof vi.fn>;

  beforeEach(() => {
    fetchSpy = vi.fn().mockResolvedValue(new Response(null, { status: 204 }));
    vi.stubGlobal('fetch', fetchSpy);
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: '', component: BlankPage },
          {
            path: ':region/:realm',
            children: [
              { path: 'auctions', component: BlankPage },
              { path: 'item/:itemId', component: BlankPage },
            ],
          },
        ]),
        { provide: RealmSelectionService, useValue: { selected: () => null } },
      ],
    });
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    Object.defineProperty(navigator, 'globalPrivacyControl', {
      value: undefined,
      configurable: true,
    });
    Object.defineProperty(document, 'visibilityState', { value: 'visible', configurable: true });
  });

  function hidePage(): void {
    Object.defineProperty(document, 'visibilityState', { value: 'hidden', configurable: true });
    document.dispatchEvent(new Event('visibilitychange'));
  }

  function sentEvents(): SentBatch['events'] {
    return fetchSpy.mock.calls.flatMap(([, init]) => (JSON.parse(init.body) as SentBatch).events);
  }

  it('sends route templates, item opens and engagement without ids or query strings', async () => {
    TestBed.inject(AnalyticsService).start();
    const router = TestBed.inject(Router);

    await router.navigateByUrl('/eu/silvermoon/item/19019?bonus=1');
    hidePage();

    const [url, init] = fetchSpy.mock.calls[0];
    expect(url).toBe('/api/analytics/events');
    expect(init.keepalive).toBe(true);
    const events = sentEvents();
    expect(events.map((event) => `${event.type}:${event.name}`)).toEqual([
      'pageview:/:region/:realm/item/:itemId',
      'event:item_opened',
      'engagement:/:region/:realm/item/:itemId',
    ]);
    expect(events[1].entityId).toBe(19019);
    expect(JSON.stringify(events)).not.toContain('silvermoon/item');
  });

  it('turns query changes on the market into feature events, not page views', async () => {
    TestBed.inject(AnalyticsService).start();
    const router = TestBed.inject(Router);

    await router.navigateByUrl('/eu/silvermoon/auctions');
    await router.navigateByUrl('/eu/silvermoon/auctions?search=flask');
    await router.navigateByUrl('/eu/silvermoon/auctions?search=flask&quality=4');
    await router.navigateByUrl('/eu/silvermoon/auctions?search=flask&quality=4&sortBy=price');
    hidePage();

    expect(sentEvents().map((event) => `${event.type}:${event.name}`)).toEqual([
      'pageview:/:region/:realm/auctions',
      'event:auction_search',
      'event:auction_filter',
      'event:auction_sort',
      'engagement:/:region/:realm/auctions',
    ]);
  });

  it('sends the link tag on the first page view only and ignores it as a filter', async () => {
    TestBed.inject(AnalyticsService).start();
    const router = TestBed.inject(Router);

    await router.navigateByUrl('/eu/silvermoon/auctions?utm_source=reddit&utm_campaign=woweconomy');
    await router.navigateByUrl('/eu/silvermoon/auctions');
    await router.navigateByUrl('/eu/silvermoon/item/19019?ref=discord');
    hidePage();

    const events = sentEvents();
    expect(events.some((event) => event.name.startsWith('auction_'))).toBe(false);
    expect(
      events.filter((event) => event.type === 'pageview').map((event) => event.referrerTag),
    ).toEqual(['reddit/woweconomy', undefined]);
  });

  it('sends limited events without device details when the browser sends Global Privacy Control', async () => {
    Object.defineProperty(navigator, 'globalPrivacyControl', { value: true, configurable: true });
    const analytics = TestBed.inject(AnalyticsService);
    analytics.start();

    await TestBed.inject(Router).navigateByUrl('/eu/silvermoon/auctions');
    analytics.track('realm_selected');
    hidePage();

    const body = JSON.parse(fetchSpy.mock.calls[0][1].body);
    expect(body.limited).toBe(true);
    expect(body.events.map((event: { name: string }) => event.name)).toContain('realm_selected');
    for (const event of body.events) {
      expect(event.screen).toBeUndefined();
      expect(event.connection).toBeUndefined();
      expect(event.referrer).toBeUndefined();
      expect(event.referrerTag).toBeUndefined();
    }
  });

  it('keeps the correlation id with a failed API call only', async () => {
    const analytics = TestBed.inject(AnalyticsService);
    analytics.start();
    await TestBed.inject(Router).navigateByUrl('/eu/silvermoon/auctions');

    analytics.trackApi('/api/items/1', 40, 200, 'ok-id');
    analytics.trackApi('/api/items/2', 90, 502, 'failed-id');
    hidePage();

    const events = sentEvents() as readonly { type: string; correlationId?: string }[];
    expect(events.filter((event) => event.correlationId)).toEqual([
      expect.objectContaining({ type: 'error', name: 'api_502', correlationId: 'failed-id' }),
    ]);
  });

  it('writes every id in an API path as {id}', () => {
    expect(apiRoute('/api/auction-houses/42/items?page=2')).toBe('/auction-houses/{id}/items');
    expect(apiRoute('/api/realms/eu/silvermoon')).toBe('/realms/{id}/{id}');
  });

  it('keeps only the name and first 150 characters of an error message', () => {
    const error = new TypeError(`${'x'.repeat(200)}\n    at secret (file.js:1:1)`);

    const name = errorName(error);

    expect(name.startsWith('TypeError: xxx')).toBe(true);
    expect(name).toHaveLength(150);
    expect(name).not.toContain('secret');
  });

  it('drops URLs and query strings from error messages', () => {
    const error = new Error(
      'Http failure response for http://localhost/api/items?query=flask: 500',
    );

    expect(errorName(error)).toBe('Error: Http failure response for … 500');
  });
});
