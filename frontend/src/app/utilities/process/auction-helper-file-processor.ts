import {
  NormalizedAuctionHelperProfessionData,
  NormalizedAuctionHelperRecipe,
  NormalizedAuctionHelperReagentSlot,
  NormalizedAuctionHelperTalents,
} from '@api/generated';

import { ProcessingDiagnostic } from './addon-lua-processor';
import {
  NormalizedProfessionSnapshot,
  NormalizedRecipe,
  NormalizedTalentExport,
  PROFESSIONS_FILE_NAMES,
  addonForFileName,
  auctionHelperLuaProcessor,
} from './auction-helper-lua-adapters';
import { decodeAuctionHelperTalentExport } from './auction-helper-talent-decoder';
import { boundedDescription, boundedName } from './normalized-string-bounds';

export type AuctionHelperLocalPreview = Readonly<{
  payload: NormalizedAuctionHelperProfessionData;
  diagnostics: readonly ProcessingDiagnostic[];
  charactersFound: number;
  professionsFound: number;
  recipesFound: number;
}>;

export async function processAuctionHelperFiles(
  files: readonly File[],
  region: string,
): Promise<AuctionHelperLocalPreview> {
  const professionsFile = files.find((file) =>
    PROFESSIONS_FILE_NAMES.some((name) => name.toLowerCase() === file.name.toLowerCase()),
  );
  if (!professionsFile) {
    throw new Error(
      'Tradewright_Professions.lua (or AuctionHelper_Professions.lua) is required to create a profession import.',
    );
  }
  if (!region.trim()) throw new Error('Region is required.');
  const processed: Array<{ file: File; source: string; sha256: string }> = [];
  for (const file of files) {
    const bytes = await file.arrayBuffer();
    processed.push({
      file,
      source: new TextDecoder('utf-8', { fatal: true }).decode(bytes),
      sha256: await sha256(bytes),
    });
  }
  const results = processed.map(({ file, source }) =>
    auctionHelperLuaProcessor.process(file.name, source),
  );
  const professionResult = results.find(
    (result) => result.adapterId === 'auction-helper-professions-v1',
  );
  const snapshot = professionResult?.data as NormalizedProfessionSnapshot | undefined;
  const characters = snapshot?.characters ?? [];
  const gameVersion = detectGameVersion(characters.map((character) => character.interfaceVersion));
  const hasEmbeddedTalents = characters.some((character) =>
    character.professions.some((profession) => profession.talents !== null),
  );
  const diagnostics = results.flatMap((result) =>
    hasEmbeddedTalents
      ? result.diagnostics.filter((diagnostic) => diagnostic.code !== 'TALENT_EXPORT_MISSING')
      : result.diagnostics,
  );
  const talentResult = results.find((result) => result.adapterId === 'auction-helper-export-v1');
  const decodedTalents = decodeTalentResult(talentResult, diagnostics);
  const payload: NormalizedAuctionHelperProfessionData = {
    contractVersion: 1,
    source: {
      addon: addonForFileName(professionsFile.name) ?? 'Tradewright',
      gameVersion,
      ...(snapshot?.addonVersion ? { addonVersion: snapshot.addonVersion } : {}),
      processorVersion: '1',
      files: processed.map(({ file, sha256: hash }) => ({ fileName: file.name, sha256: hash })),
    },
    characters: characters.map((character) => ({
      characterKey: `${region.toLowerCase()}:${character.guid ?? `${character.name}-${character.realm}`}`,
      name: character.name,
      realm: character.realm,
      region: region.toLowerCase(),
      professions: character.professions.map((profession) => ({
        professionId: profession.skillLineId,
        skillLineId: profession.skillLineId,
        ...(profession.activeSkillLineId !== null
          ? { activeSkillLineId: profession.activeSkillLineId }
          : {}),
        name: profession.name ?? String(profession.skillLineId),
        ...(profession.skillLevel !== null ? { skillLevel: profession.skillLevel } : {}),
        recipes: profession.recipes.map(toApiRecipe),
        ...talentsForProfession(profession.talents, decodedTalents, profession.skillLineId),
      })),
    })),
  };
  return {
    payload,
    diagnostics: aggregateDiagnostics(diagnostics),
    charactersFound: characters.length,
    professionsFound: characters.reduce(
      (total, character) => total + character.professions.length,
      0,
    ),
    recipesFound: characters.reduce(
      (total, character) =>
        total +
        character.professions.reduce(
          (professionTotal, profession) => professionTotal + profession.recipes.length,
          0,
        ),
      0,
    ),
  };
}

type AddonGameVersion = NonNullable<NormalizedAuctionHelperProfessionData['source']['gameVersion']>;

/** Retail is interface 120000–129999, WoW Forever 16000–16999; anything else (Classic) is refused. */
function gameVersionOfInterface(interfaceVersion: number | null): AddonGameVersion | null {
  if (interfaceVersion === null) return null;
  if (interfaceVersion >= 120000 && interfaceVersion < 130000) return 'retail';
  if (interfaceVersion >= 16000 && interfaceVersion < 17000) return 'forever';
  return null;
}

/** Error messages (codes) the pages translate with `gameVersionErrorMessage`. */
export const GAME_VERSION_ERRORS = {
  missing: 'GAME_VERSION_MISSING',
  unsupported: 'GAME_VERSION_UNSUPPORTED',
  mixed: 'GAME_VERSION_MIXED',
} as const;

/** The one game version all characters were scanned in; throws when a build is missing, unknown or mixed. */
export function detectGameVersion(interfaceVersions: readonly (number | null)[]): AddonGameVersion {
  if (!interfaceVersions.length || interfaceVersions.includes(null)) {
    throw new Error(GAME_VERSION_ERRORS.missing);
  }
  const versions = new Set(interfaceVersions.map(gameVersionOfInterface));
  if (versions.has(null)) {
    throw new Error(GAME_VERSION_ERRORS.unsupported);
  }
  if (versions.size > 1) {
    throw new Error(GAME_VERSION_ERRORS.mixed);
  }
  return [...versions][0]!;
}

function decodeTalentResult(
  talentResult: ReturnType<typeof auctionHelperLuaProcessor.process> | undefined,
  diagnostics: ProcessingDiagnostic[],
): ReturnType<typeof decodeAuctionHelperTalentExport> | null {
  if (!talentResult) return null;
  const talent = talentResult.data as NormalizedTalentExport;
  if (!talent.encodedPayload) return null;
  try {
    return decodeAuctionHelperTalentExport(talent.encodedPayload, talent.scope);
  } catch (cause) {
    diagnostics.push({
      code:
        cause instanceof Error && cause.message.startsWith('Unsupported')
          ? 'TALENT_SCOPE_UNSUPPORTED'
          : 'TALENT_EXPORT_INVALID',
      detail: cause instanceof Error ? cause.message : 'Unable to decode talent export.',
      fileName: talentResult.fileName,
    });
    return null;
  }
}

function aggregateDiagnostics(
  diagnostics: readonly ProcessingDiagnostic[],
): ProcessingDiagnostic[] {
  const groups = new Map<string, { first: ProcessingDiagnostic; count: number }>();
  diagnostics.forEach((diagnostic) => {
    const key = `${diagnostic.fileName}\u0000${diagnostic.code}\u0000${diagnostic.detail}`;
    const current = groups.get(key);
    if (current) current.count += 1;
    else groups.set(key, { first: diagnostic, count: 1 });
  });
  return [...groups.values()].slice(0, 100).map(({ first, count }) => ({
    ...first,
    ...(count > 1 ? { detail: `${first.detail} (${count} occurrences)` } : {}),
  }));
}

export function toApiRecipe(recipe: NormalizedRecipe): NormalizedAuctionHelperRecipe {
  const reagentSlots = toReagentSlots(recipe);
  return {
    recipeId: recipe.recipeId,
    name: recipe.name ?? String(recipe.recipeId),
    learned: recipe.learned ?? false,
    ...optionalNullable('recipeType', recipe.recipeType),
    ...optionalBoolean('supportsQualities', recipe.supportsQualities),
    ...optionalBoolean('isGatheringRecipe', recipe.isGatheringRecipe),
    ...optionalBoolean('isEnchantingRecipe', recipe.isEnchantingRecipe),
    ...optionalBoolean('isSalvageRecipe', recipe.isSalvageRecipe),
    ...optionalBoolean('isRecraft', recipe.isRecraft),
    ...optionalBoolean('hasCraftingOperationInfo', recipe.hasCraftingOperationInfo),
    ...optionalNullable('craftedItemId', recipe.craftedItemId),
    qualityOutputItemIds: recipe.outputQualityItemIds.flatMap((output) =>
      output.quality === null ? [] : [{ quality: output.quality, itemId: output.itemId }],
    ),
    ...craftingSkillFields(recipe),
    qualityThresholds: [...recipe.crafting.qualityThresholds],
    reagentSlots,
    maxQualityRequiredReagents: recipe.maxQualityRequiredReagents
      .filter((choice) => isApplicableReagentChoice(choice, reagentSlots))
      .map((choice) => ({
        ...optionalNullable('slotIndex', choice.slotIndex),
        ...optionalNullable('dataSlotIndex', choice.dataSlotIndex),
        itemId: choice.itemId,
        quantity: choice.quantity,
      })),
  };
}

function toReagentSlots(recipe: NormalizedRecipe): NormalizedAuctionHelperReagentSlot[] {
  const slots = new Map<string, NormalizedAuctionHelperReagentSlot>();
  for (const reagent of recipe.reagents) {
    if (reagent.quantity === null || reagent.quantity <= 0) continue;
    const slotIndex = reagent.slotIndex ?? 0;
    const quantity = reagent.quantity;
    const key = `${slotIndex}:${reagent.dataSlotIndex ?? ''}:${reagent.slotType ?? ''}:${quantity}`;
    const slot = slots.get(key) ?? {
      slotIndex,
      ...optionalNullable('dataSlotIndex', reagent.dataSlotIndex),
      ...(reagent.slotType ? { slotType: reagent.slotType } : {}),
      quantity,
      reagents: [],
    };
    slot.reagents.push({
      itemId: reagent.itemId,
      ...optionalNullable('quality', reagent.quality),
      quantity,
    });
    slots.set(key, slot);
  }
  return [...slots.values()];
}

function craftingSkillFields(recipe: NormalizedRecipe) {
  return {
    ...optionalNullable('baseDifficulty', recipe.crafting.baseDifficulty),
    ...optionalNullable('baseSkill', recipe.crafting.baseSkill),
    ...optionalNullable('bonusSkill', recipe.crafting.bonusSkill),
    ...optionalNullable('requiredReagentSkillDelta', recipe.crafting.requiredReagentSkillDelta),
    ...optionalNullable('lowerSkillThreshold', recipe.crafting.lowerSkillThreshold),
    ...optionalNullable('upperSkillThreshold', recipe.crafting.upperSkillThreshold),
  };
}

function isApplicableReagentChoice(
  choice: NormalizedRecipe['maxQualityRequiredReagents'][number],
  reagentSlots: readonly NormalizedAuctionHelperReagentSlot[],
): boolean {
  if (choice.quantity <= 0) return false;
  return reagentSlots.some(
    (slot) =>
      (choice.slotIndex === null || slot.slotIndex === choice.slotIndex) &&
      (choice.dataSlotIndex === null || slot.dataSlotIndex === choice.dataSlotIndex) &&
      slot.reagents.some((reagent) => reagent.itemId === choice.itemId),
  );
}

function optionalNullable<Key extends string, Value>(
  key: Key,
  value: Value | null,
): Partial<Record<Key, Value>> {
  return value === null ? {} : ({ [key]: value } as Record<Key, Value>);
}

function optionalBoolean<K extends string>(
  key: K,
  value: boolean | null,
): Partial<Record<K, boolean>> {
  return value === null ? {} : ({ [key]: value } as Record<K, boolean>);
}

type LocalTalentSnapshot = Readonly<{
  trees: ReadonlyArray<{
    treeId: number;
    skillLineId: number;
    expansionId: number;
    name?: string | null;
    tabs: ReadonlyArray<{
      tabId: number;
      name?: string | null;
      description?: string | null;
      nodes: ReadonlyArray<{
        nodeId: number;
        name?: string | null;
        maxRanks?: number | null;
        requiredRank?: number | null;
        description?: string | null;
        parentNodeIds: readonly number[];
        entries: ReadonlyArray<{
          entryId: number;
          name?: string | null;
          rankLimit?: number | null;
          description?: string | null;
        }>;
      }>;
    }>;
  }>;
  allocations: ReadonlyArray<{ nodeId: number; entryId: number; rank: number }>;
}>;

function talentsForProfession(
  embeddedTalents: LocalTalentSnapshot | null,
  decoded: ReturnType<typeof decodeAuctionHelperTalentExport> | null,
  skillLineId: number,
): { talents?: NormalizedAuctionHelperTalents } {
  if (embeddedTalents) return { talents: toApiTalents(embeddedTalents) };
  const profession = decoded?.professions.find(
    (candidate) => candidate.skillLineId === skillLineId,
  );
  if (!profession) return {};
  return { talents: toApiTalents(profession) };
}

function toApiTalents(talents: LocalTalentSnapshot): NormalizedAuctionHelperTalents {
  return {
    trees: talents.trees.map((tree) => ({
      treeId: tree.treeId,
      skillLineId: tree.skillLineId,
      expansionId: tree.expansionId,
      ...(boundedName(tree.name) ? { name: boundedName(tree.name) } : {}),
      tabs: tree.tabs.map((tab) => ({
        tabId: tab.tabId,
        ...(boundedName(tab.name) ? { name: boundedName(tab.name) } : {}),
        ...(boundedDescription(tab.description)
          ? { description: boundedDescription(tab.description) }
          : {}),
        nodes: tab.nodes.map((node) => ({
          nodeId: node.nodeId,
          ...(boundedName(node.name) ? { name: boundedName(node.name) } : {}),
          ...(node.maxRanks != null && node.maxRanks > 0 ? { maxRanks: node.maxRanks } : {}),
          ...(node.requiredRank != null ? { requiredRank: node.requiredRank } : {}),
          ...(boundedDescription(node.description)
            ? { description: boundedDescription(node.description) }
            : {}),
          parentNodeIds: [...node.parentNodeIds],
          entries: node.entries.map((entry) => {
            const rankLimit = entry.rankLimit ?? node.maxRanks;
            return {
              entryId: entry.entryId,
              ...(boundedName(entry.name) ? { name: boundedName(entry.name) } : {}),
              ...(rankLimit != null && rankLimit > 0 ? { rankLimit } : {}),
              ...(boundedDescription(entry.description)
                ? { description: boundedDescription(entry.description) }
                : {}),
            };
          }),
        })),
      })),
    })),
    allocations: talents.allocations.map((allocation) => ({ ...allocation })),
  };
}

async function sha256(bytes: ArrayBuffer): Promise<string> {
  const digest = await crypto.subtle.digest('SHA-256', bytes);
  return [...new Uint8Array(digest)].map((byte) => byte.toString(16).padStart(2, '0')).join('');
}
