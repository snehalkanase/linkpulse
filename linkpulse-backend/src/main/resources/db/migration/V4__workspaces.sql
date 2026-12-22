-- V4: workspaces, the tenant boundary inside an organization (ADR-001).

CREATE TABLE workspaces (
    id              UUID         PRIMARY KEY DEFAULT uuid_generate_v4(),
    organization_id UUID         NOT NULL,
    name            VARCHAR(255) NOT NULL,
    slug            VARCHAR(63)  NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_workspaces_org
        FOREIGN KEY (organization_id) REFERENCES organizations (id) ON DELETE CASCADE,

    -- Also serves lookups by organization_id, so that column needs no index of its own.
    CONSTRAINT uk_workspaces_org_slug UNIQUE (organization_id, slug)
);

-- One default workspace per existing organization. New organizations get theirs
-- from OrganizationService.
INSERT INTO workspaces (organization_id, name, slug)
SELECT id, 'Default', 'default'
  FROM organizations;
