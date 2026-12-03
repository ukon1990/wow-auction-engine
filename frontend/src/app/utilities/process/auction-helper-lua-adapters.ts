import {
  AddonLuaAdapter,
  AddonLuaProcessor,
  AddonLuaResult,
  ProcessingDiagnostic,
} from './addon-lua-processor';
import { LuaValue } from './lua-assignment-processor';
import { normalizeTalentTab } from './profession-talent-tab-normalizer';

export type NormalizedReagent = Readonly<{
  itemId: number;
  quality: number | null;
  quantity: number | null;
  slotIndex: number | null;
  dataSlotIndex: number | null;
  slotType: string | null;
}>;

export type NormalizedRecipe = Readonly<{
  recipeId: number;
  name: string | null;
  learned: boolean | null;
  categoryId: number | null;
  recipeType: number | null;
  supportsQualities: boolean | null;
  isGatheringRecipe: boolean | null;
  isEnchantingRecipe: boolean | null;
  isSalvageRecipe: boolean | null;
  isRecraft: boolean | null;
  hasCraftingOperationInfo: boolean | null;
  craftedItemId: number | null;
  outputQualityItemIds: ReadonlyArray<{ quality: number | null; itemId: number }>;
  reagents: readonly NormalizedReagent[];
  maxQualityRequiredReagents: ReadonlyArray<{
    slotIndex: number | null;
    dataSlotIndex: number | null;
    itemId: number;
    quantity: number;
  }>;
  crafting: Readonly<{
    baseDifficulty: number | null;
    baseSkill: number | null;
    bonusSkill: number | null;
    requiredReagentSkillDelta: number | null;
    lowerSkillThreshold: number | null;
    upperSkillThreshold: number | null;
    qualityThresholds: readonly number[];
  }>;
}>;

export type NormalizedProfessionSnapshot = Readonly<{
  formatVersion: 1;
  addonVersion: string | null;
  characters: ReadonlyArray<{
    name: string;
    realm: string;
    guid: string | null;
    interfaceVersion: number | null;
    professions: ReadonlyArray<{
      skillLineId: number;
      activeSkillLineId: number | null;
      name: string | null;
      skillLevel: number | null;
      talents: Readonly<{
        trees: Array<{
          treeId: number;
          skillLineId: number;
          expansionId: number;
          name?: string;
          tabs: Array<{
            tabId: number;
            name?: string;
            description?: string;
            nodes: Array<{
              nodeId: number;
              name?: string;
              maxRanks?: number;
              requiredRank?: number;
              description?: string;
              parentNodeIds: number[];
              entries: Array<{
                entryId: number;
                name?: string;
                rankLimit?: number;
                description?: string;
              }>;
            }>;
          }>;
        }>;
        allocations: Array<{ nodeId: number; entryId: number; rank: number }>;
      }> | null;
      recipes: readonly NormalizedRecipe[];
    }>;
  }>;
}>;

export type NormalizedTalentExport = Readonly<{
  formatVersion: 1;
  exportFormat: string | null;
  scope: string | null;
  generatedAt: string | null;
  encodedPayload: string | null;
}>;

/**
 * The addon was renamed from AuctionHelper to Tradewright (1.0). Tradewright writes the same data under new
 * file and global names; folders from before the rename still use the old ones.
 */
export const PROFESSIONS_FILE_NAMES = [
  'Tradewright_Professions.lua',
  'AuctionHelper_Professions.lua',
];
export const CORE_FILE_NAMES = ['Tradewright.lua', 'AuctionHelper.lua'];
const PROFESSIONS_GLOBALS = ['TradewrightProfessionsDB', 'AuctionHelperProfessionsDB'];
const EXPORT_GLOBALS = ['TradewrightLastExport', 'AuctionHelperLastExport'];

export type SavedVariablesAddon = 'Tradewright' | 'AuctionHelper';

export function addonForFileName(fileName: string): SavedVariablesAddon | null {
  const name = fileName.toLowerCase();
  if (name.startsWith('tradewright')) return 'Tradewright';
  if (name.startsWith('auctionhelper')) return 'AuctionHelper';
  return null;
}

function firstRecord(
  assignments: Record<string, LuaValue>,
  names: readonly string[],
): Record<string, LuaValue> | null {
  const name = names.find((candidate) => isRecord(assignments[candidate]));
  return name ? record(assignments[name]) : null;
}

const professionsAdapter: AddonLuaAdapter<NormalizedProfessionSnapshot> = {
  id: 'auction-helper-professions-v1',
  fileNames: PROFESSIONS_FILE_NAMES,
  assignmentNames: PROFESSIONS_GLOBALS,
  canProcess: (_fileName, assignments) => firstRecord(assignments, PROFESSIONS_GLOBALS) !== null,
  normalize(fileName, assignments) {
    const root = firstRecord(assignments, PROFESSIONS_GLOBALS) ?? {};
    const diagnostics: ProcessingDiagnostic[] = [];
    const characters = values(root['characters'])
      .map(record)
      .map((character) => normalizeCharacter(character, fileName, diagnostics))
      .filter((value): value is NonNullable<typeof value> => value !== null);
    return {
      adapterId: this.id,
      fileName,
      diagnostics,
      data: {
        formatVersion: 1,
        addonVersion: text(root['addonVersion']),
        characters,
      },
    };
  },
};

const exportAdapter: AddonLuaAdapter<NormalizedTalentExport> = {
  id: 'auction-helper-export-v1',
  fileNames: CORE_FILE_NAMES,
  assignmentNames: EXPORT_GLOBALS,
  canProcess: (_fileName, assignments) => firstRecord(assignments, EXPORT_GLOBALS) !== null,
  normalize(fileName, assignments) {
    const root = firstRecord(assignments, EXPORT_GLOBALS) ?? {};
    const payload = text(root['payload']);
    return {
      adapterId: this.id,
      fileName,
      diagnostics: payload?.startsWith('AHCBOR1:')
        ? []
        : [
            {
              code: 'TALENT_EXPORT_MISSING',
              detail: 'The last addon export does not contain an AHCBOR1 payload.',
              fileName,
            },
          ],
      data: {
        formatVersion: 1,
        exportFormat: payload?.includes(':') ? payload.slice(0, payload.indexOf(':')) : null,
        scope: text(root['scope']),
        generatedAt: text(root['generatedAt']),
        encodedPayload: payload,
      },
    };
  },
};

export const auctionHelperLuaProcessor = new AddonLuaProcessor([professionsAdapter, exportAdapter]);

function normalizeCharacter(
  source: Record<string, LuaValue>,
  fileName: string,
  diagnostics: ProcessingDiagnostic[],
): NormalizedProfessionSnapshot['characters'][number] | null {
  const meta = record(source['meta']);
  const name = text(meta['name']);
  const realm = text(meta['realm']);
  if (!name || !realm) return null;
  const professions = values(source['professions'])
    .map(record)
    .map((profession) => normalizeProfession(profession, fileName, diagnostics))
    .filter((value): value is NonNullable<typeof value> => value !== null);
  return {
    name,
    realm,
    guid: text(meta['guid']),
    interfaceVersion: integer(record(meta['build'])['interfaceVersion']),
    professions,
  };
}

/** The recipes of a character's raw `professions` table. */
export function professionRecipes(professions: LuaValue | undefined): NormalizedRecipe[] {
  return values(professions).flatMap(
    (profession) => normalizeProfession(record(profession), '', [])?.recipes ?? [],
  );
}

function normalizeProfession(
  source: Record<string, LuaValue>,
  fileName: string,
  diagnostics: ProcessingDiagnostic[],
): NormalizedProfessionSnapshot['characters'][number]['professions'][number] | null {
  const skillLineId = integer(source['skillLineID']);
  if (skillLineId === null) return null;
  return {
    skillLineId,
    activeSkillLineId: integer(source['primarySpecializationSkillLineID']),
    name: text(source['professionName']) ?? text(source['currentLevelName']),
    skillLevel: integer(source['skillLevel']),
    talents: normalizeEmbeddedTalents(source),
    recipes: entries(source['recipes'])
      .map(([recipeKey, recipe]) =>
        normalizeRecipe(record(recipe), recipeKey, fileName, diagnostics),
      )
      .filter((value): value is NormalizedRecipe => value !== null),
  };
}

function normalizeRecipe(
  source: Record<string, LuaValue>,
  recipeKey: string,
  fileName: string,
  diagnostics: ProcessingDiagnostic[],
): NormalizedRecipe | null {
  const info = record(source['info']);
  const recipeId = firstInteger(
    source['skillLineAbilityID'],
    info['skillLineAbilityID'],
    integerValue(recipeKey),
    info['recipeID'],
  );
  if (recipeId === null) return null;
  const outputs = record(source['outputs']);
  const schematic = record(source['schematic']);
  const outputQualityItemIds = values(outputs['qualityVariants'])
    .map(record)
    .map((variant) => ({
      quality: firstCraftingQuality(variant['qualityIndex'], variant['quality']),
      itemId: integer(variant['itemID']),
    }))
    .filter(
      (variant): variant is { quality: number | null; itemId: number } => variant.itemId !== null,
    );
  const craftedItemId = firstInteger(
    schematic['outputItemID'],
    outputs['itemID'],
    record(outputs['raw'])['itemID'],
    outputQualityItemIds[0]?.itemId,
  );
  const crafting = record(source['crafting']);
  const qualityThresholds = values(crafting['qualityThresholds'])
    .map(number)
    .filter((value): value is number => value !== null);
  const supportsQualities = recipeSupportsQualities(info, qualityThresholds);
  const hasCraftingOperationInfo = boolean(schematic['hasCraftingOperationInfo']);
  const isGatheringRecipe = boolean(info['isGatheringRecipe']);
  const isEnchantingRecipe = boolean(info['isEnchantingRecipe']);
  const isSalvageRecipe = boolean(info['isSalvageRecipe']);
  const expectsItemOutput =
    isGatheringRecipe !== true &&
    isEnchantingRecipe !== true &&
    isSalvageRecipe !== true &&
    (boolean(info['hasSingleItemOutput']) === true || supportsQualities === true);
  if (craftedItemId === null && expectsItemOutput) {
    diagnostics.push({
      code: 'CRAFTED_ITEM_MISSING',
      detail: 'No crafted item ID was exported for this recipe; no association was inferred.',
      fileName,
      recipeId,
    });
  }
  const base = record(crafting['base']);
  const skillValues = {
    baseDifficulty: firstInteger(crafting['baseDifficulty'], base['baseDifficulty']),
    baseSkill: firstInteger(crafting['baseSkill'], base['baseSkill']),
    bonusSkill: firstInteger(crafting['bonusSkill'], base['bonusSkill']),
    requiredReagentSkillDelta: integer(crafting['requiredReagentSkillDelta']),
    lowerSkillThreshold: integer(base['lowerSkillThreshold']),
    upperSkillThreshold: firstInteger(base['upperSkillThreshold'], base['upperSkillTreshold']),
    qualityThresholds,
  };
  if (
    (supportsQualities === true || hasCraftingOperationInfo === true) &&
    skillValues.baseDifficulty === null &&
    skillValues.baseSkill === null &&
    skillValues.qualityThresholds.length === 0
  ) {
    diagnostics.push({
      code: 'CRAFTING_SKILL_DATA_MISSING',
      detail: 'No crafting difficulty or skill thresholds were exported for this recipe.',
      fileName,
      recipeId,
    });
  }
  return {
    recipeId,
    name: text(info['name']),
    learned: boolean(info['learned']),
    categoryId: integer(info['categoryID']),
    recipeType: firstInteger(schematic['recipeType'], outputs['recipeType']),
    supportsQualities,
    isGatheringRecipe,
    isEnchantingRecipe,
    isSalvageRecipe,
    isRecraft: firstBoolean(info['isRecraft'], schematic['isRecraft']),
    hasCraftingOperationInfo,
    craftedItemId,
    outputQualityItemIds,
    reagents: normalizeReagents(schematic, values(source['slots'])),
    maxQualityRequiredReagents: values(crafting['maxQualityRequiredReagents'])
      .map(record)
      .map((choice) => ({
        slotIndex: integer(choice['slotIndex']),
        dataSlotIndex: integer(choice['dataSlotIndex']),
        itemId: integer(record(choice['reagent'])['itemID']),
        quantity: integer(choice['quantity']),
      }))
      .filter(
        (
          choice,
        ): choice is {
          slotIndex: number | null;
          dataSlotIndex: number | null;
          itemId: number;
          quantity: number;
        } => choice.itemId !== null && choice.quantity !== null,
      ),
    crafting: skillValues,
  };
}

/** Tradewright (schema 11+) no longer saves the flag; only quality recipes have thresholds. */
function recipeSupportsQualities(
  info: Record<string, LuaValue>,
  qualityThresholds: readonly number[],
): boolean | null {
  const saved = boolean(info['supportsQualities']);
  if (saved !== null) return saved;
  return qualityThresholds.length > 0 ? true : null;
}

function firstInteger(...valuesToCheck: unknown[]): number | null {
  for (const value of valuesToCheck) {
    const parsed =
      typeof value === 'number'
        ? Number.isInteger(value)
          ? value
          : null
        : integer(value as LuaValue);
    if (parsed !== null) return parsed;
  }
  return null;
}

function firstCraftingQuality(...valuesToCheck: LuaValue[]): number | null {
  for (const value of valuesToCheck) {
    const quality = craftingQuality(value);
    if (quality !== null) return quality;
  }
  return null;
}

function firstBoolean(...valuesToCheck: LuaValue[]): boolean | null {
  for (const value of valuesToCheck) {
    const parsed = boolean(value);
    if (parsed !== null) return parsed;
  }
  return null;
}

function normalizeEmbeddedTalents(
  profession: Record<string, LuaValue>,
): NormalizedProfessionSnapshot['characters'][number]['professions'][number]['talents'] {
  const specializationTrees = values(profession['specializationTrees']).map(record);
  const primaryTree = record(profession['specializationTree']);
  if (specializationTrees.length === 0 && Object.keys(primaryTree).length > 0) {
    specializationTrees.push(primaryTree);
  }
  const allocations: Array<{ nodeId: number; entryId: number; rank: number }> = [];
  const trees = specializationTrees.flatMap((specialization) => {
    const configId = integer(specialization['configID']);
    const skillLineId = integer(specialization['skillLineID']);
    const expansionId = normalizedExpansionId(specialization);
    if (configId === null || skillLineId === null || expansionId === null) return [];
    const tabs = values(specialization['tabs']).flatMap((tabValue) => {
      const normalized = normalizeTalentTab(record(tabValue) as Record<string, unknown>);
      if (!normalized) return [];
      allocations.push(...normalized.allocations);
      return [
        {
          tabId: normalized.tabId,
          ...(normalized.name ? { name: normalized.name } : {}),
          ...(normalized.description ? { description: normalized.description } : {}),
          nodes: normalized.nodes.map((node) => ({
            nodeId: node.nodeId,
            ...(node.name ? { name: node.name } : {}),
            ...(node.maxRanks !== undefined ? { maxRanks: node.maxRanks } : {}),
            ...(node.requiredRank !== undefined ? { requiredRank: node.requiredRank } : {}),
            ...(node.description ? { description: node.description } : {}),
            parentNodeIds: [...node.parentNodeIds],
            entries: node.entries.map((entry) => ({
              entryId: entry.entryId,
              ...(entry.name ? { name: entry.name } : {}),
              ...(entry.rankLimit !== undefined ? { rankLimit: entry.rankLimit } : {}),
              ...(entry.description ? { description: entry.description } : {}),
            })),
          })),
        },
      ];
    });
    const name = text(specialization['tierName']);
    return [{ treeId: configId, skillLineId, expansionId, ...(name ? { name } : {}), tabs }];
  });
  return trees.length > 0 ? { trees, allocations } : null;
}

function normalizedExpansionId(specialization: Record<string, LuaValue>): number | null {
  const wowExpansionId = integer(specialization['expansionID']);
  if (wowExpansionId !== null) return wowExpansionId + 1;
  const tierName = text(specialization['tierName'])?.toLowerCase();
  if (tierName?.includes('midnight')) return 12;
  if (tierName?.includes('khaz algar')) return 11;
  if (tierName?.includes('dragon isles')) return 10;
  return null;
}

function normalizeReagents(
  schematic: Record<string, LuaValue>,
  enrichedSlots: LuaValue[],
): NormalizedReagent[] {
  const result: NormalizedReagent[] = [];
  const qualityByItemId = new Map<number, number>();
  enrichedSlots
    .flatMap((slot) => values(record(slot)['reagents']))
    .forEach((reagentValue) => {
      const reagent = record(reagentValue);
      const itemId = integer(reagent['itemID']);
      const quality = craftingQuality(reagent['quality']);
      if (itemId !== null && quality !== null) qualityByItemId.set(itemId, quality);
    });
  // Tradewright (schema 11+) saves the reagent slots only under `slots`, not in the schematic.
  const schematicSlots = values(schematic['reagentSlotSchematics']);
  const slots = schematicSlots.length > 0 ? schematicSlots : enrichedSlots;
  slots.forEach((slotValue, slotOffset) => {
    const slot = record(slotValue);
    values(slot['reagents']).forEach((reagentValue) => {
      const reagent = record(reagentValue);
      const itemId = integer(reagent['itemID']);
      if (itemId === null) return;
      result.push({
        itemId,
        quality: craftingQuality(reagent['quality']) ?? qualityByItemId.get(itemId) ?? null,
        quantity: integer(reagent['quantityRequired']) ?? integer(slot['quantityRequired']),
        slotIndex: integer(slot['slotIndex']) ?? slotOffset + 1,
        dataSlotIndex: integer(slot['dataSlotIndex']),
        slotType:
          text(slot['reagentType']) ??
          text(slot['slotType']) ??
          number(slot['reagentType'])?.toString() ??
          number(slot['dataSlotType'])?.toString() ??
          null,
      });
    });
  });
  return result;
}

function values(value: LuaValue | undefined): LuaValue[] {
  if (Array.isArray(value)) return value;
  return isRecord(value) ? Object.values(value) : [];
}

function entries(value: LuaValue | undefined): Array<[string, LuaValue]> {
  if (Array.isArray(value)) return value.map((item, index) => [String(index + 1), item]);
  return isRecord(value) ? Object.entries(value) : [];
}

function record(value: LuaValue | undefined): Record<string, LuaValue> {
  return isRecord(value) ? value : {};
}

function isRecord(value: LuaValue | undefined): value is Record<string, LuaValue> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function text(value: LuaValue | undefined): string | null {
  return typeof value === 'string' ? value : null;
}

function number(value: LuaValue | undefined): number | null {
  return typeof value === 'number' && Number.isFinite(value) ? value : null;
}

function integer(value: LuaValue | undefined): number | null {
  const result = number(value);
  return result !== null && Number.isInteger(result) ? result : null;
}

function integerValue(value: string): number | null {
  const result = Number(value);
  return Number.isInteger(result) ? result : null;
}

function craftingQuality(value: LuaValue | undefined): number | null {
  const result = integer(value);
  return result !== null && result >= 1 && result <= 10 ? result : null;
}

function boolean(value: LuaValue | undefined): boolean | null {
  return typeof value === 'boolean' ? value : null;
}

export type AuctionHelperProcessingResult =
  AddonLuaResult<NormalizedProfessionSnapshot> | AddonLuaResult<NormalizedTalentExport>;
