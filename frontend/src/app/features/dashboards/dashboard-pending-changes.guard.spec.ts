import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, RouterStateSnapshot } from '@angular/router';
import { vi } from 'vitest';

import { confirmDiscard, pendingDashboardChangesGuard } from './dashboard-pending-changes.guard';

describe('pendingDashboardChangesGuard', () => {
  const leave = (confirmDiscardChanges: () => boolean) =>
    TestBed.runInInjectionContext(() =>
      pendingDashboardChangesGuard(
        { confirmDiscardChanges },
        {} as ActivatedRouteSnapshot,
        {} as RouterStateSnapshot,
        {} as RouterStateSnapshot,
      ),
    );

  afterEach(() => vi.restoreAllMocks());

  it('asks the page whether its changes may be discarded', () => {
    expect(leave(() => true)).toBe(true);
    expect(leave(() => false)).toBe(false);
  });

  it('leaves a clean editor without asking', () => {
    const confirm = vi.spyOn(window, 'confirm');

    expect(confirmDiscard(false)).toBe(true);
    expect(confirm).not.toHaveBeenCalled();
  });

  it('asks before discarding unsaved changes', () => {
    vi.spyOn(window, 'confirm').mockReturnValue(false);

    expect(confirmDiscard(true)).toBe(false);
    expect(window.confirm).toHaveBeenCalledWith('Discard your unsaved changes to this dashboard?');
  });
});
