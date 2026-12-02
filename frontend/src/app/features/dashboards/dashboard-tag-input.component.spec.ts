import { TestBed } from '@angular/core/testing';
import { vi } from 'vitest';

import { DashboardTagInputComponent } from './dashboard-tag-input.component';

describe('DashboardTagInputComponent', () => {
  function render(tags: string[]) {
    TestBed.configureTestingModule({ imports: [DashboardTagInputComponent] });
    const fixture = TestBed.createComponent(DashboardTagInputComponent);
    fixture.componentRef.setInput('tags', tags);
    const changes = vi.fn();
    fixture.componentInstance.tagsChange.subscribe(changes);
    fixture.detectChanges();
    const page = fixture.nativeElement as HTMLElement;
    const input = page.querySelector('input')!;
    const add = (text: string) => {
      input.value = text;
      input.dispatchEvent(new Event('input'));
      input.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
      fixture.detectChanges();
    };
    return { page, input, add, changes };
  }

  it('adds the typed tag on Enter', () => {
    const { add, changes } = render(['herbs']);

    add(' ore ');

    expect(changes).toHaveBeenCalledWith(['herbs', 'ore']);
  });

  it('refuses a duplicate tag in any case', () => {
    const { page, add, changes } = render(['Herbs']);

    add('herbs');

    expect(changes).not.toHaveBeenCalled();
    expect(page.querySelector('[role="alert"]')?.textContent).toContain(
      'This tag is already added.',
    );
  });

  it('refuses a tag longer than 32 characters', () => {
    const { page, add, changes } = render([]);

    add('x'.repeat(33));

    expect(changes).not.toHaveBeenCalled();
    expect(page.querySelector('[role="alert"]')?.textContent).toContain('at most 32 characters');
  });

  it('keeps the field usable when full and says no more tags fit', () => {
    const { page, input, add, changes } = render(['1', '2', '3', '4', '5', '6', '7', '8']);

    add('nine');

    expect(input.disabled).toBe(false);
    expect(changes).not.toHaveBeenCalled();
    expect(page.querySelector('[role="alert"]')?.textContent).toContain(
      'A dashboard has at most 8 tags.',
    );
  });
});
