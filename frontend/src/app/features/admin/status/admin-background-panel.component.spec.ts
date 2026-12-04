import { TestBed } from '@angular/core/testing';
import { of } from 'rxjs';

import { AdminBackgroundApiService, AdminMediaFailurePage } from '@api/generated';
import { ConfirmDialogService } from '@core/services/confirm-dialog.service';
import { AdminBackgroundPanelComponent } from './admin-background-panel.component';

const failures: AdminMediaFailurePage = {
  counts: [{ kind: 'NPC_PORTRAIT', total: 2, disabled: 1, coolingDown: 1 }],
  rows: [
    {
      kind: 'NPC_PORTRAIT',
      entityId: 448,
      gameVersion: 'retail',
      failureCount: 10,
      lastFailedAt: '2026-12-04T10:00:00Z',
      disabled: true,
      lastErrorStatus: '404',
    },
  ],
  total: 1,
  page: 0,
  size: 25,
};

function setup(confirmed = true) {
  const api = {
    getAdminMapBuilds: vi.fn(() =>
      of({
        builds: [
          {
            key: 'maps/retail/1-v2/84',
            done: 50,
            total: 200,
            kept: 0,
            startedAt: '2026-12-04T10:00:00Z',
          },
        ],
        failures: [],
        withoutPicture: 0,
      }),
    ),
    requestAdminMapBuilds: vi.fn(() => of({ queued: 2, skipped: 0 })),
    getAdminMediaFailures: vi.fn(() => of(failures)),
    retryAdminMediaFailures: vi.fn(() => of({ cleared: 1, backfillStarted: true })),
    getAdminStorage: vi.fn(() =>
      of({
        scanning: false,
        listRequests: 3,
        scannedAt: '2026-12-04T10:00:00Z',
        buckets: [
          {
            name: 'wah-data-eu',
            region: 'eu-west-1',
            objects: 2000,
            bytes: 2 * 1024 ** 3,
            prefixes: [{ prefix: 'maps/retail/', objects: 2000, bytes: 2 * 1024 ** 3 }],
          },
        ],
      }),
    ),
    scanAdminStorage: vi.fn(),
  };
  const confirm = vi.fn(async () => confirmed);
  TestBed.configureTestingModule({
    imports: [AdminBackgroundPanelComponent],
    providers: [
      { provide: AdminBackgroundApiService, useValue: api },
      { provide: ConfirmDialogService, useValue: { confirm } },
    ],
  });
  const fixture = TestBed.createComponent(AdminBackgroundPanelComponent);
  return { api, confirm, fixture, element: fixture.nativeElement as HTMLElement };
}

function button(element: HTMLElement, text: string): HTMLButtonElement {
  return [...element.querySelectorAll('button')].find((candidate) =>
    candidate.textContent?.includes(text),
  )!;
}

describe('AdminBackgroundPanelComponent', () => {
  it('shows builds, failed fetches and storage with its monthly cost', async () => {
    const { fixture, element } = setup();
    await fixture.whenStable();

    expect(element.textContent).toContain('maps/retail/1-v2/84');
    expect(element.textContent).toContain('448');
    expect(element.textContent).toContain('$0.05/month');
  });

  it('rebuilds only after confirmation', async () => {
    const { api, confirm, fixture, element } = setup(false);
    await fixture.whenStable();

    button(element, 'Full rebuild').click();
    await fixture.whenStable();
    expect(confirm).toHaveBeenCalled();
    expect(api.requestAdminMapBuilds).not.toHaveBeenCalled();

    button(element, 'Continue missing').click();
    await fixture.whenStable();
    expect(api.requestAdminMapBuilds).toHaveBeenCalledWith({
      gameVersion: 'retail',
      uiMapIds: [],
      rebuild: false,
    });
  });

  it('retries the selected fetch, and runs the backfill without clearing anything else', async () => {
    const { api, fixture, element } = setup();
    await fixture.whenStable();

    button(element, 'Run backfill now').click();
    await fixture.whenStable();
    expect(api.retryAdminMediaFailures).toHaveBeenLastCalledWith(
      expect.objectContaining({ entities: [], runNow: true }),
    );

    element.querySelector<HTMLInputElement>('tbody input[type=checkbox]')!.click();
    fixture.detectChanges();
    button(element, 'Retry selected').click();
    await fixture.whenStable();
    expect(api.retryAdminMediaFailures).toHaveBeenLastCalledWith(
      expect.objectContaining({
        entities: [{ kind: 'NPC_PORTRAIT', entityId: 448, gameVersion: 'retail' }],
        runNow: false,
      }),
    );
  });
});
