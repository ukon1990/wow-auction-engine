import { TestBed } from '@angular/core/testing';

import { FilterSection } from '../../models/ui-models';
import { FilterBarComponent } from './filter-bar.component';

const sections: FilterSection[] = [
  { id: 'price', label: 'Price', type: 'range', options: [], selectedMin: 5 },
  { id: 'quantity', label: 'Quantity', type: 'range', options: [] },
  {
    id: 'qualityIds',
    label: 'Quality',
    type: 'multiSelect',
    options: [
      { id: 'qualityIds:1', label: 'Common', selected: true },
      { id: 'qualityIds:3', label: 'Rare', selected: true },
    ],
  },
  {
    id: 'itemClassIds',
    label: 'Class',
    type: 'select',
    options: [{ id: 'itemClassIds:7', label: 'Trade Goods', selected: false }],
  },
  {
    id: 'recipeOnly',
    label: 'Has Recipe',
    type: 'boolean',
    options: [{ id: 'recipeOnly:true', label: 'Has Recipe', selected: false }],
  },
];

describe('FilterBarComponent', () => {
  it('renders a dropdown per option list, one for all ranges, a select and a toggle', () => {
    const fixture = TestBed.createComponent(FilterBarComponent);
    fixture.componentRef.setInput('sections', sections);
    const toggled: string[] = [];
    fixture.componentInstance.optionToggled.subscribe((id) => toggled.push(id));
    fixture.detectChanges();
    const host: HTMLElement = fixture.nativeElement;

    const buttons = [...host.querySelectorAll('button')].map((button) =>
      button.textContent?.replace(/\s+/g, ' ').trim(),
    );
    expect(buttons).toEqual(['Quality 2', 'Ranges 1', 'Has Recipe']);
    expect(host.querySelector('select')?.getAttribute('aria-label')).toBe('Class');

    host.querySelector<HTMLButtonElement>('button[aria-pressed]')?.click();
    expect(toggled).toEqual(['recipeOnly:true']);
  });
});
