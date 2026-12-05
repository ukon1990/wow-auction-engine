# Documentation

Index of project documentation. Agents start at [`../AGENTS.md`](../AGENTS.md); humans set up their machine with
[`../README.md`](../README.md).

## Architecture and operations

- [Auction snapshot storage and query patterns](auction-snapshot-storage.md)
- [Dashboards](dashboards.md): table, definition schema, field catalogue, safe evaluation, API and routes
- [WoW Classic API reference](wow-classic-api.md): MoP Classic namespaces, retail-shaped auctions, commodity house, no professions, expansion ranges
- [WoW Forever API reference](wow-forever-api.md): namespaces, ruleset and house ids, synthetic house ids, catalogue keys, retail-only areas, rollout
- [Destroy value](destroy-value.md): disenchant, mill and prospect yields per group, sources, thresholds, SQL and endpoints
- [Addon data export](addon-data-export.md): per-house market and price history files, the per-region `index.json` and the nightly community file on S3 for the `Tradewright_Data` addon
- [Game maps and contributed item sources](game-maps.md): contrib tables, map pictures from wago.tools, minimap vs map art, contributed prices and auction deposits in crafting
- [Desktop app](desktop-app.md): the desktop shell, bridge commands, `Tradewright_Data` files, static S3 files, signed release manifests
- [Flyway reset/bootstrap runbook](flyway-reset-bootstrap-runbook.md)
- [Admin performance and database monitoring](admin-monitoring.md): server-side sampling, request and SQL timing,
  database storage view, mini monitor
- [Analytics](analytics.md): cookieless visitor counting, events, persisted server load, retention, privacy model
- [Production memory footprint and cost action criteria](production-memory-footprint.md)
- [Search database performance](performance/search-database-performance.md): profiling of auction, crafting and
  item detail queries, gaps and proposed fixes
- [AWS deployment and regional operations](../infra/README.md)

## Testing

- [Test strategy](architecture/testing.md): layers, base classes, required coverage, CI gates
- [Backend test performance](testing/api-test-performance.md): Spring context cache keys, keeping the suite fast
- [Frontend test runner](../frontend/docs/testing.md): Vitest through Angular's builder, IDE integration
- [Manual tests](manual-tests/README.md): report templates for the `gui-dogfood-test` and `multiuser-ui-test` skills

## Frontend design

- [Design system (Ethereal Arcana)](../frontend/Design.md): tokens, typography, layout, components
- Shared components: `frontend/ethereal-ui/` and its Storybook (`bun run start:storybook`, port 6006); catalog in
  [`.agents/skills/github-issue-work/ui-catalog.md`](../.agents/skills/github-issue-work/ui-catalog.md)

## Agents

- [Worker brief](agents/worker-brief.md): rules and gate for parallel worktree workers
- Skills: `.agents/skills/` (index in `AGENTS.md` → Skills); reviewer agents: `.cursor/agents/`

## Keeping these current

Update the doc in the same PR as the change it describes, and link new docs from this index. The docs reviewer
(`.cursor/agents/wae-review-docs.md`) checks this.
