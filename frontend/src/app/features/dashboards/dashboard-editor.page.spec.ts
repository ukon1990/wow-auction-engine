import { Component, input, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter, Router } from '@angular/router';
import { of, throwError } from 'rxjs';
import { vi } from 'vitest';

import { Realm } from '@api/generated';
import { RealmSelectionService } from '@core/services/realm-selection.service';

import { DashboardEditorComponent } from './dashboard-editor.component';
import { DashboardEditorPage } from './dashboard-editor.page';
import { DashboardEditorState } from './dashboard-editor.state';
import { dashboard, testRealm } from './dashboard-test-fixtures';
import { DashboardService } from './dashboard.service';

@Component({ selector: 'app-dashboard-editor', template: '' })
class EditorStub {
  readonly state = input<DashboardEditorState>();
  readonly testRealm = input<Realm | null>();
  readonly saveErrors = input<{ form?: string }>({});
}

describe('DashboardEditorPage', () => {
  let service: Record<'get' | 'create' | 'update', ReturnType<typeof vi.fn>>;

  async function render(id: string | null) {
    TestBed.configureTestingModule({
      imports: [DashboardEditorPage],
      providers: [
        provideRouter([]),
        { provide: DashboardService, useValue: service },
        { provide: RealmSelectionService, useValue: { selected: signal(testRealm) } },
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { paramMap: convertToParamMap(id ? { id } : {}) } },
        },
      ],
    });
    TestBed.overrideComponent(DashboardEditorPage, {
      remove: { imports: [DashboardEditorComponent] },
      add: { imports: [EditorStub] },
    });
    const fixture = TestBed.createComponent(DashboardEditorPage);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    const page = fixture.nativeElement as HTMLElement;
    const editor = () => fixture.debugElement.query((node) => node.name === 'app-dashboard-editor');
    return { fixture, page, editor };
  }

  beforeEach(() => {
    service = {
      get: vi.fn(() => of(dashboard({ id: 4, title: 'Cheap herbs' }))),
      create: vi.fn(() => of(dashboard({ id: 9, title: 'New' }))),
      update: vi.fn(() => of(dashboard({ id: 4, title: 'Cheap herbs' }))),
    };
  });

  it('loads the dashboard to edit', async () => {
    const { page, editor } = await render('4');

    expect(service.get).toHaveBeenCalledWith(4);
    expect(page.querySelector('h1')?.textContent).toContain('Edit dashboard');
    expect(editor().componentInstance.state()!.draft().title).toBe('Cheap herbs');
  });

  it('shows not found for a missing dashboard or an id that is not a number', async () => {
    service.get.mockReturnValue(throwError(() => ({ status: 404 })));
    const missing = await render('4');
    expect(missing.page.querySelector('[role="alert"]')?.textContent).toContain('does not exist');

    TestBed.resetTestingModule();
    const invalid = await render('abc');
    expect(invalid.page.querySelector('[role="alert"]')?.textContent).toContain('does not exist');
  });

  it('offers a retry when loading fails', async () => {
    service.get.mockReturnValueOnce(throwError(() => ({ status: 500 })));
    const { fixture, page, editor } = await render('4');

    Array.from(page.querySelectorAll('button'))
      .find((button) => button.textContent?.trim() === 'Retry')!
      .click();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(editor().componentInstance.state()!.draft().title).toBe('Cheap herbs');
  });

  it('creates a dashboard and focuses its card on the dashboards page', async () => {
    const { fixture, editor } = await render(null);
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

    editor().triggerEventHandler('save', { title: 'New' });
    await fixture.whenStable();

    expect(service.create).toHaveBeenCalledWith({ title: 'New' });
    expect(navigate).toHaveBeenCalledWith(['/', 'eu', 'draenor', 'dashboards'], {
      state: { focusDashboardId: 9 },
    });
  });
});
