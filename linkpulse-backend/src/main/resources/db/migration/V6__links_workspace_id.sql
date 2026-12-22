-- V6: every link belongs to a workspace, the tenant boundary (ADR-001).
-- links.organization_id stays for now; the code still reads it.

ALTER TABLE links ADD COLUMN workspace_id UUID;

UPDATE links l
   SET workspace_id = w.id
  FROM workspaces w
 WHERE w.organization_id = l.organization_id
   AND w.slug = 'default';

ALTER TABLE links
    ALTER COLUMN workspace_id SET NOT NULL,
    ADD CONSTRAINT fk_links_workspace FOREIGN KEY (workspace_id) REFERENCES workspaces (id);

-- Link list: WHERE workspace_id = ? ORDER BY created_at DESC
CREATE INDEX ix_links_workspace_created_at ON links (workspace_id, created_at DESC);
