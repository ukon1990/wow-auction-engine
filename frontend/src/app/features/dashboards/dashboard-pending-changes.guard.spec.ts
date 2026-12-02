import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, RouterStateSnapshot } from '@angular/router';
import { vi } from 'vitest';

import { ConfirmDialogService } from '@core/services/confirm-dialog.service';

import { pendingDashboardChangesGuard } from './dashboard-pending-changes.guard';

describe('pendingDashboardChangesGuard', () => {
  const confirm = vi.fn<ConfirmDialogService['confirm']>();

  beforeEach(() => {
    confirm.mockReset();
    TestBed.configureTestingModule({
      providers: [{ provide: ConfirmDialogService, useValue: { confirm } }],
    });
  });

  const leave = (pending: boolean) =>
    TestBed.runInInjectionContext(() =>
      pendingDashboardChangesGuard(
        { hasPendingChanges: () => pending },
        {} as ActivatedRouteSnapshot,
        {} as RouterStateSnapshot,
        {} as RouterStateSnapshot,
      ),
    );

  it('leaves a clean editor without asking', () => {
    expect(leave(false)).toBe(true);
    expect(confirm).not.toHaveBeenCalled();
  });

  it('asks before discarding unsaved changes and stays when the user cancels', async () => {
    confirm.mockResolvedValue(false);

    expect(await leave(true)).toBe(false);
    expect(confirm).toHaveBeenCalledWith(
      expect.objectContaining({ message: 'Discard your unsaved changes to this dashboard?' }),
    );
  });
});
