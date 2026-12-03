import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, inject, input, output, signal } from '@angular/core';
import { AddonDataApiService, RecipeProposal, RecipeProposalDetail } from '@api/generated';
import { ToastService } from '@core/services/toast.service';
import { gameVersionOptions } from '@core/utils/forever-realm';
import { SORT_TABLE, type SortColumns } from '@shared/sort-table/sort-table';
import { firstValueFrom, Observable } from 'rxjs';

type ProposalGameVersion = RecipeProposalDetail['gameVersion'];

const DIFFERS_IN: Record<RecipeProposal.DiffersInEnum, string> = {
  missing: $localize`:@@admin.recipes.proposals.differs.missing:Missing in catalogue`,
  reagents: $localize`:@@admin.recipes.proposals.differs.reagents:Reagents`,
  outputs: $localize`:@@admin.recipes.proposals.differs.outputs:Outputs`,
  qualityThresholds: $localize`:@@admin.recipes.proposals.differs.qualityThresholds:Quality thresholds`,
  skill: $localize`:@@admin.recipes.proposals.differs.skill:Skill`,
};

/** Contributed recipes that differ from the catalogue; the admin applies one as an override or dismisses it. */
@Component({
  selector: 'app-admin-recipe-proposals',
  imports: [DatePipe, SORT_TABLE],
  template: `
    <div class="grid gap-4">
      <div class="overflow-x-auto rounded-md border border-white/10">
        <table
          class="min-w-full divide-y divide-white/10 text-sm"
          [appSortTable]="proposals()"
          [sortColumns]="columns"
          sortBy="players"
          #table="sortTable"
        >
          <caption class="sr-only" i18n="@@admin.recipes.proposals.caption">
            Recipe proposals
          </caption>
          <thead class="bg-surface-container-high text-left ee-label text-outline">
            <tr>
              <th class="px-3 py-2" appSortHeader="recipe" i18n="@@admin.recipes.proposals.recipe">
                Recipe
              </th>
              <th
                class="px-3 py-2"
                appSortHeader="differsIn"
                i18n="@@admin.recipes.proposals.differsIn"
              >
                Differs in
              </th>
              <th
                class="px-3 py-2 text-right"
                appSortHeader="players"
                i18n="@@admin.recipes.proposals.players"
              >
                Players
              </th>
              <th
                class="px-3 py-2"
                appSortHeader="agreement"
                i18n="@@admin.recipes.proposals.agreement"
              >
                Agreement
              </th>
              <th
                class="px-3 py-2"
                appSortHeader="lastReported"
                i18n="@@admin.recipes.proposals.lastReported"
              >
                Last reported
              </th>
            </tr>
          </thead>
          <tbody class="divide-y divide-white/5">
            @for (proposal of table.rows(); track proposal.recipeId) {
              <tr [class.bg-white/5]="proposal.recipeId === detail()?.recipeId">
                <td class="px-3 py-2">
                  <button
                    type="button"
                    class="min-h-11 text-left font-semibold text-primary hover:underline"
                    [attr.aria-pressed]="proposal.recipeId === detail()?.recipeId"
                    (click)="open(proposal.recipeId)"
                  >
                    {{ proposal.name }}
                    <span class="ee-data text-outline">#{{ proposal.recipeId }}</span>
                  </button>
                </td>
                <td class="px-3 py-2 text-on-surface">{{ differsIn(proposal) }}</td>
                <td class="px-3 py-2 text-right ee-data">{{ proposal.players }}</td>
                <td class="px-3 py-2 text-outline">{{ agreement(proposal) }}</td>
                <td class="px-3 py-2 ee-data">{{ proposal.lastReported | date: 'd MMM' }}</td>
              </tr>
            } @empty {
              <tr>
                <td
                  class="px-3 py-6 text-center text-outline"
                  colspan="5"
                  i18n="@@admin.recipes.proposals.empty"
                >
                  No open proposals for this game version.
                </td>
              </tr>
            }
          </tbody>
        </table>
      </div>

      @if (detail(); as proposal) {
        <section
          class="grid gap-3 rounded-md border border-white/10 p-4"
          aria-labelledby="admin-recipe-proposal-title"
        >
          <div class="flex flex-wrap items-baseline justify-between gap-2">
            <h3 id="admin-recipe-proposal-title" class="font-semibold text-on-surface">
              {{ proposal.name }} · {{ versionLabel() }}
            </h3>
            <span class="ee-data text-outline" i18n="@@admin.recipes.proposals.reportedBy">
              Players reporting from the game client: {{ proposal.players }}
            </span>
          </div>
          <div class="overflow-x-auto">
            <table class="min-w-full divide-y divide-white/10 text-sm">
              <thead class="bg-surface-container-high text-left ee-label text-outline">
                <tr>
                  <th class="px-3 py-2" i18n="@@admin.recipes.compare.field">Field</th>
                  <th class="px-3 py-2" i18n="@@admin.recipes.proposals.catalogue">Catalogue</th>
                  <th class="px-3 py-2" i18n="@@admin.recipes.proposals.gameClient">Game client</th>
                  <th class="px-3 py-2 text-right" i18n="@@admin.recipes.proposals.players">
                    Players
                  </th>
                </tr>
              </thead>
              <tbody class="divide-y divide-white/5">
                @for (field of proposal.fields; track field.field) {
                  <tr>
                    <th class="px-3 py-2 text-left font-semibold text-on-surface">
                      {{ field.field }}
                    </th>
                    <td class="px-3 py-2 ee-data text-outline line-through">
                      {{ field.catalogue ?? '—' }}
                    </td>
                    <td class="px-3 py-2 ee-data text-on-surface">{{ field.reported }}</td>
                    <td class="px-3 py-2 text-right ee-data">{{ field.players }}</td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
          <div class="flex flex-wrap gap-3">
            <button
              type="button"
              class="admin-primary-button"
              [disabled]="busy()"
              (click)="apply(proposal)"
              i18n="@@admin.recipes.proposals.apply"
            >
              Apply as override
            </button>
            <button
              type="button"
              class="admin-secondary-button"
              [disabled]="busy()"
              (click)="dismiss(proposal)"
              i18n="@@admin.recipes.proposals.dismiss"
            >
              Dismiss
            </button>
          </div>
          <p class="ee-data text-outline" i18n="@@admin.recipes.proposals.note">
            Apply writes an override for {{ versionLabel() }} only, with the existing override
            tools. Nothing is applied by itself. A dismissed proposal returns only if the reported
            values change.
          </p>
        </section>
      }
    </div>
  `,
  styleUrl: './recipes.page.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AdminRecipeProposalsComponent {
  private readonly api = inject(AddonDataApiService);
  private readonly toast = inject(ToastService);

  readonly proposals = input.required<readonly RecipeProposal[]>();
  readonly gameVersion = input.required<ProposalGameVersion>();
  /** A proposal was applied or dismissed; the page reloads the proposals and the recipes. */
  readonly changed = output<void>();

  protected readonly detail = signal<RecipeProposalDetail | null>(null);
  protected readonly busy = signal(false);
  protected readonly columns: SortColumns<RecipeProposal> = {
    recipe: (proposal) => proposal.name,
    differsIn: (proposal) => this.differsIn(proposal),
    players: (proposal) => proposal.players,
    agreement: (proposal) => proposal.agreeing / proposal.players,
    lastReported: (proposal) => Date.parse(proposal.lastReported),
  };

  protected versionLabel(): string {
    return gameVersionOptions().find(({ id }) => id === this.gameVersion())?.label ?? '';
  }

  protected differsIn(proposal: RecipeProposal): string {
    return proposal.differsIn.map((part) => DIFFERS_IN[part]).join(', ');
  }

  protected agreement({ players, agreeing }: RecipeProposal): string {
    if (players === 1) return $localize`:@@admin.recipes.proposals.onePlayer:○ 1 player`;
    return agreeing === players
      ? $localize`:@@admin.recipes.proposals.allAgree:● All agree`
      : $localize`:@@admin.recipes.proposals.someAgree:◐ ${agreeing}:agreeing: of ${players}:players:`;
  }

  protected async open(recipeId: number): Promise<void> {
    const detail = await this.run(this.api.getRecipeProposal(this.gameVersion(), recipeId));
    if (detail) this.detail.set(detail);
  }

  protected async apply(proposal: RecipeProposalDetail): Promise<void> {
    const confirmed = window.confirm(
      $localize`:@@admin.recipes.proposals.applyConfirm:Write the game client values of ${proposal.name}:name: as a recipe override for ${this.versionLabel()}:version:?`,
    );
    if (confirmed)
      await this.settle(this.api.applyRecipeProposal(this.gameVersion(), proposal.recipeId));
  }

  protected async dismiss(proposal: RecipeProposalDetail): Promise<void> {
    const confirmed = window.confirm(
      $localize`:@@admin.recipes.proposals.dismissConfirm:Dismiss the proposal for ${proposal.name}:name:? It returns only if the reported values change.`,
    );
    if (confirmed)
      await this.settle(this.api.dismissRecipeProposal(this.gameVersion(), proposal.recipeId));
  }

  private async settle(request: Observable<unknown>): Promise<void> {
    if ((await this.run(request)) === undefined) return;
    this.detail.set(null);
    this.changed.emit();
  }

  /** The response, null for an empty one, or undefined after a failure (shown as a toast). */
  private async run<T>(request: Observable<T>): Promise<T | null | undefined> {
    this.busy.set(true);
    try {
      return (await firstValueFrom(request, { defaultValue: null })) ?? null;
    } catch {
      this.toast.error($localize`:@@admin.recipes.proposals.error:Recipe proposal request failed.`);
      return undefined;
    } finally {
      this.busy.set(false);
    }
  }
}
