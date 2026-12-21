-- V3: organization codes are stored trimmed and upper-case (BUG-06).
-- Registration upper-cases the code it looks up, so a code saved in mixed case
-- could never be joined. Normalise existing rows, then enforce it in the database.

-- 1. Codes that differ only by case or spaces would collide after normalising.
--    Stop with a clear message instead of a unique-constraint error; rename or
--    merge those organizations by hand, then run the migration again.
DO $$
DECLARE
    clashes TEXT;
BEGIN
    SELECT string_agg(normalized, ', ' ORDER BY normalized)
      INTO clashes
      FROM (SELECT upper(btrim(code)) AS normalized
              FROM organizations
             GROUP BY 1
            HAVING count(*) > 1) duplicates;

    IF clashes IS NOT NULL THEN
        RAISE EXCEPTION 'V3: organization codes differ only by case or spaces: %. Fix them before migrating.', clashes;
    END IF;
END $$;

-- 2. Normalise.
UPDATE organizations
   SET code = upper(btrim(code))
 WHERE code <> upper(btrim(code));

-- 3. Enforce: upper-case, no surrounding spaces, not empty.
ALTER TABLE organizations
    ADD CONSTRAINT chk_organizations_code_upper
        CHECK (code = upper(btrim(code)) AND code <> '');
