import {
  auctionHelperExportSource as exportSource,
  auctionHelperProfessionsSource as professionsSource,
  tradewrightProfessionsSource,
} from './testing/fixture-sources';

import {
  NormalizedProfessionSnapshot,
  NormalizedTalentExport,
  auctionHelperLuaProcessor,
} from './auction-helper-lua-adapters';

describe('AuctionHelper Lua adapters', () => {
  it('normalizes recipe outputs, reagents, and distinct crafting skill fields', () => {
    const result = auctionHelperLuaProcessor.process<NormalizedProfessionSnapshot>(
      'AuctionHelper_Professions.lua',
      professionsSource,
    );
    const recipe = result.data.characters[0]?.professions[0]?.recipes.find(
      (candidate) => candidate.recipeId === 12345,
    );

    expect(recipe).toMatchObject({
      recipeId: 12345,
      craftedItemId: 222437,
      outputQualityItemIds: [
        { quality: 1, itemId: 222437 },
        { quality: 2, itemId: 222438 },
      ],
      reagents: [
        {
          itemId: 210221,
          quality: 1,
          quantity: 3,
          slotIndex: 1,
          dataSlotIndex: 1,
          slotType: 'BASIC',
        },
        {
          itemId: 210222,
          quality: 2,
          quantity: 3,
          slotIndex: 1,
          dataSlotIndex: 1,
          slotType: 'BASIC',
        },
      ],
      maxQualityRequiredReagents: [
        { slotIndex: null, dataSlotIndex: 1, itemId: 210222, quantity: 3 },
      ],
      crafting: {
        baseDifficulty: 300,
        baseSkill: 100,
        bonusSkill: 25,
        requiredReagentSkillDelta: 40,
        lowerSkillThreshold: 200,
        upperSkillThreshold: 300,
        qualityThresholds: [100, 200, 300],
      },
    });
  });

  it('diagnoses missing item and skill associations without guessing', () => {
    const result = auctionHelperLuaProcessor.process<NormalizedProfessionSnapshot>(
      'AuctionHelper_Professions.lua',
      professionsSource,
    );

    expect(
      result.diagnostics.filter((item) => item.recipeId === 999).map((item) => item.code),
    ).toEqual(['CRAFTED_ITEM_MISSING', 'CRAFTING_SKILL_DATA_MISSING']);
  });

  it('converts exported child paths into normalized parent relationships', () => {
    const result = auctionHelperLuaProcessor.process<NormalizedProfessionSnapshot>(
      'AuctionHelper_Professions.lua',
      professionsSource,
    );

    expect(result.data.characters[0]?.professions[0]?.talents?.trees[0]?.tabs[0]?.nodes).toEqual(
      expect.arrayContaining([
        expect.objectContaining({
          nodeId: 101,
          name: 'Weaponsmithing',
          parentNodeIds: [],
          entries: [expect.objectContaining({ entryId: 201, name: 'Weaponsmithing' })],
        }),
        expect.objectContaining({ nodeId: 102, parentNodeIds: [101] }),
      ]),
    );
  });

  it('does not report missing output or difficulty for non-quality gathering recipes', () => {
    const result = auctionHelperLuaProcessor.process<NormalizedProfessionSnapshot>(
      'AuctionHelper_Professions.lua',
      professionsSource,
    );
    const gathering = result.data.characters[0]?.professions[0]?.recipes.find(
      (recipe) => recipe.recipeId === 1000,
    );

    expect(gathering).toMatchObject({
      recipeType: 4,
      supportsQualities: false,
      isGatheringRecipe: true,
      hasCraftingOperationInfo: false,
      craftedItemId: null,
    });
    expect(result.diagnostics.filter((item) => item.recipeId === 1000)).toEqual([]);
  });

  it('normalizes the separately exported talent payload wrapper', () => {
    const result = auctionHelperLuaProcessor.process<NormalizedTalentExport>(
      'AuctionHelper.lua',
      exportSource,
    );

    expect(result.data).toEqual({
      formatVersion: 1,
      exportFormat: 'AHCBOR1',
      scope: 'profession_talents',
      generatedAt: '2026-07-13T10:00:00Z',
      encodedPayload: 'AHCBOR1:eJwDAAAAAAE=',
    });
    expect(result.diagnostics).toEqual([]);
  });

  it('reads Tradewright files, with reagents saved only under slots', () => {
    const result = auctionHelperLuaProcessor.process<NormalizedProfessionSnapshot>(
      'Tradewright_Professions.lua',
      tradewrightProfessionsSource,
    );
    const recipe = result.data.characters[0]?.professions[0]?.recipes[0];

    expect(result.data.addonVersion).toBe('1.2.1');
    expect(recipe).toMatchObject({
      recipeId: 47150,
      craftedItemId: 193486,
      supportsQualities: true,
      reagents: [
        { itemId: 193208, quality: 1, quantity: 4, slotIndex: 1, slotType: '1' },
        { itemId: 193210, quality: 2, quantity: 4, slotIndex: 1, slotType: '1' },
      ],
      crafting: { baseDifficulty: 80, qualityThresholds: [40, 80] },
    });
    expect(result.diagnostics).toEqual([]);
  });

  it('reads the last export from Tradewright.lua', () => {
    const result = auctionHelperLuaProcessor.process<NormalizedTalentExport>(
      'Tradewright.lua',
      exportSource.replace('AuctionHelperLastExport', 'TradewrightLastExport'),
    );

    expect(result.data.encodedPayload).toBe('AHCBOR1:eJwDAAAAAAE=');
  });

  it('requires the exact registered filename and expected global', () => {
    expect(() => auctionHelperLuaProcessor.process('Other.lua', professionsSource)).toThrowError(
      /No registered addon adapter/,
    );
  });
});
