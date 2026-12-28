-- V8.1: organizations can be deleted by their owner. The row and its data stay, so that a
-- mistake can be undone by clearing deleted_at; the app treats the organization as gone.
ALTER TABLE organizations
    ADD COLUMN deleted_at TIMESTAMPTZ;

-- Nobody joins with a code any more: signing up creates a new organization, and everyone else is
-- invited (ADR-001). Existing codes are kept, but nothing reads them.
ALTER TABLE organizations
    ALTER COLUMN code DROP NOT NULL;
