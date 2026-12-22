-- v0.7 (22 Dec 2026): the automatic tests' accounts are kept away from people. The nightly test
-- signs in real test numbers on the live server; a phone with one of them saved was told "At joined
-- WhoHas" and "1 more person has this number". An account the tests are driving is marked here, and
-- nobody but another marked account is told about it, counts it or sees it.
-- Additive, with a default, so the running code keeps working.

ALTER TABLE users ADD COLUMN IF NOT EXISTS test_run BOOLEAN NOT NULL DEFAULT FALSE;

-- Read on every card, lookup and circle request; a handful of rows at most.
CREATE INDEX IF NOT EXISTS users_test_run_idx ON users (id) WHERE test_run;
