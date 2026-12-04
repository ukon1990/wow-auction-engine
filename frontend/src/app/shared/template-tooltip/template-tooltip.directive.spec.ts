import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { TemplateTooltipDirective } from './template-tooltip.directive';

@Component({
  imports: [TemplateTooltipDirective],
  template: `
    <button
      type="button"
      [appTemplateTooltip]="tip"
      [appTemplateTooltipContext]="{ $implicit: 'Mystic' }"
    >
      Row
    </button>
    <ng-template #tip let-name
      ><span class="tip">About {{ name }}</span></ng-template
    >
  `,
})
class HostComponent {}

/** A mouse that hovers, or a touch screen that only taps. */
function pointer(hover: boolean) {
  vi.stubGlobal('matchMedia', (query: string) => ({
    matches: hover && query === '(hover: hover)',
  }));
}

async function render() {
  pointer(true);
  vi.useFakeTimers();
  const fixture = TestBed.createComponent(HostComponent);
  fixture.detectChanges();
  const button = (fixture.nativeElement as HTMLElement).querySelector('button')!;
  // jsdom never matches :focus-visible; keyboard focus does in browsers.
  vi.spyOn(button, 'matches').mockImplementation((selector) => selector === ':focus-visible');
  const settle = async () => {
    await vi.advanceTimersByTimeAsync(300);
    fixture.detectChanges();
    TestBed.tick();
  };
  const tooltip = () => document.querySelector('[role="tooltip"]');
  return { fixture, button, settle, tooltip };
}

describe('TemplateTooltipDirective', () => {
  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it('stays closed on a tap, which fires mouseenter and focus but never mouseleave', async () => {
    const { button, settle, tooltip } = await render();
    pointer(false);
    vi.mocked(button.matches).mockReturnValue(false);

    button.dispatchEvent(new MouseEvent('mouseenter'));
    button.dispatchEvent(new FocusEvent('focusin'));
    await settle();

    expect(tooltip()).toBeNull();
  });

  it('shows the template a moment after hover, describes the host by it and hides on leave', async () => {
    const { button, settle, tooltip } = await render();

    button.dispatchEvent(new MouseEvent('mouseenter'));
    expect(tooltip()).toBeNull();
    await settle();

    expect(tooltip()?.textContent).toContain('About Mystic');
    expect(button.getAttribute('aria-describedby')).toBe(tooltip()?.id);

    button.dispatchEvent(new MouseEvent('mouseleave'));
    await settle();
    expect(tooltip()).toBeNull();
    expect(button.hasAttribute('aria-describedby')).toBe(false);
  });

  it('opens on keyboard focus and closes with Escape', async () => {
    const { button, settle, tooltip } = await render();

    button.dispatchEvent(new FocusEvent('focusin'));
    await settle();
    expect(tooltip()?.textContent).toContain('About Mystic');

    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    await settle();
    expect(tooltip()).toBeNull();
  });

  it('does not open when the pointer leaves before the delay', async () => {
    const { button, settle, tooltip } = await render();

    button.dispatchEvent(new MouseEvent('mouseenter'));
    button.dispatchEvent(new MouseEvent('mouseleave'));
    await settle();

    expect(tooltip()).toBeNull();
  });
});
