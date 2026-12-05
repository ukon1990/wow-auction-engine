import { TestBed } from '@angular/core/testing';
import { HttpErrorResponse } from '@angular/common/http';
import { of, throwError } from 'rxjs';

import {
  AdminItemApiService,
  AdminItemDiscovery,
  AdminItemDiscoveryProgress,
} from '@api/generated';
import { AdminItemDiscoveryPanelComponent } from './admin-item-discovery-panel.component';

const discovery: AdminItemDiscovery = {
  gameVersion: 'forever',
  candidates: 120,
  existing: 100,
  missing: 20,
  sources: [{ source: 'contributed', items: 30 }],
  pendingFailures: 1,
  disabledFailures: 2,
  failures: [
    {
      itemId: 9101,
      failureCount: 10,
      lastErrorStatus: '404',
      lastFailedAt: '2026-12-04T10:00:00Z',
      disabled: true,
    },
  ],
};

const running: AdminItemDiscoveryProgress = {
  current: {
    trigger: 'scheduled',
    queuedAt: '2026-12-04T10:00:00Z',
    startedAt: '2026-12-04T10:00:01Z',
    versions: [
      { gameVersion: 'retail', phase: 'done', total: 0, fetched: 0, failed: 0 },
      { gameVersion: 'forever', phase: 'downloading', total: 1200, fetched: 340, failed: 12 },
    ],
  },
};

function setup(progress: AdminItemDiscoveryProgress = running) {
  const api = {
    getAdminItemDiscovery: vi.fn(() => of(discovery)),
    getAdminItemDiscoveryProgress: vi.fn(() => of(progress)),
    runAdminItemDiscovery: vi.fn(() => of(running)),
    retryAdminItemFetchFailures: vi.fn(() => of(undefined)),
  };
  TestBed.configureTestingModule({
    imports: [AdminItemDiscoveryPanelComponent],
    providers: [{ provide: AdminItemApiService, useValue: api }],
  });
  const fixture = TestBed.createComponent(AdminItemDiscoveryPanelComponent);
  fixture.componentRef.setInput('gameVersion', 'forever');
  return { api, fixture, element: fixture.nativeElement as HTMLElement };
}

function button(element: HTMLElement, text: string): HTMLButtonElement {
  return [...element.querySelectorAll('button')].find((candidate) =>
    candidate.textContent?.includes(text),
  )!;
}

describe('AdminItemDiscoveryPanelComponent', () => {
  it('shows the progress of a run someone else started, the sources and the failures', async () => {
    const { api, fixture, element } = setup();
    await fixture.whenStable();

    expect(api.getAdminItemDiscovery).toHaveBeenCalledWith('forever');
    expect(element.textContent).toContain('Discovery running (scheduled)');
    expect(element.textContent).toMatch(/Forever: downloading 340 \/ 1.200 downloaded, 12 failed/);
    expect(element.textContent).toContain('Addon contributions');
    expect(element.textContent).toContain('9101');
    expect(button(element, 'Run discovery now').disabled).toBe(true);
  });

  it('runs discovery for the selected version and retries given-up items', async () => {
    const { api, fixture, element } = setup({});
    await fixture.whenStable();

    button(element, 'Run discovery now').click();
    await fixture.whenStable();
    expect(api.runAdminItemDiscovery).toHaveBeenCalled();

    button(element, 'Retry all 2 given up').click();
    await fixture.whenStable();
    expect(api.retryAdminItemFetchFailures).toHaveBeenCalledWith({ itemIds: undefined }, 'forever');

    element.querySelector<HTMLButtonElement>('[aria-label="Retry item 9101"]')!.click();
    await fixture.whenStable();
    expect(api.retryAdminItemFetchFailures).toHaveBeenLastCalledWith(
      { itemIds: [9101] },
      'forever',
    );
  });

  it('says so when a run is already queued or running', async () => {
    const { api, fixture, element } = setup({});
    api.runAdminItemDiscovery.mockReturnValue(
      throwError(() => new HttpErrorResponse({ status: 409 })),
    );
    await fixture.whenStable();

    button(element, 'Run discovery now').click();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(element.textContent).toContain('already queued or running');
  });
});
