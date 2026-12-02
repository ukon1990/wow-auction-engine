import { signal } from '@angular/core';
import { DeferBlockBehavior, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, Subject, throwError } from 'rxjs';
import { vi } from 'vitest';

import { Dashboard } from '@api/generated';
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
  };
  const toast = { error: vi.fn(), success: vi.fn() };
  const confirmDialog = { confirm: vi.fn(() => Promise.resolve(true)) };

  async function render(user: AuthUser | null, settle = true): Promise<HTMLElement> {
    TestBed.configureTestingModule({
      imports: [DashboardsPage],
      deferBlockBehavior: DeferBlockBehavior.Manual,
      providers: [
        provideRouter([]),
        authStub(user),
        { provide: DashboardService, useValue: service },
        { provide: ToastService, useValue: toast },
        { provide: ConfirmDialogService, useValue: confirmDialog },
        { provide: RealmSelectionService, useValue: { selected: signal(testRealm) } },
      ],
    });
    const fixture = TestBed.createComponent(DashboardsPage);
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

  beforeEach(() => {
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
});
