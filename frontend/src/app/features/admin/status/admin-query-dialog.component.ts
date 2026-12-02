import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { AdminSqlExecuteRequest, AdminSqlResult } from '@api/generated';
import { CopyButtonComponent } from '@ui';
import {
  AdminSqlService,
  DEFAULT_ADMIN_SQL_ROW_LIMIT,
  readAdminSqlError,
} from './admin-sql.service';
import { AdminSqlCodeEditorComponent } from './admin-sql-code-editor.component';
import { AdminSqlResultComponent } from './admin-sql-result.component';
import { isExplainableAdminSql, validateAdminSql } from './admin-sql-validation';

const standaloneModel = { standalone: true };

/** SQL shown in the dialog. Masked SQL has its literals replaced by `?` and cannot be explained as is. */
export interface AdminSqlDetail {
  readonly sql: string;
  readonly subtitle: string;
  readonly masked?: boolean;
}

@Component({
  selector: 'app-admin-query-dialog',
  imports: [AdminSqlCodeEditorComponent, CopyButtonComponent, FormsModule, AdminSqlResultComponent],
  template: `
    @if (query(); as query) {
      <div
        class="fixed inset-0 z-50 grid place-items-center bg-black/70 p-4"
        role="dialog"
        aria-modal="true"
        aria-labelledby="query-sql-dialog-title"
        (click)="closed.emit()"
      >
        <section
          class="ee-glass grid max-h-[85vh] w-full max-w-5xl grid-rows-[auto_1fr] overflow-hidden rounded-lg"
          (click)="$event.stopPropagation()"
        >
          <header
            class="flex items-center justify-between gap-3 border-b border-white/10 p-inner-padding"
          >
            <div>
              <h2
                id="query-sql-dialog-title"
                class="font-cinzel text-xl font-bold text-primary-container"
              >
                SQL query
              </h2>
              <p class="ee-data text-outline">{{ query.subtitle }}</p>
            </div>
            <button
              type="button"
              class="h-10 rounded-md border border-white/10 px-4 font-semibold text-on-surface transition hover:bg-white/5 focus:outline-none focus:ring-2 focus:ring-primary-container"
              (click)="closed.emit()"
            >
              Close
            </button>
          </header>

          <div class="min-h-0 overflow-y-auto p-inner-padding">
            <div class="grid gap-4">
              <div class="grid gap-2">
                <div class="flex flex-wrap items-center justify-between gap-3">
                  <p class="ee-label text-outline">Query</p>
                  <ee-copy-button [text]="query.sql" label="Copy" ariaLabel="Copy SQL" />
                </div>
                <app-admin-sql-code-editor
                  [value]="query.sql"
                  [readOnly]="true"
                  minHeight="6rem"
                  maxHeight="32vh"
                />
              </div>

              <div class="flex flex-wrap items-center justify-between gap-3">
                <label class="ee-label flex items-center gap-2 text-on-surface">
                  <input
                    type="checkbox"
                    class="h-4 w-4 rounded border-white/20 bg-surface-container text-primary accent-primary"
                    [ngModel]="limitRows()"
                    [ngModelOptions]="standaloneModel"
                    (ngModelChange)="limitRows.set($event)"
                  />
                  Limit results to {{ rowLimit }}
                </label>

                <div class="flex flex-wrap gap-3">
                  <button
                    type="button"
                    class="h-10 rounded-md border border-white/10 px-4 font-semibold text-on-surface transition hover:bg-white/5 focus:outline-none focus:ring-2 focus:ring-primary-container disabled:cursor-not-allowed disabled:opacity-60"
                    [disabled]="!canExplain(query) || loading()"
                    (click)="execute(query.sql, modeEnum.Explain)"
                  >
                    Explain
                  </button>
                  <button
                    type="button"
                    class="h-10 rounded-md border border-tertiary-container/50 px-4 font-semibold text-tertiary-container transition hover:bg-tertiary-container/10 focus:outline-none focus:ring-2 focus:ring-tertiary-container disabled:cursor-not-allowed disabled:opacity-60"
                    [disabled]="!canExplain(query) || loading()"
                    (click)="execute(query.sql, modeEnum.Analyze)"
                  >
                    Analyze
                  </button>
                </div>
              </div>

              @if (query.masked) {
                <p
                  class="rounded-md border border-white/10 bg-surface-container px-3 py-2 text-sm text-on-surface-variant"
                >
                  Values are recorded as ?, so this statement cannot be explained as is. Copy it
                  into the SQL editor and fill in the values.
                </p>
              } @else if (!canExplain(query)) {
                <p
                  class="rounded-md border border-white/10 bg-surface-container px-3 py-2 text-sm text-on-surface-variant"
                >
                  Only SELECT or WITH queries can be explained or analyzed.
                </p>
              }

              @if (error()) {
                <p
                  class="rounded-md border border-error/30 bg-error/10 px-3 py-2 text-sm text-error"
                  role="alert"
                >
                  {{ error() }}
                </p>
              }

              <app-admin-sql-result [result]="result()" [submittedSql]="submittedSql()" />
            </div>
          </div>
        </section>
      </div>
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AdminQueryDialogComponent {
  readonly query = input<AdminSqlDetail | null>(null);
  readonly closed = output<void>();

  protected readonly standaloneModel = standaloneModel;
  protected readonly modeEnum = AdminSqlExecuteRequest.ModeEnum;
  protected readonly rowLimit = DEFAULT_ADMIN_SQL_ROW_LIMIT;
  protected readonly limitRows = signal(true);
  protected readonly loading = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly result = signal<AdminSqlResult | null>(null);
  protected readonly submittedSql = signal('');

  private readonly service = inject(AdminSqlService);
  private readonly destroyRef = inject(DestroyRef);

  protected canExplain(query: AdminSqlDetail): boolean {
    return !query.masked && isExplainableAdminSql(query.sql);
  }

  protected execute(sql: string | null | undefined, mode: AdminSqlExecuteRequest.ModeEnum): void {
    const statement = sql?.trim() ?? '';
    const validationError = validateAdminSql(statement, mode);
    if (validationError) {
      this.error.set(validationError);
      return;
    }
    if (
      mode === AdminSqlExecuteRequest.ModeEnum.Analyze &&
      !confirm('Analyze may execute the query. Continue?')
    ) {
      return;
    }

    this.loading.set(true);
    this.error.set(null);
    this.submittedSql.set(statement);
    this.service
      .execute({
        sql: statement,
        mode,
        limitRows: this.limitRows(),
        rowLimit: DEFAULT_ADMIN_SQL_ROW_LIMIT,
      })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (result) => {
          this.result.set(result);
          this.loading.set(false);
        },
        error: (error: unknown) => {
          this.error.set(readAdminSqlError(error));
          this.loading.set(false);
        },
      });
  }
}
