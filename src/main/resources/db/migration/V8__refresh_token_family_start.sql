-- When the sign-in that started a token family happened, and a way to clear out dead rows.
--
-- V5 justified a thirty-day refresh token on the grounds that "the token is stored hashed, is
-- single-use, is bound to one device, and its whole family is revoked on reuse or device mismatch".
-- All four are true, and none of them bounds how long a session lasts. Rotation issues each
-- successor a fresh thirty days from the moment it is minted, and the access token expires every
-- fifteen minutes, so an open client refreshes forever: the session never ends. A token lifted
-- from a device the thief also controls — binding satisfied, family intact — is permanent.
--
-- family_started_at is the sign-in itself, carried unchanged down the rotation chain. Every
-- successor's expiry is capped at that instant plus the configured maximum, so the chain has an
-- end no amount of refreshing moves.

ALTER TABLE identity.refresh_token
    ADD COLUMN family_started_at timestamptz;

-- Existing rows: the family's own beginning is the earliest issue in it. Not now() — that would
-- silently extend every live session by the full window, which is the behaviour being removed.
UPDATE identity.refresh_token t
SET family_started_at = f.started_at
FROM (SELECT family_id, min(issued_at) AS started_at
      FROM identity.refresh_token
      GROUP BY family_id) AS f
WHERE t.family_id = f.family_id;

ALTER TABLE identity.refresh_token
    ALTER COLUMN family_started_at SET NOT NULL;

-- A family cannot begin after a token in it was issued.
ALTER TABLE identity.refresh_token
    ADD CONSTRAINT refresh_token_family_start_sane CHECK (family_started_at <= issued_at);

COMMENT ON COLUMN identity.refresh_token.family_started_at IS
    'The sign-in that began this rotation chain, copied unchanged into every successor. Caps the '
        'expiry of each successor so a session has an absolute end, however often it is refreshed.';

-- ---------------------------------------------------------------- pruning
--
-- Nothing has ever deleted from this table. Every sign-in adds a row and every refresh adds
-- another, so it grows with traffic rather than with staff — for a distribution business signing
-- in from phones all day, that is thousands of rows a week, permanently.
--
-- Deletable only once a row can no longer authenticate anything AND is old enough to be useless
-- as evidence: a revoked token is what reuse detection points at when explaining a theft. The
-- retention window is the caller's to choose; this index is what makes the sweep cheap.

-- Plain, not partial. A predicate naming now() is rejected — Postgres requires index predicates
-- to be IMMUTABLE, and "is it expired yet" is by definition not. Ordering by issued_at is enough:
-- the sweep's selective term is "older than the retention window", and the dead-or-expired test is
-- then a cheap filter over the few rows that survives.
CREATE INDEX refresh_token_prunable_idx ON identity.refresh_token (issued_at);
