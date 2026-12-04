import { HttpClient } from '@angular/common/http';
import { inject, Injectable, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';

import { AddonDataApiService } from '@api/generated';
import { AuthService } from '@core/services/auth.service';
import { ConfirmDialogService } from '@core/services/confirm-dialog.service';
import { DesktopBridgeService } from '@core/services/desktop-bridge.service';
import { ToastService } from '@core/services/toast.service';

/** Signing out and deleting all personal addon data: shared by the profile and the desktop app's settings. */
@Injectable({ providedIn: 'root' })
export class AccountActionsService {
  private readonly auth = inject(AuthService);
  private readonly http = inject(HttpClient);
  private readonly addonData = inject(AddonDataApiService);
  private readonly confirmDialog = inject(ConfirmDialogService);
  private readonly toast = inject(ToastService);
  private readonly desktopBridge = inject(DesktopBridgeService);

  readonly deletingData = signal(false);

  async signOut(): Promise<void> {
    this.auth.setSignedOut();
    try {
      await firstValueFrom(this.http.post<void>('/auth/logout', null));
      window.location.assign('/');
    } catch {
      // Direct navigation remains a compatibility fallback if the POST cannot reach the BFF.
      window.location.assign('/auth/logout');
    }
  }

  async deletePersonalData(): Promise<void> {
    const confirmed = await this.confirmDialog.confirm({
      message: $localize`:@@profile.deleteDataConfirm:Delete all your personal addon data in every game version: characters, inventory, ledger and sales, income, salvage log, upload history and addon settings? Anonymous game data you contributed stays and is no longer linked to you. This cannot be undone.`,
      confirmLabel: $localize`:@@profile.deleteDataConfirmLabel:Delete all`,
      destructive: true,
    });
    if (!confirmed || this.deletingData()) return;
    this.deletingData.set(true);
    try {
      await firstValueFrom(this.addonData.deleteAddonPersonalData());
      // In the desktop app the restored copy on this computer goes too.
      if (this.desktopBridge.available()) {
        await this.desktopBridge
          .clearPersonal()
          .catch(() =>
            this.toast.error(
              $localize`:@@profile.clearRestoreError:The restored copy on this computer could not be emptied. Restart the Tradewright app and delete again.`,
            ),
          );
      }
      this.toast.success($localize`:@@profile.dataDeleted:Your personal data was deleted.`);
    } catch {
      this.toast.error(
        $localize`:@@profile.deleteDataError:Your personal data could not be deleted. Try again.`,
      );
    } finally {
      this.deletingData.set(false);
    }
  }
}
