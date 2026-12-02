import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { of, throwError } from 'rxjs';
import { vi } from 'vitest';

import { RealmSelectionService } from '@core/services/realm-selection.service';
import { ToastService } from '@core/services/toast.service';

import { DashboardCopyButtonComponent } from './dashboard-copy-button.component';
import { dashboard, testRealm } from './dashboard-test-fixtures';
import { DashboardService } from './dashboard.service';

describe('DashboardCopyButtonComponent', () => {
  const copy = vi.fn();
  const toast = { error: vi.fn(), success: vi.fn() };

  function render(signedIn: boolean): HTMLElement {
    TestBed.configureTestingModule({
      imports: [DashboardCopyButtonComponent],
      providers: [
        provideRouter([]),
        { provide: DashboardService, useValue: { copy } },
        { provide: ToastService, useValue: toast },
        { provide: RealmSelectionService, useValue: { selected: signal(testRealm) } },
      ],
    });
    const fixture = TestBed.createComponent(DashboardCopyButtonComponent);
    fixture.componentRef.setInput('dashboardId', 7);
    fixture.componentRef.setInput('signedIn', signedIn);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  const settle = () => new Promise((resolve) => setTimeout(resolve));

  beforeEach(() => {
    copy.mockReset();
    toast.error.mockReset();
  });

  it('asks anonymous visitors to sign in', () => {
    const page = render(false);

    expect(page.querySelector('a')?.textContent).toContain('Sign in to copy');
    expect(page.querySelector('a')?.getAttribute('href')).toContain('/login?returnTo=');
  });

  it('copies and opens the copy in the editor', async () => {
    copy.mockReturnValue(of(dashboard({ id: 42 })));
    const page = render(true);
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

    page.querySelector('button')!.click();
    await settle();

    expect(copy).toHaveBeenCalledWith(7);
    expect(navigate).toHaveBeenCalledWith(['/', 'eu', 'draenor', 'dashboards', '42', 'edit']);
  });

  it('says when the dashboard limit is reached', async () => {
    copy.mockReturnValue(throwError(() => ({ status: 409 })));
    const page = render(true);

    page.querySelector('button')!.click();
    await settle();

    expect(toast.error).toHaveBeenCalledWith(
      'You already have 50 dashboards. Delete one to copy another.',
    );
  });

  it('says when the copy failed for another reason', async () => {
    copy.mockReturnValue(throwError(() => ({ status: 500 })));
    const page = render(true);

    page.querySelector('button')!.click();
    await settle();

    expect(toast.error).toHaveBeenCalledWith('The dashboard could not be copied.');
  });
});
