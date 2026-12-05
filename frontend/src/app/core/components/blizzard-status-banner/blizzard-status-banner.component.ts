import { DatePipe, isPlatformBrowser } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  PLATFORM_ID,
  computed,
  inject,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { catchError, interval, of, startWith, switchMap } from 'rxjs';
import { BlizzardRegionStatus, HealthApiService } from '@api/generated';
import { RealmSelectionService } from '@core/services/realm-selection.service';

const POLL_MS = 5 * 60_000;

/** Dismissible notice when Blizzard's auction house endpoints for the selected realm's region fail (stale prices). */
@Component({
  selector: 'app-blizzard-status-banner',
  imports: [DatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (problem(); as status) {
      <p
        role="status"
        class="flex items-center justify-center gap-3 bg-surface-container-high px-4 py-2 text-center text-sm text-on-surface"
      >
        <span>
          @if (status.status === 'DOWN') {
            <ng-container i18n="@@blizzardStatus.down"
              >Blizzard's auction house data for {{ status.region.toUpperCase() }} is not coming
              through, so prices may be stale.</ng-container
            >
          } @else {
            <ng-container i18n="@@blizzardStatus.degraded"
              >Blizzard's auction house data for {{ status.region.toUpperCase() }} often fails to
              load, so prices may update late.</ng-container
            >
          }
          @if (status.lastSuccessAt) {
            <ng-container i18n="@@blizzardStatus.lastSuccess"
              >Last successful update {{ status.lastSuccessAt | date: 'shortTime' }}.</ng-container
            >
          }
        </span>
        <button
          type="button"
          class="rounded px-2 text-primary hover:underline"
          i18n="@@blizzardStatus.dismiss"
          (click)="dismissed.set(status.region + ':' + status.status)"
        >
          Dismiss
        </button>
      </p>
    }
  `,
})
export class BlizzardStatusBannerComponent {
  private readonly realm = inject(RealmSelectionService).selected;
  private readonly statuses = signal<BlizzardRegionStatus[]>([]);
  /** The `region:status` the player dismissed; a new outage or another region shows again. */
  protected readonly dismissed = signal('');
  protected readonly problem = computed(() => {
    const region = this.realm()?.region;
    const problem = this.statuses().find(
      (entry) => entry.region === region && entry.status !== 'OK',
    );
    return problem && `${problem.region}:${problem.status}` !== this.dismissed() ? problem : null;
  });

  constructor() {
    if (!isPlatformBrowser(inject(PLATFORM_ID))) return;
    const api = inject(HealthApiService);
    interval(POLL_MS)
      .pipe(
        startWith(0),
        switchMap(() => api.getBlizzardStatus().pipe(catchError(() => of([])))),
        takeUntilDestroyed(),
      )
      .subscribe((statuses) => this.statuses.set(statuses));
  }
}
