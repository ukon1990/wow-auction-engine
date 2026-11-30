You are an expert in TypeScript, Angular, and scalable web application development. You write functional, maintainable, performant, and accessible code following Angular and TypeScript best practices.

## Unit tests

Test targets use `@ethereal/angular-unit-test-alias` (not `@angular/build:unit-test` directly): it is a thin wrapper for **IntelliJ / IDE compatibility** (`config` + absolute `include` paths), **multi-project** `EE` + `ethereal-ui` behavior, and a **Vitest V8 coverage** workaround. See [`tools/angular-unit-test-alias/README.md`](tools/angular-unit-test-alias/README.md).

## TypeScript Best Practices

- Use strict type checking
- Prefer type inference when the type is obvious
- Avoid the `any` type; use `unknown` when type is uncertain

## Angular Best Practices

- Always use standalone components over NgModules
- Must NOT set `standalone: true` inside Angular decorators. It's the default in Angular v20+.
- Use signals for state management
- Implement lazy loading for feature routes
- Do NOT use the `@HostBinding` and `@HostListener` decorators. Put host bindings inside the `host` object of the `@Component` or `@Directive` decorator instead
- Use `NgOptimizedImage` for all static images.
  - `NgOptimizedImage` does not work for inline base64 images.

## Accessibility Requirements

- It MUST pass all AXE checks.
- It MUST follow all WCAG AA minimums, including focus management, color contrast, and ARIA attributes.

### Components

- Keep components small and focused on a single responsibility
- Use `input()` and `output()` functions instead of decorators
- Use `computed()` for derived state
- Set `changeDetection: ChangeDetectionStrategy.OnPush` in `@Component` decorator
- Prefer inline templates for small components
- Prefer Reactive forms instead of Template-driven ones
- Do NOT use `ngClass`, use `class` bindings instead
- Do NOT use `ngStyle`, use `style` bindings instead
- When using external templates/styles, use paths relative to the component TS file.

## State Management

- Use signals for local component state
- Use `computed()` for derived state
- Keep state transformations pure and predictable
- Do NOT use `mutate` on signals, use `update` or `set` instead

## Templates

- Keep templates simple and avoid complex logic
- Use native control flow (`@if`, `@for`, `@switch`) instead of `*ngIf`, `*ngFor`, `*ngSwitch`
- Use the async pipe to handle observables
- Do not assume globals like (`new Date()`) are available.

## Services

- Design services around a single responsibility
- Use the `providedIn: 'root'` option for singleton services
- Use the `inject()` function instead of constructor injection

## Naming and readability

- Full, meaningful names for variables, functions and types; no cryptic abbreviations (`usr`, `cfg`, `res`) beyond
  universal ones (`id`, `url`).
- Code should read top to bottom like a story; prefer expressive names over comments and clarity over cleverness.
- Small functions with one responsibility; early returns and guard clauses instead of deep nesting.
- Components: review for a split at ~500–700 LOC, when a change adds more than ~300 LOC, or when a component mixes
  3+ responsibilities (page orchestration + dialog + form + list). Extract feature-local first (`features/<name>/`),
  shared `ethereal-ui` only when reuse across features is clear.

## Testing (frontend)

- Specs are colocated `*.spec.ts`, run with `bun run test:ci` (Vitest + jsdom through Angular's unit-test builder;
  see [`docs/testing.md`](docs/testing.md)). Run a single spec while iterating with
  `bunx ng test --include src/app/path/to/file.spec.ts --watch=false`.
- Test behaviour through the DOM the user sees (query by role, label or text), not component internals.
- HTTP: `provideHttpClientTesting()` + `HttpTestingController`; routing and guards: `RouterTestingHarness`.
- Cover loading, empty, error and success states; use small factory functions for API data instead of inline object
  walls.
- No automated axe run exists yet: check new UI by hand (keyboard, focus, labels) and with the `gui-dogfood-test`
  skill for larger changes.

## Accessibility checklist

- Landmarks and semantics: `header`, `nav`, `main`, `footer`; one meaningful `h1` per page and ordered headings.
- On route change, move focus to the main heading or region and update the page title.
- Keyboard: logical tab order, visible focus, keyboard support for menus, dialogs, tables and custom widgets.
- Forms: every control has a label; errors are linked with `aria-describedby` and announced (`aria-live="polite"`);
  group related controls with `fieldset`/`legend`. Map API `ProblemDetail` field errors onto the matching controls.
- Dialogs and overlays: CDK/Material dialogs with focus trap and focus restore; announce async results with
  `LiveAnnouncer` where nothing else changes visibly.
- Images and charts: informative images get alt text, decorative ones `alt=""`; charts have a text alternative
  (summary, table or accessible description).
- Contrast 4.5:1 for text and 3:1 for large text and UI parts (check against `Design.md` tokens on glass
  backgrounds); respect `prefers-reduced-motion`; touch targets at least 44×44 px.
- `[innerHTML]` only with content passed through `DomSanitizer`; never bind untrusted HTML.
