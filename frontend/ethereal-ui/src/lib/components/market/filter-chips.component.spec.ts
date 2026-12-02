import { activeFilterChips } from './filter-chips.component';

describe('activeFilterChips', () => {
  it('returns one chip per selected option and per set range bound', () => {
    const chips = activeFilterChips([
      { id: 'price', label: 'Price', type: 'range', options: [], selectedMin: 5 },
      {
        id: 'qualityIds',
        label: 'Quality',
        type: 'multiSelect',
        options: [
          { id: 'qualityIds:1', label: 'Common', selected: false },
          { id: 'qualityIds:3', label: 'Rare', selected: true },
        ],
      },
      {
        id: 'recipeOnly',
        label: 'Has Recipe',
        type: 'boolean',
        options: [{ id: 'recipeOnly:true', label: 'Has Recipe', selected: true }],
      },
    ]);

    expect(chips.map((chip) => chip.label)).toEqual(['Price ≥ 5', 'Quality: Rare', 'Has Recipe']);
    expect(chips[0].bound).toBe('min');
  });
});
