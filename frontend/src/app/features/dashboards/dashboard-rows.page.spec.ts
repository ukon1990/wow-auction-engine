import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { vi } from 'vitest';

import { DashboardRows } from '@api/generated';
import { LocaleService } from '@core/services/locale.service';
import { PageTitleStrategy } from '@core/services/page-title.strategy';
import { RealmSelectionService } from '@core/services/realm-selection.service';

import { DashboardRowsPage } from './dashboard-rows.page';
import { authStub, dashboard, signedInUser, testRealm } from './dashboard-test-fixtures';
import { DashboardService } from './dashboard.service';

const emptyRows: DashboardRows = {
  source: 'market',
  marketRows: [],
  page: { page: 1, pageSize: 25, totalItems: 30, totalPages: 2 },
  problems: [],
};

describe('DashboardRowsPage', () => {
  let service: Record<'get' | 'rows' | 'own', ReturnType<typeof vi.fn>>;

  async function render(id: string, page = '0'): Promise<HTMLElement> {
    TestBed.configureTestingModule({
      imports: [DashboardRowsPage],
      providers: [
        provideRouter([]),
        authStub(signedInUser),
        { provide: DashboardService, useValue: service },
        { provide: RealmSelectionService, useValue: { selected: signal(testRealm) } },
        { provide: PageTitleStrategy, useValue: { setPageTitle: vi.fn() } },
        { provide: LocaleService, useValue: { formatLocale: () => 'en' } },
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: { paramMap: convertToParamMap({ id }) },
            queryParamMap: of(convertToParamMap({ page })),
          },
        },
      ],
    });
    const fixture = TestBed.createComponent(DashboardRowsPage);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  beforeEach(() => {
    service = {
      get: vi.fn(() => of(dashboard({ id: 3, kind: 'default', title: 'Cheap herbs' }))),
      rows: vi.fn(() => of(emptyRows)),
      own: vi.fn(() => of([])),
    };
  });

  it('loads the page of rows named in the URL', async () => {
    const page = await render('3', '1');

    expect(service.rows).toHaveBeenCalledWith(3, testRealm, 1);
    expect(page.textContent).toContain('Copy to my dashboards');
  });

  it('says the dashboard does not exist when it cannot be loaded', async () => {
    service.get.mockReturnValue(throwError(() => ({ status: 404 })));

    const page = await render('3');

    expect(page.querySelector('[role="alert"]')?.textContent).toContain('does not exist');
  });

  it('says the dashboard does not exist for an id that is not a number', async () => {
    const page = await render('abc');

    expect(service.get).not.toHaveBeenCalled();
    expect(page.querySelector('[role="alert"]')?.textContent).toContain('does not exist');
  });

  it('explains rule problems instead of saying no items match, with an edit link for the owner', async () => {
    service.own.mockReturnValue(of([dashboard({ id: 3 })]));
    service.rows.mockReturnValue(
      of({
        ...emptyRows,
        page: { ...emptyRows.page, totalItems: 0 },
        problems: [{ group: 0, rule: 0, code: 'unknownField', field: 'price' }],
      }),
    );

    const page = await render('3');

    expect(page.textContent).toContain("This dashboard has rules that can't run here");
    expect(page.textContent).toContain('Rule 1: unknown field Price.');
    expect(page.textContent).not.toContain('No items match');
    expect(
      Array.from(page.querySelectorAll('a'))
        .find((link) => link.textContent?.includes('Edit the rules'))
        ?.getAttribute('href'),
    ).toBe('/eu/draenor/dashboards/3/edit');
  });

  it('offers a retry when the rows fail to load', async () => {
    service.rows.mockReturnValue(throwError(() => new Error('down')));

    const page = await render('3');

    expect(page.querySelector('[role="alert"]')?.textContent).toContain(
      'The rows could not be loaded.',
    );
  });
});
