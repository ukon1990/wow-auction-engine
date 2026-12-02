import { inject } from '@angular/core';
import { CanDeactivateFn } from '@angular/router';

import { ConfirmDialogService } from '@core/services/confirm-dialog.service';

/** Pages with unsaved edits; the router asks before leaving them. */
export interface PendingChanges {
  hasPendingChanges(): boolean;
}

export const pendingDashboardChangesGuard: CanDeactivateFn<PendingChanges> = (component) =>
  !component.hasPendingChanges() ||
  inject(ConfirmDialogService).confirm({
    message: $localize`:@@dashboard.editor.confirmDiscard:Discard your unsaved changes to this dashboard?`,
    confirmLabel: $localize`:@@dashboard.editor.discard:Discard changes`,
    destructive: true,
  });
