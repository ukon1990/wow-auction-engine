import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { of } from 'rxjs';

import { BlizzardRegionStatus, HealthApiService, Realm } from '@api/generated';
import { RealmSelectionService } from '@core/services/realm-selection.service';
import { BlizzardStatusBannerComponent } from './blizzard-status-banner.component';

function setup(statuses: BlizzardRegionStatus[], region: Realm.RegionEnum | null = 'eu') {
  TestBed.configureTestingModule({
    imports: [BlizzardStatusBannerComponent],
    providers: [
      { provide: HealthApiService, useValue: { getBlizzardStatus: () => of(statuses) } },
      {
        provide: RealmSelectionService,
        useValue: { selected: signal(region ? ({ region } as Realm) : null) },
      },
    ],
  });
  const fixture = TestBed.createComponent(BlizzardStatusBannerComponent);
  fixture.detectChanges();
  return { fixture, element: fixture.nativeElement as HTMLElement };
}

describe('BlizzardStatusBannerComponent', () => {
  it('warns when the selected region is down and can be dismissed', () => {
    const { fixture, element } = setup([
      { region: 'eu', area: 'auctions', status: 'DOWN', calls: 3, failures: 3 },
    ]);

    expect(element.textContent).toContain("Blizzard's auction house data for EU is not coming");
    element.querySelector('button')!.click();
    fixture.detectChanges();
    expect(element.textContent?.trim()).toBe('');
  });

  it('stays hidden when the selected region is fine or another region is down', () => {
    const { element } = setup([
      { region: 'eu', area: 'auctions', status: 'OK', calls: 3, failures: 0 },
      { region: 'us', area: 'auctions', status: 'DOWN', calls: 3, failures: 3 },
    ]);

    expect(element.textContent?.trim()).toBe('');
  });
});
