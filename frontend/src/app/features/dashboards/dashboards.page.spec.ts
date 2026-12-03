import { signal, WritableSignal } from '@angular/core';
import {
  ComponentFixture,
  DeferBlockBehavior,
  DeferBlockState,
  TestBed,
} from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { of, Subject, throwError } from 'rxjs';
import { vi } from 'vitest';

import { Dashboard, DashboardRows, Realm } from '@api/generated';
import { AuthUser } from '@core/services/auth.service';
import { ConfirmDialogService } from '@core/services/confirm-dialog.service';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { ToastService } from '@core/services/toast.service';

import { authStub, dashboard, signedInUser, testRealm } from './dashboard-test-fixtures';
import { DashboardService } from './dashboard.service';
import { DashboardsPage } from './dashboards.page';

describe('DashboardsPage', () => {
  let service: {
    defaults: ReturnType<typeof vi.fn>;
    own: ReturnType<typeof vi.fn>;
    order: ReturnType<typeof vi.fn>;
    get: ReturnType<typeof vi.fn>;
    pullParent: ReturnType<typeof vi.fn>;
    setDefaultHidden: ReturnType<typeof vi.fn>;
    copy: ReturnType<typeof vi.fn>;
    rows: ReturnType<typeof vi.fn>;
  };
  let fixture: ComponentFixture<DashboardsPage>;
  let realm: WritableSignal<Realm>;
  const toast = { error: vi.fn(), success: vi.fn() };
  const confirmDialog = { confirm: vi.fn(() => Promise.resolve(true)) };

  async function render(
    user: AuthUser | null,
    settle = true,
    focusDashboardId?: number,
  ): Promise<HTMLElement> {
    TestBed.configureTestingModule({
      imports: [DashboardsPage],
      deferBlockBehavior: DeferBlockBehavior.Manual,
      providers: [
        provideRouter([]),
        authStub(user),
        { provide: DashboardService, useValue: service },
        { provide: ToastService, useValue: toast },
        { provide: ConfirmDialogService, useValue: confirmDialog },
        { provide: RealmSelectionService, useValue: { selected: realm } },
      ],
    });
    if (focusDashboardId !== undefined) {
      vi.spyOn(TestBed.inject(Router), 'currentNavigation').mockReturnValue({
        extras: { state: { focusDashboardId } },
      } as never);
    }
    fixture = TestBed.createComponent(DashboardsPage);
    fixture.detectChanges();
    if (settle) await fixture.whenStable();
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  const headings = (page: HTMLElement) =>
    Array.from(page.querySelectorAll('h2, h3')).map((heading) => heading.textContent?.trim());
  const button = (page: HTMLElement, name: string) =>
    Array.from(page.querySelectorAll<HTMLElement>('button, a')).find(
      (element) =>
        element.getAttribute('aria-label') === name || element.textContent?.trim() === name,
    );

  function rows(totalItems: number, problems: DashboardRows['problems'] = []): DashboardRows {
    return {
      source: 'market',
      marketRows: [],
      page: { page: 0, pageSize: 5, totalItems, totalPages: totalItems > 0 ? 1 : 0 },
      problems,
    };
  }

  /** Loads the rows of the first `count` cards, as if they scrolled into view. */
  async function loadCards(count = Infinity): Promise<void> {
    const blocks = await fixture.getDeferBlocks();
    for (const block of blocks.slice(0, count)) await block.render(DeferBlockState.Complete);
    await fixture.whenStable();
    fixture.detectChanges();
  }

  const checkbox = (page: HTMLElement, label: string) =>
    Array.from(page.querySelectorAll('ee-checkbox-input'))
      .find((element) => element.textContent?.includes(label))
      ?.querySelector<HTMLInputElement>('input');

  beforeEach(() => {
    localStorage.clear();
    realm = signal(testRealm);
    vi.stubGlobal(
      'IntersectionObserver',
      class {
        observe = vi.fn();
        unobserve = vi.fn();
        disconnect = vi.fn();
      },
    );
    service = {
      defaults: vi.fn(() =>
        of([dashboard({ id: 10, kind: 'default', title: 'Profitable crafts' })]),
      ),
      own: vi.fn(() => of<Dashboard[]>([])),
      order: vi.fn(() => of(undefined)),
      get: vi.fn(() => of(dashboard({ id: 5, title: 'Original' }))),
      pullParent: vi.fn(),
      setDefaultHidden: vi.fn(() => of(undefined)),
      copy: vi.fn(() => of(dashboard({ id: 20, title: 'Profitable crafts' }))),
      rows: vi.fn(() => of(rows(3))),
    };
    toast.error.mockReset();
    toast.success.mockReset();
  });

  afterEach(() => vi.unstubAllGlobals());

  it('shows a loading message while the lists load', async () => {
    service.defaults.mockReturnValue(new Subject());

    const page = await render(signedInUser, false);

    expect(page.textContent).toContain('Loading dashboards');
  });

  it('offers a retry when the lists fail to load', async () => {
    service.defaults.mockReturnValue(throwError(() => new Error('down')));

    const page = await render(signedInUser);

    expect(page.querySelector('[role="alert"]')?.textContent).toContain('could not be loaded');
    expect(button(page, 'Retry')).toBeTruthy();
  });

  it('shows defaults and the empty own list to a signed-in user', async () => {
    const page = await render(signedInUser);

    expect(headings(page)).toEqual(['Profitable crafts']);
    expect(page.textContent).toContain('You have no dashboards yet.');
    expect(page.textContent).toContain('Default');
    expect(button(page, 'Copy to my dashboards')?.getAttribute('role')).toBe('menuitem');
  });

  it('lists own dashboards first, then the defaults', async () => {
    service.own.mockReturnValue(of([dashboard({ id: 1, title: 'Cheap herbs' })]));

    const page = await render(signedInUser);

    expect(headings(page)).toEqual(['Cheap herbs', 'Profitable crafts']);
  });

  it('copies a default from its menu', async () => {
    const page = await render(signedInUser);

    button(page, 'More actions for Profitable crafts')!.click();
    TestBed.tick();
    button(page, 'Copy to my dashboards')!.click();
    await new Promise((resolve) => setTimeout(resolve));

    expect(service.copy).toHaveBeenCalledWith(10);
    expect(toast.success).toHaveBeenCalledWith('Copied Profitable crafts to your dashboards.');
  });

  it('hides a default for this user and lists it again under Show hidden', async () => {
    const page = await render(signedInUser);

    button(page, 'More actions for Profitable crafts')!.click();
    TestBed.tick();
    button(page, 'Hide')!.click();
    await new Promise((resolve) => setTimeout(resolve));
    TestBed.tick();

    expect(service.setDefaultHidden).toHaveBeenCalledWith(10, true);
    expect(headings(page)).toEqual([]);
    expect(page.textContent).toContain('Show hidden (1)');
  });

  it('unhides a hidden default from its menu', async () => {
    service.defaults.mockReturnValue(
      of([dashboard({ id: 10, kind: 'default', title: 'Profitable crafts', isHidden: true })]),
    );
    const page = await render(signedInUser);
    (page.querySelector('input[type="checkbox"]') as HTMLInputElement).click();
    TestBed.tick();

    button(page, 'More actions for Profitable crafts')!.click();
    TestBed.tick();
    button(page, 'Unhide')!.click();
    await new Promise((resolve) => setTimeout(resolve));
    TestBed.tick();

    expect(service.setDefaultHidden).toHaveBeenCalledWith(10, false);
    expect(toast.success).toHaveBeenCalledWith('Profitable crafts is shown again.');
    expect(page.textContent).not.toContain('Show hidden (1)');
  });

  it('keeps a default listed when hiding it fails', async () => {
    service.setDefaultHidden.mockReturnValue(throwError(() => new Error('down')));
    const page = await render(signedInUser);

    button(page, 'More actions for Profitable crafts')!.click();
    TestBed.tick();
    button(page, 'Hide')!.click();
    await new Promise((resolve) => setTimeout(resolve));
    TestBed.tick();

    expect(toast.error).toHaveBeenCalledWith('The change could not be saved.');
    expect(headings(page)).toEqual(['Profitable crafts']);
  });

  it('returns focus to the more-actions button when a menu action opens the confirm dialog', async () => {
    service.own.mockReturnValue(of([dashboard({ id: 1, title: 'Cheap herbs' })]));
    let focused: Element | null = null;
    confirmDialog.confirm.mockImplementationOnce(() => {
      focused = document.activeElement;
      return Promise.resolve(false);
    });
    const page = await render(signedInUser);
    document.body.appendChild(page);

    const menu = button(page, 'More actions for Cheap herbs')!;
    menu.click();
    TestBed.tick();
    button(page, 'Delete')!.click();
    await new Promise((resolve) => setTimeout(resolve));

    expect(focused).toBe(menu);
    page.remove();
  });

  it('shows own dashboards with their actions', async () => {
    service.own.mockReturnValue(of([dashboard({ id: 1, title: 'Cheap herbs', isPublic: true })]));

    const page = await render(signedInUser);

    expect(headings(page)).toContain('Cheap herbs');
    expect(button(page, 'More actions for Cheap herbs')).toBeTruthy();
    expect(page.querySelector('[title="Reorder Cheap herbs"]')?.getAttribute('aria-hidden')).toBe(
      'true',
    );
    expect(page.textContent).toContain('Public');
  });

  it('asks anonymous visitors to sign in instead of listing own dashboards', async () => {
    const page = await render(null);

    expect(service.own).not.toHaveBeenCalled();
    expect(headings(page)).toEqual(['Profitable crafts', 'Sign in to save or copy dashboards']);
    expect(button(page, 'Hide')).toBeUndefined();
    expect(button(page, 'Sign in to copy')?.getAttribute('href')).toContain('/login?returnTo=');
  });

  it('says when the filter matches nothing', async () => {
    const page = await render(signedInUser);
    const input = page.querySelector<HTMLInputElement>('input[type="search"], input')!;
    input.value = 'zzz';
    input.dispatchEvent(new Event('input'));
    TestBed.tick();

    expect(page.textContent).toContain("No dashboard matches 'zzz'.");
  });

  it('moves a dashboard down from its menu and saves the new order', async () => {
    service.own.mockReturnValue(
      of([dashboard({ id: 1, title: 'First' }), dashboard({ id: 2, title: 'Second' })]),
    );
    const page = await render(signedInUser);

    button(page, 'More actions for First')!.click();
    TestBed.tick();
    button(page, 'Move down')!.click();
    TestBed.tick();

    expect(service.order).toHaveBeenCalledWith([2, 1]);
    expect(headings(page).slice(0, 2)).toEqual(['Second', 'First']);
    expect(toast.success).toHaveBeenCalledWith('First moved to position 2 of 2');
  });

  it('reloads the saved order when saving the new one fails', async () => {
    service.own.mockReturnValue(
      of([dashboard({ id: 1, title: 'First' }), dashboard({ id: 2, title: 'Second' })]),
    );
    service.order.mockReturnValue(throwError(() => new Error('down')));
    const page = await render(signedInUser);

    button(page, 'More actions for First')!.click();
    TestBed.tick();
    button(page, 'Move down')!.click();
    await new Promise((resolve) => setTimeout(resolve));
    TestBed.tick();

    expect(service.own).toHaveBeenCalledTimes(2);
    expect(headings(page).slice(0, 2)).toEqual(['First', 'Second']);
    expect(toast.error).toHaveBeenCalledWith('The new order could not be saved.');
  });

  it('drops the copy banner when the original is gone', async () => {
    service.own.mockReturnValue(
      of([dashboard({ id: 1, title: 'My copy', parentId: 5, parentChanged: true })]),
    );
    service.pullParent.mockReturnValue(throwError(() => ({ status: 409 })));
    const page = await render(signedInUser);
    expect(page.textContent).toContain('Copy of Original.');

    button(page, 'Update from original')!.click();
    await new Promise((resolve) => setTimeout(resolve));
    TestBed.tick();

    expect(confirmDialog.confirm).toHaveBeenCalled();
    expect(service.pullParent).toHaveBeenCalledWith(1);
    expect(toast.error).toHaveBeenCalledWith('The original is no longer available.');
    expect(button(page, 'Update from original')).toBeUndefined();
  });

  describe('empty dashboards', () => {
    beforeEach(() => {
      service.own.mockReturnValue(
        of([dashboard({ id: 1, title: 'Nothing here' }), dashboard({ id: 2, title: 'Busy' })]),
      );
      service.rows.mockImplementation((id: number) => of(rows(id === 1 ? 0 : 3)));
    });

    it('hides a dashboard whose rows came back empty and counts it', async () => {
      const page = await render(signedInUser);
      await loadCards();

      expect(headings(page)).toEqual(['Busy', 'Profitable crafts']);
      expect(checkbox(page, 'Show empty (1)')?.checked).toBe(false);
    });

    it('lists empty dashboards again under Show empty and remembers the choice', async () => {
      const page = await render(signedInUser);
      await loadCards();

      checkbox(page, 'Show empty (1)')!.click();
      TestBed.tick();

      expect(headings(page)).toEqual(['Nothing here', 'Busy', 'Profitable crafts']);
      expect(localStorage.getItem('wae.dashboards.showEmpty')).toBe('on');
    });

    it('starts with Show empty on when this browser chose it', async () => {
      localStorage.setItem('wae.dashboards.showEmpty', 'on');
      const page = await render(signedInUser);
      await loadCards();

      expect(headings(page)).toEqual(['Nothing here', 'Busy', 'Profitable crafts']);
      expect(checkbox(page, 'Show empty (1)')?.checked).toBe(true);
    });

    it('keeps a dashboard with rule problems listed', async () => {
      service.rows.mockImplementation((id: number) =>
        of(
          id === 1
            ? rows(0, [{ group: 0, rule: 0, code: 'unknownField', field: 'price' }])
            : rows(3),
        ),
      );
      const page = await render(signedInUser);
      await loadCards();

      expect(headings(page)).toEqual(['Nothing here', 'Busy', 'Profitable crafts']);
      expect(checkbox(page, 'Show empty')).toBeUndefined();
    });

    it('keeps cards listed until their rows load', async () => {
      service.own.mockReturnValue(
        of([dashboard({ id: 2, title: 'Busy' }), dashboard({ id: 1, title: 'Nothing here' })]),
      );
      const page = await render(signedInUser);
      await loadCards(1);

      expect(headings(page)).toEqual(['Busy', 'Nothing here', 'Profitable crafts']);
      expect(checkbox(page, 'Show empty')).toBeUndefined();
    });

    it("hides dashboards that don't work on the realm's game version", async () => {
      service.defaults.mockReturnValue(
        of([
          dashboard({ id: 10, kind: 'default', title: 'Classic only', gameVersions: ['classic'] }),
        ]),
      );
      const page = await render(signedInUser);

      expect(headings(page)).not.toContain('Classic only');
      expect(page.textContent).toContain('Show empty (1)');
    });

    it('says so when every dashboard is empty and offers to show them', async () => {
      service.defaults.mockReturnValue(of([]));
      service.rows.mockReturnValue(of(rows(0)));
      const page = await render(signedInUser);
      await loadCards();

      expect(headings(page)).toEqual([]);
      expect(page.querySelector('[role="status"]')?.textContent).toContain(
        'All 2 dashboards are empty right now.',
      );

      button(page, 'Show empty dashboards')!.click();
      TestBed.tick();

      expect(headings(page)).toEqual(['Nothing here', 'Busy']);
    });

    it('keeps empty dashboards hidden when the same realm is selected again', async () => {
      const page = await render(signedInUser);
      await loadCards();

      realm.set({ ...testRealm });
      TestBed.tick();

      expect(headings(page)).toEqual(['Busy', 'Profitable crafts']);
    });

    it('lists empty dashboards again on another realm until their rows load', async () => {
      const page = await render(signedInUser);
      await loadCards();

      realm.set({ ...testRealm, slug: 'silvermoon', name: 'Silvermoon' });
      TestBed.tick();

      expect(headings(page)).toEqual(['Nothing here', 'Busy', 'Profitable crafts']);
    });

    it('moves focus to the next card when the focused card turns out empty', async () => {
      const page = await render(signedInUser);
      document.body.appendChild(page);
      page.querySelector<HTMLElement>('#dashboard-1')!.focus();

      await loadCards();
      TestBed.tick();

      expect(document.activeElement?.id).toBe('dashboard-2');
      page.remove();
    });

    it('moves focus to the previous card when the last card turns out empty', async () => {
      service.defaults.mockReturnValue(of([]));
      service.own.mockReturnValue(
        of([dashboard({ id: 2, title: 'Busy' }), dashboard({ id: 1, title: 'Nothing here' })]),
      );
      const page = await render(signedInUser);
      document.body.appendChild(page);
      page.querySelector<HTMLElement>('#dashboard-1')!.focus();

      await loadCards();
      TestBed.tick();

      expect(document.activeElement?.id).toBe('dashboard-2');
      page.remove();
    });

    it('keeps the just-saved dashboard listed even when it is empty', async () => {
      const page = await render(signedInUser, true, 1);
      await loadCards();

      expect(headings(page)).toEqual(['Nothing here', 'Busy', 'Profitable crafts']);
      expect(checkbox(page, 'Show empty')).toBeUndefined();
    });

    it('moves the empty dashboard within the full own list', async () => {
      service.own.mockReturnValue(
        of([
          dashboard({ id: 2, title: 'Busy' }),
          dashboard({ id: 1, title: 'Nothing here' }),
          dashboard({ id: 3, title: 'Also busy' }),
        ]),
      );
      const page = await render(signedInUser);
      await loadCards();

      button(page, 'More actions for Busy')!.click();
      TestBed.tick();
      button(page, 'Move down')!.click();
      TestBed.tick();

      expect(service.order).toHaveBeenCalledWith([1, 3, 2]);
      expect(toast.success).toHaveBeenCalledWith('Busy moved to position 2 of 2');
    });
  });
});
