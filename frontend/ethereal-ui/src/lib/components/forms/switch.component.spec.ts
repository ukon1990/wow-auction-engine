import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { SwitchComponent } from './switch.component';

@Component({
  imports: [SwitchComponent],
  template: `<ee-switch
    switchId="auto"
    label="Upload after each session"
    description="Sends your files."
    disabledReason="Sign in first."
    [checked]="on()"
    [disabled]="disabled()"
    (checkedChange)="on.set($event)"
  />`,
})
class HostComponent {
  readonly on = signal(false);
  readonly disabled = signal(false);
}

async function setup() {
  const fixture = TestBed.createComponent(HostComponent);
  await fixture.whenStable();
  const element = fixture.nativeElement as HTMLElement;
  const button = element.querySelector<HTMLButtonElement>('[role="switch"]')!;
  return { fixture, element, button };
}

describe('SwitchComponent', () => {
  it('is named by its label and described by its description', async () => {
    const { element, button } = await setup();

    const labelId = button.getAttribute('aria-labelledby')!;
    expect(element.querySelector(`#${labelId}`)?.textContent).toContain(
      'Upload after each session',
    );
    expect(button.getAttribute('aria-describedby')).toBe('auto-description');
    expect(button.getAttribute('aria-checked')).toBe('false');
  });

  it('toggles on click', async () => {
    const { fixture, button } = await setup();

    button.click();
    await fixture.whenStable();

    expect(fixture.componentInstance.on()).toBe(true);
    expect(button.getAttribute('aria-checked')).toBe('true');
  });

  it('reads as off when disabled and shows why', async () => {
    const { fixture, element, button } = await setup();
    fixture.componentInstance.on.set(true);
    fixture.componentInstance.disabled.set(true);
    await fixture.whenStable();

    expect(button.disabled).toBe(true);
    expect(button.getAttribute('aria-checked')).toBe('false');
    expect(button.getAttribute('aria-describedby')).toContain('auto-reason');
    expect(element.textContent).toContain('Sign in first.');
  });
});
