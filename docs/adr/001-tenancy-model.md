# ADR-001: Tenancy model (Organization → Workspace → Membership)

- **Status:** Accepted
- **Date:** 2026-12-21
- **Implemented in:** Phase 1 (migrations V4–V6, tenant context and isolation tests)

## Context

LinkPulse serves three kinds of customer:

- **Individuals** want a private space for their own links.
- **Marketing teams** share links and analytics within one company.
- **Agencies** manage several clients. Each client's links and numbers must stay apart, and some staff may see only some clients.

The current prototype has one level of tenancy. A user belongs to exactly one organization, carries a single global role (`ADMIN` or `USER`), and joins by typing the organization's code. That cannot express "one company, several separate client spaces", or "this person is an admin here but read-only there".

Changing the tenancy model later means rewriting every query, cache key and authorization check. So the model is decided now, before identity and authorization are built in Phase 1.

## Decision

### Three levels

| Level | What it is | Owns |
|---|---|---|
| **Organization** | The customer account and, later, the billing entity | Workspaces, organization members, subscription |
| **Workspace** | **The tenant boundary.** All product data lives here. | Links, campaigns, domains, clicks and rollups, API keys, webhooks, audit log, AI usage |
| **Membership** | A user's role in one workspace | — |

A user is a global identity: one account, one email address. They can belong to several organizations and workspaces.

### Roles

- **Organization roles** (`org_members`): `OWNER`, `ADMIN`, `MEMBER`.
  - Owners and admins manage the organization: its settings, its workspaces and, later, billing.
  - Every organization keeps at least one `OWNER`.
- **Workspace roles** (`memberships`): `ADMIN`, `MEMBER`, `VIEWER`.
  - `ADMIN`: everything in the workspace, including members and settings.
  - `MEMBER`: creates links, and edits and deletes their own.
  - `VIEWER`: read-only.
- Organization owners and admins act as `ADMIN` in every workspace of their organization, without needing a separate membership row.
- Fine-grained scoping, such as an agency user limited to certain campaigns, is deferred. The `memberships.attributes` JSON column is reserved for it.

#### Role matrix

| Action | Workspace `VIEWER` | Workspace `MEMBER` | Workspace `ADMIN` | Organization `OWNER`, `ADMIN` |
|---|---|---|---|---|
| See links, analytics and AI summaries | Yes | Yes | Yes | Yes |
| Create links | No | Yes | Yes | Yes |
| Edit, pause and delete links they created | No | Yes | Yes | Yes |
| Edit, pause and delete other people's links | No | No | Yes | Yes |
| See the workspace and the organization | Yes | Yes | Yes | Yes |
| Change the workspace's name and slug | No | No | Yes | Yes |
| See the workspace's members, change their roles, remove and invite people | No | No | Yes | Yes |
| Create and delete workspaces, manage the organization's settings | No | No | No | Yes |
| Delete the organization | No | No | No | `OWNER` only |

- The action is refused with **403**. The role is read from the database for every request, so a change applies at once.
- Nobody can create links before their own email address is confirmed, whatever their role (see [ADR-002](002-authentication.md)).
- A link without a known creator can only be changed by the last two columns.
- `PolicyService` holds these rules. Each endpoint names the action it needs with `@PreAuthorize`, and a test fails if a workspace endpoint has none.
- The role of an organization's owners and admins can't be changed in a single workspace, and they can't be removed from one.
- The last admin of a workspace can't leave or step down, unless the organization has an owner or admin who can still manage it.
- Deleting an organization or a workspace ends everyone's access and stops its short links, but keeps its data, so a mistake can be undone in the database. A workspace with links is only deleted with `?force=true`.

### Data isolation: shared schema, keyed by `workspace_id`

- Every tenant-owned table has a `workspace_id NOT NULL` column with a foreign key. Rollup tables copy it, so tenant-wide queries never need a join.
- `organization_id` appears only on organization, workspace and billing tables.
- All tenants share one database and one schema. There is no separate schema or database per tenant.

### Where the tenant comes from

- The **user** comes only from the verified access token (see [ADR-002](002-authentication.md)).
- The **workspace** being acted on is chosen by the client, through the `X-Workspace-Id` header or a workspace id in the path. It is only ever a *selection*: on every request the server checks it against the user's memberships.
  - Not a member: **403**.
  - A resource that belongs to another workspace: **404**, so ids from other tenants aren't revealed.
- Request bodies and query parameters never carry `userId`, `orgId` or `workspaceId` as a source of truth.
- Repositories for tenant data only expose methods scoped by workspace, such as `findByIdAndWorkspaceId`. A bare `findById` on tenant data is not allowed.
- Authorization decisions go through one place: `PolicyService.authorize(principal, action, resource)`. Controllers do not hand-roll role checks.

### Joining

Joining an organization by typing its code is replaced:

- **Sign-up** creates a new organization, a default workspace, and an `OWNER` membership for the new user.
- **Everyone else joins by invitation:** a single-use, hashed, expiring token, sent to one email address for one workspace and role.
  - Someone without an account creates one with the link. Someone who has an account must be logged in to it, so the link alone never gives access to an existing account.
  - They become a `MEMBER` of the organization, unless they already have a role in it.
- Clients can no longer choose their own role.

### Migrating existing data

Applied by new Flyway migrations; V1–V3 are never edited.

1. Create one default workspace per existing organization.
2. Move `users.organization_id` and `users.role` into `org_members` and `memberships`:
   - `ADMIN` becomes organization `OWNER` and workspace `ADMIN`, so existing organizations have an owner.
   - `USER` becomes organization `MEMBER` and workspace `MEMBER`.
3. Add `links.workspace_id`: first nullable, then backfilled from the default workspace, then `NOT NULL` with a foreign key.

An integration test applies these migrations to V3-era data and checks every backfill.

## Consequences

**Positive**
- Agencies and teams fit without a later rewrite, and individuals simply get one organization with one workspace.
- One rule protects every tenant: "every tenant query is scoped by `workspace_id`". It is simple to state, review and test.
- A shared schema keeps operations simple: one migration run, one connection pool, and cross-tenant admin and moderation queries stay possible.

**Negative / costs**
- A single missing filter leaks data across tenants. It is mitigated in layers:
  - repositories scoped by workspace;
  - a **tenant-isolation test suite** that calls every endpoint as a foreign tenant and expects 403/404, as a required CI check;
  - later, Postgres row-level security on the analytics tables, as defence in depth.
- Every request needs a membership lookup, which is cheap and cacheable for a short time.
- The joining flow gets more complex: invitations, email delivery, and protection for the last owner or admin.
- A noisy tenant shares resources with everyone else. Rate limits and quotas are per workspace.

## Alternatives considered

- **Keep one level, organization = tenant.** Simplest, but there's no way to separate agency clients. The rewrite would come later at a much higher cost. Rejected.
- **Schema or database per tenant.** Strong isolation, but migrations run per tenant, connection pools multiply, and cross-tenant admin queries get hard. Disproportionate for a product with many small tenants. Rejected; it could be revisited for one large enterprise customer.
- **Tenant only in the URL path (`/workspaces/{id}/…`) for every endpoint.** Clean REST, but every existing endpoint would change at once. The header keeps current paths working. New workspace-management endpoints still put the id in the path. Either way, the server verifies membership.
- **Workspace and roles taken from token claims alone.** No database lookup, but a removed member keeps access until the token expires, and tokens grow with the number of memberships. Rejected: the membership check reads the database or a short-lived cache.
