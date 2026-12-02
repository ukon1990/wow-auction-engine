import { TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { vi } from 'vitest';

import { DashboardRows } from '@api/generated';
import { dashboard, testRealm } from '@features/dashboards/dashboard-test-fixtures';
import { DashboardService } from '@features/dashboards/dashboard.service';

import { AdminDashboardRowCountComponent } from './admin-dashboard-row-count.component';

const rows = (totalItems: number): DashboardRows => ({
  source: 'market',
  marketRows: [],
  page: { page: 0, pageSize: 25, totalItems, totalPages: 1 },
  problems: [],
});

describe('AdminDashboardRowCountComponent', () => {
  let service: Record<'rows' | 'preview', ReturnType<typeof vi.fn>>;

  async function render(isPublic: boolean): Promise<HTMLElement> {
    TestBed.configureTestingModule({
      imports: [AdminDashboardRowCountComponent],
      providers: [{ provide: DashboardService, useValue: service }],
    });
    const fixture = TestBed.createComponent(AdminDashboardRowCountComponent);
    fixture.componentRef.setInput('dashboard', dashboard({ id: 3, kind: 'default', isPublic }));
    fixture.componentRef.setInput('realm', testRealm);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  beforeEach(() => {
    service = { rows: vi.fn(() => of(rows(12))), preview: vi.fn(() => of(rows(4))) };
  });

  it('counts the rows of a published default', async () => {
    const page = await render(true);

    expect(service.rows).toHaveBeenCalledWith(3, testRealm);
    expect(page.textContent?.trim()).toBe('12');
  });

  it('previews a draft, which the rows endpoint does not show', async () => {
    const page = await render(false);

    expect(service.preview).toHaveBeenCalledWith(dashboard().definition, testRealm);
    expect(page.textContent?.trim()).toBe('4');
  });

  it('shows a dash when the count cannot be loaded', async () => {
    service.rows.mockReturnValue(throwError(() => new Error('down')));

    const page = await render(true);

    expect(page.querySelector('[aria-hidden="true"]')?.textContent).toBe('—');
    expect(page.textContent).toContain('Not available');
  });
});
