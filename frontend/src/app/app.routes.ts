import { Route } from '@angular/router';
import type { SymbolIconName } from '@ui';

import { craftingAvailableGuard } from '@core/guards/crafting-available.guard';
import { realmSelectedGuard } from '@core/guards/realm-selected.guard';
import { lastRealmRedirectGuard } from '@core/guards/last-realm-redirect.guard';
import {
  legacyAuctionItemRedirectGuard,
  legacyCraftingItemRedirectGuard,
} from '@core/guards/item-detail-legacy-redirect.guard';
import {
  readCraftingBrowserQueryState,
  toCraftingBrowserQueryParams,
} from '@core/mappers/crafting-browser-query.mapper';
import {
  readMarketBrowserQueryState,
  toMarketBrowserQueryParams,
} from '@core/mappers/market-browser-query.mapper';
import {
  QUERY_PARAM_MAPPER,
  QueryService,
  TO_QUERY_PARAMS_MAPPER,
} from '@core/services/query.service';
import { AuctionItemService } from '@core/services/auction-item.service';
import { CraftingItemService } from '@core/services/crafting-item.service';
import { UserRole } from '@api/auth/auth.model';
import { userHasRoleGuard } from '@core/guards/user-has-role-guard';
import { authenticatedGuard } from '@core/guards/authenticated.guard';
import { DESKTOP_PUBLIC_PATHS, desktopSignInGuard } from '@core/guards/desktop-sign-in.guard';
import { pendingProfessionProfileChangesGuard } from '@features/profile/professions/profession-profiles.guard';
import { pendingDashboardChangesGuard } from '@features/dashboards/dashboard-pending-changes.guard';
import { desktopAppGuard } from '@features/desktop-app/desktop-app.guard';
import { AuctionHouseService } from '@features/admin/auction-house/auction-house.service';
import {
  readAuctionHouseQueryState,
  toAuctionHouseQueryParams,
} from '@features/admin/auction-house/auction-house-query.mapper';

export type TitledRoutes = (Route & {
  icon?: SymbolIconName;
  beta?: boolean;
  children?: TitledRoutes;
})[];

const appRoutes: TitledRoutes = [
  {
    path: '',
    pathMatch: 'full',
    title: $localize`:@@route.selectRealm:Choose a realm`,
    canActivate: [lastRealmRedirectGuard],
    children: [],
  },
  {
    path: 'realms',
    title: $localize`:@@route.selectRealm:Choose a realm`,
    loadComponent: () =>
      import('./features/select-realm/select-realm.page').then((module) => module.SelectRealmPage),
  },
  {
    path: 'login',
    title: $localize`:@@route.login:Login`,
    loadComponent: () => import('./features/login/login.page').then((module) => module.LoginPage),
  },
  {
    path: 'privacy',
    title: $localize`:@@route.privacy:Privacy`,
    loadComponent: () =>
      import('./features/privacy/privacy.page').then((module) => module.PrivacyPage),
  },
  {
    path: 'profile/professions',
    title: $localize`:@@professionProfiles.title:Profession profiles`,
    canActivate: [authenticatedGuard],
    canDeactivate: [pendingProfessionProfileChangesGuard],
    loadComponent: () =>
      import('./features/profile/professions/profession-profiles.page').then(
        (module) => module.ProfessionProfilesPage,
      ),
  },
  {
    // The desktop app's own view; the header's App | Website switch opens it (no nav item).
    path: 'app',
    canActivate: [desktopAppGuard],
    loadChildren: () =>
      import('./features/desktop-app/desktop-app.routes').then(
        (module) => module.DESKTOP_APP_ROUTES,
      ),
  },
  {
    path: 'profile/addon-data',
    title: $localize`:@@addonData.title:Addon data`,
    icon: 'inventory_2',
    canActivate: [authenticatedGuard],
    loadComponent: () =>
      import('./features/profile/addon-data/addon-data.page').then(
        (module) => module.AddonDataPage,
      ),
  },
  {
    path: 'profile/addon-data/inventory',
    title: $localize`:@@addonData.tabs.inventory:Inventory`,
    canActivate: [authenticatedGuard],
    loadComponent: () =>
      import('./features/profile/addon-data/addon-inventory.page').then(
        (module) => module.AddonInventoryPage,
      ),
  },
  {
    path: 'profile/addon-data/sales',
    title: $localize`:@@addonData.tabs.sales:Sales and purchases`,
    canActivate: [authenticatedGuard],
    loadComponent: () =>
      import('./features/profile/addon-data/addon-sales.page').then(
        (module) => module.AddonSalesPage,
      ),
  },
  {
    path: 'profile/addon-data/profit',
    title: $localize`:@@addonData.tabs.profit:Profit`,
    canActivate: [authenticatedGuard],
    loadComponent: () =>
      import('./features/profile/addon-data/addon-profit.page').then(
        (module) => module.AddonProfitPage,
      ),
  },
  {
    path: 'profile',
    title: $localize`:@@route.profile:Profile`,
    loadComponent: () =>
      import('./features/profile/profile.page').then((module) => module.ProfilePage),
  },
  {
    path: 'admin',
    title: $localize`:@@route.admin.title:Admin`,
    icon: 'admin_panel_settings',
    canActivate: [userHasRoleGuard(UserRole.Admin)],
    runGuardsAndResolvers: 'always',
    children: [
      {
        path: '',
        redirectTo: 'status',
        pathMatch: 'full',
      },
      {
        path: 'status',
        title: 'Status',
        icon: 'query_stats',
        loadComponent: () =>
          import('@features/admin/status/admin-status.page').then(
            (module) => module.AdminStatusPage,
          ),
      },
      {
        path: 'analytics',
        title: 'Analytics',
        icon: 'show_chart',
        loadComponent: () =>
          import('@features/admin/analytics/admin-analytics.page').then(
            (module) => module.AdminAnalyticsPage,
          ),
      },
      {
        path: 'users',
        title: $localize`:@@route.admin.users:Users`,
        icon: 'manage_accounts',
        loadComponent: () =>
          import('@features/admin/user-administration/user-administration.page').then(
            (module) => module.UserAdministrationPage,
          ),
      },
      {
        path: 'auction-houses',
        title: $localize`:@@route.admin.auction-house:Auction houses`,
        icon: 'manage_accounts',
        loadComponent: () =>
          import('@features/admin/auction-house/auction-house.page').then(
            (module) => module.AuctionHousePage,
          ),
        providers: [
          QueryService,
          {
            provide: QUERY_PARAM_MAPPER,
            useValue: readAuctionHouseQueryState,
          },
          {
            provide: TO_QUERY_PARAMS_MAPPER,
            useValue: toAuctionHouseQueryParams,
          },
          AuctionHouseService,
        ],
      },
      {
        path: 'expansions',
        title: $localize`:@@route.admin.expansions:Expansions`,
        icon: 'category',
        loadComponent: () =>
          import('@features/admin/expansions/expansions.page').then(
            (module) => module.ExpansionsPage,
          ),
      },
      {
        path: 'items',
        title: $localize`:@@route.admin.items:Items`,
        icon: 'inventory_2',
        loadComponent: () =>
          import('@features/admin/items/items.page').then((module) => module.ItemsPage),
      },
      {
        path: 'recipes',
        title: $localize`:@@route.admin.recipes:Recipes`,
        icon: 'menu_book',
        loadComponent: () =>
          import('@features/admin/recipes/recipes.page').then((module) => module.RecipesPage),
      },
      {
        path: 'profession-talent-trees',
        title: $localize`:@@route.admin.professionTalentTrees:Profession talent trees`,
        icon: 'account_tree',
        loadComponent: () =>
          import('@features/admin/profession-talent-trees/profession-talent-trees.page').then(
            (module) => module.ProfessionTalentTreesPage,
          ),
      },
      {
        path: 'addon-contributors',
        title: $localize`:@@route.admin.addonContributors:Contributors`,
        icon: 'groups',
        loadComponent: () =>
          import('@features/admin/addon-contributors/addon-contributors.page').then(
            (module) => module.AddonContributorsPage,
          ),
      },
      {
        path: 'dashboards',
        title: $localize`:@@route.dashboards:Dashboards`,
        icon: 'dashboard',
        loadComponent: () =>
          import('@features/admin/dashboards/admin-dashboards.page').then(
            (module) => module.AdminDashboardsPage,
          ),
      },
      {
        path: 'dashboards/new',
        title: $localize`:@@admin.dashboards.newTitle:New default dashboard`,
        canDeactivate: [pendingDashboardChangesGuard],
        loadComponent: () =>
          import('@features/admin/dashboards/admin-dashboard-editor.page').then(
            (module) => module.AdminDashboardEditorPage,
          ),
      },
      {
        path: 'dashboards/:id/edit',
        title: $localize`:@@admin.dashboards.editTitle:Edit default dashboard`,
        canDeactivate: [pendingDashboardChangesGuard],
        loadComponent: () =>
          import('@features/admin/dashboards/admin-dashboard-editor.page').then(
            (module) => module.AdminDashboardEditorPage,
          ),
      },
    ],
  },
  {
    path: ':region/:realm',
    canActivate: [realmSelectedGuard],
    children: [
      {
        path: 'dashboards',
        title: $localize`:@@route.dashboards:Dashboards`,
        icon: 'dashboard',
        loadComponent: () =>
          import('./features/dashboards/dashboards.page').then((module) => module.DashboardsPage),
      },
      {
        path: 'dashboards/public',
        title: $localize`:@@dashboards.public.title:Public dashboards`,
        loadComponent: () =>
          import('./features/dashboards/public-dashboards.page').then(
            (module) => module.PublicDashboardsPage,
          ),
      },
      {
        path: 'dashboards/new',
        title: $localize`:@@dashboard.editor.new:New dashboard`,
        canActivate: [authenticatedGuard],
        canDeactivate: [pendingDashboardChangesGuard],
        loadComponent: () =>
          import('./features/dashboards/dashboard-editor.page').then(
            (module) => module.DashboardEditorPage,
          ),
      },
      {
        path: 'dashboards/:id/edit',
        title: $localize`:@@dashboard.editor.edit:Edit dashboard`,
        canActivate: [authenticatedGuard],
        canDeactivate: [pendingDashboardChangesGuard],
        loadComponent: () =>
          import('./features/dashboards/dashboard-editor.page').then(
            (module) => module.DashboardEditorPage,
          ),
      },
      {
        path: 'dashboards/:id',
        title: $localize`:@@route.dashboards:Dashboards`,
        loadComponent: () =>
          import('./features/dashboards/dashboard-rows.page').then(
            (module) => module.DashboardRowsPage,
          ),
      },
      {
        path: '',
        // A function, not 'auctions': the SSR server pre-resolves string redirects and leaves `:realm` unfilled.
        redirectTo: () => 'auctions',
        pathMatch: 'full',
      },
      {
        path: 'item/:itemId',
        title: $localize`:@@route.itemDetail:Item`,
        loadComponent: () =>
          import('./features/market-browser/market-item-detail.page').then(
            (module) => module.MarketItemDetailPage,
          ),
      },
      {
        path: 'auctions',
        title: $localize`:@@route.auctions:Auctions`,
        icon: 'travel_explore',
        loadComponent: () =>
          import('./features/auctions/auctions-shell.page').then(
            (module) => module.AuctionsShellPage,
          ),
        providers: [
          QueryService,
          {
            provide: QUERY_PARAM_MAPPER,
            useValue: readMarketBrowserQueryState,
          },
          {
            provide: TO_QUERY_PARAMS_MAPPER,
            useValue: toMarketBrowserQueryParams,
          },
          AuctionItemService,
        ],
        children: [
          {
            path: '',
            loadComponent: () =>
              import('./features/market-browser/market-browser.page').then(
                (module) => module.MarketBrowserPage,
              ),
          },
          {
            path: 'item/:itemId',
            canActivate: [legacyAuctionItemRedirectGuard],
            loadComponent: () =>
              import('./features/market-browser/market-item-detail.page').then(
                (module) => module.MarketItemDetailPage,
              ),
          },
        ],
      },
      {
        path: 'crafting',
        title: $localize`:@@route.crafting:Crafting`,
        icon: 'handyman',
        canActivate: [craftingAvailableGuard],
        loadComponent: () =>
          import('./features/crafting/crafting-shell.page').then(
            (module) => module.CraftingShellPage,
          ),
        providers: [
          QueryService,
          {
            provide: QUERY_PARAM_MAPPER,
            useValue: readCraftingBrowserQueryState,
          },
          {
            provide: TO_QUERY_PARAMS_MAPPER,
            useValue: toCraftingBrowserQueryParams,
          },
          CraftingItemService,
        ],
        children: [
          {
            path: '',
            loadComponent: () =>
              import('./features/crafting/crafting-browser.page').then(
                (module) => module.CraftingBrowserPage,
              ),
          },
          {
            path: ':recipeId/:itemId',
            canActivate: [legacyCraftingItemRedirectGuard],
            loadComponent: () =>
              import('./features/market-browser/market-item-detail.page').then(
                (module) => module.MarketItemDetailPage,
              ),
          },
        ],
      },
      {
        path: 'world',
        title: $localize`:@@route.world:World`,
        icon: 'public',
        beta: true,
        canActivate: [craftingAvailableGuard],
        loadComponent: () =>
          import('./features/world/world.page').then((module) => module.WorldPage),
      },
      {
        path: 'world/npc/:id',
        title: $localize`:@@route.worldNpc:NPC`,
        canActivate: [craftingAvailableGuard],
        data: { kind: 'npc' },
        loadComponent: () =>
          import('./features/world/world-source.page').then((module) => module.WorldSourcePage),
      },
      {
        path: 'world/dungeon/:instanceId',
        title: $localize`:@@route.worldDungeon:Dungeon`,
        canActivate: [craftingAvailableGuard],
        loadComponent: () =>
          import('./features/world/world-dungeon.page').then((module) => module.WorldDungeonPage),
      },
      {
        path: 'world/object/:id',
        title: $localize`:@@route.worldObject:Object`,
        canActivate: [craftingAvailableGuard],
        data: { kind: 'object' },
        loadComponent: () =>
          import('./features/world/world-source.page').then((module) => module.WorldSourcePage),
      },
    ],
  },
];

/** Every route but the sign-in flows and the privacy notice needs a signed-in player inside the desktop app. */
export const routes: TitledRoutes = appRoutes.map((route) =>
  DESKTOP_PUBLIC_PATHS.has(route.path ?? '')
    ? route
    : { ...route, canActivate: [desktopSignInGuard, ...(route.canActivate ?? [])] },
);
