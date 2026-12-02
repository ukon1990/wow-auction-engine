import { CanDeactivateFn } from '@angular/router';

/** Pages with unsaved edits confirm before the router leaves them. */
export interface PendingChanges {
  confirmDiscardChanges(): boolean;
}

export const pendingDashboardChangesGuard: CanDeactivateFn<PendingChanges> = (component) =>
  component.confirmDiscardChanges();

export function confirmDiscard(dirty: boolean): boolean {
  if (!dirty || typeof window === 'undefined') return true;
  return window.confirm(
    $localize`:@@dashboard.editor.confirmDiscard:Discard your unsaved changes to this dashboard?`,
  );
}
