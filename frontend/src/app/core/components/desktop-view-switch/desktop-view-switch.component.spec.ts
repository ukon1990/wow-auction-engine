import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { expect, vi } from 'vitest';

import { DesktopViewService } from '@core/services/desktop-view.service';
import { DesktopViewSwitchComponent } from './desktop-view-switch.component';

function render({ enabled = true, view = 'app' as 'app' | 'website' } = {}) {
  const service = { view: signal(view), enabled: signal(enabled), open: vi.fn() };
  TestBed.configureTestingModule({
    imports: [DesktopViewSwitchComponent],
    providers: [{ provide: DesktopViewService, useValue: service }],
  });
  const fixture = TestBed.createComponent(DesktopViewSwitchComponent);
  fixture.detectChanges();
  const buttons = [...fixture.nativeElement.querySelectorAll('button')] as HTMLButtonElement[];
  return { service, buttons };
}

describe('DesktopViewSwitchComponent', () => {
  it('marks the current view as pressed and opens the other one', () => {
    const { service, buttons } = render();

    expect(buttons.map((button) => button.textContent?.trim())).toEqual(['App', 'Website']);
    expect(buttons[0].getAttribute('aria-pressed')).toBe('true');
    expect(buttons[1].getAttribute('aria-pressed')).toBe('false');

    buttons[1].click();

    expect(service.open).toHaveBeenCalledWith('website');
  });

  it('is disabled while signed out', () => {
    const { service, buttons } = render({ enabled: false });

    expect(buttons.every((button) => button.disabled)).toBe(true);
    buttons[1].click();
    expect(service.open).not.toHaveBeenCalled();
  });
});
