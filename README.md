# Serve Hub

Foundational identity, Agency management, membership, verification and interoperability services for SERVE.

Serve Hub is an independent, independently deployable backend microservice. It provides the common identity and Agency capabilities that the other SERVE services build on, so that an individual can register and participate in SERVE, and an organisation can be onboarded as an Agency, without any particular application service being deployed.

> **Status: foundation only.** The service skeleton, database migrations, Keycloak token validation, Serve RC client, build, container and CI are in place (see [Development](#development)). The capabilities described below are not implemented yet, and nothing here is deployed.

## Service boundaries

These boundaries are approved in the architecture decisions linked below.

| Service | Responsibility |
|---|---|
| **Serve Hub** (this repository) | Common identity provisioning, User and User Profile APIs, Agency management and lifecycle, Agency applications, memberships, operational role assignments, verification, external Agency integration and future volunteering network interoperability. |
| **Keycloak** | Authentication: credentials, tokens and sessions, including email and mobile OTP sign-in. Serve Hub does not introduce a separate authentication system. |
| **Serve RC** | Canonical registries and trusted records: User, User Profile, Agency and approved Agency memberships, and credential-related records. |
| **Serve Need** | Need lifecycle, Need Types, deliverable definition, discovery, Agency Scope visibility policy, and Coordinator-to-Entity assignment. |
| **Serve Fulfil** | Nomination, assignment, monitoring, sessions, evidence and completion. |
| **Serve Volunteering** | Volunteer-specific onboarding and assessment, consent management, claims, attestation, credential eligibility and the credential issuance lifecycle. |
| **Serve UI** | The common frontend for all SERVE personas. There is no separate Serve Hub frontend. |

Serve Hub is not a mandatory proxy for operations that belong to other services. Serve Need and Serve Volunteering must remain independently adoptable with the foundational capabilities provided by Serve Hub, Keycloak and Serve RC. Every backend microservice, including Serve Hub, enforces its own role, Agency and resource-level authorisation and does not rely on frontend navigation or a client-supplied Agency context.

## What Serve Hub is responsible for

- Common registration, and identity provisioning that links a Keycloak issuer and subject to the canonical SERVE User ID (the Serve RC User `osid`).
- Common User and User Profile management APIs, transitioning from Serve Volunteering.
- Agency management and lifecycle APIs, over one canonical Agency record that can participate on the Need side, the Volunteer side or both.
- Agency self-service applications, review, approval and activation, and appointment of the first Agency Administrator.
- Agency memberships (requests, approval, activation, suspension and termination) and operational role assignments.
- Identity, Agency and credential verification, external Agency integration, and future volunteering network interoperability.

Serve Hub keeps workflow state (registration progress, Agency applications, membership requests, role assignments, approval history) in its own PostgreSQL database. Canonical records live in Serve RC.

## Data ownership

| Record | Owner | Storage |
|---|---|---|
| User, User Profile, Agency | Serve Hub | Serve RC |
| Approved Agency membership | Serve Hub | Serve RC |
| Registration progress | Serve Hub | PostgreSQL |
| Agency application, membership request, operational role assignment, approval and audit history | Serve Hub | PostgreSQL |
| Coordinator-to-Entity assignment, Agency Scope configuration | Serve Need | PostgreSQL |

## Architecture decisions

- [ADR #73: Serve Hub and Phase 1 service and repository boundaries](https://github.com/Sunbird-Serve/sunbird-serve-volunteering/issues/73)
- [ADR #74: Identity mapping, registration and contact verification approach](https://github.com/Sunbird-Serve/sunbird-serve-volunteering/issues/74)
- [ADR #75: Agency, Agency Application, Membership and role model](https://github.com/Sunbird-Serve/sunbird-serve-volunteering/issues/75)

## Development

### Status

The service foundation is in place: application skeleton, PostgreSQL with Flyway, Keycloak token validation, a Serve RC client, build, container and CI. No business capability (registration, identity mapping, Agencies, memberships, roles, verification) is implemented yet. Those follow in later issues.

### Technology stack

| Component | Version | Notes |
|---|---|---|
| Java | 17 (LTS) | Required runtime and toolchain. |
| Spring Boot | 3.5.16 | Supported 3.x line that runs on Java 17. Tomcat, Jackson, PostgreSQL driver, commons-lang3 and Log4j API are overridden to newer patch versions for security fixes (see [Dependency security](#dependency-security)). |
| Gradle | 8.14.3 via wrapper | Use `./gradlew`; no local Gradle needed. |
| Spring Security OAuth2 Resource Server | 6.5.x (Boot managed) | JWT validation against Keycloak. |
| PostgreSQL | 16 (driver 42.7.x) | The Hub's own database. |
| Flyway | 11.7.x (Boot managed) | Schema migrations. Hibernate only validates. |
| springdoc-openapi | 2.8.17 | OpenAPI document and Swagger UI. |
| Tests | JUnit 5, Mockito, Testcontainers, AssertJ | Boot managed versions. |

### Package structure

```
org.sunbird.serve.hub
├── ServeHubApplication
├── common     ApiError, GlobalExceptionHandler, CorrelationIdFilter, OpenApiConfig
├── security   SecurityConfig, JwtProperties, AudienceValidator,
│              SecurityErrorHandler, AuthenticatedIdentity, AuthContextController
└── registry   RegistryClient, RegistryClientConfig, RegistryProperties,
               RegistrySearch, RegistryException
```

Business capabilities add their own packages when they are implemented. Migrations are in `src/main/resources/db/migration`.

### Prerequisites

- JDK 17
- Docker (local PostgreSQL, the container image, and the Testcontainers-based tests)
- A Keycloak realm to validate tokens against. Startup does not contact Keycloak; only requests that carry a token do.
- Optional: a Serve RC instance. The Hub starts and reports healthy without one.

### Local setup

```bash
cp .env.example .env            # then replace the <placeholders>
docker compose up -d postgres   # PostgreSQL 16 on 127.0.0.1:${DB_HOST_PORT:-5432}
set -a; source .env; set +a     # PowerShell: see below
./gradlew bootRun
```

PowerShell equivalent of loading `.env`:

```powershell
Get-Content .env | Where-Object { $_ -match '^\s*[^#\s][^=]*=' } | ForEach-Object {
  $k, $v = $_ -split '=', 2; [Environment]::SetEnvironmentVariable($k.Trim(), $v.Trim()) }
```

The service listens on `http://localhost:9080/api/v1/serve-hub`. Flyway runs at startup against the configured database. Set `REGISTRY_AUTH_MODE` (there is no default). For Swagger UI at `/api/v1/serve-hub/swagger-ui.html`, set `SPRINGDOC_ENABLED=true`; it is off by default.

### Configuration variables

| Variable | Default | Description |
|---|---|---|
| `SERVER_PORT` | `9080` | HTTP port. |
| `DB_URL` | `jdbc:postgresql://localhost:5432/serve_hub` | JDBC URL. |
| `DB_USERNAME`, `DB_PASSWORD` | none | Required. Startup fails without working credentials. |
| `KEYCLOAK_ISSUER_URI` | none | Required. Realm issuer; must equal the token `iss` claim exactly. |
| `KEYCLOAK_AUDIENCE` | none | Required. Value that must appear in the token `aud` claim. |
| `KEYCLOAK_JWK_SET_URI` | `<issuer>/protocol/openid-connect/certs` | Override for the signing keys endpoint (for example an internal URL). |
| `KEYCLOAK_JWKS_CONNECT_TIMEOUT`, `KEYCLOAK_JWKS_READ_TIMEOUT` | `5s` | Timeouts when fetching signing keys. |
| `REGISTRY_BASE_URL` | `http://localhost:8081/api/v1/` | Serve RC base URL, in the same form other SERVE services use. |
| `REGISTRY_CONNECT_TIMEOUT` / `REGISTRY_READ_TIMEOUT` | `5s` / `30s` | Registry timeouts. |
| `REGISTRY_READ_ATTEMPTS` | `2` | Total attempts for reads (1 to 3). Writes are never retried. |
| `REGISTRY_AUTH_MODE` | none | **Required.** `BEARER`, or `UNAUTHENTICATED` as an explicit choice. A missing, empty or unknown value fails startup. |
| `REGISTRY_AUTH_TOKEN` | empty | Required when mode is `BEARER` (no whitespace). Must be empty when mode is `UNAUTHENTICATED`; a token with that mode fails startup. |
| `SPRINGDOC_ENABLED` | `false` | Set `true` for local development only, to serve `/v3/api-docs` and Swagger UI. When `false` these paths are not served and are not public. |
| `LOG_LEVEL_ROOT`, `LOG_LEVEL_APP` | `INFO` | Log levels. |
| `LOGGING_STRUCTURED_FORMAT_CONSOLE` | unset (text) | The container image sets `logstash` (JSON logs). |

`.env.example` lists the same variables with placeholders only. `.env` is git-ignored.

### Build and test

```bash
./gradlew build          # compile, unit and mocked-integration tests, executable JAR
./gradlew test           # tests only
./gradlew liveTest       # opt-in tests against real Keycloak and Serve RC (see below)
./gradlew bootJar        # build/libs/serve-hub.jar
```

`test` needs a running Docker daemon because it starts PostgreSQL with Testcontainers.

| Kind | Where | What is real, what is mocked |
|---|---|---|
| Unit tests | `ConfigurationTest`, `CorrelationIdFilterTest`, `AuthenticatedIdentityTest` | No network. |
| Mocked integration tests | `ApplicationStartupTest`, `DatabaseMigrationTest`, `ReadinessTest`, `SecurityIntegrationTest`, `SwaggerEnabledIntegrationTest`, `ErrorHandlingIntegrationTest`, `RegistryClientTest` | Real application and **real PostgreSQL 16** (Testcontainers). **Keycloak is mocked**: a local server provides a JWKS and the tests sign tokens with its key. **Serve RC is mocked**: a local HTTP fake. |
| Live tests (`@Tag("live")`) | `org.sunbird.serve.hub.live` | **Real Keycloak and real Serve RC**. Excluded from `test` and CI. Skipped unless the variables below are set. |

Live test variables: `LIVE_KEYCLOAK_ISSUER_URI`, `LIVE_KEYCLOAK_AUDIENCE`, `LIVE_KEYCLOAK_ACCESS_TOKEN` (short-lived token of a test account), `LIVE_REGISTRY_BASE_URL`, `LIVE_REGISTRY_ENTITY`, optional `LIVE_REGISTRY_AUTH_TOKEN`. The Registry test only reads. Use non-production instances.

### Docker

```bash
docker build -t serve-hub:local .
docker compose --profile app up --build     # PostgreSQL and the Hub, using .env
```

The image is multi-stage (JDK 17 build, JRE 17 Alpine runtime), runs as non-root user `10001`, logs JSON to stdout, and has a health check on the liveness endpoint. Nothing is published to a registry from this repository. `docker-compose.yml` is for local development only. Inside Compose, `DB_URL` is set to the `postgres` service automatically.

### Health endpoints

Base path `/api/v1/serve-hub`. All are public and return only a status, without details.

| Path | Purpose |
|---|---|
| `/actuator/health` | Overall status. |
| `/actuator/health/liveness` | Process is alive. Depends on nothing external. |
| `/actuator/health/readiness` | Ready for traffic. Depends on this service's PostgreSQL only. |

Keycloak, Serve RC and the other SERVE services are deliberately not part of liveness or readiness, so the Hub stays healthy and ready when they are not running (Hub #1 requires this). Readiness turns `503 DOWN` when PostgreSQL is unreachable, and liveness stays `UP` so the orchestrator does not restart the process for a database outage. Both behaviours are covered by tests.

Limitations of this decision:

- A Hub that is "ready" can still fail requests. If Keycloak's signing keys cannot be fetched, every request with a token that is not already cached returns `401`. If Serve RC is down, Registry-backed calls return `503` or `504`.
- Signing keys are cached after the first fetch, so a later Keycloak outage mostly affects tokens signed with a key the Hub has not seen.
- Monitor Keycloak and Serve RC separately (their own health checks, and the `REGISTRY_*` error rates in the Hub logs). Do not use the Hub's probes as a proxy for them.
- Health endpoints answer `GET` only. A `HEAD` probe is treated as an unauthenticated request and returns `401`.

### Security configuration

- Stateless OAuth2 Resource Server. Keycloak is the only authentication mechanism; the Hub issues no tokens.
- Each token must have a valid RS256 signature (keys from the realm JWKS), the configured issuer, a valid expiry and not-before time (60 seconds of clock skew), the configured audience, `typ=Bearer` and a subject. Anything else returns `401`. The `typ` check rejects ID and refresh tokens from the same realm, which share the issuer and signing key.
- Deny by default. Public: `GET` on the three health paths. `/v3/api-docs/**` and `/swagger-ui/**` are public only when `SPRINGDOC_ENABLED=true`; otherwise they are not served. Everything else under the API base path requires a valid token. Every other `/actuator/**` path is denied even to authenticated callers, and only `health` is exposed.
- Identity is `(issuer, subject)`. The subject is not assumed to be a Serve RC User `osid`, and email is not used as an identifier. Mapping to SERVE users is a later capability.
- `GET /auth/identity` returns `{"issuer": "...", "subject": "..."}` for a valid token, as a minimal check of the integration. It returns nothing else.
- Roles, Agency membership checks and mobile OTP are not implemented.
- The Keycloak realm must put the Hub's audience into access tokens, for example with an Audience mapper on the client scope. A realm that does not will have every token rejected with `401`.
- Errors use one JSON format (`ApiError`: `status`, `code`, `message`, `path`, `correlationId`, `timestamp`). Responses carry `X-Correlation-Id`; a client-supplied value is accepted only if it is 8 to 64 characters of `A-Z a-z 0-9 . _ -`. Logs contain the method, path (no query string), status, duration and correlation ID. Tokens, headers, request bodies and Registry payloads are not logged.

### Database migrations

Flyway runs at startup from `src/main/resources/db/migration` (`V<n>__<description>.sql`). `spring.jpa.hibernate.ddl-auto` is `validate`, so Hibernate never creates or alters schema. Never edit an applied migration; add a new one. `V1` is an empty baseline.

### Serve RC client

`RegistryClient` follows the conventions of the other SERVE services (`<base>/<Entity>`, `/<Entity>/<osid>`, `/<Entity>/search`). It has `get`, `search`, `create` and `update`, connect and read timeouts, and maps failures to `RegistryException` (unauthorized, forbidden, not found, conflict, rejected, unavailable, timeout, invalid response). Reads (`get`, `search`) are retried once on timeout, `408`, `429`, `502`, `503`, `504` or connection failure, with a 200 ms pause; other errors are not retried. Writes (`create`, `update`) are sent exactly once. It contains no domain logic, identity mapping or caching.

Authentication to Serve RC must be chosen explicitly with `REGISTRY_AUTH_MODE` (`BEARER` or `UNAUTHENTICATED`). There is no default, and an empty value, an unknown value, a `BEARER` mode without a token, or a token with `UNAUTHENTICATED` all fail startup.

Differences from Volunteering's `RcService`, for awareness:

- Same: base URL form, `/<Entity>`, `/<Entity>/<id>`, `/<Entity>/search` with `{offset, limit, filters:{field:{eq}}}`, create and update through an envelope, nulls omitted from requests.
- Entity names are passed in by the caller. Volunteering uses `Users` (plural), `UserProfile` and `Agency`; the Hub does not hard-code them. Hub #5 must use the names the Registry schemas define.
- Not supported: `DELETE`, sub-resource calls such as `/UserProfile/{id}/volunteeringHours`, and listing a whole entity with `GET /<Entity>`.
- Timeouts are 5 s connect and 30 s read (Volunteering: 10 s and 60 s). Volunteering enables Netty wiretap on its Registry client, which logs payloads; the Hub never does.
- The Hub maps failures to typed errors. Volunteering lets the raw WebClient exceptions propagate.
- Limit: the read timeout bounds the wait for response headers. A server that sends headers and then stalls the body is not cut off by it.
- Worst-case read latency is `REGISTRY_READ_ATTEMPTS` times `REGISTRY_READ_TIMEOUT`.

## Scope, deferred items and known limitations

Implemented here: Hub #1 (service foundation, token validation, configuration, health, documentation endpoint, PostgreSQL and Flyway), Hub #2 (Registry client, Keycloak token validation), and Hub #3 (build, container, CI). The following are **not** implemented and are deferred.

| Item | Status | Where it belongs |
|---|---|---|
| Permission-based authorisation: roles, membership checks, cross-service authorisation, and the sample endpoint that denies a caller lacking a permission (Hub #1) | Deferred | Roles and memberships (ADR #75), with the first capability that needs them |
| Keycloak Admin API client, service-account token caching and refresh, identity provisioning (Hub #2) | Deferred | Identity provisioning work (Hub #5, #6) |
| Registry identity-resolution caching and Keycloak-to-User mapping | Deferred | Hub #5 |
| CORS | Not configured; browser calls from Serve UI are blocked | Serve UI integration |
| Staging deployment, environment promotion, rollback validation, pipeline dry run (Hub #3) | Not done | Deployment milestone |
| Live tests against real Keycloak and Serve RC | Written, never run (no sandbox) | Run `./gradlew liveTest` when instances are available |

## Dependency security

Resolved runtime and test dependencies were checked against the OSV database. Tomcat, Jackson, the PostgreSQL driver, commons-lang3, commons-compress and Log4j API are pinned to newer patch releases in `build.gradle`. Remove an override once Spring Boot's own BOM is at or above it.

Advisories that remain have fixes only in Spring Framework 7, Spring Security 7 or Spring Boot 4, so they cannot be fixed within Boot 3.5 without a major upgrade. None affects a code path used today (no SSE, XSLT views, Jetty, SpEL request matchers, Boot's `EndpointRequest` matchers, CSRF or form binding). Re-check them when adding form or query-parameter binding. Planning a move to Boot 4 is recommended.

## Contributing

Work is tracked in this repository's [issues](https://github.com/Sunbird-Serve/sunbird-serve-hub/issues). Please discuss a change in an issue before opening a pull request, and keep pull requests focused on one issue. Do not commit credentials, secrets or personal data. Report security concerns privately to the maintainers rather than in a public issue.

Practical steps:

1. Branch from `main` (`feature/<topic>`). Do not commit directly to `main`.
2. Run `./gradlew build` before pushing. CI runs the same command and builds the Docker image.
3. Add or change schema only through a new Flyway migration.
4. New endpoints are protected by default. Do not add `permitAll` paths without review, and do not log tokens, request bodies or personal data.
5. Mark any test that needs a real Keycloak or Serve RC with `@Tag("live")` so it stays out of CI.
## Licence

Released under the [MIT Licence](LICENSE).
