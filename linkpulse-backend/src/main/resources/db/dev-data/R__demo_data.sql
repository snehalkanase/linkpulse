-- DEV-ONLY demo data. Loaded only by the dev profile
-- (spring.flyway.locations includes classpath:db/dev-data); never in prod or tests.
-- Repeatable migration: Flyway re-runs it whenever this file changes, so every
-- statement must be idempotent (fixed ids + ON CONFLICT DO NOTHING).
--
-- Demo logins (org code DEMO):
--   admin@demo.linkpulse.local / demo1234   (ADMIN)
--   user@demo.linkpulse.local  / demo1234   (USER)
-- The hashes below are of that password, made with the encoder in PasswordConfig.

INSERT INTO organizations (id, name, code, plan_type)
VALUES ('00000000-0000-0000-0000-00000000d001', 'Demo Organization', 'DEMO', 'FREE')
ON CONFLICT DO NOTHING;

-- On a fresh database V4 runs before this organization exists, so its workspace is created here.
-- On an older one V4 already made it, and the unique (organization_id, slug) skips this insert.
INSERT INTO workspaces (id, organization_id, name, slug)
VALUES ('00000000-0000-0000-0000-00000000d011', '00000000-0000-0000-0000-00000000d001', 'Default', 'default')
ON CONFLICT DO NOTHING;

INSERT INTO users (id, organization_id, name, email, password_hash, role, is_verified)
VALUES
    ('00000000-0000-0000-0000-00000000d101', '00000000-0000-0000-0000-00000000d001',
     'Demo Admin', 'admin@demo.linkpulse.local',
     '{argon2}$argon2id$v=19$m=19456,t=2,p=1$ua+Q2zdRSOINFtA3SZAH4Q$/M+izJxMQ43dO5QdJAfaWS8ZsZKFLBiebkJp2loRj9Y',
     'ADMIN', TRUE),
    ('00000000-0000-0000-0000-00000000d102', '00000000-0000-0000-0000-00000000d001',
     'Demo User', 'user@demo.linkpulse.local',
     '{argon2}$argon2id$v=19$m=19456,t=2,p=1$cp9Uyxw40i/1ttwBluKlJw$XtmXj6EoU9RDjutC9oToLublltcoqsYgfUBwlv0MdnE',
     'USER', TRUE)
ON CONFLICT DO NOTHING;

-- Same reason: on a fresh database V5 runs before these users exist.
INSERT INTO org_members (organization_id, user_id, role)
VALUES
    ('00000000-0000-0000-0000-00000000d001', '00000000-0000-0000-0000-00000000d101', 'OWNER'),
    ('00000000-0000-0000-0000-00000000d001', '00000000-0000-0000-0000-00000000d102', 'MEMBER')
ON CONFLICT DO NOTHING;

-- The default workspace is looked up because V4 gave it a random id on older databases.
INSERT INTO memberships (workspace_id, user_id, role)
SELECT w.id, m.user_id, m.role
  FROM workspaces w
 CROSS JOIN (VALUES
    ('00000000-0000-0000-0000-00000000d101'::uuid, 'ADMIN'),
    ('00000000-0000-0000-0000-00000000d102'::uuid, 'MEMBER')) AS m (user_id, role)
 WHERE w.organization_id = '00000000-0000-0000-0000-00000000d001' AND w.slug = 'default'
ON CONFLICT DO NOTHING;

INSERT INTO links (id, organization_id, workspace_id, created_by, original_url, short_url, title, is_active, expires_at)
SELECT l.id, w.organization_id, w.id, l.created_by, l.original_url, l.short_url, l.title, l.is_active, l.expires_at
  FROM workspaces w
 CROSS JOIN (VALUES
    ('00000000-0000-0000-0000-00000000d201'::uuid,
     '00000000-0000-0000-0000-00000000d101'::uuid, 'https://spring.io/projects/spring-boot',
     'demo-spring', 'Spring Boot', TRUE, NULL::timestamptz),
    ('00000000-0000-0000-0000-00000000d202'::uuid,
     '00000000-0000-0000-0000-00000000d102'::uuid, 'https://www.postgresql.org/docs/',
     'demo-pg', 'PostgreSQL docs', TRUE, NULL),
    ('00000000-0000-0000-0000-00000000d203'::uuid,
     '00000000-0000-0000-0000-00000000d101'::uuid, 'https://example.com/old-campaign',
     'demo-expired', 'Expired campaign (returns 410)', TRUE, TIMESTAMPTZ '2025-01-01 00:00:00+00'),
    ('00000000-0000-0000-0000-00000000d204'::uuid,
     '00000000-0000-0000-0000-00000000d101'::uuid, 'https://example.com/paused',
     'demo-paused', 'Paused link (returns 410)', FALSE, NULL)) AS l (id, created_by, original_url, short_url, title, is_active, expires_at)
 WHERE w.organization_id = '00000000-0000-0000-0000-00000000d001' AND w.slug = 'default'
ON CONFLICT DO NOTHING;

-- A few clicks on demo-spring so the analytics endpoints have something to show.
INSERT INTO link_clicks (id, link_id, ip_address, country, city, device_type, browser, referrer, clicked_at)
VALUES
    ('00000000-0000-0000-0000-00000000d301', '00000000-0000-0000-0000-00000000d201',
     '203.0.113.10', 'India', 'Pune', 'Desktop', 'Chrome', 'https://www.google.com/', now() - interval '3 days'),
    ('00000000-0000-0000-0000-00000000d302', '00000000-0000-0000-0000-00000000d201',
     '203.0.113.11', 'India', 'Mumbai', 'Mobile', 'Safari', 'https://t.co/', now() - interval '2 days'),
    ('00000000-0000-0000-0000-00000000d303', '00000000-0000-0000-0000-00000000d201',
     '198.51.100.7', 'United States', 'New York', 'Desktop', 'Firefox', NULL, now() - interval '1 day'),
    ('00000000-0000-0000-0000-00000000d304', '00000000-0000-0000-0000-00000000d201',
     '198.51.100.8', 'Germany', 'Berlin', 'Tablet', 'Edge', 'https://www.linkedin.com/', now() - interval '5 hours')
ON CONFLICT DO NOTHING;
