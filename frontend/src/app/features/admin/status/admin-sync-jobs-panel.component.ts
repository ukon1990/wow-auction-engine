import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { ColumnDef, createColumnHelper } from '@tanstack/angular-table';
import { firstValueFrom } from 'rxjs';
import { AdminBackgroundApiService, AdminSyncJobRun, BlizzardRegionStatus } from '@api/generated';
import { formatNumber } from './admin-status-charts';
import { AdminPagedTableComponent } from './admin-paged-table.component';
import { dateTime, left, right, truncated } from './admin-status-table.columns';

type JobRow = AdminSyncJobRun & { durationSeconds: number | null };

function duration(seconds: number | null, status: AdminSyncJobRun.StatusEnum): string {
  if (seconds === null) return status === 'RUNNING' ? 'Running' : '-';
  return seconds < 120 ? `${seconds} s` : `${Math.round(seconds / 60)} min`;
}

const jobs = createColumnHelper<JobRow>();
const jobColumns = [
  jobs.accessor('jobName', { header: 'Job', meta: left() }),
  jobs.accessor('startedAt', {
    header: 'Started',
    meta: left('minmax(11rem, 1fr)'),
    cell: (cell) => dateTime(cell.getValue()),
  }),
  jobs.accessor('durationSeconds', {
    header: 'Duration',
    meta: right(),
    cell: (cell) => duration(cell.getValue(), cell.row.original.status),
  }),
  jobs.accessor('status', { header: 'Status', meta: left('minmax(7rem, 0.7fr)') }),
  jobs.accessor('changes', {
    header: 'Changes',
    meta: right(),
    cell: (cell) => (cell.getValue() == null ? '-' : formatNumber(cell.getValue()!)),
  }),
  jobs.accessor('error', { header: 'Error', meta: left(), cell: truncated }),
] as ColumnDef<JobRow, unknown>[];

const api = createColumnHelper<BlizzardRegionStatus>();
const apiColumns = [
  api.accessor('region', {
    header: 'Region',
    meta: left('minmax(5rem, 0.5fr)'),
    cell: (cell) => cell.getValue().toUpperCase(),
  }),
  api.accessor('area', { header: 'API area', meta: left('minmax(10rem, 1fr)') }),
  api.accessor('status', { header: 'Status', meta: left('minmax(7rem, 0.7fr)') }),
  api.accessor('calls', {
    header: 'Calls (10 min)',
    meta: right(),
    cell: (cell) => formatNumber(cell.getValue()),
  }),
  api.accessor('failures', {
    header: 'Failed',
    meta: right(),
    cell: (cell) => formatNumber(cell.getValue()),
  }),
  api.accessor('lastSuccessAt', {
    header: 'Last success',
    meta: left('minmax(11rem, 1fr)'),
    cell: (cell) => dateTime(cell.getValue()),
  }),
] as ColumnDef<BlizzardRegionStatus, unknown>[];

/** Background job runs (latest per job, or one job's history) and the Blizzard API status per region and area. */
@Component({
  selector: 'app-admin-sync-jobs-panel',
  imports: [AdminPagedTableComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'grid gap-6' },
  template: `
    <section
      class="ee-glass grid gap-4 rounded-lg p-inner-padding"
      aria-labelledby="admin-bg-jobs-title"
    >
      <header class="flex flex-wrap items-end justify-between gap-3">
        <div>
          <h2 id="admin-bg-jobs-title" class="font-cinzel text-xl font-bold text-primary-container">
            Sync jobs
          </h2>
          <p class="text-sm text-outline">
            @if (job()) {
              Latest 50 runs of {{ job() }}. Run now starts it on this backend even when its startup
              run was skipped (ran recently, or backing off for 15 minutes after a failed or
              interrupted run).
            } @else {
              Latest run of every background job. Click a job for its history. After a restart, jobs
              that ran recently are not started again.
            }
          </p>
        </div>
        @if (job(); as name) {
          <div class="flex flex-wrap gap-2">
            <button
              type="button"
              class="h-10 rounded-md border border-white/10 px-4 font-semibold text-on-surface hover:bg-white/5"
              (click)="show(null)"
            >
              All jobs
            </button>
            <button
              type="button"
              class="h-10 rounded-md border border-primary/40 px-4 font-semibold text-primary hover:bg-primary/10"
              (click)="runNow(name)"
            >
              Run now
            </button>
          </div>
        }
      </header>
      @if (error()) {
        <p class="text-sm text-error" role="alert">{{ error() }}</p>
      }
      @if (message()) {
        <p class="text-sm text-on-surface" role="status">{{ message() }}</p>
      }
      <app-admin-paged-table
        label="Job runs"
        emptyMessage="No runs recorded yet."
        [columns]="jobColumns"
        [data]="runs()"
        [loading]="loading()"
        [clickableRows]="!job()"
        (rowClick)="show($event.jobName)"
      />
    </section>

    <section
      class="ee-glass grid gap-4 rounded-lg p-inner-padding"
      aria-labelledby="admin-bg-blizzard-title"
    >
      <div>
        <h2
          id="admin-bg-blizzard-title"
          class="font-cinzel text-xl font-bold text-primary-container"
        >
          Blizzard API
        </h2>
        <p class="text-sm text-outline">
          Calls in the last 10 minutes per region and API area. Down: none succeeded; degraded: more
          than a fifth failed. 404s for unknown items do not count as failures. Players only see a
          notice for the auctions area.
        </p>
      </div>
      <app-admin-paged-table
        label="Blizzard API areas"
        emptyMessage="No Blizzard calls in the last day."
        [columns]="apiColumns"
        [data]="blizzard()"
      />
    </section>
  `,
})
export class AdminSyncJobsPanelComponent {
  private readonly api = inject(AdminBackgroundApiService);

  protected readonly jobColumns = jobColumns;
  protected readonly apiColumns = apiColumns;
  protected readonly job = signal<string | null>(null);
  protected readonly loading = signal(true);
  private readonly jobRuns = signal<AdminSyncJobRun[]>([]);
  protected readonly runs = computed<JobRow[]>(() =>
    this.jobRuns().map((run) => ({
      ...run,
      durationSeconds: run.finishedAt
        ? Math.round((Date.parse(run.finishedAt) - Date.parse(run.startedAt)) / 1000)
        : null,
    })),
  );
  protected readonly blizzard = signal<BlizzardRegionStatus[]>([]);
  protected readonly error = signal('');
  protected readonly message = signal('');

  constructor() {
    void this.show(null);
    firstValueFrom(this.api.getAdminBlizzardApiStatus()).then(
      (status) => this.blizzard.set(status),
      () => this.blizzard.set([]),
    );
  }

  protected async runNow(job: string): Promise<void> {
    try {
      const { started } = await firstValueFrom(this.api.runAdminSyncJob(job));
      await this.show(job);
      this.message.set(
        started
          ? `Started ${job}.`
          : `${job} is already queued or running; it runs once more after.`,
      );
    } catch {
      this.error.set(`Could not start ${job}; this backend may not have that job.`);
    }
  }

  protected async show(job: string | null): Promise<void> {
    this.job.set(job);
    this.message.set('');
    this.loading.set(true);
    try {
      this.jobRuns.set(await firstValueFrom(this.api.getAdminSyncJobs(job ?? undefined)));
      this.error.set('');
    } catch {
      this.error.set('Could not load the job runs.');
    } finally {
      this.loading.set(false);
    }
  }
}
