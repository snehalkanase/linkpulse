-- V2: make the schema match the JPA mappings so `ddl-auto=validate` passes,
-- fix the users.role default, and add indexes for the hot query paths.

-- 1. TIMESTAMP -> TIMESTAMPTZ
-- Entities use java.time.Instant, which Hibernate 6 maps to
-- "timestamp with time zone". Existing values are interpreted as UTC.

ALTER TABLE organizations
    ALTER COLUMN created_at TYPE TIMESTAMPTZ USING created_at AT TIME ZONE 'UTC',
    ALTER COLUMN updated_at TYPE TIMESTAMPTZ USING updated_at AT TIME ZONE 'UTC';

ALTER TABLE users
    ALTER COLUMN created_at TYPE TIMESTAMPTZ USING created_at AT TIME ZONE 'UTC',
    ALTER COLUMN updated_at TYPE TIMESTAMPTZ USING updated_at AT TIME ZONE 'UTC';

ALTER TABLE domains
    ALTER COLUMN created_at TYPE TIMESTAMPTZ USING created_at AT TIME ZONE 'UTC',
    ALTER COLUMN updated_at TYPE TIMESTAMPTZ USING updated_at AT TIME ZONE 'UTC';

ALTER TABLE links
    ALTER COLUMN expires_at TYPE TIMESTAMPTZ USING expires_at AT TIME ZONE 'UTC',
    ALTER COLUMN created_at TYPE TIMESTAMPTZ USING created_at AT TIME ZONE 'UTC',
    ALTER COLUMN updated_at TYPE TIMESTAMPTZ USING updated_at AT TIME ZONE 'UTC';

ALTER TABLE link_clicks
    ALTER COLUMN clicked_at TYPE TIMESTAMPTZ USING clicked_at AT TIME ZONE 'UTC',
    ALTER COLUMN created_at TYPE TIMESTAMPTZ USING created_at AT TIME ZONE 'UTC',
    ALTER COLUMN updated_at TYPE TIMESTAMPTZ USING updated_at AT TIME ZONE 'UTC';

ALTER TABLE api_keys
    ALTER COLUMN created_at TYPE TIMESTAMPTZ USING created_at AT TIME ZONE 'UTC',
    ALTER COLUMN updated_at TYPE TIMESTAMPTZ USING updated_at AT TIME ZONE 'UTC';

ALTER TABLE subscriptions
    ALTER COLUMN start_date TYPE TIMESTAMPTZ USING start_date AT TIME ZONE 'UTC',
    ALTER COLUMN end_date   TYPE TIMESTAMPTZ USING end_date   AT TIME ZONE 'UTC',
    ALTER COLUMN created_at TYPE TIMESTAMPTZ USING created_at AT TIME ZONE 'UTC',
    ALTER COLUMN updated_at TYPE TIMESTAMPTZ USING updated_at AT TIME ZONE 'UTC';

-- 2. users.role: default was 'MEMBER', which is not a value of the Role enum
-- {ADMIN, USER}. Repair any such rows and lock the column to valid values.

UPDATE users SET role = 'USER' WHERE role IS NULL OR role NOT IN ('ADMIN', 'USER');

ALTER TABLE users
    ALTER COLUMN role SET DEFAULT 'USER',
    ALTER COLUMN role SET NOT NULL,
    ADD CONSTRAINT chk_users_role CHECK (role IN ('ADMIN', 'USER'));

-- 3. Indexes (Postgres does not index foreign-key columns automatically)

-- Analytics: every click query filters by link_id; time-series by clicked_at.
CREATE INDEX IF NOT EXISTS ix_link_clicks_link_clicked_at ON link_clicks (link_id, clicked_at);

-- Link list: WHERE organization_id = ? ORDER BY created_at DESC
CREATE INDEX IF NOT EXISTS ix_links_org_created_at ON links (organization_id, created_at DESC);
CREATE INDEX IF NOT EXISTS ix_links_created_by     ON links (created_by);
CREATE INDEX IF NOT EXISTS ix_links_domain_id      ON links (domain_id);

-- Tenant foreign keys
CREATE INDEX IF NOT EXISTS ix_users_organization_id    ON users (organization_id);
CREATE INDEX IF NOT EXISTS ix_domains_organization_id  ON domains (organization_id);
CREATE INDEX IF NOT EXISTS ix_api_keys_organization_id ON api_keys (organization_id);
