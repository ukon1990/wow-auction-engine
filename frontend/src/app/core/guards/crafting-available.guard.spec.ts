import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import {
  ActivatedRouteSnapshot,
  provideRouter,
  Router,
  RouterStateSnapshot,
  UrlTree,
} from '@angular/router';

import { Realm } from '@api/generated';
import { craftingAvailableGuard } from './crafting-available.guard';
import { RealmSelectionService } from '../services/realm-selection.service';

function runGuard(selected: Partial<Realm> | null): ReturnType<typeof craftingAvailableGuard> {
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      { provide: RealmSelectionService, useValue: { selected: signal(selected) } },
    ],
  });
  return TestBed.runInInjectionContext(() =>
    craftingAvailableGuard({} as ActivatedRouteSnapshot, {} as RouterStateSnapshot),
  );
}

describe('craftingAvailableGuard', () => {
  it('allows crafting on retail realms', () => {
    expect(runGuard({ region: 'eu', slug: 'stormrage', gameVersion: 'retail' })).toBe(true);
  });

  it('sends MoP Classic realms to their auctions', () => {
    const result = runGuard({ region: 'eu', slug: 'classic-everlook', gameVersion: 'classic' });

    expect(result).toBeInstanceOf(UrlTree);
    expect(TestBed.inject(Router).serializeUrl(result as UrlTree)).toBe(
      '/eu/classic-everlook/auctions',
    );
  });
});
