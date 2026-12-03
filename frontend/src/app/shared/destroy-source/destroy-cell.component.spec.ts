import { Component, input } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { type DestroyFields, TableComponent } from '@ui';

import { destroyColumns } from './destroy-cell.component';

type Row = DestroyFields & { readonly id: string };

@Component({
  imports: [TableComponent],
  template: `<ee-table
    [columns]="columns()"
    [data]="rows()"
    [getRowId]="rowId"
    [cardView]="cardView()"
    compactCards
  />`,
})
class HostComponent {
  readonly rows = input.required<Row[]>();
  readonly cardView = input(false);
  readonly columns = () => destroyColumns<Row>(this.cardView(), 'Destroy margin', 10);
  readonly rowId = (row: Row) => row.id;
}

function row(overrides: Partial<Row> = {}): Row {
  return {
    id: 'argentleaf',
    destroyAction: 'mill',
    destroyValue: 2710,
    destroyMargin: 570,
    destroyMarginPercent: 26.6,
    destroySource: 'own',
    destroyCasts: 61,
    ...overrides,
  };
}

async function render(rows: Row[], cardView = false) {
  const fixture = TestBed.createComponent(HostComponent);
  fixture.componentRef.setInput('rows', rows);
  fixture.componentRef.setInput('cardView', cardView);
  await fixture.whenStable();
  return fixture.nativeElement as HTMLElement;
}

const text = (element: Element | null | undefined) =>
  element?.textContent?.replace(/\s+/g, ' ').trim();

describe('destroy columns', () => {
  it('shows the action, value and source, and the signed margin with its percent', async () => {
    const element = await render([row()]);

    expect(text(element.querySelector('[title="Mill"]'))).toBe('M');
    expect(element.textContent).toContain('Mill');
    expect(element.querySelector('[title="From your own destroys"]')?.textContent).toContain(
      'Yours',
    );
    const margin = element.querySelector('[title="Mill: 27s 10c"]');
    expect(text(margin)).toMatch(/^\+.*· 27%$/);
    expect(margin?.querySelector('[aria-label="5s 70c"]')).not.toBeNull();
    expect(margin?.className).toContain('text-green-300');
  });

  it('marks a negative margin red with a minus sign', async () => {
    const element = await render([row({ destroyMargin: -155, destroyMarginPercent: -16 })]);

    const margin = element.querySelector('[title="Mill: 27s 10c"]');
    expect(margin?.className).toContain('text-error');
    expect(text(margin)).toContain('-');
    expect(text(margin)).toContain('-16%');
  });

  it('shows the casts so far instead of a value below 20 casts', async () => {
    const element = await render([
      row({
        destroyValue: null,
        destroyMargin: null,
        destroyMarginPercent: null,
        destroyCasts: 12,
      }),
    ]);

    const casts = element.querySelector('[title="Not enough casts for a value (12 of 20)"]');
    expect(text(casts)).toBe('12 casts');
    expect(element.textContent).toContain('—');
  });

  it('shows a dash for a trusted yield without priced results', async () => {
    const element = await render([
      row({
        destroyValue: null,
        destroyMargin: null,
        destroyMarginPercent: null,
        destroyCasts: 500,
      }),
    ]);

    expect(element.querySelectorAll('[title]').length).toBe(0);
    expect(element.textContent).not.toContain('casts');
    expect(element.textContent).toContain('—');
  });

  it('shows dashes without destroy data', async () => {
    const element = await render([
      { id: 'none', destroyAction: null, destroyValue: null, destroyCasts: null },
    ]);

    expect(element.querySelectorAll('[title]').length).toBe(0);
    expect(element.textContent).toContain('—');
  });

  it('puts action, value and margin percent on one line in cards', async () => {
    const element = await render([row()], true);

    expect(text(element)).toMatch(/Mill →.*\(\+27%\)/);
    expect(element.querySelector('[aria-label="27s 10c"]')).not.toBeNull();
    expect(element.querySelector('[title="From your own destroys"]')).toBeNull();
  });

  it('signs and colours the card percent as rounded', async () => {
    const element = await render([row({ destroyMargin: -1, destroyMarginPercent: -0.4 })], true);

    expect(text(element)).toContain('(0%)');
    expect(element.querySelector('.text-error')).toBeNull();
  });
});
