-- WhoHas 0010 (23 Dec 2026): a call log never counts for other people.
--
-- Since 0005 a number in someone's call log made them a holder that everyone could see. Google Play
-- allows the call log only to show a person who called them, never to tell others who they talk to.
-- So, as in 0001 and 0003: only contacts make a holder. Call-log rows stay for that person's own
-- cards and nothing else.
--
-- Safe on a live database: rebuilds a derived table (number_stats) under a lock on writes. The index
-- user_numbers_holds_idx still covers both kinds of rows: holders are read through it with
-- in_contacts, and live updates still go to everyone who has the number on their phone.

CREATE OR REPLACE FUNCTION number_stats_after_insert() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    INSERT INTO number_stats AS s (number_hmac, holders)
    SELECT n.number_hmac, count(*)::int
    FROM new_rows n
    WHERE n.in_contacts AND NOT n.hidden
    GROUP BY n.number_hmac
    ORDER BY n.number_hmac
    ON CONFLICT (number_hmac) DO UPDATE SET holders = s.holders + EXCLUDED.holders;
    RETURN NULL;
END $$;

CREATE OR REPLACE FUNCTION number_stats_after_update() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    INSERT INTO number_stats AS s (number_hmac, holders)
    SELECT d.number_hmac, sum(d.delta)::int
    FROM (
        SELECT n.number_hmac, 1 AS delta FROM new_rows n WHERE n.in_contacts AND NOT n.hidden
        UNION ALL
        SELECT o.number_hmac, -1 AS delta FROM old_rows o WHERE o.in_contacts AND NOT o.hidden
    ) d
    GROUP BY d.number_hmac
    HAVING sum(d.delta) <> 0
    ORDER BY d.number_hmac
    ON CONFLICT (number_hmac) DO UPDATE SET holders = s.holders + EXCLUDED.holders;
    RETURN NULL;
END $$;

CREATE OR REPLACE FUNCTION number_stats_after_delete() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    INSERT INTO number_stats AS s (number_hmac, holders)
    SELECT o.number_hmac, -count(*)::int
    FROM old_rows o
    WHERE o.in_contacts AND NOT o.hidden
    GROUP BY o.number_hmac
    ORDER BY o.number_hmac
    ON CONFLICT (number_hmac) DO UPDATE SET holders = s.holders + EXCLUDED.holders;
    RETURN NULL;
END $$;

LOCK TABLE user_numbers IN SHARE MODE;
DELETE FROM number_stats;
INSERT INTO number_stats (number_hmac, holders, holders_day_start)
SELECT number_hmac, count(*)::int, count(*)::int
FROM user_numbers
WHERE in_contacts AND NOT hidden
GROUP BY number_hmac;
