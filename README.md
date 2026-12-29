# Serve Hub

Foundational identity, Agency management, membership, verification and interoperability services for SERVE.

Serve Hub is an independent, independently deployable backend microservice. It provides the common identity and Agency capabilities that the other SERVE services build on, so that an individual can register and participate in SERVE, and an organisation can be onboarded as an Agency, without any particular application service being deployed.

> **Status: pre-implementation.** This repository was created to start the Serve Hub backend. It currently contains documentation only. There is no application code yet, and nothing here is deployed.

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

## Contributing

Work is tracked in this repository's [issues](https://github.com/Sunbird-Serve/sunbird-serve-hub/issues). Please discuss a change in an issue before opening a pull request, and keep pull requests focused on one issue. Do not commit credentials, secrets or personal data. Report security concerns privately to the maintainers rather than in a public issue.

## Licence

Released under the [MIT Licence](LICENSE).
