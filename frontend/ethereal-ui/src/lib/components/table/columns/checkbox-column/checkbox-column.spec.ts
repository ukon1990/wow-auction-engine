import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { ColumnDef, flexRenderComponent } from '@tanstack/angular-table';

import { TableComponent } from '../../table.component';
import { CheckboxColumn } from './checkbox-column';

type TestRow = { id: string; value: boolean };

@Component({
  imports: [TableComponent],
  template: `<ee-table [columns]="columns" [data]="rows" [getRowId]="getRowId" />`,
})
class CheckboxColumnHostComponent {
  readonly rows: TestRow[] = [
    { id: 'row-1', value: true },
    { id: 'row-2', value: false },
  ];
  readonly columns: ColumnDef<TestRow, unknown>[] = [
    {
      accessorKey: 'value',
      header: 'Value',
      cell: () => flexRenderComponent(CheckboxColumn),
    },
  ];
  readonly getRowId = (row: TestRow) => row.id;
}

describe('CheckboxColumn', () => {
  it('ticks the box for true cells only', async () => {
    await TestBed.configureTestingModule({
      imports: [CheckboxColumnHostComponent],
    }).compileComponents();

    const fixture = TestBed.createComponent(CheckboxColumnHostComponent);
    await fixture.whenStable();

    const boxes = [
      ...fixture.nativeElement.querySelectorAll('input[type="checkbox"]'),
    ] as HTMLInputElement[];
    expect(boxes.map((box) => box.checked)).toEqual([true, false]);
  });
});
