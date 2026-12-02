import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { of } from 'rxjs';
import { vi } from 'vitest';

import { AuthUser } from '@core/services/auth.service';
import { RealmSelectionService } from '@core/services/realm-selection.service';

import { authStub, dashboard, signedInUser, testRealm } from './dashboard-test-fixtures';
import { DashboardService } from './dashboard.service';
import { PublicDashboardsPage } from './public-dashboards.page';

describe('PublicDashboardsPage', () => {
  const searchPublic = vi.fn();
  const get = vi.fn();

  async function render(
    user: AuthUser | null,
    realm = testRealm,
    queryParams: Record<string, string> = {},
  ): Promise<HTMLElement> {
    TestBed.configureTestingModule({
      imports: [PublicDashboardsPage],
      providers: [
        provideRouter([]),
        authStub(user),
        { provide: DashboardService, useValue: { searchPublic, get, fields: () => of([]) } },
        { provide: RealmSelectionService, useValue: { selected: signal(realm) } },
      ],
    });
    await TestBed.inject(Router).navigate([], { queryParams });
    const fixture = TestBed.createComponent(PublicDashboardsPage);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  beforeEach(() => {
    searchPublic.mockReturnValue(
      of({
        items: [
          dashboard({ title: 'Herb flips', tags: ['herbalism'], copyCount: 41, isPublic: true }),
        ],
        page: { page: 0, pageSize: 25, totalItems: 1, totalPages: 1 },
      }),
    );
  });

  it('lists the results with their count, tags and copies', async () => {
    const page = await render(signedInUser);

    expect(searchPublic).toHaveBeenCalledWith('', '', '', 0);
    expect(page.querySelector('[role="status"]')?.textContent).toContain('1 dashboard');
    expect(page.textContent).toContain('Herb flips');
    expect(page.textContent).toContain('41 copies');
    expect(page.querySelector('[aria-label="Tags"] button')?.getAttribute('aria-pressed')).toBe(
      'false',
    );
  });

  it('tells anonymous visitors they can open but need to sign in to copy', async () => {
    const page = await render(null);

    expect(page.textContent).toContain('You are not signed in.');
    expect(page.querySelector('a[href^="/login"]')).toBeTruthy();
  });

  it('says when nothing matches', async () => {
    searchPublic.mockReturnValue(
      of({ items: [], page: { page: 0, pageSize: 25, totalItems: 0, totalPages: 0 } }),
    );

    const page = await render(signedInUser);

    expect(page.textContent).toContain('No public dashboard matches.');
  });

  it('says a selected crafting dashboard does not work on MoP Classic', async () => {
    get.mockReturnValue(
      of(dashboard({ id: 4, title: 'Crafts', gameVersions: ['retail', 'forever'] })),
    );

    const page = await render(
      signedInUser,
      { ...testRealm, gameVersion: 'classic' },
      {
        selected: '4',
      },
    );

    const panel = page.querySelector('[aria-labelledby="public-selected-title"]');
    expect(panel?.textContent).toContain("Doesn't work on MoP Classic.");
    expect(panel?.querySelector('app-dashboard-card-body')).toBeNull();
  });
});
