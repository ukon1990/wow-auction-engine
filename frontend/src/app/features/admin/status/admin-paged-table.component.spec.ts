import { TestBed } from '@angular/core/testing';
import { createColumnHelper, ColumnDef } from '@tanstack/angular-table';
import { AdminPagedTableComponent } from './admin-paged-table.component';

interface Row {
  readonly name: string;
  readonly size: number;
}

const helper = createColumnHelper<Row>();
const columns = [
  helper.accessor('name', { header: 'Name' }),
  helper.accessor('size', { header: 'Size' }),
] as ColumnDef<Row, unknown>[];
const rows: Row[] = Array.from({ length: 30 }, (_, index) => ({
  name: `table_${index}`,
  size: index,
}));

describe('AdminPagedTableComponent', () => {
  function render() {
    const fixture = TestBed.createComponent(AdminPagedTableComponent<Row>);
    fixture.componentRef.setInput('columns', columns);
    fixture.componentRef.setInput('label', 'Tables');
    fixture.componentRef.setInput('data', rows);
    fixture.componentRef.setInput('pageSize', 10);
    fixture.detectChanges();
    return fixture;
  }

  it('shows one page at a time', () => {
    const text = render().nativeElement.textContent as string;

    expect(text).toContain('table_9');
    expect(text).not.toContain('table_10');
  });

  it('filters across all rows, not just the current page', () => {
    const fixture = render();
    const input = fixture.nativeElement.querySelector('input[type="search"]') as HTMLInputElement;
    input.value = 'table_25';
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();

    const text = fixture.nativeElement.textContent as string;
    expect(text).toContain('table_25');
    expect(text).not.toContain('table_1 ');
  });
});
