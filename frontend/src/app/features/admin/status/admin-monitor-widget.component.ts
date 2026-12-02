import { isPlatformBrowser } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  inject,
  Injectable,
  PLATFORM_ID,
  signal,
} from '@angular/core';
import { RouterLink } from '@angular/router';
import { catchError, defer, EMPTY, repeat, Subscription, tap, timer } from 'rxjs';
import { AdminApiService, AdminPerformanceSummary } from '@api/generated';
import { UserRole } from '@api/auth/auth.model';
import { AuthService } from '@core/services/auth.service';

const STORAGE_KEY = 'wae.admin.monitor-widget';
const HISTORY_POINTS = 40;
const WIDTH = 160;
const HEIGHT = 32;

/** Whether this browser shows the floating admin mini monitor; kept in localStorage. */
@Injectable({ providedIn: 'root' })
export class AdminMonitorWidgetState {
  private readonly browser = isPlatformBrowser(inject(PLATFORM_ID));
  readonly enabled = signal(this.browser && localStorage.getItem(STORAGE_KEY) === 'on');

  set(enabled: boolean): void {
    this.enabled.set(enabled);
    if (!this.browser) return;
    if (enabled) localStorage.setItem(STORAGE_KEY, 'on');
    else localStorage.removeItem(STORAGE_KEY);
  }
}

/** Small heap/CPU monitor in the corner of every page, for admins who switched it on. */
@Component({
  selector: 'app-admin-monitor-widget',
  imports: [RouterLink],
  template: `
    @if (visible()) {
      <aside
        class="ee-glass fixed bottom-4 right-4 z-[150] w-56 rounded-lg p-3 text-xs text-on-surface shadow-lg"
        aria-label="Server monitor"
      >
        <div class="mb-1 flex items-center justify-between gap-2">
          <a routerLink="/admin/status" class="ee-label text-primary-container hover:underline"
            >Server</a
          >
          <button
            type="button"
            class="rounded px-1 text-outline hover:text-on-surface focus:outline-none focus:ring-2 focus:ring-primary-container"
            aria-label="Hide server monitor"
            (click)="state.set(false)"
          >
            ✕
          </button>
        </div>
        @if (summary()?.latest; as latest) {
          <p class="ee-data">
            Heap {{ latest.heapUsedMb }} / {{ latest.heapMaxMb }} MB · CPU
            {{
              latest.processCpuPercent === null || latest.processCpuPercent === undefined
                ? '-'
                : latest.processCpuPercent.toFixed(0) + '%'
            }}
          </p>
          <p class="ee-data text-outline">
            p95 {{ latest.requestP95Ms }} ms · pool {{ latest.poolActive }}/{{ latest.poolMax }}
          </p>
          <svg
            role="img"
            aria-label="Heap use over the last minutes"
            class="mt-1 h-8 w-full"
            [attr.viewBox]="'0 0 ' + width + ' ' + height"
            preserveAspectRatio="none"
          >
            <polyline
              [attr.points]="points()"
              fill="none"
              stroke-width="2"
              vector-effect="non-scaling-stroke"
              [attr.stroke]="warn() ? 'var(--color-error)' : 'var(--color-primary)'"
            />
          </svg>
          @if (warn()) {
            <p class="mt-1 text-error">{{ summary()!.warnings.length }} warning(s)</p>
          }
        } @else {
          <p class="ee-data text-outline">Waiting for the first sample…</p>
        }
      </aside>
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AdminMonitorWidgetComponent {
  protected readonly state = inject(AdminMonitorWidgetState);
  private readonly auth = inject(AuthService);
  private readonly api = inject(AdminApiService);
  protected readonly width = WIDTH;
  protected readonly height = HEIGHT;

  protected readonly visible = computed(
    () => this.state.enabled() && (this.auth.user()?.roles.includes(UserRole.Admin) ?? false),
  );
  protected readonly summary = signal<AdminPerformanceSummary | null>(null);
  private readonly heap = signal<readonly number[]>([]);
  protected readonly warn = computed(() => (this.summary()?.warnings.length ?? 0) > 0);
  protected readonly points = computed(() => {
    const values = this.heap();
    const step = values.length > 1 ? WIDTH / (values.length - 1) : WIDTH;
    return values
      .map((value, index) => `${index * step},${HEIGHT - (value / 100) * (HEIGHT - 2) - 1}`)
      .join(' ');
  });

  constructor() {
    let subscription: Subscription | null = null;
    effect(() => {
      subscription?.unsubscribe();
      subscription = this.visible()
        ? defer(() => this.api.getAdminPerformanceSummary())
            .pipe(
              tap((summary) => this.record(summary)),
              catchError(() => EMPTY),
              repeat({ delay: () => timer(this.summary()?.thresholds.sampleIntervalMs ?? 5_000) }),
            )
            .subscribe()
        : null;
    });
    inject(DestroyRef).onDestroy(() => subscription?.unsubscribe());
  }

  private record(summary: AdminPerformanceSummary): void {
    this.summary.set(summary);
    const latest = summary.latest;
    if (!latest || latest.heapMaxMb <= 0) return;
    this.heap.update((values) =>
      [...values, (latest.heapUsedMb * 100) / latest.heapMaxMb].slice(-HISTORY_POINTS),
    );
  }
}
