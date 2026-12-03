import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  linkedSignal,
  signal,
} from '@angular/core';

import type { GameMap, ItemSources } from '@api/generated';
import { LocaleService } from '@core/services/locale.service';
import { MapPictureComponent } from '@shared/map-picture/map-picture.component';
import {
  childMarkers,
  formatCoordinates,
  mapOptions,
  mapTypeLabel,
  PLACE_KIND_COLORS,
  PLACE_KIND_LABELS,
  type PlaceKind,
  pinSize,
  subtreeCount,
} from '@shared/map-picture/map.helpers';
import { SelectInputComponent } from '@ui';
import { sourcesByMap } from './item-sources.helpers';

/** "Where to get it": the contributed places on the game's minimap pictures, with a list of the same places. */
@Component({
  selector: 'app-item-sources-map',
  imports: [MapPictureComponent, SelectInputComponent],
  templateUrl: './item-sources-map.component.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ItemSourcesMapComponent {
  private readonly locale = inject(LocaleService);

  readonly sources = input.required<ItemSources>();
  readonly gameVersion = input.required<'retail' | 'forever'>();
  /** The maps of the places and their parents, from `listGameMaps`. */
  readonly maps = input.required<readonly GameMap[]>();

  private readonly bySource = computed(() =>
    sourcesByMap(this.sources(), this.locale.formatLocale()),
  );
  private readonly placeCounts = computed(
    () =>
      new Map(
        [...this.bySource()].map(([mapId, sources]) => [
          mapId,
          sources.reduce((sum, source) => sum + source.places.length, 0),
        ]),
      ),
  );

  protected readonly options = computed(() => mapOptions(this.maps(), this.placeCounts()));
  /** Child maps are indented with non-breaking spaces (plain spaces collapse in an option) and named by type. */
  protected readonly pickerOptions = computed(() =>
    this.options().map((option) => {
      const type = mapTypeLabel(option);
      const indent = option.depth > 0 ? `${'   '.repeat(option.depth)}› ` : '';
      return {
        id: String(option.map.id),
        label: `${indent}${option.map.name}${type ? ` · ${type}` : ''} (${option.count})`,
      };
    }),
  );
  /** Starts on the map with most places; the picker or a child-map marker switches it. */
  protected readonly selectedMapId = linkedSignal(
    () =>
      this.options().reduce<{ id?: number; count: number }>(
        (best, option) =>
          option.count > best.count ? { id: option.map.id, count: option.count } : best,
        { count: 0 },
      ).id,
  );
  protected readonly selectedMap = computed(() =>
    this.maps().find((map) => map.id === this.selectedMapId()),
  );
  protected readonly hiddenKinds = signal<ReadonlySet<PlaceKind>>(new Set());

  private readonly mapSources = computed(
    () => this.bySource().get(this.selectedMapId() ?? 0) ?? [],
  );
  protected readonly visibleSources = computed(() =>
    this.mapSources().filter((source) => !this.hiddenKinds().has(source.kind)),
  );
  /** Bigger pins where more loots were seen. */
  protected readonly pins = computed(() => {
    const most = Math.max(...this.mapSources().map((source) => source.loots));
    return this.mapSources().flatMap((source) =>
      source.places.map((place) => ({
        key: source.key,
        kind: source.kind,
        x: place.x,
        y: place.y,
        size: pinSize(source.loots, most),
        label: [source.name, source.detail, formatCoordinates(place.x, place.y)]
          .filter(Boolean)
          .join(', '),
      })),
    );
  });
  protected readonly childMarkers = computed(() =>
    childMarkers(this.maps(), this.selectedMapId(), (id) =>
      subtreeCount(this.maps(), id, this.placeCounts()),
    ),
  );

  protected readonly kindLabels = PLACE_KIND_LABELS;
  protected readonly kindColors = PLACE_KIND_COLORS;
  protected readonly zoneLabel = $localize`:@@itemMap.zone:Map`;
  protected readonly coordinates = formatCoordinates;

  protected selectMap(id: string | number): void {
    this.selectedMapId.set(Number(id));
  }
}
