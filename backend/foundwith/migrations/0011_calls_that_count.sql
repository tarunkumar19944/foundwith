-- WhoHas 0011 (2 Jan 2027): calls can count for other people again, but only among those who agreed.
--
-- Y's choice for the full version, which isn't on Google Play: a number in someone's call log counts like
-- one in their contacts, as before 0010. The version on Google Play promises that calls never count for
-- other people, and Google doesn't allow it there. So every call-log row says whether others may be
-- shown it (call_shared: the phone that sent it runs the full version, and the person said yes on its
-- card), and only people who said yes themselves (users.calls_shared_at) are shown such rows.
--
-- number_stats stays what it is since 0010, contacts only, and so does everything people on Google
-- Play's version see. Shared calls are counted apart, when someone who may see them asks.
-- Additive, with defaults: the code that is running keeps working, also if this has to be taken back.

ALTER TABLE users ADD COLUMN IF NOT EXISTS calls_shared_at TIMESTAMPTZ;
ALTER TABLE user_numbers ADD COLUMN IF NOT EXISTS call_shared BOOLEAN NOT NULL DEFAULT FALSE;

CREATE INDEX IF NOT EXISTS user_numbers_shared_calls_idx
    ON user_numbers (number_hmac, user_id)
    WHERE in_call_log AND call_shared AND NOT in_contacts AND NOT hidden;
