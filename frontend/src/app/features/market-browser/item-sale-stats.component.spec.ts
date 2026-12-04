import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';

import { GameDataApiService, type ItemSaleStats } from '@api/generated';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { ItemSaleStatsComponent } from './item-sale-stats.component';

const community = { saleRate: 0.68, avgSalePrice: 110_500, players: 7, posts: 1204 };

async function render(
  stats: ItemSaleStats,
  gameVersion = 'retail',
  estimate: number | null = null,
) {
  const getItemSaleStats = vi.fn(() => of(stats));
  TestBed.configureTestingModule({
    imports: [ItemSaleStatsComponent],
    providers: [
      provideRouter([]),
      { provide: GameDataApiService, useValue: { getItemSaleStats } },
      { provide: RealmSelectionService, useValue: { selected: signal({ gameVersion }) } },
    ],
  });
  const fixture = TestBed.createComponent(ItemSaleStatsComponent);
  fixture.componentRef.setInput('itemId', 3371);
  fixture.componentRef.setInput('region', 'eu');
  fixture.componentRef.setInput('estimate', estimate);
  await fixture.whenStable();
  const element = fixture.nativeElement as HTMLElement;
  return { getItemSaleStats, text: element.textContent?.replace(/\s+/g, ' ') ?? '', element };
}

describe('ItemSaleStatsComponent', () => {
  it('falls back to the snapshot estimate without contributed or TSM figures', async () => {
    const { text } = await render({ source: 'none', minPlayers: 3 }, 'forever', 0.42);

    expect(text).toContain('Sale rate · Estimate');
    expect(text).toContain('42%');
  });

  it('labels the player own values and shows the community beside them', async () => {
    const { text, getItemSaleStats } = await render({
      source: 'own',
      saleRate: 0.54,
      avgSalePrice: 108_000,
      own: { saleRate: 0.54, avgSalePrice: 108_000, posts: 96 },
      community: { ...community, dataBuild: { scope: 'olderOnly', build: '1.59.0' } },
      minPlayers: 3,
    });

    expect(getItemSaleStats).toHaveBeenCalledWith(3371, 'retail', 'eu');
    expect(text).toContain('Sale rate · Yours');
    expect(text).toContain('54%');
    expect(text).toContain('Your 96 posts, 30 days.');
    expect(text).toContain('Community: 68% (7 players)');
    expect(text).toContain('Avg. sale price · Yours');
    // The patch chip describes community values only.
    expect(text).not.toContain('older patch');
  });

  it('labels community values with their basis', async () => {
    const { text } = await render(
      {
        source: 'community',
        saleRate: 0.68,
        community: { ...community, dataBuild: { scope: 'mixed', build: '1.60.1' } },
        minPlayers: 3,
      },
      'forever',
    );

    expect(text).toContain('Sale rate · Community');
    expect(text).toContain('From 7 players, 1,204 posts, 30 days');
    expect(text).toContain('Includes older patches');
  });

  it('labels TSM values without a caption', async () => {
    const { text } = await render({ source: 'tsm', saleRate: 0.25, minPlayers: 3 });

    expect(text).toContain('Sale rate · TSM');
    expect(text).not.toContain('players');
  });

  it('invites contributions below the minimum number of players', async () => {
    const { text, element } = await render({ source: 'none', minPlayers: 3 }, 'forever');

    expect(text).toContain('From 0 of 3 players needed.');
    expect(element.querySelector('a')?.getAttribute('href')).toBe('/profile/addon-data');
  });

  it('loads nothing for MoP Classic', async () => {
    const { getItemSaleStats, text } = await render({ source: 'none', minPlayers: 3 }, 'classic');

    expect(getItemSaleStats).not.toHaveBeenCalled();
    expect(text.trim()).toBe('');
  });
});
