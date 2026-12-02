import { Injectable } from '@angular/core';
import {
  AdminAuctionHouseApiService,
  AuctionHouse,
  AuctionHousePage,
  AuctionHousePageSortBy,
  UpdateAuctionHouse,
} from '@api/generated';
import { BaseSearchService } from '@core/services/base-search.service';
import { GameVersion } from '@core/utils/forever-realm';
import { Observable } from 'rxjs';

export type AuctionHouseQueryState = {
  page: number;
  pageSize: number;
  sortBy: AuctionHousePageSortBy;
  sortDirection: 'asc' | 'desc';
  /** Absent: the page falls back to the selected realm's version. */
  gameVersion?: GameVersion;
};

export const defaultAuctionHouseQueryState: AuctionHouseQueryState = {
  page: 0,
  pageSize: 25,
  sortBy: AuctionHousePageSortBy.NextUpdate,
  sortDirection: 'asc',
};

@Injectable({
  providedIn: 'root',
})
export class AuctionHouseService extends BaseSearchService<
  AuctionHousePage,
  AuctionHouse,
  never,
  AuctionHouseQueryState
> {
  constructor(private api: AdminAuctionHouseApiService) {
    super(defaultAuctionHouseQueryState);
  }

  getPageByQuery(queryParams: AuctionHouseQueryState): Observable<AuctionHousePage | null> {
    return super.search(queryParams, () =>
      this.api.search(
        queryParams.gameVersion,
        queryParams.page,
        queryParams.pageSize,
        queryParams.sortBy,
        queryParams.sortDirection,
      ),
    );
  }

  update(id: number, updateAuctionHouse: UpdateAuctionHouse, gameVersion: GameVersion) {
    return this.api.update(id, updateAuctionHouse, gameVersion);
  }

  fetchById(id: number, gameVersion: GameVersion): Observable<AuctionHouse> {
    return this.api.getById(id, gameVersion);
  }

  clearPages(): void {
    this.cache.set(new Map());
  }
}
