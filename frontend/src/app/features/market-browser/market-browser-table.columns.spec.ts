import {
  createMarketBrowserTableColumns,
  fittingMarketColumns,
} from './market-browser-table.columns';

const ids = (tableWidth: number, withFactions = false) =>
  fittingMarketColumns(createMarketBrowserTableColumns(withFactions), tableWidth, withFactions).map(
    (column) => column.id,
  );

describe('fittingMarketColumns', () => {
  it('drops the destroy value, then the destroy margin, when the table gets narrow', () => {
    expect(ids(1232)).toEqual(expect.arrayContaining(['destroyValue', 'destroyMargin']));
    expect(ids(1100)).not.toContain('destroyValue');
    expect(ids(1100)).toContain('destroyMargin');
    expect(ids(963)).not.toContain('destroyMargin');
    expect(ids(1232, true)).not.toContain('destroyValue');
  });

  it('shows one destroy line in cards', () => {
    expect(createMarketBrowserTableColumns(false, true).map((column) => column.id)).toContain(
      'destroy',
    );
  });
});
