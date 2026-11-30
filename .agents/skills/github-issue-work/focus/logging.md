# Logging & observability

Pass to **backend workers**, **frontend workers** (SSR server in `frontend/src/server.ts` and `frontend/src/server/`),
and **maintainability reviewer** when routes, API calls, sync jobs or request handling change.

Goal: enough structured logs to see what was requested, which API calls and sync jobs ran and what failed, tied
together by a **correlation ID** via **MDC**, without logging tokens or user secrets.

## Correlation ID (as implemented)

- Headers: `X-Correlation-ID` and `X-Client-Session-ID` (canonical UUIDs only; anything else is ignored).
  Frontend constants: `frontend/src/request-identifiers.ts`; backend: `interceptor/RequestCorrelationFilter.kt`.
- The browser/SSR side sends both headers on API calls; the SSR server's `/api` proxy forwards them.
- `RequestCorrelationFilter` (highest precedence) validates or generates `correlationId`, stores `correlationId` and
  `clientSessionId` in **SLF4J MDC**, echoes them on the response, clears MDC at request start and restores the
  previous MDC in `finally`.
- Outbound `WebClient` calls (Blizzard, TSM) propagate the same ids through `correlationHeadersFilter()`.
- Background jobs set their own MDC keys (for example `adminJobId` in `AdminProfessionSyncService`); keep that
  pattern for new long-running jobs and clear the keys when the job ends.

Add domain keys only when useful (`region`, `connectedRealmId`, `itemId`): ids only, low cardinality.

## SSR server (`frontend/src/server.ts`)

- Proxy timing and failures go through `logApiProxyTimingSafe` / `logApiProxyFailureSafe`; process-level errors
  through `frontend/src/server/server-log.ts` (`formatErrorForLogSafe`). Reuse these; don't add ad-hoc `console.log`.
- Never log cookies, `Authorization` headers, Cognito tokens, `WAE_AUTH_SESSION_SECRET`, or request bodies from
  `/auth/*`.
- On proxy error, log the correlation id and error class, not the full stack at info level.

## Backend (`backend/`)

- New endpoints are covered by `RequestCorrelationFilter` automatically; don't build a second request filter.
- **Service boundaries**: log business failures at WARN/ERROR; MDC already carries `correlationId`.
- **Sync and scheduled jobs**: one INFO line per run with counts (realms, auctions, items processed) and duration;
  failures at ERROR with the job name and region. Never log full Blizzard/TSM payloads.
- **Controllers**: thin — no per-method log spam.
- Use SLF4J (`LoggerFactory` / `KotlinLogging`) — no `println`.

## Never log

Passwords, Cognito access/refresh/id tokens, session cookies, `BLIZZARD_CLIENT_SECRET`, AWS keys, e-mail addresses,
full response bodies from external APIs, raw SQL from the admin console with user data.

## Error paths

- Validation → DEBUG or INFO with field names (not values)
- Authz denial → INFO with the subject id, resource id and action
- Unexpected exception → ERROR with `correlationId`, exception type, safe message

## Reviewer checks

- [ ] New/changed backend endpoints and outbound calls carry `correlationId` (filter + `correlationHeadersFilter()`)
- [ ] New frontend API calls keep sending `X-Correlation-ID` / `X-Client-Session-ID`
- [ ] New jobs log one summary line per run and set/clear their own MDC keys
- [ ] Error and denial paths logged with correlation context
- [ ] Nothing from the "Never log" list appears in a log statement
- [ ] No new `console.log` in SSR server paths
