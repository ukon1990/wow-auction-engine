import { Component, input, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter, Router } from '@angular/router';
import { of, throwError } from 'rxjs';
import { vi } from 'vitest';

import { AdminDashboardApiService, Realm } from '@api/generated';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { DashboardEditorComponent } from '@features/dashboards/dashboard-editor.component';
import { dashboard, testRealm } from '@features/dashboards/dashboard-test-fixtures';

import { AdminDashboardEditorPage } from './admin-dashboard-editor.page';

@Component({ selector: 'app-dashboard-editor', template: '' })
class EditorStub {
  readonly state = input<unknown>();
  readonly mode = input<string>();
  readonly testRealm = input<Realm | null>();
  readonly backLink = input<unknown>();
  readonly saving = input<boolean>();
  readonly saveErrors = input<{ form?: string }>({});
}

const foreverHouse: Realm = {
  ...testRealm,
  slug: 'forever-normal-horde',
  name: 'forever-normal-horde',
  gameVersion: 'forever',
  ruleset: 'normal',
  faction: 'horde',
};

describe('AdminDashboardEditorPage', () => {
  let api: {
    listAdminDashboards: ReturnType<typeof vi.fn>;
    createAdminDashboard: ReturnType<typeof vi.fn>;
    updateAdminDashboard: ReturnType<typeof vi.fn>;
  };

  async function render(id: string | null) {
    TestBed.configureTestingModule({
      imports: [AdminDashboardEditorPage],
      providers: [
        provideRouter([]),
        { provide: AdminDashboardApiService, useValue: api },
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { paramMap: convertToParamMap(id ? { id } : {}) } },
        },
        {
          provide: RealmSelectionService,
          useValue: {
            selected: signal(testRealm),
            realms: signal([testRealm, foreverHouse]),
            ensureCatalogLoaded: vi.fn(() => Promise.resolve([])),
          },
        },
      ],
    });
    TestBed.overrideComponent(AdminDashboardEditorPage, {
      remove: { imports: [DashboardEditorComponent] },
      add: { imports: [EditorStub] },
    });
    const fixture = TestBed.createComponent(AdminDashboardEditorPage);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    const page = fixture.nativeElement as HTMLElement;
    const editor = () => fixture.debugElement.query((node) => node.name === 'app-dashboard-editor');
    return { fixture, page, editor };
  }

  beforeEach(() => {
    api = {
      listAdminDashboards: vi.fn(() =>
        of([dashboard({ id: 7, kind: 'default', title: 'Milling' })]),
      ),
      createAdminDashboard: vi.fn(() => of(dashboard({ id: 8 }))),
      updateAdminDashboard: vi.fn(() => of(dashboard({ id: 7 }))),
    };
  });

  it('opens the admin editor on the selected realm and switches the test realm', async () => {
    const { fixture, page, editor } = await render(null);
    const select = page.querySelector<HTMLSelectElement>('select')!;

    expect(editor().componentInstance.mode()).toBe('admin');
    expect(editor().componentInstance.testRealm()).toEqual(testRealm);
    expect(Array.from(select.options).map((option) => option.textContent?.trim())).toEqual([
      'Draenor (EU)',
      'Forever · Normal · Horde (EU)',
    ]);

    select.value = 'eu/forever-normal-horde';
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();

    expect(editor().componentInstance.testRealm()).toEqual(foreverHouse);
  });

  it('loads a default, drafts included, from the admin list', async () => {
    const { page, editor } = await render('7');

    expect(page.querySelector('h1')?.textContent).toContain('Edit default dashboard');
    expect(editor()).toBeTruthy();
  });

  it('shows not found for an unknown default', async () => {
    const { page } = await render('99');

    expect(page.querySelector('[role="alert"]')?.textContent).toContain('does not exist');
  });

  it('creates a default and returns to the list', async () => {
    const { fixture, editor } = await render(null);
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

    editor().triggerEventHandler('save', { title: 'New' });
    await fixture.whenStable();

    expect(api.createAdminDashboard).toHaveBeenCalledWith({ title: 'New' });
    expect(navigate).toHaveBeenCalledWith(['/admin/dashboards']);
  });

  it('explains the limit of 50 defaults', async () => {
    api.createAdminDashboard.mockReturnValue(throwError(() => ({ status: 409 })));
    const { fixture, editor } = await render(null);

    editor().triggerEventHandler('save', { title: 'New' });
    await fixture.whenStable();
    fixture.detectChanges();

    expect(editor().componentInstance.saveErrors().form).toContain('already 50 default');
  });
});
