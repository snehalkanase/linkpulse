-- V5: a user's role in an organization (org_members) and in a workspace (memberships), ADR-001.
-- users.organization_id and users.role stay for now; the code still reads them.

CREATE TABLE org_members (
    id              UUID        PRIMARY KEY DEFAULT uuid_generate_v4(),
    organization_id UUID        NOT NULL,
    user_id         UUID        NOT NULL,
    role            VARCHAR(20) NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_org_members_org
        FOREIGN KEY (organization_id) REFERENCES organizations (id) ON DELETE CASCADE,
    CONSTRAINT fk_org_members_user
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT uk_org_members_org_user UNIQUE (organization_id, user_id),
    CONSTRAINT chk_org_members_role CHECK (role IN ('OWNER', 'ADMIN', 'MEMBER'))
);

CREATE TABLE memberships (
    id           UUID        PRIMARY KEY DEFAULT uuid_generate_v4(),
    workspace_id UUID        NOT NULL,
    user_id      UUID        NOT NULL,
    role         VARCHAR(20) NOT NULL,
    -- Reserved for fine-grained scoping, such as access to certain campaigns only (ADR-001).
    attributes   JSONB       NOT NULL DEFAULT '{}',
    created_at   TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at   TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_memberships_workspace
        FOREIGN KEY (workspace_id) REFERENCES workspaces (id) ON DELETE CASCADE,
    CONSTRAINT fk_memberships_user
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT uk_memberships_workspace_user UNIQUE (workspace_id, user_id),
    CONSTRAINT chk_memberships_role CHECK (role IN ('ADMIN', 'MEMBER', 'VIEWER'))
);

-- "Which organizations / workspaces is this user in?" The unique constraints cover the other direction.
CREATE INDEX ix_org_members_user_id ON org_members (user_id);
CREATE INDEX ix_memberships_user_id ON memberships (user_id);

-- Existing users keep access: ADMIN becomes organization OWNER and workspace ADMIN,
-- USER becomes MEMBER of both.
INSERT INTO org_members (organization_id, user_id, role)
SELECT organization_id, id, CASE role WHEN 'ADMIN' THEN 'OWNER' ELSE 'MEMBER' END
  FROM users;

INSERT INTO memberships (workspace_id, user_id, role)
SELECT w.id, u.id, CASE u.role WHEN 'ADMIN' THEN 'ADMIN' ELSE 'MEMBER' END
  FROM users u
  JOIN workspaces w ON w.organization_id = u.organization_id AND w.slug = 'default';
