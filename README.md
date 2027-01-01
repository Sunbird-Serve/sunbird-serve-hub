# Serve Hub

Organisation Management and reusable Verification for SERVE, in one modular backend service.

Serve Hub is a modular monolith: a single Spring Boot application, deployment and PostgreSQL database that contains clearly separated, independently reusable business modules. It provides the common organisation capabilities (Agencies, applications, memberships and organisational roles) and the generic verification capability that the other SERVE services build on. It is not a mandatory gateway for requests that belong to other services.

Identity (registration, account provisioning, the User record and the Keycloak-to-User mapping) is **not** hosted in Serve Hub. It is a pluggable capability, initially hosted in Serve Volunteering, that consumes Hub's Verification through a capability interface. See [ADR #104](https://github.com/Sunbird-Serve/sunbird-serve-volunteering/issues/104).

> **Status: foundation and module structure only.** The service skeleton, module boundaries with enforcing tests, per-module database schemas, Keycloak token validation, Serve RC client, build, container and CI are in place (see [Development](#development)). The module capabilities described below are not implemented yet, and nothing here is deployed.

## Service boundaries

These boundaries are approved in the architecture decisions linked below.

| Service | Responsibility |
|---|---|
| **Serve Hub** (this repository) | A modular monolith with two business modules: **Organisation Management** (Agencies, Agency applications, review and activation, lifecycle, memberships, organisational roles) and **Verification** (generic contact, identity, Agency and credential verification). Shared technical infrastructure: Keycloak token validation, Serve RC client, PostgreSQL. |
| **Identity** (pluggable capability) | Registration, account provisioning, the User record and the Keycloak-to-User mapping, for every persona. Initially hosted in Serve Volunteering as a reusable module, with one authoritative host per deployment. Not hosted in Serve Hub. Consumes Hub Verification through a capability interface. |
| **Keycloak** | Authentication: credentials, tokens and sessions, including email and mobile OTP sign-in. Serve Hub does not introduce a separate authentication system. |
| **Serve RC** | Canonical registries and trusted records: User (Users schema), Agency and approved Agency memberships, UserProfile, and credential-related records. |
| **Serve Need** | Need lifecycle, Need Types, deliverable definition, discovery, Agency Scope visibility policy, and Coordinator-to-Entity assignment. |
| **Serve Fulfil** | Nomination, assignment, monitoring, sessions, evidence and completion. |
| **Serve Volunteering** | Volunteer onboarding, eligibility and assessment, UserProfile and the volunteer lifecycle, consent, claims, attestation, credential eligibility and issuance. Initial host of the Identity module, which is logically separate from these. |
| **Serve UI** | The common frontend for all SERVE personas. There is no separate Serve Hub frontend. |

Serve Hub is not a mandatory proxy or gateway for operations that belong to other services. Serve Need and Serve Volunteering consume the common Organisation capabilities through defined contracts. Every backend service, including Serve Hub, enforces its own role, Agency and resource-level authorisation and does not rely on frontend navigation or a client-supplied Agency context.

## What Serve Hub is responsible for

**Organisation Management module**

- Agency and organisation management over one canonical Agency record that can participate on the Need side, the Volunteer side or both.
- Agency self-service applications, review, attestation, approval and activation, and appointment of the first Agency Administrator.
- Agency lifecycle, memberships (requests, approval, activation, suspension and termination) and organisational role assignments.

**Verification module**

- Generic, domain-agnostic verification: email and mobile contact ownership, identity, Agency and credential verification.
- Verification provider adapters, and verification requests, evidence, outcomes and lifecycle.
- It must not depend on Organisation Management or on any SERVE-specific Volunteering, Need or Fulfil logic, so that other systems, including Identity, can reuse it.

**Not Serve Hub's responsibility:** registration and identity provisioning (Identity), mobile OTP *authentication* (Identity and Keycloak; Hub Verification only proves contact ownership), User Profile and volunteer lifecycle (Serve Volunteering).

Serve Hub keeps workflow state (Agency applications, membership requests, role assignments, approval and audit history, verification requests, evidence and outcomes) in its own PostgreSQL database, one schema per module. Canonical records live in Serve RC.

## Data ownership

| Record | Owner | Storage |
|---|---|---|
| User | Identity module (hosted in Serve Volunteering) | Serve RC Users |
| IdentityMapping | Identity module | Serve RC or PostgreSQL, pending the validation spike (Volunteering #105) |
| Registration workflow state | Identity module | Identity host database |
| UserProfile and volunteer lifecycle | Serve Volunteering | Serve RC |
| Agency, approved membership | Organisation Management (Serve Hub) | Serve RC |
| Agency application, membership request, operational role assignment, approval and audit history | Organisation Management (Serve Hub) | Serve Hub PostgreSQL, schema `organisation` |
| Verification request, evidence, outcome | Verification (Serve Hub) | Serve Hub PostgreSQL, schema `verification` |
| Coordinator-to-Entity assignment, Agency Scope | Serve Need | Serve Need PostgreSQL |

## Architecture decisions

- [ADR #73: Serve Hub and Phase 1 service and repository boundaries](https://github.com/Sunbird-Serve/sunbird-serve-volunteering/issues/73)
- [ADR #74: Identity mapping, registration and contact verification approach](https://github.com/Sunbird-Serve/sunbird-serve-volunteering/issues/74)
- [ADR #75: Agency, Agency Application, Membership and role model](https://github.com/Sunbird-Serve/sunbird-serve-volunteering/issues/75)
- [ADR #104: Modular Serve Hub, pluggable Identity and reusable Verification](https://github.com/Sunbird-Serve/sunbird-serve-volunteering/issues/104). Amends parts of ADR #73, #74 and #75. Where they differ, #104 applies.
- [ADR #115: Generic Verification: model, lifecycle, method selection and evidence](https://github.com/Sunbird-Serve/sunbird-serve-volunteering/issues/115). **Accepted.** Refines the Verification parts of ADR #104 and is implemented by Hub #22.
- [ADR #118: Service-to-service authentication and authorisation (Keycloak client credentials)](https://github.com/Sunbird-Serve/sunbird-serve-volunteering/issues/118). **Accepted.** Implemented for Serve Hub by Hub #27.

## Modular architecture

Serve Hub is one Spring Boot application with one deployment, one Docker image and one API base path (`/api/v1/serve-hub`). Modules communicate through Java capability interfaces. There are no separate microservices and no internal HTTP calls between modules.

### Modules

| Module | Package | Owns |
|---|---|---|
| Organisation Management | `org.sunbird.serve.hub.organisation` | Agency and organisation management, applications, review and activation, lifecycle, memberships, organisational roles. Schema `organisation`. |
| Verification | `org.sunbird.serve.hub.verification` | Generic verification and its provider adapters, requests, evidence and outcomes. Schema `verification`. |
| Shared technical infrastructure | `common`, `security`, `registry`, `database` | Error format and correlation IDs, Keycloak token validation, Serve RC client, module migration support. No business logic. |

Each module has these kinds of package:

- `api`: the public capability interfaces. The only package other modules may use.
- `internal`: services, repositories, entities, configuration and adapters. Private to the module.
- `spi` (Verification only): the method adapter contract. Used only inside Verification, so that no business module can implement a method or report an outcome itself.

Verification exposes its capability (see [Verification module](#verification-module)). Organisation Management exposes none yet: a capability interface is added together with the first feature that another module needs it for, rather than in advance.

### Dependency rules

| From | To | Allowed |
|---|---|---|
| Organisation Management | `verification.api` | Yes |
| Organisation Management | `verification.internal` (including repositories and tables) | **No** |
| Anything outside Verification | `verification.spi` (method adapters) | **No** |
| `verification.api` | `verification.spi` | **No** |
| Verification | anything in `organisation` | **No** |
| Verification | Identity, Volunteering, Need, Fulfil or Agency packages | **No** |
| Any module | another module's `internal` package | **No** |
| `api` package | any `internal` package | **No** |
| Shared infrastructure (`common`, `security`, `registry`, `database`) | any business module | **No** |
| Any module | shared infrastructure | Yes |
| Module cycles | | **No** |
| Repositories and entities | outside a module's `internal` package | **No** |

Authorisation checks stay inside each module's services. Module boundaries do not change the deny-by-default security chain.

These rules are executable. `ModuleBoundaryTest` applies them to the real code in every `./gradlew build` and in CI. `ModuleBoundaryRulesDetectViolationsTest` runs the same rules against deliberately violating and compliant fixture code, so a rule that stops detecting violations fails the build. Spring Modulith is not used.

### Database ownership

One PostgreSQL database, one schema per module, one Flyway history per schema:

| Schema | Owner | Migrations | History table | Configuration |
|---|---|---|---|---|
| `public` | Hub baseline (foundation release) | `classpath:db/migration` | `public.flyway_schema_history` | `spring.flyway.*` |
| `organisation` | Organisation Management | `classpath:db/organisation/migration` | `organisation.flyway_schema_history` | `serve.hub.organisation.schema` |
| `verification` | Verification | `classpath:db/verification/migration` | `verification.flyway_schema_history` | `serve.hub.verification.schema` |

- A module never reads or writes another module's schema. The Hub baseline in `public` stays as released and holds no business tables.
- The module migration folders are deliberately **not** under `db/migration`, because Flyway scans that location recursively.
- Existing foundation installations upgrade by starting the new version: the `public` history is untouched, and the two schemas are created and baselined. Nothing is dropped, `clean` is disabled, and a pre-existing non-empty schema without a history table makes startup fail instead of being modified. This is covered by `UpgradeFromFoundationTest`.
- Future JPA entities map to their module schema (`@Table(schema = "organisation")`). Hibernate stays on `validate`.

#### Database deployment prerequisites

Before the first start of this version in any environment (new or upgraded from the foundation release):

1. **Privilege to create the module schemas.** The application's database user (`DB_USERNAME`) needs `CREATE` on the database, for example `GRANT CREATE ON DATABASE serve_hub TO <app_user>;`. If the deployment policy does not allow that, an administrator creates the two schemas, owned by the application user, before the first start:
   ```sql
   CREATE SCHEMA IF NOT EXISTS organisation AUTHORIZATION <app_user>;
   CREATE SCHEMA IF NOT EXISTS verification AUTHORIZATION <app_user>;
   ```
   Pre-created schemas must be empty. Flyway adopts an empty schema; a non-empty one without a Flyway history makes startup fail and is not modified.
2. **The application user must own, or have `CREATE` and `USAGE` on, each module schema** so that later migrations can create tables in it.
3. **Distinct schema names.** `serve.hub.organisation.schema` and `serve.hub.verification.schema` must differ from each other and must not be `public`, `information_schema` or start with `pg_`. Names are lower-case letters, digits and underscores, starting with a letter. A violation fails startup before any database connection or migration.
4. **Back up the database before upgrading**, as for any release with migrations. The upgrade itself only adds schemas and never alters or drops existing objects.

#### Schema names are immutable after first start

Once an environment has started with a given `serve.hub.<module>.schema`, that value must not change. Changing it does not move or rename anything: the application would create a new, empty schema and continue there, leaving all existing module data and its migration history behind in the old schema. Renaming a schema, if ever needed, is a manual, planned database migration (stop the Hub, `ALTER SCHEMA ... RENAME TO ...`, update the setting, start), not a configuration change. The defaults (`organisation`, `verification`) are recommended for every environment.

### Configuration namespaces

Each module reads only its own namespace: `serve.hub.organisation.*` and `serve.hub.verification.*` (today only `schema`, defaulting to the module name). Shared settings keep their existing names (`serve.hub.security.*`, `serve.hub.registry.*`, `DB_*`, `KEYCLOAK_*`, `REGISTRY_*`).

### Verification module

Decisions are recorded in [ADR #115](https://github.com/Sunbird-Serve/sunbird-serve-volunteering/issues/115) (proposed). In short, **Verification establishes facts; the consuming module decides what to do with them.** Verification never registers or activates Users, provisions Keycloak accounts, creates or activates Agencies, approves volunteers, assigns roles or memberships, attests anyone, issues credentials, or changes canonical User or Agency records.

**Model.**

- A *verification request* asks to establish one *assertion* (the exact value, for example a mobile number) of a *verification type* (what, for example `MOBILE_OWNERSHIP`) about an opaque, namespaced *subject* (`SubjectRef`, for example `registration` / `reg-123`).
- The subject can be something without a registry record yet, such as a registration or an Agency Application. There are no `userId`, `agencyId` or `volunteerId` fields.
- A *method* (how) is selected by configuration and performed by a *method adapter* (`spi`).
- A completed request has an *outcome*: `VERIFIED`, `NOT_VERIFIED` or `INCONCLUSIVE`, bound to the exact assertion, the method, the completion time and any *evidence references*.

**Lifecycle.**

```
REQUESTED ──► IN_PROGRESS ──► COMPLETED (outcome) | EXPIRED | CANCELLED
    └───────────────────────► COMPLETED | EXPIRED | CANCELLED
```

- Status and outcome are separate. COMPLETED, EXPIRED and CANCELLED are terminal and can never change: the application enforces this, and so does a database trigger.
- **Interactive** methods issue a challenge (`respond`, attempts limited per method).
- **Non-interactive** methods complete on initiation.
- **Asynchronous** methods complete later (`refresh` asks the provider).
- A provider outage or timeout is never an outcome: the request stays REQUESTED (retry with `initiate`) or IN_PROGRESS.
- Exhausting the attempts of a challenge gives NOT_VERIFIED with reason `ATTEMPTS_EXHAUSTED`.
- **NOT_VERIFIED means the process did not establish the assertion, not that the assertion is false.** A person who mistyped a code still owns the number. Consumers must not treat NOT_VERIFIED as proof of the opposite.
- **An outcome describes one moment.** `isVerified(id, value)` says this exact value *was* verified, by the request's method, at `completedAt`. It has no validity period. How old a verification may be is the consumer's decision: `findForAssertion(id, value)` returns the outcome, method and `completedAt` for that value.
- Expiry is applied lazily by the next operation on the request. There is no scheduler.
- Asynchronous results are obtained by polling (`refresh`). Provider push callbacks are out of scope.

**Concurrency, transactions and provider calls.**

- No database transaction or row lock is held while an adapter is called. Each state change is a short transaction under a row lock. An adapter result is applied afterwards, only if the request is still in the state the call was made for.
- **One adapter call per initiation.** A caller records an *initiation claim* (token plus lease, `serve.hub.verification.initiation-lease`, default 60 s) before calling the adapter. Concurrent `initiate` calls, and calls while the lease runs, return the current state without calling the adapter. The creator of a request holds the claim from the insert, so a request is delivered once, not once per caller.
- A claim left by a crashed instance expires with its lease and can be taken over.
- **Remaining ambiguity.** If an adapter call outlives the lease, for example a provider that hangs, another caller may initiate again, and the late result is discarded. If a provider times out *after* it has acted, for example it sent the SMS but the response was lost, the request stays REQUESTED and a retry delivers again. The module cannot know what an external provider did. Adapters must therefore use timeouts well below the lease, and #7 adds resend and rate limits on top.
- Concurrent `refresh` calls may each poll the provider. Only the first result is applied, and polls are expected to be read-only.

**Digest key.**

- The module accepts no request without a configured key. There is no default and none is hard-coded; the key in `src/test/resources` is test-only.
- The key must be base64 of at least 32 bytes.
- **Consistency:** the first start records an HMAC check value per key ID in `verification_digest_key`, never the key itself. Every instance and restart must produce the same value, or startup fails. All instances must therefore share one key.
- **Binding:** challenge digests include the request ID, so a code or digest from one request never verifies another.
- **Key loss:** existing requests can no longer be matched. Open challenges cannot be answered, and `isVerified` and `findForAssertion` return false or empty. Stored outcomes and audit history stay readable. Consumers must request new verifications.
- **Replacing a key:** use a new key ID (`VERIFICATION_DIGEST_KEY_ID`) as well. The same ID with a different key is refused at startup. Requests made under the old key become unmatchable, as with key loss.
- **Rotation** (verifying old requests with the old key while issuing new ones with the new key) is not implemented. The stored key ID per request allows it to be added later.

**Method selection.**

- Each configured type lists its methods in order of preference. The first method the consumer accepts is used.
- A consumer may restrict acceptable methods (`acceptableMethods`).
- An unconfigured type is rejected (`UNSUPPORTED_TYPE`). No acceptable method is also rejected (`NO_ACCEPTABLE_METHOD`).
- There is no fallback to another method, including when a provider is down.
- There is no assurance-level taxonomy yet. When concrete requirements exist, a level can be configured per method and a consumer can ask for a minimum level; selection then filters on it in the same deterministic way.

**Consumers and security.**

- In-process consumers call `VerificationCapability.forConsumer(ConsumerId)` with a constant declared in their own code, registered in configuration together with the types it may request.
- Every operation is scoped to that consumer. Another consumer's request is reported as not found, so request IDs and subjects are not authorisation.
- **This scoping is not authentication.** The consumer ID is a claim made by trusted code in the same process. It separates consumers that are already trusted; it does not prove who is calling.
- A future external service API must derive the consumer ID from the caller's authenticated service credential, for example its Keycloak client, never from a value the caller supplies.
- No method lets a consumer set a status or an outcome.
- There is **no HTTP endpoint** in #22. The service API for remote consumers such as Identity (Serve Volunteering) waits for the service-to-service authorisation decision.

**Privacy.**

- Assertion values, challenge secrets and request fingerprints are stored only as keyed HMAC-SHA256 digests (`VERIFICATION_DIGEST_KEY`).
- The challenge digest is removed at every end (completed, expired, cancelled). A database constraint allows it only while IN_PROGRESS.
- **Provider data that is stored is restricted to opaque codes and identifiers:**
  - reason codes: `^[A-Z][A-Z0-9_]{0,63}$`;
  - evidence and provider references: `^[A-Za-z0-9._:-]{1,128}$`.

  So no spaces, free text, `@` or `+`, and no email addresses, E.164 numbers, JSON or provider messages. The database enforces the same formats. At initiation the module also refuses any reason code or reference that contains the assertion value (or its digits, for six digits or more). The request stays REQUESTED with reason `ADAPTER_CONTRACT_VIOLATION`, and nothing is stored. Poll results cannot get that check because the value is not kept; they rely on the formats and the adapter contract.
- Logs and audit events contain IDs, types, methods, statuses, outcomes and reason codes only.
- **History is append-only.** Requests, audit events and evidence are never deleted or edited. Controlled retention and deletion will be decided and implemented separately.

**Persistence.** The tables are in schema `verification` (migration `V2`):

- `verification_request`: one row per request, with lifecycle columns, optimistic `version` and `UNIQUE (consumer_id, idempotency_key)`.
- `verification_event`: append-only audit with actor and time.
- `verification_evidence`: append-only references.
- `verification_digest_key`: one immutable HMAC check value per digest key ID.

CHECK constraints tie status, outcome and timestamps together, allow the challenge digest only while IN_PROGRESS and the initiation claim only while REQUESTED, and restrict stored provider data to the formats above. Triggers forbid changing terminal rows, going back to REQUESTED, changing identifying columns, updating without a version increment, and deleting or editing audit and evidence rows. There are no foreign keys to other schemas.

**Configuration** (`serve.hub.verification.*`). This release ships with nothing configured, so the module is inert and refuses every request. Example format:

```yaml
serve.hub.verification:
  digest-key: ${VERIFICATION_DIGEST_KEY}     # base64, at least 32 bytes; required once anything is configured
  digest-key-id: k1
  initiation-lease: 60s                      # adapter calls must time out well within this
  types:
    - type: MOBILE_OWNERSHIP
      methods: [SMS_OTP]                     # order of preference
  methods:
    - method: SMS_OTP
      ttl: 10m
      max-attempts: 5
  consumers:
    - id: organisation
      types: [ORGANISATION_REGISTRATION]
```

Startup fails if:

- a type uses a method without an adapter, or without a `methods` entry, or the adapter does not support the type;
- a consumer is permitted an unconfigured type;
- anything is duplicated;
- the key is missing or too short while anything is configured.

**Adding a method.** Implement `VerificationMethodAdapter` as a Spring bean inside the Verification module, add it to `AdapterContractTest`, and configure it. The module itself does not change. Real providers (SMS, email, registries) arrive with Hub #7 and later issues.

### Future independent packaging and adoption

The boundaries are designed so a module can later be packaged on its own, for example as a Gradle submodule, or adopted in a deployment without the other. Today that is a design intent, not a delivered feature. What already supports it: no dependency from Verification to Organisation, a single `api` surface per module, a self-contained schema and migration folder per module, and a module-scoped configuration namespace. Verification in particular is meant to be reusable by Identity (Serve Volunteering) and other consumers. Alternative hosting of Identity, or an external Identity system, is an architectural objective of ADR #104 and is not implemented.

### Future: Integration and Network Interoperability

A third module is planned for external system integration, integration with other volunteering platforms, network discovery and protocol-based interoperability. It is **documented only**: there is no code, package or placeholder for it. It will follow the same rules (own `api` and `internal` packages, own schema if needed, no dependency from Verification) when it is scheduled.

## Development

### Status

The service foundation (application skeleton, PostgreSQL with Flyway, Keycloak token validation, a Serve RC client, build, container and CI) the modular structure (Organisation Management and Verification modules, boundary tests, per-module schemas) and the generic Verification foundation (model, lifecycle, persistence and adapter contract, Hub #22) are in place. No real verification method or provider is configured, and no business capability (Agencies, applications, memberships, roles, contact verification) is implemented yet. Those follow in later issues, starting with Hub #7.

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
| Tests | JUnit 5, Mockito, Testcontainers, AssertJ, ArchUnit 1.5.1 | Boot managed versions, except ArchUnit (module boundary rules). |

### Package structure

```
org.sunbird.serve.hub
├── ServeHubApplication
│
├── common        shared: ApiError, GlobalExceptionHandler, CorrelationIdFilter, OpenApiConfig
├── security      shared: SecurityConfig, JwtProperties, AudienceValidator,
│                 SecurityErrorHandler, AuthenticatedIdentity, AuthContextController,
│                 ServiceIdentities, AuthenticatedService, ServiceAccess (service-to-service)
├── registry      shared: RegistryClient, RegistryClientConfig, RegistryProperties,
│                 RegistrySearch, RegistryException
├── database      shared: ModuleSchema, ModuleMigrations
│
├── organisation  Organisation Management module
│   ├── api       public capability interfaces (none yet)
│   └── internal  OrganisationModuleConfig, OrganisationProperties (private)
└── verification  Verification module
    ├── api       VerificationCapability, ConsumerVerifications, VerificationRequest,
    │             VerificationView, ResponseResult, SubjectRef, ConsumerId, VerificationId,
    │             VerificationType, VerificationMethod, VerificationStatus, VerificationOutcome,
    │             Awaiting, EvidenceReference, VerificationException
    ├── spi       VerificationMethodAdapter, InitiationContext, PollContext, InitiationResult,
    │             PollResult, Completed, ChallengeIssued, Pending, Unavailable
    └── internal  VerificationService, VerificationSettings, VerificationRepository,
                  RequestRecord, Lifecycle, Digests, VerificationModuleConfig,
                  VerificationProperties (private)
```

```
src/main/resources/db
├── migration                  Hub baseline, schema public (foundation release, unchanged)
├── organisation/migration     Organisation Management migrations, schema organisation
└── verification/migration     Verification migrations, schema verification
```

See [Modular architecture](#modular-architecture) for the module rules. Business capabilities add classes to their module's `api` and `internal` packages. There is no package for the future Integration and Network Interoperability module.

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
| `KEYCLOAK_CLOCK_SKEW` | `60s` | Tolerance for token expiry and not-before, 0 to 5 minutes. |
| `KEYCLOAK_PERMISSIONS_CLIENT_ID` | `KEYCLOAK_AUDIENCE` | Keycloak client whose client roles are Serve Hub permissions for calling services. Normally the Hub's own client (`serve-hub`). |
| `REGISTRY_BASE_URL` | `http://localhost:8081/api/v1/` | Serve RC base URL, in the same form other SERVE services use. |
| `REGISTRY_CONNECT_TIMEOUT` / `REGISTRY_READ_TIMEOUT` | `5s` / `30s` | Registry timeouts. |
| `REGISTRY_READ_ATTEMPTS` | `2` | Total attempts for reads (1 to 3). Writes are never retried. |
| `REGISTRY_AUTH_MODE` | none | **Required.** `BEARER`, or `UNAUTHENTICATED` as an explicit choice. A missing, empty or unknown value fails startup. |
| `REGISTRY_AUTH_TOKEN` | empty | Required when mode is `BEARER` (no whitespace). Must be empty when mode is `UNAUTHENTICATED`; a token with that mode fails startup. |
| `SPRINGDOC_ENABLED` | `false` | Set `true` for local development only, to serve `/v3/api-docs` and Swagger UI. When `false` these paths are not served and are not public. |
| `VERIFICATION_DIGEST_KEY` | empty | Secret. Base64, at least 32 bytes. Keys the HMACs that replace stored assertion values and challenge secrets. Optional while no verification type is configured (the module is then inert). Once set in an environment, do not change it: existing requests can no longer be matched. |
| `VERIFICATION_DIGEST_KEY_ID` | `k1` | Identifier stored with each request, for future key rotation. |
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
| Unit and architecture tests | `ConfigurationTest`, `CorrelationIdFilterTest`, `AuthenticatedIdentityTest`, `ModuleSchemaTest`, `Organisation/VerificationConfigurationTest`, `ModuleBoundaryTest`, `ModuleBoundaryRulesDetectViolationsTest`, `VerificationSettingsTest`, `LifecycleAndDigestsTest`, `PublicContractTest`, `AdapterContractTest` | No network, no database. |
| Keycloak contract tests | `KeycloakServiceAuthenticationTest`, `ClientCredentialsReferenceCallerTest` | **Real Keycloak 26** (Testcontainers) with test-only realms, clients and secrets (`src/test/resources/keycloak`), real PostgreSQL and the real Hub. Also imports `docs/keycloak/serve-hub-service-clients.example.json` unchanged and checks the tokens it produces. |
| Verification integration tests | `InteractiveVerificationTest`, `NonInteractiveAndAsyncVerificationTest`, `ExpiryAndCancellationTest`, `RequestRulesTest`, `PersistenceIntegrityTest`, `ConcurrencyTest`, `VerificationInertByDefaultTest` | Real application and PostgreSQL. **Verification providers are test adapters** (`verification.testadapters`); no real SMS, email or registry provider exists yet. |
| Mocked integration tests | `ModuleMigrationsTest`, `UpgradeFromFoundationTest` (real PostgreSQL only), `ApplicationStartupTest`, `DatabaseMigrationTest`, `ReadinessTest`, `SecurityIntegrationTest`, `SwaggerEnabledIntegrationTest`, `ErrorHandlingIntegrationTest`, `RegistryClientTest` | Real application and **real PostgreSQL 16** (Testcontainers). **Keycloak is mocked**: a local server provides a JWKS and the tests sign tokens with its key. **Serve RC is mocked**: a local HTTP fake. |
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
- Each token must have a valid RS256 signature (keys from the realm JWKS), the configured issuer, a valid expiry and not-before time (60 seconds of clock skew by default, `KEYCLOAK_CLOCK_SKEW`), the configured audience, `typ=Bearer` and a subject. Anything else returns `401`. The `typ` check rejects ID and refresh tokens from the same realm, which share the issuer and signing key.
- Deny by default. Public: `GET` on the three health paths. `/v3/api-docs/**` and `/swagger-ui/**` are public only when `SPRINGDOC_ENABLED=true`; otherwise they are not served. Everything else under the API base path requires a valid token. Every other `/actuator/**` path is denied even to authenticated callers, and only `health` is exposed.
- The authenticated identity is `(issuer, subject)`. The subject is not assumed to be a Serve RC User `osid`, and email is not used as an identifier. Mapping tokens to SERVE Users belongs to the Identity module (ADR #104), not to Serve Hub.
- `GET /auth/identity` returns `{"issuer": "...", "subject": "..."}` for a valid token, as a minimal check of the integration. It returns nothing else.
- Roles, Agency membership checks and mobile OTP are not implemented.
- The Keycloak realm must put the Hub's audience into access tokens, for example with an Audience mapper on the client scope. A realm that does not will have every token rejected with `401`.
- Errors use one JSON format (`ApiError`: `status`, `code`, `message`, `path`, `correlationId`, `timestamp`). Responses carry `X-Correlation-Id`; a client-supplied value is accepted only if it is 8 to 64 characters of `A-Z a-z 0-9 . _ -`. Logs contain the method, path (no query string), status, duration and correlation ID. Tokens, headers, request bodies and Registry payloads are not logged.
- Service-to-service calls are covered in the next section.

### Service-to-service authentication

Decisions: ADR [#118](https://github.com/Sunbird-Serve/sunbird-serve-volunteering/issues/118) (builds on ADR #104 and #115). Keycloak is the only authentication authority; Serve Hub is neither an API gateway nor a token issuer.

**Two kinds of caller, same validation.**

- **User tokens** (a person signed in through Serve UI or Serve App) and **service tokens** (OAuth 2.0 client credentials, a microservice acting in its own name) pass the same checks: signature, issuer, expiry, audience `serve-hub`, `typ=Bearer`, subject.
- User behaviour is unchanged. Operations on behalf of a person keep using that person's token and the person's authorisation.

**What makes a token a service token.** `ServiceIdentities` accepts a token as a service only if all of these hold:

- `client_id` (the claim Keycloak adds to client-credentials tokens) is present;
- it equals `azp`;
- `preferred_username` is `service-account-<client id in lower case>`;
- there is no login-session claim (`sid` or `session_state`, with any value).

A person's token is never a service token, even if the person was given a Hub client role. No single claim is proof of service identity; in particular `preferred_username` alone is not. The `sid` check exists because `client_id`, `azp`-matching and `preferred_username` can all be imitated by a misconfigured user-facing client with hardcoded-claim mappers. Keycloak 26 puts `sid` in every token issued through a person's login, and a mapper can add claims but cannot remove it. The Keycloak tests cover both: real client-credentials tokens have no `sid`, and user tokens from two deliberately misconfigured clients (`serve-ui-forged-client-id`, `serve-ui-forged-everything`) are refused with `ACCESS_DENIED`.

**Trusted Keycloak configuration.** The service/User distinction assumes the realm administrators keep these rules. They are part of the Hub's security boundary:

- Only Keycloak's client-credentials grant puts `client_id` in a token. No protocol mapper, client scope or user-profile attribute mapper may emit `client_id`, `azp`, `preferred_username`, `sid` or `session_state`, and no mapper may target `resource_access`.
- Users cannot edit their own username (`editUsernameAllowed=false`, the current setting), and no user is created with a `service-account-` username. That prefix is reserved for Keycloak service accounts.
- Editable user-profile attributes are never mapped into access tokens under the claim names above. Attributes mapped today (agencyId, agencyType, email) use other claim names and do not affect this check.
- User-facing clients with the `serve-hub` audience keep normal login sessions. Do not enable lightweight access tokens or other options that drop `sid` on them.
- `serve-hub` client roles are assigned only to service accounts, never to users or groups.
- Calling-service clients have only the service-accounts flow enabled.

**Permissions** are client roles of the Hub's own Keycloak client (`resource_access.serve-hub.roles`). Realm roles, and roles of other clients, never grant Hub permissions.

| Permission (client role on `serve-hub`) | Allows | Required by |
|---|---|---|
| `verification-consumer` | Using the Verification capability as a service | `ServiceConsumers` (Verification service API, Hub #7) |

Service-only operations call `ServiceAccess.requirePermission(authentication, permission)`. It returns the `AuthenticatedService` (issuer, client ID, subject, permissions), or returns `403` for a user or for a service without the role.

**Phase 1 permission model.** One role, `verification-consumer`, covers every Verification operation (`request`, `initiate`, `respond`, `refresh`, `cancel`, `find`, `findForAssertion`, `isVerified`). This is safe because the role alone grants no data access: every operation goes through `ConsumerVerifications`, which is bound to the caller's single mapped consumer and scopes every lookup by `consumer_id`. A service can only see and act on requests its own consumer created, and only for that consumer's configured types; other consumers' requests are reported as not found. Operation-specific roles (for example read-only) can be added later as further `serve-hub` client roles, without changing consumer isolation.

**Verification consumer identity.**

- The **logical consumer ID** (for example `identity`, the Identity module) is independent of the **hosting service client** (for example `serve-volunteering`, which hosts Identity today). Configuration links them:

  ```properties
  serve.hub.verification.consumers[0].id=identity
  serve.hub.verification.consumers[0].types[0]=MOBILE_OWNERSHIP
  serve.hub.verification.consumers[0].service-client-id=serve-volunteering
  ```
- Verification records store the logical consumer ID (`verification_request.consumer_id`), never the client ID. If Identity moves to another service, only `service-client-id` changes. If it moves into the Hub, `service-client-id` is removed and the module uses `forConsumer(new ConsumerId("identity"))`. Either way the consumer ID and its existing verification history stay the same. The Keycloak tests show a request created through `serve-volunteering` is visible to the in-process `identity` consumer and to no other consumer.
- The consumer of a remote service is derived **only** from its authenticated client ID. `ServiceConsumers.forAuthenticatedService(authentication)` takes nothing but the authentication, so no parameter, header or body field can name or override the consumer.
- Each service client maps to at most one consumer (startup fails otherwise). There is no multi-consumer routing.
- A service needs all of the following:
  - a valid service token;
  - the `verification-consumer` role;
  - a configured consumer mapping.

  It then gets only that consumer's permitted verification types.
- **No Verification REST endpoint exists yet** (Hub #7).

**Keycloak configuration** (reference: [`docs/keycloak/serve-hub-service-clients.example.json`](docs/keycloak/serve-hub-service-clients.example.json), a partial-import file with no secrets; the Keycloak tests import it unchanged):

1. Client `serve-hub`: confidential, all login flows off, no service account. It is the token audience and holds the Hub's client roles, starting with `verification-consumer`.
2. One confidential client per calling service, for example `serve-volunteering`, with only the service-accounts flow enabled, no user login flows, and its own secret.
3. Assign `serve-hub` → `verification-consumer` to that client's **service account**, never to users.
4. Keycloak adds `serve-hub` to the token's `aud` automatically, because the token contains a `serve-hub` client role. An explicit Audience mapper is not needed.
5. Keep service token lifespans short (the reference uses 300 s).

Resulting service token (abridged):

```json
{
  "iss": "https://<keycloak>/realms/<realm>",
  "aud": "serve-hub",
  "typ": "Bearer",
  "azp": "serve-volunteering",
  "client_id": "serve-volunteering",
  "preferred_username": "service-account-serve-volunteering",
  "sub": "<service account id>",
  "resource_access": { "serve-hub": { "roles": ["verification-consumer"] } },
  "exp": 1767000300, "iat": 1767000000
}
```

**Token acquisition, caching and renewal in the calling service** (for Serve Volunteering in #111; not Hub code):

- Use Spring Security's OAuth2 client: a `ClientRegistration` with `authorization-grant-type: client_credentials` and the realm token endpoint, and an `AuthorizedClientServiceOAuth2AuthorizedClientManager` with the client-credentials provider. Attach the token with `ServletOAuth2AuthorizedClientExchangeFilterFunction` or an equivalent `RestClient` interceptor.
- The manager caches the token and requests a new one shortly before expiry, controlled by the provider's clock skew (30 to 60 s recommended). Do not request a token per call, and do not cache tokens beyond `exp`.
- **Retry after token renewal only when the Hub rejected the token.** That is a `401` with `WWW-Authenticate: Bearer error="invalid_token"`, for example a token that expired in transit. The Hub's security filter returns this before the request reaches any handler, so the operation was not executed, and one retry with a newly obtained token is safe for any operation. Retry at most once. A second `401` is a configuration fault: report it and do not loop.
- On `403`, do not retry: the service lacks the role or mapping.
- **Never retry a non-idempotent operation blindly.** Do not automatically retry after a timeout, a connection error, or a `5xx` response. The Hub may have executed the operation, and repeating it can duplicate work or consume attempts. Generic retry filters (for example Spring Retry or a `WebClient` `retry()` operator) must not wrap Hub calls. Per operation:
  - Creating a Verification request carries an idempotency key, which is mandatory. Repeating it with the **same key and parameters** returns the existing request, so it may be retried. Never generate a new key for a retry.
  - `respond` consumes an attempt and may complete the request. Do not resend it after an ambiguous failure. Read the request's state first and let the User resubmit if needed.
  - `initiate` and `cancel` change state. After an ambiguous failure, read the request's state before deciding.
  - Reads (`find`, `isVerified`) have no side effects and may be retried.
- Keep the client secret in the service's secret store, never in source, images, logs or the frontend. **Service credentials must never reach Serve UI or Serve App.**
- Set connect and read timeouts on the token endpoint call, and never log token responses or secrets.
- `ClientCredentialsReferenceCallerTest` exercises this exact setup against real Keycloak. The token is reused while valid, renewed after expiry, and accepted by the Hub.

### Database migrations

Flyway runs at startup, once for the Hub baseline and once per module, each with its own schema, location and history table (see [Database ownership](#database-ownership)). Migration files are named `V<n>__<description>.sql`. A module's migrations go in `src/main/resources/db/<module>/migration` and must not reference another module's schema. `spring.jpa.hibernate.ddl-auto` is `validate`, so Hibernate never creates or alters schema. Never edit an applied migration; add a new one. All baselines (`V1`) are empty. Migrations only move forward and `clean` is disabled.

### Serve RC client

`RegistryClient` follows the conventions of the other SERVE services (`<base>/<Entity>`, `/<Entity>/<osid>`, `/<Entity>/search`). It has `get`, `search`, `create` and `update`, connect and read timeouts, and maps failures to `RegistryException` (unauthorized, forbidden, not found, conflict, rejected, unavailable, timeout, invalid response). Reads (`get`, `search`) are retried once on timeout, `408`, `429`, `502`, `503`, `504` or connection failure, with a 200 ms pause; other errors are not retried. Writes (`create`, `update`) are sent exactly once. It is shared infrastructure: it contains no domain logic, identity mapping or caching, and no module-specific code.

Authentication to Serve RC must be chosen explicitly with `REGISTRY_AUTH_MODE` (`BEARER` or `UNAUTHENTICATED`). There is no default, and an empty value, an unknown value, a `BEARER` mode without a token, or a token with `UNAUTHENTICATED` all fail startup.

Differences from Volunteering's `RcService`, for awareness:

- Same: base URL form, `/<Entity>`, `/<Entity>/<id>`, `/<Entity>/search` with `{offset, limit, filters:{field:{eq}}}`, create and update through an envelope, nulls omitted from requests.
- Entity names are passed in by the caller. Volunteering uses `Users` (plural), `UserProfile` and `Agency`; the Hub does not hard-code them. The Organisation module must use the names the Registry schemas define (for example `Agency`).
- Not supported: `DELETE`, sub-resource calls such as `/UserProfile/{id}/volunteeringHours`, and listing a whole entity with `GET /<Entity>`.
- Timeouts are 5 s connect and 30 s read (Volunteering: 10 s and 60 s). Volunteering enables Netty wiretap on its Registry client, which logs payloads; the Hub never does.
- The Hub maps failures to typed errors. Volunteering lets the raw WebClient exceptions propagate.
- Limit: the read timeout bounds the wait for response headers. A server that sends headers and then stalls the body is not cut off by it.
- Worst-case read latency is `REGISTRY_READ_ATTEMPTS` times `REGISTRY_READ_TIMEOUT`.

## Scope, deferred items and known limitations

Implemented here: Hub #1 (service foundation, token validation, configuration, health, documentation endpoint, PostgreSQL and Flyway), Hub #2 (Registry client, Keycloak token validation), and Hub #3 (build, container, CI). The following are **not** implemented and are deferred.

| Item | Status | Where it belongs |
|---|---|---|
| Permission-based authorisation: roles, membership checks, cross-service authorisation, and the sample endpoint that denies a caller lacking a permission (Hub #1) | Deferred | Organisation Management roles and memberships, with the first capability that needs them |
| Keycloak Admin API client, service-account token caching and refresh (Hub #2) | Deferred. ADR #104 moves identity provisioning to the Identity module, so whether Hub needs this client at all is to be decided | Hub #2 scope review |
| Registry identity-resolution caching and Keycloak-to-User mapping (Hub #5) | Not in Hub under ADR #104; it belongs to the Identity module | Identity module (Serve Volunteering) |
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
3. Add or change schema only through a new Flyway migration in the owning module's `db/<module>/migration` folder.
   Keep module code in the module's packages, expose to other modules only through its `api` package, and keep repositories and entities in `internal`. The architecture tests fail the build if a rule in [Dependency rules](#dependency-rules) is broken.
4. New endpoints are protected by default. Do not add `permitAll` paths without review, and do not log tokens, request bodies or personal data.
5. Mark any test that needs a real Keycloak or Serve RC with `@Tag("live")` so it stays out of CI.
## Licence

Released under the [MIT Licence](LICENSE).
