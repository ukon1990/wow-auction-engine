import { AdminCopyTextComponent } from '../shared/admin-copy-text.component';
import { DecimalPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';

import { AddonContributor, AddonDataApiService, AdminApiService } from '@api/generated';
import { ToastService } from '@core/services/toast.service';
import { SORT_TABLE, type SortColumns } from '@shared/sort-table/sort-table';
import { LocaleDatePipe, PageFrameComponent } from '@ui';

@Component({
  selector: 'app-addon-contributors-page',
  imports: [AdminCopyTextComponent, DecimalPipe, LocaleDatePipe, PageFrameComponent, SORT_TABLE],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <ee-page-frame
      title="Contributors"
      i18n-title="@@admin.addonContributors.title"
      i18n-eyebrow="@@admin.addonContributors.eyebrow"
      eyebrow="Admin"
      [loading]="loading()"
      titleId="addon-contributors-title"
    >
      <div class="grid gap-3">
        <table
          class="w-full text-left text-sm"
          aria-labelledby="addon-contributors-title"
          [appSortTable]="contributors()"
          [sortColumns]="columns"
          sortBy="lastUpload"
          #table="sortTable"
        >
          <thead class="bg-surface-container-highest">
            <tr>
              <th
                class="ee-label px-3 py-2"
                scope="col"
                appSortHeader="hash"
                i18n="@@admin.addonContributors.hash"
              >
                Contributor
              </th>
              <th
                class="ee-label px-3 py-2"
                scope="col"
                appSortHeader="owner"
                i18n="@@admin.addonContributors.owner"
              >
                Account
              </th>
              <th
                class="ee-label px-3 py-2 text-right"
                scope="col"
                appSortHeader="rows"
                i18n="@@admin.addonContributors.rows"
              >
                Rows
              </th>
              <th
                class="ee-label px-3 py-2"
                scope="col"
                appSortHeader="lastUpload"
                i18n="@@admin.addonContributors.lastUpload"
              >
                Last upload
              </th>
              <th class="px-3 py-2" scope="col">
                <span class="sr-only" i18n="@@admin.addonContributors.actions">Actions</span>
              </th>
            </tr>
          </thead>
          <tbody>
            @for (contributor of table.rows(); track contributor.id) {
              <tr class="border-t border-white/5">
                <td class="max-w-56 px-3 py-2">
                  <app-admin-copy-text [text]="contributor.hash" />
                </td>
                <td class="px-3 py-2" [title]="contributor.owner">
                  {{ accountName(contributor.owner) }}
                </td>
                <td class="ee-data px-3 py-2 text-right">{{ contributor.rows | number }}</td>
                <td class="ee-data px-3 py-2">
                  {{ contributor.lastUpload ? (contributor.lastUpload | eeDate: 'short') : '—' }}
                </td>
                <td class="px-3 py-2">
                  @if (contributor.blocked) {
                    <span class="text-error" i18n="@@admin.addonContributors.blocked">Blocked</span>
                  } @else {
                    <button
                      type="button"
                      class="min-h-11 rounded-md border border-white/10 px-3 font-semibold text-error focus:outline-none focus:ring-2 focus:ring-primary-container"
                      [attr.aria-label]="blockLabel(contributor)"
                      (click)="block(contributor)"
                      i18n="@@admin.addonContributors.block"
                    >
                      Block and remove
                    </button>
                  }
                </td>
              </tr>
            } @empty {
              <tr>
                <td
                  class="px-3 py-2 text-on-surface-variant"
                  colspan="5"
                  i18n="@@admin.addonContributors.empty"
                >
                  No contributors yet.
                </td>
              </tr>
            }
          </tbody>
        </table>
        <p class="text-xs text-on-surface-variant" i18n="@@admin.addonContributors.hint">
          The contributor id is a hash of the addon's collector id. Blocking removes every row and
          refuses their later contributions.
        </p>
      </div>
    </ee-page-frame>
  `,
})
export class AddonContributorsPage {
  private readonly api = inject(AddonDataApiService);
  private readonly adminApi = inject(AdminApiService);
  private readonly accounts = signal<ReadonlyMap<string, string>>(new Map());
  private readonly toast = inject(ToastService);
  protected readonly contributors = signal<readonly AddonContributor[]>([]);
  protected readonly loading = signal(true);
  protected readonly columns: SortColumns<AddonContributor> = {
    hash: (contributor) => contributor.hash,
    owner: (contributor) => this.accountName(contributor.owner),
    rows: (contributor) => contributor.rows,
    lastUpload: (contributor) =>
      contributor.lastUpload ? Date.parse(contributor.lastUpload) : null,
  };

  constructor() {
    void this.load();
  }

  /** The account's email or username from Cognito; its id when the user list is unavailable. */
  protected accountName(subject: string): string {
    return this.accounts().get(subject) ?? subject;
  }

  protected blockLabel(contributor: AddonContributor): string {
    return $localize`:@@admin.addonContributors.blockLabel:Block and remove contributor ${contributor.hash}:hash:`;
  }

  protected async block(contributor: AddonContributor): Promise<void> {
    const confirmed = window.confirm(
      $localize`:@@admin.addonContributors.blockConfirm:Block contributor ${contributor.hash}:hash: and remove everything it contributed?`,
    );
    if (!confirmed) return;
    try {
      await firstValueFrom(this.api.blockAddonContributor(contributor.id));
      this.toast.success($localize`:@@admin.addonContributors.blockedToast:Contributor blocked.`);
      await this.load();
    } catch {
      this.toast.error(
        $localize`:@@admin.addonContributors.blockError:The contributor could not be blocked. Try again.`,
      );
    }
  }

  private async load(): Promise<void> {
    void this.loadAccounts();
    try {
      this.contributors.set(await firstValueFrom(this.api.listAddonContributors()));
    } catch {
      this.toast.error(
        $localize`:@@admin.addonContributors.loadError:Contributors could not be loaded.`,
      );
    } finally {
      this.loading.set(false);
    }
  }

  private async loadAccounts(): Promise<void> {
    try {
      const users = await firstValueFrom(this.adminApi.listUsers());
      this.accounts.set(
        new Map(
          users.flatMap((user) =>
            user.sub ? [[user.sub, user.email ?? user.username ?? user.sub]] : [],
          ),
        ),
      );
    } catch {
      // Without the user list the page shows account ids.
    }
  }
}
