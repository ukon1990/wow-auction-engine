import { ChangeDetectionStrategy, Component, input } from '@angular/core';

/** Every icon name `ee-symbol-icon` can draw. Unknown names fail type checking. */
export const SYMBOL_ICON_NAMES = [
  'account_circle',
  'account_tree',
  'add',
  'admin_panel_settings',
  'arrow_downward',
  'arrow_upward',
  'auto_stories',
  'category',
  'check',
  'check_circle',
  'chevron_left',
  'chevron_right',
  'close',
  'cloud',
  'computer',
  'construction',
  'content_copy',
  'dashboard',
  'delete',
  'deployed_code',
  'desktop_windows',
  'diamond',
  'drag_indicator',
  'edit',
  'expand_more',
  'extension',
  'filter_alt',
  'folder',
  'groups',
  'handyman',
  'help',
  'import_export',
  'info',
  'inventory_2',
  'keyboard_arrow_down',
  'keyboard_arrow_up',
  'keyboard_double_arrow_left',
  'keyboard_double_arrow_right',
  'link',
  'magic_button',
  'manage_accounts',
  'menu',
  'menu_book',
  'more_vert',
  'open_in_new',
  'payments',
  'person',
  'public',
  'query_stats',
  'receipt_long',
  'refresh',
  'restaurant',
  'schema',
  'search',
  'settings',
  'show_chart',
  'space_dashboard',
  'stacked_line_chart',
  'storefront',
  'swords',
  'sync',
  'travel_explore',
  'visibility_off',
  'water_medium',
] as const;

export type SymbolIconName = (typeof SYMBOL_ICON_NAMES)[number];

@Component({
  selector: 'ee-symbol-icon',
  template: `
    <svg
      class="inline-block h-[1em] w-[1em] shrink-0"
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      stroke-width="1.8"
      stroke-linecap="round"
      stroke-linejoin="round"
      aria-hidden="true"
    >
      @switch (name()) {
        @case ('account_circle') {
          <circle cx="12" cy="12" r="9" />
          <circle cx="12" cy="9.5" r="3" />
          <path d="M6.8 19c1.2-3 3-4.5 5.2-4.5s4 1.5 5.2 4.5" />
        }
        @case ('add') {
          <path d="M12 5v14M5 12h14" />
        }
        @case ('admin_panel_settings') {
          <path d="M12 3 5 6v5.5c0 4.2 2.8 7.9 7 9.5 4.2-1.6 7-5.3 7-9.5V6l-7-3Z" />
          <path d="M9 12.5 11.2 15 15.5 9" />
        }
        @case ('auto_stories') {
          <path d="M4 6.5c2.7-.8 5-.4 7 1.2v10.8c-2-1.6-4.3-2-7-1.2V6.5Z" />
          <path d="M20 6.5c-2.7-.8-5-.4-7 1.2v10.8c2-1.6 4.3-2 7-1.2V6.5Z" />
        }
        @case ('chevron_left') {
          <path d="m15 18-6-6 6-6" />
        }
        @case ('chevron_right') {
          <path d="m9 18 6-6-6-6" />
        }
        @case ('check') {
          <path d="m5 12.5 4 4L19 6.5" />
        }
        @case ('construction') {
          <path d="m14.7 6.3 3 3M3 21l6-6M8.6 16.4l8.8-8.8a2.1 2.1 0 0 0-3-3L5.6 13.4l3 3Z" />
          <path d="m14 14 7 7" />
        }
        @case ('content_copy') {
          <rect x="8" y="8" width="12" height="12" rx="1.5" />
          <path d="M6 16H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h9a2 2 0 0 1 2 2v1" />
        }
        @case ('deployed_code') {
          <path d="m12 3 8 4.5v9L12 21l-8-4.5v-9L12 3Z" />
          <path d="M12 12 4.4 7.7M12 12l7.6-4.3M12 12v8.7" />
        }
        @case ('desktop_windows') {
          <rect x="3" y="4" width="18" height="12" rx="1.5" />
          <path d="M9 20h6M12 16v4" />
        }
        @case ('diamond') {
          <path d="M6.5 4h11L22 9l-10 11L2 9l4.5-5Z" />
          <path d="M2 9h20M8 4l4 16 4-16" />
        }
        @case ('edit') {
          <path d="M12 20h9" />
          <path d="m16.5 3.5 4 4L7 21l-4 1 1-4 12.5-12.5Z" />
        }
        @case ('groups') {
          <circle cx="9" cy="8" r="3" />
          <path d="M3.5 19c.8-3.2 2.8-5 5.5-5s4.7 1.8 5.5 5" />
          <circle cx="16.5" cy="9" r="2.5" />
          <path d="M16 14c2.3 0 3.9 1.6 4.5 4.5" />
        }
        @case ('delete') {
          <path d="M4 7h16" />
          <path d="M9 7V5h6v2" />
          <path d="M6 7l1 12h10l1-12" />
          <path d="M10 11v6M14 11v6" />
        }
        @case ('filter_alt') {
          <path d="M4 5h16l-6 7v5l-4 2v-7L4 5Z" />
        }
        @case ('help') {
          <circle cx="12" cy="12" r="9" />
          <path d="M9.8 9a2.6 2.6 0 1 1 3.4 2.5c-.8.3-1.2.9-1.2 1.8v.4" />
          <path d="M12 17h.01" />
        }
        @case ('import_export') {
          <path d="M8 7h8M8 7l2.5-2.5M8 7l2.5 2.5M16 17H8M16 17l-2.5 2.5M16 17l-2.5-2.5" />
        }
        @case ('inventory_2') {
          <path d="M4 8h16v11H4V8Z" />
          <path d="M6 4h12l2 4H4l2-4ZM9 12h6" />
        }
        @case ('keyboard_arrow_down') {
          <path d="M8 10l4 4 4-4" />
        }
        @case ('keyboard_arrow_up') {
          <path d="M8 14l4-4 4 4" />
        }
        @case ('close') {
          <path d="M18 6 6 18M6 6l12 12" />
        }
        @case ('menu') {
          <path d="M4 7h16M4 12h16M4 17h16" />
        }
        @case ('magic_button') {
          <path d="m4 20 11-11" />
          <path
            d="m13 7 4 4M16 3l.6 2.1L19 6l-2.4.9L16 9l-.6-2.1L13 6l2.4-.9L16 3ZM6 5l.4 1.4L8 7l-1.6.6L6 9l-.4-1.4L4 7l1.6-.6L6 5Z"
          />
        }
        @case ('manage_accounts') {
          <circle cx="9" cy="8" r="3.5" />
          <path d="M3.5 20c1-3.8 2.8-5.7 5.5-5.7 1.7 0 3 .7 4.1 2" />
          <circle cx="17" cy="15" r="2" />
          <path
            d="M17 10.8v1.2M17 18v1.2M12.9 12.6l1 .6M20.1 16.8l1 .6M12.9 17.4l1-.6M20.1 13.2l1-.6"
          />
        }
        @case ('person') {
          <circle cx="12" cy="8" r="4" />
          <path d="M5 21c1.4-4 3.7-6 7-6s5.6 2 7 6" />
        }
        @case ('query_stats') {
          <path d="M4 19V5M4 19h16" />
          <path d="m7 15 3-4 3 2 5-7" />
          <circle cx="18" cy="6" r="2" />
        }
        @case ('schema') {
          <rect x="4" y="4" width="6" height="5" rx="1" />
          <rect x="14" y="4" width="6" height="5" rx="1" />
          <rect x="9" y="15" width="6" height="5" rx="1" />
          <path d="M7 9v2h5v4M17 9v2h-5" />
        }
        @case ('search') {
          <circle cx="11" cy="11" r="7" />
          <path d="m16.5 16.5 4 4" />
        }
        @case ('settings') {
          <circle cx="12" cy="12" r="3" />
          <path
            d="M19.4 15a1.8 1.8 0 0 0 .4 2l.1.1-2.1 2.1-.1-.1a1.8 1.8 0 0 0-2-.4 1.8 1.8 0 0 0-1.1 1.7V21h-3v-.6a1.8 1.8 0 0 0-1.1-1.7 1.8 1.8 0 0 0-2 .4l-.1.1-2.1-2.1.1-.1a1.8 1.8 0 0 0 .4-2 1.8 1.8 0 0 0-1.7-1.1H4v-3h.6a1.8 1.8 0 0 0 1.7-1.1 1.8 1.8 0 0 0-.4-2l-.1-.1 2.1-2.1.1.1a1.8 1.8 0 0 0 2 .4A1.8 1.8 0 0 0 11.1 4V3h3v1a1.8 1.8 0 0 0 1.1 1.7 1.8 1.8 0 0 0 2-.4l.1-.1 2.1 2.1-.1.1a1.8 1.8 0 0 0-.4 2 1.8 1.8 0 0 0 1.7 1.1h.4v3h-.4a1.8 1.8 0 0 0-1.7 1.1Z"
          />
        }
        @case ('show_chart') {
          <path d="M4 19V5M4 19h16" />
          <path d="m6 15 4-4 3 3 6-8" />
        }
        @case ('swords') {
          <path d="M14 4h6v6L8 22l-4-4L16 6" />
          <path d="m4 4 16 16M4 4h6M4 4v6" />
        }
        @case ('travel_explore') {
          <circle cx="11" cy="11" r="7" />
          <path
            d="M11 4c2 2.2 3 4.5 3 7s-1 4.8-3 7M11 4c-2 2.2-3 4.5-3 7s1 4.8 3 7M4 11h14M16.5 16.5 21 21"
          />
        }
        @case ('check_circle') {
          <circle cx="12" cy="12" r="9" />
          <path d="m8 12.5 2.8 2.8L16.5 9.5" />
        }
        @case ('cloud') {
          <path d="M7 18h10a4 4 0 0 0 .6-7.95A6 6 0 0 0 6.2 9.1 4.5 4.5 0 0 0 7 18Z" />
        }
        @case ('computer') {
          <rect x="3" y="4" width="18" height="12" rx="1.5" />
          <path d="M8 20h8M12 16v4" />
        }
        @case ('extension') {
          <path
            d="M10 4a2 2 0 0 1 4 0v2h4v4h-1.5a2 2 0 0 0 0 4H18v5H6v-5h1.5a2 2 0 0 0 0-4H6V6h4V4Z"
          />
        }
        @case ('folder') {
          <path d="M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V7Z" />
        }
        @case ('refresh') {
          <path d="M19 12a7 7 0 1 1-2.05-4.95" />
          <path d="M19 4v4h-4" />
        }
        @case ('space_dashboard') {
          <rect x="3" y="3" width="18" height="18" rx="2" />
          <path d="M10 3v18M10 12h11" />
        }
        @case ('storefront') {
          <path d="M4 9 5.5 4h13L20 9" />
          <path d="M4 9a2.67 2.67 0 0 0 5.33 0 2.67 2.67 0 0 0 5.34 0A2.67 2.67 0 0 0 20 9" />
          <path d="M5 11.5V20h14v-8.5M10 20v-5h4v5" />
        }
        @case ('sync') {
          <path d="M4 12a8 8 0 0 1 13.66-5.66L20 8.5" />
          <path d="M20 4v4.5h-4.5" />
          <path d="M20 12a8 8 0 0 1-13.66 5.66L4 15.5" />
          <path d="M4 20v-4.5h4.5" />
        }
        @case ('water_medium') {
          <path d="M12 3s6 6.2 6 11a6 6 0 0 1-12 0c0-4.8 6-11 6-11Z" />
          <path d="M9 14a3 3 0 0 0 3 3" />
        }
        @case ('payments') {
          <rect x="3" y="6" width="18" height="12" rx="1.5" />
          <circle cx="12" cy="12" r="2.5" />
          <path d="M6.5 9.5h.01M17.5 14.5h.01" />
        }
        @case ('stacked_line_chart') {
          <path d="M4 19V5M4 19h16" />
          <path d="m6 16 4-4 3 2 6-6" />
          <path d="m6 11 4-4 3 2 6-5" />
        }
        @case ('info') {
          <circle cx="12" cy="12" r="9" />
          <path d="M12 11v5" />
          <path d="M12 8h.01" />
        }
        @case ('receipt_long') {
          <path d="M6 3h12v18l-2-1.5-2 1.5-2-1.5-2 1.5-2-1.5L6 21V3Z" />
          <path d="M9 8h6M9 12h6M9 16h3" />
        }
        @case ('handyman') {
          <path d="m3 21 8.5-8.5" />
          <path d="M14 4.5 19.5 10 17 12.5 11.5 7 14 4.5Z" />
          <path d="m21 21-5.5-5.5M13 17.5l4.5-4.5" />
        }
        @case ('category') {
          <path d="m12 3 4.5 7.5h-9L12 3Z" />
          <circle cx="17.5" cy="17" r="3.5" />
          <rect x="3.5" y="13.5" width="7" height="7" rx="1" />
        }
        @case ('menu_book') {
          <path d="M3 5.5c3-.8 6-.4 9 1.5v12c-3-1.9-6-2.3-9-1.5v-12Z" />
          <path d="M21 5.5c-3-.8-6-.4-9 1.5v12c3-1.9 6-2.3 9-1.5v-12Z" />
          <path d="M15 9.5c1.3-.4 2.7-.5 4-.3M15 13c1.3-.4 2.7-.5 4-.3" />
        }
        @case ('account_tree') {
          <rect x="3" y="4" width="6" height="5" rx="1" />
          <rect x="15" y="4" width="6" height="5" rx="1" />
          <rect x="15" y="15" width="6" height="5" rx="1" />
          <path d="M9 6.5h6M12 6.5v11h3" />
        }
        @case ('restaurant') {
          <path d="M5 3v5a2 2 0 0 0 4 0V3M7 3v18" />
          <path d="M17 21V3c-2 1.5-3 4-3 7v4h3" />
        }
        @case ('more_vert') {
          <path d="M12 5h.01M12 12h.01M12 19h.01" stroke-width="3" />
        }
        @case ('expand_more') {
          <path d="m6 9 6 6 6-6" />
        }
        @case ('link') {
          <path d="M10 14a4 4 0 0 0 5.7 0l3-3A4 4 0 0 0 13 5.3l-1 1" />
          <path d="M14 10a4 4 0 0 0-5.7 0l-3 3a4 4 0 0 0 5.7 5.7l1-1" />
        }
        @case ('open_in_new') {
          <path d="M14 4h6v6M20 4l-9 9" />
          <path d="M18 14v5a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V7a1 1 0 0 1 1-1h5" />
        }
        @case ('keyboard_double_arrow_left') {
          <path d="m12 17-5-5 5-5M18 17l-5-5 5-5" />
        }
        @case ('keyboard_double_arrow_right') {
          <path d="m12 7 5 5-5 5M6 7l5 5-5 5" />
        }
        @case ('arrow_downward') {
          <path d="M12 4v16M6 14l6 6 6-6" />
        }
        @case ('arrow_upward') {
          <path d="M12 20V4M6 10l6-6 6 6" />
        }
        @case ('dashboard') {
          <rect x="3" y="3" width="8" height="10" rx="1.5" />
          <rect x="13" y="3" width="8" height="6" rx="1.5" />
          <rect x="13" y="11" width="8" height="10" rx="1.5" />
          <rect x="3" y="15" width="8" height="6" rx="1.5" />
        }
        @case ('drag_indicator') {
          <path d="M9 5h.01M15 5h.01M9 12h.01M15 12h.01M9 19h.01M15 19h.01" stroke-width="3.5" />
        }
        @case ('public') {
          <circle cx="12" cy="12" r="9" />
          <path
            d="M3 12h18M12 3c2.5 2.5 3.8 5.5 3.8 9s-1.3 6.5-3.8 9c-2.5-2.5-3.8-5.5-3.8-9S9.5 5.5 12 3Z"
          />
        }
        @case ('visibility_off') {
          <path d="M3 3l18 18" />
          <path
            d="M10.6 5.1A9.6 9.6 0 0 1 12 5c5 0 8.5 4.5 9.5 7-.4 1-1.2 2.3-2.3 3.5M6.6 6.6C4.6 8 3.2 10.1 2.5 12c1 2.5 4.5 7 9.5 7 1.9 0 3.6-.6 5-1.6"
          />
          <path d="M9.9 9.9a3 3 0 0 0 4.2 4.2" />
        }
        @default {
          <circle cx="12" cy="12" r="9" />
        }
      }
    </svg>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SymbolIconComponent {
  readonly name = input.required<SymbolIconName>();
}
