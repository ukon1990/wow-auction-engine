import { signal } from '@angular/core';
import { DeferBlockBehavior, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, Subject, throwError } from 'rxjs';
import { vi } from 'vitest';

import { AdminDashboardApiService, Dashboard } from '@api/generated';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { ConfirmDialogService } from '@core/services/confirm-dialog.service';
import { ToastService } from '@core/services/toast.service';
import { dashboard, testRealm } from '@features/dashboards/dashboard-test-fixtures';

import { AdminDashboardsPage } from './admin-dashboards.page';

const defaults = (): Dashboard[] => [
  dashboard({ id: 1, kind: 'default', title: 'Potential deals', isPublic: true }),
  dashboard({ id: 2, kind: 'default', title: 'Milling', gameVersions: ['retail'] }),
];

describe('AdminDashboardsPage', () => {
  let api: {
    listAdminDashboards: ReturnType<typeof vi.fn>;
    orderAdminDashboards: ReturnType<typeof vi.fn>;
    updateAdminDashboard: ReturnType<typeof vi.fn>;
    deleteAdminDashboard: ReturnType<typeof vi.fn>;
  };
  let toast: { error: ReturnType<typeof vi.fn>; success: ReturnType<typeof vi.fn> };
  let confirm: ReturnType<typeof vi.fn>;

  async function render(settle = true): Promise<HTMLElement> {
    TestBed.configureTestingModule({
      imports: [AdminDashboardsPage],
      deferBlockBehavior: DeferBlockBehavior.Manual,
      providers: [
        provideRouter([]),
        { provide: AdminDashboardApiService, useValue: api },
        { provide: ToastService, useValue: toast },
        { provide: ConfirmDialogService, useValue: { confirm } },
        { provide: RealmSelectionService, useValue: { selected: signal(testRealm) } },
      ],
    });
    const fixture = TestBed.createComponent(AdminDashboardsPage);
    fixture.detectChanges();
    if (settle) await fixture.whenStable();
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  const button = (page: HTMLElement, name: string) =>
    Array.from(page.querySelectorAll<HTMLElement>('button, a')).find(
      (element) =>
        element.getAttribute('aria-label') === name || element.textContent?.trim() === name,
    );
  const titles = (page: HTMLElement) =>
    Array.from(page.querySelectorAll('span.font-semibold')).map((title) =>
      title.textContent?.trim(),
    );
  const settle = async () => {
    await new Promise((resolve) => setTimeout(resolve));
    TestBed.tick();
  };

  beforeEach(() => {
    vi.stubGlobal(
      'IntersectionObserver',
      class {
        observe = vi.fn();
        unobserve = vi.fn();
        disconnect = vi.fn();
      },
    );
    api = {
      listAdminDashboards: vi.fn(() => of(defaults())),
      orderAdminDashboards: vi.fn(() => of(undefined)),
      updateAdminDashboard: vi.fn((id: number, request: Partial<Dashboard>) =>
        of(dashboard({ ...defaults().find((candidate) => candidate.id === id), ...request })),
      ),
      deleteAdminDashboard: vi.fn(() => of(undefined)),
    };
    toast = { error: vi.fn(), success: vi.fn() };
    confirm = vi.fn(() => Promise.resolve(true));
  });

  afterEach(() => vi.unstubAllGlobals());

  it('shows skeleton rows while the defaults load', async () => {
    api.listAdminDashboards.mockReturnValue(new Subject());

    const page = await render(false);

    expect(page.querySelector('[aria-hidden="true"] .animate-pulse')).toBeTruthy();
    expect(titles(page)).toEqual([]);
  });

  it('offers a retry when the defaults fail to load', async () => {
    api.listAdminDashboards.mockReturnValue(throwError(() => new Error('down')));

    const page = await render();

    expect(page.querySelector('[role="alert"]')?.textContent).toContain('could not be loaded');
    expect(button(page, 'Retry')).toBeTruthy();
  });

  it('says when there are no defaults yet', async () => {
    api.listAdminDashboards.mockReturnValue(of([]));

    const page = await render();

    expect(page.textContent).toContain('There are no default dashboards yet.');
    expect(button(page, 'New default')?.getAttribute('href')).toBe('/admin/dashboards/new');
  });

  it('lists defaults with status, game versions, realm column and actions', async () => {
    const page = await render();

    expect(titles(page)).toEqual(['Potential deals', 'Milling']);
    expect(page.textContent).toContain('Rows on Draenor (EU)');
    expect(page.textContent).toContain('Published');
    expect(page.textContent).toContain('Draft');
    expect(page.textContent).toContain('MoP Classic');
    expect(button(page, 'Unpublish')).toBeTruthy();
    expect(button(page, 'Publish')).toBeTruthy();
    expect(button(page, 'Move Potential deals up')?.hasAttribute('disabled')).toBe(true);
    expect(button(page, 'Move Milling down')?.hasAttribute('disabled')).toBe(true);
    expect(page.querySelector('a[href="/admin/dashboards/2/edit"]')).toBeTruthy();
  });

  it('moves a default down and saves the new order', async () => {
    const page = await render();

    button(page, 'Move Potential deals down')!.click();
    await settle();

    expect(api.orderAdminDashboards).toHaveBeenCalledWith({ ids: [2, 1] });
    expect(titles(page)).toEqual(['Milling', 'Potential deals']);
  });

  it('reloads the saved order when the new one cannot be saved', async () => {
    api.orderAdminDashboards.mockReturnValue(throwError(() => new Error('down')));
    const page = await render();

    button(page, 'Move Milling up')!.click();
    await settle();

    expect(api.listAdminDashboards).toHaveBeenCalledTimes(2);
    expect(titles(page)).toEqual(['Potential deals', 'Milling']);
    expect(toast.error).toHaveBeenCalledWith('The new order could not be saved.');
  });

  it('publishes a draft', async () => {
    const page = await render();

    button(page, 'Publish')!.click();
    await settle();

    expect(api.updateAdminDashboard).toHaveBeenCalledWith(
      2,
      expect.objectContaining({ isPublic: true, title: 'Milling' }),
    );
    expect(button(page, 'Publish')).toBeUndefined();
  });

  it('deletes a default only after confirming', async () => {
    confirm.mockResolvedValue(false);
    const page = await render();

    button(page, 'Delete Milling')!.click();
    await settle();
    expect(api.deleteAdminDashboard).not.toHaveBeenCalled();
    expect(confirm).toHaveBeenCalledWith(
      expect.objectContaining({ message: "Delete 'Milling'? This cannot be undone." }),
    );

    confirm.mockResolvedValue(true);
    button(page, 'Delete Milling')!.click();
    await settle();
    expect(api.deleteAdminDashboard).toHaveBeenCalledWith(2);
    expect(titles(page)).toEqual(['Potential deals']);
  });

  it('disables Publish while the change is saved', async () => {
    api.updateAdminDashboard.mockReturnValue(new Subject());
    const page = await render();

    button(page, 'Publish')!.click();
    TestBed.tick();

    expect(button(page, 'Publish')?.hasAttribute('disabled')).toBe(true);
    expect(api.updateAdminDashboard).toHaveBeenCalledTimes(1);
  });

  it('says when publishing fails', async () => {
    api.updateAdminDashboard.mockReturnValue(throwError(() => new Error('down')));
    const page = await render();

    button(page, 'Publish')!.click();
    await settle();

    expect(toast.error).toHaveBeenCalledWith('The change could not be saved.');
    expect(button(page, 'Publish')?.hasAttribute('disabled')).toBe(false);
  });

  it('says when deleting fails and keeps the default', async () => {
    api.deleteAdminDashboard.mockReturnValue(throwError(() => new Error('down')));
    const page = await render();

    button(page, 'Delete Milling')!.click();
    await settle();

    expect(toast.error).toHaveBeenCalledWith('The dashboard could not be deleted.');
    expect(titles(page)).toEqual(['Potential deals', 'Milling']);
  });
});
