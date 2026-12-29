-- V9: invitations to join a workspace (ADR-001). Each one is for a single email address and role,
-- and works once. Revoking an invitation deletes its row.

CREATE TABLE invitations (
    id           UUID         PRIMARY KEY DEFAULT uuid_generate_v4(),
    workspace_id UUID         NOT NULL,
    -- Lower-case, like users.email.
    email        VARCHAR(255) NOT NULL,
    role         VARCHAR(20)  NOT NULL,
    -- SHA-256 of the token in the invitation link, in lower-case hex. The token itself is never stored.
    token_hash   VARCHAR(64)  NOT NULL,
    -- Empty once the inviter's account is deleted.
    invited_by   UUID,
    expires_at   TIMESTAMPTZ  NOT NULL,
    accepted_at  TIMESTAMPTZ,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_invitations_workspace
        FOREIGN KEY (workspace_id) REFERENCES workspaces (id) ON DELETE CASCADE,
    CONSTRAINT fk_invitations_invited_by
        FOREIGN KEY (invited_by) REFERENCES users (id) ON DELETE SET NULL,
    CONSTRAINT uk_invitations_hash UNIQUE (token_hash),
    CONSTRAINT chk_invitations_hash CHECK (token_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_invitations_email_lower CHECK (email = lower(email)),
    CONSTRAINT chk_invitations_role CHECK (role IN ('ADMIN', 'MEMBER', 'VIEWER'))
);

-- Inviting someone again replaces their open invitation, so an older link can't still be used.
CREATE UNIQUE INDEX uk_invitations_open ON invitations (workspace_id, email) WHERE accepted_at IS NULL;

-- Listing a workspace's invitations. Postgres checks invited_by when a user is deleted.
CREATE INDEX ix_invitations_workspace_id ON invitations (workspace_id);
CREATE INDEX ix_invitations_invited_by   ON invitations (invited_by);
