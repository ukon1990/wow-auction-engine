import { AuctionMarketFilter } from '@api/generated';
import { MarketBrowserQueryState } from '@core/models/market-browser.models';
import { FilterSection } from '@ui';
import {
  filterLabel,
  filterOptionId,
  filterOptionLabel,
  filterOptions,
  filterType,
  selectedRangeValue,
  selectedSet,
} from '@core/utils/filter';
import {
  mapQualityFilterOptions,
  resolveFilterOptionQuality,
} from '@core/utils/quality-filter-options';

type FilterOption = NonNullable<AuctionMarketFilter['options']>[number];

export const toFilterSections = (
  filters: readonly AuctionMarketFilter[],
  state: MarketBrowserQueryState,
): readonly FilterSection[] => {
  const classLabels = itemClassLabels(filters);
  return filters.map((filter) => {
    const label = filterLabel(filter);
    if (filter.type === AuctionMarketFilter.TypeEnum.Boolean) {
      return {
        id: filter.id,
        label,
        type: filter.type,
        options: [{ id: `${filter.id}:true`, label, selected: state.recipeOnly === true }],
      };
    }
    return {
      id: filter.id,
      label,
      type: filterType(filter),
      min: filter.min ?? undefined,
      max: filter.max ?? undefined,
      selectedMin: selectedRangeValue(filter.id, 'min', state),
      selectedMax: selectedRangeValue(filter.id, 'max', state),
      options: mapFilterOptions(filter, state, classLabels),
    };
  });
};

function mapFilterOptions(
  filter: AuctionMarketFilter,
  state: MarketBrowserQueryState,
  classLabels: ReadonlyMap<string, string>,
): FilterSection['options'] {
  const options = mapQualityFilterOptions(filter, filterOptions(filter, state));
  const selectedOptionIds = selectedFilterOptionIds(filter.id, options, state);
  const showClassInLabel = filter.id === 'itemSubclassIds' && state.itemClassIds.length === 0;
  return options.map((option) => {
    const id = filterOptionId(filter.id, option);
    const label = filterOptionLabel(filter.id, option.label, option.qualityType, option.id);
    return {
      id,
      label: showClassInLabel ? subclassLabelWithClass(label, option, classLabels) : label,
      selected: selectedOptionIds.has(id),
      parentId: option.parentId ?? undefined,
      quality: filter.id === 'qualityIds' ? resolveFilterOptionQuality(option) : undefined,
    };
  });
}

/**
 * Subclass ids repeat across item classes (every class has a subclass 0), so the URL's bare subclass id can
 * match several options. Tick only the subclass of the selected class, or the first match when no class is set.
 */
function selectedFilterOptionIds(
  filterId: string,
  options: readonly FilterOption[],
  state: MarketBrowserQueryState,
): ReadonlySet<string> {
  const selectedIds = selectedSet(filterId, state);
  const selectedOptions = options.filter((option) => selectedIds.has(String(option.id)));
  if (filterId !== 'itemSubclassIds') {
    return new Set(selectedOptions.map((option) => filterOptionId(filterId, option)));
  }
  const selectedClassIds = new Set(state.itemClassIds.map(String));
  const optionIds = new Set<string>();
  const seenSubclassIds = new Set<string>();
  for (const option of selectedOptions) {
    const subclassId = String(option.id);
    const inSelectedClass =
      selectedClassIds.size === 0 || selectedClassIds.has(String(option.parentId));
    if (!inSelectedClass || seenSubclassIds.has(subclassId)) continue;
    seenSubclassIds.add(subclassId);
    optionIds.add(filterOptionId(filterId, option));
  }
  return optionIds;
}

function itemClassLabels(filters: readonly AuctionMarketFilter[]): ReadonlyMap<string, string> {
  const classFilter = filters.find((filter) => filter.id === 'itemClassIds');
  return new Map((classFilter?.options ?? []).map((option) => [String(option.id), option.label]));
}

function subclassLabelWithClass(
  subclassLabel: string,
  option: FilterOption,
  classLabels: ReadonlyMap<string, string>,
): string {
  const classLabel = option.parentId != null ? classLabels.get(String(option.parentId)) : undefined;
  return classLabel ? `${classLabel} · ${subclassLabel}` : subclassLabel;
}
