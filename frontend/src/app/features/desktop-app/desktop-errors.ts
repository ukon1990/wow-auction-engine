import { HttpErrorResponse } from '@angular/common/http';

import { sessionEndedMessage } from '@core/services/addon-upload.service';
import { bridgeErrorCode } from '@core/services/desktop-bridge.service';

export function bridgeErrorMessage(): string {
  return $localize`:@@desktopApp.bridgeError:The app could not do this. Try again; if it keeps failing, restart Tradewright.`;
}

/** The message for a failed Restore: the export's HTTP error or the app's refusal to write. */
export function restoreErrorMessage(cause: unknown): string {
  if (bridgeErrorCode(cause) === 409) {
    return $localize`:@@desktopApp.restore.addonMissing:Install or update the Tradewright addons first.`;
  }
  if (cause instanceof HttpErrorResponse && cause.status === 401) return sessionEndedMessage();
  if (cause instanceof HttpErrorResponse && cause.status === 404) {
    return $localize`:@@desktopApp.restore.none:There is nothing to restore yet: upload this game version's data first.`;
  }
  if (cause instanceof HttpErrorResponse && cause.status === 429) {
    return $localize`:@@desktopApp.restore.tooMany:Too many restores. Try again in a minute.`;
  }
  if (cause instanceof HttpErrorResponse) {
    return $localize`:@@desktopApp.restore.error:Your data could not be loaded. Try again.`;
  }
  return bridgeErrorMessage();
}
