# Architecture Decision Records

Short records of the significant design decisions in LinkPulse: the context, the decision, its consequences, and the alternatives that were rejected.

| ADR | Title | Status |
|---|---|---|
| [001](001-tenancy-model.md) | Tenancy model: Organization → Workspace → Membership | Accepted |
| [002](002-authentication.md) | Authentication: short-lived JWT access token + rotating refresh cookie | Accepted |

## Adding one

- Copy the structure of an existing ADR. Number it with the next free number, and give it a short kebab-case name.
- Once an ADR is accepted, don't rewrite it. If a decision changes, write a new ADR that supersedes the old one, and set the old one's status to "Superseded by ADR-NNN".
