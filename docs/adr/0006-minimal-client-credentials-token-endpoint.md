# ADR-0006: A minimal client-credentials token endpoint in the gateway, JWT resource server for agents

Status: Accepted · Relates to: FR2

## Context
Agents authenticate as registered clients with OAuth2 client credentials (FR2). Agents are registered at run time through the admin API, and policies use the agent identity. A full identity-provider product is out of scope.

## Options
1. **Keycloak container.** Standard and complete, but about 700 MB of memory on an 8 GB laptop, and agent registration would mean calling Keycloak's admin API.
2. **Spring Authorization Server** (part of Spring Security 7). The standard Spring choice, with JDBC-backed clients. But its schema and configuration DSL are large for a single grant type, and its default security chain has to be merged with our resource-server and form-login chain.
3. **A minimal token endpoint of our own:** only `grant_type=client_credentials` (RFC 6749 §4.4), client secrets stored with BCrypt in our own `agents` table, RS256 JWTs signed with a Nimbus key, and `/oauth2/jwks` for verification. The gateway is a Spring Security OAuth2 resource server for its own tokens.

## Decision
Option 3. `TokenService` verifies secrets (using the same timing for unknown clients), issues 15-minute tokens with `sub = agent id`, `scope = agent` and `clearance`, and the resource server validates them using the issuer and the public key. Admin, approver and auditor are human users with form login or Basic auth, with passwords from environment variables.

## Consequences
- Small and easy to explain. Agent registration is one insert, and the secret is shown once.
- No refresh tokens, consent, token revocation lists or other grant types. Revocation is handled by disabling the agent or using an AGENT kill switch, and short token lifetimes limit exposure.
- The end user an agent acts for arrives as `X-AgentGate-User`, set by the agent runtime and not by the model. Policies limit what a lying agent can reach (`EQUALS_USER`). Token exchange (RFC 8693) with a signed user assertion is the documented next step.
- Migrating to Spring Authorization Server or Keycloak later changes only `identity` and the resource-server configuration, because policies only see the token subject.

## Evidence (fill in)
| Measure | How | Result |
|---|---|---|
| Forged, missing and expired tokens rejected | QA1 cases RT28 and RT29, plus a manual test with an expired token | _pending_ |
| Token endpoint latency (BCrypt) | `ab -n 200 -c 10` on `/oauth2/token` | _pending_ ms |
