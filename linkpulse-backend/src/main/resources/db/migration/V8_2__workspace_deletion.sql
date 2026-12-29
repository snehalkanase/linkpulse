-- V8.2: workspaces can be deleted. As with organizations (V8.1), the row and its links stay, so a
-- mistake can be undone by clearing deleted_at; the app treats the workspace as gone.
ALTER TABLE workspaces
    ADD COLUMN deleted_at TIMESTAMPTZ;

-- A deleted workspace gives up its slug. Every query for an organization's workspaces skips deleted
-- ones, so this index still serves them all.
ALTER TABLE workspaces
    DROP CONSTRAINT uk_workspaces_org_slug;
CREATE UNIQUE INDEX uk_workspaces_org_slug ON workspaces (organization_id, slug) WHERE deleted_at IS NULL;
