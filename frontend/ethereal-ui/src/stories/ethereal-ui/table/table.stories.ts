import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import type { Meta, StoryObj } from '@storybook/angular';

import { MarketItemRow, SortingState, TableComponent } from '../../../public-api';
import { createMarketStoryTableColumns, rows } from '../../support/story-hosts';

const STORY_MIN = 'min-w-[56rem]';
const STORY_HEADER =
  'grid grid-cols-[minmax(14rem,3fr)_7rem_minmax(7rem,1.5fr)_minmax(7rem,1.5fr)_minmax(7rem,1.5fr)_6rem] gap-4 border-b border-white/10 bg-surface-container-high px-6 py-4 ee-label text-outline';
const STORY_ROW =
  'grid w-full grid-cols-[minmax(14rem,3fr)_7rem_minmax(7rem,1.5fr)_minmax(7rem,1.5fr)_minmax(7rem,1.5fr)_6rem] items-center gap-4 px-6 py-3 text-left transition hover:bg-white/5';

@Component({
  imports: [TableComponent],
  template: `
    <div class="bg-background p-4">
      <ee-table
        [data]="data()"
        [columns]="columns()"
        [getRowId]="getRowId"
        sectionAriaLabel="Sample table"
        emptyMessage="No rows to display."
        [contentMinWidthClass]="minW"
        [headerRowClass]="headerRow"
        [bodyRowClassFn]="rowClass"
        [showFooter]="true"
        [footerSummary]="summary()"
        [showPagination]="true"
        [manualSorting]="fixedSorting().length > 0"
        [sorting]="fixedSorting()"
      />
    </div>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TableStoryHostComponent {
  readonly data = input<readonly MarketItemRow[]>(rows);
  readonly summary = input<string>('Showing 1-2 of 1,248 items');
  /** A fixed sort on columns the user cannot sort: the header still shows the sort indicator. */
  readonly fixedSorting = input<SortingState>([]);
  readonly cols = createMarketStoryTableColumns();
  protected readonly columns = computed(() =>
    this.fixedSorting().length > 0
      ? this.cols.map((column) => ({ ...column, enableSorting: false }))
      : this.cols,
  );
  readonly minW = STORY_MIN;
  readonly headerRow = STORY_HEADER;
  readonly rowClass = () => STORY_ROW;
  readonly getRowId = (row: MarketItemRow) => row.id;
}

const meta: Meta<TableStoryHostComponent> = {
  title: 'Ethereal UI/Table',
  component: TableStoryHostComponent,
  parameters: {
    layout: 'fullscreen',
  },
};

export default meta;

export const Default: StoryObj<TableStoryHostComponent> = {};

export const Empty: StoryObj<TableStoryHostComponent> = {
  args: {
    data: [],
    summary: 'Showing 0 of 0 items',
  },
};

export const FixedSort: StoryObj<TableStoryHostComponent> = {
  args: {
    fixedSorting: [{ id: 'min-buyout', desc: false }],
  },
};
