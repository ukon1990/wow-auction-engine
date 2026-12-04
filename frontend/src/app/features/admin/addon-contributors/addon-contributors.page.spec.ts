import { TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';

import { AddonContributor, AddonDataApiService, AdminApiService } from '@api/generated';
import { AddonContributorsPage } from './addon-contributors.page';

function contributor(overrides: Partial<AddonContributor> = {}): AddonContributor {
  return {
    id: 3,
    hash: 'c-7f3a',
    owner: 'user-182',
    blocked: false,
    rows: 6412,
    lastUpload: '2026-12-02T15:58:00Z',
    createdAt: '2026-11-30T10:00:00Z',
    ...overrides,
  };
}

describe('AddonContributorsPage', () => {
  it('blocks a contributor after confirmation and reloads the list', async () => {
    const api = {
      listAddonContributors: vi
        .fn()
        .mockReturnValueOnce(of([contributor()]))
        .mockReturnValueOnce(of([contributor({ blocked: true, rows: 0 })])),
      blockAddonContributor: vi.fn(() => of(undefined)),
    };
    TestBed.configureTestingModule({
      imports: [AddonContributorsPage],
      providers: [
        { provide: AddonDataApiService, useValue: api },
        {
          provide: AdminApiService,
          useValue: { listUsers: () => throwError(() => new Error('no pool')) },
        },
      ],
    });
    const fixture = TestBed.createComponent(AddonContributorsPage);
    await fixture.whenStable();
    const element = fixture.nativeElement as HTMLElement;
    expect(element.textContent).toContain('user-182'); // the account id when the user list is unavailable
    vi.spyOn(window, 'confirm').mockReturnValueOnce(false).mockReturnValueOnce(true);

    element.querySelector<HTMLButtonElement>('tbody button[aria-label^="Block"]')!.click();
    await fixture.whenStable();
    expect(api.blockAddonContributor).not.toHaveBeenCalled();

    element.querySelector<HTMLButtonElement>('tbody button[aria-label^="Block"]')!.click();
    await fixture.whenStable();
    expect(api.blockAddonContributor).toHaveBeenCalledWith(3);
    expect(element.querySelector('tbody button[aria-label^="Block"]')).toBeNull();
    expect(element.textContent).toContain('Blocked');
  });

  it('lists the latest upload first and sorts by the clicked header', async () => {
    TestBed.configureTestingModule({
      imports: [AddonContributorsPage],
      providers: [
        {
          provide: AddonDataApiService,
          useValue: {
            listAddonContributors: () =>
              of([
                contributor({
                  id: 1,
                  hash: 'c-old',
                  rows: 900,
                  lastUpload: '2026-11-01T00:00:00Z',
                }),
                contributor({ id: 2, hash: 'c-new', rows: 10 }),
              ]),
          },
        },
        { provide: AdminApiService, useValue: { listUsers: () => of([]) } },
      ],
    });
    const fixture = TestBed.createComponent(AddonContributorsPage);
    await fixture.whenStable();
    const element = fixture.nativeElement as HTMLElement;
    const hashes = () =>
      [...element.querySelectorAll('tbody tr td:first-child')].map((cell) => cell.textContent);
    const rows = [...element.querySelectorAll('th')].find(
      (th) => th.textContent?.replace(/[↑↓↕]/, '').trim() === 'Rows',
    )!;
    expect(hashes()).toEqual(['c-new', 'c-old']);

    rows.querySelector('button')!.click();
    await fixture.whenStable();

    expect(hashes()).toEqual(['c-old', 'c-new']);
    expect(rows.getAttribute('aria-sort')).toBe('descending');
  });

  it('shows the account email from the user list', async () => {
    TestBed.configureTestingModule({
      imports: [AddonContributorsPage],
      providers: [
        {
          provide: AddonDataApiService,
          useValue: { listAddonContributors: () => of([contributor()]) },
        },
        {
          provide: AdminApiService,
          useValue: { listUsers: () => of([{ sub: 'user-182', email: 'player@example.com' }]) },
        },
      ],
    });
    const fixture = TestBed.createComponent(AddonContributorsPage);
    await fixture.whenStable();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain('player@example.com');
  });
});
