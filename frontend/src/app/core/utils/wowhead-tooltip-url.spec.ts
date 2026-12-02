import {
  getWowheadPageUrl,
  getWowheadTooltipUrl,
  wowheadLocaleFromBlizzardLocale,
} from './wowhead-tooltip-url';

describe('getWowheadTooltipUrl', () => {
  it('builds retail item URL with locale', () => {
    expect(getWowheadTooltipUrl('retail', 19019, 'item', 'en')).toBe(
      'https://nether.wowhead.com/tooltip/item/19019?dataEnv=1&locale=en',
    );
  });

  it('uses the Forever and Mists Classic sections', () => {
    expect(getWowheadTooltipUrl('forever', 123, 'spell', 'de')).toBe(
      'https://nether.wowhead.com/forever/tooltip/spell/123?locale=de',
    );
    expect(getWowheadTooltipUrl('classic', 2589, 'item', 'en')).toBe(
      'https://nether.wowhead.com/mop-classic/tooltip/item/2589?dataEnv=15&locale=en',
    );
  });
});

describe('getWowheadPageUrl', () => {
  it('links to the realm game version', () => {
    expect(getWowheadPageUrl('retail', 19019)).toBe('https://www.wowhead.com/item=19019');
    expect(getWowheadPageUrl('forever', 2589)).toBe('https://www.wowhead.com/forever/item=2589');
    expect(getWowheadPageUrl(undefined, 1, 'npc')).toBe('https://www.wowhead.com/npc=1');
  });
});

describe('wowheadLocaleFromBlizzardLocale', () => {
  it('maps en_US to en', () => {
    expect(wowheadLocaleFromBlizzardLocale('en_US')).toBe('en');
  });

  it('defaults to en when undefined', () => {
    expect(wowheadLocaleFromBlizzardLocale(undefined)).toBe('en');
  });
});
