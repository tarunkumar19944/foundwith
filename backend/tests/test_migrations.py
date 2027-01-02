"""Upgrading a live v0.1 database: the 0002 migration must leave existing accounts working."""

import shutil
import time

import pytest

from foundwith.auth import Identity
from foundwith.migrate import MIGRATIONS_DIR, apply_migrations
from foundwith.numbers import NumberHasher
from foundwith.service import Service
from tests.conftest import make_settings
from tests.pglibpq import LibpqConnection, LibpqDatabase

pytestmark = pytest.mark.anyio

ARJUN, RAVI = "+919845031207", "+919900148823"


@pytest.fixture
def v01_database(pg_conninfo, tmp_path):
    """A database with only the first migration applied, as a v0.1 deployment has."""
    admin = LibpqConnection(pg_conninfo)
    admin.run("DROP DATABASE IF EXISTS foundwith_upgrade")
    admin.run("CREATE DATABASE foundwith_upgrade")
    admin.close()
    shutil.copy(MIGRATIONS_DIR / "0001_init.sql", tmp_path / "0001_init.sql")
    database = LibpqDatabase(pg_conninfo + " dbname=foundwith_upgrade")
    yield database, tmp_path
    database.conn.close()


async def test_upgrade_from_v01_keeps_existing_accounts_working(v01_database, identity):
    database, only_first = v01_database
    conn = database.conn
    assert await apply_migrations(conn, only_first) == ["0001_init"]

    settings = make_settings()
    hasher = NumberHasher(settings.number_pepper)
    plumber = hasher.digest("+919845172046")
    # Two accounts exactly as v0.1 wrote them, both holding the plumber's number.
    for uid, phone, name in [("uid-arjun", ARJUN, "Arjun Rao"), ("uid-ravi", RAVI, "Ravi Kumar")]:
        await conn.execute(
            """INSERT INTO users (auth_uid, phone_hmac, display_name, sync_enabled, consent_version, consent_at, first_sync_at)
               VALUES ($1, $2::bytea, $3, TRUE, $4, now(), now())""",
            uid, hasher.digest(phone), name, settings.consent_version)
        await conn.execute(
            """INSERT INTO user_numbers (user_id, number_hmac, in_contacts)
               SELECT id, $2::bytea, TRUE FROM users WHERE auth_uid = $1""", uid, plumber)
    await conn.execute(
        "INSERT INTO lookup_quota (user_id, kind, day, used) SELECT id, 'search', (now() AT TIME ZONE 'Asia/Kolkata')::date, 2 FROM users WHERE auth_uid = 'uid-arjun'")

    assert await apply_migrations(conn) == ["0002_safety_and_lifecycle", "0003_holder_counts", "0004_invites", "0005_names_calls_and_push", "0006_name_holds", "0007_tells", "0008_call_speed", "0009_test_accounts", "0010_call_log_is_private", "0011_calls_that_count"]
    assert await apply_migrations(conn) == []                              # running again is a no-op
    # The holder counts are backfilled from the address books that were already there.
    assert (await conn.fetchrow("SELECT holders FROM number_stats WHERE number_hmac = $1::bytea", plumber))["holders"] == 2

    service = Service(database, hasher, settings, identity)
    arjun_ident = Identity("uid-arjun", ARJUN, time.time())
    arjun = await service.current_user(arjun_ident)
    assert arjun["suspended_at"] is None and arjun["admit_tokens"] == 3000 and arjun["seen_age_s"] < 60
    cards = await service.cards(arjun, None, None)
    assert [h["name"] for h in cards["cards"][0]["others"]] == ["Ravi Kumar"]
    synced = await service.sync_numbers(arjun, ["98451 72046", "99860 31412"], [])
    assert synced["stats"] == {"numbers": 2, "added": 1, "removed": 0, "skipped": 0, "deferred": 0}
    assert (await service.lookup(arjun, "98451 72046", "search"))["quota"]["left"] == settings.search_daily_limit - 3

    from foundwith import maintenance
    stats = await maintenance.run(database, identity, settings)
    assert stats["inactive_deleted"] == 0                                  # nobody is purged just for upgrading


async def test_0010_takes_call_logs_out_of_the_counts(v01_database, identity):
    """On the live database: numbers that were only in a call log counted for everyone until 0010."""
    database, folder = v01_database
    conn = database.conn
    for path in sorted(MIGRATIONS_DIR.glob("*.sql")):
        if path.name < "0010":
            shutil.copy(path, folder / path.name)
    await apply_migrations(conn, folder)
    settings = make_settings()
    hasher = NumberHasher(settings.number_pepper)
    plumber, driver = hasher.digest("+919845172046"), hasher.digest("+917022134567")
    for uid, phone, name, in_contacts in [("uid-arjun", ARJUN, "Arjun Rao", True), ("uid-ravi", RAVI, "Ravi Kumar", False)]:
        await conn.execute(
            """INSERT INTO users (auth_uid, phone_hmac, display_name, sync_enabled, consent_version, consent_at, first_sync_at)
               VALUES ($1, $2::bytea, $3, TRUE, $4, now(), now())""",
            uid, hasher.digest(phone), name, settings.consent_version)
        await conn.execute(
            """INSERT INTO user_numbers (user_id, number_hmac, in_contacts, in_call_log)
               SELECT id, $2::bytea, $3, TRUE FROM users WHERE auth_uid = $1""", uid, plumber, in_contacts)
    await conn.execute(
        """INSERT INTO user_numbers (user_id, number_hmac, in_call_log)
           SELECT id, $1::bytea, TRUE FROM users WHERE auth_uid = 'uid-ravi'""", driver)
    count = "SELECT holders, holders_day_start FROM number_stats WHERE number_hmac = $1::bytea"
    assert (await conn.fetchrow(count, plumber))["holders"] == 2 and (await conn.fetchrow(count, driver))["holders"] == 1

    assert await apply_migrations(conn) == ["0010_call_log_is_private", "0011_calls_that_count"]
    row = await conn.fetchrow(count, plumber)
    assert row["holders"] == 1 and row["holders_day_start"] == 1           # only Arjun saved the plumber
    assert await conn.fetchrow(count, driver) is None                      # nobody saved the driver
    assert await conn.fetchval("SELECT count(*) FROM user_numbers") == 3   # nobody's own list lost anything
    # 0011: nobody's calls are shown to anyone until they say yes on the full version's card.
    assert await conn.fetchval("SELECT count(*) FROM user_numbers WHERE call_shared") == 0
    assert await conn.fetchval("SELECT count(*) FROM users WHERE calls_shared_at IS NOT NULL") == 0

    # The triggers follow the new rule from here on, whatever happens to the rows.
    await conn.execute("UPDATE user_numbers SET in_contacts = TRUE WHERE number_hmac = $1::bytea", driver)
    assert (await conn.fetchrow(count, driver))["holders"] == 1
    await conn.execute("UPDATE user_numbers SET in_contacts = FALSE WHERE number_hmac = $1::bytea", driver)
    assert (await conn.fetchrow(count, driver))["holders"] == 0
    await conn.execute("DELETE FROM user_numbers")
    assert (await conn.fetchrow(count, plumber))["holders"] == 0

    # Arjun and Ravi through the real rules: Ravi's own card is there, and Arjun can't see him.
    service = Service(database, hasher, settings, identity)
    arjun = await service.current_user(Identity("uid-arjun", ARJUN, time.time()))
    ravi = await service.current_user(Identity("uid-ravi", RAVI, time.time()))
    await service.sync_numbers(arjun, ["98451 72046", RAVI], [])
    await service.sync_numbers(ravi, [], ["98451 72046"])
    assert (await service.lookup(arjun, "98451 72046", "search"))["total"] == 0
    assert (await service.cards(ravi, None, None))["cards"][0]["total"] == 1
