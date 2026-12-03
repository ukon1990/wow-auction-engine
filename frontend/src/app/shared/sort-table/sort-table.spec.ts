import { ChangeDetectionStrategy, Component, LOCALE_ID } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { SORT_TABLE, type SortColumns, sortRows } from './sort-table';

type Row = { name: string; price: number | null };

describe('sortRows', () => {
  const rows: Row[] = [
    { name: 'b', price: 2 },
    { name: 'Ä', price: null },
    { name: 'a', price: 10 },
  ];

  it('sorts numbers numerically both ways with empty values last', () => {
    expect(sortRows(rows, (row) => row.price, 'asc').map((row) => row.price)).toEqual([
      2,
      10,
      null,
    ]);
    expect(sortRows(rows, (row) => row.price, 'desc').map((row) => row.price)).toEqual([
      10,
      2,
      null,
    ]);
  });

  it('sorts text with the locale collator and leaves the input alone', () => {
    const german = new Intl.Collator('de');

    expect(sortRows(rows, (row) => row.name, 'asc', german).map((row) => row.name)).toEqual([
      'a',
      'Ä',
      'b',
    ]);
    expect(rows.map((row) => row.name)).toEqual(['b', 'Ä', 'a']);
  });
});

@Component({
  imports: [SORT_TABLE],
  template: `
    <table [appSortTable]="rows" [sortColumns]="columns" sortBy="price" #table="sortTable">
      <thead>
        <tr>
          <th appSortHeader="name">Name</th>
          <th appSortHeader="price">Price</th>
        </tr>
      </thead>
      <tbody>
        @for (row of table.rows(); track row.name) {
          <tr>
            <td>{{ row.name }}</td>
          </tr>
        }
      </tbody>
    </table>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
class HostComponent {
  readonly rows: Row[] = [
    { name: 'Copper Ore', price: 5 },
    { name: 'arcane Dust', price: 40 },
    { name: 'Bronze Bar', price: null },
  ];
  readonly columns: SortColumns<Row> = { name: (row) => row.name, price: (row) => row.price };
}

describe('SortTableDirective', () => {
  function render() {
    TestBed.configureTestingModule({ providers: [{ provide: LOCALE_ID, useValue: 'en' }] });
    const fixture = TestBed.createComponent(HostComponent);
    fixture.detectChanges();
    const element = fixture.nativeElement as HTMLElement;
    const header = (label: string) =>
      [...element.querySelectorAll('th')].find((th) => th.textContent?.includes(label))!;
    const names = () => [...element.querySelectorAll('td')].map((cell) => cell.textContent?.trim());
    const click = (label: string) => {
      header(label).querySelector('button')!.click();
      fixture.detectChanges();
    };
    return { header, names, click };
  }

  it('starts on the default column, high to low, and marks it with aria-sort', () => {
    const { header, names } = render();

    expect(names()).toEqual(['arcane Dust', 'Copper Ore', 'Bronze Bar']);
    expect(header('Price').getAttribute('aria-sort')).toBe('descending');
    expect(header('Name').getAttribute('aria-sort')).toBe('none');
    expect(header('Name').querySelector('button')?.type).toBe('button');
  });

  it('sorts text A to Z on the first click, case-insensitively, and flips on the second', () => {
    const { header, names, click } = render();

    click('Name');
    expect(names()).toEqual(['arcane Dust', 'Bronze Bar', 'Copper Ore']);
    expect(header('Name').getAttribute('aria-sort')).toBe('ascending');
    expect(header('Price').getAttribute('aria-sort')).toBe('none');

    click('Name');
    expect(names()).toEqual(['Copper Ore', 'Bronze Bar', 'arcane Dust']);
    expect(header('Name').getAttribute('aria-sort')).toBe('descending');
  });

  it('keeps empty values last when numbers sort low to high', () => {
    const { names, click } = render();

    click('Price');
    expect(names()).toEqual(['Copper Ore', 'arcane Dust', 'Bronze Bar']);
  });
});
